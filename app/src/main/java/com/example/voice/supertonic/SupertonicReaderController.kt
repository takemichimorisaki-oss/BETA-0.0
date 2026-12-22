package com.example.voice.supertonic

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.AiPersonality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SupertonicReaderUiState(
    val autoReadEnabled: Boolean = false,
    val isSynthesizing: Boolean = false,
    val isSpeaking: Boolean = false,
    val lastText: String = "",
    val lastTutor: AiPersonality = AiPersonality.STRICT_DRILL,
    val lastEventKey: String = "",
    val showDownloadDialog: Boolean = false,
    val errorMessage: String? = null
)

/**
 * Controlador único y desacoplado de lectura en voz alta con Supertonic 3.
 * Para eliminar o cambiar el motor de voz, basta con borrar el paquete com.example.voice.supertonic.
 */
class SupertonicReaderController(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(SupertonicConfig.PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val modelManager = SupertonicModelManager(appContext)
    private val engine = SupertonicTtsEngine(modelManager)

    val downloadState: StateFlow<SupertonicDownloadState> = modelManager.state

    private val _uiState = MutableStateFlow(
        SupertonicReaderUiState(
            autoReadEnabled = prefs.getBoolean(SupertonicConfig.KEY_AUTO_READ_ENABLED, false)
        )
    )
    val uiState: StateFlow<SupertonicReaderUiState> = _uiState.asStateFlow()

    private var speakJob: Job? = null
    private var downloadJob: Job? = null

    fun setAutoReadEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(SupertonicConfig.KEY_AUTO_READ_ENABLED, enabled).apply()
        _uiState.update { it.copy(autoReadEnabled = enabled, errorMessage = null) }
        if (enabled && !modelManager.areAllAssetsValid()) {
            _uiState.update { it.copy(showDownloadDialog = true) }
        }
        if (!enabled) {
            stop()
        }
    }

    fun openDownloadDialog() {
        modelManager.refreshState()
        _uiState.update { it.copy(showDownloadDialog = true, errorMessage = null) }
    }

    fun dismissDownloadDialog() {
        _uiState.update { it.copy(showDownloadDialog = false) }
    }

    fun startOrRetryDownload() {
        if (downloadJob?.isActive == true) return
        downloadJob = scope.launch {
            modelManager.downloadAllAssets()
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
    }

    fun deleteModels() {
        stop()
        engine.release()
        modelManager.deleteModels()
    }

    fun speak(
        text: String,
        personality: AiPersonality,
        eventKey: String = ""
    ) {
        val clean = text.trim()
        if (clean.isEmpty()) return

        _uiState.update {
            it.copy(
                lastText = clean,
                lastTutor = personality,
                lastEventKey = if (eventKey.isNotEmpty()) eventKey else it.lastEventKey,
                errorMessage = null
            )
        }

        if (!modelManager.areAllAssetsValid()) {
            modelManager.refreshState()
            _uiState.update { it.copy(showDownloadDialog = true) }
            return
        }

        stopPlaybackOnly()
        speakJob = scope.launch {
            _uiState.update { it.copy(isSynthesizing = true, isSpeaking = false, errorMessage = null) }
            try {
                engine.synthesizeAndPlay(
                    text = clean,
                    personality = personality,
                    onSynthesisFinished = {
                        _uiState.update { it.copy(isSynthesizing = false, isSpeaking = true) }
                    }
                )
            } catch (_: CancellationException) {
                // Cancelación normal por usuario o cambio de pantalla
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        errorMessage = e.message?.takeIf { m -> m.isNotBlank() }
                            ?: "No se pudo sintetizar audio local con Supertonic 3."
                    )
                }
            } finally {
                _uiState.update { it.copy(isSynthesizing = false, isSpeaking = false) }
            }
        }
    }

    /**
     * Lee automáticamente solo si "Lector automático" está encendido, el modelo está descargado
     * y no se ha leído ya este mismo [eventKey].
     */
    fun maybeAutoRead(
        text: String,
        personality: AiPersonality,
        eventKey: String
    ) {
        val clean = text.trim()
        if (clean.isEmpty() || eventKey.isEmpty()) return
        val current = _uiState.value
        if (current.lastEventKey == eventKey) return
        _uiState.update {
            it.copy(
                lastText = clean,
                lastTutor = personality,
                lastEventKey = eventKey
            )
        }
        if (current.autoReadEnabled && modelManager.areAllAssetsValid()) {
            speak(clean, personality, eventKey)
        }
    }

    fun repeat() {
        val st = _uiState.value
        if (st.lastText.isBlank()) return
        speak(st.lastText, st.lastTutor, st.lastEventKey)
    }

    private fun stopPlaybackOnly() {
        speakJob?.cancel()
        speakJob = null
        engine.stopPlayback()
    }

    fun stop() {
        stopPlaybackOnly()
        _uiState.update { it.copy(isSynthesizing = false, isSpeaking = false) }
    }

    fun release() {
        cancelDownload()
        stop()
        engine.release()
    }
}

val LocalSupertonicReader = staticCompositionLocalOf<SupertonicReaderController?> { null }

/** Detiene automáticamente la lectura al salir de la pantalla donde se coloca. */
@Composable
fun StopSupertonicOnDispose() {
    val reader = LocalSupertonicReader.current
    DisposableEffect(reader) {
        onDispose { reader?.stop() }
    }
}

/**
 * Barra compacta reutilizable: interruptor "Lector automático", botones Repetir/Detener
 * y estado de descarga local de Supertonic 3.
 */
@Composable
fun SupertonicReaderBar(
    personality: AiPersonality,
    currentReadableText: String? = null,
    modifier: Modifier = Modifier
) {
    val reader = LocalSupertonicReader.current ?: return
    val ui by reader.uiState.collectAsState()
    val dlState by reader.downloadState.collectAsState()
    val voiceSpec = SupertonicConfig.voiceForTutor(personality)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("supertonic_reader_bar"),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (ui.isSpeaking) Icons.Default.GraphicEq else Icons.Default.VolumeUp,
                    contentDescription = "Supertonic 3",
                    tint = if (ui.isSpeaking || ui.isSynthesizing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Lector automático",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = when (dlState) {
                            SupertonicDownloadState.Ready -> when {
                                ui.isSynthesizing -> "Generando voz (${voiceSpec.styleId})..."
                                ui.isSpeaking -> "Leyendo con ${voiceSpec.styleId} (offline)"
                                else -> "Supertonic 3 • Voz ${voiceSpec.styleId} local"
                            }
                            is SupertonicDownloadState.Downloading -> "Descargando voz local..."
                            is SupertonicDownloadState.Error -> "Error de descarga • toca Descargar"
                            SupertonicDownloadState.NotDownloaded -> "Voz local no descargada (~${SupertonicConfig.TOTAL_APPROX_MB} MB)"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Switch(
                    checked = ui.autoReadEnabled,
                    onCheckedChange = { reader.setAutoReadEnabled(it) },
                    modifier = Modifier.testTag("supertonic_auto_read_switch")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (dlState !is SupertonicDownloadState.Ready) {
                    OutlinedButton(
                        onClick = { reader.openDownloadDialog() },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("supertonic_open_download_btn")
                    ) {
                        Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (dlState is SupertonicDownloadState.Downloading) "Ver progreso" else "Descargar voz",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                } else {
                    val canRepeat = !currentReadableText.isNullOrBlank() || ui.lastText.isNotBlank()
                    OutlinedButton(
                        onClick = {
                            val candidate = currentReadableText?.trim().orEmpty()
                            if (candidate.isNotEmpty()) {
                                reader.speak(candidate, personality)
                            } else {
                                reader.repeat()
                            }
                        },
                        enabled = canRepeat,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("supertonic_repeat_btn")
                    ) {
                        if (ui.isSynthesizing) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Replay, contentDescription = "Repetir", modifier = Modifier.size(16.dp))
                        }
                        Spacer(Modifier.width(4.dp))
                        Text("Repetir", style = MaterialTheme.typography.labelSmall)
                    }
                }

                if (ui.isSpeaking || ui.isSynthesizing) {
                    OutlinedButton(
                        onClick = { reader.stop() },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("supertonic_stop_btn")
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = "Detener", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Detener", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            if (ui.errorMessage != null) {
                Text(
                    text = ui.errorMessage!!,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

/** Diálogo global de descarga única con aviso de tamaño, barra de progreso y reintento. */
@Composable
fun SupertonicDownloadDialog(reader: SupertonicReaderController) {
    val ui by reader.uiState.collectAsState()
    val dlState by reader.downloadState.collectAsState()
    if (!ui.showDownloadDialog) return

    AlertDialog(
        onDismissRequest = {
            if (dlState !is SupertonicDownloadState.Downloading) {
                reader.dismissDownloadDialog()
            }
        },
        title = { Text("Voz local Supertonic 3") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (val s = dlState) {
                    SupertonicDownloadState.NotDownloaded -> {
                        Text(
                            "Para leer respuestas en voz alta sin internet, necesitas descargar una sola vez los modelos oficiales de Supertonic 3 (ONNX Runtime) y las 6 voces en español (3 femeninas y 3 masculinas).",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            "Tamaño aproximado de descarga: ${SupertonicConfig.TOTAL_APPROX_MB} MB.\nNo se incluyen en el APK ni en GitHub. Después funcionará 100% sin conexión.",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    is SupertonicDownloadState.Downloading -> {
                        val pct = (s.progressFraction * 100f).toInt().coerceIn(0, 100)
                        val doneMb = s.downloadedBytes / (1024L * 1024L)
                        val totalMb = (s.totalBytes / (1024L * 1024L)).coerceAtLeast(1L)
                        Text(
                            "Descargando (${s.fileIndex}/${s.totalFiles}): ${s.currentFileLabel}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        LinearProgressIndicator(
                            progress = { s.progressFraction },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            "$pct% • $doneMb MB / $totalMb MB",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    SupertonicDownloadState.Ready -> {
                        Text(
                            "Supertonic 3 está listo para funcionar 100% sin internet (${reader.modelManager.diskUsageMb()} MB en este teléfono).",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    is SupertonicDownloadState.Error -> {
                        Text(
                            s.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        Text(
                            "No se guardaron archivos corruptos. Puedes reintentar la descarga cuando quieras.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            when (dlState) {
                SupertonicDownloadState.NotDownloaded -> Button(
                    onClick = { reader.startOrRetryDownload() },
                    modifier = Modifier.testTag("supertonic_confirm_download_btn")
                ) {
                    Text("Descargar (~${SupertonicConfig.TOTAL_APPROX_MB} MB)")
                }
                is SupertonicDownloadState.Error -> Button(
                    onClick = { reader.startOrRetryDownload() },
                    modifier = Modifier.testTag("supertonic_retry_download_btn")
                ) {
                    Text("Reintentar")
                }
                SupertonicDownloadState.Ready -> Button(
                    onClick = { reader.dismissDownloadDialog() }
                ) {
                    Text("Listo")
                }
                is SupertonicDownloadState.Downloading -> {}
            }
        },
        dismissButton = {
            if (dlState is SupertonicDownloadState.Downloading) {
                TextButton(onClick = { reader.cancelDownload() }) {
                    Text("Cancelar")
                }
            } else {
                TextButton(onClick = { reader.dismissDownloadDialog() }) {
                    Text("Cerrar")
                }
            }
        }
    )
}
