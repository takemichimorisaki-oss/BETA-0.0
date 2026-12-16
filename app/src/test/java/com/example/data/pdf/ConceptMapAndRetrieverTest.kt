package com.example.data.pdf

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.data.ai.SenseiAiService
import com.example.data.local.ConceptEntity
import com.example.data.local.ConceptImportance
import com.example.data.local.ConceptMasteryState
import com.example.data.local.ConceptType
import com.example.data.local.PdfChunkEntity
import com.example.data.local.PdfConceptSectionEntity
import com.example.data.local.PdfDocumentEntity
import com.example.data.local.SenseiDatabase
import com.example.data.util.TruncatedJsonRepair
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ConceptMapAndRetrieverTest {

    @Test
    fun `explicit Room Migration 2 to 3 preserves all v2 data and enables concept_map CRUD`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_v2_v3_test_${System.nanoTime()}.db"
        val dbFile: File = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqlite.execSQL("PRAGMA foreign_keys = ON")
        sqlite.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `topics` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `name` TEXT NOT NULL,
                `description` TEXT NOT NULL,
                `colorHex` INTEGER NOT NULL,
                `createdAt` INTEGER NOT NULL,
                `totalAttempts` INTEGER NOT NULL,
                `errorCount` INTEGER NOT NULL
            )
            """.trimIndent()
        )
        sqlite.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `pdf_documents` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `title` TEXT NOT NULL,
                `originalFileName` TEXT NOT NULL,
                `localFilePath` TEXT NOT NULL,
                `fileSizeBytes` INTEGER NOT NULL,
                `pageCount` INTEGER NOT NULL,
                `rangeStartPage` INTEGER NOT NULL,
                `rangeEndPage` INTEGER NOT NULL,
                `processedPages` INTEGER NOT NULL,
                `totalBatches` INTEGER NOT NULL,
                `completedBatches` INTEGER NOT NULL,
                `failedBatchIndex` INTEGER,
                `status` TEXT NOT NULL,
                `statusMessage` TEXT NOT NULL,
                `isSparseOrScanned` INTEGER NOT NULL,
                `lastUpdatedAt` INTEGER NOT NULL
            )
            """.trimIndent()
        )
        sqlite.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `pdf_topic_cross_ref` (
                `pdfId` INTEGER NOT NULL,
                `topicId` INTEGER NOT NULL,
                PRIMARY KEY(`pdfId`, `topicId`),
                FOREIGN KEY(`pdfId`) REFERENCES `pdf_documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`topicId`) REFERENCES `topics`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pdf_topic_cross_ref_topicId` ON `pdf_topic_cross_ref` (`topicId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pdf_topic_cross_ref_pdfId` ON `pdf_topic_cross_ref` (`pdfId`)")
        sqlite.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `pdf_chunks` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `pdfId` INTEGER NOT NULL,
                `batchIndex` INTEGER NOT NULL,
                `startPage` INTEGER NOT NULL,
                `endPage` INTEGER NOT NULL,
                `chapterTitle` TEXT NOT NULL,
                `contentText` TEXT NOT NULL,
                `aiSummary` TEXT NOT NULL,
                `isAiIndexed` INTEGER NOT NULL,
                `batchStatus` TEXT NOT NULL DEFAULT 'PENDING',
                `failedAttempts` INTEGER NOT NULL DEFAULT 0,
                `lastErrorMessage` TEXT NOT NULL DEFAULT '',
                FOREIGN KEY(`pdfId`) REFERENCES `pdf_documents`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pdf_chunks_pdfId` ON `pdf_chunks` (`pdfId`)")
        sqlite.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `study_questions` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `topicId` INTEGER NOT NULL,
                `pdfId` INTEGER,
                `chunkId` INTEGER,
                `questionText` TEXT NOT NULL,
                `questionType` TEXT NOT NULL,
                `optionsJson` TEXT NOT NULL,
                `correctAnswer` TEXT NOT NULL,
                `keyConcept` TEXT NOT NULL,
                `sourceHint` TEXT NOT NULL,
                `attemptCount` INTEGER NOT NULL,
                `errorCount` INTEGER NOT NULL,
                `easeFactor` REAL NOT NULL,
                `intervalHours` INTEGER NOT NULL,
                `nextReviewAt` INTEGER NOT NULL,
                `lastResult` TEXT NOT NULL
            )
            """.trimIndent()
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_study_questions_topicId` ON `study_questions` (`topicId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_study_questions_pdfId` ON `study_questions` (`pdfId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_study_questions_chunkId` ON `study_questions` (`chunkId`)")
        sqlite.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `error_history` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `topicId` INTEGER NOT NULL,
                `topicName` TEXT NOT NULL,
                `pdfId` INTEGER,
                `questionId` INTEGER,
                `questionText` TEXT NOT NULL,
                `userAnswer` TEXT NOT NULL,
                `whatIsWrong` TEXT NOT NULL,
                `whyIsWrong` TEXT NOT NULL,
                `howToFix` TEXT NOT NULL,
                `followUpQuestion` TEXT NOT NULL,
                `personalityUsed` TEXT NOT NULL,
                `resolved` INTEGER NOT NULL,
                `timestamp` INTEGER NOT NULL
            )
            """.trimIndent()
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_error_history_topicId` ON `error_history` (`topicId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_error_history_pdfId` ON `error_history` (`pdfId`)")
        sqlite.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `study_sessions` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `mode` TEXT NOT NULL,
                `topicNamesSummary` TEXT NOT NULL,
                `totalQuestions` INTEGER NOT NULL,
                `correctCount` INTEGER NOT NULL,
                `scorePercent` INTEGER NOT NULL,
                `failedTopicsSummary` TEXT NOT NULL,
                `completedAt` INTEGER NOT NULL
            )
            """.trimIndent()
        )

        sqlite.execSQL(
            "INSERT INTO topics (id, name, description, colorHex, createdAt, totalAttempts, errorCount) " +
                "VALUES (7, 'Hueso Alveolar', 'Estructura cortical y trabecular', 4281908984, 1700000000000, 18, 4)"
        )
        sqlite.execSQL(
            "INSERT INTO pdf_documents (id, title, originalFileName, localFilePath, fileSizeBytes, pageCount, rangeStartPage, rangeEndPage, processedPages, totalBatches, completedBatches, failedBatchIndex, status, statusMessage, isSparseOrScanned, lastUpdatedAt) " +
                "VALUES (21, 'Histología Alveolar 65p', 'hueso.pdf', '/tmp/hueso.pdf', 524288, 65, 1, 65, 65, 13, 13, NULL, 'INDEXED', 'Listo', 0, 1700000000000)"
        )
        sqlite.execSQL("INSERT INTO pdf_topic_cross_ref (pdfId, topicId) VALUES (21, 7)")
        sqlite.execSQL(
            "INSERT INTO pdf_chunks (id, pdfId, batchIndex, startPage, endPage, chapterTitle, contentText, aiSummary, isAiIndexed, batchStatus, failedAttempts, lastErrorMessage) " +
                "VALUES (500, 21, 0, 1, 5, 'Cortical alveolar', 'Lámina dura y fibras de Sharpey insertadas en hueso fasciculado.', 'Resumen cortical', 1, 'INDEXED', 0, '')"
        )
        sqlite.execSQL(
            "INSERT INTO study_questions (id, topicId, pdfId, chunkId, questionText, questionType, optionsJson, correctAnswer, keyConcept, sourceHint, attemptCount, errorCount, easeFactor, intervalHours, nextReviewAt, lastResult) " +
                "VALUES (600, 7, 21, 500, '¿Qué es la lámina dura radiográfica?', 'OPEN', '[]', 'Cortical alveolar adyacente al ligamento', 'Lámina dura', 'Pág. 2', 3, 1, 2.4, 12, 1700086400000, 'CORRECT')"
        )
        sqlite.execSQL(
            "INSERT INTO error_history (id, topicId, topicName, pdfId, questionId, questionText, userAnswer, whatIsWrong, whyIsWrong, howToFix, followUpQuestion, personalityUsed, resolved, timestamp) " +
                "VALUES (700, 7, 'Hueso Alveolar', 21, 600, '¿Qué es el hueso fasciculado?', 'Hueso esponjoso', 'Confundió cortical con esponjoso', 'El fasciculado recubre el alveolo con fibras de Sharpey', 'Recuerda inserción periodontal', '¿Dónde se inserta?', 'CALM_MENTOR', 0, 1700000050000)"
        )
        sqlite.execSQL(
            "INSERT INTO study_sessions (id, mode, topicNamesSummary, totalQuestions, correctCount, scorePercent, failedTopicsSummary, completedAt) " +
                "VALUES (800, 'EXAM_SIMULATOR', 'Hueso Alveolar', 12, 10, 83, '', 1700000100000)"
        )
        sqlite.execSQL("PRAGMA user_version = 2")
        sqlite.close()

        // Explicit MIGRATION_2_3 without fallbackToDestructiveMigration()
        val migratedDb = Room.databaseBuilder(context, SenseiDatabase::class.java, dbName)
            .addMigrations(SenseiDatabase.MIGRATION_1_2, SenseiDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()

        try {
            val dao = migratedDb.senseiDao()
            assertEquals(1, dao.getAllTopicsOnce().size)
            assertEquals("Hueso Alveolar", dao.getAllTopicsOnce().first().name)
            assertEquals(1, dao.getPdfsWithTopicsOnce().size)
            assertEquals(65, dao.getPdfsWithTopicsOnce().first().pdf.pageCount)
            assertEquals(1, dao.getChunksForPdfOnce(21L).size)
            assertEquals("INDEXED", dao.getChunksForPdfOnce(21L).first().batchStatus)
            assertEquals(1, dao.getAllQuestionsOnce().size)
            assertEquals(1, dao.getAllErrorHistoryOnce().size)
            assertEquals(1, dao.getAllSessionsOnce().size)

            // Verify new v3 tables work and mastery defaults to UNSEEN
            val insertedIds = dao.insertConceptsIgnore(
                listOf(
                    ConceptEntity(
                        pdfId = 21L,
                        conceptKey = "lamina_dura_p2",
                        pdfSha256 = "abc123",
                        conceptName = "Lámina dura alveolar",
                        conceptType = ConceptType.ESTRUCTURA_ANATOMICA.id,
                        startPage = 2,
                        endPage = 3,
                        pagesCsv = "2, 3",
                        sourceExcerpt = "La pared del alveolo se observa radiográficamente como una línea radiopaca continua.",
                        importance = ConceptImportance.ALTA.id
                    )
                )
            )
            assertEquals(1, insertedIds.size)
            val savedConcept = dao.getConceptsForPdfOnce(21L).first()
            assertEquals(ConceptMasteryState.UNSEEN.id, savedConcept.masteryState)
            assertEquals(0, savedConcept.reviewCount)

            // Explicit real-user mastery update
            dao.updateConceptMastery(savedConcept.id, ConceptMasteryState.MASTERED.id, 1700000999000L)
            val updated = dao.getConceptsForPdfOnce(21L).first()
            assertEquals(ConceptMasteryState.MASTERED.id, updated.masteryState)
            assertEquals(1, updated.reviewCount)

            dao.insertConceptSection(
                PdfConceptSectionEntity(
                    pdfId = 21L,
                    sectionIndex = 0,
                    startPage = 1,
                    endPage = 3,
                    status = ConceptMapGenerator.SECTION_STATUS_INDEXED
                )
            )
            assertEquals(1, dao.getConceptSectionsForPdfOnce(21L).size)

            // Cascade delete when PDF deleted
            dao.deletePdf(21L)
            assertTrue(dao.getConceptsForPdfOnce(21L).isEmpty())
            assertTrue(dao.getConceptSectionsForPdfOnce(21L).isEmpty())
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }

    @Test
    fun `adaptive 1 to 3 page windowing covers full 65 page document and flags no-text pages`() {
        val pages = (1..65).map { p ->
            when {
                // Scanned / no-text pages 11..12
                p in 11..12 -> PageTextSlice(p, "  ")
                // Very dense single pages 25 and 40 (> 2,800 chars) -> 1-page window each
                p == 25 || p == 40 -> PageTextSlice(
                    p,
                    "Contenido clínico extenso de la página $p sobre anatomía periodontal y diagnóstico diferencial. ".repeat(35)
                )
                // Standard short pages (~320 chars) -> grouped into 3-page windows
                else -> PageTextSlice(
                    p,
                    "Página $p: descripción anatómica e histológica del hueso alveolar, cemento radicular y ligamento periodontal en odontología clínica. ".repeat(2)
                )
            }
        }

        val windows = ConceptMapGenerator.buildAdaptivePageWindows(pages, "sha_65p")
        assertTrue(windows.isNotEmpty())
        assertEquals(1, windows.first().startPage)
        assertEquals(65, windows.last().endPage)

        // Verify contiguous 1..65 coverage without gaps
        var expectedNext = 1
        for (win in windows) {
            assertEquals(expectedNext, win.startPage)
            assertTrue(win.endPage >= win.startPage)
            assertTrue((win.endPage - win.startPage + 1) in 1..3)
            expectedNext = win.endPage + 1
        }
        assertEquals(66, expectedNext)

        // Dense pages must isolate into 1-page windows
        val win25 = windows.first { 25 in it.startPage..it.endPage }
        assertEquals(25, win25.startPage)
        assertEquals(25, win25.endPage)
        assertTrue(win25.hasText)

        // Scanned pages must be marked NO_TEXT (hasText = false) without failing
        val noTextWin = windows.first { 11 in it.startPage..it.endPage }
        assertFalse(noTextWin.hasText)
        assertEquals(11, noTextWin.startPage)
        assertEquals(12, noTextWin.endPage)

        // Short pages group in 3-page windows
        val win1 = windows.first()
        assertEquals(1, win1.startPage)
        assertEquals(3, win1.endPage)
        assertTrue(win1.hasText)
        assertTrue(win1.combinedTextWithMarkers.contains("[PÁGINA 1]"))
        assertTrue(win1.combinedTextWithMarkers.contains("[PÁGINA 3]"))
    }

    @Test
    fun `truncated JSON repair recovers valid concepts from cut-off Gemini stream`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val aiService = SenseiAiService(context)

        val truncatedStream = """
            ```json
            {
              "concepts": [
                {
                  "id": "c_p4_1",
                  "concepto": "Fibras oblicuas del ligamento periodontal",
                  "tipo": "ESTRUCTURA_ANATOMICA",
                  "paginas": [4],
                  "textoFuente": "Son el grupo más numeroso y soportan las fuerzas masticatorias axiales.",
                  "importancia": "ALTA",
                  "relaciones": ["Cemento radicular", "Hueso fasciculado"]
                },
                {
                  "id": "c_p5_2",
                  "concepto": "Espesor biológico periodontal",
                  "tipo": "DATO_NUMERICO",
                  "paginas": [5],
                  "textoFuente": "Mide aproximadamente 0.15 a 0.38 mm en adultos jóvenes.",
                  "importancia": "ALTA",
                  "relaciones": ["Fibras de Sharpey"]
                },
                {
                  "id": "c_p6_3",
                  "concepto": "Concepto cortado a la mitad
        """.trimIndent()

        val repairedObj = TruncatedJsonRepair.repairAndParseObject(
            rawJson = truncatedStream,
            requiredArrayKey = "concepts",
            itemValidator = { item ->
                item.optString("concepto").isNotBlank() &&
                    (item.optString("textoFuente").isNotBlank() || (item.optJSONArray("paginas")?.length() ?: 0) > 0)
            }
        )
        assertNotNull(repairedObj)

        val parsed = aiService.parseConceptMapSectionJson(
            rawJson = truncatedStream,
            startPage = 4,
            endPage = 6,
            sectionIndex = 1
        )
        assertEquals(2, parsed.concepts.size)
        assertEquals("Fibras oblicuas del ligamento periodontal", parsed.concepts[0].conceptName)
        assertEquals(ConceptType.ESTRUCTURA_ANATOMICA.id, parsed.concepts[0].conceptType)
        assertEquals(listOf(4), parsed.concepts[0].pages)
        assertEquals("Espesor biológico periodontal", parsed.concepts[1].conceptName)
        assertEquals(ConceptType.DATO_NUMERICO.id, parsed.concepts[1].conceptType)
    }

    @Test
    fun `PdfContextRetriever covers all quartiles of 65 pages and preserves full source text`() {
        val pdf = PdfDocumentEntity(
            id = 99L,
            title = "Periodoncia Clínica 65p",
            originalFileName = "perio65.pdf",
            localFilePath = "/tmp/perio65.pdf",
            fileSizeBytes = 1_000_000L,
            pageCount = 65,
            rangeStartPage = 1,
            rangeEndPage = 65
        )
        val longDetail = "Texto completo del libro sin recorte de 550 caracteres: ".repeat(16) // ~880 chars
        val chunks = (0 until 13).map { batchIdx ->
            val sp = batchIdx * 5 + 1
            val ep = (sp + 4).coerceAtMost(65)
            val specialText = if (sp >= 61) {
                "$longDetail En la página 62 se describe la vascularización terminal mediante arterias perforantes de la cresta alveolar y plexo subepitelial."
            } else {
                "$longDetail Contenido histológico y clínico correspondiente a las páginas $sp a $ep."
            }
            PdfChunkEntity(
                id = (batchIdx + 1).toLong(),
                pdfId = 99L,
                batchIndex = batchIdx,
                startPage = sp,
                endPage = ep,
                chapterTitle = "Capítulo págs. $sp-$ep",
                contentText = specialText,
                aiSummary = "Resumen corto",
                isAiIndexed = true
            )
        }

        val concepts = listOf(
            ConceptEntity(
                id = 1L,
                pdfId = 99L,
                conceptKey = "c_p2_1",
                conceptName = "Fibras transeptales",
                conceptType = ConceptType.ESTRUCTURA_ANATOMICA.id,
                startPage = 2,
                endPage = 2,
                pagesCsv = "2",
                sourceExcerpt = "Se extienden interproximalmente sobre la cresta alveolar.",
                importance = ConceptImportance.ALTA.id,
                masteryState = ConceptMasteryState.MASTERED.id
            ),
            ConceptEntity(
                id = 2L,
                pdfId = 99L,
                conceptKey = "c_p62_1",
                conceptName = "Arterias perforantes de la cresta alveolar",
                conceptType = ConceptType.ESTRUCTURA_ANATOMICA.id,
                startPage = 62,
                endPage = 62,
                pagesCsv = "62",
                sourceExcerpt = "Aportan irrigación al ligamento periodontal a través de conductos de Volkmann.",
                importance = ConceptImportance.ALTA.id,
                masteryState = ConceptMasteryState.WEAK.id
            )
        )

        val retrieved = PdfContextRetriever.rankAndAssemble(
            chunks = chunks,
            concepts = concepts,
            pdfsById = mapOf(99L to pdf),
            queryText = "arterias perforantes cresta alveolar vascularización",
            preferredPage = 62,
            maxChars = 22_000,
            maxChunks = 10
        )

        assertTrue(retrieved.excerpts.isNotEmpty())
        assertTrue(retrieved.coveredMinPage <= 5)
        assertTrue("Expected late pages (>=60) covered, got max=${retrieved.coveredMaxPage}", retrieved.coveredMaxPage >= 61)
        assertTrue(retrieved.formattedContext.contains("arterias perforantes", ignoreCase = true))
        assertTrue("Should preserve source text beyond old 550-char limit", retrieved.excerpts.first().length > 650)
        assertEquals(2L, retrieved.targetConcepts.first().id)
    }

    @Test
    fun `manual concept map scheduling enqueues work on demand without auto-starting`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context)

        PdfIndexingWorkScheduler.enqueueConceptMapForPdf(
            context = context,
            pdfId = 77L,
            onlyFailedSections = false
        )

        val workInfos = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(PdfIndexingWorker.UNIQUE_WORK_NAME)
            .get()

        assertTrue(workInfos.isNotEmpty())
        assertTrue(
            workInfos.any {
                it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING
            }
        )
    }
}
