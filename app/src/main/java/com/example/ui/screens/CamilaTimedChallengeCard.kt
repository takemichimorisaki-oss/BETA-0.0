package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private enum class CamilaChallengePhase {
    ASKING,
    ACTIVE,
    PAUSED,
    FINISHED,
    DISMISSED
}

private val CAMILA_DURATION_OPTIONS = listOf(
    60 to "1 min",
    120 to "2 min",
    180 to "3 min",
    300 to "5 min"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CamilaTimedChallengeCard(
    sessionKey: String,
    examAnswersCorrect: Map<Long, Boolean>,
    recordsByDuration: Map<Int, Int>,
    onRecordScore: (durationSeconds: Int, score: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var phase by rememberSaveable(sessionKey) { mutableStateOf(CamilaChallengePhase.ASKING) }
    var selectedDuration by rememberSaveable(sessionKey) { mutableIntStateOf(120) }
    var remainingSeconds by rememberSaveable(sessionKey) { mutableIntStateOf(120) }
    var baselineCorrectIds by remember(sessionKey) { mutableStateOf<Set<Long>>(emptySet()) }
    var finalScore by rememberSaveable(sessionKey) { mutableIntStateOf(0) }
    var previousRecordAtStart by rememberSaveable(sessionKey) { mutableIntStateOf(0) }

    val currentChallengeScore = remember(examAnswersCorrect, baselineCorrectIds, phase) {
        if (phase == CamilaChallengePhase.ACTIVE || phase == CamilaChallengePhase.PAUSED) {
            examAnswersCorrect.entries.count { (id, isOk) -> isOk && id !in baselineCorrectIds }
        } else {
            finalScore
        }
    }

    val bestRecordForSelected = recordsByDuration[selectedDuration] ?: 0

    LaunchedEffect(phase, remainingSeconds) {
        if (phase == CamilaChallengePhase.ACTIVE) {
            if (remainingSeconds <= 0) {
                val achieved = examAnswersCorrect.entries.count { (id, isOk) ->
                    isOk && id !in baselineCorrectIds
                }
                finalScore = achieved
                onRecordScore(selectedDuration, achieved)
                phase = CamilaChallengePhase.FINISHED
            } else {
                delay(1000L)
                remainingSeconds -= 1
            }
        }
    }

    val startChallenge: () -> Unit = {
        baselineCorrectIds = examAnswersCorrect.filterValues { it }.keys
        previousRecordAtStart = recordsByDuration[selectedDuration] ?: 0
        remainingSeconds = selectedDuration
        finalScore = 0
        phase = CamilaChallengePhase.ACTIVE
    }

    when (phase) {
        CamilaChallengePhase.ASKING -> {
            Surface(
                modifier = modifier
                    .fillMaxWidth()
                    .testTag("camila_challenge_prompt_card"),
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Timer,
                            contentDescription = "Reto contra reloj",
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Dra. Camila Herrera • Reto contra reloj opcional",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    Text(
                        text = "¿Quieres hacer un reto contra reloj? Elige cuánto tiempo y compite contra tu propio récord. Puedes pausar o salir cuando quieras sin penalización.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        CAMILA_DURATION_OPTIONS.forEach { (seconds, label) ->
                            FilterChip(
                                selected = selectedDuration == seconds,
                                onClick = { selectedDuration = seconds },
                                label = { Text(label) },
                                modifier = Modifier.testTag("camila_duration_${seconds}_chip")
                            )
                        }
                    }
                    Text(
                        text = "Tu récord en ${formatMinutesSeconds(selectedDuration)}: $bestRecordForSelected aciertos",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = startChallenge,
                            modifier = Modifier.weight(1f).testTag("camila_start_challenge_button")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Iniciar reto")
                        }
                        OutlinedButton(
                            onClick = { phase = CamilaChallengePhase.DISMISSED },
                            modifier = Modifier.testTag("camila_skip_challenge_button")
                        ) {
                            Text("Ahora no")
                        }
                    }
                }
            }
        }

        CamilaChallengePhase.ACTIVE, CamilaChallengePhase.PAUSED -> {
            val isPaused = phase == CamilaChallengePhase.PAUSED
            Surface(
                modifier = modifier
                    .fillMaxWidth()
                    .testTag("camila_challenge_active_bar"),
                color = if (isPaused) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primaryContainer,
                shape = MaterialTheme.shapes.medium
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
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
                                imageVector = Icons.Default.Timer,
                                contentDescription = "Tiempo restante",
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (isPaused) "${formatMinutesSeconds(remainingSeconds)} (Pausa)" else formatMinutesSeconds(remainingSeconds),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = "Aciertos: $currentChallengeScore · Récord: $previousRecordAtStart",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                phase = if (isPaused) CamilaChallengePhase.ACTIVE else CamilaChallengePhase.PAUSED
                            },
                            modifier = Modifier.weight(1f).testTag("camila_pause_challenge_button")
                        ) {
                            Icon(
                                imageVector = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (isPaused) "Reanudar" else "Pausar")
                        }
                        TextButton(
                            onClick = {
                                phase = CamilaChallengePhase.DISMISSED
                            },
                            modifier = Modifier.testTag("camila_exit_challenge_button")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Salir sin penalización")
                        }
                    }
                }
            }
        }

        CamilaChallengePhase.FINISHED -> {
            val beatRecord = finalScore > previousRecordAtStart
            val tiedRecord = finalScore == previousRecordAtStart && finalScore > 0
            val message = when {
                beatRecord -> "¡Nuevo récord personal! Cerraste con $finalScore aciertos (antes $previousRecordAtStart). Ese ojo al detalle pagó."
                tiedRecord -> "¡Empataste tu récord de $finalScore aciertos! A un detalle de romper tu propia marca."
                else -> "Buena ronda: $finalScore aciertos frente a tu récord de $previousRecordAtStart. Repasa el detalle y vuelve por la revancha."
            }
            Surface(
                modifier = modifier
                    .fillMaxWidth()
                    .testTag("camila_challenge_finished_card"),
                color = if (beatRecord) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                shape = MaterialTheme.shapes.medium
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (beatRecord) "¡Récord superado!" else "Tiempo completado",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { phase = CamilaChallengePhase.ASKING },
                            modifier = Modifier.weight(1f).testTag("camila_retry_challenge_button")
                        ) {
                            Text("Otro reto")
                        }
                        OutlinedButton(
                            onClick = { phase = CamilaChallengePhase.DISMISSED },
                            modifier = Modifier.testTag("camila_continue_normal_button")
                        ) {
                            Text("Seguir estudiando")
                        }
                    }
                }
            }
        }

        CamilaChallengePhase.DISMISSED -> {
            Row(
                modifier = modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = { phase = CamilaChallengePhase.ASKING },
                    modifier = Modifier.testTag("camila_open_challenge_button")
                ) {
                    Icon(Icons.Default.Timer, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Reto contra reloj (Récord: $bestRecordForSelected)")
                }
            }
        }
    }
}

private fun formatMinutesSeconds(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    val mins = safe / 60
    val secs = safe % 60
    return "%d:%02d".format(mins, secs)
}
