package com.example.sendtoscreenmate

import android.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import java.security.SecureRandom

object CryptoManager {
    private const val ALGORITHM = "AES/GCM/NoPadding"
    private const val TAG_LENGTH_BIT = 128
    private const val IV_LENGTH_BYTE = 12

    fun generateSecretKey(): String {
        val key = ByteArray(32) // 256 bits
        SecureRandom().nextBytes(key)
        return Base64.encodeToString(key, Base64.NO_WRAP)
    }

    /** Whether [keyB64] is a key as the Receiver makes it (Base64 of 32 bytes), e.g. one typed by hand. */
    fun isValidKey(keyB64: String): Boolean = try {
        Base64.decode(keyB64, Base64.NO_WRAP).size == 32
    } catch (_: IllegalArgumentException) {
        false
    }

    fun encrypt(data: String, secretKeyB64: String): String {
        val key = Base64.decode(secretKeyB64, Base64.NO_WRAP)
        val secretKey = SecretKeySpec(key, "AES")
        
        val iv = ByteArray(IV_LENGTH_BYTE)
        SecureRandom().nextBytes(iv)
        
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(TAG_LENGTH_BIT, iv))
        
        val encryptedData = cipher.doFinal(data.toByteArray())
        
        // Result: IV + Encrypted Data (Base64)
        return Base64.encodeToString(iv + encryptedData, Base64.NO_WRAP)
    }

    fun decrypt(encryptedDataB64: String, secretKeyB64: String): String {
        val key = Base64.decode(secretKeyB64, Base64.NO_WRAP)
        val secretKey = SecretKeySpec(key, "AES")
        
        val combined = Base64.decode(encryptedDataB64, Base64.NO_WRAP)
        val iv = combined.sliceArray(0 until IV_LENGTH_BYTE)
        val encrypted = combined.sliceArray(IV_LENGTH_BYTE until combined.size)
        
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(TAG_LENGTH_BIT, iv))
        
        return String(cipher.doFinal(encrypted))
    }
}
