package com.example

import android.content.Context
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
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.ai.configureAppCheck
import com.example.data.local.UserStudyPreferences
import com.example.model.AiPersonality
import com.example.model.StudyMode
import com.example.ui.SenseiViewModel
import com.example.ui.components.ColorPaletteSheet
import com.example.ui.components.CreateTopicDialog
import com.example.ui.components.DiagnosticLogsDialog
import com.example.ui.components.FloatingNavItem
import com.example.ui.components.FloatingSenseiBottomBar
import com.example.ui.components.JapaneseDojoBackdrop
import com.example.ui.components.LocalPenguinMascotActions
import com.example.ui.components.LocalPenguinMascotState
import com.example.ui.components.OfflineCapabilitiesDialog
import com.example.ui.components.PenguinMascotActions
import com.example.ui.components.PenguinWardrobeSheet
import com.example.ui.components.PersonalityAndVoiceSheet
import com.example.ui.freerecall.FreeRecallHost
import com.example.ui.guidedclass.GuidedClassHost
import com.example.ui.screens.BackupAndSettingsScreen
import com.example.ui.screens.DojoHomeScreen
import com.example.ui.screens.PdfVaultScreen
import com.example.ui.screens.StatisticsScreen
import com.example.ui.screens.StudyPlanScreen
import com.example.ui.screens.StudySessionScreen
import com.example.ui.screens.VoiceStudioScreen
import com.example.ui.theme.PlusJakartaFontFamily
import com.example.ui.theme.SenseiPinguiTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private enum class AppTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    DOJO("dojo", "Dojo", Icons.Filled.Home, Icons.Outlined.Home),
    LIBRARY("library", "Biblioteca", Icons.AutoMirrored.Filled.LibraryBooks, Icons.AutoMirrored.Outlined.LibraryBooks),
    PLAN("plan", "Plan", Icons.AutoMirrored.Filled.EventNote, Icons.AutoMirrored.Outlined.EventNote),
    STUDY("study", "Estudiar", Icons.Filled.School, Icons.Outlined.School),
    BACKUP("backup", "Respaldo", Icons.Filled.Backup, Icons.Outlined.Backup)
}

class MainActivity : ComponentActivity() {
    private val appContainer by lazy { AppContainer.getInstance(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cleanupLegacySupertonicModelsAsync(applicationContext)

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

    private fun cleanupLegacySupertonicModelsAsync(appContext: Context) {
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching {
                val modelsDir = File(appContext.filesDir, "supertonic3")
                if (modelsDir.exists()) {
                    modelsDir.deleteRecursively()
                }
                val legacyCrashFile = File(appContext.filesDir, "last_crash_report.txt")
                if (legacyCrashFile.exists()) {
                    legacyCrashFile.delete()
                }
                val legacyPrefs = listOf(
                    "supertonic_reader_prefs",
                    "supertonic_crash_reporter_prefs"
                )
                legacyPrefs.forEach { prefsName ->
                    appContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                        .edit()
                        .clear()
                        .apply()
                    appContext.deleteSharedPreferences(prefsName)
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
    var guidedClassLaunchArgs by remember { mutableStateOf<Pair<Long, AiPersonality>?>(null) }
    var showPersonalitySheet by remember { mutableStateOf(false) }
    var showColorPaletteSheet by remember { mutableStateOf(false) }
    var showPenguinWardrobe by remember { mutableStateOf(false) }
    var showNewTopicDialog by remember { mutableStateOf(false) }
    var showConnectivityDialog by remember { mutableStateOf(false) }
    var showDiagnosticLogsDialog by remember { mutableStateOf(false) }
    var showStatisticsScreen by remember { mutableStateOf(false) }
    var showVoiceStudioScreen by remember { mutableStateOf(false) }

    val topics by viewModel.topics.collectAsStateWithLifecycle()
    val selectedTopicIds by viewModel.selectedTopicIds.collectAsStateWithLifecycle()
    val pdfsWithTopics by viewModel.pdfsWithTopics.collectAsStateWithLifecycle()
    val allQuestions by viewModel.allQuestions.collectAsStateWithLifecycle()
    val errorHistory by viewModel.errorHistory.collectAsStateWithLifecycle()
    val recentSessions by viewModel.recentSessions.collectAsStateWithLifecycle()
    val studyPlanOverview by viewModel.studyPlanOverview.collectAsStateWithLifecycle()
    val penguinExams by viewModel.penguinExams.collectAsStateWithLifecycle()
    val notificationSettings by viewModel.notificationSettings.collectAsStateWithLifecycle()
    val penguinState by viewModel.penguinState.collectAsStateWithLifecycle()
    val storageStats by viewModel.storageStats.collectAsStateWithLifecycle()
    val activeProgress by viewModel.activeBatchProgress.collectAsStateWithLifecycle()
    val quotaSnapshot by viewModel.quotaSnapshot.collectAsStateWithLifecycle()
    val failedBatchCountsByPdf by viewModel.failedBatchCountsByPdf.collectAsStateWithLifecycle()
    val importQueue by viewModel.importQueue.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val studyState by viewModel.studyState.collectAsStateWithLifecycle()
    val liveOralState by viewModel.liveOralState.collectAsStateWithLifecycle()
    val pdfViewerState by viewModel.pdfViewerState.collectAsStateWithLifecycle()
    val diagnosticLogs by viewModel.diagnosticLogs.collectAsStateWithLifecycle()
    val bannerMessage by viewModel.bannerMessage.collectAsStateWithLifecycle()
    val backupBusy by viewModel.backupBusy.collectAsStateWithLifecycle()
    val backupStatus by viewModel.backupStatus.collectAsStateWithLifecycle()
    val exportPreview by viewModel.exportPreview.collectAsStateWithLifecycle()
    val activeTopicsCoverage by viewModel.activeTopicsCoverageSummary.collectAsStateWithLifecycle()
    val topicCoverageSummaries by viewModel.topicCoverageSummaries.collectAsStateWithLifecycle()
    val libraryCoverageSummary by viewModel.libraryCoverageSummary.collectAsStateWithLifecycle()
    val pdfCoverageSummaries by viewModel.pdfCoverageSummaries.collectAsStateWithLifecycle()
    val conceptSectionsByPdf by viewModel.conceptSectionsByPdf.collectAsStateWithLifecycle()
    val conceptMapSectionStatsByPdf by viewModel.conceptMapSectionStatsByPdf.collectAsStateWithLifecycle()
    val conceptRegenStagingByPdf by viewModel.conceptRegenStagingByPdf.collectAsStateWithLifecycle()
    val conceptDiagnosticsByPdf by viewModel.conceptDiagnosticsByPdf.collectAsStateWithLifecycle()
    val activeConceptMapProgress by viewModel.activeConceptMapProgress.collectAsStateWithLifecycle()
    val conceptsByPdf by viewModel.conceptsByPdf.collectAsStateWithLifecycle()
    val ocrSnapshotsByPdf by viewModel.ocrSnapshotsByPdf.collectAsStateWithLifecycle()
    val activeOcrProgress by viewModel.activeOcrProgress.collectAsStateWithLifecycle()
    val smartReviewSummaries by viewModel.smartReviewSummaries.collectAsStateWithLifecycle()
    val smartReviewReminderSettings by viewModel.smartReviewReminderSettings.collectAsStateWithLifecycle()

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
            onPetPenguin = viewModel::petPenguinHappy,
            onRenamePenguin = viewModel::renamePenguin,
            onToggleSoundMute = viewModel::togglePenguinSoundMute,
            onToggleAnimations = viewModel::setPenguinAnimationsEnabled,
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
                onSelectPersonality = viewModel::setPersonality,
                onSetProfanityIntensity = viewModel::setProfanityIntensity,
                onSetSyncVoice = viewModel::setSyncVoiceWithPersonality,
                onSetMarcoWaterJokeEnabled = viewModel::setMarcoWaterJokeEnabled,
                onOpenVoiceStudio = {
                    showPersonalitySheet = false
                    showVoiceStudioScreen = true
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
            val navItems = remember {
                AppTab.entries.map { tab ->
                    FloatingNavItem(
                        tab = tab,
                        route = tab.route,
                        label = tab.label,
                        selectedIcon = tab.selectedIcon,
                        unselectedIcon = tab.unselectedIcon
                    )
                }
            }

            val isFullScreenChat = currentTab == AppTab.STUDY &&
                studyState.isActive &&
                studyState.mode == StudyMode.TUTOR_CHAT &&
                !showStatisticsScreen &&
                !showVoiceStudioScreen

            JapaneseDojoBackdrop(modifier = Modifier.fillMaxSize()) {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = Color.Transparent,
                    contentWindowInsets = if (isFullScreenChat) WindowInsets.statusBars else WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = {
                        if (!useNavigationRail && !isFullScreenChat && !showStatisticsScreen && !showVoiceStudioScreen) {
                            FloatingSenseiBottomBar(
                                items = navItems,
                                selectedTab = currentTab,
                                onSelectTab = { currentTab = it }
                            )
                        }
                    }
                ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useNavigationRail) {
                        NavigationRail(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)) {
                            AppTab.entries.forEach { tab ->
                                val selected = currentTab == tab
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { currentTab = tab },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = tab.label,
                                            fontFamily = PlusJakartaFontFamily,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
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
                                onOpenGuidedClass = { topicId, tutor ->
                                    guidedClassLaunchArgs = topicId to tutor
                                },
                                onOpenStatistics = { showStatisticsScreen = true },
                                activeTopicsCoverage = activeTopicsCoverage,
                                topicCoverageSummaries = topicCoverageSummaries,
                                smartReviewDueCount = smartReviewSummaries.sumOf { it.dueCount },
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
                                quotaSnapshot = quotaSnapshot,
                                failedBatchCountsByPdf = failedBatchCountsByPdf,
                                onRetryFailedBatches = viewModel::retryFailedBatches,
                                libraryCoverageSummary = libraryCoverageSummary,
                                pdfCoverageSummaries = pdfCoverageSummaries,
                                conceptSectionsByPdf = conceptSectionsByPdf,
                                conceptMapSectionStatsByPdf = conceptMapSectionStatsByPdf,
                                conceptRegenStagingByPdf = conceptRegenStagingByPdf,
                                conceptDiagnosticsByPdf = conceptDiagnosticsByPdf,
                                activeConceptMapProgress = activeConceptMapProgress,
                                conceptsByPdf = conceptsByPdf,
                                onGenerateConceptMap = viewModel::generateConceptMapForPdf,
                                onPauseConceptMap = viewModel::pauseConceptMapForPdf,
                                onRetryFailedConceptSections = viewModel::retryFailedConceptMapSections,
                                onRegenerateConceptMap = viewModel::regenerateConceptMapForPdf,
                                onRetryFailedRegenSections = viewModel::retryFailedRegenConceptSections,
                                onApplyPartialRegen = viewModel::applyPartialRegenConceptMap,
                                onDiscardRegenDraft = viewModel::discardRegenConceptMap,
                                ocrSnapshotsByPdf = ocrSnapshotsByPdf,
                                activeOcrProgress = activeOcrProgress,
                                onRequestOcrCostEstimate = viewModel::estimatePdfOcrCost,
                                onStartPageOcr = viewModel::startPdfPageOcr,
                                onPausePageOcr = viewModel::pausePdfPageOcr,
                                onScanDeletedPdfLeftovers = viewModel::scanDeletedPdfLeftovers,
                                onCleanDeletedPdfLeftovers = viewModel::cleanDeletedPdfLeftovers,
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

                            AppTab.STUDY -> if (
                                studyState.isActive &&
                                studyState.mode == StudyMode.ACTIVE_STUDY &&
                                studyState.retryErrorEntryId == null &&
                                studyState.completedSessionSummary == null
                            ) {
                                FreeRecallHost(
                                    appContainer = appContainer,
                                    initialSelectedTopicIds = studyState.selectedTopicIds,
                                    onOpenLibrary = {
                                        viewModel.exitStudySession()
                                        currentTab = AppTab.LIBRARY
                                    },
                                    onOpenPersonalitySheet = { showPersonalitySheet = true },
                                    onOpenConnectivityDialog = { showConnectivityDialog = true },
                                    onPenguinReact = viewModel::notifyPenguinFromFreeRecall,
                                    onExit = {
                                        viewModel.exitStudySession()
                                        currentTab = AppTab.DOJO
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else StudySessionScreen(
                                studyState = studyState,
                                liveOralState = liveOralState,
                                preferences = preferences,
                                topics = topics,
                                isOnline = isOnline,
                                onUpdateAnswer = viewModel::updateUserAnswer,
                                onSelectMcOption = viewModel::selectMultipleChoiceOption,
                                onEvaluateAnswer = viewModel::evaluateCurrentAnswer,
                                onReportBadQuestion = viewModel::reportCurrentQuestionBad,
                                onUpdateFollowUp = viewModel::updateFollowUpAnswer,
                                onSubmitFollowUp = viewModel::submitFollowUpChallenge,
                                onSkipMiniChallenge = viewModel::skipMiniChallenge,
                                onFlipFlashcard = viewModel::flipFlashcard,
                                onRateFlashcard = viewModel::recordFlashcardRating,
                                onRateNotebookFlashcard = viewModel::recordNotebookFlashcardRating,
                                onGenerateMoreFlashcards = viewModel::generateMoreNotebookFlashcards,
                                onOpenPdfAtPage = viewModel::openPdfViewerAtPage,
                                onFinishSessionEarly = viewModel::finishCurrentSession,
                                onNextQuestion = viewModel::nextQuestion,
                                onToggleMultimedia = viewModel::toggleMultimediaPanel,
                                onRequestAiDiagramImage = viewModel::requestAiDiagramImage,
                                onToggleVideoPlay = viewModel::toggleInteractiveVideoPlay,
                                onAnswerVideoCheckpoint = viewModel::answerVideoCheckpoint,
                                onSelectVideoStep = viewModel::selectVideoStep,
                                onSelectVoiceProfile = viewModel::selectTutorByVoice,
                                onStartLiveOral = viewModel::startLiveOralExamConnection,
                                onStopLiveOral = viewModel::stopLiveOralExamConnection,
                                onToggleLiveMicMute = viewModel::toggleLiveMicMute,
                                onSendLiveNudge = viewModel::sendLiveOralNudge,
                                onRecordLiveOralTurn = viewModel::recordLiveOralTurn,
                                onFinishLiveOralExam = viewModel::finishLiveOralExamSession,
                                onSelectTutorPersonality = viewModel::selectTutorComplete,
                                onUpdateChatInput = viewModel::updateChatInput,
                                onSendChatMessage = { prompt -> viewModel.sendTutorChatMessage(overridePrompt = prompt) },
                                onRetryChatMessage = { errId, prompt ->
                                    viewModel.sendTutorChatMessage(overridePrompt = prompt, retryErrorMessageId = errId)
                                },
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
                                smartReviewSummaries = smartReviewSummaries,
                                smartReviewReminderSettings = smartReviewReminderSettings,
                                onStartSmartReviewAll = { viewModel.startSmartReviewQuickSession(null) },
                                onStartSmartReviewTopic = { topicId ->
                                    viewModel.startSmartReviewQuickSession(setOf(topicId))
                                },
                                onRecordCamilaTimedScore = viewModel::recordCamilaTimedChallengeScore,
                                onReturnToSmartReviewHub = viewModel::returnToSmartReviewHub,
                                onSetTopicExamDate = viewModel::setTopicExamDate,
                                onUpdateSmartReviewReminder = viewModel::updateSmartReviewReminderSettings,
                                onGradeSmartReviewOpenItem = viewModel::gradeSmartReviewOpenItem,
                                modifier = Modifier.fillMaxWidth()
                            )

                            AppTab.BACKUP -> BackupAndSettingsScreen(
                                storageStats = storageStats,
                                preferences = preferences,
                                backupBusy = backupBusy,
                                backupStatus = backupStatus,
                                onDismissBackupStatus = viewModel::clearBackupStatus,
                                exportPreview = exportPreview,
                                isOnline = isOnline,
                                onPrepareExportPreview = viewModel::prepareExportPreview,
                                onExportBackup = viewModel::exportBackup,
                                onRestoreBackup = viewModel::restoreBackup,
                                onSelectCountryTheme = viewModel::setCountryTheme,
                                onOpenPaletteSheet = { showColorPaletteSheet = true },
                                onOpenPersonalitySheet = { showPersonalitySheet = true },
                                onOpenVoiceStudio = { showVoiceStudioScreen = true },
                                onOpenDiagnosticLogs = { showDiagnosticLogsDialog = true },
                                onSetGeminiRpmLimit = viewModel::setGeminiRpmLimit,
                                penguinAnimationsEnabled = penguinState.animationsEnabled,
                                onTogglePenguinAnimations = viewModel::setPenguinAnimationsEnabled,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
            }

            if (showStatisticsScreen) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    StatisticsScreen(
                        topics = topics,
                        pdfsWithTopics = pdfsWithTopics,
                        questions = allQuestions,
                        studyPlanOverview = studyPlanOverview,
                        onBack = { showStatisticsScreen = false },
                        onReviewWeakestTopics = { weakestIds ->
                            showStatisticsScreen = false
                            viewModel.startSmartReviewQuickSession(weakestIds)
                            currentTab = AppTab.STUDY
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(WindowInsets.safeDrawing)
                    )
                }
            }

            if (showVoiceStudioScreen) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    VoiceStudioScreen(
                        profanityIntensity = preferences.profanityIntensity,
                        onBack = { showVoiceStudioScreen = false },
                        modifier = Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(WindowInsets.safeDrawing)
                    )
                }
            }

            guidedClassLaunchArgs?.let { (targetTopicId, initialTutor) ->
                GuidedClassHost(
                    appContainer = appContainer,
                    initialSelectedTopicIds = setOf(targetTopicId),
                    initialTutor = initialTutor,
                    onLaunchOralExam = { topicId ->
                        guidedClassLaunchArgs = null
                        viewModel.startStudySession(StudyMode.LIVE_ORAL_EXAM, overrideTopicIds = setOf(topicId))
                        currentTab = AppTab.STUDY
                    },
                    onLaunchActiveStudy = { topicId ->
                        guidedClassLaunchArgs = null
                        viewModel.startStudySession(StudyMode.ACTIVE_STUDY, overrideTopicIds = setOf(topicId))
                        currentTab = AppTab.STUDY
                    },
                    onOpenLibrary = {
                        guidedClassLaunchArgs = null
                        currentTab = AppTab.LIBRARY
                    },
                    onExit = { guidedClassLaunchArgs = null }
                )
            }

            if (pdfViewerState.pdf != null) {
                com.example.ui.screens.OfflinePdfViewerDialog(
                    state = pdfViewerState,
                    onPageChange = viewModel::loadPdfViewerPage,
                    onDismiss = viewModel::closePdfViewer
                )
            }
        }
    }
}
