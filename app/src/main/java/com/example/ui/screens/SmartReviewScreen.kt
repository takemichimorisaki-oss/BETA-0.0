package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.ConceptMasteryState
import com.example.data.notifications.ExamReminderScheduler
import com.example.model.SmartReviewReminderSettings
import com.example.model.SmartReviewScheduler
import com.example.model.TopicSmartReviewSummary
import com.example.ui.components.PenguinCompanionReactionBanner
import com.example.ui.components.SeigaihaWaveDivider
import com.example.ui.theme.LocalSenseiSemanticColors
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SmartReviewScreen(
    summaries: List<TopicSmartReviewSummary>,
    reminderSettings: SmartReviewReminderSettings,
    onStartAllUrgentSession: () -> Unit,
    onStartTopicSession: (Long) -> Unit,
    onSetTopicExamDate: (Long, Long?) -> Unit,
    onUpdateReminderSettings: (SmartReviewReminderSettings) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val semantics = LocalSenseiSemanticColors.current
    var pickerTopic by remember { mutableStateOf<TopicSmartReviewSummary?>(null) }
    var pendingEnableAfterPermission by remember { mutableStateOf(false) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && pendingEnableAfterPermission) {
            onUpdateReminderSettings(reminderSettings.copy(enabled = true))
        }
        pendingEnableAfterPermission = false
    }

    val totalDueConcepts = remember(summaries) { summaries.sumOf { it.dueCount } }
    val totalWeakConcepts = remember(summaries) { summaries.sumOf { it.weakDueCount } }
    val totalSavedItems = remember(summaries) { summaries.sumOf { it.totalSavedItems } }

    pickerTopic?.let { topic ->
        val initialUtcMillis = remember(topic.topicId, topic.examDateMillis) {
            topic.examDateMillis?.let { localMillisToUtcMidnight(it) }
        }
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialUtcMillis)
        DatePickerDialog(
            onDismissRequest = { pickerTopic = null },
            confirmButton = {
                TextButton(
                    onClick = {
                        val selectedUtc = datePickerState.selectedDateMillis
                        if (selectedUtc != null) {
                            onSetTopicExamDate(topic.topicId, utcMidnightToLocalStartOfDay(selectedUtc))
                        }
                        pickerTopic = null
                    },
                    modifier = Modifier.testTag("smart_review_date_confirm_button")
                ) {
                    Text("Guardar")
                }
            },
            dismissButton = {
                Row {
                    if (topic.examDateMillis != null) {
                        TextButton(
                            onClick = {
                                onSetTopicExamDate(topic.topicId, null)
                                pickerTopic = null
                            }
                        ) {
                            Text("Quitar")
                        }
                    }
                    TextButton(onClick = { pickerTopic = null }) {
                        Text("Cancelar")
                    }
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("smart_review_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("smart_review_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Volver")
                }
                Surface(
                    color = semantics.success.copy(alpha = 0.14f),
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, semantics.success.copy(alpha = 0.35f))
                ) {
                    Text(
                        text = "100% local • Sin IA",
                        style = MaterialTheme.typography.labelMedium,
                        color = semantics.success,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }

        // Hero summary card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Psychology,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Hoy toca repasar",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "Intervalos: 1, 3, 7, 14 y 30 días • Si fallas, vuelve a 1 día",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SummaryStatChip(
                            label = "Pendientes",
                            value = totalDueConcepts.toString(),
                            modifier = Modifier.weight(1f)
                        )
                        SummaryStatChip(
                            label = "Débiles",
                            value = totalWeakConcepts.toString(),
                            modifier = Modifier.weight(1f)
                        )
                        SummaryStatChip(
                            label = "Guardados",
                            value = totalSavedItems.toString(),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Button(
                        onClick = onStartAllUrgentSession,
                        enabled = totalSavedItems > 0,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("smart_review_start_all_button")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (totalSavedItems > 0) "Repasar todo lo urgente"
                            else "Aún no hay preguntas ni tarjetas guardadas"
                        )
                    }
                }
            }
        }

        // Interactive Pingüi companion banner
        item {
            PenguinCompanionReactionBanner(
                visible = true,
                defaultMessage = when {
                    totalWeakConcepts > 0 -> "Prioricemos los $totalWeakConcepts conceptos débiles primero."
                    totalDueConcepts > 0 -> "¡Tienes $totalDueConcepts conceptos listos para repasar hoy!"
                    else -> "¡Vas al día! Puedes repasar cualquier tema guardado."
                }
            )
        }

        // Optional Daily WorkManager Reminder Card
        item {
            DailyReminderConfigCard(
                settings = reminderSettings,
                onToggleEnabled = { enabled ->
                    if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        !ExamReminderScheduler.hasNotificationPermission(context)
                    ) {
                        pendingEnableAfterPermission = true
                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        onUpdateReminderSettings(reminderSettings.copy(enabled = enabled))
                    }
                },
                onSelectTime = { hour, minute ->
                    onUpdateReminderSettings(reminderSettings.copy(hour = hour, minute = minute))
                }
            )
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Conceptos pendientes por tema",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                SeigaihaWaveDivider()
            }
        }

        if (summaries.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "No hay conceptos pendientes todavía",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Genera el mapa de conceptos de un PDF o guarda preguntas/tarjetas para verlos aquí agrupados por tema.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(summaries, key = { it.topicId }) { summary ->
                TopicSmartReviewCard(
                    summary = summary,
                    onPickExamDate = { pickerTopic = summary },
                    onClearExamDate = { onSetTopicExamDate(summary.topicId, null) },
                    onStartQuickReview = { onStartTopicSession(summary.topicId) }
                )
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun SummaryStatChip(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DailyReminderConfigCard(
    settings: SmartReviewReminderSettings,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectTime: (Int, Int) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("smart_review_reminder_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (settings.enabled) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff,
                        contentDescription = null,
                        tint = if (settings.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Column {
                        Text(
                            text = "Recordatorio diario",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (settings.enabled) {
                                "Aviso local diario a las ${settings.formattedTime()}"
                            } else {
                                "Desactivado • Actívalo si quieres un aviso diario"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = settings.enabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("smart_review_reminder_switch")
                )
            }

            if (settings.enabled) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Hora: ${settings.formattedTime()}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { onSelectTime((settings.hour + 23) % 24, settings.minute) },
                            modifier = Modifier.testTag("smart_review_hour_minus")
                        ) {
                            Icon(Icons.Default.Remove, contentDescription = "Restar 1 hora", modifier = Modifier.size(20.dp))
                        }
                        IconButton(
                            onClick = { onSelectTime((settings.hour + 1) % 24, settings.minute) },
                            modifier = Modifier.testTag("smart_review_hour_plus")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "Sumar 1 hora", modifier = Modifier.size(20.dp))
                        }
                    }
                }

                val presets = listOf(8 to 0, 12 to 0, 19 to 0, 21 to 0)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presets.forEach { (h, m) ->
                        val label = "%02d:%02d".format(h, m)
                        FilterChip(
                            selected = settings.hour == h && settings.minute == m,
                            onClick = { onSelectTime(h, m) },
                            label = { Text(label) },
                            modifier = Modifier.testTag("smart_review_preset_$h")
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TopicSmartReviewCard(
    summary: TopicSmartReviewSummary,
    onPickExamDate: () -> Unit,
    onClearExamDate: () -> Unit,
    onStartQuickReview: () -> Unit
) {
    val semantics = LocalSenseiSemanticColors.current
    val examUrgent = summary.daysUntilExam != null && summary.daysUntilExam in 0..7
    val dateFormatter = remember { SimpleDateFormat("dd MMM", Locale.forLanguageTag("es-ES")) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("smart_review_topic_card_${summary.topicId}"),
        border = if (examUrgent) BorderStroke(1.5.dp, semantics.toriiAccent.copy(alpha = 0.6f)) else null
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = summary.topicName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = MaterialTheme.shapes.extraSmall,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "${summary.dueCount} pendientes",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                        if (summary.weakDueCount > 0) {
                            Surface(
                                shape = MaterialTheme.shapes.extraSmall,
                                color = MaterialTheme.colorScheme.errorContainer
                            ) {
                                Text(
                                    text = "${summary.weakDueCount} débiles",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                        if (summary.totalSavedItems > 0) {
                            Surface(
                                shape = MaterialTheme.shapes.extraSmall,
                                color = MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Text(
                                    text = "${summary.savedQuestionsCount} preg • ${summary.savedFlashcardsCount} tarj",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Optional exam date row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onPickExamDate,
                    modifier = Modifier.testTag("smart_review_exam_date_btn_${summary.topicId}")
                ) {
                    Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (summary.examDateMillis != null) {
                            val d = dateFormatter.format(Date(summary.examDateMillis))
                            val daysTxt = when (summary.daysUntilExam) {
                                null -> ""
                                0 -> " • ¡Hoy!"
                                1 -> " • Mañana"
                                in 2..365 -> " • en ${summary.daysUntilExam}d"
                                else -> " • pasado"
                            }
                            "Examen: $d$daysTxt"
                        } else {
                            "Fecha de examen (opcional)"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                if (summary.examDateMillis != null) {
                    IconButton(onClick = onClearExamDate) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Quitar fecha de examen",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Top pending concepts preview
            if (summary.dueConcepts.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    summary.dueConcepts.take(4).forEach { concept ->
                        val isWeak = concept.masteryState == ConceptMasteryState.WEAK.id
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = if (isWeak) {
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        ) {
                            Text(
                                text = "${concept.conceptName} • ${SmartReviewScheduler.formatIntervalBadge(concept)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isWeak) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    if (summary.dueConcepts.size > 4) {
                        Text(
                            text = "+${summary.dueConcepts.size - 4} más",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }
                }
            }

            FilledTonalButton(
                onClick = onStartQuickReview,
                enabled = summary.totalSavedItems > 0,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("smart_review_start_topic_${summary.topicId}")
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    if (summary.totalSavedItems > 0) "Repaso rápido"
                    else "Sin preguntas/tarjetas guardadas"
                )
            }
        }
    }
}

private fun localMillisToUtcMidnight(localMillis: Long): Long {
    val local = Calendar.getInstance().apply { timeInMillis = localMillis }
    return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH))
    }.timeInMillis
}

private fun utcMidnightToLocalStartOfDay(utcMillis: Long): Long {
    val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMillis }
    return Calendar.getInstance().apply {
        clear()
        set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH), 0, 0, 0)
    }.timeInMillis
}
