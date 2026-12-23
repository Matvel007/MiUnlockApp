package com.miunlock.app.domain

import java.time.Instant

data class Credentials(
    val serviceToken: String = "",
    val deviceId: String = "",
    val versionName: String = "5.4.11",
    val versionCode: Int = 500411,
    /** uid аккаунта: по нему видно, ЧЬЁ разрешение показывает статус. */
    val userId: String = "",
) {
    val isValid: Boolean get() = serviceToken.isNotBlank() && deviceId.isNotBlank()
}

enum class ProxyType { NONE, HTTP }

/** Формула расчёта смещения: старая проверенная или новая «после полуночи». */
enum class TimingFormula { LEGACY, NEW }

data class ProxySettings(
    val type: ProxyType = ProxyType.NONE,
    val host: String = "",
    val port: Int = 0,
    val username: String = "",
    val password: String = "",
) {
    val isEnabled: Boolean get() = type != ProxyType.NONE
    val isValid: Boolean get() = !isEnabled || (host.isNotBlank() && port in 1..65535)
}

data class UserSettings(
    val credentials: Credentials = Credentials(),
    val delayMs: Int = SubmitTiming.LEGACY_DEFAULT_ADVANCE_MS,
    val timingFormula: TimingFormula = TimingFormula.LEGACY,
    /** Авто: смещение считается по RTT при старте подачи. */
    val autoAdvance: Boolean = true,
    val proxyType: ProxyType = ProxyType.NONE,
    val httpProxy: ProxySettings = ProxySettings(type = ProxyType.HTTP),
    val autoResume: Boolean = false,
    val vibration: Boolean = true,
    val statusNotifications: Boolean = true,
    val language: String = "ru",
    /** Пользователь нажал «Принять» с галочкой — окно про «попробуйте завтра» больше не показываем. */
    val hideRetryLaterHint: Boolean = false,
) {
    val proxy: ProxySettings
        get() = when (proxyType) {
            ProxyType.HTTP -> httpProxy
            ProxyType.NONE -> ProxySettings()
        }
}

enum class RunPhase { IDLE, CHECKING, WAITING, WARMING, SENDING, SUCCESS, ERROR, STOPPED }

data class ServiceSnapshot(
    val phase: RunPhase = RunPhase.IDLE,
    val message: String = "Готово к запуску",
    val target: Instant? = null,
    val lastServerTime: Instant? = null,
    val lastUpdated: Instant = Instant.now(),
    val attempt: Int = 0,
    /** Xiaomi ответил «попробуйте позже»: это не отказ, разрешение могло быть выдано. */
    val retryLater: Boolean = false,
)

data class StateResult(
    val code: Int,
    val message: String,
    val deadline: String = "",
    /** Сырые поля ответа: нужны, чтобы разбирать чужие статусы без гадания. */
    val isPass: Int = -1,
    val buttonState: Int = -1,
)

enum class FollowUp {
    /** Приговор или прямой отказ: повтор сегодня ничего не изменит. */
    NONE,

    /** Сессия кончилась или случился сбой: заявку не рассмотрели, а квота ещё может быть. */
    AT_ONCE,

    /** Ответ без приговора: сервер принимает следующую заявку не раньше чем через минуту. */
    AFTER_PAUSE,
}

data class ApplyResult(
    val code: Int,
    val message: String,
    val serverTime: Instant? = null,
    val successful: Boolean = false,
    /** Xiaomi не подтвердил результат явно: правду даст только проверка статуса. */
    val needsStateCheck: Boolean = false,
    val followUp: FollowUp = FollowUp.NONE,
    /** Аккаунт заблокирован навсегда: повторять смысла нет. */
    val banned: Boolean = false,
) {
    companion object {
        /**
         * Из ответов на основную и запасную заявки: Xiaomi рассматривает одну,
         * на другую говорит «попробуйте через минуту», поэтому весит та, где есть приговор.
         */
        fun best(answers: List<ApplyResult>): ApplyResult? =
            answers.firstOrNull { it.successful } ?: answers.firstOrNull { !it.needsStateCheck } ?: answers.firstOrNull()
    }
}

sealed interface AppIntent {
    data class SetToken(val value: String) : AppIntent
    data class SetDeviceId(val value: String) : AppIntent
    data class SetDelay(val value: Int) : AppIntent
    data class SetTimingFormula(val value: TimingFormula) : AppIntent
    data class SetAutoAdvance(val value: Boolean) : AppIntent
    data class SetProxyType(val value: ProxyType) : AppIntent
    data class SetProxyHost(val value: String) : AppIntent
    data class SetProxyPort(val value: String) : AppIntent
    data class SetProxyUsername(val value: String) : AppIntent
    data class SetProxyPassword(val value: String) : AppIntent
    data class SetAutoResume(val value: Boolean) : AppIntent
    data class SetVibration(val value: Boolean) : AppIntent
    data class SetHideRetryLaterHint(val value: Boolean) : AppIntent
    data class SetStatusNotifications(val value: Boolean) : AppIntent
    data class SetLanguage(val value: String) : AppIntent
    data object Save : AppIntent
    data object Start : AppIntent
    data object Stop : AppIntent
    data object CheckNow : AppIntent
    data object CheckProxy : AppIntent
    data object DismissMessage : AppIntent
}

data class AppState(
    val settings: UserSettings = UserSettings(),
    val draftToken: String = "",
    val draftDeviceId: String = "",
    val snapshot: ServiceSnapshot = ServiceSnapshot(),
    val isBusy: Boolean = false,
    val proxyStatus: String? = null,
    val snackbar: String? = null,
    /** Сохранён ли токен телефона: без него часы ожидания не прочитать. */
    val hasDeviceToken: Boolean = false,
)
