package com.miunlock.app.data

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Формат внутреннего хранилища журнала. */
class LogCodecTest {

    private val events = listOf(
        DebugEvent(Instant.parse("2026-01-02T10:11:12.345Z"), LogLevel.INFO, LogTag.APP, "старт"),
        DebugEvent(Instant.parse("2026-01-02T10:11:13.345Z"), LogLevel.WARN, LogTag.API, "строка\nс переводом и \"кавычками\" 😀"),
        DebugEvent(Instant.parse("2026-01-02T10:11:14.345Z"), LogLevel.ERROR, LogTag.AUTH, "ошибка с обратным слэшем \\ и токеном serviceToken=SECRET"),
    )

    @Test
    fun `кодирование и декодирование сохраняют события`() {
        val restored = LogCodec.decode(LogCodec.encode(events))
        assertEquals(events.size, restored.size)
        assertEquals(events[0].time, restored[0].time)
        assertEquals(events[0].level, restored[0].level)
        assertEquals(events[0].tag, restored[0].tag)
        assertEquals(events[0].message, restored[0].message)
        assertTrue(restored[1].message.contains("😀"))
    }

    @Test
    fun `секрет в старом сохранённом сообщении вычищается при чтении`() {
        val raw = LogCodec.encode(events)
        val restored = LogCodec.decode(raw)
        assertFalse(restored[2].message.contains("SECRET"))
        assertTrue(restored[2].message.contains("serviceToken=…"))
    }

    @Test
    fun `битые данные не ломают загрузку`() {
        assertEquals(emptyList<DebugEvent>(), LogCodec.decode(null))
        assertEquals(emptyList<DebugEvent>(), LogCodec.decode(""))
        assertEquals(emptyList<DebugEvent>(), LogCodec.decode("не json"))
    }

    @Test
    fun `неизвестные записи пропускаются`() {
        val broken = """{"version":1,"events":[{"time":1,"level":"NOPE","tag":"APP","message":"x"},
            {"time":2,"level":"INFO","tag":"APP","message":"ok"}]}"""
        val restored = LogCodec.decode(broken)
        assertEquals(1, restored.size)
        assertEquals("ok", restored.single().message)
    }
}
