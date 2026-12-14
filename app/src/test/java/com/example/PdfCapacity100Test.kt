package com.example

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.SenseiAiService
import com.example.data.backup.BackupManager
import com.example.data.local.PdfDocumentEntity
import com.example.data.local.PreferencesRepository
import com.example.data.local.SenseiDatabase
import com.example.data.local.TopicEntity
import com.example.data.pdf.PdfVaultManager
import com.example.model.StorageStats
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PdfCapacity100Test {

    private lateinit var context: Context
    private lateinit var db: SenseiDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SenseiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun storageStatsDefaultLimitIs100() {
        val stats = StorageStats(
            pdfCount = 35,
            totalBytesUsed = 1024L,
            availableDeviceBytes = 500_000_000L,
            isLowSpaceWarning = false
        )
        assertEquals(100, stats.maxPdfLimit)
    }

    @Test
    fun vaultAllows100PdfsAndRejects101st() = runTest {
        val dao = db.senseiDao()
        val topicId = dao.insertTopic(TopicEntity(name = "General", description = "Test"))

        val aiService = SenseiAiService(context)
        val vault = PdfVaultManager(context, dao, aiService)

        // Seed 99 existing PDFs in DB
        for (i in 1..99) {
            dao.insertPdf(
                PdfDocumentEntity(
                    title = "Doc $i",
                    originalFileName = "doc_$i.pdf",
                    localFilePath = "/tmp/doc_$i.pdf",
                    fileSizeBytes = 1024L,
                    pageCount = 1,
                    rangeStartPage = 1,
                    rangeEndPage = 1
                )
            )
        }

        val statsAt99 = vault.getStorageStats()
        assertEquals(99, statsAt99.pdfCount)
        assertEquals(100, statsAt99.maxPdfLimit)

        // Create a minimal valid-looking dummy file for import #100
        val tempPdf = File(context.cacheDir, "sample_100.pdf").apply {
            writeText("%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF\n")
        }

        val res100 = vault.importPdfFromUri(Uri.fromFile(tempPdf), listOf(topicId))
        assertTrue("100th PDF should succeed, got ${res100.exceptionOrNull()}", res100.isSuccess)

        val statsAt100 = vault.getStorageStats()
        assertEquals(100, statsAt100.pdfCount)
        assertEquals(100, statsAt100.maxPdfLimit)

        // Attempt 101st PDF -> should fail due to 100-PDF limit
        val res101 = vault.importPdfFromUri(Uri.fromFile(tempPdf), listOf(topicId))
        assertTrue("101st PDF must be rejected", res101.isFailure)
        val errorMsg = res101.exceptionOrNull()?.message.orEmpty()
        assertTrue("Error should mention 100 limit: $errorMsg", errorMsg.contains("100"))
    }

    @Test
    fun backupRestoreAllowsUpTo100PdfsAndSkips101st() = runTest {
        val dao = db.senseiDao()
        val prefs = PreferencesRepository(context)
        val backupManager = BackupManager(context, dao, prefs)

        val pdfsArray = JSONArray()
        for (i in 1..101) {
            pdfsArray.put(
                JSONObject().apply {
                    put("id", i.toLong())
                    put("title", "PDF $i")
                    put("originalFileName", "pdf_$i.pdf")
                    put("archiveEntry", "pdfs/${i}_pdf_$i.pdf")
                    put("fileSizeBytes", 512L)
                    put("pageCount", 1)
                }
            )
        }
        val backupJson = JSONObject().apply {
            put("schemaVersion", 1)
            put("includesPdfFiles", false)
            put("topics", JSONArray())
            put("pdfs", pdfsArray)
        }
        val backupFile = File(context.cacheDir, "backup_101.json").apply {
            writeText(backupJson.toString())
        }

        val restoreResult = backupManager.restoreBackupFromUri(Uri.fromFile(backupFile))
        assertTrue("Restore should succeed, got ${restoreResult.exceptionOrNull()}", restoreResult.isSuccess)
        val summary = restoreResult.getOrThrow()
        assertEquals(100, summary.pdfRecordsRestored)
        assertEquals(1, summary.skippedDueToLimit)
        assertEquals(100, dao.getPdfCount())
    }
}
