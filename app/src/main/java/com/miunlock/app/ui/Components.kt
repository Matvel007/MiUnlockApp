package com.miunlock.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.miunlock.app.R
import com.miunlock.app.data.DebugLog
import com.miunlock.app.data.LogLevel
import com.miunlock.app.data.LogTag
import com.miunlock.app.ui.theme.MiOrange
import com.miunlock.app.ui.theme.MiOrangeSoft
import kotlinx.coroutines.delay

/** Общие элементы оформления. Вынесены из MainActivity, чтобы не дублировать в новых экранах. */

@Composable
fun PaperBackground() {
    val color = MaterialTheme.colorScheme.outline.copy(alpha = .07f)
    Canvas(Modifier.fillMaxSize()) {
        var y = 28f
        while (y < size.height) {
            drawLine(color, Offset(0f, y), Offset(size.width, y), 1f)
            y += 34f
        }
    }
}

@Composable
fun SketchCard(container: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().border(
            1.4.dp,
            MaterialTheme.colorScheme.outline.copy(alpha = .55f),
            RoundedCornerShape(22.dp),
        ),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = container ?: MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.padding(17.dp), content = content)
    }
}

@Composable
fun SectionTitle(number: String, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 10.dp)) {
        Box(Modifier.size(34.dp).background(MiOrange, CircleShape), contentAlignment = Alignment.Center) {
            Text(number, color = Color.White, fontWeight = FontWeight.Black, fontSize = 12.sp)
        }
        Spacer(Modifier.width(10.dp))
        Text(title, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
    }
}

/** Живая волнистая линия — разделитель. */
@Composable
fun DoodleDivider(modifier: Modifier = Modifier, height: Int = 64) {
    val outlineColor = MaterialTheme.colorScheme.outline.copy(alpha = .55f)
    val transition = rememberInfiniteTransition(label = "divider")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2).toFloat(),
        animationSpec = infiniteRepeatable(tween(1700, easing = LinearEasing)),
        label = "wavePhase",
    )
    Canvas(modifier.width(20.dp).height(height.dp)) {
        val x = size.width / 2
        val path = Path().apply {
            moveTo(x, 0f)
            var y = 0f
            while (y < size.height) {
                lineTo(x + kotlin.math.sin((y / 9f - phase).toDouble()).toFloat() * 2.3f, y)
                y += 2f
            }
        }
        drawPath(path, outlineColor, style = Stroke(2f))
    }
}

/** Горизонтальный вариант того же разделителя. */
@Composable
fun DoodleDividerHorizontal(height: Int = 18) {
    val outlineColor = MaterialTheme.colorScheme.outline.copy(alpha = .55f)
    val transition = rememberInfiniteTransition(label = "dividerH")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2).toFloat(),
        animationSpec = infiniteRepeatable(tween(1700, easing = LinearEasing)),
        label = "wavePhaseH",
    )
    Canvas(Modifier.fillMaxWidth().height(height.dp)) {
        val y = size.height / 2
        val path = Path().apply {
            moveTo(0f, y)
            var x = 0f
            while (x < size.width) {
                lineTo(x, y + kotlin.math.sin((x / 9f - phase).toDouble()).toFloat() * 2.3f)
                x += 2f
            }
        }
        drawPath(path, outlineColor, style = Stroke(2f))
    }
}

/** Одна высота верхней панели на всех экранах: при переходах шапка не «прыгает». */
internal val TopBarHeight = 56.dp

/**
 * Общая верхняя панель: заголовок, стрелка «назад» и значки действий.
 *
 * Отделена от прокручиваемого содержимого — шапка главного меню и разделов
 * стоит на одном уровне и не уезжает вместе со списком.
 */
@Composable
fun AppTopBar(
    title: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().height(TopBarHeight).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) { BackArrow() }
            } else if (title != null) {
                Spacer(Modifier.width(12.dp))
            }
            if (title != null) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 4.dp, end = 4.dp),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            actions()
        }
        DoodleDividerHorizontal(height = 8)
    }
}

/** Выбор языка: флаги в один ряд, выбранный подсвечен. */
@Composable
fun LanguagePicker(language: String, onSelect: (String) -> Unit) {
    val options = listOf("ru" to "🇷🇺", "en" to "🇬🇧", "zh" to "🇨🇳", "uk" to "🇺🇦")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (code, flag) ->
            OutlinedButton(
                onClick = { onSelect(code) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (language == code) MiOrangeSoft else Color.Transparent,
                ),
            ) { Text(flag, fontSize = 22.sp) }
        }
    }
}

/** Шапка режима подачи заявки: одни и те же действия, что и в разблокировке. */
@Composable
fun RowScope.ModeActions(
    onConsole: () -> Unit,
    onSettings: () -> Unit,
    onGitHub: () -> Unit,
    onForum: () -> Unit,
) {
    ForumButton(onClick = onForum)
    GithubButton(onClick = onGitHub)
    IconButton(onClick = onConsole) { ConsoleIcon(MaterialTheme.colorScheme.onSurface) }
    IconButton(onClick = onSettings) { GearIcon() }
}

@Composable
fun ConsoleIcon(color: Color) {
    Canvas(Modifier.size(27.dp)) {
        drawLine(color, Offset(size.width * .25f, size.height * .25f), Offset(size.width * .10f, size.height * .50f), 3.8f, StrokeCap.Round)
        drawLine(color, Offset(size.width * .10f, size.height * .50f), Offset(size.width * .25f, size.height * .75f), 3.8f, StrokeCap.Round)
        drawLine(color, Offset(size.width * .46f, size.height * .78f), Offset(size.width * .66f, size.height * .22f), 3.8f, StrokeCap.Round)
        drawLine(color, Offset(size.width * .76f, size.height * .76f), Offset(size.width * .91f, size.height * .76f), 3.8f, StrokeCap.Round)
    }
}

/** Значок GitHub с мягким «дыханием», как в шапке режима заявки. */
@Composable
fun GithubButton(onClick: () -> Unit) {
    val transition = rememberInfiniteTransition(label = "github")
    val scale by transition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(tween(1800), RepeatMode.Reverse),
        label = "githubScale",
    )
    IconButton(onClick = onClick) {
        Icon(
            painterResource(R.drawable.ic_github),
            contentDescription = "GitHub",
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(29.dp).graphicsLayer { scaleX = scale; scaleY = scale },
        )
    }
}

/** Значок 4PDA в той же манере, что и GitHub: тот же размер, тинт и «дыхание». */
@Composable
fun ForumButton(onClick: () -> Unit) {
    val transition = rememberInfiniteTransition(label = "forum")
    val scale by transition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(tween(1800), RepeatMode.Reverse),
        label = "forumScale",
    )
    IconButton(onClick = onClick) {
        Icon(
            painterResource(R.drawable.ic_4pda),
            contentDescription = "4PDA",
            tint = MaterialTheme.colorScheme.onSurface,
            // Надпись легче залитого глифа GitHub: чуть крупнее, чтобы вес совпал.
            modifier = Modifier.size(32.dp).graphicsLayer { scaleX = scale; scaleY = scale },
        )
    }
}

/** Стрелка «назад» для заголовков экранов. */
@Composable
fun BackArrow() {
    val color = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.size(24.dp)) {
        drawLine(color, Offset(size.width * .62f, size.height * .22f), Offset(size.width * .32f, size.height * .50f), 3.2f, StrokeCap.Round)
        drawLine(color, Offset(size.width * .32f, size.height * .50f), Offset(size.width * .62f, size.height * .78f), 3.2f, StrokeCap.Round)
    }
}

/** Шестерёнка настроек: восемь трапециевидных зубцов, обод и отверстие в ступице. */
@Composable
fun GearIcon() {
    val color = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.size(24.dp)) {
        val c = Offset(size.width / 2, size.height / 2)
        val w = size.width
        val rOuter = w * 0.30f
        val toothH = w * 0.13f
        val base = w * 0.26f
        val top = w * 0.15f
        repeat(8) { i ->
            rotate(i * 45f, c) {
                val path = Path().apply {
                    moveTo(c.x - base / 2, c.y - rOuter)
                    lineTo(c.x - top / 2, c.y - rOuter - toothH)
                    lineTo(c.x + top / 2, c.y - rOuter - toothH)
                    lineTo(c.x + base / 2, c.y - rOuter)
                    close()
                }
                drawPath(path, color)
            }
        }
        drawCircle(color, radius = rOuter - w * 0.03f, center = c, style = Stroke(w * 0.13f))
        drawCircle(color, radius = w * 0.085f, center = c, style = Stroke(w * 0.075f))
    }
}

@Composable
fun ConsoleScreen(onBack: () -> Unit) {
    val events by DebugLog.events.collectAsState()
    val clipboard = LocalClipboardManager.current
    val language = LocalLanguage.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1800)
            copied = false
        }
    }
    Box(Modifier.fillMaxSize()) {
        PaperBackground()
        Column(Modifier.fillMaxSize()) {
            AppTopBar(
                title = tr("Консоль", "Console", "日志"),
                onBack = onBack,
            ) {
                TextButton(onClick = { DebugLog.clear() }) {
                    Text(tr("ОЧИСТИТЬ", "CLEAR", "清空"), fontWeight = FontWeight.Black, color = MiOrange)
                }
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
            item {
                Button(
                    onClick = {
                        val text = DebugLog.exportText()
                        clipboard.setText(AnnotatedString(text))
                        copied = true
                        DebugLog.add(
                            LogLevel.INFO,
                            LogTag.UI,
                            "лог скопирован в буфер: ${text.length} символов",
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(
                        if (copied) {
                            tr("СКОПИРОВАНО", "COPIED", "已复制")
                        } else {
                            tr("КОПИРОВАТЬ ВЕСЬ ЛОГ", "COPY FULL LOG", "复制完整日志")
                        },
                    )
                }
                Text(
                    tr(
                        "Событий: ",
                        "Events: ",
                        "记录数：",
                    ) + "${events.size}" + tr(
                        ". В копию попадает шапка с моделью, версией Android и сборкой.",
                        ". The copy includes a header with model, Android version and build.",
                        "。复制内容包含机型、Android 版本及应用构建信息。",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            if (events.isEmpty()) {
                item { Text(tr("Событий пока нет", "No events yet", "暂无日志记录"), color = MaterialTheme.colorScheme.secondary) }
            } else {
                items(events.reversed()) { event ->
                    val message = localizedDebugMessage(event.message, language)
                    val tint = when (event.level) {
                        LogLevel.ERROR -> Color(0xFFFF6B5E)
                        LogLevel.WARN -> Color(0xFFFFB74D)
                        LogLevel.TRACE -> Color(0xFF8C8C8C)
                        LogLevel.INFO -> MiOrange
                    }
                    SketchCard(container = Color(0xFF1E1E1E)) {
                        Row {
                            Text(
                                DebugLog.formatTime(event),
                                color = MiOrange,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "${event.level.letter} ${event.tag.label}",
                                color = tint,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(
                            message,
                            color = Color(0xFFF5F5F5),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            modifier = Modifier.clickable { clipboard.setText(AnnotatedString(message)) },
                        )
                    }
                }
            }
            }
        }
    }
}

fun localizedDebugMessage(message: String, language: String): String {
    if (language == "zh") {
        return when {
            message == "Журнал очищен" -> "日志已清空"
            message == "Запуск проверки" || message == "Запуск проверки аккаунта" -> "开始检查账号"
            message == "Запуск фоновой подачи заявки" -> "启动后台申请任务"
            message == "Проверка HTTP прокси" -> "正在测试 HTTP 代理"
            message == "Прокси подключён" -> "代理已连接"
            message == "Фоновая задача отменена" -> "后台任务已取消"
            message.startsWith("Ошибка прокси: ") -> "代理错误：${message.removePrefix("Ошибка прокси: ")}"
            message.startsWith("Ошибка проверки: ") -> "检查错误：${message.removePrefix("Ошибка проверки: ")}"
            message == "Xiaomi state request через HTTP proxy" -> "通过 HTTP 代理请求小米账号状态"
            message == "Xiaomi state request через без прокси" -> "直连请求小米账号状态（无代理）"
            message.startsWith("Авто-смещение") -> message
                .replace("Авто-смещение", "自动提前量")
                .replace("не посчитано — беру сохранённое", "未计算 — использую сохранённое")
                .replace("мс", "ms")
            message.startsWith("Смещение: ") -> message
                .replace("Смещение", "提前量")
                .replace("быстрый RTT / 2 − запас", "最短 RTT / 2 − 余量")
                .replace("быстрая половина RTT / 2 + запас", "较快一半 RTT / 2 + 余量")
                .replace("мс", "ms")
            message.startsWith("Сервис: ") -> message
                .replace("Сервис:", "服务：")
                .replace("Проверяю состояние аккаунта…", "正在检查账号状态…")
                .replace("Ожидаю окно подачи", "正在等待申请窗口")
                .replace("Прогреваю соединение…", "正在预热连接…")
                .replace("Отправляю заявку…", "正在提交申请…")
                .replace("Сетевая попытка", "网络重试")
                .replace("ошибка выполнения", "执行错误")
                .replace("Остановлено пользователем", "用户已停止")
                .replace("Остановлено", "已停止")
            else -> message
        }
    }
    if (language == "uk") {
        return when {
            message == "Журнал очищен" -> "Журнал очищено"
            message == "Запуск проверки" || message == "Запуск проверки аккаунта" -> "Запуск перевірки акаунта"
            message == "Запуск фоновой подачи заявки" -> "Запуск фонового подання заявки"
            message == "Проверка HTTP прокси" -> "Перевірка HTTP прокси"
            message == "Прокси подключён" -> "Проксі підключений"
            message == "Фоновая задача отменена" -> "Фонове завдання скасовано"
            message.startsWith("Ошибка прокси: ") -> "Помилка проксі: ${message.removePrefix("Ошибка прокси: ")}"
            message.startsWith("Ошибка проверки: ") -> "Помилка перевірки: ${message.removePrefix("Ошибка проверки: ")}"
            message == "Xiaomi state request через HTTP proxy" -> "Запит стану Xiaomi через HTTP проксі"
            message == "Xiaomi state request через без прокси" -> "Запит стану Xiaomi без проксі"
            message.startsWith("Авто-смещение") -> message
                .replace("Авто-смещение", "Авто-випередження")
                .replace("не посчитано — беру сохранённое", "не розраховано — беру збережене")
            message.startsWith("Смещение: ") -> message
                .replace("Смещение", "Випередження")
                .replace("быстрый RTT / 2 − запас", "швидкий RTT / 2 − запас")
                .replace("быстрая половина RTT / 2 + запас", "швидка половина RTT / 2 + запас")
            message.startsWith("Сервис: ") -> message
                .replace("Сервис:", "Служба:")
                .replace("Проверяю состояние аккаунта…", "Перевіряю стан акаунта…")
                .replace("Проверяю фактический статус аккаунта…", "Перевіряю фактичний статус акаунта…")
                .replace("Ожидаю окно подачи", "Очікую вікно подання")
                .replace("Прогреваю соединение…", "Прогріваю з'єднання…")
                .replace("Отправляю заявку…", "Надсилаю заявку…")
                .replace("Сетевая попытка", "Мережева спроба")
                .replace("Нет интернета. Включите сеть до отправки.", "Немає інтернету. Увімкніть мережу до надсилання.")
                .replace("Ответа ещё нет. Через минуту проверю снова…", "Відповіді ще немає. За хвилину перевірю знову…")
                .replace("ошибка выполнения", "помилка виконання")
                .replace("Остановлено пользователем", "Зупинено користувачем")
                .replace("Остановлено", "Зупинено")
            else -> message
        }
    }
    if (language != "en") return message
    return when {
        message == "Журнал очищен" -> "Log cleared"
        message == "Запуск проверки аккаунта" -> "Account check started"
        message == "Запуск фоновой подачи заявки" -> "Background application started"
        message == "Проверка HTTP прокси" -> "HTTP proxy check started"
        message == "Прокси подключён" -> "Proxy connected"
        message == "Фоновая задача отменена" -> "Background task cancelled"
        message.startsWith("Ошибка прокси: ") -> "Proxy error: ${message.removePrefix("Ошибка прокси: ")}"
        message.startsWith("Ошибка проверки: ") -> "Check error: ${message.removePrefix("Ошибка проверки: ")}"
        message == "Xiaomi state request через HTTP proxy" -> "Xiaomi state request through HTTP proxy"
        message == "Xiaomi state request через без прокси" -> "Xiaomi state request without proxy"
        message.startsWith("Авто-смещение") -> message
            .replace("Авто-смещение", "Auto advance")
            .replace("не посчитано — беру сохранённое", "not calculated — using saved")
            .replace("мс", "ms")
        message.startsWith("Смещение: ") -> message
            .replace("Смещение", "Advance")
            .replace("быстрый RTT / 2 − запас", "fastest RTT / 2 − margin")
            .replace("быстрая половина RTT / 2 + запас", "fast half RTT / 2 + margin")
        message.startsWith("Проверка завершена: ") -> message
            .replace("Проверка завершена", "Check complete")
            .replace("смещение", "advance")
            .replace("код", "code")
        message.startsWith("Сервис: ") -> message
            .replace("Проверяю состояние аккаунта…", "Checking account state…")
            .replace("Ожидаю окно подачи", "Waiting for application window")
            .replace("Прогреваю соединение…", "Warming up connection…")
            .replace("Отправляю заявку…", "Submitting application…")
            .replace("Сетевая попытка", "Network attempt")
            .replace("ошибка выполнения", "execution error")
            .replace("Остановлено пользователем", "Stopped by user")
            .replace("Остановлено", "Stopped")
        else -> message
    }
}
