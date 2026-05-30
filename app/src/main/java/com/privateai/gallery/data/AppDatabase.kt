package com.privateai.gallery.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ConversationEntity::class, TurnEntity::class],
    version = 6,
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

/** v5 added a `holdings` table for the (now-removed) Personal CFO agent.
 *  We keep the migration as a no-op so the version sequence holds; the table
 *  is dropped by [MIGRATION_5_6] right after. */
val MIGRATION_4_5: Migration = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS holdings (ticker TEXT NOT NULL PRIMARY KEY)")
    }
}

/** Drops the orphan `holdings` table from v5 after the Personal CFO agent
 *  was removed. Safe for users who never installed v5 (table won't exist;
 *  DROP IF EXISTS is a no-op). */
val MIGRATION_5_6: Migration = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("DROP TABLE IF EXISTS holdings")
    }
}
