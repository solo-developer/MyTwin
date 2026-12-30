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
        helper.runMigrationsAndValidate(NAME, 2, true).use { db ->
            db.query("SELECT name, styleProfile, notes FROM Contact").use {
                assertTrue(it.moveToFirst())
                assertEquals(listOf("Asha", "Casual"), listOf(it.getString(0), it.getString(1)))
                assertTrue(it.isNull(2))
            }
        }
    }

    private companion object { const val NAME = "upgrade-test.db" }
}
