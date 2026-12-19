package io.github.m96chan.droidrunner.bridge

/**
 * Admission policy for the isolated FM Bridge service.
 *
 * The bridge is deliberately opt-in and requires an explicit start action.
 * A null intent (including an unexpected system recreation) never starts it.
 */
internal object FmBridgePolicy {
    const val ACTION_START = "io.github.m96chan.droidrunner.bridge.action.START"
    const val ACTION_STOP = "io.github.m96chan.droidrunner.bridge.action.STOP"

    fun shouldStart(enabled: Boolean, action: String?): Boolean =
        enabled && action == ACTION_START
}
