package com.archieapps.chatapp.data.reactions

import com.archieapps.chatapp.core.database.AppDatabase
import com.archieapps.chatapp.core.database.Table
import com.archieapps.chatapp.core.database.list
import com.archieapps.chatapp.data.Reaction
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class RemoteReaction(
    @SerialName("message_id") val messageId: String,
    @SerialName("member_id") val userId: String,
    val emoji: String,
)

data class PendingReaction(
    val messageId: String,
    val userId: String,
    val chatId: String,
    val emoji: String,
    val removing: Boolean,
)

class ReactionRepository(private val database: AppDatabase) {
    fun changes(chatId: String) = database.changes {
        it.table == Table.REACTIONS && (it.chatId == null || it.chatId == chatId)
    }

    suspend fun reactions(chatId: String): Map<String, List<Reaction>> = database.read {
        val result = LinkedHashMap<String, MutableList<Reaction>>()
        forEach(
            """
            SELECT message_id, user_id, emoji FROM message_reactions
            WHERE chat_id = ? AND status <> 'removing' ORDER BY emoji, message_id, user_id
            """,
            chatId,
        ) { row ->
            result.getOrPut(row.text("message_id"), ::ArrayList).add(Reaction(row.text("user_id"), row.text("emoji")))
        }
        result
    }

    suspend fun pending(): List<PendingReaction> = database.read {
        list("SELECT * FROM message_reactions WHERE status <> 'sent'") {
            PendingReaction(
                messageId = it.text("message_id"),
                userId = it.text("user_id"),
                chatId = it.text("chat_id"),
                emoji = it.text("emoji"),
                removing = it.text("status") == REMOVING,
            )
        }
    }

    suspend fun addPending(chatId: String, messageId: String, userId: String, emoji: String) = database.write {
        execute(
            "INSERT OR REPLACE INTO message_reactions (message_id, user_id, chat_id, emoji, status) VALUES (?, ?, ?, ?, ?)",
            messageId,
            userId,
            chatId,
            emoji,
            SENDING,
        )
        changed(Table.REACTIONS, chatId)
    }

    suspend fun markRemoving(chatId: String, messageId: String, userId: String) = database.write {
        execute(
            "UPDATE message_reactions SET status = ? WHERE message_id = ? AND user_id = ?",
            REMOVING,
            messageId,
            userId,
        )
        changed(Table.REACTIONS, chatId)
    }

    suspend fun confirmSent(reaction: PendingReaction) = database.write {
        execute(
            """
            UPDATE message_reactions SET status = ?
            WHERE message_id = ? AND user_id = ? AND emoji = ? AND status = ?
            """,
            SENT,
            reaction.messageId,
            reaction.userId,
            reaction.emoji,
            SENDING,
        )
    }

    suspend fun confirmRemoved(reaction: PendingReaction) = database.write {
        execute(
            "DELETE FROM message_reactions WHERE message_id = ? AND user_id = ? AND status = ?",
            reaction.messageId,
            reaction.userId,
            REMOVING,
        )
    }

    suspend fun discardPending(chatId: String, messageId: String, userId: String) = database.write {
        execute(
            "DELETE FROM message_reactions WHERE message_id = ? AND user_id = ? AND status <> 'sent'",
            messageId,
            userId,
        )
        changed(Table.REACTIONS, chatId)
    }

    suspend fun replaceRemote(chatId: String, remote: List<RemoteReaction>) = database.write {
        val stored = HashMap<Pair<String, String>, Pair<String, String>>()
        forEach("SELECT * FROM message_reactions WHERE chat_id = ?", chatId) {
            stored[it.text("message_id") to it.text("user_id")] = it.text("emoji") to it.text("status")
        }
        var modified = false
        for (reaction in remote) {
            val current = stored.remove(reaction.messageId to reaction.userId)
            if (current != null && (current.second != SENT || current.first == reaction.emoji)) continue
            execute(
                """
                INSERT OR REPLACE INTO message_reactions (message_id, user_id, chat_id, emoji, status)
                VALUES (?, ?, ?, ?, ?)
                """,
                reaction.messageId,
                reaction.userId,
                chatId,
                reaction.emoji,
                SENT,
            )
            modified = true
        }
        for ((key, value) in stored) {
            if (value.second != SENT) continue
            execute("DELETE FROM message_reactions WHERE message_id = ? AND user_id = ?", key.first, key.second)
            modified = true
        }
        if (modified) changed(Table.REACTIONS, chatId)
    }

    private companion object {
        const val SENDING = "sending"
        const val SENT = "sent"
        const val REMOVING = "removing"
    }
}
