package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "pending_events")
data class PendingEventEntity(
    @PrimaryKey val id: String,
    val personId: String,
    val type: String,
    val atMillis: Long,
    val payloadJson: String,
    val synced: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "pending_session_ops")
data class PendingSessionOpEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val personId: String,
    val opType: String, // "OPEN", "UPDATE", "CLOSE"
    val payloadJson: String,
    val synced: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "pending_replies")
data class PendingReplyEntity(
    @PrimaryKey val msgId: String,
    val status: String, // "read" or "replied"
    val replyOption: String?,
    val replyText: String?,
    val repliedAtMillis: Long,
    val synced: Boolean = false
)

@Entity(tableName = "local_receipts")
data class LocalReceiptEntity(
    @PrimaryKey val id: String,
    val sid: String,
    val pid: String,
    val did: String,
    val ts: Long,
    val nonce: String,
    val sig: String,
    val stationTs: Long,
    val synced: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "local_messages")
data class LocalMessageEntity(
    @PrimaryKey val msgId: String,
    val personId: String,
    val groupId: String,
    val title: String,
    val body: String,
    val priority: String,
    val requireReply: Boolean,
    val replyOptionsJson: String,
    val allowText: Boolean,
    val showOverApps: Boolean,
    val remindEveryMinutes: Int,
    val status: String,
    val createdAtMillis: Long,
    val lastRemindedAtMillis: Long = 0L,
    val remindNowSeqMillis: Long = 0L
)
