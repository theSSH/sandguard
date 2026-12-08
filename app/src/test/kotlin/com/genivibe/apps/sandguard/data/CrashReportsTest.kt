package com.genivibe.apps.sandguard.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 크래시 보고에서 주소가 빠지는지. 이 앱은 사내 망에 닿는 것이 존재 이유라,
 * 호스트명 하나가 남의 데이터베이스로 가는 것이 보고 자체보다 비싸다.
 */
class CrashReportsTest {

    private fun scrub(text: String) = CrashReports.withoutAddresses(text)

    @Test
    fun `a link is taken out`() {
        assertEquals(
            "could not load <address> after 3 tries",
            scrub("could not load https://wiki.corp.example/a/b?x=1 after 3 tries"),
        )
    }

    @Test
    fun `a bare internal hostname is taken out too`() {
        // 링크가 아니어도 이름만으로 충분히 새는 것이다.
        assertEquals("<address> refused the connection", scrub("wiki.corp.example refused the connection"))
    }

    @Test
    fun `an address inside the tunnel is taken out`() {
        assertEquals("dial <address> failed", scrub("dial 10.7.0.1 failed"))
    }

    @Test
    fun `a file name is taken out as well, which is the trade`() {
        // 사내 도메인 목록 같은 건 없으니 파일명과 호스트명을 구분할 수 없다.
        // 틀리려면 이쪽으로 틀리는 게 맞다 - 스택 프레임은 여기를 안 거친다.
        assertEquals("<address> line 12", scrub("Session.kt line 12"))
    }

    @Test
    fun `the summary of a death names nothing`() {
        val death = Crashes.Death(
            doing = "a page was open and the system took the renderer's memory back",
            at = 0,
            windows = 3,
            availableMegabytes = 120,
            lowMemory = true,
            heapUsedMegabytes = 180,
        )
        assertEquals(death.summary(), scrub(death.summary()))
        assertTrue(death.summary().contains("3 windows"))
    }

    @Test
    fun `a death with memory to spare does not blame memory`() {
        val death = Crashes.Death("a screen was open", 0, 1, 900, lowMemory = false, heapUsedMegabytes = 60)
        assertFalse(death.looksLikeMemory)
        assertTrue(death.summary().contains("memory looked fine"))
    }

    @Test
    fun `the system saying it is low is believed`() {
        val death = Crashes.Death("a screen was open", 0, 1, 900, lowMemory = true, heapUsedMegabytes = 60)
        assertTrue(death.looksLikeMemory)
    }

    @Test
    fun `very little free memory reads as memory even when the system has not said so`() {
        val death = Crashes.Death("a screen was open", 0, 4, 90, lowMemory = false, heapUsedMegabytes = 300)
        assertTrue(death.looksLikeMemory)
    }
}
