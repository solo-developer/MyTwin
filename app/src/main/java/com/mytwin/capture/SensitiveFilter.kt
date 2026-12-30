package com.mytwin.capture

/** Spots one-time codes so they are never stored or sent to an AI provider. */
object SensitiveFilter {
    private val codeWords = Regex(
        """\b(otp|one[- ]?time|passcode|verification|verify|security code|login code|auth(entication)? code|2fa|pin|code is|your code)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val code = Regex("""(?<![\d.,])(\d{4,8}|\d{3}[- ]\d{3}|[A-Z]-\d{4,8})(?![\d.,]*\d)""")

    fun looksLikeOneTimeCode(text: String): Boolean =
        codeWords.containsMatchIn(text) && code.containsMatchIn(text)
}
