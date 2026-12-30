package com.winlator.cmod.core

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GameStartTest {
    @get:Rule val tmp = TemporaryFolder()

    /** A minimal PE header; [entry] is the section index that holds the entry point. */
    private fun pe(sections: List<String>, entry: Int = 0, wide: Boolean = false): ByteArray {
        val optional = if (wide) 240 else 224
        val b = ByteBuffer.allocate(0x80 + 24 + optional + 40 * sections.size).order(ByteOrder.LITTLE_ENDIAN)
        b.putShort(0, 0x5a4d); b.putInt(0x3c, 0x80); b.putInt(0x80, 0x4550)
        b.putShort(0x84 + 2, sections.size.toShort()); b.putShort(0x84 + 16, optional.toShort())
        b.putShort(0x98, if (wide) 0x20b else 0x10b)
        b.putInt(0x98 + 16, 0x1000 * (entry + 1) + 0x10)
        sections.forEachIndexed { i, name ->
            val at = 0x98 + optional + i * 40
            name.forEachIndexed { j, c -> b.put(at + j, c.code.toByte()) }
            b.putInt(at + 8, 0x1000); b.putInt(at + 12, 0x1000 * (i + 1))
        }
        return b.array()
    }

    private fun file(name: String, data: ByteArray) = File(tmp.root, name).apply { writeBytes(data) }

    @Test fun exeKinds() {
        val normal = ExeFile.read(file("a.exe", pe(listOf(".text", ".rdata", ".data", ".rsrc"))))!!
        assertEquals(ExeFile.Kind.PE32, normal.kind)
        assertFalse(normal.packed)
        assertEquals(ExeFile.Kind.PE64, ExeFile.read(file("b.exe", pe(listOf(".text"), wide = true)))!!.kind)
        assertTrue(ExeFile.read(file("c.exe", pe(listOf(".text", ".rsrc", "rjwkuulw", "iemfacyk"), entry = 3)))!!.packed)
        assertTrue(ExeFile.read(file("d.exe", pe(listOf(".text", ".enigma1"))))!!.packed)
        val ne = pe(listOf(".text")).also { it[0x80] = 'N'.code.toByte(); it[0x81] = 'E'.code.toByte() }
        assertEquals(ExeFile.Kind.WIN16, ExeFile.read(file("e.exe", ne))!!.kind)
        assertEquals(ExeFile.Kind.OTHER, ExeFile.read(file("f.exe", ByteArray(200)))!!.kind)
        assertNull(ExeFile.read(File(tmp.root, "missing.exe")))
    }

    @Test fun protectionsThatCannotWork() {
        assertEquals(Protection.STEAM, Protection.of(file("steam.exe", pe(listOf(".text", ".bind")))))
        assertEquals(Protection.SAFEDISC, Protection.of(file("sd.exe", pe(listOf(".text", "stxt371")))))
        assertEquals(Protection.SOFT_DENCHI, Protection.of(file("paltio.exe", pe(listOf(".text")) + "xxUCOpgDlg.dll".toByteArray())))
        assertEquals(Protection.ALPHA_ROM, Protection.of(file("alpha.exe", pe(listOf(".text")) + "SETTEC0000".toByteArray())))
        val plain = file("plain.exe", pe(listOf(".text")))
        assertEquals(Protection.SECUROM, Protection.of(file("sr.exe", pe(listOf(".text", ".cms_t")))))
        assertEquals(Protection.PLAY_DRM, Protection.of(file("launcher.exe", pe(listOf(".text")) + "data/Phdid.exe".toByteArray())))
        assertNull(Protection.of(plain))
        assertNull(Protection.of(file("notes.txt", ByteArray(10))))
        file("PROTECT.PRO", ByteArray(1))
        assertEquals(Protection.RING, Protection.of(plain))
    }

    @Test fun engineThatNeedsTheJapaneseCodePage() {
        val exe = file("game.exe", pe(listOf(".text")))
        assertFalse(JapaneseGame.isJapaneseEngine(exe))
        val other = File(tmp.newFolder("hoshi"), "HoshimemoHD.exe").apply { writeBytes(pe(listOf(".text"))) }
        File(other.parentFile, "Hoshimemo.hcb").writeText("x")
        assertTrue(JapaneseGame.isJapaneseEngine(other))
    }

    @Test fun patchDllsNextToTheGame() {
        file("DINPUT8.dll", pe(listOf(".text")))
        file("xinput1_3.dll", pe(listOf(".text")) + "Microsoft Corporation".toByteArray(Charsets.UTF_16LE))
        file("d3d9.dll", pe(listOf(".text"))) // not forced to Wine's copy, needs nothing
        assertEquals(listOf("dinput8"), PatchDlls.find(tmp.root))
        // A patch with the version info of the DLL it replaces, and Microsoft's own DLL.
        val microsoft = pe(listOf(".text")) + "Microsoft Corporation".toByteArray(Charsets.UTF_16LE)
        file("version.dll", microsoft)
        file("Winmm.dll", microsoft + "winmm.pdb".toByteArray())
        assertEquals(listOf("dinput8", "version"), PatchDlls.find(tmp.root))
        // A translation patch drawing through Direct2D, with the real DLL's version info.
        file("d2d1.dll", microsoft)
        assertEquals(listOf("d2d1", "dinput8", "version"), PatchDlls.find(tmp.root))
        assertEquals("dinput8=n,b", PatchDlls.merge(null, listOf("dinput8")))
        assertEquals("ddraw=n;dinput8=n,b", PatchDlls.merge("ddraw=n;", listOf("dinput8")))
        assertEquals("ddraw,dinput8=b", PatchDlls.merge("ddraw,dinput8=b", listOf("dinput8")))
    }

    @Test fun startHelpTriesEverySetupOnce() {
        var now = StartHelp.Setup("Box64", "INTERMEDIATE", "PERFORMANCE_TSO")
        val tried = linkedSetOf<String>()
        val order = ArrayList<String>()
        while (true) {
            tried += now.key(false)
            now = StartHelp.next(now, false, tried) ?: break
            order += now.key(false)
        }
        assertEquals(listOf("Box64:PERFORMANCE_TSO:0.4.5-vn", "FEXCore:INTERMEDIATE", "FEXCore:COMPATIBILITY", "FEXCore:STABILITY",
            "Box64:STABILITY:0.4.5-vn"), order)
        // 64-bit programs only have FEXCore presets.
        assertEquals("FEXCore:COMPATIBILITY",
            StartHelp.next(StartHelp.Setup("Box64", "INTERMEDIATE", "PERFORMANCE_TSO"), true, emptySet())!!.key(true))
        // Someone who already uses FEXCore gets the other emulator first.
        assertEquals("Box64:PERFORMANCE_TSO:0.4.5-vn",
            StartHelp.next(StartHelp.Setup("FEXCore", "INTERMEDIATE", "PERFORMANCE_TSO"), false, emptySet())!!.key(false))
    }

    @Test fun missingWineAddons() {
        assertEquals("mono-10.4.1", MissingRuntime.match("0024:err:mscoree:CLRRuntimeInfo_GetRuntimeHost Wine Mono is not installed")!!.component)
        assertEquals("gecko", MissingRuntime.match("0024:err:mshtml:create_document_object Could not find Wine Gecko. HTML rendering will be disabled.")!!.component)
    }

    @Test fun largerScreens() {
        assertEquals("1024x768", ScreenAdvisor.parse("vnscreen: mode 1024x768 desktop 1280x720").toString())
        assertEquals("1152x864", ScreenAdvisor.parse("0024:vnscreen: window 1024x768 desktop 1280x720").toString())
        assertEquals("1440x1080", ScreenAdvisor.parse("vnscreen: window 1280x960 desktop 1280x720").toString())
        assertEquals("1920x1080", ScreenAdvisor.parse("vnscreen: window 1920x1080 desktop 1280x720").toString())
        assertNull(ScreenAdvisor.parse("vnscreen: window 1280x720 desktop 1280x720"))
        assertEquals("1600x900", ScreenAdvisor.parse("vnscreen: framed 1280x720 desktop 1280x720").toString())
        assertNull(ScreenAdvisor.parse("vnscreen: framed 1920x1080 desktop 1920x1080"))
        assertEquals(ScreenAdvisor.Kind.FRAMED, ScreenAdvisor.kind("vnscreen: framed 1280x720 desktop 1280x720"))
        assertEquals(ScreenAdvisor.Kind.MODE, ScreenAdvisor.kind("vnscreen: mode 1024x768 desktop 1280x720"))
        assertNull(ScreenAdvisor.parse("vnscreen: mode 3840x2160 desktop 1280x720"))
        assertEquals("1280x960", ScreenAdvisor.forEngine("qlie", "1280x720"))
        assertNull(ScreenAdvisor.forEngine("qlie", "1366x768 (16:9)"))
    }

    /** A PE with one string table that has the given resource languages. */
    private fun peWithLanguages(vararg langs: Int): ByteArray {
        val data = pe(listOf(".rsrc")).copyOf(0x1000)
        val b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val raw = 0x400
        b.putInt(0x98 + 96 + 16, 0x1000) // resource directory RVA
        b.putInt(0x98 + 224 + 16, 0x1000 - raw); b.putInt(0x98 + 224 + 20, raw) // raw size and pointer
        fun dir(at: Int, entries: List<Pair<Int, Int>>) {
            b.putShort(raw + at + 14, entries.size.toShort())
            entries.forEachIndexed { i, (id, offset) -> b.putInt(raw + at + 16 + i * 8, id); b.putInt(raw + at + 20 + i * 8, offset) }
        }
        dir(0, listOf(6 to (0x80000000.toInt() or 0x40)))
        dir(0x40, listOf(1 to (0x80000000.toInt() or 0x80)))
        dir(0x80, langs.map { it to 0x100 })
        return data
    }

    private fun zip(vararg names: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out, charset("windows-31j")).use { z ->
            names.forEach { z.putNextEntry(java.util.zip.ZipEntry(it)); z.write(1); z.closeEntry() }
        }
        return out.toByteArray()
    }

    @Test fun japaneseSelfExtractors() {
        assertTrue(JapaneseGame.isJapanese(file("tie.exe", peWithLanguages(0x409, 0x411))))
        assertFalse(JapaneseGame.isJapanese(file("english.exe", peWithLanguages(0x409))))
        assertFalse(JapaneseGame.isJapanese(file("multi.exe", peWithLanguages(0x407, 0x411))))
        val kana = file("sfx.exe", pe(listOf(".text")) + zip("体験版/はじめに.txt", "体験版/game.exe"))
        assertTrue(JapaneseGame.isJapaneseArchive(kana))
        assertFalse(JapaneseGame.isJapaneseArchive(file("latin.exe", pe(listOf(".text")) + zip("data/readme.txt"))))
        assertFalse(JapaneseGame.isJapaneseArchive(file("plain.exe", pe(listOf(".text")))))
    }

    @Test fun kanaNamesMarkAJapaneseRelease() {
        // A CMVS trial: the exe is called in kana, its only resources are the tool's English version info.
        val named = File(tmp.newFolder("nora"), "ノラと皇女.exe").apply { writeBytes(peWithLanguages(0x409)) }
        assertTrue(JapaneseGame.isJapaneseFolder(named))
        // ExHibit: no resources, ASCII files, the game's folder is called in Japanese.
        val inside = File(tmp.newFolder("鍵を隠したカゴのトリ"), "ExHIBIT.exe").apply { writeBytes(pe(listOf(".text"))) }
        assertTrue(JapaneseGame.isJapaneseFolder(inside))
        // An English program in such a folder, and a Steam copy, stay as they are.
        val english = File(inside.parentFile, "tool.exe").apply { writeBytes(peWithLanguages(0x409)) }
        assertFalse(JapaneseGame.isJapaneseFolder(english))
        File(named.parentFile, "steam_api.dll").writeText("x")
        assertFalse(JapaneseGame.isJapaneseFolder(named))
    }

    @Test fun japaneseFolderNames() {
        assertTrue(JapaneseGame.hasKana(listOf("data.xp3", "はじめに.txt")))
        assertTrue(JapaneseGame.hasKana(listOf("セットアップ.exe")))
        assertFalse(JapaneseGame.hasKana(listOf("readme.txt", "说明.txt", "data")))
        val exe = file("game.exe", pe(listOf(".text")))
        file("おまけ.txt", ByteArray(1))
        assertTrue(JapaneseGame.isJapaneseFolder(exe))
        file("steam_api.dll", ByteArray(1))
        assertFalse(JapaneseGame.isJapaneseFolder(exe))
    }

    @Test
    fun direct3D12() {
        assertEquals(Direct3D12.Need.YES, Direct3D12.need(listOf("re_chunk_000.pak", "AJ_AceAttorneyTrilogy.exe")))
        assertEquals(Direct3D12.Need.MAYBE, Direct3D12.need(listOf("UnityPlayer.dll", "D3D12/", "D3D12/D3D12Core.dll")))
        assertEquals(Direct3D12.Need.NO, Direct3D12.need(listOf("game.exe", "data.xp3")))
        val off = "version=2.3.1,vkd3dVersion=None,vkd3dLevel=12_1"
        assertTrue(Direct3D12.isOff(off))
        val on = Direct3D12.with(off, Direct3D12.VERSION)
        assertFalse(Direct3D12.isOff(on))
        assertEquals("2.3.1", Direct3D12.value(on, "version"))
        assertEquals("12_1", Direct3D12.value(on, "vkd3dLevel"))
        assertEquals("2.3.1", Direct3D12.value(Direct3D12.with("version=1.10.3", Direct3D12.VERSION), "version"))
        // First step for a game that ships the Direct3D 12 files, then the usual ones with it still on.
        var now = StartHelp.Setup("FEXCore", "INTERMEDIATE", "PERFORMANCE_TSO")
        val tried = mutableSetOf(now.key(true))
        now = StartHelp.next(now, true, tried, true)!!
        assertTrue(now.d3d12)
        assertEquals("INTERMEDIATE", now.fexPreset)
        tried += now.key(true)
        now = StartHelp.next(now, true, tried, true)!!
        assertTrue(now.d3d12)
        assertEquals("COMPATIBILITY", now.fexPreset)
    }

    @Test fun installerNextToTheGame() {
        val game = file("BGI.exe", ByteArray(4))
        assertNull(StartHelp.installerBeside(game))
        val setup = file("Setup.exe", ByteArray(4))
        assertEquals("Setup.exe", StartHelp.installerBeside(game))
        assertNull(StartHelp.installerBeside(setup))
        assertNull(StartHelp.installerBeside(null))
    }
}
