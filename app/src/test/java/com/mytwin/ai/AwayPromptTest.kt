package com.mytwin.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class AwayPromptTest {
    private val hour = 3_600_000L
    private fun prompt(away: AwayContext?) = PromptBuilder.draftUser(
        DraftContext(
            contactName = "Asha", channel = "WhatsApp", styleProfile = null, profileIsGeneral = false, examples = emptyList(),
            edits = emptyList(), recent = emptyList(), incoming = listOf("Lunch?"), now = 12 * hour, zone = ZoneOffset.UTC, away = away,
        ),
    )

    @Test fun saysNothingWithoutANote() = assertFalse("owner_is_away" in prompt(null))

    @Test fun givesTheNoteAndItsTimes() {
        val p = prompt(AwayContext("In \"college\"", 10 * hour, 16 * hour))
        assertTrue(p, "From Thu 1 Jan 1970 10:00 until Thu 1 Jan 1970 16:00" in p)
        assertTrue(p, """What to tell people: "In \"college\""""" in p)
        assertTrue(p, "The owner reads this draft before sending it." in p)
    }

    @Test fun saysWhenNobodyChecksTheReply() =
        assertTrue("The owner will not read this draft" in prompt(AwayContext("In college", 10 * hour, 16 * hour, unseen = true)))
}
