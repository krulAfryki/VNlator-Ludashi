package com.winlator.cmod.core

import com.winlator.cmod.container.Shortcut
import org.json.JSONArray
import org.json.JSONObject

/**
 * The "Last start" list of a game's page: how the last failed start ended and what was noticed on the way. Gathered with
 * every log switched off, kept in the shortcut (the app restarts after a session), shown only when the start failed.
 * It only informs; every action needs a tap.
 */
object LastStart {
    const val EXTRA = "lastStart"
    /** Leaving within this time after a hang or an empty picture was noticed counts as giving up. */
    const val GAVE_UP_MS = 180_000L
    /** Leaving by hand before this, without a window, says nothing: the player may only have changed their mind. */
    private const val PATIENCE_S = 30L
    private const val MAX_REASONS = 3

    enum class End { CRASH, MESSAGE, EARLY, NO_WINDOW, HUNG, NO_PICTURE }

    /** A line of Wine that says why something could not be loaded or done. */
    data class Line(val kind: Kind, val a: String, val b: String = "") {
        enum class Kind { GAME_DLL, BAD_DLL, WINE_FUNCTION, LOAD_FAILED, PREFIX, NOT_STARTED }
    }

    /** Collects those lines from the guest output (printed with every log off). */
    class Lines : Callback<String> {
        private val found = LinkedHashSet<Line>()

        override fun call(line: String) {
            val parsed = parse(line) ?: return
            synchronized(found) { if (found.size < 4) found.add(parsed) }
        }

        fun list(): List<Line> = synchronized(found) { found.toList() }

        companion object {
            private val NOT_FOUND = Regex("""import_dll Library (\S+) \(which is needed by L"([^"]+)"\) not found""")
            private val FAILED = Regex("""import_dll Loading library (\S+) \(which is needed by L"([^"]+)"\) failed \(error ([0-9a-fA-F]+)\)""")
            private val STUB = Regex("""wine: Call from \S+ to unimplemented function (\S+?), aborting""")
            private val MAIN = Regex("""wine: failed to create main module for .*, status ([0-9a-fA-F]+)""")

            /** Android's loader refused to start Wine at all: a damaged or incomplete set of system files. */
            private val LINKER = Regex("""CANNOT LINK EXECUTABLE (.+)""")

            fun parse(line: String): Line? {
                LINKER.find(line)?.let { return Line(Line.Kind.NOT_STARTED, it.groupValues[1].take(240)) }
                if (line.contains("import_dll")) {
                    NOT_FOUND.find(line)?.let { m ->
                        // Runtimes the app knows are reported by [MissingRuntime]; Wine's own programs are not the game.
                        if (isWindowsFile(m.groupValues[2]) || MissingRuntime.match(line) != null) return null
                        return Line(Line.Kind.GAME_DLL, m.groupValues[1], fileName(m.groupValues[2]))
                    }
                    val m = FAILED.find(line) ?: return null
                    if (isWindowsFile(m.groupValues[2])) return null
                    return Line(Line.Kind.BAD_DLL, m.groupValues[1], m.groupValues[3])
                }
                if (!line.contains("wine: ")) return null
                STUB.find(line)?.let { return Line(Line.Kind.WINE_FUNCTION, it.groupValues[1]) }
                MAIN.find(line)?.let { return Line(Line.Kind.LOAD_FAILED, it.groupValues[1]) }
                return if (line.contains("wine: could not load kernel32.dll")) Line(Line.Kind.PREFIX, "") else null
            }

            private fun isWindowsFile(path: String) = path.replace("\\\\", "\\").startsWith("C:\\windows", true)
            private fun fileName(path: String) = path.replace("\\\\", "\\").substringAfterLast('\\')
        }
    }

    /** What is known when a session ends. */
    data class Facts(
        val seconds: Long,
        /** The game ended on its own, not by the player. */
        val byItself: Boolean,
        val windowSeen: Boolean,
        val crash: CrashWatch.Kind? = null,
        val message: String? = null,
        val missing: MissingRuntime.Suggestion? = null,
        val lines: List<Line> = emptyList(),
        /** Milliseconds since an endless loop or a hang was noticed, or -1. */
        val sinceHang: Long = -1,
        /** The same for an empty picture. */
        val sinceEmpty: Long = -1,
        val ddraw: Boolean = false,
        val locale: String = "",
        /** [StartHelp.Setup.key] of the settings this session ran with. */
        val setup: String = "",
        val findings: List<String> = emptyList()
    )

    data class Report(val end: End, val facts: Facts)

    /** How a session failed, or null for a normal one. */
    fun ending(f: Facts): End? {
        val said = f.message?.let { GameMessage.kindOf(it) }
        // Wine could not load a part of the program, and no window ever came.
        val blocked = !f.windowSeen && (f.missing != null || f.lines.isNotEmpty())
        return when {
            f.crash != null -> End.CRASH
            said != null && f.seconds * 1000 <= GameMessage.START_MS -> End.MESSAGE
            !f.byItself && f.sinceHang in 0..GAVE_UP_MS -> End.HUNG
            !f.byItself && f.sinceEmpty in 0..GAVE_UP_MS -> End.NO_PICTURE
            f.byItself && f.seconds * 1000 < LastSession.QUICK_EXIT_MS -> End.EARLY
            !f.windowSeen && (f.byItself || blocked || f.seconds >= PATIENCE_S) -> End.NO_WINDOW
            else -> null
        }
    }

    // The order is the strength of a reason: what comes first explains the failure best.
    enum class Why {
        EXE_GONE, UNREADABLE, DAMAGED, DISK_FULL, NOT_STARTED, MESSAGE, COMPONENT, BAD_DLL, GAME_DLL, WINE_FUNCTION, OLD_PROGRAM, PREFIX,
        PROTECTION, TOOL, PATCH_FOLDER, NOT_UNPACKED, UNFINISHED, EMPTY_FILES, GARBLED, NAMES, LOCALE, LOAD_FAILED, DDRAW,
        INSTALLER, LONG_PATH, NOEXEC, VULKAN, COM, FONTS
    }

    data class Reason(val why: Why, val a: String = "", val b: String = "")

    /** With one of these another emulator setting cannot help. */
    private val NOT_THE_EMULATOR = setOf(Why.EXE_GONE, Why.UNREADABLE, Why.DAMAGED, Why.DISK_FULL, Why.NOT_STARTED, Why.MESSAGE, Why.COMPONENT,
        Why.BAD_DLL, Why.GAME_DLL, Why.OLD_PROGRAM, Why.PREFIX, Why.TOOL, Why.PATCH_FOLDER, Why.NOT_UNPACKED, Why.UNFINISHED,
        Why.EMPTY_FILES)

    fun mayTryNextSetup(report: Report, reasons: List<Reason>): Boolean =
        report.end != End.MESSAGE && reasons.none { it.why in NOT_THE_EMULATOR }

    /** The strongest reasons, [files] being what the game's files show now. */
    fun reasons(report: Report, files: List<Reason>): List<Reason> {
        val f = report.facts
        val out = ArrayList(files)
        f.message?.let { said ->
            val readable = GameMessage.readable(said)
            if (GameMessage.kindOf(said) != null) out.add(Reason(Why.MESSAGE, said))
            else if (readable != null && !f.locale.startsWith("ja_")) out.add(Reason(Why.GARBLED, readable))
        }
        f.missing?.let { out.add(Reason(Why.COMPONENT, it.label, it.dll)) }
        for (line in f.lines) out.add(when (line.kind) {
            Line.Kind.GAME_DLL -> Reason(Why.GAME_DLL, line.a, line.b)
            Line.Kind.BAD_DLL -> Reason(Why.BAD_DLL, line.a)
            Line.Kind.WINE_FUNCTION -> Reason(Why.WINE_FUNCTION, line.a)
            Line.Kind.LOAD_FAILED -> Reason(Why.LOAD_FAILED, line.a)
            Line.Kind.PREFIX -> Reason(Why.PREFIX)
            Line.Kind.NOT_STARTED -> Reason(Why.NOT_STARTED, line.a)
        })
        if (f.crash == CrashWatch.Kind.INVALID_PARAMETER && f.locale.startsWith("ja_")) out.add(Reason(Why.LOCALE))
        if (f.ddraw && report.end != End.MESSAGE) out.add(Reason(Why.DDRAW))
        for (id in f.findings) Why.entries.firstOrNull { it.name == id }?.let { out.add(Reason(it)) }
        return out.distinctBy { it.why }.sortedBy { it.why }.take(MAX_REASONS)
    }

    fun toJson(r: Report): String = with(r.facts) {
        val o = JSONObject().put("end", r.end.name).put("seconds", seconds).put("byItself", byItself).put("window", windowSeen)
            .put("ddraw", ddraw).put("locale", locale).put("setup", setup)
        crash?.let { o.put("crash", it.name) }
        message?.let { o.put("message", it) }
        missing?.let { o.put("missing", JSONArray(listOf(it.dll, it.neededBy, it.component, it.label))) }
        if (lines.isNotEmpty()) o.put("lines", JSONArray(lines.map { JSONArray(listOf(it.kind.name, it.a, it.b)) }))
        if (findings.isNotEmpty()) o.put("findings", JSONArray(findings))
        // One line: the shortcut file is read line by line.
        o.toString()
    }

    fun fromJson(text: String): Report? = try {
        val o = JSONObject(text)
        fun list(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getString(it) }
        val missing = list(o.optJSONArray("missing")).takeIf { it.size == 4 }?.let { MissingRuntime.Suggestion(it[0], it[1], it[2], it[3]) }
        val lineArray = o.optJSONArray("lines")
        val lines = (0 until (lineArray?.length() ?: 0)).map { i ->
            val l = list(lineArray!!.getJSONArray(i))
            Line(Line.Kind.valueOf(l[0]), l[1], l[2])
        }
        Report(End.valueOf(o.getString("end")), Facts(o.getLong("seconds"), o.getBoolean("byItself"), o.getBoolean("window"),
            CrashWatch.Kind.entries.firstOrNull { it.name == o.optString("crash") }, o.optString("message").ifEmpty { null },
            missing, lines, ddraw = o.optBoolean("ddraw"), locale = o.optString("locale"), setup = o.optString("setup"),
            findings = list(o.optJSONArray("findings"))))
    } catch (e: org.json.JSONException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }

    @JvmStatic
    fun read(shortcut: Shortcut): Report? = shortcut.getExtra(EXTRA).takeIf { it.isNotEmpty() }?.let(::fromJson)

    fun store(shortcut: Shortcut, report: Report?) {
        val text = report?.let(::toJson)
        if (text == null && shortcut.getExtra(EXTRA).isEmpty()) return
        shortcut.putExtra(EXTRA, text)
        shortcut.saveData()
    }

    /**
     * Follows one session of [shortcut] and keeps its report. A hang or a missing window is written at once, because the
     * player may close the whole app instead of the game. [clock] in milliseconds.
     */
    class Recorder(private val shortcut: Shortcut, private val clock: () -> Long) {
        val lines = Lines()
        private var startedAt = -1L
        private var hangAt = -1L
        private var emptyAt = -1L
        private var missing: MissingRuntime.Suggestion? = null
        private var provisional: End? = null
        private var done = false

        /** The program is about to start: what was noted about the start before is out of date. */
        fun start(setup: String, locale: String) {
            startedAt = clock()
            this.setup = setup
            this.locale = locale
            store(shortcut, null)
        }

        private var setup = ""
        private var locale = ""

        fun missing(suggestion: MissingRuntime.Suggestion) { if (missing == null) missing = suggestion }

        fun hung() {
            hangAt = clock()
            provisionally(End.HUNG)
        }

        fun emptyPicture() { emptyAt = clock() }

        fun noWindow() = provisionally(End.NO_WINDOW)

        fun windowSeen() {
            if (provisional != End.NO_WINDOW || done) return
            provisional = null
            store(shortcut, null)
        }

        private fun provisionally(end: End) {
            if (done || startedAt < 0) return
            provisional = end
            store(shortcut, Report(end, facts(false, end == End.HUNG, null, null, false, emptyList())))
        }

        private fun facts(byItself: Boolean, windowSeen: Boolean, crash: CrashWatch.Kind?, message: GameMessage?, ddraw: Boolean,
                          findings: List<String>): Facts {
            val now = clock()
            val duration = now - startedAt
            return Facts(duration / 1000, byItself, windowSeen, crash, message?.let { it.garbled() ?: it.atEnd(duration) }, missing,
                lines.list(), if (hangAt < 0) -1 else now - hangAt, if (emptyAt < 0) -1 else now - emptyAt, ddraw, locale, setup, findings)
        }

        /** The session is over. Only the first call counts. */
        fun end(byItself: Boolean, windowSeen: Boolean, crash: CrashWatch.Kind?, message: GameMessage, ddraw: Boolean,
                findings: List<String>) {
            if (done || startedAt < 0) return
            done = true
            val facts = facts(byItself, windowSeen, crash, message, ddraw, findings)
            store(shortcut, ending(facts)?.let { Report(it, facts) })
        }
    }
}
