package com.genivibe.apps.sandguard.ui

import android.content.Context
import android.content.res.Configuration
import com.genivibe.apps.sandguard.data.SettingsRepository
import java.util.Locale

/**
 * The app's own language switch.
 *
 * Not `AppCompatDelegate.setApplicationLocales`: that would pull appcompat in
 * for one setting, and its pre-Android-13 backport only recreates AppCompat
 * activities - these are FragmentActivities. Wrapping the base context reaches
 * every resource lookup on every API level, and a recreate applies a change
 * immediately.
 */
object AppLocale {

    /** The base context an activity should use for the chosen language. */
    fun wrap(base: Context): Context {
        val tag = SettingsRepository.languageOf(base)
        if (tag == SettingsRepository.LANGUAGE_SYSTEM) return base
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val configuration = Configuration(base.resources.configuration).apply {
            setLocale(locale)
            setLayoutDirection(locale)
        }
        return base.createConfigurationContext(configuration)
    }
}
