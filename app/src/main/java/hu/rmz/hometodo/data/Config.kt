package hu.rmz.hometodo.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import hu.rmz.hometodo.model.OccGroup
import hu.rmz.hometodo.model.OccSort
import hu.rmz.hometodo.model.TaskSort
import hu.rmz.hometodo.model.newId
import hu.rmz.hometodo.sync.Crypto
import hu.rmz.hometodo.sync.Household
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Serializable
data class KnownPeer(val name: String, val host: String? = null, val port: Int? = null, val lastSync: Long = 0)

const val NO_REMINDER = -1

/** Csak ezen a telefonon tárolt beállítások (nem szinkronizálódnak). */
@Serializable
data class LocalConfig(
    val deviceId: String,
    val deviceName: String,
    val myMemberId: String? = null,
    val householdId: String? = null,
    /** Base64; [keyWrapped] esetén Android Keystore-ral titkosítva (R16). */
    val householdKey: String? = null,
    val keyWrapped: Boolean = false,
    val backgroundSync: Boolean = true,
    val peers: Map<String, KnownPeer> = emptyMap(),
    /** Az alkalmazás verziókódja, amely utoljára írta az adatfájlt (frissítés előtti mentéshez, R23). */
    val dataVersion: Long = 0,
    /** Az automatikus elosztás hány lezárt hetet vegyen figyelembe (0 = egyet sem, R20). */
    val balanceWeeks: Int = 4,
    /** A feladatlista rendezése (R25). */
    val taskSort: TaskSort = TaskSort.PRIORITY,
    /** Tömör nézet: a listákban csak a cím és a felelős látszik (R32). */
    val compact: Boolean = false,
    /** A bevásárlólista kategória szerint csoportosít; hamis = üzlet szerint (R36). */
    val shopByCategory: Boolean = false,
    /** A naptárba küldés legutóbb választott naptára és emlékeztetője percben (R31); [NO_REMINDER] = nincs. */
    val calendarId: Long? = null,
    val calendarReminder: Int = 60,
    /** Az automatikus tervezés napi kerete személyenként percben (R37). */
    val dailyCapMinutes: Int = 180,
    /** A napi és heti nézet csoportosítása és rendezése (R41). */
    val occGroup: OccGroup = OccGroup.CATEGORY,
    val occSort: OccSort = OccSort.PRIORITY,
)

/** A háztartás kulcsának védelme. */
interface KeyProtector {
    fun wrap(plain: ByteArray): ByteArray
    fun unwrap(wrapped: ByteArray): ByteArray
    val wraps: Boolean
}

/** Tesztekhez és Keystore nélküli eszközökhöz: nem titkosít (az alkalmazás privát tárhelye védi). */
object PlainKeyProtector : KeyProtector {
    override fun wrap(plain: ByteArray) = plain
    override fun unwrap(wrapped: ByteArray) = wrapped
    override val wraps = false
}

/** AES-256-GCM kulcs az Android Keystore-ban; a kulcs nem hagyja el a biztonsági hardvert / rendszert. */
class KeystoreProtector(private val alias: String = "rmz-home-todo-household") : KeyProtector {
    override val wraps = true

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    override fun wrap(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        return c.iv + c.doFinal(plain)
    }

    override fun unwrap(wrapped: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, wrapped, 0, 12))
        return c.doFinal(wrapped, 12, wrapped.size - 12)
    }
}

/** Helyi fájlokhoz. Az ismeretlen mezők és értékek átugrása miatt egy újabb verzió adata is beolvasható (R23). */
val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; encodeDefaults = true; explicitNulls = false; prettyPrint = false }

/** Atomikus fájlírás: ideiglenes fájlba, majd átnevezés. */
fun File.writeAtomic(text: String) {
    parentFile?.mkdirs()
    val tmp = File(parentFile, "$name.tmp")
    tmp.writeText(text)
    if (!tmp.renameTo(this)) {
        delete()
        tmp.renameTo(this)
    }
}

class ConfigRepo(private val file: File, private val protector: KeyProtector, defaultName: String) {
    private val _value = MutableStateFlow(load(defaultName))
    val value: StateFlow<LocalConfig> = _value

    @Volatile
    private var cachedHousehold: Household? = null

    private fun load(defaultName: String): LocalConfig {
        val loaded = runCatching { json.decodeFromString(LocalConfig.serializer(), file.readText()) }.getOrNull()
        return loaded ?: LocalConfig(deviceId = newId(), deviceName = defaultName).also { file.writeAtomic(json.encodeToString(LocalConfig.serializer(), it)) }
    }

    @Synchronized
    fun update(f: (LocalConfig) -> LocalConfig) {
        val next = f(_value.value)
        if (next == _value.value) return
        _value.value = next
        file.writeAtomic(json.encodeToString(LocalConfig.serializer(), next))
    }

    fun household(): Household? {
        cachedHousehold?.let { if (it.id == _value.value.householdId) return it }
        val c = _value.value
        val id = c.householdId ?: return null
        val raw = c.householdKey ?: return null
        val key = runCatching {
            val b = Crypto.unb64(raw)
            if (c.keyWrapped) protector.unwrap(b) else b
        }.getOrNull() ?: return null
        return Household(id, key).also { cachedHousehold = it }
    }

    fun setHousehold(hh: Household) {
        val (stored, wrapped) = runCatching { protector.wrap(hh.key) to protector.wraps }.getOrElse { hh.key to false }
        cachedHousehold = hh
        update {
            it.copy(
                householdId = hh.id, householdKey = Crypto.b64(stored), keyWrapped = wrapped,
                peers = if (it.householdId == hh.id) it.peers else emptyMap(),
            )
        }
    }

    fun recordPeer(deviceId: String, name: String, host: String?, port: Int?, synced: Boolean) {
        if (deviceId == _value.value.deviceId) return
        update { c ->
            val old = c.peers[deviceId]
            val p = KnownPeer(
                name = name,
                host = host ?: old?.host,
                port = port ?: old?.port,
                lastSync = if (synced) System.currentTimeMillis() else old?.lastSync ?: 0,
            )
            c.copy(peers = c.peers + (deviceId to p))
        }
    }
}
