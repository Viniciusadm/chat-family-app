package com.archieapps.chatapp

import com.archieapps.chatapp.core.storage.MasterKey
import com.archieapps.chatapp.core.storage.SecretFile

class MemorySecretFile : SecretFile {
    val values = HashMap<String, String>()

    override fun read(name: String): String? = values[name]
    override fun names(): Set<String> = values.keys.toSet()
    override fun write(changes: Map<String, String?>) =
        changes.forEach { (name, value) -> if (value == null) values.remove(name) else values[name] = value }
    override fun clear() = values.clear()
}

class FakeMasterKey : MasterKey {
    var lost = false
    var failure: Exception? = null

    override fun wrap(key: ByteArray): ByteArray = key.reversedArray()

    override fun unwrap(wrapped: ByteArray): ByteArray? {
        failure?.let { throw it }
        return if (lost) null else wrapped.reversedArray()
    }
}
