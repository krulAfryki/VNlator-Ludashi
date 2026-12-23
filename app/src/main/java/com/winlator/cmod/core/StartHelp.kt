package com.winlator.cmod.core

import com.winlator.cmod.box64.Box64Preset
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.fexcore.FEXCorePreset

/**
 * What to try when a game does not start: Direct3D 12 if the game brings its files, the other emulator first, then the safest presets. One step per failed start,
 * remembered in the shortcut, applied only when the user agrees. When nothing helped, the first settings return.
 */
object StartHelp {
    data class Setup(val emulator: String, val fexPreset: String, val boxPreset: String, val boxVersion: String = DefaultVersion.WOWBOX64,
                     val d3d12: Boolean = false) {
        val usesFex get() = emulator.equals(FEX, true)
        /** Only the active emulator's preset matters. */
        fun key(is64Bit: Boolean) = (if (is64Bit || usesFex) "$FEX:$fexPreset" else "$BOX:$boxPreset:$boxVersion") + if (d3d12) D3D12 else ""
    }

    private const val FEX = "FEXCore"
    private const val BOX = "Box64"
    private const val TRIED = "startTried"
    private const val D3D12 = ":d3d12"

    /** The next setup to try after those in [tried] (keys), or null when all of them failed. */
    fun next(current: Setup, is64Bit: Boolean, packed: Boolean, tried: Set<String>, mayNeedD3D12: Boolean = false): Setup? {
        if (mayNeedD3D12 && !current.d3d12) return current.copy(d3d12 = true).takeIf { it.key(is64Bit) !in tried } ?: next(current, is64Bit, packed, tried)
        val fex = current.copy(emulator = FEX)
        val box = current.copy(emulator = BOX)
        val safeFex = listOf(fex.copy(fexPreset = FEXCorePreset.COMPATIBILITY), fex.copy(fexPreset = FEXCorePreset.STABILITY))
        // Stock WoWBox64 0.4.4 hangs when the program itself causes and handles an exception; the patched build does not.
        val fixedBox = box.copy(boxVersion = DefaultVersion.WOWBOX64_VN)
        val safeBox = fixedBox.copy(boxPreset = Box64Preset.STABILITY)
        val ladder = when {
            is64Bit -> safeFex // 64-bit programs always run on FEXCore here
            packed -> listOf(fex, fixedBox) + safeFex + safeBox
            else -> listOf(if (current.usesFex) fixedBox else fex, fixedBox) + safeFex + safeBox
        }
        return ladder.firstOrNull { it.key(is64Bit) !in tried && it.key(is64Bit) != current.key(is64Bit) }
    }

    fun current(shortcut: Shortcut): Setup = shortcut.container.let { c ->
        Setup(shortcut.getExtra("emulator", c.emulator), shortcut.getExtra("fexcorePreset", c.fexCorePreset),
            shortcut.getExtra("box64Preset", c.box64Preset), shortcut.getExtra("box64Version", c.box64Version), !Direct3D12.isOff(wrapperConfig(shortcut)))
    }

    private fun wrapperConfig(shortcut: Shortcut) = shortcut.getExtra("dxwrapperConfig", shortcut.container.dxWrapperConfig)

    private fun mayNeedD3D12(shortcut: Shortcut) =
        shortcut.getExtra("dxwrapper", shortcut.container.dxWrapper).contains("dxvk") &&
            Direct3D12.need(Direct3D12.paths(shortcut)) == Direct3D12.Need.MAYBE

    private fun isArm64ec(shortcut: Shortcut) = shortcut.container.wineVersion.contains("arm64ec", true)

    private fun tried(shortcut: Shortcut): List<String> = shortcut.getExtra(TRIED).split(' ').filter { it.isNotEmpty() }

    @JvmStatic
    fun suggest(shortcut: Shortcut, exe: ExeFile?): Setup? {
        val now = current(shortcut)
        if (!isArm64ec(shortcut)) // an x86_64 Wine runs completely in Box64
            return now.copy(boxPreset = Box64Preset.STABILITY).takeIf { it.key(false) !in tried(shortcut) && it.key(false) != now.key(false) }
        val is64Bit = exe?.kind == ExeFile.Kind.PE64
        return next(now, is64Bit, exe?.packed == true, tried(shortcut).toSet() + now.key(is64Bit), mayNeedD3D12(shortcut))
    }

    /** [setup] in the words of the settings screen, e.g. "FEXCore, Compatibility". */
    @JvmStatic
    fun describe(context: android.content.Context, setup: Setup, exe: ExeFile?): String {
        val fex = setup.usesFex || (exe?.kind == ExeFile.Kind.PE64 && setup.boxVersion != DefaultVersion.BOX64)
        val preset = if (fex) com.winlator.cmod.fexcore.FEXCorePresetManager.getPreset(context, setup.fexPreset)?.name
        else com.winlator.cmod.box64.Box64PresetManager.getPreset("box64", context, setup.boxPreset)?.name
        return (if (fex) FEX else "WoWBox64 ${setup.boxVersion}") + ", " + (preset ?: if (fex) setup.fexPreset else setup.boxPreset) + if (setup.d3d12) ", Direct3D 12" else ""
    }

    private val INSTALLERS = listOf("setup.exe", "install.exe", "setupex.exe", "inst.exe")

    /** The installer or set-up tool in the folder of [exe], or null: some engines (BGI) close at once until it has run. */
    fun installerBeside(exe: java.io.File?): String? {
        val names = exe?.parentFile?.list() ?: return null
        if (exe.name.lowercase(java.util.Locale.ROOT) in INSTALLERS) return null
        return INSTALLERS.firstNotNullOfOrNull { wanted -> names.firstOrNull { it.equals(wanted, true) } }
    }

    /** What else can be the reason that [exe] does not start, as paragraphs to append to a message; empty when nothing is known. */
    @JvmStatic
    fun otherReasons(context: android.content.Context, exe: java.io.File?, protection: Protection?): String = buildString {
        protection?.let { append("\n\n").append(context.getString(it.text, it.label)) }
        installerBeside(exe)?.let { append("\n\n").append(context.getString(com.winlator.cmod.R.string.vn_start_installer, it)) }
    }

    /** Stores [setup] for the next start and remembers that the present one failed. */
    @JvmStatic
    fun apply(shortcut: Shortcut, setup: Setup, exe: ExeFile?) {
        val is64Bit = exe?.kind == ExeFile.Kind.PE64 && isArm64ec(shortcut)
        val done = tried(shortcut) + current(shortcut).key(is64Bit)
        store(shortcut, setup)
        shortcut.putExtra(TRIED, done.distinct().joinToString(" "))
        shortcut.saveData()
    }

    /** All steps failed: back to the settings the user had at first. */
    fun giveUp(shortcut: Shortcut) {
        val key = tried(shortcut).firstOrNull() ?: return
        val first = key.removeSuffix(D3D12)
        val now = current(shortcut).copy(d3d12 = key.endsWith(D3D12))
        val preset = first.split(':').getOrElse(1) { "" }
        store(shortcut, if (first.startsWith("$FEX:")) now.copy(emulator = FEX, fexPreset = preset)
        else now.copy(emulator = BOX, boxPreset = preset, boxVersion = first.split(':').getOrElse(2) { now.boxVersion }))
        shortcut.putExtra(TRIED, null)
        shortcut.saveData()
    }

    /** The game ran: the current settings are good, a later failure starts from the top again. */
    @JvmStatic
    fun worked(shortcut: Shortcut?) {
        if (shortcut == null || shortcut.getExtra(TRIED).isEmpty()) return
        shortcut.putExtra(TRIED, null)
        shortcut.saveData()
    }

    private fun store(shortcut: Shortcut, setup: Setup) {
        shortcut.putExtra("emulator", setup.emulator)
        shortcut.putExtra("fexcorePreset", setup.fexPreset)
        shortcut.putExtra("box64Preset", setup.boxPreset)
        shortcut.putExtra("box64Version", setup.boxVersion)
        val config = wrapperConfig(shortcut)
        if (setup.d3d12 == Direct3D12.isOff(config))
            shortcut.putExtra("dxwrapperConfig", Direct3D12.with(config, if (setup.d3d12) Direct3D12.VERSION else "None"))
    }
}
