package com.example.guidedclass

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.SenseiAiService
import com.example.data.local.ConceptEntity
import com.example.data.local.ConceptImportance
import com.example.data.local.ConceptMasteryState
import com.example.data.local.ConceptType
import com.example.data.local.GuidedClassProgressEntity
import com.example.data.local.GuidedClassSectionCacheEntity
import com.example.data.local.PdfChunkEntity
import com.example.data.local.PdfDocumentEntity
import com.example.data.local.PdfTopicCrossRef
import com.example.data.local.SenseiDatabase
import com.example.data.local.TopicEntity
import com.example.data.pdf.PdfVaultManager
import com.example.model.AiPersonality
import com.example.model.PdfStatus
import com.example.ui.guidedclass.GuidedClassDiagramNode
import com.example.ui.guidedclass.GuidedClassDiagramType
import com.example.ui.guidedclass.GuidedClassGenerator
import com.example.ui.guidedclass.GuidedClassPlan
import com.example.ui.guidedclass.PriorKnowledgeLevel
import com.example.ui.guidedclass.GuidedClassProgressStore
import com.example.ui.guidedclass.GuidedClassSectionBlueprint
import com.example.ui.guidedclass.GuidedClassStep
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

@RunWith(RobolectricTestRunner::class)
class GuidedClassTest {

    @Test
    fun progressStore_savesResumedStepCoveredConceptsAndTutorPerTopic() {
        val context = RuntimeEnvironment.getApplication()
        val store = GuidedClassProgressStore(context)

        store.saveProgress(
            pdfId = 42L,
            topicId = 7L,
            stepIndex = 5,
            totalSteps = 20,
            completed = false,
            coveredConceptsCount = 18,
            totalConceptsCount = 58,
            activeTutorId = AiPersonality.CALM_MENTOR.id
        )

        val saved = store.getProgress(42L)
        assertNotNull(saved)
        assertEquals(5, saved?.lastStepIndex)
        assertEquals(20, saved?.totalSteps)
        assertEquals(false, saved?.completed)
        assertEquals(7L, saved?.topicId)
        assertEquals(18, saved?.coveredConceptsCount)
        assertEquals(58, saved?.totalConceptsCount)
        assertEquals(AiPersonality.CALM_MENTOR.id, saved?.activeTutorId)
        assertEquals(42L, store.getLastPdfForTopic(7L))

        val encodedSet = GuidedClassProgressStore.encodeLongSet(setOf(10L, 25L, 40L))
        assertEquals(setOf(10L, 25L, 40L), GuidedClassProgressStore.decodeLongSet(encodedSet))

        val encodedMap = GuidedClassProgressStore.encodeCheckpointMap(mapOf(0 to setOf(0, 1), 3 to setOf(0)))
        assertEquals(mapOf(0 to setOf(0, 1), 3 to setOf(0)), GuidedClassProgressStore.decodeCheckpointMap(encodedMap))
    }

    @Test
    fun progressStore_cachesAndInvalidatesPlanByFingerprint() {
        val context = RuntimeEnvironment.getApplication()
        val store = GuidedClassProgressStore(context)

        val plan = GuidedClassPlan(
            topicId = 5L,
            topicName = "Termodinámica",
            pdfId = 19L,
            pdfTitle = "Primera Ley.pdf",
            totalPages = 12,
            generatedWithAi = true,
            warningBanner = null,
            steps = listOf(
                GuidedClassStep(
                    index = 0,
                    title = "Conservación de la energía",
                    keyIdeas = listOf("ΔU = Q - W", "La energía no se crea ni se destruye"),
                    formulasOrRules = listOf("ΔU = Q - W"),
                    boardSummaryNote = "Págs. 1-3",
                    diagramType = GuidedClassDiagramType.FLOW_STEPS,
                    diagramTitle = "Flujo energético",
                    diagramNodes = listOf(
                        GuidedClassDiagramNode("Calor Q", "Entrada térmica"),
                        GuidedClassDiagramNode("Trabajo W", "Salida mecánica")
                    ),
                    sourcePage1Based = 2,
                    hasVisualInPdf = false,
                    toshiroExplanation = "Observa la relación exacta entre calor y trabajo según tu PDF.",
                    checkpointQuestion = "¿Cuál es la relación entre Q, W y ΔU según la primera ley?",
                    expectedAnswerHint = "ΔU = Q - W; la energía se conserva"
                )
            )
        )

        store.saveCachedPlan(plan, contentFingerprint = "fp_v1")

        val hit = store.loadCachedPlan(19L, "fp_v1", 5L, "Termodinámica")
        assertNotNull(hit)
        assertEquals(1, hit?.steps?.size)
        assertTrue(hit?.generatedWithAi == true)
        assertEquals("Conservación de la energía", hit?.steps?.first()?.title)
        assertEquals(
            "¿Cuál es la relación entre Q, W y ΔU según la primera ley?",
            hit?.steps?.first()?.checkpointQuestion
        )
        assertEquals("ΔU = Q - W; la energía se conserva", hit?.steps?.first()?.expectedAnswerHint)

        val miss = store.loadCachedPlan(19L, "fp_v2_changed", 5L, "Termodinámica")
        assertNull(miss)
    }

    @Test
    fun progressStore_synthesizesFallbackCheckpointsWhenLegacyPlanHasNone() {
        val context = RuntimeEnvironment.getApplication()
        val store = GuidedClassProgressStore(context)

        val legacyPlan = GuidedClassPlan(
            topicId = 9L,
            topicName = "Biología",
            pdfId = 88L,
            pdfTitle = "Célula.pdf",
            totalPages = 6,
            generatedWithAi = false,
            warningBanner = null,
            steps = listOf(
                GuidedClassStep(
                    index = 0,
                    title = "Membrana celular",
                    keyIdeas = listOf("Regula el paso de sustancias"),
                    formulasOrRules = emptyList(),
                    boardSummaryNote = "Pág. 1",
                    diagramType = GuidedClassDiagramType.CONCEPT_CARDS,
                    diagramTitle = "Componentes",
                    diagramNodes = emptyList(),
                    sourcePage1Based = 1,
                    hasVisualInPdf = false,
                    toshiroExplanation = "La membrana delimita la célula."
                ),
                GuidedClassStep(
                    index = 1,
                    title = "Mitocondria",
                    keyIdeas = listOf("Produce ATP mediante respiración celular"),
                    formulasOrRules = listOf("Glucosa + O₂ -> ATP"),
                    boardSummaryNote = "Pág. 2",
                    diagramType = GuidedClassDiagramType.CONCEPT_CARDS,
                    diagramTitle = "Energía",
                    diagramNodes = emptyList(),
                    sourcePage1Based = 2,
                    hasVisualInPdf = false,
                    toshiroExplanation = "La mitocondria genera la energía celular."
                )
            )
        )

        store.saveCachedPlan(legacyPlan, contentFingerprint = "fp_legacy")
        val loaded = store.loadCachedPlan(88L, "fp_legacy", 9L, "Biología")
        assertNotNull(loaded)
        assertEquals("", loaded?.steps?.get(0)?.checkpointQuestion)
        assertTrue(loaded?.steps?.get(1)?.checkpointQuestion?.isNotBlank() == true)
        assertTrue(loaded?.steps?.get(1)?.expectedAnswerHint?.contains("ATP") == true)
        assertEquals(AiPersonality.STRICT_DRILL, loaded?.instructor)
    }

    @Test
    fun progressStore_preservesInstructorTutorAcrossCacheRoundTrip() {
        val context = RuntimeEnvironment.getApplication()
        val store = GuidedClassProgressStore(context)

        val sofiPlan = GuidedClassPlan(
            topicId = 15L,
            topicName = "Farmacología",
            pdfId = 99L,
            pdfTitle = "Betalactámicos.pdf",
            totalPages = 8,
            generatedWithAi = true,
            warningBanner = null,
            instructor = AiPersonality.CALM_MENTOR,
            steps = listOf(
                GuidedClassStep(
                    index = 0,
                    title = "Mecanismo de acción",
                    keyIdeas = listOf("Inhiben las PBP"),
                    sourcePage1Based = 1,
                    toshiroExplanation = "Sofi te explica cómo actúan en la pared bacteriana."
                )
            )
        )

        store.saveCachedPlan(sofiPlan, contentFingerprint = "fp_sofi")
        val loaded = store.loadCachedPlan(99L, "fp_sofi", 15L, "Farmacología")
        assertNotNull(loaded)
        assertEquals(AiPersonality.CALM_MENTOR, loaded?.instructor)
    }

    @Test
    fun generator_repairsTruncatedEofStepsJsonPreservingCompleteSteps() {
        val truncatedRaw = """
            ```json
            {
              "steps": [
                {
                  "title": "Introducción clínica",
                  "keyIdeas": ["Idea 1"],
                  "explanation": "Explicación completa del paso 1."
                },
                {
                  "title": "Paso truncado sin cierre",
                  "keyIdeas": ["Idea incompleta
        """.trimIndent()

        val repaired = GuidedClassGenerator.tryRepairTruncatedJson(
            rawJson = truncatedRaw,
            expectStepsArray = true
        )
        assertNotNull(repaired)
        val steps = repaired!!.getJSONArray("steps")
        assertEquals(1, steps.length())
        assertEquals("Introducción clínica", steps.getJSONObject(0).getString("title"))
    }

    @Test
    fun explicitMigration3To4_preservesV3ConceptMapAndCreatesSectionCacheAndProgressTables() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_v3_v4_test_${System.currentTimeMillis()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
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
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pdf_topic_cross_ref_pdfId` ON `pdf_topic_cross_ref` (`pdfId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pdf_topic_cross_ref_topicId` ON `pdf_topic_cross_ref` (`topicId`)")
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
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_concept_map_pdfId` ON `concept_map` (`pdfId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_concept_map_masteryState` ON `concept_map` (`masteryState`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_concept_map_startPage` ON `concept_map` (`startPage`)")
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_concept_map_pdfId_conceptKey` ON `concept_map` (`pdfId`, `conceptKey`)")
        sqlite.execSQL(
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
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_pdf_concept_sections_pdfId` ON `pdf_concept_sections` (`pdfId`)")
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_pdf_concept_sections_pdfId_sectionIndex` ON `pdf_concept_sections` (`pdfId`, `sectionIndex`)")

        sqlite.execSQL(
            "INSERT INTO topics (id, name, description, colorHex, createdAt, totalAttempts, errorCount) " +
                "VALUES (3, 'Endodoncia Clínica', 'Diagnóstico pulpar', 4281908984, 1700000000000, 10, 2)"
        )
        sqlite.execSQL(
            "INSERT INTO pdf_documents (id, title, originalFileName, localFilePath, fileSizeBytes, pageCount, rangeStartPage, rangeEndPage, processedPages, totalBatches, completedBatches, failedBatchIndex, status, statusMessage, isSparseOrScanned, lastUpdatedAt) " +
                "VALUES (31, 'Pulpitis 65p', 'endo.pdf', '/tmp/endo.pdf', 300000, 65, 1, 65, 65, 13, 13, NULL, 'INDEXED', 'Listo', 0, 1700000000000)"
        )
        sqlite.execSQL("INSERT INTO pdf_topic_cross_ref (pdfId, topicId) VALUES (31, 3)")
        sqlite.execSQL(
            "INSERT INTO pdf_chunks (id, pdfId, batchIndex, startPage, endPage, chapterTitle, contentText, aiSummary, isAiIndexed, batchStatus, failedAttempts, lastErrorMessage) " +
                "VALUES (310, 31, 0, 1, 3, 'Pulpitis reversible', 'Dolor breve provocado por frío que cede al retirar estímulo.', 'Resumen pulpar', 1, 'INDEXED', 0, '')"
        )
        sqlite.execSQL(
            "INSERT INTO concept_map (id, pdfId, conceptKey, pdfSha256, conceptName, conceptType, startPage, endPage, pagesCsv, sourceExcerpt, importance, relatedConceptKeysJson, masteryState, reviewCount, lastReviewedAt, createdAt) " +
                "VALUES (901, 31, 'pulpitis_reversible_p2', 'sha_endo', 'Pulpitis reversible', 'DEFINICION', 2, 2, '2', 'Dolor agudo de corta duración que cede al retirar el estímulo.', 'ALTA', '[]', 'MASTERED', 2, 1700000100000, 1700000000000)"
        )
        sqlite.execSQL(
            "INSERT INTO pdf_concept_sections (id, pdfId, sectionIndex, startPage, endPage, status, lastErrorMessage, updatedAt) " +
                "VALUES (950, 31, 0, 1, 3, 'COMPLETED', '', 1700000000000)"
        )
        sqlite.execSQL("PRAGMA user_version = 3")
        sqlite.close()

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
            assertEquals("Endodoncia Clínica", dao.getAllTopicsOnce().first().name)
            assertEquals(1, dao.getConceptsForPdfOnce(31L).size)
            assertEquals("Pulpitis reversible", dao.getConceptsForPdfOnce(31L).first().conceptName)
            assertEquals(ConceptMasteryState.MASTERED.id, dao.getConceptsForPdfOnce(31L).first().masteryState)
            assertEquals(1, dao.getConceptSectionsForPdfOnce(31L).size)

            // Verify new v4 tables CRUD works
            dao.upsertGuidedClassSectionCache(
                GuidedClassSectionCacheEntity(
                    pdfId = 31L,
                    sectionIndex = 0,
                    startPage = 1,
                    endPage = 3,
                    tutorId = AiPersonality.CALM_MENTOR.id,
                    contentFingerprint = "fp_endo",
                    sectionJson = """{"title":"Pulpitis","toshiroExplanation":"Clase"}""",
                    coveredConceptIdsJson = "[901]",
                    isGapFill = false,
                    generatedWithAi = true
                )
            )
            val cached = dao.getCachedGuidedClassSection(
                pdfId = 31L,
                sectionIndex = 0,
                tutorId = AiPersonality.CALM_MENTOR.id,
                startPage = 1,
                endPage = 3,
                fingerprint = "fp_endo"
            )
            assertNotNull(cached)
            assertEquals("[901]", cached?.coveredConceptIdsJson)

            dao.upsertGuidedClassProgress(
                GuidedClassProgressEntity(
                    pdfId = 31L,
                    topicId = 3L,
                    activeTutorId = AiPersonality.CALM_MENTOR.id,
                    usedConceptMap = true,
                    currentSectionIndex = 0,
                    totalSections = 12,
                    totalConceptCount = 40,
                    coveredConceptIdsJson = "[901]",
                    completedCheckpointsJson = """{"0":[0,1]}""",
                    completed = false
                )
            )
            val progress = dao.getGuidedClassProgress(31L)
            assertNotNull(progress)
            assertEquals(AiPersonality.CALM_MENTOR.id, progress?.activeTutorId)
            assertEquals(12, progress?.totalSections)
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }

    @Test
    fun blueprintPlanner_covers100PercentOf65PagesAndAllConceptsInSmall1To3PageSections() {
        val pdf = PdfDocumentEntity(
            id = 50L,
            title = "Atlas 65p",
            originalFileName = "atlas65.pdf",
            localFilePath = "/tmp/atlas65.pdf",
            fileSizeBytes = 100_000L,
            pageCount = 65,
            rangeStartPage = 1,
            rangeEndPage = 65,
            processedPages = 65,
            status = PdfStatus.INDEXED.id
        )

        val concepts = (1..65).map { page ->
            ConceptEntity(
                id = page.toLong(),
                pdfId = 50L,
                conceptKey = "concepto_$page",
                pdfSha256 = "sha65",
                conceptName = "Concepto página $page",
                conceptType = ConceptType.DEFINICION.id,
                startPage = page,
                endPage = page,
                pagesCsv = "$page",
                sourceExcerpt = "Definición textual de la página $page",
                importance = ConceptImportance.ALTA.id
            )
        }

        val blueprints = GuidedClassGenerator.buildSectionBlueprints(
            pdf = pdf,
            concepts = concepts,
            chunks = emptyList()
        )

        assertTrue(blueprints.isNotEmpty())
        assertEquals(1, blueprints.first().startPage)
        assertEquals(65, blueprints.last().endPage)
        blueprints.forEach { bp ->
            val span = bp.endPage - bp.startPage + 1
            assertTrue("Section ${bp.sectionIndex} exceeded 5 pages ($span)", span in 1..5)
            assertTrue("Section ${bp.sectionIndex} exceeded 8 concepts", bp.targetConcepts.size <= 8)
        }
        val coveredIds = blueprints.flatMap { bp -> bp.targetConcepts.map { it.id } }.toSet()
        assertEquals((1L..65L).toSet(), coveredIds)
    }

    @Test
    fun sectionParser_extractsFullPedagogicalFieldsAndRepairsTruncatedJson() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, SenseiDatabase::class.java).allowMainThreadQueries().build()
        try {
            val aiService = SenseiAiService(context)
            val generator = GuidedClassGenerator(
                appContext = context,
                dao = db.senseiDao(),
                pdfVault = PdfVaultManager(context, db.senseiDao(), aiService),
                aiService = aiService,
                progressStore = GuidedClassProgressStore(context)
            )
            val pdf = PdfDocumentEntity(
                id = 1L,
                title = "Periodoncia",
                originalFileName = "p.pdf",
                localFilePath = "/tmp/p.pdf",
                fileSizeBytes = 1000L,
                pageCount = 20
            )
            val targets = listOf(
                ConceptEntity(
                    id = 11L,
                    pdfId = 1L,
                    conceptKey = "fibra_oblicua",
                    pdfSha256 = "s",
                    conceptName = "Fibras oblicuas",
                    conceptType = ConceptType.ESTRUCTURA_ANATOMICA.id,
                    startPage = 4,
                    endPage = 5,
                    pagesCsv = "4, 5",
                    sourceExcerpt = "Grupo más numeroso del ligamento periodontal.",
                    importance = ConceptImportance.ALTA.id
                ),
                ConceptEntity(
                    id = 12L,
                    pdfId = 1L,
                    conceptKey = "espesor_lp",
                    pdfSha256 = "s",
                    conceptName = "Espesor del ligamento",
                    conceptType = ConceptType.DATO_NUMERICO.id,
                    startPage = 5,
                    endPage = 5,
                    pagesCsv = "5",
                    sourceExcerpt = "Oscila entre 0.15 y 0.38 mm.",
                    importance = ConceptImportance.ALTA.id
                )
            )
            val bp = GuidedClassSectionBlueprint(
                sectionIndex = 1,
                startPage = 4,
                endPage = 5,
                title = "Fibras principales",
                targetConcepts = targets
            )

            // Valid compact section JSON
            val compactJson = """
                {
                  "title": "Fibras y espesor periodontal",
                  "obj": "Dominar la dirección y medida exacta del ligamento.",
                  "concepts": [
                    {
                      "name": "Fibras oblicuas",
                      "def": "Soportan fuerzas verticales masticatorias transformándolas en tensión al hueso alveolar.",
                      "why": "Clave en examen clínico periodontal.",
                      "rel": "Continúan a las fibras horizontales en sentido apical.",
                      "data": "Grupo más numeroso (~80%)",
                      "pg": "Pág. 4"
                    },
                    {
                      "name": "Espesor del ligamento",
                      "def": "Ancho fisiológico en forma de reloj de arena.",
                      "why": "Detecta ensanchamiento radiográfico en trauma oclusal.",
                      "rel": "Depende de la edad y función masticatoria.",
                      "data": "0.15 a 0.38 mm (media 0.25 mm)",
                      "pg": "Pág. 5"
                    }
                  ],
                  "facts": ["0.15 a 0.38 mm en adultos"],
                  "rules": ["Fuerza axial -> tensión ósea"],
                  "ex": "Como cables de suspensión en un puente colgante.",
                  "mistake": "Confundir fibras horizontales con oblicuas en carga axial.",
                  "mnem": "Oblicuas = Oclusión vertical.",
                  "diagType": "COMPARISON_TABLE",
                  "diagTitle": "Fibras vs Función",
                  "tblL": "Estructura",
                  "tblR": "Función según PDF",
                  "rows": [{"l":"Fibras oblicuas","r":"Resisten fuerzas axiales"}],
                  "page": 4,
                  "hasVis": true,
                  "lecture": "En las páginas 4 y 5 vemos las fibras oblicuas y el espesor del ligamento (0.15 a 0.38 mm).",
                  "rem": ["Fibras oblicuas resisten intrusión", "Espesor normal 0.15-0.38 mm"],
                  "qs": [
                    {"q": "¿Qué fibras resisten fuerzas verticales?", "ans": "Fibras oblicuas", "cNames": ["Fibras oblicuas"]},
                    {"q": "¿Cuál es el espesor promedio en mm?", "ans": "0.15 a 0.38 mm (0.25 mm)", "cNames": ["Espesor del ligamento"]}
                  ]
                }
            """.trimIndent()

            val step = generator.parseSectionStepJson(compactJson, pdf, bp, AiPersonality.STRICT_DRILL)
            assertEquals("Dominar la dirección y medida exacta del ligamento.", step.sectionObjective)
            assertEquals(2, step.conceptExplanations.size)
            assertEquals(11L, step.conceptExplanations[0].conceptId)
            assertEquals(12L, step.conceptExplanations[1].conceptId)
            assertEquals("Oblicuas = Oclusión vertical.", step.mnemonicRule)
            assertEquals(2, step.checkpoints.size)
            assertEquals(GuidedClassDiagramType.COMPARISON_TABLE, step.diagramType)

            // Local coverage verification detects 100% coverage vs missing concept
            val covered = GuidedClassGenerator.computeSectionCoveredConceptIds(step, targets)
            assertEquals(setOf(11L, 12L), covered)
            assertTrue(GuidedClassGenerator.findMissingConceptsLocally(targets, covered).isEmpty())

            val omittedCheck = GuidedClassGenerator.findMissingConceptsLocally(targets, setOf(11L))
            assertEquals(listOf(12L), omittedCheck.map { it.id })

            // Also verify truncated section JSON recovers cleanly
            val truncatedSectionJson = """
                {
                  "title": "Fibras y espesor",
                  "obj": "Dominar espesor",
                  "concepts": [
                    {"name": "Espesor del ligamento", "def": "0.15 a 0.38 mm", "why": "Examen", "rel": "Previo", "data": "0.25 mm", "pg": "Pág. 5"}
                  ],
                  "lecture": "El espesor mide 0.15 a 0.38 mm en promedio.",
                  "rem": ["0.15-0.38 mm"],
                  "qs": [{"q": "¿Espesor?", "ans": "0.15-0.38 mm", "cNames": ["Espesor del ligamento"]}],
                  "mnem": "Cadena cortada sin cierre
            """.trimIndent()

            val repairedStep = generator.parseSectionStepJson(truncatedSectionJson, pdf, bp, AiPersonality.OPTIMISTIC_COACH)
            assertEquals("Fibras y espesor", repairedStep.title)
            assertEquals(AiPersonality.OPTIMISTIC_COACH.id, repairedStep.loadedTutorId)
            assertTrue(repairedStep.checkpoints.size >= 2)
        } finally {
            db.close()
        }
    }

    @Test
    fun prepareClassPlanOutline_requiresConceptMapByDefaultAndDetectsPerTutorCache() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, SenseiDatabase::class.java).allowMainThreadQueries().build()
        val dummyFile = File(context.cacheDir, "guided_test_dummy.pdf").apply { writeText("%PDF-1.4 dummy") }
        try {
            val dao = db.senseiDao()
            val aiService = SenseiAiService(context)
            val generator = GuidedClassGenerator(
                appContext = context,
                dao = dao,
                pdfVault = PdfVaultManager(context, dao, aiService),
                aiService = aiService,
                progressStore = GuidedClassProgressStore(context)
            )

            val topicId = dao.insertTopic(TopicEntity(name = "Anatomía Dental", description = "Morfología"))
            val pdfId = dao.insertPdf(
                PdfDocumentEntity(
                    title = "Incisivos",
                    originalFileName = "incisivos.pdf",
                    localFilePath = dummyFile.absolutePath,
                    fileSizeBytes = 1024L,
                    pageCount = 4,
                    rangeStartPage = 1,
                    rangeEndPage = 4,
                    processedPages = 4,
                    status = PdfStatus.INDEXED.id
                )
            )
            dao.insertPdfTopicCrossRef(PdfTopicCrossRef(pdfId = pdfId, topicId = topicId))
            dao.insertChunk(
                PdfChunkEntity(
                    pdfId = pdfId,
                    batchIndex = 0,
                    startPage = 1,
                    endPage = 4,
                    chapterTitle = "Incisivo central",
                    contentText = "Cíngulo prominente y borde incisal recto.",
                    aiSummary = "Anatomía de incisivo central.",
                    isAiIndexed = true,
                    batchStatus = "INDEXED"
                )
            )
            val pdf = dao.getPdfById(pdfId)!!

            // Without concept_map and allowRetrieverFallbackWithoutMap=false -> CONCEPT_MAP_REQUIRED
            val noMapResult = generator.prepareClassPlanOutline(
                topicId = topicId,
                topicName = "Anatomía Dental",
                pdf = pdf,
                tutor = AiPersonality.STRICT_DRILL,
                allowRetrieverFallbackWithoutMap = false
            )
            assertTrue(noMapResult.isFailure)
            assertEquals("CONCEPT_MAP_REQUIRED", noMapResult.exceptionOrNull()?.message)

            // With explicit fallback flag -> succeeds with prominent fallback warningBanner
            val fallbackOutline = generator.prepareClassPlanOutline(
                topicId = topicId,
                topicName = "Anatomía Dental",
                pdf = pdf,
                tutor = AiPersonality.STRICT_DRILL,
                allowRetrieverFallbackWithoutMap = true
            ).getOrThrow()
            assertFalse(fallbackOutline.usedConceptMap)
            assertTrue(fallbackOutline.warningBanner?.contains("sin mapa") == true)

            // Insert concept_map + cache section for STRICT_DRILL ONLY
            dao.insertConceptsIgnore(
                listOf(
                    ConceptEntity(
                        pdfId = pdfId,
                        conceptKey = "cingulo_p1",
                        pdfSha256 = "sha_inc",
                        conceptName = "Cíngulo lingual",
                        conceptType = ConceptType.ESTRUCTURA_ANATOMICA.id,
                        startPage = 1,
                        endPage = 2,
                        pagesCsv = "1, 2",
                        sourceExcerpt = "Prominencia convexa en el tercio cervical lingual.",
                        importance = ConceptImportance.ALTA.id
                    )
                )
            )
            val outlineWithMap = generator.prepareClassPlanOutline(
                topicId = topicId,
                topicName = "Anatomía Dental",
                pdf = pdf,
                tutor = AiPersonality.STRICT_DRILL,
                allowRetrieverFallbackWithoutMap = false
            ).getOrThrow()
            assertTrue(outlineWithMap.usedConceptMap)
            assertEquals(1, outlineWithMap.totalConceptCount)
            assertFalse(outlineWithMap.steps.first().isSectionLoaded)

            val bp0 = outlineWithMap.blueprints.first()
            val stepForCache = GuidedClassStep(
                index = 0,
                title = "Cíngulo lingual",
                toshiroExplanation = "Explicación cacheada de Toshiro.",
                targetConceptIds = bp0.targetConcepts.map { it.id },
                isSectionLoaded = true,
                loadedTutorId = "${AiPersonality.STRICT_DRILL.id}_pk${PriorKnowledgeLevel.SKIMMED.id}"
            )
            dao.upsertGuidedClassSectionCache(
                GuidedClassSectionCacheEntity(
                    pdfId = pdfId,
                    sectionIndex = bp0.sectionIndex,
                    startPage = bp0.startPage,
                    endPage = bp0.endPage,
                    tutorId = "${AiPersonality.STRICT_DRILL.id}_pk${PriorKnowledgeLevel.SKIMMED.id}",
                    contentFingerprint = outlineWithMap.contentFingerprint,
                    sectionJson = GuidedClassProgressStore.serializeStep(stepForCache),
                    coveredConceptIdsJson = "[${bp0.targetConcepts.first().id}]",
                    isGapFill = false,
                    generatedWithAi = true
                )
            )

            // Re-preparing outline hydrates cached Toshiro step without spending quota
            val cachedOutline = generator.prepareClassPlanOutline(
                topicId = topicId,
                topicName = "Anatomía Dental",
                pdf = pdf,
                tutor = AiPersonality.STRICT_DRILL,
                allowRetrieverFallbackWithoutMap = false
            ).getOrThrow()
            assertTrue(cachedOutline.steps.first().isSectionLoaded)

            // Cache check distinguishes Toshiro (cached=true) vs Sofi (cached=false -> triggers quota warning in UI)
            assertTrue(
                generator.isSectionCachedForTutor(
                    pdfId = pdfId,
                    sectionIndex = bp0.sectionIndex,
                    startPage = bp0.startPage,
                    endPage = bp0.endPage,
                    tutor = AiPersonality.STRICT_DRILL,
                    fingerprint = outlineWithMap.contentFingerprint
                )
            )
            assertFalse(
                generator.isSectionCachedForTutor(
                    pdfId = pdfId,
                    sectionIndex = bp0.sectionIndex,
                    startPage = bp0.startPage,
                    endPage = bp0.endPage,
                    tutor = AiPersonality.CALM_MENTOR,
                    fingerprint = outlineWithMap.contentFingerprint
                )
            )
        } finally {
            db.close()
            dummyFile.delete()
        }
    }
}
