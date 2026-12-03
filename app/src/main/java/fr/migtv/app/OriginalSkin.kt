package fr.migtv.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

// Habillage d'origine (v0.2-0.3) : Material 3 sombre, bleu nuit, sarcelle, coins arrondis.

@Composable
internal fun OrigWindow(
    title: String,
    modifier: Modifier,
    fill: Boolean,
    version: String?,
    onTheme: (() -> Unit)?,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier.background(Navy).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("MIG", color = Cream, fontSize = 27.sp)
            Text("TV", color = Teal, fontSize = 27.sp)
            Spacer(Modifier.weight(1f))
            onTheme?.let { TextButton(onClick = it) { Text("Thème") } }
            version?.let { Text(it, color = Cream.copy(alpha = 0.6f)) }
        }
        Spacer(Modifier.height(12.dp))
        Text(title, color = Cream, fontSize = 23.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(12.dp))
        Column(if (fill) Modifier.weight(1f) else Modifier, content = content)
    }
}

@Composable
internal fun OrigDialog(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(24.dp)).padding(24.dp)) {
            Text(title, color = Cream, fontSize = 20.sp)
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

@Composable
internal fun OrigButton(text: String, onClick: () -> Unit, modifier: Modifier, enabled: Boolean, compact: Boolean) {
    if (compact) {
        TextButton(onClick = onClick, modifier = modifier, enabled = enabled) { Text(text, maxLines = 1) }
    } else {
        Button(onClick = onClick, modifier = modifier, enabled = enabled, shape = RoundedCornerShape(10.dp)) {
            Text(text, maxLines = 1)
        }
    }
}

@Composable
internal fun OrigChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Text(
        text,
        color = if (selected) Navy else Cream,
        maxLines = 1,
        modifier = modifier
            .background(if (selected) Teal else Panel, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    )
}

@Composable
internal fun OrigField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier,
    placeholder: String,
    keyboardOptions: KeyboardOptions,
    visualTransformation: VisualTransformation,
    keyboardActions: KeyboardActions
) {
    OutlinedTextField(
        value = value, onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = if (placeholder.isNotEmpty()) ({ Text(placeholder) }) else null,
        singleLine = true,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        visualTransformation = visualTransformation,
        modifier = modifier
    )
}

@Composable
internal fun OrigCheck(checked: Boolean, label: String, onChange: (Boolean) -> Unit, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Cream, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
internal fun OrigTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    TabRow(selectedTabIndex = selected, containerColor = Navy, contentColor = Teal) {
        labels.forEachIndexed { i, label ->
            Tab(selected = selected == i, onClick = { onSelect(i) }, text = { Text(label) })
        }
    }
}

@Composable
internal fun OrigProgress(modifier: Modifier) {
    LinearProgressIndicator(modifier.fillMaxWidth())
}

@Composable
internal fun OrigSeparator() {
    HorizontalDivider(color = Panel)
}

/** Barre de lecture d'origine : piste arrondie, partie lue sarcelle, curseur rond. */
internal fun DrawScope.origSeekBar(fraction: Float, buffered: Float) {
    val pad = 10.dp.toPx()
    val y = size.height / 2
    val w = size.width - 2 * pad
    val t = 4.dp.toPx()
    drawLine(Panel, Offset(pad, y), Offset(pad + w, y), t, StrokeCap.Round)
    if (buffered > 0f) drawLine(Teal.copy(alpha = 0.35f), Offset(pad, y), Offset(pad + w * buffered, y), t, StrokeCap.Round)
    drawLine(Teal, Offset(pad, y), Offset(pad + w * fraction, y), t, StrokeCap.Round)
    drawCircle(Teal, 8.dp.toPx(), Offset(pad + w * fraction, y))
}
