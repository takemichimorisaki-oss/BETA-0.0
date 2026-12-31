package com.example.ui.guidedclass

import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.ai.GeminiRequestPriority
import com.example.data.local.ConceptEntity
import com.example.data.local.ConceptMasteryState
import com.example.data.local.ErrorHistoryEntity
import com.example.data.local.GuidedClassProgressEntity
import com.example.data.local.PdfDocumentEntity
import com.example.data.pdf.ConceptMapProgress
import com.example.data.pdf.PdfContextRetriever
import com.example.data.pdf.PdfIndexingWorkScheduler
import com.example.data.util.ErrorMemoryHelper
import com.example.model.AiPersonality
import com.example.model.PdfStatus
import com.example.model.SmartReviewScheduler
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class GuidedClassUiState(
    val selectedTopic: GuidedClassTopicItem? = null,
    val showPdfPicker: Boolean = false,
    val isLoading: Boolean = false,
    val isSectionLoading: Boolean = false,
    val loadingMessage: String = "",
    val errorMessage: String? = null,
    val errorPdf: PdfDocumentEntity? = null,
    val missingConceptMapPrompt: MissingConceptMapPrompt? = null,
    val generatingConceptMapPdfId: Long? = null,
    val conceptMapWaitProgress: ConceptMapProgress? = null,
    val pendingTutorSwitch: PendingTutorSwitchConfirmation? = null,
    val activePlan: GuidedClassPlan? = null,
    val currentStepIndex: Int = 0,
    val revealedBoardUnits: Int = 0,
    val isPaused: Boolean = false,
    val isClassCompleted: Boolean = false,
    val coverageReport: GuidedClassCoverageReport? = null,
    val coveredConceptIds: Set<Long> = emptySet(),
    val currentPageBitmap: Bitmap? = null,
    val isPageBitmapLoading: Boolean = false,
    val voiceMutedInClass: Boolean = false,
    val interactionMode: ClassInteractionMode = ClassInteractionMode.NONE,
    val activeCheckpointQuestionIndex: Int = 0,
    val studentInputText: String = "",
    val isEvaluatingInteraction: Boolean = false,
    val checkpointEvaluation: GuidedClassAnswerEvaluation? = null,
    val studentQuestionReply: GuidedClassStudentQuestionReply? = null,
    val boardOverlay: ClassBoardOverlay? = null,
    val completedCheckpointsByStep: Map<Int, Set<Int>> = emptyMap(),
    val rewardedCheckpointSteps: Set<String> = emptySet(),
    val fishRewardNotice: String? = null,
    val activeTutor: AiPersonality = AiPersonality.STRICT_DRILL,
    val awaitingPriorKnowledge: Boolean = false,
    val priorKnowledgeQuestionText: String = "",
    val priorKnowledgeLevel: PriorKnowledgeLevel? = null,
    val openingIntroMessage: String = "",
    val questionRetryCounts: Map<String, Int> = emptyMap(),
    val isInFinalClosing: Boolean = false,
    val isLoadingFinalClosing: Boolean = false,
    val closingIntroMessage: String = "",
    val closingSummaryPoints: List<String> = emptyList(),
    val finalQuestions: List<GuidedClassCheckpointItem> = emptyList(),
    val finalQuestionIndex: Int = 0,
    val completedFinalQuestions: Set<Int> = emptySet(),
    val farewellMessage: String = "",
    val safetyCrisisMessage: String? = null
) {
    val currentStep: GuidedClassStep?
        get() = activePlan?.steps?.getOrNull(currentStepIndex)

    val completedCheckpointSteps: Set<Int>
        get() {
            val steps = activePlan?.steps ?: return emptySet()
            return steps.mapIndexedNotNull { idx, step ->
                val totalQ = step.effectiveCheckpoints().size
                val doneQ = completedCheckpointsByStep[idx].orEmpty().size
                if (totalQ == 0 || doneQ >= totalQ) idx else null
            }.toSet()
        }

    val currentStepPendingCheckpointIndex: Int?
        get() {
            val step = currentStep ?: return null
            val list = step.effectiveCheckpoints()
            if (list.isEmpty()) return null
            val done = completedCheckpointsByStep[currentStepIndex].orEmpty()
            return list.indices.firstOrNull { it !in done }
        }

    val currentRetryAttemptCount: Int
        get() {
            val key = if (isInFinalClosing) {
                "final_$finalQuestionIndex"
            } else {
                "${currentStepIndex}_$activeCheckpointQuestionIndex"
            }
            return questionRetryCounts[key] ?: 0
        }

    val activeFinalQuestion: GuidedClassCheckpointItem?
        get() = finalQuestions.getOrNull(finalQuestionIndex)

    val hasMoreFinalQuestions: Boolean
        get() = finalQuestions.indices.any { it != finalQuestionIndex && it !in completedFinalQuestions }
}

class GuidedClassViewModel(
    applicationContext: Context,
    private val container: AppContainer,
    initialSelectedTopicIds: Set<Long>,
    initialTutor: AiPersonality = AiPersonality.STRICT_DRILL
) : ViewModel() {

    private val appContext = applicationContext.applicationContext
    private val dao = container.dao
    private val pdfVault = container.pdfVault
    private val network = container.networkMonitor
    private val progressStore = GuidedClassProgressStore(appContext)
    private val phraseSelector = GuidedClassPhraseSelector()

    private val generator = GuidedClassGenerator(
        appContext = appContext,
        dao = dao,
        pdfVault = pdfVault,
        aiService = container.aiService,
        progressStore = progressStore,
        contextRetriever = container.contextRetriever,
        phraseSelector = phraseSelector
    )

    private val voiceInput = GuidedClassVoiceInput(
        context = appContext,
        transcribeWavAudio = generator::transcribeAudioWavWithGemini
    )

    private val _progressRefreshTick = MutableStateFlow(0L)
    private val _uiState = MutableStateFlow(GuidedClassUiState(activeTutor = initialTutor))
    val uiState: StateFlow<GuidedClassUiState> = _uiState.asStateFlow()

    val voiceState: StateFlow<GuidedClassVoiceState> = voiceInput.state
    val isOnline: StateFlow<Boolean> = network.isOnline

    val availableTopics: StateFlow<List<GuidedClassTopicItem>> = combine(
        combine(
            dao.observeTopics(),
            dao.observePdfsWithTopics(),
            dao.observeAllCrossRefs()
        ) { topics, pdfsWithTopics, crossRefs ->
            Triple(topics, pdfsWithTopics, crossRefs)
        },
        combine(
            dao.observeAllConcepts(),
            dao.observeAllQuestions(),
            dao.observeAllNotebookFlashcards(),
            dao.observeErrorHistory(),
            _progressRefreshTick
        ) { allConcepts, allQuestions, allFlashcards, allErrors, _ ->
            arrayOf(allConcepts, allQuestions, allFlashcards, allErrors)
        }
    ) { (topics, pdfsWithTopics, crossRefs), extras ->
        @Suppress("UNCHECKED_CAST")
        val allConcepts = extras[0] as List<com.example.data.local.ConceptEntity>
        @Suppress("UNCHECKED_CAST")
        val allQuestions = extras[1] as List<com.example.data.local.StudyQuestionEntity>
        @Suppress("UNCHECKED_CAST")
        val allFlashcards = extras[2] as List<com.example.data.local.NotebookFlashcardEntity>
        @Suppress("UNCHECKED_CAST")
        val allErrors = extras[3] as List<com.example.data.local.ErrorHistoryEntity>

        val existingPdfIds = pdfsWithTopics.map { it.pdf.id }.toSet()
        val visibleTopics = com.example.data.local.OrphanContentFilter.filterVisibleTopics(
            topics = topics,
            existingPdfIds = existingPdfIds,
            crossRefs = crossRefs,
            questions = allQuestions,
            flashcards = allFlashcards,
            errors = allErrors
        )
        val conceptsCountByPdf = allConcepts.groupingBy { it.pdfId }.eachCount()
        visibleTopics.mapNotNull { topic ->
            val matchingPdfs = pdfsWithTopics
                .filter { pwt -> pwt.topics.any { it.id == topic.id } }
                .map { pwt ->
                    val p = pwt.pdf
                    val status = PdfStatus.fromId(p.status)
                    val saved = progressStore.getProgress(p.id)
                    GuidedClassPdfItem(
                        pdfId = p.id,
                        title = p.title,
                        pageCount = p.pageCount,
                        statusLabel = if (p.processedPages > 0) {
                            "${p.processedPages}/${p.pageCount} págs."
                        } else {
                            status.label
                        },
                        isProcessed = status == PdfStatus.INDEXED || status == PdfStatus.LOCAL_TEXT_ONLY || p.completedBatches > 0,
                        savedProgress = saved,
                        conceptMapCount = conceptsCountByPdf[p.id] ?: 0
                    )
                }
            if (matchingPdfs.isEmpty()) {
                null
            } else {
                GuidedClassTopicItem(
                    topicId = topic.id,
                    name = topic.name,
                    description = topic.description,
                    pdfs = matchingPdfs,
                    lastUsedPdfId = progressStore.getLastPdfForTopic(topic.id)
                )
            }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val preferences = container.preferences.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, com.example.data.local.UserStudyPreferences())

    private var revealJob: Job? = null
    private var pageRenderJob: Job? = null
    private var checkpointWaitJob: Job? = null
    private var sectionLoadJob: Job? = null
    private var prefetchJob: Job? = null
    private var mapWaitJob: Job? = null
    private var autoEntryConsumed = false
    private var pendingLaunchTopic: GuidedClassTopicItem? = null
    private var pendingLaunchPdfId: Long? = null
    private var pendingResumeSaved: Boolean = true
    private var pendingForceRegenerate: Boolean = false
    private var pendingAllowFallbackWithoutMap: Boolean = false
    private var marcoWaterJokeUsedInClass: Boolean = false

    private fun canUseMarcoWaterJoke(tutor: AiPersonality): Boolean =
        tutor == AiPersonality.OPTIMISTIC_COACH &&
            preferences.value.marcoWaterJokeEnabled &&
            !marcoWaterJokeUsedInClass

    private fun markMarcoJokeIfPresent(tutor: AiPersonality, vararg texts: String) {
        if (tutor != AiPersonality.OPTIMISTIC_COACH) return
        if (texts.any { it.contains("atragant", ignoreCase = true) || it.contains("cof, cof", ignoreCase = true) }) {
            marcoWaterJokeUsedInClass = true
        }
    }

    init {
        viewModelScope.launch {
            availableTopics.collect { topicItems ->
                if (!autoEntryConsumed && topicItems.isNotEmpty() && _uiState.value.activePlan == null && !_uiState.value.isLoading && _uiState.value.missingConceptMapPrompt == null) {
                    val preselected = topicItems.firstOrNull { it.topicId in initialSelectedTopicIds }
                    if (preselected != null && initialSelectedTopicIds.size == 1) {
                        autoEntryConsumed = true
                        openTopic(preselected)
                    } else if (topicItems.size == 1) {
                        autoEntryConsumed = true
                        openTopic(topicItems.first())
                    }
                }
            }
        }
    }

    fun openTopic(topic: GuidedClassTopicItem) {
        autoEntryConsumed = true
        stopPlaybackAndAnimation()
        if (topic.pdfs.size == 1) {
            val singlePdf = topic.pdfs.first()
            startClassForPdf(topic, singlePdf.pdfId, resumeSaved = true)
        } else {
            _uiState.update {
                it.copy(
                    selectedTopic = topic,
                    showPdfPicker = true,
                    activePlan = null,
                    errorMessage = null,
                    errorPdf = null,
                    missingConceptMapPrompt = null,
                    isClassCompleted = false,
                    coverageReport = null,
                    interactionMode = ClassInteractionMode.NONE,
                    boardOverlay = null
                )
            }
        }
    }

    fun openPdfPickerForCurrentTopic() {
        val topic = _uiState.value.selectedTopic ?: return
        stopPlaybackAndAnimation()
        _uiState.update {
            it.copy(
                showPdfPicker = true,
                activePlan = null,
                errorMessage = null,
                errorPdf = null,
                missingConceptMapPrompt = null,
                isClassCompleted = false,
                coverageReport = null,
                interactionMode = ClassInteractionMode.NONE,
                boardOverlay = null
            )
        }
    }

    fun backToTopicList() {
        stopPlaybackAndAnimation()
        _uiState.update {
            GuidedClassUiState(
                voiceMutedInClass = it.voiceMutedInClass,
                activeTutor = it.activeTutor
            )
        }
        _progressRefreshTick.value++
    }

    fun startClassForPdf(
        topic: GuidedClassTopicItem,
        pdfId: Long,
        resumeSaved: Boolean = true,
        forceRegenerate: Boolean = false,
        allowFallbackWithoutMap: Boolean = false,
        skipPriorKnowledgePrompt: Boolean = false
    ) {
        stopPlaybackAndAnimation()
        marcoWaterJokeUsedInClass = false
        network.refresh()
        viewModelScope.launch {
            val pdf = dao.getPdfById(pdfId)
            if (pdf == null) {
                _uiState.update {
                    it.copy(
                        selectedTopic = topic,
                        showPdfPicker = false,
                        isLoading = false,
                        awaitingPriorKnowledge = false,
                        missingConceptMapPrompt = null,
                        errorMessage = "No se encontró el archivo PDF seleccionado."
                    )
                }
                return@launch
            }

            if (forceRegenerate) {
                dao.clearGuidedClassSectionCacheForPdf(pdfId)
            }

            val savedRoom = if (resumeSaved) dao.getGuidedClassProgress(pdfId) else null
            val savedStore = if (resumeSaved) progressStore.getProgress(pdfId) else null
            val effectiveTutor = if (savedRoom != null && !savedRoom.completed) {
                AiPersonality.fromId(savedRoom.activeTutorId)
            } else {
                _uiState.value.activeTutor
            }

            // Ensure concept-map check happens before prior-knowledge question if needed
            val existingConcepts = dao.getConceptsForPdfOnce(pdfId)
            if (existingConcepts.isEmpty() && !allowFallbackWithoutMap) {
                val pdfItem = topic.pdfs.firstOrNull { it.pdfId == pdfId } ?: GuidedClassPdfItem(
                    pdfId = pdf.id,
                    title = pdf.title,
                    pageCount = pdf.pageCount,
                    statusLabel = PdfStatus.fromId(pdf.status).label,
                    isProcessed = true,
                    savedProgress = savedStore,
                    conceptMapCount = 0
                )
                _uiState.update {
                    it.copy(
                        selectedTopic = topic,
                        showPdfPicker = false,
                        isLoading = false,
                        awaitingPriorKnowledge = false,
                        missingConceptMapPrompt = MissingConceptMapPrompt(topic = topic, pdf = pdfItem),
                        activeTutor = effectiveTutor
                    )
                }
                return@launch
            }

            // Pregunta previa obligatoria al iniciar la clase (se guarda solo para esta sesión)
            val needsPriorQuestion = !skipPriorKnowledgePrompt &&
                (_uiState.value.priorKnowledgeLevel == null || pendingLaunchPdfId != pdfId)
            if (needsPriorQuestion) {
                pendingLaunchTopic = topic
                pendingLaunchPdfId = pdfId
                pendingResumeSaved = resumeSaved
                pendingForceRegenerate = forceRegenerate
                pendingAllowFallbackWithoutMap = allowFallbackWithoutMap
                _uiState.update {
                    it.copy(
                        selectedTopic = topic,
                        showPdfPicker = false,
                        isLoading = false,
                        isSectionLoading = false,
                        errorMessage = null,
                        errorPdf = null,
                        missingConceptMapPrompt = null,
                        activePlan = null,
                        isClassCompleted = false,
                        isInFinalClosing = false,
                        isLoadingFinalClosing = false,
                        coverageReport = null,
                        interactionMode = ClassInteractionMode.NONE,
                        checkpointEvaluation = null,
                        studentQuestionReply = null,
                        boardOverlay = null,
                        activeTutor = effectiveTutor,
                        awaitingPriorKnowledge = true,
                        priorKnowledgeQuestionText = phraseSelector.preClassQuestion(effectiveTutor),
                        priorKnowledgeLevel = null,
                        openingIntroMessage = "",
                        questionRetryCounts = emptyMap(),
                        closingSummaryPoints = emptyList(),
                        finalQuestions = emptyList(),
                        completedFinalQuestions = emptySet(),
                        finalQuestionIndex = 0,
                        farewellMessage = ""
                    )
                }
                return@launch
            }

            val chosenPriorKnowledge = _uiState.value.priorKnowledgeLevel ?: PriorKnowledgeLevel.SKIMMED

            _uiState.update {
                it.copy(
                    selectedTopic = topic,
                    showPdfPicker = false,
                    awaitingPriorKnowledge = false,
                    isLoading = true,
                    isSectionLoading = false,
                    loadingMessage = "${effectiveTutor.characterName} está organizando los bloques de \"${pdf.title}\"...",
                    errorMessage = null,
                    errorPdf = null,
                    missingConceptMapPrompt = null,
                    generatingConceptMapPdfId = null,
                    activePlan = null,
                    isClassCompleted = false,
                    isInFinalClosing = false,
                    isLoadingFinalClosing = false,
                    coverageReport = null,
                    interactionMode = ClassInteractionMode.NONE,
                    checkpointEvaluation = null,
                    studentQuestionReply = null,
                    boardOverlay = null,
                    activeTutor = effectiveTutor
                )
            }

            val outlineResult = generator.prepareClassPlanOutline(
                topicId = topic.topicId,
                topicName = topic.name,
                pdf = pdf,
                tutor = effectiveTutor,
                allowRetrieverFallbackWithoutMap = allowFallbackWithoutMap,
                priorKnowledge = chosenPriorKnowledge
            )

            if (outlineResult.isFailure) {
                val msg = outlineResult.exceptionOrNull()?.message.orEmpty()
                if (msg == "CONCEPT_MAP_REQUIRED") {
                    val pdfItem = topic.pdfs.firstOrNull { it.pdfId == pdfId } ?: GuidedClassPdfItem(
                        pdfId = pdf.id,
                        title = pdf.title,
                        pageCount = pdf.pageCount,
                        statusLabel = PdfStatus.fromId(pdf.status).label,
                        isProcessed = true,
                        savedProgress = savedStore,
                        conceptMapCount = 0
                    )
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            missingConceptMapPrompt = MissingConceptMapPrompt(topic = topic, pdf = pdfItem)
                        )
                    }
                    return@launch
                }

                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = msg.ifBlank { "No se pudo iniciar la clase con este PDF." },
                        errorPdf = pdf
                    )
                }
                return@launch
            }

            val plan = outlineResult.getOrThrow()
            val maxIdx = (plan.steps.size - 1).coerceAtLeast(0)
            val initialStep = when {
                !resumeSaved -> 0
                savedRoom != null && !savedRoom.completed -> savedRoom.currentSectionIndex.coerceIn(0, maxIdx)
                savedStore != null && !savedStore.completed -> savedStore.lastStepIndex.coerceIn(0, maxIdx)
                else -> 0
            }
            val restoredCovered = if (resumeSaved && savedRoom != null && !savedRoom.completed) {
                GuidedClassProgressStore.decodeLongSet(savedRoom.coveredConceptIdsJson)
            } else {
                emptySet()
            }
            val restoredCheckpoints = if (resumeSaved && savedRoom != null && !savedRoom.completed) {
                GuidedClassProgressStore.decodeCheckpointMap(savedRoom.completedCheckpointsJson)
            } else {
                emptyMap()
            }

            _uiState.update {
                it.copy(
                    selectedTopic = topic,
                    showPdfPicker = false,
                    isLoading = false,
                    errorMessage = null,
                    errorPdf = null,
                    missingConceptMapPrompt = null,
                    activePlan = plan,
                    currentStepIndex = initialStep,
                    revealedBoardUnits = 0,
                    isPaused = false,
                    isClassCompleted = false,
                    coverageReport = null,
                    coveredConceptIds = restoredCovered,
                    interactionMode = ClassInteractionMode.NONE,
                    completedCheckpointsByStep = restoredCheckpoints,
                    rewardedCheckpointSteps = emptySet(),
                    fishRewardNotice = null,
                    activeTutor = effectiveTutor
                )
            }

            val topicUnresolvedErrors = ErrorMemoryHelper.filterUnresolvedForTopics(
                dao.getAllErrorHistoryOnce(),
                setOf(topic.topicId)
            )
            if (topicUnresolvedErrors.isNotEmpty()) {
                val reminder = ErrorMemoryHelper.buildPreReviewReminder(
                    entry = topicUnresolvedErrors.first(),
                    personality = effectiveTutor,
                    profanityIntensity = preferences.value.profanityIntensity
                )
                _uiState.update { curr ->
                    val baseIntro = curr.openingIntroMessage.trim()
                    if (baseIntro.contains(reminder)) curr
                    else curr.copy(openingIntroMessage = listOf(baseIntro, reminder).filter { it.isNotBlank() }.joinToString("\n\n"))
                }
            }

            ensureSectionLoadedAndEnter(initialStep, autoSpeak = true, forceRegenerate = forceRegenerate)
        }
    }

    /**
     * Guarda el nivel de conocimiento previo solo para la clase actual y arranca el primer bloque.
     */
    fun answerPriorKnowledge(level: PriorKnowledgeLevel) {
        val topic = pendingLaunchTopic ?: _uiState.value.selectedTopic ?: return
        val pdfId = pendingLaunchPdfId ?: return
        val tutor = _uiState.value.activeTutor
        val intro = phraseSelector.openingMessage(tutor, level)
        _uiState.update {
            it.copy(
                awaitingPriorKnowledge = false,
                priorKnowledgeLevel = level,
                openingIntroMessage = intro
            )
        }
        startClassForPdf(
            topic = topic,
            pdfId = pdfId,
            resumeSaved = pendingResumeSaved,
            forceRegenerate = pendingForceRegenerate,
            allowFallbackWithoutMap = pendingAllowFallbackWithoutMap,
            skipPriorKnowledgePrompt = true
        )
    }

    fun dismissPriorKnowledgePrompt() {
        val st = _uiState.value
        _uiState.update {
            it.copy(
                awaitingPriorKnowledge = false,
                priorKnowledgeLevel = null
            )
        }
        if ((st.selectedTopic?.pdfs?.size ?: 0) > 1) {
            openPdfPickerForCurrentTopic()
        } else {
            backToTopicList()
        }
    }

    fun generateConceptMapFirstForMissingPrompt() {
        val prompt = _uiState.value.missingConceptMapPrompt ?: return
        val pdfId = prompt.pdf.pdfId
        network.refresh()
        PdfIndexingWorkScheduler.enqueueConceptMapForPdf(appContext, pdfId)
        _uiState.update {
            it.copy(
                generatingConceptMapPdfId = pdfId,
                conceptMapWaitProgress = null
            )
        }

        mapWaitJob?.cancel()
        mapWaitJob = viewModelScope.launch {
            launch {
                container.conceptMapGenerator.activeProgress.collect { progressMap ->
                    val current = progressMap[pdfId]
                    if (current != null) {
                        _uiState.update { st -> st.copy(conceptMapWaitProgress = current) }
                    }
                }
            }
            dao.observeConceptsForPdf(pdfId).collect { concepts ->
                if (concepts.isNotEmpty()) {
                    // Wait until concept sections have no pending work or enough concepts are ready
                    val sections = dao.getConceptSectionsForPdfOnce(pdfId)
                    val stillPending = sections.any { it.status == "PENDING" }
                    if (sections.isNotEmpty() && !stillPending) {
                        mapWaitJob?.cancel()
                        startClassForPdf(prompt.topic, pdfId, resumeSaved = true, allowFallbackWithoutMap = false)
                    }
                }
            }
        }
    }

    fun cancelWaitingConceptMapAndUseFallback() {
        val prompt = _uiState.value.missingConceptMapPrompt ?: return
        mapWaitJob?.cancel()
        _uiState.update { it.copy(generatingConceptMapPdfId = null, conceptMapWaitProgress = null) }
        startClassForPdf(
            topic = prompt.topic,
            pdfId = prompt.pdf.pdfId,
            resumeSaved = true,
            allowFallbackWithoutMap = true
        )
    }

    fun dismissMissingConceptMapPrompt() {
        mapWaitJob?.cancel()
        val st = _uiState.value
        _uiState.update { it.copy(missingConceptMapPrompt = null, generatingConceptMapPdfId = null, conceptMapWaitProgress = null) }
        if ((st.selectedTopic?.pdfs?.size ?: 0) > 1) {
            openPdfPickerForCurrentTopic()
        } else {
            backToTopicList()
        }
    }

    fun switchClassTutor(newTutor: AiPersonality) {
        val st = _uiState.value
        if (st.activeTutor == newTutor) return
        val plan = st.activePlan
        val bp = plan?.blueprints?.getOrNull(st.currentStepIndex)

        if (plan == null || bp == null) {
            _uiState.update { it.copy(activeTutor = newTutor) }
            return
        }

        val pk = st.priorKnowledgeLevel ?: plan.priorKnowledgeLevel
        viewModelScope.launch {
            val cached = generator.isSectionCachedForTutor(
                pdfId = plan.pdfId,
                sectionIndex = bp.sectionIndex,
                startPage = bp.startPage,
                endPage = bp.endPage,
                tutor = newTutor,
                fingerprint = plan.contentFingerprint,
                priorKnowledge = pk
            )
            if (cached || !isOnline.value) {
                applyTutorSwitchPreservingProgress(newTutor, forceRegenerateCurrent = false)
            } else {
                _uiState.update {
                    it.copy(
                        pendingTutorSwitch = PendingTutorSwitchConfirmation(
                            newTutor = newTutor,
                            sectionIndex = bp.sectionIndex,
                            sectionTitle = bp.title
                        )
                    )
                }
            }
        }
    }

    fun confirmPendingTutorSwitch() {
        val pending = _uiState.value.pendingTutorSwitch ?: return
        _uiState.update { it.copy(pendingTutorSwitch = null) }
        applyTutorSwitchPreservingProgress(pending.newTutor, forceRegenerateCurrent = true)
    }

    fun dismissPendingTutorSwitch() {
        _uiState.update { it.copy(pendingTutorSwitch = null) }
    }

    private fun applyTutorSwitchPreservingProgress(
        newTutor: AiPersonality,
        forceRegenerateCurrent: Boolean
    ) {
        val st = _uiState.value
        val plan = st.activePlan ?: return
        val idx = st.currentStepIndex
        prefetchJob?.cancel()
        sectionLoadJob?.cancel()

        _uiState.update {
            it.copy(
                activeTutor = newTutor,
                activePlan = it.activePlan?.copy(instructor = newTutor)
            )
        }
        persistCurrentProgress(idx, completed = false, coveredConceptIds = st.coveredConceptIds)
        ensureSectionLoadedAndEnter(
            index = idx,
            autoSpeak = true,
            forceRegenerate = forceRegenerateCurrent,
            overrideTutor = newTutor
        )
    }

    fun retryFailedPdfLoad() {
        val topic = _uiState.value.selectedTopic ?: return
        val pdf = _uiState.value.errorPdf ?: return
        startClassForPdf(topic, pdf.id, resumeSaved = true, forceRegenerate = false)
    }

    fun nextStep() {
        val st = _uiState.value
        val plan = st.activePlan ?: return
        val step = st.currentStep

        val pendingQIdx = st.currentStepPendingCheckpointIndex
        if (step != null &&
            pendingQIdx != null &&
            st.interactionMode == ClassInteractionMode.NONE
        ) {
            openCheckpointQuestionForCurrentStep(questionIndex = pendingQIdx)
            return
        }
        // Si está en una comprobación sin resolver, NO avanza hasta responder o agotar 2 reintentos
        if (st.interactionMode == ClassInteractionMode.CHECKPOINT_QUESTION &&
            st.checkpointEvaluation?.verdict != ClassAnswerVerdict.CORRECT &&
            st.checkpointEvaluation?.isMaxRetriesReveal != true
        ) {
            return
        }

        advanceFromCurrentBlock(st, plan, step)
    }

    /**
     * Control explícito del usuario: permite saltar el bloque actual en cualquier momento.
     */
    fun skipCurrentBlock() {
        val st = _uiState.value
        val plan = st.activePlan ?: return
        val step = st.currentStep
        voiceInput.stopAll()
        voiceInput.clearTranscript()
        revealJob?.cancel()
        checkpointWaitJob?.cancel()
        _uiState.update {
            it.copy(
                interactionMode = ClassInteractionMode.NONE,
                isPaused = false,
                studentInputText = "",
                checkpointEvaluation = null,
                studentQuestionReply = null,
                boardOverlay = null
            )
        }
        advanceFromCurrentBlock(st, plan, step)
    }

    private fun advanceFromCurrentBlock(
        st: GuidedClassUiState,
        plan: GuidedClassPlan,
        step: GuidedClassStep?
    ) {
        val bp = plan.blueprints.getOrNull(st.currentStepIndex)
        val sectionCovered = if (step != null && bp != null) {
            GuidedClassGenerator.computeSectionCoveredConceptIds(step, bp.targetConcepts)
        } else {
            step?.targetConceptIds?.toSet().orEmpty()
        }
        val updatedCovered = st.coveredConceptIds + sectionCovered

        val currentIdx = st.currentStepIndex
        if (currentIdx >= plan.steps.lastIndex) {
            viewModelScope.launch {
                val allPdfConcepts = if (plan.usedConceptMap) {
                    dao.getConceptsForPdfOnce(plan.pdfId)
                } else {
                    emptyList()
                }
                val missing = GuidedClassGenerator.findMissingConceptsLocally(allPdfConcepts, updatedCovered)
                if (missing.isNotEmpty() && !plan.blueprints.last().isGapFill) {
                    val gapMin = missing.minOf { it.startPage }.coerceIn(1, plan.totalPages)
                    val gapMax = missing.maxOf { it.endPage }.coerceIn(gapMin, plan.totalPages)
                    val gapIndex = plan.blueprints.size
                    val gapBlueprint = GuidedClassSectionBlueprint(
                        sectionIndex = gapIndex,
                        startPage = gapMin,
                        endPage = gapMax,
                        title = "Cobertura adicional (${missing.size} conceptos)",
                        targetConcepts = missing,
                        isGapFill = true
                    )
                    val placeholderGapStep = GuidedClassStep(
                        index = gapIndex,
                        title = gapBlueprint.title,
                        boardSummaryNote = "Fuente: ${plan.pdfTitle} • Págs. $gapMin–$gapMax",
                        sourcePage1Based = gapMin,
                        startPage1Based = gapMin,
                        endPage1Based = gapMax,
                        toshiroExplanation = "Completando conceptos faltantes para lograr 100% de cobertura...",
                        targetConceptIds = missing.map { it.id },
                        isGapFillSection = true,
                        isSectionLoaded = false
                    )
                    val expandedPlan = plan.copy(
                        blueprints = plan.blueprints + gapBlueprint,
                        steps = plan.steps + placeholderGapStep
                    )
                    _uiState.update {
                        it.copy(
                            activePlan = expandedPlan,
                            coveredConceptIds = updatedCovered
                        )
                    }
                    persistCurrentProgress(gapIndex, completed = false, coveredConceptIds = updatedCovered)
                    ensureSectionLoadedAndEnter(gapIndex, autoSpeak = true)
                    return@launch
                }

                // Al acabar los bloques, pasamos a la fase de Cierre (4-5 puntos + 3 preguntas finales)
                enterFinalClosingPhase(plan, updatedCovered)
            }
            return
        }

        _uiState.update { it.copy(coveredConceptIds = updatedCovered) }
        ensureSectionLoadedAndEnter(currentIdx + 1, autoSpeak = true)
    }

    private fun enterFinalClosingPhase(plan: GuidedClassPlan, coveredIds: Set<Long>) {
        stopPlaybackAndAnimation()
        val tutor = _uiState.value.activeTutor
        val pk = _uiState.value.priorKnowledgeLevel ?: plan.priorKnowledgeLevel
        _uiState.update {
            it.copy(
                coveredConceptIds = coveredIds,
                isInFinalClosing = true,
                isLoadingFinalClosing = true,
                closingIntroMessage = phraseSelector.closingQuestionsIntro(tutor),
                interactionMode = ClassInteractionMode.CHECKPOINT_QUESTION,
                studentInputText = "",
                checkpointEvaluation = null,
                boardOverlay = null,
                finalQuestionIndex = 0,
                completedFinalQuestions = emptySet()
            )
        }
        viewModelScope.launch {
            val closing = generator.generateClosingSummaryAndFinalQuestions(
                plan = plan,
                tutor = tutor,
                profanityIntensity = preferences.value.profanityIntensity,
                priorKnowledge = pk,
                isOnline = isOnline.value
            )
            _uiState.update {
                it.copy(
                    isLoadingFinalClosing = false,
                    closingSummaryPoints = closing.summaryPoints,
                    finalQuestions = closing.finalQuestions,
                    finalQuestionIndex = 0,
                    completedFinalQuestions = emptySet()
                )
            }
        }
    }

    fun finishClassFromClosing() {
        val st = _uiState.value
        val plan = st.activePlan ?: return
        stopPlaybackAndAnimation()
        viewModelScope.launch {
            val allPdfConcepts = if (plan.usedConceptMap) {
                dao.getConceptsForPdfOnce(plan.pdfId)
            } else {
                emptyList()
            }
            val finalReport = buildLocalCoverageReport(
                expandedOrCurrentPlan = plan,
                allPdfConcepts = allPdfConcepts,
                coveredIds = st.coveredConceptIds
            )
            persistCurrentProgress(
                stepIndex = plan.steps.lastIndex,
                completed = true,
                coveredConceptIds = st.coveredConceptIds
            )
            _progressRefreshTick.value++
            _uiState.update {
                it.copy(
                    isInFinalClosing = false,
                    isLoadingFinalClosing = false,
                    isClassCompleted = true,
                    coverageReport = finalReport,
                    farewellMessage = phraseSelector.farewell(it.activeTutor),
                    isPaused = false,
                    interactionMode = ClassInteractionMode.NONE,
                    checkpointEvaluation = null,
                    boardOverlay = null
                )
            }
        }
    }

    fun previousStep() {
        val currentIdx = _uiState.value.currentStepIndex
        if (currentIdx <= 0) return
        ensureSectionLoadedAndEnter(currentIdx - 1, autoSpeak = true)
    }

    fun togglePauseResume() {
        val st = _uiState.value
        val step = st.currentStep ?: return
        if (st.interactionMode != ClassInteractionMode.NONE) return
        if (st.isPaused) {
            _uiState.update { it.copy(isPaused = false) }
            startBoardRevealFrom(step, st.revealedBoardUnits)
        } else {
            revealJob?.cancel()
            checkpointWaitJob?.cancel()
            _uiState.update { it.copy(isPaused = true) }
        }
    }

    fun repeatCurrentExplanation() {
        val st = _uiState.value
        val step = st.currentStep ?: return
        checkpointWaitJob?.cancel()
        voiceInput.stopAll()
        _uiState.update {
            it.copy(
                isPaused = false,
                revealedBoardUnits = 0,
                interactionMode = ClassInteractionMode.NONE,
                checkpointEvaluation = null,
                studentQuestionReply = null,
                boardOverlay = null
            )
        }
        startBoardRevealFrom(step, 0)
    }

    fun toggleVoiceMutedInClass() {
        val nextMuted = !_uiState.value.voiceMutedInClass
        _uiState.update { it.copy(voiceMutedInClass = nextMuted) }
    }

    fun restartFromBeginning() {
        val plan = _uiState.value.activePlan ?: return
        val topic = _uiState.value.selectedTopic ?: return
        _uiState.update {
            it.copy(
                isClassCompleted = false,
                isInFinalClosing = false,
                isLoadingFinalClosing = false,
                coverageReport = null,
                coveredConceptIds = emptySet(),
                isPaused = false,
                interactionMode = ClassInteractionMode.NONE,
                checkpointEvaluation = null,
                studentQuestionReply = null,
                boardOverlay = null,
                completedCheckpointsByStep = emptyMap(),
                questionRetryCounts = emptyMap(),
                closingSummaryPoints = emptyList(),
                finalQuestions = emptyList(),
                finalQuestionIndex = 0,
                completedFinalQuestions = emptySet(),
                farewellMessage = "",
                priorKnowledgeLevel = null
            )
        }
        persistCurrentProgress(0, completed = false, coveredConceptIds = emptySet())
        startClassForPdf(topic, plan.pdfId, resumeSaved = false, skipPriorKnowledgePrompt = false)
    }

    fun openCheckpointQuestionForCurrentStep(questionIndex: Int? = null) {
        val st = _uiState.value
        val step = st.currentStep ?: return
        val list = step.effectiveCheckpoints()
        if (list.isEmpty()) return
        val chosenIdx = (questionIndex ?: st.currentStepPendingCheckpointIndex ?: 0).coerceIn(0, list.lastIndex)
        val chosen = list[chosenIdx]

        revealJob?.cancel()
        checkpointWaitJob?.cancel()
        voiceInput.stopAll()
        voiceInput.clearTranscript()
        val totalUnits = totalBoardUnitsFor(step)
        _uiState.update {
            it.copy(
                isPaused = true,
                revealedBoardUnits = totalUnits,
                interactionMode = ClassInteractionMode.CHECKPOINT_QUESTION,
                activeCheckpointQuestionIndex = chosenIdx,
                studentInputText = "",
                isEvaluatingInteraction = false,
                checkpointEvaluation = null,
                studentQuestionReply = null,
                boardOverlay = null
            )
        }
    }

    fun openStudentQuestionPrompt(startVoiceImmediately: Boolean = false) {
        val st = _uiState.value
        if (st.currentStep == null) return
        revealJob?.cancel()
        checkpointWaitJob?.cancel()
        voiceInput.stopAll()
        voiceInput.clearTranscript()
        _uiState.update {
            it.copy(
                isPaused = true,
                interactionMode = ClassInteractionMode.STUDENT_QUESTION,
                studentInputText = "",
                isEvaluatingInteraction = false,
                checkpointEvaluation = null,
                studentQuestionReply = null,
                boardOverlay = null
            )
        }
        if (startVoiceImmediately) {
            startVoiceListening()
        }
    }

    fun updateStudentInputText(value: String) {
        _uiState.update { it.copy(studentInputText = value) }
    }

    fun startVoiceListening() {
        voiceInput.startLiveListening(isOnline = isOnline.value)
    }

    fun stopVoiceListening() {
        voiceInput.stopListeningAndFinalize()
    }

    fun repeatVoiceListening() {
        voiceInput.clearTranscript()
        voiceInput.startLiveListening(isOnline = isOnline.value)
    }

    fun updateCapturedVoiceTranscript(edited: String) {
        voiceInput.updateCapturedTranscript(edited)
    }

    fun clearVoiceTranscript() {
        voiceInput.clearTranscript()
    }

    fun onMicPermissionDenied() {
        voiceInput.setVoiceWarning(
            "Permiso de micrófono denegado. Puedes escribir tu respuesta o pregunta por texto sin problema."
        )
    }

    fun confirmVoiceTranscriptAndSubmit() {
        val transcript = voiceState.value.capturedTranscript.trim()
        if (transcript.isBlank()) return
        voiceInput.clearTranscript()
        submitCurrentInteractionText(transcript)
    }

    fun submitTypedInteraction() {
        val text = _uiState.value.studentInputText.trim()
        if (text.isBlank()) return
        submitCurrentInteractionText(text)
    }

    private fun submitCurrentInteractionText(rawText: String) {
        val st = _uiState.value
        val plan = st.activePlan ?: return
        val step = st.currentStep ?: return
        val clean = rawText.trim()
        if (clean.isEmpty() || st.isEvaluatingInteraction) return

        voiceInput.stopAll()
        if (com.example.model.TutorCrisisSafety.detectSelfHarmOrSuicide(clean)) {
            revealJob?.cancel()
            checkpointWaitJob?.cancel()
            _uiState.update {
                it.copy(
                    isPaused = true,
                    isEvaluatingInteraction = false,
                    interactionMode = ClassInteractionMode.NONE,
                    studentInputText = "",
                    safetyCrisisMessage = com.example.model.TutorCrisisSafety.CRISIS_RESPONSE_MESSAGE
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                studentInputText = clean,
                isEvaluatingInteraction = true
            )
        }

        viewModelScope.launch {
            val profanity = preferences.value.profanityIntensity
            val currentTutor = _uiState.value.activeTutor
            when (st.interactionMode) {
                ClassInteractionMode.CHECKPOINT_QUESTION -> {
                    val isFinal = st.isInFinalClosing
                    val qItem: GuidedClassCheckpointItem?
                    val qIdx: Int
                    val qText: String
                    val qHint: String
                    val retryKey: String
                    val sourceCitation: String

                    if (isFinal) {
                        qIdx = st.finalQuestionIndex.coerceIn(0, (st.finalQuestions.size - 1).coerceAtLeast(0))
                        qItem = st.finalQuestions.getOrNull(qIdx)
                        qText = qItem?.question.orEmpty()
                        qHint = qItem?.expectedAnswerHint.orEmpty()
                        retryKey = "final_$qIdx"
                        sourceCitation = qItem?.sourceCitation.orEmpty()
                            .ifBlank { "${plan.pdfTitle} • Págs. 1–${plan.totalPages}" }
                    } else {
                        val checkpoints = step.effectiveCheckpoints()
                        qIdx = st.activeCheckpointQuestionIndex.coerceIn(0, (checkpoints.size - 1).coerceAtLeast(0))
                        qItem = checkpoints.getOrNull(qIdx)
                        qText = qItem?.question ?: step.checkpointQuestion
                        qHint = qItem?.expectedAnswerHint ?: step.expectedAnswerHint
                        retryKey = "${step.index}_$qIdx"
                        sourceCitation = qItem?.sourceCitation.orEmpty()
                            .ifBlank { step.boardSummaryNote.removePrefix("Fuente:").trim() }
                            .ifBlank { "${plan.pdfTitle} • Págs. ${step.startPage1Based}–${step.endPage1Based}" }
                    }

                    val priorFailCount = st.questionRetryCounts[retryKey] ?: 0
                    val pk = st.priorKnowledgeLevel ?: plan.priorKnowledgeLevel

                    val allErrors = dao.getAllErrorHistoryOnce()
                    val matchedErrorsForCheckpoint = ErrorMemoryHelper.findMatchingUnresolvedErrors(
                        allErrors = allErrors,
                        topicId = plan.topicId,
                        questionId = null,
                        questionText = qText,
                        keyConcept = step.title
                    )
                    val topicWeakErrorsContext = ErrorMemoryHelper.formatTopicErrorsForAi(
                        matchedErrorsForCheckpoint.ifEmpty {
                            ErrorMemoryHelper.filterUnresolvedForTopics(allErrors, setOf(plan.topicId), maxCount = 3)
                        },
                        maxCount = 3
                    )

                    val rawEval = generator.evaluateClassCheckpointAnswer(
                        pdfId = plan.pdfId,
                        topicName = plan.topicName,
                        pdfTitle = plan.pdfTitle,
                        step = step,
                        checkpointQuestion = qText,
                        expectedAnswerHint = qHint,
                        studentAnswer = clean,
                        tutor = currentTutor,
                        profanityIntensity = profanity,
                        isOnline = isOnline.value,
                        retryAttempt = priorFailCount,
                        priorKnowledge = pk,
                        questionAlternateExample = qItem?.alternateExample.orEmpty(),
                        questionHintText = qItem?.hintText.orEmpty(),
                        sourceCitation = sourceCitation,
                        allowMarcoWaterJoke = canUseMarcoWaterJoke(currentTutor),
                        topicWeakErrorsContext = topicWeakErrorsContext
                    )
                    val isCorrect = rawEval.verdict == ClassAnswerVerdict.CORRECT
                    val eval = if (isCorrect && matchedErrorsForCheckpoint.isNotEmpty()) {
                        val overcomeMsg = ErrorMemoryHelper.buildErrorOvercomeMessage(
                            entry = matchedErrorsForCheckpoint.first(),
                            personality = currentTutor,
                            profanityIntensity = profanity,
                            newCorrectAnswer = clean
                        )
                        rawEval.copy(
                            spokenFeedback = listOf(overcomeMsg, rawEval.spokenFeedback)
                                .filter { it.isNotBlank() }
                                .joinToString("\n")
                        )
                    } else {
                        rawEval
                    }
                    markMarcoJokeIfPresent(currentTutor, eval.spokenFeedback, eval.boardCorrectionSummary, eval.alternateExample)
                    val isQuestionResolved = isCorrect || eval.isMaxRetriesReveal

                    // Registrar acierto/fallo en el sistema de repaso espaciado existente
                    runCatching {
                        val pdfConcepts = dao.getConceptsForPdfOnce(plan.pdfId)
                        val keyConceptHint = qItem?.conceptNames?.joinToString(" ").orEmpty().ifBlank { step.title }
                        val matchedIds = PdfContextRetriever.findMatchingConceptIds(
                            concepts = pdfConcepts,
                            keyConcept = keyConceptHint,
                            sourceHint = sourceCitation,
                            questionText = qText,
                            fallbackPage = step.sourcePage1Based
                        )
                        val conceptsById = pdfConcepts.associateBy { it.id }
                        val nowMs = System.currentTimeMillis()
                        matchedIds.forEach { conceptId ->
                            val existing = conceptsById[conceptId]
                            if (existing != null) {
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
                                val fallbackMastery = if (isCorrect) ConceptMasteryState.MASTERED else ConceptMasteryState.WEAK
                                dao.updateConceptMastery(conceptId, fallbackMastery.id, nowMs)
                            }
                        }
                        if (!isCorrect) {
                            dao.recordTopicAttempt(plan.topicId, 1)
                            dao.insertErrorHistory(
                                ErrorHistoryEntity(
                                    topicId = plan.topicId,
                                    topicName = plan.topicName,
                                    pdfId = plan.pdfId,
                                    questionId = null,
                                    questionText = "[$sourceCitation] $qText",
                                    userAnswer = clean,
                                    whatIsWrong = eval.boardCorrectionTitle.ifBlank { "Fallo en pregunta de clase" },
                                    whyIsWrong = eval.spokenFeedback,
                                    howToFix = eval.revealedAnswerText.ifBlank { qHint.ifBlank { eval.alternateExample } },
                                    followUpQuestion = qText,
                                    personalityUsed = currentTutor.id
                                )
                            )
                        } else {
                            matchedErrorsForCheckpoint.forEach { err ->
                                dao.markErrorResolved(err.id)
                            }
                            dao.recordTopicAttempt(plan.topicId, 0)
                        }
                    }

                    val nextRetryCounts = if (!isCorrect) {
                        st.questionRetryCounts + (retryKey to (priorFailCount + 1))
                    } else {
                        st.questionRetryCounts
                    }

                    val nextCompletedMap = if (!isFinal && isQuestionResolved) {
                        val existingDone = st.completedCheckpointsByStep[step.index].orEmpty()
                        st.completedCheckpointsByStep + (step.index to (existingDone + qIdx))
                    } else {
                        st.completedCheckpointsByStep
                    }
                    val nextCompletedFinal = if (isFinal && isQuestionResolved) {
                        st.completedFinalQuestions + qIdx
                    } else {
                        st.completedFinalQuestions
                    }

                    var rewardNotice: String? = null
                    var nextRewarded = st.rewardedCheckpointSteps
                    if (isCorrect && retryKey !in st.rewardedCheckpointSteps) {
                        val updatedBalance = runCatching { container.preferences.addFish(1) }.getOrNull()
                        if (updatedBalance != null && updatedBalance > 0) {
                            nextRewarded = st.rewardedCheckpointSteps + retryKey
                            rewardNotice = "¡Bien contestado! +1 🐟 para Pingüinito (Total: $updatedBalance)"
                        }
                    }

                    val overlay = if (!isCorrect && !isFinal) {
                        ClassBoardOverlay(
                            isCorrection = true,
                            title = eval.boardCorrectionTitle.ifBlank { "Otro ejemplo ($sourceCitation)" },
                            summaryText = eval.revealedAnswerText.ifBlank { eval.boardCorrectionSummary },
                            exampleText = eval.alternateExample.ifBlank { eval.remedialExample },
                            points = if (eval.hintText.isNotBlank()) listOf("Pista: ${eval.hintText}") else emptyList(),
                            diagramType = eval.remedialDiagramType,
                            diagramTitle = eval.remedialDiagramTitle,
                            diagramNodes = eval.remedialDiagramNodes,
                            tableHeaders = eval.remedialTableHeaders,
                            tableRows = eval.remedialTableRows
                        )
                    } else null

                    _uiState.update {
                        it.copy(
                            isEvaluatingInteraction = false,
                            checkpointEvaluation = eval,
                            boardOverlay = overlay,
                            questionRetryCounts = nextRetryCounts,
                            completedCheckpointsByStep = nextCompletedMap,
                            completedFinalQuestions = nextCompletedFinal,
                            rewardedCheckpointSteps = nextRewarded,
                            fishRewardNotice = rewardNotice ?: it.fishRewardNotice
                        )
                    }
                    if (!isFinal) {
                        persistCurrentProgress(step.index, completed = false, coveredConceptIds = _uiState.value.coveredConceptIds)
                    }
                }

                ClassInteractionMode.STUDENT_QUESTION -> {
                    val reply = generator.answerStudentClassQuestion(
                        pdfId = plan.pdfId,
                        topicName = plan.topicName,
                        pdfTitle = plan.pdfTitle,
                        currentStep = step,
                        studentQuestion = clean,
                        tutor = currentTutor,
                        profanityIntensity = profanity,
                        isOnline = isOnline.value,
                        allowMarcoWaterJoke = canUseMarcoWaterJoke(currentTutor)
                    )
                    markMarcoJokeIfPresent(currentTutor, reply.answerText, reply.boardExample)

                    val overlay = ClassBoardOverlay(
                        isCorrection = false,
                        title = reply.boardNoteTitle.ifBlank { "Duda resuelta" },
                        summaryText = if (reply.notInPdf) "Aviso: no aparece detalle completo en los PDFs." else "",
                        exampleText = reply.boardExample,
                        points = reply.boardNotePoints,
                        diagramType = reply.diagramType,
                        diagramTitle = reply.diagramTitle,
                        diagramNodes = reply.diagramNodes
                    )

                    _uiState.update {
                        it.copy(
                            isEvaluatingInteraction = false,
                            studentQuestionReply = reply,
                            boardOverlay = overlay
                        )
                    }
                }

                ClassInteractionMode.NONE -> {
                    _uiState.update { it.copy(isEvaluatingInteraction = false) }
                }
            }
        }
    }

    /**
     * Permite cambiar la respuesta y reintentar la misma pregunta (conservando el conteo de reintentos y el ejemplo alterno en pizarrón).
     */
    fun retryCheckpointAnswer() {
        voiceInput.stopAll()
        voiceInput.clearTranscript()
        _uiState.update {
            it.copy(
                checkpointEvaluation = null
            )
        }
    }

    fun dismissCheckpointToChalkboard() {
        voiceInput.stopAll()
        voiceInput.clearTranscript()
        _uiState.update {
            it.copy(
                interactionMode = ClassInteractionMode.NONE,
                isPaused = true,
                checkpointEvaluation = null
            )
        }
    }

    fun skipOrContinueAfterCheckpoint() {
        val st = _uiState.value
        val plan = st.activePlan ?: return
        val step = st.currentStep ?: return
        val eval = st.checkpointEvaluation
        // La clase NO avanza hasta responder correctamente o agotar 2 reintentos
        val canAdvance = eval != null && (eval.verdict == ClassAnswerVerdict.CORRECT || eval.isMaxRetriesReveal)
        if (!canAdvance) return

        voiceInput.stopAll()
        voiceInput.clearTranscript()

        if (st.isInFinalClosing) {
            val updatedDoneFinal = st.completedFinalQuestions + st.finalQuestionIndex
            val nextFinalIdx = st.finalQuestions.indices.firstOrNull { it !in updatedDoneFinal }
            if (nextFinalIdx != null) {
                _uiState.update {
                    it.copy(
                        completedFinalQuestions = updatedDoneFinal,
                        finalQuestionIndex = nextFinalIdx,
                        checkpointEvaluation = null,
                        studentInputText = ""
                    )
                }
            } else {
                _uiState.update { it.copy(completedFinalQuestions = updatedDoneFinal) }
                finishClassFromClosing()
            }
            return
        }

        val existingDone = st.completedCheckpointsByStep[step.index].orEmpty()
        val updatedDone = existingDone + st.activeCheckpointQuestionIndex
        val updatedMap = st.completedCheckpointsByStep + (step.index to updatedDone)
        val checkpoints = step.effectiveCheckpoints()
        val nextPendingQ = checkpoints.indices.firstOrNull { it !in updatedDone }

        if (nextPendingQ != null) {
            _uiState.update {
                it.copy(
                    completedCheckpointsByStep = updatedMap,
                    checkpointEvaluation = null,
                    boardOverlay = null,
                    studentInputText = ""
                )
            }
            persistCurrentProgress(step.index, completed = false, coveredConceptIds = st.coveredConceptIds)
            openCheckpointQuestionForCurrentStep(questionIndex = nextPendingQ)
            return
        }

        _uiState.update {
            it.copy(
                interactionMode = ClassInteractionMode.NONE,
                isPaused = false,
                studentInputText = "",
                checkpointEvaluation = null,
                boardOverlay = null,
                completedCheckpointsByStep = updatedMap
            )
        }
        advanceFromCurrentBlock(
            st.copy(completedCheckpointsByStep = updatedMap, interactionMode = ClassInteractionMode.NONE),
            plan,
            step
        )
    }

    fun resumeClassAfterStudentQuestion() {
        val st = _uiState.value
        val step = st.currentStep ?: return
        voiceInput.stopAll()
        voiceInput.clearTranscript()
        _uiState.update {
            it.copy(
                interactionMode = ClassInteractionMode.NONE,
                isPaused = false,
                studentInputText = "",
                studentQuestionReply = null,
                boardOverlay = null
            )
        }
        startBoardRevealFrom(step, st.revealedBoardUnits)
    }

    fun onExitClass() {
        val st = _uiState.value
        if (st.activePlan != null) {
            persistCurrentProgress(
                stepIndex = st.currentStepIndex,
                completed = st.isClassCompleted,
                coveredConceptIds = st.coveredConceptIds
            )
            _progressRefreshTick.value++
        }
        stopPlaybackAndAnimation()
    }

    private fun ensureSectionLoadedAndEnter(
        index: Int,
        autoSpeak: Boolean,
        forceRegenerate: Boolean = false,
        overrideTutor: AiPersonality? = null
    ) {
        val st = _uiState.value
        val plan = st.activePlan ?: return
        val clamped = index.coerceIn(0, plan.steps.lastIndex)
        val bp = plan.blueprints.getOrNull(clamped)
        val currentStep = plan.steps[clamped]
        val tutor = overrideTutor ?: st.activeTutor
        val pk = st.priorKnowledgeLevel ?: plan.priorKnowledgeLevel
        val expectedLoadedId = "${tutor.id}_pk${pk.id}"

        sectionLoadJob?.cancel()

        if (!forceRegenerate && currentStep.isSectionLoaded && currentStep.loadedTutorId == expectedLoadedId) {
            enterStep(clamped, autoSpeak = autoSpeak)
            prefetchNextSections(clamped, tutor)
            return
        }

        if (bp == null) {
            enterStep(clamped, autoSpeak = autoSpeak)
            return
        }

        revealJob?.cancel()
        pageRenderJob?.cancel()
        checkpointWaitJob?.cancel()
        voiceInput.stopAll()

        _uiState.update {
            it.copy(
                currentStepIndex = clamped,
                isSectionLoading = true,
                loadingMessage = "${tutor.characterName} está preparando el bloque ${clamped + 1}/${plan.steps.size} (Págs. ${bp.startPage}–${bp.endPage})...",
                interactionMode = ClassInteractionMode.NONE,
                checkpointEvaluation = null,
                studentQuestionReply = null,
                boardOverlay = null
            )
        }

        sectionLoadJob = viewModelScope.launch {
            val prevConcepts = if (clamped > 0) {
                plan.steps.getOrNull(clamped - 1)?.conceptExplanations?.map { it.conceptName }.orEmpty()
            } else {
                emptyList()
            }

            val topicWeakErrorsContext = ErrorMemoryHelper.formatTopicErrorsForAi(
                ErrorMemoryHelper.filterUnresolvedForTopics(dao.getAllErrorHistoryOnce(), setOf(plan.topicId), maxCount = 4),
                maxCount = 4
            )
            val result = generator.loadOrGenerateSection(
                plan = plan,
                blueprint = bp,
                tutor = tutor,
                profanityIntensity = preferences.value.profanityIntensity,
                isOnline = isOnline.value,
                priority = GeminiRequestPriority.INTERACTIVE,
                previousConceptNames = prevConcepts,
                forceRegenerate = forceRegenerate,
                priorKnowledge = pk,
                allowMarcoWaterJoke = canUseMarcoWaterJoke(tutor),
                topicWeakErrorsContext = topicWeakErrorsContext
            )

            if (result.isSuccess) {
                val loadedStep = result.getOrThrow()
                markMarcoJokeIfPresent(tutor, loadedStep.toshiroExplanation, loadedStep.clinicalExampleOrAnalogy)
                val updatedSteps = _uiState.value.activePlan?.steps?.toMutableList() ?: return@launch
                if (clamped < updatedSteps.size) {
                    updatedSteps[clamped] = loadedStep
                }
                _uiState.update {
                    val currPlan = it.activePlan ?: return@update it
                    it.copy(
                        isSectionLoading = false,
                        activePlan = currPlan.copy(
                            steps = updatedSteps,
                            generatedWithAi = currPlan.generatedWithAi || loadedStep.isSectionLoaded
                        )
                    )
                }
                enterStep(clamped, autoSpeak = autoSpeak)
                prefetchNextSections(clamped, tutor)
            } else {
                _uiState.update {
                    it.copy(
                        isSectionLoading = false,
                        errorMessage = result.exceptionOrNull()?.message
                            ?: "No se pudo generar esta sección de la clase.",
                        errorPdf = dao.getPdfById(plan.pdfId)
                    )
                }
            }
        }
    }

    private fun prefetchNextSections(currentIndex: Int, tutor: AiPersonality) {
        if (!isOnline.value) return
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch {
            // Pre-generate ONLY the next 1-2 sections in background via Bloque 0 queue
            for (nextIdx in (currentIndex + 1)..(currentIndex + 2)) {
                if (!isActive) break
                val st = _uiState.value
                val plan = st.activePlan ?: break
                if (st.activeTutor != tutor) break
                if (nextIdx !in plan.steps.indices) break
                val existingStep = plan.steps[nextIdx]
                val pk = st.priorKnowledgeLevel ?: plan.priorKnowledgeLevel
                val expectedLoadedId = "${tutor.id}_pk${pk.id}"
                if (existingStep.isSectionLoaded && existingStep.loadedTutorId == expectedLoadedId) continue
                val bp = plan.blueprints.getOrNull(nextIdx) ?: continue

                val prevConcepts = plan.steps.getOrNull(nextIdx - 1)?.conceptExplanations?.map { it.conceptName }.orEmpty()
                val res = generator.loadOrGenerateSection(
                    plan = plan,
                    blueprint = bp,
                    tutor = tutor,
                    profanityIntensity = preferences.value.profanityIntensity,
                    isOnline = isOnline.value,
                    priority = GeminiRequestPriority.BACKGROUND,
                    previousConceptNames = prevConcepts,
                    forceRegenerate = false,
                    priorKnowledge = pk,
                    allowMarcoWaterJoke = canUseMarcoWaterJoke(tutor)
                )
                if (res.isSuccess) {
                    val loaded = res.getOrThrow()
                    markMarcoJokeIfPresent(tutor, loaded.toshiroExplanation, loaded.clinicalExampleOrAnalogy)
                    _uiState.update { curr ->
                        val currPlan = curr.activePlan ?: return@update curr
                        if (curr.activeTutor != tutor || nextIdx !in currPlan.steps.indices) return@update curr
                        val mutable = currPlan.steps.toMutableList()
                        mutable[nextIdx] = loaded
                        curr.copy(activePlan = currPlan.copy(steps = mutable))
                    }
                }
            }
        }
    }

    private fun enterStep(index: Int, autoSpeak: Boolean) {
        val plan = _uiState.value.activePlan ?: return
        val clamped = index.coerceIn(0, plan.steps.lastIndex)
        val step = plan.steps[clamped]

        revealJob?.cancel()
        pageRenderJob?.cancel()
        checkpointWaitJob?.cancel()
        voiceInput.stopAll()
        voiceInput.clearTranscript()

        val newlyExplained = if (step.isSectionLoaded) {
            val bp = plan.blueprints.getOrNull(clamped)
            if (bp != null) GuidedClassGenerator.computeSectionCoveredConceptIds(step, bp.targetConcepts)
            else emptySet()
        } else {
            emptySet()
        }
        val mergedCovered = _uiState.value.coveredConceptIds + newlyExplained

        _uiState.update {
            it.copy(
                currentStepIndex = clamped,
                revealedBoardUnits = 0,
                isPaused = false,
                isClassCompleted = false,
                coveredConceptIds = mergedCovered,
                currentPageBitmap = null,
                isPageBitmapLoading = step.sourcePage1Based != null,
                interactionMode = ClassInteractionMode.NONE,
                studentInputText = "",
                isEvaluatingInteraction = false,
                checkpointEvaluation = null,
                studentQuestionReply = null,
                boardOverlay = null
            )
        }

        persistCurrentProgress(clamped, completed = false, coveredConceptIds = mergedCovered)
        loadPageBitmapForStep(plan.pdfId, step)
        startBoardRevealFrom(step, 0)
    }

    private fun persistCurrentProgress(
        stepIndex: Int,
        completed: Boolean,
        coveredConceptIds: Set<Long>
    ) {
        val st = _uiState.value
        val plan = st.activePlan ?: return
        progressStore.saveProgress(
            pdfId = plan.pdfId,
            topicId = plan.topicId,
            stepIndex = stepIndex,
            totalSteps = plan.steps.size,
            completed = completed,
            coveredConceptsCount = coveredConceptIds.size,
            totalConceptsCount = plan.totalConceptCount,
            activeTutorId = st.activeTutor.id
        )
        viewModelScope.launch {
            runCatching {
                dao.upsertGuidedClassProgress(
                    GuidedClassProgressEntity(
                        pdfId = plan.pdfId,
                        topicId = plan.topicId,
                        activeTutorId = st.activeTutor.id,
                        usedConceptMap = plan.usedConceptMap,
                        currentSectionIndex = stepIndex.coerceAtLeast(0),
                        totalSections = plan.steps.size.coerceAtLeast(1),
                        totalConceptCount = plan.totalConceptCount,
                        coveredConceptIdsJson = GuidedClassProgressStore.encodeLongSet(coveredConceptIds),
                        completedCheckpointsJson = GuidedClassProgressStore.encodeCheckpointMap(st.completedCheckpointsByStep),
                        completed = completed
                    )
                )
            }
        }
    }

    private fun buildLocalCoverageReport(
        expandedOrCurrentPlan: GuidedClassPlan,
        allPdfConcepts: List<ConceptEntity>,
        coveredIds: Set<Long>
    ): GuidedClassCoverageReport {
        val missing = GuidedClassGenerator.findMissingConceptsLocally(allPdfConcepts, coveredIds)
        val totalC = allPdfConcepts.size
        val masteredCount = allPdfConcepts.count { ConceptMasteryState.fromId(it.masteryState) == ConceptMasteryState.MASTERED }
        val weakCount = allPdfConcepts.count { ConceptMasteryState.fromId(it.masteryState) == ConceptMasteryState.WEAK }
        val seenCount = allPdfConcepts.count { ConceptMasteryState.fromId(it.masteryState) == ConceptMasteryState.SEEN }
        val unseenCount = allPdfConcepts.count { ConceptMasteryState.fromId(it.masteryState) == ConceptMasteryState.UNSEEN }

        val summaryLines = expandedOrCurrentPlan.steps
            .flatMap { step -> step.mustRemember.take(1) }
            .distinct()
            .take(8)
        val generalSummary = if (summaryLines.isNotEmpty()) {
            summaryLines.joinToString("\n• ", prefix = "• ")
        } else {
            "Se recorrieron ${expandedOrCurrentPlan.steps.size} secciones cubriendo las ${expandedOrCurrentPlan.totalPages} páginas de \"${expandedOrCurrentPlan.pdfTitle}\"."
        }

        return GuidedClassCoverageReport(
            totalConcepts = totalC,
            coveredInClassCount = coveredIds.size.coerceAtMost(totalC),
            masteredByUserCount = masteredCount,
            weakByUserCount = weakCount,
            seenByUserCount = seenCount,
            unseenByUserCount = unseenCount,
            generalTopicSummary = generalSummary,
            missingConceptNames = missing.map { "${it.conceptName} (pág. ${it.pagesCsv})" },
            usedConceptMap = expandedOrCurrentPlan.usedConceptMap
        )
    }

    private fun loadPageBitmapForStep(pdfId: Long, step: GuidedClassStep) {
        val page1 = step.sourcePage1Based ?: run {
            _uiState.update { it.copy(isPageBitmapLoading = false, currentPageBitmap = null) }
            return
        }
        pageRenderJob = viewModelScope.launch {
            val pdf = dao.getPdfById(pdfId)
            val bmp = if (pdf != null) {
                pdfVault.renderPdfPage(pdf.localFilePath, (page1 - 1).coerceAtLeast(0))
            } else null
            _uiState.update { it.copy(currentPageBitmap = bmp, isPageBitmapLoading = false) }
        }
    }

    private fun totalBoardUnitsFor(step: GuidedClassStep): Int {
        val conceptCount = if (step.conceptExplanations.isNotEmpty()) step.conceptExplanations.size else step.keyIdeas.size
        val extra = 2 + conceptCount + step.formulasOrRules.size +
            (if (step.diagramType != GuidedClassDiagramType.NONE || step.hasVisualInPdf) 1 else 0)
        return extra.coerceAtLeast(3)
    }

    private fun startBoardRevealFrom(step: GuidedClassStep, startUnit: Int) {
        val totalUnits = totalBoardUnitsFor(step)
        revealJob?.cancel()
        checkpointWaitJob?.cancel()
        revealJob = viewModelScope.launch {
            var current = startUnit.coerceAtLeast(1)
            _uiState.update { it.copy(revealedBoardUnits = current) }
            while (current < totalUnits) {
                delay(450L)
                current++
                _uiState.update { it.copy(revealedBoardUnits = current) }
            }
            // No saltar automáticamente a la pregunta por temporizador:
            // GuidedClassScreen abre la pregunta cuando la voz termina de leer TODA la explicación.
        }
    }

    private fun stopPlaybackAndAnimation() {
        revealJob?.cancel()
        pageRenderJob?.cancel()
        checkpointWaitJob?.cancel()
        sectionLoadJob?.cancel()
        prefetchJob?.cancel()
        mapWaitJob?.cancel()
        voiceInput.stopAll()
    }

    override fun onCleared() {
        super.onCleared()
        stopPlaybackAndAnimation()
        voiceInput.release()
    }

    companion object {
        fun provideFactory(
            context: Context,
            container: AppContainer,
            initialSelectedTopicIds: Set<Long>,
            initialTutor: AiPersonality = AiPersonality.STRICT_DRILL
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return GuidedClassViewModel(
                    applicationContext = context.applicationContext,
                    container = container,
                    initialSelectedTopicIds = initialSelectedTopicIds,
                    initialTutor = initialTutor
                ) as T
            }
        }
    }
}
