package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.ai.LiveOralExamUiState
import com.example.data.local.UserStudyPreferences
import com.example.model.TtsVoiceProfile
import com.example.ui.components.CharacterAvatarBadge
import com.example.ui.components.ConnectivityStatusPill
import com.example.ui.components.PenguinFishPill
import com.example.ui.theme.EmeraldMastery
import com.example.ui.theme.SenseiGold

@Composable
fun LiveOralExamPanel(
    liveState: LiveOralExamUiState,
    preferences: UserStudyPreferences,
    isOnline: Boolean,
    onSelectVoiceProfile: (TtsVoiceProfile) -> Unit,
    onStartLiveConnection: () -> Unit,
    onStopLiveConnection: () -> Unit,
    onToggleMicMute: () -> Unit,
    onSendNudge: (String) -> Unit,
    onRecordOralTurn: (Boolean) -> Unit,
    onFinishOralExam: () -> Unit,
    onOpenConnectivityDialog: () -> Unit,
    onExitSession: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    var micDeniedPermanentlyHint by remember { mutableStateOf(false) }
    var textNudge by remember { mutableStateOf("") }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (granted) {
            micDeniedPermanentlyHint = false
            onStartLiveConnection()
        } else {
            micDeniedPermanentlyHint = true
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(liveState.transcripts.size) {
        if (liveState.transcripts.isNotEmpty()) {
            listState.animateScrollToItem(liveState.transcripts.lastIndex)
        }
    }

    val pulseLevel = when {
        liveState.isModelSpeaking -> 1f + (liveState.outputLevel * 0.22f)
        liveState.isUserSpeaking && !liveState.isMicMuted -> 1f + (liveState.inputLevel * 0.18f)
        else -> 1f
    }
    val animatedScale by animateFloatAsState(targetValue = pulseLevel, label = "voice_pulse")

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(onClick = onExitSession) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Salir", modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Salir")
            }
            ConnectivityStatusPill(isOnline = isOnline, onClick = onOpenConnectivityDialog)
            PenguinFishPill()
        }

        // Tutor & Voice selector chips (Toshiro, Sofi, Marco)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TtsVoiceProfile.entries.forEach { voice ->
                val chipSelected = preferences.voiceProfile == voice
                FilterChip(
                    selected = chipSelected,
                    onClick = {
                        onSelectVoiceProfile(voice)
                        if (liveState.isConnected) {
                            // Reconnect smoothly with the chosen tutor & voice
                            onStopLiveConnection()
                        }
                    },
                    label = { Text(voice.characterName) },
                    modifier = Modifier.weight(1f).testTag("live_voice_${voice.id}")
                )
            }
        }

        // Live Audio Stage Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(86.dp)
                        .scale(animatedScale)
                        .border(
                            width = 3.dp,
                            color = when {
                                liveState.isModelSpeaking -> MaterialTheme.colorScheme.primary
                                liveState.isUserSpeaking && !liveState.isMicMuted -> EmeraldMastery
                                liveState.isConnected -> MaterialTheme.colorScheme.secondary
                                else -> MaterialTheme.colorScheme.outline
                            },
                            shape = CircleShape
                        )
                        .padding(6.dp)
                ) {
                    CharacterAvatarBadge(personality = preferences.personality, size = 72.dp)
                }

                Text(
                    text = "Examen Oral en Vivo • ${preferences.voiceProfile.title}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = when (preferences.personality) {
                        com.example.model.AiPersonality.STRICT_DRILL ->
                            "Toshiro (Nivel ${preferences.profanityIntensity}): regaña el error sin rodeos y explica el porqué y lo correcto según tus PDFs."
                        com.example.model.AiPersonality.CALM_MENTOR ->
                            "Sofi: explica paso a paso con ejemplos de tus PDFs y comprueba que entendiste antes de avanzar."
                        com.example.model.AiPersonality.OPTIMISTIC_COACH ->
                            "Marco: anima con calma, explica sin prisa y lo explica de otra forma si no entiendes."
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = liveState.statusMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (liveState.isConnected) EmeraldMastery else MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (liveState.activeModelName.isNotBlank() && liveState.isConnected) {
                    Text(
                        text = "Streaming PCM baja latencia • ${liveState.activeModelName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                liveState.errorMessage?.let { err ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (micDeniedPermanentlyHint && !hasMicPermission) {
                    Text(
                        "Permiso de micrófono denegado. Habilita el micrófono para usar el Examen Oral en Vivo continuo.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                // Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!liveState.isConnected && !liveState.isConnecting) {
                        Button(
                            onClick = {
                                if (!hasMicPermission) {
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                } else {
                                    onStartLiveConnection()
                                }
                            },
                            enabled = isOnline,
                            modifier = Modifier.weight(1f).testTag("start_live_oral_button")
                        ) {
                            Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Iniciar conversación en vivo")
                        }
                    } else if (liveState.isConnecting) {
                        Button(
                            onClick = {},
                            enabled = false,
                            modifier = Modifier.weight(1f)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Conectando audio en vivo...")
                        }
                    } else {
                        OutlinedButton(
                            onClick = onToggleMicMute,
                            modifier = Modifier.weight(1f).testTag("toggle_live_mic_button")
                        ) {
                            Icon(
                                imageVector = if (liveState.isMicMuted) Icons.Default.MicOff else Icons.Default.Mic,
                                contentDescription = if (liveState.isMicMuted) "Activar micrófono" else "Silenciar micrófono",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (liveState.isMicMuted) "Micro apagado" else "Micro activo")
                        }
                        Button(
                            onClick = onFinishOralExam,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.weight(1f).testTag("stop_live_oral_button")
                        ) {
                            Icon(Icons.Default.CallEnd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Finalizar")
                        }
                    }
                }
            }
        }

        // Oral Score / Fish quick tally when connected
        if (liveState.isConnected || liveState.questionsAskedCount > 0) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Aciertos orales: ${liveState.correctOralCount}/${liveState.questionsAskedCount}",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { onRecordOralTurn(false) }) {
                            Icon(Icons.Default.Close, contentDescription = "Fallo oral", modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("Fallo")
                        }
                        Button(onClick = { onRecordOralTurn(true) }) {
                            Icon(Icons.Default.Check, contentDescription = "Acierto oral", modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("+1 🐟")
                        }
                    }
                }
            }
        }

        // Live Transcripts list
        Card(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            if (liveState.transcripts.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(18.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Default.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Habla de forma natural cuando inicies el examen oral.",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        "El audio se transmite en tiempo real (PCM baja latencia) sin esperar archivos completos.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(liveState.transcripts, key = { it.id }) { entry ->
                        Surface(
                            color = if (entry.isUser) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant,
                            shape = MaterialTheme.shapes.medium,
                            border = if (!entry.isUser) BorderStroke(1.dp, SenseiGold.copy(alpha = 0.3f)) else null,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = entry.speakerName,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (entry.isUser) MaterialTheme.colorScheme.primary else SenseiGold
                                )
                                Text(entry.text, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
            }
        }

        // Optional text nudge bar while connected
        if (liveState.isConnected) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = textNudge,
                    onValueChange = { textNudge = it },
                    placeholder = { Text("Ej: Siguiente pregunta / Explícalo más...") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        val trimmed = textNudge.trim()
                        if (trimmed.isNotEmpty()) {
                            onSendNudge(trimmed)
                            textNudge = ""
                        }
                    },
                    enabled = textNudge.isNotBlank()
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Enviar indicación", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}
