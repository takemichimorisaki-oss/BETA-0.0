package com.example.data.pdf

import com.example.data.local.ConceptEntity
import com.example.data.local.ConceptImportance
import com.example.data.local.ConceptMasteryState
import com.example.data.local.ConceptType
import com.example.data.local.PdfChunkEntity
import com.example.data.local.PdfDocumentEntity
import com.example.data.local.SenseiDao
import java.text.Normalizer

data class RetrievedChunkItem(
    val chunk: PdfChunkEntity,
    val pdfTitle: String,
    val matchingConcepts: List<ConceptEntity>,
    val score: Double,
    val formattedBlock: String
)

data class RetrievedPdfContext(
    val formattedContext: String,
    val excerpts: List<String>,
    val targetConcepts: List<ConceptEntity>,
    val totalChunksScanned: Int,
    val coveredMinPage: Int,
    val coveredMaxPage: Int
) {
    val pageSpanSummary: String
        get() = if (coveredMinPage > 0 && coveredMaxPage >= coveredMinPage) {
            "Págs. $coveredMinPage–$coveredMaxPage"
        } else {
            ""
        }
}

class PdfContextRetriever(
    private val dao: SenseiDao
) {

    suspend fun retrieveForTopics(
        topicIds: Set<Long>,
        queryText: String = "",
        preferredPage: Int? = null,
        maxChars: Int = DEFAULT_CONTEXT_MAX_CHARS,
        maxChunks: Int = DEFAULT_MAX_CHUNKS
    ): RetrievedPdfContext {
        val pdfsById = dao.getPdfsWithTopicsOnce().associate { it.pdf.id to it.pdf }
        val chunks = if (topicIds.isNotEmpty()) {
            dao.getChunksForTopics(topicIds.toList())
        } else {
            dao.getAllChunksOnce()
        }.distinctBy { it.id }

        val concepts = if (topicIds.isNotEmpty()) {
            dao.getConceptsForTopicsOnce(topicIds.toList())
        } else {
            dao.getAllConceptsOnce()
        }.distinctBy { it.id }

        return rankAndAssemble(
            chunks = chunks,
            concepts = concepts,
            pdfsById = pdfsById,
            queryText = queryText,
            preferredPage = preferredPage,
            maxChars = maxChars,
            maxChunks = maxChunks
        )
    }

    suspend fun retrieveForPdf(
        pdfId: Long,
        queryText: String = "",
        preferredPage: Int? = null,
        maxChars: Int = DEFAULT_CONTEXT_MAX_CHARS,
        maxChunks: Int = DEFAULT_MAX_CHUNKS,
        fallbackChunks: List<PdfChunkEntity> = emptyList()
    ): RetrievedPdfContext {
        val pdf = dao.getPdfById(pdfId)
        val pdfsById = if (pdf != null) mapOf(pdf.id to pdf) else emptyMap()
        val dbChunks = dao.getChunksForPdfOnce(pdfId)
        val chunks = if (dbChunks.any { it.contentText.isNotBlank() || it.aiSummary.isNotBlank() }) {
            dbChunks
        } else {
            fallbackChunks
        }
        val concepts = dao.getConceptsForPdfOnce(pdfId)

        return rankAndAssemble(
            chunks = chunks,
            concepts = concepts,
            pdfsById = pdfsById,
            queryText = queryText,
            preferredPage = preferredPage,
            maxChars = maxChars,
            maxChunks = maxChunks
        )
    }

    companion object {
        const val DEFAULT_CONTEXT_MAX_CHARS = 22_000
        const val DEFAULT_MAX_CHUNKS = 24
        private const val MIN_KEYWORD_LEN = 3

        internal fun normalizeSpanish(input: String): String {
            val decomposed = Normalizer.normalize(input.lowercase(), Normalizer.Form.NFD)
            return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        }

        internal fun extractKeywords(queryText: String): List<String> {
            if (queryText.isBlank()) return emptyList()
            val stopWords = setOf(
                "para", "como", "cual", "cuales", "donde", "cuando", "sobre", "entre",
                "segun", "este", "esta", "estos", "estas", "tiene", "tienen", "puede",
                "sobre", "hacer", "desde", "hasta", "porque", "explica", "dime", "pdf", "pdfs"
            )
            return normalizeSpanish(queryText)
                .split(Regex("[^a-z0-9]+"))
                .filter { it.length >= MIN_KEYWORD_LEN && it !in stopWords }
                .distinct()
        }

        fun extractFirstPageNumber(sourceHint: String): Int? {
            if (sourceHint.isBlank()) return null
            val m = Regex("(\\d{1,4})").find(sourceHint) ?: return null
            return m.groupValues[1].toIntOrNull()?.takeIf { it > 0 }
        }

        fun findMatchingConceptIds(
            concepts: List<ConceptEntity>,
            keyConcept: String,
            sourceHint: String,
            questionText: String = "",
            fallbackPage: Int? = null
        ): List<Long> {
            if (concepts.isEmpty()) return emptyList()
            val targetPage = fallbackPage ?: extractFirstPageNumber(sourceHint)
            val keyKeywords = extractKeywords("$keyConcept $questionText")
            val normKey = normalizeSpanish(keyConcept).trim()

            val scored = concepts.mapNotNull { concept ->
                val normName = normalizeSpanish(concept.conceptName)
                val normExcerpt = normalizeSpanish(concept.sourceExcerpt)
                var score = 0
                if (normKey.isNotBlank() && (normKey in normName || normName in normKey)) {
                    score += 10
                }
                for (kw in keyKeywords) {
                    if (kw in normName) score += 4
                    else if (kw in normExcerpt) score += 1
                }
                if (targetPage != null && targetPage in concept.startPage..concept.endPage) {
                    score += 3
                }
                if (score >= 4) concept.id to score else null
            }

            if (scored.isNotEmpty()) {
                return scored.sortedByDescending { it.second }.take(3).map { it.first }
            }

            if (targetPage != null) {
                return concepts
                    .filter { targetPage in it.startPage..it.endPage }
                    .take(2)
                    .map { it.id }
            }
            return emptyList()
        }

        internal fun rankAndAssemble(
            chunks: List<PdfChunkEntity>,
            concepts: List<ConceptEntity>,
            pdfsById: Map<Long, PdfDocumentEntity>,
            queryText: String,
            preferredPage: Int?,
            maxChars: Int,
            maxChunks: Int
        ): RetrievedPdfContext {
            val readableChunks = chunks.filter {
                it.contentText.isNotBlank() || it.aiSummary.isNotBlank()
            }
            if (readableChunks.isEmpty()) {
                return RetrievedPdfContext(
                    formattedContext = "",
                    excerpts = emptyList(),
                    targetConcepts = emptyList(),
                    totalChunksScanned = 0,
                    coveredMinPage = 0,
                    coveredMaxPage = 0
                )
            }

            val keywords = extractKeywords(queryText)
            val conceptsByPdf = concepts.groupBy { it.pdfId }

            data class ScoredChunk(
                val chunk: PdfChunkEntity,
                val pdfTitle: String,
                val matchedConcepts: List<ConceptEntity>,
                val score: Double,
                val bandKey: String
            )

            val scored = readableChunks.map { chunk ->
                val pdf = pdfsById[chunk.pdfId]
                val pdfTitle = pdf?.title?.ifBlank { "PDF ${chunk.pdfId}" } ?: "PDF ${chunk.pdfId}"
                val maxDocPage = (pdf?.rangeEndPage ?: pdf?.pageCount ?: readableChunks.maxOf { it.endPage }).coerceAtLeast(1)
                val minDocPage = (pdf?.rangeStartPage ?: 1).coerceIn(1, maxDocPage)
                val span = (maxDocPage - minDocPage + 1).coerceAtLeast(1)
                val relPos = ((chunk.startPage - minDocPage).toDouble() / span.toDouble()).coerceIn(0.0, 0.999)
                val quartile = (relPos * 4.0).toInt().coerceIn(0, 3)

                val chunkConcepts = conceptsByPdf[chunk.pdfId].orEmpty().filter { c ->
                    c.startPage <= chunk.endPage && c.endPage >= chunk.startPage
                }

                val normBody = normalizeSpanish("${chunk.chapterTitle} ${chunk.contentText}")
                var score = 1.0

                if (preferredPage != null) {
                    val dist = when {
                        preferredPage in chunk.startPage..chunk.endPage -> 0
                        preferredPage < chunk.startPage -> chunk.startPage - preferredPage
                        else -> preferredPage - chunk.endPage
                    }
                    score += when {
                        dist == 0 -> 24.0
                        dist <= 2 -> 10.0
                        dist <= 5 -> 4.0
                        else -> 0.0
                    }
                }

                if (keywords.isNotEmpty()) {
                    var kwScore = 0.0
                    for (kw in keywords) {
                        if (kw in normBody) kwScore += 5.0
                        val conceptMatch = chunkConcepts.any { c ->
                            kw in normalizeSpanish("${c.conceptName} ${c.sourceExcerpt} ${c.relatedConceptKeysJson}")
                        }
                        if (conceptMatch) kwScore += 7.0
                    }
                    score += kwScore
                }

                // Coverage & mastery weighting from ConceptEntity map
                if (chunkConcepts.isNotEmpty()) {
                    var weakCount = 0
                    var unseenCount = 0
                    var highImpCount = 0
                    chunkConcepts.forEach { c ->
                        when (ConceptMasteryState.fromId(c.masteryState)) {
                            ConceptMasteryState.WEAK -> weakCount++
                            ConceptMasteryState.UNSEEN -> unseenCount++
                            ConceptMasteryState.SEEN -> score += 1.5
                            ConceptMasteryState.MASTERED -> score += 0.5
                        }
                        if (c.importance == ConceptImportance.ALTA.id) highImpCount++
                    }
                    score += (weakCount * 5.0).coerceAtMost(20.0)
                    score += (unseenCount * 3.5).coerceAtMost(14.0)
                    score += (highImpCount * 2.0).coerceAtMost(10.0)
                    score += (chunkConcepts.size.coerceAtMost(8) * 0.8)
                }

                ScoredChunk(
                    chunk = chunk,
                    pdfTitle = pdfTitle,
                    matchedConcepts = chunkConcepts,
                    score = score,
                    bandKey = "${chunk.pdfId}_q$quartile"
                )
            }

            // Guarantee document-wide coverage across all quartiles before filling by top score
            val selectedIds = LinkedHashSet<Long>()
            val chosen = mutableListOf<ScoredChunk>()

            val bestPerQuartile = scored
                .groupBy { it.bandKey }
                .values
                .mapNotNull { group -> group.maxByOrNull { it.score } }
                .sortedByDescending { it.score }

            for (item in bestPerQuartile) {
                if (chosen.size >= maxChunks) break
                if (selectedIds.add(item.chunk.id)) {
                    chosen.add(item)
                }
            }

            val remainingRanked = scored.sortedByDescending { it.score }
            for (item in remainingRanked) {
                if (chosen.size >= maxChunks) break
                if (selectedIds.add(item.chunk.id)) {
                    chosen.add(item)
                }
            }

            // Order final selection naturally by PDF & page for coherent LLM reading
            val orderedChosen = chosen.sortedWith(compareBy<ScoredChunk> { it.chunk.pdfId }.thenBy { it.chunk.startPage })

            val excerpts = mutableListOf<String>()
            val assembledBuilder = StringBuilder()
            val targetConceptsList = mutableListOf<ConceptEntity>()
            val seenConceptIds = HashSet<Long>()
            var remainingBudget = maxChars.coerceAtLeast(1500)
            var minPage = Int.MAX_VALUE
            var maxPage = 0

            for (item in orderedChosen) {
                if (remainingBudget <= 180) break
                val c = item.chunk
                val prioritizedConcepts = item.matchedConcepts
                    .sortedWith(
                        compareBy<ConceptEntity> {
                            when (ConceptMasteryState.fromId(it.masteryState)) {
                                ConceptMasteryState.WEAK -> 0
                                ConceptMasteryState.UNSEEN -> 1
                                ConceptMasteryState.SEEN -> 2
                                ConceptMasteryState.MASTERED -> 3
                            }
                        }.thenBy {
                            when (it.importance) {
                                ConceptImportance.ALTA.id -> 0
                                ConceptImportance.MEDIA.id -> 1
                                else -> 2
                            }
                        }.thenBy { it.startPage }
                    )

                prioritizedConcepts.forEach { concept ->
                    if (seenConceptIds.add(concept.id)) {
                        targetConceptsList.add(concept)
                    }
                }

                val chunkOcrPages = PdfOcrContentMerger.extractOcrPagesInText(c.contentText)
                val conceptsHeader = if (prioritizedConcepts.isNotEmpty()) {
                    val tags = prioritizedConcepts.take(8).joinToString("; ") { concept ->
                        val typeLabel = ConceptType.fromRaw(concept.conceptType).label
                        val masteryLabel = ConceptMasteryState.fromId(concept.masteryState).label
                        val conceptPages = concept.pagesCsv.split(',').mapNotNull { it.trim().toIntOrNull() }
                        val isConceptFromOcr = if (conceptPages.isNotEmpty()) {
                            conceptPages.any { it in chunkOcrPages }
                        } else {
                            (concept.startPage..concept.endPage).any { it in chunkOcrPages }
                        }
                        val ocrMark = if (isConceptFromOcr) " (OCR)" else ""
                        "${concept.conceptName} [$typeLabel, págs. ${concept.pagesCsv}$ocrMark, $masteryLabel]"
                    }
                    "Conceptos clave del mapa: $tags\n"
                } else ""

                val cleanSource = c.contentText.replace(Regex("\\s+"), " ").trim()
                val ocrChunkTag = if (chunkOcrPages.isNotEmpty()) {
                    " • OCR págs. ${chunkOcrPages.sorted().joinToString(",")}"
                } else ""
                val header = "[${item.pdfTitle} • Págs. ${c.startPage}-${c.endPage}$ocrChunkTag • ${c.chapterTitle.ifBlank { "Sección ${c.batchIndex + 1}" }}]\n"
                val fixedPrefixLen = header.length + conceptsHeader.length
                val availableForText = (remainingBudget - fixedPrefixLen - 8).coerceAtLeast(0)
                if (availableForText <= 80 && cleanSource.length > 80) continue

                val bodySlice = if (cleanSource.isNotBlank()) {
                    cleanSource.take(availableForText.coerceAtLeast(120))
                } else {
                    c.aiSummary.trim().take(availableForText.coerceAtLeast(120))
                }
                val block = "$header$conceptsHeader$bodySlice"

                excerpts.add(block)
                if (assembledBuilder.isNotEmpty()) assembledBuilder.append("\n\n")
                assembledBuilder.append(block)
                remainingBudget -= (block.length + 2)

                if (c.startPage in 1 until minPage) minPage = c.startPage
                if (c.endPage > maxPage) maxPage = c.endPage
            }

            // Include any additional WEAK/UNSEEN concepts from scanned topics not yet added
            concepts
                .filter { it.id !in seenConceptIds }
                .sortedBy {
                    when (ConceptMasteryState.fromId(it.masteryState)) {
                        ConceptMasteryState.WEAK -> 0
                        ConceptMasteryState.UNSEEN -> 1
                        ConceptMasteryState.SEEN -> 2
                        ConceptMasteryState.MASTERED -> 3
                    }
                }
                .take(20)
                .forEach { targetConceptsList.add(it) }

            val sortedTargetConcepts = targetConceptsList.sortedWith(
                compareBy<ConceptEntity> {
                    when (ConceptMasteryState.fromId(it.masteryState)) {
                        ConceptMasteryState.WEAK -> 0
                        ConceptMasteryState.UNSEEN -> 1
                        ConceptMasteryState.SEEN -> 2
                        ConceptMasteryState.MASTERED -> 3
                    }
                }.thenBy {
                    when (it.importance) {
                        ConceptImportance.ALTA.id -> 0
                        ConceptImportance.MEDIA.id -> 1
                        else -> 2
                    }
                }.thenBy { it.startPage }
            )

            return RetrievedPdfContext(
                formattedContext = assembledBuilder.toString(),
                excerpts = excerpts,
                targetConcepts = sortedTargetConcepts,
                totalChunksScanned = readableChunks.size,
                coveredMinPage = if (minPage == Int.MAX_VALUE) 0 else minPage,
                coveredMaxPage = maxPage
            )
        }
    }
}
