package com.genivibe.apps.sandguard.data

import android.content.Context
import io.sentry.Sentry
import io.sentry.SentryLevel
import io.sentry.android.core.SentryAndroid

/**
 * Sends crash reports, if somebody has said where to.
 *
 * Off unless a DSN is set in Settings, and deliberately so: this app exists to
 * keep a private network private, and a crash reporter is a pipe out of the
 * device. Turning that on is a decision, not a default.
 *
 * What it can and cannot see is worth being plain about. Sentry catches
 * uncaught exceptions and ANRs. It does **not** catch the way this app is
 * most likely to disappear - the system killing the WebView's renderer, or the
 * app itself, to reclaim memory - because no exception is thrown and often no
 * Java code runs again at all. [Crashes] is what covers those, and its account
 * of the previous run is sent from here at the next start.
 *
 * ## What is allowed to leave
 *
 * Only what this file lets through. The app knows internal hostnames, saved
 * usernames, and the addresses of pages behind a corporate tunnel; none of that
 * belongs in a third party's database, and a reporter's helpfulness is exactly
 * the risk - left alone it attaches URLs, breadcrumbs and device identifiers.
 * So server names are off, personal data is off, and every event is stripped on
 * the way out. A report that says "a page was open and the system took the
 * renderer's memory back, 120 MB free, 3 windows" is the useful part, and it
 * names nothing.
 */
object CrashReports {

    @Volatile
    private var started = false

    /**
     * Starts reporting if [dsn] is set, and hands over what the last run said.
     *
     * Safe to call again: a DSN entered in Settings takes effect without a
     * restart, and one that is removed stops it.
     */
    fun start(context: Context, dsn: String?) {
        val trimmed = dsn?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            if (started) {
                Sentry.close()
                started = false
            }
            return
        }
        if (started) return

        runCatching {
            SentryAndroid.init(context) { options ->
                options.dsn = trimmed
                // Nothing that identifies a person or a machine.
                options.isSendDefaultPii = false
                options.isAttachScreenshot = false
                options.isAttachViewHierarchy = false
                // A page's own console and network activity would carry the
                // addresses this app is built to keep to itself.
                options.isEnableAutoSessionTracking = false
                options.setBeforeBreadcrumb { _, _ -> null }
                options.setBeforeSend { event, _ -> scrub(event) }
            }
            started = true
        }
    }

    /**
     * Tells the reporter what the previous run was doing, when it did not end
     * on purpose. Local either way: [Crashes] writes it whether or not anybody
     * is listening, and Settings shows it.
     */
    fun reportLastDeath(context: Context, log: SessionLog) {
        val death = Crashes.lastDeath(context) ?: return
        log.add("crash: the last run did not end - ${death.summary()}")
        if (!started) return
        runCatching {
            Sentry.captureMessage(
                "the app stopped without ending: ${death.summary()}",
                if (death.looksLikeMemory) SentryLevel.WARNING else SentryLevel.ERROR,
            )
        }
    }

    /**
     * Takes the addresses out of an event on its way to the server.
     *
     * Belt and braces over the options above: an exception's message can carry
     * a URL that nothing else knew was there, and a stack trace can carry a
     * file path. The cost of over-stripping is a less specific report; the cost
     * of under-stripping is an internal hostname in somebody else's database.
     */
    private fun scrub(event: io.sentry.SentryEvent): io.sentry.SentryEvent {
        event.request = null
        event.user = null
        event.serverName = null
        event.breadcrumbs = null
        event.message?.let { it.formatted = it.formatted?.let(::withoutAddresses) }
        event.exceptions?.forEach { it.value = it.value?.let(::withoutAddresses) }
        return event
    }

    /**
     * A URL, a bare host, or an IP address.
     *
     * A bare host counts because that is the shape an internal name arrives in:
     * "wiki.corp.example" in a message gives away as much as the full link.
     *
     * This is deliberately too eager. It cannot tell an internal hostname from
     * a file name - there is no list of internal domains to check against, and
     * ".corp" or ".local" are as real as ".com" - so "Session.kt" in a message
     * is stripped as well. That is the right way round to be wrong: a lost file
     * name costs a little context, and a kept hostname is the thing this whole
     * app exists to avoid. Stack frames are sent as structured data rather than
     * through here, so a trace keeps its file names.
     */
    internal val ADDRESS = Regex(
        """\b(?:https?://|www\.)\S+""" +
            """|\b(?:\d{1,3}\.){3}\d{1,3}\b""" +
            """|\b(?:[A-Za-z0-9-]+\.)+[A-Za-z]{2,}\b""",
    )

    internal fun withoutAddresses(text: String): String = ADDRESS.replace(text, "<address>")
}
