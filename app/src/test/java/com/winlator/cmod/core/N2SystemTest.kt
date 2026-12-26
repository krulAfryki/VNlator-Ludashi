package com.winlator.cmod.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class N2SystemTest {
    @get:Rule val temporary = TemporaryFolder()

    /** A PE file with one resource section that holds a version block with [internalName]. */
    private fun program(internalName: String): File {
        val rsrc = 0x200
        val b = ByteBuffer.allocate(0x600).order(ByteOrder.LITTLE_ENDIAN)
        b.putShort(0, 0x5a4d); b.putInt(0x3c, 0x40)
        b.putInt(0x40, 0x4550); b.putShort(0x44, 0x14c); b.putShort(0x46, 1); b.putShort(0x54, 224)
        val opt = 0x58
        b.putShort(opt, 0x10b); b.putInt(opt + 92, 16); b.putInt(opt + 96 + 2 * 8, 0x1000); b.putInt(opt + 96 + 2 * 8 + 4, 0x400)
        val section = opt + 224
        ".rsrc".forEachIndexed { i, c -> b.put(section + i, c.code.toByte()) }
        b.putInt(section + 8, 0x400); b.putInt(section + 12, 0x1000); b.putInt(section + 16, 0x400); b.putInt(section + 20, rsrc)
        // Type 16 (version) -> name 1 -> language 0x411 -> data.
        fun directory(at: Int, id: Int, next: Int) {
            b.putShort(rsrc + at + 14, 1); b.putInt(rsrc + at + 16, id); b.putInt(rsrc + at + 20, next)
        }
        directory(0, 16, 0x80000000.toInt() or 0x20)
        directory(0x20, 1, 0x80000000.toInt() or 0x40)
        directory(0x40, 0x411, 0x60)
        val text = "InternalName\u0000\u0000$internalName\u0000"
        b.putInt(rsrc + 0x60, 0x1100); b.putInt(rsrc + 0x64, text.length * 2)
        text.forEachIndexed { i, c -> b.putChar(rsrc + 0x100 + i * 2, c) }
        return temporary.newFile().apply { writeBytes(b.array()) }
    }

    @Test fun recognisesTheProgramByItsVersionInfo() {
        assertTrue(N2System.isProgram(program("Nitroplus system 2")))
        assertTrue(N2System.isProgram(program("NITROPLUS SYSTEM")))
        assertFalse(N2System.isProgram(program("Nitroplus")))
        assertFalse(N2System.isProgram(program("SiglusEngine")))
        assertFalse(N2System.isProgram(temporary.newFile().apply { writeText("not a program") }))
        assertFalse(N2System.isProgram(temporary.newFile().apply { writeBytes(program("x").readBytes().copyOf(0x80)) }))
        assertFalse(N2System.isProgram(File(temporary.root, "missing.exe")))
    }

    @Test fun esyncIsOffOnlyForThisEngine() {
        for (n2 in listOf(false, true)) for (current in listOf("", "0", "1")) for (fix in listOf("0", "1")) {
            val env = EnvVars()
            if (current.isNotEmpty()) env.put("WINEESYNC", current)
            val off = n2 && fix != "0"
            assertEquals(off, N2System.turnEsyncOff(env, n2, fix))
            assertEquals("$n2 '$current' $fix", if (off) "0" else current, env.get("WINEESYNC"))
        }
    }
}
