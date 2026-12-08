package com.genivibe.apps.sandguard.tunnel

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenCountTest {

    @Test
    fun `the first screen brings the app to the front`() {
        val count = ScreenCount()
        assertTrue(count.started())
        assertTrue(count.inFront)
    }

    @Test
    fun `switching between two windows never leaves the app`() {
        val count = ScreenCount()
        count.started()

        // 안드로이드는 들어오는 화면을 먼저 시작하고 나가는 화면을 멈춘다.
        // 그래서 이 순서로는 0 에 닿지 않는다 - 같은 터널을 쓰는 두 창을
        // 오갈 때 터널을 내렸다 올릴 이유가 없다는 뜻이다.
        assertFalse(count.started())
        assertFalse(count.stopped())
        assertTrue(count.inFront)
    }

    @Test
    fun `leaving for another app goes away`() {
        val count = ScreenCount()
        count.started()
        assertTrue(count.stopped())
        assertFalse(count.inFront)
    }

    @Test
    fun `a screen being recreated touches zero and comes straight back`() {
        val count = ScreenCount()
        count.started()
        // 회전은 옛 화면을 먼저 없애고 새 화면을 만든다. 0 을 스치지만
        // 앱은 여전히 앞에 있으니, 이걸 곧이곧대로 믿으면 안 된다.
        assertTrue(count.stopped())
        assertTrue(count.started())
        assertTrue(count.inFront)
    }

    @Test
    fun `an unmatched stop does not push the count below zero`() {
        val count = ScreenCount()
        count.stopped()
        assertTrue(count.started())
        assertTrue(count.inFront)
    }
}
