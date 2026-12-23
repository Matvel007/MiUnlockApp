package com.miunlock.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.miunlock.app.domain.defaultLanguage

val LocalLanguage = staticCompositionLocalOf { defaultLanguage() }

fun pickLang(language: String, ru: String, en: String, zh: String = en): String = when (language) {
    "en" -> en
    "zh" -> zh
    "uk" -> Ukrainian.translate(ru) ?: en
    else -> ru
}

@Composable
fun tr(ru: String, en: String, zh: String = en): String = pickLang(LocalLanguage.current, ru, en, zh)
