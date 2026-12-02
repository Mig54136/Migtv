package fr.migtv.app

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.content.ContextCompat
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFprobeKit
import com.arthenica.ffmpegkit.Session
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.Inet4Address

/**
 * Relais local : FFmpeg lit le flux IPTV, copie la vidéo telle quelle et convertit l'audio en AAC,
 * puis écrit du HLS dans le cache ; un petit serveur HTTP le sert au Chromecast sur le Wi-Fi.
 */
object AudioRelay {
    /** État d'une exécution de FFmpeg : chaque démarrage a le sien (pas de mélange avec l'ancienne). */
    private class Run {
        @Volatile var session: Session? = null
        @Volatile var ended = false
        @Volatile var lastLog = ""
    }

    private var appContext: Context? = null
    private var server: RelayServer? = null
    @Volatile private var run: Run? = null

    /** Vrai si FFmpeg s'est arrêté tout seul (coupure du flux) alors que le relais devait tourner. */
    val crashed: Boolean get() = run?.ended == true

    /** Dernier message de FFmpeg (diagnostic). */
    val lastLog: String get() = run?.lastLog.orEmpty()

    /** Durée d'un film en millisecondes (0 si inconnue), lue par FFprobe. */
    suspend fun probeDurationMs(url: String): Long = withContext(Dispatchers.IO) {
        runCatching {
            FFprobeKit.getMediaInformation(url, 15_000).mediaInformation?.duration
                ?.toDoubleOrNull()?.let { (it * 1000).toLong() }
        }.getOrNull() ?: 0L
    }

    /**
     * Démarre le relais et renvoie l'URL HLS locale, une fois les premiers segments prêts.
     * [startMs] : position de départ d'un film (ignorée en direct).
     */
    suspend fun start(context: Context, url: String, live: Boolean, startMs: Long = 0): String = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        stop()
        appContext = app
        try {
            val ip = wifiIp(app) ?: throw IOException("Pas de réseau Wi-Fi local")
            val dir = File(app.cacheDir, "relay").apply { deleteRecursively(); mkdirs() }
            ContextCompat.startForegroundService(app, Intent(app, RelayService::class.java))

            val srv = RelayServer(dir)
            srv.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
            synchronized(this@AudioRelay) { server = srv }

            val input = if (live) arrayOf(
                // En direct : pas de -re, pour profiter de la rafale initiale du serveur (démarrage
                // rapide) et ne jamais prendre de retard sur le flux (sinon le serveur coupe).
                "-reconnect", "1", "-reconnect_streamed", "1", "-reconnect_at_eof", "1",
                "-reconnect_on_network_error", "1", "-reconnect_delay_max", "5",
                "-fflags", "+genpts+discardcorrupt",
                "-i", url
            ) else arrayOf(
                "-reconnect", "1", "-reconnect_streamed", "1", "-reconnect_delay_max", "5",
                // Démarrage à la position demandée (recherche dans le fichier distant).
                "-ss", "%.3f".format(java.util.Locale.ROOT, startMs / 1000.0),
                // Deux fois plus vite que la lecture : démarrage rapide, avance confortable.
                "-readrate", "2",
                "-i", url
            )
            val output = if (live) arrayOf(
                // Fenêtre de retour d'environ 5 minutes (75 segments de 4 s).
                "-hls_list_size", "75",
                // Garde quelques segments déjà retirés de la liste pour un Chromecast en retard.
                "-hls_delete_threshold", "6",
                "-hls_flags", "delete_segments+independent_segments+temp_file+omit_endlist"
            ) else arrayOf(
                // Film : liste complète, le Chromecast peut revenir en arrière.
                "-hls_list_size", "0", "-hls_playlist_type", "event",
                "-hls_flags", "independent_segments+temp_file"
            )
            val args = arrayOf("-hide_banner", "-loglevel", "warning", "-user_agent", "MigTV/0.3") +
                input + arrayOf(
                    "-map", "0:v:0", "-map", "0:a:0?", "-sn", "-dn",
                    "-c:v", "copy",
                    // async : comble les trous du son pour qu'il ne dérive pas de la vidéo.
                    "-af", "aresample=async=1000",
                    "-c:a", "aac", "-b:a", "160k", "-ac", "2", "-ar", "48000",
                    "-f", "hls", "-hls_time", "4"
                ) + output + arrayOf(
                    "-hls_segment_filename", File(dir, "seg%d.ts").absolutePath,
                    File(dir, "live.m3u8").absolutePath
                )

            val current = Run()
            synchronized(this@AudioRelay) { run = current }
            current.session = FFmpegKit.executeWithArgumentsAsync(
                args,
                { current.ended = true },
                { log -> log.message?.trim()?.takeIf { it.isNotEmpty() }?.let { current.lastLog = it } },
                null
            )
            // Arrêt demandé pendant le lancement : on n'abandonne pas un FFmpeg orphelin.
            if (run !== current) current.session?.let { FFmpegKit.cancel(it.sessionId) }

            // Le récepteur démarre à ~3 segments du direct : on attend qu'ils existent.
            val playlist = File(dir, "live.m3u8")
            var waited = 0
            while (waited < 40_000) {
                if (playlist.exists() && playlist.readText().split("#EXTINF").size - 1 >= 3) {
                    return@withContext "http://$ip:${srv.listeningPort}/live.m3u8"
                }
                if (current.ended) {
                    throw IOException("FFmpeg s'est arrêté : ${current.lastLog.ifEmpty { "flux illisible" }}")
                }
                delay(500)
                waited += 500
            }
            throw IOException("Délai dépassé : le flux ne démarre pas")
        } catch (t: Throwable) {
            stop()
            throw t
        }
    }

    @Synchronized
    fun stop() {
        run?.let { r ->
            r.ended = false // arrêt volontaire, pas une panne
            r.session?.let { FFmpegKit.cancel(it.sessionId) }
        }
        run = null
        server?.stop()
        server = null
        appContext?.let { it.stopService(Intent(it, RelayService::class.java)) }
    }

    /** Adresse IPv4 du Wi-Fi (ou Ethernet), même si le réseau actif est la 4G ou un VPN. */
    @Suppress("DEPRECATION")
    private fun wifiIp(context: Context): String? {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val lan = cm.allNetworks.filter { n ->
            val caps = cm.getNetworkCapabilities(n) ?: return@filter false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        }
        return lan.firstNotNullOfOrNull { n ->
            cm.getLinkProperties(n)?.linkAddresses?.map { it.address }
                ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                ?.hostAddress
        }
    }
}

private class RelayServer(private val dir: File) : NanoHTTPD(0) {
    override fun serve(session: IHTTPSession): Response {
        val name = session.uri.trimStart('/')
        val file = File(dir, name)
        val inside = runCatching { file.canonicalPath.startsWith(dir.canonicalPath + File.separator) }
            .getOrDefault(false)
        val response = if (!inside || !file.isFile || name.endsWith(".tmp")) {
            newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Not found")
        } else {
            val mime = if (name.endsWith(".m3u8")) "application/x-mpegURL" else "video/mp2t"
            newFixedLengthResponse(Response.Status.OK, mime, FileInputStream(file), file.length())
        }
        // Le récepteur Chromecast exige les en-têtes CORS.
        response.addHeader("Access-Control-Allow-Origin", "*")
        response.addHeader("Cache-Control", "no-cache")
        return response
    }
}
