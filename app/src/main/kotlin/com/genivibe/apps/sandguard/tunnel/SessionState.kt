package com.genivibe.apps.sandguard.tunnel

/** What the session screen is showing right now. */
sealed interface SessionState {
    data object Idle : SessionState

    /** The tunnel is coming up; nothing has been loaded yet. */
    data class Starting(val profileName: String) : SessionState

    /** The device is configured and waiting for the peer to answer. */
    data class Handshaking(val profileName: String) : SessionState

    /** The proxy is live: [proxyUrl] is what the WebView must be pointed at. */
    data class Ready(
        val profileName: String,
        val proxyUrl: String,
        val exitAddress: String? = null,
        val stats: String? = null,
        /**
         * The tunnel is up, the peer answers handshakes, and no data is coming
         * back. The session looks connected and carries nothing.
         */
        val stalled: Boolean = false,
    ) : SessionState

    /**
     * The session is open but its tunnel is down, because nothing is on screen.
     *
     * Not an error and not an ending: the page is still there and the tunnel
     * comes back when the window is looked at again. It is a state of its own
     * because a request made in it should wait for the tunnel rather than fail
     * against it.
     */
    data class Suspended(val profileName: String) : SessionState

    data class Failed(val message: String) : SessionState

    data class Finished(val reason: FinishReason) : SessionState
}

enum class FinishReason {

    /** The user closed the session, or left the app. */
    USER,

    /** The tunnel died underneath us. */
    TUNNEL_LOST,
}

/** Everything the service needs to run one session. */
data class SessionRequest(
    val profileId: String,
    val profileName: String,
    val configText: String,
    val verboseLog: Boolean,
)
