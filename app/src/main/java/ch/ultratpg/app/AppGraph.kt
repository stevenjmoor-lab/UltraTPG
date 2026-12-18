package ch.ultratpg.app

import android.content.Context
import ch.ultratpg.app.data.StopIndex
import ch.ultratpg.app.data.TransitRepository
import ch.ultratpg.app.data.prefs.UserStore

/** Mini « injection de dépendances » : une seule instance de chaque service. */
object AppGraph {
    lateinit var repository: TransitRepository
        private set
    lateinit var store: UserStore
        private set
    lateinit var stops: StopIndex
        private set

    fun init(context: Context) {
        if (::repository.isInitialized) return
        ch.ultratpg.app.location.LocationHelper.init(context)
        repository = TransitRepository(disk = ch.ultratpg.app.data.DiskCache(java.io.File(context.applicationContext.filesDir, "offline")))
        store = UserStore(context.applicationContext)
        stops = StopIndex(context.applicationContext)
    }
}
