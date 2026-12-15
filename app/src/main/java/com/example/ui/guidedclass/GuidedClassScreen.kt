package com.example.ui.guidedclass

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.AppContainer
import com.example.model.AiPersonality
import com.example.ui.components.CharacterAvatarBadge
import com.example.ui.components.JapaneseDojoBackdrop
import com.example.ui.components.SeigaihaWaveDivider
import com.example.ui.components.ToriiGateMotifIcon
import com.example.ui.theme.LocalSenseiSemanticColors

@Composable
fun GuidedClassHost(
    appContainer: AppContainer,
    initialSelectedTopicIds: Set<Long>,
    initialTutor: AiPersonality = AiPersonality.STRICT_DRILL,
    onLaunchOralExam: (Long) -> Unit,
    onLaunchActiveStudy: (Long) -> Unit,
    onOpenLibrary: () -> Unit,
    onExit: () -> Unit
) {
    val context = LocalContext.current
    val vm: GuidedClassViewModel = viewModel(
        key = "guided_class_${initialSelectedTopicIds.sorted().joinToString("_")}_${initialTutor.id}",
        factory = GuidedClassViewModel.provideFactory(context, appContainer, initialSelectedTopicIds, initialTutor)
    )
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val voiceState by vm.voiceState.collectAsStateWithLifecycle()
    val topics by vm.availableTopics.collectAsStateWithLifecycle()
    val ttsActiveMessageId by vm.ttsActiveMessageId.collectAsStateWithLifecycle()
    val isOnline by vm.isOnline.collectAsStateWithLifecycle()

    BackHandler {
        when {
            uiState.interactionMode == ClassInteractionMode.STUDENT_QUESTION -> {
                vm.resumeClassAfterStudentQuestion()
            }
            uiState.interactionMode == ClassInteractionMode.CHECKPOINT_QUESTION -> {
                vm.skipOrContinueAfterCheckpoint()
            }
            uiState.activePlan != null && (uiState.selectedTopic?.pdfs?.size ?: 0) > 1 -> {
                vm.openPdfPickerForCurrentTopic()
            }
            uiState.showPdfPicker && topics.size > 1 -> {
                vm.backToTopicList()
            }
            else -> {
                vm.onExitClass()
                onExit()
            }
        }
    }

    JapaneseDojoBackdrop(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        GuidedClassContent(
            uiState = uiState,
            voiceState = voiceState,
            topics = topics,
            isOnline = isOnline,
            ttsActiveMessageId = ttsActiveMessageId,
            onSelectTopic = vm::openTopic,
            onSelectPdf = { topic, pdfId ->
                vm.startClassForPdf(topic, pdfId, resumeSaved = true)
            },
            onRestartPdfFromStart = { topic, pdfId ->
                vm.startClassForPdf(topic, pdfId, resumeSaved = false)
            },
            onOpenPdfPicker = vm::openPdfPickerForCurrentTopic,
            onBackToTopics = vm::backToTopicList,
            onRetryFailedPdf = vm::retryFailedPdfLoad,
            onRegeneratePlan = {
                val topic = uiState.selectedTopic
                val plan = uiState.activePlan
                if (topic != null && plan != null) {
                    vm.startClassForPdf(topic, plan.pdfId, resumeSaved = false, forceRegenerate = true)
                }
            },
            onNextStep = vm::nextStep,
            onPreviousStep = vm::previousStep,
            onTogglePause = vm::togglePauseResume,
            onRepeatExplanation = vm::repeatCurrentExplanation,
            onToggleVoiceMuted = vm::toggleVoiceMutedInClass,
            onSwitchTutor = vm::switchClassTutor,
            onOpenCheckpointQuestion = vm::openCheckpointQuestionForCurrentStep,
            onOpenStudentQuestion = { vm.openStudentQuestionPrompt(startVoiceImmediately = false) },
            onStudentInputTextChange = vm::updateStudentInputText,
            onSubmitTypedInteraction = vm::submitTypedInteraction,
            onStartVoiceListening = vm::startVoiceListening,
            onStopVoiceListening = vm::stopVoiceListening,
            onRepeatVoiceListening = vm::repeatVoiceListening,
            onUpdateCapturedTranscript = vm::updateCapturedVoiceTranscript,
            onConfirmVoiceTranscript = vm::confirmVoiceTranscriptAndSubmit,
            onClearVoiceTranscript = vm::clearVoiceTranscript,
            onMicPermissionDenied = vm::onMicPermissionDenied,
            onRetryCheckpoint = vm::retryCheckpointAnswer,
            onContinueAfterCheckpoint = vm::skipOrContinueAfterCheckpoint,
            onResumeAfterStudentQuestion = vm::resumeClassAfterStudentQuestion,
            onAskAnotherDoubt = { vm.openStudentQuestionPrompt(startVoiceImmediately = false) },
            onRestartFromBeginning = vm::restartFromBeginning,
            onLaunchOralExam = { topicId ->
                vm.onExitClass()
                onLaunchOralExam(topicId)
            },
            onLaunchActiveStudy = { topicId ->
                vm.onExitClass()
                onLaunchActiveStudy(topicId)
            },
            onOpenLibrary = {
                vm.onExitClass()
                onOpenLibrary()
            },
            onExit = {
                vm.onExitClass()
                onExit()
            }
        )
    }
}

@Composable
private fun GuidedClassContent(
    uiState: GuidedClassUiState,
    voiceState: GuidedClassVoiceState,
    topics: List<GuidedClassTopicItem>,
    isOnline: Boolean,
    ttsActiveMessageId: String?,
    onSelectTopic: (GuidedClassTopicItem) -> Unit,
    onSelectPdf: (GuidedClassTopicItem, Long) -> Unit,
    onRestartPdfFromStart: (GuidedClassTopicItem, Long) -> Unit,
    onOpenPdfPicker: () -> Unit,
    onBackToTopics: () -> Unit,
    onRetryFailedPdf: () -> Unit,
    onRegeneratePlan: () -> Unit,
    onNextStep: () -> Unit,
    onPreviousStep: () -> Unit,
    onTogglePause: () -> Unit,
    onRepeatExplanation: () -> Unit,
    onToggleVoiceMuted: () -> Unit,
    onSwitchTutor: (AiPersonality) -> Unit,
    onOpenCheckpointQuestion: () -> Unit,
    onOpenStudentQuestion: () -> Unit,
    onStudentInputTextChange: (String) -> Unit,
    onSubmitTypedInteraction: () -> Unit,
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
    onRestartFromBeginning: () -> Unit,
    onLaunchOralExam: (Long) -> Unit,
    onLaunchActiveStudy: (Long) -> Unit,
    onOpenLibrary: () -> Unit,
    onExit: () -> Unit
) {
    when {
        uiState.isLoading -> {
            GuidedClassLoadingView(
                activeTutor = uiState.activeTutor,
                message = uiState.loadingMessage,
                onExit = onExit
            )
        }
        uiState.errorMessage != null -> {
            GuidedClassErrorView(
                errorMessage = uiState.errorMessage,
                canRetry = uiState.errorPdf != null,
                onRetry = onRetryFailedPdf,
                onChooseOther = {
                    if ((uiState.selectedTopic?.pdfs?.size ?: 0) > 1) onOpenPdfPicker() else onBackToTopics()
                },
                onExit = onExit
            )
        }
        uiState.activePlan != null && uiState.isClassCompleted -> {
            GuidedClassCompletedView(
                plan = uiState.activePlan,
                activeTutor = uiState.activeTutor,
                onLaunchOralExam = { onLaunchOralExam(uiState.activePlan.topicId) },
                onLaunchActiveStudy = { onLaunchActiveStudy(uiState.activePlan.topicId) },
                onRestartFromBeginning = onRestartFromBeginning,
                onChooseAnotherClass = {
                    if ((uiState.selectedTopic?.pdfs?.size ?: 0) > 1) onOpenPdfPicker() else onBackToTopics()
                },
                onExit = onExit
            )
        }
        uiState.activePlan != null -> {
            val step = uiState.currentStep
            if (step != null) {
                GuidedClassLectureView(
                    plan = uiState.activePlan,
                    step = step,
                    stepIndex = uiState.currentStepIndex,
                    revealedUnits = uiState.revealedBoardUnits,
                    isPaused = uiState.isPaused,
                    isTutorSpeaking = ttsActiveMessageId?.startsWith("guided_class_") == true,
                    voiceMuted = uiState.voiceMutedInClass,
                    hasMultiplePdfsInTopic = (uiState.selectedTopic?.pdfs?.size ?: 0) > 1,
                    pageBitmap = uiState.currentPageBitmap,
                    isPageBitmapLoading = uiState.isPageBitmapLoading,
                    isOnline = isOnline,
                    uiState = uiState,
                    voiceState = voiceState,
                    onPrevious = onPreviousStep,
                    onNext = onNextStep,
                    onTogglePause = onTogglePause,
                    onRepeat = onRepeatExplanation,
                    onToggleVoiceMuted = onToggleVoiceMuted,
                    onSwitchTutor = onSwitchTutor,
                    onOpenCheckpointQuestion = onOpenCheckpointQuestion,
                    onOpenStudentQuestion = onOpenStudentQuestion,
                    onStudentInputTextChange = onStudentInputTextChange,
                    onSubmitTypedInteraction = onSubmitTypedInteraction,
                    onStartVoiceListening = onStartVoiceListening,
                    onStopVoiceListening = onStopVoiceListening,
                    onRepeatVoiceListening = onRepeatVoiceListening,
                    onUpdateCapturedTranscript = onUpdateCapturedTranscript,
                    onConfirmVoiceTranscript = onConfirmVoiceTranscript,
                    onClearVoiceTranscript = onClearVoiceTranscript,
                    onMicPermissionDenied = onMicPermissionDenied,
                    onRetryCheckpoint = onRetryCheckpoint,
                    onContinueAfterCheckpoint = onContinueAfterCheckpoint,
                    onResumeAfterStudentQuestion = onResumeAfterStudentQuestion,
                    onAskAnotherDoubt = onAskAnotherDoubt,
                    onOpenPdfPicker = onOpenPdfPicker,
                    onRegeneratePlan = onRegeneratePlan,
                    onExit = onExit
                )
            }
        }
        uiState.showPdfPicker && uiState.selectedTopic != null -> {
            PdfClassPickerView(
                topic = uiState.selectedTopic,
                activeTutor = uiState.activeTutor,
                canGoBackToTopics = topics.size > 1,
                onSelectPdf = { pdfId -> onSelectPdf(uiState.selectedTopic, pdfId) },
                onRestartPdf = { pdfId -> onRestartPdfFromStart(uiState.selectedTopic, pdfId) },
                onBackToTopics = onBackToTopics,
                onExit = onExit
            )
        }
        else -> {
            TopicClassSelectorView(
                topics = topics,
                activeTutor = uiState.activeTutor,
                onSelectTopic = onSelectTopic,
                onOpenLibrary = onOpenLibrary,
                onExit = onExit
            )
        }
    }
}

@Composable
private fun TopicClassSelectorView(
    topics: List<GuidedClassTopicItem>,
    activeTutor: AiPersonality,
    onSelectTopic: (GuidedClassTopicItem) -> Unit,
    onOpenLibrary: () -> Unit,
    onExit: () -> Unit
) {
    val semantics = LocalSenseiSemanticColors.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                CharacterAvatarBadge(personality = activeTutor, size = 44.dp)
                Column {
                    Text("Dar la clase con ${activeTutor.characterName}", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Clase guiada en pizarrón usando solo tus PDFs",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            OutlinedButton(
                onClick = onExit,
                modifier = Modifier.minimumInteractiveComponentSize().testTag("guided_class_exit_selector")
            ) {
                Text("Salir")
            }
        }

        SeigaihaWaveDivider()

        if (topics.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.MenuBook,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(48.dp)
                    )
                    Text("Aún no hay clases con PDFs", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Sube al menos un PDF a cualquier tema desde Biblioteca para que Prof. ${activeTutor.characterName} pueda preparar el pizarrón e impartir la clase.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(onClick = onOpenLibrary, modifier = Modifier.fillMaxWidth()) {
                        Text("Ir a Biblioteca PDF")
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(topics, key = { it.topicId }) { topic ->
                    val resumedPdf = topic.pdfs.firstOrNull { it.pdfId == topic.lastUsedPdfId }
                        ?: topic.pdfs.firstOrNull { it.savedProgress != null }
                    val progress = resumedPdf?.savedProgress
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth().testTag("guided_topic_card_${topic.topicId}")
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
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(topic.name, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "${topic.pdfs.size} PDF(s) en este tema",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (progress != null) {
                                    Surface(
                                        color = semantics.gold.copy(alpha = 0.16f),
                                        shape = MaterialTheme.shapes.small
                                    ) {
                                        Text(
                                            text = if (progress.completed) {
                                                "Completada"
                                            } else {
                                                "Parte ${progress.lastStepIndex + 1} de ${progress.totalSteps}"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = semantics.gold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                            if (topic.description.isNotBlank()) {
                                Text(
                                    topic.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Button(
                                onClick = { onSelectTopic(topic) },
                                modifier = Modifier.fillMaxWidth().testTag("topic_give_class_btn_${topic.topicId}")
                            ) {
                                Icon(Icons.Default.School, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (topic.pdfs.size > 1) "Elegir PDF y dar la clase" else "Dar la clase")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfClassPickerView(
    topic: GuidedClassTopicItem,
    activeTutor: AiPersonality,
    canGoBackToTopics: Boolean,
    onSelectPdf: (Long) -> Unit,
    onRestartPdf: (Long) -> Unit,
    onBackToTopics: () -> Unit,
    onExit: () -> Unit
) {
    val semantics = LocalSenseiSemanticColors.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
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
                if (canGoBackToTopics) {
                    IconButton(onClick = onBackToTopics) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver a temas")
                    }
                }
                Column {
                    Text(topic.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "Elige qué documento impartirá Prof. ${activeTutor.characterName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            OutlinedButton(onClick = onExit) {
                Text("Salir")
            }
        }

        SeigaihaWaveDivider()

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(topic.pdfs, key = { it.pdfId }) { pdfItem ->
                val isLastUsed = pdfItem.pdfId == topic.lastUsedPdfId
                val prog = pdfItem.savedProgress
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (isLastUsed) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        }
                    ),
                    border = if (isLastUsed) BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary) else null,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(pdfItem.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${pdfItem.pageCount} páginas • ${pdfItem.statusLabel}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (isLastUsed) {
                                Surface(color = semantics.gold.copy(alpha = 0.20f), shape = MaterialTheme.shapes.extraSmall) {
                                    Text(
                                        "Última vista",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = semantics.gold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }

                        if (prog != null) {
                            Text(
                                text = if (prog.completed) {
                                    "Clase completada (${prog.totalSteps} partes)"
                                } else {
                                    "Te quedaste en Parte ${prog.lastStepIndex + 1} de ${prog.totalSteps}"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (prog.completed) semantics.success else semantics.gold
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { onSelectPdf(pdfItem.pdfId) },
                                modifier = Modifier.weight(1f).testTag("select_pdf_class_${pdfItem.pdfId}")
                            ) {
                                Text(
                                    when {
                                        prog != null && !prog.completed && prog.lastStepIndex > 0 ->
                                            "Continuar (Parte ${prog.lastStepIndex + 1})"
                                        prog?.completed == true -> "Repasar clase"
                                        else -> "Dar la clase"
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (prog != null && !prog.completed && prog.lastStepIndex > 0) {
                                OutlinedButton(onClick = { onRestartPdf(pdfItem.pdfId) }) {
                                    Text("Desde inicio")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GuidedClassLoadingView(
    activeTutor: AiPersonality,
    message: String,
    onExit: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CharacterAvatarBadge(personality = activeTutor, size = 72.dp)
        Spacer(Modifier.height(16.dp))
        CircularProgressIndicator()
        Spacer(Modifier.height(14.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Leyendo exclusivamente tus PDFs para armar el pizarrón, esquemas y explicación...",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(20.dp))
        OutlinedButton(onClick = onExit) {
            Text("Cancelar y salir")
        }
    }
}

@Composable
private fun GuidedClassErrorView(
    errorMessage: String,
    canRetry: Boolean,
    onRetry: () -> Unit,
    onChooseOther: () -> Unit,
    onExit: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Default.Warning,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(52.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text("No se pudo iniciar la clase", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(14.dp)
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (canRetry) {
                Button(onClick = onRetry, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Reintentar")
                }
            }
            OutlinedButton(onClick = onChooseOther, modifier = Modifier.weight(1f)) {
                Text("Elegir otro")
            }
            TextButton(onClick = onExit) {
                Text("Salir")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GuidedClassLectureView(
    plan: GuidedClassPlan,
    step: GuidedClassStep,
    stepIndex: Int,
    revealedUnits: Int,
    isPaused: Boolean,
    isTutorSpeaking: Boolean,
    voiceMuted: Boolean,
    hasMultiplePdfsInTopic: Boolean,
    pageBitmap: Bitmap?,
    isPageBitmapLoading: Boolean,
    isOnline: Boolean,
    uiState: GuidedClassUiState,
    voiceState: GuidedClassVoiceState,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onTogglePause: () -> Unit,
    onRepeat: () -> Unit,
    onToggleVoiceMuted: () -> Unit,
    onSwitchTutor: (AiPersonality) -> Unit,
    onOpenCheckpointQuestion: () -> Unit,
    onOpenStudentQuestion: () -> Unit,
    onStudentInputTextChange: (String) -> Unit,
    onSubmitTypedInteraction: () -> Unit,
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
    onOpenPdfPicker: () -> Unit,
    onRegeneratePlan: () -> Unit,
    onExit: () -> Unit
) {
    val semantics = LocalSenseiSemanticColors.current
    val activeTutor = uiState.activeTutor
    val totalSteps = plan.steps.size.coerceAtLeast(1)
    var showFullPagePreview by remember(stepIndex) { mutableStateOf(false) }
    var showTutorSwitcherSheet by remember { mutableStateOf(false) }

    if (showTutorSwitcherSheet) {
        ModalBottomSheet(onDismissRequest = { showTutorSwitcherSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Cambiar tutor de esta clase",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Cambia al profesor sin perder tu página, progreso ni respuestas. Tu tutor global del Dojo no se modifica.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                AiPersonality.entries.forEach { option ->
                    val selected = option == activeTutor
                    Card(
                        onClick = {
                            onSwitchTutor(option)
                            showTutorSwitcherSheet = false
                        },
                        colors = CardDefaults.cardColors(
                            containerColor = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        ),
                        border = if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("switch_class_tutor_${option.id}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = {
                                    onSwitchTutor(option)
                                    showTutorSwitcherSheet = false
                                }
                            )
                            CharacterAvatarBadge(personality = option, size = 46.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Prof. ${option.characterName}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = option.guidedClassStylePhrase(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Tutor activo",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    if (showFullPagePreview && pageBitmap != null) {
        Dialog(
            onDismissRequest = { showFullPagePreview = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${plan.pdfTitle} • Página ${step.sourcePage1Based ?: 1}",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { showFullPagePreview = false }) {
                            Icon(Icons.Default.Close, contentDescription = "Cerrar página")
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        Image(
                            bitmap = pageBitmap.asImageBitmap(),
                            contentDescription = "Página ${step.sourcePage1Based ?: 1} del PDF",
                            contentScale = ContentScale.FillWidth,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Header + Progress Bar + Mid-class Tutor Switcher
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onExit,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.minimumInteractiveComponentSize().testTag("guided_class_exit_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Salir", modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Salir", maxLines = 1)
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp)
            ) {
                Text(
                    text = plan.topicName,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = MaterialTheme.shapes.extraSmall
                    ) {
                        Text(
                            text = "Parte ${stepIndex + 1}/$totalSteps",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                    Surface(
                        onClick = { showTutorSwitcherSheet = true },
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                        shape = MaterialTheme.shapes.extraSmall,
                        modifier = Modifier.testTag("guided_class_switch_tutor_btn")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            CharacterAvatarBadge(personality = activeTutor, size = 18.dp)
                            Text(
                                text = activeTutor.characterName,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1
                            )
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowDown,
                                contentDescription = "Cambiar tutor",
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onToggleVoiceMuted,
                    modifier = Modifier.minimumInteractiveComponentSize().testTag("guided_class_mute_voice_btn")
                ) {
                    Icon(
                        imageVector = if (voiceMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = if (voiceMuted) {
                            "Activar voz de ${activeTutor.characterName}"
                        } else {
                            "Silenciar voz de ${activeTutor.characterName}"
                        },
                        tint = if (voiceMuted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
                    )
                }
                if (hasMultiplePdfsInTopic) {
                    IconButton(
                        onClick = onOpenPdfPicker,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Default.SwapHoriz, contentDescription = "Cambiar PDF de la clase")
                    }
                } else if (isOnline && !plan.generatedWithAi) {
                    IconButton(
                        onClick = onRegeneratePlan,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = "Mejorar clase con IA")
                    }
                }
            }
        }

        LinearProgressIndicator(
            progress = { (stepIndex + 1).toFloat() / totalSteps.toFloat() },
            modifier = Modifier.fillMaxWidth().height(6.dp)
        )

        if (!plan.warningBanner.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = plan.warningBanner,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        // Responsive Split: Chalkboard + Tutor Lecturer / Interactive Q&A
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            val sideBySide = maxWidth >= 720.dp
            val isInteractiveOpen = uiState.interactionMode != ClassInteractionMode.NONE
            if (sideBySide) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ChalkboardSurface(
                        plan = plan,
                        step = step,
                        revealedUnits = revealedUnits,
                        pageBitmap = pageBitmap,
                        isPageBitmapLoading = isPageBitmapLoading,
                        boardOverlay = uiState.boardOverlay,
                        onExpandPage = { showFullPagePreview = true },
                        modifier = Modifier.weight(1.2f).fillMaxHeight()
                    )
                    if (isInteractiveOpen) {
                        GuidedClassInteractiveQaPanel(
                            mode = uiState.interactionMode,
                            activeTutor = activeTutor,
                            step = step,
                            voiceState = voiceState,
                            typedText = uiState.studentInputText,
                            isEvaluating = uiState.isEvaluatingInteraction,
                            isTutorSpeaking = isTutorSpeaking,
                            checkpointEvaluation = uiState.checkpointEvaluation,
                            studentQuestionReply = uiState.studentQuestionReply,
                            fishRewardNotice = uiState.fishRewardNotice,
                            onTypedTextChange = onStudentInputTextChange,
                            onSubmitTyped = onSubmitTypedInteraction,
                            onStartVoiceListening = onStartVoiceListening,
                            onStopVoiceListening = onStopVoiceListening,
                            onRepeatVoiceListening = onRepeatVoiceListening,
                            onUpdateCapturedTranscript = onUpdateCapturedTranscript,
                            onConfirmVoiceTranscript = onConfirmVoiceTranscript,
                            onClearVoiceTranscript = onClearVoiceTranscript,
                            onMicPermissionDenied = onMicPermissionDenied,
                            onRetryCheckpoint = onRetryCheckpoint,
                            onContinueAfterCheckpoint = onContinueAfterCheckpoint,
                            onResumeAfterStudentQuestion = onResumeAfterStudentQuestion,
                            onAskAnotherDoubt = onAskAnotherDoubt,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    } else {
                        LecturerPanel(
                            activeTutor = activeTutor,
                            step = step,
                            isPaused = isPaused,
                            isSpeaking = isTutorSpeaking,
                            voiceMuted = voiceMuted,
                            hasPendingCheckpoint = step.checkpointQuestion.isNotBlank() &&
                                step.index !in uiState.completedCheckpointSteps,
                            onRepeat = onRepeat,
                            onOpenCheckpointQuestion = onOpenCheckpointQuestion,
                            onOpenStudentQuestion = onOpenStudentQuestion,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ChalkboardSurface(
                        plan = plan,
                        step = step,
                        revealedUnits = revealedUnits,
                        pageBitmap = pageBitmap,
                        isPageBitmapLoading = isPageBitmapLoading,
                        boardOverlay = uiState.boardOverlay,
                        onExpandPage = { showFullPagePreview = true },
                        modifier = Modifier
                            .weight(if (isInteractiveOpen) 0.85f else 1.2f)
                            .fillMaxWidth()
                    )
                    if (isInteractiveOpen) {
                        GuidedClassInteractiveQaPanel(
                            mode = uiState.interactionMode,
                            activeTutor = activeTutor,
                            step = step,
                            voiceState = voiceState,
                            typedText = uiState.studentInputText,
                            isEvaluating = uiState.isEvaluatingInteraction,
                            isTutorSpeaking = isTutorSpeaking,
                            checkpointEvaluation = uiState.checkpointEvaluation,
                            studentQuestionReply = uiState.studentQuestionReply,
                            fishRewardNotice = uiState.fishRewardNotice,
                            onTypedTextChange = onStudentInputTextChange,
                            onSubmitTyped = onSubmitTypedInteraction,
                            onStartVoiceListening = onStartVoiceListening,
                            onStopVoiceListening = onStopVoiceListening,
                            onRepeatVoiceListening = onRepeatVoiceListening,
                            onUpdateCapturedTranscript = onUpdateCapturedTranscript,
                            onConfirmVoiceTranscript = onConfirmVoiceTranscript,
                            onClearVoiceTranscript = onClearVoiceTranscript,
                            onMicPermissionDenied = onMicPermissionDenied,
                            onRetryCheckpoint = onRetryCheckpoint,
                            onContinueAfterCheckpoint = onContinueAfterCheckpoint,
                            onResumeAfterStudentQuestion = onResumeAfterStudentQuestion,
                            onAskAnotherDoubt = onAskAnotherDoubt,
                            modifier = Modifier.weight(1.35f).fillMaxWidth()
                        )
                    } else {
                        LecturerPanel(
                            activeTutor = activeTutor,
                            step = step,
                            isPaused = isPaused,
                            isSpeaking = isTutorSpeaking,
                            voiceMuted = voiceMuted,
                            hasPendingCheckpoint = step.checkpointQuestion.isNotBlank() &&
                                step.index !in uiState.completedCheckpointSteps,
                            onRepeat = onRepeat,
                            onOpenCheckpointQuestion = onOpenCheckpointQuestion,
                            onOpenStudentQuestion = onOpenStudentQuestion,
                            modifier = Modifier.weight(0.95f).fillMaxWidth()
                        )
                    }
                }
            }
        }

        // Playback & Step Controls Bar (compact padding + wrapping to avoid clipped labels)
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onPrevious,
                        enabled = stepIndex > 0,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("guided_prev_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Anterior", style = MaterialTheme.typography.labelMedium, maxLines = 2, textAlign = TextAlign.Center)
                    }

                    FilledTonalButton(
                        onClick = onTogglePause,
                        enabled = uiState.interactionMode == ClassInteractionMode.NONE,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("guided_pause_resume_button")
                    ) {
                        Icon(
                            imageVector = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(3.dp))
                        Text(
                            text = if (isPaused) "Reanudar" else "Pausar",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 2,
                            textAlign = TextAlign.Center
                        )
                    }

                    Button(
                        onClick = onNext,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("guided_next_button")
                    ) {
                        Text(
                            text = if (stepIndex >= totalSteps - 1) "Finalizar" else "Siguiente",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 2,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.width(3.dp))
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(15.dp))
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onRepeat,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("guided_repeat_button")
                    ) {
                        Icon(Icons.Default.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Repetir", maxLines = 1)
                    }
                    FilledTonalButton(
                        onClick = onOpenStudentQuestion,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f).testTag("interrupt_ask_toshiro_btn")
                    ) {
                        Icon(Icons.Default.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Preguntar a ${activeTutor.characterName}",
                            maxLines = 2,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChalkboardSurface(
    plan: GuidedClassPlan,
    step: GuidedClassStep,
    revealedUnits: Int,
    pageBitmap: Bitmap?,
    isPageBitmapLoading: Boolean,
    boardOverlay: ClassBoardOverlay?,
    onExpandPage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantics = LocalSenseiSemanticColors.current
    val boardBorder = semantics.gold.copy(alpha = 0.55f)
    val boardBgTop = Color(0xFF102421)
    val boardBgBottom = Color(0xFF0A1718)
    val chalkWhite = Color(0xFFF3F6F4)
    val chalkMuted = Color(0xFFBBD0CA)
    val chalkGold = Color(0xFFF7C96E)
    val scrollState = rememberScrollState()

    androidx.compose.runtime.LaunchedEffect(boardOverlay) {
        if (boardOverlay != null) {
            scrollState.animateScrollTo(scrollState.maxValue)
        }
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.8.dp, boardBorder),
        color = Color.Transparent,
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(boardBgTop, boardBgBottom)))
                .drawBehind {
                    val stepPx = 28.dp.toPx()
                    var y = stepPx
                    while (y < size.height) {
                        drawLine(
                            color = Color.White.copy(alpha = 0.03f),
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = 1f
                        )
                        y += stepPx
                    }
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(14.dp),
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
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ToriiGateMotifIcon(size = 18.dp, tint = chalkGold)
                        Text(
                            text = "PIZARRÓN DE CLASE",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = chalkGold
                        )
                    }
                    if (step.sourcePage1Based != null) {
                        Surface(
                            color = Color.White.copy(alpha = 0.10f),
                            shape = MaterialTheme.shapes.extraSmall,
                            modifier = Modifier.clickable(enabled = pageBitmap != null, onClick = onExpandPage)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Default.ZoomIn,
                                    contentDescription = "Ver página del PDF",
                                    tint = chalkGold,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "Pág. ${step.sourcePage1Based}/${plan.totalPages}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = chalkGold
                                )
                            }
                        }
                    }
                }

                // Unit 1: Title
                AnimatedVisibility(
                    visible = revealedUnits >= 1,
                    enter = fadeIn(spring(stiffness = Spring.StiffnessLow)) + expandVertically()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = step.title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = chalkWhite
                        )
                        if (step.boardSummaryNote.isNotBlank()) {
                            Text(
                                text = step.boardSummaryNote,
                                style = MaterialTheme.typography.labelSmall,
                                color = chalkMuted
                            )
                        }
                        HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                    }
                }

                // Unit 2..N: Progressive Key Ideas
                step.keyIdeas.forEachIndexed { idx, idea ->
                    AnimatedVisibility(
                        visible = revealedUnits >= (2 + idx),
                        enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) + expandVertically()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text("•", color = chalkGold, fontWeight = FontWeight.Bold)
                            Text(
                                text = idea,
                                style = MaterialTheme.typography.bodyMedium,
                                color = chalkWhite
                            )
                        }
                    }
                }

                // Formulas / Exact Rules Box
                val formulaStartUnit = 2 + step.keyIdeas.size
                step.formulasOrRules.forEachIndexed { fIdx, formula ->
                    AnimatedVisibility(
                        visible = revealedUnits >= (formulaStartUnit + fIdx),
                        enter = fadeIn() + expandVertically()
                    ) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.30f),
                            border = BorderStroke(1.dp, chalkGold.copy(alpha = 0.45f)),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = formula,
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                color = chalkGold,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }

                // Final Chalkboard Unit: PDF Page Figure OR Compose Diagram
                val visualUnitThreshold = formulaStartUnit + step.formulasOrRules.size
                AnimatedVisibility(
                    visible = revealedUnits >= visualUnitThreshold,
                    enter = fadeIn() + expandVertically()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (step.hasVisualInPdf) {
                            Surface(
                                color = Color.White.copy(alpha = 0.08f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = pageBitmap != null, onClick = onExpandPage)
                            ) {
                                Column(
                                    modifier = Modifier.padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Imagen / Tabla del PDF (Pág. ${step.sourcePage1Based ?: 1})",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = chalkGold
                                        )
                                        if (pageBitmap != null) {
                                            Text(
                                                text = "Toca para ampliar",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = chalkMuted
                                            )
                                        }
                                    }
                                    when {
                                        isPageBitmapLoading -> {
                                            Box(
                                                modifier = Modifier.fillMaxWidth().height(120.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                CircularProgressIndicator(modifier = Modifier.size(24.dp), color = chalkGold)
                                            }
                                        }
                                        pageBitmap != null -> {
                                            Image(
                                                bitmap = pageBitmap.asImageBitmap(),
                                                contentDescription = "Figura o tabla de la página ${step.sourcePage1Based ?: 1}",
                                                contentScale = ContentScale.FillWidth,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(175.dp)
                                                    .clip(MaterialTheme.shapes.small)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (step.diagramType != GuidedClassDiagramType.NONE &&
                            (step.diagramNodes.isNotEmpty() || step.tableRows.isNotEmpty())
                        ) {
                            ChalkboardComposeDiagram(
                                step = step,
                                chalkWhite = chalkWhite,
                                chalkMuted = chalkMuted,
                                chalkGold = chalkGold
                            )
                        }
                    }
                }

                if (boardOverlay != null) {
                    ChalkboardOverlayCard(
                        overlay = boardOverlay,
                        chalkWhite = chalkWhite,
                        chalkMuted = chalkMuted,
                        chalkGold = chalkGold
                    )
                }
            }
        }
    }
}

@Composable
private fun ChalkboardComposeDiagram(
    step: GuidedClassStep,
    chalkWhite: Color,
    chalkMuted: Color,
    chalkGold: Color
) {
    Surface(
        color = Color.White.copy(alpha = 0.06f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = step.diagramTitle.ifBlank { "Esquema visual" },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = chalkGold
            )

            if (step.diagramType == GuidedClassDiagramType.COMPARISON_TABLE && step.tableRows.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.White.copy(alpha = 0.10f), MaterialTheme.shapes.extraSmall)
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Text(
                        step.tableHeaders.first,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = chalkGold,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        step.tableHeaders.second,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = chalkGold,
                        modifier = Modifier.weight(1.3f)
                    )
                }
                step.tableRows.forEach { row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(row.left, style = MaterialTheme.typography.bodySmall, color = chalkWhite, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        Text(row.right, style = MaterialTheme.typography.bodySmall, color = chalkMuted, modifier = Modifier.weight(1.3f))
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                }
            } else {
                step.diagramNodes.forEachIndexed { idx, node ->
                    Surface(
                        color = Color.Black.copy(alpha = 0.25f),
                        border = BorderStroke(1.dp, chalkGold.copy(alpha = 0.35f)),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = node.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = chalkGold
                            )
                            if (node.detail.isNotBlank()) {
                                Text(
                                    text = node.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = chalkWhite
                                )
                            }
                        }
                    }
                    if (idx < step.diagramNodes.lastIndex &&
                        (step.diagramType == GuidedClassDiagramType.FLOW_STEPS ||
                            step.diagramType == GuidedClassDiagramType.PROCESS_ARROWS)
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth().height(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(modifier = Modifier.size(16.dp)) {
                                val cx = size.width / 2f
                                drawLine(
                                    color = chalkGold,
                                    start = Offset(cx, 0f),
                                    end = Offset(cx, size.height - 4f),
                                    strokeWidth = 2.dp.toPx()
                                )
                                val arrow = Path().apply {
                                    moveTo(cx - 5f, size.height - 7f)
                                    lineTo(cx, size.height)
                                    lineTo(cx + 5f, size.height - 7f)
                                }
                                drawPath(arrow, color = chalkGold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LecturerPanel(
    activeTutor: AiPersonality,
    step: GuidedClassStep,
    isPaused: Boolean,
    isSpeaking: Boolean,
    voiceMuted: Boolean,
    hasPendingCheckpoint: Boolean,
    onRepeat: () -> Unit,
    onOpenCheckpointQuestion: () -> Unit,
    onOpenStudentQuestion: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantics = LocalSenseiSemanticColors.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CharacterAvatarBadge(personality = activeTutor, size = 38.dp)
                    Column {
                        Text(
                            text = "Prof. ${activeTutor.characterName}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        val statusText = when {
                            isPaused -> "Clase en pausa"
                            voiceMuted -> "Voz silenciada (solo texto)"
                            isSpeaking -> "Explicando con voz..."
                            else -> "Explicación guiada"
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSpeaking) semantics.success else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onRepeat) {
                    Icon(Icons.Default.Replay, contentDescription = "Repetir explicación")
                }
            }

            HorizontalDivider()

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = step.toshiroExplanation,
                    style = MaterialTheme.typography.bodyLarge
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (hasPendingCheckpoint) {
                    Button(
                        onClick = onOpenCheckpointQuestion,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("open_checkpoint_btn")
                    ) {
                        Text("Responder pregunta", maxLines = 2, textAlign = TextAlign.Center)
                    }
                } else {
                    OutlinedButton(
                        onClick = onOpenStudentQuestion,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("panel_ask_toshiro_btn")
                    ) {
                        Text("Tengo una duda", maxLines = 2, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

@Composable
private fun GuidedClassCompletedView(
    plan: GuidedClassPlan,
    activeTutor: AiPersonality,
    onLaunchOralExam: () -> Unit,
    onLaunchActiveStudy: () -> Unit,
    onRestartFromBeginning: () -> Unit,
    onChooseAnotherClass: () -> Unit,
    onExit: () -> Unit
) {
    val semantics = LocalSenseiSemanticColors.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            border = BorderStroke(1.5.dp, semantics.gold.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CharacterAvatarBadge(personality = activeTutor, size = 56.dp)
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = semantics.success,
                        modifier = Modifier.size(32.dp)
                    )
                }

                Text(
                    text = "¡Clase completada con ${activeTutor.characterName}!",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Terminaste las ${plan.steps.size} partes de \"${plan.pdfTitle}\" (${plan.topicName}). Ahora toca demostrar lo aprendido.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Button(
                    onClick = onLaunchOralExam,
                    modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize().testTag("guided_finish_oral_exam_btn")
                ) {
                    Icon(Icons.Default.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Ir al Examen Oral de este tema")
                }

                FilledTonalButton(
                    onClick = onLaunchActiveStudy,
                    modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize().testTag("guided_finish_active_study_btn")
                ) {
                    Icon(Icons.Default.School, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Estudiar este mismo tema")
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onRestartFromBeginning,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Repasar")
                    }
                    OutlinedButton(
                        onClick = onChooseAnotherClass,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Otra clase")
                    }
                }

                TextButton(onClick = onExit) {
                    Text("Volver al Dojo")
                }
            }
        }
    }
}
