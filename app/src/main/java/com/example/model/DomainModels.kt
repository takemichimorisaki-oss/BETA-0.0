package com.example.model

enum class TtsGender(val label: String) {
    MALE("Masculina"),
    FEMALE("Femenina")
}

enum class AiPersonality(
    val id: String,
    val characterName: String,
    val title: String,
    val subtitle: String,
    val badgeText: String,
    val voiceGenderLabel: String
) {
    STRICT_DRILL(
        id = "STRICT_DRILL",
        characterName = "Toshiro",
        title = "Toshiro • Profesor implacable",
        subtitle = "Profesor profesional, firme y muy seguro. Regaña sin filtro y con groserías contra el error cuando fallas (nivel 2 por defecto) y luego explica con claridad el porqué y lo correcto.",
        badgeText = "Toshiro",
        voiceGenderLabel = "Voz Masculina 1"
    ),
    CALM_MENTOR(
        id = "CALM_MENTOR",
        characterName = "Sofi",
        title = "Sofi • Tutora paciente",
        subtitle = "Estudiosa y paciente: explica paso a paso con ejemplos claros y comprueba que entendiste antes de avanzar. Sin groserías.",
        badgeText = "Sofi",
        voiceGenderLabel = "Voz Femenina"
    ),
    OPTIMISTIC_COACH(
        id = "OPTIMISTIC_COACH",
        characterName = "Marco",
        title = "Marco • Profesor motivacional",
        subtitle = "Calmado, paciente y alentador: anima con sinceridad, explica sin prisa y lo explica de otra forma si no entiendes. Sin groserías.",
        badgeText = "Marco",
        voiceGenderLabel = "Voz Masculina 2"
    );

    companion object {
        fun fromId(id: String): AiPersonality = entries.firstOrNull { it.id == id } ?: STRICT_DRILL
    }
}

enum class TtsVoiceProfile(
    val id: String,
    val characterName: String,
    val gender: TtsGender,
    val title: String,
    val subtitle: String,
    val pitch: Float,
    val rateMultiplier: Float,
    val liveVoiceName: String
) {
    STRICT_TUTOR(
        id = "STRICT_TUTOR",
        characterName = "Toshiro",
        gender = TtsGender.MALE,
        title = "Toshiro • Voz Masculina 1 (Firme)",
        subtitle = "Timbre masculino profesional, firme y seguro de sí mismo",
        pitch = 0.87f,
        rateMultiplier = 1.00f,
        liveVoiceName = "Orus"
    ),
    ANALYTIC_REVIEWER(
        id = "ANALYTIC_REVIEWER",
        characterName = "Sofi",
        gender = TtsGender.FEMALE,
        title = "Sofi • Voz Femenina (Paciente)",
        subtitle = "Timbre femenino cálido, paciente y didáctico paso a paso",
        pitch = 1.07f,
        rateMultiplier = 0.94f,
        liveVoiceName = "Sulafat"
    ),
    RAPID_COACH(
        id = "RAPID_COACH",
        characterName = "Marco",
        gender = TtsGender.MALE,
        title = "Marco • Voz Masculina 2 (Calmado)",
        subtitle = "Segundo timbre masculino, calmado, motivador y sin prisa",
        pitch = 0.96f,
        rateMultiplier = 0.96f,
        liveVoiceName = "Puck"
    );

    companion object {
        fun fromId(id: String): TtsVoiceProfile = entries.firstOrNull { it.id == id } ?: STRICT_TUTOR
    }
}

enum class StudyMode(val id: String, val title: String, val description: String) {
    ACTIVE_STUDY("ACTIVE_STUDY", "Recuerdo Activo", "Una pregunta a la vez con corrección estricta (a/b/c) y seguimiento."),
    TUTOR_CHAT("TUTOR_CHAT", "Chat con Tutor", "Conversa sobre tus PDFs con Toshiro, Sofi o Marco; explican según tu material y con voz."),
    LIVE_ORAL_EXAM("LIVE_ORAL_EXAM", "Examen Oral en Vivo", "Habla continuamente por micrófono con respuesta hablada en tiempo real (Gemini Live)."),
    FLASHCARDS("FLASHCARDS", "Tarjetas de Repaso", "Repaso espaciado por tema con 3 niveles (No la sabía, Dudé, La sabía)."),
    EXAM_SIMULATION("EXAM_SIMULATION", "Simulacro de Examen", "Evaluación sin pistas con nota final y lista de temas fallados.");

    companion object {
        fun fromId(id: String): StudyMode = entries.firstOrNull { it.id == id } ?: ACTIVE_STUDY
    }
}

enum class FlashcardRating(
    val id: String,
    val label: String,
    val shortHint: String
) {
    DID_NOT_KNOW("DID_NOT_KNOW", "No la sabía", "Vuelve pronto"),
    HESITATED("HESITATED", "Dudé", "Reforzar antes"),
    KNEW_IT("KNEW_IT", "La sabía", "Espaciar más")
}

data class TopicFlashcardDeckSummary(
    val topicId: Long,
    val topicName: String,
    val totalCards: Int,
    val dueNowCount: Int,
    val failedCount: Int,
    val hesitatedCount: Int,
    val masteredCount: Int,
    val errorRatePercent: Int
)

data class StudyPlanDay(
    val dateKey: String,
    val dayMillis: Long,
    val dayTitle: String,
    val subtitle: String,
    val focusTopicIds: List<Long>,
    val focusTopicNames: List<String>,
    val recommendedFlashcards: Int,
    val recommendedQuestions: Int,
    val estimatedMinutes: Int,
    val recommendedMode: StudyMode,
    val reasonSummary: String,
    val isCompleted: Boolean,
    val isExamDay: Boolean = false
)

data class StudyPlanOverview(
    val examTitle: String = "Próximo examen",
    val examDateMillis: Long? = null,
    val daysRemaining: Int? = null,
    val dailyTargetMinutes: Int = 45,
    val totalDueCards: Int = 0,
    val totalFailedCards: Int = 0,
    val deckSummaries: List<TopicFlashcardDeckSummary> = emptyList(),
    val scheduleDays: List<StudyPlanDay> = emptyList()
)

enum class PdfStatus(val id: String, val label: String) {
    INDEXED("INDEXED", "Indexado completo"),
    PARTIAL("PARTIAL", "Progreso parcial"),
    PAUSED_RETRY("PAUSED_RETRY", "Lote pausado"),
    LOCAL_TEXT_ONLY("LOCAL_TEXT_ONLY", "Texto local sin conexión"),
    PROCESSING("PROCESSING", "Procesando lotes"),
    ERROR("ERROR", "Requiere atención");

    companion object {
        fun fromId(id: String): PdfStatus = entries.firstOrNull { it.id == id } ?: LOCAL_TEXT_ONLY
    }
}

enum class AppColorPalette(
    val id: String,
    val title: String,
    val description: String,
    val primaryHex: Long,
    val secondaryHex: Long,
    val tertiaryHex: Long
) {
    CYBER_DOJO(
        id = "CYBER_DOJO",
        title = "Dojo Nocturno Cyan",
        description = "Azul medianoche con cian eléctrico y dorado",
        primaryHex = 0xFF38BDF8L,
        secondaryHex = 0xFFF59E0BL,
        tertiaryHex = 0xFFF43F5EL
    ),
    BUSHIDO_CRIMSON(
        id = "BUSHIDO_CRIMSON",
        title = "Carmesí Bushido",
        description = "Contraste carmesí intenso con oro y grafito",
        primaryHex = 0xFFF43F5EL,
        secondaryHex = 0xFFFBBF24L,
        tertiaryHex = 0xFF38BDF8L
    ),
    JADE_SCHOLAR(
        id = "JADE_SCHOLAR",
        title = "Esmeralda Jade",
        description = "Verde jade de enfoque con menta y turquesa",
        primaryHex = 0xFF10B981L,
        secondaryHex = 0xFF38BDF8L,
        tertiaryHex = 0xFFF59E0BL
    ),
    SOLAR_AMBER(
        id = "SOLAR_AMBER",
        title = "Ámbar Solar",
        description = "Energía cálida en ámbar dorado y coral",
        primaryHex = 0xFFF59E0BL,
        secondaryHex = 0xFFFB7185L,
        tertiaryHex = 0xFF38BDF8L
    ),
    SAKURA_INDIGO(
        id = "SAKURA_INDIGO",
        title = "Índigo Sakura",
        description = "Violeta índigo con acentos rosa sakura",
        primaryHex = 0xFFA855F7L,
        secondaryHex = 0xFFF472B6L,
        tertiaryHex = 0xFF38BDF8L
    );

    companion object {
        fun fromId(id: String): AppColorPalette = entries.firstOrNull { it.id == id } ?: CYBER_DOJO
    }
}

data class EvaluationFeedback(
    val isCorrect: Boolean,
    val isPartial: Boolean,
    val scorePercent: Int,
    val whatIsWrong: String,
    val whyIsWrong: String,
    val howToFix: String,
    val followUpQuestion: String,
    val senseiComment: String,
    val missingMaterialInfo: Boolean = false,
    val usedOfflineFallback: Boolean = false
)

data class DiagramNode(
    val id: String,
    val title: String,
    val detail: String,
    val role: String
)

data class ComparisonItem(
    val aspect: String,
    val wrongOrCommonMistake: String,
    val correctConcept: String
)

data class InteractiveVideoStep(
    val stepNumber: Int,
    val title: String,
    val narration: String,
    val visualHighlight: String,
    val checkpointQuestion: String,
    val checkpointOptions: List<String>,
    val correctOptionIndex: Int,
    val remedialBranchExplanation: String,
    val masteryBranchTip: String
)

data class InteractiveVisualGuide(
    val title: String,
    val conceptSummary: String,
    val diagramNodes: List<DiagramNode>,
    val comparisonRows: List<ComparisonItem>,
    val videoSteps: List<InteractiveVideoStep>,
    val usedOfflineFallback: Boolean = false
)

enum class PdfQueueStatus(val label: String) {
    COPYING("Copiando archivo"),
    QUEUED("En cola"),
    PROCESSING("Procesando lotes"),
    RETRYING("Reintentando"),
    COMPLETED("Completado"),
    PAUSED("Lote pausado"),
    FAILED("Error")
}

data class PdfBatchProgress(
    val pdfId: Long,
    val currentBatch: Int,
    val totalBatches: Int,
    val message: String,
    val isRetrying: Boolean = false,
    val retryAttempt: Int = 0
)

data class StorageStats(
    val pdfCount: Int,
    val maxPdfLimit: Int = 50,
    val totalBytesUsed: Long,
    val availableDeviceBytes: Long,
    val isLowSpaceWarning: Boolean
)

enum class PenguinOutfit(
    val id: String,
    val title: String,
    val description: String,
    val costFish: Int
) {
    CLASSIC_DOJO(
        id = "CLASSIC_DOJO",
        title = "Kimono Dojo",
        description = "Traje blanco tradicional de entrenamiento.",
        costFish = 0
    ),
    SCHOLAR_HOODIE(
        id = "SCHOLAR_HOODIE",
        title = "Sudadera Académica",
        description = "Sudadera azul cobalto para sesiones largas de repaso.",
        costFish = 5
    ),
    SAMURAI_ARMOR(
        id = "SAMURAI_ARMOR",
        title = "Armadura Bushido",
        description = "Hombreras carmesí y fajín dorado de disciplina.",
        costFish = 12
    ),
    MASTER_HAORI(
        id = "MASTER_HAORI",
        title = "Haori Maestro",
        description = "Túnica ceremonial nocturna con bordes dorados.",
        costFish = 25
    );

    companion object {
        fun fromId(id: String): PenguinOutfit = entries.firstOrNull { it.id == id } ?: CLASSIC_DOJO
    }
}

enum class PenguinAccessory(
    val id: String,
    val title: String,
    val description: String,
    val costFish: Int
) {
    NONE(
        id = "NONE",
        title = "Sin accesorio",
        description = "Pingüi sin accesorios adicionales.",
        costFish = 0
    ),
    HEADBAND(
        id = "HEADBAND",
        title = "Cinta de Enfoque",
        description = "Cinta frontal para concentración constante.",
        costFish = 4
    ),
    RED_SCARF(
        id = "RED_SCARF",
        title = "Bufanda del Dojo",
        description = "Bufanda roja clásica de sensei para el estudio.",
        costFish = 6
    ),
    ROUND_GLASSES(
        id = "ROUND_GLASSES",
        title = "Lentes de Estudio",
        description = "Lentes redondos de análisis preciso.",
        costFish = 8
    ),
    STRAW_KASA(
        id = "STRAW_KASA",
        title = "Sombrero Kasa",
        description = "Sombrero cónico tradicional de maestro peregrino.",
        costFish = 11
    ),
    WOODEN_KATANA(
        id = "WOODEN_KATANA",
        title = "Bokken del Dojo",
        description = "Espada de madera clásica de práctica.",
        costFish = 14
    ),
    CALLIGRAPHY_BRUSH(
        id = "CALLIGRAPHY_BRUSH",
        title = "Pincel del Saber",
        description = "Gran pincel de tinta mística para dominar el temario.",
        costFish = 20
    ),
    GOLDEN_CROWN(
        id = "GOLDEN_CROWN",
        title = "Corona del Saber",
        description = "Símbolo de dominio total y excelencia.",
        costFish = 30
    );

    companion object {
        fun fromId(id: String): PenguinAccessory = entries.firstOrNull { it.id == id } ?: NONE
    }
}

enum class PenguinReactionMood {
    IDLE,
    TAPPED,
    CELEBRATING,
    ENCOURAGING,
    STUDY_REMINDER,
    FED
}

data class PenguinMascotState(
    val petName: String = "Pingüi",
    val fishCount: Int = 5,
    val totalFishEarned: Int = 5,
    val hungerLevel: Int = 75,
    val happinessLevel: Int = 80,
    val careInteractionsCount: Int = 0,
    val lastFedTimestamp: Long = 0L,
    val equippedOutfit: PenguinOutfit = PenguinOutfit.CLASSIC_DOJO,
    val equippedAccessory: PenguinAccessory = PenguinAccessory.NONE,
    val unlockedOutfits: Set<String> = setOf(PenguinOutfit.CLASSIC_DOJO.id),
    val unlockedAccessories: Set<String> = setOf(PenguinAccessory.NONE.id),
    val studyStreakDays: Int = 0,
    val lastStudyDayKey: String = "",
    val reactionMood: PenguinReactionMood = PenguinReactionMood.IDLE,
    val reactionMessage: String? = null,
    val reactionNonce: Long = 0L,
    val lastRewardNotice: String? = null
) {
    val isHungry: Boolean
        get() = hungerLevel < 35

    val moodLabel: String
        get() = when {
            hungerLevel < 30 -> "Con hambre — ¡alímentalo con 1 pez!"
            happinessLevel >= 85 && hungerLevel >= 70 -> "Muy feliz y con energía"
            happinessLevel >= 55 -> "Tranquilo acompañándote"
            else -> "Necesita un poco de cariño"
        }

    companion object {
        fun calculateLessonFishReward(gradeOutOf10: Float): Int = when {
            gradeOutOf10 >= 7.0f -> 5
            gradeOutOf10 > 5.0f -> 3
            else -> 2
        }
    }
}

data class TutorChatMessage(
    val id: String,
    val isUser: Boolean,
    val speakerName: String,
    val personality: AiPersonality,
    val text: String,
    val missingMaterialInfo: Boolean = false,
    val usedOfflineFallback: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)

