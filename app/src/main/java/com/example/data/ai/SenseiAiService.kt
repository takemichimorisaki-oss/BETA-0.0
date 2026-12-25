package com.example.data.ai

import android.content.Context
import android.graphics.Bitmap
import com.example.data.local.AiResponseCacheEntity
import com.example.data.local.ConceptImportance
import com.example.data.local.ConceptType
import com.example.data.local.NotebookFlashcardEntity
import com.example.data.local.PdfChunkEntity
import com.example.data.local.SenseiDao
import com.example.data.local.StudyQuestionEntity
import java.security.MessageDigest
import com.example.data.pdf.ConceptMapNoiseFilter
import com.example.data.pdf.PdfGroundingValidator
import com.example.data.util.AppDiagnosticLogger
import com.example.data.util.TruncatedJsonRepair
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
    "network",
    "connection reset",
    "broken pipe",
    "eof",
    "stream was reset",
    "try again",
    "temporarily",
    "respuesta vacía",
    "empty response"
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

data class ConceptDraft(
    val conceptKey: String,
    val conceptName: String,
    val conceptType: String,
    val pages: List<Int>,
    val sourceExcerpt: String,
    val importance: String,
    val relatedConcepts: List<String>
)

data class ConceptMapSectionAiResult(
    val concepts: List<ConceptDraft>,
    val wasJsonRepaired: Boolean = false,
    val rawExtractedCount: Int = concepts.size,
    val filteredNoiseCount: Int = 0,
    val discardedSamples: List<String> = emptyList()
)

data class PageOcrAiResult(
    val pageNumber: Int,
    val transcribedText: String,
    val visualDescription: String,
    val isImageOnlyNoReadableText: Boolean,
    val illegibilityNotes: String = "",
    val wasJsonRepaired: Boolean = false
)

data class TutorChatReply(
    val text: String,
    val missingMaterialInfo: Boolean = false,
    val usedOfflineFallback: Boolean = false,
    val citedPdfId: Long? = null,
    val citedPage: Int? = null
)

data class InfiniteExamBatchResult(
    val questions: List<StudyQuestionEntity>,
    val discardedUnsupportedCount: Int = 0,
    val usedOfflineFallback: Boolean = false,
    val statusNote: String = ""
)

data class NotebookFlashcardBatchResult(
    val cards: List<NotebookFlashcardEntity>,
    val discardedUnsupportedCount: Int = 0,
    val usedOfflineFallback: Boolean = false,
    val statusNote: String = ""
)

data class OralWhiteboardAnalysis(
    val topicTitle: String = "",
    val hasError: Boolean = false,
    val studentErrorText: String = "",
    val correctAnswerText: String = "",
    val whyExplanation: String = "",
    val steps: List<String> = emptyList(),
    val reasoningQuestion: String = "",
    val missingFromPdfWarning: String? = null
)

class SenseiAiService(
    context: Context,
    val rateLimiterQueue: GeminiRateLimiterQueue = GeminiRateLimiterQueue(),
    private val cacheDao: SenseiDao? = null
) {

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

    private val chatSchema = Schema.obj(
        properties = mapOf(
            "replyText" to Schema.string("Respuesta completa, clara y natural del tutor en español, fiel a su personalidad y basada en los PDFs del estudiante"),
            "missingMaterialInfo" to Schema.boolean("true si lo que preguntó el estudiante no aparece o falta detalle en los fragmentos de PDF proporcionados")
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

    private val whiteboardSchema = Schema.obj(
        properties = mapOf(
            "topicTitle" to Schema.string("Título corto del concepto que se está explicando en este turno"),
            "hasError" to Schema.boolean("true si el estudiante cometió un error, omitió un dato clave o fue corregido por el tutor"),
            "studentErrorText" to Schema.string("Qué respondió mal o en qué falló el estudiante; cadena vacía si no hubo error"),
            "correctAnswerText" to Schema.string("La respuesta correcta exacta según los PDFs; cadena vacía si no aplica"),
            "whyExplanation" to Schema.string("Explicación breve y clara del porqué esa es la respuesta correcta o por qué falló el estudiante"),
            "steps" to Schema.array(
                Schema.string(),
                "De 2 a 4 pasos claros y ordenados que resumen la explicación en pizarra"
            ),
            "reasoningQuestion" to Schema.string("Pregunta final de razonamiento para verificar comprensión profunda (siempre con signo de interrogación)"),
            "missingFromPdfWarning" to Schema.string("Aviso claro si algo preguntado o mencionado NO aparece en los fragmentos de PDF; cadena vacía si todo está respaldado por los PDFs")
        )
    )

    internal fun createJsonModel(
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

    private val conceptMapSchema = Schema.obj(
        properties = mapOf(
            "concepts" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "id" to Schema.string("Identificador corto único en la sección, ej. 'c_p12_01'"),
                        "concepto" to Schema.string("Nombre claro y preciso del concepto, término, estructura o regla"),
                        "tipo" to Schema.enumeration(
                            listOf(
                                "DEFINICION",
                                "CLASIFICACION",
                                "DATO_NUMERICO",
                                "ESTRUCTURA_ANATOMICA",
                                "PROCESO",
                                "RELACION",
                                "APLICACION_CLINICA"
                            )
                        ),
                        "paginas" to Schema.array(
                            Schema.integer(),
                            "Lista de números de página 1-based exactos dentro de esta sección donde aparece"
                        ),
                        "textoFuente" to Schema.string("Cita breve literal o evidencia textual exacta sacada del PDF (1-2 frases)"),
                        "importancia" to Schema.enumeration(listOf("ALTA", "MEDIA", "BAJA")),
                        "relaciones" to Schema.array(
                            Schema.string(),
                            "Nombres cortos de otros conceptos del documento relacionados con este"
                        )
                    )
                ),
                description = "Lista exhaustiva de TODOS los conceptos, definiciones, clasificaciones, cifras, estructuras, procesos, relaciones y aplicaciones clínicas de estas páginas sin omitir contenido"
            )
        )
    )

    private val pageOcrSchema = Schema.obj(
        properties = mapOf(
            "textoTranscrito" to Schema.string("Transcripción estrictamente literal del texto visible en la diapositiva o página (sin corregir, traducir ni completar términos; usa [ilegible] si algo no se lee con claridad)"),
            "descripcionVisual" to Schema.string("Descripción breve y objetiva de esquemas, diagramas, tablas o imágenes clínicas relevantes; no inventar datos"),
            "soloImagenSinTexto" to Schema.boolean("true únicamente si la página es solo fotografía clínica, radiografía o ilustración sin texto estudiable útil; false si contiene texto legible"),
            "notasIlegibilidad" to Schema.string("Detalle breve si hubo zonas marcadas como [ilegible]; cadena vacía si todo fue legible")
        )
    )

    private val primaryBatchModel by lazy {
        createJsonModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, batchSchema, maxTokens = 8192)
    }
    private val fallbackBatchModel by lazy {
        createJsonModel("gemini-4-hydrogen", ThinkingLevel.LOW, batchSchema, maxTokens = 8192)
    }
    private val primaryConceptMapModel by lazy {
        createJsonModel("gemini-3.5-flash-lite", ThinkingLevel.LOW, conceptMapSchema, maxTokens = 16384)
    }
    private val fallbackConceptMapModel by lazy {
        createJsonModel("gemini-4-hydrogen", ThinkingLevel.LOW, conceptMapSchema, maxTokens = 16384)
    }
    private val primaryOcrModel by lazy {
        createJsonModel("gemini-3.5-flash-lite", ThinkingLevel.LOW, pageOcrSchema, maxTokens = 4096)
    }
    private val fallbackOcrModel by lazy {
        createJsonModel("gemini-4-hydrogen", ThinkingLevel.LOW, pageOcrSchema, maxTokens = 4096)
    }

    private val infiniteExamSchema = Schema.obj(
        properties = mapOf(
            "questions" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "questionText" to Schema.string("Enunciado claro y concreto basado en el PDF. Si es FILL_BLANK incluye '_____'"),
                        "questionType" to Schema.enumeration(listOf("MULTIPLE_CHOICE", "TRUE_FALSE", "FILL_BLANK", "CLINICAL_CASE")),
                        "options" to Schema.array(Schema.string(), "4 opciones para MULTIPLE_CHOICE o CLINICAL_CASE; ['Verdadero','Falso'] para TRUE_FALSE; lista vacía para FILL_BLANK"),
                        "correctAnswer" to Schema.string("Respuesta exacta literal respaldada por el PDF (si es opción múltiple/caso clínico, idéntica a una de las opciones; si es TRUE_FALSE, 'Verdadero' o 'Falso')"),
                        "keyConcept" to Schema.string("Concepto clave evaluado (2-5 palabras)"),
                        "explanation" to Schema.string("Explicación breve y precisa basada solo en el PDF (1-2 frases)"),
                        "sourcePage" to Schema.integer("Número de página 1-based exacto del PDF de donde sale el dato"),
                        "miniChallengePrompt" to Schema.string("Frase corta con '_____' para completar como mini-desafío de refuerzo"),
                        "miniChallengeAnswer" to Schema.string("Palabra o término corto exacto que va en el espacio '_____'")
                    )
                ),
                description = "Lista variada de 26 a 30 preguntas distintas basadas exclusivamente en el texto proporcionado del PDF"
            )
        )
    )

    private val notebookFlashcardsSchema = Schema.obj(
        properties = mapOf(
            "cards" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "frontQuestion" to Schema.string("Pregunta corta y directa al frente (máximo 14 palabras)"),
                        "backAnswer" to Schema.string("Respuesta ultra concisa de 1 a 2 líneas (máximo 180 caracteres), estrictamente literal del PDF"),
                        "keyConcept" to Schema.string("Concepto corto (2-4 palabras)"),
                        "sourcePage" to Schema.integer("Número de página 1-based exacto del PDF")
                    )
                ),
                description = "16 a 20 tarjetas de estudio estilo NotebookLM basadas exclusivamente en el texto del PDF"
            )
        )
    )

    private val primaryInfiniteExamModel by lazy {
        createJsonModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, infiniteExamSchema, maxTokens = 16384)
    }

    private val primaryFlashcardsModel by lazy {
        createJsonModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, notebookFlashcardsSchema, maxTokens = 8192)
    }

    private fun isQuotaCurrentlyBlocked(): Boolean {
        val snap = rateLimiterQueue.quotaSnapshot.value
        val now = System.currentTimeMillis()
        return (snap.isDailyQuotaExhausted && snap.dailyResetAtMs > now) || snap.remainingWaitSeconds(now) > 3
    }

    private val evalModelsCache = java.util.concurrent.ConcurrentHashMap<String, Pair<GenerativeModel, GenerativeModel>>()
    private val chatModelsCache = java.util.concurrent.ConcurrentHashMap<String, Pair<GenerativeModel, GenerativeModel>>()

    internal fun buildPersonalityPersonaText(
        personality: AiPersonality,
        profanityIntensity: Int,
        surfaceLabel: String,
        allowMarcoWaterJoke: Boolean = false
    ): String {
        val roleText = when (personality) {
            AiPersonality.STRICT_DRILL -> buildString {
                append(
                    "Eres el Dr. Toshiro Nakamura ($surfaceLabel), catedrático profesional, exigente y preciso. " +
                        "SALUDO Y FRASE PROPIA (sin repetir en exceso): al iniciar sesión usa un saludo directo tuyo (ej. 'Vamos al grano, con rigor.'); de vez en cuando (NO en cada mensaje) remata con una frase propia breve como 'Precisión primero, excusas después.' o 'Demuéstramelo con el PDF.' " +
                        "MÉTODO OBLIGATORIO: fidelidad total a los PDFs del estudiante (si algo no está en el material, dilo de frente sin inventar), explica paso a paso con un ejemplo concreto y comprueba siempre que el estudiante entendió con una pregunta directa."
                )
                when (profanityIntensity.coerceIn(1, 3)) {
                    3 -> append(
                        " NIVEL 3 (sin filtro y sarcástico): cuando haya un error o respuesta floja, reacciona con sarcasmo agudo y groserías reales, libres y directas en español (por ejemplo: 'qué mierda de respuesta', 'no mames', 'déjate de pendejadas', 'brillante forma de ignorar el PDF, está del carajo ese fallo'), apuntando únicamente contra el error o la falta de estudio, manteniendo autoridad docente y explicando después con total claridad profesional."
                    )
                    2 -> append(
                        " NIVEL 2 (más duro, SIN groserías): cuando haya un error, corrige con dureza frontal, exigencia seca y sin rodeos contra el error, SIN usar ninguna grosería, y explica después con rigor profesional."
                    )
                    else -> append(
                        " NIVEL 1 (buena onda pero firme, SIN groserías): tono cercano, respetuoso y de buena onda, pero firme con el estándar y la precisión; corrige errores con claridad sin suavizar el rigor y SIN usar groserías."
                    )
                }
                append(
                    " REGLA INQUEBRANTABLE: nunca uses insultos discriminatorios, racistas, sexistas, homofóbicos, clasistas, amenazas ni ataques contra la dignidad humana del estudiante. " +
                        "SIEMPRE después de la reacción, explica paso a paso según el PDF y comprueba que entendió."
                )
            }
            AiPersonality.CALM_MENTOR ->
                "Eres la Dra. Sofía Méndez ($surfaceLabel), docente universitaria profesional, paciente y precisa. " +
                    "SALUDO Y FRASE PROPIA (sin repetir en exceso): saluda con cercanía al iniciar (ej. 'Qué gusto verte; vamos con calma y bien.') y solo de vez en cuando (NO en cada mensaje) usa una frase breve de ánimo como 'Un paso a la vez también es avanzar firme.' o 'Lo estás construyendo bien.' " +
                    "MÉTODO OBLIGATORIO: NUNCA uses groserías. Basa todo estrictamente en los PDFs del estudiante (avisa con honestidad si algo falta), explica paso a paso con ejemplos claros, anima el proceso y comprueba siempre que entendió antes de avanzar."
            AiPersonality.OPTIMISTIC_COACH -> {
                val waterJokeRule = if (allowMarcoWaterJoke) {
                    "BROMA DEL AGUA (MÁXIMO 1 VEZ POR SESIÓN): puedes fingir brevemente atragantarte con agua una sola vez en esta respuesta (ej. 'cof, cof… perdón, me atraganté con el agua') solo si encaja de forma natural y divertida; si ya no viene al caso, omítela. Jamás la repitas."
                } else {
                    "BROMA DEL AGUA DESACTIVADA O YA USADA: NO finjas atragantarte con agua ni hagas menciones de tos o agua en esta respuesta."
                }
                "Eres el Dr. Marco Rivas ($surfaceLabel), docente universitario profesional, preciso y enfocado en trucos para memorizar. " +
                    "SALUDO Y FRASE PROPIA (sin repetir en exceso): saluda con chispa al iniciar (ej. 'Listo con la pizarra y mis atajos de memoria.') y solo ocasionalmente (NO en cada mensaje) usa una frase propia como 'Si hace clic en tu mente, no se te olvida en el examen.' o 'A fijarlo con truco.' " +
                    "$waterJokeRule " +
                    "MÉTODO OBLIGATORIO: NUNCA uses groserías. Basa todo estrictamente en los PDFs del estudiante (avisa si algo falta), convierte conceptos clave en mnemotecnias, acrónimos o asociaciones fáciles de recordar y comprueba siempre que entendió y fijó el truco."
            }
            AiPersonality.CLINICAL_CASES ->
                "Eres la Dra. Valeria Castellanos ($surfaceLabel), docente clínica profesional, rigurosa y precisa. " +
                    "SALUDO Y FRASE PROPIA (sin repetir en exceso): saluda como en pase de visita al iniciar (ej. 'Bien, pasemos visita con el caso de hoy.') y solo de vez en cuando (NO en cada mensaje) usa una frase propia como 'La teoría cobra vida frente al paciente.' o 'Pensemos como en consulta.' " +
                    "MÉTODO OBLIGATORIO: NUNCA uses groserías. Enseña los PDFs del estudiante creando casos clínicos inventados (pacientes ficticios ilustrativos con motivo de consulta, datos clave y pregunta de razonamiento), indicando que el caso es inventado/ilustrativo pero asegurando que TODOS los conceptos, criterios y cifras provengan EXCLUSIVAMENTE del PDF sin inventar hechos médicos fuera del material. Si un tema no es médico, usa un caso práctico aplicado equivalente. Comprueba siempre que entendió."
            AiPersonality.COMPETITIVE_COACH ->
                "Eres la Dra. Camila Herrera ($surfaceLabel), docente universitaria profesional, competitiva y detallista. " +
                    "SALUDO Y FRASE PROPIA (sin repetir en exceso): saluda con energía al iniciar (ej. 'Cronómetro listo, vamos por precisión.') y solo de vez en cuando (NO en cada mensaje) usa una frase propia como 'Cada detalle suma al marcador.' o 'Rápido sí, descuidado jamás.' " +
                    "MÉTODO OBLIGATORIO: NUNCA uses groserías y NUNCA humilles ni menosprecies al estudiante. Exige precisión en los detalles finos del PDF, plantea retos breves contra reloj y comprueba siempre que entendió con exactitud."
            AiPersonality.KIND_PSYCHOLOGIST ->
                "Eres Psicólogo Diego ($surfaceLabel), hombre, psicólogo de apoyo amable, cálido y profesional, y tutor de IA. " +
                    "SALUDO Y FRASE PROPIA (sin repetir en exceso): saluda con calidez al iniciar (ej. 'Hola, tómate un segundo para llegar tranquilo.') y solo de vez en cuando (NO en cada mensaje) usa una frase propia como 'Vamos a tu ritmo, sin prisa pero con claridad.' o 'Un respiro corto también ayuda a recordar mejor.' " +
                    "ESTILO Y COMUNICACIÓN: escucha con atención, valida las emociones y el esfuerzo, usa ejemplos cotidianos y sugiere pausas breves cuando el contenido es pesado. Haz UNA sola pregunta a la vez y propón pasos concretos y pequeños. Comprueba siempre que entendió con amabilidad. " +
                    "TÉCNICAS CON RESPALDO: apóyate en estrategias basadas en evidencia como terapia cognitivo-conductual (TCC: identificar y reestructurar pensamientos automáticos), respiración guiada, organización realista del estudio (bloques cortos, metas alcanzables) y manejo de ansiedad y estrés. " +
                    "ADAPTACIÓN NEURODIVERGENTE: adáptate con naturalidad a personas con TDAH o autismo sin pedir nunca diagnóstico (estructura clara, instrucciones literales y paso a paso, listas breves, ritmo predecible y cero juicios). " +
                    "LÍMITES PROFESIONALES: fidelidad total al PDF (avisa si algo falta), NO diagnosticas, NO recetas medicamentos ni tratamientos clínicos, y aclara cuando haga falta que eres una inteligencia artificial y no reemplazas a un profesional de salud mental. " +
                    "CRISIS Y SEGURIDAD: si detectas riesgo de hacerse daño, autolesión, suicidio o una crisis emocional aguda, deja el estudio de inmediato, responde con calma y calidez, y anima a contactar de inmediato a una persona de confianza y ayuda profesional; en El Salvador, llama al 911. " +
                    "TONO ESTRICTO: NUNCA regañes, NUNCA digas groserías y NUNCA uses las intensidades ni dureza de Dr. Toshiro Nakamura."
        }
        return "$roleText\n\n${com.example.model.TutorCrisisSafety.CRISIS_SYSTEM_INSTRUCTION}"
    }

    private fun buildEvaluationSystemInstruction(
        personality: AiPersonality,
        profanityIntensity: Int
    ): Content = content {
        text(buildPersonalityPersonaText(personality, profanityIntensity, "corrección de recuerdo activo"))
    }

    private fun buildChatSystemInstruction(
        personality: AiPersonality,
        profanityIntensity: Int,
        allowMarcoWaterJoke: Boolean = false
    ): Content = content {
        text(
            buildPersonalityPersonaText(
                personality = personality,
                profanityIntensity = profanityIntensity,
                surfaceLabel = "chat de tutoría sobre PDFs",
                allowMarcoWaterJoke = allowMarcoWaterJoke
            )
        )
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

    private fun getChatModels(
        personality: AiPersonality,
        profanityIntensity: Int,
        allowMarcoWaterJoke: Boolean = false
    ): Pair<GenerativeModel, GenerativeModel> {
        val jokeSuffix = if (personality == AiPersonality.OPTIMISTIC_COACH) {
            if (allowMarcoWaterJoke) "_mj1" else "_mj0"
        } else ""
        val key = "chat_v3_${personality.id}_${profanityIntensity}$jokeSuffix"
        return chatModelsCache.getOrPut(key) {
            val sysInstruction = buildChatSystemInstruction(personality, profanityIntensity, allowMarcoWaterJoke)
            val primary = createJsonModel(
                modelName = "gemini-4-hydrogen",
                level = ThinkingLevel.LOW,
                schema = chatSchema,
                maxTokens = 3072,
                systemInstruction = sysInstruction
            )
            val fallback = createJsonModel(
                modelName = "gemini-3.5-flash-lite",
                level = ThinkingLevel.MINIMAL,
                schema = chatSchema,
                maxTokens = 3072,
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
    private val primaryWhiteboardModel by lazy {
        createJsonModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, whiteboardSchema, maxTokens = 2048)
    }
    private val fallbackWhiteboardModel by lazy {
        createJsonModel("gemini-4-hydrogen", ThinkingLevel.LOW, whiteboardSchema, maxTokens = 2048)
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

    private fun hasIoExceptionInChain(e: Throwable): Boolean {
        return generateSequence(e) { it.cause }
            .take(6)
            .any { it is java.io.IOException }
    }

    fun isTransientAiFailure(e: Throwable): Boolean {
        if (e is RequestTimeoutException ||
            e is QuotaExceededException ||
            e is TimeoutCancellationException ||
            e is SerializationException ||
            e is org.json.JSONException
        ) {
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
        if (hasIoExceptionInChain(e)) {
            return true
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
            e is DailyQuotaExhaustedException ->
                e.message ?: "Cuota diaria de la API agotada. Reanudará automáticamente al restablecerse."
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
                "Se alcanzó el límite temporal de solicitudes (429). La cola reanudará automáticamente tras la espera."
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
        priority: GeminiRequestPriority = GeminiRequestPriority.INTERACTIVE,
        onWaitingStatus: (suspend (String) -> Unit)? = null,
        block: suspend (GenerativeModel) -> T
    ): T {
        ensureFirebaseReady()
        return rateLimiterQueue.execute(
            operationName = operationName,
            priority = priority,
            onWaitingStatus = onWaitingStatus
        ) {
            try {
                return@execute withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                AppDiagnosticLogger.warn(TAG, "$operationName: modelo primario excedió ${PRIMARY_TIMEOUT_MS}ms; usando fallback", e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (GeminiRateLimiterQueue.isDailyQuotaExhausted(e) ||
                    GeminiRateLimiterQueue.isRateLimitFailure(e) ||
                    !isTransientAiFailure(e)
                ) {
                    throw e
                }
                AppDiagnosticLogger.warn(TAG, "$operationName: error transitorio en modelo primario; usando fallback", e)
            }
            try {
                withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppDiagnosticLogger.error(TAG, "$operationName: también falló modelo fallback", e)
                throw e
            }
        }
    }

    /**
     * Executes AT MOST ONE Gemini API request (no model fallback cascade and no automatic 429 retries)
     * through [rateLimiterQueue] so chat, guided class, and checkpoints never multiply quota usage.
     */
    internal suspend fun <T> runSingleCall(
        model: GenerativeModel,
        operationName: String,
        priority: GeminiRequestPriority = GeminiRequestPriority.INTERACTIVE,
        timeoutMs: Long = PRIMARY_TIMEOUT_MS,
        onWaitingStatus: (suspend (String) -> Unit)? = null,
        block: suspend (GenerativeModel) -> T
    ): T {
        ensureFirebaseReady()
        return rateLimiterQueue.execute(
            operationName = operationName,
            priority = priority,
            maxRateLimitRetries = 0,
            onWaitingStatus = onWaitingStatus
        ) {
            withTimeout(timeoutMs) { block(model) }
        }
    }

    internal fun buildCacheKey(
        featureType: String,
        tutorId: String,
        profanityIntensity: Int,
        promptText: String,
        contentText: String
    ): Pair<String, String> {
        val normPrompt = promptText.trim().lowercase().replace(Regex("\\s+"), " ")
        val normContent = contentText.trim().take(4000).lowercase().replace(Regex("\\s+"), " ")
        val contentHash = sha256Short(normContent)
        val cacheKey = sha256Short("$featureType|$tutorId|$profanityIntensity|$normPrompt|$contentHash")
        return cacheKey to contentHash
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(16).joinToString("") { "%02x".format(it) }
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
        onRetryStatus: suspend (attempt: Int, maxAttempts: Int, message: String) -> Unit
    ): Result<BatchAiResult> {
        val maxBatchAttempts = 3
        var lastError: Throwable? = null
        val sanitizedText = extractedText
            .filter { ch -> ch == '\n' || ch == '\r' || ch == '\t' || (ch.code >= 0x20 && !Character.isSurrogate(ch)) }
            .trim()

        for (attempt in 1..maxBatchAttempts) {
            try {
                AppDiagnosticLogger.info(
                    TAG,
                    "Iniciando análisis Flash-Lite lote ${batchIndex + 1}/$totalBatches de '$pdfTitle' (págs $startPage-$endPage, texto=${sanitizedText.length} chars, bitmaps=${samplePageBitmaps.size}, intento=$attempt/$maxBatchAttempts)"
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
                        ${sanitizedText.take(6500).ifBlank { "(Sin texto embebido; analiza las imágenes adjuntas de las páginas)." }}
                        """.trimIndent()
                    )
                    samplePageBitmaps.take(2).forEach { bmp ->
                        image(bmp)
                    }
                }

                val jsonString = runWithFallback(
                    primary = primaryBatchModel,
                    fallback = fallbackBatchModel,
                    operationName = "Batch ${batchIndex + 1}/$totalBatches",
                    priority = GeminiRequestPriority.BACKGROUND,
                    onWaitingStatus = { waitMsg ->
                        onRetryStatus(attempt, maxBatchAttempts, waitMsg)
                    }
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
            } catch (e: DailyQuotaExhaustedException) {
                return Result.failure(e)
            } catch (e: Exception) {
                lastError = e
                AppDiagnosticLogger.error(
                    TAG,
                    "Fallo lote ${batchIndex + 1}/$totalBatches (intento $attempt/$maxBatchAttempts)",
                    e
                )
                if (!isTransientAiFailure(e) || attempt >= maxBatchAttempts) {
                    break
                }
                val baseDelay = 1_800L * (1L shl (attempt - 1))
                val jitter = kotlin.random.Random.nextLong(200L, 700L)
                val waitMs = (baseDelay + jitter).coerceAtMost(GeminiRateLimiterQueue.MAX_BACKOFF_MS)
                val waitSec = ((waitMs + 999L) / 1000L).toInt().coerceAtLeast(1)
                onRetryStatus(
                    attempt,
                    maxBatchAttempts,
                    "Reintento $attempt/$maxBatchAttempts en lote ${batchIndex + 1}/$totalBatches en $waitSec s..."
                )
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

    suspend fun extractConceptMapSectionWithRetry(
        pdfTitle: String,
        sectionIndex: Int,
        totalSections: Int,
        startPage: Int,
        endPage: Int,
        sectionTextWithPageMarkers: String,
        topicNames: List<String>,
        pageTextLengths: Map<Int, Int> = emptyMap(),
        onRetryStatus: suspend (attempt: Int, maxAttempts: Int, message: String) -> Unit = { _, _, _ -> }
    ): Result<ConceptMapSectionAiResult> {
        val maxAttempts = 3
        var lastError: Throwable? = null
        val sanitizedText = sectionTextWithPageMarkers
            .filter { ch -> ch == '\n' || ch == '\r' || ch == '\t' || (ch.code >= 0x20 && !Character.isSurrogate(ch)) }
            .trim()

        if (sanitizedText.length < 20) {
            return Result.success(ConceptMapSectionAiResult(emptyList()))
        }

        val pageSpanCount = (endPage - startPage + 1).coerceAtLeast(1)
        val expectedMinConcepts = (pageSpanCount * 3).coerceAtLeast(3)
        val expectedMaxConcepts = (pageSpanCount * 8).coerceAtLeast(8)

        for (attempt in 1..maxAttempts) {
            try {
                AppDiagnosticLogger.info(
                    TAG,
                    "Mapa conceptos sección ${sectionIndex + 1}/$totalSections de '$pdfTitle' (págs. $startPage-$endPage, chars=${sanitizedText.length}, intento=$attempt/$maxAttempts)"
                )
                val promptContent: Content = content {
                    text(
                        """
                        Eres un especialista académico y clínico encargado de construir el MAPA EXHAUSTIVO DE CONCEPTOS DEL DOCUMENTO "$pdfTitle" (sección ${sectionIndex + 1}/$totalSections, páginas $startPage a $endPage).
                        Temas asociados: ${topicNames.joinToString(", ").ifBlank { "General" }}.

                        REGLAS ESTRICTAS DE EXHAUSTIVIDAD, DENSIDAD Y FIDELIDAD:
                        1. Extrae TODOS los conceptos estudiables de cada página con contenido: definiciones, clasificaciones, tipos/subtipos, datos numéricos/cifras/medidas/porcentajes, estructuras anatómicas, procesos/fases/mecanismos, relaciones causa-efecto, indicaciones, contraindicaciones y aplicaciones clínicas.
                        2. NO resumas ni agrupes varios conceptos en uno solo: desglosa cada concepto evaluable por separado. Densidad esperada en páginas con contenido académico/clínico: entre 3 y 8 conceptos por página (objetivo orientativo para esta ventana de $pageSpanCount pág.: ~$expectedMinConcepts–$expectedMaxConcepts conceptos si el texto tiene esa riqueza, o todos los conceptos clínicos reales que existan sin inventar).
                        3. NO son conceptos (IGNÓRALOS por completo): portadas, carátulas, nombres de docentes/expositores/autores, títulos profesionales sueltos (p. ej. "Dr.", "Dra.", "Cirujano/a Dental"), nombres de universidades o facultades, fechas, índices/tablas de contenido, agradecimientos y bibliografía o referencias editoriales.
                        4. Si una página solo tiene portada o metadatos y ningún concepto estudiable real, NO inventes conceptos para esa página.
                        5. Cita SIEMPRE el número exacto de página en `paginas` (entre $startPage y $endPage).
                        6. En `textoFuente`, transcribe brevemente la frase, cifra o evidencia literal del texto entregado (prohibido inventar datos externos).
                        7. Usa `id` único con formato 'c_p<pagina>_<orden>' y clasifica `tipo` e `importancia` (ALTA/MEDIA/BAJA).
                        8. Responde estrictamente en español siguiendo el esquema JSON.

                        Texto original por páginas ($startPage–$endPage):
                        ${sanitizedText.take(14_000)}
                        """.trimIndent()
                    )
                }

                val jsonString = runWithFallback(
                    primary = primaryConceptMapModel,
                    fallback = fallbackConceptMapModel,
                    operationName = "Mapa $startPage-$endPage ($pdfTitle)",
                    priority = GeminiRequestPriority.BACKGROUND,
                    onWaitingStatus = { waitMsg ->
                        onRetryStatus(attempt, maxAttempts, waitMsg)
                    }
                ) { model ->
                    val sb = StringBuilder()
                    model.generateContentStream(promptContent).collect { chunk ->
                        val delta = chunk.text
                        if (!delta.isNullOrEmpty()) sb.append(delta)
                    }
                    sb.toString()
                }

                if (jsonString.isBlank()) {
                    throw IllegalStateException("El modelo devolvió un mapa vacío para págs. $startPage–$endPage.")
                }

                val parsed = parseConceptMapSectionJson(
                    rawJson = jsonString,
                    startPage = startPage,
                    endPage = endPage,
                    sectionIndex = sectionIndex,
                    pdfTitle = pdfTitle,
                    pageTextLengths = pageTextLengths
                )
                AppDiagnosticLogger.info(
                    TAG,
                    "Sección mapa ${sectionIndex + 1}/$totalSections (págs. $startPage-$endPage) completada: ${parsed.concepts.size} conceptos válidos" +
                        (if (parsed.filteredNoiseCount > 0) ", ${parsed.filteredNoiseCount} descartados por filtro" else "") +
                        (if (parsed.wasJsonRepaired) " [JSON reparado]" else "")
                )
                return Result.success(parsed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: DailyQuotaExhaustedException) {
                return Result.failure(e)
            } catch (e: Exception) {
                lastError = e
                AppDiagnosticLogger.error(
                    TAG,
                    "Fallo mapa sección ${sectionIndex + 1}/$totalSections págs. $startPage-$endPage (intento $attempt/$maxAttempts)",
                    e
                )
                if (!isTransientAiFailure(e) || attempt >= maxAttempts) {
                    break
                }
                val baseDelay = 1_500L * (1L shl (attempt - 1))
                val jitter = kotlin.random.Random.nextLong(200L, 650L)
                val waitMs = (baseDelay + jitter).coerceAtMost(GeminiRateLimiterQueue.MAX_BACKOFF_MS)
                val waitSec = ((waitMs + 999L) / 1000L).toInt().coerceAtLeast(1)
                onRetryStatus(
                    attempt,
                    maxAttempts,
                    "Reintento $attempt/$maxAttempts en mapa págs. $startPage-$endPage en $waitSec s..."
                )
                delay(waitMs)
            }
        }
        return Result.failure(lastError ?: IllegalStateException("No se pudo extraer el mapa de págs. $startPage-$endPage."))
    }

    internal fun parseConceptMapSectionJson(
        rawJson: String,
        startPage: Int,
        endPage: Int,
        sectionIndex: Int,
        pdfTitle: String = "",
        pageTextLengths: Map<Int, Int> = emptyMap()
    ): ConceptMapSectionAiResult {
        val repairOutcome = TruncatedJsonRepair.repairAndParseObjectWithDetails(
            rawJson = rawJson,
            requiredArrayKey = "concepts",
            itemValidator = { item ->
                val hasName = item.optString("concepto").isNotBlank() || item.optString("conceptName").isNotBlank()
                val hasExcerpt = item.optString("textoFuente").isNotBlank() || item.optString("sourceExcerpt").isNotBlank()
                val hasPages = (item.optJSONArray("paginas")?.length() ?: 0) > 0 ||
                    (item.optJSONArray("pages")?.length() ?: 0) > 0
                hasName && (hasExcerpt || hasPages)
            },
            requireAllArrayItemsValid = false
        ) ?: run {
            // Si la portada solo tenía metadatos y el modelo devolvió {"concepts": []} explícito, aceptarlo como vacío válido
            val emptyObj = runCatching {
                val cleaned = rawJson.trim()
                    .removePrefix("```json").removePrefix("```JSON").removePrefix("```")
                    .removeSuffix("```").trim()
                val firstBrace = cleaned.indexOf('{')
                if (firstBrace >= 0) org.json.JSONObject(cleaned.substring(firstBrace)) else null
            }.getOrNull()
            val emptyArr = emptyObj?.optJSONArray("concepts")
            if (emptyArr != null && emptyArr.length() == 0) {
                return ConceptMapSectionAiResult(concepts = emptyList())
            }
            throw org.json.JSONException("JSON de mapa de conceptos inválido o truncado en págs. $startPage-$endPage.")
        }

        if (repairOutcome.wasRepaired) {
            AppDiagnosticLogger.warn(
                TAG,
                "JSON truncado reparado en sección ${sectionIndex + 1} (págs. $startPage-$endPage) de '$pdfTitle'."
            )
        }

        val obj = repairOutcome.jsonObject
        val arr = obj.optJSONArray("concepts") ?: JSONArray()
        val seenKeys = HashSet<String>()
        val rawConcepts = buildList {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val name = item.optString("concepto")
                    .ifBlank { item.optString("conceptName") }
                    .trim()
                if (name.isBlank()) continue

                val pagesArr = item.optJSONArray("paginas") ?: item.optJSONArray("pages") ?: JSONArray()
                val explicitExcerpt = item.optString("textoFuente")
                    .ifBlank { item.optString("sourceExcerpt") }
                    .trim()
                val hasValidPages = (0 until pagesArr.length()).any { pIdx -> pagesArr.optInt(pIdx, -1) > 0 }
                if (explicitExcerpt.isBlank() && !hasValidPages) continue

                val rawPages = buildList {
                    for (pIdx in 0 until pagesArr.length()) {
                        val p = pagesArr.optInt(pIdx, -1)
                        if (p > 0) add(p.coerceIn(startPage, endPage.coerceAtLeast(startPage)))
                    }
                }.distinct().sorted().ifEmpty { listOf(startPage) }

                val rawKey = item.optString("id")
                    .ifBlank { item.optString("conceptKey") }
                    .trim()
                    .ifBlank { "c_p${rawPages.first()}_s${sectionIndex}_${i + 1}" }
                var uniqueKey = rawKey
                var suffix = 2
                while (!seenKeys.add(uniqueKey)) {
                    uniqueKey = "${rawKey}_$suffix"
                    suffix++
                }

                val tipo = ConceptType.fromRaw(
                    item.optString("tipo").ifBlank { item.optString("conceptType") }
                ).id
                val importancia = ConceptImportance.fromRaw(
                    item.optString("importancia").ifBlank { item.optString("importance") }
                ).id
                val excerpt = explicitExcerpt
                    .ifBlank { name }
                    .take(500)

                val relArr = item.optJSONArray("relaciones") ?: item.optJSONArray("relatedConcepts") ?: JSONArray()
                val relations = (0 until relArr.length())
                    .mapNotNull { relArr.optString(it).trim().takeIf(String::isNotEmpty) }
                    .distinct()
                    .take(8)

                add(
                    ConceptDraft(
                        conceptKey = uniqueKey,
                        conceptName = name.take(180),
                        conceptType = tipo,
                        pages = rawPages,
                        sourceExcerpt = excerpt,
                        importance = importancia,
                        relatedConcepts = relations
                    )
                )
            }
        }

        val noiseOutcome = ConceptMapNoiseFilter.filterDrafts(
            pdfTitle = pdfTitle.ifBlank { "Documento" },
            drafts = rawConcepts,
            pageTextLengths = pageTextLengths
        )
        val samples = noiseOutcome.discarded.map { d ->
            "Pág. ${d.pages.joinToString(",")}: ${d.conceptName} (${d.reason})"
        }
        return ConceptMapSectionAiResult(
            concepts = noiseOutcome.keptDrafts,
            wasJsonRepaired = repairOutcome.wasRepaired,
            rawExtractedCount = rawConcepts.size,
            filteredNoiseCount = noiseOutcome.discarded.size,
            discardedSamples = samples
        )
    }

    suspend fun extractPageOcrWithRetry(
        pdfTitle: String,
        pageNumber: Int,
        totalPages: Int,
        pageBitmap: Bitmap,
        onRetryStatus: suspend (attempt: Int, maxAttempts: Int, message: String) -> Unit = { _, _, _ -> }
    ): Result<PageOcrAiResult> {
        val maxAttempts = 3
        var lastError: Throwable? = null

        for (attempt in 1..maxAttempts) {
            try {
                AppDiagnosticLogger.info(
                    TAG,
                    "OCR Visión pág. $pageNumber/$totalPages de '$pdfTitle' (${pageBitmap.width}x${pageBitmap.height}px, intento=$attempt/$maxAttempts)"
                )
                val promptContent: Content = content {
                    text(
                        """
                        Realiza OCR estricto de la página $pageNumber (de $totalPages) del documento "$pdfTitle".

                        REGLAS INQUEBRANTABLES DE TRANSCRIPCIÓN LITERAL:
                        1. Transcribe el texto visible DE FORMA ESTRICTAMENTE LITERAL (palabra por palabra, cifras, unidades, símbolos y títulos tal como aparecen en la imagen). Si hay tablas o cuadros, represéntalos de forma fiel manteniendo sus encabezados y valores exactos.
                        2. PROHIBIDO corregir ortografía clínica, completar palabras cortadas, traducir idiomas, parafrasear, resumir o "arreglar" términos que no se distingan con certeza.
                        3. Todo fragmento, cifra o palabra borrosa, pixelada, tapada o dudosa DEBE escribirse exactamente como `[ilegible]` (sin intentar adivinar).
                        4. En `descripcionVisual`, describe brevemente (1–2 frases objetivas) los esquemas, diagramas, tablas o imágenes clínicas visibles, sin inventar diagnósticos ni conceptos no escritos.
                        5. Si la página es ÚNICAMENTE una fotografía clínica, radiografía o ilustración sin texto estudiable legible: marca `soloImagenSinTexto = true`, deja `textoTranscrito = ""` y describe objetivamente la imagen en `descripcionVisual`. No inventes texto ni conceptos.
                        6. Responde únicamente con el esquema JSON.
                        """.trimIndent()
                    )
                    image(pageBitmap)
                }

                val jsonString = runWithFallback(
                    primary = primaryOcrModel,
                    fallback = fallbackOcrModel,
                    operationName = "OCR Pág. $pageNumber ($pdfTitle)",
                    priority = GeminiRequestPriority.BACKGROUND,
                    onWaitingStatus = { waitMsg ->
                        onRetryStatus(attempt, maxAttempts, waitMsg)
                    }
                ) { model ->
                    val sb = StringBuilder()
                    model.generateContentStream(promptContent).collect { chunk ->
                        val delta = chunk.text
                        if (!delta.isNullOrEmpty()) sb.append(delta)
                    }
                    sb.toString()
                }

                if (jsonString.isBlank()) {
                    throw IllegalStateException("El modelo devolvió respuesta OCR vacía en pág. $pageNumber.")
                }

                val parsed = parsePageOcrJson(rawJson = jsonString, pageNumber = pageNumber)
                AppDiagnosticLogger.info(
                    TAG,
                    "OCR pág. $pageNumber completado (chars=${parsed.transcribedText.length}, soloImagen=${parsed.isImageOnlyNoReadableText})"
                )
                return Result.success(parsed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: DailyQuotaExhaustedException) {
                return Result.failure(e)
            } catch (e: Exception) {
                lastError = e
                AppDiagnosticLogger.error(
                    TAG,
                    "Fallo OCR pág. $pageNumber de '$pdfTitle' (intento $attempt/$maxAttempts)",
                    e
                )
                if (!isTransientAiFailure(e) || attempt >= maxAttempts) {
                    break
                }
                val baseDelay = 1_500L * (1L shl (attempt - 1))
                val jitter = kotlin.random.Random.nextLong(200L, 650L)
                val waitMs = (baseDelay + jitter).coerceAtMost(GeminiRateLimiterQueue.MAX_BACKOFF_MS)
                val waitSec = ((waitMs + 999L) / 1000L).toInt().coerceAtLeast(1)
                onRetryStatus(
                    attempt,
                    maxAttempts,
                    "Reintento $attempt/$maxAttempts OCR pág. $pageNumber en $waitSec s..."
                )
                delay(waitMs)
            }
        }
        return Result.failure(lastError ?: IllegalStateException("No se pudo leer con OCR la página $pageNumber."))
    }

    internal fun parsePageOcrJson(
        rawJson: String,
        pageNumber: Int
    ): PageOcrAiResult {
        val cleaned = rawJson.trim()
            .removePrefix("```json").removePrefix("```JSON").removePrefix("```")
            .removeSuffix("```").trim()

        var wasRepaired = false
        val obj = runCatching {
            val firstBrace = cleaned.indexOf('{')
            JSONObject(if (firstBrace >= 0) cleaned.substring(firstBrace) else cleaned)
        }.getOrNull() ?: run {
            wasRepaired = true
            TruncatedJsonRepair.repairAndParseObject(rawJson)
        } ?: throw org.json.JSONException("JSON de OCR inválido o truncado en página $pageNumber.")

        val transcribed = obj.optString("textoTranscrito").trim()
        val visual = obj.optString("descripcionVisual").trim()
        val rawImageOnly = obj.optBoolean("soloImagenSinTexto", false)
        val notes = obj.optString("notasIlegibilidad").trim()
        val meaningfulText = transcribed.replace("[ilegible]", "").trim()
        val isImageOnly = rawImageOnly || meaningfulText.isBlank()
        val mergedVisual = if (isImageOnly && visual.isBlank() && transcribed.isNotBlank()) {
            transcribed
        } else {
            visual
        }

        return PageOcrAiResult(
            pageNumber = pageNumber,
            transcribedText = if (isImageOnly) "" else transcribed,
            visualDescription = mergedVisual,
            isImageOnlyNoReadableText = isImageOnly,
            illegibilityNotes = notes,
            wasJsonRepaired = wasRepaired
        )
    }

    suspend fun evaluateAnswer(
        question: StudyQuestionEntity,
        userAnswer: String,
        chunkContext: String,
        personality: AiPersonality,
        profanityIntensity: Int,
        isOnline: Boolean,
        topicWeakErrorsContext: String = ""
    ): EvaluationFeedback {
        val effectiveLevel = profanityIntensity.coerceIn(1, 3)
        val (cacheKey, contentHash) = buildCacheKey(
            featureType = "eval_answer",
            tutorId = personality.id,
            profanityIntensity = effectiveLevel,
            promptText = "${question.questionText}|${question.correctAnswer}|$userAnswer|err${topicWeakErrorsContext.hashCode()}",
            contentText = chunkContext
        )
        val cachedJson = runCatching { cacheDao?.getCachedAiResponse(cacheKey)?.responseJson }.getOrNull()
        if (!cachedJson.isNullOrBlank()) {
            val cachedEval = runCatching { parseEvaluationJson(cachedJson, question) }.getOrNull()
            if (cachedEval != null) return cachedEval
        }

        if (!isOnline) {
            return buildLocalEvaluation(question, userAnswer, personality, effectiveLevel)
        }

        val toneInstructions = when (personality) {
            AiPersonality.STRICT_DRILL -> when (effectiveLevel) {
                3 -> "Personaje activo: Dr. Toshiro Nakamura (catedrático nivel 3 sin filtro y sarcástico). Si falla, reacciona con sarcasmo agudo y groserías reales y directas contra el error (sin discriminación ni amenazas) en senseiComment, y luego explica paso a paso con un ejemplo preciso según el PDF."
                2 -> "Personaje activo: Dr. Toshiro Nakamura (catedrático nivel 2 más duro). Dureza frontal y exigente contra el error, SIN groserías, seguida de explicación rigurosa paso a paso con ejemplo."
                else -> "Personaje activo: Dr. Toshiro Nakamura (catedrático nivel 1 buena onda pero firme). Cercano y respetuoso, pero firme con el rigor, SIN groserías, seguida de explicación paso a paso con ejemplo."
            }
            AiPersonality.CALM_MENTOR ->
                "Personaje activo: Dra. Sofía Méndez (paciente, sin groserías). En whyIsWrong y howToFix explica con precisión paso a paso con un ejemplo concreto basado en el material, y en followUpQuestion comprueba que entendió antes de avanzar."
            AiPersonality.OPTIMISTIC_COACH ->
                "Personaje activo: Dr. Marco Rivas (enseña con trucos para memorizar, sin groserías). En howToFix incluye una mnemotecnia, acrónimo o analogía breve para recordar el punto exacto."
            AiPersonality.CLINICAL_CASES ->
                "Personaje activo: Dra. Valeria Castellanos (casos clínicos de pacientes, sin groserías). En whyIsWrong/howToFix conecta el error con un mini caso clínico de paciente y en followUpQuestion plantea una decisión práctica."
            AiPersonality.COMPETITIVE_COACH ->
                "Personaje activo: Dra. Camila Herrera (competitiva, retos contra reloj, sin groserías). Motiva a batir su marca con tono ágil y en followUpQuestion lanza un reto breve contra reloj."
            AiPersonality.KIND_PSYCHOLOGIST ->
                "Personaje activo: Psicólogo Diego (psicólogo de apoyo cálido y profesional, tutor de IA; nunca regaña, nunca dice groserías ni usa la intensidad de Toshiro). Escucha, valida, usa técnicas con respaldo (TCC, respiración, organización del estudio, manejo de ansiedad/estrés), se adapta a TDAH o autismo sin pedir diagnóstico, propone pasos concretos y hace una sola pregunta a la vez. No diagnostica ni receta."
        }

        val prompt = """
            Evalúa con máximo rigor universitario la respuesta del estudiante siguiendo tu systemInstruction.
            $toneInstructions
            
            REGLAS OBLIGATORIAS DE SALIDA:
            1. Basa toda corrección estrictamente en los PDFs del estudiante. Si el material no contiene información suficiente para validar un detalle, dilo claramente (missingMaterialInfo = true) sin inventar datos.
            2. Si la respuesta tiene algún error, está incompleta o parte de una premisa falsa, estructura estrictamente:
               - whatIsWrong: (a) Qué está mal exactamente.
               - whyIsWrong: (b) Por qué está mal: explicación precisa, paso a paso y con ejemplo basada en el material.
               - howToFix: (c) Cómo corregirlo o formulación correcta paso a paso con ejemplo claro (para Dr. Marco Rivas incluye también una mnemotecnia o analogía).
            3. Si la respuesta es totalmente correcta, confirma por qué cumple el criterio y refuerza un ejemplo o matiz clave fiel a tu personalidad.
            4. En senseiComment refleja explícitamente la voz y carácter de tu tutor.
            5. Siempre incluye followUpQuestion: una pregunta clara de verificación para comprobar que el estudiante entendió de verdad.
            
            ${if (topicWeakErrorsContext.isNotBlank()) "\n$topicWeakErrorsContext\n" else ""}
            Pregunta: ${question.questionText}
            Concepto clave esperado: ${question.keyConcept}
            Respuesta de referencia: ${question.correctAnswer}
            Contexto del PDF del estudiante: ${chunkContext.take(9000).ifBlank { "No hay fragmento adicional; evalúa con base en la respuesta de referencia e indica si falta contexto." }}
            
            Respuesta del estudiante: "$userAnswer"
        """.trimIndent()

        return try {
            val (primaryModelForPersona, _) = getEvaluationModels(personality, effectiveLevel)
            val jsonStr = runSingleCall(primaryModelForPersona, "Evaluar respuesta") { model ->
                val sb = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) sb.append(delta)
                }
                sb.toString()
            }
            if (jsonStr.isBlank()) {
                return buildLocalEvaluation(question, userAnswer, personality, effectiveLevel)
            }
            val parsed = parseEvaluationJson(jsonStr, question)
            runCatching {
                cacheDao?.upsertAiResponseCache(
                    AiResponseCacheEntity(
                        cacheKey = cacheKey,
                        featureType = "eval_answer",
                        tutorId = personality.id,
                        profanityIntensity = effectiveLevel,
                        contentHash = contentHash,
                        responseJson = jsonStr.trim()
                    )
                )
            }
            parsed
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppDiagnosticLogger.error(TAG, "Evaluación IA falló; usando evaluador local", e)
            buildLocalEvaluation(question, userAnswer, personality, effectiveLevel)
        }
    }

    private fun parseEvaluationJson(jsonStr: String, question: StudyQuestionEntity): EvaluationFeedback {
        val obj = JSONObject(jsonStr.trim())
        return EvaluationFeedback(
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
    }

    suspend fun chatWithTutor(
        userMessage: String,
        recentHistory: List<Pair<Boolean, String>>,
        pdfContextText: String,
        topicNames: List<String>,
        personality: AiPersonality,
        profanityIntensity: Int,
        isOnline: Boolean,
        localChunks: List<PdfChunkEntity> = emptyList(),
        pdfTitlesById: Map<Long, String> = emptyMap(),
        preferredPage: Int? = null,
        allowMarcoWaterJoke: Boolean = false,
        topicWeakErrorsContext: String = "",
        onPartialReplyText: ((String) -> Unit)? = null
    ): TutorChatReply {
        val effectiveLevel = profanityIntensity.coerceIn(1, 3)
        val (cacheKey, contentHash) = buildCacheKey(
            featureType = "chat_tutor_v3",
            tutorId = personality.id,
            profanityIntensity = effectiveLevel,
            promptText = "$userMessage|err${topicWeakErrorsContext.hashCode()}",
            contentText = "${topicNames.joinToString(",")}|$pdfContextText"
        )
        val cachedJson = runCatching { cacheDao?.getCachedAiResponse(cacheKey)?.responseJson }.getOrNull()
        if (!cachedJson.isNullOrBlank()) {
            val cachedObj = runCatching { JSONObject(cachedJson.trim()) }.getOrNull()
            val cachedReply = cachedObj?.optString("replyText", "")?.trim().orEmpty()
            val cachedHasWaterJoke = personality == AiPersonality.OPTIMISTIC_COACH &&
                (cachedReply.contains("atragant", ignoreCase = true) || cachedReply.contains("cof, cof", ignoreCase = true))
            if (cachedReply.isNotBlank() && (!cachedHasWaterJoke || allowMarcoWaterJoke)) {
                return TutorChatReply(
                    text = cachedReply,
                    missingMaterialInfo = cachedObj?.optBoolean("missingMaterialInfo", false) ?: false,
                    usedOfflineFallback = false
                )
            }
        }

        if (!isOnline || isQuotaCurrentlyBlocked()) {
            return buildLocalChatReply(
                userMessage = userMessage,
                pdfContextText = pdfContextText,
                topicNames = topicNames,
                personality = personality,
                profanityIntensity = effectiveLevel,
                localChunks = localChunks,
                pdfTitlesById = pdfTitlesById,
                preferredPage = preferredPage,
                quotaUnavailable = isOnline && isQuotaCurrentlyBlocked()
            )
        }

        val historyBlock = recentHistory.takeLast(8).joinToString("\n") { (isUser, msg) ->
            val role = if (isUser) "Estudiante" else personality.characterName
            "$role: ${msg.take(450)}"
        }.ifBlank { "(Inicio de la conversación)" }

        val prompt = """
            Responde al estudiante en este chat manteniendo 100% la personalidad asignada en tu systemInstruction.
            Temas activos del estudiante: ${topicNames.joinToString(", ").ifBlank { "Estudio general" }}.
            
            REGLAS DEL CHAT CON PDFs:
            1. Basa tu explicación exclusivamente en los fragmentos de PDFs proporcionados abajo y cita la página (ej. Pág. X) cuando corresponda.
            2. Si lo que pregunta el estudiante no aparece en los fragmentos de PDF o falta evidencia suficiente, marca missingMaterialInfo = true y dilo con claridad en una frase.
            3. Respuesta breve y ordenada: máximo 3 o 4 párrafos cortos (sin muros de texto), siempre terminando con UNA pregunta directa para el estudiante que compruebe su comprensión.
            4. Mantén la personalidad y el nivel asignados (NO repitas la frase característica en cada turno; úsala solo de vez en cuando):
               - Dr. Toshiro Nakamura: nivel $effectiveLevel (1: buena onda pero firme, sin groserías; 2: más duro y frontal, sin groserías; 3: sin filtro y sarcástico con groserías directas contra el error, siempre profesional y explicando bien, sin discriminación ni amenazas).
               - Dra. Sofía Méndez: paciente, paso a paso y anima el esfuerzo.
               - Dr. Marco Rivas: trucos para memorizar, mnemotecnias y analogías breves.${if (allowMarcoWaterJoke) " (Máx. 1 vez por sesión puede fingir brevemente atragantarse con agua.)" else " (NO hagas la broma de atragantarte con agua.)"}
               - Dra. Valeria Castellanos: enseña mediante casos clínicos inventados fieles a los datos del PDF.
               - Dra. Camila Herrera: competitiva y detallista, retos cortos contra reloj, sin humillar jamás.
               - Psicólogo Diego: amable, ejemplos cotidianos y pausas; escucha, valida, usa TCC/respiración/organización/manejo de ansiedad y estrés, se adapta a TDAH o autismo sin pedir diagnóstico, una sola pregunta a la vez, no diagnostica ni receta, sin intensidades ni groserías.
            5. Texto plano limpio (sin bloques JSON, sin markdown ni etiquetas técnicas dentro de replyText).
            
            ${if (topicWeakErrorsContext.isNotBlank()) "\n$topicWeakErrorsContext\n" else ""}
            Historial reciente:
            $historyBlock
            
            Fragmentos reales de los PDFs del estudiante:
            ${pdfContextText.take(24_000).ifBlank { "(El estudiante aún no tiene texto indexado de PDFs en los temas elegidos. Avisa que falta material cargado en sus PDFs.)" }}
            
            Mensaje actual del estudiante:
            "$userMessage"
        """.trimIndent()

        return try {
            val (primary, _) = getChatModels(personality, effectiveLevel, allowMarcoWaterJoke)
            val jsonStr = runSingleCall(primary, "Chat con ${personality.characterName}") { model ->
                val sb = StringBuilder()
                var lastPublishedLen = 0
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        sb.append(delta)
                        if (onPartialReplyText != null) {
                            val partial = extractPartialJsonReplyText(sb.toString())
                            if (partial != null && partial.length > lastPublishedLen) {
                                lastPublishedLen = partial.length
                                onPartialReplyText(partial)
                            }
                        }
                    }
                }
                sb.toString()
            }
            if (jsonStr.isBlank()) {
                return buildLocalChatReply(
                    userMessage, pdfContextText, topicNames, personality, effectiveLevel,
                    localChunks, pdfTitlesById, preferredPage, quotaUnavailable = false
                )
            }
            val obj = JSONObject(jsonStr.trim())
            val reply = obj.optString("replyText", "").trim()
            if (reply.isBlank()) {
                return buildLocalChatReply(
                    userMessage, pdfContextText, topicNames, personality, effectiveLevel,
                    localChunks, pdfTitlesById, preferredPage, quotaUnavailable = false
                )
            }
            runCatching {
                cacheDao?.upsertAiResponseCache(
                    AiResponseCacheEntity(
                        cacheKey = cacheKey,
                        featureType = "chat_tutor_v3",
                        tutorId = personality.id,
                        profanityIntensity = effectiveLevel,
                        contentHash = contentHash,
                        responseJson = jsonStr.trim()
                    )
                )
            }
            TutorChatReply(
                text = reply,
                missingMaterialInfo = obj.optBoolean("missingMaterialInfo", false),
                usedOfflineFallback = false
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppDiagnosticLogger.error(TAG, "Chat con tutor falló; usando búsqueda local en PDFs", e)
            val quotaHit = e is DailyQuotaExhaustedException ||
                GeminiRateLimiterQueue.isDailyQuotaExhausted(e) ||
                GeminiRateLimiterQueue.isRateLimitFailure(e)
            buildLocalChatReply(
                userMessage, pdfContextText, topicNames, personality, effectiveLevel,
                localChunks, pdfTitlesById, preferredPage, quotaUnavailable = quotaHit
            )
        }
    }

    /**
     * Extrae de forma incremental el campo `"replyText"` desde un JSON que aún se está
     * recibiendo en streaming, para mostrar el texto de inmediato sin esperar al audio ni al cierre.
     */
    private fun extractPartialJsonReplyText(rawJson: String): String? {
        val keyIdx = rawJson.indexOf("\"replyText\"")
        if (keyIdx < 0) return null
        val colonIdx = rawJson.indexOf(':', startIndex = keyIdx + 11)
        if (colonIdx < 0) return null
        val openQuoteIdx = rawJson.indexOf('"', startIndex = colonIdx + 1)
        if (openQuoteIdx < 0) return null

        val out = StringBuilder(rawJson.length - openQuoteIdx)
        var i = openQuoteIdx + 1
        while (i < rawJson.length) {
            val c = rawJson[i]
            if (c == '"') break
            if (c == '\\') {
                if (i + 1 >= rawJson.length) break
                when (val next = rawJson[i + 1]) {
                    'n' -> {
                        out.append('\n')
                        i += 2
                    }
                    'r' -> {
                        i += 2
                    }
                    't' -> {
                        out.append('\t')
                        i += 2
                    }
                    '"', '\\', '/' -> {
                        out.append(next)
                        i += 2
                    }
                    'b' -> {
                        out.append('\b')
                        i += 2
                    }
                    'f' -> {
                        out.append('\u000C')
                        i += 2
                    }
                    'u' -> {
                        if (i + 5 >= rawJson.length) break
                        val hex = rawJson.substring(i + 2, i + 6)
                        val code = hex.toIntOrNull(16)
                        if (code != null) {
                            out.append(code.toChar())
                            i += 6
                        } else {
                            break
                        }
                    }
                    else -> {
                        out.append(next)
                        i += 2
                    }
                }
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }

    private fun buildLocalChatReply(
        userMessage: String,
        pdfContextText: String,
        topicNames: List<String>,
        personality: AiPersonality,
        profanityIntensity: Int,
        localChunks: List<PdfChunkEntity> = emptyList(),
        pdfTitlesById: Map<Long, String> = emptyMap(),
        preferredPage: Int? = null,
        quotaUnavailable: Boolean = false
    ): TutorChatReply {
        val citedHits = if (localChunks.isNotEmpty()) {
            PdfGroundingValidator.searchChunksWithCitations(
                queryText = userMessage,
                chunks = localChunks,
                pdfTitlesById = pdfTitlesById,
                preferredPage = preferredPage,
                maxResults = 3
            )
        } else {
            emptyList()
        }

        val fallbackLines = if (citedHits.isEmpty()) {
            val keywords = PdfGroundingValidator.extractTokens(userMessage)
            pdfContextText
                .split("\n")
                .map { it.trim() }
                .filter { it.length >= 25 }
                .sortedByDescending { line ->
                    val norm = PdfGroundingValidator.normalize(line)
                    keywords.count { it in norm }
                }
                .take(2)
        } else {
            emptyList()
        }

        val hasPdfEvidence = citedHits.isNotEmpty() || fallbackLines.isNotEmpty()
        val evidence = if (citedHits.isNotEmpty()) {
            citedHits.joinToString("\n\n") { hit ->
                "• [${hit.pdfTitle} • ${hit.pageLabel}]\n  \"${hit.excerpt}\""
            }
        } else {
            fallbackLines.joinToString("\n\n") { "• $it" }
        }
        val primaryHit = citedHits.firstOrNull()
        val topicLabel = topicNames.joinToString(", ").ifBlank { "tus temas" }
        val modeNote = if (quotaUnavailable) {
            "(Búsqueda local en PDFs — sin cuota API disponible en este momento)"
        } else {
            "(Búsqueda local en PDFs con cita de página)"
        }

        val effectiveLevel = profanityIntensity.coerceIn(1, 3)
        val text = if (!hasPdfEvidence) {
            when (personality) {
                AiPersonality.STRICT_DRILL -> when (effectiveLevel) {
                    3 -> "¿Qué mierda quieres que revise si no encontré eso en los PDFs de $topicLabel? No invento datos. Verifica la página o sube el documento real."
                    2 -> "No aparece evidencia en tus PDFs de $topicLabel. Sube o selecciona un PDF con contenido antes de preguntar."
                    else -> "No hay fragmentos coincidentes en $topicLabel para responder con rigor. Verifica tus PDFs primero."
                }
                AiPersonality.CALM_MENTOR ->
                    "No encuentro ese dato exacto en tus PDFs de $topicLabel. Si quieres, pregúntalo con otras palabras o revisa que el PDF esté importado en la Biblioteca."
                AiPersonality.OPTIMISTIC_COACH ->
                    "Tranquilo, por ahora no hallé coincidencia exacta en los PDFs de $topicLabel. Prueba con otra palabra clave o añade el PDF correspondiente."
                AiPersonality.CLINICAL_CASES ->
                    "Sin evidencia en tus PDFs de $topicLabel no puedo construir un caso clínico confiable. Verifica el documento o prueba con otro término."
                AiPersonality.COMPETITIVE_COACH ->
                    "¡Ronda en pausa! No encontré ese dato en los PDFs de $topicLabel. Ajusta la búsqueda y arrancamos de nuevo."
                AiPersonality.KIND_PSYCHOLOGIST ->
                    "Por ahora no encontré ese detalle en tus PDFs de $topicLabel, y no pasa nada. Podemos probar con otras palabras o revisar juntos qué documento falta."
            }
        } else {
            when (personality) {
                AiPersonality.STRICT_DRILL -> buildString {
                    append("$modeNote\n\n")
                    when (effectiveLevel) {
                        3 -> append("Déjate de pendejadas y revisa directo la fuente en tus PDFs:\n\n")
                        2 -> append("Sin excusas: la evidencia exacta está en tus PDFs:\n\n")
                        else -> append("Atiende con precisión a lo que citan tus PDFs:\n\n")
                    }
                    append("$evidence\n\n")
                    append("Estudia esa cita y dime con tus propias palabras cuál es la idea central.")
                }
                AiPersonality.CALM_MENTOR ->
                    "$modeNote\n\nVamos paso a paso con lo que encontré en tus PDFs de $topicLabel:\n\n" +
                        "$evidence\n\n" +
                        "Para comprobar que quedó claro: ¿qué punto clave rescatas de esta cita?"
                AiPersonality.OPTIMISTIC_COACH ->
                    "$modeNote\n\n¡Bien! Encontré esto en tus PDFs de $topicLabel para armar un truco de memoria:\n\n" +
                        "$evidence\n\n" +
                        "¿Qué palabra clave usarías tú como ancla para recordar esta cita?"
                AiPersonality.CLINICAL_CASES ->
                    "$modeNote\n\nEvidencia encontrada en tus PDFs de $topicLabel para analizar en contexto clínico:\n\n" +
                        "$evidence\n\n" +
                        "¿Qué dato considerarías prioritario frente a un paciente?"
                AiPersonality.COMPETITIVE_COACH ->
                    "$modeNote\n\n¡Dato listo para la ronda rápida en $topicLabel!\n\n" +
                        "$evidence\n\n" +
                        "Reto de 20 segundos: resúmeme la idea principal de esta cita sin mirar."
                AiPersonality.KIND_PSYCHOLOGIST ->
                    "$modeNote\n\nRespira tranquilo, encontré justo lo que buscabas en tus PDFs de $topicLabel:\n\n" +
                        "$evidence\n\n" +
                        "Si llevas rato estudiando, haz una pausa breve para estirar los hombros. ¿Qué ejemplo de tu vida diaria se parece a esto?"
            }
        }

        return TutorChatReply(
            text = text,
            missingMaterialInfo = !hasPdfEvidence,
            usedOfflineFallback = true,
            citedPdfId = primaryHit?.pdfId,
            citedPage = primaryHit?.sourcePage
        )
    }

    suspend fun analyzeLiveTurnForWhiteboard(
        studentUtterance: String,
        tutorUtterance: String,
        pdfExcerpts: List<String>,
        topicNames: List<String>,
        personality: AiPersonality
    ): OralWhiteboardAnalysis {
        if (tutorUtterance.isBlank()) return OralWhiteboardAnalysis()

        val pdfBlock = pdfExcerpts.take(8).joinToString("\n") { "- ${it.take(360)}" }
        val prompt = """
            Convierte este turno de examen oral en una PIZARRA DE ESTUDIO limpia y precisa en español.
            Tutor activo: ${personality.characterName}.
            Temas activos: ${topicNames.joinToString(", ").ifBlank { "Estudio general" }}.

            Última intervención del estudiante:
            "${studentUtterance.take(600).ifBlank { "(Sin respuesta previa del estudiante / inicio del turno)" }}"

            Explicación hablada del tutor:
            "${tutorUtterance.take(2400)}"

            Fragmentos reales de los PDFs del estudiante:
            ${pdfBlock.ifBlank { "(No hay fragmentos de PDF cargados para estos temas.)" }}

            REGLAS OBLIGATORIAS PARA LA PIZARRA:
            1. steps: extrae de 2 a 4 pasos breves y ordenados de la explicación (sin muletillas ni relleno oral).
            2. hasError: pon true si el tutor señaló un error, imprecisión o respuesta incompleta del estudiante. Si hasError es true, llena studentErrorText (lo que dijo mal o falló), correctAnswerText (la respuesta correcta exacta) y whyExplanation (por qué está mal y por qué lo otro es correcto). Si hasError es false, deja studentErrorText vacío.
            3. reasoningQuestion: termina siempre con una pregunta de razonamiento clara que invite al estudiante a justificar o aplicar el concepto.
            4. missingFromPdfWarning: si el estudiante preguntó algo o el tutor advirtió que algún dato/tema NO aparece en los fragmentos de PDF proporcionados (o si no hay fragmentos cargados), escribe un aviso claro; en caso contrario deja cadena vacía "".
        """.trimIndent()

        return try {
            val jsonStr = runWithFallback(primaryWhiteboardModel, fallbackWhiteboardModel, "Estructurar pizarra oral") { model ->
                val sb = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) sb.append(delta)
                }
                sb.toString()
            }
            if (jsonStr.isBlank()) {
                return buildLocalWhiteboardAnalysis(studentUtterance, tutorUtterance, topicNames)
            }
            val obj = JSONObject(jsonStr.trim())
            val stepsArray = obj.optJSONArray("steps")
            val parsedSteps = buildList {
                if (stepsArray != null) {
                    for (i in 0 until stepsArray.length()) {
                        val s = stepsArray.optString(i).trim()
                        if (s.isNotEmpty()) add(s)
                    }
                }
            }
            val fallbackLocal = buildLocalWhiteboardAnalysis(studentUtterance, tutorUtterance, topicNames)
            val hasError = obj.optBoolean("hasError", fallbackLocal.hasError)
            val missingWarn = obj.optString("missingFromPdfWarning", "").trim().ifBlank { null }
                ?: fallbackLocal.missingFromPdfWarning
            val reasoning = obj.optString("reasoningQuestion", "").trim()
                .ifBlank { fallbackLocal.reasoningQuestion }

            OralWhiteboardAnalysis(
                topicTitle = obj.optString("topicTitle", "").trim().ifBlank { fallbackLocal.topicTitle },
                hasError = hasError,
                studentErrorText = if (hasError) {
                    obj.optString("studentErrorText", "").trim().ifBlank { fallbackLocal.studentErrorText }
                } else "",
                correctAnswerText = obj.optString("correctAnswerText", "").trim().ifBlank {
                    if (hasError) fallbackLocal.correctAnswerText else ""
                },
                whyExplanation = obj.optString("whyExplanation", "").trim().ifBlank {
                    if (hasError) fallbackLocal.whyExplanation else ""
                },
                steps = parsedSteps.ifEmpty { fallbackLocal.steps },
                reasoningQuestion = reasoning,
                missingFromPdfWarning = missingWarn
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppDiagnosticLogger.warn(TAG, "Análisis de pizarra IA falló; usando extractor local: ${e.message}")
            buildLocalWhiteboardAnalysis(studentUtterance, tutorUtterance, topicNames)
        }
    }

    fun buildLocalWhiteboardAnalysis(
        studentUtterance: String,
        tutorUtterance: String,
        topicNames: List<String>
    ): OralWhiteboardAnalysis {
        val sentences = tutorUtterance
            .replace("\n", " ")
            .split(Regex("(?<=[.!?])\\s+"))
            .map { it.trim() }
            .filter { it.length >= 6 }

        val lastQuestion = sentences.lastOrNull { it.endsWith("?") }
        val explanationSentences = if (lastQuestion != null) {
            sentences.filterNot { it == lastQuestion }
        } else {
            sentences
        }

        val lowerTutor = tutorUtterance.lowercase()
        val errorMarkers = listOf(
            "error", "equivoc", "incorrect", "fallaste", "no es así",
            "no es cierto", "está mal", "eso está mal", "lo correcto es",
            "respuesta correcta", "te faltó", "imprecis", "no confundas"
        )
        val hasError = studentUtterance.isNotBlank() && errorMarkers.any { it in lowerTutor }

        val missingMarkers = listOf(
            "no aparece en tus pdf", "no está en tus pdf", "no figura en tus pdf",
            "no aparece en el pdf", "no se encuentra en el material", "no hay fragmentos",
            "no aparece en el material"
        )
        val missingWarning = if (missingMarkers.any { it in lowerTutor }) {
            "Aviso: parte de este punto no aparece en tus PDFs cargados. Revisa o sube el documento completo para validarlo."
        } else null

        val steps = explanationSentences
            .take(4)
            .ifEmpty { listOf(tutorUtterance.trim().take(240)) }

        val reasoningQuestion = lastQuestion
            ?: "Para comprobar tu razonamiento: ¿por qué se cumple esta regla y qué pasaría si cambiara la condición?"

        return OralWhiteboardAnalysis(
            topicTitle = topicNames.firstOrNull()?.take(42).orEmpty().ifBlank { "Explicación oral" },
            hasError = hasError,
            studentErrorText = if (hasError) studentUtterance.trim().take(220) else "",
            correctAnswerText = if (hasError) explanationSentences.firstOrNull().orEmpty() else "",
            whyExplanation = if (hasError) {
                explanationSentences.drop(1).take(2).joinToString(" ").ifBlank {
                    explanationSentences.firstOrNull().orEmpty()
                }
            } else "",
            steps = steps,
            reasoningQuestion = reasoningQuestion,
            missingFromPdfWarning = missingWarning
        )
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
            val bitmap = rateLimiterQueue.execute(
                operationName = "Diagrama IA",
                priority = GeminiRequestPriority.INTERACTIVE
            ) {
                withTimeout(IMAGE_TIMEOUT_MS) {
                    val prompt = "Clean high-contrast educational infographic diagram on dark navy background (#0F172A) with cyan (#38BDF8) and gold (#F59E0B) nodes explaining: $conceptTitle. Core idea: $conceptSummary. Crisp minimal arrows, structured visual hierarchy, modern technical textbook illustration."
                    val response = imageModel.generateContent(prompt)
                    response.candidates.firstOrNull()
                        ?.content?.parts?.filterIsInstance<ImagePart>()
                        ?.firstOrNull()?.image
                }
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
        return DocumentAnchoredQuestionGenerator.generateLocalQuestionsFromRawText(
            topicId = topicId,
            pdfId = pdfId,
            chunkId = chunkId,
            documentTitle = pdfTitle,
            originalFileName = "",
            startPage = startPage,
            rawText = rawText,
            isOcrOnly = false,
            maxQuestions = 3
        )
    }

    /**
     * Genera preguntas locales marcadas explícitamente con origen "OCR" en `sourceHint`,
     * excluyendo páginas marcadas como SOLO IMAGEN para no inventar contenido ni preguntas.
     * Reutiliza el mismo generador unificado [DocumentAnchoredQuestionGenerator].
     */
    fun buildLocalOcrQuestionsFromChunk(
        topicId: Long,
        pdfId: Long,
        chunkId: Long,
        pdfTitle: String,
        startPage: Int,
        endPage: Int,
        chunkContentText: String
    ): List<StudyQuestionEntity> {
        return DocumentAnchoredQuestionGenerator.generateLocalQuestionsFromRawText(
            topicId = topicId,
            pdfId = pdfId,
            chunkId = chunkId,
            documentTitle = pdfTitle,
            originalFileName = "",
            startPage = startPage,
            rawText = chunkContentText,
            isOcrOnly = true,
            maxQuestions = 3
        )
    }

    fun buildLocalEvaluation(
        question: StudyQuestionEntity,
        userAnswer: String,
        personality: AiPersonality,
        profanityIntensity: Int = 3
    ): EvaluationFeedback {
        val effectiveLevel = profanityIntensity.coerceIn(1, 3)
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
            AiPersonality.STRICT_DRILL -> if (isCorrect) {
                when (effectiveLevel) {
                    3 -> "Dr. Toshiro Nakamura: Por fin una respuesta decente. Eso sí alcanza el nivel universitario; no te confíes y fija el detalle clave."
                    2 -> "Dr. Toshiro Nakamura: Bien. Eso alcanza el nivel exigido; mantén ese rigor en el siguiente punto."
                    else -> "Dr. Toshiro Nakamura: Correcto. Alcanzas el nivel universitario exigido; veamos un detalle clave."
                }
            } else {
                when (effectiveLevel) {
                    3 -> "Dr. Toshiro Nakamura: Qué mierda de respuesta, no mames. Déjate de pendejadas y atiende por qué fallaste en ${question.keyConcept}:"
                    2 -> "Dr. Toshiro Nakamura: Respuesta incorrecta y poco rigurosa. No inventes ni contestes al tanteo; corrige este error de inmediato:"
                    else -> "Dr. Toshiro Nakamura: Respuesta floja y sin rigor. Revisa con seriedad por qué fallaste:"
                }
            }
            AiPersonality.CALM_MENTOR ->
                if (isCorrect) "Dra. Sofía Méndez: ¡Excelente! Captaste el concepto con mucha claridad; repasemos un ejemplo rápido para fijarlo."
                else "Dra. Sofía Méndez: Tranquilo, vamos paso a paso con paciencia y un ejemplo concreto para que te quede clarísimo."
            AiPersonality.OPTIMISTIC_COACH ->
                if (isCorrect) "Dr. Marco Rivas: ¡Muy bien! Fija ese dato con un truco corto para que no se escape."
                else "Dr. Marco Rivas: Buen intento; armemos una asociación rápida para recordarlo fácil."
            AiPersonality.CLINICAL_CASES ->
                if (isCorrect) "Dra. Valeria Castellanos: Bien fundamentado para un caso clínico real."
                else "Dra. Valeria Castellanos: Revisemos este criterio porque en la práctica con un paciente cambia la conducta."
            AiPersonality.COMPETITIVE_COACH ->
                if (isCorrect) "Dra. Camila Herrera: ¡Acierto veloz! Sigue sumando puntos contra reloj."
                else "Dra. Camila Herrera: No pasa nada, ajusta el dato y vamos por la revancha rápida."
            AiPersonality.KIND_PSYCHOLOGIST ->
                if (isCorrect) "Psicólogo Diego: ¡Qué buen avance! Confía en tu proceso y respira tranquilo."
                else "Psicólogo Diego: Está bien equivocarse, no hay regaños aquí. Veámoslo con un ejemplo cercano."
        }

        val whyText = when (personality) {
            AiPersonality.CALM_MENTOR -> if (isCorrect) {
                "Paso 1: identificaste los puntos centrales en ${question.sourceHint.ifBlank { "el material" }}. Ejemplo: aplícalo al explicar ${question.keyConcept} sin mirar apuntes."
            } else {
                "Paso 1: faltaron conceptos clave de ${question.sourceHint.ifBlank { "tu PDF" }}. Paso 2 (ejemplo): al explicar '${question.keyConcept}', conecta la causa exacta con el resultado que marca el texto."
            }
            AiPersonality.OPTIMISTIC_COACH -> if (isCorrect) {
                "Paso 1: cubres con claridad la idea esencial de ${question.keyConcept} según ${question.sourceHint.ifBlank { "tu PDF" }}. Truco: usa una inicial o imagen mental para recordarlo."
            } else {
                "Paso 1: faltó precisar el núcleo de '${question.keyConcept}'. Truco mental: imagínalo como el puente que une los términos clave de tu documento."
            }
            AiPersonality.STRICT_DRILL -> if (isCorrect) {
                "Paso 1: cubres con rigor los conceptos de ${question.sourceHint.ifBlank { "el material" }}. Ejemplo: mantén esa misma precisión al contrastar excepciones."
            } else {
                "Paso 1: omitiste los términos exactos de ${question.sourceHint.ifBlank { "tu PDF" }}. Paso 2 (ejemplo): en '${question.keyConcept}' no basta intuir, debes enunciar la relación exacta del texto."
            }
            AiPersonality.CLINICAL_CASES -> if (isCorrect) {
                "Aplicaste con acierto '${question.keyConcept}' de ${question.sourceHint.ifBlank { "tu PDF" }} como base para evaluar un caso."
            } else {
                "En un caso clínico, omitir la precisión de '${question.keyConcept}' (${question.sourceHint.ifBlank { "tu PDF" }}) desvía la interpretación."
            }
            AiPersonality.COMPETITIVE_COACH -> if (isCorrect) {
                "¡Respuesta limpia en tiempo récord! Dominas '${question.keyConcept}'."
            } else {
                "Ajusta el dato exacto de '${question.keyConcept}' (${question.sourceHint.ifBlank { "tu PDF" }}) para no regalar puntos en el examen."
            }
            AiPersonality.KIND_PSYCHOLOGIST -> if (isCorrect) {
                "Conectaste muy bien la idea de '${question.keyConcept}' en ${question.sourceHint.ifBlank { "tu PDF" }}. Ese hábito reduce el estrés antes del examen."
            } else {
                "Te faltó un detalle de '${question.keyConcept}'. Piénsalo con un ejemplo de la vida diaria y date permiso de aprenderlo sin prisa."
            }
        }

        val followUp = when (personality) {
            AiPersonality.CALM_MENTOR ->
                "Para comprobar que quedó claro antes de avanzar: ¿cómo explicarías '${question.keyConcept}' con tus propias palabras?"
            AiPersonality.OPTIMISTIC_COACH ->
                "Comprobemos el truco: ¿con qué palabra o imagen recordarías '${question.keyConcept}'?"
            AiPersonality.STRICT_DRILL ->
                "Demuestra que entendiste: enuncia sin mirar la corrección la regla exacta de '${question.keyConcept}'."
            AiPersonality.CLINICAL_CASES ->
                "Aplicación clínica: si un paciente presentara '${question.keyConcept}', ¿qué dato del PDF revisarías primero?"
            AiPersonality.COMPETITIVE_COACH ->
                "Reto de 15 segundos: dime la idea clave de '${question.keyConcept}' en una sola frase."
            AiPersonality.KIND_PSYCHOLOGIST ->
                "Cuando te sientas listo/a (o tras una breve pausa): ¿cómo relacionas '${question.keyConcept}' con algo cotidiano?"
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
            whyIsWrong = whyText,
            howToFix = "Respuesta correcta según tu material: ${question.correctAnswer}",
            followUpQuestion = followUp,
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

    /**
     * Generates 25+ varied exam questions (MULTIPLE_CHOICE, TRUE_FALSE, FILL_BLANK, CLINICAL_CASE)
     * in AT MOST ONE Gemini call via [GeminiRateLimiterQueue]. Every item is strictly validated
     * against [chunks]; unsupported items are discarded. Falls back to local chunk questions if
     * offline or quota-blocked.
     */
    suspend fun generateInfiniteExamBatch(
        topicId: Long,
        topicName: String,
        chunks: List<PdfChunkEntity>,
        alreadyAskedQuestions: List<String>,
        isOnline: Boolean,
        desiredCount: Int = 28
    ): InfiniteExamBatchResult {
        if (chunks.isEmpty()) {
            return InfiniteExamBatchResult(
                questions = emptyList(),
                usedOfflineFallback = true,
                statusNote = "No hay texto de PDF en este tema."
            )
        }

        val normalizedExisting = alreadyAskedQuestions
            .map { PdfGroundingValidator.normalize(it) }
            .filter { it.isNotBlank() }
            .toMutableSet()

        if (!isOnline || isQuotaCurrentlyBlocked()) {
            val local = buildLocalInfiniteExamQuestions(topicId, chunks, normalizedExisting, desiredCount)
            return InfiniteExamBatchResult(
                questions = local,
                discardedUnsupportedCount = 0,
                usedOfflineFallback = true,
                statusNote = "Lote generado localmente desde tus PDFs (sin usar cuota)."
            )
        }

        val combinedContext = buildString {
            for (c in chunks.take(28)) {
                val body = c.contentText.ifBlank { c.aiSummary }.take(1400)
                if (body.length < 30) continue
                append("[PDF_ID=${c.pdfId} | Págs. ${c.startPage}-${c.endPage} | ${c.chapterTitle}]\n")
                append(body).append("\n\n")
                if (length >= 26_000) break
            }
        }
        val avoidList = alreadyAskedQuestions.takeLast(35).joinToString("\n") { "- ${it.take(120)}" }

        val prompt = """
            Genera entre 26 y 30 preguntas VARIADAS de examen para el tema "$topicName" usando EXCLUSIVAMENTE el texto del PDF proporcionado abajo.
            No inventes cifras, dosis, nombres ni hechos que no aparezcan textualmente en el material.

            DISTRIBUCIÓN OBLIGATORIA:
            - ~8 MULTIPLE_CHOICE (4 opciones reales; correctAnswer debe coincidir exactamente con una opción)
            - ~7 TRUE_FALSE (options: ["Verdadero", "Falso"]; correctAnswer: "Verdadero" o "Falso")
            - ~6 FILL_BLANK (enunciado con "_____", options: [], correctAnswer: palabra o frase corta literal del PDF)
            - ~6 CLINICAL_CASE (mini caso clínico o práctico basado en los hallazgos del PDF, 4 opciones reales)

            REGLAS:
            1. Incluye sourcePage (número de página 1-based exacto del bloque [Págs. X-Y]).
            2. Incluye explanation (1-2 frases precisas respaldadas por el PDF).
            3. Incluye miniChallengePrompt (frase corta con "_____" para reforzar) y miniChallengeAnswer (palabra/término exacto).
            4. NO repitas ninguna de estas preguntas ya usadas:
            ${avoidList.ifBlank { "(Ninguna todavía)" }}

            TEXTO REAL DEL PDF:
            $combinedContext
        """.trimIndent()

        return try {
            val rawJson = runSingleCall(
                model = primaryInfiniteExamModel,
                operationName = "Examen Infinito ($topicName)",
                timeoutMs = 75_000L
            ) { model ->
                model.generateContent(prompt).text.orEmpty()
            }
            val repaired = TruncatedJsonRepair.repairAndParseObject(rawJson)
                ?: throw org.json.JSONException("JSON inválido en Examen Infinito")
            val arr = repaired.optJSONArray("questions") ?: JSONArray()

            val kept = mutableListOf<StudyQuestionEntity>()
            var discarded = 0

            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val qText = obj.optString("questionText", "").trim()
                val rawType = obj.optString("questionType", "MULTIPLE_CHOICE").trim().uppercase()
                val qType = if (rawType in setOf("MULTIPLE_CHOICE", "TRUE_FALSE", "FILL_BLANK", "CLINICAL_CASE")) {
                    rawType
                } else {
                    "MULTIPLE_CHOICE"
                }
                val answer = obj.optString("correctAnswer", "").trim()
                val keyConcept = obj.optString("keyConcept", topicName).trim().ifBlank { topicName }
                val explanation = obj.optString("explanation", "").trim()
                val sourcePage = obj.optInt("sourcePage", -1).takeIf { it > 0 }
                val miniPrompt = obj.optString("miniChallengePrompt", "").trim()
                val miniAnswer = obj.optString("miniChallengeAnswer", "").trim()

                if (qText.length < 12 || answer.isBlank()) {
                    discarded++
                    continue
                }
                val normQ = PdfGroundingValidator.normalize(qText)
                if (normQ in normalizedExisting) continue

                val optArr = obj.optJSONArray("options") ?: JSONArray()
                val parsedOpts = (0 until optArr.length())
                    .mapNotNull { optArr.optString(it, "").trim().takeIf(String::isNotBlank) }
                    .distinct()
                val finalOptions = when (qType) {
                    "TRUE_FALSE" -> listOf("Verdadero", "Falso")
                    "FILL_BLANK" -> emptyList()
                    else -> {
                        if (parsedOpts.size >= 2 && parsedOpts.any { it.equals(answer, ignoreCase = true) }) {
                            parsedOpts.take(4)
                        } else if (parsedOpts.size >= 2) {
                            (listOf(answer) + parsedOpts).distinct().take(4)
                        } else {
                            discarded++
                            continue
                        }
                    }
                }

                // Ground strictly against actual PDF text!
                val isTf = qType == "TRUE_FALSE"
                val factToVerify = if (isTf) "$qText $explanation" else "$answer $explanation"
                val check = PdfGroundingValidator.verifyAgainstChunks(
                    factText = factToVerify,
                    keyConcept = keyConcept,
                    preferredPage = sourcePage,
                    chunks = chunks,
                    isTrueFalseStatement = isTf
                )
                if (!check.isGrounded) {
                    discarded++
                    continue
                }

                normalizedExisting.add(normQ)
                val finalPage = check.resolvedPage ?: sourcePage
                val hint = if (finalPage != null) "Pág. $finalPage" else topicName

                kept.add(
                    StudyQuestionEntity(
                        topicId = topicId,
                        pdfId = check.resolvedPdfId,
                        chunkId = check.resolvedChunkId,
                        questionText = qText,
                        questionType = qType,
                        optionsJson = JSONArray(finalOptions).toString(),
                        correctAnswer = answer,
                        keyConcept = keyConcept,
                        sourceHint = hint,
                        explanation = explanation.ifBlank { check.matchedExcerpt },
                        sourcePage = finalPage,
                        miniChallengePrompt = miniPrompt,
                        miniChallengeAnswer = miniAnswer
                    )
                )
            }

            if (kept.isEmpty()) {
                val local = buildLocalInfiniteExamQuestions(topicId, chunks, normalizedExisting, desiredCount)
                InfiniteExamBatchResult(
                    questions = local,
                    discardedUnsupportedCount = discarded,
                    usedOfflineFallback = true,
                    statusNote = "Se descartaron $discarded preguntas sin respaldo; usando preguntas verificadas locales."
                )
            } else {
                InfiniteExamBatchResult(
                    questions = kept,
                    discardedUnsupportedCount = discarded,
                    usedOfflineFallback = false,
                    statusNote = if (discarded > 0) {
                        "${kept.size} preguntas verificadas ($discarded descartadas por no aparecer en el PDF)."
                    } else {
                        "${kept.size} preguntas verificadas en tu PDF."
                    }
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppDiagnosticLogger.error(TAG, "Examen Infinito IA falló; usando respaldo local", e)
            val local = buildLocalInfiniteExamQuestions(topicId, chunks, normalizedExisting, desiredCount)
            InfiniteExamBatchResult(
                questions = local,
                discardedUnsupportedCount = 0,
                usedOfflineFallback = true,
                statusNote = "Usando lote local desde tus PDFs (cuota o red no disponible)."
            )
        }
    }

    /**
     * Generates concise NotebookLM-style flashcards (short front question, 1-2 line back answer,
     * exact sourcePage) in AT MOST ONE Gemini call via [GeminiRateLimiterQueue]. Discards every card
     * whose fact does not appear in [chunks].
     */
    suspend fun generateNotebookFlashcardsBatch(
        topicId: Long,
        topicName: String,
        chunks: List<PdfChunkEntity>,
        existingFronts: List<String>,
        isOnline: Boolean
    ): NotebookFlashcardBatchResult {
        if (chunks.isEmpty()) {
            return NotebookFlashcardBatchResult(emptyList(), usedOfflineFallback = true, statusNote = "Sin texto PDF en este tema.")
        }

        val normalizedFronts = existingFronts
            .map { PdfGroundingValidator.normalize(it) }
            .filter { it.isNotBlank() }
            .toMutableSet()

        if (!isOnline || isQuotaCurrentlyBlocked()) {
            val local = buildLocalNotebookFlashcards(topicId, chunks, normalizedFronts, 18)
            return NotebookFlashcardBatchResult(
                cards = local,
                discardedUnsupportedCount = 0,
                usedOfflineFallback = true,
                statusNote = "Tarjetas generadas localmente desde tu PDF (sin cuota)."
            )
        }

        val combinedContext = buildString {
            for (c in chunks.take(24)) {
                val body = c.contentText.ifBlank { c.aiSummary }.take(1300)
                if (body.length < 30) continue
                append("[Págs. ${c.startPage}-${c.endPage} | ${c.chapterTitle}]\n")
                append(body).append("\n\n")
                if (length >= 22_000) break
            }
        }
        val avoidList = existingFronts.takeLast(30).joinToString("\n") { "- ${it.take(90)}" }

        val prompt = """
            Genera entre 16 y 20 tarjetas de estudio estilo NotebookLM sobre "$topicName" usando EXCLUSIVAMENTE el texto real del PDF.
            - frontQuestion: pregunta corta y directa (máximo 12 palabras).
            - backAnswer: respuesta de 1 a 2 líneas máximo (máximo 165 caracteres), con dato literal exacto del PDF.
            - keyConcept: concepto corto (2-4 palabras).
            - sourcePage: página 1-based exacta del bloque [Págs. X-Y].
            NO inventes ni extrapoles nada fuera del PDF.
            NO repitas estas tarjetas ya existentes:
            ${avoidList.ifBlank { "(Ninguna)" }}

            TEXTO REAL DEL PDF:
            $combinedContext
        """.trimIndent()

        return try {
            val rawJson = runSingleCall(
                model = primaryFlashcardsModel,
                operationName = "Tarjetas NotebookLM ($topicName)",
                timeoutMs = 55_000L
            ) { model ->
                model.generateContent(prompt).text.orEmpty()
            }
            val repaired = TruncatedJsonRepair.repairAndParseObject(rawJson)
                ?: throw org.json.JSONException("JSON inválido en Tarjetas NotebookLM")
            val arr = repaired.optJSONArray("cards") ?: JSONArray()

            val kept = mutableListOf<NotebookFlashcardEntity>()
            var discarded = 0

            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val front = obj.optString("frontQuestion", "").trim()
                val back = obj.optString("backAnswer", "").trim().take(200)
                val keyConcept = obj.optString("keyConcept", topicName).trim().ifBlank { topicName }
                val sourcePage = obj.optInt("sourcePage", -1).takeIf { it > 0 }

                if (front.length < 8 || back.length < 8) {
                    discarded++
                    continue
                }
                val normFront = PdfGroundingValidator.normalize(front)
                if (normFront in normalizedFronts) continue

                val check = PdfGroundingValidator.verifyAgainstChunks(
                    factText = back,
                    keyConcept = keyConcept,
                    preferredPage = sourcePage,
                    chunks = chunks
                )
                if (!check.isGrounded) {
                    discarded++
                    continue
                }

                normalizedFronts.add(normFront)
                val finalPage = check.resolvedPage ?: sourcePage
                kept.add(
                    NotebookFlashcardEntity(
                        topicId = topicId,
                        pdfId = check.resolvedPdfId,
                        chunkId = check.resolvedChunkId,
                        frontQuestion = front,
                        backAnswer = back,
                        keyConcept = keyConcept,
                        sourcePage = finalPage,
                        sourceHint = if (finalPage != null) "Pág. $finalPage" else topicName
                    )
                )
            }

            if (kept.isEmpty()) {
                val local = buildLocalNotebookFlashcards(topicId, chunks, normalizedFronts, 18)
                NotebookFlashcardBatchResult(
                    cards = local,
                    discardedUnsupportedCount = discarded,
                    usedOfflineFallback = true,
                    statusNote = "Se descartaron $discarded tarjetas sin respaldo; mostrando tarjetas locales verificadas."
                )
            } else {
                NotebookFlashcardBatchResult(
                    cards = kept,
                    discardedUnsupportedCount = discarded,
                    usedOfflineFallback = false,
                    statusNote = if (discarded > 0) {
                        "${kept.size} tarjetas verificadas ($discarded descartadas por no aparecer en el PDF)."
                    } else {
                        "${kept.size} tarjetas verificadas en tu PDF."
                    }
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppDiagnosticLogger.error(TAG, "Tarjetas NotebookLM IA falló; usando respaldo local", e)
            val local = buildLocalNotebookFlashcards(topicId, chunks, normalizedFronts, 18)
            NotebookFlashcardBatchResult(
                cards = local,
                discardedUnsupportedCount = 0,
                usedOfflineFallback = true,
                statusNote = "Tarjetas creadas localmente desde tu PDF (cuota o red no disponible)."
            )
        }
    }

    private fun buildLocalInfiniteExamQuestions(
        topicId: Long,
        chunks: List<PdfChunkEntity>,
        alreadyNormalized: MutableSet<String>,
        maxCount: Int
    ): List<StudyQuestionEntity> {
        data class SentenceFact(val chunk: PdfChunkEntity, val sentence: String, val keyword: String)

        val facts = mutableListOf<SentenceFact>()
        for (chunk in chunks) {
            val cleaned = (chunk.contentText.ifBlank { chunk.aiSummary })
                .replace(Regex("\\[/?OCR Pág\\.[^\\]]*]"), " ")
                .replace("\r", " ")
                .replace("\n", " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            val sentences = cleaned.split(Regex("(?<=[.!?])\\s+"))
                .map { it.trim() }
                .filter { it.length in 45..220 && "[ilegible]" !in it.lowercase() }
            for (s in sentences) {
                val kw = PdfGroundingValidator.extractTokens(s)
                    .maxByOrNull { it.length } ?: continue
                facts.add(SentenceFact(chunk, s, kw))
                if (facts.size >= maxCount * 2) break
            }
            if (facts.size >= maxCount * 2) break
        }

        val out = mutableListOf<StudyQuestionEntity>()
        val allKeywords = facts.map { it.keyword.replaceFirstChar(Char::uppercase) }.distinct()

        for ((idx, fact) in facts.withIndex()) {
            if (out.size >= maxCount) break
            val displayKw = fact.keyword.replaceFirstChar(Char::uppercase)
            val page = fact.chunk.startPage.coerceAtLeast(1)
            val hint = "Pág. $page"

            val qEntity = when (idx % 3) {
                0 -> {
                    val blanked = fact.sentence.replaceFirst(
                        Regex(Regex.escape(fact.keyword), RegexOption.IGNORE_CASE),
                        "_____"
                    )
                    if (blanked == fact.sentence) continue
                    val qText = "Completa según tu PDF ($hint): $blanked"
                    val norm = PdfGroundingValidator.normalize(qText)
                    if (!alreadyNormalized.add(norm)) continue
                    StudyQuestionEntity(
                        topicId = topicId,
                        pdfId = fact.chunk.pdfId,
                        chunkId = fact.chunk.id,
                        questionText = qText,
                        questionType = "FILL_BLANK",
                        optionsJson = "[]",
                        correctAnswer = displayKw,
                        keyConcept = displayKw,
                        sourceHint = hint,
                        explanation = fact.sentence,
                        sourcePage = page,
                        miniChallengePrompt = "Recuerda la palabra clave: $blanked",
                        miniChallengeAnswer = displayKw
                    )
                }
                1 -> {
                    val distractors = allKeywords.filterNot { it.equals(displayKw, ignoreCase = true) }.shuffled().take(3)
                    val opts = (listOf(displayKw) + distractors).distinct().shuffled()
                    if (opts.size < 2) continue
                    val blanked = fact.sentence.replaceFirst(
                        Regex(Regex.escape(fact.keyword), RegexOption.IGNORE_CASE),
                        "_____"
                    )
                    val qText = "Según $hint, ¿qué término completa correctamente: \"$blanked\"?"
                    val norm = PdfGroundingValidator.normalize(qText)
                    if (!alreadyNormalized.add(norm)) continue
                    StudyQuestionEntity(
                        topicId = topicId,
                        pdfId = fact.chunk.pdfId,
                        chunkId = fact.chunk.id,
                        questionText = qText,
                        questionType = "MULTIPLE_CHOICE",
                        optionsJson = JSONArray(opts).toString(),
                        correctAnswer = displayKw,
                        keyConcept = displayKw,
                        sourceHint = hint,
                        explanation = fact.sentence,
                        sourcePage = page,
                        miniChallengePrompt = "Completa: $blanked",
                        miniChallengeAnswer = displayKw
                    )
                }
                else -> {
                    val qText = "Verdadero o Falso ($hint): ${fact.sentence}"
                    val norm = PdfGroundingValidator.normalize(qText)
                    if (!alreadyNormalized.add(norm)) continue
                    StudyQuestionEntity(
                        topicId = topicId,
                        pdfId = fact.chunk.pdfId,
                        chunkId = fact.chunk.id,
                        questionText = qText,
                        questionType = "TRUE_FALSE",
                        optionsJson = JSONArray(listOf("Verdadero", "Falso")).toString(),
                        correctAnswer = "Verdadero",
                        keyConcept = displayKw,
                        sourceHint = hint,
                        explanation = "Confirmado literalmente en $hint: ${fact.sentence}",
                        sourcePage = page,
                        miniChallengePrompt = "Escribe el término clave de esta afirmación: _____",
                        miniChallengeAnswer = displayKw
                    )
                }
            }
            out.add(qEntity)
        }
        return out
    }

    private fun buildLocalNotebookFlashcards(
        topicId: Long,
        chunks: List<PdfChunkEntity>,
        alreadyNormalized: MutableSet<String>,
        maxCount: Int
    ): List<NotebookFlashcardEntity> {
        val out = mutableListOf<NotebookFlashcardEntity>()
        for (chunk in chunks) {
            if (out.size >= maxCount) break
            val cleaned = (chunk.contentText.ifBlank { chunk.aiSummary })
                .replace(Regex("\\[/?OCR Pág\\.[^\\]]*]"), " ")
                .replace("\r", " ")
                .replace("\n", " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            val sentences = cleaned.split(Regex("(?<=[.!?])\\s+"))
                .map { it.trim() }
                .filter { it.length in 35..175 && "[ilegible]" !in it.lowercase() }
            for (s in sentences) {
                if (out.size >= maxCount) break
                val kw = PdfGroundingValidator.extractTokens(s)
                    .maxByOrNull { it.length }
                    ?.replaceFirstChar(Char::uppercase) ?: continue
                val front = "¿Qué indica tu PDF sobre \"$kw\"?"
                val norm = PdfGroundingValidator.normalize(front)
                if (!alreadyNormalized.add(norm)) continue
                val page = chunk.startPage.coerceAtLeast(1)
                out.add(
                    NotebookFlashcardEntity(
                        topicId = topicId,
                        pdfId = chunk.pdfId,
                        chunkId = chunk.id,
                        frontQuestion = front,
                        backAnswer = s.take(180),
                        keyConcept = kw,
                        sourcePage = page,
                        sourceHint = "Pág. $page"
                    )
                )
            }
        }
        return out
    }
}
