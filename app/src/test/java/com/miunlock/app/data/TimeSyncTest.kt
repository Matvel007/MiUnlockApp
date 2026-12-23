package com.miunlock.app.data

import java.nio.ByteBuffer
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeSyncTest {
    private val ms = 1_000_000L

    private fun packet(received: Instant, sent: Instant, mode: Int = 4, stratum: Int = 2): ByteArray {
        val buffer = ByteBuffer.allocate(48)
        buffer.put(0, ((3 shl 3) or mode).toByte())
        buffer.put(1, stratum.toByte())
        for ((at, time) in listOf(32 to received, 40 to sent)) {
            buffer.putInt(at, (time.epochSecond + 2_208_988_800L).toInt())
            buffer.putInt(at + 4, ((time.nano.toLong() shl 32) / 1_000_000_000L).toInt())
        }
        return buffer.array()
    }

    @Test
    fun `время в пути компенсируется`() {
        // Ушло на 1000 мс монотонных часов, вернулось на 1200; сервер думал 20 мс.
        val received = Instant.parse("2026-12-22T15:59:00Z")
        val sample = TimeSync.parseNtp(packet(received, received.plusMillis(20)), 1_000 * ms, 1_200 * ms)
        assertTrue(kotlin.math.abs(sample.rttNanos - 180 * ms) < 1_000)
        // На 1200-й мс у сервера: отправка ответа + 90 мс обратного пути.
        val anchor = ClockAnchor(1_200 * ms + sample.offsetNanos, 1_200 * ms, true)
        val error = anchor.nowNanos(1_200 * ms) - received.plusMillis(110).toEpochNanos()
        assertTrue("погрешность $error нс", kotlin.math.abs(error) < 1_000)
    }

    @Test
    fun `несинхронизированный сервер отбрасывается`() {
        val now = Instant.parse("2026-12-22T15:59:00Z")
        assertThrows(IllegalArgumentException::class.java) { TimeSync.parseNtp(packet(now, now, stratum = 0), 0, 1) }
        assertThrows(IllegalArgumentException::class.java) { TimeSync.parseNtp(packet(now, now, mode = 3), 0, 1) }
    }

    @Test
    fun `врущий сервер не сдвигает итог`() {
        val samples = listOf(
            NtpSample(offsetNanos = 9_999 * ms, rttNanos = 1),
            NtpSample(offsetNanos = 101 * ms, rttNanos = 20),
            NtpSample(offsetNanos = 100 * ms, rttNanos = 30),
        )
        assertEquals(101 * ms, TimeSync.pickOffset(samples))
        assertNull(TimeSync.pickOffset(emptyList()))
    }

    @Test
    fun `остаток считается от монотонных часов`() {
        val start = Instant.parse("2026-12-22T15:59:00Z")
        val anchor = ClockAnchor(start.toEpochNanos(), 500 * ms, true)
        assertEquals(59_000 * ms, anchor.nanosUntil(start.plusSeconds(60), elapsed = 1_500 * ms))
    }
}
