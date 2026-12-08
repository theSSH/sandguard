package com.genivibe.apps.sandguard.tunnel

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Binder
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.genivibe.apps.sandguard.R
import com.genivibe.apps.sandguard.ui.WindowSwitchActivity
import com.genivibe.apps.sandguard.OpenWindow
import com.genivibe.apps.sandguard.OpenWindows
import com.genivibe.apps.sandguard.SandGuardApp
import com.genivibe.apps.sandguard.core.CredentialMatcher
import com.genivibe.apps.sandguard.core.SessionNotice
import com.genivibe.apps.sandguard.core.SessionRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns the tunnel for the lifetime of one browsing session.
 *
 * It is a foreground service rather than activity-scoped state so that the
 * countdown keeps running (and the tunnel keeps being torn down on time) while
 * the session screen is rotated, backgrounded, or briefly killed.
 */
class TunnelService : Service() {

    inner class LocalBinder : Binder() {
        val service: TunnelService get() = this@TunnelService
    }

    private val binder = LocalBinder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<SessionState>(SessionState.Idle)
    val state: StateFlow<SessionState> = _state.asStateFlow()


    private var tunnel: NativeTunnel? = null
    private var stallWatcher: Job? = null
    private var sessionJob: Job? = null
    private var profileName: String = ""
    private var lastRequest: SessionRequest? = null

    /** Who has the screen, and what that means for the tunnel. */
    private val presence = TunnelPresence()

    /** Set while the tunnel is down because nothing is on screen. */
    private var suspended = false


    override fun onCreate() {
        super.onCreate()
        // The notification names the page it is holding open, and a session with
        // no timer has no ticker to redraw it - so follow the windows instead.
        scope.launch { OpenWindows.windows.collect { refreshNotification() } }
        followTheApp()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startFromRepository(
                profileId = intent.getStringExtra(EXTRA_PROFILE_ID),
                window = intent.getStringExtra(EXTRA_WINDOW),
            )
            ACTION_STOP -> stopSession(FinishReason.USER)
        }
        return START_NOT_STICKY
    }

    /**
     * Loads the profile itself instead of taking its text through an Intent, so
     * key material never leaves the process it is stored in.
     */
    private fun startFromRepository(profileId: String?, window: String? = null) {
        // Started with startForegroundService: the notification has to go up now,
        // whatever happens to the profile lookup.
        startForegroundWith(buildNotification())
        val request = requestFor(profileId) ?: return
        startSession(request, window = window)
    }

    /**
     * Reads the profile here rather than taking its text through an Intent, so
     * key material never leaves the process it is stored in.
     */
    private fun requestFor(profileId: String?): SessionRequest? {
        val app = SandGuardApp.from(this)
        val profile = app.profiles.list().firstOrNull { it.id == profileId }
        if (profile == null) {
            _state.value = SessionState.Failed(getString(R.string.error_no_profile))
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            return null
        }
        val configText = runCatching { app.profiles.configOf(profile) }.getOrElse { failure ->
            fail(failure)
            return null
        }
        return SessionRequest(
            profileId = profile.id,
            profileName = profile.name,
            configText = configText,
            verboseLog = app.settings.current.verboseLog,
        )
    }

    /** The profile the tunnel is currently on - a window checks it is still its own. */
    val runningProfileId: String? get() = lastRequest?.profileId

    /** Starts (or restarts) a session. Any previous tunnel is torn down first. */
    /**
     * Windows currently showing this session.
     *
     * There is one tunnel and there can be several windows on it - a link that
     * arrives while someone is browsing opens its own. Closing one window must
     * not take the tunnel away from the others, so the last one out turns off
     * the light.
     */
    private val windows = mutableSetOf<String>()

    /**
     * Brings a session up for [window], or joins the one already running.
     *
     * Two windows on the same profile share the tunnel: rebuilding it would
     * knock out the window that is already using it, for no gain - the proxy is
     * a local port and both can go through it. A window that wants a *different*
     * profile does replace the tunnel, because only one can be up at a time; the
     * displaced window notices and offers to reconnect.
     *
     * [rebuild] is for the one case where joining is wrong: a reconnect asks
     * for this same tunnel to be *made again*, because the peer it has has
     * stopped answering. Joining it there would hand back the tunnel that is
     * already broken and report success.
     */
    fun startSession(
        request: SessionRequest,
        window: String? = null,
        rebuild: Boolean = false,
        keepClock: Boolean = false,
    ) {
        window?.let(windows::add)
        activeProfile = request.profileId to request.profileName
        val running = _state.value
        val sameProfile = lastRequest?.profileId == request.profileId
        if (!rebuild && sameProfile && (running is SessionState.Ready || running is SessionState.Handshaking)) {
            logf("session: joined the running tunnel (%s, %d windows)", request.profileName, windows.size)
            return
        }

        isReady = false
        sessionJob?.cancel()
        closeTunnel()

        profileName = request.profileName
        lastRequest = request
        logf("session: starting %s", request.profileName)
        _state.value = SessionState.Starting(request.profileName)
        posted = null
        startForegroundWith(buildNotification())

        sessionJob = scope.launch {
            // Only an explicit choice in settings overrides the profile. What
            // the network suggests is written to the log as advice, because
            // quietly rewriting someone's configuration hides the problem it
            // is meant to solve.
            val mtu = SandGuardApp.from(this@TunnelService).settings.current.tunnelMtu
            adviseOnMtu(mtu)
            // Bringing a tunnel up is a blocking call into Go: cancelling the
            // job does not stop it, it only means nobody wants the result any
            // more. Catching that as a failure used to tear down the session
            // that had already replaced this one.
            val started = try {
                withContext(Dispatchers.IO) {
                    NativeTunnelBridge.start(request.configText, request.verboseLog, mtu = mtu)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                fail(failure)
                return@launch
            }
            if (!isActive) {
                logf("session: discarding a superseded tunnel")
                started.stop()
                return@launch
            }
            tunnel = started

            _state.value = SessionState.Handshaking(request.profileName)
            try {
                withContext(Dispatchers.IO) { started.waitForHandshake(SessionRules.HANDSHAKE_TIMEOUT_MILLIS) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                fail(failure)
                return@launch
            }

            watchForStall(started)
            _state.value = SessionState.Ready(
                profileName = request.profileName,
                proxyUrl = started.proxyUrl,
                stats = withContext(Dispatchers.IO) { runCatching { started.stats() }.getOrNull() },
            )
            isReady = true
        }
    }

    // MARK: the tunnel follows the screen

    /**
     * This window has the screen: make sure the tunnel is its own.
     *
     * Called from the activity's top-resumed callback, so exactly one window
     * holds the tunnel however many are open - full screen or side by side.
     * A window that wants a different profile simply gets it: only one tunnel
     * can be up, but which one is no longer a question worth interrupting
     * somebody for, because whichever window is being looked at is the answer.
     */
    fun acquire(window: String, profileId: String) {
        windows += window

        val decision = presence.took(
            window = window,
            wantedProfileId = profileId,
            runningProfileId = lastRequest?.profileId,
            isReady = tunnel?.isRunning == true && _state.value is SessionState.Ready,
            suspended = suspended,
        )
        if (decision == TunnelPresence.Acquisition.KEEP) {
            return
        }
        startForegroundWith(buildNotification())
        val request = requestFor(profileId) ?: return
        // The clock is the session's, not the tunnel's: a session that has been
        // put away and picked up all afternoon still ends when it said it would.
        suspended = false
        startSession(request, window = window, rebuild = true, keepClock = true)
    }

    /**
     * This window no longer has the screen.
     *
     * The tunnel goes down unless another window took the screen in the same
     * moment, which is what a switch between two windows looks like from here:
     * the new one acquires before - or just after - the old one releases.
     */
    fun release(window: String) {
        presence.gaveUp(window)
    }

    /**
     * Puts the tunnel down when the app goes away, and only then.
     *
     * Moving between two windows starts the incoming screen before it stops the
     * outgoing one, so this never sees the app leave - a switch between windows
     * on the same tunnel costs nothing at all, not even the wait below.
     */
    private fun followTheApp() {
        val app = SandGuardApp.from(this)
        scope.launch {
            app.inFront.collect { inFront ->
                if (inFront) return@collect
                delay(SUSPEND_GRACE_MILLIS)
                // A screen being recreated - a rotation - destroys the old one
                // before building the new, so the count touches zero while the
                // app is still in front. Ask again rather than believe it.
                if (app.inFront.value) return@collect
                suspendTunnel()
            }
        }
    }

    /**
     * Puts the tunnel down but keeps the session.
     *
     * Everything that costs power while nobody is looking goes with it: the
     * peer's keepalives, the stall watcher's sampling, and the one-second
     * ticker. The notification's countdown is drawn by the system from a
     * deadline, so it stays right without being redrawn - and a single wake at
     * that deadline is what ends the session on time.
     */
    private fun suspendTunnel() {
        if (suspended || tunnel == null) return
        val running = _state.value
        if (running !is SessionState.Ready && running !is SessionState.Handshaking) return
        suspended = true
        isReady = false
        logf("session: nothing on screen, tunnel down (%s)", profileName)
        sessionJob?.cancel()
        stallWatcher?.cancel()
        tunnel?.stop()
        tunnel = null
        _state.value = SessionState.Suspended(profileName)
    }

    /**
     * Rebuilds the tunnel without leaving the page.
     *
     * A tunnel whose peer has stopped answering cannot be fixed by reloading -
     * the reload has nowhere to go. Restarting it re-runs the handshake from a
     * fresh socket, which is what actually recovers the session.
     */
    fun reconnect() {
        val request = lastRequest ?: return
        logf("session: reconnecting %s", request.profileName)
        // A reconnect restarts the clock: carrying over three remaining seconds
        // would hand back a session that dies before the page finishes loading.
        startSession(request, rebuild = true)
    }

    fun stopSession(reason: FinishReason, window: String? = null) {
        if (window != null) {
            windows -= window
            // Somebody else is still reading through this tunnel.
            if (windows.isNotEmpty() && reason == FinishReason.USER) {
                logf("session: window closed, %d still open", windows.size)
                return
            }
        }
        windows.clear()
        isReady = false
        presence.cleared()
        suspended = false
        activeProfile = null
        posted = null
        logf("session: stopping (%s)", reason.name.lowercase())
        sessionJob?.cancel()
        closeTunnel()
        _state.value = SessionState.Finished(reason)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Fetches the tunnel's exit address, on demand rather than on every session. */
    suspend fun probeExitAddress(): String? {
        val running = tunnel ?: return null
        val address = withContext(Dispatchers.IO) {
            runCatching { running.probe(EXIT_PROBE_URL, SessionRules.PROBE_TIMEOUT_MILLIS) }.getOrNull()
        }
        val ready = _state.value as? SessionState.Ready ?: return address
        _state.value = ready.copy(
            exitAddress = address,
            stats = withContext(Dispatchers.IO) { runCatching { running.stats() }.getOrNull() },
        )
        return address
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiping the session away must take the tunnel with it.
        logf("session: task removed")
        stopSession(FinishReason.USER)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        logf("session: service destroyed")
        isReady = false
        activeProfile = null
        closeTunnel()
        scope.cancel()
        super.onDestroy()
    }

    /**
     * Watches for a tunnel that sends and never receives.
     *
     * The timer's own ticker only runs when there is a countdown, and this has
     * to work in a session with no timer at all - which is exactly the session
     * someone runs while working through a login.
     */
    private fun watchForStall(tunnel: NativeTunnel) {
        stallWatcher?.cancel()
        stallWatcher = scope.launch {
            var lastRx = 0L
            var lastTx = 0L
            var stalledSeconds = 0
            while (isActive && tunnel.isRunning) {
                delay(SessionRules.STALL_SAMPLE_SECONDS * 1000L)
                val rx = withContext(Dispatchers.IO) { tunnel.rxBytes }
                val tx = withContext(Dispatchers.IO) { tunnel.txBytes }
                if (rx == lastRx && tx > lastTx) {
                    stalledSeconds += SessionRules.STALL_SAMPLE_SECONDS
                } else {
                    if (stalledSeconds >= SessionRules.STALL_SECONDS) logf("session: receiving again")
                    stalledSeconds = 0
                }
                lastRx = rx
                lastTx = tx

                val stalled = stalledSeconds >= SessionRules.STALL_SECONDS
                val ready = _state.value as? SessionState.Ready ?: continue
                if (ready.stalled != stalled) {
                    if (stalled) logf("session: nothing received for %ds while sending", stalledSeconds)
                    _state.value = ready.copy(stalled = stalled)
                }
            }
        }
    }

    /**
     * Picks an MTU that fits the path the tunnel's own packets travel over.
     *
     * When another VPN owns the default route - Cloudflare WARP, a corporate
     * client - that path is *inside* its tunnel, and the active network reports
     * that tunnel's MTU. Packets too large for it are dropped in silence: the
     * handshake still completes, and then no page ever loads. Returning 0 leaves
     * the choice to the profile.
     */
    /**
     * Says what the network can carry, without acting on it.
     *
     * A link that claims 1500 does not prove the path carries 1500, and a VPN
     * that owns the route reports its own smaller MTU here - so this is worth
     * knowing when a page loads and then stalls. The profile still decides.
     */
    private fun adviseOnMtu(chosen: Int) {
        val suggested = mtuForActiveNetwork()
        when {
            chosen > 0 -> logf("mtu: using %d from settings", chosen)
            suggested > 0 -> logf("mtu: profile decides; this network suggests at most %d", suggested)
        }
    }

    private fun mtuForActiveNetwork(): Int {
        val connectivity = getSystemService(ConnectivityManager::class.java) ?: return 0
        val network = connectivity.activeNetwork ?: return 0
        val linkMtu = connectivity.getLinkProperties(network)?.mtu ?: 0
        val throughVpn = connectivity.getNetworkCapabilities(network)
            ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true

        val outerMtu = when {
            linkMtu > 0 -> linkMtu
            // A VPN that reports nothing is assumed to offer the common 1280.
            throughVpn -> 1280
            else -> return 0
        }
        if (throughVpn) logf("mtu: another VPN owns the route, link mtu %d", outerMtu)
        return NativeTunnelBridge.mtuForOuterPath(outerMtu)
    }

    private fun logf(format: String, vararg args: Any?) {
        SandGuardApp.from(this).log.add(String.format(format, *args))
    }

    private fun fail(failure: Throwable) {
        isReady = false
        logf("session: failed (%s)", failure.message ?: failure::class.java.simpleName)
        closeTunnel()
        _state.value = SessionState.Failed(
            when (failure) {
                is NativeTunnelMissingException -> getString(R.string.error_native_missing)
                else -> getString(R.string.error_tunnel, failure.message ?: failure::class.java.simpleName)
            },
        )
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    private fun closeTunnel() {
        stallWatcher?.cancel()
        tunnel?.stop()
        tunnel = null
    }

    // The constant is inlined; ServiceCompat ignores the type below API 29.
    @SuppressLint("InlinedApi")
    private fun startForegroundWith(notification: Notification) {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
    }

    /** What the notification last said, so an unchanged one is not posted again. */
    private var posted: String? = null

    private fun refreshNotification() {
        val showing = _state.value
        if (showing !is SessionState.Ready &&
            showing !is SessionState.Handshaking &&
            showing !is SessionState.Suspended
        ) {
            return
        }
        val windows = OpenWindows.on(lastRequest?.profileId)
        val front = windows.firstOrNull()
        val signature = listOf(profileName, front?.title, front?.url, windows.size).joinToString("\u0000")
        if (signature == posted) return
        posted = signature
        startForegroundWith(buildNotification(windows, front))
    }

    /**
     * The one place a session is visible while the user is in another app.
     *
     * A window is a task of its own and recents buries it after a few app
     * switches, so this is often the only way back. It therefore has to say
     * *which* session it is - the profile and the page, not just that something
     * is connected - and tapping it has to land on the window using it.
     */
    private fun buildNotification(
        windows: List<OpenWindow> = OpenWindows.on(lastRequest?.profileId),
        front: OpenWindow? = windows.firstOrNull(),
    ): Notification {
        val notice = SessionNotice.of(
            pageTitle = front?.title,
            host = front?.url?.let(CredentialMatcher::hostOf),
            savedName = front?.url?.let { SandGuardApp.from(this).bookmarks.forUrl(it) }?.title,
            profileName = profileName,
            windows = windows.size,
            appName = getString(R.string.app_name),
            windowsFormat = { name, count ->
                getString(R.string.notification_tunnel_windows, name, count)
            },
        )

        return NotificationCompat.Builder(this, SandGuardApp.TUNNEL_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle(notice.title)
            .apply {
                setContentText(notice.subtitle)
                setSubText(notice.body)
                setShowWhen(false)
            }
            .setContentIntent(windowPendingIntent(front?.id))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(0, getString(R.string.notification_stop), servicePendingIntent(ACTION_STOP))
            .build()
    }

    private fun servicePendingIntent(action: String): PendingIntent =
        PendingIntent.getService(
            this,
            action.hashCode(),
            Intent(this, TunnelService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /** FLAG_UPDATE_CURRENT: which window is in front changes under the tap. */
    private fun windowPendingIntent(window: String?): PendingIntent =
        PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            WindowSwitchActivity.intent(this, window),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    companion object {
        const val ACTION_START = "com.genivibe.apps.sandguard.START"
        const val ACTION_STOP = "com.genivibe.apps.sandguard.STOP"


        private const val EXTRA_PROFILE_ID = "profile_id"
        private const val EXTRA_WINDOW = "window"

        /**
         * The profile the tunnel is on, if any - id to display name.
         *
         * Readable without binding, because a window has to know *before* it
         * starts whether opening would take the tunnel away from another
         * window: only one tunnel can be up, and the WebView proxy override is
         * process-wide, so two profiles cannot both be served at once.
         */
        @Volatile
        var activeProfile: Pair<String, String>? = null
            private set

        /**
         * Whether the tunnel is actually carrying traffic right now.
         *
         * Read from the WebView's own worker threads, which is why it is a
         * volatile field rather than a look at the state flow: a request that
         * arrives while the tunnel is being rebuilt has to wait for this to
         * turn true, not merely for the profile to match.
         */
        @Volatile
        var isReady: Boolean = false
            private set

        private const val NOTIFICATION_ID = 0x7B6


        /** The coarseness the notification's readable line is written at. */

        /** How often the receive counter is sampled, and how long a flat one is tolerated. */
        /**
         * How long the app has to come back before the tunnel goes down.
         *
         * Only for the case counting screens cannot see through: a screen being
         * recreated - a rotation, a theme change - destroys the old one before
         * building the new, so the count touches zero while the app is still in
         * front. Switching between windows does not need it.
         */
        private const val SUSPEND_GRACE_MILLIS = 700L


        /** Only contacted when the user asks to see the exit address. */
        private const val EXIT_PROBE_URL = "https://api.ipify.org"

        fun startIntent(
            context: Context,
            profileId: String,
            window: String? = null,
        ): Intent =
            Intent(context, TunnelService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_PROFILE_ID, profileId)
                .putExtra(EXTRA_WINDOW, window)

        fun bindIntent(context: Context): Intent = Intent(context, TunnelService::class.java)
    }
}
