package fr.migtv.app

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private enum class TvSection(val label: String, val kind: Kind? = null) {
    LIVE("Chaînes", Kind.LIVE), MOVIES("Films", Kind.MOVIE), SERIES("Séries", Kind.SERIES),
    RECENT("Récents"), SEARCH("Recherche"), WEB("Web"), SETTINGS("Réglages")
}

/** Donne le focus une fois l'élément placé à l'écran (sans effet s'il n'y est pas). */
private suspend fun FocusRequester.requestSoon() {
    withFrameNanos { }
    withFrameNanos { }
    runCatching { requestFocus() }
}

/** Messages d'état du catalogue (chargement, erreur). */
@Composable
private fun TvStatus(vm: CatalogViewModel) {
    if (vm.loading) {
        Text("Téléchargement de la playlist…", fontSize = 16.sp)
        MigProgress(Modifier.padding(vertical = 6.dp))
    }
    vm.error?.let { Text(it, color = Mig.colors.error, fontSize = 16.sp, modifier = Modifier.padding(vertical = 6.dp)) }
}

/** Catalogue TV : sections en haut, catégories à gauche, contenu à droite. */
@Composable
fun TvBrowser(
    vm: CatalogViewModel,
    web: WebViewModel,
    playing: Entry?,
    skin: Skin,
    onSkin: (Skin) -> Unit,
    onPlay: (Entry, List<Entry>) -> Unit,
    onPlayWeb: (Entry) -> Unit
) {
    var section by rememberSaveable { mutableStateOf(TvSection.LIVE) }
    val tab = remember { FocusRequester() }
    var onTabs by remember { mutableStateOf(false) }

    // Retour : d'abord vers les sections, puis quitter l'application.
    BackHandler(enabled = playing == null && !onTabs) { runCatching { tab.requestFocus() } }
    LaunchedEffect(Unit) { if (playing == null) tab.requestSoon() }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().onFocusChanged { onTabs = it.hasFocus },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            TvSection.entries.forEach { s ->
                TvButton(s.label, { section = s }, selected = s == section, requester = if (s == section) tab else null)
            }
            Spacer(Modifier.weight(1f))
            Text(hour(nowMinute()), fontSize = 18.sp, color = Mig.colors.soft)
        }
        Spacer(Modifier.height(12.dp))
        TvStatus(vm)
        key(section) {
            when (section) {
                TvSection.LIVE, TvSection.MOVIES, TvSection.SERIES -> TvCatalog(vm, section.kind!!, playing, onPlay)
                TvSection.RECENT ->
                    if (vm.recent.isEmpty()) Text("Rien de regardé pour l'instant sur ce profil.", color = Mig.colors.soft, fontSize = 16.sp)
                    else TvEntryList(vm.recent, vm.epg, playing, onPlay)
                TvSection.SEARCH -> TvSearch(vm, playing, onPlay)
                TvSection.WEB -> TvWeb(web, playing, onPlayWeb)
                TvSection.SETTINGS -> TvSettings(vm, skin, onSkin)
            }
        }
    }
}

@Composable
private fun TvCatalog(vm: CatalogViewModel, kind: Kind, playing: Entry?, onPlay: (Entry, List<Entry>) -> Unit) {
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    val all = vm.catalog.byKind[kind].orEmpty()
    val shown by produceState(all, all, group) {
        value = withContext(Dispatchers.Default) { if (group == null) all else all.filter { it.group == group } }
    }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        LazyColumn(Modifier.width(200.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            item { TvButton("Tout", { group = null }, Modifier.fillMaxWidth(), selected = group == null) }
            items(vm.catalog.groups[kind].orEmpty()) { g ->
                TvButton(g, { group = g }, Modifier.fillMaxWidth(), selected = group == g)
            }
        }
        // Une autre catégorie repart du haut de la liste.
        key(group) {
            if (kind == Kind.LIVE) TvEntryList(shown, vm.epg, playing, onPlay) else TvPosterGrid(shown, playing, onPlay)
        }
    }
}

/**
 * Au retour du lecteur, redonne le focus à la dernière entrée lue (elle a pu changer en zappant).
 * [scrollTo] amène son index à l'écran.
 */
@Composable
private fun ReturnFocus(entries: List<Entry>, playing: Entry?, back: FocusRequester, onLast: (Entry) -> Unit, scrollTo: suspend (Int) -> Unit) {
    var last by remember { mutableStateOf<Entry?>(null) }
    val list by rememberUpdatedState(entries)
    val scroll by rememberUpdatedState(scrollTo)
    LaunchedEffect(playing) {
        if (playing != null) {
            last = playing
            onLast(playing)
        } else last?.let { e ->
            last = null
            val i = list.indexOfFirst { it.url == e.url }
            if (i >= 0) { scroll(i); back.requestSoon() }
        }
    }
}

/** Liste de chaînes (ou d'entrées mélangées) avec, à droite, le programme de celle qui est visée. */
@Composable
private fun TvEntryList(entries: List<Entry>, epg: EpgCache, playing: Entry?, onPlay: (Entry, List<Entry>) -> Unit) {
    val state = rememberLazyListState()
    val back = remember { FocusRequester() }
    var lastUrl by remember { mutableStateOf<String?>(null) }
    var target by remember { mutableStateOf<Entry?>(null) }
    val now = nowMinute()
    // Zapper n'a de sens qu'entre chaînes (« Récents » et la recherche mélangent les types).
    fun play(e: Entry) = onPlay(e, if (e.kind == Kind.LIVE) entries.filter { it.kind == Kind.LIVE } else emptyList())

    ReturnFocus(entries, playing, back, { lastUrl = it.url }) { i ->
        if (state.layoutInfo.visibleItemsInfo.none { it.index == i }) state.scrollToItem(i)
    }

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        LazyColumn(Modifier.weight(1.5f).fillMaxHeight(), state, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(entries) { e ->
                val id = remember(e.url) { if (e.kind == Kind.LIVE) Xtream.streamId(e.url) else null }
                // Guide demandé seulement pour les chaînes qui restent à l'écran.
                if (id != null) LaunchedEffect(id) { delay(350); epg.request(id) }
                val current = id?.let { epg[it] }?.firstOrNull { now in it.startMs until it.endMs }
                TvSurface(
                    { play(e) }, Modifier.fillMaxWidth(),
                    requester = if (e.url == lastUrl) back else null, onFocus = { target = e }
                ) {
                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        RemoteImage(
                            e.logo, initials(e.name), crop = false,
                            Modifier.size(width = 64.dp, height = 40.dp).background(Mig.colors.surface)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(e.name, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            TvSoftText(current?.title ?: e.group)
                        }
                    }
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight()) { target?.let { TvDetails(it, epg, now) } }
    }
}

@Composable
private fun TvDetails(e: Entry, epg: EpgCache, now: Long) {
    val progs = (if (e.kind == Kind.LIVE) Xtream.streamId(e.url) else null)?.let { epg[it] }.orEmpty().filter { it.endMs > now }
    val current = progs.firstOrNull()?.takeIf { it.startMs <= now }
    Text(e.name, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Text(e.group, color = Mig.colors.soft, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Spacer(Modifier.height(10.dp))
    if (current != null) {
        Text("${hour(current.startMs)} – ${hour(current.endMs)}", color = Mig.colors.accent, fontSize = 15.sp)
        Text(current.title, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        ProgressLine((now - current.startMs).toFloat() / (current.endMs - current.startMs))
        if (current.description.isNotEmpty()) {
            Text(current.description, color = Mig.colors.soft, fontSize = 14.sp, maxLines = 6, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(10.dp))
    }
    progs.filter { it.startMs > now }.take(5).forEach {
        Text("${hour(it.startMs)}  ${it.title}", fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun TvPosterGrid(entries: List<Entry>, playing: Entry?, onPlay: (Entry, List<Entry>) -> Unit) {
    val state = rememberLazyGridState()
    val back = remember { FocusRequester() }
    var lastUrl by remember { mutableStateOf<String?>(null) }
    ReturnFocus(entries, playing, back, { lastUrl = it.url }) { i ->
        if (state.layoutInfo.visibleItemsInfo.none { it.index == i }) state.scrollToItem(i)
    }
    LazyVerticalGrid(
        GridCells.Adaptive(112.dp), Modifier.fillMaxSize(), state,
        contentPadding = PaddingValues(bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(entries) { e ->
            TvSurface({ onPlay(e, emptyList()) }, requester = if (e.url == lastUrl) back else null) {
                Column(Modifier.padding(5.dp)) {
                    RemoteImage(
                        e.logo, e.name, crop = true,
                        Modifier.fillMaxWidth().aspectRatio(2f / 3f).background(Mig.colors.surface)
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(e.name, fontSize = 13.sp, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Recherche dans toute la playlist : chaînes, films et séries. */
@Composable
private fun TvSearch(vm: CatalogViewModel, playing: Entry?, onPlay: (Entry, List<Entry>) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val entries = vm.catalog.entries
    val found by produceState(emptyList<Entry>(), entries, query) {
        val q = query.trim()
        if (q.length < 2) { value = emptyList(); return@produceState }
        delay(250)
        value = withContext(Dispatchers.Default) {
            entries.asSequence().filter { it.name.contains(q, ignoreCase = true) }.take(300).toList()
        }
    }
    Column(Modifier.fillMaxSize()) {
        TvField("Chaîne, film ou série", query, { query = it }, Modifier.fillMaxWidth(), "OK pour écrire", imeAction = ImeAction.Search)
        Spacer(Modifier.height(10.dp))
        if (found.isEmpty() && query.trim().length >= 2) Text("Aucun résultat.", color = Mig.colors.soft, fontSize = 16.sp)
        TvEntryList(found, vm.epg, playing, onPlay)
    }
}

/** Vidéos web (Tokyvideo, OK.ru) ; sans la recherche Google intégrée, qui exige un écran tactile. */
@Composable
private fun TvWeb(vm: WebViewModel, playing: Entry?, onPlay: (Entry) -> Unit) {
    var text by rememberSaveable { mutableStateOf(vm.searched.orEmpty()) }
    val back = remember { FocusRequester() }
    var last by remember { mutableStateOf<String?>(null) }
    val history = vm.searched == null
    val list = if (history) vm.history else vm.results
    LaunchedEffect(playing) { if (playing == null && last != null) back.requestSoon() }

    Column(Modifier.fillMaxSize()) {
        TvField(
            "Titre du film", text, { text = it }, Modifier.fillMaxWidth(), "la chèvre", imeAction = ImeAction.Search,
            onDone = { vm.submit(text, onPlay) }
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                when {
                    vm.resolving != null -> "Ouverture de la vidéo…"
                    vm.searching -> "Recherche de « ${vm.searched} »…"
                    history -> if (list.isEmpty()) "Aucune vidéo regardée pour l'instant" else "Récemment regardées"
                    list.isEmpty() -> "Aucun résultat, essayez d'autres mots."
                    else -> "Résultats pour « ${vm.searched} »"
                },
                color = Mig.colors.soft, fontSize = 16.sp, modifier = Modifier.weight(1f)
            )
            if (!history) TvButton("Historique", { text = ""; vm.clearSearch() })
        }
        // « Aucun résultat » est déjà dit ci-dessus (le message du téléphone renvoie au bouton Google).
        vm.error?.takeUnless { it.startsWith("Aucun résultat") }?.let { Text(it, color = Mig.colors.error, fontSize = 16.sp) }
        Spacer(Modifier.height(6.dp))
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(list, key = { it.pageUrl }) { h ->
                TvSurface(
                    { if (vm.resolving == null) { last = h.pageUrl; vm.open(h.pageUrl, onPlay) } },
                    Modifier.fillMaxWidth(), requester = if (h.pageUrl == last) back else null
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(h.title, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        TvSoftText(
                            listOfNotNull(
                                WebSites.forUrl(h.pageUrl)?.name, h.lang.uppercase().ifEmpty { null },
                                if (h.durationS > 0) clockText(h.durationS * 1000L) else null
                            ).joinToString(" · ")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvSettings(vm: CatalogViewModel, skin: Skin, onSkin: (Skin) -> Unit) {
    val context = LocalContext.current
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }
    Column(Modifier.widthIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Profil « ${vm.active?.name.orEmpty()} » — ${vm.catalog.size} entrées", fontSize = 16.sp, color = Mig.colors.soft)
        TvButton("Actualiser la playlist", vm::refresh, Modifier.fillMaxWidth())
        TvButton("Changer de profil", vm::switchProfile, Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Text("Thème", fontSize = 16.sp, color = Mig.colors.soft)
        Skin.entries.forEach { s -> TvButton(s.label, { onSkin(s) }, Modifier.fillMaxWidth(), selected = s == skin) }
        Spacer(Modifier.height(8.dp))
        TvButton("Interface téléphone (écran tactile ou souris)", { DeviceUi.switchToMobile(context as Activity) }, Modifier.fillMaxWidth())
        Text("MigTV $version", fontSize = 14.sp, color = Mig.colors.soft)
    }
}

@Composable
fun TvProfiles(vm: CatalogViewModel) {
    var confirm by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestSoon() }

    Column(Modifier.fillMaxSize()) {
        Text("Mes profils", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        TvStatus(vm)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(vm.profiles, key = { it.id }) { p ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvSurface(
                        { if (!vm.loading) vm.open(p) }, Modifier.weight(1f),
                        requester = if (p.id == vm.profiles.first().id) first else null, onFocus = { confirm = null }
                    ) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text(p.name, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            TvSoftText(p.host)
                        }
                    }
                    TvButton("Modifier", { if (!vm.loading) vm.startEdit(p) })
                    // Deux appuis pour supprimer : pas de fenêtre à parcourir à la télécommande.
                    TvButton(if (confirm == p.id) "Confirmer ?" else "Supprimer", {
                        if (vm.loading) return@TvButton
                        if (confirm == p.id) { confirm = null; vm.delete(p) } else confirm = p.id
                    })
                }
            }
            item {
                TvButton(
                    "Ajouter un profil", { if (!vm.loading) vm.startEdit(null) },
                    requester = if (vm.profiles.isEmpty()) first else null
                )
            }
        }
    }
}

@Composable
fun TvProfileForm(vm: CatalogViewModel, profile: Profile) {
    var name by rememberSaveable(profile.id) { mutableStateOf(profile.name) }
    var server by rememberSaveable(profile.id) { mutableStateOf(profile.server) }
    var user by rememberSaveable(profile.id) { mutableStateOf(profile.user) }
    var pass by rememberSaveable(profile.id) { mutableStateOf(profile.pass) }
    val first = remember { FocusRequester() }
    val ready = server.isNotBlank() && user.isNotBlank() && pass.isNotEmpty()
    LaunchedEffect(Unit) { first.requestSoon() }
    BackHandler(enabled = vm.profiles.isNotEmpty()) { vm.cancelForm() }

    Column(Modifier.widthIn(max = 620.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
        Text(if (profile.id.isEmpty()) "Nouveau profil" else "Modifier le profil", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("OK sur un champ ouvre le clavier.", color = Mig.colors.soft, fontSize = 14.sp)
        Spacer(Modifier.height(10.dp))
        TvField("Nom du profil", name, { name = it }, placeholder = "Salon, Abonnement 2…", requester = first)
        Spacer(Modifier.height(8.dp))
        TvField("URL du serveur", server, { text ->
            // Une URL complète (get.php?username=..&password=..) remplit tous les champs.
            val parsed = Xtream.parseProviderUrl(text)
            if (parsed != null) {
                server = parsed.first; user = parsed.second; pass = parsed.third
            } else server = text
        }, placeholder = "http://exemple.fr:8080", keyboardType = KeyboardType.Uri)
        Spacer(Modifier.height(8.dp))
        TvField("Utilisateur", user, { user = it })
        Spacer(Modifier.height(8.dp))
        TvField("Mot de passe", pass, { pass = it }, password = true)
        Spacer(Modifier.height(12.dp))
        TvStatus(vm)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TvButton(if (ready) "Enregistrer et se connecter" else "Serveur, utilisateur et mot de passe requis", {
                if (ready && !vm.loading) vm.connect(Profile(profile.id, name, server, user, pass))
            }, selected = ready)
            if (vm.profiles.isNotEmpty()) TvButton("Annuler", vm::cancelForm)
        }
    }
}
