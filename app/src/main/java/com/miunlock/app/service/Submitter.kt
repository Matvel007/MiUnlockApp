package com.miunlock.app.service

import android.os.Process
import com.miunlock.app.data.DebugLog
import com.miunlock.app.data.LogTag
import com.miunlock.app.data.XiaomiApi
import com.miunlock.app.domain.ApplyResult
import com.miunlock.app.domain.Credentials
import com.miunlock.app.domain.ProxySettings
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call

/** Отправляет заявку ровно в рассчитанный момент. */
internal class Submitter(private val api: XiaomiApi, private val retryForMs: Long = RETRY_FOR_MS) {
    /**
     * Точная отправка по прогретому соединению.
     *
     * Xiaomi рассматривает только первую заявку аккаунта, поэтому залп шансов
     * не добавляет, а лишние запросы рискуют блокировкой. Вторая идёт другим
     * соединением и только тогда, когда первая упала или ответ не пришёл вовремя.
     */
    suspend fun send(
        credentials: Credentials,
        proxy: ProxySettings,
        backupAfterMs: Int,
        leftNanos: () -> Long,
    ): ApplyResult = coroutineScope {
        val primary = api.prepareApply(credentials, proxy)
        val spare = api.prepareApply(credentials, proxy, XiaomiApi.BACKUP_LANE)
        delay((leftNanos() / 1_000_000 - FINAL_SPIN_MS).coerceAtLeast(0))
        val first = async(Dispatchers.IO) { fire(primary, leftNanos) }
        val patience = (leftNanos() / 1_000_000).coerceAtLeast(0) + backupAfterMs
        withTimeoutOrNull(patience) { first.await() }?.getOrNull()?.let { return@coroutineScope it }

        DebugLog.warn(LogTag.API, "основная заявка без ответа — отправляю запасным соединением")
        val second = async(Dispatchers.IO) { runCatching { api.executeApply(spare) } }
        val backup = second.await().onFailure(::logLost).getOrNull()
        if (backup != null) {
            // Разрешение уже есть — на зависшее соединение не ждём.
            if (backup.successful) primary.cancel()
            return@coroutineScope ApplyResult.best(listOfNotNull(first.await().getOrNull(), backup)) ?: backup
        }
        retryBeside(first, primary, spare)
    }

    /**
     * Запасная не дошла, а основная могла и зависнуть: её тайм-аут длится дольше,
     * чем живёт квота, поэтому повторяем, не дожидаясь его.
     */
    private suspend fun retryBeside(first: Deferred<Result<ApplyResult>>, primary: Call, spare: Call): ApplyResult = coroutineScope {
        val running = AtomicReference<Call>()
        val retry = async { runCatching { retrySend(spare, primary, running = running) } }
        val answered = select {
            first.onAwait { it.onFailure(::logLost).getOrNull() }
            retry.onAwait { null }
        }
        if (answered != null) {
            retry.cancel()
            running.get()?.cancel()
            return@coroutineScope answered
        }
        val result = retry.await()
        // «Подождите» на повтор означает, что рассматривают именно основную: приговор придёт по ней.
        if (result.getOrNull()?.needsStateCheck != true) primary.cancel()
        ApplyResult.best(listOfNotNull(first.await().getOrNull(), result.getOrNull())) ?: result.getOrThrow()
    }

    private fun logLost(error: Throwable) = DebugLog.warn(LogTag.API, "заявка не дошла: ${error.message}")

    private fun fire(call: Call, leftNanos: () -> Long): Result<ApplyResult> {
        val priority = Process.getThreadPriority(Process.myTid())
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
        return try {
            // Планировщик будит с погрешностью в миллисекунды — конец ждём активно.
            while (true) {
                val left = leftNanos()
                if (left <= 0) break
                if (left > 5_000_000) Thread.sleep(1)
            }
            val lateMicros = -leftNanos() / 1_000
            runCatching { api.executeApply(call) }
                .onSuccess { DebugLog.add("Заявка отправлена с отклонением $lateMicros мкс от расчёта") }
        } finally {
            Process.setThreadPriority(priority)
        }
    }

    /** Ещё одна заявка той же ночи: предыдущую Xiaomi не рассмотрела. */
    suspend fun resend(credentials: Credentials, proxy: ProxySettings): ApplyResult =
        retrySend(api.prepareApply(credentials, proxy))

    /**
     * Оба соединения упали: ответа нет, поэтому повторяем, пока квота не разошлась.
     * Паузы растут: короткий сбой сети не стоит заявки, а перегруженный сервер
     * не получает шквала запросов.
     */
    private suspend fun retrySend(vararg calls: Call, running: AtomicReference<Call> = AtomicReference()): ApplyResult {
        val started = System.nanoTime()
        var pause = FIRST_PAUSE_MS
        var index = 0
        while (true) {
            delay(pause)
            // Соединения чередуются: одно из них может быть мёртвым.
            val call = calls[index++ % calls.size].clone().also(running::set)
            val attempt = withContext(Dispatchers.IO) { runCatching { api.executeApply(call) } }
            attempt.onSuccess { return it }
            val error = attempt.exceptionOrNull() ?: IllegalStateException("Сетевая ошибка")
            DebugLog.warn(LogTag.API, "повтор не удался: ${error.message}")
            if ((System.nanoTime() - started) / 1_000_000 > retryForMs) throw error
            pause = (pause * 2).coerceAtMost(MAX_PAUSE_MS)
        }
    }

    private companion object {
        const val FINAL_SPIN_MS = 40L
        const val FIRST_PAUSE_MS = 150L
        const val MAX_PAUSE_MS = 5_000L
        const val RETRY_FOR_MS = 60_000L
    }
}
