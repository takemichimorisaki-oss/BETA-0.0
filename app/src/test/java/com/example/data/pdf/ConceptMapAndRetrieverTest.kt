package com.example.data.pdf

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.data.ai.ConceptDraft
import com.example.data.ai.SenseiAiService
import com.example.data.local.ConceptEntity
import com.example.data.local.ConceptImportance
import com.example.data.local.ConceptMasteryState
import com.example.data.local.ConceptType
import com.example.data.local.GuidedClassProgressEntity
import com.example.data.local.GuidedClassSectionCacheEntity
import com.example.data.local.PdfChunkEntity
import com.example.data.local.PdfConceptSectionEntity
import com.example.data.local.PdfDocumentEntity
import com.example.data.local.SenseiDatabase
import com.example.data.util.AppDiagnosticLogger
import com.example.data.util.TruncatedJsonRepair
import com.example.ui.guidedclass.GuidedClassProgressStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

        // Explicit MIGRATION_2_3 + MIGRATION_3_4 without fallbackToDestructiveMigration()
        val migratedDb = Room.databaseBuilder(context, SenseiDatabase::class.java, dbName)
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

    @Test
    fun `deterministic noise filter removes cover metadata on page 1 and sparse pages without touching substantive clinical pages`() {
        AppDiagnosticLogger.clear()
        val richPage4Text = "El cirujano dental debe evaluar el soporte periodontal, la proporción corona-raíz y las fuerzas oclusales antes de indicar una prótesis fija o removible en pacientes parcialmente edéntulos. ".repeat(3)
        val pageLengths = mapOf(
            1 to 140,
            2 to 110,
            4 to richPage4Text.length
        )

        val drafts = listOf(
            ConceptDraft(
                conceptKey = "c_p1_1",
                conceptName = "Dra. Gloria Haydee Franco de Herrera",
                conceptType = ConceptType.DEFINICION.id,
                pages = listOf(1),
                sourceExcerpt = "Docente titular de Rehabilitación Oral",
                importance = ConceptImportance.BAJA.id,
                relatedConcepts = emptyList()
            ),
            ConceptDraft(
                conceptKey = "c_p1_2",
                conceptName = "Cirujana Dental",
                conceptType = ConceptType.DEFINICION.id,
                pages = listOf(1),
                sourceExcerpt = "Universidad Nacional - Facultad de Odontología",
                importance = ConceptImportance.BAJA.id,
                relatedConcepts = emptyList()
            ),
            ConceptDraft(
                conceptKey = "c_p2_1",
                conceptName = "Índice general",
                conceptType = ConceptType.CLASIFICACION.id,
                pages = listOf(2),
                sourceExcerpt = "Tabla de contenidos del tema",
                importance = ConceptImportance.BAJA.id,
                relatedConcepts = emptyList()
            ),
            ConceptDraft(
                conceptKey = "c_p4_1",
                conceptName = "Rol clínico del cirujano dental en rehabilitación protésica",
                conceptType = ConceptType.APLICACION_CLINICA.id,
                pages = listOf(4),
                sourceExcerpt = "El cirujano dental evalúa el soporte periodontal y la proporción corona-raíz antes del reemplazo dentario.",
                importance = ConceptImportance.ALTA.id,
                relatedConcepts = listOf("Soporte periodontal")
            )
        )

        val outcome = ConceptMapNoiseFilter.filterDrafts(
            pdfTitle = "REEMPLAZO DENTARIO",
            drafts = drafts,
            pageTextLengths = pageLengths
        )

        assertEquals(1, outcome.keptDrafts.size)
        assertEquals("Rol clínico del cirujano dental en rehabilitación protésica", outcome.keptDrafts.first().conceptName)
        assertEquals(3, outcome.discarded.size)
        assertTrue(AppDiagnosticLogger.logs.value.any { it.tag == "ConceptMapNoiseFilter" && it.message.contains("Cirujana Dental") })
    }

    @Test
    fun `tolerant truncated json repair keeps valid concepts even when one element is incomplete`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val aiService = SenseiAiService(context)

        val streamWithMalformedItem = """
            {
              "concepts": [
                {
                  "id": "c_p3_1",
                  "concepto": "Pilar protésico",
                  "tipo": "ESTRUCTURA_ANATOMICA",
                  "paginas": [3],
                  "textoFuente": "Diente natural o implante que sostiene la prótesis fija.",
                  "importancia": "ALTA"
                },
                {
                  "id": "c_p3_broken",
                  "concepto": ""
                },
                {
                  "id": "c_p4_2",
                  "concepto": "Póntico higiénico",
                  "tipo": "APLICACION_CLINICA",
                  "paginas": [4],
                  "textoFuente": "No contacta con el reborde edéntulo para facilitar la limpieza.",
                  "importancia": "MEDIA"
                }
              ]
            }
        """.trimIndent()

        val parsed = aiService.parseConceptMapSectionJson(
            rawJson = streamWithMalformedItem,
            startPage = 3,
            endPage = 4,
            sectionIndex = 1,
            pdfTitle = "REEMPLAZO DENTARIO",
            pageTextLengths = mapOf(3 to 800, 4 to 850)
        )

        assertEquals(2, parsed.concepts.size)
        assertEquals("Pilar protésico", parsed.concepts[0].conceptName)
        assertEquals("Póntico higiénico", parsed.concepts[1].conceptName)
    }

    @Test
    fun `computePageCoverageGaps distinguishes NO_TEXT, FAILED, and empty-with-text pages`() {
        val sections = listOf(
            PdfConceptSectionEntity(pdfId = 1L, sectionIndex = 0, startPage = 1, endPage = 2, status = ConceptMapGenerator.SECTION_STATUS_NO_TEXT),
            PdfConceptSectionEntity(pdfId = 1L, sectionIndex = 1, startPage = 3, endPage = 4, status = ConceptMapGenerator.SECTION_STATUS_INDEXED),
            PdfConceptSectionEntity(pdfId = 1L, sectionIndex = 2, startPage = 5, endPage = 6, status = ConceptMapGenerator.SECTION_STATUS_FAILED)
        )
        val concepts = listOf(
            ConceptEntity(
                pdfId = 1L,
                conceptKey = "c_p4_1",
                conceptName = "Ley de Ante",
                startPage = 4,
                endPage = 4,
                pagesCsv = "4",
                sourceExcerpt = "La superficie periodontal de los pilares debe igualar o superar la de los dientes ausentes."
            )
        )

        val report = ConceptMapGenerator.computePageCoverageGaps(1, 6, concepts, sections)
        assertEquals(listOf(1, 2), report.noTextPages)
        assertEquals(listOf(3), report.emptyWithTextPages)
        assertEquals(listOf(5, 6), report.failedPages)
        assertEquals(1, report.coveredPagesCount)
        assertEquals(listOf(1, 2, 3, 5, 6), report.allZeroConceptPages)
    }

    @Test
    fun `staged regeneration keeps old map on incomplete failure and preserves mastery plus isolates class sync on commit`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, SenseiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.senseiDao()
            val aiService = SenseiAiService(context)
            val generator = ConceptMapGenerator(context, dao, aiService)
            val prefStore = GuidedClassProgressStore(context)

            val pdf1Id = dao.insertPdf(
                PdfDocumentEntity(
                    id = 101L,
                    title = "Reemplazo Dentario",
                    originalFileName = "reemplazo.pdf",
                    localFilePath = "/tmp/non_existent_reemplazo.pdf",
                    fileSizeBytes = 1024L,
                    pageCount = 4,
                    rangeStartPage = 1,
                    rangeEndPage = 4
                )
            )
            val pdf2Id = dao.insertPdf(
                PdfDocumentEntity(
                    id = 202L,
                    title = "Otro PDF Intacto",
                    originalFileName = "otro.pdf",
                    localFilePath = "/tmp/non_existent_otro.pdf",
                    fileSizeBytes = 1024L,
                    pageCount = 2,
                    rangeStartPage = 1,
                    rangeEndPage = 2
                )
            )

            // Old concepts for PDF 1 (one MASTERED, one obsolete cover concept)
            dao.insertConceptsIgnore(
                listOf(
                    ConceptEntity(
                        pdfId = pdf1Id,
                        conceptKey = "old_1",
                        conceptName = "Prótesis parcial removible",
                        startPage = 2,
                        endPage = 2,
                        pagesCsv = "2",
                        sourceExcerpt = "Texto previo",
                        masteryState = ConceptMasteryState.MASTERED.id,
                        reviewCount = 4,
                        lastReviewedAt = 1700001234000L
                    ),
                    ConceptEntity(
                        pdfId = pdf1Id,
                        conceptKey = "old_2",
                        conceptName = "Concepto eliminado",
                        startPage = 3,
                        endPage = 3,
                        pagesCsv = "3",
                        sourceExcerpt = "Texto viejo",
                        masteryState = ConceptMasteryState.SEEN.id,
                        reviewCount = 1,
                        lastReviewedAt = 1700000000000L
                    )
                )
            )
            val oldPdf1Concepts = dao.getConceptsForPdfOnce(pdf1Id)
            val oldMasteredId = oldPdf1Concepts.first { it.conceptName == "Prótesis parcial removible" }.id
            val oldObsoleteId = oldPdf1Concepts.first { it.conceptName == "Concepto eliminado" }.id

            // Old concept + class state for PDF 2 (must remain completely untouched!)
            dao.insertConceptsIgnore(
                listOf(
                    ConceptEntity(
                        pdfId = pdf2Id,
                        conceptKey = "pdf2_c1",
                        conceptName = "Endodoncia",
                        startPage = 1,
                        endPage = 1,
                        pagesCsv = "1",
                        sourceExcerpt = "Pulpa dental"
                    )
                )
            )
            dao.upsertGuidedClassSectionCache(
                GuidedClassSectionCacheEntity(
                    pdfId = pdf1Id, sectionIndex = 0, startPage = 1, endPage = 2,
                    tutorId = "STRICT_DRILL", contentFingerprint = "fp1", sectionJson = "{}"
                )
            )
            dao.upsertGuidedClassSectionCache(
                GuidedClassSectionCacheEntity(
                    pdfId = pdf2Id, sectionIndex = 0, startPage = 1, endPage = 2,
                    tutorId = "STRICT_DRILL", contentFingerprint = "fp2", sectionJson = "{}"
                )
            )
            dao.upsertGuidedClassProgress(
                GuidedClassProgressEntity(
                    pdfId = pdf1Id,
                    topicId = 1L,
                    activeTutorId = "STRICT_DRILL",
                    currentSectionIndex = 0,
                    totalSections = 2,
                    totalConceptCount = 2,
                    coveredConceptIdsJson = GuidedClassProgressStore.encodeLongSet(setOf(oldMasteredId, oldObsoleteId)),
                    completed = true
                )
            )
            dao.upsertGuidedClassProgress(
                GuidedClassProgressEntity(
                    pdfId = pdf2Id,
                    topicId = 2L,
                    activeTutorId = "STRICT_DRILL",
                    currentSectionIndex = 0,
                    totalSections = 1,
                    totalConceptCount = 1,
                    coveredConceptIdsJson = "[999]",
                    completed = false
                )
            )
            prefStore.saveProgress(
                pdfId = pdf1Id, topicId = 1L, stepIndex = 0, totalSteps = 2,
                completed = true, coveredConceptsCount = 2, totalConceptsCount = 2
            )
            prefStore.saveProgress(
                pdfId = pdf2Id, topicId = 2L, stepIndex = 0, totalSteps = 1,
                completed = false, coveredConceptsCount = 1, totalConceptsCount = 1
            )

            // 1. Offline or failed regeneration must leave old map & class cache untouched
            val offlineResult = generator.regenerateConceptMapForPdf(pdfId = pdf1Id, isOnline = false)
            assertEquals(ConceptMapRunOutcome.OFFLINE, offlineResult.outcome)
            assertEquals(2, dao.getConceptsForPdfOnce(pdf1Id).size)
            assertEquals(1, dao.getAllCachedGuidedClassSectionsForPdf(pdf1Id).size)

            // 2. Stage a partial regeneration draft with 1 failed section in ConceptMapRegenerationStore
            val stagingStore = ConceptMapRegenerationStore(context)
            stagingStore.savePlan(
                StagedConceptRegenPlan(
                    pdfId = pdf1Id,
                    fileSha256 = "new_sha",
                    startedAt = 1L,
                    updatedAt = 2L,
                    sections = listOf(
                        StagedConceptSection(
                            sectionIndex = 0,
                            startPage = 1,
                            endPage = 2,
                            status = ConceptMapGenerator.SECTION_STATUS_INDEXED,
                            drafts = listOf(
                                ConceptDraft(
                                    conceptKey = "c_p2_new1",
                                    conceptName = "Prótesis parcial removible",
                                    conceptType = ConceptType.DEFINICION.id,
                                    pages = listOf(2),
                                    sourceExcerpt = "Nueva cita ampliada",
                                    importance = ConceptImportance.ALTA.id,
                                    relatedConcepts = emptyList()
                                ),
                                ConceptDraft(
                                    conceptKey = "c_p2_new2",
                                    conceptName = "Conector mayor",
                                    conceptType = ConceptType.ESTRUCTURA_ANATOMICA.id,
                                    pages = listOf(2),
                                    sourceExcerpt = "Une ambos lados de la arcada.",
                                    importance = ConceptImportance.ALTA.id,
                                    relatedConcepts = emptyList()
                                )
                            )
                        ),
                        StagedConceptSection(
                            sectionIndex = 1,
                            startPage = 3,
                            endPage = 4,
                            status = ConceptMapGenerator.SECTION_STATUS_FAILED,
                            lastErrorMessage = "Error simulado de cuota"
                        )
                    )
                )
            )

            // Old map MUST still be untouched while staged draft sits with failure
            assertEquals(2, dao.getConceptsForPdfOnce(pdf1Id).size)
            assertEquals(1, dao.getAllCachedGuidedClassSectionsForPdf(pdf1Id).size)
            assertTrue(generator.stagingStatusesByPdf.value[pdf1Id]?.hasPartialWithFailures == true)

            // 3. Explicit user-confirmed partial apply replaces ONLY pdf1Id, preserves mastery, and syncs class ONLY for pdf1Id
            val commitResult = generator.applyPartialRegenerationForPdf(pdf1Id)
            assertEquals(2, commitResult.conceptsCount)
            assertNull(generator.stagingStatusesByPdf.value[pdf1Id])

            val updatedPdf1Concepts = dao.getConceptsForPdfOnce(pdf1Id)
            val matchedNewConcept = updatedPdf1Concepts.first { it.conceptName == "Prótesis parcial removible" }
            val brandNewConcept = updatedPdf1Concepts.first { it.conceptName == "Conector mayor" }
            assertEquals(ConceptMasteryState.MASTERED.id, matchedNewConcept.masteryState)
            assertEquals(4, matchedNewConcept.reviewCount)
            assertEquals(1700001234000L, matchedNewConcept.lastReviewedAt)
            assertEquals(ConceptMasteryState.UNSEEN.id, brandNewConcept.masteryState)

            // Class cache cleared ONLY for pdf1Id; pdf2Id untouched!
            assertTrue(dao.getAllCachedGuidedClassSectionsForPdf(pdf1Id).isEmpty())
            assertEquals(1, dao.getAllCachedGuidedClassSectionsForPdf(pdf2Id).size)
            assertEquals(1, dao.getConceptsForPdfOnce(pdf2Id).size)

            // Class progress remaps coveredConceptIds for pdf1Id (only matched concept ID survives, no dangling obsolete ID)
            val updatedClassProg = dao.getGuidedClassProgress(pdf1Id)!!
            val remappedIds = GuidedClassProgressStore.decodeLongSet(updatedClassProg.coveredConceptIdsJson)
            assertEquals(setOf(matchedNewConcept.id), remappedIds)
            assertEquals(2, updatedClassProg.totalConceptCount)
            assertFalse(updatedClassProg.completed) // Because a brand new uncovered concept was added

            // Store pref synced cleanly for pdf1Id
            val updatedPref1 = prefStore.getProgress(pdf1Id)!!
            assertEquals(1, updatedPref1.coveredConceptsCount)
            assertEquals(2, updatedPref1.totalConceptsCount)
            assertEquals("[999]", dao.getGuidedClassProgress(pdf2Id)!!.coveredConceptIdsJson)
        } finally {
            db.close()
        }
    }

    @Test
    fun `deterministic cleanupStoredNoiseConcepts removes saved page 1 junk and syncs guided class state`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, SenseiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.senseiDao()
            val generator = ConceptMapGenerator(context, dao, SenseiAiService(context))
            val pdfId = dao.insertPdf(
                PdfDocumentEntity(
                    id = 303L,
                    title = "Reemplazo Dentario",
                    originalFileName = "reemplazo.pdf",
                    localFilePath = "/tmp/non_existent_reemplazo2.pdf",
                    fileSizeBytes = 1024L,
                    pageCount = 3,
                    rangeStartPage = 1,
                    rangeEndPage = 3
                )
            )
            dao.insertChunk(
                PdfChunkEntity(
                    pdfId = pdfId,
                    batchIndex = 0,
                    startPage = 3,
                    endPage = 3,
                    chapterTitle = "Pág 3",
                    contentText = "El cirujano dental evalúa el soporte periodontal, oclusión céntrica y pilares antes de diseñar la prótesis fija definitiva. ".repeat(4),
                    aiSummary = "Resumen",
                    isAiIndexed = true
                )
            )
            dao.insertConceptsIgnore(
                listOf(
                    ConceptEntity(
                        pdfId = pdfId,
                        conceptKey = "junk_p1",
                        conceptName = "Dra. Gloria Haydee Franco de Herrera",
                        startPage = 1,
                        endPage = 1,
                        pagesCsv = "1",
                        sourceExcerpt = "Cirujana Dental - Universidad"
                    ),
                    ConceptEntity(
                        pdfId = pdfId,
                        conceptKey = "valid_p3",
                        conceptName = "Cirujano dental en diagnóstico protésico",
                        startPage = 3,
                        endPage = 3,
                        pagesCsv = "3",
                        sourceExcerpt = "Evalúa soporte periodontal y oclusión antes del diseño protésico."
                    )
                )
            )
            val inserted = dao.getConceptsForPdfOnce(pdfId)
            val junkId = inserted.first { it.conceptKey == "junk_p1" }.id
            val validId = inserted.first { it.conceptKey == "valid_p3" }.id

            dao.upsertGuidedClassSectionCache(
                GuidedClassSectionCacheEntity(
                    pdfId = pdfId, sectionIndex = 0, startPage = 1, endPage = 3,
                    tutorId = "STRICT_DRILL", contentFingerprint = "fp", sectionJson = "{}"
                )
            )
            dao.upsertGuidedClassProgress(
                GuidedClassProgressEntity(
                    pdfId = pdfId,
                    topicId = 1L,
                    activeTutorId = "STRICT_DRILL",
                    coveredConceptIdsJson = GuidedClassProgressStore.encodeLongSet(setOf(junkId, validId)),
                    totalConceptCount = 2,
                    completed = true
                )
            )

            val removedCount = generator.cleanupStoredNoiseConcepts(pdfId)
            assertEquals(1, removedCount)
            val remaining = dao.getConceptsForPdfOnce(pdfId)
            assertEquals(1, remaining.size)
            assertEquals("Cirujano dental en diagnóstico protésico", remaining.first().conceptName)
            assertTrue(dao.getAllCachedGuidedClassSectionsForPdf(pdfId).isEmpty())

            val syncedProgress = dao.getGuidedClassProgress(pdfId)!!
            assertEquals(setOf(validId), GuidedClassProgressStore.decodeLongSet(syncedProgress.coveredConceptIdsJson))
            assertEquals(1, syncedProgress.totalConceptCount)
        } finally {
            db.close()
        }
    }
}
