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
import com.example.data.local.GuidedClassProgressEntity
import com.example.data.local.PdfDocumentEntity
import com.example.data.pdf.ConceptMapProgress
import com.example.data.pdf.PdfContextRetriever
import com.example.data.pdf.PdfIndexingWorkScheduler
import com.example.model.AiPersonality
import com.example.model.PdfStatus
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
    val activeTutor: AiPersonality = AiPersonality.STRICT_DRILL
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
    private val tts = container.ttsManager
    private val network = container.networkMonitor
    private val progressStore = GuidedClassProgressStore(appContext)

    private val generator = GuidedClassGenerator(
        appContext = appContext,
        dao = dao,
        pdfVault = pdfVault,
        aiService = container.aiService,
        progressStore = progressStore,
        contextRetriever = container.contextRetriever
    )

    private val voiceInput = GuidedClassVoiceInput(
        context = appContext,
        transcribeWavAudio = generator::transcribeAudioWavWithGemini
    )

    private val _progressRefreshTick = MutableStateFlow(0L)
    private val _uiState = MutableStateFlow(GuidedClassUiState(activeTutor = initialTutor))
    val uiState: StateFlow<GuidedClassUiState> = _uiState.asStateFlow()

    val voiceState: StateFlow<GuidedClassVoiceState> = voiceInput.state
    val ttsActiveMessageId: StateFlow<String?> = tts.activeMessageId
    val isOnline: StateFlow<Boolean> = network.isOnline

    val availableTopics: StateFlow<List<GuidedClassTopicItem>> = combine(
        dao.observeTopics(),
        dao.observePdfsWithTopics(),
        dao.observeAllConcepts(),
        _progressRefreshTick
    ) { topics, pdfsWithTopics, allConcepts, _ ->
        val conceptsCountByPdf = allConcepts.groupingBy { it.pdfId }.eachCount()
        topics.mapNotNull { topic ->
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
        allowFallbackWithoutMap: Boolean = false
    ) {
        stopPlaybackAndAnimation()
        network.refresh()
        viewModelScope.launch {
            val pdf = dao.getPdfById(pdfId)
            if (pdf == null) {
                _uiState.update {
                    it.copy(
                        selectedTopic = topic,
                        showPdfPicker = false,
                        isLoading = false,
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

            _uiState.update {
                it.copy(
                    selectedTopic = topic,
                    showPdfPicker = false,
                    isLoading = true,
                    isSectionLoading = false,
                    loadingMessage = "${effectiveTutor.characterName} está organizando los conceptos de \"${pdf.title}\"...",
                    errorMessage = null,
                    errorPdf = null,
                    missingConceptMapPrompt = null,
                    generatingConceptMapPdfId = null,
                    activePlan = null,
                    isClassCompleted = false,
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
                allowRetrieverFallbackWithoutMap = allowFallbackWithoutMap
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

            ensureSectionLoadedAndEnter(initialStep, autoSpeak = true, forceRegenerate = forceRegenerate)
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

        viewModelScope.launch {
            val cached = generator.isSectionCachedForTutor(
                pdfId = plan.pdfId,
                sectionIndex = bp.sectionIndex,
                startPage = bp.startPage,
                endPage = bp.endPage,
                tutor = newTutor,
                fingerprint = plan.contentFingerprint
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
        tts.stop()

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

        // Local coverage update for the section just finished (no AI call)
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
                        boardSummaryNote = "Págs. $gapMin–$gapMax",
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

                // Completed all sections with verified local coverage
                val finalReport = buildLocalCoverageReport(expandedOrCurrentPlan = plan, allPdfConcepts = allPdfConcepts, coveredIds = updatedCovered)
                stopPlaybackAndAnimation()
                persistCurrentProgress(
                    stepIndex = plan.steps.lastIndex,
                    completed = true,
                    coveredConceptIds = updatedCovered
                )
                _progressRefreshTick.value++
                _uiState.update {
                    it.copy(
                        coveredConceptIds = updatedCovered,
                        isClassCompleted = true,
                        coverageReport = finalReport,
                        isPaused = false,
                        interactionMode = ClassInteractionMode.NONE,
                        boardOverlay = null
                    )
                }
            }
            return
        }

        _uiState.update { it.copy(coveredConceptIds = updatedCovered) }
        ensureSectionLoadedAndEnter(currentIdx + 1, autoSpeak = true)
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
            speakStepIfEnabled(step)
        } else {
            revealJob?.cancel()
            checkpointWaitJob?.cancel()
            tts.stop()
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
        speakStepIfEnabled(step, forceSpeakEvenIfMutedInUi = false)
    }

    fun toggleVoiceMutedInClass() {
        val nextMuted = !_uiState.value.voiceMutedInClass
        _uiState.update { it.copy(voiceMutedInClass = nextMuted) }
        if (nextMuted) {
            tts.stop()
        } else if (!_uiState.value.isPaused && _uiState.value.interactionMode == ClassInteractionMode.NONE) {
            _uiState.value.currentStep?.let { speakStepIfEnabled(it) }
        }
    }

    fun restartFromBeginning() {
        val plan = _uiState.value.activePlan ?: return
        _uiState.update {
            it.copy(
                isClassCompleted = false,
                coverageReport = null,
                coveredConceptIds = emptySet(),
                isPaused = false,
                interactionMode = ClassInteractionMode.NONE,
                checkpointEvaluation = null,
                studentQuestionReply = null,
                boardOverlay = null,
                completedCheckpointsByStep = emptyMap()
            )
        }
        persistCurrentProgress(0, completed = false, coveredConceptIds = emptySet())
        ensureSectionLoadedAndEnter(0, autoSpeak = true)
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
        tts.stop()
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
        speakTextIfEnabled(
            messageId = "guided_class_checkpoint_${step.index}_$chosenIdx",
            text = "Pregunta ${chosenIdx + 1} de ${list.size}: ${chosen.question}"
        )
    }

    fun openStudentQuestionPrompt(startVoiceImmediately: Boolean = false) {
        val st = _uiState.value
        if (st.currentStep == null) return
        revealJob?.cancel()
        checkpointWaitJob?.cancel()
        tts.stop()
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
        tts.stop()
        voiceInput.startLiveListening(isOnline = isOnline.value)
    }

    fun stopVoiceListening() {
        voiceInput.stopListeningAndFinalize()
    }

    fun repeatVoiceListening() {
        tts.stop()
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

        tts.stop()
        voiceInput.stopAll()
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
                    val checkpoints = step.effectiveCheckpoints()
                    val qIdx = st.activeCheckpointQuestionIndex.coerceIn(0, (checkpoints.size - 1).coerceAtLeast(0))
                    val qItem = checkpoints.getOrNull(qIdx)
                    val qText = qItem?.question ?: step.checkpointQuestion
                    val qHint = qItem?.expectedAnswerHint ?: step.expectedAnswerHint

                    val eval = generator.evaluateClassCheckpointAnswer(
                        pdfId = plan.pdfId,
                        topicName = plan.topicName,
                        pdfTitle = plan.pdfTitle,
                        step = step,
                        checkpointQuestion = qText,
                        expectedAnswerHint = qHint,
                        studentAnswer = clean,
                        tutor = currentTutor,
                        profanityIntensity = profanity,
                        isOnline = isOnline.value
                    )

                    val isCorrect = eval.verdict == ClassAnswerVerdict.CORRECT
                    // Update masteryState ONLY on real student answer
                    val targetMastery = when (eval.verdict) {
                        ClassAnswerVerdict.CORRECT -> ConceptMasteryState.MASTERED
                        ClassAnswerVerdict.PARTIAL -> ConceptMasteryState.SEEN
                        ClassAnswerVerdict.INCORRECT -> ConceptMasteryState.WEAK
                    }
                    runCatching {
                        val pdfConcepts = dao.getConceptsForPdfOnce(plan.pdfId)
                        val keyConceptHint = qItem?.conceptNames?.joinToString(" ").orEmpty().ifBlank { step.title }
                        val matchedIds = PdfContextRetriever.findMatchingConceptIds(
                            concepts = pdfConcepts,
                            keyConcept = keyConceptHint,
                            sourceHint = step.boardSummaryNote,
                            questionText = qText,
                            fallbackPage = step.sourcePage1Based
                        )
                        val nowMs = System.currentTimeMillis()
                        matchedIds.forEach { conceptId ->
                            dao.updateConceptMastery(conceptId, targetMastery.id, nowMs)
                        }
                    }

                    val existingDone = st.completedCheckpointsByStep[step.index].orEmpty()
                    val nextCompletedMap = if (isCorrect) {
                        st.completedCheckpointsByStep + (step.index to (existingDone + qIdx))
                    } else {
                        st.completedCheckpointsByStep
                    }

                    val rewardKey = "${step.index}_$qIdx"
                    var rewardNotice: String? = null
                    var nextRewarded = st.rewardedCheckpointSteps
                    if (isCorrect && rewardKey !in st.rewardedCheckpointSteps) {
                        val updatedBalance = runCatching { container.preferences.addFish(1) }.getOrNull()
                        if (updatedBalance != null && updatedBalance > 0) {
                            nextRewarded = st.rewardedCheckpointSteps + rewardKey
                            rewardNotice = "¡Bien contestado! +1 🐟 para Pingüinito (Total: $updatedBalance)"
                        }
                    }

                    val overlay = if (!isCorrect) {
                        ClassBoardOverlay(
                            isCorrection = true,
                            title = eval.boardCorrectionTitle.ifBlank { "Aclaración en el pizarrón" },
                            summaryText = eval.boardCorrectionSummary,
                            exampleText = eval.remedialExample,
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
                            completedCheckpointsByStep = nextCompletedMap,
                            rewardedCheckpointSteps = nextRewarded,
                            fishRewardNotice = rewardNotice ?: it.fishRewardNotice
                        )
                    }
                    persistCurrentProgress(step.index, completed = false, coveredConceptIds = _uiState.value.coveredConceptIds)

                    val spoken = buildString {
                        append(eval.spokenFeedback)
                        if (!isCorrect && eval.remedialExample.isNotBlank()) {
                            append(" Ejemplo del material: ").append(eval.remedialExample)
                        }
                    }
                    speakTextIfEnabled("guided_class_feedback_${step.index}_$qIdx", spoken)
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
                        isOnline = isOnline.value
                    )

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

                    speakTextIfEnabled("guided_class_student_reply", reply.answerText)
                }

                ClassInteractionMode.NONE -> {
                    _uiState.update { it.copy(isEvaluatingInteraction = false) }
                }
            }
        }
    }

    fun retryCheckpointAnswer() {
        tts.stop()
        voiceInput.stopAll()
        voiceInput.clearTranscript()
        _uiState.update {
            it.copy(
                studentInputText = "",
                checkpointEvaluation = null,
                boardOverlay = null
            )
        }
    }

    fun skipOrContinueAfterCheckpoint() {
        val st = _uiState.value
        val plan = st.activePlan ?: return
        val step = st.currentStep ?: return
        tts.stop()
        voiceInput.stopAll()
        voiceInput.clearTranscript()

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
        nextStep()
    }

    fun resumeClassAfterStudentQuestion() {
        val st = _uiState.value
        val step = st.currentStep ?: return
        tts.stop()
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

        sectionLoadJob?.cancel()

        if (!forceRegenerate && currentStep.isSectionLoaded && currentStep.loadedTutorId == tutor.id) {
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
        tts.stop()

        _uiState.update {
            it.copy(
                currentStepIndex = clamped,
                isSectionLoading = true,
                loadingMessage = "Prof. ${tutor.characterName} está preparando la sección ${clamped + 1}/${plan.steps.size} (Págs. ${bp.startPage}–${bp.endPage})...",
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

            val result = generator.loadOrGenerateSection(
                plan = plan,
                blueprint = bp,
                tutor = tutor,
                profanityIntensity = preferences.value.profanityIntensity,
                isOnline = isOnline.value,
                priority = GeminiRequestPriority.INTERACTIVE,
                previousConceptNames = prevConcepts,
                forceRegenerate = forceRegenerate
            )

            if (result.isSuccess) {
                val loadedStep = result.getOrThrow()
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
                if (existingStep.isSectionLoaded && existingStep.loadedTutorId == tutor.id) continue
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
                    forceRegenerate = false
                )
                if (res.isSuccess) {
                    val loaded = res.getOrThrow()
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
        tts.stop()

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
        if (autoSpeak) {
            speakStepIfEnabled(step)
        }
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
        revealJob = viewModelScope.launch {
            var current = startUnit.coerceAtLeast(1)
            _uiState.update { it.copy(revealedBoardUnits = current) }
            while (current < totalUnits) {
                delay(450L)
                current++
                _uiState.update { it.copy(revealedBoardUnits = current) }
            }
            scheduleCheckpointAfterStepRevealIfNeeded(step)
        }
    }

    private fun scheduleCheckpointAfterStepRevealIfNeeded(step: GuidedClassStep) {
        val checkpoints = step.effectiveCheckpoints()
        if (checkpoints.isEmpty()) return
        val st = _uiState.value
        if (step.index in st.completedCheckpointSteps || st.interactionMode != ClassInteractionMode.NONE) {
            return
        }
        checkpointWaitJob?.cancel()
        checkpointWaitJob = viewModelScope.launch {
            val stepSpeechId = "guided_class_step_${step.index}"
            var waitedMs = 0L
            while (isActive && ttsActiveMessageId.value == stepSpeechId && waitedMs < 45_000L) {
                delay(250L)
                waitedMs += 250L
            }
            delay(850L)
            val current = _uiState.value
            val pendingIdx = current.currentStepPendingCheckpointIndex
            if (!current.isPaused &&
                !current.isClassCompleted &&
                current.currentStepIndex == step.index &&
                current.interactionMode == ClassInteractionMode.NONE &&
                pendingIdx != null
            ) {
                openCheckpointQuestionForCurrentStep(questionIndex = pendingIdx)
            }
        }
    }

    private fun speakStepIfEnabled(step: GuidedClassStep, forceSpeakEvenIfMutedInUi: Boolean = false) {
        val spokenText = buildString {
            append(step.title).append(". ")
            if (step.sectionObjective.isNotBlank()) {
                append(step.sectionObjective).append(". ")
            }
            append(step.toshiroExplanation)
        }
        speakTextIfEnabled(
            messageId = "guided_class_step_${step.index}",
            text = spokenText,
            forceSpeakEvenIfMutedInUi = forceSpeakEvenIfMutedInUi
        )
    }

    private fun speakTextIfEnabled(
        messageId: String,
        text: String,
        forceSpeakEvenIfMutedInUi: Boolean = false
    ) {
        val p = preferences.value
        if (!p.ttsEnabled) return
        if (_uiState.value.voiceMutedInClass && !forceSpeakEvenIfMutedInUi) return
        container.penguinSoundManager.stop()
        val activeProfile = _uiState.value.activeTutor.toClassVoiceProfile()
        tts.speak(
            messageId = messageId,
            text = text,
            voiceProfile = activeProfile,
            userRate = p.ttsSpeechRate,
            tutorVoiceSettings = p.voiceSettingsFor(activeProfile)
        )
    }

    private fun stopPlaybackAndAnimation() {
        revealJob?.cancel()
        pageRenderJob?.cancel()
        checkpointWaitJob?.cancel()
        sectionLoadJob?.cancel()
        prefetchJob?.cancel()
        mapWaitJob?.cancel()
        voiceInput.stopAll()
        tts.stop()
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
