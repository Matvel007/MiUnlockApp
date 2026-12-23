package com.miunlock.app.domain

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class SubmitTimingTest {
    @Test
    fun `полночь считается по Пекину`() {
        assertEquals(
            Instant.parse("2026-12-22T16:00:00Z"),
            SubmitTiming.nextMidnight(Instant.parse("2026-12-22T15:59:59.900Z")),
        )
        assertEquals(
            Instant.parse("2026-12-23T16:00:00Z"),
            SubmitTiming.nextMidnight(Instant.parse("2026-12-22T16:00:00Z")),
        )
    }

    @Test
    fun `использованная полночь второй раз не выбирается`() {
        val used = Instant.parse("2026-12-22T16:00:00Z")
        assertEquals(
            Instant.parse("2026-12-23T16:00:00Z"),
            SubmitTiming.nextMidnight(used.minusMillis(5), previous = used),
        )
    }
}
