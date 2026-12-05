package com.gitpusher.app.core

import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** A password protected file: header, salt, IV, then AES-GCM data with the key from PBKDF2. */
object Vault {
    private val header = "GITGOUP1".toByteArray()
    private const val ROUNDS = 210_000

    private fun cipher(mode: Int, password: String, salt: ByteArray, iv: ByteArray): Cipher {
        val spec = PBEKeySpec(password.toCharArray(), salt, ROUNDS, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            updateAAD(header)
        }
    }

    fun seal(text: String, password: String): ByteArray {
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        return header + salt + iv + cipher(Cipher.ENCRYPT_MODE, password, salt, iv).doFinal(text.toByteArray(Charsets.UTF_8))
    }

    fun isSealed(data: ByteArray) = data.size > 52 && data.copyOfRange(0, 8).contentEquals(header)

    /** Null for a wrong password or a damaged file. */
    fun open(data: ByteArray, password: String): String? = if (!isSealed(data)) null else try {
        val plain = cipher(Cipher.DECRYPT_MODE, password, data.copyOfRange(8, 24), data.copyOfRange(24, 36))
            .doFinal(data.copyOfRange(36, data.size))
        String(plain, Charsets.UTF_8)
    } catch (e: GeneralSecurityException) {
        null
    }
}
