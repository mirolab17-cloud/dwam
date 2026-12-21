package com.example.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        PendingEventEntity::class,
        PendingSessionOpEntity::class,
        PendingReplyEntity::class,
        LocalReceiptEntity::class,
        LocalMessageEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class DawamDatabase : RoomDatabase() {
    abstract fun dawamDao(): DawamDao
}
