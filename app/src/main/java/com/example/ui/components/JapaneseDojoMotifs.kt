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
import com.example.model.CountryTheme
import com.example.ui.theme.LocalCountryTheme
import com.example.ui.theme.LocalSenseiSemanticColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Fondo sutil temático por país (Japón, El Salvador, México, Corea, China)
 * con dibujos vectoriales originales y baja opacidad para garantizar texto siempre legible.
 */
@Composable
fun JapaneseDojoBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val country = LocalCountryTheme.current
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val semantics = LocalSenseiSemanticColors.current
    val waveStroke = primary.copy(alpha = if (semantics.isDark) 0.06f else 0.055f)
    val floralColor = semantics.sakuraAccent.copy(alpha = if (semantics.isDark) 0.085f else 0.09f)
    val landmarkColor = semantics.toriiAccent.copy(alpha = if (semantics.isDark) 0.065f else 0.055f)
    val accentGlow = semantics.lanternGlow.copy(alpha = if (semantics.isDark) 0.075f else 0.065f)
    val secondarySoft = secondary.copy(alpha = if (semantics.isDark) 0.065f else 0.055f)

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .clearAndSetSemantics {}
        ) {
            val w = size.width
            val h = size.height

            when (country) {
                CountryTheme.JAPAN -> {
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
                    for (row in 0..2) {
                        val y = h - waveRadius * (0.25f + row * 0.72f)
                        val shift = if (row % 2 == 0) 0f else waveRadius
                        var x = -waveRadius * 0.5f + shift
                        while (x < w * 0.52f) {
                            drawSeigaihaUnit(Offset(x, y), waveRadius, waveStroke)
                            x += waveRadius * 2f
                        }
                    }
                    drawSakuraFlower(Offset(w * 0.11f, h * 0.10f), 16.dp.toPx(), floralColor, accentGlow)
                    drawSakuraFlower(Offset(w * 0.89f, h * 0.86f), 19.dp.toPx(), floralColor, accentGlow)
                    drawSakuraPetal(Offset(w * 0.22f, h * 0.16f), 7.dp.toPx(), 28f, floralColor)
                    drawSakuraPetal(Offset(w * 0.80f, h * 0.78f), 8.dp.toPx(), -34f, floralColor)
                    drawSakuraPetal(Offset(w * 0.68f, h * 0.22f), 6.5.dp.toPx(), 18f, floralColor)
                    drawToriiGate(
                        topLeft = Offset(w * 0.04f, h * 0.82f),
                        gateSize = Size(48.dp.toPx(), 42.dp.toPx()),
                        color = landmarkColor
                    )
                    drawPaperLantern(
                        center = Offset(w * 0.92f, h * 0.25f),
                        radius = 13.dp.toPx(),
                        bodyColor = accentGlow,
                        rimColor = landmarkColor
                    )
                }

                CountryTheme.EL_SALVADOR -> {
                    // Twin volcanic peaks at lower corner + Pacific waves + Izote white blossoms
                    drawVolcanoSilhouette(
                        topLeft = Offset(w * 0.02f, h * 0.81f),
                        areaSize = Size(w * 0.48f, 54.dp.toPx()),
                        color = landmarkColor,
                        ridgeColor = waveStroke
                    )
                    val waveR = 32.dp.toPx()
                    for (row in 0..1) {
                        val y = h * 0.12f + row * waveR * 0.7f
                        var x = w * 0.58f
                        while (x < w + waveR) {
                            drawSeigaihaUnit(Offset(x, y), waveR, waveStroke)
                            x += waveR * 2f
                        }
                    }
                    drawIzoteCluster(Offset(w * 0.13f, h * 0.11f), 17.dp.toPx(), primary.copy(alpha = 0.08f), accentGlow)
                    drawIzoteCluster(Offset(w * 0.87f, h * 0.84f), 20.dp.toPx(), primary.copy(alpha = 0.08f), accentGlow)
                }

                CountryTheme.MEXICO -> {
                    // Papel picado scalloped pennants at top + Cempasúchil marigolds + Mitla stepped frets
                    drawPapelPicadoGarland(
                        start = Offset(0f, 10.dp.toPx()),
                        width = w,
                        flagHeight = 20.dp.toPx(),
                        colors = listOf(waveStroke, landmarkColor, accentGlow)
                    )
                    drawCempasuchilFlower(Offset(w * 0.12f, h * 0.86f), 19.dp.toPx(), accentGlow, landmarkColor)
                    drawCempasuchilFlower(Offset(w * 0.88f, h * 0.23f), 16.dp.toPx(), accentGlow, landmarkColor)
                    drawSteppedGreca(Offset(w * 0.60f, h * 0.89f), w * 0.36f, 16.dp.toPx(), waveStroke)
                }

                CountryTheme.KOREA -> {
                    // Curved hanok roofline + Taeguk swirl + Mugunghwa 5-petal blossom
                    drawHanokEaves(
                        topLeft = Offset(w * 0.03f, h * 0.83f),
                        eaveSize = Size(58.dp.toPx(), 36.dp.toPx()),
                        color = waveStroke,
                        accentColor = secondarySoft
                    )
                    drawTaegukEmblem(
                        center = Offset(w * 0.88f, h * 0.16f),
                        radius = 18.dp.toPx(),
                        redColor = secondarySoft,
                        blueColor = waveStroke
                    )
                    drawSakuraFlower(Offset(w * 0.12f, h * 0.11f), 15.dp.toPx(), floralColor, accentGlow)
                    drawSakuraFlower(Offset(w * 0.87f, h * 0.85f), 18.dp.toPx(), floralColor, accentGlow)
                }

                CountryTheme.CHINA -> {
                    // Imperial pagoda + Red & gold paper lanterns + Xiangyun auspicious clouds
                    drawPagodaSilhouette(
                        topLeft = Offset(w * 0.04f, h * 0.78f),
                        pagodaSize = Size(44.dp.toPx(), 52.dp.toPx()),
                        color = landmarkColor,
                        trimColor = accentGlow
                    )
                    drawPaperLantern(Offset(w * 0.90f, h * 0.18f), 14.dp.toPx(), landmarkColor, accentGlow)
                    drawPaperLantern(Offset(w * 0.80f, h * 0.24f), 11.dp.toPx(), landmarkColor, accentGlow)
                    drawAuspiciousCloud(Offset(w * 0.16f, h * 0.11f), 22.dp.toPx(), accentGlow)
                    drawAuspiciousCloud(Offset(w * 0.82f, h * 0.86f), 25.dp.toPx(), accentGlow)
                }
            }
        }
        content()
    }
}

/**
 * Marca de agua muy suave por país para el fondo de la Pizarra Oral.
 */
@Composable
fun WhiteboardSeigaihaWatermark(
    modifier: Modifier = Modifier
) {
    val country = LocalCountryTheme.current
    val waveColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.045f)
    val accentColor = LocalSenseiSemanticColors.current.sakuraAccent.copy(alpha = 0.06f)
    val goldColor = LocalSenseiSemanticColors.current.lanternGlow.copy(alpha = 0.055f)
    Canvas(modifier = modifier.clearAndSetSemantics {}) {
        val w = size.width
        val h = size.height
        val r = 24.dp.toPx()
        when (country) {
            CountryTheme.JAPAN -> {
                for (row in 0..1) {
                    val y = h - r * (0.2f + row * 0.72f)
                    val shift = if (row % 2 == 0) 0f else r
                    var x = w * 0.48f + shift
                    while (x < w + r) {
                        drawSeigaihaUnit(Offset(x, y), r, waveColor)
                        x += r * 2f
                    }
                }
                drawSakuraFlower(Offset(w - 22.dp.toPx(), 24.dp.toPx()), 12.dp.toPx(), accentColor, waveColor)
            }
            CountryTheme.EL_SALVADOR -> {
                drawVolcanoSilhouette(Offset(w * 0.56f, h - 38.dp.toPx()), Size(w * 0.40f, 32.dp.toPx()), waveColor, accentColor)
                drawIzoteCluster(Offset(w - 22.dp.toPx(), 24.dp.toPx()), 12.dp.toPx(), waveColor, goldColor)
            }
            CountryTheme.MEXICO -> {
                drawSteppedGreca(Offset(w * 0.45f, h - 22.dp.toPx()), w * 0.50f, 14.dp.toPx(), waveColor)
                drawCempasuchilFlower(Offset(w - 22.dp.toPx(), 24.dp.toPx()), 12.dp.toPx(), goldColor, accentColor)
            }
            CountryTheme.KOREA -> {
                drawHanokEaves(Offset(w * 0.58f, h - 34.dp.toPx()), Size(44.dp.toPx(), 26.dp.toPx()), waveColor, accentColor)
                drawTaegukEmblem(Offset(w - 22.dp.toPx(), 24.dp.toPx()), 11.dp.toPx(), accentColor, waveColor)
            }
            CountryTheme.CHINA -> {
                drawAuspiciousCloud(Offset(w * 0.76f, h - 24.dp.toPx()), 18.dp.toPx(), goldColor)
                drawPaperLantern(Offset(w - 22.dp.toPx(), 24.dp.toPx()), 10.dp.toPx(), accentColor, goldColor)
            }
        }
    }
}

@Composable
fun ToriiGateMotifIcon(
    size: Dp = 24.dp,
    tint: Color = LocalSenseiSemanticColors.current.toriiAccent,
    modifier: Modifier = Modifier
) {
    val country = LocalCountryTheme.current
    val secondary = LocalSenseiSemanticColors.current.lanternGlow
    Canvas(modifier = modifier.size(size).clearAndSetSemantics {}) {
        when (country) {
            CountryTheme.JAPAN -> drawToriiGate(
                topLeft = Offset(this.size.width * 0.08f, this.size.height * 0.10f),
                gateSize = Size(this.size.width * 0.84f, this.size.height * 0.82f),
                color = tint
            )
            CountryTheme.EL_SALVADOR -> drawVolcanoSilhouette(
                topLeft = Offset(this.size.width * 0.06f, this.size.height * 0.16f),
                areaSize = Size(this.size.width * 0.88f, this.size.height * 0.72f),
                color = tint,
                ridgeColor = secondary
            )
            CountryTheme.MEXICO -> drawCempasuchilFlower(
                center = Offset(this.size.width * 0.5f, this.size.height * 0.5f),
                radius = this.size.minDimension * 0.44f,
                petalColor = secondary,
                coreColor = tint
            )
            CountryTheme.KOREA -> drawHanokEaves(
                topLeft = Offset(this.size.width * 0.06f, this.size.height * 0.15f),
                eaveSize = Size(this.size.width * 0.88f, this.size.height * 0.72f),
                color = tint,
                accentColor = secondary
            )
            CountryTheme.CHINA -> drawPagodaSilhouette(
                topLeft = Offset(this.size.width * 0.12f, this.size.height * 0.08f),
                pagodaSize = Size(this.size.width * 0.76f, this.size.height * 0.86f),
                color = tint,
                trimColor = secondary
            )
        }
    }
}

@Composable
fun SakuraBlossomMotifIcon(
    size: Dp = 22.dp,
    petalColor: Color = LocalSenseiSemanticColors.current.sakuraAccent,
    centerColor: Color = LocalSenseiSemanticColors.current.gold,
    modifier: Modifier = Modifier
) {
    val country = LocalCountryTheme.current
    val primary = MaterialTheme.colorScheme.primary
    Canvas(modifier = modifier.size(size).clearAndSetSemantics {}) {
        when (country) {
            CountryTheme.JAPAN, CountryTheme.KOREA -> drawSakuraFlower(
                center = Offset(this.size.width * 0.5f, this.size.height * 0.5f),
                radius = this.size.minDimension * 0.44f,
                petalColor = petalColor,
                coreColor = centerColor
            )
            CountryTheme.EL_SALVADOR -> drawIzoteCluster(
                center = Offset(this.size.width * 0.5f, this.size.height * 0.5f),
                radius = this.size.minDimension * 0.44f,
                petalColor = primary,
                coreColor = centerColor
            )
            CountryTheme.MEXICO -> drawCempasuchilFlower(
                center = Offset(this.size.width * 0.5f, this.size.height * 0.5f),
                radius = this.size.minDimension * 0.44f,
                petalColor = centerColor,
                coreColor = petalColor
            )
            CountryTheme.CHINA -> drawAuspiciousCloud(
                center = Offset(this.size.width * 0.5f, this.size.height * 0.54f),
                radius = this.size.minDimension * 0.40f,
                color = centerColor
            )
        }
    }
}

@Composable
fun PaperLanternMotifIcon(
    size: Dp = 22.dp,
    bodyColor: Color = LocalSenseiSemanticColors.current.toriiAccent,
    glowColor: Color = LocalSenseiSemanticColors.current.lanternGlow,
    modifier: Modifier = Modifier
) {
    val country = LocalCountryTheme.current
    val primary = MaterialTheme.colorScheme.primary
    Canvas(modifier = modifier.size(size).clearAndSetSemantics {}) {
        when (country) {
            CountryTheme.KOREA -> drawTaegukEmblem(
                center = Offset(this.size.width * 0.5f, this.size.height * 0.5f),
                radius = this.size.minDimension * 0.38f,
                redColor = bodyColor,
                blueColor = primary
            )
            else -> drawPaperLantern(
                center = Offset(this.size.width * 0.5f, this.size.height * 0.52f),
                radius = this.size.minDimension * 0.34f,
                bodyColor = bodyColor,
                rimColor = glowColor
            )
        }
    }
}

@Composable
fun SeigaihaWaveDivider(
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
) {
    val country = LocalCountryTheme.current
    val accent = LocalSenseiSemanticColors.current.gold.copy(alpha = 0.30f)
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(14.dp)
            .clearAndSetSemantics {}
    ) {
        when (country) {
            CountryTheme.MEXICO -> drawSteppedGreca(
                topLeft = Offset(0f, 1.dp.toPx()),
                width = size.width,
                height = size.height - 2.dp.toPx(),
                color = tint
            )
            CountryTheme.CHINA -> {
                drawLine(
                    color = accent,
                    start = Offset(0f, size.height * 0.5f),
                    end = Offset(size.width, size.height * 0.5f),
                    strokeWidth = 1.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
                val step = 28.dp.toPx()
                var x = step * 0.5f
                while (x < size.width) {
                    drawCircle(color = tint, radius = 3.5.dp.toPx(), center = Offset(x, size.height * 0.5f))
                    x += step
                }
            }
            else -> {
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

    val kasagi = Path().apply {
        moveTo(left, top + h * 0.14f)
        quadraticTo(left + w * 0.5f, top + h * 0.22f, left + w, top + h * 0.14f)
        lineTo(left + w * 0.95f, top + h * 0.26f)
        quadraticTo(left + w * 0.5f, top + h * 0.32f, left + w * 0.05f, top + h * 0.26f)
        close()
    }
    drawPath(kasagi, color = color)

    drawRoundRect(
        color = color,
        topLeft = Offset(left + w * 0.10f, top + h * 0.37f),
        size = Size(w * 0.80f, h * 0.09f),
        cornerRadius = CornerRadius(w * 0.03f, w * 0.03f)
    )
    drawRect(
        color = color,
        topLeft = Offset(left + w * 0.45f, top + h * 0.24f),
        size = Size(w * 0.10f, h * 0.15f)
    )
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
    drawCircle(
        color = rimColor.copy(alpha = rimColor.alpha * 0.35f),
        radius = radius * 1.45f,
        center = center
    )
    drawLine(
        color = rimColor,
        start = Offset(center.x, center.y - radius * 1.5f),
        end = Offset(center.x, center.y - radius * 1.05f),
        strokeWidth = 1.6.dp.toPx(),
        cap = StrokeCap.Round
    )
    drawOval(
        color = bodyColor,
        topLeft = Offset(center.x - radius * 0.85f, center.y - radius),
        size = Size(radius * 1.7f, radius * 2f)
    )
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

private fun DrawScope.drawVolcanoSilhouette(
    topLeft: Offset,
    areaSize: Size,
    color: Color,
    ridgeColor: Color
) {
    val l = topLeft.x
    val t = topLeft.y
    val w = areaSize.width
    val h = areaSize.height
    val backPeak = Path().apply {
        moveTo(l, t + h)
        lineTo(l + w * 0.26f, t + h * 0.25f)
        lineTo(l + w * 0.34f, t + h * 0.25f)
        lineTo(l + w * 0.58f, t + h)
        close()
    }
    drawPath(backPeak, color = ridgeColor)

    val frontPeak = Path().apply {
        moveTo(l + w * 0.36f, t + h)
        lineTo(l + w * 0.65f, t + h * 0.12f)
        lineTo(l + w * 0.73f, t + h * 0.12f)
        lineTo(l + w, t + h)
        close()
    }
    drawPath(frontPeak, color = color)
}

private fun DrawScope.drawIzoteCluster(
    center: Offset,
    radius: Float,
    petalColor: Color,
    coreColor: Color
) {
    for (i in 0 until 6) {
        val angle = -90f + i * 60f
        val rad = angle * (PI / 180.0)
        val p = Offset(
            x = center.x + (cos(rad) * radius * 0.52f).toFloat(),
            y = center.y + (sin(rad) * radius * 0.52f).toFloat()
        )
        rotate(degrees = angle + 90f, pivot = p) {
            drawOval(
                color = petalColor,
                topLeft = Offset(p.x - radius * 0.20f, p.y - radius * 0.44f),
                size = Size(radius * 0.40f, radius * 0.88f)
            )
        }
    }
    drawCircle(color = coreColor, radius = radius * 0.20f, center = center)
}

private fun DrawScope.drawPapelPicadoGarland(
    start: Offset,
    width: Float,
    flagHeight: Float,
    colors: List<Color>
) {
    val count = 7
    val step = width / count
    for (i in 0 until count) {
        val x0 = start.x + i * step + 3.dp.toPx()
        val fw = step - 6.dp.toPx()
        val c = colors[i % colors.size]
        val banner = Path().apply {
            moveTo(x0, start.y)
            lineTo(x0 + fw, start.y)
            lineTo(x0 + fw, start.y + flagHeight * 0.76f)
            lineTo(x0 + fw * 0.75f, start.y + flagHeight)
            lineTo(x0 + fw * 0.50f, start.y + flagHeight * 0.76f)
            lineTo(x0 + fw * 0.25f, start.y + flagHeight)
            lineTo(x0, start.y + flagHeight * 0.76f)
            close()
        }
        drawPath(banner, color = c)
    }
}

private fun DrawScope.drawCempasuchilFlower(
    center: Offset,
    radius: Float,
    petalColor: Color,
    coreColor: Color
) {
    for (i in 0 until 10) {
        val angle = i * 36f
        val rad = angle * (PI / 180.0)
        val p = Offset(
            x = center.x + (cos(rad) * radius * 0.54f).toFloat(),
            y = center.y + (sin(rad) * radius * 0.54f).toFloat()
        )
        rotate(degrees = angle + 90f, pivot = p) {
            drawOval(
                color = petalColor,
                topLeft = Offset(p.x - radius * 0.22f, p.y - radius * 0.42f),
                size = Size(radius * 0.44f, radius * 0.84f)
            )
        }
    }
    drawCircle(color = coreColor, radius = radius * 0.28f, center = center)
}

private fun DrawScope.drawSteppedGreca(
    topLeft: Offset,
    width: Float,
    height: Float,
    color: Color
) {
    val segW = 24.dp.toPx()
    var x = topLeft.x
    val path = Path().apply {
        moveTo(x, topLeft.y + height)
        while (x < topLeft.x + width) {
            lineTo(x, topLeft.y + height * 0.2f)
            lineTo(x + segW * 0.45f, topLeft.y + height * 0.2f)
            lineTo(x + segW * 0.45f, topLeft.y + height * 0.65f)
            lineTo(x + segW * 0.75f, topLeft.y + height * 0.65f)
            lineTo(x + segW * 0.75f, topLeft.y + height)
            lineTo(x + segW, topLeft.y + height)
            x += segW
        }
    }
    drawPath(path, color = color, style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Square))
}

private fun DrawScope.drawHanokEaves(
    topLeft: Offset,
    eaveSize: Size,
    color: Color,
    accentColor: Color
) {
    val l = topLeft.x
    val t = topLeft.y
    val w = eaveSize.width
    val h = eaveSize.height
    val roof = Path().apply {
        moveTo(l, t + h * 0.30f)
        quadraticTo(l + w * 0.5f, t + h * 0.52f, l + w, t + h * 0.30f)
        lineTo(l + w * 0.82f, t + h * 0.55f)
        quadraticTo(l + w * 0.5f, t + h * 0.64f, l + w * 0.18f, t + h * 0.55f)
        close()
    }
    drawPath(roof, color = color)
    drawRect(color = color, topLeft = Offset(l + w * 0.24f, t + h * 0.55f), size = Size(w * 0.09f, h * 0.42f))
    drawRect(color = color, topLeft = Offset(l + w * 0.67f, t + h * 0.55f), size = Size(w * 0.09f, h * 0.42f))
    drawRect(color = accentColor, topLeft = Offset(l + w * 0.36f, t + h * 0.62f), size = Size(w * 0.28f, h * 0.28f))
}

private fun DrawScope.drawTaegukEmblem(
    center: Offset,
    radius: Float,
    redColor: Color,
    blueColor: Color
) {
    drawArc(
        color = redColor,
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = true,
        topLeft = Offset(center.x - radius, center.y - radius),
        size = Size(radius * 2f, radius * 2f)
    )
    drawArc(
        color = blueColor,
        startAngle = 0f,
        sweepAngle = 180f,
        useCenter = true,
        topLeft = Offset(center.x - radius, center.y - radius),
        size = Size(radius * 2f, radius * 2f)
    )
    drawCircle(color = redColor, radius = radius * 0.5f, center = Offset(center.x - radius * 0.5f, center.y))
    drawCircle(color = blueColor, radius = radius * 0.5f, center = Offset(center.x + radius * 0.5f, center.y))
}

private fun DrawScope.drawPagodaSilhouette(
    topLeft: Offset,
    pagodaSize: Size,
    color: Color,
    trimColor: Color
) {
    val l = topLeft.x
    val t = topLeft.y
    val w = pagodaSize.width
    val h = pagodaSize.height
    // Spire
    drawLine(
        color = trimColor,
        start = Offset(l + w * 0.5f, t),
        end = Offset(l + w * 0.5f, t + h * 0.16f),
        strokeWidth = 2.dp.toPx(),
        cap = StrokeCap.Round
    )
    listOf(0.16f to 0.52f, 0.44f to 0.74f, 0.72f to 0.96f).forEach { (yFrac, widthFrac) ->
        val tierW = w * widthFrac
        val x0 = l + (w - tierW) * 0.5f
        val y0 = t + h * yFrac
        val roof = Path().apply {
            moveTo(x0, y0 + h * 0.08f)
            quadraticTo(l + w * 0.5f, y0 - h * 0.02f, x0 + tierW, y0 + h * 0.08f)
            lineTo(x0 + tierW * 0.85f, y0 + h * 0.16f)
            lineTo(x0 + tierW * 0.15f, y0 + h * 0.16f)
            close()
        }
        drawPath(roof, color = color)
        drawRect(
            color = trimColor,
            topLeft = Offset(x0 + tierW * 0.22f, y0 + h * 0.16f),
            size = Size(tierW * 0.56f, h * 0.11f)
        )
    }
}

private fun DrawScope.drawAuspiciousCloud(
    center: Offset,
    radius: Float,
    color: Color
) {
    drawCircle(color = color, radius = radius * 0.55f, center = Offset(center.x - radius * 0.45f, center.y))
    drawCircle(color = color, radius = radius * 0.68f, center = Offset(center.x, center.y - radius * 0.18f))
    drawCircle(color = color, radius = radius * 0.52f, center = Offset(center.x + radius * 0.48f, center.y))
    drawRoundRect(
        color = color,
        topLeft = Offset(center.x - radius * 0.92f, center.y - radius * 0.05f),
        size = Size(radius * 1.84f, radius * 0.56f),
        cornerRadius = CornerRadius(radius * 0.28f, radius * 0.28f)
    )
}
