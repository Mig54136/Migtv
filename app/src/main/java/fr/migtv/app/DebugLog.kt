package fr.migtv.app

import android.content.Context
import android.content.Intent
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Journal de diagnostic (cast, relais, lecture), à partager depuis l'application.
 * Les identifiants IPTV ne doivent jamais y figurer : toute chaîne déclarée par [hide]
 * (URL de flux, utilisateur, mot de passe) est remplacée avant écriture.
 */
object DebugLog {
    private const val MAX_LINES = 600
    private const val MAX_FILE = 512_000L

    private val lines = ArrayDeque<String>()
    private val secrets = mutableSetOf<String>()
    private val io = Executors.newSingleThreadExecutor()
    private val clock = SimpleDateFormat("dd/MM HH:mm:ss.SSS", Locale.ROOT)
    private var file: File? = null
    private var header = ""

    /** À appeler au démarrage : reprend la fin du journal précédent. */
    @Synchronized
    fun init(context: Context) {
        if (file != null) return
        val f = File(context.filesDir, "debug.log")
        file = f
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
            .getOrNull().orEmpty()
        header = "MigTV $version — Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) — " +
            "${Build.MANUFACTURER} ${Build.MODEL}"
        runCatching { if (f.exists()) f.readLines().takeLast(MAX_LINES).forEach(lines::addLast) }
        log("app", "--- démarrage ---")
    }

    /** Masque [secret] (et ses variantes encodées) dans tout le journal à venir. */
    @Synchronized
    fun hide(secret: String?) {
        if (secret.isNullOrBlank() || secret.length < 3) return
        if (!secrets.add(secret)) return
        secrets += java.net.URLEncoder.encode(secret, "UTF-8")
        // Trié une fois ici, pas à chaque ligne : les plus longues d'abord (une URL complète
        // avant l'utilisateur qu'elle contient).
        sortedSecrets = secrets.sortedByDescending { it.length }
    }

    private var sortedSecrets = emptyList<String>()

    private fun clean(text: String): String {
        var t = text
        for (s in sortedSecrets) if (t.contains(s)) t = t.replace(s, "<masqué>")
        return t
    }

    @Synchronized
    fun log(tag: String, message: String) {
        val line = "${clock.format(Date())} [$tag] ${clean(message)}"
        lines.addLast(line)
        while (lines.size > MAX_LINES) lines.removeFirst()
        val f = file ?: return
        val snapshot = if (f.length() > MAX_FILE) lines.joinToString("\n", postfix = "\n") else null
        io.execute {
            runCatching { if (snapshot != null) f.writeText(snapshot) else f.appendText(line + "\n") }
        }
    }

    @Synchronized
    fun text(): String = header + "\n\n" + lines.joinToString("\n")

    /** Ouvre le partage Android (mail, messagerie, Drive…) avec le journal en texte. */
    fun share(context: Context) {
        val body = text().takeLast(400_000) // limite des échanges entre applications
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "Journal MigTV")
            .putExtra(Intent.EXTRA_TEXT, body)
        context.startActivity(Intent.createChooser(send, "Partager le journal").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
