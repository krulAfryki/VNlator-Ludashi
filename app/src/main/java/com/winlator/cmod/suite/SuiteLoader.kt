package com.winlator.cmod.suite

import android.content.Context
import android.util.Log
import androidx.preference.PreferenceManager
import dalvik.system.DexClassLoader
import java.io.File

/**
 * Loads the installed test suite into this process, once. The files are checked against their manifest before every
 * load, and whatever the suite throws while it is loaded ends up in [error] instead of crashing the app.
 */
object SuiteLoader {
    /** Settings, "Compatibility test mode". */
    const val PREF = "test_lab"
    private const val TAG = "TestLab"

    class Loaded(val dir: File, val manifest: SuiteInstall.Manifest, val suite: TestSuite)

    @Volatile var loaded: Loaded? = null
        private set
    /** Why the last [load] failed, or null. */
    @Volatile var error: String? = null
        private set

    @JvmStatic
    fun isEnabled(context: Context) = PreferenceManager.getDefaultSharedPreferences(context).getBoolean(PREF, false)

    fun install(context: Context) = SuiteInstall(File(context.filesDir, "suite"))

    /** Runs, reports and logs: the folder the built-in suite used, so earlier runs are still there. */
    fun dataDir(context: Context) = File(context.filesDir, "testlab")

    @Synchronized
    fun load(context: Context): Loaded? {
        loaded?.let { return it }
        error = null
        try {
            val app = context.applicationContext
            val install = install(app)
            val (dir, manifest) = install.installed() ?: return null
            if (manifest.api != SuiteApi.VERSION) throw IllegalStateException(
                "the installed test suite is for another version of the app (${manifest.api}, needed ${SuiteApi.VERSION})")
            install.verify(dir, manifest)
            File(dir, SuiteInstall.DEX).setReadOnly()
            val libraries = File(dir, "lib/arm64-v8a").path
            val loader = DexClassLoader(File(dir, SuiteInstall.DEX).path, null, libraries, app.classLoader)
            val suite = loader.loadClass(SuiteApi.ENTRY).getDeclaredConstructor().newInstance() as TestSuite
            suite.attach(SuiteHostImpl(app, dir))
            return Loaded(dir, manifest, suite).also { loaded = it }
        } catch (e: Throwable) {
            fail("load", e)
            return null
        }
    }

    fun fail(what: String, e: Throwable) {
        Log.e(TAG, "test suite: $what failed", e)
        error = e.message ?: e.javaClass.simpleName
    }

    /** [block] on the suite, or [fallback] when there is none or it throws. */
    fun <T> withSuite(context: Context, fallback: T, block: (TestSuite) -> T): T {
        val suite = load(context)?.suite ?: return fallback
        return try { block(suite) } catch (e: Throwable) { fail("call", e); fallback }
    }

    /** True while the app has to open the test screen at its start. Only loads the suite when a run may wait. */
    @JvmStatic
    fun needsScreen(context: Context): Boolean {
        if (!isEnabled(context) && !File(dataDir(context), "run.json").isFile) return false
        return withSuite(context, false) { it.needsScreen() }
    }

    /** A run goes on: the suite must not be replaced. */
    fun runActive(context: Context): Boolean = withSuite(context, false) { it.watch()?.active == true }
}
