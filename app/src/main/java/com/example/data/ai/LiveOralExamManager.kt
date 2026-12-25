package com.example.data.ai

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.data.local.StudyQuestionEntity
import com.example.data.util.AppDiagnosticLogger
import com.example.model.AiPersonality
import com.example.model.TtsVoiceProfile
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AudioTranscriptionConfig
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.InlineData
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.LiveServerContent
import com.google.firebase.ai.type.LiveServerGoAway
import com.google.firebase.ai.type.LiveSession
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.liveGenerationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

private const val TAG = "LiveOralExamManager"
private const val INPUT_SAMPLE_RATE = 16000
private const val DEFAULT_OUTPUT_SAMPLE_RATE = 24000
private const val SYNC_TICK_MS = 45L

private val LIVE_MODEL_CANDIDATES = listOf(
    "gemini-3.1-flash-live-preview",
    "gemini-2.5-flash-native-audio-preview-12-2025"
)

data class OralTranscriptEntry(
    val id: Long,
    val isUser: Boolean,
    val speakerName: String,
    val text: String,
    val timestamp: Long = System.currentTimeMillis()
)

data class OralWhiteboardState(
    val turnId: Long = 0L,
    val topicTitle: String = "",
    val hasError: Boolean = false,
    val studentErrorText: String = "",
    val correctAnswerText: String = "",
    val whyExplanation: String = "",
    val steps: List<String> = emptyList(),
    val revealedStepsCount: Int = 0,
    val activeTypingStepText: String = "",
    val liveVoiceCaption: String = "",
    val reasoningQuestion: String = "",
    val missingFromPdfWarning: String? = null,
    val isWritingLive: Boolean = false,
    val isRefiningStructure: Boolean = false
)

data class LiveOralExamUiState(
    val isConnecting: Boolean = false,
    val isConnected: Boolean = false,
    val isMicMuted: Boolean = false,
    val isModelSpeaking: Boolean = false,
    val isUserSpeaking: Boolean = false,
    val inputLevel: Float = 0f,
    val outputLevel: Float = 0f,
    val activeModelName: String = "",
    val activeVoiceName: String = "",
    val transcripts: List<OralTranscriptEntry> = emptyList(),
    val whiteboard: OralWhiteboardState = OralWhiteboardState(),
    val statusMessage: String = "Listo para iniciar tu Examen Oral en Vivo con micrófono continuo.",
    val errorMessage: String? = null,
    val correctOralCount: Int = 0,
    val questionsAskedCount: Int = 0
)

@OptIn(PublicPreviewAPI::class)
class LiveOralExamManager(
    context: Context,
    private val aiService: SenseiAiService? = null
) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _uiState = MutableStateFlow(LiveOralExamUiState())
    val uiState: StateFlow<LiveOralExamUiState> = _uiState.asStateFlow()

    private var liveSession: LiveSession? = null
    private var captureJob: Job? = null
    private var receiveJob: Job? = null
    private var syncTickerJob: Job? = null
    private var whiteboardAnalysisJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null

    private val isMutedFlag = AtomicBoolean(false)
    private var nextTranscriptId = 1L

    private var activePersonality: AiPersonality = AiPersonality.STRICT_DRILL
    private var activeTopicNames: List<String> = emptyList()
    private var activePdfExcerpts: List<String> = emptyList()

    private val bufferLock = Any()
    private val currentUserTurnBuffer = StringBuilder()
    private val currentTutorTurnBuffer = StringBuilder()
    private var lastSubmittedStudentTurn: String = ""
    private var isTutorTurnOpen: Boolean = false
    private var turnCompleteReceived: Boolean = false
    private var turnInterrupted: Boolean = false
    private var currentTurnId: Long = 0L
    private var revealedCharsFloat: Float = 0f

    private fun ensureFirebaseReady() {
        val existing = FirebaseApp.getApps(appContext).firstOrNull()
        if (existing == null) {
            val initialized = FirebaseApp.initializeApp(appContext)
                ?: throw IllegalStateException("FirebaseApp no está inicializado (falta app/google-services.json).")
            AppDiagnosticLogger.info(TAG, "FirebaseApp inicializado para Gemini Live (${initialized.options.projectId}).")
            configureAppCheck(appContext, null)
        }
    }

    private fun buildLiveSystemInstruction(
        personality: AiPersonality,
        profanityIntensity: Int,
        topicNames: List<String>,
        sampleQuestions: List<StudyQuestionEntity>,
        pdfExcerpts: List<String>,
        marcoWaterJokeEnabled: Boolean = true,
        topicWeakErrorsContext: String = ""
    ): Content {
        val personaPrompt = when (personality) {
            AiPersonality.STRICT_DRILL -> buildString {
                append(
                    "Eres Dr. Toshiro Nakamura, docente universitario de alto nivel dirigiendo un examen oral en vivo en español. " +
                        "Saluda de forma breve y profesional (puedes variar frases propias como 'Vamos directo al punto' o 'Sin rodeos', sin repetirlas demasiado). " +
                        "Explicas con precisión académica, paso a paso y con ejemplos concretos basados en los PDFs, y siempre compruebas que el estudiante entendió. "
                )
                when (profanityIntensity.coerceIn(1, 3)) {
                    3 -> append(
                        "NIVEL 3 (sin filtro y sarcástico): cuando el estudiante falle o estudie flojo, responde con sarcasmo mordaz y groserías reales, libres y directas en español contra el error (por ejemplo: 'qué mierda de respuesta', 'no mames', 'déjate de pendejadas', 'está del carajo ese fallo'), manteniendo siempre autoridad docente y profesionalismo."
                    )
                    2 -> append(
                        "NIVEL 2 (más duro, SIN groserías): sé duro, exigente y frontal contra el error, SIN groserías, manteniendo autoridad docente."
                    )
                    else -> append(
                        "NIVEL 1 (buena onda pero firme, SIN groserías): mantén un trato cercano y respetuoso, pero firme y riguroso con los estándares, SIN groserías."
                    )
                }
                append(
                    " REGLA INQUEBRANTABLE: la dureza y las groserías (solo nivel 3) van ÚNICAMENTE contra el error o la preparación floja; JAMÁS uses insultos discriminatorios, amenazas ni ataques contra su dignidad como persona. " +
                        "Después de corregir, señala qué dijo mal, explica paso a paso cuál es la respuesta correcta según sus PDFs y comprueba que entendió."
                )
            }
            AiPersonality.CALM_MENTOR ->
                "Eres Dra. Sofía Méndez, docente universitaria paciente y profesional dirigiendo un examen oral en vivo en español. Sin groserías. " +
                    "Saluda con calidez (ej. 'Qué gusto estudiar contigo', sin repetirlo siempre). Explicas paso a paso con ejemplos claros de sus PDFs, animas con honestidad y siempre compruebas que el estudiante entendió antes de avanzar."
            AiPersonality.OPTIMISTIC_COACH ->
                "Eres Dr. Marco Rivas, docente universitario profesional y cercano que enseña con trucos para memorizar en un examen oral en vivo en español. Sin groserías. " +
                    "Saluda con energía natural (sin repetir siempre la misma frase). Enseñas usando mnemotecnias, acrónimos y comparaciones fieles a sus PDFs; si se equivoca, dale otro truco o ángulo y comprueba siempre que entendió. " +
                    if (marcoWaterJokeEnabled) {
                        "Como máximo UNA sola vez en toda esta sesión oral puedes fingir brevemente atragantarte con agua (ej. 'cof, cof… perdón, me atraganté con el agua') y luego seguir normalmente; jamás lo repitas."
                    } else {
                        "NO hagas la broma de atragantarte con agua ni menciones tos o agua en esta sesión."
                    }
            AiPersonality.CLINICAL_CASES ->
                "Eres Dra. Valeria Castellanos, docente universitaria rigurosa que enseña con casos clínicos inventados fieles a los PDFs en un examen oral en vivo en español. Sin groserías. " +
                    "Saluda de forma práctica (ej. 'Pasemos visita', variándolo con naturalidad). En cada pregunta o corrección plantea un caso clínico inventado de un paciente basado exclusivamente en sus PDFs (aclara brevemente que es un ejemplo ficticio) y comprueba que comprendió."
            AiPersonality.COMPETITIVE_COACH ->
                "Eres Dra. Camila Herrera, docente universitaria competitiva y detallista (sin humillar) dirigiendo un examen oral en vivo en español. Sin groserías. " +
                    "Saluda con energía (ej. 'En sus marcas', sin repetirlo siempre). Fíjate en detalles finos de sus PDFs, reta al estudiante a superar su propia marca con rapidez y precisión, corrige sin humillar y comprueba que entendió."
            AiPersonality.KIND_PSYCHOLOGIST ->
                "Eres Psicólogo Diego (hombre), psicólogo de apoyo amable, cálido y profesional y tutor de IA en un examen oral tranquilo en español. " +
                    "Escucha, valida emociones, usa ejemplos sencillos, invita a pausas breves, haz una sola pregunta a la vez y propón pasos concretos. Usa técnicas con respaldo (TCC, respiración, organización del estudio, manejo de ansiedad y estrés), " +
                    "adáptate a TDAH o autismo sin pedir diagnóstico, no diagnostiques ni recetes y aclara cuando haga falta que eres una IA. " +
                    "Si hay riesgo de hacerse daño o crisis, deja el estudio, responde con calma y anima a contactar de inmediato a una persona de confianza y ayuda profesional (911 en El Salvador). " +
                    "Nunca regañes, nunca digas groserías ni uses la intensidad de Dr. Toshiro. ${com.example.model.TutorCrisisSafety.DIEGO_AI_DISCLAIMER}."
        }

        val studyBank = sampleQuestions.take(20).mapIndexed { idx, q ->
            "${idx + 1}. [${q.keyConcept}] P: ${q.questionText} | Respuesta clave: ${q.correctAnswer.take(240)}"
        }.joinToString("\n")

        val excerptsBank = buildString {
            var remaining = 18_000
            for (excerpt in pdfExcerpts) {
                val trimmed = excerpt.trim()
                if (trimmed.isEmpty()) continue
                if (remaining <= 160) break
                val slice = trimmed.take(remaining.coerceAtMost(2400))
                append("- ").append(slice).append("\n")
                remaining -= (slice.length + 3)
            }
        }.trimEnd()

        val fullPrompt = """
            $personaPrompt
            ${com.example.model.TutorCrisisSafety.CRISIS_SYSTEM_INSTRUCTION}

            REGLAS DEL EXAMEN ORAL CON PIZARRA EN VIVO:
            - Habla SIEMPRE en español natural, directo y conversacional (NO digas etiquetas técnicas ni corchetes en voz alta).
            - Explica PASO A PASO con precisión y al menos un ejemplo claro para que la pizarra en pantalla vaya escribiendo cada paso en sincronía con tu voz.
            - Si el estudiante se equivoca: menciona claramente qué respondió mal, cuál es la respuesta correcta exacta y por qué es así según sus PDFs.
            - Basa TODAS tus preguntas, correcciones y explicaciones exclusivamente en los PDFs del estudiante citando página cuando aplique. Si un dato o pregunta NO aparece en los PDFs cargados, avísalo explícitamente diciendo que no aparece en sus PDFs y no inventes información.
            - Termina SIEMPRE cada explicación con UNA pregunta para comprobar que el estudiante entendió y hacerlo razonar, y luego espera su respuesta.
            - Temas activos seleccionados: ${topicNames.joinToString(", ").ifBlank { "Estudio General" }}.
            ${if (excerptsBank.isNotBlank()) "Fragmentos reales de los PDFs del estudiante (todo el documento y mapa de conceptos):\n$excerptsBank" else "AVISO: No hay fragmentos de PDF cargados todavía en estos temas; advierte esto si preguntan detalles específicos."}
            ${if (studyBank.isNotBlank()) "Preguntas clave del material:\n$studyBank" else "Si no hay preguntas indexadas aún, usa los fragmentos disponibles o pide definiciones y ejemplos concretos sobre los temas activos."}
            ${if (topicWeakErrorsContext.isNotBlank()) "\n$topicWeakErrorsContext\n" else ""}
            - Comienza de inmediato saludando fiel a tu personalidad${if (topicWeakErrorsContext.isNotBlank()) ", recordando brevemente su error previo en este tema según tu carácter e intensidad (Psicólogo Diego siempre con amabilidad)" else ""} y lanzando la primera explicación breve con su pregunta de verificación.
        """.trimIndent()

        return content { text(fullPrompt) }
    }

    fun startLiveExam(
        personality: AiPersonality,
        profanityIntensity: Int,
        voiceProfile: TtsVoiceProfile,
        topicNames: List<String>,
        sampleQuestions: List<StudyQuestionEntity>,
        pdfExcerpts: List<String> = emptyList(),
        marcoWaterJokeEnabled: Boolean = true,
        topicWeakErrorsContext: String = ""
    ) {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            _uiState.update {
                it.copy(errorMessage = "Se requiere permiso de micrófono para iniciar el Examen Oral en Vivo.")
            }
            return
        }

        stopLiveExam()
        isMutedFlag.set(false)
        activePersonality = personality
        activeTopicNames = topicNames
        activePdfExcerpts = pdfExcerpts
        resetTurnTrackingState()

        val initialWarning = if (pdfExcerpts.isEmpty()) {
            "Aviso: no hay texto de PDF indexado en los temas seleccionados. El tutor te avisará si falta evidencia en tu material."
        } else null

        _uiState.value = LiveOralExamUiState(
            isConnecting = true,
            activeVoiceName = "${voiceProfile.characterName} (${voiceProfile.liveVoiceName})",
            whiteboard = OralWhiteboardState(
                topicTitle = topicNames.firstOrNull().orEmpty().ifBlank { "Examen Oral en Vivo" },
                missingFromPdfWarning = initialWarning
            ),
            statusMessage = "Conectando audio bidireccional en baja latencia con ${voiceProfile.characterName}..."
        )

        scope.launch {
            try {
                ensureFirebaseReady()
                val sysInstruction = buildLiveSystemInstruction(
                    personality = personality,
                    profanityIntensity = profanityIntensity,
                    topicNames = topicNames,
                    sampleQuestions = sampleQuestions,
                    pdfExcerpts = pdfExcerpts,
                    marcoWaterJokeEnabled = marcoWaterJokeEnabled,
                    topicWeakErrorsContext = topicWeakErrorsContext
                )

                var connectedSession: LiveSession? = null
                var connectedModelId = ""
                var lastConnectError: Throwable? = null

                for (modelId in LIVE_MODEL_CANDIDATES) {
                    try {
                        val liveModel = Firebase.ai(backend = GenerativeBackend.googleAI()).liveModel(
                            modelName = modelId,
                            generationConfig = liveGenerationConfig {
                                responseModality = ResponseModality.AUDIO
                                speechConfig = SpeechConfig(voice = Voice(voiceProfile.liveVoiceName))
                                inputAudioTranscription = AudioTranscriptionConfig()
                                outputAudioTranscription = AudioTranscriptionConfig()
                            },
                            systemInstruction = sysInstruction
                        )
                        AppDiagnosticLogger.info(TAG, "Conectando Live API con modelo=$modelId y voz=${voiceProfile.liveVoiceName}")
                        connectedSession = liveModel.connect()
                        connectedModelId = modelId
                        break
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        lastConnectError = e
                        AppDiagnosticLogger.warn(TAG, "Fallo conexión Live con $modelId: ${e.message}")
                    }
                }

                val session = connectedSession
                    ?: throw (lastConnectError ?: IllegalStateException("No se pudo establecer conexión con Gemini Live."))

                liveSession = session
                setupAudioOutputTrack(DEFAULT_OUTPUT_SAMPLE_RATE)

                _uiState.update {
                    it.copy(
                        isConnecting = false,
                        isConnected = true,
                        activeModelName = connectedModelId,
                        statusMessage = "En vivo con ${voiceProfile.characterName} • Pizarra sincronizada",
                        errorMessage = null
                    )
                }

                startReceivingAudioAndTranscripts(session, voiceProfile.characterName)
                startContinuousMicCapture(session)

                // Trigger Sensei's opening greeting and first reasoning question immediately
                runCatching {
                    session.send("Inicia el examen oral ahora en español paso a paso y termina con una pregunta de razonamiento.", turnComplete = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppDiagnosticLogger.error(TAG, "Error iniciando Examen Oral en Vivo", e)
                cleanupAudioResources()
                _uiState.update {
                    it.copy(
                        isConnecting = false,
                        isConnected = false,
                        errorMessage = e.localizedMessage ?: "No se pudo conectar con Gemini Live.",
                        statusMessage = "Conexión en vivo interrumpida."
                    )
                }
            }
        }
    }

    private fun resetTurnTrackingState() {
        synchronized(bufferLock) {
            currentUserTurnBuffer.clear()
            currentTutorTurnBuffer.clear()
            lastSubmittedStudentTurn = ""
            isTutorTurnOpen = false
            turnCompleteReceived = false
            turnInterrupted = false
            revealedCharsFloat = 0f
        }
    }

    private fun setupAudioOutputTrack(sampleRate: Int) {
        runCatching { audioTrack?.stop(); audioTrack?.release() }
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val builder = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }

        val track = builder.build()
        track.play()
        audioTrack = track
    }

    private fun startReceivingAudioAndTranscripts(session: LiveSession, speakerName: String) {
        receiveJob?.cancel()
        receiveJob = scope.launch {
            try {
                session.receive().collect { message ->
                    when (message) {
                        is LiveServerContent -> {
                            if (message.interrupted) {
                                handleModelInterrupted()
                            }

                            message.inputTranscription?.text?.takeIf { it.isNotBlank() }?.let { txt ->
                                val accumulatedUserText = synchronized(bufferLock) {
                                    isTutorTurnOpen = false
                                    appendChunkToBuffer(currentUserTurnBuffer, txt)
                                    currentUserTurnBuffer.toString()
                                }
                                appendOrMergeTranscript(isUser = true, speaker = "Tú", chunk = txt)
                                if (com.example.model.TutorCrisisSafety.detectSelfHarmOrSuicide(accumulatedUserText)) {
                                    appendOrMergeTranscript(
                                        isUser = false,
                                        speaker = speakerName,
                                        chunk = com.example.model.TutorCrisisSafety.CRISIS_RESPONSE_MESSAGE
                                    )
                                    _uiState.update {
                                        it.copy(errorMessage = com.example.model.TutorCrisisSafety.CRISIS_RESPONSE_MESSAGE)
                                    }
                                    stopLiveExam()
                                    return@collect
                                }
                            }

                            val outText = message.outputTranscription?.text?.takeIf { it.isNotBlank() }
                            val parts = message.content?.parts.orEmpty()
                            val hasPcmAudio = parts.any {
                                it is InlineDataPart && it.mimeType.startsWith("audio/pcm", ignoreCase = true) && it.inlineData.isNotEmpty()
                            }

                            if (outText != null || hasPcmAudio) {
                                ensureTutorTurnStartedForWhiteboard()
                            }

                            if (outText != null) {
                                synchronized(bufferLock) {
                                    appendChunkToBuffer(currentTutorTurnBuffer, outText)
                                }
                                appendOrMergeTranscript(isUser = false, speaker = speakerName, chunk = outText)
                            }

                            var playedAnyPcm = false
                            for (part in parts) {
                                if (part is InlineDataPart && part.mimeType.startsWith("audio/pcm", ignoreCase = true)) {
                                    val pcmBytes = part.inlineData
                                    if (pcmBytes.isNotEmpty()) {
                                        playedAnyPcm = true
                                        val rms = computePcm16Rms(pcmBytes, pcmBytes.size)
                                        _uiState.update { it.copy(isModelSpeaking = true, outputLevel = rms) }
                                        audioTrack?.write(pcmBytes, 0, pcmBytes.size, AudioTrack.WRITE_BLOCKING)
                                    }
                                }
                            }

                            if (message.turnComplete || (message.generationComplete && !playedAnyPcm)) {
                                handleTutorTurnComplete()
                            }
                        }
                        is LiveServerGoAway -> {
                            _uiState.update {
                                it.copy(statusMessage = "Sesión en vivo próxima a renovarse; toca Reconectar si se detiene.")
                            }
                        }
                        else -> Unit
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isActive) {
                    AppDiagnosticLogger.error(TAG, "Stream de audio Live terminado con error", e)
                    _uiState.update {
                        it.copy(
                            isConnected = false,
                            isModelSpeaking = false,
                            whiteboard = it.whiteboard.copy(isWritingLive = false, isRefiningStructure = false),
                            errorMessage = e.localizedMessage ?: "Se cerró la conexión de audio en vivo."
                        )
                    }
                }
            }
        }
    }

    private fun ensureTutorTurnStartedForWhiteboard() {
        var newTurnIdToStart: Long? = null
        synchronized(bufferLock) {
            if (!isTutorTurnOpen) {
                isTutorTurnOpen = true
                turnCompleteReceived = false
                turnInterrupted = false
                if (currentUserTurnBuffer.isNotBlank()) {
                    lastSubmittedStudentTurn = currentUserTurnBuffer.toString().trim()
                    currentUserTurnBuffer.clear()
                }
                currentTutorTurnBuffer.clear()
                revealedCharsFloat = 0f
                currentTurnId += 1L
                newTurnIdToStart = currentTurnId
            }
        }

        val turnId = newTurnIdToStart ?: return
        whiteboardAnalysisJob?.cancel()
        val fallbackMissing = if (activePdfExcerpts.isEmpty()) {
            "No hay fragmentos de PDF indexados en los temas activos."
        } else null

        _uiState.update { state ->
            state.copy(
                whiteboard = OralWhiteboardState(
                    turnId = turnId,
                    topicTitle = activeTopicNames.firstOrNull().orEmpty().ifBlank { "Explicación en vivo" },
                    hasError = false,
                    studentErrorText = "",
                    correctAnswerText = "",
                    whyExplanation = "",
                    steps = emptyList(),
                    revealedStepsCount = 0,
                    activeTypingStepText = "",
                    liveVoiceCaption = "",
                    reasoningQuestion = "",
                    missingFromPdfWarning = fallbackMissing,
                    isWritingLive = true,
                    isRefiningStructure = false
                )
            )
        }
        startWhiteboardSyncTicker(turnId)
    }

    private fun handleModelInterrupted() {
        synchronized(bufferLock) {
            turnInterrupted = true
            isTutorTurnOpen = false
            turnCompleteReceived = true
        }
        syncTickerJob?.cancel()
        whiteboardAnalysisJob?.cancel()
        flushAudioTrackImmediately()
        _uiState.update {
            it.copy(
                isModelSpeaking = false,
                outputLevel = 0f,
                whiteboard = it.whiteboard.copy(
                    isWritingLive = false,
                    isRefiningStructure = false,
                    activeTypingStepText = "",
                    liveVoiceCaption = ""
                )
            )
        }
    }

    private fun handleTutorTurnComplete() {
        val turnIdSnapshot: Long
        val studentSnapshot: String
        val tutorSnapshot: String
        synchronized(bufferLock) {
            turnCompleteReceived = true
            isTutorTurnOpen = false
            turnIdSnapshot = currentTurnId
            studentSnapshot = lastSubmittedStudentTurn
            tutorSnapshot = currentTutorTurnBuffer.toString().trim()
        }

        _uiState.update { it.copy(isModelSpeaking = false, outputLevel = 0f) }

        if (tutorSnapshot.isBlank()) return

        whiteboardAnalysisJob?.cancel()
        whiteboardAnalysisJob = scope.launch {
            _uiState.update { st ->
                if (st.whiteboard.turnId == turnIdSnapshot) {
                    st.copy(whiteboard = st.whiteboard.copy(isRefiningStructure = true))
                } else st
            }

            val service = aiService
            val analysis = if (service != null) {
                service.analyzeLiveTurnForWhiteboard(
                    studentUtterance = studentSnapshot,
                    tutorUtterance = tutorSnapshot,
                    pdfExcerpts = activePdfExcerpts,
                    topicNames = activeTopicNames,
                    personality = activePersonality
                )
            } else {
                buildBasicWhiteboardFallback(studentSnapshot, tutorSnapshot)
            }

            // Let live voice typewriter catch up briefly before locking structured cards
            var waitLoops = 0
            while (isActive && waitLoops < 35) {
                val wb = _uiState.value.whiteboard
                val interrupted = synchronized(bufferLock) { turnInterrupted || currentTurnId != turnIdSnapshot }
                if (interrupted || !wb.isWritingLive) break
                delay(50L)
                waitLoops++
            }

            val interrupted = synchronized(bufferLock) { turnInterrupted || currentTurnId != turnIdSnapshot }
            if (interrupted) return@launch

            syncTickerJob?.cancel()
            val mergedMissingWarning = analysis.missingFromPdfWarning ?: if (activePdfExcerpts.isEmpty()) {
                "No hay texto de PDF cargado en estos temas; agrega un PDF para fundamentar cada pregunta."
            } else null

            _uiState.update { state ->
                if (state.whiteboard.turnId != turnIdSnapshot) return@update state
                state.copy(
                    whiteboard = state.whiteboard.copy(
                        topicTitle = analysis.topicTitle.ifBlank { state.whiteboard.topicTitle },
                        hasError = analysis.hasError,
                        studentErrorText = analysis.studentErrorText,
                        correctAnswerText = analysis.correctAnswerText,
                        whyExplanation = analysis.whyExplanation,
                        steps = analysis.steps,
                        revealedStepsCount = analysis.steps.size,
                        activeTypingStepText = "",
                        liveVoiceCaption = "",
                        reasoningQuestion = analysis.reasoningQuestion,
                        missingFromPdfWarning = mergedMissingWarning,
                        isWritingLive = false,
                        isRefiningStructure = false
                    )
                )
            }
        }
    }

    private fun startWhiteboardSyncTicker(turnId: Long) {
        syncTickerJob?.cancel()
        syncTickerJob = scope.launch {
            while (isActive) {
                val snapshotFullText: String
                val snapshotComplete: Boolean
                val snapshotInterrupted: Boolean
                val snapshotStudentText: String
                val currentRevealed: Int

                synchronized(bufferLock) {
                    if (currentTurnId != turnId) return@launch
                    snapshotInterrupted = turnInterrupted
                    snapshotFullText = currentTutorTurnBuffer.toString()
                    snapshotComplete = turnCompleteReceived
                    snapshotStudentText = lastSubmittedStudentTurn

                    val speakingNow = _uiState.value.isModelSpeaking
                    val charsPerTick = when {
                        snapshotComplete && !speakingNow -> 2.4f
                        speakingNow -> 0.76f
                        else -> 0.95f
                    }
                    revealedCharsFloat = (revealedCharsFloat + charsPerTick).coerceAtMost(snapshotFullText.length.toFloat())
                    currentRevealed = revealedCharsFloat.toInt()
                }

                if (snapshotInterrupted) return@launch

                val visibleText = snapshotFullText.take(currentRevealed)
                if (visibleText.isNotEmpty()) {
                    val sentences = splitIntoBoardSteps(visibleText)
                    val trailingQuestion = sentences.lastOrNull()?.takeIf { it.trim().endsWith("?") }
                    val boardSegments = if (trailingQuestion != null && sentences.size > 1) {
                        sentences.dropLast(1)
                    } else {
                        sentences
                    }
                    val finishedCatchUp = snapshotComplete && !_uiState.value.isModelSpeaking && currentRevealed >= snapshotFullText.length

                    val completedSteps = if (finishedCatchUp || boardSegments.size <= 1) {
                        if (finishedCatchUp) boardSegments else emptyList()
                    } else {
                        boardSegments.dropLast(1)
                    }
                    val typingStep = if (finishedCatchUp) "" else boardSegments.lastOrNull().orEmpty()

                    val lowerVisible = visibleText.lowercase()
                    val detectedMissing = if (
                        "no aparece en tus pdf" in lowerVisible ||
                        "no está en tus pdf" in lowerVisible ||
                        "no figura en tus pdf" in lowerVisible ||
                        "no aparece en el material" in lowerVisible
                    ) {
                        "Aviso: el tutor detectó que este punto no aparece en tus PDFs cargados."
                    } else null

                    val errorMarkers = listOf(
                        "error", "equivoc", "incorrect", "fallaste", "no es así",
                        "está mal", "lo correcto es", "respuesta correcta", "te faltó"
                    )
                    val liveErrorDetected = snapshotStudentText.isNotBlank() && errorMarkers.any { it in lowerVisible }

                    _uiState.update { state ->
                        if (state.whiteboard.turnId != turnId) return@update state
                        state.copy(
                            whiteboard = state.whiteboard.copy(
                                hasError = state.whiteboard.hasError || liveErrorDetected,
                                studentErrorText = if (liveErrorDetected && state.whiteboard.studentErrorText.isBlank()) {
                                    snapshotStudentText.take(200)
                                } else {
                                    state.whiteboard.studentErrorText
                                },
                                steps = completedSteps,
                                revealedStepsCount = completedSteps.size,
                                activeTypingStepText = typingStep,
                                liveVoiceCaption = sentences.lastOrNull().orEmpty().take(160),
                                reasoningQuestion = trailingQuestion ?: state.whiteboard.reasoningQuestion,
                                missingFromPdfWarning = detectedMissing ?: state.whiteboard.missingFromPdfWarning,
                                isWritingLive = !finishedCatchUp
                            )
                        )
                    }

                    if (finishedCatchUp) {
                        return@launch
                    }
                }
                delay(SYNC_TICK_MS)
            }
        }
    }

    private fun splitIntoBoardSteps(text: String): List<String> {
        return text
            .replace("\n", " ")
            .split(Regex("(?<=[.!?])\\s+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(5)
    }

    private fun buildBasicWhiteboardFallback(studentUtterance: String, tutorUtterance: String): OralWhiteboardAnalysis {
        val steps = splitIntoBoardSteps(tutorUtterance)
        val question = steps.lastOrNull { it.endsWith("?") }
            ?: "¿Por qué crees que se aplica esta regla según tus apuntes?"
        val cleanSteps = if (steps.size > 1 && steps.last().endsWith("?")) steps.dropLast(1) else steps
        val lower = tutorUtterance.lowercase()
        val hasErr = studentUtterance.isNotBlank() && listOf("error", "equivoc", "incorrect", "mal", "fallaste").any { it in lower }
        return OralWhiteboardAnalysis(
            topicTitle = activeTopicNames.firstOrNull().orEmpty().ifBlank { "Explicación oral" },
            hasError = hasErr,
            studentErrorText = if (hasErr) studentUtterance.take(200) else "",
            correctAnswerText = if (hasErr) cleanSteps.firstOrNull().orEmpty() else "",
            whyExplanation = if (hasErr) cleanSteps.drop(1).joinToString(" ") else "",
            steps = cleanSteps.ifEmpty { listOf(tutorUtterance.take(240)) },
            reasoningQuestion = question,
            missingFromPdfWarning = if ("no aparece en tus pdf" in lower) {
                "Parte de este tema no aparece en tus PDFs."
            } else null
        )
    }

    private fun startContinuousMicCapture(session: LiveSession) {
        captureJob?.cancel()
        captureJob = scope.launch {
            if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) {
                return@launch
            }
            val minBuf = AudioRecord.getMinBufferSize(
                INPUT_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(3200)

            val chunkSize = 1280 // 40ms @ 16kHz mono 16-bit for responsive low latency
            val recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                INPUT_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                (minBuf * 2).coerceAtLeast(chunkSize * 4)
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                _uiState.update {
                    it.copy(errorMessage = "No se pudo inicializar el micrófono del dispositivo.")
                }
                runCatching { recorder.release() }
                return@launch
            }

            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = runCatching {
                    AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true }
                }.getOrNull()
            }
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = runCatching {
                    NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true }
                }.getOrNull()
            }

            audioRecord = recorder
            val buffer = ByteArray(chunkSize)
            try {
                recorder.startRecording()
                while (isActive && !session.isClosed()) {
                    val readBytes = recorder.read(buffer, 0, buffer.size)
                    if (readBytes > 0) {
                        if (isMutedFlag.get()) {
                            _uiState.update { it.copy(isUserSpeaking = false, inputLevel = 0f) }
                            continue
                        }
                        val rms = computePcm16Rms(buffer, readBytes)
                        _uiState.update {
                            it.copy(
                                inputLevel = rms,
                                isUserSpeaking = rms > 0.06f
                            )
                        }
                        val slice = if (readBytes == buffer.size) buffer.copyOf() else buffer.copyOf(readBytes)
                        session.sendAudioRealtime(InlineData(slice, "audio/pcm"))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppDiagnosticLogger.warn(TAG, "Captura de micrófono detenida: ${e.message}")
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
            }
        }
    }

    fun toggleMicMute() {
        val next = !isMutedFlag.get()
        isMutedFlag.set(next)
        _uiState.update {
            it.copy(
                isMicMuted = next,
                inputLevel = if (next) 0f else it.inputLevel,
                isUserSpeaking = if (next) false else it.isUserSpeaking,
                statusMessage = if (next) "Micrófono silenciado" else "Micrófono continuo activo"
            )
        }
    }

    fun sendTextNudge(prompt: String) {
        val session = liveSession ?: return
        scope.launch {
            runCatching {
                synchronized(bufferLock) {
                    isTutorTurnOpen = false
                    currentUserTurnBuffer.clear()
                    currentUserTurnBuffer.append(prompt.trim())
                }
                appendOrMergeTranscript(isUser = true, speaker = "Tú", chunk = prompt, forceNewEntry = true)
                session.send(prompt, turnComplete = true)
            }
        }
    }

    fun recordOralTurnResult(isCorrect: Boolean) {
        _uiState.update {
            it.copy(
                questionsAskedCount = it.questionsAskedCount + 1,
                correctOralCount = it.correctOralCount + if (isCorrect) 1 else 0
            )
        }
    }

    private fun mergeTranscriptionChunk(existing: String, chunk: String): String {
        if (existing.isEmpty()) return chunk.trimStart()
        val firstChar = chunk.firstOrNull()
        val lastChar = existing.lastOrNull()
        return when {
            existing.endsWith(" ") || chunk.startsWith(" ") -> (existing + chunk).trim()
            firstChar != null && firstChar in setOf('.', ',', ';', ':', '!', '?', ')', ']') -> (existing + chunk).trim()
            lastChar != null && lastChar in setOf('¿', '¡', '(') -> (existing + chunk).trim()
            else -> "$existing $chunk".trim()
        }
    }

    private fun appendChunkToBuffer(builder: StringBuilder, chunk: String) {
        val clean = chunk
        if (clean.isBlank()) return
        val merged = mergeTranscriptionChunk(builder.toString(), clean)
        builder.clear()
        builder.append(merged)
    }

    private fun appendOrMergeTranscript(
        isUser: Boolean,
        speaker: String,
        chunk: String,
        forceNewEntry: Boolean = false
    ) {
        val clean = chunk
        if (clean.isBlank()) return
        _uiState.update { state ->
            val currentList = state.transcripts.toMutableList()
            val last = currentList.lastOrNull()
            if (!forceNewEntry && last != null && last.isUser == isUser && last.speakerName == speaker) {
                val merged = mergeTranscriptionChunk(last.text, clean)
                currentList[currentList.lastIndex] = last.copy(text = merged)
            } else {
                currentList.add(
                    OralTranscriptEntry(
                        id = nextTranscriptId++,
                        isUser = isUser,
                        speakerName = speaker,
                        text = clean.trim()
                    )
                )
            }
            state.copy(transcripts = currentList.takeLast(40))
        }
    }

    private fun flushAudioTrackImmediately() {
        runCatching {
            audioTrack?.let { track ->
                track.pause()
                track.flush()
                track.play()
            }
        }
    }

    private fun computePcm16Rms(bytes: ByteArray, length: Int): Float {
        if (length < 2) return 0f
        var sumSq = 0.0
        var samples = 0
        var i = 0
        while (i + 1 < length) {
            val sample = (bytes[i].toInt() and 0xFF) or (bytes[i + 1].toInt() shl 8)
            val norm = sample / 32768.0
            sumSq += norm * norm
            samples++
            i += 2
        }
        if (samples == 0) return 0f
        return (sqrt(sumSq / samples).toFloat() * 3.5f).coerceIn(0f, 1f)
    }

    fun stopLiveExam() {
        captureJob?.cancel()
        receiveJob?.cancel()
        syncTickerJob?.cancel()
        whiteboardAnalysisJob?.cancel()
        captureJob = null
        receiveJob = null
        syncTickerJob = null
        whiteboardAnalysisJob = null
        resetTurnTrackingState()
        val sessionToClose = liveSession
        liveSession = null
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching { sessionToClose?.close() }
                cleanupAudioResources()
            }
        }
        _uiState.update {
            it.copy(
                isConnecting = false,
                isConnected = false,
                isModelSpeaking = false,
                isUserSpeaking = false,
                inputLevel = 0f,
                outputLevel = 0f,
                whiteboard = it.whiteboard.copy(
                    isWritingLive = false,
                    isRefiningStructure = false,
                    activeTypingStepText = "",
                    liveVoiceCaption = ""
                )
            )
        }
    }

    private fun cleanupAudioResources() {
        runCatching { echoCanceler?.release() }
        runCatching { noiseSuppressor?.release() }
        echoCanceler = null
        noiseSuppressor = null
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
        runCatching { audioTrack?.pause() }
        runCatching { audioTrack?.flush() }
        runCatching { audioTrack?.stop() }
        runCatching { audioTrack?.release() }
        audioTrack = null
    }

    fun release() {
        stopLiveExam()
    }
}
