package com.winlator.cmod.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VnUpdatesOrderTest {
    @Test fun commitTimeDecides() {
        // APK built without the published set (run 1) against an older download (run 50).
        assertFalse(VnUpdates.isNewer(50, 1_000, 1, 2_000))
        assertTrue(VnUpdates.isNewer(2, 3_000, 40, 2_000))
    }

    @Test fun setWithoutATimeIsOlder() {
        assertFalse(VnUpdates.isNewer(50, 0, 1, 2_000))
        assertFalse(VnUpdates.isNewer(2, 3_000, 40, 0)) // APK without times: build numbers
        assertTrue(VnUpdates.isNewer(41, 3_000, 40, 0))
    }

    @Test fun sameSourcesFallBackToTheBuildNumber() {
        assertTrue(VnUpdates.isNewer(5, 2_000, 4, 2_000))
        assertFalse(VnUpdates.isNewer(4, 2_000, 4, 2_000))
        assertTrue(VnUpdates.isNewer(4, 0, -1, 0))
    }
}
