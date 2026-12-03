package fr.migtv.app

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** Source « Web » : recherche de vidéos sur des sites (Tokyvideo…) et extraction du flux à la lecture. */
class WebViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("web", Context.MODE_PRIVATE)

    var results by mutableStateOf<List<WebHit>>(emptyList())
        private set
    /** Recherche affichée (null = aucune recherche, on montre l'historique). */
    var searched by mutableStateOf<String?>(null)
        private set
    var searching by mutableStateOf(false)
        private set
    /** Page en cours d'extraction (affichée pendant l'attente). */
    var resolving by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** Dernières vidéos ouvertes, la plus récente en tête. */
    var history by mutableStateOf(loadHistory())
        private set

    private var searchJob: Job? = null
    private var resolveJob: Job? = null
    // Les mêmes recherches reviennent souvent (retour en arrière) : pas de requête inutile.
    private val cache = object : LinkedHashMap<String, List<WebHit>>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, List<WebHit>>) = size > 20
    }

    /** Lance une recherche, ou ouvre directement la vidéo si le texte est un lien. */
    fun submit(text: String, onPlay: (Entry) -> Unit) {
        val t = text.trim()
        if (t.isEmpty()) return
        val url = Web.firstUrl(t)
        if (url != null) open(url, onPlay) else search(t)
    }

    fun search(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        error = null
        searched = q
        searchJob?.cancel()
        searching = false
        cache[q.lowercase()]?.let { results = it; return }
        searchJob = viewModelScope.launch {
            searching = true
            results = emptyList()
            try {
                val t0 = System.currentTimeMillis()
                val hits = WebSites.rank(q, WebSites.all.first().search(q))
                DebugLog.log("web", "recherche : ${hits.size} résultats en ${System.currentTimeMillis() - t0} ms")
                cache[q.lowercase()] = hits
                results = hits
                if (hits.isEmpty()) error = "Aucun résultat. Essayez d'autres mots, ou « Chercher sur Google » puis partagez la page vers MigTV."
            } catch (e: IOException) {
                error = "Recherche impossible : ${e.message ?: "erreur réseau"}"
            } finally {
                searching = false
            }
        }
    }

    /** Retour à l'historique. */
    fun clearSearch() {
        searchJob?.cancel()
        searching = false
        searched = null
        results = emptyList()
        error = null
    }

    /** Extrait le flux de la page (lien toujours frais : il expire) puis le lit. */
    fun open(pageUrl: String, onPlay: (Entry) -> Unit) {
        error = null
        val site = WebSites.forUrl(pageUrl)
        val path = pageUrl.substringBefore('?').lowercase()
        if (site == null) {
            if (path.endsWith(".mp4") || path.endsWith(".m3u8") || path.endsWith(".mkv")) {
                onPlay(Entry(pageUrl.substringAfterLast('/').substringBefore('?'), null, "Lien direct", pageUrl, Kind.MOVIE))
            } else {
                error = "Site non pris en charge (pour l'instant : ${WebSites.all.joinToString { it.name }})."
            }
            return
        }
        resolveJob?.cancel()
        resolveJob = viewModelScope.launch {
            resolving = pageUrl
            try {
                val v = site.resolve(pageUrl)
                DebugLog.hide(v.streamUrl.substringAfter('?', "").ifEmpty { null })
                DebugLog.log("web", "${site.name} : flux extrait (${v.durationS / 60} min)")
                remember(v)
                onPlay(Entry(v.title, v.poster, site.name, v.streamUrl, Kind.MOVIE, id = v.pageUrl))
            } catch (e: IOException) {
                DebugLog.log("web", "extraction en échec : ${e.message}")
                error = "Lecture impossible : ${e.message ?: "erreur réseau"}"
            } finally {
                resolving = null
            }
        }
    }

    fun forget(h: WebHit) {
        history = history.filter { it.pageUrl != h.pageUrl }
        saveHistory()
    }

    private fun remember(v: WebVideo) {
        val lang = Regex("/([a-z]{2})/video/").find(v.pageUrl)?.groupValues?.get(1).orEmpty()
        history = (listOf(WebHit(v.title, v.pageUrl, lang, v.durationS)) + history.filter { it.pageUrl != v.pageUrl }).take(40)
        saveHistory()
    }

    private fun saveHistory() {
        val arr = JSONArray()
        history.forEach { arr.put(JSONObject().put("t", it.title).put("u", it.pageUrl).put("l", it.lang).put("d", it.durationS)) }
        prefs.edit().putString("history", arr.toString()).apply()
    }

    private fun loadHistory(): List<WebHit> = runCatching {
        val arr = JSONArray(prefs.getString("history", "[]"))
        (0 until arr.length()).map { i ->
            arr.getJSONObject(i).let { WebHit(it.getString("t"), it.getString("u"), it.optString("l"), it.optInt("d")) }
        }
    }.getOrDefault(emptyList())
}
