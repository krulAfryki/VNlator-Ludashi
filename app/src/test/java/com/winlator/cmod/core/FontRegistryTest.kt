package com.winlator.cmod.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File

class FontRegistryTest {
    @get:Rule
    val temp = TemporaryFolder()

    /** A file with nothing but a 'name' table: full name [full]. */
    private fun font(file: File, full: String) {
        val text = full.toByteArray(Charsets.UTF_16BE)
        val out = ByteArrayOutputStream()
        DataOutputStream(out).apply {
            writeInt(0x00010000); writeShort(1); writeShort(0); writeShort(0); writeShort(0)
            writeInt(0x6e616d65); writeInt(0); writeInt(28); writeInt(18 + text.size)
            writeShort(0); writeShort(1); writeShort(18)
            writeShort(3); writeShort(1); writeShort(0x409); writeShort(4); writeShort(text.size); writeShort(0)
            write(text)
        }
        file.writeBytes(out.toByteArray())
    }

    @Test
    fun missingFontsAreAddedOnce() {
        val fonts = temp.newFolder("Fonts")
        font(File(fonts, "ume-tgo4.ttf"), "Ume Gothic")
        font(File(fonts, "arial.ttf"), "Arial")
        font(File(fonts, "\u3084.ttf"), "\u3084\u3055\u3057\u3055")
        font(File(fonts, "other.ttf"), "MS Gothic")
        File(fonts, "broken.ttf").writeText("no font")
        File(fonts, "coure.fon").writeText("bitmap")
        val reg = temp.newFile("system.reg")
        val before = "WINE REGISTRY Version 2\n\n[Software\\\\Microsoft\\\\Windows NT\\\\CurrentVersion\\\\Fonts] 1753725033\n" +
            "#time=1dbffe81de649b0\n\"Arial (TrueType)\"=\"arial.ttf\"\n\"MS Gothic (TrueType)\"=\"msgothic.ttc\"\n\n[Other] 1\n\"x\"=\"other.ttf\"\n"
        reg.writeText(before, Charsets.ISO_8859_1)
        assertEquals(3, FontRegistry.register(reg, fonts))
        val lines = reg.readText(Charsets.ISO_8859_1).lines()
        assertEquals("#time=1dbffe81de649b0", lines[3])
        assertTrue("\"Ume Gothic (TrueType)\"=\"ume-tgo4.ttf\"" in lines)
        assertTrue("\"\\x3084\\x3055\\x3057\\x3055 (TrueType)\"=\"\\x3084.ttf\"" in lines)
        assertTrue("\"MS Gothic (other.ttf) (TrueType)\"=\"other.ttf\"" in lines)
        assertEquals(before, lines.filterNot { it.contains("Ume") || it.contains("3084") || it.contains("(other.ttf)") }.joinToString("\n"))
        val time = reg.lastModified()
        assertEquals(0, FontRegistry.register(reg, fonts))
        assertEquals(time, reg.lastModified())
    }

    @Test
    fun aRegistryWithoutTheKeyStays() {
        val fonts = temp.newFolder("Fonts")
        font(File(fonts, "a.ttf"), "A")
        val reg = temp.newFile("system.reg")
        reg.writeText("WINE REGISTRY Version 2\n")
        assertEquals(0, FontRegistry.register(reg, fonts))
        assertEquals("WINE REGISTRY Version 2\n", reg.readText())
    }
}
