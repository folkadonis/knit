package com.privateai.gallery.di

import com.privateai.gallery.inference.InferenceBackend
import com.privateai.gallery.inference.StubInferenceBackend
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

// NOTE: bound to StubInferenceBackend for now. A later task (native llama.cpp
// integration) replaces the bound implementation with LlamaCppBackend — change
// the @Binds parameter type there, do not add a second binding.
@Module
@InstallIn(SingletonComponent::class)
abstract class InferenceModule {
    @Binds
    @Singleton
    abstract fun bindInferenceBackend(impl: StubInferenceBackend): InferenceBackend
}
