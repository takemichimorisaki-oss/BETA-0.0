package com.example.ui.guidedclass

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.model.AiPersonality
import com.example.ui.components.CharacterAvatarBadge
import com.example.ui.theme.LocalSenseiSemanticColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GuidedClassInteractiveQaPanel(
    mode: ClassInteractionMode,
    activeTutor: AiPersonality,
    step: GuidedClassStep,
    voiceState: GuidedClassVoiceState,
    typedText: String,
    isEvaluating: Boolean,
    isTutorSpeaking: Boolean,
    checkpointEvaluation: GuidedClassAnswerEvaluation?,
    studentQuestionReply: GuidedClassStudentQuestionReply?,
    fishRewardNotice: String?,
    onTypedTextChange: (String) -> Unit,
    onSubmitTyped: () -> Unit,
    onStartVoiceListening: () -> Unit,
    onStopVoiceListening: () -> Unit,
    onRepeatVoiceListening: () -> Unit,
    onUpdateCapturedTranscript: (String) -> Unit,
    onConfirmVoiceTranscript: () -> Unit,
    onClearVoiceTranscript: () -> Unit,
    onMicPermissionDenied: () -> Unit,
    onRetryCheckpoint: () -> Unit,
    onContinueAfterCheckpoint: () -> Unit,
    onResumeAfterStudentQuestion: () -> Unit,
    onAskAnotherDoubt: () -> Unit,
    modifier: Modifier = Modifier,
    checkpointIndex: Int = 0,
    checkpointTotal: Int = 1,
    currentQuestionText: String = step.checkpointQuestion,
    hasMoreCheckpointsInSection: Boolean = false,
    onSwitchToChalkboard: (() -> Unit)? = null,
    sourceCitation: String = "",
    retryAttemptCount: Int = 0,
    maxRetries: Int = 2,
    isFinalClosingQuestion: Boolean = false,
    onSkipBlock: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val semantics = LocalSenseiSemanticColors.current
    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (granted) {
            onStartVoiceListening()
        } else {
            onMicPermissionDenied()
        }
    }

    val pulseScale by animateFloatAsState(
        targetValue = if (voiceState.isListening) 1f + (voiceState.inputLevel * 0.22f) else 1f,
        label = "class_voice_pulse"
    )

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(
            1.4.dp,
            if (mode == ClassInteractionMode.CHECKPOINT_QUESTION) semantics.gold else MaterialTheme.colorScheme.primary
        ),
        modifier = modifier.testTag("guided_class_qa_panel")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CharacterAvatarBadge(personality = activeTutor, size = 38.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            mode != ClassInteractionMode.CHECKPOINT_QUESTION -> "Tu pregunta para ${activeTutor.characterName}"
                            isFinalClosingQuestion -> "Pregunta final • Prof. ${activeTutor.characterName}"
                            else -> "Pregunta de atención • Prof. ${activeTutor.characterName}"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = buildString {
                            if (mode == ClassInteractionMode.CHECKPOINT_QUESTION && checkpointTotal > 1) {
                                append("Pregunta ${checkpointIndex + 1} de $checkpointTotal • ")
                            }
                            if (mode == ClassInteractionMode.CHECKPOINT_QUESTION && retryAttemptCount > 0 && checkpointEvaluation == null) {
                                val shownRetry = retryAttemptCount.coerceAtMost(maxRetries)
                                append("Reintento $shownRetry de $maxRetries • ")
                            }
                            append(
                                when {
                                    isEvaluating -> "Revisando tu PDF..."
                                    voiceState.isListening -> "Modo vivo activo: escuchando..."
                                    isTutorSpeaking -> "${activeTutor.characterName} respondiendo con voz..."
                                    else -> "Responde para continuar"
                                }
                            )
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (voiceState.isListening || isTutorSpeaking) semantics.success else semantics.gold
                    )
                }
            }

            fishRewardNotice?.let { notice ->
                Surface(
                    color = semantics.success.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, semantics.success),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = notice,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = semantics.success,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            // Tutor's Prompt Question
            if (mode == ClassInteractionMode.CHECKPOINT_QUESTION && currentQuestionText.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (sourceCitation.isNotBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                                shape = MaterialTheme.shapes.extraSmall
                            ) {
                                Text(
                                    text = "Fuente: $sourceCitation",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Default.Psychology,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = currentQuestionText,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            } else if (mode == ClassInteractionMode.STUDENT_QUESTION && studentQuestionReply == null) {
                Text(
                    text = "Pregunta lo que necesites sobre \"${step.title}\". ${activeTutor.characterName} responderá usando tus PDFs y retomará la clase aquí.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Evaluation Result (Checkpoint)
            if (mode == ClassInteractionMode.CHECKPOINT_QUESTION && checkpointEvaluation != null) {
                val isCorrect = checkpointEvaluation.verdict == ClassAnswerVerdict.CORRECT
                val isRevealAfterMaxRetries = checkpointEvaluation.isMaxRetriesReveal
                val canAdvance = isCorrect || isRevealAfterMaxRetries
                val (badgeColor, badgeTitle) = when {
                    isCorrect -> semantics.success to "¡Correcto!"
                    isRevealAfterMaxRetries -> semantics.gold to "Respuesta correcta tras $maxRetries reintentos"
                    checkpointEvaluation.verdict == ClassAnswerVerdict.PARTIAL ->
                        semantics.gold to "Respuesta parcial — intenta de nuevo (${retryAttemptCount.coerceAtMost(maxRetries)}/$maxRetries)"
                    else ->
                        MaterialTheme.colorScheme.error to "Incorrecto — revisa otro ejemplo (${retryAttemptCount.coerceAtMost(maxRetries)}/$maxRetries)"
                }

                checkpointEvaluation.noticeBanner?.let { banner ->
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = banner,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }

                Surface(
                    color = badgeColor.copy(alpha = 0.14f),
                    border = BorderStroke(1.2.dp, badgeColor),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().testTag("guided_qa_evaluation_card")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = badgeTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = badgeColor
                        )
                        Text(
                            text = checkpointEvaluation.spokenFeedback,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (isRevealAfterMaxRetries && checkpointEvaluation.revealedAnswerText.isNotBlank()) {
                            HorizontalDivider()
                            Text(
                                text = "Respuesta modelo${if (sourceCitation.isNotBlank()) " ($sourceCitation)" else ""}:",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = checkpointEvaluation.revealedAnswerText,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        } else if (!isCorrect && checkpointEvaluation.boardCorrectionSummary.isNotBlank()) {
                            HorizontalDivider()
                            Text(
                                text = checkpointEvaluation.boardCorrectionTitle.ifBlank { "Repaso puntual" },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = checkpointEvaluation.boardCorrectionSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        val altExampleText = checkpointEvaluation.alternateExample.ifBlank { checkpointEvaluation.remedialExample }
                        if (!isCorrect && altExampleText.isNotBlank()) {
                            HorizontalDivider()
                            Surface(
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Otro ejemplo distinto: $altExampleText",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(8.dp)
                                )
                            }
                        }
                        if (!isCorrect && !isRevealAfterMaxRetries && checkpointEvaluation.hintText.isNotBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Pista: ${checkpointEvaluation.hintText}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.padding(8.dp)
                                )
                            }
                        }
                        if (!isCorrect && onSwitchToChalkboard != null) {
                            OutlinedButton(
                                onClick = onSwitchToChalkboard,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Ver esquema completo en el pizarrón", maxLines = 2, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!canAdvance) {
                        Button(
                            onClick = onRetryCheckpoint,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f, fill = true)
                                .heightIn(min = 48.dp)
                                .testTag("guided_qa_retry_btn")
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Cambiar respuesta y reintentar", maxLines = 2, textAlign = TextAlign.Center)
                        }
                    } else {
                        Button(
                            onClick = onContinueAfterCheckpoint,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1.2f, fill = true)
                                .heightIn(min = 48.dp)
                                .testTag("guided_qa_continue_btn")
                        ) {
                            Text(
                                text = when {
                                    hasMoreCheckpointsInSection -> "Siguiente pregunta"
                                    isFinalClosingQuestion -> "Ver cierre final"
                                    else -> "Continuar clase"
                                },
                                maxLines = 2,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    }
                }
                return@Column
            }

            // Student Interruption Reply
            if (mode == ClassInteractionMode.STUDENT_QUESTION && studentQuestionReply != null) {
                studentQuestionReply.noticeBanner?.let { banner ->
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = banner,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }

                if (studentQuestionReply.notInPdf) {
                    Surface(
                        color = semantics.gold.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, semantics.gold),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = semantics.gold, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Ese punto no aparece completo en los PDFs cargados.",
                                style = MaterialTheme.typography.labelSmall,
                                color = semantics.gold
                            )
                        }
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = studentQuestionReply.answerText,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(12.dp)
                    )
                }

                if (onSwitchToChalkboard != null) {
                    OutlinedButton(
                        onClick = onSwitchToChalkboard,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Ver apunte en el pizarrón", maxLines = 2, textAlign = TextAlign.Center)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onAskAnotherDoubt,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Text("Otra duda", maxLines = 2, textAlign = TextAlign.Center)
                    }
                    Button(
                        onClick = onResumeAfterStudentQuestion,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1.2f).heightIn(min = 48.dp).testTag("guided_qa_resume_btn")
                    ) {
                        Text("Retomar clase", maxLines = 2, textAlign = TextAlign.Center)
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
                return@Column
            }

            if (isEvaluating) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "${activeTutor.characterName} está consultando tus PDFs...",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            } else {
                // Voice Warning Banner (permission / quota / offline / noise)
                voiceState.voiceWarning?.let { warning ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth().testTag("voice_warning_banner")
                    ) {
                        Text(
                            text = warning,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }

                // Live Mic Button + Live Status
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(52.dp)
                            .scale(pulseScale)
                            .border(
                                width = 2.dp,
                                color = if (voiceState.isListening) semantics.success else MaterialTheme.colorScheme.primary,
                                shape = CircleShape
                            )
                    ) {
                        Button(
                            onClick = {
                                if (voiceState.isListening) {
                                    onStopVoiceListening()
                                } else if (!hasMicPermission) {
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                } else {
                                    onStartVoiceListening()
                                }
                            },
                            enabled = !voiceState.isTranscribingAudio,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (voiceState.isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier.size(48.dp).testTag("guided_qa_mic_button"),
                            contentPadding = PaddingValues(0.dp)
                        ) {
                            Icon(
                                imageVector = if (voiceState.isListening) Icons.Default.Stop else Icons.Default.Mic,
                                contentDescription = if (voiceState.isListening) "Detener micrófono" else "Hablar por micrófono",
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                voiceState.isListening -> "Escuchando en vivo... toca ■ al terminar"
                                voiceState.isTranscribingAudio -> "Transcribiendo lo que dijiste..."
                                else -> "Responder por voz (modo live)"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (voiceState.isListening && voiceState.livePartialTranscript.isNotBlank()) {
                            Text(
                                text = "\"${voiceState.livePartialTranscript}\"",
                                style = MaterialTheme.typography.bodySmall,
                                color = semantics.success
                            )
                        } else if (!voiceState.isListening && !voiceState.isTranscribingAudio) {
                            Text(
                                text = "Toca el micrófono, habla y confirma la transcripción.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Transcript Confirmation Card
                if (voiceState.capturedTranscript.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "¿Se entendió bien lo que dijiste?",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                            OutlinedTextField(
                                value = voiceState.capturedTranscript,
                                onValueChange = onUpdateCapturedTranscript,
                                label = { Text("Transcripción (puedes corregirla si hace falta)") },
                                modifier = Modifier.fillMaxWidth().testTag("voice_transcript_preview")
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onRepeatVoiceListening,
                                    modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("repeat_voice_btn")
                                ) {
                                    Icon(Icons.Default.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Repetir", maxLines = 1)
                                }
                                Button(
                                    onClick = onConfirmVoiceTranscript,
                                    modifier = Modifier.weight(1.2f).minimumInteractiveComponentSize().testTag("confirm_voice_transcript_btn")
                                ) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Confirmar", maxLines = 1)
                                }
                            }
                            TextButton(
                                onClick = onClearVoiceTranscript,
                                modifier = Modifier.align(Alignment.End).minimumInteractiveComponentSize()
                            ) {
                                Text("Descartar audio")
                            }
                        }
                    }
                }

                // Always-available Text Input
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = typedText,
                        onValueChange = onTypedTextChange,
                        placeholder = {
                            Text(
                                if (mode == ClassInteractionMode.CHECKPOINT_QUESTION) {
                                    "O escribe tu respuesta aquí..."
                                } else {
                                    "Escribe tu pregunta sobre la clase..."
                                }
                            )
                        },
                        maxLines = 3,
                        modifier = Modifier.weight(1f).testTag("guided_qa_text_input")
                    )
                    Button(
                        onClick = onSubmitTyped,
                        enabled = typedText.isNotBlank() && !voiceState.isListening && !voiceState.isTranscribingAudio,
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("guided_qa_send_text_btn")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Enviar texto", modifier = Modifier.size(18.dp))
                    }
                }

                // Escape Hatch: only allow explicit "Saltar bloque" (no silently skipping individual questions)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    if (mode == ClassInteractionMode.CHECKPOINT_QUESTION && onSkipBlock != null) {
                        TextButton(
                            onClick = onSkipBlock,
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("guided_qa_skip_block_btn")
                        ) {
                            Text(if (isFinalClosingQuestion) "Saltar al resumen final" else "Saltar bloque")
                        }
                    } else if (mode == ClassInteractionMode.STUDENT_QUESTION) {
                        TextButton(
                            onClick = onResumeAfterStudentQuestion,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Text("Volver a la clase")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ChalkboardOverlayCard(
    overlay: ClassBoardOverlay,
    chalkWhite: Color,
    chalkMuted: Color,
    chalkGold: Color
) {
    val accentColor = if (overlay.isCorrection) Color(0xFFFFB74D) else Color(0xFF4DD0E1)
    Surface(
        color = Color.Black.copy(alpha = 0.34f),
        border = BorderStroke(1.4.dp, accentColor.copy(alpha = 0.8f)),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().testTag("chalkboard_overlay_card")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = overlay.title.uppercase(),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = accentColor
            )
            if (overlay.summaryText.isNotBlank()) {
                Text(
                    text = overlay.summaryText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = chalkWhite
                )
            }
            overlay.points.forEach { pt ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("•", color = accentColor, fontWeight = FontWeight.Bold)
                    Text(pt, style = MaterialTheme.typography.bodySmall, color = chalkWhite)
                }
            }
            if (overlay.exampleText.isNotBlank()) {
                Surface(
                    color = Color.White.copy(alpha = 0.08f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Ejemplo del PDF: ${overlay.exampleText}",
                        style = MaterialTheme.typography.bodySmall,
                        color = chalkGold,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }
            if (overlay.diagramType != GuidedClassDiagramType.NONE &&
                (overlay.diagramNodes.isNotEmpty() || overlay.tableRows.isNotEmpty())
            ) {
                OverlayBoardDiagram(
                    overlay = overlay,
                    chalkWhite = chalkWhite,
                    chalkMuted = chalkMuted,
                    accentColor = accentColor
                )
            }
        }
    }
}

@Composable
private fun OverlayBoardDiagram(
    overlay: ClassBoardOverlay,
    chalkWhite: Color,
    chalkMuted: Color,
    accentColor: Color
) {
    Surface(
        color = Color.White.copy(alpha = 0.05f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (overlay.diagramTitle.isNotBlank()) {
                Text(
                    text = overlay.diagramTitle,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = accentColor
                )
            }
            if (overlay.diagramType == GuidedClassDiagramType.COMPARISON_TABLE && overlay.tableRows.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.White.copy(alpha = 0.08f), MaterialTheme.shapes.extraSmall)
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    Text(overlay.tableHeaders.first, style = MaterialTheme.typography.labelSmall, color = accentColor, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(6.dp))
                    Text(overlay.tableHeaders.second, style = MaterialTheme.typography.labelSmall, color = accentColor, modifier = Modifier.weight(1.2f))
                }
                overlay.tableRows.forEach { r ->
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp)) {
                        Text(r.left, style = MaterialTheme.typography.bodySmall, color = chalkWhite, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(6.dp))
                        Text(r.right, style = MaterialTheme.typography.bodySmall, color = chalkMuted, modifier = Modifier.weight(1.2f))
                    }
                }
            } else {
                overlay.diagramNodes.forEachIndexed { idx, node ->
                    Surface(
                        color = Color.Black.copy(alpha = 0.25f),
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.4f)),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
                            Text(node.label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = accentColor)
                            if (node.detail.isNotBlank()) {
                                Text(node.detail, style = MaterialTheme.typography.bodySmall, color = chalkWhite)
                            }
                        }
                    }
                    if (idx < overlay.diagramNodes.lastIndex && overlay.diagramType == GuidedClassDiagramType.FLOW_STEPS) {
                        Box(modifier = Modifier.fillMaxWidth().height(12.dp), contentAlignment = Alignment.Center) {
                            Canvas(modifier = Modifier.size(12.dp)) {
                                val cx = size.width / 2f
                                drawLine(accentColor, Offset(cx, 0f), Offset(cx, size.height - 3f), strokeWidth = 1.8.dp.toPx())
                                drawPath(
                                    Path().apply {
                                        moveTo(cx - 4f, size.height - 5f)
                                        lineTo(cx, size.height)
                                        lineTo(cx + 4f, size.height - 5f)
                                    },
                                    color = accentColor
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
