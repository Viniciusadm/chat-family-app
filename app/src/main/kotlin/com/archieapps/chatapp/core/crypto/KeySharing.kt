package com.archieapps.chatapp.core.crypto

import com.google.crypto.tink.subtle.X25519
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private const val SHA256_BYTES = 32
private val shareInfo = "e2e-keyshare-v1".toByteArray()

class DeviceKeyPair(val privateKey: ByteArray, val publicKey: ByteArray)

data class WrappedKey(val ephemeralPublicKey: String, val iv: String, val ciphertext: String)

fun generateDeviceKeyPair(): DeviceKeyPair {
    val privateKey = X25519.generatePrivateKey()
    return DeviceKeyPair(privateKey, publicKeyFromPrivate(privateKey))
}

fun publicKeyFromPrivate(privateKey: ByteArray): ByteArray = X25519.publicFromPrivate(privateKey)

fun wrapKeyForDevice(targetPublicKey: String, conversationKey: ByteArray): WrappedKey {
    val ephemeral = generateDeviceKeyPair()
    val sealed = shareCipher(ephemeral.privateKey, targetPublicKey.fromBase64()).seal(conversationKey)
    return WrappedKey(ephemeral.publicKey.toBase64(), sealed.iv, sealed.ciphertext)
}

fun unwrapKeyFromShare(privateKey: ByteArray, share: WrappedKey): ByteArray =
    shareCipher(privateKey, share.ephemeralPublicKey.fromBase64()).open(SealedText(share.ciphertext, share.iv))

private fun shareCipher(privateKey: ByteArray, publicKey: ByteArray): AesGcm =
    AesGcm(hkdfSha256(X25519.computeSharedSecret(privateKey, publicKey), shareInfo))

internal fun hkdfSha256(secret: ByteArray, info: ByteArray): ByteArray {
    val extracted = hmacSha256(ByteArray(SHA256_BYTES), secret)
    return hmacSha256(extracted, info + 1.toByte())
}

private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray =
    Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(key, "HmacSHA256"))
        doFinal(data)
    }
