package com.example.data.pdf

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.SenseiAiService
import com.example.data.local.PdfChunkEntity
import com.example.data.local.SenseiDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class PdfPageOcrTest {

    private lateinit var context: Context
    private lateinit var db: SenseiDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SenseiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        File(context.filesDir, "pdf_ocr_cache_v1.json").delete()
    }

    @After
    fun tearDown() {
        db.close()
        File(context.filesDir, "pdf_ocr_cache_v1.json").delete()
    }

    @Test
    fun `idempotent Ocr block merge and chunk content management`() {
        val baseText = "Texto embebido inicial de la página 1 y 2."
        val page2Block = PdfOcrContentMerger.formatPageBlock(
            pageNumber = 2,
            isImageOnly = false,
            transcribedText = "Texto OCR literal de la página 2 con hallazgos clínicos.",
            visualDescription = "Esquema anatómico molar."
        )

        val mergedOnce = PdfOcrContentMerger.mergeChunkContent(
            existingContent = baseText,
            updatedOcrBlocks = mapOf(2 to page2Block)
        )
        assertTrue(mergedOnce.contains("Texto embebido inicial"))
        assertTrue(mergedOnce.contains("[OCR Pág. 2]"))
        assertTrue(mergedOnce.contains("Texto OCR literal"))

        // Run merge second time (idempotent): should not duplicate [OCR Pág. 2]
        val mergedTwice = PdfOcrContentMerger.mergeChunkContent(
            existingContent = mergedOnce,
            updatedOcrBlocks = mapOf(2 to page2Block)
        )
        val ocrOccurrences = Regex("\\[OCR Pág\\.\\s*2\\]").findAll(mergedTwice).count()
        assertEquals("Idempotent merge must not duplicate OCR block", 1, ocrOccurrences)

        val extractedPages = PdfOcrContentMerger.extractOcrPagesInText(mergedTwice)
        assertEquals(setOf(2), extractedPages)
    }

    @Test
    fun `re-indexing or reprocessing batch preserves Ocr blocks without deletion or duplication`() {
        val originalChunkWithOcr = PdfChunkEntity(
            pdfId = 20L,
            batchIndex = 0,
            startPage = 1,
            endPage = 3,
            chapterTitle = "Págs. 1–3",
            contentText = "Texto base anterior.\n\n[OCR Pág. 2]\nOCR guardado previamente.\n[/OCR Pág. 2]",
            aiSummary = "",
            isAiIndexed = false
        )

        val reindexedNewBaseText = "Nuevo texto base escaneado tras re-indexar o sustituir con mismo archivo."
        val mergedOnReindex = PdfOcrContentMerger.mergeChunkContent(
            existingContent = originalChunkWithOcr.contentText,
            newBaseEmbeddedText = reindexedNewBaseText
        )

        assertTrue("New base text must be present", mergedOnReindex.contains(reindexedNewBaseText))
        assertTrue("Existing OCR block must be preserved", mergedOnReindex.contains("[OCR Pág. 2]"))
        assertTrue("OCR transcribed text must be preserved", mergedOnReindex.contains("OCR guardado previamente"))
        assertEquals("OCR block count must remain 1", 1, Regex("\\[OCR Pág\\.\\s*2\\]").findAll(mergedOnReindex).count())
    }

    @Test
    fun `PdfPageOcrStore reconstructs state from chunks when disk cache is missing`() {
        val fileSha = "abc987sha256"
        val store = PdfPageOcrStore(context)

        val chunkEntity = PdfChunkEntity(
            pdfId = 10L,
            batchIndex = 0,
            startPage = 1,
            endPage = 3,
            chapterTitle = "Págs. 1–3",
            contentText = "[OCR Pág. 2]\nTexto OCR recuperado de chunk.\n[/OCR Pág. 2]",
            aiSummary = "",
            isAiIndexed = false
        )

        // Clear filesDir cache file to simulate missing disk cache after backup restore
        File(context.filesDir, "pdf_ocr_cache_v1.json").delete()

        val effective = store.getEffectiveOcrRecordsForPdf(10L, fileSha, listOf(chunkEntity))
        assertTrue(effective.containsKey(2))
        assertEquals("Texto OCR recuperado de chunk.", effective[2]?.transcribedText)
        assertTrue(effective[2]?.isReadableTextAvailable == true)
    }

    @Test
    fun `parsePageOcrJson handles standard and image-only responses correctly`() {
        val jsonStandard = """
            {
              "textoTranscrito": "Hallazgo clínico en encía adherida.",
              "descripcionVisual": "Fotografía clínica de periodonto.",
              "soloImagenSinTexto": false,
              "notasIlegibilidad": ""
            }
        """.trimIndent()

        val parsedStandard = SenseiAiService(context).parsePageOcrJson(jsonStandard, pageNumber = 4)
        assertFalse(parsedStandard.isImageOnlyNoReadableText)
        assertEquals("Hallazgo clínico en encía adherida.", parsedStandard.transcribedText)
        assertEquals("Fotografía clínica de periodonto.", parsedStandard.visualDescription)

        val jsonImageOnly = """
            {
              "textoTranscrito": "",
              "descripcionVisual": "Radiografía panorámica sin texto legible.",
              "soloImagenSinTexto": true,
              "notasIlegibilidad": ""
            }
        """.trimIndent()

        val parsedImageOnly = SenseiAiService(context).parsePageOcrJson(jsonImageOnly, pageNumber = 5)
        assertTrue(parsedImageOnly.isImageOnlyNoReadableText)
        assertEquals("", parsedImageOnly.transcribedText)
        assertTrue(parsedImageOnly.visualDescription.contains("Radiografía"))
    }

    @Test
    fun `image-only Ocr pages generate zero local questions and zero concepts`() {
        val imageOnlyBlock = PdfOcrContentMerger.formatPageBlock(
            pageNumber = 7,
            isImageOnly = true,
            transcribedText = "",
            visualDescription = "Fotografía de lesión periapical."
        )
        val chunk = PdfChunkEntity(
            pdfId = 15L,
            batchIndex = 1,
            startPage = 6,
            endPage = 8,
            chapterTitle = "Págs. 6–8",
            contentText = imageOnlyBlock,
            aiSummary = "",
            isAiIndexed = false
        )

        val localQs = SenseiAiService(context).buildLocalOcrQuestionsFromChunk(
            topicId = 1L,
            pdfId = 15L,
            chunkId = chunk.id,
            pdfTitle = "Radiología Dental",
            startPage = 6,
            endPage = 8,
            chunkContentText = chunk.contentText
        )
        assertTrue("Image-only pages must generate 0 Ocr questions", localQs.isEmpty())

        val readableOnly = PdfOcrContentMerger.extractReadableTextFromOcrBlocksOnly(chunk.contentText)
        assertTrue("Image-only readable text must be blank", readableOnly.isBlank())
    }
}
