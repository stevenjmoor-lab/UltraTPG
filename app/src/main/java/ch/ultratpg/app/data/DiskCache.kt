package ch.ultratpg.app.data

import java.io.File
import java.time.Instant

/**
 * Petit cache sur le téléphone : derniers départs de chaque arrêt et fiches horaires,
 * pour continuer à afficher quelque chose sans réseau.
 */
class DiskCache(private val dir: File?) {

    init {
        // Ménage : rien ne sert au-delà d'une semaine.
        runCatching {
            val limit = System.currentTimeMillis() - 7 * 24 * 3600_000L
            dir?.listFiles()?.filter { it.lastModified() < limit }?.forEach { it.delete() }
        }
    }

    private fun file(name: String): File? =
        dir?.let { File(it, name.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".json") }

    fun write(name: String, content: String) {
        val f = file(name) ?: return
        runCatching {
            f.parentFile?.mkdirs()
            val tmp = File(f.path + ".tmp")
            tmp.writeText(content)
            tmp.renameTo(f)
        }
    }

    /** Contenu et date d'enregistrement, ou null. */
    fun read(name: String): Pair<Instant, String>? {
        val f = file(name)?.takeIf { it.exists() } ?: return null
        return runCatching { Instant.ofEpochMilli(f.lastModified()) to f.readText() }.getOrNull()
    }
}
