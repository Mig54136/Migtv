package fr.migtv.app

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

/** Choix de la source : listes IPTV ou vidéos web. */
@Composable
fun SourceSwitch(web: Boolean, onChange: (Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Source :", color = Mig.colors.soft, fontSize = 13.sp)
        MigChip("IPTV", !web, { onChange(false) })
        MigChip("Web", web, { onChange(true) })
    }
}

@Composable
fun WebScreen(vm: WebViewModel, onPlay: (Entry) -> Unit) {
    var text by rememberSaveable { mutableStateOf(vm.searched.orEmpty()) }
    var google by rememberSaveable { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    val noRipple = remember { MutableInteractionSource() }
    val busy = vm.resolving != null

    fun submit() {
        focus.clearFocus()
        vm.submit(text, onPlay)
    }

    google?.let { q ->
        GoogleSearch(q, onClose = { google = null }, onVideo = { url -> google = null; vm.open(url, onPlay) })
        return
    }

    Column(Modifier.fillMaxSize()) {
        MigField(
            value = text, onValueChange = { text = it },
            label = "Titre du film, ou lien de la page",
            placeholder = "la chèvre",
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit() }),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MigButton("Rechercher", onClick = ::submit, enabled = text.isNotBlank() && !busy, modifier = Modifier.weight(1f))
            // Google trouve ce que les autres ne trouvent pas ; toucher un résultat Tokyvideo le lit.
            MigButton("Google", onClick = { focus.clearFocus(); google = text.trim() },
                enabled = text.isNotBlank() && !busy, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Sites : Tokyvideo et OK.ru (plus lent). Astuce : « Partager » une page Tokyvideo, OK.ru ou Yandex Vidéo depuis Chrome vers MigTV la lit directement.",
            color = Mig.colors.soft, fontSize = 12.sp
        )
        Spacer(Modifier.height(8.dp))
        if (vm.searching || busy) {
            Text(if (busy) "Ouverture de la vidéo…" else "Recherche…", fontSize = 13.sp)
            Spacer(Modifier.height(4.dp))
            MigProgress()
            Spacer(Modifier.height(8.dp))
        }
        vm.error?.let {
            Text(it, color = Mig.colors.error)
            Spacer(Modifier.height(8.dp))
        }

        val showingHistory = vm.searched == null
        val list = if (showingHistory) vm.history else vm.results
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                when {
                    showingHistory -> if (list.isEmpty()) "Aucune vidéo regardée pour l'instant" else "Récemment regardées"
                    vm.searching -> "« ${vm.searched} »"
                    else -> "${list.size} résultat${if (list.size > 1) "s" else ""} pour « ${vm.searched} »"
                },
                color = Mig.colors.soft, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (!showingHistory) MigButton("Historique", onClick = vm::clearSearch, compact = true)
        }
        Spacer(Modifier.height(6.dp))
        LazyColumn(Modifier.weight(1f).fillMaxWidth().listBox()) {
            items(list, key = { it.pageUrl }) { h ->
                Row(
                    Modifier.fillMaxWidth()
                        .clickable(interactionSource = noRipple, indication = null, enabled = !busy) { vm.open(h.pageUrl, onPlay) }
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(h.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(
                                WebSites.forUrl(h.pageUrl)?.name,
                                h.lang.uppercase().ifEmpty { null },
                                if (h.durationS > 0) clockText(h.durationS * 1000L) else null,
                                if (vm.resolving == h.pageUrl) "ouverture…" else null
                            ).joinToString(" · "),
                            color = Mig.colors.soft, fontSize = 12.sp, maxLines = 1
                        )
                    }
                    if (showingHistory) {
                        Spacer(Modifier.width(6.dp))
                        MigButton("x", onClick = { vm.forget(h) }, compact = true)
                    }
                }
                MigSeparator()
            }
        }
    }
}

/**
 * Recherche Google dans l'application (vrai navigateur : pas de blocage des robots, consentement
 * aux cookies mémorisé). Un lien vers une vidéo Tokyvideo n'est pas ouvert : il est lu.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun GoogleSearch(query: String, onClose: () -> Unit, onVideo: (String) -> Unit) {
    var view by remember { mutableStateOf<WebView?>(null) }
    val pick by rememberUpdatedState(onVideo)
    BackHandler { view?.takeIf { it.canGoBack() }?.goBack() ?: onClose() }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Google : « $query » — touchez un résultat Tokyvideo pour le lire",
                color = Mig.colors.soft, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(6.dp))
            MigButton("Fermer", onClick = onClose, compact = true)
        }
        Spacer(Modifier.height(6.dp))
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                            var url = request.url
                            // Lien de redirection de Google : /url?q=<lien> (ou url=<lien>)
                            if (url.host.orEmpty().contains("google.") && url.path == "/url") {
                                (url.getQueryParameter("q") ?: url.getQueryParameter("url"))?.let { url = Uri.parse(it) }
                            }
                            val target = url.toString()
                            if (WebSites.forUrl(target) != null) {
                                pick(target)
                                return true
                            }
                            return false
                        }
                    }
                    val q = "site:tokyvideo.com $query"
                    loadUrl("https://www.google.com/search?hl=fr&q=${Web.q(q)}")
                    view = this
                }
            },
            onRelease = { it.destroy() }
        )
    }
}
