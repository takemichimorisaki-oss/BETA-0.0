package com.example.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Junction
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(tableName = "topics")
data class TopicEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String = "",
    val colorHex: Long = 0xFF38BDF8,
    val createdAt: Long = System.currentTimeMillis(),
    val totalAttempts: Int = 0,
    val errorCount: Int = 0,
    val examDateMillis: Long? = null
)

@Entity(tableName = "pdf_documents")
data class PdfDocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val originalFileName: String,
    val localFilePath: String,
    val fileSizeBytes: Long,
    val pageCount: Int,
    val rangeStartPage: Int = 1,
    val rangeEndPage: Int = 1,
    val processedPages: Int = 0,
    val totalBatches: Int = 1,
    val completedBatches: Int = 0,
    val failedBatchIndex: Int? = null,
    val status: String = "PROCESSING",
    val statusMessage: String = "Preparando documento...",
    val isSparseOrScanned: Boolean = false,
    val lastUpdatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "pdf_topic_cross_ref",
    primaryKeys = ["pdfId", "topicId"],
    indices = [Index("topicId"), Index("pdfId")],
    foreignKeys = [
        ForeignKey(
            entity = PdfDocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["pdfId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = TopicEntity::class,
            parentColumns = ["id"],
            childColumns = ["topicId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class PdfTopicCrossRef(
    val pdfId: Long,
    val topicId: Long
)

data class PdfWithTopics(
    @Embedded val pdf: PdfDocumentEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = PdfTopicCrossRef::class,
            parentColumn = "pdfId",
            entityColumn = "topicId"
        )
    )
    val topics: List<TopicEntity>
)

@Entity(
    tableName = "pdf_chunks",
    indices = [Index("pdfId")],
    foreignKeys = [
        ForeignKey(
            entity = PdfDocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["pdfId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class PdfChunkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val pdfId: Long,
    val batchIndex: Int,
    val startPage: Int,
    val endPage: Int,
    val chapterTitle: String,
    val contentText: String,
    val aiSummary: String = "",
    val isAiIndexed: Boolean = false,
    val batchStatus: String = "PENDING",
    val failedAttempts: Int = 0,
    val lastErrorMessage: String = ""
)

@Entity(
    tableName = "study_questions",
    indices = [Index("topicId"), Index("pdfId"), Index("chunkId")]
)
data class StudyQuestionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val topicId: Long,
    val pdfId: Long?,
    val chunkId: Long?,
    val questionText: String,
    val questionType: String = "OPEN", // OPEN, MULTIPLE_CHOICE, TRUE_FALSE, FILL_BLANK, CLINICAL_CASE
    val optionsJson: String = "[]",
    val correctAnswer: String,
    val keyConcept: String,
    val sourceHint: String = "",
    val explanation: String = "",
    val sourcePage: Int? = null,
    val miniChallengePrompt: String = "",
    val miniChallengeAnswer: String = "",
    val sourceExcerpt: String = "",
    val sourceDocumentTitle: String = "",
    val isReportedBad: Boolean = false,
    val attemptCount: Int = 0,
    val errorCount: Int = 0,
    val easeFactor: Float = 2.5f,
    val intervalHours: Int = 0,
    val nextReviewAt: Long = 0L,
    val lastResult: String = "UNSEEN" // UNSEEN, CORRECT, PARTIAL, WRONG
)

@Entity(
    tableName = "error_history",
    indices = [Index("topicId"), Index("pdfId")]
)
data class ErrorHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val topicId: Long,
    val topicName: String,
    val pdfId: Long?,
    val questionId: Long?,
    val questionText: String,
    val userAnswer: String,
    val whatIsWrong: String,
    val whyIsWrong: String,
    val howToFix: String,
    val followUpQuestion: String,
    val personalityUsed: String,
    val resolved: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "study_sessions")
data class StudySessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mode: String,
    val topicNamesSummary: String,
    val totalQuestions: Int,
    val correctCount: Int,
    val scorePercent: Int,
    val failedTopicsSummary: String,
    val completedAt: Long = System.currentTimeMillis()
)

enum class ConceptType(val id: String, val label: String) {
    DEFINICION("DEFINICION", "Definición"),
    CLASIFICACION("CLASIFICACION", "Clasificación"),
    DATO_NUMERICO("DATO_NUMERICO", "Dato numérico"),
    ESTRUCTURA_ANATOMICA("ESTRUCTURA_ANATOMICA", "Estructura anatómica"),
    PROCESO("PROCESO", "Proceso"),
    RELACION("RELACION", "Relación"),
    APLICACION_CLINICA("APLICACION_CLINICA", "Aplicación clínica");

    companion object {
        fun fromRaw(raw: String): ConceptType {
            val norm = raw.trim().uppercase()
                .replace("Á", "A")
                .replace("É", "E")
                .replace("Í", "I")
                .replace("Ó", "O")
                .replace("Ú", "U")
                .replace(' ', '_')
            return when {
                "DEFINIC" in norm -> DEFINICION
                "CLASIFIC" in norm -> CLASIFICACION
                "NUMER" in norm || "DATO" in norm || "CIFRA" in norm -> DATO_NUMERICO
                "ANATOM" in norm || "ESTRUCT" in norm -> ESTRUCTURA_ANATOMICA
                "PROCES" in norm || "MECANIS" in norm -> PROCESO
                "RELAC" in norm -> RELACION
                "CLINIC" in norm || "APLICAC" in norm -> APLICACION_CLINICA
                else -> entries.firstOrNull { it.id == norm } ?: DEFINICION
            }
        }
    }
}

enum class ConceptImportance(val id: String, val label: String) {
    ALTA("ALTA", "Alta"),
    MEDIA("MEDIA", "Media"),
    BAJA("BAJA", "Baja");

    companion object {
        fun fromRaw(raw: String): ConceptImportance {
            val norm = raw.trim().uppercase()
            return when {
                "ALT" in norm || "HIGH" in norm -> ALTA
                "BAJ" in norm || "LOW" in norm -> BAJA
                else -> MEDIA
            }
        }
    }
}

enum class ConceptMasteryState(val id: String, val label: String) {
    UNSEEN("UNSEEN", "Sin ver"),
    SEEN("SEEN", "Visto"),
    MASTERED("MASTERED", "Dominado"),
    WEAK("WEAK", "Débil");

    companion object {
        fun fromId(raw: String): ConceptMasteryState =
            entries.firstOrNull { it.id.equals(raw.trim(), ignoreCase = true) } ?: UNSEEN
    }
}

@Entity(
    tableName = "concept_map",
    indices = [
        Index("pdfId"),
        Index("masteryState"),
        Index("startPage"),
        Index("nextReviewAt"),
        Index(value = ["pdfId", "conceptKey"], unique = true)
    ],
    foreignKeys = [
        ForeignKey(
            entity = PdfDocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["pdfId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class ConceptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val pdfId: Long,
    val conceptKey: String,
    val pdfSha256: String = "",
    val conceptName: String,
    val conceptType: String = ConceptType.DEFINICION.id,
    val startPage: Int,
    val endPage: Int,
    val pagesCsv: String,
    val sourceExcerpt: String,
    val importance: String = ConceptImportance.MEDIA.id,
    val relatedConceptKeysJson: String = "[]",
    val masteryState: String = ConceptMasteryState.UNSEEN.id,
    val reviewCount: Int = 0,
    val lastReviewedAt: Long = 0L,
    val nextReviewAt: Long = 0L,
    val intervalDays: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "pdf_concept_sections",
    indices = [
        Index("pdfId"),
        Index(value = ["pdfId", "sectionIndex"], unique = true)
    ],
    foreignKeys = [
        ForeignKey(
            entity = PdfDocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["pdfId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class PdfConceptSectionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val pdfId: Long,
    val sectionIndex: Int,
    val startPage: Int,
    val endPage: Int,
    val status: String = "PENDING",
    val lastErrorMessage: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

data class ConceptCoverageSummary(
    val total: Int = 0,
    val mastered: Int = 0,
    val weak: Int = 0,
    val seen: Int = 0,
    val unseen: Int = 0
) {
    fun formatSummaryLine(): String {
        return if (seen > 0) {
            "$total conceptos • $mastered dominados • $weak débiles • $seen vistos • $unseen sin ver"
        } else {
            "$total conceptos • $mastered dominados • $weak débiles • $unseen sin ver"
        }
    }

    val masteredRatio: Float
        get() = if (total <= 0) 0f else mastered.toFloat() / total.toFloat()

    val coveredRatio: Float
        get() = if (total <= 0) 0f else (total - unseen).toFloat() / total.toFloat()
}

@Entity(
    tableName = "guided_class_sections",
    indices = [
        Index("pdfId"),
        Index(value = ["pdfId", "sectionIndex", "tutorId", "startPage", "endPage"], unique = true)
    ],
    foreignKeys = [
        ForeignKey(
            entity = PdfDocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["pdfId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class GuidedClassSectionCacheEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val pdfId: Long,
    val sectionIndex: Int,
    val startPage: Int,
    val endPage: Int,
    val tutorId: String,
    val contentFingerprint: String,
    val sectionJson: String,
    val coveredConceptIdsJson: String = "[]",
    val isGapFill: Boolean = false,
    val generatedWithAi: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "guided_class_progress",
    indices = [Index("topicId")],
    foreignKeys = [
        ForeignKey(
            entity = PdfDocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["pdfId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class GuidedClassProgressEntity(
    @PrimaryKey val pdfId: Long,
    val topicId: Long,
    val activeTutorId: String,
    val usedConceptMap: Boolean = true,
    val currentSectionIndex: Int = 0,
    val totalSections: Int = 1,
    val totalConceptCount: Int = 0,
    val coveredConceptIdsJson: String = "[]",
    val completedCheckpointsJson: String = "{}",
    val completed: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "ai_response_cache",
    indices = [
        Index("featureType"),
        Index("tutorId"),
        Index("contentHash")
    ]
)
data class AiResponseCacheEntity(
    @PrimaryKey val cacheKey: String,
    val featureType: String,
    val tutorId: String,
    val profanityIntensity: Int,
    val contentHash: String,
    val responseJson: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "notebook_flashcards",
    indices = [Index("topicId"), Index("pdfId"), Index("chunkId")]
)
data class NotebookFlashcardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val topicId: Long,
    val pdfId: Long? = null,
    val chunkId: Long? = null,
    val frontQuestion: String,
    val backAnswer: String,
    val keyConcept: String = "",
    val sourcePage: Int? = null,
    val sourceHint: String = "",
    val attemptCount: Int = 0,
    val errorCount: Int = 0,
    val easeFactor: Float = 2.5f,
    val intervalHours: Int = 0,
    val nextReviewAt: Long = 0L,
    val lastResult: String = "UNSEEN", // UNSEEN, CORRECT, PARTIAL, WRONG
    val createdAt: Long = System.currentTimeMillis()
)

