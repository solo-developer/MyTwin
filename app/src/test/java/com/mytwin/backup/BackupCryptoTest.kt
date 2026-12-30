package com.mytwin.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCryptoTest {
    private val plain = "private words ".repeat(50).toByteArray()
    private val file = BackupCrypto.seal(plain, "correct horse")
    private fun problem(file: ByteArray, password: String = "correct horse") =
        assertThrows(BackupException::class.java) { BackupCrypto.open(file, password) }.message!!

    @Test fun opensWithTheSamePassword() {
        assertArrayEquals(plain, BackupCrypto.open(file, "correct horse"))
        assertFalse(String(file, Charsets.ISO_8859_1).contains("private"))
        assertFalse("salt and IV must differ each time", file.contentEquals(BackupCrypto.seal(plain, "correct horse")))
    }

    @Test fun sameLettersTypedDifferentlyAreTheSamePassword() =
        assertArrayEquals(plain, BackupCrypto.open(BackupCrypto.seal(plain, "caf\u00e9 \u0928\u092e\u0938\u094d\u0924\u0947"), "cafe\u0301 \u0928\u092e\u0938\u094d\u0924\u0947"))

    @Test fun refusesAWrongPassword() = assertTrue(problem(file, "Correct horse").startsWith("Wrong password"))

    @Test fun refusesAnythingChangedOrCutOff() {
        // In the salt, the IV, the content and the seal.
        listOf(15, 30, 60, file.size - 1).forEach { i ->
            assertTrue("byte $i", problem(file.clone().also { it[i] = (it[i] + 1).toByte() }).startsWith("Wrong password"))
        }
        assertTrue(problem(file.copyOf(file.size - 1)).startsWith("Wrong password"))
        listOf(39, 40, 54, 55).forEach { assertTrue("$it bytes", problem(file.copyOf(it)).startsWith("Wrong password")) }
    }

    @Test fun saysWhatElseIsWrong() {
        assertTrue(problem("just some file, longer than a header would be".toByteArray()).contains("not a MyTwin backup"))
        assertTrue(problem(ByteArray(0)).contains("not a MyTwin backup"))
        assertTrue(problem(file.clone().also { it[6] = 2 }).contains("newer version"))
        assertTrue("absurd rounds", problem(file.clone().also { it[7] = 127 }).startsWith("Wrong password"))
    }
}
