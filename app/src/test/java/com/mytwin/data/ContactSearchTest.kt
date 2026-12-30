package com.mytwin.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactSearchTest {
    private fun found(query: String, vararg names: String) = ContactSearch(query).matches(names.toList())

    @Test fun nothingTypedShowsEveryone() {
        assertTrue(found("", "Asha Rai"))
        assertTrue(found("  ", "Asha Rai"))
    }

    @Test fun findsAnyPartOfTheName() {
        assertTrue(found("ash", "Asha Rai"))
        assertTrue(found("RAI ", "Asha Rai"))
        assertTrue(found("rai asha", "Asha Rai"))
        assertFalse(found("asha gurung", "Asha Rai"))
    }

    @Test fun findsTheNameUsedInAnotherApp() = assertTrue(found("ashu", "Asha Rai", "ashu_99"))

    @Test fun ignoresAccents() {
        assertTrue(found("jose", "José"))
        assertTrue(found("josé", "Jose"))
    }

    @Test fun keepsDevanagariVowelsApart() {
        assertTrue(found("सुनि", "सुनिता"))
        assertFalse(found("सनि", "सुनिता"))
    }

    @Test fun findsPhoneNumbersHoweverTheyAreSpaced() {
        assertTrue(found("9841234", "+977 984-1234567"))
        assertTrue(found("984 123", "+977 984-1234567"))
        assertFalse(found("555", "+977 984-1234567"))
    }

    @Test fun punctuationAloneFindsNobody() = assertFalse(found("--", "Asha Rai"))
}
