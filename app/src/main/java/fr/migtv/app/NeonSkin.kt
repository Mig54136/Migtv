package fr.migtv.app

import android.graphics.BlurMaskFilter
import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

// Habillage « néon début 90 » : nuit violette, tubes fluo (rose, cyan, jaune, vert) dont on voit
// le halo, cœur du tube plus clair comme un vrai néon. Pour rester actuel et léger, le halo est
// réservé aux éléments actifs (boutons, sélection, champ en cours de saisie) ; le reste est mat.

// ---------------------------------------------------------------------------------------------
// Dessin des tubes
// ---------------------------------------------------------------------------------------------

/** Flou réel du halo à partir d'Android 9 ; avant, couches transparentes superposées. */
private val realBlur = Build.VERSION.SDK_INT >= 28

/**
 * Pinceaux de halo, réutilisés : en créer un (et son flou) à chaque dessin de chaque bouton
 * sollicitait inutilement le ramasse-miettes pendant les défilements. Peu de combinaisons existent.
 */
private val haloPaints = HashMap<Triple<Int, Float, Float>, android.graphics.Paint>()

private fun haloPaint(color: Color, width: Float, blur: Float): android.graphics.Paint {
    val argb = color.toArgb()
    return haloPaints.getOrPut(Triple(argb, width, blur)) {
        android.graphics.Paint().apply {
            isAntiAlias = true
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = width
            strokeCap = android.graphics.Paint.Cap.ROUND
            strokeJoin = android.graphics.Paint.Join.ROUND
            this.color = argb
            maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
        }
    }
}

/** Tube néon rectangulaire arrondi : halo, tube coloré et cœur clair. */
private fun DrawScope.tube(
    color: Color,
    radius: Dp,
    glow: Float = 1f,
    fill: Color = Color.Transparent,
    halo: Dp = 7.dp
) {
    val s = 1.6.dp.toPx()
    val tl = Offset(s / 2, s / 2)
    val sz = Size(size.width - s, size.height - s)
    val cr = CornerRadius(radius.toPx())
    if (fill != Color.Transparent) drawRoundRect(fill, cornerRadius = cr)
    if (glow > 0f) {
        if (realBlur) {
            drawIntoCanvas {
                it.nativeCanvas.drawRoundRect(
                    tl.x, tl.y, tl.x + sz.width, tl.y + sz.height, cr.x, cr.y,
                    haloPaint(color.copy(alpha = (0.9f * glow).coerceAtMost(1f)), 3.dp.toPx(), halo.toPx())
                )
            }
        } else {
            for (i in 4 downTo 1) {
                drawRoundRect(color.copy(alpha = 0.07f * glow), tl, sz, cr, style = Stroke(i * halo.toPx() / 2))
            }
        }
    }
    drawRoundRect(color, tl, sz, cr, style = Stroke(s))
    if (glow > 0f) drawRoundRect(lerp(color, Color.White, 0.6f), tl, sz, cr, style = Stroke(s * 0.4f))
}

/** Tube néon droit (soulignement, barre de progression). */
private fun DrawScope.tubeLine(color: Color, start: Offset, end: Offset, width: Dp, glow: Float = 1f) {
    val w = width.toPx()
    if (glow > 0f) {
        if (realBlur) {
            drawIntoCanvas {
                it.nativeCanvas.drawLine(
                    start.x, start.y, end.x, end.y,
                    haloPaint(color.copy(alpha = (0.9f * glow).coerceAtMost(1f)), w * 1.5f, 6.dp.toPx())
                )
            }
        } else {
            for (i in 3 downTo 1) drawLine(color.copy(alpha = 0.1f * glow), start, end, w * (1 + i * 1.5f), StrokeCap.Round)
        }
    }
    drawLine(color, start, end, w, StrokeCap.Round)
    if (glow > 0f) drawLine(lerp(color, Color.White, 0.6f), start, end, w * 0.4f, StrokeCap.Round)
}

/** Tracé néon libre (motif géométrique de l'en-tête). */
private fun DrawScope.tubePath(color: Color, path: Path, width: Dp) {
    val w = width.toPx()
    if (realBlur) {
        drawIntoCanvas {
            it.nativeCanvas.drawPath(path.asAndroidPath(), haloPaint(color.copy(alpha = 0.9f), w * 1.5f, 5.dp.toPx()))
        }
    }
    drawPath(path, color, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, lerp(color, Color.White, 0.6f), style = Stroke(w * 0.4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Texte lumineux : halo de la couleur du texte. */
private fun glowText(color: Color, size: Int, italic: Boolean = false, weight: FontWeight = FontWeight.Bold) = TextStyle(
    color = color,
    fontSize = size.sp,
    fontWeight = weight,
    fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
    shadow = Shadow(color.copy(alpha = 0.9f), Offset.Zero, blurRadius = 18f)
)

/** Bloc d'ombre portée nette, décalé en bas à droite (effet « pop » façon série télé du début 90). */
private fun DrawScope.popShadow(color: Color, radius: Dp, offset: Dp) {
    val o = offset.toPx()
    drawRoundRect(color, Offset(o, o), size, CornerRadius(radius.toPx()))
}

/** Confettis géométriques façon Memphis, discrets, sur le fond (calculés une fois par taille). */
private class Confetti(val kind: Int, val x: Float, val y: Float, val rot: Float, val color: Color)

private fun Modifier.memphis(): Modifier = drawWithCache {
    val rnd = java.util.Random(1990)
    val cell = 110.dp.toPx()
    val palette = listOf(NeonPink, NeonCyan, NeonYellow, NeonLime)
    val w = size.width
    val h = size.height
    val items = buildList {
        var y = 0f
        while (y < h) {
            var x = 0f
            while (x < w) {
                if (rnd.nextFloat() < 0.5f) {
                    add(Confetti(rnd.nextInt(5), x + rnd.nextFloat() * cell, y + rnd.nextFloat() * cell,
                        rnd.nextFloat() * 360f, palette[rnd.nextInt(palette.size)]))
                }
                x += cell
            }
            y += cell
        }
    }
    val u = 9.dp.toPx()
    val sw = 2.dp.toPx()
    val squiggle = Path().apply {
        moveTo(-2 * u, 0f); lineTo(-u, -0.6f * u); lineTo(0f, 0f); lineTo(u, -0.6f * u); lineTo(2 * u, 0f)
    }
    val triangle = Path().apply { moveTo(-u, 0.7f * u); lineTo(0f, -0.9f * u); lineTo(u, 0.7f * u); close() }
    val line = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
    onDrawBehind {
        drawRect(NeonBg)
        items.forEach { c ->
            val col = c.color.copy(alpha = 0.2f)
            withTransform({ translate(c.x, c.y); rotate(c.rot, Offset.Zero) }) {
                when (c.kind) {
                    0 -> drawPath(squiggle, col, style = line)
                    1 -> drawPath(triangle, col, style = line)
                    2 -> drawCircle(col, 0.8f * u, Offset.Zero, style = line)
                    3 -> {
                        drawLine(col, Offset(-u, 0f), Offset(u, 0f), sw, StrokeCap.Round)
                        drawLine(col, Offset(0f, -u), Offset(0f, u), sw, StrokeCap.Round)
                    }
                    else -> for (i in 0..2) for (j in 0..2) drawCircle(col, 1.6.dp.toPx(), Offset(i * 0.8f * u, j * 0.8f * u))
                }
            }
        }
    }
}

/** Titre « pop » : penché, ombre portée nette d'une autre couleur, halo néon. */
@Composable
private fun PopTitle(text: String, color: Color, shadow: Color, size: Int, tilt: Float, modifier: Modifier = Modifier) {
    Box(modifier.rotate(tilt)) {
        Text(
            text,
            style = TextStyle(color = shadow, fontSize = size.sp, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.offset(x = 3.dp, y = 3.dp)
        )
        Text(
            text,
            style = glowText(color, size, italic = true, weight = FontWeight.Black),
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Composants
// ---------------------------------------------------------------------------------------------

@Composable
internal fun NeonWindow(
    title: String,
    modifier: Modifier,
    fill: Boolean,
    version: String?,
    onTheme: (() -> Unit)?,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier.memphis().padding(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.rotate(-6f)) {
                PopTitle("Mig", NeonPink, NeonYellow, 30, tilt = 0f)
                PopTitle("TV", NeonCyan, NeonPink, 30, tilt = 0f)
            }
            Spacer(Modifier.width(12.dp))
            // Petite touche géométrique début 90 : zigzag jaune et triangle cyan.
            Canvas(Modifier.size(width = 44.dp, height = 16.dp)) {
                val step = 6.dp.toPx()
                val zig = Path().apply {
                    var x = 2.dp.toPx()
                    var up = true
                    moveTo(x, size.height * 0.7f)
                    while (x + step < size.width * 0.62f) {
                        x += step
                        lineTo(x, if (up) size.height * 0.3f else size.height * 0.7f)
                        up = !up
                    }
                }
                tubePath(NeonYellow, zig, 1.6.dp)
                val tri = Path().apply {
                    moveTo(size.width * 0.74f, size.height * 0.8f)
                    lineTo(size.width * 0.86f, size.height * 0.2f)
                    lineTo(size.width * 0.98f, size.height * 0.8f)
                    close()
                }
                tubePath(NeonCyan, tri, 1.4.dp)
            }
            Spacer(Modifier.weight(1f))
            onTheme?.let { NeonButton("Thème", it, Modifier, enabled = true, compact = true) }
            version?.let {
                Text(
                    it, color = NeonSoft, fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        PopTitle(title, NeonYellow, NeonPink, 18, tilt = -2f, modifier = Modifier.padding(start = 4.dp))
        Spacer(Modifier.height(12.dp))
        Column(if (fill) Modifier.weight(1f) else Modifier, content = content)
    }
}

@Composable
internal fun NeonDialog(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(10.dp)
                .drawBehind {
                    popShadow(NeonCyan.copy(alpha = 0.55f), 16.dp, 7.dp)
                    tube(NeonPink, 16.dp, glow = 1f, fill = NeonPanel, halo = 10.dp)
                }
                .padding(20.dp)
        ) {
            PopTitle(title, NeonPink, NeonCyan, 20, tilt = -2f)
            Spacer(Modifier.height(16.dp))
            content()
        }
    }
}

@Composable
internal fun NeonButton(text: String, onClick: () -> Unit, modifier: Modifier, enabled: Boolean, compact: Boolean) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val color = if (enabled) NeonCyan else NeonLine
    Box(
        modifier
            .padding(3.dp) // place pour le halo
            .defaultMinSize(minHeight = if (compact) 32.dp else 44.dp)
            // Appuyé, le bouton « s'enfonce » dans son ombre portée rose.
            .offset(x = if (pressed) 3.dp else 0.dp, y = if (pressed) 3.dp else 0.dp)
            .drawBehind {
                if (enabled && !pressed) popShadow(NeonPink.copy(alpha = 0.75f), 12.dp, if (compact) 2.5.dp else 3.5.dp)
                tube(
                    color, 12.dp,
                    glow = when {
                        !enabled -> 0f
                        pressed -> 1.6f
                        compact -> 0.6f
                        else -> 1f
                    },
                    // Fond opaque : l'ombre portée ne doit pas transparaître sous le bouton.
                    fill = if (pressed) lerp(NeonPanel, NeonCyan, 0.25f) else NeonPanel,
                    halo = if (compact) 5.dp else 7.dp
                )
            }
            .clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = if (compact) 12.dp else 18.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            style = if (enabled) glowText(NeonCyan, if (compact) 13 else 15).copy(shadow = Shadow(NeonCyan, Offset.Zero, 10f))
            else TextStyle(color = NeonSoft, fontSize = if (compact) 13.sp else 15.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun NeonChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val source = remember { MutableInteractionSource() }
    Box(
        modifier
            .padding(vertical = 6.dp, horizontal = 2.dp) // place pour le halo dans la rangée
            .drawBehind {
                if (selected) popShadow(NeonCyan.copy(alpha = 0.7f), 16.dp, 2.5.dp)
                tube(
                    if (selected) NeonPink else NeonLine, 16.dp,
                    glow = if (selected) 1f else 0f,
                    fill = if (selected) lerp(NeonPanel, NeonPink, 0.2f) else NeonBg,
                    halo = 5.dp
                )
            }
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        Text(
            text,
            color = if (selected) NeonText else NeonSoft,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

@Composable
internal fun NeonField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier,
    placeholder: String,
    keyboardOptions: KeyboardOptions,
    visualTransformation: VisualTransformation,
    keyboardActions: KeyboardActions
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Column(modifier) {
        Text(label, color = if (focused) NeonYellow else NeonSoft, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(5.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(color = NeonText, fontSize = 15.sp),
            cursorBrush = SolidColor(NeonYellow),
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            visualTransformation = visualTransformation,
            interactionSource = source,
            modifier = Modifier.fillMaxWidth()
                .drawBehind {
                    tube(
                        if (focused) NeonYellow else NeonLine, 10.dp,
                        glow = if (focused) 0.7f else 0f, fill = NeonPanel, halo = 5.dp
                    )
                }
                .padding(horizontal = 12.dp, vertical = 11.dp),
            decorationBox = { inner ->
                Box {
                    if (value.isEmpty() && placeholder.isNotEmpty()) Text(placeholder, color = NeonSoft, fontSize = 15.sp)
                    inner()
                }
            }
        )
    }
}

@Composable
internal fun NeonCheck(checked: Boolean, label: String, onChange: (Boolean) -> Unit, modifier: Modifier) {
    val source = remember { MutableInteractionSource() }
    Row(
        modifier.clickable(interactionSource = source, indication = null) { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.padding(4.dp).size(22.dp).drawBehind {
                tube(
                    if (checked) NeonLime else NeonLine, 6.dp,
                    glow = if (checked) 1f else 0f, fill = NeonPanel, halo = 5.dp
                )
            },
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Box(Modifier.size(10.dp).drawBehind { drawRoundRect(NeonLime, cornerRadius = CornerRadius(2.dp.toPx())) })
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(label, color = NeonText, modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun NeonTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val source = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth()) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            Column(
                Modifier.weight(1f)
                    .clickable(interactionSource = source, indication = null) { onSelect(i) }
                    .padding(top = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (on) {
                    PopTitle(label, NeonPink, NeonYellow.copy(alpha = 0.8f), 15, tilt = -4f)
                } else {
                    Text(label, style = TextStyle(color = NeonSoft, fontSize = 15.sp), maxLines = 1)
                }
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier.fillMaxWidth().height(12.dp).drawBehind {
                        val y = size.height / 2
                        val pad = 10.dp.toPx()
                        if (on) tubeLine(NeonPink, Offset(pad, y), Offset(size.width - pad, y), 2.5.dp)
                        else drawLine(NeonLine, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                    }
                )
            }
        }
    }
}

/** Barre indéterminée : un tube lumineux, du jaune au rose, qui traverse une piste sombre. */
@Composable
internal fun NeonProgress(modifier: Modifier) {
    val transition = rememberInfiniteTransition(label = "progress")
    val p by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
        label = "progress"
    )
    Box(
        modifier.fillMaxWidth().height(14.dp).drawBehind {
            // Lu dans la phase de dessin : l'animation ne recompose rien.
            val y = size.height / 2
            val pad = 4.dp.toPx()
            drawLine(NeonLine, Offset(pad, y), Offset(size.width - pad, y), 4.dp.toPx(), StrokeCap.Round)
            val span = size.width - 2 * pad
            val block = span * 0.3f
            val left = (pad + (span + block) * p - block).coerceAtLeast(pad)
            val right = (pad + (span + block) * p).coerceAtMost(size.width - pad)
            if (right > left) tubeLine(lerp(NeonYellow, NeonPink, p), Offset(left, y), Offset(right, y), 3.dp)
        }
    )
}

@Composable
internal fun NeonSeparator() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF1E1836)))
}

internal fun Modifier.neonListBox(): Modifier =
    drawBehind { tube(NeonLine, 10.dp, glow = 0f, fill = NeonPanel) }.padding(2.dp)

/** Barre de lecture néon : piste mate, partie lue en tube rose, curseur jaune lumineux. */
internal fun DrawScope.neonSeekBar(fraction: Float, buffered: Float, dragging: Boolean) {
    val pad = 12.dp.toPx()
    val y = size.height / 2
    val w = size.width - 2 * pad
    drawLine(NeonLine, Offset(pad, y), Offset(pad + w, y), 4.dp.toPx(), StrokeCap.Round)
    if (buffered > 0f) {
        drawLine(NeonCyan.copy(alpha = 0.35f), Offset(pad, y), Offset(pad + w * buffered, y), 4.dp.toPx(), StrokeCap.Round)
    }
    if (fraction > 0f) tubeLine(NeonPink, Offset(pad, y), Offset(pad + w * fraction, y), 3.dp)
    val c = Offset(pad + w * fraction, y)
    val r = (if (dragging) 10.dp else 8.dp).toPx()
    if (realBlur) {
        drawIntoCanvas {
            it.nativeCanvas.drawCircle(c.x, c.y, r, haloPaint(NeonYellow.copy(alpha = 0.9f), 3.dp.toPx(), 7.dp.toPx()))
        }
    }
    drawCircle(NeonYellow, r, c)
    drawCircle(lerp(NeonYellow, Color.White, 0.6f), r * 0.45f, c)
}
