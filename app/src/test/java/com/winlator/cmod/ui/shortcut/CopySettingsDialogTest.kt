package com.winlator.cmod.ui.shortcut

import android.os.Looper
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import com.winlator.cmod.ComposeQueue
import com.winlator.cmod.R
import com.winlator.cmod.ui.theme.WinZTheme
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** "Copy settings from game" reads every shortcut and icon: that must not happen on the UI thread. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class CopySettingsDialogTest {
    class Host : AppCompatActivity() {
        override fun onCreate(savedInstanceState: android.os.Bundle?) {
            setTheme(R.style.AppTheme)
            super.onCreate(savedInstanceState)
        }
    }

    @Test fun gamesAreLoadedInTheBackground() {
        val calls = LinkedBlockingQueue<Boolean>()
        ComposeQueue.wake()
        val activity = Robolectric.buildActivity(Host::class.java).setup().get()
        activity.setContent {
            WinZTheme {
                CopySettingsDialog(load = { calls.add(Looper.myLooper() == Looper.getMainLooper()); emptyList() },
                    onDismiss = {}, onPick = {})
            }
        }
        var onMain: Boolean? = null
        for (i in 0 until 50) {
            shadowOf(Looper.getMainLooper()).idle()
            ComposeQueue.wake()
            onMain = calls.poll(100, TimeUnit.MILLISECONDS)
            if (onMain != null) break
        }
        assertEquals(false, onMain)
    }
}
