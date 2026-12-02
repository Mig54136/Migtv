package fr.migtv.app

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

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
    visualTransformation: VisualTransformation = VisualTransformation.None
) = when (Mig.skin) {
    Skin.WIN95 -> Win95Field(value, onValueChange, label, modifier, placeholder, keyboardOptions, visualTransformation)
    Skin.ORIGINAL -> OrigField(value, onValueChange, label, modifier, placeholder, keyboardOptions, visualTransformation)
    Skin.NEON -> NeonField(value, onValueChange, label, modifier, placeholder, keyboardOptions, visualTransformation)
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

/** Dialogue de choix du thème. */
@Composable
fun ThemePicker(current: Skin, onPick: (Skin) -> Unit, onDismiss: () -> Unit) {
    MigDialog("Thème", onDismiss) {
        Skin.entries.forEach { s ->
            MigCheck(s == current, s.label, { onPick(s) }, Modifier.padding(vertical = 8.dp))
        }
        MigButton("Fermer", onClick = onDismiss, modifier = Modifier.padding(top = 10.dp))
    }
}
