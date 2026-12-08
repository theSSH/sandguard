package com.genivibe.apps.sandguard.core

/** A saved page, so a session can be opened without typing a URL. */
data class Bookmark(
    val id: String,
    val title: String,
    val url: String,
    val addedAt: Long = 0,
    /** When a session last opened this page; the home screen shows the newest. */
    val lastUsedAt: Long = 0,
    /**
     * The profile this page is reached through, when it is not the default one.
     *
     * A saved page usually lives behind one particular tunnel - an internal wiki
     * on the office profile, a lab dashboard on the lab's - and having to switch
     * the default before opening it is a step that is easy to forget and easy to
     * get wrong. Null means "whatever the default profile is".
     */
    val profileId: String? = null,
    /**
     * Whether this page's cookies and storage are wiped when its session ends.
     *
     * Sites differ in what they are for. A shared dashboard is worth signing
     * out of every time; the wiki you read all day is not, and clearing it
     * means a fresh login - and often a fresh OTP - on every visit. Null means
     * "whatever the app default says".
     */
    val clearOnExit: Boolean? = null,
) {
    /** What the list shows: the title if there is one, else the address itself. */
    fun displayName(): String = title.ifBlank { Bookmarks.shorten(url) }
}

object Bookmarks {

    /** Accepts what someone types: a bare host becomes an https:// address. */
    fun normaliseUrl(input: String): String {
        val trimmed = input.trim()
        return when {
            trimmed.isEmpty() -> ""
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            else -> "https://$trimmed"
        }
    }

    fun isUsable(url: String): Boolean {
        val normalised = normaliseUrl(url)
        return CredentialMatcher.hostOf(normalised) != null
    }

    /** Host plus path, without the scheme - enough to tell two bookmarks apart. */
    fun shorten(url: String): String =
        url.substringAfter("://", missingDelimiterValue = url).trimEnd('/')

    /**
     * The saved page an address belongs to, if there is one.
     *
     * The same address wins outright. Failing that, a saved page on the **same
     * host** counts: a profile is a network, a host lives on one network, and a
     * link that arrives with a path or a query - or as http where the saved page
     * is https - is still the same site. Without that, the common case (a deep
     * link into a site whose home page is bookmarked) would quietly fall back to
     * the default profile. Among several on one host, a page that names a
     * profile wins, then the most specific address.
     */
    fun matching(url: String, bookmarks: List<Bookmark>): Bookmark? {
        val normalised = normaliseUrl(url)
        bookmarks.firstOrNull { it.url == normalised }?.let { return it }
        val host = CredentialMatcher.hostOf(normalised) ?: return null
        return bookmarks
            .filter { CredentialMatcher.hostOf(it.url) == host }
            .maxWithOrNull(
                compareBy<Bookmark> { it.profileId != null }.thenBy { it.url.length },
            )
    }

    /**
     * Which profile a page opens through when the link did not name one.
     *
     * A page pinned to a profile is reached that way however it is opened - the
     * list, the home screen, or a `sandguard://` link from another app. The
     * pinned profile has to still exist: one that was deleted falls back to the
     * default rather than to whichever profile happens to be first.
     */
    fun fallbackProfileId(pinned: String?, defaultId: String?, known: Set<String>): String? =
        pinned?.takeIf(known::contains) ?: defaultId

    /**
     * Whether a session wipes what the page stored, in order of how deliberate
     * the choice is: what the link said, then what the saved page says, then
     * the app default.
     *
     * The same order as the profile, and for the same reason - somebody who
     * wrote it down in a link meant it, and somebody who set it on a saved page
     * meant it for that page however it is opened.
     */
    fun clearOnExit(asked: Boolean?, saved: Boolean?, default: Boolean): Boolean =
        asked ?: saved ?: default


    /** A title for a page that did not give one. */
    fun titleFor(title: String?, url: String): String =
        title?.trim()?.takeIf { it.isNotEmpty() && !it.startsWith("http") }
            ?: CredentialMatcher.hostOf(url).orEmpty()
}
