package dev.aether.kernelmanager.root

import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Result of one shell command: combined output and exit status. */
data class ShellResult(val output: String, val exitCode: Int) {
    val ok get() = exitCode == 0
}

enum class RootState { UNKNOWN, GRANTED, DENIED, NOT_INSTALLED }

/**
 * One long-lived `su` process. Commands are written to its stdin, each
 * followed by a random end marker that carries the exit status, so many
 * reads cost one process instead of one `su` per file.
 */
class RootShell {
    private var process: Process? = null
    private var writer: OutputStreamWriter? = null
    private var reader: BufferedReader? = null
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "aether-root-io").apply { isDaemon = true } }

    @Volatile var state: RootState = RootState.UNKNOWN
        private set

    @Synchronized
    fun open(): RootState {
        if (process?.isAlive == true && state == RootState.GRANTED) return state
        close()
        state = try {
            val p = ProcessBuilder("su").redirectErrorStream(true).start()
            process = p
            writer = OutputStreamWriter(p.outputStream, Charsets.UTF_8)
            reader = BufferedReader(InputStreamReader(p.inputStream, Charsets.UTF_8))
            // Root managers show their prompt here; give the user time to answer.
            val r = runLocked("id -u", timeoutMs = 30_000)
            if (r.ok && r.output.trim() == "0") RootState.GRANTED else RootState.DENIED
        } catch (e: java.io.IOException) {
            // No su binary on PATH: the device is not rooted.
            if (suBinaryPresent()) RootState.DENIED else RootState.NOT_INSTALLED
        } catch (e: Exception) {
            RootState.DENIED
        }
        if (state != RootState.GRANTED) close()
        return state
    }

    @Synchronized
    fun run(command: String, timeoutMs: Long = 10_000): ShellResult {
        if (state != RootState.GRANTED || process?.isAlive != true) {
            if (open() != RootState.GRANTED) return ShellResult("root not available", -1)
        }
        return runLocked(command, timeoutMs)
    }

    private fun runLocked(command: String, timeoutMs: Long): ShellResult {
        val w = writer ?: return ShellResult("shell closed", -1)
        val rd = reader ?: return ShellResult("shell closed", -1)
        val marker = "__AETHER_${UUID.randomUUID().toString().replace("-", "")}__"
        return try {
            w.write("( $command ) 2>&1 </dev/null; echo \"\"; echo \"$marker\$?\"\n")
            w.flush()
            val future = io.submit<ShellResult> {
                val sb = StringBuilder()
                while (true) {
                    val line = rd.readLine() ?: return@submit ShellResult(sb.toString(), -1)
                    if (line.startsWith(marker)) {
                        val code = line.removePrefix(marker).trim().toIntOrNull() ?: -1
                        // drop the blank line we echoed before the marker
                        val out = sb.toString().removeSuffix("\n").removeSuffix("\n")
                        return@submit ShellResult(out, code)
                    }
                    sb.append(line).append('\n')
                }
                @Suppress("UNREACHABLE_CODE") ShellResult("", -1)
            }
            future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            // The stream is now out of step with our markers: start over.
            close(); state = RootState.UNKNOWN
            ShellResult("timed out after ${timeoutMs} ms", -1)
        } catch (e: Exception) {
            close(); state = RootState.UNKNOWN
            ShellResult(e.message ?: "shell error", -1)
        }
    }

    @Synchronized
    fun close() {
        runCatching { writer?.write("exit\n"); writer?.flush() }
        runCatching { process?.destroy() }
        process = null; writer = null; reader = null
    }

    companion object {
        private val SU_PATHS = listOf(
            "/system/bin/su", "/system/xbin/su", "/sbin/su", "/debug_ramdisk/su",
            "/data/adb/ksu/bin/su", "/data/adb/ap/bin/su", "/su/bin/su",
        )

        /** Root managers differ in where su lives; also try PATH. */
        fun suBinaryPresent(): Boolean {
            if (SU_PATHS.any { runCatching { File(it).exists() }.getOrDefault(false) }) return true
            val path = System.getenv("PATH") ?: return false
            return path.split(':').any { runCatching { File(it, "su").exists() }.getOrDefault(false) }
        }

        /** Single-quote for sh. Callers still validate values; this is defence in depth. */
        fun quote(s: String): String = "'" + s.replace("'", "'\\''") + "'"
    }
}
