package hu.rmz.hometodo

import android.app.Application
import android.content.Context
import android.os.Build
import hu.rmz.hometodo.data.ConfigRepo
import hu.rmz.hometodo.data.KeyProtector
import hu.rmz.hometodo.data.KeystoreProtector
import hu.rmz.hometodo.data.LanSync
import hu.rmz.hometodo.data.json
import hu.rmz.hometodo.data.writeAtomic
import hu.rmz.hometodo.model.HomeData
import hu.rmz.hometodo.model.HomeStore
import hu.rmz.hometodo.sync.SyncController
import hu.rmz.hometodo.sync.SyncEngine
import java.io.File

/** Az alkalmazás objektumgráfja. Tesztben hálózat nélkül, sima kulcstárolással építhető. */
class AppContainer(
    ctx: Context,
    protector: KeyProtector,
    syncFactory: ((AppContainer) -> SyncController)? = null,
) {
    private val dataFile = File(ctx.filesDir, "home.json")
    val config = ConfigRepo(File(ctx.filesDir, "config.json"), protector, Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android")

    val store = HomeStore(
        initial = runCatching { json.decodeFromString(HomeData.serializer(), dataFile.readText()) }.getOrElse { HomeData() },
        deviceId = config.value.value.deviceId,
        persist = { d -> dataFile.writeAtomic(json.encodeToString(HomeData.serializer(), d)) },
    )

    lateinit var sync: SyncController
        private set

    val engine = SyncEngine(
        store = store,
        household = { config.household() },
        deviceId = config.value.value.deviceId,
        deviceName = { config.value.value.deviceName },
        listenPort = { sync.port },
    )

    init {
        sync = syncFactory?.invoke(this) ?: LanSync(ctx.applicationContext, engine, config, store)
    }
}

class HomeApp : Application() {
    /** Tesztek felülírhatják az első hozzáférés előtt. */
    var containerFactory: (Context) -> AppContainer = { AppContainer(it, KeystoreProtector()) }

    val container: AppContainer by lazy { containerFactory(this) }
}
