package com.winlator.cmod.core

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ShaderCacheTest {
    private val proxy = "MZ new VNShaderCacheProxy 1".toByteArray()
    private val windows: File = Files.createTempDirectory("windows").toFile().apply {
        File(this, "system32").mkdirs()
        File(this, "syswow64").mkdirs()
    }

    private fun file(name: String) = File(windows, name)
    private fun apply(enabled: Boolean, assets: ByteArray? = proxy) = ShaderCache.apply(windows, enabled) { assets }

    @Test
    fun swapsAndRestoresTheCompiler() {
        file("syswow64/d3dcompiler_43.dll").writeText("MZ microsoft")
        assertEquals(1, apply(true))
        assertEquals(String(proxy), file("syswow64/d3dcompiler_43.dll").readText())
        assertEquals("MZ microsoft", file("syswow64/d3dcompiler_43_ms.dll").readText())
        // A second launch keeps the real one and takes a newer stand-in.
        assertEquals(1, apply(true, "MZ newer VNShaderCacheProxy 2".toByteArray()))
        assertEquals("MZ microsoft", file("syswow64/d3dcompiler_43_ms.dll").readText())
        assertEquals(0, apply(false))
        assertEquals("MZ microsoft", file("syswow64/d3dcompiler_43.dll").readText())
        assertFalse(file("syswow64/d3dcompiler_43_ms.dll").exists())
    }

    @Test
    fun leavesWinesCompilerAlone() {
        val builtin = "MZ.. Wine builtin DLL"
        file("system32/d3dcompiler_47.dll").writeText(builtin)
        assertEquals(0, apply(true))
        assertEquals(builtin, file("system32/d3dcompiler_47.dll").readText())
        assertFalse(file("system32/d3dcompiler_47_ms.dll").exists())
    }

    @Test
    fun aReinstalledCompilerReplacesTheStoredOne() {
        file("syswow64/d3dcompiler_46.dll").writeText("MZ one")
        apply(true)
        file("syswow64/d3dcompiler_46.dll").writeText("MZ two")
        apply(true)
        assertEquals("MZ two", file("syswow64/d3dcompiler_46_ms.dll").readText())
    }

    @Test
    fun withoutBundledStandInsNothingChanges() {
        file("syswow64/d3dcompiler_43.dll").writeText("MZ microsoft")
        assertEquals(0, apply(true, null))
        assertEquals("MZ microsoft", file("syswow64/d3dcompiler_43.dll").readText())
    }
}
