package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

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
    version = 2,
    exportSchema = false
)
abstract class SenseiDatabase : RoomDatabase() {
    abstract fun senseiDao(): SenseiDao

    companion object {
        @Volatile
        private var INSTANCE: SenseiDatabase? = null

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE pdf_chunks ADD COLUMN batchStatus TEXT NOT NULL DEFAULT 'PENDING'")
                db.execSQL("ALTER TABLE pdf_chunks ADD COLUMN failedAttempts INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE pdf_chunks ADD COLUMN lastErrorMessage TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE pdf_chunks SET batchStatus = 'INDEXED' WHERE isAiIndexed = 1")
            }
        }

        fun getInstance(context: Context): SenseiDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SenseiDatabase::class.java,
                    "sensei_pingui_local.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
