package dev.aether.kernelmanager.kernel

import dev.aether.kernelmanager.root.RootShell
import dev.aether.kernelmanager.root.RootState
import java.io.File

/** How the app reaches /sys and /proc. Swappable so the logic can be unit tested. */
interface NodeAccess {
    val canWrite: Boolean
    /** path -> content (trimmed), or null when missing or unreadable. */
    fun readMany(paths: Collection<String>): Map<String, String?>
    fun read(path: String): String? = readMany(listOf(path))[path]
    /** Entry names in a directory, empty when missing or unreadable. */
    fun list(dir: String): List<String>
    /** Writes one value; returns null on success or the kernel's error text. */
    fun write(path: String, value: String): String?
    /** Root-only helper for things like /proc/config.gz; null without root. */
    fun runRoot(command: String): String?
}

/**
 * Uses the root shell when granted (SELinux keeps most of these nodes
 * away from untrusted apps), and falls back to plain file reads without it.
 */
class DeviceNodeAccess(private val shell: RootShell) : NodeAccess {

    private val rooted get() = shell.state == RootState.GRANTED

    override val canWrite get() = rooted

    override fun readMany(paths: Collection<String>): Map<String, String?> {
        if (paths.isEmpty()) return emptyMap()
        if (!rooted) return paths.associateWith { directRead(it) }
        val result = HashMap<String, String?>(paths.size)
        // Chunk to keep each command line modest.
        for (chunk in paths.distinct().chunked(150)) {
            val script = buildString {
                append("for f in")
                chunk.forEach { append(' ').append(RootShell.quote(it)) }
                append("; do if [ -r \"\$f\" ] && [ -f \"\$f\" ]; then echo \"$MARK" + "1\$f\"; cat \"\$f\" 2>/dev/null; echo; ")
                append("else echo \"$MARK" + "0\$f\"; fi; done")
            }
            val r = shell.run(script, timeoutMs = 15_000)
            if (!r.output.contains(MARK)) { // shell failed: fall back to direct reads
                chunk.forEach { result[it] = directRead(it) }
                continue
            }
            parseBatch(r.output, result)
            chunk.forEach { if (!result.containsKey(it)) result[it] = null }
        }
        return result
    }

    override fun list(dir: String): List<String> {
        if (rooted) {
            val r = shell.run("ls -1 ${RootShell.quote(dir)} 2>/dev/null")
            if (r.ok) return r.output.lines().map { it.trim() }.filter { it.isNotEmpty() }
        }
        return runCatching { File(dir).list()?.toList() }.getOrNull().orEmpty().sorted()
    }

    override fun write(path: String, value: String): String? {
        if (!rooted) return "root access is required to change kernel settings"
        val r = shell.run("echo ${RootShell.quote(value)} > ${RootShell.quote(path)}")
        return if (r.ok) null else r.output.substringAfterLast(':').trim().ifEmpty { "write failed (${r.exitCode})" }
    }

    override fun runRoot(command: String): String? =
        if (rooted) shell.run(command, timeoutMs = 20_000).takeIf { it.ok }?.output else null

    private fun directRead(path: String): String? =
        runCatching { File(path).readText().trim() }.getOrNull()

    companion object {
        const val MARK = "@@AETHER@@"

        /** Parses the marker-separated output of the batched read. */
        fun parseBatch(output: String, into: MutableMap<String, String?>) {
            var current: String? = null
            val buf = StringBuilder()
            fun flush() {
                current?.let { into[it] = buf.toString().trim() }
                buf.setLength(0)
            }
            for (line in output.split('\n')) {
                if (line.startsWith(MARK)) {
                    flush()
                    val readable = line.getOrNull(MARK.length) == '1'
                    val p = line.substring(MARK.length + 1)
                    if (readable) current = p else { current = null; into[p] = null }
                } else if (current != null) {
                    buf.append(line).append('\n')
                }
            }
            flush()
        }
    }
}
