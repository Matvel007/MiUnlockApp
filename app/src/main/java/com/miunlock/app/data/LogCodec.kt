package com.miunlock.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/**
 * Сериализация журнала для внутреннего хранилища приложения.
 * Формат с версией: старые записи можно будет прочитать после обновления.
 */
internal object LogCodec {

    private const val VERSION = 1

    fun encode(events: List<DebugEvent>): String {
        val array = JSONArray()
        events.forEach { event ->
            array.put(
                JSONObject()
                    .put("time", event.time.toEpochMilli())
                    .put("level", event.level.name)
                    .put("tag", event.tag.name)
                    .put("message", event.message),
            )
        }
        return JSONObject()
            .put("version", VERSION)
            .put("events", array)
            .toString()
    }

    fun decode(text: String?): List<DebugEvent> {
        if (text.isNullOrBlank()) return emptyList()
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return emptyList()
        val array = root.optJSONArray("events") ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            runCatching {
                DebugEvent(
                    time = Instant.ofEpochMilli(item.getLong("time")),
                    level = LogLevel.valueOf(item.getString("level")),
                    tag = LogTag.valueOf(item.getString("tag")),
                    // Старые версии могли сохранить секрет — чистим и при чтении.
                    message = LogSanitizer.redact(item.getString("message")),
                )
            }.getOrNull()
        }
    }
}
