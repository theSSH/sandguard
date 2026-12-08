package com.genivibe.apps.sandguard.core

/**
 * One saved login for a site.
 *
 * A blank [username] means "this login applies whatever the ID is": the entry
 * fills the password (and the code) and leaves the ID field to the user.
 */
data class SiteCredential(
    val id: String,
    val host: String,
    val username: String = "",
    val password: String = "",
    val totpSecret: String = "",
    val label: String = "",
    val lastUsedAt: Long = 0,
) {
    val hasTotp: Boolean get() = totpSecret.isNotBlank()

    val appliesToAnyUsername: Boolean get() = username.isBlank()

    /** What the chooser shows when several logins match one site. */
    fun displayName(): String = when {
        label.isNotBlank() -> label
        username.isNotBlank() -> username
        else -> host
    }
}

/**
 * Decides which saved logins belong to the page on screen.
 *
 * Matching is on the host, because that is what the browser guarantees and what
 * a password is scoped to. A stored `example.com` also covers its subdomains;
 * a stored `id.example.com` does not cover its parent.
 */
object CredentialMatcher {

    /** Extracts the host from a URL, without port or credentials. */
    fun hostOf(url: String): String? {
        val withoutScheme = url.substringAfter("://", missingDelimiterValue = "")
        if (withoutScheme.isEmpty()) return null
        val authority = withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        val host = authority.substringAfterLast('@').substringBefore(':').trim().lowercase()
        return host.ifEmpty { null }
    }

    /** Normalises what the user typed into the host field of a credential. */
    fun normaliseHost(input: String): String {
        val trimmed = input.trim().lowercase()
        val host = if ("://" in trimmed) hostOf(trimmed).orEmpty() else trimmed.substringBefore('/')
        return host.removePrefix("*.").substringBefore(':')
    }

    fun matches(credentialHost: String, url: String): Boolean {
        val host = hostOf(url) ?: return false
        val stored = normaliseHost(credentialHost)
        if (stored.isEmpty()) return false
        return host == stored || host.endsWith(".$stored")
    }

    /**
     * Candidates for a page, best first: exact host before a parent-domain
     * match, then most recently used, then named entries before the
     * any-username fallback.
     */
    fun candidatesFor(url: String, credentials: List<SiteCredential>): List<SiteCredential> {
        val host = hostOf(url) ?: return emptyList()
        return credentials
            .filter { matches(it.host, url) }
            .sortedWith(
                compareByDescending<SiteCredential> { normaliseHost(it.host) == host }
                    .thenByDescending { it.lastUsedAt }
                    .thenBy { it.appliesToAnyUsername }
                    .thenBy { it.displayName().lowercase() },
            )
    }
}
