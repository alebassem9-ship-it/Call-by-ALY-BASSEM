package com.alybassem.call.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "messages")
data class Message(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val threadId: String,
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    val outgoing: Boolean,
    val delivered: Boolean = false,
    val mediaPath: String? = null,
    val kind: String = "text",
)
