package com.miunlock.app.ui

import android.hardware.usb.UsbDevice
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.miunlock.app.BuildConfig
import com.miunlock.app.domain.ProxySettings
import com.miunlock.app.domain.ProxyType
import com.miunlock.app.unlock.UnlockApi
import com.miunlock.app.unlock.UnlockSession
import com.miunlock.app.unlock.UnlockStep
import com.miunlock.app.ui.theme.MiOrange
import com.miunlock.app.ui.theme.MiOrangeSoft


@Composable
internal fun UnlockScreenContent(
    state: UnlockUiState,
    language: String,
    onBack: () -> Unit,
    onLogin: () -> Unit,
    onScan: () -> Unit,
    onUnlock: () -> Unit,
    onAnswerConfirm: (Boolean) -> Unit,
    onFastbootHint: (Boolean) -> Unit,
    onZone: (String) -> Unit,
    onProxy: (ProxySettings) -> Unit,
    onLanguage: (String) -> Unit,
    onLogout: () -> Unit,
    onGitHub: () -> Unit,
    onForum: () -> Unit,
) {
    var showConsole by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    // Закрыто в этой сессии: снимаем, когда человек нажмёт «Принять».
    var fastbootHintDismissed by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = true) {
        when {
            showConsole -> showConsole = false
            showSettings -> showSettings = false
            else -> onBack()
        }
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (showConsole) {
                ConsoleScreen(onBack = { showConsole = false })
                return@Box
            }
            if (showSettings) {
                UnlockSettingsScreen(
                    state = state,
                    language = language,
                    onBack = { showSettings = false },
                    onZone = onZone,
                    onProxy = onProxy,
                    onLanguage = onLanguage,
                )
                return@Box
            }

            PaperBackground()
            Column(Modifier.fillMaxSize()) {
                AppTopBar(
                    onBack = onBack,
                ) {
                    ModeActions(
                        onConsole = { showConsole = true },
                        onSettings = { showSettings = true },
                        onGitHub = onGitHub,
                        onForum = onForum,
                    )
                }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    item {
                        AccountStateCard(session = state.session, onLogin = onLogin)
                    }
                    item {
                        DeviceCard(
                            state = state,
                            onScan = onScan,
                            onUnlock = onUnlock,
                        )
                    }
                    item { InstructionCard() }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }

    if (!state.hideFastbootHint && !fastbootHintDismissed) {
        FastbootHintDialog { remember ->
            fastbootHintDismissed = true
            onFastbootHint(remember)
        }
    }

    state.confirm?.let { confirm ->
        AlertDialog(
            onDismissRequest = { onAnswerConfirm(false) },
            title = { Text(tr("Подтвердите разблокировку", "Confirm unlock", "确认解锁")) },
            text = {
                Column {
                    Text(
                        if (confirm.cleanOrNot) {
                            tr(
                                "Все данные на устройстве будут стёрты. Это необратимо.",
                                "All data on the device will be erased. This cannot be undone.",
                                "设备上的所有数据都将被清除，此操作不可撤销。",
                            )
                        } else {
                            tr(
                                "Данные на устройстве сохранятся.",
                                "Device data will be kept.",
                                "设备上的数据将保留。",
                            )
                        },
                        fontWeight = FontWeight.Bold,
                    )
                    if (confirm.notice.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(confirm.notice)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { onAnswerConfirm(true) }) {
                    Text(tr("РАЗБЛОКИРОВАТЬ", "UNLOCK", "确认解锁"), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Black)
                }
            },
            dismissButton = {
                TextButton(onClick = { onAnswerConfirm(false) }) { Text(tr("ОТМЕНА", "CANCEL", "取消")) }
            },
        )
    }
}

@Composable
private fun AccountStateCard(session: UnlockSession, onLogin: () -> Unit) {
    SketchCard(container = if (session.isValid) MaterialTheme.colorScheme.primaryContainer else null) {
        SectionTitle("01", tr("АККАУНТ", "ACCOUNT", "账号"))
        if (session.isValid) {
            Text(tr("Вход выполнен", "Signed in", "已登录"), fontWeight = FontWeight.Black)
            Text(
                "uid ${session.userId}",
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.secondary,
            )
            Text(
                tr("Зона: ", "Zone: ", "区域：") + zoneLabel(session.zone),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.secondary,
            )
            Spacer(Modifier.height(12.dp))
            // Сменить аккаунт можно без выхода: новый вход перезаписывает сессию.
            Button(
                onClick = onLogin,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MiOrange),
            ) { Text(tr("СМЕНИТЬ / ОБНОВИТЬ ВХОД", "CHANGE / REFRESH SIGN-IN", "更换 / 刷新登录")) }
        } else {
            Text(
                tr(
                    "Для разблокировки нужен вход в Mi Account. Это отдельная сессия — вход из режима заявки здесь не используется.",
                    "Unlock needs its own Mi Account sign-in. This is a separate session — the sign-in from the application mode is not reused.",
                    "解锁需要单独登录小米账号。此会话与申请模式相互独立，不共用申请模式的登录状态。",
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onLogin,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MiOrange),
            ) { Text(tr("ВОЙТИ В MI ACCOUNT", "SIGN IN TO MI ACCOUNT", "登录小米账号")) }
        }
    }
}

@Composable
private fun DeviceCard(
    state: UnlockUiState,
    onScan: () -> Unit,
    onUnlock: () -> Unit,
) {
    SketchCard {
        SectionTitle("02", tr("УСТРОЙСТВО", "DEVICE", "设备"))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).background(MiOrangeSoft, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    // Метка появляется только вместе с разрешением на USB,
                    // поэтому она же и признак «устройство на связи».
                    if (state.device != null || state.deviceLabel.isNotBlank()) "✓" else "?",
                    color = MiOrange,
                    fontWeight = FontWeight.Black,
                    fontSize = 20.sp,
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    state.deviceLabel.ifEmpty { tr("Не подключено", "Not connected", "未连接") },
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    if (state.device != null || state.deviceLabel.isNotBlank()) {
                        tr("Готов к разблокировке", "Ready to unlock", "已就绪，可解锁")
                    } else {
                        tr("Подключите телефон по OTG-кабелю", "Connect the phone with an OTG cable", "请通过 OTG 数据线连接目标手机")
                    },
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
        }
        if (state.product.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text("codename: ${state.product}", fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = onScan,
            enabled = !state.running,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        ) { Text(tr("НАЙТИ УСТРОЙСТВО", "FIND DEVICE", "查找设备")) }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onUnlock,
            enabled = !state.running && state.session.isValid && (state.device != null || state.deviceLabel.isNotBlank()),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MiOrange),
        ) {
            if (state.running) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                Spacer(Modifier.width(10.dp))
                Text(state.status.pick(LocalLanguage.current).ifEmpty { tr("РАЗБЛОКИРОВКА…", "UNLOCKING…", "正在解锁…") })
            } else {
                Text(tr("РАЗБЛОКИРОВАТЬ", "UNLOCK", "解锁"))
            }
        }
        StatusLine(state)
    }
}

/**
 * Плашка состояния под кнопкой. Цвет и знак зависят от того, что происходит:
 * идёт работа, ждём срок, ошибка или готово. Раньше это была одна серая строка,
 * и срок ожидания выглядел как обычный текст.
 */
@Composable
private fun StatusLine(state: UnlockUiState) {
    val language = LocalLanguage.current
    val text = state.error ?: state.status.pick(language)
    if (text.isBlank()) return

    val kind = when {
        state.step == UnlockStep.DONE -> Kind.DONE
        state.waitHours != null -> Kind.WAIT
        state.error != null -> Kind.FAIL
        state.running -> Kind.WORK
        else -> Kind.INFO
    }
    val accent = when (kind) {
        Kind.DONE -> Color(0xFF6FD08C)
        Kind.WAIT -> MiOrange
        Kind.FAIL -> MaterialTheme.colorScheme.error
        Kind.WORK -> MaterialTheme.colorScheme.primary
        Kind.INFO -> MaterialTheme.colorScheme.secondary
    }
    val sign = when (kind) {
        Kind.DONE -> "✓"
        Kind.WAIT -> "◷"
        Kind.FAIL -> "!"
        Kind.WORK -> "●"
        Kind.INFO -> "•"
    }

    Spacer(Modifier.height(10.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(sign, color = accent, fontWeight = FontWeight.Black, fontSize = 15.sp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            if (kind == Kind.WAIT) {
                Text(
                    tr(
                        "Осталось примерно ",
                        "About ",
                        "还需等待约 ",
                    ) + "${state.waitHours}" + tr(" ч", " h left", " 小时"),
                    color = accent,
                    fontWeight = FontWeight.Black,
                )
                Spacer(Modifier.height(2.dp))
                Text(text, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .85f))
            } else {
                Text(
                    text,
                    color = accent,
                    fontWeight = FontWeight.Bold,
                )
                if (state.errorCode != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        tr(
                            "код ответа ",
                            "response code ",
                            "响应代码 ",
                        ) + "${state.errorCode}",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
                state.errorHint?.let { hint ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        hint.pick(LocalLanguage.current),
                        fontSize = 12.sp,
                        color = accent,
                    )
                }
            }
        }
    }
}

private enum class Kind { DONE, WAIT, FAIL, WORK, INFO }

/**
 * Что нужно знать до подключения телефона.
 *
 * Показывается при входе в разблокировку, как предупреждение в подаче:
 * ПРИНЯТЬ и галочка «больше не показывать». Текст в прокрутке и с
 * ограничением по высоте: на маленьком экране длинное предупреждение
 * не должно упираться в края и вылезать за диалог.
 */
@Composable
private fun FastbootHintDialog(onAccept: (Boolean) -> Unit) {
    var dontShowAgain by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { onAccept(false) },
        title = { Text(tr("Важно знать до разблокировки", "Important before you unlock", "解锁前须知")) },
        text = {
            // Галочка вне прокрутки: текст может не влезть и прокручиваться,
            // а согласие всегда должно быть на виду.
            Column {
                Column(
                    Modifier
                        .heightIn(max = 300.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                Text(
                    tr(
                        "Целевой телефон должен быть в fastboot. Иначе программа его не увидит: " +
                            "выключите телефон и зажмите Громкость− и Питание, пока не появится " +
                            "надпись fastboot на экране.",
                        "The target phone must be in fastboot, otherwise the app will not see it: " +
                            "power the phone off and hold Volume Down and Power until fastboot appears " +
                            "on the screen.",
                        "目标手机必须处于 fastboot 模式，否则应用无法识别：将手机关机后同时长按“音量减 + 电源键”，直到屏幕出现 fastboot 字样。",
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    tr(
                        "Многое зависит от кабеля. Type-C — Type-C может не сработать: " +
                            "не все такие кабели передают данные, часть работает только на зарядку. " +
                            "Type-A — Type-C через переходник работает надёжнее.",
                        "A lot depends on the cable. Type-C to Type-C may not work: not every such " +
                            "cable carries data, some only charge. Type-A to Type-C through an adapter " +
                            "works more reliably.",
                        "数据线很关键。双头 Type-C 线可能无法识别（部分仅支持充电或方向不对），使用 OTG 转接头配合 USB-A 转 Type-C 数据线更稳定可靠。",
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    tr(
                        "Если телефон подключён, но программа его не видит — поменяйте концы кабеля: " +
                            "переверните разъём в телефоне или подключите другой стороной. " +
                            "Часто этого достаточно.",
                        "If the phone is connected but the app does not see it, swap the cable ends: " +
                            "flip the connector in the phone or plug it in the other way round. " +
                            "That is often enough.",
                        "如果手机已连接但应用未识别，请尝试调换数据线两端（把连接两台手机的插头对调）或翻转插头，通常即可解决。",
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    tr(
                        "Разблокировка стирает данные на целевом телефоне — это необратимо.",
                        "Unlocking erases data on the target phone — this cannot be undone.",
                        "解锁会清除目标手机上的所有数据，且无法恢复。",
                    ),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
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
private fun InstructionCard() {
    // Свёрнута по умолчанию: инструкция нужна один раз, а место занимает всегда.
    var open by rememberSaveable { mutableStateOf(false) }
    SketchCard {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                SectionTitle("03", tr("ИНСТРУКЦИЯ", "INSTRUCTIONS", "操作步骤"))
            }
            val color = MaterialTheme.colorScheme.onSurface
            Canvas(Modifier.size(22.dp).rotate(if (open) 180f else 0f)) {
                drawLine(color, Offset(size.width * .20f, size.height * .38f), Offset(size.width * .50f, size.height * .66f), 3.2f, StrokeCap.Round)
                drawLine(color, Offset(size.width * .50f, size.height * .66f), Offset(size.width * .80f, size.height * .38f), 3.2f, StrokeCap.Round)
            }
        }
        if (open) {
            val steps = listOf(
                tr("Войдите в Mi Account на этом телефоне.", "Sign in to Mi Account on this phone.", "在本机登录已获资格的小米账号。"),
                tr("Выключите целевой телефон и зажмите Громкость− и Питание — он загрузится в fastboot.", "Power the target phone off and hold Volume Down and Power — it boots into fastboot.", "将目标手机关机，长按“音量减 + 电源键”进入 fastboot 模式。"),
                tr("Подключите его к этому телефону по OTG-кабелю.", "Connect it to this phone with an OTG cable.", "使用 OTG 数据线将目标手机连接到本机。"),
                tr("Сделайте это до запуска разблокировки: устройство, подключённое заранее, определяется надёжнее.", "Do this before starting the unlock: a device connected in advance is detected more reliably.", "请在开始解锁前先连好手机：提前连接的设备识别更稳定。"),
                tr("Нажмите «Найти устройство» и разрешите доступ к USB.", "Tap “Find device” and allow USB access.", "点击“查找设备”并授予 USB 访问权限。"),
                tr("Нажмите «Разблокировать» и подтвердите стирание данных.", "Tap “Unlock” and confirm the data wipe.", "点击“解锁”并确认清除数据。"),
            )
            steps.forEachIndexed { i, line ->
                Row(Modifier.padding(top = if (i == 0) 2.dp else 0.dp, bottom = 3.dp)) {
                    Text("${i + 1}.", color = MiOrange, fontWeight = FontWeight.Black, modifier = Modifier.width(22.dp))
                    Text(line, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UnlockSettingsScreen(
    state: UnlockUiState,
    language: String,
    onBack: () -> Unit,
    onZone: (String) -> Unit,
    onProxy: (ProxySettings) -> Unit,
    onLanguage: (String) -> Unit,
) {
    var host by remember(state.proxy.host) { mutableStateOf(state.proxy.host) }
    var port by remember(state.proxy.port) { mutableStateOf(state.proxy.port.takeIf { it > 0 }?.toString().orEmpty()) }
    var user by remember(state.proxy.username) { mutableStateOf(state.proxy.username) }
    var pass by remember(state.proxy.password) { mutableStateOf(state.proxy.password) }

    Box(Modifier.fillMaxSize()) {
        PaperBackground()
        Column(Modifier.fillMaxSize()) {
            AppTopBar(
                title = tr("Настройки", "Settings", "设置"),
                onBack = onBack,
            ) {
                TextButton(onClick = onBack) {
                    Text(tr("ГОТОВО", "DONE", "完成"), fontWeight = FontWeight.Black, color = MiOrange)
                }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val minHeight = maxHeight
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = minHeight)
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SketchCard {
                            SectionTitle("01", tr("ЯЗЫК", "LANGUAGE", "语言"))
                            LanguagePicker(language, onSelect = onLanguage)
                        }
                        SketchCard {
                            SectionTitle("02", tr("ЗОНА СЕРВЕРА", "SERVER ZONE", "服务器区域"))
                            Text(
                                tr(
                                    "Сервер выбирается по региону аккаунта. Если ответы с ошибкой — попробуйте другую зону.",
                                    "The server follows the account region. If requests fail, try another zone.",
                                    "服务器默认按账号区域选择；如果请求失败，可尝试切换其他区域。",
                                ),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                            Spacer(Modifier.height(8.dp))
                            val zones = listOf(
                                UnlockApi.ZONE_AUTO,
                                UnlockApi.ZONE_SINGAPORE,
                                UnlockApi.ZONE_CHINA,
                                UnlockApi.ZONE_RUSSIA,
                                UnlockApi.ZONE_INDIA,
                                UnlockApi.ZONE_EUROPE,
                            )
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                zones.forEach { z ->
                                    val selected = if (z == UnlockApi.ZONE_AUTO) state.session.zoneAuto
                                    else !state.session.zoneAuto && state.session.zone == z
                                    OutlinedButton(
                                        onClick = { onZone(z) },
                                        modifier = Modifier.height(36.dp),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            containerColor = if (selected) MiOrangeSoft else Color.Transparent,
                                        ),
                                    ) { Text(if (z == UnlockApi.ZONE_AUTO) tr("Авто", "Auto", "自动") else zoneLabel(z), fontSize = 13.sp) }
                                }
                            }
                        }
                        SketchCard {
                            SectionTitle("03", tr("ПРОКСИ ДЛЯ РАЗБЛОКИРОВКИ", "UNLOCK PROXY", "解锁代理"))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { onProxy(ProxySettings(type = ProxyType.NONE)) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = if (state.proxy.type == ProxyType.NONE) MiOrangeSoft else Color.Transparent,
                                    ),
                                ) { Text(tr("ВЫКЛ", "OFF", "关闭")) }
                                OutlinedButton(
                                    onClick = { onProxy(state.proxy.copy(type = ProxyType.HTTP)) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = if (state.proxy.type == ProxyType.HTTP) MiOrangeSoft else Color.Transparent,
                                    ),
                                ) { Text("HTTP") }
                            }
                            if (state.proxy.type == ProxyType.HTTP) {
                                Spacer(Modifier.height(10.dp))
                                OutlinedTextField(host, { host = it }, label = { Text(tr("IP или хост", "IP or host", "IP 或主机")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(port, { port = it.filter(Char::isDigit) }, label = { Text(tr("Порт", "Port", "端口")) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(user, { user = it }, label = { Text(tr("Логин", "Username", "用户名")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(pass, { pass = it }, label = { Text(tr("Пароль", "Password", "密码")) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                                Spacer(Modifier.height(10.dp))
                                Button(
                                    onClick = {
                                        onProxy(
                                            ProxySettings(
                                                type = ProxyType.HTTP,
                                                host = host.trim(),
                                                port = port.toIntOrNull() ?: 0,
                                                username = user.trim(),
                                                password = pass,
                                            ),
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = MiOrange),
                                ) { Text(tr("СОХРАНИТЬ", "SAVE", "保存")) }
                            }
                        }
                    }
                    Text(
                        "${tr("Версия", "Version", "版本")} ${BuildConfig.VERSION_NAME}",
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        color = MaterialTheme.colorScheme.secondary,
                        textAlign = TextAlign.Center,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}

@Composable
fun zoneLabel(zone: String): String = when (zone) {
    UnlockApi.ZONE_CHINA -> tr("Китай", "China", "中国")
    UnlockApi.ZONE_RUSSIA -> tr("Россия", "Russia", "俄罗斯")
    UnlockApi.ZONE_INDIA -> tr("Индия", "India", "印度")
    UnlockApi.ZONE_EUROPE -> tr("Европа", "Europe", "欧洲")
    else -> tr("Сингапур", "Singapore", "新加坡")
}
