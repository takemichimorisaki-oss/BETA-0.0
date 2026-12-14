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
        title = "Toshiro • Evaluador implacable",
        subtitle = "Extremadamente estricto, severo y sin censura: regaña con lenguaje fuerte ante errores y exige corrección inmediata.",
        badgeText = "Toshiro",
        voiceGenderLabel = "Voz Masculina 1"
    ),
    CALM_MENTOR(
        id = "CALM_MENTOR",
        characterName = "Sofi",
        title = "Sofi • Tutora paciente",
        subtitle = "Metódica y pedagógica: explica paso a paso y refuerza los conceptos base sin presionar.",
        badgeText = "Sofi",
        voiceGenderLabel = "Voz Femenina"
    ),
    OPTIMISTIC_COACH(
        id = "OPTIMISTIC_COACH",
        characterName = "Marco",
        title = "Marco • Compañero optimista",
        subtitle = "Motivador y ágil: valida aciertos reales sin exagerar y empuja a resolver lo pendiente.",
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
        title = "Toshiro • Voz Masculina 1 (Severa)",
        subtitle = "Timbre masculino firme y severo, directo al punto",
        pitch = 0.87f,
        rateMultiplier = 1.00f,
        liveVoiceName = "Orus"
    ),
    ANALYTIC_REVIEWER(
        id = "ANALYTIC_REVIEWER",
        characterName = "Sofi",
        gender = TtsGender.FEMALE,
        title = "Sofi • Voz Femenina (Clara)",
        subtitle = "Timbre femenino cálido, pausado y didáctico",
        pitch = 1.07f,
        rateMultiplier = 0.94f,
        liveVoiceName = "Sulafat"
    ),
    RAPID_COACH(
        id = "RAPID_COACH",
        characterName = "Marco",
        gender = TtsGender.MALE,
        title = "Marco • Voz Masculina 2 (Ágil)",
        subtitle = "Segundo timbre masculino, enérgico y ágil",
        pitch = 0.98f,
        rateMultiplier = 1.08f,
        liveVoiceName = "Puck"
    );

    companion object {
        fun fromId(id: String): TtsVoiceProfile = entries.firstOrNull { it.id == id } ?: STRICT_TUTOR
    }
}

enum class StudyMode(val id: String, val title: String, val description: String) {
    ACTIVE_STUDY("ACTIVE_STUDY", "Recuerdo Activo", "Una pregunta a la vez con corrección estricta (a/b/c) y seguimiento."),
    LIVE_ORAL_EXAM("LIVE_ORAL_EXAM", "Examen Oral en Vivo", "Habla continuamente por micrófono con respuesta hablada en tiempo real (Gemini Live)."),
    FLASHCARDS("FLASHCARDS", "Tarjetas de Repaso", "Repaso rápido 100% sin conexión priorizando conceptos fallados."),
    EXAM_SIMULATION("EXAM_SIMULATION", "Simulacro de Examen", "Evaluación sin pistas con nota final y lista de temas fallados.");

    companion object {
        fun fromId(id: String): StudyMode = entries.firstOrNull { it.id == id } ?: ACTIVE_STUDY
    }
}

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

data class AuthUserState(
    val isSignedIn: Boolean = false,
    val isGuestMode: Boolean = false,
    val hasChosenSessionMode: Boolean = false,
    val uid: String? = null,
    val displayName: String = "Estudiante Invitado",
    val email: String? = null,
    val isAuthBusy: Boolean = false,
    val isSyncingCloud: Boolean = false,
    val authError: String? = null
)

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
    ROUND_GLASSES(
        id = "ROUND_GLASSES",
        title = "Lentes de Estudio",
        description = "Lentes redondos de análisis preciso.",
        costFish = 8
    ),
    WOODEN_KATANA(
        id = "WOODEN_KATANA",
        title = "Bokken del Dojo",
        description = "Espada de madera clásica de práctica.",
        costFish = 14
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

data class PenguinMascotState(
    val fishCount: Int = 5,
    val totalFishEarned: Int = 5,
    val hungerLevel: Int = 75,
    val happinessLevel: Int = 80,
    val lastFedTimestamp: Long = 0L,
    val equippedOutfit: PenguinOutfit = PenguinOutfit.CLASSIC_DOJO,
    val equippedAccessory: PenguinAccessory = PenguinAccessory.NONE,
    val unlockedOutfits: Set<String> = setOf(PenguinOutfit.CLASSIC_DOJO.id),
    val unlockedAccessories: Set<String> = setOf(PenguinAccessory.NONE.id),
    val lastRewardNotice: String? = null
) {
    val moodLabel: String
        get() = when {
            hungerLevel < 30 -> "Con hambre — ¡alímentalo con 1 pez!"
            happinessLevel >= 85 && hungerLevel >= 70 -> "Muy feliz y con energía"
            happinessLevel >= 55 -> "Tranquilo acompañándote"
            else -> "Necesita un poco de cariño"
        }
}
