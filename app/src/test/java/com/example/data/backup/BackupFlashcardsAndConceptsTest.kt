package com.example.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ConceptEntity
import com.example.data.local.NotebookFlashcardEntity
import com.example.data.local.PdfChunkEntity
import com.example.data.local.PdfConceptSectionEntity
import com.example.data.local.PdfDocumentEntity
import com.example.data.local.PdfTopicCrossRef
import com.example.data.local.PreferencesRepository
import com.example.data.local.SenseiDatabase
import com.example.data.local.TopicEntity
import com.example.data.pdf.PdfIndexHashCache
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackupFlashcardsAndConceptsTest {

    private lateinit var context: Context
    private lateinit var db: SenseiDatabase
    private lateinit var prefs: PreferencesRepository
    private lateinit var backupManager: BackupManager
    private lateinit var tempFiles: MutableList<File>

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SenseiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefs = PreferencesRepository(context)
        backupManager = BackupManager(context, db.senseiDao(), prefs, db)
        tempFiles = mutableListOf()
    }

    @After
    fun tearDown() {
        db.close()
        tempFiles.forEach { it.delete() }
    }

    private fun createTempFile(name: String, bytes: ByteArray): File {
        val file = File(context.cacheDir, "${System.nanoTime()}_$name")
        file.writeBytes(bytes)
        tempFiles.add(file)
        return file
    }

    private fun createBackupZip(name: String, json: JSONObject, pdfEntries: Map<String, ByteArray> = emptyMap()): File {
        val file = File(context.cacheDir, "${System.nanoTime()}_$name")
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            zip.putNextEntry(ZipEntry("sensei_backup.json"))
            zip.write(json.toString(2).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            pdfEntries.forEach { (entryName, content) ->
                zip.putNextEntry(ZipEntry(entryName))
                zip.write(content)
                zip.closeEntry()
            }
        }
        tempFiles.add(file)
        return file
    }

    @Test
    fun legacySchemaV2Backup_restoresCleanlyWithZeroFlashcardsAndConcepts() = runTest {
        val dao = db.senseiDao()
        val legacyJson = JSONObject().apply {
            put("schemaVersion", 2)
            put("includesPdfFiles", false)
            put("topics", JSONArray().apply {
                put(JSONObject().apply {
                    put("id", 10L)
                    put("name", "Anatomía Legacy")
                    put("description", "Tema viejo")
                })
            })
            put("pdfs", JSONArray().apply {
                put(JSONObject().apply {
                    put("id", 20L)
                    put("title", "Atlas Viejo")
                    put("originalFileName", "atlas.pdf")
                    put("archiveEntry", "pdfs/20_atlas.pdf")
                    put("fileSizeBytes", 1234L)
                    put("pageCount", 12)
                })
            })
            put("crossRefs", JSONArray().apply {
                put(JSONObject().apply {
                    put("pdfId", 20L)
                    put("topicId", 10L)
                })
            })
        }
        val legacyFile = createBackupZip("legacy_v2.zip", legacyJson)

        val res = backupManager.restoreBackupFromUri(Uri.fromFile(legacyFile))
        assertTrue("Expected legacy restore success, got ${res.exceptionOrNull()}", res.isSuccess)
        val summary = res.getOrThrow()
        assertEquals(1, summary.topicsRestored)
        assertEquals(1, summary.pdfRecordsRestored)
        assertEquals(1, summary.pdfsCreatedUnverified)
        assertEquals(0, summary.flashcardsRestored)
        assertEquals(0, summary.conceptsRestored)
        assertEquals(0, summary.conceptSectionsRestored)
        assertNotNull(dao.getTopicByName("Anatomía Legacy"))
        assertEquals(1, dao.getPdfCount())
    }

    @Test
    fun exportAndRestoreFullBackup_preservesFlashcardsConceptsAndSectionsIncludingNullPdfCard() = runTest {
        val dao = db.senseiDao()
        val pdfBytes = "%PDF-1.4\nContenido único de Fisiología\n%%EOF".toByteArray()
        val pdfFile = createTempFile("fisio.pdf", pdfBytes)
        val sha = PdfIndexHashCache.computeFileSha256(pdfFile)

        val topicId = dao.insertTopic(TopicEntity(name = "Fisiología", description = "Manual"))
        val pdfId = dao.insertPdf(
            PdfDocumentEntity(
                title = "Fisiología Renal",
                originalFileName = "fisio.pdf",
                localFilePath = pdfFile.absolutePath,
                fileSizeBytes = pdfBytes.size.toLong(),
                pageCount = 10,
                status = "INDEXED"
            )
        )
        dao.insertPdfTopicCrossRef(PdfTopicCrossRef(pdfId, topicId))
        val chunkId = dao.insertChunk(
            PdfChunkEntity(
                pdfId = pdfId,
                batchIndex = 0,
                startPage = 1,
                endPage = 5,
                chapterTitle = "Nefrona",
                contentText = "Filtración glomerular",
                isAiIndexed = true
            )
        )
        dao.insertConceptSection(
            PdfConceptSectionEntity(
                pdfId = pdfId,
                sectionIndex = 0,
                startPage = 1,
                endPage = 5,
                status = "INDEXED",
                updatedAt = 5000L
            )
        )
        dao.insertConceptsIgnore(
            listOf(
                ConceptEntity(
                    pdfId = pdfId,
                    conceptKey = "filtracion_glomerular",
                    pdfSha256 = sha,
                    conceptName = "Filtración glomerular",
                    conceptType = "PROCESO",
                    startPage = 2,
                    endPage = 3,
                    pagesCsv = "2,3",
                    sourceExcerpt = "Paso de plasma a través de la membrana.",
                    importance = "ALTA",
                    masteryState = "MASTERED",
                    reviewCount = 3,
                    lastReviewedAt = 8000L,
                    nextReviewAt = 99000L,
                    intervalDays = 4
                )
            )
        )
        dao.insertNotebookFlashcard(
            NotebookFlashcardEntity(
                topicId = topicId,
                pdfId = pdfId,
                chunkId = chunkId,
                frontQuestion = "¿Qué es la TFG?",
                backAnswer = "Tasa de filtración glomerular.",
                keyConcept = "Filtración glomerular",
                sourcePage = 2,
                attemptCount = 2,
                errorCount = 1,
                easeFactor = 2.4f,
                intervalHours = 24,
                nextReviewAt = 50000L,
                lastResult = "CORRECT"
            )
        )
        dao.insertNotebookFlashcard(
            NotebookFlashcardEntity(
                topicId = topicId,
                pdfId = null,
                chunkId = null,
                frontQuestion = "Pregunta manual sin PDF",
                backAnswer = "Respuesta manual.",
                lastResult = "UNSEEN"
            )
        )

        val exportFile = File(context.cacheDir, "${System.nanoTime()}_export_full.zip").also { tempFiles.add(it) }
        val exportRes = backupManager.exportBackupToUri(Uri.fromFile(exportFile), includePdfFiles = true)
        assertTrue("Export failed: ${exportRes.exceptionOrNull()}", exportRes.isSuccess)
        val expSummary = exportRes.getOrThrow()
        assertEquals(2, expSummary.flashcardCount)
        assertEquals(1, expSummary.conceptCount)
        assertEquals(1, expSummary.conceptSectionCount)

        // Restore into a brand-new in-memory DB.
        val cleanDb = Room.inMemoryDatabaseBuilder(context, SenseiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val cleanManager = BackupManager(context, cleanDb.senseiDao(), prefs, cleanDb)
            val restoreRes = cleanManager.restoreBackupFromUri(Uri.fromFile(exportFile))
            assertTrue("Restore failed: ${restoreRes.exceptionOrNull()}", restoreRes.isSuccess)
            val rSummary = restoreRes.getOrThrow()
            assertEquals(1, rSummary.pdfRecordsRestored)
            assertEquals(1, rSummary.pdfFilesRestored)
            assertEquals(0, rSummary.pdfsCreatedUnverified)
            assertEquals(2, rSummary.flashcardsRestored)
            assertEquals(1, rSummary.conceptsRestored)
            assertEquals(1, rSummary.conceptSectionsRestored)

            val restoredDao = cleanDb.senseiDao()
            val restoredPdf = restoredDao.getPdfsWithTopicsOnce().single().pdf
            val restoredConcepts = restoredDao.getConceptsForPdfOnce(restoredPdf.id)
            assertEquals(1, restoredConcepts.size)
            assertEquals("MASTERED", restoredConcepts.single().masteryState)
            assertEquals(3, restoredConcepts.single().reviewCount)
            assertEquals(sha, restoredConcepts.single().pdfSha256)

            val restoredSections = restoredDao.getConceptSectionsForPdfOnce(restoredPdf.id)
            assertEquals(1, restoredSections.size)
            assertEquals("INDEXED", restoredSections.single().status)

            val restoredCards = restoredDao.getAllNotebookFlashcardsOnce()
            assertEquals(2, restoredCards.size)
            val pdfCard = restoredCards.first { it.frontQuestion == "¿Qué es la TFG?" }
            assertEquals(restoredPdf.id, pdfCard.pdfId)
            assertNotNull(pdfCard.chunkId)
            assertEquals("CORRECT", pdfCard.lastResult)
            val manualCard = restoredCards.first { it.frontQuestion == "Pregunta manual sin PDF" }
            assertNull(manualCard.pdfId)
        } finally {
            cleanDb.close()
        }
    }

    @Test
    fun restoreSameFullBackupTwice_doesNotDuplicatePdfChunksSectionsConceptsOrFlashcards() = runTest {
        val dao = db.senseiDao()
        val pdfBytes = "%PDF-1.4\nDocumento idempotente único\n%%EOF".toByteArray()
        val pdfFile = createTempFile("idemp.pdf", pdfBytes)
        val sha = PdfIndexHashCache.computeFileSha256(pdfFile)

        val topicId = dao.insertTopic(TopicEntity(name = "Cardiología"))
        val pdfId = dao.insertPdf(
            PdfDocumentEntity(
                title = "Electrocardiograma",
                originalFileName = "ecg.pdf",
                localFilePath = pdfFile.absolutePath,
                fileSizeBytes = pdfBytes.size.toLong(),
                pageCount = 8,
                status = "INDEXED"
            )
        )
        dao.insertPdfTopicCrossRef(PdfTopicCrossRef(pdfId, topicId))
        val chunkId = dao.insertChunk(
            PdfChunkEntity(
                pdfId = pdfId,
                batchIndex = 0,
                startPage = 1,
                endPage = 8,
                chapterTitle = "Ondas",
                contentText = "Complejo QRS",
                isAiIndexed = true
            )
        )
        dao.insertConceptSection(
            PdfConceptSectionEntity(pdfId = pdfId, sectionIndex = 0, startPage = 1, endPage = 8, status = "INDEXED", updatedAt = 1000L)
        )
        dao.insertConceptsIgnore(
            listOf(
                ConceptEntity(
                    pdfId = pdfId,
                    conceptKey = "complejo_qrs",
                    pdfSha256 = sha,
                    conceptName = "Complejo QRS",
                    startPage = 3,
                    endPage = 3,
                    pagesCsv = "3",
                    sourceExcerpt = "Despolarización ventricular."
                )
            )
        )
        dao.insertNotebookFlashcard(
            NotebookFlashcardEntity(
                topicId = topicId,
                pdfId = pdfId,
                chunkId = chunkId,
                frontQuestion = "¿Qué representa QRS?",
                backAnswer = "Despolarización ventricular."
            )
        )

        val exportFile = File(context.cacheDir, "${System.nanoTime()}_idemp.zip").also { tempFiles.add(it) }
        assertTrue(backupManager.exportBackupToUri(Uri.fromFile(exportFile), includePdfFiles = true).isSuccess)

        val targetDb = Room.inMemoryDatabaseBuilder(context, SenseiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val targetManager = BackupManager(context, targetDb.senseiDao(), prefs, targetDb)
            val first = targetManager.restoreBackupFromUri(Uri.fromFile(exportFile))
            val second = targetManager.restoreBackupFromUri(Uri.fromFile(exportFile))
            assertTrue(first.isSuccess)
            assertTrue(second.isSuccess)

            val secondSummary = second.getOrThrow()
            assertEquals(0, secondSummary.pdfRecordsRestored)
            assertEquals(1, secondSummary.pdfRecordsReused)
            assertEquals(0, secondSummary.flashcardsRestored)
            assertEquals(0, secondSummary.conceptsRestored)
            assertEquals(0, secondSummary.conceptSectionsRestored)

            val tDao = targetDb.senseiDao()
            assertEquals(1, tDao.getPdfCount())
            assertEquals(1, tDao.getAllChunksOnce().size)
            assertEquals(1, tDao.getAllConceptSectionsOnce().size)
            assertEquals(1, tDao.getAllConceptsOnce().size)
            assertEquals(1, tDao.getAllNotebookFlashcardsOnce().size)
        } finally {
            targetDb.close()
        }
    }

    @Test
    fun restoreOlderBackup_doesNotRegressLocalConceptOrFlashcardOrIndexedSectionProgress() = runTest {
        val dao = db.senseiDao()
        val pdfBytes = "%PDF-1.4\nPDF para no regresar progreso\n%%EOF".toByteArray()
        val pdfFile = createTempFile("progress.pdf", pdfBytes)
        val sha = PdfIndexHashCache.computeFileSha256(pdfFile)

        val topicId = dao.insertTopic(TopicEntity(name = "Neurología"))
        val pdfId = dao.insertPdf(
            PdfDocumentEntity(
                title = "Neuro",
                originalFileName = "neuro.pdf",
                localFilePath = pdfFile.absolutePath,
                fileSizeBytes = pdfBytes.size.toLong(),
                pageCount = 5,
                status = "INDEXED"
            )
        )
        dao.insertConceptSection(
            PdfConceptSectionEntity(pdfId = pdfId, sectionIndex = 0, startPage = 1, endPage = 5, status = "INDEXED", updatedAt = 9000L)
        )
        dao.insertConceptsIgnore(
            listOf(
                ConceptEntity(
                    pdfId = pdfId,
                    conceptKey = "sinapsis",
                    pdfSha256 = sha,
                    conceptName = "Sinapsis",
                    startPage = 1,
                    endPage = 2,
                    pagesCsv = "1,2",
                    sourceExcerpt = "Comunicación neuronal.",
                    masteryState = "MASTERED",
                    reviewCount = 5,
                    lastReviewedAt = 20000L,
                    nextReviewAt = 80000L,
                    intervalDays = 10
                )
            )
        )
        dao.insertNotebookFlashcard(
            NotebookFlashcardEntity(
                topicId = topicId,
                pdfId = pdfId,
                frontQuestion = "¿Qué es una sinapsis?",
                backAnswer = "Unión funcional entre neuronas.",
                attemptCount = 4,
                errorCount = 1,
                intervalHours = 72,
                nextReviewAt = 90000L,
                lastResult = "CORRECT"
            )
        )

        val olderJson = JSONObject().apply {
            put("schemaVersion", 3)
            put("exportedAt", 1000L)
            put("includesPdfFiles", true)
            put("topics", JSONArray().apply {
                put(JSONObject().apply {
                    put("id", 1L)
                    put("name", "Neurología")
                })
            })
            put("pdfs", JSONArray().apply {
                put(JSONObject().apply {
                    put("id", 1L)
                    put("title", "Neuro")
                    put("originalFileName", "neuro.pdf")
                    put("archiveEntry", "pdfs/1_neuro.pdf")
                    put("fileSha256", sha)
                    put("fileSizeBytes", pdfBytes.size.toLong())
                    put("pageCount", 5)
                    put("status", "LOCAL_TEXT_ONLY")
                })
            })
            put("conceptSections", JSONArray().apply {
                put(JSONObject().apply {
                    put("pdfId", 1L)
                    put("sectionIndex", 0)
                    put("startPage", 1)
                    put("endPage", 5)
                    put("status", "PENDING")
                    put("updatedAt", 1000L)
                })
            })
            put("concepts", JSONArray().apply {
                put(JSONObject().apply {
                    put("pdfId", 1L)
                    put("conceptKey", "sinapsis")
                    put("pdfSha256", sha)
                    put("conceptName", "Sinapsis")
                    put("startPage", 1)
                    put("endPage", 2)
                    put("pagesCsv", "1,2")
                    put("sourceExcerpt", "Texto viejo.")
                    put("masteryState", "WEAK")
                    put("reviewCount", 1)
                    put("lastReviewedAt", 1000L)
                    put("nextReviewAt", 2000L)
                    put("intervalDays", 1)
                })
            })
            put("flashcards", JSONArray().apply {
                put(JSONObject().apply {
                    put("topicId", 1L)
                    put("pdfId", 1L)
                    put("frontQuestion", "  ¿Qué es una   sinapsis? ")
                    put("backAnswer", "Unión funcional entre neuronas.")
                    put("attemptCount", 1)
                    put("errorCount", 0)
                    put("intervalHours", 4)
                    put("nextReviewAt", 3000L)
                    put("lastResult", "WRONG")
                })
            })
        }
        val olderBackup = createBackupZip("older.zip", olderJson, mapOf("pdfs/1_neuro.pdf" to pdfBytes))
        val res = backupManager.restoreBackupFromUri(Uri.fromFile(olderBackup))
        assertTrue(res.isSuccess)

        val section = dao.getConceptSectionsForPdfOnce(pdfId).single()
        assertEquals("INDEXED", section.status)
        assertEquals(9000L, section.updatedAt)

        val concept = dao.getConceptsForPdfOnce(pdfId).single()
        assertEquals("MASTERED", concept.masteryState)
        assertEquals(5, concept.reviewCount)
        assertEquals(20000L, concept.lastReviewedAt)
        assertEquals(10, concept.intervalDays)

        val cards = dao.getAllNotebookFlashcardsOnce()
        assertEquals(1, cards.size)
        assertEquals("CORRECT", cards.single().lastResult)
        assertEquals(4, cards.single().attemptCount)
        assertEquals(72, cards.single().intervalHours)
    }

    @Test
    fun twoDifferentPdfsWithSameNameSizeAndPages_areKeptSeparateNotReused() = runTest {
        val dao = db.senseiDao()
        val bytesA = "PDF_CONTENT_AAAA_123456".toByteArray()
        val bytesB = "PDF_CONTENT_BBBB_123456".toByteArray()
        assertEquals(bytesA.size, bytesB.size)

        val localFileA = createTempFile("apuntes.pdf", bytesA)
        val shaA = PdfIndexHashCache.computeFileSha256(localFileA)
        val shaB = createTempFile("apuntes_b.pdf", bytesB).let { PdfIndexHashCache.computeFileSha256(it) }
        assertFalse(shaA == shaB)

        val topicId = dao.insertTopic(TopicEntity(name = "Historia"))
        val pdfAId = dao.insertPdf(
            PdfDocumentEntity(
                title = "Apuntes",
                originalFileName = "apuntes.pdf",
                localFilePath = localFileA.absolutePath,
                fileSizeBytes = bytesA.size.toLong(),
                pageCount = 10,
                status = "INDEXED"
            )
        )
        dao.insertConceptsIgnore(
            listOf(
                ConceptEntity(
                    pdfId = pdfAId,
                    conceptKey = "c1",
                    pdfSha256 = shaA,
                    conceptName = "Concepto A",
                    startPage = 1,
                    endPage = 1,
                    pagesCsv = "1",
                    sourceExcerpt = "Del PDF A"
                )
            )
        )

        val backupJson = JSONObject().apply {
            put("schemaVersion", 3)
            put("includesPdfFiles", true)
            put("topics", JSONArray().apply {
                put(JSONObject().apply {
                    put("id", 1L)
                    put("name", "Historia")
                })
            })
            put("pdfs", JSONArray().apply {
                put(JSONObject().apply {
                    put("id", 99L)
                    put("title", "Apuntes")
                    put("originalFileName", "apuntes.pdf")
                    put("archiveEntry", "pdfs/99_apuntes.pdf")
                    put("fileSha256", shaB)
                    put("fileSizeBytes", bytesB.size.toLong())
                    put("pageCount", 10)
                    put("status", "INDEXED")
                })
            })
            put("concepts", JSONArray().apply {
                put(JSONObject().apply {
                    put("pdfId", 99L)
                    put("conceptKey", "c1")
                    put("pdfSha256", shaB)
                    put("conceptName", "Concepto B")
                    put("startPage", 1)
                    put("endPage", 1)
                    put("pagesCsv", "1")
                    put("sourceExcerpt", "Del PDF B")
                })
            })
        }
        val backupB = createBackupZip("same_meta_diff_sha.zip", backupJson, mapOf("pdfs/99_apuntes.pdf" to bytesB))

        val res = backupManager.restoreBackupFromUri(Uri.fromFile(backupB))
        assertTrue(res.isSuccess)
        val summary = res.getOrThrow()
        assertEquals(1, summary.pdfRecordsRestored)
        assertEquals(0, summary.pdfRecordsReused)
        assertEquals(0, summary.pdfsCreatedUnverified)

        val allPdfs = dao.getPdfsWithTopicsOnce()
        assertEquals(2, allPdfs.size)
        assertEquals(2, dao.getAllConceptsOnce().size)
        assertEquals(topicId, dao.getTopicByName("Historia")?.id)
    }

    @Test
    fun corruptedZipAndInvalidJsonBackups_failWithoutModifyingExistingData() = runTest {
        val dao = db.senseiDao()
        val existingTopicId = dao.insertTopic(TopicEntity(name = "Dato Existente"))
        dao.insertNotebookFlashcard(
            NotebookFlashcardEntity(
                topicId = existingTopicId,
                frontQuestion = "Intacta",
                backAnswer = "Debe permanecer igual"
            )
        )

        // 1. Corrupt ZIP starting with PK magic bytes.
        val corruptZip = createTempFile("corrupt.zip", byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00, 0x7F, 0x11))
        val zipRes = backupManager.restoreBackupFromUri(Uri.fromFile(corruptZip))
        assertTrue("Corrupt ZIP must fail", zipRes.isFailure)

        // 2. ZIP with structurally invalid backup JSON (topic without name, flashcards wrong type).
        val invalidJson = JSONObject().apply {
            put("schemaVersion", 3)
            put("topics", JSONArray().apply {
                put(JSONObject().apply {
                    put("id", 1L)
                    put("name", "NuevoTemaQueNoDebeGuardarse")
                })
            })
            put("flashcards", "esto_deberia_ser_lista")
        }
        val invalidBackup = createBackupZip("invalid_schema.zip", invalidJson)
        val invalidRes = backupManager.restoreBackupFromUri(Uri.fromFile(invalidBackup))
        assertTrue("Invalid JSON structure must fail", invalidRes.isFailure)

        // Existing data must be completely untouched and nothing partial inserted.
        assertEquals(1, dao.getAllTopicsOnce().size)
        assertNotNull(dao.getTopicByName("Dato Existente"))
        assertNull(dao.getTopicByName("NuevoTemaQueNoDebeGuardarse"))
        assertEquals(1, dao.getAllNotebookFlashcardsOnce().size)
    }

    @Test
    fun lightBackupWithoutFilesOrSha256_createsSeparatePdfAndReportsUnverifiedCount() = runTest {
        val dao = db.senseiDao()
        dao.insertTopic(TopicEntity(name = "Química"))
        dao.insertPdf(
            PdfDocumentEntity(
                title = "Orgánica",
                originalFileName = "organica.pdf",
                localFilePath = "",
                fileSizeBytes = 2048L,
                pageCount = 20,
                status = "LOCAL_TEXT_ONLY"
            )
        )

        val lightJson = JSONObject().apply {
            put("schemaVersion", 3)
            put("includesPdfFiles", false)
            put("topics", JSONArray().apply {
                put(JSONObject().apply {
                    put("id", 1L)
                    put("name", "Química")
                })
            })
            put("pdfs", JSONArray().apply {
                put(JSONObject().apply {
                    put("id", 5L)
                    put("title", "Orgánica")
                    put("originalFileName", "organica.pdf")
                    put("archiveEntry", "pdfs/5_organica.pdf")
                    put("fileSha256", "")
                    put("fileSizeBytes", 2048L)
                    put("pageCount", 20)
                })
            })
            put("flashcards", JSONArray().apply {
                put(JSONObject().apply {
                    put("topicId", 1L)
                    put("pdfId", 5L)
                    put("frontQuestion", "¿Qué es un alcano?")
                    put("backAnswer", "Hidrocarburo saturado.")
                })
            })
        }
        val lightBackup = createBackupZip("light_no_sha.zip", lightJson)

        val res = backupManager.restoreBackupFromUri(Uri.fromFile(lightBackup))
        assertTrue("Light backup restore should succeed, got ${res.exceptionOrNull()}", res.isSuccess)
        val summary = res.getOrThrow()
        assertEquals(1, summary.pdfRecordsRestored)
        assertEquals(0, summary.pdfRecordsReused)
        assertEquals(1, summary.pdfsCreatedUnverified)
        assertEquals(0, summary.pdfFilesRestored)
        assertEquals(1, summary.flashcardsRestored)
        assertEquals(2, dao.getPdfCount())
    }
}
