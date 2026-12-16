package com.example.ui.guidedclass

import android.content.Context
import android.graphics.Bitmap
import com.example.data.ai.DailyQuotaExhaustedException
import com.example.data.ai.GeminiRateLimiterQueue
import com.example.data.ai.GeminiRequestPriority
import com.example.data.ai.SenseiAiService
import com.example.data.ai.configureAppCheck
import com.example.data.local.PdfChunkEntity
import com.example.data.local.PdfDocumentEntity
import com.example.data.local.SenseiDao
import com.example.data.pdf.PdfVaultManager
import com.example.data.util.AppDiagnosticLogger
import com.example.model.AiPersonality
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private const val TAG = "GuidedClassGenerator"
private const val PRIMARY_CLASS_TIMEOUT_MS = 38_000L
private const val FALLBACK_CLASS_TIMEOUT_MS = 45_000L
private const val MAX_JSON_RETRIES = 2

class GuidedClassGenerator(
    private val appContext: Context,
    private val dao: SenseiDao,
    private val pdfVault: PdfVaultManager,
    private val aiService: SenseiAiService,
    private val progressStore: GuidedClassProgressStore
) {

    private val classSchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "steps" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "title" to Schema.string("Título claro y corto de esta parte para el pizarrón"),
                            "keyIdeas" to Schema.array(
                                Schema.string(),
                                "De 3 a 5 ideas clave breves sacadas estrictamente del PDF"
                            ),
                            "formulasOrRules" to Schema.array(
                                Schema.string(),
                                "Fórmulas, ecuaciones, definiciones exactas o reglas presentes en esta sección del PDF (lista vacía si no hay)"
                            ),
                            "boardSummaryNote" to Schema.string("Nota corta de referencia al PDF, ej. 'Págs. 3-4'"),
                            "diagramType" to Schema.enumeration(
                                listOf("NONE", "FLOW_STEPS", "CONCEPT_CARDS", "COMPARISON_TABLE", "PROCESS_ARROWS")
                            ),
                            "diagramTitle" to Schema.string("Título breve del esquema o tabla para el pizarrón"),
                            "diagramNodes" to Schema.array(
                                items = Schema.obj(
                                    properties = mapOf(
                                        "label" to Schema.string("Etiqueta corta del cuadro o nodo"),
                                        "detail" to Schema.string("Explicación breve dentro del cuadro")
                                    )
                                ),
                                description = "De 2 a 4 nodos para esquemas FLOW_STEPS, CONCEPT_CARDS o PROCESS_ARROWS"
                            ),
                            "tableLeftHeader" to Schema.string("Encabezado columna izquierda si diagramType=COMPARISON_TABLE"),
                            "tableRightHeader" to Schema.string("Encabezado columna derecha si diagramType=COMPARISON_TABLE"),
                            "tableRows" to Schema.array(
                                items = Schema.obj(
                                    properties = mapOf(
                                        "left" to Schema.string("Elemento o criterio"),
                                        "right" to Schema.string("Característica o contraste según el PDF")
                                    )
                                ),
                                description = "Filas de tabla si diagramType=COMPARISON_TABLE"
                            ),
                            "sourcePage1Based" to Schema.integer("Número de página 1-based del PDF al que corresponde esta parte"),
                            "hasVisualInPdf" to Schema.boolean("true si esa página del PDF contiene una figura, gráfica, tabla o diagrama útil para mostrar directamente en el pizarrón"),
                            "toshiroExplanation" to Schema.string("Explicación completa del docente en español: didáctica, paso a paso, de lo simple a lo complejo, con ejemplo o analogía concreta del PDF"),
                            "checkpointQuestion" to Schema.string("Pregunta de verificación breve basada SOLO en esta parte del PDF para pausar y comprobar si el estudiante entendió (pon cadena vacía '' en partes de transición y pregunta en al menos 3 partes importantes)"),
                            "expectedAnswerHint" to Schema.string("Respuesta correcta esperada según el PDF (cadena vacía si checkpointQuestion está vacío)")
                        )
                    ),
                    description = "Secuencia ordenada de 5 a 9 partes para impartir la clase completa del PDF"
                )
            )
        )
    }

    private val checkpointEvalSchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "verdict" to Schema.enumeration(listOf("CORRECT", "PARTIAL", "INCORRECT")),
                "spokenFeedback" to Schema.string("Reacción inmediata del docente en español para decir en voz alta y texto: si acierta, felicita con tu estilo; si es parcial o incorrecta, corrige con claridad y rigor"),
                "boardCorrectionTitle" to Schema.string("Título corto para el pizarrón si hay que aclarar o corregir (cadena vacía si verdict=CORRECT)"),
                "boardCorrectionSummary" to Schema.string("Explicación breve y precisa basada en el PDF para mostrar en el pizarrón"),
                "remedialExample" to Schema.string("Ejemplo o analogía concreta del PDF que aclara la duda o error"),
                "remedialDiagramType" to Schema.enumeration(listOf("NONE", "FLOW_STEPS", "CONCEPT_CARDS", "COMPARISON_TABLE")),
                "remedialDiagramTitle" to Schema.string("Título breve del esquema aclaratorio"),
                "remedialDiagramNodes" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "label" to Schema.string("Etiqueta corta"),
                            "detail" to Schema.string("Detalle breve")
                        )
                    )
                ),
                "remedialTableRows" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "left" to Schema.string("Tu idea / error"),
                            "right" to Schema.string("Lo que establece el PDF")
                        )
                    )
                )
            )
        )
    }

    private val studentQuestionSchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "answerText" to Schema.string("Respuesta clara del docente basada SOLO en el contenido de los PDFs del tema (advierte si el detalle no aparece en los PDFs)"),
                "notInPdf" to Schema.boolean("true si la pregunta pide algo que NO aparece en los fragmentos del PDF"),
                "boardNoteTitle" to Schema.string("Título corto para anotar en el pizarrón mientras responde"),
                "boardNotePoints" to Schema.array(Schema.string(), "De 1 a 3 puntos clave del PDF que responden la duda"),
                "boardExample" to Schema.string("Ejemplo o analogía breve del PDF si ayuda a entender"),
                "diagramType" to Schema.enumeration(listOf("NONE", "FLOW_STEPS", "CONCEPT_CARDS")),
                "diagramTitle" to Schema.string("Título breve de esquema de apoyo"),
                "diagramNodes" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "label" to Schema.string("Paso o concepto"),
                            "detail" to Schema.string("Explicación corta")
                        )
                    )
                )
            )
        )
    }

    private fun ensureFirebaseReady() {
        val existing = FirebaseApp.getApps(appContext).firstOrNull()
        if (existing == null) {
            val initialized = FirebaseApp.initializeApp(appContext)
                ?: throw IllegalStateException("Firebase no está inicializado en esta compilación.")
            configureAppCheck(appContext, null)
            AppDiagnosticLogger.info(TAG, "FirebaseApp inicializado (${initialized.options.projectId}).")
        }
    }

    private fun buildTwoLayerTutorInstruction(
        tutor: AiPersonality,
        profanityIntensity: Int,
        surfaceLabel: String,
        isLecturePlan: Boolean
    ): Content {
        val baseCommonDocentLayer = buildString {
            append(
                "CAPA 1 — ESTÁNDAR DOCENTE COMÚN (OBLIGATORIO): " +
                    "Actúas como catedrático universitario de alto nivel con rigor científico absoluto en español. " +
                    "Fidelidad total al PDF: utiliza ÚNICAMENTE el contenido de los documentos entregados (texto y/o páginas visuales), " +
                    "citando la página exacta y sin inventar datos, fórmulas, cifras ni definiciones externas; si algo no aparece en el material, dilo explícitamente. " +
                    "Progresión didáctica obligatoria: ve siempre de lo simple a lo complejo, emplea ejemplos concretos o analogías clínicas/prácticas basadas en el PDF."
            )
            if (isLecturePlan) {
                append(
                    " Para cada parte de la clase: (1) organiza lo que va al pizarrón (título, 3-5 ideas clave concisas, fórmulas/reglas si existen y esquema o tabla clara), " +
                        "(2) indica la página 1-based exacta (`sourcePage1Based`) y `hasVisualInPdf`, y " +
                        "(3) redacta `toshiroExplanation` con voz docente natural explicando lo del pizarrón paso a paso."
                )
            }
        }
        val personalityLayer = aiService.buildPersonalityPersonaText(
            personality = tutor,
            profanityIntensity = profanityIntensity,
            surfaceLabel = surfaceLabel
        )
        return content {
            text("$baseCommonDocentLayer\n\nCAPA 2 — PERSONALIDAD DEL TUTOR:\n$personalityLayer")
        }
    }

    private fun createClassModel(
        modelName: String,
        level: ThinkingLevel,
        tutor: AiPersonality,
        profanityIntensity: Int
    ): GenerativeModel {
        ensureFirebaseReady()
        val sysInstruction = buildTwoLayerTutorInstruction(
            tutor = tutor,
            profanityIntensity = profanityIntensity,
            surfaceLabel = "clase guiada en pizarrón",
            isLecturePlan = true
        )
        return Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = classSchema
                maxOutputTokens = 16384
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = sysInstruction
        )
    }

    private fun createInteractiveJsonModel(
        modelName: String,
        level: ThinkingLevel,
        schema: Schema,
        tutor: AiPersonality,
        profanityIntensity: Int
    ): GenerativeModel {
        ensureFirebaseReady()
        val sysInstruction = buildTwoLayerTutorInstruction(
            tutor = tutor,
            profanityIntensity = profanityIntensity,
            surfaceLabel = "preguntas y respuestas en clase guiada",
            isLecturePlan = false
        )
        return Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = sysInstruction
        )
    }

    suspend fun generateOrLoadClassPlan(
        topicId: Long,
        topicName: String,
        pdf: PdfDocumentEntity,
        tutor: AiPersonality = AiPersonality.STRICT_DRILL,
        profanityIntensity: Int,
        isOnline: Boolean,
        forceRegenerate: Boolean = false
    ): Result<GuidedClassPlan> = withContext(Dispatchers.IO) {
        try {
            val dbChunks = dao.getChunksForPdfOnce(pdf.id)
            val workingChunks = if (dbChunks.any { it.contentText.isNotBlank() || it.aiSummary.isNotBlank() }) {
                dbChunks
            } else {
                extractFallbackChunksFromDisk(pdf)
            }

            val hasReadableText = workingChunks.any {
                it.contentText.isNotBlank() || it.aiSummary.isNotBlank()
            }
            val fingerprint = buildFingerprint(pdf, workingChunks, tutor)

            if (!forceRegenerate) {
                progressStore.loadCachedPlan(pdf.id, fingerprint, topicId, topicName)?.let { cached ->
                    return@withContext Result.success(cached.copy(instructor = tutor))
                }
            }

            val sampleBitmaps = if (!hasReadableText || isOnline) {
                renderRepresentativePages(pdf)
            } else {
                emptyList()
            }

            if (!hasReadableText && sampleBitmaps.isEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException(
                        "El archivo \"${pdf.title}\" no tiene texto ni páginas legibles disponibles. Verifica en Biblioteca si se importó correctamente."
                    )
                )
            }

            if (!isOnline) {
                if (!hasReadableText) {
                    return@withContext Result.failure(
                        IllegalStateException(
                            "\"${pdf.title}\" no tiene texto extraído disponible sin conexión (puede ser un PDF escaneado). Conéctate a internet para que ${tutor.characterName} analice las páginas o procésalo en Biblioteca."
                        )
                    )
                }
                val localPlan = buildLocalGuidedClassPlan(
                    topicId = topicId,
                    topicName = topicName,
                    pdf = pdf,
                    chunks = workingChunks,
                    tutor = tutor,
                    warningBanner = "Modo sin conexión: ${tutor.characterName} imparte la clase usando el contenido local guardado de tu PDF."
                )
                progressStore.saveCachedPlan(localPlan, fingerprint)
                return@withContext Result.success(localPlan)
            }

            // Online AI generation with automatic retry, truncated-JSON repair, and model fallback
            val aiAttempt = tryGenerateWithAi(
                topicId = topicId,
                topicName = topicName,
                pdf = pdf,
                chunks = workingChunks,
                sampleBitmaps = sampleBitmaps,
                tutor = tutor,
                profanityIntensity = profanityIntensity
            )

            if (aiAttempt.isSuccess) {
                val plan = aiAttempt.getOrThrow()
                progressStore.saveCachedPlan(plan, fingerprint)
                return@withContext Result.success(plan)
            }

            val aiError = aiAttempt.exceptionOrNull() ?: IllegalStateException("Error de IA")
            val technicalDetail = aiService.toFriendlySpanishError(aiError)
            AppDiagnosticLogger.warn(
                TAG,
                "Fallo IA en Dar la clase para '${pdf.title}' con ${tutor.characterName}: $technicalDetail",
                aiError
            )

            if (hasReadableText) {
                val localFallback = buildLocalGuidedClassPlan(
                    topicId = topicId,
                    topicName = topicName,
                    pdf = pdf,
                    chunks = workingChunks,
                    tutor = tutor,
                    warningBanner = "Reconectando con tu tutor… Mostrando guía local del PDF mientras vuelve la señal."
                )
                return@withContext Result.success(localFallback)
            }

            return@withContext Result.failure(
                IllegalStateException("Reconectando con tu tutor… Revisa 'Ver registros' si el problema persiste.")
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppDiagnosticLogger.error(TAG, "Error inesperado preparando clase de '${pdf.title}'", e)
            return@withContext Result.failure(
                IllegalStateException("No se pudo preparar la clase para \"${pdf.title}\". Revisa 'Ver registros' para más detalles.")
            )
        }
    }

    private suspend fun tryGenerateWithAi(
        topicId: Long,
        topicName: String,
        pdf: PdfDocumentEntity,
        chunks: List<PdfChunkEntity>,
        sampleBitmaps: List<Bitmap>,
        tutor: AiPersonality,
        profanityIntensity: Int
    ): Result<GuidedClassPlan> {
        return try {
            val contextMaterial = buildString {
                if (chunks.isNotEmpty()) {
                    chunks.take(14).forEach { c ->
                        append("=== Fragmento ${c.batchIndex + 1} | Págs. ${c.startPage}-${c.endPage} | ${c.chapterTitle} ===\n")
                        if (c.aiSummary.isNotBlank()) {
                            append("Resumen previo: ").append(c.aiSummary.trim()).append("\n")
                        }
                        val cleanBody = c.contentText.replace(Regex("\\s+"), " ").trim().take(1200)
                        if (cleanBody.isNotBlank()) {
                            append(cleanBody).append("\n")
                        }
                        append("\n")
                    }
                } else {
                    append("(PDF sin texto embebido; analiza exclusivamente las páginas adjuntas como imagen).\n")
                }
            }.take(16_000)

            val promptContent = content {
                text(
                    """
                    Prepara la clase guiada paso a paso como ${tutor.characterName} para el tema "$topicName" basada EXCLUSIVAMENTE en el PDF "${pdf.title}" (${pdf.pageCount} páginas totales).
                    Reglas obligatorias:
                    - Divide el contenido en entre 5 y 8 partes progresivas (de lo simple a lo complejo).
                    - NO inventes información ni ejemplos ajenos al PDF.
                    - Indica siempre `sourcePage1Based` entre ${pdf.rangeStartPage.coerceIn(1, pdf.pageCount)} y ${pdf.rangeEndPage.coerceIn(1, pdf.pageCount)}.
                    - Pon `hasVisualInPdf = true` si en esa página del PDF hay tablas, figuras, fórmulas gráficas o diagramas relevantes que convenga mostrar en el pizarrón.
                    - Cuando no haya imagen en el PDF (o para reforzar la idea), llena `diagramType` (FLOW_STEPS, CONCEPT_CARDS, COMPARISON_TABLE o PROCESS_ARROWS) con nodos/filas breves y claros.
                    - En `toshiroExplanation`, redacta la explicación de ${tutor.characterName} en español paso a paso, citando la página y usando un ejemplo o analogía clínica/concreta del PDF (sé conciso para evitar respuestas demasiado largas).
                    - Incluye `checkpointQuestion` y `expectedAnswerHint` en las partes importantes (al menos 3 partes) basadas SOLO en el PDF; en partes de transición déjalos vacíos ''.

                    Material del PDF:
                    $contextMaterial
                    """.trimIndent()
                )
                sampleBitmaps.take(4).forEach { bmp ->
                    image(bmp)
                }
            }

            val primary = createClassModel("gemini-4-hydrogen", ThinkingLevel.LOW, tutor, profanityIntensity)
            val fallback = createClassModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, tutor, profanityIntensity)

            val steps = runJsonClassWithRetriesAndFallback(primary, fallback, promptContent) { rawJson ->
                val parsed = parseAiClassSteps(rawJson, pdf)
                if (parsed.isEmpty()) {
                    throw IllegalStateException("No se pudieron estructurar los pasos de la clase.")
                }
                parsed
            }

            Result.success(
                GuidedClassPlan(
                    topicId = topicId,
                    topicName = topicName,
                    pdfId = pdf.id,
                    pdfTitle = pdf.title,
                    totalPages = pdf.pageCount.coerceAtLeast(1),
                    steps = steps,
                    generatedWithAi = true,
                    warningBanner = null,
                    instructor = tutor
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun <T> runJsonClassWithRetriesAndFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        promptContent: Content,
        parser: (String) -> T
    ): T {
        val retryDelaysMs = listOf(900L, 1_800L)
        var lastError: Throwable? = null

        for (attempt in 0..MAX_JSON_RETRIES) {
            try {
                val raw = aiService.rateLimiterQueue.execute(
                    operationName = "Clase guiada (primario)",
                    priority = GeminiRequestPriority.INTERACTIVE
                ) {
                    withTimeout(PRIMARY_CLASS_TIMEOUT_MS) {
                        val sb = StringBuilder()
                        primary.generateContentStream(promptContent).collect { chunk ->
                            chunk.text?.let { sb.append(it) }
                        }
                        sb.toString()
                    }
                }
                if (raw.isBlank()) throw IllegalStateException("La IA devolvió una respuesta vacía.")
                return parser(raw)
            } catch (e: CancellationException) {
                if (e !is TimeoutCancellationException) throw e
                lastError = e
                AppDiagnosticLogger.warn(TAG, "Timeout modelo primario (intento ${attempt + 1}/${MAX_JSON_RETRIES + 1})", e)
            } catch (e: DailyQuotaExhaustedException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                val isJsonOrTransient = isJsonOrTruncationFailure(e) || aiService.isTransientAiFailure(e)
                AppDiagnosticLogger.warn(
                    TAG,
                    "Fallo modelo primario (intento ${attempt + 1}/${MAX_JSON_RETRIES + 1}): ${e.message}",
                    e
                )
                if (!isJsonOrTransient || GeminiRateLimiterQueue.isRateLimitFailure(e)) break
            }
            if (attempt < MAX_JSON_RETRIES) {
                delay(retryDelaysMs.getOrElse(attempt) { 1_500L })
            }
        }

        for (attempt in 0..MAX_JSON_RETRIES) {
            try {
                val raw = aiService.rateLimiterQueue.execute(
                    operationName = "Clase guiada (respaldo)",
                    priority = GeminiRequestPriority.INTERACTIVE
                ) {
                    withTimeout(FALLBACK_CLASS_TIMEOUT_MS) {
                        val sb = StringBuilder()
                        fallback.generateContentStream(promptContent).collect { chunk ->
                            chunk.text?.let { sb.append(it) }
                        }
                        sb.toString()
                    }
                }
                if (raw.isBlank()) throw IllegalStateException("El modelo respaldo devolvió una respuesta vacía.")
                return parser(raw)
            } catch (e: CancellationException) {
                if (e !is TimeoutCancellationException) throw e
                lastError = e
                AppDiagnosticLogger.warn(TAG, "Timeout modelo respaldo (intento ${attempt + 1}/${MAX_JSON_RETRIES + 1})", e)
            } catch (e: DailyQuotaExhaustedException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                val isJsonOrTransient = isJsonOrTruncationFailure(e) || aiService.isTransientAiFailure(e)
                AppDiagnosticLogger.warn(
                    TAG,
                    "Fallo modelo respaldo (intento ${attempt + 1}/${MAX_JSON_RETRIES + 1}): ${e.message}",
                    e
                )
                if (!isJsonOrTransient || GeminiRateLimiterQueue.isRateLimitFailure(e)) break
            }
            if (attempt < MAX_JSON_RETRIES) {
                delay(retryDelaysMs.getOrElse(attempt) { 1_500L })
            }
        }

        throw (lastError ?: IllegalStateException("No se pudo obtener una respuesta JSON válida de la IA."))
    }

    private suspend fun runClassWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        promptContent: Content
    ): String {
        try {
            return aiService.rateLimiterQueue.execute(
                operationName = "Audio/Clase (primario)",
                priority = GeminiRequestPriority.INTERACTIVE
            ) {
                withTimeout(PRIMARY_CLASS_TIMEOUT_MS) {
                    val sb = StringBuilder()
                    primary.generateContentStream(promptContent).collect { chunk ->
                        chunk.text?.let { sb.append(it) }
                    }
                    sb.toString()
                }
            }
        } catch (e: TimeoutCancellationException) {
            AppDiagnosticLogger.warn(TAG, "Modelo primario tardó demasiado en Dar la clase; usando respaldo.", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: DailyQuotaExhaustedException) {
            throw e
        } catch (e: Exception) {
            if (!aiService.isTransientAiFailure(e)) {
                throw e
            }
            AppDiagnosticLogger.warn(TAG, "Error transitorio en modelo primario; usando respaldo.", e)
        }

        return aiService.rateLimiterQueue.execute(
            operationName = "Audio/Clase (respaldo)",
            priority = GeminiRequestPriority.INTERACTIVE
        ) {
            withTimeout(FALLBACK_CLASS_TIMEOUT_MS) {
                val sb = StringBuilder()
                fallback.generateContentStream(promptContent).collect { chunk ->
                    chunk.text?.let { sb.append(it) }
                }
                sb.toString()
            }
        }
    }

    private fun isJsonOrTruncationFailure(e: Throwable): Boolean {
        val msg = (e.message ?: "").lowercase()
        return e is org.json.JSONException ||
            "json" in msg ||
            "eof" in msg ||
            "expected end of" in msg ||
            "unterminated" in msg
    }

    private fun parseAiClassSteps(rawJson: String, pdf: PdfDocumentEntity): List<GuidedClassStep> {
        val obj = tryRepairTruncatedJson(rawJson, expectStepsArray = true)
            ?: throw org.json.JSONException("JSON de clase inválido o truncado antes de completar el primer bloque.")
        val arr = obj.optJSONArray("steps") ?: JSONArray()
        val maxP = pdf.pageCount.coerceAtLeast(1)
        return buildList {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val title = item.optString("title").trim().ifBlank { "Parte ${i + 1}" }
                val ideasArr = item.optJSONArray("keyIdeas") ?: JSONArray()
                val ideas = (0 until ideasArr.length())
                    .mapNotNull { ideasArr.optString(it).trim().takeIf(String::isNotEmpty) }
                    .take(6)
                val formulasArr = item.optJSONArray("formulasOrRules") ?: JSONArray()
                val formulas = (0 until formulasArr.length())
                    .mapNotNull { formulasArr.optString(it).trim().takeIf(String::isNotEmpty) }
                    .take(4)
                val nodesArr = item.optJSONArray("diagramNodes") ?: JSONArray()
                val nodes = buildList {
                    for (j in 0 until nodesArr.length()) {
                        val n = nodesArr.optJSONObject(j) ?: continue
                        val label = n.optString("label").trim()
                        val detail = n.optString("detail").trim()
                        if (label.isNotEmpty()) {
                            add(GuidedClassDiagramNode(label, detail))
                        }
                    }
                }.take(5)
                val rowsArr = item.optJSONArray("tableRows") ?: JSONArray()
                val rows = buildList {
                    for (j in 0 until rowsArr.length()) {
                        val r = rowsArr.optJSONObject(j) ?: continue
                        val left = r.optString("left").trim()
                        val right = r.optString("right").trim()
                        if (left.isNotEmpty() || right.isNotEmpty()) {
                            add(GuidedClassTableRow(left, right))
                        }
                    }
                }.take(6)

                val pageRaw = item.optInt("sourcePage1Based", pdf.rangeStartPage)
                val clampedPage = pageRaw.coerceIn(1, maxP)
                val explanation = item.optString("toshiroExplanation").trim()
                if (explanation.isBlank() && ideas.isEmpty()) continue

                var diagType = GuidedClassDiagramType.fromId(item.optString("diagramType"))
                if (diagType == GuidedClassDiagramType.COMPARISON_TABLE && rows.isEmpty() && nodes.isNotEmpty()) {
                    diagType = GuidedClassDiagramType.CONCEPT_CARDS
                }
                if (diagType != GuidedClassDiagramType.NONE &&
                    diagType != GuidedClassDiagramType.COMPARISON_TABLE &&
                    nodes.isEmpty() && ideas.size >= 2
                ) {
                    diagType = GuidedClassDiagramType.FLOW_STEPS
                }
                val finalNodes = if (nodes.isEmpty() && diagType != GuidedClassDiagramType.NONE && diagType != GuidedClassDiagramType.COMPARISON_TABLE) {
                    ideas.take(3).mapIndexed { idx, txt ->
                        GuidedClassDiagramNode("Paso ${idx + 1}", txt)
                    }
                } else {
                    nodes
                }

                val checkpointQ = item.optString("checkpointQuestion").trim()
                val expectedHint = item.optString("expectedAnswerHint").trim()

                add(
                    GuidedClassStep(
                        index = size,
                        title = title,
                        keyIdeas = ideas.ifEmpty { listOf(explanation.take(140)) },
                        formulasOrRules = formulas,
                        boardSummaryNote = item.optString("boardSummaryNote").trim()
                            .ifBlank { "Fuente: ${pdf.title} • Pág. $clampedPage" },
                        diagramType = diagType,
                        diagramTitle = item.optString("diagramTitle").trim()
                            .ifBlank { "Esquema: $title" },
                        diagramNodes = finalNodes,
                        tableHeaders = item.optString("tableLeftHeader", "Concepto").ifBlank { "Concepto" } to
                            item.optString("tableRightHeader", "Detalle").ifBlank { "Detalle" },
                        tableRows = rows,
                        sourcePage1Based = clampedPage,
                        hasVisualInPdf = item.optBoolean("hasVisualInPdf", false),
                        toshiroExplanation = explanation.ifBlank {
                            "Revisa los puntos del pizarrón correspondientes a la página $clampedPage de ${pdf.title}."
                        },
                        checkpointQuestion = checkpointQ,
                        expectedAnswerHint = expectedHint
                    )
                )
            }
        }.let { rawList ->
            if (rawList.any { it.checkpointQuestion.isNotBlank() }) {
                rawList
            } else {
                rawList.mapIndexed { idx, step ->
                    val shouldAsk = idx % 2 == 1 || idx == rawList.lastIndex
                    if (shouldAsk) {
                        step.copy(
                            checkpointQuestion = "Comprobemos esta parte: según el PDF, ¿qué explica \"${step.title}\" y cuál es la idea principal?",
                            expectedAnswerHint = (step.keyIdeas.take(2) + step.formulasOrRules.take(1)).joinToString(" • ")
                        )
                    } else {
                        step
                    }
                }
            }
        }
    }

    private fun extractFallbackChunksFromDisk(pdf: PdfDocumentEntity): List<PdfChunkEntity> {
        val file = File(pdf.localFilePath)
        if (!file.exists()) return emptyList()
        pdfVault.ensurePdfBoxInitialized()
        return runCatching {
            PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
                val maxP = doc.numberOfPages.coerceAtLeast(1)
                val startP = pdf.rangeStartPage.coerceIn(1, maxP)
                val endP = pdf.rangeEndPage.coerceIn(startP, maxP)
                val out = mutableListOf<PdfChunkEntity>()
                val stripper = PDFTextStripper()
                var batchIdx = 0
                var p = startP
                while (p <= endP) {
                    val bEnd = (p + 2).coerceAtMost(endP)
                    stripper.startPage = p
                    stripper.endPage = bEnd
                    val text = stripper.getText(doc)
                        .filter { ch -> ch == '\n' || ch == '\r' || ch == '\t' || (ch.code >= 0x20 && !Character.isSurrogate(ch)) }
                        .trim()
                    if (text.isNotBlank()) {
                        out.add(
                            PdfChunkEntity(
                                pdfId = pdf.id,
                                batchIndex = batchIdx++,
                                startPage = p,
                                endPage = bEnd,
                                chapterTitle = "Páginas $p–$bEnd",
                                contentText = text,
                                aiSummary = "",
                                isAiIndexed = false
                            )
                        )
                    }
                    p = bEnd + 1
                }
                out
            }
        }.getOrDefault(emptyList())
    }

    private suspend fun renderRepresentativePages(pdf: PdfDocumentEntity): List<Bitmap> {
        val maxP = pdf.pageCount.coerceAtLeast(1)
        val startIdx = (pdf.rangeStartPage - 1).coerceIn(0, maxP - 1)
        val endIdx = (pdf.rangeEndPage - 1).coerceIn(startIdx, maxP - 1)
        val span = (endIdx - startIdx).coerceAtLeast(0)
        val indices = listOf(
            startIdx,
            startIdx + span / 3,
            startIdx + (span * 2) / 3,
            endIdx
        ).distinct().take(4)

        return indices.mapNotNull { idx ->
            pdfVault.renderPdfPage(pdf.localFilePath, idx)
        }
    }

    private fun buildLocalGuidedClassPlan(
        topicId: Long,
        topicName: String,
        pdf: PdfDocumentEntity,
        chunks: List<PdfChunkEntity>,
        tutor: AiPersonality = AiPersonality.STRICT_DRILL,
        warningBanner: String
    ): GuidedClassPlan {
        val steps = mutableListOf<GuidedClassStep>()
        val sourceChunks = chunks.filter { it.contentText.isNotBlank() || it.aiSummary.isNotBlank() }
        sourceChunks.take(10).forEachIndexed { idx, chunk ->
            val cleanText = chunk.contentText.replace(Regex("\\s+"), " ").trim()
            val sentences = cleanText.split(Regex("(?<=[.!?])\\s+"))
                .map { it.trim() }
                .filter { it.length >= 18 }

            val keyIdeas = buildList {
                if (chunk.aiSummary.isNotBlank()) {
                    add(chunk.aiSummary.trim())
                }
                sentences.take(4).forEach { s ->
                    if (none { it == s }) add(s.take(180))
                }
            }.ifEmpty {
                listOf(cleanText.take(180).ifBlank { "Revisión de páginas ${chunk.startPage}-${chunk.endPage}." })
            }.take(4)

            val formulas = sentences.filter { s ->
                "=" in s || "→" in s || "fórmula" in s.lowercase() || "regla" in s.lowercase() || "ley " in s.lowercase()
            }.map { it.take(140) }.take(2)

            val mentionsVisual = VISUAL_CUE_REGEX.containsMatchIn(cleanText) || pdf.isSparseOrScanned
            val stepTitle = chunk.chapterTitle
                .takeIf { it.isNotBlank() }
                ?: "Bloque ${idx + 1} (Págs. ${chunk.startPage}–${chunk.endPage})"

            val nodes = keyIdeas.take(3).mapIndexed { nIdx, idea ->
                GuidedClassDiagramNode(
                    label = "Punto ${nIdx + 1}",
                    detail = idea.take(90)
                )
            }

            val explanation = buildString {
                append("Atiende a esta parte: \"$stepTitle\" (páginas ${chunk.startPage} a ${chunk.endPage} de ${pdf.title}). ")
                if (chunk.aiSummary.isNotBlank()) {
                    append("Idea central: ${chunk.aiSummary.trim()} ")
                }
                val bodyPreview = sentences.take(3).joinToString(" ").ifBlank { cleanText.take(360) }
                if (bodyPreview.isNotBlank()) {
                    append("Lo que establece tu documento es lo siguiente: $bodyPreview ")
                }
                append("Comprobación: ¿cómo resumirías este bloque con tus propias palabras sin mirar el pizarrón?")
            }

            val isCheckpointStep = idx % 2 == 1 || idx == sourceChunks.take(10).lastIndex
            val checkpointQ = if (isCheckpointStep) {
                "Antes de seguir: según \"${stepTitle}\" en tu PDF, ¿cuál es la idea clave o regla principal que acabamos de ver?"
            } else ""
            val checkpointHint = if (isCheckpointStep) {
                (keyIdeas.take(2) + formulas.take(1)).joinToString(" • ")
            } else ""

            steps.add(
                GuidedClassStep(
                    index = idx,
                    title = stepTitle,
                    keyIdeas = keyIdeas,
                    formulasOrRules = formulas,
                    boardSummaryNote = "Fuente: ${pdf.title} • Págs. ${chunk.startPage}–${chunk.endPage}",
                    diagramType = if (nodes.size >= 2) GuidedClassDiagramType.FLOW_STEPS else GuidedClassDiagramType.CONCEPT_CARDS,
                    diagramTitle = "Esquema de síntesis • Págs. ${chunk.startPage}–${chunk.endPage}",
                    diagramNodes = nodes,
                    sourcePage1Based = chunk.startPage.coerceIn(1, pdf.pageCount.coerceAtLeast(1)),
                    hasVisualInPdf = mentionsVisual,
                    toshiroExplanation = explanation,
                    checkpointQuestion = checkpointQ,
                    expectedAnswerHint = checkpointHint
                )
            )
        }

        return GuidedClassPlan(
            topicId = topicId,
            topicName = topicName,
            pdfId = pdf.id,
            pdfTitle = pdf.title,
            totalPages = pdf.pageCount.coerceAtLeast(1),
            steps = steps,
            generatedWithAi = false,
            warningBanner = warningBanner,
            instructor = tutor
        )
    }

    suspend fun evaluateClassCheckpointAnswer(
        pdfId: Long,
        topicName: String,
        pdfTitle: String,
        step: GuidedClassStep,
        studentAnswer: String,
        tutor: AiPersonality = AiPersonality.STRICT_DRILL,
        profanityIntensity: Int,
        isOnline: Boolean
    ): GuidedClassAnswerEvaluation = withContext(Dispatchers.IO) {
        val cleanAnswer = studentAnswer.trim()
        val pdfContext = buildRelevantPdfContext(pdfId, step.sourcePage1Based, cleanAnswer)

        if (!isOnline) {
            return@withContext evaluateCheckpointLocally(
                step = step,
                studentAnswer = cleanAnswer,
                pdfContext = pdfContext,
                noticeBanner = "Modo sin conexión: ${tutor.characterName} evaluó tu respuesta comparándola localmente con tu PDF."
            )
        }

        try {
            val prompt = content {
                text(
                    """
                    Estamos en medio de la clase "$topicName" del PDF "$pdfTitle", parte "${step.title}" (Pág. ${step.sourcePage1Based ?: 1}).
                    Pregunta que hizo Prof. ${tutor.characterName} al estudiante:
                    "${step.checkpointQuestion}"

                    Ideas del pizarrón en esta parte:
                    ${step.keyIdeas.joinToString("\n") { "- $it" }}
                    ${if (step.formulasOrRules.isNotEmpty()) "Fórmulas/reglas: ${step.formulasOrRules.joinToString(" | ")}" else ""}
                    Respuesta de referencia del PDF: ${step.expectedAnswerHint.ifBlank { step.keyIdeas.firstOrNull().orEmpty() }}

                    Fragmentos reales del PDF:
                    ${pdfContext.take(7500).ifBlank { step.toshiroExplanation }}

                    Respuesta del estudiante:
                    "$cleanAnswer"

                    Instrucciones obligatorias:
                    1. Evalúa usando ÚNICAMENTE la evidencia del PDF.
                    2. Si verdict = CORRECT: felicita en spokenFeedback con el estilo de ${tutor.characterName} y confirma qué acertó; deja boardCorrectionTitle vacío.
                    3. Si verdict = PARTIAL o INCORRECT: corrige en spokenFeedback manteniendo tu estilo docente, llena boardCorrectionTitle, boardCorrectionSummary, remedialExample (sacado del PDF) y, si ayuda a entender, llena remedialDiagramType (FLOW_STEPS, CONCEPT_CARDS o COMPARISON_TABLE) con nodos o filas breves.
                    """.trimIndent()
                )
            }

            val primary = createInteractiveJsonModel("gemini-4-hydrogen", ThinkingLevel.LOW, checkpointEvalSchema, tutor, profanityIntensity)
            val fallback = createInteractiveJsonModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, checkpointEvalSchema, tutor, profanityIntensity)
            runJsonClassWithRetriesAndFallback(primary, fallback, prompt) { raw ->
                parseCheckpointEvaluationJson(raw, step)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val technical = aiService.toFriendlySpanishError(e)
            AppDiagnosticLogger.warn(TAG, "Error evaluando checkpoint en clase: $technical", e)
            evaluateCheckpointLocally(
                step = step,
                studentAnswer = cleanAnswer,
                pdfContext = pdfContext,
                noticeBanner = "Reconectando con tu tutor… Evaluación local activada con el contenido guardado del PDF."
            )
        }
    }

    suspend fun answerStudentClassQuestion(
        pdfId: Long,
        topicName: String,
        pdfTitle: String,
        currentStep: GuidedClassStep,
        studentQuestion: String,
        tutor: AiPersonality = AiPersonality.STRICT_DRILL,
        profanityIntensity: Int,
        isOnline: Boolean
    ): GuidedClassStudentQuestionReply = withContext(Dispatchers.IO) {
        val cleanQuestion = studentQuestion.trim()
        val pdfContext = buildRelevantPdfContext(pdfId, currentStep.sourcePage1Based, cleanQuestion)

        if (!isOnline) {
            return@withContext answerQuestionLocally(
                currentStep = currentStep,
                studentQuestion = cleanQuestion,
                pdfContext = pdfContext,
                noticeBanner = "Modo sin conexión: respuesta generada con los fragmentos locales de tu PDF."
            )
        }

        try {
            val prompt = content {
                text(
                    """
                    El estudiante interrumpió momentáneamente la clase "$topicName" (PDF: "$pdfTitle", Parte actual: "${currentStep.title}", Pág. ${currentStep.sourcePage1Based ?: 1}) para hacer esta pregunta:
                    "$cleanQuestion"

                    Contexto actual del pizarrón:
                    ${currentStep.keyIdeas.joinToString("\n") { "- $it" }}

                    Fragmentos reales de los PDFs de este tema:
                    ${pdfContext.take(9000).ifBlank { currentStep.toshiroExplanation }}

                    Instrucciones obligatorias:
                    1. Responde como Prof. ${tutor.characterName} de forma clara en español usando ÚNICAMENTE la información de los PDFs proporcionados y citando página si aplica.
                    2. Si el PDF NO contiene la respuesta o falta información, marca notInPdf = true y dilo explícitamente sin inventar datos.
                    3. Llena boardNoteTitle, boardNotePoints (1-3 viñetas) y boardExample si ayuda en el pizarrón, y opcionalmente diagramType/diagramNodes para un esquema simple.
                    """.trimIndent()
                )
            }

            val primary = createInteractiveJsonModel("gemini-4-hydrogen", ThinkingLevel.LOW, studentQuestionSchema, tutor, profanityIntensity)
            val fallback = createInteractiveJsonModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, studentQuestionSchema, tutor, profanityIntensity)
            runJsonClassWithRetriesAndFallback(primary, fallback, prompt) { raw ->
                parseStudentQuestionReplyJson(raw)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val technical = aiService.toFriendlySpanishError(e)
            AppDiagnosticLogger.warn(TAG, "Error respondiendo duda en clase: $technical", e)
            answerQuestionLocally(
                currentStep = currentStep,
                studentQuestion = cleanQuestion,
                pdfContext = pdfContext,
                noticeBanner = "Reconectando con tu tutor… Se usó el texto local de tu PDF para responder."
            )
        }
    }

    suspend fun transcribeAudioWavWithGemini(wavBytes: ByteArray): Result<String> = withContext(Dispatchers.IO) {
        try {
            ensureFirebaseReady()
            val primary = Firebase.ai.generativeModel(
                modelName = "gemini-3.5-flash-lite",
                generationConfig = generationConfig {
                    maxOutputTokens = 512
                    thinkingConfig = thinkingConfig {
                        thinkingLevel = ThinkingLevel.MINIMAL
                    }
                }
            )
            val fallback = Firebase.ai.generativeModel(
                modelName = "gemini-4-hydrogen",
                generationConfig = generationConfig {
                    maxOutputTokens = 512
                    thinkingConfig = thinkingConfig {
                        thinkingLevel = ThinkingLevel.LOW
                    }
                }
            )
            val prompt = content {
                part(InlineDataPart(wavBytes, "audio/wav"))
                text("Transcribe literalmente en español lo que dijo el estudiante en este audio. Devuelve únicamente la transcripción exacta, sin comentarios ni comillas.")
            }
            val transcript = runClassWithFallback(primary, fallback, prompt).trim()
            if (transcript.isBlank()) {
                Result.failure(IllegalStateException("No se detectó voz clara en el audio."))
            } else {
                Result.success(transcript)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(aiService.toFriendlySpanishError(e)))
        }
    }

    private suspend fun buildRelevantPdfContext(
        pdfId: Long,
        preferredPage: Int?,
        queryText: String
    ): String {
        val pdf = dao.getPdfById(pdfId)
        val dbChunks = dao.getChunksForPdfOnce(pdfId)
        val chunks = if (dbChunks.any { it.contentText.isNotBlank() || it.aiSummary.isNotBlank() }) {
            dbChunks
        } else if (pdf != null) {
            extractFallbackChunksFromDisk(pdf)
        } else {
            emptyList()
        }
        if (chunks.isEmpty()) return ""

        val keywords = queryText.lowercase()
            .split(Regex("[^a-záéíóúñü0-9]+"))
            .filter { it.length >= 4 }
            .distinct()

        val sorted = chunks.sortedByDescending { chunk ->
            var score = 0
            if (preferredPage != null && preferredPage in chunk.startPage..chunk.endPage) {
                score += 6
            }
            val lower = (chunk.chapterTitle + " " + chunk.aiSummary + " " + chunk.contentText).lowercase()
            score += keywords.count { it in lower } * 2
            score
        }

        return sorted.take(6).joinToString("\n\n") { c ->
            buildString {
                append("=== Págs. ${c.startPage}-${c.endPage} (${c.chapterTitle}) ===\n")
                if (c.aiSummary.isNotBlank()) append("Resumen: ${c.aiSummary.trim()}\n")
                append(c.contentText.replace(Regex("\\s+"), " ").trim().take(1500))
            }
        }
    }

    private fun parseCheckpointEvaluationJson(
        rawJson: String,
        step: GuidedClassStep
    ): GuidedClassAnswerEvaluation {
        val obj = tryRepairTruncatedJson(rawJson, expectStepsArray = false)
            ?: throw org.json.JSONException("JSON de evaluación truncado o inválido.")
        val verdict = when (obj.optString("verdict").trim().uppercase()) {
            "CORRECT" -> ClassAnswerVerdict.CORRECT
            "PARTIAL" -> ClassAnswerVerdict.PARTIAL
            else -> ClassAnswerVerdict.INCORRECT
        }
        val nodesArr = obj.optJSONArray("remedialDiagramNodes") ?: JSONArray()
        val nodes = buildList {
            for (i in 0 until nodesArr.length()) {
                val n = nodesArr.optJSONObject(i) ?: continue
                val label = n.optString("label").trim()
                if (label.isNotEmpty()) add(GuidedClassDiagramNode(label, n.optString("detail").trim()))
            }
        }.take(4)

        val rowsArr = obj.optJSONArray("remedialTableRows") ?: JSONArray()
        val rows = buildList {
            for (i in 0 until rowsArr.length()) {
                val r = rowsArr.optJSONObject(i) ?: continue
                val left = r.optString("left").trim()
                val right = r.optString("right").trim()
                if (left.isNotEmpty() || right.isNotEmpty()) add(GuidedClassTableRow(left, right))
            }
        }.take(4)

        var diagType = GuidedClassDiagramType.fromId(obj.optString("remedialDiagramType"))
        if (diagType == GuidedClassDiagramType.COMPARISON_TABLE && rows.isEmpty() && nodes.isNotEmpty()) {
            diagType = GuidedClassDiagramType.CONCEPT_CARDS
        }
        if (verdict != ClassAnswerVerdict.CORRECT && diagType == GuidedClassDiagramType.NONE && nodes.size >= 2) {
            diagType = GuidedClassDiagramType.FLOW_STEPS
        }

        val fallbackFeedback = when (verdict) {
            ClassAnswerVerdict.CORRECT -> "¡Bien contestado! Captaste exactamente lo que marca tu PDF."
            ClassAnswerVerdict.PARTIAL -> "Vas por buen camino, pero te faltó precisar un punto importante del PDF. Mira el pizarrón para aclararlo."
            ClassAnswerVerdict.INCORRECT -> "No pasa nada, revisémoslo con calma en el pizarrón usando directamente tu PDF."
        }

        return GuidedClassAnswerEvaluation(
            verdict = verdict,
            spokenFeedback = obj.optString("spokenFeedback").trim().ifBlank { fallbackFeedback },
            boardCorrectionTitle = obj.optString("boardCorrectionTitle").trim()
                .ifBlank { if (verdict == ClassAnswerVerdict.CORRECT) "" else "Aclaración en el pizarrón" },
            boardCorrectionSummary = obj.optString("boardCorrectionSummary").trim()
                .ifBlank { if (verdict == ClassAnswerVerdict.CORRECT) "" else step.expectedAnswerHint.ifBlank { step.keyIdeas.firstOrNull().orEmpty() } },
            remedialExample = obj.optString("remedialExample").trim(),
            remedialDiagramType = diagType,
            remedialDiagramTitle = obj.optString("remedialDiagramTitle").trim().ifBlank { "Esquema de refuerzo" },
            remedialDiagramNodes = nodes,
            remedialTableRows = rows,
            usedOfflineFallback = false
        )
    }

    private fun parseStudentQuestionReplyJson(rawJson: String): GuidedClassStudentQuestionReply {
        val obj = tryRepairTruncatedJson(rawJson, expectStepsArray = false)
            ?: throw org.json.JSONException("JSON de respuesta a duda truncado o inválido.")
        val pointsArr = obj.optJSONArray("boardNotePoints") ?: JSONArray()
        val points = (0 until pointsArr.length())
            .mapNotNull { pointsArr.optString(it).trim().takeIf(String::isNotEmpty) }
            .take(4)
        val nodesArr = obj.optJSONArray("diagramNodes") ?: JSONArray()
        val nodes = buildList {
            for (i in 0 until nodesArr.length()) {
                val n = nodesArr.optJSONObject(i) ?: continue
                val label = n.optString("label").trim()
                if (label.isNotEmpty()) add(GuidedClassDiagramNode(label, n.optString("detail").trim()))
            }
        }.take(4)

        val diagType = GuidedClassDiagramType.fromId(obj.optString("diagramType"))
        return GuidedClassStudentQuestionReply(
            answerText = obj.optString("answerText").trim()
                .ifBlank { "Según los fragmentos de tu PDF, revisa los puntos anotados en el pizarrón." },
            boardNoteTitle = obj.optString("boardNoteTitle").trim().ifBlank { "Respuesta a tu duda" },
            boardNotePoints = points,
            boardExample = obj.optString("boardExample").trim(),
            diagramType = if (nodes.isNotEmpty() && diagType == GuidedClassDiagramType.NONE) {
                GuidedClassDiagramType.CONCEPT_CARDS
            } else diagType,
            diagramTitle = obj.optString("diagramTitle").trim().ifBlank { "Esquema de apoyo" },
            diagramNodes = nodes,
            notInPdf = obj.optBoolean("notInPdf", false),
            usedOfflineFallback = false
        )
    }

    private fun evaluateCheckpointLocally(
        step: GuidedClassStep,
        studentAnswer: String,
        pdfContext: String,
        noticeBanner: String
    ): GuidedClassAnswerEvaluation {
        val reference = (step.expectedAnswerHint + " " + step.keyIdeas.joinToString(" ") + " " + step.formulasOrRules.joinToString(" ")).trim()
        val refWords = reference.lowercase()
            .split(Regex("[^a-záéíóúñü0-9]+"))
            .filter { it.length >= 4 }
            .distinct()
        val ansLower = studentAnswer.lowercase()
        val ansWords = ansLower.split(Regex("[^a-záéíóúñü0-9]+")).filter { it.length >= 3 }
        val matches = refWords.count { it in ansLower }
        val ratio = if (refWords.isEmpty()) 0f else matches.toFloat() / refWords.size.coerceAtMost(8).toFloat()

        val verdict = when {
            ansWords.size < 2 -> ClassAnswerVerdict.INCORRECT
            ratio >= 0.35f || matches >= 3 -> ClassAnswerVerdict.CORRECT
            matches >= 1 || ansWords.size >= 5 -> ClassAnswerVerdict.PARTIAL
            else -> ClassAnswerVerdict.INCORRECT
        }

        val summary = step.expectedAnswerHint.ifBlank {
            step.keyIdeas.take(2).joinToString(" • ").ifBlank { pdfContext.take(220) }
        }
        val nodes = step.keyIdeas.take(3).mapIndexed { i, idea ->
            GuidedClassDiagramNode("Clave ${i + 1}", idea.take(90))
        }

        return when (verdict) {
            ClassAnswerVerdict.CORRECT -> GuidedClassAnswerEvaluation(
                verdict = ClassAnswerVerdict.CORRECT,
                spokenFeedback = "¡Exacto! Tu respuesta coincide con los puntos clave del PDF: $summary",
                usedOfflineFallback = true,
                noticeBanner = noticeBanner
            )
            ClassAnswerVerdict.PARTIAL -> GuidedClassAnswerEvaluation(
                verdict = ClassAnswerVerdict.PARTIAL,
                spokenFeedback = "Vas bien, pero falta concretar el punto exacto del PDF. Mira el repaso que anoté en el pizarrón.",
                boardCorrectionTitle = "Aclaración: ${step.title}",
                boardCorrectionSummary = summary,
                remedialExample = step.formulasOrRules.firstOrNull() ?: step.keyIdeas.firstOrNull().orEmpty(),
                remedialDiagramType = if (nodes.size >= 2) GuidedClassDiagramType.FLOW_STEPS else GuidedClassDiagramType.NONE,
                remedialDiagramTitle = "Síntesis según tu PDF",
                remedialDiagramNodes = nodes,
                usedOfflineFallback = true,
                noticeBanner = noticeBanner
            )
            ClassAnswerVerdict.INCORRECT -> GuidedClassAnswerEvaluation(
                verdict = ClassAnswerVerdict.INCORRECT,
                spokenFeedback = "No coincide del todo con lo que dice tu PDF. No te preocupes, repasemos la idea clave en el pizarrón antes de seguir.",
                boardCorrectionTitle = "Corrección en el pizarrón: ${step.title}",
                boardCorrectionSummary = summary,
                remedialExample = step.keyIdeas.lastOrNull().orEmpty(),
                remedialDiagramType = if (nodes.size >= 2) GuidedClassDiagramType.FLOW_STEPS else GuidedClassDiagramType.NONE,
                remedialDiagramTitle = "Puntos exactos del PDF",
                remedialDiagramNodes = nodes,
                usedOfflineFallback = true,
                noticeBanner = noticeBanner
            )
        }
    }

    private fun answerQuestionLocally(
        currentStep: GuidedClassStep,
        studentQuestion: String,
        pdfContext: String,
        noticeBanner: String
    ): GuidedClassStudentQuestionReply {
        val keywords = studentQuestion.lowercase()
            .split(Regex("[^a-záéíóúñü0-9]+"))
            .filter { it.length >= 4 }
            .distinct()

        val lines = (pdfContext.lines() + currentStep.keyIdeas)
            .map { it.trim() }
            .filter { it.length >= 20 && !it.startsWith("===") }
            .distinct()

        val matched = if (keywords.isEmpty()) {
            lines.take(3)
        } else {
            lines.sortedByDescending { line ->
                val l = line.lowercase()
                keywords.count { it in l }
            }.take(3)
        }

        val hasMatch = matched.isNotEmpty()
        val answer = if (hasMatch) {
            "Esto es lo que encontré directamente en tu PDF sobre tu duda: " + matched.joinToString(" ")
        } else {
            "No encontré ese detalle exacto en los fragmentos cargados del PDF para \"${currentStep.title}\"."
        }

        return GuidedClassStudentQuestionReply(
            answerText = answer.take(650),
            boardNoteTitle = "Duda sobre: ${currentStep.title}",
            boardNotePoints = matched.map { it.take(150) },
            notInPdf = !hasMatch,
            usedOfflineFallback = true,
            noticeBanner = noticeBanner
        )
    }

    private fun buildFingerprint(
        pdf: PdfDocumentEntity,
        chunks: List<PdfChunkEntity>,
        tutor: AiPersonality
    ): String {
        val aiCount = chunks.count { it.isAiIndexed }
        return "${pdf.id}_${pdf.lastUpdatedAt}_${chunks.size}_${aiCount}_${tutor.id}"
    }

    companion object {
        private val VISUAL_CUE_REGEX = Regex(
            "\\b(figura|fig\\.|tabla|cuadro|diagrama|esquema|gr[áa]fic[oa]|ilustraci[óo]n|imagen|f[óo]rmula|ecuaci[óo]n|mapa)\\b",
            RegexOption.IGNORE_CASE
        )

        internal fun tryRepairTruncatedJson(
            rawJson: String,
            expectStepsArray: Boolean = true
        ): JSONObject? {
            var cleaned = rawJson.trim()
            if (cleaned.startsWith("```")) {
                cleaned = cleaned.removePrefix("```json").removePrefix("```JSON").removePrefix("```").trim()
                if (cleaned.endsWith("```")) {
                    cleaned = cleaned.removeSuffix("```").trim()
                }
            }
            val firstBrace = cleaned.indexOf('{')
            if (firstBrace < 0) return null
            cleaned = cleaned.substring(firstBrace).trim()

            runCatching { return JSONObject(cleaned) }

            fun isAcceptable(obj: JSONObject): Boolean {
                if (!expectStepsArray) return obj.length() > 0
                val arr = obj.optJSONArray("steps") ?: return false
                if (arr.length() == 0) return false
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: return false
                    val hasTitle = item.optString("title").isNotBlank()
                    val hasExplanation = item.optString("explanation").isNotBlank() ||
                        item.optString("toshiroExplanation").isNotBlank()
                    if (!hasTitle || !hasExplanation) return false
                }
                return true
            }

            // Strategy 1: close open string/escapes and pending brackets/braces at EOF
            closeJsonFragment(cleaned)?.let { closed ->
                runCatching {
                    val obj = JSONObject(closed)
                    if (isAcceptable(obj)) return obj
                }
            }

            // Strategy 2: trim back to earlier '}' boundaries (discarding truncated final step) and close
            var searchEnd = cleaned.length
            repeat(12) {
                val idx = cleaned.lastIndexOf('}', startIndex = (searchEnd - 1).coerceAtLeast(0))
                if (idx <= 0) return null
                val slice = cleaned.substring(0, idx + 1)
                closeJsonFragment(slice)?.let { closed ->
                    runCatching {
                        val obj = JSONObject(closed)
                        if (isAcceptable(obj)) return obj
                    }
                }
                searchEnd = idx
            }
            return null
        }

        private fun closeJsonFragment(fragment: String): String? {
            var s = fragment.trimEnd()
            if (s.isEmpty()) return null

            var inString = false
            var escaped = false
            val stack = ArrayDeque<Char>()
            for (ch in s) {
                if (inString) {
                    if (escaped) {
                        escaped = false
                    } else if (ch == '\\') {
                        escaped = true
                    } else if (ch == '"') {
                        inString = false
                    }
                } else {
                    when (ch) {
                        '"' -> inString = true
                        '{' -> stack.addLast('{')
                        '[' -> stack.addLast('[')
                        '}' -> if (stack.lastOrNull() == '{') stack.removeLast()
                        ']' -> if (stack.lastOrNull() == '[') stack.removeLast()
                    }
                }
            }

            val sb = StringBuilder(s)
            if (inString) {
                if (escaped && sb.isNotEmpty() && sb[sb.length - 1] == '\\') {
                    sb.deleteCharAt(sb.length - 1)
                }
                sb.append('"')
            }

            var trimmed = sb.toString().trimEnd()
            while (trimmed.endsWith(",") || trimmed.endsWith(":")) {
                if (trimmed.endsWith(":")) {
                    // Drop dangling key without value: `"key":` -> strip up to preceding `,` or `{`
                    val lastComma = trimmed.lastIndexOf(',')
                    val lastBrace = trimmed.lastIndexOf('{')
                    val cutIdx = maxOf(lastComma, lastBrace)
                    trimmed = if (cutIdx >= 0) {
                        if (trimmed[cutIdx] == ',') trimmed.substring(0, cutIdx) else trimmed.substring(0, cutIdx + 1)
                    } else break
                } else {
                    trimmed = trimmed.dropLast(1).trimEnd()
                }
            }

            // Recompute remaining open stack cleanly on repaired prefix
            val finalStack = ArrayDeque<Char>()
            var str = false
            var esc = false
            for (ch in trimmed) {
                if (str) {
                    if (esc) esc = false
                    else if (ch == '\\') esc = true
                    else if (ch == '"') str = false
                } else {
                    when (ch) {
                        '"' -> str = true
                        '{' -> finalStack.addLast('{')
                        '[' -> finalStack.addLast('[')
                        '}' -> if (finalStack.lastOrNull() == '{') finalStack.removeLast()
                        ']' -> if (finalStack.lastOrNull() == '[') finalStack.removeLast()
                    }
                }
            }
            val out = StringBuilder(trimmed)
            while (finalStack.isNotEmpty()) {
                when (finalStack.removeLast()) {
                    '{' -> out.append('}')
                    '[' -> out.append(']')
                }
            }
            return out.toString()
        }
    }
}
