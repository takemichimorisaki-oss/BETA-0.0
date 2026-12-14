package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Style
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.TopicEntity
import com.example.model.StudyMode
import com.example.model.StudyPlanDay
import com.example.model.StudyPlanOverview
import com.example.model.TopicFlashcardDeckSummary
import com.example.ui.components.PenguinFishPill
import com.example.ui.components.SeigaihaWaveDivider
import com.example.ui.components.ToriiGateMotifIcon
import com.example.ui.theme.LocalSenseiSemanticColors
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StudyPlanScreen(
    overview: StudyPlanOverview,
    topics: List<TopicEntity>,
    onSetExamSchedule: (Long?, String?) -> Unit,
    onSetDailyMinutes: (Int) -> Unit,
    onToggleDayCompleted: (String) -> Unit,
    onStartPlannedSession: (StudyMode, Set<Long>) -> Unit,
    onCreateManualFlashcard: (Long, String, String, String) -> Unit,
    onOpenNewTopicDialog: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantics = LocalSenseiSemanticColors.current
    var showDatePicker by remember { mutableStateOf(false) }
    var showEditExamTitleDialog by remember { mutableStateOf(false) }
    var addCardForTopic by remember { mutableStateOf<TopicEntity?>(null) }

    if (showDatePicker) {
        val initialUtcMillis = remember(overview.examDateMillis) {
            overview.examDateMillis?.let { localMillisToUtcMidnight(it) }
                ?: localMillisToUtcMidnight(System.currentTimeMillis() + 7 * 86_400_000L)
        }
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialUtcMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val selectedUtc = datePickerState.selectedDateMillis
                        if (selectedUtc != null) {
                            onSetExamSchedule(utcMidnightToLocalStartOfDay(selectedUtc), null)
                        }
                        showDatePicker = false
                    },
                    modifier = Modifier.testTag("confirm_exam_date_button")
                ) {
                    Text("Guardar fecha")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Cancelar")
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showEditExamTitleDialog) {
        var titleInput by remember(overview.examTitle) { mutableStateOf(overview.examTitle) }
        AlertDialog(
            onDismissRequest = { showEditExamTitleDialog = false },
            title = { Text("Nombre del examen") },
            text = {
                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { titleInput = it },
                    label = { Text("Ej: Final de Anatomía / Parcial 2") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    onSetExamSchedule(overview.examDateMillis, titleInput)
                    showEditExamTitleDialog = false
                }) {
                    Text("Guardar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditExamTitleDialog = false }) {
                    Text("Cancelar")
                }
            }
        )
    }

    addCardForTopic?.let { targetTopic ->
        CreateManualFlashcardDialog(
            topicName = targetTopic.name,
            onConfirm = { qText, aText, concept ->
                onCreateManualFlashcard(targetTopic.id, qText, aText, concept)
                addCardForTopic = null
            },
            onDismiss = { addCardForTopic = null }
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ToriiGateMotifIcon(size = 20.dp)
                        Text(
                            text = "Plan de repaso y examen",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    PenguinFishPill()
                }
                SeigaihaWaveDivider()
            }
        }

        // Exam Countdown & Date Config Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth().testTag("exam_planner_card")
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.EventAvailable, contentDescription = null)
                            Text(
                                text = overview.examTitle,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            IconButton(
                                onClick = { showEditExamTitleDialog = true },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = "Editar nombre del examen", modifier = Modifier.size(16.dp))
                            }
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = MaterialTheme.shapes.small
                        ) {
                            val badgeText = when (val days = overview.daysRemaining) {
                                null -> "Sin fecha"
                                0 -> "¡Hoy!"
                                1 -> "Falta 1 día"
                                else -> "Faltan $days días"
                            }
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if ((overview.daysRemaining ?: 99) <= 3) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }

                    val examDateFormatted = remember(overview.examDateMillis) {
                        overview.examDateMillis?.let {
                            SimpleDateFormat("EEEE dd 'de' MMMM yyyy", Locale.forLanguageTag("es-ES")).format(Date(it))
                        } ?: "Configura la fecha de tu examen para generar el plan diario automático."
                    }
                    Text(
                        text = examDateFormatted.replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.bodyMedium
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { showDatePicker = true },
                            modifier = Modifier.weight(1f).testTag("pick_exam_date_button")
                        ) {
                            Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (overview.examDateMillis == null) "Poner fecha del examen" else "Cambiar fecha")
                        }
                        if (overview.examDateMillis != null) {
                            OutlinedButton(
                                onClick = { onSetExamSchedule(null, null) },
                                modifier = Modifier.testTag("clear_exam_date_button")
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Quitar fecha", modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    // Daily time target chips
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "Meta diaria de estudio (${overview.dailyTargetMinutes} min/día):",
                            style = MaterialTheme.typography.labelMedium
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            listOf(20, 45, 60, 90).forEach { mins ->
                                FilterChip(
                                    selected = overview.dailyTargetMinutes == mins,
                                    onClick = { onSetDailyMinutes(mins) },
                                    label = { Text("$mins min") },
                                    modifier = Modifier.testTag("daily_minutes_$mins")
                                )
                            }
                        }
                    }
                }
            }
        }

        // Spaced Repetition Summary Bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SummaryStatChip(
                    label = "Por repasar hoy",
                    value = "${overview.totalDueCards}",
                    accent = semantics.gold,
                    modifier = Modifier.weight(1f)
                )
                SummaryStatChip(
                    label = "Prioridad (falladas)",
                    value = "${overview.totalFailedCards}",
                    accent = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Daily Study Plan Schedule
        item {
            Text(
                text = "Plan de estudio diario",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        }

        if (overview.scheduleDays.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Aún no hay temas o tarjetas para armar tu agenda.",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            "Crea un tema o importa un PDF para que armemos automáticamente las rondas diarias hacia tu examen.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(onClick = onOpenNewTopicDialog) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Crear tema ahora")
                        }
                    }
                }
            }
        } else {
            items(overview.scheduleDays, key = { "plan_${it.dateKey}" }) { day ->
                val isToday = overview.scheduleDays.firstOrNull()?.dateKey == day.dateKey
                StudyPlanDayCard(
                    day = day,
                    isToday = isToday,
                    onToggleComplete = { onToggleDayCompleted(day.dateKey) },
                    onStartDay = {
                        onStartPlannedSession(day.recommendedMode, day.focusTopicIds.toSet())
                    }
                )
            }
        }

        // Topic Flashcard Decks (Tarjetas por tema)
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Mazos de tarjetas por tema",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                TextButton(onClick = onOpenNewTopicDialog) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Tema")
                }
            }
        }

        if (overview.deckSummaries.isEmpty()) {
            item {
                Text(
                    "Crea temas o importa PDFs para ver tus mazos de repaso espaciado.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(overview.deckSummaries, key = { "deck_${it.topicId}" }) { deck ->
                val topicObj = topics.firstOrNull { it.id == deck.topicId }
                TopicDeckCard(
                    deck = deck,
                    onReviewDeck = {
                        onStartPlannedSession(StudyMode.FLASHCARDS, setOf(deck.topicId))
                    },
                    onAddCard = {
                        if (topicObj != null) addCardForTopic = topicObj
                    }
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun SummaryStatChip(
    label: String,
    value: String,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.55f))
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = accent)
        }
    }
}

@Composable
private fun StudyPlanDayCard(
    day: StudyPlanDay,
    isToday: Boolean,
    onToggleComplete: () -> Unit,
    onStartDay: () -> Unit
) {
    val semantics = LocalSenseiSemanticColors.current
    Card(
        modifier = Modifier.fillMaxWidth().testTag("plan_day_${day.dateKey}"),
        colors = CardDefaults.cardColors(
            containerColor = when {
                day.isCompleted -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                isToday -> MaterialTheme.colorScheme.secondaryContainer
                else -> MaterialTheme.colorScheme.surface
            }
        ),
        border = when {
            day.isExamDay -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.error)
            isToday && !day.isCompleted -> BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary)
            else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
        }
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = day.dayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = day.subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(
                    onClick = onToggleComplete,
                    modifier = Modifier.testTag("toggle_plan_day_${day.dateKey}")
                ) {
                    Icon(
                        imageVector = if (day.isCompleted) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                        contentDescription = if (day.isCompleted) "Día completado" else "Marcar día completado",
                        tint = if (day.isCompleted) semantics.success else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Text(
                text = day.reasonSummary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Default.Style, contentDescription = null, modifier = Modifier.size(15.dp))
                        Text("${day.recommendedFlashcards} tarjetas", style = MaterialTheme.typography.labelSmall)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(15.dp))
                        Text("${day.estimatedMinutes} min", style = MaterialTheme.typography.labelSmall)
                    }
                }

                if (isToday || day.isExamDay) {
                    Button(
                        onClick = onStartDay,
                        modifier = Modifier.testTag(if (isToday) "start_today_plan_button" else "start_plan_${day.dateKey}")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Empezar")
                    }
                } else {
                    OutlinedButton(onClick = onStartDay) {
                        Text("Adelantar")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TopicDeckCard(
    deck: TopicFlashcardDeckSummary,
    onReviewDeck: () -> Unit,
    onAddCard: () -> Unit
) {
    val semantics = LocalSenseiSemanticColors.current
    Card(
        modifier = Modifier.fillMaxWidth().testTag("topic_deck_card_${deck.topicId}"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = deck.topicName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${deck.totalCards} tarjetas",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (deck.failedCount > 0) {
                    DeckMiniBadge("Falladas: ${deck.failedCount}", MaterialTheme.colorScheme.error)
                }
                if (deck.hesitatedCount > 0) {
                    DeckMiniBadge("Dudosas: ${deck.hesitatedCount}", semantics.gold)
                }
                DeckMiniBadge("Pendientes: ${deck.dueNowCount}", MaterialTheme.colorScheme.primary)
                DeckMiniBadge("Consolidando: ${deck.masteredCount}", semantics.success)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onReviewDeck,
                    enabled = deck.totalCards > 0,
                    modifier = Modifier.weight(1f).testTag("review_deck_${deck.topicId}")
                ) {
                    Icon(Icons.Default.Style, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (deck.dueNowCount > 0) "Repasar (${deck.dueNowCount})" else "Repasar mazo")
                }
                OutlinedButton(
                    onClick = onAddCard,
                    modifier = Modifier.testTag("add_card_topic_${deck.topicId}")
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Añadir tarjeta", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Tarjeta")
                }
            }
        }
    }
}

@Composable
private fun DeckMiniBadge(text: String, color: androidx.compose.ui.graphics.Color) {
    Surface(
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.6f)),
        shape = MaterialTheme.shapes.extraSmall
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun CreateManualFlashcardDialog(
    topicName: String,
    onConfirm: (String, String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var concept by remember { mutableStateOf("") }
    var questionText by remember { mutableStateOf("") }
    var answerText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nueva tarjeta • $topicName") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = concept,
                    onValueChange = { concept = it },
                    label = { Text("Concepto clave (opcional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = questionText,
                    onValueChange = { questionText = it },
                    label = { Text("Frente (Pregunta)") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth().testTag("manual_card_question_input")
                )
                OutlinedTextField(
                    value = answerText,
                    onValueChange = { answerText = it },
                    label = { Text("Reverso (Respuesta correcta)") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth().testTag("manual_card_answer_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(questionText, answerText, concept) },
                enabled = questionText.isNotBlank() && answerText.isNotBlank(),
                modifier = Modifier.testTag("save_manual_card_button")
            ) {
                Text("Guardar tarjeta")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

private fun utcMidnightToLocalStartOfDay(utcMillis: Long): Long {
    val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        timeInMillis = utcMillis
    }
    val localCal = Calendar.getInstance().apply {
        set(Calendar.YEAR, utcCal.get(Calendar.YEAR))
        set(Calendar.MONTH, utcCal.get(Calendar.MONTH))
        set(Calendar.DAY_OF_MONTH, utcCal.get(Calendar.DAY_OF_MONTH))
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return localCal.timeInMillis
}

private fun localMillisToUtcMidnight(localMillis: Long): Long {
    val localCal = Calendar.getInstance().apply {
        timeInMillis = localMillis
    }
    val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        set(Calendar.YEAR, localCal.get(Calendar.YEAR))
        set(Calendar.MONTH, localCal.get(Calendar.MONTH))
        set(Calendar.DAY_OF_MONTH, localCal.get(Calendar.DAY_OF_MONTH))
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return utcCal.timeInMillis
}
