package com.genivibe.apps.sandguard.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.ServiceConnection
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import android.widget.Toast
import androidx.compose.material3.Scaffold
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.genivibe.apps.sandguard.R
import com.genivibe.apps.sandguard.OpenWindows
import com.genivibe.apps.sandguard.SandGuardApp
import com.genivibe.apps.sandguard.core.Bookmark
import com.genivibe.apps.sandguard.core.Bookmarks
import com.genivibe.apps.sandguard.core.SandGuardLink
import com.genivibe.apps.sandguard.data.Crashes
import com.genivibe.apps.sandguard.core.SandGuardLinkParser
import com.genivibe.apps.sandguard.core.SessionRules
import com.genivibe.apps.sandguard.core.SiteCredential
import com.genivibe.apps.sandguard.core.Totp
import com.genivibe.apps.sandguard.security.BiometricGate
import com.genivibe.apps.sandguard.tunnel.FinishReason
import com.genivibe.apps.sandguard.tunnel.SessionState
import com.genivibe.apps.sandguard.tunnel.TunnelService
import com.genivibe.apps.sandguard.webview.PageAutofill
import com.genivibe.apps.sandguard.webview.PageReport
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * The whole point of the app: a `sandguard://open` link brings the tunnel up,
 * shows the page through it, and closes both when the timer runs out.
 */
class SessionActivity : FragmentActivity() {

    /**
     * This window's name, for the service's benefit.
     *
     * A link that arrives while someone is browsing opens its own window, so the
     * service has to tell them apart: closing one must not take the tunnel from
     * the others. It survives rotation through the saved state - a new name on
     * every recreation would leak windows that no longer exist.
     */
    private lateinit var window: String

    private var service by mutableStateOf<TunnelService?>(null)
    private var plan by mutableStateOf<SessionPlan?>(null)
    private var planError by mutableStateOf<String?>(null)

    /**
     * The profile a session is already running on, when this window wants a
     * different one - the name to put in front of the user before anything is
     * taken away from the window that is using it.
     */

    /**
     * Every address this window has been to.
     *
     * Clearing on exit used to wipe the whole engine, which was fine while the
     * choice was one switch for the whole app. It is not fine now that a saved
     * page can ask to be cleared while another asks to be kept: closing the
     * first would sign you out of the second. So what gets wiped is what this
     * window actually visited.
     */
    private val visited = linkedSetOf<String>()

    /** The page this window is showing, while it is showing one. */
    private var page: WebView? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = (binder as? TunnelService.LocalBinder)?.service
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
        }
    }

    /** The chosen language has to be in place before any resource is read. */
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLocale.wrap(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window = savedInstanceState?.getString(STATE_WINDOW) ?: UUID.randomUUID().toString()
        reportWebViewVersion()
        acceptIntent(intent)
        bindService(TunnelService.bindIntent(this), connection, Context.BIND_AUTO_CREATE)

        setContent {
            SandGuardTheme {
                SessionScreen(
                    activity = this,
                    plan = plan,
                    planError = planError,
                    service = service,
                    onClose = { finishSession(FinishReason.USER) },
                    onRetry = { plan?.let(::launchSession) },
                    onWebView = { page = it },
                    onPageChanged = { title, url ->
                        OpenWindows.describing(window, title, url)
                        visited += url
                    },
                    onOpenApp = {
                        startActivity(Intent(this, MainActivity::class.java))
                        finishSession(FinishReason.USER)
                    },
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_WINDOW, window)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // acceptIntent starts the session itself; starting it again here raced
        // two tunnels against each other and tore the session straight back down.
        acceptIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // Newest-looked-at first: the window the notification hands back, and
        // the one the app offers at the top of its list.
        OpenWindows.focused(window)
        // Below API 29 there is no top-resumed callback, and in split screen two
        // windows can both be resumed. Most-recently-resumed is the best answer
        // available there, and it is the right one whenever only one is.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) takeTunnel()
    }

    override fun onPause() {
        super.onPause()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) service?.release(window)
    }

    /**
     * Exactly one activity in the system is top-resumed, which is the question
     * the tunnel actually asks: whose page is being looked at?
     *
     * onResume cannot answer it. In split screen two windows are resumed at
     * once, and one of them is not the one being used.
     */
    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        if (isTopResumedActivity) takeTunnel() else service?.release(window)
    }

    /**
     * Puts this window's own tunnel up when it is looked at.
     *
     * Only one tunnel can be up, so a window that was not the last one on
     * screen has to bring its profile back. The page stays where it is: the
     * proxy override is a route, and nothing the page holds - cookies, storage,
     * history, a half-filled form - travels with it. So the window reconnects
     * quietly and the page's next request goes out the way it always did.
     *
     * A session that simply *ended* is left ended. The timer running out is a
     * decision, not an accident, and re-opening a page because someone came
     * back to the window would undo it.
     */
    private fun takeTunnel() {
        val plan = plan ?: return
        val running = service ?: return
        if (running.state.value is SessionState.Finished) return
        running.acquire(window, plan.profileId)
    }

    override fun onDestroy() {
        SandGuardApp.from(this).log.add("screen: destroyed (finishing=$isFinishing)")
        clearProxyOverride()
        if (isFinishing) {
            OpenWindows.closed(window)
            service?.stopSession(FinishReason.USER, window)
            if (plan?.clearBrowsingDataOnExit == true) {
                clearBrowsingData()
            } else {
                // Kept means kept across the app being closed, so what the
                // engine is holding in memory has to reach the disk. Cookies
                // the site gave no expiry to are not written by design - they
                // end with the app, the same as in Chrome.
                CookieManager.getInstance().flush()
            }
        }
        runCatching { unbindService(connection) }
        super.onDestroy()
    }

    /**
     * Records which Chromium is about to render the page.
     *
     * WebView is Chromium, but it is updated separately from the Chrome app, so
     * a site that works in Chrome can break here purely because this engine is
     * older. Modern CSS is the usual casualty: `:has()` needs 105, dynamic
     * viewport units need 108, and a rule an engine cannot parse is dropped
     * entirely - which collapses layouts and hides dialogs.
     */
    private fun reportWebViewVersion() {
        val log = SandGuardApp.from(this).log
        val webView = WebViewCompat.getCurrentWebViewPackage(this)
        if (webView == null) {
            log.add("webview: version unknown")
            return
        }
        val major = webView.versionName.orEmpty().substringBefore('.').toIntOrNull() ?: 0
        log.add(
            "webview: ${webView.packageName} ${webView.versionName}" +
                if (major in 1 until MINIMUM_WEBVIEW_MAJOR) {
                    " — older than $MINIMUM_WEBVIEW_MAJOR; recent CSS will not render (update Android System WebView)"
                } else {
                    ""
                },
        )
    }

    /** Turns the incoming link (or MainActivity's extras) into a runnable plan. */
    private fun acceptIntent(intent: Intent) {
        val app = SandGuardApp.from(this)
        val defaults = app.settings.current

        val request = runCatching {
            val link = intent.dataString
            if (link != null) {
                SandGuardLinkParser.parse(link) as? SandGuardLink.OpenSession
                    ?: throw IllegalArgumentException(getString(R.string.error_link_unknown_action))
            } else {
                SandGuardLink.OpenSession(
                    url = intent.getStringExtra(EXTRA_URL).orEmpty(),
                    profileRef = intent.getStringExtra(EXTRA_PROFILE),
                )
            }
        }.getOrElse { failure ->
            planError = messageFor(failure)
            plan = null
            return
        }

        if (!request.url.startsWith("http://") && !request.url.startsWith("https://")) {
            planError = getString(R.string.error_link_unsupported_url)
            plan = null
            return
        }

        // Which tunnel this page is opened through, in order of how deliberate
        // the choice is:
        //   1. what the link asked for - someone wrote it down, so honour it
        //   2. the profile pinned to a saved page with this address - the point
        //      of pinning one is that the page is reached that way *however* it
        //      is opened, a link from another app included
        //   3. the default
        val saved = app.bookmarks.forUrl(request.url)
        val pinned = saved?.profileId
        val fallback = Bookmarks.fallbackProfileId(
            pinned = pinned,
            defaultId = defaults.defaultProfileId,
            known = app.profiles.list().mapTo(mutableSetOf()) { it.id },
        )
        val profile = app.profiles.resolve(request.profileRef, fallback)
        if (profile == null) {
            planError = if (request.profileRef != null) {
                getString(R.string.error_unknown_profile, request.profileRef)
            } else {
                getString(R.string.error_no_profile)
            }
            plan = null
            return
        }
        if (request.profileRef == null && pinned != null && profile.id == pinned) {
            app.log.add("profile: ${profile.name} (pinned to this bookmark)")
        }


        planError = null
        plan = SessionPlan(
            url = request.url,
            profileId = profile.id,
            profileName = profile.name,
            desktopUserAgent = request.desktopUserAgent,
            clearBrowsingDataOnExit = Bookmarks.clearOnExit(
                asked = request.clearBrowsingDataOnExit,
                saved = saved?.clearOnExit,
                default = defaults.clearBrowsingDataOnExit,
            ),
        )

        // Only one tunnel can be up, and the window being looked at is the one
        // that gets it. This used to stop and ask, because taking the tunnel
        // meant the other window's page broke; now that page waits for its own
        // tunnel instead, so there is nothing to ask about.
        plan?.let(::launchSession)
    }

    private fun launchSession(plan: SessionPlan) {
        // A window is its own task, so nothing else can see it: put it on the
        // shared list, which is what the notification and the app's own list of
        // open windows are built from.
        OpenWindows.opened(window, taskId, plan.profileId, plan.profileName, plan.url)
        ContextCompat.startForegroundService(
            this,
            TunnelService.startIntent(this, plan.profileId, window),
        )
    }

    private fun finishSession(reason: FinishReason) {
        clearPageStorage()
        service?.stopSession(reason, window)
        finish()
    }

    /**
     * Clears the open page's own storage, from inside the page.
     *
     * WebStorage deletes everything or nothing: its per-origin delete only
     * reaches the storage kinds the quota manager tracks, and local storage is
     * not one of them - measured, with a page that writes both a cookie and a
     * localStorage key. What *can* clear one origin's local storage is that
     * origin, so it is asked to while it is still loaded.
     */
    private fun clearPageStorage() {
        if (plan?.clearBrowsingDataOnExit != true) return
        page?.evaluateJavascript("try{localStorage.clear();sessionStorage.clear()}catch(e){}", null)
    }

    private fun clearProxyOverride() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return
        runCatching {
            ProxyController.getInstance().clearProxyOverride(ContextCompat.getMainExecutor(this)) {}
        }
    }

    /**
     * Wipes what the sites this window visited left behind - and only those.
     *
     * Cookies have no per-site delete in the WebView API, so each one this
     * window can still see is handed back with an expiry in the past, which is
     * how a site would delete its own. That reaches what the pages we were on
     * could read; a cookie scoped to a path this window never went to is not
     * visible from here and survives.
     */
    private fun clearBrowsingData() {
        // Nothing in the app is asking to be kept, so nothing can be harmed by
        // the complete answer - and complete is worth having: the careful one
        // below can only reach what this window could see.
        val app = SandGuardApp.from(this)
        val keeping = !app.settings.current.clearBrowsingDataOnExit ||
            app.bookmarks.all().any { it.clearOnExit == false }
        if (!keeping) {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
            return
        }

        val cookies = CookieManager.getInstance()
        for (url in visited) {
            val existing = cookies.getCookie(url) ?: continue
            for (pair in existing.split(';')) {
                val name = pair.substringBefore('=').trim()
                if (name.isEmpty()) continue
                cookies.setCookie(url, "$name=; Max-Age=0; Path=/")
                cookies.setCookie(url, "$name=; Max-Age=0; Path=${Uri.parse(url).path.orEmpty()}")
            }
        }
        cookies.flush()

        // The page's own local storage is cleared by the page, in
        // clearPageStorage. This reaches the older kinds the quota manager does
        // track, which it names in its own spelling - so ask it for the names.
        val hosts = visited.mapNotNullTo(mutableSetOf()) { Uri.parse(it).host }
        val storage = WebStorage.getInstance()
        storage.getOrigins { origins ->
            for (key in origins.keys) {
                val origin = key?.toString() ?: continue
                if (Uri.parse(origin).host in hosts) storage.deleteOrigin(origin)
            }
        }
    }

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_PROFILE = "profile"

        fun intent(context: Context, url: String, profileId: String?): Intent =
            Intent(context, SessionActivity::class.java)
                .putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_PROFILE, profileId)
    }
}

/** A resolved session: which page, through which profile. */
data class SessionPlan(
    val url: String,
    val profileId: String,
    val profileName: String,
    val desktopUserAgent: Boolean,
    val clearBrowsingDataOnExit: Boolean,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionScreen(
    activity: FragmentActivity,
    plan: SessionPlan?,
    planError: String?,
    service: TunnelService?,
    onClose: () -> Unit,
    onRetry: () -> Unit,
    onWebView: (WebView) -> Unit,
    onPageChanged: (String, String) -> Unit,
    onOpenApp: () -> Unit,
) {
    val context = LocalContext.current
    val app = remember(context) { SandGuardApp.from(context) }
    val scope = rememberCoroutineScope()

    var webView by remember { mutableStateOf<WebView?>(null) }
    var pageUrl by remember { mutableStateOf(plan?.url.orEmpty()) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var watchingOtpFor by remember { mutableStateOf<SiteCredential?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var bookmarksOpen by remember { mutableStateOf(false) }
    var desktop by remember { mutableStateOf(plan?.desktopUserAgent == true) }
    // A note over the page, cleared on a timer: the exit address, mostly.
    var note by remember { mutableStateOf<String?>(null) }
    // Bumped when a page finishes loading, to look for a login form once.
    var probeForLogin by remember { mutableIntStateOf(0) }
    var fillCandidates by remember { mutableStateOf<List<SiteCredential>>(emptyList()) }
    val savedBookmarks by app.bookmarks.bookmarks.collectAsStateWithLifecycle()
    val bookmarked = remember(savedBookmarks, pageUrl) {
        savedBookmarks.firstOrNull { it.url == Bookmarks.normaliseUrl(pageUrl) }
    }

    // A Toast, not a Snackbar: a Snackbar covers the bottom of the page and
    // takes the taps meant for it, and Compose's cannot be swiped away.
    fun say(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    fun fill(credential: SiteCredential) {
        val view = webView ?: return
        val submit = app.settings.current.autoSubmitAfterPick
        val code = credential.totpSecret
            .takeIf { it.isNotBlank() }
            ?.let { runCatching { Totp.code(it, System.currentTimeMillis()) }.getOrNull() }

        view.evaluateJavascript(
            PageAutofill.script(
                username = credential.username.ifBlank { null },
                password = credential.password.ifBlank { null },
                otp = code,
                submit = submit,
            ),
        ) { json ->
            val result = PageAutofill.parse(json)
            app.credentials.markUsed(credential.id)

            val filled = buildList {
                if (result.username) add(context.getString(R.string.session_field_id))
                if (result.password) add(context.getString(R.string.session_field_password))
                if (result.otp) add(context.getString(R.string.session_field_otp))
            }
            when {
                filled.isEmpty() -> say(context.getString(R.string.session_filled_nothing))
                result.submitted -> say(context.getString(R.string.session_signing_in))
                else -> say(context.getString(R.string.session_filled, filled.joinToString(", ")))
            }
            // A two-step login shows the code field only after the password is
            // accepted, so keep an eye out for it instead of giving up here.
            if (credential.hasTotp && !result.otp) {
                watchingOtpFor = credential
            }
        }
    }

    /**
     * The one place a login is asked for.
     *
     * With auto sign-in on and exactly one login for the page there is nothing
     * to choose, so the sheet would only be asking the user to confirm what
     * they already configured: the fingerprint is still taken if this
     * screen-on period has not had one, and the form goes in either way.
     */
    fun offer(candidates: List<SiteCredential>) {
        val straightThrough = app.settings.current.autoSubmitAfterPick && candidates.size == 1
        if (!straightThrough) {
            fillCandidates = candidates
            return
        }
        val only = candidates.first()
        if (BiometricGate.isUnlocked()) {
            fill(only)
            return
        }
        BiometricGate.require(
            activity = activity,
            reason = context.getString(R.string.unlock_reason_fill),
            onUnlocked = { fill(only) },
            onDenied = { say(context.getString(R.string.unlock_denied, it)) },
        )
    }

    fun startFill() {
        val candidates = app.credentials.candidatesFor(pageUrl)
        if (candidates.isEmpty()) {
            say(context.getString(R.string.session_fill_none))
            return
        }
        offer(candidates)
    }

    if (service == null) {
        planError?.let { MessageScreen(it, onOpenApp, onRetry) } ?: LoadingScreen(stringOf(R.string.session_starting))
        return
    }

    val state by service.state.collectAsStateWithLifecycle()

    /**
     * What both refresh gestures do.
     *
     * Reloading a page whose tunnel has gone is pointless - the request has
     * nowhere to travel - so a refresh with no tunnel rebuilds the tunnel
     * instead. That is why the toolbar's reconnect button worked when the
     * address bar's reload did not.
     */
    fun refresh() {
        val ready = state as? SessionState.Ready
        // "Ready" is not the same as "working": a tunnel that sends and never
        // receives reloads into the same silence, so rebuild it instead.
        if (ready != null && !ready.stalled) {
            webView?.reload()
        } else {
            say(context.getString(R.string.session_reconnecting))
            service.reconnect()
        }
    }


    // A session that has not started yet must not be closed by the Finished
    // state left behind by the previous one.
    var sessionStarted by remember { mutableStateOf(false) }

    /**
     * The port the page is pointed at, kept across the states that are not
     * Ready.
     *
     * A reconnect ends on a different local port and passes through Starting
     * and Handshaking on the way. Reading the port out of the state alone would
     * mean the page only exists while the tunnel does; remembering it lets the
     * page outlive the rebuild and be re-pointed when it is done.
     */
    var lastProxyUrl by remember { mutableStateOf("") }
    LaunchedEffect((state as? SessionState.Ready)?.proxyUrl, plan?.profileId) {
        val ready = state as? SessionState.Ready ?: return@LaunchedEffect
        // Ready belongs to the *service*, and every window sees it - including
        // one whose own tunnel is not up yet, or has just been taken. Pointing
        // this page at that port would send it out by another profile.
        if (service.runningProfileId != plan?.profileId) return@LaunchedEffect
        lastProxyUrl = ready.proxyUrl
    }

    var expiry by remember { mutableStateOf<FinishReason?>(null) }

    // A note is a note, not a banner: it goes on its own.
    LaunchedEffect(note) {
        if (note == null) return@LaunchedEffect
        delay(SessionRules.NOTE_SECONDS * 1000L)
        note = null
    }

    // One look per page load. The sheet is only worth raising for a page this
    // phone actually has a login for, and only while the user has not just
    // dismissed it for that same page.
    var offeredFor by remember { mutableStateOf("") }
    LaunchedEffect(probeForLogin) {
        if (probeForLogin == 0) return@LaunchedEffect
        if (!app.settings.current.autofillSheetOnDetect) return@LaunchedEffect
        // The code step of a sign-in already under way is the watcher's job;
        // offering it again here would fill and submit the same form twice.
        if (watchingOtpFor != null) return@LaunchedEffect
        val view = webView ?: return@LaunchedEffect
        val candidates = app.credentials.candidatesFor(pageUrl)
        if (candidates.isEmpty() || offeredFor == pageUrl) return@LaunchedEffect
        if (!PageAutofill.parseLoginProbe(suspendEvaluate(view, PageAutofill.loginProbeScript()))) {
            return@LaunchedEffect
        }
        offeredFor = pageUrl
        offer(candidates)
    }

    LaunchedEffect((state as? SessionState.Ready)?.stalled) {
        if ((state as? SessionState.Ready)?.stalled == true) {
            say(context.getString(R.string.session_stalled))
        }
    }

    // Only one tunnel can be up. If another window took it for a different
    // profile, this window's page has nowhere to go until the window is looked
    // at again - onResume takes the tunnel back then. Nothing is torn down
    // here: the page is kept so it can carry on where it left off.
    LaunchedEffect(state, plan?.profileId) {
        val ready = state as? SessionState.Ready ?: return@LaunchedEffect
        val mine = plan?.profileId ?: return@LaunchedEffect
        if (service.runningProfileId != mine) {
            app.log.add("session: another window took the tunnel (${ready.profileName})")
            webView?.stopLoading()
        }
    }

    LaunchedEffect(state) {
        if (state is SessionState.Starting || state is SessionState.Handshaking || state is SessionState.Ready) {
            sessionStarted = true
            expiry = null
        }
        val finished = state as? SessionState.Finished ?: return@LaunchedEffect
        if (!sessionStarted) return@LaunchedEffect
        // Closing the screen from under a half-finished login loses the page and
        // reads as a crash; the user decides what happens next.
        if (finished.reason == FinishReason.USER) onClose() else expiry = finished.reason
    }

    // Poll for the code field rather than injecting a listener into the page:
    // nothing the page can call, and it stops on its own.
    LaunchedEffect(watchingOtpFor, pageUrl) {
        val credential = watchingOtpFor ?: return@LaunchedEffect
        val view = webView ?: return@LaunchedEffect
        val deadline = System.currentTimeMillis() + SessionRules.OTP_WATCH_SECONDS * 1000L

        while (System.currentTimeMillis() < deadline) {
            delay(SessionRules.OTP_POLL_MILLIS.toLong())
            // The page may have navigated somewhere this login does not cover.
            if (!com.genivibe.apps.sandguard.core.CredentialMatcher.matches(credential.host, pageUrl)) {
                watchingOtpFor = null
                return@LaunchedEffect
            }
            val waiting = suspendEvaluate(view, PageAutofill.otpProbeScript())
            if (!PageAutofill.parseOtpProbe(waiting)) continue

            val code = runCatching { Totp.code(credential.totpSecret, System.currentTimeMillis()) }
                .getOrNull() ?: break
            // The second step of a login the user already authorised: the
            // fingerprint covered the whole sign-in, so the code goes in and
            // the button is pressed without asking again.
            val submit = app.settings.current.autoSubmitAfterPick
            val filled = PageAutofill.parse(
                suspendEvaluate(view, PageAutofill.script(null, null, code, submit)),
            )
            if (filled.otp) {
                say(
                    if (filled.submitted) {
                        context.getString(R.string.session_signing_in)
                    } else {
                        context.getString(R.string.session_filled, context.getString(R.string.session_field_otp))
                    },
                )
                watchingOtpFor = null
                return@LaunchedEffect
            }
        }
        watchingOtpFor = null
    }

    val ready = state as? SessionState.Ready
    val stalled = ready?.stalled == true

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        SessionBar(
            url = pageUrl,
            enabled = ready != null,
            onNavigate = { typed ->
                val target = Bookmarks.normaliseUrl(typed)
                if (Bookmarks.isUsable(target)) webView?.loadUrl(target) else say(context.getString(R.string.url_invalid))
            },
            onFill = ::startFill,
            onMenu = { menuOpen = true },
            onClose = onClose,
            menu = {
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    MenuControlRow(
                        canGoBack = canGoBack,
                        canGoForward = canGoForward,
                        onBack = { menuOpen = false; webView?.goBack() },
                        onForward = { menuOpen = false; webView?.goForward() },
                        onReload = { menuOpen = false; refresh() },
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = if (bookmarked != null) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                contentDescription = null,
                                tint = if (bookmarked != null) sandGuardColors.star else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        text = {
                            Text(
                                stringOf(
                                    if (bookmarked != null) R.string.menu_bookmark_remove else R.string.menu_bookmark_this,
                                ),
                            )
                        },
                        onClick = {
                            menuOpen = false
                            val existing = bookmarked
                            if (existing != null) {
                                app.bookmarks.delete(existing.id)
                                say(context.getString(R.string.bookmark_removed))
                            } else {
                                app.bookmarks.upsert(
                                    Bookmark(
                                        id = "",
                                        title = Bookmarks.titleFor(webView?.title, pageUrl),
                                        url = pageUrl,
                                        lastUsedAt = System.currentTimeMillis(),
                                        // Saved from inside a session on a profile that is not
                                        // the default: the page was reached through that tunnel,
                                        // so pin it. Saving from the default profile pins
                                        // nothing - the page just follows the default.
                                        profileId = plan?.profileId
                                            ?.takeIf { it != app.settings.current.defaultProfileId },
                                    ),
                                )
                                say(context.getString(R.string.bookmark_saved))
                            }
                        },
                    )
                    DropdownMenuItem(
                        leadingIcon = { MenuGlyph(Icons.Filled.Star) },
                        text = { Text(stringOf(R.string.menu_bookmarks)) },
                        onClick = { menuOpen = false; bookmarksOpen = true },
                    )
                    DropdownMenuItem(
                        leadingIcon = { MenuGlyph(Icons.Filled.Public) },
                        text = { Text(stringOf(R.string.session_exit_check)) },
                        enabled = ready != null,
                        onClick = {
                            menuOpen = false
                            note = context.getString(R.string.session_exit_checking)
                            scope.launch {
                                val address = service.probeExitAddress()
                                note = if (address.isNullOrBlank()) {
                                    context.getString(R.string.session_exit_failed)
                                } else {
                                    context.getString(R.string.session_exit_ip, address)
                                }
                            }
                        },
                    )
                    DropdownMenuItem(
                        leadingIcon = {
                            MenuGlyph(
                                if (desktop) Icons.Filled.PhoneAndroid else Icons.Filled.DesktopWindows,
                            )
                        },
                        text = {
                            Text(stringOf(if (desktop) R.string.session_mobile else R.string.session_desktop))
                        },
                        onClick = {
                            menuOpen = false
                            desktop = !desktop
                            webView?.let { view ->
                                applyDesktopMode(view, desktop)
                                view.reload()
                            }
                        },
                    )
                    DropdownMenuItem(
                        leadingIcon = { MenuGlyph(Icons.Filled.Autorenew) },
                        text = { Text(stringOf(R.string.session_reconnect)) },
                        onClick = {
                            menuOpen = false
                            say(context.getString(R.string.session_reconnecting))
                            service.reconnect()
                        },
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                    DropdownMenuItem(
                        leadingIcon = { MenuGlyph(Icons.Filled.BugReport) },
                        text = { Text(stringOf(R.string.menu_page_report)) },
                        onClick = {
                            menuOpen = false
                            val view = webView
                            if (view == null) {
                                say(context.getString(R.string.session_filled_nothing))
                            } else {
                                view.evaluateJavascript(PageReport.script()) { json ->
                                    app.log.add("page report: ${PageReport.readable(json)}")
                                    say(context.getString(R.string.menu_page_report_done))
                                }
                            }
                        },
                    )
                }
            },
        )

        Box(modifier = Modifier.weight(1f)) {
            // The page outlives the tunnel.
            //
            // A reconnect leaves Ready for a few seconds, and this used to take
            // the WebView down with it: the page was thrown away - where it had
            // navigated to, what was typed into it - and a fresh one loaded the
            // starting address when the tunnel came back. (Worse, the old one
            // was only detached, not destroyed, so it went on running.) But the
            // proxy override is a route, not a session - cookies, storage and
            // history all live in the engine and none of them move with it - so
            // the page can simply stay where it is and leave by the new port.
            if (plan != null && lastProxyUrl.isNotEmpty()) {
                ProxiedWebView(
                    plan = plan,
                    proxyUrl = lastProxyUrl,
                    onWebViewReady = { webView = it; onWebView(it) },
                    onRefresh = ::refresh,
                    onConsole = app.log::add,
                    onHistoryChanged = { back, forward ->
                        canGoBack = back
                        canGoForward = forward
                    },
                    onUrlChanged = { url ->
                        if (url != pageUrl) app.log.add("page: $url")
                        pageUrl = url
                        onPageChanged(Bookmarks.titleFor(webView?.title, url), url)
                    },
                    onPageFinished = {
                        // A page that has just loaded knows nothing of
                        // the mode the session is in.
                        webView?.let { applyDesktopMode(it, desktop) }
                        // Its title arrives with it, and that is what
                        // names this window everywhere else.
                        onPageChanged(Bookmarks.titleFor(webView?.title, pageUrl), pageUrl)
                        probeForLogin = probeForLogin + 1
                    },
                    onProxyUnsupported = {
                        say(context.getString(R.string.error_proxy_unsupported))
                        onClose()
                    },
                    onBlocked = { message ->
                        app.log.add("page blocked or failed: $message")
                        say(message)
                    },
                )
            }

            // Whatever is not a working page is drawn over it, on its own
            // ground so the page does not show through. Once a page is up, a
            // rebuild in progress shows nothing at all: the page stays, and the
            // snackbar says what is happening.
            val cover: (@Composable () -> Unit)? = when (val current = state) {
                is SessionState.Ready ->
                    if (plan == null) {
                        { MessageScreen(stringOf(R.string.error_no_profile), onOpenApp, onRetry) }
                    } else {
                        null
                    }

                is SessionState.Failed -> {
                    { MessageScreen(current.message, onOpenApp, onRetry) }
                }

                is SessionState.Starting, is SessionState.Handshaking ->
                    if (lastProxyUrl.isEmpty()) {
                        { LoadingScreen(stringOf(R.string.session_starting)) }
                    } else {
                        null
                    }

                else ->
                    if (lastProxyUrl.isNotEmpty()) {
                        null
                    } else {
                        planError?.let { message -> { MessageScreen(message, onOpenApp, onRetry) } }
                            ?: { LoadingScreen(stringOf(R.string.session_starting)) }
                    }
            }
            cover?.let { content ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    content()
                }
            }

            if (stalled) {
                StallBanner(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(14.dp),
                )
            }

            note?.let { text ->
                PageNote(
                    text = text,
                    icon = Icons.Filled.Public,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(14.dp),
                )
            }
        }
    }

    expiry?.let { reason ->
        SessionEndedSheet(
            onClose = onClose,
            onReconnect = {
                expiry = null
                service.reconnect()
            },
        )
    }

    if (bookmarksOpen) {
        val saved by app.bookmarks.bookmarks.collectAsStateWithLifecycle()
        ModalBottomSheet(onDismissRequest = { bookmarksOpen = false }) {
            Text(
                text = stringOf(R.string.menu_bookmarks),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            if (saved.isEmpty()) {
                Text(
                    text = stringOf(R.string.bookmarks_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
            }
            for (bookmark in saved) {
                TextButton(
                    onClick = {
                        bookmarksOpen = false
                        app.bookmarks.markUsed(bookmark.url)
                        webView?.loadUrl(bookmark.url)
                    },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(bookmark.displayName(), style = MaterialTheme.typography.bodyLarge)
                        Text(Bookmarks.shorten(bookmark.url), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }

    if (fillCandidates.isNotEmpty()) {
        AutofillSheet(
            candidates = fillCandidates,
            unlocked = BiometricGate.isUnlocked(),
            onDismiss = { fillCandidates = emptyList() },
            onFill = { candidate ->
                BiometricGate.require(
                    activity = activity,
                    reason = context.getString(R.string.unlock_reason_fill),
                    onUnlocked = { fillCandidates = emptyList(); fill(candidate) },
                    onDenied = { say(context.getString(R.string.unlock_denied, it)) },
                )
            },
        )
    }
}

/**
 * Desktop mode, meaning what a browser means by it.
 *
 * A desktop user agent alone changes nothing on a site that is responsive: it
 * still declares width=device-width and still lays out for a phone. So the
 * page's own viewport tag is overridden to a desktop width, and the WebView is
 * told to zoom out to fit - which is what makes the page go small. Switching
 * back puts the page's own tag back, so a site that had opinions about its
 * viewport keeps them.
 */
private fun applyDesktopMode(view: WebView, desktop: Boolean) {
    view.settings.userAgentString = if (desktop) DESKTOP_USER_AGENT else null
    view.settings.useWideViewPort = true
    view.settings.loadWithOverviewMode = true
    // Overview mode picks the zoom when a page loads, and by the time the tag
    // below is rewritten that decision has been made - so the page would lay
    // out wide and stay at 100%, showing its top left corner. Setting the scale
    // that fits the desktop width on this screen is what makes it look zoomed
    // out rather than cropped.
    view.setInitialScale(if (desktop) fitScaleFor(view) else 0)
    view.evaluateJavascript(
        """
        (function (desktop) {
          var meta = document.querySelector('meta[name=viewport]');
          if (!meta) {
            if (!desktop) return;
            meta = document.createElement('meta');
            meta.setAttribute('name', 'viewport');
            (document.head || document.documentElement).appendChild(meta);
          }
          if (desktop) {
            if (meta.getAttribute('data-sandguard-viewport') === null) {
              meta.setAttribute('data-sandguard-viewport', meta.getAttribute('content') || '');
            }
            meta.setAttribute('content', 'width=$DESKTOP_WIDTH');
          } else {
            var original = meta.getAttribute('data-sandguard-viewport');
            if (original === null) return;
            meta.setAttribute('content', original);
            meta.removeAttribute('data-sandguard-viewport');
          }
        })($desktop);
        """.trimIndent(),
        null,
    )
}

@Composable
private fun LoadingScreen(message: String) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
        Text(text = message, modifier = Modifier.padding(top = 16.dp))
    }
}

@Composable
private fun MessageScreen(message: String, onOpenApp: () -> Unit, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = message, style = MaterialTheme.typography.bodyLarge)
        Row(modifier = Modifier.padding(top = 24.dp)) {
            TextButton(onClick = onRetry) { Text(stringOf(R.string.session_retry)) }
            Button(onClick = onOpenApp, modifier = Modifier.padding(start = 12.dp)) {
                Text(stringOf(R.string.session_open_app))
            }
        }
    }
}

/**
 * A WebView pinned to the tunnel's loopback proxy.
 *
 * If the proxy override cannot be applied the page is never loaded: a page that
 * silently fell back to the system network would defeat the whole point.
 */
@Composable
private fun ProxiedWebView(
    plan: SessionPlan,
    proxyUrl: String,
    onWebViewReady: (WebView) -> Unit,
    onRefresh: () -> Unit,
    onPageFinished: () -> Unit,
    onConsole: (String) -> Unit,
    onHistoryChanged: (Boolean, Boolean) -> Unit,
    onUrlChanged: (String) -> Unit,
    onProxyUnsupported: () -> Unit,
    onBlocked: (String) -> Unit,
) {
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }

    /**
     * Bumped when the engine's renderer dies, to build a fresh WebView.
     *
     * A WebView whose renderer has gone cannot be reused for anything - it
     * cannot even be asked what it was showing - so the only way back is a new
     * one. These three survive that, which is what makes coming back possible:
     * they are remembered out here rather than inside the view.
     */
    var generation by remember { mutableIntStateOf(0) }

    /**
     * Where to land - the page that was being read, not the one the session
     * opened on.
     *
     * Somebody four pages into a site who is put back at its front door has
     * lost their place, which is the part of a crash people actually notice.
     */
    var landing by remember { mutableStateOf(plan.url) }

    BackHandler(enabled = canGoBack) { webView?.goBack() }

    /**
     * Points the engine at the tunnel's proxy, and loads the page the first
     * time it does.
     *
     * A reconnect ends on a different local port, so this runs again - but the
     * page it is running under is fine where it is. The override is a route,
     * not a session: cookies, storage, history and whatever is typed into a
     * form all live in the engine and are untouched by it, and the page's next
     * request simply leaves by the new one. So a later override replaces the
     * route and leaves the page alone; only the first one loads anything.
     */
    val needsLoad = remember { mutableStateOf(true) }
    LaunchedEffect(proxyUrl, webView) {
        val view = webView ?: return@LaunchedEffect
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            onProxyUnsupported()
            return@LaunchedEffect
        }
        val config = ProxyConfig.Builder()
            .addProxyRule(proxyUrl)
            .removeImplicitRules()
            .build()
        ProxyController.getInstance().setProxyOverride(
            config,
            ContextCompat.getMainExecutor(context),
        ) {
            if (needsLoad.value) {
                needsLoad.value = false
                view.loadUrl(landing)
            }
        }
    }

    key(generation) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { viewContext ->
            // SwipeRefreshLayout, not a Compose gesture: it asks the WebView
            // whether it is already at the top, so a pull only refreshes when
            // the page cannot scroll up any further. PageRefreshLayout adds the
            // rest of what a browser asks for - a pull that is going down, and
            // means it.
            val refresh = PageRefreshLayout(viewContext)
            val view = WebView(viewContext).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.setSupportMultipleWindows(false)
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                // Chrome's combination: honour the page's viewport meta, and
                // zoom out only for pages that ask for a viewport wider than the
                // screen. Both are what Chrome for Android uses.
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                if (plan.desktopUserAgent) {
                    settings.userAgentString = DESKTOP_USER_AGENT
                }

                // Without a WebChromeClient the page's console goes nowhere, and
                // a site misbehaving in this engine says nothing at all.
                webChromeClient = object : android.webkit.WebChromeClient() {
                    override fun onConsoleMessage(message: android.webkit.ConsoleMessage): Boolean {
                        if (message.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR) {
                            onConsole("console: ${message.message()} (${message.sourceId()}:${message.lineNumber()})")
                        }
                        return true
                    }
                }

                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest,
                    ): Boolean {
                        val scheme = request.url.scheme?.lowercase()
                        if (scheme == "http" || scheme == "https") return false
                        // intent://, tel:, market:// and friends would hand the
                        // navigation to another app, outside the tunnel.
                        onBlocked(viewContext.getString(R.string.session_external_blocked))
                        return true
                    }

                    /**
                     * Holds a request until the tunnel under it is this
                     * window's own.
                     *
                     * The tunnel is only up while the window is on screen, so a
                     * tap or a reload made the moment somebody comes back
                     * arrives before it. Failing that request would show a
                     * broken page for a second and make the user press it
                     * again; this method runs on a background thread, so it can
                     * simply wait, and the request then goes out normally. The
                     * page never learns there was a gap.
                     *
                     * Waiting is bounded. A window that is *not* on screen must
                     * not hold threads open indefinitely - its scripts go on
                     * polling in the background - and once the wait is up,
                     * failing is the honest answer: the proxy override is
                     * process-wide, so letting the request through would send
                     * it out by whichever tunnel is up, reaching a network the
                     * page was never opened on.
                     */
                    override fun shouldInterceptRequest(
                        view: WebView,
                        request: WebResourceRequest,
                    ): android.webkit.WebResourceResponse? {
                        val deadline = System.currentTimeMillis() + TUNNEL_WAIT_MILLIS
                        while (TunnelService.activeProfile?.first != plan.profileId ||
                            !TunnelService.isReady
                        ) {
                            if (System.currentTimeMillis() >= deadline) {
                                return android.webkit.WebResourceResponse(null, null, null)
                            }
                            try {
                                Thread.sleep(TUNNEL_POLL_MILLIS)
                            } catch (interrupted: InterruptedException) {
                                Thread.currentThread().interrupt()
                                return android.webkit.WebResourceResponse(null, null, null)
                            }
                        }
                        return null
                    }

                    /**
                     * The engine's renderer died. Do not take the app with it.
                     *
                     * This is what "the app just disappeared" is made of. The
                     * renderer is a separate process, and Android kills it
                     * under memory pressure - more readily the more WebViews
                     * are open. Returning false, which is what not overriding
                     * this does, makes the framework kill the whole app
                     * process: no exception, no crash dialog, nothing for a
                     * reporter to send. The app is simply gone.
                     *
                     * Returning true keeps the process. This WebView is dead
                     * either way - it cannot be reloaded or even asked what it
                     * was showing - so it is thrown away and a fresh one lands
                     * on the page that was being read.
                     */
                    override fun onRenderProcessGone(
                        view: WebView,
                        detail: android.webkit.RenderProcessGoneDetail,
                    ): Boolean {
                        val why = if (detail.didCrash()) {
                            "the renderer crashed"
                        } else {
                            // The common one, and the quiet one: killed to get
                            // memory back rather than because anything failed.
                            "the system took the renderer's memory back"
                        }
                        onConsole("page: $why; rebuilding at $landing")
                        Crashes.pageRendererGone(context, why)
                        needsLoad.value = true
                        generation += 1
                        return true
                    }

                    override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                        landing = url ?: landing
                        url?.let(onUrlChanged)
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        refresh.isRefreshing = false
                        canGoBack = view.canGoBack()
                        onHistoryChanged(view.canGoBack(), view.canGoForward())
                        onPageFinished()
                    }

                    override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                        canGoBack = view.canGoBack()
                        onHistoryChanged(view.canGoBack(), view.canGoForward())
                        url?.let(onUrlChanged)
                    }

                    override fun onReceivedError(
                        view: WebView,
                        request: WebResourceRequest,
                        error: android.webkit.WebResourceError,
                    ) {
                        refresh.isRefreshing = false
                        if (!request.isForMainFrame) return
                        // Nothing arrived, so there is no page to preserve:
                        // whatever route comes next should load it properly
                        // rather than leave this error sitting there.
                        needsLoad.value = true
                        // A main-frame failure while the tunnel is up is almost
                        // always a packet too large for the path to carry.
                        onBlocked(viewContext.getString(R.string.session_stalled_hint))
                    }
                }

                setDownloadListener { _, _, _, _, _ ->
                    onBlocked(viewContext.getString(R.string.session_download_blocked))
                }
            }

            // Match the parent explicitly. A WebView whose layout params say
            // WRAP_CONTENT sizes itself to its contents, and its layout viewport
            // becomes the size of the document rather than the size of the
            // window: a page with one wide element lays out at that width, and
            // anything positioned against the viewport - a centred dialog, a
            // panel measured in vh - lands somewhere off screen. addView(View)
            // alone hands out WRAP_CONTENT, so the size has to be said out loud.
            refresh.addView(
                view,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            refresh.setOnRefreshListener {
                // The layout spins until a page finishes; a reconnect that
                // never loads anything must not leave it spinning forever.
                refresh.postDelayed({ refresh.isRefreshing = false }, SessionRules.REFRESH_SPINNER_SECONDS * 1000L)
                onRefresh()
            }

            webView = view
            onWebViewReady(view)
            refresh
        },
        // A WebView that is only detached goes on running: its timers keep
        // firing and its requests keep leaving, down whatever tunnel is up by
        // then. Taking it down has to be said out loud.
        onRelease = { layout ->
            (layout.getChildAt(0) as? WebView)?.let { view ->
                layout.removeAllViews()
                view.stopLoading()
                view.destroy()
            }
        },
    )
    }
}

/** Runs a script in the page and waits for its result. */
private suspend fun suspendEvaluate(view: WebView, script: String): String? =
    kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
        view.evaluateJavascript(script) { value ->
            if (continuation.isActive) continuation.resumeWith(Result.success(value))
        }
    }

/** The site's own CSS decides this: :has() landed in 105, dvh in 108. */
private const val MINIMUM_WEBVIEW_MAJOR = 108



/** Key for this window's name across a recreation. */
private const val STATE_WINDOW = "window"


/**
 * How long a page's request waits for the tunnel to come back.
 *
 * Long enough to cover a handshake on a slow network, so a tap made on the way
 * back into the app is served rather than failed. Short enough that a window
 * nobody is looking at gives its threads back.
 */
private const val TUNNEL_WAIT_MILLIS = 15_000L
private const val TUNNEL_POLL_MILLIS = 50L

/** The percentage zoom at which [DESKTOP_WIDTH] CSS pixels fill this screen. */
private fun fitScaleFor(view: WebView): Int {
    val metrics = view.resources.displayMetrics
    val widthPixels = view.width.takeIf { it > 0 } ?: metrics.widthPixels
    val widthInDp = widthPixels / metrics.density
    return ((widthInDp / DESKTOP_WIDTH) * 100).toInt().coerceIn(25, 100)
}

/** The layout width a page is given in desktop mode, then scaled down to fit. */
private const val DESKTOP_WIDTH = 1024

private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
