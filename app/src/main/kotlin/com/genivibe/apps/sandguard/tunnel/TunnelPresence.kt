package com.genivibe.apps.sandguard.tunnel

/**
 * Whether the tunnel should be up, and for whom.
 *
 * The tunnel exists for whoever is looking at it: nothing reads a page that is
 * not on screen, so a tunnel behind one is a peer kept warm and a keepalive
 * going out every few seconds for nobody. That makes the rule simple to state
 * and easy to get wrong in the details, which is why the details live here as
 * plain Kotlin rather than inside a Service that needs a device to run.
 *
 * Exactly one window holds the screen at a time - Android answers that with
 * `onTopResumedActivityChanged`, which is true for one activity in the whole
 * system even when two are side by side. So this never has to arbitrate; it
 * only has to remember who it was and decide what that costs.
 */
class TunnelPresence {

    /** The window that has the screen, or null when the app is away. */
    var foreground: String? = null
        private set

    /** What acquiring the screen should do to the tunnel underneath. */
    enum class Acquisition {
        /** The tunnel is already this window's own and running. */
        KEEP,

        /** Build it: absent, suspended, or on another window's profile. */
        REBUILD,
    }

    /**
     * [window] now has the screen.
     *
     * A window that wants a different profile simply gets it. Only one tunnel
     * can be up, but which one is no longer a question worth interrupting
     * somebody for: whichever window is being looked at is the answer.
     */
    fun took(
        window: String,
        wantedProfileId: String,
        runningProfileId: String?,
        isReady: Boolean,
        suspended: Boolean,
    ): Acquisition {
        foreground = window
        val mine = runningProfileId == wantedProfileId
        return if (mine && isReady && !suspended) Acquisition.KEEP else Acquisition.REBUILD
    }

    /**
     * [window] no longer has the screen.
     *
     * This says nothing about the tunnel: another of the app's windows may be
     * taking it in the same breath. Only the app going away decides that. A
     * window that never had the screen is ignored, which is what a stale
     * callback from a window already replaced looks like.
     */
    fun gaveUp(window: String) {
        if (foreground != window) return
        foreground = null
    }

    /** The session ended; nobody holds anything. */
    fun cleared() {
        foreground = null
    }
}
