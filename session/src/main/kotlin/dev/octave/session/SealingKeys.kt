package dev.octave.session

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * The AES-GCM keys that seal what the app keeps. Every record gets a key with a new name, so making one
 * never replaces a key that a kept record needs.
 */
internal interface SealingKeys {
    /** The names of every key there is. */
    fun names(): List<String>

    fun find(name: String): SecretKey?

    fun create(name: String): SecretKey

    fun delete(name: String)
}

private const val PROVIDER = "AndroidKeyStore"
private const val PREFIX = "dev.octave.session.sign-in."

/**
 * Keys the Android Keystore holds: their bytes never enter the app and are in no backup.
 * They ask for no screen lock, because a TV has none.
 */
internal object KeystoreSealingKeys : SealingKeys {
    override fun names(): List<String> =
        keystore().aliases().toList().filter { it.startsWith(PREFIX) }.map { it.removePrefix(PREFIX) }

    override fun find(name: String): SecretKey? = keystore().getKey(PREFIX + name, null) as SecretKey?

    override fun create(name: String): SecretKey {
        val spec = KeyGenParameterSpec.Builder(PREFIX + name, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(spec)
        return generator.generateKey()
    }

    override fun delete(name: String) = keystore().deleteEntry(PREFIX + name)

    private fun keystore(): KeyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }
}
