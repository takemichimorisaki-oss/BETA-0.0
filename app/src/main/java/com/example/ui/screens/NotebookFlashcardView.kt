package com.example.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.NotebookFlashcardEntity
import com.example.data.local.StudyQuestionEntity
import com.example.data.local.TopicEntity
import com.example.model.AiPersonality
import com.example.model.FlashcardRating
import com.example.model.PenguinReactionMood
import com.example.model.SpacedRepetitionPlanner
import com.example.ui.StudySessionUiState
import com.example.ui.components.ConnectivityStatusPill
import com.example.ui.components.LocalPenguinMascotState
import com.example.ui.components.PenguinCompanionReactionBanner
import com.example.ui.components.PenguinFishPill
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.theme.LocalSenseiSemanticColors
import com.example.voice.gemini.GeminiTtsBar
import com.example.voice.gemini.GeminiTtsService
import com.example.voice.gemini.StopGeminiTtsOnDispose
import com.example.voice.supertonic.LocalSupertonicReader

@Composable
internal fun NotebookFlashcardSessionView(
    studyState: StudySessionUiState,
    topics: List<TopicEntity>,
    isOnline: Boolean,
    onFlip: () -> Unit,
    onRate: (FlashcardRating) -> Unit,
    onOpenInPdf: (Long?, Int?, Long?) -> Unit,
    onGenerateMore: () -> Unit,
    onOpenConnectivityDialog: () -> Unit,
    onExitSession: () -> Unit,
    personality: AiPersonality = AiPersonality.CALM_MENTOR,
    modifier: Modifier = Modifier
) {
    val appContext = LocalContext.current
    val geminiTts = remember(appContext) { GeminiTtsService.getInstance(appContext) }
    val geminiTtsUi by geminiTts.uiState.collectAsStateWithLifecycle()
    val supertonicReader = LocalSupertonicReader.current
    LaunchedEffect(Unit) { supertonicReader?.stop() }
    StopGeminiTtsOnDispose(ownerId = "flashcards")
    val semantics = LocalSenseiSemanticColors.current
    val cards = studyState.notebookFlashcards
    val currentCard = cards.getOrNull(studyState.notebookFlashcardIndex)
    val topicName = currentCard?.let { c -> topics.firstOrNull { it.id == c.topicId }?.name }
        ?: topics.firstOrNull { it.id in studyState.selectedTopicIds }?.name
        ?: "Tema"
    val activeCardText = remember(currentCard?.id, studyState.flashcardFlipped) {
        if (currentCard == null) {
            null
        } else if (studyState.flashcardFlipped) {
            buildString {
                if (currentCard.keyConcept.isNotBlank()) append(currentCard.keyConcept).append(". ")
                append(currentCard.backAnswer)
            }
        } else {
            currentCard.frontQuestion
        }
    }
    val activeCardEventKey = remember(currentCard?.id, studyState.flashcardFlipped) {
        if (currentCard == null) {
            ""
        } else if (studyState.flashcardFlipped) {
            "fc_${currentCard.id}_back"
        } else {
            "fc_${currentCard.id}_front"
        }
    }
    LaunchedEffect(currentCard?.id, studyState.flashcardFlipped, activeCardEventKey, geminiTtsUi.autoReadEnabled) {
        if (currentCard != null && !activeCardText.isNullOrBlank() && activeCardEventKey.isNotEmpty()) {
            if (!geminiTtsUi.autoReadEnabled) return@LaunchedEffect
            val cur = geminiTts.uiState.value
            if (cur.activeEventKey == activeCardEventKey && (cur.isGenerating || cur.isPlaying)) return@LaunchedEffect
            if (cur.completedEventKey == activeCardEventKey) return@LaunchedEffect
            geminiTts.speak(
                text = activeCardText,
                personality = personality,
                eventKey = activeCardEventKey,
                ignoreAutoReadFlag = false,
                ownerId = "flashcards"
            )
        } else {
            geminiTts.stopIfOwner("flashcards")
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(onClick = onExitSession) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Salir", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Salir")
                    }
                    ConnectivityStatusPill(isOnline = isOnline, onClick = onOpenConnectivityDialog)
                    OutlinedButton(
                        onClick = onGenerateMore,
                        enabled = !studyState.isGeneratingBatch,
                        modifier = Modifier.testTag("generate_more_flashcards_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Más")
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Tarjetas NotebookLM • $topicName",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PenguinFishPill()
                        if (cards.isNotEmpty()) {
                            Text(
                                text = "${studyState.notebookFlashcardIndex + 1} / ${cards.size}",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
                if (cards.isNotEmpty()) {
                    LinearProgressIndicator(
                        progress = { (studyState.notebookFlashcardIndex + 1).toFloat() / cards.size.coerceAtLeast(1) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (studyState.batchStatusNotice.isNotBlank()) {
                    Text(
                        text = studyState.batchStatusNotice,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                GeminiTtsBar(
                    service = geminiTts,
                    personality = personality,
                    currentText = activeCardText,
                    currentEventKey = activeCardEventKey,
                    ownerId = "flashcards"
                )
            }
        }

        if (studyState.isGeneratingBatch) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator()
                        Text(
                            text = "Creando tarjetas verificadas en tu PDF...",
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Descartamos cualquier tarjeta cuyo dato no aparezca en el texto.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else if (currentCard == null) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("No hay tarjetas verificadas en este tema todavía.", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                        Button(onClick = onGenerateMore) {
                            Text("Generar mazo desde mis PDFs")
                        }
                    }
                }
            }
        } else {
            item {
                BigNotebookFlipCard(
                    card = currentCard,
                    topicName = topicName,
                    retryCount = studyState.notebookFlashcardRetryCounts[currentCard.id] ?: 0,
                    flipped = studyState.flashcardFlipped,
                    onFlip = onFlip,
                    onOpenInPdf = { onOpenInPdf(currentCard.pdfId, currentCard.sourcePage, currentCard.topicId) }
                )
            }

            item {
                val proxy = remember(currentCard.id, currentCard.easeFactor, currentCard.intervalHours) {
                    StudyQuestionEntity(
                        id = currentCard.id,
                        topicId = currentCard.topicId,
                        pdfId = currentCard.pdfId,
                        chunkId = currentCard.chunkId,
                        questionText = currentCard.frontQuestion,
                        correctAnswer = currentCard.backAnswer,
                        keyConcept = currentCard.keyConcept,
                        easeFactor = currentCard.easeFactor,
                        intervalHours = currentCard.intervalHours
                    )
                }
                val forgotPreview = remember(proxy) {
                    SpacedRepetitionPlanner.computeFlashcardSchedule(proxy, FlashcardRating.DID_NOT_KNOW).previewIntervalLabel
                }
                val hesitatedPreview = remember(proxy) {
                    SpacedRepetitionPlanner.computeFlashcardSchedule(proxy, FlashcardRating.HESITATED).previewIntervalLabel
                }
                val knewPreview = remember(proxy) {
                    SpacedRepetitionPlanner.computeFlashcardSchedule(proxy, FlashcardRating.KNEW_IT).previewIntervalLabel
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (studyState.flashcardFlipped) {
                        Text(
                            text = "¿Qué tanto la dominaste?",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        NotebookRatingButton(
                            label = "No la sabía",
                            hint = forgotPreview,
                            color = MaterialTheme.colorScheme.error,
                            testTag = "flashcard_rate_forgot",
                            enabled = studyState.flashcardFlipped,
                            onClick = { onRate(FlashcardRating.DID_NOT_KNOW) },
                            modifier = Modifier.weight(1f)
                        )
                        NotebookRatingButton(
                            label = "Dudé",
                            hint = hesitatedPreview,
                            color = semantics.gold,
                            testTag = "flashcard_rate_hesitated",
                            enabled = studyState.flashcardFlipped,
                            onClick = { onRate(FlashcardRating.HESITATED) },
                            modifier = Modifier.weight(1f)
                        )
                        NotebookRatingButton(
                            label = "La sabía",
                            hint = "$knewPreview • +1 🐟",
                            color = semantics.success,
                            testTag = "flashcard_rate_knew",
                            enabled = studyState.flashcardFlipped,
                            onClick = { onRate(FlashcardRating.KNEW_IT) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            item {
                val mascot = LocalPenguinMascotState.current
                PenguinCompanionReactionBanner(
                    visible = true,
                    overrideMood = when (mascot.reactionMood) {
                        PenguinReactionMood.CELEBRATING,
                        PenguinReactionMood.SAD_GENTLE,
                        PenguinReactionMood.HAPPY_PETTED,
                        PenguinReactionMood.JUMPING,
                        PenguinReactionMood.ENCOURAGING -> mascot.reactionMood
                        else -> PenguinReactionMood.FOCUSED
                    },
                    defaultMessage = if (studyState.flashcardFlipped) {
                        "Califica honestamente para repetir antes lo difícil."
                    } else {
                        "Piensa la respuesta y toca la tarjeta para voltearla."
                    }
                )
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun BigNotebookFlipCard(
    card: NotebookFlashcardEntity,
    topicName: String,
    retryCount: Int,
    flipped: Boolean,
    onFlip: () -> Unit,
    onOpenInPdf: () -> Unit
) {
    val semantics = LocalSenseiSemanticColors.current
    val animationsEnabled = LocalPenguinMascotState.current.animationsEnabled
    val rotation by animateFloatAsState(
        targetValue = if (flipped) 180f else 0f,
        animationSpec = tween(durationMillis = if (animationsEnabled) 360 else 0),
        label = "notebook_flashcard_flip"
    )
    val showBack = rotation >= 90f
    val pageText = when {
        card.sourcePage != null && card.sourcePage > 0 -> "Pág. ${card.sourcePage}"
        card.sourceHint.isNotBlank() -> card.sourceHint
        else -> "PDF"
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 290.dp)
            .graphicsLayer {
                rotationY = rotation
                cameraDistance = 12f * density
            }
            .clickable(onClick = onFlip)
            .testTag("flashcard_card"),
        colors = CardDefaults.cardColors(
            containerColor = if (showBack) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant
        ),
        border = BorderStroke(
            width = 1.5.dp,
            color = if (showBack) semantics.success.copy(alpha = 0.55f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 290.dp)
                .padding(20.dp)
                .graphicsLayer {
                    if (showBack) rotationY = 180f
                }
        ) {
            // Top badges
            Row(
                modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.small
                ) {
                    Text(
                        text = if (showBack) "RESPUESTA" else "PREGUNTA",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.small
                ) {
                    Text(
                        text = if (retryCount > 0) "$pageText • Reintento #$retryCount" else "$pageText • $topicName",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (retryCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Centered main content
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.Center)
                    .padding(vertical = 44.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!showBack) {
                    Text(
                        text = card.frontQuestion,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                } else {
                    if (card.keyConcept.isNotBlank()) {
                        Text(
                            text = card.keyConcept,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center
                        )
                    }
                    Text(
                        text = card.backAnswer,
                        style = MaterialTheme.typography.titleLarge,
                        textAlign = TextAlign.Center,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Bottom action strip
            if (!showBack) {
                Row(
                    modifier = Modifier.align(Alignment.BottomCenter),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Flip,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Toca la tarjeta para voltear",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onOpenInPdf,
                        modifier = Modifier.testTag("flashcard_view_pdf_button")
                    ) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Ver en el PDF")
                    }
                }
            }
        }
    }
}

@Composable
private fun NotebookRatingButton(
    label: String,
    hint: String,
    color: androidx.compose.ui.graphics.Color,
    testTag: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        color = color.copy(alpha = if (enabled) 0.14f else 0.05f),
        border = BorderStroke(1.2.dp, color.copy(alpha = if (enabled) 1f else 0.35f)),
        shape = MaterialTheme.shapes.small,
        modifier = modifier.testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = color.copy(alpha = if (enabled) 1f else 0.45f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = hint,
                style = MaterialTheme.typography.labelSmall,
                color = color.copy(alpha = if (enabled) 0.9f else 0.35f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
