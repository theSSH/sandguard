package com.genivibe.apps.sandguard.security

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.genivibe.apps.sandguard.R

/**
 * The fingerprint check in front of saved logins.
 *
 * An unlock lasts until the screen goes off, the way a secure folder does: one
 * check covers opening the tab, revealing a password and filling a form -
 * across sessions, because a session that ends when its timer runs out is not a
 * reason to ask for a finger again. Locking the phone, or [lock], ends it.
 */
object BiometricGate {

    private const val ALLOWED = BiometricManager.Authenticators.BIOMETRIC_WEAK or
        BiometricManager.Authenticators.DEVICE_CREDENTIAL

    private var unlocked = false

    /** True when the device can ask for a fingerprint, a face, or a PIN. */
    fun isAvailable(context: Context): Boolean =
        BiometricManager.from(context).canAuthenticate(ALLOWED) == BiometricManager.BIOMETRIC_SUCCESS

    fun isUnlocked(): Boolean = unlocked

    /** Called when the screen turns off, and by anything that wants to re-arm. */
    fun lock() {
        unlocked = false
    }

    /**
     * Runs [onUnlocked] once the user has proved who they are, immediately if
     * they did so a moment ago.
     *
     * With no biometrics and no screen lock configured there is nothing to
     * check: the call goes through, because refusing would leave the feature
     * unusable on a device whose owner has already chosen not to lock it.
     */
    fun require(
        activity: FragmentActivity,
        reason: String,
        onUnlocked: () -> Unit,
        onDenied: (String) -> Unit = {},
    ) {
        if (isUnlocked()) {
            onUnlocked()
            return
        }
        if (!isAvailable(activity)) {
            unlocked = true
            onUnlocked()
            return
        }

        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    unlocked = true
                    onUnlocked()
                }

                override fun onAuthenticationError(code: Int, message: CharSequence) {
                    onDenied(message.toString())
                }
            },
        )

        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(activity.getString(R.string.unlock_title))
                .setSubtitle(reason)
                .setAllowedAuthenticators(ALLOWED)
                .build(),
        )
    }
}
