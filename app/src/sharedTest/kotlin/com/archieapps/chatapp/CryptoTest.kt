package com.archieapps.chatapp

import com.archieapps.chatapp.core.crypto.PASSWORD_MIN_LENGTH
import com.archieapps.chatapp.core.crypto.SealedText
import com.archieapps.chatapp.core.crypto.WrappedKey
import com.archieapps.chatapp.core.crypto.AesGcm
import com.archieapps.chatapp.core.crypto.checkPasswordVerifier
import com.archieapps.chatapp.core.crypto.decryptText
import com.archieapps.chatapp.core.crypto.deriveKeyFromPassword
import com.archieapps.chatapp.core.crypto.encryptText
import com.archieapps.chatapp.core.crypto.fromBase64
import com.archieapps.chatapp.core.crypto.generateConversationKey
import com.archieapps.chatapp.core.crypto.generateDeviceKeyPair
import com.archieapps.chatapp.core.crypto.generatePasswordSalt
import com.archieapps.chatapp.core.crypto.makePasswordVerifier
import com.archieapps.chatapp.core.crypto.publicKeyFromPrivate
import com.archieapps.chatapp.core.crypto.toBase64
import com.archieapps.chatapp.core.crypto.unwrapKeyFromShare
import com.archieapps.chatapp.core.crypto.validatePasswordStrength
import com.archieapps.chatapp.core.crypto.wrapKeyForDevice
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.GeneralSecurityException

class CryptoTest {
    private val vectors = Vectors.load("crypto-vectors.json")
    private val conversationKey = vectors.string("conversationKey").fromBase64()

    private fun JsonElement.sealed() = SealedText(string("ciphertext"), string("iv"))

    @Test
    fun decryptsMessagesFromTheExpoApp() {
        val messages = vectors.getValue("messages").jsonArray
        assertEquals(4, messages.size)
        messages.forEach { assertEquals(it.string("plaintext"), decryptText(conversationKey, it.sealed())) }
    }

    @Test
    fun unwrapsKeySharesFromTheExpoApp() {
        val device = vectors.getValue("device")
        val privateKey = device.string("privateKey").fromBase64()
        val share = device.jsonObjectAt("share")
        assertEquals(device.string("publicKey"), publicKeyFromPrivate(privateKey).toBase64())
        val wrapped = WrappedKey(share.string("ephemeralPublicKey"), share.string("iv"), share.string("ciphertext"))
        assertArrayEquals(conversationKey, unwrapKeyFromShare(privateKey, wrapped))
    }

    @Test
    fun derivesTheSameBackupKeysAsTheExpoApp() {
        for (vector in vectors.getValue("passwords").jsonArray) {
            val kek = deriveKeyFromPassword(vector.string("password"), vector.string("salt"))
            assertEquals(vector.string("kek"), kek.toBase64())
            assertTrue(checkPasswordVerifier(kek, vector.jsonObjectAt("verifier").sealed()))
            assertArrayEquals(conversationKey, AesGcm(kek).open(vector.jsonObjectAt("backup").sealed()))
        }
    }

    @Test
    fun roundTripsTextWithFreshIvs() {
        val key = generateConversationKey()
        for (text in listOf("", "mensagem secreta", "Bom dia, família! ☀️👨‍👩‍👧 ação")) {
            val first = encryptText(key, text)
            val second = encryptText(key, text)
            assertEquals(text, decryptText(key, first))
            assertEquals(12, first.iv.fromBase64().size)
            assertNotEquals(first.iv, second.iv)
            assertNotEquals(first.ciphertext, second.ciphertext)
        }
    }

    @Test
    fun rejectsWrongKeyTamperingAndWrongIv() {
        val key = generateConversationKey()
        val sealed = encryptText(key, "oi")
        val tampered = sealed.ciphertext.fromBase64().also { it[0] = (it[0].toInt() xor 1).toByte() }.toBase64()
        assertRejected { decryptText(generateConversationKey(), sealed) }
        assertRejected { decryptText(key, sealed.copy(ciphertext = tampered)) }
        assertRejected { decryptText(key, sealed.copy(iv = encryptText(key, "outro").iv)) }
    }

    @Test
    fun sharesKeysOnlyWithTheTargetDevice() {
        val device = generateDeviceKeyPair()
        val key = generateConversationKey()
        val first = wrapKeyForDevice(device.publicKey.toBase64(), key)
        val second = wrapKeyForDevice(device.publicKey.toBase64(), key)
        assertArrayEquals(key, unwrapKeyFromShare(device.privateKey, first))
        assertNotEquals(first.ephemeralPublicKey, second.ephemeralPublicKey)
        assertRejected { unwrapKeyFromShare(generateDeviceKeyPair().privateKey, first) }
    }

    @Test
    fun verifierRejectsWrongOrMalformedInput() {
        val kek = generateConversationKey()
        assertTrue(checkPasswordVerifier(kek, makePasswordVerifier(kek)))
        assertFalse(checkPasswordVerifier(generateConversationKey(), makePasswordVerifier(kek)))
        assertFalse(checkPasswordVerifier(kek, SealedText("AAAA", "AAAA")))
        assertFalse(checkPasswordVerifier(kek, SealedText("*", "*")))
    }

    @Test
    fun validatesPasswordInput() {
        assertEquals(16, generatePasswordSalt().fromBase64().size)
        assertThrows(IllegalArgumentException::class.java) { deriveKeyFromPassword("", generatePasswordSalt()) }
        assertNull(validatePasswordStrength("Senha#Forte1"))
        assertEquals("A senha precisa ter pelo menos $PASSWORD_MIN_LENGTH caracteres.", validatePasswordStrength("Ab1!"))
        assertEquals("Inclua pelo menos uma letra minúscula.", validatePasswordStrength("SENHA#FORTE1"))
        assertEquals("Inclua pelo menos uma letra maiúscula.", validatePasswordStrength("senha#forte1"))
        assertEquals("Inclua pelo menos um número.", validatePasswordStrength("Senha#Forte"))
        assertEquals("Inclua pelo menos um caractere especial (ex.: !@#$%).", validatePasswordStrength("SenhaForte1"))
    }

    private fun assertRejected(block: () -> Unit) {
        assertThrows(GeneralSecurityException::class.java) { block() }
    }
}
