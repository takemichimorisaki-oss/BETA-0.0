package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.ai.configureAppCheck
import com.example.data.local.UserStudyPreferences
import com.example.model.StudyMode
import com.example.ui.SenseiViewModel
import com.example.ui.components.ColorPaletteSheet
import com.example.ui.components.CreateTopicDialog
import com.example.ui.components.DiagnosticLogsDialog
import com.example.ui.components.JapaneseDojoBackdrop
import com.example.ui.components.LocalPenguinMascotActions
import com.example.ui.components.LocalPenguinMascotState
import com.example.ui.components.OfflineCapabilitiesDialog
import com.example.ui.components.PenguinMascotActions
import com.example.ui.components.PenguinWardrobeSheet
import com.example.ui.components.PersonalityAndVoiceSheet
import com.example.ui.guidedclass.GuidedClassHost
import com.example.ui.screens.BackupAndSettingsScreen
import com.example.ui.screens.DojoHomeScreen
import com.example.ui.screens.PdfVaultScreen
import com.example.ui.screens.StudyPlanScreen
import com.example.ui.screens.StudySessionScreen
import com.example.ui.theme.SenseiPinguiTheme

private enum class AppTab(val route: String, val label: String, val icon: ImageVector) {
    DOJO("dojo", "Dojo", Icons.Default.Home),
    LIBRARY("library", "Biblioteca", Icons.Default.MenuBook),
    PLAN("plan", "Plan", Icons.Default.EventNote),
    STUDY("study", "Estudiar", Icons.Default.School),
    BACKUP("backup", "Respaldo", Icons.Default.Backup)
}

class MainActivity : ComponentActivity() {
    private val appContainer by lazy { AppContainer(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before rendering UI or creating ViewModels.
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            val viewModel: SenseiViewModel = viewModel(
                factory = SenseiViewModel.provideFactory(appContainer)
            )
            val preferences by viewModel.preferences.collectAsStateWithLifecycle()

            SenseiPinguiTheme(colorPalette = preferences.colorPalette) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    SenseiPinguiApp(
                        appContainer = appContainer,
                        viewModel = viewModel,
                        preferences = preferences
                    )
                }
            }
        }
    }
}

@Composable
private fun SenseiPinguiApp(
    appContainer: AppContainer,
    viewModel: SenseiViewModel,
    preferences: UserStudyPreferences
) {
    var currentTab by remember { mutableStateOf(AppTab.DOJO) }
    var guidedClassTargetTopicIds by remember { mutableStateOf<Set<Long>?>(null) }
    var showPersonalitySheet by remember { mutableStateOf(false) }
    var showColorPaletteSheet by remember { mutableStateOf(false) }
    var showPenguinWardrobe by remember { mutableStateOf(false) }
    var showNewTopicDialog by remember { mutableStateOf(false) }
    var showConnectivityDialog by remember { mutableStateOf(false) }
    var showDiagnosticLogsDialog by remember { mutableStateOf(false) }

    val topics by viewModel.topics.collectAsStateWithLifecycle()
    val selectedTopicIds by viewModel.selectedTopicIds.collectAsStateWithLifecycle()
    val pdfsWithTopics by viewModel.pdfsWithTopics.collectAsStateWithLifecycle()
    val errorHistory by viewModel.errorHistory.collectAsStateWithLifecycle()
    val recentSessions by viewModel.recentSessions.collectAsStateWithLifecycle()
    val studyPlanOverview by viewModel.studyPlanOverview.collectAsStateWithLifecycle()
    val penguinExams by viewModel.penguinExams.collectAsStateWithLifecycle()
    val notificationSettings by viewModel.notificationSettings.collectAsStateWithLifecycle()
    val penguinState by viewModel.penguinState.collectAsStateWithLifecycle()
    val storageStats by viewModel.storageStats.collectAsStateWithLifecycle()
    val activeProgress by viewModel.activeBatchProgress.collectAsStateWithLifecycle()
    val importQueue by viewModel.importQueue.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val studyState by viewModel.studyState.collectAsStateWithLifecycle()
    val liveOralState by viewModel.liveOralState.collectAsStateWithLifecycle()
    val pdfViewerState by viewModel.pdfViewerState.collectAsStateWithLifecycle()
    val ttsActiveMessageId by viewModel.ttsActiveMessageId.collectAsStateWithLifecycle()
    val ttsReady by viewModel.ttsReady.collectAsStateWithLifecycle()
    val ttsError by viewModel.ttsError.collectAsStateWithLifecycle()
    val ttsActiveVoiceLabel by viewModel.ttsActiveVoiceLabel.collectAsStateWithLifecycle()
    val diagnosticLogs by viewModel.diagnosticLogs.collectAsStateWithLifecycle()
    val bannerMessage by viewModel.bannerMessage.collectAsStateWithLifecycle()
    val backupBusy by viewModel.backupBusy.collectAsStateWithLifecycle()
    val exportPreview by viewModel.exportPreview.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(bannerMessage) {
        val msg = bannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }
    LaunchedEffect(penguinState.lastRewardNotice) {
        val notice = penguinState.lastRewardNotice
        if (!notice.isNullOrBlank()) {
            snackbarHostState.showSnackbar(notice)
            viewModel.clearPenguinRewardNotice()
        }
    }

    val mascotActions = remember(viewModel) {
        PenguinMascotActions(
            onOpenWardrobe = { showPenguinWardrobe = true },
            onSelectOutfit = viewModel::buyOrEquipOutfit,
            onSelectAccessory = viewModel::buyOrEquipAccessory,
            onSelectHat = viewModel::buyOrEquipHat,
            onSelectScarf = viewModel::buyOrEquipScarf,
            onFeedPenguin = viewModel::feedPenguin,
            onFeedFeast = viewModel::feedPenguinFeast,
            onCareForPenguin = viewModel::careForPenguin,
            onTapPenguin = viewModel::tapPenguin,
            onRenamePenguin = viewModel::renamePenguin,
            onToggleSoundMute = viewModel::togglePenguinSoundMute,
            onResetAppearance = viewModel::resetMascotAppearance
        )
    }

    CompositionLocalProvider(
        LocalPenguinMascotState provides penguinState,
        LocalPenguinMascotActions provides mascotActions
    ) {
        if (showPenguinWardrobe) {
            PenguinWardrobeSheet(onDismiss = { showPenguinWardrobe = false })
        }

        if (showColorPaletteSheet) {
            ColorPaletteSheet(
                currentPalette = preferences.colorPalette,
                onSelectPalette = viewModel::setColorPalette,
                onDismiss = { showColorPaletteSheet = false }
            )
        }

        if (showPersonalitySheet) {
            PersonalityAndVoiceSheet(
                preferences = preferences,
                ttsReady = ttsReady,
                ttsError = ttsError,
                activeVoiceLabel = ttsActiveVoiceLabel,
                onSelectPersonality = viewModel::setPersonality,
                onSetProfanityIntensity = viewModel::setProfanityIntensity,
                onSelectVoiceProfile = viewModel::setVoiceProfile,
                onSetTtsEnabled = viewModel::setTtsEnabled,
                onSetTtsRate = viewModel::setTtsSpeechRate,
                onSetAutoRead = viewModel::setAutoReadFeedback,
                onSetSyncVoice = viewModel::setSyncVoiceWithPersonality,
                onTestVoice = {
                    val sampleLine = when (preferences.voiceProfile) {
                        com.example.model.TtsVoiceProfile.STRICT_TUTOR ->
                            "Soy Toshiro. Si respondes sin pensar te lo voy a señalar sin filtro, pero después te explico exactamente por qué fallaste y cuál es la respuesta correcta."
                        com.example.model.TtsVoiceProfile.ANALYTIC_REVIEWER ->
                            "Hola, soy Sofi. Vamos paso a paso con un ejemplo claro de tus apuntes, y comprobamos que todo quede bien entendido antes de avanzar."
                        com.example.model.TtsVoiceProfile.RAPID_COACH ->
                            "Hola, soy Marco. Vamos con calma y sin prisa; si algo no queda claro, te lo explico de otra forma hasta que lo domines."
                    }
                    viewModel.toggleSpeakMessage("voice_preview", sampleLine)
                },
                onDismiss = { showPersonalitySheet = false }
            )
        }

        if (showDiagnosticLogsDialog) {
            DiagnosticLogsDialog(
                logs = diagnosticLogs,
                onClearLogs = viewModel::clearDiagnosticLogs,
                onDismiss = { showDiagnosticLogsDialog = false }
            )
        }

        if (showNewTopicDialog) {
            CreateTopicDialog(
                onConfirm = { name, desc, notes ->
                    viewModel.createTopic(name, desc, notes)
                    showNewTopicDialog = false
                },
                onDismiss = { showNewTopicDialog = false }
            )
        }

        if (showConnectivityDialog) {
            OfflineCapabilitiesDialog(
                isOnline = isOnline,
                onDismiss = { showConnectivityDialog = false }
            )
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 640.dp

            JapaneseDojoBackdrop(modifier = Modifier.fillMaxSize()) {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = Color.Transparent,
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = {
                        if (!useNavigationRail) {
                            NavigationBar {
                                AppTab.entries.forEach { tab ->
                                    NavigationBarItem(
                                        selected = currentTab == tab,
                                        onClick = { currentTab = tab },
                                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                                        label = { Text(tab.label) },
                                        modifier = Modifier.testTag("nav_${tab.route}")
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useNavigationRail) {
                        NavigationRail {
                            AppTab.entries.forEach { tab ->
                                NavigationRailItem(
                                    selected = currentTab == tab,
                                    onClick = { currentTab = tab },
                                    icon = { Icon(tab.icon, contentDescription = tab.label) },
                                    label = { Text(tab.label) },
                                    modifier = Modifier.testTag("rail_${tab.route}")
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                        when (currentTab) {
                            AppTab.DOJO -> DojoHomeScreen(
                                topics = topics,
                                selectedTopicIds = selectedTopicIds,
                                storageStats = storageStats,
                                preferences = preferences,
                                errorHistory = errorHistory,
                                recentSessions = recentSessions,
                                studyPlanOverview = studyPlanOverview,
                                isOnline = isOnline,
                                onToggleTopic = viewModel::toggleTopicSelection,
                                onSelectAllTopics = viewModel::selectAllTopics,
                                onOpenNewTopicDialog = { showNewTopicDialog = true },
                                onStartStudyMode = { mode ->
                                    viewModel.startStudySession(mode)
                                    currentTab = AppTab.STUDY
                                },
                                onOpenPersonalitySheet = { showPersonalitySheet = true },
                                onOpenPaletteSheet = { showColorPaletteSheet = true },
                                onOpenConnectivityDialog = { showConnectivityDialog = true },
                                onOpenLibraryTab = { currentTab = AppTab.LIBRARY },
                                onOpenPlanTab = { currentTab = AppTab.PLAN },
                                onMarkErrorResolved = viewModel::markErrorResolved,
                                onRepeatError = { entry ->
                                    viewModel.repeatErrorQuestion(entry)
                                    currentTab = AppTab.STUDY
                                },
                                onDeleteError = viewModel::deleteErrorEntry,
                                onDeleteAllErrors = viewModel::deleteAllErrors,
                                onOpenGuidedClass = { topicId ->
                                    guidedClassTargetTopicIds = if (topicId != null) {
                                        setOf(topicId)
                                    } else {
                                        selectedTopicIds
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )

                            AppTab.LIBRARY -> PdfVaultScreen(
                                pdfsWithTopics = pdfsWithTopics,
                                topics = topics,
                                storageStats = storageStats,
                                activeProgress = activeProgress,
                                importQueue = importQueue,
                                isOnline = isOnline,
                                pdfViewerState = pdfViewerState,
                                onImportPdfs = viewModel::importPdfs,
                                onRetryBatch = viewModel::retryPausedBatch,
                                onRetryQueueItem = viewModel::retryImportQueueItem,
                                onRetryAllPending = viewModel::retryAllPendingImports,
                                onClearCompletedQueue = viewModel::clearCompletedQueueItems,
                                onUpdatePdfTopics = viewModel::updatePdfTopics,
                                onDeletePdf = viewModel::deletePdf,
                                onOpenPdfViewer = viewModel::openPdfViewer,
                                onLoadViewerPage = viewModel::loadPdfViewerPage,
                                onClosePdfViewer = viewModel::closePdfViewer,
                                onOpenNewTopicDialog = { showNewTopicDialog = true },
                                onOpenDiagnosticLogs = { showDiagnosticLogsDialog = true },
                                modifier = Modifier.fillMaxWidth()
                            )

                            AppTab.PLAN -> StudyPlanScreen(
                                overview = studyPlanOverview,
                                topics = topics,
                                onSetExamSchedule = viewModel::setExamSchedule,
                                onSetDailyMinutes = viewModel::setDailyStudyMinutes,
                                onToggleDayCompleted = viewModel::togglePlanDayCompleted,
                                onStartPlannedSession = { mode, topicIds ->
                                    viewModel.startStudySession(mode, overrideTopicIds = topicIds)
                                    currentTab = AppTab.STUDY
                                },
                                onCreateManualFlashcard = viewModel::createManualFlashcard,
                                onOpenNewTopicDialog = { showNewTopicDialog = true },
                                examReminders = penguinExams,
                                notificationSettings = notificationSettings,
                                onUpsertExamReminder = viewModel::upsertExamReminder,
                                onDeleteExamReminder = viewModel::deleteExamReminder,
                                onUpdateNotificationSettings = viewModel::updateNotificationSettings,
                                onSendTestExamNotification = viewModel::sendTestExamNotification,
                                onNotificationPermissionGranted = viewModel::syncExamNotificationsWithSystem,
                                modifier = Modifier.fillMaxWidth()
                            )

                            AppTab.STUDY -> StudySessionScreen(
                                studyState = studyState,
                                liveOralState = liveOralState,
                                preferences = preferences,
                                topics = topics,
                                isOnline = isOnline,
                                ttsActiveMessageId = ttsActiveMessageId,
                                onUpdateAnswer = viewModel::updateUserAnswer,
                                onSelectMcOption = viewModel::selectMultipleChoiceOption,
                                onEvaluateAnswer = viewModel::evaluateCurrentAnswer,
                                onUpdateFollowUp = viewModel::updateFollowUpAnswer,
                                onSubmitFollowUp = viewModel::submitFollowUpChallenge,
                                onFlipFlashcard = viewModel::flipFlashcard,
                                onRateFlashcard = viewModel::recordFlashcardRating,
                                onNextQuestion = viewModel::nextQuestion,
                                onToggleMultimedia = viewModel::toggleMultimediaPanel,
                                onRequestAiDiagramImage = viewModel::requestAiDiagramImage,
                                onToggleVideoPlay = viewModel::toggleInteractiveVideoPlay,
                                onAnswerVideoCheckpoint = viewModel::answerVideoCheckpoint,
                                onSelectVideoStep = viewModel::selectVideoStep,
                                onToggleSpeak = viewModel::toggleSpeakMessage,
                                onSelectVoiceProfile = viewModel::selectTutorByVoice,
                                onStartLiveOral = viewModel::startLiveOralExamConnection,
                                onStopLiveOral = viewModel::stopLiveOralExamConnection,
                                onToggleLiveMicMute = viewModel::toggleLiveMicMute,
                                onSendLiveNudge = viewModel::sendLiveOralNudge,
                                onRecordLiveOralTurn = viewModel::recordLiveOralTurn,
                                onFinishLiveOralExam = viewModel::finishLiveOralExamSession,
                                onSelectTutorPersonality = viewModel::selectTutorComplete,
                                onUpdateChatInput = viewModel::updateChatInput,
                                onSendChatMessage = viewModel::sendTutorChatMessage,
                                onClearTutorChat = viewModel::clearTutorChat,
                                onAskTutorAboutCurrentQuestion = viewModel::askTutorChatAboutCurrentQuestion,
                                onOpenPersonalitySheet = { showPersonalitySheet = true },
                                onOpenConnectivityDialog = { showConnectivityDialog = true },
                                onRetryFailedTopics = { failedIds ->
                                    viewModel.startStudySession(StudyMode.ACTIVE_STUDY, overrideTopicIds = failedIds)
                                },
                                onExitSession = {
                                    viewModel.exitStudySession()
                                    currentTab = AppTab.DOJO
                                },
                                modifier = Modifier.fillMaxWidth()
                            )

                            AppTab.BACKUP -> BackupAndSettingsScreen(
                                storageStats = storageStats,
                                preferences = preferences,
                                backupBusy = backupBusy,
                                exportPreview = exportPreview,
                                isOnline = isOnline,
                                onPrepareExportPreview = viewModel::prepareExportPreview,
                                onExportBackup = viewModel::exportBackup,
                                onRestoreBackup = viewModel::restoreBackup,
                                onSelectCountryTheme = viewModel::setCountryTheme,
                                onOpenPaletteSheet = { showColorPaletteSheet = true },
                                onOpenPersonalitySheet = { showPersonalitySheet = true },
                                onOpenDiagnosticLogs = { showDiagnosticLogsDialog = true },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
            }

            guidedClassTargetTopicIds?.let { targetTopicIds ->
                GuidedClassHost(
                    appContainer = appContainer,
                    initialSelectedTopicIds = targetTopicIds,
                    onLaunchOralExam = { topicId ->
                        guidedClassTargetTopicIds = null
                        viewModel.startStudySession(StudyMode.LIVE_ORAL_EXAM, overrideTopicIds = setOf(topicId))
                        currentTab = AppTab.STUDY
                    },
                    onLaunchActiveStudy = { topicId ->
                        guidedClassTargetTopicIds = null
                        viewModel.startStudySession(StudyMode.ACTIVE_STUDY, overrideTopicIds = setOf(topicId))
                        currentTab = AppTab.STUDY
                    },
                    onOpenLibrary = {
                        guidedClassTargetTopicIds = null
                        currentTab = AppTab.LIBRARY
                    },
                    onExit = { guidedClassTargetTopicIds = null }
                )
            }
        }
    }
}
