package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.ai.LiveOralExamUiState
import com.example.data.local.StudyQuestionEntity
import com.example.data.local.TopicEntity
import com.example.data.local.UserStudyPreferences
import com.example.model.AiPersonality
import com.example.model.FlashcardRating
import com.example.model.InteractiveVisualGuide
import com.example.model.PenguinReactionMood
import com.example.model.SmartReviewReminderSettings
import com.example.model.SpacedRepetitionPlanner
import com.example.model.StudyMode
import com.example.model.TopicSmartReviewSummary
import com.example.model.TutorExplanationTemplates
import com.example.model.TtsVoiceProfile
import com.example.ui.StudySessionUiState
import com.example.ui.components.CharacterAvatarBadge
import com.example.ui.components.ConnectivityStatusPill
import com.example.ui.components.LocalPenguinMascotActions
import com.example.ui.components.LocalPenguinMascotState
import com.example.ui.components.PenguinCompanionReactionBanner
import com.example.ui.components.PenguinFishPill
import com.example.ui.components.PenguinMascotCanvas
import com.example.ui.components.SeigaihaWaveDivider
import com.example.ui.parseOptionsJson
import com.example.ui.theme.LocalSenseiSemanticColors
import com.example.ui.theme.PlusJakartaFontFamily
import com.example.voice.gemini.GeminiTtsBar
import com.example.voice.gemini.GeminiTtsService
import com.example.voice.gemini.StopGeminiTtsOnDispose
import kotlin.math.roundToInt

@Composable
fun StudySessionScreen(
    studyState: StudySessionUiState,
    liveOralState: LiveOralExamUiState,
    preferences: UserStudyPreferences,
    topics: List<TopicEntity>,
    isOnline: Boolean,
    onUpdateAnswer: (String) -> Unit,
    onSelectMcOption: (Int, String) -> Unit,
    onEvaluateAnswer: () -> Unit,
    onUpdateFollowUp: (String) -> Unit,
    onSubmitFollowUp: () -> Unit,
    onSkipMiniChallenge: () -> Unit = {},
    onFlipFlashcard: () -> Unit,
    onRateFlashcard: (FlashcardRating) -> Unit,
    onRateNotebookFlashcard: (FlashcardRating) -> Unit = {},
    onGenerateMoreFlashcards: () -> Unit = {},
    onOpenPdfAtPage: (Long?, Int?, Long?) -> Unit = { _, _, _ -> },
    onFinishSessionEarly: () -> Unit = {},
    onNextQuestion: () -> Unit,
    onToggleMultimedia: () -> Unit,
    onRequestAiDiagramImage: () -> Unit,
    onToggleVideoPlay: () -> Unit,
    onAnswerVideoCheckpoint: (Int) -> Unit,
    onSelectVideoStep: (Int) -> Unit,
    onSelectVoiceProfile: (TtsVoiceProfile) -> Unit,
    onStartLiveOral: () -> Unit,
    onStopLiveOral: () -> Unit,
    onToggleLiveMicMute: () -> Unit,
    onSendLiveNudge: (String) -> Unit,
    onRecordLiveOralTurn: (Boolean) -> Unit,
    onFinishLiveOralExam: () -> Unit,
    onSelectTutorPersonality: (AiPersonality) -> Unit,
    onUpdateChatInput: (String) -> Unit,
    onSendChatMessage: (String?) -> Unit,
    onClearTutorChat: () -> Unit,
    onAskTutorAboutCurrentQuestion: () -> Unit,
    onOpenPersonalitySheet: () -> Unit,
    onOpenConnectivityDialog: () -> Unit,
    onRetryFailedTopics: (Set<Long>) -> Unit,
    onExitSession: () -> Unit,
    smartReviewSummaries: List<TopicSmartReviewSummary> = emptyList(),
    smartReviewReminderSettings: SmartReviewReminderSettings = SmartReviewReminderSettings(),
    onStartSmartReviewAll: () -> Unit = {},
    onStartSmartReviewTopic: (Long) -> Unit = {},
    onReturnToSmartReviewHub: () -> Unit = {},
    onSetTopicExamDate: (Long, Long?) -> Unit = { _, _ -> },
    onUpdateSmartReviewReminder: (SmartReviewReminderSettings) -> Unit = {},
    onGradeSmartReviewOpenItem: (Boolean) -> Unit = {},
    onReportBadQuestion: () -> Unit = {},
    onRetryChatMessage: (String, String) -> Unit = { _, _ -> },
    onRecordCamilaTimedScore: (Int, Int) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val isSmartReviewSession = studyState.mode == StudyMode.SMART_REVIEW && studyState.questions.isNotEmpty()
    BackHandler(enabled = studyState.isActive) {
        if (isSmartReviewSession) {
            onReturnToSmartReviewHub()
        } else {
            onExitSession()
        }
    }

    if (!studyState.isActive) {
        EmptyStudyLaunchState(
            topics = topics,
            onBackToDojo = onExitSession,
            modifier = modifier
        )
        return
    }

    val summary = studyState.completedSessionSummary
    if (summary != null) {
        SessionCompletedSummaryView(
            scorePercent = summary.scorePercent,
            correctCount = summary.correctCount,
            totalQuestions = summary.totalQuestions,
            lessonGradeOutOf10 = studyState.lessonGradeOutOf10,
            lessonFishEarned = studyState.lessonFishEarned,
            failedTopicsSummary = summary.failedTopicsSummary,
            failedTopicIds = studyState.failedTopicIdsInSession,
            personality = preferences.personality,
            onRetryFailedTopics = onRetryFailedTopics,
            onExitSession = onExitSession,
            modifier = modifier
        )
        return
    }

    if (studyState.mode == StudyMode.SMART_REVIEW && studyState.questions.isEmpty()) {
        SmartReviewScreen(
            summaries = smartReviewSummaries,
            reminderSettings = smartReviewReminderSettings,
            onStartAllUrgentSession = onStartSmartReviewAll,
            onStartTopicSession = onStartSmartReviewTopic,
            onSetTopicExamDate = onSetTopicExamDate,
            onUpdateReminderSettings = onUpdateSmartReviewReminder,
            onBack = onExitSession,
            modifier = modifier
        )
        return
    }

    if (studyState.mode == StudyMode.FLASHCARDS) {
        NotebookFlashcardSessionView(
            studyState = studyState,
            topics = topics,
            isOnline = isOnline,
            onFlip = onFlipFlashcard,
            onRate = onRateNotebookFlashcard,
            onOpenInPdf = onOpenPdfAtPage,
            onGenerateMore = onGenerateMoreFlashcards,
            onOpenConnectivityDialog = onOpenConnectivityDialog,
            onExitSession = onExitSession,
            personality = preferences.personality,
            modifier = modifier
        )
        return
    }

    if (studyState.mode == StudyMode.TUTOR_CHAT) {
        TutorChatPanel(
            studyState = studyState,
            preferences = preferences,
            isOnline = isOnline,
            onSelectTutor = onSelectTutorPersonality,
            onUpdateChatInput = onUpdateChatInput,
            onSendChatMessage = onSendChatMessage,
            onRetryChatMessage = onRetryChatMessage,
            onClearChat = onClearTutorChat,
            onOpenPdfAtPage = onOpenPdfAtPage,
            onOpenPersonalitySheet = onOpenPersonalitySheet,
            onOpenConnectivityDialog = onOpenConnectivityDialog,
            onExitSession = onExitSession,
            modifier = modifier
        )
        return
    }

    if (studyState.mode == StudyMode.LIVE_ORAL_EXAM) {
        LiveOralExamPanel(
            liveState = liveOralState,
            preferences = preferences,
            isOnline = isOnline,
            onSelectVoiceProfile = onSelectVoiceProfile,
            onStartLiveConnection = onStartLiveOral,
            onStopLiveConnection = onStopLiveOral,
            onToggleMicMute = onToggleLiveMicMute,
            onSendNudge = onSendLiveNudge,
            onRecordOralTurn = onRecordLiveOralTurn,
            onFinishOralExam = onFinishLiveOralExam,
            onOpenConnectivityDialog = onOpenConnectivityDialog,
            onExitSession = onExitSession,
            modifier = modifier
        )
        return
    }

    if (studyState.mode == StudyMode.INFINITE_EXAM && studyState.isGeneratingBatch) {
        Box(
            modifier = modifier.fillMaxSize().padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator()
                    Text(
                        text = "Preparando Lote ${studyState.batchNumber + if (studyState.questions.isEmpty()) 0 else 1} del Examen Infinito",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = studyState.batchStatusNotice.ifBlank { "Generando 25+ preguntas variadas verificadas en tu PDF..." },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        return
    }

    val question = studyState.questions.getOrNull(studyState.currentIndex) ?: run {
        if (studyState.mode == StudyMode.INFINITE_EXAM) {
            EmptyStudyLaunchState(topics = topics, onBackToDojo = onExitSession, modifier = modifier)
        }
        return
    }
    val options = remember(question.id, question.optionsJson) { parseOptionsJson(question.optionsJson) }
    val topicName = topics.firstOrNull { it.id == question.topicId }?.name ?: "Tema"

    val appContext = LocalContext.current
    val geminiTts = remember(appContext) { GeminiTtsService.getInstance(appContext) }
    val geminiTtsUi by geminiTts.uiState.collectAsStateWithLifecycle()
    val sessionOwnerId = "study_${studyState.mode.name}"
    val supportsSessionReader = studyState.mode == StudyMode.INFINITE_EXAM ||
        studyState.mode == StudyMode.SMART_REVIEW ||
        studyState.mode == StudyMode.EXAM_SIMULATION ||
        studyState.mode == StudyMode.ACTIVE_STUDY
    if (supportsSessionReader) {
        StopGeminiTtsOnDispose(ownerId = sessionOwnerId)
    }
    val sessionReadableText = remember(
        studyState.mode,
        question.id,
        question.questionText,
        question.questionType,
        question.correctAnswer,
        studyState.flashcardFlipped,
        studyState.feedback
    ) {
        when {
            studyState.mode == StudyMode.EXAM_SIMULATION -> {
                question.questionText
            }
            studyState.mode == StudyMode.SMART_REVIEW && question.questionType == "OPEN" && studyState.flashcardFlipped -> {
                "Respuesta esperada: ${question.correctAnswer}"
            }
            supportsSessionReader && studyState.feedback != null -> {
                val fb = studyState.feedback
                buildString {
                    when {
                        fb.isCorrect -> append("Correcto, ${fb.scorePercent} por ciento. ")
                        fb.isPartial -> append("Incompleto, ${fb.scorePercent} por ciento. ")
                        else -> append("Incorrecto, ${fb.scorePercent} por ciento. ")
                    }
                    if (fb.senseiComment.isNotBlank()) append(fb.senseiComment).append(" ")
                    if (fb.whatIsWrong.isNotBlank()) append(fb.whatIsWrong).append(" ")
                    if (fb.whyIsWrong.isNotBlank()) append(fb.whyIsWrong).append(" ")
                    if (fb.howToFix.isNotBlank()) append("Formulación correcta: ").append(fb.howToFix)
                }
            }
            supportsSessionReader -> {
                question.questionText
            }
            else -> null
        }
    }
    val sessionEventKey = remember(
        studyState.mode,
        question.id,
        studyState.flashcardFlipped,
        studyState.feedback?.scorePercent,
        studyState.feedback?.howToFix
    ) {
        when {
            studyState.mode == StudyMode.EXAM_SIMULATION -> {
                "sim_q_${question.id}"
            }
            studyState.mode == StudyMode.SMART_REVIEW && question.questionType == "OPEN" && studyState.flashcardFlipped -> {
                "sr_open_${question.id}_revealed"
            }
            supportsSessionReader && studyState.feedback != null -> {
                "q_${studyState.mode.name}_fb_${question.id}_${studyState.feedback.scorePercent}"
            }
            supportsSessionReader -> {
                "q_${studyState.mode.name}_q_${question.id}"
            }
            else -> ""
        }
    }
    LaunchedEffect(studyState.mode, question.id, sessionEventKey, sessionReadableText, geminiTtsUi.autoReadEnabled) {
        if (supportsSessionReader && !sessionReadableText.isNullOrBlank() && sessionEventKey.isNotEmpty()) {
            if (!geminiTtsUi.autoReadEnabled) return@LaunchedEffect
            val cur = geminiTts.uiState.value
            if (cur.activeEventKey == sessionEventKey && (cur.isGenerating || cur.isPlaying)) return@LaunchedEffect
            if (cur.completedEventKey == sessionEventKey) return@LaunchedEffect
            geminiTts.speak(
                text = sessionReadableText,
                personality = preferences.personality,
                eventKey = sessionEventKey,
                ignoreAutoReadFlag = false,
                ownerId = sessionOwnerId
            )
        } else if (supportsSessionReader) {
            geminiTts.stopIfOwner(sessionOwnerId)
        }
    }

    val semantics = LocalSenseiSemanticColors.current
    var sessionMenuExpanded by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 44.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Compact Top Session Header: Back | Topic + Progress | Tutor | Menu (⋮)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(
                        onClick = { if (isSmartReviewSession) onReturnToSmartReviewHub() else onExitSession() },
                        modifier = Modifier.testTag("study_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = if (isSmartReviewSession) "Volver a Repasos" else "Salir"
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Text(
                            text = topicName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = when (studyState.mode) {
                                    StudyMode.INFINITE_EXAM -> "Infinito L${studyState.batchNumber} • ${studyState.currentIndex + 1}/${studyState.questions.size}"
                                    else -> "${studyState.currentIndex + 1} / ${studyState.questions.size}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1
                            )
                            Text(
                                text = "•",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = preferences.personality.characterName.substringAfter(" ").ifBlank { preferences.personality.characterName },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(
                        onClick = onOpenPersonalitySheet,
                        modifier = Modifier.testTag("study_tutor_button")
                    ) {
                        CharacterAvatarBadge(personality = preferences.personality, size = 28.dp)
                    }
                    Box {
                        IconButton(
                            onClick = { sessionMenuExpanded = true },
                            modifier = Modifier.testTag("study_session_menu_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "Más acciones de la sesión",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        DropdownMenu(
                            expanded = sessionMenuExpanded,
                            onDismissRequest = { sessionMenuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(if (studyState.multimediaOpen) "Ocultar esquema / video" else "Esquema / video") },
                                leadingIcon = { Icon(Icons.Default.OndemandVideo, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    sessionMenuExpanded = false
                                    onToggleMultimedia()
                                },
                                modifier = Modifier.testTag("toggle_multimedia_button")
                            )
                            if (question.sourcePage != null && question.sourcePage > 0) {
                                DropdownMenuItem(
                                    text = { Text("Ver en el PDF (Pág. ${question.sourcePage})") },
                                    leadingIcon = { Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                    onClick = {
                                        sessionMenuExpanded = false
                                        onOpenPdfAtPage(question.pdfId, question.sourcePage, question.topicId)
                                    }
                                )
                            }
                            if (studyState.mode == StudyMode.ACTIVE_STUDY || studyState.mode == StudyMode.EXAM_SIMULATION) {
                                DropdownMenuItem(
                                    text = { Text("Reportar pregunta mala") },
                                    leadingIcon = { Icon(Icons.Default.Flag, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                    onClick = {
                                        sessionMenuExpanded = false
                                        onReportBadQuestion()
                                    },
                                    modifier = Modifier.testTag("report_bad_question_button")
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Cambiar tutor") },
                                leadingIcon = { CharacterAvatarBadge(personality = preferences.personality, size = 20.dp) },
                                onClick = {
                                    sessionMenuExpanded = false
                                    onOpenPersonalitySheet()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(if (isOnline) "Conexión: en línea" else "Conexión: sin red") },
                                leadingIcon = { Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    sessionMenuExpanded = false
                                    onOpenConnectivityDialog()
                                }
                            )
                            if (studyState.mode == StudyMode.INFINITE_EXAM) {
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("Terminar examen") },
                                    leadingIcon = { Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                    onClick = {
                                        sessionMenuExpanded = false
                                        onFinishSessionEarly()
                                    }
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LinearProgressIndicator(
                        progress = { ((studyState.currentIndex + 1).toFloat() / studyState.questions.size.coerceAtLeast(1)) },
                        modifier = Modifier
                            .weight(1f)
                            .height(5.dp)
                    )
                    PenguinFishPill()
                }
                if (studyState.mode == StudyMode.INFINITE_EXAM && studyState.batchStatusNotice.isNotBlank()) {
                    Text(
                        text = studyState.batchStatusNotice,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (supportsSessionReader) {
                    GeminiTtsBar(
                        service = geminiTts,
                        personality = preferences.personality,
                        currentText = sessionReadableText,
                        currentEventKey = sessionEventKey,
                        ownerId = sessionOwnerId
                    )
                }
                if (preferences.personality == AiPersonality.COMPETITIVE_COACH &&
                    (studyState.mode == StudyMode.ACTIVE_STUDY ||
                        studyState.mode == StudyMode.SMART_REVIEW ||
                        studyState.mode == StudyMode.INFINITE_EXAM)
                ) {
                    CamilaTimedChallengeCard(
                        sessionKey = studyState.attemptId,
                        examAnswersCorrect = studyState.examAnswersCorrect,
                        recordsByDuration = preferences.camilaTimedRecords,
                        onRecordScore = onRecordCamilaTimedScore
                    )
                }
            }
        }

        if (studyState.preReviewReminder.isNotBlank() && studyState.feedback == null) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth().testTag("pre_review_error_reminder_card"),
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Error previo pendiente",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Text(
                            text = studyState.preReviewReminder,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }
        }

        // Question Card (Hero focus)
        item {
            Card(
                modifier = Modifier.fillMaxWidth().testTag("question_card"),
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                            shape = MaterialTheme.shapes.small
                        ) {
                            Text(
                                text = TutorExplanationTemplates.questionTypeLabel(question.questionType),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        val srcLabel = buildString {
                            if (question.sourceDocumentTitle.isNotBlank()) {
                                append(question.sourceDocumentTitle)
                                if (question.sourcePage != null && question.sourcePage > 0) {
                                    append(" • Pág. ${question.sourcePage}")
                                }
                            } else if (question.sourcePage != null && question.sourcePage > 0) {
                                append("Pág. ${question.sourcePage}")
                            } else {
                                append(question.sourceHint.ifBlank { question.keyConcept })
                            }
                        }
                        if (srcLabel.isNotBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.weight(1f, fill = false)
                            ) {
                                Text(
                                    text = srcLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        if (question.errorCount > 0) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
                                shape = MaterialTheme.shapes.small
                            ) {
                                Text(
                                    text = "${question.errorCount} fallos",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    Text(
                        text = question.questionText,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Embedded Multimedia Studio inside the same screen!
        item {
            AnimatedVisibility(visible = studyState.multimediaOpen) {
                MultimediaStudioPanel(
                    studyState = studyState,
                    onRequestAiDiagramImage = onRequestAiDiagramImage,
                    onToggleVideoPlay = onToggleVideoPlay,
                    onAnswerVideoCheckpoint = onAnswerVideoCheckpoint,
                    onSelectVideoStep = onSelectVideoStep
                )
            }
        }

        // Mode-specific Interaction Area
        if (studyState.mode == StudyMode.FLASHCARDS) {
            item {
                FlashcardInteractionCard(
                    question = question,
                    topicName = topicName,
                    retryCountInSession = studyState.flashcardRetryCounts[question.id] ?: 0,
                    flipped = studyState.flashcardFlipped,
                    onFlip = onFlipFlashcard,
                    onRate = onRateFlashcard
                )
            }
            item {
                val mascot = LocalPenguinMascotState.current
                PenguinCompanionReactionBanner(
                    visible = mascot.reactionMood == PenguinReactionMood.CELEBRATING ||
                        mascot.reactionMood == PenguinReactionMood.ENCOURAGING ||
                        mascot.reactionMood == PenguinReactionMood.TAPPED
                )
            }
        } else {
            // Active Study OR Exam Simulation
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if ((question.questionType == "MULTIPLE_CHOICE" || question.questionType == "CLINICAL_CASE") && options.isNotEmpty()) {
                            Text(
                                if (question.questionType == "CLINICAL_CASE") "Elige la opción correcta:" else "Selecciona una opción:",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            options.forEachIndexed { idx, opt ->
                                val selected = studyState.selectedOptionIndex == idx
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = studyState.feedback == null && !studyState.isEvaluating) {
                                            onSelectMcOption(idx, opt)
                                        },
                                    shape = MaterialTheme.shapes.small,
                                    color = if (selected) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceVariant,
                                    border = if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        RadioButton(
                                            selected = selected,
                                            onClick = if (studyState.feedback == null) {
                                                { onSelectMcOption(idx, opt) }
                                            } else null
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(opt, style = MaterialTheme.typography.bodyLarge)
                                    }
                                }
                            }
                        } else if (question.questionType == "TRUE_FALSE") {
                            Text("Elige si la afirmación es verdadera o falsa:", style = MaterialTheme.typography.titleMedium)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                listOf("Verdadero", "Falso").forEachIndexed { idx, label ->
                                    val selected = studyState.selectedOptionIndex == idx
                                    Surface(
                                        onClick = {
                                            if (studyState.feedback == null && !studyState.isEvaluating) {
                                                onSelectMcOption(idx, label)
                                            }
                                        },
                                        shape = MaterialTheme.shapes.medium,
                                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                                        modifier = Modifier.weight(1f).testTag("tf_option_$label")
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(vertical = 16.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }
                            }
                        } else if (question.questionType == "FILL_BLANK") {
                            OutlinedTextField(
                                value = studyState.userAnswer,
                                onValueChange = onUpdateAnswer,
                                label = { Text("Completa el espacio en blanco") },
                                placeholder = { Text("Escribe la palabra o frase exacta...") },
                                singleLine = true,
                                enabled = studyState.feedback == null && !studyState.isEvaluating,
                                modifier = Modifier.fillMaxWidth().testTag("fill_blank_input")
                            )
                        } else if (studyState.mode == StudyMode.SMART_REVIEW && question.questionType == "OPEN") {
                            if (!studyState.flashcardFlipped) {
                                Text(
                                    text = "Recuerda la respuesta mentalmente y luego verifícala.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Button(
                                    onClick = onFlipFlashcard,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("smart_review_reveal_answer_button")
                                ) {
                                    Icon(Icons.Default.Flip, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Ver respuesta")
                                }
                            } else {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "Respuesta esperada:",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.78f)
                                        )
                                        Text(
                                            text = question.correctAnswer,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                        if (question.sourcePage != null && question.sourcePage > 0) {
                                            OutlinedButton(
                                                onClick = { onOpenPdfAtPage(question.pdfId, question.sourcePage, question.topicId) }
                                            ) {
                                                Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("Ver en PDF (pág. ${question.sourcePage})")
                                            }
                                        }
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { onGradeSmartReviewOpenItem(false) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("smart_review_grade_wrong_button")
                                    ) {
                                        Text("Fallé (1d)")
                                    }
                                    Button(
                                        onClick = { onGradeSmartReviewOpenItem(true) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("smart_review_grade_correct_button")
                                    ) {
                                        Text("La acerté")
                                    }
                                }
                            }
                        } else {
                            OutlinedTextField(
                                value = studyState.userAnswer,
                                onValueChange = onUpdateAnswer,
                                label = { Text("Tu respuesta (sin pistas)") },
                                placeholder = { Text("Explica el concepto con precisión...") },
                                minLines = 3,
                                maxLines = 7,
                                enabled = studyState.feedback == null && !studyState.isEvaluating,
                                modifier = Modifier.fillMaxWidth().testTag("answer_input_field")
                            )
                        }

                        if (studyState.feedback == null && !(studyState.mode == StudyMode.SMART_REVIEW && question.questionType == "OPEN")) {
                            val evaluateUsesAi = isOnline && (studyState.mode == StudyMode.ACTIVE_STUDY || studyState.mode == StudyMode.EXAM_SIMULATION)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Button(
                                    onClick = onEvaluateAnswer,
                                    enabled = !studyState.isEvaluating,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("evaluate_answer_button")
                                ) {
                                    if (studyState.isEvaluating) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text("Evaluando...")
                                    } else {
                                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Evaluar respuesta")
                                    }
                                }
                                if (evaluateUsesAi) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.padding(horizontal = 2.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.AutoAwesome,
                                            contentDescription = null,
                                            tint = semantics.gold,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = "Usa IA · puede consumir cuota",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (studyState.feedback == null) {
                item {
                    val mascot = LocalPenguinMascotState.current
                    PenguinCompanionReactionBanner(
                        visible = true,
                        overrideMood = if (mascot.reactionMood == PenguinReactionMood.HAPPY_PETTED ||
                            mascot.reactionMood == PenguinReactionMood.JUMPING ||
                            mascot.reactionMood == PenguinReactionMood.TAPPED
                        ) {
                            mascot.reactionMood
                        } else {
                            PenguinReactionMood.FOCUSED
                        },
                        defaultMessage = if (studyState.mode == StudyMode.EXAM_SIMULATION) {
                            "Concentrado en tu simulacro. ¡Tú puedes!"
                        } else {
                            "Modo enfoque activo. Lee con calma."
                        }
                    )
                }
            }

            // Structured (a / b / c) Feedback + Follow-up Challenge + Pingüi companion reaction
            studyState.feedback?.let { fb ->
                item {
                    PenguinCompanionReactionBanner(visible = true)
                }
                item {
                    StructuredFeedbackCard(
                        feedback = fb,
                        personality = preferences.personality,
                        questionId = question.id,
                        followUpAnswer = studyState.followUpAnswer,
                        followUpCheckedMessage = studyState.followUpCheckedMessage,
                        miniChallengeSkipped = studyState.miniChallengeSkipped,
                        showSkipMiniChallenge = studyState.mode == StudyMode.INFINITE_EXAM,
                        isInfiniteExam = studyState.mode == StudyMode.INFINITE_EXAM,
                        showAnchoredQuote = (studyState.mode == StudyMode.ACTIVE_STUDY || studyState.mode == StudyMode.EXAM_SIMULATION),
                        sourceDocumentTitle = question.sourceDocumentTitle,
                        sourceExcerpt = question.sourceExcerpt,
                        sourcePage = question.sourcePage,
                        onOpenInPdf = { onOpenPdfAtPage(question.pdfId, question.sourcePage, question.topicId) },
                        onReportBadQuestion = onReportBadQuestion,
                        onUpdateFollowUp = onUpdateFollowUp,
                        onSubmitFollowUp = onSubmitFollowUp,
                        onSkipMiniChallenge = onSkipMiniChallenge,
                        onNextQuestion = onNextQuestion,
                        onAskInChat = onAskTutorAboutCurrentQuestion,
                        isLastQuestion = studyState.mode != StudyMode.INFINITE_EXAM && studyState.currentIndex >= studyState.questions.size - 1
                    )
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun FlashcardInteractionCard(
    question: StudyQuestionEntity,
    topicName: String,
    retryCountInSession: Int,
    flipped: Boolean,
    onFlip: () -> Unit,
    onRate: (FlashcardRating) -> Unit
) {
    val semantics = LocalSenseiSemanticColors.current
    val statusBadge = when {
        retryCountInSession > 0 -> "Refuerzo en curso (reintento #$retryCountInSession)"
        question.lastResult == "WRONG" -> "Fallada anteriormente • Prioridad alta"
        question.lastResult == "PARTIAL" -> "Dudosa • Repaso cercano"
        question.lastResult == "UNSEEN" -> "Tarjeta nueva"
        else -> "Repaso espaciado • ${SpacedRepetitionPlanner.formatIntervalLabel(question.intervalHours)}"
    }
    val forgotPreview = remember(question.id, question.easeFactor, question.intervalHours) {
        SpacedRepetitionPlanner.computeFlashcardSchedule(question, FlashcardRating.DID_NOT_KNOW).previewIntervalLabel
    }
    val hesitatedPreview = remember(question.id, question.easeFactor, question.intervalHours) {
        SpacedRepetitionPlanner.computeFlashcardSchedule(question, FlashcardRating.HESITATED).previewIntervalLabel
    }
    val knewPreview = remember(question.id, question.easeFactor, question.intervalHours) {
        SpacedRepetitionPlanner.computeFlashcardSchedule(question, FlashcardRating.KNEW_IT).previewIntervalLabel
    }

    Card(modifier = Modifier.fillMaxWidth().testTag("flashcard_card")) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.extraSmall
                ) {
                    Text(
                        text = topicName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Text(
                    text = statusBadge,
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        retryCountInSession > 0 || question.lastResult == "WRONG" -> MaterialTheme.colorScheme.error
                        question.lastResult == "PARTIAL" -> semantics.gold
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            if (!flipped) {
                Text(
                    "Intenta recordar la respuesta mentalmente antes de voltear la tarjeta.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onFlip,
                    modifier = Modifier.fillMaxWidth().testTag("flip_flashcard_button")
                ) {
                    Icon(Icons.Default.Flip, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Mostrar respuesta")
                }
            } else {
                Text(
                    "Concepto: ${question.keyConcept}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(question.correctAnswer, style = MaterialTheme.typography.bodyLarge)

                HorizontalDivider()

                Text(
                    "¿Qué tan bien la recordaste? Lo que falles volverá antes:",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // 1. No la sabía (Red)
                    Surface(
                        onClick = { onRate(FlashcardRating.DID_NOT_KNOW) },
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                        border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.error),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("flashcard_rate_forgot")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = FlashcardRating.DID_NOT_KNOW.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = forgotPreview,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // 2. Dudé (Gold/Amber)
                    Surface(
                        onClick = { onRate(FlashcardRating.HESITATED) },
                        color = semantics.gold.copy(alpha = 0.14f),
                        border = BorderStroke(1.2.dp, semantics.gold),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("flashcard_rate_hesitated")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = FlashcardRating.HESITATED.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = semantics.gold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = hesitatedPreview,
                                style = MaterialTheme.typography.labelSmall,
                                color = semantics.gold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // 3. La sabía (Emerald +1 Fish)
                    Surface(
                        onClick = { onRate(FlashcardRating.KNEW_IT) },
                        color = semantics.success.copy(alpha = 0.14f),
                        border = BorderStroke(1.2.dp, semantics.success),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("flashcard_rate_knew")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = FlashcardRating.KNEW_IT.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = semantics.success,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "$knewPreview • +1 🐟",
                                style = MaterialTheme.typography.labelSmall,
                                color = semantics.success,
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
private fun StructuredFeedbackCard(
    feedback: com.example.model.EvaluationFeedback,
    personality: AiPersonality,
    questionId: Long,
    followUpAnswer: String,
    followUpCheckedMessage: String?,
    miniChallengeSkipped: Boolean = false,
    showSkipMiniChallenge: Boolean = false,
    isInfiniteExam: Boolean = false,
    showAnchoredQuote: Boolean = false,
    sourceDocumentTitle: String = "",
    sourceExcerpt: String = "",
    sourcePage: Int? = null,
    onOpenInPdf: (() -> Unit)? = null,
    onReportBadQuestion: (() -> Unit)? = null,
    onUpdateFollowUp: (String) -> Unit,
    onSubmitFollowUp: () -> Unit,
    onSkipMiniChallenge: () -> Unit = {},
    onNextQuestion: () -> Unit,
    onAskInChat: () -> Unit,
    isLastQuestion: Boolean
) {
    val semantics = LocalSenseiSemanticColors.current
    var feedbackMenuExpanded by remember(questionId) { mutableStateOf(false) }
    val headerColor = when {
        feedback.isCorrect -> semantics.success
        feedback.isPartial -> semantics.gold
        else -> MaterialTheme.colorScheme.error
    }

    Card(
        modifier = Modifier.fillMaxWidth().testTag("evaluation_feedback_card"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.25.dp, headerColor.copy(alpha = 0.6f))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                    CharacterAvatarBadge(personality = personality, size = 38.dp)
                    Column {
                        Text(
                            text = when {
                                feedback.isCorrect -> "Correcto • ${feedback.scorePercent}%"
                                feedback.isPartial -> "Incompleto • ${feedback.scorePercent}%"
                                else -> "Incorrecto • ${feedback.scorePercent}%"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = headerColor
                        )
                        Text(
                            text = personality.characterName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Box {
                    IconButton(
                        onClick = { feedbackMenuExpanded = true },
                        modifier = Modifier.testTag("feedback_more_actions_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Más acciones de la corrección",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    DropdownMenu(
                        expanded = feedbackMenuExpanded,
                        onDismissRequest = { feedbackMenuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Preguntar en Chat · Usa IA") },
                            leadingIcon = { Icon(Icons.Default.Forum, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                feedbackMenuExpanded = false
                                onAskInChat()
                            },
                            modifier = Modifier.testTag("ask_tutor_in_chat_button")
                        )
                        if (onOpenInPdf != null) {
                            DropdownMenuItem(
                                text = {
                                    Text(if (sourcePage != null && sourcePage > 0) "Ver en PDF (Pág. $sourcePage)" else "Ver en PDF")
                                },
                                leadingIcon = { Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    feedbackMenuExpanded = false
                                    onOpenInPdf()
                                },
                                modifier = Modifier.testTag("feedback_view_pdf_button")
                            )
                        }
                        if (showAnchoredQuote && onReportBadQuestion != null) {
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Reportar pregunta mala") },
                                leadingIcon = { Icon(Icons.Default.Flag, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    feedbackMenuExpanded = false
                                    onReportBadQuestion()
                                },
                                modifier = Modifier.testTag("feedback_report_bad_question_button")
                            )
                        }
                    }
                }
            }

            if (feedback.senseiComment.isNotBlank()) {
                Text(
                    feedback.senseiComment,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
            }

            if (feedback.missingMaterialInfo) {
                Surface(
                    color = semantics.gold.copy(alpha = 0.14f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = semantics.gold, modifier = Modifier.size(16.dp))
                        Text(
                            "Los materiales no contienen suficiente detalle para validar un dato adicional.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            if (feedback.usedOfflineFallback) {
                Text(
                    "Evaluación sin conexión.",
                    style = MaterialTheme.typography.labelSmall,
                    color = semantics.gold
                )
            }

            // Clear readable sections for (a), (b), (c)
            FeedbackExplanationSection(
                label = "a) Qué falló",
                body = feedback.whatIsWrong,
                accentColor = MaterialTheme.colorScheme.tertiary
            )
            FeedbackExplanationSection(
                label = "b) Por qué",
                body = feedback.whyIsWrong,
                accentColor = MaterialTheme.colorScheme.secondary
            )
            FeedbackExplanationSection(
                label = "c) Forma correcta",
                body = feedback.howToFix,
                accentColor = semantics.success
            )

            if (showAnchoredQuote && sourceExcerpt.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val header = buildString {
                            append("Cita del PDF")
                            if (sourceDocumentTitle.isNotBlank()) append(" • $sourceDocumentTitle")
                            if (sourcePage != null && sourcePage > 0) append(" • Pág. $sourcePage")
                        }
                        Text(
                            text = header,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "«$sourceExcerpt»",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Follow-up verification challenge in a distinct soft box
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        if (isInfiniteExam) "Mini-desafío" else "Mini-reto",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(feedback.followUpQuestion, style = MaterialTheme.typography.bodyMedium)
                    if (!miniChallengeSkipped) {
                        OutlinedTextField(
                            value = followUpAnswer,
                            onValueChange = onUpdateFollowUp,
                            label = { Text(if (isInfiniteExam) "Palabra o frase" else "Tu respuesta breve") },
                            singleLine = isInfiniteExam,
                            minLines = if (isInfiniteExam) 1 else 2,
                            modifier = Modifier.fillMaxWidth().testTag("mini_challenge_input")
                        )
                    }
                    if (followUpCheckedMessage != null) {
                        Text(
                            followUpCheckedMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (miniChallengeSkipped) MaterialTheme.colorScheme.onSurfaceVariant else semantics.success
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!miniChallengeSkipped) {
                            OutlinedButton(
                                onClick = onSubmitFollowUp,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                            ) {
                                Text(if (isInfiniteExam) "Comprobar" else "Verificar")
                            }
                        }
                        if (showSkipMiniChallenge && !miniChallengeSkipped) {
                            OutlinedButton(
                                onClick = onSkipMiniChallenge,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("skip_mini_challenge_button")
                            ) {
                                Icon(Icons.Default.SkipNext, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Saltar")
                            }
                        }
                    }
                }
            }

            // Single prominent primary action after evaluation
            Button(
                onClick = onNextQuestion,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("next_question_button")
            ) {
                Text(
                    when {
                        isInfiniteExam -> "Siguiente"
                        isLastQuestion -> "Finalizar"
                        else -> "Siguiente"
                    }
                )
                Spacer(Modifier.width(6.dp))
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun FeedbackExplanationSection(
    label: String,
    body: String,
    accentColor: androidx.compose.ui.graphics.Color
) {
    Surface(
        color = accentColor.copy(alpha = 0.09f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.25f)),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = accentColor
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun MultimediaStudioPanel(
    studyState: StudySessionUiState,
    onRequestAiDiagramImage: () -> Unit,
    onToggleVideoPlay: () -> Unit,
    onAnswerVideoCheckpoint: (Int) -> Unit,
    onSelectVideoStep: (Int) -> Unit
) {
    var activeTab by remember { mutableIntStateOf(0) } // 0 = Esquema/Diagrama, 1 = Video Interactivo

    Card(
        modifier = Modifier.fillMaxWidth().testTag("multimedia_studio_panel"),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Estudio visual", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    leadingIcon = { Icon(Icons.Default.AccountTree, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Esquema / Diagrama") }
                )
                FilterChip(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    leadingIcon = { Icon(Icons.Default.OndemandVideo, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Video Interactivo") }
                )
            }

            if (studyState.visualGuideLoading) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Construyendo esquema visual y secuencia guiada...")
                }
            } else {
                val guide = studyState.visualGuide
                if (guide != null) {
                    if (activeTab == 0) {
                        DiagramAndSchemaTab(
                            guide = guide,
                            studyState = studyState,
                            onRequestAiDiagramImage = onRequestAiDiagramImage
                        )
                    } else {
                        InteractiveVideoPlayerTab(
                            guide = guide,
                            studyState = studyState,
                            onToggleVideoPlay = onToggleVideoPlay,
                            onAnswerVideoCheckpoint = onAnswerVideoCheckpoint,
                            onSelectVideoStep = onSelectVideoStep
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagramAndSchemaTab(
    guide: InteractiveVisualGuide,
    studyState: StudySessionUiState,
    onRequestAiDiagramImage: () -> Unit
) {
    val semantics = LocalSenseiSemanticColors.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(guide.title, style = MaterialTheme.typography.titleLarge)
        Text(guide.conceptSummary, style = MaterialTheme.typography.bodyMedium)

        // Optional AI-generated illustration (Nano Banana 2.1) with safe fallback to visual nodes
        if (studyState.generatedDiagramBitmap != null) {
            Image(
                bitmap = studyState.generatedDiagramBitmap.asImageBitmap(),
                contentDescription = "Diagrama ilustrativo generado",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(MaterialTheme.shapes.medium)
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(
                    onClick = onRequestAiDiagramImage,
                    enabled = !studyState.imageGenLoading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    if (studyState.imageGenLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Generando ilustración...")
                    } else {
                        Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Generar ilustración")
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = semantics.gold,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = "Usa IA · puede consumir cuota",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (studyState.imageGenError != null) {
                Text(
                    studyState.imageGenError,
                    style = MaterialTheme.typography.bodyMedium,
                    color = semantics.gold
                )
            }
        }

        // Visual flow nodes (always rendered smoothly offline or online)
        guide.diagramNodes.forEachIndexed { idx, node ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("${idx + 1}", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${node.title} • [${node.role}]", style = MaterialTheme.typography.titleMedium)
                        Text(node.detail, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        if (guide.comparisonRows.isNotEmpty()) {
            Text("Comparativa: Error común vs. Regla correcta", style = MaterialTheme.typography.titleMedium)
            guide.comparisonRows.forEach { row ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(row.aspect, style = MaterialTheme.typography.labelLarge)
                        Text("✗ Error común: ${row.wrongOrCommonMistake}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        Text("✓ Correcto: ${row.correctConcept}", style = MaterialTheme.typography.bodyMedium, color = semantics.success)
                    }
                }
            }
        }
    }
}

@Composable
private fun InteractiveVideoPlayerTab(
    guide: InteractiveVisualGuide,
    studyState: StudySessionUiState,
    onToggleVideoPlay: () -> Unit,
    onAnswerVideoCheckpoint: (Int) -> Unit,
    onSelectVideoStep: (Int) -> Unit
) {
    val semantics = LocalSenseiSemanticColors.current
    val steps = guide.videoSteps
    val step = steps.getOrNull(studyState.currentVideoStepIdx) ?: return

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Timeline bar
        LinearProgressIndicator(
            progress = { ((studyState.currentVideoStepIdx + 1).toFloat() / steps.size.coerceAtLeast(1)) },
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Secuencia ${step.stepNumber} / ${steps.size}", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                steps.forEachIndexed { idx, _ ->
                    FilterChip(
                        selected = idx == studyState.currentVideoStepIdx,
                        onClick = { onSelectVideoStep(idx) },
                        label = { Text("${idx + 1}") }
                    )
                }
            }
        }

        // Animated Visual Stage
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(step.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = onToggleVideoPlay) {
                        Icon(
                            imageVector = if (studyState.isVideoPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (studyState.isVideoPlaying) "Pausar narración" else "Reproducir secuencia"
                        )
                    }
                }
                Text(step.visualHighlight, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(step.narration, style = MaterialTheme.typography.bodyMedium)
            }
        }

        // Checkpoint Pause & Branching Question
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Punto de pausa interactivo:", style = MaterialTheme.typography.labelLarge, color = semantics.gold)
                Text(step.checkpointQuestion, style = MaterialTheme.typography.titleMedium)

                step.checkpointOptions.forEachIndexed { idx, opt ->
                    val chosen = studyState.checkpointSelectedOption == idx
                    OutlinedButton(
                        onClick = { onAnswerVideoCheckpoint(idx) },
                        border = if (chosen) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(opt, modifier = Modifier.fillMaxWidth())
                    }
                }

                studyState.checkpointBranchFeedback?.let { branchMsg ->
                    val ok = studyState.checkpointSelectedOption == step.correctOptionIndex
                    Text(
                        text = branchMsg,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (ok) semantics.success else semantics.gold
                    )
                    if (studyState.currentVideoStepIdx < steps.size - 1) {
                        Button(
                            onClick = { onSelectVideoStep(studyState.currentVideoStepIdx + 1) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Continuar al paso ${studyState.currentVideoStepIdx + 2}")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionCompletedSummaryView(
    scorePercent: Int,
    correctCount: Int,
    totalQuestions: Int,
    lessonGradeOutOf10: Float?,
    lessonFishEarned: Int,
    failedTopicsSummary: String,
    failedTopicIds: Set<Long>,
    personality: AiPersonality = AiPersonality.STRICT_DRILL,
    onRetryFailedTopics: (Set<Long>) -> Unit,
    onExitSession: () -> Unit,
    modifier: Modifier = Modifier
) {
    val appContext = LocalContext.current
    val geminiTts = remember(appContext) { GeminiTtsService.getInstance(appContext) }
    val geminiTtsUi by geminiTts.uiState.collectAsStateWithLifecycle()
    StopGeminiTtsOnDispose(ownerId = "study_summary")
    val semantics = LocalSenseiSemanticColors.current
    val mascot = LocalPenguinMascotState.current
    val mascotActions = LocalPenguinMascotActions.current
    val gradeValue = lessonGradeOutOf10 ?: ((scorePercent / 10f).coerceIn(0f, 10f))
    val gradeRounded = (gradeValue * 10f).roundToInt() / 10f
    val gradeText = if (gradeRounded % 1f == 0f) {
        "${gradeRounded.toInt()} / 10"
    } else {
        String.format(java.util.Locale.US, "%.1f / 10", gradeRounded)
    }
    val summaryReadableText = remember(scorePercent, correctCount, totalQuestions, gradeText, failedTopicsSummary, lessonFishEarned) {
        buildString {
            append("Sesión completada. Nota: $gradeText, $scorePercent por ciento. ")
            append("$correctCount de $totalQuestions respuestas correctas. ")
            if (lessonFishEarned > 0) append("Ganaste $lessonFishEarned pescados. ")
            if (failedTopicsSummary.isNotBlank()) {
                append("Temas fallados para reforzar: $failedTopicsSummary")
            } else {
                append("Sin temas fallados en esta ronda.")
            }
        }
    }
    val summaryEventKey = "summary_${correctCount}_${totalQuestions}_${scorePercent}_${failedTopicsSummary.hashCode()}"
    LaunchedEffect(summaryEventKey, summaryReadableText, geminiTtsUi.autoReadEnabled) {
        if (!geminiTtsUi.autoReadEnabled) return@LaunchedEffect
        val cur = geminiTts.uiState.value
        if (cur.activeEventKey == summaryEventKey && (cur.isGenerating || cur.isPlaying)) return@LaunchedEffect
        if (cur.completedEventKey == summaryEventKey) return@LaunchedEffect
        geminiTts.speak(
            text = summaryReadableText,
            personality = personality,
            eventKey = summaryEventKey,
            ignoreAutoReadFlag = false,
            ownerId = "study_summary"
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        GeminiTtsBar(
            service = geminiTts,
            personality = personality,
            currentText = summaryReadableText,
            currentEventKey = summaryEventKey,
            ownerId = "study_summary",
            modifier = Modifier.padding(bottom = 12.dp)
        )
        Card(modifier = Modifier.fillMaxWidth().testTag("session_completed_card")) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                PenguinMascotCanvas(
                    outfit = mascot.equippedOutfit,
                    accessory = mascot.equippedAccessory,
                    hat = mascot.equippedHat,
                    scarf = mascot.equippedScarf,
                    happinessLevel = mascot.happinessLevel,
                    hungerLevel = mascot.hungerLevel,
                    mood = when {
                        gradeValue >= 7.0f -> PenguinReactionMood.CELEBRATING
                        gradeValue >= 1.0f -> PenguinReactionMood.CRYING
                        else -> PenguinReactionMood.SAD_GENTLE
                    },
                    reactionNonce = mascot.reactionNonce + 1L,
                    animationsEnabled = mascot.animationsEnabled,
                    size = 90.dp,
                    onTap = mascotActions.onTapPenguin,
                    onPet = mascotActions.onPetPenguin,
                    modifier = Modifier.testTag("completed_penguin_canvas")
                )
                Text("Lección completada", style = MaterialTheme.typography.headlineMedium)
                SeigaihaWaveDivider()
                Text(
                    text = "Nota: $gradeText ($scorePercent%)",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (gradeValue >= 7.0f) semantics.success else semantics.gold
                )
                Text("$correctCount de $totalQuestions respuestas correctas", style = MaterialTheme.typography.titleMedium)

                if (lessonFishEarned > 0) {
                    Surface(
                        color = semantics.gold.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, semantics.gold),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.testTag("lesson_fish_reward_badge")
                    ) {
                        Text(
                            text = "+$lessonFishEarned pescados ganados en esta lección 🐟 (Saldo: ${mascot.fishCount})",
                            style = MaterialTheme.typography.labelLarge,
                            color = semantics.gold,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }

                if (!mascot.reactionMessage.isNullOrBlank()) {
                    Text(
                        text = "${mascot.petName}: “${mascot.reactionMessage}”",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (failedTopicsSummary.isNotBlank()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("Temas fallados para reforzar:", style = MaterialTheme.typography.labelLarge)
                            Text(failedTopicsSummary, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    Button(
                        onClick = { onRetryFailedTopics(failedTopicIds) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Repasar temas fallados ahora")
                    }
                } else {
                    Text(
                        "¡Sin temas fallados en esta ronda! Tu retención va sólida.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = semantics.success
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = mascotActions.onOpenWardrobe,
                        modifier = Modifier.weight(1f).testTag("summary_open_wardrobe_button")
                    ) {
                        Text("Armario (${mascot.fishCount} 🐟)")
                    }
                    Button(
                        onClick = onExitSession,
                        modifier = Modifier.weight(1f).testTag("summary_back_to_dojo_button")
                    ) {
                        Text("Volver al Dojo")
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyStudyLaunchState(
    topics: List<TopicEntity>,
    onBackToDojo: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Default.Psychology, contentDescription = null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Text("No hay una sesión activa", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(6.dp))
        Text(
            if (topics.isEmpty()) "Crea un tema o importa tus PDFs en Biblioteca para generar preguntas de estudio activo."
            else "Selecciona uno o varios temas en el Dojo y elige Examen Oral en Vivo, Recuerdo Activo, Tarjetas o Simulacro.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onBackToDojo) {
            Text("Ir al Dojo")
        }
    }
}

@Composable
private fun TutorChatPanel(
    studyState: StudySessionUiState,
    preferences: UserStudyPreferences,
    isOnline: Boolean,
    onSelectTutor: (AiPersonality) -> Unit,
    onUpdateChatInput: (String) -> Unit,
    onSendChatMessage: (String?) -> Unit,
    onRetryChatMessage: (String, String) -> Unit,
    onClearChat: () -> Unit,
    onOpenPdfAtPage: (Long?, Int?, Long?) -> Unit = { _, _, _ -> },
    onOpenPersonalitySheet: () -> Unit,
    onOpenConnectivityDialog: () -> Unit,
    onExitSession: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantics = LocalSenseiSemanticColors.current
    val appContext = LocalContext.current
    val geminiTts = remember(appContext) { GeminiTtsService.getInstance(appContext) }
    val geminiTtsUi by geminiTts.uiState.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    var showContextDetails by remember { mutableStateOf(false) }
    var showOptionsMenu by remember { mutableStateOf(false) }
    var showClearConfirmDialog by remember { mutableStateOf(false) }

    DisposableEffect(geminiTts) {
        onDispose {
            geminiTts.stop()
        }
    }

    val lastTutorMsg = remember(studyState.chatMessages) {
        studyState.chatMessages.lastOrNull { !it.isUser && !it.isError && it.text.isNotBlank() }
    }
    val lastTutorEventKey = lastTutorMsg?.let { "chat_${it.id}" }.orEmpty()
    val isLastGreeting = lastTutorMsg?.id?.startsWith("welcome_") == true
    val lastTutorSpeechText = remember(
        lastTutorMsg?.id,
        lastTutorMsg?.text,
        lastTutorMsg?.personality,
        preferences.profanityIntensity,
        geminiTtsUi.voiceConfigVersion
    ) {
        val msg = lastTutorMsg ?: return@remember null
        if (isLastGreeting) {
            geminiTts.greetingTextFor(msg.personality, preferences.profanityIntensity)
        } else {
            msg.text
        }
    }
    LaunchedEffect(lastTutorEventKey, studyState.isChatReplying, geminiTtsUi.autoReadEnabled) {
        val msg = lastTutorMsg ?: return@LaunchedEffect
        val speechText = lastTutorSpeechText ?: return@LaunchedEffect
        if (studyState.isChatReplying) return@LaunchedEffect
        if (!geminiTtsUi.autoReadEnabled) return@LaunchedEffect
        val curUi = geminiTts.uiState.value
        if (curUi.activeEventKey == lastTutorEventKey && (curUi.isGenerating || curUi.isPlaying)) {
            return@LaunchedEffect
        }
        if (curUi.completedEventKey == lastTutorEventKey) {
            return@LaunchedEffect
        }
        geminiTts.speak(
            text = speechText,
            personality = msg.personality,
            eventKey = lastTutorEventKey,
            isGreeting = isLastGreeting,
            ignoreAutoReadFlag = false
        )
    }

    val totalScrollItems = studyState.chatMessages.size + if (studyState.isChatReplying) 1 else 0
    LaunchedEffect(totalScrollItems) {
        if (totalScrollItems > 0) {
            listState.animateScrollToItem(totalScrollItems - 1)
        }
    }

    if (showClearConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearConfirmDialog = false },
            title = {
                Text(
                    "¿Borrar conversación?",
                    fontFamily = PlusJakartaFontFamily,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    "Se eliminarán todos los mensajes actuales del chat con ${preferences.personality.characterName}. Tus PDFs y progreso no se afectarán.",
                    fontFamily = PlusJakartaFontFamily
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirmDialog = false
                        onClearChat()
                    },
                    modifier = Modifier.testTag("confirm_clear_chat_button")
                ) {
                    Text("Borrar", fontFamily = PlusJakartaFontFamily)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirmDialog = false }) {
                    Text("Cancelar", fontFamily = PlusJakartaFontFamily)
                }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Minimal top navigation row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onExitSession,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.testTag("chat_exit_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Salir", modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Salir", fontFamily = PlusJakartaFontFamily, maxLines = 1, softWrap = false)
            }
            ConnectivityStatusPill(isOnline = isOnline, onClick = onOpenConnectivityDialog)
            PenguinFishPill()
        }

        // Compact single-row Tutor Card
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CharacterAvatarBadge(personality = preferences.personality, size = 34.dp)
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${preferences.personality.characterName} · ${preferences.personality.shortRole}",
                            fontFamily = PlusJakartaFontFamily,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = studyState.activePdfContextShortSummary.ifBlank { "Sin fragmentos cargados" },
                            fontFamily = PlusJakartaFontFamily,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (preferences.personality == AiPersonality.STRICT_DRILL) {
                        Spacer(Modifier.width(4.dp))
                        Surface(
                            onClick = onOpenPersonalitySheet,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.testTag("chat_level_chip")
                        ) {
                            Text(
                                text = "Nivel ${preferences.profanityIntensity}",
                                fontFamily = PlusJakartaFontFamily,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = { showContextDetails = !showContextDetails },
                        modifier = Modifier.testTag("chat_info_toggle_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = "Ver detalle de documentos y conceptos",
                            tint = if (showContextDetails) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Box {
                        IconButton(
                            onClick = { showOptionsMenu = true },
                            modifier = Modifier.testTag("chat_options_menu_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "Más opciones del chat",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = showOptionsMenu,
                            onDismissRequest = { showOptionsMenu = false }
                        ) {
                            AiPersonality.entries.forEach { persona ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (preferences.personality == persona) "✓ ${persona.characterName}" else "Cambiar a ${persona.characterName}",
                                            fontFamily = PlusJakartaFontFamily
                                        )
                                    },
                                    leadingIcon = { CharacterAvatarBadge(personality = persona, size = 22.dp) },
                                    onClick = {
                                        showOptionsMenu = false
                                        onSelectTutor(persona)
                                    }
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "Ajustar tutor y nivel",
                                        fontFamily = PlusJakartaFontFamily
                                    )
                                },
                                onClick = {
                                    showOptionsMenu = false
                                    onOpenPersonalitySheet()
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "Borrar conversación",
                                        fontFamily = PlusJakartaFontFamily,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                },
                                onClick = {
                                    showOptionsMenu = false
                                    showClearConfirmDialog = true
                                },
                                modifier = Modifier.testTag("chat_menu_clear_item")
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = showContextDetails) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = studyState.activePdfContextSummary.ifBlank { "No hay fragmentos de PDF indexados en los temas seleccionados." },
                            fontFamily = PlusJakartaFontFamily,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        GeminiTtsBar(
            service = geminiTts,
            personality = lastTutorMsg?.personality ?: preferences.personality,
            currentText = lastTutorSpeechText,
            currentEventKey = lastTutorEventKey,
            isCurrentGreeting = isLastGreeting
        )

        // Scrollable messages area taking ALL remaining space
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("tutor_chat_messages")
        ) {
            items(studyState.chatMessages, key = { it.id }) { msg ->
                when {
                    msg.isUser -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(
                                    topStart = 16.dp,
                                    topEnd = 4.dp,
                                    bottomStart = 16.dp,
                                    bottomEnd = 16.dp
                                ),
                                modifier = Modifier.widthIn(max = 300.dp)
                            ) {
                                Text(
                                    text = msg.text,
                                    fontFamily = PlusJakartaFontFamily,
                                    fontSize = 15.sp,
                                    lineHeight = 21.sp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                )
                            }
                        }
                    }

                    msg.isError -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Start
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
                                shape = RoundedCornerShape(
                                    topStart = 4.dp,
                                    topEnd = 16.dp,
                                    bottomStart = 16.dp,
                                    bottomEnd = 16.dp
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                                modifier = Modifier.widthIn(max = 320.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.ErrorOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = "No se pudo responder",
                                            fontFamily = PlusJakartaFontFamily,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                    Text(
                                        text = msg.text,
                                        fontFamily = PlusJakartaFontFamily,
                                        fontSize = 14.sp,
                                        lineHeight = 20.sp,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    val retryPrompt = msg.retryPrompt
                                    if (!retryPrompt.isNullOrBlank()) {
                                        OutlinedButton(
                                            onClick = { onRetryChatMessage(msg.id, retryPrompt) },
                                            enabled = !studyState.isChatReplying,
                                            modifier = Modifier.testTag("chat_retry_button")
                                        ) {
                                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Reintentar", fontFamily = PlusJakartaFontFamily)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Start
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(
                                    topStart = 4.dp,
                                    topEnd = 16.dp,
                                    bottomStart = 16.dp,
                                    bottomEnd = 16.dp
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                                modifier = Modifier.widthIn(max = 330.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    val msgEventKey = "chat_${msg.id}"
                                    val isMsgGreeting = msg.id.startsWith("welcome_")
                                    val isThisMsgActive = geminiTtsUi.activeEventKey == msgEventKey &&
                                        (geminiTtsUi.isGenerating || geminiTtsUi.isPlaying)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        CharacterAvatarBadge(personality = msg.personality, size = 22.dp)
                                        Text(
                                            text = msg.speakerName,
                                            fontFamily = PlusJakartaFontFamily,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(
                                            onClick = {
                                                if (isThisMsgActive) {
                                                    geminiTts.stop()
                                                } else {
                                                    val msgSpeechText = if (isMsgGreeting) {
                                                        geminiTts.greetingTextFor(msg.personality, preferences.profanityIntensity)
                                                    } else {
                                                        msg.text
                                                    }
                                                    geminiTts.speak(
                                                        text = msgSpeechText,
                                                        personality = msg.personality,
                                                        eventKey = msgEventKey,
                                                        isGreeting = isMsgGreeting,
                                                        ignoreAutoReadFlag = true
                                                    )
                                                }
                                            },
                                            modifier = Modifier.testTag("chat_speak_msg_${msg.id}")
                                        ) {
                                            Icon(
                                                imageVector = if (isThisMsgActive) Icons.Default.Stop else Icons.Default.VolumeUp,
                                                contentDescription = if (isThisMsgActive) "Detener lectura" else "Escuchar respuesta",
                                                tint = if (isThisMsgActive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = msg.text,
                                        fontFamily = PlusJakartaFontFamily,
                                        fontSize = 15.sp,
                                        lineHeight = 22.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (msg.missingMaterialInfo) {
                                        Text(
                                            text = "Parte de esta consulta no aparece en tus PDFs actuales.",
                                            fontFamily = PlusJakartaFontFamily,
                                            fontSize = 12.sp,
                                            color = semantics.gold
                                        )
                                    } else if (msg.usedOfflineFallback) {
                                        Text(
                                            text = "Respuesta local con cita de página (sin cuota API).",
                                            fontFamily = PlusJakartaFontFamily,
                                            fontSize = 12.sp,
                                            color = semantics.gold
                                        )
                                    }
                                    if (msg.citedPage != null && msg.citedPage > 0) {
                                        OutlinedButton(
                                            onClick = { onOpenPdfAtPage(msg.citedPdfId, msg.citedPage, studyState.selectedTopicIds.firstOrNull()) },
                                            modifier = Modifier.testTag("chat_view_pdf_page_button")
                                        ) {
                                            Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                "Ver en el PDF (Pág. ${msg.citedPage})",
                                                fontFamily = PlusJakartaFontFamily,
                                                fontSize = 13.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (studyState.isChatReplying) {
                item(key = "typing_indicator") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(
                            text = "${preferences.personality.characterName} está escribiendo…",
                            fontFamily = PlusJakartaFontFamily,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Single clean fixed composer bar at the bottom
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp, bottom = 4.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = studyState.chatInput,
                onValueChange = onUpdateChatInput,
                placeholder = {
                    Text(
                        "Escribe tu pregunta…",
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    fontFamily = PlusJakartaFontFamily,
                    fontSize = 15.sp
                ),
                minLines = 1,
                maxLines = 4,
                shape = RoundedCornerShape(24.dp),
                enabled = !studyState.isChatReplying,
                modifier = Modifier
                    .weight(1f)
                    .testTag("tutor_chat_input")
            )
            FilledIconButton(
                onClick = { onSendChatMessage(null) },
                enabled = studyState.chatInput.isNotBlank() && !studyState.isChatReplying,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("tutor_chat_send_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Enviar mensaje",
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

