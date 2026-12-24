package com.winlator.cmod.core

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GuestFilesTest {
    @get:Rule val temp = TemporaryFolder()

    private fun file(path: String) = File(temp.root, path).apply { parentFile!!.mkdirs(); writeText("x") }

    private fun link(path: String, target: File) =
        Files.createSymbolicLink(File(temp.root, path).apply { parentFile!!.mkdirs() }.toPath(), target.toPath())

    private fun drives(): Map<Char, File> {
        file("c/readme.txt")
        file("d/Game/説明書 #1.pdf")
        file("d/Game/Manual/Index.HTML")
        file("d/Game/setup.exe")
        file("outside/secret.pdf")
        link("dos/c:", File(temp.root, "c"))
        link("dos/d:", File(temp.root, "d"))
        link("dos/z:", temp.root)
        link("d/Game/out.pdf", File(temp.root, "outside/secret.pdf"))
        link("d/Game/away", File(temp.root, "outside"))
        return GuestFiles.drives(File(temp.root, "dos"))
    }

    @Test
    fun mapsWindowsPathsWithoutRegardToCase() {
        val drives = drives()
        assertEquals(setOf('c', 'd'), drives.keys)
        assertEquals("説明書 #1.pdf", GuestFiles.resolve("D:\\Game\\説明書 #1.pdf", drives)!!.name)
        assertEquals("Index.HTML", GuestFiles.resolve("d:\\game\\manual\\index.html", drives)!!.name)
    }

    @Test
    fun refusesWhatIsNotADocumentInsideADrive() {
        val drives = drives()
        for (path in listOf(
            "D:\\Game\\setup.exe", "D:\\Game\\missing.pdf", "D:\\Game", "E:\\a.pdf", "Z:\\outside\\secret.pdf",
            "D:\\..\\outside\\secret.pdf", "D:\\Game\\..\\..\\outside\\secret.pdf", "D:\\Game\\out.pdf",
            "D:\\Game\\away\\secret.pdf", "Game\\x.pdf", "\\\\server\\share\\x.pdf", "mailto:a@b.c",
            "content://com.android.contacts/1.pdf", "D:x.pdf", ""
        )) assertNull(path, GuestFiles.resolve(path, drives))
        assertFalse(GuestFiles.isInside(File(temp.root, "outside/secret.pdf"), drives.values))
        assertTrue(GuestFiles.isInside(File(temp.root, "d/Game/setup.exe"), drives.values))
    }

    @Test
    fun registersTheDocumentTypesOnlyWithTheHelper() {
        val wine = temp.newFolder("wine")
        val registry = File(wine, "system.reg")
        registry.writeText("WINE REGISTRY Version 2\n\n[Software\\\\Classes\\\\.pdf] 1\n@=\"pdffile\"\n")
        val before = registry.readText()
        GuestFiles.register(wine)
        assertEquals(before, registry.readText())
        file("wine/drive_c/vnprobe/vnopen.exe")
        GuestFiles.register(wine)
        WineRegistryEditor(registry).use {
            assertEquals("VNlator.Document", it.getStringValue("Software\\Classes\\.pdf", null))
            assertEquals("VNlator.Document", it.getStringValue("Software\\Classes\\.html", null))
            assertNotNull(it.getStringValue("Software\\Classes\\VNlator.Document\\shell\\open\\command", null))
        }
    }
}
