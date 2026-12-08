package com.genivibe.apps.sandguard.core

/**
 * A parsed `sandguard://` link.
 *
 * Two actions are supported:
 *  - `sandguard://open?url=...` opens a page through a WireGuard profile
 *  - `sandguard://import?conf=...` adds an external profile
 */
sealed interface SandGuardLink {

    /**
     * Open [url] in the proxied browser view.
     *
     * @param profileRef profile name or id; `null` means "the default profile"
     * @param clearBrowsingDataOnExit `null` means "whatever the app setting says"
     */
    data class OpenSession(
        val url: String,
        val profileRef: String? = null,
        val clearBrowsingDataOnExit: Boolean? = null,
        val desktopUserAgent: Boolean = false,
    ) : SandGuardLink

    /** Add an external profile carried inside the link itself. */
    data class ImportProfile(
        val name: String?,
        val configText: String,
    ) : SandGuardLink
}

/** Why a link could not be turned into an action. */
enum class LinkProblem {
    UNSUPPORTED_SCHEME,
    UNKNOWN_ACTION,
    MALFORMED,
    MISSING_URL,
    UNSUPPORTED_URL_SCHEME,
    MISSING_CONFIG,
}

/** Thrown by [SandGuardLinkParser.parse] with a reason the UI can translate. */
class SandGuardLinkException(
    val problem: LinkProblem,
    val detail: String,
) : IllegalArgumentException("$problem: $detail")
