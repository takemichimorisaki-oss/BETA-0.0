package com.example.model

import com.example.data.local.StudyQuestionEntity
import com.example.data.local.TopicEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private const val ONE_HOUR_MS = 3_600_000L
private const val ONE_DAY_MS = 86_400_000L

data class SpacedReviewUpdate(
    val nextEaseFactor: Float,
    val nextIntervalHours: Int,
    val nextReviewAtMillis: Long,
    val nextLastResult: String,
    val errorIncrement: Int,
    val previewIntervalLabel: String
)

object SpacedRepetitionPlanner {

    fun computeFlashcardSchedule(
        question: StudyQuestionEntity,
        rating: FlashcardRating,
        nowMillis: Long = System.currentTimeMillis()
    ): SpacedReviewUpdate {
        return when (rating) {
            FlashcardRating.DID_NOT_KNOW -> {
                val ease = (question.easeFactor - 0.35f).coerceAtLeast(1.3f)
                SpacedReviewUpdate(
                    nextEaseFactor = ease,
                    nextIntervalHours = 0,
                    // Short 5-minute cooldown so it surfaces at the top of the next review right away
                    nextReviewAtMillis = nowMillis + 5 * 60_000L,
                    nextLastResult = "WRONG",
                    errorIncrement = 1,
                    previewIntervalLabel = "Vuelve hoy mismo"
                )
            }
            FlashcardRating.HESITATED -> {
                val ease = (question.easeFactor - 0.10f).coerceAtLeast(1.4f)
                val hours = when {
                    question.intervalHours <= 1 -> 6
                    question.intervalHours < 12 -> 12
                    else -> (question.intervalHours * 1.15f).roundToInt().coerceIn(8, 72)
                }
                SpacedReviewUpdate(
                    nextEaseFactor = ease,
                    nextIntervalHours = hours,
                    nextReviewAtMillis = nowMillis + hours * ONE_HOUR_MS,
                    nextLastResult = "PARTIAL",
                    errorIncrement = 0,
                    previewIntervalLabel = formatIntervalLabel(hours)
                )
            }
            FlashcardRating.KNEW_IT -> {
                val ease = (question.easeFactor + 0.15f).coerceAtMost(3.2f)
                val hours = when {
                    question.lastResult == "WRONG" || question.intervalHours < 6 -> 24
                    question.intervalHours < 24 -> 48
                    else -> (question.intervalHours * ease).roundToInt().coerceIn(48, 720)
                }
                SpacedReviewUpdate(
                    nextEaseFactor = ease,
                    nextIntervalHours = hours,
                    nextReviewAtMillis = nowMillis + hours * ONE_HOUR_MS,
                    nextLastResult = "CORRECT",
                    errorIncrement = 0,
                    previewIntervalLabel = formatIntervalLabel(hours)
                )
            }
        }
    }

    fun formatIntervalLabel(hours: Int): String {
        return when {
            hours <= 0 -> "Hoy mismo"
            hours < 24 -> "En $hours h"
            else -> {
                val days = (hours / 24f).roundToInt().coerceAtLeast(1)
                if (days == 1) "En 1 día" else "En $days días"
            }
        }
    }

    fun buildTopicDeckSummaries(
        topics: List<TopicEntity>,
        questions: List<StudyQuestionEntity>,
        nowMillis: Long = System.currentTimeMillis()
    ): List<TopicFlashcardDeckSummary> {
        val byTopic = questions.groupBy { it.topicId }
        return topics.map { topic ->
            val cards = byTopic[topic.id].orEmpty()
            val failed = cards.count { it.lastResult == "WRONG" }
            val hesitated = cards.count { it.lastResult == "PARTIAL" }
            val dueNow = cards.count {
                it.lastResult == "WRONG" ||
                    it.lastResult == "PARTIAL" ||
                    it.lastResult == "UNSEEN" ||
                    it.nextReviewAt <= nowMillis
            }
            val mastered = cards.count { it.lastResult == "CORRECT" && it.nextReviewAt > nowMillis }
            val errorPct = if (topic.totalAttempts > 0) {
                ((topic.errorCount.toFloat() / topic.totalAttempts) * 100f).roundToInt().coerceIn(0, 100)
            } else 0
            TopicFlashcardDeckSummary(
                topicId = topic.id,
                topicName = topic.name,
                totalCards = cards.size,
                dueNowCount = dueNow,
                failedCount = failed,
                hesitatedCount = hesitated,
                masteredCount = mastered,
                errorRatePercent = errorPct
            )
        }.sortedWith(
            compareByDescending<TopicFlashcardDeckSummary> { it.failedCount }
                .thenByDescending { it.dueNowCount }
                .thenByDescending { it.errorRatePercent }
                .thenBy { it.topicName.lowercase() }
        )
    }

    fun buildStudyPlanOverview(
        topics: List<TopicEntity>,
        questions: List<StudyQuestionEntity>,
        examDateMillis: Long?,
        examTitle: String,
        dailyTargetMinutes: Int,
        completedDayKeys: Set<String>,
        nowMillis: Long = System.currentTimeMillis()
    ): StudyPlanOverview {
        val deckSummaries = buildTopicDeckSummaries(topics, questions, nowMillis)
        val todayStart = startOfDayMillis(nowMillis)
        val examStart = examDateMillis?.let { startOfDayMillis(it) }
        val daysRemaining = examStart?.let {
            ((it - todayStart) / ONE_DAY_MS).toInt().coerceAtLeast(0)
        }

        val totalDue = deckSummaries.sumOf { it.dueNowCount }
        val totalFailed = deckSummaries.sumOf { it.failedCount }

        val planHorizon = when {
            daysRemaining == null -> 5
            daysRemaining <= 0 -> 1
            else -> (daysRemaining + 1).coerceIn(1, 10)
        }

        val prioritizedTopics = deckSummaries.filter { it.totalCards > 0 }
            .ifEmpty { deckSummaries }

        val scheduleDays = if (prioritizedTopics.isEmpty()) {
            emptyList()
        } else {
            val dayFormat = SimpleDateFormat("dd MMM", Locale.forLanguageTag("es-ES"))
            val keyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

            (0 until planHorizon).map { offset ->
                val dayMillis = todayStart + offset * ONE_DAY_MS
                val dateKey = keyFormat.format(Date(dayMillis))
                val isExamDay = examStart != null && dayMillis == examStart

                val dayLabel = when (offset) {
                    0 -> "Hoy • ${dayFormat.format(Date(dayMillis))}"
                    1 -> "Mañana • ${dayFormat.format(Date(dayMillis))}"
                    else -> "Día ${offset + 1} • ${dayFormat.format(Date(dayMillis))}"
                }

                // Pick focus topics: Day 0 emphasizes failed/due topics; later days rotate across remaining topics
                val focusDecks = if (isExamDay || (daysRemaining != null && offset == planHorizon - 1 && daysRemaining <= 2)) {
                    prioritizedTopics.take(3)
                } else {
                    val primary = prioritizedTopics[offset % prioritizedTopics.size]
                    val secondary = prioritizedTopics.getOrNull((offset + 1) % prioritizedTopics.size)
                    listOfNotNull(primary, secondary?.takeIf { it.topicId != primary.topicId })
                }

                val dueInFocus = focusDecks.sumOf { it.dueNowCount.coerceAtLeast(0) }
                val failedInFocus = focusDecks.sumOf { it.failedCount }
                val totalCardsInFocus = focusDecks.sumOf { it.totalCards }

                val baseCardQuota = (dailyTargetMinutes / 3).coerceIn(6, 25)
                val cardTarget = when {
                    isExamDay -> minOf(totalCardsInFocus.coerceAtLeast(8), baseCardQuota)
                    dueInFocus > 0 -> dueInFocus.coerceIn(5, baseCardQuota)
                    else -> totalCardsInFocus.coerceIn(4, baseCardQuota)
                }

                val questionTarget = (dailyTargetMinutes / 5).coerceIn(4, 14)

                val recommendedMode = when {
                    isExamDay -> StudyMode.EXAM_SIMULATION
                    offset == 0 && (failedInFocus > 0 || dueInFocus > 0) -> StudyMode.FLASHCARDS
                    offset % 3 == 2 && totalCardsInFocus >= 4 -> StudyMode.EXAM_SIMULATION
                    offset % 2 == 0 -> StudyMode.FLASHCARDS
                    else -> StudyMode.ACTIVE_STUDY
                }

                val reason = when {
                    isExamDay -> "Día del examen: simulacro final y repaso rápido de puntos débiles."
                    offset == 0 && failedInFocus > 0 ->
                        "$failedInFocus tarjetas falladas y $dueInFocus pendientes requieren prioridad inmediata."
                    dueInFocus > 0 ->
                        "$dueInFocus tarjetas programadas para consolidar memoria antes del olvido."
                    else ->
                        "Consolidación activa de ${focusDecks.joinToString(", ") { it.topicName }}."
                }

                val subtitle = if (isExamDay) {
                    "Simulacro final • ${focusDecks.joinToString(", ") { it.topicName }}"
                } else {
                    "${recommendedMode.title} • ${focusDecks.joinToString(", ") { it.topicName }}"
                }

                StudyPlanDay(
                    dateKey = dateKey,
                    dayMillis = dayMillis,
                    dayTitle = if (isExamDay) "$dayLabel (Examen)" else dayLabel,
                    subtitle = subtitle,
                    focusTopicIds = focusDecks.map { it.topicId },
                    focusTopicNames = focusDecks.map { it.topicName },
                    recommendedFlashcards = cardTarget,
                    recommendedQuestions = questionTarget,
                    estimatedMinutes = dailyTargetMinutes,
                    recommendedMode = recommendedMode,
                    reasonSummary = reason,
                    isCompleted = dateKey in completedDayKeys,
                    isExamDay = isExamDay
                )
            }
        }

        return StudyPlanOverview(
            examTitle = examTitle.ifBlank { "Próximo examen" },
            examDateMillis = examStart,
            daysRemaining = daysRemaining,
            dailyTargetMinutes = dailyTargetMinutes,
            totalDueCards = totalDue,
            totalFailedCards = totalFailed,
            deckSummaries = deckSummaries,
            scheduleDays = scheduleDays
        )
    }

    fun startOfDayMillis(timestampMillis: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = timestampMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun todayDateKey(nowMillis: Long = System.currentTimeMillis()): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMillis))
    }
}
