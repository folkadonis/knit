package com.privateai.gallery.di

import com.privateai.gallery.inference.DispatchingInferenceBackend
import com.privateai.gallery.inference.InferenceBackend
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class InferenceModule {
    @Binds
    @Singleton
    abstract fun bindInferenceBackend(impl: DispatchingInferenceBackend): InferenceBackend
}
