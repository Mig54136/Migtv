package fr.migtv.app

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

class CatalogViewModel(app: Application) : AndroidViewModel(app) {
    // Créé hors du thread principal : l'initialisation du chiffrement (Keystore) est lente.
    private lateinit var store: SessionStore
    private val dir = app.filesDir

    /** Chaque profil a sa propre playlist en cache : changer de profil est instantané. */
    private fun cacheFile(p: Profile) = File(dir, "playlist_${p.id}.m3u")

    /** Vrai tant que les profils et la dernière playlist ne sont pas chargés (démarrage). */
    var starting by mutableStateOf(true)
        private set
    var profiles by mutableStateOf<List<Profile>>(emptyList())
        private set
    /** Profil ouvert ; null = écran de choix des profils. */
    var active by mutableStateOf<Profile?>(null)
        private set
    /** Profil en cours d'édition (id vide = nouveau) ; null = formulaire fermé. */
    var formProfile by mutableStateOf<Profile?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var catalog by mutableStateOf(Catalog.EMPTY)
        private set
    /** Guide des programmes du profil ouvert (affichage riche). */
    val epg = EpgCache(viewModelScope)

    /** 15 dernières entrées regardées du profil ouvert, la plus récente en tête. */
    var recent by mutableStateOf<List<Entry>>(emptyList())
        private set

    // Historique par profil : nom + empreinte de l'URL (elle contient les identifiants, jamais stockée en clair),
    // retrouvés dans la playlist à l'ouverture du profil.
    private val recentPrefs = app.getSharedPreferences("recent", Context.MODE_PRIVATE)

    private fun loadRecent() {
        val p = active ?: return
        val c = catalog
        val keys = runCatching {
            val a = JSONArray(recentPrefs.getString(p.id, "[]"))
            (0 until a.length()).map { a.getJSONObject(it).let { o -> o.getString("n") to o.getInt("h") } }
        }.getOrDefault(emptyList())
        if (keys.isEmpty()) { recent = emptyList(); return }
        viewModelScope.launch {
            recent = withContext(Dispatchers.Default) {
                val names = keys.mapTo(HashSet()) { it.first }
                val found = HashMap<Pair<String, Int>, Entry>()
                for (e in c.entries) if (e.name in names) found.putIfAbsent(e.name to e.url.hashCode(), e)
                keys.mapNotNull { found[it] }
            }
        }
    }

    /** Note une lecture dans l'historique du profil ouvert. */
    fun watched(e: Entry) {
        val p = active ?: return
        recent = (listOf(e) + recent.filter { it.url != e.url }).take(15)
        val arr = JSONArray()
        recent.forEach { arr.put(JSONObject().put("n", it.name).put("h", it.url.hashCode())) }
        recentPrefs.edit().putString(p.id, arr.toString()).apply()
    }

    /** Change de profil ouvert : guide des programmes et historique suivent. */
    private fun activate(p: Profile?) {
        epg.reset(p) // identifiants éventuellement modifiés : guide rechargé
        active = p
        if (p == null) recent = emptyList() else loadRecent()
    }

    init {
        viewModelScope.launch {
            val (list, lastId) = withContext(Dispatchers.IO) {
                store = SessionStore(app)
                store.profiles() to store.lastActive
            }
            profiles = list
            // Jamais d'identifiant IPTV dans le journal de diagnostic.
            list.forEach { DebugLog.hide(it.user); DebugLog.hide(it.pass) }
            val last = list.firstOrNull { it.id == lastId }
            if (list.isEmpty()) {
                startEdit(null)
            } else if (last != null && cacheFile(last).exists()) {
                try {
                    catalog = withContext(Dispatchers.IO) { Catalog(Xtream.parseM3u(cacheFile(last))) }
                    activate(last)
                } catch (e: IOException) {
                    // Cache illisible : l'utilisateur choisira son profil et la playlist sera retéléchargée.
                }
            }
            starting = false
        }
    }

    fun startEdit(p: Profile?) {
        error = null
        formProfile = p ?: Profile("", "", "", "", "")
    }

    fun cancelForm() {
        formProfile = null
        error = null
    }

    /** Ouvre un profil : playlist en cache si elle existe, sinon téléchargement. */
    fun open(p: Profile) {
        val f = cacheFile(p)
        if (!f.exists()) {
            connect(p)
            return
        }
        viewModelScope.launch {
            loading = true
            error = null
            try {
                catalog = withContext(Dispatchers.IO) { Catalog(Xtream.parseM3u(f)) }
                activate(p)
                store.lastActive = p.id
            } catch (e: IOException) {
                connect(p)
            } finally {
                loading = false
            }
        }
    }

    /** Vérifie les identifiants, télécharge la playlist, puis enregistre et ouvre le profil. */
    fun connect(input: Profile) {
        if (loading) return
        val p = input.copy(
            id = input.id.ifEmpty { UUID.randomUUID().toString() },
            server = Xtream.normalizeServer(input.server),
            user = input.user.trim()
        ).let { it.copy(name = it.name.trim().ifEmpty { it.host }) }
        DebugLog.hide(p.user)
        DebugLog.hide(p.pass)
        viewModelScope.launch {
            loading = true
            error = null
            try {
                catalog = withContext(Dispatchers.IO) {
                    Xtream.login(p.server, p.user, p.pass)
                    Xtream.downloadM3u(p.server, p.user, p.pass, cacheFile(p))
                    Catalog(Xtream.parseM3u(cacheFile(p)))
                }
                profiles = profiles.filter { it.id != p.id } + p
                store.saveProfiles(profiles)
                store.lastActive = p.id
                activate(p)
                formProfile = null
            } catch (e: XtreamException) {
                error = e.message
            } catch (e: IOException) {
                error = "Connexion impossible : ${e.message ?: "erreur réseau"}"
            } finally {
                loading = false
            }
        }
    }

    /** Retélécharge la playlist du profil ouvert. */
    fun refresh() {
        active?.let(::connect)
    }

    /** Retour au choix des profils (sans rien supprimer). */
    fun switchProfile() {
        activate(null)
        catalog = Catalog.EMPTY
        error = null
        store.lastActive = null
    }

    fun delete(p: Profile) {
        cacheFile(p).delete()
        recentPrefs.edit().remove(p.id).apply()
        profiles = profiles.filter { it.id != p.id }
        store.saveProfiles(profiles)
        if (profiles.isEmpty()) startEdit(null)
    }
}
