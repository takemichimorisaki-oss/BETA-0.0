package com.example.ui.guidedclass

import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.local.PdfDocumentEntity
import com.example.model.PdfStatus
import com.example.model.TtsVoiceProfile
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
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
    val voiceMutedInClass: Boolean = false
) {
    val currentStep: GuidedClassStep?
        get() = activePlan?.steps?.getOrNull(currentStepIndex)
}

class GuidedClassViewModel(
    applicationContext: Context,
    private val container: AppContainer,
    initialSelectedTopicIds: Set<Long>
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
        progressStore = progressStore
    )

    private val _progressRefreshTick = MutableStateFlow(0L)
    private val _uiState = MutableStateFlow(GuidedClassUiState())
    val uiState: StateFlow<GuidedClassUiState> = _uiState.asStateFlow()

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
                    isClassCompleted = false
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
                isClassCompleted = false
            )
        }
    }

    fun backToTopicList() {
        stopPlaybackAndAnimation()
        _uiState.update {
            GuidedClassUiState(
                voiceMutedInClass = it.voiceMutedInClass
            )
        }
        _progressRefreshTick.value++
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

            _uiState.update {
                it.copy(
                    selectedTopic = topic,
                    showPdfPicker = false,
                    isLoading = true,
                    loadingMessage = "Toshiro está preparando el pizarrón con \"${pdf.title}\"...",
                    errorMessage = null,
                    errorPdf = null,
                    activePlan = null,
                    isClassCompleted = false
                )
            }

            val prefs = preferences.value
            val result = generator.generateOrLoadClassPlan(
                topicId = topic.topicId,
                topicName = topic.name,
                pdf = pdf,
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
                    isClassCompleted = false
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
        val plan = _uiState.value.activePlan ?: return
        val currentIdx = _uiState.value.currentStepIndex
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
            _uiState.update { it.copy(isClassCompleted = true, isPaused = false) }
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
        if (st.isPaused) {
            _uiState.update { it.copy(isPaused = false) }
            startBoardRevealFrom(step, st.revealedBoardUnits)
            speakStepIfEnabled(step)
        } else {
            revealJob?.cancel()
            tts.stop()
            _uiState.update { it.copy(isPaused = true) }
        }
    }

    fun repeatCurrentExplanation() {
        val st = _uiState.value
        val step = st.currentStep ?: return
        _uiState.update { it.copy(isPaused = false, revealedBoardUnits = 0) }
        startBoardRevealFrom(step, 0)
        speakStepIfEnabled(step, forceSpeakEvenIfMutedInUi = false)
    }

    fun toggleVoiceMutedInClass() {
        val nextMuted = !_uiState.value.voiceMutedInClass
        _uiState.update { it.copy(voiceMutedInClass = nextMuted) }
        if (nextMuted) {
            tts.stop()
        } else if (!_uiState.value.isPaused) {
            _uiState.value.currentStep?.let { speakStepIfEnabled(it) }
        }
    }

    fun restartFromBeginning() {
        val plan = _uiState.value.activePlan ?: return
        _uiState.update { it.copy(isClassCompleted = false, isPaused = false) }
        enterStep(0, autoSpeak = true)
        progressStore.saveProgress(
            pdfId = plan.pdfId,
            topicId = plan.topicId,
            stepIndex = 0,
            totalSteps = plan.steps.size,
            completed = false
        )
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
                isPageBitmapLoading = step.sourcePage1Based != null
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

    private fun startBoardRevealFrom(step: GuidedClassStep, startUnit: Int) {
        val totalUnits = 2 + step.keyIdeas.size + step.formulasOrRules.size +
            if (step.diagramType != GuidedClassDiagramType.NONE || step.hasVisualInPdf) 1 else 0
        revealJob?.cancel()
        revealJob = viewModelScope.launch {
            var current = startUnit.coerceAtLeast(1)
            _uiState.update { it.copy(revealedBoardUnits = current) }
            while (current < totalUnits) {
                delay(650L)
                current++
                _uiState.update { it.copy(revealedBoardUnits = current) }
            }
        }
    }

    private fun speakStepIfEnabled(step: GuidedClassStep, forceSpeakEvenIfMutedInUi: Boolean = false) {
        val p = preferences.value
        if (!p.ttsEnabled) return
        if (_uiState.value.voiceMutedInClass && !forceSpeakEvenIfMutedInUi) return
        container.penguinSoundManager.stop()
        val spokenText = buildString {
            append(step.title).append(". ")
            append(step.toshiroExplanation)
        }
        tts.speak(
            messageId = "guided_class_step_${step.index}",
            text = spokenText,
            voiceProfile = TtsVoiceProfile.STRICT_TUTOR,
            userRate = p.ttsSpeechRate,
            isOnline = isOnline.value
        )
    }

    private fun stopPlaybackAndAnimation() {
        revealJob?.cancel()
        pageRenderJob?.cancel()
        tts.stop()
    }

    override fun onCleared() {
        super.onCleared()
        stopPlaybackAndAnimation()
    }

    companion object {
        fun provideFactory(
            context: Context,
            container: AppContainer,
            initialSelectedTopicIds: Set<Long>
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return GuidedClassViewModel(context.applicationContext, container, initialSelectedTopicIds) as T
            }
        }
    }
}
