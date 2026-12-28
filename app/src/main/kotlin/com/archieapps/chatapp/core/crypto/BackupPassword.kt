package com.archieapps.chatapp.core.crypto

import java.security.GeneralSecurityException
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

const val PASSWORD_MIN_LENGTH = 8

private const val PBKDF2_ITERATIONS = 600_000
private const val SALT_BYTES = 16
private const val VERIFIER_PLAINTEXT = "e2e-pwd-verifier-v1"

fun generatePasswordSalt(): String = randomBytes(SALT_BYTES).toBase64()

fun deriveKeyFromPassword(password: String, salt: String): ByteArray {
    require(password.isNotEmpty()) { "Empty password" }
    val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(password.toByteArray(), "HmacSHA256")) }
    val block = mac.doFinal(salt.fromBase64() + byteArrayOf(0, 0, 0, 1))
    val key = block.copyOf()
    repeat(PBKDF2_ITERATIONS - 1) {
        mac.update(block)
        mac.doFinal(block, 0)
        for (index in key.indices) key[index] = (key[index].toInt() xor block[index].toInt()).toByte()
    }
    return key
}

fun makePasswordVerifier(kek: ByteArray): SealedText = encryptText(kek, VERIFIER_PLAINTEXT)

fun checkPasswordVerifier(kek: ByteArray, verifier: SealedText): Boolean = try {
    decryptText(kek, verifier) == VERIFIER_PLAINTEXT
} catch (_: GeneralSecurityException) {
    false
} catch (_: IllegalArgumentException) {
    false
}

fun validatePasswordStrength(password: String): String? = when {
    password.length < PASSWORD_MIN_LENGTH -> "A senha precisa ter pelo menos $PASSWORD_MIN_LENGTH caracteres."
    password.none { it in 'a'..'z' } -> "Inclua pelo menos uma letra minúscula."
    password.none { it in 'A'..'Z' } -> "Inclua pelo menos uma letra maiúscula."
    password.none { it in '0'..'9' } -> "Inclua pelo menos um número."
    password.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' } ->
        "Inclua pelo menos um caractere especial (ex.: !@#$%)."
    else -> null
}
