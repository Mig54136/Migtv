package fr.migtv.app

import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel

fun isTelevision(context: Context): Boolean =
    (context.getSystemService(Context.UI_MODE_SERVICE) as UiModeManager).currentModeType ==
        Configuration.UI_MODE_TYPE_TELEVISION ||
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

/** Choix de l'interface : détection du téléviseur, sauf choix manuel (préférence `ui`/`tv`). */
object DeviceUi {
    private const val FORCE_MOBILE = "mobile"
    private fun prefs(c: Context) = c.getSharedPreferences("ui", Context.MODE_PRIVATE)

    /** Vrai si l'ouverture de [MainActivity] par [intent] doit mener à l'interface TV. */
    fun wantsTv(c: Context, intent: Intent?): Boolean = when {
        intent?.getBooleanExtra(FORCE_MOBILE, false) == true -> false
        isTelevision(c) -> true
        intent?.action == Intent.ACTION_SEND -> false // page partagée : lue par l'interface du téléphone
        else -> prefs(c).getBoolean("tv", false)
    }

    /** Box Android non reconnue comme téléviseur : ce choix est mémorisé. */
    fun switchToTv(a: Activity) {
        prefs(a).edit().putBoolean("tv", true).apply()
        a.startActivity(Intent(a, TvActivity::class.java))
        a.finish()
    }

    /**
     * Sur un vrai téléviseur, le choix ne vaut que pour cette fois : l'interface du téléphone ne montre
     * pas le focus, on ne pourrait plus en sortir à la télécommande.
     */
    fun switchToMobile(a: Activity) {
        prefs(a).edit().remove("tv").apply()
        a.startActivity(Intent(a, MainActivity::class.java).putExtra(FORCE_MOBILE, true))
        a.finish()
    }
}

/**
 * Interface Android TV, distincte de celle du téléphone ([MainActivity]) : mêmes ViewModels, écrans
 * pensés pour la télécommande. Pas de Cast ici : le téléviseur lit lui-même les flux.
 */
class TvActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DebugLog.init(applicationContext)
        setContent { TvApp() }
    }
}

@Composable
private fun TvApp(vm: PlayerViewModel = viewModel(), cat: CatalogViewModel = viewModel(), web: WebViewModel = viewModel()) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ui", Context.MODE_PRIVATE) }
    var skin by remember { mutableStateOf(Skin.from(prefs.getString("skin", null))) }
    // Chaînes parmi lesquelles zapper : la liste depuis laquelle la lecture a été lancée.
    var queue by remember { mutableStateOf<List<Entry>>(emptyList()) }

    // En direct, on lâche le flux en quittant l'application (serveurs limités à une connexion)
    // et on le reprend au retour ; un film est simplement mis en pause.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (vm.entry?.kind == Kind.LIVE) vm.releaseStream() else vm.onAppStopped()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        if (vm.entry?.kind == Kind.LIVE) vm.retry() else vm.onAppStarted()
    }

    MigTheme(skin) {
        Box(Modifier.fillMaxSize().background(Mig.colors.background)) {
            // Marges de sécurité : certains téléviseurs rognent les bords de l'image.
            Box(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 27.dp)) {
                when {
                    cat.starting -> StartingScreen()
                    cat.formProfile != null -> TvProfileForm(cat, cat.formProfile!!)
                    cat.active == null -> TvProfiles(cat)
                    // Reste composé sous le lecteur : position et sélection retrouvées au retour.
                    else -> TvBrowser(
                        cat, web, playing = if (vm.playing) vm.entry else null, skin = skin,
                        onSkin = { skin = it; prefs.edit().putString("skin", it.name).apply() },
                        onPlay = { e, list -> queue = list; cat.watched(e); vm.play(e) },
                        onPlayWeb = { queue = emptyList(); vm.play(it) }
                    )
                }
            }
            if (vm.playing) {
                TvPlayer(vm, cat.epg, queue, onZap = { cat.watched(it); vm.play(it) }, onLeave = vm::stop)
            }
        }
    }
}
