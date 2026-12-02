package fr.migtv.app

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

// Habillage « néon fin 90 » : fond presque noir, filets fluo fins et légèrement lumineux,
// titres en monospace. Un seul accent par élément pour rester sobre.

/** Style de texte lumineux (halo de la couleur du texte). */
private fun glow(color: Color, size: Int, bold: Boolean = true) = TextStyle(
    color = color,
    fontFamily = FontFamily.Monospace,
    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
    fontSize = size.sp,
    letterSpacing = 2.sp,
    shadow = Shadow(color.copy(alpha = 0.8f), Offset.Zero, blurRadius = 14f)
)

/** Bordure fine, avec un halo diffus quand [glow] est vrai. */
private fun Modifier.neonBorder(
    color: Color,
    glow: Boolean = true,
    fill: Color = Color.Transparent,
    radius: Dp = 3.dp
): Modifier = drawBehind {
    val r = CornerRadius(radius.toPx())
    if (fill != Color.Transparent) drawRoundRect(fill, cornerRadius = r)
    if (glow) {
        for (i in 3 downTo 1) {
            drawRoundRect(color.copy(alpha = 0.06f), cornerRadius = r, style = Stroke(i * 2.5f.dp.toPx()))
        }
    }
    val s = 1.dp.toPx()
    drawRoundRect(
        color, topLeft = Offset(s / 2, s / 2), size = Size(size.width - s, size.height - s),
        cornerRadius = r, style = Stroke(s)
    )
}

@Composable
internal fun NeonWindow(
    title: String,
    modifier: Modifier,
    fill: Boolean,
    version: String?,
    onTheme: (() -> Unit)?,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier.background(NeonBg).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("MIG", style = glow(NeonCyan, 24))
            Text("TV", style = glow(NeonPink, 24))
            Spacer(Modifier.weight(1f))
            onTheme?.let { NeonButton("Thème", it, Modifier, enabled = true, compact = true) }
            version?.let {
                Text(it, color = NeonSoft, fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                    modifier = Modifier.padding(start = 10.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier.fillMaxWidth().height(1.dp)
                .background(Brush.horizontalGradient(listOf(NeonCyan, NeonPink, Color.Transparent)))
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "> " + title.uppercase(),
            color = NeonLime, fontFamily = FontFamily.Monospace, fontSize = 13.sp, letterSpacing = 2.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(10.dp))
        Column(if (fill) Modifier.weight(1f) else Modifier, content = content)
    }
}

@Composable
internal fun NeonDialog(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().neonBorder(NeonPink, fill = NeonPanel).padding(18.dp)) {
            Text(title.uppercase(), style = glow(NeonPink, 15))
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

@Composable
internal fun NeonButton(text: String, onClick: () -> Unit, modifier: Modifier, enabled: Boolean, compact: Boolean) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        modifier
            .defaultMinSize(minHeight = if (compact) 30.dp else 42.dp)
            .neonBorder(
                if (enabled) NeonCyan else NeonLine,
                glow = enabled,
                fill = if (pressed) NeonCyan.copy(alpha = 0.18f) else Color.Transparent
            )
            .clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = if (compact) 10.dp else 16.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text.uppercase(),
            color = if (enabled) NeonCyan else NeonSoft,
            fontFamily = FontFamily.Monospace,
            fontSize = if (compact) 12.sp else 13.sp,
            letterSpacing = 1.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun NeonChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val source = remember { MutableInteractionSource() }
    Text(
        text,
        color = if (selected) NeonText else NeonSoft,
        fontSize = 13.sp,
        maxLines = 1,
        modifier = modifier
            .neonBorder(
                if (selected) NeonPink else NeonLine,
                glow = selected,
                fill = if (selected) NeonPink.copy(alpha = 0.15f) else Color.Transparent,
                radius = 14.dp
            )
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    )
}

@Composable
internal fun NeonField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier,
    placeholder: String,
    keyboardOptions: KeyboardOptions,
    visualTransformation: VisualTransformation
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Column(modifier) {
        Text(
            label.uppercase(),
            color = if (focused) NeonCyan else NeonSoft,
            fontFamily = FontFamily.Monospace, fontSize = 11.sp, letterSpacing = 1.5.sp
        )
        Spacer(Modifier.height(4.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(color = NeonText, fontSize = 15.sp),
            cursorBrush = SolidColor(NeonCyan),
            keyboardOptions = keyboardOptions,
            visualTransformation = visualTransformation,
            interactionSource = source,
            modifier = Modifier.fillMaxWidth()
                .neonBorder(if (focused) NeonCyan else NeonLine, glow = focused, fill = NeonPanel)
                .padding(horizontal = 10.dp, vertical = 10.dp),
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
            Modifier.size(20.dp).neonBorder(if (checked) NeonLime else NeonLine, glow = checked, fill = NeonPanel),
            contentAlignment = Alignment.Center
        ) {
            if (checked) Box(Modifier.size(10.dp).background(NeonLime))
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
                Text(
                    label.uppercase(),
                    style = if (on) glow(NeonText, 13).copy(shadow = Shadow(NeonPink, Offset.Zero, 14f))
                    else TextStyle(color = NeonSoft, fontFamily = FontFamily.Monospace, fontSize = 13.sp, letterSpacing = 2.sp),
                    maxLines = 1
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier.fillMaxWidth().height(if (on) 2.dp else 1.dp)
                        .background(if (on) NeonPink else NeonLine)
                )
            }
        }
    }
}

/** Barre indéterminée : un trait dégradé cyan → magenta qui traverse une piste sombre. */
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
        modifier.fillMaxWidth().height(3.dp).background(NeonLine).drawBehind {
            val block = size.width * 0.3f
            val left = ((size.width + block) * p - block).coerceAtLeast(0f)
            val right = ((size.width + block) * p).coerceAtMost(size.width)
            if (right > left) {
                drawRect(
                    Brush.horizontalGradient(listOf(NeonCyan, NeonPink), startX = left, endX = right),
                    Offset(left, 0f), Size(right - left, size.height)
                )
            }
        }
    )
}

@Composable
internal fun NeonSeparator() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF1C1A2A)))
}

internal fun Modifier.neonListBox(): Modifier = neonBorder(NeonLine, glow = false, fill = NeonPanel).padding(1.dp)
