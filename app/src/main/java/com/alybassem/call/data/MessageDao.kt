package com.alybassem.call.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE threadId = :threadId ORDER BY timestamp, id")
    fun observeThread(threadId: String): Flow<List<Message>>

    @Insert
    suspend fun insert(message: Message): Long

    @Query("UPDATE messages SET delivered = 1 WHERE id = :messageId")
    suspend fun markDelivered(messageId: Long)
}
