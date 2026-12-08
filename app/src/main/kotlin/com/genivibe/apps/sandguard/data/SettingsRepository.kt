package com.genivibe.apps.sandguard.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Defaults a link can override: which profile, how long, and what to wipe. */
data class SessionDefaults(
    val defaultProfileId: String?,
    val clearBrowsingDataOnExit: Boolean,
    val verboseLog: Boolean,
    /** 0 lets the app derive the MTU from the active network. */
    val tunnelMtu: Int,
    /** Whether a detected login form raises the fill sheet on its own. */
    val autofillSheetOnDetect: Boolean,
    /** "system", or a language tag the app forces regardless of the phone's. */
    val appLanguage: String,
    /** Whether picking a login also presses the page's sign-in button. */
    val autoSubmitAfterPick: Boolean,
    /**
     * Where crash reports go, or empty for nowhere.
     *
     * Empty by default and left that way unless somebody types one in: this app
     * is for reaching a private network, and a reporter is a pipe out of the
     * device. What is allowed through it is decided in [CrashReports].
     */
    val crashReportDsn: String,
)

class SettingsRepository(context: Context) {

    private val preferences = context.getSharedPreferences("session-defaults", Context.MODE_PRIVATE)

    private val _defaults = MutableStateFlow(read())
    val defaults: StateFlow<SessionDefaults> = _defaults.asStateFlow()

    val current: SessionDefaults get() = _defaults.value

    fun setDefaultProfile(id: String?) = update { putString(KEY_PROFILE, id) }

    fun setClearBrowsingDataOnExit(clear: Boolean) = update { putBoolean(KEY_CLEAR, clear) }

    fun setCrashReportDsn(dsn: String) = update { putString(KEY_CRASH_DSN, dsn.trim()) }

    fun setVerboseLog(verbose: Boolean) = update { putBoolean(KEY_VERBOSE, verbose) }

    /** 0 restores "derive it from the network". */
    fun setTunnelMtu(mtu: Int) = update { putInt(KEY_MTU, mtu) }

    fun setAutofillSheetOnDetect(enabled: Boolean) = update { putBoolean(KEY_AUTOFILL_SHEET, enabled) }

    fun setAppLanguage(tag: String) = update { putString(KEY_LANGUAGE, tag) }

    fun setAutoSubmitAfterPick(enabled: Boolean) = update { putBoolean(KEY_AUTO_SUBMIT, enabled) }

    private fun read() = SessionDefaults(
        defaultProfileId = preferences.getString(KEY_PROFILE, null),
        clearBrowsingDataOnExit = preferences.getBoolean(KEY_CLEAR, true),
        verboseLog = preferences.getBoolean(KEY_VERBOSE, false),
        tunnelMtu = preferences.getInt(KEY_MTU, 0),
        autofillSheetOnDetect = preferences.getBoolean(KEY_AUTOFILL_SHEET, true),
        appLanguage = preferences.getString(KEY_LANGUAGE, LANGUAGE_SYSTEM) ?: LANGUAGE_SYSTEM,
        autoSubmitAfterPick = preferences.getBoolean(KEY_AUTO_SUBMIT, true),
        crashReportDsn = preferences.getString(KEY_CRASH_DSN, "").orEmpty(),
    )

    private inline fun update(edit: android.content.SharedPreferences.Editor.() -> Unit) {
        preferences.edit().apply(edit).apply()
        _defaults.value = read()
    }

    companion object {

        private const val KEY_PROFILE = "default_profile_id"
        private const val KEY_CLEAR = "clear_on_exit"
        private const val KEY_VERBOSE = "verbose_log"
        const val LANGUAGE_SYSTEM = "system"

        private const val KEY_MTU = "tunnel_mtu"
        private const val KEY_AUTOFILL_SHEET = "autofill_sheet_on_detect"
        private const val KEY_LANGUAGE = "app_language"
        private const val KEY_AUTO_SUBMIT = "auto_submit_after_pick"
        private const val KEY_CRASH_DSN = "crash_report_dsn"

        /**
         * The language, read without building a repository. The activity needs
         * it in attachBaseContext, before anything of the app exists.
         */
        fun languageOf(context: Context): String =
            context.getSharedPreferences("session-defaults", Context.MODE_PRIVATE)
                .getString(KEY_LANGUAGE, LANGUAGE_SYSTEM) ?: LANGUAGE_SYSTEM
    }
}
