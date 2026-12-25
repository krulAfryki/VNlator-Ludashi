package com.winlator.cmod.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.RandomAccessFile

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, application = android.app.Application::class)
class WineFontManagerTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val key = "Software\\Wine\\Fonts\\Replacements"
    private val all = setOf("Ume Gothic", "Ume P Gothic", "Ume UI Gothic", "Ume Mincho", "Ume P Mincho",
        "Noto Sans CJK JP", "Noto Serif CJK JP")
    private val pGothic = "\uFF2D\uFF33 \uFF30\u30B4\u30B7\u30C3\u30AF"

    @Test
    fun msNamesMapToUme() {
        val map = WineFontManager.replacements(all)
        assertEquals("Ume Gothic", map["MS Gothic"])
        assertEquals("Ume P Gothic", map["MS PGothic"])
        assertEquals("Ume P Gothic", map[pGothic])
        assertEquals("Ume UI Gothic", map["MS UI Gothic"])
        assertEquals("Ume Mincho", map["MS \u660E\u671D"])
        assertEquals("Ume P Mincho", map["MS PMincho"])
        assertEquals("Noto Sans CJK JP", map["GulimChe"])
        assertEquals("Noto Serif CJK JP", map["\uBC14\uD0D5\uCCB4"])
        assertEquals("Ume P Gothic", map["IPAPGothic"])
    }

    /** Wine asks for these three names, by pitch and family, when a font is missing or has no Japanese. */
    @Test
    fun missingFontsFallBackLikeOnWindows() {
        val map = WineFontManager.replacements(all)
        assertEquals("Ume Gothic", map["Liberation Mono"])
        assertEquals("Ume P Gothic", map["Liberation Sans"])
        assertEquals("Ume P Mincho", map["Liberation Serif"])
        assertNull(map["Arial"])
        assertNull(WineFontManager.replacements(setOf("Noto Sans CJK JP"))["Liberation Sans"])
    }

    @Test
    fun withoutUmeTheNamesFallBackToNoto() {
        val map = WineFontManager.replacements(setOf("Noto Sans CJK JP", "Noto Serif CJK JP"))
        assertEquals("Noto Sans CJK JP", map["MS UI Gothic"])
        assertEquals("Noto Serif CJK JP", map["MS Mincho"])
        assertEquals("Noto Sans CJK JP", map["IPAGothic"])
        assertTrue(WineFontManager.replacements(emptySet()).isEmpty())
    }

    @Test
    fun oldIpaEntriesAreReplacedAndUserEntriesStay() {
        val reg = temp.newFile("user.reg")
        WineRegistryEditor(reg).use {
            it.setCreateKeyIfNotExist(true)
            it.setStringValue(key, "MS UI Gothic", "IPAPGothic")
            it.setStringValue(key, pGothic, "IPAPGothic")
            it.setStringValue(key, "SimSun", "My Font")
        }
        WineRegistryEditor(reg).use {
            it.setCreateKeyIfNotExist(true)
            WineFontManager.writeReplacements(it, WineFontManager.replacements(all - "Noto Serif CJK JP"))
        }
        WineRegistryEditor(reg).use {
            assertEquals("Ume UI Gothic", it.getStringValue(key, "MS UI Gothic"))
            assertEquals("Ume P Gothic", it.getStringValue(key, pGothic))
            assertEquals("My Font", it.getStringValue(key, "SimSun"))
        }
        WineRegistryEditor(reg).use {
            it.setCreateKeyIfNotExist(true)
            WineFontManager.writeReplacements(it, emptyMap())
        }
        WineRegistryEditor(reg).use {
            assertNull(it.getStringValue(key, "MS UI Gothic", null))
            assertNull(it.getStringValue(key, "IPAGothic", null))
            assertEquals("My Font", it.getStringValue(key, "SimSun"))
        }
    }

    @Test
    fun msFontsAreFoundWithAnIdeographicSpaceAndLostKana() {
        val mapping = WineFontManager.replacements(setOf("Ume Gothic", "Ume P Gothic", "Ume UI Gothic", "Ume Mincho", "Ume P Mincho"))
        val space = "\u3000"
        assertEquals("Ume P Gothic", mapping["\uFF2D\uFF33$space\uFF30\u30B4\u30B7\u30C3\u30AF"])
        assertEquals("Ume Gothic", mapping["MS$space\u30B4\u30B7\u30C3\u30AF"])
        assertEquals("Ume UI Gothic", mapping["MS${space}UI${space}Gothic"])
        assertEquals("Ume Mincho", mapping["\uFF2D\uFF33$space\u660E\u671D"])
        assertEquals("Ume P Mincho", mapping["MS${space}PMincho"])
        assertEquals("Ume Gothic", mapping["MS ????"])
        assertEquals("Ume P Gothic", mapping["MS P????"])
        assertEquals("Ume Mincho", mapping["MS ??"])
    }

    @Test
    fun bundledIpaFilesAreRemoved() {
        val dir = temp.newFolder("Fonts")
        fun sized(name: String, size: Long) = File(dir, name).also { f -> RandomAccessFile(f, "rw").use { it.setLength(size) } }
        val bundled = sized("ipag.ttf", 6235344)
        val other = sized("ipagp.ttf", 1000)
        WineFontManager.removeBundledIpaFonts(dir)
        assertFalse(bundled.exists())
        assertTrue("another file of that name stays without our marker", other.exists())
        val marker = File(dir, ".vn_ipa_fonts").also { it.writeText("1") }
        WineFontManager.removeBundledIpaFonts(dir)
        assertFalse(other.exists())
        assertFalse(marker.exists())
    }
}
