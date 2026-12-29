package com.winlator.cmod.core

import com.winlator.cmod.core.LastStart.Why
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset

class StartFilesTest {
    @get:Rule val temp = TemporaryFolder()
    private val plenty = 5L shl 30

    /** A minimal 32-bit program with one section of [raw] bytes, [missing] of them cut off. */
    private fun exe(file: File, raw: Int = 0x2000, missing: Int = 0): File {
        val b = ByteBuffer.allocate(0x200 + raw).order(ByteOrder.LITTLE_ENDIAN)
        b.putShort(0, 0x5a4d)
        b.putInt(0x3c, 0x40)
        b.putInt(0x40, 0x4550)
        b.putShort(0x44, 0x14c)
        b.putShort(0x46, 1)
        b.putShort(0x54, 224)
        b.putShort(0x58, 0x10b)
        val section = 0x58 + 224
        b.putInt(section + 8, raw)
        b.putInt(section + 12, 0x1000)
        b.putInt(section + 16, raw)
        b.putInt(section + 20, 0x200)
        file.parentFile!!.mkdirs()
        file.writeBytes(b.array().copyOf(0x200 + raw - missing))
        return file
    }

    private fun check(exe: File?, folder: File? = exe?.parentFile, wanted: String = "D:\\g\\moon.exe", free: Long = plenty,
                      windows: String? = "D:\\g") = StartFiles.check(exe, wanted, folder, windows, free)

    private fun whys(reasons: List<LastStart.Reason>) = reasons.map { it.why }

    @Test fun aHealthyFolderSaysNothing() {
        val exe = exe(File(temp.root, "Moon/moon.exe"))
        File(exe.parentFile, "data.xp3").writeText("x")
        File(exe.parentFile, "save.dat").writeText("")
        File(exe.parentFile, "Pokémon café.txt").writeText("x")
        assertEquals(emptyList<LastStart.Reason>(), check(exe))
    }

    @Test fun missingDamagedAndFull() {
        assertEquals(listOf(Why.EXE_GONE), whys(check(null)))
        assertEquals(emptyList<Why>(), whys(check(null, wanted = "D:\\g\\moon.lnk")))
        assertEquals(listOf(Why.DISK_FULL), whys(check(exe(File(temp.root, "a/moon.exe")), free = 10L shl 20)))
        val empty = File(temp.root, "b/moon.exe").apply { parentFile!!.mkdirs(); writeText("") }
        assertTrue(Why.DAMAGED in whys(check(empty)))
        val text = File(temp.root, "c/moon.exe").apply { parentFile!!.mkdirs(); writeText("<html>not found</html>") }
        assertEquals(listOf(Why.DAMAGED), whys(check(text)))
        assertEquals(listOf(Why.DAMAGED), whys(check(exe(File(temp.root, "d/moon.exe"), raw = 0x4000, missing = 0x3000))))
        assertEquals(emptyList<Why>(), whys(check(exe(File(temp.root, "e/moon.exe"), missing = 0x100))))
    }

    @Test fun wrongProgram() {
        val setup = exe(File(temp.root, "Moon/setup.exe"))
        assertEquals(listOf(Why.TOOL), whys(check(setup)))
        File(temp.root, "Moon/game.exe").writeText("x")
        assertEquals(listOf(Why.INSTALLER), whys(check(File(temp.root, "Moon/game.exe").also { exe(it) })))
        exe(File(temp.root, "Kami/kami.exe"))
        val patched = exe(File(temp.root, "Kami/English patch 1.1/kami.exe"))
        val reason = check(patched).single()
        assertEquals(LastStart.Reason(Why.PATCH_FOLDER, "English patch 1.1", "kami.exe"), reason)
    }

    @Test fun folderContents() {
        val exe = exe(File(temp.root, "Moon/moon.exe"))
        val folder = exe.parentFile!!
        File(folder, "voice.xp3").writeText("")
        File(folder, "bgm.part").writeText("x")
        java.io.RandomAccessFile(File(folder, "Moon.iso"), "rw").use { it.setLength(60L shl 20) }
        assertEquals(listOf(Why.UNFINISHED, Why.EMPTY_FILES, Why.NOT_UNPACKED), whys(check(exe)))
        assertEquals(listOf(Why.LONG_PATH), whys(check(exe(File(temp.root, "n/moon.exe")), windows = "D:\\" + "x".repeat(255))))
        // Download and the like are not judged.
        assertEquals(emptyList<Why>(), whys(check(exe, folder = null)))
    }

    @Test fun brokenNames() {
        fun as437(text: String) = String(text.toByteArray(Charset.forName("windows-31j")), Charset.forName("IBM437"))
        fun as1252(text: String) = String(text.toByteArray(Charset.forName("windows-31j")), Charset.forName("windows-1252"))
        assertTrue(StartFiles.isWrongName(as437("シナリオ.ks")))
        assertTrue(StartFiles.isWrongName(as1252("セーブデータ")))
        assertTrue(StartFiles.isWrongName("\uFFFD\uFFFD.xp3"))
        for (fine in listOf("data.xp3", "シナリオ.ks", "Pokémon.txt", "Ünïcode éàè.png", "설치.exe", "Fête à l'été.ogg"))
            assertFalse(fine, StartFiles.isWrongName(fine))
        val exe = exe(File(temp.root, "Moon/moon.exe"))
        File(exe.parentFile, as437("シナリオ.ks")).writeText("x")
        assertEquals(listOf(Why.NAMES), whys(check(exe)))
    }
}
