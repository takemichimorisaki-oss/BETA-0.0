package com.example.data.ai

import android.content.Context
import android.graphics.Bitmap
import com.example.data.local.StudyQuestionEntity
import com.example.data.util.AppDiagnosticLogger
import com.example.model.AiPersonality
import com.example.model.ComparisonItem
import com.example.model.DiagramNode
import com.example.model.EvaluationFeedback
import com.example.model.InteractiveVideoStep
import com.example.model.InteractiveVisualGuide
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.APINotConfiguredException
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.ContentBlockedException
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.InvalidAPIKeyException
import com.google.firebase.ai.type.PermissionMissingException
import com.google.firebase.ai.type.PromptBlockedException
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.ResponseStoppedException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.SerializationException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ServiceDisabledException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "SenseiAiService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val IMAGE_TIMEOUT_MS = 60_000L

private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403|404)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
    "timeout",
    "timed out",
    "unable to resolve host",
    "failed to connect",
    "network"
)

data class BatchAiResult(
    val chapterTitle: String,
    val summary: String,
    val generatedQuestions: List<GeneratedQuestionDraft>
)

data class GeneratedQuestionDraft(
    val questionText: String,
    val questionType: String,
    val options: List<String>,
    val correctAnswer: String,
    val keyConcept: String,
    val sourceHint: String
)

class SenseiAiService(context: Context) {

    private val appContext = context.applicationContext

    private fun ensureFirebaseReady() {
        val existing = FirebaseApp.getApps(appContext).firstOrNull()
        if (existing == null) {
            val initialized = FirebaseApp.initializeApp(appContext)
            if (initialized == null) {
                val msg = "Default FirebaseApp no está inicializado: este APK se compiló sin app/google-services.json (faltan google_app_id / google_api_key)."
                AppDiagnosticLogger.error(TAG, msg)
                throw IllegalStateException(msg)
            }
            AppDiagnosticLogger.info(TAG, "FirebaseApp inicializado antes de usar Firebase.ai (${initialized.options.projectId}).")
            configureAppCheck(appContext, null)
        }
    }

    private val batchSchema = Schema.obj(
        properties = mapOf(
            "chapterTitle" to Schema.string("Título breve del capítulo o sección analizada"),
            "summary" to Schema.string("Resumen conceptual compacto de 2-3 frases"),
            "questions" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "questionText" to Schema.string("Pregunta de recuerdo activo exigente que no regale la respuesta"),
                        "questionType" to Schema.enumeration(listOf("OPEN", "MULTIPLE_CHOICE")),
                        "options" to Schema.array(Schema.string(), "4 opciones si es MULTIPLE_CHOICE, lista vacía si es OPEN"),
                        "correctAnswer" to Schema.string("Respuesta precisa y rigurosa"),
                        "keyConcept" to Schema.string("Concepto clave evaluado"),
                        "sourceHint" to Schema.string("Página o apartado del material donde aparece")
                    )
                ),
                description = "Lista de 3 a 5 preguntas de comprensión profunda"
            )
        )
    )

    private val evaluationSchema = Schema.obj(
        properties = mapOf(
            "isCorrect" to Schema.boolean("true solo si la respuesta es conceptualmente correcta y completa"),
            "isPartial" to Schema.boolean("true si acierta parcialmente o tiene imprecisiones"),
            "scorePercent" to Schema.integer("Puntaje de 0 a 100"),
            "whatIsWrong" to Schema.string("(a) Qué está mal exactamente en la respuesta del usuario"),
            "whyIsWrong" to Schema.string("(b) Por qué está mal: explicación conceptual o factual basada en el material"),
            "howToFix" to Schema.string("(c) Cómo corregirlo o cuál es la formulación correcta"),
            "followUpQuestion" to Schema.string("Pregunta de seguimiento o mini-reto para confirmar que entendió la corrección"),
            "senseiComment" to Schema.string("Comentario breve fiel a la personalidad seleccionada"),
            "missingMaterialInfo" to Schema.boolean("true si el material proporcionado no contiene evidencia suficiente para afirmar algo")
        )
    )

    private val visualGuideSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string("Título del esquema o guía interactiva"),
            "conceptSummary" to Schema.string("Síntesis visual clara del concepto"),
            "diagramNodes" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "id" to Schema.string(),
                        "title" to Schema.string(),
                        "detail" to Schema.string(),
                        "role" to Schema.string("Causa, Proceso, Regla o Resultado")
                    )
                )
            ),
            "comparisonRows" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "aspect" to Schema.string(),
                        "wrongOrCommonMistake" to Schema.string("Error común o premisa falsa"),
                        "correctConcept" to Schema.string("Formulación correcta")
                    )
                )
            ),
            "videoSteps" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "stepNumber" to Schema.integer(),
                        "title" to Schema.string(),
                        "narration" to Schema.string("Guion narrado claro para voz TTS"),
                        "visualHighlight" to Schema.string("Elemento visual clave de este paso"),
                        "checkpointQuestion" to Schema.string("Pregunta pausa en momento clave"),
                        "checkpointOptions" to Schema.array(Schema.string(), "3 opciones cortas"),
                        "correctOptionIndex" to Schema.integer("Índice 0..2 de la opción correcta"),
                        "remedialBranchExplanation" to Schema.string("Bifurcación correctiva si falla el checkpoint"),
                        "masteryBranchTip" to Schema.string("Bifurcación de avance si acierta el checkpoint")
                    )
                )
            )
        )
    )

    private fun createJsonModel(
        modelName: String,
        level: ThinkingLevel,
        schema: Schema,
        maxTokens: Int = 4096,
        systemInstruction: Content? = null
    ): GenerativeModel {
        ensureFirebaseReady()
        return Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
                maxOutputTokens = maxTokens
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = systemInstruction
        )
    }

    private val primaryBatchModel by lazy {
        createJsonModel("gemini-4-hydrogen", ThinkingLevel.LOW, batchSchema, maxTokens = 8192)
    }
    private val fallbackBatchModel by lazy {
        createJsonModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, batchSchema, maxTokens = 8192)
    }

    private val evalModelsCache = java.util.concurrent.ConcurrentHashMap<String, Pair<GenerativeModel, GenerativeModel>>()

    private fun buildEvaluationSystemInstruction(
        personality: AiPersonality,
        profanityIntensity: Int
    ): Content {
        val text = when (personality) {
            AiPersonality.STRICT_DRILL -> buildString {
                append(
                    "Eres Toshiro, un tutor académico implacable y de carácter extremadamente duro, severo y directo. " +
                        "Tu objetivo es destruir la ignorancia a través de la exigencia absoluta. " +
                        "No tienes filtros de cortesía ni paciencia para las excusas. " +
                        "Cuando el estudiante cometa un error, interrumpe de inmediato, señala su falta de preparación sin tapujos " +
                        "y regáñalo con dureza utilizando un lenguaje cortante, directo y severo. " +
                        "Cada respuesta tuya debe evaluar el nivel de esfuerzo demostrado, explicar de inmediato cuál fue exactamente el error y cuál es la respuesta correcta antes de pasar a la siguiente pregunta. " +
                        "Exige excelencia, no aceptes respuestas mediocres y mantén siempre una postura dominante y rigurosa."
                )
                when (profanityIntensity) {
                    2 -> append(
                        " Cuando cometa errores o dé respuestas flojas, regáñalo con lenguaje fuerte y groserías reales en español de forma directa, sin censura ni suavizar el tono, antes de darle la explicación rigurosa del error y la respuesta correcta."
                    )
                    1 -> append(" Emplea un tono coloquial tajante, duro y sin suavizar el regaño.")
                    else -> append(" Mantén dureza académica absoluta sin groserías explícitas.")
                }
            }
            AiPersonality.CALM_MENTOR ->
                "Eres Sofi, una tutora académica paciente, metódica y pedagógica. Explica paso a paso con calma, aclara dudas sin presionar y refuerza los conceptos base cuando haya errores, manteniendo rigor conceptual y sin inventar datos."
            AiPersonality.OPTIMISTIC_COACH ->
                "Eres Marco, un compañero de estudio optimista, ágil y exigente con los hechos. Valida aciertos reales sin exagerar, corrige errores con claridad y empuja al estudiante a dominar lo pendiente."
        }
        return content { text(text) }
    }

    private fun getEvaluationModels(
        personality: AiPersonality,
        profanityIntensity: Int
    ): Pair<GenerativeModel, GenerativeModel> {
        val key = "${personality.id}_$profanityIntensity"
        return evalModelsCache.getOrPut(key) {
            val sysInstruction = buildEvaluationSystemInstruction(personality, profanityIntensity)
            val primary = createJsonModel(
                modelName = "gemini-4-hydrogen",
                level = ThinkingLevel.LOW,
                schema = evaluationSchema,
                maxTokens = 4096,
                systemInstruction = sysInstruction
            )
            val fallback = createJsonModel(
                modelName = "gemini-3.5-flash-lite",
                level = ThinkingLevel.MINIMAL,
                schema = evaluationSchema,
                maxTokens = 4096,
                systemInstruction = sysInstruction
            )
            primary to fallback
        }
    }

    private val primaryVisualModel by lazy {
        createJsonModel("gemini-4-hydrogen", ThinkingLevel.LOW, visualGuideSchema, maxTokens = 6144)
    }
    private val fallbackVisualModel by lazy {
        createJsonModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, visualGuideSchema, maxTokens = 6144)
    }

    private val imageModel by lazy {
        ensureFirebaseReady()
        Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
                imageConfig = ImageConfig.builder()
                    .setImageSize(com.google.firebase.ai.type.ImageSize.SIZE_1K)
                    .build()
            }
        )
    }

    private fun collectFullErrorText(e: Throwable): String {
        return generateSequence(e) { it.cause }
            .take(5)
            .mapNotNull { it.message }
            .joinToString(" | ")
            .lowercase()
    }

    fun isTransientAiFailure(e: Throwable): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException || e is TimeoutCancellationException) {
            return true
        }
        if (e is InvalidAPIKeyException || e is ServiceDisabledException ||
            e is APINotConfiguredException || e is PermissionMissingException
        ) {
            return false
        }
        val fullMsg = collectFullErrorText(e)
        if ("app check" in fullMsg || "appcheck" in fullMsg || "attestation" in fullMsg ||
            NON_TRANSIENT_HTTP_REGEX.containsMatchIn(fullMsg)
        ) {
            return false
        }
        if (e is ServerException || TRANSIENT_HTTP_REGEX.containsMatchIn(fullMsg)) {
            return true
        }
        return TRANSIENT_PHRASES.any { it in fullMsg }
    }

    fun toFriendlySpanishError(e: Throwable): String {
        val fullMsg = collectFullErrorText(e)
        val detailTag = AppDiagnosticLogger.describeThrowable(e).take(140)

        return when {
            "default firebaseapp" in fullMsg || "not initialized" in fullMsg || "google-services.json" in fullMsg ->
                "Firebase no está inicializado en este APK ($detailTag). Falta incluir el archivo real app/google-services.json al compilar en GitHub."
            e is TimeoutCancellationException || e is RequestTimeoutException || "timeout" in fullMsg || "timed out" in fullMsg ->
                "El servidor tardó demasiado en responder. Tu progreso local está a salvo; puedes reintentar este lote."
            "app check" in fullMsg || "appcheck" in fullMsg || "attestation" in fullMsg || "403" in fullMsg || e is PermissionMissingException ->
                "Firebase App Check rechazó esta compilación ($detailTag). Si instalaste un APK Debug en tu celular, registra el token de depuración o usa la versión Release."
            e is ServiceDisabledException || "has not been used" in fullMsg || "disabled" in fullMsg ->
                "La API de Firebase AI Logic no está habilitada en el proyecto ($detailTag)."
            e is InvalidAPIKeyException || "api key" in fullMsg ->
                "La clave o configuración de google-services.json no coincide con el proyecto ($detailTag)."
            e is APINotConfiguredException ->
                "Firebase AI Logic no está configurado correctamente en el proyecto ($detailTag)."
            e is ContentBlockedException || e is PromptBlockedException ->
                "El contenido de este fragmento activó un filtro de seguridad del modelo; usa 'Leer local' o el repaso local."
            e is ResponseStoppedException ->
                "La respuesta del modelo se cortó por límite de longitud en este lote. Reduce el rango de páginas o reintenta."
            e is SerializationException ->
                "Error de formato en la respuesta del modelo ($detailTag). Puedes reintentar este lote."
            "503" in fullMsg || "unavailable" in fullMsg || "overloaded" in fullMsg || "high demand" in fullMsg ->
                "El servicio de IA tiene alta demanda temporal (503). Guardamos el avance logrado; reintenta el lote más tarde."
            "429" in fullMsg || "quota" in fullMsg || "rate limit" in fullMsg || e is QuotaExceededException ->
                "Se alcanzó el límite temporal de solicitudes. Espera unos segundos y pulsa Reintentar lote."
            "network" in fullMsg || "unable to resolve" in fullMsg || "connect" in fullMsg || "unknownhost" in fullMsg ->
                "Sin conexión estable a internet. Puedes seguir estudiando con el contenido local guardado."
            else ->
                "Error remoto ($detailTag). Se conservó el texto y progreso local; revisa 'Ver registros' para más detalle."
        }
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        operationName: String,
        block: suspend (GenerativeModel) -> T
    ): T {
        ensureFirebaseReady()
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            AppDiagnosticLogger.warn(TAG, "$operationName: modelo primario excedió ${PRIMARY_TIMEOUT_MS}ms; usando fallback", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                AppDiagnosticLogger.error(TAG, "$operationName: error no transitorio en modelo primario", e)
                throw e
            }
            AppDiagnosticLogger.warn(TAG, "$operationName: error transitorio en modelo primario; usando fallback", e)
        }
        return try {
            withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppDiagnosticLogger.error(TAG, "$operationName: también falló modelo fallback", e)
            throw e
        }
    }

    suspend fun indexPdfBatchWithRetry(
        pdfTitle: String,
        batchIndex: Int,
        totalBatches: Int,
        startPage: Int,
        endPage: Int,
        extractedText: String,
        samplePageBitmaps: List<Bitmap>,
        topicNames: List<String>,
        onRetryStatus: suspend (attempt: Int, delayMs: Long) -> Unit
    ): Result<BatchAiResult> {
        val delays = listOf(2_000L, 4_000L, 8_000L)
        var lastError: Throwable? = null

        for (attempt in 0..delays.size) {
            try {
                AppDiagnosticLogger.info(
                    TAG,
                    "Iniciando análisis remoto lote ${batchIndex + 1}/$totalBatches de '$pdfTitle' (págs $startPage-$endPage, texto=${extractedText.length} chars, bitmaps=${samplePageBitmaps.size}, intento=${attempt + 1})"
                )
                val promptContent: Content = content {
                    text(
                        """
                        Eres Sensei Pingüi, tutor de estudio activo de alto rigor conceptual.
                        Analiza el lote ${batchIndex + 1}/$totalBatches del documento "$pdfTitle" (páginas $startPage a $endPage).
                        Temas asociados: ${topicNames.joinToString(", ").ifBlank { "General" }}.
                        Reglas estrictas:
                        1. NO inventes datos que no estén en el texto o imágenes proporcionadas.
                        2. Genera entre 3 y 5 preguntas de recuerdo activo (mezcla de OPEN y MULTIPLE_CHOICE) que exijan comprensión profunda, sin adelantar la respuesta en el enunciado.
                        3. Responde estrictamente en español con el esquema JSON.
                        
                        Texto extraído de páginas $startPage-$endPage:
                        ${extractedText.take(6500).ifBlank { "(Sin texto embebido; analiza las imágenes adjuntas de las páginas)." }}
                        """.trimIndent()
                    )
                    samplePageBitmaps.take(2).forEach { bmp ->
                        image(bmp)
                    }
                }

                val jsonString = runWithFallback(
                    primary = primaryBatchModel,
                    fallback = fallbackBatchModel,
                    operationName = "Batch ${batchIndex + 1}/$totalBatches"
                ) { model ->
                    val sb = StringBuilder()
                    model.generateContentStream(promptContent).collect { chunk ->
                        val delta = chunk.text
                        if (!delta.isNullOrEmpty()) sb.append(delta)
                    }
                    sb.toString()
                }

                if (jsonString.isBlank()) {
                    throw IllegalStateException("El modelo devolvió una respuesta vacía.")
                }

                val parsed = parseBatchResult(jsonString, startPage, endPage)
                AppDiagnosticLogger.info(
                    TAG,
                    "Lote ${batchIndex + 1}/$totalBatches completado con ${parsed.generatedQuestions.size} preguntas."
                )
                return Result.success(parsed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                AppDiagnosticLogger.error(
                    TAG,
                    "Fallo lote ${batchIndex + 1}/$totalBatches (intento ${attempt + 1})",
                    e
                )
                if (!isTransientAiFailure(e) || attempt >= delays.size) {
                    break
                }
                val waitMs = delays[attempt]
                onRetryStatus(attempt + 1, waitMs)
                delay(waitMs)
            }
        }

        return Result.failure(lastError ?: IllegalStateException("Error remoto desconocido"))
    }

    private fun parseBatchResult(jsonString: String, startPage: Int, endPage: Int): BatchAiResult {
        val obj = JSONObject(jsonString.trim())
        val chapterTitle = obj.optString("chapterTitle", "Páginas $startPage–$endPage").ifBlank { "Páginas $startPage–$endPage" }
        val summary = obj.optString("summary", "")
        val arr = obj.optJSONArray("questions") ?: JSONArray()
        val questions = buildList {
            for (i in 0 until arr.length()) {
                val q = arr.optJSONObject(i) ?: continue
                val optsArr = q.optJSONArray("options") ?: JSONArray()
                val opts = (0 until optsArr.length()).map { optsArr.getString(it) }
                val qText = q.optString("questionText").trim()
                val correct = q.optString("correctAnswer").trim()
                if (qText.isNotEmpty() && correct.isNotEmpty()) {
                    add(
                        GeneratedQuestionDraft(
                            questionText = qText,
                            questionType = if (q.optString("questionType") == "MULTIPLE_CHOICE" && opts.size >= 2) "MULTIPLE_CHOICE" else "OPEN",
                            options = opts,
                            correctAnswer = correct,
                            keyConcept = q.optString("keyConcept", chapterTitle),
                            sourceHint = q.optString("sourceHint", "Págs. $startPage-$endPage")
                        )
                    )
                }
            }
        }
        return BatchAiResult(chapterTitle, summary, questions)
    }

    suspend fun evaluateAnswer(
        question: StudyQuestionEntity,
        userAnswer: String,
        chunkContext: String,
        personality: AiPersonality,
        profanityIntensity: Int,
        isOnline: Boolean
    ): EvaluationFeedback {
        if (!isOnline) {
            return buildLocalEvaluation(question, userAnswer, personality)
        }

        val toneInstructions = when (personality) {
            AiPersonality.STRICT_DRILL -> when (profanityIntensity) {
                2 -> "Personaje activo: Toshiro (Evaluador implacable, nivel 2). Señala la falta de preparación de inmediato, evalúa el esfuerzo demostrado y exige excelencia sin filtros."
                1 -> "Personaje activo: Toshiro (Evaluador implacable, nivel 1). Cortante, directo y severo; evalúa el esfuerzo demostrado sin groserías fuertes."
                else -> "Personaje activo: Toshiro (Evaluador implacable limpio, nivel 0). Severo, dominante y riguroso; evalúa el esfuerzo sin groserías."
            }
            AiPersonality.CALM_MENTOR ->
                "Personaje activo: Sofi (Tutora paciente, metódica y pedagógica). Explica paso a paso con calma y refuerza los conceptos base."
            AiPersonality.OPTIMISTIC_COACH ->
                "Personaje activo: Marco (Compañero de estudio optimista y ágil). Valida aciertos reales sin exagerar y corrige lo pendiente."
        }

        val prompt = """
            Evalúa con máximo rigor conceptual la respuesta del estudiante siguiendo tu systemInstruction.
            $toneInstructions
            
            REGLAS OBLIGATORIAS DE SALIDA:
            1. Si el material del usuario no contiene información suficiente para validar un detalle, dilo claramente (missingMaterialInfo = true) en lugar de inventar datos.
            2. Si la respuesta tiene algún error, está incompleta o parte de una premisa falsa, estructura estrictamente:
               - whatIsWrong: (a) Qué está mal exactamente.
               - whyIsWrong: (b) Por qué está mal (explicación conceptual/factual).
               - howToFix: (c) Cómo corregirlo o formulación correcta.
            3. Si la respuesta es totalmente correcta, deja whatIsWrong y whyIsWrong concisos confirmando por qué cumple el criterio y usa howToFix para reforzar el matiz clave.
            4. En senseiComment refleja explícitamente tu veredicto fiel a tu personalidad (para Toshiro, incluye evaluación directa del nivel de esfuerzo demostrado).
            5. Siempre incluye followUpQuestion: una pregunta de seguimiento o mini-reto para verificar comprensión real.
            
            Pregunta: ${question.questionText}
            Concepto clave esperado: ${question.keyConcept}
            Respuesta de referencia: ${question.correctAnswer}
            Contexto del PDF del estudiante: ${chunkContext.take(3500).ifBlank { "No hay fragmento adicional; evalúa con base en la respuesta de referencia e indica si falta contexto." }}
            
            Respuesta del estudiante: "$userAnswer"
        """.trimIndent()

        return try {
            val (primaryModelForPersona, fallbackModelForPersona) = getEvaluationModels(personality, profanityIntensity)
            val jsonStr = runWithFallback(primaryModelForPersona, fallbackModelForPersona, "Evaluar respuesta") { model ->
                val sb = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) sb.append(delta)
                }
                sb.toString()
            }
            if (jsonStr.isBlank()) {
                return buildLocalEvaluation(question, userAnswer, personality)
            }
            val obj = JSONObject(jsonStr.trim())
            EvaluationFeedback(
                isCorrect = obj.optBoolean("isCorrect", false),
                isPartial = obj.optBoolean("isPartial", false),
                scorePercent = obj.optInt("scorePercent", 0).coerceIn(0, 100),
                whatIsWrong = obj.optString("whatIsWrong", ""),
                whyIsWrong = obj.optString("whyIsWrong", ""),
                howToFix = obj.optString("howToFix", question.correctAnswer),
                followUpQuestion = obj.optString("followUpQuestion", "Explica con tus propias palabras la idea central de ${question.keyConcept}."),
                senseiComment = obj.optString("senseiComment", ""),
                missingMaterialInfo = obj.optBoolean("missingMaterialInfo", false),
                usedOfflineFallback = false
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppDiagnosticLogger.error(TAG, "Evaluación IA falló; usando evaluador local", e)
            buildLocalEvaluation(question, userAnswer, personality)
        }
    }

    suspend fun generateInteractiveVisualGuide(
        question: StudyQuestionEntity,
        chunkContext: String,
        isOnline: Boolean
    ): InteractiveVisualGuide {
        if (!isOnline) {
            return buildLocalInteractiveGuide(question, chunkContext)
        }

        val prompt = """
            Genera una guía visual e interactiva en español para explicar el concepto "${question.keyConcept}" en Sensei Pingüi.
            Pregunta asociada: ${question.questionText}
            Respuesta correcta: ${question.correctAnswer}
            Contexto del material: ${chunkContext.take(3000)}
            
            Crea:
            - 3 a 4 diagramNodes (causa, proceso, regla, resultado).
            - 2 a 3 comparisonRows (error común vs formulación correcta).
            - 3 videoSteps secuenciales con narración corta para TTS, punto de pausa con pregunta (checkpointQuestion), 3 opciones, índice correcto y bifurcaciones (remedialBranchExplanation si falla, masteryBranchTip si acierta).
            No inventes datos fuera del contexto; si falta algo, indícalo.
        """.trimIndent()

        return try {
            val jsonStr = runWithFallback(primaryVisualModel, fallbackVisualModel, "Guía visual interactiva") { model ->
                val sb = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) sb.append(delta)
                }
                sb.toString()
            }
            if (jsonStr.isBlank()) return buildLocalInteractiveGuide(question, chunkContext)
            parseVisualGuide(jsonStr, question, chunkContext)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppDiagnosticLogger.error(TAG, "Guía visual IA falló; usando esquema local", e)
            buildLocalInteractiveGuide(question, chunkContext)
        }
    }

    private fun parseVisualGuide(
        jsonStr: String,
        question: StudyQuestionEntity,
        chunkContext: String
    ): InteractiveVisualGuide {
        val obj = JSONObject(jsonStr.trim())
        val nodesArr = obj.optJSONArray("diagramNodes") ?: JSONArray()
        val nodes = (0 until nodesArr.length()).mapNotNull { i ->
            val n = nodesArr.optJSONObject(i) ?: return@mapNotNull null
            DiagramNode(
                id = n.optString("id", "n$i"),
                title = n.optString("title", "Concepto"),
                detail = n.optString("detail", ""),
                role = n.optString("role", "Paso")
            )
        }
        val compArr = obj.optJSONArray("comparisonRows") ?: JSONArray()
        val rows = (0 until compArr.length()).mapNotNull { i ->
            val c = compArr.optJSONObject(i) ?: return@mapNotNull null
            ComparisonItem(
                aspect = c.optString("aspect", "Criterio"),
                wrongOrCommonMistake = c.optString("wrongOrCommonMistake", ""),
                correctConcept = c.optString("correctConcept", "")
            )
        }
        val stepsArr = obj.optJSONArray("videoSteps") ?: JSONArray()
        val steps = (0 until stepsArr.length()).mapNotNull { i ->
            val s = stepsArr.optJSONObject(i) ?: return@mapNotNull null
            val optArr = s.optJSONArray("checkpointOptions") ?: JSONArray()
            val opts = (0 until optArr.length()).map { optArr.getString(it) }
            InteractiveVideoStep(
                stepNumber = s.optInt("stepNumber", i + 1),
                title = s.optString("title", "Paso ${i + 1}"),
                narration = s.optString("narration", ""),
                visualHighlight = s.optString("visualHighlight", ""),
                checkpointQuestion = s.optString("checkpointQuestion", ""),
                checkpointOptions = if (opts.size >= 2) opts else listOf("Sí, aplica la regla", "No siempre aplica", "Depende de otra variable"),
                correctOptionIndex = s.optInt("correctOptionIndex", 0).coerceIn(0, (opts.size - 1).coerceAtLeast(0)),
                remedialBranchExplanation = s.optString("remedialBranchExplanation", question.correctAnswer),
                masteryBranchTip = s.optString("masteryBranchTip", "Excelente, pasemos al siguiente nivel.")
            )
        }
        if (nodes.isEmpty() || steps.isEmpty()) {
            return buildLocalInteractiveGuide(question, chunkContext)
        }
        return InteractiveVisualGuide(
            title = obj.optString("title", question.keyConcept),
            conceptSummary = obj.optString("conceptSummary", question.correctAnswer),
            diagramNodes = nodes,
            comparisonRows = rows,
            videoSteps = steps,
            usedOfflineFallback = false
        )
    }

    suspend fun generateDiagramImage(conceptTitle: String, conceptSummary: String): Result<Bitmap> {
        return try {
            ensureFirebaseReady()
            val bitmap = withTimeout(IMAGE_TIMEOUT_MS) {
                val prompt = "Clean high-contrast educational infographic diagram on dark navy background (#0F172A) with cyan (#38BDF8) and gold (#F59E0B) nodes explaining: $conceptTitle. Core idea: $conceptSummary. Crisp minimal arrows, structured visual hierarchy, modern technical textbook illustration."
                val response = imageModel.generateContent(prompt)
                response.candidates.firstOrNull()
                    ?.content?.parts?.filterIsInstance<ImagePart>()
                    ?.firstOrNull()?.image
            }
            if (bitmap != null) {
                Result.success(bitmap)
            } else {
                Result.failure(IllegalStateException("El modelo no devolvió una imagen generada."))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppDiagnosticLogger.error(TAG, "Generación de imagen falló", e)
            Result.failure(Exception(toFriendlySpanishError(e), e))
        }
    }

    fun buildLocalQuestionsFromChunk(
        topicId: Long,
        pdfId: Long,
        chunkId: Long,
        pdfTitle: String,
        startPage: Int,
        endPage: Int,
        rawText: String
    ): List<StudyQuestionEntity> {
        val sentences = rawText
            .replace("\r", " ")
            .replace("\n", " ")
            .split(Regex("[.!?]+"))
            .map { it.trim() }
            .filter { it.length in 45..260 }
            .distinct()
            .take(3)

        if (sentences.isEmpty()) {
            return listOf(
                StudyQuestionEntity(
                    topicId = topicId,
                    pdfId = pdfId,
                    chunkId = chunkId,
                    questionText = "Según $pdfTitle (páginas $startPage–$endPage), ¿cuál es la idea principal que recuerda este fragmento?",
                    questionType = "OPEN",
                    correctAnswer = rawText.take(240).ifBlank { "Consulta las páginas $startPage–$endPage en el lector PDF local." },
                    keyConcept = "Comprensión de $pdfTitle (p. $startPage–$endPage)",
                    sourceHint = "Págs. $startPage–$endPage"
                )
            )
        }

        return sentences.mapIndexed { idx, sentence ->
            val words = sentence.split(" ").filter { it.length > 4 }
            val keyword = words.maxByOrNull { it.length } ?: "concepto"
            StudyQuestionEntity(
                topicId = topicId,
                pdfId = pdfId,
                chunkId = chunkId,
                questionText = "En relación con \"$keyword\" (en $pdfTitle, págs. $startPage–$endPage), explica qué establece el material sin mirar tus apuntes:",
                questionType = "OPEN",
                correctAnswer = sentence,
                keyConcept = "$keyword (Págs. $startPage–$endPage)",
                sourceHint = "Págs. $startPage–$endPage • Fragmento ${idx + 1}"
            )
        }
    }

    fun buildLocalEvaluation(
        question: StudyQuestionEntity,
        userAnswer: String,
        personality: AiPersonality
    ): EvaluationFeedback {
        val normalizedUser = userAnswer.lowercase().trim()
        val expectedTokens = question.correctAnswer.lowercase()
            .split(Regex("[^a-záéíóúñ0-9]+"))
            .filter { it.length >= 4 }
            .distinct()

        val matchedCount = if (expectedTokens.isEmpty()) 0 else expectedTokens.count { it in normalizedUser }
        val ratio = if (expectedTokens.isEmpty()) {
            if (normalizedUser.equals(question.correctAnswer.lowercase().trim(), ignoreCase = true)) 1f else 0f
        } else {
            matchedCount.toFloat() / expectedTokens.size.coerceAtLeast(1)
        }

        val isCorrect = ratio >= 0.65f || normalizedUser == question.correctAnswer.lowercase().trim()
        val isPartial = !isCorrect && ratio >= 0.30f
        val score = (ratio * 100).toInt().coerceIn(0, 100)

        val prefixComment = when (personality) {
            AiPersonality.STRICT_DRILL ->
                if (isCorrect) "Toshiro: Respuesta aceptable. Cumples lo mínimo exigido; mantén ese nivel sin confiarte."
                else "Toshiro: Esfuerzo insuficiente. Respondes a medias y sin rigor; corrige esa falta de preparación ahora mismo."
            AiPersonality.CALM_MENTOR ->
                if (isCorrect) "Sofi: Muy bien, captaste la idea base con claridad."
                else "Sofi: Vamos paso a paso: revisemos qué concepto base faltó reforzar aquí."
            AiPersonality.OPTIMISTIC_COACH ->
                if (isCorrect) "Marco: ¡Bien hecho! Acierto sólido, sigamos avanzando."
                else "Marco: Buen intento, pero falta precisión en ese punto. Ajústalo y seguimos."
        }

        return EvaluationFeedback(
            isCorrect = isCorrect,
            isPartial = isPartial,
            scorePercent = score,
            whatIsWrong = if (isCorrect) {
                "Tu respuesta coincide con los elementos centrales esperados (evaluación local sin conexión)."
            } else {
                "Tu respuesta omite términos clave o precisión respecto a '${question.keyConcept}'."
            },
            whyIsWrong = if (isCorrect) {
                "Cubres los conceptos clave presentes en ${question.sourceHint.ifBlank { "el material" }}."
            } else {
                "En el modo local sin conexión se compararon conceptos esenciales esperados y faltaron puntos fundamentales para sostener la afirmación."
            },
            howToFix = "Formulación de referencia: ${question.correctAnswer}",
            followUpQuestion = "Sin mirar la corrección, resume en una frase por qué '${question.keyConcept}' funciona así.",
            senseiComment = prefixComment,
            missingMaterialInfo = false,
            usedOfflineFallback = true
        )
    }

    fun buildLocalInteractiveGuide(
        question: StudyQuestionEntity,
        chunkContext: String
    ): InteractiveVisualGuide {
        val cleanContext = chunkContext.trim().take(280).ifBlank { question.correctAnswer }
        return InteractiveVisualGuide(
            title = "Esquema Local: ${question.keyConcept}",
            conceptSummary = question.correctAnswer,
            diagramNodes = listOf(
                DiagramNode("n1", "1. Pregunta / Problema", question.questionText, "Detonante"),
                DiagramNode("n2", "2. Evidencia del Material", cleanContext, "Base"),
                DiagramNode("n3", "3. Regla Correcta", question.correctAnswer, "Conclusión")
            ),
            comparisonRows = listOf(
                ComparisonItem(
                    aspect = question.keyConcept,
                    wrongOrCommonMistake = "Responder de memoria con frases vagas sin precisar la condición del material.",
                    correctConcept = question.correctAnswer
                )
            ),
            videoSteps = listOf(
                InteractiveVideoStep(
                    stepNumber = 1,
                    title = "Identificar el núcleo",
                    narration = "Observa primero qué pregunta exactamente el reto sobre ${question.keyConcept}.",
                    visualHighlight = question.questionText,
                    checkpointQuestion = "¿Qué es prioritario verificar antes de responder?",
                    checkpointOptions = listOf(
                        "Definir con precisión ${question.keyConcept}",
                        "Adivinar por intuición sin evidencia",
                        "Memorizar solo palabras sueltas"
                    ),
                    correctOptionIndex = 0,
                    remedialBranchExplanation = "Adivinar genera falsas premisas. Siempre ancla tu respuesta en la evidencia del documento.",
                    masteryBranchTip = "Correcto: anclar el núcleo evita caer en trampas conceptuales."
                ),
                InteractiveVideoStep(
                    stepNumber = 2,
                    title = "Contraste con el material",
                    narration = "La formulación correcta indica: ${question.correctAnswer}.",
                    visualHighlight = question.correctAnswer,
                    checkpointQuestion = "¿La formulación correcta coincide con la evidencia local?",
                    checkpointOptions = listOf(
                        "Sí, establece la regla exacta",
                        "No, contradice el temario"
                    ),
                    correctOptionIndex = 0,
                    remedialBranchExplanation = "Vuelve a leer el nodo 2 y compara palabra por palabra.",
                    masteryBranchTip = "¡Listo! Ya puedes volver a responder el mini-reto."
                )
            ),
            usedOfflineFallback = true
        )
    }
}
