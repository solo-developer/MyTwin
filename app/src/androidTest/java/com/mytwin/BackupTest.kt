package com.mytwin

import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mytwin.ai.ProviderId
import com.mytwin.ai.Tone
import com.mytwin.backup.Backup
import com.mytwin.backup.BackupCrypto
import com.mytwin.backup.BackupException
import com.mytwin.capture.Channel
import com.mytwin.capture.ChatMessage
import com.mytwin.capture.IncomingChat
import com.mytwin.data.AutoReply
import com.mytwin.data.AwayNote
import com.mytwin.data.Contact
import com.mytwin.data.DraftStatus
import com.mytwin.data.GeneralProfile
import com.mytwin.data.Identity
import com.mytwin.data.MessageRepo
import com.mytwin.data.Reminder
import com.mytwin.data.ReminderChoice
import com.mytwin.data.Source
import com.mytwin.data.StoredMessage
import com.mytwin.history.ImportedChat
import com.mytwin.history.ImportedLine
import com.mytwin.history.SmsHistory
import com.mytwin.history.SmsRow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** What a backup holds, and that restoring never leaves less than before. */
@RunWith(AndroidJUnit4::class)
class BackupTest {
    @get:Rule val app = TestApp()
    private val db get() = app.graph.db
    private val prefs get() = app.graph.prefs
    private val backup get() = Backup(db, prefs, app.graph.pipeline, rounds = 1_000)

    private fun contacts(): List<Contact> = runBlocking { db.contacts().watchContacts().first() }
    private fun identities(): List<Identity> = runBlocking { db.contacts().watchIdentities().first() }
    private fun texts(contactId: Long) = runBlocking { db.messages().newestForContact(contactId, 5_000) }.asReversed().map { (if (it.message.fromMe) ">" else "<") + it.message.text }
    private fun create() = runBlocking { backup.create(PASSWORD) }
    private fun restore(file: ByteArray, password: String = PASSWORD) = runBlocking { backup.restore(file, password) }
    private fun content(file: ByteArray) = GZIPInputStream(BackupCrypto.open(file, PASSWORD).inputStream()).bufferedReader().readText()
    /** The opposite of [content]: a backup file holding [text]. */
    private fun pack(text: String) =
        BackupCrypto.seal(ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(text.toByteArray()) } }.toByteArray(), PASSWORD, 1_000)
    private fun known(name: String, channel: Channel = Channel.WHATSAPP) = runBlocking {
        val lines = (1..6).flatMap { listOf(ImportedLine(name, "question $it", it * 1000L), ImportedLine("Me", "answer $it", it * 1000L + 500)) }
        app.graph.repo.importChat(ImportedChat(channel, name, listOf(name, "Me"), lines), "Me").also { app.graph.setContactEnabled(it, true) }
    }
    private fun awaitDraft(text: String) = run {
        assertTrue("no draft for $text", app.waitFor { runBlocking { db.drafts().watchOpen().first() }.any { it.draft.incoming.last() == text } })
        runBlocking { db.drafts().watchOpen().first() }.first { it.draft.incoming.last() == text }
    }

    @Test fun bringsEverythingBackExceptKeysAndOpenDrafts() {
        val asha = known("Asha")
        val fb = known("Asha Rai", Channel.MESSENGER)
        app.post(Channel.WHATSAPP, "Asha", "Dinner?")
        val sent = awaitDraft("Dinner?").draft
        runBlocking {
            app.graph.repo.link(asha, fb)
            db.contacts().setNotes(asha, "my sister")
            db.contacts().setProfile(asha, "Casual", true, 9)
            db.contacts().setTone(asha, Tone.SARCASTIC)
            app.graph.pipeline.send(sent.id, "yep 6!")
            db.autoReplies().insert(AutoReply(identityId = sent.identityId, text = "In college", sentAt = 5, isAnswer = false))
            db.reminders().insert(Reminder(identityId = sent.identityId, text = "Send the photos", dueAt = Long.MAX_VALUE / 2))
        }
        app.post(Channel.WHATSAPP, "Asha", "And dessert?")
        val open = awaitDraft("And dessert?").draft
        prefs.setAboutMe("I work until 6")
        prefs.setGeneralProfile(GeneralProfile("Short.", true, 3))
        prefs.setReminders(ReminderChoice(afterHours = 6))
        prefs.setChannel(Channel.INSTAGRAM, false)
        prefs.saveAway(AwayNote(0, "College", "In college"))
        prefs.turnOnAway(1, System.currentTimeMillis() + 3_600_000)
        app.graph.providers.save(ProviderId.CLAUDE, "sk-secret-key", "some-model", "")
        val before = texts(asha)

        // As strong as the real one, once.
        val file = runBlocking { app.graph.backup.create(PASSWORD) }
        val text = content(file)
        assertFalse(text.contains("sk-secret-key") || text.contains("some-model"))
        assertFalse(String(file, Charsets.ISO_8859_1).contains("sister"))

        runBlocking { app.graph.deleteEverything() }
        prefs.setPrivacyRead()
        assertTrue(contacts().isEmpty())
        assertEquals(1, restore(file))

        val c = contacts().single()
        assertEquals(listOf("Asha", "my sister", "Casual"), listOf(c.name, c.notes, c.styleProfile))
        assertTrue(c.enabled && c.profileEdited)
        assertEquals(Tone.SARCASTIC, c.tone)
        assertEquals(before, texts(c.id))
        assertEquals(setOf(Channel.WHATSAPP, Channel.MESSENGER), identities().map { it.channel }.toSet())
        runBlocking {
            assertEquals("the user's edits teach the AI", listOf("yep 6!"), db.drafts().edited(c.id, 5).map { it.finalText })
            assertNull("an open draft can't be sent from another phone", db.drafts().get(open.id))
            assertEquals(1, db.autoReplies().count(c.id, isAnswer = false, since = 0))
            assertEquals("Send the photos", db.reminders().watchPromises().first().single().reminder.text)
        }
        assertEquals("I work until 6", prefs.aboutMe.value)
        assertEquals(GeneralProfile("Short.", true, 3), prefs.generalProfile.value)
        assertEquals(6, prefs.reminders.value.afterHours)
        assertFalse(Channel.INSTAGRAM in prefs.channels.value)
        assertEquals("College", prefs.awayNotes.value.single().name)
        assertNull("a note must not switch itself on", prefs.away())
        assertFalse(app.graph.providers.state.value.configs.getValue(ProviderId.CLAUDE).hasKey)
    }

    @Test fun teamsAndViberComeBackAsTheyWereAndAnOlderBackupLeavesThemOff() {
        val careful = setOf(Channel.TEAMS, Channel.VIBER)
        assumeTrue(Edition.channels.containsAll(careful))
        careful.forEach { prefs.setChannel(it, true) }
        val on = create()
        careful.forEach { prefs.setChannel(it, false) }
        restore(on)
        assertEquals(Edition.channels, prefs.channels.value)

        // As written before MyTwin knew Viber, with Teams on.
        val beforeViber = content(on).replace(",\"VIBER\"", "")
        assertFalse(beforeViber.contains("VIBER"))
        restore(pack(beforeViber))
        assertEquals(Edition.channels - Channel.VIBER, prefs.channels.value)

        // As written before MyTwin knew Teams.
        val old = content(on).replace(Regex(",\"channelsOn\":\\[[^]]*]"), "")
        assertFalse(old.contains("TEAMS") || old.contains("VIBER"))
        restore(pack(old))
        assertEquals(Edition.channels - careful, prefs.channels.value)
    }

    @Test fun aBackupFromBeforeUsualTonesStillWorks() {
        runBlocking { db.contacts().setTone(known("Asha"), Tone.SARCASTIC) }
        val now = content(create())
        val old = now.replace(",\"tone\":\"SARCASTIC\"", "")
        assertTrue(now != old && !old.contains("\"tone\""))
        assertEquals(1, restore(pack(old)))
        assertNull(contacts().single().tone)
    }

    @Test fun someoneWhoWritesAgainIsNotDoubled() {
        known("Asha")
        app.post(Channel.WHATSAPP, "Asha", "Dinner?")
        awaitDraft("Dinner?")
        // Ben's chat has another key on the new phone.
        val ben = known("Ben")
        runBlocking { identities().first { it.contactId == ben }.let { db.contacts().update(it.copy(externalKey = "WHATSAPP:old-id:Ben")) } }
        restore(create())
        app.post(Channel.WHATSAPP, "Asha", "Hello again")
        app.post(Channel.WHATSAPP, "Ben", "Me too")
        awaitDraft("Hello again")
        awaitDraft("Me too")
        assertEquals(setOf("Asha", "Ben"), contacts().map { it.name }.toSet())
        assertEquals(2, contacts().size)
        assertTrue(identities().none { it.externalKey.startsWith("restored:") })
        assertEquals("<Me too", texts(contacts().first { it.name == "Ben" }.id).last())
        // A second backup of a restored one works the same.
        restore(create()); restore(create())
        app.post(Channel.WHATSAPP, "Asha", "Third time")
        awaitDraft("Third time")
        assertEquals(2, contacts().size)
    }

    @Test fun strangersWithTheSameNameStayApart() {
        runBlocking {
            repeat(2) { n -> db.contacts().insert(Identity(contactId = db.contacts().insert(Contact(name = "Sam", enabled = true)), channel = Channel.WHATSAPP, externalKey = "WHATSAPP:$n:Sam", displayName = "Sam")) }
        }
        restore(create())
        app.post(Channel.WHATSAPP, "Sam", "Guess who")
        assertTrue(app.waitFor { contacts().size == 3 })
        assertFalse("nobody may be switched on by a guess", contacts().maxBy { it.id }.enabled)
    }

    @Test fun aFailedRestoreChangesNothing() {
        known("Asha")
        app.post(Channel.WHATSAPP, "Asha", "Dinner?")
        val d = awaitDraft("Dinner?").draft
        runBlocking { app.graph.pipeline.schedule(d.id, "yep", System.currentTimeMillis() + 600_000) }
        prefs.setAboutMe("mine")
        val good = create()
        fun assertUntouched() {
            assertEquals(listOf("Asha"), contacts().map { it.name })
            assertEquals("mine", prefs.aboutMe.value)
            assertEquals(DraftStatus.SCHEDULED, runBlocking { db.drafts().get(d.id)!! }.status)
        }
        assertThrows(BackupException::class.java) { restore(good, "wrong password") }
        assertUntouched()
        // Correctly locked, but with something in it that can't be read or stored.
        val lines = content(good).trim().lines()
        listOf(
            lines + "{\"type\":\"something new\"}", lines + "{", lines.drop(1),
            // A chat of nobody: found only while storing.
            lines + lines.first { it.contains("\"type\":\"chat\"") }.replace("\"id\":1,\"contactId\":1", "\"id\":77,\"contactId\":78").replace("externalKey\":\"", "externalKey\":\"x"),
        ).forEach { bad ->
            assertThrows(BackupException::class.java) { restore(pack(bad.joinToString("\n"))) }
            assertUntouched()
        }
    }

    @Test fun restoredSmsAreNotDoubledAndOldOnesAreKept() {
        assumeTrue(Channel.SMS in Edition.channels)
        var id = 1L
        fun store(vararg rows: Triple<Long, Boolean, String>) = rows.map { SmsRow(id++, it.third, it.second, it.first) }
        class Phone(val thread: Long, val rows: List<SmsRow>) : SmsHistory {
            override fun findThread(text: String, around: Long) = thread.takeIf { rows.any { it.text == text } }
            override fun read(threadId: Long, limit: Int) = rows.takeIf { threadId == thread }.orEmpty()
        }
        fun chat(key: String, text: String, at: Long) = IncomingChat(key, Channel.SMS, "sms", "Mum", false, listOf(ChatMessage(text, false, at)))
        val both = arrayOf(Triple(1000L, false, "ok"), Triple(1000L, false, "ok"), Triple(2000L, true, "ok"))
        val old = MessageRepo(db, Phone(4, store(Triple(500L, false, "only on the old phone"), *both)))
        runBlocking {
            old.recordIncoming(chat("SMS:a:Mum", "ok", 1000))
            app.graph.db.contacts().setEnabled(contacts().single().id, true)
            old.syncSms(identities().single())
        }
        assertEquals(4, texts(contacts().single().id).size)
        restore(create())

        // The same numbers now mean other messages.
        id = 2
        val new = MessageRepo(db, Phone(9, store(*both, Triple(3000L, false, "new here"))))
        runBlocking { new.syncSms(new.recordIncoming(chat("SMS:b:Mum", "new here", 3000))!!) }
        assertEquals(listOf("<only on the old phone", "<ok", "<ok", ">ok", "<new here"), texts(contacts().single().id))
        runBlocking { new.syncSms(identities().single()) }
        assertEquals(5, texts(contacts().single().id).size)
    }

    @Test fun leavesOutPlatformsThisEditionDoesNotHave() {
        runBlocking {
            for ((name, channels) in listOf("Mum" to listOf(Channel.SMS), "Asha" to listOf(Channel.SMS, Channel.WHATSAPP))) {
                val contact = db.contacts().insert(Contact(name = name))
                channels.forEach { ch ->
                    val chat = db.contacts().insert(Identity(contactId = contact, channel = ch, externalKey = "$ch:$name", displayName = name))
                    db.messages().insert(listOf(StoredMessage(identityId = chat, text = "via $ch", fromMe = false, timestamp = 1, source = Source.NOTIFICATION)))
                }
            }
        }
        restore(create())
        val sms = Channel.SMS in Edition.channels
        assertEquals(if (sms) listOf("Asha", "Mum") else listOf("Asha"), contacts().map { it.name }.sorted())
        assertEquals(if (sms) 2 else 1, texts(contacts().first { it.name == "Asha" }.id).size)
    }

    /** Someone with years of chats. */
    @Test fun holdsALongHistory() {
        val asha = known("Asha")
        val chat = identities().single().id
        runBlocking { db.withTransaction { (0 until 30).forEach { p -> db.messages().insert(List(1_000) { StoredMessage(identityId = chat, text = "message $p $it with some more words", fromMe = it % 2 == 0, timestamp = 10_000L + p * 1_000 + it, source = Source.IMPORT) }) } } }
        val file = create()
        restore(file)
        assertEquals(30_012, runBlocking { db.messages().watchCount(asha).first() })
    }

    private companion object { const val PASSWORD = "correct horse" }
}
