package com.winlator.cmod.widget.hud

import com.winlator.cmod.widget.WinlatorHUD as H
import com.winlator.cmod.widget.hud.HudItem.Part
import com.winlator.cmod.widget.hud.HudItem.Tone
import com.winlator.cmod.widget.hud.HudItem.Values
import java.util.Locale
import kotlin.math.roundToInt

/** Everything the HUD knows; -1 or empty: unknown. Written by [H], turned into lines by [items]. No Android code. */
class HudContent {
    @Volatile @JvmField var sources: List<FrameSource> = emptyList()
    /** Rate with generated frames, or -1. */
    @Volatile @JvmField var generatedFps = -1.0
    @Volatile @JvmField var shownFps = -1.0
    @Volatile @JvmField var panelHz = -1
    @Volatile @JvmField var renderer = ""
    @Volatile @JvmField var gpuName = ""
    @Volatile @JvmField var gpu = -1
    @Volatile @JvmField var gpuMhz = -1
    @Volatile @JvmField var load: HudSampler.Load? = null
    /** Load of the whole phone when Android lets us read it, otherwise -1. */
    @Volatile @JvmField var systemCpu = -1
    @Volatile @JvmField var cpuTemp = -1
    @Volatile @JvmField var clocks: ShortArray? = null
    @Volatile @JvmField var ram = -1
    @Volatile @JvmField var milliwatts = -1
    @Volatile @JvmField var charging = false
    @Volatile @JvmField var battery = -1
    @Volatile @JvmField var batteryTemp = -1
    @Volatile @JvmField var time = ""
    @Volatile @JvmField var playedMinutes = -1
    @Volatile @JvmField var setup = ""

    fun items(mask: Int): List<HudItem> {
        fun on(bit: Int) = mask and bit != 0
        val out = ArrayList<HudItem>()
        val windows = FrameSource.relevant(sources)
        val main = windows.firstOrNull()
        val still = main == null || main.idleMs > 1000
        val times = main?.frameTimes(HudPanel.GRAPH_FRAMES) ?: FloatArray(0)

        if (on(H.SHOW_FPS) || on(H.SHOW_FRAME_TIME)) {
            val parts = ArrayList<Part>()
            if (on(H.SHOW_FPS)) {
                parts.add(Part("${(main?.fps ?: 0.0).roundToInt()}", Tone.NORMAL, 3))
                if (generatedFps >= 0) parts.add(Part("-> ${generatedFps.roundToInt()}", Tone.GOOD, 6))
            }
            if (on(H.SHOW_FRAME_TIME)) {
                if (still || times.isEmpty()) parts.add(Part("still picture", Tone.QUIET, 19))
                else {
                    val worst = times.max()
                    parts.add(Part(String.format(Locale.ROOT, "%.1f ms", times.average()), Tone.NORMAL, 7))
                    parts.add(Part("max ${worst.roundToInt()}", if (worst > HudPanel.SLOW_MS) Tone.WARNING else Tone.QUIET, 7))
                }
            }
            out.add(Values("FPS", parts, large = on(H.SHOW_FPS)))
        }
        if (on(H.SHOW_FRAME_GRAPH)) out.add(HudItem.Graph(times))
        if (on(H.SHOW_SOURCES)) {
            val live = windows.filter { it.idleMs < 1000 }
            val active = live.ifEmpty { windows.filter { it.idleMs < 3000 }.take(1) }
            // The same picture on its way through two windows: one line is enough.
            val lines = active.map { s -> api(s, active) to s.fps.roundToInt() }.distinct().take(3)
            out.add(if (lines.isEmpty()) Values("DRAW", Part("nothing", Tone.QUIET, 10))
                else Values("DRAW", lines.map { (name, fps) -> Part("$name $fps", Tone.NORMAL, name.length + 3) }))
        }
        load?.movie?.let { if (on(H.SHOW_MOVIE)) out.add(Values("FILM", Part(it))) }
        if (on(H.SHOW_SCREEN)) out.add(Values("OUT", listOfNotNull(
            main?.takeIf { it.width > 0 }?.let { Part("${it.width}x${it.height}", Tone.NORMAL, 9) },
            shownFps.takeIf { it >= 0 }?.let { Part("${it.roundToInt()}/s", Tone.NORMAL, 5) },
            panelHz.takeIf { it > 0 }?.let { Part("$it Hz", Tone.QUIET, 6) })))

        if (on(H.SHOW_CPU_USAGE) || on(H.SHOW_CPU_TEMP)) {
            val parts = ArrayList<Part>()
            if (on(H.SHOW_CPU_USAGE)) parts.add(percent(if (systemCpu >= 0) systemCpu else load?.total ?: -1))
            if (on(H.SHOW_CPU_TEMP)) parts.add(degrees(cpuTemp, 85, 95))
            out.add(Values("CPU", parts))
        }
        if (on(H.SHOW_BUSY_THREAD)) {
            val busy = load?.busy
            out.add(if (busy == null) Values("LOAD", Part("idle", Tone.QUIET, 4)) else Values("LOAD",
                Part("${busy.percent}%", if (busy.percent >= 90) Tone.CRITICAL else if (busy.percent >= 75) Tone.WARNING else Tone.NORMAL, 4),
                Part("c${busy.core}", Tone.NORMAL, 2), Part(busy.thread.take(15), Tone.QUIET)))
        }
        if (on(H.SHOW_CORES)) load?.let { l ->
            out.add(HudItem.Cores(l.perCore.mapIndexed { i, p ->
                HudItem.Core(p, clocks?.getOrNull(i)?.toInt() ?: 0, l.busy?.core == i)
            }, on(H.SHOW_CORE_CLOCKS)))
        }
        if (on(H.SHOW_GPU_USAGE) || on(H.SHOW_GPU_CLOCK)) {
            val parts = ArrayList<Part>()
            if (on(H.SHOW_GPU_USAGE)) parts.add(percent(gpu))
            if (on(H.SHOW_GPU_CLOCK)) parts.add(if (gpuMhz > 0) Part("$gpuMhz MHz", Tone.QUIET, 8) else Part("n/a", Tone.QUIET))
            out.add(Values("GPU", parts))
        }
        if (on(H.SHOW_RAM) || on(H.SHOW_GAME_RAM)) {
            val parts = ArrayList<Part>()
            if (on(H.SHOW_RAM)) parts.add(percent(ram))
            val game = load?.gameMemoryMb ?: 0
            if (on(H.SHOW_GAME_RAM) && game > 0) parts.add(Part("game $game MB", if (on(H.SHOW_RAM)) Tone.QUIET else Tone.NORMAL, 12))
            if (parts.isNotEmpty()) out.add(Values("RAM", parts))
        }
        val plug = if (on(H.SHOW_CHARGE_STATE) && charging) Part("charging", Tone.GOOD) else null
        val plugWithBattery = !on(H.SHOW_POWER) && (on(H.SHOW_BATTERY_LEVEL) || on(H.SHOW_BATTERY_TEMP))
        if (on(H.SHOW_POWER) || plug != null && !plugWithBattery) {
            val parts = ArrayList<Part>()
            if (on(H.SHOW_POWER)) parts.add(if (milliwatts > 0) Part(String.format(Locale.ROOT, "%.1fW", milliwatts / 1000f), Tone.NORMAL, 5) else Part("n/a", Tone.QUIET, 5))
            plug?.let(parts::add)
            out.add(Values("PWR", parts))
        }
        if (on(H.SHOW_BATTERY_LEVEL) || on(H.SHOW_BATTERY_TEMP)) {
            val parts = ArrayList<Part>()
            if (on(H.SHOW_BATTERY_LEVEL)) parts.add(if (battery < 0) Part("n/a", Tone.QUIET)
                else Part("$battery%", if (charging || battery > 20) Tone.NORMAL else if (battery > 10) Tone.WARNING else Tone.CRITICAL, 4))
            if (on(H.SHOW_BATTERY_TEMP)) parts.add(degrees(batteryTemp, 43, 47))
            if (plugWithBattery) plug?.let(parts::add)
            out.add(Values("BAT", parts))
        }
        if (on(H.SHOW_CLOCK)) out.add(Values("TIME", listOfNotNull(Part(time, Tone.NORMAL, 5),
            playedMinutes.takeIf { it >= 0 }?.let { Part(String.format(Locale.ROOT, "played %d:%02d", it / 60, it % 60), Tone.QUIET) })))
        if (on(H.SHOW_RENDERER) || on(H.SHOW_GPU_NAME)) out.add(Values("VIA", listOfNotNull(
            renderer.takeIf { on(H.SHOW_RENDERER) && it.isNotEmpty() }?.let { Part(it) },
            gpuName.takeIf { on(H.SHOW_GPU_NAME) && it.isNotEmpty() }?.let { Part(it, Tone.QUIET) })).takeIf { it.parts.isNotEmpty() } ?: Values("VIA", Part("n/a", Tone.QUIET)))
        if (on(H.SHOW_SETUP) && setup.isNotEmpty()) out.add(Values("EMU", Part(setup, Tone.QUIET)))
        return out
    }

    private fun api(source: FrameSource, all: List<FrameSource>): String =
        HudSampler.api(source, load?.graphics?.get(source.pid).orEmpty(),
            alone = all.none { it !== source && it.pid == source.pid && it.kind != FrameSource.Kind.SOFTWARE })

    private fun percent(value: Int) = if (value < 0) Part("n/a", Tone.QUIET, 4) else Part("$value%", Tone.NORMAL, 4)

    private fun degrees(value: Int, warm: Int, hot: Int) = if (value <= 0) Part("n/a", Tone.QUIET, 4)
        else Part("$value°C", if (value >= hot) Tone.CRITICAL else if (value >= warm) Tone.WARNING else Tone.NORMAL, 4)

    companion object {
        /** "FEXCore, DXVK 2.7.1, cnc-ddraw": the emulator of 32-bit code and what translates Direct3D and DirectDraw. */
        @JvmStatic fun setup(emulator: String?, wrapper: String?, version: String?, ddraw: String?): String = listOfNotNull(
            if (emulator.equals("fexcore", true)) "FEXCore" else "WoWBox64",
            if (wrapper.orEmpty().contains("dxvk", true)) "DXVK " + version.orEmpty().removePrefix("dxvk-") else "WineD3D",
            ddraw?.takeIf { it.isNotEmpty() && it != "none" }).joinToString(", ") { it.trim() }
    }
}
