package fr.migtv.app

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

// Le plastique teinté de la fin des années 90 inspire les coques et les boutons.
// Le catalogue garde un fond mat pour que les titres restent faciles à parcourir.
private val HousingShape = RoundedCornerShape(14.dp)
private val ControlShape = RoundedCornerShape(8.dp)
private val CapsuleShape = RoundedCornerShape(percent = 50)
private val TintedPlastic = Brush.verticalGradient(
    0f to NeonGloss, 0.46f to NeonShell, 0.49f to NeonShellShade, 1f to NeonPanel
)

@Composable
internal fun NeonWindow(
    title: String,
    modifier: Modifier,
    fill: Boolean,
    version: String?,
    onTheme: (() -> Unit)?,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier.background(NeonBg).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Column(
            Modifier.fillMaxWidth().background(TintedPlastic, HousingShape)
                .border(1.dp, NeonEdge, HousingShape).padding(10.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "MigTV", Modifier.weight(1f), color = NeonText,
                    fontWeight = FontWeight.Black, fontSize = 23.sp
                )
                version?.let { Text(it, color = NeonSoft, fontSize = 12.sp) }
                onTheme?.let { NeonButton("Thème", it, Modifier, enabled = true, compact = true) }
            }
            Text(
                title, color = NeonAqua, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(10.dp))
        Column(if (fill) Modifier.weight(1f) else Modifier, content = content)
    }
}

@Composable
internal fun NeonDialog(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().clip(HousingShape).background(NeonPanel)
                .border(1.dp, NeonEdge, HousingShape)
        ) {
            Text(
                title, Modifier.fillMaxWidth().background(TintedPlastic)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                color = NeonText, fontSize = 17.sp, fontWeight = FontWeight.Bold
            )
            Column(Modifier.padding(16.dp), content = content)
        }
    }
}

@Composable
internal fun NeonButton(text: String, onClick: () -> Unit, modifier: Modifier, enabled: Boolean, compact: Boolean) {
    Box(
        modifier.widthIn(min = if (compact) 0.dp else 44.dp)
            .heightIn(min = if (compact) 34.dp else 44.dp)
            .clip(CapsuleShape)
            .background(if (enabled) TintedPlastic else SolidColor(NeonPanel))
            .border(1.dp, if (enabled) NeonEdge else NeonDivider, CapsuleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (compact) 10.dp else 16.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text, color = if (enabled) NeonText else NeonSoft,
            fontWeight = FontWeight.SemiBold, fontSize = if (compact) 12.sp else 14.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun NeonChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Box(
        modifier.heightIn(min = 34.dp).clip(CapsuleShape)
            .background(if (selected) NeonAqua else NeonPanel)
            .border(1.dp, if (selected) NeonAqua else NeonEdge, CapsuleShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text, color = if (selected) NeonBg else NeonSoft,
            fontSize = 13.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis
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
    visualTransformation: VisualTransformation
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Column(modifier) {
        Text(label, color = if (focused) NeonAqua else NeonSoft, fontSize = 13.sp)
        Spacer(Modifier.height(4.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(color = NeonText, fontSize = 15.sp),
            cursorBrush = SolidColor(NeonAqua),
            keyboardOptions = keyboardOptions,
            visualTransformation = visualTransformation,
            interactionSource = source,
            decorationBox = { inner ->
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp)
                        .background(NeonInset, ControlShape)
                        .border(if (focused) 2.dp else 1.dp, if (focused) NeonAqua else NeonEdge, ControlShape)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) {
                        Text(placeholder, color = NeonSoft, fontSize = 15.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    inner()
                }
            }
        )
    }
}

@Composable
internal fun NeonCheck(checked: Boolean, label: String, onChange: (Boolean) -> Unit, modifier: Modifier) {
    val switchThumb = if (checked) NeonBg else NeonSoft
    Row(
        modifier.heightIn(min = 44.dp)
            .clip(ControlShape)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(width = 38.dp, height = 22.dp)
                .background(if (checked) NeonAqua else NeonInset, CapsuleShape)
                .border(1.dp, if (checked) NeonAqua else NeonEdge, CapsuleShape)
                .padding(4.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
        ) {
            Box(Modifier.size(14.dp).background(switchThumb, CapsuleShape))
        }
        Text(label, color = NeonText, modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun NeonTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(NeonInset, ControlShape)
            .border(1.dp, NeonDivider, ControlShape).padding(3.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        labels.forEachIndexed { index, label ->
            val active = index == selected
            Box(
                Modifier.weight(1f).heightIn(min = 42.dp).clip(ControlShape)
                    .background(if (active) NeonAqua else NeonPanel)
                    .selectable(selected = active, role = Role.Tab, onClick = { onSelect(index) })
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label, color = if (active) NeonBg else NeonText, fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Le segment traverse la piste à l'intérieur de la capsule. */
@Composable
internal fun NeonProgress(modifier: Modifier) {
    val transition = rememberInfiniteTransition(label = "chargement")
    val position by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing)),
        label = "segment"
    )
    Box(
        modifier.fillMaxWidth().height(6.dp).clip(CapsuleShape).background(NeonDivider)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate }
            .drawBehind {
                val segmentWidth = size.width * 0.25f
                val left = (size.width + segmentWidth) * position - segmentWidth
                drawRect(NeonAqua, Offset(left, 0f), Size(segmentWidth, size.height))
            }
    )
}

@Composable
internal fun NeonSeparator() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(NeonDivider))
}

internal fun Modifier.neonListBox(): Modifier =
    clip(ControlShape).background(NeonPanel).border(1.dp, NeonDivider, ControlShape).padding(1.dp)
