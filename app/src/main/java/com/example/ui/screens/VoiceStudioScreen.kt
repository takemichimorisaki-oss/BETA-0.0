package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.AiPersonality
import com.example.ui.components.CharacterAvatarBadge
import com.example.ui.theme.PlusJakartaFontFamily
import com.example.voice.gemini.GeminiTtsService
import com.example.voice.gemini.GeminiTtsUiState
import com.example.voice.gemini.StopGeminiTtsOnDispose
import kotlinx.coroutines.launch

private const val VOICE_STUDIO_OWNER_ID = "voice_studio"

@Composable
fun VoiceStudioScreen(
    profanityIntensity: Int,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val geminiTts = remember(context) { GeminiTtsService.getInstance(context) }
    val ttsUi by geminiTts.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    BackHandler(onBack = onBack)
    StopGeminiTtsOnDispose(ownerId = VOICE_STUDIO_OWNER_ID)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp)
            ) {
                VoiceStudioHeader(
                    modelId = GeminiTtsService.MODEL_ID,
                    cachedClipsCount = ttsUi.cachedClipsCount,
                    onBack = onBack
                )

                VoiceStudioStatusBanner(
                    ttsUi = ttsUi,
                    onStop = { geminiTts.stop() },
                    onDismissNotice = { geminiTts.clearNotice() }
                )

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("voice_studio_list"),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.RecordVoiceOver,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "Personaliza la voz, el estilo y el saludo de cada tutor. " +
                                        "El audio de saludo se guarda en el teléfono y se reutiliza sin gastar cuota, " +
                                        "salvo que cambies la voz, el estilo o el texto.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                    }

                    items(AiPersonality.entries, key = { it.id }) { persona ->
                        VoiceStudioTutorCard(
                            personality = persona,
                            profanityIntensity = profanityIntensity,
                            geminiTts = geminiTts,
                            ttsUi = ttsUi,
                            onShowFeedback = { msg ->
                                scope.launch {
                                    snackbarHostState.showSnackbar(msg)
                                }
                            }
                        )
                    }

                    item {
                        Spacer(Modifier.height(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceStudioHeader(
    modelId: String,
    cachedClipsCount: Int,
    onBack: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        tonalElevation = 2.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("voice_studio_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Volver"
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Estudio de voces",
                        style = MaterialTheme.typography.titleLarge,
                        fontFamily = PlusJakartaFontFamily,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$modelId • $cachedClipsCount audios guardados",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun VoiceStudioStatusBanner(
    ttsUi: GeminiTtsUiState,
    onStop: () -> Unit,
    onDismissNotice: () -> Unit
) {
    val isBusy = ttsUi.isGenerating || ttsUi.isPlaying
    val notice = ttsUi.noticeMessage
    val showBanner = isBusy || !notice.isNullOrBlank()
    AnimatedVisibility(visible = showBanner) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            shape = MaterialTheme.shapes.small,
            color = if (!notice.isNullOrBlank()) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.primaryContainer
            }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (ttsUi.isGenerating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.GraphicEq,
                        contentDescription = null,
                        tint = if (!notice.isNullOrBlank()) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = notice ?: ttsUi.statusText,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (!notice.isNullOrBlank()) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (isBusy) {
                    TextButton(
                        onClick = onStop,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text("Detener")
                    }
                } else if (!notice.isNullOrBlank()) {
                    TextButton(
                        onClick = onDismissNotice,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text("OK")
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceStudioTutorCard(
    personality: AiPersonality,
    profanityIntensity: Int,
    geminiTts: GeminiTtsService,
    ttsUi: GeminiTtsUiState,
    onShowFeedback: (String) -> Unit
) {
    val savedSpec = remember(personality, ttsUi.voiceConfigVersion) {
        geminiTts.voiceSpecFor(personality)
    }
    val savedGreeting = remember(personality, profanityIntensity, ttsUi.voiceConfigVersion) {
        geminiTts.greetingTextFor(personality, profanityIntensity)
    }
    val hasCustom = remember(personality, ttsUi.voiceConfigVersion) {
        geminiTts.hasCustomVoiceSettings(personality)
    }

    var draftVoice by remember(personality, savedSpec.voiceName) { mutableStateOf(savedSpec.voiceName) }
    var draftStyle by remember(personality, savedSpec.stylePrompt) { mutableStateOf(savedSpec.stylePrompt) }
    var draftText by remember(personality, savedGreeting) { mutableStateOf(savedGreeting) }
    var showVoicePicker by remember(personality) { mutableStateOf(false) }

    val cardEventKey = "voice_studio_${personality.id}"
    val isThisCardBusy = (ttsUi.isGenerating || ttsUi.isPlaying) && ttsUi.activeEventKey == cardEventKey

    val matchesSavedVoice = draftVoice == savedSpec.voiceName
    val matchesSavedStyle = draftStyle.trim() == savedSpec.stylePrompt.trim()
    val matchesSavedText = draftText.trim() == savedGreeting.trim()
    val hasUnsavedChanges = !matchesSavedVoice || !matchesSavedStyle || !matchesSavedText

    val isSavedGreetingCached = remember(
        personality,
        savedSpec.voiceName,
        savedSpec.stylePrompt,
        savedGreeting,
        ttsUi.cachedClipsCount,
        ttsUi.voiceConfigVersion
    ) {
        geminiTts.hasCachedAudio(savedGreeting, personality, isGreeting = true)
    }

    val testUsesSavedGreetingCache = matchesSavedVoice && matchesSavedStyle && matchesSavedText
    val draftAudioCached = remember(
        personality,
        draftVoice,
        draftStyle,
        draftText,
        testUsesSavedGreetingCache,
        ttsUi.cachedClipsCount
    ) {
        geminiTts.hasCachedAudioWithOverride(
            text = draftText,
            personality = personality,
            voiceName = draftVoice,
            stylePrompt = draftStyle,
            isGreeting = testUsesSavedGreetingCache
        )
    }

    val selectedVoiceInfo = remember(draftVoice) {
        GeminiTtsService.AVAILABLE_VOICES.firstOrNull { it.name == draftVoice }
    }

    if (showVoicePicker) {
        VoicePickerDialog(
            tutorName = personality.characterName,
            selectedVoiceName = draftVoice,
            onSelectVoice = { voice ->
                draftVoice = voice.name
                showVoicePicker = false
            },
            onDismiss = { showVoicePicker = false }
        )
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("voice_studio_card_${personality.id}"),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
        ),
        border = BorderStroke(
            width = if (hasUnsavedChanges) 1.5.dp else 1.dp,
            color = if (hasUnsavedChanges) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CharacterAvatarBadge(personality = personality, size = 52.dp)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = personality.characterName,
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = PlusJakartaFontFamily,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = personality.shortRole,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = MaterialTheme.shapes.extraSmall,
                    color = if (isSavedGreetingCached) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (isSavedGreetingCached) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Saludo guardado",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = if (isSavedGreetingCached) "Saludo guardado" else "Sin cache",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSavedGreetingCached) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Voz de Gemini",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clickable { showVoicePicker = true }
                        .testTag("voice_studio_picker_${personality.id}"),
                    colors = CardDefaults.outlinedCardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = selectedVoiceInfo?.let { "${it.name} — ${it.descriptorEs}" } ?: draftVoice,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Guardada actualmente: ${savedSpec.voiceName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.ArrowDropDown,
                            contentDescription = "Elegir voz"
                        )
                    }
                }
            }

            OutlinedTextField(
                value = draftStyle,
                onValueChange = { draftStyle = it },
                label = { Text("Estilo (tono, velocidad, emoción)") },
                placeholder = { Text("Ej: tono cálido y firme, velocidad media, emoción serena") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("voice_studio_style_${personality.id}")
            )

            OutlinedTextField(
                value = draftText,
                onValueChange = { draftText = it },
                label = { Text("Texto para probar / saludo") },
                placeholder = { Text("Escribe la frase de prueba o el saludo del tutor...") },
                minLines = 2,
                maxLines = 5,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("voice_studio_text_${personality.id}")
            )

            if (!draftAudioCached && draftText.isNotBlank()) {
                Text(
                    text = "Gasta cuota: este audio no está guardado.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.testTag("voice_studio_quota_warning_${personality.id}")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isThisCardBusy) {
                    OutlinedButton(
                        onClick = { geminiTts.stop() },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("voice_studio_stop_${personality.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = "Detener",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Detener", maxLines = 1)
                    }
                } else {
                    OutlinedButton(
                        onClick = {
                            val txt = draftText.trim()
                            if (txt.isEmpty()) {
                                onShowFeedback("Escribe un texto para probar la voz.")
                                return@OutlinedButton
                            }
                            geminiTts.speakWithOverride(
                                text = txt,
                                personality = personality,
                                voiceName = draftVoice,
                                stylePrompt = draftStyle,
                                eventKey = cardEventKey,
                                isGreeting = testUsesSavedGreetingCache,
                                ownerId = VOICE_STUDIO_OWNER_ID
                            )
                        },
                        enabled = draftText.isNotBlank(),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("voice_studio_test_${personality.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = if (draftAudioCached) "Probar voz guardada" else "Probar voz (gasta cuota)",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (draftAudioCached) "Probar (guardado)" else "Probar",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Button(
                    onClick = {
                        val changed = geminiTts.saveVoiceSettings(
                            personality = personality,
                            voiceName = draftVoice,
                            stylePrompt = draftStyle,
                            greetingText = draftText,
                            profanityIntensity = profanityIntensity
                        )
                        val feedback = if (changed) {
                            "Guardado para ${personality.characterName}. El saludo se regenerará la próxima vez que se escuche."
                        } else {
                            "Sin cambios para ${personality.characterName}: se conserva el audio de saludo guardado."
                        }
                        onShowFeedback(feedback)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("voice_studio_save_${personality.id}")
                ) {
                    Icon(
                        imageVector = if (hasUnsavedChanges) Icons.Default.Save else Icons.Default.Check,
                        contentDescription = "Guardar configuración de voz",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Guardar", maxLines = 1)
                }
            }

            if (hasCustom) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = {
                            geminiTts.resetVoiceSettings(personality)
                            onShowFeedback("Se restableció la voz original de ${personality.characterName}.")
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("voice_studio_reset_${personality.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.RestartAlt,
                            contentDescription = "Restablecer voz",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Restablecer")
                    }
                }
            }
        }
    }
}

@Composable
private fun VoicePickerDialog(
    tutorName: String,
    selectedVoiceName: String,
    onSelectVoice: (com.example.voice.gemini.GeminiAvailableVoice) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(
                    text = "Elegir voz de Gemini",
                    style = MaterialTheme.typography.titleLarge,
                    fontFamily = PlusJakartaFontFamily
                )
                Text(
                    text = "$tutorName • ${GeminiTtsService.MODEL_ID}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .testTag("voice_picker_list"),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(GeminiTtsService.AVAILABLE_VOICES, key = { it.name }) { voice ->
                    val selected = voice.name == selectedVoiceName
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onSelectVoice(voice) }
                            .testTag("voice_option_${voice.name.lowercase()}"),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        } else {
                            Color.Transparent
                        },
                        shape = MaterialTheme.shapes.small
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = { onSelectVoice(voice) }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = voice.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                                Text(
                                    text = voice.descriptorEs,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Text("Cerrar")
            }
        }
    )
}
