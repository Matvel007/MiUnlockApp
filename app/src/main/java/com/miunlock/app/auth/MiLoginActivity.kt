package com.miunlock.app.auth

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.miunlock.app.MiUnlockApp
import com.miunlock.app.R
import com.miunlock.app.data.DebugLog
import com.miunlock.app.data.LogLevel
import com.miunlock.app.data.LogTag
import com.miunlock.app.domain.Credentials
import com.miunlock.app.domain.defaultLanguage
import com.miunlock.app.service.QrLoginService
import com.miunlock.app.ui.pickLang
import com.miunlock.app.ui.theme.MiOrange
import com.miunlock.app.ui.theme.MiUnlockTheme
import com.miunlock.app.unlock.UnlockApi
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MiLoginActivity : ComponentActivity() {
    private val auth by lazy { PythonMiAuth(this) }
    private var account by mutableStateOf("")
    private var password by mutableStateOf("")
    private var verificationCode by mutableStateOf("")
    private var status by mutableStateOf("Введите Xiaomi ID, email или телефон и пароль.")
    private var working by mutableStateOf(false)
    private var verificationMethods by mutableStateOf(emptyList<String>())
    private var selectedMethod by mutableStateOf<String?>(null)
    private var codeSent by mutableStateOf(false)

    /** Способ, по которому Xiaomi отказал из-за частых попыток: даём кнопку «получить код снова». */
    private var retryMethod by mutableStateOf<String?>(null)
    private var language = "ru"
    private var qrMode by mutableStateOf(false)
    private var qrBitmap by mutableStateOf<Bitmap?>(null)
    private var qrStatus by mutableStateOf("")

    /** `apply` — режим заявки, `unlock` — режим разблокировки со своей сессией. */
    private var mode = MODE_APPLY

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        hideStatusBars()
        language = savedInstanceState?.getString("language") ?: intent.getStringExtra("language") ?: defaultLanguage()
        mode = savedInstanceState?.getString("mode") ?: intent.getStringExtra("mode") ?: MODE_APPLY
        account = savedInstanceState?.getString("account").orEmpty()
        status = savedInstanceState?.getString("status") ?: t(
            "Введите Xiaomi ID, email или телефон и пароль.",
            "Enter Xiaomi ID, email or phone and password.",
            "请输入小米 ID、邮箱或手机号及密码。",
        )
        verificationMethods = savedInstanceState?.getStringArrayList("verificationMethods")?.toList().orEmpty()
        selectedMethod = savedInstanceState?.getString("selectedMethod")
        codeSent = savedInstanceState?.getBoolean("codeSent") ?: false
        retryMethod = savedInstanceState?.getString("retryMethod")
        setContent {
            MiUnlockTheme {
                BackHandler(enabled = qrMode) { cancelQr() }
                if (qrMode) {
                    QrLoginScreen(
                        bitmap = qrBitmap,
                        status = qrStatus,
                        working = working,
                        language = language,
                        onCancel = ::cancelQr,
                    )
                } else {
                    LoginScreen(
                        account = account,
                        password = password,
                        code = verificationCode,
                        status = status,
                        working = working,
                        codeSent = codeSent,
                        canResend = retryMethod != null,
                        // Разблокировка — только вход по коду: сервис разблокировки
                        // не принимает QR-сессию (у неё нет отметки подтверждения
                        // входа, tsl=0), STS отвечает 401. В подаче QR остаётся.
                        showQr = mode != MODE_UNLOCK,
                        language = language,
                        onAccountChange = { account = it },
                        onPasswordChange = { password = it },
                        onCodeChange = { verificationCode = it },
                        onLogin = ::login,
                        onResend = { retryMethod?.let { method -> lifecycleScope.launch { sendCode(method) } } },
                        onQr = ::startQrLogin,
                        onClose = ::finish,
                    )
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("account", account)
        outState.putString("status", status)
        outState.putStringArrayList("verificationMethods", ArrayList(verificationMethods))
        outState.putString("selectedMethod", selectedMethod)
        outState.putBoolean("codeSent", codeSent)
        outState.putString("retryMethod", retryMethod)
        outState.putString("language", language)
        outState.putString("mode", mode)
        super.onSaveInstanceState(outState)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideStatusBars()
    }

    private fun hideStatusBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.statusBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun login() {
        if (codeSent) {
            verifyCode()
            return
        }
        if (account.isBlank() || password.isBlank()) {
            status = t(
                "Введите Xiaomi ID, email или телефон и пароль.",
                "Enter Xiaomi ID, email or phone and password.",
                "请输入小米 ID、邮箱或手机号及密码。",
            )
            return
        }
        lifecycleScope.launch {
            try {
                working = true
                retryMethod = null
                status = t("Проверяю Xiaomi Account...", "Checking Xiaomi Account...", "正在验证小米账号...")
                configureAuthProxy()
                // В режиме разблокировки сессия заявки неприкосновенна: неудачный
                // вход сюда не должен выкидывать человека из первого режима.
                if (mode != MODE_UNLOCK) clearSavedCredentials()
                val result = auth.login(
                    account,
                    password,
                    currentSid(),
                    language,
                    safeAddress = mode == MODE_UNLOCK,
                )
                if (result.needsVerification) {
                    verificationMethods = result.verificationMethods
                    // Почта и SMS считаются отдельно: у аккаунта может быть ноль
                    // на почте и пять на SMS. Берём тот способ, где есть остаток.
                    val method = chooseMethod(result.verificationMethods)
                    if (method == null) {
                        DebugLog.error(LogTag.AUTH, "нет попыток ни на одном способе")
                        status = exhaustedCodesText()
                        return@launch
                    }
                    sendCode(method)
                } else {
                    finishLogin()
                }
            } catch (e: Exception) {
                DebugLog.error(LogTag.AUTH, "вход ${currentSid()}: ${e.message ?: e::class.simpleName}")
                status = friendlyError(t("Ошибка входа", "Sign in error", "登录失败"), e)
            } finally {
                working = false
            }
        }
    }

    private suspend fun sendCode(method: String) {
        selectedMethod = method
        status = t("Запрашиваю код Xiaomi...", "Requesting Xiaomi code...", "正在请求小米验证码...")
        val result = auth.sendCode(method)
        val wait = result.optInt("retryAfter", 0)
        if (wait > 0) {
            // Сервер не отправил ни одного кода: говорить «код отправлен» нельзя.
            // Показываем кнопку повторной отправки, чтобы человеку было что нажать.
            codeSent = false
            retryMethod = method
            status = t(
                "Xiaomi не отправил код: слишком частые попытки. Подождите ",
                "Xiaomi did not send the code: too many attempts. Wait ",
                "小米未发送验证码：操作过于频繁。请等待 ",
            ) + "$wait" + t(
                " с и нажмите «Получить код снова».",
                " s and tap Send code again.",
                " 秒后点击“重新获取验证码”。",
            )
            return
        }
        retryMethod = null
        codeSent = true
        status = if (method == "PH") {
            t(
                "Код отправлен по SMS. Если SMS не пришла — Xiaomi может позвонить и продиктовать код голосом, проверьте блокировщик звонков. Введите код в поле под паролем и нажмите «Проверить код».",
                "Code sent by SMS. If no SMS arrives, Xiaomi may call and read the code aloud — check your call blocker. Enter the code below the password and tap Verify code.",
                "验证码已通过短信发送。如果未收到短信，小米可能会通过语音电话播报验证码，请检查骚扰拦截设置。请在密码下方输入验证码并点击“验证”。",
            )
        } else {
            t(
                "Код отправлен на email. Введите его в поле под паролем и нажмите «Проверить код».",
                "Code sent by email. Enter it below the password and tap Verify code.",
                "验证码已发送至邮箱。请在密码下方输入验证码并点击“验证”。",
            )
        }
    }

    /**
     * Способ подтверждения с остатком попыток. Почта и SMS считаются отдельно:
     * у аккаунта может быть ноль на почте и несколько на SMS.
     */
    private suspend fun chooseMethod(methods: List<String>): String? {
        if (methods.isEmpty()) return null
        val quotas = runCatching { auth.quotas(methods) }.getOrDefault(emptyMap())
        // Отрицательное значение — сервер не назвал остаток, это не «ноль»:
        // такой способ считаем доступным, иначе заблокируем вход на ровном месте.
        val available = methods.filter { method ->
            val left = quotas[method]
            left == null || left < 0 || left > 0
        }
        DebugLog.add(
            LogLevel.INFO, LogTag.AUTH,
            "способы $methods, остатки " + quotas.entries.joinToString(", ") { "${it.key}=${it.value}" } +
                ", выбран ${available.firstOrNull { it == "EM" } ?: available.firstOrNull() ?: "нет"}",
        )
        return available.firstOrNull { it == "EM" } ?: available.firstOrNull()
    }

    private fun verifyCode() {
        val method = selectedMethod ?: verificationMethods.singleOrNull()
        if (method == null || verificationCode.isBlank()) {
            status = t("Сначала введите код подтверждения.", "Enter the verification code first.", "请先输入验证码。")
            return
        }
        lifecycleScope.launch {
            try {
                working = true
                status = t("Подтверждаю код Xiaomi...", "Verifying Xiaomi code...", "正在核验小米验证码...")
                val result = auth.verifyCode(method, verificationCode, currentSid())
                if (result.needsVerification) {
                    verificationMethods = result.verificationMethods
                    codeSent = false
                    val nextMethod = chooseMethod(result.verificationMethods)
                    if (nextMethod == null) {
                        status = exhaustedCodesText()
                        return@launch
                    }
                    sendCode(nextMethod)
                } else {
                    finishLogin()
                }
            } catch (e: Exception) {
                DebugLog.error(LogTag.AUTH, "проверка кода ${currentSid()}: ${e.message ?: e::class.simpleName}")
                status = friendlyError(t("Код не принят", "Code was rejected", "验证码未通过"), e)
            } finally {
                working = false
            }
        }
    }

    /** У разблокировки свой сервис: от него зависит ключ подписи запросов. */
    private fun currentSid(): String = if (mode == MODE_UNLOCK) SID_UNLOCK else SID_APPLY

    private suspend fun finishLogin() {
        status = t("Получаю Mi Community token...", "Getting Mi Community token...", "正在获取小米社区令牌...")
        if (mode == MODE_UNLOCK) {
            finishUnlockLogin()
            return
        }
        val login = auth.exchangeFull(SID_APPLY)
        val (token, deviceId) = login.serviceToken to login.deviceId
        DebugLog.add("Mi Community session exchanged")
        // uid и регион нужны, чтобы показать, ПО КАКОМУ аккаунту читается
        // статус: у людей по два-три аккаунта, и статус чужого читается
        // как «разрешения нет» на своём.
        val account = runCatching { auth.accountZone() }.getOrNull()
        DebugLog.add(
            "Mi Community аккаунт: uid ${account?.userId?.ifBlank { "?" } ?: "?"}, " +
                "регион ${account?.region?.ifBlank { "?" } ?: "?"}",
        )
        val store = (application as MiUnlockApp).container.settingsStore
        val current = store.current()
        store.save(current.copy(credentials = Credentials(
            serviceToken = token,
            deviceId = deviceId.ifBlank { "wb_" + UUID.randomUUID().toString().replace("-", "") },
            versionName = current.credentials.versionName,
            versionCode = current.credentials.versionCode,
            userId = account?.userId.orEmpty(),
        )))
        DebugLog.add("Mi Community session saved")
        password = ""
        Toast.makeText(this, t("Mi Community сессия получена", "Mi Community session obtained", "已获取小米社区会话"), Toast.LENGTH_LONG).show()
        setResult(RESULT_OK)
        finish()
    }

    /**
     * Вход в режиме разблокировки: сессия ложится в отдельное хранилище
     * и не трогает сессию заявки.
     */
    private suspend fun finishUnlockLogin() {
        val login = auth.exchangeFull(SID_UNLOCK)
        if (login.ssecurity.isBlank() || login.userId.isBlank()) {
            error(t("Сервер не выдал ssecurity", "Server did not provide ssecurity", "服务器未返回 ssecurity"))
        }
        // Зона данных — из ответа самого аккаунта. Домен unlock.update.*
        // зависит от дата-центра, и запрос в чужой отклоняется сервером.
        val account = auth.accountZone()
        val zone = account.zone.ifBlank { UnlockApi.ZONE_SINGAPORE }
        DebugLog.add(
            "Разблокировка: регион аккаунта ${account.region.ifBlank { "?" }}, зона $zone",
        )
        val container = (application as MiUnlockApp).container
        val current = container.unlockStore.session()
        container.unlockStore.saveSession(
            current.copy(
                serviceToken = login.serviceToken,
                ssecurity = login.ssecurity,
                userId = login.userId,
                deviceId = login.deviceId,
                cookies = login.cookies,
                sid = SID_UNLOCK,
                zone = zone,
                zoneAuto = true,
                stsDomain = login.stsDomain,
            ),
        )
        DebugLog.add("Разблокировка: сессия Mi Account получена")
        password = ""
        Toast.makeText(this, t("Вход выполнен", "Signed in", "登录成功"), Toast.LENGTH_LONG).show()
        setResult(RESULT_OK)
        finish()
    }

    private suspend fun clearSavedCredentials() {
        val store = (application as MiUnlockApp).container.settingsStore
        val current = store.current()
        store.save(current.copy(credentials = current.credentials.copy(serviceToken = "", deviceId = "")))
    }

    private suspend fun configureAuthProxy(): com.miunlock.app.domain.ProxySettings {
        val container = (application as MiUnlockApp).container
        val proxy = if (mode == MODE_UNLOCK) container.unlockStore.proxy() else container.settingsStore.current().proxy
        auth.setProxy(proxy)
        DebugLog.add(if (proxy.isEnabled) "Авторизация Xiaomi через HTTP-прокси" else "Авторизация Xiaomi без прокси")
        return proxy
    }

    private fun startQrLogin() {
        lifecycleScope.launch {
            try {
                qrMode = true
                QrLoginService.start(
                    this@MiLoginActivity,
                    t("Вход по QR-коду", "QR sign-in", "扫码登录"),
                    t("Ожидание входа Xiaomi по QR-коду", "Waiting for Xiaomi QR sign-in", "正在等待小米扫码登录"),
                )
                val proxy = configureAuthProxy()
                // QR есть только в подаче: сервис разблокировки QR-сессию не
                // принимает (у неё нет отметки подтверждения входа), там вход
                // по коду. passToken привязан к sid — берём сервис подачи.
                DebugLog.add("QR: сервис входа $SID_APPLY")
                val authData = auth.qrAuthData(SID_APPLY)
                DebugLog.add("QR serviceLogin cookies: ${authData.cookieNames.joinToString().ifBlank { "none" }}")
                while (qrMode) {
                    try {
                        working = true
                        qrStatus = t("Запрашиваю QR-код Xiaomi...", "Requesting Xiaomi QR code...", "正在请求小米二维码...")
                        val qrData = auth.qrLogin(authData.value)
                        val png = auth.qrPng(qrData.loginUrl)
                        qrBitmap = BitmapFactory.decodeByteArray(png, 0, png.size)
                        val timeoutSeconds = qrData.timeoutMs / 1_000
                        qrStatus = t(
                            "Отсканируйте QR-код через Xiaomi Account. Ожидаю подтверждение...",
                            "Scan the QR code with Xiaomi Account. Waiting for confirmation...",
                            "请使用小米账号扫描二维码，正在等待确认...",
                        ).trim()
                        DebugLog.add("QR-код Xiaomi получен; long-poll timeout $timeoutSeconds с")
                        DebugLog.add("QR session cookies: ${qrData.cookieNames.joinToString().ifBlank { "none" }}")
                        if (qrData.tips.isNotBlank()) DebugLog.add("QR tips: ${qrData.tips.take(120)}")
                        working = false
                        DebugLog.add("QR long-poll запущен")
                        val poll = auth.qrPoll(qrData.lp, qrData.timeoutMs, qrData.cookieHeader, proxy)
                        if (poll.scanned) {
                            if (!qrMode) return@launch
                            working = true
                            DebugLog.add("QR-вход подтвержден Xiaomi")
                            qrStatus = t("QR отсканирован! Получаю токен...", "QR scanned! Getting token...", "已扫描二维码！正在获取令牌...")
                            qrMode = false
                            DebugLog.add("QR: получаю сессию сервиса $SID_APPLY")
                            // qrMode уже снят, поэтому общий catch ниже ошибку
                            // промолчит: ловим её здесь, в лог и на экран.
                            try {
                                finishLogin()
                            } catch (e: Exception) {
                                DebugLog.error(LogTag.AUTH, "QR: сессия $SID_APPLY не получена: ${e.message ?: e::class.simpleName}")
                                qrStatus = friendlyError(t("Ошибка входа", "Sign in error", "登录失败"), e)
                                status = qrStatus
                            }
                            return@launch
                        }
                        if (poll.expired) {
                            DebugLog.add("QR long-poll timeout; запрашиваю новый QR")
                            continue
                        }
                    } catch (e: Exception) {
                        if (!qrMode) return@launch
                        DebugLog.add("QR long-poll ошибка: ${e.message ?: e::class.simpleName ?: "ошибка"}")
                        qrStatus = friendlyError(t("Ошибка QR", "QR error", "二维码登录错误"), e)
                        qrMode = false
                        return@launch
                    }
                }
            } catch (e: Exception) {
                qrMode = false
                qrStatus = friendlyError(t("Ошибка QR", "QR error", "二维码登录错误"), e)
            } finally {
                working = false
                if (!qrMode) QrLoginService.stop(this@MiLoginActivity)
            }
        }
    }

    private fun cancelQr() {
        qrMode = false
        qrBitmap = null
        qrStatus = ""
        QrLoginService.stop(this)
    }

    private fun friendlyError(prefix: String, error: Exception): String {
        val message = error.message.orEmpty()
        return if (message.contains("Unable to resolve host", ignoreCase = true)) {
            prefix + t(
                ": нет DNS-соединения с account.xiaomi.com. Проверьте интернет и повторите.",
                ": no DNS connection to account.xiaomi.com. Check the internet and retry.",
                "：无法连接到 account.xiaomi.com（DNS 解析失败），请检查网络后重试。",
            )
        } else "$prefix: $message"
    }

    private fun t(ru: String, en: String, zh: String = en) = pickLang(language, ru, en, zh)

    /**
     * Коды кончились. В подаче остаётся QR, в разблокировке его нет —
     * там советовать QR нельзя, человек будет искать кнопку, которой нет.
     */
    private fun exhaustedCodesText(): String =
        if (mode == MODE_UNLOCK) {
            t(
                "Коды на этом аккаунте закончились и на почте, и на SMS — Xiaomi их не отправит. Подождите сутки или войдите под другим аккаунтом.",
                "Codes are used up for both email and SMS on this account — Xiaomi will not send them. Wait a day or sign in with another account.",
                "该账号的邮箱和短信验证码次数均已用尽，小米暂时不会发送新验证码。请等待 24 小时或更换其他账号登录。",
            )
        } else {
            t(
                "Коды на этом аккаунте закончились и на почте, и на SMS — Xiaomi их не отправит. Войдите через QR (аккаунт уже открыт на другом устройстве) или под другим аккаунтом.",
                "Codes are used up for both email and SMS on this account — Xiaomi will not send them. Sign in via QR (the account is already open on another device) or use another account.",
                "该账号的邮箱和短信验证码次数均已用尽，小米暂时不会发送新验证码。请使用扫码登录（需在另一台已登录设备上扫描）或更换其他账号。",
            )
        }

    companion object {
        const val MODE_APPLY = "apply"
        const val MODE_UNLOCK = "unlock"

        /** Mi Community — нужен только режиму подачи заявки. */
        private const val SID_APPLY = "18n_bbs_global"

        /**
         * Сервис разблокировки. Вход идёт с `checkSafeAddress=true`:
         * без него Xiaomi принимает пароль, но не принимает код
         * подтверждения и не выдаёт ключ подписи.
         */
        private const val SID_UNLOCK = "unlockApi"

    }
}

@Composable
private fun LoginScreen(
    account: String,
    password: String,
    code: String,
    status: String,
    working: Boolean,
    codeSent: Boolean,
    canResend: Boolean,
    showQr: Boolean,
    language: String,
    onAccountChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onCodeChange: (String) -> Unit,
    onLogin: () -> Unit,
    onResend: () -> Unit,
    onQr: () -> Unit,
    onClose: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        PaperBackground()
        LazyColumn(
            modifier = Modifier.fillMaxSize().systemBarsPadding().imePadding(),
            contentPadding = PaddingValues(start = 18.dp, top = 48.dp, end = 18.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                LoginCard {
                    SectionTitle("01", pickLang(language, "ДАННЫЕ АККАУНТА", "ACCOUNT DETAILS", "账号信息"))
                    Text(
                        pickLang(
                            language,
                            "Используйте Xiaomi ID, email или номер телефона. Пароль хранится только в памяти до закрытия окна.",
                            "Use Xiaomi ID, email or phone. The password stays in memory only until this window is closed.",
                            "请使用小米 ID、邮箱或手机号登录。密码仅在当前窗口打开期间保留在内存中，不会保存。",
                        ),
                        color = MaterialTheme.colorScheme.secondary,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(account, onAccountChange, label = { Text(pickLang(language, "Xiaomi ID / email / телефон", "Xiaomi ID / email / phone", "小米 ID / 邮箱 / 手机号")) }, singleLine = true, enabled = !working, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp))
                    Spacer(Modifier.height(8.dp))
                    // Глазик: показать пароль, пока человек его набирает и сверяет.
                    var showPassword by rememberSaveable { mutableStateOf(false) }
                    OutlinedTextField(
                        password,
                        onPasswordChange,
                        label = { Text(pickLang(language, "Пароль", "Password", "密码")) },
                        singleLine = true,
                        enabled = !working,
                        visualTransformation = if (showPassword) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    painterResource(
                                        if (showPassword) R.drawable.ic_eye_off else R.drawable.ic_eye,
                                    ),
                                    contentDescription = if (showPassword) {
                                        pickLang(language, "Скрыть пароль", "Hide password", "隐藏密码")
                                    } else {
                                        pickLang(language, "Показать пароль", "Show password", "显示密码")
                                    },
                                    tint = MaterialTheme.colorScheme.secondary,
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    )
                    if (codeSent) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(code, onCodeChange, label = { Text(pickLang(language, "Код подтверждения", "Verification code", "验证码")) }, singleLine = true, enabled = !working, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp))
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(onLogin, Modifier.fillMaxWidth(), enabled = !working, colors = ButtonDefaults.buttonColors(containerColor = MiOrange), shape = RoundedCornerShape(14.dp)) {
                        Text(
                            if (working) {
                                pickLang(language, "ОБРАБОТКА...", "PROCESSING...", "处理中...")
                            } else if (codeSent) {
                                pickLang(language, "ПРОВЕРИТЬ КОД", "VERIFY CODE", "验证")
                            } else {
                                pickLang(language, "ВОЙТИ", "SIGN IN", "登录")
                            }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    // Xiaomi отказал из-за частых попыток — даём кнопку, чтобы
                    // можно было повторить отправку, не вводя пароль заново.
                    if (canResend) {
                        OutlinedButton(onResend, Modifier.fillMaxWidth(), enabled = !working, shape = RoundedCornerShape(14.dp)) {
                            Text(pickLang(language, "ПОЛУЧИТЬ КОД СНОВА", "SEND CODE AGAIN", "重新获取验证码"))
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    if (showQr) {
                        OutlinedButton(onQr, Modifier.fillMaxWidth(), enabled = !working, shape = RoundedCornerShape(14.dp)) {
                            Text(pickLang(language, "ВОЙТИ ЧЕРЕЗ QR", "SIGN IN VIA QR", "扫码登录"))
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    Text(status, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                    // Человеку нужно знать заранее, куда придёт код, чтобы не ждать SMS.
                    Text(
                        pickLang(
                            language,
                            "Код приходит на почту. Если почта недоступна — Xiaomi отправит его на номер телефона.",
                            "The code goes to your email first. If email is unavailable, Xiaomi sends it to your phone number instead.",
                            "验证码将优先发送至绑定邮箱；若邮箱不可用，小米会改为发送至绑定手机号。",
                        ),
                        color = MaterialTheme.colorScheme.secondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            item { OutlinedButton(onClose, Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) { Text(pickLang(language, "ЗАКРЫТЬ", "CLOSE", "关闭")) } }
        }
    }
}

@Composable
private fun QrLoginScreen(
    bitmap: Bitmap?,
    status: String,
    working: Boolean,
    language: String,
    onCancel: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        PaperBackground()
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        ) {
            LoginCard {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    SectionTitle("01", pickLang(language, "QR-ВХОД", "QR LOGIN", "扫码登录"))
                    bitmap?.let {
                        Image(it.asImageBitmap(), contentDescription = "QR", modifier = Modifier.size(280.dp))
                        Spacer(Modifier.height(16.dp))
                    }
                    Text(status, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodyMedium)
                }
            }
            OutlinedButton(onCancel, Modifier.fillMaxWidth(), enabled = !working, shape = RoundedCornerShape(14.dp)) {
                Text(pickLang(language, "ОТМЕНА", "CANCEL", "取消"))
            }
        }
    }
}

@Composable
private fun LoginCard(container: Color? = null, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().border(1.4.dp, MaterialTheme.colorScheme.outline.copy(alpha = .55f), RoundedCornerShape(22.dp)),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = container ?: MaterialTheme.colorScheme.surface),
    ) { Column(Modifier.padding(17.dp), content = { content() }) }
}

@Composable
private fun SectionTitle(number: String, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 10.dp)) {
        Box(Modifier.size(34.dp).background(MiOrange, CircleShape), contentAlignment = Alignment.Center) { Text(number, color = Color.White, fontWeight = FontWeight.Black, fontSize = 12.sp) }
        Spacer(Modifier.width(10.dp))
        Text(title, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
    }
}

@Composable
private fun PaperBackground() {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
}
