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
        PdfConceptSectionEntity::class,
        GuidedClassSectionCacheEntity::class,
        GuidedClassProgressEntity::class,
        AiResponseCacheEntity::class,
        NotebookFlashcardEntity::class
    ],
    version = 8,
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

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `guided_class_sections` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `pdfId` INTEGER NOT NULL,
                        `sectionIndex` INTEGER NOT NULL,
                        `startPage` INTEGER NOT NULL,
                        `endPage` INTEGER NOT NULL,
                        `tutorId` TEXT NOT NULL,
                        `contentFingerprint` TEXT NOT NULL,
                        `sectionJson` TEXT NOT NULL,
                        `coveredConceptIdsJson` TEXT NOT NULL,
                        `isGapFill` INTEGER NOT NULL,
                        `generatedWithAi` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`pdfId`) REFERENCES `pdf_documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_guided_class_sections_pdfId` ON `guided_class_sections` (`pdfId`)")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_guided_class_sections_pdfId_sectionIndex_tutorId_startPage_endPage` " +
                        "ON `guided_class_sections` (`pdfId`, `sectionIndex`, `tutorId`, `startPage`, `endPage`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `guided_class_progress` (
                        `pdfId` INTEGER NOT NULL,
                        `topicId` INTEGER NOT NULL,
                        `activeTutorId` TEXT NOT NULL,
                        `usedConceptMap` INTEGER NOT NULL,
                        `currentSectionIndex` INTEGER NOT NULL,
                        `totalSections` INTEGER NOT NULL,
                        `totalConceptCount` INTEGER NOT NULL,
                        `coveredConceptIdsJson` TEXT NOT NULL,
                        `completedCheckpointsJson` TEXT NOT NULL,
                        `completed` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`pdfId`),
                        FOREIGN KEY(`pdfId`) REFERENCES `pdf_documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_guided_class_progress_topicId` ON `guided_class_progress` (`topicId`)")
            }
        }

        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_response_cache` (
                        `cacheKey` TEXT NOT NULL,
                        `featureType` TEXT NOT NULL,
                        `tutorId` TEXT NOT NULL,
                        `profanityIntensity` INTEGER NOT NULL,
                        `contentHash` TEXT NOT NULL,
                        `responseJson` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_response_cache_featureType` ON `ai_response_cache` (`featureType`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_response_cache_tutorId` ON `ai_response_cache` (`tutorId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_response_cache_contentHash` ON `ai_response_cache` (`contentHash`)")
            }
        }

        val MIGRATION_5_6: Migration = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `study_questions` ADD COLUMN `explanation` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `study_questions` ADD COLUMN `sourcePage` INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE `study_questions` ADD COLUMN `miniChallengePrompt` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `study_questions` ADD COLUMN `miniChallengeAnswer` TEXT NOT NULL DEFAULT ''")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `notebook_flashcards` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `topicId` INTEGER NOT NULL,
                        `pdfId` INTEGER DEFAULT NULL,
                        `chunkId` INTEGER DEFAULT NULL,
                        `frontQuestion` TEXT NOT NULL,
                        `backAnswer` TEXT NOT NULL,
                        `keyConcept` TEXT NOT NULL,
                        `sourcePage` INTEGER DEFAULT NULL,
                        `sourceHint` TEXT NOT NULL,
                        `attemptCount` INTEGER NOT NULL,
                        `errorCount` INTEGER NOT NULL,
                        `easeFactor` REAL NOT NULL,
                        `intervalHours` INTEGER NOT NULL,
                        `nextReviewAt` INTEGER NOT NULL,
                        `lastResult` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_notebook_flashcards_topicId` ON `notebook_flashcards` (`topicId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_notebook_flashcards_pdfId` ON `notebook_flashcards` (`pdfId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_notebook_flashcards_chunkId` ON `notebook_flashcards` (`chunkId`)")
            }
        }

        val MIGRATION_6_7: Migration = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `topics` ADD COLUMN `examDateMillis` INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE `concept_map` ADD COLUMN `nextReviewAt` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `concept_map` ADD COLUMN `intervalDays` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_concept_map_nextReviewAt` ON `concept_map` (`nextReviewAt`)")
            }
        }

        val MIGRATION_7_8: Migration = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `study_questions` ADD COLUMN `sourceExcerpt` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `study_questions` ADD COLUMN `sourceDocumentTitle` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `study_questions` ADD COLUMN `isReportedBad` INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun getInstance(context: Context): SenseiDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SenseiDatabase::class.java,
                    "sensei_pingui_local.db"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8
                    )
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

