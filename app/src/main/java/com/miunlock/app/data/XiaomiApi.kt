package com.miunlock.app.data

import android.os.SystemClock
import com.miunlock.app.domain.ApplyResult
import com.miunlock.app.domain.Credentials
import com.miunlock.app.domain.FollowUp
import com.miunlock.app.domain.ProxySettings
import com.miunlock.app.domain.StateResult
import com.miunlock.app.domain.SubmitTiming
import com.miunlock.app.domain.TimingFormula
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Credentials as OkHttpCredentials
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Proxy
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.math.ceil
import kotlin.math.sqrt

class XiaomiApi(baseUrl: String = "https://sgp-api.buy.mi.com") {
    private val stateUrl = "$baseUrl/bbs/api/global/user/bl-switch/state"
    /** Пустой ответ без сессии и базы: его время — почти чистый путь по сети. */
    private val pingUrl = "$baseUrl/"
    private val applyUrl = "$baseUrl/bbs/api/global/apply/bl-auth"

    /**
     * Статус аккаунта в Mi Community.
     *
     * Только общий путь `bbs/api/global`: региональные (`/ru/`, `/in/`…)
     * существуют, но нашу сессию не принимают — отвечают `100004 need login`,
     * потому что она выдана под `18n_bbs_global`. Проверено на живом ответе.
     */
    suspend fun checkState(
        credentials: Credentials,
        proxy: ProxySettings = ProxySettings(),
    ): StateResult = withContext(Dispatchers.IO) {
        // Отпечаток сессии: по нему видно, ТОЙ ЛИ учёткой спросили статус.
        DebugLog.add(
            "state сессия: deviceId …${credentials.deviceId.takeLast(6)}, " +
                "uid ${credentials.userId.ifBlank { "?" }}, " +
                "токен ${credentials.serviceToken.length} симв., клиент ${credentials.versionName}/${credentials.versionCode}",
        )
        DebugLog.add("Xiaomi state request через ${routeName(proxy)}")
        val request = Request.Builder().url(stateUrl).headers(credentials).get().build()
        client(proxy).newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            // Тело — единственное, что объясняет статус: без него приходится
            // гадать по коду, а человеку нечего показать.
            DebugLog.add("Xiaomi state response: HTTP ${response.code}, ${raw.length} байт: ${raw.take(300)}")
            if (!response.isSuccessful) {
                DebugLog.error(LogTag.API, "state HTTP ${response.code}: ${raw.take(400)}")
                error("HTTP ${response.code}")
            }
            parseState(JSONObject(raw))
        }
    }

    /**
     * Открывает соединение заранее и измеряет RTT уже по нему.
     *
     * Соединение остаётся в общем пуле, и заявка уходит без DNS, TCP и TLS.
     * @return лучший RTT в мс или null, если сервер не ответил.
     */
    suspend fun warmUp(
        proxy: ProxySettings = ProxySettings(),
        samples: Int = WARM_SAMPLES,
        timeoutMs: Long = 2_500,
        lane: Int = MAIN_LANE,
    ): Int? = withContext(Dispatchers.IO) {
        DebugLog.add("Прогрев соединения Xiaomi через ${routeName(proxy)}")
        val rtts = mutableListOf<Int>()
        // Первый запрос открывает соединение, его время в расчёт не идёт.
        repeat(samples + 1) { index ->
            val rtt = runCatching { ping(proxy, timeoutMs, lane) }
                .onFailure { DebugLog.warn(LogTag.API, "прогрев: ${it.message}") }
                .getOrNull() ?: return@withContext rtts.minOrNull()
            if (index > 0) rtts += rtt
        }
        DebugLog.add("Прогрев: RTT ${rtts.joinToString(", ")} мс")
        rtts.minOrNull()
    }

    /**
     * RTT делится пополам, чтобы узнать путь до сервера. Время обработки в нём
     * завысило бы этот путь, и заявка пришла бы раньше расчёта — поэтому не `state`.
     */
    private fun ping(proxy: ProxySettings, timeoutMs: Long, lane: Int = MAIN_LANE): Int {
        val request = Request.Builder().url(pingUrl).get().build()
        val call = client(proxy, lane).newCall(request)
        call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
        val started = System.nanoTime()
        // Тело дочитываем до конца: иначе соединение не вернётся в пул.
        call.execute().use { it.body?.string() }
        return ((System.nanoTime() - started) / 1_000_000).toInt()
    }

    /**
     * Один замер часов сервера: когда спрашивали, сколько это длилось и какую
     * секунду назвал сервер. Сессия не нужна — заголовок `Date` есть в любом ответе.
     */
    suspend fun serverDate(proxy: ProxySettings, timeoutMs: Long): ServerDate? = withContext(Dispatchers.IO) {
        val call = client(proxy).newCall(Request.Builder().url(pingUrl).get().build())
        call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
        runCatching {
            val sent = SystemClock.elapsedRealtimeNanos()
            call.execute().use { response ->
                val received = SystemClock.elapsedRealtimeNanos()
                response.body?.string()
                response.headers.getDate("Date")?.let { ServerDate(sent, received, it.time) }
            }
        }.getOrNull()
    }

    /** Готовая к отправке заявка: собирается заранее, чтобы в полночь остался только `execute`. */
    fun prepareApply(credentials: Credentials, proxy: ProxySettings = ProxySettings(), lane: Int = MAIN_LANE): Call {
        val body = "{\"is_retry\":true}".toRequestBody(JSON)
        val request = Request.Builder().url(applyUrl).headers(credentials).post(body).build()
        return client(proxy, lane).newCall(request)
    }

    /** Отправляет заявку в текущем потоке. До ухода запроса ничего не пишет в журнал. */
    fun executeApply(call: Call): ApplyResult = call.execute().use { response ->
        val raw = response.body?.string().orEmpty()
        DebugLog.add("Ответ заявки Xiaomi: HTTP ${response.code}, ${raw.length} байт")
        if (!response.isSuccessful) {
            DebugLog.error(LogTag.API, "apply HTTP ${response.code}: ${raw.take(400)}")
            error("HTTP ${response.code}")
        }
        DebugLog.trace(LogTag.API, "apply body: ${raw.take(600)}")
        parseApply(JSONObject(raw))
    }

    suspend fun apply(credentials: Credentials, proxy: ProxySettings = ProxySettings()): ApplyResult = withContext(Dispatchers.IO) {
        DebugLog.add("Отправка заявки Xiaomi через ${routeName(proxy)}")
        executeApply(prepareApply(credentials, proxy))
    }

    suspend fun measureState(
        credentials: Credentials,
        proxy: ProxySettings,
        formula: TimingFormula,
    ): ConnectionCheck = withContext(Dispatchers.IO) {
        // Первый запрос открывает соединение; дальше RTT меряем по открытому.
        val state = checkState(credentials, proxy)
        val delay = measureDelay(proxy, formula)
        ConnectionCheck(
            state = state,
            recommendedDelayMs = delay.recommendedDelayMs,
            averageRttMs = delay.averageRttMs,
            samplesMs = delay.samplesMs,
        )
    }

    /**
     * Семь замеров RTT по уже открытому соединению и расчёт смещения выбранной
     * формулой. Нужен и экрану («Проверить»), и фоновой подаче в авто-режиме.
     */
    suspend fun measureDelay(
        proxy: ProxySettings,
        formula: TimingFormula,
        pingTimeoutMs: Long = 15_000,
    ): DelayCheck = withContext(Dispatchers.IO) {
        require(proxy.isValid) { "Укажите корректные адрес и порт прокси" }
        val samples = List(CHECK_SAMPLES) { index ->
            val started = SystemClock.elapsedRealtimeNanos()
            ping(proxy, timeoutMs = pingTimeoutMs)
            val rtt = (SystemClock.elapsedRealtimeNanos() - started) / 1_000_000.0
            DebugLog.add("RTT ${index + 1}/$CHECK_SAMPLES: ${rtt.toInt()} мс")
            rtt
        }
        DelayCheck(
            recommendedDelayMs = recommendedDelay(samples, formula),
            averageRttMs = samples.average().toInt(),
            samplesMs = samples.map { it.toInt() },
        )
    }

    suspend fun checkProxy(proxy: ProxySettings): Boolean = withContext(Dispatchers.IO) {
        require(proxy.isEnabled && proxy.isValid) { "Укажите корректные адрес и порт прокси" }
        val request = Request.Builder().url(stateUrl).get().build()
        client(proxy).newCall(request).execute().use { response -> response.code in 100..599 }
    }

    private fun routeName(proxy: ProxySettings) = if (proxy.isEnabled) "${proxy.type.name} proxy" else "без прокси"

    /**
     * Один клиент на маршрут. Новый клиент на каждый запрос означал бы новый
     * пул соединений — и прогрев ничего бы не давал.
     *
     * [lane] — отдельное соединение: HTTP/2 сводит все запросы клиента в одно,
     * и если оно зависнет, запасная заявка застряла бы вместе с основной.
     */
    private val cachedClients = HashMap<Int, Pair<ProxySettings, OkHttpClient>>()

    @Synchronized
    private fun client(proxy: ProxySettings, lane: Int = MAIN_LANE): OkHttpClient {
        cachedClients[lane]?.let { (key, client) -> if (key == proxy) return client }
        return buildClient(proxy).also { cachedClients[lane] = proxy to it }
    }

    private fun buildClient(proxy: ProxySettings): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
        if (!proxy.isEnabled) {
            return builder.build()
        }
        require(proxy.isValid) { "Укажите корректные адрес и порт прокси" }
        builder.proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress(proxy.host.trim(), proxy.port)))
        if (proxy.username.isNotBlank()) {
            builder.proxyAuthenticator { _, response ->
                if (response.request.header("Proxy-Authorization") != null) null
                else response.request.newBuilder()
                    .header("Proxy-Authorization", OkHttpCredentials.basic(proxy.username, proxy.password))
                    .build()
            }
        }
        return builder.build()
    }

    /**
     * Смещение считается от самого быстрого RTT: запрос стартует на столько
     * раньше полуночи, чтобы прийти на сервер на [SubmitTiming.LANDING_MS] позже
     * неё, а не раньше. Округление вниз — лишний запас в сторону «позже».
     */
    internal fun recommendedDelay(samples: List<Double>, formula: TimingFormula): Int =
        when (formula) {
            TimingFormula.NEW -> newRecommendedDelay(samples)
            TimingFormula.LEGACY -> legacyRecommendedDelay(samples)
        }

    /**
     * Старая формула из релиза: быстрая половина замеров, половина RTT плюс
     * разброс и запас 50 мс, округление вверх. Может прийти до полуночи.
     */
    private fun legacyRecommendedDelay(samples: List<Double>): Int {
        if (samples.isEmpty()) return SubmitTiming.LEGACY_DEFAULT_ADVANCE_MS
        val fastest = samples.sorted().take((samples.size + 1) / 2)
        val average = fastest.average()
        val deviation = if (fastest.size > 1) {
            sqrt(fastest.sumOf { (it - average) * (it - average) } / (fastest.size - 1))
        } else 0.0
        val raw = (average / 2 + deviation + SubmitTiming.LEGACY_SAFETY_MARGIN_MS)
            .coerceIn(
                SubmitTiming.LEGACY_MIN_ADVANCE_MS.toDouble(),
                SubmitTiming.MAX_ADVANCE_MS.toDouble(),
            )
        val step = SubmitTiming.ADVANCE_STEP_MS.toDouble()
        return (ceil(raw / step) * step).toInt()
    }

    private fun newRecommendedDelay(samples: List<Double>): Int {
        val fastest = samples.minOrNull() ?: return SubmitTiming.NEW_DEFAULT_ADVANCE_MS
        val advance = fastest / 2 - SubmitTiming.LANDING_MS
        val clamped = advance.coerceIn(0.0, SubmitTiming.MAX_ADVANCE_MS.toDouble())
        val step = SubmitTiming.ADVANCE_STEP_MS.toDouble()
        return ((clamped / step).toInt() * step).toInt()
    }

    private fun Request.Builder.headers(c: Credentials): Request.Builder = apply {
        header("User-Agent", "okhttp/4.12.0")
        header("Accept", "application/json")
        header("Content-Type", "application/json; charset=utf-8")
        header(
            "Cookie",
            "new_bbs_serviceToken=${c.serviceToken};versionCode=${c.versionCode};" +
                "versionName=${c.versionName};deviceId=${c.deviceId};"
        )
    }

    internal fun parseState(root: JSONObject): StateResult {
        val code = root.optInt("code", -1)
        if (code != 0) return StateResult(-1, errorMessage(code, serverMessage(root)))
        val data = root.optJSONObject("data") ?: return StateResult(-1, "Пустой ответ сервера")
        val deadline = data.optString("deadline_format")
        // Xiaomi отвечает парой is_pass + button_state. Разбираем все
        // сочетания явно: домысливать статус нельзя, иначе человеку
        // показывается причина, которой сервер не называл.
        val isPass = data.optInt("is_pass", -1)
        val buttonState = data.optInt("button_state", -1)
        return when {
            isPass == 1 -> StateResult(1, "Доступ к разблокировке уже получен до $deadline", deadline, isPass, buttonState)
            isPass == 4 && buttonState == 1 -> StateResult(2, "Можно подать заявку", deadline, isPass, buttonState)
            isPass == 4 && buttonState == 2 -> StateResult(3, "Ошибка аккаунта. Повторите после $deadline", deadline, isPass, buttonState)
            isPass == 4 && buttonState == 3 -> StateResult(4, "Аккаунт создан менее 30 дней назад", deadline, isPass, buttonState)
            else -> StateResult(
                5,
                "Xiaomi вернул незнакомый статус (is_pass=$isPass, button_state=$buttonState). Проверьте заявку в Mi Community",
                deadline,
                isPass,
                buttonState,
            )
        }
    }

    internal fun parseApply(root: JSONObject): ApplyResult {
        val serverTime = root.optLong("ts", 0).takeIf { it > 0 }?.let(Instant::ofEpochSecond)
        val code = root.optInt("code", -1)
        // 100003 Xiaomi отдаёт, когда заявка, вероятно, уже принята: явного
        // подтверждения нет, но и отказа тоже. Это не ошибка — настоящий
        // ответ даёт проверка статуса аккаунта.
        if (code == CODE_MAYBE_APPLIED) {
            return ApplyResult(
                code = 7,
                message = "Xiaomi не подтвердил заявку явно. Проверяю статус аккаунта…",
                serverTime = serverTime,
                needsStateCheck = true,
                followUp = FollowUp.AFTER_PAUSE,
            )
        }
        if (code != 0) {
            return ApplyResult(
                code = -1,
                message = errorMessage(code, serverMessage(root)),
                serverTime = serverTime,
                followUp = if (code in REJECTED_CODES) FollowUp.NONE else FollowUp.AT_ONCE,
                banned = code == CODE_BANNED,
            )
        }
        val data = root.optJSONObject("data")
            ?: return ApplyResult(-1, "Пустой ответ сервера", serverTime, followUp = FollowUp.AT_ONCE)
        val deadline = data.optString("deadline_format")
        val applyResult = data.optInt("apply_result", -1)
        return when (applyResult) {
            1 -> ApplyResult(1, "Заявка успешно подана", serverTime, true)
            2, 4 -> ApplyResult(2, "Ошибка аккаунта. Повторите после $deadline", serverTime)
            3 -> ApplyResult(3, "Лимит заявок исчерпан. Повторите после $deadline (GMT+8)", serverTime)
            // Остальные значения Xiaomi не описал. Гадать «отклонена» или
            // «повторите позже» нельзя — отправляем человека к статусу заявки.
            else -> ApplyResult(
                6,
                "Xiaomi не назвал результат (apply_result=$applyResult). Проверяю статус аккаунта…",
                serverTime,
                needsStateCheck = true,
                followUp = FollowUp.AFTER_PAUSE,
            )
        }
    }

    /** Текст ошибки Xiaomi: в разных ответах он лежит в `msg` или `message`. */
    private fun serverMessage(root: JSONObject): String =
        root.optString("msg").ifBlank { root.optString("message") }.ifBlank { "Ошибка API" }

    private fun errorMessage(code: Int, fallback: String): String = when (code) {
        100001 -> "Ошибка параметров"
        100002 -> "Ошибка CSRF-токена"
        100003 -> "Операция не выполнена"
        100004, 10004 -> NEEDS_LOGIN
        CODE_BANNED -> "Аккаунт заблокирован"
        else -> "$fallback (код $code)"
    }

    companion object {
        /** Сессия Mi Community кончилась; по этому тексту её узнают служба и экран. */
        const val NEEDS_LOGIN = "Требуется повторный вход"
        const val MAIN_LANE = 0
        const val BACKUP_LANE = 1
        private const val CODE_MAYBE_APPLIED = 100003
        private const val CODE_BANNED = 100009

        /** Сервер рассмотрел запрос и отказал: та же заявка повторно даст то же самое. */
        private val REJECTED_CODES = setOf(100001, 100002, CODE_BANNED)
        private const val WARM_SAMPLES = 4
        private const val CHECK_SAMPLES = 7
        private val JSON = "application/json; charset=utf-8".toMediaType()
    }
}

data class ConnectionCheck(
    val state: StateResult,
    val recommendedDelayMs: Int,
    val averageRttMs: Int,
    val samplesMs: List<Int>,
)

data class DelayCheck(
    val recommendedDelayMs: Int,
    val averageRttMs: Int,
    val samplesMs: List<Int>,
)
