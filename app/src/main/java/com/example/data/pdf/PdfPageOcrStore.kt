package com.example.data.pdf

import android.content.Context
import com.example.data.local.PdfChunkEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class PageOcrStatus(val id: String) {
    COMPLETED("COMPLETED"),
    IMAGE_ONLY_NO_TEXT("IMAGE_ONLY_NO_TEXT"),
    FAILED("FAILED");

    companion object {
        fun fromId(raw: String): PageOcrStatus =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: COMPLETED
    }
}

data class PageOcrRecord(
    val fileSha256: String,
    val pageNumber: Int,
    val status: PageOcrStatus,
    val transcribedText: String = "",
    val visualDescription: String = "",
    val illegibilityNotes: String = "",
    val errorMessage: String = "",
    val updatedAt: Long = System.currentTimeMillis()
) {
    val isReadableTextAvailable: Boolean
        get() = status == PageOcrStatus.COMPLETED && toCombinedReadableText().isNotBlank()

    fun toCombinedReadableText(): String = buildString {
        if (transcribedText.isNotBlank()) {
            append(transcribedText.trim())
        }
        if (visualDescription.isNotBlank()) {
            if (isNotEmpty()) append("\n")
            append("Descripción visual (OCR): ${visualDescription.trim()}")
        }
        if (illegibilityNotes.isNotBlank()) {
            if (isNotEmpty()) append("\n")
            append("Notas [ilegible]: ${illegibilityNotes.trim()}")
        }
    }.trim()

    fun toChunkBlock(): String = PdfOcrContentMerger.formatPageBlock(
        pageNumber = pageNumber,
        isImageOnly = status == PageOcrStatus.IMAGE_ONLY_NO_TEXT,
        transcribedText = transcribedText,
        visualDescription = visualDescription,
        illegibilityNotes = illegibilityNotes
    )
}

data class PdfOcrPdfStatusSnapshot(
    val pdfId: Long,
    val fileSha256: String = "",
    val noTextPages: List<Int> = emptyList(),
    val completedOcrPages: Set<Int> = emptySet(),
    val imageOnlyOcrPages: Set<Int> = emptySet(),
    val failedOcrPages: Map<Int, String> = emptyMap(),
    val pendingOcrPages: List<Int> = emptyList()
) {
    val allHandledOcrPages: Set<Int>
        get() = completedOcrPages + imageOnlyOcrPages

    val hasNoTextPages: Boolean
        get() = noTextPages.isNotEmpty()

    val hasPendingOcrPages: Boolean
        get() = pendingOcrPages.isNotEmpty()
}

data class PdfOcrRunProgress(
    val pdfId: Long,
    val processedPages: Int,
    val totalTargetPages: Int,
    val failedPages: Int,
    val currentPage: Int,
    val message: String,
    val isRetrying: Boolean = false
)

data class PdfOcrCostEstimate(
    val pdfId: Long,
    val pdfTitle: String,
    val totalNoTextPages: Int,
    val alreadyReadPages: Int,
    val pendingOcrApiCalls: Int,
    val failedRetryCalls: Int,
    val estimatedMapCallsAfterOcr: Int,
    val hasExistingConceptMap: Boolean
) {
    val totalEstimatedCalls: Int
        get() = pendingOcrApiCalls + estimatedMapCallsAfterOcr
}

object PdfOcrContentMerger {

    private val PLACEHOLDER_LINE_REGEX = Regex(
        """\[Páginas\s+\d+\s*[–-]\s*\d+\s+(?:con contenido visual o escaneado\.[^\]\r\n]*|disponibles localmente\.)\]"""
    )

    private val OCR_BLOCK_REGEX = Regex(
        """\[OCR Pág\.\s*(\d+)(\s*-\s*SOLO IMAGEN)?\]\s*\r?\n(.*?)\r?\n\[/OCR Pág\.\s*\1\]""",
        setOf(RegexOption.DOT_MATCHES_ALL)
    )

    private val LEGACY_OCR_LINE_REGEX = Regex("""\[OCR Pág\.\s*(\d+)(\s*-\s*SOLO IMAGEN)?\]""")

    fun formatPageBlock(
        pageNumber: Int,
        isImageOnly: Boolean,
        transcribedText: String,
        visualDescription: String = "",
        illegibilityNotes: String = ""
    ): String {
        val cleanText = transcribedText.trim()
        val cleanVisual = visualDescription.trim()
        val cleanIllegible = illegibilityNotes.trim()
        return if (isImageOnly) {
            buildString {
                appendLine("[OCR Pág. $pageNumber - SOLO IMAGEN]")
                appendLine(
                    "Descripción visual: ${cleanVisual.ifBlank { "Imagen clínica, radiografía o ilustración sin texto estudiable legible." }}"
                )
                append("[/OCR Pág. $pageNumber]")
            }
        } else {
            buildString {
                appendLine("[OCR Pág. $pageNumber]")
                if (cleanText.isNotBlank()) {
                    appendLine(cleanText)
                }
                if (cleanVisual.isNotBlank()) {
                    appendLine("Descripción visual: $cleanVisual")
                }
                if (cleanIllegible.isNotBlank()) {
                    appendLine("Zonas [ilegible]: $cleanIllegible")
                }
                append("[/OCR Pág. $pageNumber]")
            }
        }
    }

    fun isPlaceholderOnlyText(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return true
        return PLACEHOLDER_LINE_REGEX.replace(trimmed, "").isBlank()
    }

    fun stripPlaceholders(text: String): String {
        return PLACEHOLDER_LINE_REGEX.replace(text, "")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    fun extractOcrBlocksByPage(contentText: String): Map<Int, String> {
        if (contentText.isBlank()) return emptyMap()
        val result = sortedMapOf<Int, String>()
        OCR_BLOCK_REGEX.findAll(contentText).forEach { match ->
            val page = match.groupValues[1].toIntOrNull() ?: return@forEach
            result[page] = match.value.trim()
        }
        return result
    }

    fun extractOcrRecordsFromChunks(
        chunks: List<PdfChunkEntity>,
        fileSha256: String = ""
    ): Map<Int, PageOcrRecord> {
        val out = sortedMapOf<Int, PageOcrRecord>()
        chunks.forEach { chunk ->
            OCR_BLOCK_REGEX.findAll(chunk.contentText).forEach { match ->
                val page = match.groupValues[1].toIntOrNull() ?: return@forEach
                val isImageOnly = match.groupValues[2].isNotBlank()
                val body = match.groupValues[3].trim()
                val lines = body.lines()
                var visual = ""
                var illegible = ""
                val textLines = mutableListOf<String>()
                lines.forEach { rawLine ->
                    val line = rawLine.trim()
                    when {
                        line.startsWith("Descripción visual:", ignoreCase = true) -> {
                            visual = line.substringAfter(":").trim()
                        }
                        line.startsWith("Zonas [ilegible]:", ignoreCase = true) -> {
                            illegible = line.substringAfter(":").trim()
                        }
                        line.isNotBlank() -> textLines.add(rawLine.trimEnd())
                    }
                }
                out[page] = PageOcrRecord(
                    fileSha256 = fileSha256,
                    pageNumber = page,
                    status = if (isImageOnly) PageOcrStatus.IMAGE_ONLY_NO_TEXT else PageOcrStatus.COMPLETED,
                    transcribedText = if (isImageOnly) "" else textLines.joinToString("\n").trim(),
                    visualDescription = visual,
                    illegibilityNotes = illegible
                )
            }
        }
        return out
    }

    fun stripAllOcrBlocks(contentText: String): String {
        if (contentText.isBlank()) return ""
        return OCR_BLOCK_REGEX.replace(contentText, "")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    /**
     * Fusiona de forma 100% idempotente el texto base embebido del lote y los bloques OCR por página.
     * - Si se llama varias veces para las mismas páginas, reemplaza únicamente el bloque de esa página
     *   sin duplicarlo y sin alterar el texto embebido de las páginas hermanas.
     * - Elimina los placeholders "[Páginas X-Y con contenido visual...]" en cuanto existe texto real u OCR.
     */
    fun mergeChunkContent(
        existingContent: String,
        newBaseEmbeddedText: String? = null,
        updatedOcrBlocks: Map<Int, String> = emptyMap(),
        fallbackPlaceholder: String = ""
    ): String {
        val existingBase = stripPlaceholders(stripAllOcrBlocks(existingContent))
        val explicitBase = newBaseEmbeddedText
            ?.let { stripPlaceholders(stripAllOcrBlocks(it)) }
            .orEmpty()
        val finalBase = when {
            explicitBase.isNotBlank() -> explicitBase
            existingBase.isNotBlank() -> existingBase
            else -> ""
        }

        val mergedOcr = sortedMapOf<Int, String>()
        mergedOcr.putAll(extractOcrBlocksByPage(existingContent))
        if (newBaseEmbeddedText != null) {
            extractOcrBlocksByPage(newBaseEmbeddedText).forEach { (p, blk) ->
                mergedOcr.putIfAbsent(p, blk)
            }
        }
        updatedOcrBlocks.forEach { (page, block) ->
            if (page > 0 && block.isNotBlank()) {
                mergedOcr[page] = block.trim()
            }
        }

        val parts = mutableListOf<String>()
        if (finalBase.isNotBlank()) parts.add(finalBase)
        mergedOcr.values.forEach { blk ->
            if (blk.isNotBlank()) parts.add(blk)
        }
        val combined = parts.joinToString("\n\n").trim()
        return combined.ifBlank { fallbackPlaceholder }
    }

    fun chunkContainsOcr(contentText: String): Boolean {
        return LEGACY_OCR_LINE_REGEX.containsMatchIn(contentText)
    }

    fun extractOcrPagesInText(contentText: String): Set<Int> {
        if (contentText.isBlank()) return emptySet()
        return LEGACY_OCR_LINE_REGEX.findAll(contentText)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .toSet()
    }

    /**
     * Devuelve el texto estudiable para generar preguntas locales de OCR,
     * excluyendo páginas marcadas como "SOLO IMAGEN" para no inventar preguntas ni conceptos.
     */
    fun extractReadableTextFromOcrBlocksOnly(contentText: String): String {
        if (contentText.isBlank()) return ""
        return OCR_BLOCK_REGEX.findAll(contentText)
            .filter { it.groupValues[2].isBlank() } // excluir - SOLO IMAGEN
            .mapNotNull { match ->
                val p = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                val body = match.groupValues[3]
                    .lines()
                    .filterNot { it.trim().startsWith("Zonas [ilegible]:", ignoreCase = true) }
                    .joinToString("\n")
                    .trim()
                if (body.isBlank()) null else "Página $p (OCR): $body"
            }
            .joinToString("\n\n")
            .trim()
    }
}

class PdfPageOcrStore(context: Context) {

    private data class CachedNoTextScan(
        val fileSha256: String,
        val rangeStartPage: Int,
        val rangeEndPage: Int,
        val noTextPages: List<Int>
    )

    private val cacheFile = File(context.applicationContext.filesDir, "pdf_ocr_cache_v1.json")
    private val lock = Any()
    private val recordsByKey = LinkedHashMap<String, PageOcrRecord>()
    private val failedPagesByPdf = LinkedHashMap<Long, MutableMap<Int, String>>()
    private val noTextScanByPdf = LinkedHashMap<Long, CachedNoTextScan>()
    private val chunkOcrPagesByPdf = LinkedHashMap<Long, Map<Int, PageOcrRecord>>()

    private val _statusSnapshotsByPdf = MutableStateFlow<Map<Long, PdfOcrPdfStatusSnapshot>>(emptyMap())
    val statusSnapshotsByPdf: StateFlow<Map<Long, PdfOcrPdfStatusSnapshot>> = _statusSnapshotsByPdf.asStateFlow()

    init {
        loadFromDisk()
    }

    fun getCachedPage(fileSha256: String, pageNumber: Int): PageOcrRecord? {
        if (fileSha256.isBlank() || pageNumber <= 0) return null
        return synchronized(lock) {
            recordsByKey[cacheKey(fileSha256, pageNumber)]
                ?.takeIf { it.status == PageOcrStatus.COMPLETED || it.status == PageOcrStatus.IMAGE_ONLY_NO_TEXT }
        }
    }

    fun getCachedPagesForSha(fileSha256: String): Map<Int, PageOcrRecord> {
        if (fileSha256.isBlank()) return emptyMap()
        return synchronized(lock) {
            recordsByKey.values
                .filter {
                    it.fileSha256 == fileSha256 &&
                        (it.status == PageOcrStatus.COMPLETED || it.status == PageOcrStatus.IMAGE_ONLY_NO_TEXT)
                }
                .associateBy { it.pageNumber }
        }
    }

    /**
     * La fuente de verdad es `pdf_chunks.contentText`. Si el caché en filesDir faltaba o se borró
     * (por ejemplo, tras restaurar un respaldo), reconstruye los registros OCR desde las marcas
     * `[OCR Pág. N]` presentes en `chunks`.
     */
    fun getEffectiveOcrRecordsForPdf(
        pdfId: Long,
        fileSha256: String,
        chunks: List<PdfChunkEntity>
    ): Map<Int, PageOcrRecord> {
        val fromChunks = PdfOcrContentMerger.extractOcrRecordsFromChunks(chunks, fileSha256)
        return synchronized(lock) {
            chunkOcrPagesByPdf[pdfId] = fromChunks
            if (fileSha256.isNotBlank() && fromChunks.isNotEmpty()) {
                var addedToCache = false
                fromChunks.forEach { (page, rec) ->
                    val k = cacheKey(fileSha256, page)
                    if (!recordsByKey.containsKey(k)) {
                        recordsByKey[k] = rec
                        addedToCache = true
                    }
                }
                if (addedToCache) {
                    trimCacheIfNeededLocked()
                    persistLocked()
                }
            }
            val combined = sortedMapOf<Int, PageOcrRecord>()
            if (fileSha256.isNotBlank()) {
                recordsByKey.values
                    .filter {
                        it.fileSha256 == fileSha256 &&
                            (it.status == PageOcrStatus.COMPLETED || it.status == PageOcrStatus.IMAGE_ONLY_NO_TEXT)
                    }
                    .forEach { combined[it.pageNumber] = it }
            }
            // contentText tiene prioridad como fuente de verdad
            combined.putAll(fromChunks)
            publishPdfSnapshotLocked(pdfId)
            combined
        }
    }

    fun syncNoTextScanAndChunks(
        pdfId: Long,
        fileSha256: String,
        rangeStartPage: Int,
        rangeEndPage: Int,
        noTextPages: List<Int>,
        chunks: List<PdfChunkEntity>
    ): PdfOcrPdfStatusSnapshot {
        val fromChunks = PdfOcrContentMerger.extractOcrRecordsFromChunks(chunks, fileSha256)
        return synchronized(lock) {
            noTextScanByPdf[pdfId] = CachedNoTextScan(
                fileSha256 = fileSha256,
                rangeStartPage = rangeStartPage,
                rangeEndPage = rangeEndPage,
                noTextPages = noTextPages.distinct().sorted()
            )
            chunkOcrPagesByPdf[pdfId] = fromChunks
            if (fileSha256.isNotBlank() && fromChunks.isNotEmpty()) {
                var changed = false
                fromChunks.forEach { (page, rec) ->
                    val k = cacheKey(fileSha256, page)
                    if (!recordsByKey.containsKey(k)) {
                        recordsByKey[k] = rec
                        changed = true
                    }
                }
                if (changed) {
                    trimCacheIfNeededLocked()
                    persistLocked()
                }
            }
            val snap = publishPdfSnapshotLocked(pdfId)
            snap
        }
    }

    fun getCachedNoTextScanIfMatches(
        pdfId: Long,
        fileSha256: String,
        rangeStartPage: Int,
        rangeEndPage: Int
    ): List<Int>? = synchronized(lock) {
        noTextScanByPdf[pdfId]
            ?.takeIf {
                it.fileSha256 == fileSha256 &&
                    it.rangeStartPage == rangeStartPage &&
                    it.rangeEndPage == rangeEndPage
            }
            ?.noTextPages
    }

    fun putSuccessRecord(pdfId: Long, record: PageOcrRecord) {
        if (record.fileSha256.isBlank() || record.pageNumber <= 0) return
        synchronized(lock) {
            recordsByKey[cacheKey(record.fileSha256, record.pageNumber)] = record
            failedPagesByPdf[pdfId]?.remove(record.pageNumber)
            val existingChunkMap = chunkOcrPagesByPdf[pdfId]?.toMutableMap() ?: mutableMapOf()
            existingChunkMap[record.pageNumber] = record
            chunkOcrPagesByPdf[pdfId] = existingChunkMap
            trimCacheIfNeededLocked()
            persistLocked()
            publishPdfSnapshotLocked(pdfId)
        }
    }

    fun markPageFailed(pdfId: Long, pageNumber: Int, errorMessage: String) {
        synchronized(lock) {
            val map = failedPagesByPdf.getOrPut(pdfId) { linkedMapOf() }
            map[pageNumber] = errorMessage.ifBlank { "Error al leer página $pageNumber con OCR." }
            persistLocked()
            publishPdfSnapshotLocked(pdfId)
        }
    }

    fun clearFailedPage(pdfId: Long, pageNumber: Int) {
        synchronized(lock) {
            if (failedPagesByPdf[pdfId]?.remove(pageNumber) != null) {
                persistLocked()
                publishPdfSnapshotLocked(pdfId)
            }
        }
    }

    fun clearPdfRuntimeState(pdfId: Long) {
        synchronized(lock) {
            failedPagesByPdf.remove(pdfId)
            noTextScanByPdf.remove(pdfId)
            chunkOcrPagesByPdf.remove(pdfId)
            _statusSnapshotsByPdf.value = _statusSnapshotsByPdf.value - pdfId
            persistLocked()
        }
    }

    fun knownRuntimePdfIds(): Set<Long> = synchronized(lock) {
        buildSet {
            addAll(failedPagesByPdf.keys)
            addAll(noTextScanByPdf.keys)
            addAll(chunkOcrPagesByPdf.keys)
            addAll(_statusSnapshotsByPdf.value.keys)
        }
    }

    fun getSnapshot(pdfId: Long): PdfOcrPdfStatusSnapshot? = synchronized(lock) {
        _statusSnapshotsByPdf.value[pdfId]
    }

    private fun publishPdfSnapshotLocked(pdfId: Long): PdfOcrPdfStatusSnapshot {
        val scan = noTextScanByPdf[pdfId]
        val sha = scan?.fileSha256.orEmpty()
        val combined = sortedMapOf<Int, PageOcrRecord>()
        if (sha.isNotBlank()) {
            recordsByKey.values
                .filter {
                    it.fileSha256 == sha &&
                        (it.status == PageOcrStatus.COMPLETED || it.status == PageOcrStatus.IMAGE_ONLY_NO_TEXT)
                }
                .forEach { combined[it.pageNumber] = it }
        }
        chunkOcrPagesByPdf[pdfId].orEmpty().forEach { (p, rec) ->
            combined[p] = rec
        }
        val completed = combined.values
            .filter { it.status == PageOcrStatus.COMPLETED }
            .map { it.pageNumber }
            .toSortedSet()
        val imageOnly = combined.values
            .filter { it.status == PageOcrStatus.IMAGE_ONLY_NO_TEXT }
            .map { it.pageNumber }
            .toSortedSet()
        val failed = failedPagesByPdf[pdfId]?.toMap().orEmpty()
        val handled = completed + imageOnly
        val noText = scan?.noTextPages.orEmpty()
        val pending = noText.filter { it !in handled }

        val snapshot = PdfOcrPdfStatusSnapshot(
            pdfId = pdfId,
            fileSha256 = sha,
            noTextPages = noText,
            completedOcrPages = completed,
            imageOnlyOcrPages = imageOnly,
            failedOcrPages = failed,
            pendingOcrPages = pending
        )
        _statusSnapshotsByPdf.value = _statusSnapshotsByPdf.value + (pdfId to snapshot)
        return snapshot
    }

    private fun trimCacheIfNeededLocked() {
        while (recordsByKey.size > MAX_CACHED_PAGES) {
            val eldest = recordsByKey.entries.firstOrNull()?.key ?: break
            recordsByKey.remove(eldest)
        }
    }

    private fun loadFromDisk() {
        synchronized(lock) {
            if (!cacheFile.exists()) return
            runCatching {
                val root = JSONObject(cacheFile.readText(Charsets.UTF_8))
                val pagesArr = root.optJSONArray("pages") ?: JSONArray()
                for (i in 0 until pagesArr.length()) {
                    val o = pagesArr.optJSONObject(i) ?: continue
                    val sha = o.optString("fileSha256").trim()
                    val page = o.optInt("pageNumber", -1)
                    if (sha.isBlank() || page <= 0) continue
                    val rec = PageOcrRecord(
                        fileSha256 = sha,
                        pageNumber = page,
                        status = PageOcrStatus.fromId(o.optString("status", PageOcrStatus.COMPLETED.id)),
                        transcribedText = o.optString("transcribedText", ""),
                        visualDescription = o.optString("visualDescription", ""),
                        illegibilityNotes = o.optString("illegibilityNotes", ""),
                        errorMessage = o.optString("errorMessage", ""),
                        updatedAt = o.optLong("updatedAt", 0L)
                    )
                    recordsByKey[cacheKey(sha, page)] = rec
                }

                val failedObj = root.optJSONObject("failedByPdf")
                if (failedObj != null) {
                    val pdfKeys = failedObj.keys()
                    while (pdfKeys.hasNext()) {
                        val pk = pdfKeys.next()
                        val pid = pk.toLongOrNull() ?: continue
                        val pageMapObj = failedObj.optJSONObject(pk) ?: continue
                        val inner = linkedMapOf<Int, String>()
                        val pageKeys = pageMapObj.keys()
                        while (pageKeys.hasNext()) {
                            val pgStr = pageKeys.next()
                            val pg = pgStr.toIntOrNull() ?: continue
                            inner[pg] = pageMapObj.optString(pgStr, "Error OCR")
                        }
                        if (inner.isNotEmpty()) {
                            failedPagesByPdf[pid] = inner
                        }
                    }
                }
            }
        }
    }

    private fun persistLocked() {
        runCatching {
            val pagesArr = JSONArray()
            recordsByKey.values.forEach { r ->
                pagesArr.put(
                    JSONObject().apply {
                        put("fileSha256", r.fileSha256)
                        put("pageNumber", r.pageNumber)
                        put("status", r.status.id)
                        put("transcribedText", r.transcribedText)
                        put("visualDescription", r.visualDescription)
                        put("illegibilityNotes", r.illegibilityNotes)
                        put("errorMessage", r.errorMessage)
                        put("updatedAt", r.updatedAt)
                    }
                )
            }
            val failedObj = JSONObject()
            failedPagesByPdf.forEach { (pid, pageMap) ->
                if (pageMap.isNotEmpty()) {
                    val inner = JSONObject()
                    pageMap.forEach { (pg, msg) -> inner.put(pg.toString(), msg) }
                    failedObj.put(pid.toString(), inner)
                }
            }
            val root = JSONObject().apply {
                put("version", 1)
                put("pages", pagesArr)
                put("failedByPdf", failedObj)
            }
            val tmp = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (cacheFile.exists()) cacheFile.delete()
            tmp.renameTo(cacheFile)
        }
    }

    companion object {
        private const val MAX_CACHED_PAGES = 3000

        private fun cacheKey(fileSha256: String, pageNumber: Int): String = "$fileSha256#$pageNumber"
    }
}
