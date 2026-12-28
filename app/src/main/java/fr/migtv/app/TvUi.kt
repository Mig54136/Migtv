package fr.migtv.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Composants de l'interface Android TV : tout se pilote au pavé directionnel, l'élément visé est
// rempli avec la couleur d'accent du thème. Les composants tactiles de Ui.kt n'affichent pas le focus.

private val TvShape = RoundedCornerShape(8.dp)

/** Texte lisible sur la couleur d'accent. */
private val Palette.onAccent: Color get() = if (dark) background else Color.White

/** Surface cliquable à la télécommande ; le texte sans couleur explicite s'adapte au focus. */
@Composable
fun TvSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    requester: FocusRequester? = null,
    onFocus: () -> Unit = {},
    content: @Composable BoxScope.() -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val noRipple = remember { MutableInteractionSource() }
    val c = Mig.colors
    Box(
        modifier
            .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
            .onFocusChanged { if (it.isFocused && !focused) onFocus(); focused = it.isFocused }
            .background(if (focused) c.accent else if (selected) c.surface else Color.Transparent, TvShape)
            .border(2.dp, if (focused || selected) c.accent else Color.Transparent, TvShape)
            .clickable(interactionSource = noRipple, indication = null, onClick = onClick),
        contentAlignment = Alignment.CenterStart
    ) {
        CompositionLocalProvider(LocalContentColor provides if (focused) c.onAccent else c.text) { content() }
    }
}

/** Texte secondaire : suit la couleur du contenu, atténuée. */
@Composable
fun TvSoftText(text: String, modifier: Modifier = Modifier, maxLines: Int = 1) = Text(
    text, color = LocalContentColor.current.copy(alpha = 0.75f), fontSize = 14.sp,
    maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = modifier
)

@Composable
fun TvButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    requester: FocusRequester? = null
) = TvSurface(onClick, modifier, selected, requester) {
    Text(
        text, fontSize = 17.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
    )
}

/**
 * Champ de saisie : OK l'ouvre (le clavier n'apparaît donc pas en passant dessus),
 * la touche de validation du clavier le referme et appelle [onDone].
 */
@Composable
fun TvField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Done,
    requester: FocusRequester = remember { FocusRequester() },
    onDone: () -> Unit = {}
) {
    var editing by remember { mutableStateOf(false) }
    var refocus by remember { mutableStateOf(false) }
    val c = Mig.colors

    Column(modifier) {
        Text(label, color = c.soft, fontSize = 14.sp)
        Spacer(Modifier.height(4.dp))
        if (editing) {
            val input = remember { FocusRequester() }
            val keyboard = LocalSoftwareKeyboardController.current
            var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
            var had by remember { mutableStateOf(false) }
            fun close() { editing = false; refocus = true }
            BackHandler { close() }
            LaunchedEffect(Unit) { input.requestFocus(); keyboard?.show() }
            BasicTextField(
                value = field,
                onValueChange = { field = it; if (it.text != value) onValueChange(it.text) },
                singleLine = true,
                textStyle = TextStyle(color = c.text, fontSize = 18.sp),
                cursorBrush = SolidColor(c.accent),
                visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (password) KeyboardType.Password else keyboardType, imeAction = imeAction
                ),
                keyboardActions = KeyboardActions(onAny = { keyboard?.hide(); close(); onDone() }),
                modifier = Modifier.fillMaxWidth().focusRequester(input)
                    .onFocusChanged { if (it.isFocused) had = true else if (had) editing = false }
                    .background(c.surface, TvShape).border(2.dp, c.accent, TvShape).padding(12.dp)
            )
        } else {
            LaunchedEffect(Unit) {
                if (refocus) { refocus = false; runCatching { requester.requestFocus() } }
            }
            Box(Modifier.background(c.surface, TvShape)) {
                TvSurface({ editing = true }, Modifier.fillMaxWidth(), requester = requester) {
                    val shown = if (password) "•".repeat(value.length) else value
                    Text(
                        shown.ifEmpty { placeholder }, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = LocalContentColor.current.copy(alpha = if (value.isEmpty()) 0.6f else 1f),
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }
    }
}
