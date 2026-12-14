package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalSenseiSemanticColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Fondo japonés sutil de dojo (olas Seigaiha, pétalos de sakura, linterna y torii minimalista)
 * con opacidad muy baja para garantizar una lectura nítida en todas las paletas.
 */
@Composable
fun JapaneseDojoBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    val semantics = LocalSenseiSemanticColors.current
    val waveStroke = primary.copy(alpha = if (semantics.isDark) 0.06f else 0.055f)
    val sakuraColor = semantics.sakuraAccent.copy(alpha = if (semantics.isDark) 0.08f else 0.09f)
    val toriiWatermark = semantics.toriiAccent.copy(alpha = if (semantics.isDark) 0.055f else 0.045f)
    val lanternGlow = semantics.lanternGlow.copy(alpha = if (semantics.isDark) 0.07f else 0.06f)

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .clearAndSetSemantics {}
        ) {
            val w = size.width
            val h = size.height

            // Top-right subtle Seigaiha wave cluster
            val waveRadius = 34.dp.toPx()
            for (row in 0..2) {
                val y = waveRadius * (0.4f + row * 0.72f)
                val shift = if (row % 2 == 0) 0f else waveRadius
                var x = w * 0.56f + shift
                while (x < w + waveRadius) {
                    drawSeigaihaUnit(Offset(x, y), waveRadius, waveStroke)
                    x += waveRadius * 2f
                }
            }

            // Bottom-left subtle Seigaiha wave cluster
            for (row in 0..2) {
                val y = h - waveRadius * (0.25f + row * 0.72f)
                val shift = if (row % 2 == 0) 0f else waveRadius
                var x = -waveRadius * 0.5f + shift
                while (x < w * 0.52f) {
                    drawSeigaihaUnit(Offset(x, y), waveRadius, waveStroke)
                    x += waveRadius * 2f
                }
            }

            // Delicate sakura 5-petal watermarks at margins
            drawSakuraFlower(
                center = Offset(w * 0.11f, h * 0.10f),
                radius = 16.dp.toPx(),
                petalColor = sakuraColor,
                coreColor = lanternGlow
            )
            drawSakuraFlower(
                center = Offset(w * 0.89f, h * 0.86f),
                radius = 19.dp.toPx(),
                petalColor = sakuraColor,
                coreColor = lanternGlow
            )
            drawSakuraPetal(Offset(w * 0.22f, h * 0.16f), 7.dp.toPx(), 28f, sakuraColor)
            drawSakuraPetal(Offset(w * 0.80f, h * 0.78f), 8.dp.toPx(), -34f, sakuraColor)

            // Minimalist distant Torii silhouette near top-left edge
            drawToriiGate(
                topLeft = Offset(w * 0.04f, h * 0.83f),
                gateSize = Size(44.dp.toPx(), 38.dp.toPx()),
                color = toriiWatermark
            )

            // Minimalist Paper Lantern silhouette near right edge
            drawPaperLantern(
                center = Offset(w * 0.92f, h * 0.25f),
                radius = 13.dp.toPx(),
                bodyColor = lanternGlow,
                rimColor = toriiWatermark
            )
        }
        content()
    }
}

/**
 * Marca de agua muy suave de Seigaiha y Sakura para el fondo de la Pizarra Oral.
 */
@Composable
fun WhiteboardSeigaihaWatermark(
    modifier: Modifier = Modifier
) {
    val waveColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.045f)
    val sakuraColor = LocalSenseiSemanticColors.current.sakuraAccent.copy(alpha = 0.06f)
    Canvas(modifier = modifier.clearAndSetSemantics {}) {
        val w = size.width
        val h = size.height
        val r = 24.dp.toPx()
        for (row in 0..1) {
            val y = h - r * (0.2f + row * 0.72f)
            val shift = if (row % 2 == 0) 0f else r
            var x = w * 0.48f + shift
            while (x < w + r) {
                drawSeigaihaUnit(Offset(x, y), r, waveColor)
                x += r * 2f
            }
        }
        drawSakuraFlower(
            center = Offset(w - 22.dp.toPx(), 24.dp.toPx()),
            radius = 12.dp.toPx(),
            petalColor = sakuraColor,
            coreColor = waveColor
        )
    }
}

@Composable
fun ToriiGateMotifIcon(
    size: Dp = 24.dp,
    tint: Color = LocalSenseiSemanticColors.current.toriiAccent,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size).clearAndSetSemantics {}) {
        drawToriiGate(
            topLeft = Offset(this.size.width * 0.08f, this.size.height * 0.10f),
            gateSize = Size(this.size.width * 0.84f, this.size.height * 0.82f),
            color = tint
        )
    }
}

@Composable
fun SakuraBlossomMotifIcon(
    size: Dp = 22.dp,
    petalColor: Color = LocalSenseiSemanticColors.current.sakuraAccent,
    centerColor: Color = LocalSenseiSemanticColors.current.gold,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size).clearAndSetSemantics {}) {
        drawSakuraFlower(
            center = Offset(this.size.width * 0.5f, this.size.height * 0.5f),
            radius = this.size.minDimension * 0.44f,
            petalColor = petalColor,
            coreColor = centerColor
        )
    }
}

@Composable
fun PaperLanternMotifIcon(
    size: Dp = 22.dp,
    bodyColor: Color = LocalSenseiSemanticColors.current.toriiAccent,
    glowColor: Color = LocalSenseiSemanticColors.current.lanternGlow,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size).clearAndSetSemantics {}) {
        drawPaperLantern(
            center = Offset(this.size.width * 0.5f, this.size.height * 0.52f),
            radius = this.size.minDimension * 0.34f,
            bodyColor = bodyColor,
            rimColor = glowColor
        )
    }
}

@Composable
fun SeigaihaWaveDivider(
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(14.dp)
            .clearAndSetSemantics {}
    ) {
        val r = 11.dp.toPx()
        var x = r * 0.5f
        while (x < size.width + r) {
            drawArc(
                color = tint,
                startAngle = 190f,
                sweepAngle = 160f,
                useCenter = false,
                topLeft = Offset(x - r, size.height * 0.15f),
                size = Size(r * 2f, r * 1.4f),
                style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
            )
            drawArc(
                color = tint.copy(alpha = tint.alpha * 0.7f),
                startAngle = 195f,
                sweepAngle = 150f,
                useCenter = false,
                topLeft = Offset(x - r * 0.58f, size.height * 0.36f),
                size = Size(r * 1.16f, r * 0.9f),
                style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round)
            )
            x += r * 1.65f
        }
    }
}

@Composable
fun JapaneseDojoBannerStrip(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier
) {
    val semantics = LocalSenseiSemanticColors.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    ToriiGateMotifIcon(size = 26.dp, tint = semantics.toriiAccent)
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SakuraBlossomMotifIcon(size = 18.dp)
                    PaperLanternMotifIcon(size = 20.dp)
                }
            }
            SeigaihaWaveDivider(
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                modifier = Modifier.padding(horizontal = 10.dp)
            )
        }
    }
}

private fun DrawScope.drawSeigaihaUnit(center: Offset, radius: Float, color: Color) {
    val strokeWidth = 1.3.dp.toPx()
    listOf(1.0f, 0.72f, 0.44f).forEach { factor ->
        val r = radius * factor
        drawArc(
            color = color,
            startAngle = 185f,
            sweepAngle = 170f,
            useCenter = false,
            topLeft = Offset(center.x - r, center.y - r),
            size = Size(r * 2f, r * 2f),
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
        )
    }
}

private fun DrawScope.drawSakuraFlower(
    center: Offset,
    radius: Float,
    petalColor: Color,
    coreColor: Color
) {
    for (i in 0 until 5) {
        val angleDeg = -90f + i * 72f
        val rad = angleDeg * (PI / 180.0)
        val petalCenter = Offset(
            x = center.x + (cos(rad) * radius * 0.56f).toFloat(),
            y = center.y + (sin(rad) * radius * 0.56f).toFloat()
        )
        rotate(degrees = angleDeg + 90f, pivot = petalCenter) {
            drawOval(
                color = petalColor,
                topLeft = Offset(petalCenter.x - radius * 0.30f, petalCenter.y - radius * 0.46f),
                size = Size(radius * 0.60f, radius * 0.92f)
            )
        }
    }
    drawCircle(
        color = coreColor,
        radius = radius * 0.22f,
        center = center
    )
}

private fun DrawScope.drawSakuraPetal(
    center: Offset,
    radius: Float,
    angleDeg: Float,
    color: Color
) {
    rotate(degrees = angleDeg, pivot = center) {
        drawOval(
            color = color,
            topLeft = Offset(center.x - radius * 0.42f, center.y - radius * 0.75f),
            size = Size(radius * 0.84f, radius * 1.5f)
        )
    }
}

private fun DrawScope.drawToriiGate(topLeft: Offset, gateSize: Size, color: Color) {
    val left = topLeft.x
    val top = topLeft.y
    val w = gateSize.width
    val h = gateSize.height

    // Top curved Kasagi lintel
    val kasagi = Path().apply {
        moveTo(left, top + h * 0.14f)
        quadraticTo(left + w * 0.5f, top + h * 0.22f, left + w, top + h * 0.14f)
        lineTo(left + w * 0.95f, top + h * 0.26f)
        quadraticTo(left + w * 0.5f, top + h * 0.32f, left + w * 0.05f, top + h * 0.26f)
        close()
    }
    drawPath(kasagi, color = color)

    // Secondary Nuki horizontal tie beam
    drawRoundRect(
        color = color,
        topLeft = Offset(left + w * 0.10f, top + h * 0.37f),
        size = Size(w * 0.80f, h * 0.09f),
        cornerRadius = CornerRadius(w * 0.03f, w * 0.03f)
    )

    // Center Gakuzuka strut
    drawRect(
        color = color,
        topLeft = Offset(left + w * 0.45f, top + h * 0.24f),
        size = Size(w * 0.10f, h * 0.15f)
    )

    // Two vertical Hashira pillars
    drawRect(
        color = color,
        topLeft = Offset(left + w * 0.20f, top + h * 0.24f),
        size = Size(w * 0.11f, h * 0.74f)
    )
    drawRect(
        color = color,
        topLeft = Offset(left + w * 0.69f, top + h * 0.24f),
        size = Size(w * 0.11f, h * 0.74f)
    )

    // Pillar bases (Kamebara)
    drawRoundRect(
        color = color,
        topLeft = Offset(left + w * 0.17f, top + h * 0.90f),
        size = Size(w * 0.17f, h * 0.10f),
        cornerRadius = CornerRadius(w * 0.02f, w * 0.02f)
    )
    drawRoundRect(
        color = color,
        topLeft = Offset(left + w * 0.66f, top + h * 0.90f),
        size = Size(w * 0.17f, h * 0.10f),
        cornerRadius = CornerRadius(w * 0.02f, w * 0.02f)
    )
}

private fun DrawScope.drawPaperLantern(
    center: Offset,
    radius: Float,
    bodyColor: Color,
    rimColor: Color
) {
    // Warm glow halo
    drawCircle(
        color = rimColor.copy(alpha = rimColor.alpha * 0.35f),
        radius = radius * 1.45f,
        center = center
    )
    // Top hanger line
    drawLine(
        color = rimColor,
        start = Offset(center.x, center.y - radius * 1.5f),
        end = Offset(center.x, center.y - radius * 1.05f),
        strokeWidth = 1.6.dp.toPx(),
        cap = StrokeCap.Round
    )
    // Lantern oval body
    drawOval(
        color = bodyColor,
        topLeft = Offset(center.x - radius * 0.85f, center.y - radius),
        size = Size(radius * 1.7f, radius * 2f)
    )
    // Top and bottom wooden caps
    drawRoundRect(
        color = rimColor,
        topLeft = Offset(center.x - radius * 0.55f, center.y - radius * 1.08f),
        size = Size(radius * 1.1f, radius * 0.24f),
        cornerRadius = CornerRadius(radius * 0.08f, radius * 0.08f)
    )
    drawRoundRect(
        color = rimColor,
        topLeft = Offset(center.x - radius * 0.48f, center.y + radius * 0.88f),
        size = Size(radius * 0.96f, radius * 0.22f),
        cornerRadius = CornerRadius(radius * 0.08f, radius * 0.08f)
    )
    // Subtle bamboo ribs
    val ribColor = Color.White.copy(alpha = 0.26f)
    drawLine(
        color = ribColor,
        start = Offset(center.x - radius * 0.78f, center.y - radius * 0.32f),
        end = Offset(center.x + radius * 0.78f, center.y - radius * 0.32f),
        strokeWidth = 1.dp.toPx()
    )
    drawLine(
        color = ribColor,
        start = Offset(center.x - radius * 0.78f, center.y + radius * 0.32f),
        end = Offset(center.x + radius * 0.78f, center.y + radius * 0.32f),
        strokeWidth = 1.dp.toPx()
    )
}
