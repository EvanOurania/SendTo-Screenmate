package com.example.receiver

import org.junit.Assert.assertEquals
import org.junit.Test

class ReconnectBackoffTest {

    @Test
    fun waitsLongerEachTimeUpToAMinute() {
        val backoff = ReconnectBackoff()
        assertEquals(listOf(5_000L, 10_000L, 20_000L, 40_000L, 60_000L, 60_000L), List(6) { backoff.delayAfter(0) })
    }

    @Test
    fun aServerThatClosesRightAwayMakesItWaitLonger() {
        val backoff = ReconnectBackoff()
        assertEquals(listOf(5_000L, 10_000L, 20_000L), List(3) { backoff.delayAfter(connectedForMs = 200) })
    }

    @Test
    fun aConnectionThatLastedStartsOver() {
        val backoff = ReconnectBackoff()
        repeat(5) { backoff.delayAfter(0) }
        assertEquals(5_000L, backoff.delayAfter(ReconnectBackoff.STABLE_CONNECTION_MS))
        assertEquals(10_000L, backoff.delayAfter(0))
    }
}
