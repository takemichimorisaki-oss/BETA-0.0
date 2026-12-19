package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Stop
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import com.example.R
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.TopicEntity
import com.example.data.local.UserStudyPreferences
import com.example.model.AiPersonality
import com.example.model.CountryTheme
import com.example.model.TtsVoiceProfile
import com.example.ui.theme.LocalSenseiSemanticColors

fun CountryTheme.dojoBannerDrawableRes(): Int = when (this) {
    CountryTheme.JAPAN -> R.drawable.img_dojo_banner_japan
    CountryTheme.EL_SALVADOR -> R.drawable.img_dojo_banner_japan
    CountryTheme.MEXICO -> R.drawable.img_dojo_banner_japan
    CountryTheme.KOREA -> R.drawable.img_dojo_banner_japan
    CountryTheme.CHINA -> R.drawable.img_dojo_banner_japan
}

fun CountryTheme.libraryPenguinDrawableRes(): Int = when (this) {
    CountryTheme.JAPAN -> R.drawable.img_library_penguin_japan
    CountryTheme.EL_SALVADOR -> R.drawable.img_library_penguin_japan
    CountryTheme.MEXICO -> R.drawable.img_library_penguin_japan
    CountryTheme.KOREA -> R.drawable.img_library_penguin_japan
    CountryTheme.CHINA -> R.drawable.img_library_penguin_japan
}

fun AiPersonality.avatarDrawableRes(): Int = when (this) {
    AiPersonality.STRICT_DRILL -> R.drawable.img_avatar_toshi_1796763828229
    AiPersonality.CALM_MENTOR -> R.drawable.img_avatar_sofi_1796763828010
    AiPersonality.OPTIMISTIC_COACH -> R.drawable.img_avatar_marco
}

fun TtsVoiceProfile.avatarDrawableRes(): Int = when (this) {
    TtsVoiceProfile.STRICT_TUTOR -> R.drawable.img_avatar_toshi_1796763828229
    TtsVoiceProfile.ANALYTIC_REVIEWER -> R.drawable.img_avatar_sofi_1796763828010
    TtsVoiceProfile.RAPID_COACH -> R.drawable.img_avatar_marco
}

@Composable
private fun TutorAvatarCircle(
    drawableRes: Int,
    contentDescription: String,
    isToshiro: Boolean,
    size: Dp,
    borderColor: Color? = null,
    modifier: Modifier = Modifier
) {
    val clippedModifier = modifier
        .size(size)
        .clip(CircleShape)
        .let { base ->
            if (borderColor != null) base.border(1.5.dp, borderColor, CircleShape) else base
        }
    Box(modifier = clippedModifier) {
        Image(
            painter = painterResource(id = drawableRes),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            alignment = if (isToshiro) Alignment.TopCenter else Alignment.Center,
            modifier = if (isToshiro) {
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        scaleX = 1.55f
                        scaleY = 1.55f
                        transformOrigin = TransformOrigin(0.5f, 0f)
                    }
            } else {
                Modifier.matchParentSize()
            }
        )
    }
}

@Composable
fun CharacterAvatarBadge(
    personality: AiPersonality,
    size: Dp = 48.dp,
    modifier: Modifier = Modifier
) {
    TutorAvatarCircle(
        drawableRes = personality.avatarDrawableRes(),
        contentDescription = "Avatar de ${personality.characterName}",
        isToshiro = personality == AiPersonality.STRICT_DRILL,
        size = size,
        borderColor = MaterialTheme.colorScheme.primary,
        modifier = modifier
    )
}

@Composable
fun ConnectivityStatusPill(
    isOnline: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor = if (isOnline) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = if (isOnline) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }

    Surface(
        onClick = onClick,
        color = bgColor,
        contentColor = contentColor,
        shape = MaterialTheme.shapes.small,
        modifier = modifier.testTag("connectivity_status_pill")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = if (isOnline) Icons.Default.CloudDone else Icons.Default.CloudOff,
                contentDescription = if (isOnline) "Conectado" else "Modo sin conexión",
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = if (isOnline) "Red activa (IA lista)" else "Sin conexión (Modo local)",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
fun SpeakMessageButton(
    messageId: String,
    activeMessageId: String?,
    label: String = "Escuchar",
    onToggleSpeak: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isSpeaking = activeMessageId == messageId
    AssistChip(
        onClick = onToggleSpeak,
        label = { Text(if (isSpeaking) "Detener voz" else label, style = MaterialTheme.typography.labelSmall) },
        leadingIcon = {
            Icon(
                imageVector = if (isSpeaking) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                contentDescription = if (isSpeaking) "Detener lectura en voz alta" else "Leer en voz alta",
                modifier = Modifier.size(16.dp)
            )
        },
        colors = AssistChipDefaults.assistChipColors(
            containerColor = if (isSpeaking) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceVariant
        ),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .testTag("tts_button_$messageId")
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MultiTopicSelectorRow(
    topics: List<TopicEntity>,
    selectedTopicIds: Set<Long>,
    onToggleTopic: (Long) -> Unit,
    onSelectAll: () -> Unit,
    onAddNewTopicClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Temas activos (${selectedTopicIds.size}/${topics.size})",
                style = MaterialTheme.typography.titleMedium
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (topics.isNotEmpty()) {
                    TextButton(onClick = onSelectAll) {
                        Text("Todos")
                    }
                }
                OutlinedButton(
                    onClick = onAddNewTopicClick,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("add_topic_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Nuevo tema", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "+ Nuevo",
                        fontSize = 12.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Clip
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (topics.isEmpty()) {
            Text(
                text = "Aún no tienes temas. Crea uno o importa tus PDFs en Biblioteca para comenzar.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                topics.forEach { topic ->
                    val selected = topic.id in selectedTopicIds
                    val errorPct = if (topic.totalAttempts > 0) {
                        ((topic.errorCount.toFloat() / topic.totalAttempts) * 100).toInt()
                    } else 0
                    val showErrorBadge = errorPct >= 30 && topic.totalAttempts >= 2
                    FilterChip(
                        selected = selected,
                        onClick = { onToggleTopic(topic.id) },
                        label = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.height(24.dp)
                            ) {
                                Text(
                                    text = topic.name,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 170.dp)
                                )
                                if (showErrorBadge) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.errorContainer,
                                        shape = MaterialTheme.shapes.extraSmall
                                    ) {
                                        Text(
                                            text = "${errorPct}% fallos",
                                            fontSize = 10.sp,
                                            lineHeight = 12.sp,
                                            maxLines = 1,
                                            softWrap = false,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }
                        },
                        leadingIcon = if (selected) {
                            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp)) }
                        } else null,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("topic_chip_${topic.id}")
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonalityAndVoiceSheet(
    preferences: UserStudyPreferences,
    ttsReady: Boolean,
    ttsError: String?,
    activeVoiceLabel: String,
    onSelectPersonality: (AiPersonality) -> Unit,
    onSetProfanityIntensity: (Int) -> Unit,
    onSelectVoiceProfile: (TtsVoiceProfile) -> Unit,
    onSetTtsEnabled: (Boolean) -> Unit,
    onSetTtsRate: (Float) -> Unit,
    onSetAutoRead: (Boolean) -> Unit,
    onSetSyncVoice: (Boolean) -> Unit,
    onTestVoice: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Psychology, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Tutores y Personalidades", style = MaterialTheme.typography.headlineSmall)
            }
            Text(
                text = "Elige entre Toshiro (Voz Masculina 1), Sofi (Voz Femenina) y Marco (Voz Masculina 2). Los tres explican con precisión basándose en tus PDFs en chat, correcciones, voz y examen oral en vivo.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            AiPersonality.entries.forEach { profile ->
                val selected = preferences.personality == profile
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectPersonality(profile) }
                        .testTag("personality_card_${profile.id}"),
                    colors = CardDefaults.cardColors(
                        containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                    ),
                    border = if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = selected, onClick = { onSelectPersonality(profile) })
                        Spacer(Modifier.width(6.dp))
                        CharacterAvatarBadge(personality = profile, size = 54.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = profile.characterName,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = MaterialTheme.shapes.extraSmall
                                ) {
                                    Text(
                                        text = profile.voiceGenderLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                text = profile.shortRole,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (preferences.personality == AiPersonality.STRICT_DRILL) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val activeLevel = preferences.profanityIntensity.coerceIn(1, 3)
                        val intensityLabel = when (activeLevel) {
                            3 -> "Nivel 3 (por defecto): Sin filtro — el más duro, groserías directas contra el error y explicación profesional completa"
                            2 -> "Nivel 2: Duro — exigente con groserías moderadas contra el error y explicación clara"
                            else -> "Nivel 1: Firme — cortante y tajante contra el error, sin groserías fuertes"
                        }
                        Text("Intensidad de Toshiro (Nivel $activeLevel)", style = MaterialTheme.typography.titleMedium)
                        Text(intensityLabel, style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = activeLevel.toFloat(),
                            onValueChange = { onSetProfanityIntensity(kotlin.math.round(it).toInt().coerceIn(1, 3)) },
                            valueRange = 1f..3f,
                            steps = 1,
                            modifier = Modifier.testTag("profanity_intensity_slider")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("1 • Firme", style = MaterialTheme.typography.labelSmall)
                            Text("2 • Duro", style = MaterialTheme.typography.labelSmall)
                            Text("3 • Sin filtro", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }

            SeigaihaWaveDivider(modifier = Modifier.padding(vertical = 4.dp))

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.RecordVoiceOver, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                Column {
                    Text("Voces (2 Masculinas • 1 Femenina)", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Activa: $activeVoiceLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (!ttsReady && ttsError != null) {
                Text(
                    text = ttsError,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Audio en voz alta activo", style = MaterialTheme.typography.titleMedium)
                Switch(checked = preferences.ttsEnabled, onCheckedChange = onSetTtsEnabled)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Leer correcciones automáticamente", style = MaterialTheme.typography.bodyLarge)
                Switch(checked = preferences.autoReadFeedback, onCheckedChange = onSetAutoRead)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Vincular voz al personaje elegido", style = MaterialTheme.typography.bodyLarge)
                Switch(checked = preferences.syncVoiceWithPersonality, onCheckedChange = onSetSyncVoice)
            }

            TtsVoiceProfile.entries.forEach { voice ->
                val selected = preferences.voiceProfile == voice
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectVoiceProfile(voice) },
                    colors = CardDefaults.cardColors(
                        containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = selected, onClick = { onSelectVoiceProfile(voice) })
                        Spacer(Modifier.width(6.dp))
                        TutorAvatarCircle(
                            drawableRes = voice.avatarDrawableRes(),
                            contentDescription = "Voz de ${voice.characterName}",
                            isToshiro = voice == TtsVoiceProfile.STRICT_TUTOR,
                            size = 38.dp
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(voice.title, style = MaterialTheme.typography.titleMedium)
                            Text(voice.subtitle, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            Column {
                Text(
                    text = "Velocidad de lectura: ${String.format("%.2fx", preferences.ttsSpeechRate)}",
                    style = MaterialTheme.typography.labelLarge
                )
                Slider(
                    value = preferences.ttsSpeechRate,
                    onValueChange = onSetTtsRate,
                    valueRange = 0.7f..1.6f
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onTestVoice,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Probar voz")
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Listo")
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun CreateTopicDialog(
    onConfirm: (name: String, description: String, notes: String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nuevo tema de estudio") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nombre del tema") },
                    placeholder = { Text("Ej. Redes Neuronales, Derecho Penal...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("topic_name_input")
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Descripción o temario (opcional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Apuntes rápidos (opcional)") },
                    placeholder = { Text("Pega definiciones clave para generar preguntas locales inmediatas...") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name, description, notes) },
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag("confirm_create_topic")
            ) {
                Text("Guardar tema")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

@Composable
fun OfflineCapabilitiesDialog(
    isOnline: Boolean,
    onDismiss: () -> Unit
) {
    val semantics = LocalSenseiSemanticColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isOnline) "Estado: Conectado" else "Estado: 100% Sin conexión") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Funciones 100% sin conexión (siempre locales):",
                    style = MaterialTheme.typography.titleMedium,
                    color = semantics.success
                )
                Text(
                    "• Leer tus hasta 100 PDFs copiados localmente.\n" +
                        "• Estudiar tarjetas de repaso y temas ya indexados.\n" +
                        "• Realizar simulacros y consultar tu historial de errores.\n" +
                        "• Escuchar preguntas y esquemas locales con voz TTS.\n" +
                        "• Exportar o restaurar respaldos manuales.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    "Funciones que requieren conexión a red:",
                    style = MaterialTheme.typography.titleMedium,
                    color = semantics.gold
                )
                Text(
                    "• Indexación profunda de PDFs nuevos con IA.\n" +
                        "• Examen Oral en Vivo con streaming de audio bidireccional.\n" +
                        "• Chat con Toshiro, Sofi o Marco sobre tus PDFs (con respaldo local si estás offline).\n" +
                        "• Evaluación abierta estricta con Sensei IA (a/b/c).\n" +
                        "• Generación de diagramas visuales IA e ilustraciones.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Entendido") }
        }
    )
}

@Composable
fun DiagnosticLogsDialog(
    logs: List<com.example.data.util.DiagnosticLogEntry>,
    onClearLogs: () -> Unit,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val fullText = remember(logs) {
        if (logs.isEmpty()) "Sin registros todavía. Intenta importar o reintentar un lote PDF para capturar el detalle."
        else logs.joinToString("\n") { it.formattedLine() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Registros de diagnóstico (${logs.size})") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Aquí se muestran los errores reales de Firebase AI Logic, App Check, PDFs y voz TTS.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = fullText,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { clipboard.setText(AnnotatedString(fullText)) }) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Copiar")
                }
                TextButton(onClick = onClearLogs) { Text("Limpiar") }
                TextButton(onClick = onDismiss) { Text("Cerrar") }
            }
        }
    )
}
