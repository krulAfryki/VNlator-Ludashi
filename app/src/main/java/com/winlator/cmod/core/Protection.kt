package com.winlator.cmod.core

import com.winlator.cmod.R
import java.io.File
import java.util.Locale

/**
 * Recognises copy protection that is known not to work here, so that a game that does not start gets an honest
 * explanation. It only informs: the start is never blocked and nothing is worked around.
 */
enum class Protection(val label: String, val text: Int) {
    STEAM("Steam DRM", R.string.vn_protect_steam),
    SOFT_DENCHI("Soft-Denchi", R.string.vn_protect_softdenchi),
    SAFEDISC("SafeDisc", R.string.vn_protect_disc),
    STARFORCE("StarForce", R.string.vn_protect_disc),
    ALPHA_ROM("Alpha-ROM", R.string.vn_protect_disc),
    RING("Ring Protect", R.string.vn_protect_disc);

    companion object {
        private val SAFEDISC_FILES = setOf("00000001.tmp", "clcd32.dll", "clokspl.exe", "secdrv.sys")
        private val NEEDLES = linkedMapOf("ucopgdlg" to SOFT_DENCHI, "ucmansvc" to SOFT_DENCHI, "softdenchi" to SOFT_DENCHI,
            "settec0000" to ALPHA_ROM, "\\settec" to ALPHA_ROM)

        /** Reads the headers, the folder's file names and then the program's text: call off the main thread for big files. */
        @JvmStatic
        fun of(exe: File?): Protection? {
            val sections = ExeFile.read(exe)?.sections?.map { it.name.lowercase(Locale.ROOT) } ?: return null
            if (".bind" in sections) return STEAM
            if (sections.any { it == "stxt371" || it == "stxt774" }) return SAFEDISC
            if (sections.any { it.startsWith(".sforce") || it == ".brick" }) return STARFORCE
            val files = exe?.parentFile?.list()?.map { it.lowercase(Locale.ROOT) } ?: emptyList()
            return when {
                files.any { it in SAFEDISC_FILES } -> SAFEDISC
                "protect.pro" in files -> RING
                "sdmeter.exe" in files || files.any { it.startsWith("ucopgdlg") } -> SOFT_DENCHI
                else -> DDrawAdvisor.findText(exe, NEEDLES.keys.toList())?.let { NEEDLES[it] }
            }
        }
    }
}
