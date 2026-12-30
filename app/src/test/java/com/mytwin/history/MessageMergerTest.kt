package com.mytwin.history

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageMergerTest {
    private val now = 1_000_000L
    /** "<text" is theirs, ">text" is ours. */
    private fun items(vararg s: String, start: Long? = null) =
        s.mapIndexed { i, v -> MergeItem(v.drop(1), v[0] == '>', start?.plus(i * 1000L)) }

    private fun merged(existing: List<MergeItem>, incoming: List<MergeItem>): List<String> =
        (existing + MessageMerger.newMessages(existing, incoming, now)).sortedBy { it.timestamp }
            .map { (if (it.fromMe) ">" else "<") + it.text }

    @Test fun readingTheSameScreenTwiceAddsNothing() {
        val e = items("<hi", ">hey", "<ok", ">ok", start = 1000)
        assertTrue(MessageMerger.newMessages(e, items("<hi", ">hey", "<ok", ">ok"), now).isEmpty())
        assertTrue(MessageMerger.newMessages(e, items("<ok", ">ok"), now).isEmpty())
    }

    @Test fun addsNewerMessagesAfterOverlap() = assertEquals(
        listOf("<hi", ">hey", "<ok", "<ok", ">ok"),
        merged(items("<hi", ">hey", start = 1000), items("<hi", ">hey", "<ok", "<ok", ">ok")),
    )

    @Test fun fillsInOwnRepliesBetweenNotifications() = assertEquals(
        listOf("<dinner on friday?", ">yes, 6pm", "<great, see you there"),
        merged(items("<dinner on friday?", "<great, see you there", start = 1000),
            items("<dinner on friday?", ">yes, 6pm", "<great, see you there")),
    )

    @Test fun scrollingUpAddsOlderMessagesInFront() = assertEquals(
        listOf("<a1", ">a2", "<b1", ">b2", "<c1"),
        merged(items("<b1", ">b2", "<c1", start = 500_000), items("<a1", ">a2", "<b1", ">b2")),
    )

    @Test fun aSharedOkIsNotEnoughToLineUp() = assertEquals(
        listOf("<lunch?", ">ok", "<new topic", ">ok", "<bye"),
        merged(items("<lunch?", ">ok", start = 1000), items("<new topic", ">ok", "<bye")),
    )

    @Test fun continuesFromAShortLastMessage() = assertEquals(
        listOf("<lunch?", ">ok", "<bye"),
        merged(items("<lunch?", ">ok", start = 1000), items(">ok", "<bye")),
    )

    @Test fun matchesMessagesCutOffOnScreen() {
        val long = "word ".repeat(200).trim()
        val e = listOf(MergeItem(long, false, 1000))
        assertTrue(MessageMerger.newMessages(e, listOf(MergeItem(long.take(600) + "… Read more", false)), now).isEmpty())
    }

    @Test fun keepsKnownTimes() {
        val new = MessageMerger.newMessages(items("<hello there friend", start = 1000), listOf(
            MergeItem("hello there friend", false, 1000), MergeItem("later", true, 9000)), now)
        assertEquals(listOf(9000L), new.map { it.timestamp })
    }
}
