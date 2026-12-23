package com.miunlock.app.data

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerClockTest {
    private val clock = ClockAnchor(epochNanos = 1_798_000_000_000_000_000L, elapsedNanos = 0, synchronized = true)

    /** Сервер, у которого часы расходятся с точным временем на [offsetMs]; путь туда и обратно слегка несимметричен. */
    private fun measure(offsetMs: Double, rttMs: Double, seed: Int): ClockGap {
        val random = Random(seed)
        var gap = ClockGap()
        var now = random.nextDouble(1_000.0)
        repeat(10) { index ->
            val phase = (clock.epochNanos / 1e6 + now).mod(1_000.0)
            now += (gap.nextPhaseMs(index) - rttMs / 2 - phase).mod(1_000.0)
            val there = rttMs / 2 + random.nextDouble(-8.0, 8.0)
            val serverMs = clock.epochNanos / 1e6 + now + there + offsetMs
            val received = now + rttMs + random.nextDouble(0.0, 8.0)
            gap = gap.narrow(
                ServerDate((now * 1e6).toLong(), (received * 1e6).toLong(), Math.floorDiv(serverMs.toLong(), 1_000L) * 1_000L),
                clock,
            )
            now = received + 20
        }
        return gap
    }

    @Test
    fun `реальное расхождение всегда внутри границ, а границы узкие`() {
        for (offset in listOf(-1_700.0, -400.0, 0.0, 250.0, 1_200.0)) for (seed in 1..40) {
            val gap = measure(offset, rttMs = 230.0, seed = seed)
            assertTrue("$offset: $gap", offset in gap.lowMs..gap.highMs)
            assertTrue("$offset: $gap", gap.widthMs < 150)
        }
    }

    @Test
    fun `точный сервер не сдвигает подачу`() {
        for (seed in 1..40) assertEquals(0, measure(0.0, 230.0, seed).shiftMs())
    }

    @Test
    fun `поправка никогда не ведёт заявку раньше полуночи сервера`() {
        for (seed in 1..40) {
            assertTrue(measure(500.0, 230.0, seed).shiftMs() in 350..500)
            assertTrue(measure(-500.0, 230.0, seed).shiftMs() in -600..-400)
        }
    }

    @Test
    fun `без ответов и с невероятной разницей поправки нет`() {
        assertEquals(0, ClockGap().shiftMs())
        assertEquals(0, ClockGap(9_000.0, 9_050.0).shiftMs())
        assertEquals(0, ClockGap(50.0, 40.0).shiftMs())
    }
}
