package com.genivibe.apps.sandguard.core

/**
 * The numbers a session runs by, in the one place both apps read them from.
 *
 * These are not arbitrary: each was chosen against something that went wrong,
 * and each has to be the same on both platforms or the apps behave differently
 * for no reason anybody decided. They used to be spelled out on each side, and
 * an equivalence review found five that had quietly diverged - a code field
 * watched for 45 seconds on one and three minutes on the other, a bar that
 * turned red at different times. So the Swift copy is generated from this file
 * by `ios/Tools/rules-from-android.py` and CI fails if it drifts.
 *
 * Anything platform-shaped stays out: Android's minimum WebView version and its
 * desktop user agent have no counterpart, and how long a screen has to come
 * back before its tunnel goes down is a question about activities.
 */
object SessionRules {

    /** How often the tunnel's counters are sampled to notice a stall. */
    const val STALL_SAMPLE_SECONDS = 5

    /**
     * Sending with nothing coming back for this long is a stalled tunnel.
     *
     * The session looks connected and carries nothing, which is the hardest
     * failure here to read, so it is worth saying out loud.
     */
    const val STALL_SECONDS = 20

    /** A dead peer should be reported in seconds, not left spinning. */
    const val HANDSHAKE_TIMEOUT_MILLIS = 12_000

    /** Bounds the exit-address probe in the session menu. */
    const val PROBE_TIMEOUT_MILLIS = 8_000

    /**
     * How long a two-step login is watched for its code field.
     *
     * A code that arrives by SMS or mail is the reason the watch exists, and it
     * takes longer than a page load.
     */
    const val OTP_WATCH_SECONDS = 3 * 60

    /** How often the page is asked whether the code field has appeared. */
    const val OTP_POLL_MILLIS = 1_500

    /** How long a note about the page stays up. */
    const val NOTE_SECONDS = 4

    /**
     * How long a passing message stays up.
     *
     * Android cannot set this - it is what `Toast.LENGTH_SHORT` happens to be -
     * so it is written down here for the platform that can, rather than left to
     * differ by a second for no reason.
     */
    const val TOAST_SECONDS = 2

    /** Long enough for a reload, short enough not to leave a spinner stuck. */
    const val REFRESH_SPINNER_SECONDS = 20

    /** How many lines of the session log are kept. */
    const val LOG_CAPACITY = 400
}
