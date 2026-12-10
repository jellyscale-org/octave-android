package dev.octave.session

import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// Sealed bytes are: the format's number, the IV, then the ciphertext with its tag.
private const val FORMAT: Byte = 1
private const val IV_BYTES = 12
private const val TAG_BITS = 128
private const val HEADER_BYTES = 1 + IV_BYTES
private const val TRANSFORMATION = "AES/GCM/NoPadding"

/** The cipher picks the IV: the Android Keystore refuses one from the caller. */
internal fun seal(key: SecretKey, plain: ByteArray): ByteArray {
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.ENCRYPT_MODE, key)
    check(cipher.iv.size == IV_BYTES) { "Unexpected IV length" }
    return byteArrayOf(FORMAT) + cipher.iv + cipher.doFinal(plain)
}

/** Null for another format. Throws when the bytes were not sealed with [key] or have changed since. */
internal fun unseal(key: SecretKey, sealed: ByteArray): ByteArray? {
    if (sealed.size <= HEADER_BYTES || sealed[0] != FORMAT) return null
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, sealed, 1, IV_BYTES))
    return cipher.doFinal(sealed, HEADER_BYTES, sealed.size - HEADER_BYTES)
}
