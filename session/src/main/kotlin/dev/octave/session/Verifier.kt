package dev.octave.session

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom

// 32 random bytes make 43 characters, the shortest verifier the contract takes.
private const val VERIFIER_BYTES = 32

private val random = SecureRandom()

/** A new verifier for one code. It lives only in memory, for as long as that code. */
internal fun newVerifier(): String = base64Url(ByteArray(VERIFIER_BYTES).also(random::nextBytes))

/** What the server is shown first: the verifier's SHA-256, so only this TV can collect the sign-in. */
internal fun challengeOf(verifier: String): String =
    base64Url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

private fun base64Url(bytes: ByteArray): String =
    Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
