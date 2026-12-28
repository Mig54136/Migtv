package fr.migtv.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Affichage riche du catalogue : logos et guide des programmes pour les chaînes, affiches pour
// les films et séries. Plus de données (une image par entrée visible, une requête EPG par chaîne).

private val hourFormat = SimpleDateFormat("HH:mm", Locale.FRANCE)
internal fun hour(ms: Long) = hourFormat.format(Date(ms))

/** Heure courante, rafraîchie chaque minute (avancement des émissions). */
@Composable
internal fun nowMinute(): Long = produceState(System.currentTimeMillis()) {
    while (true) {
        delay(60_000 - System.currentTimeMillis() % 60_000)
        value = System.currentTimeMillis()
    }
}.value

/** Image distante ; tant qu'elle n'est pas affichée (absente, en chargement, en erreur), le texte de repli. */
@Composable
internal fun RemoteImage(url: String?, fallback: String, crop: Boolean, modifier: Modifier) {
    var loaded by remember(url) { mutableStateOf(false) }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (!loaded) {
            Text(
                fallback, color = Mig.colors.soft, fontSize = 11.sp, textAlign = TextAlign.Center,
                maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(4.dp)
            )
        }
        if (url != null) {
            AsyncImage(
                model = url, contentDescription = null,
                contentScale = if (crop) ContentScale.Crop else ContentScale.Fit,
                onSuccess = { loaded = true },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/** Initiales d'une chaîne sans logo : « France 2 HD » -> « F2 ». */
internal fun initials(name: String): String =
    name.split(' ', '-', '|', ':').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }

@Composable
fun RichChannelList(entries: List<Entry>, epg: EpgCache, onPlay: (Entry) -> Unit, modifier: Modifier = Modifier) {
    val noRipple = remember { MutableInteractionSource() }
    val now = nowMinute()
    var guideOf by remember { mutableStateOf<Entry?>(null) }

    LazyColumn(modifier.listBox()) {
        items(entries) { e ->
            val id = remember(e.url) { Xtream.streamId(e.url) }
            // Guide demandé seulement pour les chaînes qui restent à l'écran (le défilement annule l'attente).
            if (id != null) LaunchedEffect(id) { delay(350); epg.request(id) }
            val progs = id?.let { epg[it] }.orEmpty().filter { it.endMs > now }
            val current = progs.firstOrNull()?.takeIf { it.startMs <= now }
            val next = progs.firstOrNull { it.startMs > now }

            Row(
                Modifier.fillMaxWidth()
                    .clickable(interactionSource = noRipple, indication = null) { onPlay(e) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RemoteImage(
                    e.logo, initials(e.name), crop = false,
                    Modifier.size(width = 64.dp, height = 44.dp).background(Mig.colors.surface)
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(e.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (current != null) {
                        Text(
                            "${hour(current.startMs)} ${current.title}",
                            color = Mig.colors.accent, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        ProgressLine((now - current.startMs).toFloat() / (current.endMs - current.startMs))
                    }
                    if (next != null) {
                        Text(
                            "${hour(next.startMs)} ${next.title}",
                            color = Mig.colors.soft, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (current == null && next == null) {
                        Text(e.group, color = Mig.colors.soft, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (progs.isNotEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    MigButton("Guide", onClick = { guideOf = e }, compact = true)
                }
            }
            MigSeparator()
        }
    }

    guideOf?.let { e ->
        GuideDialog(e, Xtream.streamId(e.url)?.let { epg[it] }.orEmpty(), now, onPlay = { guideOf = null; onPlay(e) }) {
            guideOf = null
        }
    }
}

/** Avancement de l'émission en cours. */
@Composable
internal fun ProgressLine(fraction: Float) {
    Box(Modifier.padding(vertical = 3.dp).fillMaxWidth().height(3.dp).background(Mig.colors.soft.copy(alpha = 0.3f))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(Mig.colors.accent))
    }
}

@Composable
private fun GuideDialog(e: Entry, progs: List<Programme>, now: Long, onPlay: () -> Unit, onDismiss: () -> Unit) {
    MigDialog(e.name, onDismiss) {
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            progs.filter { it.endMs > now }.forEach { p ->
                val live = p.startMs <= now
                Text(
                    "${hour(p.startMs)} – ${hour(p.endMs)}${if (live) "  (en cours)" else ""}",
                    color = if (live) Mig.colors.accent else Mig.colors.soft, fontSize = 12.sp
                )
                Text(p.title, fontWeight = FontWeight.Bold)
                if (p.description.isNotEmpty()) {
                    Text(p.description, color = Mig.colors.soft, fontSize = 12.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(10.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End) {
            MigButton("Regarder", onClick = onPlay)
            Spacer(Modifier.width(8.dp))
            MigButton("Fermer", onClick = onDismiss)
        }
    }
}

/** Films et séries : grille d'affiches. */
@Composable
fun PosterGrid(entries: List<Entry>, onPlay: (Entry) -> Unit, modifier: Modifier = Modifier) {
    val noRipple = remember { MutableInteractionSource() }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(104.dp),
        modifier = modifier.listBox(),
        contentPadding = PaddingValues(6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(entries) { e ->
            Column(Modifier.clickable(interactionSource = noRipple, indication = null) { onPlay(e) }) {
                RemoteImage(
                    e.logo, e.name, crop = true,
                    Modifier.fillMaxWidth().aspectRatio(2f / 3f).background(Mig.colors.surface)
                )
                Spacer(Modifier.height(4.dp))
                Text(e.name, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
