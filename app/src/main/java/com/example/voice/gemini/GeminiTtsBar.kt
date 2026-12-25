package com.example.voice.gemini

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
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.AiPersonality

/**
 * Barra compacta reutilizable para controlar Gemini TTS (con caché local y respaldo Android TTS).
 */
@Composable
fun GeminiTtsBar(
    service: GeminiTtsService,
    personality: AiPersonality,
    currentText: String?,
    currentEventKey: String,
    isCurrentGreeting: Boolean = false,
    ownerId: String = "",
    switchLabel: String = "Leer correcciones automáticamente",
    modifier: Modifier = Modifier
) {
    val ui = service.uiState.collectAsStateWithLifecycle().value
    val spec = service.voiceSpecFor(personality)
    val isBusy = ui.isGenerating || ui.isPlaying
    val isWarning = ui.noticeMessage != null || ui.usingAndroidFallback

    val accentColor = when {
        isWarning -> MaterialTheme.colorScheme.error
        isBusy -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("gemini_tts_bar"),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f),
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(
            width = 1.dp,
            color = if (isWarning) {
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
                        !ui.autoReadEnabled && !isBusy -> Icons.Default.VolumeOff
                        ui.isPlaying -> Icons.Default.GraphicEq
                        else -> Icons.Default.VolumeUp
                    },
                    contentDescription = "Voz Gemini TTS",
                    tint = accentColor,
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    val savedTag = if (ui.cachedClipsCount > 0) " • ${ui.cachedClipsCount} guardados" else ""
                    Text(
                        text = if (ui.usingAndroidFallback) {
                            "Respaldo Android TTS$savedTag"
                        } else {
                            "Gemini TTS • ${spec.voiceName} (${spec.genderLabel})$savedTag"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = ui.statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = accentColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("gemini_tts_status_text")
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = switchLabel,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(104.dp)
                    )
                    Switch(
                        checked = ui.autoReadEnabled,
                        onCheckedChange = { service.setAutoReadEnabled(it) },
                        modifier = Modifier.testTag("gemini_tts_auto_read_switch")
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val canPlay = !currentText.isNullOrBlank()
                val alreadySaved = canPlay && service.hasCachedAudio(currentText.orEmpty(), personality, isCurrentGreeting)
                OutlinedButton(
                    onClick = {
                        val txt = currentText?.trim().orEmpty()
                        if (txt.isNotEmpty()) {
                            service.speak(
                                text = txt,
                                personality = personality,
                                eventKey = currentEventKey,
                                isGreeting = isCurrentGreeting,
                                ignoreAutoReadFlag = true,
                                ownerId = ownerId
                            )
                        }
                    },
                    enabled = canPlay,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("gemini_tts_listen_btn")
                ) {
                    if (ui.isGenerating) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Escuchar", modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (alreadySaved) "Escuchar (guardado)" else "Escuchar",
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                if (isBusy) {
                    OutlinedButton(
                        onClick = { service.stop() },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("gemini_tts_stop_btn")
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = "Detener", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Detener", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            val notice = ui.noticeMessage
            if (!notice.isNullOrBlank()) {
                Text(
                    text = notice,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("gemini_tts_notice_text")
                )
            }
        }
    }
}
