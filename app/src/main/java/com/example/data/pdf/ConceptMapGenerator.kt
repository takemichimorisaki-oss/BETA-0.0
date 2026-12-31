package com.example.data.pdf

import android.content.Context
import com.example.data.ai.ConceptDraft
import com.example.data.ai.DailyQuotaExhaustedException
import com.example.data.ai.SenseiAiService
import com.example.data.local.ConceptEntity
import com.example.data.local.ConceptImportance
import com.example.data.local.ConceptMasteryState
import com.example.data.local.ConceptType
import com.example.data.local.PdfChunkEntity
import com.example.data.local.PdfConceptSectionEntity
import com.example.data.local.PdfDocumentEntity
import com.example.data.local.SenseiDao
import com.example.data.util.AppDiagnosticLogger
import com.example.ui.guidedclass.GuidedClassProgressStore
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "ConceptMapGenerator"

data class PageTextSlice(
    val pageNumber: Int,
    val text: String,
    val isOcrSource: Boolean = false,
    val isImageOnlyNoText: Boolean = false
)

data class AdaptiveConceptWindow(
    val sectionIndex: Int,
    val startPage: Int,
    val endPage: Int,
    val hasText: Boolean,
    val combinedTextWithMarkers: String,
    val contentHash: String,
    val isImageOnlyOcr: Boolean = false,
    val containsOcrPages: Boolean = false
)

data class ConceptMapProgress(
    val pdfId: Long,
    val completedSections: Int,
    val totalSections: Int,
    val noTextSections: Int,
    val failedSections: Int,
    val extractedConceptsCount: Int,
    val message: String,
    val isRetrying: Boolean = false,
    val isRegeneration: Boolean = false
)

enum class ConceptMapRunOutcome {
    COMPLETED,
    PARTIAL_WITH_ERRORS,
    NO_TEXT_ONLY,
    PAUSED,
    OFFLINE,
    DAILY_QUOTA_EXHAUSTED,
    ERROR
}

data class ConceptMapRunResult(
    val outcome: ConceptMapRunOutcome,
    val completedSections: Int,
    val totalSections: Int,
    val noTextSections: Int = 0,
    val failedSections: Int = 0,
    val conceptsCount: Int = 0,
    val message: String,
    val dailyResetAtMs: Long = 0L,
    val dailyResetLabel: String = "",
    val emptyWithTextPages: List<Int> = emptyList(),
    val filteredNoiseCount: Int = 0
)

data class ConceptMapPdfSectionStats(
    val totalSections: Int = 0,
    val indexedSections: Int = 0,
    val noTextSections: Int = 0,
    val failedSections: Int = 0,
    val pendingSections: Int = 0
) {
    val doneSections: Int
        get() = indexedSections + noTextSections

    val hasStarted: Boolean
        get() = totalSections > 0

    val isCompleteWithoutFailures: Boolean
        get() = totalSections > 0 && pendingSections == 0 && failedSections == 0
}

data class ConceptMapPageCoverageReport(
    val startPage: Int,
    val endPage: Int,
    val noTextPages: List<Int> = emptyList(),
    val imageOnlyOcrPages: List<Int> = emptyList(),
    val failedPages: List<Int> = emptyList(),
    val emptyWithTextPages: List<Int> = emptyList(),
    val coveredPagesCount: Int = 0
) {
    val totalPagesInRange: Int
        get() = (endPage - startPage + 1).coerceAtLeast(1)

    val allZeroConceptPages: List<Int>
        get() = (noTextPages + failedPages + emptyWithTextPages).distinct().sorted()
}

class ConceptMapHashCache(context: Context) {

    private val cacheFile = File(context.applicationContext.filesDir, "concept_map_hash_cache_v2.json")
    private val lock = Any()
    private var loaded = false
    private val cache = LinkedHashMap<String, List<ConceptDraft>>(64, 0.75f, true)

    fun getCachedSection(contentHash: String): List<ConceptDraft>? = synchronized(lock) {
        ensureLoaded()
        cache[contentHash]
    }

    fun putCachedSection(contentHash: String, concepts: List<ConceptDraft>) {
        if (contentHash.isBlank() || concepts.isEmpty()) return
        synchronized(lock) {
            ensureLoaded()
            cache[contentHash] = concepts
            while (cache.size > MAX_CACHE_ENTRIES) {
                val eldest = cache.entries.firstOrNull()?.key ?: break
                cache.remove(eldest)
            }
            persistLocked()
        }
    }

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        if (!cacheFile.exists()) return
        runCatching {
            val root = JSONObject(cacheFile.readText(Charsets.UTF_8))
            val sectionsObj = root.optJSONObject("sections") ?: return
            val keys = sectionsObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val arr = sectionsObj.optJSONArray(key) ?: continue
                val drafts = buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val conceptName = obj.optString("conceptName").trim()
                        if (conceptName.isBlank()) continue
                        val pagesArr = obj.optJSONArray("pages") ?: JSONArray()
                        val pages = (0 until pagesArr.length())
                            .mapNotNull { idx -> pagesArr.optInt(idx, -1).takeIf { it > 0 } }
                        val relArr = obj.optJSONArray("related") ?: JSONArray()
                        val related = (0 until relArr.length())
                            .mapNotNull { idx -> relArr.optString(idx).trim().takeIf(String::isNotEmpty) }
                        add(
                            ConceptDraft(
                                conceptKey = obj.optString("conceptKey"),
                                conceptName = conceptName,
                                conceptType = obj.optString("conceptType", ConceptType.DEFINICION.id),
                                pages = pages.ifEmpty { listOf(1) },
                                sourceExcerpt = obj.optString("sourceExcerpt", conceptName),
                                importance = obj.optString("importance", ConceptImportance.MEDIA.id),
                                relatedConcepts = related
                            )
                        )
                    }
                }
                if (drafts.isNotEmpty()) {
                    cache[key] = drafts
                }
            }
        }
    }

    private fun persistLocked() {
        runCatching {
            val sectionsJson = JSONObject()
            for ((key, drafts) in cache) {
                val arr = JSONArray()
                drafts.forEach { d ->
                    arr.put(
                        JSONObject().apply {
                            put("conceptKey", d.conceptKey)
                            put("conceptName", d.conceptName)
                            put("conceptType", d.conceptType)
                            put("pages", JSONArray(d.pages))
                            put("sourceExcerpt", d.sourceExcerpt)
                            put("importance", d.importance)
                            put("related", JSONArray(d.relatedConcepts))
                        }
                    )
                }
                sectionsJson.put(key, arr)
            }
            val root = JSONObject().apply {
                put("version", 2)
                put("sections", sectionsJson)
            }
            val tmp = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (cacheFile.exists()) cacheFile.delete()
            tmp.renameTo(cacheFile)
        }
    }

    companion object {
        private const val MAX_CACHE_ENTRIES = 1200

        fun computeSectionHash(
            fileSha256: String,
            startPage: Int,
            endPage: Int,
            sectionText: String
        ): String {
            val norm = sectionText.replace(Regex("\\s+"), " ").trim()
            val payload = "cmap_v2|$fileSha256|$startPage-$endPage|$norm"
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(payload.toByteArray(Charsets.UTF_8))
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}

class ConceptMapGenerator(
    private val context: Context,
    private val dao: SenseiDao,
    private val aiService: SenseiAiService,
    private val pageOcrStore: PdfPageOcrStore? = null
) {
    private val hashCache: ConceptMapHashCache by lazy { ConceptMapHashCache(context.applicationContext) }
    private val regenerationStore: ConceptMapRegenerationStore by lazy {
        ConceptMapRegenerationStore(context.applicationContext)
    }
    private val diagnosticsStore: ConceptMapDiagnosticsStore by lazy {
        ConceptMapDiagnosticsStore(context.applicationContext)
    }
    private val classProgressStore: GuidedClassProgressStore by lazy {
        GuidedClassProgressStore(context.applicationContext)
    }
    private val pausedPdfIds = ConcurrentHashMap.newKeySet<Long>()

    private val _activeProgress = MutableStateFlow<Map<Long, ConceptMapProgress>>(emptyMap())
    val activeProgress: StateFlow<Map<Long, ConceptMapProgress>> = _activeProgress.asStateFlow()

    val stagingStatusesByPdf: StateFlow<Map<Long, ConceptMapRegenStagingStatus>>
        get() = regenerationStore.stagingStatuses

    val diagnosticsByPdf: StateFlow<Map<Long, ConceptMapPdfDiagnostics>>
        get() = diagnosticsStore.diagnosticsByPdf

    @Volatile
    private var pdfBoxReady = false

    fun pausePdfConceptMap(pdfId: Long) {
        pausedPdfIds.add(pdfId)
        _activeProgress.value = _activeProgress.value - pdfId
    }

    fun isPaused(pdfId: Long): Boolean = pdfId in pausedPdfIds

    fun clearPauseFlag(pdfId: Long) {
        pausedPdfIds.remove(pdfId)
    }

    fun discardRegenerationDraft(pdfId: Long) {
        regenerationStore.clearPlan(pdfId)
    }

    fun clearDiagnosticsForPdf(pdfId: Long) {
        diagnosticsStore.clearForPdf(pdfId)
    }

    fun knownDiagnosticsPdfIds(): Set<Long> = diagnosticsStore.diagnosticsByPdf.value.keys

    private fun ensurePdfBox() {
        if (!pdfBoxReady) {
            runCatching {
                PDFBoxResourceLoader.init(context.applicationContext)
                pdfBoxReady = true
            }
        }
    }

    /**
     * Limpieza 100% determinista (sin llamadas a IA) de conceptos basura ya guardados
     * en página 1 o páginas muy escasas (< 250 caracteres). Sincroniza la caché/progreso
     * de clase guiada ÚNICAMENTE del PDF afectado si eliminó algún concepto.
     */
    suspend fun cleanupStoredNoiseConcepts(targetPdfId: Long? = null): Int = withContext(Dispatchers.IO) {
        val pdfs = if (targetPdfId != null) {
            listOfNotNull(dao.getPdfById(targetPdfId))
        } else {
            dao.getPdfsWithTopicsOnce().map { it.pdf }
        }
        var totalRemoved = 0

        for (pdf in pdfs) {
            val stored = dao.getConceptsForPdfOnce(pdf.id)
            if (stored.isEmpty()) continue

            val startP = pdf.rangeStartPage.coerceIn(1, pdf.pageCount.coerceAtLeast(1))
            val endP = pdf.rangeEndPage.coerceIn(startP, pdf.pageCount.coerceAtLeast(1))
            val slices = extractPageSlices(pdf, File(pdf.localFilePath), startP, endP)
            val pageLengths = slices.associate { it.pageNumber to it.text.length }

            val filterResult = ConceptMapNoiseFilter.filterStoredEntities(
                pdfTitle = pdf.title,
                entities = stored,
                pageTextLengths = pageLengths
            )
            if (filterResult.removedEntities.isEmpty()) continue

            val removeIds = filterResult.removedEntities.map { it.id }
            val remainingCount = dao.removeNoiseConceptsAndSyncClassForPdf(pdf.id, removeIds)

            classProgressStore.clearCachedPlan(pdf.id)
            val dbProgress = dao.getGuidedClassProgress(pdf.id)
            val prefProgress = classProgressStore.getProgress(pdf.id)
            if (dbProgress != null && prefProgress != null) {
                val coveredCount = GuidedClassProgressStore.decodeLongSet(dbProgress.coveredConceptIdsJson).size
                classProgressStore.saveProgress(
                    pdfId = pdf.id,
                    topicId = prefProgress.topicId,
                    stepIndex = prefProgress.lastStepIndex,
                    totalSteps = prefProgress.totalSteps,
                    completed = dbProgress.completed,
                    coveredConceptsCount = coveredCount,
                    totalConceptsCount = remainingCount,
                    activeTutorId = prefProgress.activeTutorId
                )
            }

            val samples = filterResult.discardedRecords.map { d ->
                "Pág. ${d.pages.joinToString(",")}: ${d.conceptName} (${d.reason})"
            }
            diagnosticsStore.appendDiscardedNoise(
                pdfId = pdf.id,
                newSamples = samples,
                addedCount = removeIds.size
            )
            totalRemoved += removeIds.size
        }
        totalRemoved
    }

    suspend fun generateConceptMapForPdf(
        pdfId: Long,
        isOnline: Boolean,
        includeFailedSections: Boolean = false,
        onlyFailedSections: Boolean = false,
        onProgress: suspend (ConceptMapProgress) -> Unit = {}
    ): ConceptMapRunResult = withContext(Dispatchers.IO) {
        val pdf = dao.getPdfById(pdfId)
            ?: return@withContext ConceptMapRunResult(
                outcome = ConceptMapRunOutcome.ERROR,
                completedSections = 0,
                totalSections = 0,
                message = "El PDF ya no existe en la bóveda."
            )

        clearPauseFlag(pdfId)

        if (!isOnline) {
            val msg = "Sin conexión a internet para generar el mapa de conceptos de \"${pdf.title}\"."
            return@withContext ConceptMapRunResult(
                outcome = ConceptMapRunOutcome.OFFLINE,
                completedSections = 0,
                totalSections = 0,
                message = msg
            )
        }

        if (onlyFailedSections) {
            dao.resetFailedConceptSectionsForPdf(pdfId)
        }

        val topicIds = dao.getTopicIdsForPdf(pdfId)
        val allTopics = dao.getAllTopicsOnce().associateBy { it.id }
        val topicNames = topicIds.mapNotNull { allTopics[it]?.name }

        val file = File(pdf.localFilePath)
        val fileSha256 = if (file.exists()) {
            PdfIndexHashCache.computeFileSha256(file)
        } else {
            "db_${pdf.id}_${pdf.fileSizeBytes}_${pdf.pageCount}"
        }

        val startP = pdf.rangeStartPage.coerceIn(1, pdf.pageCount.coerceAtLeast(1))
        val endP = pdf.rangeEndPage.coerceIn(startP, pdf.pageCount.coerceAtLeast(1))
        val pageSlices = extractPageSlices(pdf, file, startP, endP)
        val imageOnlyPages = pageSlices.filter { it.isImageOnlyNoText }.map { it.pageNumber }.toSet()
        val pageLengths = pageSlices.associate { it.pageNumber to it.text.length }
        val windows = buildAdaptivePageWindows(pageSlices, fileSha256)

        if (windows.isEmpty()) {
            return@withContext ConceptMapRunResult(
                outcome = ConceptMapRunOutcome.ERROR,
                completedSections = 0,
                totalSections = 0,
                message = "No hay páginas en el rango $startP–$endP de \"${pdf.title}\"."
            )
        }

        val existingSectionsByIndex = dao.getConceptSectionsForPdfOnce(pdfId).associateBy { it.sectionIndex }
        val initialEntities = windows.map { win ->
            val prev = existingSectionsByIndex[win.sectionIndex]
            when {
                !win.hasText -> PdfConceptSectionEntity(
                    id = prev?.id ?: 0,
                    pdfId = pdfId,
                    sectionIndex = win.sectionIndex,
                    startPage = win.startPage,
                    endPage = win.endPage,
                    status = SECTION_STATUS_NO_TEXT,
                    lastErrorMessage = if (win.isImageOnlyOcr) {
                        "Solo imagen sin texto legible (descrita por OCR)"
                    } else {
                        "Sin texto embebido (página escaneada)"
                    }
                )
                prev != null &&
                    prev.startPage == win.startPage &&
                    prev.endPage == win.endPage &&
                    prev.status != SECTION_STATUS_NO_TEXT -> prev
                else -> PdfConceptSectionEntity(
                    id = prev?.id ?: 0,
                    pdfId = pdfId,
                    sectionIndex = win.sectionIndex,
                    startPage = win.startPage,
                    endPage = win.endPage,
                    status = SECTION_STATUS_PENDING,
                    lastErrorMessage = ""
                )
            }
        }
        dao.insertConceptSections(initialEntities)

        val currentSections = dao.getConceptSectionsForPdfOnce(pdfId).sortedBy { it.sectionIndex }
        val windowByIndex = windows.associateBy { it.sectionIndex }

        val totalSections = currentSections.size
        var completedSections = currentSections.count { it.status == SECTION_STATUS_INDEXED }
        var noTextSections = currentSections.count { it.status == SECTION_STATUS_NO_TEXT }
        var failedSections = currentSections.count {
            it.status == SECTION_STATUS_FAILED && !includeFailedSections && !onlyFailedSections
        }
        var currentConceptsCount = dao.getConceptsForPdfOnce(pdfId).size
        var runFilteredNoise = 0
        var runRepairedSections = 0
        val runDiscardedSamples = mutableListOf<String>()

        val pendingSections = currentSections.filter { sec ->
            when (sec.status) {
                SECTION_STATUS_PENDING -> true
                SECTION_STATUS_FAILED -> includeFailedSections || onlyFailedSections
                else -> false
            }
        }

        if (pendingSections.isEmpty()) {
            clearProgress(pdfId)
            val storedConcepts = dao.getConceptsForPdfOnce(pdfId)
            val gapReport = computePageCoverageGaps(startP, endP, storedConcepts, currentSections, imageOnlyPages)
            return@withContext when {
                noTextSections == totalSections -> ConceptMapRunResult(
                    outcome = ConceptMapRunOutcome.NO_TEXT_ONLY,
                    completedSections = 0,
                    totalSections = totalSections,
                    noTextSections = noTextSections,
                    conceptsCount = storedConcepts.size,
                    message = "\"${pdf.title}\" tiene todas sus secciones marcadas sin texto embebido.",
                    emptyWithTextPages = gapReport.emptyWithTextPages
                )
                failedSections > 0 -> ConceptMapRunResult(
                    outcome = ConceptMapRunOutcome.PARTIAL_WITH_ERRORS,
                    completedSections = completedSections,
                    totalSections = totalSections,
                    noTextSections = noTextSections,
                    failedSections = failedSections,
                    conceptsCount = storedConcepts.size,
                    message = "Mapa parcial: $completedSections/$totalSections secciones • $failedSections con error.",
                    emptyWithTextPages = gapReport.emptyWithTextPages
                )
                else -> ConceptMapRunResult(
                    outcome = ConceptMapRunOutcome.COMPLETED,
                    completedSections = completedSections,
                    totalSections = totalSections,
                    noTextSections = noTextSections,
                    conceptsCount = storedConcepts.size,
                    message = "Mapa completo ($totalSections/$totalSections secciones • ${storedConcepts.size} conceptos).",
                    emptyWithTextPages = gapReport.emptyWithTextPages
                )
            }
        }

        val startProgress = ConceptMapProgress(
            pdfId = pdfId,
            completedSections = completedSections + noTextSections,
            totalSections = totalSections,
            noTextSections = noTextSections,
            failedSections = failedSections,
            extractedConceptsCount = currentConceptsCount,
            message = "Mapa de conceptos: $completedSections/$totalSections secciones ($currentConceptsCount conceptos)..."
        )
        updateProgress(pdfId, startProgress)
        onProgress(startProgress)

        try {
            for (sec in pendingSections) {
                currentCoroutineContext().ensureActive()
                if (isPaused(pdfId)) {
                    clearProgress(pdfId)
                    val msg = "Mapa pausado en ${completedSections + noTextSections}/$totalSections secciones ($currentConceptsCount conceptos)."
                    return@withContext ConceptMapRunResult(
                        outcome = ConceptMapRunOutcome.PAUSED,
                        completedSections = completedSections,
                        totalSections = totalSections,
                        noTextSections = noTextSections,
                        failedSections = failedSections,
                        conceptsCount = currentConceptsCount,
                        message = msg
                    )
                }

                val win = windowByIndex[sec.sectionIndex]
                if (win == null || !win.hasText) {
                    dao.insertConceptSection(
                        sec.copy(
                            status = SECTION_STATUS_NO_TEXT,
                            lastErrorMessage = if (win?.isImageOnlyOcr == true) {
                                "Solo imagen sin texto legible (descrita por OCR)"
                            } else {
                                "Sin texto embebido (página escaneada)"
                            },
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    noTextSections++
                    continue
                }

                val cachedDrafts = hashCache.getCachedSection(win.contentHash)
                var sectionWasFromCache = false
                val extractResult = if (cachedDrafts != null) {
                    sectionWasFromCache = true
                    val filtered = ConceptMapNoiseFilter.filterDrafts(pdf.title, cachedDrafts, pageLengths)
                    runFilteredNoise += filtered.discarded.size
                    runDiscardedSamples.addAll(
                        filtered.discarded.map { "Pág. ${it.pages.joinToString(",")}: ${it.conceptName} (${it.reason})" }
                    )
                    Result.success(filtered.keptDrafts)
                } else {
                    aiService.extractConceptMapSectionWithRetry(
                        pdfTitle = pdf.title,
                        sectionIndex = sec.sectionIndex,
                        totalSections = totalSections,
                        startPage = win.startPage,
                        endPage = win.endPage,
                        sectionTextWithPageMarkers = win.combinedTextWithMarkers,
                        topicNames = topicNames,
                        pageTextLengths = pageLengths,
                        onRetryStatus = { _, _, waitMsg ->
                            val retryProg = ConceptMapProgress(
                                pdfId = pdfId,
                                completedSections = completedSections + noTextSections,
                                totalSections = totalSections,
                                noTextSections = noTextSections,
                                failedSections = failedSections,
                                extractedConceptsCount = currentConceptsCount,
                                message = waitMsg,
                                isRetrying = true
                            )
                            updateProgress(pdfId, retryProg)
                            onProgress(retryProg)
                        }
                    ).map { res ->
                        runFilteredNoise += res.filteredNoiseCount
                        if (res.wasJsonRepaired) runRepairedSections++
                        runDiscardedSamples.addAll(res.discardedSamples)
                        if (res.concepts.isNotEmpty()) {
                            hashCache.putCachedSection(win.contentHash, res.concepts)
                        }
                        res.concepts
                    }
                }

                if (extractResult.isSuccess) {
                    val drafts = extractResult.getOrThrow()
                    val entities = drafts.mapIndexed { idx, draft ->
                        val sortedPages = draft.pages
                            .map { it.coerceIn(win.startPage, win.endPage) }
                            .distinct()
                            .sorted()
                            .ifEmpty { listOf(win.startPage) }
                        ConceptEntity(
                            pdfId = pdfId,
                            conceptKey = "${draft.conceptKey.take(40)}_s${sec.sectionIndex}_$idx",
                            pdfSha256 = fileSha256,
                            conceptName = draft.conceptName,
                            conceptType = draft.conceptType,
                            startPage = sortedPages.first(),
                            endPage = sortedPages.last(),
                            pagesCsv = sortedPages.joinToString(", "),
                            sourceExcerpt = draft.sourceExcerpt,
                            importance = draft.importance,
                            relatedConceptKeysJson = JSONArray(draft.relatedConcepts).toString(),
                            masteryState = ConceptMasteryState.UNSEEN.id
                        )
                    }
                    dao.insertConceptsIgnore(entities)
                    dao.insertConceptSection(
                        sec.copy(
                            status = SECTION_STATUS_INDEXED,
                            lastErrorMessage = "",
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    completedSections++
                    currentConceptsCount = dao.getConceptsForPdfOnce(pdfId).size

                    val cacheTag = if (sectionWasFromCache) " (caché)" else ""
                    val stepProg = ConceptMapProgress(
                        pdfId = pdfId,
                        completedSections = completedSections + noTextSections,
                        totalSections = totalSections,
                        noTextSections = noTextSections,
                        failedSections = failedSections,
                        extractedConceptsCount = currentConceptsCount,
                        message = "Mapa págs. ${win.startPage}–${win.endPage}$cacheTag • $currentConceptsCount conceptos"
                    )
                    updateProgress(pdfId, stepProg)
                    onProgress(stepProg)
                } else {
                    val err = extractResult.exceptionOrNull() ?: IllegalStateException("Error extrayendo mapa")
                    if (err is DailyQuotaExhaustedException) {
                        clearProgress(pdfId)
                        if (runFilteredNoise > 0 || runRepairedSections > 0) {
                            diagnosticsStore.appendDiscardedNoise(pdfId, runDiscardedSamples, runFilteredNoise)
                        }
                        val pausedMsg = "Cuota diaria agotada en mapa (${completedSections + noTextSections}/$totalSections) • Reanuda aprox. ${err.resetTimeLabel}."
                        return@withContext ConceptMapRunResult(
                            outcome = ConceptMapRunOutcome.DAILY_QUOTA_EXHAUSTED,
                            completedSections = completedSections,
                            totalSections = totalSections,
                            noTextSections = noTextSections,
                            failedSections = failedSections,
                            conceptsCount = currentConceptsCount,
                            message = pausedMsg,
                            dailyResetAtMs = err.resetAtMs,
                            dailyResetLabel = err.resetTimeLabel
                        )
                    }

                    val friendly = aiService.toFriendlySpanishError(err)
                    AppDiagnosticLogger.error(
                        TAG,
                        "Sección mapa ${sec.sectionIndex + 1}/$totalSections (págs. ${win.startPage}-${win.endPage}) falló; se omite sin bloquear: $friendly",
                        err
                    )
                    dao.insertConceptSection(
                        sec.copy(
                            status = SECTION_STATUS_FAILED,
                            lastErrorMessage = friendly,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    failedSections++
                }
            }

            clearProgress(pdfId)
            if (runFilteredNoise > 0 || runRepairedSections > 0) {
                diagnosticsStore.setDiagnostics(
                    pdfId = pdfId,
                    filteredNoiseCount = runFilteredNoise,
                    discardedSamples = runDiscardedSamples,
                    repairedSectionsCount = runRepairedSections
                )
            }
            val finalConcepts = dao.getConceptsForPdfOnce(pdfId)
            val finalSections = dao.getConceptSectionsForPdfOnce(pdfId)
            currentConceptsCount = finalConcepts.size
            val gapReport = computePageCoverageGaps(startP, endP, finalConcepts, finalSections, imageOnlyPages)
            if (gapReport.emptyWithTextPages.isNotEmpty()) {
                AppDiagnosticLogger.warn(
                    TAG,
                    "Páginas con texto pero 0 conceptos en '${pdf.title}': ${gapReport.emptyWithTextPages.joinToString(", ")}"
                )
            }

            if (isPaused(pdfId)) {
                return@withContext ConceptMapRunResult(
                    outcome = ConceptMapRunOutcome.PAUSED,
                    completedSections = completedSections,
                    totalSections = totalSections,
                    noTextSections = noTextSections,
                    failedSections = failedSections,
                    conceptsCount = currentConceptsCount,
                    message = "Mapa pausado (${completedSections + noTextSections}/$totalSections secciones).",
                    emptyWithTextPages = gapReport.emptyWithTextPages,
                    filteredNoiseCount = runFilteredNoise
                )
            }

            return@withContext if (failedSections > 0) {
                ConceptMapRunResult(
                    outcome = ConceptMapRunOutcome.PARTIAL_WITH_ERRORS,
                    completedSections = completedSections,
                    totalSections = totalSections,
                    noTextSections = noTextSections,
                    failedSections = failedSections,
                    conceptsCount = currentConceptsCount,
                    message = "Mapa parcial: $completedSections/$totalSections secciones • $failedSections con error ($currentConceptsCount conceptos).",
                    emptyWithTextPages = gapReport.emptyWithTextPages,
                    filteredNoiseCount = runFilteredNoise
                )
            } else {
                val noTextNote = if (noTextSections > 0) " • $noTextSections sin texto" else ""
                val gapNote = if (gapReport.emptyWithTextPages.isNotEmpty()) {
                    " • Aviso: págs. sin conceptos: ${gapReport.emptyWithTextPages.take(5).joinToString(",")}"
                } else ""
                ConceptMapRunResult(
                    outcome = ConceptMapRunOutcome.COMPLETED,
                    completedSections = completedSections,
                    totalSections = totalSections,
                    noTextSections = noTextSections,
                    conceptsCount = currentConceptsCount,
                    message = "Mapa completo: $currentConceptsCount conceptos (págs. $startP–$endP$noTextNote)$gapNote.",
                    emptyWithTextPages = gapReport.emptyWithTextPages,
                    filteredNoiseCount = runFilteredNoise
                )
            }
        } catch (e: CancellationException) {
            clearProgress(pdfId)
            throw e
        } catch (e: Exception) {
            clearProgress(pdfId)
            AppDiagnosticLogger.error(TAG, "Error general en mapa de '${pdf.title}'", e)
            return@withContext ConceptMapRunResult(
                outcome = ConceptMapRunOutcome.ERROR,
                completedSections = completedSections,
                totalSections = totalSections,
                noTextSections = noTextSections,
                failedSections = failedSections,
                conceptsCount = currentConceptsCount,
                message = "Error generando mapa: ${aiService.toFriendlySpanishError(e)}"
            )
        }
    }

    /**
     * Regeneración segura por etapas (staged en filesDir).
     * NUNCA borra el mapa anterior ni la clase guiada hasta que la nueva extracción
     * termina con 0 secciones fallidas (o el usuario confirma explícitamente "Aplicar parcial").
     * Permite pausar y reanudar exactamente donde se quedó.
     */
    suspend fun regenerateConceptMapForPdf(
        pdfId: Long,
        isOnline: Boolean,
        onlyFailedSections: Boolean = false,
        resumeExistingStaging: Boolean = true,
        onProgress: suspend (ConceptMapProgress) -> Unit = {}
    ): ConceptMapRunResult = withContext(Dispatchers.IO) {
        val pdf = dao.getPdfById(pdfId)
            ?: return@withContext ConceptMapRunResult(
                outcome = ConceptMapRunOutcome.ERROR,
                completedSections = 0,
                totalSections = 0,
                message = "El PDF ya no existe en la bóveda."
            )

        clearPauseFlag(pdfId)

        if (!isOnline) {
            return@withContext ConceptMapRunResult(
                outcome = ConceptMapRunOutcome.OFFLINE,
                completedSections = 0,
                totalSections = 0,
                message = "Sin conexión a internet para regenerar el mapa de \"${pdf.title}\". Tu mapa anterior sigue intacto."
            )
        }

        val topicIds = dao.getTopicIdsForPdf(pdfId)
        val allTopics = dao.getAllTopicsOnce().associateBy { it.id }
        val topicNames = topicIds.mapNotNull { allTopics[it]?.name }

        val file = File(pdf.localFilePath)
        val fileSha256 = if (file.exists()) {
            PdfIndexHashCache.computeFileSha256(file)
        } else {
            "db_${pdf.id}_${pdf.fileSizeBytes}_${pdf.pageCount}"
        }

        val startP = pdf.rangeStartPage.coerceIn(1, pdf.pageCount.coerceAtLeast(1))
        val endP = pdf.rangeEndPage.coerceIn(startP, pdf.pageCount.coerceAtLeast(1))
        val pageSlices = extractPageSlices(pdf, file, startP, endP)
        val pageLengths = pageSlices.associate { it.pageNumber to it.text.length }
        val windows = buildAdaptivePageWindows(pageSlices, fileSha256)

        if (windows.isEmpty()) {
            return@withContext ConceptMapRunResult(
                outcome = ConceptMapRunOutcome.ERROR,
                completedSections = 0,
                totalSections = 0,
                message = "No hay páginas en el rango $startP–$endP de \"${pdf.title}\"."
            )
        }

        val existingPlan = if (resumeExistingStaging) regenerationStore.getPlan(pdfId) else null
        var plan: StagedConceptRegenPlan = if (
            existingPlan != null &&
            existingPlan.sections.size == windows.size &&
            existingPlan.sections.indices.all { idx ->
                existingPlan.sections[idx].startPage == windows[idx].startPage &&
                    existingPlan.sections[idx].endPage == windows[idx].endPage
            }
        ) {
            if (onlyFailedSections) {
                existingPlan.copy(
                    updatedAt = System.currentTimeMillis(),
                    sections = existingPlan.sections.map { sec ->
                        if (sec.status == SECTION_STATUS_FAILED) {
                            sec.copy(status = SECTION_STATUS_PENDING, lastErrorMessage = "")
                        } else sec
                    }
                )
            } else {
                existingPlan
            }
        } else {
            val now = System.currentTimeMillis()
            StagedConceptRegenPlan(
                pdfId = pdfId,
                fileSha256 = fileSha256,
                startedAt = now,
                updatedAt = now,
                sections = windows.map { win ->
                    StagedConceptSection(
                        sectionIndex = win.sectionIndex,
                        startPage = win.startPage,
                        endPage = win.endPage,
                        status = if (win.hasText) SECTION_STATUS_PENDING else SECTION_STATUS_NO_TEXT,
                        lastErrorMessage = when {
                            win.hasText -> ""
                            win.isImageOnlyOcr -> "Solo imagen sin texto legible (descrita por OCR)"
                            else -> "Sin texto embebido (página escaneada)"
                        }
                    )
                }
            )
        }
        regenerationStore.savePlan(plan)

        val windowByIndex = windows.associateBy { it.sectionIndex }
        val totalSections = plan.sections.size
        val targetIndices = plan.sections
            .filter { sec ->
                sec.status == SECTION_STATUS_PENDING ||
                    (onlyFailedSections && sec.status == SECTION_STATUS_FAILED)
            }
            .map { it.sectionIndex }

        if (targetIndices.isEmpty()) {
            val status = plan.toStatus()
            if (status.isReadyToCommit) {
                return@withContext commitStagedRegenerationLocked(pdf, plan, startP, endP)
            }
            return@withContext ConceptMapRunResult(
                outcome = ConceptMapRunOutcome.PARTIAL_WITH_ERRORS,
                completedSections = status.indexedSections,
                totalSections = totalSections,
                noTextSections = status.noTextSections,
                failedSections = status.failedSections,
                conceptsCount = status.stagedConceptsCount,
                message = "Borrador de regeneración pendiente: ${status.failedSections} secciones con error. El mapa anterior sigue activo."
            )
        }

        run {
            val st = plan.toStatus()
            val initProg = ConceptMapProgress(
                pdfId = pdfId,
                completedSections = st.doneSections,
                totalSections = totalSections,
                noTextSections = st.noTextSections,
                failedSections = st.failedSections,
                extractedConceptsCount = st.stagedConceptsCount,
                message = "Regenerando en borrador ${st.doneSections}/$totalSections (mapa anterior intacto)...",
                isRegeneration = true
            )
            updateProgress(pdfId, initProg)
            onProgress(initProg)
        }

        try {
            for (secIdx in targetIndices) {
                currentCoroutineContext().ensureActive()
                if (isPaused(pdfId)) {
                    clearProgress(pdfId)
                    val st = plan.toStatus()
                    return@withContext ConceptMapRunResult(
                        outcome = ConceptMapRunOutcome.PAUSED,
                        completedSections = st.indexedSections,
                        totalSections = totalSections,
                        noTextSections = st.noTextSections,
                        failedSections = st.failedSections,
                        conceptsCount = st.stagedConceptsCount,
                        message = "Regeneración pausada en ${st.doneSections}/$totalSections. Tu mapa anterior sigue activo."
                    )
                }

                val win = windowByIndex[secIdx]
                if (win == null || !win.hasText) {
                    val updatedList = plan.sections.map {
                        if (it.sectionIndex == secIdx) {
                            it.copy(
                                status = SECTION_STATUS_NO_TEXT,
                                lastErrorMessage = if (win?.isImageOnlyOcr == true) {
                                    "Solo imagen sin texto legible (descrita por OCR)"
                                } else {
                                    "Sin texto embebido (página escaneada)"
                                }
                            )
                        } else it
                    }
                    plan = plan.copy(updatedAt = System.currentTimeMillis(), sections = updatedList)
                    regenerationStore.savePlan(plan)
                    continue
                }

                val cachedDrafts = hashCache.getCachedSection(win.contentHash)
                var fromCache = false
                val extractResult = if (cachedDrafts != null) {
                    fromCache = true
                    val filtered = ConceptMapNoiseFilter.filterDrafts(pdf.title, cachedDrafts, pageLengths)
                    val samples = filtered.discarded.map {
                        "Pág. ${it.pages.joinToString(",")}: ${it.conceptName} (${it.reason})"
                    }
                    Result.success(
                        StagedConceptSection(
                            sectionIndex = secIdx,
                            startPage = win.startPage,
                            endPage = win.endPage,
                            status = SECTION_STATUS_INDEXED,
                            lastErrorMessage = "",
                            wasRepaired = false,
                            filteredNoiseCount = filtered.discarded.size,
                            discardedSamples = samples,
                            drafts = filtered.keptDrafts
                        )
                    )
                } else {
                    aiService.extractConceptMapSectionWithRetry(
                        pdfTitle = pdf.title,
                        sectionIndex = secIdx,
                        totalSections = totalSections,
                        startPage = win.startPage,
                        endPage = win.endPage,
                        sectionTextWithPageMarkers = win.combinedTextWithMarkers,
                        topicNames = topicNames,
                        pageTextLengths = pageLengths,
                        onRetryStatus = { _, _, waitMsg ->
                            val st = plan.toStatus()
                            val retryProg = ConceptMapProgress(
                                pdfId = pdfId,
                                completedSections = st.doneSections,
                                totalSections = totalSections,
                                noTextSections = st.noTextSections,
                                failedSections = st.failedSections,
                                extractedConceptsCount = st.stagedConceptsCount,
                                message = waitMsg,
                                isRetrying = true,
                                isRegeneration = true
                            )
                            updateProgress(pdfId, retryProg)
                            onProgress(retryProg)
                        }
                    ).map { aiRes ->
                        if (aiRes.concepts.isNotEmpty()) {
                            hashCache.putCachedSection(win.contentHash, aiRes.concepts)
                        }
                        StagedConceptSection(
                            sectionIndex = secIdx,
                            startPage = win.startPage,
                            endPage = win.endPage,
                            status = SECTION_STATUS_INDEXED,
                            lastErrorMessage = "",
                            wasRepaired = aiRes.wasJsonRepaired,
                            filteredNoiseCount = aiRes.filteredNoiseCount,
                            discardedSamples = aiRes.discardedSamples,
                            drafts = aiRes.concepts
                        )
                    }
                }

                if (extractResult.isSuccess) {
                    val completedSec = extractResult.getOrThrow()
                    val updatedList = plan.sections.map {
                        if (it.sectionIndex == secIdx) completedSec else it
                    }
                    plan = plan.copy(updatedAt = System.currentTimeMillis(), sections = updatedList)
                    regenerationStore.savePlan(plan)

                    val st = plan.toStatus()
                    val cacheTag = if (fromCache) " (caché)" else ""
                    val prog = ConceptMapProgress(
                        pdfId = pdfId,
                        completedSections = st.doneSections,
                        totalSections = totalSections,
                        noTextSections = st.noTextSections,
                        failedSections = st.failedSections,
                        extractedConceptsCount = st.stagedConceptsCount,
                        message = "Borrador págs. ${win.startPage}–${win.endPage}$cacheTag • ${st.stagedConceptsCount} conceptos (anterior intacto)",
                        isRegeneration = true
                    )
                    updateProgress(pdfId, prog)
                    onProgress(prog)
                } else {
                    val err = extractResult.exceptionOrNull() ?: IllegalStateException("Error extrayendo mapa")
                    if (err is DailyQuotaExhaustedException) {
                        clearProgress(pdfId)
                        val st = plan.toStatus()
                        return@withContext ConceptMapRunResult(
                            outcome = ConceptMapRunOutcome.DAILY_QUOTA_EXHAUSTED,
                            completedSections = st.indexedSections,
                            totalSections = totalSections,
                            noTextSections = st.noTextSections,
                            failedSections = st.failedSections,
                            conceptsCount = st.stagedConceptsCount,
                            message = "Cuota diaria agotada en regeneración (${st.doneSections}/$totalSections). Mapa anterior intacto; reanuda aprox. ${err.resetTimeLabel}.",
                            dailyResetAtMs = err.resetAtMs,
                            dailyResetLabel = err.resetTimeLabel
                        )
                    }

                    val friendly = aiService.toFriendlySpanishError(err)
                    AppDiagnosticLogger.error(
                        TAG,
                        "Regeneración sección ${secIdx + 1}/$totalSections (págs. ${win.startPage}-${win.endPage}) falló; el mapa anterior sigue intacto: $friendly",
                        err
                    )
                    val updatedList = plan.sections.map {
                        if (it.sectionIndex == secIdx) {
                            it.copy(status = SECTION_STATUS_FAILED, lastErrorMessage = friendly)
                        } else it
                    }
                    plan = plan.copy(updatedAt = System.currentTimeMillis(), sections = updatedList)
                    regenerationStore.savePlan(plan)
                }
            }

            clearProgress(pdfId)
            val finalStatus = plan.toStatus()
            if (isPaused(pdfId)) {
                return@withContext ConceptMapRunResult(
                    outcome = ConceptMapRunOutcome.PAUSED,
                    completedSections = finalStatus.indexedSections,
                    totalSections = totalSections,
                    noTextSections = finalStatus.noTextSections,
                    failedSections = finalStatus.failedSections,
                    conceptsCount = finalStatus.stagedConceptsCount,
                    message = "Regeneración pausada en ${finalStatus.doneSections}/$totalSections. Tu mapa anterior sigue activo."
                )
            }

            if (finalStatus.failedSections > 0) {
                return@withContext ConceptMapRunResult(
                    outcome = ConceptMapRunOutcome.PARTIAL_WITH_ERRORS,
                    completedSections = finalStatus.indexedSections,
                    totalSections = totalSections,
                    noTextSections = finalStatus.noTextSections,
                    failedSections = finalStatus.failedSections,
                    conceptsCount = finalStatus.stagedConceptsCount,
                    message = "Regeneración incompleta (${finalStatus.doneSections}/$totalSections • ${finalStatus.failedSections} con error). Se conservó el mapa anterior."
                )
            }

            return@withContext commitStagedRegenerationLocked(pdf, plan, startP, endP)
        } catch (e: CancellationException) {
            clearProgress(pdfId)
            throw e
        } catch (e: Exception) {
            clearProgress(pdfId)
            AppDiagnosticLogger.error(TAG, "Error general regenerando mapa de '${pdf.title}'; mapa anterior intacto", e)
            val st = plan.toStatus()
            return@withContext ConceptMapRunResult(
                outcome = ConceptMapRunOutcome.ERROR,
                completedSections = st.indexedSections,
                totalSections = totalSections,
                noTextSections = st.noTextSections,
                failedSections = st.failedSections,
                conceptsCount = st.stagedConceptsCount,
                message = "Error al regenerar (mapa anterior conservado): ${aiService.toFriendlySpanishError(e)}"
            )
        }
    }

    /**
     * Aplica un borrador de regeneración parcial SOLO cuando el usuario lo confirma explícitamente.
     */
    suspend fun applyPartialRegenerationForPdf(pdfId: Long): ConceptMapRunResult = withContext(Dispatchers.IO) {
        val pdf = dao.getPdfById(pdfId)
            ?: return@withContext ConceptMapRunResult(
                outcome = ConceptMapRunOutcome.ERROR,
                completedSections = 0,
                totalSections = 0,
                message = "El PDF ya no existe en la bóveda."
            )
        val plan = regenerationStore.getPlan(pdfId)
            ?: return@withContext ConceptMapRunResult(
                outcome = ConceptMapRunOutcome.ERROR,
                completedSections = 0,
                totalSections = 0,
                message = "No hay borrador de regeneración pendiente para \"${pdf.title}\"."
            )
        val startP = pdf.rangeStartPage.coerceIn(1, pdf.pageCount.coerceAtLeast(1))
        val endP = pdf.rangeEndPage.coerceIn(startP, pdf.pageCount.coerceAtLeast(1))
        commitStagedRegenerationLocked(pdf, plan, startP, endP)
    }

    private suspend fun commitStagedRegenerationLocked(
        pdf: PdfDocumentEntity,
        plan: StagedConceptRegenPlan,
        startP: Int,
        endP: Int
    ): ConceptMapRunResult {
        val existingConcepts = dao.getConceptsForPdfOnce(pdf.id)
        val existingProgress = dao.getGuidedClassProgress(pdf.id)
        val oldCoveredIds = existingProgress?.let {
            GuidedClassProgressStore.decodeLongSet(it.coveredConceptIdsJson)
        } ?: emptySet()

        val oldByNormName = existingConcepts.groupBy {
            ConceptMapNoiseFilter.normalizeForMatch(it.conceptName)
        }
        val matchedOldIds = HashSet<Long>()
        val preservedCoveredConceptKeys = HashSet<String>()
        val seenKeys = HashSet<String>()
        val newConcepts = mutableListOf<ConceptEntity>()
        val now = System.currentTimeMillis()

        plan.sections.sortedBy { it.sectionIndex }.forEach { sec ->
            sec.drafts.forEachIndexed { idx, draft ->
                val sortedPages = draft.pages
                    .map { it.coerceIn(sec.startPage, sec.endPage) }
                    .distinct()
                    .sorted()
                    .ifEmpty { listOf(sec.startPage) }

                val baseKey = "${draft.conceptKey.take(40)}_s${sec.sectionIndex}_$idx"
                var uniqueKey = baseKey
                var suffix = 2
                while (!seenKeys.add(uniqueKey)) {
                    uniqueKey = "${baseKey}_$suffix"
                    suffix++
                }

                val normName = ConceptMapNoiseFilter.normalizeForMatch(draft.conceptName)
                val matchedOld = oldByNormName[normName]
                    ?.filter { it.id !in matchedOldIds }
                    ?.minByOrNull { old ->
                        val oldPages = (old.startPage..old.endPage)
                        val overlaps = sortedPages.any { p -> p in oldPages }
                        if (overlaps) 0 else kotlin.math.abs(old.startPage - sortedPages.first()) + 1
                    }?.takeIf { candidate ->
                        val overlaps = sortedPages.any { p -> p in candidate.startPage..candidate.endPage }
                        val close = kotlin.math.abs(candidate.startPage - sortedPages.first()) <= 2
                        overlaps || close || (oldByNormName[normName]?.size == 1)
                    }

                if (matchedOld != null) {
                    matchedOldIds.add(matchedOld.id)
                    if (matchedOld.id in oldCoveredIds) {
                        preservedCoveredConceptKeys.add(uniqueKey)
                    }
                }

                newConcepts.add(
                    ConceptEntity(
                        pdfId = pdf.id,
                        conceptKey = uniqueKey,
                        pdfSha256 = plan.fileSha256,
                        conceptName = draft.conceptName,
                        conceptType = draft.conceptType,
                        startPage = sortedPages.first(),
                        endPage = sortedPages.last(),
                        pagesCsv = sortedPages.joinToString(", "),
                        sourceExcerpt = draft.sourceExcerpt,
                        importance = draft.importance,
                        relatedConceptKeysJson = JSONArray(draft.relatedConcepts).toString(),
                        masteryState = matchedOld?.masteryState ?: ConceptMasteryState.UNSEEN.id,
                        reviewCount = matchedOld?.reviewCount ?: 0,
                        lastReviewedAt = matchedOld?.lastReviewedAt ?: 0L,
                        createdAt = now
                    )
                )
            }
        }

        val newSectionEntities = plan.sections.sortedBy { it.sectionIndex }.map { sec ->
            PdfConceptSectionEntity(
                pdfId = pdf.id,
                sectionIndex = sec.sectionIndex,
                startPage = sec.startPage,
                endPage = sec.endPage,
                status = sec.status,
                lastErrorMessage = sec.lastErrorMessage,
                updatedAt = now
            )
        }

        val finalConcepts = dao.replaceConceptMapAndSyncClassForPdf(
            pdfId = pdf.id,
            newSections = newSectionEntities,
            newConcepts = newConcepts,
            preservedCoveredConceptKeys = preservedCoveredConceptKeys
        )

        classProgressStore.clearCachedPlan(pdf.id)
        val updatedDbProgress = dao.getGuidedClassProgress(pdf.id)
        val prefProgress = classProgressStore.getProgress(pdf.id)
        if (updatedDbProgress != null && prefProgress != null) {
            val remappedCoveredCount = GuidedClassProgressStore.decodeLongSet(updatedDbProgress.coveredConceptIdsJson).size
            classProgressStore.saveProgress(
                pdfId = pdf.id,
                topicId = prefProgress.topicId,
                stepIndex = updatedDbProgress.currentSectionIndex,
                totalSteps = updatedDbProgress.totalSections,
                completed = updatedDbProgress.completed,
                coveredConceptsCount = remappedCoveredCount,
                totalConceptsCount = finalConcepts.size,
                activeTutorId = prefProgress.activeTutorId
            )
        }

        val totalNoiseFiltered = plan.sections.sumOf { it.filteredNoiseCount }
        val totalRepaired = plan.sections.count { it.wasRepaired }
        val discardedSamples = plan.sections.flatMap { it.discardedSamples }.distinct()
        diagnosticsStore.setDiagnostics(
            pdfId = pdf.id,
            filteredNoiseCount = totalNoiseFiltered,
            discardedSamples = discardedSamples,
            repairedSectionsCount = totalRepaired
        )

        regenerationStore.clearPlan(pdf.id)

        val currentChunks = dao.getChunksForPdfOnce(pdf.id)
        val ocrRecords = pageOcrStore?.getEffectiveOcrRecordsForPdf(pdf.id, plan.fileSha256, currentChunks)
            ?: PdfOcrContentMerger.extractOcrRecordsFromChunks(currentChunks, plan.fileSha256)
        val imageOnlyPages = ocrRecords.values
            .filter { it.status == PageOcrStatus.IMAGE_ONLY_NO_TEXT }
            .map { it.pageNumber }
            .toSet()

        val gapReport = computePageCoverageGaps(startP, endP, finalConcepts, newSectionEntities, imageOnlyPages)
        if (gapReport.emptyWithTextPages.isNotEmpty()) {
            AppDiagnosticLogger.warn(
                TAG,
                "Regeneración de '${pdf.title}' dejó páginas con texto sin conceptos: ${gapReport.emptyWithTextPages.joinToString(", ")}"
            )
        }

        val status = plan.toStatus()
        val preservedCount = matchedOldIds.size
        val gapNote = if (gapReport.emptyWithTextPages.isNotEmpty()) {
            " • Aviso: ${gapReport.emptyWithTextPages.size} pág(s). sin conceptos"
        } else ""
        val noiseNote = if (totalNoiseFiltered > 0) " • $totalNoiseFiltered ruido filtrado" else ""

        return ConceptMapRunResult(
            outcome = if (status.failedSections > 0) ConceptMapRunOutcome.PARTIAL_WITH_ERRORS else ConceptMapRunOutcome.COMPLETED,
            completedSections = status.indexedSections,
            totalSections = status.totalSections,
            noTextSections = status.noTextSections,
            failedSections = status.failedSections,
            conceptsCount = finalConcepts.size,
            message = "Mapa reemplazado: ${finalConcepts.size} conceptos ($preservedCount dominios conservados$noiseNote$gapNote). La clase guiada de este PDF se actualizará al abrirla.",
            emptyWithTextPages = gapReport.emptyWithTextPages,
            filteredNoiseCount = totalNoiseFiltered
        )
    }

    private suspend fun extractPageSlices(
        pdf: PdfDocumentEntity,
        file: File,
        startP: Int,
        endP: Int
    ): List<PageTextSlice> {
        val chunks = dao.getChunksForPdfOnce(pdf.id)
        val fileSha256 = if (file.exists()) {
            PdfIndexHashCache.computeFileSha256(file)
        } else {
            "db_${pdf.id}_${pdf.fileSizeBytes}_${pdf.pageCount}"
        }
        val ocrRecords = pageOcrStore?.getEffectiveOcrRecordsForPdf(pdf.id, fileSha256, chunks)
            ?: PdfOcrContentMerger.extractOcrRecordsFromChunks(chunks, fileSha256)

        if (file.exists()) {
            ensurePdfBox()
            val fromFile = runCatching {
                PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
                    val maxP = doc.numberOfPages.coerceAtLeast(1)
                    val s = startP.coerceIn(1, maxP)
                    val e = endP.coerceIn(s, maxP)
                    val stripper = PDFTextStripper().apply { sortByPosition = true }
                    (s..e).map { pageNum ->
                        stripper.startPage = pageNum
                        stripper.endPage = pageNum
                        val cleaned = sanitizePdfText(runCatching { stripper.getText(doc) }.getOrDefault(""))
                        if (cleaned.length >= MIN_PAGE_TEXT_CHARS) {
                            PageTextSlice(pageNumber = pageNum, text = cleaned)
                        } else {
                            val ocr = ocrRecords[pageNum]
                            when {
                                ocr != null && ocr.status == PageOcrStatus.IMAGE_ONLY_NO_TEXT ->
                                    PageTextSlice(
                                        pageNumber = pageNum,
                                        text = "",
                                        isOcrSource = true,
                                        isImageOnlyNoText = true
                                    )
                                ocr != null && ocr.isReadableTextAvailable ->
                                    PageTextSlice(
                                        pageNumber = pageNum,
                                        text = ocr.toCombinedReadableText(),
                                        isOcrSource = true,
                                        isImageOnlyNoText = false
                                    )
                                else ->
                                    PageTextSlice(pageNumber = pageNum, text = cleaned)
                            }
                        }
                    }
                }
            }.getOrNull()
            if (!fromFile.isNullOrEmpty()) return fromFile
        }

        return splitChunksIntoPageSlices(chunks, startP, endP, ocrRecords)
    }

    private fun updateProgress(pdfId: Long, progress: ConceptMapProgress) {
        _activeProgress.value = _activeProgress.value + (pdfId to progress)
    }

    private fun clearProgress(pdfId: Long) {
        _activeProgress.value = _activeProgress.value - pdfId
    }

    companion object {
        const val SECTION_STATUS_PENDING = "PENDING"
        const val SECTION_STATUS_INDEXED = "INDEXED"
        const val SECTION_STATUS_NO_TEXT = "NO_TEXT"
        const val SECTION_STATUS_FAILED = "FAILED"

        private const val MIN_PAGE_TEXT_CHARS = 20
        private const val SINGLE_PAGE_DENSE_CHARS = 1600
        private const val TWO_PAGE_MAX_CHARS = 2400
        private const val THREE_PAGE_MAX_CHARS = 2000

        internal fun sanitizePdfText(raw: String): String =
            raw.filter { ch ->
                ch == '\n' || ch == '\r' || ch == '\t' || (ch.code >= 0x20 && !Character.isSurrogate(ch))
            }.trim()

        internal fun splitChunksIntoPageSlices(
            chunks: List<PdfChunkEntity>,
            startP: Int,
            endP: Int,
            ocrRecords: Map<Int, PageOcrRecord> = PdfOcrContentMerger.extractOcrRecordsFromChunks(chunks)
        ): List<PageTextSlice> {
            val out = mutableListOf<PageTextSlice>()
            for (p in startP..endP) {
                val ocr = ocrRecords[p]
                if (ocr != null) {
                    if (ocr.status == PageOcrStatus.IMAGE_ONLY_NO_TEXT) {
                        out.add(PageTextSlice(p, "", isOcrSource = true, isImageOnlyNoText = true))
                    } else {
                        out.add(
                            PageTextSlice(
                                pageNumber = p,
                                text = ocr.toCombinedReadableText(),
                                isOcrSource = true,
                                isImageOnlyNoText = false
                            )
                        )
                    }
                    continue
                }
                val matching = chunks.firstOrNull { p in it.startPage..it.endPage }
                if (matching == null) {
                    out.add(PageTextSlice(p, ""))
                    continue
                }
                val clean = sanitizePdfText(
                    PdfOcrContentMerger.stripPlaceholders(
                        PdfOcrContentMerger.stripAllOcrBlocks(matching.contentText)
                    )
                )
                if (clean.isBlank()) {
                    out.add(PageTextSlice(p, ""))
                    continue
                }
                val span = (matching.endPage - matching.startPage + 1).coerceAtLeast(1)
                if (span == 1) {
                    out.add(PageTextSlice(p, clean))
                } else {
                    val idx = (p - matching.startPage).coerceIn(0, span - 1)
                    val sliceLen = (clean.length + span - 1) / span
                    val from = (idx * sliceLen).coerceAtMost(clean.length)
                    val to = ((idx + 1) * sliceLen).coerceAtMost(clean.length)
                    out.add(PageTextSlice(p, clean.substring(from, to).trim()))
                }
            }
            return out
        }

        fun computePageCoverageGaps(
            startPage: Int,
            endPage: Int,
            concepts: List<ConceptEntity>,
            sections: List<PdfConceptSectionEntity>,
            imageOnlyPages: Set<Int> = emptySet()
        ): ConceptMapPageCoverageReport {
            val safeStart = startPage.coerceAtLeast(1)
            val safeEnd = endPage.coerceAtLeast(safeStart)
            val coveredPages = HashSet<Int>()
            concepts.forEach { c ->
                val parsedPages = c.pagesCsv
                    .split(',')
                    .mapNotNull { it.trim().toIntOrNull() }
                if (parsedPages.isNotEmpty()) {
                    parsedPages.forEach { p -> if (p in safeStart..safeEnd) coveredPages.add(p) }
                } else {
                    for (p in c.startPage..c.endPage) {
                        if (p in safeStart..safeEnd) coveredPages.add(p)
                    }
                }
            }

            val noTextSet = HashSet<Int>()
            val failedSet = HashSet<Int>()
            sections.forEach { sec ->
                when (sec.status) {
                    SECTION_STATUS_NO_TEXT -> for (p in sec.startPage..sec.endPage) noTextSet.add(p)
                    SECTION_STATUS_FAILED -> for (p in sec.startPage..sec.endPage) failedSet.add(p)
                }
            }

            val noTextPages = mutableListOf<Int>()
            val imageOnlyOcrPages = mutableListOf<Int>()
            val failedPages = mutableListOf<Int>()
            val emptyWithTextPages = mutableListOf<Int>()

            for (p in safeStart..safeEnd) {
                if (p in coveredPages) continue
                when {
                    p in imageOnlyPages -> imageOnlyOcrPages.add(p)
                    p in noTextSet -> noTextPages.add(p)
                    p in failedSet -> failedPages.add(p)
                    else -> emptyWithTextPages.add(p)
                }
            }

            return ConceptMapPageCoverageReport(
                startPage = safeStart,
                endPage = safeEnd,
                noTextPages = noTextPages,
                imageOnlyOcrPages = imageOnlyOcrPages,
                failedPages = failedPages,
                emptyWithTextPages = emptyWithTextPages,
                coveredPagesCount = coveredPages.size
            )
        }

        /**
         * Ventanas adaptativas de 1 a 2 páginas para textos densos/diapositivas médicas
         * y hasta 3 páginas únicamente cuando el texto acumulado es muy breve (<= 2,000 chars).
         * Agrupa páginas escaneadas consecutivas en ventanas NO_TEXT sin renderizar bitmaps.
         */
        internal fun buildAdaptivePageWindows(
            pages: List<PageTextSlice>,
            fileSha256: String
        ): List<AdaptiveConceptWindow> {
            if (pages.isEmpty()) return emptyList()
            val windows = mutableListOf<AdaptiveConceptWindow>()
            var idx = 0
            var sectionIdx = 0

            while (idx < pages.size) {
                val first = pages[idx]
                val firstHasText = !first.isImageOnlyNoText &&
                    first.text.length >= MIN_PAGE_TEXT_CHARS &&
                    !(first.text.startsWith("[Páginas ") && first.text.length < 140)

                if (!firstHasText) {
                    var endIdx = idx
                    val groupImageOnly = first.isImageOnlyNoText
                    while (endIdx + 1 < pages.size && (endIdx - idx + 1) < 3) {
                        val next = pages[endIdx + 1]
                        val nextHasText = !next.isImageOnlyNoText &&
                            next.text.length >= MIN_PAGE_TEXT_CHARS &&
                            !(next.text.startsWith("[Páginas ") && next.text.length < 140)
                        if (nextHasText || next.isImageOnlyNoText != groupImageOnly) break
                        endIdx++
                    }
                    val startPage = pages[idx].pageNumber
                    val endPage = pages[endIdx].pageNumber
                    windows.add(
                        AdaptiveConceptWindow(
                            sectionIndex = sectionIdx++,
                            startPage = startPage,
                            endPage = endPage,
                            hasText = false,
                            combinedTextWithMarkers = "",
                            contentHash = ConceptMapHashCache.computeSectionHash(fileSha256, startPage, endPage, ""),
                            isImageOnlyOcr = groupImageOnly
                        )
                    )
                    idx = endIdx + 1
                    continue
                }

                var endIdx = idx
                var accumulatedChars = first.text.length

                if (accumulatedChars <= SINGLE_PAGE_DENSE_CHARS && idx + 1 < pages.size) {
                    val second = pages[idx + 1]
                    val secondHasText = !second.isImageOnlyNoText &&
                        second.text.length >= MIN_PAGE_TEXT_CHARS &&
                        !(second.text.startsWith("[Páginas ") && second.text.length < 140)
                    if (secondHasText && (accumulatedChars + second.text.length) <= TWO_PAGE_MAX_CHARS) {
                        endIdx = idx + 1
                        accumulatedChars += second.text.length
                        if (idx + 2 < pages.size) {
                            val third = pages[idx + 2]
                            val thirdHasText = !third.isImageOnlyNoText &&
                                third.text.length >= MIN_PAGE_TEXT_CHARS &&
                                !(third.text.startsWith("[Páginas ") && third.text.length < 140)
                            if (thirdHasText && (accumulatedChars + third.text.length) <= THREE_PAGE_MAX_CHARS) {
                                endIdx = idx + 2
                            }
                        }
                    }
                }

                val sliceGroup = pages.subList(idx, endIdx + 1)
                val startPage = sliceGroup.first().pageNumber
                val endPage = sliceGroup.last().pageNumber
                val markedText = sliceGroup.joinToString("\n\n") { slice ->
                    val ocrBadge = if (slice.isOcrSource) " (OCR)" else ""
                    "[PÁGINA ${slice.pageNumber}$ocrBadge]\n${slice.text}"
                }

                windows.add(
                    AdaptiveConceptWindow(
                        sectionIndex = sectionIdx++,
                        startPage = startPage,
                        endPage = endPage,
                        hasText = true,
                        combinedTextWithMarkers = markedText,
                        contentHash = ConceptMapHashCache.computeSectionHash(fileSha256, startPage, endPage, markedText),
                        isImageOnlyOcr = false,
                        containsOcrPages = sliceGroup.any { it.isOcrSource }
                    )
                )
                idx = endIdx + 1
            }

            return windows
        }
    }
}
