package fr.migtv.app

import android.view.KeyEvent
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

/**
 * Lecteur plein écran à la télécommande.
 * Direct : haut / bas (ou CH+ / CH-) = zapper, OK = bandeau d'information.
 * Film : gauche / droite = reculer / avancer (plus vite si maintenu), OK = pause.
 * Retour = quitter ; en cas d'erreur, OK = réessayer.
 */
@Composable
fun TvPlayer(vm: PlayerViewModel, epg: EpgCache, queue: List<Entry>, onZap: (Entry) -> Unit, onLeave: () -> Unit) {
    val entry = vm.entry ?: return
    val live = entry.kind == Kind.LIVE
    val player = vm.player
    val focus = remember { FocusRequester() }

    var banner by remember { mutableStateOf(true) }
    var touches by remember { mutableIntStateOf(0) } // chaque appui relance l'affichage du bandeau
    var zapTo by remember { mutableStateOf<Entry?>(null) }
    var seekTo by remember { mutableStateOf<Long?>(null) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var buffering by remember { mutableStateOf(true) }
    var paused by remember { mutableStateOf(false) }

    BackHandler(onBack = onLeave)
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition
            duration = player.duration.takeIf { it != C.TIME_UNSET } ?: 0
            buffering = player.playbackState == Player.STATE_BUFFERING
            paused = !player.playWhenReady
            delay(400)
        }
    }
    LaunchedEffect(touches, paused, entry.url) {
        banner = true
        delay(5000)
        if (!paused) banner = false
    }
    // Appuis regroupés : une seule connexion au serveur quand on zappe ou saute plusieurs fois.
    LaunchedEffect(zapTo) {
        val target = zapTo ?: return@LaunchedEffect
        delay(600)
        if (target.url != vm.entry?.url) onZap(target)
        zapTo = null
    }
    LaunchedEffect(seekTo) {
        val target = seekTo ?: return@LaunchedEffect
        delay(500)
        player.seekTo(target)
        position = target
        seekTo = null
    }

    fun zap(delta: Int) {
        // vm.entry et non `entry` : un appui juste après un zapping précède la recomposition.
        val from = zapTo ?: vm.entry ?: return
        val i = queue.indexOfFirst { it.url == from.url }
        if (i < 0) return
        zapTo = queue[(i + delta).mod(queue.size)]
        touches++
    }
    fun seek(sign: Int, repeat: Int) {
        if (duration <= 0 || !player.isCurrentMediaItemSeekable) return
        val step = if (repeat > 20) 120_000L else if (repeat > 5) 30_000L else 10_000L
        seekTo = ((seekTo ?: position) + sign * step).coerceIn(0, duration)
        touches++
    }
    fun pause(on: Boolean) {
        // Reprise d'un direct : on repart du présent, le serveur a pu couper la connexion.
        if (live && !on) vm.retry() else player.playWhenReady = !on
        paused = on
        touches++
    }

    /** Vrai si la touche est gérée par le lecteur (Retour et volume passent au système). */
    fun onKey(e: KeyEvent): Boolean {
        val down = e.action == KeyEvent.ACTION_DOWN
        val first = down && e.repeatCount == 0
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> if (first) when {
                vm.error != null -> vm.retry()
                paused -> pause(false)
                !live -> pause(true)
                banner -> banner = false
                else -> touches++
            }
            KeyEvent.KEYCODE_DPAD_UP -> if (down) { if (live) zap(1) else touches++ }
            KeyEvent.KEYCODE_DPAD_DOWN -> if (down) { if (live) zap(-1) else touches++ }
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> if (down && live) zap(1)
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> if (down && live) zap(-1)
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND ->
                if (down) { if (live) touches++ else seek(-1, e.repeatCount) }
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD ->
                if (down) { if (live) touches++ else seek(1, e.repeatCount) }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> if (first) pause(!paused)
            KeyEvent.KEYCODE_MEDIA_PLAY -> if (first && paused) pause(false)
            KeyEvent.KEYCODE_MEDIA_PAUSE -> if (first && !paused) pause(true)
            KeyEvent.KEYCODE_MEDIA_STOP -> if (first) onLeave()
            KeyEvent.KEYCODE_INFO -> if (first) touches++
            else -> return false
        }
        return true
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .onPreviewKeyEvent { onKey(it.nativeKeyEvent) }
            .focusRequester(focus).focusable()
    ) {
        AndroidView(
            factory = {
                PlayerView(it).apply {
                    useController = false
                    isFocusable = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    keepScreenOn = true // pas d'économiseur d'écran pendant la lecture
                    this.player = player
                }
            },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize()
        )
        val error = vm.error
        if (error != null) {
            Column(
                Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.8f)).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(error, color = Color.White, fontSize = 20.sp)
                Spacer(Modifier.height(8.dp))
                Text("OK : réessayer — Retour : quitter", color = Color.White, fontSize = 16.sp)
            }
        } else if (buffering) {
            Text("Chargement…", color = Color.White, fontSize = 18.sp, modifier = Modifier.align(Alignment.Center))
        }
        if (banner || zapTo != null || seekTo != null) {
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Mig.colors.background.copy(alpha = 0.88f))
                    .padding(start = 48.dp, end = 48.dp, top = 16.dp, bottom = 27.dp)
            ) {
                if (live) LiveBanner(zapTo ?: entry, epg, paused, canZap = queue.size > 1)
                else {
                    Text(entry.name, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(6.dp))
                    MigSeekBar(seekTo ?: position, duration, 0, onSeek = { player.seekTo(it) }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(4.dp))
                    Text(
                        (if (paused) "En pause — OK : lecture" else "OK : pause") + "   ·   Gauche / droite : reculer, avancer",
                        color = Mig.colors.soft, fontSize = 14.sp
                    )
                }
            }
        }
    }
}

/** Chaîne (éventuellement celle vers laquelle on zappe), émission en cours et suivante. */
@Composable
private fun LiveBanner(e: Entry, epg: EpgCache, paused: Boolean, canZap: Boolean) {
    val now = nowMinute()
    val id = remember(e.url) { Xtream.streamId(e.url) }
    if (id != null) LaunchedEffect(id) { delay(350); epg.request(id) }
    val progs = id?.let { epg[it] }.orEmpty().filter { it.endMs > now }
    val current = progs.firstOrNull()?.takeIf { it.startMs <= now }
    val next = progs.firstOrNull { it.startMs > now }

    Row(verticalAlignment = Alignment.CenterVertically) {
        RemoteImage(e.logo, initials(e.name), crop = false, Modifier.size(width = 110.dp, height = 72.dp))
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text(e.name, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (current != null) {
                Text(
                    "${hour(current.startMs)} – ${hour(current.endMs)}  ${current.title}",
                    color = Mig.colors.accent, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                ProgressLine((now - current.startMs).toFloat() / (current.endMs - current.startMs))
            }
            if (next != null) {
                Text(
                    "Ensuite, ${hour(next.startMs)} : ${next.title}",
                    color = Mig.colors.soft, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                if (paused) "En pause — OK : reprendre le direct" else if (canZap) "Haut / bas : changer de chaîne" else "Direct",
                color = Mig.colors.soft, fontSize = 14.sp
            )
        }
    }
}
