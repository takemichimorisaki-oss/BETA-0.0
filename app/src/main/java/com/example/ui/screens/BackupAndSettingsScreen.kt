package com.example.ui.screens

import android.net.Uri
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.ai.GeminiRateLimiterQueue
import com.example.data.backup.BackupExportSummary
import com.example.data.local.UserStudyPreferences
import com.example.data.pdf.PdfVaultManager
import com.example.model.CountryTheme
import com.example.model.StorageStats
import com.example.ui.components.PenguinFishPill
import com.example.ui.components.SakuraBlossomMotifIcon
import com.example.ui.components.SeigaihaWaveDivider
import com.example.ui.components.ToriiGateMotifIcon
import com.example.ui.theme.LocalSenseiSemanticColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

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
    onOpenDiagnosticLogs: () -> Unit,
    onSetGeminiRpmLimit: (Int) -> Unit = {},
    penguinAnimationsEnabled: Boolean = true,
    onTogglePenguinAnimations: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val semantics = LocalSenseiSemanticColors.current
    var includePdfsInExport by remember { mutableStateOf(false) }
    var showConfirmExportDialog by remember { mutableStateOf(false) }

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
            onRestoreBackup(uri)
        }
    }

    if (showConfirmExportDialog) {
        AlertDialog(
            onDismissRequest = { showConfirmExportDialog = false },
            title = {
                Text(
                    if (includePdfsInExport) "Confirmar Respaldo Completo (con PDFs)"
                    else "Confirmar Respaldo Ligero"
                )
            },
            text = {
                val estSize = PdfVaultManager.formatSize(exportPreview?.estimatedBytes ?: 0L)
                Text(
                    if (includePdfsInExport) {
                        "Este respaldo incluirá tu historial de estudio, errores, temas, preguntas Y las copias internas de tus ${storageStats.pdfCount} PDFs (aprox. $estSize). Puede tardar más y pesar bastante si tienes archivos grandes."
                    } else {
                        "Este respaldo ligero incluirá únicamente tu historial de estudio, errores, temas, tarjetas y la lista/estructura de tus PDFs (aprox. $estSize). NO incluye los binarios PDF, por lo que será rápido y muy ligero."
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showConfirmExportDialog = false
                    val suffix = if (includePdfsInExport) "completo" else "ligero"
                    createBackupLauncher.launch("sensei_pingui_respaldo_$suffix.zip")
                }) {
                    Text("Elegir carpeta y guardar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmExportDialog = false }) { Text("Cancelar") }
            }
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                        ToriiGateMotifIcon(size = 22.dp)
                        Text(
                            "Respaldo y Dojo Local",
                            style = MaterialTheme.typography.headlineMedium
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    PenguinFishPill()
                }
                Text(
                    "Todos tus PDFs, temas, progreso, paleta japonesa y mascota Pingüi viven siempre en el almacenamiento interno del teléfono, sin exigir cuenta ni conexión.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SeigaihaWaveDivider()
            }
        }

        // Country Theme Selector Card (Japón, El Salvador, México, Corea, China)
        item {
            val activeCountry = preferences.colorPalette.countryTheme
            Card(modifier = Modifier.fillMaxWidth()) {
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
                            Text("Temática por país", style = MaterialTheme.typography.titleLarge)
                            Text(
                                "Cambia colores, fondos, decoraciones originales y ropa tradicional de Pingüinito.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    CountryTheme.entries.forEach { country ->
                        val selected = country == activeCountry
                        val palette = country.defaultPalette
                        Surface(
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant,
                            border = if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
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
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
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
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SakuraBlossomMotifIcon(size = 20.dp)
                            Text("Paleta: ${preferences.colorPalette.title} (${preferences.colorPalette.subtitleTag})", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = preferences.colorPalette.description,
                            style = MaterialTheme.typography.bodyMedium,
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
                        modifier = Modifier.testTag("settings_open_palette_button")
                    ) {
                        Text("Cambiar")
                    }
                }
            }
        }

        // Export Backup Card
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Backup, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Exportar respaldo manual (.zip)", style = MaterialTheme.typography.titleLarge)
                    }

                    if (preferences.lastBackupTimestamp > 0L) {
                        val dateStr = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
                            .format(Date(preferences.lastBackupTimestamp))
                        Text("Último respaldo: $dateStr", style = MaterialTheme.typography.labelMedium, color = semantics.success)
                    }

                    // Mode 1: Lightweight
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (!includePdfsInExport) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant
                        ),
                        onClick = { includePdfsInExport = false }
                    ) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = !includePdfsInExport, onClick = { includePdfsInExport = false })
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Respaldo ligero (solo historial, temas y lista)", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Archivo rápido y pequeño: guarda errores, progreso, temas, preguntas y estructura sin copiar los archivos PDF.",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }

                    // Mode 2: Full with PDFs
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (includePdfsInExport) MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant
                        ),
                        onClick = { includePdfsInExport = true }
                    ) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = includePdfsInExport, onClick = { includePdfsInExport = true })
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Respaldo completo (incluye PDFs copiados)", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Ideal para cambiar de celular: empaqueta los hasta ${storageStats.maxPdfLimit} PDFs internos. Puede ser pesado y tardar más según su tamaño.",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }

                    exportPreview?.let { prev ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Resumen estimado: ${prev.topicCount} temas • ${prev.pdfCount} PDFs • ${prev.questionCount} preguntas • ${prev.errorCount} errores • Tamaño aprox. ${PdfVaultManager.formatSize(prev.estimatedBytes)}",
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    Button(
                        onClick = { showConfirmExportDialog = true },
                        enabled = !backupBusy,
                        modifier = Modifier.fillMaxWidth().testTag("export_backup_button")
                    ) {
                        if (backupBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Procesando archivo...")
                        } else {
                            Icon(Icons.Default.FolderZip, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Exportar respaldo manual")
                        }
                    }
                }
            }
        }

        // Import / Restore Card
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Restore, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Text("Importar / Restaurar respaldo", style = MaterialTheme.typography.titleLarge)
                    }
                    Text(
                        "Si cambiaste de teléfono o reinstalaste Sensei Pingüi, selecciona tu archivo .zip o .json previo para recuperar tu historial, temas, preguntas y PDFs incluidos.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedButton(
                        onClick = { restoreBackupLauncher.launch(arrayOf("application/zip", "application/json", "*/*")) },
                        enabled = !backupBusy,
                        modifier = Modifier.fillMaxWidth().testTag("restore_backup_button")
                    ) {
                        Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Seleccionar respaldo para restaurar")
                    }
                }
            }
        }

        // Gemini API RPM Quota Control Card
        item {
            Card(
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
                                text = "Control de cuota Gemini (RPM)",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        Text(
                            text = "${preferences.geminiRpmLimit} RPM",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("rpm_value_text")
                        )
                    }
                    Text(
                        text = "Limita las peticiones por minuto para evitar errores 429 durante la indexación (predeterminado: ${GeminiRateLimiterQueue.DEFAULT_RPM} RPM).",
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
                            modifier = Modifier.testTag("rpm_decrease_button")
                        ) {
                            Text("-1 RPM")
                        }
                        TextButton(
                            onClick = { onSetGeminiRpmLimit(GeminiRateLimiterQueue.DEFAULT_RPM) },
                            enabled = preferences.geminiRpmLimit != GeminiRateLimiterQueue.DEFAULT_RPM
                        ) {
                            Text("Predeterminado (${GeminiRateLimiterQueue.DEFAULT_RPM})")
                        }
                        OutlinedButton(
                            onClick = { onSetGeminiRpmLimit(preferences.geminiRpmLimit + 1) },
                            enabled = preferences.geminiRpmLimit < GeminiRateLimiterQueue.MAX_RPM,
                            modifier = Modifier.testTag("rpm_increase_button")
                        ) {
                            Text("+1 RPM")
                        }
                    }
                }
            }
        }

        // Pingüi animations toggle
        item {
            Card(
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
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Activa respiración, parpadeo, saltos, confeti y bostezos de la mascota.",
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

        // Offline vs Network & Permissions Transparency
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.CloudOff, contentDescription = null, tint = semantics.success)
                        Text("Modo sin conexión vs. Red", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "Estado actual: ${if (isOnline) "Conectado (IA, diagramas y voz remota listos)" else "Sin conexión (lector PDF, tarjetas, simulacros locales e historial 100% activos)"}.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Security, contentDescription = null, tint = semantics.gold)
                        Text("Permisos mínimos necesarios", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "• Selector nativo SAF: solo lee el PDF o respaldo que eliges manualmente (sin acceso global al almacenamiento).\n" +
                            "• Almacenamiento interno privado: conserva hasta ${storageStats.maxPdfLimit} PDFs y tu progreso al actualizar desde Google Play.\n" +
                            "• Audio TTS local y acceso opcional a Internet para funciones IA.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Modo 100% local sin inicio de sesión", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "Sensei Pingüi abre directamente en tu dispositivo sin exigir cuenta ni bloquear el acceso cuando estudias sin conexión.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedButton(onClick = onOpenPersonalitySheet, modifier = Modifier.fillMaxWidth()) {
                        Text("Configurar Personalidad IA y Voces TTS")
                    }
                    OutlinedButton(
                        onClick = onOpenDiagnosticLogs,
                        modifier = Modifier.fillMaxWidth().testTag("open_diagnostic_logs_button")
                    ) {
                        Text("Ver registros de diagnóstico")
                    }
                }
            }
        }

        // Acerca de — Créditos de voces neurales locales (sherpa-onnx + Piper)
        item {
            val credits = remember { com.example.data.tts.NeuralVoiceCatalog.creditsSummary() }
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("about_voice_credits_card")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = "Acerca de",
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Acerca de • Créditos de voces",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    Text(
                        text = "Las voces neurales locales funcionan 100% en tu dispositivo sin consumir cuota Gemini. Reconocimiento a los autores y licencias de cada modelo:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    credits.forEachIndexed { index, credit ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = credit.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = MaterialTheme.shapes.extraSmall
                                ) {
                                    Text(
                                        text = credit.license,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                text = credit.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = credit.url,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (index < credits.lastIndex) {
                            HorizontalDivider()
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}
