package com.archieapps.chatapp.core.crypto

import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

const val AES_KEY_BYTES = 32
const val GCM_IV_BYTES = 12
const val GCM_TAG_BITS = 128

data class SealedText(val ciphertext: String, val iv: String)

class AesGcm(private val key: SecretKey) {
    constructor(key: ByteArray) : this(SecretKeySpec(key, "AES"))

    private val cipher = Cipher.getInstance("AES/GCM/NoPadding")

    fun encrypt(iv: ByteArray, plaintext: ByteArray, associatedData: ByteArray? = null): ByteArray {
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        if (associatedData != null) cipher.updateAAD(associatedData)
        return cipher.doFinal(plaintext)
    }

    fun decrypt(iv: ByteArray, ciphertext: ByteArray, associatedData: ByteArray? = null): ByteArray {
        if (iv.size != GCM_IV_BYTES || ciphertext.size < GCM_TAG_BITS / 8) throw AEADBadTagException("Malformed input")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        if (associatedData != null) cipher.updateAAD(associatedData)
        return cipher.doFinal(ciphertext)
    }

    fun seal(plaintext: ByteArray): SealedText {
        val iv = randomBytes(GCM_IV_BYTES)
        return SealedText(ciphertext = encrypt(iv, plaintext).toBase64(), iv = iv.toBase64())
    }

    fun open(sealed: SealedText): ByteArray = decrypt(sealed.iv.fromBase64(), sealed.ciphertext.fromBase64())
}

fun generateConversationKey(): ByteArray = randomBytes(AES_KEY_BYTES)

fun encryptText(key: ByteArray, plaintext: String): SealedText = AesGcm(key).seal(plaintext.toByteArray())

fun decryptText(key: ByteArray, sealed: SealedText): String = String(AesGcm(key).open(sealed))
