package hu.rmz.hometodo

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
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
    /** Az időbélyegek órája; tesztben rögzíthető. */
    now: () -> Long = System::currentTimeMillis,
) {
    private val dataFile = File(ctx.filesDir, "home.json")
    val config = ConfigRepo(File(ctx.filesDir, "config.json"), protector, Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android")

    /** Az alkalmazás verziója, a mentésekhez. */
    val appVersion: String
    private val versionCode: Long

    init {
        val info = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }.getOrNull()
        appVersion = info?.versionName ?: "?"
        versionCode = info?.let { PackageInfoCompat.getLongVersionCode(it) } ?: 0
    }

    val store = HomeStore(
        initial = loadData(),
        deviceId = config.value.value.deviceId,
        persist = { d -> dataFile.writeAtomic(json.encodeToString(HomeData.serializer(), d)) },
        now = now,
    )

    /**
     * Az adatfájl betöltése adatvesztés nélkül (R23):
     * - új alkalmazásverzió első indításakor a régi fájlról másolat készül (home.v<régi verzió>.bak.json);
     * - ha a fájl nem olvasható, félrerakjuk (home.broken-<idő>.json), és nem írjuk felül.
     */
    private fun loadData(): HomeData {
        if (!dataFile.exists()) return HomeData()
        val last = config.value.value.dataVersion
        if (last != versionCode) {
            runCatching { dataFile.copyTo(File(dataFile.parentFile, "home.v$last.bak.json"), overwrite = true) }
            config.update { it.copy(dataVersion = versionCode) }
        }
        return runCatching { json.decodeFromString(HomeData.serializer(), dataFile.readText()) }.getOrElse {
            runCatching { dataFile.copyTo(File(dataFile.parentFile, "home.broken-${System.currentTimeMillis()}.json")) }
            HomeData()
        }
    }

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
        store.seedDefaults()
        sync = syncFactory?.invoke(this) ?: LanSync(ctx.applicationContext, engine, config, store)
    }
}

class HomeApp : Application() {
    /** Tesztek felülírhatják az első hozzáférés előtt. */
    var containerFactory: (Context) -> AppContainer = { AppContainer(it, KeystoreProtector()) }

    val container: AppContainer by lazy { containerFactory(this) }
}
