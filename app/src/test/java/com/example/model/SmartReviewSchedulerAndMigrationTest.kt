package com.example.model

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ConceptEntity
import com.example.data.local.ConceptMasteryState
import com.example.data.local.NotebookFlashcardEntity
import com.example.data.local.PdfTopicCrossRef
import com.example.data.local.SenseiDatabase
import com.example.data.local.StudyQuestionEntity
import com.example.data.local.TopicEntity
import com.example.data.notifications.SmartReviewReminderScheduler
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
class SmartReviewSchedulerAndMigrationTest {

    @Test
    fun intervalLadder_progresses1_3_7_14_30_andResetsTo1OnFailure() {
        val now = 1_700_000_000_000L
        val s1 = SmartReviewScheduler.computeNextSchedule(0, isCorrect = true, nowMillis = now)
        assertEquals(1, s1.nextIntervalDays)
        assertEquals(ConceptMasteryState.MASTERED, s1.nextMasteryState)
        assertEquals(now + SmartReviewScheduler.DAY_MS, s1.nextReviewAtMillis)

        val s3 = SmartReviewScheduler.computeNextSchedule(s1.nextIntervalDays, isCorrect = true, nowMillis = now)
        assertEquals(3, s3.nextIntervalDays)

        val s7 = SmartReviewScheduler.computeNextSchedule(s3.nextIntervalDays, isCorrect = true, nowMillis = now)
        assertEquals(7, s7.nextIntervalDays)

        val s14 = SmartReviewScheduler.computeNextSchedule(s7.nextIntervalDays, isCorrect = true, nowMillis = now)
        assertEquals(14, s14.nextIntervalDays)

        val s30 = SmartReviewScheduler.computeNextSchedule(s14.nextIntervalDays, isCorrect = true, nowMillis = now)
        assertEquals(30, s30.nextIntervalDays)

        val sCap = SmartReviewScheduler.computeNextSchedule(s30.nextIntervalDays, isCorrect = true, nowMillis = now)
        assertEquals(30, sCap.nextIntervalDays)

        val sFail = SmartReviewScheduler.computeNextSchedule(14, isCorrect = false, nowMillis = now)
        assertEquals(1, sFail.nextIntervalDays)
        assertEquals(ConceptMasteryState.WEAK, sFail.nextMasteryState)
        assertEquals(now + SmartReviewScheduler.DAY_MS, sFail.nextReviewAtMillis)
    }

    @Test
    fun closerExamDate_prioritizesWeakConceptsOverTopicsWithoutExam() {
        val now = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 19, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val twoDaysFromNow = now + 2 * SmartReviewScheduler.DAY_MS

        val topicFar = TopicEntity(id = 1L, name = "Anatomía", examDateMillis = null)
        val topicSoon = TopicEntity(id = 2L, name = "Farmacología", examDateMillis = twoDaysFromNow)

        val concepts = listOf(
            ConceptEntity(
                id = 10L, pdfId = 100L, conceptKey = "c1", conceptName = "Huesos",
                startPage = 1, endPage = 1, pagesCsv = "1", sourceExcerpt = "...",
                masteryState = ConceptMasteryState.WEAK.id, nextReviewAt = now - 1000L, intervalDays = 1
            ),
            ConceptEntity(
                id = 11L, pdfId = 100L, conceptKey = "c2", conceptName = "Músculos",
                startPage = 2, endPage = 2, pagesCsv = "2", sourceExcerpt = "...",
                masteryState = ConceptMasteryState.UNSEEN.id, nextReviewAt = 0L, intervalDays = 0
            ),
            ConceptEntity(
                id = 20L, pdfId = 200L, conceptKey = "c3", conceptName = "Betabloqueadores",
                startPage = 5, endPage = 5, pagesCsv = "5", sourceExcerpt = "...",
                masteryState = ConceptMasteryState.WEAK.id, nextReviewAt = now - 1000L, intervalDays = 1
            ),
            // Not due yet -> must be excluded
            ConceptEntity(
                id = 21L, pdfId = 200L, conceptKey = "c4", conceptName = "Futuro",
                startPage = 6, endPage = 6, pagesCsv = "6", sourceExcerpt = "...",
                masteryState = ConceptMasteryState.MASTERED.id, nextReviewAt = now + 5 * SmartReviewScheduler.DAY_MS, intervalDays = 7
            )
        )
        val crossRefs = listOf(
            PdfTopicCrossRef(pdfId = 100L, topicId = 1L),
            PdfTopicCrossRef(pdfId = 200L, topicId = 2L)
        )
        val savedQuestions = listOf(
            StudyQuestionEntity(
                id = 1L, topicId = 1L, pdfId = 100L, chunkId = null, keyConcept = "Huesos",
                questionText = "P1", correctAnswer = "R1", lastResult = "WRONG"
            ),
            StudyQuestionEntity(
                id = 2L, topicId = 2L, pdfId = 200L, chunkId = null, keyConcept = "Betabloqueadores",
                questionText = "P2", correctAnswer = "R2", lastResult = "WRONG"
            )
        )
        val savedFlashcards = listOf(
            NotebookFlashcardEntity(
                id = 9L, topicId = 2L, frontQuestion = "¿Mecanismo?", backAnswer = "Bloqueo beta.",
                keyConcept = "Betabloqueadores", sourcePage = 5
            )
        )

        val summaries = SmartReviewScheduler.groupPendingConceptsByTopic(
            topics = listOf(topicFar, topicSoon),
            concepts = concepts,
            crossRefs = crossRefs,
            savedQuestions = savedQuestions,
            savedFlashcards = savedFlashcards,
            nowMillis = now
        )
        assertEquals(2, summaries.size)
        assertEquals("Farmacología", summaries.first().topicName)
        assertEquals(1, summaries.first().dueCount)
        assertEquals(1, summaries.first().weakDueCount)
        assertEquals(2, summaries.first().daysUntilExam)

        val queue = SmartReviewScheduler.buildQuickReviewQueue(
            topicSummaries = summaries,
            savedQuestions = savedQuestions,
            savedFlashcards = savedFlashcards,
            maxItems = 10
        )
        assertEquals(3, queue.size)
        assertEquals(2L, queue.first().id) // Weak item from topic with exam in 2 days comes first
        assertTrue(queue.any { it.id == -9L && it.questionType == "OPEN" && it.sourcePage == 5 })
    }

    @Test
    fun reminderScheduler_computesDelayWithinNext24Hours() {
        val now = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 19, 18, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val sameDayDelay = SmartReviewReminderScheduler.computeInitialDelayMillis(19, 0, now)
        assertEquals(3_600_000L, sameDayDelay)

        val nextDayDelay = SmartReviewReminderScheduler.computeInitialDelayMillis(8, 0, now)
        assertEquals(14L * 3_600_000L, nextDayDelay)
    }

    @Test
    fun explicitMigration6To7_preservesRowsAndAddsSpacedReviewColumns() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "smart_review_mig_6_7_test.db"
        val dbFile = context.getDatabasePath(dbName)
        if (dbFile.exists()) dbFile.delete()

        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `topics` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `colorHex` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `totalAttempts` INTEGER NOT NULL, `errorCount` INTEGER NOT NULL)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `pdf_documents` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `originalFileName` TEXT NOT NULL, `localFilePath` TEXT NOT NULL, `fileSizeBytes` INTEGER NOT NULL, `pageCount` INTEGER NOT NULL, `rangeStartPage` INTEGER NOT NULL, `rangeEndPage` INTEGER NOT NULL, `processedPages` INTEGER NOT NULL, `totalBatches` INTEGER NOT NULL, `completedBatches` INTEGER NOT NULL, `failedBatchIndex` INTEGER, `status` TEXT NOT NULL, `statusMessage` TEXT NOT NULL, `isSparseOrScanned` INTEGER NOT NULL, `lastUpdatedAt` INTEGER NOT NULL)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `pdf_topic_cross_ref` (`pdfId` INTEGER NOT NULL, `topicId` INTEGER NOT NULL, PRIMARY KEY(`pdfId`, `topicId`), FOREIGN KEY(`pdfId`) REFERENCES `pdf_documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`topicId`) REFERENCES `topics`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pdf_topic_cross_ref_topicId` ON `pdf_topic_cross_ref` (`topicId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pdf_topic_cross_ref_pdfId` ON `pdf_topic_cross_ref` (`pdfId`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `pdf_chunks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `pdfId` INTEGER NOT NULL, `batchIndex` INTEGER NOT NULL, `startPage` INTEGER NOT NULL, `endPage` INTEGER NOT NULL, `chapterTitle` TEXT NOT NULL, `contentText` TEXT NOT NULL, `aiSummary` TEXT NOT NULL, `isAiIndexed` INTEGER NOT NULL, `batchStatus` TEXT NOT NULL, `failedAttempts` INTEGER NOT NULL, `lastErrorMessage` TEXT NOT NULL, FOREIGN KEY(`pdfId`) REFERENCES `pdf_documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pdf_chunks_pdfId` ON `pdf_chunks` (`pdfId`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `study_questions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `topicId` INTEGER NOT NULL, `pdfId` INTEGER, `chunkId` INTEGER, `questionText` TEXT NOT NULL, `questionType` TEXT NOT NULL, `optionsJson` TEXT NOT NULL, `correctAnswer` TEXT NOT NULL, `keyConcept` TEXT NOT NULL, `sourceHint` TEXT NOT NULL, `explanation` TEXT NOT NULL DEFAULT '', `sourcePage` INTEGER DEFAULT NULL, `miniChallengePrompt` TEXT NOT NULL DEFAULT '', `miniChallengeAnswer` TEXT NOT NULL DEFAULT '', `attemptCount` INTEGER NOT NULL, `errorCount` INTEGER NOT NULL, `easeFactor` REAL NOT NULL, `intervalHours` INTEGER NOT NULL, `nextReviewAt` INTEGER NOT NULL, `lastResult` TEXT NOT NULL)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_study_questions_topicId` ON `study_questions` (`topicId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_study_questions_pdfId` ON `study_questions` (`pdfId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_study_questions_chunkId` ON `study_questions` (`chunkId`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `error_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `topicId` INTEGER NOT NULL, `topicName` TEXT NOT NULL, `pdfId` INTEGER, `questionId` INTEGER, `questionText` TEXT NOT NULL, `userAnswer` TEXT NOT NULL, `whatIsWrong` TEXT NOT NULL, `whyIsWrong` TEXT NOT NULL, `howToFix` TEXT NOT NULL, `followUpQuestion` TEXT NOT NULL, `personalityUsed` TEXT NOT NULL, `resolved` INTEGER NOT NULL, `timestamp` INTEGER NOT NULL)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_error_history_topicId` ON `error_history` (`topicId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_error_history_pdfId` ON `error_history` (`pdfId`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `study_sessions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `mode` TEXT NOT NULL, `topicNamesSummary` TEXT NOT NULL, `totalQuestions` INTEGER NOT NULL, `correctCount` INTEGER NOT NULL, `scorePercent` INTEGER NOT NULL, `failedTopicsSummary` TEXT NOT NULL, `completedAt` INTEGER NOT NULL)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `concept_map` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `pdfId` INTEGER NOT NULL, `conceptKey` TEXT NOT NULL, `pdfSha256` TEXT NOT NULL, `conceptName` TEXT NOT NULL, `conceptType` TEXT NOT NULL, `startPage` INTEGER NOT NULL, `endPage` INTEGER NOT NULL, `pagesCsv` TEXT NOT NULL, `sourceExcerpt` TEXT NOT NULL, `importance` TEXT NOT NULL, `relatedConceptKeysJson` TEXT NOT NULL, `masteryState` TEXT NOT NULL, `reviewCount` INTEGER NOT NULL, `lastReviewedAt` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`pdfId`) REFERENCES `pdf_documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_concept_map_pdfId` ON `concept_map` (`pdfId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_concept_map_masteryState` ON `concept_map` (`masteryState`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_concept_map_startPage` ON `concept_map` (`startPage`)")
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_concept_map_pdfId_conceptKey` ON `concept_map` (`pdfId`, `conceptKey`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `pdf_concept_sections` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `pdfId` INTEGER NOT NULL, `sectionIndex` INTEGER NOT NULL, `startPage` INTEGER NOT NULL, `endPage` INTEGER NOT NULL, `status` TEXT NOT NULL, `lastErrorMessage` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`pdfId`) REFERENCES `pdf_documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pdf_concept_sections_pdfId` ON `pdf_concept_sections` (`pdfId`)")
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_pdf_concept_sections_pdfId_sectionIndex` ON `pdf_concept_sections` (`pdfId`, `sectionIndex`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `guided_class_sections` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `pdfId` INTEGER NOT NULL, `sectionIndex` INTEGER NOT NULL, `startPage` INTEGER NOT NULL, `endPage` INTEGER NOT NULL, `tutorId` TEXT NOT NULL, `contentFingerprint` TEXT NOT NULL, `sectionJson` TEXT NOT NULL, `coveredConceptIdsJson` TEXT NOT NULL, `isGapFill` INTEGER NOT NULL, `generatedWithAi` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`pdfId`) REFERENCES `pdf_documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_guided_class_sections_pdfId` ON `guided_class_sections` (`pdfId`)")
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_guided_class_sections_pdfId_sectionIndex_tutorId_startPage_endPage` ON `guided_class_sections` (`pdfId`, `sectionIndex`, `tutorId`, `startPage`, `endPage`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `guided_class_progress` (`pdfId` INTEGER PRIMARY KEY NOT NULL, `topicId` INTEGER NOT NULL, `activeTutorId` TEXT NOT NULL, `usedConceptMap` INTEGER NOT NULL, `currentSectionIndex` INTEGER NOT NULL, `totalSections` INTEGER NOT NULL, `totalConceptCount` INTEGER NOT NULL, `coveredConceptIdsJson` TEXT NOT NULL, `completedCheckpointsJson` TEXT NOT NULL, `completed` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`pdfId`) REFERENCES `pdf_documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_guided_class_progress_topicId` ON `guided_class_progress` (`topicId`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `ai_response_cache` (`cacheKey` TEXT PRIMARY KEY NOT NULL, `featureType` TEXT NOT NULL, `tutorId` TEXT NOT NULL, `profanityIntensity` INTEGER NOT NULL, `contentHash` TEXT NOT NULL, `responseJson` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_response_cache_featureType` ON `ai_response_cache` (`featureType`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_response_cache_tutorId` ON `ai_response_cache` (`tutorId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_response_cache_contentHash` ON `ai_response_cache` (`contentHash`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `notebook_flashcards` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `topicId` INTEGER NOT NULL, `pdfId` INTEGER, `chunkId` INTEGER, `frontQuestion` TEXT NOT NULL, `backAnswer` TEXT NOT NULL, `keyConcept` TEXT NOT NULL, `sourcePage` INTEGER, `sourceHint` TEXT NOT NULL, `attemptCount` INTEGER NOT NULL, `errorCount` INTEGER NOT NULL, `easeFactor` REAL NOT NULL, `intervalHours` INTEGER NOT NULL, `nextReviewAt` INTEGER NOT NULL, `lastResult` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_notebook_flashcards_topicId` ON `notebook_flashcards` (`topicId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_notebook_flashcards_pdfId` ON `notebook_flashcards` (`pdfId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_notebook_flashcards_chunkId` ON `notebook_flashcards` (`chunkId`)")

        sqlite.execSQL("INSERT INTO topics VALUES (1, 'Fisiología', 'Tema existente', 123, 1000, 2, 1)")
        sqlite.execSQL("INSERT INTO pdf_documents VALUES (10, 'Apuntes', 'apuntes.pdf', '/tmp/a.pdf', 100, 10, 1, 10, 10, 1, 1, NULL, 'READY', 'OK', 0, 1000)")
        sqlite.execSQL("INSERT INTO concept_map VALUES (50, 10, 'potencial', '', 'Potencial de acción', 'DEFINICION', 2, 2, '2', 'Despolarización rápida', 'ALTA', '[]', 'WEAK', 1, 1000, 1000)")
        sqlite.execSQL("PRAGMA user_version = 6")
        sqlite.close()

        val migrated = Room.databaseBuilder(context, SenseiDatabase::class.java, dbName)
            .addMigrations(
                SenseiDatabase.MIGRATION_1_2,
                SenseiDatabase.MIGRATION_2_3,
                SenseiDatabase.MIGRATION_3_4,
                SenseiDatabase.MIGRATION_4_5,
                SenseiDatabase.MIGRATION_5_6,
                SenseiDatabase.MIGRATION_6_7,
                SenseiDatabase.MIGRATION_7_8
            )
            .allowMainThreadQueries()
            .build()

        try {
            val dao = migrated.senseiDao()
            val topics = dao.getAllTopicsOnce()
            assertEquals(1, topics.size)
            assertEquals("Fisiología", topics.first().name)
            assertEquals(null, topics.first().examDateMillis)

            dao.updateTopicExamDate(1L, 9_999_999L)
            assertEquals(9_999_999L, dao.getAllTopicsOnce().first().examDateMillis)

            val concepts = dao.getConceptsDueByOnce(1000L)
            assertEquals(1, concepts.size)
            assertEquals("Potencial de acción", concepts.first().conceptName)
            assertEquals(0L, concepts.first().nextReviewAt)
            assertEquals(0, concepts.first().intervalDays)

            dao.updateConceptSpacedReview(
                conceptId = 50L,
                masteryState = ConceptMasteryState.MASTERED.id,
                intervalDays = 3,
                nextReviewAt = 5_000_000L,
                reviewedAt = 2_000_000L
            )
            val updated = dao.getConceptsForPdfOnce(10L).first()
            assertEquals(ConceptMasteryState.MASTERED.id, updated.masteryState)
            assertEquals(3, updated.intervalDays)
            assertEquals(5_000_000L, updated.nextReviewAt)
            assertEquals(2, updated.reviewCount)
        } finally {
            migrated.close()
            dbFile.delete()
        }
    }
}
