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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lightbulb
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
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.AppContainer
import com.example.data.pdf.ConceptMapProgress
import com.example.model.AiPersonality
import com.example.model.PenguinPhraseBank
import com.example.model.PenguinReactionMood
import com.example.ui.components.CharacterAvatarBadge
import com.example.ui.components.JapaneseDojoBackdrop
import com.example.ui.components.LocalPenguinMascotActions
import com.example.ui.components.LocalPenguinMascotState
import com.example.ui.components.PenguinMascotCanvas
import com.example.ui.components.SeigaihaWaveDivider
import com.example.ui.components.ToriiGateMotifIcon
import com.example.ui.theme.LocalSenseiSemanticColors
import com.example.voice.gemini.GeminiTtsBar
import com.example.voice.gemini.GeminiTtsService
import com.example.voice.gemini.StopGeminiTtsOnDispose
import com.example.voice.supertonic.LocalSupertonicReader

private enum class PortraitLecturePane {
    CHALKBOARD,
    INTERACTION
}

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
    val isOnline by vm.isOnline.collectAsStateWithLifecycle()
    val supertonicReader = LocalSupertonicReader.current
    val geminiTts = remember(context) { GeminiTtsService.getInstance(context) }
    LaunchedEffect(Unit) { supertonicReader?.stop() }
    StopGeminiTtsOnDispose(ownerId = "guided_class")
    LaunchedEffect(voiceState.isListening) {
        if (voiceState.isListening) {
            geminiTts.stopIfOwner("guided_class")
        }
    }

    BackHandler {
        when {
            uiState.pendingTutorSwitch != null -> {
                vm.dismissPendingTutorSwitch()
            }
            uiState.missingConceptMapPrompt != null -> {
                vm.dismissMissingConceptMapPrompt()
            }
            uiState.awaitingPriorKnowledge -> {
                vm.dismissPriorKnowledgePrompt()
            }
            uiState.isInFinalClosing -> {
                vm.finishClassFromClosing()
            }
            uiState.interactionMode == ClassInteractionMode.STUDENT_QUESTION -> {
                vm.resumeClassAfterStudentQuestion()
            }
            uiState.interactionMode == ClassInteractionMode.CHECKPOINT_QUESTION -> {
                vm.dismissCheckpointToChalkboard()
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
            onSelectTopic = vm::openTopic,
            onSelectPdf = { topic, pdfId ->
                vm.startClassForPdf(topic, pdfId, resumeSaved = true)
            },
            onRestartPdfFromStart = { topic, pdfId ->
                vm.startClassForPdf(topic, pdfId, resumeSaved = false)
            },
            onGenerateMapFirst = vm::generateConceptMapFirstForMissingPrompt,
            onUseFallbackWithoutMap = vm::cancelWaitingConceptMapAndUseFallback,
            onDismissMissingMapPrompt = vm::dismissMissingConceptMapPrompt,
            onOpenPdfPicker = vm::openPdfPickerForCurrentTopic,
            onBackToTopics = vm::backToTopicList,
            onRetryFailedPdf = vm::retryFailedPdfLoad,
            onRegeneratePlan = {
                val topic = uiState.selectedTopic
                val plan = uiState.activePlan
                if (topic != null && plan != null) {
                    vm.startClassForPdf(
                        topic = topic,
                        pdfId = plan.pdfId,
                        resumeSaved = false,
                        forceRegenerate = true,
                        allowFallbackWithoutMap = !plan.usedConceptMap
                    )
                }
            },
            onNextStep = vm::nextStep,
            onPreviousStep = vm::previousStep,
            onTogglePause = vm::togglePauseResume,
            onRepeatExplanation = vm::repeatCurrentExplanation,
            onToggleVoiceMuted = vm::toggleVoiceMutedInClass,
            onSwitchTutor = vm::switchClassTutor,
            onConfirmTutorSwitch = vm::confirmPendingTutorSwitch,
            onDismissTutorSwitch = vm::dismissPendingTutorSwitch,
            onOpenCheckpointQuestion = { vm.openCheckpointQuestionForCurrentStep() },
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
            onAnswerPriorKnowledge = vm::answerPriorKnowledge,
            onDismissPriorKnowledge = vm::dismissPriorKnowledgePrompt,
            onSkipBlock = vm::skipCurrentBlock,
            onFinishClosing = vm::finishClassFromClosing,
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
    onSelectTopic: (GuidedClassTopicItem) -> Unit,
    onSelectPdf: (GuidedClassTopicItem, Long) -> Unit,
    onRestartPdfFromStart: (GuidedClassTopicItem, Long) -> Unit,
    onGenerateMapFirst: () -> Unit,
    onUseFallbackWithoutMap: () -> Unit,
    onDismissMissingMapPrompt: () -> Unit,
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
    onConfirmTutorSwitch: () -> Unit,
    onDismissTutorSwitch: () -> Unit,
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
    onAnswerPriorKnowledge: (PriorKnowledgeLevel) -> Unit,
    onDismissPriorKnowledge: () -> Unit,
    onSkipBlock: () -> Unit,
    onFinishClosing: () -> Unit,
    onRestartFromBeginning: () -> Unit,
    onLaunchOralExam: (Long) -> Unit,
    onLaunchActiveStudy: (Long) -> Unit,
    onOpenLibrary: () -> Unit,
    onExit: () -> Unit
) {
    uiState.safetyCrisisMessage?.let { crisisMsg ->
        AlertDialog(
            onDismissRequest = {},
            title = {
                Text("Tu bienestar es primero")
            },
            text = {
                Text(crisisMsg)
            },
            confirmButton = {
                Button(
                    onClick = onExit,
                    modifier = Modifier.testTag("safety_crisis_exit_btn")
                ) {
                    Text("Salir de la clase")
                }
            }
        )
    }
    uiState.pendingTutorSwitch?.let { pending ->
        val totalSections = uiState.activePlan?.steps?.size?.coerceAtLeast(1) ?: 1
        AlertDialog(
            onDismissRequest = onDismissTutorSwitch,
            title = {
                Text("Cambiar a ${pending.newTutor.characterName}")
            },
            text = {
                Text(
                    "Se regenerará esta sección (\"${pending.sectionTitle}\") con ${pending.newTutor.characterName} y consumirá 1 petición de tu cuota.\n\n" +
                        "Se conservarán tu sección actual (${uiState.currentStepIndex + 1} de $totalSections), tu progreso y los ${uiState.coveredConceptIds.size} conceptos cubiertos."
                )
            },
            confirmButton = {
                Button(
                    onClick = onConfirmTutorSwitch,
                    modifier = Modifier.testTag("confirm_tutor_switch_btn")
                ) {
                    Text("Regenerar sección")
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = onDismissTutorSwitch,
                    modifier = Modifier.testTag("cancel_tutor_switch_btn")
                ) {
                    Text("Cancelar")
                }
            },
            modifier = Modifier.testTag("tutor_switch_confirm_dialog")
        )
    }

    when {
        uiState.missingConceptMapPrompt != null -> {
            MissingConceptMapView(
                prompt = uiState.missingConceptMapPrompt,
                activeTutor = uiState.activeTutor,
                isGeneratingMap = uiState.generatingConceptMapPdfId == uiState.missingConceptMapPrompt.pdf.pdfId,
                mapProgress = uiState.conceptMapWaitProgress,
                onGenerateMapFirst = onGenerateMapFirst,
                onUseFallbackWithoutMap = onUseFallbackWithoutMap,
                onBack = onDismissMissingMapPrompt
            )
        }
        uiState.isLoading || uiState.isSectionLoading -> {
            val plan = uiState.activePlan
            val sectionSubtitle = if (plan != null) {
                "Sección ${uiState.currentStepIndex + 1} de ${plan.steps.size.coerceAtLeast(1)} • Generando explicación completa sin recortes"
            } else {
                "Leyendo tus PDFs para armar la estructura de cobertura completa..."
            }
            GuidedClassLoadingView(
                activeTutor = uiState.activeTutor,
                message = uiState.loadingMessage,
                subtitle = sectionSubtitle,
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
        uiState.awaitingPriorKnowledge -> {
            PriorKnowledgePromptView(
                activeTutor = uiState.activeTutor,
                topicName = uiState.selectedTopic?.name.orEmpty(),
                questionText = uiState.priorKnowledgeQuestionText.ifBlank { "¿Ya estudiaste este material?" },
                onSelectLevel = onAnswerPriorKnowledge,
                onBack = onDismissPriorKnowledge,
                onExit = onExit
            )
        }
        uiState.activePlan != null && uiState.isInFinalClosing -> {
            GuidedClassClosingView(
                plan = uiState.activePlan,
                uiState = uiState,
                voiceState = voiceState,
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
                onFinishClosing = onFinishClosing,
                onExit = onExit
            )
        }
        uiState.activePlan != null && uiState.isClassCompleted -> {
            GuidedClassCompletedView(
                plan = uiState.activePlan,
                coverageReport = uiState.coverageReport,
                activeTutor = uiState.activeTutor,
                farewellMessage = uiState.farewellMessage,
                closingSummaryPoints = uiState.closingSummaryPoints,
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
                    isTutorSpeaking = false,
                    voiceMuted = uiState.voiceMutedInClass,
                    hasMultiplePdfsInTopic = (uiState.selectedTopic?.pdfs?.size ?: 0) > 1,
                    pageBitmap = uiState.currentPageBitmap,
                    isPageBitmapLoading = uiState.isPageBitmapLoading,
                    isOnline = isOnline,
                    uiState = uiState,
                    voiceState = voiceState,
                    onPrevious = onPreviousStep,
                    onNext = onNextStep,
                    onSkipBlock = onSkipBlock,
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
private fun MissingConceptMapView(
    prompt: MissingConceptMapPrompt,
    activeTutor: AiPersonality,
    isGeneratingMap: Boolean,
    mapProgress: ConceptMapProgress?,
    onGenerateMapFirst: () -> Unit,
    onUseFallbackWithoutMap: () -> Unit,
    onBack: () -> Unit
) {
    val semantics = LocalSenseiSemanticColors.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            border = BorderStroke(1.4.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth().testTag("missing_concept_map_card")
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CharacterAvatarBadge(personality = activeTutor, size = 60.dp)
                Icon(
                    imageVector = Icons.Default.AccountTree,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(34.dp)
                )
                Text(
                    text = "Este PDF aún no tiene mapa de conceptos",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "\"${prompt.pdf.title}\" (${prompt.pdf.pageCount} págs.) todavía no tiene un mapa de conceptos. " +
                        "Generar el mapa primero permite cubrir el 100% de los conceptos en orden página por página y verificar tu avance.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                if (isGeneratingMap) {
                    val total = (mapProgress?.totalSections ?: 1).coerceAtLeast(1)
                    val done = (mapProgress?.completedSections ?: 0).coerceIn(0, total)
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = mapProgress?.message ?: "Generando mapa de conceptos por la cola...",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            LinearProgressIndicator(
                                progress = { done.toFloat() / total.toFloat() },
                                modifier = Modifier.fillMaxWidth().height(6.dp)
                            )
                            Text(
                                text = "Bloques: $done/$total • Conceptos detectados: ${mapProgress?.extractedConceptsCount ?: 0}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    Button(
                        onClick = onGenerateMapFirst,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("guided_generate_map_first_btn")
                    ) {
                        Icon(Icons.Default.AccountTree, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Generar mapa primero (recomendado)", textAlign = TextAlign.Center)
                    }
                }

                HorizontalDivider()

                Surface(
                    color = semantics.gold.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, semantics.gold.copy(alpha = 0.55f)),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Modo respaldo sin mapa: avanzará en ventanas de 1–3 páginas usando el recuperador, sin lista verificada de conceptos ni reporte por concepto.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(10.dp)
                    )
                }

                OutlinedButton(
                    onClick = onUseFallbackWithoutMap,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("guided_use_fallback_no_map_btn")
                ) {
                    Text("Usar respaldo sin mapa (solo recuperador)", textAlign = TextAlign.Center)
                }

                TextButton(
                    onClick = onBack,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Text("Volver")
                }
            }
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
                        "Clase guiada de cobertura completa sobre tus PDFs",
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
                        "Sube al menos un PDF a cualquier tema desde Biblioteca para que ${activeTutor.characterName} pueda impartir la clase.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(onClick = onOpenLibrary, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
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
                                            } else if (progress.totalConceptsCount > 0) {
                                                "Sec. ${progress.lastStepIndex + 1}/${progress.totalSteps} • ${progress.coveredConceptsCount}/${progress.totalConceptsCount}"
                                            } else {
                                                "Sección ${progress.lastStepIndex + 1}/${progress.totalSteps}"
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
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("topic_give_class_btn_${topic.topicId}")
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
                    IconButton(onClick = onBackToTopics, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver a temas")
                    }
                }
                Column {
                    Text(topic.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "Elige qué documento impartirá ${activeTutor.characterName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            OutlinedButton(onClick = onExit, modifier = Modifier.minimumInteractiveComponentSize()) {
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
                                    text = buildString {
                                        append("${pdfItem.pageCount} páginas • ${pdfItem.statusLabel}")
                                        if (pdfItem.conceptMapCount > 0) {
                                            append(" • ${pdfItem.conceptMapCount} conceptos")
                                        } else {
                                            append(" • Sin mapa")
                                        }
                                    },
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
                                text = when {
                                    prog.completed -> "Clase completada (${prog.totalSteps} secciones)"
                                    prog.totalConceptsCount > 0 ->
                                        "Sección ${prog.lastStepIndex + 1} de ${prog.totalSteps} • ${prog.coveredConceptsCount} de ${prog.totalConceptsCount} conceptos"
                                    else -> "Te quedaste en Sección ${prog.lastStepIndex + 1} de ${prog.totalSteps}"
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
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("select_pdf_class_${pdfItem.pdfId}")
                            ) {
                                Text(
                                    when {
                                        prog != null && !prog.completed && prog.lastStepIndex > 0 ->
                                            "Continuar (Sec. ${prog.lastStepIndex + 1})"
                                        prog?.completed == true -> "Repasar clase"
                                        else -> "Dar la clase"
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (prog != null && !prog.completed && prog.lastStepIndex > 0) {
                                OutlinedButton(
                                    onClick = { onRestartPdf(pdfItem.pdfId) },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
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
    subtitle: String,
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
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        OutlinedButton(onClick = onExit, modifier = Modifier.heightIn(min = 48.dp)) {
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
                Button(onClick = onRetry, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Reintentar")
                }
            }
            OutlinedButton(onClick = onChooseOther, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text("Elegir otro")
            }
            TextButton(onClick = onExit, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Salir")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    onSkipBlock: () -> Unit,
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

    val isInteractiveOpen = uiState.interactionMode != ClassInteractionMode.NONE
    var portraitPane by remember(stepIndex, uiState.interactionMode) {
        mutableStateOf(
            if (uiState.interactionMode != ClassInteractionMode.NONE) {
                PortraitLecturePane.INTERACTION
            } else {
                PortraitLecturePane.CHALKBOARD
            }
        )
    }

    LaunchedEffect(uiState.interactionMode) {
        if (uiState.interactionMode != ClassInteractionMode.NONE) {
            portraitPane = PortraitLecturePane.INTERACTION
        }
    }

    if (showTutorSwitcherSheet) {
        ModalBottomSheet(onDismissRequest = { showTutorSwitcherSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Cambiar tutor de esta clase",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Si esta sección ya está en caché con ese profesor no consumirá cuota; si no, te pedirá confirmación antes de regenerarla.",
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
                                    text = option.characterName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = option.guidedClassStylePhrase(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (option == AiPersonality.KIND_PSYCHOLOGIST) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = com.example.model.TutorCrisisSafety.DIEGO_AI_DISCLAIMER,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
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
                        IconButton(onClick = { showFullPagePreview = false }, modifier = Modifier.minimumInteractiveComponentSize()) {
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

    val checkpoints = step.effectiveCheckpoints()
    val pendingCheckpointIdx = uiState.currentStepPendingCheckpointIndex
    val activeQIdx = uiState.activeCheckpointQuestionIndex.coerceIn(0, (checkpoints.size - 1).coerceAtLeast(0))
    val activeCheckpoint = checkpoints.getOrNull(activeQIdx)
    val activeQText = activeCheckpoint?.question ?: step.checkpointQuestion
    val activeQCitation = activeCheckpoint?.sourceCitation.orEmpty()
        .ifBlank { step.boardSummaryNote.removePrefix("Fuente:").trim() }
        .ifBlank { "${plan.pdfTitle} • Págs. ${step.startPage1Based}–${step.endPage1Based}" }
    val doneQSet = uiState.completedCheckpointsByStep[step.index].orEmpty()
    val hasMoreCheckpoints = checkpoints.indices.any { it != activeQIdx && it !in doneQSet }

    val appContext = LocalContext.current
    val geminiTts = remember(appContext) { GeminiTtsService.getInstance(appContext) }
    val geminiTtsUi by geminiTts.uiState.collectAsStateWithLifecycle()
    val effectiveTutorSpeaking = isTutorSpeaking ||
        geminiTtsUi.isPlaying ||
        geminiTtsUi.isGenerating

    val fullStepExplanation = remember(step.index, step.toshiroExplanation, uiState.openingIntroMessage) {
        if (stepIndex == 0 && uiState.openingIntroMessage.isNotBlank()) {
            "${uiState.openingIntroMessage.trim()} ${step.toshiroExplanation.trim()}"
        } else {
            step.toshiroExplanation.trim()
        }
    }
    val lectureReadableText = remember(
        step.index,
        fullStepExplanation,
        uiState.interactionMode,
        activeQText,
        uiState.checkpointEvaluation,
        uiState.studentQuestionReply
    ) {
        when {
            uiState.interactionMode == ClassInteractionMode.CHECKPOINT_QUESTION && uiState.checkpointEvaluation != null -> {
                val ev = uiState.checkpointEvaluation
                buildString {
                    when (ev.verdict) {
                        ClassAnswerVerdict.CORRECT -> append("Correcto. ")
                        ClassAnswerVerdict.PARTIAL -> append("Casi completo. ")
                        ClassAnswerVerdict.INCORRECT -> append("Necesitamos corregir esto. ")
                    }
                    if (ev.spokenFeedback.isNotBlank()) append(ev.spokenFeedback).append(" ")
                    if (ev.boardCorrectionSummary.isNotBlank()) append(ev.boardCorrectionSummary).append(" ")
                    if (ev.revealedAnswerText.isNotBlank()) append("Respuesta correcta: ").append(ev.revealedAnswerText)
                }
            }
            uiState.interactionMode == ClassInteractionMode.CHECKPOINT_QUESTION && activeQText.isNotBlank() -> {
                activeQText
            }
            uiState.interactionMode == ClassInteractionMode.STUDENT_QUESTION && uiState.studentQuestionReply != null -> {
                uiState.studentQuestionReply.answerText
            }
            else -> fullStepExplanation
        }
    }
    val explanationEventKey = "gc_step_${step.index}_${activeTutor.id}_${fullStepExplanation.hashCode()}"
    val lectureEventKey = remember(
        step.index,
        activeTutor.id,
        explanationEventKey,
        uiState.interactionMode,
        activeQIdx,
        uiState.checkpointEvaluation?.verdict,
        uiState.checkpointEvaluation?.spokenFeedback,
        uiState.studentQuestionReply?.answerText
    ) {
        when {
            uiState.interactionMode == ClassInteractionMode.CHECKPOINT_QUESTION && uiState.checkpointEvaluation != null -> {
                val ev = uiState.checkpointEvaluation
                "gc_cp_fb_${step.index}_${activeQIdx}_${ev.verdict}_${ev.spokenFeedback.hashCode()}"
            }
            uiState.interactionMode == ClassInteractionMode.CHECKPOINT_QUESTION && activeQText.isNotBlank() -> {
                "gc_cp_q_${step.index}_${activeQIdx}_${activeTutor.id}"
            }
            uiState.interactionMode == ClassInteractionMode.STUDENT_QUESTION && uiState.studentQuestionReply != null -> {
                "gc_sq_${step.index}_${uiState.studentQuestionReply.answerText.hashCode()}"
            }
            uiState.interactionMode == ClassInteractionMode.STUDENT_QUESTION -> ""
            else -> explanationEventKey
        }
    }
    val shouldPauseAudioForState = voiceState.isListening ||
        voiceMuted ||
        (isPaused && uiState.interactionMode == ClassInteractionMode.NONE)

    LaunchedEffect(lectureEventKey, lectureReadableText, shouldPauseAudioForState, geminiTtsUi.autoReadEnabled) {
        if (shouldPauseAudioForState) {
            geminiTts.stopIfOwner("guided_class")
        } else if (lectureEventKey.isNotEmpty() && lectureReadableText.isNotBlank()) {
            if (!geminiTtsUi.autoReadEnabled) return@LaunchedEffect
            val cur = geminiTts.uiState.value
            if (cur.activeEventKey == lectureEventKey && (cur.isGenerating || cur.isPlaying)) return@LaunchedEffect
            if (cur.completedEventKey == lectureEventKey) return@LaunchedEffect
            geminiTts.speak(
                text = lectureReadableText,
                personality = activeTutor,
                eventKey = lectureEventKey,
                isGreeting = stepIndex == 0 && uiState.interactionMode == ClassInteractionMode.NONE,
                ignoreAutoReadFlag = false,
                ownerId = "guided_class"
            )
        }
    }

    // Avanza a la pregunta SOLO cuando Gemini TTS (o su respaldo Android) termina de leer TODA la explicación.
    LaunchedEffect(
        geminiTtsUi.completedEventKey,
        geminiTtsUi.failedEventKey,
        geminiTtsUi.isGenerating,
        geminiTtsUi.isPlaying,
        explanationEventKey,
        uiState.interactionMode,
        pendingCheckpointIdx,
        voiceMuted,
        isPaused
    ) {
        if (uiState.interactionMode == ClassInteractionMode.NONE &&
            !voiceMuted &&
            !isPaused &&
            pendingCheckpointIdx != null &&
            !geminiTtsUi.isGenerating &&
            !geminiTtsUi.isPlaying &&
            geminiTtsUi.completedEventKey == explanationEventKey &&
            geminiTtsUi.failedEventKey != explanationEventKey
        ) {
            onOpenCheckpointQuestion()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Header + Mid-class Tutor Switcher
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
                Surface(
                    onClick = { showTutorSwitcherSheet = true },
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    shape = MaterialTheme.shapes.extraSmall,
                    modifier = Modifier.testTag("guided_class_switch_tutor_btn")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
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

            Row(verticalAlignment = Alignment.CenterVertically) {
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

        // Real Progress Bar: "Sección X de Y • A de B conceptos" + Pingüi interactivo en clase
        val mascot = LocalPenguinMascotState.current
        val mascotActions = LocalPenguinMascotActions.current
        val initialMascotNonce = remember { mascot.reactionNonce }
        var lastCheckpointEval by remember { mutableStateOf(uiState.checkpointEvaluation) }
        var lastCheckpointMascotNonce by remember { mutableStateOf(mascot.reactionNonce) }
        var checkpointBubble by remember { mutableStateOf<String?>(null) }

        LaunchedEffect(uiState.checkpointEvaluation) {
            val currentEval = uiState.checkpointEvaluation
            if (currentEval != lastCheckpointEval) {
                lastCheckpointEval = currentEval
                lastCheckpointMascotNonce = mascot.reactionNonce
                checkpointBubble = when {
                    currentEval == null -> null
                    currentEval.verdict == ClassAnswerVerdict.CORRECT ->
                        PenguinPhraseBank.correctCelebratePhrases.random()
                    else ->
                        PenguinPhraseBank.wrongEncouragePhrases.random()
                }
            }
        }

        val hasFreshTapReaction = mascot.reactionNonce != initialMascotNonce &&
            mascot.reactionNonce != lastCheckpointMascotNonce &&
            (mascot.reactionMood == PenguinReactionMood.JUMPING ||
                mascot.reactionMood == PenguinReactionMood.HAPPY_PETTED ||
                mascot.reactionMood == PenguinReactionMood.TAPPED)

        val classPenguinMood = when {
            hasFreshTapReaction -> mascot.reactionMood
            uiState.checkpointEvaluation?.verdict == ClassAnswerVerdict.CORRECT ->
                PenguinReactionMood.CELEBRATING
            uiState.checkpointEvaluation != null ->
                PenguinReactionMood.SAD_GENTLE
            else -> PenguinReactionMood.FOCUSED
        }

        val classPenguinBubble = when {
            hasFreshTapReaction -> mascot.reactionMessage?.takeIf { it.isNotBlank() }
            uiState.checkpointEvaluation != null -> checkpointBubble
            else -> null
        }

        val classPenguinNonce = if (hasFreshTapReaction) {
            mascot.reactionNonce
        } else {
            uiState.checkpointEvaluation?.hashCode()?.toLong() ?: 0L
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val coveredCount = (uiState.coveredConceptIds + step.targetConceptIds).size.coerceAtMost(plan.totalConceptCount.coerceAtLeast(1))
                val progressText = if (plan.usedConceptMap && plan.totalConceptCount > 0) {
                    "Sección ${stepIndex + 1} de $totalSteps • $coveredCount de ${plan.totalConceptCount} conceptos"
                } else {
                    "Sección ${stepIndex + 1} de $totalSteps (Págs. ${step.startPage1Based}–${step.endPage1Based})"
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = progressText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).testTag("guided_class_progress_summary")
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "${((stepIndex + 1) * 100) / totalSteps}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                LinearProgressIndicator(
                    progress = { (stepIndex + 1).toFloat() / totalSteps.toFloat() },
                    modifier = Modifier.fillMaxWidth().height(6.dp)
                )
                if (!classPenguinBubble.isNullOrBlank()) {
                    Surface(
                        color = when (classPenguinMood) {
                            PenguinReactionMood.CELEBRATING -> semantics.success.copy(alpha = 0.14f)
                            PenguinReactionMood.SAD_GENTLE -> semantics.gold.copy(alpha = 0.16f)
                            PenguinReactionMood.HAPPY_PETTED -> semantics.sakuraAccent.copy(alpha = 0.16f)
                            else -> MaterialTheme.colorScheme.secondaryContainer
                        },
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.testTag("guided_class_penguin_bubble")
                    ) {
                        Text(
                            text = "${mascot.petName}: $classPenguinBubble",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            PenguinMascotCanvas(
                outfit = mascot.equippedOutfit,
                accessory = mascot.equippedAccessory,
                hat = mascot.equippedHat,
                scarf = mascot.equippedScarf,
                happinessLevel = mascot.happinessLevel,
                hungerLevel = mascot.hungerLevel,
                mood = classPenguinMood,
                reactionNonce = classPenguinNonce,
                animationsEnabled = mascot.animationsEnabled,
                size = 48.dp,
                onTap = mascotActions.onTapPenguin,
                onPet = mascotActions.onPetPenguin,
                modifier = Modifier.testTag("guided_class_penguin_canvas")
            )
        }

        GeminiTtsBar(
            service = geminiTts,
            personality = activeTutor,
            currentText = lectureReadableText,
            currentEventKey = lectureEventKey,
            isCurrentGreeting = stepIndex == 0 && uiState.interactionMode == ClassInteractionMode.NONE,
            ownerId = "guided_class"
        )

        if (!plan.usedConceptMap) {
            Surface(
                color = semantics.gold.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, semantics.gold),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth().testTag("guided_no_map_fallback_banner")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = semantics.gold, modifier = Modifier.size(16.dp))
                    Text(
                        text = plan.warningBanner
                            ?: "Modo respaldo sin mapa de conceptos (solo recuperador por ventanas de páginas).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        } else if (!plan.warningBanner.isNullOrBlank()) {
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

        if (step.isGapFillSection) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Sección adicional de cobertura: completando conceptos pendientes del mapa para asegurar 100% de cobertura.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }

        // Responsive Split: Side-by-Side on tablets, Tabbed/Balanced without clipping on phones
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            val sideBySide = maxWidth >= 720.dp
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
                        modifier = Modifier.weight(1.25f).fillMaxHeight()
                    )
                    if (isInteractiveOpen) {
                        GuidedClassInteractiveQaPanel(
                            mode = uiState.interactionMode,
                            activeTutor = activeTutor,
                            step = step,
                            voiceState = voiceState,
                            typedText = uiState.studentInputText,
                            isEvaluating = uiState.isEvaluatingInteraction,
                            isTutorSpeaking = effectiveTutorSpeaking,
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
                            checkpointIndex = activeQIdx,
                            checkpointTotal = checkpoints.size.coerceAtLeast(1),
                            currentQuestionText = activeQText,
                            hasMoreCheckpointsInSection = hasMoreCheckpoints,
                            sourceCitation = activeQCitation,
                            retryAttemptCount = uiState.currentRetryAttemptCount,
                            onSkipBlock = onSkipBlock,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    } else {
                        LecturerPanel(
                            activeTutor = activeTutor,
                            step = step,
                            openingIntroMessage = if (stepIndex == 0) uiState.openingIntroMessage else "",
                            isPaused = isPaused,
                            isSpeaking = effectiveTutorSpeaking,
                            voiceMuted = voiceMuted,
                            pendingCheckpointIndex = pendingCheckpointIdx,
                            totalCheckpoints = checkpoints.size,
                            onRepeat = onRepeat,
                            onOpenCheckpointQuestion = onOpenCheckpointQuestion,
                            onOpenStudentQuestion = onOpenStudentQuestion,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }
                }
            } else if (isInteractiveOpen) {
                // Dedicated full-height pane switcher when Q&A is active so nothing clips
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val onBoard = portraitPane == PortraitLecturePane.CHALKBOARD
                        FilledTonalButton(
                            onClick = { portraitPane = PortraitLecturePane.CHALKBOARD },
                            colors = if (onBoard) {
                                androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                androidx.compose.material3.ButtonDefaults.filledTonalButtonColors()
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) {
                            Text(
                                text = if (uiState.boardOverlay != null) "Pizarrón (aclaración)" else "Pizarrón",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        FilledTonalButton(
                            onClick = { portraitPane = PortraitLecturePane.INTERACTION },
                            colors = if (!onBoard) {
                                androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                androidx.compose.material3.ButtonDefaults.filledTonalButtonColors()
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) {
                            Text(
                                text = if (uiState.interactionMode == ClassInteractionMode.CHECKPOINT_QUESTION) {
                                    "Comprobación (${activeQIdx + 1}/${checkpoints.size.coerceAtLeast(1)})"
                                } else {
                                    "Tu pregunta"
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (portraitPane == PortraitLecturePane.CHALKBOARD) {
                        ChalkboardSurface(
                            plan = plan,
                            step = step,
                            revealedUnits = revealedUnits,
                            pageBitmap = pageBitmap,
                            isPageBitmapLoading = isPageBitmapLoading,
                            boardOverlay = uiState.boardOverlay,
                            onExpandPage = { showFullPagePreview = true },
                            modifier = Modifier.weight(1f).fillMaxWidth()
                        )
                    } else {
                        GuidedClassInteractiveQaPanel(
                            mode = uiState.interactionMode,
                            activeTutor = activeTutor,
                            step = step,
                            voiceState = voiceState,
                            typedText = uiState.studentInputText,
                            isEvaluating = uiState.isEvaluatingInteraction,
                            isTutorSpeaking = effectiveTutorSpeaking,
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
                            checkpointIndex = activeQIdx,
                            checkpointTotal = checkpoints.size.coerceAtLeast(1),
                            currentQuestionText = activeQText,
                            hasMoreCheckpointsInSection = hasMoreCheckpoints,
                            onSwitchToChalkboard = { portraitPane = PortraitLecturePane.CHALKBOARD },
                            sourceCitation = activeQCitation,
                            retryAttemptCount = uiState.currentRetryAttemptCount,
                            onSkipBlock = onSkipBlock,
                            modifier = Modifier.weight(1f).fillMaxWidth()
                        )
                    }
                }
            } else {
                // Normal Portrait Lecture Mode: generous balanced panes, both scrollable
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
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
                            .weight(1.15f)
                            .fillMaxWidth()
                    )
                    LecturerPanel(
                        activeTutor = activeTutor,
                        step = step,
                        openingIntroMessage = if (stepIndex == 0) uiState.openingIntroMessage else "",
                        isPaused = isPaused,
                        isSpeaking = effectiveTutorSpeaking,
                        voiceMuted = voiceMuted,
                        pendingCheckpointIndex = pendingCheckpointIdx,
                        totalCheckpoints = checkpoints.size,
                        onRepeat = onRepeat,
                        onOpenCheckpointQuestion = onOpenCheckpointQuestion,
                        onOpenStudentQuestion = onOpenStudentQuestion,
                        modifier = Modifier
                            .weight(0.95f)
                            .fillMaxWidth()
                    )
                }
            }
        }

        // Bottom Controls Bar — generous height, clean wrapping, zero clipped text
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
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("guided_prev_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Anterior", style = MaterialTheme.typography.labelMedium, maxLines = 2, textAlign = TextAlign.Center)
                    }

                    FilledTonalButton(
                        onClick = onTogglePause,
                        enabled = uiState.interactionMode == ClassInteractionMode.NONE,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("guided_pause_resume_button")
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
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1.05f).heightIn(min = 48.dp).testTag("guided_next_button")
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

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TextButton(
                        onClick = onRepeat,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("guided_repeat_button")
                    ) {
                        Icon(Icons.Default.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Repetir", maxLines = 1)
                    }
                    TextButton(
                        onClick = onSkipBlock,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("guided_skip_block_button")
                    ) {
                        Text("Saltar bloque", maxLines = 1)
                    }
                    FilledTonalButton(
                        onClick = onOpenStudentQuestion,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f, fill = true).heightIn(min = 48.dp).testTag("interrupt_ask_toshiro_btn")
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
    val chalkMint = Color(0xFF7BE3B5)
    val chalkCoral = Color(0xFFFFAB91)
    val scrollState = rememberScrollState()

    LaunchedEffect(boardOverlay) {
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
                    val pageLabel = if (step.startPage1Based == step.endPage1Based) {
                        "Pág. ${step.startPage1Based}/${plan.totalPages}"
                    } else {
                        "Págs. ${step.startPage1Based}–${step.endPage1Based}/${plan.totalPages}"
                    }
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
                                text = pageLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = chalkGold
                            )
                        }
                    }
                }

                // Unit 1: Title + Section Objective
                AnimatedVisibility(
                    visible = revealedUnits >= 1,
                    enter = fadeIn(spring(stiffness = Spring.StiffnessLow)) + expandVertically()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                        if (step.sectionObjective.isNotBlank()) {
                            Surface(
                                color = Color.White.copy(alpha = 0.08f),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Objetivo: ${step.sectionObjective}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = chalkMint,
                                    modifier = Modifier.padding(8.dp)
                                )
                            }
                        }
                        HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
                    }
                }

                // Unit 2..N: Concept-by-concept explanations OR fallback keyIdeas
                if (step.conceptExplanations.isNotEmpty()) {
                    step.conceptExplanations.forEachIndexed { idx, detail ->
                        AnimatedVisibility(
                            visible = revealedUnits >= (2 + idx),
                            enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) + expandVertically()
                        ) {
                            Surface(
                                color = Color.Black.copy(alpha = 0.28f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = detail.conceptName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = chalkGold,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (detail.pageCitation.isNotBlank()) {
                                            Text(
                                                text = detail.pageCitation,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = chalkMuted
                                            )
                                        }
                                    }
                                    if (detail.definition.isNotBlank()) {
                                        Text(
                                            text = detail.definition,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = chalkWhite
                                        )
                                    }
                                    if (detail.whyItMatters.isNotBlank()) {
                                        Text(
                                            text = "Por qué importa: ${detail.whyItMatters}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = chalkMint
                                        )
                                    }
                                    if (detail.relationToPrevious.isNotBlank()) {
                                        Text(
                                            text = "Relación: ${detail.relationToPrevious}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = chalkMuted
                                        )
                                    }
                                    if (detail.exactData.isNotBlank()) {
                                        Text(
                                            text = "Dato exacto: ${detail.exactData}",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = chalkGold
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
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
                }

                // Exact Figures, Rules & Formulas
                val conceptUnitCount = if (step.conceptExplanations.isNotEmpty()) {
                    step.conceptExplanations.size
                } else {
                    step.keyIdeas.size
                }
                val formulaStartUnit = 2 + conceptUnitCount
                if (step.exactFactsAndNumbers.isNotEmpty() && revealedUnits >= formulaStartUnit) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.25f),
                        border = BorderStroke(1.dp, chalkGold.copy(alpha = 0.4f)),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "DATOS Y CIFRAS EXACTAS DEL PDF",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = chalkGold
                            )
                            step.exactFactsAndNumbers.forEach { fact ->
                                Text(
                                    text = "• $fact",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = chalkWhite
                                )
                            }
                        }
                    }
                }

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
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = chalkGold,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }

                // Pedagogical Visuals + Clinical Example + Common Mistake + Mnemonic + Must Remember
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
                                            text = "Página de origen (Pág. ${step.sourcePage1Based ?: step.startPage1Based})",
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
                                                modifier = Modifier.fillMaxWidth().height(110.dp),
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
                                                    .height(170.dp)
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

                        if (step.clinicalExampleOrAnalogy.isNotBlank()) {
                            Surface(
                                color = Color.White.copy(alpha = 0.07f),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Ejemplo / Analogía: ${step.clinicalExampleOrAnalogy}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = chalkMint,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        if (step.commonMistake.isNotBlank()) {
                            Surface(
                                color = Color.Black.copy(alpha = 0.30f),
                                border = BorderStroke(1.dp, chalkCoral.copy(alpha = 0.55f)),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Error común de examen: ${step.commonMistake}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = chalkCoral,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        if (step.mnemonicRule.isNotBlank()) {
                            Surface(
                                color = Color.White.copy(alpha = 0.09f),
                                border = BorderStroke(1.dp, chalkGold.copy(alpha = 0.5f)),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Icon(Icons.Default.Lightbulb, contentDescription = null, tint = chalkGold, modifier = Modifier.size(16.dp))
                                    Text(
                                        text = "Mnemotecnia: ${step.mnemonicRule}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = chalkGold
                                    )
                                }
                            }
                        }

                        if (step.mustRemember.isNotEmpty()) {
                            Surface(
                                color = chalkGold.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, chalkGold),
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "LO QUE DEBES RECORDAR",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = chalkGold
                                    )
                                    step.mustRemember.forEach { item ->
                                        Text(
                                            text = "✓ $item",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = chalkWhite
                                        )
                                    }
                                }
                            }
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
    openingIntroMessage: String = "",
    isPaused: Boolean,
    isSpeaking: Boolean,
    voiceMuted: Boolean,
    pendingCheckpointIndex: Int?,
    totalCheckpoints: Int,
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    CharacterAvatarBadge(personality = activeTutor, size = 38.dp)
                    Column {
                        Text(
                            text = activeTutor.characterName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        val statusText = when {
                            isPaused -> "Clase en pausa"
                            else -> step.boardSummaryNote.removePrefix("Fuente:").trim().ifBlank { "Explicación guiada" }
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSpeaking) semantics.success else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(onClick = onRepeat, modifier = Modifier.minimumInteractiveComponentSize()) {
                    Icon(Icons.Default.Replay, contentDescription = "Repetir explicación")
                }
            }

            HorizontalDivider()

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (openingIntroMessage.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth().testTag("guided_opening_intro_banner")
                    ) {
                        Text(
                            text = openingIntroMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
                Text(
                    text = step.toshiroExplanation,
                    style = MaterialTheme.typography.bodyLarge
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (pendingCheckpointIndex != null) {
                    val label = if (totalCheckpoints > 1) {
                        "Comprobación (${pendingCheckpointIndex + 1}/$totalCheckpoints)"
                    } else {
                        "Responder pregunta"
                    }
                    Button(
                        onClick = onOpenCheckpointQuestion,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("open_checkpoint_btn")
                    ) {
                        Text(label, maxLines = 2, textAlign = TextAlign.Center)
                    }
                } else {
                    OutlinedButton(
                        onClick = onOpenStudentQuestion,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("panel_ask_toshiro_btn")
                    ) {
                        Text("Tengo una duda", maxLines = 2, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

@Composable
private fun PriorKnowledgePromptView(
    activeTutor: AiPersonality,
    topicName: String,
    questionText: String,
    onSelectLevel: (PriorKnowledgeLevel) -> Unit,
    onBack: () -> Unit,
    onExit: () -> Unit
) {
    val appContext = LocalContext.current
    val geminiTts = remember(appContext) { GeminiTtsService.getInstance(appContext) }
    val geminiTtsUi by geminiTts.uiState.collectAsStateWithLifecycle()
    val pkEventKey = "gc_pk_${topicName}_${activeTutor.id}_${questionText.hashCode()}"
    LaunchedEffect(pkEventKey, questionText, geminiTtsUi.autoReadEnabled) {
        if (questionText.isNotBlank() && geminiTtsUi.autoReadEnabled) {
            val cur = geminiTts.uiState.value
            if (cur.activeEventKey == pkEventKey && (cur.isGenerating || cur.isPlaying)) return@LaunchedEffect
            if (cur.completedEventKey == pkEventKey) return@LaunchedEffect
            geminiTts.speak(
                text = questionText,
                personality = activeTutor,
                eventKey = pkEventKey,
                isGreeting = true,
                ignoreAutoReadFlag = false,
                ownerId = "guided_class"
            )
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            border = BorderStroke(1.4.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth().testTag("prior_knowledge_prompt_card")
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CharacterAvatarBadge(personality = activeTutor, size = 68.dp)
                Text(
                    text = activeTutor.characterName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                if (topicName.isNotBlank()) {
                    Text(
                        text = topicName,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center
                    )
                }
                Text(
                    text = questionText,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
                GeminiTtsBar(
                    service = geminiTts,
                    personality = activeTutor,
                    currentText = questionText,
                    currentEventKey = pkEventKey,
                    isCurrentGreeting = true,
                    ownerId = "guided_class"
                )
                Text(
                    text = "Tu respuesta se guarda solo para esta clase y ajusta la profundidad y cantidad de preguntas.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                PriorKnowledgeLevel.entries.forEach { level ->
                    val tag = "prior_knowledge_${level.id}_btn"
                    if (level == PriorKnowledgeLevel.SKIMMED) {
                        FilledTonalButton(
                            onClick = { onSelectLevel(level) },
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag(tag)
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(level.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(level.shortBadge, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    } else if (level == PriorKnowledgeLevel.ALREADY_STUDIED) {
                        Button(
                            onClick = { onSelectLevel(level) },
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag(tag)
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(level.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(level.shortBadge, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    } else {
                        OutlinedButton(
                            onClick = { onSelectLevel(level) },
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag(tag)
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(level.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(level.shortBadge, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(onClick = onBack, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Text("Volver")
                    }
                    TextButton(onClick = onExit, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Text("Salir")
                    }
                }
            }
        }
    }
}

@Composable
private fun GuidedClassClosingView(
    plan: GuidedClassPlan,
    uiState: GuidedClassUiState,
    voiceState: GuidedClassVoiceState,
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
    onFinishClosing: () -> Unit,
    onExit: () -> Unit
) {
    val activeTutor = uiState.activeTutor
    val currentStep = uiState.currentStep ?: plan.steps.lastOrNull()
    val finalQ = uiState.activeFinalQuestion
    val totalFinal = uiState.finalQuestions.size.coerceAtLeast(1)
    val appContext = LocalContext.current
    val geminiTts = remember(appContext) { GeminiTtsService.getInstance(appContext) }
    val geminiTtsUi by geminiTts.uiState.collectAsStateWithLifecycle()

    val closingReadableText = remember(
        uiState.isLoadingFinalClosing,
        uiState.checkpointEvaluation,
        uiState.finalQuestionIndex,
        finalQ?.question,
        uiState.closingIntroMessage,
        uiState.closingSummaryPoints
    ) {
        when {
            uiState.isLoadingFinalClosing -> ""
            uiState.checkpointEvaluation != null -> {
                val ev = uiState.checkpointEvaluation
                buildString {
                    when (ev.verdict) {
                        ClassAnswerVerdict.CORRECT -> append("Correcto. ")
                        ClassAnswerVerdict.PARTIAL -> append("Casi completo. ")
                        ClassAnswerVerdict.INCORRECT -> append("Necesitamos corregir esto. ")
                    }
                    if (ev.spokenFeedback.isNotBlank()) append(ev.spokenFeedback).append(" ")
                    if (ev.boardCorrectionSummary.isNotBlank()) append(ev.boardCorrectionSummary).append(" ")
                    if (ev.revealedAnswerText.isNotBlank()) append("Respuesta correcta: ").append(ev.revealedAnswerText)
                }
            }
            finalQ != null && uiState.finalQuestionIndex > 0 -> finalQ.question
            else -> buildString {
                if (uiState.closingIntroMessage.isNotBlank()) append(uiState.closingIntroMessage).append(" ")
                if (uiState.closingSummaryPoints.isNotEmpty()) {
                    append("Resumen clave. ")
                    append(uiState.closingSummaryPoints.joinToString(". ")).append(". ")
                }
                if (finalQ != null) append("Pregunta final: ").append(finalQ.question)
            }
        }
    }
    val closingEventKey = remember(
        uiState.isLoadingFinalClosing,
        activeTutor.id,
        uiState.finalQuestionIndex,
        uiState.checkpointEvaluation?.verdict,
        uiState.checkpointEvaluation?.spokenFeedback
    ) {
        when {
            uiState.isLoadingFinalClosing -> ""
            uiState.checkpointEvaluation != null -> {
                val ev = uiState.checkpointEvaluation
                "gc_close_fb_${uiState.finalQuestionIndex}_${ev.verdict}_${ev.spokenFeedback.hashCode()}"
            }
            else -> "gc_close_q_${uiState.finalQuestionIndex}_${activeTutor.id}"
        }
    }
    LaunchedEffect(closingEventKey, closingReadableText, voiceState.isListening, uiState.isLoadingFinalClosing, geminiTtsUi.autoReadEnabled) {
        if (voiceState.isListening || uiState.isLoadingFinalClosing) {
            geminiTts.stopIfOwner("guided_class")
        } else if (closingReadableText.isNotBlank() && closingEventKey.isNotEmpty()) {
            if (!geminiTtsUi.autoReadEnabled) return@LaunchedEffect
            val cur = geminiTts.uiState.value
            if (cur.activeEventKey == closingEventKey && (cur.isGenerating || cur.isPlaying)) return@LaunchedEffect
            if (cur.completedEventKey == closingEventKey) return@LaunchedEffect
            geminiTts.speak(
                text = closingReadableText,
                personality = activeTutor,
                eventKey = closingEventKey,
                ignoreAutoReadFlag = false,
                ownerId = "guided_class"
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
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
                CharacterAvatarBadge(personality = activeTutor, size = 40.dp)
                Column {
                    Text(
                        text = "Cierre de la clase",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${activeTutor.characterName} • ${plan.pdfTitle}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            OutlinedButton(onClick = onExit, modifier = Modifier.minimumInteractiveComponentSize()) {
                Text("Salir")
            }
        }

        if (!uiState.isLoadingFinalClosing && closingReadableText.isNotBlank()) {
            GeminiTtsBar(
                service = geminiTts,
                personality = activeTutor,
                currentText = closingReadableText,
                currentEventKey = closingEventKey,
                ownerId = "guided_class"
            )
        }

        if (uiState.isLoadingFinalClosing) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator()
                    Text(
                        text = "Preparando resumen de cierre y 3 preguntas finales...",
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center
                    )
                }
            }
            return@Column
        }

        if (uiState.closingIntroMessage.isNotBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = uiState.closingIntroMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        if (uiState.closingSummaryPoints.isNotEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth().testTag("guided_closing_summary_card")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Resumen clave (${uiState.closingSummaryPoints.size} puntos)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    uiState.closingSummaryPoints.forEachIndexed { idx, point ->
                        Text(
                            text = "${idx + 1}. $point",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        if (finalQ != null && currentStep != null) {
            GuidedClassInteractiveQaPanel(
                mode = ClassInteractionMode.CHECKPOINT_QUESTION,
                activeTutor = activeTutor,
                step = currentStep,
                voiceState = voiceState,
                typedText = uiState.studentInputText,
                isEvaluating = uiState.isEvaluatingInteraction,
                isTutorSpeaking = false,
                checkpointEvaluation = uiState.checkpointEvaluation,
                studentQuestionReply = null,
                fishRewardNotice = uiState.fishRewardNotice,
                onTypedTextChange = onTypedTextChange,
                onSubmitTyped = onSubmitTyped,
                onStartVoiceListening = onStartVoiceListening,
                onStopVoiceListening = onStopVoiceListening,
                onRepeatVoiceListening = onRepeatVoiceListening,
                onUpdateCapturedTranscript = onUpdateCapturedTranscript,
                onConfirmVoiceTranscript = onConfirmVoiceTranscript,
                onClearVoiceTranscript = onClearVoiceTranscript,
                onMicPermissionDenied = onMicPermissionDenied,
                onRetryCheckpoint = onRetryCheckpoint,
                onContinueAfterCheckpoint = onContinueAfterCheckpoint,
                onResumeAfterStudentQuestion = {},
                onAskAnotherDoubt = {},
                checkpointIndex = uiState.finalQuestionIndex,
                checkpointTotal = totalFinal,
                currentQuestionText = finalQ.question,
                hasMoreCheckpointsInSection = uiState.hasMoreFinalQuestions,
                sourceCitation = finalQ.sourceCitation.ifBlank { "${plan.pdfTitle} • Págs. 1–${plan.totalPages}" },
                retryAttemptCount = uiState.currentRetryAttemptCount,
                isFinalClosingQuestion = true,
                onSkipBlock = onFinishClosing,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            Button(
                onClick = onFinishClosing,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                Text("Ver reporte final")
            }
        }
    }
}

@Composable
private fun GuidedClassCompletedView(
    plan: GuidedClassPlan,
    coverageReport: GuidedClassCoverageReport?,
    activeTutor: AiPersonality,
    farewellMessage: String = "",
    closingSummaryPoints: List<String> = emptyList(),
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
                if (farewellMessage.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = farewellMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
                Text(
                    text = "Recorriste los ${plan.steps.size} bloques de \"${plan.pdfTitle}\" (${plan.topicName}).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                if (closingSummaryPoints.isNotEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Puntos clave de cierre",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            closingSummaryPoints.forEachIndexed { idx, pt ->
                                Text(
                                    text = "${idx + 1}. $pt",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                if (coverageReport != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth().testTag("guided_coverage_report_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "REPORTE DE COBERTURA",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (coverageReport.usedConceptMap && coverageReport.totalConcepts > 0) {
                                Text(
                                    text = "${coverageReport.coveredInClassCount} de ${coverageReport.totalConcepts} conceptos vistos (${coverageReport.coveragePercent}%)",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                LinearProgressIndicator(
                                    progress = { coverageReport.coveragePercent / 100f },
                                    modifier = Modifier.fillMaxWidth().height(6.dp)
                                )
                                Text(
                                    text = "Dominio actual en tus respuestas: ${coverageReport.masteredByUserCount} dominados • " +
                                        "${coverageReport.seenByUserCount} vistos • ${coverageReport.weakByUserCount} débiles • ${coverageReport.unseenByUserCount} sin responder",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Text(
                                    text = "Secciones completadas: ${plan.steps.size} (${plan.totalPages} págs. en modo respaldo sin mapa)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            if (coverageReport.missingConceptNames.isNotEmpty()) {
                                Text(
                                    text = "Pendientes de repaso: ${coverageReport.missingConceptNames.take(5).joinToString(", ")}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            HorizontalDivider()
                            Text(
                                text = "Resumen general del tema",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = coverageReport.generalTopicSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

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
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Text("Repasar")
                    }
                    OutlinedButton(
                        onClick = onChooseAnotherClass,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Text("Otra clase")
                    }
                }

                TextButton(onClick = onExit, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Volver al Dojo")
                }
            }
        }
    }
}
