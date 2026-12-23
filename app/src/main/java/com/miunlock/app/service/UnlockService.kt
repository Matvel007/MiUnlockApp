package com.miunlock.app.service

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.miunlock.app.MainActivity
import com.miunlock.app.MiUnlockApp
import com.miunlock.app.R
import com.miunlock.app.data.AuthDump
import com.miunlock.app.data.ClockAnchor
import com.miunlock.app.data.DebugLog
import com.miunlock.app.data.LogTag
import com.miunlock.app.data.NetworkConditions
import com.miunlock.app.data.ServerClock
import com.miunlock.app.data.XiaomiApi
import com.miunlock.app.domain.ApplyResult
import com.miunlock.app.domain.FollowUp
import com.miunlock.app.domain.RunPhase
import com.miunlock.app.domain.ServiceSnapshot
import com.miunlock.app.domain.SubmitTiming
import com.miunlock.app.domain.TimingFormula
import com.miunlock.app.domain.UserSettings
import com.miunlock.app.domain.defaultLanguage
import com.miunlock.app.ui.pickLang
import com.miunlock.app.ui.Ukrainian
import com.miunlock.app.unlock.AccountStatus
import com.miunlock.app.unlock.AccountStatusChecker
import com.miunlock.app.unlock.UnlockApi
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class UnlockService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val container get() = (application as MiUnlockApp).container
    private var runJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var vibrationEnabled: Boolean = true
    private var statusNotificationsEnabled: Boolean = true
    private var language: String = defaultLanguage()
    private var resultShown = false
    private var lastObstacle: String? = null
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return when (intent?.action) {
            ACTION_STOP -> {
                stopWork("Остановлено пользователем")
                START_NOT_STICKY
            }
            ACTION_CHECK -> {
                if (runJob?.isActive != true) startWork(checkOnly = true)
                // A manual check must never restart later as a scheduled submission.
                START_NOT_STICKY
            }
            else -> {
                if (runJob?.isActive != true) startWork()
                START_STICKY
            }
        }
    }

    private fun startWork(checkOnly: Boolean = false) {
        resultShown = false
        startForeground(STATUS_NOTIFICATION_ID, statusNotification("Подготовка…"))
        runJob = scope.launch {
            try {
                if (!checkOnly) container.settingsStore.markRunning(true)
                acquireWakeLock()
                runCycle(checkOnly)
            } catch (_: CancellationException) {
                DebugLog.add("Фоновая задача отменена")
            } catch (t: Throwable) {
                val msg = "Ошибка: ${t.message ?: "неизвестная"}"
                DebugLog.add("Ошибка фоновой задачи: ${t::class.simpleName ?: "неизвестная"}")
                publish(RunPhase.ERROR, msg)
                showResult(false, msg)
            } finally {
                if (!resultShown) notifications.cancel(STATUS_INDICATOR_NOTIFICATION_ID)
                releaseWakeLock()
                if (!checkOnly) withContext(NonCancellable) {
                    container.settingsStore.markRunning(false)
                }
                runJob = null
                stopForeground(STOP_FOREGROUND_DETACH)
                stopSelf()
            }
        }
    }

    private suspend fun runCycle(checkOnly: Boolean) {
        val settings = container.settingsStore.current()
        vibrationEnabled = settings.vibration
        statusNotificationsEnabled = settings.statusNotifications
        language = settings.language
        val hasToken = container.unlockStore.deviceToken() != null &&
            container.unlockStore.session().isValid
        require(settings.credentials.isValid || hasToken) { "Укажите serviceToken и deviceId" }

        publish(RunPhase.CHECKING, "Проверяю состояние аккаунта…")
        val status = accountStatus(settings)
        val statusMessage = status.message
        if (checkOnly) {
            publish(if (status.granted) RunPhase.SUCCESS else RunPhase.IDLE, statusMessage)
            showResult(status.granted, statusMessage)
            return
        }
        if (status.granted) {
            publish(RunPhase.SUCCESS, statusMessage)
            showResult(true, statusMessage)
            return
        }
        // Сервер прямо отказал (блокировка, аккаунт младше 30 дней): заявка только добавит срок.
        if (!status.canApply && !status.failed) {
            publish(RunPhase.ERROR, statusMessage)
            showResult(false, statusMessage)
            return
        }

        // Время: NTP с подстраховкой часами телефона, затем поправка на часы Xiaomi.
        var clock = container.timeSync.sync()
        val midnight = SubmitTiming.nextMidnight(clock.now())
        var delayMs = settings.delayMs
        val conditions = NetworkConditions.read(this, settings.proxy)
        DebugLog.add("Сеть перед подачей: $conditions")
        val obstacle = obstacle(status, conditions)
        // Уведомление со звуком: до полуночи ещё есть время всё исправить.
        if (obstacle != null && obstacle != lastObstacle) showResult(false, obstacle, final = false)
        lastObstacle = obstacle

        // Авто-режим: смещение считается здесь, при запуске подачи, а не только
        // кнопкой «Проверить». Если до полуночи меньше двух минут — не рискуем.
        if (settings.autoAdvance) {
            val left = clock.nanosUntil(midnight) / 1_000_000
            if (left > AUTO_MIN_LEAD_MS) {
                val measured = measureAutoDelay(settings, AUTO_PING_TIMEOUT_MS)
                if (measured != null) {
                    delayMs = measured
                    DebugLog.add("Смещение: $delayMs мс (${formulaLabel(settings.timingFormula)})")
                    val latest = container.settingsStore.current()
                    container.settingsStore.save(latest.copy(delayMs = delayMs))
                } else {
                    DebugLog.add("Авто-смещение не посчитано — беру сохранённое $delayMs мс")
                }
            } else {
                DebugLog.add("До полуночи меньше ${AUTO_MIN_LEAD_MS / 1000} с — беру сохранённое смещение $delayMs мс")
            }
        }
        publish(RunPhase.WAITING, obstacle ?: "Ожидаю окно подачи", midnight)

        waitUntil(clock, midnight.minusSeconds(RESYNC_SECONDS), midnight)

        // Кварц телефона за часы ожидания уходит на сотни миллисекунд — уточняем время перед отправкой.
        val resync = scope.async { container.timeSync.sync() }
        val fresh = withTimeoutOrNull(RESYNC_TIMEOUT_MS) { resync.await() }
        if (fresh != null && (fresh.synchronized || !clock.synchronized)) clock = fresh

        // Квоту открывает именно часами Xiaomi, поэтому сверяемся с его заголовком Date.
        // Замер не удался — работаем по своему точному времени, как раньше.
        var serverShift = 0
        if (clock.synchronized && clock.nanosUntil(midnight) > SERVER_CLOCK_SECONDS * NANOS_IN_SECOND) {
            serverShift = withTimeoutOrNull(SERVER_CLOCK_TIMEOUT_MS) {
                ServerClock(container.api).measure(clock, settings.proxy).shiftMs()
            } ?: 0
        }

        // Уточняем авто-смещение перед самой подачей: сеть за время ожидания могла смениться.
        if (settings.autoAdvance) {
            val left = clock.nanosUntil(midnight) / 1_000_000
            if (left > WARM_SECONDS * 1_000 + AUTO_REFRESH_LEAD_MS) {
                val measured = measureAutoDelay(settings, AUTO_REFRESH_PING_TIMEOUT_MS)
                if (measured != null) {
                    delayMs = measured
                    DebugLog.add("Смещение: $delayMs мс (${formulaLabel(settings.timingFormula)})")
                }
            }
        }

        waitUntil(clock, midnight.minusSeconds(WARM_SECONDS).minusMillis(delayMs.toLong()), midnight)

        publish(RunPhase.WARMING, "Прогреваю соединение…", midnight)
        // Запасное соединение прогревается отдельно: основное может зависнуть.
        val backup = scope.async {
            container.api.warmUp(settings.proxy, samples = 1, timeoutMs = 3_000, lane = XiaomiApi.BACKUP_LANE)
        }
        val rtt = container.api.warmUp(settings.proxy, timeoutMs = 1_200)
        withTimeoutOrNull(1_000) { backup.await() }
        // Наша задержка (advance) — авто или ручная; к ней добавляется поправка часов Xiaomi.
        val advance = delayMs + serverShift
        val target = midnight.minusMillis(advance.toLong())
        DebugLog.add(
            "Смещение: $advance мс (задержка $delayMs мс, поправка часов Xiaomi $serverShift мс, " +
                "RTT ${rtt ?: "?"} мс)",
        )
        // Человек мог войти заново уже после последней проверки — данные берём свежие.
        val credentials = container.settingsStore.current().credentials
        // Всё видимое — заранее: между расчётным моментом и запросом не должно
        // быть ни уведомлений, ни журнала.
        publish(RunPhase.SENDING, "Отправляю заявку…", target)

        val first = delivered {
            Submitter(container.api).send(credentials, settings.proxy, (rtt ?: DEFAULT_RTT_MS) + BACKUP_MARGIN_MS) {
                clock.nanosUntil(target)
            }
        }
        val result = followUp(resendQuickly(first, midnight, target), target)
        val phase = if (result.successful) RunPhase.SUCCESS else RunPhase.ERROR
        // Коды 2 и 3 — «повторите позже»/«лимит»: это не отказ, разрешение
        // на сервере могло быть выдано, поэтому показываем окно с подсказкой.
        val retryLater = !result.successful && result.code in RETRY_LATER_CODES
        publish(phase, result.message, target, result.serverTime, retryLater = retryLater)
        showResult(result.successful, result.message, result)
    }

    private suspend fun measureAutoDelay(settings: UserSettings, pingTimeoutMs: Long): Int? = try {
        container.api.measureDelay(settings.proxy, settings.timingFormula, pingTimeoutMs).recommendedDelayMs
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        DebugLog.warn(LogTag.API, "авто-смещение: ${e.message}")
        null
    }

    private fun formulaLabel(formula: TimingFormula): String = when (formula) {
        TimingFormula.NEW -> "быстрый RTT / 2 − запас"
        TimingFormula.LEGACY -> "быстрая половина RTT / 2 + запас"
    }

    /** Что помешает подаче и что человек может исправить; null — всё в порядке. */
    private fun obstacle(status: AccountStatus, conditions: NetworkConditions): String? = when {
        conditions.offline -> "Нет интернета. Включите сеть до отправки."
        conditions.vpn || conditions.privateDns ->
            "Отключите VPN и приватный DNS до отправки: через них Xiaomi может отклонить заявку."
        status.failed -> "Статус аккаунта не проверен: ${status.message}"
        else -> null
    }

    /** Ждёт момент по точным монотонным часам; отменяется вместе с задачей. */
    private suspend fun waitUntil(clock: ClockAnchor, moment: Instant, midnight: Instant) {
        while (true) {
            val leftMs = clock.nanosUntil(moment) / 1_000_000
            if (leftMs <= 0) return
            val toMidnightMs = clock.nanosUntil(midnight) / 1_000_000
            updateForeground("До отправки: ${formatCountdown(toMidnightMs)}")
            delay(minOf(leftMs, if (toMidnightMs > FOREGROUND_STEP_MS) 1_000L else 50L))
        }
    }

    /** Заявка, которая не дошла, — тоже результат: дальше решают проверка статуса и повтор. */
    private suspend fun delivered(send: suspend () -> ApplyResult): ApplyResult = try {
        send()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        DebugLog.error(LogTag.API, "заявку не удалось отправить: ${e.message}")
        ApplyResult(CODE_NOT_SENT, "Сетевая ошибка", needsStateCheck = true, followUp = FollowUp.AT_ONCE)
    }

    /**
     * Повтор без проверки статуса, когда причина ясна из самого ответа: квота
     * расходится за секунды, а проверка статуса забирает несколько секунд.
     */
    private suspend fun resendQuickly(first: ApplyResult, midnight: Instant, target: Instant): ApplyResult {
        var result = first
        while (result.code == CODE_LIMIT) {
            val serverTime = result.serverTime ?: return result
            // «Лимит» до полуночи по времени Xiaomi — это вчерашняя квота: сегодняшняя вот-вот откроется.
            if (!serverTime.isBefore(midnight)) return result
            // Время сервера округлено до секунды вниз; далёкое отклонение — не повод ждать.
            val left = Duration.between(serverTime, midnight).toMillis() - 1_000
            if (left > MAX_EARLY_MS) return result
            delay(left.coerceAtLeast(0))
            DebugLog.add("Лимит до полуночи по времени сервера. Отправляю заявку ещё раз")
            publish(RunPhase.SENDING, "Отправляю заявку…", target)
            val current = container.settingsStore.current()
            result = delivered { Submitter(container.api).resend(current.credentials, current.proxy) }
        }
        return result
    }

    /**
     * Уточняет ответ по фактическому статусу аккаунта. Если заявку не
     * рассмотрели (сбой, сессия, ответ без приговора), а статус говорит
     * «можно подавать», отправляет ещё раз — не больше [MAX_RESENDS] раз.
     */
    private suspend fun followUp(first: ApplyResult, target: Instant): ApplyResult {
        var result = first
        var resends = 0
        while (!result.successful) {
            val again = result.followUp != FollowUp.NONE && resends < MAX_RESENDS
            DebugLog.add("Ответ Xiaomi: ${result.message}. Проверяю фактический статус аккаунта...")
            publish(RunPhase.CHECKING, "Проверяю фактический статус аккаунта…", target)
            delay(CONFIRM_DELAY_MS)
            var after = statusAfterSend()
            // Ответа без приговора сразу не бывает: сервер говорит «подождите», пока рассматривает заявку.
            if (after?.granted != true && again && result.followUp == FollowUp.AFTER_PAUSE) {
                publish(RunPhase.CHECKING, "Ответа ещё нет. Через минуту проверю снова…", target)
                delay(RESEND_PAUSE_MS)
                after = statusAfterSend()
            }
            if (after == null) return result
            if (after.granted) {
                DebugLog.add("Контрольная проверка: разрешение есть (источник ${after.source})")
                return ApplyResult(
                    code = 1,
                    message = "Доступ успешно получен! (Xiaomi вернул ответ о лимите, но доступ активирован)",
                    serverTime = result.serverTime,
                    successful = true,
                )
            }
            DebugLog.add("Контрольная проверка: разрешения нет (${after.message})")
            if (!again || !after.canApply) {
                // Xiaomi не подтвердил заявку — показываем фактический
                // статус аккаунта, а не своё предположение о причине.
                return if (result.needsStateCheck) result.copy(message = "Xiaomi не подтвердил заявку. ${after.message}") else result
            }
            resends++
            DebugLog.add("Заявку не рассмотрели — отправляю ещё раз ($resends/$MAX_RESENDS)")
            publish(RunPhase.SENDING, "Отправляю заявку…", target)
            // Проверка могла продлить сессию, поэтому учётные данные берём свежие.
            val current = container.settingsStore.current()
            result = delivered { Submitter(container.api).resend(current.credentials, current.proxy) }
        }
        return result
    }

    /** Xiaomi часто отвечает «лимит», когда разрешение уже выдано; null — проверить не удалось. */
    private suspend fun statusAfterSend(): AccountStatus? = try {
        accountStatus(container.settingsStore.current())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        DebugLog.warn(LogTag.API, "контрольная проверка не удалась: ${e.message}")
        null
    }

    /**
     * Статус аккаунта по приоритету источников: сначала unlock-сервер по
     * сохранённому токену (он же называет часы), затем Mi Community.
     */
    private suspend fun accountStatus(settings: UserSettings): AccountStatus {
        val stored = container.unlockStore.session()
        // Перед запросом обновляем cookies: токен живёт около часа, и с
        // истёкшим сервер отвечает 401.
        val session = if (stored.isValid) {
            container.sessionRefresher.refresh(stored)
        } else {
            stored
        }
        val saved = container.unlockStore.deviceToken()
        // Токен от другого аккаунта даст ответ про чужое устройство.
        val usable = if (saved != null && saved.uid.isNotBlank() && session.isValid &&
            saved.uid != session.userId
        ) {
            DebugLog.add("токен от uid ${saved.uid}, сессия ${session.userId} — беру Mi Community")
            null
        } else {
            saved
        }
        if (session.isValid && usable != null) {
            DebugLog.setAuthDump(AuthDump.forUnlock(session, usable, container.unlockStore.proxy()))
        }
        val checker = AccountStatusChecker.create(container.api, UnlockApi(container.unlockStore.proxy()))
        return retryNetwork {
            checker.check(settings.credentials, settings.proxy, session, usable)
        }
    }

    private suspend fun <T> retryNetwork(block: suspend () -> T): T {
        var attempt = 0
        var last: Throwable? = null
        while (attempt < 6) {
            attempt++
            try {
                return block()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                last = t
                publish(RunPhase.CHECKING, "Сетевая попытка $attempt/6…", attempt = attempt)
                delay((attempt * 1_000L).coerceAtMost(5_000L))
            }
        }
        throw last ?: IllegalStateException("Сетевая ошибка")
    }

    private fun publish(
        phase: RunPhase,
        message: String,
        target: Instant? = snapshot.value.target,
        serverTime: Instant? = snapshot.value.lastServerTime,
        attempt: Int = snapshot.value.attempt,
        retryLater: Boolean = false,
    ) {
        _snapshot.value = ServiceSnapshot(phase, message, target, serverTime, Instant.now(), attempt, retryLater)
        DebugLog.add("Сервис: ${phase.name} - $message")
        updateForeground(message)
    }

    private fun stopWork(message: String) {
        publish(RunPhase.STOPPED, message)
        runJob?.cancel() ?: scope.launch {
            withContext(NonCancellable) { container.settingsStore.markRunning(false) }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun statusNotification(text: String) = NotificationCompat.Builder(this, STATUS_CHANNEL)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(if (statusNotificationsEnabled) t("Mi Unlock работает", "Mi Unlock is running", "Mi Unlock 正在运行") else "Mi Unlock")
        .setContentText(if (statusNotificationsEnabled) notificationMessage(text) else t("Фоновая задача активна", "Background task is active", "后台任务运行中"))
        .setOnlyAlertOnce(true)
        .setOngoing(true)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setContentIntent(openAppIntent())
        .apply {
            if (statusNotificationsEnabled) addAction(0, t("Остановить", "Stop", "停止"), stopIntent())
        }
        .build()

    private fun updateForeground(text: String) {
        notifications.notify(STATUS_NOTIFICATION_ID, statusNotification(text))
        if (statusNotificationsEnabled) {
            notifications.notify(STATUS_INDICATOR_NOTIFICATION_ID, statusIndicatorNotification(text))
        } else {
            notifications.cancel(STATUS_INDICATOR_NOTIFICATION_ID)
        }
    }

    private fun statusIndicatorNotification(text: String) = NotificationCompat.Builder(this, STATUS_INDICATOR_CHANNEL)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(t("MiUnlockApp — ожидание запроса", "MiUnlockApp — waiting to send", "MiUnlockApp — 等待发送申请"))
        .setContentText(notificationMessage(text))
        .setOnlyAlertOnce(true)
        .setSilent(true)
        // MIUI filters ongoing notifications from its shade, so this visible copy must stay regular.
        .setAutoCancel(false)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setContentIntent(openAppIntent())
        .addAction(0, t("Остановить", "Stop", "停止"), stopIntent())
        .build()

    private fun showResult(success: Boolean, message: String, result: ApplyResult? = null, final: Boolean = true) {
        if (final) resultShown = true
        val server = result?.serverTime?.atZone(ZoneId.of("Asia/Shanghai"))
            ?.format(DateTimeFormatter.ofPattern("HH:mm:ss"))
        val detail = if (server == null) notificationMessage(message) else "${notificationMessage(message)} · ${t("сервер", "server", "服务器时间")}: $server GMT+8"
        val notification = NotificationCompat.Builder(this, RESULT_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (success) t("Готово — заявка принята", "Done — application accepted", "完成 — 申请已通过") else t("Результат заявки", "Application result", "申请结果"))
            .setContentText(detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        notifications.notify(
            if (statusNotificationsEnabled) STATUS_NOTIFICATION_ID else RESULT_NOTIFICATION_ID,
            notification,
        )
        if (statusNotificationsEnabled) notifications.notify(STATUS_INDICATOR_NOTIFICATION_ID, notification)
        if (vibrationEnabled) {
            getSystemService(Vibrator::class.java)?.vibrate(
                VibrationEffect.createWaveform(longArrayOf(0, 90, 70, 180), -1)
            )
        }
    }

    private fun t(ru: String, en: String, zh: String = en) = pickLang(language, ru, en, zh)

    private fun notificationMessage(message: String): String {
        if (language == "zh") return notificationMessageZh(message)
        if (language == "uk") return Ukrainian.message(message)
        if (language != "en") return message
        if (message.contains(". Смещение: ")) {
            val (status, measurement) = message.split(". Смещение: ", limit = 2)
            return buildString {
                append(notificationMessage(status))
                append(". Advance: ")
                append(measurement.replace("средний RTT", "average RTT").replace("мс", "ms"))
            }
        }
        return when {
            message.startsWith("🎉 РАЗРЕШЕНИЕ ЕСТЬ! Доступ выдан до ") ->
                "🎉 PERMISSION GRANTED! Access granted until ${message.removePrefix("🎉 РАЗРЕШЕНИЕ ЕСТЬ! Доступ выдан до ")}"
            message.startsWith("🎉 РАЗРЕШЕНИЕ ЕСТЬ! Доступ к разблокировке выдан до ") ->
                "🎉 PERMISSION GRANTED! Unlock access granted until ${message.removePrefix("🎉 РАЗРЕШЕНИЕ ЕСТЬ! Доступ к разблокировке выдан до ")}"
            message.startsWith("🎉 РАЗРЕШЕНИЕ ЕСТЬ! ") ->
                "🎉 PERMISSION GRANTED! ${notificationMessage(message.removePrefix("🎉 РАЗРЕШЕНИЕ ЕСТЬ! "))}"

            message == "📋 Заявка не подана — можно подавать" ->
                "📋 No application yet — you can apply"

            message == "⛔ Аккаунт создан менее 30 дней назад" ->
                "⛔ The account was created less than 30 days ago"
            message.startsWith("⛔ Ошибка аккаунта. Повторите после ") ->
                "⛔ Account error. Retry after ${message.removePrefix("⛔ Ошибка аккаунта. Повторите после ")}"

            message.startsWith("Доступ к разблокировке уже получен до ") ->
                "Unlock access is already available until ${message.removePrefix("Доступ к разблокировке уже получен до ")}"
            message.startsWith("Ошибка аккаунта. Повторите после ") ->
                "Account error. Retry after ${message.removePrefix("Ошибка аккаунта. Повторите после ")}"
            message.startsWith("Лимит заявок исчерпан. Повторите после ") ->
                "Application limit reached. Retry after ${message.removePrefix("Лимит заявок исчерпан. Повторите после ")}"
            message.startsWith("Ошибка проверки: ") ->
                "Check failed: ${message.removePrefix("Ошибка проверки: ")}"
            message.startsWith("Ошибка прокси: ") ->
                "Proxy error: ${message.removePrefix("Ошибка прокси: ")}"
            message.startsWith("До отправки: ") ->
                "Until sending: ${message.removePrefix("До отправки: ")}"
            message.startsWith("Сетевая попытка ") ->
                "Network attempt ${message.removePrefix("Сетевая попытка ")}"
            message.startsWith("Ошибка: ") ->
                "Error: ${message.removePrefix("Ошибка: ")}"

            message == "Подготовка…" -> "Preparing…"
            message == "Готово к запуску" -> "Ready to start"
            message == "Проверяю состояние аккаунта…" -> "Checking account status…"
            message == "Проверяю фактический статус аккаунта…" -> "Checking actual account status…"
            message == "Ожидаю окно подачи" -> "Waiting for submission window"
            message == "Прогреваю соединение…" -> "Warming up connection…"
            message == "Отправляю заявку…" -> "Submitting application…"
            message == "Остановлено" -> "Stopped"
            message == "Остановлено пользователем" -> "Stopped by user"
            message == "Сетевая ошибка" -> "Network error"
            message == "Данные сохранены локально" -> "Data saved locally"
            message == "Сначала укажите serviceToken и deviceId" -> "Enter serviceToken and deviceId first"
            message == "Сначала укажите данные аккаунта" -> "Enter account details first"
            message == "Можно подать заявку" -> "You can submit an application"
            message == "Аккаунт создан менее 30 дней назад" -> "The account was created less than 30 days ago"
            message == "Заявка успешно подана" -> "Application submitted successfully"
            message == "Доступ успешно получен! (Xiaomi вернул ответ о лимите, но доступ активирован)" -> "Access granted! (Xiaomi returned quota error, but access is active)"
            message == "Xiaomi не подтвердил заявку явно. Проверяю статус аккаунта…" -> "Xiaomi did not confirm the application explicitly. Checking account status…"
            message.startsWith("Xiaomi не подтвердил заявку. Статус аккаунта: ") ->
                "Xiaomi did not confirm the application. Account status: " +
                    message.removePrefix("Xiaomi не подтвердил заявку. Статус аккаунта: ")
            message.startsWith("Xiaomi не назвал результат (") ->
                "Xiaomi did not report a result (${message.removePrefix("Xiaomi не назвал результат (").substringBefore(")")}). Checking account status…"
            message.startsWith("Xiaomi вернул незнакомый статус (") ->
                "Xiaomi returned an unknown status (${message.removePrefix("Xiaomi вернул незнакомый статус (").substringBefore(")")}). Check the application in Mi Community"
            message == "Пустой ответ сервера" -> "Empty server response"
            message == "Неизвестный ответ Xiaomi" -> "Unknown Xiaomi response"
            else -> message
        }
    }

    private fun notificationMessageZh(message: String): String {
        if (message.contains(". Смещение: ")) {
            val (status, measurement) = message.split(". Смещение: ", limit = 2)
            return buildString {
                append(notificationMessageZh(status))
                append("。提前量：")
                append(measurement.replace("средний RTT", "平均 RTT").replace("мс", "ms"))
            }
        }
        return when {
            message.startsWith("⏳ Разрешение есть, осталось ") ->
                "⏳ 已获解锁资格，还需等待 ${message.removePrefix("⏳ Разрешение есть, осталось ").replace(" ч", " 小时")}"
            message == "🎉 РАЗРЕШЕНИЕ ЕСТЬ — можно разблокировать" ->
                "🎉 已获解锁资格 — 可以开始解锁"
            message.startsWith("🎉 РАЗРЕШЕНИЕ ЕСТЬ! Доступ выдан до ") ->
                "🎉 已获解锁资格！有效期至 ${message.removePrefix("🎉 РАЗРЕШЕНИЕ ЕСТЬ! Доступ выдан до ")}"
            message.startsWith("🎉 РАЗРЕШЕНИЕ ЕСТЬ! Доступ к разблокировке выдан до ") ->
                "🎉 已获解锁资格！解锁权限有效期至 ${message.removePrefix("🎉 РАЗРЕШЕНИЕ ЕСТЬ! Доступ к разблокировке выдан до ")}"
            message.startsWith("🎉 РАЗРЕШЕНИЕ ЕСТЬ! ") ->
                "🎉 已获解锁资格！${notificationMessageZh(message.removePrefix("🎉 РАЗРЕШЕНИЕ ЕСТЬ! "))}"

            message == "📋 Заявка не подана — можно подавать" ->
                "📋 尚未提交申请 — 可以申请"

            message == "⛔ Аккаунт создан менее 30 дней назад" ->
                "⛔ 账号注册时间不足 30 天"
            message.startsWith("⛔ Ошибка аккаунта. Повторите после ") ->
                "⛔ 账号受限，请在 ${message.removePrefix("⛔ Ошибка аккаунта. Повторите после ")} 后重试"

            message.startsWith("Доступ к разблокировке уже получен до ") ->
                "已获得解锁资格，有效期至 ${message.removePrefix("Доступ к разблокировке уже получен до ")}"
            message.startsWith("Ошибка аккаунта. Повторите после ") ->
                "账号受限，请在 ${message.removePrefix("Ошибка аккаунта. Повторите после ")} 后重试"
            message.startsWith("Лимит заявок исчерпан. Повторите после ") ->
                "今日申请名额已满，请在 ${message.removePrefix("Лимит заявок исчерпан. Повторите после ")} 后重试"
            message.startsWith("Ошибка проверки: ") ->
                "检查失败：${message.removePrefix("Ошибка проверки: ")}"
            message.startsWith("Ошибка прокси: ") ->
                "代理错误：${message.removePrefix("Ошибка прокси: ")}"
            message.startsWith("До отправки: ") ->
                "距发送还有：${message.removePrefix("До отправки: ")}"
            message.startsWith("Сетевая попытка ") ->
                "网络重试 ${message.removePrefix("Сетевая попытка ")}"
            message.startsWith("Ошибка: ") ->
                "错误：${message.removePrefix("Ошибка: ")}"

            message == "Подготовка…" -> "准备中…"
            message == "Готово к запуску" -> "准备就绪"
            message == "Проверяю состояние аккаунта…" -> "正在检查账号状态…"
            message == "Проверяю фактический статус аккаунта…" -> "正在复查实际账号状态…"
            message == "Ожидаю окно подачи" -> "正在等待申请窗口"
            message == "Прогреваю соединение…" -> "正在预热连接…"
            message == "Отправляю заявку…" -> "正在提交申请…"
            message == "Остановлено" -> "已停止"
            message == "Остановлено пользователем" -> "用户已停止"
            message == "Сетевая ошибка" -> "网络错误"
            message == "Данные сохранены локально" -> "数据已保存在本地"
            message == "Сначала укажите serviceToken и deviceId" -> "请先填写 serviceToken 和 deviceId"
            message == "Сначала укажите данные аккаунта" -> "请先登录小米账号"
            message == "Можно подать заявку" -> "可以提交申请"
            message == "Аккаунт создан менее 30 дней назад" -> "账号注册时间不足 30 天"
            message == "Заявка успешно подана" -> "解锁申请提交成功"
            message == "Доступ успешно получен! (Xiaomi вернул ответ о лимите, но доступ активирован)" -> "已成功获得解锁资格！（小米返回名额提示，但权限已激活）"
            message == "Xiaomi не подтвердил заявку явно. Проверяю статус аккаунта…" -> "小米未明确确认申请，正在检查账号状态…"
            message.startsWith("Xiaomi не подтвердил заявку. Статус аккаунта: ") ->
                "小米未确认申请。账号状态：" +
                    notificationMessageZh(message.removePrefix("Xiaomi не подтвердил заявку. Статус аккаунта: "))
            message.startsWith("Xiaomi не подтвердил заявку. ") ->
                "小米未确认申请。" +
                    notificationMessageZh(message.removePrefix("Xiaomi не подтвердил заявку. "))
            message.startsWith("Xiaomi не назвал результат (") ->
                "小米未返回明确结果（${message.removePrefix("Xiaomi не назвал результат (").substringBefore(")")}），正在复查账号状态…"
            message.startsWith("Xiaomi вернул незнакомый статус (") ->
                "小米返回未知状态（${message.removePrefix("Xiaomi вернул незнакомый статус (").substringBefore(")")}），请在小米社区查看申请结果"
            message == "Пустой ответ сервера" -> "服务器返回空响应"
            message == "Неизвестный ответ Xiaomi" -> "未知的小米服务器响应"
            else -> message
        }
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun stopIntent(): PendingIntent = PendingIntent.getService(
        this,
        1,
        Intent(this, UnlockService::class.java).setAction(ACTION_STOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun acquireWakeLock() {
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MiUnlock::Scheduler").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    override fun onDestroy() {
        runJob?.cancel()
        releaseWakeLock()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val STATUS_CHANNEL = "unlock_status_v3"
        const val STATUS_INDICATOR_CHANNEL = "unlock_status_indicator_v1"
        const val RESULT_CHANNEL = "unlock_result"
        const val ACTION_START = "com.miunlock.app.START"
        const val ACTION_CHECK = "com.miunlock.app.CHECK"
        const val ACTION_STOP = "com.miunlock.app.STOP"
        private const val STATUS_NOTIFICATION_ID = 6900
        private const val STATUS_INDICATOR_NOTIFICATION_ID = 6902
        private const val RESULT_NOTIFICATION_ID = 6901

        /** Ответы Xiaomi «повторите позже»: не отказ, разрешение могло быть выдано. */
        private val RETRY_LATER_CODES = setOf(2, 3)
        private const val CODE_NOT_SENT = -2
        private const val CODE_LIMIT = 3
        private const val MAX_RESENDS = 3
        private const val MAX_EARLY_MS = 5_000L
        private const val CONFIRM_DELAY_MS = 1_500L
        private const val RESEND_PAUSE_MS = 61_000L
        private const val NANOS_IN_SECOND = 1_000_000_000L
        private const val RESYNC_SECONDS = 60L
        private const val RESYNC_TIMEOUT_MS = 20_000L
        private const val SERVER_CLOCK_SECONDS = 38L
        private const val SERVER_CLOCK_TIMEOUT_MS = 25_000L
        private const val DEFAULT_RTT_MS = 400
        private const val BACKUP_MARGIN_MS = 250
        private const val WARM_SECONDS = 9L
        private const val FOREGROUND_STEP_MS = 15_000L
        private const val AUTO_MIN_LEAD_MS = 120_000L
        private const val AUTO_PING_TIMEOUT_MS = 4_000L
        private const val AUTO_REFRESH_LEAD_MS = 20_000L
        private const val AUTO_REFRESH_PING_TIMEOUT_MS = 1_500L

        private val _snapshot = MutableStateFlow(ServiceSnapshot())
        val snapshot = _snapshot.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, UnlockService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, UnlockService::class.java).setAction(ACTION_STOP))
        }

        fun check(context: Context) {
            val intent = Intent(context, UnlockService::class.java).setAction(ACTION_CHECK)
            ContextCompat.startForegroundService(context, intent)
        }

        private fun formatCountdown(ms: Long): String {
            val total = ms.coerceAtLeast(0) / 1000
            val h = total / 3600
            val m = (total % 3600) / 60
            val s = total % 60
            return "%02d:%02d:%02d".format(h, m, s)
        }
    }
}
