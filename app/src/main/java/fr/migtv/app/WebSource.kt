package fr.migtv.app

import android.net.Uri
import android.text.Html
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer

/** Résultat de recherche : une page vidéo, pas encore le flux (son lien expire, on le résout à la lecture). */
data class WebHit(
    val title: String,
    val pageUrl: String,
    /** Code langue de la page (fr, es, br…), vide si inconnu. */
    val lang: String = "",
    /** Durée en secondes, 0 si inconnue. */
    val durationS: Int = 0
)

/** Flux lisible extrait d'une page. */
data class WebVideo(val title: String, val streamUrl: String, val pageUrl: String, val durationS: Int, val poster: String?)

/** Un site de vidéos : recherche et extraction du flux. Pour ajouter un site, implémenter cette interface. */
interface VideoSite {
    val name: String
    fun handles(url: String): Boolean
    /** Recherche ; peut renvoyer des résultats peu pertinents, ils sont triés ensuite. */
    suspend fun search(query: String): List<WebHit>
    suspend fun resolve(pageUrl: String): WebVideo
}

/** Accès HTTP commun : navigateur ordinaire, délais courts. */
internal object Web {
    const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"

    fun q(s: String): String = URLEncoder.encode(s, "UTF-8")

    fun get(url: String, form: String? = null): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Accept-Language", "fr-FR,fr;q=0.9")
            if (form != null) {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                outputStream.use { it.write(form.toByteArray()) }
            }
        }
        try {
            if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    /** Vrai si l'adresse répond 200 (requête HEAD : rien n'est téléchargé, pas de redirection suivie). */
    fun exists(url: String): Boolean {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            requestMethod = "HEAD"
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", UA)
        }
        try {
            return conn.responseCode == 200
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Années de sortie des films portant exactement ce titre, d'après Wikidata (gratuit, sans clé) :
     * « la chevre » -> [1981]. Sert à deviner les adresses du type « la-chevre-1981-2 ».
     */
    fun filmYears(title: String): List<Int> {
        val key = normalize(title)
        val json = get("https://www.wikidata.org/w/api.php?action=wbsearchentities&search=${q(title)}" +
            "&language=fr&uselang=fr&type=item&limit=15&format=json")
        val arr = org.json.JSONObject(json).optJSONArray("search") ?: return emptyList()
        val years = LinkedHashSet<Int>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val desc = o.optString("description")
            if (normalize(o.optString("label")) != key || !Regex("film|série|serie", RegexOption.IGNORE_CASE).containsMatchIn(desc)) continue
            Regex("\\b(19[0-9]{2}|20[0-9]{2})\\b").findAll(desc).forEach { years += it.value.toInt() }
        }
        return years.take(4)
    }

    /** Décode les entités HTML (&amp; &#039;…) et réduit les espaces. */
    fun text(html: String): String =
        Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ").trim()

    /** Minuscules sans accents ni ponctuation : « La Chèvre. vf » -> « la chevre vf ». */
    fun normalize(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            .lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

    /** Premier lien http(s) d'un texte partagé (« Titre https://… »). */
    fun firstUrl(text: String): String? = Regex("https?://\\S+").find(text)?.value?.trimEnd('.', ',', ')', '"')

    /** Liens de résultats DuckDuckGo (version HTML sans JavaScript), avec leur titre. */
    fun duckDuckGo(query: String): List<Pair<String, String>> {
        val html = get("https://html.duckduckgo.com/html/", "q=${q(query)}&kl=fr-fr")
        val out = ArrayList<Pair<String, String>>()
        var i = 0
        while (true) {
            i = html.indexOf("class=\"result__a\"", i)
            if (i < 0) break
            val hrefStart = html.indexOf("href=\"", i).takeIf { it >= 0 } ?: break
            val hrefEnd = html.indexOf('"', hrefStart + 6)
            val textEnd = html.indexOf("</a>", hrefEnd)
            if (hrefEnd < 0 || textEnd < 0) break
            var href = text(html.substring(hrefStart + 6, hrefEnd))
            // Lien de redirection éventuel : //duckduckgo.com/l/?uddg=<lien>
            if ("uddg=" in href) href = Uri.parse(if (href.startsWith("//")) "https:$href" else href).getQueryParameter("uddg") ?: href
            out += href to text(html.substring(html.indexOf('>', hrefEnd) + 1, textEnd))
            i = textEnd
        }
        return out
    }
}

object TokyVideo : VideoSite {
    override val name = "Tokyvideo"
    private val pageRe = Regex("^https?://(?:www\\.)?tokyvideo\\.com/(?:([a-z]{2})/)?video/([^/?#]+)")

    override fun handles(url: String) = pageRe.containsMatchIn(url)

    private fun hit(url: String, title: String, durationS: Int = 0): WebHit? {
        val m = pageRe.find(url) ?: return null
        val lang = m.groupValues[1].ifEmpty { "en" }
        val clean = title.replace(Regex("\\s*[-|]\\s*Toky ?video\\s*$", RegexOption.IGNORE_CASE), "").trim()
        return WebHit(clean.ifEmpty { m.groupValues[2].replace('-', ' ') }, m.value, lang, durationS)
    }

    /**
     * Recherches en parallèle ; une source en échec n'empêche pas les autres. La plus fiable est
     * l'adresse devinée : le moteur du site ignore beaucoup de vidéos et DuckDuckGo bloque souvent
     * les requêtes automatiques (page « anomaly »).
     */
    override suspend fun search(query: String): List<WebHit> = coroutineScope {
        val jobs = listOf(
            async(Dispatchers.IO) { runCatching { guess(query) } },
            async(Dispatchers.IO) { runCatching { siteSearch(query) } },
            async(Dispatchers.IO) { runCatching { ddg("site:tokyvideo.com $query") } },
            async(Dispatchers.IO) { runCatching { ddg("tokyvideo $query") } }
        )
        val results = jobs.map { it.await() }
        results.forEach { r -> r.exceptionOrNull()?.let { DebugLog.log("web", "recherche partielle en échec : ${it.message}") } }
        if (results.all { it.isFailure }) throw results.first().exceptionOrNull()!!
        // Doublons : on garde la première occurrence, en complétant la durée si une autre la connaît.
        val byUrl = LinkedHashMap<String, WebHit>()
        results.flatMap { it.getOrDefault(emptyList()) }.forEach { h ->
            val prev = byUrl[h.pageUrl]
            byUrl[h.pageUrl] = if (prev == null) h else if (prev.durationS == 0) prev.copy(durationS = h.durationS) else prev
        }
        withDurations(byUrl.values.toList())
    }

    /** Complète la durée des résultats qui ne l'ont pas (12 pages au plus, 6 à la fois). */
    private suspend fun withDurations(hits: List<WebHit>): List<WebHit> = coroutineScope {
        val gate = Semaphore(6)
        val unknown = hits.filter { it.durationS == 0 }.take(12).map { it.pageUrl }.toSet()
        hits.map { h ->
            if (h.pageUrl !in unknown) return@map async { h }
            async(Dispatchers.IO) {
                gate.withPermit {
                    runCatching { attr(Web.get(h.pageUrl), "data-video-duration")?.toIntOrNull() }.getOrNull()
                        ?.let { h.copy(durationS = it) } ?: h
                }
            }
        }.awaitAll()
    }

    private val articles = listOf("la", "le", "les", "l")

    /**
     * Tokyvideo nomme ses pages d'après le titre, avec un numéro en cas de doublon :
     * « La Chèvre » -> /fr/video/la-chevre, la-chevre-2, la-chevre-vf… On sonde ces adresses
     * (HEAD, 6 à la fois), puis on lit le titre et la durée des pages qui existent.
     * Sans article en tête, on essaie aussi « la- », « le- »… (« chevre » -> la-chevre).
     */
    private suspend fun guess(query: String): List<WebHit> = coroutineScope {
        val words = Web.normalize(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty() || words.size > 10) return@coroutineScope emptyList()
        val base = words.joinToString("-")
        // Année du film (si la recherche n'en contient pas déjà une) : « la-chevre-1981-2 ».
        val years = if (words.any { Regex("(19|20)[0-9]{2}").matches(it) }) emptyList()
            else runCatching { Web.filmYears(query) }.getOrDefault(emptyList())
        val slugs = LinkedHashSet<String>()
        slugs += base
        (2..8).forEach { slugs += "$base-$it" }
        listOf("vf", "film", "film-complet", "vostfr").forEach { slugs += "$base-$it" }
        years.forEach { y -> slugs += "$base-$y"; (2..6).forEach { slugs += "$base-$y-$it" } }
        if (words.first() !in articles) articles.forEach { a ->
            slugs += "$a-$base"; slugs += "$a-$base-2"; slugs += "$a-$base-vf"
        }
        val gate = Semaphore(6)
        val found = slugs.map { slug ->
            async(Dispatchers.IO) {
                val url = "https://www.tokyvideo.com/fr/video/$slug"
                gate.withPermit { runCatching { if (Web.exists(url)) url else null }.getOrNull() }
            }
        }.awaitAll().filterNotNull()
        found.map { url ->
            async(Dispatchers.IO) {
                runCatching {
                    val html = Web.get(url)
                    hit(url, attr(html, "data-title")?.let(Web::text).orEmpty(), attr(html, "data-video-duration")?.toIntOrNull() ?: 0)
                }.getOrNull() ?: hit(url, "")
            }
        }.awaitAll().filterNotNull()
    }

    private fun ddg(query: String): List<WebHit> =
        Web.duckDuckGo(query).mapNotNull { (url, title) -> hit(url, title) }

    /** Moteur du site : vignettes `thumb-duracion` (lien + durée) suivies du titre en `<h3>`. */
    private fun siteSearch(query: String): List<WebHit> {
        val html = Web.get("https://www.tokyvideo.com/fr/rechercher?q=${Web.q(query)}")
        val out = ArrayList<WebHit>()
        var i = 0
        while (true) {
            i = html.indexOf("class=\"thumb-duracion\"", i)
            if (i < 0) break
            val hrefStart = html.lastIndexOf("href=\"", i)
            val url = html.substring(hrefStart + 6, html.indexOf('"', hrefStart + 6))
            val next = html.indexOf("class=\"thumb-duracion\"", i + 1).let { if (it < 0) html.length else it }
            val block = html.substring(i, next)
            val dur = Regex("class=\"duracion\">\\s*([0-9:]+)").find(block)?.groupValues?.get(1)?.let(::parseClock) ?: 0
            val title = Regex("<h3>\\s*<a[^>]*>([^<]+)</a>").find(block)?.groupValues?.get(1)?.let(Web::text).orEmpty()
            hit(url, title, dur)?.let(out::add)
            i = next
        }
        return out
    }

    private fun parseClock(s: String): Int = s.split(':').fold(0) { acc, p -> acc * 60 + (p.toIntOrNull() ?: 0) }

    private fun attr(html: String, name: String): String? {
        val i = html.indexOf("$name=\"").takeIf { it >= 0 } ?: return null
        val start = i + name.length + 2
        return html.substring(start, html.indexOf('"', start))
    }

    /** Le lien MP4 (avec jeton valable environ 24 h) est en clair dans la balise `<video>` de la page. */
    override suspend fun resolve(pageUrl: String): WebVideo = withContext(Dispatchers.IO) {
        val html = Web.get(pageUrl)
        val player = html.indexOf("id=\"tokyvideo_player\"")
        if (player < 0) throw IOException("Vidéo introuvable (retirée ou privée ?)")
        val video = html.substring(player, html.indexOf("</video>", player).takeIf { it > 0 } ?: html.length)
        val src = attr(video.substring(video.indexOf("<source").coerceAtLeast(0)), "src")
            ?: throw IOException("Aucun flux dans la page")
        WebVideo(
            title = attr(video, "data-title")?.let(Web::text).orEmpty().ifEmpty { pageUrl.substringAfterLast('/') },
            streamUrl = Web.text(src),
            pageUrl = pageUrl,
            durationS = attr(video, "data-video-duration")?.toIntOrNull() ?: 0,
            poster = attr(video, "poster")
        )
    }
}

/** Sites pris en charge ; le premier est la source de recherche par défaut. */
object WebSites {
    val all: List<VideoSite> = listOf(TokyVideo)
    fun forUrl(url: String): VideoSite? = all.firstOrNull { it.handles(url) }

    private val stopWords = setOf("le", "la", "les", "l", "de", "des", "du", "d", "un", "une", "et", "a", "en", "film")

    /** Années de 1980 à 2009 : époque privilégiée (simple priorité, rien n'est écarté). */
    private val eraRe = Regex("\\b(198[0-9]|199[0-9]|200[0-9])\\b")

    /** Rang selon la durée : film, moyen métrage, inconnue, extrait de quelques minutes. */
    private fun lengthRank(h: WebHit) = when {
        h.durationS >= 45 * 60 -> 0
        h.durationS >= 20 * 60 -> 1
        h.durationS == 0 -> 2
        else -> 3
    }

    /**
     * Trie en cherchant avant tout un film : d'abord la durée (45 min et plus en tête, extraits courts
     * en fin de liste mais conservés), puis le nombre de mots de la recherche présents dans le titre
     * (accents ignorés), puis les films des années 80 à 2000, puis les pages en français.
     * Les résultats sans aucun mot commun sont retirés s'il en reste d'autres.
     */
    fun rank(query: String, hits: List<WebHit>): List<WebHit> {
        val words = Web.normalize(query).split(' ').filter { it.isNotEmpty() }
        val keys = words.filter { it !in stopWords }.ifEmpty { words }
        val scored = hits.map { h ->
            val t = " ${Web.normalize(h.title)} ${Web.normalize(h.pageUrl.substringAfterLast('/'))} "
            val score = keys.count { " $it " in t } * 2 + keys.count { it in t }
            h to score
        }
        val kept = if (scored.any { it.second > 0 }) scored.filter { it.second > 0 } else scored
        return kept.sortedWith(
            compareBy<Pair<WebHit, Int>> { lengthRank(it.first) }
                .thenByDescending { it.second }
                .thenByDescending { eraRe.containsMatchIn(it.first.title + " " + it.first.pageUrl) }
                .thenByDescending { it.first.lang == "fr" }
        ).map { it.first }
    }
}
