package com.mytwin.backup

import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.text.Normalizer
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** [message] is written for the user. */
class BackupException(message: String) : Exception(message)

/**
 * Locks a backup with a password: AES-256-GCM, with a key made from the password by PBKDF2.
 * The file starts with a readable header (name, version, rounds, salt, IV). Changing any of it, or
 * anything after it, makes the file unreadable.
 */
object BackupCrypto {
    private val NAME = "MYTWIN".toByteArray()
    private const val VERSION: Byte = 1
    /** Makes every guess at the password slow. The header says how many, so this can be raised later. */
    const val ROUNDS = 600_000
    /** So that a made-up file can't keep the phone busy for hours. */
    private const val MAX_ROUNDS = 10_000_000
    private const val SALT = 16
    private const val IV = 12
    private const val TAG = 16
    private val HEADER = NAME.size + 1 + Int.SIZE_BYTES + SALT + IV

    fun seal(plain: ByteArray, password: String, rounds: Int = ROUNDS): ByteArray {
        val random = SecureRandom()
        val salt = ByteArray(SALT).also(random::nextBytes)
        val iv = ByteArray(IV).also(random::nextBytes)
        val header = ByteBuffer.allocate(HEADER).put(NAME).put(VERSION).putInt(rounds).put(salt).put(iv).array()
        return header + cipher(Cipher.ENCRYPT_MODE, password, salt, rounds, iv, header).doFinal(plain)
    }

    /** Returns nothing unless all of it is as it was written. */
    fun open(file: ByteArray, password: String): ByteArray {
        if (file.size < HEADER || !file.copyOf(NAME.size).contentEquals(NAME)) throw BackupException("This is not a MyTwin backup.")
        val header = file.copyOf(HEADER)
        val fields = ByteBuffer.wrap(header).apply { position(NAME.size) }
        if (fields.get() > VERSION) throw BackupException("This backup was made by a newer version of MyTwin. Update the app first.")
        val rounds = fields.getInt()
        val salt = ByteArray(SALT).also(fields::get)
        val iv = ByteArray(IV).also(fields::get)
        if (rounds !in 1..MAX_ROUNDS || file.size < HEADER + TAG) throw BackupException(UNREADABLE)
        return try {
            cipher(Cipher.DECRYPT_MODE, password, salt, rounds, iv, header).doFinal(file, HEADER, file.size - HEADER)
        } catch (_: GeneralSecurityException) {
            throw BackupException(UNREADABLE)
        }
    }

    private fun cipher(mode: Int, password: String, salt: ByteArray, rounds: Int, iv: ByteArray, header: ByteArray): Cipher {
        // Keyboards can write the same letters in different ways.
        val spec = PBEKeySpec(Normalizer.normalize(password, Normalizer.Form.NFC).toCharArray(), salt, rounds, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            updateAAD(header)
        }
    }

    /** The two can't be told apart. */
    private const val UNREADABLE = "Wrong password, or the file is damaged."
}
