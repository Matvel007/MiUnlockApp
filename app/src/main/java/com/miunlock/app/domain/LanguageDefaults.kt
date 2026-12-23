package com.miunlock.app.domain

import java.util.Locale

/**
 * Язык интерфейса по умолчанию, если пользователь ещё не выбирал его вручную.
 * Русская, китайская и украинская системные локали дают свой язык, все остальные — английский.
 */
fun defaultLanguage(locale: Locale = Locale.getDefault()): String =
    when (locale.language.lowercase(Locale.ROOT)) {
        "ru" -> "ru"
        "zh" -> "zh"
        "uk" -> "uk"
        else -> "en"
    }
