package com.mytwin.ai

/** One-tap changes to how a draft sounds. [request] is sent as if the user had typed it. */
enum class Tone(val label: String, val request: String) {
    FUNNY("Funny", "Make it funny, the way I'd joke with them."),
    SARCASTIC("Sarcastic", "Make it sarcastic: dry and teasing, clearly joking, never mean."),
    EMOTIONAL("Emotional", "Make it emotional: open and heartfelt, so they can tell I mean it."),
    EMOTIONAL_THEN_FUNNY("Emotional, then funny", "Start emotional and heartfelt, then end on something funny that lightens it."),
    WARMER("Warmer", "Make it warmer."),
    FORMAL("More formal", "Make it more formal."),
    SHORTER("Shorter", "Make it shorter."),
    ;

    /** Adds what the user typed but hasn't submitted, so "yes, but after 6" and a tone take one tap. */
    fun with(typed: String): String = listOf(typed.trim(), request).filter { it.isNotEmpty() }.joinToString("\n")
}
