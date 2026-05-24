package com.privateai.gallery.di

import android.content.Context
import androidx.room.Room
import com.privateai.gallery.data.AppDatabase
import com.privateai.gallery.data.ConversationStore
import com.privateai.gallery.data.RoomConversationStore
import com.privateai.gallery.rag.KnowledgeAugmenter
import com.privateai.gallery.rag.KnowledgeService
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "app.db").build()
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
}
