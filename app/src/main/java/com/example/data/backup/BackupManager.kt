package com.example.data.backup

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.data.local.ErrorHistoryEntity
import com.example.data.local.PdfChunkEntity
import com.example.data.local.PdfDocumentEntity
import com.example.data.local.PdfTopicCrossRef
import com.example.data.local.PreferencesRepository
import com.example.data.local.SenseiDao
import com.example.data.local.StudyQuestionEntity
import com.example.data.local.StudySessionEntity
import com.example.data.local.TopicEntity
import com.example.data.notifications.ExamReminderScheduler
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
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

private const val TAG = "BackupManager"
private const val BACKUP_JSON_NAME = "sensei_backup.json"
private const val MAX_PDF_LIMIT = 100

data class BackupExportSummary(
    val includedPdfBinaries: Boolean,
    val topicCount: Int,
    val pdfCount: Int,
    val chunkCount: Int,
    val questionCount: Int,
    val errorCount: Int,
    val estimatedBytes: Long
)

data class BackupRestoreSummary(
    val topicsRestored: Int,
    val pdfRecordsRestored: Int,
    val pdfFilesRestored: Int,
    val questionsRestored: Int,
    val errorsRestored: Int,
    val skippedDueToLimit: Int,
    val hadEmbeddedPdfFiles: Boolean
)

class BackupManager(
    private val context: Context,
    private val dao: SenseiDao,
    private val prefs: PreferencesRepository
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
        val pdfBytes = if (includePdfFiles) pdfs.sumOf { it.pdf.fileSizeBytes } else 0L
        val metadataEstimate = (chunks.sumOf { it.contentText.length } + questions.size * 300L + errors.size * 350L + 4096L)
        BackupExportSummary(
            includedPdfBinaries = includePdfFiles,
            topicCount = topics.size,
            pdfCount = pdfs.size,
            chunkCount = chunks.size,
            questionCount = questions.size,
            errorCount = errors.size,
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
                val studyPrefs = prefs.preferencesFlow.first()
                val mascotState = prefs.penguinMascotFlow.first()
                val examReminders = prefs.penguinExamsFlow.first()
                val notifSettings = prefs.notificationSettingsFlow.first()
                val soundSettings = prefs.soundSettingsFlow.first()

                val root = JSONObject().apply {
                    put("schemaVersion", 2)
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
                            put(JSONObject().apply {
                                put("id", p.id)
                                put("title", p.title)
                                put("originalFileName", p.originalFileName)
                                put("archiveEntry", "pdfs/${p.id}_${p.originalFileName}")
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
            try {
                var backupJsonStr: String? = null
                val extractedEntryFiles = mutableMapOf<String, File>()

                // Try reading as ZIP first
                val readAsZip = runCatching {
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
                    }
                }.isSuccess

                // Fallback: raw JSON backup file
                if (!readAsZip || backupJsonStr == null) {
                    context.contentResolver.openInputStream(uri)?.use { rawIn ->
                        val text = rawIn.readBytes().toString(Charsets.UTF_8)
                        if (text.trimStart().startsWith("{")) {
                            backupJsonStr = text
                        }
                    }
                }

                val jsonStr = backupJsonStr
                    ?: return@withContext Result.failure(IllegalStateException("El archivo seleccionado no es un respaldo válido de Sensei Pingüi."))

                val root = JSONObject(jsonStr)
                val hadEmbeddedPdfs = root.optBoolean("includesPdfFiles", false) || extractedEntryFiles.isNotEmpty()

                val topicIdMap = mutableMapOf<Long, Long>()
                val pdfIdMap = mutableMapOf<Long, Long>()
                val chunkIdMap = mutableMapOf<Long, Long>()

                var topicsRestored = 0
                val topicsArr = root.optJSONArray("topics") ?: JSONArray()
                for (i in 0 until topicsArr.length()) {
                    val t = topicsArr.optJSONObject(i) ?: continue
                    val oldId = t.optLong("id")
                    val name = t.optString("name").trim()
                    if (name.isEmpty()) continue
                    val existing = dao.getTopicByName(name)
                    val newId = if (existing != null) {
                        dao.updateTopic(
                            existing.copy(
                                totalAttempts = maxOf(existing.totalAttempts, t.optInt("totalAttempts")),
                                errorCount = maxOf(existing.errorCount, t.optInt("errorCount"))
                            )
                        )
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
                var pdfFilesRestored = 0
                var skippedLimit = 0
                var currentPdfCount = dao.getPdfCount()

                val pdfsArr = root.optJSONArray("pdfs") ?: JSONArray()
                for (i in 0 until pdfsArr.length()) {
                    val p = pdfsArr.optJSONObject(i) ?: continue
                    if (currentPdfCount >= MAX_PDF_LIMIT) {
                        skippedLimit++
                        continue
                    }
                    val oldPdfId = p.optLong("id")
                    val entryName = p.optString("archiveEntry")
                    val restoredTemp = extractedEntryFiles[entryName]
                    val finalPath = if (restoredTemp != null && restoredTemp.exists()) {
                        val dest = File(vaultDir, "${UUID.randomUUID()}.pdf")
                        restoredTemp.copyTo(dest, overwrite = true)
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

                    val newPdfId = dao.insertPdf(
                        PdfDocumentEntity(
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
                    )
                    pdfIdMap[oldPdfId] = newPdfId
                    pdfRecordsRestored++
                    currentPdfCount++
                }

                val crossArr = root.optJSONArray("crossRefs") ?: JSONArray()
                for (i in 0 until crossArr.length()) {
                    val cr = crossArr.optJSONObject(i) ?: continue
                    val mappedPdf = pdfIdMap[cr.optLong("pdfId")] ?: continue
                    val mappedTopic = topicIdMap[cr.optLong("topicId")] ?: continue
                    dao.insertPdfTopicCrossRef(PdfTopicCrossRef(mappedPdf, mappedTopic))
                }

                val chunksArr = root.optJSONArray("chunks") ?: JSONArray()
                for (i in 0 until chunksArr.length()) {
                    val c = chunksArr.optJSONObject(i) ?: continue
                    val mappedPdf = pdfIdMap[c.optLong("pdfId")] ?: continue
                    val oldChunkId = c.optLong("id")
                    val newChunkId = dao.insertChunk(
                        PdfChunkEntity(
                            pdfId = mappedPdf,
                            batchIndex = c.optInt("batchIndex"),
                            startPage = c.optInt("startPage", 1),
                            endPage = c.optInt("endPage", 1),
                            chapterTitle = c.optString("chapterTitle", "Sección"),
                            contentText = c.optString("contentText"),
                            aiSummary = c.optString("aiSummary"),
                            isAiIndexed = c.optBoolean("isAiIndexed")
                        )
                    )
                    chunkIdMap[oldChunkId] = newChunkId
                }

                var questionsRestored = 0
                val qArr = root.optJSONArray("questions") ?: JSONArray()
                for (i in 0 until qArr.length()) {
                    val q = qArr.optJSONObject(i) ?: continue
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
                val errArr = root.optJSONArray("errors") ?: JSONArray()
                for (i in 0 until errArr.length()) {
                    val e = errArr.optJSONObject(i) ?: continue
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

                val sessArr = root.optJSONArray("sessions") ?: JSONArray()
                for (i in 0 until sessArr.length()) {
                    val s = sessArr.optJSONObject(i) ?: continue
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

                root.optJSONObject("studyPlan")?.let { planObj ->
                    val examDate = planObj.optLong("examDateMillis", 0L).takeIf { it > 0L }
                    val examTitle = planObj.optString("examTitle", "").takeIf { it.isNotBlank() }
                    prefs.setExamSchedule(examDate, examTitle)
                    if (planObj.has("dailyStudyMinutes")) {
                        prefs.setDailyStudyMinutes(planObj.optInt("dailyStudyMinutes", 45))
                    }
                    val completedArr = planObj.optJSONArray("completedPlanDays")
                    if (completedArr != null) {
                        for (i in 0 until completedArr.length()) {
                            val dayKey = completedArr.optString(i).trim()
                            if (dayKey.isNotEmpty()) prefs.markPlanDayCompleted(dayKey)
                        }
                    }
                }

                root.optJSONObject("appearance")?.let { appObj ->
                    val paletteId = appObj.optString("colorPalette", "").trim()
                    if (paletteId.isNotEmpty()) {
                        prefs.setColorPalette(AppColorPalette.fromId(paletteId))
                    }
                }

                root.optString("examRemindersJson", "").takeIf { it.isNotBlank() }?.let { rawExams ->
                    val decoded = ExamReminderScheduler.decodeExamsFromJson(rawExams)
                    if (decoded.isNotEmpty()) {
                        prefs.replaceAllExamReminders(decoded)
                    }
                }

                root.optJSONObject("notificationSettings")?.let { nObj ->
                    prefs.updateNotificationSettings(
                        PenguinNotificationSettings(
                            enabled = nObj.optBoolean("enabled", true),
                            remind7Days = nObj.optBoolean("remind7Days", true),
                            remind3Days = nObj.optBoolean("remind3Days", true),
                            remind1Day = nObj.optBoolean("remind1Day", true),
                            remindSameDay = nObj.optBoolean("remindSameDay", true),
                            reminderHour = nObj.optInt("reminderHour", 9).coerceIn(0, 23),
                            reminderMinute = nObj.optInt("reminderMinute", 0).coerceIn(0, 59)
                        )
                    )
                }

                root.optJSONObject("soundSettings")?.let { sObj ->
                    prefs.updateSoundSettings(
                        PenguinSoundSettings(
                            enabled = sObj.optBoolean("enabled", true),
                            volume = sObj.optDouble("volume", 0.70).toFloat().coerceIn(0f, 1f),
                            greetingSoundOnLaunch = sObj.optBoolean("greetingSoundOnLaunch", false)
                        )
                    )
                }

                root.optJSONObject("mascot")?.let { mObj ->
                    val outfits = buildSet {
                        add(PenguinOutfit.NATURAL.id)
                        add(PenguinOutfit.CLASSIC_DOJO.id)
                        val arr = mObj.optJSONArray("unlockedOutfits")
                        if (arr != null) {
                            for (i in 0 until arr.length()) add(arr.optString(i))
                        }
                    }
                    val accessories = buildSet {
                        add(PenguinAccessory.NONE.id)
                        val arr = mObj.optJSONArray("unlockedAccessories")
                        if (arr != null) {
                            for (i in 0 until arr.length()) add(arr.optString(i))
                        }
                    }
                    val hats = buildSet {
                        add(PenguinHat.NONE.id)
                        val arr = mObj.optJSONArray("unlockedHats")
                        if (arr != null) {
                            for (i in 0 until arr.length()) add(arr.optString(i))
                        }
                    }
                    val scarves = buildSet {
                        add(PenguinScarf.NONE.id)
                        val arr = mObj.optJSONArray("unlockedScarves")
                        if (arr != null) {
                            for (i in 0 until arr.length()) add(arr.optString(i))
                        }
                    }
                    val historyDays = buildSet {
                        val arr = mObj.optJSONArray("studyHistoryDays")
                        if (arr != null) {
                            for (i in 0 until arr.length()) {
                                val day = arr.optString(i).trim()
                                if (day.isNotEmpty()) add(day)
                            }
                        }
                    }
                    val celebrated = buildSet {
                        val arr = mObj.optJSONArray("celebratedMilestones")
                        if (arr != null) {
                            for (i in 0 until arr.length()) {
                                val m = arr.optInt(i, -1)
                                if (m > 0) add(m)
                            }
                        }
                    }
                    val streak = mObj.optInt("studyStreakDays", 0).coerceAtLeast(0)
                    prefs.restoreMascotState(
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
                    )
                }

                Result.success(
                    BackupRestoreSummary(
                        topicsRestored = topicsRestored,
                        pdfRecordsRestored = pdfRecordsRestored,
                        pdfFilesRestored = pdfFilesRestored,
                        questionsRestored = questionsRestored,
                        errorsRestored = errorsRestored,
                        skippedDueToLimit = skippedLimit,
                        hadEmbeddedPdfFiles = hadEmbeddedPdfs
                    )
                )
            } catch (e: Exception) {
                Log.e(TAG, "Backup restore failed", e)
                Result.failure(IllegalStateException("No se pudo restaurar el respaldo: ${e.localizedMessage ?: "archivo incompatible"}"))
            } finally {
                runCatching { tempRestoreDir.deleteRecursively() }
            }
        }
}
