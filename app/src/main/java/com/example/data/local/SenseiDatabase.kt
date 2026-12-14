package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        TopicEntity::class,
        PdfDocumentEntity::class,
        PdfTopicCrossRef::class,
        PdfChunkEntity::class,
        StudyQuestionEntity::class,
        ErrorHistoryEntity::class,
        StudySessionEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class SenseiDatabase : RoomDatabase() {
    abstract fun senseiDao(): SenseiDao

    companion object {
        @Volatile
        private var INSTANCE: SenseiDatabase? = null

        fun getInstance(context: Context): SenseiDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SenseiDatabase::class.java,
                    "sensei_pingui_local.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
