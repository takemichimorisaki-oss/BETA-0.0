package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.SetMeal
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.model.PenguinAccessory
import com.example.model.PenguinMascotState
import com.example.model.PenguinOutfit
import com.example.ui.theme.EmeraldMastery
import com.example.ui.theme.SenseiGold

data class PenguinMascotActions(
    val onOpenWardrobe: () -> Unit = {},
    val onSelectOutfit: (PenguinOutfit) -> Unit = {},
    val onSelectAccessory: (PenguinAccessory) -> Unit = {},
    val onFeedPenguin: () -> Unit = {},
    val onCareForPenguin: () -> Unit = {}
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

    Surface(
        onClick = actions.onOpenWardrobe,
        color = SenseiGold.copy(alpha = 0.16f),
        contentColor = SenseiGold,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, SenseiGold.copy(alpha = 0.45f)),
        modifier = modifier.testTag("penguin_fish_pill")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = Icons.Default.SetMeal,
                contentDescription = "Peces de Pingüi",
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
    size: Dp = 88.dp,
    modifier: Modifier = Modifier
) {
    val ringColor = MaterialTheme.colorScheme.primary
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        // Circular backdrop
        drawCircle(
            color = Color(0xFF1E293B),
            radius = w * 0.48f,
            center = Offset(w * 0.5f, h * 0.52f)
        )
        drawCircle(
            color = ringColor.copy(alpha = 0.35f),
            radius = w * 0.48f,
            center = Offset(w * 0.5f, h * 0.52f),
            style = Stroke(width = w * 0.025f)
        )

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

        // Flippers
        drawOval(
            color = Color(0xFF0F172A),
            topLeft = Offset(w * 0.13f, h * 0.44f),
            size = Size(w * 0.13f, h * 0.30f)
        )
        drawOval(
            color = Color(0xFF0F172A),
            topLeft = Offset(w * 0.74f, h * 0.44f),
            size = Size(w * 0.13f, h * 0.30f)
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
        }

        // Penguin Head
        drawCircle(
            color = Color(0xFF0F172A),
            radius = w * 0.24f,
            center = Offset(w * 0.50f, h * 0.30f)
        )

        // Eyes
        drawCircle(color = Color.White, radius = w * 0.052f, center = Offset(w * 0.41f, h * 0.28f))
        drawCircle(color = Color.White, radius = w * 0.052f, center = Offset(w * 0.59f, h * 0.28f))
        drawCircle(color = Color(0xFF020617), radius = w * 0.026f, center = Offset(w * 0.415f, h * 0.28f))
        drawCircle(color = Color(0xFF020617), radius = w * 0.026f, center = Offset(w * 0.585f, h * 0.28f))

        // Happy blush cheeks when cared for
        if (happinessLevel >= 75) {
            drawOval(
                color = Color(0xFFF472B6).copy(alpha = 0.45f),
                topLeft = Offset(w * 0.31f, h * 0.32f),
                size = Size(w * 0.07f, h * 0.04f)
            )
            drawOval(
                color = Color(0xFFF472B6).copy(alpha = 0.45f),
                topLeft = Offset(w * 0.62f, h * 0.32f),
                size = Size(w * 0.07f, h * 0.04f)
            )
        }

        // Beak
        val beak = Path().apply {
            moveTo(w * 0.44f, h * 0.33f)
            lineTo(w * 0.56f, h * 0.33f)
            lineTo(w * 0.50f, h * 0.41f)
            close()
        }
        drawPath(beak, color = Color(0xFFEF4444))

        // Accessories
        when (accessory) {
            PenguinAccessory.NONE -> Unit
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
                    radius = w * 0.075f,
                    center = Offset(w * 0.41f, h * 0.28f),
                    style = Stroke(width = w * 0.025f)
                )
                drawCircle(
                    color = Color(0xFF38BDF8),
                    radius = w * 0.075f,
                    center = Offset(w * 0.59f, h * 0.28f),
                    style = Stroke(width = w * 0.025f)
                )
                drawLine(
                    color = Color(0xFF38BDF8),
                    start = Offset(w * 0.485f, h * 0.28f),
                    end = Offset(w * 0.515f, h * 0.28f),
                    strokeWidth = w * 0.025f
                )
            }
            PenguinAccessory.WOODEN_KATANA -> Unit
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
                        Text("Pingüi • Mascota del Sistema", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            "Independiente de Toshiro y de las voces IA",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Surface(
                    color = SenseiGold.copy(alpha = 0.16f),
                    shape = MaterialTheme.shapes.small
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.SetMeal, contentDescription = null, tint = SenseiGold, modifier = Modifier.size(16.dp))
                        Text(
                            "${mascot.fishCount} peces",
                            style = MaterialTheme.typography.labelLarge,
                            color = SenseiGold
                        )
                    }
                }
            }

            // Live Mascot Preview & Feed / Care Panel
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        PenguinMascotCanvas(
                            outfit = mascot.equippedOutfit,
                            accessory = mascot.equippedAccessory,
                            happinessLevel = mascot.happinessLevel,
                            size = 94.dp
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Estado: ${mascot.moodLabel}", style = MaterialTheme.typography.titleMedium)
                            Text("Ropa: ${mascot.equippedOutfit.title}", style = MaterialTheme.typography.bodyMedium)
                            Text("Accesorio: ${mascot.equippedAccessory.title}", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Histórico ganado: ${mascot.totalFishEarned} peces",
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldMastery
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
                            color = EmeraldMastery,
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
                            Spacer(Modifier.width(6.dp))
                            Text("Alimentar (-1 🐟)")
                        }
                        OutlinedButton(
                            onClick = actions.onCareForPenguin,
                            modifier = Modifier.weight(1f).testTag("care_penguin_button")
                        ) {
                            Icon(Icons.Default.Favorite, contentDescription = null, tint = Color(0xFFF43F5E), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Mimar")
                        }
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
                        "Economía de peces: +1 pez por cada respuesta correcta en cuestionarios, tarjetas o examen oral, y +5 peces extra por alto rendimiento o examen completado con éxito.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            Text("Atuendos desbloqueables", style = MaterialTheme.typography.titleLarge)
            PenguinOutfit.entries.forEach { outfit ->
                val unlocked = outfit.id in mascot.unlockedOutfits
                val equipped = mascot.equippedOutfit == outfit
                WardrobeItemCard(
                    title = outfit.title,
                    description = outfit.description,
                    costFish = outfit.costFish,
                    unlocked = unlocked,
                    equipped = equipped,
                    canAfford = mascot.fishCount >= outfit.costFish,
                    onClick = { actions.onSelectOutfit(outfit) },
                    testTag = "outfit_card_${outfit.id}"
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            Text("Accesorios", style = MaterialTheme.typography.titleLarge)
            PenguinAccessory.entries.forEach { accessory ->
                val unlocked = accessory.id in mascot.unlockedAccessories
                val equipped = mascot.equippedAccessory == accessory
                WardrobeItemCard(
                    title = accessory.title,
                    description = accessory.description,
                    costFish = accessory.costFish,
                    unlocked = unlocked,
                    equipped = equipped,
                    canAfford = mascot.fishCount >= accessory.costFish,
                    onClick = { actions.onSelectAccessory(accessory) },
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
    canAfford: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag(testTag),
        colors = CardDefaults.cardColors(
            containerColor = if (equipped) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceVariant
        ),
        border = if (equipped) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null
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
            Spacer(Modifier.width(10.dp))
            when {
                equipped -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Default.CheckCircle, contentDescription = "Equipado", tint = EmeraldMastery, modifier = Modifier.size(18.dp))
                        Text("Equipado", style = MaterialTheme.typography.labelMedium, color = EmeraldMastery)
                    }
                }
                unlocked -> {
                    OutlinedButton(onClick = onClick) {
                        Text("Equipar")
                    }
                }
                else -> {
                    Surface(
                        color = if (canAfford) SenseiGold.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surface,
                        shape = MaterialTheme.shapes.small
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (canAfford) Icons.Default.SetMeal else Icons.Default.Lock,
                                contentDescription = null,
                                tint = if (canAfford) SenseiGold else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "$costFish 🐟",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (canAfford) SenseiGold else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
