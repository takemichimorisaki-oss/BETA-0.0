package com.example.ui.guidedclass

import android.content.Context
import android.graphics.Bitmap
import com.example.data.ai.SenseiAiService
import com.example.data.ai.configureAppCheck
import com.example.data.local.PdfChunkEntity
import com.example.data.local.PdfDocumentEntity
import com.example.data.local.SenseiDao
import com.example.data.pdf.PdfVaultManager
import com.example.data.util.AppDiagnosticLogger
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private const val TAG = "GuidedClassGenerator"
private const val PRIMARY_CLASS_TIMEOUT_MS = 32_000L
private const val FALLBACK_CLASS_TIMEOUT_MS = 40_000L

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
                            "toshiroExplanation" to Schema.string("Explicación completa del Prof. Toshiro en español: didáctica, paso a paso, con ejemplo concreto del PDF y una pregunta breve de comprobación al final")
                        )
                    ),
                    description = "Secuencia ordenada de 5 a 9 partes para impartir la clase completa del PDF"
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

    private fun createClassModel(
        modelName: String,
        level: ThinkingLevel,
        profanityIntensity: Int
    ): GenerativeModel {
        ensureFirebaseReady()
        val toneClause = when (profanityIntensity) {
            2 -> "Puedes usar algún toque directo y firme propio de Toshiro si adviertes errores típicos, manteniendo siempre respeto y rigor universitario (cero insultos discriminatorios)."
            1 -> "Mantén un tono directo, exigente y universitario sin groserías fuertes."
            else -> "Mantén un tono académico exigente, claro y completamente limpio."
        }
        val sysInstruction: Content = content {
            text(
                "Eres el Prof. Toshiro, catedrático universitario exigente y didáctico en Sensei Pingüi. " +
                    "Vas a dar una clase guiada paso a paso sobre un documento PDF del alumno. " +
                    "REGLA ABSOLUTA: utiliza ÚNICAMENTE el contenido del PDF entregado (texto y/o imágenes de páginas). " +
                    "NO inventes datos, fórmulas, ejemplos históricos ni definiciones que no aparezcan en el documento. " +
                    "Para cada parte de la clase: (1) organiza lo que va al pizarrón (título, ideas clave cortas, fórmulas/reglas si existen y un esquema o tabla clara), " +
                    "(2) indica la página 1-based exacta (`sourcePage1Based`) y `hasVisualInPdf` si la página trae figuras/tablas/diagramas, y " +
                    "(3) redacta `toshiroExplanation` explicando paso a paso lo del pizarrón con un ejemplo del PDF y una pregunta breve para comprobar comprensión. " +
                    toneClause
            )
        }
        return Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = classSchema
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
            val fingerprint = buildFingerprint(pdf, workingChunks)

            if (!forceRegenerate) {
                progressStore.loadCachedPlan(pdf.id, fingerprint, topicId, topicName)?.let { cached ->
                    return@withContext Result.success(cached)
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
                            "\"${pdf.title}\" no tiene texto extraído disponible sin conexión (puede ser un PDF escaneado). Conéctate a internet para que Toshiro analice las páginas o procésalo en Biblioteca."
                        )
                    )
                }
                val localPlan = buildLocalGuidedClassPlan(
                    topicId = topicId,
                    topicName = topicName,
                    pdf = pdf,
                    chunks = workingChunks,
                    warningBanner = "Modo sin conexión: Toshiro imparte la clase usando el contenido local guardado de tu PDF."
                )
                progressStore.saveCachedPlan(localPlan, fingerprint)
                return@withContext Result.success(localPlan)
            }

            // Online AI generation using the exact same model family as SenseiAiService
            val aiAttempt = tryGenerateWithAi(
                topicId = topicId,
                topicName = topicName,
                pdf = pdf,
                chunks = workingChunks,
                sampleBitmaps = sampleBitmaps,
                profanityIntensity = profanityIntensity
            )

            if (aiAttempt.isSuccess) {
                val plan = aiAttempt.getOrThrow()
                progressStore.saveCachedPlan(plan, fingerprint)
                return@withContext Result.success(plan)
            }

            val aiError = aiAttempt.exceptionOrNull() ?: IllegalStateException("Error de IA")
            val friendly = aiService.toFriendlySpanishError(aiError)
            AppDiagnosticLogger.warn(TAG, "Fallo IA en Dar la clase para '${pdf.title}': $friendly", aiError)

            if (hasReadableText) {
                val localFallback = buildLocalGuidedClassPlan(
                    topicId = topicId,
                    topicName = topicName,
                    pdf = pdf,
                    chunks = workingChunks,
                    warningBanner = "$friendly Se armó la clase guiada localmente usando el texto guardado de tu PDF."
                )
                return@withContext Result.success(localFallback)
            }

            return@withContext Result.failure(IllegalStateException(friendly))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppDiagnosticLogger.error(TAG, "Error inesperado preparando clase de '${pdf.title}'", e)
            return@withContext Result.failure(
                IllegalStateException(
                    "No se pudo preparar la clase para \"${pdf.title}\": ${e.message ?: "error inesperado"}."
                )
            )
        }
    }

    private suspend fun tryGenerateWithAi(
        topicId: Long,
        topicName: String,
        pdf: PdfDocumentEntity,
        chunks: List<PdfChunkEntity>,
        sampleBitmaps: List<Bitmap>,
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
                    Prepara la clase guiada paso a paso para el tema "$topicName" basada EXCLUSIVAMENTE en el PDF "${pdf.title}" (${pdf.pageCount} páginas totales).
                    Reglas obligatorias:
                    - Divide el contenido en entre 5 y 9 partes progresivas ("Parte 1", "Parte 2", etc.).
                    - NO inventes información ni ejemplos ajenos al PDF.
                    - Indica siempre `sourcePage1Based` entre ${pdf.rangeStartPage.coerceIn(1, pdf.pageCount)} y ${pdf.rangeEndPage.coerceIn(1, pdf.pageCount)}.
                    - Pon `hasVisualInPdf = true` si en esa página del PDF hay tablas, figuras, fórmulas gráficas o diagramas relevantes que convenga mostrar en el pizarrón.
                    - Cuando no haya imagen en el PDF (o para reforzar la idea), llena `diagramType` (FLOW_STEPS, CONCEPT_CARDS, COMPARISON_TABLE o PROCESS_ARROWS) con nodos/filas breves y claros.
                    - En `toshiroExplanation`, habla como el Prof. Toshiro explicando paso a paso lo que va saliendo en el pizarrón, citando un ejemplo del propio PDF y cerrando con una pregunta breve de verificación.

                    Material del PDF:
                    $contextMaterial
                    """.trimIndent()
                )
                sampleBitmaps.take(4).forEach { bmp ->
                    image(bmp)
                }
            }

            val primary = createClassModel("gemini-4-hydrogen", ThinkingLevel.LOW, profanityIntensity)
            val fallback = createClassModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, profanityIntensity)

            val rawJson = runClassWithFallback(primary, fallback, promptContent)
            if (rawJson.isBlank()) {
                return Result.failure(IllegalStateException("La IA devolvió una clase vacía."))
            }

            val steps = parseAiClassSteps(rawJson, pdf)
            if (steps.isEmpty()) {
                return Result.failure(IllegalStateException("No se pudieron estructurar los pasos de la clase."))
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
                    warningBanner = null
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun runClassWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        promptContent: Content
    ): String {
        try {
            return withTimeout(PRIMARY_CLASS_TIMEOUT_MS) {
                val sb = StringBuilder()
                primary.generateContentStream(promptContent).collect { chunk ->
                    chunk.text?.let { sb.append(it) }
                }
                sb.toString()
            }
        } catch (e: TimeoutCancellationException) {
            AppDiagnosticLogger.warn(TAG, "Modelo primario tardó demasiado en Dar la clase; usando respaldo.", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!aiService.isTransientAiFailure(e)) {
                throw e
            }
            AppDiagnosticLogger.warn(TAG, "Error transitorio en modelo primario; usando respaldo.", e)
        }

        return withTimeout(FALLBACK_CLASS_TIMEOUT_MS) {
            val sb = StringBuilder()
            fallback.generateContentStream(promptContent).collect { chunk ->
                chunk.text?.let { sb.append(it) }
            }
            sb.toString()
        }
    }

    private fun parseAiClassSteps(rawJson: String, pdf: PdfDocumentEntity): List<GuidedClassStep> {
        val obj = JSONObject(rawJson.trim())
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
                        }
                    )
                )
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
                    toshiroExplanation = explanation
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
            warningBanner = warningBanner
        )
    }

    private fun buildFingerprint(pdf: PdfDocumentEntity, chunks: List<PdfChunkEntity>): String {
        val aiCount = chunks.count { it.isAiIndexed }
        return "${pdf.id}_${pdf.lastUpdatedAt}_${chunks.size}_$aiCount"
    }

    companion object {
        private val VISUAL_CUE_REGEX = Regex(
            "\\b(figura|fig\\.|tabla|cuadro|diagrama|esquema|gr[áa]fic[oa]|ilustraci[óo]n|imagen|f[óo]rmula|ecuaci[óo]n|mapa)\\b",
            RegexOption.IGNORE_CASE
        )
    }
}
