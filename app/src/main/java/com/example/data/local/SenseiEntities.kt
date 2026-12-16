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
    val errorCount: Int = 0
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
    val questionType: String = "OPEN", // OPEN or MULTIPLE_CHOICE
    val optionsJson: String = "[]",
    val correctAnswer: String,
    val keyConcept: String,
    val sourceHint: String = "",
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
