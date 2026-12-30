package com.mytwin.ai

/**
 * Keeps emails and phone numbers away from the AI. [mask] swaps each one for a placeholder such as
 * "[number 1]", and [restore] puts the real ones back into the answer, on the phone.
 *
 * Use a new one for every request: "[number 1]" means nothing outside of it.
 *
 * When in doubt it hides, because a wrongly hidden order number is put back anyway. It can't catch
 * details written in words, or split over several messages.
 */
class ContactMask {
    private val placeholders = LinkedHashMap<String, String>()
    private var emails = 0
    private var numbers = 0

    /** Call this on the plain text, before it is cut or put into JSON: both can hide a number from the patterns. */
    fun mask(text: String): String {
        // A sender who types "[number 1]" must not get a real number put there.
        val own = withoutCounters(text)
        return numberOrDate.replace(email.replace(own) { placeholder(it.value) { "[email ${++emails}]" } }) {
            if (it.isDate) it.value else placeholder(it.value) { "[number ${++numbers}]" }
        }
    }

    private fun placeholder(value: String, new: () -> String) = placeholders.getOrPut(value, new)

    fun restore(text: String): String {
        if (placeholders.isEmpty()) return text
        val values = placeholders.entries.associate { (value, placeholder) -> placeholder to value }
        return counted.replace(text) { values["[${it.groupValues[1].lowercase()} ${it.groupValues[2]}]"] ?: it.value }
    }

    companion object {
        /** What may stand between the digits of one number, including the invisible marks chat apps add. */
        private const val GAP = """[ \u00A0\u202F\u2009\u200B-\u200F\u202A-\u202E\u2060-\u2069.\-\u2010-\u2015()/]{0,4}"""

        // \p{Nd} and not \d, which covers other scripts on Android but not in unit tests.
        // The counts are capped because an endless repetition could overflow the stack.
        private const val NUMBER = """(?:\((?=\+?\p{Nd}{1,5}\)))?\+?\p{Nd}(?:$GAP\p{Nd}){6,60}"""

        private const val YEAR = """(?:19|20)[0-9]{2}"""
        private const val DAY = """(?:0?[1-9]|[12][0-9]|3[01])"""
        /** Only if no more digits follow, other than a time: a phone number can start like a date. */
        private const val DATE = """(?:$YEAR([-/.])$DAY\2$DAY|$DAY([-/.])$DAY\3$YEAR)(?=[ ][0-9]{1,2}:[0-9]{2}|(?!$GAP\p{Nd}))"""
        private val numberOrDate = Regex("($DATE)|$NUMBER")
        private val MatchResult.isDate get() = groups[1] != null

        private const val NAME = """[\p{L}\p{M}\p{N}._%+\-]{1,64}"""
        private const val PART = """[\p{L}\p{M}\p{N}\-]{1,63}"""
        /** Also "name @ site.com", and payment ids such as name@bank. Not "meet@5pm". */
        private val email = Regex("""$NAME(?:[ \u00A0]?[@＠][ \u00A0]?$PART(?:\.$PART){0,6}\.\p{L}{2,24}|[@＠]\p{L}[\p{L}\p{M}\p{N}\-]{1,62})""")

        private val counted = Regex("""\[(number|email) ?([0-9]{1,4})]""", RegexOption.IGNORE_CASE)
        /** Broader than [counted], because an AI may translate the word. */
        private val leftover = Regex("""\[[^\[\]]{1,20}\p{Nd}{1,4}]""")

        /** For text that is kept, such as a style profile. */
        fun withoutCounters(text: String): String = counted.replace(text) { "[${it.groupValues[1].lowercase()}]" }

        fun isIn(text: String): Boolean = email.containsMatchIn(text) || numberOrDate.findAll(text).any { !it.isDate }

        /** Whether [text] still has a placeholder that [restore] had no value for. */
        fun hasPlaceholder(text: String): Boolean = leftover.containsMatchIn(text)
    }
}
