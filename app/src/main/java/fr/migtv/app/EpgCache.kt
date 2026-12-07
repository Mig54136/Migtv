package fr.migtv.app

import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Guide des programmes de l'affichage riche, chargé à la demande pour les chaînes visibles
 * (une requête `get_short_epg` par chaîne, 4 au plus en parallèle) et gardé en mémoire 30 min.
 * Utilisé depuis le thread principal uniquement.
 */
class EpgCache(private val scope: CoroutineScope) {
    private val data = mutableStateMapOf<String, List<Programme>>()
    private val fetchedAt = HashMap<String, Long>()
    private val pending = HashSet<String>()
    private val gate = Semaphore(4)
    private var generation = 0
    private var profile: Profile? = null

    /** Change de compte : le guide de l'ancien profil est oublié. */
    fun reset(p: Profile?) {
        profile = p
        generation++
        data.clear()
        fetchedAt.clear()
        pending.clear()
    }

    /** Programmes connus (null = pas encore chargés, vide = pas de guide pour cette chaîne). */
    operator fun get(streamId: String): List<Programme>? = data[streamId]

    fun request(streamId: String) {
        val p = profile ?: return
        val now = System.currentTimeMillis()
        val known = data[streamId]
        val fresh = fetchedAt[streamId]?.let { now - it < 30 * 60_000 } == true &&
            (known?.firstOrNull()?.endMs ?: Long.MAX_VALUE) > now
        if (fresh || !pending.add(streamId)) return
        val gen = generation
        scope.launch {
            val list = try {
                gate.withPermit { withContext(Dispatchers.IO) { Xtream.shortEpg(p.server, p.user, p.pass, streamId) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList() // Pas de guide (serveur sans EPG, erreur réseau) : on n'insiste pas avant 30 min.
            }
            if (gen != generation) return@launch
            pending.remove(streamId)
            data[streamId] = list
            fetchedAt[streamId] = System.currentTimeMillis()
        }
    }
}
