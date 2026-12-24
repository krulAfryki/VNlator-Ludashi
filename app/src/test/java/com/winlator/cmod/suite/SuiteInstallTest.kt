package com.winlator.cmod.suite

import com.winlator.cmod.testlab.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SuiteInstallTest {
    @get:Rule val folder = TemporaryFolder()

    private val published = HashMap<String, ByteArray>()
    private val root by lazy { File(folder.root, "suite") }
    private val install by lazy {
        SuiteInstall(root) { url, to, max ->
            val bytes = published[url.removePrefix(SuiteInstall.BASE)] ?: throw java.io.FileNotFoundException(url)
            if (bytes.size > max) throw java.io.IOException("download too large")
            to.writeBytes(bytes)
        }
    }

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun publish(run: Long, api: Int = SuiteApi.VERSION,
                        files: Map<String, String> = mapOf("suite.jar" to "dex$run", "lib/arm64-v8a/libx.so" to "so", "models/a" to "m"),
                        listed: Map<String, String> = files) {
        val zip = java.io.ByteArrayOutputStream()
        ZipOutputStream(zip).use { out ->
            for ((name, text) in files) {
                out.putNextEntry(ZipEntry(name))
                out.write(text.toByteArray())
            }
        }
        val bytes = zip.toByteArray()
        published[SuiteInstall.ZIP] = bytes
        published[SuiteInstall.REMOTE_MANIFEST] = Json.write(linkedMapOf("schema" to 1, "api" to api, "run" to run, "commit" to "abc",
            "size" to bytes.size, "sha256" to sha(bytes), "files" to listed.mapValues { sha(it.value.toByteArray()) })).toByteArray()
    }

    private fun failure(problem: SuiteInstall.Problem, block: () -> Unit) {
        try {
            block()
            fail("expected $problem")
        } catch (e: SuiteInstall.Failure) {
            assertEquals(e.message, problem, e.problem)
        }
    }

    @Test fun installsAndSwitchesToANewVersion() {
        assertNull(install.installed())
        publish(1)
        install.install(install.check())
        val (first, manifest) = install.installed()!!
        assertEquals(1, manifest.run)
        assertEquals("dex1", File(first, "suite.jar").readText())
        assertFalse("Android refuses to load a writable dex", java.nio.file.attribute.PosixFilePermission.OWNER_WRITE in
            java.nio.file.Files.getPosixFilePermissions(File(first, "suite.jar").toPath()))
        install.verify(first, manifest)
        assertFalse(install.isUpdate(install.check()))
        publish(2)
        assertTrue(install.isUpdate(install.check()))
        install.install(install.check())
        assertEquals(2, install.installed()!!.second.run)
        assertFalse(first.exists())
    }

    @Test fun theLoadedVersionStays() {
        publish(1)
        install.install(install.check())
        val loaded = install.installed()!!.first
        publish(2)
        install.install(install.check(), loaded)
        assertTrue(File(loaded, "suite.jar").isFile)
        // The same number again, over damaged files that are loaded: another folder.
        val second = install.installed()!!.first
        File(second, "lib/arm64-v8a/libx.so").apply { setWritable(true); writeText("changed") }
        assertTrue(install.isUpdate(install.check()))
        install.install(install.check(), second)
        assertEquals("changed", File(second, "lib/arm64-v8a/libx.so").readText())
        val (third, manifest) = install.installed()!!
        install.verify(third, manifest)
    }

    @Test fun changedOrAddedCodeIsNotLoaded() {
        publish(1)
        install.install(install.check())
        val (dir, manifest) = install.installed()!!
        File(dir, "lib/arm64-v8a/liby.so").writeText("new")
        failure(SuiteInstall.Problem.CORRUPT) { install.verify(dir, manifest) }
        File(dir, "lib/arm64-v8a/liby.so").delete()
        install.verify(dir, manifest)
        File(dir, "suite.jar").apply { setWritable(true); writeText("changed") }
        failure(SuiteInstall.Problem.CORRUPT) { install.verify(dir, manifest) }
    }

    @Test fun anotherInterfaceIsRefusedBeforeTheDownload() {
        publish(1, api = SuiteApi.VERSION + 1)
        published.remove(SuiteInstall.ZIP)
        failure(SuiteInstall.Problem.APP_TOO_OLD) { install.check() }
        publish(1, api = SuiteApi.VERSION - 1)
        failure(SuiteInstall.Problem.SUITE_TOO_OLD) { install.check() }
    }

    @Test fun nothingPublished() {
        failure(SuiteInstall.Problem.NOT_PUBLISHED) { install.check() }
    }

    @Test fun badDownloadsInstallNothing() {
        publish(1)
        val good = install.check()
        // Another zip than the manifest says.
        publish(2)
        failure(SuiteInstall.Problem.CORRUPT) { install.install(good.copy(size = published[SuiteInstall.ZIP]!!.size.toLong())) }
        // A file whose content is not the listed one.
        publish(1, files = mapOf("suite.jar" to "evil"), listed = mapOf("suite.jar" to "good"))
        failure(SuiteInstall.Problem.CORRUPT) { install.install(install.check()) }
        // A file the manifest does not name, one that is missing, and no dex.
        publish(1, files = mapOf("suite.jar" to "d", "extra" to "e"), listed = mapOf("suite.jar" to "d"))
        failure(SuiteInstall.Problem.CORRUPT) { install.install(install.check()) }
        publish(1, files = mapOf("suite.jar" to "d"), listed = mapOf("suite.jar" to "d", "models/a" to "m"))
        failure(SuiteInstall.Problem.CORRUPT) { install.install(install.check()) }
        publish(1, files = mapOf("models/a" to "m"))
        failure(SuiteInstall.Problem.CORRUPT) { install.install(install.check()) }
        assertNull(install.installed())
        assertEquals(emptyList<String>(), root.listFiles().orEmpty().map { it.name })
    }

    @Test fun entryNamesThatLeaveTheFolder() {
        for (name in listOf("../x", "a/../../x", "/etc/x", "a\\..\\x", "a//b", "./a", "", "manifest.json"))
            assertFalse(name, SuiteInstall.safeName(name))
        assertTrue(SuiteInstall.safeName("lib/arm64-v8a/libonnxruntime.so"))
        publish(1, files = mapOf("suite.jar" to "d", "../evil" to "e"))
        failure(SuiteInstall.Problem.CORRUPT) { install.check() }
        publish(1, files = mapOf("suite.jar" to "d", "../evil" to "e"), listed = mapOf("suite.jar" to "d"))
        failure(SuiteInstall.Problem.CORRUPT) { install.install(install.check()) }
        assertFalse(File(folder.root, "evil").exists())
    }

    @Test fun onlyGithubOverHttps() {
        assertTrue(SuiteInstall.allowed(URL(SuiteInstall.BASE + SuiteInstall.ZIP)))
        assertTrue(SuiteInstall.allowed(URL("https://release-assets.githubusercontent.com/x")))
        assertFalse(SuiteInstall.allowed(URL("http://github.com/x")))
        assertFalse(SuiteInstall.allowed(URL("https://github.com.example.org/x")))
        assertFalse(SuiteInstall.allowed(URL("https://evilgithubusercontent.com/x")))
    }

    @Test fun removeTakesEverything() {
        publish(1)
        install.install(install.check())
        install.remove()
        assertNull(install.installed())
        assertFalse(root.exists())
    }

    @Test fun theWatchdogActsOnASilentOrMissingApp() {
        assertEquals(SuiteWatchService.Action.NOTHING, SuiteWatchService.decide(60_000, false))
        assertEquals(SuiteWatchService.Action.START, SuiteWatchService.decide(100_000, false))
        assertEquals(SuiteWatchService.Action.NOTHING, SuiteWatchService.decide(100_000, true))
        assertEquals(SuiteWatchService.Action.END_AND_START, SuiteWatchService.decide(6 * 60_000, true))
    }
}
