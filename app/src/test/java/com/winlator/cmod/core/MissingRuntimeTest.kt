package com.winlator.cmod.core

import com.winlator.cmod.components.Component
import com.winlator.cmod.components.ComponentCatalog
import com.winlator.cmod.components.ComponentStep
import com.winlator.cmod.components.OfflineComponentInstaller
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class MissingRuntimeTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun line(dll: String) =
        "0024:err:module:import_dll Library $dll (which is needed by L\"D:\\\\Game\\\\game.exe\") not found"

    private fun component(dll: String) = MissingRuntime.match(line(dll))?.component

    @Test fun everyMappedDllGoesToAPackageThatHoldsIt() {
        val expected = mapOf(
            "vcredist2022_dll" to "mfc140 mfc140u MFCM140 msvcp140 msvcp140_atomic_wait vcruntime140_1 concrt140 vcomp140 vccorlib140 vcamp140",
            "vcredist2013" to "mfc120 mfc120u mfcm120u vcomp120 vcamp120 vccorlib120",
            "vcredist2013_dll" to "msvcp120 msvcr120",
            "vcredist2012_dll" to "msvcp110 msvcr110",
            "vcredist2010" to "mfc100 mfc100u mfcm100 vcomp100 atl100",
            "vcredist2010_dll" to "msvcp100 msvcr100",
            "vcredist2008" to "mfc90 mfc90u mfcm90 vcomp90 atl90",
            "vcredist2008_dll" to "msvcp90 msvcr90",
            "vcredist2005" to "mfc80 mfc80u mfcm80 atl80 vcomp",
            "vcredist2005_dll" to "msvcp80 msvcr80",
            "mfc42" to "mfc42 MFC42u",
            "mfc40" to "mfc40 mfc40u",
            "vbrun6" to "msvbvm60",
            "oalinst_dll" to "OpenAL32",
            "physx" to "PhysXLoader",
            "XLiveRedist" to "xlive",
            "" to "mfc110 mfc110u vcamp110 mfc70 mfc71u atl71 atl120 atl140 msvbvm50",
        )
        for ((package_, dlls) in expected) for (dll in dlls.split(' '))
            assertEquals(dll, package_, component("$dll.dll"))
    }

    @Test fun otherDllsSayNothing() {
        for (dll in listOf("steam_api.dll", "lua5.1.dll", "krmovie.dll", "d3dx9_43.dll", "openal32x.dll"))
            assertNull(dll, component(dll))
    }

    @Test fun whatCannotBeInstalledIsManual() {
        assertTrue(MissingRuntime.isManual(component("mfc110u.dll")!!))
        assertTrue(MissingRuntime.isManual(component("msvbvm60.dll")!!))
    }

    @Test fun eachDllWithoutPackageIsReportedOnce() {
        val seen = ArrayList<String>()
        val detector = MissingRuntime.Detector { seen.add(it.dll) }
        for (dll in listOf("mfc110u.dll", "mfc71.dll", "MFC110U.dll", "mfc100u.dll", "mfcm100.dll")) detector.call(line(dll))
        assertEquals(listOf("mfc110u.dll", "mfc71.dll", "mfc100u.dll"), seen)
    }

    // ---- the catalog's mfc42 -------------------------------------------------------------------

    private fun step(action: String, vararg f: Pair<String, String>) = ComponentStep(action, JSONObject(mapOf("action" to action, *f)))
    private fun entry(name: String, vararg steps: ComponentStep) = Component(name, "", "", "ready", emptyList(), steps.toList())

    @Test fun mfc42TakesTheAnsiDllFromTheVc6Archive() {
        val archive = step("archive_extract", "url" to "https://github.com/x/y/releases/download/z/vcredist6__libs.tar.xz")
        val catalog = listOf(
            entry("mfc42", step("copy_dll", "file_name" to "mfc42u.dll", "dest" to "win32")),
            entry("vcredist6", archive, step("copy_dll", "file_name" to "*", "dest" to "win32"), step("override_dll", "dll" to "msvcrt")),
        )
        val fixed = ComponentCatalog.withFixes(catalog)
        val mfc42 = fixed.first { it.name == "mfc42" }
        assertEquals(listOf("mfc42.dll", "mfc42u.dll"), mfc42.steps.filter { it.action == "copy_dll" }.map { it.str("file_name") })
        assertEquals(listOf("mfc42", "mfc42u"), mfc42.steps.filter { it.action == "override_dll" }.map { it.str("dll") })
        assertTrue(OfflineComponentInstaller.canInstall(mfc42, fixed.associateBy { it.name }))
        assertEquals(fixed.last(), catalog.last())
        assertEquals(fixed, ComponentCatalog.withFixes(fixed))
    }

    // ---- the game's own installers --------------------------------------------------------------

    private fun game(vararg files: String): File {
        val root = tmp.newFolder()
        val dir = File(root, "bin").apply { mkdirs() }
        for (f in files) File(dir, f).apply { parentFile!!.mkdirs(); writeText("x") }
        return dir
    }

    @Test fun installerOfTheRightYearIsNamed() {
        val dir = game(
            "../_CommonRedist/vcredist/2008/vcredist_x86.exe",
            "../_CommonRedist/vcredist/2012/vcredist_x64.exe",
            "../_CommonRedist/vcredist/2012/vcredist_x86.exe",
        )
        assertEquals("..\\_CommonRedist\\vcredist\\2012\\vcredist_x86.exe", RuntimeInstallers.find(dir, "mfc110u.dll"))
        assertNull(RuntimeInstallers.find(dir, "mfc100u.dll"))
        assertNull(RuntimeInstallers.find(dir, "mfc71.dll"))
    }

    @Test fun installerWithoutAYearAndOtherKinds() {
        val dir = game("redist/vcredist_x86.exe", "redist/oalinst.exe", "vbrun60sp6.exe")
        assertEquals("redist\\vcredist_x86.exe", RuntimeInstallers.find(dir, "MFC90.dll"))
        assertEquals("redist\\oalinst.exe", RuntimeInstallers.find(dir, "OpenAL32.dll"))
        assertEquals("vbrun60sp6.exe", RuntimeInstallers.find(dir, "msvbvm60.dll"))
        assertNull(RuntimeInstallers.find(dir, "xlive.dll"))
    }
}
