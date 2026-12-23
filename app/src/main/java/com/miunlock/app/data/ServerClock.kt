package com.miunlock.app.data

import com.miunlock.app.domain.ProxySettings
import kotlinx.coroutines.delay

/** Ответ сервера с датой: отправлено и получено по монотонным часам, время — до секунды. */
data class ServerDate(val sentElapsed: Long, val receivedElapsed: Long, val dateMs: Long)

/**
 * Границы, в которых лежит разница «часы Xiaomi минус точное время», в миллисекундах.
 *
 * Квоту открывает именно часы Xiaomi, а не NTP. Заголовок `Date` округлён до
 * секунды, но каждый ответ сужает границы: если попадать запросами в момент
 * смены секунды, за несколько замеров остаётся погрешность в десятки миллисекунд.
 */
data class ClockGap(val lowMs: Double = -UNKNOWN_MS, val highMs: Double = UNKNOWN_MS) {
    val widthMs: Double get() = highMs - lowMs
    private val isKnown get() = lowMs > -UNKNOWN_MS && highMs < UNKNOWN_MS && widthMs >= 0

    fun narrow(sample: ServerDate, clock: ClockAnchor): ClockGap {
        val sent = clock.nowNanos(sample.sentElapsed) / 1e6
        val received = clock.nowNanos(sample.receivedElapsed) / 1e6
        val middle = (sent + received) / 2
        // Сервер ставит дату где-то между отправкой и ответом, вероятнее всего посередине.
        val slack = (received - sent) / 8 + JITTER_MS
        return ClockGap(
            lowMs = maxOf(lowMs, sample.dateMs - middle - slack),
            highMs = minOf(highMs, sample.dateMs + 1_000 - middle + slack),
        )
    }

    /** Какую часть секунды по точному времени должны показывать часы, когда запрос дойдёт до сервера. */
    fun nextPhaseMs(index: Int): Double =
        if (isKnown && widthMs < 1_000) (-(lowMs + highMs) / 2).mod(1_000.0) else (index * 250.0).mod(1_000.0)

    /**
     * На сколько сдвинуть подачу. Ноль, если расхождение не доказано. Когда
     * сервер спешит, берём наименьшую доказанную разницу: прийти на десятки
     * миллисекунд позже безопаснее, чем попасть во вчерашнюю квоту.
     */
    fun shiftMs(): Int = when {
        !isKnown || widthMs > TRUSTED_WIDTH_MS -> 0
        lowMs > 0 -> lowMs.toInt()
        highMs < 0 -> ((lowMs + highMs) / 2).toInt()
        else -> 0
    }.let { if (it in -MAX_SHIFT_MS..MAX_SHIFT_MS) it else 0 }

    companion object {
        private const val UNKNOWN_MS = 1e15
        private const val JITTER_MS = 15.0
        private const val TRUSTED_WIDTH_MS = 300.0
        private const val MAX_SHIFT_MS = 3_000
    }
}

class ServerClock(private val api: XiaomiApi) {
    /** Читает только дату из ответов; заявки не трогает. */
    suspend fun measure(clock: ClockAnchor, proxy: ProxySettings): ClockGap {
        var gap = ClockGap()
        var bestRttMs = Double.MAX_VALUE
        // Первый запрос только открывает соединение.
        api.serverDate(proxy, OPEN_TIMEOUT_MS) ?: return gap
        repeat(SAMPLES) { index ->
            val oneWay = if (bestRttMs == Double.MAX_VALUE) 100.0 else bestRttMs / 2
            val phase = (clock.nowNanos() / 1e6).mod(1_000.0)
            delay((gap.nextPhaseMs(index) - oneWay - phase).mod(1_000.0).toLong())
            val sample = api.serverDate(proxy, SAMPLE_TIMEOUT_MS) ?: return@repeat
            bestRttMs = minOf(bestRttMs, (sample.receivedElapsed - sample.sentElapsed) / 1e6)
            gap = gap.narrow(sample, clock)
        }
        DebugLog.add(
            "Часы Xiaomi: разница с точным временем от ${gap.lowMs.toLong()} до ${gap.highMs.toLong()} мс, " +
                "поправка ${gap.shiftMs()} мс",
        )
        return gap
    }

    private companion object {
        const val SAMPLES = 10
        const val OPEN_TIMEOUT_MS = 4_000L
        const val SAMPLE_TIMEOUT_MS = 1_500L
    }
}
