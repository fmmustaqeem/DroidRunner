package io.github.m96chan.droidrunner.bridge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FmBridgeSettingsPolicyTest {
    @Test
    fun bridgeDefaultsToDisabledAndCannotStartUntilEnabled() {
        assertFalse(FmBridgePolicy.shouldStart(false, FmBridgePolicy.ACTION_START))
    }

    @Test
    fun enabledBridgeStillRequiresExplicitStart() {
        assertTrue(FmBridgePolicy.shouldStart(true, FmBridgePolicy.ACTION_START))
        assertFalse(FmBridgePolicy.shouldStart(true, null))
    }

    @Test
    fun stopAndUnexpectedActionsAreRejected() {
        assertFalse(FmBridgePolicy.shouldStart(true, FmBridgePolicy.ACTION_STOP))
        assertFalse(FmBridgePolicy.shouldStart(true, "unexpected"))
    }
}
