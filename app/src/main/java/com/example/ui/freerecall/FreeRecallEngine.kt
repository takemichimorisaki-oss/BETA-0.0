package com.example.ui.freerecall

import com.example.data.ai.GeminiRequestPriority
import com.example.data.ai.SenseiAiService
import com.example.data.local.ConceptEntity
import com.example.data.local.PdfChunkEntity
import com.example.data.local.PdfWithTopics
import com.example.data.local.SenseiDao
import com.example.data.pdf.PdfContextRetriever
import com.example.data.util.TruncatedJsonRepair
import com.example.model.AiPersonality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class FreeRecallEngine(
    private val dao: SenseiDao,
    private val aiService: SenseiAiService
) {
    companion object {
        private const val MAX_FRAGMENT_CHARS = 18_000
        private const val MAX_FOLLOW_UP_QUESTIONS = 3
        private const val MIN_USABLE_TEXT_CHARS = 40
        private const val COMPARE_TIMEOUT_MS = 45_000L

        private val OCR_BLOCK_REGEX = Regex(
            """\[OCR Pág\.\s*(\d+)(?:\s*-\s*SOLO IMAGEN)?\]\s*\r?\n(.*?)\r?\n\[/OCR Pág\.\s*\1\]""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )

        private val PLACEHOLDER_REGEX = Regex(
            """\[Páginas\s+\d+\s*[–-]\s*\d+\s+(?:con contenido visual o escaneado\.[^\]\r\n]*|disponibles localmente\.)\]""",
            RegexOption.IGNORE_CASE
        )

        private val STOP_WORDS = setOf(
            "para", "como", "cual", "cuales", "donde", "cuando", "sobre", "entre",
            "segun", "este", "esta", "estos", "estas", "tiene", "tienen", "puede",
            "pueden", "desde", "hasta", "porque", "pero", "sino", "mas", "menos",
            "todo", "toda", "todos", "todas", "uno", "una", "unos", "unas", "del",
            "las", "los", "que", "con", "por", "sin", "sus", "ese", "esa", "esos",
            "esas", "son", "fue", "fueron", "era", "eran", "ser", "estar", "hay"
        )
    }

    private val pointSchema = Schema.obj(
        properties = mapOf(
            "text" to Schema.string("Descripción clara, concisa y fiel al fragmento del PDF."),
            "documentTitle" to Schema.string("Título exacto del documento PDF proporcionado."),
            "page" to Schema.integer("Número exacto de página dentro del rango del fragmento."),
            "quote" to Schema.string("Cita literal breve (máx. 180 caracteres) copiada del fragmento que respalda este punto.")
        )
    )

    private val followUpQuestionSchema = Schema.obj(
        properties = mapOf(
            "questionText" to Schema.string("Pregunta corta y clara sobre un error, dato incompleto u omisión detectada."),
            "expectedAnswer" to Schema.string("Respuesta precisa de 1 a 2 frases basada SOLO en el fragmento."),
            "sourceDocumentTitle" to Schema.string("Título exacto del documento PDF."),
            "sourcePage" to Schema.integer("Número exacto de página dentro del fragmento."),
            "sourceQuote" to Schema.string("Cita literal breve del fragmento que respalda la respuesta correcta."),
            "targetIssue" to Schema.string("Qué error u omisión específica refuerza esta pregunta.")
        )
    )

    private val comparisonSchema = Schema.obj(
        properties = mapOf(
            "gradeOutOf10" to Schema.integer("Nota entera de 1 a 10 basada SOLO en el texto inicial del estudiante comparado con el fragmento."),
            "summaryFeedback" to Schema.string("Resumen breve y constructivo (1 a 3 frases) de cómo estuvo el recuerdo activo."),
            "correctPoints" to Schema.array(
                items = pointSchema,
                description = "Ideas que el estudiante recordó correctamente según el fragmento."
            ),
            "incompletePoints" to Schema.array(
                items = pointSchema,
                description = "Ideas que mencionó de forma parcial o a las que les faltan detalles clave del fragmento."
            ),
            "errorPoints" to Schema.array(
                items = pointSchema,
                description = "Afirmaciones incorrectas o que contradicen lo que dice el fragmento."
            ),
            "forgottenPoints" to Schema.array(
                items = pointSchema,
                description = "Ideas importantes presentes en el fragmento que el estudiante omitió por completo."
            ),
            "followUpQuestions" to Schema.array(
                items = followUpQuestionSchema,
                description = "Exactamente 3 preguntas enfocadas SOLO en errores, incompletos u omisiones. Si NO hubo ningún fallo, incompleto ni olvido, devuelve una lista vacía []."
            )
        )
    )

    suspend fun loadSectionOptionsForPdf(pdfWithTopics: PdfWithTopics): List<FreeRecallSectionOption> =
        withContext(Dispatchers.IO) {
            val pdfId = pdfWithTopics.pdf.id
            val chunks = dao.getChunksForPdfOnce(pdfId)
                .filter { stripPlaceholders(it.contentText).length >= MIN_USABLE_TEXT_CHARS }
            val result = mutableListOf<FreeRecallSectionOption>()

            val groupedByChapter = chunks
                .groupBy { it.chapterTitle.trim().ifBlank { "Páginas ${it.startPage}–${it.endPage}" } }
                .entries
                .toList()

            if (groupedByChapter.size > 1) {
                groupedByChapter.forEachIndexed { idx, (chapter, list) ->
                    val minP = list.minOf { it.startPage }.coerceAtLeast(1)
                    val maxP = list.maxOf { it.endPage }.coerceAtLeast(minP)
                    result.add(
                        FreeRecallSectionOption(
                            key = "ch_${idx}_${minP}_${maxP}",
                            label = chapter.take(44),
                            startPage = minP,
                            endPage = maxP
                        )
                    )
                }
            } else {
                val concepts = dao.getConceptsForPdfOnce(pdfId)
                if (concepts.size >= 4) {
                    val windows = concepts
                        .groupBy { ((it.startPage - 1).coerceAtLeast(0)) / 5 }
                        .toSortedMap()
                    if (windows.size > 1) {
                        windows.forEach { (winIdx, list) ->
                            val minP = list.minOf { it.startPage }.coerceAtLeast(1)
                            val maxP = list.maxOf { it.endPage }.coerceAtLeast(minP)
                            val sampleName = list.first().conceptName.take(28)
                            result.add(
                                FreeRecallSectionOption(
                                    key = "sec_${winIdx}_${minP}_${maxP}",
                                    label = "$sampleName (Págs. $minP–$maxP)",
                                    startPage = minP,
                                    endPage = maxP
                                )
                            )
                        }
                    }
                }
            }
            result
        }

    suspend fun buildFragment(
        pdfWithTopics: PdfWithTopics,
        selectionMode: FreeRecallSelectionMode,
        selectedTopicId: Long?,
        selectedSection: FreeRecallSectionOption?,
        startPageInput: Int,
        endPageInput: Int
    ): Result<FreeRecallFragment> = withContext(Dispatchers.IO) {
        val pdf = pdfWithTopics.pdf
        val docTitle = pdf.title.ifBlank { pdf.originalFileName }.ifBlank { "Documento PDF" }
        val maxPage = pdf.pageCount.coerceAtLeast(1)

        val chunks = dao.getChunksForPdfOnce(pdf.id)
        val concepts = dao.getConceptsForPdfOnce(pdf.id)

        val (targetStart, targetEnd, label, topicId, topicName) = when (selectionMode) {
            FreeRecallSelectionMode.BY_PAGE_RANGE -> {
                if (startPageInput < 1 || endPageInput < 1) {
                    return@withContext Result.failure(IllegalArgumentException("Las páginas deben ser mayores o iguales a 1."))
                }
                if (startPageInput > endPageInput) {
                    return@withContext Result.failure(IllegalArgumentException("La página inicial no puede ser mayor que la final."))
                }
                if (startPageInput > maxPage) {
                    return@withContext Result.failure(IllegalArgumentException("Este PDF tiene solo $maxPage página(s)."))
                }
                val clampedEnd = endPageInput.coerceAtMost(maxPage)
                val resolvedTopic = pdfWithTopics.topics.firstOrNull { it.id == selectedTopicId }
                    ?: pdfWithTopics.topics.firstOrNull()
                FragmentSelectionTuple(
                    start = startPageInput,
                    end = clampedEnd,
                    label = if (startPageInput == clampedEnd) "Pág. $startPageInput" else "Págs. $startPageInput–$clampedEnd",
                    topicId = resolvedTopic?.id,
                    topicName = resolvedTopic?.name ?: docTitle
                )
            }

            FreeRecallSelectionMode.BY_TOPIC -> {
                val resolvedTopic = pdfWithTopics.topics.firstOrNull { it.id == selectedTopicId }
                    ?: pdfWithTopics.topics.firstOrNull()
                if (selectedSection != null) {
                    FragmentSelectionTuple(
                        start = selectedSection.startPage.coerceIn(1, maxPage),
                        end = selectedSection.endPage.coerceIn(selectedSection.startPage.coerceIn(1, maxPage), maxPage),
                        label = selectedSection.label,
                        topicId = resolvedTopic?.id,
                        topicName = resolvedTopic?.name ?: selectedSection.label
                    )
                } else {
                    val minChunkPage = chunks.minOfOrNull { it.startPage }?.coerceAtLeast(1) ?: 1
                    val maxChunkPage = chunks.maxOfOrNull { it.endPage }?.coerceAtLeast(minChunkPage) ?: maxPage
                    FragmentSelectionTuple(
                        start = minChunkPage.coerceIn(1, maxPage),
                        end = maxChunkPage.coerceIn(1, maxPage),
                        label = resolvedTopic?.name ?: "Todo el documento",
                        topicId = resolvedTopic?.id,
                        topicName = resolvedTopic?.name ?: docTitle
                    )
                }
            }
        }

        val rawBlocks = extractPageBlocksInRange(chunks, targetStart, targetEnd)
        if (rawBlocks.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException(
                    "No hay texto extraído en las páginas $targetStart–$targetEnd de \"$docTitle\". Elige otro rango o extrae texto/OCR primero en Biblioteca."
                )
            )
        }

        val sb = StringBuilder()
        var actualMinPage = Int.MAX_VALUE
        var actualMaxPage = 0
        var truncated = false
        val includedBlocks = mutableListOf<FreeRecallPageBlock>()

        for (block in rawBlocks) {
            val header = "\n[Documento: $docTitle | Pág. ${block.pageNumber}]\n"
            val remaining = MAX_FRAGMENT_CHARS - sb.length - header.length
            if (remaining <= 120) {
                truncated = true
                break
            }
            val body = if (block.text.length > remaining) {
                truncated = true
                block.text.take(remaining).trim()
            } else {
                block.text.trim()
            }
            if (body.isNotBlank()) {
                sb.append(header).append(body).append('\n')
                includedBlocks.add(FreeRecallPageBlock(block.pageNumber, body))
                actualMinPage = minOf(actualMinPage, block.pageNumber)
                actualMaxPage = maxOf(actualMaxPage, block.pageNumber)
            }
        }

        val finalText = sb.toString().trim()
        if (finalText.length < MIN_USABLE_TEXT_CHARS) {
            return@withContext Result.failure(
                IllegalStateException(
                    "El fragmento seleccionado tiene muy poco texto legible. Prueba con otro rango de páginas o tema."
                )
            )
        }

        val finalStart = if (actualMinPage == Int.MAX_VALUE) targetStart else actualMinPage
        val finalEnd = if (actualMaxPage <= 0) targetEnd else actualMaxPage

        val overlappingConceptIds = concepts
            .filter { concept -> concept.startPage <= finalEnd && concept.endPage >= finalStart }
            .map { it.id }

        Result.success(
            FreeRecallFragment(
                pdfId = pdf.id,
                documentTitle = docTitle,
                startPage = finalStart,
                endPage = finalEnd,
                topicId = topicId,
                topicName = topicName,
                selectionLabel = label,
                pageBlocks = includedBlocks,
                formattedTextForAi = finalText,
                matchedConceptIds = overlappingConceptIds,
                isTruncated = truncated
            )
        )
    }

    private data class FragmentSelectionTuple(
        val start: Int,
        val end: Int,
        val label: String,
        val topicId: Long?,
        val topicName: String
    )

    private fun extractPageBlocksInRange(
        chunks: List<PdfChunkEntity>,
        startPage: Int,
        endPage: Int
    ): List<FreeRecallPageBlock> {
        val pageMap = sortedMapOf<Int, StringBuilder>()

        for (chunk in chunks.sortedBy { it.startPage }) {
            if (chunk.endPage < startPage || chunk.startPage > endPage) continue
            val raw = chunk.contentText
            if (raw.isBlank()) continue

            val ocrMatches = OCR_BLOCK_REGEX.findAll(raw).toList()
            if (ocrMatches.isNotEmpty()) {
                for (m in ocrMatches) {
                    val p = m.groupValues[1].toIntOrNull() ?: continue
                    if (p !in startPage..endPage) continue
                    val body = stripPlaceholders(m.groupValues[2]).trim()
                    if (body.length >= 15) {
                        pageMap.getOrPut(p) { StringBuilder() }.appendLine(body)
                    }
                }
                val nonOcr = stripPlaceholders(OCR_BLOCK_REGEX.replace(raw, " ")).trim()
                if (nonOcr.length >= MIN_USABLE_TEXT_CHARS) {
                    val targetP = chunk.startPage.coerceIn(startPage, endPage)
                    pageMap.getOrPut(targetP) { StringBuilder() }.appendLine(nonOcr)
                }
            } else {
                val cleaned = stripPlaceholders(raw).trim()
                if (cleaned.length >= MIN_USABLE_TEXT_CHARS) {
                    val targetP = chunk.startPage.coerceIn(startPage, endPage)
                    pageMap.getOrPut(targetP) { StringBuilder() }.appendLine(cleaned)
                }
            }
        }

        return pageMap.entries
            .map { (p, sb) -> FreeRecallPageBlock(p, sb.toString().trim()) }
            .filter { it.text.length >= 15 }
    }

    private fun stripPlaceholders(text: String): String {
        return text
            .replace(PLACEHOLDER_REGEX, " ")
            .replace(Regex("""\[/?OCR Pág\.[^\]]*]""", RegexOption.IGNORE_CASE), " ")
            .trim()
    }

    /**
     * Executes AT MOST ONE Gemini call via [SenseiAiService.runSingleCall] (through
     * GeminiRateLimiterQueue) comparing the user's memory text ONLY against [fragment].
     * On failure, returns Result.failure with a user-friendly Spanish message so the UI
     * preserves the user's text and displays "Reintentar".
     */
    suspend fun compareWithGemini(
        fragment: FreeRecallFragment,
        userMemoryText: String,
        personality: AiPersonality,
        profanityIntensity: Int
    ): Result<FreeRecallComparisonResult> {
        val cleanMemory = userMemoryText.trim()
        if (cleanMemory.length < 10) {
            return Result.failure(
                IllegalArgumentException("Escribe al menos una frase sobre lo que recuerdas antes de comparar.")
            )
        }

        return try {
            val sysInstruction = content {
                text(
                    buildString {
                        appendLine("Eres un evaluador académico estricto de Recuerdo Activo.")
                        appendLine(
                            aiService.buildPersonalityPersonaText(
                                personality = personality,
                                profanityIntensity = profanityIntensity,
                                surfaceLabel = "evaluación de recuerdo activo"
                            )
                        )
                        appendLine()
                        appendLine("REGLAS OBLIGATORIAS:")
                        appendLine("1. Compara el TEXTO DEL ESTUDIANTE ÚNICA Y EXCLUSIVAMENTE con el FRAGMENTO DEL PDF entregado.")
                        appendLine("2. PROHIBIDO inventar, suponer o añadir datos, fechas, cifras, nombres o definiciones que NO estén en el fragmento.")
                        appendLine("3. Cada punto en correctPoints, incompletePoints, errorPoints y forgottenPoints DEBE indicar:")
                        appendLine("   - documentTitle: exactamente \"${fragment.documentTitle}\"")
                        appendLine("   - page: un número entero entre ${fragment.startPage} y ${fragment.endPage} donde aparece el dato.")
                        appendLine("   - quote: una cita literal breve tomada del fragmento.")
                        appendLine("4. Da gradeOutOf10 (entero 1..10) basado SOLO en el texto inicial del estudiante.")
                        appendLine("5. followUpQuestions:")
                        appendLine("   - Si errorPoints, forgottenPoints o incompletePoints tiene al menos 1 elemento, genera EXACTAMENTE 3 preguntas cortas y claras SOLO sobre lo que falló, quedó incompleto u olvidó.")
                        appendLine("   - Si NO hay ningún error, incompleto ni olvido, devuelve followUpQuestions como lista vacía [].")
                        appendLine("6. Responde siempre en español y siguiendo el esquema JSON exacto.")
                    }
                )
            }

            val model = aiService.createJsonModel(
                modelName = "gemini-3.5-flash-lite",
                level = ThinkingLevel.LOW,
                schema = comparisonSchema,
                maxTokens = 8192,
                systemInstruction = sysInstruction
            )

            val prompt = buildString {
                appendLine("=== FRAGMENTO DEL PDF ===")
                appendLine("Documento: ${fragment.documentTitle}")
                appendLine("Rango de páginas: ${fragment.startPage} a ${fragment.endPage}")
                appendLine(fragment.formattedTextForAi)
                appendLine()
                appendLine("=== TEXTO DEL ESTUDIANTE (ESCRITO DE MEMORIA, SIN VER EL PDF) ===")
                appendLine(cleanMemory.take(6_000))
                appendLine()
                appendLine("Compara el texto del estudiante SOLO contra el fragmento anterior. No inventes información fuera del fragmento.")
            }

            val rawJson = aiService.runSingleCall(
                model = model,
                operationName = "recuerdo_activo_comparar",
                priority = GeminiRequestPriority.INTERACTIVE,
                timeoutMs = COMPARE_TIMEOUT_MS
            ) { gm ->
                gm.generateContent(prompt).text ?: ""
            }

            if (rawJson.isBlank()) {
                return Result.failure(IllegalStateException("Gemini devolvió una respuesta vacía. Tu texto sigue guardado; pulsa Reintentar."))
            }

            val parsed = parseAndValidateComparisonJson(rawJson, fragment)
            Result.success(parsed)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Result.failure(IllegalStateException(aiService.toFriendlySpanishError(e), e))
        }
    }

    internal fun parseAndValidateComparisonJson(
        rawJson: String,
        fragment: FreeRecallFragment
    ): FreeRecallComparisonResult {
        val json = try {
            JSONObject(rawJson)
        } catch (_: Exception) {
            TruncatedJsonRepair.repairAndParseObject(rawJson)
                ?: throw IllegalStateException("No se pudo interpretar la respuesta de Gemini. Reintenta.")
        }

        val normalizedFullFragment = PdfContextRetriever.normalizeSpanish(fragment.formattedTextForAi)

        fun parsePoints(key: String): List<FreeRecallPoint> {
            val arr = json.optJSONArray(key) ?: JSONArray()
            val out = mutableListOf<FreeRecallPoint>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val text = obj.optString("text", "").trim()
                if (text.length < 4) continue
                val rawPage = obj.optInt("page", fragment.startPage)
                val safePage = rawPage.coerceIn(fragment.startPage, fragment.endPage)
                val quote = obj.optString("quote", "").trim().take(220)
                // Grounding guard: keep points whose quote or content is anchored in the fragment
                val anchored = isGroundedInFragment(
                    quote = quote,
                    text = text,
                    normalizedFragment = normalizedFullFragment
                )
                if (anchored) {
                    out.add(
                        FreeRecallPoint(
                            text = text,
                            documentTitle = fragment.documentTitle,
                            page = safePage,
                            quote = quote
                        )
                    )
                }
            }
            return out
        }

        val correct = parsePoints("correctPoints")
        val incomplete = parsePoints("incompletePoints")
        val errors = parsePoints("errorPoints")
        val forgotten = parsePoints("forgottenPoints")

        val hasAnyIssues = incomplete.isNotEmpty() || errors.isNotEmpty() || forgotten.isNotEmpty()
        val rawQuestions = json.optJSONArray("followUpQuestions") ?: JSONArray()
        val parsedQuestions = mutableListOf<FreeRecallFollowUpQuestion>()

        if (hasAnyIssues) {
            for (i in 0 until rawQuestions.length()) {
                if (parsedQuestions.size >= MAX_FOLLOW_UP_QUESTIONS) break
                val obj = rawQuestions.optJSONObject(i) ?: continue
                val qText = obj.optString("questionText", "").trim()
                val expected = obj.optString("expectedAnswer", "").trim()
                if (qText.length < 6 || expected.length < 3) continue
                val qPage = obj.optInt("sourcePage", fragment.startPage)
                    .coerceIn(fragment.startPage, fragment.endPage)
                val qQuote = obj.optString("sourceQuote", "").trim().take(220)
                val targetIssue = obj.optString("targetIssue", "Refuerzo de fallo u omisión").trim()
                if (isGroundedInFragment(qQuote, expected, normalizedFullFragment)) {
                    parsedQuestions.add(
                        FreeRecallFollowUpQuestion(
                            id = parsedQuestions.size + 1,
                            questionText = qText,
                            expectedAnswer = expected,
                            sourceDocumentTitle = fragment.documentTitle,
                            sourcePage = qPage,
                            sourceQuote = qQuote,
                            targetIssue = targetIssue
                        )
                    )
                }
            }

            // Guarantee up to 3 grounded questions directly from detected issues if AI returned fewer
            if (parsedQuestions.size < MAX_FOLLOW_UP_QUESTIONS) {
                val fallbackPool = errors + forgotten + incomplete
                for (pt in fallbackPool) {
                    if (parsedQuestions.size >= MAX_FOLLOW_UP_QUESTIONS) break
                    val alreadyCovered = parsedQuestions.any {
                        it.sourcePage == pt.page && it.targetIssue.equals(pt.text, ignoreCase = true)
                    }
                    if (!alreadyCovered) {
                        parsedQuestions.add(
                            FreeRecallFollowUpQuestion(
                                id = parsedQuestions.size + 1,
                                questionText = "Según ${fragment.documentTitle} (Pág. ${pt.page}), ¿qué precisa o establece el texto sobre: \"${pt.text.take(90)}\"?",
                                expectedAnswer = pt.quote.ifBlank { pt.text },
                                sourceDocumentTitle = fragment.documentTitle,
                                sourcePage = pt.page,
                                sourceQuote = pt.quote.ifBlank { pt.text },
                                targetIssue = pt.text
                            )
                        )
                    }
                }
            }
        }

        val rawGrade = json.optInt("gradeOutOf10", 5).coerceIn(1, 10)
        // If there were zero issues and at least one correct point, ensure grade >= 9
        val safeGrade = if (!hasAnyIssues && correct.isNotEmpty() && rawGrade < 9) 9 else rawGrade
        val summary = json.optString("summaryFeedback", "").trim().ifBlank {
            if (safeGrade >= 7) {
                "Buen recuerdo activo del fragmento. Revisa los puntos pendientes para fijarlos mejor."
            } else {
                "Tu base inicial necesita refuerzo en los errores y omisiones señalados del PDF."
            }
        }

        return FreeRecallComparisonResult(
            gradeOutOf10 = safeGrade,
            summaryFeedback = summary,
            correctPoints = correct,
            incompletePoints = incomplete,
            errorPoints = errors,
            forgottenPoints = forgotten,
            followUpQuestions = if (hasAnyIssues) parsedQuestions.take(MAX_FOLLOW_UP_QUESTIONS) else emptyList(),
            documentTitle = fragment.documentTitle,
            pageRangeLabel = fragment.pageRangeLabel,
            pdfId = fragment.pdfId,
            primaryTopicId = fragment.topicId,
            primaryTopicName = fragment.topicName
        )
    }

    private fun isGroundedInFragment(
        quote: String,
        text: String,
        normalizedFragment: String
    ): Boolean {
        val candidate = quote.ifBlank { text }
        val tokens = meaningfulTokens(candidate)
        if (tokens.isEmpty()) return false
        val hits = tokens.count { it in normalizedFragment }
        val required = when {
            tokens.size <= 2 -> 1
            tokens.size <= 5 -> 2
            else -> (tokens.size * 0.35).toInt().coerceAtLeast(2)
        }
        return hits >= required
    }

    fun evaluateFollowUpLocally(
        question: FreeRecallFollowUpQuestion,
        userAnswer: String
    ): FreeRecallFollowUpResult {
        val cleanAnswer = userAnswer.trim()
        val refTokens = meaningfulTokens("${question.expectedAnswer} ${question.sourceQuote}")
        val ansTokens = meaningfulTokens(cleanAnswer).toSet()

        val ratio = if (refTokens.isEmpty()) {
            if (cleanAnswer.length >= 12) 0.5 else 0.0
        } else {
            val hits = refTokens.count { it in ansTokens }
            hits.toDouble() / refTokens.size.toDouble()
        }

        return when {
            ratio >= 0.45 -> FreeRecallFollowUpResult(
                question = question,
                userAnswer = cleanAnswer,
                verdict = FreeRecallFollowUpVerdict.CORRECT,
                feedback = "Coincide con la idea clave del fragmento. Si usaste sinónimos, puedes confirmar abajo.",
                isCorrect = true
            )
            ratio >= 0.2 -> FreeRecallFollowUpResult(
                question = question,
                userAnswer = cleanAnswer,
                verdict = FreeRecallFollowUpVerdict.PARTIAL,
                feedback = "Acertaste parte de la idea, pero faltan detalles clave. Compáralo con la cita del PDF y decide si la dominabas.",
                isCorrect = false
            )
            else -> FreeRecallFollowUpResult(
                question = question,
                userAnswer = cleanAnswer,
                verdict = FreeRecallFollowUpVerdict.INCORRECT,
                feedback = "No coincide con los términos clave del fragmento. Revisa la respuesta esperada y la cita de la página.",
                isCorrect = false
            )
        }
    }

    private fun meaningfulTokens(input: String): List<String> {
        return PdfContextRetriever.normalizeSpanish(input)
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 4 && it !in STOP_WORDS }
            .distinct()
    }
}
