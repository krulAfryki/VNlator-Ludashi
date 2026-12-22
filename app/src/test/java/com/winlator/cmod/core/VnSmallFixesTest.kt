package com.winlator.cmod.core

import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class VnSmallFixesTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun tar(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        TarArchiveOutputStream(XZCompressorOutputStream(out)).use { tar ->
            for ((name, text) in entries) {
                val entry = TarArchiveEntry(name, true)
                entry.size = text.length.toLong()
                tar.putArchiveEntry(entry)
                tar.write(text.toByteArray())
                tar.closeArchiveEntry()
            }
        }
        return out.toByteArray()
    }

    private fun extract(archive: ByteArray, dest: File, confined: Boolean) =
        TarCompressorUtils.extract(TarCompressorUtils.Type.XZ, ByteArrayInputStream(archive), dest, null, confined)

    @Test fun packagesCannotWriteOutsideTheirFolder() {
        val root = temporary.newFolder()
        val dest = File(root, "dest").apply { mkdirs() }
        assertTrue(extract(tar("./ok.txt" to "fine"), dest, true))
        assertEquals("fine", File(dest, "ok.txt").readText())
        assertFalse(extract(tar("../evil.txt" to "bad"), dest, true))
        assertFalse(File(root, "evil.txt").exists())
    }

    @Test fun packagesCannotWriteThroughALink() {
        val root = temporary.newFolder()
        val dest = File(root, "dest").apply { mkdirs() }
        val outside = File(root, "outside").apply { mkdirs() }
        java.nio.file.Files.createSymbolicLink(File(dest, "lib").toPath(), outside.toPath())
        assertFalse(TarCompressorUtils.isInside(dest, File(dest, "lib/x.txt")))
        assertFalse(extract(tar("lib/x.txt" to "bad"), dest, true))
        assertFalse(File(outside, "x.txt").exists())
    }

    private fun lnk(path: ByteArray, unicode: String? = null): ByteArray {
        val header = if (unicode == null) 0x1C else 0x24
        val b = ByteBuffer.allocate(1024).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(0, 0x4C); b.putInt(0x14, 2)
        val info = 0x4C
        b.putInt(info + 4, header); b.putInt(info + 16, header)
        b.position(info + header); b.put(path); b.put(0)
        val suffix = b.position() - info
        b.put(0); b.putInt(info + 24, suffix)
        if (unicode != null) {
            b.putInt(info + 28, b.position() - info)
            unicode.forEach { b.putChar(it) }; b.putChar('\u0000')
            b.putInt(info + 32, b.position() - info); b.putChar('\u0000')
        }
        return b.array()
    }

    @Test fun readsWindowsShortcuts() {
        assertEquals("C:\\Game\\game.exe", MSLink.parseTarget(lnk("C:\\Game\\game.exe".toByteArray())))
        val japanese = "C:\\月姫\\game.exe"
        assertEquals(japanese, MSLink.parseTarget(lnk(japanese.toByteArray(charset("windows-31j")))))
        assertEquals("C:\\é\\a.exe", MSLink.parseTarget(lnk("C:\\?\\a.exe".toByteArray(), "C:\\é\\a.exe")))
        val broken = temporary.newFile("broken.lnk").apply { writeBytes(byteArrayOf(0x4C, 0, 0, 0, 1)) }
        assertEquals("", MSLink.parseFilePath(broken))
    }

    @Test fun missingRuntimesMapToPackagesThatContainThem() {
        fun component(dll: String) =
            MissingRuntime.match("0024:err:module:import_dll Library $dll (which is needed by L\"D:\\\\g\\\\a.exe\") not found")?.component
        assertEquals("vcredist2022_dll", component("mfc140u.dll"))
        assertEquals("vcredist2015", component("atl140.dll"))
        assertEquals("vcredist2013", component("mfc120u.dll"))
        assertEquals("vcredist2013_dll", component("MSVCR120.dll"))
        assertEquals("vcredist2008", component("vcomp90.dll"))
        assertEquals("vcredist2005", component("vcomp.dll"))
        assertEquals("mfc42", component("mfc42u.dll"))
        assertNull(component("steam_api.dll"))
        assertTrue(MissingRuntime.isManual(component("msvbvm60.dll")!!))
    }

    @Test fun sharesTheLogsOfTheLastDay() {
        val now = 10L * 24 * 60 * 60 * 1000
        fun log(name: String, age: Long) = temporary.newFile(name).apply { writeText(name); setLastModified(now - age) }
        val fresh = log("fresh.txt", 1000)
        val old = (1..5).map { log("old$it.txt", it * 2L * 24 * 60 * 60 * 1000 - 1) }
        assertEquals(listOf(fresh), LogShare.pick(old + fresh, now))
        assertEquals(old.take(3), LogShare.pick(old, now + 24L * 60 * 60 * 1000))
    }

    @Test fun charactersBecomeKeysyms() {
        assertEquals('a'.code, TextInput.keysym('a'.code))
        assertEquals(0xe9, TextInput.keysym(0xe9))
        assertEquals(0x01003042, TextInput.keysym(0x3042))
        assertEquals(0xff0d, TextInput.keysym('\n'.code))
        assertEquals(0, TextInput.keysym(7))
    }

    @Test fun screenshotsLeaveOutTheBlackBars() {
        assertEquals(android.graphics.Rect(240, 0, 2160, 1080), Screenshot.gameArea(2400, 1080, 240, 0, 1920, 1080))
        assertEquals(android.graphics.Rect(0, 0, 2400, 1080), Screenshot.gameArea(2400, 1080, 0, 0, 0, 0))
    }
}
