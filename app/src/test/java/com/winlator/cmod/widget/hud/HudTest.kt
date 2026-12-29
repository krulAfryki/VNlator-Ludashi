package com.winlator.cmod.widget.hud

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.ui.HudOptions
import com.winlator.cmod.ui.HudTabs
import com.winlator.cmod.ui.HudValues
import com.winlator.cmod.ui.hudTab
import com.winlator.cmod.ui.theme.WinZOverlayTheme
import com.winlator.cmod.widget.WinlatorHUD
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class, qualifiers = "w800dp-h400dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HudTest {
    @get:Rule val folder = TemporaryFolder()

    private fun source(kind: String, size: String, engine: String, pid: Int, ages: List<Int>, visible: Int = 1, window: Int = 1) =
        FrameSource.parse("$window $pid $kind $size $visible ${ages.size}|$engine|${ages.joinToString(" ")}")!!

    /** Frames [ms] apart, the newest [first] ago; [late]: extra time before single frames. */
    private fun pace(ms: Double, count: Int, first: Int = 5, late: Map<Int, Int> = emptyMap()): List<Int> {
        var t = first * 1000.0
        return List(count) { i -> t.toInt().also { t += (ms + (late[i] ?: 0) + if (i % 2 == 0) .4 else -.4) * 1000 } }
    }

    @Test fun ratesAreExactAndStillPicturesAreNotSlow() {
        assertEquals(60.0, source("present", "1280 720", "", 1, pace(1000 / 60.0, 200)).fps, .5)
        assertEquals(23.98, source("copy", "1280 720", "", 1, pace(41.71, 100)).fps, .3)
        // Drawing stopped 300 ms ago: what was drawn in the last second counts, not the pace before.
        assertEquals(42.0, source("present", "1280 720", "", 1, pace(1000 / 60.0, 200, first = 300)).fps, 1.0)
        val still = source("software", "1280 720", "", 1, pace(16.7, 60, first = 1500))
        assertEquals(0.0, still.fps, 0.0)
        assertEquals(0, still.frameTimes(90).size)
        // A click after four seconds without a new picture: one frame, no 4000 ms frame time.
        val click = source("software", "1280 720", "", 1, listOf(20_000, 4_000_000, 4_016_000))
        assertEquals(1.0, click.fps, 0.0)
        assertEquals(0, click.frameTimes(90).size)
        val slow = source("present", "1280 720", "", 1, pace(16.7, 100, late = mapOf(10 to 60)))
        assertEquals(77f, slow.frameTimes(90).max(), 1.5f)
    }

    @Test fun parsesWhatTheXServerWrites() {
        val lines = arrayOf("1234", "7 100 present 1280 720 1 3|DXVK 2.7.1|100 16700 33300", "9 100 software 20 20 1 1||5", "rubbish")
        val sources = FrameSource.parse(lines)
        assertEquals(2, sources.size)
        assertEquals("DXVK 2.7.1", sources[0].engine)
        assertEquals(1, FrameSource.relevant(sources).size)
        assertTrue(FrameSource.parse(null as Array<String>?).isEmpty())
    }

    private fun task(pid: Int, tid: Int, name: String, ticks: Int, core: Int) =
        File(folder.root, "$pid/task/$tid").apply { mkdirs() }.resolve("stat").writeText(
            // man proc_pid_stat: state is field 3, utime 14, stime 15, processor 39 of 52
            "$tid ($name) " + (3..52).joinToString(" ") { when (it) { 3 -> "S"; 14 -> "$ticks"; 39 -> "$core"; else -> "0" } } + "\n")

    @Test fun readsTheLoadOfEveryCoreFromProc() {
        for ((pid, cmd) in listOf(100 to "D:\\Games\\SabbatOfTheWitch.exe", 101 to "C:\\windows\\system32\\services.exe", 102 to "com.winlator.cmod")) {
            File(folder.root, "$pid").mkdirs()
            File(folder.root, "$pid/cmdline").writeText(cmd + "\u0000-x\u0000")
        }
        File(folder.root, "100/statm").writeText("900000 128000 1 1 1 1 1\n")
        File(folder.root, "100/maps").writeText("1-2 r-xp 0 0:0 1 /x/i386-windows/ddraw.dll\n1-2 r-xp 0 0:0 1 /x/i386-windows/wined3d.dll\n")
        task(100, 100, "Sabbat (main)", 1000, 7); task(100, 110, "wined3d_cs", 500, 6); task(102, 102, "ldx11-scene", 10, 6)
        val sampler = HudSampler(folder.root, 8)
        assertNull(sampler.sample(1_000_000_000))
        task(100, 100, "Sabbat (main)", 1080, 7); task(100, 110, "wined3d_cs", 520, 6); task(102, 102, "ldx11-scene", 20, 6)
        val load = sampler.sample(2_000_000_000)!!
        assertEquals(listOf(0, 0, 0, 0, 0, 0, 30, 80), load.perCore.toList())
        assertEquals(13, load.total)
        assertEquals("Sabbat (main)", load.busy!!.thread)
        assertEquals(80, load.busy!!.percent)
        assertEquals(500, load.gameMemoryMb)
        assertEquals(setOf("ddraw", "wined3d"), load.graphics[100])
    }

    @Test fun recognisesMoviesByTheirThreads() {
        assertEquals("MPEG", HudSampler.movie(listOf("a.exe", "mpegpsdemux0:si", "multiqueue0:src", "multiqueue0:src")))
        assertEquals("MP4 H.264", HudSampler.movie(listOf("qtdemux4:sink", "av:h264:df0", "av:h264:df1", "multiqueue3:src")))
        assertEquals("WMV9", HudSampler.movie(listOf("asfdemux4:sink", "av:wmv3:df0")))
        assertNull("one stream is music", HudSampler.movie(listOf("a.exe", "multiqueue0:src")))
        assertNull(HudSampler.movie(listOf("a.exe", "wined3d_cs")))
    }

    @Test fun namesTheGraphicsInterface() {
        fun api(kind: String, engine: String, vararg dlls: String, alone: Boolean = true) =
            HudSampler.api(source(kind, "1280 720", engine, 1, listOf(5)), dlls.toSet(), alone)
        assertEquals("DDraw", api("copy", "mesa zink", "ddraw", "wined3d", "opengl32"))
        assertEquals("DDraw", api("present", "DXVK", "ddraw", "d3d9"))
        assertEquals("D3D9", api("present", "DXVK", "d3d9"))
        assertEquals("the game beside a DirectDraw movie", "D3D9", api("present", "DXVK", "d3d9", "ddraw", "wined3d"))
        assertEquals("D3D11", api("present", "DXVK", "d3d11", "ddraw"))
        assertEquals("OpenGL", api("copy", "mesa zink", "opengl32"))
        assertEquals("GDI", api("software", "", "d3d9", alone = false))
        assertEquals("GDI", api("software", ""))
        assertEquals("FEXCore, DXVK 2.7.1, dd7to9", HudContent.setup("fexcore", "dxvk", "2.7.1", "dd7to9"))
        assertEquals("WoWBox64, WineD3D", HudContent.setup("Box64", "wined3d", "", "none"))
    }

    private fun sample(movie: Boolean) = HudContent().apply {
        sources = if (movie) listOf(
            source("copy", "1280 720", "mesa zink", 100, pace(1000 / 29.97, 90, late = mapOf(22 to 28))),
            source("present", "1280 720", "DXVK", 100, pace(16.67, 120), window = 2))
        else listOf(source("present", "1280 720", "DXVK 2.7.1", 100, pace(1000 / 60.0, 120)))
        shownFps = 60.0; panelHz = 60; renderer = "DXVK 2.7.1"; gpuName = "Adreno 830"; gpu = 12; gpuMhz = 443
        load = HudSampler.Load(intArrayOf(3, 6, 2, 11, 24, 38, 7, 64), 19, HudSampler.Busy("game.exe", "wined3d_cs", 57, 7), 612,
            if (movie) "WMV9" else null, mapOf(100 to if (movie) setOf("d3d9", "ddraw", "wined3d") else setOf("d3d9")))
        cpuTemp = 52; clocks = shortArrayOf(960, 960, 1100, 1440, 1440, 1880, 1440, 2360); ram = 58; milliwatts = 2300; charging = true
        battery = 76; batteryTemp = 34; time = "21:47"; playedMinutes = 83; setup = HudContent.setup("Box64", "dxvk", "2.7.1", "none")
    }

    @Test fun drawsEveryPreset() {
        for ((i, name) in listOf("minimal", "reading", "normal", "diagnose").withIndex()) for (vertical in listOf(false, true)) {
            val panel = HudPanel(2f)
            panel.layout(sample(movie = true).items(WinlatorHUD.PRESETS[i]), vertical, 1560f)
            val (w, h) = panel.width to panel.height
            assertTrue("$name fits: $w", w > 0 && w <= 1560f && h > 0 && h <= 800f)
            panel.layout(sample(movie = false).items(WinlatorHUD.PRESETS[i]), vertical, 1560f)
            assertTrue("the panel does not get narrower", panel.width >= w)
            panel.layout(HudContent().items(WinlatorHUD.PRESETS[i]), vertical, 1560f)   // nothing known yet
            for (movie in listOf(true, false)) {
                val fresh = HudPanel(2f)
                fresh.layout(sample(movie).items(WinlatorHUD.PRESETS[i]), vertical, 1560f)
                val picture = Bitmap.createBitmap(fresh.width.toInt() + 40, fresh.height.toInt() + 40, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(picture).apply { drawColor(0xff6d7f93.toInt()); translate(20f, 20f) }
                fresh.draw(canvas, 0xBE121418.toInt())
                save(picture, "hud-$name-${if (vertical) "panel" else "line"}-${if (movie) "movie" else "game"}")
            }
        }
    }

    private fun save(picture: Bitmap, name: String) {
        val dir = System.getProperty("vn.shots") ?: System.getenv("VN_SHOTS") ?: return
        File(dir, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    class Host : AppCompatActivity() {
        override fun onCreate(savedInstanceState: android.os.Bundle?) {
            setTheme(R.style.AppTheme)
            super.onCreate(savedInstanceState)
            setContent { WinZOverlayTheme { Surface(Modifier.width(300.dp)) { Column(Modifier.padding(10.dp)) { HudTabs(); if (hudTab == 1) HudValues() else HudOptions() } } } }
        }
    }

    @Test @Config(qualifiers = "w300dp-h900dp-port-xhdpi") fun optionsFollowThePreferences() {
        com.winlator.cmod.ComposeQueue.wake()
        val activity = Robolectric.buildActivity(Host::class.java).setup().get()
        fun shot(name: String) {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
            val view = activity.window.decorView
            save(Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }, name)
        }
        fun tap(x: Float, y: Float) = longArrayOf(0, 60).forEachIndexed { i, t ->
            val event = android.view.MotionEvent.obtain(1000, 1000 + t, i, x * 2, y * 2, 0)
            activity.window.decorView.dispatchTouchEvent(event)
        }
        shot("hud-tab-general")
        tap(220f, 30f)
        shot("hud-tab-values")
        assertEquals("the second tab opens by a tap", 1, hudTab)
        tap(100f, 80f)
        shot("hud-tab-values-open")
        // First option of the unfolded group: FPS.
        assertTrue(WinlatorHUD.isOptionEnabled(activity, WinlatorHUD.SHOW_FPS))
        tap(60f, 125f)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(WinlatorHUD.isOptionEnabled(activity, WinlatorHUD.SHOW_FPS))
        for (i in WinlatorHUD.PRESETS.indices) {
            WinlatorHUD.applyPreset(activity, i)
            assertEquals(i, WinlatorHUD.currentPreset(activity))
        }
        WinlatorHUD.setOptionPreference(activity, WinlatorHUD.SHOW_CORES, false)
        assertEquals(-1, WinlatorHUD.currentPreset(activity))
    }

    @Test fun theViewCountsNativeFrames() {
        val context = RuntimeEnvironment.getApplication()
        val hud = WinlatorHUD(context)
        hud.enableByUser()
        hud.onFrameSources(arrayOf("100", "7 100 present 1280 720 1 60|DXVK|" + pace(1000 / 60.0, 60).joinToString(" ")))
        shadowOf(Looper.getMainLooper()).idle()
        hud.measure(0, 0)
        assertTrue(hud.measuredWidth > 100)
        hud.onFrameSources(null)
        hud.disableByUser()
    }

    private fun idle(hud: WinlatorHUD) {
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
        val field = WinlatorHUD::class.java.getDeclaredField("statsThread").apply { isAccessible = true }
        (field.get(hud) as android.os.HandlerThread?)?.let { shadowOf(it.looper).idleFor(java.time.Duration.ofSeconds(3)) }
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** As the sidebar does it over a running game, with every value, both layouts and repeated switching. */
    @Test fun survivesBeingSwitchedOnAndOffInAWindow() {
        com.winlator.cmod.ComposeQueue.wake()
        val activity = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val root = android.widget.FrameLayout(activity)
        activity.setContentView(root)
        val hud = WinlatorHUD(activity)
        hud.visibility = android.view.View.GONE
        root.addView(hud)
        for (preset in WinlatorHUD.PRESETS.indices) for (vertical in listOf(false, true)) {
            WinlatorHUD.applyPreset(activity, preset)
            activity.getSharedPreferences(WinlatorHUD.PREFS, 0).edit().putBoolean(WinlatorHUD.KEY_VERT, vertical).apply()
            hud.enableByUser()
            hud.onRendererDetected(null)
            hud.onFrameSources(arrayOf("100", "7 100 present 1280 720 1 60|DXVK|" + pace(1000 / 60.0, 60).joinToString(" ")))
            idle(hud)
            val picture = Bitmap.createBitmap(2000, 900, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(picture))
            assertTrue(hud.isUserEnabled)
            hud.disableByUser()
        }
    }

    @Test fun aFailureSwitchesTheHudOffInsteadOfEndingTheGame() {
        val hud = WinlatorHUD(RuntimeEnvironment.getApplication())
        hud.enableByUser()
        hud.onFrameSources(arrayOf("not a number"))
        idle(hud)
        assertFalse(hud.isUserEnabled)
        assertEquals(android.view.View.GONE, hud.visibility)
        hud.enableByUser()
        assertTrue("it can be switched on again", hud.isUserEnabled)
        hud.disableByUser()
    }
}
