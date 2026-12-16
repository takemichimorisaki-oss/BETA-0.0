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
    val text: String
)

data class AdaptiveConceptWindow(
    val sectionIndex: Int,
    val startPage: Int,
    val endPage: Int,
    val hasText: Boolean,
    val combinedTextWithMarkers: String,
    val contentHash: String
)

data class ConceptMapProgress(
    val pdfId: Long,
    val completedSections: Int,
    val totalSections: Int,
    val noTextSections: Int,
    val failedSections: Int,
    val extractedConceptsCount: Int,
    val message: String,
    val isRetrying: Boolean = false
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
    val dailyResetLabel: String = ""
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

class ConceptMapHashCache(context: Context) {

    private val cacheFile = File(context.applicationContext.filesDir, "concept_map_hash_cache_v1.json")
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
                put("version", 1)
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
            val payload = "cmap|$fileSha256|$startPage-$endPage|$norm"
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(payload.toByteArray(Charsets.UTF_8))
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}

class ConceptMapGenerator(
    private val context: Context,
    private val dao: SenseiDao,
    private val aiService: SenseiAiService
) {
    private val hashCache: ConceptMapHashCache by lazy { ConceptMapHashCache(context.applicationContext) }
    private val pausedPdfIds = ConcurrentHashMap.newKeySet<Long>()

    private val _activeProgress = MutableStateFlow<Map<Long, ConceptMapProgress>>(emptyMap())
    val activeProgress: StateFlow<Map<Long, ConceptMapProgress>> = _activeProgress.asStateFlow()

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

    private fun ensurePdfBox() {
        if (!pdfBoxReady) {
            runCatching {
                PDFBoxResourceLoader.init(context.applicationContext)
                pdfBoxReady = true
            }
        }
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
                    lastErrorMessage = "Sin texto embebido (página escaneada)"
                )
                prev != null && prev.startPage == win.startPage && prev.endPage == win.endPage -> prev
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

        val pendingSections = currentSections.filter { sec ->
            when (sec.status) {
                SECTION_STATUS_PENDING -> true
                SECTION_STATUS_FAILED -> includeFailedSections || onlyFailedSections
                else -> false
            }
        }

        if (pendingSections.isEmpty()) {
            clearProgress(pdfId)
            return@withContext when {
                noTextSections == totalSections -> {
                    val msg = "\"${pdf.title}\" tiene todas sus secciones marcadas sin texto embebido."
                    ConceptMapRunResult(
                        outcome = ConceptMapRunOutcome.NO_TEXT_ONLY,
                        completedSections = 0,
                        totalSections = totalSections,
                        noTextSections = noTextSections,
                        conceptsCount = currentConceptsCount,
                        message = msg
                    )
                }
                failedSections > 0 -> {
                    val msg = "Mapa parcial: $completedSections/$totalSections secciones • $failedSections con error."
                    ConceptMapRunResult(
                        outcome = ConceptMapRunOutcome.PARTIAL_WITH_ERRORS,
                        completedSections = completedSections,
                        totalSections = totalSections,
                        noTextSections = noTextSections,
                        failedSections = failedSections,
                        conceptsCount = currentConceptsCount,
                        message = msg
                    )
                }
                else -> {
                    val msg = "Mapa completo ($totalSections/$totalSections secciones • $currentConceptsCount conceptos)."
                    ConceptMapRunResult(
                        outcome = ConceptMapRunOutcome.COMPLETED,
                        completedSections = completedSections,
                        totalSections = totalSections,
                        noTextSections = noTextSections,
                        conceptsCount = currentConceptsCount,
                        message = msg
                    )
                }
            }
        }

        val startProgress = ConceptMapProgress(
            pdfId = pdfId,
            completedSections = completedSections + noTextSections,
            totalSections = totalSections,
            noTextSections = noTextSections,
            failedSections = failedSections,
            extractedConceptsCount = currentConceptsCount,
            message = "Mapa de conceptos: $completedSections/$totalSections secciones (${currentConceptsCount} conceptos)..."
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
                            lastErrorMessage = "Sin texto embebido (página escaneada)",
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    noTextSections++
                    continue
                }

                val cachedDrafts = hashCache.getCachedSection(win.contentHash)
                val draftsResult = if (cachedDrafts != null) {
                    Result.success(cachedDrafts)
                } else {
                    aiService.extractConceptMapSectionWithRetry(
                        pdfTitle = pdf.title,
                        sectionIndex = sec.sectionIndex,
                        totalSections = totalSections,
                        startPage = win.startPage,
                        endPage = win.endPage,
                        sectionTextWithPageMarkers = win.combinedTextWithMarkers,
                        topicNames = topicNames,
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
                        if (res.concepts.isNotEmpty()) {
                            hashCache.putCachedSection(win.contentHash, res.concepts)
                        }
                        res.concepts
                    }
                }

                if (draftsResult.isSuccess) {
                    val drafts = draftsResult.getOrThrow()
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

                    val cacheTag = if (cachedDrafts != null) " (caché)" else ""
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
                    val err = draftsResult.exceptionOrNull() ?: IllegalStateException("Error extrayendo mapa")
                    if (err is DailyQuotaExhaustedException) {
                        clearProgress(pdfId)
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
            currentConceptsCount = dao.getConceptsForPdfOnce(pdfId).size
            if (isPaused(pdfId)) {
                return@withContext ConceptMapRunResult(
                    outcome = ConceptMapRunOutcome.PAUSED,
                    completedSections = completedSections,
                    totalSections = totalSections,
                    noTextSections = noTextSections,
                    failedSections = failedSections,
                    conceptsCount = currentConceptsCount,
                    message = "Mapa pausado (${completedSections + noTextSections}/$totalSections secciones)."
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
                    message = "Mapa parcial: $completedSections/$totalSections secciones • $failedSections con error ($currentConceptsCount conceptos)."
                )
            } else {
                val noTextNote = if (noTextSections > 0) " • $noTextSections sin texto" else ""
                ConceptMapRunResult(
                    outcome = ConceptMapRunOutcome.COMPLETED,
                    completedSections = completedSections,
                    totalSections = totalSections,
                    noTextSections = noTextSections,
                    conceptsCount = currentConceptsCount,
                    message = "Mapa completo: $currentConceptsCount conceptos (págs. $startP–$endP$noTextNote)."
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

    private suspend fun extractPageSlices(
        pdf: PdfDocumentEntity,
        file: File,
        startP: Int,
        endP: Int
    ): List<PageTextSlice> {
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
                        PageTextSlice(pageNumber = pageNum, text = cleaned)
                    }
                }
            }.getOrNull()
            if (!fromFile.isNullOrEmpty()) return fromFile
        }

        // Fallback using existing Room chunks (when binary PDF binary is absent or in unit tests)
        val chunks = dao.getChunksForPdfOnce(pdf.id)
        return splitChunksIntoPageSlices(chunks, startP, endP)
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

        private const val MIN_PAGE_TEXT_CHARS = 40
        private const val SINGLE_PAGE_DENSE_CHARS = 2800
        private const val TWO_PAGE_MAX_CHARS = 4600
        private const val THREE_PAGE_MAX_CHARS = 4200

        internal fun sanitizePdfText(raw: String): String =
            raw.filter { ch ->
                ch == '\n' || ch == '\r' || ch == '\t' || (ch.code >= 0x20 && !Character.isSurrogate(ch))
            }.trim()

        internal fun splitChunksIntoPageSlices(
            chunks: List<PdfChunkEntity>,
            startP: Int,
            endP: Int
        ): List<PageTextSlice> {
            val out = mutableListOf<PageTextSlice>()
            for (p in startP..endP) {
                val matching = chunks.firstOrNull { p in it.startPage..it.endPage }
                if (matching == null) {
                    out.add(PageTextSlice(p, ""))
                    continue
                }
                val clean = sanitizePdfText(matching.contentText)
                if (clean.startsWith("[Páginas ") && clean.length < 140) {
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

        /**
         * Adaptive 1-3 page windowing:
         * - Groups up to 3 consecutive pages when text is short/medium (<= 4,200 chars) to minimize API calls.
         * - Uses 2 pages when medium-dense (<= 4,600 chars) or 1 page when a single page is very dense (> 2,800 chars).
         * - Groups consecutive no-text (scanned) pages into NO_TEXT windows without rendering bitmaps.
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
                val firstHasText = first.text.length >= MIN_PAGE_TEXT_CHARS &&
                    !(first.text.startsWith("[Páginas ") && first.text.length < 140)

                if (!firstHasText) {
                    var endIdx = idx
                    while (endIdx + 1 < pages.size && (endIdx - idx + 1) < 3) {
                        val next = pages[endIdx + 1]
                        val nextHasText = next.text.length >= MIN_PAGE_TEXT_CHARS &&
                            !(next.text.startsWith("[Páginas ") && next.text.length < 140)
                        if (nextHasText) break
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
                            contentHash = ConceptMapHashCache.computeSectionHash(fileSha256, startPage, endPage, "")
                        )
                    )
                    idx = endIdx + 1
                    continue
                }

                // Page has text: default 3-page window for short text; shrink to 2 or 1 only when dense
                var endIdx = idx
                var accumulatedChars = first.text.length

                if (accumulatedChars <= SINGLE_PAGE_DENSE_CHARS && idx + 1 < pages.size) {
                    val second = pages[idx + 1]
                    val secondHasText = second.text.length >= MIN_PAGE_TEXT_CHARS &&
                        !(second.text.startsWith("[Páginas ") && second.text.length < 140)
                    if (secondHasText && (accumulatedChars + second.text.length) <= TWO_PAGE_MAX_CHARS) {
                        endIdx = idx + 1
                        accumulatedChars += second.text.length
                        if (idx + 2 < pages.size) {
                            val third = pages[idx + 2]
                            val thirdHasText = third.text.length >= MIN_PAGE_TEXT_CHARS &&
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
                    "[PÁGINA ${slice.pageNumber}]\n${slice.text}"
                }

                windows.add(
                    AdaptiveConceptWindow(
                        sectionIndex = sectionIdx++,
                        startPage = startPage,
                        endPage = endPage,
                        hasText = true,
                        combinedTextWithMarkers = markedText,
                        contentHash = ConceptMapHashCache.computeSectionHash(fileSha256, startPage, endPage, markedText)
                    )
                )
                idx = endIdx + 1
            }

            return windows
        }
    }
}
