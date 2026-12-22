package com.winlator.cmod.core

import com.winlator.cmod.box64.Box64Preset
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.fexcore.FEXCorePreset

/**
 * What to try when a game does not start: the other emulator first, then the safest presets. One step per failed start,
 * remembered in the shortcut, applied only when the user agrees. When nothing helped, the first settings return.
 */
object StartHelp {
    data class Setup(val emulator: String, val fexPreset: String, val boxPreset: String) {
        val usesFex get() = emulator.equals(FEX, true)
        /** Only the active emulator's preset matters. */
        fun key(is64Bit: Boolean) = if (is64Bit || usesFex) "$FEX:$fexPreset" else "$BOX:$boxPreset"
    }

    private const val FEX = "FEXCore"
    private const val BOX = "Box64"
    private const val TRIED = "startTried"

    /** The next setup to try after those in [tried] (keys), or null when all of them failed. */
    fun next(current: Setup, is64Bit: Boolean, packed: Boolean, tried: Set<String>): Setup? {
        val fex = current.copy(emulator = FEX)
        val box = current.copy(emulator = BOX)
        val safeFex = listOf(fex.copy(fexPreset = FEXCorePreset.COMPATIBILITY), fex.copy(fexPreset = FEXCorePreset.STABILITY))
        val safeBox = box.copy(boxPreset = Box64Preset.STABILITY)
        val ladder = when {
            is64Bit -> safeFex // 64-bit programs always run on FEXCore here
            packed -> listOf(fex) + safeFex + safeBox
            else -> listOf(if (current.usesFex) box else fex) + safeFex + safeBox
        }
        return ladder.firstOrNull { it.key(is64Bit) !in tried && it.key(is64Bit) != current.key(is64Bit) }
    }

    fun current(shortcut: Shortcut): Setup = shortcut.container.let { c ->
        Setup(shortcut.getExtra("emulator", c.emulator), shortcut.getExtra("fexcorePreset", c.fexCorePreset),
            shortcut.getExtra("box64Preset", c.box64Preset))
    }

    private fun tried(shortcut: Shortcut): List<String> = shortcut.getExtra(TRIED).split(' ').filter { it.isNotEmpty() }

    @JvmStatic
    fun suggest(shortcut: Shortcut, exe: ExeFile?): Setup? {
        val is64Bit = exe?.kind == ExeFile.Kind.PE64
        val now = current(shortcut)
        return next(now, is64Bit, exe?.packed == true, tried(shortcut).toSet() + now.key(is64Bit))
    }

    /** [setup] in the words of the settings screen, e.g. "FEXCore, Compatibility". */
    @JvmStatic
    fun describe(context: android.content.Context, setup: Setup, exe: ExeFile?): String {
        val fex = setup.usesFex || exe?.kind == ExeFile.Kind.PE64
        val preset = if (fex) com.winlator.cmod.fexcore.FEXCorePresetManager.getPreset(context, setup.fexPreset)?.name
        else com.winlator.cmod.box64.Box64PresetManager.getPreset("box64", context, setup.boxPreset)?.name
        return (if (fex) FEX else "WoWBox64") + ", " + (preset ?: if (fex) setup.fexPreset else setup.boxPreset)
    }

    /** Stores [setup] for the next start and remembers that the present one failed. */
    @JvmStatic
    fun apply(shortcut: Shortcut, setup: Setup, exe: ExeFile?) {
        val is64Bit = exe?.kind == ExeFile.Kind.PE64
        val done = tried(shortcut) + current(shortcut).key(is64Bit)
        store(shortcut, setup)
        shortcut.putExtra(TRIED, done.distinct().joinToString(" "))
        shortcut.saveData()
    }

    /** All steps failed: back to the settings the user had at first. */
    fun giveUp(shortcut: Shortcut) {
        val first = tried(shortcut).firstOrNull() ?: return
        val now = current(shortcut)
        val preset = first.substringAfter(':')
        store(shortcut, if (first.startsWith("$FEX:")) now.copy(emulator = FEX, fexPreset = preset) else now.copy(emulator = BOX, boxPreset = preset))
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
    }
}
