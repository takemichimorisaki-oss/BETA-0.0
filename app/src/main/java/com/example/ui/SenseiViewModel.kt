package com.example.ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.ai.LiveOralExamUiState
import com.example.data.backup.BackupExportSummary
import com.example.data.local.ErrorHistoryEntity
import com.example.data.local.PdfChunkEntity
import com.example.data.local.PdfDocumentEntity
import com.example.data.local.PdfWithTopics
import com.example.data.local.StudyQuestionEntity
import com.example.data.local.StudySessionEntity
import com.example.data.local.TopicEntity
import com.example.data.local.UserStudyPreferences
import com.example.data.util.AppDiagnosticLogger
import com.example.data.util.DiagnosticLogEntry
import com.example.model.AiPersonality
import com.example.model.AppColorPalette
import com.example.model.AuthUserState
import com.example.model.EvaluationFeedback
import com.example.model.InteractiveVisualGuide
import com.example.model.PdfBatchProgress
import com.example.model.PenguinAccessory
import com.example.model.PenguinMascotState
import com.example.model.PenguinOutfit
import com.example.model.StorageStats
import com.example.model.StudyMode
import com.example.model.TtsVoiceProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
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
    // Reward deduplication inside session
    val rewardedQuestionIds: Set<Long> = emptySet(),
    val rewardedFollowUpIds: Set<Long> = emptySet(),
    val rewardedCheckpointKeys: Set<String> = emptySet()
)

data class PdfViewerState(
    val pdf: PdfDocumentEntity? = null,
    val currentPage: Int = 0,
    val bitmap: Bitmap? = null,
    val isLoading: Boolean = false,
    val extractedChunks: List<PdfChunkEntity> = emptyList()
)

class SenseiViewModel(private val container: AppContainer) : ViewModel() {

    private val dao = container.dao
    private val prefs = container.preferences
    private val ai = container.aiService
    private val liveOral = container.liveOralExamManager
    private val vault = container.pdfVault
    private val tts = container.ttsManager
    private val backup = container.backupManager
    private val network = container.networkMonitor
    private val authRepo = container.authRepository
    private val cloudProfileRepo = container.cloudProfileRepository

    val topics: StateFlow<List<TopicEntity>> = dao.observeTopics()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pdfsWithTopics: StateFlow<List<PdfWithTopics>> = dao.observePdfsWithTopics()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val errorHistory: StateFlow<List<ErrorHistoryEntity>> = dao.observeErrorHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentSessions: StateFlow<List<StudySessionEntity>> = dao.observeRecentSessions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val preferences: StateFlow<UserStudyPreferences> = prefs.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserStudyPreferences())

    private val _lastPenguinRewardNotice = MutableStateFlow<String?>(null)
    val penguinState: StateFlow<PenguinMascotState> = combine(
        prefs.penguinMascotFlow,
        _lastPenguinRewardNotice
    ) { mascot, notice ->
        mascot.copy(lastRewardNotice = notice)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, PenguinMascotState())

    private val _authStatusFlags = MutableStateFlow(Triple(false, false, null as String?)) // isBusy, isSyncing, error
    val authState: StateFlow<AuthUserState> = combine(
        authRepo.observeAuthUser(),
        prefs.preferencesFlow,
        _authStatusFlags
    ) { firebaseUser, userPrefs, flags ->
        val (busy, syncing, err) = flags
        if (firebaseUser != null) {
            AuthUserState(
                isSignedIn = true,
                isGuestMode = false,
                hasChosenSessionMode = true,
                uid = firebaseUser.uid,
                displayName = firebaseUser.displayName?.takeIf { it.isNotBlank() } ?: "Estudiante Google",
                email = firebaseUser.email,
                isAuthBusy = busy,
                isSyncingCloud = syncing,
                authError = err
            )
        } else {
            AuthUserState(
                isSignedIn = false,
                isGuestMode = userPrefs.isGuestModeChosen,
                hasChosenSessionMode = userPrefs.isGuestModeChosen,
                uid = null,
                displayName = "Invitado (Local)",
                email = null,
                isAuthBusy = busy,
                isSyncingCloud = false,
                authError = err
            )
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, AuthUserState())

    val liveOralState: StateFlow<LiveOralExamUiState> = liveOral.uiState
    val activeBatchProgress: StateFlow<Map<Long, PdfBatchProgress>> = vault.activeProgress
    val isOnline: StateFlow<Boolean> = network.isOnline
    val ttsActiveMessageId: StateFlow<String?> = tts.activeMessageId
    val ttsReady: StateFlow<Boolean> = tts.isReady
    val ttsError: StateFlow<String?> = tts.ttsError
    val ttsActiveVoiceLabel: StateFlow<String> = tts.activeVoiceLabel
    val diagnosticLogs: StateFlow<List<DiagnosticLogEntry>> = AppDiagnosticLogger.logs

    fun clearDiagnosticLogs() = AppDiagnosticLogger.clear()

    private val _storageStats = MutableStateFlow(StorageStats(0, 50, 0L, 1_000_000_000L, false))
    val storageStats: StateFlow<StorageStats> = _storageStats.asStateFlow()

    private val _selectedTopicIds = MutableStateFlow<Set<Long>>(emptySet())
    val selectedTopicIds: StateFlow<Set<Long>> = _selectedTopicIds.asStateFlow()

    private val _studyState = MutableStateFlow(StudySessionUiState())
    val studyState: StateFlow<StudySessionUiState> = _studyState.asStateFlow()

    private val _pdfViewerState = MutableStateFlow(PdfViewerState())
    val pdfViewerState: StateFlow<PdfViewerState> = _pdfViewerState.asStateFlow()

    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    private val _backupBusy = MutableStateFlow(false)
    val backupBusy: StateFlow<Boolean> = _backupBusy.asStateFlow()

    private val _exportPreview = MutableStateFlow<BackupExportSummary?>(null)
    val exportPreview: StateFlow<BackupExportSummary?> = _exportPreview.asStateFlow()

    private val processingJobs = mutableMapOf<Long, Job>()
    private var cloudSyncJob: Job? = null

    init {
        refreshStorageStats()
        observeSignedInCloudSync()
    }

    private fun observeSignedInCloudSync() {
        cloudSyncJob?.cancel()
        cloudSyncJob = viewModelScope.launch {
            authRepo.observeAuthUser().collectLatest { user ->
                if (user == null) return@collectLatest
                _authStatusFlags.update { it.copy(second = true) }
                cloudProfileRepo.ensureOrSyncProfile(
                    uid = user.uid,
                    displayName = user.displayName ?: "Estudiante Sensei",
                    email = user.email,
                    localPrefs = preferences.value,
                    localMascot = penguinState.value
                )
                cloudProfileRepo.observeProfile(user.uid).collectLatest { cloudProfile ->
                    _authStatusFlags.update { it.copy(second = false) }
                    if (cloudProfile != null) {
                        prefs.applyCloudProfilePreferences(
                            paletteId = cloudProfile.colorPaletteId,
                            personalityId = cloudProfile.personalityId,
                            voiceId = cloudProfile.voiceProfileId,
                            fishCount = cloudProfile.fishCount,
                            totalFishEarned = cloudProfile.totalFishEarned,
                            outfitId = cloudProfile.mascotOutfitId,
                            accessoryId = cloudProfile.mascotAccessoryId,
                            hunger = cloudProfile.mascotHunger,
                            happiness = cloudProfile.mascotHappiness
                        )
                    }
                }
            }
        }
    }

    private fun syncCurrentPreferencesToCloud() {
        val user = authRepo.currentUser ?: return
        viewModelScope.launch {
            cloudProfileRepo.pushPreferencesUpdate(
                uid = user.uid,
                prefs = preferences.value,
                mascot = penguinState.value
            )
        }
    }

    // --- Google Auth & Guest Mode ---
    fun signInWithGoogle(activity: Activity) {
        viewModelScope.launch {
            _authStatusFlags.value = Triple(true, false, null)
            val res = authRepo.signInWithGoogle(activity)
            if (res.isSuccess) {
                val user = res.getOrThrow()
                _authStatusFlags.value = Triple(false, false, null)
                showBanner("Bienvenido, ${user.displayName ?: user.email ?: "Estudiante"}. Perfil sincronizado con Google.")
            } else {
                val msg = res.exceptionOrNull()?.message ?: "No se pudo iniciar sesión con Google."
                _authStatusFlags.value = Triple(false, false, msg)
                showBanner(msg)
            }
        }
    }

    fun continueAsGuest() {
        viewModelScope.launch {
            prefs.setGuestModeChosen(true)
            _authStatusFlags.update { it.copy(third = null) }
            showBanner("Modo Invitado activo: todos tus datos y paleta se guardan localmente en tu teléfono.")
        }
    }

    fun signOutToAccountChooser(context: Context) {
        viewModelScope.launch {
            cloudSyncJob?.cancel()
            withContext(NonCancellable) {
                authRepo.signOut(context)
                prefs.setGuestModeChosen(false)
            }
            observeSignedInCloudSync()
            showBanner("Sesión cerrada. Puedes entrar con Google o como Invitado.")
        }
    }

    fun clearAuthError() {
        _authStatusFlags.update { it.copy(third = null) }
    }

    // --- Dynamic Color Palette ---
    fun setColorPalette(palette: AppColorPalette) {
        viewModelScope.launch {
            prefs.setColorPalette(palette)
            syncCurrentPreferencesToCloud()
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

    // --- 50-PDF Vault & Batch Processing ---
    fun importPdfs(
        uris: List<Uri>,
        topicIds: List<Long>,
        startPage: Int? = null,
        endPage: Int? = null,
        useAiIndexing: Boolean = true,
        replacePdfId: Long? = null
    ) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            var targetTopics = topicIds.distinct()
            if (targetTopics.isEmpty()) {
                val general = dao.getTopicByName("General") ?: run {
                    val id = dao.insertTopic(TopicEntity(name = "General", description = "Temario general de estudio"))
                    dao.getAllTopicsOnce().first { it.id == id }
                }
                targetTopics = listOf(general.id)
                _selectedTopicIds.update { it + general.id }
            }

            var importedCount = 0
            for (uri in uris) {
                val res = vault.importPdfFromUri(
                    uri = uri,
                    topicIds = targetTopics,
                    customStartPage = startPage,
                    customEndPage = endPage,
                    replacePdfId = if (importedCount == 0) replacePdfId else null
                )
                if (res.isSuccess) {
                    val pdf = res.getOrThrow()
                    importedCount++
                    refreshStorageStats()
                    startBatchJob(pdf.id, startFromBatch = 0, useAiIndexing = useAiIndexing)
                } else {
                    showBanner(res.exceptionOrNull()?.message ?: "No se pudo importar el PDF.")
                    break
                }
            }
            if (importedCount > 0) {
                showBanner(
                    if (importedCount == 1) "PDF copiado en almacenamiento interno. Procesando por lotes..."
                    else "$importedCount PDFs guardados en el dispositivo. Procesando por lotes..."
                )
            }
            refreshStorageStats()
        }
    }

    fun retryPausedBatch(pdf: PdfDocumentEntity, useAiIndexing: Boolean = true) {
        val resumeBatch = pdf.failedBatchIndex ?: pdf.completedBatches
        startBatchJob(pdf.id, startFromBatch = resumeBatch, useAiIndexing = useAiIndexing)
    }

    fun updatePdfTopics(pdfId: Long, topicIds: List<Long>) {
        viewModelScope.launch {
            vault.updatePdfTopics(pdfId, topicIds)
            showBanner("Temas del PDF actualizados.")
        }
    }

    fun deletePdf(pdf: PdfDocumentEntity) {
        viewModelScope.launch {
            processingJobs[pdf.id]?.cancel()
            vault.deletePdf(pdf)
            refreshStorageStats()
            showBanner("PDF \"${pdf.title}\" eliminado y espacio liberado.")
        }
    }

    private fun startBatchJob(pdfId: Long, startFromBatch: Int, useAiIndexing: Boolean) {
        processingJobs[pdfId]?.cancel()
        processingJobs[pdfId] = viewModelScope.launch {
            vault.processPdfBatches(
                pdfId = pdfId,
                startFromBatch = startFromBatch,
                useAiIndexing = useAiIndexing,
                isOnline = isOnline.value
            )
            refreshStorageStats()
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

    // --- Active Study, Live Oral Exam, Flashcards & Exam Simulation ---
    fun startStudySession(mode: StudyMode, overrideTopicIds: Set<Long>? = null) {
        viewModelScope.launch {
            val chosenIds = (overrideTopicIds ?: _selectedTopicIds.value).ifEmpty {
                topics.value.map { it.id }.toSet()
            }
            if (chosenIds.isEmpty() && mode != StudyMode.LIVE_ORAL_EXAM) {
                showBanner("Primero crea al menos un tema o importa un PDF para estudiar.")
                return@launch
            }
            val prioritized = if (chosenIds.isNotEmpty()) {
                dao.getPrioritizedQuestionsForTopics(chosenIds.toList())
            } else {
                emptyList()
            }
            if (prioritized.isEmpty() && mode != StudyMode.LIVE_ORAL_EXAM) {
                showBanner("Aún no hay preguntas generadas en los temas seleccionados. Espera a que termine un lote o agrega apuntes.")
                return@launch
            }
            val sessionQuestions = when (mode) {
                StudyMode.EXAM_SIMULATION -> prioritized.take(12)
                else -> prioritized.take(15)
            }
            _studyState.value = StudySessionUiState(
                isActive = true,
                mode = mode,
                selectedTopicIds = chosenIds,
                questions = sessionQuestions,
                currentIndex = 0
            )
            if (mode != StudyMode.LIVE_ORAL_EXAM && sessionQuestions.isNotEmpty()) {
                val firstQ = sessionQuestions.first()
                val p = preferences.value
                if (p.ttsEnabled && p.autoReadFeedback && mode == StudyMode.ACTIVE_STUDY) {
                    tts.speak("question_${firstQ.id}", firstQ.questionText, p.voiceProfile, p.ttsSpeechRate)
                }
            }
        }
    }

    fun startLiveOralExamConnection() {
        if (!isOnline.value) {
            showBanner("El Examen Oral en Vivo requiere conexión a internet para streaming de audio bidireccional.")
            return
        }
        val st = _studyState.value
        val p = preferences.value
        val topicMap = topics.value.associateBy { it.id }
        val topicNames = st.selectedTopicIds.mapNotNull { topicMap[it]?.name }
            .ifEmpty { topics.value.map { it.name } }
        liveOral.startLiveExam(
            personality = p.personality,
            profanityIntensity = p.profanityIntensity,
            voiceProfile = p.voiceProfile,
            topicNames = topicNames,
            sampleQuestions = st.questions
        )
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
        }
    }

    fun finishLiveOralExamSession() {
        val oral = liveOral.uiState.value
        liveOral.stopLiveExam()
        val asked = oral.questionsAskedCount.coerceAtLeast(1)
        val correct = oral.correctOralCount
        val score = ((correct.toFloat() / asked.toFloat()) * 100f).roundToInt()
        val topicMap = topics.value.associateBy { it.id }
        val topicSummary = _studyState.value.selectedTopicIds.mapNotNull { topicMap[it]?.name }.joinToString(", ")

        val sessionEntity = StudySessionEntity(
            mode = StudyMode.LIVE_ORAL_EXAM.id,
            topicNamesSummary = topicSummary.ifBlank { "Examen Oral en Vivo" },
            totalQuestions = asked,
            correctCount = correct,
            scorePercent = score,
            failedTopicsSummary = ""
        )
        viewModelScope.launch {
            if (oral.questionsAskedCount > 0) {
                dao.insertSession(sessionEntity)
                if (score >= 80 && oral.questionsAskedCount >= 3) {
                    awardFish(5, "Bono por alto rendimiento en Examen Oral (${score}%)")
                }
            }
            _studyState.update { it.copy(completedSessionSummary = sessionEntity) }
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
                val chunkContext = question.chunkId?.let { cid ->
                    question.pdfId?.let { pid ->
                        dao.getChunksForPdfOnce(pid).firstOrNull { it.id == cid }?.contentText
                    }
                }.orEmpty()

                val p = preferences.value
                val feedback = if (question.questionType == "MULTIPLE_CHOICE" && !isOnline.value) {
                    val exact = answer.equals(question.correctAnswer.trim(), ignoreCase = true)
                    EvaluationFeedback(
                        isCorrect = exact,
                        isPartial = false,
                        scorePercent = if (exact) 100 else 0,
                        whatIsWrong = if (exact) "Selección correcta." else "Elegiste '$answer' en lugar de la formulación correcta.",
                        whyIsWrong = if (exact) "Coincide con el concepto ${question.keyConcept}." else "Esa alternativa no cumple las condiciones de ${question.keyConcept}.",
                        howToFix = "Respuesta correcta: ${question.correctAnswer}",
                        followUpQuestion = "Explica brevemente por qué esta opción es la correcta.",
                        senseiComment = if (exact) "Bien hecho." else "Error detectado. Repasa el concepto.",
                        usedOfflineFallback = true
                    )
                } else {
                    ai.evaluateAnswer(
                        question = question,
                        userAnswer = answer,
                        chunkContext = chunkContext,
                        personality = p.personality,
                        profanityIntensity = p.profanityIntensity,
                        isOnline = isOnline.value
                    )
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
                dao.updateQuestion(updatedQuestion)
                dao.recordTopicAttempt(question.topicId, if (feedback.isCorrect) 0 else 1)

                if (!feedback.isCorrect) {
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

                // Exact Fish Economy: +1 fish per correct answer
                val earnedFish = if (question.id !in st.rewardedQuestionIds && feedback.isCorrect) 1 else 0
                if (earnedFish > 0) {
                    awardFish(earnedFish, "Respuesta correcta")
                }

                _studyState.update {
                    it.copy(
                        questions = updatedQuestions,
                        isEvaluating = false,
                        feedback = feedback,
                        examAnswersCorrect = updatedExamMap,
                        failedTopicIdsInSession = updatedFailedTopics,
                        rewardedQuestionIds = if (earnedFish > 0) it.rewardedQuestionIds + question.id else it.rewardedQuestionIds
                    )
                }

                if (p.ttsEnabled && p.autoReadFeedback) {
                    val spokenText = buildString {
                        append(feedback.senseiComment).append(". ")
                        if (!feedback.isCorrect) {
                            append("Qué está mal: ").append(feedback.whatIsWrong).append(". ")
                            append("Por qué: ").append(feedback.whyIsWrong).append(". ")
                            append("Corrección: ").append(feedback.howToFix).append(". ")
                        }
                        append("Seguimiento: ").append(feedback.followUpQuestion)
                    }
                    tts.speak("feedback_${question.id}", spokenText, p.voiceProfile, p.ttsSpeechRate)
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

    fun submitFollowUpChallenge() {
        val st = _studyState.value
        val ans = st.followUpAnswer.trim()
        if (ans.length < 4) {
            showBanner("Escribe tu verificación del mini-reto para confirmar que el error quedó corregido.")
            return
        }
        val q = st.questions.getOrNull(st.currentIndex)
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
        val st = _studyState.value
        val question = st.questions.getOrNull(st.currentIndex) ?: return
        viewModelScope.launch {
            val updated = question.copy(
                attemptCount = question.attemptCount + 1,
                errorCount = question.errorCount + if (remembered) 0 else 1,
                lastResult = if (remembered) "CORRECT" else "WRONG",
                nextReviewAt = System.currentTimeMillis() + (if (remembered) 24 else 1) * 3600_000L
            )
            dao.updateQuestion(updated)
            dao.recordTopicAttempt(question.topicId, if (remembered) 0 else 1)
            val nextFailed = if (remembered) st.failedTopicIdsInSession else st.failedTopicIdsInSession + question.topicId
            val nextExamMap = st.examAnswersCorrect + (question.id to remembered)
            val earnedFlashcard = remembered && question.id !in st.rewardedQuestionIds
            if (earnedFlashcard) {
                awardFish(1, "Tarjeta dominada")
            }
            _studyState.update {
                it.copy(
                    examAnswersCorrect = nextExamMap,
                    failedTopicIdsInSession = nextFailed,
                    rewardedQuestionIds = if (earnedFlashcard) it.rewardedQuestionIds + question.id else it.rewardedQuestionIds
                )
            }
            nextQuestion()
        }
    }

    fun nextQuestion() {
        tts.stop()
        val st = _studyState.value
        val nextIdx = st.currentIndex + 1
        if (nextIdx >= st.questions.size) {
            finishSession()
        } else {
            _studyState.update {
                it.copy(
                    currentIndex = nextIdx,
                    userAnswer = "",
                    selectedOptionIndex = null,
                    feedback = null,
                    followUpAnswer = "",
                    followUpCheckedMessage = null,
                    flashcardFlipped = false,
                    multimediaOpen = false,
                    visualGuide = null,
                    generatedDiagramBitmap = null,
                    imageGenError = null,
                    currentVideoStepIdx = 0,
                    isVideoPlaying = false,
                    checkpointSelectedOption = null,
                    checkpointBranchFeedback = null
                )
            }
        }
    }

    private fun finishSession() {
        val st = _studyState.value
        val total = st.questions.size.coerceAtLeast(1)
        val correct = st.examAnswersCorrect.values.count { it }
        val score = ((correct.toFloat() / total.toFloat()) * 100f).roundToInt()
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
            dao.insertSession(sessionEntity)
            // +5 fish bonus for high performance (>= 80%) or successful completed exam
            if (score >= 80 || (st.mode == StudyMode.EXAM_SIMULATION && score >= 70)) {
                awardFish(5, "Bono de alto rendimiento (${score}%)")
            }
            _studyState.update { it.copy(completedSessionSummary = sessionEntity) }
        }
    }

    fun exitStudySession() {
        tts.stop()
        liveOral.stopLiveExam()
        _studyState.value = StudySessionUiState()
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
            val chunkText = question.chunkId?.let { cid ->
                question.pdfId?.let { pid ->
                    dao.getChunksForPdfOnce(pid).firstOrNull { it.id == cid }?.contentText
                }
            }.orEmpty()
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
        val step = guide.videoSteps.getOrNull(st.currentVideoStepIdx) ?: return
        val nextPlaying = !st.isVideoPlaying
        _studyState.update { it.copy(isVideoPlaying = nextPlaying) }
        val p = preferences.value
        if (nextPlaying && p.ttsEnabled) {
            tts.speak("video_step_${step.stepNumber}", "${step.title}. ${step.narration}", p.voiceProfile, p.ttsSpeechRate)
        } else {
            tts.stop()
        }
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
        tts.stop()
        _studyState.update {
            it.copy(
                currentVideoStepIdx = index,
                isVideoPlaying = false,
                checkpointSelectedOption = null,
                checkpointBranchFeedback = null
            )
        }
    }

    // --- Personalities & TTS Controls ---
    fun setPersonality(personality: AiPersonality) {
        if (preferences.value.syncVoiceWithPersonality) {
            val mappedVoice = when (personality) {
                AiPersonality.STRICT_DRILL -> TtsVoiceProfile.STRICT_TUTOR
                AiPersonality.CALM_MENTOR -> TtsVoiceProfile.ANALYTIC_REVIEWER
                AiPersonality.OPTIMISTIC_COACH -> TtsVoiceProfile.RAPID_COACH
            }
            tts.updateActiveVoiceLabelForProfile(mappedVoice)
        }
        viewModelScope.launch {
            prefs.setPersonality(personality)
            syncCurrentPreferencesToCloud()
        }
    }

    fun setProfanityIntensity(level: Int) {
        viewModelScope.launch { prefs.setProfanityIntensity(level) }
    }

    fun setVoiceProfile(profile: TtsVoiceProfile) {
        tts.updateActiveVoiceLabelForProfile(profile)
        viewModelScope.launch {
            prefs.setVoiceProfile(profile)
            syncCurrentPreferencesToCloud()
        }
    }

    fun setTtsEnabled(enabled: Boolean) {
        if (!enabled) tts.stop()
        viewModelScope.launch { prefs.setTtsEnabled(enabled) }
    }

    fun setTtsSpeechRate(rate: Float) {
        viewModelScope.launch { prefs.setTtsSpeechRate(rate) }
    }

    fun setAutoReadFeedback(enabled: Boolean) {
        viewModelScope.launch { prefs.setAutoReadFeedback(enabled) }
    }

    fun setSyncVoiceWithPersonality(sync: Boolean) {
        viewModelScope.launch { prefs.setSyncVoiceWithPersonality(sync) }
    }

    fun toggleSpeakMessage(messageId: String, text: String) {
        val p = preferences.value
        if (!p.ttsEnabled) {
            showBanner("Activa el audio TTS en el panel de voces para escuchar en voz alta.")
            return
        }
        tts.speak(messageId, text, p.voiceProfile, p.ttsSpeechRate)
    }

    fun markErrorResolved(errorId: Long) {
        viewModelScope.launch { dao.markErrorResolved(errorId) }
    }

    // --- Independent Penguin Mascot, Feeding & Care Actions ---
    private fun awardFish(amount: Int, reason: String) {
        if (amount <= 0) return
        viewModelScope.launch {
            val balance = prefs.addFish(amount)
            val label = if (amount == 1) "pez" else "peces"
            _lastPenguinRewardNotice.value = "+$amount $label para Pingüi por $reason (Total: $balance)"
            syncCurrentPreferencesToCloud()
        }
    }

    fun feedPenguin() {
        viewModelScope.launch {
            val res = prefs.feedPenguin(fishCost = 1)
            if (res.isSuccess) {
                val st = res.getOrThrow()
                _lastPenguinRewardNotice.value = "¡Pingüi comió 1 pez! Saciedad ${st.hungerLevel}% • Felicidad ${st.happinessLevel}%"
                syncCurrentPreferencesToCloud()
            } else {
                showBanner(res.exceptionOrNull()?.message ?: "No se pudo alimentar a Pingüi.")
            }
        }
    }

    fun careForPenguin() {
        viewModelScope.launch {
            val happiness = prefs.careForPenguin()
            _lastPenguinRewardNotice.value = "Cuidaste a Pingüi ♥ Felicidad al $happiness%"
            syncCurrentPreferencesToCloud()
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
                showBanner(
                    if (bought) "¡Desbloqueaste y equipaste '${outfit.title}' para Pingüi!"
                    else "Pingüi ahora viste '${outfit.title}'."
                )
                syncCurrentPreferencesToCloud()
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
                showBanner(
                    if (bought) "¡Desbloqueaste y equipaste '${accessory.title}' para Pingüi!"
                    else "Pingüi ahora usa '${accessory.title}'."
                )
                syncCurrentPreferencesToCloud()
            } else {
                showBanner(res.exceptionOrNull()?.message ?: "No se pudo equipar el accesorio.")
            }
        }
    }

    // --- Manual Export / Import Backup ---
    fun prepareExportPreview(includePdfFiles: Boolean) {
        viewModelScope.launch {
            _exportPreview.value = backup.getExportPreview(includePdfFiles)
        }
    }

    fun exportBackup(uri: Uri, includePdfFiles: Boolean) {
        viewModelScope.launch {
            _backupBusy.value = true
            val res = backup.exportBackupToUri(uri, includePdfFiles)
            _backupBusy.value = false
            if (res.isSuccess) {
                val summary = res.getOrThrow()
                val modeTxt = if (summary.includedPdfBinaries) "con PDFs incluidos" else "ligero (sin binarios PDF)"
                showBanner("Respaldo $modeTxt guardado: ${summary.topicCount} temas, ${summary.pdfCount} PDFs y ${summary.errorCount} errores.")
            } else {
                showBanner(res.exceptionOrNull()?.message ?: "Error al exportar respaldo.")
            }
        }
    }

    fun restoreBackup(uri: Uri) {
        viewModelScope.launch {
            _backupBusy.value = true
            val res = backup.restoreBackupFromUri(uri)
            _backupBusy.value = false
            refreshStorageStats()
            if (res.isSuccess) {
                val s = res.getOrThrow()
                val limitNote = if (s.skippedDueToLimit > 0) " (${s.skippedDueToLimit} omitidos por límite de 50 PDFs)." else "."
                showBanner(
                    "Respaldo restaurado: ${s.topicsRestored} temas nuevos, ${s.pdfRecordsRestored} registros PDF (${s.pdfFilesRestored} archivos), ${s.questionsRestored} preguntas y ${s.errorsRestored} errores$limitNote"
                )
            } else {
                showBanner(res.exceptionOrNull()?.message ?: "No se pudo restaurar el respaldo.")
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        liveOral.release()
        tts.release()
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
