package io.github.m96chan.droidrunner.bridge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FmBridgePolicyTest {

    @Test
    fun disabledBridgeNeverStarts() {
        assertFalse(FmBridgePolicy.shouldStart(false, FmBridgePolicy.ACTION_START))
    }

    @Test
    fun enabledBridgeRequiresExplicitStartAction() {
        assertTrue(FmBridgePolicy.shouldStart(true, FmBridgePolicy.ACTION_START))
        assertFalse(FmBridgePolicy.shouldStart(true, null))
        assertFalse(FmBridgePolicy.shouldStart(true, "unexpected"))
    }

    @Test
    fun stopActionNeverStartsBridge() {
        assertFalse(FmBridgePolicy.shouldStart(true, FmBridgePolicy.ACTION_STOP))
    }
}
