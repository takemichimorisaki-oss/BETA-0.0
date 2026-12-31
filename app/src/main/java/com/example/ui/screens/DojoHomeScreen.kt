package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.ConceptCoverageSummary
import com.example.data.local.ErrorHistoryEntity
import com.example.data.local.StudySessionEntity
import com.example.data.local.TopicEntity
import com.example.data.local.UserStudyPreferences
import com.example.model.AiPersonality
import com.example.model.StorageStats
import com.example.model.StudyMode
import com.example.model.StudyPlanOverview
import com.example.ui.components.CharacterAvatarBadge
import com.example.ui.components.ConnectivityStatusPill
import com.example.ui.components.LocalPenguinMascotActions
import com.example.ui.components.LocalPenguinMascotState
import com.example.ui.components.MultiTopicSelectorRow
import com.example.ui.components.PaperLanternMotifIcon
import com.example.ui.components.PenguinFishPill
import com.example.ui.components.dojoBannerDrawableRes
import com.example.ui.components.libraryPenguinDrawableRes
import com.example.ui.guidedclass.guidedClassStylePhrase
import com.example.ui.theme.LocalCountryTheme
import com.example.ui.components.PenguinMascotCanvas
import com.example.ui.components.SakuraBlossomMotifIcon
import com.example.ui.components.SeigaihaWaveDivider
import com.example.ui.components.ToriiGateMotifIcon
import com.example.ui.theme.LocalSenseiSemanticColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DojoHomeScreen(
    topics: List<TopicEntity>,
    selectedTopicIds: Set<Long>,
    storageStats: StorageStats,
    preferences: UserStudyPreferences,
    errorHistory: List<ErrorHistoryEntity>,
    recentSessions: List<StudySessionEntity>,
    studyPlanOverview: StudyPlanOverview,
    isOnline: Boolean,
    onToggleTopic: (Long) -> Unit,
    onSelectAllTopics: () -> Unit,
    onOpenNewTopicDialog: () -> Unit,
    onStartStudyMode: (StudyMode) -> Unit,
    onOpenPersonalitySheet: () -> Unit,
    onOpenPaletteSheet: () -> Unit,
    onOpenConnectivityDialog: () -> Unit,
    onOpenLibraryTab: () -> Unit,
    onOpenPlanTab: () -> Unit,
    onMarkErrorResolved: (Long) -> Unit,
    onRepeatError: (ErrorHistoryEntity) -> Unit,
    onDeleteError: (Long) -> Unit,
    onDeleteAllErrors: () -> Unit,
    onOpenGuidedClass: (Long, AiPersonality) -> Unit = { _, _ -> },
    onOpenStatistics: () -> Unit = {},
    activeTopicsCoverage: ConceptCoverageSummary = ConceptCoverageSummary(),
    topicCoverageSummaries: Map<Long, ConceptCoverageSummary> = emptyMap(),
    smartReviewDueCount: Int = 0,
    modifier: Modifier = Modifier
) {
    val semantics = LocalSenseiSemanticColors.current
    var errorPendingDelete by remember { mutableStateOf<ErrorHistoryEntity?>(null) }
    var showDeleteAllErrorsConfirm by remember { mutableStateOf(false) }
    var showNoTopicsGuidedClassDialog by remember { mutableStateOf(false) }
    var showGuidedClassLauncherSheet by remember { mutableStateOf(false) }
    var guidedClassPreselectedTopicId by remember { mutableStateOf<Long?>(null) }

    errorPendingDelete?.let { pending ->
        AlertDialog(
            onDismissRequest = { errorPendingDelete = null },
            title = { Text("Eliminar error") },
            text = {
                Text("¿Deseas borrar este error de \"${pending.topicName}\" del historial? Esta acción no se puede deshacer.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteError(pending.id)
                        errorPendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_delete_error_button")
                ) {
                    Text("Eliminar")
                }
            },
            dismissButton = {
                TextButton(onClick = { errorPendingDelete = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    if (showDeleteAllErrorsConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteAllErrorsConfirm = false },
            title = { Text("Borrar todos los errores") },
            text = {
                Text("¿Seguro que deseas eliminar los ${errorHistory.size} registros del historial de errores?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteAllErrors()
                        showDeleteAllErrorsConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_delete_all_errors_button")
                ) {
                    Text("Borrar todos")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAllErrorsConfirm = false }) {
                    Text("Cancelar")
                }
            }
        )
    }

    if (showNoTopicsGuidedClassDialog) {
        AlertDialog(
            onDismissRequest = { showNoTopicsGuidedClassDialog = false },
            title = { Text("Dar la clase") },
            text = {
                Text("Primero crea un tema con tus PDFs en Biblioteca")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showNoTopicsGuidedClassDialog = false
                        onOpenLibraryTab()
                    },
                    modifier = Modifier.testTag("guided_class_go_library_button")
                ) {
                    Text("Ir a Biblioteca")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNoTopicsGuidedClassDialog = false }) {
                    Text("Entendido")
                }
            }
        )
    }

    if (showGuidedClassLauncherSheet && topics.isNotEmpty()) {
        val defaultTopicId = remember(
            showGuidedClassLauncherSheet,
            guidedClassPreselectedTopicId,
            topics,
            selectedTopicIds
        ) {
            guidedClassPreselectedTopicId?.takeIf { id -> topics.any { it.id == id } }
                ?: selectedTopicIds.firstOrNull { id -> topics.any { it.id == id } }
                ?: topics.first().id
        }
        var sheetTopicId by remember(showGuidedClassLauncherSheet, defaultTopicId) {
            mutableStateOf(defaultTopicId)
        }
        var sheetTutor by remember(showGuidedClassLauncherSheet, preferences.personality) {
            mutableStateOf(preferences.personality)
        }

        ModalBottomSheet(
            onDismissRequest = { showGuidedClassLauncherSheet = false },
            modifier = Modifier.testTag("guided_class_launcher_sheet")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Configurar clase guiada",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Elige el tema y el profesor para esta clase (no cambia tu tutor global).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Text(
                    text = "1. Tema de la clase",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    topics.forEach { topic ->
                        val isSelected = topic.id == sheetTopicId
                        val isActiveDojo = topic.id in selectedTopicIds
                        Surface(
                            onClick = { sheetTopicId = topic.id },
                            shape = MaterialTheme.shapes.medium,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                            },
                            border = if (isSelected) {
                                BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                            } else {
                                null
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("guided_class_sheet_topic_${topic.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = { sheetTopicId = topic.id }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = topic.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (isActiveDojo) {
                                        Text(
                                            text = "Tema activo en Dojo",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                Text(
                    text = "2. Tutor para esta clase",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AiPersonality.entries.forEach { tutorOption ->
                        val isSelected = tutorOption == sheetTutor
                        val isGlobal = tutorOption == preferences.personality
                        Surface(
                            onClick = { sheetTutor = tutorOption },
                            shape = MaterialTheme.shapes.medium,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                            },
                            border = if (isSelected) {
                                BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                            } else {
                                null
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("guided_class_sheet_tutor_${tutorOption.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CharacterAvatarBadge(
                                    personality = tutorOption,
                                    size = 46.dp
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = tutorOption.characterName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        if (isGlobal) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                                shape = MaterialTheme.shapes.extraSmall
                                            ) {
                                                Text(
                                                    text = "Tutor global",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = tutorOption.guidedClassStylePhrase(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (tutorOption == AiPersonality.KIND_PSYCHOLOGIST) {
                                        Text(
                                            text = com.example.model.TutorCrisisSafety.DIEGO_AI_DISCLAIMER,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                RadioButton(
                                    selected = isSelected,
                                    onClick = { sheetTutor = tutorOption }
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        showGuidedClassLauncherSheet = false
                        onOpenGuidedClass(sheetTopicId, sheetTutor)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("guided_class_sheet_start_button")
                ) {
                    Icon(Icons.Default.School, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Comenzar clase con ${sheetTutor.characterName}",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hero Header Card with Cultural Dojo Penguin Visual
        item {
            val countryTheme = LocalCountryTheme.current
            Card(
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                ) {
                    Image(
                        painter = painterResource(id = countryTheme.dojoBannerDrawableRes()),
                        contentDescription = "Sensei Pingüi en su dojo de ${countryTheme.countryName}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color(0xAA09111F),
                                        Color(0xDD09111F)
                                    )
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ConnectivityStatusPill(
                                isOnline = isOnline,
                                onClick = onOpenConnectivityDialog
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                PenguinFishPill()
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = MaterialTheme.shapes.small
                                ) {
                                    Text(
                                        text = "${storageStats.pdfCount}/${storageStats.maxPdfLimit} PDFs",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ToriiGateMotifIcon(size = 28.dp, tint = Color(0xFFFDA4AF))
                            Column {
                                Text(
                                    text = "Sensei Pingüi",
                                    style = MaterialTheme.typography.displaySmall,
                                    color = Color.White
                                )
                                Text(
                                    text = "Dojo de recuerdo activo • ${preferences.personality.title}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color(0xFFE2E8F0),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // Always-visible General Guided Class Button ("Dar la clase")
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Clase guiada en pizarrón",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = if (topics.isEmpty()) {
                                    "Primero crea un tema con tus PDFs en Biblioteca"
                                } else {
                                    "Elige un tema para que ${preferences.personality.characterName} imparta la clase"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                    Button(
                        onClick = {
                            if (topics.isEmpty()) {
                                showNoTopicsGuidedClassDialog = true
                            } else {
                                guidedClassPreselectedTopicId = null
                                showGuidedClassLauncherSheet = true
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("open_guided_class_button")
                    ) {
                        Icon(Icons.Default.School, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Dar la clase", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Dynamic Japanese Color Palette Quick Switcher with Preview Swatches
        item {
            FilledTonalButton(
                onClick = onOpenPaletteSheet,
                modifier = Modifier.fillMaxWidth().testTag("open_palette_sheet_button")
            ) {
                SakuraBlossomMotifIcon(size = 18.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Paleta del Dojo: ${preferences.colorPalette.title} (${preferences.colorPalette.subtitleTag})",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(Color(preferences.colorPalette.primaryHex))
                            .border(0.8.dp, MaterialTheme.colorScheme.outline, CircleShape)
                    )
                    Box(
                        Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(Color(preferences.colorPalette.secondaryHex))
                            .border(0.8.dp, MaterialTheme.colorScheme.outline, CircleShape)
                    )
                    Box(
                        Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(Color(preferences.colorPalette.surfacePreviewHex))
                            .border(0.8.dp, MaterialTheme.colorScheme.outline, CircleShape)
                    )
                }
            }
        }

        // Quick Personality & TTS Voice Switcher Bar
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CharacterAvatarBadge(
                        personality = preferences.personality,
                        size = 48.dp
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${preferences.personality.title}",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${preferences.personality.shortRole} • Toca para cambiar tutor",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(
                        onClick = onOpenPersonalitySheet,
                        modifier = Modifier.testTag("open_personality_sheet_button")
                    ) {
                        Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Ajustar")
                    }
                }
            }
        }

        // Quick Statistics Access Card (no new bottom bar tab)
        item {
            Card(
                onClick = onOpenStatistics,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("open_statistics_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        shape = MaterialTheme.shapes.small
                    ) {
                        Icon(
                            imageVector = Icons.Default.BarChart,
                            contentDescription = "Estadísticas",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(8.dp).size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Estadísticas",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Precisión por tema y fallos por documento",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Penguin Mascot Status, Interactive Reaction, Reminder & Rewards Card (independent of Toshiro)
        item {
            val mascot = LocalPenguinMascotState.current
            val mascotActions = LocalPenguinMascotActions.current
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PenguinMascotCanvas(
                            outfit = mascot.equippedOutfit,
                            accessory = mascot.equippedAccessory,
                            hat = mascot.equippedHat,
                            scarf = mascot.equippedScarf,
                            happinessLevel = mascot.happinessLevel,
                            hungerLevel = mascot.hungerLevel,
                            mood = mascot.reactionMood,
                            reactionNonce = mascot.reactionNonce,
                            animationsEnabled = mascot.animationsEnabled,
                            size = 74.dp,
                            onTap = mascotActions.onTapPenguin,
                            onPet = mascotActions.onPetPenguin,
                            modifier = Modifier.testTag("home_penguin_canvas")
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${mascot.petName} • ${mascot.fishCount} 🐟",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    IconButton(
                                        onClick = mascotActions.onToggleSoundMute,
                                        modifier = Modifier
                                            .size(34.dp)
                                            .testTag("penguin_mute_sound_button")
                                    ) {
                                        Icon(
                                            imageVector = if (mascot.soundEnabled) {
                                                Icons.AutoMirrored.Filled.VolumeUp
                                            } else {
                                                Icons.AutoMirrored.Filled.VolumeOff
                                            },
                                            contentDescription = if (mascot.soundEnabled) {
                                                "Silenciar sonidos de Pingüinito"
                                            } else {
                                                "Activar sonidos de Pingüinito"
                                            },
                                            tint = if (mascot.soundEnabled) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Surface(
                                        color = semantics.gold.copy(alpha = 0.16f),
                                        shape = MaterialTheme.shapes.extraSmall
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.LocalFireDepartment,
                                                contentDescription = "Racha de estudio",
                                                tint = semantics.gold,
                                                modifier = Modifier.size(13.dp)
                                            )
                                            Text(
                                                text = "${mascot.studyStreakDays}d",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = semantics.gold
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                text = "${mascot.moodLabel} • ${mascot.equippedOutfit.title}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Saciedad ${mascot.hungerLevel}%", style = MaterialTheme.typography.labelSmall)
                                LinearProgressIndicator(
                                    progress = { mascot.hungerLevel / 100f },
                                    modifier = Modifier.weight(1f).height(5.dp)
                                )
                                Text("Ánimo ${mascot.happinessLevel}%", style = MaterialTheme.typography.labelSmall, color = semantics.success)
                            }
                        }
                    }

                    // Playful companion speech bubble (tap greeting, study reminder, or hunger cue)
                    val bubbleText = mascot.reactionMessage
                        ?: "¡Toca a ${mascot.petName} para interactuar!"
                    Surface(
                        onClick = mascotActions.onTapPenguin,
                        color = MaterialTheme.colorScheme.surface,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth().testTag("home_penguin_bubble")
                    ) {
                        Text(
                            text = "“$bubbleText”",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = mascotActions.onFeedPenguin,
                            enabled = mascot.fishCount >= 1,
                            modifier = Modifier.weight(1f).testTag("home_feed_penguin_button")
                        ) {
                            Icon(Icons.Default.Restaurant, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Alimentar (-1 🐟)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        FilledTonalButton(
                            onClick = mascotActions.onCareForPenguin,
                            modifier = Modifier.testTag("home_care_penguin_button")
                        ) {
                            Icon(Icons.Default.Favorite, contentDescription = null, tint = Color(0xFFF43F5E), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Mimar")
                        }
                        OutlinedButton(
                            onClick = mascotActions.onOpenWardrobe,
                            modifier = Modifier.testTag("open_penguin_wardrobe_button")
                        ) {
                            Text("Armario")
                        }
                    }
                }
            }
        }

        // Multi-Topic Selector
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp)) {
                    MultiTopicSelectorRow(
                        topics = topics,
                        selectedTopicIds = selectedTopicIds,
                        onToggleTopic = onToggleTopic,
                        onSelectAll = onSelectAllTopics,
                        onAddNewTopicClick = onOpenNewTopicDialog
                    )
                    val activeTopics = topics.filter { it.id in selectedTopicIds }
                    if (topics.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("dojo_concept_coverage_card")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.AccountTree,
                                            contentDescription = "Cobertura del mapa de conceptos",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = if (selectedTopicIds.isEmpty()) {
                                                "Cobertura y dominio (todos los temas)"
                                            } else {
                                                "Cobertura y dominio (temas activos)"
                                            },
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (activeTopicsCoverage.total > 0) {
                                        val pct = (activeTopicsCoverage.masteredRatio * 100f).toInt()
                                        Text(
                                            text = "$pct% dominado",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = semantics.success
                                        )
                                    }
                                }
                                if (activeTopicsCoverage.total > 0) {
                                    Text(
                                        text = activeTopicsCoverage.formatSummaryLine(),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.testTag("dojo_concept_coverage_summary_text")
                                    )
                                    LinearProgressIndicator(
                                        progress = { activeTopicsCoverage.masteredRatio.coerceIn(0f, 1f) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                    )
                                } else {
                                    Text(
                                        text = "Sin mapa de conceptos aún en estos temas. Pulsa \"Generar mapa\" en Biblioteca.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    if (activeTopics.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Clase guiada por tema activo",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(6.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            activeTopics.forEach { topic ->
                                val topicCov = topicCoverageSummaries[topic.id]
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = topic.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (topicCov != null && topicCov.total > 0) {
                                                Text(
                                                    text = topicCov.formatSummaryLine(),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        FilledTonalButton(
                                            onClick = {
                                                guidedClassPreselectedTopicId = topic.id
                                                showGuidedClassLauncherSheet = true
                                            },
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("guided_class_active_topic_button_${topic.id}")
                                        ) {
                                            Icon(
                                                Icons.Default.School,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text("Dar la clase")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Quick Study Plan & Spaced Repetition Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.EventAvailable,
                            contentDescription = "Plan de estudio",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                        Column {
                            val daysTxt = when (val d = studyPlanOverview.daysRemaining) {
                                null -> "Sin fecha de examen"
                                0 -> "¡Examen hoy!"
                                1 -> "Falta 1 día para el examen"
                                else -> "Faltan $d días • ${studyPlanOverview.examTitle}"
                            }
                            Text(
                                text = daysTxt,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${studyPlanOverview.totalDueCards} tarjetas pendientes (${studyPlanOverview.totalFailedCards} prioritarias)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = onOpenPlanTab,
                        modifier = Modifier.testTag("home_open_plan_button")
                    ) {
                        Text("Ver Plan")
                    }
                }
            }
        }

        // Study Modes: Featured Smart Review + Compact 2-column grid
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                        ToriiGateMotifIcon(size = 20.dp)
                        Text(
                            text = "Entrenamiento",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    PaperLanternMotifIcon(size = 18.dp)
                }
                SeigaihaWaveDivider()
            }
        }

        // Featured: Repaso Inteligente
        item {
            val hasDue = smartReviewDueCount > 0
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(
                    containerColor = if (hasDue) {
                        MaterialTheme.colorScheme.primaryContainer.copy(
                            alpha = if (semantics.isDark) 0.36f else 0.56f
                        )
                    } else {
                        MaterialTheme.colorScheme.surface
                    }
                ),
                border = BorderStroke(
                    width = if (hasDue) 1.25.dp else 1.dp,
                    color = if (hasDue) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.58f)
                    } else {
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)
                    }
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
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
                            Surface(
                                color = if (hasDue) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
                                } else {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f)
                                },
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.size(40.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Replay,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Repaso Inteligente",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2
                                )
                                Text(
                                    text = "Conceptos vencidos según tu examen.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            color = if (hasDue) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                            } else {
                                semantics.success.copy(alpha = 0.16f)
                            },
                            shape = MaterialTheme.shapes.small
                        ) {
                            Text(
                                text = if (hasDue) "$smartReviewDueCount pendientes" else "Al día",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (hasDue) MaterialTheme.colorScheme.primary else semantics.success,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                            )
                        }
                    }
                    Button(
                        onClick = { onStartStudyMode(StudyMode.SMART_REVIEW) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("launch_smart_review")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (hasDue) "Repasar ahora" else "Abrir repaso")
                    }
                }
            }
        }

        // Remaining 6 modes in a compact 2-column grid
        item {
            val modeTiles = listOf(
                DojoModeTile(
                    title = "Examen Oral en Vivo",
                    subtitle = "Habla en tiempo real.",
                    icon = Icons.Default.RecordVoiceOver,
                    testTag = "launch_live_oral_exam",
                    aiNote = "Usa IA",
                    statusNote = if (!isOnline) "Requiere red" else null,
                    onClick = { onStartStudyMode(StudyMode.LIVE_ORAL_EXAM) }
                ),
                DojoModeTile(
                    title = "Chat con Tutor",
                    subtitle = "Conversa sobre tus PDFs.",
                    icon = Icons.Default.Forum,
                    testTag = "launch_tutor_chat",
                    aiNote = "Usa IA",
                    onClick = { onStartStudyMode(StudyMode.TUTOR_CHAT) }
                ),
                DojoModeTile(
                    title = "Recuerdo Activo",
                    subtitle = "Explica de memoria.",
                    icon = Icons.Default.AutoAwesome,
                    testTag = "launch_active_study",
                    aiNote = "Usa IA",
                    onClick = { onStartStudyMode(StudyMode.ACTIVE_STUDY) }
                ),
                DojoModeTile(
                    title = "Tarjetas",
                    subtitle = "Repaso breve con página.",
                    icon = Icons.Default.Style,
                    testTag = "launch_flashcards",
                    aiNote = "IA si faltan",
                    onClick = { onStartStudyMode(StudyMode.FLASHCARDS) }
                ),
                DojoModeTile(
                    title = "Examen Infinito",
                    subtitle = "Preguntas sin repetir.",
                    icon = Icons.Default.Quiz,
                    testTag = "launch_infinite_exam",
                    aiNote = "Usa IA",
                    onClick = { onStartStudyMode(StudyMode.INFINITE_EXAM) }
                ),
                DojoModeTile(
                    title = "Simulacro",
                    subtitle = "Sin pistas, con nota.",
                    icon = Icons.Default.BarChart,
                    testTag = "launch_exam_simulation",
                    aiNote = "Usa IA",
                    onClick = { onStartStudyMode(StudyMode.EXAM_SIMULATION) }
                )
            )
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                modeTiles.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        pair.forEach { tile ->
                            DojoCompactModeCard(
                                tile = tile,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                        }
                        if (pair.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // Quick Library CTA if user has no PDFs yet
        if (storageStats.pdfCount == 0) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        val countryTheme = LocalCountryTheme.current
                        Image(
                            painter = painterResource(id = countryTheme.libraryPenguinDrawableRes()),
                            contentDescription = "Biblioteca vacía de ${countryTheme.countryName}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(68.dp)
                                .clip(MaterialTheme.shapes.medium)
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Agrega tus primeros PDFs",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Organízalos por tema y empieza a estudiar.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = onOpenLibraryTab,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Default.MenuBook, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Ir a Biblioteca")
                            }
                        }
                    }
                }
            }
        }

        // Recent Exam / Session Scores
        if (recentSessions.isNotEmpty()) {
            item {
                Text(
                    "Últimas sesiones",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
            items(recentSessions.take(3), key = { "sess_${it.id}" }) { session ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "${StudyMode.fromId(session.mode).title} • ${session.topicNamesSummary}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (session.failedTopicsSummary.isNotBlank()) {
                                Text(
                                    "Repasar: ${session.failedTopicsSummary}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else {
                                Text(
                                    "${session.correctCount}/${session.totalQuestions} aciertos",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = semantics.success
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "${session.scorePercent}%",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (session.scorePercent >= 70) semantics.success else semantics.gold
                        )
                    }
                }
            }
        }

        // Error History
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Errores (${errorHistory.count { !it.resolved }} pendientes)",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (errorHistory.isNotEmpty()) {
                    TextButton(
                        onClick = { showDeleteAllErrorsConfirm = true },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("delete_all_errors_button")
                    ) {
                        Icon(
                            Icons.Default.DeleteOutline,
                            contentDescription = "Borrar todos los errores",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Borrar todos", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        if (errorHistory.isEmpty()) {
            item {
                Text(
                    "Aún no tienes errores guardados.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(errorHistory.take(15), key = { "err_${it.id}" }) { entry ->
                ErrorHistoryCard(
                    entry = entry,
                    onRepeat = { onRepeatError(entry) },
                    onMarkResolved = { onMarkErrorResolved(entry.id) },
                    onRequestDelete = { errorPendingDelete = entry }
                )
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}

private data class DojoModeTile(
    val title: String,
    val subtitle: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val testTag: String,
    val aiNote: String? = null,
    val statusNote: String? = null,
    val onClick: () -> Unit
)

@Composable
private fun DojoCompactModeCard(
    tile: DojoModeTile,
    modifier: Modifier = Modifier
) {
    val semantics = LocalSenseiSemanticColors.current
    Card(
        onClick = tile.onClick,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
        modifier = modifier
            .heightIn(min = 122.dp)
            .testTag(tile.testTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.50f),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = tile.icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = tile.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 3
                )
                Text(
                    text = tile.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3
                )
                if (tile.statusNote != null) {
                    Text(
                        text = tile.statusNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = semantics.gold,
                        maxLines = 2
                    )
                }
            }
            if (tile.aiNote != null) {
                Spacer(modifier = Modifier.weight(1f))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = "Puede consumir cuota de IA",
                        tint = semantics.gold,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = tile.aiNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2
                    )
                }
            }
        }
    }
}

@Composable
private fun ErrorHistoryCard(
    entry: ErrorHistoryEntity,
    onRepeat: () -> Unit,
    onMarkResolved: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val semantics = LocalSenseiSemanticColors.current
    val dateStr = SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date(entry.timestamp))
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
        colors = CardDefaults.cardColors(
            containerColor = if (entry.resolved) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.surface
        )
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (entry.resolved) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = if (entry.resolved) semantics.success else MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        "${entry.topicName} • $dateStr",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onRequestDelete,
                    modifier = Modifier.testTag("delete_error_${entry.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Eliminar este error",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Text(entry.questionText, style = MaterialTheme.typography.titleMedium)
            Text("a) Qué falló: ${entry.whatIsWrong}", style = MaterialTheme.typography.bodyMedium)
            Text("b) Por qué: ${entry.whyIsWrong}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("c) Correcto: ${entry.howToFix}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onRepeat,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("repeat_error_${entry.id}")
                ) {
                    Icon(Icons.Default.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Repetir")
                }
                if (!entry.resolved) {
                    OutlinedButton(
                        onClick = onMarkResolved,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("resolve_error_${entry.id}")
                    ) {
                        Text("Dominado")
                    }
                }
            }
        }
    }
}
