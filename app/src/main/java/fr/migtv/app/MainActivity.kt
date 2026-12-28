package fr.migtv.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.ui.PlayerView

class MainActivity : ComponentActivity() {
    /** Lien reçu par « Partager » (Chrome…), à ouvrir dans la source web. */
    private val sharedLink = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Téléviseur détecté (« Ouvrir » après installation arrive ici) ou interface TV choisie à la main.
        if (DeviceUi.wantsTv(this, intent)) {
            startActivity(Intent(this, TvActivity::class.java))
            finish()
            return
        }
        DebugLog.init(applicationContext)
        if (savedInstanceState == null) readShare(intent)
        setContent { MigApp(sharedLink) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readShare(intent)
    }

    private fun readShare(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        sharedLink.value = intent.getStringExtra(Intent.EXTRA_TEXT)?.let(Web::firstUrl)
    }
}

@Composable
private fun MigApp(sharedLink: MutableState<String?>, vm: PlayerViewModel = viewModel(), cat: CatalogViewModel = viewModel(),
    cast: CastViewModel = viewModel(), web: WebViewModel = viewModel()
) {
    val activity = LocalContext.current as ComponentActivity
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val fullscreen = vm.playing && landscape && !cast.casting

    val version = remember {
        runCatching { activity.packageManager.getPackageInfo(activity.packageName, 0).versionName }
            .getOrNull().orEmpty()
    }

    // Thème choisi, mémorisé sur le téléphone.
    val uiPrefs = remember { activity.getSharedPreferences("ui", Context.MODE_PRIVATE) }
    var skin by remember { mutableStateOf(Skin.from(uiPrefs.getString("skin", null))) }
    var choosingSkin by remember { mutableStateOf(false) }
    // Affichage riche (logos, affiches, guide TV) ou simple (listes de texte), mémorisé.
    var rich by remember { mutableStateOf(uiPrefs.getBoolean("rich", false)) }
    // Source affichée hors lecture : listes IPTV ou vidéos web (mémorisée).
    var webSource by remember { mutableStateOf(uiPrefs.getBoolean("web", false)) }
    fun setSource(w: Boolean) {
        webSource = w
        uiPrefs.edit().putBoolean("web", w).apply()
    }

    // Fond clair : icônes sombres dans les barres système (et inversement).
    SideEffect {
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        val light = !skin.palette().dark
        controller.isAppearanceLightStatusBars = light
        controller.isAppearanceLightNavigationBars = light
    }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.onAppStopped() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.onAppStarted() }

    // Barres système masquées en plein écran.
    DisposableEffect(fullscreen) {
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (fullscreen) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
    }

    // Quitter le lecteur ramène en portrait libre.
    fun leavePlayer() {
        cast.stopCasting()
        vm.stop()
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
    BackHandler(enabled = vm.playing) { leavePlayer() }
    BackHandler(enabled = !vm.playing && webSource && web.searched != null) { web.clearSearch() }

    // Page partagée vers MigTV : source web, puis lecture (remplace la lecture en cours).
    val link = sharedLink.value
    LaunchedEffect(link) {
        if (link == null) return@LaunchedEffect
        sharedLink.value = null
        if (vm.playing) leavePlayer()
        setSource(true)
        web.open(link) { vm.play(it) }
    }

    // Pendant un cast, le lecteur local lâche le flux ; il le reprend à la fin de la diffusion.
    DisposableEffect(cast, vm) {
        cast.onCastStart = vm::releaseStream
        onDispose { cast.onCastStart = null }
    }
    var wasCasting by remember { mutableStateOf(false) }
    LaunchedEffect(cast.casting) {
        if (wasCasting && !cast.casting && vm.playing) vm.retry()
        wasCasting = cast.casting
    }

    // Android 13+ : la notification du relais (conversion audio) exige une autorisation.
    val notifPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {}
    LaunchedEffect(cast.converting) {
        if (cast.converting && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    MigTheme(skin) {
        CastPicker(cast)
        if (choosingSkin) {
            ThemePicker(
                current = skin,
                onPick = { skin = it; uiPrefs.edit().putString("skin", it.name).apply() },
                rich = rich,
                onRich = { rich = it; uiPrefs.edit().putBoolean("rich", it).apply() },
                onTv = { DeviceUi.switchToTv(activity) },
                onDismiss = { choosingSkin = false }
            )
        }
        if (fullscreen) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                VideoPlayer(vm, Modifier.fillMaxSize())
                PlayerError(vm, Modifier.align(Alignment.Center))
            }
        } else {
            val title = when {
                vm.playing -> vm.entry?.name ?: "Lecture"
                webSource -> "Vidéos web"
                cat.starting -> "MigTV"
                cat.formProfile != null -> if (cat.formProfile?.id.isNullOrEmpty()) "Nouveau profil" else "Modifier le profil"
                cat.active == null -> "Mes profils"
                else -> cat.active?.name.orEmpty()
            }
            MigWindow(
                title = title,
                modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                    .padding(if (skin == Skin.WIN95) 6.dp else 0.dp),
                fill = true,
                version = "v$version",
                onTheme = { choosingSkin = true }
            ) {
                if (vm.playing) {
                    Column(Modifier.fillMaxSize()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            MigButton("< Retour", onClick = ::leavePlayer, compact = true)
                            Spacer(Modifier.weight(1f))
                            val current = vm.entry
                            if (cast.available && current != null && !cast.casting) {
                                MigButton("Caster", onClick = { cast.openPicker(current) }, compact = true)
                                Spacer(Modifier.width(6.dp))
                            }
                            MigButton("Plein écran", onClick = {
                                activity.requestedOrientation =
                                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            }, compact = true)
                        }
                        Spacer(Modifier.height(8.dp))
                        if (cast.casting) {
                            CastPanel(cast)
                        } else {
                            Box(Modifier.fillMaxWidth().height(260.dp).background(Color.Black)) {
                                VideoPlayer(vm, Modifier.fillMaxSize())
                                PlayerError(vm, Modifier.align(Alignment.Center))
                            }
                            cast.status?.let {
                                Spacer(Modifier.height(8.dp))
                                Text(it, color = Mig.colors.soft)
                            }
                        }
                    }
                } else {
                    SourceSwitch(webSource, ::setSource)
                    Spacer(Modifier.height(8.dp))
                    if (webSource) {
                        WebScreen(web, onPlay = { vm.play(it) })
                    } else if (cat.starting) {
                        StartingScreen()
                    } else if (cat.formProfile != null) {
                        ProfileForm(cat, cat.formProfile!!)
                    } else if (cat.active == null) {
                        ProfilesScreen(cat)
                    } else {
                        CatalogScreen(cat, rich, onPlay = { cat.watched(it); vm.play(it) })
                    }
                }
            }
        }
    }
}

/** Affiche le lecteur du ViewModel ; ne le libère pas (il appartient au ViewModel). */
@Composable
private fun VideoPlayer(vm: PlayerViewModel, modifier: Modifier) {
    AndroidView(
        factory = { PlayerView(it).apply { player = vm.player } },
        update = { it.player = vm.player },
        onRelease = { it.player = null },
        modifier = modifier
    )
}

@Composable
private fun PlayerError(vm: PlayerViewModel, modifier: Modifier) {
    val message = vm.error ?: return
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(message, color = Color.White)
        Spacer(Modifier.height(8.dp))
        MigButton("Réessayer", onClick = vm::retry)
    }
}
