package com.nautymac.picostereo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WearStateTest {
    private val wear = WearState()

    @Test
    fun aHeadsetNobodyWoreWasNotTakenOff() {
        assertFalse(wear.reading(near = false))
        assertFalse(wear.heldFar())
    }

    @Test
    fun takenOffOnceFarHasLasted() {
        assertFalse(wear.reading(near = true))
        assertTrue(wear.reading(near = false))
        assertTrue(wear.heldFar())
    }

    @Test
    fun saidOnlyOnceUntilWornAgain() {
        wear.reading(near = true)
        wear.reading(near = false)
        wear.heldFar()
        assertFalse(wear.reading(near = false))
        assertFalse(wear.heldFar())
        wear.reading(near = true)
        assertTrue(wear.reading(near = false))
        assertTrue(wear.heldFar())
    }

    @Test
    fun nearAgainEndsTheWait() {
        wear.reading(near = true)
        assertTrue(wear.reading(near = false))
        assertFalse(wear.reading(near = true))
    }

    @Test
    fun startedAnewItWaitsToBeWorn() {
        wear.reading(near = true)
        wear.forget()
        assertFalse(wear.reading(near = false))
    }

    @Test
    fun distances() {
        assertTrue(isNear(0f, 5f))
        assertFalse(isNear(5f, 5f))
        assertTrue(isNear(0f, 1f))
        assertFalse(isNear(1f, 1f))
        assertFalse(isNear(8f, 10f))
    }
}
