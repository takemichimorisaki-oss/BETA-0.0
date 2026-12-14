package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.AppColorPalette
import com.example.ui.theme.LocalSenseiSemanticColors
import com.example.ui.theme.SenseiPinguiTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ColorPaletteSheet(
    currentPalette: AppColorPalette,
    onSelectPalette: (AppColorPalette) -> Unit,
    onDismiss: () -> Unit
) {
    var pendingPalette by remember(currentPalette) { mutableStateOf(currentPalette) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column {
                    Text("Temáticas por País y Paletas", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        text = "Toca una temática o paleta para ver la vista previa en vivo antes de aplicarla a la app, los fondos y Pingüinito.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Live Preview BEFORE applying (wrapped in SenseiPinguiTheme(pendingPalette, updateSystemBars = false))
            Text(
                text = "Vista previa: ${pendingPalette.title} (${pendingPalette.subtitleTag})",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            SenseiPinguiTheme(colorPalette = pendingPalette, updateSystemBars = false) {
                val previewSemantics = LocalSenseiSemanticColors.current
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("palette_live_preview")
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        // Subtle Seigaiha wave preview in background
                        val waveColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.09f)
                        Canvas(modifier = Modifier.matchParentSize()) {
                            val r = 22f
                            var row = 0
                            var y = size.height * 0.65f
                            while (y < size.height + r) {
                                val xShift = if (row % 2 == 0) 0f else r
                                var x = -r + xShift
                                while (x < size.width + r) {
                                    drawCircle(color = waveColor, radius = r, center = Offset(x, y), style = Stroke(width = 1.6f))
                                    drawCircle(color = waveColor, radius = r * 0.6f, center = Offset(x, y), style = Stroke(width = 1.4f))
                                    x += r * 2f
                                }
                                y += r * 0.85f
                                row++
                            }
                        }

                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Dojo • ${pendingPalette.title}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = MaterialTheme.shapes.extraSmall
                                ) {
                                    Text(
                                        text = if (pendingPalette.isDarkPalette) "Oscura" else "Clara",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }

                            // Mini whiteboard preview to verify contrast
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.EditNote,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "Pizarra • Contraste de lectura",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Text(
                                        text = "✓ Correcto: texto nítido sobre tarjeta",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = previewSemantics.success
                                    )
                                    Text(
                                        text = "✗ Error marcado en rojo legible",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                    Text(
                                        text = "Nota y recompensa: +5 pescados",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = previewSemantics.gold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Palette options list
            AppColorPalette.entries.forEach { palette ->
                val isSelectedForPreview = palette == pendingPalette
                val isCurrentlyApplied = palette == currentPalette
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { pendingPalette = palette }
                        .testTag("palette_card_${palette.id}"),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isSelectedForPreview) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant
                    ),
                    border = if (isSelectedForPreview) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(Color(palette.surfacePreviewHex))
                                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                )
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(Color(palette.primaryHex))
                                )
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(Color(palette.secondaryHex))
                                )
                            }
                            Column {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "${palette.title} (${palette.subtitleTag})",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = if (isCurrentlyApplied) "Activa ahora • ${palette.description}" else palette.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (isSelectedForPreview) {
                            Icon(
                                Icons.Default.CheckCircle,
                                contentDescription = "Seleccionada en vista previa",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f).testTag("cancel_palette_button")
                ) {
                    Text("Cancelar")
                }
                Button(
                    onClick = {
                        onSelectPalette(pendingPalette)
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f).testTag("apply_palette_button")
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Aplicar paleta")
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}
