package com.miunlock.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Секреты не должны попадать в журнал ни из своих строк, ни из чужих ответов. */
class LogSanitizerTest {

    @Test
    fun `значения токенов и cookie заменяются`() {
        val cases = listOf(
            "serviceToken=SECRET_APPLY_TOKEN",
            "passToken=SECRET_PASS_TOKEN",
            "ssecurity: SECRET_SSECURITY",
            "\"token\":\"SECRET_JSON_TOKEN\"",
            "device.token=SECRET_DEVICE_TOKEN",
            "cUserId=SECRET_CUSER",
            "password=SECRET_PASSWORD",
            "access_token=SECRET_ACCESS",
        )
        cases.forEach { input ->
            val output = LogSanitizer.redact(input)
            assertFalse("утекло из: $input → $output", output.contains("SECRET_"))
            assertTrue("не замаскировано: $input → $output", output.contains("…"))
        }
    }

    @Test
    fun `заголовки авторизации и cookie скрываются целиком`() {
        val cases = listOf(
            "Cookie: passToken=one; serviceToken=two",
            "Set-Cookie: passToken=one; Path=/; HttpOnly",
            "Authorization: Bearer SECRET_BEARER",
        )
        cases.forEach { input ->
            val output = LogSanitizer.redact(input)
            assertFalse("утекло из: $input → $output", output.contains("one") || output.contains("two") || output.contains("SECRET_BEARER"))
            assertTrue("не замаскировано: $input → $output", output.contains("…"))
        }
    }

    @Test
    fun `безопасные длины и текст ошибок не меняются`() {
        val safe = listOf(
            "apply.token=16 симв.",
            "unlock.ssecurity=16 симв.",
            "Сначала укажите serviceToken и deviceId",
            "токен 3 симв., устройство на связи",
            "Mi Community session exchanged",
        )
        safe.forEach { input ->
            assertEquals(input, LogSanitizer.redact(input))
        }
    }

    @Test
    fun `пустая строка остаётся пустой`() {
        assertEquals("", LogSanitizer.redact(""))
    }
}
