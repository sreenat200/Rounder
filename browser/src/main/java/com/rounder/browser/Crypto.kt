package com.rounder.browser

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

private const val CIPHER = "AES/GCM/NoPadding"

/** AES-256-GCM. The random start value goes in front of the result. */
fun seal(key: SecretKey, plain: ByteArray): ByteArray {
    val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, key) }
    return cipher.iv + cipher.doFinal(plain)
}

/** Throws [GeneralSecurityException] if the key is wrong or anything was changed. */
fun unseal(key: SecretKey, sealed: ByteArray): ByteArray {
    if (sealed.size < 28) throw GeneralSecurityException("Too short")
    val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, 12)) }
    return cipher.doFinal(sealed, 12, sealed.size - 12)
}

/** A key made in the phone's secure hardware. It can be used here but never read out or copied. */
fun phoneKey(): SecretKey {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    (store.getKey("vault", null) as? SecretKey)?.let { return it }
    return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
        init(
            KeyGenParameterSpec.Builder("vault", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build(),
        )
        generateKey()
    }
}

/** Locks data with a password, for a file that leaves the phone. */
object PasswordLock {
    /** The first files were made with fewer rounds. They are still read, and written the newer way. */
    private val ROUNDS = mapOf("RBS1" to 310_000, "RBS2" to 600_000)
    private const val NOW = "RBS2"

    fun lock(password: String, plain: ByteArray): ByteArray {
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        return NOW.toByteArray() + salt + seal(key(password, salt, ROUNDS.getValue(NOW)), plain)
    }

    fun unlock(password: String, locked: ByteArray): ByteArray {
        val rounds = ROUNDS[String(locked.copyOf(4), Charsets.ISO_8859_1)]
        if (locked.size < 20 || rounds == null) throw GeneralSecurityException("Not a sync file")
        return unseal(key(password, locked.copyOfRange(4, 20), rounds), locked.copyOfRange(20, locked.size))
    }

    private fun key(password: String, salt: ByteArray, rounds: Int): SecretKey {
        val made = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(password.toCharArray(), salt, rounds, 256))
        return SecretKeySpec(made.encoded, "AES")
    }
}
