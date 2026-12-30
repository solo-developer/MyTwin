package com.mytwin.history

/** A message whose exact time may be unknown (screen reading). */
data class MergeItem(
    val text: String,
    val fromMe: Boolean,
    val timestamp: Long? = null,
    /** Lets callers recognise their own item in the result. */
    val tag: Int = -1,
)

/**
 * Works out which messages of a freshly read stretch of chat are new, and where they belong.
 * It lines up runs of neighbouring messages, so a repeated "ok" is neither lost nor doubled.
 */
object MessageMerger {
    /** Long messages can be cut off on screen, so only the start is compared. */
    private const val COMPARE_CHARS = 100
    private val readMore = Regex("""\s*(…|\.\.\.)\s*(read more|see more)?\s*$""", RegexOption.IGNORE_CASE)

    private fun key(item: MergeItem): String =
        (if (item.fromMe) ">" else "<") +
            item.text.replace(readMore, "").replace(Regex("""\s+"""), " ").trim().take(COMPARE_CHARS)

    /**
     * [existing] and [incoming] are oldest first, and [existing] items must have timestamps.
     * Returns only the messages to add, with timestamps that put them in the right place.
     */
    fun newMessages(existing: List<MergeItem>, incoming: List<MergeItem>, now: Long): List<MergeItem> {
        if (incoming.isEmpty()) return emptyList()
        if (existing.isEmpty()) return spread(incoming, null, null, now)

        val matches = align(existing.map(::key), incoming.map(::key))
        // No believable overlap: chats open at the newest messages, so this is a later stretch.
        if (!isBelievable(matches, existing, incoming)) {
            return spread(incoming, existing.last().timestamp, null, now)
        }

        val result = mutableListOf<MergeItem>()
        var i = 0
        while (i < incoming.size) {
            if (matches[i] >= 0) { i++; continue }
            var end = i
            while (end < incoming.size && matches[end] < 0) end++
            val before = if (i > 0) matches[i - 1] else -1
            val after = if (end < incoming.size) matches[end] else -1
            val lower: Long?
            val upper: Long?
            if (before >= 0) {
                lower = existing[before].timestamp
                upper = existing.getOrNull(before + 1)?.timestamp
            } else {
                lower = existing.getOrNull(after - 1)?.timestamp
                upper = existing[after].timestamp
            }
            result += spread(incoming.subList(i, end), lower, upper, now)
            i = end
        }
        return result
    }

    /** Longest common subsequence, preferring later matches. Index in existing, or -1, per incoming item. */
    private fun align(a: List<String>, b: List<String>): IntArray {
        val len = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in 1..a.size) for (j in 1..b.size) {
            len[i][j] = if (a[i - 1] == b[j - 1]) len[i - 1][j - 1] + 1 else maxOf(len[i - 1][j], len[i][j - 1])
        }
        val match = IntArray(b.size) { -1 }
        var i = a.size
        var j = b.size
        while (i > 0 && j > 0) {
            when {
                a[i - 1] == b[j - 1] -> { match[j - 1] = i - 1; i--; j-- }
                len[i - 1][j] >= len[i][j - 1] -> i--
                else -> j--
            }
        }
        return match
    }

    private fun isBelievable(matches: IntArray, existing: List<MergeItem>, incoming: List<MergeItem>): Boolean {
        val matched = matches.indices.filter { matches[it] >= 0 }
        if (matched.isEmpty()) return false
        val neighbours = matched.zipWithNext().any { (x, y) -> y == x + 1 && matches[y] == matches[x] + 1 }
        val distinctive = matched.any { incoming[it].text.length >= 12 }
        val coversAll = matched.size == existing.size
        // Reading on from exactly where the stored messages stop.
        val continues = matches.first() == existing.lastIndex
        return neighbours || distinctive || coversAll || continues
    }

    /** Gives items without a time one between [lower] and [upper], keeping their order. */
    private fun spread(items: List<MergeItem>, lower: Long?, upper: Long?, now: Long): List<MergeItem> {
        val end = upper ?: maxOf(now, (lower ?: 0) + items.size + 1)
        val start = lower ?: (end - (items.size + 1) * 1000L)
        val step = ((end - start) / (items.size + 1)).coerceIn(0, 1000)
        var last = lower ?: Long.MIN_VALUE
        return items.mapIndexed { n, item ->
            val guess = if (upper != null || lower == null) start + (n + 1) * step else end - (items.size - n) * step
            val known = item.timestamp?.takeIf { it >= (lower ?: it) && it <= (upper ?: it) }
            last = maxOf(known ?: guess, last)
            item.copy(timestamp = last)
        }
    }
}
