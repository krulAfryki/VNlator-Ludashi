package com.winlator.cmod.vndb

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.testlab.CompatDb
import com.winlator.cmod.ui.theme.WinZTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File

/** Offering VNDB entries for new games, and the compatibility badges on entries (VN_SHOTS=<dir> keeps pictures). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class, qualifiers = "w400dp-h800dp-port-xhdpi",
    shadows = [com.winlator.cmod.container.DisplayXPresentModeTest.GpuShadow::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VndbAddGameTest {
    class Host : AppCompatActivity() {
        override fun onCreate(savedInstanceState: android.os.Bundle?) {
            setTheme(R.style.AppTheme)
            super.onCreate(savedInstanceState)
        }
    }

    private val context: Context get() = RuntimeEnvironment.getApplication()

    private val heart = VndbVn("v9093", "Konoshita", "この大空に、翼をひろげて", released = "2012-05-25", rating = 74.0,
        voteCount = 2000, developers = listOf("PULLTOP"), officialTitles = listOf("If My Heart Had Wings", "Konosora"))
    private val other = VndbVn("v1", "Wings of the Heart", released = "2001-01-01")

    @Test fun triesTheNextGuessAndPutsTheBestFitFirst() {
        val asked = ArrayList<String>()
        val found = VndbAddGame.find(listOf("advhd stuff", "If My Heart Had Wings", "x")) {
            asked.add(it)
            if (it == "If My Heart Had Wings") listOf(other, heart) else emptyList()
        }
        assertEquals(listOf("advhd stuff", "If My Heart Had Wings"), asked)
        assertEquals("If My Heart Had Wings", found.query)
        assertEquals(listOf("v9093", "v1"), found.results.map { it.id })
        assertTrue(VndbAddGame.find(listOf("a", "b")) { emptyList() }.results.isEmpty())
    }

    private fun shortcut(folder: File, name: String): Shortcut {
        val container = Container(1).apply { rootDir = folder }
        val file = File(folder, "$name.desktop")
        file.writeText("[Desktop Entry]\nName=$name\nExec=wine \"D:\\\\x\\\\AdvHD.exe\"\n\n[Extra Data]\ndxwrapper=dxvk\n")
        return Shortcut(container, file)
    }

    @Test fun renamingKeepsSettingsAndPlayTimeAndNeverOverwrites() {
        val folder = File(context.filesDir, "desktop").apply { deleteRecursively(); mkdirs() }
        context.getSharedPreferences("playtime_stats", Context.MODE_PRIVATE).edit().clear().putLong("Heart_playtime", 60L).commit()
        shortcut(folder, "Konoshita")
        val game = shortcut(folder, "Heart")
        val (name, cover) = VndbAddGame.apply(context, NewGame(game.container, game.file, emptyList()), heart)
        assertEquals("Konoshita (2)", name)
        assertNotNull(cover) // This entry has none.
        assertTrue(File(folder, "Konoshita.desktop").isFile)
        assertFalse(game.file.exists())
        val renamed = Shortcut(game.container, File(folder, "Konoshita (2).desktop"))
        assertEquals("dxvk", renamed.getExtra("dxwrapper"))
        assertEquals("v9093", VndbLinks.linkedId(renamed))
        assertEquals(60L, context.getSharedPreferences("playtime_stats", Context.MODE_PRIVATE).getLong("Konoshita (2)_playtime", 0L))
    }

    @Test fun titleFollowsTheLanguageOfTheSearch() {
        val vn = VndbVn("v2", "Kono Oozora ni, Tsubasa o Hirogete", "この大空に、翼をひろげて", aliases = listOf("IMHHW", "Konosora"),
            officialTitles = listOf("If My Heart Had Wings"))
        assertEquals("If My Heart Had Wings", vn.titleFor(listOf("AdvHD", "If My Heart Had Wings")))
        assertEquals("この大空に、翼をひろげて", vn.titleFor(listOf("この大空に、翼をひろげて")))
        assertEquals(vn.title, vn.titleFor(listOf("Konosora")))
        assertEquals(vn.title, vn.titleFor(emptyList()))
    }

    @Test fun artworkFollowsARename() {
        val storage = File(context.filesDir, "Winlator").apply { deleteRecursively() }
        fun picture(path: String, text: String) = File(storage, path).apply { parentFile!!.mkdirs(); writeText(text) }
        picture("icons/old.png", "icon")
        picture("covers/old.png", "cover")
        picture("covers/new.png", "taken")
        com.winlator.cmod.core.GameRename.moveArtwork(storage, "old", "new")
        assertEquals("icon", File(storage, "icons/new.png").readText())
        assertEquals("taken", File(storage, "covers/new.png").readText())
        assertTrue(File(storage, "covers/old.png").isFile)
    }

    private fun list() = CompatDb.of(context).listWritten(
        """{"schema":1,"games":[{"title":"Konoshita","vndb":"v9093","status":"works","movies":"works"},
            {"title":"Wings of the Heart","status":"broken"}]}""", emptyList())

    @Test fun badgesFollowThePublicListOnly() {
        list()
        val db = CompatDb.of(context)
        assertEquals(com.winlator.cmod.testlab.TestStatus.WORKS, db.listed("v9093", listOf("Another title"))?.status)
        assertEquals(com.winlator.cmod.testlab.TestStatus.BROKEN, db.listed("v1", listOf("Wings of the Heart"))?.status)
        assertNull(db.listed("v5", listOf("Konoshita x")))
        db.mark(com.winlator.cmod.testlab.GameRef("Unlisted", "v5"), com.winlator.cmod.testlab.TestStatus.WORKS,
            com.winlator.cmod.testlab.MovieState.UNKNOWN, "")
        assertNull(db.listed("v5", listOf("Unlisted")))
    }

    private fun settle() = repeat(15) {
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200))
        Thread.sleep(40)
    }

    private fun shot(view: android.view.View, name: String) {
        val dir = System.getProperty("vn.shots") ?: System.getenv("VN_SHOTS") ?: return
        val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        File(dir, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun draw(suffix: String) {
        com.winlator.cmod.ComposeQueue.wake()
        list()
        val folder = File(context.filesDir, "desktop").apply { mkdirs() }
        val game = NewGame(Container(1), File(folder, "AdvHD.desktop"), listOf("If My Heart Had Wings", "Konosora"))
        val found = Found("If My Heart Had Wings", listOf(heart, other, VndbVn("v7", "An entry nobody tested")))
        for ((name, content) in listOf<Pair<String, @androidx.compose.runtime.Composable () -> Unit>>(
            "find" to { FindDialog("AdvHD", game.guesses, found, false, null, { emptyList() }, {}, { _, _ -> }) },
            "list" to {
                ListDialog(listOf(game to found, NewGame(Container(1), File(folder, "Unknown thing.desktop"), listOf("x")) to
                    Found("x", emptyList()), game to Found("Wings", listOf(other))), { emptyList() }, {}, {})
            })) {
            val activity = Robolectric.buildActivity(Host::class.java).setup().get()
            activity.setContent { WinZTheme { content() } }
            settle()
            shot(ShadowDialog.getLatestDialog().window!!.decorView, "vndb-$name-$suffix")
        }
        val activity = Robolectric.buildActivity(Host::class.java).setup().get()
        activity.setContent {
            WinZTheme {
                Surface {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        found.results.forEach { VndbVnRow(it, true) {} }
                        com.winlator.cmod.testlab.VndbCompatChips("v7", listOf("An entry nobody tested"), showUntested = true)
                    }
                }
            }
        }
        settle()
        shot(activity.window.decorView, "vndb-badges-$suffix")
    }

    @Test fun drawsPortrait() = draw("port")

    @Test @Config(qualifiers = "w800dp-h360dp-land-xhdpi") fun drawsLandscape() = draw("land")
}
