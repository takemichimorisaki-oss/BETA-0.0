package com.example.ui.freerecall

import com.example.data.local.PdfWithTopics
import com.example.data.local.TopicEntity
import com.example.model.AiPersonality

enum class FreeRecallPhase {
    SELECT_FRAGMENT,
    WRITE_MEMORY,
    RESULTS,
    FOLLOW_UP_QUESTIONS,
    COMPLETED
}

enum class FreeRecallSelectionMode(val label: String) {
    BY_TOPIC("Por tema"),
    BY_PAGE_RANGE("Rango de páginas")
}

data class FreeRecallSectionOption(
    val key: String,
    val label: String,
    val startPage: Int,
    val endPage: Int,
    val topicId: Long? = null
)

data class FreeRecallPageBlock(
    val pageNumber: Int,
    val text: String
)

data class FreeRecallFragment(
    val pdfId: Long,
    val documentTitle: String,
    val startPage: Int,
    val endPage: Int,
    val topicId: Long?,
    val topicName: String,
    val selectionLabel: String,
    val pageBlocks: List<FreeRecallPageBlock>,
    val formattedTextForAi: String,
    val matchedConceptIds: List<Long>,
    val isTruncated: Boolean = false
) {
    val pageRangeLabel: String
        get() = if (startPage == endPage) "Pág. $startPage" else "Págs. $startPage–$endPage"
}

data class FreeRecallPoint(
    val text: String,
    val documentTitle: String,
    val page: Int,
    val quote: String = ""
) {
    val citationLabel: String
        get() = if (page > 0) "$documentTitle • Pág. $page" else documentTitle
}

data class FreeRecallFollowUpQuestion(
    val id: Int,
    val questionText: String,
    val expectedAnswer: String,
    val sourceDocumentTitle: String,
    val sourcePage: Int,
    val sourceQuote: String,
    val targetIssue: String
) {
    val citationLabel: String
        get() = if (sourcePage > 0) "$sourceDocumentTitle • Pág. $sourcePage" else sourceDocumentTitle
}

data class FreeRecallComparisonResult(
    val gradeOutOf10: Int,
    val summaryFeedback: String,
    val correctPoints: List<FreeRecallPoint>,
    val incompletePoints: List<FreeRecallPoint>,
    val errorPoints: List<FreeRecallPoint>,
    val forgottenPoints: List<FreeRecallPoint>,
    val followUpQuestions: List<FreeRecallFollowUpQuestion>,
    val documentTitle: String,
    val pageRangeLabel: String,
    val pdfId: Long,
    val primaryTopicId: Long?,
    val primaryTopicName: String
) {
    val fishEarned: Int
        get() = calculateFishForGrade(gradeOutOf10)

    val hasIssues: Boolean
        get() = errorPoints.isNotEmpty() || forgottenPoints.isNotEmpty() || incompletePoints.isNotEmpty()

    val questionsToAsk: List<FreeRecallFollowUpQuestion>
        get() = if (hasIssues) followUpQuestions.take(3) else emptyList()

    val totalEvaluatedPoints: Int
        get() = (correctPoints.size + incompletePoints.size + errorPoints.size + forgottenPoints.size)
            .coerceAtLeast(1)

    companion object {
        fun calculateFishForGrade(gradeOutOf10: Int): Int =
            if (gradeOutOf10.coerceIn(1, 10) >= 7) 5 else 1
    }
}

enum class FreeRecallFollowUpVerdict(val label: String) {
    CORRECT("Bien recordado"),
    PARTIAL("Parcial — revisa la cita"),
    INCORRECT("Incorrecto — repásalo")
}

data class FreeRecallFollowUpResult(
    val question: FreeRecallFollowUpQuestion,
    val userAnswer: String,
    val verdict: FreeRecallFollowUpVerdict,
    val feedback: String,
    val isCorrect: Boolean
)

data class FreeRecallUiState(
    val phase: FreeRecallPhase = FreeRecallPhase.SELECT_FRAGMENT,
    val isLoadingLibrary: Boolean = true,
    val pdfs: List<PdfWithTopics> = emptyList(),
    val selectedPdfId: Long? = null,
    val selectionMode: FreeRecallSelectionMode = FreeRecallSelectionMode.BY_TOPIC,
    val availableTopicsForPdf: List<TopicEntity> = emptyList(),
    val selectedTopicId: Long? = null,
    val availableSectionsForPdf: List<FreeRecallSectionOption> = emptyList(),
    val selectedSectionKey: String? = null,
    val rangeStartPageText: String = "1",
    val rangeEndPageText: String = "5",
    val validationError: String? = null,
    val activeFragment: FreeRecallFragment? = null,
    val userMemoryText: String = "",
    val isComparing: Boolean = false,
    val compareStatusText: String = "",
    val compareError: String? = null,
    val comparisonResult: FreeRecallComparisonResult? = null,
    val followUpIndex: Int = 0,
    val followUpAnswerText: String = "",
    val followUpCurrentResult: FreeRecallFollowUpResult? = null,
    val followUpResults: List<FreeRecallFollowUpResult> = emptyList(),
    val savedToStats: Boolean = false,
    val savedErrorsCount: Int = 0,
    val savedSpacedConceptsCount: Int = 0,
    val savedFishBalance: Int? = null,
    val saveAttemptId: String = "",
    val personality: AiPersonality = AiPersonality.STRICT_DRILL,
    val isOnline: Boolean = true
) {
    val selectedPdf: PdfWithTopics?
        get() = pdfs.firstOrNull { it.pdf.id == selectedPdfId }

    val activeFollowUpQuestion: FreeRecallFollowUpQuestion?
        get() = comparisonResult?.questionsToAsk?.getOrNull(followUpIndex)

    val hasMoreFollowUpQuestions: Boolean
        get() {
            val total = comparisonResult?.questionsToAsk?.size ?: 0
            return followUpIndex + 1 < total
        }
}
