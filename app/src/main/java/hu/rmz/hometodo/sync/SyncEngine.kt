package hu.rmz.hometodo.sync

import hu.rmz.hometodo.model.HomeData
import hu.rmz.hometodo.model.HomeStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.GeneralSecurityException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class SyncException(message: String, cause: Throwable? = null) : Exception(message, cause)

data class PeerInfo(val deviceId: String, val name: String)

@Serializable
data class SyncEnvelope(
    val v: Int = 1,
    val householdId: String,
    val deviceId: String,
    val deviceName: String,
    /** A küldő telefon szinkron portja, hogy a másik visszafelé is elérje. */
    val port: Int? = null,
    val sentAt: Long,
    val data: HomeData,
)

@Serializable
data class PairHello(val v: Int = 1, val deviceId: String, val deviceName: String, val pub: String)

@Serializable
data class PairGrant(val householdId: String, val key: String, val hostDeviceId: String, val hostName: String)

/** A meglévő (a háztartás kulcsát birtokló) telefon párosítási felülete. */
interface PairingHost {
    val accepting: Boolean

    /** Megjeleníti az ellenőrző kódot, és blokkolva vár a felhasználó döntésére. */
    fun confirm(peerName: String, sas: String): Boolean

    fun finished(peerName: String, ok: Boolean)
}

/** Keretezés: [típus: 1 bájt][hossz: 4 bájt][tartalom]. */
object Wire {
    const val SYNC: Byte = 'S'.code.toByte()
    const val PAIR: Byte = 'P'.code.toByte()
    const val GRANT: Byte = 'G'.code.toByte()
    const val REJECT: Byte = 'R'.code.toByte()
    private const val MAX = 32 shl 20

    fun write(out: DataOutputStream, type: Byte, payload: ByteArray) {
        out.writeByte(type.toInt())
        out.writeInt(payload.size)
        out.write(payload)
        out.flush()
    }

    fun read(inp: DataInputStream): Pair<Byte, ByteArray> {
        val type = inp.readByte()
        val len = inp.readInt()
        if (len < 0 || len > MAX) throw IOException("hibás keret")
        val b = ByteArray(len)
        inp.readFully(b)
        return type to b
    }
}

/**
 * A szinkron protokoll (R10–R13), Android-független része.
 *
 * Szinkron: a kliens elküldi a teljes állapotát (gzip + AES-GCM a háztartás kulcsával, AAD: irány + háztartás),
 * a szerver összefésüli, és visszaküldi az összefésült állapotot. A CRDT miatt a visszajátszott régi üzenet ártalmatlan.
 */
class SyncEngine(
    private val store: HomeStore,
    private val household: () -> Household?,
    private val deviceId: String,
    private val deviceName: () -> String,
    private val listenPort: () -> Int? = { null },
) {
    var pairingHost: PairingHost? = null
    var onPeerSynced: ((peer: PeerInfo, host: String?, port: Int?) -> Unit)? = null

    private val pairingBusy = AtomicBoolean(false)

    companion object {
        /** Eltérő alkalmazásverziójú telefonok is szinkronizálhatnak: az ismeretlen mezőket átugorja (R23). */
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; encodeDefaults = false }
        const val CONNECT_TIMEOUT = 4_000
        const val READ_TIMEOUT = 20_000
        const val PAIR_TIMEOUT_SEC = 180L

        fun aad(direction: String, householdId: String) = "rmzhome1|$direction|$householdId"
        const val GRANT_AAD = "rmzhome1|grant"
    }

    private fun envelope(hh: Household) = SyncEnvelope(
        householdId = hh.id, deviceId = deviceId, deviceName = deviceName(), port = listenPort(),
        sentAt = System.currentTimeMillis(), data = store.data.value,
    )

    private fun pack(hh: Household, direction: String): ByteArray =
        Crypto.seal(hh.key, Crypto.gzip(json.encodeToString(SyncEnvelope.serializer(), envelope(hh)).toByteArray()), aad(direction, hh.id))

    private fun unpack(hh: Household, payload: ByteArray, direction: String): SyncEnvelope {
        val plain = Crypto.gunzip(Crypto.open(hh.key, payload, aad(direction, hh.id)))
        val env = json.decodeFromString(SyncEnvelope.serializer(), plain.decodeToString())
        if (env.householdId != hh.id) throw SyncException("Másik háztartás")
        return env
    }

    // ------------------------------------------------------------------ szerver oldal

    /** Egy bejövő kapcsolat kiszolgálása (a hívó szálán, blokkolva). */
    fun serve(socket: Socket) {
        socket.use { s ->
            s.soTimeout = READ_TIMEOUT
            val inp = DataInputStream(BufferedInputStream(s.getInputStream()))
            val out = DataOutputStream(BufferedOutputStream(s.getOutputStream()))
            val (type, payload) = try { Wire.read(inp) } catch (e: IOException) { return }
            when (type) {
                Wire.SYNC -> serveSync(payload, out, s.inetAddress?.hostAddress)
                Wire.PAIR -> servePair(payload, out)
                else -> reject(out, "Ismeretlen kérés")
            }
        }
    }

    private fun reject(out: DataOutputStream, reason: String) {
        runCatching { Wire.write(out, Wire.REJECT, reason.toByteArray()) }
    }

    private fun serveSync(payload: ByteArray, out: DataOutputStream, remoteHost: String?) {
        val hh = household() ?: return reject(out, "A másik telefon még nincs háztartáshoz párosítva.")
        val env = try {
            unpack(hh, payload, "c2s")
        } catch (e: GeneralSecurityException) {
            return reject(out, "Hitelesítési hiba: a telefonok nem ugyanahhoz a háztartáshoz tartoznak.")
        } catch (e: Exception) {
            return reject(out, "Hibás üzenet")
        }
        store.mergeRemote(env.data)
        Wire.write(out, Wire.SYNC, pack(hh, "s2c"))
        onPeerSynced?.invoke(PeerInfo(env.deviceId, env.deviceName), remoteHost, env.port)
    }

    private fun servePair(payload: ByteArray, out: DataOutputStream) {
        val host = pairingHost
        if (host == null || !host.accepting) return reject(out, "A másik telefon nincs párosítási módban. Ott: Beállítások → Új telefon párosítása.")
        val hh = household() ?: return reject(out, "A másik telefonon még nincs háztartás.")
        if (!pairingBusy.compareAndSet(false, true)) return reject(out, "Éppen egy másik párosítás folyik.")
        try {
            val hello = try {
                json.decodeFromString(PairHello.serializer(), payload.decodeToString())
            } catch (e: Exception) {
                return reject(out, "Hibás párosítási kérés")
            }
            val kp = Crypto.ecKeyPair()
            val myPub = Crypto.encodePub(kp.public)
            val shared = try { Crypto.ecdh(kp.private, Crypto.decodePub(hello.pub)) } catch (e: Exception) {
                return reject(out, "Hibás kulcs")
            }
            Wire.write(out, Wire.PAIR, json.encodeToString(PairHello.serializer(), PairHello(deviceId = deviceId, deviceName = deviceName(), pub = myPub)).toByteArray())
            val (key, sas) = Crypto.pairSecrets(shared, hostPub = myPub, joinerPub = hello.pub)
            val ok = host.confirm(hello.deviceName, sas)
            if (!ok) {
                reject(out, "A párosítást a másik telefonon elutasították.")
                host.finished(hello.deviceName, false)
                return
            }
            val grant = PairGrant(hh.id, Crypto.b64(hh.key), deviceId, deviceName())
            val sent = runCatching {
                Wire.write(out, Wire.GRANT, Crypto.seal(key, json.encodeToString(PairGrant.serializer(), grant).toByteArray(), GRANT_AAD))
            }.isSuccess
            host.finished(hello.deviceName, sent)
        } finally {
            pairingBusy.set(false)
        }
    }

    // ------------------------------------------------------------------ kliens oldal

    private fun connect(host: String, port: Int, readTimeout: Int = READ_TIMEOUT): Socket =
        try {
            Socket().apply {
                connect(InetSocketAddress(host, port), CONNECT_TIMEOUT)
                soTimeout = readTimeout
            }
        } catch (e: IOException) {
            throw SyncException("Nem érhető el: $host:$port", e)
        }

    /** Kétirányú szinkron egy másik telefonnal. */
    fun syncWith(host: String, port: Int): PeerInfo {
        val hh = household() ?: throw SyncException("Ez a telefon még nincs háztartáshoz párosítva.")
        connect(host, port).use { s ->
            try {
                val inp = DataInputStream(BufferedInputStream(s.getInputStream()))
                val out = DataOutputStream(BufferedOutputStream(s.getOutputStream()))
                Wire.write(out, Wire.SYNC, pack(hh, "c2s"))
                val (type, payload) = Wire.read(inp)
                if (type == Wire.REJECT) throw SyncException(payload.decodeToString())
                if (type != Wire.SYNC) throw SyncException("Váratlan válasz")
                val env = unpack(hh, payload, "s2c")
                store.mergeRemote(env.data)
                return PeerInfo(env.deviceId, env.deviceName)
            } catch (e: GeneralSecurityException) {
                throw SyncException("Hitelesítési hiba: a válasz nem ettől a háztartástól jött.", e)
            } catch (e: IOException) {
                throw SyncException("Megszakadt a kapcsolat", e)
            }
        }
    }

    /**
     * Csatlakozás egy meglévő telefon háztartásához (R11).
     * @param decide megjeleníti a kódot; a visszaadott jövő a felhasználó döntése.
     * @return a megkapott háztartás; csak mindkét oldali jóváhagyás után.
     */
    fun pairWith(host: String, port: Int, decide: (hostName: String, sas: String) -> CompletableFuture<Boolean>): Pair<Household, PeerInfo> {
        val kp = Crypto.ecKeyPair()
        val myPub = Crypto.encodePub(kp.public)
        connect(host, port, readTimeout = ((PAIR_TIMEOUT_SEC + 10) * 1000).toInt()).use { s ->
            try {
                val inp = DataInputStream(BufferedInputStream(s.getInputStream()))
                val out = DataOutputStream(BufferedOutputStream(s.getOutputStream()))
                Wire.write(out, Wire.PAIR, json.encodeToString(PairHello.serializer(), PairHello(deviceId = deviceId, deviceName = deviceName(), pub = myPub)).toByteArray())
                val (t1, p1) = Wire.read(inp)
                if (t1 == Wire.REJECT) throw SyncException(p1.decodeToString())
                if (t1 != Wire.PAIR) throw SyncException("Váratlan válasz")
                val hello = json.decodeFromString(PairHello.serializer(), p1.decodeToString())
                val shared = Crypto.ecdh(kp.private, Crypto.decodePub(hello.pub))
                val (key, sas) = Crypto.pairSecrets(shared, hostPub = hello.pub, joinerPub = myPub)
                val decision = decide(hello.deviceName, sas)
                decision.whenComplete { ok, _ -> if (ok != true) runCatching { s.close() } }
                val (t2, p2) = try {
                    Wire.read(inp)
                } catch (e: IOException) {
                    if (decision.isDone && decision.getNow(false) != true) throw SyncException("Párosítás megszakítva.")
                    throw e
                }
                if (t2 == Wire.REJECT) throw SyncException(p2.decodeToString())
                if (t2 != Wire.GRANT) throw SyncException("Váratlan válasz")
                val ok = try { decision.get(PAIR_TIMEOUT_SEC, TimeUnit.SECONDS) } catch (e: Exception) { false }
                if (!ok) throw SyncException("Párosítás megszakítva.")
                val grant = json.decodeFromString(PairGrant.serializer(), Crypto.open(key, p2, GRANT_AAD).decodeToString())
                return Household(grant.householdId, Crypto.unb64(grant.key)) to PeerInfo(grant.hostDeviceId, grant.hostName)
            } catch (e: GeneralSecurityException) {
                throw SyncException("Hitelesítési hiba a párosításnál.", e)
            } catch (e: IOException) {
                throw SyncException("Megszakadt a kapcsolat", e)
            }
        }
    }

    // ------------------------------------------------------------------ tartalék: titkosított fájl (R15)

    fun exportFile(): ByteArray {
        val hh = household() ?: throw SyncException("Nincs háztartás")
        val body = pack(hh, "file")
        return "RMZHOME1".toByteArray() + body
    }

    /** @return igaz, ha változott valami. */
    fun importFile(bytes: ByteArray): Boolean {
        val hh = household() ?: throw SyncException("Nincs háztartás")
        val magic = "RMZHOME1".toByteArray()
        if (bytes.size < magic.size || !bytes.copyOf(magic.size).contentEquals(magic)) throw SyncException("Ez nem rmz-home-todo exportfájl.")
        val env = try {
            unpack(hh, bytes.copyOfRange(magic.size, bytes.size), "file")
        } catch (e: GeneralSecurityException) {
            throw SyncException("A fájl másik háztartásé vagy sérült.", e)
        }
        return store.mergeRemote(env.data)
    }
}
