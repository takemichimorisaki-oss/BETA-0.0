package com.example.ui.screens

import android.Manifest
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Topic
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.ai.GeminiQuotaSnapshot
import com.example.data.local.ConceptCoverageSummary
import com.example.data.local.ConceptEntity
import com.example.data.local.ConceptImportance
import com.example.data.local.ConceptMasteryState
import com.example.data.local.ConceptType
import com.example.data.local.OrphanContentFilter
import com.example.data.local.PdfConceptSectionEntity
import com.example.data.local.PdfDocumentEntity
import com.example.data.local.PdfWithTopics
import com.example.data.local.TopicEntity
import com.example.data.pdf.ConceptMapGenerator
import com.example.data.pdf.ConceptMapPdfDiagnostics
import com.example.data.pdf.ConceptMapPdfSectionStats
import com.example.data.pdf.ConceptMapProgress
import com.example.data.pdf.ConceptMapRegenStagingStatus
import com.example.data.pdf.PdfIndexingWorkScheduler
import com.example.data.pdf.PdfOcrCostEstimate
import com.example.data.pdf.PdfOcrPdfStatusSnapshot
import com.example.data.pdf.PdfOcrRunProgress
import com.example.data.pdf.PdfVaultManager
import com.example.model.PdfBatchProgress
import com.example.model.PdfQueueStatus
import com.example.model.PdfStatus
import com.example.model.StorageStats
import com.example.ui.PdfImportQueueItem
import com.example.ui.PdfViewerState
import com.example.ui.components.JapaneseDojoBannerStrip
import com.example.ui.components.PenguinFishPill
import com.example.ui.components.libraryPenguinDrawableRes
import com.example.ui.theme.LocalCountryTheme
import com.example.ui.theme.LocalSenseiSemanticColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray

private data class OcrConfirmRequest(
    val pdf: PdfDocumentEntity,
    val estimate: PdfOcrCostEstimate,
    val onlyFailedPages: Boolean
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PdfVaultScreen(
    pdfsWithTopics: List<PdfWithTopics>,
    topics: List<TopicEntity>,
    storageStats: StorageStats,
    activeProgress: Map<Long, PdfBatchProgress>,
    importQueue: List<PdfImportQueueItem>,
    isOnline: Boolean,
    pdfViewerState: PdfViewerState,
    onImportPdfs: (uris: List<Uri>, topicIds: List<Long>, startPage: Int?, endPage: Int?, useAi: Boolean, createTopicPerPdf: Boolean, replacePdfId: Long?) -> Unit,
    onRetryBatch: (PdfDocumentEntity, Boolean) -> Unit,
    onRetryQueueItem: (String) -> Unit,
    onRetryAllPending: () -> Unit,
    onClearCompletedQueue: () -> Unit,
    onUpdatePdfTopics: (Long, List<Long>) -> Unit,
    onDeletePdf: (PdfDocumentEntity) -> Unit,
    onOpenPdfViewer: (PdfDocumentEntity) -> Unit,
    onLoadViewerPage: (Int) -> Unit,
    onClosePdfViewer: () -> Unit,
    onOpenNewTopicDialog: () -> Unit,
    onOpenDiagnosticLogs: () -> Unit,
    quotaSnapshot: GeminiQuotaSnapshot = GeminiQuotaSnapshot(),
    failedBatchCountsByPdf: Map<Long, Int> = emptyMap(),
    onRetryFailedBatches: (PdfDocumentEntity) -> Unit = {},
    libraryCoverageSummary: ConceptCoverageSummary = ConceptCoverageSummary(),
    pdfCoverageSummaries: Map<Long, ConceptCoverageSummary> = emptyMap(),
    conceptSectionsByPdf: Map<Long, List<PdfConceptSectionEntity>> = emptyMap(),
    conceptMapSectionStatsByPdf: Map<Long, ConceptMapPdfSectionStats> = emptyMap(),
    conceptRegenStagingByPdf: Map<Long, ConceptMapRegenStagingStatus> = emptyMap(),
    conceptDiagnosticsByPdf: Map<Long, ConceptMapPdfDiagnostics> = emptyMap(),
    activeConceptMapProgress: Map<Long, ConceptMapProgress> = emptyMap(),
    conceptsByPdf: Map<Long, List<ConceptEntity>> = emptyMap(),
    onGenerateConceptMap: (PdfDocumentEntity) -> Unit = {},
    onPauseConceptMap: (Long) -> Unit = {},
    onRetryFailedConceptSections: (PdfDocumentEntity) -> Unit = {},
    onRegenerateConceptMap: (PdfDocumentEntity, Boolean) -> Unit = { _, _ -> },
    onRetryFailedRegenSections: (PdfDocumentEntity) -> Unit = {},
    onApplyPartialRegen: (PdfDocumentEntity) -> Unit = {},
    onDiscardRegenDraft: (PdfDocumentEntity) -> Unit = {},
    ocrSnapshotsByPdf: Map<Long, PdfOcrPdfStatusSnapshot> = emptyMap(),
    activeOcrProgress: Map<Long, PdfOcrRunProgress> = emptyMap(),
    onRequestOcrCostEstimate: suspend (PdfDocumentEntity, Boolean) -> PdfOcrCostEstimate? = { _, _ -> null },
    onStartPageOcr: (PdfDocumentEntity, Boolean) -> Unit = { _, _ -> },
    onPausePageOcr: (Long) -> Unit = {},
    onScanDeletedPdfLeftovers: suspend () -> OrphanContentFilter.DeletedPdfLeftoversReport = {
        OrphanContentFilter.DeletedPdfLeftoversReport(emptyList(), emptySet())
    },
    onCleanDeletedPdfLeftovers: (
        selectedGroups: List<OrphanContentFilter.DeletedPdfTopicLeftoverGroup>,
        cleanOrphanCaches: Boolean,
        orphanCachePdfIds: Set<Long>
    ) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val semantics = LocalSenseiSemanticColors.current
    val coroutineScope = rememberCoroutineScope()
    var pendingImportUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var replaceTargetPdf by remember { mutableStateOf<PdfDocumentEntity?>(null) }
    var editTopicsForPdf by remember { mutableStateOf<PdfWithTopics?>(null) }
    var viewerConceptsForPdf by remember { mutableStateOf<PdfDocumentEntity?>(null) }
    var regenerateConfirmPdf by remember { mutableStateOf<PdfDocumentEntity?>(null) }
    var applyPartialConfirmPdf by remember { mutableStateOf<PdfDocumentEntity?>(null) }
    var deleteConfirmPdf by remember { mutableStateOf<PdfDocumentEntity?>(null) }
    var discardDraftConfirmPdf by remember { mutableStateOf<PdfDocumentEntity?>(null) }
    var isScanningLeftovers by remember { mutableStateOf(false) }
    var leftoversReport by remember { mutableStateOf<OrphanContentFilter.DeletedPdfLeftoversReport?>(null) }
    var checkedLeftoverTopicIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var cleanOrphanCachesChecked by remember { mutableStateOf(true) }
    var showNoLeftoversDialog by remember { mutableStateOf(false) }
    var showConfirmLeftoversCleanDialog by remember { mutableStateOf(false) }
    var ocrConfirmRequest by remember { mutableStateOf<OcrConfirmRequest?>(null) }
    var estimatingOcrPdfId by remember { mutableStateOf<Long?>(null) }
    var showLimitWarningDialog by remember { mutableStateOf(false) }
    var batteryPromptDismissed by remember { mutableStateOf(false) }
    var hasNotifPermission by remember {
        mutableStateOf(PdfIndexingWorkScheduler.hasNotificationPermission(context))
    }
    var pendingPostNotificationAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPermission = granted || PdfIndexingWorkScheduler.hasNotificationPermission(context)
        val action = pendingPostNotificationAction
        pendingPostNotificationAction = null
        action?.invoke()
    }

    val multiPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            pendingImportUris = uris
        }
    }

    val replacePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null && replaceTargetPdf != null) {
            pendingImportUris = listOf(uri)
        }
    }

    // OfflinePdfViewerDialog se muestra ahora desde MainActivity para estar disponible en todas las pestañas (incluido Ver en el PDF).

    viewerConceptsForPdf?.let { targetPdf ->
        ConceptMapViewerDialog(
            pdf = targetPdf,
            concepts = conceptsByPdf[targetPdf.id].orEmpty(),
            sections = conceptSectionsByPdf[targetPdf.id].orEmpty(),
            coverage = pdfCoverageSummaries[targetPdf.id] ?: ConceptCoverageSummary(),
            diagnostics = conceptDiagnosticsByPdf[targetPdf.id],
            ocrSnapshot = ocrSnapshotsByPdf[targetPdf.id],
            onDismiss = { viewerConceptsForPdf = null }
        )
    }

    ocrConfirmRequest?.let { req ->
        val est = req.estimate
        AlertDialog(
            onDismissRequest = { ocrConfirmRequest = null },
            title = { Text("Leer páginas con imágenes (OCR local)") },
            text = {
                Text(
                    buildString {
                        append("Documento: \"${est.pdfTitle}\"\n\n")
                        append("• Páginas sin texto embebido: ${est.totalNoTextPages}\n")
                        append("• Ya leídas y guardadas (texto/caché): ${est.alreadyReadPages}\n")
                        append("• Llamadas a la IA: 0 (OCR local en el dispositivo con ML Kit)\n")
                        append("\nFunciona incluso sin conexión y no consume tu cuota de Gemini.\n")
                        append("El texto extraído se guarda localmente dentro de tus apuntes (pdf_chunks).")
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        ocrConfirmRequest = null
                        onStartPageOcr(req.pdf, req.onlyFailedPages)
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_start_ocr_${req.pdf.id}")
                ) {
                    Text("Iniciar OCR local")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { ocrConfirmRequest = null },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("cancel_start_ocr_${req.pdf.id}")
                ) {
                    Text("Cancelar")
                }
            }
        )
    }

    regenerateConfirmPdf?.let { targetPdf ->
        AlertDialog(
            onDismissRequest = { regenerateConfirmPdf = null },
            title = { Text("¿Regenerar mapa de conceptos?") },
            text = {
                Text(
                    "Se generará un mapa nuevo para \"${targetPdf.title}\" en segundo plano usando borrador seguro: " +
                        "tu mapa actual NO se borrará hasta que la nueva extracción termine sin errores.\n\n" +
                        "Cuando el nuevo mapa se aplique:\n" +
                        "• Se conservará tu progreso de dominio (visto / débil / dominado) en los conceptos coincidentes.\n" +
                        "• La clase guiada únicamente de este PDF se regenerará para usar el nuevo mapa."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val confirmed = targetPdf
                        regenerateConfirmPdf = null
                        onRegenerateConceptMap(confirmed, false)
                    },
                    modifier = Modifier.testTag("confirm_regenerate_concept_map_${targetPdf.id}")
                ) {
                    Text("Regenerar mapa")
                }
            },
            dismissButton = {
                TextButton(onClick = { regenerateConfirmPdf = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    applyPartialConfirmPdf?.let { targetPdf ->
        val staging = conceptRegenStagingByPdf[targetPdf.id]
        AlertDialog(
            onDismissRequest = { applyPartialConfirmPdf = null },
            title = { Text("¿Aplicar regeneración parcial?") },
            text = {
                Text(
                    "El borrador de \"${targetPdf.title}\" tiene ${staging?.stagedConceptsCount ?: 0} conceptos extraídos, " +
                        "pero ${staging?.failedSections ?: 0} sección(es) siguen con error.\n\n" +
                        "Si lo aplicas ahora, reemplazará el mapa anterior de este PDF y regenerará su clase guiada. " +
                        "Si prefieres evitar huecos, cancela y usa \"Reintentar fallidas\"."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val confirmed = targetPdf
                        applyPartialConfirmPdf = null
                        onApplyPartialRegen(confirmed)
                    },
                    modifier = Modifier.testTag("confirm_apply_partial_regen_${targetPdf.id}")
                ) {
                    Text("Aplicar parcial")
                }
            },
            dismissButton = {
                TextButton(onClick = { applyPartialConfirmPdf = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    deleteConfirmPdf?.let { targetPdf ->
        AlertDialog(
            onDismissRequest = { deleteConfirmPdf = null },
            title = { Text("¿Eliminar PDF?") },
            text = {
                Text(
                    "Se eliminará \"${targetPdf.title}\" de tu biblioteca.\n\n" +
                        "Se borrarán:\n" +
                        "• Copia local del archivo, texto/lotes, mapa de conceptos, borrador, diagnósticos y progreso/plan de clase guiada de este PDF.\n" +
                        "• Preguntas, tarjetas y errores vinculados a este PDF.\n" +
                        "• Temas creados automáticamente desde este PDF que no use otro PDF y no tengan preguntas, tarjetas ni errores.\n\n" +
                        "Se conservan: temas manuales, \"General\", temas compartidos con otros PDF, apuntes manuales, pescados y el historial de sesiones.\n\n" +
                        "Esta acción no se puede deshacer."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val confirmed = targetPdf
                        deleteConfirmPdf = null
                        onDeletePdf(confirmed)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_delete_pdf_${targetPdf.id}")
                ) {
                    Text("Eliminar PDF")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { deleteConfirmPdf = null },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("cancel_delete_pdf_${targetPdf.id}")
                ) {
                    Text("Cancelar")
                }
            }
        )
    }

    discardDraftConfirmPdf?.let { targetPdf ->
        val staging = conceptRegenStagingByPdf[targetPdf.id]
        AlertDialog(
            onDismissRequest = { discardDraftConfirmPdf = null },
            title = { Text("¿Descartar borrador?") },
            text = {
                Text(
                    buildString {
                        append("Se descartará el borrador de regeneración de \"${targetPdf.title}\".\n\n")
                        if (staging != null) {
                            append("Se perderán ${staging.doneSections}/${staging.totalSections} secciones ")
                            append("y ${staging.stagedConceptsCount} conceptos extraídos en este borrador. ")
                        } else {
                            append("Se perderá el progreso de regeneración guardado en este borrador. ")
                        }
                        append("Tu mapa anterior se conservará intacto.")
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val confirmed = targetPdf
                        discardDraftConfirmPdf = null
                        onDiscardRegenDraft(confirmed)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_discard_draft_${targetPdf.id}")
                ) {
                    Text("Descartar borrador")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { discardDraftConfirmPdf = null },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("cancel_discard_draft_${targetPdf.id}")
                ) {
                    Text("Cancelar")
                }
            }
        )
    }

    if (showNoLeftoversDialog) {
        AlertDialog(
            onDismissRequest = { showNoLeftoversDialog = false },
            title = { Text("Sin restos pendientes") },
            text = {
                Text("No se encontraron preguntas, tarjetas, errores, temas automáticos vacíos ni cachés de PDFs borrados.")
            },
            confirmButton = {
                TextButton(
                    onClick = { showNoLeftoversDialog = false },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("no_leftovers_ok_button")
                ) {
                    Text("Entendido")
                }
            }
        )
    }

    leftoversReport?.let { report ->
        if (!showConfirmLeftoversCleanDialog) {
            val selectedCount = report.groups.count { it.topicId in checkedLeftoverTopicIds }
            val canProceed = selectedCount > 0 || (report.orphanCachePdfIds.isNotEmpty() && cleanOrphanCachesChecked)
            AlertDialog(
                onDismissRequest = { leftoversReport = null },
                title = { Text("Restos de PDF borrados") },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 380.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "Desmarca lo que quieras conservar. Nunca se tocan PDFs actuales, apuntes manuales (pdfId null), temas manuales, \"General\", pescados ni sesiones.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        report.groups.forEach { group ->
                            val isChecked = group.topicId in checkedLeftoverTopicIds
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { checked ->
                                            checkedLeftoverTopicIds = if (checked) {
                                                checkedLeftoverTopicIds + group.topicId
                                            } else {
                                                checkedLeftoverTopicIds - group.topicId
                                            }
                                        },
                                        modifier = Modifier.testTag("leftover_checkbox_${group.topicId}")
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = group.topicName,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${group.questionCount} preg. • ${group.flashcardCount} tarj. • ${group.errorCount} err.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = if (group.willDeleteAutoTopic) {
                                                "También se quitará el tema automático vacío"
                                            } else {
                                                "El tema se conserva"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (group.willDeleteAutoTopic) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                MaterialTheme.colorScheme.primary
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        if (report.orphanCachePdfIds.isNotEmpty()) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = cleanOrphanCachesChecked,
                                        onCheckedChange = { cleanOrphanCachesChecked = it },
                                        modifier = Modifier.testTag("leftover_caches_checkbox")
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Cachés de PDFs borrados",
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        Text(
                                            text = "${report.orphanCachePdfIds.size} PDF(s) ya inexistentes (diagnósticos, clase guiada y OCR)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { showConfirmLeftoversCleanDialog = true },
                        enabled = canProceed,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("continue_clean_leftovers_button")
                    ) {
                        Text("Continuar")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { leftoversReport = null },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("cancel_clean_leftovers_preview_button")
                    ) {
                        Text("Cancelar")
                    }
                }
            )
        } else {
            val selectedGroups = report.groups.filter { it.topicId in checkedLeftoverTopicIds }
            val totalQ = selectedGroups.sumOf { it.questionCount }
            val totalC = selectedGroups.sumOf { it.flashcardCount }
            val totalE = selectedGroups.sumOf { it.errorCount }
            val totalTopics = selectedGroups.count { it.willDeleteAutoTopic }
            val cleanCaches = report.orphanCachePdfIds.isNotEmpty() && cleanOrphanCachesChecked
            AlertDialog(
                onDismissRequest = { showConfirmLeftoversCleanDialog = false },
                title = { Text("¿Confirmar limpieza?") },
                text = {
                    Text(
                        buildString {
                            append("Se eliminarán de forma permanente:\n")
                            append("• $totalQ preguntas\n")
                            append("• $totalC tarjetas\n")
                            append("• $totalE errores\n")
                            append("• $totalTopics tema(s) automático(s) vacío(s)\n")
                            if (cleanCaches) {
                                append("• Cachés de ${report.orphanCachePdfIds.size} PDF(s) borrado(s)\n")
                            }
                            append("\nSe conservan PDFs actuales, temas manuales, \"General\", apuntes manuales, pescados y sesiones.")
                        }
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val cachesToClean = report.orphanCachePdfIds
                            showConfirmLeftoversCleanDialog = false
                            leftoversReport = null
                            onCleanDeletedPdfLeftovers(selectedGroups, cleanCaches, cachesToClean)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("confirm_clean_leftovers_button")
                    ) {
                        Text("Limpiar ahora")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showConfirmLeftoversCleanDialog = false },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("back_clean_leftovers_button")
                    ) {
                        Text("Volver")
                    }
                }
            )
        }
    }

    if (pendingImportUris.isNotEmpty()) {
        ImportPdfOptionsDialog(
            uriCount = pendingImportUris.size,
            topics = topics,
            isOnline = isOnline,
            replacingPdf = replaceTargetPdf,
            onOpenNewTopic = onOpenNewTopicDialog,
            onConfirm = { chosenTopicIds, startP, endP, useAi, createTopicPerPdf ->
                val urisSnapshot = pendingImportUris
                val replaceIdSnapshot = replaceTargetPdf?.id
                val startImport = {
                    onImportPdfs(
                        urisSnapshot,
                        chosenTopicIds,
                        startP,
                        endP,
                        useAi,
                        createTopicPerPdf,
                        replaceIdSnapshot
                    )
                }
                pendingImportUris = emptyList()
                replaceTargetPdf = null

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    !PdfIndexingWorkScheduler.hasNotificationPermission(context)
                ) {
                    pendingPostNotificationAction = startImport
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    startImport()
                }
            },
            onDismiss = {
                pendingImportUris = emptyList()
                replaceTargetPdf = null
            }
        )
    }

    editTopicsForPdf?.let { item ->
        AssignTopicsDialog(
            pdfTitle = item.pdf.title,
            topics = topics,
            initialTopicIds = item.topics.map { it.id }.toSet(),
            onOpenNewTopic = onOpenNewTopicDialog,
            onConfirm = { newIds ->
                onUpdatePdfTopics(item.pdf.id, newIds.toList())
                editTopicsForPdf = null
            },
            onDismiss = { editTopicsForPdf = null }
        )
    }

    if (showLimitWarningDialog) {
        AlertDialog(
            onDismissRequest = { showLimitWarningDialog = false },
            title = { Text("Límite de 100 PDFs alcanzado") },
            text = {
                Text(
                    "Ya tienes ${storageStats.pdfCount} de ${storageStats.maxPdfLimit} documentos PDF guardados en el dispositivo. " +
                        "Para agregar uno nuevo sin perder tu orden, usa el botón \"Sustituir\" en cualquier PDF existente o elimina uno que ya dominaste."
                )
            },
            confirmButton = {
                TextButton(onClick = { showLimitWarningDialog = false }) { Text("Entendido") }
            }
        )
    }

    val isAnyIndexing = activeProgress.isNotEmpty() ||
        importQueue.any {
            it.status == PdfQueueStatus.QUEUED ||
                it.status == PdfQueueStatus.PROCESSING ||
                it.status == PdfQueueStatus.RETRYING
        } ||
        pdfsWithTopics.any { it.pdf.status == PdfStatus.PROCESSING.id }
    val ignoringBattery = remember(isAnyIndexing, batteryPromptDismissed) {
        PdfIndexingWorkScheduler.isIgnoringBatteryOptimizations(context)
    }

    var quotaClockMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(
        quotaSnapshot.waitUntilMs,
        quotaSnapshot.dailyResetAtMs,
        quotaSnapshot.isDailyQuotaExhausted
    ) {
        quotaClockMs = System.currentTimeMillis()
        while (
            quotaSnapshot.waitUntilMs > quotaClockMs ||
            (quotaSnapshot.isDailyQuotaExhausted && quotaSnapshot.dailyResetAtMs > quotaClockMs)
        ) {
            delay(1_000L)
            quotaClockMs = System.currentTimeMillis()
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            JapaneseDojoBannerStrip(
                title = "Biblioteca del Dojo",
                subtitle = "Hasta ${storageStats.maxPdfLimit} PDFs privados organizados por tema"
            )
        }
        // Storage & 100-PDF Capacity Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Bóveda Local de PDFs", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PenguinFishPill()
                            Text(
                                "${storageStats.pdfCount} / ${storageStats.maxPdfLimit}",
                                style = MaterialTheme.typography.titleMedium,
                                color = if (storageStats.pdfCount >= storageStats.maxPdfLimit) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    LinearProgressIndicator(
                        progress = { (storageStats.pdfCount.toFloat() / storageStats.maxPdfLimit).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(8.dp)
                    )
                    Text(
                        "Copia interna privada: ${PdfVaultManager.formatSize(storageStats.totalBytesUsed)} usados • " +
                            "${PdfVaultManager.formatSize(storageStats.availableDeviceBytes)} libres en el teléfono.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (storageStats.isLowSpaceWarning) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = semantics.gold, modifier = Modifier.size(18.dp))
                            Text(
                                "Espacio disponible bajo (<250 MB). Considera eliminar PDFs antiguos.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = semantics.gold
                            )
                        }
                    }
                    Button(
                        onClick = {
                            if (storageStats.pdfCount >= storageStats.maxPdfLimit) {
                                showLimitWarningDialog = true
                            } else {
                                replaceTargetPdf = null
                                multiPdfLauncher.launch(arrayOf("application/pdf"))
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("import_pdfs_button")
                    ) {
                        Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Importar uno o varios PDFs (8+ a la vez)")
                    }
                    Text(
                        "Selecciona varios PDFs juntos (8 o más): se copian de forma privada, se procesan en cola uno por uno y puedes crear un tema por cada archivo.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = {
                            if (isScanningLeftovers) return@OutlinedButton
                            isScanningLeftovers = true
                            coroutineScope.launch {
                                val report = onScanDeletedPdfLeftovers()
                                isScanningLeftovers = false
                                if (!report.hasLeftovers) {
                                    showNoLeftoversDialog = true
                                } else {
                                    checkedLeftoverTopicIds = report.groups.map { it.topicId }.toSet()
                                    cleanOrphanCachesChecked = report.orphanCachePdfIds.isNotEmpty()
                                    showConfirmLeftoversCleanDialog = false
                                    leftoversReport = report
                                }
                            }
                        },
                        enabled = !isScanningLeftovers,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("scan_deleted_pdf_leftovers_button")
                    ) {
                        if (isScanningLeftovers) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Escaneando restos...")
                        } else {
                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Limpiar restos de PDF borrados")
                        }
                    }
                }
            }
        }

        // Tarjeta "Uso API / RPM / Concurrencia" oculta en Biblioteca (GeminiRateLimiterQueue sigue activo en segundo plano)

        // Library-wide Concept Map Coverage & Mastery Meter
        if (pdfsWithTopics.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)),
                    modifier = Modifier.fillMaxWidth().testTag("library_concept_coverage_card")
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AccountTree,
                                    contentDescription = "Mapa de conceptos en Biblioteca",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Cobertura del mapa en Biblioteca",
                                    style = MaterialTheme.typography.titleSmall
                                )
                            }
                            if (libraryCoverageSummary.total > 0) {
                                Text(
                                    text = "${(libraryCoverageSummary.masteredRatio * 100f).toInt()}% dominado",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = semantics.success
                                )
                            }
                        }
                        if (libraryCoverageSummary.total > 0) {
                            Text(
                                text = libraryCoverageSummary.formatSummaryLine(),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.testTag("library_concept_coverage_summary_text")
                            )
                            LinearProgressIndicator(
                                progress = { libraryCoverageSummary.masteredRatio.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(6.dp)
                            )
                        } else {
                            Text(
                                text = "Usa \"Generar mapa\" en cada PDF que quieras mapear página por página (en cola, de uno en uno).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }
            }
        }

        if (isAnyIndexing && !ignoringBattery && !batteryPromptDismissed) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier.fillMaxWidth().testTag("battery_optimization_prompt_card")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.BatteryChargingFull,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Evitar pausas en segundo plano",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                        Text(
                            text = "Tu teléfono tiene optimización de batería activa. Si estás indexando muchos PDFs, configura Sensei Pingüi en \"Sin restricciones\" para que WorkManager no se detenga al apagar la pantalla.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            PdfIndexingWorkScheduler.buildBatteryOptimizationSettingsIntent()
                                        )
                                    }
                                },
                                modifier = Modifier.testTag("open_battery_settings_button")
                            ) {
                                Text("Ajustar batería")
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPermission) {
                                OutlinedButton(
                                    onClick = {
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                ) {
                                    Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Notificaciones")
                                }
                            }
                            TextButton(onClick = { batteryPromptDismissed = true }) {
                                Text("Ocultar")
                            }
                        }
                    }
                }
            }
        }

        if (importQueue.isNotEmpty()) {
            item {
                ImportQueueStatusCard(
                    queue = importQueue,
                    onRetryItem = onRetryQueueItem,
                    onRetryAllPending = onRetryAllPending,
                    onClearCompleted = onClearCompletedQueue,
                    onOpenLogs = onOpenDiagnosticLogs
                )
            }
        }

        if (pdfsWithTopics.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(18.dp).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val countryTheme = LocalCountryTheme.current
                        Image(
                            painter = painterResource(id = countryTheme.libraryPenguinDrawableRes()),
                            contentDescription = "Pingüino meditando en biblioteca (${countryTheme.countryName})",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .clip(MaterialTheme.shapes.medium)
                        )
                        Text("Aún no hay PDFs en tu bóveda local", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "Importa tus apuntes, libros o temarios PDF. Se procesarán por lotes controlados de páginas para cuidar la memoria RAM y batería.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(pdfsWithTopics, key = { it.pdf.id }) { item ->
                val pdf = item.pdf
                val liveProgress = activeProgress[pdf.id]
                val status = PdfStatus.fromId(pdf.status)

                Card(
                    modifier = Modifier.fillMaxWidth().testTag("pdf_card_${pdf.id}")
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                                Column {
                                    Text(
                                        pdf.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "${pdf.pageCount} págs. (rango ${pdf.rangeStartPage}–${pdf.rangeEndPage}) • ${PdfVaultManager.formatSize(pdf.fileSizeBytes)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Surface(
                                color = when (status) {
                                    PdfStatus.INDEXED -> MaterialTheme.colorScheme.primaryContainer
                                    PdfStatus.PAUSED_RETRY, PdfStatus.ERROR -> MaterialTheme.colorScheme.tertiaryContainer
                                    else -> MaterialTheme.colorScheme.secondaryContainer
                                },
                                shape = MaterialTheme.shapes.extraSmall
                            ) {
                                Text(
                                    status.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        // Associated topics chips
                        if (item.topics.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                item.topics.forEach { t ->
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        shape = MaterialTheme.shapes.extraSmall
                                    ) {
                                        Text(
                                            t.name,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Batch progress or resilient status / error message
                        if (liveProgress != null) {
                            LinearProgressIndicator(
                                progress = {
                                    (liveProgress.currentBatch.toFloat() / liveProgress.totalBatches.coerceAtLeast(1)).coerceIn(0f, 1f)
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                liveProgress.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (liveProgress.isRetrying) semantics.gold else MaterialTheme.colorScheme.primary
                            )
                        } else {
                            val ratio = if (pdf.totalBatches > 0) pdf.completedBatches.toFloat() / pdf.totalBatches else 1f
                            LinearProgressIndicator(
                                progress = { ratio.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (status == PdfStatus.PAUSED_RETRY || status == PdfStatus.ERROR) {
                                Surface(
                                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        "Lotes ${pdf.completedBatches}/${pdf.totalBatches} • ${pdf.statusMessage}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            } else {
                                Text(
                                    "Lotes ${pdf.completedBatches}/${pdf.totalBatches} • ${pdf.statusMessage}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (status == PdfStatus.LOCAL_TEXT_ONLY) semantics.gold else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        // Concept map status & progress per PDF
                        val mapProgress = activeConceptMapProgress[pdf.id]
                        val sectionStats = conceptMapSectionStatsByPdf[pdf.id]
                        val pdfSections = conceptSectionsByPdf[pdf.id].orEmpty()
                        val regenStaging = conceptRegenStagingByPdf[pdf.id]
                        val pdfDiagnostics = conceptDiagnosticsByPdf[pdf.id]
                        val pdfCoverage = pdfCoverageSummaries[pdf.id] ?: ConceptCoverageSummary()
                        val pdfConcepts = conceptsByPdf[pdf.id].orEmpty()
                        val ocrSnapshot = ocrSnapshotsByPdf[pdf.id]
                        val ocrProgress = activeOcrProgress[pdf.id]
                        val imageOnlyOcrSet = ocrSnapshot?.imageOnlyOcrPages.orEmpty()
                        val gapReport = remember(pdf.id, pdf.rangeStartPage, pdf.rangeEndPage, pdfConcepts, pdfSections, imageOnlyOcrSet) {
                            if (pdfSections.isNotEmpty()) {
                                ConceptMapGenerator.computePageCoverageGaps(
                                    startPage = pdf.rangeStartPage.coerceIn(1, pdf.pageCount.coerceAtLeast(1)),
                                    endPage = pdf.rangeEndPage.coerceIn(pdf.rangeStartPage.coerceAtLeast(1), pdf.pageCount.coerceAtLeast(1)),
                                    concepts = pdfConcepts,
                                    sections = pdfSections,
                                    imageOnlyPages = imageOnlyOcrSet
                                )
                            } else null
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth().testTag("pdf_concept_status_${pdf.id}")
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.AccountTree,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "Mapa de conceptos",
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    }
                                    if (sectionStats != null && sectionStats.hasStarted) {
                                        Text(
                                            text = "${sectionStats.doneSections}/${sectionStats.totalSections} secciones",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (mapProgress != null) {
                                    LinearProgressIndicator(
                                        progress = {
                                            (mapProgress.completedSections.toFloat() / mapProgress.totalSections.coerceAtLeast(1)).coerceIn(0f, 1f)
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text(
                                        text = mapProgress.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (mapProgress.isRetrying) semantics.gold else MaterialTheme.colorScheme.primary
                                    )
                                } else if (sectionStats != null && sectionStats.hasStarted) {
                                    val detailParts = buildList {
                                        if (pdfCoverage.total > 0) add(pdfCoverage.formatSummaryLine())
                                        if (sectionStats.noTextSections > 0) add("${sectionStats.noTextSections} sin texto")
                                        if (sectionStats.failedSections > 0) add("${sectionStats.failedSections} con error")
                                        if ((pdfDiagnostics?.filteredNoiseCount ?: 0) > 0) {
                                            add("${pdfDiagnostics!!.filteredNoiseCount} ruido filtrado")
                                        }
                                    }
                                    Text(
                                        text = detailParts.joinToString(" • ").ifBlank { "En cola / preparado" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (sectionStats.failedSections > 0) MaterialTheme.colorScheme.error
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (sectionStats.isCompleteWithoutFailures &&
                                        gapReport != null &&
                                        gapReport.emptyWithTextPages.isNotEmpty()
                                    ) {
                                        Text(
                                            text = "Aviso: págs. con texto sin conceptos: ${gapReport.emptyWithTextPages.take(8).joinToString(", ")}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = semantics.gold
                                        )
                                    }
                                } else {
                                    Text(
                                        text = "Sin mapa generado aún (pulsa \"Generar mapa\" cuando quieras procesarlo).",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                if (regenStaging != null && mapProgress == null) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
                                        shape = MaterialTheme.shapes.extraSmall,
                                        modifier = Modifier.fillMaxWidth().testTag("pdf_concept_regen_staging_${pdf.id}")
                                    ) {
                                        Text(
                                            text = buildString {
                                                append("Borrador de regeneración: ${regenStaging.doneSections}/${regenStaging.totalSections} secciones")
                                                append(" • ${regenStaging.stagedConceptsCount} conceptos")
                                                if (regenStaging.failedSections > 0) {
                                                    append(" • ${regenStaging.failedSections} con error")
                                                }
                                                append(" (mapa anterior intacto)")
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                            modifier = Modifier.padding(8.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Actions row
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (mapProgress != null) {
                                OutlinedButton(
                                    onClick = { onPauseConceptMap(pdf.id) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("pause_concept_map_${pdf.id}")
                                ) {
                                    Icon(Icons.Default.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Pausar mapa")
                                }
                            } else if (regenStaging != null) {
                                if (regenStaging.pendingSections > 0) {
                                    FilledTonalButton(
                                        onClick = { onRegenerateConceptMap(pdf, true) },
                                        enabled = isOnline,
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("resume_regen_concept_map_${pdf.id}")
                                    ) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Reanudar regeneración (${regenStaging.doneSections}/${regenStaging.totalSections})")
                                    }
                                }
                                if (regenStaging.failedSections > 0) {
                                    Button(
                                        onClick = { onRetryFailedRegenSections(pdf) },
                                        enabled = isOnline,
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("retry_regen_concept_map_${pdf.id}")
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Reintentar fallidas (${regenStaging.failedSections})")
                                    }
                                    if (regenStaging.stagedConceptsCount > 0) {
                                        OutlinedButton(
                                            onClick = { applyPartialConfirmPdf = pdf },
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("apply_partial_regen_${pdf.id}")
                                        ) {
                                            Text("Aplicar parcial (${regenStaging.stagedConceptsCount})")
                                        }
                                    }
                                }
                                TextButton(
                                    onClick = { discardDraftConfirmPdf = pdf },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("discard_regen_concept_map_${pdf.id}")
                                ) {
                                    Text("Descartar borrador")
                                }
                            } else {
                                if (sectionStats == null || !sectionStats.hasStarted || sectionStats.pendingSections > 0) {
                                    FilledTonalButton(
                                        onClick = { onGenerateConceptMap(pdf) },
                                        enabled = isOnline,
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("generate_concept_map_${pdf.id}")
                                    ) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            if (sectionStats == null || !sectionStats.hasStarted) "Generar mapa"
                                            else "Continuar mapa"
                                        )
                                    }
                                }
                                if (sectionStats != null && sectionStats.hasStarted) {
                                    OutlinedButton(
                                        onClick = { regenerateConfirmPdf = pdf },
                                        enabled = isOnline,
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("regenerate_concept_map_${pdf.id}")
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Regenerar mapa")
                                    }
                                }
                            }
                            if ((sectionStats?.failedSections ?: 0) > 0 && regenStaging == null && mapProgress == null) {
                                Button(
                                    onClick = { onRetryFailedConceptSections(pdf) },
                                    enabled = isOnline,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("retry_concept_map_${pdf.id}")
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Reintentar mapa (${sectionStats!!.failedSections})")
                                }
                            }
                            if (ocrProgress != null) {
                                OutlinedButton(
                                    onClick = { onPausePageOcr(pdf.id) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("pause_ocr_${pdf.id}")
                                ) {
                                    Icon(Icons.Default.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Pausar OCR")
                                }
                            } else if (ocrSnapshot != null && ocrSnapshot.hasNoTextPages) {
                                if (ocrSnapshot.pendingOcrPages.isNotEmpty()) {
                                    FilledTonalButton(
                                        onClick = {
                                            estimatingOcrPdfId = pdf.id
                                            coroutineScope.launch {
                                                val est = onRequestOcrCostEstimate(pdf, false)
                                                estimatingOcrPdfId = null
                                                if (est != null) {
                                                    ocrConfirmRequest = OcrConfirmRequest(pdf, est, onlyFailedPages = false)
                                                }
                                            }
                                        },
                                        enabled = estimatingOcrPdfId != pdf.id,
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("start_ocr_${pdf.id}")
                                    ) {
                                        Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Leer páginas con imágenes (${ocrSnapshot.pendingOcrPages.size})")
                                    }
                                }
                                if (ocrSnapshot.failedOcrPages.isNotEmpty()) {
                                    Button(
                                        onClick = {
                                            estimatingOcrPdfId = pdf.id
                                            coroutineScope.launch {
                                                val est = onRequestOcrCostEstimate(pdf, true)
                                                estimatingOcrPdfId = null
                                                if (est != null) {
                                                    ocrConfirmRequest = OcrConfirmRequest(pdf, est, onlyFailedPages = true)
                                                }
                                            }
                                        },
                                        enabled = estimatingOcrPdfId != pdf.id,
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("retry_failed_ocr_${pdf.id}")
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Reintentar OCR fallidas (${ocrSnapshot.failedOcrPages.size})")
                                    }
                                }
                            }
                            if (pdfConcepts.isNotEmpty() || (sectionStats?.hasStarted == true)) {
                                OutlinedButton(
                                    onClick = { viewerConceptsForPdf = pdf },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("view_concept_map_${pdf.id}")
                                ) {
                                    Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Ver mapa (${pdfConcepts.size})")
                                }
                            }
                            if (pdf.localFilePath.isNotBlank()) {
                                OutlinedButton(onClick = { onOpenPdfViewer(pdf) }) {
                                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Leer local")
                                }
                            }
                            val failedBatchesCount = failedBatchCountsByPdf[pdf.id] ?: 0
                            if (failedBatchesCount > 0) {
                                Button(
                                    onClick = { onRetryFailedBatches(pdf) },
                                    modifier = Modifier.testTag("retry_failed_batches_${pdf.id}")
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Reintentar lotes fallidos ($failedBatchesCount)")
                                }
                            }
                            if (status == PdfStatus.PAUSED_RETRY || status == PdfStatus.LOCAL_TEXT_ONLY || status == PdfStatus.ERROR) {
                                Button(
                                    onClick = { onRetryBatch(pdf, true) },
                                    modifier = Modifier.testTag("retry_batch_${pdf.id}")
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Reintentar")
                                }
                            }
                            if (status == PdfStatus.PAUSED_RETRY || status == PdfStatus.LOCAL_TEXT_ONLY || status == PdfStatus.ERROR || failedBatchesCount > 0) {
                                OutlinedButton(
                                    onClick = onOpenDiagnosticLogs,
                                    modifier = Modifier.testTag("view_logs_${pdf.id}")
                                ) {
                                    Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Ver registros")
                                }
                            }
                            OutlinedButton(onClick = { editTopicsForPdf = item }) {
                                Icon(Icons.Default.Topic, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Temas")
                            }
                            OutlinedButton(onClick = {
                                replaceTargetPdf = pdf
                                replacePdfLauncher.launch(arrayOf("application/pdf"))
                            }) {
                                Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Sustituir")
                            }
                            TextButton(
                                onClick = { deleteConfirmPdf = pdf },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("delete_pdf_${pdf.id}")
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Eliminar PDF", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Eliminar", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ImportQueueStatusCard(
    queue: List<PdfImportQueueItem>,
    onRetryItem: (String) -> Unit,
    onRetryAllPending: () -> Unit,
    onClearCompleted: () -> Unit,
    onOpenLogs: () -> Unit
) {
    val semantics = LocalSenseiSemanticColors.current
    val failedCount = queue.count { it.status == PdfQueueStatus.FAILED || it.status == PdfQueueStatus.PAUSED }
    val completedCount = queue.count { it.status == PdfQueueStatus.COMPLETED }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth().testTag("import_queue_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Cola de archivos (${queue.size})",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        "Segundo plano (WorkManager) + Flash-Lite • $completedCount listo(s)" +
                            if (failedCount > 0) " • $failedCount con error/pausa" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (failedCount > 0) {
                        OutlinedButton(
                            onClick = onRetryAllPending,
                            modifier = Modifier.testTag("retry_all_pending_button")
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Reintentar todos")
                        }
                    }
                    if (completedCount > 0) {
                        TextButton(onClick = onClearCompleted) {
                            Text("Limpiar listos")
                        }
                    }
                }
            }

            queue.forEach { item ->
                val isErrorOrPaused = item.status == PdfQueueStatus.FAILED || item.status == PdfQueueStatus.PAUSED
                val badgeBg = when (item.status) {
                    PdfQueueStatus.COMPLETED -> MaterialTheme.colorScheme.primaryContainer
                    PdfQueueStatus.FAILED, PdfQueueStatus.PAUSED -> MaterialTheme.colorScheme.errorContainer
                    PdfQueueStatus.RETRYING -> MaterialTheme.colorScheme.tertiaryContainer
                    else -> MaterialTheme.colorScheme.secondaryContainer
                }
                val badgeFg = when (item.status) {
                    PdfQueueStatus.COMPLETED -> MaterialTheme.colorScheme.onPrimaryContainer
                    PdfQueueStatus.FAILED, PdfQueueStatus.PAUSED -> MaterialTheme.colorScheme.onErrorContainer
                    PdfQueueStatus.RETRYING -> MaterialTheme.colorScheme.onTertiaryContainer
                    else -> MaterialTheme.colorScheme.onSecondaryContainer
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth().testTag("queue_item_${item.queueKey}")
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = item.fileName,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )
                            Surface(color = badgeBg, shape = MaterialTheme.shapes.extraSmall) {
                                Text(
                                    text = item.status.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = badgeFg,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }

                        if (item.status == PdfQueueStatus.COPYING || item.status == PdfQueueStatus.RETRYING) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        } else if (item.status == PdfQueueStatus.PROCESSING) {
                            LinearProgressIndicator(
                                progress = {
                                    (item.currentBatch.toFloat() / item.totalBatches.coerceAtLeast(1)).coerceIn(0f, 1f)
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        Text(
                            text = item.errorMessage ?: item.statusDetail,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isErrorOrPaused) MaterialTheme.colorScheme.error
                            else if (item.status == PdfQueueStatus.RETRYING) semantics.gold
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (isErrorOrPaused) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { onRetryItem(item.queueKey) },
                                    modifier = Modifier.testTag("retry_queue_${item.queueKey}")
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Reintentar")
                                }
                                OutlinedButton(onClick = onOpenLogs) {
                                    Text("Ver registros")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ImportPdfOptionsDialog(
    uriCount: Int,
    topics: List<TopicEntity>,
    isOnline: Boolean,
    replacingPdf: PdfDocumentEntity?,
    onOpenNewTopic: () -> Unit,
    onConfirm: (topicIds: List<Long>, startPage: Int?, endPage: Int?, useAi: Boolean, createTopicPerPdf: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var createTopicPerPdf by remember(uriCount, replacingPdf) {
        mutableStateOf(replacingPdf == null && uriCount > 1)
    }
    var selectedTopicIds by remember(topics, createTopicPerPdf) {
        mutableStateOf(
            if (createTopicPerPdf) emptySet()
            else topics.firstOrNull()?.let { setOf(it.id) } ?: emptySet()
        )
    }
    var useCustomRange by remember { mutableStateOf(false) }
    var startPageText by remember { mutableStateOf("1") }
    var endPageText by remember { mutableStateOf("") }
    var useAi by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (replacingPdf != null) "Sustituir \"${replacingPdf.title}\""
                else if (uriCount == 1) "Configurar importación PDF"
                else "Configurar $uriCount PDFs"
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (replacingPdf == null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Crear un tema por cada PDF", style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (uriCount > 1) "Cada uno de los $uriCount PDFs creará su propio tema independiente."
                                else "Crea automáticamente un tema con el nombre del archivo.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = createTopicPerPdf,
                            onCheckedChange = { createTopicPerPdf = it },
                            modifier = Modifier.testTag("create_topic_per_pdf_switch")
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (createTopicPerPdf) "Temas compartidos extra (opcional):"
                        else "Asociar a uno o varios temas:",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onOpenNewTopic) { Text("+ Tema") }
                }
                if (topics.isEmpty() && !createTopicPerPdf) {
                    Text(
                        "Se creará automáticamente el tema \"General\" si no eliges uno.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    topics.forEach { topic ->
                        val checked = topic.id in selectedTopicIds
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    selectedTopicIds = if (it) selectedTopicIds + topic.id else selectedTopicIds - topic.id
                                }
                            )
                            Text(topic.name, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Extraer rango específico de páginas", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = useCustomRange, onCheckedChange = { useCustomRange = it })
                }
                if (useCustomRange) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = startPageText,
                            onValueChange = { startPageText = it.filter(Char::isDigit) },
                            label = { Text("Desde pág.") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = endPageText,
                            onValueChange = { endPageText = it.filter(Char::isDigit) },
                            label = { Text("Hasta pág.") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Subir PDFs y extraer texto o páginas con imágenes usa procesamiento local en tu dispositivo (0 llamadas a IA, 0 consumo de cuota).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val startP = if (useCustomRange) startPageText.toIntOrNull() else null
                val endP = if (useCustomRange) endPageText.toIntOrNull() else null
                onConfirm(selectedTopicIds.toList(), startP, endP, false, createTopicPerPdf)
            }) {
                Text("Guardar localmente")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@Composable
private fun AssignTopicsDialog(
    pdfTitle: String,
    topics: List<TopicEntity>,
    initialTopicIds: Set<Long>,
    onOpenNewTopic: () -> Unit,
    onConfirm: (Set<Long>) -> Unit,
    onDismiss: () -> Unit
) {
    var selected by remember { mutableStateOf(initialTopicIds) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Temas de \"$pdfTitle\"") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Selecciona uno o más temas:")
                    TextButton(onClick = onOpenNewTopic) { Text("+ Tema") }
                }
                topics.forEach { t ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = t.id in selected,
                            onCheckedChange = { checked ->
                                selected = if (checked) selected + t.id else selected - t.id
                            }
                        )
                        Text(t.name)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selected) }) { Text("Aplicar") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@Composable
internal fun OfflinePdfViewerDialog(
    state: PdfViewerState,
    onPageChange: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val semantics = LocalSenseiSemanticColors.current
    val pdf = state.pdf ?: return
    var showChunksTab by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(pdf.title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Lectura 100% sin conexión • Página ${state.currentPage + 1}/${pdf.pageCount}", style = MaterialTheme.typography.labelSmall, color = semantics.success)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Cerrar lector PDF")
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    FilterChip(
                        selected = !showChunksTab,
                        onClick = { showChunksTab = false },
                        label = { Text("Vista página PDF") }
                    )
                    FilterChip(
                        selected = showChunksTab,
                        onClick = { showChunksTab = true },
                        label = { Text("Índice y texto (${state.extractedChunks.size})") }
                    )
                }

                if (!showChunksTab) {
                    Box(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        when {
                            state.isLoading -> CircularProgressIndicator()
                            state.bitmap != null -> {
                                Image(
                                    bitmap = state.bitmap.asImageBitmap(),
                                    contentDescription = "Página ${state.currentPage + 1} del PDF",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            else -> Text("No se pudo renderizar esta página del PDF.")
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { onPageChange(state.currentPage - 1) },
                            enabled = state.currentPage > 0
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Anterior")
                            Spacer(Modifier.width(4.dp))
                            Text("Anterior")
                        }
                        Text("${state.currentPage + 1} / ${pdf.pageCount}", style = MaterialTheme.typography.labelLarge)
                        OutlinedButton(
                            onClick = { onPageChange(state.currentPage + 1) },
                            enabled = state.currentPage < pdf.pageCount - 1
                        ) {
                            Text("Siguiente")
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Siguiente")
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(state.extractedChunks, key = { it.id }) { chunk ->
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("${chunk.chapterTitle} (págs. ${chunk.startPage}–${chunk.endPage})", style = MaterialTheme.typography.titleMedium)
                                    if (chunk.aiSummary.isNotBlank()) {
                                        Text(chunk.aiSummary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                                    }
                                    Text(chunk.contentText.take(600), style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConceptMapViewerDialog(
    pdf: PdfDocumentEntity,
    concepts: List<ConceptEntity>,
    sections: List<PdfConceptSectionEntity>,
    coverage: ConceptCoverageSummary,
    diagnostics: ConceptMapPdfDiagnostics?,
    ocrSnapshot: PdfOcrPdfStatusSnapshot? = null,
    onDismiss: () -> Unit
) {
    val semantics = LocalSenseiSemanticColors.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedMasteryFilter by remember { mutableStateOf<ConceptMasteryState?>(null) }
    var onlyOcrFilter by remember { mutableStateOf(false) }
    var showSectionDiagnostics by remember { mutableStateOf(false) }
    var showDiscardedSamples by remember { mutableStateOf(false) }

    val ocrPagesSet = ocrSnapshot?.completedOcrPages.orEmpty()
    val imageOnlyOcrSet = ocrSnapshot?.imageOnlyOcrPages.orEmpty()
    val safeStart = pdf.rangeStartPage.coerceIn(1, pdf.pageCount.coerceAtLeast(1))
    val safeEnd = pdf.rangeEndPage.coerceIn(safeStart, pdf.pageCount.coerceAtLeast(1))
    val gapReport = remember(pdf.id, safeStart, safeEnd, concepts, sections, imageOnlyOcrSet) {
        ConceptMapGenerator.computePageCoverageGaps(safeStart, safeEnd, concepts, sections, imageOnlyOcrSet)
    }

    val conceptsPerSection = remember(concepts, sections) {
        sections.associate { sec ->
            val secRange = sec.startPage..sec.endPage
            val count = concepts.count { c ->
                val pages = c.pagesCsv.split(',').mapNotNull { it.trim().toIntOrNull() }
                if (pages.isNotEmpty()) pages.any { it in secRange }
                else (c.startPage <= sec.endPage && c.endPage >= sec.startPage)
            }
            sec.sectionIndex to count
        }
    }

    val ocrConceptsCount = remember(concepts, ocrPagesSet) {
        if (ocrPagesSet.isEmpty()) 0
        else concepts.count { c ->
            val pages = c.pagesCsv.split(',').mapNotNull { it.trim().toIntOrNull() }
                .ifEmpty { (c.startPage..c.endPage).toList() }
            pages.any { it in ocrPagesSet }
        }
    }

    val filteredConcepts = remember(concepts, searchQuery, selectedMasteryFilter, onlyOcrFilter, ocrPagesSet) {
        val q = searchQuery.trim().lowercase()
        concepts.filter { c ->
            val masteryOk = selectedMasteryFilter == null ||
                ConceptMasteryState.fromId(c.masteryState) == selectedMasteryFilter
            val ocrOk = if (!onlyOcrFilter) {
                true
            } else {
                val pages = c.pagesCsv.split(',').mapNotNull { it.trim().toIntOrNull() }
                    .ifEmpty { (c.startPage..c.endPage).toList() }
                pages.any { it in ocrPagesSet }
            }
            val queryOk = q.isBlank() ||
                c.conceptName.lowercase().contains(q) ||
                c.sourceExcerpt.lowercase().contains(q) ||
                c.pagesCsv.contains(q)
            masteryOk && ocrOk && queryOk
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Mapa de conceptos • ${pdf.title}",
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${coverage.formatSummaryLine()} • Págs. $safeStart–$safeEnd (${gapReport.coveredPagesCount}/${gapReport.totalPagesInRange} págs. cubiertas)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_concept_map_viewer")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Cerrar mapa de conceptos")
                    }
                }

                // Diagnostic Summary: Pages without concepts, Noise Filter count & Section breakdown toggle
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth().testTag("concept_map_diagnostics_card")
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            FilterChip(
                                selected = showSectionDiagnostics,
                                onClick = { showSectionDiagnostics = !showSectionDiagnostics },
                                label = {
                                    Text(
                                        if (showSectionDiagnostics) "Ocultar secciones (${sections.size})"
                                        else "Secciones (${sections.size})"
                                    )
                                },
                                modifier = Modifier.testTag("toggle_section_diagnostics")
                            )
                            val filteredCount = diagnostics?.filteredNoiseCount ?: 0
                            if (filteredCount > 0) {
                                FilterChip(
                                    selected = showDiscardedSamples,
                                    onClick = { showDiscardedSamples = !showDiscardedSamples },
                                    label = { Text("Descartados: $filteredCount") },
                                    modifier = Modifier.testTag("toggle_discarded_noise")
                                )
                            }
                        }

                        if (gapReport.allZeroConceptPages.isNotEmpty()) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                                shape = MaterialTheme.shapes.extraSmall,
                                modifier = Modifier.fillMaxWidth().testTag("concept_map_empty_pages_warning")
                            ) {
                                Column(
                                    modifier = Modifier.padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "Páginas sin conceptos (${gapReport.allZeroConceptPages.size})",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    if (gapReport.emptyWithTextPages.isNotEmpty()) {
                                        Text(
                                            text = "Con texto pero 0 conceptos: págs. ${gapReport.emptyWithTextPages.joinToString(", ")}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                    if (gapReport.noTextPages.isNotEmpty()) {
                                        Text(
                                            text = "Sin texto embebido (escaneadas): págs. ${gapReport.noTextPages.joinToString(", ")}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (gapReport.failedPages.isNotEmpty()) {
                                        Text(
                                            text = "Con error de extracción: págs. ${gapReport.failedPages.joinToString(", ")}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        } else if (sections.isNotEmpty()) {
                            Text(
                                text = "Todas las páginas del rango $safeStart–$safeEnd tienen conceptos o están cubiertas.",
                                style = MaterialTheme.typography.labelSmall,
                                color = semantics.success
                            )
                        }
                        if (gapReport.imageOnlyOcrPages.isNotEmpty()) {
                            Text(
                                text = "Solo imagen (descrita por OCR, sin conceptos inventados): págs. ${gapReport.imageOnlyOcrPages.joinToString(", ")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("concept_map_image_only_pages_note")
                            )
                        }

                        if (showDiscardedSamples && diagnostics != null && diagnostics.discardedSamples.isNotEmpty()) {
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = MaterialTheme.shapes.extraSmall,
                                modifier = Modifier.fillMaxWidth().testTag("concept_map_discarded_list")
                            ) {
                                Column(
                                    modifier = Modifier.padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "Metadatos descartados determinísticamente (${diagnostics.filteredNoiseCount}):",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    diagnostics.discardedSamples.forEach { sample ->
                                        Text(
                                            text = "• $sample",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (showSectionDiagnostics && sections.isNotEmpty()) {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("concept_map_sections_status_list"),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(sections, key = { it.sectionIndex }) { sec ->
                            val secCount = conceptsPerSection[sec.sectionIndex] ?: 0
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Sección ${sec.sectionIndex + 1} (págs. ${sec.startPage}–${sec.endPage})",
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        Surface(
                                            color = when (sec.status) {
                                                ConceptMapGenerator.SECTION_STATUS_INDEXED -> semantics.success.copy(alpha = 0.16f)
                                                ConceptMapGenerator.SECTION_STATUS_FAILED -> MaterialTheme.colorScheme.errorContainer
                                                ConceptMapGenerator.SECTION_STATUS_NO_TEXT -> MaterialTheme.colorScheme.tertiaryContainer
                                                else -> MaterialTheme.colorScheme.surfaceVariant
                                            },
                                            shape = MaterialTheme.shapes.extraSmall
                                        ) {
                                            Text(
                                                text = "${sec.status} • $secCount conceptos",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = when (sec.status) {
                                                    ConceptMapGenerator.SECTION_STATUS_INDEXED -> semantics.success
                                                    ConceptMapGenerator.SECTION_STATUS_FAILED -> MaterialTheme.colorScheme.onErrorContainer
                                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    if (sec.lastErrorMessage.isNotBlank()) {
                                        Text(
                                            text = sec.lastErrorMessage,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (sec.status == ConceptMapGenerator.SECTION_STATUS_FAILED) MaterialTheme.colorScheme.error
                                            else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Buscar concepto o página (ej. 62)...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("concept_map_search_input")
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilterChip(
                            selected = selectedMasteryFilter == null,
                            onClick = { selectedMasteryFilter = null },
                            label = { Text("Todos (${concepts.size})") }
                        )
                        ConceptMasteryState.entries.forEach { state ->
                            val count = concepts.count { ConceptMasteryState.fromId(it.masteryState) == state }
                            FilterChip(
                                selected = selectedMasteryFilter == state,
                                onClick = {
                                    selectedMasteryFilter = if (selectedMasteryFilter == state) null else state
                                },
                                label = { Text("${state.label} ($count)") }
                            )
                        }
                        if (ocrPagesSet.isNotEmpty()) {
                            FilterChip(
                                selected = onlyOcrFilter,
                                onClick = { onlyOcrFilter = !onlyOcrFilter },
                                label = { Text("Solo OCR ($ocrConceptsCount)") },
                                modifier = Modifier.testTag("filter_ocr_concepts")
                            )
                        }
                    }

                    if (filteredConcepts.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "No hay conceptos que coincidan con el filtro.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .testTag("concept_map_viewer_list"),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(filteredConcepts, key = { it.id }) { concept ->
                                val mastery = ConceptMasteryState.fromId(concept.masteryState)
                                val typeLabel = ConceptType.fromRaw(concept.conceptType).label
                                val impLabel = ConceptImportance.fromRaw(concept.importance).label
                                val relatedList = remember(concept.relatedConceptKeysJson) {
                                    runCatching {
                                        val arr = JSONArray(concept.relatedConceptKeysJson)
                                        (0 until arr.length()).mapNotNull { i ->
                                            arr.optString(i).trim().takeIf(String::isNotEmpty)
                                        }
                                    }.getOrDefault(emptyList())
                                }
                                val conceptPages = remember(concept.pagesCsv, concept.startPage, concept.endPage) {
                                    concept.pagesCsv.split(',').mapNotNull { it.trim().toIntOrNull() }
                                        .ifEmpty { (concept.startPage..concept.endPage).toList() }
                                }
                                val isFromOcr = conceptPages.any { it in ocrPagesSet }
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.primaryContainer,
                                                shape = MaterialTheme.shapes.extraSmall
                                            ) {
                                                Text(
                                                    text = "Pág(s). ${concept.pagesCsv}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                            if (isFromOcr) {
                                                Surface(
                                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                                    shape = MaterialTheme.shapes.extraSmall,
                                                    modifier = Modifier.testTag("concept_ocr_badge_${concept.id}")
                                                ) {
                                                    Text(
                                                        text = "OCR",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                            Surface(
                                                color = MaterialTheme.colorScheme.secondaryContainer,
                                                shape = MaterialTheme.shapes.extraSmall
                                            ) {
                                                Text(
                                                    text = typeLabel,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                            Surface(
                                                color = MaterialTheme.colorScheme.surfaceVariant,
                                                shape = MaterialTheme.shapes.extraSmall
                                            ) {
                                                Text(
                                                    text = "Imp. $impLabel",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                            Surface(
                                                color = when (mastery) {
                                                    ConceptMasteryState.MASTERED -> semantics.success.copy(alpha = 0.16f)
                                                    ConceptMasteryState.WEAK -> MaterialTheme.colorScheme.errorContainer
                                                    ConceptMasteryState.SEEN -> MaterialTheme.colorScheme.tertiaryContainer
                                                    ConceptMasteryState.UNSEEN -> MaterialTheme.colorScheme.surfaceVariant
                                                },
                                                shape = MaterialTheme.shapes.extraSmall
                                            ) {
                                                Text(
                                                    text = mastery.label,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = when (mastery) {
                                                        ConceptMasteryState.MASTERED -> semantics.success
                                                        ConceptMasteryState.WEAK -> MaterialTheme.colorScheme.onErrorContainer
                                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                                    },
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = concept.conceptName,
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Text(
                                            text = concept.sourceExcerpt,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (relatedList.isNotEmpty()) {
                                            Text(
                                                text = "Relacionados: ${relatedList.joinToString(", ")}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
