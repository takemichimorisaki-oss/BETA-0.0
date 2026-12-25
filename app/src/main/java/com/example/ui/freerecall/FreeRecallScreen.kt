package com.example.ui.freerecall

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.AppContainer
import com.example.model.PenguinReactionMood
import com.example.ui.components.CharacterAvatarBadge
import com.example.ui.components.ConnectivityStatusPill
import com.example.ui.components.LocalPenguinMascotState
import com.example.ui.components.PenguinFishPill
import com.example.ui.components.PenguinMascotCanvas
import androidx.compose.ui.platform.LocalContext
import com.example.ui.theme.LocalSenseiSemanticColors
import com.example.ui.theme.PlusJakartaFontFamily
import com.example.voice.gemini.GeminiTtsBar
import com.example.voice.gemini.GeminiTtsService
import com.example.voice.gemini.StopGeminiTtsOnDispose
import com.example.voice.supertonic.LocalSupertonicReader

@Composable
fun FreeRecallHost(
    appContainer: AppContainer,
    initialSelectedTopicIds: Set<Long>,
    onOpenLibrary: () -> Unit,
    onOpenPersonalitySheet: () -> Unit,
    onOpenConnectivityDialog: () -> Unit,
    onPenguinReact: (PenguinReactionMood, String) -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val factory = remember(appContainer, initialSelectedTopicIds) {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return FreeRecallViewModel(
                    container = appContainer,
                    initialSelectedTopicIds = initialSelectedTopicIds,
                    onPenguinReact = onPenguinReact
                ) as T
            }
        }
    }
    val vm: FreeRecallViewModel = viewModel(
        key = "free_recall_${initialSelectedTopicIds.sorted().joinToString("_")}",
        factory = factory
    )
    val state by vm.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        vm.loadLibrary()
    }

    FreeRecallScreen(
        state = state,
        onSelectPdf = vm::selectPdf,
        onSelectMode = vm::selectMode,
        onSelectTopic = vm::selectTopic,
        onSelectSection = vm::selectSection,
        onRangeStartChange = vm::updateRangeStart,
        onRangeEndChange = vm::updateRangeEnd,
        onStartWriting = vm::startWritingFromMemory,
        onMemoryTextChange = vm::updateUserMemoryText,
        onCompare = vm::compareMemoryText,
        onBackToSelect = vm::backToSelectFragment,
        onContinueAfterResults = vm::continueAfterResults,
        onFollowUpAnswerChange = vm::updateFollowUpAnswer,
        onSubmitFollowUp = vm::submitFollowUpAnswer,
        onOverrideFollowUp = vm::overrideFollowUpResult,
        onNextFollowUp = vm::nextFollowUpQuestion,
        onStartAnother = vm::startAnotherRecall,
        onOpenLibrary = onOpenLibrary,
        onOpenPersonalitySheet = onOpenPersonalitySheet,
        onOpenConnectivityDialog = onOpenConnectivityDialog,
        onExit = onExit,
        modifier = modifier
    )
}

@Composable
fun FreeRecallScreen(
    state: FreeRecallUiState,
    onSelectPdf: (Long) -> Unit,
    onSelectMode: (FreeRecallSelectionMode) -> Unit,
    onSelectTopic: (Long) -> Unit,
    onSelectSection: (String?) -> Unit,
    onRangeStartChange: (String) -> Unit,
    onRangeEndChange: (String) -> Unit,
    onStartWriting: () -> Unit,
    onMemoryTextChange: (String) -> Unit,
    onCompare: () -> Unit,
    onBackToSelect: () -> Unit,
    onContinueAfterResults: () -> Unit,
    onFollowUpAnswerChange: (String) -> Unit,
    onSubmitFollowUp: () -> Unit,
    onOverrideFollowUp: (Boolean) -> Unit,
    onNextFollowUp: () -> Unit,
    onStartAnother: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenPersonalitySheet: () -> Unit,
    onOpenConnectivityDialog: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val supertonicReader = LocalSupertonicReader.current
    LaunchedEffect(Unit) { supertonicReader?.stop() }
    StopGeminiTtsOnDispose(ownerId = "free_recall")

    BackHandler {
        when (state.phase) {
            FreeRecallPhase.SELECT_FRAGMENT, FreeRecallPhase.COMPLETED -> onExit()
            FreeRecallPhase.WRITE_MEMORY -> onBackToSelect()
            FreeRecallPhase.RESULTS, FreeRecallPhase.FOLLOW_UP_QUESTIONS -> onExit()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .navigationBarsPadding()
        ) {
            FreeRecallTopBar(
                state = state,
                onBackClick = {
                    if (state.phase == FreeRecallPhase.WRITE_MEMORY) onBackToSelect() else onExit()
                },
                onOpenConnectivityDialog = onOpenConnectivityDialog,
                onOpenPersonalitySheet = onOpenPersonalitySheet
            )

            when (state.phase) {
                FreeRecallPhase.SELECT_FRAGMENT -> SelectFragmentPhaseView(
                    state = state,
                    onSelectPdf = onSelectPdf,
                    onSelectMode = onSelectMode,
                    onSelectTopic = onSelectTopic,
                    onSelectSection = onSelectSection,
                    onRangeStartChange = onRangeStartChange,
                    onRangeEndChange = onRangeEndChange,
                    onStartWriting = onStartWriting,
                    onOpenLibrary = onOpenLibrary,
                    modifier = Modifier.weight(1f)
                )

                FreeRecallPhase.WRITE_MEMORY -> WriteMemoryPhaseView(
                    state = state,
                    onMemoryTextChange = onMemoryTextChange,
                    onCompare = onCompare,
                    onBackToSelect = onBackToSelect,
                    modifier = Modifier.weight(1f)
                )

                FreeRecallPhase.RESULTS -> ResultsPhaseView(
                    state = state,
                    onContinue = onContinueAfterResults,
                    onStartAnother = onStartAnother,
                    modifier = Modifier.weight(1f)
                )

                FreeRecallPhase.FOLLOW_UP_QUESTIONS -> FollowUpQuestionsPhaseView(
                    state = state,
                    onAnswerChange = onFollowUpAnswerChange,
                    onSubmit = onSubmitFollowUp,
                    onOverride = onOverrideFollowUp,
                    onNext = onNextFollowUp,
                    modifier = Modifier.weight(1f)
                )

                FreeRecallPhase.COMPLETED -> CompletedPhaseView(
                    state = state,
                    onStartAnother = onStartAnother,
                    onExit = onExit,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun FreeRecallTopBar(
    state: FreeRecallUiState,
    onBackClick: () -> Unit,
    onOpenConnectivityDialog: () -> Unit,
    onOpenPersonalitySheet: () -> Unit
) {
    val mascot = LocalPenguinMascotState.current
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        tonalElevation = 1.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onBackClick,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("free_recall_back_button")
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Volver",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (state.phase == FreeRecallPhase.WRITE_MEMORY) "Cambiar" else "Salir")
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PenguinFishPill()
                    ConnectivityStatusPill(isOnline = state.isOnline, onClick = onOpenConnectivityDialog)
                }

                OutlinedButton(
                    onClick = onOpenPersonalitySheet,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("free_recall_tutor_button")
                ) {
                    CharacterAvatarBadge(personality = state.personality, size = 20.dp)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        state.personality.characterName,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Recuerdo Activo",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = PlusJakartaFontFamily,
                        fontWeight = FontWeight.Bold
                    )
                )
                val stepLabel = when (state.phase) {
                    FreeRecallPhase.SELECT_FRAGMENT -> "Paso 1 • Elegir fragmento"
                    FreeRecallPhase.WRITE_MEMORY -> "Paso 2 • Escribir de memoria"
                    FreeRecallPhase.RESULTS -> "Paso 3 • Comparación"
                    FreeRecallPhase.FOLLOW_UP_QUESTIONS -> "Paso 4 • Preguntas de fallo"
                    FreeRecallPhase.COMPLETED -> "Completado"
                }
                Text(
                    text = stepLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun SelectFragmentPhaseView(
    state: FreeRecallUiState,
    onSelectPdf: (Long) -> Unit,
    onSelectMode: (FreeRecallSelectionMode) -> Unit,
    onSelectTopic: (Long) -> Unit,
    onSelectSection: (String?) -> Unit,
    onRangeStartChange: (String) -> Unit,
    onRangeEndChange: (String) -> Unit,
    onStartWriting: () -> Unit,
    onOpenLibrary: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (state.isLoadingLibrary) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    if (state.pdfs.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        Icons.Default.LibraryBooks,
                        contentDescription = null,
                        modifier = Modifier.size(44.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Tu Biblioteca está vacía",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "Importa un PDF en la Biblioteca para elegir un tema o rango de páginas y practicar Recuerdo Activo.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onOpenLibrary,
                        modifier = Modifier.testTag("free_recall_go_library_button")
                    ) {
                        Text("Ir a la Biblioteca")
                    }
                }
            }
        }
        return
    }

    val selectedPdf = state.selectedPdf

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        Icons.Default.Psychology,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Escribe de memoria, sin ver el PDF",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "Elige un documento y un tema o rango de páginas. Gemini comparará tu texto solo con ese fragmento.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "1. Documento de la Biblioteca",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                )
                state.pdfs.forEach { pwt ->
                    val isSelected = pwt.pdf.id == state.selectedPdfId
                    val title = pwt.pdf.title.ifBlank { pwt.pdf.originalFileName }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectPdf(pwt.pdf.id) }
                            .testTag("free_recall_pdf_${pwt.pdf.id}"),
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                        },
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                Icons.Default.PictureAsPdf,
                                contentDescription = null,
                                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val topicNames = pwt.topics.joinToString(", ") { it.name }.ifBlank { "Sin tema asignado" }
                                Text(
                                    text = "${pwt.pdf.pageCount} págs. • $topicNames",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    Icons.Default.CheckCircle,
                                    contentDescription = "Seleccionado",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        if (selectedPdf != null) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "2. Elige qué fragmento recordar",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FreeRecallSelectionMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = state.selectionMode == mode,
                                    onClick = { onSelectMode(mode) },
                                    label = { Text(mode.label, maxLines = 1) },
                                    modifier = Modifier.testTag("free_recall_mode_${mode.name.lowercase()}")
                                )
                            }
                        }

                        if (state.selectionMode == FreeRecallSelectionMode.BY_TOPIC) {
                            if (state.availableTopicsForPdf.isNotEmpty()) {
                                Text(
                                    text = "Tema asociado:",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    state.availableTopicsForPdf.forEach { topic ->
                                        FilterChip(
                                            selected = state.selectedTopicId == topic.id,
                                            onClick = { onSelectTopic(topic.id) },
                                            label = { Text(topic.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                        )
                                    }
                                }
                            }

                            if (state.availableSectionsForPdf.isNotEmpty()) {
                                Text(
                                    text = "Subtema / apartado del PDF:",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    state.availableSectionsForPdf.forEach { sec ->
                                        val isSecSelected = state.selectedSectionKey == sec.key
                                        Surface(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { onSelectSection(sec.key) },
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (isSecSelected) {
                                                MaterialTheme.colorScheme.secondaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                            },
                                            border = if (isSecSelected) {
                                                BorderStroke(1.2.dp, MaterialTheme.colorScheme.secondary)
                                            } else null
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = sec.label,
                                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    text = "Págs. ${sec.startPage}–${sec.endPage}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = "Documento con ${selectedPdf.pdf.pageCount} página(s). Indica el rango:",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                OutlinedTextField(
                                    value = state.rangeStartPageText,
                                    onValueChange = onRangeStartChange,
                                    label = { Text("Desde pág.") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("free_recall_start_page_input")
                                )
                                OutlinedTextField(
                                    value = state.rangeEndPageText,
                                    onValueChange = onRangeEndChange,
                                    label = { Text("Hasta pág.") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("free_recall_end_page_input")
                                )
                            }
                        }
                    }
                }
            }
        }

        if (state.validationError != null) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = state.validationError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }
        }

        item {
            Button(
                onClick = onStartWriting,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("free_recall_start_writing_button")
            ) {
                Icon(Icons.Default.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Escribir de memoria", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
            }
        }
    }
}

@Composable
private fun WriteMemoryPhaseView(
    state: FreeRecallUiState,
    onMemoryTextChange: (String) -> Unit,
    onCompare: () -> Unit,
    onBackToSelect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val fragment = state.activeFragment ?: return
    val wordCount = remember(state.userMemoryText) {
        state.userMemoryText.trim().split(Regex("\\s+")).count { it.isNotBlank() }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = fragment.documentTitle,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${fragment.selectionLabel} • ${fragment.pageRangeLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = "El PDF está oculto para que recuerdes activamente. Escribe todo lo que sepas con tus palabras.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                    )
                    if (fragment.isTruncated) {
                        Text(
                            text = "Nota: se evaluará hasta el límite seguro de este fragmento (${fragment.pageRangeLabel}).",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                        )
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = state.userMemoryText,
                onValueChange = onMemoryTextChange,
                label = { Text("Escribe de memoria lo que recuerdas") },
                placeholder = {
                    Text("Ejemplo: En esta sección se define..., sus partes son..., y el mecanismo consiste en...")
                },
                enabled = !state.isComparing,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 210.dp)
                    .testTag("free_recall_memory_input")
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "$wordCount palabra(s)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Sin pistas ni acceso al PDF",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (state.compareError != null) {
            val isSafetyMessage = state.compareError == com.example.model.TutorCrisisSafety.CRISIS_RESPONSE_MESSAGE
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isSafetyMessage) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.errorContainer
                        }
                    ),
                    border = BorderStroke(
                        1.dp,
                        if (isSafetyMessage) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                        } else {
                            MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                        }
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = if (isSafetyMessage) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                }
                            )
                            Text(
                                text = if (isSafetyMessage) "Tu bienestar es primero" else "Conservamos tu texto",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (isSafetyMessage) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                }
                            )
                        }
                        Text(
                            text = state.compareError,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isSafetyMessage) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            }
                        )
                        if (!isSafetyMessage) {
                            Button(
                                onClick = onCompare,
                                modifier = Modifier.testTag("free_recall_retry_button")
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Reintentar")
                            }
                        }
                    }
                }
            }
        }

        item {
            if (state.isComparing) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Text(
                            text = state.compareStatusText.ifBlank { "Comparando con tu fragmento del PDF..." },
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onBackToSelect,
                        modifier = Modifier.height(50.dp)
                    ) {
                        Text("Otro tema")
                    }
                    Button(
                        onClick = onCompare,
                        enabled = state.userMemoryText.trim().length >= 10,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("free_recall_compare_button")
                    ) {
                        Icon(Icons.Default.CompareArrows, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Comparar", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultsPhaseView(
    state: FreeRecallUiState,
    onContinue: () -> Unit,
    onStartAnother: () -> Unit,
    modifier: Modifier = Modifier
) {
    val result = state.comparisonResult ?: return
    val appContext = LocalContext.current
    val geminiTts = remember(appContext) { GeminiTtsService.getInstance(appContext) }
    val geminiTtsUi by geminiTts.uiState.collectAsStateWithLifecycle()
    val semantics = LocalSenseiSemanticColors.current
    val isPassing = result.gradeOutOf10 >= 7
    var showOriginalText by remember { mutableStateOf(false) }

    val readableSummary = remember(result) {
        buildString {
            append("Nota: ${result.gradeOutOf10} sobre 10. ")
            if (result.summaryFeedback.isNotBlank()) append(result.summaryFeedback).append(" ")
            if (result.correctPoints.isNotEmpty()) {
                append("Correcto: ")
                append(result.correctPoints.joinToString(". ") { it.text })
                append(". ")
            }
            if (result.incompletePoints.isNotEmpty()) {
                append("Incompleto: ")
                append(result.incompletePoints.joinToString(". ") { it.text })
                append(". ")
            }
            if (result.errorPoints.isNotEmpty()) {
                append("Errores: ")
                append(result.errorPoints.joinToString(". ") { it.text })
                append(". ")
            }
            if (result.forgottenPoints.isNotEmpty()) {
                append("Lo que olvidaste: ")
                append(result.forgottenPoints.joinToString(". ") { it.text })
                append(".")
            }
        }
    }
    val resultsEventKey = "fr_results_${result.documentTitle}_${result.gradeOutOf10}_${result.summaryFeedback.hashCode()}"

    LaunchedEffect(resultsEventKey, readableSummary, geminiTtsUi.autoReadEnabled) {
        if (!geminiTtsUi.autoReadEnabled) return@LaunchedEffect
        val cur = geminiTts.uiState.value
        if (cur.activeEventKey == resultsEventKey && (cur.isGenerating || cur.isPlaying)) return@LaunchedEffect
        if (cur.completedEventKey == resultsEventKey) return@LaunchedEffect
        geminiTts.speak(
            text = readableSummary,
            personality = state.personality,
            eventKey = resultsEventKey,
            ignoreAutoReadFlag = false,
            ownerId = "free_recall"
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            GeminiTtsBar(
                service = geminiTts,
                personality = state.personality,
                currentText = readableSummary,
                currentEventKey = resultsEventKey,
                ownerId = "free_recall"
            )
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (isPassing) {
                        semantics.success.copy(alpha = 0.14f)
                    } else {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                    }
                ),
                border = BorderStroke(
                    width = 1.2.dp,
                    color = if (isPassing) semantics.success.copy(alpha = 0.45f) else MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Nota de tu texto inicial",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${result.gradeOutOf10} / 10",
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontFamily = PlusJakartaFontFamily,
                                    fontWeight = FontWeight.ExtraBold
                                ),
                                color = if (isPassing) semantics.success else MaterialTheme.colorScheme.error
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, semantics.gold.copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = "+${result.fishEarned} ${if (result.fishEarned == 1) "pescado" else "pescados"} 🐟",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = semantics.gold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }

                    Text(
                        text = result.summaryFeedback,
                        style = MaterialTheme.typography.bodyMedium
                    )

                    Text(
                        text = "Fuente: ${result.documentTitle} • ${result.pageRangeLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (state.savedToStats) {
                        HorizontalDivider()
                        Text(
                            text = buildString {
                                append("Guardado en estadísticas")
                                if (state.savedErrorsCount > 0) append(" • ${state.savedErrorsCount} error(es) al historial")
                                if (state.savedSpacedConceptsCount > 0) append(" • ${state.savedSpacedConceptsCount} concepto(s) en repaso espaciado")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        if (result.correctPoints.isNotEmpty()) {
            item {
                PointsSectionCard(
                    title = "✅ Correcto (${result.correctPoints.size})",
                    accentColor = semantics.success,
                    icon = Icons.Default.CheckCircle,
                    points = result.correctPoints
                )
            }
        }

        if (result.incompletePoints.isNotEmpty()) {
            item {
                PointsSectionCard(
                    title = "⚠️ Incompleto (${result.incompletePoints.size})",
                    accentColor = semantics.gold,
                    icon = Icons.Default.Warning,
                    points = result.incompletePoints
                )
            }
        }

        if (result.errorPoints.isNotEmpty()) {
            item {
                PointsSectionCard(
                    title = "❌ Errores (${result.errorPoints.size})",
                    accentColor = MaterialTheme.colorScheme.error,
                    icon = Icons.Default.ErrorOutline,
                    points = result.errorPoints
                )
            }
        }

        if (result.forgottenPoints.isNotEmpty()) {
            item {
                PointsSectionCard(
                    title = "Lo que olvidé (${result.forgottenPoints.size})",
                    accentColor = MaterialTheme.colorScheme.tertiary,
                    icon = Icons.Default.HelpOutline,
                    points = result.forgottenPoints
                )
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showOriginalText = !showOriginalText }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Ver mi texto original",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Icon(
                            if (showOriginalText) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (showOriginalText) "Ocultar" else "Mostrar"
                        )
                    }
                    AnimatedVisibility(visible = showOriginalText) {
                        Text(
                            text = state.userMemoryText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
                        )
                    }
                }
            }
        }

        item {
            if (result.questionsToAsk.isNotEmpty()) {
                Button(
                    onClick = onContinue,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("free_recall_go_followups_button")
                ) {
                    Text(
                        text = "Responder ${result.questionsToAsk.size} preguntas de refuerzo",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    Spacer(Modifier.width(8.dp))
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Sin fallos ni olvidos detectados: omitimos las 3 preguntas de refuerzo.",
                        style = MaterialTheme.typography.bodySmall,
                        color = semantics.success
                    )
                    Button(
                        onClick = onContinue,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("free_recall_finish_no_errors_button")
                    ) {
                        Text("Ver resumen final", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    }
                    OutlinedButton(
                        onClick = onStartAnother,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Elegir otro fragmento")
                    }
                }
            }
        }
    }
}

@Composable
private fun PointsSectionCard(
    title: String,
    accentColor: Color,
    icon: ImageVector,
    points: List<FreeRecallPoint>
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = accentColor
                )
            }
            points.forEachIndexed { idx, pt ->
                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = pt.text,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Surface(
                        color = accentColor.copy(alpha = 0.11f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = pt.citationLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = accentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    if (pt.quote.isNotBlank()) {
                        Text(
                            text = "«${pt.quote}»",
                            style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FollowUpQuestionsPhaseView(
    state: FreeRecallUiState,
    onAnswerChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onOverride: (Boolean) -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val result = state.comparisonResult ?: return
    val appContext = LocalContext.current
    val geminiTts = remember(appContext) { GeminiTtsService.getInstance(appContext) }
    val geminiTtsUi by geminiTts.uiState.collectAsStateWithLifecycle()
    val total = result.questionsToAsk.size
    val question = state.activeFollowUpQuestion ?: return
    val semantics = LocalSenseiSemanticColors.current
    val currentFeedback = state.followUpCurrentResult
    val activeFollowUpReadableText = remember(question.questionText, question.expectedAnswer, currentFeedback) {
        currentFeedback?.let { fb ->
            buildString {
                append(fb.verdict.label).append(". ")
                if (fb.feedback.isNotBlank()) append(fb.feedback).append(" ")
                append("Respuesta según el documento: ").append(question.expectedAnswer)
            }
        } ?: question.questionText
    }
    val activeFollowUpEventKey = remember(state.followUpIndex, question.questionText, currentFeedback?.verdict) {
        if (currentFeedback != null) {
            "fr_fu_fb_${state.followUpIndex}_${currentFeedback.verdict}"
        } else {
            "fr_fu_q_${state.followUpIndex}_${question.questionText.hashCode()}"
        }
    }

    LaunchedEffect(activeFollowUpEventKey, activeFollowUpReadableText, geminiTtsUi.autoReadEnabled) {
        if (activeFollowUpReadableText.isNotBlank() && activeFollowUpEventKey.isNotEmpty()) {
            if (!geminiTtsUi.autoReadEnabled) return@LaunchedEffect
            val cur = geminiTts.uiState.value
            if (cur.activeEventKey == activeFollowUpEventKey && (cur.isGenerating || cur.isPlaying)) return@LaunchedEffect
            if (cur.completedEventKey == activeFollowUpEventKey) return@LaunchedEffect
            geminiTts.speak(
                text = activeFollowUpReadableText,
                personality = state.personality,
                eventKey = activeFollowUpEventKey,
                ignoreAutoReadFlag = false,
                ownerId = "free_recall"
            )
        } else {
            geminiTts.stopIfOwner("free_recall")
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            GeminiTtsBar(
                service = geminiTts,
                personality = state.personality,
                currentText = activeFollowUpReadableText,
                currentEventKey = activeFollowUpEventKey,
                ownerId = "free_recall"
            )
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Pregunta ${state.followUpIndex + 1} de $total",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "Solo fallos y olvidos",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                LinearProgressIndicator(
                    progress = { (state.followUpIndex + 1).toFloat() / total.coerceAtLeast(1).toFloat() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                )
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = question.citationLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Text(
                        text = question.questionText,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
            }
        }

        item {
            OutlinedTextField(
                value = state.followUpAnswerText,
                onValueChange = onAnswerChange,
                label = { Text("Tu respuesta") },
                enabled = currentFeedback == null,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 110.dp)
                    .testTag("free_recall_followup_input")
            )
        }

        if (currentFeedback == null) {
            item {
                Button(
                    onClick = onSubmit,
                    enabled = state.followUpAnswerText.trim().isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("free_recall_followup_submit_button")
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Comprobar respuesta")
                }
            }
        } else {
            item {
                val accent = when (currentFeedback.verdict) {
                    FreeRecallFollowUpVerdict.CORRECT -> semantics.success
                    FreeRecallFollowUpVerdict.PARTIAL -> semantics.gold
                    FreeRecallFollowUpVerdict.INCORRECT -> MaterialTheme.colorScheme.error
                }
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = accent.copy(alpha = 0.12f)),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = currentFeedback.verdict.label,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = accent
                        )
                        Text(text = currentFeedback.feedback, style = MaterialTheme.typography.bodySmall)
                        HorizontalDivider()
                        Text(
                            text = "Respuesta según el PDF:",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(text = question.expectedAnswer, style = MaterialTheme.typography.bodyMedium)
                        if (question.sourceQuote.isNotBlank()) {
                            Text(
                                text = "«${question.sourceQuote}» (${question.citationLabel})",
                                style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onOverride(false) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Me faltó")
                            }
                            OutlinedButton(
                                onClick = { onOverride(true) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("La sabía")
                            }
                        }
                    }
                }
            }
            item {
                Button(
                    onClick = onNext,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("free_recall_followup_next_button")
                ) {
                    Text(if (state.hasMoreFollowUpQuestions) "Siguiente pregunta" else "Ver resumen final")
                    Spacer(Modifier.width(8.dp))
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun CompletedPhaseView(
    state: FreeRecallUiState,
    onStartAnother: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val result = state.comparisonResult ?: return
    val appContext = LocalContext.current
    val geminiTts = remember(appContext) { GeminiTtsService.getInstance(appContext) }
    val geminiTtsUi by geminiTts.uiState.collectAsStateWithLifecycle()
    val semantics = LocalSenseiSemanticColors.current
    val mascot = LocalPenguinMascotState.current
    val isPassing = result.gradeOutOf10 >= 7
    val followUpCorrect = state.followUpResults.count { it.isCorrect }
    val completedReadableText = remember(result.gradeOutOf10, result.fishEarned, followUpCorrect, state.followUpResults.size) {
        buildString {
            append(if (isPassing) "Excelente Recuerdo Activo. " else "Recuerdo Activo completado. ")
            append("Tu nota fue ${result.gradeOutOf10} sobre 10. ")
            append("Ganaste ${result.fishEarned} ${if (result.fishEarned == 1) "pescado" else "pescados"}. ")
            if (state.followUpResults.isNotEmpty()) {
                append("Acertaste $followUpCorrect de ${state.followUpResults.size} preguntas de refuerzo.")
            }
        }
    }
    val completedEventKey = "fr_done_${result.gradeOutOf10}_${followUpCorrect}_${state.followUpResults.size}"

    LaunchedEffect(completedEventKey, completedReadableText, geminiTtsUi.autoReadEnabled) {
        if (!geminiTtsUi.autoReadEnabled) return@LaunchedEffect
        val cur = geminiTts.uiState.value
        if (cur.activeEventKey == completedEventKey && (cur.isGenerating || cur.isPlaying)) return@LaunchedEffect
        if (cur.completedEventKey == completedEventKey) return@LaunchedEffect
        geminiTts.speak(
            text = completedReadableText,
            personality = state.personality,
            eventKey = completedEventKey,
            ignoreAutoReadFlag = false,
            ownerId = "free_recall"
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            GeminiTtsBar(
                service = geminiTts,
                personality = state.personality,
                currentText = completedReadableText,
                currentEventKey = completedEventKey,
                ownerId = "free_recall"
            )
        }
        item {
            PenguinMascotCanvas(
                outfit = mascot.equippedOutfit,
                accessory = mascot.equippedAccessory,
                hat = mascot.equippedHat,
                scarf = mascot.equippedScarf,
                mood = if (isPassing) PenguinReactionMood.CELEBRATING else PenguinReactionMood.ENCOURAGING,
                animationsEnabled = mascot.animationsEnabled,
                size = 130.dp
            )
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = if (isPassing) "¡Excelente Recuerdo Activo!" else "Recuerdo Activo completado",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = PlusJakartaFontFamily,
                            fontWeight = FontWeight.Bold
                        )
                    )
                    Text(
                        text = "${result.gradeOutOf10} / 10",
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 40.sp
                        ),
                        color = if (isPassing) semantics.success else MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = "Recompensa: +${result.fishEarned} ${if (result.fishEarned == 1) "pescado" else "pescados"} 🐟",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = semantics.gold
                    )
                    if (state.followUpResults.isNotEmpty()) {
                        Text(
                            text = "Preguntas de refuerzo acertadas: $followUpCorrect de ${state.followUpResults.size}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    HorizontalDivider()
                    Text(
                        text = buildString {
                            append("Resultados guardados en Estadísticas")
                            if (state.savedErrorsCount > 0) append(" • ${state.savedErrorsCount} error(es) en el historial")
                            if (state.savedSpacedConceptsCount > 0) append(" • ${state.savedSpacedConceptsCount} concepto(s) programados en Repaso espaciado")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onStartAnother,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("free_recall_new_session_button")
                ) {
                    Text("Otro fragmento")
                }
                Button(
                    onClick = onExit,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("free_recall_done_button")
                ) {
                    Text("Volver al Dojo")
                }
            }
        }
    }
}
