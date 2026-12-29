package com.winlator.cmod.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VnWowBox64Test {
    private fun build(run: Long, time: Long, hash: Char) = VnWowBox64.Build(run, time, "0123456789", hash.toString().repeat(64))

    @Test fun `a published build replaces an older one, never the same or a newer one`() {
        assertTrue(build(5, 200, 'a').replaces(build(4, 100, 'b')))
        assertFalse(build(5, 100, 'a').replaces(build(4, 200, 'b')))
        assertFalse("same file", build(6, 300, 'a').replaces(build(4, 100, 'a')))
        assertTrue("no build in the app", build(1, 100, 'a').replaces(null))
    }

    @Test fun `every build replaces that of an APK without a manifest`() {
        assertTrue(build(1, 100, 'a').replaces(VnWowBox64.Build(0, 0, "", "")))
    }
}
