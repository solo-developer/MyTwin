package com.mytwin.screen

/** Hides what people wrote while keeping the structure needed to build a reader. */
object LayoutMask {
    /** Interface words that show who sent a message. Everything else is masked. */
    private val keep = setOf(
        "you", "sent", "message", "messages", "seen", "delivered", "read", "replied", "reply",
        "to", "double", "tap", "hold", "at", "am", "pm", "today", "yesterday", "photo", "video",
        "voice", "call", "type", "send", "back", "active", "now", "ago",
    )
    private val word = Regex("""[\p{L}\p{M}]+""")
    private val digit = Regex("""\p{Nd}""")
    // Emoji and other symbols can be personal too.
    private val symbol = Regex("""[^\p{L}\p{M}\p{N}\s\p{P}]+""")

    fun mask(node: ScreenNode): ScreenNode = node.copy(
        // What a person typed is masked completely; only labels keep interface words.
        text = node.text?.let { maskText(it, keepWords = false) },
        description = node.description?.let { maskText(it, keepWords = true) },
        children = node.children.map(::mask),
    )

    fun maskText(value: String, keepWords: Boolean): String = value
        .replace(symbol, "*")
        .replace(digit, "9")
        .replace(word) { if (keepWords && it.value.lowercase() in keep) it.value else "x".repeat(it.value.length) }
}
