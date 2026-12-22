package com.example.ui.guidedclass

import com.example.data.local.ConceptEntity
import com.example.model.AiPersonality

fun AiPersonality.guidedClassStylePhrase(): String = when (this) {
    AiPersonality.STRICT_DRILL -> "Catedrático exigente y directo"
    AiPersonality.CALM_MENTOR -> "Paciente, explica paso a paso"
    AiPersonality.OPTIMISTIC_COACH -> "Enseña con trucos para memorizar"
    AiPersonality.CLINICAL_CASES -> "Enseña con casos clínicos de pacientes"
    AiPersonality.COMPETITIVE_COACH -> "Competitiva y motivadora, retos contra reloj"
    AiPersonality.KIND_PSYCHOLOGIST -> "Amable, ejemplos de la vida diaria y sin regañar"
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

data class GuidedClassConceptDetail(
    val conceptId: Long = 0L,
    val conceptName: String,
    val definition: String,
    val whyItMatters: String = "",
    val relationToPrevious: String = "",
    val exactData: String = "",
    val pageCitation: String = ""
)

data class GuidedClassCheckpointItem(
    val question: String,
    val expectedAnswerHint: String,
    val conceptNames: List<String> = emptyList(),
    val sourceCitation: String = "",
    val alternateExample: String = "",
    val hintText: String = ""
)

data class ClosingClassSummary(
    val summaryPoints: List<String>,
    val finalQuestions: List<GuidedClassCheckpointItem>,
    val generatedWithAi: Boolean = false
)

data class GuidedClassSectionBlueprint(
    val sectionIndex: Int,
    val startPage: Int,
    val endPage: Int,
    val title: String,
    val targetConcepts: List<ConceptEntity> = emptyList(),
    val isGapFill: Boolean = false
)

data class GuidedClassCoverageReport(
    val totalConcepts: Int,
    val coveredInClassCount: Int,
    val masteredByUserCount: Int,
    val weakByUserCount: Int,
    val seenByUserCount: Int,
    val unseenByUserCount: Int,
    val generalTopicSummary: String,
    val missingConceptNames: List<String> = emptyList(),
    val usedConceptMap: Boolean = true
) {
    val coveragePercent: Int
        get() = if (totalConcepts <= 0) 100 else ((coveredInClassCount * 100) / totalConcepts).coerceIn(0, 100)
}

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
    val expectedAnswerHint: String = "",
    val startPage1Based: Int = sourcePage1Based ?: 1,
    val endPage1Based: Int = sourcePage1Based ?: 1,
    val sectionObjective: String = "",
    val conceptExplanations: List<GuidedClassConceptDetail> = emptyList(),
    val exactFactsAndNumbers: List<String> = emptyList(),
    val clinicalExampleOrAnalogy: String = "",
    val commonMistake: String = "",
    val mnemonicRule: String = "",
    val mustRemember: List<String> = emptyList(),
    val checkpoints: List<GuidedClassCheckpointItem> = emptyList(),
    val targetConceptIds: List<Long> = emptyList(),
    val isGapFillSection: Boolean = false,
    val isSectionLoaded: Boolean = true,
    val loadedTutorId: String = ""
) {
    fun effectiveCheckpoints(): List<GuidedClassCheckpointItem> {
        if (checkpoints.isNotEmpty()) return checkpoints
        if (checkpointQuestion.isNotBlank()) {
            return listOf(
                GuidedClassCheckpointItem(
                    question = checkpointQuestion,
                    expectedAnswerHint = expectedAnswerHint,
                    sourceCitation = boardSummaryNote.removePrefix("Fuente:").trim()
                )
            )
        }
        return emptyList()
    }
}

data class GuidedClassPlan(
    val topicId: Long,
    val topicName: String,
    val pdfId: Long,
    val pdfTitle: String,
    val totalPages: Int,
    val steps: List<GuidedClassStep>,
    val generatedWithAi: Boolean,
    val warningBanner: String? = null,
    val instructor: AiPersonality = AiPersonality.STRICT_DRILL,
    val blueprints: List<GuidedClassSectionBlueprint> = emptyList(),
    val totalConceptCount: Int = 0,
    val usedConceptMap: Boolean = false,
    val contentFingerprint: String = "",
    val priorKnowledgeLevel: PriorKnowledgeLevel = PriorKnowledgeLevel.SKIMMED
)

data class GuidedClassSavedProgress(
    val pdfId: Long,
    val topicId: Long,
    val lastStepIndex: Int,
    val totalSteps: Int,
    val completed: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
    val coveredConceptsCount: Int = 0,
    val totalConceptsCount: Int = 0,
    val activeTutorId: String = AiPersonality.STRICT_DRILL.id
)

data class GuidedClassPdfItem(
    val pdfId: Long,
    val title: String,
    val pageCount: Int,
    val statusLabel: String,
    val isProcessed: Boolean,
    val savedProgress: GuidedClassSavedProgress?,
    val conceptMapCount: Int = 0
)

data class GuidedClassTopicItem(
    val topicId: Long,
    val name: String,
    val description: String,
    val pdfs: List<GuidedClassPdfItem>,
    val lastUsedPdfId: Long?
)

data class MissingConceptMapPrompt(
    val topic: GuidedClassTopicItem,
    val pdf: GuidedClassPdfItem
)

data class PendingTutorSwitchConfirmation(
    val newTutor: AiPersonality,
    val sectionIndex: Int,
    val sectionTitle: String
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
    val noticeBanner: String? = null,
    val alternateExample: String = "",
    val hintText: String = "",
    val revealedAnswerText: String = "",
    val isMaxRetriesReveal: Boolean = false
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
