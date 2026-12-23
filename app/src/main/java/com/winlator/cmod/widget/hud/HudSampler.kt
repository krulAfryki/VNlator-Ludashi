package com.winlator.cmod.widget.hud

import com.winlator.cmod.core.VnLogProc
import java.io.File
import java.util.Locale

/**
 * What the game and the app do to the processor, from /proc of our own processes. Android hides the load of a core
 * (/proc/stat) from apps, so the load of a core is what our threads used while they last ran there; other apps are
 * not in it. No Android code.
 */
class HudSampler(private val root: File = File("/proc"), private val cores: Int = Runtime.getRuntime().availableProcessors()) {
    class Busy(val process: String, val thread: String, val percent: Int, val core: Int)
    class Load(
        /** Percent per core. */
        val perCore: IntArray,
        /** Percent of all cores together. */
        val total: Int,
        /** The busiest thread of a Windows program: 100 % means the game cannot go faster on this core. */
        val busy: Busy?,
        val gameMemoryMb: Int,
        val movie: String?,
        /** Graphics DLLs per program. */
        val graphics: Map<Int, Set<String>>,
    )

    private class Task(val name: String, val ticks: Long, val core: Int)

    private var before = emptyMap<Int, Long>()
    private var beforeNs = 0L
    private val graphics = HashMap<Int, Set<String>>()
    private var graphicsNs = 0L

    private fun read(file: File): String? = try { file.readText() } catch (e: Exception) { null }

    /** Null on the first call: there is nothing to compare with yet. */
    fun sample(nowNs: Long): Load? {
        val ticks = HashMap<Int, Long>()
        val used = DoubleArray(cores)
        val names = ArrayList<String>()
        val programs = ArrayList<Int>()
        var busy: Busy? = null
        var memory = 0L
        val seconds = (nowNs - beforeNs) / 1e9
        for (dir in root.listFiles().orEmpty()) {
            val pid = dir.name.toIntOrNull() ?: continue
            val command = read(File(dir, "cmdline"))?.substringBefore('\u0000')?.trim() ?: continue
            val process = command.substringAfterLast('\\').substringAfterLast('/')
            val game = process.lowercase(Locale.ROOT).let { it.endsWith(".exe") && it !in VnLogProc.SYSTEM }
            if (game) {
                programs.add(pid)
                // statm: size resident shared …, in pages
                read(File(dir, "statm"))?.split(' ')?.getOrNull(1)?.toLongOrNull()?.let { memory += it * PAGE_KB / 1024 }
            }
            for (file in File(dir, "task").listFiles().orEmpty()) {
                val tid = file.name.toIntOrNull() ?: continue
                val task = parse(read(File(file, "stat")) ?: continue) ?: continue
                ticks[tid] = task.ticks
                if (game) names.add(task.name)
                val delta = task.ticks - (before[tid] ?: if (before.isEmpty()) task.ticks else 0)
                if (delta <= 0 || seconds <= 0) continue
                val percent = delta * 100.0 / (TICKS * seconds)
                if (task.core in used.indices) used[task.core] += percent
                if (game && percent > (busy?.percent ?: 0)) busy = Busy(process, task.name, percent.toInt(), task.core)
            }
        }
        if (nowNs - graphicsNs > 5e9 || programs.any { it !in graphics }) {
            graphicsNs = nowNs
            graphics.keys.retainAll(programs.toSet())
            for (pid in programs) graphics[pid] = graphicsDlls(File(root, "$pid/maps"))
        }
        val first = before.isEmpty()
        before = ticks
        beforeNs = nowNs
        if (first) return null
        return Load(IntArray(cores) { minOf(100, used[it].toInt()) }, minOf(100, (used.sum() / cores).toInt()), busy,
            memory.toInt(), movie(names), HashMap(graphics))
    }

    companion object {
        /** Clock ticks per second of /proc/<pid>/stat: 100 on every Android device. */
        private const val TICKS = 100
        private const val PAGE_KB = 4

        private fun parse(stat: String): Task? {
            val open = stat.indexOf('('); val close = stat.lastIndexOf(')')
            if (open < 0 || close < open || close + 2 >= stat.length) return null
            val f = stat.substring(close + 2).trim().split(' ')
            if (f.size < 37) return null
            return Task(stat.substring(open + 1, close), (f[11].toLongOrNull() ?: return null) + (f[12].toLongOrNull() ?: return null),
                f[36].toIntOrNull() ?: -1)
        }

        private val GRAPHICS = Regex("""/(ddraw|d3d8|d3d9|d3d10core|d3d11|d3d12|wined3d|opengl32)\.dll$""", RegexOption.IGNORE_CASE)

        internal fun graphicsDlls(maps: File): Set<String> = try {
            maps.useLines { lines -> lines.mapNotNull { GRAPHICS.find(it)?.groupValues?.get(1)?.lowercase(Locale.ROOT) }.toSet() }
        } catch (e: java.io.IOException) { emptySet() }

        private val CODECS = mapOf("h264" to "H.264", "hevc" to "H.265", "mpeg4" to "MPEG-4", "msmpeg4" to "MPEG-4", "wmv1" to "WMV7", "wmv2" to "WMV8",
            "wmv3" to "WMV9", "vc1" to "VC-1", "vp8" to "VP8", "vp9" to "VP9", "theora" to "Theora", "mjpeg" to "MJPEG")
        private val FILES = listOf("mpegpsdemux" to "MPEG", "asfdemux" to "WMV", "avidemux" to "AVI", "qtdemux" to "MP4", "oggdemux" to "Ogg",
            "matroskademux" to "MKV/WebM", "flvdemux" to "FLV")
        private val QUEUE = Regex("""multiqueue(\d+):src""")
        private val DECODER = Regex("""av:([a-z0-9]+):df\d+""")

        /**
         * The movie Wine plays now, from the names of GStreamer's and FFmpeg's threads, or null. Two streams of one
         * file (picture and sound) or a video decoder are a movie; one stream alone is most likely music.
         * Movies that the game decodes itself cannot be seen here.
         */
        internal fun movie(threads: List<String>): String? {
            val codec = threads.firstNotNullOfOrNull { DECODER.matchEntire(it)?.groupValues?.get(1) }
            val streams = threads.mapNotNull { QUEUE.matchEntire(it)?.groupValues?.get(1) }.groupingBy { it }.eachCount()
            if (codec == null && streams.values.none { it >= 2 }) return null
            val format = codec?.let { CODECS[it] ?: it.uppercase(Locale.ROOT) }
            val file = FILES.firstOrNull { (name, _) -> threads.any { it.startsWith(name) } }?.second?.takeUnless { format.orEmpty().startsWith(it) }
            return listOfNotNull(file, format).joinToString(" ").ifEmpty { "playing" }
        }

        /** What a window is drawn with: "DDraw", "D3D9", "OpenGL", "GDI"... [alone]: the program draws in no other way. */
        internal fun api(source: FrameSource, dlls: Set<String>, alone: Boolean): String {
            val engine = source.engine.lowercase(Locale.ROOT)
            val dxvk = "dxvk" in engine || "vkd3d" in engine
            val direct3d = when {
                "d3d12" in dlls && "vkd3d" in engine -> "D3D12"
                // Wine's own DirectDraw draws with wined3d. Without wined3d it is a wrapper that loads Direct3D itself:
                // the game still uses DirectDraw.
                "ddraw" in dlls && "d3d11" !in dlls && (!dxvk || "wined3d" !in dlls) -> "DDraw"
                "d3d8" in dlls -> "D3D8"
                "d3d9" in dlls -> "D3D9"
                "d3d11" in dlls -> "D3D11"
                "d3d10core" in dlls -> "D3D10"
                else -> null
            }
            return when {
                dxvk -> direct3d ?: "Vulkan"
                source.kind == FrameSource.Kind.SOFTWARE -> if (alone && "ddraw" in dlls && "wined3d" in dlls) "DDraw" else "GDI"
                "wined3d" in dlls -> direct3d ?: "D3D"
                "opengl32" in dlls -> "OpenGL"
                else -> direct3d ?: "Vulkan"
            }
        }
    }
}
