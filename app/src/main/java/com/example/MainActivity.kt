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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.ai.configureAppCheck
import com.example.data.local.UserStudyPreferences
import com.example.model.AuthUserState
import com.example.model.StudyMode
import com.example.ui.SenseiViewModel
import com.example.ui.components.ColorPaletteSheet
import com.example.ui.components.CreateTopicDialog
import com.example.ui.components.DiagnosticLogsDialog
import com.example.ui.components.LocalPenguinMascotActions
import com.example.ui.components.LocalPenguinMascotState
import com.example.ui.components.OfflineCapabilitiesDialog
import com.example.ui.components.PenguinMascotActions
import com.example.ui.components.PenguinWardrobeSheet
import com.example.ui.components.PersonalityAndVoiceSheet
import com.example.ui.screens.AuthGateScreen
import com.example.ui.screens.BackupAndSettingsScreen
import com.example.ui.screens.DojoHomeScreen
import com.example.ui.screens.PdfVaultScreen
import com.example.ui.screens.StudySessionScreen
import com.example.ui.theme.SenseiPinguiTheme

private enum class AppTab(val route: String, val label: String, val icon: ImageVector) {
    DOJO("dojo", "Dojo", Icons.Default.Home),
    LIBRARY("library", "Biblioteca", Icons.Default.MenuBook),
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
            val authState by viewModel.authState.collectAsStateWithLifecycle()

            SenseiPinguiTheme(colorPalette = preferences.colorPalette) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    if (!authState.hasChosenSessionMode) {
                        AuthGateScreen(
                            authState = authState,
                            onGoogleSignIn = viewModel::signInWithGoogle,
                            onContinueAsGuest = viewModel::continueAsGuest
                        )
                    } else {
                        key(authState.uid ?: "guest") {
                            SenseiPinguiApp(
                                viewModel = viewModel,
                                preferences = preferences,
                                authState = authState
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SenseiPinguiApp(
    viewModel: SenseiViewModel,
    preferences: UserStudyPreferences,
    authState: AuthUserState
) {
    val context = LocalContext.current
    var currentTab by remember { mutableStateOf(AppTab.DOJO) }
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
    val penguinState by viewModel.penguinState.collectAsStateWithLifecycle()
    val storageStats by viewModel.storageStats.collectAsStateWithLifecycle()
    val activeProgress by viewModel.activeBatchProgress.collectAsStateWithLifecycle()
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
            onFeedPenguin = viewModel::feedPenguin,
            onCareForPenguin = viewModel::careForPenguin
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
                isSignedInWithGoogle = authState.isSignedIn,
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
                            "Soy Toshiro. Aquí no hay lugar para excusas: responde con rigor o señalaré tu falta de preparación al instante."
                        com.example.model.TtsVoiceProfile.ANALYTIC_REVIEWER ->
                            "Hola, soy Sofi. Vamos a repasar cada concepto paso a paso hasta que lo domines con calma."
                        com.example.model.TtsVoiceProfile.RAPID_COACH ->
                            "Qué tal, soy Marco. Vamos con ritmo: valida lo que ya sabes y ataca lo que falta."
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

            Scaffold(
                modifier = Modifier.fillMaxSize(),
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
                                authState = authState,
                                errorHistory = errorHistory,
                                recentSessions = recentSessions,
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
                                onOpenAccountActions = { currentTab = AppTab.BACKUP },
                                onOpenConnectivityDialog = { showConnectivityDialog = true },
                                onOpenLibraryTab = { currentTab = AppTab.LIBRARY },
                                onMarkErrorResolved = viewModel::markErrorResolved,
                                modifier = Modifier.fillMaxWidth()
                            )

                            AppTab.LIBRARY -> PdfVaultScreen(
                                pdfsWithTopics = pdfsWithTopics,
                                topics = topics,
                                storageStats = storageStats,
                                activeProgress = activeProgress,
                                isOnline = isOnline,
                                pdfViewerState = pdfViewerState,
                                onImportPdfs = viewModel::importPdfs,
                                onRetryBatch = viewModel::retryPausedBatch,
                                onUpdatePdfTopics = viewModel::updatePdfTopics,
                                onDeletePdf = viewModel::deletePdf,
                                onOpenPdfViewer = viewModel::openPdfViewer,
                                onLoadViewerPage = viewModel::loadPdfViewerPage,
                                onClosePdfViewer = viewModel::closePdfViewer,
                                onOpenNewTopicDialog = { showNewTopicDialog = true },
                                onOpenDiagnosticLogs = { showDiagnosticLogsDialog = true },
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
                                onRecordFlashcard = viewModel::recordFlashcardResult,
                                onNextQuestion = viewModel::nextQuestion,
                                onToggleMultimedia = viewModel::toggleMultimediaPanel,
                                onRequestAiDiagramImage = viewModel::requestAiDiagramImage,
                                onToggleVideoPlay = viewModel::toggleInteractiveVideoPlay,
                                onAnswerVideoCheckpoint = viewModel::answerVideoCheckpoint,
                                onSelectVideoStep = viewModel::selectVideoStep,
                                onToggleSpeak = viewModel::toggleSpeakMessage,
                                onSelectVoiceProfile = viewModel::setVoiceProfile,
                                onStartLiveOral = viewModel::startLiveOralExamConnection,
                                onStopLiveOral = viewModel::stopLiveOralExamConnection,
                                onToggleLiveMicMute = viewModel::toggleLiveMicMute,
                                onSendLiveNudge = viewModel::sendLiveOralNudge,
                                onRecordLiveOralTurn = viewModel::recordLiveOralTurn,
                                onFinishLiveOralExam = viewModel::finishLiveOralExamSession,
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
                                authState = authState,
                                backupBusy = backupBusy,
                                exportPreview = exportPreview,
                                isOnline = isOnline,
                                onPrepareExportPreview = viewModel::prepareExportPreview,
                                onExportBackup = viewModel::exportBackup,
                                onRestoreBackup = viewModel::restoreBackup,
                                onGoogleSignIn = viewModel::signInWithGoogle,
                                onSignOut = { viewModel.signOutToAccountChooser(context) },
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
    }
}
