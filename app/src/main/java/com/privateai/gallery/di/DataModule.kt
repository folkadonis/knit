package com.privateai.gallery.di

import android.content.Context
import androidx.room.Room
import com.privateai.gallery.data.AppDatabase
import com.privateai.gallery.data.ConversationStore
import com.privateai.gallery.data.KeyVault
import com.privateai.gallery.data.MIGRATION_1_2
import com.privateai.gallery.data.MIGRATION_2_3
import com.privateai.gallery.data.MIGRATION_3_4
import com.privateai.gallery.data.MIGRATION_4_5
import com.privateai.gallery.data.MIGRATION_5_6
import com.privateai.gallery.data.RoomConversationStore
import com.privateai.gallery.rag.KnowledgeAugmenter
import com.privateai.gallery.rag.KnowledgeService
import com.privateai.gallery.tools.RealToolRegistry
import com.privateai.gallery.tools.ToolRegistry
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideDatabase(
        @ApplicationContext context: Context,
        keys: KeyVault,
    ): AppDatabase {
        // SQLCipher's native libs are loaded once per process. Safe to call
        // multiple times — internally idempotent.
        System.loadLibrary("sqlcipher")

        // One-time cleanup: an earlier build wrote a plaintext "app.db"; that
        // file cannot be read once we switch to an encrypted file (we don't
        // have the matching key) and would only sit on disk leaking content.
        context.deleteDatabase(LEGACY_PLAINTEXT_DB)

        val factory = SupportOpenHelperFactory(keys.dbKey)
        return Room.databaseBuilder(context, AppDatabase::class.java, ENCRYPTED_DB)
            .openHelperFactory(factory)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
            .build()
    }

    private const val ENCRYPTED_DB = "app_secure.db"
    private const val LEGACY_PLAINTEXT_DB = "app.db"
}

@Module
@InstallIn(SingletonComponent::class)
abstract class StoreModule {
    @Binds
    @Singleton
    abstract fun bindStore(impl: RoomConversationStore): ConversationStore

    @Binds
    @Singleton
    abstract fun bindKnowledge(impl: KnowledgeService): KnowledgeAugmenter

    @Binds
    @Singleton
    abstract fun bindToolRegistry(impl: RealToolRegistry): ToolRegistry

    @Binds
    @Singleton
    abstract fun bindCloudAccess(impl: com.privateai.gallery.tools.CloudToolsConfig): com.privateai.gallery.tools.CloudToolsAccess
}
