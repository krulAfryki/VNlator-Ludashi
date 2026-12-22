package com.winlator.cmod.core

import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut
import java.util.Locale

/**
 * Direct3D 12 (VKD3D) is off by default, so games that only know Direct3D 12 close or stay black. Capcom's RE Engine
 * collections always need it: it is switched on for their session. Unity ships `D3D12Core.dll` with every newer game,
 * most of which run on Direct3D 11, so there it is only a step of the start help.
 */
object Direct3D12 {
    /** Bundled as `assets/dxwrapper/vkd3d-2.14.1.tzst`; needs DXVK 2.1 or later. */
    const val VERSION = "2.14.1"
    const val DXVK = "2.3.1"

    enum class Need { NO, MAYBE, YES }

    /** Judged from the game folder's file names, see [VnEngine.listing]. */
    fun need(paths: Collection<String>): Need {
        val names = paths.map { it.lowercase(Locale.ROOT) }
        return when {
            names.any { it.startsWith("re_chunk_000.pak") } -> Need.YES
            names.any { it == "d3d12core.dll" || it == "d3d12/d3d12core.dll" } -> Need.MAYBE
            else -> Need.NO
        }
    }

    fun isOff(config: String) = value(config, "vkd3dVersion").let { it.isEmpty() || it.equals("None", true) }

    /** [config] with VKD3D on or off. VKD3D needs DXVK 2.x, so an older one is replaced as well. */
    fun with(config: String, vkd3d: String): String {
        val changes = linkedMapOf("vkd3dVersion" to vkd3d)
        val dxvk = value(config, "version")
        if (!vkd3d.equals("None", true) && (Regex("\\d+").find(dxvk)?.value?.toIntOrNull() ?: 0) < 2) changes["version"] = DXVK
        val tokens = config.split(',').map { it.trim() }.filter { it.isNotEmpty() && it.substringBefore('=') !in changes }
        return (tokens + changes.map { "${it.key}=${it.value}" }).joinToString(",")
    }

    fun value(config: String, key: String) =
        config.split(',').map { it.trim() }.firstOrNull { it.startsWith("$key=") }?.substringAfter('=').orEmpty()

    /** The wrapper settings for this launch: unchanged unless the game cannot do without Direct3D 12. */
    @JvmStatic
    fun forLaunch(container: Container, shortcut: Shortcut, config: String): String {
        if (!isOff(config) || !shortcut.getExtra("dxwrapper", container.dxWrapper).contains("dxvk")) return config
        if (need(paths(shortcut)) != Need.YES) return config
        ProcessHelper.emitDebugLine("[start] this game needs Direct3D 12: VKD3D $VERSION")
        return with(config, VERSION)
    }

    fun paths(shortcut: Shortcut): List<String> {
        val exe = com.winlator.cmod.ui.library.GameStatsLoader.resolveExeFile(shortcut) ?: return emptyList()
        return VnEngine.gameDirOf(exe)?.let(VnEngine::listing).orEmpty()
    }
}
