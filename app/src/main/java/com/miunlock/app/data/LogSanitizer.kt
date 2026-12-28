package com.miunlock.app.data

/**
 * Убирает из текста журнала значения токенов, паролей и cookie.
 *
 * Журнал копируют, сохраняют между запусками и отправляют в отчётах, поэтому
 * секреты не должны попадать в него даже случайно — из тела ответа, заголовка
 * Set-Cookie или сообщения исключения. Имена и длины оставляем: они помогают
 * понять, что сессия на месте, но восстановить её по ним нельзя.
 */
internal object LogSanitizer {

    /** Ключи, значения которых являются секретами сессии. */
    private const val SECRET_KEYS =
        "new_bbs_serviceToken|serviceToken|passToken|ssecurity|psecurity|cUserId|" +
            "deviceToken|device\\.token|access_token|refresh_token|token|password|passwd|pwd"

    /**
     * `token=abc`, `"serviceToken": "abc"`, `passToken: abc`.
     * Значения вида «16 симв.», «есть» и «нет» — это уже маскировка, их не трогаем.
     */
    private val assignment = Regex(
        """(?i)((?:["']?(?:$SECRET_KEYS)["']?\s*(?:=|:)\s*)(["']?))""" +
            """(?!(?:\d+\s*симв\.|есть\b|нет\b))([^\s,;&"'}\]\)]+)""",
    )

    /** Целиком прячем содержимое заголовков авторизации и cookie. */
    private val header = Regex("""(?i)\b(Set-Cookie|Cookie|Authorization)\s*[:=]\s*[^\r\n]+""")

    fun redact(text: String): String {
        if (text.isEmpty()) return text
        val withoutHeaders = header.replace(text) { "${it.groupValues[1]}: …" }
        return assignment.replace(withoutHeaders) { "${it.groupValues[1]}…" }
    }
}
