package fr.migtv.app

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Composants communs aux écrans : chacun se dessine selon l'habillage courant (Mig.skin).
// Les écrans n'utilisent que ces composants et `Text`.

/** Fenêtre principale ; [fill] fait occuper tout l'espace restant au contenu. */
@Composable
fun MigWindow(
    title: String,
    modifier: Modifier = Modifier,
    fill: Boolean = false,
    version: String? = null,
    onTheme: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) = when (Mig.skin) {
    Skin.WIN95 -> Win95Window(title, modifier, fill, version, onTheme, content)
    Skin.ORIGINAL -> OrigWindow(title, modifier, fill, version, onTheme, content)
    Skin.NEON -> NeonWindow(title, modifier, fill, version, onTheme, content)
}

@Composable
fun MigDialog(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) = when (Mig.skin) {
    Skin.WIN95 -> Win95Dialog(title, onDismiss, content)
    Skin.ORIGINAL -> OrigDialog(title, onDismiss, content)
    Skin.NEON -> NeonDialog(title, onDismiss, content)
}

@Composable
fun MigButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    compact: Boolean = false
) = when (Mig.skin) {
    Skin.WIN95 -> Win95Button(text, onClick, modifier, enabled, compact)
    Skin.ORIGINAL -> OrigButton(text, onClick, modifier, enabled, compact)
    Skin.NEON -> NeonButton(text, onClick, modifier, enabled, compact)
}

/** Choix exclusif dans une rangée (catégories). */
@Composable
fun MigChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) = when (Mig.skin) {
    Skin.WIN95 -> Win95Button(text, onClick, modifier, compact = true, latched = selected)
    Skin.ORIGINAL -> OrigChip(text, selected, onClick, modifier)
    Skin.NEON -> NeonChip(text, selected, onClick, modifier)
}

@Composable
fun MigField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardActions: KeyboardActions = KeyboardActions.Default
) = when (Mig.skin) {
    Skin.WIN95 -> Win95Field(value, onValueChange, label, modifier, placeholder, keyboardOptions, visualTransformation, keyboardActions)
    Skin.ORIGINAL -> OrigField(value, onValueChange, label, modifier, placeholder, keyboardOptions, visualTransformation, keyboardActions)
    Skin.NEON -> NeonField(value, onValueChange, label, modifier, placeholder, keyboardOptions, visualTransformation, keyboardActions)
}

@Composable
fun MigCheck(checked: Boolean, label: String, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) =
    when (Mig.skin) {
        Skin.WIN95 -> Win95Check(checked, label, onChange, modifier)
        Skin.ORIGINAL -> OrigCheck(checked, label, onChange, modifier)
        Skin.NEON -> NeonCheck(checked, label, onChange, modifier)
    }

@Composable
fun MigTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) = when (Mig.skin) {
    Skin.WIN95 -> Win95Tabs(labels, selected, onSelect)
    Skin.ORIGINAL -> OrigTabs(labels, selected, onSelect)
    Skin.NEON -> NeonTabs(labels, selected, onSelect)
}

/** Progression indéterminée. */
@Composable
fun MigProgress(modifier: Modifier = Modifier) = when (Mig.skin) {
    Skin.WIN95 -> Win95Progress(modifier)
    Skin.ORIGINAL -> OrigProgress(modifier)
    Skin.NEON -> NeonProgress(modifier)
}

/** Liseré de séparation d'une liste. */
@Composable
fun MigSeparator() = when (Mig.skin) {
    Skin.WIN95 -> Win95Separator()
    Skin.ORIGINAL -> OrigSeparator()
    Skin.NEON -> NeonSeparator()
}

/** Cadre d'une liste (boîte en creux, filet néon, ou rien). */
@Composable
fun Modifier.listBox(): Modifier = when (Mig.skin) {
    Skin.WIN95 -> bevel(raised = false, fill = Hilite).padding(2.dp)
    Skin.ORIGINAL -> this
    Skin.NEON -> neonListBox()
}

/** 3725000 -> « 1:02:05 », 65000 -> « 1:05 ». */
internal fun clockText(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/**
 * Barre de lecture d'un film : toucher ou glisser le curseur pour choisir le moment.
 * Pendant le glissement, seule l'heure visée change ; le saut part au relâchement.
 * [bufferedMs] : partie déjà disponible (conversion), dessinée plus claire ; 0 si sans objet.
 */
@Composable
fun MigSeekBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    if (durationMs <= 0) return
    val skin = Mig.skin
    val seek by rememberUpdatedState(onSeek)
    val duration by rememberUpdatedState(durationMs)
    var drag by remember { mutableStateOf<Float?>(null) }
    val fraction = drag ?: (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
    val buffered = (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f)

    Column(modifier) {
        Box(
            Modifier.fillMaxWidth().height(36.dp)
                .pointerInput(Unit) {
                    detectTapGestures { o -> seek(((o.x / size.width).coerceIn(0f, 1f) * duration).toLong()) }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { o -> drag = (o.x / size.width).coerceIn(0f, 1f) },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            drag = (change.position.x / size.width).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            drag?.let { seek((it * duration).toLong()) }
                            drag = null
                        },
                        onDragCancel = { drag = null }
                    )
                }
                .drawBehind {
                    when (skin) {
                        Skin.WIN95 -> win95SeekBar(fraction, buffered)
                        Skin.ORIGINAL -> origSeekBar(fraction, buffered)
                        Skin.NEON -> neonSeekBar(fraction, buffered, drag != null)
                    }
                }
        )
        Row(Modifier.fillMaxWidth()) {
            Text(
                clockText((fraction * durationMs).toLong()),
                color = if (drag != null) Mig.colors.accent else Mig.colors.text,
                fontSize = 13.sp,
                fontWeight = if (drag != null) FontWeight.Bold else FontWeight.Normal
            )
            Spacer(Modifier.weight(1f))
            Text(clockText(durationMs), color = Mig.colors.soft, fontSize = 13.sp)
        }
    }
}

/** Dialogue de choix du thème. */
@Composable
fun ThemePicker(current: Skin, onPick: (Skin) -> Unit, rich: Boolean, onRich: (Boolean) -> Unit, onTv: () -> Unit, onDismiss: () -> Unit) {
    MigDialog("Thème", onDismiss) {
        Skin.entries.forEach { s ->
            MigCheck(s == current, s.label, { onPick(s) }, Modifier.padding(vertical = 8.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text("Affichage du catalogue", fontWeight = FontWeight.Bold)
        MigCheck(!rich, "Simple : listes de texte", { onRich(false) }, Modifier.padding(vertical = 8.dp))
        MigCheck(rich, "Riche : logos, affiches, guide TV", { onRich(true) }, Modifier.padding(vertical = 8.dp))
        Text(
            "L'affichage riche télécharge les images et le programme des chaînes visibles : plus de données et de batterie.",
            color = Mig.colors.soft, fontSize = 12.sp
        )
        Row(Modifier.padding(top = 10.dp)) {
            MigButton("Fermer", onClick = onDismiss)
            Spacer(Modifier.width(8.dp))
            MigButton("Interface TV", onClick = onTv)
        }
    }
}
