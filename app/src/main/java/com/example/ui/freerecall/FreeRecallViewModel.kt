package com.example.ui.freerecall

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.local.ErrorHistoryEntity
import com.example.data.local.StudyQuestionEntity
import com.example.data.local.StudySessionEntity
import com.example.model.PenguinReactionMood
import com.example.model.SmartReviewScheduler
import com.example.model.SpacedRepetitionPlanner
import com.example.model.StudyMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class FreeRecallViewModel(
    private val container: AppContainer,
    private val initialSelectedTopicIds: Set<Long>,
    private val onPenguinReact: (PenguinReactionMood, String) -> Unit
) : ViewModel() {

    private val dao = container.dao
    private val prefs = container.preferences
    private val engine = FreeRecallEngine(dao, container.aiService)

    private val _uiState = MutableStateFlow(FreeRecallUiState())
    val uiState: StateFlow<FreeRecallUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            container.networkMonitor.isOnline.collect { online ->
                _uiState.update { it.copy(isOnline = online) }
            }
        }
        viewModelScope.launch {
            prefs.preferencesFlow.collect { p ->
                _uiState.update { it.copy(personality = p.personality) }
            }
        }
        loadLibrary()
    }

    fun loadLibrary() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingLibrary = true) }
            val pdfs = withContext(Dispatchers.IO) { dao.getPdfsWithTopicsOnce() }
            val preferredPdf = pdfs.firstOrNull { pwt ->
                pwt.topics.any { it.id in initialSelectedTopicIds }
            } ?: pdfs.firstOrNull()

            if (preferredPdf != null) {
                val sections = engine.loadSectionOptionsForPdf(preferredPdf)
                val initialTopic = preferredPdf.topics.firstOrNull { it.id in initialSelectedTopicIds }
                    ?: preferredPdf.topics.firstOrNull()
                val endDefault = preferredPdf.pdf.pageCount.coerceIn(1, 5)
                _uiState.update {
                    it.copy(
                        isLoadingLibrary = false,
                        pdfs = pdfs,
                        selectedPdfId = preferredPdf.pdf.id,
                        availableTopicsForPdf = preferredPdf.topics,
                        selectedTopicId = initialTopic?.id,
                        availableSectionsForPdf = sections,
                        selectedSectionKey = sections.firstOrNull()?.key,
                        rangeStartPageText = "1",
                        rangeEndPageText = endDefault.toString(),
                        validationError = null
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        isLoadingLibrary = false,
                        pdfs = emptyList(),
                        selectedPdfId = null,
                        availableTopicsForPdf = emptyList(),
                        selectedTopicId = null,
                        availableSectionsForPdf = emptyList(),
                        selectedSectionKey = null,
                        validationError = null
                    )
                }
            }
        }
    }

    fun selectPdf(pdfId: Long) {
        val target = _uiState.value.pdfs.firstOrNull { it.pdf.id == pdfId } ?: return
        viewModelScope.launch {
            val sections = engine.loadSectionOptionsForPdf(target)
            val initialTopic = target.topics.firstOrNull { it.id in initialSelectedTopicIds }
                ?: target.topics.firstOrNull()
            val endDefault = target.pdf.pageCount.coerceIn(1, 5)
            _uiState.update {
                it.copy(
                    selectedPdfId = pdfId,
                    availableTopicsForPdf = target.topics,
                    selectedTopicId = initialTopic?.id,
                    availableSectionsForPdf = sections,
                    selectedSectionKey = sections.firstOrNull()?.key,
                    rangeStartPageText = "1",
                    rangeEndPageText = endDefault.toString(),
                    validationError = null
                )
            }
        }
    }

    fun selectMode(mode: FreeRecallSelectionMode) {
        _uiState.update { it.copy(selectionMode = mode, validationError = null) }
    }

    fun selectTopic(topicId: Long) {
        _uiState.update { it.copy(selectedTopicId = topicId, validationError = null) }
    }

    fun selectSection(sectionKey: String?) {
        _uiState.update { it.copy(selectedSectionKey = sectionKey, validationError = null) }
    }

    fun updateRangeStart(text: String) {
        val filtered = text.filter { it.isDigit() }.take(4)
        _uiState.update { it.copy(rangeStartPageText = filtered, validationError = null) }
    }

    fun updateRangeEnd(text: String) {
        val filtered = text.filter { it.isDigit() }.take(4)
        _uiState.update { it.copy(rangeEndPageText = filtered, validationError = null) }
    }

    fun startWritingFromMemory() {
        val st = _uiState.value
        val pdfWithTopics = st.selectedPdf ?: run {
            _uiState.update { it.copy(validationError = "Selecciona un documento de la Biblioteca.") }
            return
        }
        val startP = st.rangeStartPageText.toIntOrNull() ?: 0
        val endP = st.rangeEndPageText.toIntOrNull() ?: 0
        val section = st.availableSectionsForPdf.firstOrNull { it.key == st.selectedSectionKey }

        viewModelScope.launch {
            val result = engine.buildFragment(
                pdfWithTopics = pdfWithTopics,
                selectionMode = st.selectionMode,
                selectedTopicId = st.selectedTopicId,
                selectedSection = section,
                startPageInput = startP,
                endPageInput = endP
            )
            result.onSuccess { fragment ->
                _uiState.update {
                    it.copy(
                        phase = FreeRecallPhase.WRITE_MEMORY,
                        activeFragment = fragment,
                        userMemoryText = "",
                        compareError = null,
                        comparisonResult = null,
                        followUpIndex = 0,
                        followUpAnswerText = "",
                        followUpCurrentResult = null,
                        followUpResults = emptyList(),
                        savedToStats = false,
                        savedErrorsCount = 0,
                        savedSpacedConceptsCount = 0,
                        savedFishBalance = null,
                        saveAttemptId = UUID.randomUUID().toString(),
                        validationError = null
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(validationError = err.message ?: "No se pudo preparar el fragmento.")
                }
            }
        }
    }

    fun updateUserMemoryText(text: String) {
        _uiState.update { it.copy(userMemoryText = text, compareError = null) }
    }

    fun compareMemoryText() {
        val st = _uiState.value
        val fragment = st.activeFragment ?: return
        if (st.isComparing) return
        val memoryText = st.userMemoryText
        if (memoryText.trim().length < 10) {
            _uiState.update {
                it.copy(compareError = "Escribe al menos una frase sobre lo que recuerdas antes de comparar.")
            }
            return
        }

        if (com.example.model.TutorCrisisSafety.detectSelfHarmOrSuicide(memoryText)) {
            _uiState.update {
                it.copy(
                    isComparing = false,
                    compareStatusText = "",
                    userMemoryText = "",
                    compareError = com.example.model.TutorCrisisSafety.CRISIS_RESPONSE_MESSAGE
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isComparing = true,
                    compareError = null,
                    compareStatusText = "Comparando solo con ${fragment.documentTitle} (${fragment.pageRangeLabel})..."
                )
            }
            val currentPrefs = prefs.preferencesFlow.first()
            val result = engine.compareWithGemini(
                fragment = fragment,
                userMemoryText = memoryText,
                personality = currentPrefs.personality,
                profanityIntensity = currentPrefs.profanityIntensity
            )

            result.onSuccess { comparison ->
                _uiState.update {
                    it.copy(
                        isComparing = false,
                        compareStatusText = "",
                        compareError = null,
                        comparisonResult = comparison,
                        phase = FreeRecallPhase.RESULTS,
                        followUpIndex = 0,
                        followUpAnswerText = "",
                        followUpCurrentResult = null,
                        followUpResults = emptyList()
                    )
                }
                persistComparisonResult(fragment, memoryText, comparison, st.saveAttemptId, currentPrefs.personality.id)
            }.onFailure { err ->
                // STRICT RULE: preserve userMemoryText intact and show friendly error with "Reintentar"
                _uiState.update {
                    it.copy(
                        isComparing = false,
                        compareStatusText = "",
                        userMemoryText = memoryText,
                        compareError = err.message
                            ?: "No se pudo conectar con Gemini. Conservamos tu texto; pulsa Reintentar."
                    )
                }
            }
        }
    }

    private suspend fun persistComparisonResult(
        fragment: FreeRecallFragment,
        userMemoryText: String,
        comparison: FreeRecallComparisonResult,
        attemptId: String,
        personalityId: String
    ) {
        if (_uiState.value.savedToStats) return
        val now = System.currentTimeMillis()
        val isPassing = comparison.gradeOutOf10 >= 7
        val fishEarned = comparison.fishEarned

        withContext(Dispatchers.IO) {
            val resolvedTopicId = fragment.topicId
                ?: dao.getTopicIdsForPdf(fragment.pdfId).firstOrNull()
                ?: dao.getAllTopicsOnce().firstOrNull()?.id

            val resolvedTopicName = fragment.topicName.ifBlank { fragment.documentTitle }
            val failedSummary = if (isPassing) "" else resolvedTopicName

            // 1. Statistics: StudySessionEntity + Topic attempt counters
            dao.insertSession(
                StudySessionEntity(
                    mode = StudyMode.ACTIVE_STUDY.id,
                    topicNamesSummary = "$resolvedTopicName (${fragment.pageRangeLabel})",
                    totalQuestions = comparison.totalEvaluatedPoints,
                    correctCount = comparison.correctPoints.size,
                    scorePercent = (comparison.gradeOutOf10 * 10).coerceIn(10, 100),
                    failedTopicsSummary = failedSummary,
                    completedAt = now
                )
            )
            if (resolvedTopicId != null) {
                dao.recordTopicAttempt(
                    topicId = resolvedTopicId,
                    errorDelta = if (isPassing) 0 else 1
                )
            }

            // 2. Document-level statistics + Spaced Repetition for missed/follow-up items
            var errorsSaved = 0
            val issueItems = comparison.errorPoints + comparison.forgottenPoints
            val effectiveIssues = issueItems.ifEmpty {
                if (!isPassing) comparison.incompletePoints else emptyList()
            }

            if (resolvedTopicId != null) {
                for (pt in effectiveIssues) {
                    val savedQuestionId = dao.insertQuestion(
                        StudyQuestionEntity(
                            topicId = resolvedTopicId,
                            pdfId = fragment.pdfId,
                            chunkId = null,
                            questionText = "Recuerdo activo (${pt.citationLabel}): ${pt.text}",
                            questionType = "OPEN",
                            optionsJson = "[]",
                            correctAnswer = pt.quote.ifBlank { pt.text },
                            keyConcept = resolvedTopicName.take(60),
                            sourceHint = pt.citationLabel,
                            explanation = pt.text,
                            sourcePage = pt.page,
                            sourceExcerpt = pt.quote,
                            sourceDocumentTitle = pt.documentTitle,
                            attemptCount = 1,
                            errorCount = 1,
                            intervalHours = 24,
                            nextReviewAt = now + SmartReviewScheduler.DAY_MS,
                            lastResult = "WRONG"
                        )
                    )

                    dao.insertErrorHistory(
                        ErrorHistoryEntity(
                            topicId = resolvedTopicId,
                            topicName = resolvedTopicName,
                            pdfId = fragment.pdfId,
                            questionId = savedQuestionId,
                            questionText = "Recuerdo activo • ${pt.citationLabel}",
                            userAnswer = userMemoryText.trim().take(350),
                            whatIsWrong = pt.text,
                            whyIsWrong = pt.quote.ifBlank { "Punto omitido o incorrecto según ${pt.citationLabel}." },
                            howToFix = pt.quote.ifBlank { pt.text },
                            followUpQuestion = comparison.followUpQuestions
                                .firstOrNull { it.sourcePage == pt.page }?.questionText
                                ?: "Repasa ${pt.citationLabel} y vuelve a escribirlo de memoria.",
                            personalityUsed = personalityId,
                            resolved = false,
                            timestamp = now
                        )
                    )
                    errorsSaved++
                }

                // If passing with zero issues, still record 1 correct document-level attempt
                if (effectiveIssues.isEmpty()) {
                    dao.insertQuestion(
                        StudyQuestionEntity(
                            topicId = resolvedTopicId,
                            pdfId = fragment.pdfId,
                            chunkId = null,
                            questionText = "Recuerdo activo (${fragment.documentTitle} • ${fragment.pageRangeLabel})",
                            questionType = "OPEN",
                            optionsJson = "[]",
                            correctAnswer = comparison.summaryFeedback,
                            keyConcept = resolvedTopicName.take(60),
                            sourceHint = "${fragment.documentTitle} • ${fragment.pageRangeLabel}",
                            explanation = comparison.summaryFeedback,
                            sourcePage = fragment.startPage,
                            sourceExcerpt = comparison.correctPoints.firstOrNull()?.quote.orEmpty(),
                            sourceDocumentTitle = fragment.documentTitle,
                            attemptCount = 1,
                            errorCount = 0,
                            intervalHours = 72,
                            nextReviewAt = now + (3 * SmartReviewScheduler.DAY_MS),
                            lastResult = "CORRECT"
                        )
                    )
                }
            }

            // 3. Existing spaced repetition (concept_map via SmartReviewScheduler)
            val concepts = dao.getConceptsForPdfOnce(fragment.pdfId)
                .filter { it.id in fragment.matchedConceptIds }
            var spacedUpdated = 0
            for (concept in concepts) {
                val schedule = SmartReviewScheduler.computeNextSchedule(
                    currentIntervalDays = concept.intervalDays,
                    isCorrect = isPassing,
                    nowMillis = now
                )
                dao.updateConceptSpacedReview(
                    conceptId = concept.id,
                    masteryState = schedule.nextMasteryState.id,
                    intervalDays = schedule.nextIntervalDays,
                    nextReviewAt = schedule.nextReviewAtMillis,
                    reviewedAt = now
                )
                spacedUpdated++
            }

            // 4. Fish reward (7..10 = 5 fish, <7 = 1 fish) + daily streak
            val todayKey = SpacedRepetitionPlanner.todayDateKey(now)
            val yesterdayKey = SpacedRepetitionPlanner.todayDateKey(now - SmartReviewScheduler.DAY_MS)
            prefs.markPlanDayCompleted(todayKey)
            prefs.recordDailyStudyStreak(todayKey, yesterdayKey)
            val (_, newBalance) = prefs.awardLessonCompletionFish(attemptId.ifBlank { UUID.randomUUID().toString() }, fishEarned)

            withContext(Dispatchers.Main) {
                _uiState.update {
                    it.copy(
                        savedToStats = true,
                        savedErrorsCount = errorsSaved,
                        savedSpacedConceptsCount = spacedUpdated,
                        savedFishBalance = newBalance
                    )
                }
                val mood = if (isPassing) PenguinReactionMood.CELEBRATING else PenguinReactionMood.SAD_GENTLE
                val msg = if (isPassing) {
                    "¡Gran recuerdo activo (${comparison.gradeOutOf10}/10)! +5 pescados 🐟"
                } else {
                    "Recuerdo activo (${comparison.gradeOutOf10}/10): +1 pescado. Reforcemos los fallos en tu repaso."
                }
                onPenguinReact(mood, msg)
            }
        }
    }

    fun continueAfterResults() {
        val comparison = _uiState.value.comparisonResult ?: return
        if (comparison.questionsToAsk.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    phase = FreeRecallPhase.FOLLOW_UP_QUESTIONS,
                    followUpIndex = 0,
                    followUpAnswerText = "",
                    followUpCurrentResult = null
                )
            }
        } else {
            _uiState.update { it.copy(phase = FreeRecallPhase.COMPLETED) }
        }
    }

    fun updateFollowUpAnswer(text: String) {
        _uiState.update { it.copy(followUpAnswerText = text) }
    }

    fun submitFollowUpAnswer() {
        val st = _uiState.value
        val q = st.activeFollowUpQuestion ?: return
        if (st.followUpAnswerText.trim().isBlank()) return
        val result = engine.evaluateFollowUpLocally(q, st.followUpAnswerText)
        _uiState.update { it.copy(followUpCurrentResult = result) }
    }

    fun overrideFollowUpResult(isCorrect: Boolean) {
        val st = _uiState.value
        val current = st.followUpCurrentResult ?: return
        val updated = current.copy(
            isCorrect = isCorrect,
            verdict = if (isCorrect) FreeRecallFollowUpVerdict.CORRECT else FreeRecallFollowUpVerdict.INCORRECT,
            feedback = if (isCorrect) {
                "Marcado como recordado. ¡Bien hecho!"
            } else {
                "Marcado para seguir reforzando en tu repaso."
            }
        )
        _uiState.update { it.copy(followUpCurrentResult = updated) }
    }

    fun nextFollowUpQuestion() {
        val st = _uiState.value
        val current = st.followUpCurrentResult ?: return
        val newResults = st.followUpResults + current
        if (st.hasMoreFollowUpQuestions) {
            _uiState.update {
                it.copy(
                    followUpResults = newResults,
                    followUpIndex = it.followUpIndex + 1,
                    followUpAnswerText = "",
                    followUpCurrentResult = null
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    followUpResults = newResults,
                    followUpAnswerText = "",
                    followUpCurrentResult = null,
                    phase = FreeRecallPhase.COMPLETED
                )
            }
        }
    }

    fun backToSelectFragment() {
        _uiState.update {
            it.copy(
                phase = FreeRecallPhase.SELECT_FRAGMENT,
                compareError = null,
                isComparing = false
            )
        }
    }

    fun startAnotherRecall() {
        _uiState.update {
            it.copy(
                phase = FreeRecallPhase.SELECT_FRAGMENT,
                activeFragment = null,
                userMemoryText = "",
                isComparing = false,
                compareStatusText = "",
                compareError = null,
                comparisonResult = null,
                followUpIndex = 0,
                followUpAnswerText = "",
                followUpCurrentResult = null,
                followUpResults = emptyList(),
                savedToStats = false,
                savedErrorsCount = 0,
                savedSpacedConceptsCount = 0,
                savedFishBalance = null,
                validationError = null
            )
        }
    }
}
