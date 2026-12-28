package com.archieapps.chatapp.core.crypto

import java.security.SecureRandom
import java.util.Base64

private val random = SecureRandom()

fun randomBytes(size: Int): ByteArray = ByteArray(size).also(random::nextBytes)

fun ByteArray.toBase64(): String = Base64.getEncoder().encodeToString(this)

fun String.fromBase64(): ByteArray = Base64.getDecoder().decode(this)
