package com.example.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.ai.GeminiQuotaSnapshot
import com.example.data.ai.GeminiRateLimiterQueue
import com.example.data.ai.LiveOralExamUiState
import com.example.data.backup.BackupExportSummary
import com.example.data.local.ConceptCoverageSummary
import com.example.data.local.ConceptEntity
import com.example.data.local.ConceptMasteryState
import com.example.data.local.ErrorHistoryEntity
import com.example.data.local.NotebookFlashcardEntity
import com.example.data.local.OrphanContentFilter
import com.example.data.local.PdfChunkEntity
import com.example.data.local.PdfConceptSectionEntity
import com.example.data.local.PdfDocumentEntity
import com.example.data.local.PdfTopicCrossRef
import com.example.data.local.PdfWithTopics
import com.example.data.local.SenseiDao
import com.example.data.local.StudyQuestionEntity
import com.example.data.local.StudySessionEntity
import com.example.data.local.TopicEntity
import com.example.ui.guidedclass.GuidedClassProgressStore
import com.example.data.local.UserStudyPreferences
import com.example.data.util.AppDiagnosticLogger
import com.example.data.util.DiagnosticLogEntry
import com.example.data.util.ErrorMemoryHelper
import com.example.data.pdf.ConceptMapGenerator
import com.example.data.pdf.ConceptMapPdfDiagnostics
import com.example.data.pdf.ConceptMapPdfSectionStats
import com.example.data.pdf.ConceptMapProgress
import com.example.data.pdf.ConceptMapRegenStagingStatus
import com.example.data.pdf.PdfBatchOutcome
import com.example.data.pdf.PdfContextRetriever
import com.example.data.pdf.PdfIndexingWorkScheduler
import com.example.data.pdf.PdfOcrCostEstimate
import com.example.data.pdf.PdfOcrPdfStatusSnapshot
import com.example.data.pdf.PdfOcrRunProgress
import com.example.data.pdf.PdfVaultManager
import com.example.data.pdf.RetrievedPdfContext
import com.example.model.AiPersonality
import com.example.model.AppColorPalette
import com.example.model.CountryTheme
import com.example.model.EvaluationFeedback
import com.example.model.FlashcardRating
import com.example.model.InteractiveVisualGuide
import com.example.model.PdfBatchProgress
import com.example.model.PdfQueueStatus
import com.example.model.PdfStatus
import com.example.model.PenguinAccessory
import com.example.model.PenguinExamReminder
import com.example.model.PenguinHat
import com.example.model.PenguinMascotState
import com.example.model.PenguinNotificationSettings
import com.example.model.PenguinOutfit
import com.example.model.PenguinPhraseBank
import com.example.model.PenguinReactionMood
import com.example.model.PenguinScarf
import com.example.model.PenguinSoundEffect
import com.example.model.PenguinSoundSettings
import com.example.model.SmartReviewReminderSettings
import com.example.model.SmartReviewScheduler
import com.example.model.SpacedRepetitionPlanner
import com.example.model.StorageStats
import com.example.model.StudyMode
import com.example.model.StudyPlanOverview
import com.example.model.TopicSmartReviewSummary
import com.example.model.TtsVoiceProfile
import com.example.model.TutorChatMessage
import com.example.model.TutorExplanationTemplates
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

data class StudySessionUiState(
    val isActive: Boolean = false,
    val mode: StudyMode = StudyMode.ACTIVE_STUDY,
    val selectedTopicIds: Set<Long> = emptySet(),
    val questions: List<StudyQuestionEntity> = emptyList(),
    val currentIndex: Int = 0,
    val userAnswer: String = "",
    val selectedOptionIndex: Int? = null,
    val isEvaluating: Boolean = false,
    val feedback: EvaluationFeedback? = null,
    val followUpAnswer: String = "",
    val followUpCheckedMessage: String? = null,
    val flashcardFlipped: Boolean = false,
    val flashcardRetryCounts: Map<Long, Int> = emptyMap(),
    val examAnswersCorrect: Map<Long, Boolean> = emptyMap(),
    val completedSessionSummary: StudySessionEntity? = null,
    val failedTopicIdsInSession: Set<Long> = emptySet(),
    // Embedded multimedia studio
    val multimediaOpen: Boolean = false,
    val visualGuideLoading: Boolean = false,
    val visualGuide: InteractiveVisualGuide? = null,
    val generatedDiagramBitmap: Bitmap? = null,
    val imageGenLoading: Boolean = false,
    val imageGenError: String? = null,
    val currentVideoStepIdx: Int = 0,
    val isVideoPlaying: Boolean = false,
    val checkpointSelectedOption: Int? = null,
    val checkpointBranchFeedback: String? = null,
    // Reward deduplication inside session + lesson 0..10 grading
    val attemptId: String = UUID.randomUUID().toString(),
    val lessonGradeOutOf10: Float? = null,
    val lessonFishEarned: Int = 0,
    val completionRewardGranted: Boolean = false,
    val rewardedQuestionIds: Set<Long> = emptySet(),
    val rewardedFollowUpIds: Set<Long> = emptySet(),
    val rewardedCheckpointKeys: Set<String> = emptySet(),
    // PDF-grounded Tutor Chat
    val chatMessages: List<TutorChatMessage> = emptyList(),
    val chatInput: String = "",
    val isChatReplying: Boolean = false,
    val activePdfContextSummary: String = "",
    val activePdfContextShortSummary: String = "",
    val retryErrorEntryId: Long? = null,
    val preReviewReminder: String = "",
    // Infinite Exam & NotebookLM Flashcards state
    val isGeneratingBatch: Boolean = false,
    val batchNumber: Int = 1,
    val batchStatusNotice: String = "",
    val miniChallengeSkipped: Boolean = false,
    val notebookFlashcards: List<NotebookFlashcardEntity> = emptyList(),
    val notebookFlashcardIndex: Int = 0,
    val notebookFlashcardRetryCounts: Map<Long, Int> = emptyMap()
)

private data class PenguinTransientReaction(
    val mood: PenguinReactionMood = PenguinReactionMood.IDLE,
    val message: String? = null,
    val nonce: Long = 0L
)

data class PdfViewerState(
    val pdf: PdfDocumentEntity? = null,
    val currentPage: Int = 0,
    val bitmap: Bitmap? = null,
    val isLoading: Boolean = false,
    val extractedChunks: List<PdfChunkEntity> = emptyList()
)

data class PdfImportQueueItem(
    val queueKey: String,
    val fileName: String,
    val sourceUri: Uri? = null,
    val pdfId: Long? = null,
    val topicIds: List<Long> = emptyList(),
    val createTopicPerPdf: Boolean = false,
    val startPage: Int? = null,
    val endPage: Int? = null,
    val useAiIndexing: Boolean = true,
    val status: PdfQueueStatus = PdfQueueStatus.QUEUED,
    val currentBatch: Int = 0,
    val totalBatches: Int = 1,
    val retryAttempt: Int = 0,
    val statusDetail: String = "En cola para procesar...",
    val errorMessage: String? = null
)

class SenseiViewModel(private val container: AppContainer) : ViewModel() {

    private val dao = container.dao
    private val prefs = container.preferences
    private val ai = container.aiService
    private val liveOral = container.liveOralExamManager
    private val vault = container.pdfVault
    private val conceptGenerator = container.conceptMapGenerator
    private val pageOcrStore = container.pageOcrStore
    private val ocrProcessor = container.pageOcrProcessor
    private val contextRetriever = container.contextRetriever
    private val penguinSound = container.penguinSoundManager
    private val backup = container.backupManager
    private val network = container.networkMonitor
    private val scannedOcrSignatureByPdf = ConcurrentHashMap<Long, String>()

    val soundSettings: StateFlow<PenguinSoundSettings> = prefs.soundSettingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, PenguinSoundSettings())

    val penguinExams: StateFlow<List<PenguinExamReminder>> = prefs.penguinExamsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val notificationSettings: StateFlow<PenguinNotificationSettings> = prefs.notificationSettingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PenguinNotificationSettings())

    private val rawTopicsFlow = dao.observeTopics()
    private val rawCrossRefsFlow = dao.observeAllCrossRefs()
    private val rawQuestionsFlow = dao.observeAllQuestions()
    private val rawNotebookFlashcardsFlow = dao.observeAllNotebookFlashcards()
    private val rawErrorHistoryFlow = dao.observeErrorHistory()

    val pdfsWithTopics: StateFlow<List<PdfWithTopics>> = dao.observePdfsWithTopics()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val existingPdfIdsFlow = pdfsWithTopics.map { list ->
        list.map { it.pdf.id }.toSet()
    }

    private val visibleTopicFilterState = combine(
        combine(rawTopicsFlow, existingPdfIdsFlow, rawCrossRefsFlow) { topicList, pdfIds, crossRefs ->
            Triple(topicList, pdfIds, crossRefs)
        },
        combine(rawQuestionsFlow, rawNotebookFlashcardsFlow, rawErrorHistoryFlow) { qs, cards, errs ->
            Triple(qs, cards, errs)
        }
    ) { (topicList, pdfIds, crossRefs), (qs, cards, errs) ->
        val visible = OrphanContentFilter.filterVisibleTopics(
            topics = topicList,
            existingPdfIds = pdfIds,
            crossRefs = crossRefs,
            questions = qs,
            flashcards = cards,
            errors = errs
        )
        val hiddenIds = topicList.map { it.id }.toSet() - visible.map { it.id }.toSet()
        visible to hiddenIds
    }

    val topics: StateFlow<List<TopicEntity>> = visibleTopicFilterState
        .map { (visible, _) -> visible }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val errorHistory: StateFlow<List<ErrorHistoryEntity>> = combine(
        rawErrorHistoryFlow,
        existingPdfIdsFlow
    ) { errors, existingIds ->
        OrphanContentFilter.filterErrors(errors, existingIds)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentSessions: StateFlow<List<StudySessionEntity>> = dao.observeRecentSessions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allQuestions: StateFlow<List<StudyQuestionEntity>> = combine(
        rawQuestionsFlow,
        existingPdfIdsFlow
    ) { questions, existingIds ->
        OrphanContentFilter.filterQuestions(questions, existingIds)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val preferences: StateFlow<UserStudyPreferences> = prefs.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserStudyPreferences())

    val studyPlanOverview: StateFlow<StudyPlanOverview> = combine(
        topics,
        allQuestions,
        preferences
    ) { topicList, questionList, userPrefs ->
        SpacedRepetitionPlanner.buildStudyPlanOverview(
            topics = topicList,
            questions = questionList,
            examDateMillis = userPrefs.examDateMillis,
            examTitle = userPrefs.examTitle,
            dailyTargetMinutes = userPrefs.dailyStudyMinutes,
            completedDayKeys = userPrefs.completedPlanDays
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StudyPlanOverview())

    private val _lastPenguinRewardNotice = MutableStateFlow<String?>(null)
    private val _penguinReaction = MutableStateFlow(PenguinTransientReaction())
    private val _wokenUpThisSession = MutableStateFlow(false)
    private val _isLiveOralSpeaking = MutableStateFlow(false)
    private var liveOralAttemptId: String = UUID.randomUUID().toString()
    private var marcoWaterJokeUsedInChat: Boolean = false
    private var lastPenguinPhrase: String? = null

    private fun pickNonRepeatingPhrase(candidates: List<String>): String {
        val chosen = PenguinPhraseBank.pickNonRepeating(candidates, lastPenguinPhrase)
        lastPenguinPhrase = chosen
        return chosen
    }

    val penguinState: StateFlow<PenguinMascotState> = combine(
        prefs.penguinMascotFlow,
        _lastPenguinRewardNotice,
        _penguinReaction,
        studyPlanOverview,
        _wokenUpThisSession
    ) { mascot, notice, reaction, plan, wokenUp ->
        val todayKey = SpacedRepetitionPlanner.todayDateKey()
        val effectiveSleeping = mascot.isSleeping && !wokenUp
        val hoursSinceLastStudy = if (mascot.lastStudyTimestamp > 0L) {
            ((System.currentTimeMillis() - mascot.lastStudyTimestamp) / 3_600_000L).toInt()
        } else 0
        val isYawning = !effectiveSleeping && !wokenUp && hoursSinceLastStudy in 18..35
        val effectiveMood: PenguinReactionMood
        val effectiveMessage: String?
        if (reaction.mood != PenguinReactionMood.IDLE && !reaction.message.isNullOrBlank()) {
            effectiveMood = reaction.mood
            effectiveMessage = reaction.message
        } else {
            effectiveMood = when {
                effectiveSleeping -> PenguinReactionMood.SLEEPING
                isYawning -> PenguinReactionMood.YAWNING
                mascot.lostStreakDaysNotice > 0 -> PenguinReactionMood.SAD_GENTLE
                mascot.isHungry -> PenguinReactionMood.STUDY_REMINDER
                plan.totalDueCards > 0 -> PenguinReactionMood.STUDY_REMINDER
                else -> PenguinReactionMood.IDLE
            }
            effectiveMessage = when {
                effectiveSleeping -> PenguinPhraseBank.sleepPhrases.first()
                isYawning -> PenguinPhraseBank.yawnPhrases.first()
                mascot.lostStreakDaysNotice > 0 ->
                    PenguinPhraseBank.gentleStreakLostPhrase(mascot.lostStreakDaysNotice)
                mascot.isHungry -> "¡Tengo hambre! Completa una lección para darme pescaditos 🐟"
                plan.totalDueCards > 0 && mascot.lastStudyDayKey != todayKey ->
                    "Recordatorio de estudio: tienes ${plan.totalDueCards} tarjetas pendientes hoy. ¡Mantén tu racha!"
                plan.totalDueCards > 0 ->
                    "Quedan ${plan.totalDueCards} tarjetas por repasar hoy. ¡Tú puedes!"
                else -> "¡Tócame o mantenme presionado para jugar!"
            }
        }
        mascot.copy(
            isSleeping = effectiveSleeping,
            reactionMood = effectiveMood,
            reactionMessage = effectiveMessage,
            reactionNonce = reaction.nonce,
            lastRewardNotice = notice
        )
    }.combine(_isLiveOralSpeaking) { mascot, oralSpeaking ->
        mascot.copy(isAudioSpeaking = oralSpeaking)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, PenguinMascotState())

    val liveOralState: StateFlow<LiveOralExamUiState> = liveOral.uiState
    val activeBatchProgress: StateFlow<Map<Long, PdfBatchProgress>> = vault.activeProgress
    val activeConceptMapProgress: StateFlow<Map<Long, ConceptMapProgress>> = conceptGenerator.activeProgress
    val quotaSnapshot: StateFlow<GeminiQuotaSnapshot> = container.rateLimiterQueue.quotaSnapshot
    val failedBatchCountsByPdf: StateFlow<Map<Long, Int>> = dao.observeFailedChunkCountsByPdf()
        .map { counts -> counts.associate { it.pdfId to it.failedCount } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val allConcepts: StateFlow<List<ConceptEntity>> = dao.observeAllConcepts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allNotebookFlashcards: StateFlow<List<NotebookFlashcardEntity>> = combine(
        rawNotebookFlashcardsFlow,
        existingPdfIdsFlow
    ) { cards, existingIds ->
        OrphanContentFilter.filterFlashcards(cards, existingIds)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allCrossRefs: StateFlow<List<PdfTopicCrossRef>> = rawCrossRefsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val smartReviewReminderSettings: StateFlow<SmartReviewReminderSettings> =
        prefs.smartReviewReminderSettingsFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SmartReviewReminderSettings())

    val smartReviewSummaries: StateFlow<List<TopicSmartReviewSummary>> = combine(
        topics,
        allConcepts,
        allCrossRefs,
        allQuestions,
        allNotebookFlashcards
    ) { topicList, conceptList, crossRefs, questionList, flashcardList ->
        SmartReviewScheduler.groupPendingConceptsByTopic(
            topics = topicList,
            concepts = conceptList,
            crossRefs = crossRefs,
            savedQuestions = questionList,
            savedFlashcards = flashcardList
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val conceptsByPdf: StateFlow<Map<Long, List<ConceptEntity>>> = allConcepts
        .map { list -> list.groupBy { it.pdfId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val pdfCoverageSummaries: StateFlow<Map<Long, ConceptCoverageSummary>> = conceptsByPdf
        .map { grouped -> grouped.mapValues { (_, list) -> summarizeConcepts(list) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val libraryCoverageSummary: StateFlow<ConceptCoverageSummary> = allConcepts
        .map { list -> summarizeConcepts(list) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ConceptCoverageSummary())

    val topicCoverageSummaries: StateFlow<Map<Long, ConceptCoverageSummary>> = combine(
        topics,
        pdfsWithTopics,
        conceptsByPdf
    ) { topicList, pdfList, groupedConcepts ->
        val pdfIdsByTopic = HashMap<Long, MutableSet<Long>>()
        pdfList.forEach { pwt ->
            pwt.topics.forEach { t ->
                pdfIdsByTopic.getOrPut(t.id) { LinkedHashSet() }.add(pwt.pdf.id)
            }
        }
        topicList.associate { topic ->
            val pdfIds = pdfIdsByTopic[topic.id].orEmpty()
            val topicConcepts = pdfIds.flatMap { pid -> groupedConcepts[pid].orEmpty() }.distinctBy { it.id }
            topic.id to summarizeConcepts(topicConcepts)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val conceptSectionsByPdf: StateFlow<Map<Long, List<PdfConceptSectionEntity>>> = dao.observeAllConceptSections()
        .map { sections -> sections.groupBy { it.pdfId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val conceptMapSectionStatsByPdf: StateFlow<Map<Long, ConceptMapPdfSectionStats>> = conceptSectionsByPdf
        .map { grouped ->
            grouped.mapValues { (_, items) ->
                ConceptMapPdfSectionStats(
                    totalSections = items.size,
                    indexedSections = items.count { it.status == ConceptMapGenerator.SECTION_STATUS_INDEXED },
                    noTextSections = items.count { it.status == ConceptMapGenerator.SECTION_STATUS_NO_TEXT },
                    failedSections = items.count { it.status == ConceptMapGenerator.SECTION_STATUS_FAILED },
                    pendingSections = items.count { it.status == ConceptMapGenerator.SECTION_STATUS_PENDING }
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val conceptRegenStagingByPdf: StateFlow<Map<Long, ConceptMapRegenStagingStatus>> =
        conceptGenerator.stagingStatusesByPdf
    val conceptDiagnosticsByPdf: StateFlow<Map<Long, ConceptMapPdfDiagnostics>> =
        conceptGenerator.diagnosticsByPdf
    val ocrSnapshotsByPdf: StateFlow<Map<Long, PdfOcrPdfStatusSnapshot>> =
        pageOcrStore.statusSnapshotsByPdf
    val activeOcrProgress: StateFlow<Map<Long, PdfOcrRunProgress>> =
        ocrProcessor.activeProgress
    val isOnline: StateFlow<Boolean> = network.isOnline
    val diagnosticLogs: StateFlow<List<DiagnosticLogEntry>> = AppDiagnosticLogger.logs

    fun clearDiagnosticLogs() = AppDiagnosticLogger.clear()

    private val _storageStats = MutableStateFlow(StorageStats(0, 100, 0L, 1_000_000_000L, false))
    val storageStats: StateFlow<StorageStats> = _storageStats.asStateFlow()

    private val _selectedTopicIds = MutableStateFlow<Set<Long>>(emptySet())
    val selectedTopicIds: StateFlow<Set<Long>> = _selectedTopicIds.asStateFlow()

    val activeTopicsCoverageSummary: StateFlow<ConceptCoverageSummary> = combine(
        _selectedTopicIds,
        pdfsWithTopics,
        allConcepts
    ) { selectedIds, pdfList, concepts ->
        val filtered = if (selectedIds.isEmpty()) {
            concepts
        } else {
            val pdfIds = pdfList
                .filter { pwt -> pwt.topics.any { it.id in selectedIds } }
                .map { it.pdf.id }
                .toSet()
            concepts.filter { it.pdfId in pdfIds }
        }
        summarizeConcepts(filtered)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ConceptCoverageSummary())

    private fun summarizeConcepts(concepts: List<ConceptEntity>): ConceptCoverageSummary {
        if (concepts.isEmpty()) return ConceptCoverageSummary()
        var mastered = 0
        var weak = 0
        var seen = 0
        var unseen = 0
        concepts.forEach { c ->
            when (ConceptMasteryState.fromId(c.masteryState)) {
                ConceptMasteryState.MASTERED -> mastered++
                ConceptMasteryState.WEAK -> weak++
                ConceptMasteryState.SEEN -> seen++
                ConceptMasteryState.UNSEEN -> unseen++
            }
        }
        return ConceptCoverageSummary(
            total = concepts.size,
            mastered = mastered,
            weak = weak,
            seen = seen,
            unseen = unseen
        )
    }

    private val _studyState = MutableStateFlow(StudySessionUiState())
    val studyState: StateFlow<StudySessionUiState> = _studyState.asStateFlow()

    private val _pdfViewerState = MutableStateFlow(PdfViewerState())
    val pdfViewerState: StateFlow<PdfViewerState> = _pdfViewerState.asStateFlow()

    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    private val _backupBusy = MutableStateFlow(false)
    val backupBusy: StateFlow<Boolean> = _backupBusy.asStateFlow()

    private val _backupStatus = MutableStateFlow<BackupOperationStatus>(BackupOperationStatus.Idle)
    val backupStatus: StateFlow<BackupOperationStatus> = _backupStatus.asStateFlow()

    private val _exportPreview = MutableStateFlow<BackupExportSummary?>(null)
    val exportPreview: StateFlow<BackupExportSummary?> = _exportPreview.asStateFlow()

    private val _importQueue = MutableStateFlow<List<PdfImportQueueItem>>(emptyList())
    val importQueue: StateFlow<List<PdfImportQueueItem>> = _importQueue.asStateFlow()

    init {
        refreshStorageStats()
        observeWorkManagerBatchSync()
        observeQuotaAutoResume()
        reconcileGhostProcessingAndAutoResume()
        // Quitar de la selección cualquier tema automático huérfano oculto (sin borrar datos)
        viewModelScope.launch {
            visibleTopicFilterState.collect { (_, hiddenIds) ->
                if (hiddenIds.isNotEmpty()) {
                    _selectedTopicIds.update { current -> current - hiddenIds }
                }
            }
        }
        // Limpieza 100% determinista de metadatos de portada/ruido ya guardados (sin llamadas a IA)
        viewModelScope.launch {
            runCatching { conceptGenerator.cleanupStoredNoiseConcepts() }
        }
        // Detección local determinista de páginas sin texto embebido y reconstrucción desde pdf_chunks (cero llamadas a IA)
        viewModelScope.launch(Dispatchers.IO) {
            pdfsWithTopics.collectLatest { items ->
                items.forEach { pwt ->
                    val p = pwt.pdf
                    val sig = "${p.localFilePath}|${p.fileSizeBytes}|${p.rangeStartPage}|${p.rangeEndPage}|${p.status}|${p.completedBatches}"
                    if (scannedOcrSignatureByPdf[p.id] != sig) {
                        scannedOcrSignatureByPdf[p.id] = sig
                        runCatching { ocrProcessor.refreshSnapshotForPdf(p) }
                    }
                }
            }
        }
        // Limpieza única de preferencias heredadas del antiguo sistema de voces descargables
        viewModelScope.launch {
            runCatching { prefs.clearLegacyTtsPreferences() }
        }
        // Nunca reproducir sonidos de la mascota mientras habla el tutor en el Examen Oral en vivo
        viewModelScope.launch {
            liveOral.uiState.collect { oral ->
                _isLiveOralSpeaking.value = oral.isModelSpeaking
                if (oral.isModelSpeaking) {
                    penguinSound.stop()
                }
            }
        }
        // Saludo inicial, sincronización de recordatorios y comprobación suave de racha / sueño
        viewModelScope.launch {
            prefs.syncExamRemindersWithSystem()
            val todayKey = SpacedRepetitionPlanner.todayDateKey()
            val yesterdayKey = SpacedRepetitionPlanner.todayDateKey(System.currentTimeMillis() - 86_400_000L)
            val brokenStreak = prefs.detectAndRecordBrokenStreakIfNeeded(todayKey, yesterdayKey)
            val mascotSnapshot = prefs.penguinMascotFlow.first()
            val launchSoundPrefs = prefs.soundSettingsFlow.first()
            val playOnLaunch = launchSoundPrefs.greetingSoundOnLaunch
            when {
                brokenStreak > 0 -> {
                    triggerPenguinReaction(
                        mood = PenguinReactionMood.SAD_GENTLE,
                        message = PenguinPhraseBank.gentleStreakLostPhrase(brokenStreak),
                        soundOverride = PenguinSoundEffect.SAD_GENTLE,
                        playSound = playOnLaunch
                    )
                }
                mascotSnapshot.isSleeping -> {
                    triggerPenguinReaction(
                        mood = PenguinReactionMood.SLEEPING,
                        message = pickNonRepeatingPhrase(PenguinPhraseBank.sleepPhrases),
                        soundOverride = PenguinSoundEffect.SLEEP,
                        playSound = playOnLaunch
                    )
                }
                else -> {
                    val launchCandidates = PenguinPhraseBank.contextualPhrases(
                        hungerLevel = mascotSnapshot.hungerLevel,
                        happinessLevel = mascotSnapshot.happinessLevel,
                        streakDays = mascotSnapshot.studyStreakDays,
                        isSleeping = false
                    )
                    triggerPenguinReaction(
                        mood = PenguinReactionMood.GREETING,
                        message = pickNonRepeatingPhrase(launchCandidates),
                        soundOverride = PenguinSoundEffect.BABY_CALL,
                        playSound = playOnLaunch
                    )
                }
            }
        }
    }

    // --- Dynamic Color Palette & Country Themes ---
    fun setColorPalette(palette: AppColorPalette) {
        viewModelScope.launch {
            prefs.setColorPalette(palette)
            triggerPenguinReaction(
                mood = PenguinReactionMood.CELEBRATING,
                message = "¡Tema ${palette.title} activado! Mira mi atuendo nuevo ✨",
                soundOverride = PenguinSoundEffect.UNLOCK_ACCESSORY
            )
        }
    }

    fun setCountryTheme(country: CountryTheme) {
        viewModelScope.launch {
            prefs.setCountryTheme(country)
            triggerPenguinReaction(
                mood = PenguinReactionMood.CELEBRATING,
                message = "¡Viajamos a ${country.countryName}! ${country.flagLabel} Estrenando ${country.signatureOutfit.title} ✨",
                soundOverride = PenguinSoundEffect.UNLOCK_ACCESSORY
            )
            showBanner("Temática de ${country.countryName} aplicada con su atuendo tradicional.")
        }
    }

    fun refreshStorageStats() {
        viewModelScope.launch {
            _storageStats.value = vault.getStorageStats()
        }
    }

    fun clearBanner() {
        _bannerMessage.value = null
    }

    fun showBanner(message: String) {
        _bannerMessage.value = message
    }

    // --- Topics & Manual Notes ---
    fun toggleTopicSelection(topicId: Long) {
        _selectedTopicIds.update { current ->
            if (topicId in current) current - topicId else current + topicId
        }
    }

    fun selectAllTopics() {
        _selectedTopicIds.value = topics.value.map { it.id }.toSet()
    }

    fun clearTopicSelection() {
        _selectedTopicIds.value = emptySet()
    }

    fun createTopic(name: String, description: String = "", notesContent: String = "") {
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            showBanner("Escribe un nombre para el tema.")
            return
        }
        viewModelScope.launch {
            val existing = dao.getTopicByName(cleanName)
            val topicId = existing?.id ?: dao.insertTopic(
                TopicEntity(
                    name = cleanName,
                    description = description.trim(),
                    colorHex = listOf(0xFF38BDF8L, 0xFFF59E0BL, 0xFFF43F5EL, 0xFF10B981L, 0xFFA855F7L)
                        .random()
                )
            )
            _selectedTopicIds.update { it + topicId }

            if (notesContent.trim().length >= 25) {
                val localQs = ai.buildLocalQuestionsFromChunk(
                    topicId = topicId,
                    pdfId = 0L,
                    chunkId = 0L,
                    pdfTitle = "Apuntes: $cleanName",
                    startPage = 1,
                    endPage = 1,
                    rawText = notesContent.trim()
                ).map { it.copy(pdfId = null, chunkId = null) }
                dao.insertQuestions(localQs)
                showBanner("Tema \"$cleanName\" guardado con ${localQs.size} preguntas base de tus apuntes.")
            } else {
                showBanner("Tema \"$cleanName\" agregado.")
            }
        }
    }

    fun deleteTopic(topic: TopicEntity) {
        viewModelScope.launch {
            dao.deleteTopic(topic.id)
            _selectedTopicIds.update { it - topic.id }
            showBanner("Tema \"${topic.name}\" eliminado.")
        }
    }

    // --- 100-PDF Vault & WorkManager Background Batch Queue ---
    private fun observeWorkManagerBatchSync() {
        viewModelScope.launch {
            combine(
                vault.activeProgress,
                pdfsWithTopics,
                PdfIndexingWorkScheduler.observeWorkInfos(container.appContext)
            ) { progressMap, pdfList, workInfos ->
                Triple(progressMap, pdfList.associateBy { it.pdf.id }, workInfos)
            }.collect { (progressMap, pdfById, workInfos) ->
                val hasActiveWork = workInfos.any {
                    it.state == androidx.work.WorkInfo.State.RUNNING ||
                        it.state == androidx.work.WorkInfo.State.ENQUEUED
                }
                var finishedAnyItem = false

                _importQueue.update { currentList ->
                    currentList.map { item ->
                        val pdfId = item.pdfId ?: return@map item
                        val live = progressMap[pdfId]
                        if (live != null) {
                            item.copy(
                                status = if (live.isRetrying) PdfQueueStatus.RETRYING else PdfQueueStatus.PROCESSING,
                                currentBatch = live.currentBatch,
                                totalBatches = live.totalBatches,
                                retryAttempt = live.retryAttempt,
                                statusDetail = live.message,
                                errorMessage = if (live.isRetrying) live.message else null
                            )
                        } else {
                            val entity = pdfById[pdfId]?.pdf ?: return@map item
                            val dbStatus = PdfStatus.fromId(entity.status)
                            val inFlight = item.status == PdfQueueStatus.QUEUED ||
                                item.status == PdfQueueStatus.PROCESSING ||
                                item.status == PdfQueueStatus.RETRYING
                            when (dbStatus) {
                                PdfStatus.INDEXED, PdfStatus.LOCAL_TEXT_ONLY -> {
                                    if (inFlight) finishedAnyItem = true
                                    item.copy(
                                        status = PdfQueueStatus.COMPLETED,
                                        currentBatch = entity.completedBatches,
                                        totalBatches = entity.totalBatches,
                                        retryAttempt = 0,
                                        statusDetail = entity.statusMessage,
                                        errorMessage = null
                                    )
                                }
                                PdfStatus.PAUSED_RETRY -> {
                                    if (inFlight) finishedAnyItem = true
                                    item.copy(
                                        status = PdfQueueStatus.PAUSED,
                                        currentBatch = entity.completedBatches,
                                        totalBatches = entity.totalBatches,
                                        retryAttempt = 0,
                                        statusDetail = entity.statusMessage,
                                        errorMessage = entity.statusMessage
                                    )
                                }
                                PdfStatus.ERROR -> {
                                    if (inFlight) finishedAnyItem = true
                                    item.copy(
                                        status = PdfQueueStatus.FAILED,
                                        currentBatch = entity.completedBatches,
                                        totalBatches = entity.totalBatches,
                                        retryAttempt = 0,
                                        statusDetail = entity.statusMessage,
                                        errorMessage = entity.statusMessage
                                    )
                                }
                                PdfStatus.PROCESSING -> {
                                    if (!hasActiveWork && item.status == PdfQueueStatus.PROCESSING) {
                                        item.copy(
                                            status = PdfQueueStatus.QUEUED,
                                            currentBatch = entity.completedBatches,
                                            totalBatches = entity.totalBatches,
                                            statusDetail = entity.statusMessage
                                        )
                                    } else {
                                        item.copy(
                                            currentBatch = entity.completedBatches,
                                            totalBatches = entity.totalBatches,
                                            statusDetail = entity.statusMessage
                                        )
                                    }
                                }
                                PdfStatus.PARTIAL -> {
                                    if (inFlight) finishedAnyItem = true
                                    item.copy(
                                        status = PdfQueueStatus.PAUSED,
                                        currentBatch = entity.completedBatches,
                                        totalBatches = entity.totalBatches,
                                        retryAttempt = 0,
                                        statusDetail = entity.statusMessage,
                                        errorMessage = entity.statusMessage
                                    )
                                }
                            }
                        }
                    }
                }
                if (finishedAnyItem) {
                    refreshStorageStats()
                }
            }
        }
    }

    private fun updateQueueItem(queueKey: String, transform: (PdfImportQueueItem) -> PdfImportQueueItem) {
        _importQueue.update { list ->
            list.map { item -> if (item.queueKey == queueKey) transform(item) else item }
        }
    }

    private suspend fun resolveOrCreateTopicForPdf(displayName: String): Long {
        val cleanName = displayName
            .removeSuffix(".pdf")
            .removeSuffix(".PDF")
            .trim()
            .ifBlank { "Tema PDF" }
            .take(48)
        val existing = dao.getTopicByName(cleanName)
        val palette = listOf(0xFF38BDF8L, 0xFFF59E0BL, 0xFFF43F5EL, 0xFF10B981L, 0xFFA855F7L)
        val id = existing?.id ?: dao.insertTopic(
            TopicEntity(
                name = cleanName,
                description = "${SenseiDao.AUTO_TOPIC_DESCRIPTION_PREFIX}$displayName",
                colorHex = palette[kotlin.math.abs(cleanName.hashCode()) % palette.size]
            )
        )
        _selectedTopicIds.update { it + id }
        return id
    }

    private suspend fun ensureFallbackGeneralTopic(): Long {
        val general = dao.getTopicByName("General") ?: run {
            val id = dao.insertTopic(TopicEntity(name = "General", description = "Temario general de estudio"))
            dao.getAllTopicsOnce().first { it.id == id }
        }
        _selectedTopicIds.update { it + general.id }
        return general.id
    }

    fun importPdfs(
        uris: List<Uri>,
        topicIds: List<Long>,
        startPage: Int? = null,
        endPage: Int? = null,
        useAiIndexing: Boolean = false,
        createTopicPerPdf: Boolean = false,
        replacePdfId: Long? = null
    ) {
        if (uris.isEmpty()) return
        network.refresh()

        viewModelScope.launch {
            val sharedTopics = if (!createTopicPerPdf && topicIds.isEmpty()) {
                listOf(ensureFallbackGeneralTopic())
            } else {
                topicIds.distinct()
            }

            val initialItems = uris.map { uri ->
                val rawName = vault.peekDisplayName(uri)
                PdfImportQueueItem(
                    queueKey = UUID.randomUUID().toString(),
                    fileName = rawName.removeSuffix(".pdf").removeSuffix(".PDF").ifBlank { rawName },
                    sourceUri = uri,
                    topicIds = sharedTopics,
                    createTopicPerPdf = createTopicPerPdf && replacePdfId == null,
                    startPage = startPage,
                    endPage = endPage,
                    useAiIndexing = useAiIndexing,
                    status = PdfQueueStatus.QUEUED,
                    statusDetail = "En espera para copiar..."
                )
            }
            _importQueue.update { current ->
                val retained = current.filter { it.status != PdfQueueStatus.COMPLETED }
                retained + initialItems
            }

            var importedCount = 0
            var failedCopyCount = 0
            val scheduledPdfIds = mutableListOf<Long>()
            val scheduledStartBatches = mutableListOf<Int>()

            for ((index, item) in initialItems.withIndex()) {
                val uri = item.sourceUri ?: continue
                updateQueueItem(item.queueKey) {
                    it.copy(status = PdfQueueStatus.COPYING, statusDetail = "Copiando al almacenamiento privado...")
                }

                val targetTopicsForItem = if (item.createTopicPerPdf) {
                    val ownTopicId = resolveOrCreateTopicForPdf(vault.peekDisplayName(uri))
                    (sharedTopics + ownTopicId).distinct()
                } else {
                    sharedTopics
                }

                val res = vault.importPdfFromUri(
                    uri = uri,
                    topicIds = targetTopicsForItem,
                    customStartPage = startPage,
                    customEndPage = endPage,
                    replacePdfId = if (index == 0) replacePdfId else null
                )
                if (res.isSuccess) {
                    val pdf = res.getOrThrow()
                    importedCount++
                    refreshStorageStats()
                    updateQueueItem(item.queueKey) {
                        it.copy(
                            pdfId = pdf.id,
                            fileName = pdf.title,
                            topicIds = targetTopicsForItem,
                            totalBatches = pdf.totalBatches,
                            status = PdfQueueStatus.QUEUED,
                            statusDetail = "Programado en segundo plano (0/${pdf.totalBatches} lotes)...",
                            errorMessage = null
                        )
                    }
                    vault.clearCancelledFlag(pdf.id)
                    scheduledPdfIds.add(pdf.id)
                    scheduledStartBatches.add(0)
                } else {
                    failedCopyCount++
                    val err = res.exceptionOrNull()?.message ?: "No se pudo importar el PDF."
                    AppDiagnosticLogger.error("PdfImport", "Error importando '${item.fileName}'", res.exceptionOrNull())
                    updateQueueItem(item.queueKey) {
                        it.copy(
                            status = PdfQueueStatus.FAILED,
                            statusDetail = "No se pudo copiar este archivo",
                            errorMessage = err
                        )
                    }
                }
            }

            if (scheduledPdfIds.isNotEmpty()) {
                PdfIndexingWorkScheduler.enqueueBatch(
                    context = container.appContext,
                    pdfIds = scheduledPdfIds.toLongArray(),
                    startBatches = scheduledStartBatches.toIntArray(),
                    useAiIndexing = useAiIndexing,
                    generateConceptMap = useAiIndexing
                )
            }

            refreshStorageStats()
            when {
                importedCount > 0 && failedCopyCount == 0 -> showBanner(
                    if (importedCount == 1) "PDF copiado. Indexando en segundo plano con WorkManager..."
                    else "$importedCount PDFs guardados. Indexando en segundo plano con WorkManager..."
                )
                importedCount > 0 && failedCopyCount > 0 -> showBanner(
                    "$importedCount PDFs programados en segundo plano y $failedCopyCount con error."
                )
                failedCopyCount > 0 -> showBanner(
                    "No se pudieron importar $failedCopyCount archivo(s). Revisa el error de cada uno y pulsa Reintentar."
                )
            }
        }
    }

    fun setGeminiRpmLimit(rpm: Int) {
        val clamped = rpm.coerceIn(GeminiRateLimiterQueue.MIN_RPM, GeminiRateLimiterQueue.MAX_RPM)
        viewModelScope.launch {
            prefs.setGeminiRpmLimit(clamped)
            container.rateLimiterQueue.updateRpmLimit(clamped)
        }
    }

    private fun observeQuotaAutoResume() {
        viewModelScope.launch {
            prefs.preferencesFlow.collect { userPrefs ->
                container.rateLimiterQueue.updateRpmLimit(userPrefs.geminiRpmLimit)
            }
        }
        // Reanudación automática con IA deshabilitada; solo se limpian bloqueos vencidos localmente.
        viewModelScope.launch {
            container.rateLimiterQueue.autoResumeEvents.collect {
                prefs.clearDailyQuotaBlock()
            }
        }
        viewModelScope.launch {
            container.rateLimiterQueue.quotaSnapshot.collectLatest { snap ->
                val now = System.currentTimeMillis()
                val targetMs = maxOf(
                    if (snap.isDailyQuotaExhausted) snap.dailyResetAtMs else 0L,
                    snap.waitUntilMs
                )
                if (targetMs > now) {
                    delay((targetMs - now + 150L).coerceAtLeast(250L))
                    container.rateLimiterQueue.checkAndClearExpiredCooldowns()
                    val refreshed = container.rateLimiterQueue.quotaSnapshot.value
                    if (!refreshed.isDailyQuotaExhausted && refreshed.waitUntilMs <= System.currentTimeMillis()) {
                        prefs.clearDailyQuotaBlock()
                    }
                }
            }
        }
    }

    private fun reconcileGhostProcessingAndAutoResume() {
        viewModelScope.launch {
            network.refresh()
            val initialPrefs = prefs.preferencesFlow.first()
            container.rateLimiterQueue.updateRpmLimit(initialPrefs.geminiRpmLimit)
            val now = System.currentTimeMillis()
            val hasActiveDailyBlock = initialPrefs.dailyQuotaResetAtMs > now
            if (hasActiveDailyBlock) {
                container.rateLimiterQueue.restorePersistedDailyBlock(
                    initialPrefs.dailyQuotaResetAtMs,
                    initialPrefs.dailyQuotaResetLabel
                )
            } else if (initialPrefs.dailyQuotaResetAtMs > 0L) {
                prefs.clearDailyQuotaBlock()
            }

            // Cancelar cualquier reanudación automática previa con IA.
            PdfIndexingWorkScheduler.scheduleAutoResumeAt(container.appContext, 0L)

            val workActive = PdfIndexingWorkScheduler.isUniqueWorkActive(container.appContext)
            if (!workActive) {
                val ghostProcessing = dao.getProcessingPdfsOnce()
                if (ghostProcessing.isNotEmpty()) {
                    ghostProcessing.forEach { pdf ->
                        val localStatus = if (pdf.completedBatches > 0) PdfStatus.LOCAL_TEXT_ONLY.id else PdfStatus.PAUSED_RETRY.id
                        dao.updatePdf(
                            pdf.copy(
                                status = localStatus,
                                statusMessage = "Disponible localmente (sin reanudación automática con IA).",
                                lastUpdatedAt = System.currentTimeMillis()
                            )
                        )
                    }
                    AppDiagnosticLogger.info("PdfRecovery", "Restaurados ${ghostProcessing.size} PDF(s) interrumpidos a estado local sin consumir IA.")
                }
            }
        }
    }

    private suspend fun resumePausedRetryPdfsIfReady() {
        // Reanudación automática con IA deshabilitada por solicitud del usuario.
    }

    fun retryFailedBatches(pdf: PdfDocumentEntity) {
        network.refresh()
        viewModelScope.launch {
            val existingItem = _importQueue.value.firstOrNull { it.pdfId == pdf.id }
            val queueKey = existingItem?.queueKey ?: UUID.randomUUID().toString()
            if (existingItem != null) {
                updateQueueItem(queueKey) {
                    it.copy(
                        useAiIndexing = true,
                        status = PdfQueueStatus.QUEUED,
                        retryAttempt = 0,
                        statusDetail = "Reintentando lotes fallidos...",
                        errorMessage = null
                    )
                }
            } else {
                val newItem = PdfImportQueueItem(
                    queueKey = queueKey,
                    fileName = pdf.title,
                    pdfId = pdf.id,
                    useAiIndexing = true,
                    status = PdfQueueStatus.QUEUED,
                    currentBatch = pdf.completedBatches,
                    totalBatches = pdf.totalBatches,
                    statusDetail = "Reintentando lotes fallidos..."
                )
                _importQueue.update { it + newItem }
            }
            vault.clearCancelledFlag(pdf.id)
            PdfIndexingWorkScheduler.enqueueRetryFailedBatches(
                context = container.appContext,
                pdfId = pdf.id,
                useAiIndexing = true
            )
            showBanner("Reintentando lotes fallidos de \"${pdf.title}\" en segundo plano.")
        }
    }

    fun retryPausedBatch(pdf: PdfDocumentEntity, useAiIndexing: Boolean = true) {
        network.refresh()
        viewModelScope.launch {
            val resumeBatch = vault.firstPendingAiBatchIndex(pdf)
            val includeFailed = pdf.status == PdfStatus.ERROR.id
            val existingItem = _importQueue.value.firstOrNull { it.pdfId == pdf.id }
            val queueKey = existingItem?.queueKey ?: UUID.randomUUID().toString()
            if (existingItem != null) {
                updateQueueItem(queueKey) {
                    it.copy(
                        useAiIndexing = useAiIndexing,
                        status = PdfQueueStatus.QUEUED,
                        currentBatch = resumeBatch,
                        totalBatches = pdf.totalBatches,
                        retryAttempt = 0,
                        statusDetail = "Programado en WorkManager desde lote ${resumeBatch + 1}/${pdf.totalBatches}...",
                        errorMessage = null
                    )
                }
            } else {
                val newItem = PdfImportQueueItem(
                    queueKey = queueKey,
                    fileName = pdf.title,
                    pdfId = pdf.id,
                    useAiIndexing = useAiIndexing,
                    status = PdfQueueStatus.QUEUED,
                    currentBatch = resumeBatch,
                    totalBatches = pdf.totalBatches,
                    statusDetail = "Programado en WorkManager desde lote ${resumeBatch + 1}/${pdf.totalBatches}..."
                )
                _importQueue.update { it + newItem }
            }
            vault.clearCancelledFlag(pdf.id)
            PdfIndexingWorkScheduler.enqueueSinglePdf(
                context = container.appContext,
                pdfId = pdf.id,
                startFromBatch = resumeBatch,
                useAiIndexing = useAiIndexing,
                includeFailedBatches = includeFailed
            )
            showBanner("\"${pdf.title}\" reanudado en segundo plano.")
        }
    }

    fun retryImportQueueItem(queueKey: String) {
        network.refresh()
        val item = _importQueue.value.firstOrNull { it.queueKey == queueKey } ?: return
        viewModelScope.launch {
            val existingPdfId = item.pdfId
            if (existingPdfId != null) {
                val pdf = dao.getPdfById(existingPdfId)
                if (pdf != null) {
                    retryPausedBatch(pdf, useAiIndexing = true)
                    return@launch
                }
            }

            val uri = item.sourceUri
            if (uri == null) {
                updateQueueItem(queueKey) {
                    it.copy(
                        status = PdfQueueStatus.FAILED,
                        errorMessage = "El archivo ya no tiene origen válido; vuelve a seleccionarlo."
                    )
                }
                return@launch
            }

            updateQueueItem(queueKey) {
                it.copy(
                    status = PdfQueueStatus.COPYING,
                    statusDetail = "Reintentando copia al almacenamiento privado...",
                    errorMessage = null
                )
            }

            val resolvedTopics = when {
                item.topicIds.isNotEmpty() -> item.topicIds
                item.createTopicPerPdf -> listOf(resolveOrCreateTopicForPdf(vault.peekDisplayName(uri)))
                else -> listOf(ensureFallbackGeneralTopic())
            }

            val res = vault.importPdfFromUri(
                uri = uri,
                topicIds = resolvedTopics,
                customStartPage = item.startPage,
                customEndPage = item.endPage,
                replacePdfId = null
            )
            if (res.isSuccess) {
                val pdf = res.getOrThrow()
                refreshStorageStats()
                updateQueueItem(queueKey) {
                    it.copy(
                        pdfId = pdf.id,
                        fileName = pdf.title,
                        topicIds = resolvedTopics,
                        totalBatches = pdf.totalBatches,
                        status = PdfQueueStatus.QUEUED,
                        statusDetail = "En cola (0/${pdf.totalBatches} lotes)...",
                        errorMessage = null
                    )
                }
                enqueueBatchTaskLine@ run {
                    vault.clearCancelledFlag(pdf.id)
                    PdfIndexingWorkScheduler.enqueueSinglePdf(
                        context = container.appContext,
                        pdfId = pdf.id,
                        startFromBatch = 0,
                        useAiIndexing = item.useAiIndexing,
                        generateConceptMap = item.useAiIndexing
                    )
                }
            } else {
                val err = res.exceptionOrNull()?.message ?: "Error al reintentar la importación."
                AppDiagnosticLogger.error("PdfImport", "Reintento fallido para '${item.fileName}'", res.exceptionOrNull())
                updateQueueItem(queueKey) {
                    it.copy(
                        status = PdfQueueStatus.FAILED,
                        statusDetail = "Error al importar el archivo",
                        errorMessage = err
                    )
                }
            }
        }
    }

    fun retryAllPendingImports() {
        network.refresh()
        viewModelScope.launch {
            val failedQueueItems = _importQueue.value.filter {
                it.status == PdfQueueStatus.PAUSED || it.status == PdfQueueStatus.FAILED
            }
            failedQueueItems.forEach { retryImportQueueItem(it.queueKey) }

            val queuedIds = _importQueue.value.mapNotNull { it.pdfId }.toSet()
            val pausedDbPdfs = dao.getPdfsWithTopicsOnce()
                .map { it.pdf }
                .filter {
                    it.id !in queuedIds &&
                        (it.status == PdfStatus.PAUSED_RETRY.id ||
                            it.status == PdfStatus.ERROR.id ||
                            it.status == PdfStatus.PARTIAL.id ||
                            it.status == PdfStatus.LOCAL_TEXT_ONLY.id)
                }
            pausedDbPdfs.forEach { pdf ->
                if (pdf.status == PdfStatus.PARTIAL.id) {
                    retryFailedBatches(pdf)
                } else {
                    retryPausedBatch(pdf, useAiIndexing = true)
                }
            }
        }
    }

    fun clearCompletedQueueItems() {
        _importQueue.update { list ->
            list.filter { it.status != PdfQueueStatus.COMPLETED }
        }
    }

    fun updatePdfTopics(pdfId: Long, topicIds: List<Long>) {
        viewModelScope.launch {
            vault.updatePdfTopics(pdfId, topicIds)
            showBanner("Temas del PDF actualizados.")
        }
    }

    fun deletePdf(pdf: PdfDocumentEntity) {
        viewModelScope.launch {
            ocrProcessor.pausePdfOcr(pdf.id)
            conceptGenerator.pausePdfConceptMap(pdf.id)
            conceptGenerator.discardRegenerationDraft(pdf.id)
            conceptGenerator.clearDiagnosticsForPdf(pdf.id)
            vault.cancelPdfProcessing(pdf.id)
            scannedOcrSignatureByPdf.remove(pdf.id)
            _importQueue.update { list -> list.filterNot { it.pdfId == pdf.id } }
            val deletedTopicIds = vault.deletePdf(pdf)
            GuidedClassProgressStore(container.appContext).clearForPdf(pdf.id, deletedTopicIds)
            if (deletedTopicIds.isNotEmpty()) {
                _selectedTopicIds.update { it - deletedTopicIds.toSet() }
            }
            refreshStorageStats()
            val suffix = if (deletedTopicIds.isNotEmpty()) {
                " y ${deletedTopicIds.size} tema(s) automático(s) sin uso."
            } else {
                "."
            }
            showBanner("PDF \"${pdf.title}\" eliminado$suffix")
        }
    }

    suspend fun scanDeletedPdfLeftovers(): OrphanContentFilter.DeletedPdfLeftoversReport =
        withContext(Dispatchers.IO) {
            val allTopics = dao.getAllTopicsOnce()
            val existingPdfIds = dao.getAllPdfIdsOnce().toSet()
            val allCrossRefs = dao.getAllCrossRefsOnce()
            val allQuestions = dao.getAllQuestionsOnce()
            val allFlashcards = dao.getAllNotebookFlashcardsOnce()
            val allErrors = dao.getAllErrorHistoryOnce()
            val cachedPdfIds = buildSet {
                addAll(GuidedClassProgressStore(container.appContext).knownPdfIds())
                addAll(conceptGenerator.knownDiagnosticsPdfIds())
                addAll(pageOcrStore.knownRuntimePdfIds())
            }
            OrphanContentFilter.buildCleanupPreview(
                topics = allTopics,
                existingPdfIds = existingPdfIds,
                crossRefs = allCrossRefs,
                questions = allQuestions,
                flashcards = allFlashcards,
                errors = allErrors,
                cachedPdfIds = cachedPdfIds
            )
        }

    fun cleanDeletedPdfLeftovers(
        selectedGroups: List<OrphanContentFilter.DeletedPdfTopicLeftoverGroup>,
        cleanOrphanCaches: Boolean,
        orphanCachePdfIds: Set<Long>
    ) {
        viewModelScope.launch {
            val selections = selectedGroups.map { grp ->
                SenseiDao.OrphanCleanupSelection(
                    topicId = grp.topicId,
                    orphanPdfIds = grp.orphanPdfIds.toList(),
                    allowDeleteEmptyAutoTopic = grp.willDeleteAutoTopic
                )
            }
            val result = dao.cleanSelectedPdfLeftovers(selections)
            val existingPdfIds = dao.getAllPdfIdsOnce().toSet()
            val cachePdfIdsToClean = buildSet {
                addAll(result.cleanedPdfIds)
                if (cleanOrphanCaches) addAll(orphanCachePdfIds)
            }.filter { it !in existingPdfIds }.toSet()

            val progressStore = GuidedClassProgressStore(container.appContext)
            cachePdfIdsToClean.forEach { orphanPdfId ->
                progressStore.clearForPdf(orphanPdfId, result.deletedTopicIds)
                conceptGenerator.clearDiagnosticsForPdf(orphanPdfId)
                conceptGenerator.discardRegenerationDraft(orphanPdfId)
                pageOcrStore.clearPdfRuntimeState(orphanPdfId)
            }
            if (cachePdfIdsToClean.isEmpty() && result.deletedTopicIds.isNotEmpty()) {
                progressStore.clearForPdf(-1L, result.deletedTopicIds)
            }
            if (result.deletedTopicIds.isNotEmpty()) {
                _selectedTopicIds.update { it - result.deletedTopicIds.toSet() }
            }
            val summaryParts = buildList {
                if (result.deletedQuestions > 0) add("${result.deletedQuestions} preguntas")
                if (result.deletedFlashcards > 0) add("${result.deletedFlashcards} tarjetas")
                if (result.deletedErrors > 0) add("${result.deletedErrors} errores")
                if (result.deletedTopicIds.isNotEmpty()) add("${result.deletedTopicIds.size} tema(s) automático(s)")
                if (cachePdfIdsToClean.isNotEmpty()) add("cachés de ${cachePdfIdsToClean.size} PDF(s)")
            }
            val msg = if (summaryParts.isEmpty()) {
                "No se eliminó ningún elemento."
            } else {
                "Limpieza completada: ${summaryParts.joinToString(", ")}."
            }
            showBanner(msg)
        }
    }

    // --- Manual Per-PDF Concept Map Controls ---
    fun generateConceptMapForPdf(pdf: PdfDocumentEntity) {
        network.refresh()
        if (!isOnline.value) {
            showBanner("Conéctate a internet para generar el mapa de conceptos de \"${pdf.title}\".")
            return
        }
        conceptGenerator.clearPauseFlag(pdf.id)
        PdfIndexingWorkScheduler.enqueueConceptMapForPdf(
            context = container.appContext,
            pdfId = pdf.id,
            onlyFailedSections = false,
            isRegeneration = false
        )
        showBanner("Generando mapa de conceptos de \"${pdf.title}\" en segundo plano...")
    }

    fun regenerateConceptMapForPdf(
        pdf: PdfDocumentEntity,
        resumeExisting: Boolean = true
    ) {
        network.refresh()
        if (!isOnline.value) {
            showBanner("Conéctate a internet para regenerar el mapa de \"${pdf.title}\". Tu mapa anterior sigue intacto.")
            return
        }
        conceptGenerator.clearPauseFlag(pdf.id)
        PdfIndexingWorkScheduler.enqueueConceptMapForPdf(
            context = container.appContext,
            pdfId = pdf.id,
            onlyFailedSections = false,
            isRegeneration = true,
            resumeExistingStaging = resumeExisting
        )
        showBanner("Regenerando mapa de \"${pdf.title}\" en borrador (mapa anterior intacto hasta completar)...")
    }

    fun retryFailedRegenConceptSections(pdf: PdfDocumentEntity) {
        network.refresh()
        if (!isOnline.value) {
            showBanner("Conéctate a internet para reintentar secciones fallidas de \"${pdf.title}\".")
            return
        }
        conceptGenerator.clearPauseFlag(pdf.id)
        PdfIndexingWorkScheduler.enqueueConceptMapForPdf(
            context = container.appContext,
            pdfId = pdf.id,
            onlyFailedSections = true,
            isRegeneration = true,
            resumeExistingStaging = true
        )
        showBanner("Reintentando secciones con error en el borrador de \"${pdf.title}\"...")
    }

    fun applyPartialRegenConceptMap(pdf: PdfDocumentEntity) {
        viewModelScope.launch {
            val result = conceptGenerator.applyPartialRegenerationForPdf(pdf.id)
            showBanner(result.message)
        }
    }

    fun discardRegenConceptMap(pdf: PdfDocumentEntity) {
        conceptGenerator.discardRegenerationDraft(pdf.id)
        showBanner("Borrador de regeneración descartado. Se conserva el mapa anterior de \"${pdf.title}\".")
    }

    fun pauseConceptMapForPdf(pdfId: Long) {
        conceptGenerator.pausePdfConceptMap(pdfId)
        showBanner("Pausando generación del mapa de conceptos al terminar la sección actual...")
    }

    fun retryFailedConceptMapSections(pdf: PdfDocumentEntity) {
        network.refresh()
        if (!isOnline.value) {
            showBanner("Conéctate a internet para reintentar secciones del mapa de \"${pdf.title}\".")
            return
        }
        conceptGenerator.clearPauseFlag(pdf.id)
        PdfIndexingWorkScheduler.enqueueConceptMapForPdf(
            context = container.appContext,
            pdfId = pdf.id,
            onlyFailedSections = true,
            isRegeneration = false
        )
        showBanner("Reintentando secciones con error del mapa de \"${pdf.title}\"...")
    }

    // --- Manual Per-PDF Gemini Vision OCR Controls ---
    suspend fun estimatePdfOcrCost(
        pdf: PdfDocumentEntity,
        onlyFailedPages: Boolean = false
    ): PdfOcrCostEstimate? = ocrProcessor.estimateCostForPdf(pdf.id, onlyFailedPages = onlyFailedPages)

    fun startPdfPageOcr(
        pdf: PdfDocumentEntity,
        onlyFailedPages: Boolean = false
    ) {
        network.refresh()
        if (!isOnline.value) {
            showBanner("Conéctate a internet para leer las páginas con imágenes (OCR) de \"${pdf.title}\".")
            return
        }
        ocrProcessor.clearPauseFlag(pdf.id)
        conceptGenerator.clearPauseFlag(pdf.id)
        PdfIndexingWorkScheduler.enqueuePageOcrForPdf(
            context = container.appContext,
            pdfId = pdf.id,
            onlyFailedPages = onlyFailedPages
        )
        val actionMsg = if (onlyFailedPages) {
            "Reintentando páginas OCR fallidas de \"${pdf.title}\" en segundo plano..."
        } else {
            "Leyendo páginas con imágenes (OCR) de \"${pdf.title}\" en segundo plano..."
        }
        showBanner(actionMsg)
    }

    fun pausePdfPageOcr(pdfId: Long) {
        ocrProcessor.pausePdfOcr(pdfId)
        showBanner("Pausando lectura OCR al terminar la página actual...")
    }

    fun refreshAllOcrSnapshotsFromStorage() {
        viewModelScope.launch(Dispatchers.IO) {
            val all = dao.getPdfsWithTopicsOnce()
            all.forEach { pwt ->
                runCatching { ocrProcessor.refreshSnapshotForPdf(pwt.pdf, forceRescan = true) }
            }
        }
    }

    // --- Offline PDF Viewer ---
    fun openPdfViewer(pdf: PdfDocumentEntity) {
        viewModelScope.launch {
            val chunks = dao.getChunksForPdfOnce(pdf.id)
            _pdfViewerState.value = PdfViewerState(
                pdf = pdf,
                currentPage = (pdf.rangeStartPage - 1).coerceAtLeast(0),
                isLoading = true,
                extractedChunks = chunks
            )
            loadPdfViewerPage((pdf.rangeStartPage - 1).coerceAtLeast(0))
        }
    }

    fun openPdfViewerAtPage(pdfId: Long?, page1Based: Int?, fallbackTopicId: Long? = null) {
        viewModelScope.launch {
            val targetPdf = when {
                pdfId != null -> dao.getPdfById(pdfId)
                fallbackTopicId != null -> dao.getPdfsWithTopicsOnce()
                    .firstOrNull { pwt -> pwt.topics.any { it.id == fallbackTopicId } }?.pdf
                else -> dao.getPdfsWithTopicsOnce().firstOrNull()?.pdf
            }
            if (targetPdf == null) {
                showBanner("No encontré el PDF local asociado a esta tarjeta o pregunta.")
                return@launch
            }
            val chunks = dao.getChunksForPdfOnce(targetPdf.id)
            val maxPageIdx = (targetPdf.pageCount - 1).coerceAtLeast(0)
            val pageIdx = ((page1Based ?: targetPdf.rangeStartPage) - 1).coerceIn(0, maxPageIdx)
            _pdfViewerState.value = PdfViewerState(
                pdf = targetPdf,
                currentPage = pageIdx,
                isLoading = true,
                extractedChunks = chunks
            )
            loadPdfViewerPage(pageIdx)
        }
    }

    fun loadPdfViewerPage(pageIndex: Int) {
        val pdf = _pdfViewerState.value.pdf ?: return
        val clamped = pageIndex.coerceIn(0, (pdf.pageCount - 1).coerceAtLeast(0))
        viewModelScope.launch {
            _pdfViewerState.update { it.copy(currentPage = clamped, isLoading = true) }
            val bmp = vault.renderPdfPage(pdf.localFilePath, clamped)
            _pdfViewerState.update { it.copy(bitmap = bmp, isLoading = false) }
        }
    }

    fun closePdfViewer() {
        _pdfViewerState.value = PdfViewerState()
    }

    // --- Active Study, Tutor Chat, Live Oral Exam, Flashcards & Exam Simulation ---
    fun startStudySession(mode: StudyMode, overrideTopicIds: Set<Long>? = null) {
        viewModelScope.launch {
            val chosenIds = (overrideTopicIds ?: _selectedTopicIds.value).ifEmpty {
                topics.value.map { it.id }.toSet()
            }
            val allowsEmptyBank = mode == StudyMode.LIVE_ORAL_EXAM ||
                mode == StudyMode.TUTOR_CHAT ||
                mode == StudyMode.INFINITE_EXAM ||
                mode == StudyMode.FLASHCARDS ||
                mode == StudyMode.SMART_REVIEW ||
                mode == StudyMode.ACTIVE_STUDY
            if (chosenIds.isEmpty() && !allowsEmptyBank) {
                showBanner("Primero crea al menos un tema o importa un PDF para estudiar.")
                return@launch
            }
            if (mode == StudyMode.ACTIVE_STUDY) {
                _penguinReaction.update { it.copy(mood = PenguinReactionMood.IDLE, message = null) }
                _studyState.value = StudySessionUiState(
                    isActive = true,
                    attemptId = UUID.randomUUID().toString(),
                    mode = StudyMode.ACTIVE_STUDY,
                    selectedTopicIds = chosenIds,
                    questions = emptyList(),
                    currentIndex = 0
                )
                return@launch
            }
            if (mode == StudyMode.SMART_REVIEW) {
                _penguinReaction.update { it.copy(mood = PenguinReactionMood.IDLE, message = null) }
                _studyState.value = StudySessionUiState(
                    isActive = true,
                    attemptId = UUID.randomUUID().toString(),
                    mode = StudyMode.SMART_REVIEW,
                    selectedTopicIds = chosenIds,
                    questions = emptyList(),
                    currentIndex = 0
                )
                return@launch
            }
            if (mode == StudyMode.INFINITE_EXAM) {
                startInfiniteExamInternal(chosenIds)
                return@launch
            }
            if (mode == StudyMode.FLASHCARDS) {
                startNotebookFlashcardsInternal(chosenIds)
                return@launch
            }
            val existingPdfIds = existingPdfIdsSnapshot()
            val isAnchoredMode = mode == StudyMode.EXAM_SIMULATION
            val sessionQuestions = if (isAnchoredMode) {
                val targetCount = if (mode == StudyMode.EXAM_SIMULATION) 12 else 15
                prepareAnchoredSessionQuestions(chosenIds, targetCount)
            } else {
                val prioritized = if (chosenIds.isNotEmpty()) {
                    OrphanContentFilter.filterQuestions(
                        dao.getPrioritizedQuestionsForTopics(chosenIds.toList()),
                        existingPdfIds
                    )
                } else {
                    emptyList()
                }
                if (prioritized.isEmpty() && !allowsEmptyBank) {
                    showBanner("Aún no hay tarjetas o preguntas en los temas seleccionados. Importa un PDF o crea una tarjeta manual.")
                    return@launch
                }
                prioritized.take(15)
            }

            if (isAnchoredMode && sessionQuestions.isEmpty()) {
                showBanner("No hay fragmentos válidos en los PDFs seleccionados (se descartaron índices, portadas, bibliografía o textos muy cortos). Añade un PDF con texto o una tarjeta propia.")
                return@launch
            }

            val allErrors = OrphanContentFilter.filterErrors(
                dao.getAllErrorHistoryOnce(),
                existingPdfIds
            )
            val topicUnresolvedErrors = ErrorMemoryHelper.filterUnresolvedForTopics(allErrors, chosenIds)

            if (mode == StudyMode.TUTOR_CHAT) {
                marcoWaterJokeUsedInChat = false
                val p = preferences.value
                val retrieved = retrievePdfContextForTopics(chosenIds)
                val excerpts = retrieved.excerpts
                val topicMap = topics.value.associateBy { it.id }
                val topicNames = chosenIds.mapNotNull { topicMap[it]?.name }
                val summaryLabel = formatRetrievedContextSummary(retrieved, topicNames)
                val shortSummaryLabel = formatRetrievedContextShortSummary(retrieved)
                val welcomeMsg = buildTutorWelcomeMessage(
                    personality = p.personality,
                    profanityIntensity = p.profanityIntensity,
                    topicNames = topicNames,
                    hasPdfs = excerpts.isNotEmpty(),
                    topicUnresolvedErrors = topicUnresolvedErrors
                )
                _studyState.value = StudySessionUiState(
                    isActive = true,
                    attemptId = UUID.randomUUID().toString(),
                    mode = StudyMode.TUTOR_CHAT,
                    selectedTopicIds = chosenIds,
                    questions = sessionQuestions,
                    chatMessages = listOf(welcomeMsg),
                    activePdfContextSummary = summaryLabel,
                    activePdfContextShortSummary = shortSummaryLabel
                )
                return@launch
            }

            val p = preferences.value
            val retrievedSession = retrievePdfContextForTopics(chosenIds)
            val topicMap = topics.value.associateBy { it.id }
            val topicNames = chosenIds.mapNotNull { topicMap[it]?.name }
            val sessionContextSummary = formatRetrievedContextSummary(retrievedSession, topicNames)
            val reminderEntry = sessionQuestions.firstOrNull()?.let { firstQ ->
                ErrorMemoryHelper.findMatchingUnresolvedErrorsForQuestion(topicUnresolvedErrors, firstQ).firstOrNull()
            } ?: topicUnresolvedErrors.firstOrNull()
            val preReminder = if (mode != StudyMode.EXAM_SIMULATION && reminderEntry != null) {
                ErrorMemoryHelper.buildPreReviewReminder(reminderEntry, p.personality, p.profanityIntensity)
            } else ""

            _penguinReaction.update { it.copy(mood = PenguinReactionMood.IDLE, message = null) }
            _studyState.value = StudySessionUiState(
                isActive = true,
                attemptId = UUID.randomUUID().toString(),
                mode = mode,
                selectedTopicIds = chosenIds,
                questions = sessionQuestions,
                currentIndex = 0,
                activePdfContextSummary = sessionContextSummary,
                preReviewReminder = preReminder
            )
        }
    }

    /**
     * Single unified preparation path shared by "Recuerdo Activo" (ACTIVE_STUDY)
     * and "Simulacro de Examen" (EXAM_SIMULATION).
     * Reuses already-anchored non-reported questions + manual cards, and generates any missing
     * questions strictly from ONE eligible PDF fragment at a time via DocumentAnchoredQuestionGenerator.
     */
    private suspend fun prepareAnchoredSessionQuestions(
        topicIds: Set<Long>,
        targetCount: Int
    ): List<StudyQuestionEntity> {
        val topicIdList = topicIds.toList()
        if (topicIdList.isEmpty()) return emptyList()

        val existingPdfIds = existingPdfIdsSnapshot()
        val savedQuestions = OrphanContentFilter.filterQuestions(
            dao.getPrioritizedQuestionsForTopics(topicIdList),
            existingPdfIds
        )
        val validExisting = savedQuestions.filter { q ->
            !q.isReportedBad && (q.sourceExcerpt.isNotBlank() || q.sourceHint == "Tarjeta propia")
        }.toMutableList()

        if (validExisting.size >= targetCount) {
            return validExisting.take(targetCount)
        }

        val chunks = dao.getChunksForTopics(topicIdList)
        if (chunks.isNotEmpty()) {
            val pdfsWithTopics = dao.getPdfsWithTopicsOnce()
            val titlesById = pdfsWithTopics.associate { it.pdf.id to it.pdf.title }
            val fileNamesById = pdfsWithTopics.associate { it.pdf.id to it.pdf.originalFileName }
            val topicIdByPdfId = pdfsWithTopics.associate { pwt ->
                val matchedTopic = pwt.topics.firstOrNull { it.id in topicIds }?.id ?: topicIdList.first()
                pwt.pdf.id to matchedTopic
            }
            val eligibleFragments = com.example.data.ai.DocumentAnchoredQuestionGenerator.filterEligibleFragments(
                chunks = chunks,
                pdfTitlesById = titlesById,
                pdfFileNamesById = fileNamesById,
                topicIdByPdfId = topicIdByPdfId,
                defaultTopicId = topicIdList.first()
            )
            if (eligibleFragments.isNotEmpty()) {
                val missing = targetCount - validExisting.size
                val existingTexts = savedQuestions.map { it.questionText }.toSet()
                val batch = com.example.data.ai.DocumentAnchoredQuestionGenerator.generateAnchoredQuestions(
                    aiService = ai,
                    fragments = eligibleFragments,
                    existingQuestionTexts = existingTexts,
                    desiredCount = missing,
                    isOnline = isOnline.value
                )
                if (batch.questions.isNotEmpty()) {
                    dao.insertQuestions(batch.questions)
                    if (batch.statusNote.isNotBlank()) {
                        showBanner(batch.statusNote)
                    }
                    val refreshed = OrphanContentFilter.filterQuestions(
                        dao.getPrioritizedQuestionsForTopics(topicIdList),
                        existingPdfIds
                    )
                    return refreshed.filter { q ->
                        !q.isReportedBad && (q.sourceExcerpt.isNotBlank() || q.sourceHint == "Tarjeta propia")
                    }.take(targetCount)
                }
            }
        }
        return validExisting.take(targetCount)
    }

    fun reportCurrentQuestionBad() {
        val st = _studyState.value
        val question = st.questions.getOrNull(st.currentIndex) ?: return
        viewModelScope.launch {
            if (question.id > 0L) {
                dao.reportQuestionBad(question.id)
            }
            val remaining = st.questions.toMutableList().also { list ->
                if (st.currentIndex in list.indices) list.removeAt(st.currentIndex)
            }
            showBanner("Pregunta reportada y ocultada. No volverá a aparecer.")
            if (remaining.isEmpty()) {
                _studyState.update {
                    it.copy(
                        questions = emptyList(),
                        feedback = null,
                        userAnswer = "",
                        selectedOptionIndex = null,
                        followUpAnswer = "",
                        followUpCheckedMessage = null
                    )
                }
                finishSession()
            } else {
                val nextIdx = st.currentIndex.coerceAtMost(remaining.lastIndex)
                _studyState.update {
                    it.copy(
                        questions = remaining,
                        currentIndex = nextIdx,
                        feedback = null,
                        userAnswer = "",
                        selectedOptionIndex = null,
                        followUpAnswer = "",
                        followUpCheckedMessage = null,
                        miniChallengeSkipped = false
                    )
                }
            }
        }
    }

    private suspend fun retrievePdfContextForTopics(
        topicIds: Set<Long>,
        queryText: String = "",
        preferredPage: Int? = null,
        maxChars: Int = PdfContextRetriever.DEFAULT_CONTEXT_MAX_CHARS,
        maxChunks: Int = PdfContextRetriever.DEFAULT_MAX_CHUNKS
    ): RetrievedPdfContext {
        return contextRetriever.retrieveForTopics(
            topicIds = topicIds,
            queryText = queryText,
            preferredPage = preferredPage,
            maxChars = maxChars,
            maxChunks = maxChunks
        )
    }

    private fun formatRetrievedContextSummary(
        retrieved: RetrievedPdfContext,
        topicNames: List<String>
    ): String {
        if (retrieved.excerpts.isEmpty()) {
            return "Sin fragmentos de PDF cargados todavía"
        }
        val spanNote = if (retrieved.pageSpanSummary.isNotBlank()) " (${retrieved.pageSpanSummary})" else ""
        val conceptsNote = if (retrieved.targetConcepts.isNotEmpty()) " • ${retrieved.targetConcepts.size} conceptos del mapa" else ""
        return "${retrieved.excerpts.size} fragmentos activos$spanNote$conceptsNote • ${topicNames.joinToString(", ").ifBlank { "tus PDFs" }}"
    }

    private fun formatRetrievedContextShortSummary(retrieved: RetrievedPdfContext): String {
        if (retrieved.excerpts.isEmpty()) return "Sin fragmentos cargados"
        val fragLabel = "${retrieved.excerpts.size} ${if (retrieved.excerpts.size == 1) "fragmento" else "fragmentos"}"
        val conceptCount = retrieved.targetConcepts.size
        return if (conceptCount > 0) {
            "$fragLabel · $conceptCount ${if (conceptCount == 1) "concepto" else "conceptos"}"
        } else {
            fragLabel
        }
    }

    private fun buildTutorWelcomeMessage(
        personality: AiPersonality,
        profanityIntensity: Int,
        topicNames: List<String>,
        hasPdfs: Boolean,
        topicUnresolvedErrors: List<ErrorHistoryEntity> = emptyList()
    ): TutorChatMessage {
        val topicLabel = topicNames.joinToString(", ").ifBlank { "tus temas" }
        val baseText = when (personality) {
            AiPersonality.STRICT_DRILL -> if (hasPdfs) {
                when (profanityIntensity.coerceIn(1, 3)) {
                    3 -> "Soy Dr. Toshiro Nakamura. Vamos directo al punto: ya tengo tus PDFs de $topicLabel frente a mí. Aquí no solapo excusas ni respuestas mediocres; si sueltas una pendejada te lo diré sin filtro y con sarcasmo antes de explicártelo con precisión. A ver, demuestra qué sabes."
                    2 -> "Soy Dr. Toshiro Nakamura. Aquí no venimos a pasear: ya tengo tus PDFs de $topicLabel listos. Espero respuestas precisas y fundamentadas; si fallas, seré duro y directo antes de corregirte paso a paso. ¿Qué quieres atacar primero?"
                    else -> "Soy Dr. Toshiro Nakamura. Ya tengo tus PDFs de $topicLabel listos. Vamos con buena actitud, pero con estándar alto: sin rodeos, dime qué duda tienes o ponte a prueba y yo me aseguro de que lo domines."
                }
            } else {
                "Soy Dr. Toshiro Nakamura. No veo PDFs cargados en $topicLabel todavía. Sube tus documentos primero para exigirte sobre tu material real; mientras tanto dime qué duda puntual tienes."
            }
            AiPersonality.CALM_MENTOR -> if (hasPdfs) {
                "¡Hola! Qué gusto estudiar contigo, soy la Dra. Sofía Méndez. Ya tengo tus PDFs de $topicLabel. Vamos paso a paso y sin prisas: dime qué parte quieres revisar y nos aseguramos juntos de que todo quede clarísimo."
            } else {
                "¡Hola! Soy la Dra. Sofía Méndez. Aún no veo PDFs cargados en $topicLabel; cuando los subas, los revisamos paso a paso con calma y ejemplos claros."
            }
            AiPersonality.OPTIMISTIC_COACH -> if (hasPdfs) {
                "¡Qué tal! Soy el Dr. Marco Rivas y ya traigo listos tus PDFs de $topicLabel. Dime qué te cuesta fijar y lo volvemos inolvidable con trucos de memoria y comparaciones sencillas."
            } else {
                "¡Qué tal! Soy el Dr. Marco Rivas. Aún no hay PDFs cargados en $topicLabel, pero en cuanto los importes armamos trucos para memorizar cada idea clave."
            }
            AiPersonality.CLINICAL_CASES -> if (hasPdfs) {
                "Hola, soy la Dra. Valeria Castellanos. Ya revisé tus PDFs de $topicLabel. Pasemos visita: elige un tema y lo aterrizamos con un caso clínico inventado fiel a tu material."
            } else {
                "Hola, soy la Dra. Valeria Castellanos. Aún no hay PDFs en $topicLabel; cuando subas tu material, lo entrenamos con casos clínicos inventados."
            }
            AiPersonality.COMPETITIVE_COACH -> if (hasPdfs) {
                "¡En sus marcas! Soy la Dra. Camila Herrera. Ya tengo tus PDFs de $topicLabel listos: vamos a buscar precisión en cada detalle y a superar tu marca personal. ¿Por qué tema arrancamos?"
            } else {
                "¡En sus marcas! Soy la Dra. Camila Herrera. Cuando subas tus PDFs de $topicLabel, los entrenamos con retos ágiles y mucho ojo al detalle."
            }
            AiPersonality.KIND_PSYCHOLOGIST -> if (hasPdfs) {
                "Hola, me alegra acompañarte hoy. Soy Psicólogo Diego. Ya tengo tus PDFs de $topicLabel listos para verlos con calma, ejemplos claros y pausas cuando lo necesites.\n${com.example.model.TutorCrisisSafety.DIEGO_AI_DISCLAIMER}."
            } else {
                "Hola, soy Psicólogo Diego. Cuando subas tus PDFs de $topicLabel, avanzamos con calma, sin presión y con pequeños pasos.\n${com.example.model.TutorCrisisSafety.DIEGO_AI_DISCLAIMER}."
            }
        }
        val reminder = topicUnresolvedErrors.firstOrNull()?.let { latest ->
            "\n\n" + ErrorMemoryHelper.buildPreReviewReminder(latest, personality, profanityIntensity)
        }.orEmpty()
        return TutorChatMessage(
            id = "welcome_${System.currentTimeMillis()}",
            isUser = false,
            speakerName = personality.characterName,
            personality = personality,
            text = baseText + reminder,
            missingMaterialInfo = !hasPdfs
        )
    }

    fun updateChatInput(text: String) {
        _studyState.update { it.copy(chatInput = text) }
    }

    fun sendTutorChatMessage(overridePrompt: String? = null, retryErrorMessageId: String? = null) {
        val st = _studyState.value
        val promptText = (overridePrompt ?: st.chatInput).trim()
        if (promptText.isBlank() || st.isChatReplying) return

        network.refresh()
        val p = preferences.value
        val cleanedHistory = if (retryErrorMessageId != null) {
            st.chatMessages.filterNot { it.id == retryErrorMessageId }
        } else {
            st.chatMessages
        }
        val shouldAppendUser = retryErrorMessageId == null
        val userEntry = TutorChatMessage(
            id = "u_${System.currentTimeMillis()}_${cleanedHistory.size}",
            isUser = true,
            speakerName = "Tú",
            personality = p.personality,
            text = promptText
        )
        val priorHistory = cleanedHistory.filterNot { it.isError }.map { it.isUser to it.text }

        if (com.example.model.TutorCrisisSafety.detectSelfHarmOrSuicide(promptText)) {
            val crisisReply = TutorChatMessage(
                id = "safety_${System.currentTimeMillis()}",
                isUser = false,
                speakerName = p.personality.characterName,
                personality = p.personality,
                text = com.example.model.TutorCrisisSafety.CRISIS_RESPONSE_MESSAGE
            )
            _studyState.update {
                it.copy(
                    chatMessages = (if (shouldAppendUser) cleanedHistory + userEntry else cleanedHistory) + crisisReply,
                    chatInput = if (overridePrompt == null && retryErrorMessageId == null) "" else it.chatInput,
                    isChatReplying = false
                )
            }
            return
        }

        _studyState.update {
            it.copy(
                chatMessages = if (shouldAppendUser) cleanedHistory + userEntry else cleanedHistory,
                chatInput = if (overridePrompt == null && retryErrorMessageId == null) "" else it.chatInput,
                isChatReplying = true
            )
        }

        viewModelScope.launch {
            try {
                val preferredPage = PdfContextRetriever.extractFirstPageNumber(promptText)
                val retrieved = retrievePdfContextForTopics(
                    topicIds = st.selectedTopicIds,
                    queryText = promptText,
                    preferredPage = preferredPage,
                    maxChars = 24_000,
                    maxChunks = 24
                )
                val localChunks = if (st.selectedTopicIds.isNotEmpty()) {
                    dao.getChunksForTopics(st.selectedTopicIds.toList())
                } else {
                    dao.getAllChunksOnce()
                }.distinctBy { it.id }
                val pdfTitlesById = dao.getPdfsWithTopicsOnce().associate { it.pdf.id to it.pdf.title }
                val contextText = retrieved.formattedContext
                val topicMap = topics.value.associateBy { it.id }
                val topicNames = st.selectedTopicIds.mapNotNull { topicMap[it]?.name }
                    .ifEmpty { topics.value.map { it.name } }

                val topicWeakErrorsContext = ErrorMemoryHelper.formatTopicErrorsForAi(
                    ErrorMemoryHelper.filterUnresolvedForTopics(
                        dao.getAllErrorHistoryOnce(),
                        st.selectedTopicIds
                    )
                )
                val canUseMarcoWaterJoke = p.personality == AiPersonality.OPTIMISTIC_COACH &&
                    p.marcoWaterJokeEnabled &&
                    !marcoWaterJokeUsedInChat
                val streamingBotId = "bot_${System.currentTimeMillis()}"
                val reply = ai.chatWithTutor(
                    userMessage = promptText,
                    recentHistory = priorHistory,
                    pdfContextText = contextText,
                    topicNames = topicNames,
                    personality = p.personality,
                    profanityIntensity = p.profanityIntensity,
                    isOnline = isOnline.value,
                    localChunks = localChunks,
                    pdfTitlesById = pdfTitlesById,
                    preferredPage = preferredPage,
                    allowMarcoWaterJoke = canUseMarcoWaterJoke,
                    topicWeakErrorsContext = topicWeakErrorsContext,
                    onPartialReplyText = { partialText ->
                        val partialEntry = TutorChatMessage(
                            id = streamingBotId,
                            isUser = false,
                            speakerName = p.personality.characterName,
                            personality = p.personality,
                            text = partialText
                        )
                        _studyState.update { cur ->
                            val idx = cur.chatMessages.indexOfFirst { it.id == streamingBotId }
                            val updated = if (idx >= 0) {
                                cur.chatMessages.toMutableList().apply { set(idx, partialEntry) }
                            } else {
                                cur.chatMessages + partialEntry
                            }
                            cur.copy(chatMessages = updated)
                        }
                    }
                )
                if (canUseMarcoWaterJoke &&
                    (reply.text.contains("atragant", ignoreCase = true) ||
                        reply.text.contains("cof, cof", ignoreCase = true))
                ) {
                    marcoWaterJokeUsedInChat = true
                }
                val botEntry = TutorChatMessage(
                    id = streamingBotId,
                    isUser = false,
                    speakerName = p.personality.characterName,
                    personality = p.personality,
                    text = reply.text,
                    missingMaterialInfo = reply.missingMaterialInfo,
                    usedOfflineFallback = reply.usedOfflineFallback,
                    citedPdfId = reply.citedPdfId,
                    citedPage = reply.citedPage
                )
                _studyState.update { cur ->
                    val idx = cur.chatMessages.indexOfFirst { it.id == streamingBotId }
                    val updated = if (idx >= 0) {
                        cur.chatMessages.toMutableList().apply { set(idx, botEntry) }
                    } else {
                        cur.chatMessages + botEntry
                    }
                    cur.copy(
                        chatMessages = updated,
                        isChatReplying = false,
                        activePdfContextSummary = formatRetrievedContextSummary(retrieved, topicNames),
                        activePdfContextShortSummary = formatRetrievedContextShortSummary(retrieved)
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val friendlyErr = ai.toFriendlySpanishError(e)
                val errorEntry = TutorChatMessage(
                    id = "err_${System.currentTimeMillis()}",
                    isUser = false,
                    speakerName = p.personality.characterName,
                    personality = p.personality,
                    text = friendlyErr.ifBlank { "No se pudo obtener respuesta. Revisa tu conexión e inténtalo de nuevo." },
                    isError = true,
                    retryPrompt = promptText
                )
                _studyState.update {
                    it.copy(
                        chatMessages = it.chatMessages.filterNot { m -> m.id.startsWith("bot_") && m.text.isBlank() } + errorEntry,
                        isChatReplying = false
                    )
                }
            }
        }
    }

    fun clearTutorChat() {
        marcoWaterJokeUsedInChat = false
        viewModelScope.launch {
            val st = _studyState.value
            val p = preferences.value
            val retrieved = retrievePdfContextForTopics(st.selectedTopicIds)
            val topicMap = topics.value.associateBy { it.id }
            val topicNames = st.selectedTopicIds.mapNotNull { topicMap[it]?.name }
            val topicErrors = ErrorMemoryHelper.filterUnresolvedForTopics(dao.getAllErrorHistoryOnce(), st.selectedTopicIds)
            val welcome = buildTutorWelcomeMessage(p.personality, p.profanityIntensity, topicNames, retrieved.excerpts.isNotEmpty(), topicErrors)
            _studyState.update {
                it.copy(
                    chatMessages = listOf(welcome),
                    chatInput = "",
                    isChatReplying = false,
                    activePdfContextSummary = formatRetrievedContextSummary(retrieved, topicNames),
                    activePdfContextShortSummary = formatRetrievedContextShortSummary(retrieved)
                )
            }
        }
    }

    fun askTutorChatAboutCurrentQuestion() {
        val st = _studyState.value
        val question = st.questions.getOrNull(st.currentIndex) ?: return
        val fb = st.feedback
        val prefill = if (fb != null && !fb.isCorrect) {
            "Sobre '${question.keyConcept}', no me quedó del todo claro por qué fallé. ¿Me lo explicas según mis PDFs?"
        } else {
            "Explícame con más detalle '${question.keyConcept}' basándote en mis PDFs."
        }
        viewModelScope.launch {
            val p = preferences.value
            val retrieved = retrievePdfContextForTopics(
                topicIds = st.selectedTopicIds,
                queryText = "${question.keyConcept} ${question.questionText}",
                preferredPage = PdfContextRetriever.extractFirstPageNumber(question.sourceHint)
            )
            val topicMap = topics.value.associateBy { it.id }
            val topicNames = st.selectedTopicIds.mapNotNull { topicMap[it]?.name }
            val topicErrors = ErrorMemoryHelper.filterUnresolvedForTopics(dao.getAllErrorHistoryOnce(), st.selectedTopicIds)
            val welcome = buildTutorWelcomeMessage(p.personality, p.profanityIntensity, topicNames, retrieved.excerpts.isNotEmpty(), topicErrors)
            _studyState.update {
                it.copy(
                    mode = StudyMode.TUTOR_CHAT,
                    chatMessages = if (it.chatMessages.isEmpty()) listOf(welcome) else it.chatMessages,
                    chatInput = prefill,
                    activePdfContextSummary = formatRetrievedContextSummary(retrieved, topicNames),
                    activePdfContextShortSummary = formatRetrievedContextShortSummary(retrieved)
                )
            }
        }
    }

    fun startLiveOralExamConnection() {
        if (!isOnline.value) {
            showBanner("El Examen Oral en Vivo requiere conexión a internet para streaming de audio bidireccional.")
            return
        }
        liveOralAttemptId = UUID.randomUUID().toString()
        val st = _studyState.value
        val p = preferences.value
        val topicMap = topics.value.associateBy { it.id }
        val topicNames = st.selectedTopicIds.mapNotNull { topicMap[it]?.name }
            .ifEmpty { topics.value.map { it.name } }
        viewModelScope.launch {
            val querySeed = (topicNames + st.questions.take(12).map { it.keyConcept }).joinToString(" ")
            val retrieved = retrievePdfContextForTopics(
                topicIds = st.selectedTopicIds,
                queryText = querySeed,
                maxChars = 18_000,
                maxChunks = 24
            )
            val existingPdfIds = existingPdfIdsSnapshot()
            val validOralQuestions = OrphanContentFilter.filterQuestions(st.questions, existingPdfIds)
            val topicWeakErrorsContext = ErrorMemoryHelper.formatTopicErrorsForAi(
                ErrorMemoryHelper.filterUnresolvedForTopics(
                    OrphanContentFilter.filterErrors(dao.getAllErrorHistoryOnce(), existingPdfIds),
                    st.selectedTopicIds
                )
            )
            liveOral.startLiveExam(
                personality = p.personality,
                profanityIntensity = p.profanityIntensity,
                voiceProfile = p.voiceProfile,
                topicNames = topicNames,
                sampleQuestions = validOralQuestions,
                pdfExcerpts = retrieved.excerpts,
                marcoWaterJokeEnabled = p.marcoWaterJokeEnabled,
                topicWeakErrorsContext = topicWeakErrorsContext
            )
        }
    }

    fun stopLiveOralExamConnection() {
        liveOral.stopLiveExam()
    }

    fun toggleLiveMicMute() {
        liveOral.toggleMicMute()
    }

    fun sendLiveOralNudge(text: String) {
        liveOral.sendTextNudge(text)
    }

    fun recordLiveOralTurn(isCorrect: Boolean) {
        liveOral.recordOralTurnResult(isCorrect)
        if (isCorrect) {
            awardFish(1, "Respuesta oral correcta")
            triggerPenguinReaction(PenguinReactionMood.CELEBRATING, "¡Buena respuesta oral! +1 pez 🐟")
        } else {
            triggerPenguinReaction(PenguinReactionMood.ENCOURAGING, "¡Ánimo! Toma nota de la corrección y sigue con la siguiente.")
        }
    }

    fun finishLiveOralExamSession() {
        val st = _studyState.value
        if (st.completionRewardGranted) return
        val oral = liveOral.uiState.value
        liveOral.stopLiveExam()
        val asked = oral.questionsAskedCount.coerceAtLeast(1)
        val correct = oral.correctOralCount
        val score = ((correct.toFloat() / asked.toFloat()) * 100f).roundToInt()
        val gradeOutOf10 = (((correct.toFloat() / asked.toFloat()) * 100f).roundToInt() / 10f).coerceIn(0f, 10f)
        val lessonFish = PenguinMascotState.calculateLessonFishReward(gradeOutOf10)
        val topicMap = topics.value.associateBy { it.id }
        val topicSummary = st.selectedTopicIds.mapNotNull { topicMap[it]?.name }.joinToString(", ")

        val sessionEntity = StudySessionEntity(
            mode = StudyMode.LIVE_ORAL_EXAM.id,
            topicNamesSummary = topicSummary.ifBlank { "Examen Oral en Vivo" },
            totalQuestions = asked,
            correctCount = correct,
            scorePercent = score,
            failedTopicsSummary = ""
        )
        viewModelScope.launch {
            var grantedFish = 0
            if (oral.questionsAskedCount > 0) {
                _wokenUpThisSession.value = true
                dao.insertSession(sessionEntity)
                val todayKey = SpacedRepetitionPlanner.todayDateKey()
                val yesterdayKey = SpacedRepetitionPlanner.todayDateKey(System.currentTimeMillis() - 86_400_000L)
                prefs.markPlanDayCompleted(todayKey)
                val streak = prefs.recordDailyStudyStreak(todayKey, yesterdayKey)
                val milestoneHit = PenguinPhraseBank.streakMilestones.firstOrNull {
                    it == streak && it !in penguinState.value.celebratedMilestones
                }
                if (milestoneHit != null) {
                    prefs.markStreakMilestoneCelebrated(milestoneHit)
                }
                val (granted, newBalance) = prefs.awardLessonCompletionFish(liveOralAttemptId, lessonFish)
                if (granted) {
                    grantedFish = lessonFish
                    _lastPenguinRewardNotice.value = if (milestoneHit != null) {
                        "¡Hito de $milestoneHit días de racha! +$lessonFish pescados para ${penguinState.value.petName} (Saldo: $newBalance)"
                    } else {
                        "Nota ${formatGrade10(gradeOutOf10)}/10: +$lessonFish pescados para ${penguinState.value.petName} (Saldo: $newBalance)"
                    }
                }
                triggerPenguinReaction(
                    mood = when {
                        milestoneHit != null || gradeOutOf10 >= 7.0f -> PenguinReactionMood.CELEBRATING
                        gradeOutOf10 >= 1.0f -> PenguinReactionMood.CRYING
                        else -> PenguinReactionMood.SAD_GENTLE
                    },
                    message = when {
                        milestoneHit != null -> PenguinPhraseBank.streakMilestonePhrase(milestoneHit)
                        gradeOutOf10 >= 7.0f ->
                            "¡Gran examen oral (${formatGrade10(gradeOutOf10)}/10)! Ganaste +$grantedFish pescados 🐟"
                        gradeOutOf10 >= 1.0f ->
                            "Completaste el examen oral (${formatGrade10(gradeOutOf10)}/10) y sumaste +$grantedFish pescado(s). ¡Vamos a reforzar!"
                        else ->
                            "Examen oral completado (${formatGrade10(gradeOutOf10)}/10). Nota 1 a 6 = +1 🐟 y nota 7 a 10 = +5 🐟."
                    },
                    soundOverride = if (milestoneHit != null) PenguinSoundEffect.STREAK_CELEBRATION else null
                )
            }
            _studyState.update {
                it.copy(
                    completedSessionSummary = sessionEntity,
                    lessonGradeOutOf10 = gradeOutOf10,
                    lessonFishEarned = grantedFish,
                    completionRewardGranted = true
                )
            }
        }
    }

    fun updateUserAnswer(text: String) {
        _studyState.update { it.copy(userAnswer = text) }
    }

    fun selectMultipleChoiceOption(index: Int, optionText: String) {
        _studyState.update { it.copy(selectedOptionIndex = index, userAnswer = optionText) }
    }

    fun evaluateCurrentAnswer() {
        val st = _studyState.value
        val question = st.questions.getOrNull(st.currentIndex) ?: return
        val answer = st.userAnswer.trim()
        if (answer.isBlank()) {
            showBanner("Intenta responder primero antes de evaluar. El recuerdo activo requiere esfuerzo previo.")
            return
        }

        viewModelScope.launch {
            _studyState.update { it.copy(isEvaluating = true) }
            try {
                val directChunkText = question.chunkId?.let { cid ->
                    question.pdfId?.let { pid ->
                        dao.getChunksForPdfOnce(pid).firstOrNull { it.id == cid }?.contentText
                    }
                }.orEmpty()
                val preferredPage = PdfContextRetriever.extractFirstPageNumber(question.sourceHint)
                val retrievedEval = if (question.pdfId != null) {
                    contextRetriever.retrieveForPdf(
                        pdfId = question.pdfId,
                        queryText = "${question.keyConcept} ${question.questionText}",
                        preferredPage = preferredPage,
                        maxChars = 9000,
                        maxChunks = 8
                    )
                } else {
                    contextRetriever.retrieveForTopics(
                        topicIds = setOf(question.topicId),
                        queryText = "${question.keyConcept} ${question.questionText}",
                        preferredPage = preferredPage,
                        maxChars = 9000,
                        maxChunks = 8
                    )
                }
                val chunkContext = buildString {
                    if (directChunkText.isNotBlank()) {
                        append("[Fragmento directo ${question.sourceHint}]\n").append(directChunkText.take(4500)).append("\n\n")
                    }
                    if (retrievedEval.formattedContext.isNotBlank()) {
                        append(retrievedEval.formattedContext)
                    }
                }.take(9000)

                val p = preferences.value
                val isAnchoredMode = st.mode == StudyMode.ACTIVE_STUDY || st.mode == StudyMode.EXAM_SIMULATION
                val allErrorsForQuestion = dao.getAllErrorHistoryOnce()
                val matchingUnresolvedErrors = ErrorMemoryHelper.findMatchingUnresolvedErrorsForQuestion(
                    allErrors = allErrorsForQuestion,
                    question = question,
                    explicitErrorId = st.retryErrorEntryId
                )
                val topicErrorsForEval = matchingUnresolvedErrors.ifEmpty {
                    ErrorMemoryHelper.filterUnresolvedForTopics(allErrorsForQuestion, setOf(question.topicId), maxCount = 3)
                }
                val topicWeakErrorsContext = ErrorMemoryHelper.formatTopicErrorsForAi(topicErrorsForEval, maxCount = 3)

                val rawFeedback = if (st.mode == StudyMode.INFINITE_EXAM || st.mode == StudyMode.SMART_REVIEW) {
                    // Zero extra Gemini calls: local explanation templates in the tutor's style
                    TutorExplanationTemplates.evaluateExamAnswerLocally(
                        question = question,
                        userAnswer = answer,
                        personality = p.personality,
                        profanityIntensity = p.profanityIntensity
                    )
                } else if (isAnchoredMode && question.sourceExcerpt.isNotBlank() && !isOnline.value) {
                    com.example.data.ai.DocumentAnchoredQuestionGenerator.buildAnchoredLocalEvaluation(
                        question = question,
                        userAnswer = answer,
                        personality = p.personality,
                        profanityIntensity = p.profanityIntensity
                    )
                } else if (question.questionType == "MULTIPLE_CHOICE" && !isOnline.value) {
                    val exact = answer.equals(question.correctAnswer.trim(), ignoreCase = true)
                    val mcComment = when (p.personality) {
                        AiPersonality.STRICT_DRILL -> if (exact) {
                            when (p.profanityIntensity.coerceIn(1, 3)) {
                                3 -> "Dr. Toshiro Nakamura: Por fin una elección correcta. Así se responde, sin adivinar; sigue así."
                                2 -> "Dr. Toshiro Nakamura: Correcto. Eso alcanza el nivel exigido; no bajes el ritmo."
                                else -> "Dr. Toshiro Nakamura: Correcto. Así se responde, sin dudar."
                            }
                        } else {
                            when (p.profanityIntensity.coerceIn(1, 3)) {
                                3 -> "Dr. Toshiro Nakamura: Qué mierda de elección, no mames. Elegiste '$answer' al azar sin pensar; déjate de pendejadas y memoriza lo correcto:"
                                2 -> "Dr. Toshiro Nakamura: Elección incorrecta. No inventes ni elijas al tanteo; corrige esto ahora:"
                                else -> "Dr. Toshiro Nakamura: Respuesta floja e incorrecta. No dominas la distinción clave de ${question.keyConcept}; revísala:"
                            }
                        }
                        AiPersonality.CALM_MENTOR -> if (exact) {
                            "Dra. Sofía Méndez: ¡Muy bien! Elegiste la opción correcta con claridad."
                        } else {
                            "Dra. Sofía Méndez: Tranquilo, vamos paso a paso para ver por qué esa opción no era y fijar un ejemplo claro."
                        }
                        AiPersonality.OPTIMISTIC_COACH -> if (exact) {
                            "Dr. Marco Rivas: ¡Excelente acierto! Fija ese concepto con un truco mental rápido."
                        } else {
                            "Dr. Marco Rivas: ¡Buen intento! Armemos un truco o asociación para que no se te vuelva a ir."
                        }
                        AiPersonality.CLINICAL_CASES -> if (exact) {
                            "Dra. Valeria Castellanos: ¡Buen criterio clínico! Identificaste el punto exacto del caso."
                        } else {
                            "Dra. Valeria Castellanos: En un caso clínico real, '$answer' no encajaría. Veamos el dato correcto según tu PDF."
                        }
                        AiPersonality.COMPETITIVE_COACH -> if (exact) {
                            "Dra. Camila Herrera: ¡Punto directo al marcador! Gran velocidad y precisión."
                        } else {
                            "Dra. Camila Herrera: Se te escapó este punto en el cronómetro. Fija la correcta y vamos por la revancha."
                        }
                        AiPersonality.KIND_PSYCHOLOGIST -> if (exact) {
                            "Psicólogo Diego: ¡Excelente! Respira y reconoce tu avance en este tema."
                        } else {
                            "Psicólogo Diego: No pasa nada equivocarse, sirve para aprender. Hagamos una pausa breve y veámoslo con calma."
                        }
                    }
                    val mcWhy = when (p.personality) {
                        AiPersonality.CALM_MENTOR -> if (exact) {
                            "Cumple exactamente con la definición de ${question.keyConcept}. Ejemplo práctico: úsalo como regla fija cuando compares opciones parecidas."
                        } else {
                            "Paso 1: '$answer' no cumple la condición clave de ${question.keyConcept}. Paso 2 (ejemplo): la opción correcta '${question.correctAnswer}' sí respeta el criterio de tu PDF."
                        }
                        AiPersonality.OPTIMISTIC_COACH -> if (exact) {
                            "Coincide exactamente con ${question.keyConcept} en tu PDF."
                        } else {
                            "Truco para memorizar: compara tu elección con la idea principal de ${question.keyConcept}; '${question.correctAnswer}' encaja directo con la causa del tema."
                        }
                        AiPersonality.STRICT_DRILL -> if (exact) {
                            "Coincide con el criterio exacto de ${question.keyConcept}."
                        } else {
                            "'$answer' contradice la condición central de ${question.keyConcept} establecida en tu PDF."
                        }
                        AiPersonality.CLINICAL_CASES -> if (exact) {
                            "Respalda adecuadamente la presentación de ${question.keyConcept} en un paciente."
                        } else {
                            "En el manejo clínico, '$answer' no explica el cuadro descrito para ${question.keyConcept}; la respuesta respaldada es '${question.correctAnswer}'."
                        }
                        AiPersonality.COMPETITIVE_COACH -> if (exact) {
                            "Elegiste con precisión bajo presión el criterio de ${question.keyConcept}."
                        } else {
                            "Error rápido en ${question.keyConcept}: descartaste '${question.correctAnswer}' por '$answer'. Memoriza la diferencia para el próximo reto."
                        }
                        AiPersonality.KIND_PSYCHOLOGIST -> if (exact) {
                            "Conectaste muy bien la idea cotidiana con ${question.keyConcept}."
                        } else {
                            "Cuando hay prisa o nervios es fácil confundir '$answer' con '${question.correctAnswer}'. Revisa con calma la base de ${question.keyConcept}."
                        }
                    }
                    val mcFollowUp = when (p.personality) {
                        AiPersonality.CALM_MENTOR -> "Antes de avanzar: ¿por qué descartarías la opción que elegiste al principio?"
                        AiPersonality.OPTIMISTIC_COACH -> "Crea tu propio truco corto: ¿qué palabra te recuerda a '${question.correctAnswer}'?"
                        AiPersonality.STRICT_DRILL -> "Justifica ahora por qué '${question.correctAnswer}' es la única opción válida."
                        AiPersonality.CLINICAL_CASES -> "¿Qué hallazgo en un paciente te haría confirmar '${question.correctAnswer}'?"
                        AiPersonality.COMPETITIVE_COACH -> "Reto exprés (10 s): resume '${question.correctAnswer}' en una frase."
                        AiPersonality.KIND_PSYCHOLOGIST -> "Sin prisa: ¿con qué situación de la vida diaria relacionas '${question.correctAnswer}'?"
                    }
                    EvaluationFeedback(
                        isCorrect = exact,
                        isPartial = false,
                        scorePercent = if (exact) 100 else 0,
                        whatIsWrong = if (exact) "Selección correcta." else "Elegiste '$answer' en lugar de '${question.correctAnswer}'.",
                        whyIsWrong = mcWhy,
                        howToFix = "Respuesta correcta según tu material: ${question.correctAnswer}",
                        followUpQuestion = mcFollowUp,
                        senseiComment = mcComment,
                        usedOfflineFallback = true
                    )
                } else {
                    val rawEval = ai.evaluateAnswer(
                        question = question,
                        userAnswer = answer,
                        chunkContext = chunkContext,
                        personality = p.personality,
                        profanityIntensity = p.profanityIntensity,
                        isOnline = isOnline.value,
                        topicWeakErrorsContext = topicWeakErrorsContext
                    )
                    if (isAnchoredMode && question.sourceExcerpt.isNotBlank() && "Cita del fragmento:" !in rawEval.whyIsWrong) {
                        rawEval.copy(
                            whyIsWrong = "${rawEval.whyIsWrong}\nCita del fragmento: «${question.sourceExcerpt}»"
                        )
                    } else {
                        rawEval
                    }
                }
                val resolvedErrorOnSuccess = if (rawFeedback.isCorrect) matchingUnresolvedErrors.firstOrNull() else null
                val feedback = if (resolvedErrorOnSuccess != null) {
                    val overcomeMsg = ErrorMemoryHelper.buildErrorOvercomeMessage(
                        entry = resolvedErrorOnSuccess,
                        personality = p.personality,
                        profanityIntensity = p.profanityIntensity,
                        newCorrectAnswer = answer
                    )
                    val mergedComment = listOf(overcomeMsg, rawFeedback.senseiComment)
                        .filter { it.isNotBlank() }
                        .joinToString("\n")
                    rawFeedback.copy(senseiComment = mergedComment)
                } else {
                    rawFeedback
                }

                // Update spaced repetition priority
                val now = System.currentTimeMillis()
                val newEase = when {
                    feedback.isCorrect -> (question.easeFactor + 0.15f).coerceAtMost(3.2f)
                    feedback.isPartial -> question.easeFactor
                    else -> (question.easeFactor - 0.30f).coerceAtLeast(1.3f)
                }
                val newInterval = when {
                    !feedback.isCorrect -> 1
                    question.intervalHours == 0 -> 12
                    else -> (question.intervalHours * newEase).roundToInt()
                }
                val updatedQuestion = question.copy(
                    attemptCount = question.attemptCount + 1,
                    errorCount = question.errorCount + if (feedback.isCorrect) 0 else 1,
                    easeFactor = newEase,
                    intervalHours = newInterval,
                    nextReviewAt = now + newInterval * 3600_000L,
                    lastResult = when {
                        feedback.isCorrect -> "CORRECT"
                        feedback.isPartial -> "PARTIAL"
                        else -> "WRONG"
                    }
                )
                if (question.id >= 0L) {
                    dao.updateQuestion(updatedQuestion)
                } else {
                    val cardId = -question.id
                    allNotebookFlashcards.value.firstOrNull { it.id == cardId }?.let { card ->
                        dao.updateNotebookFlashcard(
                            card.copy(
                                attemptCount = updatedQuestion.attemptCount,
                                errorCount = updatedQuestion.errorCount,
                                easeFactor = updatedQuestion.easeFactor,
                                intervalHours = updatedQuestion.intervalHours,
                                nextReviewAt = updatedQuestion.nextReviewAt,
                                lastResult = updatedQuestion.lastResult
                            )
                        )
                    }
                }
                dao.recordTopicAttempt(question.topicId, if (feedback.isCorrect) 0 else 1)

                val answerMastery = when {
                    feedback.isCorrect -> ConceptMasteryState.MASTERED
                    feedback.isPartial -> ConceptMasteryState.SEEN
                    else -> ConceptMasteryState.WEAK
                }
                updateConceptMasteryFromUserAnswer(
                    pdfId = question.pdfId,
                    topicId = question.topicId,
                    keyConcept = question.keyConcept,
                    sourceHint = question.sourceHint,
                    questionText = question.questionText,
                    targetState = answerMastery
                )

                if (!feedback.isCorrect && question.id >= 0L) {
                    val topicName = topics.value.firstOrNull { it.id == question.topicId }?.name ?: "Tema"
                    dao.insertErrorHistory(
                        ErrorHistoryEntity(
                            topicId = question.topicId,
                            topicName = topicName,
                            pdfId = question.pdfId,
                            questionId = question.id,
                            questionText = question.questionText,
                            userAnswer = answer,
                            whatIsWrong = feedback.whatIsWrong,
                            whyIsWrong = feedback.whyIsWrong,
                            howToFix = feedback.howToFix,
                            followUpQuestion = feedback.followUpQuestion,
                            personalityUsed = p.personality.id
                        )
                    )
                }

                val updatedQuestions = st.questions.toMutableList().also { it[st.currentIndex] = updatedQuestion }
                val updatedExamMap = st.examAnswersCorrect + (question.id to feedback.isCorrect)
                val updatedFailedTopics = if (feedback.isCorrect) st.failedTopicIdsInSession else st.failedTopicIdsInSession + question.topicId

                val retryErrorId = st.retryErrorEntryId
                if (feedback.isCorrect) {
                    matchingUnresolvedErrors.forEach { err ->
                        dao.markErrorResolved(err.id)
                    }
                    if (retryErrorId != null && matchingUnresolvedErrors.none { it.id == retryErrorId }) {
                        dao.markErrorResolved(retryErrorId)
                    }
                }

                // Exact Fish Economy: +1 fish per first-time correct answer
                val earnedFish = if (question.id !in st.rewardedQuestionIds && feedback.isCorrect) 1 else 0
                if (earnedFish > 0) {
                    awardFish(earnedFish, "Respuesta correcta")
                }
                if (feedback.isCorrect) {
                    triggerPenguinReaction(
                        mood = PenguinReactionMood.CELEBRATING,
                        message = if (retryErrorId != null || matchingUnresolvedErrors.isNotEmpty()) {
                            "¡Error corregido y superado! ¡Toma confeti! 🐟✨"
                        } else {
                            pickNonRepeatingPhrase(PenguinPhraseBank.correctCelebratePhrases)
                        }
                    )
                } else {
                    triggerPenguinReaction(
                        PenguinReactionMood.SAD_GENTLE,
                        pickNonRepeatingPhrase(PenguinPhraseBank.wrongEncouragePhrases)
                    )
                }

                _studyState.update {
                    it.copy(
                        questions = updatedQuestions,
                        isEvaluating = false,
                        feedback = feedback,
                        examAnswersCorrect = updatedExamMap,
                        failedTopicIdsInSession = updatedFailedTopics,
                        rewardedQuestionIds = if (earnedFish > 0) it.rewardedQuestionIds + question.id else it.rewardedQuestionIds,
                        retryErrorEntryId = if (feedback.isCorrect) null else it.retryErrorEntryId
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _studyState.update { it.copy(isEvaluating = false) }
                showBanner(ai.toFriendlySpanishError(e))
            }
        }
    }

    fun updateFollowUpAnswer(text: String) {
        _studyState.update { it.copy(followUpAnswer = text) }
    }

    fun skipMiniChallenge() {
        _studyState.update {
            it.copy(
                miniChallengeSkipped = true,
                followUpCheckedMessage = "Desafío saltado. Pulsa \"Siguiente\" cuando estés listo."
            )
        }
    }

    fun submitFollowUpChallenge() {
        val st = _studyState.value
        val ans = st.followUpAnswer.trim()
        val q = st.questions.getOrNull(st.currentIndex)
        if (st.mode == StudyMode.INFINITE_EXAM && q != null) {
            val challenge = TutorExplanationTemplates.resolveMiniChallenge(q)
            val (ok, msg) = TutorExplanationTemplates.checkMiniChallengeAnswer(ans, challenge.expectedAnswer)
            val earnedFollowUp = ok && q.id !in st.rewardedFollowUpIds
            if (earnedFollowUp) {
                awardFish(1, "Mini-desafío completado")
            }
            _studyState.update {
                it.copy(
                    followUpCheckedMessage = if (earnedFollowUp) "$msg (+1 pez)" else msg,
                    rewardedFollowUpIds = if (earnedFollowUp) it.rewardedFollowUpIds + q.id else it.rewardedFollowUpIds
                )
            }
            return
        }
        if (ans.length < 4) {
            showBanner("Escribe tu verificación del mini-reto para confirmar que el error quedó corregido.")
            return
        }
        val ok = ans.length >= 10
        val earnedFollowUp = ok && q != null && q.id !in st.rewardedFollowUpIds
        if (earnedFollowUp && q != null) {
            awardFish(1, "Mini-reto verificado")
        }
        _studyState.update {
            it.copy(
                followUpCheckedMessage = if (ok) {
                    val fishNote = if (earnedFollowUp) " (+1 pez)" else ""
                    "Verificación registrada para \"${q?.keyConcept ?: "el concepto"}\"$fishNote. Sigue manteniendo ese nivel de precisión."
                } else {
                    "Respuesta demasiado corta: asegúrate de explicar la causa y no solo una palabra."
                },
                rewardedFollowUpIds = if (earnedFollowUp && q != null) it.rewardedFollowUpIds + q.id else it.rewardedFollowUpIds
            )
        }
    }

    fun flipFlashcard() {
        _studyState.update { it.copy(flashcardFlipped = !it.flashcardFlipped) }
    }

    fun recordFlashcardResult(remembered: Boolean) {
        recordFlashcardRating(if (remembered) FlashcardRating.KNEW_IT else FlashcardRating.DID_NOT_KNOW)
    }

    fun recordFlashcardRating(rating: FlashcardRating) {
        val st = _studyState.value
        val question = st.questions.getOrNull(st.currentIndex) ?: return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val schedule = SpacedRepetitionPlanner.computeFlashcardSchedule(
                question = question,
                rating = rating,
                nowMillis = now
            )
            val updated = question.copy(
                attemptCount = question.attemptCount + 1,
                errorCount = question.errorCount + schedule.errorIncrement,
                easeFactor = schedule.nextEaseFactor,
                intervalHours = schedule.nextIntervalHours,
                lastResult = schedule.nextLastResult,
                nextReviewAt = schedule.nextReviewAtMillis
            )
            dao.updateQuestion(updated)
            dao.recordTopicAttempt(question.topicId, schedule.errorIncrement)

            val flashcardMastery = when (rating) {
                FlashcardRating.KNEW_IT -> ConceptMasteryState.MASTERED
                FlashcardRating.HESITATED -> ConceptMasteryState.SEEN
                FlashcardRating.DID_NOT_KNOW -> ConceptMasteryState.WEAK
            }
            updateConceptMasteryFromUserAnswer(
                pdfId = question.pdfId,
                topicId = question.topicId,
                keyConcept = question.keyConcept,
                sourceHint = question.sourceHint,
                questionText = question.questionText,
                targetState = flashcardMastery
            )

            val mutableQuestions = st.questions.toMutableList()
            if (st.currentIndex in mutableQuestions.indices) {
                mutableQuestions[st.currentIndex] = updated
            }

            val currentRetryCount = st.flashcardRetryCounts[question.id] ?: 0
            val nextRetryMap = st.flashcardRetryCounts.toMutableMap()

            // Anything failed returns soon inside this same round ("lo que falle debe volver antes")
            when (rating) {
                FlashcardRating.DID_NOT_KNOW -> {
                    if (currentRetryCount < 2) {
                        val insertIndex = (st.currentIndex + 3).coerceAtMost(mutableQuestions.size)
                        mutableQuestions.add(insertIndex, updated)
                        nextRetryMap[question.id] = currentRetryCount + 1
                    }
                }
                FlashcardRating.HESITATED -> {
                    if (currentRetryCount < 1 && mutableQuestions.size - st.currentIndex > 2) {
                        val insertIndex = (st.currentIndex + 5).coerceAtMost(mutableQuestions.size)
                        mutableQuestions.add(insertIndex, updated)
                        nextRetryMap[question.id] = currentRetryCount + 1
                    }
                }
                FlashcardRating.KNEW_IT -> Unit
            }

            val isPass = rating == FlashcardRating.KNEW_IT
            val nextFailed = if (isPass) st.failedTopicIdsInSession else st.failedTopicIdsInSession + question.topicId
            val nextExamMap = st.examAnswersCorrect + (question.id to isPass)
            val earnedFlashcard = isPass && question.id !in st.rewardedQuestionIds
            if (earnedFlashcard) {
                awardFish(1, "Tarjeta dominada")
            }
            when (rating) {
                FlashcardRating.KNEW_IT -> triggerPenguinReaction(
                    PenguinReactionMood.CELEBRATING,
                    "¡Bien recordada! Tu memoria se está consolidando 🐟"
                )
                FlashcardRating.HESITATED -> triggerPenguinReaction(
                    PenguinReactionMood.ENCOURAGING,
                    "Buen ojo por marcar duda: la volveremos a ver antes para fijarla."
                )
                FlashcardRating.DID_NOT_KNOW -> triggerPenguinReaction(
                    PenguinReactionMood.ENCOURAGING,
                    "¡Sin problema! Volverá muy pronto en esta ronda para que la domines."
                )
            }
            _studyState.update {
                it.copy(
                    questions = mutableQuestions,
                    flashcardRetryCounts = nextRetryMap,
                    examAnswersCorrect = nextExamMap,
                    failedTopicIdsInSession = nextFailed,
                    rewardedQuestionIds = if (earnedFlashcard) it.rewardedQuestionIds + question.id else it.rewardedQuestionIds
                )
            }
            nextQuestion()
        }
    }

    fun setExamSchedule(examDateMillis: Long?, examTitle: String? = null) {
        viewModelScope.launch {
            prefs.setExamSchedule(examDateMillis, examTitle)
            if (examDateMillis != null) {
                showBanner("Fecha de examen guardada. Plan diario actualizado.")
            } else {
                showBanner("Fecha de examen limpiada.")
            }
        }
    }

    fun setDailyStudyMinutes(minutes: Int) {
        viewModelScope.launch {
            prefs.setDailyStudyMinutes(minutes)
        }
    }

    fun togglePlanDayCompleted(dateKey: String) {
        viewModelScope.launch {
            prefs.togglePlanDayCompleted(dateKey)
        }
    }

    fun createManualFlashcard(
        topicId: Long,
        questionText: String,
        answerText: String,
        keyConcept: String
    ) {
        val cleanQuestion = questionText.trim()
        val cleanAnswer = answerText.trim()
        if (cleanQuestion.isBlank() || cleanAnswer.isBlank()) {
            showBanner("Escribe la pregunta y la respuesta para guardar la tarjeta.")
            return
        }
        viewModelScope.launch {
            dao.insertQuestion(
                StudyQuestionEntity(
                    topicId = topicId,
                    pdfId = null,
                    chunkId = null,
                    questionText = cleanQuestion,
                    questionType = "OPEN",
                    correctAnswer = cleanAnswer,
                    keyConcept = keyConcept.trim().ifBlank { cleanQuestion.take(36) },
                    sourceHint = "Tarjeta propia"
                )
            )
            showBanner("Tarjeta guardada en el mazo del tema.")
        }
    }

    fun nextQuestion() {
        val st = _studyState.value
        if (st.mode == StudyMode.FLASHCARDS && st.notebookFlashcards.isNotEmpty()) {
            val nextIdx = st.notebookFlashcardIndex + 1
            if (nextIdx >= st.notebookFlashcards.size) {
                finishSession()
            } else {
                _studyState.update {
                    it.copy(
                        notebookFlashcardIndex = nextIdx,
                        flashcardFlipped = false
                    )
                }
            }
            return
        }
        val nextIdx = st.currentIndex + 1
        if (nextIdx >= st.questions.size) {
            if (st.mode == StudyMode.INFINITE_EXAM) {
                generateNextInfiniteExamBatch(isContinuation = true)
            } else {
                finishSession()
            }
        } else {
            val nextQ = st.questions.getOrNull(nextIdx)
            val p = preferences.value
            val immediateReminder = if (st.mode != StudyMode.EXAM_SIMULATION && nextQ != null) {
                ErrorMemoryHelper.findMatchingUnresolvedErrorsForQuestion(errorHistory.value, nextQ)
                    .firstOrNull()
                    ?.let { ErrorMemoryHelper.buildPreReviewReminder(it, p.personality, p.profanityIntensity) }
                    .orEmpty()
            } else ""
            _studyState.update {
                it.copy(
                    currentIndex = nextIdx,
                    userAnswer = "",
                    selectedOptionIndex = null,
                    feedback = null,
                    followUpAnswer = "",
                    followUpCheckedMessage = null,
                    miniChallengeSkipped = false,
                    flashcardFlipped = false,
                    multimediaOpen = false,
                    visualGuide = null,
                    generatedDiagramBitmap = null,
                    imageGenError = null,
                    currentVideoStepIdx = 0,
                    isVideoPlaying = false,
                    checkpointSelectedOption = null,
                    checkpointBranchFeedback = null,
                    preReviewReminder = immediateReminder
                )
            }
        }
    }

    private suspend fun existingPdfIdsSnapshot(): Set<Long> =
        dao.getPdfsWithTopicsOnce().map { it.pdf.id }.toSet()

    private suspend fun startInfiniteExamInternal(chosenIds: Set<Long>) {
        val existingPdfIds = existingPdfIdsSnapshot()
        val existing = OrphanContentFilter.filterQuestions(
            dao.getInfiniteExamQuestionsForTopics(chosenIds.toList()),
            existingPdfIds
        )
        _penguinReaction.update { it.copy(mood = PenguinReactionMood.FOCUSED, message = null) }
        _studyState.value = StudySessionUiState(
            isActive = true,
            attemptId = UUID.randomUUID().toString(),
            mode = StudyMode.INFINITE_EXAM,
            selectedTopicIds = chosenIds,
            questions = existing,
            currentIndex = 0,
            isGeneratingBatch = existing.size < 10,
            batchNumber = 1,
            batchStatusNotice = if (existing.size >= 10) "${existing.size} preguntas listas (priorizando fallos)." else "Generando lote de 25+ preguntas verificadas en tu PDF..."
        )
        if (existing.size < 10) {
            generateNextInfiniteExamBatch(isContinuation = false)
        }
    }

    fun generateNextInfiniteExamBatch(isContinuation: Boolean) {
        val st = _studyState.value
        val chosenIds = st.selectedTopicIds.ifEmpty { topics.value.map { it.id }.toSet() }
        if (chosenIds.isEmpty()) {
            showBanner("Primero crea o selecciona un tema con PDFs.")
            return
        }
        viewModelScope.launch {
            _studyState.update {
                it.copy(
                    isGeneratingBatch = true,
                    batchStatusNotice = "Generando lote nuevo sin repetir y priorizando tus fallos..."
                )
            }
            val chunks = dao.getChunksForTopics(chosenIds.toList()).distinctBy { it.id }
            if (chunks.isEmpty()) {
                _studyState.update { it.copy(isGeneratingBatch = false) }
                showBanner("Importa un PDF en este tema para generar el Examen Infinito.")
                return@launch
            }
            val topicMap = topics.value.associateBy { it.id }
            val primaryTopicId = chosenIds.first()
            val topicName = chosenIds.mapNotNull { topicMap[it]?.name }.joinToString(", ").ifBlank { "Tema" }
            val existingPdfIds = existingPdfIdsSnapshot()
            val existingTexts = OrphanContentFilter.filterQuestions(
                dao.getInfiniteExamQuestionsForTopics(chosenIds.toList()),
                existingPdfIds
            ).map { it.questionText }

            val result = ai.generateInfiniteExamBatch(
                topicId = primaryTopicId,
                topicName = topicName,
                chunks = chunks,
                alreadyAskedQuestions = existingTexts,
                isOnline = isOnline.value,
                desiredCount = 28
            )
            if (result.questions.isNotEmpty()) {
                dao.insertQuestions(result.questions)
            }

            // Re-load from Room so IDs are real and failed questions repeat more often
            val allBank = OrphanContentFilter.filterQuestions(
                dao.getInfiniteExamQuestionsForTopics(chosenIds.toList()),
                existingPdfIds
            )
            val failedPool = allBank.filter { it.lastResult == "WRONG" || it.errorCount > 0 }.take(8)
            val newIds = result.questions.map { it.questionText }.toSet()
            val freshPool = allBank.filter { it.questionText in newIds }
            val nextBatchList = if (isContinuation) {
                (failedPool + freshPool + allBank.filterNot { it in failedPool || it in freshPool }.take(10))
                    .ifEmpty { allBank }
            } else {
                (freshPool + failedPool + allBank.filterNot { it in freshPool || it in failedPool })
                    .ifEmpty { allBank }
            }

            if (nextBatchList.isEmpty()) {
                _studyState.update {
                    it.copy(
                        isGeneratingBatch = false,
                        batchStatusNotice = "No se encontraron suficientes datos respaldados en tus PDFs."
                    )
                }
                showBanner("No se pudieron generar preguntas respaldadas por el texto del PDF.")
                return@launch
            }

            _studyState.update {
                it.copy(
                    questions = nextBatchList,
                    currentIndex = 0,
                    userAnswer = "",
                    selectedOptionIndex = null,
                    feedback = null,
                    followUpAnswer = "",
                    followUpCheckedMessage = null,
                    miniChallengeSkipped = false,
                    isGeneratingBatch = false,
                    batchNumber = if (isContinuation) it.batchNumber + 1 else 1,
                    batchStatusNotice = result.statusNote + if (failedPool.isNotEmpty() && isContinuation) " • Repitiendo ${failedPool.size} falladas" else ""
                )
            }
        }
    }

    private suspend fun startNotebookFlashcardsInternal(chosenIds: Set<Long>) {
        val existingPdfIds = existingPdfIdsSnapshot()
        val existing = OrphanContentFilter.filterFlashcards(
            dao.getSpacedNotebookFlashcardsForTopics(chosenIds.toList(), System.currentTimeMillis()),
            existingPdfIds
        )
        _penguinReaction.update { it.copy(mood = PenguinReactionMood.FOCUSED, message = null) }
        _studyState.value = StudySessionUiState(
            isActive = true,
            attemptId = UUID.randomUUID().toString(),
            mode = StudyMode.FLASHCARDS,
            selectedTopicIds = chosenIds,
            notebookFlashcards = existing,
            notebookFlashcardIndex = 0,
            isGeneratingBatch = existing.isEmpty(),
            batchStatusNotice = if (existing.isNotEmpty()) "${existing.size} tarjetas verificadas listas." else "Creando tarjetas estilo NotebookLM desde tu PDF..."
        )
        if (existing.isEmpty()) {
            generateMoreNotebookFlashcards()
        }
    }

    fun generateMoreNotebookFlashcards() {
        val st = _studyState.value
        val chosenIds = st.selectedTopicIds.ifEmpty { topics.value.map { it.id }.toSet() }
        if (chosenIds.isEmpty()) return
        viewModelScope.launch {
            _studyState.update {
                it.copy(
                    isGeneratingBatch = true,
                    batchStatusNotice = "Generando tarjetas verificadas en tu PDF..."
                )
            }
            val chunks = dao.getChunksForTopics(chosenIds.toList()).distinctBy { it.id }
            if (chunks.isEmpty()) {
                _studyState.update { it.copy(isGeneratingBatch = false) }
                showBanner("Importa un PDF en este tema para generar tarjetas.")
                return@launch
            }
            val topicMap = topics.value.associateBy { it.id }
            val primaryTopicId = chosenIds.first()
            val topicName = chosenIds.mapNotNull { topicMap[it]?.name }.joinToString(", ").ifBlank { "Tema" }
            val existingPdfIds = existingPdfIdsSnapshot()
            val existingFronts = OrphanContentFilter.filterFlashcards(
                dao.getNotebookFlashcardsForTopicsOnce(chosenIds.toList()),
                existingPdfIds
            ).map { it.frontQuestion }

            val result = ai.generateNotebookFlashcardsBatch(
                topicId = primaryTopicId,
                topicName = topicName,
                chunks = chunks,
                existingFronts = existingFronts,
                isOnline = isOnline.value
            )
            if (result.cards.isNotEmpty()) {
                dao.insertNotebookFlashcards(result.cards)
            }
            val refreshed = OrphanContentFilter.filterFlashcards(
                dao.getSpacedNotebookFlashcardsForTopics(chosenIds.toList(), System.currentTimeMillis()),
                existingPdfIds
            )
            _studyState.update {
                it.copy(
                    notebookFlashcards = refreshed,
                    notebookFlashcardIndex = 0,
                    flashcardFlipped = false,
                    isGeneratingBatch = false,
                    batchStatusNotice = result.statusNote
                )
            }
        }
    }

    fun recordNotebookFlashcardRating(rating: FlashcardRating) {
        val st = _studyState.value
        val card = st.notebookFlashcards.getOrNull(st.notebookFlashcardIndex) ?: return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val proxyQuestion = StudyQuestionEntity(
                id = card.id,
                topicId = card.topicId,
                pdfId = card.pdfId,
                chunkId = card.chunkId,
                questionText = card.frontQuestion,
                correctAnswer = card.backAnswer,
                keyConcept = card.keyConcept,
                easeFactor = card.easeFactor,
                intervalHours = card.intervalHours,
                attemptCount = card.attemptCount,
                errorCount = card.errorCount,
                nextReviewAt = card.nextReviewAt,
                lastResult = card.lastResult
            )
            val schedule = SpacedRepetitionPlanner.computeFlashcardSchedule(
                question = proxyQuestion,
                rating = rating,
                nowMillis = now
            )
            val updated = card.copy(
                attemptCount = card.attemptCount + 1,
                errorCount = card.errorCount + schedule.errorIncrement,
                easeFactor = schedule.nextEaseFactor,
                intervalHours = schedule.nextIntervalHours,
                lastResult = schedule.nextLastResult,
                nextReviewAt = schedule.nextReviewAtMillis
            )
            dao.updateNotebookFlashcard(updated)
            dao.recordTopicAttempt(card.topicId, schedule.errorIncrement)
            val cardMastery = when (rating) {
                FlashcardRating.KNEW_IT -> ConceptMasteryState.MASTERED
                FlashcardRating.HESITATED -> ConceptMasteryState.SEEN
                FlashcardRating.DID_NOT_KNOW -> ConceptMasteryState.WEAK
            }
            updateConceptMasteryFromUserAnswer(
                pdfId = card.pdfId,
                topicId = card.topicId,
                keyConcept = card.keyConcept,
                sourceHint = card.sourceHint,
                questionText = card.frontQuestion,
                targetState = cardMastery
            )

            val mutableCards = st.notebookFlashcards.toMutableList()
            if (st.notebookFlashcardIndex in mutableCards.indices) {
                mutableCards[st.notebookFlashcardIndex] = updated
            }
            val retryCount = st.notebookFlashcardRetryCounts[card.id] ?: 0
            val nextRetryMap = st.notebookFlashcardRetryCounts.toMutableMap()
            when (rating) {
                FlashcardRating.DID_NOT_KNOW -> {
                    if (retryCount < 2) {
                        val insertIdx = (st.notebookFlashcardIndex + 3).coerceAtMost(mutableCards.size)
                        mutableCards.add(insertIdx, updated)
                        nextRetryMap[card.id] = retryCount + 1
                    }
                }
                FlashcardRating.HESITATED -> {
                    if (retryCount < 1 && mutableCards.size - st.notebookFlashcardIndex > 2) {
                        val insertIdx = (st.notebookFlashcardIndex + 5).coerceAtMost(mutableCards.size)
                        mutableCards.add(insertIdx, updated)
                        nextRetryMap[card.id] = retryCount + 1
                    }
                }
                FlashcardRating.KNEW_IT -> Unit
            }

            val isPass = rating == FlashcardRating.KNEW_IT
            val rewardKey = -card.id // avoid colliding with study_questions IDs
            val earned = isPass && rewardKey !in st.rewardedQuestionIds
            if (earned) {
                awardFish(1, "Tarjeta dominada")
            }
            when (rating) {
                FlashcardRating.KNEW_IT -> triggerPenguinReaction(
                    PenguinReactionMood.CELEBRATING,
                    pickNonRepeatingPhrase(PenguinPhraseBank.correctCelebratePhrases)
                )
                FlashcardRating.HESITATED -> triggerPenguinReaction(
                    PenguinReactionMood.ENCOURAGING,
                    "Buen ojo por marcar duda: volverá pronto."
                )
                FlashcardRating.DID_NOT_KNOW -> triggerPenguinReaction(
                    PenguinReactionMood.SAD_GENTLE,
                    pickNonRepeatingPhrase(PenguinPhraseBank.wrongEncouragePhrases)
                )
            }
            _studyState.update {
                it.copy(
                    notebookFlashcards = mutableCards,
                    notebookFlashcardRetryCounts = nextRetryMap,
                    examAnswersCorrect = it.examAnswersCorrect + (rewardKey to isPass),
                    failedTopicIdsInSession = if (isPass) it.failedTopicIdsInSession else it.failedTopicIdsInSession + card.topicId,
                    rewardedQuestionIds = if (earned) it.rewardedQuestionIds + rewardKey else it.rewardedQuestionIds
                )
            }
            nextQuestion()
        }
    }

    fun finishCurrentSession() {
        finishSession()
    }

    private fun finishSession() {
        val st = _studyState.value
        if (st.completionRewardGranted) return
        val bankSize = if (st.mode == StudyMode.FLASHCARDS && st.notebookFlashcards.isNotEmpty()) {
            st.notebookFlashcards.size
        } else {
            st.questions.size
        }
        val total = st.examAnswersCorrect.size.coerceAtLeast(bankSize).coerceAtLeast(1)
        val correct = st.examAnswersCorrect.values.count { it }
        val score = ((correct.toFloat() / total.toFloat()) * 100f).roundToInt()
        val gradeOutOf10 = (((correct.toFloat() / total.toFloat()) * 100f).roundToInt() / 10f).coerceIn(0f, 10f)
        val lessonFish = PenguinMascotState.calculateLessonFishReward(gradeOutOf10)
        val topicMap = topics.value.associateBy { it.id }
        val topicSummary = st.selectedTopicIds.mapNotNull { topicMap[it]?.name }.joinToString(", ")
        val failedSummary = st.failedTopicIdsInSession.mapNotNull { topicMap[it]?.name }.distinct().joinToString(", ")

        val sessionEntity = StudySessionEntity(
            mode = st.mode.id,
            topicNamesSummary = topicSummary.ifBlank { "Temario" },
            totalQuestions = total,
            correctCount = correct,
            scorePercent = score,
            failedTopicsSummary = failedSummary
        )
        viewModelScope.launch {
            _wokenUpThisSession.value = true
            dao.insertSession(sessionEntity)
            val todayKey = SpacedRepetitionPlanner.todayDateKey()
            val yesterdayKey = SpacedRepetitionPlanner.todayDateKey(System.currentTimeMillis() - 86_400_000L)
            prefs.markPlanDayCompleted(todayKey)
            val streak = prefs.recordDailyStudyStreak(todayKey, yesterdayKey)
            val milestoneHit = PenguinPhraseBank.streakMilestones.firstOrNull {
                it == streak && it !in penguinState.value.celebratedMilestones
            }
            if (milestoneHit != null) {
                prefs.markStreakMilestoneCelebrated(milestoneHit)
            }
            var grantedFish = 0
            if (st.examAnswersCorrect.isNotEmpty()) {
                val (granted, newBalance) = prefs.awardLessonCompletionFish(st.attemptId, lessonFish)
                if (granted) {
                    grantedFish = lessonFish
                    _lastPenguinRewardNotice.value = if (milestoneHit != null) {
                        "¡Hito de $milestoneHit días de racha! +$lessonFish pescados para ${penguinState.value.petName} (Saldo: $newBalance)"
                    } else {
                        "Lección ${formatGrade10(gradeOutOf10)}/10: +$lessonFish pescados para ${penguinState.value.petName} (Saldo: $newBalance)"
                    }
                }
            }
            triggerPenguinReaction(
                mood = when {
                    milestoneHit != null || gradeOutOf10 >= 7.0f -> PenguinReactionMood.CELEBRATING
                    gradeOutOf10 >= 1.0f -> PenguinReactionMood.CRYING
                    else -> PenguinReactionMood.SAD_GENTLE
                },
                message = when {
                    milestoneHit != null -> PenguinPhraseBank.streakMilestonePhrase(milestoneHit)
                    st.mode == StudyMode.SMART_REVIEW && gradeOutOf10 >= 7.0f ->
                        "¡Repaso inteligente completado (${formatGrade10(gradeOutOf10)}/10)! Tu memoria quedó más fuerte 🐟✨"
                    st.mode == StudyMode.SMART_REVIEW ->
                        "¡Buen repaso (${formatGrade10(gradeOutOf10)}/10)! Los conceptos débiles volverán mañana en 1 día."
                    gradeOutOf10 >= 7.0f ->
                        "¡Lección completada con ${formatGrade10(gradeOutOf10)}/10! +$grantedFish pescados y racha de $streak días 🐟"
                    gradeOutOf10 >= 1.0f ->
                        "¡Buen esfuerzo (${formatGrade10(gradeOutOf10)}/10)! Sumaste +$grantedFish pescado(s). ¡Un repaso más y llegas al +5!"
                    else ->
                        "Lección terminada (${formatGrade10(gradeOutOf10)}/10). Saca nota 1 a 6 (+1 🐟) o 7 a 10 (+5 🐟) para sumar peces."
                },
                soundOverride = if (milestoneHit != null) PenguinSoundEffect.STREAK_CELEBRATION else null
            )
            _studyState.update {
                it.copy(
                    completedSessionSummary = sessionEntity,
                    lessonGradeOutOf10 = gradeOutOf10,
                    lessonFishEarned = grantedFish,
                    completionRewardGranted = true
                )
            }
        }
    }

    fun exitStudySession() {
        liveOral.stopLiveExam()
        _studyState.value = StudySessionUiState()
    }

    // --- Smart Review ("Repaso inteligente", 100% local, zero Gemini calls) ---
    fun startSmartReviewQuickSession(topicIds: Set<Long>? = null) {
        viewModelScope.launch {
            val allSummaries = smartReviewSummaries.value
            val filteredSummaries = if (!topicIds.isNullOrEmpty()) {
                allSummaries.filter { it.topicId in topicIds }
            } else {
                allSummaries
            }
            val existingPdfIds = existingPdfIdsSnapshot()
            val savedQs = OrphanContentFilter.filterQuestions(dao.getAllQuestionsOnce(), existingPdfIds)
            val targetIds = if (!topicIds.isNullOrEmpty()) {
                topicIds
            } else {
                filteredSummaries.map { it.topicId }.toSet().ifEmpty { topics.value.map { it.id }.toSet() }
            }
            val savedCards = if (targetIds.isNotEmpty()) {
                OrphanContentFilter.filterFlashcards(
                    dao.getNotebookFlashcardsForTopicsOnce(targetIds.toList()),
                    existingPdfIds
                )
            } else {
                emptyList()
            }
            val summariesForQueue = if (filteredSummaries.isNotEmpty()) {
                filteredSummaries
            } else {
                SmartReviewScheduler.groupPendingConceptsByTopic(
                    topics = topics.value.filter { it.id in targetIds },
                    concepts = allConcepts.value,
                    crossRefs = allCrossRefs.value,
                    savedQuestions = savedQs,
                    savedFlashcards = savedCards
                )
            }
            val queue = SmartReviewScheduler.buildQuickReviewQueue(
                topicSummaries = summariesForQueue,
                savedQuestions = savedQs,
                savedFlashcards = savedCards,
                maxItems = 15
            )
            if (queue.isEmpty()) {
                showBanner("Aún no hay preguntas ni tarjetas guardadas en este tema.")
                return@launch
            }
            _penguinReaction.update { it.copy(mood = PenguinReactionMood.IDLE, message = null) }
            _studyState.value = StudySessionUiState(
                isActive = true,
                attemptId = UUID.randomUUID().toString(),
                mode = StudyMode.SMART_REVIEW,
                selectedTopicIds = targetIds,
                questions = queue,
                currentIndex = 0
            )
        }
    }

    fun returnToSmartReviewHub() {
        _studyState.update {
            StudySessionUiState(
                isActive = true,
                attemptId = UUID.randomUUID().toString(),
                mode = StudyMode.SMART_REVIEW,
                selectedTopicIds = it.selectedTopicIds,
                questions = emptyList(),
                currentIndex = 0
            )
        }
    }

    fun setTopicExamDate(topicId: Long, examDateMillis: Long?) {
        viewModelScope.launch {
            dao.updateTopicExamDate(topicId, examDateMillis)
            showBanner(
                if (examDateMillis != null && examDateMillis > 0L) {
                    "Fecha de examen guardada. Priorizaré sus conceptos débiles."
                } else {
                    "Fecha de examen quitada de este tema."
                }
            )
        }
    }

    fun updateSmartReviewReminderSettings(settings: SmartReviewReminderSettings) {
        viewModelScope.launch {
            prefs.updateSmartReviewReminderSettings(settings)
            showBanner(
                if (settings.enabled) {
                    "Recordatorio diario activado a las ${settings.formattedTime()}."
                } else {
                    "Recordatorio diario de repaso desactivado."
                }
            )
        }
    }

    fun gradeSmartReviewOpenItem(isCorrect: Boolean) {
        val st = _studyState.value
        val question = st.questions.getOrNull(st.currentIndex) ?: return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val newEase = if (isCorrect) (question.easeFactor + 0.15f).coerceAtMost(3.2f)
            else (question.easeFactor - 0.30f).coerceAtLeast(1.3f)
            val newInterval = when {
                !isCorrect -> 1
                question.intervalHours == 0 -> 12
                else -> (question.intervalHours * newEase).roundToInt()
            }
            val updatedQuestion = question.copy(
                attemptCount = question.attemptCount + 1,
                errorCount = question.errorCount + if (isCorrect) 0 else 1,
                easeFactor = newEase,
                intervalHours = newInterval,
                nextReviewAt = now + newInterval * 3600_000L,
                lastResult = if (isCorrect) "CORRECT" else "WRONG"
            )
            if (question.id >= 0L) {
                dao.updateQuestion(updatedQuestion)
            } else {
                val cardId = -question.id
                allNotebookFlashcards.value.firstOrNull { it.id == cardId }?.let { card ->
                    dao.updateNotebookFlashcard(
                        card.copy(
                            attemptCount = updatedQuestion.attemptCount,
                            errorCount = updatedQuestion.errorCount,
                            easeFactor = updatedQuestion.easeFactor,
                            intervalHours = updatedQuestion.intervalHours,
                            nextReviewAt = updatedQuestion.nextReviewAt,
                            lastResult = updatedQuestion.lastResult
                        )
                    )
                }
            }
            dao.recordTopicAttempt(question.topicId, if (isCorrect) 0 else 1)
            updateConceptMasteryFromUserAnswer(
                pdfId = question.pdfId,
                topicId = question.topicId,
                keyConcept = question.keyConcept,
                sourceHint = question.sourceHint,
                questionText = question.questionText,
                targetState = if (isCorrect) ConceptMasteryState.MASTERED else ConceptMasteryState.WEAK
            )
            val earnedFish = if (question.id !in st.rewardedQuestionIds && isCorrect) 1 else 0
            if (earnedFish > 0) {
                awardFish(earnedFish, "Repaso inteligente acertado")
            }
            if (isCorrect) {
                triggerPenguinReaction(
                    mood = PenguinReactionMood.CELEBRATING,
                    message = pickNonRepeatingPhrase(PenguinPhraseBank.correctCelebratePhrases)
                )
            } else {
                triggerPenguinReaction(
                    mood = PenguinReactionMood.SAD_GENTLE,
                    message = pickNonRepeatingPhrase(PenguinPhraseBank.wrongEncouragePhrases)
                )
            }
            val updatedQuestions = st.questions.toMutableList().also { it[st.currentIndex] = updatedQuestion }
            _studyState.update {
                it.copy(
                    questions = updatedQuestions,
                    examAnswersCorrect = it.examAnswersCorrect + (question.id to isCorrect),
                    failedTopicIdsInSession = if (isCorrect) it.failedTopicIdsInSession else it.failedTopicIdsInSession + question.topicId,
                    rewardedQuestionIds = if (earnedFish > 0) it.rewardedQuestionIds + question.id else it.rewardedQuestionIds,
                    flashcardFlipped = false
                )
            }
            nextQuestion()
        }
    }

    // --- Embedded Multimedia Studio (Diagrams + Interactive Video) ---
    fun toggleMultimediaPanel() {
        val currentlyOpen = _studyState.value.multimediaOpen
        if (currentlyOpen) {
            _studyState.update { it.copy(multimediaOpen = false, isVideoPlaying = false) }
            return
        }
        _studyState.update { it.copy(multimediaOpen = true) }
        if (_studyState.value.visualGuide == null) {
            loadInteractiveVisualGuide()
        }
    }

    fun loadInteractiveVisualGuide() {
        val st = _studyState.value
        val question = st.questions.getOrNull(st.currentIndex) ?: return
        viewModelScope.launch {
            _studyState.update { it.copy(visualGuideLoading = true) }
            val preferredPage = PdfContextRetriever.extractFirstPageNumber(question.sourceHint)
            val retrievedGuide = if (question.pdfId != null) {
                contextRetriever.retrieveForPdf(
                    pdfId = question.pdfId,
                    queryText = "${question.keyConcept} ${question.questionText}",
                    preferredPage = preferredPage,
                    maxChars = 9000,
                    maxChunks = 8
                )
            } else {
                contextRetriever.retrieveForTopics(
                    topicIds = setOf(question.topicId),
                    queryText = "${question.keyConcept} ${question.questionText}",
                    preferredPage = preferredPage,
                    maxChars = 9000,
                    maxChunks = 8
                )
            }
            val directChunkText = question.chunkId?.let { cid ->
                question.pdfId?.let { pid ->
                    dao.getChunksForPdfOnce(pid).firstOrNull { it.id == cid }?.contentText
                }
            }.orEmpty()
            val chunkText = retrievedGuide.formattedContext.ifBlank { directChunkText }
            val guide = ai.generateInteractiveVisualGuide(
                question = question,
                chunkContext = chunkText,
                isOnline = isOnline.value
            )
            _studyState.update {
                it.copy(
                    visualGuideLoading = false,
                    visualGuide = guide,
                    currentVideoStepIdx = 0,
                    checkpointSelectedOption = null,
                    checkpointBranchFeedback = null
                )
            }
        }
    }

    fun requestAiDiagramImage() {
        val st = _studyState.value
        val question = st.questions.getOrNull(st.currentIndex) ?: return
        if (!isOnline.value) {
            _studyState.update {
                it.copy(imageGenError = "Sin conexión: mostrando el esquema interactivo local equivalente.")
            }
            return
        }
        viewModelScope.launch {
            _studyState.update { it.copy(imageGenLoading = true, imageGenError = null) }
            val res = ai.generateDiagramImage(question.keyConcept, question.correctAnswer)
            if (res.isSuccess) {
                _studyState.update {
                    it.copy(imageGenLoading = false, generatedDiagramBitmap = res.getOrNull(), imageGenError = null)
                }
            } else {
                _studyState.update {
                    it.copy(
                        imageGenLoading = false,
                        imageGenError = res.exceptionOrNull()?.message
                            ?: "No se pudo generar la ilustración IA ahora; usa el esquema interactivo de abajo."
                    )
                }
            }
        }
    }

    fun toggleInteractiveVideoPlay() {
        val st = _studyState.value
        val guide = st.visualGuide ?: return
        if (guide.videoSteps.isEmpty()) return
        _studyState.update { it.copy(isVideoPlaying = !st.isVideoPlaying) }
    }

    fun answerVideoCheckpoint(optionIdx: Int) {
        val st = _studyState.value
        val step = st.visualGuide?.videoSteps?.getOrNull(st.currentVideoStepIdx) ?: return
        val isCorrect = optionIdx == step.correctOptionIndex
        val qId = st.questions.getOrNull(st.currentIndex)?.id ?: 0L
        val cpKey = "${qId}_${st.currentVideoStepIdx}"
        val earnCp = isCorrect && cpKey !in st.rewardedCheckpointKeys
        if (earnCp) {
            awardFish(1, "Punto de control visual")
        }
        val branchMsg = if (isCorrect) {
            val suffix = if (earnCp) " (+1 pez)" else ""
            "Rama de avance$suffix: ${step.masteryBranchTip}"
        } else {
            "Bifurcación correctiva: ${step.remedialBranchExplanation}"
        }
        _studyState.update {
            it.copy(
                isVideoPlaying = false,
                checkpointSelectedOption = optionIdx,
                checkpointBranchFeedback = branchMsg,
                rewardedCheckpointKeys = if (earnCp) it.rewardedCheckpointKeys + cpKey else it.rewardedCheckpointKeys
            )
        }
    }

    fun selectVideoStep(index: Int) {
        val steps = _studyState.value.visualGuide?.videoSteps ?: return
        if (index !in steps.indices) return
        _studyState.update {
            it.copy(
                currentVideoStepIdx = index,
                isVideoPlaying = false,
                checkpointSelectedOption = null,
                checkpointBranchFeedback = null
            )
        }
    }

    // --- Personalities & Oral Exam Voice Profile Controls ---
    fun setPersonality(personality: AiPersonality) {
        viewModelScope.launch {
            prefs.setPersonality(personality)
        }
    }

    fun selectTutorComplete(personality: AiPersonality) {
        val mappedVoice = when (personality) {
            AiPersonality.STRICT_DRILL -> TtsVoiceProfile.STRICT_TUTOR
            AiPersonality.CALM_MENTOR -> TtsVoiceProfile.ANALYTIC_REVIEWER
            AiPersonality.OPTIMISTIC_COACH -> TtsVoiceProfile.RAPID_COACH
            AiPersonality.CLINICAL_CASES -> TtsVoiceProfile.CLINICAL_VOICE
            AiPersonality.COMPETITIVE_COACH -> TtsVoiceProfile.COMPETITIVE_VOICE
            AiPersonality.KIND_PSYCHOLOGIST -> TtsVoiceProfile.PSYCHOLOGIST_VOICE
        }
        viewModelScope.launch {
            prefs.setPersonality(personality)
            prefs.setVoiceProfile(mappedVoice)
        }
    }

    fun selectTutorByVoice(profile: TtsVoiceProfile) {
        val mappedPersonality = when (profile) {
            TtsVoiceProfile.STRICT_TUTOR -> AiPersonality.STRICT_DRILL
            TtsVoiceProfile.ANALYTIC_REVIEWER -> AiPersonality.CALM_MENTOR
            TtsVoiceProfile.RAPID_COACH -> AiPersonality.OPTIMISTIC_COACH
            TtsVoiceProfile.CLINICAL_VOICE -> AiPersonality.CLINICAL_CASES
            TtsVoiceProfile.COMPETITIVE_VOICE -> AiPersonality.COMPETITIVE_COACH
            TtsVoiceProfile.PSYCHOLOGIST_VOICE -> AiPersonality.KIND_PSYCHOLOGIST
        }
        viewModelScope.launch {
            prefs.setPersonality(mappedPersonality)
            prefs.setVoiceProfile(profile)
        }
    }

    fun setProfanityIntensity(level: Int) {
        viewModelScope.launch { prefs.setProfanityIntensity(level) }
    }

    fun setMarcoWaterJokeEnabled(enabled: Boolean) {
        viewModelScope.launch { prefs.setMarcoWaterJokeEnabled(enabled) }
    }

    fun recordCamilaTimedChallengeScore(durationSeconds: Int, score: Int) {
        viewModelScope.launch { prefs.updateCamilaTimedRecordIfHigher(durationSeconds, score) }
    }

    fun setVoiceProfile(profile: TtsVoiceProfile) {
        viewModelScope.launch {
            prefs.setVoiceProfile(profile)
        }
    }

    fun setSyncVoiceWithPersonality(sync: Boolean) {
        viewModelScope.launch { prefs.setSyncVoiceWithPersonality(sync) }
    }

    fun markErrorResolved(errorId: Long) {
        viewModelScope.launch { dao.markErrorResolved(errorId) }
    }

    fun repeatErrorQuestion(entry: ErrorHistoryEntity) {
        viewModelScope.launch {
            val allQs = dao.getAllQuestionsOnce()
            val matched = entry.questionId?.let { qId -> allQs.firstOrNull { it.id == qId } }
                ?: allQs.firstOrNull {
                    it.topicId == entry.topicId &&
                        it.questionText.equals(entry.questionText, ignoreCase = true)
                }
            val targetQuestion = matched ?: StudyQuestionEntity(
                id = entry.questionId ?: -entry.id,
                topicId = entry.topicId,
                pdfId = entry.pdfId,
                chunkId = null,
                questionText = entry.questionText,
                questionType = "OPEN",
                correctAnswer = entry.howToFix.ifBlank { entry.whyIsWrong },
                keyConcept = entry.topicName.ifBlank { "Repaso de error" },
                sourceHint = "Error guardado • ${entry.topicName}",
                errorCount = 1,
                lastResult = "WRONG"
            )
            val p = preferences.value
            val reminderText = ErrorMemoryHelper.buildPreReviewReminder(
                entry = entry,
                personality = p.personality,
                profanityIntensity = p.profanityIntensity
            )
            _penguinReaction.update { it.copy(mood = PenguinReactionMood.IDLE, message = null) }
            _studyState.value = StudySessionUiState(
                isActive = true,
                attemptId = UUID.randomUUID().toString(),
                mode = StudyMode.ACTIVE_STUDY,
                selectedTopicIds = setOf(entry.topicId),
                questions = listOf(targetQuestion),
                currentIndex = 0,
                retryErrorEntryId = entry.id,
                preReviewReminder = reminderText
            )
        }
    }

    fun deleteErrorEntry(errorId: Long) {
        viewModelScope.launch {
            dao.deleteErrorById(errorId)
            showBanner("Error eliminado del historial.")
        }
    }

    fun deleteAllErrors() {
        viewModelScope.launch {
            dao.deleteAllErrors()
            showBanner("Historial de errores limpiado.")
        }
    }

    // --- Independent Penguin Mascot, Sound, Feeding & Care Actions ---
    private fun isTutorSpeakingNow(): Boolean =
        liveOral.uiState.value.isModelSpeaking

    private fun playMascotSound(effect: PenguinSoundEffect) {
        val s = soundSettings.value
        if (!s.enabled || isTutorSpeakingNow()) {
            penguinSound.stop()
            return
        }
        penguinSound.play(effect = effect, enabled = s.enabled, volume = s.volume)
    }

    private fun soundEffectForMood(mood: PenguinReactionMood): PenguinSoundEffect? = when (mood) {
        PenguinReactionMood.IDLE,
        PenguinReactionMood.FOCUSED,
        PenguinReactionMood.WALKING,
        PenguinReactionMood.LOOKING_AT_USER,
        PenguinReactionMood.TALKING -> null
        PenguinReactionMood.GREETING,
        PenguinReactionMood.TAPPED,
        PenguinReactionMood.ENCOURAGING,
        PenguinReactionMood.STUDY_REMINDER -> PenguinSoundEffect.BABY_CALL
        PenguinReactionMood.HAPPY_PETTED -> PenguinSoundEffect.PET
        PenguinReactionMood.CELEBRATING,
        PenguinReactionMood.DANCING,
        PenguinReactionMood.CLAPPING,
        PenguinReactionMood.JUMPING -> PenguinSoundEffect.STREAK_CELEBRATION
        PenguinReactionMood.FED -> PenguinSoundEffect.EAT_FISH
        PenguinReactionMood.YAWNING,
        PenguinReactionMood.SLEEPING -> PenguinSoundEffect.SLEEP
        PenguinReactionMood.WAKING_UP -> PenguinSoundEffect.WAKE_UP
        PenguinReactionMood.SAD_GENTLE,
        PenguinReactionMood.CRYING -> PenguinSoundEffect.SAD_GENTLE
    }

    private fun triggerPenguinReaction(
        mood: PenguinReactionMood,
        message: String,
        soundOverride: PenguinSoundEffect? = null,
        playSound: Boolean = true
    ) {
        lastPenguinPhrase = message
        _penguinReaction.update { prev ->
            PenguinTransientReaction(
                mood = mood,
                message = message,
                nonce = prev.nonce + 1L
            )
        }
        val effect = soundOverride ?: soundEffectForMood(mood)
        if (playSound && effect != null) {
            playMascotSound(effect)
        }
    }

    fun notifyPenguinFromFreeRecall(mood: PenguinReactionMood, message: String) {
        triggerPenguinReaction(mood = mood, message = message)
    }

    fun togglePenguinSoundMute() {
        viewModelScope.launch {
            val current = soundSettings.value
            val nextEnabled = !current.enabled
            prefs.updateSoundSettings(current.copy(enabled = nextEnabled))
            if (!nextEnabled) {
                penguinSound.stop()
                showBanner("Sonidos de Pingüinito silenciados.")
            } else {
                if (!isTutorSpeakingNow()) {
                    penguinSound.play(PenguinSoundEffect.HAPPY, enabled = true, volume = current.volume)
                }
                showBanner("Sonidos de Pingüinito activados.")
            }
        }
    }

    fun updateGreetingSoundOnLaunch(enabled: Boolean) {
        viewModelScope.launch {
            val current = soundSettings.value
            prefs.updateSoundSettings(current.copy(greetingSoundOnLaunch = enabled))
        }
    }

    fun setFloatingMascotVisible(visible: Boolean) {
        viewModelScope.launch {
            prefs.setFloatingMascotVisible(visible)
        }
    }

    fun setPenguinAnimationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setPenguinAnimationsEnabled(enabled)
        }
    }

    fun petPenguinHappy() {
        _wokenUpThisSession.value = true
        val line = pickNonRepeatingPhrase(PenguinPhraseBank.petHappyPhrases)
        triggerPenguinReaction(
            mood = PenguinReactionMood.HAPPY_PETTED,
            message = line,
            soundOverride = PenguinSoundEffect.PET
        )
        viewModelScope.launch {
            prefs.petTapCare()
        }
    }

    fun dismissLostStreakNotice() {
        viewModelScope.launch {
            prefs.dismissLostStreakNotice()
        }
    }

    // --- Exam Reminders & Notifications ---
    fun upsertExamReminder(
        subject: String,
        examName: String,
        examDateMillis: Long,
        examTimeText: String = "",
        existingId: String? = null
    ) {
        val cleanSubject = subject.trim()
        val cleanExam = examName.trim().ifBlank { cleanSubject }
        if (cleanSubject.isBlank() || examDateMillis <= 0L) return
        viewModelScope.launch {
            val reminder = PenguinExamReminder(
                id = existingId ?: UUID.randomUUID().toString(),
                subject = cleanSubject,
                examName = cleanExam,
                examDateMillis = examDateMillis,
                examTimeText = examTimeText.trim()
            )
            prefs.upsertExamReminder(reminder)
            showBanner("Examen '$cleanSubject' guardado. Pingüinito te avisará a tiempo 🐧")
        }
    }

    fun deleteExamReminder(examId: String) {
        viewModelScope.launch {
            prefs.deleteExamReminder(examId)
            showBanner("Recordatorio de examen eliminado.")
        }
    }

    fun updateNotificationSettings(settings: PenguinNotificationSettings) {
        viewModelScope.launch {
            prefs.updateNotificationSettings(settings)
        }
    }

    fun sendTestExamNotification() {
        viewModelScope.launch {
            val nearest = penguinExams.value.firstOrNull { it.daysUntil() >= 0 }
                ?: penguinExams.value.firstOrNull()
            val sent = prefs.sendTestExamReminder(nearest)
            if (sent) {
                showBanner("Notificación de prueba enviada 🐧")
            } else {
                showBanner("Activa el permiso de notificaciones en tu dispositivo para probar avisos.")
            }
        }
    }

    fun syncExamNotificationsWithSystem() {
        viewModelScope.launch {
            prefs.syncExamRemindersWithSystem()
        }
    }

    private fun formatGrade10(grade: Float): String {
        val rounded = (grade * 10f).roundToInt() / 10f
        return if (rounded % 1f == 0f) rounded.toInt().toString() else String.format(java.util.Locale.US, "%.1f", rounded)
    }

    private fun awardFish(amount: Int, reason: String) {
        if (amount <= 0) return
        viewModelScope.launch {
            val balance = prefs.addFish(amount)
            val label = if (amount == 1) "pez" else "peces"
            _lastPenguinRewardNotice.value = "+$amount $label para ${penguinState.value.petName} por $reason (Total: $balance)"
        }
    }

    fun tapPenguin() {
        val current = penguinState.value
        val plan = studyPlanOverview.value
        if (current.lostStreakDaysNotice > 0) {
            viewModelScope.launch { prefs.dismissLostStreakNotice() }
        }
        if (current.isSleeping || current.reactionMood == PenguinReactionMood.SLEEPING) {
            _wokenUpThisSession.value = true
            triggerPenguinReaction(
                mood = PenguinReactionMood.WAKING_UP,
                message = pickNonRepeatingPhrase(PenguinPhraseBank.wakeUpPhrases),
                soundOverride = PenguinSoundEffect.WAKE_UP
            )
            viewModelScope.launch { prefs.petTapCare() }
            return
        }
        val lines = buildList {
            addAll(PenguinPhraseBank.tapShortPhrases)
            if (current.hungerLevel < 35) {
                add("¡Pío! Un pescadito porfa 🐟")
            } else if (plan.totalDueCards > 0) {
                add("¡${plan.totalDueCards} tarjetas pendientes!")
            }
            if (current.studyStreakDays > 0) {
                add("¡Racha de ${current.studyStreakDays}d! 🔥")
            }
        }
        val line = pickNonRepeatingPhrase(lines)
        triggerPenguinReaction(
            mood = PenguinReactionMood.TAPPED,
            message = line,
            soundOverride = PenguinSoundEffect.BABY_CALL
        )
        viewModelScope.launch {
            prefs.petTapCare()
        }
    }

    fun renamePenguin(name: String) {
        val clean = name.trim().take(24)
        if (clean.isBlank()) return
        viewModelScope.launch {
            prefs.renamePenguin(clean)
            triggerPenguinReaction(
                mood = PenguinReactionMood.TAPPED,
                message = "¡Ahora me llamo $clean! ♥",
                soundOverride = PenguinSoundEffect.BABY_CALL
            )
        }
    }

    fun feedPenguin() {
        _wokenUpThisSession.value = true
        viewModelScope.launch {
            val res = prefs.feedPenguin(fishCost = 1)
            if (res.isSuccess) {
                val st = res.getOrThrow()
                val basePhrase = pickNonRepeatingPhrase(PenguinPhraseBank.feedPhrases)
                triggerPenguinReaction(
                    mood = PenguinReactionMood.FED,
                    message = "$basePhrase Saciedad ${st.hungerLevel}% 🐟",
                    soundOverride = PenguinSoundEffect.EAT_FISH
                )
                _lastPenguinRewardNotice.value = "¡${st.petName} comió 1 pez! Saciedad ${st.hungerLevel}% • Felicidad ${st.happinessLevel}%"
            } else {
                showBanner(res.exceptionOrNull()?.message ?: "No se pudo alimentar a tu mascota.")
            }
        }
    }

    fun feedPenguinFeast() {
        _wokenUpThisSession.value = true
        viewModelScope.launch {
            val res = prefs.feedPenguin(fishCost = 3)
            if (res.isSuccess) {
                val st = res.getOrThrow()
                val basePhrase = pickNonRepeatingPhrase(PenguinPhraseBank.feedPhrases)
                triggerPenguinReaction(
                    mood = PenguinReactionMood.FED,
                    message = "$basePhrase ¡Banquete completo! Saciedad ${st.hungerLevel}% 💪🐟",
                    soundOverride = PenguinSoundEffect.EAT_FISH
                )
                _lastPenguinRewardNotice.value = "¡Banquete servido a ${st.petName}! Saciedad ${st.hungerLevel}% • Felicidad ${st.happinessLevel}%"
            } else {
                showBanner(res.exceptionOrNull()?.message ?: "No tienes 3 pescados para el banquete.")
            }
        }
    }

    fun careForPenguin() {
        _wokenUpThisSession.value = true
        viewModelScope.launch {
            val happiness = prefs.careForPenguin()
            val basePhrase = pickNonRepeatingPhrase(PenguinPhraseBank.petPhrases)
            triggerPenguinReaction(
                mood = PenguinReactionMood.HAPPY_PETTED,
                message = "$basePhrase Felicidad al $happiness%",
                soundOverride = PenguinSoundEffect.PET
            )
            _lastPenguinRewardNotice.value = "Cuidaste a ${penguinState.value.petName} ♥ Felicidad al $happiness%"
        }
    }

    fun clearPenguinRewardNotice() {
        _lastPenguinRewardNotice.value = null
    }

    fun buyOrEquipOutfit(outfit: PenguinOutfit) {
        viewModelScope.launch {
            val res = prefs.buyOrEquipOutfit(outfit)
            if (res.isSuccess) {
                val bought = res.getOrDefault(false)
                triggerPenguinReaction(
                    mood = PenguinReactionMood.CELEBRATING,
                    message = if (bought) "¡Estrenando '${outfit.title}'! Me queda genial ✨" else "¡Me puse '${outfit.title}'!",
                    soundOverride = if (bought) PenguinSoundEffect.UNLOCK_ACCESSORY else PenguinSoundEffect.HAPPY
                )
                showBanner(
                    if (bought) "¡Desbloqueaste y equipaste '${outfit.title}'!"
                    else "Ahora viste '${outfit.title}'."
                )
            } else {
                showBanner(res.exceptionOrNull()?.message ?: "No se pudo equipar la ropa.")
            }
        }
    }

    fun buyOrEquipAccessory(accessory: PenguinAccessory) {
        viewModelScope.launch {
            val res = prefs.buyOrEquipAccessory(accessory)
            if (res.isSuccess) {
                val bought = res.getOrDefault(false)
                triggerPenguinReaction(
                    mood = PenguinReactionMood.CELEBRATING,
                    message = if (bought) "¡Nuevo accesorio '${accessory.title}' desbloqueado! ✨" else "¡Equipado '${accessory.title}'!",
                    soundOverride = if (bought) PenguinSoundEffect.UNLOCK_ACCESSORY else PenguinSoundEffect.HAPPY
                )
                showBanner(
                    if (bought) "¡Desbloqueaste y equipaste '${accessory.title}'!"
                    else "Ahora usa '${accessory.title}'."
                )
            } else {
                showBanner(res.exceptionOrNull()?.message ?: "No se pudo equipar el accesorio.")
            }
        }
    }

    fun buyOrEquipHat(hat: PenguinHat) {
        viewModelScope.launch {
            val res = prefs.buyOrEquipHat(hat)
            if (res.isSuccess) {
                val bought = res.getOrDefault(false)
                triggerPenguinReaction(
                    mood = PenguinReactionMood.CELEBRATING,
                    message = if (bought) "¡Nuevo gorro '${hat.title}' desbloqueado! ✨" else "¡Equipado '${hat.title}'!",
                    soundOverride = if (bought) PenguinSoundEffect.UNLOCK_ACCESSORY else PenguinSoundEffect.HAPPY
                )
                showBanner(
                    if (bought) "¡Desbloqueaste y equipaste '${hat.title}'!"
                    else "Ahora usa '${hat.title}'."
                )
            } else {
                showBanner(res.exceptionOrNull()?.message ?: "No se pudo equipar el gorro.")
            }
        }
    }

    fun buyOrEquipScarf(scarf: PenguinScarf) {
        viewModelScope.launch {
            val res = prefs.buyOrEquipScarf(scarf)
            if (res.isSuccess) {
                val bought = res.getOrDefault(false)
                triggerPenguinReaction(
                    mood = PenguinReactionMood.CELEBRATING,
                    message = if (bought) "¡Nueva bufanda '${scarf.title}' desbloqueada! ✨" else "¡Equipada '${scarf.title}'!",
                    soundOverride = if (bought) PenguinSoundEffect.UNLOCK_ACCESSORY else PenguinSoundEffect.HAPPY
                )
                showBanner(
                    if (bought) "¡Desbloqueaste y equipaste '${scarf.title}'!"
                    else "Ahora usa '${scarf.title}'."
                )
            } else {
                showBanner(res.exceptionOrNull()?.message ?: "No se pudo equipar la bufanda.")
            }
        }
    }

    fun resetMascotAppearance() {
        viewModelScope.launch {
            prefs.resetMascotToOriginalAppearance()
            triggerPenguinReaction(
                mood = PenguinReactionMood.TAPPED,
                message = "¡De vuelta a mi plumaje azul original! 🐧",
                soundOverride = PenguinSoundEffect.HAPPY
            )
            showBanner("Pingüinito volvió a su apariencia original.")
        }
    }

    // --- Manual Export / Import Backup ---
    fun prepareExportPreview(includePdfFiles: Boolean) {
        viewModelScope.launch {
            _exportPreview.value = backup.getExportPreview(includePdfFiles)
        }
    }

    fun clearBackupStatus() {
        _backupStatus.value = BackupOperationStatus.Idle
    }

    fun exportBackup(uri: Uri, includePdfFiles: Boolean) {
        viewModelScope.launch {
            _backupBusy.value = true
            _backupStatus.value = BackupOperationStatus.InProgress(
                if (includePdfFiles) "Creando respaldo completo (con archivos PDF)..."
                else "Creando respaldo ligero (sin archivos PDF)..."
            )
            val res = backup.exportBackupToUri(uri, includePdfFiles)
            _backupBusy.value = false
            if (res.isSuccess) {
                val summary = res.getOrThrow()
                val modeTxt = if (summary.includedPdfBinaries) "con archivos PDF" else "sin archivos PDF"
                val msg = "Respaldo guardado ($modeTxt): ${summary.topicCount} temas, ${summary.pdfCount} PDFs, ${summary.questionCount} preguntas, ${summary.errorCount} errores, ${summary.flashcardCount} tarjetas y ${summary.conceptCount} conceptos."
                _backupStatus.value = BackupOperationStatus.Success(msg)
                showBanner(msg)
            } else {
                val errMsg = res.exceptionOrNull()?.message ?: "Error al crear el respaldo."
                _backupStatus.value = BackupOperationStatus.Error(errMsg)
                showBanner(errMsg)
            }
        }
    }

    fun restoreBackup(uri: Uri) {
        viewModelScope.launch {
            _backupBusy.value = true
            _backupStatus.value = BackupOperationStatus.InProgress("Validando y restaurando respaldo...")
            val res = backup.restoreBackupFromUri(uri)
            _backupBusy.value = false
            refreshStorageStats()
            if (res.isSuccess) {
                scannedOcrSignatureByPdf.clear()
                refreshAllOcrSnapshotsFromStorage()
                val s = res.getOrThrow()
                val notes = buildList {
                    if (s.pdfRecordsReused > 0) add("${s.pdfRecordsReused} PDFs verificados por SHA-256 reutilizados")
                    if (s.pdfsCreatedUnverified > 0) add("aviso: ${s.pdfsCreatedUnverified} PDFs sin SHA-256 comprobable se crearon aparte")
                    if (s.flashcardsMerged > 0 || s.conceptsMerged > 0) add("fusionados sin duplicar: ${s.flashcardsMerged} tarjetas y ${s.conceptsMerged} conceptos")
                    if (s.skippedDueToLimit > 0) add("${s.skippedDueToLimit} omitidos por límite de 100 PDFs")
                }
                val suffix = if (notes.isEmpty()) "." else " (${notes.joinToString("; ")})."
                val msg = "Respaldo restaurado: ${s.topicsRestored} temas nuevos, ${s.pdfRecordsRestored} PDFs nuevos (${s.pdfFilesRestored} archivos), ${s.questionsRestored} preguntas, ${s.errorsRestored} errores, ${s.flashcardsRestored} tarjetas y ${s.conceptsRestored} conceptos$suffix"
                _backupStatus.value = BackupOperationStatus.Success(msg)
                showBanner(msg)
            } else {
                val errMsg = res.exceptionOrNull()?.message ?: "No se pudo restaurar el respaldo."
                _backupStatus.value = BackupOperationStatus.Error(errMsg)
                showBanner(errMsg)
            }
        }
    }

    private suspend fun updateConceptMasteryFromUserAnswer(
        pdfId: Long?,
        topicId: Long,
        keyConcept: String,
        sourceHint: String,
        questionText: String,
        targetState: ConceptMasteryState
    ) {
        runCatching {
            val candidateConcepts = if (pdfId != null) {
                dao.getConceptsForPdfOnce(pdfId)
            } else {
                dao.getConceptsForTopicsOnce(listOf(topicId))
            }
            val matchedIds = PdfContextRetriever.findMatchingConceptIds(
                concepts = candidateConcepts,
                keyConcept = keyConcept,
                sourceHint = sourceHint,
                questionText = questionText
            )
            val nowMs = System.currentTimeMillis()
            val candidateById = candidateConcepts.associateBy { it.id }
            matchedIds.forEach { conceptId ->
                val existing = candidateById[conceptId]
                if (existing != null && targetState != ConceptMasteryState.SEEN) {
                    val isCorrect = targetState == ConceptMasteryState.MASTERED
                    val schedule = SmartReviewScheduler.computeNextSchedule(
                        currentIntervalDays = existing.intervalDays,
                        isCorrect = isCorrect,
                        nowMillis = nowMs
                    )
                    dao.updateConceptSpacedReview(
                        conceptId = conceptId,
                        masteryState = schedule.nextMasteryState.id,
                        intervalDays = schedule.nextIntervalDays,
                        nextReviewAt = schedule.nextReviewAtMillis,
                        reviewedAt = nowMs
                    )
                } else {
                    dao.updateConceptMastery(conceptId, targetState.id, nowMs)
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        liveOral.release()
        penguinSound.release()
    }

    companion object {
        fun provideFactory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return SenseiViewModel(container) as T
                }
            }
    }
}

fun parseOptionsJson(optionsJson: String): List<String> {
    return runCatching {
        val arr = JSONArray(optionsJson)
        (0 until arr.length()).map { arr.getString(it) }
    }.getOrDefault(emptyList())
}
