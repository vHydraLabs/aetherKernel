package dev.aether.kernelmanager.auto

/**
 * Frames per second of the app on screen, from SurfaceFlinger's own frame
 * timeline: `dumpsys SurfaceFlinger --list` names the layers, and
 * `dumpsys SurfaceFlinger --latency <layer>` gives, for a layer's last frames,
 * "desired present, actual present, frame ready" times in ns (SurfaceFlinger.cpp
 * dumpStats / Layer::dumpFrameStats, lineage-24.0). A frame counts once its
 * actual present time is known; the rate is new frames over the time between
 * two samples. Needs root (dumpsys SurfaceFlinger needs the DUMP permission).
 */
object Fps {
    private val LAYER = Regex("""RequestedLayerState\{(.+?)(?= parentId=| relativeParentId=| mirrorId=| !handle| z=| layerStack=|\}$)""")

    /** Layers of [pkg]: its activity windows and SurfaceViews (games draw into these). */
    fun layersOf(list: String, pkg: String): List<String> =
        list.lineSequence().mapNotNull { LAYER.find(it.trim())?.groupValues?.get(1) }
            .filter { n -> n.contains("$pkg/") && !n.startsWith("Bounds for") && !n.contains("Background for") }
            .distinct().sortedByDescending { it.startsWith("SurfaceView") }.take(6).toList()

    /** Present times (ns) of the frames in one `--latency` dump; pending frames left out. */
    fun presentTimes(latency: String): List<Long> =
        latency.lineSequence().drop(1).mapNotNull { l ->
            val p = l.trim().split(Regex("\\s+"))
            if (p.size != 3) return@mapNotNull null
            val actual = p[1].toLongOrNull() ?: return@mapNotNull null
            actual.takeIf { it in 1 until Long.MAX_VALUE }
        }.toList()

    /** Frames shown after [since] (ns) and the newest present time. */
    fun newFrames(times: List<Long>, since: Long): Pair<Int, Long> =
        times.count { it > since } to (times.maxOrNull() ?: since)

    fun rate(frames: Int, elapsedNs: Long): Int =
        if (elapsedNs <= 0) 0 else ((frames * 1_000_000_000.0) / elapsedNs).toInt().coerceIn(0, 240)
}
