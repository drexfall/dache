package dev.dache.app.sharing

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64

// Sealing for the nearby transfer: AES-256-GCM, a fresh nonce per offer, bound to the offer's id.

internal fun seal(
    payload: ByteArray,
    key: ByteArray,
    id: ByteArray,
): ByteArray {
    val nonce = random(NONCE_BYTES)
    val cipher = Cipher.getInstance(CIPHER)
    cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
    cipher.updateAAD(id)
    return nonce + cipher.doFinal(payload)
}

internal fun open(
    sealed: ByteArray,
    key: ByteArray,
    id: ByteArray,
): ByteArray {
    val cipher = Cipher.getInstance(CIPHER)
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, sealed, 0, NONCE_BYTES))
    cipher.updateAAD(id)
    return cipher.doFinal(sealed, NONCE_BYTES, sealed.size - NONCE_BYTES)
}

private val secureRandom = SecureRandom()
private val base64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

internal fun random(size: Int) = ByteArray(size).also(secureRandom::nextBytes)

internal fun encode(bytes: ByteArray) = base64.encode(bytes)

internal fun decode(text: String) = base64.decode(text)

internal const val KEY_BYTES = 32
private const val CIPHER = "AES/GCM/NoPadding"
private const val NONCE_BYTES = 12
private const val TAG_BITS = 128
