package com.winlator.cmod.core

/**
 * Keeps a full-debug log readable: repeats of the same message (numbers ignored) are counted
 * instead of written, and each Wine function has a line budget that refills over time.
 * Lines that usually name the problem are never limited much. No Android code.
 */
class VnLogFilter(private val clock: () -> Long = System::currentTimeMillis) {
    private class Budget(var tokens: Double, var last: Long)

    private val seen = HashMap<String, Int>()
    private val budgets = HashMap<String, Budget>()
    private val dropped = HashMap<String, Int>()
    var written = 0L
        private set
    var suppressed = 0L
        private set

    @Synchronized
    fun accept(line: String): Boolean {
        val keep = decide(line)
        if (keep) written++ else suppressed++
        return keep
    }

    private fun decide(line: String): Boolean {
        if (OWN.any { line.startsWith(it) } || KEEP.any { line.contains(it) }) return true
        if (line.contains("src_getrange_cb")) return false
        val p = VnLogText.parse(line)
        if (p.function != null && p.level == "trace" && p.function in NOISE) return false
        val function = if (p.channel != null) "${p.level}:${p.channel}:${p.function}" else null
        if (ALWAYS.any { p.message.contains(it) } || p.channel == "msgbox") return count("$function|${VnLogText.template(p.message)}", 50)
        val key = (function ?: "") + "|" + VnLogText.template(p.message)
        val limit = when (p.level) {
            "err" -> 20
            "warn", "fixme" -> 5
            "trace" -> 8
            else -> 30
        }
        if (!count(key, limit)) return false
        if (function == null) return true
        val now = clock()
        val budget = budgets.getOrPut(function) { Budget(BURST, now) }
        budget.tokens = minOf(BURST, budget.tokens + (now - budget.last).coerceAtLeast(0) * PER_MS)
        budget.last = now
        if (budget.tokens < 1) {
            dropped.merge(function, 1, Int::plus)
            return false
        }
        budget.tokens -= 1
        return true
    }

    private fun count(key: String, limit: Int): Boolean {
        if (seen.size > MAX_KEYS) seen.clear()
        val n = (seen[key] ?: 0) + 1
        seen[key] = n
        if (n <= limit) return true
        dropped.merge(key, 1, Int::plus)
        return false
    }

    /** The most often suppressed messages, for the summary. */
    @Synchronized
    fun top(max: Int): List<Pair<String, Int>> =
        dropped.entries.sortedByDescending { it.value }.take(max).map { it.key.replace("|", " ").take(160) to it.value }

    private companion object {
        const val BURST = 3000.0
        const val PER_MS = 0.1 // 100 lines per second and function
        const val MAX_KEYS = 60_000
        val OWN = listOf("[vn", "[patches]", "[locale]", "[start] ", "[patchdll] ", "[fonts] ")
        /** Our own messages from Wine; each is printed at most a few times. */
        val KEEP = listOf("vnscreen: ", "vnfont: ")
        val ALWAYS = listOf("import_dll", "noexec", "Unhandled", "setjmp", "virtual_setup_exception")
        /** Trace functions that say nothing about a failure and fire thousands of times. */
        val NOISE = setOf("wg_parser_get_next_read_offset", "DDRAW_dump_members", "ExpandEnvironmentStringsW",
            "GetEnvironmentVariableW", "NtQueryInformationProcess", "StdMediaSample2_AddRef", "StdMediaSample2_Release",
            "StdMediaSample2_GetPointer", "SystemClockImpl_GetTime", "MediaEvent_GetEvent")
    }
}
