package com.mytwin.draft

import com.mytwin.ai.AiProvider
import com.mytwin.ai.ReplyExample
import com.mytwin.ai.buildStyleProfile
import com.mytwin.data.AppDatabase
import com.mytwin.data.AppPrefs
import com.mytwin.data.ChatLine
import com.mytwin.data.Contact

/** Keeps a description of how the user writes to each person. */
class StyleProfiler(private val db: AppDatabase, private val prefs: AppPrefs) {

    data class Style(val profile: String?, val isGeneral: Boolean)

    suspend fun styleFor(contact: Contact, provider: AiProvider): Style {
        val own = db.messages().ownCount(contact.id)
        if (contact.profileEdited && contact.styleProfile != null) return Style(contact.styleProfile, false)
        if (own >= MIN_OWN) {
            val stale = own >= contact.profileMessageCount * 2 && own - contact.profileMessageCount >= REBUILD_AFTER
            if (contact.styleProfile == null || stale) return Style(rebuild(contact, provider), false)
            return Style(contact.styleProfile, false)
        }
        prefs.generalProfile?.let { return Style(it, true) }
        val all = db.messages().ownTexts(SAMPLE)
        if (all.size < MIN_GENERAL) return Style(null, true)
        val general = provider.buildStyleProfile(all.map { ReplyExample("", it) })
        prefs.saveGeneralProfile(general)
        return Style(general, true)
    }

    suspend fun rebuild(contact: Contact, provider: AiProvider): String {
        val lines = db.messages().newestForContact(contact.id, 600)
        val profile = provider.buildStyleProfile(replyPairs(lines).take(SAMPLE))
        db.contacts().setProfile(contact.id, profile, edited = false, count = db.messages().ownCount(contact.id))
        return profile
    }

    companion object {
        /** Below this, a profile of one person would be mostly guesswork. */
        const val MIN_OWN = 5
        private const val MIN_GENERAL = 20
        private const val REBUILD_AFTER = 30
        private const val SAMPLE = 80

        /** The user's messages, each with what it answered. Newest first, like [newestFirst]. */
        fun replyPairs(newestFirst: List<ChatLine>): List<ReplyExample> {
            val pairs = mutableListOf<ReplyExample>()
            // Platforms are separate conversations even when they are the same person.
            for ((_, lines) in newestFirst.groupBy { it.message.identityId }) {
                lines.forEachIndexed { i, line ->
                    if (!line.message.fromMe) return@forEachIndexed
                    val before = lines.getOrNull(i + 1)?.message
                    pairs += ReplyExample(before?.takeIf { !it.fromMe }?.text.orEmpty(), line.message.text)
                }
            }
            return pairs
        }

        private val word = Regex("""[\p{L}\p{M}\p{N}]{2,}""")
        private fun words(text: String) = word.findAll(text.lowercase()).map { it.value }.toSet()

        /** Past replies to similar messages first, then the most recent ones. */
        fun pickExamples(newestFirst: List<ChatLine>, incoming: List<String>, limit: Int = 10): List<ReplyExample> {
            val target = words(incoming.joinToString(" "))
            val pairs = replyPairs(newestFirst).filter { it.theirs.isNotEmpty() }.distinctBy { it.mine.lowercase() }
            val similar = pairs.map { it to words(it.theirs).count(target::contains) }.filter { it.second > 0 }
                .sortedByDescending { it.second }.take(limit / 2).map { it.first }
            return (similar + pairs).distinct().take(limit)
        }
    }
}
