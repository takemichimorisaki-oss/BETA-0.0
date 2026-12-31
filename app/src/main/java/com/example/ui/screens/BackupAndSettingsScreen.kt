package com.example.ui.screens

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.ai.GeminiRateLimiterQueue
import com.example.data.backup.BackupExportSummary
import com.example.data.local.UserStudyPreferences
import com.example.data.pdf.PdfVaultManager
import com.example.model.CountryTheme
import com.example.model.StorageStats
import com.example.ui.BackupOperationStatus
import com.example.ui.components.JapaneseDojoBannerStrip
import com.example.ui.components.PenguinFishPill
import com.example.ui.components.SakuraBlossomMotifIcon
import com.example.ui.theme.LocalSenseiSemanticColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

internal data class PendingRestoreSelection(
    val uri: Uri,
    val displayName: String
)

internal class RestoreConfirmationController(
    private val onConfirmRestore: (Uri) -> Unit
) {
    var pendingRestore by mutableStateOf<PendingRestoreSelection?>(null)
        private set

    fun requestRestore(uri: Uri, displayName: String) {
        pendingRestore = PendingRestoreSelection(
            uri = uri,
            displayName = displayName.ifBlank { "respaldo" }
        )
    }

    fun cancel() {
        pendingRestore = null
    }

    fun confirm() {
        val current = pendingRestore ?: return
        pendingRestore = null
        onConfirmRestore(current.uri)
    }
}

internal fun resolveDocumentDisplayName(context: Context, uri: Uri): String {
    val fromQuery = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else null
        }
    }.getOrNull()
    return fromQuery?.takeIf { it.isNotBlank() }
        ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        ?: "respaldo.zip"
}

@Composable
internal fun RestoreBackupConfirmDialog(
    selection: PendingRestoreSelection,
    onCancel: () -> Unit,
    onConfirm: () -> Unit
) {
    val semantics = LocalSenseiSemanticColors.current
    AlertDialog(
        onDismissRequest = onCancel,
        icon = {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = semantics.gold
            )
        },
        title = {
            Text(
                text = "¿Restaurar respaldo?",
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Archivo: ${selection.displayName}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
                Text(
                    text = "Se combina / agrega: temas, PDFs con SHA-256 coincidente (junto con sus fragmentos), mapas de conceptos, secciones y tarjetas sin duplicar ni retroceder tu progreso. Los PDFs sin SHA-256 comprobable se crean aparte y se te avisa (límite 100 PDFs). Preguntas, errores y sesiones se agregan.",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = "Se reemplaza (si el archivo lo incluye): solo los ajustes más nuevos o si tu equipo aún no tenía datos (plan de estudio, paleta, sonido y notificaciones). Recordatorios se combinan por id, días completados se suman y Pingüi conserva tus logros y desbloqueos.",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = "Todavía puede duplicarse si restauras el mismo archivo dos veces: preguntas, errores, sesiones de estudio y registros de PDF que no tengan SHA-256 comprobable. Los archivos antiguos sin tarjetas ni mapas siguen funcionando.",
                    style = MaterialTheme.typography.labelSmall,
                    color = semantics.gold
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("confirm_restore_backup_button")
            ) {
                Text("Restaurar ahora")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onCancel,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("cancel_restore_backup_button")
            ) {
                Text("Cancelar")
            }
        }
    )
}

@Composable
fun BackupAndSettingsScreen(
    storageStats: StorageStats,
    preferences: UserStudyPreferences,
    backupBusy: Boolean,
    exportPreview: BackupExportSummary?,
    isOnline: Boolean,
    onPrepareExportPreview: (includePdfFiles: Boolean) -> Unit,
    onExportBackup: (uri: Uri, includePdfFiles: Boolean) -> Unit,
    onRestoreBackup: (uri: Uri) -> Unit,
    onSelectCountryTheme: (CountryTheme) -> Unit,
    onOpenPaletteSheet: () -> Unit,
    onOpenPersonalitySheet: () -> Unit,
    onOpenVoiceStudio: () -> Unit = {},
    onOpenDiagnosticLogs: () -> Unit,
    onSetGeminiRpmLimit: (Int) -> Unit = {},
    penguinAnimationsEnabled: Boolean = true,
    onTogglePenguinAnimations: (Boolean) -> Unit = {},
    backupStatus: BackupOperationStatus = BackupOperationStatus.Idle,
    onDismissBackupStatus: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val semantics = LocalSenseiSemanticColors.current
    var includePdfsInExport by remember { mutableStateOf(false) }
    var showConfirmExportDialog by remember { mutableStateOf(false) }
    val restoreController = remember(onRestoreBackup) {
        RestoreConfirmationController(onConfirmRestore = onRestoreBackup)
    }

    LaunchedEffect(includePdfsInExport) {
        onPrepareExportPreview(includePdfsInExport)
    }

    val createBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            onExportBackup(uri, includePdfsInExport)
        }
    }

    val restoreBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val fileName = resolveDocumentDisplayName(context, uri)
            restoreController.requestRestore(uri, fileName)
        }
    }

    if (showConfirmExportDialog) {
        AlertDialog(
            onDismissRequest = { showConfirmExportDialog = false },
            title = {
                Text(
                    if (includePdfsInExport) "Crear respaldo completo"
                    else "Crear respaldo ligero",
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                val estSize = PdfVaultManager.formatSize(exportPreview?.estimatedBytes ?: 0L)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = if (includePdfsInExport) {
                            "SÍ incluye los archivos PDF copiados (${storageStats.pdfCount} PDFs, aprox. $estSize)."
                        } else {
                            "NO incluye los archivos PDF originales (aprox. $estSize)."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Incluye temas, lista y texto indexado de PDFs (con su huella SHA-256 cuando está disponible), preguntas, errores, sesiones, tarjetas, mapas de conceptos y secciones, plan, recordatorios, paleta, ajustes y datos de Pingüi.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmExportDialog = false
                        val suffix = if (includePdfsInExport) "completo" else "ligero"
                        createBackupLauncher.launch("sensei_pingui_respaldo_$suffix.zip")
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Elegir ubicación")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showConfirmExportDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancelar")
                }
            }
        )
    }

    restoreController.pendingRestore?.let { pending ->
        RestoreBackupConfirmDialog(
            selection = pending,
            onCancel = restoreController::cancel,
            onConfirm = restoreController::confirm
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            JapaneseDojoBannerStrip(
                title = "Respaldo y ajustes",
                subtitle = "Guarda y recupera tu progreso"
            )
        }

        // Clear live status banner (InProgress / Success / Error)
        val effectiveStatus = when {
            backupStatus is BackupOperationStatus.InProgress -> backupStatus
            backupBusy -> BackupOperationStatus.InProgress("Procesando respaldo...")
            else -> backupStatus
        }
        if (effectiveStatus !is BackupOperationStatus.Idle) {
            item {
                val (bg, border, iconTint) = when (effectiveStatus) {
                    is BackupOperationStatus.InProgress -> Triple(
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.52f),
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                        MaterialTheme.colorScheme.primary
                    )
                    is BackupOperationStatus.Success -> Triple(
                        semantics.success.copy(alpha = 0.14f),
                        semantics.success.copy(alpha = 0.45f),
                        semantics.success
                    )
                    is BackupOperationStatus.Error -> Triple(
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                        MaterialTheme.colorScheme.error.copy(alpha = 0.5f),
                        MaterialTheme.colorScheme.error
                    )
                    BackupOperationStatus.Idle -> Triple(
                        MaterialTheme.colorScheme.surface,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.28f),
                        MaterialTheme.colorScheme.primary
                    )
                }
                Surface(
                    color = bg,
                    border = BorderStroke(1.dp, border),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("backup_status_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        when (effectiveStatus) {
                            is BackupOperationStatus.InProgress -> CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = iconTint
                            )
                            is BackupOperationStatus.Success -> Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Respaldo completado",
                                tint = iconTint,
                                modifier = Modifier.size(20.dp)
                            )
                            is BackupOperationStatus.Error -> Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = "Error en respaldo",
                                tint = iconTint,
                                modifier = Modifier.size(20.dp)
                            )
                            BackupOperationStatus.Idle -> Unit
                        }
                        val statusText = when (effectiveStatus) {
                            is BackupOperationStatus.InProgress -> effectiveStatus.message
                            is BackupOperationStatus.Success -> effectiveStatus.message
                            is BackupOperationStatus.Error -> effectiveStatus.message
                            BackupOperationStatus.Idle -> ""
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        if (effectiveStatus !is BackupOperationStatus.InProgress) {
                            IconButton(
                                onClick = onDismissBackupStatus,
                                modifier = Modifier.testTag("dismiss_backup_status_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Cerrar aviso",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Section 1: Crear respaldo
        item {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
                modifier = Modifier.fillMaxWidth().testTag("create_backup_card")
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Backup, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Crear respaldo", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        }
                        PenguinFishPill()
                    }

                    if (preferences.lastBackupTimestamp > 0L) {
                        val dateStr = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
                            .format(Date(preferences.lastBackupTimestamp))
                        Text("Último: $dateStr", style = MaterialTheme.typography.labelSmall, color = semantics.success)
                    }

                    // Mode 1: Ligero
                    Surface(
                        color = if (!includePdfsInExport) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        border = BorderStroke(
                            1.dp,
                            if (!includePdfsInExport) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                            else MaterialTheme.colorScheme.outline.copy(alpha = 0.22f)
                        ),
                        shape = MaterialTheme.shapes.medium,
                        onClick = { includePdfsInExport = false },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = !includePdfsInExport, onClick = { includePdfsInExport = false })
                            Spacer(Modifier.width(6.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Ligero (sin archivos PDF)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Guarda temas, preguntas, errores, sesiones, texto indexado, plan, ajustes y Pingüi. No guarda los archivos .pdf.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // Mode 2: Completo con PDFs
                    Surface(
                        color = if (includePdfsInExport) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        border = BorderStroke(
                            1.dp,
                            if (includePdfsInExport) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                            else MaterialTheme.colorScheme.outline.copy(alpha = 0.22f)
                        ),
                        shape = MaterialTheme.shapes.medium,
                        onClick = { includePdfsInExport = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = includePdfsInExport, onClick = { includePdfsInExport = true })
                            Spacer(Modifier.width(6.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Completo (con archivos PDF)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Incluye todo lo anterior más las copias internas de tus PDFs (máx. ${storageStats.maxPdfLimit}). Archivo más pesado.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Text(
                        text = "Incluye tarjetas y mapas de conceptos (con su estado de repaso). Los respaldos antiguos siguen siendo compatibles.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    exportPreview?.let { prev ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "${prev.topicCount} temas • ${prev.pdfCount} PDFs • ${prev.questionCount} preguntas • ${prev.errorCount} errores • ${prev.flashcardCount} tarjetas • ${prev.conceptCount} conceptos • ~${PdfVaultManager.formatSize(prev.estimatedBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }

                    Button(
                        onClick = { showConfirmExportDialog = true },
                        enabled = !backupBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("export_backup_button")
                    ) {
                        if (backupBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Procesando...")
                        } else {
                            Icon(Icons.Default.FolderZip, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Crear respaldo (.zip)")
                        }
                    }
                }
            }
        }

        // Section 2: Restaurar (clearly separated card)
        item {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
                modifier = Modifier.fillMaxWidth().testTag("restore_backup_card")
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Restore, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Text("Restaurar", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        text = "Selecciona un archivo .zip o .json compatible (incluidos respaldos anteriores). Verás un resumen y advertencia antes de restaurar.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { restoreBackupLauncher.launch(arrayOf("application/zip", "application/json", "*/*")) },
                        enabled = !backupBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("restore_backup_button")
                    ) {
                        Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Elegir archivo para restaurar")
                    }
                }
            }
        }

        // Section label: Ajustes
        item {
            Text(
                text = "Ajustes",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        // Country Theme Selector Card
        item {
            val activeCountry = preferences.colorPalette.countryTheme
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Public, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column {
                            Text("Temática por país", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Colores, fondos y ropa tradicional de Pingüi.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    CountryTheme.entries.forEach { country ->
                        val selected = country == activeCountry
                        val palette = country.defaultPalette
                        Surface(
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            border = if (selected) BorderStroke(1.25.dp, MaterialTheme.colorScheme.primary) else null,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectCountryTheme(country) }
                                .testTag("country_theme_${country.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(country.flagLabel, style = MaterialTheme.typography.titleLarge)
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = country.countryName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = country.motifSummary,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        Modifier
                                            .size(14.dp)
                                            .clip(CircleShape)
                                            .background(Color(palette.primaryHex))
                                            .border(0.8.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                    )
                                    Box(
                                        Modifier
                                            .size(14.dp)
                                            .clip(CircleShape)
                                            .background(Color(palette.secondaryHex))
                                            .border(0.8.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                    )
                                    if (selected) {
                                        Icon(
                                            Icons.Default.CheckCircle,
                                            contentDescription = "Temática activa",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Dynamic Color Palette Selector Card
        item {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SakuraBlossomMotifIcon(size = 18.dp)
                            Text("Paleta: ${preferences.colorPalette.title}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            text = preferences.colorPalette.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(16.dp).clip(CircleShape).background(Color(preferences.colorPalette.primaryHex)).border(0.8.dp, MaterialTheme.colorScheme.outline, CircleShape))
                            Box(Modifier.size(16.dp).clip(CircleShape).background(Color(preferences.colorPalette.secondaryHex)).border(0.8.dp, MaterialTheme.colorScheme.outline, CircleShape))
                            Box(Modifier.size(16.dp).clip(CircleShape).background(Color(preferences.colorPalette.tertiaryHex)).border(0.8.dp, MaterialTheme.colorScheme.outline, CircleShape))
                            Box(Modifier.size(16.dp).clip(CircleShape).background(Color(preferences.colorPalette.surfacePreviewHex)).border(0.8.dp, MaterialTheme.colorScheme.outline, CircleShape))
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Button(
                        onClick = onOpenPaletteSheet,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("settings_open_palette_button")
                    ) {
                        Text("Cambiar")
                    }
                }
            }
        }

        // Gemini API RPM Quota Control Card
        item {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_rpm_control")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Speed,
                                contentDescription = "Límite de peticiones por minuto",
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Límite de cuota Gemini (RPM)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            text = "${preferences.geminiRpmLimit} RPM",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("rpm_value_text")
                        )
                    }
                    Text(
                        text = "Evita errores 429 al indexar (predeterminado: ${GeminiRateLimiterQueue.DEFAULT_RPM} RPM).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = preferences.geminiRpmLimit.toFloat(),
                        onValueChange = { onSetGeminiRpmLimit(it.roundToInt()) },
                        valueRange = GeminiRateLimiterQueue.MIN_RPM.toFloat()..GeminiRateLimiterQueue.MAX_RPM.toFloat(),
                        steps = (GeminiRateLimiterQueue.MAX_RPM - GeminiRateLimiterQueue.MIN_RPM - 1).coerceAtLeast(0)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { onSetGeminiRpmLimit(preferences.geminiRpmLimit - 1) },
                            enabled = preferences.geminiRpmLimit > GeminiRateLimiterQueue.MIN_RPM,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("rpm_decrease_button")
                        ) {
                            Text("-1")
                        }
                        TextButton(
                            onClick = { onSetGeminiRpmLimit(GeminiRateLimiterQueue.DEFAULT_RPM) },
                            enabled = preferences.geminiRpmLimit != GeminiRateLimiterQueue.DEFAULT_RPM,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Predeterminado (${GeminiRateLimiterQueue.DEFAULT_RPM})")
                        }
                        OutlinedButton(
                            onClick = { onSetGeminiRpmLimit(preferences.geminiRpmLimit + 1) },
                            enabled = preferences.geminiRpmLimit < GeminiRateLimiterQueue.MAX_RPM,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("rpm_increase_button")
                        ) {
                            Text("+1")
                        }
                    }
                }
            }
        }

        // Pingüi animations toggle
        item {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_penguin_animations_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Animaciones de Pingüi",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Respiración, parpadeo, saltos y confeti.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = penguinAnimationsEnabled,
                        onCheckedChange = onTogglePenguinAnimations,
                        modifier = Modifier.testTag("settings_penguin_animations_switch")
                    )
                }
            }
        }

        // Privacy, Voices & Diagnostics Card (preserves all existing actions)
        item {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.CloudOff, contentDescription = null, tint = semantics.success, modifier = Modifier.size(18.dp))
                        Text(
                            text = if (isOnline) "Conectado" else "Sin conexión",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Security, contentDescription = null, tint = semantics.gold, modifier = Modifier.size(18.dp))
                        Text("Permisos mínimos", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        "Solo lee los PDFs o respaldos que eliges manualmente. Tus datos se guardan en el teléfono (hasta ${storageStats.maxPdfLimit} PDFs).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Text("Sin cuenta obligatoria", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = onOpenPersonalitySheet,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Text("Personalidad y voces")
                    }
                    OutlinedButton(
                        onClick = onOpenVoiceStudio,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("open_voice_studio_button")
                    ) {
                        Text("Estudio de voces")
                    }
                    OutlinedButton(
                        onClick = onOpenDiagnosticLogs,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("open_diagnostic_logs_button")
                    ) {
                        Text("Registros de diagnóstico")
                    }
                }
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}
