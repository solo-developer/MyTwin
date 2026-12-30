package com.mytwin.data

import java.text.Normalizer

/** Finds people by any part of a name, or by digits from a phone number. */
class ContactSearch(query: String) {
    private val words = plain(query).split(spaces).filter { it.isNotEmpty() }
    /** Only when nothing but a phone number was typed, so that "asha 2" still looks for a name. */
    private val digits = query.filter { it.isDigit() }.takeIf { query.none(Char::isLetter) }.orEmpty()

    /** [names] are everything one person is called, in any app. Every word typed has to be in one of them. */
    fun matches(names: List<String>): Boolean = words.all { w -> names.any { w in plain(it) } } ||
        (digits.isNotEmpty() && names.any { n -> n.none(Char::isLetter) && digits in n.filter { it.isDigit() } })

    private companion object {
        val spaces = Regex("""\s+""")
        /** Latin accents only: in Devanagari the marks are vowels, and tell names apart. */
        val accents = Regex("[\u0300-\u036f]+")

        fun plain(text: String) = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(accents, "")
    }
}
