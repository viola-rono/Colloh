package com.telefam.developersforrum.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        PendingUploadEntity::class,
        CachedContactEntity::class,
        ContactsSyncMetaEntity::class,
        PendingFollowEntity::class,
        CachedPublicProfileEntity::class,
        CachedConnectionEntity::class,
        PendingProfileActionEntity::class,
        CachedConversationEntity::class,
        CachedChatMessageEntity::class,
        CachedPinnedMessageEntity::class,
        PendingChatOutboxEntity::class,
        PendingChatActionEntity::class,
        CachedStickerEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class TelefamDatabase : RoomDatabase() {
    abstract fun pendingUploadDao(): PendingUploadDao
    abstract fun contactsDao(): ContactsDao
    abstract fun publicProfileDao(): PublicProfileDao
    abstract fun chatDao(): ChatDao

    companion object {
        @Volatile
        private var instance: TelefamDatabase? = null

        fun getInstance(context: Context): TelefamDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    TelefamDatabase::class.java,
                    "telefam_offline_queue.db"
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
