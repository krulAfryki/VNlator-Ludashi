package com.winlator.cmod.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GuestBridgeTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun guestClipboardDoesNotBounceBackOrOverwriteNewerAndroidText() {
        val sync = ClipboardSync()
        assertEquals("a\r\nb", sync.serveToGuest("a\nb"))
        // The served text coming back, after the user copied something else on Android.
        assertNull(sync.acceptFromGuest("a\r\nb\u0000", "newer"))
        assertNull(sync.acceptFromGuest("same", "same"))
        assertNull(sync.acceptFromGuest("", "x"))
        assertEquals("line\ntwo", sync.acceptFromGuest("line\r\ntwo", "newer"))
        assertEquals("a\nb", sync.acceptFromGuest("a\nb", "line\ntwo"))
    }

    @Test(expected = IOException::class)
    fun oversizedRequestIsRejected() {
        val bytes = ByteArrayOutputStream().also { DataOutputStream(it).writeInt(Int.MAX_VALUE) }.toByteArray()
        WineRequestHandler.readBytes(DataInputStream(ByteArrayInputStream(bytes)), 1024)
    }

    @Test
    fun onlyWebUrlsAreOpened() {
        assertTrue(WineRequestHandler.isWebUrl("HTTPS://vndb.org"))
        assertTrue(WineRequestHandler.isWebUrl("http://example.com"))
        assertFalse(WineRequestHandler.isWebUrl("file:///sdcard/a"))
        assertFalse(WineRequestHandler.isWebUrl("intent://x#Intent;end"))
    }

    @Test
    fun zipWithCp932NamesIsReadCompletely() {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes, Charset.forName("windows-31j")).use { zip ->
            for (name in listOf("ok1.ttf", "游ゴシック.ttc", "__MACOSX/x.ttf", "sub/ok2.ttf")) {
                zip.putNextEntry(ZipEntry(name)); zip.write(1); zip.closeEntry()
            }
        }
        val names = ArrayList<String>()
        WineFontManager.forEachZipFile(ByteArrayInputStream(bytes.toByteArray())) { name, _ -> names.add(name) }
        assertEquals(listOf("ok1.ttf", "游ゴシック.ttc", "sub/ok2.ttf"), names)
    }

    @Test
    fun interruptedBackupIsNeverTheOriginal() {
        val target = temp.newFile("a.dll").apply { writeText("original") }
        val backup = File(temp.root, "orig/a.dll")
        File(temp.root, "orig").mkdirs()
        File(temp.root, "orig/a.dll.part").writeText("cut")
        WinePatchOverlay.backUp(target, backup)
        assertEquals("original", backup.readText())
        assertFalse(File(temp.root, "orig/a.dll.part").exists())
    }

    @Test
    fun onlyADriveLetterTakenByTheContainerMovesItsDisc() {
        assertEquals(mapOf('f' to "one", 'g' to "two"),
            VirtualDiscs.moveOffTakenLetters(mapOf('e' to "two", 'f' to "one"), setOf('e')))
        assertEquals(mapOf('e' to "one"), VirtualDiscs.moveOffTakenLetters(mapOf('e' to "one"), setOf('c', 'd')))
    }

    @Test
    fun oldDiscHelperIsDetected() {
        val old = temp.newFile("old.exe").apply { writeText("MZ usage") }
        val new = temp.newFile("new.exe").apply { writeText("MZ\u0000${VirtualDiscs.REQUEST_MARKER}\u0000") }
        assertFalse(VirtualDiscs.supportsRequestFile(old))
        assertTrue(VirtualDiscs.supportsRequestFile(new))
    }

    @Test
    fun isoShiftJisNamesMultiExtentAndVersions() {
        val image = temp.newFile("d.iso")
        val sector = 2048
        val data = ByteArray(sector * 22)
        fun le32(off: Int, v: Int) { for (i in 0..3) data[off + i] = (v shr (8 * i)).toByte() }
        "CD001".toByteArray().copyInto(data, 16 * sector + 1)
        data[16 * sector] = 1
        le32(16 * sector + 156 + 2, 20)
        le32(16 * sector + 156 + 10, sector)
        data[17 * sector] = 0xff.toByte()
        "CD001".toByteArray().copyInto(data, 17 * sector + 1)
        var pos = 20 * sector
        fun record(name: ByteArray, size: Int, flags: Int) {
            val len = 33 + name.size + (1 - name.size % 2)
            data[pos] = len.toByte()
            le32(pos + 2, 21)
            le32(pos + 10, size)
            data[pos + 25] = flags.toByte()
            data[pos + 32] = name.size.toByte()
            name.copyInto(data, pos + 33)
            pos += len
        }
        record("BIG.DAT;1".toByteArray(), 2048, 0x80)
        record("BIG.DAT;1".toByteArray(), 10, 0)
        record("SAVE.TXT;2".toByteArray(), 7, 0)
        record("SAVE.TXT;1".toByteArray(), 5, 0)
        record("説明.TXT;1".toByteArray(Charset.forName("windows-31j")), 3, 0)
        image.writeBytes(data)
        image.inputStream().channel.use { channel ->
            val entries = IsoImage(channel).entries().associate { it.path to it.size }
            assertEquals(mapOf("BIG.DAT" to 2058L, "SAVE.TXT" to 7L, "説明.TXT" to 3L), entries)
        }
    }
}
