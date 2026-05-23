package com.privateai.gallery.di

import com.privateai.gallery.inference.InferenceBackend
import com.privateai.gallery.inference.LlamaCppBackend
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

// Bound to the native llama.cpp backend (module :llama, native lib llama-android).
@Module
@InstallIn(SingletonComponent::class)
abstract class InferenceModule {
    @Binds
    @Singleton
    abstract fun bindInferenceBackend(impl: LlamaCppBackend): InferenceBackend
}
