package com.example.ui.guidedclass

import android.content.Context
import android.graphics.Bitmap
import com.example.data.ai.DailyQuotaExhaustedException
import com.example.data.ai.GeminiRateLimiterQueue
import com.example.data.ai.GeminiRequestPriority
import com.example.data.ai.SenseiAiService
import com.example.data.ai.configureAppCheck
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
private const val MAX_CONCEPTS_PER_SECTION = 5
private const val MAX_PAGES_PER_SECTION = 3

class GuidedClassGenerator(
    private val appContext: Context,
    private val dao: SenseiDao,
    private val pdfVault: PdfVaultManager,
    private val aiService: SenseiAiService,
    private val progressStore: GuidedClassProgressStore,
    private val contextRetriever: PdfContextRetriever = PdfContextRetriever(dao)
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
                            "q" to Schema.string("Pregunta de comprobación exigente basada solo en esta sección"),
                            "ans" to Schema.string("Respuesta modelo exacta según el PDF"),
                            "cNames" to Schema.array(Schema.string(), "Conceptos evaluados por esta pregunta")
                        )
                    ),
                    description = "Entre 2 y 3 preguntas de comprobación al cierre de la sección"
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
                    "Progresión didáctica obligatoria: explica de forma completa y profunda de lo simple a lo complejo, con definiciones exactas, " +
                    "por qué importa cada concepto, su relación con lo anterior, cifras literales, error común y ejemplos clínicos del PDF."
            )
            if (isLecturePlan) {
                append(
                    " Estás impartiendo una sección puntual de 1 a 3 páginas para preparación de examen: NO resumas superficialmente ni omitas conceptos asignados; " +
                        "cubre cada concepto asignado dentro de `concepts` y redacta `lecture` como una clase magistral clara, completa y comprensible."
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

    private fun createSectionModel(
        modelName: String,
        level: ThinkingLevel,
        tutor: AiPersonality,
        profanityIntensity: Int
    ): GenerativeModel {
        ensureFirebaseReady()
        val sysInstruction = buildTwoLayerTutorInstruction(
            tutor = tutor,
            profanityIntensity = profanityIntensity,
            surfaceLabel = "clase guiada en pizarrón con cobertura total",
            isLecturePlan = true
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

    /**
     * Builds the ordered section outline covering 100% of concept_map (or 1-3 page fallback windows)
     * without spending any API quota. Hydrates any sections already cached for [tutor].
     */
    suspend fun prepareClassPlanOutline(
        topicId: Long,
        topicName: String,
        pdf: PdfDocumentEntity,
        tutor: AiPersonality,
        allowRetrieverFallbackWithoutMap: Boolean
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
            val cachedByKey = dao.getCachedGuidedClassSectionsForTutor(pdf.id, tutor.id)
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
                        loadedTutorId = tutor.id
                    )
                } else {
                    buildUnloadedPlaceholderStep(bp, pdf, tutor)
                }
            }

            val warningBanner = if (!usedConceptMap) {
                "Modo respaldo sin mapa de conceptos: usando ventanas de 1–3 páginas con PdfContextRetriever. Genera el mapa en Biblioteca para cobertura garantizada por concepto."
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
                    generatedWithAi = placeholderOrCachedSteps.any { it.isSectionLoaded && it.loadedTutorId == tutor.id },
                    warningBanner = warningBanner,
                    instructor = tutor,
                    blueprints = blueprints,
                    totalConceptCount = pdfConcepts.size,
                    usedConceptMap = usedConceptMap,
                    contentFingerprint = fingerprint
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
        fingerprint: String
    ): Boolean = withContext(Dispatchers.IO) {
        if (fingerprint.isBlank()) return@withContext false
        dao.getCachedGuidedClassSection(
            pdfId = pdfId,
            sectionIndex = sectionIndex,
            tutorId = tutor.id,
            startPage = startPage,
            endPage = endPage,
            fingerprint = fingerprint
        ) != null
    }

    /**
     * Loads a section from cache (0 quota) or generates ONLY this single section via Bloque 0 queue.
     */
    suspend fun loadOrGenerateSection(
        plan: GuidedClassPlan,
        blueprint: GuidedClassSectionBlueprint,
        tutor: AiPersonality,
        profanityIntensity: Int,
        isOnline: Boolean,
        priority: GeminiRequestPriority,
        previousConceptNames: List<String> = emptyList(),
        forceRegenerate: Boolean = false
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

            if (!forceRegenerate) {
                val cached = dao.getCachedGuidedClassSection(
                    pdfId = pdf.id,
                    sectionIndex = blueprint.sectionIndex,
                    tutorId = tutor.id,
                    startPage = blueprint.startPage,
                    endPage = blueprint.endPage,
                    fingerprint = fingerprint
                )
                if (cached != null) {
                    val step = GuidedClassProgressStore.deserializeStep(cached.sectionJson, blueprint.sectionIndex)
                    if (step != null) {
                        return@withContext Result.success(
                            step.copy(
                                index = blueprint.sectionIndex,
                                startPage1Based = blueprint.startPage,
                                endPage1Based = blueprint.endPage,
                                targetConceptIds = blueprint.targetConcepts.map { it.id },
                                isGapFillSection = blueprint.isGapFill,
                                isSectionLoaded = true,
                                loadedTutorId = tutor.id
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

            if (!isOnline) {
                val localStep = buildLocalSectionStep(
                    pdf = pdf,
                    blueprint = blueprint,
                    sourceMaterial = sourceMaterial,
                    tutor = tutor
                )
                return@withContext Result.success(localStep)
            }

            val sectionBitmaps = if (sourceMaterial.length < 120) {
                renderSectionPages(pdf, blueprint.startPage, blueprint.endPage)
            } else {
                emptyList()
            }

            if (sourceMaterial.isBlank() && sectionBitmaps.isEmpty() && blueprint.targetConcepts.isEmpty()) {
                val localEmpty = buildLocalSectionStep(pdf, blueprint, "", tutor)
                return@withContext Result.success(localEmpty)
            }

            val conceptsRoster = if (blueprint.targetConcepts.isNotEmpty()) {
                blueprint.targetConcepts.joinToString("\n") { c ->
                    "- ${c.conceptName} [${c.conceptType}, págs. ${c.pagesCsv}, imp. ${c.importance}]: \"${c.sourceExcerpt}\""
                }
            } else {
                "(Sin mapa previo; cubre TODOS los conceptos presentes en estas páginas ${blueprint.startPage}–${blueprint.endPage})"
            }

            val continuityNote = if (previousConceptNames.isNotEmpty()) {
                "Conceptos recién vistos en la sección previa (úsalos para conectar en `rel`): ${previousConceptNames.takeLast(6).joinToString(", ")}."
            } else {
                "Esta es la primera sección del documento."
            }

            val promptContent = content {
                text(
                    """
                    Imparte la SECCIÓN ${blueprint.sectionIndex + 1} de ${plan.blueprints.size.coerceAtLeast(1)} de la clase "${plan.topicName}" (PDF: "${pdf.title}", Páginas ${blueprint.startPage} a ${blueprint.endPage}) como Prof. ${tutor.characterName}.
                    $continuityNote

                    CONCEPTOS QUE DEBES CUBRIR AL 100% EN ESTA SECCIÓN (prohibido omitir alguno):
                    $conceptsRoster

                    REQUISITOS PEDAGÓGICOS OBLIGATORIOS (NO resumas de forma superficial):
                    1. `obj`: formula el objetivo de esta sección para el estudiante antes de un examen.
                    2. `concepts`: incluye UNA entrada completa por CADA concepto listado arriba (y cualquier otro clave de estas páginas), explicando:
                       - `def`: definición y mecanismo completo basado en el PDF;
                       - `why`: por qué importa en examen o en la práctica clínica;
                       - `rel`: relación explícita con conceptos anteriores o vecinos;
                       - `data`: cifras, medidas, porcentajes o clasificaciones literales del PDF;
                       - `pg`: número de página exacto (entre ${blueprint.startPage} y ${blueprint.endPage}).
                    3. `facts` y `rules`: extrae todos los datos numéricos, criterios o fórmulas textuales del PDF.
                    4. `ex`: desarrolla una analogía didáctica o ejemplo clínico concreto basado en el PDF.
                    5. `mistake`: señala el error típico del estudiante o confusión frecuente en este bloque.
                    6. `mnem`: incluye regla mnemotécnica cuando ayude a recordar clasificaciones o secuencias.
                    7. `diagType` / `nodes` / `rows`: usa tabla comparativa (`COMPARISON_TABLE`) o esquema (`FLOW_STEPS` / `CONCEPT_CARDS` / `PROCESS_ARROWS`) cuando ayude a visualizar.
                    8. `lecture`: redacta la explicación hablada completa de Prof. ${tutor.characterName} en español, desarrollando paso a paso cada concepto con sus citas de página y sin inventar información externa al PDF.
                    9. `rem`: cierre **"Lo que debes recordar"** con 3 a 5 ideas indispensables de esta sección.
                    10. `qs`: redacta entre **2 y 3 preguntas de comprobación** (`q`, `ans`, `cNames`) basadas SOLO en estas páginas para verificar comprensión antes de avanzar.

                    TEXTO ORIGINAL DEL PDF (Páginas ${blueprint.startPage}–${blueprint.endPage}):
                    ${sourceMaterial.ifBlank { "(Usa el mapa de conceptos y las páginas adjuntas como imagen)" }}
                    """.trimIndent()
                )
                sectionBitmaps.take(3).forEach { bmp -> image(bmp) }
            }

            val primary = createSectionModel("gemini-4-hydrogen", ThinkingLevel.LOW, tutor, profanityIntensity)
            val fallback = createSectionModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, tutor, profanityIntensity)

            val parsedStep = runJsonClassWithRetriesAndFallback(
                primary = primary,
                fallback = fallback,
                promptContent = promptContent,
                priority = priority,
                operationLabel = "Clase S${blueprint.sectionIndex + 1} (${blueprint.startPage}-${blueprint.endPage})"
            ) { rawJson ->
                parseSectionStepJson(rawJson, pdf, blueprint, tutor)
            }

            val coveredIds = computeSectionCoveredConceptIds(parsedStep, blueprint.targetConcepts)
            val cacheEntity = GuidedClassSectionCacheEntity(
                pdfId = pdf.id,
                sectionIndex = blueprint.sectionIndex,
                startPage = blueprint.startPage,
                endPage = blueprint.endPage,
                tutorId = tutor.id,
                contentFingerprint = fingerprint,
                sectionJson = GuidedClassProgressStore.serializeStep(parsedStep),
                coveredConceptIdsJson = GuidedClassProgressStore.encodeLongSet(coveredIds),
                isGapFill = blueprint.isGapFill,
                generatedWithAi = true
            )
            dao.upsertGuidedClassSectionCache(cacheEntity)

            Result.success(parsedStep)
        } catch (e: CancellationException) {
            throw e
        } catch (e: DailyQuotaExhaustedException) {
            Result.failure(e)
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
                    isFallbackNotice = true
                )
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
        tutor: AiPersonality
    ): GuidedClassStep {
        val obj = TruncatedJsonRepair.repairAndParseObject(rawJson = rawJson)
            ?: tryRepairTruncatedJson(rawJson, expectStepsArray = false)
            ?: throw org.json.JSONException("JSON de sección de clase truncado o inválido.")

        val maxP = pdf.pageCount.coerceAtLeast(1)
        val clampedPage = obj.optInt("page", blueprint.startPage).coerceIn(blueprint.startPage, blueprint.endPage.coerceAtMost(maxP))
        val title = obj.optString("title").trim().ifBlank { blueprint.title }
        val objective = obj.optString("obj").trim()
            .ifBlank { "Comprender y dominar todos los conceptos clave de las páginas ${blueprint.startPage}–${blueprint.endPage}." }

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
                            matchedTarget?.let { "Pág. ${it.pagesCsv}" } ?: "Pág. $clampedPage"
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
                add(
                    GuidedClassCheckpointItem(
                        question = qText,
                        expectedAnswerHint = ansText.ifBlank { mustRemember.firstOrNull().orEmpty() },
                        conceptNames = cNames
                    )
                )
            }
        }.take(3)

        val finalCheckpoints = if (parsedCheckpoints.size >= 2) {
            parsedCheckpoints
        } else {
            val synthesized = blueprint.targetConcepts
                .filter { c -> parsedCheckpoints.none { it.conceptNames.any { n -> n.equals(c.conceptName, ignoreCase = true) } } }
                .take(2 - parsedCheckpoints.size)
                .map { c ->
                    GuidedClassCheckpointItem(
                        question = "Según las págs. ${c.pagesCsv} del PDF, ¿cómo defines \"${c.conceptName}\" y cuál es su importancia clínica?",
                        expectedAnswerHint = c.sourceExcerpt,
                        conceptNames = listOf(c.conceptName)
                    )
                }
            (parsedCheckpoints + synthesized).ifEmpty {
                listOf(
                    GuidedClassCheckpointItem(
                        question = "Comprobación de la sección: según el PDF (págs. ${blueprint.startPage}–${blueprint.endPage}), ¿cuáles son las ideas y cifras esenciales de \"$title\"?",
                        expectedAnswerHint = mustRemember.joinToString(" • ").ifBlank { conceptDetails.joinToString("; ") { "${it.conceptName}: ${it.definition}" }.take(280) }
                    )
                )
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

    private fun buildLocalSectionStep(
        pdf: PdfDocumentEntity,
        blueprint: GuidedClassSectionBlueprint,
        sourceMaterial: String,
        tutor: AiPersonality,
        isFallbackNotice: Boolean = false
    ): GuidedClassStep {
        val cleanText = sourceMaterial.replace(Regex("\\[PÁGINA \\d+]"), "").replace(Regex("\\s+"), " ").trim()
        val conceptDetails = blueprint.targetConcepts.map { c ->
            GuidedClassConceptDetail(
                conceptId = c.id,
                conceptName = c.conceptName,
                definition = c.sourceExcerpt.ifBlank { cleanText.take(220) },
                whyItMatters = "Concepto de importancia ${c.importance.lowercase()} según el mapa del PDF.",
                relationToPrevious = "",
                exactData = "",
                pageCitation = "Pág. ${c.pagesCsv}"
            )
        }
        val sentences = cleanText.split(Regex("(?<=[.!?])\\s+"))
            .map { it.trim() }
            .filter { it.length >= 20 }

        val mustRemember = conceptDetails.take(4).map { "${it.conceptName}: ${it.definition.take(140)}" }
            .ifEmpty { sentences.take(3).map { it.take(150) } }

        val checkpoints = if (blueprint.targetConcepts.isNotEmpty()) {
            blueprint.targetConcepts.take(2).map { c ->
                GuidedClassCheckpointItem(
                    question = "Según la pág. ${c.pagesCsv} del PDF, ¿qué establece \"${c.conceptName}\"?",
                    expectedAnswerHint = c.sourceExcerpt,
                    conceptNames = listOf(c.conceptName)
                )
            }
        } else {
            listOf(
                GuidedClassCheckpointItem(
                    question = "Según las págs. ${blueprint.startPage}–${blueprint.endPage}, ¿cuál es el punto central de \"${blueprint.title}\"?",
                    expectedAnswerHint = mustRemember.joinToString(" • ")
                )
            )
        }

        val pageLabel = if (blueprint.startPage == blueprint.endPage) "Pág. ${blueprint.startPage}" else "Págs. ${blueprint.startPage}–${blueprint.endPage}"
        val prefix = if (isFallbackNotice) {
            "(Modo local temporal por límite o conexión) "
        } else {
            "(Modo sin conexión usando contenido local) "
        }
        val lecture = buildString {
            append(prefix)
            append("Revisamos \"${blueprint.title}\" ($pageLabel) con ${tutor.characterName}. ")
            if (conceptDetails.isNotEmpty()) {
                conceptDetails.forEach { c ->
                    append("• ${c.conceptName} (${c.pageCitation}): ${c.definition} ")
                }
            } else if (cleanText.isNotBlank()) {
                append(cleanText.take(900))
            }
        }

        return GuidedClassStep(
            index = blueprint.sectionIndex,
            title = blueprint.title,
            keyIdeas = mustRemember.ifEmpty { listOf("Revisión local $pageLabel") },
            boardSummaryNote = "Fuente: ${pdf.title} • $pageLabel",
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
            sectionObjective = "Dominar los conceptos de $pageLabel según el material guardado.",
            conceptExplanations = conceptDetails,
            mustRemember = mustRemember,
            checkpoints = checkpoints,
            targetConceptIds = blueprint.targetConcepts.map { it.id },
            isGapFillSection = blueprint.isGapFill,
            isSectionLoaded = true,
            loadedTutorId = tutor.id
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
        isOnline: Boolean
    ): GuidedClassAnswerEvaluation = withContext(Dispatchers.IO) {
        val cleanAnswer = studentAnswer.trim()
        val pdfContext = buildRelevantPdfContext(pdfId, step.sourcePage1Based, cleanAnswer)

        if (!isOnline) {
            return@withContext evaluateCheckpointLocally(
                step = step,
                expectedAnswerHint = expectedAnswerHint,
                studentAnswer = cleanAnswer,
                pdfContext = pdfContext,
                noticeBanner = "Modo sin conexión: ${tutor.characterName} evaluó tu respuesta comparándola localmente con tu PDF."
            )
        }

        try {
            val prompt = content {
                text(
                    """
                    Estamos en medio de la clase "$topicName" del PDF "$pdfTitle", sección "${step.title}" (Págs. ${step.startPage1Based}–${step.endPage1Based}).
                    Pregunta que hizo Prof. ${tutor.characterName} al estudiante:
                    "$checkpointQuestion"

                    Conceptos e ideas del pizarrón en esta parte:
                    ${step.keyIdeas.joinToString("\n") { "- $it" }}
                    ${if (step.formulasOrRules.isNotEmpty()) "Datos/Fórmulas/reglas: ${step.formulasOrRules.joinToString(" | ")}" else ""}
                    Respuesta de referencia del PDF: ${expectedAnswerHint.ifBlank { step.expectedAnswerHint.ifBlank { step.keyIdeas.firstOrNull().orEmpty() } }}

                    Fragmentos reales del PDF:
                    ${pdfContext.take(14_000).ifBlank { step.toshiroExplanation }}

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
            runJsonClassWithRetriesAndFallback(
                primary = primary,
                fallback = fallback,
                promptContent = prompt,
                priority = GeminiRequestPriority.INTERACTIVE,
                operationLabel = "Evaluar checkpoint clase"
            ) { raw ->
                parseCheckpointEvaluationJson(raw, step, expectedAnswerHint)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val technical = aiService.toFriendlySpanishError(e)
            AppDiagnosticLogger.warn(TAG, "Error evaluando checkpoint en clase: $technical", e)
            evaluateCheckpointLocally(
                step = step,
                expectedAnswerHint = expectedAnswerHint,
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
                    El estudiante interrumpió momentáneamente la clase "$topicName" (PDF: "$pdfTitle", Sección actual: "${currentStep.title}", Págs. ${currentStep.startPage1Based}–${currentStep.endPage1Based}) para hacer esta pregunta:
                    "$cleanQuestion"

                    Contexto actual del pizarrón:
                    ${currentStep.keyIdeas.joinToString("\n") { "- $it" }}

                    Fragmentos reales de los PDFs de este tema:
                    ${pdfContext.take(14_000).ifBlank { currentStep.toshiroExplanation }}

                    Instrucciones obligatorias:
                    1. Responde como Prof. ${tutor.characterName} de forma clara y completa en español usando ÚNICAMENTE la información de los PDFs proporcionados y citando página si aplica.
                    2. Si el PDF NO contiene la respuesta o falta información, marca notInPdf = true y dilo explícitamente sin inventar datos.
                    3. Llena boardNoteTitle, boardNotePoints (1-3 viñetas) y boardExample si ayuda en el pizarrón, y opcionalmente diagramType/diagramNodes para un esquema simple.
                    """.trimIndent()
                )
            }

            val primary = createInteractiveJsonModel("gemini-4-hydrogen", ThinkingLevel.LOW, studentQuestionSchema, tutor, profanityIntensity)
            val fallback = createInteractiveJsonModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, studentQuestionSchema, tutor, profanityIntensity)
            runJsonClassWithRetriesAndFallback(
                primary = primary,
                fallback = fallback,
                promptContent = prompt,
                priority = GeminiRequestPriority.INTERACTIVE,
                operationLabel = "Responder duda en clase"
            ) { raw ->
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
        expectedAnswerHint: String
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
                .ifBlank {
                    if (verdict == ClassAnswerVerdict.CORRECT) "" else expectedAnswerHint.ifBlank { step.expectedAnswerHint.ifBlank { step.keyIdeas.firstOrNull().orEmpty() } }
                },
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
        expectedAnswerHint: String,
        studentAnswer: String,
        pdfContext: String,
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
         * Plans 100% of the PDF into small 1-3 page sections (max 5 concepts per section) ordered from page 1..N.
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
                // Explicit retriever fallback: 1-3 page windows from startP..endP
                val out = mutableListOf<GuidedClassSectionBlueprint>()
                var p = startP
                var idx = 0
                while (p <= endP) {
                    val bEnd = (p + 2).coerceAtMost(endP)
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
