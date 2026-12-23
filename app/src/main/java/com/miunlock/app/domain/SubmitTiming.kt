package com.miunlock.app.domain

import java.time.Instant
import java.time.ZoneId

/** Расчёт момента отправки. Без Android и сети, чтобы проверялось тестами. */
object SubmitTiming {
    val BEIJING: ZoneId = ZoneId.of("Asia/Shanghai")

    /**
     * Ближайшая полночь по Пекину. [previous] — уже использованная: сразу после
     * отправки точные часы могут ещё показывать прошлые сутки.
     */
    fun nextMidnight(now: Instant, previous: Instant? = null): Instant {
        var day = now.atZone(BEIJING).toLocalDate().plusDays(1)
        while (previous != null && !day.atStartOfDay(BEIJING).toInstant().isAfter(previous)) {
            day = day.plusDays(1)
        }
        return day.atStartOfDay(BEIJING).toInstant()
    }
}
