package com.genivibe.apps.sandguard

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import com.genivibe.apps.sandguard.data.BookmarkStore
import com.genivibe.apps.sandguard.data.CrashReports
import com.genivibe.apps.sandguard.data.Crashes
import com.genivibe.apps.sandguard.data.CredentialStore
import com.genivibe.apps.sandguard.data.ProfileRepository
import com.genivibe.apps.sandguard.data.SessionLog
import com.genivibe.apps.sandguard.data.SettingsRepository
import com.genivibe.apps.sandguard.security.BiometricGate
import com.genivibe.apps.sandguard.tunnel.NativeTunnelBridge
import com.genivibe.apps.sandguard.tunnel.ScreenCount
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class SandGuardApp : Application() {

    lateinit var profiles: ProfileRepository
        private set
    lateinit var settings: SettingsRepository
        private set
    lateinit var credentials: CredentialStore
        private set
    lateinit var bookmarks: BookmarkStore
        private set

    /** Readable in the app: Settings has a button for it. */
    val log = SessionLog()

    private val screens = ScreenCount()
    private val _inFront = MutableStateFlow(false)

    /**
     * Whether any of the app's screens is on screen.
     *
     * The tunnel follows this rather than any one window, so moving between two
     * windows on the same tunnel does not put it down and build it again.
     */
    val inFront: StateFlow<Boolean> = _inFront.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        profiles = ProfileRepository(this)
        settings = SettingsRepository(this)
        credentials = CredentialStore(this)
        bookmarks = BookmarkStore(this)

        NativeTunnelBridge.installLogger(log::add)

        // Whether the last run ended on purpose, before anything can overwrite
        // the note. Written locally regardless; sent on only if a DSN is set.
        CrashReports.start(this, settings.current.crashReportDsn)
        CrashReports.reportLastDeath(this, log)
        // A DSN typed into Settings takes effect without a restart.
        kotlinx.coroutines.MainScope().launch {
            settings.defaults.collect { CrashReports.start(this@SandGuardApp, it.crashReportDsn) }
        }

        registerActivityLifecycleCallbacks(
            object : ActivityLifecycleCallbacks {
                override fun onActivityStarted(activity: Activity) {
                    screens.started()
                    _inFront.value = screens.inFront
                    Crashes.mark(activity, "a screen was open", OpenWindows.windows.value.size)
                }

                override fun onActivityStopped(activity: Activity) {
                    screens.stopped()
                    _inFront.value = screens.inFront
                    // Off screen and still alive: if the next thing that
                    // happens is nothing, that is the death worth explaining.
                    if (!screens.inFront) {
                        Crashes.mark(activity, "the app was in the background", OpenWindows.windows.value.size)
                    }
                }

                override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
                override fun onActivityResumed(activity: Activity) = Unit
                override fun onActivityPaused(activity: Activity) = Unit
                override fun onActivitySaveInstanceState(activity: Activity, out: Bundle) = Unit
                override fun onActivityDestroyed(activity: Activity) = Unit
            },
        )

        // Saved logins stay unlocked while the screen is on, and only that long.
        registerReceiver(
            object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) = BiometricGate.lock()
            },
            IntentFilter(Intent.ACTION_SCREEN_OFF),
        )

        val channel = NotificationChannel(
            TUNNEL_CHANNEL_ID,
            getString(R.string.notification_channel),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        const val TAG = "sandguard"
        const val TUNNEL_CHANNEL_ID = "tunnel-sessions"

        fun from(context: Context): SandGuardApp = context.applicationContext as SandGuardApp
    }
}
