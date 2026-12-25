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
import androidx.compose.material.icons.filled.VolumeOff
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
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SupertonicReaderUiState(
    val voiceEnabled: Boolean = true,
    val autoReadEnabled: Boolean = false,
    val linkVoiceToTutor: Boolean = true,
    val manualVoiceStyleId: String = "M1",
    val speechSpeed: Float = SupertonicConfig.DEFAULT_SPEED,
    val isSynthesizing: Boolean = false,
    val isSpeaking: Boolean = false,
    val lastText: String = "",
    val lastTutor: AiPersonality = AiPersonality.STRICT_DRILL,
    val lastEventKey: String = "",
    val completedEventKey: String = "",
    val failedEventKey: String = "",
    val showDownloadDialog: Boolean = false,
    val errorMessage: String? = null,
    val lastDiagnostics: SupertonicDiagnostics? = null,
    val assetsReport: SupertonicAssetsReport? = null
)

/**
 * Controlador único y desacoplado de lectura en voz alta con Supertonic 3 (ONNX Runtime local).
 * Nunca sustituye por Android TextToSpeech y nunca falla en silencio.
 */
class SupertonicReaderController private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(SupertonicConfig.PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val modelManager = SupertonicModelManager(appContext)
    private val engine = SupertonicTtsEngine(appContext, modelManager)

    companion object {
        @Volatile
        private var instance: SupertonicReaderController? = null

        fun getInstance(context: Context): SupertonicReaderController {
            return instance ?: synchronized(this) {
                instance ?: SupertonicReaderController(context.applicationContext).also {
                    instance = it
                }
            }
        }
    }

    val downloadState: StateFlow<SupertonicDownloadState> = modelManager.state

    private val _uiState = MutableStateFlow(
        SupertonicReaderUiState(
            voiceEnabled = prefs.getBoolean(SupertonicConfig.KEY_VOICE_ENABLED, true),
            autoReadEnabled = run {
                val migrated = prefs.getBoolean(SupertonicConfig.KEY_AUTO_READ_DEFAULT_MIGRATED, false)
                if (!migrated) {
                    prefs.edit()
                        .putBoolean(SupertonicConfig.KEY_AUTO_READ_ENABLED, true)
                        .putBoolean(SupertonicConfig.KEY_AUTO_READ_DEFAULT_MIGRATED, true)
                        .apply()
                    true
                } else {
                    prefs.getBoolean(SupertonicConfig.KEY_AUTO_READ_ENABLED, true)
                }
            },
            linkVoiceToTutor = prefs.getBoolean(SupertonicConfig.KEY_LINK_VOICE_TO_TUTOR, true),
            manualVoiceStyleId = prefs.getString(SupertonicConfig.KEY_MANUAL_VOICE_ID, "M1") ?: "M1",
            speechSpeed = prefs.getFloat(SupertonicConfig.KEY_SPEECH_SPEED, SupertonicConfig.DEFAULT_SPEED)
                .coerceIn(SupertonicConfig.MIN_SPEED, SupertonicConfig.MAX_SPEED),
            assetsReport = modelManager.inspectAssets()
        )
    )
    val uiState: StateFlow<SupertonicReaderUiState> = _uiState.asStateFlow()

    private var speakJob: Job? = null
    private var downloadJob: Job? = null
    private var preloadJob: Job? = null
    private var activeOwnerId: String? = null
    private var currentRunId: Long = 0L

    fun resolveVoice(personality: AiPersonality): SupertonicConfig.VoiceStyleSpec {
        val st = _uiState.value
        return if (st.linkVoiceToTutor) {
            SupertonicConfig.voiceForTutor(personality)
        } else {
            SupertonicConfig.voiceForStyleId(st.manualVoiceStyleId)
        }
    }

    /** Precarga una sola vez los modelos ONNX en segundo plano al abrir la app. */
    fun preloadIfReady(personality: AiPersonality) {
        if (preloadJob?.isActive == true || engine.isModelLoaded()) return
        if (!_uiState.value.voiceEnabled) return
        val voice = resolveVoice(personality)
        preloadJob = scope.launch {
            runCatching {
                engine.preload(voice)
            }.onFailure { err ->
                SupertonicCrashReporter.recordNonFatal(appContext, "preload", err)
                _uiState.update {
                    it.copy(errorMessage = err.message ?: "Error al precargar Supertonic 3.")
                }
            }
        }
    }

    fun setVoiceEnabled(enabled: Boolean) {
        prefs.edit()
            .putBoolean(SupertonicConfig.KEY_VOICE_ENABLED, enabled)
            .putBoolean(SupertonicConfig.KEY_AUTO_READ_ENABLED, enabled)
            .apply()
        _uiState.update { it.copy(voiceEnabled = enabled, autoReadEnabled = enabled, errorMessage = null) }
        if (!enabled) {
            stop()
        } else {
            refreshDiagnostics()
            preloadIfReady(_uiState.value.lastTutor)
        }
    }

    fun setAutoReadEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(SupertonicConfig.KEY_AUTO_READ_ENABLED, enabled).apply()
        _uiState.update { it.copy(autoReadEnabled = enabled, errorMessage = null) }
        if (enabled) {
            val report = modelManager.inspectAssets()
            _uiState.update { it.copy(assetsReport = report) }
            if (!report.isComplete) {
                _uiState.update {
                    it.copy(
                        showDownloadDialog = true,
                        errorMessage = "Falta descargar los modelos de Supertonic 3 (${report.validCount}/${report.totalRequired})."
                    )
                }
            }
        } else {
            stop()
        }
    }

    fun setLinkVoiceToTutor(linked: Boolean) {
        prefs.edit().putBoolean(SupertonicConfig.KEY_LINK_VOICE_TO_TUTOR, linked).apply()
        _uiState.update { it.copy(linkVoiceToTutor = linked, errorMessage = null) }
    }

    fun setManualVoiceStyleId(styleId: String) {
        val valid = SupertonicConfig.voiceForStyleId(styleId).styleId
        prefs.edit().putString(SupertonicConfig.KEY_MANUAL_VOICE_ID, valid).apply()
        _uiState.update { it.copy(manualVoiceStyleId = valid, errorMessage = null) }
    }

    fun setSpeechSpeed(speed: Float) {
        val clamped = speed.coerceIn(SupertonicConfig.MIN_SPEED, SupertonicConfig.MAX_SPEED)
        prefs.edit().putFloat(SupertonicConfig.KEY_SPEECH_SPEED, clamped).apply()
        _uiState.update { it.copy(speechSpeed = clamped) }
    }

    fun refreshDiagnostics() {
        modelManager.refreshState()
        val report = modelManager.inspectAssets()
        val (vol, maxVol) = engine.readMediaVolume()
        _uiState.update { cur ->
            val updatedDiag = (cur.lastDiagnostics ?: SupertonicDiagnostics()).copy(
                mediaVolume = vol,
                mediaMaxVolume = maxVol
            )
            cur.copy(assetsReport = report, lastDiagnostics = updatedDiag)
        }
    }

    fun openDownloadDialog() {
        refreshDiagnostics()
        _uiState.update { it.copy(showDownloadDialog = true) }
    }

    fun dismissDownloadDialog() {
        _uiState.update { it.copy(showDownloadDialog = false) }
    }

    fun startOrRetryDownload() {
        if (downloadJob?.isActive == true) return
        _uiState.update { it.copy(errorMessage = null) }
        downloadJob = scope.launch {
            val result = modelManager.downloadAllAssets()
            val report = modelManager.inspectAssets()
            _uiState.update { cur ->
                cur.copy(
                    assetsReport = report,
                    errorMessage = result.exceptionOrNull()?.message
                )
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        refreshDiagnostics()
    }

    fun deleteModels() {
        stop()
        engine.release()
        modelManager.deleteModels()
        refreshDiagnostics()
    }

    fun testVoice(personality: AiPersonality) {
        val voice = resolveVoice(personality)
        val sampleText = "Hola, soy ${voice.personality.characterName}. Esta es una prueba de voz local con Supertonic tres en español."
        speak(
            text = sampleText,
            personality = personality,
            eventKey = "test_${System.currentTimeMillis()}",
            ignoreAutoReadFlag = true,
            ownerId = "voice_panel_test"
        )
    }

    fun speak(
        text: String,
        personality: AiPersonality,
        eventKey: String = "",
        ignoreAutoReadFlag: Boolean = true,
        ownerId: String = ""
    ) {
        val clean = text.trim()
        if (clean.isEmpty()) {
            _uiState.update {
                it.copy(
                    errorMessage = "No hay texto para leer todavía.",
                    failedEventKey = if (eventKey.isNotEmpty()) eventKey else it.failedEventKey
                )
            }
            return
        }

        val current = _uiState.value
        if (!current.voiceEnabled) {
            _uiState.update {
                it.copy(
                    lastText = clean,
                    lastTutor = personality,
                    errorMessage = "Audio en voz alta apagado. Actívalo en el panel de voz.",
                    failedEventKey = if (eventKey.isNotEmpty()) eventKey else it.failedEventKey
                )
            }
            return
        }

        if (!ignoreAutoReadFlag && !current.autoReadEnabled) {
            _uiState.update {
                it.copy(
                    lastText = clean,
                    lastTutor = personality,
                    errorMessage = "Lector automático apagado. Enciende el interruptor para escuchar automáticamente.",
                    failedEventKey = if (eventKey.isNotEmpty()) eventKey else it.failedEventKey
                )
            }
            return
        }

        val voiceSpec = resolveVoice(personality)
        val report = modelManager.inspectAssets()
        _uiState.update {
            it.copy(
                lastText = clean,
                lastTutor = personality,
                lastEventKey = if (eventKey.isNotEmpty()) eventKey else it.lastEventKey,
                completedEventKey = "",
                failedEventKey = "",
                assetsReport = report,
                errorMessage = null
            )
        }

        if (!report.isComplete) {
            modelManager.refreshState()
            _uiState.update {
                it.copy(
                    showDownloadDialog = true,
                    lastEventKey = "",
                    failedEventKey = if (eventKey.isNotEmpty()) eventKey else it.failedEventKey,
                    errorMessage = "Falta descargar: ${report.validCount}/${report.totalRequired} archivos válidos."
                )
            }
            return
        }

        val speed = _uiState.value.speechSpeed
        val previousJob = speakJob
        engine.stopPlayback()
        val runId = engine.nextRunId()
        currentRunId = runId
        activeOwnerId = ownerId.ifEmpty { null }

        speakJob = scope.launch {
            // Espera a que termine la cancelación de la ejecución anterior para tener un solo proceso de voz activo
            previousJob?.cancelAndJoin()
            if (currentRunId != runId) return@launch

            var chunkWarning: String? = null
            _uiState.update {
                it.copy(
                    isSynthesizing = true,
                    isSpeaking = false,
                    errorMessage = null,
                    failedEventKey = ""
                )
            }
            try {
                val finalDiag = engine.synthesizeAndPlay(
                    text = clean,
                    styleSpec = voiceSpec,
                    speed = speed,
                    runId = runId,
                    onDiagnostics = { diag ->
                        if (currentRunId == runId) {
                            _uiState.update { it.copy(lastDiagnostics = diag) }
                        }
                    },
                    onChunkError = { warning ->
                        chunkWarning = warning
                        if (currentRunId == runId) {
                            _uiState.update {
                                it.copy(
                                    errorMessage = warning,
                                    failedEventKey = if (eventKey.isNotEmpty()) eventKey else it.failedEventKey
                                )
                            }
                        }
                    },
                    onSynthesisFinished = {
                        if (currentRunId == runId) {
                            _uiState.update { it.copy(isSynthesizing = false, isSpeaking = true) }
                        }
                    }
                )
                if (currentRunId == runId) {
                    _uiState.update {
                        it.copy(
                            lastDiagnostics = finalDiag,
                            completedEventKey = if (chunkWarning == null && eventKey.isNotEmpty()) eventKey else it.completedEventKey,
                            failedEventKey = if (chunkWarning != null && eventKey.isNotEmpty()) eventKey else ""
                        )
                    }
                }
            } catch (_: CancellationException) {
                // Cancelación normal por usuario o cambio de pantalla
            } catch (t: Throwable) {
                SupertonicCrashReporter.recordNonFatal(appContext, "speak($eventKey)", t)
                if (currentRunId == runId) {
                    val exactError = t.message?.takeIf { m -> m.isNotBlank() }
                        ?: "Error (${t.javaClass.simpleName}) al sintetizar con Supertonic 3."
                    _uiState.update {
                        it.copy(
                            errorMessage = exactError,
                            lastEventKey = "",
                            failedEventKey = if (eventKey.isNotEmpty()) eventKey else it.failedEventKey
                        )
                    }
                }
            } finally {
                if (currentRunId == runId) {
                    _uiState.update { it.copy(isSynthesizing = false, isSpeaking = false) }
                }
            }
        }
    }

    /**
     * Lee automáticamente usando exactamente el mismo flujo `speak()` que "Probar voz".
     * Nunca falla en silencio ni envenena `lastEventKey` cuando el lector está apagado o falla.
     */
    fun maybeAutoRead(
        text: String,
        personality: AiPersonality,
        eventKey: String,
        ownerId: String = ""
    ) {
        val clean = text.trim()
        if (clean.isEmpty() || eventKey.isEmpty()) return
        val current = _uiState.value
        if (current.lastEventKey == eventKey &&
            (current.isSynthesizing || current.isSpeaking || current.completedEventKey == eventKey)
        ) {
            return
        }

        if (!current.voiceEnabled) {
            _uiState.update {
                it.copy(
                    lastText = clean,
                    lastTutor = personality,
                    errorMessage = "Audio en voz alta apagado. Actívalo en el panel de voz.",
                    failedEventKey = eventKey
                )
            }
            return
        }
        if (!current.autoReadEnabled) {
            _uiState.update {
                it.copy(
                    lastText = clean,
                    lastTutor = personality,
                    errorMessage = "Lector automático apagado. Enciende el interruptor para escuchar automáticamente.",
                    failedEventKey = eventKey
                )
            }
            return
        }

        val report = modelManager.inspectAssets()
        if (!report.isComplete) {
            _uiState.update {
                it.copy(
                    lastText = clean,
                    lastTutor = personality,
                    assetsReport = report,
                    errorMessage = "Falta descargar los modelos de Supertonic 3 (${report.validCount}/${report.totalRequired} válidos).",
                    failedEventKey = eventKey
                )
            }
            return
        }
        speak(
            text = clean,
            personality = personality,
            eventKey = eventKey,
            ignoreAutoReadFlag = true,
            ownerId = ownerId
        )
    }

    fun repeat(overridePersonality: AiPersonality? = null, ownerId: String = "") {
        val st = _uiState.value
        if (st.lastText.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Aún no hay una respuesta o corrección para leer.") }
            return
        }
        speak(
            text = st.lastText,
            personality = overridePersonality ?: st.lastTutor,
            eventKey = st.lastEventKey,
            ignoreAutoReadFlag = true,
            ownerId = ownerId
        )
    }

    fun statusHeadline(dlState: SupertonicDownloadState, personality: AiPersonality): String {
        val ui = _uiState.value
        val voiceSpec = resolveVoice(personality)
        val diag = ui.lastDiagnostics
        val chunkTag = if (diag != null && diag.totalChunks > 1 && diag.currentChunk > 0) {
            " • Frase ${diag.currentChunk}/${diag.totalChunks}"
        } else {
            ""
        }
        return when {
            !ui.voiceEnabled -> "Audio apagado"
            dlState is SupertonicDownloadState.Downloading -> {
                val pct = (dlState.progressFraction * 100f).toInt().coerceIn(0, 100)
                "Descargando ($pct%) • ${dlState.currentFileLabel}"
            }
            ui.isSynthesizing -> "Generando voz (${voiceSpec.styleId})$chunkTag..."
            ui.isSpeaking -> "Reproduciendo (${voiceSpec.styleId}$chunkTag)"
            ui.errorMessage != null -> "Error"
            dlState is SupertonicDownloadState.Error -> "Error de descarga"
            dlState is SupertonicDownloadState.NotDownloaded -> "Falta descargar (~${SupertonicConfig.TOTAL_APPROX_MB} MB)"
            else -> "Listo • Voz ${voiceSpec.styleId} (${voiceSpec.genderLabel})"
        }
    }

    private fun stopPlaybackOnly() {
        speakJob?.cancel()
        speakJob = null
        engine.stopPlayback()
    }

    fun stop() {
        currentRunId = engine.nextRunId()
        activeOwnerId = null
        stopPlaybackOnly()
        _uiState.update { it.copy(isSynthesizing = false, isSpeaking = false) }
    }

    fun stopIfOwner(ownerId: String) {
        if (ownerId.isEmpty() || activeOwnerId == ownerId) {
            stop()
        }
    }

    fun release() {
        cancelDownload()
        stop()
        engine.release()
    }
}

val LocalSupertonicReader = staticCompositionLocalOf<SupertonicReaderController?> { null }

/** Detiene automáticamente la lectura al salir de la pantalla donde se coloca, sin cortar pantallas nuevas. */
@Composable
fun StopSupertonicOnDispose(ownerId: String = "") {
    val reader = LocalSupertonicReader.current
    DisposableEffect(reader, ownerId) {
        onDispose {
            if (ownerId.isEmpty()) reader?.stop() else reader?.stopIfOwner(ownerId)
        }
    }
}

/**
 * Barra compacta reutilizable: muestra siempre el estado real ("Falta descargar", "Descargando",
 * "Generando", "Reproduciendo" o el error exacto) y controles de lectura.
 */
@Composable
fun SupertonicReaderBar(
    personality: AiPersonality,
    currentReadableText: String? = null,
    currentEventKey: String = "",
    ownerId: String = "",
    modifier: Modifier = Modifier
) {
    val reader = LocalSupertonicReader.current ?: return
    val ui by reader.uiState.collectAsState()
    val dlState by reader.downloadState.collectAsState()
    val headline = reader.statusHeadline(dlState, personality)

    val statusColor = when {
        ui.errorMessage != null || dlState is SupertonicDownloadState.Error -> MaterialTheme.colorScheme.error
        ui.isSpeaking || ui.isSynthesizing -> MaterialTheme.colorScheme.primary
        dlState is SupertonicDownloadState.NotDownloaded -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("supertonic_reader_bar"),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.78f),
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(
            width = 1.dp,
            color = if (ui.errorMessage != null || dlState is SupertonicDownloadState.Error) {
                MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        )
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
                    imageVector = when {
                        !ui.voiceEnabled -> Icons.Default.VolumeOff
                        ui.isSpeaking -> Icons.Default.GraphicEq
                        else -> Icons.Default.VolumeUp
                    },
                    contentDescription = "Supertonic 3",
                    tint = statusColor,
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            !ui.voiceEnabled -> "Supertonic 3 • Apagado"
                            !ui.autoReadEnabled -> "Supertonic 3 • Auto-leer apagado"
                            else -> "Supertonic 3 • Auto-leer activo"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = headline,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("supertonic_status_text")
                    )
                }

                Switch(
                    checked = ui.autoReadEnabled,
                    enabled = ui.voiceEnabled,
                    onCheckedChange = { reader.setAutoReadEnabled(it) },
                    modifier = Modifier.testTag("supertonic_auto_read_switch")
                )
            }

            if (dlState is SupertonicDownloadState.Downloading) {
                LinearProgressIndicator(
                    progress = { (dlState as SupertonicDownloadState.Downloading).progressFraction },
                    modifier = Modifier.fillMaxWidth()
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
                            when (dlState) {
                                is SupertonicDownloadState.Downloading -> "Ver progreso"
                                is SupertonicDownloadState.Error -> "Reintentar"
                                else -> "Descargar voz"
                            },
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                } else {
                    val canRepeat = !currentReadableText.isNullOrBlank() || ui.lastText.isNotBlank()
                    OutlinedButton(
                        onClick = {
                            val candidate = currentReadableText?.trim().orEmpty()
                            if (candidate.isNotEmpty()) {
                                reader.speak(
                                    text = candidate,
                                    personality = personality,
                                    eventKey = currentEventKey,
                                    ignoreAutoReadFlag = true,
                                    ownerId = ownerId
                                )
                            } else {
                                reader.repeat(overridePersonality = personality, ownerId = ownerId)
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

            val exactError = ui.errorMessage ?: (dlState as? SupertonicDownloadState.Error)?.message
            if (!exactError.isNullOrBlank()) {
                Text(
                    text = exactError,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("supertonic_error_text")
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
                        val report = ui.assetsReport
                        Text(
                            "Para leer respuestas en voz alta sin internet, descarga una sola vez los modelos oficiales de Supertonic 3 (ONNX Runtime) y las 6 voces en español (3 femeninas y 3 masculinas).",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (report != null && !report.isComplete) {
                            Text(
                                text = report.summaryLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Text(
                            "Tamaño aproximado: ${SupertonicConfig.TOTAL_APPROX_MB} MB.\nNo van en el APK ni en GitHub. Después funcionará 100% sin conexión.",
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
