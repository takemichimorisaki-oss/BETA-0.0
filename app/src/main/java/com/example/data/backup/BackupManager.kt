package com.example.data.backup

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.room.withTransaction
import com.example.data.local.ConceptEntity
import com.example.data.local.ErrorHistoryEntity
import com.example.data.local.NotebookFlashcardEntity
import com.example.data.local.PdfChunkEntity
import com.example.data.local.PdfConceptSectionEntity
import com.example.data.local.PdfDocumentEntity
import com.example.data.local.PdfTopicCrossRef
import com.example.data.local.PreferencesRepository
import com.example.data.local.SenseiDao
import com.example.data.local.SenseiDatabase
import com.example.data.local.StudyQuestionEntity
import com.example.data.local.StudySessionEntity
import com.example.data.local.TopicEntity
import com.example.data.notifications.ExamReminderScheduler
import com.example.data.pdf.PdfIndexHashCache
import com.example.model.AppColorPalette
import com.example.model.PenguinAccessory
import com.example.model.PenguinHat
import com.example.model.PenguinMascotState
import com.example.model.PenguinNotificationSettings
import com.example.model.PenguinOutfit
import com.example.model.PenguinScarf
import com.example.model.PenguinSoundSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

private const val TAG = "BackupManager"
private const val BACKUP_JSON_NAME = "sensei_backup.json"
private const val BACKUP_SCHEMA_VERSION = 3
private const val MAX_PDF_LIMIT = 100

data class BackupExportSummary(
    val includedPdfBinaries: Boolean,
    val topicCount: Int,
    val pdfCount: Int,
    val chunkCount: Int,
    val questionCount: Int,
    val errorCount: Int,
    val flashcardCount: Int = 0,
    val conceptCount: Int = 0,
    val conceptSectionCount: Int = 0,
    val estimatedBytes: Long
)

data class BackupRestoreSummary(
    val topicsRestored: Int,
    val pdfRecordsRestored: Int,
    val pdfRecordsReused: Int = 0,
    val pdfsCreatedUnverified: Int = 0,
    val pdfFilesRestored: Int,
    val questionsRestored: Int,
    val errorsRestored: Int,
    val flashcardsRestored: Int = 0,
    val flashcardsMerged: Int = 0,
    val conceptsRestored: Int = 0,
    val conceptsMerged: Int = 0,
    val conceptSectionsRestored: Int = 0,
    val conceptSectionsMerged: Int = 0,
    val skippedDueToLimit: Int,
    val hadEmbeddedPdfFiles: Boolean
)

private data class PrefsRestorePayload(
    val exportedAt: Long,
    val examDateMillis: Long?,
    val examTitle: String?,
    val dailyStudyMinutes: Int?,
    val completedPlanDays: List<String>,
    val colorPalette: AppColorPalette?,
    val examRemindersJson: String?,
    val notificationSettings: PenguinNotificationSettings?,
    val soundSettings: PenguinSoundSettings?,
    val mascotState: PenguinMascotState?
)

class BackupManager(
    private val context: Context,
    private val dao: SenseiDao,
    private val prefs: PreferencesRepository,
    private val database: SenseiDatabase? = null
) {
    private val vaultDir: File by lazy {
        File(context.filesDir, "sensei_pdfs").apply { if (!exists()) mkdirs() }
    }

    suspend fun getExportPreview(includePdfFiles: Boolean): BackupExportSummary = withContext(Dispatchers.IO) {
        val topics = dao.getAllTopicsOnce()
        val pdfs = dao.getPdfsWithTopicsOnce()
        val chunks = dao.getAllChunksOnce()
        val questions = dao.getAllQuestionsOnce()
        val errors = dao.getAllErrorHistoryOnce()
        val flashcards = dao.getAllNotebookFlashcardsOnce()
        val concepts = dao.getAllConceptsOnce()
        val conceptSections = dao.getAllConceptSectionsOnce()
        val pdfBytes = if (includePdfFiles) pdfs.sumOf { it.pdf.fileSizeBytes } else 0L
        val metadataEstimate = (
            chunks.sumOf { it.contentText.length } +
                questions.size * 300L +
                errors.size * 350L +
                flashcards.size * 260L +
                concepts.sumOf { it.sourceExcerpt.length + 180L } +
                conceptSections.size * 90L +
                4096L
            )
        BackupExportSummary(
            includedPdfBinaries = includePdfFiles,
            topicCount = topics.size,
            pdfCount = pdfs.size,
            chunkCount = chunks.size,
            questionCount = questions.size,
            errorCount = errors.size,
            flashcardCount = flashcards.size,
            conceptCount = concepts.size,
            conceptSectionCount = conceptSections.size,
            estimatedBytes = metadataEstimate + pdfBytes
        )
    }

    suspend fun exportBackupToUri(uri: Uri, includePdfFiles: Boolean): Result<BackupExportSummary> =
        withContext(Dispatchers.IO) {
            try {
                val topics = dao.getAllTopicsOnce()
                val pdfs = dao.getPdfsWithTopicsOnce()
                val crossRefs = dao.getAllCrossRefsOnce()
                val chunks = dao.getAllChunksOnce()
                val questions = dao.getAllQuestionsOnce()
                val errors = dao.getAllErrorHistoryOnce()
                val sessions = dao.getAllSessionsOnce()
                val flashcards = dao.getAllNotebookFlashcardsOnce()
                val concepts = dao.getAllConceptsOnce()
                val conceptSections = dao.getAllConceptSectionsOnce()
                val conceptsByPdf = concepts.groupBy { it.pdfId }
                val studyPrefs = prefs.preferencesFlow.first()
                val mascotState = prefs.penguinMascotFlow.first()
                val examReminders = prefs.penguinExamsFlow.first()
                val notifSettings = prefs.notificationSettingsFlow.first()
                val soundSettings = prefs.soundSettingsFlow.first()

                val root = JSONObject().apply {
                    put("schemaVersion", BACKUP_SCHEMA_VERSION)
                    put("appName", "Sensei Pingüi")
                    put("exportedAt", System.currentTimeMillis())
                    put("includesPdfFiles", includePdfFiles)
                    put("appearance", JSONObject().apply {
                        put("colorPalette", studyPrefs.colorPalette.id)
                    })
                    put("studyPlan", JSONObject().apply {
                        put("examTitle", studyPrefs.examTitle)
                        put("examDateMillis", studyPrefs.examDateMillis ?: 0L)
                        put("dailyStudyMinutes", studyPrefs.dailyStudyMinutes)
                        put("completedPlanDays", JSONArray().apply {
                            studyPrefs.completedPlanDays.forEach { put(it) }
                        })
                    })
                    put("examRemindersJson", ExamReminderScheduler.encodeExamsToJson(examReminders))
                    put("notificationSettings", JSONObject().apply {
                        put("enabled", notifSettings.enabled)
                        put("remind7Days", notifSettings.remind7Days)
                        put("remind3Days", notifSettings.remind3Days)
                        put("remind1Day", notifSettings.remind1Day)
                        put("remindSameDay", notifSettings.remindSameDay)
                        put("reminderHour", notifSettings.reminderHour)
                        put("reminderMinute", notifSettings.reminderMinute)
                    })
                    put("soundSettings", JSONObject().apply {
                        put("enabled", soundSettings.enabled)
                        put("volume", soundSettings.volume.toDouble())
                        put("greetingSoundOnLaunch", soundSettings.greetingSoundOnLaunch)
                    })
                    put("mascot", JSONObject().apply {
                        put("petName", mascotState.petName)
                        put("fishCount", mascotState.fishCount)
                        put("totalFishEarned", mascotState.totalFishEarned)
                        put("hungerLevel", mascotState.hungerLevel)
                        put("happinessLevel", mascotState.happinessLevel)
                        put("careInteractionsCount", mascotState.careInteractionsCount)
                        put("lastFedTimestamp", mascotState.lastFedTimestamp)
                        put("equippedOutfit", mascotState.equippedOutfit.id)
                        put("equippedAccessory", mascotState.equippedAccessory.id)
                        put("equippedHat", mascotState.equippedHat.id)
                        put("equippedScarf", mascotState.equippedScarf.id)
                        put("unlockedOutfits", JSONArray().apply { mascotState.unlockedOutfits.forEach { put(it) } })
                        put("unlockedAccessories", JSONArray().apply { mascotState.unlockedAccessories.forEach { put(it) } })
                        put("unlockedHats", JSONArray().apply { mascotState.unlockedHats.forEach { put(it) } })
                        put("unlockedScarves", JSONArray().apply { mascotState.unlockedScarves.forEach { put(it) } })
                        put("studyStreakDays", mascotState.studyStreakDays)
                        put("bestStreakDays", mascotState.bestStreakDays)
                        put("lastStudyDayKey", mascotState.lastStudyDayKey)
                        put("studyHistoryDays", JSONArray().apply { mascotState.studyHistoryDays.forEach { put(it) } })
                        put("celebratedMilestones", JSONArray().apply { mascotState.celebratedMilestones.forEach { put(it) } })
                        put("lastStudyTimestamp", mascotState.lastStudyTimestamp)
                        put("lostStreakDaysNotice", mascotState.lostStreakDaysNotice)
                        put("floatingMascotVisible", mascotState.floatingMascotVisible)
                        put("soundEnabled", mascotState.soundEnabled)
                    })

                    put("topics", JSONArray().apply {
                        topics.forEach { t ->
                            put(JSONObject().apply {
                                put("id", t.id)
                                put("name", t.name)
                                put("description", t.description)
                                put("colorHex", t.colorHex)
                                put("createdAt", t.createdAt)
                                put("totalAttempts", t.totalAttempts)
                                put("errorCount", t.errorCount)
                            })
                        }
                    })

                    put("pdfs", JSONArray().apply {
                        pdfs.forEach { pw ->
                            val p = pw.pdf
                            val fromFile = normalizeSha256(
                                if (p.localFilePath.isNotBlank()) PdfIndexHashCache.computeFileSha256(File(p.localFilePath)) else ""
                            )
                            val fromConcept = conceptsByPdf[p.id]
                                ?.firstOrNull { isValidSha256(normalizeSha256(it.pdfSha256)) }
                                ?.pdfSha256
                                ?.let(::normalizeSha256)
                                .orEmpty()
                            val effectiveSha = fromFile.ifBlank { fromConcept }
                            put(JSONObject().apply {
                                put("id", p.id)
                                put("title", p.title)
                                put("originalFileName", p.originalFileName)
                                put("archiveEntry", "pdfs/${p.id}_${p.originalFileName}")
                                put("fileSha256", effectiveSha)
                                put("fileSizeBytes", p.fileSizeBytes)
                                put("pageCount", p.pageCount)
                                put("rangeStartPage", p.rangeStartPage)
                                put("rangeEndPage", p.rangeEndPage)
                                put("processedPages", p.processedPages)
                                put("totalBatches", p.totalBatches)
                                put("completedBatches", p.completedBatches)
                                put("status", p.status)
                                put("statusMessage", p.statusMessage)
                                put("isSparseOrScanned", p.isSparseOrScanned)
                                put("lastUpdatedAt", p.lastUpdatedAt)
                            })
                        }
                    })

                    put("crossRefs", JSONArray().apply {
                        crossRefs.forEach { cr ->
                            put(JSONObject().apply {
                                put("pdfId", cr.pdfId)
                                put("topicId", cr.topicId)
                            })
                        }
                    })

                    put("chunks", JSONArray().apply {
                        chunks.forEach { c ->
                            put(JSONObject().apply {
                                put("id", c.id)
                                put("pdfId", c.pdfId)
                                put("batchIndex", c.batchIndex)
                                put("startPage", c.startPage)
                                put("endPage", c.endPage)
                                put("chapterTitle", c.chapterTitle)
                                put("contentText", c.contentText)
                                put("aiSummary", c.aiSummary)
                                put("isAiIndexed", c.isAiIndexed)
                            })
                        }
                    })

                    put("questions", JSONArray().apply {
                        questions.forEach { q ->
                            put(JSONObject().apply {
                                put("id", q.id)
                                put("topicId", q.topicId)
                                put("pdfId", q.pdfId ?: -1L)
                                put("chunkId", q.chunkId ?: -1L)
                                put("questionText", q.questionText)
                                put("questionType", q.questionType)
                                put("optionsJson", q.optionsJson)
                                put("correctAnswer", q.correctAnswer)
                                put("keyConcept", q.keyConcept)
                                put("sourceHint", q.sourceHint)
                                put("attemptCount", q.attemptCount)
                                put("errorCount", q.errorCount)
                                put("easeFactor", q.easeFactor.toDouble())
                                put("intervalHours", q.intervalHours)
                                put("nextReviewAt", q.nextReviewAt)
                                put("lastResult", q.lastResult)
                            })
                        }
                    })

                    put("errors", JSONArray().apply {
                        errors.forEach { e ->
                            put(JSONObject().apply {
                                put("topicId", e.topicId)
                                put("topicName", e.topicName)
                                put("pdfId", e.pdfId ?: -1L)
                                put("questionId", e.questionId ?: -1L)
                                put("questionText", e.questionText)
                                put("userAnswer", e.userAnswer)
                                put("whatIsWrong", e.whatIsWrong)
                                put("whyIsWrong", e.whyIsWrong)
                                put("howToFix", e.howToFix)
                                put("followUpQuestion", e.followUpQuestion)
                                put("personalityUsed", e.personalityUsed)
                                put("resolved", e.resolved)
                                put("timestamp", e.timestamp)
                            })
                        }
                    })

                    put("sessions", JSONArray().apply {
                        sessions.forEach { s ->
                            put(JSONObject().apply {
                                put("mode", s.mode)
                                put("topicNamesSummary", s.topicNamesSummary)
                                put("totalQuestions", s.totalQuestions)
                                put("correctCount", s.correctCount)
                                put("scorePercent", s.scorePercent)
                                put("failedTopicsSummary", s.failedTopicsSummary)
                                put("completedAt", s.completedAt)
                            })
                        }
                    })

                    put("flashcards", JSONArray().apply {
                        flashcards.forEach { f ->
                            put(JSONObject().apply {
                                put("topicId", f.topicId)
                                put("pdfId", f.pdfId ?: -1L)
                                put("chunkId", f.chunkId ?: -1L)
                                put("frontQuestion", f.frontQuestion)
                                put("backAnswer", f.backAnswer)
                                put("keyConcept", f.keyConcept)
                                put("sourcePage", f.sourcePage ?: -1)
                                put("sourceHint", f.sourceHint)
                                put("attemptCount", f.attemptCount)
                                put("errorCount", f.errorCount)
                                put("easeFactor", f.easeFactor.toDouble())
                                put("intervalHours", f.intervalHours)
                                put("nextReviewAt", f.nextReviewAt)
                                put("lastResult", f.lastResult)
                                put("createdAt", f.createdAt)
                            })
                        }
                    })

                    put("concepts", JSONArray().apply {
                        concepts.forEach { c ->
                            put(JSONObject().apply {
                                put("pdfId", c.pdfId)
                                put("conceptKey", c.conceptKey)
                                put("pdfSha256", normalizeSha256(c.pdfSha256))
                                put("conceptName", c.conceptName)
                                put("conceptType", c.conceptType)
                                put("startPage", c.startPage)
                                put("endPage", c.endPage)
                                put("pagesCsv", c.pagesCsv)
                                put("sourceExcerpt", c.sourceExcerpt)
                                put("importance", c.importance)
                                put("relatedConceptKeysJson", c.relatedConceptKeysJson)
                                put("masteryState", c.masteryState)
                                put("reviewCount", c.reviewCount)
                                put("lastReviewedAt", c.lastReviewedAt)
                                put("nextReviewAt", c.nextReviewAt)
                                put("intervalDays", c.intervalDays)
                                put("createdAt", c.createdAt)
                            })
                        }
                    })

                    put("conceptSections", JSONArray().apply {
                        conceptSections.forEach { s ->
                            put(JSONObject().apply {
                                put("pdfId", s.pdfId)
                                put("sectionIndex", s.sectionIndex)
                                put("startPage", s.startPage)
                                put("endPage", s.endPage)
                                put("status", s.status)
                                put("lastErrorMessage", s.lastErrorMessage)
                                put("updatedAt", s.updatedAt)
                            })
                        }
                    })
                }

                var totalWrittenBytes = 0L
                context.contentResolver.openOutputStream(uri)?.use { os ->
                    ZipOutputStream(BufferedOutputStream(os)).use { zip ->
                        val jsonBytes = root.toString(2).toByteArray(Charsets.UTF_8)
                        zip.putNextEntry(ZipEntry(BACKUP_JSON_NAME))
                        zip.write(jsonBytes)
                        zip.closeEntry()
                        totalWrittenBytes += jsonBytes.size

                        if (includePdfFiles) {
                            pdfs.forEach { pw ->
                                val pdfFile = File(pw.pdf.localFilePath)
                                if (pdfFile.exists()) {
                                    val entryName = "pdfs/${pw.pdf.id}_${pw.pdf.originalFileName}"
                                    zip.putNextEntry(ZipEntry(entryName))
                                    FileInputStream(pdfFile).use { fis ->
                                        val buf = ByteArray(8192)
                                        var len: Int
                                        while (fis.read(buf).also { len = it } != -1) {
                                            zip.write(buf, 0, len)
                                            totalWrittenBytes += len
                                        }
                                    }
                                    zip.closeEntry()
                                }
                            }
                        }
                    }
                } ?: return@withContext Result.failure(IllegalStateException("No se pudo abrir el destino para guardar el respaldo."))

                prefs.recordBackupTimestamp()
                Result.success(
                    BackupExportSummary(
                        includedPdfBinaries = includePdfFiles,
                        topicCount = topics.size,
                        pdfCount = pdfs.size,
                        chunkCount = chunks.size,
                        questionCount = questions.size,
                        errorCount = errors.size,
                        flashcardCount = flashcards.size,
                        conceptCount = concepts.size,
                        conceptSectionCount = conceptSections.size,
                        estimatedBytes = totalWrittenBytes
                    )
                )
            } catch (e: Exception) {
                Log.e(TAG, "Backup export failed", e)
                Result.failure(IllegalStateException("Error al exportar respaldo: ${e.localizedMessage ?: "error de escritura"}"))
            }
        }

    suspend fun restoreBackupFromUri(uri: Uri): Result<BackupRestoreSummary> =
        withContext(Dispatchers.IO) {
            val tempRestoreDir = File(context.cacheDir, "restore_${UUID.randomUUID()}").apply { mkdirs() }
            val copiedVaultFiles = mutableListOf<File>()
            try {
                var backupJsonStr: String? = null
                val extractedEntryFiles = mutableMapOf<String, File>()

                // Detect if stream begins with ZIP magic bytes so corrupt ZIPs fail cleanly instead of being misinterpreted.
                val looksLikeZip = runCatching {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        val header = ByteArray(2)
                        val count = stream.read(header)
                        count == 2 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
                    } ?: false
                }.getOrDefault(false)

                val zipReadResult = runCatching {
                    context.contentResolver.openInputStream(uri)?.use { rawIn ->
                        ZipInputStream(BufferedInputStream(rawIn)).use { zis ->
                            var entry: ZipEntry? = zis.nextEntry
                            while (entry != null) {
                                if (!entry.isDirectory) {
                                    if (entry.name == BACKUP_JSON_NAME) {
                                        backupJsonStr = zis.readBytes().toString(Charsets.UTF_8)
                                    } else if (entry.name.startsWith("pdfs/")) {
                                        val safeName = entry.name.substringAfterLast('/')
                                            .replace(Regex("[^A-Za-z0-9._-]"), "_")
                                        val outFile = File(tempRestoreDir, "${UUID.randomUUID()}_$safeName")
                                        FileOutputStream(outFile).use { fos ->
                                            val buf = ByteArray(8192)
                                            var len: Int
                                            while (zis.read(buf).also { len = it } != -1) {
                                                fos.write(buf, 0, len)
                                            }
                                        }
                                        extractedEntryFiles[entry.name] = outFile
                                    }
                                }
                                zis.closeEntry()
                                entry = zis.nextEntry
                            }
                        }
                    } ?: throw IllegalStateException("No se pudo abrir el archivo de respaldo.")
                }

                if (looksLikeZip && (zipReadResult.isFailure || backupJsonStr == null)) {
                    val cause = zipReadResult.exceptionOrNull()?.localizedMessage ?: "archivo ZIP dañado o incompleto"
                    return@withContext Result.failure(
                        IllegalStateException("El respaldo está dañado y no se realizaron cambios: $cause")
                    )
                }

                // Fallback for legacy raw JSON backup files.
                if (!looksLikeZip && (zipReadResult.isFailure || backupJsonStr == null)) {
                    context.contentResolver.openInputStream(uri)?.use { rawIn ->
                        val text = rawIn.readBytes().toString(Charsets.UTF_8)
                        if (text.trimStart().startsWith("{")) {
                            backupJsonStr = text
                        }
                    }
                }

                val jsonStr = backupJsonStr
                    ?: return@withContext Result.failure(
                        IllegalStateException("El archivo seleccionado no es un respaldo válido de Sensei Pingüi.")
                    )

                val root = runCatching { JSONObject(jsonStr) }.getOrElse {
                    return@withContext Result.failure(
                        IllegalStateException("El contenido JSON del respaldo está dañado. Tus datos no fueron modificados.")
                    )
                }

                // Validate entire structure before touching DB, vault files, or DataStore.
                val validationError = validateBackupRoot(root)
                if (validationError != null) {
                    return@withContext Result.failure(
                        IllegalStateException("Respaldo inválido ($validationError). Tus datos no fueron modificados.")
                    )
                }

                val prefsPayload = parsePrefsPayload(root)
                val hadEmbeddedPdfs = root.optBoolean("includesPdfFiles", false) || extractedEntryFiles.isNotEmpty()

                val topicsArr = root.optJSONArray("topics") ?: JSONArray()
                val pdfsArr = root.optJSONArray("pdfs") ?: JSONArray()
                val crossArr = root.optJSONArray("crossRefs") ?: JSONArray()
                val chunksArr = root.optJSONArray("chunks") ?: JSONArray()
                val qArr = root.optJSONArray("questions") ?: JSONArray()
                val errArr = root.optJSONArray("errors") ?: JSONArray()
                val sessArr = root.optJSONArray("sessions") ?: JSONArray()
                val flashcardsArr = root.optJSONArray("flashcards") ?: JSONArray()
                val conceptsArr = root.optJSONArray("concepts") ?: JSONArray()
                val sectionsArr = root.optJSONArray("conceptSections") ?: JSONArray()

                // Precompute backup concept SHA-256 per oldPdfId (used only if PDF binary/field lacks hash).
                val backupConceptShaByOldPdf = mutableMapOf<Long, String>()
                for (i in 0 until conceptsArr.length()) {
                    val c = conceptsArr.getJSONObject(i)
                    val oldPdfId = c.optLong("pdfId", -1L)
                    val sha = normalizeSha256(c.optString("pdfSha256"))
                    if (oldPdfId > 0L && isValidSha256(sha) && oldPdfId !in backupConceptShaByOldPdf) {
                        backupConceptShaByOldPdf[oldPdfId] = sha
                    }
                }

                // Precompute embedded file SHA-256 before entering DB transaction (pure I/O on temp files).
                val embeddedShaByEntry = mutableMapOf<String, String>()
                extractedEntryFiles.forEach { (entryName, tempFile) ->
                    val sha = normalizeSha256(PdfIndexHashCache.computeFileSha256(tempFile))
                    if (isValidSha256(sha)) {
                        embeddedShaByEntry[entryName] = sha
                    }
                }

                val summary = runInTransaction {
                    // Build verified SHA-256 index of existing local PDFs ONLY from real file hashes or stored concept pdfSha256.
                    val existingPdfsById = dao.getPdfsWithTopicsOnce().associate { it.pdf.id to it.pdf }.toMutableMap()
                    val existingConceptsList = dao.getAllConceptsOnce()
                    val existingConceptsByKey = existingConceptsList.associateBy { Pair(it.pdfId, it.conceptKey) }.toMutableMap()
                    val existingSectionsByKey = dao.getAllConceptSectionsOnce()
                        .associateBy { Pair(it.pdfId, it.sectionIndex) }
                        .toMutableMap()
                    val existingPdfIdsBySha = mutableMapOf<String, Long>()

                    existingPdfsById.values.sortedBy { it.id }.forEach { pdf ->
                        if (pdf.localFilePath.isNotBlank()) {
                            val fileSha = normalizeSha256(PdfIndexHashCache.computeFileSha256(File(pdf.localFilePath)))
                            if (isValidSha256(fileSha)) {
                                existingPdfIdsBySha.putIfAbsent(fileSha, pdf.id)
                            }
                        }
                    }
                    existingConceptsList.sortedBy { it.pdfId }.forEach { concept ->
                        val conceptSha = normalizeSha256(concept.pdfSha256)
                        if (isValidSha256(conceptSha) && existingPdfsById.containsKey(concept.pdfId)) {
                            existingPdfIdsBySha.putIfAbsent(conceptSha, concept.pdfId)
                        }
                    }

                    val topicIdMap = mutableMapOf<Long, Long>()
                    val pdfIdMap = mutableMapOf<Long, Long>()
                    val reusedPdfIds = mutableSetOf<Long>()
                    val chunkIdMap = mutableMapOf<Long, Long>()

                    var topicsRestored = 0
                    for (i in 0 until topicsArr.length()) {
                        val t = topicsArr.getJSONObject(i)
                        val oldId = t.optLong("id")
                        val name = t.optString("name").trim()
                        if (name.isEmpty()) continue
                        val existing = dao.getTopicByName(name)
                        val newId = if (existing != null) {
                            val mergedAttempts = maxOf(existing.totalAttempts, t.optInt("totalAttempts"))
                            val mergedErrors = maxOf(existing.errorCount, t.optInt("errorCount"))
                            if (mergedAttempts != existing.totalAttempts || mergedErrors != existing.errorCount) {
                                dao.updateTopic(
                                    existing.copy(
                                        totalAttempts = mergedAttempts,
                                        errorCount = mergedErrors
                                    )
                                )
                            }
                            existing.id
                        } else {
                            topicsRestored++
                            dao.insertTopic(
                                TopicEntity(
                                    name = name,
                                    description = t.optString("description"),
                                    colorHex = t.optLong("colorHex", 0xFF38BDF8),
                                    createdAt = t.optLong("createdAt", System.currentTimeMillis()),
                                    totalAttempts = t.optInt("totalAttempts"),
                                    errorCount = t.optInt("errorCount")
                                )
                            )
                        }
                        topicIdMap[oldId] = newId
                    }

                    var pdfRecordsRestored = 0
                    var pdfRecordsReused = 0
                    var pdfsCreatedUnverified = 0
                    var pdfFilesRestored = 0
                    var skippedLimit = 0
                    var currentPdfCount = dao.getPdfCount()

                    for (i in 0 until pdfsArr.length()) {
                        val p = pdfsArr.getJSONObject(i)
                        val oldPdfId = p.optLong("id")
                        val entryName = p.optString("archiveEntry")
                        val restoredTemp = extractedEntryFiles[entryName]

                        val backupSha = embeddedShaByEntry[entryName]
                            ?.takeIf(::isValidSha256)
                            ?: normalizeSha256(p.optString("fileSha256")).takeIf(::isValidSha256)
                            ?: backupConceptShaByOldPdf[oldPdfId]?.takeIf(::isValidSha256)
                            ?: ""

                        val matchedExistingPdfId = if (isValidSha256(backupSha)) {
                            existingPdfIdsBySha[backupSha]
                        } else {
                            null
                        }

                        if (matchedExistingPdfId != null) {
                            val existingPdf = existingPdfsById[matchedExistingPdfId]
                            if (existingPdf != null) {
                                val existingHasLocalFile = existingPdf.localFilePath.isNotBlank() &&
                                    File(existingPdf.localFilePath).exists()
                                if (!existingHasLocalFile && restoredTemp != null && restoredTemp.exists()) {
                                    val dest = File(vaultDir, "${UUID.randomUUID()}.pdf")
                                    restoredTemp.copyTo(dest, overwrite = true)
                                    copiedVaultFiles.add(dest)
                                    pdfFilesRestored++
                                    val updatedStatus = if (existingPdf.status == "LOCAL_TEXT_ONLY" || existingPdf.status == "PENDING") {
                                        p.optString("status", existingPdf.status)
                                    } else {
                                        existingPdf.status
                                    }
                                    val updatedPdf = existingPdf.copy(
                                        localFilePath = dest.absolutePath,
                                        fileSizeBytes = maxOf(existingPdf.fileSizeBytes, p.optLong("fileSizeBytes", 0L)),
                                        status = updatedStatus,
                                        statusMessage = if (updatedStatus != existingPdf.status) {
                                            p.optString("statusMessage", existingPdf.statusMessage)
                                        } else {
                                            existingPdf.statusMessage
                                        },
                                        lastUpdatedAt = maxOf(existingPdf.lastUpdatedAt, p.optLong("lastUpdatedAt", 0L))
                                    )
                                    dao.updatePdf(updatedPdf)
                                    existingPdfsById[matchedExistingPdfId] = updatedPdf
                                }
                            }
                            pdfIdMap[oldPdfId] = matchedExistingPdfId
                            reusedPdfIds.add(matchedExistingPdfId)
                            pdfRecordsReused++
                            continue
                        }

                        if (currentPdfCount >= MAX_PDF_LIMIT) {
                            skippedLimit++
                            continue
                        }

                        val finalPath = if (restoredTemp != null && restoredTemp.exists()) {
                            val dest = File(vaultDir, "${UUID.randomUUID()}.pdf")
                            restoredTemp.copyTo(dest, overwrite = true)
                            copiedVaultFiles.add(dest)
                            pdfFilesRestored++
                            dest.absolutePath
                        } else {
                            ""
                        }

                        val status = if (finalPath.isNotEmpty()) {
                            p.optString("status", "LOCAL_TEXT_ONLY")
                        } else {
                            "LOCAL_TEXT_ONLY"
                        }
                        val msg = if (finalPath.isNotEmpty()) {
                            p.optString("statusMessage", "Archivo y estructura restaurados.")
                        } else {
                            "Estructura y preguntas restauradas (respaldo ligero sin binario PDF)."
                        }

                        val newEntity = PdfDocumentEntity(
                            title = p.optString("title", "Documento restaurado"),
                            originalFileName = p.optString("originalFileName", "documento.pdf"),
                            localFilePath = finalPath,
                            fileSizeBytes = p.optLong("fileSizeBytes", 0L),
                            pageCount = p.optInt("pageCount", 1),
                            rangeStartPage = p.optInt("rangeStartPage", 1),
                            rangeEndPage = p.optInt("rangeEndPage", 1),
                            processedPages = p.optInt("processedPages", 0),
                            totalBatches = p.optInt("totalBatches", 1),
                            completedBatches = p.optInt("completedBatches", 0),
                            status = status,
                            statusMessage = msg,
                            isSparseOrScanned = p.optBoolean("isSparseOrScanned", false),
                            lastUpdatedAt = p.optLong("lastUpdatedAt", System.currentTimeMillis())
                        )
                        val newPdfId = dao.insertPdf(newEntity)
                        existingPdfsById[newPdfId] = newEntity.copy(id = newPdfId)
                        if (isValidSha256(backupSha)) {
                            existingPdfIdsBySha.putIfAbsent(backupSha, newPdfId)
                        } else {
                            pdfsCreatedUnverified++
                        }
                        pdfIdMap[oldPdfId] = newPdfId
                        pdfRecordsRestored++
                        currentPdfCount++
                    }

                    for (i in 0 until crossArr.length()) {
                        val cr = crossArr.getJSONObject(i)
                        val mappedPdf = pdfIdMap[cr.optLong("pdfId")] ?: continue
                        val mappedTopic = topicIdMap[cr.optLong("topicId")] ?: continue
                        dao.insertPdfTopicCrossRef(PdfTopicCrossRef(mappedPdf, mappedTopic))
                    }

                    val existingChunksByPdf = mutableMapOf<Long, MutableMap<Int, PdfChunkEntity>>()
                    for (i in 0 until chunksArr.length()) {
                        val c = chunksArr.getJSONObject(i)
                        val mappedPdf = pdfIdMap[c.optLong("pdfId")] ?: continue
                        val oldChunkId = c.optLong("id")
                        val batchIndex = c.optInt("batchIndex")

                        if (mappedPdf in reusedPdfIds) {
                            val byBatch = existingChunksByPdf.getOrPut(mappedPdf) {
                                dao.getChunksForPdfOnce(mappedPdf).associateBy { it.batchIndex }.toMutableMap()
                            }
                            val existingChunk = byBatch[batchIndex]
                            if (existingChunk != null) {
                                chunkIdMap[oldChunkId] = existingChunk.id
                                continue
                            }
                        }

                        val chunkEntity = PdfChunkEntity(
                            pdfId = mappedPdf,
                            batchIndex = batchIndex,
                            startPage = c.optInt("startPage", 1),
                            endPage = c.optInt("endPage", 1),
                            chapterTitle = c.optString("chapterTitle", "Sección"),
                            contentText = c.optString("contentText"),
                            aiSummary = c.optString("aiSummary"),
                            isAiIndexed = c.optBoolean("isAiIndexed")
                        )
                        val newChunkId = dao.insertChunk(chunkEntity)
                        existingChunksByPdf[mappedPdf]?.put(batchIndex, chunkEntity.copy(id = newChunkId))
                        chunkIdMap[oldChunkId] = newChunkId
                    }

                    var questionsRestored = 0
                    for (i in 0 until qArr.length()) {
                        val q = qArr.getJSONObject(i)
                        val mappedTopic = topicIdMap[q.optLong("topicId")] ?: continue
                        val oldPdf = q.optLong("pdfId", -1L)
                        val oldChunk = q.optLong("chunkId", -1L)
                        dao.insertQuestion(
                            StudyQuestionEntity(
                                topicId = mappedTopic,
                                pdfId = if (oldPdf > 0) pdfIdMap[oldPdf] else null,
                                chunkId = if (oldChunk > 0) chunkIdMap[oldChunk] else null,
                                questionText = q.optString("questionText"),
                                questionType = q.optString("questionType", "OPEN"),
                                optionsJson = q.optString("optionsJson", "[]"),
                                correctAnswer = q.optString("correctAnswer"),
                                keyConcept = q.optString("keyConcept"),
                                sourceHint = q.optString("sourceHint"),
                                attemptCount = q.optInt("attemptCount"),
                                errorCount = q.optInt("errorCount"),
                                easeFactor = q.optDouble("easeFactor", 2.5).toFloat(),
                                intervalHours = q.optInt("intervalHours"),
                                nextReviewAt = q.optLong("nextReviewAt"),
                                lastResult = q.optString("lastResult", "UNSEEN")
                            )
                        )
                        questionsRestored++
                    }

                    var errorsRestored = 0
                    for (i in 0 until errArr.length()) {
                        val e = errArr.getJSONObject(i)
                        val mappedTopic = topicIdMap[e.optLong("topicId")] ?: continue
                        val oldPdf = e.optLong("pdfId", -1L)
                        dao.insertErrorHistory(
                            ErrorHistoryEntity(
                                topicId = mappedTopic,
                                topicName = e.optString("topicName"),
                                pdfId = if (oldPdf > 0) pdfIdMap[oldPdf] else null,
                                questionId = null,
                                questionText = e.optString("questionText"),
                                userAnswer = e.optString("userAnswer"),
                                whatIsWrong = e.optString("whatIsWrong"),
                                whyIsWrong = e.optString("whyIsWrong"),
                                howToFix = e.optString("howToFix"),
                                followUpQuestion = e.optString("followUpQuestion"),
                                personalityUsed = e.optString("personalityUsed", "STRICT_DRILL"),
                                resolved = e.optBoolean("resolved"),
                                timestamp = e.optLong("timestamp", System.currentTimeMillis())
                            )
                        )
                        errorsRestored++
                    }

                    for (i in 0 until sessArr.length()) {
                        val s = sessArr.getJSONObject(i)
                        dao.insertSession(
                            StudySessionEntity(
                                mode = s.optString("mode", "ACTIVE_STUDY"),
                                topicNamesSummary = s.optString("topicNamesSummary"),
                                totalQuestions = s.optInt("totalQuestions"),
                                correctCount = s.optInt("correctCount"),
                                scorePercent = s.optInt("scorePercent"),
                                failedTopicsSummary = s.optString("failedTopicsSummary"),
                                completedAt = s.optLong("completedAt", System.currentTimeMillis())
                            )
                        )
                    }

                    // Concept map sections (deduplicated by (mappedPdfId, sectionIndex), never downgrading INDEXED).
                    var conceptSectionsRestored = 0
                    var conceptSectionsMerged = 0
                    for (i in 0 until sectionsArr.length()) {
                        val s = sectionsArr.getJSONObject(i)
                        val mappedPdf = pdfIdMap[s.optLong("pdfId")] ?: continue
                        val sectionIndex = s.optInt("sectionIndex", -1)
                        if (sectionIndex < 0) continue
                        val incoming = PdfConceptSectionEntity(
                            pdfId = mappedPdf,
                            sectionIndex = sectionIndex,
                            startPage = s.optInt("startPage", 1).coerceAtLeast(1),
                            endPage = s.optInt("endPage", 1).coerceAtLeast(1),
                            status = s.optString("status", "PENDING").ifBlank { "PENDING" },
                            lastErrorMessage = s.optString("lastErrorMessage"),
                            updatedAt = s.optLong("updatedAt", 0L)
                        )
                        val key = Pair(mappedPdf, sectionIndex)
                        val existing = existingSectionsByKey[key]
                        if (existing == null) {
                            val newId = dao.insertConceptSection(incoming)
                            existingSectionsByKey[key] = incoming.copy(id = newId)
                            conceptSectionsRestored++
                        } else {
                            val existingIndexed = existing.status.equals("INDEXED", ignoreCase = true)
                            val incomingIndexed = incoming.status.equals("INDEXED", ignoreCase = true)
                            val shouldUpdate = when {
                                existingIndexed && !incomingIndexed -> false
                                !existingIndexed && incomingIndexed -> true
                                incoming.updatedAt > existing.updatedAt -> true
                                else -> false
                            }
                            if (shouldUpdate) {
                                val updated = existing.copy(
                                    startPage = incoming.startPage,
                                    endPage = maxOf(incoming.endPage, incoming.startPage),
                                    status = incoming.status,
                                    lastErrorMessage = incoming.lastErrorMessage,
                                    updatedAt = incoming.updatedAt
                                )
                                dao.insertConceptSection(updated)
                                existingSectionsByKey[key] = updated
                                conceptSectionsMerged++
                            }
                        }
                    }

                    // Concept map entries (deduplicated by (mappedPdfId, conceptKey), never regressing review progress).
                    var conceptsRestored = 0
                    var conceptsMerged = 0
                    for (i in 0 until conceptsArr.length()) {
                        val c = conceptsArr.getJSONObject(i)
                        val mappedPdf = pdfIdMap[c.optLong("pdfId")] ?: continue
                        val conceptKey = c.optString("conceptKey").trim()
                        val conceptName = c.optString("conceptName").trim()
                        if (conceptKey.isEmpty() || conceptName.isEmpty()) continue
                        val incomingSha = normalizeSha256(c.optString("pdfSha256"))
                        val incoming = ConceptEntity(
                            pdfId = mappedPdf,
                            conceptKey = conceptKey,
                            pdfSha256 = if (isValidSha256(incomingSha)) incomingSha else "",
                            conceptName = conceptName,
                            conceptType = c.optString("conceptType", "DEFINICION"),
                            startPage = c.optInt("startPage", 1).coerceAtLeast(1),
                            endPage = c.optInt("endPage", 1).coerceAtLeast(1),
                            pagesCsv = c.optString("pagesCsv"),
                            sourceExcerpt = c.optString("sourceExcerpt"),
                            importance = c.optString("importance", "MEDIA"),
                            relatedConceptKeysJson = c.optString("relatedConceptKeysJson", "[]"),
                            masteryState = c.optString("masteryState", "UNSEEN"),
                            reviewCount = c.optInt("reviewCount", 0).coerceAtLeast(0),
                            lastReviewedAt = c.optLong("lastReviewedAt", 0L).coerceAtLeast(0L),
                            nextReviewAt = c.optLong("nextReviewAt", 0L).coerceAtLeast(0L),
                            intervalDays = c.optInt("intervalDays", 0).coerceAtLeast(0),
                            createdAt = c.optLong("createdAt", System.currentTimeMillis())
                        )
                        val key = Pair(mappedPdf, conceptKey)
                        val existing = existingConceptsByKey[key]
                        if (existing == null) {
                            val insertedId = dao.insertConceptsIgnore(listOf(incoming)).firstOrNull() ?: -1L
                            if (insertedId > 0L) {
                                existingConceptsByKey[key] = incoming.copy(id = insertedId)
                                conceptsRestored++
                            }
                        } else {
                            val mergedReviewCount = maxOf(existing.reviewCount, incoming.reviewCount)
                            val mergedLastReviewedAt = maxOf(existing.lastReviewedAt, incoming.lastReviewedAt)
                            val incomingIsNewer = incoming.lastReviewedAt > existing.lastReviewedAt ||
                                (incoming.lastReviewedAt == existing.lastReviewedAt && incoming.reviewCount > existing.reviewCount)
                            val mergedSha = existing.pdfSha256.ifBlank { incoming.pdfSha256 }
                            val updated = existing.copy(
                                pdfSha256 = mergedSha,
                                masteryState = if (incomingIsNewer) incoming.masteryState else existing.masteryState,
                                reviewCount = mergedReviewCount,
                                lastReviewedAt = mergedLastReviewedAt,
                                nextReviewAt = if (incomingIsNewer) incoming.nextReviewAt else existing.nextReviewAt,
                                intervalDays = if (incomingIsNewer) incoming.intervalDays else existing.intervalDays
                            )
                            if (updated != existing) {
                                dao.updateConcept(updated)
                                existingConceptsByKey[key] = updated
                                conceptsMerged++
                            }
                        }
                    }

                    // Notebook flashcards (deduplicated by normalized content + topicId + pdfId, never regressing review progress).
                    val existingFlashcardsByKey = dao.getAllNotebookFlashcardsOnce()
                        .associateBy { flashcardDedupKey(it.topicId, it.pdfId, it.frontQuestion, it.backAnswer) }
                        .toMutableMap()
                    var flashcardsRestored = 0
                    var flashcardsMerged = 0
                    for (i in 0 until flashcardsArr.length()) {
                        val f = flashcardsArr.getJSONObject(i)
                        val mappedTopic = topicIdMap[f.optLong("topicId")] ?: continue
                        val oldPdf = f.optLong("pdfId", -1L)
                        val mappedPdf = if (oldPdf > 0L) {
                            pdfIdMap[oldPdf] ?: continue
                        } else {
                            null
                        }
                        val oldChunk = f.optLong("chunkId", -1L)
                        val mappedChunk = if (oldChunk > 0L) chunkIdMap[oldChunk] else null
                        val front = f.optString("frontQuestion").trim()
                        val back = f.optString("backAnswer").trim()
                        if (front.isEmpty() || back.isEmpty()) continue
                        val rawSourcePage = f.optInt("sourcePage", -1)
                        val incoming = NotebookFlashcardEntity(
                            topicId = mappedTopic,
                            pdfId = mappedPdf,
                            chunkId = mappedChunk,
                            frontQuestion = front,
                            backAnswer = back,
                            keyConcept = f.optString("keyConcept"),
                            sourcePage = rawSourcePage.takeIf { it > 0 },
                            sourceHint = f.optString("sourceHint"),
                            attemptCount = f.optInt("attemptCount", 0).coerceAtLeast(0),
                            errorCount = f.optInt("errorCount", 0).coerceAtLeast(0),
                            easeFactor = f.optDouble("easeFactor", 2.5).toFloat(),
                            intervalHours = f.optInt("intervalHours", 0).coerceAtLeast(0),
                            nextReviewAt = f.optLong("nextReviewAt", 0L).coerceAtLeast(0L),
                            lastResult = f.optString("lastResult", "UNSEEN").ifBlank { "UNSEEN" },
                            createdAt = f.optLong("createdAt", System.currentTimeMillis())
                        )
                        val dedupKey = flashcardDedupKey(mappedTopic, mappedPdf, front, back)
                        val existing = existingFlashcardsByKey[dedupKey]
                        if (existing == null) {
                            val newId = dao.insertNotebookFlashcard(incoming)
                            existingFlashcardsByKey[dedupKey] = incoming.copy(id = newId)
                            flashcardsRestored++
                        } else {
                            val mergedAttempts = maxOf(existing.attemptCount, incoming.attemptCount)
                            val mergedErrors = maxOf(existing.errorCount, incoming.errorCount)
                            val incomingIsMoreProgressed =
                                incoming.attemptCount > existing.attemptCount ||
                                    (incoming.attemptCount == existing.attemptCount && incoming.nextReviewAt > existing.nextReviewAt) ||
                                    (existing.lastResult.equals("UNSEEN", ignoreCase = true) &&
                                        !incoming.lastResult.equals("UNSEEN", ignoreCase = true))
                            val updated = existing.copy(
                                chunkId = existing.chunkId ?: incoming.chunkId,
                                sourcePage = existing.sourcePage ?: incoming.sourcePage,
                                sourceHint = existing.sourceHint.ifBlank { incoming.sourceHint },
                                attemptCount = mergedAttempts,
                                errorCount = mergedErrors,
                                easeFactor = if (incomingIsMoreProgressed) incoming.easeFactor else existing.easeFactor,
                                intervalHours = if (incomingIsMoreProgressed) incoming.intervalHours else existing.intervalHours,
                                nextReviewAt = if (incomingIsMoreProgressed) incoming.nextReviewAt else existing.nextReviewAt,
                                lastResult = if (incomingIsMoreProgressed) incoming.lastResult else existing.lastResult
                            )
                            if (updated != existing) {
                                dao.updateNotebookFlashcard(updated)
                                existingFlashcardsByKey[dedupKey] = updated
                                flashcardsMerged++
                            }
                        }
                    }

                    BackupRestoreSummary(
                        topicsRestored = topicsRestored,
                        pdfRecordsRestored = pdfRecordsRestored,
                        pdfRecordsReused = pdfRecordsReused,
                        pdfsCreatedUnverified = pdfsCreatedUnverified,
                        pdfFilesRestored = pdfFilesRestored,
                        questionsRestored = questionsRestored,
                        errorsRestored = errorsRestored,
                        flashcardsRestored = flashcardsRestored,
                        flashcardsMerged = flashcardsMerged,
                        conceptsRestored = conceptsRestored,
                        conceptsMerged = conceptsMerged,
                        conceptSectionsRestored = conceptSectionsRestored,
                        conceptSectionsMerged = conceptSectionsMerged,
                        skippedDueToLimit = skippedLimit,
                        hadEmbeddedPdfFiles = hadEmbeddedPdfs
                    )
                }

                // Apply preferences ONLY after the database transaction commits, and without overwriting newer local state.
                applyPrefsNonDestructively(prefsPayload)

                Result.success(summary)
            } catch (e: Exception) {
                copiedVaultFiles.forEach { file ->
                    runCatching { if (file.exists()) file.delete() }
                }
                Log.e(TAG, "Backup restore failed", e)
                Result.failure(
                    IllegalStateException(
                        "No se pudo restaurar el respaldo: ${e.localizedMessage ?: "archivo incompatible"}. Tus datos no fueron modificados."
                    )
                )
            } finally {
                runCatching { tempRestoreDir.deleteRecursively() }
            }
        }

    private suspend fun <T> runInTransaction(block: suspend () -> T): T {
        return if (database != null) {
            database.withTransaction { block() }
        } else {
            block()
        }
    }

    private fun validateBackupRoot(root: JSONObject): String? {
        if (root.has("schemaVersion")) {
            val ver = root.optInt("schemaVersion", -1)
            if (ver !in 1..BACKUP_SCHEMA_VERSION) {
                return "versión de respaldo no compatible ($ver)"
            }
        } else {
            val hasKnownTable = root.has("topics") || root.has("pdfs") || root.has("questions")
            if (!hasKnownTable) {
                return "faltan secciones de respaldo reconocibles"
            }
        }

        val arrayKeys = listOf(
            "topics", "pdfs", "crossRefs", "chunks", "questions",
            "errors", "sessions", "flashcards", "concepts", "conceptSections"
        )
        for (key in arrayKeys) {
            if (!root.has(key) || root.isNull(key)) continue
            val arr = root.optJSONArray(key) ?: return "la sección '$key' no es una lista válida"
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: return "elemento inválido en '$key' (índice $i)"
                when (key) {
                    "topics" -> if (obj.optString("name").isBlank()) return "tema sin nombre en índice $i"
                    "pdfs" -> if (!obj.has("id") || obj.optLong("id", -1L) <= 0L) return "PDF sin id válido en índice $i"
                    "concepts" -> {
                        if (obj.optLong("pdfId", -1L) <= 0L) return "concepto sin pdfId válido en índice $i"
                        if (obj.optString("conceptKey").isBlank() || obj.optString("conceptName").isBlank()) {
                            return "concepto incompleto en índice $i"
                        }
                    }
                    "conceptSections" -> {
                        if (obj.optLong("pdfId", -1L) <= 0L) return "sección de mapa sin pdfId válido en índice $i"
                        if (obj.optInt("sectionIndex", -1) < 0) return "sección de mapa sin índice válido en índice $i"
                    }
                    "flashcards" -> {
                        if (obj.optLong("topicId", -1L) <= 0L) return "tarjeta sin topicId válido en índice $i"
                        if (obj.optString("frontQuestion").isBlank() || obj.optString("backAnswer").isBlank()) {
                            return "tarjeta incompleta en índice $i"
                        }
                    }
                }
            }
        }

        val objectKeys = listOf("studyPlan", "appearance", "notificationSettings", "soundSettings", "mascot")
        for (key in objectKeys) {
            if (root.has(key) && !root.isNull(key) && root.optJSONObject(key) == null) {
                return "la sección '$key' no es un objeto válido"
            }
        }
        return null
    }

    private fun parsePrefsPayload(root: JSONObject): PrefsRestorePayload {
        val exportedAt = root.optLong("exportedAt", 0L).coerceAtLeast(0L)
        val planObj = root.optJSONObject("studyPlan")
        val examDate = planObj?.optLong("examDateMillis", 0L)?.takeIf { it > 0L }
        val examTitle = planObj?.optString("examTitle", "")?.takeIf { it.isNotBlank() }
        val dailyMinutes = planObj?.takeIf { it.has("dailyStudyMinutes") }?.optInt("dailyStudyMinutes", 45)
        val completedDays = buildList {
            val completedArr = planObj?.optJSONArray("completedPlanDays")
            if (completedArr != null) {
                for (i in 0 until completedArr.length()) {
                    val dayKey = completedArr.optString(i).trim()
                    if (dayKey.isNotEmpty()) add(dayKey)
                }
            }
        }
        val palette = root.optJSONObject("appearance")
            ?.optString("colorPalette", "")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { AppColorPalette.fromId(it) }
        val examRemindersJson = root.optString("examRemindersJson", "").takeIf { it.isNotBlank() }
        val notif = root.optJSONObject("notificationSettings")?.let { nObj ->
            PenguinNotificationSettings(
                enabled = nObj.optBoolean("enabled", true),
                remind7Days = nObj.optBoolean("remind7Days", true),
                remind3Days = nObj.optBoolean("remind3Days", true),
                remind1Day = nObj.optBoolean("remind1Day", true),
                remindSameDay = nObj.optBoolean("remindSameDay", true),
                reminderHour = nObj.optInt("reminderHour", 9).coerceIn(0, 23),
                reminderMinute = nObj.optInt("reminderMinute", 0).coerceIn(0, 59)
            )
        }
        val sound = root.optJSONObject("soundSettings")?.let { sObj ->
            PenguinSoundSettings(
                enabled = sObj.optBoolean("enabled", true),
                volume = sObj.optDouble("volume", 0.70).toFloat().coerceIn(0f, 1f),
                greetingSoundOnLaunch = sObj.optBoolean("greetingSoundOnLaunch", false)
            )
        }
        val mascot = root.optJSONObject("mascot")?.let { mObj ->
            val outfits = buildSet {
                add(PenguinOutfit.NATURAL.id)
                add(PenguinOutfit.CLASSIC_DOJO.id)
                mObj.optJSONArray("unlockedOutfits")?.let { arr ->
                    for (i in 0 until arr.length()) add(arr.optString(i))
                }
            }
            val accessories = buildSet {
                add(PenguinAccessory.NONE.id)
                mObj.optJSONArray("unlockedAccessories")?.let { arr ->
                    for (i in 0 until arr.length()) add(arr.optString(i))
                }
            }
            val hats = buildSet {
                add(PenguinHat.NONE.id)
                mObj.optJSONArray("unlockedHats")?.let { arr ->
                    for (i in 0 until arr.length()) add(arr.optString(i))
                }
            }
            val scarves = buildSet {
                add(PenguinScarf.NONE.id)
                mObj.optJSONArray("unlockedScarves")?.let { arr ->
                    for (i in 0 until arr.length()) add(arr.optString(i))
                }
            }
            val historyDays = buildSet {
                mObj.optJSONArray("studyHistoryDays")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val day = arr.optString(i).trim()
                        if (day.isNotEmpty()) add(day)
                    }
                }
            }
            val celebrated = buildSet {
                mObj.optJSONArray("celebratedMilestones")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val m = arr.optInt(i, -1)
                        if (m > 0) add(m)
                    }
                }
            }
            val streak = mObj.optInt("studyStreakDays", 0).coerceAtLeast(0)
            PenguinMascotState(
                petName = mObj.optString("petName", "Pingüinito").ifBlank { "Pingüinito" },
                fishCount = mObj.optInt("fishCount", 5),
                totalFishEarned = mObj.optInt("totalFishEarned", 5),
                hungerLevel = mObj.optInt("hungerLevel", 75),
                happinessLevel = mObj.optInt("happinessLevel", 80),
                careInteractionsCount = mObj.optInt("careInteractionsCount", 0),
                lastFedTimestamp = mObj.optLong("lastFedTimestamp", 0L),
                equippedOutfit = PenguinOutfit.fromId(mObj.optString("equippedOutfit", PenguinOutfit.NATURAL.id)),
                equippedAccessory = PenguinAccessory.fromId(mObj.optString("equippedAccessory", PenguinAccessory.NONE.id)),
                equippedHat = PenguinHat.fromId(mObj.optString("equippedHat", PenguinHat.NONE.id)),
                equippedScarf = PenguinScarf.fromId(mObj.optString("equippedScarf", PenguinScarf.NONE.id)),
                unlockedOutfits = outfits,
                unlockedAccessories = accessories,
                unlockedHats = hats,
                unlockedScarves = scarves,
                studyStreakDays = streak,
                bestStreakDays = maxOf(mObj.optInt("bestStreakDays", streak), streak),
                lastStudyDayKey = mObj.optString("lastStudyDayKey", ""),
                studyHistoryDays = historyDays,
                celebratedMilestones = celebrated,
                lastStudyTimestamp = mObj.optLong("lastStudyTimestamp", 0L),
                lostStreakDaysNotice = mObj.optInt("lostStreakDaysNotice", 0).coerceAtLeast(0),
                floatingMascotVisible = mObj.optBoolean("floatingMascotVisible", true),
                soundEnabled = mObj.optBoolean("soundEnabled", true)
            )
        }
        return PrefsRestorePayload(
            exportedAt = exportedAt,
            examDateMillis = examDate,
            examTitle = examTitle,
            dailyStudyMinutes = dailyMinutes,
            completedPlanDays = completedDays,
            colorPalette = palette,
            examRemindersJson = examRemindersJson,
            notificationSettings = notif,
            soundSettings = sound,
            mascotState = mascot
        )
    }

    private suspend fun applyPrefsNonDestructively(payload: PrefsRestorePayload) {
        val localPrefs = prefs.preferencesFlow.first()
        val localMascot = prefs.penguinMascotFlow.first()
        val localExams = prefs.penguinExamsFlow.first()
        val backupIsNotOlder = localPrefs.lastBackupTimestamp == 0L ||
            (payload.exportedAt > 0L && payload.exportedAt >= localPrefs.lastBackupTimestamp)

        // Study plan: additive completed days; keep existing local schedule unless empty or backup is newer.
        payload.completedPlanDays.forEach { dayKey ->
            prefs.markPlanDayCompleted(dayKey)
        }
        val localHasSchedule = localPrefs.examDateMillis != null || localPrefs.examTitle.isNotBlank()
        if ((payload.examDateMillis != null || payload.examTitle != null) && (!localHasSchedule || backupIsNotOlder)) {
            prefs.setExamSchedule(
                payload.examDateMillis ?: localPrefs.examDateMillis,
                payload.examTitle ?: localPrefs.examTitle.takeIf { it.isNotBlank() }
            )
        }
        if (payload.dailyStudyMinutes != null && backupIsNotOlder) {
            prefs.setDailyStudyMinutes(payload.dailyStudyMinutes)
        }

        // Exam reminders: merge by id, never delete local reminders.
        payload.examRemindersJson?.let { rawExams ->
            val decoded = ExamReminderScheduler.decodeExamsFromJson(rawExams)
            if (decoded.isNotEmpty()) {
                val mergedById = localExams.associateBy { it.id }.toMutableMap()
                decoded.forEach { incoming ->
                    val existing = mergedById[incoming.id]
                    if (existing == null || incoming.createdAt > existing.createdAt) {
                        mergedById[incoming.id] = incoming
                    }
                }
                prefs.replaceAllExamReminders(mergedById.values.toList())
            }
        }

        if (backupIsNotOlder) {
            payload.colorPalette?.let { prefs.setColorPalette(it) }
            payload.notificationSettings?.let { prefs.updateNotificationSettings(it) }
            payload.soundSettings?.let { prefs.updateSoundSettings(it) }
        }

        // Mascot: union unlocks/history/milestones, max numeric records, adopt snapshot only if incoming is newer or equal.
        payload.mascotState?.let { incoming ->
            val useIncomingSnapshot = incoming.lastStudyTimestamp >= localMascot.lastStudyTimestamp
            val merged = PenguinMascotState(
                petName = if (useIncomingSnapshot) incoming.petName else localMascot.petName,
                fishCount = if (useIncomingSnapshot) incoming.fishCount else localMascot.fishCount,
                totalFishEarned = maxOf(localMascot.totalFishEarned, incoming.totalFishEarned),
                hungerLevel = if (useIncomingSnapshot) incoming.hungerLevel else localMascot.hungerLevel,
                happinessLevel = if (useIncomingSnapshot) incoming.happinessLevel else localMascot.happinessLevel,
                careInteractionsCount = maxOf(localMascot.careInteractionsCount, incoming.careInteractionsCount),
                lastFedTimestamp = maxOf(localMascot.lastFedTimestamp, incoming.lastFedTimestamp),
                equippedOutfit = if (useIncomingSnapshot) incoming.equippedOutfit else localMascot.equippedOutfit,
                equippedAccessory = if (useIncomingSnapshot) incoming.equippedAccessory else localMascot.equippedAccessory,
                equippedHat = if (useIncomingSnapshot) incoming.equippedHat else localMascot.equippedHat,
                equippedScarf = if (useIncomingSnapshot) incoming.equippedScarf else localMascot.equippedScarf,
                unlockedOutfits = localMascot.unlockedOutfits + incoming.unlockedOutfits,
                unlockedAccessories = localMascot.unlockedAccessories + incoming.unlockedAccessories,
                unlockedHats = localMascot.unlockedHats + incoming.unlockedHats,
                unlockedScarves = localMascot.unlockedScarves + incoming.unlockedScarves,
                studyStreakDays = if (useIncomingSnapshot) incoming.studyStreakDays else localMascot.studyStreakDays,
                bestStreakDays = maxOf(localMascot.bestStreakDays, incoming.bestStreakDays),
                lastStudyDayKey = if (useIncomingSnapshot) incoming.lastStudyDayKey else localMascot.lastStudyDayKey,
                studyHistoryDays = localMascot.studyHistoryDays + incoming.studyHistoryDays,
                celebratedMilestones = localMascot.celebratedMilestones + incoming.celebratedMilestones,
                lastStudyTimestamp = maxOf(localMascot.lastStudyTimestamp, incoming.lastStudyTimestamp),
                lostStreakDaysNotice = if (useIncomingSnapshot) incoming.lostStreakDaysNotice else localMascot.lostStreakDaysNotice,
                floatingMascotVisible = if (useIncomingSnapshot) incoming.floatingMascotVisible else localMascot.floatingMascotVisible,
                soundEnabled = if (useIncomingSnapshot) incoming.soundEnabled else localMascot.soundEnabled
            )
            prefs.restoreMascotState(merged)
        }
    }
}

private fun normalizeSha256(raw: String): String = raw.trim().lowercase(Locale.ROOT)

private fun isValidSha256(value: String): Boolean {
    if (value.length != 64) return false
    return value.all { it in '0'..'9' || it in 'a'..'f' }
}

private fun normalizeBackupText(text: String): String =
    text.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

private fun flashcardDedupKey(
    topicId: Long,
    pdfId: Long?,
    frontQuestion: String,
    backAnswer: String
): String = "$topicId|${pdfId ?: -1L}|${normalizeBackupText(frontQuestion)}|${normalizeBackupText(backAnswer)}"
