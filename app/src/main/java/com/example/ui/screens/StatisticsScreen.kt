package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.PdfWithTopics
import com.example.data.local.StudyQuestionEntity
import com.example.data.local.TopicEntity
import com.example.model.PenguinReactionMood
import com.example.model.StudyPlanOverview
import com.example.ui.components.LocalPenguinMascotState
import com.example.ui.components.PenguinMascotCanvas
import com.example.ui.theme.LocalSenseiSemanticColors
import com.example.ui.theme.PlusJakartaFontFamily
import kotlin.math.roundToInt

private data class TopicAccuracyRow(
    val topicId: Long,
    val topicName: String,
    val totalAttempts: Int,
    val errorCount: Int,
    val errorRatePercent: Int,
    val accuracyPercent: Int,
    val hasEnoughData: Boolean
)

private data class DocumentErrorRow(
    val pdfId: Long,
    val title: String,
    val totalAttempts: Int,
    val errorCount: Int,
    val errorRatePercent: Int,
    val hasEnoughData: Boolean
)

@Composable
fun StatisticsScreen(
    topics: List<TopicEntity>,
    pdfsWithTopics: List<PdfWithTopics>,
    questions: List<StudyQuestionEntity>,
    studyPlanOverview: StudyPlanOverview,
    onBack: () -> Unit,
    onReviewWeakestTopics: (Set<Long>) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val semantics = LocalSenseiSemanticColors.current
    val mascot = LocalPenguinMascotState.current

    val deckByTopicId = remember(studyPlanOverview.deckSummaries) {
        studyPlanOverview.deckSummaries.associateBy { it.topicId }
    }

    val topicRows = remember(topics, deckByTopicId) {
        topics.map { topic ->
            val attempts = topic.totalAttempts.coerceAtLeast(0)
            val errors = topic.errorCount.coerceIn(0, attempts)
            val errorPct = deckByTopicId[topic.id]?.errorRatePercent ?: if (attempts > 0) {
                ((errors.toFloat() / attempts) * 100f).roundToInt().coerceIn(0, 100)
            } else {
                0
            }
            val accuracyPct = (100 - errorPct).coerceIn(0, 100)
            TopicAccuracyRow(
                topicId = topic.id,
                topicName = topic.name,
                totalAttempts = attempts,
                errorCount = errors,
                errorRatePercent = errorPct,
                accuracyPercent = accuracyPct,
                hasEnoughData = attempts >= 2
            )
        }.sortedWith(
            compareBy<TopicAccuracyRow> { if (it.hasEnoughData) 0 else 1 }
                .thenBy { it.accuracyPercent }
                .thenByDescending { it.totalAttempts }
                .thenBy { it.topicName.lowercase() }
        )
    }

    val documentRows = remember(pdfsWithTopics, questions) {
        val byPdf = questions.filter { it.pdfId != null && it.pdfId > 0L }.groupBy { it.pdfId!! }
        pdfsWithTopics.map { pwt ->
            val docQs = byPdf[pwt.pdf.id].orEmpty()
            val attempts = docQs.sumOf { it.attemptCount.coerceAtLeast(0) }
            val errors = docQs.sumOf { it.errorCount.coerceAtLeast(0) }.coerceAtMost(attempts)
            val errorPct = if (attempts > 0) {
                ((errors.toFloat() / attempts) * 100f).roundToInt().coerceIn(0, 100)
            } else {
                0
            }
            DocumentErrorRow(
                pdfId = pwt.pdf.id,
                title = pwt.pdf.title.ifBlank { pwt.pdf.originalFileName },
                totalAttempts = attempts,
                errorCount = errors,
                errorRatePercent = errorPct,
                hasEnoughData = attempts >= 2
            )
        }.sortedWith(
            compareBy<DocumentErrorRow> { if (it.hasEnoughData) 0 else 1 }
                .thenByDescending { it.errorRatePercent }
                .thenByDescending { it.totalAttempts }
                .thenBy { it.title.lowercase() }
        )
    }

    val totalAttempts = remember(topics, questions) {
        val fromTopics = topics.sumOf { it.totalAttempts.coerceAtLeast(0) }
        val fromQuestions = questions.sumOf { it.attemptCount.coerceAtLeast(0) }
        maxOf(fromTopics, fromQuestions)
    }
    val totalErrors = remember(topics, questions, totalAttempts) {
        val fromTopics = topics.sumOf { it.errorCount.coerceAtLeast(0) }
        val fromQuestions = questions.sumOf { it.errorCount.coerceAtLeast(0) }
        maxOf(fromTopics, fromQuestions).coerceAtMost(totalAttempts)
    }
    val overallAccuracyPct = if (totalAttempts > 0) {
        (((totalAttempts - totalErrors).toFloat() / totalAttempts) * 100f).roundToInt().coerceIn(0, 100)
    } else {
        0
    }
    val masteredCount = remember(questions) {
        questions.count { !it.isReportedBad && it.lastResult == "CORRECT" }
    }
    val weakestTopicIds = remember(topicRows) {
        val withData = topicRows.filter { it.hasEnoughData }.take(3).map { it.topicId }
        (if (withData.isNotEmpty()) withData else topicRows.take(3).map { it.topicId }).toSet()
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("statistics_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("statistics_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Volver", fontFamily = PlusJakartaFontFamily)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.BarChart, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                        text = "Estadísticas",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Empty state with mascot when there is no study activity yet
        if (totalAttempts == 0 && topics.isEmpty() && pdfsWithTopics.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        PenguinMascotCanvas(
                            outfit = mascot.equippedOutfit,
                            accessory = mascot.equippedAccessory,
                            mood = PenguinReactionMood.IDLE,
                            size = 96.dp
                        )
                        Text(
                            text = "Aún no hay estadísticas",
                            style = MaterialTheme.typography.titleLarge,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "${mascot.petName} está listo para medir tu progreso. Crea un tema, responde algunas preguntas o tarjetas y vuelve aquí para ver qué reforzar.",
                            fontFamily = PlusJakartaFontFamily,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            // Summary metrics at the top
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Resumen general",
                            fontFamily = PlusJakartaFontFamily,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SummaryStatBox(
                                label = "Precisión",
                                value = if (totalAttempts > 0) "$overallAccuracyPct%" else "—",
                                accent = when {
                                    totalAttempts == 0 -> MaterialTheme.colorScheme.onSurfaceVariant
                                    overallAccuracyPct >= 75 -> semantics.success
                                    overallAccuracyPct >= 50 -> semantics.gold
                                    else -> MaterialTheme.colorScheme.error
                                },
                                modifier = Modifier.weight(1f)
                            )
                            SummaryStatBox(
                                label = "Respondidas",
                                value = "$totalAttempts",
                                accent = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            SummaryStatBox(
                                label = "Dominadas",
                                value = "$masteredCount",
                                accent = semantics.success,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (totalAttempts == 0) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                PenguinMascotCanvas(
                                    outfit = mascot.equippedOutfit,
                                    accessory = mascot.equippedAccessory,
                                    mood = PenguinReactionMood.IDLE,
                                    size = 52.dp
                                )
                                Text(
                                    text = "Responde al menos 2 preguntas por tema para ver tu precisión real.",
                                    fontFamily = PlusJakartaFontFamily,
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }
            }

            // Action button: Review weakest 3 topics
            if (weakestTopicIds.isNotEmpty()) {
                item {
                    Button(
                        onClick = { onReviewWeakestTopics(weakestTopicIds) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("stats_review_weakest_button")
                    ) {
                        Icon(Icons.Default.Replay, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Repasar lo más débil",
                            fontFamily = PlusJakartaFontFamily,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // Section: By Topic (ALL topics, weakest first)
            item {
                Text(
                    text = "Por tema (${topicRows.size})",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            if (topicRows.isEmpty()) {
                item {
                    Text(
                        text = "Todavía no tienes temas creados.",
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(topicRows, key = { "stat_topic_${it.topicId}" }) { row ->
                    val barColor = accuracyColor(row.accuracyPercent, row.hasEnoughData, semantics.success, semantics.gold, MaterialTheme.colorScheme.error)
                    StatsProgressCard(
                        title = row.topicName,
                        progressFraction = if (row.hasEnoughData) row.accuracyPercent / 100f else 0f,
                        progressColor = barColor,
                        rightBadge = if (row.hasEnoughData) "${row.accuracyPercent}%" else "Sin datos suficientes",
                        subtitle = "${row.totalAttempts} ${if (row.totalAttempts == 1) "intento" else "intentos"}" +
                            if (row.hasEnoughData) " · ${row.errorRatePercent}% fallos" else "",
                        hasEnoughData = row.hasEnoughData
                    )
                }
            }

            // Section: By Document (PDF)
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 8.dp)
                ) {
                    Icon(Icons.Default.MenuBook, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Text(
                        text = "Por documento (${documentRows.size})",
                        style = MaterialTheme.typography.titleLarge
                    )
                }
            }

            if (documentRows.isEmpty()) {
                item {
                    Text(
                        text = "Aún no tienes PDFs en la Biblioteca.",
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(documentRows, key = { "stat_doc_${it.pdfId}" }) { doc ->
                    val accuracy = (100 - doc.errorRatePercent).coerceIn(0, 100)
                    val barColor = accuracyColor(accuracy, doc.hasEnoughData, semantics.success, semantics.gold, MaterialTheme.colorScheme.error)
                    StatsProgressCard(
                        title = doc.title,
                        progressFraction = if (doc.hasEnoughData) doc.errorRatePercent / 100f else 0f,
                        progressColor = if (doc.hasEnoughData) barColor else MaterialTheme.colorScheme.outlineVariant,
                        rightBadge = if (doc.hasEnoughData) "${doc.errorRatePercent}% fallos" else "Sin datos suficientes",
                        subtitle = "${doc.totalAttempts} ${if (doc.totalAttempts == 1) "intento" else "intentos"}",
                        hasEnoughData = doc.hasEnoughData
                    )
                }
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun SummaryStatBox(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                fontFamily = PlusJakartaFontFamily,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = label,
                fontFamily = PlusJakartaFontFamily,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun StatsProgressCard(
    title: String,
    progressFraction: Float,
    progressColor: Color,
    rightBadge: String,
    subtitle: String,
    hasEnoughData: Boolean
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    fontFamily = PlusJakartaFontFamily,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Surface(
                    color = if (hasEnoughData) progressColor.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        text = rightBadge,
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (hasEnoughData) progressColor else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            if (hasEnoughData) {
                LinearProgressIndicator(
                    progress = { progressFraction.coerceIn(0f, 1f) },
                    color = progressColor,
                    trackColor = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(50))
                )
            }
            Text(
                text = subtitle,
                fontFamily = PlusJakartaFontFamily,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun accuracyColor(
    accuracyPercent: Int,
    hasEnoughData: Boolean,
    successColor: Color,
    warningColor: Color,
    errorColor: Color
): Color = when {
    !hasEnoughData -> Color.Gray
    accuracyPercent >= 75 -> successColor
    accuracyPercent >= 50 -> warningColor
    else -> errorColor
}
