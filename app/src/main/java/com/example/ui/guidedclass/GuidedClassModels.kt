package com.example.ui.guidedclass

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
    val toshiroExplanation: String
)

data class GuidedClassPlan(
    val topicId: Long,
    val topicName: String,
    val pdfId: Long,
    val pdfTitle: String,
    val totalPages: Int,
    val steps: List<GuidedClassStep>,
    val generatedWithAi: Boolean,
    val warningBanner: String? = null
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
