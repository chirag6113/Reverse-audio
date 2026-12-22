package com.kindred.app.di

import android.content.Context
import androidx.room.Room
import com.kindred.app.BuildConfig
import com.kindred.app.data.local.ChatDatabase
import com.kindred.app.data.local.MessageDao
import com.kindred.app.data.remote.ChatService
import com.kindred.app.data.remote.MockChatService
import com.kindred.app.data.remote.SseChatService
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Named
import javax.inject.Provider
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

    @Provides
    @Singleton
    fun provideJson(): Json = Json { ignoreUnknownKeys = true }

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        // A local model can take a while to load before its first token arrives.
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    @Provides
    @Named("chatBaseUrl")
    fun provideChatBaseUrl(): String = BuildConfig.CHAT_BASE_URL.trimEnd('/')

    /** In mock mode the app runs with no backend at all: built-in characters, canned replies. */
    @Provides
    @Named("offlineOnly")
    fun provideOfflineOnly(): Boolean = BuildConfig.USE_MOCK_CHAT

    /** Live backend by default; build with -PuseMockChat=true for the offline mock. */
    @Provides
    @Singleton
    fun provideChatService(
        live: Provider<SseChatService>,
        mock: Provider<MockChatService>,
    ): ChatService = if (BuildConfig.USE_MOCK_CHAT) mock.get() else live.get()
}
