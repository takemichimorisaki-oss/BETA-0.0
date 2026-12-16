package com.example.ui.guidedclass

import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.local.ConceptMasteryState
import com.example.data.local.PdfDocumentEntity
import com.example.data.pdf.PdfContextRetriever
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
    val loadingMessage: String = "",
    val errorMessage: String? = null,
    val errorPdf: PdfDocumentEntity? = null,
    val activePlan: GuidedClassPlan? = null,
    val currentStepIndex: Int = 0,
    val revealedBoardUnits: Int = 0,
    val isPaused: Boolean = false,
    val isClassCompleted: Boolean = false,
    val currentPageBitmap: Bitmap? = null,
    val isPageBitmapLoading: Boolean = false,
    val voiceMutedInClass: Boolean = false,
    val interactionMode: ClassInteractionMode = ClassInteractionMode.NONE,
    val studentInputText: String = "",
    val isEvaluatingInteraction: Boolean = false,
    val checkpointEvaluation: GuidedClassAnswerEvaluation? = null,
    val studentQuestionReply: GuidedClassStudentQuestionReply? = null,
    val boardOverlay: ClassBoardOverlay? = null,
    val completedCheckpointSteps: Set<Int> = emptySet(),
    val rewardedCheckpointSteps: Set<Int> = emptySet(),
    val fishRewardNotice: String? = null,
    val activeTutor: AiPersonality = AiPersonality.STRICT_DRILL
) {
    val currentStep: GuidedClassStep?
        get() = activePlan?.steps?.getOrNull(currentStepIndex)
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
        _progressRefreshTick
    ) { topics, pdfsWithTopics, _ ->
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
                        savedProgress = saved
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
    private var autoEntryConsumed = false

    init {
        viewModelScope.launch {
            availableTopics.collect { topicItems ->
                if (!autoEntryConsumed && topicItems.isNotEmpty() && _uiState.value.activePlan == null && !_uiState.value.isLoading) {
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
                    isClassCompleted = false,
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
                isClassCompleted = false,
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

    fun switchClassTutor(newTutor: AiPersonality) {
        val st = _uiState.value
        if (st.activeTutor == newTutor) return
        val wasSpeakingLecture = ttsActiveMessageId.value?.startsWith("guided_class_step_") == true
        tts.stop()
        _uiState.update {
            it.copy(
                activeTutor = newTutor,
                activePlan = it.activePlan?.copy(instructor = newTutor)
            )
        }
        val step = st.currentStep
        if (step != null &&
            !st.isClassCompleted &&
            st.interactionMode == ClassInteractionMode.NONE &&
            !st.isPaused &&
            wasSpeakingLecture
        ) {
            speakStepIfEnabled(step)
        }
    }

    fun startClassForPdf(
        topic: GuidedClassTopicItem,
        pdfId: Long,
        resumeSaved: Boolean = true,
        forceRegenerate: Boolean = false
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
                        errorMessage = "No se encontró el archivo PDF seleccionado."
                    )
                }
                return@launch
            }

            val currentTutor = _uiState.value.activeTutor
            _uiState.update {
                it.copy(
                    selectedTopic = topic,
                    showPdfPicker = false,
                    isLoading = true,
                    loadingMessage = "${currentTutor.characterName} está preparando el pizarrón con \"${pdf.title}\"...",
                    errorMessage = null,
                    errorPdf = null,
                    activePlan = null,
                    isClassCompleted = false,
                    interactionMode = ClassInteractionMode.NONE,
                    checkpointEvaluation = null,
                    studentQuestionReply = null,
                    boardOverlay = null
                )
            }

            val prefs = preferences.value
            val result = generator.generateOrLoadClassPlan(
                topicId = topic.topicId,
                topicName = topic.name,
                pdf = pdf,
                tutor = currentTutor,
                profanityIntensity = prefs.profanityIntensity,
                isOnline = isOnline.value,
                forceRegenerate = forceRegenerate
            )

            if (result.isFailure) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = result.exceptionOrNull()?.message
                            ?: "No se pudo iniciar la clase con este PDF.",
                        errorPdf = pdf
                    )
                }
                return@launch
            }

            val plan = result.getOrThrow()
            val saved = if (resumeSaved) progressStore.getProgress(pdf.id) else null
            val initialStep = if (saved != null && !saved.completed) {
                saved.lastStepIndex.coerceIn(0, (plan.steps.size - 1).coerceAtLeast(0))
            } else {
                0
            }

            _uiState.update {
                it.copy(
                    selectedTopic = topic,
                    showPdfPicker = false,
                    isLoading = false,
                    errorMessage = null,
                    errorPdf = null,
                    activePlan = plan,
                    currentStepIndex = initialStep,
                    revealedBoardUnits = 0,
                    isPaused = false,
                    isClassCompleted = false,
                    interactionMode = ClassInteractionMode.NONE,
                    completedCheckpointSteps = emptySet(),
                    rewardedCheckpointSteps = emptySet(),
                    fishRewardNotice = null
                )
            }
            enterStep(initialStep, autoSpeak = true)
        }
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
        if (step != null &&
            step.checkpointQuestion.isNotBlank() &&
            step.index !in st.completedCheckpointSteps &&
            st.interactionMode == ClassInteractionMode.NONE
        ) {
            openCheckpointQuestionForCurrentStep()
            return
        }
        val currentIdx = st.currentStepIndex
        if (currentIdx >= plan.steps.lastIndex) {
            stopPlaybackAndAnimation()
            progressStore.saveProgress(
                pdfId = plan.pdfId,
                topicId = plan.topicId,
                stepIndex = plan.steps.lastIndex,
                totalSteps = plan.steps.size,
                completed = true
            )
            _progressRefreshTick.value++
            _uiState.update {
                it.copy(
                    isClassCompleted = true,
                    isPaused = false,
                    interactionMode = ClassInteractionMode.NONE,
                    boardOverlay = null
                )
            }
            return
        }
        enterStep(currentIdx + 1, autoSpeak = true)
    }

    fun previousStep() {
        val currentIdx = _uiState.value.currentStepIndex
        if (currentIdx <= 0) return
        enterStep(currentIdx - 1, autoSpeak = true)
    }

    fun togglePauseResume() {
        val st = _uiState.value
        val step = st.currentStep ?: return
        if (st.interactionMode != ClassInteractionMode.NONE) {
            return
        }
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
                isPaused = false,
                interactionMode = ClassInteractionMode.NONE,
                checkpointEvaluation = null,
                studentQuestionReply = null,
                boardOverlay = null,
                completedCheckpointSteps = emptySet()
            )
        }
        enterStep(0, autoSpeak = true)
        progressStore.saveProgress(
            pdfId = plan.pdfId,
            topicId = plan.topicId,
            stepIndex = 0,
            totalSteps = plan.steps.size,
            completed = false
        )
    }

    fun openCheckpointQuestionForCurrentStep() {
        val st = _uiState.value
        val step = st.currentStep ?: return
        if (step.checkpointQuestion.isBlank()) return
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
                studentInputText = "",
                isEvaluatingInteraction = false,
                checkpointEvaluation = null,
                studentQuestionReply = null,
                boardOverlay = null
            )
        }
        speakTextIfEnabled(
            messageId = "guided_class_checkpoint_${step.index}",
            text = "Pregunta para comprobar esta parte: ${step.checkpointQuestion}"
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
                    val eval = generator.evaluateClassCheckpointAnswer(
                        pdfId = plan.pdfId,
                        topicName = plan.topicName,
                        pdfTitle = plan.pdfTitle,
                        step = step,
                        studentAnswer = clean,
                        tutor = currentTutor,
                        profanityIntensity = profanity,
                        isOnline = isOnline.value
                    )

                    val isCorrect = eval.verdict == ClassAnswerVerdict.CORRECT
                    val targetMastery = when (eval.verdict) {
                        ClassAnswerVerdict.CORRECT -> ConceptMasteryState.MASTERED
                        ClassAnswerVerdict.PARTIAL -> ConceptMasteryState.SEEN
                        ClassAnswerVerdict.INCORRECT -> ConceptMasteryState.WEAK
                    }
                    runCatching {
                        val pdfConcepts = dao.getConceptsForPdfOnce(plan.pdfId)
                        val matchedIds = PdfContextRetriever.findMatchingConceptIds(
                            concepts = pdfConcepts,
                            keyConcept = step.title,
                            sourceHint = step.boardSummaryNote,
                            questionText = step.checkpointQuestion,
                            fallbackPage = step.sourcePage1Based
                        )
                        val nowMs = System.currentTimeMillis()
                        matchedIds.forEach { conceptId ->
                            dao.updateConceptMastery(conceptId, targetMastery.id, nowMs)
                        }
                    }

                    var rewardNotice: String? = null
                    val nextCompleted = if (isCorrect) st.completedCheckpointSteps + step.index else st.completedCheckpointSteps
                    var nextRewarded = st.rewardedCheckpointSteps

                    if (isCorrect && step.index !in st.rewardedCheckpointSteps) {
                        val updatedBalance = runCatching { container.preferences.addFish(1) }.getOrNull()
                        if (updatedBalance != null && updatedBalance > 0) {
                            nextRewarded = st.rewardedCheckpointSteps + step.index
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
                            completedCheckpointSteps = nextCompleted,
                            rewardedCheckpointSteps = nextRewarded,
                            fishRewardNotice = rewardNotice ?: it.fishRewardNotice
                        )
                    }

                    val spoken = buildString {
                        append(eval.spokenFeedback)
                        if (!isCorrect && eval.remedialExample.isNotBlank()) {
                            append(" Ejemplo del material: ").append(eval.remedialExample)
                        }
                    }
                    speakTextIfEnabled("guided_class_feedback_${step.index}", spoken)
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

        val updatedCompleted = st.completedCheckpointSteps + step.index
        _uiState.update {
            it.copy(
                interactionMode = ClassInteractionMode.NONE,
                isPaused = false,
                studentInputText = "",
                checkpointEvaluation = null,
                boardOverlay = null,
                completedCheckpointSteps = updatedCompleted
            )
        }
        if (st.currentStepIndex >= plan.steps.lastIndex) {
            nextStep()
        } else {
            enterStep(st.currentStepIndex + 1, autoSpeak = true)
        }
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

    fun clearFishRewardNotice() {
        _uiState.update { it.copy(fishRewardNotice = null) }
    }

    fun onExitClass() {
        val plan = _uiState.value.activePlan
        if (plan != null) {
            progressStore.saveProgress(
                pdfId = plan.pdfId,
                topicId = plan.topicId,
                stepIndex = _uiState.value.currentStepIndex,
                totalSteps = plan.steps.size,
                completed = _uiState.value.isClassCompleted
            )
            _progressRefreshTick.value++
        }
        stopPlaybackAndAnimation()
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

        progressStore.saveProgress(
            pdfId = plan.pdfId,
            topicId = plan.topicId,
            stepIndex = clamped,
            totalSteps = plan.steps.size,
            completed = false
        )
        _progressRefreshTick.value++

        _uiState.update {
            it.copy(
                currentStepIndex = clamped,
                revealedBoardUnits = 0,
                isPaused = false,
                isClassCompleted = false,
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

        loadPageBitmapForStep(plan.pdfId, step)
        startBoardRevealFrom(step, 0)
        if (autoSpeak) {
            speakStepIfEnabled(step)
        }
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

    private fun totalBoardUnitsFor(step: GuidedClassStep): Int =
        2 + step.keyIdeas.size + step.formulasOrRules.size +
            if (step.diagramType != GuidedClassDiagramType.NONE || step.hasVisualInPdf) 1 else 0

    private fun startBoardRevealFrom(step: GuidedClassStep, startUnit: Int) {
        val totalUnits = totalBoardUnitsFor(step)
        revealJob?.cancel()
        revealJob = viewModelScope.launch {
            var current = startUnit.coerceAtLeast(1)
            _uiState.update { it.copy(revealedBoardUnits = current) }
            while (current < totalUnits) {
                delay(650L)
                current++
                _uiState.update { it.copy(revealedBoardUnits = current) }
            }
            scheduleCheckpointAfterStepRevealIfNeeded(step)
        }
    }

    private fun scheduleCheckpointAfterStepRevealIfNeeded(step: GuidedClassStep) {
        if (step.checkpointQuestion.isBlank()) return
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
            if (!current.isPaused &&
                !current.isClassCompleted &&
                current.currentStepIndex == step.index &&
                current.interactionMode == ClassInteractionMode.NONE &&
                step.index !in current.completedCheckpointSteps
            ) {
                openCheckpointQuestionForCurrentStep()
            }
        }
    }

    private fun speakStepIfEnabled(step: GuidedClassStep, forceSpeakEvenIfMutedInUi: Boolean = false) {
        val spokenText = buildString {
            append(step.title).append(". ")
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
        tts.speak(
            messageId = messageId,
            text = text,
            voiceProfile = _uiState.value.activeTutor.toClassVoiceProfile(),
            userRate = p.ttsSpeechRate,
            isOnline = isOnline.value
        )
    }

    private fun stopPlaybackAndAnimation() {
        revealJob?.cancel()
        pageRenderJob?.cancel()
        checkpointWaitJob?.cancel()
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
