package com.mytwin.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class UsualTonePromptTest {
    private val section = "tone_the_owner_chose_for_this_person"
    private fun prompt(tone: Tone?, request: String? = null) = PromptBuilder.draftUser(
        DraftContext(
            contactName = "Asha", channel = "WhatsApp", styleProfile = null, profileIsGeneral = false, examples = emptyList(),
            edits = emptyList(), recent = emptyList(), incoming = listOf("Lunch?"), now = 0, zone = ZoneOffset.UTC,
            request = request, previousDraft = request?.let { "Yes" }, usualTone = tone,
        ),
    )

    @Test fun saysNothingWithoutATone() = assertFalse(section in prompt(null))

    @Test fun givesEveryTone() = Tone.entries.forEach {
        val p = prompt(it)
        assertTrue(p, "<$section>\n${it.always}\n</$section>" in p)
    }

    @Test fun staysWhenTheUserAsksForAChange() {
        val p = prompt(Tone.SARCASTIC, "yes, but after 6")
        assertTrue(p, Tone.SARCASTIC.always in p && "Request: \"yes, but after 6\"" in p)
    }

    /** The model only knows what the section means if the instructions name it the same way. */
    @Test fun theInstructionsExplainTheSection() = assertTrue(section in PromptBuilder.DRAFT_SYSTEM)
}
