package com.miunlock.app.data

import android.os.SystemClock
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * Точное время, привязанное к монотонным часам: перевод системных часов
 * во время ожидания на него не влияет.
 */
data class ClockAnchor(
    val epochNanos: Long,
    val elapsedNanos: Long,
    /** false — ни один NTP-сервер не ответил, взяты часы телефона. */
    val synchronized: Boolean,
) {
    fun nowNanos(elapsed: Long = SystemClock.elapsedRealtimeNanos()): Long =
        epochNanos + (elapsed - elapsedNanos)

    fun now(elapsed: Long = SystemClock.elapsedRealtimeNanos()): Instant = nowNanos(elapsed).toInstant()

    fun nanosUntil(target: Instant, elapsed: Long = SystemClock.elapsedRealtimeNanos()): Long =
        target.toEpochNanos() - nowNanos(elapsed)
}

internal fun Instant.toEpochNanos(): Long = epochSecond * 1_000_000_000L + nano

private fun Long.toInstant(): Instant =
    Instant.ofEpochSecond(Math.floorDiv(this, 1_000_000_000L), Math.floorMod(this, 1_000_000_000L))

/** Один ответ NTP: сдвиг «эпоха минус монотонные часы» и время в пути. */
internal data class NtpSample(val offsetNanos: Long, val rttNanos: Long)

open class TimeSync {

    /** Опрашивает серверы параллельно; при полном отсутствии сети — часы телефона. */
    open suspend fun sync(): ClockAnchor = withContext(Dispatchers.IO) {
        val samples = coroutineScope {
            SERVERS.map { host ->
                async {
                    runCatching { query(host) }
                        .onFailure { DebugLog.trace(LogTag.API, "NTP $host: ${it.message}") }
                        .getOrNull()
                }
            }.awaitAll().filterNotNull()
        }
        val elapsed = SystemClock.elapsedRealtimeNanos()
        val offset = pickOffset(samples)
        if (offset == null) {
            DebugLog.warn(LogTag.API, "NTP недоступен — использую часы телефона, точность не гарантирована")
            return@withContext ClockAnchor(Instant.now().toEpochNanos(), elapsed, synchronized = false)
        }
        val anchor = ClockAnchor(elapsed + offset, elapsed, synchronized = true)
        DebugLog.add(
            "NTP: ответили ${samples.size}/${SERVERS.size}, лучший RTT " +
                "${samples.minOf { it.rttNanos } / 1_000_000} мс, часы телефона расходятся на " +
                "${(Instant.now().toEpochNanos() - anchor.nowNanos()) / 1_000_000} мс",
        )
        anchor
    }

    /** Текущее точное время: часы устройства, поправленные по NTP, если он ответил. */
    open suspend fun synchronizedNow(): Instant = sync().now()

    private fun query(host: String): NtpSample {
        val packet = ByteArray(PACKET_SIZE)
        packet[0] = 0x1B // LI=0, VN=3, Mode=3 (клиент)
        DatagramSocket().use { socket ->
            socket.soTimeout = TIMEOUT_MS
            // DNS — до отсечки времени, иначе он попал бы в RTT.
            val address = InetAddress.getByName(host)
            socket.connect(address, NTP_PORT)
            val sent = SystemClock.elapsedRealtimeNanos()
            socket.send(DatagramPacket(packet, packet.size))
            val reply = DatagramPacket(packet, packet.size)
            socket.receive(reply)
            val received = SystemClock.elapsedRealtimeNanos()
            require(reply.length >= PACKET_SIZE) { "короткий ответ: ${reply.length} байт" }
            return parseNtp(packet, sent, received)
        }
    }

    internal companion object {
        private val SERVERS = listOf(
            "time.google.com",
            "time.cloudflare.com",
            "ntp1.aliyun.com",
            "pool.ntp.org",
        )
        private const val PACKET_SIZE = 48
        private const val NTP_PORT = 123
        private const val TIMEOUT_MS = 3_000
        private const val NTP_TO_UNIX_SECONDS = 2_208_988_800L

        /**
         * Сдвиг по четырём отметкам времени. Ответ сервера к моменту получения
         * уже устарел на половину пути — это и компенсируется.
         */
        fun parseNtp(packet: ByteArray, sentElapsed: Long, receivedElapsed: Long): NtpSample {
            val mode = packet[0].toInt() and 0x07
            val leap = (packet[0].toInt() shr 6) and 0x03
            val stratum = packet[1].toInt() and 0xff
            require(mode == 4 || mode == 5) { "не ответ сервера (mode=$mode)" }
            require(leap != 3 && stratum in 1..15) { "сервер не синхронизирован (stratum=$stratum)" }
            val serverReceived = timestamp(packet, 32)
            val serverSent = timestamp(packet, 40)
            val rtt = ((receivedElapsed - sentElapsed) - (serverSent - serverReceived)).coerceAtLeast(0)
            val offset = ((serverReceived - sentElapsed) + (serverSent - receivedElapsed)) / 2
            return NtpSample(offset, rtt)
        }

        /** Медиана по самым быстрым ответам: один врущий сервер итог не сдвинет. */
        fun pickOffset(samples: List<NtpSample>): Long? {
            val best = samples.sortedBy { it.rttNanos }.take(3).map { it.offsetNanos }.sorted()
            return when (best.size) {
                0 -> null
                // Из двух медианы не выбрать — берём ответ с меньшим RTT.
                2 -> samples.minBy { it.rttNanos }.offsetNanos
                else -> best[best.size / 2]
            }
        }

        private fun timestamp(bytes: ByteArray, at: Int): Long {
            val seconds = unsignedInt(bytes, at)
            require(seconds > 0) { "пустая отметка времени" }
            val fraction = unsignedInt(bytes, at + 4)
            return (seconds - NTP_TO_UNIX_SECONDS) * 1_000_000_000L + ((fraction * 1_000_000_000L) ushr 32)
        }

        private fun unsignedInt(bytes: ByteArray, offset: Int): Long =
            ((bytes[offset].toLong() and 0xff) shl 24) or
                ((bytes[offset + 1].toLong() and 0xff) shl 16) or
                ((bytes[offset + 2].toLong() and 0xff) shl 8) or
                (bytes[offset + 3].toLong() and 0xff)
    }
}
