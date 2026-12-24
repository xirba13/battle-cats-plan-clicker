package io.github.xirba13.planclicker.core

import io.github.xirba13.planclicker.core.Front.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrontTest {
    private val front = Front(setOf("game"))
    private var t = 0L

    /** Looks for a while, and gives what it said, without repeating it. */
    private fun looks(ms: Long, isGame: Boolean, stuckAt: Long? = null): List<Place> {
        val said = mutableListOf<Place>()
        val end = t + ms
        while (t < end) {
            t += 150
            said += front.look(t, isGame, stuckAt ?: t)
        }
        return said.fold(emptyList()) { all, place -> if (all.lastOrNull() == place) all else all + place }
    }

    @Test
    fun `waits for the game to be opened, however long that takes`() {
        assertEquals(listOf(Place.UNSURE), looks(60_000, false))
        front.opened("launcher", t)
        assertEquals(listOf(Place.UNSURE), looks(60_000, false))
        front.opened("game", t)
        // The game's other screens aren't known to the reader.
        assertEquals(listOf(Place.UNSURE, Place.THERE), looks(60_000, false))
        assertEquals(listOf(Place.THERE), looks(60_000, true))
    }

    @Test
    fun `believes the pictures when Android says nothing about the game`() {
        assertEquals(listOf(Place.UNSURE, Place.THERE), looks(5_000, true))
        assertTrue(front.isThere(t))
    }

    @Test
    fun `no tap once another app opens, and soon the end`() {
        front.opened("game", t)
        looks(5_000, true)
        front.opened("launcher", t)
        assertFalse(front.isThere(t))
        // The next picture can still be from before.
        assertEquals(listOf(Place.UNSURE), looks(300, true))
        assertEquals(listOf(Place.UNSURE, Place.LEFT), looks(3_000, false))
    }

    @Test
    fun `goes on when it was only a small window, or a quick look at another app`() {
        front.opened("game", t)
        looks(5_000, true)
        front.opened("bubble", t)
        assertEquals(listOf(Place.UNSURE, Place.THERE), looks(5_000, true))
        front.opened("launcher", t)
        assertEquals(listOf(Place.UNSURE), looks(1_000, false))
        front.opened("game", t)
        assertEquals(listOf(Place.UNSURE, Place.THERE), looks(5_000, false))
    }

    @Test
    fun `waits while the notifications are open, and a moment longer`() {
        front.opened("game", t)
        looks(5_000, true)
        front.opened("com.android.systemui", t)
        assertFalse(front.isThere(t))
        assertEquals(listOf(Place.UNSURE), looks(60_000, false))
        front.opened("game", t)
        assertFalse(front.isThere(t + 400))
        assertEquals(listOf(Place.UNSURE, Place.THERE), looks(5_000, true))
        // The volume bar leaves the game in view, and Android doesn't say when it's gone.
        front.opened("com.android.systemui", t)
        assertEquals(listOf(Place.UNSURE, Place.THERE), looks(5_000, true))
    }

    @Test
    fun `an old picture of the game proves nothing`() {
        front.opened("game", t)
        assertEquals(listOf(Place.UNSURE, Place.THERE), looks(5_000, true))
        val stuckAt = t
        front.opened("launcher", t)
        assertEquals(listOf(Place.UNSURE, Place.LEFT), looks(5_000, true, stuckAt))
        assertFalse(front.isThere(t))
    }

    /** Google Play Games says hello over the game's title screen. */
    @Test
    fun `a window over the game before its first known screen doesn't end the run`() {
        front.opened("game", t)
        looks(5_000, false)
        front.opened("play games", t)
        assertEquals(listOf(Place.UNSURE), looks(30_000, false))
        assertEquals(listOf(Place.UNSURE, Place.THERE), looks(5_000, true))
    }
}
