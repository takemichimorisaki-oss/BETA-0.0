package com.example.data.pdf

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.example.data.ai.BatchAiResult
import com.example.data.ai.GeneratedQuestionDraft
import com.example.data.ai.SenseiAiService
import com.example.data.local.PdfDocumentEntity
import com.example.data.local.SenseiDatabase
import com.example.data.local.TopicEntity
import com.example.model.PdfStatus
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PdfIndexingAndCacheTest {

    private lateinit var context: Context
    private lateinit var db: SenseiDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        File(context.filesDir, "pdf_index_hash_cache_v1.json").delete()
        db = Room.inMemoryDatabaseBuilder(context, SenseiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
        File(context.filesDir, "pdf_index_hash_cache_v1.json").delete()
    }

    @Test
    fun `hash cache persists and deduplicates identical content`() {
        val sampleFile = File(context.cacheDir, "hash_sample.txt").apply {
            writeText("Contenido de anatomia cardiaca y fisiologia respiratoria")
        }
        val shaA = PdfIndexHashCache.computeFileSha256(sampleFile)
        val shaB = PdfIndexHashCache.computeFileSha256(sampleFile)
        assertEquals(64, shaA.length)
        assertEquals(shaA, shaB)

        val hash1 = PdfIndexHashCache.computeBatchContentHash(
            fileSha256 = shaA,
            extractedText = "El corazon   bombea\n\nsangre oxigenada hacia todo el sistema circulatorio humano.",
            startPage = 1,
            endPage = 5,
            isSparseBatch = false
        )
        val hash2 = PdfIndexHashCache.computeBatchContentHash(
            fileSha256 = "different-file-sha",
            extractedText = "El corazon bombea sangre oxigenada hacia todo el sistema circulatorio humano.",
            startPage = 1,
            endPage = 5,
            isSparseBatch = false
        )
        assertEquals("Normalized text hash should deduplicate across identical text", hash1, hash2)

        val sparseHash1 = PdfIndexHashCache.computeBatchContentHash(
            fileSha256 = shaA,
            extractedText = "",
            startPage = 1,
            endPage = 5,
            isSparseBatch = true
        )
        val sparseHash2 = PdfIndexHashCache.computeBatchContentHash(
            fileSha256 = "other-sha",
            extractedText = "",
            startPage = 1,
            endPage = 5,
            isSparseBatch = true
        )
        assertNotEquals("Sparse scanned batches must stay scoped by file SHA-256", sparseHash1, sparseHash2)

        val writerCache = PdfIndexHashCache(context)
        writerCache.putCachedBatch(
            contentHash = hash1,
            result = BatchAiResult(
                chapterTitle = "Sistema Cardiovascular",
                summary = "Resumen cached del corazon y circulacion.",
                generatedQuestions = listOf(
                    GeneratedQuestionDraft(
                        questionText = "Que organo bombea la sangre?",
                        questionType = "OPEN",
                        options = emptyList(),
                        correctAnswer = "El corazon",
                        keyConcept = "Cardiologia",
                        sourceHint = "Pag. 1"
                    )
                )
            )
        )

        val readerCache = PdfIndexHashCache(context)
        val restored = readerCache.getCachedBatch(hash2)
        assertNotNull(restored)
        assertEquals("Sistema Cardiovascular", restored!!.chapterTitle)
        assertEquals(1, restored.generatedQuestions.size)
        assertEquals("El corazon", restored.generatedQuestions.first().correctAnswer)
    }

    @Test
    fun `processPdfBatches saves local chunks immediately and reuses SHA256 cache`() = runTest {
        val dao = db.senseiDao()
        val topicId = dao.insertTopic(TopicEntity(name = "Fisiologia", description = "Test"))
        val aiService = SenseiAiService(context)
        val vault = PdfVaultManager(context, dao, aiService)
        vault.ensurePdfBoxInitialized()

        val pdfFile = File(context.cacheDir, "cached_study_doc.pdf")
        PDDocument().use { doc ->
            val page = PDPage()
            doc.addPage(page)
            PDPageContentStream(doc, page).use { stream ->
                stream.beginText()
                stream.setFont(PDType1Font.HELVETICA, 12f)
                stream.newLineAtOffset(50f, 700f)
                stream.showText("La sinapsis quimica libera neurotransmisores en el espacio sinaptico.")
                stream.newLineAtOffset(0f, -18f)
                stream.showText("El boton presinaptico permite la comunicacion neuronal mediante vesiculas quimicas.")
                stream.endText()
            }
            doc.save(pdfFile)
        }

        // First run in local mode: verifies progressive immediate local extraction
        val pdfId = dao.insertPdf(
            PdfDocumentEntity(
                title = "Sinapsis",
                originalFileName = "sinapsis.pdf",
                localFilePath = pdfFile.absolutePath,
                fileSizeBytes = pdfFile.length(),
                pageCount = 1,
                rangeStartPage = 1,
                rangeEndPage = 1,
                totalBatches = 1
            )
        )
        dao.insertPdfTopicCrossRef(com.example.data.local.PdfTopicCrossRef(pdfId = pdfId, topicId = topicId))

        val localResult = vault.processPdfBatches(
            pdfId = pdfId,
            startFromBatch = 0,
            useAiIndexing = false,
            isOnline = false
        )
        assertEquals(PdfBatchOutcome.LOCAL_ONLY, localResult.outcome)
        assertEquals(PdfStatus.LOCAL_TEXT_ONLY.id, dao.getPdfById(pdfId)?.status)
        val localChunks = dao.getChunksForPdfOnce(pdfId)
        assertEquals(1, localChunks.size)
        assertTrue(localChunks.first().contentText.contains("sinapsis", ignoreCase = true))
        val localQuestions = dao.getAllQuestionsOnce().filter { it.pdfId == pdfId }
        assertTrue(localQuestions.isNotEmpty())

        // Seed SHA-256 hash cache for extracted text and run online AI pass without touching network
        val contentHash = PdfIndexHashCache.computeBatchContentHash(
            fileSha256 = PdfIndexHashCache.computeFileSha256(pdfFile),
            extractedText = localChunks.first().contentText,
            startPage = 1,
            endPage = 1,
            isSparseBatch = false
        )
        PdfIndexHashCache(context).putCachedBatch(
            contentHash = contentHash,
            result = BatchAiResult(
                chapterTitle = "Sinapsis Quimica",
                summary = "Los neurotransmisores cruzan la hendidura sinaptica.",
                generatedQuestions = listOf(
                    GeneratedQuestionDraft(
                        questionText = "Como se transmiten las senales en una sinapsis quimica?",
                        questionType = "OPEN",
                        options = emptyList(),
                        correctAnswer = "Mediante neurotransmisores",
                        keyConcept = "Sinapsis",
                        sourceHint = "Pags. 1-1"
                    )
                )
            )
        )

        val cachedAiResult = vault.processPdfBatches(
            pdfId = pdfId,
            startFromBatch = 0,
            useAiIndexing = true,
            isOnline = true
        )
        assertEquals(PdfBatchOutcome.COMPLETED, cachedAiResult.outcome)
        assertEquals(PdfStatus.INDEXED.id, dao.getPdfById(pdfId)?.status)
        val indexedChunk = dao.getChunksForPdfOnce(pdfId).first()
        assertTrue(indexedChunk.isAiIndexed)
        assertEquals("Sinapsis Quimica", indexedChunk.chapterTitle)
        val aiQuestions = dao.getAllQuestionsOnce().filter { it.pdfId == pdfId }
        assertEquals(1, aiQuestions.size)
        assertEquals("Mediante neurotransmisores", aiQuestions.first().correctAnswer)
    }

    @Test
    fun `scheduler enqueues unique work and empty worker returns success`() = runTest {
        PdfIndexingWorkScheduler.enqueueBatch(
            context = context,
            pdfIds = longArrayOf(42L),
            startBatches = intArrayOf(0),
            useAiIndexing = true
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

        val emptyWorker = TestListenableWorkerBuilder<PdfIndexingWorker>(context)
            .setInputData(workDataOf(PdfIndexingWorker.KEY_PDF_IDS to longArrayOf()))
            .build()
        val result = emptyWorker.doWork()
        assertEquals(ListenableWorker.Result.success(), result)
    }
}
