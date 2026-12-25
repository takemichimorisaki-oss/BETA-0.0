package com.example.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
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
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.CountryTheme
import com.example.model.PenguinAccessory
import com.example.model.PenguinHat
import com.example.model.PenguinMascotState
import com.example.model.PenguinOutfit
import com.example.model.PenguinReactionMood
import com.example.model.PenguinScarf
import com.example.ui.theme.LocalCountryTheme
import com.example.ui.theme.LocalSenseiSemanticColors
import com.example.voice.gemini.GeminiTtsService
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class PenguinMascotActions(
    val onOpenWardrobe: () -> Unit = {},
    val onSelectOutfit: (PenguinOutfit) -> Unit = {},
    val onSelectAccessory: (PenguinAccessory) -> Unit = {},
    val onSelectHat: (PenguinHat) -> Unit = {},
    val onSelectScarf: (PenguinScarf) -> Unit = {},
    val onFeedPenguin: () -> Unit = {},
    val onFeedFeast: () -> Unit = {},
    val onCareForPenguin: () -> Unit = {},
    val onTapPenguin: () -> Unit = {},
    val onPetPenguin: () -> Unit = {},
    val onRenamePenguin: (String) -> Unit = {},
    val onToggleSoundMute: () -> Unit = {},
    val onToggleAnimations: (Boolean) -> Unit = {},
    val onResetAppearance: () -> Unit = {}
)

/**
 * Estado global independiente para la mascota Pingüinito (separada de los tutores IA).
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
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = "${mascot.fishCount} 🐟",
                fontFamily = com.example.ui.theme.PlusJakartaFontFamily,
                fontSize = 13.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun PenguinMascotCanvas(
    outfit: PenguinOutfit,
    accessory: PenguinAccessory,
    hat: PenguinHat = LocalPenguinMascotState.current.equippedHat,
    scarf: PenguinScarf = LocalPenguinMascotState.current.equippedScarf,
    happinessLevel: Int = 80,
    hungerLevel: Int = 75,
    mood: PenguinReactionMood = PenguinReactionMood.IDLE,
    reactionNonce: Long = 0L,
    animationsEnabled: Boolean = LocalPenguinMascotState.current.animationsEnabled,
    size: Dp = 88.dp,
    onTap: (() -> Unit)? = null,
    onPet: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    useLegacyVectorArt: Boolean = false
) {
    if (!useLegacyVectorArt) {
        PenguinSpriteMascotView(
            mood = mood,
            reactionNonce = reactionNonce,
            animationsEnabled = animationsEnabled,
            size = size,
            onTap = onTap,
            onPet = onPet,
            modifier = modifier
        )
        return
    }

    val semantics = LocalSenseiSemanticColors.current
    val country = LocalCountryTheme.current
    val ringColor = MaterialTheme.colorScheme.primary
    val scope = rememberCoroutineScope()

    var localHappyHold by remember { mutableStateOf(false) }
    var dragHappySent by remember { mutableStateOf(false) }
    val dragOffsetX = remember { Animatable(0f) }
    val dragOffsetY = remember { Animatable(0f) }

    val effectiveMood = if (localHappyHold) PenguinReactionMood.HAPPY_PETTED else mood

    val accentColor = when (effectiveMood) {
        PenguinReactionMood.CELEBRATING,
        PenguinReactionMood.FED,
        PenguinReactionMood.DANCING,
        PenguinReactionMood.CLAPPING,
        PenguinReactionMood.JUMPING -> semantics.success
        PenguinReactionMood.ENCOURAGING, PenguinReactionMood.WAKING_UP -> semantics.gold
        PenguinReactionMood.STUDY_REMINDER,
        PenguinReactionMood.SAD_GENTLE,
        PenguinReactionMood.CRYING -> MaterialTheme.colorScheme.tertiary
        PenguinReactionMood.TAPPED,
        PenguinReactionMood.HAPPY_PETTED,
        PenguinReactionMood.GREETING,
        PenguinReactionMood.TALKING -> semantics.sakuraAccent
        PenguinReactionMood.FOCUSED -> MaterialTheme.colorScheme.primary
        PenguinReactionMood.YAWNING, PenguinReactionMood.SLEEPING -> MaterialTheme.colorScheme.secondary
        PenguinReactionMood.IDLE, PenguinReactionMood.WALKING, PenguinReactionMood.LOOKING_AT_USER -> ringColor
    }

    val medallionBg = when (country) {
        CountryTheme.JAPAN -> Color(0xFF2B1829)
        CountryTheme.EL_SALVADOR -> Color(0xFF0E294B)
        CountryTheme.MEXICO -> Color(0xFF0B3227)
        CountryTheme.KOREA -> Color(0xFF172554)
        CountryTheme.CHINA -> Color(0xFF341212)
    }

    // Idle & mood continuous animations (strictly paused when animationsEnabled == false)
    val idleBob: Float
    val breathProgress: Float
    val wingFlutter: Float
    val sparkleSpin: Float
    val yawnCycle: Float
    val sleepDrift: Float

    if (animationsEnabled) {
        val infiniteTransition = rememberInfiniteTransition(label = "penguin_idle")
        val bobAnim by infiniteTransition.animateFloat(
            initialValue = -1f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = when (effectiveMood) {
                        PenguinReactionMood.CELEBRATING,
                        PenguinReactionMood.DANCING,
                        PenguinReactionMood.HAPPY_PETTED -> 520
                        PenguinReactionMood.FOCUSED -> 1900
                        PenguinReactionMood.SLEEPING,
                        PenguinReactionMood.YAWNING -> 2200
                        else -> 1500
                    },
                    easing = FastOutSlowInEasing
                ),
                repeatMode = RepeatMode.Reverse
            ),
            label = "idle_bob"
        )
        val breathAnim by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = if (effectiveMood == PenguinReactionMood.SLEEPING) 2400 else 1700,
                    easing = FastOutSlowInEasing
                ),
                repeatMode = RepeatMode.Reverse
            ),
            label = "breath_cycle"
        )
        val wingAnim by infiniteTransition.animateFloat(
            initialValue = -1f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = if (
                        effectiveMood == PenguinReactionMood.CELEBRATING ||
                        effectiveMood == PenguinReactionMood.TAPPED ||
                        effectiveMood == PenguinReactionMood.HAPPY_PETTED ||
                        effectiveMood == PenguinReactionMood.GREETING ||
                        effectiveMood == PenguinReactionMood.DANCING ||
                        effectiveMood == PenguinReactionMood.CLAPPING
                    ) 230 else 1300,
                    easing = FastOutSlowInEasing
                ),
                repeatMode = RepeatMode.Reverse
            ),
            label = "wing_flutter"
        )
        val spinAnim by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 4800, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "sparkle_spin"
        )
        val yawnAnim by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "yawn_cycle"
        )
        val zzzAnim by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "sleep_drift"
        )
        idleBob = bobAnim
        breathProgress = breathAnim
        wingFlutter = wingAnim
        sparkleSpin = spinAnim
        yawnCycle = yawnAnim
        sleepDrift = zzzAnim
    } else {
        idleBob = 0f
        breathProgress = 0.5f
        wingFlutter = 0f
        sparkleSpin = 0f
        yawnCycle = if (effectiveMood == PenguinReactionMood.YAWNING) 0.85f else 0f
        sleepDrift = 0.35f
    }

    var isBlinking by remember { mutableStateOf(false) }
    LaunchedEffect(animationsEnabled, effectiveMood) {
        if (!animationsEnabled) {
            isBlinking = false
            return@LaunchedEffect
        }
        while (true) {
            delay(if (effectiveMood == PenguinReactionMood.FOCUSED) 4200L else 3200L)
            isBlinking = true
            delay(130L)
            isBlinking = false
        }
    }

    val jumpOffset = remember { Animatable(0f) }
    val popScale = remember { Animatable(1f) }
    val tiltDeg = remember { Animatable(0f) }
    val particleProgress = remember { Animatable(0f) }

    LaunchedEffect(reactionNonce, effectiveMood, animationsEnabled) {
        if (!animationsEnabled) {
            jumpOffset.snapTo(0f)
            popScale.snapTo(1f)
            tiltDeg.snapTo(
                when (effectiveMood) {
                    PenguinReactionMood.SAD_GENTLE -> -6f
                    PenguinReactionMood.FOCUSED -> 3f
                    else -> 0f
                }
            )
            particleProgress.snapTo(
                if (effectiveMood == PenguinReactionMood.CELEBRATING || effectiveMood == PenguinReactionMood.FED) 0.4f else 0f
            )
            return@LaunchedEffect
        }
        if (reactionNonce == 0L && effectiveMood == PenguinReactionMood.IDLE) return@LaunchedEffect
        val targetJump = when (effectiveMood) {
            PenguinReactionMood.CELEBRATING,
            PenguinReactionMood.FED,
            PenguinReactionMood.JUMPING,
            PenguinReactionMood.DANCING -> -0.14f
            PenguinReactionMood.TAPPED,
            PenguinReactionMood.HAPPY_PETTED,
            PenguinReactionMood.GREETING,
            PenguinReactionMood.WAKING_UP -> -0.11f
            PenguinReactionMood.STUDY_REMINDER, PenguinReactionMood.CLAPPING -> -0.06f
            PenguinReactionMood.ENCOURAGING -> -0.03f
            PenguinReactionMood.FOCUSED -> -0.01f
            PenguinReactionMood.SLEEPING,
            PenguinReactionMood.YAWNING,
            PenguinReactionMood.SAD_GENTLE,
            PenguinReactionMood.CRYING -> 0.02f
            PenguinReactionMood.IDLE,
            PenguinReactionMood.WALKING,
            PenguinReactionMood.LOOKING_AT_USER,
            PenguinReactionMood.TALKING -> 0f
        }
        val targetScale = when (effectiveMood) {
            PenguinReactionMood.CELEBRATING,
            PenguinReactionMood.TAPPED,
            PenguinReactionMood.HAPPY_PETTED,
            PenguinReactionMood.GREETING,
            PenguinReactionMood.FED,
            PenguinReactionMood.DANCING -> 1.12f
            PenguinReactionMood.STUDY_REMINDER, PenguinReactionMood.WAKING_UP, PenguinReactionMood.CLAPPING -> 1.07f
            PenguinReactionMood.ENCOURAGING, PenguinReactionMood.JUMPING -> 1.04f
            else -> 1f
        }
        val targetTilt = when (effectiveMood) {
            PenguinReactionMood.ENCOURAGING, PenguinReactionMood.SAD_GENTLE -> -8f
            PenguinReactionMood.STUDY_REMINDER, PenguinReactionMood.GREETING -> 8f
            PenguinReactionMood.TAPPED, PenguinReactionMood.HAPPY_PETTED, PenguinReactionMood.DANCING -> -7f
            PenguinReactionMood.FOCUSED -> 3f
            else -> 0f
        }
        launch {
            jumpOffset.animateTo(
                targetJump,
                spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
            )
            jumpOffset.animateTo(
                0f,
                spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessLow)
            )
        }
        launch {
            popScale.animateTo(targetScale, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
            popScale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioNoBouncy))
        }
        launch {
            tiltDeg.animateTo(targetTilt, tween(150))
            if (
                effectiveMood == PenguinReactionMood.STUDY_REMINDER ||
                effectiveMood == PenguinReactionMood.DANCING ||
                effectiveMood == PenguinReactionMood.HAPPY_PETTED
            ) {
                tiltDeg.animateTo(-targetTilt, tween(150))
            }
            tiltDeg.animateTo(
                if (effectiveMood == PenguinReactionMood.SAD_GENTLE) -5f else 0f,
                spring(dampingRatio = Spring.DampingRatioMediumBouncy)
            )
        }
        if (effectiveMood != PenguinReactionMood.IDLE && effectiveMood != PenguinReactionMood.FOCUSED) {
            launch {
                particleProgress.snapTo(0.01f)
                particleProgress.animateTo(1f, tween(durationMillis = 1200, easing = FastOutSlowInEasing))
                if (effectiveMood != PenguinReactionMood.CELEBRATING && effectiveMood != PenguinReactionMood.DANCING) {
                    particleProgress.snapTo(0f)
                }
            }
        }
    }

    val interactiveMod = if (onTap != null || onPet != null) {
        modifier
            .size(size)
            .pointerInput(onTap, onPet) {
                detectTapGestures(
                    onTap = { onTap?.invoke() },
                    onLongPress = {
                        localHappyHold = true
                        onPet?.invoke()
                        scope.launch {
                            delay(1200L)
                            localHappyHold = false
                        }
                    }
                )
            }
            .pointerInput(onPet) {
                if (onPet != null) {
                    detectDragGestures(
                        onDragStart = {
                            localHappyHold = true
                            dragHappySent = false
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            scope.launch {
                                val limit = this@pointerInput.size.width * 0.14f
                                dragOffsetX.snapTo((dragOffsetX.value + dragAmount.x * 0.35f).coerceIn(-limit, limit))
                                dragOffsetY.snapTo((dragOffsetY.value + dragAmount.y * 0.35f).coerceIn(-limit, limit))
                            }
                            if (!dragHappySent) {
                                dragHappySent = true
                                onPet()
                            }
                        },
                        onDragEnd = {
                            scope.launch {
                                launch { dragOffsetX.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy)) }
                                launch { dragOffsetY.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy)) }
                                delay(650L)
                                localHappyHold = false
                            }
                        },
                        onDragCancel = {
                            scope.launch {
                                launch { dragOffsetX.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy)) }
                                launch { dragOffsetY.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy)) }
                                localHappyHold = false
                            }
                        }
                    )
                }
            }
            .semantics { contentDescription = "Mascota interactiva Pingüinito. Toca para saludar o mantén/arrastra para mimar" }
    } else {
        modifier.size(size)
    }

    Canvas(modifier = interactiveMod) {
        val w = this.size.width
        val h = this.size.height

        // Circular country-tinted backdrop
        drawCircle(
            color = medallionBg,
            radius = w * 0.48f,
            center = Offset(w * 0.5f, h * 0.52f)
        )
        drawCircle(
            color = accentColor.copy(alpha = 0.62f),
            radius = w * 0.48f,
            center = Offset(w * 0.5f, h * 0.52f),
            style = Stroke(width = w * 0.032f)
        )

        // Confetti burst + jumping orange fish on CELEBRATING / FED / DANCING
        val pProg = particleProgress.value
        val showConfetti = (effectiveMood == PenguinReactionMood.CELEBRATING ||
            effectiveMood == PenguinReactionMood.DANCING ||
            effectiveMood == PenguinReactionMood.FED) && (pProg > 0f || !animationsEnabled)
        if (showConfetti) {
            val confettiT = if (animationsEnabled) pProg.coerceIn(0f, 1f) else 0.4f
            val confettiAlpha = if (animationsEnabled) (1f - (confettiT * 0.85f)).coerceIn(0.2f, 1f) else 0.85f
            drawCelebrationConfetti(w, h, confettiT, confettiAlpha)
            drawJumpingRewardFish(w, h, confettiT, confettiAlpha)
        } else if (pProg > 0.01f && effectiveMood != PenguinReactionMood.SLEEPING && effectiveMood != PenguinReactionMood.YAWNING) {
            val sparkAlpha = (1f - pProg).coerceIn(0f, 1f)
            rotate(degrees = sparkleSpin * 0.25f, pivot = Offset(w * 0.5f, h * 0.5f)) {
                val sparkColor = when (effectiveMood) {
                    PenguinReactionMood.TAPPED,
                    PenguinReactionMood.HAPPY_PETTED,
                    PenguinReactionMood.GREETING -> Color(0xFFF472B6)
                    PenguinReactionMood.ENCOURAGING,
                    PenguinReactionMood.SAD_GENTLE -> Color(0xFF38BDF8)
                    else -> Color(0xFFF59E0B)
                }.copy(alpha = sparkAlpha)
                drawCircle(sparkColor, radius = w * 0.025f, center = Offset(w * 0.16f, h * 0.22f))
                drawCircle(sparkColor, radius = w * 0.022f, center = Offset(w * 0.84f, h * 0.20f))
                drawCircle(sparkColor, radius = w * 0.018f, center = Offset(w * 0.14f, h * 0.68f))
                drawCircle(sparkColor, radius = w * 0.024f, center = Offset(w * 0.86f, h * 0.66f))
            }
        }

        val breathY = 1f + (breathProgress - 0.5f) * (if (effectiveMood == PenguinReactionMood.SLEEPING) 0.05f else 0.036f)
        val breathX = 1f - (breathProgress - 0.5f) * 0.022f
        val totalDy = (idleBob * h * 0.016f) + (jumpOffset.value * h) + dragOffsetY.value
        val totalDx = dragOffsetX.value
        val scaleX = popScale.value * breathX
        val scaleY = popScale.value * breathY

        withTransform({
            translate(left = totalDx, top = totalDy)
            scale(scaleX = scaleX, scaleY = scaleY, pivot = Offset(w * 0.5f, h * 0.62f))
            rotate(degrees = tiltDeg.value, pivot = Offset(w * 0.5f, h * 0.58f))
        }) {
            // Back accessories (Wooden Katana or Calligraphy Brush)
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

            if (accessory == PenguinAccessory.CALLIGRAPHY_BRUSH) {
                drawLine(
                    color = Color(0xFF92400E),
                    start = Offset(w * 0.88f, h * 0.78f),
                    end = Offset(w * 0.18f, h * 0.24f),
                    strokeWidth = w * 0.048f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = Color(0xFFFBBF24),
                    start = Offset(w * 0.26f, h * 0.30f),
                    end = Offset(w * 0.19f, h * 0.25f),
                    strokeWidth = w * 0.06f,
                    cap = StrokeCap.Round
                )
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

            // Penguin feet
            drawOval(color = Color(0xFFF59E0B), topLeft = Offset(w * 0.28f, h * 0.83f), size = Size(w * 0.18f, h * 0.09f))
            drawOval(color = Color(0xFFF59E0B), topLeft = Offset(w * 0.54f, h * 0.83f), size = Size(w * 0.18f, h * 0.09f))

            // Animated Flippers
            val wingLift = when (effectiveMood) {
                PenguinReactionMood.CELEBRATING,
                PenguinReactionMood.FED,
                PenguinReactionMood.DANCING,
                PenguinReactionMood.CLAPPING,
                PenguinReactionMood.JUMPING -> -20f + (wingFlutter * 14f)
                PenguinReactionMood.TAPPED,
                PenguinReactionMood.HAPPY_PETTED,
                PenguinReactionMood.GREETING,
                PenguinReactionMood.WAKING_UP -> -15f + (wingFlutter * 12f)
                PenguinReactionMood.STUDY_REMINDER -> -10f + (wingFlutter * 8f)
                PenguinReactionMood.FOCUSED -> -4f + (wingFlutter * 2f)
                PenguinReactionMood.YAWNING -> -8f * yawnCycle
                PenguinReactionMood.SLEEPING -> 6f
                PenguinReactionMood.SAD_GENTLE -> 10f
                else -> wingFlutter * 4f
            }
            val flipperColor = Color(0xFF1E3A5F)
            rotate(degrees = -wingLift, pivot = Offset(w * 0.22f, h * 0.48f)) {
                drawOval(color = flipperColor, topLeft = Offset(w * 0.12f, h * 0.44f), size = Size(w * 0.13f, h * 0.30f))
            }
            rotate(degrees = wingLift, pivot = Offset(w * 0.78f, h * 0.48f)) {
                drawOval(color = flipperColor, topLeft = Offset(w * 0.75f, h * 0.44f), size = Size(w * 0.13f, h * 0.30f))
            }

            // Fluffy round kawaii torso
            drawOval(color = Color(0xFF1E3A5F), topLeft = Offset(w * 0.20f, h * 0.36f), size = Size(w * 0.60f, h * 0.52f))
            // Soft cream-white belly
            drawOval(color = Color(0xFFF8FAFC), topLeft = Offset(w * 0.30f, h * 0.45f), size = Size(w * 0.40f, h * 0.38f))

            // ALL 17 Outfit Layers over Torso (no outfit left undrawn!)
            drawPenguinOutfit(outfit = outfit, w = w, h = h)

            // Scarf Layer (equippedScarf OR legacy accessory RED_SCARF)
            val effectiveScarf = when {
                scarf != PenguinScarf.NONE -> scarf
                accessory == PenguinAccessory.RED_SCARF -> PenguinScarf.RED_DOJO_SCARF
                else -> PenguinScarf.NONE
            }
            drawPenguinScarf(scarf = effectiveScarf, w = w, h = h)

            // Slightly large kawaii Penguin Head
            drawCircle(color = Color(0xFF1E3A5F), radius = w * 0.25f, center = Offset(w * 0.50f, h * 0.30f))
            // Fluffy white face patch
            drawOval(
                color = Color(0xFFF8FAFC).copy(alpha = 0.96f),
                topLeft = Offset(w * 0.32f, h * 0.20f),
                size = Size(w * 0.36f, h * 0.23f)
            )

            // Expressive Eyes based on mood & blink state
            val joyfulEyes = effectiveMood == PenguinReactionMood.CELEBRATING ||
                effectiveMood == PenguinReactionMood.FED ||
                effectiveMood == PenguinReactionMood.TAPPED ||
                effectiveMood == PenguinReactionMood.HAPPY_PETTED ||
                effectiveMood == PenguinReactionMood.GREETING ||
                effectiveMood == PenguinReactionMood.DANCING ||
                effectiveMood == PenguinReactionMood.CLAPPING ||
                effectiveMood == PenguinReactionMood.WAKING_UP

            when {
                effectiveMood == PenguinReactionMood.SLEEPING || isBlinking -> {
                    drawLine(
                        color = Color(0xFF0F172A),
                        start = Offset(w * 0.36f, h * 0.285f),
                        end = Offset(w * 0.45f, h * 0.285f),
                        strokeWidth = w * 0.025f,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = Color(0xFF0F172A),
                        start = Offset(w * 0.55f, h * 0.285f),
                        end = Offset(w * 0.64f, h * 0.285f),
                        strokeWidth = w * 0.025f,
                        cap = StrokeCap.Round
                    )
                }
                effectiveMood == PenguinReactionMood.YAWNING -> {
                    // Half-closed sleepy eyes
                    drawLine(
                        color = Color(0xFF0F172A),
                        start = Offset(w * 0.36f, h * 0.278f),
                        end = Offset(w * 0.45f, h * 0.292f),
                        strokeWidth = w * 0.025f,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = Color(0xFF0F172A),
                        start = Offset(w * 0.64f, h * 0.278f),
                        end = Offset(w * 0.55f, h * 0.292f),
                        strokeWidth = w * 0.025f,
                        cap = StrokeCap.Round
                    )
                }
                joyfulEyes -> {
                    val leftArc = Path().apply {
                        moveTo(w * 0.365f, h * 0.295f)
                        quadraticTo(w * 0.41f, h * 0.235f, w * 0.455f, h * 0.295f)
                    }
                    val rightArc = Path().apply {
                        moveTo(w * 0.545f, h * 0.295f)
                        quadraticTo(w * 0.59f, h * 0.235f, w * 0.635f, h * 0.295f)
                    }
                    drawPath(leftArc, color = Color(0xFF0F172A), style = Stroke(width = w * 0.027f, cap = StrokeCap.Round))
                    drawPath(rightArc, color = Color(0xFF0F172A), style = Stroke(width = w * 0.027f, cap = StrokeCap.Round))
                }
                else -> {
                    drawCircle(color = Color.White, radius = w * 0.056f, center = Offset(w * 0.41f, h * 0.28f))
                    drawCircle(color = Color.White, radius = w * 0.056f, center = Offset(w * 0.59f, h * 0.28f))
                    drawCircle(color = Color(0xFF020617), radius = w * 0.031f, center = Offset(w * 0.415f, h * 0.28f))
                    drawCircle(color = Color(0xFF020617), radius = w * 0.031f, center = Offset(w * 0.585f, h * 0.28f))
                    drawCircle(color = Color.White, radius = w * 0.011f, center = Offset(w * 0.425f, h * 0.268f))
                    drawCircle(color = Color.White, radius = w * 0.011f, center = Offset(w * 0.595f, h * 0.268f))

                    if (effectiveMood == PenguinReactionMood.FOCUSED) {
                        // Determined concentrated eyebrows
                        drawLine(
                            color = Color(0xFF0F172A),
                            start = Offset(w * 0.35f, h * 0.215f),
                            end = Offset(w * 0.455f, h * 0.242f),
                            strokeWidth = w * 0.021f,
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = Color(0xFF0F172A),
                            start = Offset(w * 0.65f, h * 0.215f),
                            end = Offset(w * 0.545f, h * 0.242f),
                            strokeWidth = w * 0.021f,
                            cap = StrokeCap.Round
                        )
                    } else if (effectiveMood == PenguinReactionMood.SAD_GENTLE) {
                        // Gentle worried eyebrows & small teardrop
                        drawLine(
                            color = Color(0xFF0F172A),
                            start = Offset(w * 0.35f, h * 0.235f),
                            end = Offset(w * 0.45f, h * 0.215f),
                            strokeWidth = w * 0.019f,
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = Color(0xFF0F172A),
                            start = Offset(w * 0.55f, h * 0.215f),
                            end = Offset(w * 0.65f, h * 0.235f),
                            strokeWidth = w * 0.019f,
                            cap = StrokeCap.Round
                        )
                        drawOval(
                            color = Color(0xFF38BDF8),
                            topLeft = Offset(w * 0.62f, h * 0.31f),
                            size = Size(w * 0.032f, h * 0.05f)
                        )
                    } else if (hungerLevel < 35) {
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

            // Rosy kawaii cheeks
            if (happinessLevel >= 65 || joyfulEyes || effectiveMood == PenguinReactionMood.ENCOURAGING) {
                val cheekAlpha = if (effectiveMood == PenguinReactionMood.HAPPY_PETTED) 0.78f else 0.56f
                drawOval(
                    color = Color(0xFFF472B6).copy(alpha = cheekAlpha),
                    topLeft = Offset(w * 0.305f, h * 0.32f),
                    size = Size(w * 0.075f, h * 0.042f)
                )
                drawOval(
                    color = Color(0xFFF472B6).copy(alpha = cheekAlpha),
                    topLeft = Offset(w * 0.62f, h * 0.32f),
                    size = Size(w * 0.075f, h * 0.042f)
                )
            }

            // Cute rounded beak (opens gently when yawning!)
            val beak = Path().apply {
                moveTo(w * 0.438f, h * 0.325f)
                lineTo(w * 0.562f, h * 0.325f)
                quadraticTo(w * 0.50f, h * 0.415f, w * 0.438f, h * 0.325f)
                close()
            }
            drawPath(beak, color = Color(0xFFF59E0B))
            if (effectiveMood == PenguinReactionMood.YAWNING && yawnCycle > 0.25f) {
                val yawnH = h * (0.045f + 0.03f * yawnCycle)
                drawOval(
                    color = Color(0xFF7C2D12),
                    topLeft = Offset(w * 0.455f, h * 0.335f),
                    size = Size(w * 0.09f, yawnH)
                )
            }

            // Sleep Zzz bubbles (drifting gently upward when animations enabled)
            if (effectiveMood == PenguinReactionMood.SLEEPING) {
                drawSleepZzz(w, h - (sleepDrift * h * 0.06f), Color(0xFF93C5FD).copy(alpha = 0.65f + 0.35f * (1f - sleepDrift)))
            }

            // Pet heart accents on tap or long-press/drag
            if (effectiveMood == PenguinReactionMood.TAPPED || effectiveMood == PenguinReactionMood.HAPPY_PETTED) {
                drawMiniHeart(w * 0.79f, h * 0.19f, w * 0.062f, Color(0xFFF43F5E))
                if (effectiveMood == PenguinReactionMood.HAPPY_PETTED) {
                    drawMiniHeart(w * 0.21f, h * 0.21f, w * 0.048f, Color(0xFFFB7185))
                }
            }

            // Focus indicator dot near head when concentrating in exam/class
            if (effectiveMood == PenguinReactionMood.FOCUSED) {
                drawCircle(color = Color(0xFF38BDF8), radius = w * 0.032f, center = Offset(w * 0.80f, h * 0.22f))
                drawCircle(color = Color.White, radius = w * 0.014f, center = Offset(w * 0.80f, h * 0.22f))
            }

            // Head & face accessories
            drawPenguinAccessory(accessory = accessory, w = w, h = h)

            // Dedicated Hats Layer (PenguinHat)
            drawPenguinHat(hat = hat, w = w, h = h)
        }
    }
}

private fun DrawScope.drawPenguinOutfit(outfit: PenguinOutfit, w: Float, h: Float) {
    when (outfit) {
        PenguinOutfit.NATURAL -> Unit

        PenguinOutfit.CLASSIC_DOJO -> {
            drawRoundRect(color = Color(0xFFE2E8F0), topLeft = Offset(w * 0.24f, h * 0.47f), size = Size(w * 0.52f, h * 0.32f), cornerRadius = CornerRadius(w * 0.08f, w * 0.08f))
            drawLine(color = Color(0xFF0F172A), start = Offset(w * 0.35f, h * 0.47f), end = Offset(w * 0.55f, h * 0.66f), strokeWidth = w * 0.025f)
            drawLine(color = Color(0xFF0F172A), start = Offset(w * 0.65f, h * 0.47f), end = Offset(w * 0.45f, h * 0.66f), strokeWidth = w * 0.025f)
            drawRect(color = Color(0xFF1E293B), topLeft = Offset(w * 0.24f, h * 0.65f), size = Size(w * 0.52f, h * 0.06f))
        }

        PenguinOutfit.WHITE_SCHOOL_SHIRT -> {
            drawRoundRect(color = Color(0xFFFFFFFF), topLeft = Offset(w * 0.24f, h * 0.46f), size = Size(w * 0.52f, h * 0.34f), cornerRadius = CornerRadius(w * 0.08f, w * 0.08f))
            val tie = Path().apply {
                moveTo(w * 0.50f, h * 0.46f)
                lineTo(w * 0.53f, h * 0.58f)
                lineTo(w * 0.50f, h * 0.68f)
                lineTo(w * 0.47f, h * 0.58f)
                close()
            }
            drawPath(tie, color = Color(0xFF1E3A8A))
        }

        PenguinOutfit.ACADEMIC_POLO -> {
            drawRoundRect(color = Color(0xFF38BDF8), topLeft = Offset(w * 0.23f, h * 0.46f), size = Size(w * 0.54f, h * 0.34f), cornerRadius = CornerRadius(w * 0.08f, w * 0.08f))
            drawLine(color = Color(0xFF0F172A), start = Offset(w * 0.42f, h * 0.46f), end = Offset(w * 0.50f, h * 0.54f), strokeWidth = w * 0.022f)
            drawLine(color = Color(0xFF0F172A), start = Offset(w * 0.58f, h * 0.46f), end = Offset(w * 0.50f, h * 0.54f), strokeWidth = w * 0.022f)
        }

        PenguinOutfit.COZY_STRIPED_SWEATER -> {
            drawRoundRect(color = Color(0xFFF472B6), topLeft = Offset(w * 0.23f, h * 0.46f), size = Size(w * 0.54f, h * 0.35f), cornerRadius = CornerRadius(w * 0.08f, w * 0.08f))
            drawRect(color = Color(0xFFFFFFFF), topLeft = Offset(w * 0.23f, h * 0.52f), size = Size(w * 0.54f, h * 0.04f))
            drawRect(color = Color(0xFFFFFFFF), topLeft = Offset(w * 0.23f, h * 0.62f), size = Size(w * 0.54f, h * 0.04f))
            drawRect(color = Color(0xFFFFFFFF), topLeft = Offset(w * 0.23f, h * 0.72f), size = Size(w * 0.54f, h * 0.04f))
        }

        PenguinOutfit.VARSITY_CARDIGAN -> {
            drawRoundRect(color = Color(0xFF1E3A8A), topLeft = Offset(w * 0.23f, h * 0.46f), size = Size(w * 0.54f, h * 0.35f), cornerRadius = CornerRadius(w * 0.08f, w * 0.08f))
            drawLine(color = Color(0xFFFEF3C7), start = Offset(w * 0.40f, h * 0.46f), end = Offset(w * 0.50f, h * 0.65f), strokeWidth = w * 0.03f)
            drawLine(color = Color(0xFFFEF3C7), start = Offset(w * 0.60f, h * 0.46f), end = Offset(w * 0.50f, h * 0.65f), strokeWidth = w * 0.03f)
        }

        PenguinOutfit.SCHOLAR_HOODIE -> {
            drawRoundRect(color = Color(0xFF2563EB), topLeft = Offset(w * 0.23f, h * 0.46f), size = Size(w * 0.54f, h * 0.35f), cornerRadius = CornerRadius(w * 0.10f, w * 0.10f))
            drawRoundRect(color = Color(0xFF60A5FA), topLeft = Offset(w * 0.36f, h * 0.62f), size = Size(w * 0.28f, h * 0.12f), cornerRadius = CornerRadius(w * 0.04f, w * 0.04f))
        }

        PenguinOutfit.ASTRONAUT_SUIT -> {
            drawRoundRect(color = Color(0xFFF8FAFC), topLeft = Offset(w * 0.22f, h * 0.45f), size = Size(w * 0.56f, h * 0.37f), cornerRadius = CornerRadius(w * 0.12f, w * 0.12f))
            drawCircle(color = Color(0xFF38BDF8), radius = w * 0.06f, center = Offset(w * 0.50f, h * 0.58f))
            drawCircle(color = Color(0xFFFBBF24), radius = w * 0.03f, center = Offset(w * 0.38f, h * 0.52f))
        }

        PenguinOutfit.DETECTIVE_COAT -> {
            drawRoundRect(color = Color(0xFFD97706), topLeft = Offset(w * 0.22f, h * 0.46f), size = Size(w * 0.56f, h * 0.36f), cornerRadius = CornerRadius(w * 0.08f, w * 0.08f))
            drawLine(color = Color(0xFFB45309), start = Offset(w * 0.35f, h * 0.46f), end = Offset(w * 0.42f, h * 0.65f), strokeWidth = w * 0.03f)
            drawLine(color = Color(0xFFB45309), start = Offset(w * 0.65f, h * 0.46f), end = Offset(w * 0.58f, h * 0.65f), strokeWidth = w * 0.03f)
        }

        PenguinOutfit.CHEF_COSTUME -> {
            drawRoundRect(color = Color(0xFFFFFFFF), topLeft = Offset(w * 0.22f, h * 0.46f), size = Size(w * 0.56f, h * 0.36f), cornerRadius = CornerRadius(w * 0.08f, w * 0.08f))
            drawCircle(color = Color(0xFFDC2626), radius = w * 0.06f, center = Offset(w * 0.50f, h * 0.48f))
            drawCircle(color = Color(0xFF0F172A), radius = w * 0.015f, center = Offset(w * 0.44f, h * 0.58f))
            drawCircle(color = Color(0xFF0F172A), radius = w * 0.015f, center = Offset(w * 0.56f, h * 0.58f))
            drawCircle(color = Color(0xFF0F172A), radius = w * 0.015f, center = Offset(w * 0.44f, h * 0.68f))
            drawCircle(color = Color(0xFF0F172A), radius = w * 0.015f, center = Offset(w * 0.56f, h * 0.68f))
        }

        PenguinOutfit.SAMURAI_ARMOR -> {
            drawRoundRect(color = Color(0xFF991B1B), topLeft = Offset(w * 0.22f, h * 0.46f), size = Size(w * 0.56f, h * 0.35f), cornerRadius = CornerRadius(w * 0.06f, w * 0.06f))
            drawRoundRect(color = Color(0xFFF59E0B), topLeft = Offset(w * 0.15f, h * 0.44f), size = Size(w * 0.16f, h * 0.10f), cornerRadius = CornerRadius(w * 0.03f, w * 0.03f))
            drawRoundRect(color = Color(0xFFF59E0B), topLeft = Offset(w * 0.69f, h * 0.44f), size = Size(w * 0.16f, h * 0.10f), cornerRadius = CornerRadius(w * 0.03f, w * 0.03f))
            drawRect(color = Color(0xFFFBBF24), topLeft = Offset(w * 0.22f, h * 0.64f), size = Size(w * 0.56f, h * 0.055f))
        }

        PenguinOutfit.MASTER_HAORI -> {
            drawRoundRect(color = Color(0xFF312E81), topLeft = Offset(w * 0.22f, h * 0.46f), size = Size(w * 0.56f, h * 0.36f), cornerRadius = CornerRadius(w * 0.08f, w * 0.08f))
            drawLine(color = Color(0xFFFBBF24), start = Offset(w * 0.44f, h * 0.46f), end = Offset(w * 0.44f, h * 0.81f), strokeWidth = w * 0.035f)
            drawLine(color = Color(0xFFFBBF24), start = Offset(w * 0.56f, h * 0.46f), end = Offset(w * 0.56f, h * 0.81f), strokeWidth = w * 0.035f)
        }

        // Country Theme Outfits (FASE 4 & FASE 5)
        PenguinOutfit.SAKURA_KIMONO -> {
            drawRoundRect(color = Color(0xFFFBCFE8), topLeft = Offset(w * 0.22f, h * 0.46f), size = Size(w * 0.56f, h * 0.36f), cornerRadius = CornerRadius(w * 0.09f, w * 0.09f))
            drawLine(color = Color(0xFFBE185D), start = Offset(w * 0.36f, h * 0.46f), end = Offset(w * 0.54f, h * 0.62f), strokeWidth = w * 0.026f)
            drawLine(color = Color(0xFFBE185D), start = Offset(w * 0.64f, h * 0.46f), end = Offset(w * 0.46f, h * 0.62f), strokeWidth = w * 0.026f)
            drawRect(color = Color(0xFFBE185D), topLeft = Offset(w * 0.22f, h * 0.62f), size = Size(w * 0.56f, h * 0.075f))
            drawCircle(color = Color(0xFFFDF2F8), radius = w * 0.03f, center = Offset(w * 0.35f, h * 0.56f))
            drawCircle(color = Color(0xFFF472B6), radius = w * 0.025f, center = Offset(w * 0.64f, h * 0.74f))
        }

        PenguinOutfit.EL_SALVADOR_GUAYABERA -> {
            drawRoundRect(color = Color(0xFFFFFFFF), topLeft = Offset(w * 0.23f, h * 0.46f), size = Size(w * 0.54f, h * 0.35f), cornerRadius = CornerRadius(w * 0.08f, w * 0.08f))
            // Vertical cobalt embroidery panels
            drawRect(color = Color(0xFF0369A1), topLeft = Offset(w * 0.34f, h * 0.46f), size = Size(w * 0.055f, h * 0.35f))
            drawRect(color = Color(0xFF0369A1), topLeft = Offset(w * 0.605f, h * 0.46f), size = Size(w * 0.055f, h * 0.35f))
            drawCircle(color = Color(0xFF0284C7), radius = w * 0.015f, center = Offset(w * 0.50f, h * 0.54f))
            drawCircle(color = Color(0xFF0284C7), radius = w * 0.015f, center = Offset(w * 0.50f, h * 0.63f))
            drawCircle(color = Color(0xFF0284C7), radius = w * 0.015f, center = Offset(w * 0.50f, h * 0.72f))
        }

        PenguinOutfit.MEXICO_CHARRO_PONCHO -> {
            val poncho = Path().apply {
                moveTo(w * 0.26f, h * 0.46f)
                lineTo(w * 0.74f, h * 0.46f)
                lineTo(w * 0.84f, h * 0.80f)
                lineTo(w * 0.50f, h * 0.86f)
                lineTo(w * 0.16f, h * 0.80f)
                close()
            }
            drawPath(poncho, color = Color(0xFF047857))
            drawRect(color = Color(0xFFFFFFFF), topLeft = Offset(w * 0.28f, h * 0.56f), size = Size(w * 0.44f, h * 0.07f))
            drawRect(color = Color(0xFFDC2626), topLeft = Offset(w * 0.23f, h * 0.63f), size = Size(w * 0.54f, h * 0.07f))
            drawLine(color = Color(0xFFFBBF24), start = Offset(w * 0.24f, h * 0.74f), end = Offset(w * 0.76f, h * 0.74f), strokeWidth = w * 0.022f)
        }

        PenguinOutfit.KOREA_HANBOK -> {
            drawRoundRect(color = Color(0xFF1D4ED8), topLeft = Offset(w * 0.22f, h * 0.46f), size = Size(w * 0.56f, h * 0.36f), cornerRadius = CornerRadius(w * 0.10f, w * 0.10f))
            // Cream collar (Dongjeong)
            drawLine(color = Color(0xFFFEF3C7), start = Offset(w * 0.37f, h * 0.46f), end = Offset(w * 0.50f, h * 0.57f), strokeWidth = w * 0.032f, cap = StrokeCap.Round)
            drawLine(color = Color(0xFFFEF3C7), start = Offset(w * 0.63f, h * 0.46f), end = Offset(w * 0.50f, h * 0.57f), strokeWidth = w * 0.032f, cap = StrokeCap.Round)
            // Crimson Otgoreum tie ribbon
            drawLine(color = Color(0xFFDC2626), start = Offset(w * 0.56f, h * 0.56f), end = Offset(w * 0.66f, h * 0.74f), strokeWidth = w * 0.038f, cap = StrokeCap.Round)
            drawLine(color = Color(0xFFDC2626), start = Offset(w * 0.56f, h * 0.56f), end = Offset(w * 0.46f, h * 0.68f), strokeWidth = w * 0.032f, cap = StrokeCap.Round)
        }

        PenguinOutfit.CHINA_TANG_SUIT -> {
            drawRoundRect(color = Color(0xFFB91C1C), topLeft = Offset(w * 0.22f, h * 0.46f), size = Size(w * 0.56f, h * 0.36f), cornerRadius = CornerRadius(w * 0.08f, w * 0.08f))
            // Golden mandarin collar & frog clasps
            drawRect(color = Color(0xFFFBBF24), topLeft = Offset(w * 0.38f, h * 0.45f), size = Size(w * 0.24f, h * 0.045f))
            drawLine(color = Color(0xFFFBBF24), start = Offset(w * 0.50f, h * 0.49f), end = Offset(w * 0.50f, h * 0.80f), strokeWidth = w * 0.018f)
            listOf(0.55f, 0.63f, 0.71f).forEach { yFrac ->
                drawLine(color = Color(0xFFFBBF24), start = Offset(w * 0.44f, h * yFrac), end = Offset(w * 0.56f, h * yFrac), strokeWidth = w * 0.02f, cap = StrokeCap.Round)
            }
        }
    }
}

private fun DrawScope.drawPenguinScarf(scarf: PenguinScarf, w: Float, h: Float) {
    if (scarf == PenguinScarf.NONE) return
    val (mainColor, tailColor, stripeColor) = when (scarf) {
        PenguinScarf.NONE -> return
        PenguinScarf.RED_DOJO_SCARF -> Triple(Color(0xFFEF4444), Color(0xFFB91C1C), Color(0xFFDC2626))
        PenguinScarf.SKY_WINTER_SCARF -> Triple(Color(0xFF38BDF8), Color(0xFF0284C7), Color(0xFFFFFFFF))
        PenguinScarf.SAKURA_SCARF -> Triple(Color(0xFFF9A8D4), Color(0xFFDB2777), Color(0xFFFDF2F8))
        PenguinScarf.GOLD_HONOR_SCARF -> Triple(Color(0xFFFBBF24), Color(0xFFD97706), Color(0xFFFEF3C7))
    }
    drawLine(
        color = tailColor,
        start = Offset(w * 0.64f, h * 0.46f),
        end = Offset(w * 0.86f, h * 0.53f),
        strokeWidth = w * 0.06f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = stripeColor,
        start = Offset(w * 0.36f, h * 0.46f),
        end = Offset(w * 0.16f, h * 0.54f),
        strokeWidth = w * 0.055f,
        cap = StrokeCap.Round
    )
    drawRoundRect(
        color = mainColor,
        topLeft = Offset(w * 0.28f, h * 0.41f),
        size = Size(w * 0.44f, h * 0.085f),
        cornerRadius = CornerRadius(w * 0.04f, w * 0.04f)
    )
}

private fun DrawScope.drawPenguinAccessory(accessory: PenguinAccessory, w: Float, h: Float) {
    when (accessory) {
        PenguinAccessory.NONE,
        PenguinAccessory.RED_SCARF,
        PenguinAccessory.WOODEN_KATANA,
        PenguinAccessory.CALLIGRAPHY_BRUSH -> Unit

        PenguinAccessory.HEADBAND -> {
            drawRoundRect(color = Color(0xFFEF4444), topLeft = Offset(w * 0.27f, h * 0.17f), size = Size(w * 0.46f, h * 0.055f), cornerRadius = CornerRadius(w * 0.02f, w * 0.02f))
            drawLine(color = Color(0xFFEF4444), start = Offset(w * 0.72f, h * 0.19f), end = Offset(w * 0.84f, h * 0.24f), strokeWidth = w * 0.035f, cap = StrokeCap.Round)
        }

        PenguinAccessory.ROUND_GLASSES -> {
            drawCircle(color = Color(0xFF38BDF8), radius = w * 0.072f, center = Offset(w * 0.41f, h * 0.28f), style = Stroke(width = w * 0.024f))
            drawCircle(color = Color(0xFF38BDF8), radius = w * 0.072f, center = Offset(w * 0.59f, h * 0.28f), style = Stroke(width = w * 0.024f))
            drawLine(color = Color(0xFF38BDF8), start = Offset(w * 0.482f, h * 0.28f), end = Offset(w * 0.518f, h * 0.28f), strokeWidth = w * 0.024f)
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
            drawPath(kasa, color = Color(0xFFFDE68A).copy(alpha = 0.55f), style = Stroke(width = w * 0.018f))
            drawLine(color = Color(0xFF92400E), start = Offset(w * 0.33f, h * 0.145f), end = Offset(w * 0.67f, h * 0.145f), strokeWidth = w * 0.018f)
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
            drawCircle(color = Color(0xFFEF4444), radius = w * 0.018f, center = Offset(w * 0.50f, h * 0.095f))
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

private fun DrawScope.drawPenguinHat(hat: PenguinHat, w: Float, h: Float) {
    when (hat) {
        PenguinHat.NONE -> Unit

        PenguinHat.KNIT_BEANIE -> {
            drawArc(
                color = Color(0xFF38BDF8),
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = true,
                topLeft = Offset(w * 0.26f, h * 0.06f),
                size = Size(w * 0.48f, h * 0.24f)
            )
            drawRoundRect(
                color = Color(0xFF0284C7),
                topLeft = Offset(w * 0.25f, h * 0.145f),
                size = Size(w * 0.50f, h * 0.06f),
                cornerRadius = CornerRadius(w * 0.025f, w * 0.025f)
            )
        }

        PenguinHat.POMPOM_WINTER -> {
            drawArc(
                color = Color(0xFFFB7185),
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = true,
                topLeft = Offset(w * 0.26f, h * 0.07f),
                size = Size(w * 0.48f, h * 0.23f)
            )
            drawRoundRect(
                color = Color(0xFFFDF2F8),
                topLeft = Offset(w * 0.25f, h * 0.15f),
                size = Size(w * 0.50f, h * 0.055f),
                cornerRadius = CornerRadius(w * 0.025f, w * 0.025f)
            )
            drawCircle(color = Color.White, radius = w * 0.052f, center = Offset(w * 0.50f, h * 0.065f))
        }

        PenguinHat.SLEEP_CAP -> {
            val cap = Path().apply {
                moveTo(w * 0.28f, h * 0.18f)
                quadraticTo(w * 0.52f, h * 0.01f, w * 0.78f, h * 0.16f)
                lineTo(w * 0.68f, h * 0.20f)
                close()
            }
            drawPath(cap, color = Color(0xFFA78BFA))
            drawCircle(color = Color(0xFFFEF3C7), radius = w * 0.036f, center = Offset(w * 0.78f, h * 0.16f))
            drawCircle(color = Color(0xFFFBBF24), radius = w * 0.022f, center = Offset(w * 0.50f, h * 0.12f))
        }

        PenguinHat.STUDY_BERET -> {
            rotate(degrees = -10f, pivot = Offset(w * 0.50f, h * 0.14f)) {
                drawOval(
                    color = Color(0xFF881337),
                    topLeft = Offset(w * 0.24f, h * 0.065f),
                    size = Size(w * 0.52f, h * 0.14f)
                )
            }
            drawLine(
                color = Color(0xFF881337),
                start = Offset(w * 0.50f, h * 0.07f),
                end = Offset(w * 0.52f, h * 0.035f),
                strokeWidth = w * 0.022f,
                cap = StrokeCap.Round
            )
        }

        PenguinHat.GRADUATION_CAP -> {
            val board = Path().apply {
                moveTo(w * 0.50f, h * 0.02f)
                lineTo(w * 0.78f, h * 0.105f)
                lineTo(w * 0.50f, h * 0.18f)
                lineTo(w * 0.22f, h * 0.105f)
                close()
            }
            drawPath(board, color = Color(0xFF0F172A))
            drawRect(color = Color(0xFF1E293B), topLeft = Offset(w * 0.34f, h * 0.135f), size = Size(w * 0.32f, h * 0.05f))
            drawLine(color = Color(0xFFFBBF24), start = Offset(w * 0.50f, h * 0.105f), end = Offset(w * 0.74f, h * 0.18f), strokeWidth = w * 0.018f)
            drawLine(color = Color(0xFFFBBF24), start = Offset(w * 0.74f, h * 0.18f), end = Offset(w * 0.74f, h * 0.26f), strokeWidth = w * 0.024f, cap = StrokeCap.Round)
        }
    }
}

private fun DrawScope.drawSleepZzz(w: Float, h: Float, color: Color) {
    val sw = w * 0.016f
    // Upper Z
    drawLine(color, Offset(w * 0.72f, h * 0.12f), Offset(w * 0.80f, h * 0.12f), strokeWidth = sw, cap = StrokeCap.Round)
    drawLine(color, Offset(w * 0.80f, h * 0.12f), Offset(w * 0.72f, h * 0.19f), strokeWidth = sw, cap = StrokeCap.Round)
    drawLine(color, Offset(w * 0.72f, h * 0.19f), Offset(w * 0.80f, h * 0.19f), strokeWidth = sw, cap = StrokeCap.Round)
    // Lower z
    drawLine(color, Offset(w * 0.82f, h * 0.21f), Offset(w * 0.88f, h * 0.21f), strokeWidth = sw * 0.85f, cap = StrokeCap.Round)
    drawLine(color, Offset(w * 0.88f, h * 0.21f), Offset(w * 0.82f, h * 0.26f), strokeWidth = sw * 0.85f, cap = StrokeCap.Round)
    drawLine(color, Offset(w * 0.82f, h * 0.26f), Offset(w * 0.88f, h * 0.26f), strokeWidth = sw * 0.85f, cap = StrokeCap.Round)
}

private fun DrawScope.drawMiniHeart(cx: Float, cy: Float, radius: Float, color: Color) {
    val r = radius * 0.46f
    drawCircle(color = color, radius = r, center = Offset(cx - r * 0.85f, cy - r * 0.25f))
    drawCircle(color = color, radius = r, center = Offset(cx + r * 0.85f, cy - r * 0.25f))
    val bottom = Path().apply {
        moveTo(cx - r * 1.72f, cy + r * 0.05f)
        lineTo(cx + r * 1.72f, cy + r * 0.05f)
        lineTo(cx, cy + r * 2.1f)
        close()
    }
    drawPath(bottom, color = color)
}

private fun DrawScope.drawCelebrationConfetti(w: Float, h: Float, t: Float, alpha: Float) {
    val colors = listOf(
        Color(0xFFFBBF24),
        Color(0xFF34D399),
        Color(0xFFF472B6),
        Color(0xFF38BDF8),
        Color(0xFFFB7185),
        Color(0xFFA78BFA)
    )
    val startPositions = listOf(
        Offset(w * 0.20f, h * 0.30f) to Offset(-w * 0.10f, -h * 0.18f),
        Offset(w * 0.80f, h * 0.28f) to Offset(w * 0.11f, -h * 0.16f),
        Offset(w * 0.16f, h * 0.62f) to Offset(-w * 0.08f, -h * 0.10f),
        Offset(w * 0.84f, h * 0.60f) to Offset(w * 0.08f, -h * 0.09f),
        Offset(w * 0.34f, h * 0.18f) to Offset(-w * 0.07f, -h * 0.14f),
        Offset(w * 0.68f, h * 0.18f) to Offset(w * 0.07f, -h * 0.14f)
    )
    val gravity = h * 0.36f * t * t
    startPositions.forEachIndexed { idx, (origin, vel) ->
        val cx = origin.x + vel.x * t
        val cy = origin.y + vel.y * t + gravity
        rotate(degrees = (if (idx % 2 == 0) 1f else -1f) * t * 240f, pivot = Offset(cx, cy)) {
            drawRoundRect(
                color = colors[idx % colors.size].copy(alpha = alpha),
                topLeft = Offset(cx - w * 0.024f, cy - h * 0.015f),
                size = Size(w * 0.048f, h * 0.028f),
                cornerRadius = CornerRadius(w * 0.008f, w * 0.008f)
            )
        }
    }
}

private fun DrawScope.drawJumpingRewardFish(w: Float, h: Float, t: Float, alpha: Float) {
    val fx = w * (0.76f + 0.08f * t)
    val fy = h * (0.36f - 0.18f * kotlin.math.sin(t * Math.PI).toFloat())
    val fishSize = w * 0.095f
    rotate(degrees = -18f + t * 36f, pivot = Offset(fx, fy)) {
        drawOval(
            color = Color(0xFFFB923C).copy(alpha = alpha),
            topLeft = Offset(fx - fishSize * 0.6f, fy - fishSize * 0.34f),
            size = Size(fishSize * 1.1f, fishSize * 0.68f)
        )
        val tail = Path().apply {
            moveTo(fx + fishSize * 0.42f, fy)
            lineTo(fx + fishSize * 0.85f, fy - fishSize * 0.34f)
            lineTo(fx + fishSize * 0.85f, fy + fishSize * 0.34f)
            close()
        }
        drawPath(tail, color = Color(0xFFF97316).copy(alpha = alpha))
        drawCircle(
            color = Color(0xFF0F172A).copy(alpha = alpha),
            radius = fishSize * 0.10f,
            center = Offset(fx - fishSize * 0.28f, fy - fishSize * 0.06f)
        )
    }
}

/**
 * Compañero animado Pingüinito durante las sesiones (concentrado en examen/clase,
 * celebración con confeti/pescado en acierto, gesto triste/ánimo en fallo y caricias).
 */
@Composable
fun PenguinCompanionReactionBanner(
    visible: Boolean,
    overrideMood: PenguinReactionMood? = null,
    defaultMessage: String? = null,
    modifier: Modifier = Modifier
) {
    val mascot = LocalPenguinMascotState.current
    val actions = LocalPenguinMascotActions.current
    val effectiveMood = overrideMood ?: mascot.reactionMood
    val displayMessage = if (overrideMood != null && mascot.reactionMessage.isNullOrBlank()) {
        defaultMessage
    } else if (overrideMood == PenguinReactionMood.FOCUSED) {
        defaultMessage ?: mascot.reactionMessage
    } else {
        mascot.reactionMessage?.takeIf { it.isNotBlank() } ?: defaultMessage
    }

    AnimatedVisibility(
        visible = visible && !displayMessage.isNullOrBlank(),
        enter = fadeIn(tween(220)) + scaleIn(initialScale = 0.94f),
        exit = fadeOut(tween(180)),
        modifier = modifier
    ) {
        val semantics = LocalSenseiSemanticColors.current
        val borderColor = when (effectiveMood) {
            PenguinReactionMood.CELEBRATING, PenguinReactionMood.FED -> semantics.success
            PenguinReactionMood.HAPPY_PETTED, PenguinReactionMood.TAPPED -> semantics.sakuraAccent
            PenguinReactionMood.ENCOURAGING -> semantics.gold
            PenguinReactionMood.FOCUSED -> MaterialTheme.colorScheme.primary
            PenguinReactionMood.STUDY_REMINDER,
            PenguinReactionMood.SAD_GENTLE,
            PenguinReactionMood.CRYING -> MaterialTheme.colorScheme.tertiary
            PenguinReactionMood.TALKING -> MaterialTheme.colorScheme.primary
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
                    hat = mascot.equippedHat,
                    scarf = mascot.equippedScarf,
                    happinessLevel = mascot.happinessLevel,
                    hungerLevel = mascot.hungerLevel,
                    mood = effectiveMood,
                    reactionNonce = mascot.reactionNonce,
                    animationsEnabled = mascot.animationsEnabled,
                    size = 56.dp,
                    onTap = actions.onTapPenguin,
                    onPet = actions.onPetPenguin,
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

private sealed interface PendingWardrobePurchase {
    val title: String
    val description: String
    val costFish: Int

    data class Hat(val item: PenguinHat) : PendingWardrobePurchase {
        override val title: String get() = item.title
        override val description: String get() = item.description
        override val costFish: Int get() = item.costFish
    }

    data class Scarf(val item: PenguinScarf) : PendingWardrobePurchase {
        override val title: String get() = item.title
        override val description: String get() = item.description
        override val costFish: Int get() = item.costFish
    }

    data class Outfit(val item: PenguinOutfit) : PendingWardrobePurchase {
        override val title: String get() = item.title
        override val description: String get() = item.description
        override val costFish: Int get() = item.costFish
    }

    data class Accessory(val item: PenguinAccessory) : PendingWardrobePurchase {
        override val title: String get() = item.title
        override val description: String get() = item.description
        override val costFish: Int get() = item.costFish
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
    var previewHat by remember(mascot.equippedHat) { mutableStateOf(mascot.equippedHat) }
    var previewScarf by remember(mascot.equippedScarf) { mutableStateOf(mascot.equippedScarf) }
    var previewTapNonce by remember { mutableLongStateOf(0L) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var pendingPurchase by remember { mutableStateOf<PendingWardrobePurchase?>(null) }
    var purchaseWarningMessage by remember { mutableStateOf<String?>(null) }

    val isPreviewingDifferent =
        previewOutfit != mascot.equippedOutfit ||
            previewAccessory != mascot.equippedAccessory ||
            previewHat != mascot.equippedHat ||
            previewScarf != mascot.equippedScarf

    pendingPurchase?.let { pending ->
        val hasEnoughFish = mascot.fishCount >= pending.costFish
        val previewDialogOutfit = (pending as? PendingWardrobePurchase.Outfit)?.item ?: previewOutfit
        val previewDialogAccessory = (pending as? PendingWardrobePurchase.Accessory)?.item ?: previewAccessory
        val previewDialogHat = (pending as? PendingWardrobePurchase.Hat)?.item ?: previewHat
        val previewDialogScarf = (pending as? PendingWardrobePurchase.Scarf)?.item ?: previewScarf

        AlertDialog(
            onDismissRequest = {
                pendingPurchase = null
                purchaseWarningMessage = null
            },
            title = { Text(pending.title) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PenguinMascotCanvas(
                        outfit = previewDialogOutfit,
                        accessory = previewDialogAccessory,
                        hat = previewDialogHat,
                        scarf = previewDialogScarf,
                        happinessLevel = mascot.happinessLevel,
                        hungerLevel = mascot.hungerLevel,
                        mood = PenguinReactionMood.TAPPED,
                        reactionNonce = mascot.reactionNonce + previewTapNonce,
                        size = 112.dp,
                        modifier = Modifier.testTag("wardrobe_confirm_preview_canvas")
                    )
                    Text(
                        text = pending.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Precio: ${pending.costFish} pescados 🐟",
                                style = MaterialTheme.typography.titleSmall,
                                color = semantics.gold
                            )
                            Text(
                                text = "Tus pescados actuales: ${mascot.fishCount} 🐟",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                    val warningToShow = purchaseWarningMessage ?: if (!hasEnoughFish) {
                        "No te alcanzan los pescados. Te faltan ${pending.costFish - mascot.fishCount} 🐟; completa una lección para ganar más."
                    } else null
                    if (warningToShow != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth().testTag("insufficient_fish_notice")
                        ) {
                            Text(
                                text = warningToShow,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            if (hasEnoughFish) {
                                when (pending) {
                                    is PendingWardrobePurchase.Hat -> {
                                        previewHat = pending.item
                                        actions.onSelectHat(pending.item)
                                    }
                                    is PendingWardrobePurchase.Scarf -> {
                                        previewScarf = pending.item
                                        actions.onSelectScarf(pending.item)
                                    }
                                    is PendingWardrobePurchase.Outfit -> {
                                        previewOutfit = pending.item
                                        actions.onSelectOutfit(pending.item)
                                    }
                                    is PendingWardrobePurchase.Accessory -> {
                                        previewAccessory = pending.item
                                        actions.onSelectAccessory(pending.item)
                                    }
                                }
                                pendingPurchase = null
                                purchaseWarningMessage = null
                            } else {
                                purchaseWarningMessage =
                                    "No alcanzan tus pescados (tienes ${mascot.fishCount} 🐟 y cuesta ${pending.costFish} 🐟). No se realizó ninguna compra."
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("confirm_buy_item_button")
                    ) {
                        Text("Sí, comprar")
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                when (pending) {
                                    is PendingWardrobePurchase.Hat -> previewHat = pending.item
                                    is PendingWardrobePurchase.Scarf -> previewScarf = pending.item
                                    is PendingWardrobePurchase.Outfit -> previewOutfit = pending.item
                                    is PendingWardrobePurchase.Accessory -> previewAccessory = pending.item
                                }
                                previewTapNonce++
                                pendingPurchase = null
                                purchaseWarningMessage = null
                            },
                            modifier = Modifier.weight(1f).testTag("preview_only_item_button")
                        ) {
                            Text("Solo verla", maxLines = 1)
                        }
                        TextButton(
                            onClick = {
                                pendingPurchase = null
                                purchaseWarningMessage = null
                            },
                            modifier = Modifier.weight(1f).testTag("cancel_buy_item_button")
                        ) {
                            Text("No", maxLines = 1)
                        }
                    }
                }
            }
        )
    }

    if (showRenameDialog) {
        var nameInput by remember(mascot.petName) { mutableStateOf(mascot.petName) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Nombre de tu mascota") },
            text = {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("Ej: Pingüinito, Mochi, Kumo") },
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
                            "Mascota del estudio • Sonidos ${if (mascot.soundEnabled) "activos" else "silenciados"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(
                        onClick = actions.onToggleSoundMute,
                        modifier = Modifier.size(36.dp).testTag("wardrobe_mute_sound_button")
                    ) {
                        Icon(
                            imageVector = if (mascot.soundEnabled) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                            contentDescription = if (mascot.soundEnabled) "Silenciar sonidos" else "Activar sonidos",
                            tint = if (mascot.soundEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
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
                                    text = "Vista previa: ${previewOutfit.title}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = semantics.gold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            TextButton(onClick = {
                                previewOutfit = mascot.equippedOutfit
                                previewAccessory = mascot.equippedAccessory
                                previewHat = mascot.equippedHat
                                previewScarf = mascot.equippedScarf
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
                                hat = previewHat,
                                scarf = previewScarf,
                                happinessLevel = mascot.happinessLevel,
                                hungerLevel = mascot.hungerLevel,
                                mood = if (previewTapNonce > 0L) PenguinReactionMood.TAPPED else mascot.reactionMood,
                                reactionNonce = mascot.reactionNonce + previewTapNonce,
                                animationsEnabled = mascot.animationsEnabled,
                                size = 104.dp,
                                onTap = {
                                    previewTapNonce++
                                    actions.onTapPenguin()
                                },
                                onPet = {
                                    actions.onPetPenguin()
                                },
                                modifier = Modifier.testTag("wardrobe_penguin_preview")
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(mascot.moodLabel, style = MaterialTheme.typography.titleMedium)
                            Text("Ropa: ${previewOutfit.title}", style = MaterialTheme.typography.bodySmall)
                            Text("Gorro: ${previewHat.title} • Bufanda: ${previewScarf.title}", style = MaterialTheme.typography.bodySmall)
                            Text("Accesorio: ${previewAccessory.title}", style = MaterialTheme.typography.bodySmall)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Icon(Icons.Default.LocalFireDepartment, contentDescription = null, tint = semantics.gold, modifier = Modifier.size(14.dp))
                                    Text("Racha ${mascot.studyStreakDays}d", style = MaterialTheme.typography.labelSmall, color = semantics.gold)
                                }
                                Text(
                                    "Mejor: ${mascot.bestStreakDays}d • Cuidados: ${mascot.careInteractionsCount}",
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
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = actions.onCareForPenguin,
                            modifier = Modifier.weight(1f).testTag("care_penguin_button")
                        ) {
                            Icon(Icons.Default.Favorite, contentDescription = null, tint = Color(0xFFF43F5E), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Mimar (+10)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = {
                                previewOutfit = PenguinOutfit.NATURAL
                                previewAccessory = PenguinAccessory.NONE
                                previewHat = PenguinHat.NONE
                                previewScarf = PenguinScarf.NONE
                                actions.onResetAppearance()
                            },
                            modifier = Modifier.weight(1f).testTag("reset_penguin_appearance_button")
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Original", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Animaciones de ${mascot.petName}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Switch(
                            checked = mascot.animationsEnabled,
                            onCheckedChange = actions.onToggleAnimations,
                            modifier = Modifier.testTag("wardrobe_animations_switch")
                        )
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
                        "Recompensas por lección (nota de 1 a 10): Nota de 7 a 10 = +5 pescados; Nota de 1 a 6 = +1 pescado (más +1 por acierto nuevo). Lo que desbloqueas se guarda para siempre.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            Text("Gorros y Sombreros", style = MaterialTheme.typography.titleLarge)
            PenguinHat.entries.forEach { hat ->
                val unlocked = hat.id in mascot.unlockedHats || hat.costFish == 0
                val equipped = mascot.equippedHat == hat
                val isPreviewing = previewHat == hat && isPreviewingDifferent
                WardrobeItemCard(
                    title = hat.title,
                    description = hat.description,
                    costFish = hat.costFish,
                    unlocked = unlocked,
                    equipped = equipped,
                    isPreviewing = isPreviewing,
                    canAfford = mascot.fishCount >= hat.costFish,
                    onPreview = {
                        previewHat = hat
                        previewTapNonce++
                    },
                    onClick = {
                        if (unlocked) {
                            previewHat = hat
                            actions.onSelectHat(hat)
                        } else {
                            purchaseWarningMessage = null
                            pendingPurchase = PendingWardrobePurchase.Hat(hat)
                        }
                    },
                    testTag = "hat_card_${hat.id}"
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            Text("Bufandas", style = MaterialTheme.typography.titleLarge)
            PenguinScarf.entries.forEach { scarf ->
                val unlocked = scarf.id in mascot.unlockedScarves || scarf.costFish == 0
                val equipped = mascot.equippedScarf == scarf
                val isPreviewing = previewScarf == scarf && isPreviewingDifferent
                WardrobeItemCard(
                    title = scarf.title,
                    description = scarf.description,
                    costFish = scarf.costFish,
                    unlocked = unlocked,
                    equipped = equipped,
                    isPreviewing = isPreviewing,
                    canAfford = mascot.fishCount >= scarf.costFish,
                    onPreview = {
                        previewScarf = scarf
                        previewTapNonce++
                    },
                    onClick = {
                        if (unlocked) {
                            previewScarf = scarf
                            actions.onSelectScarf(scarf)
                        } else {
                            purchaseWarningMessage = null
                            pendingPurchase = PendingWardrobePurchase.Scarf(scarf)
                        }
                    },
                    testTag = "scarf_card_${scarf.id}"
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            Text("Atuendos y Trajes por País", style = MaterialTheme.typography.titleLarge)
            PenguinOutfit.entries.forEach { outfit ->
                val unlocked = outfit.id in mascot.unlockedOutfits || outfit.costFish == 0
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
                        if (unlocked) {
                            previewOutfit = outfit
                            actions.onSelectOutfit(outfit)
                        } else {
                            purchaseWarningMessage = null
                            pendingPurchase = PendingWardrobePurchase.Outfit(outfit)
                        }
                    },
                    testTag = "outfit_card_${outfit.id}"
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            Text("Accesorios Especiales", style = MaterialTheme.typography.titleLarge)
            PenguinAccessory.entries.forEach { accessory ->
                val unlocked = accessory.id in mascot.unlockedAccessories || accessory.costFish == 0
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
                        if (unlocked) {
                            previewAccessory = accessory
                            actions.onSelectAccessory(accessory)
                        } else {
                            purchaseWarningMessage = null
                            pendingPurchase = PendingWardrobePurchase.Accessory(accessory)
                        }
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

private const val PENGUIN_IDLE_SLEEP_TIMEOUT_MS = 120_000L
private const val PENGUIN_STAND_UP_INTERVAL_MS = 14_000L
private const val PENGUIN_STAND_UP_DURATION_MS = 3_600L

private enum class PenguinSpritePose(
    @DrawableRes val drawableRes: Int,
    val description: String,
    val autoResetMs: Long? = null
) {
    SENTADO(R.drawable.pinguino_sentado, "Pingüinito sentado en reposo"),
    DE_PIE(R.drawable.pinguino_de_pie, "Pingüinito de pie"),
    HABLANDO(R.drawable.pinguino_hablando, "Pingüinito hablando"),
    RIENDO(R.drawable.pinguino_riendo, "Pingüinito riendo", autoResetMs = 2_600L),
    ACARICIADO(R.drawable.pinguino_acariciado, "Pingüinito acariciado", autoResetMs = 3_000L),
    COMIENDO(R.drawable.pinguino_comiendo, "Pingüinito comiendo", autoResetMs = 3_500L),
    TRISTE(R.drawable.pinguino_triste, "Pingüinito triste", autoResetMs = 3_500L),
    LLORANDO(R.drawable.pinguino_llorando, "Pingüinito llorando", autoResetMs = 4_000L),
    CELEBRANDO(R.drawable.pinguino_celebrando, "Pingüinito celebrando", autoResetMs = 3_800L),
    DURMIENDO(R.drawable.pinguino_durmiendo, "Pingüinito durmiendo")
}

private fun moodToSpritePose(mood: PenguinReactionMood): PenguinSpritePose? = when (mood) {
    PenguinReactionMood.CELEBRATING,
    PenguinReactionMood.DANCING,
    PenguinReactionMood.CLAPPING,
    PenguinReactionMood.JUMPING -> PenguinSpritePose.CELEBRANDO
    PenguinReactionMood.CRYING -> PenguinSpritePose.LLORANDO
    PenguinReactionMood.SAD_GENTLE -> PenguinSpritePose.TRISTE
    PenguinReactionMood.FED -> PenguinSpritePose.COMIENDO
    PenguinReactionMood.HAPPY_PETTED -> PenguinSpritePose.ACARICIADO
    PenguinReactionMood.TAPPED,
    PenguinReactionMood.GREETING,
    PenguinReactionMood.WAKING_UP -> PenguinSpritePose.RIENDO
    PenguinReactionMood.TALKING -> PenguinSpritePose.HABLANDO
    PenguinReactionMood.SLEEPING -> PenguinSpritePose.DURMIENDO
    PenguinReactionMood.IDLE,
    PenguinReactionMood.FOCUSED,
    PenguinReactionMood.ENCOURAGING,
    PenguinReactionMood.STUDY_REMINDER,
    PenguinReactionMood.YAWNING,
    PenguinReactionMood.WALKING,
    PenguinReactionMood.LOOKING_AT_USER -> null
}

@Composable
private fun PenguinSpriteMascotView(
    mood: PenguinReactionMood,
    reactionNonce: Long,
    animationsEnabled: Boolean,
    size: Dp,
    onTap: (() -> Unit)?,
    onPet: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val ttsService = remember(context) { GeminiTtsService.getInstance(context) }
    val ttsUiState by ttsService.uiState.collectAsState()
    val globalMascotState = LocalPenguinMascotState.current
    val isAudioPlaying = ttsUiState.isPlaying || globalMascotState.isAudioSpeaking
    val scope = rememberCoroutineScope()

    var lastInteractionMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var localIdleSleeping by remember { mutableStateOf(false) }
    var localWokeFromSleep by remember { mutableStateOf(false) }
    var standingIdle by remember { mutableStateOf(false) }
    var localOverridePose by remember { mutableStateOf<PenguinSpritePose?>(null) }
    var localOverrideNonce by remember { mutableLongStateOf(0L) }
    var isDragging by remember { mutableStateOf(false) }
    var dragPetSent by remember { mutableStateOf(false) }

    val dragOffsetX = remember { Animatable(0f) }
    val dragOffsetY = remember { Animatable(0f) }
    val actionBounceY = remember { Animatable(0f) }
    val actionScaleX = remember { Animatable(1f) }
    val actionScaleY = remember { Animatable(1f) }

    // Clear wake override when upstream mood stops requesting SLEEPING
    LaunchedEffect(mood) {
        if (mood != PenguinReactionMood.SLEEPING) {
            localWokeFromSleep = false
        }
    }

    // Trigger transient sprite reactions from ViewModel/screen moods, then return to rest
    LaunchedEffect(mood, reactionNonce) {
        val mapped = moodToSpritePose(mood) ?: return@LaunchedEffect
        if (mapped == PenguinSpritePose.DURMIENDO || mapped == PenguinSpritePose.HABLANDO) return@LaunchedEffect
        if (reactionNonce == 0L && mood == PenguinReactionMood.IDLE) return@LaunchedEffect
        lastInteractionMs = System.currentTimeMillis()
        localIdleSleeping = false
        standingIdle = false
        localOverridePose = mapped
        localOverrideNonce++
    }

    // Auto-return to resting pose (pinguino_sentado) after each transient action completes
    LaunchedEffect(localOverridePose, localOverrideNonce, isDragging) {
        val currentPose = localOverridePose ?: return@LaunchedEffect
        val resetMs = currentPose.autoResetMs ?: return@LaunchedEffect
        if (isDragging) return@LaunchedEffect
        delay(resetMs)
        if (localOverridePose == currentPose && !isDragging) {
            localOverridePose = null
        }
    }

    // Fall asleep after 2 minutes (120_000 ms) without touch/interaction while no audio plays
    LaunchedEffect(lastInteractionMs, isAudioPlaying, localOverridePose) {
        if (isAudioPlaying) {
            localIdleSleeping = false
            return@LaunchedEffect
        }
        val elapsed = (System.currentTimeMillis() - lastInteractionMs).coerceAtLeast(0L)
        val remaining = PENGUIN_IDLE_SLEEP_TIMEOUT_MS - elapsed
        if (remaining > 0L) {
            delay(remaining)
        }
        if (!isAudioPlaying && localOverridePose == null && !isDragging) {
            localIdleSleeping = true
            standingIdle = false
        }
    }

    val activePose = when {
        localOverridePose != null -> localOverridePose!!
        isAudioPlaying || mood == PenguinReactionMood.TALKING -> PenguinSpritePose.HABLANDO
        (localIdleSleeping || mood == PenguinReactionMood.SLEEPING) && !localWokeFromSleep -> PenguinSpritePose.DURMIENDO
        standingIdle -> PenguinSpritePose.DE_PIE
        else -> PenguinSpritePose.SENTADO
    }

    // Stand up occasionally while resting (disabled when reducing animations)
    LaunchedEffect(animationsEnabled, activePose) {
        if (!animationsEnabled) {
            standingIdle = false
            return@LaunchedEffect
        }
        if (activePose != PenguinSpritePose.SENTADO && activePose != PenguinSpritePose.DE_PIE) {
            standingIdle = false
            return@LaunchedEffect
        }
        if (activePose == PenguinSpritePose.SENTADO) {
            delay(PENGUIN_STAND_UP_INTERVAL_MS)
            standingIdle = true
        } else {
            delay(PENGUIN_STAND_UP_DURATION_MS)
            standingIdle = false
        }
    }

    // One-shot spring bounce / jump when tapping, celebrating, or entering an action
    LaunchedEffect(activePose, localOverrideNonce, animationsEnabled) {
        if (!animationsEnabled) {
            actionBounceY.snapTo(0f)
            actionScaleX.snapTo(1f)
            actionScaleY.snapTo(1f)
            return@LaunchedEffect
        }
        when (activePose) {
            PenguinSpritePose.RIENDO -> {
                launch {
                    actionBounceY.animateTo(
                        -0.18f,
                        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
                    )
                    actionBounceY.animateTo(
                        0f,
                        spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessLow)
                    )
                }
                launch {
                    actionScaleX.animateTo(1.08f, tween(110))
                    actionScaleX.animateTo(0.96f, tween(100))
                    actionScaleX.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
                }
                launch {
                    actionScaleY.animateTo(0.92f, tween(90))
                    actionScaleY.animateTo(1.10f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
                    actionScaleY.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
                }
            }
            PenguinSpritePose.CELEBRANDO -> {
                launch {
                    repeat(2) {
                        actionBounceY.animateTo(
                            -0.24f,
                            spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
                        )
                        actionBounceY.animateTo(
                            0f,
                            spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow)
                        )
                    }
                }
                launch {
                    actionScaleX.animateTo(1.06f, tween(140))
                    actionScaleX.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
                }
                launch {
                    actionScaleY.animateTo(1.12f, tween(140))
                    actionScaleY.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
                }
            }
            else -> {
                actionBounceY.animateTo(0f, tween(180))
                actionScaleX.animateTo(1f, tween(180))
                actionScaleY.animateTo(1f, tween(180))
            }
        }
    }

    // Subtle continuous pose motion (strictly disabled when animationsEnabled == false)
    val motionPhase: Float
    val chewPhase: Float
    val tremblePhase: Float

    if (animationsEnabled) {
        val infinite = rememberInfiniteTransition(label = "penguin_sprite_motion")
        val phaseAnim by infinite.animateFloat(
            initialValue = -1f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = when (activePose) {
                        PenguinSpritePose.HABLANDO -> 420
                        PenguinSpritePose.ACARICIADO -> 680
                        PenguinSpritePose.RIENDO -> 360
                        PenguinSpritePose.CELEBRANDO -> 460
                        PenguinSpritePose.DURMIENDO -> 2_600
                        PenguinSpritePose.TRISTE -> 2_200
                        PenguinSpritePose.LLORANDO -> 1_400
                        PenguinSpritePose.COMIENDO -> 520
                        PenguinSpritePose.DE_PIE -> 1_750
                        PenguinSpritePose.SENTADO -> 1_900
                    },
                    easing = FastOutSlowInEasing
                ),
                repeatMode = RepeatMode.Reverse
            ),
            label = "sprite_phase"
        )
        val chewAnim by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 320, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "sprite_chew"
        )
        val trembleAnim by infinite.animateFloat(
            initialValue = -1f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 120, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "sprite_tremble"
        )
        motionPhase = phaseAnim
        chewPhase = chewAnim
        tremblePhase = trembleAnim
    } else {
        motionPhase = 0f
        chewPhase = 0f
        tremblePhase = 0f
    }

    val motionScaleX: Float
    val motionScaleY: Float
    val motionRotationZ: Float
    val motionTranslateXFraction: Float
    val motionTranslateYFraction: Float

    if (!animationsEnabled) {
        motionScaleX = 1f
        motionScaleY = 1f
        motionRotationZ = 0f
        motionTranslateXFraction = 0f
        motionTranslateYFraction = 0f
    } else {
        when (activePose) {
            PenguinSpritePose.SENTADO -> {
                motionScaleX = 1f - motionPhase * 0.014f
                motionScaleY = 1f + motionPhase * 0.028f
                motionRotationZ = motionPhase * 2.4f
                motionTranslateXFraction = 0f
                motionTranslateYFraction = -kotlin.math.abs(motionPhase) * 0.012f
            }
            PenguinSpritePose.DE_PIE -> {
                motionScaleX = 1f - motionPhase * 0.010f
                motionScaleY = 1f + motionPhase * 0.024f
                motionRotationZ = motionPhase * 1.4f
                motionTranslateXFraction = 0f
                motionTranslateYFraction = -0.022f - motionPhase * 0.010f
            }
            PenguinSpritePose.HABLANDO -> {
                motionScaleX = 1f - motionPhase * 0.018f
                motionScaleY = 1f + motionPhase * 0.042f
                motionRotationZ = motionPhase * 1.8f
                motionTranslateXFraction = 0f
                motionTranslateYFraction = -kotlin.math.abs(motionPhase) * 0.025f
            }
            PenguinSpritePose.RIENDO -> {
                motionScaleX = 1f - motionPhase * 0.020f
                motionScaleY = 1f + motionPhase * 0.032f
                motionRotationZ = motionPhase * 3.0f
                motionTranslateXFraction = 0f
                motionTranslateYFraction = -kotlin.math.abs(motionPhase) * 0.03f
            }
            PenguinSpritePose.ACARICIADO -> {
                motionScaleX = 1f + motionPhase * 0.024f
                motionScaleY = 1f + kotlin.math.abs(motionPhase) * 0.028f
                motionRotationZ = motionPhase * 4.8f
                motionTranslateXFraction = 0f
                motionTranslateYFraction = -kotlin.math.abs(motionPhase) * 0.015f
            }
            PenguinSpritePose.COMIENDO -> {
                motionScaleX = 1f + (chewPhase - 0.5f) * 0.055f
                motionScaleY = 1f - (chewPhase - 0.5f) * 0.070f
                motionRotationZ = motionPhase * 1.6f
                motionTranslateXFraction = 0f
                motionTranslateYFraction = chewPhase * 0.022f
            }
            PenguinSpritePose.TRISTE -> {
                motionScaleX = 1f + motionPhase * 0.008f
                motionScaleY = 1f - motionPhase * 0.016f
                motionRotationZ = -3.2f + motionPhase * 0.8f
                motionTranslateXFraction = 0f
                motionTranslateYFraction = 0.022f
            }
            PenguinSpritePose.LLORANDO -> {
                motionScaleX = 1f - motionPhase * 0.010f
                motionScaleY = 1f + motionPhase * 0.016f
                motionRotationZ = -2.0f + tremblePhase * 0.9f
                motionTranslateXFraction = tremblePhase * 0.022f
                motionTranslateYFraction = 0.020f
            }
            PenguinSpritePose.CELEBRANDO -> {
                motionScaleX = 1f - motionPhase * 0.022f
                motionScaleY = 1f + motionPhase * 0.040f
                motionRotationZ = motionPhase * 3.8f
                motionTranslateXFraction = 0f
                motionTranslateYFraction = -kotlin.math.abs(motionPhase) * 0.055f
            }
            PenguinSpritePose.DURMIENDO -> {
                motionScaleX = 1f - motionPhase * 0.016f
                motionScaleY = 1f + motionPhase * 0.030f
                motionRotationZ = 0f
                motionTranslateXFraction = 0f
                motionTranslateYFraction = 0.025f
            }
        }
    }

    val interactiveMod = if (onTap != null || onPet != null) {
        modifier
            .size(size)
            .pointerInput(onTap, onPet) {
                detectTapGestures(
                    onTap = {
                        val wasSleeping = localIdleSleeping || mood == PenguinReactionMood.SLEEPING
                        lastInteractionMs = System.currentTimeMillis()
                        localIdleSleeping = false
                        if (wasSleeping) localWokeFromSleep = true
                        standingIdle = false
                        localOverridePose = PenguinSpritePose.RIENDO
                        localOverrideNonce++
                        onTap?.invoke()
                    },
                    onLongPress = {
                        lastInteractionMs = System.currentTimeMillis()
                        localIdleSleeping = false
                        localWokeFromSleep = true
                        standingIdle = false
                        localOverridePose = PenguinSpritePose.ACARICIADO
                        localOverrideNonce++
                        onPet?.invoke()
                    }
                )
            }
            .pointerInput(onPet) {
                if (onPet != null) {
                    detectDragGestures(
                        onDragStart = {
                            isDragging = true
                            dragPetSent = false
                            lastInteractionMs = System.currentTimeMillis()
                            localIdleSleeping = false
                            localWokeFromSleep = true
                            standingIdle = false
                            localOverridePose = PenguinSpritePose.ACARICIADO
                            localOverrideNonce++
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            lastInteractionMs = System.currentTimeMillis()
                            if (animationsEnabled) {
                                scope.launch {
                                    val limit = this@pointerInput.size.width * 0.14f
                                    dragOffsetX.snapTo((dragOffsetX.value + dragAmount.x * 0.35f).coerceIn(-limit, limit))
                                    dragOffsetY.snapTo((dragOffsetY.value + dragAmount.y * 0.35f).coerceIn(-limit, limit))
                                }
                            }
                            if (!dragPetSent) {
                                dragPetSent = true
                                onPet()
                            }
                        },
                        onDragEnd = {
                            isDragging = false
                            localOverrideNonce++
                            scope.launch {
                                launch { dragOffsetX.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy)) }
                                launch { dragOffsetY.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy)) }
                            }
                        },
                        onDragCancel = {
                            isDragging = false
                            localOverrideNonce++
                            scope.launch {
                                launch { dragOffsetX.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy)) }
                                launch { dragOffsetY.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy)) }
                            }
                        }
                    )
                }
            }
            .semantics { contentDescription = "Mascota interactiva Pingüinito. Toca para reír o despertar, desliza para acariciar" }
    } else {
        modifier.size(size)
    }

    Box(
        modifier = interactiveMod,
        contentAlignment = Alignment.Center
    ) {
        Crossfade(
            targetState = activePose,
            animationSpec = tween(
                durationMillis = if (animationsEnabled) 260 else 0,
                easing = FastOutSlowInEasing
            ),
            label = "penguin_sprite_crossfade"
        ) { pose ->
            Image(
                painter = painterResource(id = pose.drawableRes),
                contentDescription = pose.description,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(0.5f, 0.88f)
                        scaleX = actionScaleX.value * motionScaleX
                        scaleY = actionScaleY.value * motionScaleY
                        rotationZ = motionRotationZ
                        translationX = dragOffsetX.value + (motionTranslateXFraction * this.size.width)
                        translationY = dragOffsetY.value + ((actionBounceY.value + motionTranslateYFraction) * this.size.height)
                    }
            )
        }
    }
}

