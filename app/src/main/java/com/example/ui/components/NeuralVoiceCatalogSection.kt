package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.UserStudyPreferences
import com.example.data.tts.NeuralVoiceCatalog
import com.example.data.tts.NeuralVoiceCatalogItem
import com.example.data.tts.VoiceDownloadState
import com.example.model.TtsGender
import com.example.model.TtsVoiceProfile
import java.util.Locale

@Composable
fun NeuralVoiceCatalogSection(
    preferences: UserStudyPreferences,
    neuralVoiceStates: Map<String, VoiceDownloadState>,
    onSelectTutorVoice: (TtsVoiceProfile, String) -> Unit,
    onDownloadVoice: (NeuralVoiceCatalogItem) -> Unit,
    onCancelDownload: (String) -> Unit,
    onDeleteVoice: (NeuralVoiceCatalogItem) -> Unit,
    onSetTutorPitch: (TtsVoiceProfile, Float) -> Unit,
    onSetTutorRate: (TtsVoiceProfile, Float) -> Unit,
    onPreviewTutorVoice: (TtsVoiceProfile) -> Unit
) {
    var editingTutor by remember(preferences.voiceProfile) { mutableStateOf(preferences.voiceProfile) }
    var pendingDownloadVoice by remember { mutableStateOf<NeuralVoiceCatalogItem?>(null) }
    var pendingDeleteVoice by remember { mutableStateOf<NeuralVoiceCatalogItem?>(null) }

    val tutorSettings = preferences.voiceSettingsFor(editingTutor)
    val allowedVoices = remember(editingTutor) {
        NeuralVoiceCatalog.voicesForTutor(editingTutor)
    }
    val selectedVoiceItem = NeuralVoiceCatalog.findById(tutorSettings.neuralVoiceId)
    val isSelectedInstalled = selectedVoiceItem != null &&
        neuralVoiceStates[selectedVoiceItem.id] is VoiceDownloadState.Downloaded

    if (pendingDownloadVoice != null) {
        val voice = pendingDownloadVoice!!
        val sharedNote = if (NeuralVoiceCatalog.voicesSharingArchive(voice.archiveId).size > 1) {
            "\n\nNota: este paquete incluye 2 locutores (Masculina y Femenina), pero la pared de género solo permitirá usar cada voz en el tutor correspondiente."
        } else {
            ""
        }
        AlertDialog(
            onDismissRequest = { pendingDownloadVoice = null },
            title = { Text("Descargar voz local") },
            text = {
                Text(
                    "Se descargará '${voice.displayName}' (${voice.country}, ${voice.gender.label}, ${voice.qualityLabel}).\n\n" +
                        "Tamaño de descarga: ${voice.sizeFormatted}\n" +
                        "Se guarda en el almacenamiento privado de la app y funciona sin internet ni cuota Gemini." +
                        sharedNote
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDownloadVoice(voice)
                        pendingDownloadVoice = null
                    },
                    modifier = Modifier.testTag("confirm_download_voice_${voice.id}")
                ) {
                    Text("Descargar (${voice.sizeFormatted})")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDownloadVoice = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    if (pendingDeleteVoice != null) {
        val voice = pendingDeleteVoice!!
        val siblings = NeuralVoiceCatalog.voicesSharingArchive(voice.archiveId)
        val sharedWarning = if (siblings.size > 1) {
            "\n\nAviso: esta acción borra el paquete compartido (${siblings.joinToString(" y ") { it.displayName }})."
        } else {
            ""
        }
        AlertDialog(
            onDismissRequest = { pendingDeleteVoice = null },
            title = { Text("Borrar voz descargada") },
            text = {
                Text(
                    "¿Seguro que deseas eliminar '${voice.displayName}' del dispositivo? " +
                        "Si un tutor la tenía asignada, volverá a la voz del sistema (Android TTS)." +
                        sharedWarning
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteVoice(voice)
                        pendingDeleteVoice = null
                    },
                    modifier = Modifier.testTag("confirm_delete_voice_${voice.id}")
                ) {
                    Text("Borrar")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteVoice = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                Icons.Default.RecordVoiceOver,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary
            )
            Column(modifier = Modifier.weight(1f)) {
                Text("Catálogo de Voces Locales", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Piper neural con sherpa-onnx • 0 cuota Gemini • offline",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        // Tutor selector to configure each tutor independently
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TtsVoiceProfile.entries.forEach { profile ->
                val isSelected = editingTutor == profile
                val shortGender = if (profile.gender == TtsGender.MALE) "M" else "F"
                FilterChip(
                    selected = isSelected,
                    onClick = { editingTutor = profile },
                    label = {
                        Text(
                            text = "${profile.characterName} • $shortGender",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelMedium
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("voice_tutor_tab_${profile.id}")
                )
            }
        }

        // Hard gender wall notice
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = "Pared de género activa",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "${editingTutor.characterName} solo acepta voces ${editingTutor.gender.label.lowercase(Locale.ROOT)}s. " +
                        if (isSelectedInstalled && selectedVoiceItem != null) {
                            "Activa: ${selectedVoiceItem.displayName} (${selectedVoiceItem.country})."
                        } else {
                            "Activa: Voz del sistema (Android TTS)."
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Fallback option: Android System TTS
        val systemSelected = tutorSettings.neuralVoiceId.isBlank() || !isSelectedInstalled
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onSelectTutorVoice(editingTutor, "") }
                .testTag("voice_option_system_${editingTutor.id}"),
            colors = CardDefaults.cardColors(
                containerColor = if (systemSelected) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                }
            ),
            border = if (systemSelected) BorderStroke(1.2.dp, MaterialTheme.colorScheme.secondary) else null
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = systemSelected,
                    onClick = { onSelectTutorVoice(editingTutor, "") }
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Voz del sistema (Android TTS)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Respaldo automático si no hay voz neural descargada",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Filtered neural voices matching ONLY editingTutor.gender
        allowedVoices.forEach { voice ->
            val downloadState = neuralVoiceStates[voice.id] ?: VoiceDownloadState.NotDownloaded
            val isDownloaded = downloadState is VoiceDownloadState.Downloaded
            val isSelected = isDownloaded && tutorSettings.neuralVoiceId == voice.id

            NeuralVoiceRowCard(
                voice = voice,
                state = downloadState,
                isSelected = isSelected,
                onSelect = { onSelectTutorVoice(editingTutor, voice.id) },
                onRequestDownload = { pendingDownloadVoice = voice },
                onCancelDownload = { onCancelDownload(voice.id) },
                onRequestDelete = { pendingDeleteVoice = voice }
            )
        }

        // Per-tutor pitch and speech rate sliders
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Ajustes de ${editingTutor.characterName}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    TextButton(
                        onClick = {
                            onSetTutorPitch(editingTutor, editingTutor.pitch)
                            onSetTutorRate(editingTutor, editingTutor.rateMultiplier)
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Restablecer")
                    }
                }

                Column {
                    Text(
                        text = "Tono (pitch): ${String.format(Locale.US, "%.2fx", tutorSettings.pitch)}",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Slider(
                        value = tutorSettings.pitch,
                        onValueChange = { onSetTutorPitch(editingTutor, it) },
                        valueRange = 0.70f..1.30f,
                        modifier = Modifier.testTag("tutor_pitch_slider_${editingTutor.id}")
                    )
                }

                Column {
                    Text(
                        text = "Velocidad: ${String.format(Locale.US, "%.2fx", tutorSettings.speechRate)}",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Slider(
                        value = tutorSettings.speechRate,
                        onValueChange = { onSetTutorRate(editingTutor, it) },
                        valueRange = 0.70f..1.60f,
                        modifier = Modifier.testTag("tutor_rate_slider_${editingTutor.id}")
                    )
                }

                OutlinedButton(
                    onClick = { onPreviewTutorVoice(editingTutor) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("preview_tutor_voice_${editingTutor.id}")
                ) {
                    Icon(Icons.Default.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Probar voz de ${editingTutor.characterName}")
                }
            }
        }
    }
}

@Composable
private fun NeuralVoiceRowCard(
    voice: NeuralVoiceCatalogItem,
    state: VoiceDownloadState,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onRequestDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val isDownloaded = state is VoiceDownloadState.Downloaded
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isDownloaded) Modifier.clickable(onClick = onSelect) else Modifier)
            .testTag("neural_voice_card_${voice.id}"),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            }
        ),
        border = if (isSelected) BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary) else null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isDownloaded) {
                    RadioButton(
                        selected = isSelected,
                        onClick = onSelect
                    )
                } else {
                    Spacer(Modifier.width(8.dp))
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = voice.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = MaterialTheme.shapes.extraSmall
                        ) {
                            Text(
                                text = voice.gender.label,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = "${voice.country} • ${voice.qualityLabel} • ${voice.sizeFormatted}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                when (state) {
                    is VoiceDownloadState.NotDownloaded -> {
                        OutlinedButton(
                            onClick = onRequestDownload,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("download_voice_button_${voice.id}")
                        ) {
                            Icon(Icons.Default.Download, contentDescription = "Descargar ${voice.displayName}", modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Bajar")
                        }
                    }

                    is VoiceDownloadState.Downloading, is VoiceDownloadState.Extracting -> {
                        IconButton(
                            onClick = onCancelDownload,
                            modifier = Modifier.testTag("cancel_download_voice_${voice.id}")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Cancelar descarga")
                        }
                    }

                    is VoiceDownloadState.Downloaded -> {
                        IconButton(
                            onClick = onRequestDelete,
                            modifier = Modifier.testTag("delete_voice_button_${voice.id}")
                        ) {
                            Icon(
                                Icons.Default.DeleteOutline,
                                contentDescription = "Borrar ${voice.displayName}",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    is VoiceDownloadState.Error -> {
                        OutlinedButton(
                            onClick = onRequestDownload,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("retry_download_voice_${voice.id}")
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = "Reintentar", modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Reintentar")
                        }
                    }
                }
            }

            when (state) {
                is VoiceDownloadState.Downloading -> {
                    val pct = (state.progress * 100f).toInt().coerceIn(0, 100)
                    LinearProgressIndicator(
                        progress = { state.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Descargando $pct% (${NeuralVoiceCatalog.formatSizeMb(state.bytesRead)} / ${NeuralVoiceCatalog.formatSizeMb(state.totalBytes)})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                is VoiceDownloadState.Extracting -> {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        text = "Descomprimiendo modelo neural en almacenamiento local...",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                is VoiceDownloadState.Downloaded -> {
                    Text(
                        text = "Instalada localmente (${NeuralVoiceCatalog.formatSizeMb(state.sizeOnDiskBytes)} en disco) • ${voice.license}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                is VoiceDownloadState.Error -> {
                    Text(
                        text = "Error: ${state.message}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                is VoiceDownloadState.NotDownloaded -> {
                    Spacer(Modifier.height(0.dp))
                }
            }
        }
    }
}
