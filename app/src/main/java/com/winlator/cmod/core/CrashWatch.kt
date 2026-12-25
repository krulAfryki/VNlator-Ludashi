package com.winlator.cmod.core

/**
 * Notices that a program crashed: Wine prints "wine: Unhandled ... starting debugger..." with every log switched off.
 * No Android code. [clock] in milliseconds.
 */
class CrashWatch(private val clock: () -> Long) : Callback<String> {
    enum class Kind {
        /** Reads, writes or runs memory it must not. */
        MEMORY,
        /** The C library stopped the program, e.g. because a text did not fit the language settings. */
        INVALID_PARAMETER,
        INSTRUCTION, STACK, OTHER
    }

    private var kind: Kind? = null
    private var at = 0L

    override fun call(line: String) {
        val found = kindOf(line) ?: return
        synchronized(this) {
            kind = found
            at = clock()
        }
    }

    /** The crash that ended the session; one long before the end was a helper program's, and the game went on. */
    @Synchronized
    fun atEnd(): Kind? = kind.takeIf { clock() - at <= RECENT_MS }

    companion object {
        const val RECENT_MS = 120_000L

        fun kindOf(line: String): Kind? {
            val start = line.indexOf("wine: Unhandled ")
            if (start < 0 || !line.contains("starting debugger")) return null
            val what = line.substring(start + 16)
            return when {
                what.startsWith("page fault") -> Kind.MEMORY
                what.startsWith("exception 0xc0000417") -> Kind.INVALID_PARAMETER
                what.startsWith("illegal instruction") || what.startsWith("privileged instruction") -> Kind.INSTRUCTION
                what.startsWith("stack overflow") -> Kind.STACK
                // Ctrl+C and the like end console programs on purpose.
                what.startsWith("^C") -> null
                else -> Kind.OTHER
            }
        }
    }
}
