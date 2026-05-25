package com.privateai.gallery.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ConversationEntity::class, TurnEntity::class],
    version = 4,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun conversations(): ConversationDao
    abstract fun turns(): TurnDao
}

/** Adds the conversations.context_key column (default '') for per-context history. */
val MIGRATION_1_2: Migration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE conversations ADD COLUMN context_key TEXT NOT NULL DEFAULT ''")
    }
}

/** Adds session_id (default '') and title (nullable) for multi-session chats. */
val MIGRATION_2_3: Migration = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE conversations ADD COLUMN session_id TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE conversations ADD COLUMN title TEXT")
    }
}

/** Adds turns.latency_ms + turns.tokens for per-reply generation stats.
 *  Both nullable — pre-existing rows backfill as NULL and the UI hides
 *  the stat caption when either is missing. */
val MIGRATION_3_4: Migration = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE turns ADD COLUMN latency_ms INTEGER")
        db.execSQL("ALTER TABLE turns ADD COLUMN tokens INTEGER")
    }
}
