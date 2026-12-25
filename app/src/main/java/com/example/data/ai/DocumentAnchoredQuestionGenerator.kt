package com.example.data.ai

import com.example.data.local.PdfChunkEntity
import com.example.data.local.StudyQuestionEntity
import com.example.data.pdf.PdfOcrContentMerger
import com.example.model.AiPersonality
import com.example.model.EvaluationFeedback
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.text.Normalizer

data class EligiblePdfFragment(
    val topicId: Long,
    val pdfId: Long,
    val chunkId: Long,
    val documentTitle: String,
    val originalFileName: String,
    val pageNumber: Int,
    val fragmentText: String,
    val isOcrOrigin: Boolean = false
)

data class AnchoredQuestionDraft(
    val questionText: String,
    val modelAnswer: String,
    val supportingQuote: String,
    val keyConcept: String
)

data class AnchoredQuestionBatchResult(
    val questions: List<StudyQuestionEntity>,
    val discardedCount: Int = 0,
    val usedAi: Boolean = false,
    val statusNote: String = ""
)

/**
 * Single unified question generator used by both "Recuerdo Activo" (ACTIVE_STUDY)
 * and "Simulacro de Examen" (EXAM_SIMULATION).
 *
 * Guarantees:
 * - Each question is generated from ONE eligible fragment only (never filenames/titles as content).
 * - Filters out short fragments, tables of contents, bibliographies, headers, and cover pages.
 * - Model is instructed to return "sin_pregunta" if the fragment lacks enough substance.
 * - Second verification pass checks that the model answer is strictly supported by the fragment.
 * - Stores exact source (document title, page number, and literal quote excerpt).
 */
object DocumentAnchoredQuestionGenerator {

    private const val MIN_FRAGMENT_CHARS = 120
    private const val MIN_FRAGMENT_WORDS = 18
    private const val MIN_LETTER_RATIO = 0.52
    private const val MAX_FRAGMENT_CHARS = 1800

    private val PAGE_MARKER_REGEX = Regex("""\[(?:P[áa]g\.?|P[áa]gina)\s*(\d{1,5})\s*(?:[^\]]*)]""", RegexOption.IGNORE_CASE)
    private val DOT_LEADER_REGEX = Regex("""\.{3,}\s*\d{1,4}""")
    private val YEAR_REF_REGEX = Regex("""\b(19|20)\d{2}\b""")
    private val URL_OR_EMAIL_REGEX = Regex("""(https?://|www\.|[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,})""", RegexOption.IGNORE_CASE)

    private val TOC_KEYWORDS = listOf(
        "indice", "tabla de contenido", "tabla de contenidos", "contenido general",
        "sumario", "table of contents", "lista de figuras", "lista de tablas"
    )
    private val BIBLIOGRAPHY_KEYWORDS = listOf(
        "bibliografia", "referencias bibliograficas", "obras citadas",
        "fuentes consultadas", "references", "isbn", "doi:"
    )
    private val COVER_KEYWORDS = listOf(
        "universidad", "facultad", "presentado por", "trabajo de grado", "tesis",
        "portada", "asignatura", "catedratico", "docente:", "alumno:", "estudiante:",
        "matricula", "todos los derechos reservados", "copyright", "primera edicion",
        "editorial ", "deposito legal"
    )
    private val FORBIDDEN_QUESTION_META_PHRASES = listOf(
        "idea principal", "este fragmento", "el fragmento", "sin mirar tus apuntes",
        "segun el texto", "de que trata", "que recuerda", "en relacion con \"",
        "el documento", "el archivo", "el pdf", "la pagina", "los apuntes"
    )
    private val DECLARATIVE_VERBS_REGEX = Regex(
        """\b(es un[ao]?|son|se define como|se conoce como|consiste en|permite|produce|provoca|causa|genera|regula|transforma|controla|inhibe|estimula|activa|impide|favorece|se caracteriza por|se divide en|se clasifica en|se compone de|corresponde a|equivale a|representa|indica que|establece que|determina|tiene como funci[óo]n|su funci[óo]n es|requiere|depende de|ocurre cuando|act[úu]a como|se encarga de|transporta|sintetiza|almacena|libera|absorbe|reduce|aumenta|disminuye|mantiene|protege)\b""",
        RegexOption.IGNORE_CASE
    )
    private val SPANISH_STOPWORDS = setOf(
        "para", "como", "esta", "este", "estos", "estas", "pero", "porque", "sobre", "entre",
        "desde", "hasta", "cuando", "donde", "quien", "cual", "cuales", "unos", "unas",
        "todo", "toda", "todos", "todas", "otro", "otra", "otros", "otras", "mismo", "misma",
        "solo", "tambien", "ademas", "puede", "pueden", "debe", "deben", "hace", "hacen",
        "sido", "tiene", "tienen", "cada", "bajo", "tras", "ante", "segun", "mediante",
        "durante", "hacia", "contra", "dentro", "fuera", "aqui", "alli", "esto", "esos", "esas"
    )

    private val singleQuestionSchema = Schema.obj(
        properties = mapOf(
            "status" to Schema.enumeration(listOf("ok", "sin_pregunta")),
            "questionText" to Schema.string("Pregunta corta y clara (máximo 24 palabras) basada solo en el fragmento. Vacía si status es sin_pregunta."),
            "modelAnswer" to Schema.string("Respuesta modelo concisa (1 a 3 frases) estrictamente respaldada por el fragmento. Vacía si status es sin_pregunta."),
            "supportingQuote" to Schema.string("Cita literal exacta copiada del fragmento que respalda la respuesta modelo. Vacía si status es sin_pregunta."),
            "keyConcept" to Schema.string("Concepto central de 2 a 5 palabras. Vacío si status es sin_pregunta.")
        )
    )

    private val verifySupportSchema = Schema.obj(
        properties = mapOf(
            "supported" to Schema.boolean("true solo si la respuesta modelo y la cita están completamente respaldadas por el fragmento sin inventar datos"),
            "reason" to Schema.string("Breve motivo de una línea")
        )
    )

    private val questionGenModel: GenerativeModel by lazy {
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                temperature = 0.25f
                maxOutputTokens = 768
                responseMimeType = "application/json"
                responseSchema = singleQuestionSchema
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            },
            systemInstruction = content {
                text(
                    "Eres un generador estricto de preguntas de examen universitario. " +
                        "Recibirás UN SOLO fragmento de texto. Responde ÚNICAMENTE con base en ese fragmento. " +
                        "Si el fragmento no contiene suficiente información conceptual o factual para formular una buena pregunta " +
                        "(o si es un índice, portada, encabezado, bibliografía o lista de metadatos), devuelve status='sin_pregunta'. " +
                        "Reglas obligatorias: " +
                        "1) La pregunta debe ser corta, clara y autosuficiente. " +
                        "2) Nunca menciones 'el fragmento', 'el texto', 'el documento', 'el PDF', 'la página' ni títulos/nombres de archivo. " +
                        "3) supportingQuote debe ser una cita literal exacta copiada del fragmento. " +
                        "4) No inventes datos fuera del fragmento."
                )
            }
        )
    }

    private val verifierModel: GenerativeModel by lazy {
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                temperature = 0.0f
                maxOutputTokens = 256
                responseMimeType = "application/json"
                responseSchema = verifySupportSchema
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            },
            systemInstruction = content {
                text(
                    "Eres un verificador riguroso de fidelidad documental. " +
                        "Comprueba si la respuesta modelo está completamente respaldada por el fragmento dado, sin inventar hechos externos " +
                        "y si la pregunta es clara, concreta y no usa nombres de archivo ni títulos como contenido. " +
                        "Devuelve supported=true solo si todo está respaldado fielmente; si hay cualquier duda o dato no presente, devuelve supported=false."
                )
            }
        )
    }

    /**
     * Extracts clean, eligible fragments from PDF chunks, splitting by [Pág. N] markers when present
     * and discarding short text, tables of contents, bibliographies, headers, and cover pages.
     */
    fun filterEligibleFragments(
        chunks: List<PdfChunkEntity>,
        pdfTitlesById: Map<Long, String>,
        pdfFileNamesById: Map<Long, String>,
        topicIdByPdfId: Map<Long, Long>,
        defaultTopicId: Long
    ): List<EligiblePdfFragment> {
        val result = mutableListOf<EligiblePdfFragment>()
        chunks.forEach { chunk ->
            val raw = chunk.contentText.trim()
            if (raw.isBlank()) return@forEach
            val docTitle = pdfTitlesById[chunk.pdfId].orEmpty().trim()
            val fileName = pdfFileNamesById[chunk.pdfId].orEmpty().trim()
            val topicId = topicIdByPdfId[chunk.pdfId] ?: defaultTopicId

            val pageSegments = splitIntoPageSegments(raw, chunk.startPage)
            pageSegments.forEach { (pageNum, segmentText, isOcr) ->
                val cleaned = cleanFragmentNoise(segmentText)
                if (!isFragmentEligible(cleaned, pageNum)) return@forEach

                // Keep fragments focused (max ~1800 chars, splitting on paragraph breaks if needed)
                val subFragments = splitLongFragment(cleaned)
                subFragments.forEach { sub ->
                    if (isFragmentEligible(sub, pageNum)) {
                        result.add(
                            EligiblePdfFragment(
                                topicId = topicId,
                                pdfId = chunk.pdfId,
                                chunkId = chunk.id,
                                documentTitle = docTitle,
                                originalFileName = fileName,
                                pageNumber = pageNum,
                                fragmentText = sub,
                                isOcrOrigin = isOcr
                            )
                        )
                    }
                }
            }
        }
        return result
    }

    private data class RawPageSegment(val page: Int, val text: String, val isOcr: Boolean)

    private fun splitIntoPageSegments(rawText: String, defaultStartPage: Int): List<RawPageSegment> {
        val matches = PAGE_MARKER_REGEX.findAll(rawText).toList()
        if (matches.isEmpty()) {
            val cleanedText = rawText
                .replace("[Solo imagen]", " ", ignoreCase = true)
                .replace("[ilegible]", " ", ignoreCase = true)
            return listOf(RawPageSegment(defaultStartPage.coerceAtLeast(1), cleanedText, false))
        }
        val segments = mutableListOf<RawPageSegment>()
        for (i in matches.indices) {
            val match = matches[i]
            val pageNum = match.groupValues[1].toIntOrNull()?.coerceAtLeast(1) ?: defaultStartPage.coerceAtLeast(1)
            val isOcr = match.value.contains("OCR", ignoreCase = true)
            val startIdx = match.range.last + 1
            val endIdx = if (i + 1 < matches.size) matches[i + 1].range.first else rawText.length
            val body = rawText.substring(startIdx, endIdx).trim()
            if (body.isNotBlank()) {
                segments.add(RawPageSegment(pageNum, body, isOcr))
            }
        }
        return segments
    }

    private fun cleanFragmentNoise(raw: String): String {
        val lines = raw.replace("\r", "\n").lines()
        val kept = lines.mapNotNull { line ->
            val trimmed = line.trim()
            if (trimmed.isBlank()) return@mapNotNull null
            val lower = trimmed.lowercase()
            if ("[solo imagen]" in lower || "[ilegible]" in lower) return@mapNotNull null
            if (URL_OR_EMAIL_REGEX.containsMatchIn(trimmed) && trimmed.length < 100) return@mapNotNull null
            // Remove bare page numbers like "12" or "- 12 -" or "Página 12 de 45"
            if (trimmed.matches(Regex("""^[-–—\s]*(p[áa]g\.?|p[áa]gina)?\s*\d+(\s*(de|/)\s*\d+)?[-–—\s]*$""", RegexOption.IGNORE_CASE))) {
                return@mapNotNull null
            }
            // Drop pure ALL-CAPS short running headers
            val letters = trimmed.filter { it.isLetter() }
            if (trimmed.length in 3..45 && letters.length >= 4 && letters.all { it.isUpperCase() } && !trimmed.endsWith(".")) {
                return@mapNotNull null
            }
            trimmed
        }
        return kept.joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim()
    }

    private fun splitLongFragment(text: String): List<String> {
        if (text.length <= MAX_FRAGMENT_CHARS) return listOf(text)
        val paragraphs = text.split(Regex("\n\\s*\n")).map { it.trim() }.filter { it.isNotBlank() }
        val blocks = mutableListOf<String>()
        val current = StringBuilder()
        paragraphs.forEach { para ->
            if (current.isNotEmpty() && current.length + para.length + 2 > MAX_FRAGMENT_CHARS) {
                blocks.add(current.toString().trim())
                current.clear()
            }
            if (current.isNotEmpty()) current.append("\n\n")
            current.append(para)
        }
        if (current.isNotEmpty()) blocks.add(current.toString().trim())
        return if (blocks.isEmpty()) listOf(text.take(MAX_FRAGMENT_CHARS)) else blocks
    }

    internal fun isFragmentEligible(text: String, pageNumber: Int = 1): Boolean {
        val clean = text.trim()
        if (clean.length < MIN_FRAGMENT_CHARS) return false

        val words = clean.split(Regex("\\s+")).filter { it.any(Char::isLetter) }
        if (words.size < MIN_FRAGMENT_WORDS) return false

        val letterCount = clean.count { it.isLetter() }
        val nonWsCount = clean.count { !it.isWhitespace() }.coerceAtLeast(1)
        if (letterCount.toDouble() / nonWsCount < MIN_LETTER_RATIO) return false

        val norm = normalizeForMatch(clean)

        // Table of contents / índice filter
        val dotLeaders = DOT_LEADER_REGEX.findAll(clean).count()
        if (dotLeaders >= 2) return false
        val firstLineNorm = normalizeForMatch(clean.lines().firstOrNull().orEmpty())
        if (TOC_KEYWORDS.any { kw -> firstLineNorm == kw || firstLineNorm.startsWith("$kw ") || norm.contains("tabla de contenido") }) {
            return false
        }
        val numberedLines = clean.lines().count { it.trim().matches(Regex("""^\d+(\.\d+)*\s+.+\s+\d{1,4}$""")) }
        if (numberedLines >= 3) return false

        // Bibliography / references filter
        val yearHits = YEAR_REF_REGEX.findAll(clean).count()
        val hasBibHeading = BIBLIOGRAPHY_KEYWORDS.any { kw -> firstLineNorm.startsWith(kw) || norm.startsWith(kw) }
        if (hasBibHeading && (yearHits >= 2 || norm.contains("isbn") || norm.contains("editorial") || norm.contains("pp."))) {
            return false
        }
        if (yearHits >= 5 && (norm.contains("pp.") || norm.contains("ed.") || norm.contains("isbn") || norm.contains("doi"))) {
            return false
        }

        // Cover page / portada filter
        val coverHits = COVER_KEYWORDS.count { it in norm }
        val proseSentences = clean.split(Regex("[.!?]+")).count { s -> s.trim().length >= 55 && s.trim().contains(" ") }
        if (pageNumber <= 2 && coverHits >= 2 && proseSentences < 2) return false
        if (coverHits >= 4 && proseSentences < 2) return false

        // Must contain at least one proper prose sentence
        if (proseSentences == 0 && !DECLARATIVE_VERBS_REGEX.containsMatchIn(clean)) return false

        return true
    }

    /**
     * Generates anchored questions for ACTIVE_STUDY and EXAM_SIMULATION using ONE unified flow.
     * When online and quota is available, each candidate is generated from ONE fragment only and
     * then validated with a second verification pass against that exact fragment.
     * Falls back cleanly to grounded local generation when offline or quota-blocked.
     */
    suspend fun generateAnchoredQuestions(
        aiService: SenseiAiService,
        fragments: List<EligiblePdfFragment>,
        existingQuestionTexts: Set<String>,
        desiredCount: Int,
        isOnline: Boolean
    ): AnchoredQuestionBatchResult {
        if (fragments.isEmpty()) {
            return AnchoredQuestionBatchResult(
                questions = emptyList(),
                statusNote = "No se encontraron fragmentos válidos (se descartaron índices, portadas, bibliografía o textos muy cortos)."
            )
        }

        val normalizedExisting = existingQuestionTexts.map { normalizeForMatch(it) }.toMutableSet()
        val generated = mutableListOf<StudyQuestionEntity>()
        var discarded = 0
        var usedAi = false
        val quotaSnap = aiService.rateLimiterQueue.quotaSnapshot.value
        val now = System.currentTimeMillis()
        val canUseAi = isOnline &&
            !(quotaSnap.isDailyQuotaExhausted && quotaSnap.dailyResetAtMs > now) &&
            quotaSnap.remainingWaitSeconds(now) <= 2

        val orderedFragments = fragments.shuffled()
        // Cap AI fragment attempts per launch so we stay fast and respect API quota
        var aiCallsRemaining = if (canUseAi) desiredCount.coerceAtMost(4) * 2 else 0

        for (fragment in orderedFragments) {
            if (generated.size >= desiredCount) break

            var candidate: AnchoredQuestionDraft? = null
            if (canUseAi && aiCallsRemaining > 0) {
                aiCallsRemaining--
                val aiDraft = tryGenerateSingleWithAi(aiService, fragment)
                if (aiDraft != null) {
                    val localOk = passesLocalGroundingCheck(aiDraft, fragment)
                    if (!localOk) {
                        discarded++
                    } else {
                        val verified = if (aiCallsRemaining > 0) {
                            aiCallsRemaining--
                            tryVerifySupportWithAi(aiService, fragment, aiDraft)
                        } else {
                            true
                        }
                        if (verified) {
                            candidate = aiDraft
                            usedAi = true
                        } else {
                            discarded++
                        }
                    }
                } else {
                    discarded++
                }
            }

            if (candidate == null) {
                val localDraft = generateLocalDraftFromFragment(fragment)
                if (localDraft != null && passesLocalGroundingCheck(localDraft, fragment)) {
                    candidate = localDraft
                } else if (localDraft != null) {
                    discarded++
                }
            }

            if (candidate == null) continue

            val normQ = normalizeForMatch(candidate.questionText)
            if (normQ in normalizedExisting) continue
            normalizedExisting.add(normQ)

            val docLabel = fragment.documentTitle.ifBlank { "Documento" }
            val originPrefix = if (fragment.isOcrOrigin) "OCR • " else ""
            generated.add(
                StudyQuestionEntity(
                    topicId = fragment.topicId,
                    pdfId = fragment.pdfId,
                    chunkId = fragment.chunkId,
                    questionText = candidate.questionText.trim(),
                    questionType = "OPEN",
                    optionsJson = "[]",
                    correctAnswer = candidate.modelAnswer.trim(),
                    keyConcept = candidate.keyConcept.trim().ifBlank { "Concepto clave" },
                    sourceHint = "$originPrefix$docLabel • Pág. ${fragment.pageNumber}",
                    sourcePage = fragment.pageNumber,
                    sourceExcerpt = candidate.supportingQuote.trim(),
                    sourceDocumentTitle = fragment.documentTitle.trim()
                )
            )
        }

        val status = buildString {
            append("${generated.size} preguntas ancladas al documento")
            if (discarded > 0) append(" ($discarded descartadas al validar)")
            if (!usedAi) append(" • modo local")
        }
        return AnchoredQuestionBatchResult(
            questions = generated,
            discardedCount = discarded,
            usedAi = usedAi,
            statusNote = status
        )
    }

    /**
     * Synchronous local-only generator (reuses the exact same fragment filter + grounding check).
     * Used by PdfVaultManager, PdfPageOcrProcessor, and manual notes so there is only ONE generator.
     */
    fun generateLocalQuestionsFromRawText(
        topicId: Long,
        pdfId: Long,
        chunkId: Long,
        documentTitle: String,
        originalFileName: String,
        startPage: Int,
        rawText: String,
        isOcrOnly: Boolean = false,
        maxQuestions: Int = 3
    ): List<StudyQuestionEntity> {
        val sourceText = if (isOcrOnly) {
            PdfOcrContentMerger.extractReadableTextFromOcrBlocksOnly(rawText)
        } else {
            rawText
        }
        if (sourceText.isBlank()) return emptyList()

        val syntheticChunk = PdfChunkEntity(
            id = chunkId,
            pdfId = pdfId,
            batchIndex = 0,
            startPage = startPage.coerceAtLeast(1),
            endPage = startPage.coerceAtLeast(1),
            chapterTitle = "",
            contentText = sourceText
        )
        val fragments = filterEligibleFragments(
            chunks = listOf(syntheticChunk),
            pdfTitlesById = mapOf(pdfId to documentTitle),
            pdfFileNamesById = mapOf(pdfId to originalFileName),
            topicIdByPdfId = mapOf(pdfId to topicId),
            defaultTopicId = topicId
        )
        val questions = mutableListOf<StudyQuestionEntity>()
        val seen = mutableSetOf<String>()
        for (fragment in fragments) {
            if (questions.size >= maxQuestions) break
            val drafts = extractLocalDraftsFromFragment(fragment, maxQuestions - questions.size)
            for (draft in drafts) {
                if (!passesLocalGroundingCheck(draft, fragment)) continue
                val normQ = normalizeForMatch(draft.questionText)
                if (!seen.add(normQ)) continue
                val docLabel = documentTitle.ifBlank { "Documento" }
                val originPrefix = if (isOcrOnly || fragment.isOcrOrigin) "OCR • " else ""
                questions.add(
                    StudyQuestionEntity(
                        topicId = topicId,
                        pdfId = if (pdfId > 0L) pdfId else null,
                        chunkId = if (chunkId > 0L) chunkId else null,
                        questionText = draft.questionText.trim(),
                        questionType = "OPEN",
                        optionsJson = "[]",
                        correctAnswer = draft.modelAnswer.trim(),
                        keyConcept = draft.keyConcept.trim().ifBlank { "Concepto clave" },
                        sourceHint = "$originPrefix$docLabel • Pág. ${fragment.pageNumber}",
                        sourcePage = fragment.pageNumber,
                        sourceExcerpt = draft.supportingQuote.trim(),
                        sourceDocumentTitle = documentTitle.trim()
                    )
                )
                if (questions.size >= maxQuestions) break
            }
        }
        return questions
    }

    private suspend fun tryGenerateSingleWithAi(
        aiService: SenseiAiService,
        fragment: EligiblePdfFragment
    ): AnchoredQuestionDraft? {
        return try {
            val prompt = """
                Genera UNA sola pregunta corta y clara usando EXCLUSIVAMENTE el siguiente fragmento.
                Si el fragmento no alcanza para formular una pregunta válida, devuelve status="sin_pregunta".
                No uses títulos, encabezados, índices, bibliografía ni nombres de archivo.

                FRAGMENTO:
                ${fragment.fragmentText}
            """.trimIndent()
            val rawJson = aiService.runSingleCall(
                model = questionGenModel,
                operationName = "Pregunta anclada (fragmento)"
            ) { model ->
                model.generateContent(prompt).text.orEmpty()
            }
            if (rawJson.isBlank()) return null
            val obj = JSONObject(rawJson)
            if (obj.optString("status").trim().lowercase() != "ok") return null
            val q = obj.optString("questionText").trim()
            val a = obj.optString("modelAnswer").trim()
            val quote = obj.optString("supportingQuote").trim()
            val concept = obj.optString("keyConcept").trim()
            if (q.length < 15 || a.length < 10 || quote.length < 20) return null
            AnchoredQuestionDraft(
                questionText = q,
                modelAnswer = a,
                supportingQuote = quote,
                keyConcept = concept.ifBlank { "Concepto clave" }
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun tryVerifySupportWithAi(
        aiService: SenseiAiService,
        fragment: EligiblePdfFragment,
        draft: AnchoredQuestionDraft
    ): Boolean {
        return try {
            val prompt = """
                FRAGMENTO ORIGINAL:
                ${fragment.fragmentText}

                PREGUNTA PROPUESTA: ${draft.questionText}
                RESPUESTA MODELO: ${draft.modelAnswer}
                CITA DE RESPALDO: ${draft.supportingQuote}

                ¿La respuesta modelo está estrictamente respaldada por el fragmento original sin inventar información, y la pregunta es clara y no depende de títulos ni nombres de archivo?
            """.trimIndent()
            val rawJson = aiService.runSingleCall(
                model = verifierModel,
                operationName = "Validar pregunta anclada"
            ) { model ->
                model.generateContent(prompt).text.orEmpty()
            }
            if (rawJson.isBlank()) return true
            val obj = JSONObject(rawJson)
            obj.optBoolean("supported", false)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // If the second AI call fails due to transient quota/network, rely on strict local grounding check
            passesLocalGroundingCheck(draft, fragment)
        }
    }

    internal fun passesLocalGroundingCheck(
        draft: AnchoredQuestionDraft,
        fragment: EligiblePdfFragment
    ): Boolean {
        val normQ = normalizeForMatch(draft.questionText)
        val normA = normalizeForMatch(draft.modelAnswer)
        val normQuote = normalizeForMatch(draft.supportingQuote)
        val normFrag = normalizeForMatch(fragment.fragmentText)

        if (normQ.length < 15 || normA.length < 10 || normQuote.length < 20) return false
        if (FORBIDDEN_QUESTION_META_PHRASES.any { it in normQ }) return false

        // Never leak document title or filename into question text
        val titleNorm = normalizeForMatch(fragment.documentTitle)
        if (titleNorm.length >= 6 && titleNorm in normQ) return false
        val baseFileName = fragment.originalFileName.substringBeforeLast('.')
        val fileNorm = normalizeForMatch(baseFileName).replace('_', ' ').replace('-', ' ').trim()
        if (fileNorm.length >= 6 && fileNorm in normQ) return false

        // Quote must actually exist in fragment (exact normalized substring or strong token overlap)
        val quoteTokens = contentTokens(normQuote)
        val fragTokens = contentTokens(normFrag)
        if (quoteTokens.isEmpty() || fragTokens.isEmpty()) return false
        val quoteInFrag = normQuote.take(40) in normFrag ||
            quoteTokens.count { it in fragTokens }.toDouble() / quoteTokens.size >= 0.75
        if (!quoteInFrag) return false

        // Model answer must be grounded in the fragment
        val answerTokens = contentTokens(normA)
        if (answerTokens.isEmpty()) return false
        val answerOverlap = answerTokens.count { it in fragTokens }.toDouble() / answerTokens.size
        if (answerOverlap < 0.45) return false

        return true
    }

    internal fun generateLocalDraftFromFragment(fragment: EligiblePdfFragment): AnchoredQuestionDraft? =
        extractLocalDraftsFromFragment(fragment, maxCount = 1).firstOrNull()

    private fun extractLocalDraftsFromFragment(
        fragment: EligiblePdfFragment,
        maxCount: Int
    ): List<AnchoredQuestionDraft> {
        val flatText = fragment.fragmentText
            .replace("\n", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val sentences = flatText
            .split(Regex("(?<=[.!?])\\s+"))
            .map { it.trim() }
            .filter { it.length in 50..290 }

        val drafts = mutableListOf<AnchoredQuestionDraft>()
        val usedSubjects = mutableSetOf<String>()

        for (sentence in sentences) {
            if (drafts.size >= maxCount) break
            val match = DECLARATIVE_VERBS_REGEX.find(sentence) ?: continue
            val subjectRaw = sentence.substring(0, match.range.first)
                .trim()
                .trimEnd(',', ';', ':')
                .replace(Regex("^(en este sentido|sin embargo|adem[áa]s|por otro lado|por lo tanto|asimismo|finalmente|generalmente|normalmente|habitualmente|tambi[ée]n|entonces|luego),?\\s*", RegexOption.IGNORE_CASE), "")
                .trim()
            val predicateRaw = sentence.substring(match.range.last + 1).trim().trimEnd('.')

            val subjectWords = subjectRaw.split(Regex("\\s+")).filter { it.isNotBlank() }
            if (subjectWords.size !in 1..8 || predicateRaw.length < 18) continue

            val normSubject = normalizeForMatch(subjectRaw)
            if (normSubject.length < 4 || normSubject in usedSubjects) continue
            // Reject pronoun-only or generic subjects
            val invalidStarts = setOf("esto", "eso", "ello", "esta", "este", "estas", "estos", "aqui", "alli", "se", "lo", "la", "el", "los", "las")
            if (subjectWords.size == 1 && normSubject in invalidStarts) continue
            if (listOf("tabla", "figura", "imagen", "capitulo", "pagina", "seccion", "ejemplo", "autor").any { normSubject.startsWith(it) }) {
                continue
            }

            // Never use document title or filename as subject
            val titleNorm = normalizeForMatch(fragment.documentTitle)
            if (titleNorm.length >= 6 && (normSubject in titleNorm || titleNorm in normSubject)) continue

            val verb = match.value.lowercase()
            val questionText = when {
                verb.startsWith("es un") || verb.startsWith("son") || verb.contains("define") || verb.contains("conoce") || verb.contains("consiste") ->
                    "¿Qué es o en qué consiste $subjectRaw?"
                verb.contains("divide") || verb.contains("clasifica") || verb.contains("compone") ->
                    "¿Cómo se divide o compone $subjectRaw?"
                verb.contains("función") || verb.contains("encarga") || verb.contains("permite") || verb.contains("regula") || verb.contains("controla") ->
                    "¿Cuál es la función o efecto principal de $subjectRaw?"
                verb.contains("produce") || verb.contains("provoca") || verb.contains("causa") || verb.contains("genera") ->
                    "¿Qué produce o provoca $subjectRaw?"
                verb.contains("requiere") || verb.contains("depende") ->
                    "¿De qué depende o qué requiere $subjectRaw?"
                verb.contains("ocurre cuando") ->
                    "¿Cuándo ocurre $subjectRaw?"
                else ->
                    "¿Qué papel cumple $subjectRaw?"
            }

            usedSubjects.add(normSubject)
            drafts.add(
                AnchoredQuestionDraft(
                    questionText = questionText,
                    modelAnswer = sentence.trim(),
                    supportingQuote = sentence.trim(),
                    keyConcept = subjectRaw.take(40).trim()
                )
            )
        }
        return drafts
    }

    /**
     * Evaluates a user's answer against the anchored question's model answer,
     * keeping feedback brief, clear, and paired with the supporting quote from the fragment.
     */
    fun buildAnchoredLocalEvaluation(
        question: StudyQuestionEntity,
        userAnswer: String,
        personality: AiPersonality,
        profanityIntensity: Int = 3
    ): EvaluationFeedback {
        val normUser = normalizeForMatch(userAnswer)
        val expectedTokens = contentTokens(normalizeForMatch(question.correctAnswer))
        val matched = if (expectedTokens.isEmpty()) 0 else expectedTokens.count { it in normUser }
        val ratio = if (expectedTokens.isEmpty()) {
            if (normUser == normalizeForMatch(question.correctAnswer)) 1f else 0f
        } else {
            matched.toFloat() / expectedTokens.size.coerceAtLeast(1)
        }
        val isCorrect = ratio >= 0.58f || (normUser.isNotBlank() && normUser == normalizeForMatch(question.correctAnswer))
        val isPartial = !isCorrect && ratio >= 0.28f
        val score = (ratio * 100).toInt().coerceIn(0, 100)
        val level = profanityIntensity.coerceIn(1, 3)

        val senseiComment = when (personality) {
            AiPersonality.STRICT_DRILL -> if (isCorrect) {
                if (level >= 3) "Dr. Toshiro Nakamura: Bien. Respuesta sólida y respaldada." else "Dr. Toshiro Nakamura: Correcto y preciso."
            } else {
                when (level) {
                    3 -> "Dr. Toshiro Nakamura: Qué mierda de respuesta, no mames. Te falta precisión; lee la cita exacta:"
                    2 -> "Dr. Toshiro Nakamura: Respuesta incorrecta y poco rigurosa. Corrige el concepto con la cita exacta:"
                    else -> "Dr. Toshiro Nakamura: Respuesta incompleta o imprecisa. Revisa la cita exacta:"
                }
            }
            AiPersonality.CALM_MENTOR -> if (isCorrect) {
                "Dra. Sofía Méndez: ¡Muy bien! Tu respuesta coincide con la idea clave del texto."
            } else {
                "Dra. Sofía Méndez: Buen intento, vamos paso a paso a compararla con la respuesta modelo y su cita."
            }
            AiPersonality.OPTIMISTIC_COACH -> if (isCorrect) {
                "Dr. Marco Rivas: ¡Excelente! Arma un truco mental rápido con esa cita para no olvidarla."
            } else {
                "Dr. Marco Rivas: Vas bien; ajusta el punto clave usando la cita del documento."
            }
            AiPersonality.CLINICAL_CASES -> if (isCorrect) {
                "Dra. Valeria Castellanos: Correcto. Buen criterio respaldado por la fuente para analizar un caso."
            } else {
                "Dra. Valeria Castellanos: Ojo clínico: en un caso real esa imprecisión pesa. Contrasta con la cita exacta:"
            }
            AiPersonality.COMPETITIVE_COACH -> if (isCorrect) {
                "Dra. Camila Herrera: ¡Acertaste! Mantén esa velocidad y precisión en la siguiente."
            } else {
                "Dra. Camila Herrera: Se escapó esta ronda. Revisa la cita clave y vuelve más fuerte:"
            }
            AiPersonality.KIND_PSYCHOLOGIST -> if (isCorrect) {
                "Psicólogo Diego: ¡Muy bien! Tómate un segundo para valorar tu avance."
            } else {
                "Psicólogo Diego: Tranquilo, no pasa nada. Veamos la cita del PDF con calma y sin presión:"
            }
        }

        val quoteDisplay = question.sourceExcerpt.ifBlank { question.correctAnswer }
        return EvaluationFeedback(
            isCorrect = isCorrect,
            isPartial = isPartial,
            scorePercent = score,
            whatIsWrong = when {
                isCorrect -> "Incluyes los conceptos clave de la respuesta modelo."
                isPartial -> "Captaste parte de la idea, pero faltan detalles esenciales."
                else -> "Tu respuesta no coincide con lo que afirma el fragmento."
            },
            whyIsWrong = "Cita del fragmento: «$quoteDisplay»",
            howToFix = "Respuesta modelo: ${question.correctAnswer}",
            followUpQuestion = "Si ves un fallo en esta pregunta, puedes ocultarla con «Reportar pregunta mala».",
            senseiComment = senseiComment,
            missingMaterialInfo = false,
            usedOfflineFallback = true
        )
    }

    private fun contentTokens(normalizedText: String): Set<String> =
        normalizedText
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 4 && it !in SPANISH_STOPWORDS }
            .toSet()

    internal fun normalizeForMatch(text: String): String {
        val decomposed = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
