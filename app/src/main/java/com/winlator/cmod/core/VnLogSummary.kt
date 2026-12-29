package com.winlator.cmod.core

import java.util.Locale

/**
 * Watches every guest line (before filtering) and remembers what a report needs: errors, message
 * boxes, exceptions, missing files/DLLs/COM classes/fonts, movies, frame rate, and hints.
 * [observe] also returns short timeline lines (window shown, message box). No Android code.
 */
class VnLogSummary(private val clock: () -> Long = System::currentTimeMillis) {
    /** Counts keys, remembering the first example of each; capped. */
    class Counter(private val cap: Int = 200) {
        private val map = LinkedHashMap<String, Pair<String, Int>>()
        fun add(key: String, example: String = key): Boolean {
            val old = map[key]
            if (old == null && map.size >= cap) return false
            map[key] = (old?.first ?: example) to (old?.second ?: 0) + 1
            return old == null
        }
        val isEmpty get() = map.isEmpty()
        fun top(n: Int): List<Pair<String, Int>> = map.values.sortedByDescending { it.second }.take(n)
        fun inOrder(n: Int): List<Pair<String, Int>> = map.values.take(n)
        fun any(predicate: (String) -> Boolean) = map.values.any { predicate(it.first) }
    }

    private val startedAt = clock()
    val errors = Counter()
    val messageBoxes = Counter(40)
    val dialogs = Counter(40)
    val exceptions = Counter(40)
    val modules = Counter(60)
    val files = Counter(60)
    val classes = Counter(30)
    val fonts = Counter(30)
    val debugText = Counter(30)
    /** What the app and our patched Wine said about starting the game. */
    val notes = Counter(40)
    val movies = LinkedHashMap<String, LinkedHashSet<String>>()
    val decoders = LinkedHashSet<String>()
    private val mediaProblems = Counter(30)
    private val flags = LinkedHashSet<String>()
    private val windows = HashMap<String, String>()
    private var windowEvents = 0
    var windowShownByGame = false
        private set
    private val guestPids = HashSet<String>()
    private var frames = 0L
    private var frameSeconds = 0.0
    private var blankSeconds = 0.0
    private var longestBlank = 0.0
    private var blankRun = 0.0
    private var nameExceptions = 0
    private var fpsMin = Double.MAX_VALUE
    private var fpsMax = 0.0
    private var peakThread = ""
    private var peakThreadCpu = 0

    /** Facts from the header that the hints need (e.g. "packed exe", "japanese exe"). */
    @Synchronized
    fun flag(name: String) { flags.add(name) }

    @Synchronized
    fun observe(line: String): String? {
        if (NOTES.any { line.startsWith(it) } || line.contains("vnscreen: ") || line.contains("vnfont: "))
            notes.add(line.substringAfter("MESSAGE ").take(200))
        if (line.startsWith("[")) {
            if (line.startsWith("[vnperf]")) perf(line)
            if (line.startsWith("[locale]")) flags.add("japanese-locale-auto")
            if (line.startsWith("[vndebug] env FEX_SMCCHECKS=full")) flags.add("full-smc")
            return null
        }
        val p = VnLogText.parse(line)
        val msg = p.message
        if (p.level == null) {
            other(line)
            return null
        }
        if (msg.contains("Wine Mono is not installed")) flags.add("no-mono")
        if (msg.contains("Could not find Wine Gecko")) flags.add("no-gecko")
        if (p.level == "err") errors.add("${p.channel}:${p.function} ${VnLogText.template(msg)}", "${p.channel}:${p.function} ${VnLogText.redact(msg).take(200)}")
        when (p.channel) {
            "msgbox" -> VnLogText.wideString(line)?.let { text ->
                val clean = text.take(300)
                if (messageBoxes.add(clean)) return "[vnwin] message box: $clean"
            }
            "dialog" -> return dialog(msg)
            "seh" -> exception(p, msg)
            "module" -> module(msg)
            "file" -> missingFile(msg)
            "ole", "combase" -> CLSID.find(msg)?.let { classes.add(it.value) }
            "debugstr" -> debugString(msg)
            "loaddll" -> loaded(p.pid, msg)
            "x11drv" -> return window(p, msg)
            "virtual" -> if (msg.contains("noexec")) flags.add("noexec")
        }
        if (msg.contains("vnfont:")) font(msg)
        if (p.channel in MEDIA) media(p, msg)
        if (msg.contains("virtual_setup_exception")) flags.add("stack-overflow")
        if (msg.contains("noexec")) flags.add("noexec")
        if (p.level == "err" && p.channel == "ddraw") flags.add("ddraw-error")
        return null
    }

    private fun other(line: String) {
        if (line.startsWith("vnfont:")) font(line)
        if (line.contains("setjmp cookie mismatch")) flags.add("setjmp")
        if (line.contains("Unhandled exception") || line.contains("Unhandled page fault")) exceptions.add(VnLogText.template(line), line.take(200))
        if (line.contains("virtual_setup_exception")) flags.add("stack-overflow")
        if (line.startsWith("err:") && line.length < 400) errors.add(VnLogText.template(line), line)
        if (line.contains("VK_ERROR") || line.contains("Failed to create Vulkan")) flags.add("vulkan")
        if (line.contains("creating element \"")) {
            val element = line.substringAfter("creating element \"").substringBefore('"')
            if (element.startsWith("avdec_") || element.startsWith("protonvideo") || element.endsWith("demux") ||
                element.endsWith("parse") || element.endsWith("dec")) decoders.add(element)
        }
        if (line.contains(" ERROR ") && line.contains("gst")) mediaProblems.add(VnLogText.template(line.substringAfter(" ERROR ")), line.substringAfter(" ERROR ").take(200))
    }

    private fun dialog(msg: String): String? {
        val caption = msg.trimStart().startsWith("CAPTION ")
        if (!caption && !msg.trimStart().startsWith("L\"Static\"")) return null
        var text = VnLogText.wideString(msg) ?: return null
        if (!caption) text = VnLogText.wideString(msg, msg.indexOf('"', msg.indexOf("L\"") + 2) + 1) ?: return null
        if (text.isBlank()) return null
        val entry = (if (caption) "title: " else "text: ") + text.take(200)
        return if (dialogs.add(entry) && caption) "[vnwin] dialog $entry" else null
    }

    private fun exception(p: VnLogText.Line, msg: String) {
        if (p.function != "dispatch_exception" || !msg.startsWith("code=")) return
        val code = msg.substring(5).substringBefore(' ')
        if (code == "406d1388" && ++nameExceptions == ENDLESS_NAMES) flags.add("exception-loop")
        if (code.lowercase(Locale.ROOT) in BENIGN) return
        val name = msg.substringAfter('(', "").substringBefore(')')
        val address = msg.substringAfter("addr=", "")
        exceptions.add(code, "code=$code $name first addr=$address")
        if (code == "c0000005" && address.trim('0').isEmpty()) flags.add("exec-null")
        if (code == "c0000417") flags.add("invalid-parameter")
        if (code == "c0000096") flags.add("privileged-instruction")
    }

    private fun module(msg: String) {
        if (msg.contains("noexec")) { flags.add("noexec"); return }
        val failed = msg.indexOf("Failed to load module ")
        if (failed >= 0) {
            val name = VnLogText.wideString(msg, failed) ?: return
            // msacm.* are codec registry entries Wine probes on every start.
            if (name.lowercase(Locale.ROOT).let { it in OPTIONAL_DRIVERS || it.startsWith("msacm.") }) return
            modules.add(name.lowercase(Locale.ROOT), "$name (${msg.substringAfter("status=", "?")})")
        }
        val import = msg.indexOf("Library ")
        if (import >= 0 && msg.contains("not found")) {
            val name = msg.substring(import + 8).substringBefore(' ')
            flags.add("missing-import")
            modules.add(name.lowercase(Locale.ROOT), "$name needed by ${VnLogText.wideString(msg)?.substringAfterLast('\\')} (import)")
        }
    }

    private fun missingFile(msg: String) {
        if (!msg.contains("not found") && !msg.contains("Unable to create file")) return
        val path = (VnLogText.wideString(msg) ?: return).removePrefix("\\??\\")
        val lower = path.lowercase(Locale.ROOT)
        if (lower.startsWith("c:\\windows") || lower.endsWith(".manifest") || lower.endsWith(".local") || lower.endsWith("\\")) return
        if (lower.startsWith("\\") || lower.contains("\\device\\")) return
        // Every DLL is first looked for next to the program; a failed load is under missing modules.
        if (lower.endsWith(".dll") || lower.endsWith(".drv") || lower.endsWith(".acm") || "\\msacm." in lower) return
        files.add(lower, path)
    }

    private fun debugString(msg: String) {
        val text = msg.trim().trim('"').removeSuffix("\\n")
        if (text.isNotEmpty()) debugText.add(VnLogText.template(text), VnLogText.decodeWide(text).take(200))
    }

    private fun loaded(pid: String?, msg: String) {
        if (pid == null || !msg.contains("Loaded L\"")) return
        val path = VnLogText.wideString(msg) ?: return
        if (path.endsWith(".exe", true) && !path.startsWith("C:\\windows", true)) guestPids.add(pid)
    }

    private fun window(p: VnLogText.Line, msg: String): String? {
        if (p.function != "X11DRV_WindowPosChanged") return null
        val m = WINDOW.find(msg) ?: return null
        val (hwnd, left, top, right, bottom, style) = m.destructured
        val width = right.toInt() - left.toInt()
        val height = bottom.toInt() - top.toInt()
        val bits = style.toLong(16)
        val visible = bits and 0x10000000L != 0L
        if (!visible && hwnd !in windows) return null
        // Small child windows are dialog controls; large ones may be video or game views.
        if (width < 64 || height < 64 || bits and 0x40000000L != 0L && (width < 320 || height < 200)) return null
        val kind = (if (bits and 0x80000000L != 0L) "popup" else if (bits and 0x40000000L != 0L) "child" else "framed") +
            (if (bits and 0x20000000L != 0L) " minimized" else "")
        val state = "${if (visible) "shown" else "hidden"} ${width}x$height at $left,$top $kind style=$style"
        if (windows.put(hwnd, state) == state) return null
        if (visible && p.pid != null && p.pid in guestPids) windowShownByGame = true
        if (++windowEvents > MAX_WINDOW_EVENTS) return null
        return String.format(Locale.US, "[vnwin] t=%.1fs pid=%s hwnd=%s %s", (clock() - startedAt) / 1000.0, p.pid ?: "?", hwnd, state)
    }

    private fun font(msg: String) {
        val rest = msg.substringAfter("vnfont: ")
        if (rest.startsWith("missing ")) VnLogText.wideString(rest)?.let { fonts.add(it) }
    }

    private fun media(p: VnLogText.Line, msg: String) {
        if (msg.contains("L\"")) {
            var at = 0
            while (true) {
                val start = msg.indexOf("L\"", at)
                if (start < 0) break
                val text = VnLogText.wideString(msg, start) ?: break
                at = start + 2
                val path = MOVIE_IN_TEXT.find(text)?.value ?: continue
                val name = path.substringAfterLast('\\').takeLast(80)
                if (movies.size < 40 || name in movies) movies.getOrPut(name) { LinkedHashSet() }.add("${p.channel}:${p.function}")
            }
        }
        if ((p.level == "warn" || p.level == "fixme") && (msg.contains("Failed") || msg.contains("failed") || msg.contains("hr 0x") || msg.contains("Unsupported") || msg.contains("unsupported")))
            mediaProblems.add("${p.channel}:${p.function} ${VnLogText.template(msg)}", "${p.level}:${p.channel}:${p.function} ${msg.take(180)}")
    }

    private fun perf(line: String) {
        if (line.startsWith("[vnperf] x11 X11Metrics ")) {
            val seconds = SECONDS.find(line)?.groupValues?.get(1)?.toDoubleOrNull() ?: return
            val presents = PRESENT.find(line)?.groupValues?.get(1)?.toLongOrNull() ?: return
            if (seconds <= 0) return
            // Loading without a picture is counted apart: it would pull the average down.
            if (presents == 0L) {
                blankSeconds += seconds
                blankRun += seconds
                longestBlank = maxOf(longestBlank, blankRun)
                return
            }
            blankRun = 0.0
            frames += presents
            frameSeconds += seconds
            val fps = presents / seconds
            if (fps > 0.5) fpsMin = minOf(fpsMin, fps)
            fpsMax = maxOf(fpsMax, fps)
        } else if (line.startsWith("[vnperf] threads:")) {
            val m = THREAD.find(line) ?: return
            val cpu = m.groupValues[2].toInt()
            if (cpu > peakThreadCpu) { peakThreadCpu = cpu; peakThread = m.groupValues[1] }
        }
    }

    /** What of the hints a player can use, as names of [LastStart.Why]. */
    @Synchronized
    fun findings(): List<String> = listOfNotNull(
        LastStart.Why.NOEXEC.takeIf { "noexec" in flags }, LastStart.Why.VULKAN.takeIf { "vulkan" in flags },
        LastStart.Why.COM.takeIf { !classes.isEmpty }, LastStart.Why.FONTS.takeIf { !fonts.isEmpty }).map { it.name }

    fun hints(): List<String> {
        val out = ArrayList<String>()
        fun hint(condition: Boolean, text: String) { if (condition) out.add(text) }
        hint("missing-import" in flags, "A DLL the program imports is missing: install the runtime (Components) or restore the file.")
        hint("no-mono" in flags, "A .NET program needs Wine Mono, which is not installed.")
        hint("no-gecko" in flags, "The program shows HTML and needs Wine Gecko, which is not installed.")
        hint("noexec" in flags, "Code pages could not be made executable (noexec storage): move the game into the container or check the ntdll byte patch in [patches].")
        hint("stack-overflow" in flags || "exec-null" in flags || ("privileged-instruction" in flags && "packed-exe" in flags),
            "Crash pattern of a packed/protected or cracked exe under emulation: try the original exe, then the other emulator.")
        hint("invalid-parameter" in flags, "CRT invalid-parameter abort (0xc0000417): try the default locale if a Japanese locale is set.")
        hint("setjmp" in flags, "setjmp cookie mismatch: a GStreamer image decoder aborted the process (jpegdec/pngdec must stay disabled).")
        hint("ddraw-error" in flags, "DirectDraw errors: try the cnc-ddraw or dd7to9 wrapper.")
        hint("vulkan" in flags, "Vulkan errors: try another graphics driver or DXVK version.")
        hint(!fonts.isEmpty, "Missing fonts: install the Japanese font pack (Settings, Fonts).")
        hint("japanese-exe-no-ja-locale" in flags, "The exe is Japanese and the shortcut or container sets another locale. Only a problem if text is garbled or shows ????: then clear the locale in the shortcut.")
        hint(!classes.isEmpty, "A COM class is not registered: a codec or component is missing.")
        hint(messageBoxes.any { it.contains("registry", true) || it.contains("レジストリ") },
            "A message mentions the registry: import the game's .reg file (32-bit game).")
        hint("exception-loop" in flags, "A thread raises the thread name exception endlessly (Wine ARM64EC RtlRaiseException): check that [patches] lists no ntdll.dll problem.")
        hint("full-smc" in flags, "The FEX preset checks for changed code before every block (FEX_SMCCHECKS=full): very slow, only for packed programs. Use Intermediate or Performance.")
        hint("no-window" in flags, "No game window appeared: read the [vnproc] thread states (spinning = emulator/protection, waiting = missing file or deadlock).")
        hint(exceptions.any { it.startsWith("code=c0000005") } && "packed-exe" !in flags,
            "Access violations: try the other emulator (FEXCore/WoWBox64) or a safer preset.")
        return out
    }

    /** The summary block; every line starts with [vnsummary]. */
    @Synchronized
    fun render(reason: String, filter: VnLogFilter?): List<String> {
        val out = ArrayList<String>()
        fun add(text: String) { out.add("[vnsummary] ${VnLogText.redact(text)}") }
        fun section(title: String, entries: List<Pair<String, Int>>) {
            if (entries.isEmpty()) return
            add("$title:")
            for ((text, count) in entries) add(if (count > 1) "  ${count}x $text" else "  $text")
        }
        add("ended: $reason after ${(clock() - startedAt) / 1000}s; game window seen=${if (windowShownByGame) "yes" else "no"}")
        for (h in hints()) add("hint: $h")
        section("start notes", notes.inOrder(20))
        section("message boxes", messageBoxes.inOrder(10))
        section("dialog texts", dialogs.inOrder(12))
        section("exceptions", exceptions.top(8))
        section("top errors", errors.top(15))
        section("missing modules", modules.inOrder(20))
        section("COM classes not registered", classes.inOrder(10))
        section("missing fonts", fonts.inOrder(10))
        section("files not found", files.inOrder(25))
        section("program debug output", debugText.inOrder(10))
        for ((name, apis) in movies) add("movie: $name via ${apis.take(4).joinToString()}")
        if (decoders.isNotEmpty()) add("gstreamer elements: ${decoders.take(20).joinToString()}")
        section("media warnings", mediaProblems.top(10))
        if (frameSeconds > 0) add(String.format(Locale.US, "fps (X server presents): avg=%.1f min=%.1f max=%.1f over %.0fs",
            frames / frameSeconds, if (fpsMin == Double.MAX_VALUE) 0.0 else fpsMin, fpsMax, frameSeconds))
        if (blankSeconds >= 5) add(String.format(Locale.US, "no new picture: %.0fs in all, longest %.0fs", blankSeconds, longestBlank))
        if (peakThreadCpu > 0) add("busiest thread: $peakThread $peakThreadCpu% of one core")
        if (filter != null) {
            add("log lines written=${filter.written} suppressed=${filter.suppressed}")
            section("most repeated (suppressed)", filter.top(8))
        }
        return out
    }

    private companion object {
        val NOTES = listOf("[start] ", "[patchdll] ", "[fonts] ")
        const val MAX_WINDOW_EVENTS = 200
        /** A program names a few hundred threads at most. */
        const val ENDLESS_NAMES = 5000
        val MEDIA = setOf("quartz", "wmvcore", "mfplat", "mf", "mfreadwrite", "mfmediaengine", "mci", "avifile", "msvideo", "amstream", "qasf")
        /** Debug strings, thread names, C++ exceptions, RPC notices: normal in working games. */
        val BENIGN = setOf("40010006", "4001000a", "406d1388", "e06d7363", "6ba", "80000003", "80000004")
        val OPTIONAL_DRIVERS = setOf("winemac.drv", "winewayland.drv")
        val CLSID = Regex("""class \{[0-9a-fA-F-]{36}\} not registered""")
        val WINDOW = Regex("""win (0x[0-9a-f]+)/[0-9a-f]+ new_rects \{ window \((-?\d+),(-?\d+)\)-\((-?\d+),(-?\d+)\).*? style ([0-9a-f]{8})""")
        val MOVIE_IN_TEXT = Regex("""[^"*?<>|]*\.(mpg|mpeg|m1v|m2v|wmv|avi|mp4|m4v|mov|webm|ogv|mkv|asf)\b""", RegexOption.IGNORE_CASE)
        val SECONDS = Regex("""seconds=([0-9.]+)""")
        val PRESENT = Regex(""" present=(\d+)""")
        val THREAD = Regex("""threads: (.+?) (\d+)%;""")
    }
}
