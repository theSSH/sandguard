package com.genivibe.apps.sandguard.tunnel

import com.genivibe.apps.sandguard.tunnel.TunnelPresence.Acquisition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TunnelPresenceTest {

    @Test
    fun `a window looking at its own running tunnel leaves it alone`() {
        val presence = TunnelPresence()
        assertEquals(
            Acquisition.KEEP,
            presence.took("w1", "office", runningProfileId = "office", isReady = true, suspended = false),
        )
    }

    @Test
    fun `coming back to a suspended session rebuilds it`() {
        val presence = TunnelPresence()
        // 프로필은 그대로지만 터널이 내려가 있다. 같은 프로필이라는 이유로
        // 그냥 두면, 페이지는 없는 터널로 나가게 된다.
        assertEquals(
            Acquisition.REBUILD,
            presence.took("w1", "office", runningProfileId = "office", isReady = false, suspended = true),
        )
    }

    @Test
    fun `a window on another profile takes the tunnel without asking`() {
        val presence = TunnelPresence()
        assertEquals(
            Acquisition.REBUILD,
            presence.took("w2", "lab", runningProfileId = "office", isReady = true, suspended = false),
        )
        assertEquals("w2", presence.foreground)
    }

    @Test
    fun `a tunnel that is still coming up is not treated as ready`() {
        val presence = TunnelPresence()
        assertEquals(
            Acquisition.REBUILD,
            presence.took("w1", "office", runningProfileId = "office", isReady = false, suspended = false),
        )
    }

    @Test
    fun `a window that never had the screen cannot give it up`() {
        val presence = TunnelPresence()
        presence.took("w1", "office", null, isReady = false, suspended = false)
        // w2 가 늦게 도착한 콜백으로 화면을 놓는다고 말해도, 화면을 쥔 것은
        // w1 이다. 이걸 받아주면 보고 있는 창의 소유권이 사라진다.
        presence.gaveUp("w2")
        assertEquals("w1", presence.foreground)
    }

    @Test
    fun `giving up the screen leaves nobody holding it`() {
        val presence = TunnelPresence()
        presence.took("w1", "office", null, isReady = false, suspended = false)
        presence.gaveUp("w1")
        assertNull(presence.foreground)
    }

    @Test
    fun `an ended session leaves nobody holding the screen`() {
        val presence = TunnelPresence()
        presence.took("w1", "office", null, isReady = false, suspended = false)
        presence.cleared()
        assertNull(presence.foreground)
    }

}
