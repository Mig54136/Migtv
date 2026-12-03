package fr.migtv.app

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.HlsSegmentFormat
import com.google.android.gms.cast.HlsVideoSegmentFormat
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.concurrent.Executors

private const val MAX_RESTARTS = 5
private const val CAST_ERROR = "Le Chromecast n'arrive pas à lire ce flux"

private fun playerStateName(s: Int) = when (s) {
    MediaStatus.PLAYER_STATE_IDLE -> "arrêt"
    MediaStatus.PLAYER_STATE_PLAYING -> "lecture"
    MediaStatus.PLAYER_STATE_PAUSED -> "pause"
    MediaStatus.PLAYER_STATE_BUFFERING -> "chargement"
    MediaStatus.PLAYER_STATE_LOADING -> "ouverture"
    else -> "inconnu($s)"
}

private fun idleReasonName(r: Int) = when (r) {
    MediaStatus.IDLE_REASON_FINISHED -> "fin"
    MediaStatus.IDLE_REASON_CANCELED -> "annulé"
    MediaStatus.IDLE_REASON_INTERRUPTED -> "interrompu"
    MediaStatus.IDLE_REASON_ERROR -> "ERREUR"
    else -> "aucune"
}

/** Comment se déplacer dans le flux en cours de diffusion. */
enum class SeekMode {
    /** Pas de déplacement possible (direct sans fenêtre de retour). */
    NONE,
    /** Le Chromecast se déplace lui-même dans le fichier (film en flux direct). */
    NATIVE,
    /** Direct avec fenêtre de retour (relais AAC : quelques minutes gardées). */
    LIVE_WINDOW,
    /** Film converti : le relais est relancé à la nouvelle position. */
    RELAY_RESTART
}

class CastViewModel(private val app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("cast", Context.MODE_PRIVATE)
    private val router = MediaRouter.getInstance(app)
    private val selector = MediaRouteSelector.Builder()
        .addControlCategory(
            CastMediaControlIntent.categoryForCast(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
        ).build()
    private var castContext: CastContext? = null

    var available by mutableStateOf(false)
        private set
    var routes by mutableStateOf<List<MediaRouter.RouteInfo>>(emptyList())
        private set
    var picking by mutableStateOf(false)
        private set
    var casting by mutableStateOf(false)
        private set
    var deviceName by mutableStateOf("")
        private set

    /** Conversion audio AAC demandée (mémorisée par chaîne). */
    var converting by mutableStateOf(false)
        private set
    var status by mutableStateOf<String?>(null)
        private set

    /** Source réellement envoyée au Chromecast (diagnostic). */
    var sent by mutableStateOf<String?>(null)
        private set

    private var target: Entry? = null
    private var loadJob: Job? = null

    /**
     * Appelé juste avant d'envoyer le flux au Chromecast : le lecteur local doit lâcher sa connexion,
     * car beaucoup de serveurs IPTV n'autorisent qu'une connexion par compte et coupent l'autre.
     */
    var onCastStart: (() -> Unit)? = null

    // Contrôle de lecture (mis à jour chaque seconde par le Chromecast).
    var seekMode by mutableStateOf(SeekMode.NONE)
        private set
    var paused by mutableStateOf(false)
        private set
    /** Position affichée ; en LIVE_WINDOW, retard sur le direct (négatif ou nul). */
    var positionMs by mutableLongStateOf(0L)
        private set
    /** Durée totale (0 si inconnue) ; en LIVE_WINDOW, taille de la fenêtre de retour. */
    var durationMs by mutableLongStateOf(0L)
        private set

    /** Film converti : position jusqu'à laquelle le relais a déjà converti (0 si sans objet). */
    var bufferedMs by mutableLongStateOf(0L)
        private set

    // Film converti : le relais démarre à vodOffsetMs ; la position du Chromecast est relative à ce départ.
    private var vodOffsetMs = 0L
    private var vodDurationMs = 0L
    private var vodProbed = false
    /** Saut demandé pour un film converti, pas encore appliqué (on regroupe les appuis rapprochés). */
    private var seekPending = false
    private var seekJob: Job? = null
    /**
     * Un nouveau flux est en cours de préparation ou de chargement : les erreurs du flux
     * précédent (coupé volontairement) ne doivent pas être affichées.
     */
    private var reloading = false
    /** Numéro du dernier chargement envoyé : les réponses des chargements remplacés sont ignorées. */
    private var loadSeq = 0
    /** Position à reprendre lors d'un rechargement en flux direct (film). */
    private var directStartMs = 0L

    private val progressListener = RemoteMediaClient.ProgressListener { _, _ -> updateProgress() }

    /** Unique callback d'état du Chromecast (enregistré une seule fois par client). */
    private var mediaClient: RemoteMediaClient? = null
    private var lastLogged = ""
    private val mediaCallback = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() {
            val c = mediaClient ?: return
            val st = c.mediaStatus ?: return
            // Journal : uniquement les changements d'état (pas chaque seconde).
            val state = "état=${playerStateName(st.playerState)}" +
                (if (st.playerState == MediaStatus.PLAYER_STATE_IDLE) " raison=${idleReasonName(st.idleReason)}" else "")
            if (state != lastLogged) {
                lastLogged = state
                DebugLog.log(
                    "cast", "$state pos=${c.approximateStreamPosition / 1000}s durée=${c.streamDuration / 1000}s " +
                        "direct=${c.isLiveStream} fenêtre=${c.approximateLiveSeekableRangeStart / 1000}" +
                        "..${c.approximateLiveSeekableRangeEnd / 1000}s"
                )
            }
            when {
                st.playerState == MediaStatus.PLAYER_STATE_PLAYING -> {
                    reloading = false
                    if (status == CAST_ERROR) status = null
                }
                st.playerState == MediaStatus.PLAYER_STATE_IDLE &&
                    st.idleReason == MediaStatus.IDLE_REASON_ERROR && !reloading -> status = CAST_ERROR
            }
        }
    }

    private val routeCallback = object : MediaRouter.Callback() {
        override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = refreshRoutes()
        override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = refreshRoutes()
        override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = refreshRoutes()
    }

    private val sessionListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(s: CastSession) {}
        override fun onSessionStarted(s: CastSession, id: String) = onConnected(s)
        override fun onSessionStartFailed(s: CastSession, error: Int) {
            status = "Connexion au Chromecast impossible"
            DebugLog.log("cast", "connexion impossible (code $error)")
        }
        override fun onSessionEnding(s: CastSession) {}
        override fun onSessionEnded(s: CastSession, error: Int) = onDisconnected()
        override fun onSessionResuming(s: CastSession, id: String) {}
        override fun onSessionResumed(s: CastSession, wasSuspended: Boolean) = onConnected(s)
        override fun onSessionResumeFailed(s: CastSession, error: Int) {}
        override fun onSessionSuspended(s: CastSession, reason: Int) {}
    }

    init {
        try {
            CastContext.getSharedInstance(app, Executors.newSingleThreadExecutor())
                .addOnSuccessListener { ctx ->
                    castContext = ctx
                    ctx.sessionManager.addSessionManagerListener(sessionListener, CastSession::class.java)
                    available = true
                }
        } catch (e: Exception) {
            available = false // Services Google Play absents
        }
    }

    private fun key(e: Entry) = "conv:${e.id.hashCode()}"

    private fun refreshRoutes() {
        routes = router.routes.filter { it.matchesSelector(selector) && !it.isDefaultOrBluetooth }
    }

    fun openPicker(entry: Entry) {
        if (target?.id != entry.id) {
            vodOffsetMs = 0; vodDurationMs = 0; vodProbed = false; directStartMs = 0
        }
        target = entry
        converting = prefs.getBoolean(key(entry), false)
        picking = true
        router.addCallback(selector, routeCallback, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY)
        refreshRoutes()
    }

    fun closePicker() {
        picking = false
        router.removeCallback(routeCallback)
    }

    fun pick(route: MediaRouter.RouteInfo) {
        route.select()
        closePicker()
        status = "Connexion à ${route.name}…"
    }

    private fun onConnected(session: CastSession) {
        if (target == null) { // session reprise sans lecture en cours : on la ferme
            castContext?.sessionManager?.endCurrentSession(true)
            return
        }
        casting = true
        deviceName = session.castDevice?.friendlyName ?: "Chromecast"
        DebugLog.log("cast", "connecté à $deviceName (${session.castDevice?.modelName})")
        loadTarget()
    }

    private fun onDisconnected() {
        if (casting) DebugLog.log("cast", "déconnecté")
        loadJob?.cancel()
        mediaClient?.unregisterCallback(mediaCallback)
        mediaClient?.removeProgressListener(progressListener)
        mediaClient = null
        seekJob?.cancel()
        seekPending = false
        reloading = false
        bufferedMs = 0
        seekMode = SeekMode.NONE
        casting = false
        status = null
        sent = null
        AudioRelay.stop()
    }

    fun setConvert(on: Boolean) {
        // Film : on reprend au même endroit en changeant de mode.
        if (target?.kind != Kind.LIVE && seekMode != SeekMode.NONE) {
            vodOffsetMs = positionMs; directStartMs = positionMs
        }
        converting = on
        DebugLog.log("cast", "conversion audio ${if (on) "activée" else "désactivée"}")
        target?.let { prefs.edit().putBoolean(key(it), on).apply() }
        if (casting) loadTarget()
    }

    fun stopCasting() {
        loadJob?.cancel()
        castContext?.sessionManager?.endCurrentSession(true)
        onDisconnected()
        target = null
    }

    private fun loadTarget() {
        val entry = target ?: return
        val client = castContext?.sessionManager?.currentCastSession?.remoteMediaClient ?: return
        DebugLog.hide(entry.url)
        if (mediaClient !== client) {
            mediaClient?.unregisterCallback(mediaCallback)
            mediaClient?.removeProgressListener(progressListener)
            client.registerCallback(mediaCallback)
            client.addProgressListener(progressListener, 1_000)
            mediaClient = client
        }
        onCastStart?.invoke()
        reloading = true
        bufferedMs = 0
        // Le chargement précédent doit être entièrement arrêté (relais compris) avant de lancer
        // le suivant : sinon son annulation tardive peut couper le nouveau relais.
        val previous = loadJob
        previous?.cancel()
        loadJob = viewModelScope.launch {
            previous?.join()
            val live = entry.kind == Kind.LIVE
            var failures = 0
            while (isActive) {
                DebugLog.log(
                    "cast", "chargement ${entry.kind} conversion=$converting essai=$failures" +
                        (if (converting && !live) " départ=${vodOffsetMs / 1000}s" else "")
                )
                val t0 = System.currentTimeMillis()
                status = when {
                    !converting -> "Envoi au Chromecast…"
                    failures == 0 -> "Conversion audio en préparation…"
                    else -> "Flux interrompu, relance ($failures/$MAX_RESTARTS)…"
                }
                try {
                    val url = if (converting) {
                        if (!live && !vodProbed) {
                            vodProbed = true
                            status = "Analyse du film…"
                            vodDurationMs = AudioRelay.probeDurationMs(entry.url)
                        }
                        AudioRelay.start(app, entry.url, live, startMs = if (live) 0 else vodOffsetMs)
                    } else {
                        AudioRelay.stop()
                        entry.url
                    }
                    send(
                        client, entry, url, live = converting || live,
                        startMs = if (!converting && !live) directStartMs else 0
                    )
                    DebugLog.log("cast", "envoyé en ${System.currentTimeMillis() - t0} ms : $url")
                    seekPending = false
                    positionMs = if (converting && !live) vodOffsetMs else positionMs
                    sent = if (converting) "relais local AAC (${url.substringAfter("//").substringBefore("/")})"
                    else "flux direct (${url.substringAfter("//").substringBefore("/").substringBefore(":")})"
                    status = null
                    if (!converting) return@launch

                    // Surveillance : si FFmpeg s'arrête (coupure côté serveur), on relance le relais.
                    val startedAt = System.currentTimeMillis()
                    var ticks = 0
                    while (isActive && !AudioRelay.crashed) {
                        delay(2_000)
                        // Quantité déjà convertie (lue hors du thread principal), pour la barre de lecture.
                        val produced = withContext(Dispatchers.IO) { AudioRelay.producedMs() }
                        if (!live) bufferedMs = vodOffsetMs + produced
                        if (++ticks % 15 == 0) { // toutes les 30 s : état de la réserve
                            DebugLog.log(
                                "relais", "converti=${produced / 1000}s lu=${(mediaClient?.approximateStreamPosition ?: 0) / 1000}s " +
                                    "état=${playerStateName(mediaClient?.mediaStatus?.playerState ?: 0)}"
                            )
                        }
                    }
                    if (System.currentTimeMillis() - startedAt > 120_000) failures = 0 // a tenu un moment
                    failures++
                    DebugLog.log("relais", "FFmpeg arrêté après ${(System.currentTimeMillis() - startedAt) / 1000}s : ${AudioRelay.lastLog}")
                    if (failures > MAX_RESTARTS) {
                        val why = AudioRelay.lastLog.replace(entry.url, "<flux>").ifEmpty { "fin du flux" }
                        AudioRelay.stop()
                        status = "Flux interrompu : $why"
                        return@launch
                    }
                } catch (e: IOException) {
                    DebugLog.log("cast", "échec : ${e.message}")
                    failures++
                    if (!converting || failures > MAX_RESTARTS) {
                        status = (e.message ?: "Erreur").replace(entry.url, "<flux>")
                        return@launch
                    }
                    delay(2_000)
                }
            }
        }
    }

    /** Recalcule l'état de lecture à partir du Chromecast (appelé chaque seconde). */
    private fun updateProgress() {
        val c = mediaClient ?: return
        val entry = target ?: return
        paused = c.isPaused
        when {
            seekPending -> Unit // la position cible est déjà affichée
            converting && entry.kind != Kind.LIVE -> {
                seekMode = SeekMode.RELAY_RESTART
                durationMs = vodDurationMs
                // Le Chromecast compte depuis le début du relais (démarré à vodOffsetMs).
                if (!reloading) {
                    positionMs = (vodOffsetMs + c.approximateStreamPosition)
                        .let { if (vodDurationMs > 0) it.coerceAtMost(vodDurationMs) else it }
                }
            }
            c.isLiveStream -> {
                val start = c.approximateLiveSeekableRangeStart
                val end = c.approximateLiveSeekableRangeEnd
                if (end - start > 30_000) {
                    seekMode = SeekMode.LIVE_WINDOW
                    durationMs = end - start
                    positionMs = (c.approximateStreamPosition - end).coerceAtMost(0)
                } else {
                    seekMode = SeekMode.NONE
                }
            }
            c.streamDuration > 0 -> {
                seekMode = SeekMode.NATIVE
                durationMs = c.streamDuration
                positionMs = c.approximateStreamPosition
            }
            else -> seekMode = SeekMode.NONE
        }
    }

    fun togglePause() {
        val c = mediaClient ?: return
        if (c.isPaused) c.play() else c.pause()
    }

    /** Avance (delta > 0) ou recule dans le flux. */
    fun seekBy(deltaMs: Long) {
        val c = mediaClient ?: return
        DebugLog.log("cast", "saut ${deltaMs / 1000}s mode=$seekMode pos=${c.approximateStreamPosition / 1000}s affiché=${positionMs / 1000}s")
        when (seekMode) {
            SeekMode.NONE -> Unit
            SeekMode.NATIVE -> {
                val to = (c.approximateStreamPosition + deltaMs).coerceIn(0, (c.streamDuration - 5_000).coerceAtLeast(0))
                c.seek(MediaSeekOptions.Builder().setPosition(to).build())
            }
            SeekMode.LIVE_WINDOW -> {
                // Marges : le début de la fenêtre est supprimé au fil de l'eau, et le bord du
                // direct n'a pas encore de réserve ; s'y placer pile fait échouer ou caler la lecture.
                val start = c.approximateLiveSeekableRangeStart + 30_000
                val end = (c.approximateLiveSeekableRangeEnd - 8_000).coerceAtLeast(start)
                val to = (c.approximateStreamPosition + deltaMs).coerceIn(start, end)
                c.seek(MediaSeekOptions.Builder().setPosition(to).build())
            }
            SeekMode.RELAY_RESTART -> seekTo(positionMs + deltaMs, immediate = false)
        }
    }

    /**
     * Va à la position absolue [targetMs] d'un film (barre de lecture, boutons).
     * [immediate] : faux pour les boutons, dont les appuis rapprochés sont regroupés.
     */
    fun seekTo(targetMs: Long, immediate: Boolean = true) {
        val c = mediaClient ?: return
        when (seekMode) {
            SeekMode.NATIVE -> {
                val to = targetMs.coerceIn(0, (c.streamDuration - 5_000).coerceAtLeast(0))
                DebugLog.log("cast", "aller à ${to / 1000}s (natif)")
                c.seek(MediaSeekOptions.Builder().setPosition(to).build())
                positionMs = to
            }
            SeekMode.RELAY_RESTART -> {
                var to = targetMs.coerceAtLeast(0)
                if (vodDurationMs > 0) to = to.coerceAtMost((vodDurationMs - 10_000).coerceAtLeast(0))
                positionMs = to
                seekPending = true
                seekJob?.cancel()
                seekJob = viewModelScope.launch {
                    if (!immediate) delay(700)
                    applyVodSeek(to)
                }
            }
            else -> Unit
        }
    }

    /**
     * Film converti : si la cible est déjà convertie, le Chromecast s'y rend seul (instantané) ;
     * sinon le relais est relancé à cette position.
     */
    private fun applyVodSeek(to: Long) {
        val c = mediaClient ?: return
        val rel = to - vodOffsetMs
        val known = c.approximateLiveSeekableRangeEnd // partie de la liste connue du Chromecast
        if (!reloading && rel >= 0 && rel <= known - 6_000) {
            DebugLog.log("cast", "aller à ${to / 1000}s : déjà converti, saut natif à ${rel / 1000}s")
            c.seek(MediaSeekOptions.Builder().setPosition(rel).build())
            seekPending = false
        } else {
            DebugLog.log("cast", "aller à ${to / 1000}s : relance du relais (converti jusqu'à ${(vodOffsetMs + known) / 1000}s)")
            vodOffsetMs = to
            loadTarget()
        }
    }

    private fun send(client: RemoteMediaClient, entry: Entry, url: String, live: Boolean, startMs: Long) {
        val path = url.substringBefore('?') // les liens web portent un jeton après le « ? »
        val contentType = when {
            path.endsWith(".m3u8") -> "application/x-mpegURL"
            path.endsWith(".mkv") -> "video/x-matroska"
            path.endsWith(".mp4") -> "video/mp4"
            else -> "video/mp2t"
        }
        val meta = MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE).apply {
            putString(MediaMetadata.KEY_TITLE, entry.name)
        }
        val info = MediaInfo.Builder(url)
            .setStreamType(if (live) MediaInfo.STREAM_TYPE_LIVE else MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType(contentType)
            .setMetadata(meta)
            .apply {
                // Segments MPEG-TS : on l'indique au récepteur plutôt que de le laisser deviner.
                if (contentType == "application/x-mpegURL") {
                    setHlsSegmentFormat(HlsSegmentFormat.TS)
                    setHlsVideoSegmentFormat(HlsVideoSegmentFormat.MPEG2_TS)
                }
            }
            .build()
        val seq = ++loadSeq
        client.load(
            MediaLoadRequestData.Builder().setMediaInfo(info).setAutoplay(true)
                .apply { if (startMs > 0) setCurrentTime(startMs) }
                .build()
        )
            .setResultCallback { r ->
                val current = seq == loadSeq
                DebugLog.log("cast", "chargement Chromecast n°$seq : code ${r.status.statusCode}${if (current) "" else " (remplacé, ignoré)"}")
                // Code 2100 d'un chargement remplacé par un plus récent : normal, rien à signaler.
                if (current && !r.status.isSuccess) {
                    reloading = false
                    status = "Le Chromecast a refusé le flux (code ${r.status.statusCode})"
                }
            }
    }

    override fun onCleared() {
        mediaClient?.unregisterCallback(mediaCallback)
        mediaClient?.removeProgressListener(progressListener)
        onCastStart = null
        castContext?.sessionManager?.removeSessionManagerListener(sessionListener, CastSession::class.java)
        router.removeCallback(routeCallback)
        AudioRelay.stop()
    }
}
