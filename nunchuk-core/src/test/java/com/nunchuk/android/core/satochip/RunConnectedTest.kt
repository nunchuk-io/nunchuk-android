package com.nunchuk.android.core.satochip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class RunConnectedTest {

    private var closed = false
    private var ran = false

    @Test
    fun `runs the block and closes`() {
        val result = runConnected(connect = { true }, close = { closed = true }) { ran = true; 42 }

        assertEquals(42, result)
        assertTrue(ran)
        assertTrue(closed)
    }

    @Test
    fun `card lost while connecting is CardLost and still closes`() {
        val error = runCatching {
            runConnected(connect = { throw IOException("Tag was lost.") }, close = { closed = true }) { ran = true }
        }.exceptionOrNull()

        assertTrue(error is SatochipException.CardLost)
        assertFalse(ran)
        assertTrue(closed)
    }

    @Test
    fun `not connected after connect is CardLost`() {
        val error = runCatching {
            runConnected(connect = { false }, close = { closed = true }) { ran = true }
        }.exceptionOrNull()

        assertTrue(error is SatochipException.CardLost)
        assertFalse(ran)
        assertTrue(closed)
    }

    @Test
    fun `block errors pass through and close`() {
        try {
            runConnected(connect = { true }, close = { closed = true }) { throw SatochipException.IncorrectPin(2) }
            fail()
        } catch (e: SatochipException.IncorrectPin) {
            assertEquals(2, e.remaining)
        }
        assertTrue(closed)
    }
}
