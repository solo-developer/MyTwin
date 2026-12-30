package com.mytwin.history

import java.text.Normalizer

/** Suggests contacts that may be the same person. Only ever a suggestion: the user decides. */
object LinkSuggester {
    private val marks = Regex("""\p{Mn}+""")
    private val separators = Regex("""[^\p{L}\p{M}\p{N}]+""")

    private fun words(name: String): Set<String> =
        Normalizer.normalize(name.lowercase(), Normalizer.Form.NFD).replace(marks, "")
            .split(separators).filter { it.length > 1 }.toSet()

    /** True when one name contains every word of the other: "Asha" and "Asha Rai". */
    fun mayBeSame(a: String, b: String): Boolean {
        val x = words(a)
        val y = words(b)
        return x.isNotEmpty() && y.isNotEmpty() && (x.containsAll(y) || y.containsAll(x))
    }
}
