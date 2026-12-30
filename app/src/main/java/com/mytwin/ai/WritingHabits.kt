package com.mytwin.ai

/** Plain numbers about how the user writes. A model follows these better than "short and casual". */
data class WritingHabits(
    val typicalLength: Int,
    /** Nine in ten messages are at most this long. */
    val longestUsual: Int,
    val fullStopPercent: Int,
    /** Null when the script has no lowercase, such as Devanagari. */
    val lowercaseStartPercent: Int?,
    val emojiPercent: Int,
    val usesLongDashes: Boolean,
) {
    fun describe(): String = buildList {
        add("Typical message: $typicalLength characters. Nine in ten are at most $longestUsual.")
        add("Ends with a full stop: $fullStopPercent% of messages.")
        lowercaseStartPercent?.let { add("Starts with a lowercase letter: $it%.") }
        add("Has an emoji: $emojiPercent%.")
    }.joinToString(" ")

    companion object {
        private const val MIN = 5
        private val longDash = Regex("—|\\s–\\s")
        private val emoji = Regex("[\\x{2600}-\\x{27BF}\\x{1F300}-\\x{1FAFF}]")

        /** Returns null when there are too few messages to say anything. */
        fun of(messages: List<String>): WritingHabits? {
            val texts = messages.map { it.trim() }.filter { it.isNotEmpty() }
            if (texts.size < MIN) return null
            fun percent(of: List<String>, check: (String) -> Boolean) = of.count(check) * 100 / of.size
            val lengths = texts.map { it.length }.sorted()
            val cased = texts.filter { it.first().isUpperCase() || it.first().isLowerCase() }
            return WritingHabits(
                typicalLength = lengths[lengths.size / 2],
                longestUsual = lengths[(lengths.size * 9 / 10).coerceAtMost(lengths.lastIndex)],
                fullStopPercent = percent(texts) { (it.endsWith('.') && !it.endsWith("..")) || it.endsWith('।') },
                lowercaseStartPercent = if (cased.isEmpty()) null else percent(cased) { it.first().isLowerCase() },
                emojiPercent = percent(texts) { emoji.containsMatchIn(it) },
                usesLongDashes = texts.any { longDash.containsMatchIn(it) },
            )
        }

        /** Long dashes are a typical sign of AI writing, and awkward to type on a phone. */
        fun withoutLongDashes(text: String): String = text
            .replace(Regex("""^\s*[—–]\s*|\s*—\s*$"""), "")
            .replace(Regex("""(?<=[.,!?…])\s*(—|\s–\s)\s*"""), " ")
            .replace(Regex("""\s*—\s*|\s+–\s+"""), ", ")
    }
}
