package com.miunlock.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Журнал должен переживать закрытие приложения и падение. */
class DebugLogPersistenceTest {

    private class MemoryStorage(var json: String? = null) : LogPersistence {
        val writes = mutableListOf<Boolean>()

        override fun load(): String? = json

        override fun save(json: String, sync: Boolean) {
            this.json = json
            writes += sync
        }
    }

    @Before
    fun setUp() {
        DebugLog.attachPersistence(null)
    }

    @Test
    fun `события переживают перезапуск`() {
        val storage = MemoryStorage()
        DebugLog.attachPersistence(storage)
        DebugLog.add("первое событие")
        DebugLog.add(LogLevel.WARN, LogTag.API, "второе событие")

        // Имитация нового процесса: старые события в памяти пропали, хранилище осталось.
        DebugLog.attachPersistence(null)
        assertTrue(DebugLog.events.value.isEmpty())

        DebugLog.attachPersistence(storage)
        assertEquals(
            listOf("первое событие", "второе событие"),
            DebugLog.events.value.map { it.message },
        )
        assertEquals(listOf(LogLevel.INFO, LogLevel.WARN), DebugLog.events.value.map { it.level })
    }

    @Test
    fun `очистка стирает сохранённый журнал`() {
        val storage = MemoryStorage()
        DebugLog.attachPersistence(storage)
        DebugLog.add("будет удалено")
        DebugLog.clear()

        DebugLog.attachPersistence(null)
        DebugLog.attachPersistence(storage)
        assertTrue(DebugLog.events.value.isEmpty())
    }

    @Test
    fun `токены не попадают ни в события, ни в хранилище`() {
        val storage = MemoryStorage()
        DebugLog.attachPersistence(storage)
        DebugLog.add("serviceToken=SECRET_TOKEN passToken=SECRET_COOKIE")
        DebugLog.add(LogLevel.ERROR, LogTag.AUTH, "Set-Cookie: passToken=SECRET_HEADER; Path=/")

        assertTrue(DebugLog.events.value.none { it.message.contains("SECRET_") })
        assertTrue(!(storage.json ?: "").contains("SECRET_"))
        assertTrue(DebugLog.events.value.first().message.contains("serviceToken=…"))
    }

    @Test
    fun `краш сохраняется синхронно и виден после перезапуска`() {
        val storage = MemoryStorage()
        DebugLog.attachPersistence(storage)
        DebugLog.add("до падения")
        DebugLog.recordCrash(
            Thread("main"),
            IllegalStateException("boom password=SECRET_PASSWORD"),
        )

        assertEquals(true, storage.writes.lastOrNull())
        val crash = DebugLog.events.value.last()
        assertEquals(LogLevel.ERROR, crash.level)
        assertTrue(crash.message.contains("прошлый запуск завершился падением"))
        assertTrue(crash.message.contains("boom"))
        assertFalse(crash.message.contains("SECRET_PASSWORD"))

        DebugLog.attachPersistence(null)
        DebugLog.attachPersistence(storage)
        assertTrue(DebugLog.events.value.any { it.message.contains("boom") })
        assertTrue(DebugLog.events.value.any { it.message == "до падения" })
    }

    @Test
    fun `flush дожимает отложенную запись синхронно`() {
        val storage = MemoryStorage()
        DebugLog.attachPersistence(storage)
        DebugLog.add("событие")
        assertEquals(false, storage.writes.lastOrNull())

        DebugLog.flush()
        assertEquals(true, storage.writes.lastOrNull())
    }
}
