package com.example.ui.guidedclass

import android.content.Context
import android.graphics.Bitmap
import com.example.data.ai.DailyQuotaExhaustedException
import com.example.data.ai.GeminiRateLimiterQueue
import com.example.data.ai.GeminiRequestPriority
import com.example.data.ai.SenseiAiService
import com.example.data.ai.configureAppCheck
import com.example.data.local.AiResponseCacheEntity
import com.example.data.local.ConceptEntity
import com.example.data.local.ConceptMasteryState
import com.example.data.local.GuidedClassSectionCacheEntity
import com.example.data.local.PdfChunkEntity
import com.example.data.local.PdfDocumentEntity
import com.example.data.local.SenseiDao
import com.example.data.pdf.PdfContextRetriever
import com.example.data.pdf.PdfVaultManager
import com.example.data.util.AppDiagnosticLogger
import com.example.data.util.TruncatedJsonRepair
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
private const val PRIMARY_CLASS_TIMEOUT_MS = 42_000L
private const val FALLBACK_CLASS_TIMEOUT_MS = 50_000L
private const val MAX_JSON_RETRIES = 2
private const val MAX_CONCEPTS_PER_SECTION = 8
private const val MAX_PAGES_PER_SECTION = 5
private const val MAX_QUESTION_RETRIES = 2

class GuidedClassGenerator(
    private val appContext: Context,
    private val dao: SenseiDao,
    private val pdfVault: PdfVaultManager,
    private val aiService: SenseiAiService,
    private val progressStore: GuidedClassProgressStore,
    private val contextRetriever: PdfContextRetriever = PdfContextRetriever(dao),
    private val phraseSelector: GuidedClassPhraseSelector = GuidedClassPhraseSelector()
) {

    // Compact JSON schema to maximize tokens available for full conceptual explanations
    private val sectionSchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "title" to Schema.string("Título claro y descriptivo de la sección"),
                "obj" to Schema.string("Objetivo de aprendizaje concreto de esta sección"),
                "concepts" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "name" to Schema.string("Nombre exacto del concepto del mapa/PDF"),
                            "def" to Schema.string("Definición y explicación completa y precisa según el PDF"),
                            "why" to Schema.string("Por qué importa en clínica o examen"),
                            "rel" to Schema.string("Cómo se relaciona con lo anterior o conceptos vecinos"),
                            "data" to Schema.string("Cifras, porcentajes, medidas o criterios exactos del PDF (vacío si no hay)"),
                            "pg" to Schema.string("Cita de página exacta, ej. 'Pág. 12'")
                        )
                    ),
                    description = "Explicación completa de TODOS los conceptos asignados a esta sección sin omitir ninguno"
                ),
                "facts" to Schema.array(
                    Schema.string(),
                    "Lista de datos numéricos, clasificaciones o cifras exactas del PDF en estas páginas"
                ),
                "rules" to Schema.array(
                    Schema.string(),
                    "Fórmulas, criterios diagnósticos o reglas exactas del PDF (vacío si no aplica)"
                ),
                "ex" to Schema.string("Analogía clara o ejemplo clínico completo basado exclusivamente en el PDF"),
                "mistake" to Schema.string("Error común que cometen los estudiantes en este tema"),
                "mnem" to Schema.string("Regla mnemotécnica útil si ayuda a memorizarlo (vacío si no aplica)"),
                "diagType" to Schema.enumeration(
                    listOf("NONE", "FLOW_STEPS", "CONCEPT_CARDS", "COMPARISON_TABLE", "PROCESS_ARROWS")
                ),
                "diagTitle" to Schema.string("Título breve del esquema o tabla comparativa"),
                "nodes" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "l" to Schema.string("Etiqueta corta"),
                            "d" to Schema.string("Detalle exacto")
                        )
                    )
                ),
                "tblL" to Schema.string("Columna izquierda si diagType=COMPARISON_TABLE"),
                "tblR" to Schema.string("Columna derecha si diagType=COMPARISON_TABLE"),
                "rows" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "l" to Schema.string("Criterio o elemento"),
                            "r" to Schema.string("Contraste o valor del PDF")
                        )
                    )
                ),
                "page" to Schema.integer("Página 1-based principal de esta sección"),
                "hasVis" to Schema.boolean("true si las páginas de esta sección tienen figuras, tablas o esquemas relevantes"),
                "lecture" to Schema.string("Explicación oral docente completa y detallada del tutor en español, cubriendo todos los conceptos de la sección, sus relaciones, cifras, ejemplo clínico y error común, citando páginas"),
                "rem" to Schema.array(
                    Schema.string(),
                    "De 3 a 5 puntos clave bajo 'Lo que debes recordar' al cerrar esta sección"
                ),
                "qs" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "q" to Schema.string("Pregunta corta de atención basada SOLO en lo recién explicado en este bloque"),
                            "ans" to Schema.string("Respuesta modelo exacta según el PDF"),
                            "cite" to Schema.string("Cita exacta de documento y página, ej. 'Manual • Pág. 12'"),
                            "altEx" to Schema.string("Segundo ejemplo DISTINTO basado en el PDF para re-explicar si el alumno falla"),
                            "hint" to Schema.string("Pista breve para guiar sin regalar la respuesta"),
                            "cNames" to Schema.array(Schema.string(), "Conceptos evaluados por esta pregunta")
                        )
                    ),
                    description = "2 o 3 preguntas cortas de atención según el nivel previo del estudiante"
                )
            )
        )
    }

    private val closingSummarySchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "summaryPoints" to Schema.array(
                    Schema.string(),
                    "De 4 a 5 puntos clave que resumen toda la clase, cada uno con cita de documento y página"
                ),
                "finalQuestions" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "q" to Schema.string("Pregunta final integradora basada solo en los documentos de la clase"),
                            "ans" to Schema.string("Respuesta modelo exacta según el PDF"),
                            "cite" to Schema.string("Documento y página exacta"),
                            "altEx" to Schema.string("Otro ejemplo distinto para re-explicar si el estudiante falla"),
                            "hint" to Schema.string("Pista breve sin revelar la respuesta")
                        )
                    ),
                    description = "Exactamente 3 preguntas finales sobre toda la clase"
                )
            )
        )
    }

    private val checkpointEvalSchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "verdict" to Schema.enumeration(listOf("CORRECT", "PARTIAL", "INCORRECT")),
                "spokenFeedback" to Schema.string("Reacción breve del docente respetando exactamente su personalidad y nivel de intensidad configurados"),
                "boardCorrectionTitle" to Schema.string("Título corto para el pizarrón si hay que aclarar o corregir (cadena vacía si verdict=CORRECT)"),
                "boardCorrectionSummary" to Schema.string("Explicación breve y precisa basada en el PDF"),
                "remedialExample" to Schema.string("Ejemplo DISTINTO al de la explicación original para re-explicar si el estudiante falló"),
                "guidingHint" to Schema.string("Pista breve para orientar al estudiante antes de mostrar la respuesta definitiva (especialmente cálida para Sofi)"),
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
        isLecturePlan: Boolean,
        priorKnowledge: PriorKnowledgeLevel = PriorKnowledgeLevel.SKIMMED,
        allowMarcoWaterJoke: Boolean = false
    ): Content {
        val baseCommonDocentLayer = buildString {
            append(
                "CAPA 1 — ESTÁNDAR DOCENTE Y FIDELIDAD AL PDF (OBLIGATORIO): " +
                    "Actúas como catedrático universitario de alto nivel en español. " +
                    "Fidelidad total al PDF: utiliza ÚNICAMENTE el contenido de los documentos entregados, " +
                    "citando siempre documento y página exacta; NUNCA inventes datos, fórmulas, cifras ni definiciones externas. " +
                    "Si algo no aparece en el material, dilo explícitamente."
            )
            if (isLecturePlan) {
                append(
                    " Estás impartiendo un bloque de hasta 5 páginas: cubre cada concepto asignado dentro de `concepts`, " +
                        "redacta `lecture` adaptada al nivel previo del estudiante y genera preguntas cortas de atención " +
                        "EXCLUSIVAMENTE sobre lo recién explicado en este bloque (no sobre todo el documento)."
                )
            }
        }
        // Reutiliza EXACTAMENTE las mismas instrucciones de personalidad e intensidad que Chat con tutor.
        val sharedPersonaLayer = aiService.buildPersonalityPersonaText(
            personality = tutor,
            profanityIntensity = profanityIntensity,
            surfaceLabel = surfaceLabel,
            allowMarcoWaterJoke = allowMarcoWaterJoke
        )
        val classLevelRule = phraseSelector.priorKnowledgeRuleForClass(
            priorKnowledge = priorKnowledge,
            tutor = tutor
        )
        return content {
            text(
                "$baseCommonDocentLayer\n\n" +
                    "CAPA 2 — PERSONALIDAD Y NIVEL (MISMA QUE CHAT CON TUTOR):\n" +
                    "$sharedPersonaLayer\n\n" +
                    "$classLevelRule"
            )
        }
    }

    private fun createSectionModel(
        modelName: String,
        level: ThinkingLevel,
        tutor: AiPersonality,
        profanityIntensity: Int,
        priorKnowledge: PriorKnowledgeLevel,
        allowMarcoWaterJoke: Boolean = false
    ): GenerativeModel {
        ensureFirebaseReady()
        val sysInstruction = buildTwoLayerTutorInstruction(
            tutor = tutor,
            profanityIntensity = profanityIntensity,
            surfaceLabel = "clase guiada en pizarrón con cobertura total",
            isLecturePlan = true,
            priorKnowledge = priorKnowledge,
            allowMarcoWaterJoke = allowMarcoWaterJoke
        )
        return Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = sectionSchema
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
        profanityIntensity: Int,
        priorKnowledge: PriorKnowledgeLevel = PriorKnowledgeLevel.SKIMMED,
        allowMarcoWaterJoke: Boolean = false
    ): GenerativeModel {
        ensureFirebaseReady()
        val sysInstruction = buildTwoLayerTutorInstruction(
            tutor = tutor,
            profanityIntensity = profanityIntensity,
            surfaceLabel = "preguntas y respuestas en clase guiada",
            isLecturePlan = false,
            priorKnowledge = priorKnowledge,
            allowMarcoWaterJoke = allowMarcoWaterJoke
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

    /**
     * Builds the ordered section outline covering 100% of concept_map (or 1-3 page fallback windows)
     * without spending any API quota. Hydrates any sections already cached for [tutor].
     */
    suspend fun prepareClassPlanOutline(
        topicId: Long,
        topicName: String,
        pdf: PdfDocumentEntity,
        tutor: AiPersonality,
        allowRetrieverFallbackWithoutMap: Boolean,
        priorKnowledge: PriorKnowledgeLevel = PriorKnowledgeLevel.SKIMMED
    ): Result<GuidedClassPlan> = withContext(Dispatchers.IO) {
        try {
            val dbChunks = dao.getChunksForPdfOnce(pdf.id)
            val workingChunks = if (dbChunks.any { it.contentText.isNotBlank() || it.aiSummary.isNotBlank() }) {
                dbChunks
            } else {
                extractFallbackChunksFromDisk(pdf)
            }
            val pdfConcepts = dao.getConceptsForPdfOnce(pdf.id)
                .sortedWith(compareBy<ConceptEntity> { it.startPage }.thenBy { it.endPage }.thenBy { it.id })

            val usedConceptMap = pdfConcepts.isNotEmpty()
            if (!usedConceptMap && !allowRetrieverFallbackWithoutMap) {
                return@withContext Result.failure(
                    IllegalStateException("CONCEPT_MAP_REQUIRED")
                )
            }

            val hasReadableText = workingChunks.any { it.contentText.isNotBlank() || it.aiSummary.isNotBlank() }
            val hasFile = File(pdf.localFilePath).exists()
            if (!usedConceptMap && !hasReadableText && !hasFile) {
                return@withContext Result.failure(
                    IllegalStateException(
                        "El archivo \"${pdf.title}\" no tiene texto ni páginas legibles disponibles. Verifica en Biblioteca si se importó correctamente."
                    )
                )
            }

            val blueprints = buildSectionBlueprints(
                pdf = pdf,
                concepts = pdfConcepts,
                chunks = workingChunks
            )
            if (blueprints.isEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException("No se encontraron páginas o conceptos para estructurar la clase de \"${pdf.title}\".")
                )
            }

            val fingerprint = buildContentFingerprint(pdf, workingChunks, pdfConcepts)
            val cachePrefix = "${tutor.id}_pk${priorKnowledge.id}"
            val cachedByKey = dao.getCachedGuidedClassSectionsForTutor(pdf.id, cachePrefix)
                .associateBy { "${it.sectionIndex}_${it.startPage}_${it.endPage}_${it.contentFingerprint}" }

            val placeholderOrCachedSteps = blueprints.map { bp ->
                val cacheKey = "${bp.sectionIndex}_${bp.startPage}_${bp.endPage}_$fingerprint"
                val cachedEntity = cachedByKey[cacheKey]
                val restored = cachedEntity?.let { GuidedClassProgressStore.deserializeStep(it.sectionJson, bp.sectionIndex) }
                if (restored != null) {
                    restored.copy(
                        index = bp.sectionIndex,
                        startPage1Based = bp.startPage,
                        endPage1Based = bp.endPage,
                        targetConceptIds = bp.targetConcepts.map { it.id },
                        isGapFillSection = bp.isGapFill,
                        isSectionLoaded = true,
                        loadedTutorId = cachePrefix
                    )
                } else {
                    buildUnloadedPlaceholderStep(bp, pdf, tutor)
                }
            }

            val warningBanner = if (!usedConceptMap) {
                "Modo respaldo sin mapa de conceptos: usando bloques de hasta 5 páginas con PdfContextRetriever. Genera el mapa en Biblioteca para cobertura garantizada por concepto."
            } else {
                null
            }

            Result.success(
                GuidedClassPlan(
                    topicId = topicId,
                    topicName = topicName,
                    pdfId = pdf.id,
                    pdfTitle = pdf.title,
                    totalPages = pdf.pageCount.coerceAtLeast(1),
                    steps = placeholderOrCachedSteps,
                    generatedWithAi = placeholderOrCachedSteps.any { it.isSectionLoaded && it.loadedTutorId == cachePrefix },
                    warningBanner = warningBanner,
                    instructor = tutor,
                    blueprints = blueprints,
                    totalConceptCount = pdfConcepts.size,
                    usedConceptMap = usedConceptMap,
                    contentFingerprint = fingerprint,
                    priorKnowledgeLevel = priorKnowledge
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppDiagnosticLogger.error(TAG, "Error preparando estructura de clase para '${pdf.title}'", e)
            Result.failure(
                IllegalStateException("No se pudo preparar la clase para \"${pdf.title}\".")
            )
        }
    }

    suspend fun isSectionCachedForTutor(
        pdfId: Long,
        sectionIndex: Int,
        startPage: Int,
        endPage: Int,
        tutor: AiPersonality,
        fingerprint: String,
        priorKnowledge: PriorKnowledgeLevel = PriorKnowledgeLevel.SKIMMED
    ): Boolean = withContext(Dispatchers.IO) {
        if (fingerprint.isBlank()) return@withContext false
        val cacheKey = "${tutor.id}_pk${priorKnowledge.id}"
        dao.getCachedGuidedClassSection(
            pdfId = pdfId,
            sectionIndex = sectionIndex,
            tutorId = cacheKey,
            startPage = startPage,
            endPage = endPage,
            fingerprint = fingerprint
        ) != null
    }

    /**
     * Loads a section from cache (0 quota) or generates ONLY this single 5-page block via Bloque 0 queue.
     */
    suspend fun loadOrGenerateSection(
        plan: GuidedClassPlan,
        blueprint: GuidedClassSectionBlueprint,
        tutor: AiPersonality,
        profanityIntensity: Int,
        isOnline: Boolean,
        priority: GeminiRequestPriority,
        previousConceptNames: List<String> = emptyList(),
        forceRegenerate: Boolean = false,
        priorKnowledge: PriorKnowledgeLevel = plan.priorKnowledgeLevel,
        allowMarcoWaterJoke: Boolean = false,
        topicWeakErrorsContext: String = ""
    ): Result<GuidedClassStep> = withContext(Dispatchers.IO) {
        try {
            val pdf = dao.getPdfById(plan.pdfId)
                ?: return@withContext Result.failure(IllegalStateException("El PDF ya no existe en la bóveda."))

            val dbChunks = dao.getChunksForPdfOnce(pdf.id)
            val workingChunks = if (dbChunks.any { it.contentText.isNotBlank() || it.aiSummary.isNotBlank() }) {
                dbChunks
            } else {
                extractFallbackChunksFromDisk(pdf)
            }
            val fingerprint = plan.contentFingerprint.ifBlank {
                buildContentFingerprint(pdf, workingChunks, dao.getConceptsForPdfOnce(pdf.id))
            }

            val effectiveLevel = profanityIntensity.coerceIn(1, 3)
            val baseCacheKey = "${tutor.id}_pk${priorKnowledge.id}"
            val cacheTutorKey = when (tutor) {
                AiPersonality.STRICT_DRILL -> "${baseCacheKey}_lvl${effectiveLevel}_v3"
                AiPersonality.OPTIMISTIC_COACH -> "${baseCacheKey}_mj${if (allowMarcoWaterJoke) 1 else 0}_v3"
                else -> "${baseCacheKey}_v3"
            }

            if (!forceRegenerate) {
                val cached = dao.getCachedGuidedClassSection(
                    pdfId = pdf.id,
                    sectionIndex = blueprint.sectionIndex,
                    tutorId = cacheTutorKey,
                    startPage = blueprint.startPage,
                    endPage = blueprint.endPage,
                    fingerprint = fingerprint
                )
                if (cached != null && (cached.generatedWithAi || !isOnline)) {
                    val step = GuidedClassProgressStore.deserializeStep(cached.sectionJson, blueprint.sectionIndex)
                    val containsMarcoJoke = tutor == AiPersonality.OPTIMISTIC_COACH &&
                        (cached.sectionJson.contains("atragant", ignoreCase = true) ||
                            cached.sectionJson.contains("cof, cof", ignoreCase = true))
                    if (step != null && (allowMarcoWaterJoke || !containsMarcoJoke)) {
                        return@withContext Result.success(
                            step.copy(
                                index = blueprint.sectionIndex,
                                startPage1Based = blueprint.startPage,
                                endPage1Based = blueprint.endPage,
                                targetConceptIds = blueprint.targetConcepts.map { it.id },
                                isGapFillSection = blueprint.isGapFill,
                                isSectionLoaded = true,
                                loadedTutorId = baseCacheKey
                            )
                        )
                    }
                }
            }

            val pageTexts = extractSectionPagesText(pdf, workingChunks, blueprint.startPage, blueprint.endPage)
            val retrieverContext = contextRetriever.retrieveForPdf(
                pdfId = pdf.id,
                queryText = (listOf(blueprint.title) + blueprint.targetConcepts.map { it.conceptName }).joinToString(" "),
                preferredPage = blueprint.startPage,
                maxChars = 18_000,
                maxChunks = 8,
                fallbackChunks = workingChunks
            ).formattedContext

            val sourceMaterial = if (pageTexts.isNotBlank()) {
                pageTexts.take(18_000)
            } else {
                retrieverContext.take(18_000)
            }

            if (isOnline && sourceMaterial.isNotBlank()) {
                val aiStep = runCatching {
                    val model = createSectionModel(
                        modelName = "gemini-3.5-flash-lite",
                        level = ThinkingLevel.MINIMAL,
                        tutor = tutor,
                        profanityIntensity = effectiveLevel,
                        priorKnowledge = priorKnowledge,
                        allowMarcoWaterJoke = allowMarcoWaterJoke
                    )
                    val assignedConceptsText = blueprint.targetConcepts.joinToString("\n") { c ->
                        "- ${c.conceptName} (Pág. ${c.pagesCsv}): ${c.sourceExcerpt.take(220)}"
                    }.ifBlank { "(Sin mapa previo; cubre todo el texto de estas páginas)" }
                    val prevText = if (previousConceptNames.isNotEmpty()) {
                        "Conceptos previos vistos: ${previousConceptNames.take(6).joinToString(", ")}"
                    } else ""
                    val qCountRule = when (priorKnowledge) {
                        PriorKnowledgeLevel.NOT_READ -> "EXACTAMENTE 3 preguntas cortas de atención"
                        PriorKnowledgeLevel.SKIMMED -> "entre 2 y 3 preguntas cortas de atención"
                        PriorKnowledgeLevel.ALREADY_STUDIED -> "EXACTAMENTE 2 preguntas de atención más exigentes (razonamiento, aplicación o caso)"
                    }
                    val prompt = content {
                        text(
                            """
                            Imparte el bloque ${blueprint.sectionIndex + 1} de "${plan.pdfTitle}" (Págs. ${blueprint.startPage}–${blueprint.endPage}) en español.
                            Tema: ${plan.topicName}
                            Nivel previo del estudiante: ${priorKnowledge.label}
                            Título sugerido: ${blueprint.title}
                            $prevText
                            Conceptos asignados a cubrir sin omitir ninguno:
                            $assignedConceptsText

                            Requisitos estrictos:
                            - Explica citando documento ("${plan.pdfTitle}") y página exacta. NO inventes datos.
                            - En `qs`, incluye $qCountRule SOLO sobre lo recién explicado en este bloque.
                            - Cada pregunta en `qs` debe incluir `cite` (ej. "${plan.pdfTitle} • Pág. ${blueprint.startPage}"), `altEx` (un ejemplo DISTINTO basado en el PDF para re-explicar si falla) y `hint` (pista breve sin regalar la respuesta).

                            ${if (topicWeakErrorsContext.isNotBlank()) "\n$topicWeakErrorsContext\n" else ""}
                            Material EXACTO del PDF:
                            $sourceMaterial
                            """.trimIndent()
                        )
                    }
                    // Máximo UNA llamada a Gemini (sin cascada fallback ni reintentos automáticos).
                    val rawJson = aiService.runSingleCall(
                        model = model,
                        operationName = "Clase guiada bloq. ${blueprint.sectionIndex + 1}",
                        priority = priority,
                        timeoutMs = PRIMARY_CLASS_TIMEOUT_MS
                    ) { m ->
                        val sb = StringBuilder()
                        m.generateContentStream(prompt).collect { chunk ->
                            chunk.text?.let { sb.append(it) }
                        }
                        sb.toString()
                    }
                    if (rawJson.isBlank()) throw IllegalStateException("Respuesta vacía de clase guiada.")
                    parseSectionStepJson(rawJson, pdf, blueprint, tutor, priorKnowledge)
                }.getOrNull()

                if (aiStep != null) {
                    val coveredIds = computeSectionCoveredConceptIds(aiStep, blueprint.targetConcepts)
                    dao.upsertGuidedClassSectionCache(
                        GuidedClassSectionCacheEntity(
                            pdfId = pdf.id,
                            sectionIndex = blueprint.sectionIndex,
                            startPage = blueprint.startPage,
                            endPage = blueprint.endPage,
                            tutorId = cacheTutorKey,
                            contentFingerprint = fingerprint,
                            sectionJson = GuidedClassProgressStore.serializeStep(aiStep),
                            coveredConceptIdsJson = GuidedClassProgressStore.encodeLongSet(coveredIds),
                            isGapFill = blueprint.isGapFill,
                            generatedWithAi = true
                        )
                    )
                    return@withContext Result.success(aiStep.copy(loadedTutorId = baseCacheKey))
                }
            }

            val localStep = buildLocalSectionStep(
                pdf = pdf,
                blueprint = blueprint,
                sourceMaterial = sourceMaterial,
                tutor = tutor,
                profanityIntensity = effectiveLevel,
                priorKnowledge = priorKnowledge,
                isFallbackNotice = isOnline
            ).copy(loadedTutorId = baseCacheKey)

            val coveredIds = computeSectionCoveredConceptIds(localStep, blueprint.targetConcepts)
            val cacheEntity = GuidedClassSectionCacheEntity(
                pdfId = pdf.id,
                sectionIndex = blueprint.sectionIndex,
                startPage = blueprint.startPage,
                endPage = blueprint.endPage,
                tutorId = cacheTutorKey,
                contentFingerprint = fingerprint,
                sectionJson = GuidedClassProgressStore.serializeStep(localStep),
                coveredConceptIdsJson = GuidedClassProgressStore.encodeLongSet(coveredIds),
                isGapFill = blueprint.isGapFill,
                generatedWithAi = false
            )
            dao.upsertGuidedClassSectionCache(cacheEntity)

            Result.success(localStep)
        } catch (e: CancellationException) {
            throw e
        } catch (e: DailyQuotaExhaustedException) {
            val pdf = dao.getPdfById(plan.pdfId)
            val chunks = pdf?.let { dao.getChunksForPdfOnce(it.id) }.orEmpty()
            val text = if (pdf != null) extractSectionPagesText(pdf, chunks, blueprint.startPage, blueprint.endPage) else ""
            if (pdf != null && (text.isNotBlank() || blueprint.targetConcepts.isNotEmpty())) {
                Result.success(
                    buildLocalSectionStep(
                        pdf = pdf,
                        blueprint = blueprint,
                        sourceMaterial = text,
                        tutor = tutor,
                        profanityIntensity = profanityIntensity.coerceIn(1, 3),
                        priorKnowledge = priorKnowledge,
                        isFallbackNotice = true
                    ).copy(loadedTutorId = "${tutor.id}_pk${priorKnowledge.id}")
                )
            } else {
                Result.failure(e)
            }
        } catch (e: Exception) {
            AppDiagnosticLogger.warn(
                TAG,
                "Fallo generando sección ${blueprint.sectionIndex + 1} (${blueprint.startPage}-${blueprint.endPage}) con ${tutor.characterName}: ${aiService.toFriendlySpanishError(e)}",
                e
            )
            val pdf = dao.getPdfById(plan.pdfId)
            val chunks = pdf?.let { dao.getChunksForPdfOnce(it.id) }.orEmpty()
            val text = if (pdf != null) extractSectionPagesText(pdf, chunks, blueprint.startPage, blueprint.endPage) else ""
            if (pdf != null && (text.isNotBlank() || blueprint.targetConcepts.isNotEmpty())) {
                val local = buildLocalSectionStep(
                    pdf = pdf,
                    blueprint = blueprint,
                    sourceMaterial = text,
                    tutor = tutor,
                    profanityIntensity = profanityIntensity.coerceIn(1, 3),
                    priorKnowledge = priorKnowledge,
                    isFallbackNotice = true
                ).copy(loadedTutorId = "${tutor.id}_pk${priorKnowledge.id}")
                Result.success(local)
            } else {
                Result.failure(e)
            }
        }
    }

    internal fun parseSectionStepJson(
        rawJson: String,
        pdf: PdfDocumentEntity,
        blueprint: GuidedClassSectionBlueprint,
        tutor: AiPersonality,
        priorKnowledge: PriorKnowledgeLevel = PriorKnowledgeLevel.SKIMMED
    ): GuidedClassStep {
        val obj = TruncatedJsonRepair.repairAndParseObject(rawJson = rawJson)
            ?: tryRepairTruncatedJson(rawJson, expectStepsArray = false)
            ?: throw org.json.JSONException("JSON de sección de clase truncado o inválido.")

        val maxP = pdf.pageCount.coerceAtLeast(1)
        val clampedPage = obj.optInt("page", blueprint.startPage).coerceIn(blueprint.startPage, blueprint.endPage.coerceAtMost(maxP))
        val title = obj.optString("title").trim().ifBlank { blueprint.title }
        val objective = obj.optString("obj").trim()
            .ifBlank { "Comprender y dominar todos los conceptos clave de las páginas ${blueprint.startPage}–${blueprint.endPage}." }
        val blockPageLabel = if (blueprint.startPage == blueprint.endPage) {
            "Pág. ${blueprint.startPage}"
        } else {
            "Págs. ${blueprint.startPage}–${blueprint.endPage}"
        }
        val defaultCitation = "${pdf.title} • $blockPageLabel"

        val conceptsArr = obj.optJSONArray("concepts") ?: JSONArray()
        val conceptDetails = buildList {
            for (i in 0 until conceptsArr.length()) {
                val c = conceptsArr.optJSONObject(i) ?: continue
                val name = c.optString("name").trim()
                val def = c.optString("def").trim()
                if (name.isBlank() && def.isBlank()) continue
                val matchedTarget = matchTargetConcept(name, blueprint.targetConcepts)
                add(
                    GuidedClassConceptDetail(
                        conceptId = matchedTarget?.id ?: 0L,
                        conceptName = name.ifBlank { matchedTarget?.conceptName ?: "Concepto ${i + 1}" },
                        definition = def.ifBlank { matchedTarget?.sourceExcerpt.orEmpty() },
                        whyItMatters = c.optString("why").trim(),
                        relationToPrevious = c.optString("rel").trim(),
                        exactData = c.optString("data").trim(),
                        pageCitation = c.optString("pg").trim().ifBlank {
                            matchedTarget?.let { "${pdf.title} • Pág. ${it.pagesCsv}" } ?: "${pdf.title} • Pág. $clampedPage"
                        }
                    )
                )
            }
        }

        val factsArr = obj.optJSONArray("facts") ?: JSONArray()
        val facts = (0 until factsArr.length())
            .mapNotNull { factsArr.optString(it).trim().takeIf(String::isNotEmpty) }

        val rulesArr = obj.optJSONArray("rules") ?: JSONArray()
        val rules = (0 until rulesArr.length())
            .mapNotNull { rulesArr.optString(it).trim().takeIf(String::isNotEmpty) }

        val remArr = obj.optJSONArray("rem") ?: JSONArray()
        val mustRemember = (0 until remArr.length())
            .mapNotNull { remArr.optString(it).trim().takeIf(String::isNotEmpty) }

        val targetMinQ = priorKnowledge.minQuestionsPerBlock
        val targetMaxQ = priorKnowledge.maxQuestionsPerBlock
        val qsArr = obj.optJSONArray("qs") ?: JSONArray()
        val parsedCheckpoints = buildList {
            for (i in 0 until qsArr.length()) {
                val qObj = qsArr.optJSONObject(i) ?: continue
                val qText = qObj.optString("q").trim()
                val ansText = qObj.optString("ans").trim()
                if (qText.isBlank()) continue
                val cNamesArr = qObj.optJSONArray("cNames") ?: JSONArray()
                val cNames = (0 until cNamesArr.length())
                    .mapNotNull { cNamesArr.optString(it).trim().takeIf(String::isNotEmpty) }
                val cite = qObj.optString("cite").trim().ifBlank { defaultCitation }
                val altEx = qObj.optString("altEx").trim()
                val hint = qObj.optString("hint").trim()
                add(
                    GuidedClassCheckpointItem(
                        question = qText,
                        expectedAnswerHint = ansText.ifBlank { mustRemember.firstOrNull().orEmpty() },
                        conceptNames = cNames,
                        sourceCitation = cite,
                        alternateExample = altEx,
                        hintText = hint
                    )
                )
            }
        }.take(targetMaxQ)

        val finalCheckpoints = if (parsedCheckpoints.size >= targetMinQ) {
            parsedCheckpoints
        } else {
            val needed = (targetMinQ - parsedCheckpoints.size).coerceAtLeast(0)
            val synthesizedFromConcepts = blueprint.targetConcepts
                .filter { c -> parsedCheckpoints.none { it.conceptNames.any { n -> n.equals(c.conceptName, ignoreCase = true) } } }
                .take(needed)
                .map { c ->
                    val qPrefix = when (priorKnowledge) {
                        PriorKnowledgeLevel.ALREADY_STUDIED -> "Aplica lo visto: según"
                        PriorKnowledgeLevel.NOT_READ -> "Para asegurarte de comprender lo básico: según"
                        PriorKnowledgeLevel.SKIMMED -> "Según"
                    }
                    GuidedClassCheckpointItem(
                        question = "$qPrefix ${pdf.title} (Pág. ${c.pagesCsv}), ¿cómo explicas \"${c.conceptName}\" y para qué sirve?",
                        expectedAnswerHint = c.sourceExcerpt,
                        conceptNames = listOf(c.conceptName),
                        sourceCitation = "${pdf.title} • Pág. ${c.pagesCsv}",
                        alternateExample = buildDistinctAlternateExample(c.conceptName, c.sourceExcerpt, pdf.title, c.pagesCsv),
                        hintText = "Piensa en la función o característica central de \"${c.conceptName}\" mencionada en la pág. ${c.pagesCsv}."
                    )
                }
            val combined = parsedCheckpoints + synthesizedFromConcepts
            if (combined.size >= targetMinQ) {
                combined.take(targetMaxQ)
            } else {
                val extraFromRemember = mustRemember
                    .filter { r -> combined.none { it.expectedAnswerHint.take(25).equals(r.take(25), ignoreCase = true) } }
                    .take(targetMinQ - combined.size)
                    .mapIndexed { idx, point ->
                        GuidedClassCheckpointItem(
                            question = "Con tus palabras y según $defaultCitation, ¿qué idea clave resume el punto ${idx + 1} de \"$title\"?",
                            expectedAnswerHint = point,
                            sourceCitation = defaultCitation,
                            alternateExample = "Revisa cómo se relaciona este punto con: ${mustRemember.getOrNull((idx + 1) % mustRemember.size.coerceAtLeast(1)).orEmpty().take(120)}",
                            hintText = "Empieza identificando el concepto principal de esta idea: \"${point.split(' ').take(3).joinToString(" ")}...\""
                        )
                    }
                (combined + extraFromRemember).ifEmpty {
                    listOf(
                        GuidedClassCheckpointItem(
                            question = "Según $defaultCitation, ¿cuáles son las ideas esenciales de \"$title\"?",
                            expectedAnswerHint = mustRemember.joinToString(" • ").ifBlank {
                                conceptDetails.joinToString("; ") { "${it.conceptName}: ${it.definition}" }.take(280)
                            },
                            sourceCitation = defaultCitation,
                            hintText = "Enfócate en los conceptos presentados en $blockPageLabel."
                        )
                    )
                }
            }
        }

        val nodesArr = obj.optJSONArray("nodes") ?: JSONArray()
        val nodes = buildList {
            for (i in 0 until nodesArr.length()) {
                val n = nodesArr.optJSONObject(i) ?: continue
                val label = n.optString("l").ifBlank { n.optString("label") }.trim()
                val detail = n.optString("d").ifBlank { n.optString("detail") }.trim()
                if (label.isNotEmpty()) add(GuidedClassDiagramNode(label, detail))
            }
        }.take(6)

        val rowsArr = obj.optJSONArray("rows") ?: JSONArray()
        val rows = buildList {
            for (i in 0 until rowsArr.length()) {
                val r = rowsArr.optJSONObject(i) ?: continue
                val left = r.optString("l").ifBlank { r.optString("left") }.trim()
                val right = r.optString("r").ifBlank { r.optString("right") }.trim()
                if (left.isNotEmpty() || right.isNotEmpty()) add(GuidedClassTableRow(left, right))
            }
        }.take(8)

        var diagType = GuidedClassDiagramType.fromId(obj.optString("diagType"))
        if (diagType == GuidedClassDiagramType.COMPARISON_TABLE && rows.isEmpty() && nodes.isNotEmpty()) {
            diagType = GuidedClassDiagramType.CONCEPT_CARDS
        }
        if (diagType != GuidedClassDiagramType.NONE && diagType != GuidedClassDiagramType.COMPARISON_TABLE && nodes.isEmpty() && conceptDetails.size >= 2) {
            diagType = GuidedClassDiagramType.CONCEPT_CARDS
        }
        val finalNodes = if (nodes.isEmpty() && diagType != GuidedClassDiagramType.NONE && diagType != GuidedClassDiagramType.COMPARISON_TABLE) {
            conceptDetails.take(4).map { GuidedClassDiagramNode(it.conceptName, it.definition.take(110)) }
        } else {
            nodes
        }

        val example = obj.optString("ex").trim()
        val mistake = obj.optString("mistake").trim()
        val mnemonic = obj.optString("mnem").trim()
        val lecture = obj.optString("lecture").trim()
        val pageLabel = if (blueprint.startPage == blueprint.endPage) {
            "Pág. ${blueprint.startPage}"
        } else {
            "Págs. ${blueprint.startPage}–${blueprint.endPage}"
        }

        val keyIdeas = conceptDetails.map { c ->
            buildString {
                append(c.conceptName).append(": ").append(c.definition)
                if (c.exactData.isNotBlank()) append(" [").append(c.exactData).append("]")
            }
        }.ifEmpty {
            mustRemember.ifEmpty { listOf(lecture.take(220)) }
        }

        if (conceptDetails.isEmpty() && lecture.isBlank()) {
            throw org.json.JSONException("La respuesta de sección no incluyó conceptos ni explicación.")
        }

        return GuidedClassStep(
            index = blueprint.sectionIndex,
            title = title,
            keyIdeas = keyIdeas,
            formulasOrRules = (rules + facts).distinct(),
            boardSummaryNote = "Fuente: ${pdf.title} • $pageLabel",
            diagramType = diagType,
            diagramTitle = obj.optString("diagTitle").trim().ifBlank { "Esquema: $title" },
            diagramNodes = finalNodes,
            tableHeaders = obj.optString("tblL", "Concepto").ifBlank { "Concepto" } to
                obj.optString("tblR", "Detalle del PDF").ifBlank { "Detalle del PDF" },
            tableRows = rows,
            sourcePage1Based = clampedPage,
            hasVisualInPdf = obj.optBoolean("hasVis", false),
            toshiroExplanation = lecture.ifBlank {
                buildString {
                    append(objective).append("\n\n")
                    conceptDetails.forEach { d ->
                        append("• ${d.conceptName} (${d.pageCitation}): ${d.definition}")
                        if (d.whyItMatters.isNotBlank()) append(" Importancia: ${d.whyItMatters}")
                        append("\n")
                    }
                }
            },
            checkpointQuestion = finalCheckpoints.first().question,
            expectedAnswerHint = finalCheckpoints.first().expectedAnswerHint,
            startPage1Based = blueprint.startPage,
            endPage1Based = blueprint.endPage,
            sectionObjective = objective,
            conceptExplanations = conceptDetails,
            exactFactsAndNumbers = facts,
            clinicalExampleOrAnalogy = example,
            commonMistake = mistake,
            mnemonicRule = mnemonic,
            mustRemember = mustRemember.ifEmpty { keyIdeas.take(3) },
            checkpoints = finalCheckpoints,
            targetConceptIds = blueprint.targetConcepts.map { it.id },
            isGapFillSection = blueprint.isGapFill,
            isSectionLoaded = true,
            loadedTutorId = tutor.id
        )
    }

    private suspend fun <T> runJsonClassWithRetriesAndFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        promptContent: Content,
        priority: GeminiRequestPriority,
        operationLabel: String,
        parser: (String) -> T
    ): T {
        val retryDelaysMs = listOf(900L, 1_800L)
        var lastError: Throwable? = null

        for (attempt in 0..MAX_JSON_RETRIES) {
            try {
                val raw = aiService.rateLimiterQueue.execute(
                    operationName = "$operationLabel (primario)",
                    priority = priority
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
                AppDiagnosticLogger.warn(TAG, "Timeout modelo primario en $operationLabel (intento ${attempt + 1})", e)
            } catch (e: DailyQuotaExhaustedException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                val isJsonOrTransient = isJsonOrTruncationFailure(e) || aiService.isTransientAiFailure(e)
                AppDiagnosticLogger.warn(TAG, "Fallo modelo primario en $operationLabel: ${e.message}", e)
                if (!isJsonOrTransient || GeminiRateLimiterQueue.isRateLimitFailure(e)) break
            }
            if (attempt < MAX_JSON_RETRIES) {
                delay(retryDelaysMs.getOrElse(attempt) { 1_500L })
            }
        }

        for (attempt in 0..MAX_JSON_RETRIES) {
            try {
                val raw = aiService.rateLimiterQueue.execute(
                    operationName = "$operationLabel (respaldo)",
                    priority = priority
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
                AppDiagnosticLogger.warn(TAG, "Timeout modelo respaldo en $operationLabel (intento ${attempt + 1})", e)
            } catch (e: DailyQuotaExhaustedException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                val isJsonOrTransient = isJsonOrTruncationFailure(e) || aiService.isTransientAiFailure(e)
                AppDiagnosticLogger.warn(TAG, "Fallo modelo respaldo en $operationLabel: ${e.message}", e)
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
            if (!aiService.isTransientAiFailure(e)) throw e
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

    private fun extractSectionPagesText(
        pdf: PdfDocumentEntity,
        chunks: List<PdfChunkEntity>,
        startPage: Int,
        endPage: Int
    ): String {
        val ocrByPage = com.example.data.pdf.PdfOcrContentMerger.extractOcrRecordsFromChunks(chunks)
        val file = File(pdf.localFilePath)
        if (file.exists()) {
            pdfVault.ensurePdfBoxInitialized()
            val extracted = runCatching {
                PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
                    val maxP = doc.numberOfPages.coerceAtLeast(1)
                    val s = startPage.coerceIn(1, maxP)
                    val e = endPage.coerceIn(s, maxP)
                    val stripper = PDFTextStripper().apply { sortByPosition = true }
                    (s..e).joinToString("\n\n") { pageNum ->
                        stripper.startPage = pageNum
                        stripper.endPage = pageNum
                        val clean = runCatching { stripper.getText(doc) }.getOrDefault("")
                            .filter { ch -> ch == '\n' || ch == '\r' || ch == '\t' || (ch.code >= 0x20 && !Character.isSurrogate(ch)) }
                            .trim()
                        if (clean.length >= 20) {
                            "[PÁGINA $pageNum]\n$clean"
                        } else {
                            val ocrRec = ocrByPage[pageNum]
                            when {
                                ocrRec != null && ocrRec.isReadableTextAvailable ->
                                    "[PÁGINA $pageNum (OCR)]\n${ocrRec.toCombinedReadableText()}"
                                ocrRec != null && ocrRec.status == com.example.data.pdf.PageOcrStatus.IMAGE_ONLY_NO_TEXT &&
                                    ocrRec.visualDescription.isNotBlank() ->
                                    "[PÁGINA $pageNum (OCR - Solo imagen)]\n${ocrRec.visualDescription}"
                                clean.isNotBlank() -> "[PÁGINA $pageNum]\n$clean"
                                else -> ""
                            }
                        }
                    }.trim()
                }
            }.getOrDefault("")
            if (extracted.length >= 20) return extracted
        }

        return chunks
            .filter { it.endPage >= startPage && it.startPage <= endPage }
            .sortedBy { it.startPage }
            .joinToString("\n\n") { c ->
                val clean = c.contentText.replace(Regex("\\s+"), " ").trim()
                "[Págs. ${c.startPage}-${c.endPage} • ${c.chapterTitle}]\n$clean"
            }.trim()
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

    private suspend fun renderSectionPages(
        pdf: PdfDocumentEntity,
        startPage: Int,
        endPage: Int
    ): List<Bitmap> {
        val maxP = pdf.pageCount.coerceAtLeast(1)
        val s = (startPage - 1).coerceIn(0, maxP - 1)
        val e = (endPage - 1).coerceIn(s, maxP - 1)
        return (s..e).take(3).mapNotNull { pageIdx ->
            pdfVault.renderPdfPage(pdf.localFilePath, pageIdx)
        }
    }

    private fun buildUnloadedPlaceholderStep(
        bp: GuidedClassSectionBlueprint,
        pdf: PdfDocumentEntity,
        tutor: AiPersonality
    ): GuidedClassStep {
        val pageLabel = if (bp.startPage == bp.endPage) "Pág. ${bp.startPage}" else "Págs. ${bp.startPage}–${bp.endPage}"
        val targetNames = bp.targetConcepts.map { "${it.conceptName} (pág. ${it.pagesCsv})" }
        return GuidedClassStep(
            index = bp.sectionIndex,
            title = bp.title,
            keyIdeas = targetNames.ifEmpty { listOf("Preparando sección $pageLabel de ${pdf.title}...") },
            boardSummaryNote = "Fuente: ${pdf.title} • $pageLabel",
            sourcePage1Based = bp.startPage,
            startPage1Based = bp.startPage,
            endPage1Based = bp.endPage,
            toshiroExplanation = "${tutor.characterName} está preparando la explicación detallada de esta sección ($pageLabel)...",
            targetConceptIds = bp.targetConcepts.map { it.id },
            isGapFillSection = bp.isGapFill,
            isSectionLoaded = false,
            loadedTutorId = ""
        )
    }

    private fun buildDistinctAlternateExample(
        conceptName: String,
        excerpt: String,
        pdfTitle: String,
        pagesCsv: String
    ): String {
        val cleanExcerpt = excerpt.replace(Regex("\\s+"), " ").trim()
        val sentences = cleanExcerpt.split(Regex("(?<=[.!?])\\s+"))
            .map { it.trim() }
            .filter { it.length >= 24 }
        return if (sentences.size >= 2) {
            "Visto desde otra frase del documento ($pdfTitle • Pág. $pagesCsv): \"${sentences[1].take(170)}\""
        } else if (conceptName.isNotBlank()) {
            "Piensa en una situación práctica distinta donde apliques \"$conceptName\" basándote únicamente en $pdfTitle (Pág. $pagesCsv): ${cleanExcerpt.take(150)}"
        } else {
            "Relaciona esta idea con lo expuesto en $pdfTitle (Pág. $pagesCsv): ${cleanExcerpt.take(150)}"
        }
    }

    private fun buildLocalSectionStep(
        pdf: PdfDocumentEntity,
        blueprint: GuidedClassSectionBlueprint,
        sourceMaterial: String,
        tutor: AiPersonality,
        profanityIntensity: Int = 3,
        priorKnowledge: PriorKnowledgeLevel = PriorKnowledgeLevel.SKIMMED,
        isFallbackNotice: Boolean = false
    ): GuidedClassStep {
        val pageLabel = if (blueprint.startPage == blueprint.endPage) "Pág. ${blueprint.startPage}" else "Págs. ${blueprint.startPage}–${blueprint.endPage}"
        val fullCitation = "${pdf.title} • $pageLabel"
        val cleanText = sourceMaterial.replace(Regex("\\[PÁGINA \\d+(?:\\s*\\([^)]*\\))?]"), "").replace(Regex("\\s+"), " ").trim()
        val conceptDetails = blueprint.targetConcepts.map { c ->
            GuidedClassConceptDetail(
                conceptId = c.id,
                conceptName = c.conceptName,
                definition = c.sourceExcerpt.ifBlank { cleanText.take(220) },
                whyItMatters = when (priorKnowledge) {
                    PriorKnowledgeLevel.ALREADY_STUDIED -> "Clave para diferenciar casos y evitar errores sutiles en examen."
                    PriorKnowledgeLevel.NOT_READ -> "Base fundamental para comprender el resto de este bloque."
                    PriorKnowledgeLevel.SKIMMED -> "Concepto de importancia ${c.importance.lowercase()} según el mapa del PDF."
                },
                relationToPrevious = "",
                exactData = "",
                pageCitation = "${pdf.title} • Pág. ${c.pagesCsv}"
            )
        }
        val sentences = cleanText.split(Regex("(?<=[.!?])\\s+"))
            .map { it.trim() }
            .filter { it.length >= 24 }

        val mustRemember = conceptDetails.take(4).map { "${it.conceptName} (${it.pageCitation}): ${it.definition.take(130)}" }
            .ifEmpty { sentences.take(4).map { "$fullCitation: ${it.take(140)}" } }

        val targetQuestionCount = priorKnowledge.maxQuestionsPerBlock
        val conceptCheckpoints = blueprint.targetConcepts.take(targetQuestionCount).mapIndexed { idx, c ->
            val qText = when (priorKnowledge) {
                PriorKnowledgeLevel.ALREADY_STUDIED ->
                    "Razonamiento ($fullCitation): si tuvieras que distinguir \"${c.conceptName}\" en un caso práctico, ¿qué característica exacta de la pág. ${c.pagesCsv} usarías?"
                PriorKnowledgeLevel.NOT_READ ->
                    "Pregunta ${idx + 1} (${pdf.title} • Pág. ${c.pagesCsv}): con tus palabras, ¿qué es \"${c.conceptName}\" según lo que acabamos de ver?"
                PriorKnowledgeLevel.SKIMMED ->
                    "Según ${pdf.title} (Pág. ${c.pagesCsv}), ¿qué establece \"${c.conceptName}\"?"
            }
            GuidedClassCheckpointItem(
                question = qText,
                expectedAnswerHint = c.sourceExcerpt,
                conceptNames = listOf(c.conceptName),
                sourceCitation = "${pdf.title} • Pág. ${c.pagesCsv}",
                alternateExample = buildDistinctAlternateExample(c.conceptName, c.sourceExcerpt, pdf.title, c.pagesCsv),
                hintText = when (tutor) {
                    AiPersonality.CALM_MENTOR -> "Pista: fíjate en la idea central de \"${c.conceptName}\" en la pág. ${c.pagesCsv}: empieza por \"${c.sourceExcerpt.split(' ').take(4).joinToString(" ")}...\""
                    AiPersonality.OPTIMISTIC_COACH -> "Truco: asocia \"${c.conceptName}\" con su palabra clave en la pág. ${c.pagesCsv}."
                    AiPersonality.STRICT_DRILL -> "Concéntrese en el dato o definición precisa que exige la pág. ${c.pagesCsv}."
                    AiPersonality.CLINICAL_CASES -> "Pista clínica: identifica el hallazgo principal de \"${c.conceptName}\" en la pág. ${c.pagesCsv}."
                    AiPersonality.COMPETITIVE_COACH -> "Pista rápida: busca la idea exacta de \"${c.conceptName}\" en la pág. ${c.pagesCsv}."
                    AiPersonality.KIND_PSYCHOLOGIST -> "Con calma: revisa la idea central de \"${c.conceptName}\" en la pág. ${c.pagesCsv} y dilo con tus palabras."
                }
            )
        }

        val checkpoints = if (conceptCheckpoints.size >= priorKnowledge.minQuestionsPerBlock) {
            conceptCheckpoints
        } else {
            val extraNeeded = (priorKnowledge.minQuestionsPerBlock - conceptCheckpoints.size).coerceAtLeast(0)
            val fromSentences = sentences
                .drop(1)
                .filter { s -> conceptCheckpoints.none { it.expectedAnswerHint.take(25).equals(s.take(25), ignoreCase = true) } }
                .take(extraNeeded)
                .mapIndexed { idx, sentence ->
                    val otherSentence = sentences.getOrNull((idx + 2) % sentences.size.coerceAtLeast(1)).orEmpty()
                    GuidedClassCheckpointItem(
                        question = when (priorKnowledge) {
                            PriorKnowledgeLevel.ALREADY_STUDIED ->
                                "Aplicación ($fullCitation): ¿qué consecuencia o punto clave plantea esta idea de \"${blueprint.title}\"?"
                            else ->
                                "Según $fullCitation, ¿qué explica este bloque sobre el punto ${conceptCheckpoints.size + idx + 1} de \"${blueprint.title}\"?"
                        },
                        expectedAnswerHint = sentence.take(220),
                        sourceCitation = fullCitation,
                        alternateExample = if (otherSentence.isNotBlank() && otherSentence != sentence) {
                            "Ejemplo adicional de $fullCitation: \"${otherSentence.take(160)}\""
                        } else {
                            "Revisa de nuevo la relación con los demás conceptos de $fullCitation."
                        },
                        hintText = "Pista: identifica la idea principal que empieza con \"${sentence.split(' ').take(3).joinToString(" ")}...\""
                    )
                }
            (conceptCheckpoints + fromSentences).ifEmpty {
                listOf(
                    GuidedClassCheckpointItem(
                        question = "Según $fullCitation, ¿cuál es el punto central de \"${blueprint.title}\"?",
                        expectedAnswerHint = mustRemember.joinToString(" • ").ifBlank { cleanText.take(200) },
                        sourceCitation = fullCitation,
                        hintText = "Resume la idea principal de $pageLabel."
                    )
                )
            }
        }

        val modeTag = if (isFallbackNotice) "(Modo local por cuota o conexión) " else "(Modo local sin cuota) "
        val opening = phraseSelector.openingMessage(tutor, priorKnowledge)
        val lecture = buildString {
            append(modeTag)
            append("${tutor.characterName} — $fullCitation\n")
            if (blueprint.sectionIndex == 0) {
                append(opening).append("\n\n")
            }
            when (priorKnowledge) {
                PriorKnowledgeLevel.NOT_READ ->
                    append("Vamos desde cero y en orden con \"${blueprint.title}\". ")
                PriorKnowledgeLevel.SKIMMED ->
                    append("Revisamos lo esencial y los conceptos más exigentes de \"${blueprint.title}\". ")
                PriorKnowledgeLevel.ALREADY_STUDIED ->
                    append("Omitimos lo elemental: vamos directo al fondo de \"${blueprint.title}\". ")
            }
            if (conceptDetails.isNotEmpty()) {
                conceptDetails.forEach { c ->
                    append("\n• ${c.conceptName} (${c.pageCitation}): ${c.definition}")
                }
            } else if (cleanText.isNotBlank()) {
                append("\n").append(cleanText.take(900))
            }
        }

        return GuidedClassStep(
            index = blueprint.sectionIndex,
            title = blueprint.title,
            keyIdeas = mustRemember.ifEmpty { listOf("Revisión local $fullCitation") },
            boardSummaryNote = "Fuente: $fullCitation",
            diagramType = if (conceptDetails.size >= 2) GuidedClassDiagramType.CONCEPT_CARDS else GuidedClassDiagramType.NONE,
            diagramTitle = "Conceptos de $pageLabel",
            diagramNodes = conceptDetails.take(4).map { GuidedClassDiagramNode(it.conceptName, it.definition.take(100)) },
            sourcePage1Based = blueprint.startPage,
            hasVisualInPdf = VISUAL_CUE_REGEX.containsMatchIn(cleanText),
            toshiroExplanation = lecture,
            checkpointQuestion = checkpoints.first().question,
            expectedAnswerHint = checkpoints.first().expectedAnswerHint,
            startPage1Based = blueprint.startPage,
            endPage1Based = blueprint.endPage,
            sectionObjective = "Dominar los conceptos de $fullCitation según el material guardado.",
            conceptExplanations = conceptDetails,
            mustRemember = mustRemember,
            checkpoints = checkpoints,
            targetConceptIds = blueprint.targetConcepts.map { it.id },
            isGapFillSection = blueprint.isGapFill,
            isSectionLoaded = true,
            loadedTutorId = "${tutor.id}_pk${priorKnowledge.id}"
        )
    }

    suspend fun evaluateClassCheckpointAnswer(
        pdfId: Long,
        topicName: String,
        pdfTitle: String,
        step: GuidedClassStep,
        checkpointQuestion: String,
        expectedAnswerHint: String,
        studentAnswer: String,
        tutor: AiPersonality = AiPersonality.STRICT_DRILL,
        profanityIntensity: Int,
        isOnline: Boolean,
        retryAttempt: Int = 0,
        priorKnowledge: PriorKnowledgeLevel = PriorKnowledgeLevel.SKIMMED,
        questionAlternateExample: String = "",
        questionHintText: String = "",
        sourceCitation: String = "",
        allowMarcoWaterJoke: Boolean = false,
        topicWeakErrorsContext: String = ""
    ): GuidedClassAnswerEvaluation = withContext(Dispatchers.IO) {
        val cleanAnswer = studentAnswer.trim()
        val effectiveLevel = profanityIntensity.coerceIn(1, 3)
        val effectiveCitation = sourceCitation.ifBlank {
            step.boardSummaryNote.removePrefix("Fuente:").trim().ifBlank { "$pdfTitle • Pág. ${step.startPage1Based}" }
        }
        val pdfContext = buildRelevantPdfContext(pdfId, step.sourcePage1Based, cleanAnswer)
        val (cacheKey, contentHash) = aiService.buildCacheKey(
            featureType = "class_checkpoint_v3_r$retryAttempt",
            tutorId = tutor.id,
            profanityIntensity = effectiveLevel,
            promptText = "$checkpointQuestion|$expectedAnswerHint|$cleanAnswer|${priorKnowledge.id}|mj${if (allowMarcoWaterJoke) 1 else 0}|err${topicWeakErrorsContext.hashCode()}",
            contentText = pdfContext
        )
        val cachedJson = runCatching { dao.getCachedAiResponse(cacheKey)?.responseJson }.getOrNull()
        val cachedHasMarcoJoke = tutor == AiPersonality.OPTIMISTIC_COACH && cachedJson != null &&
            (cachedJson.contains("atragant", ignoreCase = true) || cachedJson.contains("cof, cof", ignoreCase = true))
        if (!cachedJson.isNullOrBlank() && (allowMarcoWaterJoke || !cachedHasMarcoJoke)) {
            val cachedEval = runCatching {
                parseCheckpointEvaluationJson(
                    rawJson = cachedJson,
                    step = step,
                    expectedAnswerHint = expectedAnswerHint,
                    tutor = tutor,
                    profanityIntensity = effectiveLevel,
                    retryAttempt = retryAttempt,
                    questionAlternateExample = questionAlternateExample,
                    questionHintText = questionHintText,
                    sourceCitation = effectiveCitation
                )
            }.getOrNull()
            if (cachedEval != null) return@withContext cachedEval
        }

        if (isOnline) {
            val aiEval = runCatching {
                val model = createInteractiveJsonModel(
                    modelName = "gemini-3.5-flash-lite",
                    level = ThinkingLevel.MINIMAL,
                    schema = checkpointEvalSchema,
                    tutor = tutor,
                    profanityIntensity = effectiveLevel,
                    priorKnowledge = priorKnowledge,
                    allowMarcoWaterJoke = allowMarcoWaterJoke
                )
                val retryInstruction = if (retryAttempt >= MAX_QUESTION_RETRIES) {
                    "Este es el fallo tras 2 reintentos: si la respuesta sigue incorrecta o parcial, muestra la respuesta correcta exacta con explicación breve y cita $effectiveCitation."
                } else {
                    "Intento de fallo #${retryAttempt + 1} (máximo 2 reintentos). Si falla o es parcial: NO reveles literalmente la respuesta final si eres Sofi; da una pista clara (`guidingHint`) y OBLIGATORIAMENTE ofrece un `remedialExample` DISTINTO al ejemplo original."
                }
                val prompt = content {
                    text(
                        """
                        Evalúa la respuesta del estudiante a esta pregunta de atención de la clase guiada ($effectiveCitation / "$topicName").
                        Pregunta: $checkpointQuestion
                        Respuesta esperada de referencia: ${expectedAnswerHint.ifBlank { step.expectedAnswerHint }}
                        Respuesta del estudiante: "$cleanAnswer"
                        Instrucción de reintento: $retryInstruction
                        ${if (topicWeakErrorsContext.isNotBlank()) "\n$topicWeakErrorsContext\n" else ""}
                        Ejemplo original ya usado (NO repetir): ${step.clinicalExampleOrAnalogy.take(220)}
                        Contexto exacto del PDF:
                        ${pdfContext.take(10_000)}
                        """.trimIndent()
                    )
                }
                val rawJson = aiService.runSingleCall(
                    model = model,
                    operationName = "Comprobación clase guiada",
                    priority = GeminiRequestPriority.INTERACTIVE,
                    timeoutMs = PRIMARY_CLASS_TIMEOUT_MS
                ) { m ->
                    val sb = StringBuilder()
                    m.generateContentStream(prompt).collect { chunk ->
                        chunk.text?.let { sb.append(it) }
                    }
                    sb.toString()
                }
                if (rawJson.isBlank()) throw IllegalStateException("Evaluación vacía.")
                val parsed = parseCheckpointEvaluationJson(
                    rawJson = rawJson,
                    step = step,
                    expectedAnswerHint = expectedAnswerHint,
                    tutor = tutor,
                    profanityIntensity = effectiveLevel,
                    retryAttempt = retryAttempt,
                    questionAlternateExample = questionAlternateExample,
                    questionHintText = questionHintText,
                    sourceCitation = effectiveCitation
                )
                dao.upsertAiResponseCache(
                    AiResponseCacheEntity(
                        cacheKey = cacheKey,
                        featureType = "class_checkpoint_v3_r$retryAttempt",
                        tutorId = tutor.id,
                        profanityIntensity = effectiveLevel,
                        contentHash = contentHash,
                        responseJson = rawJson.trim()
                    )
                )
                parsed
            }.getOrNull()
            if (aiEval != null) return@withContext aiEval
        }

        evaluateCheckpointLocally(
            step = step,
            expectedAnswerHint = expectedAnswerHint,
            studentAnswer = cleanAnswer,
            pdfContext = pdfContext,
            tutor = tutor,
            profanityIntensity = effectiveLevel,
            retryAttempt = retryAttempt,
            questionAlternateExample = questionAlternateExample,
            questionHintText = questionHintText,
            sourceCitation = effectiveCitation,
            noticeBanner = "${tutor.characterName} evaluó tu respuesta localmente con el contenido de tu PDF (sin consumo de cuota)."
        )
    }

    /**
     * Builds the closing summary of 4–5 key points and 3 final questions over the whole class.
     * Uses at most 1 Gemini call online; falls back cleanly to local PDF/step content with zero invention.
     */
    suspend fun generateClosingSummaryAndFinalQuestions(
        plan: GuidedClassPlan,
        tutor: AiPersonality,
        profanityIntensity: Int,
        priorKnowledge: PriorKnowledgeLevel,
        isOnline: Boolean
    ): ClosingClassSummary = withContext(Dispatchers.IO) {
        val loadedSteps = plan.steps.filter { it.isSectionLoaded }
        val localSummary = buildLocalClosingSummary(plan, loadedSteps, tutor)
        if (!isOnline || loadedSteps.isEmpty()) return@withContext localSummary

        val effectiveLevel = profanityIntensity.coerceIn(1, 3)
        val digest = loadedSteps.joinToString("\n") { s ->
            val cite = s.boardSummaryNote.removePrefix("Fuente:").trim().ifBlank { "${plan.pdfTitle} • Págs. ${s.startPage1Based}–${s.endPage1Based}" }
            val points = s.mustRemember.take(3).joinToString("; ").ifBlank { s.keyIdeas.take(2).joinToString("; ") }
            "[$cite] ${s.title}: $points"
        }.take(12_000)

        val (cacheKey, contentHash) = aiService.buildCacheKey(
            featureType = "class_closing_v3",
            tutorId = tutor.id,
            profanityIntensity = effectiveLevel,
            promptText = "${plan.pdfId}|${priorKnowledge.id}|${loadedSteps.size}",
            contentText = digest
        )
        val cachedJson = runCatching { dao.getCachedAiResponse(cacheKey)?.responseJson }.getOrNull()
        if (!cachedJson.isNullOrBlank()) {
            val cached = runCatching { parseClosingSummaryJson(cachedJson, plan, localSummary) }.getOrNull()
            if (cached != null) return@withContext cached
        }

        val aiClosing = runCatching {
            val model = createInteractiveJsonModel(
                modelName = "gemini-3.5-flash-lite",
                level = ThinkingLevel.MINIMAL,
                schema = closingSummarySchema,
                tutor = tutor,
                profanityIntensity = effectiveLevel,
                priorKnowledge = priorKnowledge
            )
            val prompt = content {
                text(
                    """
                    Cierre de la clase guiada "${plan.pdfTitle}" (Tema: "${plan.topicName}").
                    Entrega:
                    1. `summaryPoints`: entre 4 y 5 puntos clave que resuman toda la clase, cada uno citando documento y página.
                    2. `finalQuestions`: EXACTAMENTE 3 preguntas finales integradoras que abarquen toda la clase (basadas SOLO en estos bloques), con `q`, `ans`, `cite` (documento y página), `altEx` (otro ejemplo distinto para re-explicar si falla) y `hint` (pista breve).
                    NO inventes nada fuera del material:

                    $digest
                    """.trimIndent()
                )
            }
            val rawJson = aiService.runSingleCall(
                model = model,
                operationName = "Cierre y preguntas finales",
                priority = GeminiRequestPriority.INTERACTIVE,
                timeoutMs = PRIMARY_CLASS_TIMEOUT_MS
            ) { m ->
                val sb = StringBuilder()
                m.generateContentStream(prompt).collect { chunk ->
                    chunk.text?.let { sb.append(it) }
                }
                sb.toString()
            }
            if (rawJson.isBlank()) throw IllegalStateException("Cierre vacío.")
            val parsed = parseClosingSummaryJson(rawJson, plan, localSummary)
            dao.upsertAiResponseCache(
                AiResponseCacheEntity(
                    cacheKey = cacheKey,
                    featureType = "class_closing_v3",
                    tutorId = tutor.id,
                    profanityIntensity = effectiveLevel,
                    contentHash = contentHash,
                    responseJson = rawJson.trim()
                )
            )
            parsed
        }.getOrNull()

        aiClosing ?: localSummary
    }

    private fun parseClosingSummaryJson(
        rawJson: String,
        plan: GuidedClassPlan,
        fallback: ClosingClassSummary
    ): ClosingClassSummary {
        val obj = tryRepairTruncatedJson(rawJson, expectStepsArray = false)
            ?: throw org.json.JSONException("JSON de cierre inválido.")
        val ptsArr = obj.optJSONArray("summaryPoints") ?: JSONArray()
        val pts = (0 until ptsArr.length())
            .mapNotNull { ptsArr.optString(it).trim().takeIf(String::isNotEmpty) }
            .take(5)
        val qsArr = obj.optJSONArray("finalQuestions") ?: JSONArray()
        val qs = buildList {
            for (i in 0 until qsArr.length()) {
                val qObj = qsArr.optJSONObject(i) ?: continue
                val q = qObj.optString("q").trim()
                val ans = qObj.optString("ans").trim()
                if (q.isBlank()) continue
                add(
                    GuidedClassCheckpointItem(
                        question = q,
                        expectedAnswerHint = ans.ifBlank { fallback.summaryPoints.getOrNull(i).orEmpty() },
                        sourceCitation = qObj.optString("cite").trim().ifBlank { "${plan.pdfTitle} • Págs. 1–${plan.totalPages}" },
                        alternateExample = qObj.optString("altEx").trim(),
                        hintText = qObj.optString("hint").trim()
                    )
                )
            }
        }.take(3)

        val finalPts = if (pts.size >= 4) pts else (pts + fallback.summaryPoints).distinct().take(5)
        val finalQs = if (qs.size == 3) qs else (qs + fallback.finalQuestions).take(3)
        return ClosingClassSummary(
            summaryPoints = finalPts,
            finalQuestions = finalQs,
            generatedWithAi = true
        )
    }

    private fun buildLocalClosingSummary(
        plan: GuidedClassPlan,
        loadedSteps: List<GuidedClassStep>,
        tutor: AiPersonality
    ): ClosingClassSummary {
        val stepsToUse = loadedSteps.ifEmpty { plan.steps }
        val summaryPoints = buildList {
            stepsToUse.forEach { step ->
                val cite = step.boardSummaryNote.removePrefix("Fuente:").trim()
                    .ifBlank { "${plan.pdfTitle} • Págs. ${step.startPage1Based}–${step.endPage1Based}" }
                val point = step.mustRemember.firstOrNull()
                    ?: step.keyIdeas.firstOrNull()
                    ?: step.title
                add("$point ($cite)")
            }
        }.distinct().take(5).let { list ->
            if (list.size >= 4) list
            else {
                val extras = stepsToUse.flatMap { s ->
                    val cite = s.boardSummaryNote.removePrefix("Fuente:").trim()
                        .ifBlank { "${plan.pdfTitle} • Págs. ${s.startPage1Based}–${s.endPage1Based}" }
                    s.mustRemember.drop(1).map { "$it ($cite)" }
                }
                (list + extras).distinct().take(5)
            }
        }.ifEmpty {
            listOf(
                "Se revisaron ${plan.steps.size} bloques de \"${plan.pdfTitle}\" (${plan.totalPages} págs.).",
                "Todos los conceptos clave quedaron referenciados a su página exacta.",
                "Los puntos con error se programaron para repaso espaciado.",
                "Revisa las preguntas finales para reforzar la comprensión global."
            )
        }

        val allCheckpoints = stepsToUse.flatMap { step ->
            val cite = step.boardSummaryNote.removePrefix("Fuente:").trim()
                .ifBlank { "${plan.pdfTitle} • Págs. ${step.startPage1Based}–${step.endPage1Based}" }
            step.effectiveCheckpoints().map { cp ->
                if (cp.sourceCitation.isBlank()) cp.copy(sourceCitation = cite) else cp
            }
        }
        val spreadFinalQs = if (allCheckpoints.size >= 3) {
            listOf(
                allCheckpoints.first(),
                allCheckpoints[allCheckpoints.size / 2],
                allCheckpoints.last()
            ).distinctBy { it.question }.toMutableList().apply {
                if (size < 3) {
                    allCheckpoints.forEach { if (size < 3 && none { q -> q.question == it.question }) add(it) }
                }
            }.take(3)
        } else {
            val synthesized = (allCheckpoints.size until 3).map { idx ->
                val step = stepsToUse[idx % stepsToUse.size.coerceAtLeast(1)]
                val cite = step.boardSummaryNote.removePrefix("Fuente:").trim()
                    .ifBlank { "${plan.pdfTitle} • Págs. ${step.startPage1Based}–${step.endPage1Based}" }
                GuidedClassCheckpointItem(
                    question = "Pregunta final ${idx + 1}: según $cite, ¿qué idea clave rescatas de \"${step.title}\"?",
                    expectedAnswerHint = step.mustRemember.firstOrNull() ?: step.keyIdeas.firstOrNull().orEmpty(),
                    sourceCitation = cite,
                    alternateExample = step.clinicalExampleOrAnalogy.ifBlank { "Repasa los conceptos de $cite." },
                    hintText = if (tutor == AiPersonality.CALM_MENTOR) {
                        "Pista: recuerda el objetivo principal de \"${step.title}\"."
                    } else {
                        "Concéntrate en la idea central vista en $cite."
                    }
                )
            }
            (allCheckpoints + synthesized).take(3)
        }

        return ClosingClassSummary(
            summaryPoints = summaryPoints,
            finalQuestions = spreadFinalQs,
            generatedWithAi = false
        )
    }

    suspend fun answerStudentClassQuestion(
        pdfId: Long,
        topicName: String,
        pdfTitle: String,
        currentStep: GuidedClassStep,
        studentQuestion: String,
        tutor: AiPersonality = AiPersonality.STRICT_DRILL,
        profanityIntensity: Int,
        isOnline: Boolean,
        allowMarcoWaterJoke: Boolean = false
    ): GuidedClassStudentQuestionReply = withContext(Dispatchers.IO) {
        val cleanQuestion = studentQuestion.trim()
        val effectiveLevel = profanityIntensity.coerceIn(1, 3)
        val pdfContext = buildRelevantPdfContext(pdfId, currentStep.sourcePage1Based, cleanQuestion)
        val (cacheKey, contentHash) = aiService.buildCacheKey(
            featureType = "class_question_v3",
            tutorId = tutor.id,
            profanityIntensity = effectiveLevel,
            promptText = "${currentStep.title}|$cleanQuestion|mj${if (allowMarcoWaterJoke) 1 else 0}",
            contentText = pdfContext
        )
        val cachedJson = runCatching { dao.getCachedAiResponse(cacheKey)?.responseJson }.getOrNull()
        val cachedHasMarcoJoke = tutor == AiPersonality.OPTIMISTIC_COACH && cachedJson != null &&
            (cachedJson.contains("atragant", ignoreCase = true) || cachedJson.contains("cof, cof", ignoreCase = true))
        if (!cachedJson.isNullOrBlank() && (allowMarcoWaterJoke || !cachedHasMarcoJoke)) {
            val cachedReply = runCatching { parseStudentQuestionReplyJson(cachedJson) }.getOrNull()
            if (cachedReply != null) return@withContext cachedReply
        }

        if (isOnline) {
            val aiReply = runCatching {
                val model = createInteractiveJsonModel(
                    modelName = "gemini-3.5-flash-lite",
                    level = ThinkingLevel.MINIMAL,
                    schema = studentQuestionSchema,
                    tutor = tutor,
                    profanityIntensity = effectiveLevel,
                    allowMarcoWaterJoke = allowMarcoWaterJoke
                )
                val prompt = content {
                    text(
                        """
                        Responde la duda del estudiante durante la clase guiada ("$pdfTitle" / "$topicName", sección "${currentStep.title}").
                        Duda: "$cleanQuestion"
                        Fragmentos exactos del PDF:
                        ${pdfContext.take(10_000)}
                        """.trimIndent()
                    )
                }
                val rawJson = aiService.runSingleCall(
                    model = model,
                    operationName = "Duda clase guiada",
                    priority = GeminiRequestPriority.INTERACTIVE,
                    timeoutMs = PRIMARY_CLASS_TIMEOUT_MS
                ) { m ->
                    val sb = StringBuilder()
                    m.generateContentStream(prompt).collect { chunk ->
                        chunk.text?.let { sb.append(it) }
                    }
                    sb.toString()
                }
                if (rawJson.isBlank()) throw IllegalStateException("Respuesta vacía.")
                val parsed = parseStudentQuestionReplyJson(rawJson)
                dao.upsertAiResponseCache(
                    AiResponseCacheEntity(
                        cacheKey = cacheKey,
                        featureType = "class_question_v3",
                        tutorId = tutor.id,
                        profanityIntensity = effectiveLevel,
                        contentHash = contentHash,
                        responseJson = rawJson.trim()
                    )
                )
                parsed
            }.getOrNull()
            if (aiReply != null) return@withContext aiReply
        }

        answerQuestionLocally(
            currentStep = currentStep,
            studentQuestion = cleanQuestion,
            pdfContext = pdfContext,
            tutor = tutor,
            profanityIntensity = effectiveLevel,
            noticeBanner = "${tutor.characterName} respondió tu duda usando los fragmentos locales de tu PDF (sin consumo de cuota)."
        )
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
            val prompt = content {
                part(InlineDataPart(wavBytes, "audio/wav"))
                text("Transcribe literalmente en español lo que dijo el estudiante en este audio. Devuelve únicamente la transcripción exacta, sin comentarios ni comillas.")
            }
            val transcript = aiService.runSingleCall(
                model = primary,
                operationName = "Transcripción audio clase",
                priority = GeminiRequestPriority.INTERACTIVE,
                timeoutMs = PRIMARY_CLASS_TIMEOUT_MS
            ) { m ->
                val sb = StringBuilder()
                m.generateContentStream(prompt).collect { chunk ->
                    chunk.text?.let { sb.append(it) }
                }
                sb.toString()
            }.trim()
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
        val fallback = if (dbChunks.any { it.contentText.isNotBlank() || it.aiSummary.isNotBlank() }) {
            emptyList()
        } else if (pdf != null) {
            extractFallbackChunksFromDisk(pdf)
        } else {
            emptyList()
        }
        return contextRetriever.retrieveForPdf(
            pdfId = pdfId,
            queryText = queryText,
            preferredPage = preferredPage,
            maxChars = 14_000,
            maxChunks = 10,
            fallbackChunks = fallback
        ).formattedContext
    }

    private fun parseCheckpointEvaluationJson(
        rawJson: String,
        step: GuidedClassStep,
        expectedAnswerHint: String,
        tutor: AiPersonality,
        profanityIntensity: Int,
        retryAttempt: Int,
        questionAlternateExample: String,
        questionHintText: String,
        sourceCitation: String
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

        val isCorrect = verdict == ClassAnswerVerdict.CORRECT
        val isMaxRetriesReveal = !isCorrect && retryAttempt >= MAX_QUESTION_RETRIES

        val fallbackFeedback = if (isCorrect) {
            phraseSelector.correctReaction(tutor)
        } else {
            phraseSelector.wrongReaction(tutor, retryAttempt, isMaxRetriesReveal, profanityIntensity)
        }

        val parsedAltEx = obj.optString("remedialExample").trim()
            .ifBlank { questionAlternateExample }
            .ifBlank { step.mustRemember.getOrNull(retryAttempt % step.mustRemember.size.coerceAtLeast(1)).orEmpty() }
        val parsedHint = obj.optString("guidingHint").trim()
            .ifBlank { questionHintText }
            .ifBlank { "Revisa el concepto central en $sourceCitation." }
        val modelAnswer = expectedAnswerHint.ifBlank { step.expectedAnswerHint.ifBlank { step.keyIdeas.firstOrNull().orEmpty() } }

        return GuidedClassAnswerEvaluation(
            verdict = verdict,
            spokenFeedback = obj.optString("spokenFeedback").trim().ifBlank { fallbackFeedback },
            boardCorrectionTitle = obj.optString("boardCorrectionTitle").trim()
                .ifBlank { if (isCorrect) "" else if (isMaxRetriesReveal) "Respuesta correcta ($sourceCitation)" else "Otro ejemplo ($sourceCitation)" },
            boardCorrectionSummary = obj.optString("boardCorrectionSummary").trim()
                .ifBlank {
                    when {
                        isCorrect -> ""
                        isMaxRetriesReveal -> modelAnswer
                        else -> "Vuelve a pensarlo usando el ejemplo distinto y la pista de abajo."
                    }
                },
            remedialExample = if (isCorrect) "" else parsedAltEx,
            remedialDiagramType = diagType,
            remedialDiagramTitle = obj.optString("remedialDiagramTitle").trim().ifBlank { "Esquema de refuerzo" },
            remedialDiagramNodes = nodes,
            remedialTableRows = rows,
            usedOfflineFallback = false,
            alternateExample = if (isCorrect) "" else parsedAltEx,
            hintText = if (isCorrect || isMaxRetriesReveal) "" else parsedHint,
            revealedAnswerText = if (isMaxRetriesReveal) modelAnswer else "",
            isMaxRetriesReveal = isMaxRetriesReveal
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
        expectedAnswerHint: String,
        studentAnswer: String,
        pdfContext: String,
        tutor: AiPersonality = AiPersonality.STRICT_DRILL,
        profanityIntensity: Int = 3,
        retryAttempt: Int = 0,
        questionAlternateExample: String = "",
        questionHintText: String = "",
        sourceCitation: String = "",
        noticeBanner: String
    ): GuidedClassAnswerEvaluation {
        val hint = expectedAnswerHint.ifBlank { step.expectedAnswerHint }
        val reference = (hint + " " + step.keyIdeas.joinToString(" ") + " " + step.formulasOrRules.joinToString(" ")).trim()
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

        val summary = hint.ifBlank {
            step.keyIdeas.take(2).joinToString(" • ").ifBlank { pdfContext.take(220) }
        }
        val nodes = step.keyIdeas.take(3).mapIndexed { i, idea ->
            GuidedClassDiagramNode("Clave ${i + 1}", idea.take(90))
        }
        val isCorrect = verdict == ClassAnswerVerdict.CORRECT
        val isMaxRetriesReveal = !isCorrect && retryAttempt >= MAX_QUESTION_RETRIES
        val altExample = questionAlternateExample.ifBlank {
            val candidates = (step.mustRemember + step.keyIdeas).filter { it.isNotBlank() && it != step.clinicalExampleOrAnalogy }
            candidates.getOrNull((retryAttempt + 1) % candidates.size.coerceAtLeast(1))
                ?: "Revisa el ejemplo y las notas en $sourceCitation."
        }
        val guidingHint = questionHintText.ifBlank {
            val firstWords = summary.split(Regex("\\s+")).take(4).joinToString(" ")
            when (tutor) {
                AiPersonality.CALM_MENTOR -> "Pista: recuerda que en $sourceCitation esta idea comienza relacionándose con \"$firstWords...\""
                AiPersonality.OPTIMISTIC_COACH -> "Truco: ubica la palabra clave en $sourceCitation cerca de \"$firstWords...\""
                AiPersonality.STRICT_DRILL -> "Relea $sourceCitation con atención; la respuesta gira en torno a la idea principal del bloque."
                AiPersonality.CLINICAL_CASES -> "Pista clínica: en $sourceCitation el caso se apoya en \"$firstWords...\""
                AiPersonality.COMPETITIVE_COACH -> "Pista exprés: revisa en $sourceCitation la frase que inicia con \"$firstWords...\""
                AiPersonality.KIND_PSYCHOLOGIST -> "Tómate un respiro: en $sourceCitation puedes orientarte con \"$firstWords...\""
            }
        }

        return when (verdict) {
            ClassAnswerVerdict.CORRECT -> GuidedClassAnswerEvaluation(
                verdict = ClassAnswerVerdict.CORRECT,
                spokenFeedback = phraseSelector.correctReaction(tutor),
                usedOfflineFallback = true,
                noticeBanner = noticeBanner
            )
            ClassAnswerVerdict.PARTIAL, ClassAnswerVerdict.INCORRECT -> GuidedClassAnswerEvaluation(
                verdict = verdict,
                spokenFeedback = phraseSelector.wrongReaction(tutor, retryAttempt, isMaxRetriesReveal, profanityIntensity),
                boardCorrectionTitle = if (isMaxRetriesReveal) {
                    "Respuesta correcta ($sourceCitation)"
                } else {
                    "Reintento ${retryAttempt + 1} de $MAX_QUESTION_RETRIES • ${step.title}"
                },
                boardCorrectionSummary = if (isMaxRetriesReveal) {
                    summary
                } else {
                    "Observa este ejemplo distinto basado en $sourceCitation e intenta responder de nuevo."
                },
                remedialExample = altExample,
                remedialDiagramType = if (nodes.size >= 2) GuidedClassDiagramType.FLOW_STEPS else GuidedClassDiagramType.NONE,
                remedialDiagramTitle = "Síntesis según tu PDF",
                remedialDiagramNodes = nodes,
                usedOfflineFallback = true,
                noticeBanner = noticeBanner,
                alternateExample = altExample,
                hintText = if (isMaxRetriesReveal) "" else guidingHint,
                revealedAnswerText = if (isMaxRetriesReveal) summary else "",
                isMaxRetriesReveal = isMaxRetriesReveal
            )
        }
    }

    private fun answerQuestionLocally(
        currentStep: GuidedClassStep,
        studentQuestion: String,
        pdfContext: String,
        tutor: AiPersonality = AiPersonality.STRICT_DRILL,
        profanityIntensity: Int = 3,
        noticeBanner: String
    ): GuidedClassStudentQuestionReply {
        val effectiveLevel = profanityIntensity.coerceIn(1, 3)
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
            val lead = when (tutor) {
                AiPersonality.STRICT_DRILL -> when (effectiveLevel) {
                    3 -> "Deja de dar vueltas y lee lo que SÍ está en tu PDF: "
                    2 -> "Sin rodeos, esto es lo que marca tu PDF: "
                    else -> "Atiende exactamente a lo que dice tu PDF sobre tu duda: "
                }
                AiPersonality.CALM_MENTOR -> "Esto es lo que encontré directamente en tu PDF sobre tu duda: "
                AiPersonality.OPTIMISTIC_COACH -> "Buena pregunta, esto es lo que señala tu PDF: "
                AiPersonality.CLINICAL_CASES -> "Para orientar el caso clínico, esto dice tu PDF: "
                AiPersonality.COMPETITIVE_COACH -> "Dato directo al marcador según tu PDF: "
                AiPersonality.KIND_PSYCHOLOGIST -> "Vamos paso a paso; esto es lo que muestra tu PDF: "
            }
            lead + matched.joinToString(" ")
        } else {
            when (tutor) {
                AiPersonality.STRICT_DRILL -> when (effectiveLevel) {
                    3 -> "No mames, ese detalle ni siquiera aparece en los fragmentos cargados del PDF para \"${currentStep.title}\". No invento datos."
                    2 -> "Ese punto no aparece en los fragmentos guardados para \"${currentStep.title}\". Revisa tus apuntes sin inventar."
                    else -> "No encontré ese detalle exacto en los fragmentos cargados del PDF para \"${currentStep.title}\"."
                }
                else -> "No encontré ese detalle exacto en los fragmentos cargados del PDF para \"${currentStep.title}\"."
            }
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

    companion object {
        private val VISUAL_CUE_REGEX = Regex(
            "\\b(figura|fig\\.|tabla|cuadro|diagrama|esquema|gr[áa]fic[oa]|ilustraci[óo]n|imagen|f[óo]rmula|ecuaci[óo]n|mapa)\\b",
            RegexOption.IGNORE_CASE
        )

        internal fun buildContentFingerprint(
            pdf: PdfDocumentEntity,
            chunks: List<PdfChunkEntity>,
            concepts: List<ConceptEntity>
        ): String {
            return "v2_${pdf.id}_${pdf.rangeStartPage}_${pdf.rangeEndPage}_${pdf.lastUpdatedAt}_${chunks.size}_c${concepts.size}"
        }

        /**
         * Plans 100% of the PDF into 5-page blocks (max 8 concepts per block) ordered from page 1..N.
         */
        internal fun buildSectionBlueprints(
            pdf: PdfDocumentEntity,
            concepts: List<ConceptEntity>,
            chunks: List<PdfChunkEntity>
        ): List<GuidedClassSectionBlueprint> {
            val maxP = pdf.pageCount.coerceAtLeast(1)
            val startP = pdf.rangeStartPage.coerceIn(1, maxP)
            val endP = pdf.rangeEndPage.coerceIn(startP, maxP)

            if (concepts.isEmpty()) {
                // Explicit retriever fallback: 5-page blocks from startP..endP
                val out = mutableListOf<GuidedClassSectionBlueprint>()
                var p = startP
                var idx = 0
                while (p <= endP) {
                    val bEnd = (p + (MAX_PAGES_PER_SECTION - 1)).coerceAtMost(endP)
                    val matchingChunk = chunks.firstOrNull { it.startPage <= bEnd && it.endPage >= p }
                    val title = matchingChunk?.chapterTitle?.takeIf { it.isNotBlank() }
                        ?: if (p == bEnd) "Página $p" else "Páginas $p–$bEnd"
                    out.add(
                        GuidedClassSectionBlueprint(
                            sectionIndex = idx++,
                            startPage = p,
                            endPage = bEnd,
                            title = title,
                            targetConcepts = emptyList()
                        )
                    )
                    p = bEnd + 1
                }
                return out
            }

            val sortedConcepts = concepts.sortedWith(
                compareBy<ConceptEntity> { it.startPage }.thenBy { it.endPage }.thenBy { it.id }
            )
            val out = mutableListOf<GuidedClassSectionBlueprint>()
            var idx = 0
            var i = 0

            while (i < sortedConcepts.size) {
                val first = sortedConcepts[i]
                val group = mutableListOf(first)
                var minPage = first.startPage.coerceIn(startP, endP)
                var maxPage = first.endPage.coerceIn(minPage, endP)

                while (i + 1 < sortedConcepts.size && group.size < MAX_CONCEPTS_PER_SECTION) {
                    val next = sortedConcepts[i + 1]
                    val nextMin = minOf(minPage, next.startPage.coerceIn(startP, endP))
                    val nextMax = maxOf(maxPage, next.endPage.coerceIn(startP, endP))
                    if ((nextMax - nextMin + 1) <= MAX_PAGES_PER_SECTION) {
                        group.add(next)
                        minPage = nextMin
                        maxPage = nextMax
                        i++
                    } else {
                        break
                    }
                }

                val leadName = group.first().conceptName
                val extraCount = group.size - 1
                val pageTag = if (minPage == maxPage) "Pág. $minPage" else "Págs. $minPage–$maxPage"
                val sectionTitle = if (extraCount > 0) {
                    "$leadName (+$extraCount) • $pageTag"
                } else {
                    "$leadName • $pageTag"
                }

                out.add(
                    GuidedClassSectionBlueprint(
                        sectionIndex = idx++,
                        startPage = minPage,
                        endPage = maxPage,
                        title = sectionTitle,
                        targetConcepts = group.toList()
                    )
                )
                i++
            }
            return out
        }

        internal fun matchTargetConcept(
            explainedName: String,
            targets: List<ConceptEntity>
        ): ConceptEntity? {
            if (explainedName.isBlank() || targets.isEmpty()) return null
            val normExplained = PdfContextRetriever.normalizeSpanish(explainedName).trim()
            targets.firstOrNull {
                val normT = PdfContextRetriever.normalizeSpanish(it.conceptName).trim()
                normT == normExplained || normT in normExplained || normExplained in normT
            }?.let { return it }

            val words = PdfContextRetriever.extractKeywords(explainedName)
            if (words.isEmpty()) return null
            return targets
                .map { t -> t to words.count { it in PdfContextRetriever.normalizeSpanish(t.conceptName) } }
                .filter { it.second >= 2 }
                .maxByOrNull { it.second }
                ?.first
        }

        /**
         * Local-only check (no AI): matches explained concepts against section targets so genuine omissions are detected.
         */
        internal fun computeSectionCoveredConceptIds(
            step: GuidedClassStep,
            sectionTargets: List<ConceptEntity>
        ): Set<Long> {
            if (sectionTargets.isEmpty()) return emptySet()
            val explainedIds = step.conceptExplanations.mapNotNull { detail ->
                if (detail.conceptId > 0L) detail.conceptId
                else matchTargetConcept(detail.conceptName, sectionTargets)?.id
            }.toMutableSet()

            // Also check if target concept names explicitly appear inside lecture/keyIdeas
            val fullBody = PdfContextRetriever.normalizeSpanish(
                step.toshiroExplanation + " " + step.keyIdeas.joinToString(" ")
            )
            sectionTargets.forEach { target ->
                val normTarget = PdfContextRetriever.normalizeSpanish(target.conceptName).trim()
                if (normTarget.length >= 4 && normTarget in fullBody) {
                    explainedIds.add(target.id)
                }
            }
            return explainedIds
        }

        /**
         * Local-only check (no AI): finds any concepts from the PDF concept_map missing from [coveredConceptIds].
         */
        internal fun findMissingConceptsLocally(
            allPdfConcepts: List<ConceptEntity>,
            coveredConceptIds: Set<Long>
        ): List<ConceptEntity> = allPdfConcepts.filter { it.id !in coveredConceptIds }

        internal fun tryRepairTruncatedJson(
            rawJson: String,
            expectStepsArray: Boolean = true
        ): JSONObject? = TruncatedJsonRepair.repairAndParseObject(
            rawJson = rawJson,
            requiredArrayKey = if (expectStepsArray) "steps" else null,
            itemValidator = { item ->
                if (!expectStepsArray) {
                    true
                } else {
                    item.optString("title").isNotBlank() &&
                        (item.optString("explanation").isNotBlank() || item.optString("toshiroExplanation").isNotBlank())
                }
            }
        )
    }
}
