package com.genivibe.apps.sandguard.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionNoticeTest {

    private fun notice(
        pageTitle: String? = null,
        host: String? = null,
        savedName: String? = null,
        profileName: String = "office",
        windows: Int = 1,
    ) = SessionNotice.of(
        pageTitle = pageTitle,
        host = host,
        savedName = savedName,
        profileName = profileName,
        windows = windows,
        appName = "sandguard",
        windowsFormat = { name, count -> "$name · $count" },
    )

    @Test
    fun `the page names itself`() {
        val it = notice(pageTitle = "사내 위키", host = "wiki.example", savedName = "위키")
        assertEquals("사내 위키", it.title)
        assertEquals("위키", it.subtitle)
        assertEquals("office", it.body)
    }

    @Test
    fun `before a page has loaded the host stands in for it`() {
        assertEquals("wiki.example", notice(host = "wiki.example").title)
    }

    @Test
    fun `a page with neither leaves the app's own name`() {
        assertEquals("sandguard", notice().title)
    }

    @Test
    fun `a page nobody saved has no middle line`() {
        // 주소에서 만들어 채우면 맨 윗줄을 되풀이할 뿐이다.
        assertNull(notice(pageTitle = "대시보드").subtitle)
        assertNull(notice(pageTitle = "대시보드", savedName = "   ").subtitle)
    }

    @Test
    fun `several windows on one tunnel say so`() {
        assertEquals("office · 3", notice(pageTitle = "x", windows = 3).body)
    }

    @Test
    fun `a title that is only whitespace is not a title`() {
        assertEquals("wiki.example", notice(pageTitle = "  ", host = "wiki.example").title)
    }
}
