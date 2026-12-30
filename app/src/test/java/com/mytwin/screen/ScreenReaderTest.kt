package com.mytwin.screen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenReaderTest {
    private fun id(name: String) = "com.whatsapp:id/$name"
    private fun leaf(name: String, text: String? = null) = ScreenNode(viewId = id(name), text = text)

    private fun bubble(text: String, left: Int, right: Int, ticks: Boolean, sender: String? = null) = ScreenNode(
        left = left, right = right, children = listOfNotNull(
            sender?.let { leaf("name_in_group_tv", it) }, leaf("message_text", text), leaf("date", "10:00"),
            if (ticks) leaf("status") else null,
        ),
    )

    private fun screen(vararg rows: ScreenNode) = ScreenNode(
        right = 1000, children = listOf(leaf("conversation_contact_name", "Asha"), ScreenNode(right = 1000, children = rows.toList()), leaf("entry")),
    )

    @Test fun readsBothSides() {
        val r = WhatsAppScreenReader.read(
            screen(bubble("Hi", 20, 300, false), bubble("Hello", 700, 980, true), bubble("ok", 20, 200, false), bubble("ok", 850, 980, true)),
        ) as ReadResult.Chat
        assertEquals("Asha", r.chat.contactName)
        assertEquals(listOf("Hi" to false, "Hello" to true, "ok" to false, "ok" to true), r.chat.messages.map { it.text to it.fromMe })
    }

    @Test fun refusesToGuessWhenSignalsDisagree() {
        assertTrue(WhatsAppScreenReader.read(screen(bubble("Hi", 700, 980, false))) is ReadResult.Unrecognized)
        assertTrue(WhatsAppScreenReader.read(screen(bubble("Hi", 20, 300, true))) is ReadResult.Unrecognized)
    }

    @Test fun flagsGroupsAndOtherScreens() {
        val group = WhatsAppScreenReader.read(screen(bubble("Hi", 20, 300, false, sender = "Ben"))) as ReadResult.Chat
        assertTrue(group.chat.isGroup)
        assertEquals(ReadResult.NotAChat, WhatsAppScreenReader.read(ScreenNode(right = 1000, children = listOf(leaf("conversations_row")))))
    }

    @Test fun centredBubbleHasNoSide() =
        assertNull(BubbleSide.isFromMe(ScreenNode(left = 300, right = 700), ScreenNode(right = 1000)))

    @Test fun maskHidesContentButKeepsLabels() {
        assertEquals("xxxx xx 99:99 *", LayoutMask.maskText("Meet me 10:30 😀", keepWords = false))
        assertEquals("You sent xxxxx", LayoutMask.maskText("You sent नमस्ते".replace("नमस्ते", "hello"), keepWords = true))
        val masked = LayoutMask.mask(ScreenNode(viewId = "a:id/b", text = "You read नमस्ते", children = listOf(ScreenNode(text = "secret"))))
        assertEquals("a:id/b", masked.viewId)
        assertEquals("xxx xxxx xxxxxx", masked.text)
        assertEquals("xxxxxx", masked.children.single().text)
    }
}
