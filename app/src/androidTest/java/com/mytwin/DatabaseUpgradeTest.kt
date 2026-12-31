package com.mytwin

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mytwin.data.AppDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Updating the app must keep the user's contacts and messages. */
@RunWith(AndroidJUnit4::class)
class DatabaseUpgradeTest {
    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @After fun cleanUp() { InstrumentationRegistry.getInstrumentation().targetContext.deleteDatabase(NAME) }

    @Test fun version1KeepsItsData() {
        helper.createDatabase(NAME, 1).use {
            it.execSQL("INSERT INTO Contact (id, name, enabled, styleProfile, profileEdited, profileMessageCount, lastSeenAt) VALUES (1, 'Asha', 1, 'Casual', 1, 9, 5)")
        }
        helper.runMigrationsAndValidate(NAME, 6, true).use { db ->
            db.query("SELECT name, styleProfile, notes FROM Contact").use {
                assertTrue(it.moveToFirst())
                assertEquals(listOf("Asha", "Casual"), listOf(it.getString(0), it.getString(1)))
                assertTrue(it.isNull(2))
            }
        }
    }

    @Test fun version2KeepsItsDrafts() {
        helper.createDatabase(NAME, 2).use {
            it.execSQL("INSERT INTO Contact (id, name, enabled, profileEdited, profileMessageCount, lastSeenAt, notes) VALUES (1, 'Asha', 1, 0, 0, 5, 'my sister')")
            it.execSQL("INSERT INTO Identity (id, contactId, channel, externalKey, displayName) VALUES (1, 1, 'WHATSAPP', 'k', 'Asha')")
            it.execSQL(
                "INSERT INTO Draft (id, identityId, chatKey, packageName, incoming, incomingAt, intent, urgency, text, alternatives, missingInfo, " +
                    "lowConfidence, contextStale, status, createdAt) VALUES (1, 1, 'k', 'p', '[]', 1, '', 'normal', 'Yes', '[]', '[]', 0, 0, 'READY', 1)",
            )
        }
        helper.runMigrationsAndValidate(NAME, 6, true).use { db ->
            db.query("SELECT d.text, d.sendAt, c.notes FROM Draft d, Contact c").use {
                assertTrue(it.moveToFirst())
                assertEquals(listOf("Yes", "my sister"), listOf(it.getString(0), it.getString(2)))
                assertTrue(it.isNull(1))
            }
        }
    }

    @Test fun version3KeepsItsScheduledReplies() {
        helper.createDatabase(NAME, 3).use {
            it.execSQL("INSERT INTO Contact (id, name, enabled, profileEdited, profileMessageCount, lastSeenAt) VALUES (1, 'Asha', 1, 0, 0, 5)")
            it.execSQL("INSERT INTO Identity (id, contactId, channel, externalKey, displayName) VALUES (1, 1, 'WHATSAPP', 'k', 'Asha')")
            it.execSQL(
                "INSERT INTO Draft (id, identityId, chatKey, packageName, incoming, incomingAt, intent, urgency, text, alternatives, missingInfo, " +
                    "lowConfidence, contextStale, status, finalText, createdAt, sendAt) VALUES (1, 1, 'k', 'p', '[]', 1, '', 'normal', 'Yes', '[]', '[]', 0, 0, 'SCHEDULED', 'Yep', 1, 9)",
            )
        }
        helper.runMigrationsAndValidate(NAME, 6, true).use { db ->
            db.query("SELECT finalText, sendAt, awaySince FROM Draft").use {
                assertTrue(it.moveToFirst())
                assertEquals("Yep" to 9L, it.getString(0) to it.getLong(1))
                assertTrue(it.isNull(2))
            }
            db.query("SELECT COUNT(*) FROM AutoReply").use { assertTrue(it.moveToFirst() && it.getInt(0) == 0) }
        }
    }

    @Test fun version4KeepsItsAutomaticReplies() {
        helper.createDatabase(NAME, 4).use {
            it.execSQL("INSERT INTO Contact (id, name, enabled, profileEdited, profileMessageCount, lastSeenAt) VALUES (1, 'Asha', 1, 0, 0, 5)")
            it.execSQL("INSERT INTO Identity (id, contactId, channel, externalKey, displayName) VALUES (1, 1, 'WHATSAPP', 'k', 'Asha')")
            it.execSQL("INSERT INTO AutoReply (id, identityId, text, sentAt, isAnswer) VALUES (1, 1, 'In college', 7, 0)")
        }
        helper.runMigrationsAndValidate(NAME, 6, true).use { db ->
            db.query("SELECT text FROM AutoReply").use { assertTrue(it.moveToFirst()); assertEquals("In college", it.getString(0)) }
            db.query("SELECT COUNT(*) FROM Reminder").use { assertTrue(it.moveToFirst() && it.getInt(0) == 0) }
        }
    }

    @Test fun version5KeepsItsContactsWithoutATone() {
        helper.createDatabase(NAME, 5).use {
            it.execSQL("INSERT INTO Contact (id, name, enabled, styleProfile, profileEdited, profileMessageCount, lastSeenAt, notes) VALUES (1, 'Asha', 1, 'Casual', 1, 9, 5, 'my sister')")
        }
        helper.runMigrationsAndValidate(NAME, 6, true).use { db ->
            db.query("SELECT name, styleProfile, notes, tone FROM Contact").use {
                assertTrue(it.moveToFirst())
                assertEquals(listOf("Asha", "Casual", "my sister"), (0..2).map(it::getString))
                assertTrue(it.isNull(3))
            }
        }
    }

    private companion object { const val NAME = "upgrade-test.db" }
}
