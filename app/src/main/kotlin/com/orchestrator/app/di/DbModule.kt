package com.orchestrator.app.di

import android.content.Context
import androidx.room.Room
import com.orchestrator.app.data.db.AppDatabase
import com.orchestrator.app.data.db.CalendarDao
import com.orchestrator.app.data.db.CategoryDao
import com.orchestrator.app.data.db.DbTransactor
import com.orchestrator.app.data.db.EventDao
import com.orchestrator.app.data.db.IdMapDao
import com.orchestrator.app.data.db.OutboxDao
import com.orchestrator.app.data.db.RoomTransactor
import com.orchestrator.app.data.db.SuggestionDao
import com.orchestrator.app.data.db.TaskDao
import com.orchestrator.app.data.db.TelemetryDao
import com.orchestrator.app.data.db.TelemetryDatabase
import com.orchestrator.app.data.sync.FlushRequester
import com.orchestrator.app.data.sync.OutboxScheduler
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DbModule {

    @Provides
    @Singleton
    fun provideTelemetryDatabase(@ApplicationContext context: Context): TelemetryDatabase {
        return Room.databaseBuilder(
            context,
            TelemetryDatabase::class.java,
            "telemetry.db"
        ).build()
    }

    @Provides
    @Singleton
    fun provideTelemetryDao(db: TelemetryDatabase): TelemetryDao = db.telemetryDao()

    /**
     * Calendar/todo cache + outbox. Destructive fallback is only safe while version = 1: the
     * outbox holds unsent writes, so ANY schema bump (AppDatabase.version) needs a real
     * Migration added here, or offline edits are lost on update.
     */
    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "app.db")
            .fallbackToDestructiveMigration()
            .build()

    @Provides fun provideTaskDao(db: AppDatabase): TaskDao = db.taskDao()
    @Provides fun provideOutboxDao(db: AppDatabase): OutboxDao = db.outboxDao()
    @Provides fun provideIdMapDao(db: AppDatabase): IdMapDao = db.idMapDao()
    @Provides fun provideCategoryDao(db: AppDatabase): CategoryDao = db.categoryDao()
    @Provides fun provideCalendarDao(db: AppDatabase): CalendarDao = db.calendarDao()
    @Provides fun provideEventDao(db: AppDatabase): EventDao = db.eventDao()
    @Provides fun provideSuggestionDao(db: AppDatabase): SuggestionDao = db.suggestionDao()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class DataBindingsModule {
    @Binds
    abstract fun bindTransactor(impl: RoomTransactor): DbTransactor

    @Binds
    abstract fun bindFlushRequester(impl: OutboxScheduler): FlushRequester
}
