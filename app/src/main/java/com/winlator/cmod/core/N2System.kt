package com.winlator.cmod.core

import java.io.File

/**
 * Nitro+'s N2System. Its buttons react late with esync (Hanachirasu), which loses a signal when an event is reset
 * right after SetEvent (tools/vnlab/repro/esync-events.c), so the engine runs without it.
 */
object N2System {
    const val ID = "n2system"

    /** By the program's version info, for folders whose file names do not tell ("Nitroplus system 2"). */
    @JvmStatic
    fun isProgram(exe: File): Boolean =
        VnLogPe.read(exe).version["InternalName"]?.startsWith("Nitroplus system", ignoreCase = true) == true

    /**
     * Sets WINEESYNC=0 for an N2System game and says whether it did. A value already there is replaced: container
     * defaults and the shortcut editor write WINEESYNC=1 without the user choosing it. The shortcut extra
     * n2EsyncFix=0 ([fix]) keeps it.
     */
    @JvmStatic
    fun turnEsyncOff(env: EnvVars, isN2System: Boolean, fix: String): Boolean {
        if (!isN2System || fix == "0") return false
        env.put("WINEESYNC", "0")
        return true
    }
}
