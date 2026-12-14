package com.example.ui.screens

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PersonOutline
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import com.example.data.backup.BackupExportSummary
import com.example.data.local.UserStudyPreferences
import com.example.data.pdf.PdfVaultManager
import com.example.model.AuthUserState
import com.example.model.StorageStats
import com.example.ui.components.PenguinFishPill
import com.example.ui.theme.EmeraldMastery
import com.example.ui.theme.SenseiGold
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BackupAndSettingsScreen(
    storageStats: StorageStats,
    preferences: UserStudyPreferences,
    authState: AuthUserState,
    backupBusy: Boolean,
    exportPreview: BackupExportSummary?,
    isOnline: Boolean,
    onPrepareExportPreview: (includePdfFiles: Boolean) -> Unit,
    onExportBackup: (uri: Uri, includePdfFiles: Boolean) -> Unit,
    onRestoreBackup: (uri: Uri) -> Unit,
    onGoogleSignIn: (Activity) -> Unit,
    onSignOut: () -> Unit,
    onOpenPaletteSheet: () -> Unit,
    onOpenPersonalitySheet: () -> Unit,
    onOpenDiagnosticLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activity = LocalContext.current as? Activity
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Respaldo y Sistema Local",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                PenguinFishPill()
            }
            Text(
                "Todos tus PDFs, temas, progreso e historial viven siempre en el almacenamiento interno del teléfono, con sincronización opcional en Google para tu perfil y paleta.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Google Account & Guest Mode Card
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (authState.isSignedIn) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceVariant
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            imageVector = if (authState.isSignedIn) Icons.Default.CloudDone else Icons.Default.PersonOutline,
                            contentDescription = null,
                            tint = if (authState.isSignedIn) EmeraldMastery else MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (authState.isSignedIn) "Cuenta Google: ${authState.displayName}" else "Modo Invitado (100% Local)",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = if (authState.isSignedIn) {
                                    authState.email ?: "Perfil sincronizado con Firebase"
                                } else {
                                    "Tus datos se guardan localmente. Inicia sesión con Google cuando quieras sincronizar paleta y peces."
                                },
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }

                    if (authState.isSignedIn) {
                        OutlinedButton(
                            onClick = onSignOut,
                            modifier = Modifier.fillMaxWidth().testTag("settings_sign_out_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Cerrar sesión / Cambiar a Invitado")
                        }
                    } else {
                        Button(
                            onClick = { activity?.let(onGoogleSignIn) },
                            enabled = !authState.isAuthBusy && activity != null,
                            modifier = Modifier.fillMaxWidth().testTag("settings_google_sign_in_button")
                        ) {
                            if (authState.isAuthBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Conectando con Google...")
                            } else {
                                Icon(Icons.Default.AccountCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Iniciar sesión / Registrarse con Google")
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
                            Icon(Icons.Default.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Paleta visual: ${preferences.colorPalette.title}", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = preferences.colorPalette.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(16.dp).clip(CircleShape).background(Color(preferences.colorPalette.primaryHex)))
                            Box(Modifier.size(16.dp).clip(CircleShape).background(Color(preferences.colorPalette.secondaryHex)))
                            Box(Modifier.size(16.dp).clip(CircleShape).background(Color(preferences.colorPalette.tertiaryHex)))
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
                        Text("Último respaldo: $dateStr", style = MaterialTheme.typography.labelMedium, color = EmeraldMastery)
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
                                    "Ideal para cambiar de celular: empaqueta los hasta 50 PDFs internos. Puede ser pesado y tardar más según su tamaño.",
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

        // Offline vs Network & Permissions Transparency
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.CloudOff, contentDescription = null, tint = EmeraldMastery)
                        Text("Modo sin conexión vs. Red", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "Estado actual: ${if (isOnline) "Conectado (IA, diagramas y voz remota listos)" else "Sin conexión (lector PDF, tarjetas, simulacros locales e historial 100% activos)"}.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Security, contentDescription = null, tint = SenseiGold)
                        Text("Permisos mínimos necesarios", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "• Selector nativo SAF: solo lee el PDF o respaldo que eliges manualmente (sin acceso global al almacenamiento).\n" +
                            "• Almacenamiento interno privado: conserva hasta 50 PDFs y tu progreso al actualizar desde Google Play.\n" +
                            "• Audio TTS local y acceso opcional a Internet para funciones IA.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Acceso flexible: Google o Invitado", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "Puedes sincronizar tu paleta y a Pingüi con tu cuenta de Google o entrar sin bloqueo en Modo Invitado 100% local cuando no tengas red.",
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

        item { Spacer(Modifier.height(16.dp)) }
    }
}
