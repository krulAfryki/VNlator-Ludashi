package com.winlator.cmod.suite

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R
import com.winlator.cmod.ui.ThemedAlertHost

/**
 * The screens of the downloaded test suite. A run restarts the app after every game; [MainActivity] comes here and
 * the suite goes on.
 */
class SuiteActivity : AppCompatActivity() {
    private var screen: SuiteScreen? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        com.winlator.cmod.ui.UiStrings.install(this)
        val suite = SuiteLoader.load(this)?.suite
        if (suite != null) try {
            screen = suite.screen(this).also { setContentView(it.view) }
        } catch (e: Throwable) {
            SuiteLoader.fail("screen", e)
        }
        if (screen == null) {
            val message = SuiteLoader.error?.let { getString(R.string.testsuite_failed, it) } ?: getString(R.string.testsuite_missing)
            ThemedAlertHost.info(this, getString(R.string.testlab_title), message, Runnable { close() })
        }
    }

    private fun safe(what: String, block: (SuiteScreen) -> Unit) {
        val current = screen ?: return
        try { block(current) } catch (e: Throwable) { SuiteLoader.fail(what, e) }
    }

    override fun onResume() {
        super.onResume()
        safe("onResume") { it.onResume() }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (ThemedAlertHost.dismissTop()) return
        val handled = try { screen?.onBack() == true } catch (e: Throwable) { SuiteLoader.fail("onBack", e); false }
        if (!handled) close()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        safe("onPermissionResult") { it.onPermissionResult() }
    }

    override fun onDestroy() {
        safe("onDestroy") { it.onDestroy() }
        screen = null
        super.onDestroy()
    }

    private fun close() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
        finish()
    }

    companion object {
        @JvmStatic
        fun open(context: Context) = context.startActivity(Intent(context, SuiteActivity::class.java))
    }
}
