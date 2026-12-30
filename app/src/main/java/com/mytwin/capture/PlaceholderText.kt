package com.mytwin.capture

/**
 * Text that chat apps write themselves when there is no message to quote, in English. Kept narrow:
 * a real message mistaken for one of these would get no draft.
 */
object PlaceholderText {
    private val invisible = Regex("""[\u200e\u200f\u202a-\u202e]""")

    /** An emoji or other symbol, never a word. */
    private const val SYMBOL = """[^\p{L}\p{N}\s]{1,12}"""

    private val notices = listOf(
        // Reactions: WhatsApp quotes the message, Messenger and Instagram say "your message".
        """reacted (with )?$SYMBOL to(: .*| ["“].*["”]| (your|a|this) (message|photo|video|story|reel)\.?)""",
        """liked (your|a) (message|photo|video|story|reel)\.?""",
        // Reactions from an iPhone, which reach Android as an ordinary text.
        """(liked|loved|disliked|laughed at|emphasized|questioned) “.*”""",
        """(📞\s*)?missed ((voice|video|audio|group) )*call\.?""",
        """(🚫\s*)?(this message was deleted|you deleted this message|waiting for this message.*)\.?""",
    ).map(::whole)

    private val media = listOf(
        """$SYMBOL\s*(\d+ )?(photo|video|voice message|audio|sticker|gif|location|live location|contact|document)s?( \(\d+:\d+(:\d+)?\))?""",
        """(sticker|gif|voice message)( \(\d+:\d+\))?""",
        """📄\s*.+\.\w{2,5}( \(\d+ pages?\))?""",
        """👤\s*.+""",
        """(sent|shared) (you )?(an?|\d+) (photo|picture|image|video|gif|sticker|voice message|voice clip|audio clip|attachment|file|reel|post|story|location)s?( by \S+)?\.?""",
    ).map(::whole)

    private fun whole(pattern: String) =
        Regex("^(?:$pattern)$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    /** A reaction, missed call or deleted message: nothing anyone wrote, and nothing to answer. */
    fun isNotice(text: String, sender: String?): Boolean = clean(text, sender).any { t -> notices.any { it.matches(t) } }

    /** A photo, voice note or similar without a caption. MyTwin can't see what is in it. */
    fun isMedia(text: String, sender: String?): Boolean = clean(text, sender).any { t -> media.any { it.matches(t) } }

    /** Messenger and Instagram may put the sender's name in front: "Asha sent a photo." */
    private fun clean(text: String, sender: String?): Set<String> {
        val plain = text.replace(invisible, "").trim()
        val names = listOfNotNull(sender, sender?.substringBefore(' ')).filter { it.isNotBlank() }
        return names.map { plain.removePrefix("$it ") }.toSet() + plain
    }
}
