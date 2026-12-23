package com.miunlock.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import android.Manifest
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import com.miunlock.app.R
import com.miunlock.app.auth.MiLoginActivity
import com.miunlock.app.domain.AppIntent
import com.miunlock.app.domain.AppState
import com.miunlock.app.domain.RunPhase
import com.miunlock.app.domain.TimingFormula
import com.miunlock.app.ui.theme.MiOrange
import com.miunlock.app.ui.theme.MiOrangeSoft
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.miunlock.app.domain.ProxyType
import com.miunlock.app.data.DebugLog
import com.miunlock.app.data.NetworkConditions
import com.miunlock.app.ui.theme.MiUnlockTheme
import com.miunlock.app.ui.BackArrow
import com.miunlock.app.ui.LocalLanguage
import com.miunlock.app.ui.RootScreen
import com.miunlock.app.ui.tr
import kotlinx.coroutines.delay
import java.time.Instant
import java.util.Locale

@Composable
fun MiUnlockScreen(state: AppState, dispatch: (AppIntent) -> Unit, onHome: () -> Unit = {}) {
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showConsole by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = true) {
        when {
            showConsole -> showConsole = false
            showSettings -> showSettings = false
            else -> onHome()
        }
    }
    val openNotificationSettings = {
        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        })
    }
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) openNotificationSettings()
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    LaunchedEffect(state.snackbar) {
        state.snackbar?.let {
            snackbar.showSnackbar(localizedMessage(it, state.settings.language))
            dispatch(AppIntent.DismissMessage)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            PaperBackground()
            if (showConsole) {
                ConsoleScreen(onBack = { showConsole = false })
                return@Box
            }
            if (showSettings) {
                SettingsScreen(state, dispatch, onBack = { showSettings = false }, onBatterySettings = {
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:${context.packageName}")
                        })
                    }
                }, onNotificationSettings = {
                    if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        openNotificationSettings()
                    }
                })
                return@Box
            }
            Column(Modifier.fillMaxSize()) {
                AppTopBar(
                    onBack = onHome,
                ) {
                    ModeActions(
                        onConsole = { showConsole = true },
                        onSettings = { showSettings = true },
                        onGitHub = { openLink(context, REPO_URL) },
                        onForum = { openLink(context, FORUM_URL) },
                    )
                }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item { DualClockCard() }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            StatusCard(state)
                            NetworkCard(state)
                        }
                    }
                    item { SchedulerCard(state, dispatch) }
                    item {
                        AccountCard(
                            state = state,
                            onLogin = { context.startActivity(Intent(context, MiLoginActivity::class.java).putExtra("language", state.settings.language)) },
                        )
                    }
                }
            }
        }
    }

    // Окно-предупреждение: показывается при входе в меню и повторно на каждый
    // ответ «попробуйте завтра». Пока человек не отметил «больше не показывать».
    var retryHintDismissed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.snapshot.retryLater) {
        // Новый такой ответ — повод напомнить снова, даже если окно уже закрывали.
        if (state.snapshot.retryLater) retryHintDismissed = false
    }
    if (!state.settings.hideRetryLaterHint && !retryHintDismissed) {
        RetryLaterDialog(
            // Заголовок зависит от повода: до подачи это предупреждение,
            // после ответа — объяснение, что ответ не означает отказ.
            afterAnswer = state.snapshot.retryLater,
        ) { dontShowAgain ->
            if (dontShowAgain) dispatch(AppIntent.SetHideRetryLaterHint(true))
            retryHintDismissed = true
        }
    }
}

/**
 * Проверка сети перед подачей: VPN и приватный DNS Xiaomi может принять за
 * чужой маршрут и отказать в заявке. Показывается, только пока что-то не так.
 */
@Composable
private fun NetworkCard(state: AppState) {
    val context = LocalContext.current
    val proxy = state.settings.proxy
    var conditions by remember { mutableStateOf(NetworkConditions.read(context, proxy)) }
    LaunchedEffect(proxy) {
        while (true) {
            conditions = NetworkConditions.read(context, proxy)
            delay(1_000)
        }
    }
    if (conditions.isGood) return
    SketchCard {
        SectionTitle("!", tr("ПРОВЕРЬТЕ СЕТЬ", "CHECK YOUR NETWORK", "请检查网络"))
        val problems = buildList {
            if (conditions.offline) add(tr("нет подключения к интернету", "no internet connection", "没有网络连接"))
            if (conditions.vpn) add(tr("включён VPN", "VPN is on", "已开启 VPN"))
            if (conditions.privateDns) add(tr("включён приватный DNS", "private DNS is on", "已开启私人 DNS"))
        }
        problems.forEach { line ->
            Text(
                "— $line",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            tr(
                "Перед подачей отключите это: через VPN и приватный DNS Xiaomi может отклонить заявку.",
                "Turn it off before submitting: Xiaomi may reject an application made over VPN or private DNS.",
                "提交前请关闭：通过 VPN 或私人 DNS 提交的申请可能会被小米拒绝。",
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun PencilLogo() {
    val transition = rememberInfiniteTransition(label = "pencil")
    val angle by transition.animateFloat(
        initialValue = -3f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Reverse),
        label = "angle",
    )
    Box(
        Modifier.size(64.dp).rotate(angle).background(MiOrange, RoundedCornerShape(20.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(38.dp)) {
            val ink = Color.White
            drawLine(ink, Offset(size.width * .25f, size.height * .78f), Offset(size.width * .75f, size.height * .28f), 7f, StrokeCap.Round)
            val p = Path().apply {
                moveTo(size.width * .18f, size.height * .86f)
                lineTo(size.width * .28f, size.height * .66f)
                lineTo(size.width * .38f, size.height * .76f)
                close()
            }
            drawPath(p, ink)
            drawLine(Color(0xFFFFD3B5), Offset(size.width * .68f, size.height * .21f), Offset(size.width * .81f, size.height * .34f), 8f, StrokeCap.Round)
        }
    }
}

@Composable
private fun DualClockCard() {
    var tick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            tick = System.currentTimeMillis()
            delay(250)
        }
    }
    val instant = Instant.ofEpochMilli(tick)
    val format = DateTimeFormatter.ofPattern("HH:mm:ss")
    val date = DateTimeFormatter.ofPattern(
        "dd MMM, EEE",
        when (LocalLanguage.current) {
            "en" -> Locale.US
            "zh" -> Locale.SIMPLIFIED_CHINESE
            "uk" -> Locale("uk")
            else -> Locale("ru")
        },
    )
    val localZone = ZoneId.systemDefault()
    val beijingZone = ZoneId.of("Asia/Shanghai")
    val local = instant.atZone(localZone)
    val beijing = instant.atZone(beijingZone)

    SketchCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            ClockBlock(tr("МЕСТНОЕ", "LOCAL", "本地时间"), local.format(format), local.format(date), Modifier.weight(1f))
            DoodleDivider()
            ClockBlock(tr("ПЕКИН", "BEIJING", "北京时间"), beijing.format(format), "GMT+8 · ${beijing.format(date)}", Modifier.weight(1f))
        }
    }
}

@Composable
private fun ClockBlock(title: String, time: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = MiOrange, fontWeight = FontWeight.Black, fontSize = 12.sp, letterSpacing = 1.4.sp)
        Text(time, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Black, fontSize = 24.sp)
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary, textAlign = TextAlign.Center)
    }
}

@Composable
private fun StatusCard(state: AppState) {
    val snapshot = state.snapshot
    val language = LocalLanguage.current
    val running = snapshot.phase in setOf(RunPhase.CHECKING, RunPhase.WAITING, RunPhase.WARMING, RunPhase.SENDING)
    val missingCredentials = !state.settings.credentials.isValid && snapshot.phase == RunPhase.IDLE
    val color = when (snapshot.phase) {
        RunPhase.SUCCESS -> Color(0xFF239B56)
        RunPhase.ERROR -> MaterialTheme.colorScheme.error
        RunPhase.IDLE, RunPhase.STOPPED -> if (missingCredentials) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline
        else -> MiOrange
    }
    SketchCard(container = MaterialTheme.colorScheme.primaryContainer) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(48.dp).background(color.copy(alpha = .14f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (running) CircularProgressIndicator(Modifier.size(25.dp), strokeWidth = 3.dp, color = color)
                else Text(if (snapshot.phase == RunPhase.SUCCESS) "✓" else "●", color = color, fontSize = 24.sp, fontWeight = FontWeight.Black)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (missingCredentials) tr("Требуется вход", "Sign in required", "需要登录") else phaseTitle(snapshot.phase),
                    style = MaterialTheme.typography.titleMedium,
                    color = color,
                )
                AnimatedContent(
                    if (missingCredentials) tr("Войдите в Mi Account", "Sign in to Mi Account", "请登录小米账号") else localizedMessage(snapshot.message, language),
                    label = "status",
                ) { Text(it, style = MaterialTheme.typography.bodyMedium) }
                snapshot.target?.let {
                    val target = it.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd.MM HH:mm:ss.SSS"))
                    Text("${tr("Старт", "Start", "发送时间")}: $target", fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun SchedulerCard(state: AppState, dispatch: (AppIntent) -> Unit) {
    val running = state.snapshot.phase in setOf(RunPhase.CHECKING, RunPhase.WAITING, RunPhase.WARMING, RunPhase.SENDING)
    var formulaHelpExpanded by rememberSaveable { mutableStateOf(false) }
    val formula = state.settings.timingFormula
    val autoAdvance = state.settings.autoAdvance
    SketchCard {
        SectionTitle("01", tr("ТОЧНЫЙ ЗАПУСК", "PRECISE START", "准时发送"))
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                tr("Смещение", "Advance", "提前量"),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            FormulaOption(
                label = tr("Авто", "Auto", "自动"),
                selected = autoAdvance,
                enabled = !running,
            ) { dispatch(AppIntent.SetAutoAdvance(true)) }
            FormulaOption(
                label = tr("Вручную", "Manual", "手动"),
                selected = !autoAdvance,
                enabled = !running,
            ) { dispatch(AppIntent.SetAutoAdvance(false)) }
        }
        if (autoAdvance) {
            Text(
                tr(
                    "Рассчитается автоматически при запуске",
                    "Calculated automatically on Start",
                    "启动时自动计算",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary,
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    tr("Формула", "Formula", "公式"),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                FormulaOption(
                    label = tr("Старая", "Old", "旧版"),
                    selected = formula == TimingFormula.LEGACY,
                    enabled = !running,
                ) { dispatch(AppIntent.SetTimingFormula(TimingFormula.LEGACY)) }
                FormulaOption(
                    label = tr("Новая", "New", "新版"),
                    selected = formula == TimingFormula.NEW,
                    enabled = !running,
                ) { dispatch(AppIntent.SetTimingFormula(TimingFormula.NEW)) }
            }
            Row(
                Modifier.fillMaxWidth().clickable { formulaHelpExpanded = !formulaHelpExpanded }.padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    tr("Как считается", "How it works", "如何计算"),
                    color = MiOrange,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f),
                )
                Text(if (formulaHelpExpanded) "▴" else "▾", color = MiOrange, fontSize = 12.sp)
            }
            if (formulaHelpExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        tr(
                            "Старая: RTT / 2 + разброс + 50 мс, вверх до 50. RTT 300 → 200 мс, RTT 800 → 450–500 мс. Может прийти до полуночи.",
                            "Old: RTT / 2 + spread + 50 ms, rounded up to 50. RTT 300 → 200 ms, RTT 800 → 450–500 ms. May arrive before midnight.",
                            "旧版：RTT / 2 + 波动 + 50 毫秒，向上取整到 50。RTT 300 → 200 毫秒，RTT 800 → 450–500 毫秒。可能在午夜前送达。",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        tr(
                            "Новая: быстрый RTT / 2 − 40 мс, вниз до 50. RTT 300 → 100 мс, RTT 800 → 350 мс. Приходит после полуночи.",
                            "New: fastest RTT / 2 − 40 ms, rounded down to 50. RTT 300 → 100 ms, RTT 800 → 350 ms. Arrives after midnight.",
                            "新版：最短 RTT / 2 − 40 毫秒，向下取整到 50。RTT 300 → 100 毫秒，RTT 800 → 350 毫秒。在午夜后送达。",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        tr(
                            "При запуске смещение посчитается заново по выбранной формуле.",
                            "On Start the advance is recalculated using the selected formula.",
                            "启动时会按所选公式重新计算提前量。",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
            }
        } else {
            Text("${tr("Опережение", "Advance", "提前量")}: ${state.settings.delayMs} ms", fontWeight = FontWeight.Bold)
            Slider(
                value = state.settings.delayMs.toFloat(),
                onValueChange = { dispatch(AppIntent.SetDelay((it / 50).roundToInt() * 50)) },
                valueRange = 0f..3000f,
                steps = 59,
                enabled = !running,
            )
            Text(
                tr(
                    "При запуске берётся значение со слайдера.",
                    "On Start the slider value is used as is.",
                    "启动时直接使用滑块数值。",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary,
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (autoAdvance) {
                OutlinedButton(
                    onClick = { dispatch(AppIntent.CheckNow) },
                    modifier = Modifier.weight(1f),
                    enabled = !state.isBusy && !running,
                    shape = RoundedCornerShape(14.dp),
                ) { Text(if (state.isBusy) tr("Проверяю…", "Checking…", "检查中…") else tr("Проверить", "Check", "检查")) }
            }
            Button(
                onClick = { dispatch(if (running) AppIntent.Stop else AppIntent.Start) },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = if (running) MaterialTheme.colorScheme.error else MiOrange),
                shape = RoundedCornerShape(14.dp),
            ) { Text(if (running) tr("Остановить", "Stop", "停止") else tr("Запустить", "Start", "启动")) }
        }
    }
}

@Composable
private fun FormulaOption(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.height(32.dp),
        shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (selected) MiOrangeSoft else Color.Transparent,
        ),
    ) {
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Black else FontWeight.Medium,
        )
    }
}

@Composable
private fun AccountCard(
    state: AppState,
    onLogin: () -> Unit,
) {
    SketchCard {
        SectionTitle("02", tr("АККАУНТ XIAOMI", "XIAOMI ACCOUNT", "小米账号"))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (state.settings.credentials.isValid) tr("Сессия Mi Community подключена", "Mi Community session connected", "小米社区会话已连接")
                else tr("Войдите через Xiaomi Account, чтобы получить сессию Mi Community.", "Sign in to Xiaomi Account to get a Mi Community session.", "登录小米账号以获取小米社区会话。"),
                style = MaterialTheme.typography.bodyMedium,
                color = if (state.settings.credentials.isValid) Color(0xFF239B56) else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onLogin) {
                Text(
                    if (state.settings.credentials.isValid) tr("СМЕНИТЬ", "CHANGE", "更换") else tr("ВОЙТИ", "SIGN IN", "登录"),
                    fontWeight = FontWeight.Black,
                    color = MiOrange,
                )
            }
        }
    }
}

@Composable
private fun RetryLaterDialog(afterAnswer: Boolean, onAccept: (Boolean) -> Unit) {
    var dontShowAgain by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { onAccept(false) },
        title = {
            Text(
                if (afterAnswer) {
                    tr("Ответ «попробуйте завтра»", "“Try tomorrow” answer", "关于“请明天再试”的提示")
                } else {
                    tr("Важно знать до подачи", "Important before you apply", "申请前须知")
                },
            )
        },
        text = {
            Column {
                Text(
                    tr(
                        "Если после подачи появится ответ «попробуйте позже» или «попробуйте завтра», " +
                            "это ещё не отказ. На серверах Xiaomi бывает сбой: заявка на самом деле " +
                            "проходит и разрешение выдаётся, а приложение показывает ошибку.",
                        "If the app answers “try later” or “try tomorrow” after applying, it is not a " +
                            "rejection yet. Xiaomi's servers sometimes glitch: the request actually " +
                            "goes through and permission is granted, while the app shows an error.",
                        "如果提交后收到“请稍后再试”或“请明天再试”，这并不一定代表申请失败。小米服务器有时会在实际已发放解锁资格的情况下仍返回名额已满或报错提示。",
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    tr(
                        "Как проверить: на телефоне откройте Настройки → Дополнительные настройки → " +
                            "Для разработчиков → Статус Mi Unlock → кнопка «Связать аккаунт с устройством». " +
                            "Если аккаунт привязался — разрешение у вас есть.",
                        "To check: on the phone open Settings → Additional settings → Developer options → " +
                            "Mi Unlock status → the “Add account and device” button. If the account binds, " +
                            "you have permission.",
                        "确认方法：在手机上打开“设置 → 更多设置 → 开发者选项 → 设备解锁状态”，点击“绑定账号和设备”。如果能够成功绑定，说明已获得解锁资格。",
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    tr(
                        "Привязка возможна только после выдачи разрешения. " +
                            "Не привязывайте повторно — отсчёт начнётся заново.",
                        "Binding works only after permission is granted. " +
                            "Do not bind again — the countdown restarts.",
                        "只有获得资格后才能绑定设备。绑定后请勿重复点击绑定，否则等待倒计时会重新开始。",
                    ),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.secondary,
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = dontShowAgain, onCheckedChange = { dontShowAgain = it })
                    Text(
                        tr("Больше не показывать", "Do not show again", "不再显示"),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onAccept(dontShowAgain) }) {
                Text(tr("ПРИНЯТЬ", "ACCEPT", "知道了"), fontWeight = FontWeight.Black)
            }
        },
    )
}

@Composable
private fun phaseTitle(phase: RunPhase) = when (phase) {
    RunPhase.IDLE -> tr("Готов к работе", "Ready", "就绪")
    RunPhase.CHECKING -> tr("Проверка", "Checking", "正在检查")
    RunPhase.WAITING -> tr("Ожидание", "Waiting", "等待窗口")
    RunPhase.WARMING -> tr("Финальная подготовка", "Final preparation", "连接预热")
    RunPhase.SENDING -> tr("Отправка", "Sending", "正在提交")
    RunPhase.SUCCESS -> tr("Успешно", "Success", "成功")
    RunPhase.ERROR -> tr("Нужна проверка", "Needs attention", "需要留意")
    RunPhase.STOPPED -> tr("Остановлено", "Stopped", "已停止")
}

private fun localizedMessage(message: String, language: String): String {
    if (language == "zh") return localizedMessageZh(message)
    if (language == "uk") return Ukrainian.message(message)
    if (language != "en") return message
    if (message.contains(". Смещение: ")) {
        val (status, measurement) = message.split(". Смещение: ", limit = 2)
        return buildString {
            append(localizedMessage(status, "en"))
            append(". Advance: ")
            append(measurement.replace("средний RTT", "average RTT").replace("мс", "ms"))
        }
    }
    return when {
        message.startsWith("Смещение: ") ->
            "Advance: ${message.removePrefix("Смещение: ").replace("мс", "ms")}"
        message.startsWith("Разрешение есть · смещение ") ->
            "Permission granted · advance ${message.removePrefix("Разрешение есть · смещение ").replace("мс", "ms")}"
        message.startsWith("Осталось ") && message.contains(" ч · смещение ") -> {
            val (hours, adv) = message.removePrefix("Осталось ").split(" ч · смещение ", limit = 2)
            "$hours h left · advance ${adv.replace("мс", "ms")}"
        }
        message.startsWith("⏳ Разрешение есть, осталось ") ->
            "⏳ Permission granted, ${message.removePrefix("⏳ Разрешение есть, осталось ").replace(" ч", " h")} left"
        message == "🎉 РАЗРЕШЕНИЕ ЕСТЬ — можно разблокировать" ->
            "🎉 PERMISSION GRANTED — ready to unlock"
        message.startsWith("🎉 РАЗРЕШЕНИЕ ЕСТЬ! Доступ выдан до ") ->
            "🎉 PERMISSION GRANTED! Access granted until ${message.removePrefix("🎉 РАЗРЕШЕНИЕ ЕСТЬ! Доступ выдан до ")}"
        message.startsWith("🎉 РАЗРЕШЕНИЕ ЕСТЬ! Доступ к разблокировке выдан до ") ->
            "🎉 PERMISSION GRANTED! Unlock access granted until ${message.removePrefix("🎉 РАЗРЕШЕНИЕ ЕСТЬ! Доступ к разблокировке выдан до ")}"
        message.startsWith("🎉 РАЗРЕШЕНИЕ ЕСТЬ! ") ->
            "🎉 PERMISSION GRANTED! ${localizedMessage(message.removePrefix("🎉 РАЗРЕШЕНИЕ ЕСТЬ! "), "en")}"

        message == "📋 Заявка не подана — можно подавать" ->
            "📋 No application yet — you can apply"
        message == "⛔ Аккаунт создан менее 30 дней назад" ->
            "⛔ The account was created less than 30 days ago"
        message.startsWith("⛔ Ошибка аккаунта. Повторите после ") ->
            "⛔ Account error. Retry after ${message.removePrefix("⛔ Ошибка аккаунта. Повторите после ")}"

        message.startsWith("Доступ к разблокировке уже получен до ") ->
            "Unlock access is already available until ${message.removePrefix("Доступ к разблокировке уже получен до ")}"
        // Xiaomi не подтвердил результат: показываем фактический статус.
        message.startsWith("Xiaomi не подтвердил заявку. Статус аккаунта: ") ->
            "Xiaomi did not confirm the application. Account status: " +
                localizedMessage(message.removePrefix("Xiaomi не подтвердил заявку. Статус аккаунта: "), "en")
        message.startsWith("Xiaomi не подтвердил заявку. ") ->
            "Xiaomi did not confirm the application. " +
                localizedMessage(message.removePrefix("Xiaomi не подтвердил заявку. "), "en")
        message.startsWith("Xiaomi не назвал результат (") ->
            "Xiaomi did not report a result (${message.removePrefix("Xiaomi не назвал результат (").substringBefore(")")}). Checking account status…"
        message.startsWith("Xiaomi вернул незнакомый статус (") ->
            "Xiaomi returned an unknown status (${message.removePrefix("Xiaomi вернул незнакомый статус (").substringBefore(")")}). Check the application in Mi Community"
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
        message == "Отправляю заявку…" -> "Submitting request…"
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
        message == "Пустой ответ сервера" -> "Empty server response"
        message == "Неизвестный ответ Xiaomi" -> "Unknown Xiaomi response"
        message == "Ошибка параметров" -> "Invalid parameters"
        message == "Требуется повторный вход" -> "Sign in again required"
        message == "Аккаунт заблокирован" -> "Account is blocked"
        message == "Прокси недоступен" -> "Proxy unavailable"
        message == "Прокси подключён" -> "Proxy connected"
        message == "Прокси не проверен" -> "Proxy not verified"
        else -> message
    }
}

private fun localizedMessageZh(message: String): String {
    if (message.contains(". Смещение: ")) {
        val (status, measurement) = message.split(". Смещение: ", limit = 2)
        return buildString {
            append(localizedMessageZh(status))
            append("。提前量：")
            append(measurement.replace("средний RTT", "平均 RTT").replace("мс", "ms"))
        }
    }
    return when {
        message.startsWith("Смещение: ") ->
            "提前量：${message.removePrefix("Смещение: ").replace("мс", "ms")}"
        message.startsWith("Разрешение есть · смещение ") ->
            "已获解锁资格 · 提前量 ${message.removePrefix("Разрешение есть · смещение ").replace("мс", "ms")}"
        message.startsWith("Осталось ") && message.contains(" ч · смещение ") -> {
            val (hours, adv) = message.removePrefix("Осталось ").split(" ч · смещение ", limit = 2)
            "还需等待 $hours 小时 · 提前量 ${adv.replace("мс", "ms")}"
        }
        message.startsWith("⏳ Разрешение есть, осталось ") ->
            "⏳ 已获解锁资格，还需等待 ${message.removePrefix("⏳ Разрешение есть, осталось ").replace(" ч", " 小时")}"
        message == "🎉 РАЗРЕШЕНИЕ ЕСТЬ — можно разблокировать" ->
            "🎉 已获解锁资格 — 可以开始解锁"
        message.startsWith("🎉 РАЗРЕШЕНИЕ ЕСТЬ! Доступ выдан до ") ->
            "🎉 已获解锁资格！有效期至 ${message.removePrefix("🎉 РАЗРЕШЕНИЕ ЕСТЬ! Доступ выдан до ")}"
        message.startsWith("🎉 РАЗРЕШЕНИЕ ЕСТЬ! Доступ к разблокировке выдан до ") ->
            "🎉 已获解锁资格！解锁权限有效期至 ${message.removePrefix("🎉 РАЗРЕШЕНИЕ ЕСТЬ! Доступ к разблокировке выдан до ")}"
        message.startsWith("🎉 РАЗРЕШЕНИЕ ЕСТЬ! ") ->
            "🎉 已获解锁资格！${localizedMessageZh(message.removePrefix("🎉 РАЗРЕШЕНИЕ ЕСТЬ! "))}"

        message == "📋 Заявка не подана — можно подавать" ->
            "📋 尚未提交申请 — 可以申请"
        message == "⛔ Аккаунт создан менее 30 дней назад" ->
            "⛔ 账号注册时间不足 30 天"
        message.startsWith("⛔ Ошибка аккаунта. Повторите после ") ->
            "⛔ 账号受限，请在 ${message.removePrefix("⛔ Ошибка аккаунта. Повторите после ")} 后重试"

        message.startsWith("Доступ к разблокировке уже получен до ") ->
            "已获得解锁资格，有效期至 ${message.removePrefix("Доступ к разблокировке уже получен до ")}"
        message.startsWith("Xiaomi не подтвердил заявку. Статус аккаунта: ") ->
            "小米未确认申请。账号状态：" +
                localizedMessageZh(message.removePrefix("Xiaomi не подтвердил заявку. Статус аккаунта: "))
        message.startsWith("Xiaomi не подтвердил заявку. ") ->
            "小米未确认申请。" +
                localizedMessageZh(message.removePrefix("Xiaomi не подтвердил заявку. "))
        message.startsWith("Xiaomi не назвал результат (") ->
            "小米未返回明确结果（${message.removePrefix("Xiaomi не назвал результат (").substringBefore(")")}），正在复查账号状态…"
        message.startsWith("Xiaomi вернул незнакомый статус (") ->
            "小米返回未知状态（${message.removePrefix("Xiaomi вернул незнакомый статус (").substringBefore(")")}），请在小米社区查看申请结果"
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
        message == "Пустой ответ сервера" -> "服务器返回空响应"
        message == "Неизвестный ответ Xiaomi" -> "未知的小米服务器响应"
        message == "Ошибка параметров" -> "参数错误"
        message == "Требуется повторный вход" -> "需要重新登录"
        message == "Аккаунт заблокирован" -> "账号已被封禁"
        message == "Прокси недоступен" -> "代理不可用"
        message == "Прокси подключён" -> "代理已连接"
        message == "Прокси не проверен" -> "代理未测试"
        else -> message
    }
}
