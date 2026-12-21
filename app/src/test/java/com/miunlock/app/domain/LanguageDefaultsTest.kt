package com.miunlock.app.domain

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

/** Язык по умолчанию берётся из системной локали, пока пользователь не выбрал свой. */
class LanguageDefaultsTest {

    @Test
    fun `русская локаль даёт русский`() {
        assertEquals("ru", defaultLanguage(Locale.forLanguageTag("ru-RU")))
    }

    @Test
    fun `китайская локаль даёт китайский`() {
        assertEquals("zh", defaultLanguage(Locale.forLanguageTag("zh-CN")))
    }

    @Test
    fun `английская локаль даёт английский`() {
        assertEquals("en", defaultLanguage(Locale.forLanguageTag("en-US")))
    }

    @Test
    fun `прочие локали дают английский`() {
        assertEquals("en", defaultLanguage(Locale.forLanguageTag("de-DE")))
    }
}
