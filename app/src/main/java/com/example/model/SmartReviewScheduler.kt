package com.example.model

import com.example.data.local.ConceptEntity
import com.example.data.local.ConceptMasteryState
import com.example.data.local.NotebookFlashcardEntity
import com.example.data.local.PdfTopicCrossRef
import com.example.data.local.StudyQuestionEntity
import com.example.data.local.TopicEntity
import java.util.Calendar
import java.util.concurrent.TimeUnit

data class ConceptReviewScheduleUpdate(
    val nextMasteryState: ConceptMasteryState,
    val nextIntervalDays: Int,
    val nextReviewAtMillis: Long
)

data class TopicSmartReviewSummary(
    val topicId: Long,
    val topicName: String,
    val examDateMillis: Long?,
    val daysUntilExam: Int?,
    val dueConcepts: List<ConceptEntity>,
    val weakDueCount: Int,
    val savedQuestionsCount: Int,
    val savedFlashcardsCount: Int,
    val urgencyScore: Int
) {
    val dueCount: Int get() = dueConcepts.size
    val totalSavedItems: Int get() = savedQuestionsCount + savedFlashcardsCount
}

data class SmartReviewReminderSettings(
    val enabled: Boolean = false,
    val hour: Int = 19,
    val minute: Int = 0
) {
    fun formattedTime(): String = "%02d:%02d".format(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
}

/**
 * 100% local spaced-repetition scheduler for concept_map concepts.
 * Exact interval ladder: 1, 3, 7, 14, and 30 days on correct answer; resets to 1 day on failure.
 * Topics with closer optional exam dates receive strong priority boost for their weak concepts.
 */
object SmartReviewScheduler {

    val INTERVAL_LADDER_DAYS: List<Int> = listOf(1, 3, 7, 14, 30)
    const val DAY_MS: Long = 86_400_000L

    fun computeNextSchedule(
        currentIntervalDays: Int,
        isCorrect: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ): ConceptReviewScheduleUpdate {
        if (!isCorrect) {
            return ConceptReviewScheduleUpdate(
                nextMasteryState = ConceptMasteryState.WEAK,
                nextIntervalDays = 1,
                nextReviewAtMillis = nowMillis + DAY_MS
            )
        }
        val nextDays = when {
            currentIntervalDays < 1 -> 1
            currentIntervalDays < 3 -> 3
            currentIntervalDays < 7 -> 7
            currentIntervalDays < 14 -> 14
            currentIntervalDays < 30 -> 30
            else -> 30
        }
        return ConceptReviewScheduleUpdate(
            nextMasteryState = ConceptMasteryState.MASTERED,
            nextIntervalDays = nextDays,
            nextReviewAtMillis = nowMillis + nextDays * DAY_MS
        )
    }

    fun endOfDayMillis(nowMillis: Long = System.currentTimeMillis()): Long {
        return Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis
    }

    fun startOfDayMillis(millis: Long): Long {
        return Calendar.getInstance().apply {
            timeInMillis = millis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    fun computeDaysUntilExam(examDateMillis: Long?, nowMillis: Long = System.currentTimeMillis()): Int? {
        if (examDateMillis == null || examDateMillis <= 0L) return null
        val diff = startOfDayMillis(examDateMillis) - startOfDayMillis(nowMillis)
        return TimeUnit.MILLISECONDS.toDays(diff).toInt()
    }

    fun isConceptDueToday(concept: ConceptEntity, endOfTodayMs: Long): Boolean {
        return concept.nextReviewAt <= endOfTodayMs
    }

    fun formatIntervalBadge(concept: ConceptEntity): String = when {
        concept.masteryState == ConceptMasteryState.WEAK.id -> if (concept.intervalDays > 0) "Débil • ${concept.intervalDays}d" else "Débil"
        concept.intervalDays > 0 -> "${concept.intervalDays}d"
        concept.masteryState == ConceptMasteryState.UNSEEN.id -> "Nuevo"
        else -> "Pendiente"
    }

    /**
     * Computes topic urgency score:
     * closer exam date dramatically boosts priority for weak concepts so the student reviews
     * the most critical material first.
     */
    fun computeUrgencyScore(
        dueCount: Int,
        weakDueCount: Int,
        daysUntilExam: Int?
    ): Int {
        if (dueCount <= 0 && weakDueCount <= 0) return 0
        val examBoost = when {
            daysUntilExam == null -> 0
            daysUntilExam <= 0 -> 100
            daysUntilExam <= 1 -> 85
            daysUntilExam <= 3 -> 70
            daysUntilExam <= 7 -> 45
            daysUntilExam <= 14 -> 25
            daysUntilExam <= 30 -> 10
            else -> 2
        }
        val weakWeight = if (daysUntilExam != null && daysUntilExam <= 7) weakDueCount * 12 else weakDueCount * 4
        return examBoost + weakWeight + dueCount
    }

    fun groupPendingConceptsByTopic(
        topics: List<TopicEntity>,
        concepts: List<ConceptEntity>,
        crossRefs: List<PdfTopicCrossRef>,
        savedQuestions: List<StudyQuestionEntity>,
        savedFlashcards: List<NotebookFlashcardEntity>,
        nowMillis: Long = System.currentTimeMillis()
    ): List<TopicSmartReviewSummary> {
        val endOfToday = endOfDayMillis(nowMillis)
        val pdfToTopics = crossRefs.groupBy({ it.pdfId }, { it.topicId })
        val qByTopic = savedQuestions.groupBy { it.topicId }
        val fByTopic = savedFlashcards.groupBy { it.topicId }

        val conceptsByTopic = mutableMapOf<Long, MutableList<ConceptEntity>>()
        for (concept in concepts) {
            if (!isConceptDueToday(concept, endOfToday)) continue
            val mappedTopics = pdfToTopics[concept.pdfId].orEmpty()
            for (tId in mappedTopics) {
                conceptsByTopic.getOrPut(tId) { mutableListOf() }.add(concept)
            }
        }

        return topics.mapNotNull { topic ->
            val dueRaw = conceptsByTopic[topic.id].orEmpty().distinctBy { it.id }
            val daysLeft = computeDaysUntilExam(topic.examDateMillis, nowMillis)
            val savedQs = qByTopic[topic.id].orEmpty().size
            val savedFs = fByTopic[topic.id].orEmpty().size
            // Show topics that have due concepts OR a configured exam date OR saved study items
            if (dueRaw.isEmpty() && topic.examDateMillis == null && savedQs == 0 && savedFs == 0) {
                return@mapNotNull null
            }
            val orderedDue = dueRaw.sortedWith(
                compareBy<ConceptEntity>(
                    { if (it.masteryState == ConceptMasteryState.WEAK.id) 0 else 1 },
                    { it.nextReviewAt },
                    { it.startPage }
                )
            )
            val weakCount = orderedDue.count { it.masteryState == ConceptMasteryState.WEAK.id }
            val score = computeUrgencyScore(orderedDue.size, weakCount, daysLeft)

            TopicSmartReviewSummary(
                topicId = topic.id,
                topicName = topic.name,
                examDateMillis = topic.examDateMillis,
                daysUntilExam = daysLeft,
                dueConcepts = orderedDue,
                weakDueCount = weakCount,
                savedQuestionsCount = savedQs,
                savedFlashcardsCount = savedFs,
                urgencyScore = score
            )
        }.sortedWith(
            compareByDescending<TopicSmartReviewSummary> { it.urgencyScore }
                .thenByDescending { it.dueCount }
                .thenBy { it.topicName.lowercase() }
        )
    }

    /**
     * Converts saved study questions & NotebookLM flashcards into a prioritized 100% local
     * quick-review session queue (weak & soon-exam topics first, capped at [maxItems]).
     */
    fun buildQuickReviewQueue(
        topicSummaries: List<TopicSmartReviewSummary>,
        savedQuestions: List<StudyQuestionEntity>,
        savedFlashcards: List<NotebookFlashcardEntity>,
        maxItems: Int = 15
    ): List<StudyQuestionEntity> {
        val urgencyByTopic = topicSummaries.associate { it.topicId to it.urgencyScore }
        val targetTopicIds = topicSummaries.map { it.topicId }.toSet()

        val cardItems = savedFlashcards
            .filter { it.topicId in targetTopicIds }
            .map { card ->
                StudyQuestionEntity(
                    id = -card.id, // negative ID distinguishes flashcards cleanly
                    topicId = card.topicId,
                    pdfId = card.pdfId,
                    chunkId = card.chunkId,
                    questionText = card.frontQuestion,
                    questionType = "OPEN",
                    optionsJson = "[]",
                    correctAnswer = card.backAnswer,
                    keyConcept = card.keyConcept.ifBlank { card.frontQuestion.take(36) },
                    sourceHint = card.sourceHint,
                    explanation = card.backAnswer,
                    sourcePage = card.sourcePage,
                    attemptCount = card.attemptCount,
                    errorCount = card.errorCount,
                    easeFactor = card.easeFactor,
                    intervalHours = card.intervalHours,
                    nextReviewAt = card.nextReviewAt,
                    lastResult = card.lastResult
                )
            }

        val combined = savedQuestions.filter { it.topicId in targetTopicIds } + cardItems

        return combined.sortedWith(
            compareByDescending<StudyQuestionEntity> { q ->
                val resultBoost = when (q.lastResult) {
                    "WRONG" -> 60
                    "PARTIAL" -> 35
                    "UNSEEN" -> 20
                    else -> 0
                }
                (urgencyByTopic[q.topicId] ?: 0) + resultBoost + (q.errorCount * 8)
            }.thenBy { it.nextReviewAt }
        ).take(maxItems)
    }
}
