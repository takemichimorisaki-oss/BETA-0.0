package com.example.model

enum class AiPersonality(
    val id: String,
    val characterName: String,
    val title: String,
    val shortRole: String,
    val subtitle: String,
    val badgeText: String,
    val voiceGenderLabel: String
) {
    STRICT_DRILL(
        id = "STRICT_DRILL",
        characterName = "Dr. Toshiro Nakamura",
        title = "Dr. Toshiro Nakamura • Catedrático exigente y directo",
        shortRole = "Buena onda/firme → duro → sarcástico",
        subtitle = "Catedrático profesional y preciso según tus PDFs. Nivel 1: buena onda pero firme (sin groserías); Nivel 2: más duro (sin groserías); Nivel 3: sin filtro y sarcástico contra el error, siempre explicando bien y comprobando que entendiste.",
        badgeText = "Dr. Toshiro",
        voiceGenderLabel = "Voz Masculina 1"
    ),
    CALM_MENTOR(
        id = "CALM_MENTOR",
        characterName = "Dra. Sofía Méndez",
        title = "Dra. Sofía Méndez • Paciente, explica paso a paso",
        shortRole = "Paciente, explica paso a paso",
        subtitle = "Docente universitaria paciente y precisa: explica paso a paso según tus PDFs, anima tu esfuerzo y comprueba que entendiste.",
        badgeText = "Dra. Sofía",
        voiceGenderLabel = "Voz Femenina 1"
    ),
    OPTIMISTIC_COACH(
        id = "OPTIMISTIC_COACH",
        characterName = "Dr. Marco Rivas",
        title = "Dr. Marco Rivas • Trucos para memorizar",
        shortRole = "Enseña con trucos para memorizar",
        subtitle = "Docente preciso y creativo: enseña con trucos para memorizar basados en tus PDFs y comprueba que entendiste. Puede fingir atragantarse con agua máx. 1 vez por sesión (desactivable).",
        badgeText = "Dr. Marco",
        voiceGenderLabel = "Voz Masculina 2"
    ),
    CLINICAL_CASES(
        id = "CLINICAL_CASES",
        characterName = "Dra. Valeria Castellanos",
        title = "Dra. Valeria Castellanos • Casos clínicos de pacientes",
        shortRole = "Enseña con casos clínicos de pacientes",
        subtitle = "Docente clínica rigurosa: enseña tus PDFs con casos clínicos inventados fieles al documento y comprueba tu razonamiento.",
        badgeText = "Dra. Valeria",
        voiceGenderLabel = "Voz Femenina 2"
    ),
    COMPETITIVE_COACH(
        id = "COMPETITIVE_COACH",
        characterName = "Dra. Camila Herrera",
        title = "Dra. Camila Herrera • Competitiva y detallista",
        shortRole = "Competitiva y detallista, sin humillar",
        subtitle = "Docente competitiva, detallista y precisa según tus PDFs: te impulsa con retos contra reloj y exige exactitud sin humillar jamás.",
        badgeText = "Dra. Camila",
        voiceGenderLabel = "Voz Femenina 3"
    ),
    KIND_PSYCHOLOGIST(
        id = "KIND_PSYCHOLOGIST",
        characterName = "Psicólogo Diego",
        title = "Psicólogo Diego • Psicólogo de apoyo",
        shortRole = "Amable • ejemplos, pausas y TCC",
        subtitle = "Tutor de IA. No diagnostica ni receta, ni reemplaza a un profesional de salud mental. Amable, con ejemplos y pausas, TCC y manejo de ansiedad/estrés; adaptado a TDAH/autismo sin pedir diagnóstico. Sin intensidades ni groserías.",
        badgeText = "Psicólogo Diego",
        voiceGenderLabel = "Voz Masculina 3"
    );

    companion object {
        fun fromId(id: String): AiPersonality = entries.firstOrNull { it.id == id } ?: STRICT_DRILL
    }
}

enum class TtsVoiceProfile(
    val id: String,
    val characterName: String,
    val title: String,
    val subtitle: String,
    val liveVoiceName: String
) {
    STRICT_TUTOR(
        id = "STRICT_TUTOR",
        characterName = "Dr. Toshiro Nakamura",
        title = "Dr. Toshiro Nakamura • Voz Masculina 1 (Firme)",
        subtitle = "Timbre masculino profesional, firme y directo",
        liveVoiceName = "Orus"
    ),
    ANALYTIC_REVIEWER(
        id = "ANALYTIC_REVIEWER",
        characterName = "Dra. Sofía Méndez",
        title = "Dra. Sofía Méndez • Voz Femenina 1 (Paciente)",
        subtitle = "Timbre femenino cálido, paciente y didáctico paso a paso",
        liveVoiceName = "Sulafat"
    ),
    RAPID_COACH(
        id = "RAPID_COACH",
        characterName = "Dr. Marco Rivas",
        title = "Dr. Marco Rivas • Voz Masculina 2 (Trucos)",
        subtitle = "Timbre masculino calmado, claro y enfocado en mnemotecnias",
        liveVoiceName = "Puck"
    ),
    CLINICAL_VOICE(
        id = "CLINICAL_VOICE",
        characterName = "Dra. Valeria Castellanos",
        title = "Dra. Valeria Castellanos • Voz Femenina 2 (Clínica)",
        subtitle = "Timbre femenino analítico para discusión de casos clínicos",
        liveVoiceName = "Aoede"
    ),
    COMPETITIVE_VOICE(
        id = "COMPETITIVE_VOICE",
        characterName = "Dra. Camila Herrera",
        title = "Dra. Camila Herrera • Voz Femenina 3 (Competitiva)",
        subtitle = "Timbre femenino ágil y motivador para retos contra reloj",
        liveVoiceName = "Kore"
    ),
    PSYCHOLOGIST_VOICE(
        id = "PSYCHOLOGIST_VOICE",
        characterName = "Psicólogo Diego",
        title = "Psicólogo Diego • Voz Masculina 3 (Amable)",
        subtitle = "Timbre masculino sereno, empático y tranquilizador",
        liveVoiceName = "Charon"
    );

    companion object {
        fun fromId(id: String): TtsVoiceProfile = entries.firstOrNull { it.id == id } ?: STRICT_TUTOR
    }
}

enum class StudyMode(val id: String, val title: String, val description: String) {
    ACTIVE_STUDY("ACTIVE_STUDY", "Recuerdo Activo", "Escribe de memoria un tema o rango de páginas; Gemini lo compara con tu PDF."),
    TUTOR_CHAT("TUTOR_CHAT", "Chat con Tutor", "Conversa sobre tus PDFs con cualquiera de los 6 tutores según su personalidad."),
    LIVE_ORAL_EXAM("LIVE_ORAL_EXAM", "Examen Oral en Vivo", "Habla continuamente por micrófono con respuesta hablada en tiempo real (Gemini Live)."),
    FLASHCARDS("FLASHCARDS", "Tarjetas NotebookLM", "Pregunta corta al frente y respuesta de 1-2 líneas atrás, con página y acceso al PDF."),
    INFINITE_EXAM("INFINITE_EXAM", "Examen Infinito", "Lotes de 25+ preguntas variadas verificadas en tu PDF. Repite más lo que fallas."),
    SMART_REVIEW("SMART_REVIEW", "Repaso Inteligente", "100% local • Conceptos vencidos y débiles priorizados por fecha de examen."),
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
    val subtitleTag: String,
    val description: String,
    val isDarkPalette: Boolean,
    val primaryHex: Long,
    val secondaryHex: Long,
    val tertiaryHex: Long,
    val surfacePreviewHex: Long
) {
    SAKURA(
        id = "SAKURA",
        title = "Japón • Sakura",
        subtitleTag = "Rosa y torii",
        description = "Blanco papel de arroz luminoso con rosa flor de cerezo e ink profundo",
        isDarkPalette = false,
        primaryHex = 0xFFBE185DL,
        secondaryHex = 0xFF9D174DL,
        tertiaryHex = 0xFFF472B6L,
        surfacePreviewHex = 0xFFFFF8FAL
    ),
    EL_SALVADOR(
        id = "EL_SALVADOR",
        title = "El Salvador • Azul y Blanco",
        subtitleTag = "Celeste y marino",
        description = "Azul cobalto tradicional con celeste pacífico y blanco claro",
        isDarkPalette = false,
        primaryHex = 0xFF0284C7L,
        secondaryHex = 0xFF1E3A8AL,
        tertiaryHex = 0xFF38BDF8L,
        surfacePreviewHex = 0xFFF0F9FFL
    ),
    MEXICO(
        id = "MEXICO",
        title = "México • 🇲🇽",
        subtitleTag = "Verde y oro",
        description = "Verde esmeralda vibrante con rojo estandarte y oro cálido",
        isDarkPalette = false,
        primaryHex = 0xFF047857L,
        secondaryHex = 0xFFDC2626L,
        tertiaryHex = 0xFFF59E0BL,
        surfacePreviewHex = 0xFFECFDF5L
    ),
    COREA(
        id = "COREA",
        title = "Corea • 🇰🇷",
        subtitleTag = "Azul, rojo y crema",
        description = "Azul taeguk, rojo real y crema tradicional de pergamino",
        isDarkPalette = false,
        primaryHex = 0xFF1D4ED8L,
        secondaryHex = 0xFFB91C1CL,
        tertiaryHex = 0xFF3B82F6L,
        surfacePreviewHex = 0xFFF8FAFCL
    ),
    CHINA(
        id = "CHINA",
        title = "China • 🇨🇳",
        subtitleTag = "Rojo imperial y oro",
        description = "Rojo bermellón dinástico con acentos dorados imperiales",
        isDarkPalette = true,
        primaryHex = 0xFFDC2626L,
        secondaryHex = 0xFFFBBF24L,
        tertiaryHex = 0xFFEF4444L,
        surfacePreviewHex = 0xFF181212L
    ),
    INDIGO(
        id = "INDIGO",
        title = "Índigo",
        subtitleTag = "Azul y crema",
        description = "Azul aizome tradicional sobre papel crema washi cálido",
        isDarkPalette = false,
        primaryHex = 0xFF1E3A8AL,
        secondaryHex = 0xFF92400EL,
        tertiaryHex = 0xFF0284C7L,
        surfacePreviewHex = 0xFFFAF4E6L
    ),
    MATCHA(
        id = "MATCHA",
        title = "Matcha",
        subtitleTag = "Verdes",
        description = "Tonos té verde matcha, bambú sereno y bosque legible",
        isDarkPalette = false,
        primaryHex = 0xFF1B5E3FL,
        secondaryHex = 0xFF3F6212L,
        tertiaryHex = 0xFF0F766EL,
        surfacePreviewHex = 0xFFF1F7F2L
    ),
    TORII(
        id = "TORII",
        title = "Torii",
        subtitleTag = "Rojo y negro",
        description = "Negro laca nocturno con rojo bermellón sagrado y oro",
        isDarkPalette = true,
        primaryHex = 0xFFEF4444L,
        secondaryHex = 0xFFFBBF24L,
        tertiaryHex = 0xFFFDA4AFL,
        surfacePreviewHex = 0xFF171012L
    ),
    KYOTO_NIGHT(
        id = "KYOTO_NIGHT",
        title = "Noche en Kioto",
        subtitleTag = "Oscura",
        description = "Azul noche profundo con faroles dorados, cian y sakura nocturno",
        isDarkPalette = true,
        primaryHex = 0xFF38BDF8L,
        secondaryHex = 0xFFFBBF24L,
        tertiaryHex = 0xFFF472B6L,
        surfacePreviewHex = 0xFF09111FL
    );

    companion object {
        fun fromId(id: String): AppColorPalette = when (id) {
            "SAKURA", "SAKURA_INDIGO" -> SAKURA
            "EL_SALVADOR" -> EL_SALVADOR
            "MEXICO" -> MEXICO
            "COREA" -> COREA
            "CHINA" -> CHINA
            "INDIGO", "SOLAR_AMBER" -> INDIGO
            "MATCHA", "JADE_SCHOLAR" -> MATCHA
            "TORII", "BUSHIDO_CRIMSON" -> TORII
            "KYOTO_NIGHT", "CYBER_DOJO" -> KYOTO_NIGHT
            else -> entries.firstOrNull { it.id == id } ?: KYOTO_NIGHT
        }
    }

    val countryTheme: CountryTheme
        get() = when (this) {
            EL_SALVADOR -> CountryTheme.EL_SALVADOR
            MEXICO -> CountryTheme.MEXICO
            COREA -> CountryTheme.KOREA
            CHINA -> CountryTheme.CHINA
            SAKURA, INDIGO, MATCHA, TORII, KYOTO_NIGHT -> CountryTheme.JAPAN
        }
}

enum class CountryTheme(
    val id: String,
    val countryName: String,
    val flagLabel: String,
    val motifSummary: String,
    val defaultPalette: AppColorPalette,
    val signatureOutfit: PenguinOutfit
) {
    JAPAN(
        id = "JAPAN",
        countryName = "Japón",
        flagLabel = "🇯🇵",
        motifSummary = "Flores de cerezo, rosa y torii",
        defaultPalette = AppColorPalette.SAKURA,
        signatureOutfit = PenguinOutfit.SAKURA_KIMONO
    ),
    EL_SALVADOR(
        id = "EL_SALVADOR",
        countryName = "El Salvador",
        flagLabel = "🇸🇻",
        motifSummary = "Volcanes, flor de izote, azul y blanco",
        defaultPalette = AppColorPalette.EL_SALVADOR,
        signatureOutfit = PenguinOutfit.EL_SALVADOR_GUAYABERA
    ),
    MEXICO(
        id = "MEXICO",
        countryName = "México",
        flagLabel = "🇲🇽",
        motifSummary = "Papel picado, cempasúchil, verde y oro",
        defaultPalette = AppColorPalette.MEXICO,
        signatureOutfit = PenguinOutfit.MEXICO_CHARRO_PONCHO
    ),
    KOREA(
        id = "KOREA",
        countryName = "Corea",
        flagLabel = "🇰🇷",
        motifSummary = "Hanok, mugunghwa y taeguk azul-rojo",
        defaultPalette = AppColorPalette.COREA,
        signatureOutfit = PenguinOutfit.KOREA_HANBOK
    ),
    CHINA(
        id = "CHINA",
        countryName = "China",
        flagLabel = "🇨🇳",
        motifSummary = "Farolillos imperiales, pagoda, rojo y oro",
        defaultPalette = AppColorPalette.CHINA,
        signatureOutfit = PenguinOutfit.CHINA_TANG_SUIT
    )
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
    val maxPdfLimit: Int = 100,
    val totalBytesUsed: Long,
    val availableDeviceBytes: Long,
    val isLowSpaceWarning: Boolean
)

enum class PenguinOutfit(
    val id: String,
    val title: String,
    val description: String,
    val costFish: Int,
    val category: WardrobeCategory = WardrobeCategory.DISFRACES_TEMATICOS
) {
    NATURAL(
        id = "NATURAL",
        title = "Apariencia Original",
        description = "Pingüinito tal cual: azul con barriguita blanca.",
        costFish = 0,
        category = WardrobeCategory.CAMISAS
    ),
    CLASSIC_DOJO(
        id = "CLASSIC_DOJO",
        title = "Kimono Dojo",
        description = "Traje blanco tradicional de entrenamiento.",
        costFish = 0,
        category = WardrobeCategory.DISFRACES_TEMATICOS
    ),
    WHITE_SCHOOL_SHIRT(
        id = "WHITE_SCHOOL_SHIRT",
        title = "Camisa Escolar",
        description = "Camisa blanca impecable con corbatín azul marino.",
        costFish = 3,
        category = WardrobeCategory.CAMISAS
    ),
    ACADEMIC_POLO(
        id = "ACADEMIC_POLO",
        title = "Camisa Polo del Campus",
        description = "Camisa polo celeste cómoda para estudiar.",
        costFish = 4,
        category = WardrobeCategory.CAMISAS
    ),
    COZY_STRIPED_SWEATER(
        id = "COZY_STRIPED_SWEATER",
        title = "Suéter Acogedor",
        description = "Suéter tejido calientito con franjas suaves.",
        costFish = 4,
        category = WardrobeCategory.SUETERES
    ),
    VARSITY_CARDIGAN(
        id = "VARSITY_CARDIGAN",
        title = "Cárdigan Universitario",
        description = "Suéter abotonado azul y crema de biblioteca.",
        costFish = 6,
        category = WardrobeCategory.SUETERES
    ),
    SCHOLAR_HOODIE(
        id = "SCHOLAR_HOODIE",
        title = "Sudadera Académica",
        description = "Sudadera azul cobalto para sesiones largas de repaso.",
        costFish = 5,
        category = WardrobeCategory.SUETERES
    ),
    ASTRONAUT_SUIT(
        id = "ASTRONAUT_SUIT",
        title = "Disfraz de Astronauta",
        description = "Traje espacial blanco con detalles azules y estrella.",
        costFish = 10,
        category = WardrobeCategory.DISFRACES_TEMATICOS
    ),
    DETECTIVE_COAT(
        id = "DETECTIVE_COAT",
        title = "Disfraz de Detective",
        description = "Gabardina beige de investigador de apuntes.",
        costFish = 9,
        category = WardrobeCategory.DISFRACES_TEMATICOS
    ),
    CHEF_COSTUME(
        id = "CHEF_COSTUME",
        title = "Disfraz de Chef de Pescado",
        description = "Filipina blanca con pañuelo rojo culinario.",
        costFish = 8,
        category = WardrobeCategory.DISFRACES_TEMATICOS
    ),
    SAMURAI_ARMOR(
        id = "SAMURAI_ARMOR",
        title = "Armadura Bushido",
        description = "Hombreras carmesí y fajín dorado de disciplina.",
        costFish = 12,
        category = WardrobeCategory.DISFRACES_TEMATICOS
    ),
    MASTER_HAORI(
        id = "MASTER_HAORI",
        title = "Haori Maestro",
        description = "Túnica ceremonial nocturna con bordes dorados.",
        costFish = 25,
        category = WardrobeCategory.DISFRACES_TEMATICOS
    ),
    SAKURA_KIMONO(
        id = "SAKURA_KIMONO",
        title = "Kimono Sakura (Japón)",
        description = "Kimono rosa cerezo con obi carmesí y pétalos de sakura.",
        costFish = 0,
        category = WardrobeCategory.DISFRACES_TEMATICOS
    ),
    EL_SALVADOR_GUAYABERA(
        id = "EL_SALVADOR_GUAYABERA",
        title = "Guayabera Azul y Blanco (El Salvador)",
        description = "Camisa festiva blanca con banda celeste cobalto tradicional.",
        costFish = 0,
        category = WardrobeCategory.DISFRACES_TEMATICOS
    ),
    MEXICO_CHARRO_PONCHO(
        id = "MEXICO_CHARRO_PONCHO",
        title = "Sarape Tricolor (México)",
        description = "Poncho tradicional verde, blanco y rojo con bordado dorado.",
        costFish = 0,
        category = WardrobeCategory.DISFRACES_TEMATICOS
    ),
    KOREA_HANBOK(
        id = "KOREA_HANBOK",
        title = "Hanbok Real (Corea)",
        description = "Túnica coreana azul taeguk con cintas rojas y bordes crema.",
        costFish = 0,
        category = WardrobeCategory.DISFRACES_TEMATICOS
    ),
    CHINA_TANG_SUIT(
        id = "CHINA_TANG_SUIT",
        title = "Traje Tang Imperial (China)",
        description = "Chaqueta bermellón ceremonial con broches y cuello dorados.",
        costFish = 0,
        category = WardrobeCategory.DISFRACES_TEMATICOS
    );

    companion object {
        fun fromId(id: String): PenguinOutfit = entries.firstOrNull { it.id == id } ?: CLASSIC_DOJO
    }
}

enum class PenguinAccessory(
    val id: String,
    val title: String,
    val description: String,
    val costFish: Int,
    val category: WardrobeCategory = WardrobeCategory.ACCESORIOS_ESPECIALES
) {
    NONE(
        id = "NONE",
        title = "Sin accesorio",
        description = "Pingüinito sin accesorios adicionales.",
        costFish = 0,
        category = WardrobeCategory.ACCESORIOS_ESPECIALES
    ),
    HEADBAND(
        id = "HEADBAND",
        title = "Cinta de Enfoque",
        description = "Cinta frontal para concentración constante.",
        costFish = 4,
        category = WardrobeCategory.GORROS
    ),
    RED_SCARF(
        id = "RED_SCARF",
        title = "Bufanda del Dojo",
        description = "Bufanda roja clásica de sensei para el estudio.",
        costFish = 6,
        category = WardrobeCategory.BUFANDAS
    ),
    ROUND_GLASSES(
        id = "ROUND_GLASSES",
        title = "Lentes de Estudio",
        description = "Lentes redondos de análisis preciso.",
        costFish = 8,
        category = WardrobeCategory.ACCESORIOS_ESPECIALES
    ),
    LOFI_HEADPHONES(
        id = "LOFI_HEADPHONES",
        title = "Audífonos de Concentración",
        description = "Audífonos celestes acolchados para estudiar en calma.",
        costFish = 7,
        category = WardrobeCategory.ACCESORIOS_ESPECIALES
    ),
    STRAW_KASA(
        id = "STRAW_KASA",
        title = "Sombrero Kasa",
        description = "Sombrero cónico tradicional de maestro peregrino.",
        costFish = 11,
        category = WardrobeCategory.SOMBREROS
    ),
    WOODEN_KATANA(
        id = "WOODEN_KATANA",
        title = "Bokken del Dojo",
        description = "Espada de madera clásica de práctica.",
        costFish = 14,
        category = WardrobeCategory.ACCESORIOS_ESPECIALES
    ),
    CALLIGRAPHY_BRUSH(
        id = "CALLIGRAPHY_BRUSH",
        title = "Pincel del Saber",
        description = "Gran pincel de tinta mística para dominar el temario.",
        costFish = 20,
        category = WardrobeCategory.ACCESORIOS_ESPECIALES
    ),
    GOLDEN_CROWN(
        id = "GOLDEN_CROWN",
        title = "Corona del Saber",
        description = "Símbolo de dominio total y excelencia.",
        costFish = 30,
        category = WardrobeCategory.SOMBREROS
    );

    companion object {
        fun fromId(id: String): PenguinAccessory = entries.firstOrNull { it.id == id } ?: NONE
    }
}

enum class PenguinReactionMood {
    IDLE,
    TAPPED,
    HAPPY_PETTED,
    FOCUSED,
    CELEBRATING,
    ENCOURAGING,
    STUDY_REMINDER,
    FED,
    GREETING,
    YAWNING,
    SLEEPING,
    WAKING_UP,
    SAD_GENTLE,
    DANCING,
    CLAPPING,
    WALKING,
    JUMPING,
    LOOKING_AT_USER,
    TALKING,
    CRYING
}

data class PenguinMascotState(
    val petName: String = "Pingüinito",
    val fishCount: Int = 5,
    val totalFishEarned: Int = 5,
    val hungerLevel: Int = 75,
    val happinessLevel: Int = 80,
    val careInteractionsCount: Int = 0,
    val lastFedTimestamp: Long = 0L,
    val equippedOutfit: PenguinOutfit = PenguinOutfit.NATURAL,
    val equippedAccessory: PenguinAccessory = PenguinAccessory.NONE,
    val equippedHat: PenguinHat = PenguinHat.NONE,
    val equippedScarf: PenguinScarf = PenguinScarf.NONE,
    val unlockedOutfits: Set<String> = setOf(PenguinOutfit.NATURAL.id, PenguinOutfit.CLASSIC_DOJO.id),
    val unlockedAccessories: Set<String> = setOf(PenguinAccessory.NONE.id),
    val unlockedHats: Set<String> = setOf(PenguinHat.NONE.id),
    val unlockedScarves: Set<String> = setOf(PenguinScarf.NONE.id),
    val studyStreakDays: Int = 0,
    val bestStreakDays: Int = 0,
    val lastStudyDayKey: String = "",
    val studyHistoryDays: Set<String> = emptySet(),
    val celebratedMilestones: Set<Int> = emptySet(),
    val lastStudyTimestamp: Long = 0L,
    val lostStreakDaysNotice: Int = 0,
    val isSleeping: Boolean = false,
    val animationAction: PenguinAnimationAction = PenguinAnimationAction.SITTING,
    val floatingMascotVisible: Boolean = true,
    val soundEnabled: Boolean = true,
    val animationsEnabled: Boolean = true,
    val reactionMood: PenguinReactionMood = PenguinReactionMood.IDLE,
    val reactionMessage: String? = null,
    val reactionNonce: Long = 0L,
    val lastRewardNotice: String? = null,
    val isAudioSpeaking: Boolean = false
) {
    val isHungry: Boolean
        get() = hungerLevel < 35

    val moodLabel: String
        get() = when {
            isAudioSpeaking || reactionMood == PenguinReactionMood.TALKING -> "Hablando contigo..."
            reactionMood == PenguinReactionMood.FOCUSED -> "Concentrado contigo en la sesión"
            reactionMood == PenguinReactionMood.HAPPY_PETTED -> "¡Súper feliz con tus mimos!"
            reactionMood == PenguinReactionMood.CRYING -> "Ánimo, en el próximo intento mejoras"
            reactionMood == PenguinReactionMood.YAWNING -> "Bostezando... ¿repasamos un poco?"
            isSleeping -> "Durmiendo tranquilito (Zzz...)"
            lostStreakDaysNotice > 0 -> "Te extrañó, pero está feliz de verte"
            hungerLevel < 30 -> "Con hambre — ¡alímentalo con 1 pez!"
            happinessLevel >= 85 && hungerLevel >= 70 -> "Muy feliz y con energía"
            happinessLevel >= 55 -> "Tranquilo acompañándote"
            else -> "Necesita un poco de cariño"
        }

    companion object {
        fun calculateLessonFishReward(gradeOutOf10: Float): Int = when {
            gradeOutOf10 >= 7.0f -> 5
            gradeOutOf10 >= 1.0f -> 1
            else -> 0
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
    val isError: Boolean = false,
    val retryPrompt: String? = null,
    val citedPdfId: Long? = null,
    val citedPage: Int? = null,
    val timestamp: Long = System.currentTimeMillis()
)

