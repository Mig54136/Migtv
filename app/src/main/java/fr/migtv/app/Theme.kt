package fr.migtv.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp

/** Habillages proposés par le sélecteur de thème. */
enum class Skin(val label: String) {
    NEON("Indigo translucide"),
    WIN95("Windows 95"),
    ORIGINAL("Origine (sombre)");

    companion object {
        fun from(name: String?): Skin = entries.firstOrNull { it.name == name } ?: NEON
    }
}

/** Couleurs communes utilisées par les écrans, quel que soit l'habillage. */
@Immutable
data class Palette(
    val background: Color,
    val surface: Color,
    val text: Color,
    val soft: Color,
    val accent: Color,
    val error: Color,
    val dark: Boolean
)

// Windows 95 : gris de fenêtre, biseaux, barre de titre bleu marine.
internal val Face = Color(0xFFC0C0C0)
internal val Hilite = Color(0xFFFFFFFF)
internal val Light = Color(0xFFDFDFDF)
internal val Shadow = Color(0xFF808080)
internal val DarkShadow = Color(0xFF000000)
internal val TitleBlue = Color(0xFF000080)
internal val Ink = Color(0xFF000000)
internal val InkSoft = Color(0xFF404040)
internal val ErrorRed = Color(0xFF800000)

// Origine : bleu nuit, sarcelle, crème.
internal val Navy = Color(0xFF171B26)
internal val Panel = Color(0xFF252B38)
internal val Teal = Color(0xFF8BBDB6)
internal val Cream = Color(0xFFF1F0E9)

// Indigo translucide : coque violette, surfaces mates et accent aquatique.
internal val NeonBg = Color(0xFF202043)
internal val NeonPanel = Color(0xFF2C2C53)
internal val NeonInset = Color(0xFF242444)
internal val NeonDivider = Color(0xFF484970)
internal val NeonEdge = Color(0xFF8A8AB6)
internal val NeonText = Color(0xFFF9F7FF)
internal val NeonSoft = Color(0xFFE0DDF4)
internal val NeonGloss = Color(0xFF5C5790)
internal val NeonShell = Color(0xFF484478)
internal val NeonShellShade = Color(0xFF3D396A)
internal val NeonAqua = Color(0xFF92E8DB)
internal val NeonRed = Color(0xFFFFADB8)

fun Skin.palette(): Palette = when (this) {
    Skin.WIN95 -> Palette(Face, Face, Ink, InkSoft, TitleBlue, ErrorRed, dark = false)
    Skin.ORIGINAL -> Palette(Navy, Panel, Cream, Color(0xFFBDBDBD), Teal, Color(0xFFE57373), dark = true)
    Skin.NEON -> Palette(NeonBg, NeonPanel, NeonText, NeonSoft, NeonAqua, NeonRed, dark = true)
}

val LocalSkin = staticCompositionLocalOf { Skin.NEON }
val LocalPalette = staticCompositionLocalOf { Skin.NEON.palette() }

/** Accès au thème courant : `Mig.skin`, `Mig.colors`. */
object Mig {
    val skin: Skin @Composable @ReadOnlyComposable get() = LocalSkin.current
    val colors: Palette @Composable @ReadOnlyComposable get() = LocalPalette.current
}

@Composable
fun MigTheme(skin: Skin, content: @Composable () -> Unit) {
    val p = skin.palette()
    val scheme = if (p.dark) {
        darkColorScheme(
            primary = p.accent, onPrimary = p.background,
            background = p.background, onBackground = p.text,
            surface = p.surface, onSurface = p.text
        )
    } else {
        lightColorScheme(
            primary = p.accent, onPrimary = Hilite,
            background = p.background, onBackground = p.text,
            surface = p.surface, onSurface = p.text
        )
    }
    CompositionLocalProvider(LocalSkin provides skin, LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme) {
            Surface(color = p.background, contentColor = p.text) {
                ProvideTextStyle(TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp), content)
            }
        }
    }
}
