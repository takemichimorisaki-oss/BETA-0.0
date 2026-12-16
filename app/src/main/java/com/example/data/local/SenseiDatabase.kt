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
        StudySessionEntity::class,
        ConceptEntity::class,
        PdfConceptSectionEntity::class
    ],
    version = 3,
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

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `concept_map` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `pdfId` INTEGER NOT NULL,
                        `conceptKey` TEXT NOT NULL,
                        `pdfSha256` TEXT NOT NULL,
                        `conceptName` TEXT NOT NULL,
                        `conceptType` TEXT NOT NULL,
                        `startPage` INTEGER NOT NULL,
                        `endPage` INTEGER NOT NULL,
                        `pagesCsv` TEXT NOT NULL,
                        `sourceExcerpt` TEXT NOT NULL,
                        `importance` TEXT NOT NULL,
                        `relatedConceptKeysJson` TEXT NOT NULL,
                        `masteryState` TEXT NOT NULL,
                        `reviewCount` INTEGER NOT NULL,
                        `lastReviewedAt` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        FOREIGN KEY(`pdfId`) REFERENCES `pdf_documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_concept_map_pdfId` ON `concept_map` (`pdfId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_concept_map_masteryState` ON `concept_map` (`masteryState`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_concept_map_startPage` ON `concept_map` (`startPage`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_concept_map_pdfId_conceptKey` ON `concept_map` (`pdfId`, `conceptKey`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pdf_concept_sections` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `pdfId` INTEGER NOT NULL,
                        `sectionIndex` INTEGER NOT NULL,
                        `startPage` INTEGER NOT NULL,
                        `endPage` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `lastErrorMessage` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`pdfId`) REFERENCES `pdf_documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_pdf_concept_sections_pdfId` ON `pdf_concept_sections` (`pdfId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_pdf_concept_sections_pdfId_sectionIndex` ON `pdf_concept_sections` (`pdfId`, `sectionIndex`)")
            }
        }

        fun getInstance(context: Context): SenseiDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SenseiDatabase::class.java,
                    "sensei_pingui_local.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

