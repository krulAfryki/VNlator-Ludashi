package com.winlator.cmod.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.core.VnTextAssembler.Line
import com.winlator.cmod.ui.theme.WinZOverlayTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Renders the "Game text" sidebar panel; with VN_SHOTS=<dir> the pictures are saved. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class, qualifiers = "w800dp-h600dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TextPanelTest {
    class Host : ComponentActivity() {
        override fun onCreate(savedInstanceState: android.os.Bundle?) {
            setTheme(R.style.AppTheme)
            super.onCreate(savedInstanceState)
        }
    }

    private fun shot(name: String, running: Boolean, incomplete: Boolean, lines: List<Line>) {
        val activity = Robolectric.buildActivity(Host::class.java).setup().get()
        activity.setContentView(ComposeView(activity).apply {
            setContent {
                WinZOverlayTheme {
                    Surface(Modifier.width(320.dp).fillMaxHeight(), color = MaterialTheme.colorScheme.surface) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            TextPanelContent(true, true, running, incomplete, lines, overlay = false, japaneseOnly = true,
                                {}, {}, {}, {}, {}, {}, {})
                        }
                    }
                }
            }
        })
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
        val dir = System.getProperty("vn.shots") ?: System.getenv("VN_SHOTS") ?: return
        val view = activity.window.decorView
        val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(picture))
        java.io.File(dir, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun lines() = shot("text-panel", true, false, listOf(
        Line(1, null, "フィレンツェ"),
        Line(2, null, "花の都という名を持つこの街のもっとも高き場所で、その二人は眼下に広がる人と、人によって作られた建造物の群れを眺めていた。"),
        Line(3, "アリス", "「………ねぇ、ウサギ」"),
        Line(4, "ウサギ", "「ハイ、アリスさま！　お呼びでございましょうかっ」"),
    ))

    @Test fun beforeRestart() = shot("text-panel-restart", false, false, emptyList())
}
