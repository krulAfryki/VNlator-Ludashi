package com.winlator.cmod.core

import com.winlator.cmod.R
import java.io.File
import java.util.Locale

/**
 * Recognises copy protection that does not work here or needs a step by the player, so that a game that does not start
 * gets an honest explanation. It only informs: the start is never blocked and nothing is worked around.
 */
enum class Protection(val label: String, val text: Int) {
    STEAM("Steam DRM", R.string.vn_protect_steam),
    SOFT_DENCHI("Soft-Denchi", R.string.vn_protect_softdenchi),
    SAFEDISC("SafeDisc", R.string.vn_protect_disc),
    STARFORCE("StarForce", R.string.vn_protect_disc),
    ALPHA_ROM("Alpha-ROM", R.string.vn_protect_disc),
    RING("Ring Protect", R.string.vn_protect_disc),
    SECUROM("SecuROM", R.string.vn_protect_disc),
    PROTECTDISC("ProtectDISC", R.string.vn_protect_disc),
    PLAY_DRM("PlayDRM", R.string.vn_protect_playdrm);

    companion object {
        private val SAFEDISC_FILES = setOf("00000001.tmp", "clcd32.dll", "clokspl.exe", "secdrv.sys")
        private val STARFORCE_FILES = setOf("protect.x86", "protect.x64")
        private val SECUROM_FILES = setOf("cms16.dll", "cms_95.dll", "cms_nt.dll", "cms32_95.dll", "cms32_nt.dll")
        private val SECUROM_SECTIONS = setOf(".securom", ".dsstext", ".cms_t", ".cmd_d")
        private val NEEDLES = linkedMapOf("ucopgdlg" to SOFT_DENCHI, "ucmansvc" to SOFT_DENCHI, "softdenchi" to SOFT_DENCHI,
            "settec0000" to ALPHA_ROM, "\\settec" to ALPHA_ROM, "phdid.exe" to PLAY_DRM)

        /** Reads the headers, the folder's file names and then the program's text: call off the main thread for big files. */
        @JvmStatic
        fun of(exe: File?): Protection? {
            val sections = ExeFile.read(exe)?.sections?.map { it.name.lowercase(Locale.ROOT) } ?: return null
            if (".bind" in sections) return STEAM
            if (sections.any { it == "stxt371" || it == "stxt774" }) return SAFEDISC
            if (sections.any { it.startsWith(".sforce") || it == ".brick" }) return STARFORCE
            if (sections.any { it in SECUROM_SECTIONS }) return SECUROM
            if (".vob.pcd" in sections) return PROTECTDISC
            val folder = exe?.parentFile
            val files = folder?.list()?.map { it.lowercase(Locale.ROOT) } ?: emptyList()
            return when {
                files.any { it in SAFEDISC_FILES } -> SAFEDISC
                files.any { it in STARFORCE_FILES } -> STARFORCE
                files.any { it in SECUROM_FILES } -> SECUROM
                "vob-pcd.key" in files -> PROTECTDISC
                "protect.pro" in files -> RING
                "sdmeter.exe" in files || files.any { it.startsWith("ucopgdlg") } -> SOFT_DENCHI
                "phdid.exe" in files || File(folder, "data/phdid.exe").isFile || File(folder, "data/Phdid.exe").isFile -> PLAY_DRM
                else -> DDrawAdvisor.findText(exe, NEEDLES.keys.toList())?.let { NEEDLES[it] }
            }
        }
    }
}
