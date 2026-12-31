package com.example.data.pdf

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.NotebookFlashcardEntity
import com.example.data.local.PdfChunkEntity
import com.example.data.local.SenseiDatabase
import com.example.data.local.StudyQuestionEntity
import com.example.model.AiPersonality
import com.example.model.TutorExplanationTemplates
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class InfiniteExamAndFlashcardsTest {

    private val sampleChunks = listOf(
        PdfChunkEntity(
            id = 1L,
            pdfId = 10L,
            batchIndex = 0,
            startPage = 12,
            endPage = 14,
            chapterTitle = "Periodoncia Clínica",
            contentText = """
                [OCR Pág. 12]
                La profundidad normal del surco gingival en encía sana oscila entre 1 y 3 mm.
                [/OCR Pág. 12]
                [OCR Pág. 13]
                El ligamento periodontal tiene un espesor promedio aproximado de 0.25 mm y contiene fibras de colágeno tipo I.
                La amoxicilina se administra en dosis de 500 mg cada 8 horas cuando está indicada en infecciones odontogénicas severas.
                [/OCR Pág. 13]
            """.trimIndent()
        )
    )

    @Test
    fun groundingValidator_acceptsRealFactAndResolvesOcrPage() {
        val result = PdfGroundingValidator.verifyAgainstChunks(
            factText = "Amoxicilina 500 mg cada 8 horas",
            keyConcept = "Antibioticoterapia",
            preferredPage = 12,
            chunks = sampleChunks
        )
        assertTrue(result.isGrounded)
        assertEquals(13, result.resolvedPage)
        assertEquals(10L, result.resolvedPdfId)
    }

    @Test
    fun groundingValidator_discardsInventedNumberOrUnrelatedFact() {
        val wrongDose = PdfGroundingValidator.verifyAgainstChunks(
            factText = "Amoxicilina 875 mg cada 12 horas",
            keyConcept = "Antibioticoterapia",
            preferredPage = 13,
            chunks = sampleChunks
        )
        assertFalse(wrongDose.isGrounded)

        val hallucination = PdfGroundingValidator.verifyAgainstChunks(
            factText = "La fotosíntesis ocurre exclusivamente en el cloroplasto verde",
            keyConcept = "Botánica",
            preferredPage = 12,
            chunks = sampleChunks
        )
        assertFalse(hallucination.isGrounded)
    }

    @Test
    fun searchChunksWithCitations_returnsExactOcrPageAndPdfTitle() {
        val hits = PdfGroundingValidator.searchChunksWithCitations(
            queryText = "espesor ligamento periodontal colageno",
            chunks = sampleChunks,
            pdfTitlesById = mapOf(10L to "Carranza Periodoncia"),
            maxResults = 3
        )
        assertTrue(hits.isNotEmpty())
        assertEquals("Carranza Periodoncia", hits.first().pdfTitle)
        assertEquals(13, hits.first().sourcePage)
        assertTrue(hits.first().pageLabel.contains("13"))
    }

    @Test
    fun tutorExplanationTemplates_respectsToshiroLevelsAndMiniChallenge() {
        val q = StudyQuestionEntity(
            id = 5L,
            topicId = 1L,
            pdfId = 10L,
            chunkId = 1L,
            questionText = "¿Es verdadero que el surco gingival sano mide entre 1 y 3 mm?",
            questionType = "TRUE_FALSE",
            correctAnswer = "Verdadero",
            keyConcept = "Surco gingival",
            explanation = "El surco gingival sano mide entre 1 y 3 mm según el texto.",
            sourcePage = 12,
            miniChallengePrompt = "El surco gingival sano mide entre 1 y _____ mm.",
            miniChallengeAnswer = "3"
        )
        val fbLv3Wrong = TutorExplanationTemplates.evaluateExamAnswerLocally(
            question = q,
            userAnswer = "Falso",
            personality = AiPersonality.STRICT_DRILL,
            profanityIntensity = 3
        )
        assertFalse(fbLv3Wrong.isCorrect)
        assertTrue(fbLv3Wrong.senseiComment.contains("Toshiro"))
        assertTrue(fbLv3Wrong.howToFix.contains("Pág. 12"))

        val fbCorrect = TutorExplanationTemplates.evaluateExamAnswerLocally(
            question = q,
            userAnswer = "verdadero",
            personality = AiPersonality.CALM_MENTOR,
            profanityIntensity = 1
        )
        assertTrue(fbCorrect.isCorrect)
        assertTrue(fbCorrect.senseiComment.contains("Sofía"))

        val (ok, _) = TutorExplanationTemplates.checkMiniChallengeAnswer("3", "3")
        assertTrue(ok)
    }

    @Test
    fun roomMigration_5_to_6_preservesQuestionsAndAddsNotebookFlashcards() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "test_sensei_v5_to_v6.db"
        val dbFile: File = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        // Create minimal v5 schema matching SenseiDatabase v5
        val v5 = Room.databaseBuilder(context, SenseiDatabase::class.java, dbName)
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
        v5.close()

        // Re-create strictly at v5 without the new columns/table, then run MIGRATION_5_6
        if (dbFile.exists()) dbFile.delete()
        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `topics` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `colorHex` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `totalAttempts` INTEGER NOT NULL, `errorCount` INTEGER NOT NULL)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `pdf_documents` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `originalFileName` TEXT NOT NULL, `localFilePath` TEXT NOT NULL, `fileSizeBytes` INTEGER NOT NULL, `pageCount` INTEGER NOT NULL, `rangeStartPage` INTEGER NOT NULL, `rangeEndPage` INTEGER NOT NULL, `processedPages` INTEGER NOT NULL, `totalBatches` INTEGER NOT NULL, `completedBatches` INTEGER NOT NULL, `failedBatchIndex` INTEGER, `status` TEXT NOT NULL, `statusMessage` TEXT NOT NULL, `isSparseOrScanned` INTEGER NOT NULL, `lastUpdatedAt` INTEGER NOT NULL)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `pdf_topic_cross_ref` (`pdfId` INTEGER NOT NULL, `topicId` INTEGER NOT NULL, PRIMARY KEY(`pdfId`, `topicId`), FOREIGN KEY(`pdfId`) REFERENCES `pdf_documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`topicId`) REFERENCES `topics`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pdf_topic_cross_ref_topicId` ON `pdf_topic_cross_ref` (`topicId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pdf_topic_cross_ref_pdfId` ON `pdf_topic_cross_ref` (`pdfId`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `pdf_chunks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `pdfId` INTEGER NOT NULL, `batchIndex` INTEGER NOT NULL, `startPage` INTEGER NOT NULL, `endPage` INTEGER NOT NULL, `chapterTitle` TEXT NOT NULL, `contentText` TEXT NOT NULL, `aiSummary` TEXT NOT NULL, `isAiIndexed` INTEGER NOT NULL, `batchStatus` TEXT NOT NULL, `failedAttempts` INTEGER NOT NULL, `lastErrorMessage` TEXT NOT NULL, FOREIGN KEY(`pdfId`) REFERENCES `pdf_documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pdf_chunks_pdfId` ON `pdf_chunks` (`pdfId`)")
        sqlite.execSQL("CREATE TABLE IF NOT EXISTS `study_questions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `topicId` INTEGER NOT NULL, `pdfId` INTEGER, `chunkId` INTEGER, `questionText` TEXT NOT NULL, `questionType` TEXT NOT NULL, `optionsJson` TEXT NOT NULL, `correctAnswer` TEXT NOT NULL, `keyConcept` TEXT NOT NULL, `sourceHint` TEXT NOT NULL, `attemptCount` INTEGER NOT NULL, `errorCount` INTEGER NOT NULL, `easeFactor` REAL NOT NULL, `intervalHours` INTEGER NOT NULL, `nextReviewAt` INTEGER NOT NULL, `lastResult` TEXT NOT NULL)")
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
        sqlite.execSQL("INSERT INTO study_questions VALUES (77, 1, 10, 1, 'Pregunta vieja', 'MULTIPLE_CHOICE', '[\"A\",\"B\"]', 'A', 'Concepto', 'Pág. 5', 1, 0, 2.5, 12, 0, 'CORRECT')")
        sqlite.execSQL("PRAGMA user_version = 5")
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
            val questions = dao.getAllQuestionsOnce()
            assertEquals(1, questions.size)
            assertEquals("Pregunta vieja", questions.first().questionText)
            assertEquals("", questions.first().explanation)

            val insertedId = dao.insertNotebookFlashcard(
                NotebookFlashcardEntity(
                    topicId = 1L,
                    pdfId = 10L,
                    frontQuestion = "¿Cuánto mide el surco gingival sano?",
                    backAnswer = "Entre 1 y 3 mm.",
                    keyConcept = "Surco gingival",
                    sourcePage = 12,
                    sourceHint = "Pág. 12"
                )
            )
            assertNotNull(insertedId)
            val cards = dao.getSpacedNotebookFlashcardsForTopics(listOf(1L), System.currentTimeMillis())
            assertEquals(1, cards.size)
            assertEquals(12, cards.first().sourcePage)
        } finally {
            migrated.close()
            dbFile.delete()
        }
    }
}
