package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.ai.LiveOralExamUiState
import com.example.data.ai.OralTranscriptEntry
import com.example.data.ai.OralWhiteboardState
import com.example.data.local.UserStudyPreferences
import com.example.model.AiPersonality
import com.example.model.TtsVoiceProfile
import com.example.ui.components.CharacterAvatarBadge
import com.example.ui.components.ConnectivityStatusPill
import com.example.ui.components.PaperLanternMotifIcon
import com.example.ui.components.PenguinFishPill
import com.example.ui.components.SakuraBlossomMotifIcon
import com.example.ui.components.SeigaihaWaveDivider
import com.example.ui.components.SpeakMessageButton
import com.example.ui.components.ToriiGateMotifIcon
import com.example.ui.components.WhiteboardSeigaihaWatermark
import com.example.ui.theme.LocalSenseiSemanticColors

private enum class OralMobileTab {
    WHITEBOARD,
    TRANSCRIPT
}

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
    ttsActiveMessageId: String? = null,
    onToggleSpeak: (String, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val semantics = LocalSenseiSemanticColors.current
    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    var micDeniedPermanentlyHint by remember { mutableStateOf(false) }
    var textNudge by remember { mutableStateOf("") }
    var selectedMobileTab by remember { mutableStateOf(OralMobileTab.WHITEBOARD) }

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
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Header row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onExitSession,
                modifier = Modifier.testTag("exit_live_oral_button")
            ) {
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
                            onStopLiveConnection()
                        }
                    },
                    label = { Text(voice.characterName) },
                    modifier = Modifier.weight(1f).testTag("live_voice_${voice.id}")
                )
            }
        }

        // Live Audio Stage Card (compact while connected so the whiteboard gets priority space)
        if (liveState.isConnected || liveState.isConnecting) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(54.dp)
                                .scale(animatedScale)
                                .border(
                                    width = 2.5.dp,
                                    color = when {
                                        liveState.isModelSpeaking -> MaterialTheme.colorScheme.primary
                                        liveState.isUserSpeaking && !liveState.isMicMuted -> semantics.success
                                        liveState.isConnected -> MaterialTheme.colorScheme.secondary
                                        else -> MaterialTheme.colorScheme.outline
                                    },
                                    shape = CircleShape
                                )
                                .padding(4.dp)
                        ) {
                            CharacterAvatarBadge(personality = preferences.personality, size = 44.dp)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "En vivo • ${preferences.voiceProfile.title}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when {
                                    liveState.isConnecting -> liveState.statusMessage
                                    liveState.isModelSpeaking -> "${preferences.voiceProfile.characterName} hablando y escribiendo en pizarra..."
                                    liveState.isUserSpeaking && !liveState.isMicMuted -> "Escuchando tu respuesta..."
                                    else -> liveState.statusMessage
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (liveState.isConnected) semantics.success else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    liveState.errorMessage?.let { err ->
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (liveState.isConnecting) {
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
                                Icon(Icons.Default.CallEnd, contentDescription = "Finalizar examen", modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Finalizar")
                            }
                        }
                    }
                }
            }
        } else {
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
                            .size(80.dp)
                            .scale(animatedScale)
                            .border(
                                width = 3.dp,
                                color = MaterialTheme.colorScheme.outline,
                                shape = CircleShape
                            )
                            .padding(6.dp)
                    ) {
                        CharacterAvatarBadge(personality = preferences.personality, size = 68.dp)
                    }

                    Text(
                        text = "Examen Oral en Vivo • ${preferences.voiceProfile.title}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = when (preferences.personality) {
                            AiPersonality.STRICT_DRILL ->
                                "Toshiro (Nivel ${preferences.profanityIntensity}): regaña el error sin rodeos y explica en la pizarra el porqué y lo correcto según tus PDFs."
                            AiPersonality.CALM_MENTOR ->
                                "Sofi: explica paso a paso en la pizarra con ejemplos de tus PDFs y comprueba que entendiste."
                            AiPersonality.OPTIMISTIC_COACH ->
                                "Marco: anima con calma, desglosa en la pizarra sin prisa y lo explica de otra forma si no entiendes."
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = liveState.statusMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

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

                    Button(
                        onClick = {
                            if (!hasMicPermission) {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            } else {
                                onStartLiveConnection()
                            }
                        },
                        enabled = isOnline,
                        modifier = Modifier.fillMaxWidth().testTag("start_live_oral_button")
                    ) {
                        Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Iniciar conversación en vivo")
                    }
                }
            }
        }

        // Oral Score / Fish quick tally when connected or has attempts
        if (liveState.isConnected || liveState.questionsAskedCount > 0) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Aciertos orales: ${liveState.correctOralCount}/${liveState.questionsAskedCount}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = { onRecordOralTurn(false) },
                            modifier = Modifier.testTag("record_oral_fail_button")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Fallo oral", modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("Fallo")
                        }
                        Button(
                            onClick = { onRecordOralTurn(true) },
                            modifier = Modifier.testTag("record_oral_pass_button")
                        ) {
                            Icon(Icons.Default.Check, contentDescription = "Acierto oral", modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("+1 🐟")
                        }
                    }
                }
            }
        }

        // Responsive Whiteboard + Transcript area
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            val isWideLayout = maxWidth >= 640.dp
            if (isWideLayout) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OralWhiteboardCard(
                        whiteboard = liveState.whiteboard,
                        characterName = preferences.voiceProfile.characterName,
                        isModelSpeaking = liveState.isModelSpeaking,
                        ttsActiveMessageId = ttsActiveMessageId,
                        onToggleSpeak = onToggleSpeak,
                        modifier = Modifier
                            .weight(1.18f)
                            .fillMaxHeight()
                    )
                    OralTranscriptCard(
                        transcripts = liveState.transcripts,
                        listState = listState,
                        modifier = Modifier
                            .weight(0.82f)
                            .fillMaxHeight()
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = selectedMobileTab == OralMobileTab.WHITEBOARD,
                            onClick = { selectedMobileTab = OralMobileTab.WHITEBOARD },
                            leadingIcon = {
                                Icon(Icons.Default.EditNote, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = { Text("Pizarra en vivo") },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("live_tab_whiteboard")
                        )
                        FilterChip(
                            selected = selectedMobileTab == OralMobileTab.TRANSCRIPT,
                            onClick = { selectedMobileTab = OralMobileTab.TRANSCRIPT },
                            leadingIcon = {
                                Icon(Icons.Default.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = { Text("Transcripción (${liveState.transcripts.size})") },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("live_tab_transcript")
                        )
                    }

                    when (selectedMobileTab) {
                        OralMobileTab.WHITEBOARD -> OralWhiteboardCard(
                            whiteboard = liveState.whiteboard,
                            characterName = preferences.voiceProfile.characterName,
                            isModelSpeaking = liveState.isModelSpeaking,
                            ttsActiveMessageId = ttsActiveMessageId,
                            onToggleSpeak = onToggleSpeak,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        )
                        OralMobileTab.TRANSCRIPT -> OralTranscriptCard(
                            transcripts = liveState.transcripts,
                            listState = listState,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        )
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
                    placeholder = { Text("Ej: No entendí, explícalo paso a paso...") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("live_nudge_input")
                )
                Button(
                    onClick = {
                        val trimmed = textNudge.trim()
                        if (trimmed.isNotEmpty()) {
                            onSendNudge(trimmed)
                            textNudge = ""
                        }
                    },
                    enabled = textNudge.isNotBlank(),
                    modifier = Modifier.testTag("live_nudge_send_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Enviar indicación", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun OralWhiteboardCard(
    whiteboard: OralWhiteboardState,
    characterName: String,
    isModelSpeaking: Boolean,
    ttsActiveMessageId: String? = null,
    onToggleSpeak: (String, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val semantics = LocalSenseiSemanticColors.current
    val scrollState = rememberScrollState()
    val infiniteTransition = rememberInfiniteTransition(label = "whiteboard_cursor")
    val cursorAlpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 520),
            repeatMode = RepeatMode.Reverse
        ),
        label = "cursor_blink"
    )

    val visibleSteps = whiteboard.steps.take(whiteboard.revealedStepsCount.coerceAtMost(whiteboard.steps.size))
    val hasBoardContent = whiteboard.hasError ||
        visibleSteps.isNotEmpty() ||
        whiteboard.activeTypingStepText.isNotBlank() ||
        whiteboard.reasoningQuestion.isNotBlank() ||
        whiteboard.missingFromPdfWarning != null

    LaunchedEffect(
        whiteboard.turnId,
        whiteboard.revealedStepsCount,
        whiteboard.activeTypingStepText.length,
        whiteboard.hasError,
        whiteboard.reasoningQuestion
    ) {
        if (hasBoardContent) {
            scrollState.animateScrollTo(scrollState.maxValue)
        }
    }

    Card(
        modifier = modifier.testTag("oral_whiteboard_card"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        border = BorderStroke(
            width = 1.5.dp,
            color = when {
                whiteboard.hasError -> MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
                whiteboard.isWritingLive || isModelSpeaking -> MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
                else -> MaterialTheme.colorScheme.outline
            }
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            WhiteboardSeigaihaWatermark(modifier = Modifier.matchParentSize())
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Chalkboard Header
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
                        Column {
                            Text(
                                text = "Pizarra del Dojo • $characterName",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            if (whiteboard.topicTitle.isNotBlank()) {
                                Text(
                                    text = whiteboard.topicTitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (hasBoardContent && !whiteboard.isWritingLive && !isModelSpeaking) {
                            val whiteboardSpeech = buildString {
                                if (whiteboard.topicTitle.isNotBlank()) {
                                    append(whiteboard.topicTitle).append(". ")
                                }
                                if (whiteboard.hasError) {
                                    if (whiteboard.studentErrorText.isNotBlank()) {
                                        append("Tu error: ").append(whiteboard.studentErrorText).append(". ")
                                    }
                                    if (whiteboard.correctAnswerText.isNotBlank()) {
                                        append("Respuesta correcta: ").append(whiteboard.correctAnswerText).append(". ")
                                    }
                                    if (whiteboard.whyExplanation.isNotBlank()) {
                                        append("Por qué: ").append(whiteboard.whyExplanation).append(". ")
                                    }
                                }
                                if (whiteboard.steps.isNotEmpty()) {
                                    whiteboard.steps.forEachIndexed { idx, step ->
                                        append("Paso ").append(idx + 1).append(": ").append(step).append(". ")
                                    }
                                }
                                if (whiteboard.reasoningQuestion.isNotBlank()) {
                                    append("Pregunta de razonamiento: ").append(whiteboard.reasoningQuestion)
                                }
                            }.trim()
                            if (whiteboardSpeech.isNotBlank()) {
                                SpeakMessageButton(
                                    messageId = "whiteboard_${whiteboard.turnId}",
                                    activeMessageId = ttsActiveMessageId,
                                    label = "Voz",
                                    onToggleSpeak = {
                                        onToggleSpeak("whiteboard_${whiteboard.turnId}", whiteboardSpeech)
                                    }
                                )
                            }
                        }

                        // Sync status pill
                        Surface(
                            color = when {
                                whiteboard.isWritingLive -> MaterialTheme.colorScheme.primaryContainer
                                whiteboard.isRefiningStructure -> MaterialTheme.colorScheme.secondaryContainer
                                else -> MaterialTheme.colorScheme.surface
                            },
                            shape = CircleShape
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .alpha(if (whiteboard.isWritingLive) cursorAlpha else 1f)
                                        .background(
                                            color = if (whiteboard.isWritingLive) MaterialTheme.colorScheme.primary else semantics.success,
                                            shape = CircleShape
                                        )
                                )
                                Text(
                                    text = when {
                                        whiteboard.isWritingLive -> "Escribiendo con voz"
                                        whiteboard.isRefiningStructure -> "Ordenando pasos"
                                        else -> "Sincronizada"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                SeigaihaWaveDivider(tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))

                if (!hasBoardContent) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SakuraBlossomMotifIcon(size = 24.dp)
                            Icon(
                                imageVector = Icons.Default.EditNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(38.dp)
                            )
                            PaperLanternMotifIcon(size = 24.dp)
                        }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "La pizarra escribirá la explicación paso a paso sincronizada con la voz.",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "• Si te equivocas, verás tu error en rojo, la respuesta correcta y el porqué.\n" +
                            "• Cada explicación cierra con una pregunta de razonamiento.\n" +
                            "• Si algo no aparece en tus PDFs, recibirás un aviso aquí.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(scrollState),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Missing PDF Warning Banner
                    whiteboard.missingFromPdfWarning?.let { warning ->
                        Surface(
                            color = semantics.gold.copy(alpha = 0.16f),
                            border = BorderStroke(1.2.dp, semantics.gold),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("whiteboard_missing_pdf_warning")
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Default.WarningAmber,
                                    contentDescription = "Aviso sobre tus PDFs",
                                    tint = semantics.gold,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "No aparece en tus PDFs",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = semantics.gold
                                    )
                                    Text(
                                        text = warning,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    // Mistake (in Red) + Right Answer + Why
                    if (whiteboard.hasError) {
                        Surface(
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.error),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("whiteboard_error_box")
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ErrorOutline,
                                    contentDescription = "Tu error",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "Tu error",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                    Text(
                                        text = whiteboard.studentErrorText.ifBlank {
                                            "Se detectó una imprecisión en tu respuesta oral."
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }

                        if (whiteboard.correctAnswerText.isNotBlank()) {
                            Surface(
                                color = semantics.success.copy(alpha = 0.13f),
                                border = BorderStroke(1.2.dp, semantics.success),
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("whiteboard_correct_answer_box")
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "✓ Respuesta correcta",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = semantics.success
                                    )
                                    Text(
                                        text = whiteboard.correctAnswerText,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        if (whiteboard.whyExplanation.isNotBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("whiteboard_why_box")
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "Por qué",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = whiteboard.whyExplanation,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    // Step-by-step Board Explanation
                    if (visibleSteps.isNotEmpty() || whiteboard.activeTypingStepText.isNotBlank()) {
                        Text(
                            text = "Explicación paso a paso",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    visibleSteps.forEachIndexed { idx, stepText ->
                        WhiteboardStepRow(
                            stepNumber = idx + 1,
                            text = stepText,
                            isActivelyTyping = false,
                            cursorAlpha = 1f
                        )
                    }

                    if (whiteboard.activeTypingStepText.isNotBlank()) {
                        WhiteboardStepRow(
                            stepNumber = visibleSteps.size + 1,
                            text = whiteboard.activeTypingStepText,
                            isActivelyTyping = whiteboard.isWritingLive,
                            cursorAlpha = cursorAlpha
                        )
                    }

                    // Final Reasoning Question Card
                    if (whiteboard.reasoningQuestion.isNotBlank() &&
                        (!whiteboard.isWritingLive || whiteboard.activeTypingStepText.isBlank())
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("whiteboard_reasoning_question_box")
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Psychology,
                                    contentDescription = "Pregunta de razonamiento",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "Pregunta de razonamiento",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = whiteboard.reasoningQuestion,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Live synchronized voice caption strip while tutor speaks
            if ((whiteboard.isWritingLive || isModelSpeaking) && whiteboard.liveVoiceCaption.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = "Audio sincronizado",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = whiteboard.liveVoiceCaption,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun WhiteboardStepRow(
    stepNumber: Int,
    text: String,
    isActivelyTyping: Boolean,
    cursorAlpha: Float
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (isActivelyTyping) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
            }
        ),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(24.dp)
                    .background(
                        color = if (isActivelyTyping) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer,
                        shape = CircleShape
                    )
            ) {
                Text(
                    text = stepNumber.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isActivelyTyping) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Text(
                text = if (isActivelyTyping) "$text ▌" else text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f).alpha(if (isActivelyTyping) 0.92f + (0.08f * cursorAlpha) else 1f)
            )
        }
    }
}

@Composable
private fun OralTranscriptCard(
    transcripts: List<OralTranscriptEntry>,
    listState: LazyListState,
    modifier: Modifier = Modifier
) {
    val semantics = LocalSenseiSemanticColors.current
    Card(
        modifier = modifier.testTag("oral_transcript_card"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        if (transcripts.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(18.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Default.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(38.dp))
                Spacer(Modifier.height(8.dp))
                Text(
                    "Habla de forma natural cuando inicies el examen oral.",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "El audio se transmite en tiempo real (PCM baja latencia) y aquí verás el historial hablado.",
                    style = MaterialTheme.typography.bodySmall,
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
                items(transcripts, key = { it.id }) { entry ->
                    Surface(
                        color = if (entry.isUser) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.medium,
                        border = if (!entry.isUser) BorderStroke(1.dp, semantics.gold.copy(alpha = 0.35f)) else null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = entry.speakerName,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (entry.isUser) MaterialTheme.colorScheme.primary else semantics.gold
                            )
                            Text(entry.text, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}
