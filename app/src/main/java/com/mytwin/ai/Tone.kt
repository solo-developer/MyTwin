package com.mytwin.ai

/**
 * How a reply can sound. [request] changes one draft with a tap, and is sent as if the user had typed it.
 * [always] describes the tone when the user picks it for every draft to one person.
 */
enum class Tone(val label: String, val request: String, val always: String) {
    FUNNY("Funny", "Make it funny, the way I'd joke with them.", "Funny, the way the owner jokes with them."),
    SARCASTIC("Sarcastic", "Make it sarcastic: dry and teasing, clearly joking, never mean.", "Sarcastic: dry and teasing, clearly joking, never mean."),
    EMOTIONAL("Emotional", "Make it emotional: open and heartfelt, so they can tell I mean it.", "Emotional: open and heartfelt, so they can tell the owner means it."),
    EMOTIONAL_THEN_FUNNY(
        "Emotional, then funny", "Start emotional and heartfelt, then end on something funny that lightens it.",
        "Emotional and heartfelt at first, then something funny at the end that lightens it.",
    ),
    WARMER("Warmer", "Make it warmer.", "Warmer than the owner usually writes."),
    FORMAL("More formal", "Make it more formal.", "More formal than the owner usually writes."),
    SHORTER("Shorter", "Make it shorter.", "Shorter than the owner usually writes."),
    ;

    /** Adds what the user typed but hasn't submitted, so "yes, but after 6" and a tone take one tap. */
    fun with(typed: String): String = listOf(typed.trim(), request).filter { it.isNotEmpty() }.joinToString("\n")
}
