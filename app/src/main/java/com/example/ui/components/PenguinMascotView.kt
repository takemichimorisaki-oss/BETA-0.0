package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.SetMeal
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.model.PenguinAccessory
import com.example.model.PenguinMascotState
import com.example.model.PenguinOutfit
import com.example.model.PenguinReactionMood
import com.example.ui.theme.LocalSenseiSemanticColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class PenguinMascotActions(
    val onOpenWardrobe: () -> Unit = {},
    val onSelectOutfit: (PenguinOutfit) -> Unit = {},
    val onSelectAccessory: (PenguinAccessory) -> Unit = {},
    val onFeedPenguin: () -> Unit = {},
    val onFeedFeast: () -> Unit = {},
    val onCareForPenguin: () -> Unit = {},
    val onTapPenguin: () -> Unit = {},
    val onRenamePenguin: (String) -> Unit = {}
)

/**
 * Estado global independiente para la mascota Pingüi (completamente separada de Toshiro y las personalidades de voz).
 */
val LocalPenguinMascotState = compositionLocalOf { PenguinMascotState() }
val LocalPenguinMascotActions = compositionLocalOf { PenguinMascotActions() }

@Composable
fun PenguinFishPill(
    modifier: Modifier = Modifier
) {
    val mascot = LocalPenguinMascotState.current
    val actions = LocalPenguinMascotActions.current
    val semantics = LocalSenseiSemanticColors.current

    Surface(
        onClick = actions.onOpenWardrobe,
        color = semantics.gold.copy(alpha = 0.16f),
        contentColor = semantics.gold,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, semantics.gold.copy(alpha = 0.45f)),
        modifier = modifier.testTag("penguin_fish_pill")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = Icons.Default.SetMeal,
                contentDescription = "Peces de ${mascot.petName}",
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "${mascot.fishCount} peces",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun PenguinMascotCanvas(
    outfit: PenguinOutfit,
    accessory: PenguinAccessory,
    happinessLevel: Int = 80,
    hungerLevel: Int = 75,
    mood: PenguinReactionMood = PenguinReactionMood.IDLE,
    reactionNonce: Long = 0L,
    size: Dp = 88.dp,
    onTap: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val semantics = LocalSenseiSemanticColors.current
    val ringColor = MaterialTheme.colorScheme.primary
    val accentColor = when (mood) {
        PenguinReactionMood.CELEBRATING, PenguinReactionMood.FED -> semantics.success
        PenguinReactionMood.ENCOURAGING -> semantics.gold
        PenguinReactionMood.STUDY_REMINDER -> MaterialTheme.colorScheme.tertiary
        PenguinReactionMood.TAPPED -> semantics.sakuraAccent
        PenguinReactionMood.IDLE -> ringColor
        else -> ringColor
    }

    val infiniteTransition = rememberInfiniteTransition(label = "penguin_idle")
    val idleBob by infiniteTransition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (mood == PenguinReactionMood.CELEBRATING) 550 else 1500,
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "idle_bob"
    )
    val wingFlutter by infiniteTransition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (mood == PenguinReactionMood.CELEBRATING || mood == PenguinReactionMood.TAPPED) 260 else 1300,
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "wing_flutter"
    )
    val sparkleSpin by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sparkle_spin"
    )

    // Natural eye blink every ~3.4s
    var isBlinking by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(3200L)
            isBlinking = true
            delay(130L)
            isBlinking = false
        }
    }

    // Spring reaction jump & sparkle burst on taps, celebrations, errors, or reminders
    val jumpOffset = remember { Animatable(0f) }
    val popScale = remember { Animatable(1f) }
    val tiltDeg = remember { Animatable(0f) }
    val particleAlpha = remember { Animatable(0f) }

    LaunchedEffect(reactionNonce, mood) {
        if (reactionNonce == 0L && mood == PenguinReactionMood.IDLE) return@LaunchedEffect
        val targetJump = when (mood) {
            PenguinReactionMood.CELEBRATING, PenguinReactionMood.FED -> -0.11f
            PenguinReactionMood.TAPPED -> -0.09f
            PenguinReactionMood.STUDY_REMINDER -> -0.06f
            PenguinReactionMood.ENCOURAGING -> -0.03f
            PenguinReactionMood.IDLE -> 0f
            else -> 0f
        }
        val targetScale = when (mood) {
            PenguinReactionMood.CELEBRATING, PenguinReactionMood.TAPPED, PenguinReactionMood.FED -> 1.11f
            PenguinReactionMood.STUDY_REMINDER -> 1.07f
            PenguinReactionMood.ENCOURAGING -> 1.04f
            PenguinReactionMood.IDLE -> 1f
            else -> 1f
        }
        val targetTilt = when (mood) {
            PenguinReactionMood.ENCOURAGING -> -7f
            PenguinReactionMood.STUDY_REMINDER -> 7f
            PenguinReactionMood.TAPPED -> -5f
            else -> 0f
        }
        launch {
            jumpOffset.animateTo(targetJump, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium))
            jumpOffset.animateTo(0f, spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessLow))
        }
        launch {
            popScale.animateTo(targetScale, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
            popScale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioNoBouncy))
        }
        launch {
            tiltDeg.animateTo(targetTilt, tween(160))
            if (mood == PenguinReactionMood.STUDY_REMINDER) {
                tiltDeg.animateTo(-7f, tween(160))
            }
            tiltDeg.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
        }
        if (mood != PenguinReactionMood.IDLE) {
            launch {
                particleAlpha.snapTo(1f)
                particleAlpha.animateTo(0f, tween(1100))
            }
        }
    }

    val interactiveMod = if (onTap != null) {
        modifier
            .size(size)
            .clickable(role = Role.Button, onClick = onTap)
            .semantics { contentDescription = "Mascota interactiva Pingüi. Toca para saludar" }
    } else {
        modifier.size(size)
    }

    Canvas(modifier = interactiveMod) {
        val w = this.size.width
        val h = this.size.height

        // Circular dojo backdrop
        drawCircle(
            color = Color(0xFF1E293B),
            radius = w * 0.48f,
            center = Offset(w * 0.5f, h * 0.52f)
        )
        drawCircle(
            color = accentColor.copy(alpha = 0.50f),
            radius = w * 0.48f,
            center = Offset(w * 0.5f, h * 0.52f),
            style = Stroke(width = w * 0.03f)
        )

        // Celebratory / reaction sparkles inside ring
        val burstAlpha = particleAlpha.value.coerceAtLeast(
            if (mood == PenguinReactionMood.CELEBRATING) 0.55f else 0f
        )
        if (burstAlpha > 0.05f) {
            rotate(degrees = sparkleSpin * 0.25f, pivot = Offset(w * 0.5f, h * 0.5f)) {
                val sparkColor = when (mood) {
                    PenguinReactionMood.CELEBRATING, PenguinReactionMood.FED -> Color(0xFFFBBF24)
                    PenguinReactionMood.TAPPED -> Color(0xFFF472B6)
                    PenguinReactionMood.ENCOURAGING -> Color(0xFF38BDF8)
                    else -> Color(0xFFF59E0B)
                }.copy(alpha = burstAlpha)
                drawCircle(sparkColor, radius = w * 0.025f, center = Offset(w * 0.16f, h * 0.22f))
                drawCircle(sparkColor, radius = w * 0.022f, center = Offset(w * 0.84f, h * 0.20f))
                drawCircle(sparkColor, radius = w * 0.018f, center = Offset(w * 0.14f, h * 0.68f))
                drawCircle(sparkColor, radius = w * 0.024f, center = Offset(w * 0.86f, h * 0.66f))
            }
        }

        val totalDy = (idleBob * h * 0.016f) + (jumpOffset.value * h)
        val scale = popScale.value

        withTransform({
            translate(left = 0f, top = totalDy)
            scale(scaleX = scale, scaleY = scale, pivot = Offset(w * 0.5f, h * 0.58f))
            rotate(degrees = tiltDeg.value, pivot = Offset(w * 0.5f, h * 0.58f))
        }) {
            // Optional Wooden Katana behind right shoulder
            if (accessory == PenguinAccessory.WOODEN_KATANA) {
                drawLine(
                    color = Color(0xFFB45309),
                    start = Offset(w * 0.68f, h * 0.68f),
                    end = Offset(w * 0.90f, h * 0.14f),
                    strokeWidth = w * 0.055f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = Color(0xFFF59E0B),
                    start = Offset(w * 0.65f, h * 0.56f),
                    end = Offset(w * 0.77f, h * 0.62f),
                    strokeWidth = w * 0.045f,
                    cap = StrokeCap.Round
                )
            }

            // Optional Calligraphy Brush behind/across body
            if (accessory == PenguinAccessory.CALLIGRAPHY_BRUSH) {
                // Wooden handle
                drawLine(
                    color = Color(0xFF92400E),
                    start = Offset(w * 0.88f, h * 0.78f),
                    end = Offset(w * 0.18f, h * 0.24f),
                    strokeWidth = w * 0.048f,
                    cap = StrokeCap.Round
                )
                // Gold ferrule
                drawLine(
                    color = Color(0xFFFBBF24),
                    start = Offset(w * 0.26f, h * 0.30f),
                    end = Offset(w * 0.19f, h * 0.25f),
                    strokeWidth = w * 0.06f,
                    cap = StrokeCap.Round
                )
                // Soft ink brush tip + mystic purple glow
                drawCircle(
                    color = Color(0xFFA855F7).copy(alpha = 0.35f),
                    radius = w * 0.095f,
                    center = Offset(w * 0.13f, h * 0.18f)
                )
                val tip = Path().apply {
                    moveTo(w * 0.21f, h * 0.26f)
                    lineTo(w * 0.15f, h * 0.13f)
                    lineTo(w * 0.10f, h * 0.21f)
                    close()
                }
                drawPath(tip, color = Color(0xFFF8FAFC))
                drawCircle(
                    color = Color(0xFF1E1B4B),
                    radius = w * 0.025f,
                    center = Offset(w * 0.13f, h * 0.15f)
                )
            }

            // Yellow penguin feet
            drawOval(
                color = Color(0xFFF59E0B),
                topLeft = Offset(w * 0.28f, h * 0.83f),
                size = Size(w * 0.18f, h * 0.09f)
            )
            drawOval(
                color = Color(0xFFF59E0B),
                topLeft = Offset(w * 0.54f, h * 0.83f),
                size = Size(w * 0.18f, h * 0.09f)
            )

            // Animated Flippers
            val wingLift = when (mood) {
                PenguinReactionMood.CELEBRATING, PenguinReactionMood.FED -> -18f + (wingFlutter * 12f)
                PenguinReactionMood.TAPPED -> -12f + (wingFlutter * 10f)
                PenguinReactionMood.STUDY_REMINDER -> -10f + (wingFlutter * 8f)
                else -> wingFlutter * 4f
            }
            rotate(degrees = -wingLift, pivot = Offset(w * 0.22f, h * 0.48f)) {
                drawOval(
                    color = Color(0xFF0F172A),
                    topLeft = Offset(w * 0.12f, h * 0.44f),
                    size = Size(w * 0.13f, h * 0.30f)
                )
            }
            rotate(degrees = wingLift, pivot = Offset(w * 0.78f, h * 0.48f)) {
                drawOval(
                    color = Color(0xFF0F172A),
                    topLeft = Offset(w * 0.75f, h * 0.44f),
                    size = Size(w * 0.13f, h * 0.30f)
                )
            }

            // Penguin torso
            drawOval(
                color = Color(0xFF0F172A),
                topLeft = Offset(w * 0.20f, h * 0.36f),
                size = Size(w * 0.60f, h * 0.52f)
            )

            // White belly
            drawOval(
                color = Color(0xFFF8FAFC),
                topLeft = Offset(w * 0.30f, h * 0.45f),
                size = Size(w * 0.40f, h * 0.38f)
            )

            // Outfit layer over torso
            when (outfit) {
                PenguinOutfit.CLASSIC_DOJO -> {
                    drawRoundRect(
                        color = Color(0xFFE2E8F0),
                        topLeft = Offset(w * 0.24f, h * 0.47f),
                        size = Size(w * 0.52f, h * 0.32f),
                        cornerRadius = CornerRadius(w * 0.08f, w * 0.08f)
                    )
                    drawLine(
                        color = Color(0xFF0F172A),
                        start = Offset(w * 0.35f, h * 0.47f),
                        end = Offset(w * 0.55f, h * 0.66f),
                        strokeWidth = w * 0.025f
                    )
                    drawLine(
                        color = Color(0xFF0F172A),
                        start = Offset(w * 0.65f, h * 0.47f),
                        end = Offset(w * 0.45f, h * 0.66f),
                        strokeWidth = w * 0.025f
                    )
                    drawRect(
                        color = Color(0xFF1E293B),
                        topLeft = Offset(w * 0.24f, h * 0.65f),
                        size = Size(w * 0.52f, h * 0.06f)
                    )
                }
                PenguinOutfit.SCHOLAR_HOODIE -> {
                    drawRoundRect(
                        color = Color(0xFF2563EB),
                        topLeft = Offset(w * 0.23f, h * 0.46f),
                        size = Size(w * 0.54f, h * 0.35f),
                        cornerRadius = CornerRadius(w * 0.10f, w * 0.10f)
                    )
                    drawRoundRect(
                        color = Color(0xFF60A5FA),
                        topLeft = Offset(w * 0.36f, h * 0.62f),
                        size = Size(w * 0.28f, h * 0.12f),
                        cornerRadius = CornerRadius(w * 0.04f, w * 0.04f)
                    )
                }
                PenguinOutfit.SAMURAI_ARMOR -> {
                    drawRoundRect(
                        color = Color(0xFF991B1B),
                        topLeft = Offset(w * 0.22f, h * 0.46f),
                        size = Size(w * 0.56f, h * 0.35f),
                        cornerRadius = CornerRadius(w * 0.06f, w * 0.06f)
                    )
                    drawRoundRect(
                        color = Color(0xFFF59E0B),
                        topLeft = Offset(w * 0.15f, h * 0.44f),
                        size = Size(w * 0.16f, h * 0.10f),
                        cornerRadius = CornerRadius(w * 0.03f, w * 0.03f)
                    )
                    drawRoundRect(
                        color = Color(0xFFF59E0B),
                        topLeft = Offset(w * 0.69f, h * 0.44f),
                        size = Size(w * 0.16f, h * 0.10f),
                        cornerRadius = CornerRadius(w * 0.03f, w * 0.03f)
                    )
                    drawRect(
                        color = Color(0xFFFBBF24),
                        topLeft = Offset(w * 0.22f, h * 0.64f),
                        size = Size(w * 0.56f, h * 0.055f)
                    )
                }
                PenguinOutfit.MASTER_HAORI -> {
                    drawRoundRect(
                        color = Color(0xFF312E81),
                        topLeft = Offset(w * 0.22f, h * 0.46f),
                        size = Size(w * 0.56f, h * 0.36f),
                        cornerRadius = CornerRadius(w * 0.08f, w * 0.08f)
                    )
                    drawLine(
                        color = Color(0xFFFBBF24),
                        start = Offset(w * 0.44f, h * 0.46f),
                        end = Offset(w * 0.44f, h * 0.81f),
                        strokeWidth = w * 0.035f
                    )
                    drawLine(
                        color = Color(0xFFFBBF24),
                        start = Offset(w * 0.56f, h * 0.46f),
                        end = Offset(w * 0.56f, h * 0.81f),
                        strokeWidth = w * 0.035f
                    )
                }
                else -> Unit // ropa nueva: falta su dibujo
            }

            // Optional Red Dojo Scarf wrapped around neck
            if (accessory == PenguinAccessory.RED_SCARF) {
                // Flowing tails
                drawLine(
                    color = Color(0xFFB91C1C),
                    start = Offset(w * 0.64f, h * 0.46f),
                    end = Offset(w * 0.86f, h * 0.52f),
                    strokeWidth = w * 0.06f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = Color(0xFFDC2626),
                    start = Offset(w * 0.36f, h * 0.46f),
                    end = Offset(w * 0.16f, h * 0.54f),
                    strokeWidth = w * 0.055f,
                    cap = StrokeCap.Round
                )
                drawRoundRect(
                    color = Color(0xFFEF4444),
                    topLeft = Offset(w * 0.28f, h * 0.41f),
                    size = Size(w * 0.44f, h * 0.085f),
                    cornerRadius = CornerRadius(w * 0.04f, w * 0.04f)
                )
            }

            // Penguin Head
            drawCircle(
                color = Color(0xFF0F172A),
                radius = w * 0.24f,
                center = Offset(w * 0.50f, h * 0.30f)
            )
            // White face patch for expressive look
            drawOval(
                color = Color(0xFFF8FAFC).copy(alpha = 0.94f),
                topLeft = Offset(w * 0.33f, h * 0.21f),
                size = Size(w * 0.34f, h * 0.22f)
            )

            // Eyes based on mood & blink state
            val joyfulEyes = mood == PenguinReactionMood.CELEBRATING || mood == PenguinReactionMood.FED || mood == PenguinReactionMood.TAPPED
            when {
                isBlinking -> {
                    drawLine(
                        color = Color(0xFF0F172A),
                        start = Offset(w * 0.37f, h * 0.28f),
                        end = Offset(w * 0.45f, h * 0.28f),
                        strokeWidth = w * 0.024f,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = Color(0xFF0F172A),
                        start = Offset(w * 0.55f, h * 0.28f),
                        end = Offset(w * 0.63f, h * 0.28f),
                        strokeWidth = w * 0.024f,
                        cap = StrokeCap.Round
                    )
                }
                joyfulEyes -> {
                    val leftArc = Path().apply {
                        moveTo(w * 0.365f, h * 0.295f)
                        quadraticTo(w * 0.41f, h * 0.24f, w * 0.455f, h * 0.295f)
                    }
                    val rightArc = Path().apply {
                        moveTo(w * 0.545f, h * 0.295f)
                        quadraticTo(w * 0.59f, h * 0.24f, w * 0.635f, h * 0.295f)
                    }
                    drawPath(leftArc, color = Color(0xFF0F172A), style = Stroke(width = w * 0.026f, cap = StrokeCap.Round))
                    drawPath(rightArc, color = Color(0xFF0F172A), style = Stroke(width = w * 0.026f, cap = StrokeCap.Round))
                }
                else -> {
                    drawCircle(color = Color.White, radius = w * 0.052f, center = Offset(w * 0.41f, h * 0.28f))
                    drawCircle(color = Color.White, radius = w * 0.052f, center = Offset(w * 0.59f, h * 0.28f))
                    drawCircle(color = Color(0xFF020617), radius = w * 0.027f, center = Offset(w * 0.415f, h * 0.28f))
                    drawCircle(color = Color(0xFF020617), radius = w * 0.027f, center = Offset(w * 0.585f, h * 0.28f))
                    drawCircle(color = Color.White, radius = w * 0.009f, center = Offset(w * 0.422f, h * 0.27f))
                    drawCircle(color = Color.White, radius = w * 0.009f, center = Offset(w * 0.592f, h * 0.27f))
                    if (hungerLevel < 35) {
                        // Slightly sleepy/hungry upper lids
                        drawLine(
                            color = Color(0xFF0F172A),
                            start = Offset(w * 0.36f, h * 0.245f),
                            end = Offset(w * 0.46f, h * 0.255f),
                            strokeWidth = w * 0.02f,
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = Color(0xFF0F172A),
                            start = Offset(w * 0.54f, h * 0.255f),
                            end = Offset(w * 0.64f, h * 0.245f),
                            strokeWidth = w * 0.02f,
                            cap = StrokeCap.Round
                        )
                    }
                }
            }

            // Happy blush cheeks when cared for or reacting
            if (happinessLevel >= 70 || joyfulEyes || mood == PenguinReactionMood.ENCOURAGING) {
                drawOval(
                    color = Color(0xFFF472B6).copy(alpha = 0.52f),
                    topLeft = Offset(w * 0.31f, h * 0.32f),
                    size = Size(w * 0.07f, h * 0.04f)
                )
                drawOval(
                    color = Color(0xFFF472B6).copy(alpha = 0.52f),
                    topLeft = Offset(w * 0.62f, h * 0.32f),
                    size = Size(w * 0.07f, h * 0.04f)
                )
            }

            // Beak
            val beak = Path().apply {
                moveTo(w * 0.435f, h * 0.33f)
                lineTo(w * 0.565f, h * 0.33f)
                lineTo(w * 0.50f, h * 0.405f)
                close()
            }
            drawPath(beak, color = Color(0xFFF59E0B))

            // Head & face accessories
            when (accessory) {
                PenguinAccessory.NONE,
                PenguinAccessory.RED_SCARF,
                PenguinAccessory.WOODEN_KATANA,
                PenguinAccessory.CALLIGRAPHY_BRUSH -> Unit

                PenguinAccessory.HEADBAND -> {
                    drawRoundRect(
                        color = Color(0xFFEF4444),
                        topLeft = Offset(w * 0.27f, h * 0.17f),
                        size = Size(w * 0.46f, h * 0.055f),
                        cornerRadius = CornerRadius(w * 0.02f, w * 0.02f)
                    )
                    drawLine(
                        color = Color(0xFFEF4444),
                        start = Offset(w * 0.72f, h * 0.19f),
                        end = Offset(w * 0.84f, h * 0.24f),
                        strokeWidth = w * 0.035f,
                        cap = StrokeCap.Round
                    )
                }

                PenguinAccessory.ROUND_GLASSES -> {
                    drawCircle(
                        color = Color(0xFF38BDF8),
                        radius = w * 0.072f,
                        center = Offset(w * 0.41f, h * 0.28f),
                        style = Stroke(width = w * 0.024f)
                    )
                    drawCircle(
                        color = Color(0xFF38BDF8),
                        radius = w * 0.072f,
                        center = Offset(w * 0.59f, h * 0.28f),
                        style = Stroke(width = w * 0.024f)
                    )
                    drawLine(
                        color = Color(0xFF38BDF8),
                        start = Offset(w * 0.482f, h * 0.28f),
                        end = Offset(w * 0.518f, h * 0.28f),
                        strokeWidth = w * 0.024f
                    )
                }

                PenguinAccessory.STRAW_KASA -> {
                    val kasa = Path().apply {
                        moveTo(w * 0.16f, h * 0.22f)
                        lineTo(w * 0.50f, h * 0.04f)
                        lineTo(w * 0.84f, h * 0.22f)
                        quadraticTo(w * 0.50f, h * 0.255f, w * 0.16f, h * 0.22f)
                        close()
                    }
                    drawPath(kasa, color = Color(0xFFD97706))
                    drawPath(
                        kasa,
                        color = Color(0xFFFDE68A).copy(alpha = 0.55f),
                        style = Stroke(width = w * 0.018f)
                    )
                    drawLine(
                        color = Color(0xFF92400E),
                        start = Offset(w * 0.33f, h * 0.145f),
                        end = Offset(w * 0.67f, h * 0.145f),
                        strokeWidth = w * 0.018f
                    )
                }

                PenguinAccessory.GOLDEN_CROWN -> {
                    val crown = Path().apply {
                        moveTo(w * 0.35f, h * 0.13f)
                        lineTo(w * 0.39f, h * 0.04f)
                        lineTo(w * 0.46f, h * 0.10f)
                        lineTo(w * 0.50f, h * 0.02f)
                        lineTo(w * 0.54f, h * 0.10f)
                        lineTo(w * 0.61f, h * 0.04f)
                        lineTo(w * 0.65f, h * 0.13f)
                        close()
                    }
                    drawPath(crown, color = Color(0xFFFBBF24))
                    drawCircle(
                        color = Color(0xFFEF4444),
                        radius = w * 0.018f,
                        center = Offset(w * 0.50f, h * 0.095f)
                    )
                }
                PenguinAccessory.LOFI_HEADPHONES -> {
                    val celeste = Color(0xFF38BDF8)
                    drawArc(
                        color = celeste,
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = Offset(w * 0.27f, h * 0.10f),
                        size = Size(w * 0.46f, h * 0.34f),
                        style = Stroke(width = w * 0.035f, cap = StrokeCap.Round)
                    )
                    drawOval(color = celeste, topLeft = Offset(w * 0.22f, h * 0.23f), size = Size(w * 0.10f, h * 0.13f))
                    drawOval(color = celeste, topLeft = Offset(w * 0.68f, h * 0.23f), size = Size(w * 0.10f, h * 0.13f))
                }
            }
        }
    }
}

/**
 * Compañero animado Pingüi durante las sesiones (aciertos, ánimo tras fallos y toques).
 * Totalmente independiente de Toshiro, Sofi y Marco.
 */
@Composable
fun PenguinCompanionReactionBanner(
    visible: Boolean,
    defaultMessage: String? = null,
    modifier: Modifier = Modifier
) {
    val mascot = LocalPenguinMascotState.current
    val actions = LocalPenguinMascotActions.current
    val displayMessage = mascot.reactionMessage?.takeIf { it.isNotBlank() } ?: defaultMessage

    AnimatedVisibility(
        visible = visible && !displayMessage.isNullOrBlank(),
        enter = fadeIn(tween(220)) + scaleIn(initialScale = 0.94f),
        exit = fadeOut(tween(180)),
        modifier = modifier
    ) {
        val semantics = LocalSenseiSemanticColors.current
        val borderColor = when (mascot.reactionMood) {
            PenguinReactionMood.CELEBRATING, PenguinReactionMood.FED -> semantics.success
            PenguinReactionMood.ENCOURAGING -> semantics.gold
            PenguinReactionMood.STUDY_REMINDER -> MaterialTheme.colorScheme.tertiary
            else -> MaterialTheme.colorScheme.primary
        }
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            border = BorderStroke(1.2.dp, borderColor.copy(alpha = 0.65f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("penguin_companion_banner")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PenguinMascotCanvas(
                    outfit = mascot.equippedOutfit,
                    accessory = mascot.equippedAccessory,
                    happinessLevel = mascot.happinessLevel,
                    hungerLevel = mascot.hungerLevel,
                    mood = mascot.reactionMood,
                    reactionNonce = mascot.reactionNonce,
                    size = 56.dp,
                    onTap = actions.onTapPenguin,
                    modifier = Modifier.testTag("session_penguin_canvas")
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "${mascot.petName} • Compañero",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = borderColor
                    )
                    Text(
                        text = displayMessage.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PenguinWardrobeSheet(
    onDismiss: () -> Unit
) {
    val mascot = LocalPenguinMascotState.current
    val actions = LocalPenguinMascotActions.current
    val semantics = LocalSenseiSemanticColors.current

    var previewOutfit by remember(mascot.equippedOutfit) { mutableStateOf(mascot.equippedOutfit) }
    var previewAccessory by remember(mascot.equippedAccessory) { mutableStateOf(mascot.equippedAccessory) }
    var previewTapNonce by remember { mutableLongStateOf(0L) }
    var showRenameDialog by remember { mutableStateOf(false) }

    val isPreviewingDifferent =
        previewOutfit != mascot.equippedOutfit || previewAccessory != mascot.equippedAccessory

    if (showRenameDialog) {
        var nameInput by remember(mascot.petName) { mutableStateOf(mascot.petName) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Nombre de tu mascota") },
            text = {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("Ej: Pingüi, Mochi, Kumo") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("rename_penguin_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        actions.onRenamePenguin(nameInput)
                        showRenameDialog = false
                    },
                    enabled = nameInput.isNotBlank(),
                    modifier = Modifier.testTag("confirm_rename_penguin_button")
                ) {
                    Text("Guardar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text("Cancelar")
                }
            }
        )
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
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
                    Icon(Icons.Default.Checkroom, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = mascot.petName,
                                style = MaterialTheme.typography.headlineSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            IconButton(
                                onClick = { showRenameDialog = true },
                                modifier = Modifier.size(34.dp).testTag("rename_penguin_button")
                            ) {
                                Icon(
                                    Icons.Default.Edit,
                                    contentDescription = "Cambiar nombre de mascota",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        Text(
                            "Mascota del estudio • Independiente de los tutores IA",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Surface(
                    color = semantics.gold.copy(alpha = 0.16f),
                    shape = MaterialTheme.shapes.small
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.SetMeal, contentDescription = null, tint = semantics.gold, modifier = Modifier.size(16.dp))
                        Text(
                            "${mascot.fishCount} peces",
                            style = MaterialTheme.typography.labelLarge,
                            color = semantics.gold
                        )
                    }
                }
            }

            // Live Mascot Interactive Preview & Feed / Care Panel
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                border = if (isPreviewingDifferent) BorderStroke(1.2.dp, semantics.gold) else null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (isPreviewingDifferent) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = semantics.gold.copy(alpha = 0.18f),
                                shape = MaterialTheme.shapes.extraSmall
                            ) {
                                Text(
                                    text = "Vista previa: ${previewOutfit.title} + ${previewAccessory.title}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = semantics.gold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            TextButton(onClick = {
                                previewOutfit = mascot.equippedOutfit
                                previewAccessory = mascot.equippedAccessory
                            }) {
                                Text("Restablecer")
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            PenguinMascotCanvas(
                                outfit = previewOutfit,
                                accessory = previewAccessory,
                                happinessLevel = mascot.happinessLevel,
                                hungerLevel = mascot.hungerLevel,
                                mood = if (previewTapNonce > 0L) PenguinReactionMood.TAPPED else mascot.reactionMood,
                                reactionNonce = mascot.reactionNonce + previewTapNonce,
                                size = 104.dp,
                                onTap = {
                                    previewTapNonce++
                                    actions.onTapPenguin()
                                },
                                modifier = Modifier.testTag("wardrobe_penguin_preview")
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(mascot.moodLabel, style = MaterialTheme.typography.titleMedium)
                            Text("Ropa: ${previewOutfit.title}", style = MaterialTheme.typography.bodyMedium)
                            Text("Accesorio: ${previewAccessory.title}", style = MaterialTheme.typography.bodyMedium)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Icon(Icons.Default.LocalFireDepartment, contentDescription = null, tint = semantics.gold, modifier = Modifier.size(14.dp))
                                    Text("Racha ${mascot.studyStreakDays}d", style = MaterialTheme.typography.labelSmall, color = semantics.gold)
                                }
                                Text(
                                    "Cuidados: ${mascot.careInteractionsCount}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = semantics.success
                                )
                            }
                        }
                    }

                    if (!mascot.reactionMessage.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "“${mascot.reactionMessage}”",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Saciedad", style = MaterialTheme.typography.labelMedium)
                            Text("${mascot.hungerLevel}%", style = MaterialTheme.typography.labelMedium)
                        }
                        LinearProgressIndicator(
                            progress = { mascot.hungerLevel / 100f },
                            modifier = Modifier.fillMaxWidth().height(7.dp)
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Felicidad", style = MaterialTheme.typography.labelMedium)
                            Text("${mascot.happinessLevel}%", style = MaterialTheme.typography.labelMedium)
                        }
                        LinearProgressIndicator(
                            progress = { mascot.happinessLevel / 100f },
                            color = semantics.success,
                            modifier = Modifier.fillMaxWidth().height(7.dp)
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = actions.onFeedPenguin,
                            enabled = mascot.fishCount >= 1,
                            modifier = Modifier.weight(1f).testTag("feed_penguin_button")
                        ) {
                            Icon(Icons.Default.Restaurant, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Snack (-1 🐟)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        FilledTonalButton(
                            onClick = actions.onFeedFeast,
                            enabled = mascot.fishCount >= 3,
                            modifier = Modifier.weight(1f).testTag("feed_feast_penguin_button")
                        ) {
                            Text("Banquete (-3 🐟)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    OutlinedButton(
                        onClick = actions.onCareForPenguin,
                        modifier = Modifier.fillMaxWidth().testTag("care_penguin_button")
                    ) {
                        Icon(Icons.Default.Favorite, contentDescription = null, tint = Color(0xFFF43F5E), modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Mimar a ${mascot.petName} (+10 ánimo)")
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null)
                    Text(
                        "Recompensas por lección (nota de 0 a 10): 7 o más = +5 pescados; entre 5.1 y 6.9 = +3 pescados; 5 o menos = +2 pescados (más +1 por acierto nuevo). Lo que desbloqueas se guarda para siempre.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            Text("Atuendos desbloqueables", style = MaterialTheme.typography.titleLarge)
            PenguinOutfit.entries.forEach { outfit ->
                val unlocked = outfit.id in mascot.unlockedOutfits
                val equipped = mascot.equippedOutfit == outfit
                val isPreviewing = previewOutfit == outfit && isPreviewingDifferent
                WardrobeItemCard(
                    title = outfit.title,
                    description = outfit.description,
                    costFish = outfit.costFish,
                    unlocked = unlocked,
                    equipped = equipped,
                    isPreviewing = isPreviewing,
                    canAfford = mascot.fishCount >= outfit.costFish,
                    onPreview = {
                        previewOutfit = outfit
                        previewTapNonce++
                    },
                    onClick = {
                        previewOutfit = outfit
                        actions.onSelectOutfit(outfit)
                    },
                    testTag = "outfit_card_${outfit.id}"
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            Text("Accesorios", style = MaterialTheme.typography.titleLarge)
            PenguinAccessory.entries.forEach { accessory ->
                val unlocked = accessory.id in mascot.unlockedAccessories
                val equipped = mascot.equippedAccessory == accessory
                val isPreviewing = previewAccessory == accessory && isPreviewingDifferent
                WardrobeItemCard(
                    title = accessory.title,
                    description = accessory.description,
                    costFish = accessory.costFish,
                    unlocked = unlocked,
                    equipped = equipped,
                    isPreviewing = isPreviewing,
                    canAfford = mascot.fishCount >= accessory.costFish,
                    onPreview = {
                        previewAccessory = accessory
                        previewTapNonce++
                    },
                    onClick = {
                        previewAccessory = accessory
                        actions.onSelectAccessory(accessory)
                    },
                    testTag = "accessory_card_${accessory.id}"
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Cerrar") }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun WardrobeItemCard(
    title: String,
    description: String,
    costFish: Int,
    unlocked: Boolean,
    equipped: Boolean,
    isPreviewing: Boolean,
    canAfford: Boolean,
    onPreview: () -> Unit,
    onClick: () -> Unit,
    testTag: String
) {
    val semantics = LocalSenseiSemanticColors.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag(testTag),
        colors = CardDefaults.cardColors(
            containerColor = if (equipped) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceVariant
        ),
        border = when {
            equipped -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
            isPreviewing -> BorderStroke(1.2.dp, semantics.gold)
            else -> null
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (!equipped) {
                    IconButton(
                        onClick = onPreview,
                        modifier = Modifier.size(40.dp).testTag("${testTag}_preview")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Visibility,
                            contentDescription = "Vista previa de $title",
                            tint = if (isPreviewing) semantics.gold else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                when {
                    equipped -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Default.CheckCircle, contentDescription = "Equipado", tint = semantics.success, modifier = Modifier.size(18.dp))
                            Text("Equipado", style = MaterialTheme.typography.labelMedium, color = semantics.success)
                        }
                    }
                    unlocked -> {
                        OutlinedButton(onClick = onClick) {
                            Text("Equipar")
                        }
                    }
                    else -> {
                        Surface(
                            color = if (canAfford) semantics.gold.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surface,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.clickable(onClick = onClick)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = if (canAfford) Icons.Default.SetMeal else Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = if (canAfford) semantics.gold else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "$costFish 🐟",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (canAfford) semantics.gold else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
