package com.genivibe.apps.sandguard.tunnel

/**
 * Whether any of the app's screens is on screen.
 *
 * This is what decides whether the tunnel should be up at all, and it is a
 * question about the *app*, not about one window. Moving from one window to
 * another never leaves the app - Android starts the incoming screen before it
 * stops the outgoing one - so the count does not reach zero on the way, and a
 * switch between two windows sharing a tunnel costs nothing: no teardown, no
 * second handshake, not even a wait.
 *
 * It lives in the Application rather than in the service because the service
 * comes and goes with sessions and would miss the starts that happened before
 * it existed.
 */
class ScreenCount {

    private var started = 0

    val inFront: Boolean get() = started > 0

    /** Returns whether the app has just come to the front. */
    fun started(): Boolean {
        started += 1
        return started == 1
    }

    /**
     * Returns whether the app has just gone away.
     *
     * True is not quite proof: a screen being recreated - a rotation, a theme
     * change - destroys the old one before building the new, so the count
     * touches zero while the app is still in front. Whoever acts on this waits
     * a moment and asks [inFront] again.
     */
    fun stopped(): Boolean {
        started = maxOf(0, started - 1)
        return started == 0
    }
}
