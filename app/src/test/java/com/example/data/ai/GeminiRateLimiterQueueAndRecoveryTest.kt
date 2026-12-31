package com.example.data.ai

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.PdfChunkEntity
import com.example.data.local.PdfDocumentEntity
import com.example.data.local.PreferencesRepository
import com.example.data.local.SenseiDatabase
import com.example.data.pdf.PdfVaultManager
import com.example.model.PdfStatus
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GeminiRateLimiterQueueAndRecoveryTest {

    @Test
    fun `rate limiter respects Retry-After, drops concurrency on repeated 429s, and recovers after 6 successes`() = runTest {
        var fakeClockMs = 1_000_000L
        val recordedDelays = mutableListOf<Long>()
        val queue = GeminiRateLimiterQueue(
            initialRpmLimit = 25,
            clockMs = { fakeClockMs },
            delayFn = { ms ->
                recordedDelays.add(ms)
                fakeClockMs += ms
            },
            jitterProviderMs = { 500L }
        )

        val attempts = AtomicInteger(0)
        val res = queue.execute(
            operationName = "test_retry_after",
            priority = GeminiRequestPriority.BACKGROUND,
            maxRateLimitRetries = 3
        ) {
            val n = attempts.incrementAndGet()
            if (n <= 2) {
                throw IllegalStateException("HTTP 429 Too Many Requests. Retry-After: 4s")
            }
            "ok"
        }

        assertEquals("ok", res)
        assertEquals(3, attempts.get())
        assertTrue(recordedDelays.any { it == 4_000L })
        assertEquals(1, queue.quotaSnapshot.value.effectiveConcurrency)

        repeat(6) { idx ->
            queue.execute("clean_$idx", GeminiRequestPriority.BACKGROUND) { "clean" }
            fakeClockMs += 65_000L
        }
        queue.refreshSnapshot()
        assertEquals(GeminiRateLimiterQueue.MAX_CONCURRENCY, queue.quotaSnapshot.value.effectiveConcurrency)
    }

    @Test
    fun `exponential backoff without Retry-After is capped at 60 seconds`() = runTest {
        var fakeClockMs = 2_000_000L
        val recordedDelays = mutableListOf<Long>()
        val queue = GeminiRateLimiterQueue(
            initialRpmLimit = 25,
            clockMs = { fakeClockMs },
            delayFn = { ms ->
                recordedDelays.add(ms)
                fakeClockMs += ms
            },
            jitterProviderMs = { 1_000L }
        )

        val attempts = AtomicInteger(0)
        try {
            queue.execute(
                operationName = "test_backoff_cap",
                priority = GeminiRequestPriority.BACKGROUND,
                maxRateLimitRetries = 5
            ) {
                attempts.incrementAndGet()
                throw IllegalStateException("429 RESOURCE_EXHAUSTED without explicit delay")
            }
            fail("Expected rate limit exception after retries exhausted")
        } catch (_: IllegalStateException) {
            // Expected
        }

        assertEquals(6, attempts.get())
        assertEquals(5, recordedDelays.size)
        assertTrue(recordedDelays.all { it <= GeminiRateLimiterQueue.MAX_BACKOFF_MS })
        assertEquals(GeminiRateLimiterQueue.MAX_BACKOFF_MS, recordedDelays.last())
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun `daily quota exhaustion blocks requests and auto-resumes when reset window expires`() = runTest {
        var fakeClockMs = 5_000_000L
        val queue = GeminiRateLimiterQueue(
            initialRpmLimit = 9,
            clockMs = { fakeClockMs },
            delayFn = { ms -> fakeClockMs += ms },
            jitterProviderMs = { 500L }
        )

        val autoResumes = mutableListOf<Long>()
        val collectJob = launch(kotlinx.coroutines.test.UnconfinedTestDispatcher(testScheduler)) {
            queue.autoResumeEvents.collect { autoResumes.add(it) }
        }

        try {
            queue.execute("daily_exhaust_test", GeminiRequestPriority.BACKGROUND) {
                throw IllegalStateException("429 Quota exceeded for quota metric generate_requests_per_model_per_day")
            }
            fail("Expected DailyQuotaExhaustedException")
        } catch (ex: DailyQuotaExhaustedException) {
            assertTrue(ex.resetAtMs > fakeClockMs)
            assertTrue(queue.quotaSnapshot.value.isDailyQuotaExhausted)

            try {
                queue.execute("blocked_call", GeminiRequestPriority.BACKGROUND) { "never" }
                fail("Expected fail-fast DailyQuotaExhaustedException while daily quota exhausted")
            } catch (_: DailyQuotaExhaustedException) {
                // Expected fail-fast without hitting API
            }

            // Advance clock past daily reset and verify auto-resume clears block and emits event
            fakeClockMs = ex.resetAtMs + 1_000L
            val cleared = queue.checkAndClearExpiredCooldowns()
            assertTrue(cleared)
            assertFalse(queue.quotaSnapshot.value.isDailyQuotaExhausted)
        } finally {
            collectJob.cancel()
        }
        assertTrue(autoResumes.isNotEmpty())
    }

    @Test
    fun `interactive request preempts queued background request`() = runTest {
        var fakeClockMs = 10_000_000L
        val queue = GeminiRateLimiterQueue(
            initialRpmLimit = 25,
            clockMs = { fakeClockMs },
            delayFn = { ms -> fakeClockMs += ms },
            jitterProviderMs = { 500L }
        )

        val order = mutableListOf<String>()
        val holdGate1 = kotlinx.coroutines.CompletableDeferred<Unit>()
        val holdGate2 = kotlinx.coroutines.CompletableDeferred<Unit>()

        // Occupy both concurrency slots
        val slot1 = async {
            queue.execute("slot1", GeminiRequestPriority.BACKGROUND) {
                holdGate1.await()
                order.add("slot1")
            }
        }
        val slot2 = async {
            queue.execute("slot2", GeminiRequestPriority.BACKGROUND) {
                holdGate2.await()
                order.add("slot2")
            }
        }
        kotlinx.coroutines.yield()

        // Queue background first, then interactive
        val bgQueued = async {
            queue.execute("bg", GeminiRequestPriority.BACKGROUND) {
                order.add("bg")
            }
        }
        kotlinx.coroutines.yield()
        val interactiveQueued = async {
            queue.execute("interactive", GeminiRequestPriority.INTERACTIVE) {
                order.add("interactive")
            }
        }
        kotlinx.coroutines.yield()

        holdGate1.complete(Unit)
        slot1.await()
        kotlinx.coroutines.yield()
        holdGate2.complete(Unit)

        slot2.await()
        interactiveQueued.await()
        bgQueued.await()

        val idxInteractive = order.indexOf("interactive")
        val idxBg = order.indexOf("bg")
        assertTrue("Expected interactive ($idxInteractive) before bg ($idxBg) in $order", idxInteractive < idxBg)
    }

    @Test
    fun `explicit Room Migration 1 to 2 preserves all PDFs, chunks, questions, errors, sessions, and preferences`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_v1_v2_test_${System.nanoTime()}.db"
        val dbFile: File = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        // Create authentic v1 SQLite schema + populate data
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
            "INSERT INTO topics (id, name, description, colorHex, createdAt, totalAttempts, errorCount) VALUES (1, 'Ligamento Periodontal', 'Fibras y vasos', 4281908984, 1700000000000, 12, 3)"
        )
        sqlite.execSQL(
            "INSERT INTO pdf_documents (id, title, originalFileName, localFilePath, fileSizeBytes, pageCount, rangeStartPage, rangeEndPage, processedPages, totalBatches, completedBatches, failedBatchIndex, status, statusMessage, isSparseOrScanned, lastUpdatedAt) " +
                "VALUES (10, 'Periodoncia Cap 3', 'perio.pdf', '/tmp/perio.pdf', 204800, 10, 1, 10, 10, 2, 1, NULL, 'PAUSED_RETRY', 'Lote pausado', 0, 1700000000000)"
        )
        sqlite.execSQL("INSERT INTO pdf_topic_cross_ref (pdfId, topicId) VALUES (10, 1)")
        sqlite.execSQL(
            "INSERT INTO pdf_chunks (id, pdfId, batchIndex, startPage, endPage, chapterTitle, contentText, aiSummary, isAiIndexed) " +
                "VALUES (100, 10, 0, 1, 5, 'Fibras principales', 'Fibras oblicuas y transeptales', 'Resumen fibras', 1)"
        )
        sqlite.execSQL(
            "INSERT INTO pdf_chunks (id, pdfId, batchIndex, startPage, endPage, chapterTitle, contentText, aiSummary, isAiIndexed) " +
                "VALUES (101, 10, 1, 6, 10, 'Irrigación e inervación', 'Arterias alveolares', '', 0)"
        )
        sqlite.execSQL(
            "INSERT INTO study_questions (id, topicId, pdfId, chunkId, questionText, questionType, optionsJson, correctAnswer, keyConcept, sourceHint, attemptCount, errorCount, easeFactor, intervalHours, nextReviewAt, lastResult) " +
                "VALUES (200, 1, 10, 100, '¿Qué fibras soportan fuerzas axiales?', 'OPEN', '[]', 'Fibras oblicuas', 'Fibras oblicuas', 'p. 3', 2, 1, 2.3, 24, 1700086400000, 'PARTIAL')"
        )
        sqlite.execSQL(
            "INSERT INTO error_history (id, topicId, topicName, pdfId, questionId, questionText, userAnswer, whatIsWrong, whyIsWrong, howToFix, followUpQuestion, personalityUsed, resolved, timestamp) " +
                "VALUES (300, 1, 'Ligamento Periodontal', 10, 200, '¿Qué fibras soportan fuerzas axiales?', 'Horizontales', 'Confundió horizontales', 'Las horizontales resisten fuerzas laterales', 'Recuerda la dirección oblicua', '¿Cuál resiste intrusión?', 'STRICT_DRILL', 0, 1700000050000)"
        )
        sqlite.execSQL(
            "INSERT INTO study_sessions (id, mode, topicNamesSummary, totalQuestions, correctCount, scorePercent, failedTopicsSummary, completedAt) " +
                "VALUES (400, 'ACTIVE_STUDY', 'Ligamento Periodontal', 10, 8, 80, '', 1700000100000)"
        )
        sqlite.execSQL("PRAGMA user_version = 1")
        sqlite.close()

        // Open Room v4 using explicit MIGRATION_1_2 + MIGRATION_2_3 + MIGRATION_3_4 (no destructive fallback)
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
            val topics = dao.getAllTopicsOnce()
            val pdfs = dao.getPdfsWithTopicsOnce()
            val chunks = dao.getChunksForPdfOnce(10L)
            val questions = dao.getAllQuestionsOnce()
            val errors = dao.getAllErrorHistoryOnce()
            val sessions = dao.getAllSessionsOnce()

            assertEquals(1, topics.size)
            assertEquals("Ligamento Periodontal", topics.first().name)
            assertEquals(12, topics.first().totalAttempts)

            assertEquals(1, pdfs.size)
            assertEquals("Periodoncia Cap 3", pdfs.first().pdf.title)
            assertEquals(1, pdfs.first().topics.size)

            assertEquals(2, chunks.size)
            assertEquals("INDEXED", chunks[0].batchStatus)
            assertEquals(0, chunks[0].failedAttempts)
            assertEquals("", chunks[0].lastErrorMessage)
            assertEquals("PENDING", chunks[1].batchStatus)
            assertEquals(0, chunks[1].failedAttempts)

            assertEquals(1, questions.size)
            assertEquals("Fibras oblicuas", questions.first().correctAnswer)

            assertEquals(1, errors.size)
            assertEquals("Confundió horizontales", errors.first().whatIsWrong)

            assertEquals(1, sessions.size)
            assertEquals(80, sessions.first().scorePercent)

            // Verify PreferencesRepository default RPM = 9 and persistence
            val prefs = PreferencesRepository(context)
            assertEquals(9, prefs.preferencesFlow.first().geminiRpmLimit)
            prefs.setGeminiRpmLimit(14)
            assertEquals(14, prefs.preferencesFlow.first().geminiRpmLimit)
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }

    @Test
    fun `failed batch tracking skips FAILED batches without blocking and resets cleanly for targeted retry`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, SenseiDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        try {
            val dao = db.senseiDao()
            val pdfId = dao.insertPdf(
                PdfDocumentEntity(
                    title = "Anatomía Dental",
                    originalFileName = "anat.pdf",
                    localFilePath = "/tmp/anat.pdf",
                    fileSizeBytes = 1024L,
                    pageCount = 15,
                    rangeStartPage = 1,
                    rangeEndPage = 15,
                    totalBatches = 3,
                    status = PdfStatus.PARTIAL.id
                )
            )
            dao.insertChunk(
                PdfChunkEntity(
                    pdfId = pdfId,
                    batchIndex = 0,
                    startPage = 1,
                    endPage = 5,
                    chapterTitle = "Batch 0",
                    contentText = "Texto batch 0",
                    isAiIndexed = false,
                    batchStatus = "FAILED",
                    failedAttempts = 3,
                    lastErrorMessage = "Error de red en lote 1"
                )
            )
            dao.insertChunk(
                PdfChunkEntity(
                    pdfId = pdfId,
                    batchIndex = 1,
                    startPage = 6,
                    endPage = 10,
                    chapterTitle = "Batch 1",
                    contentText = "Texto batch 1",
                    isAiIndexed = true,
                    batchStatus = "INDEXED"
                )
            )

            val aiService = SenseiAiService(context)
            val vault = PdfVaultManager(context, dao, aiService)
            val pdf = dao.getPdfById(pdfId)!!

            // firstPendingAiBatchIndex skips FAILED batch 0 and INDEXED batch 1 -> batch 2
            assertEquals(2, vault.firstPendingAiBatchIndex(pdf))

            val failedCounts = dao.observeFailedChunkCountsByPdf().first()
            assertEquals(1, failedCounts.firstOrNull { it.pdfId == pdfId }?.failedCount)

            // Reset failed batches for targeted retry
            dao.resetFailedChunksForPdf(pdfId)
            val failedAfterReset = dao.getFailedChunksForPdf(pdfId)
            assertTrue(failedAfterReset.isEmpty())
            assertEquals(0, vault.firstPendingAiBatchIndex(pdf))
        } finally {
            db.close()
        }
    }
}
