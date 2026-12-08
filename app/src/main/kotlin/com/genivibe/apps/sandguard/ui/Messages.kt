package com.genivibe.apps.sandguard.ui

import android.content.Context
import com.genivibe.apps.sandguard.R
import com.genivibe.apps.sandguard.core.LinkProblem
import com.genivibe.apps.sandguard.core.ProfileException
import com.genivibe.apps.sandguard.core.ProfileProblem
import com.genivibe.apps.sandguard.core.SandGuardLinkException

/** Turns the core module's typed problems into text a person can act on. */
fun Context.messageFor(failure: Throwable): String = when (failure) {
    is SandGuardLinkException -> getString(
        when (failure.problem) {
            LinkProblem.UNSUPPORTED_SCHEME -> R.string.error_link_unsupported_scheme
            LinkProblem.UNKNOWN_ACTION -> R.string.error_link_unknown_action
            LinkProblem.MALFORMED -> R.string.error_link_malformed
            LinkProblem.MISSING_URL -> R.string.error_link_missing_url
            LinkProblem.UNSUPPORTED_URL_SCHEME -> R.string.error_link_unsupported_url
            LinkProblem.MISSING_CONFIG -> R.string.error_link_missing_config
        },
    )

    is ProfileException -> getString(
        when (failure.problem) {
            ProfileProblem.NOT_A_CONFIG -> R.string.error_profile_not_a_config
            ProfileProblem.MISSING_PRIVATE_KEY -> R.string.error_profile_missing_private_key
            ProfileProblem.MISSING_ADDRESS -> R.string.error_profile_missing_address
            ProfileProblem.MISSING_PEER -> R.string.error_profile_missing_peer
            ProfileProblem.MISSING_PUBLIC_KEY -> R.string.error_profile_missing_public_key
            ProfileProblem.MISSING_ENDPOINT -> R.string.error_profile_missing_endpoint
            ProfileProblem.MISSING_ALLOWED_IPS -> R.string.error_profile_missing_allowed_ips
            ProfileProblem.INVALID_KEY -> R.string.error_profile_invalid_key
        },
    )

    else -> failure.message ?: failure::class.java.simpleName
}


