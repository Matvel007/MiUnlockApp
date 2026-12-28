package com.miunlock.app.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.util.Log
import com.miunlock.app.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Хранилище журнала. Вынесено интерфейсом, чтобы переживание перезапуска проверялось тестом. */
internal interface LogPersistence {
    fun load(): String?
    fun save(json: String, sync: Boolean)
}

private class SharedPreferencesLogPersistence(
    private val prefs: SharedPreferences,
) : LogPersistence {
    override fun load(): String? = prefs.getString(KEY_EVENTS, null)

    override fun save(json: String, sync: Boolean) {
        val editor = prefs.edit().putString(KEY_EVENTS, json)
        if (sync) editor.commit() else editor.apply()
    }

    private companion object {
        const val KEY_EVENTS = "events_v1"
    }
}

/** Важность события. В экспорте обозначается одной буквой: T, I, W, E. */
enum class LogLevel(val letter: Char) {
    TRACE('T'),
    INFO('I'),
    WARN('W'),
    ERROR('E'),
}

/** Раздел, к которому относится событие: по нему удобно искать в длинном логе. */
enum class LogTag(val label: String) {
    APP("app"),
    UI("ui"),
    USB("usb"),
    FASTBOOT("fb"),
    API("api"),
    AUTH("auth"),
}

data class DebugEvent(
    val time: Instant,
    val level: LogLevel,
    val tag: LogTag,
    val message: String,
)

/**
 * Журнал для диагностики. Держит подробные события и умеет отдать их одним
 * текстом вместе с шапкой устройства — чтобы человек мог прислать лог целиком,
 * а не пересказывать, что видел на экране.
 */
object DebugLog {

    /** С запасом: подробный лог fastboot быстро растёт. */
    private const val MAX_EVENTS = 3_000

    /** Ограничение по объёму, чтобы копирование не превращалось в мегабайты. */
    private const val MAX_CHARS = 300_000

    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
    private val stampFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    private val lock = Any()

    private val _events = MutableStateFlow<List<DebugEvent>>(emptyList())
    val events = _events.asStateFlow()

    @Volatile
    private var persistence: LogPersistence? = null

    /** Что сейчас открыто: нужно в шапке лога, чтобы понять, о каком режиме речь. */
    @Volatile
    private var mode: String = "app"

    /** Выбранный язык интерфейса: от него зависит, на каком языке тексты в логе. */
    @Volatile
    private var uiLanguage: String = "ru"

    /**
     * Краткие данные сессии для сопоставления запросов: без токенов и cookie.
     * Заполняются перед обращением к серверу и попадают в экспорт.
     */
    @Volatile
    private var authDump: String = ""

    /** Подключает внутреннее хранилище и восстанавливает журнал прошлого запуска. */
    fun init(context: Context) {
        attachPersistence(
            SharedPreferencesLogPersistence(
                context.getSharedPreferences("mi_unlock_log", Context.MODE_PRIVATE),
            ),
        )
    }

    /** Для тестов: null сбрасывает журнал и отключает сохранение. */
    internal fun attachPersistence(storage: LogPersistence?) {
        synchronized(lock) {
            persistence = storage
            val loaded = if (storage == null) {
                authDump = ""
                emptyList()
            } else {
                runCatching { LogCodec.decode(storage.load()) }.getOrDefault(emptyList())
            }
            _events.value = limit(loaded)
        }
    }

    fun setAuthDump(value: String) {
        authDump = LogSanitizer.redact(value)
    }

    fun setMode(value: String) {
        mode = value
    }

    fun setLanguage(value: String) {
        uiLanguage = value
    }

    fun add(message: String) = add(LogLevel.INFO, LogTag.APP, message)

    fun add(level: LogLevel, tag: LogTag, message: String) {
        val clean = LogSanitizer.redact(message)
        val event = DebugEvent(Instant.now(), level, tag, clean)
        synchronized(lock) {
            val next = limit(_events.value + event)
            _events.value = next
            // apply() не блокирует поток, а падение и уход в фон дожимают запись
            // через flush() / recordCrash().
            persist(next, sync = false)
        }
        val line = "[${tag.label}] $clean"
        when (level) {
            LogLevel.ERROR -> Log.e(TAG, line)
            LogLevel.WARN -> Log.w(TAG, line)
            LogLevel.TRACE -> Log.v(TAG, line)
            LogLevel.INFO -> Log.i(TAG, line)
        }
    }

    fun trace(tag: LogTag, message: String) = add(LogLevel.TRACE, tag, message)
    fun warn(tag: LogTag, message: String) = add(LogLevel.WARN, tag, message)
    fun error(tag: LogTag, message: String) = add(LogLevel.ERROR, tag, message)

    fun clear() {
        synchronized(lock) {
            _events.value = emptyList()
            persist(emptyList(), sync = true)
        }
        Log.i(TAG, "Журнал очищен")
    }

    /** Дожимает отложенную запись, например когда приложение уходит в фон. */
    fun flush() {
        synchronized(lock) {
            persist(_events.value, sync = true)
        }
    }

    /**
     * Записывает падение в журнал и сразу сохраняет его на диск: процесс может
     * завершиться раньше, чем отработает обычная асинхронная запись.
     */
    fun recordCrash(thread: Thread, error: Throwable) {
        val stack = LogSanitizer.redact(error.stackTraceToString())
        val message = buildString {
            appendLine("прошлый запуск завершился падением: ${thread.name}")
            appendLine("--- crash ---")
            append(stack)
        }.trimEnd()
        val event = DebugEvent(Instant.now(), LogLevel.ERROR, LogTag.APP, message)
        synchronized(lock) {
            val next = limit(_events.value + event)
            _events.value = next
            persist(next, sync = true)
        }
        runCatching { Log.e(TAG, message) }
    }

    private fun persist(events: List<DebugEvent>, sync: Boolean) {
        val storage = persistence ?: return
        runCatching { storage.save(LogCodec.encode(events), sync) }
    }

    /** Держит журнал в тех же пределах, что и в памяти. */
    private fun limit(events: List<DebugEvent>): List<DebugEvent> {
        val capped = if (events.size > MAX_EVENTS) events.takeLast(MAX_EVENTS) else events
        return dropBySize(capped).toList()
    }

    /**
     * Весь лог одним текстом: шапка с устройством и сборкой, затем события
     * в прямом порядке. Именно это уходит в буфер обмена по кнопке.
     */
    fun exportText(): String {
        val header = listOf(
            "mode" to mode,
            "app" to "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            "ui" to uiLanguage,
            "model" to "${Build.MANUFACTURER} ${Build.MODEL}",
            "device" to "${Build.DEVICE} / ${Build.PRODUCT} / ${Build.BOARD}",
            "android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "abi" to Build.SUPPORTED_ABIS.joinToString(", "),
            "locale" to Locale.getDefault().toString(),
            "time" to Instant.now().atZone(ZoneId.systemDefault()).format(stampFormat),
            "events" to _events.value.size.toString(),
        )
        return buildLogText(header, _events.value, authDump)
    }

    /**
     * Сборка текста без обращения к системе: шапка парами «ключ — значение»,
     * затем события. Вынесено отдельно, чтобы формат можно было проверить тестом.
     */
    internal fun buildLogText(
        header: List<Pair<String, String>>,
        events: List<DebugEvent>,
        authDump: String = "",
        zone: ZoneId = ZoneId.systemDefault(),
    ): String = buildString {
        appendLine("=== MiUnlockApp log ===")
        header.forEach { (key, value) -> appendLine("$key: $value") }
        val cleanAuthDump = LogSanitizer.redact(authDump)
        if (cleanAuthDump.isNotBlank()) {
            appendLine("--- auth dump ---")
            appendLine(cleanAuthDump)
            appendLine("--- end auth dump ---")
        }
        appendLine("--- events ---")
        events.forEach { event ->
            val time = event.time.atZone(zone).format(timeFormat)
            val message = LogSanitizer.redact(event.message)
            appendLine("$time ${event.level.letter} ${event.tag.label.padEnd(4)} $message")
        }
    }

    /** Время события для отрисовки в консоли. */
    fun formatTime(event: DebugEvent): String =
        event.time.atZone(ZoneId.systemDefault()).format(timeFormat)

    /** Режет старые события, если лог перевалил за лимит по символам. */
    private fun dropBySize(events: List<DebugEvent>): List<DebugEvent> {
        var total = 0
        var index = events.size
        while (index > 0) {
            total += events[index - 1].message.length + 40
            if (total > MAX_CHARS) break
            index--
        }
        return if (index <= 0) events else events.subList(index, events.size)
    }

    private const val TAG = "MiUnlockDebug"
}
