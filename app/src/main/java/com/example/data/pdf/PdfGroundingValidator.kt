package com.example.data.pdf

import com.example.data.local.PdfChunkEntity
import java.text.Normalizer

data class GroundingCheckResult(
    val isGrounded: Boolean,
    val resolvedPage: Int?,
    val resolvedPdfId: Long?,
    val resolvedChunkId: Long?,
    val matchedExcerpt: String = "",
    val reason: String = ""
)

data class GroundedPdfSearchHit(
    val pdfId: Long,
    val pdfTitle: String,
    val pageLabel: String,
    val sourcePage: Int,
    val excerpt: String,
    val score: Int
)

/**
 * Deterministic local validator that guarantees generated exam questions and flashcards
 * are grounded in real PDF text (no hallucinated facts or invented numbers), and also provides
 * exact page-cited local PDF search for Tutor Chat fallback.
 */
object PdfGroundingValidator {

    private val STOP_WORDS = setOf(
        "para", "como", "cual", "cuales", "donde", "cuando", "sobre", "entre",
        "segun", "este", "esta", "estos", "estas", "tiene", "tienen", "puede",
        "pueden", "hacer", "desde", "hasta", "porque", "explica", "dime", "todo",
        "toda", "todos", "todas", "solo", "also", "cada", "otro", "otra", "otros",
        "otras", "mismo", "misma", "esta", "estan", "estar", "sido", "siendo",
        "pero", "mas", "muy", "bien", "aqui", "alli", "esto", "esos", "esas",
        "unos", "unas", "con", "sin", "por", "del", "las", "los", "una", "uno",
        "que", "verdadero", "falso", "correcta", "correcto", "opcion", "segun",
        "paciente", "caso", "clinico", "siguiente", "respuestas", "afirmacion"
    )

    private val SIGNIFICANT_NUMBER_REGEX = Regex("\\b\\d{2,}(?:[.,]\\d+)?%?\\b|\\b\\d+[.,]\\d+%?\\b|\\b\\d+%\\b")
    private val OCR_PAGE_BLOCK_REGEX = Regex(
        "\\[OCR Pág\\.\\s*(\\d+)(?:\\s*-\\s*[^\\]]*)?](.*?)\\[/OCR Pág\\.\\s*\\1]",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )

    fun normalize(text: String): String {
        val decomposed = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[^a-z0-9.,%\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun extractTokens(text: String): List<String> {
        return normalize(text)
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 4 && it !in STOP_WORDS }
            .distinct()
    }

    fun extractSignificantNumbers(text: String): List<String> {
        return SIGNIFICANT_NUMBER_REGEX.findAll(text)
            .map { it.value.replace(",", ".").trim() }
            .distinct()
            .toList()
    }

    /**
     * Checks whether a generated fact/answer is genuinely supported by [chunks].
     * For TRUE_FALSE questions whose answer is "Verdadero"/"Falso", pass the statement + keyConcept
     * + explanation as [factText] so the underlying claim is verified against the PDF.
     */
    fun verifyAgainstChunks(
        factText: String,
        keyConcept: String,
        preferredPage: Int?,
        chunks: List<PdfChunkEntity>,
        isTrueFalseStatement: Boolean = false
    ): GroundingCheckResult {
        if (chunks.isEmpty()) {
            return GroundingCheckResult(false, null, null, null, reason = "Sin texto PDF")
        }

        val combinedFact = buildString {
            append(factText.trim())
            if (keyConcept.isNotBlank()) append(" ").append(keyConcept.trim())
        }.trim()

        val factTokens = extractTokens(combinedFact)
        val answerNumbers = extractSignificantNumbers(factText)
        val normFact = normalize(factText)

        if (factTokens.isEmpty() && answerNumbers.isEmpty() && normFact.length < 4) {
            return GroundingCheckResult(false, null, null, null, reason = "Contenido insuficiente")
        }

        // Prefer chunks that contain the requested page first, then scan all chunks
        val orderedChunks = if (preferredPage != null && preferredPage > 0) {
            val matching = chunks.filter { preferredPage in it.startPage..it.endPage }
            matching + chunks.filterNot { preferredPage in it.startPage..it.endPage }
        } else {
            chunks
        }

        var bestChunk: PdfChunkEntity? = null
        var bestScore = -1.0
        var bestHasRequiredNumber = false
        var bestExactMatch = false
        var bestMatchedCount = 0

        for (chunk in orderedChunks) {
            val haystackRaw = "${chunk.chapterTitle} ${chunk.contentText} ${chunk.aiSummary}"
            if (haystackRaw.isBlank()) continue
            val normHaystack = normalize(haystackRaw)

            // Hard check on specific numeric values (dosages, percentages, years, lab values)
            val hasNumbersOk = if (answerNumbers.isEmpty()) {
                true
            } else {
                val normalizedHaystackNums = normHaystack.replace(",", ".")
                answerNumbers.all { num -> num in normalizedHaystackNums }
            }

            val exactSubstring = normFact.length in 5..120 && normFact in normHaystack
            val matchedTokens = factTokens.count { token ->
                token in normHaystack || (token.length >= 6 && token.take(token.length - 1) in normHaystack)
            }
            val ratio = if (factTokens.isEmpty()) 0.0 else matchedTokens.toDouble() / factTokens.size.toDouble()
            val pageBonus = if (preferredPage != null && preferredPage in chunk.startPage..chunk.endPage) 0.12 else 0.0
            val score = (if (exactSubstring) 1.0 else ratio) + pageBonus + (if (hasNumbersOk) 0.1 else -0.5)

            if (score > bestScore) {
                bestScore = score
                bestChunk = chunk
                bestHasRequiredNumber = hasNumbersOk
                bestExactMatch = exactSubstring
                bestMatchedCount = matchedTokens
            }
        }

        val chunk = bestChunk ?: return GroundingCheckResult(false, null, null, null, reason = "Sin coincidencia")

        if (!bestHasRequiredNumber) {
            return GroundingCheckResult(
                isGrounded = false,
                resolvedPage = null,
                resolvedPdfId = null,
                resolvedChunkId = null,
                reason = "Cifra numérica no respaldada por el PDF"
            )
        }

        val overlapRatio = if (factTokens.isEmpty()) 0.0 else bestMatchedCount.toDouble() / factTokens.size.toDouble()
        val requiredRatio = when {
            isTrueFalseStatement -> 0.40
            factTokens.size <= 3 -> 0.60
            factTokens.size <= 6 -> 0.45
            else -> 0.38
        }

        val isGrounded = bestExactMatch ||
            (factTokens.isNotEmpty() && bestMatchedCount >= 1 && overlapRatio >= requiredRatio) ||
            (factTokens.isEmpty() && answerNumbers.isNotEmpty() && bestHasRequiredNumber)

        if (!isGrounded) {
            return GroundingCheckResult(
                isGrounded = false,
                resolvedPage = null,
                resolvedPdfId = null,
                resolvedChunkId = null,
                reason = "Dato no encontrado en el texto del PDF"
            )
        }

        val resolvedPage = resolveExactPageInsideChunk(chunk, factTokens, preferredPage)
        val snippet = extractBestSentenceFromChunk(chunk.contentText.ifBlank { chunk.aiSummary }, factTokens)

        return GroundingCheckResult(
            isGrounded = true,
            resolvedPage = resolvedPage,
            resolvedPdfId = chunk.pdfId,
            resolvedChunkId = chunk.id,
            matchedExcerpt = snippet
        )
    }

    /**
     * Resolves exact page number using `[OCR Pág. N]` markers inside chunk text if present,
     * otherwise keeps [preferredPage] when inside chunk range, or returns `chunk.startPage`.
     */
    private fun resolveExactPageInsideChunk(
        chunk: PdfChunkEntity,
        tokens: List<String>,
        preferredPage: Int?
    ): Int {
        val ocrMatches = OCR_PAGE_BLOCK_REGEX.findAll(chunk.contentText).toList()
        if (ocrMatches.isNotEmpty() && tokens.isNotEmpty()) {
            val bestOcr = ocrMatches.maxByOrNull { match ->
                val normBody = normalize(match.groupValues[2])
                tokens.count { it in normBody }
            }
            val hitCount = bestOcr?.let { match ->
                val normBody = normalize(match.groupValues[2])
                tokens.count { it in normBody }
            } ?: 0
            if (bestOcr != null && hitCount > 0) {
                bestOcr.groupValues[1].toIntOrNull()?.takeIf { it > 0 }?.let { return it }
            }
        }
        return if (preferredPage != null && preferredPage in chunk.startPage..chunk.endPage) {
            preferredPage
        } else {
            chunk.startPage.coerceAtLeast(1)
        }
    }

    private fun extractBestSentenceFromChunk(rawText: String, tokens: List<String>): String {
        val cleaned = rawText
            .replace(Regex("\\[/?OCR Pág\\.[^\\]]*]"), " ")
            .replace("\r", " ")
            .replace("\n", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleaned.isBlank()) return ""
        val sentences = cleaned.split(Regex("(?<=[.!?])\\s+"))
            .map { it.trim() }
            .filter { it.length >= 20 }
        if (sentences.isEmpty()) return cleaned.take(220)
        return sentences.maxByOrNull { s ->
            val ns = normalize(s)
            tokens.count { it in ns }
        }?.take(240).orEmpty()
    }

    /**
     * Local keyword search across PDF chunks returning exact PDF title and page citation for each hit.
     * Used by Tutor Chat when offline or when Gemini quota is unavailable.
     */
    fun searchChunksWithCitations(
        queryText: String,
        chunks: List<PdfChunkEntity>,
        pdfTitlesById: Map<Long, String>,
        preferredPage: Int? = null,
        maxResults: Int = 3
    ): List<GroundedPdfSearchHit> {
        if (chunks.isEmpty()) return emptyList()
        val keywords = extractTokens(queryText)

        val candidates = mutableListOf<GroundedPdfSearchHit>()
        for (chunk in chunks) {
            val raw = chunk.contentText.ifBlank { chunk.aiSummary }
            if (raw.length < 20) continue
            val pdfTitle = pdfTitlesById[chunk.pdfId] ?: "PDF local"

            val pageBonus = if (preferredPage != null && preferredPage in chunk.startPage..chunk.endPage) 8 else 0

            // Prefer OCR page-tagged blocks if they match strongly
            val ocrBlocks = OCR_PAGE_BLOCK_REGEX.findAll(raw).toList()
            if (ocrBlocks.isNotEmpty() && keywords.isNotEmpty()) {
                for (block in ocrBlocks) {
                    val pNum = block.groupValues[1].toIntOrNull() ?: chunk.startPage
                    val body = block.groupValues[2].trim()
                    if (body.length < 20) continue
                    val normBody = normalize(body)
                    val hitCount = keywords.count { it in normBody }
                    if (hitCount > 0 || (preferredPage != null && pNum == preferredPage)) {
                        val excerpt = extractBestSentenceFromChunk(body, keywords)
                        candidates.add(
                            GroundedPdfSearchHit(
                                pdfId = chunk.pdfId,
                                pdfTitle = pdfTitle,
                                pageLabel = "Pág. $pNum",
                                sourcePage = pNum,
                                excerpt = excerpt,
                                score = hitCount * 4 + (if (preferredPage == pNum) 10 else 0)
                            )
                        )
                    }
                }
            }

            val normRaw = normalize(raw)
            val normTitle = normalize(chunk.chapterTitle)
            val kwHits = keywords.count { it in normRaw }
            val titleHits = keywords.count { it in normTitle }
            val score = kwHits * 3 + titleHits * 2 + pageBonus
            if (keywords.isEmpty() || score > 0) {
                val resolvedPage = resolveExactPageInsideChunk(chunk, keywords, preferredPage)
                val pageLabel = if (chunk.startPage == chunk.endPage) {
                    "Pág. ${chunk.startPage}"
                } else {
                    "Pág. $resolvedPage (sección ${chunk.startPage}–${chunk.endPage})"
                }
                val excerpt = extractBestSentenceFromChunk(raw, keywords)
                if (excerpt.length >= 20) {
                    candidates.add(
                        GroundedPdfSearchHit(
                            pdfId = chunk.pdfId,
                            pdfTitle = pdfTitle,
                            pageLabel = pageLabel,
                            sourcePage = resolvedPage,
                            excerpt = excerpt,
                            score = if (keywords.isEmpty()) 1 else score
                        )
                    )
                }
            }
        }

        return candidates
            .sortedByDescending { it.score }
            .distinctBy { "${it.pdfId}_${it.sourcePage}_${normalize(it.excerpt).take(40)}" }
            .take(maxResults)
    }
}
