package fr.migtv.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun StartingScreen() {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
        Text("Chargement…")
        Spacer(Modifier.height(8.dp))
        MigProgress()
    }
}

@Composable
fun ProfilesScreen(vm: CatalogViewModel) {
    var toDelete by remember { mutableStateOf<Profile?>(null) }
    val noRipple = remember { MutableInteractionSource() }

    Column(Modifier.fillMaxSize()) {
        if (vm.loading) {
            MigProgress()
            Spacer(Modifier.height(8.dp))
        }
        vm.error?.let {
            Text(it, color = Mig.colors.error)
            Spacer(Modifier.height(8.dp))
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().listBox()) {
            items(vm.profiles) { p ->
                Column(
                    Modifier.fillMaxWidth()
                        .clickable(interactionSource = noRipple, indication = null, enabled = !vm.loading) { vm.open(p) }
                        .padding(8.dp)
                ) {
                    Text(p.name, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(p.host, color = Mig.colors.soft, fontSize = 13.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        MigButton("Modifier", onClick = { vm.startEdit(p) }, compact = true)
                        Spacer(Modifier.width(8.dp))
                        MigButton("Supprimer", onClick = { toDelete = p }, compact = true)
                    }
                }
                MigSeparator()
            }
        }
        Spacer(Modifier.height(10.dp))
        MigButton("Ajouter un profil", onClick = { vm.startEdit(null) }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(6.dp))
        ShareLogButton()
    }

    toDelete?.let { p ->
        MigDialog("Supprimer", onDismiss = { toDelete = null }) {
            Text("Supprimer « ${p.name} » ?", fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text("Le profil et sa playlist enregistrée seront effacés de ce téléphone.")
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                MigButton("Supprimer", onClick = { vm.delete(p); toDelete = null })
                Spacer(Modifier.width(8.dp))
                MigButton("Annuler", onClick = { toDelete = null })
            }
        }
    }
}

@Composable
fun ProfileForm(vm: CatalogViewModel, profile: Profile) {
    var name by rememberSaveable(profile.id) { mutableStateOf(profile.name) }
    var server by rememberSaveable(profile.id) { mutableStateOf(profile.server) }
    var user by rememberSaveable(profile.id) { mutableStateOf(profile.user) }
    var pass by rememberSaveable(profile.id) { mutableStateOf(profile.pass) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text("La playlist est téléchargée avec ce compte Xtream.", color = Mig.colors.soft)
        Spacer(Modifier.height(16.dp))
        MigField(
            value = name, onValueChange = { name = it },
            label = "Nom du profil", placeholder = "Salon, Abonnement 2…",
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))
        MigField(
            value = server,
            onValueChange = { text ->
                // Une URL complète collée (get.php?username=..&password=..) remplit tous les champs.
                val parsed = Xtream.parseProviderUrl(text)
                if (parsed != null) {
                    server = parsed.first; user = parsed.second; pass = parsed.third
                } else {
                    server = text
                }
            },
            label = "URL du serveur", placeholder = "http://exemple.fr:8080",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))
        MigField(
            value = user, onValueChange = { user = it },
            label = "Utilisateur", modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))
        MigField(
            value = pass, onValueChange = { pass = it },
            label = "Mot de passe",
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(16.dp))
        if (vm.loading) {
            Text("Téléchargement de la playlist…")
            Spacer(Modifier.height(6.dp))
            MigProgress()
            Spacer(Modifier.height(12.dp))
        }
        vm.error?.let {
            Text(it, color = Mig.colors.error)
            Spacer(Modifier.height(12.dp))
        }
        MigButton(
            "Enregistrer et se connecter",
            onClick = { vm.connect(Profile(profile.id, name, server, user, pass)) },
            enabled = !vm.loading && server.isNotBlank() && user.isNotBlank() && pass.isNotEmpty(),
            modifier = Modifier.fillMaxWidth()
        )
        if (vm.profiles.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            MigButton("Annuler", onClick = vm::cancelForm, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun CatalogScreen(vm: CatalogViewModel, rich: Boolean, onPlay: (Entry) -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable(tab) { mutableStateOf<String?>(null) }
    // Onglets : Chaînes, Films, Séries, puis Récents (historique, sans catégories).
    val kind = Kind.entries.getOrNull(tab)
    val noRipple = remember { MutableInteractionSource() }

    // Types et catégories sont pré-calculés au chargement de la playlist.
    val all = if (kind == null) vm.recent else vm.catalog.byKind[kind].orEmpty()
    val groups = if (kind == null) emptyList() else vm.catalog.groups[kind].orEmpty()

    // Filtrage hors du thread principal, avec une courte attente pendant la frappe :
    // un changement de clé annule le calcul précédent.
    val shown by produceState(all, all, group, query) {
        val q = query.trim()
        if (q.isNotEmpty()) delay(180)
        value = withContext(Dispatchers.Default) {
            if (group == null && q.isEmpty()) {
                all
            } else {
                all.filter { (group == null || it.group == group) && (q.isEmpty() || it.name.contains(q, ignoreCase = true)) }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${vm.catalog.size} entrées",
                color = Mig.colors.soft, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            MigButton("Actualiser", onClick = vm::refresh, enabled = !vm.loading, compact = true)
            Spacer(Modifier.width(6.dp))
            MigButton("Profils", onClick = vm::switchProfile, compact = true)
        }
        Spacer(Modifier.height(8.dp))
        if (vm.loading) {
            MigProgress()
            Spacer(Modifier.height(8.dp))
        }
        vm.error?.let {
            Text(it, color = Mig.colors.error)
            Spacer(Modifier.height(8.dp))
        }
        MigTabs(Kind.entries.map { it.label } + "Récents", tab) { tab = it }
        Spacer(Modifier.height(8.dp))
        MigField(
            value = query, onValueChange = { query = it },
            label = "Rechercher", modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        if (kind != null) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item { MigChip("Tout", group == null, { group = null }) }
                items(groups) { g -> MigChip(g, group == g, { group = g }) }
            }
            Spacer(Modifier.height(8.dp))
        } else if (vm.recent.isEmpty()) {
            Text("Rien de regardé pour l'instant sur ce profil.", color = Mig.colors.soft, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
        }
        // « Récents » mélange chaînes et films : liste simple, même en affichage riche.
        if (rich && kind != null) {
            if (kind == Kind.LIVE) RichChannelList(shown, vm.epg, onPlay, Modifier.weight(1f).fillMaxWidth())
            else PosterGrid(shown, onPlay, Modifier.weight(1f).fillMaxWidth())
        } else LazyColumn(Modifier.weight(1f).fillMaxWidth().listBox()) {
            items(shown) { e ->
                Column(
                    Modifier.fillMaxWidth()
                        .clickable(interactionSource = noRipple, indication = null) { onPlay(e) }
                        .padding(horizontal = 8.dp, vertical = 7.dp)
                ) {
                    Text(e.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(e.group, color = Mig.colors.soft, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                MigSeparator()
            }
        }
    }
}

@Composable
fun CastPicker(cast: CastViewModel) {
    if (!cast.picking) return
    MigDialog("Caster sur…", onDismiss = cast::closePicker) {
        if (cast.routes.isEmpty()) {
            Text("Recherche d'appareils sur le Wi-Fi…")
            Spacer(Modifier.height(6.dp))
            MigProgress()
        } else {
            cast.routes.forEach { route ->
                MigButton(route.name, onClick = { cast.pick(route) }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        MigButton("Fermer", onClick = cast::closePicker, modifier = Modifier.fillMaxWidth())
    }
}

/** Partage du journal de diagnostic (identifiants IPTV masqués). */
@Composable
fun ShareLogButton() {
    val context = LocalContext.current
    MigButton(
        "Partager le journal de diagnostic",
        onClick = { DebugLog.share(context) },
        compact = true,
        modifier = Modifier.fillMaxWidth()
    )
}

/** 3725000 -> « 1:02:05 », 65000 -> « 1:05 ». */
private fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** Lecture / pause, recul et avance, avec la position. */
@Composable
private fun CastControls(cast: CastViewModel) {
    val mode = cast.seekMode
    val canSeek = mode != SeekMode.NONE
    val film = mode == SeekMode.NATIVE || mode == SeekMode.RELAY_RESTART
    if (film && cast.durationMs > 0) {
        // Film : barre de lecture (toucher ou glisser) ; la partie déjà convertie est plus claire.
        MigSeekBar(
            positionMs = cast.positionMs,
            durationMs = cast.durationMs,
            bufferedMs = if (mode == SeekMode.RELAY_RESTART) cast.bufferedMs else 0,
            onSeek = { cast.seekTo(it) },
            modifier = Modifier.fillMaxWidth()
        )
    } else Text(
        when (mode) {
            SeekMode.NONE -> "Direct"
            SeekMode.LIVE_WINDOW ->
                if (cast.positionMs > -5_000) "Direct (retour possible jusqu'à ${clock(cast.durationMs)})"
                else "Différé de ${clock(-cast.positionMs)} — retour possible jusqu'à ${clock(cast.durationMs)}"
            else -> if (cast.durationMs > 0) "${clock(cast.positionMs)} / ${clock(cast.durationMs)}" else clock(cast.positionMs)
        },
        color = Mig.colors.soft, fontSize = 13.sp
    )
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        MigButton("-30 s", onClick = { cast.seekBy(-30_000) }, enabled = canSeek, modifier = Modifier.weight(1f))
        MigButton(if (cast.paused) "Lecture" else "Pause", onClick = cast::togglePause, modifier = Modifier.weight(1.3f))
        MigButton("+30 s", onClick = { cast.seekBy(30_000) }, enabled = canSeek, modifier = Modifier.weight(1f))
    }
    if (mode == SeekMode.NATIVE || mode == SeekMode.RELAY_RESTART || mode == SeekMode.LIVE_WINDOW) {
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MigButton("-5 min", onClick = { cast.seekBy(-300_000) }, modifier = Modifier.weight(1f))
            MigButton(
                if (mode == SeekMode.LIVE_WINDOW) "Direct" else "+5 min",
                onClick = { cast.seekBy(if (mode == SeekMode.LIVE_WINDOW) 3_600_000 else 300_000) },
                modifier = Modifier.weight(1f)
            )
        }
    }
    if (mode == SeekMode.RELAY_RESTART) {
        Spacer(Modifier.height(4.dp))
        Text(
            "Saut instantané dans la partie déjà convertie (plus claire) ; au-delà, la conversion repart de là (quelques secondes).",
            color = Mig.colors.soft, fontSize = 12.sp
        )
    }
}

@Composable
fun CastPanel(cast: CastViewModel) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
        Text("Diffusion sur ${cast.deviceName}", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Spacer(Modifier.height(14.dp))
        MigCheck(cast.converting, "Conversion audio (AAC)", cast::setConvert, Modifier.fillMaxWidth())
        Spacer(Modifier.height(6.dp))
        Text(
            if (cast.converting) {
                "Le téléphone convertit le son et sert le flux au Chromecast. Plus gourmand en batterie ; le téléphone doit rester sur le même Wi-Fi (l'écran peut s'éteindre)."
            } else {
                "Flux envoyé tel quel. Pas de son sur le Chromecast ? Activez la conversion."
            },
            color = Mig.colors.soft, fontSize = 13.sp
        )
        cast.sent?.let {
            Spacer(Modifier.height(6.dp))
            Text("Envoyé : $it", color = Mig.colors.soft, fontSize = 13.sp)
        }
        cast.status?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, color = Mig.colors.accent, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(14.dp))
        CastControls(cast)
        Spacer(Modifier.height(16.dp))
        MigButton("Arrêter la diffusion", onClick = cast::stopCasting, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(10.dp))
        ShareLogButton()
    }
}
