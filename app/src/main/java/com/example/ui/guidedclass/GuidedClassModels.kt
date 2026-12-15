package com.example.ui.guidedclass

import com.example.model.AiPersonality
import com.example.model.TtsVoiceProfile

fun AiPersonality.toClassVoiceProfile(): TtsVoiceProfile = when (this) {
    AiPersonality.STRICT_DRILL -> TtsVoiceProfile.STRICT_TUTOR
    AiPersonality.CALM_MENTOR -> TtsVoiceProfile.ANALYTIC_REVIEWER
    AiPersonality.OPTIMISTIC_COACH -> TtsVoiceProfile.RAPID_COACH
}

fun AiPersonality.guidedClassStylePhrase(): String = when (this) {
    AiPersonality.STRICT_DRILL -> "Exigente, directo y con rigor paso a paso"
    AiPersonality.CALM_MENTOR -> "Cercana, paciente y muy clara con ejemplos"
    AiPersonality.OPTIMISTIC_COACH -> "Calmado, motivador y con analogías distintas"
}

enum class GuidedClassDiagramType(val id: String) {
    NONE("NONE"),
    FLOW_STEPS("FLOW_STEPS"),
    CONCEPT_CARDS("CONCEPT_CARDS"),
    COMPARISON_TABLE("COMPARISON_TABLE"),
    PROCESS_ARROWS("PROCESS_ARROWS");

    companion object {
        fun fromId(raw: String): GuidedClassDiagramType =
            entries.firstOrNull { it.id.equals(raw.trim(), ignoreCase = true) } ?: NONE
    }
}

data class GuidedClassDiagramNode(
    val label: String,
    val detail: String
)

data class GuidedClassTableRow(
    val left: String,
    val right: String
)

data class GuidedClassStep(
    val index: Int,
    val title: String,
    val keyIdeas: List<String> = emptyList(),
    val formulasOrRules: List<String> = emptyList(),
    val boardSummaryNote: String = "",
    val diagramType: GuidedClassDiagramType = GuidedClassDiagramType.NONE,
    val diagramTitle: String = "",
    val diagramNodes: List<GuidedClassDiagramNode> = emptyList(),
    val tableHeaders: Pair<String, String> = "Concepto" to "Detalle",
    val tableRows: List<GuidedClassTableRow> = emptyList(),
    val sourcePage1Based: Int? = null,
    val hasVisualInPdf: Boolean = false,
    val toshiroExplanation: String,
    val checkpointQuestion: String = "",
    val expectedAnswerHint: String = ""
)

data class GuidedClassPlan(
    val topicId: Long,
    val topicName: String,
    val pdfId: Long,
    val pdfTitle: String,
    val totalPages: Int,
    val steps: List<GuidedClassStep>,
    val generatedWithAi: Boolean,
    val warningBanner: String? = null,
    val instructor: AiPersonality = AiPersonality.STRICT_DRILL
)

data class GuidedClassSavedProgress(
    val pdfId: Long,
    val topicId: Long,
    val lastStepIndex: Int,
    val totalSteps: Int,
    val completed: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

data class GuidedClassPdfItem(
    val pdfId: Long,
    val title: String,
    val pageCount: Int,
    val statusLabel: String,
    val isProcessed: Boolean,
    val savedProgress: GuidedClassSavedProgress?
)

data class GuidedClassTopicItem(
    val topicId: Long,
    val name: String,
    val description: String,
    val pdfs: List<GuidedClassPdfItem>,
    val lastUsedPdfId: Long?
)

enum class ClassInteractionMode {
    NONE,
    CHECKPOINT_QUESTION,
    STUDENT_QUESTION
}

enum class ClassAnswerVerdict {
    CORRECT,
    PARTIAL,
    INCORRECT
}

data class ClassBoardOverlay(
    val isCorrection: Boolean,
    val title: String,
    val summaryText: String,
    val exampleText: String = "",
    val points: List<String> = emptyList(),
    val diagramType: GuidedClassDiagramType = GuidedClassDiagramType.NONE,
    val diagramTitle: String = "",
    val diagramNodes: List<GuidedClassDiagramNode> = emptyList(),
    val tableHeaders: Pair<String, String> = "Concepto" to "Detalle",
    val tableRows: List<GuidedClassTableRow> = emptyList()
)

data class GuidedClassAnswerEvaluation(
    val verdict: ClassAnswerVerdict,
    val spokenFeedback: String,
    val boardCorrectionTitle: String = "",
    val boardCorrectionSummary: String = "",
    val remedialExample: String = "",
    val remedialDiagramType: GuidedClassDiagramType = GuidedClassDiagramType.NONE,
    val remedialDiagramTitle: String = "",
    val remedialDiagramNodes: List<GuidedClassDiagramNode> = emptyList(),
    val remedialTableHeaders: Pair<String, String> = "Tu respuesta" to "Según el PDF",
    val remedialTableRows: List<GuidedClassTableRow> = emptyList(),
    val usedOfflineFallback: Boolean = false,
    val noticeBanner: String? = null
)

data class GuidedClassStudentQuestionReply(
    val answerText: String,
    val boardNoteTitle: String = "",
    val boardNotePoints: List<String> = emptyList(),
    val boardExample: String = "",
    val diagramType: GuidedClassDiagramType = GuidedClassDiagramType.NONE,
    val diagramTitle: String = "",
    val diagramNodes: List<GuidedClassDiagramNode> = emptyList(),
    val notInPdf: Boolean = false,
    val usedOfflineFallback: Boolean = false,
    val noticeBanner: String? = null
)
