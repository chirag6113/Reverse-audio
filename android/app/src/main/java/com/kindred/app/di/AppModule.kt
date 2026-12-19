package com.kindred.app.di

import android.content.Context
import androidx.room.Room
import com.kindred.app.data.local.ChatDatabase
import com.kindred.app.data.local.MessageDao
import com.kindred.app.data.remote.ChatService
import com.kindred.app.data.remote.MockChatService
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): ChatDatabase =
        Room.databaseBuilder(context, ChatDatabase::class.java, "kindred.db").build()

    @Provides
    fun provideMessageDao(db: ChatDatabase): MessageDao = db.messageDao()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class BindsModule {
    @Binds
    @Singleton
    abstract fun bindChatService(impl: MockChatService): ChatService
}
