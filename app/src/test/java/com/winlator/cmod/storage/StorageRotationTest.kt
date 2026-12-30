package com.winlator.cmod.storage

import android.content.res.Configuration
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A backup or restore runs in the screen's own scope: a screen rebuilt on rotation cancels it half way, with no message.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class, qualifiers = "w400dp-h800dp-port",
    shadows = [com.winlator.cmod.container.DisplayXPresentModeTest.GpuShadow::class])
class StorageRotationTest {
    @Test fun turningThePhoneKeepsTheScreen() {
        val controller = Robolectric.buildActivity(StorageActivity::class.java).setup()
        val before = controller.get()
        controller.configurationChange(Configuration(before.resources.configuration).apply {
            orientation = Configuration.ORIENTATION_LANDSCAPE
            screenWidthDp = 800
            screenHeightDp = 400
        })
        assertSame(before, controller.get())
    }
}
