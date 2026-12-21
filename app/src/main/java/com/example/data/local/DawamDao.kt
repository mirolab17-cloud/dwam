package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DawamDao {
    // Events
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvent(event: PendingEventEntity)

    @Query("SELECT * FROM pending_events WHERE synced = 0 ORDER BY atMillis ASC")
    suspend fun getUnsyncedEvents(): List<PendingEventEntity>

    @Query("UPDATE pending_events SET synced = 1 WHERE id = :id")
    suspend fun markEventSynced(id: String)

    @Query("SELECT * FROM pending_events ORDER BY atMillis DESC LIMIT 50")
    fun observeRecentEvents(): Flow<List<PendingEventEntity>>

    // Session Ops
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSessionOp(op: PendingSessionOpEntity)

    @Query("SELECT * FROM pending_session_ops WHERE synced = 0 ORDER BY createdAtMillis ASC")
    suspend fun getUnsyncedSessionOps(): List<PendingSessionOpEntity>

    @Query("UPDATE pending_session_ops SET synced = 1 WHERE id = :id")
    suspend fun markSessionOpSynced(id: String)

    // Replies
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReply(reply: PendingReplyEntity)

    @Query("SELECT * FROM pending_replies WHERE synced = 0")
    suspend fun getUnsyncedReplies(): List<PendingReplyEntity>

    @Query("UPDATE pending_replies SET synced = 1 WHERE msgId = :msgId")
    suspend fun markReplySynced(msgId: String)

    // Receipts
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReceipt(receipt: LocalReceiptEntity)

    @Query("SELECT * FROM local_receipts WHERE synced = 0 ORDER BY createdAtMillis ASC")
    suspend fun getUnsyncedReceipts(): List<LocalReceiptEntity>

    @Query("UPDATE local_receipts SET synced = 1 WHERE id = :id")
    suspend fun markReceiptSynced(id: String)

    // Local Messages Cache (for mandatory overlay & reminders)
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(messages: List<LocalMessageEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessage(message: LocalMessageEntity)

    @Query("SELECT * FROM local_messages WHERE status IN ('sent', 'delivered', 'read') AND (requireReply = 1 OR status IN ('sent', 'delivered')) ORDER BY createdAtMillis ASC")
    fun observePendingMandatoryMessages(): Flow<List<LocalMessageEntity>>

    @Query("SELECT * FROM local_messages WHERE status IN ('sent', 'delivered', 'read') AND (requireReply = 1 OR status IN ('sent', 'delivered')) ORDER BY createdAtMillis ASC")
    suspend fun getPendingMandatoryMessages(): List<LocalMessageEntity>

    @Query("UPDATE local_messages SET status = :status WHERE msgId = :msgId")
    suspend fun updateLocalMessageStatus(msgId: String, status: String)

    @Query("UPDATE local_messages SET lastRemindedAtMillis = :timestamp WHERE msgId = :msgId")
    suspend fun updateLastRemindedAt(msgId: String, timestamp: Long)

    @Query("DELETE FROM local_messages WHERE msgId NOT IN (:activeIds)")
    suspend fun deleteMessagesNotIn(activeIds: List<String>)

    @Query("DELETE FROM local_messages")
    suspend fun clearAllLocalMessages()
}
