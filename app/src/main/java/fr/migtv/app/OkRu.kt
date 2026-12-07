package fr.migtv.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

/**
 * OK.ru (Odnoklassniki) : beaucoup de films français, serveurs plus lents que Tokyvideo.
 * Recherche par Yandex Vidéo (le moteur d'ok.ru exige un compte), en ne gardant que les vidéos ok.ru.
 * Lecture : la page `videoembed` contient le manifeste HLS (qualité adaptée au débit, segments
 * MPEG-TS, CORS ouvert au Chromecast) et des MP4 de secours. Les liens sont liés à l'adresse IP
 * publique qui les a demandés : le Chromecast, derrière la même box, peut les lire.
 */
object OkRu : VideoSite {
    override val name = "OK.ru"
    private val okRe = Regex("^https?://(?:www\\.|m\\.)?ok\\.ru/video(?:embed)?/(\\d+)")
    private val yandexRe = Regex("^https?://(?:[a-z0-9-]+\\.)*yandex\\.(?:ru|com|by|kz|com\\.tr)/video/(?:touch/)?preview/\\d+")
    private val inPageRe = Regex("ok\\.ru/video/(\\d+)")

    override fun handles(url: String) = okRe.containsMatchIn(url) || yandexRe.containsMatchIn(url)

    private fun page(id: String) = "https://ok.ru/video/$id"

    /** Les pages Yandex échappent les « / » des liens dans leur JSON. */
    private fun unslash(s: String) = s.replace("\\u002F", "/").replace("\\/", "/")

    // --- Recherche -----------------------------------------------------------------------------

    override suspend fun search(query: String): List<WebHit> = coroutineScope {
        // « film french ok.ru » : testé, c'est la formulation qui fait remonter les films français d'ok.ru.
        val queries = listOf("$query film french ok.ru", "$query film vf ok.ru")
        val results = queries.map { q ->
            async(Dispatchers.IO) { runCatching { yandex(q) } }
        }.awaitAll()
        results.forEach { r -> r.exceptionOrNull()?.let { DebugLog.log("web", "Yandex en échec : ${it.message}") } }
        if (results.all { it.isFailure }) throw results.first().exceptionOrNull()!!
        results.flatMap { it.getOrDefault(emptyList()) }.distinctBy { it.pageUrl }
    }

    /**
     * Page de résultats Yandex Vidéo : un objet JSON par vidéo (`{"videoId":"…", …}`), dont les
     * champs sont répartis entre plusieurs objets portant le même identifiant (lien, titre, durée).
     */
    private fun yandex(query: String): List<WebHit> {
        val html = Web.get("https://yandex.ru/video/search?text=${Web.q(query)}")
        if ("showcaptcha" in html || "smartcaptcha" in html) throw IOException("Yandex demande une vérification (captcha)")
        class Info(var url: String? = null, var title: String? = null, var duration: Int = 0)
        val infos = LinkedHashMap<String, Info>()
        var i = 0
        while (true) {
            i = html.indexOf("{\"videoId\":\"", i)
            if (i < 0) break
            val obj = jsonObjectAt(html, i)
            i += 12
            if (obj == null) continue
            val o = try { JSONObject(obj) } catch (e: JSONException) { continue }
            val info = infos.getOrPut(o.optString("videoId")) { Info() }
            if (info.url == null) o.optString("url").takeIf { it.isNotEmpty() }?.let { info.url = unslash(it) }
            if (info.title == null) o.optString("cleanTitle").takeIf { it.isNotEmpty() }?.let { info.title = it }
            if (info.duration == 0) info.duration = duration(o)
        }
        return infos.values.mapNotNull { info ->
            val id = info.url?.let { okRe.find(it) }?.groupValues?.get(1) ?: return@mapNotNull null
            val title = clean(info.title.orEmpty())
            WebHit(title.ifEmpty { "Vidéo OK.ru $id" }, page(id), lang(title), info.duration)
        }
    }

    /** Durée en secondes : champ direct, ou dans un sous-objet qui n'est pas une autre vidéo. */
    private fun duration(o: JSONObject): Int {
        o.optInt("duration", 0).takeIf { it > 0 }?.let { return it }
        for (k in o.keys()) {
            val v = o.optJSONObject(k) ?: continue
            if (!v.has("videoId")) v.optInt("duration", 0).takeIf { it > 0 }?.let { return it }
        }
        return 0
    }

    /** Objet JSON complet commençant en [start] (accolades équilibrées, chaînes respectées), ou null. */
    private fun jsonObjectAt(s: String, start: Int): String? {
        var depth = 0
        var inString = false
        var i = start
        val end = minOf(s.length, start + 200_000)
        while (i < end) {
            val c = s[i]
            if (inString) {
                if (c == '\\') i++ else if (c == '"') inString = false
            } else when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> if (--depth == 0) return s.substring(start, i + 1)
            }
            i++
        }
        return null
    }

    /** « Видео La chèvre (1981).1080p | OK.RU » -> « La chèvre (1981).1080p ». */
    private fun clean(t: String): String = Web.text(t)
        .replace("\u0007[", "").replace("\u0007]", "")
        .replace(Regex("\\s*\\|\\s*OK\\.RU\\s*$", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\s+—\\s+Видео от .*$"), "")
        .replace(Regex("^Видео\\s+"), "")
        .trim()

    private val frenchRe = Regex("\\b(french|fre|vf|vff|vfq|truefrench|francais|français|vostfr)\\b", RegexOption.IGNORE_CASE)
    private val cyrillicRe = Regex("[\\u0400-\\u04FF]")

    /** Langue probable d'après le titre : fr si marqué comme français, ru si en cyrillique (souvent doublé en russe). */
    private fun lang(title: String) = when {
        frenchRe.containsMatchIn(title.replace('.', ' ').replace('_', ' ').replace('-', ' ')) -> "fr"
        cyrillicRe.containsMatchIn(title) -> "ru"
        else -> ""
    }

    // --- Lecture -------------------------------------------------------------------------------

    /** Décode les entités d'un attribut HTML (le JSON de `data-options`). */
    private fun unescape(s: String) = s.replace("&quot;", "\"").replace("&#39;", "'").replace("&#039;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")

    override suspend fun resolve(pageUrl: String): WebVideo = withContext(Dispatchers.IO) {
        val id = okRe.find(pageUrl)?.groupValues?.get(1)
            ?: inPageRe.find(unslash(Web.get(pageUrl)))?.groupValues?.get(1) // page Yandex « preview »
            ?: throw IOException("Cette vidéo Yandex n'est pas hébergée sur OK.ru (VK, Mail.ru… pas encore pris en charge)")
        val html = Web.get("https://ok.ru/videoembed/$id")
        val i = html.indexOf("data-options=\"")
        if (i < 0) throw IOException("Vidéo introuvable (retirée ou privée ?)")
        val raw = html.substring(i + 14, html.indexOf('"', i + 14))
        val md = try {
            val fv = JSONObject(unescape(raw)).getJSONObject("flashvars")
            fv.optJSONObject("metadata") ?: JSONObject(fv.getString("metadata"))
        } catch (e: JSONException) {
            throw IOException("Vidéo indisponible (retirée, privée ou réservée aux membres)")
        }
        val movie = md.optJSONObject("movie")
        // HLS d'abord (qualité adaptée au débit) ; sinon le meilleur MP4 jusqu'au HD.
        val videos = md.optJSONArray("videos")
        val mp4 = (0 until (videos?.length() ?: 0)).mapNotNull { videos?.optJSONObject(it) }
            .associate { it.optString("name") to it.optString("url") }
        val stream = md.optString("hlsManifestUrl").takeIf { it.isNotEmpty() }
            ?: listOf("hd", "sd", "full", "low", "lowest", "mobile").firstNotNullOfOrNull { mp4[it]?.takeIf(String::isNotEmpty) }
            ?: throw IOException("Aucun flux lisible dans la page")
        WebVideo(
            title = clean(movie?.optString("title").orEmpty()).ifEmpty { "Vidéo OK.ru $id" },
            streamUrl = stream,
            pageUrl = page(id),
            durationS = movie?.optString("duration")?.toIntOrNull() ?: 0,
            poster = movie?.optString("poster")?.takeIf { it.isNotEmpty() }
        )
    }
}
