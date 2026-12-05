package hu.rmz.hometodo.data

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.util.Log
import hu.rmz.hometodo.model.HomeStore
import hu.rmz.hometodo.sync.FoundDevice
import hu.rmz.hometodo.sync.PairRole
import hu.rmz.hometodo.sync.PairStage
import hu.rmz.hometodo.sync.PairUi
import hu.rmz.hometodo.sync.PairingHost
import hu.rmz.hometodo.sync.SyncController
import hu.rmz.hometodo.sync.SyncEngine
import hu.rmz.hometodo.sync.SyncStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

private const val TAG = "LanSync"
private const val SERVICE_TYPE = "_rmzhome._tcp."
private const val PREFERRED_PORT = 47821

/**
 * Szerver nélküli szinkron a helyi hálózaton (R10, R14):
 * TCP szerver + NSD (mDNS) hirdetés és felderítés, módosítás után késleltetett, és időszakos szinkron.
 */
class LanSync(
    private val ctx: Context,
    private val engine: SyncEngine,
    private val config: ConfigRepo,
    store: HomeStore,
) : SyncController {

    private val _status = MutableStateFlow(SyncStatus())
    override val status: StateFlow<SyncStatus> = _status
    private val _pairing = MutableStateFlow(PairUi())
    override val pairing: StateFlow<PairUi> = _pairing
    private val _found = MutableStateFlow(emptyList<FoundDevice>())
    override val found: StateFlow<List<FoundDevice>> = _found

    private val io = Executors.newCachedThreadPool()
    private val sched = Executors.newSingleThreadScheduledExecutor()
    private val nsd: NsdManager? = runCatching { ctx.getSystemService(NsdManager::class.java) }.getOrNull()

    private val holders = mutableSetOf<String>()
    private var server: ServerSocket? = null
    private var registration: NsdManager.RegistrationListener? = null
    private var periodic: ScheduledFuture<*>? = null
    private var pending: ScheduledFuture<*>? = null
    @Volatile private var scanning = false
    @Volatile private var hostDecision: CompletableFuture<Boolean>? = null
    @Volatile private var joinDecision: CompletableFuture<Boolean>? = null

    override val port: Int? get() = server?.localPort

    init {
        engine.onPeerSynced = { peer, host, port ->
            config.recordPeer(peer.deviceId, peer.name, host, port, synced = true)
            _status.value = _status.value.copy(lastSyncAt = System.currentTimeMillis(), lastPeer = peer.name, message = null, error = false)
        }
        engine.pairingHost = object : PairingHost {
            override val accepting: Boolean get() = _pairing.value.role == PairRole.HOST

            override fun confirm(peerName: String, sas: String): Boolean {
                val f = CompletableFuture<Boolean>()
                hostDecision = f
                _pairing.value = PairUi(PairRole.HOST, PairStage.CONFIRM, peerName, sas)
                return runCatching { f.get(SyncEngine.PAIR_TIMEOUT_SEC, TimeUnit.SECONDS) }.getOrDefault(false)
            }

            override fun finished(peerName: String, ok: Boolean) {
                _pairing.value = if (ok) PairUi(PairRole.HOST, PairStage.SUCCESS, peerName, message = "$peerName csatlakozott a háztartáshoz.")
                else PairUi(PairRole.HOST, PairStage.FAILED, peerName, message = "A párosítás nem sikerült vagy el lett utasítva.")
            }
        }
        store.onLocalChange { requestSoon() }
    }

    // ------------------------------------------------------------------ életciklus

    @Synchronized
    override fun start(tag: String) {
        holders += tag
        ensureServer()
    }

    @Synchronized
    override fun stop(tag: String) {
        holders -= tag
        if (holders.isEmpty()) stopServer()
    }

    @Synchronized
    override fun householdChanged() {
        stopServer()
        ensureServer()
    }

    @Synchronized
    private fun ensureServer() {
        if (holders.isEmpty() || server != null) return
        val hh = config.household() ?: return
        val ss = runCatching { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(PREFERRED_PORT)) } }
            .recoverCatching { ServerSocket(0) }
            .getOrElse { Log.w(TAG, "Nem indult a szerver", it); return }
        server = ss
        io.execute {
            while (!ss.isClosed) {
                val s = runCatching { ss.accept() }.getOrNull() ?: break
                io.execute { runCatching { engine.serve(s) }.onFailure { Log.w(TAG, "serve", it) } }
            }
        }
        register(ss.localPort, hh.tag)
        periodic = sched.scheduleWithFixedDelay({ doSync() }, 2, 10 * 60, TimeUnit.SECONDS)
        _status.value = _status.value.copy(running = true)
    }

    @Synchronized
    private fun stopServer() {
        periodic?.cancel(false)
        periodic = null
        unregister()
        runCatching { server?.close() }
        server = null
        _status.value = _status.value.copy(running = false)
    }

    private fun register(port: Int, tag: String) {
        val mgr = nsd ?: return
        val c = config.value.value
        val info = NsdServiceInfo().apply {
            serviceName = "rmzhome-" + c.deviceId.take(8)
            serviceType = SERVICE_TYPE
            setPort(port)
            setAttribute("dev", c.deviceId)
            setAttribute("name", c.deviceName.take(60))
            setAttribute("hh", tag)
        }
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) { Log.i(TAG, "NSD regisztrálva: ${i.serviceName}") }
            override fun onRegistrationFailed(i: NsdServiceInfo, code: Int) { Log.w(TAG, "NSD regisztráció hiba: $code") }
            override fun onServiceUnregistered(i: NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo, code: Int) {}
        }
        registration = l
        runCatching { mgr.registerService(info, NsdManager.PROTOCOL_DNS_SD, l) }.onFailure { Log.w(TAG, "NSD", it) }
    }

    private fun unregister() {
        val l = registration ?: return
        registration = null
        runCatching { nsd?.unregisterService(l) }
    }

    // ------------------------------------------------------------------ felderítés

    /** Blokkoló felderítés [timeoutMs] ideig; a feloldott eszközöket adja vissza. */
    private fun discover(timeoutMs: Long): List<FoundDevice> {
        val mgr = nsd ?: return emptyList()
        val wifi = ctx.applicationContext.getSystemService(WifiManager::class.java)
        val lock = runCatching { wifi?.createMulticastLock("rmzhome")?.apply { setReferenceCounted(false); acquire() } }.getOrNull()
        val queue = LinkedBlockingQueue<NsdServiceInfo>()
        val results = LinkedHashMap<String, FoundDevice>()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { Log.w(TAG, "discovery hiba $errorCode") }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onServiceFound(info: NsdServiceInfo) { if (info.serviceName.startsWith("rmzhome-")) queue.offer(info) }
            override fun onServiceLost(info: NsdServiceInfo) {}
        }
        try {
            mgr.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
            val end = System.currentTimeMillis() + timeoutMs
            val seen = HashSet<String>()
            while (true) {
                val left = end - System.currentTimeMillis()
                if (left <= 0) break
                val info = queue.poll(left, TimeUnit.MILLISECONDS) ?: break
                if (!seen.add(info.serviceName)) continue
                resolve(mgr, info)?.let { results[it.deviceId] = it }
            }
        } catch (e: Exception) {
            Log.w(TAG, "discover", e)
        } finally {
            runCatching { mgr.stopServiceDiscovery(listener) }
            runCatching { lock?.release() }
        }
        return results.values.filter { it.deviceId != config.value.value.deviceId }
    }

    @Suppress("DEPRECATION")
    private fun resolve(mgr: NsdManager, info: NsdServiceInfo): FoundDevice? {
        val latch = CountDownLatch(1)
        var out: FoundDevice? = null
        mgr.resolveService(info, object : NsdManager.ResolveListener {
            override fun onResolveFailed(i: NsdServiceInfo, errorCode: Int) { latch.countDown() }
            override fun onServiceResolved(i: NsdServiceInfo) {
                val a = i.attributes
                val dev = a["dev"]?.decodeToString()
                val host = i.host?.hostAddress
                if (dev != null && host != null) {
                    out = FoundDevice(dev, a["name"]?.decodeToString() ?: i.serviceName, host, i.port, a["hh"]?.decodeToString())
                }
                latch.countDown()
            }
        })
        latch.await(3, TimeUnit.SECONDS)
        return out
    }

    override fun startScan() {
        if (scanning) return
        scanning = true
        _found.value = emptyList()
        io.execute {
            while (scanning) {
                val r = discover(4000)
                if (!scanning) break
                val merged = (_found.value.associateBy { it.deviceId } + r.associateBy { it.deviceId }).values.toList()
                _found.value = merged.sortedBy { it.name }
            }
        }
    }

    override fun stopScan() {
        scanning = false
    }

    // ------------------------------------------------------------------ szinkron

    private fun requestSoon() {
        if (config.household() == null) return
        synchronized(this) {
            pending?.cancel(false)
            pending = sched.schedule({ doSync() }, 1500, TimeUnit.MILLISECONDS)
        }
    }

    override fun syncNow() {
        sched.execute { doSync() }
    }

    private fun doSync() {
        val hh = config.household() ?: return
        _status.value = _status.value.copy(busy = true)
        val synced = LinkedHashMap<String, String>()
        var lastError: String? = null
        try {
            for ((id, p) in config.value.value.peers) {
                val host = p.host ?: continue
                val port = p.port ?: continue
                try {
                    val peer = engine.syncWith(host, port)
                    config.recordPeer(peer.deviceId, peer.name, host, port, synced = true)
                    synced[peer.deviceId] = peer.name
                } catch (e: Exception) {
                    Log.i(TAG, "Ismert társ nem elérhető ($id): ${e.message}")
                    lastError = e.message
                }
            }
            val found = discover(3500).filter { it.tag == hh.tag && it.deviceId !in synced }
            for (f in found) {
                try {
                    val peer = engine.syncWith(f.host, f.port)
                    config.recordPeer(peer.deviceId, peer.name, f.host, f.port, synced = true)
                    synced[peer.deviceId] = peer.name
                } catch (e: Exception) {
                    lastError = e.message
                }
            }
        } finally {
            _status.value = if (synced.isNotEmpty()) {
                _status.value.copy(busy = false, lastSyncAt = System.currentTimeMillis(), lastPeer = synced.values.joinToString(", "), message = null, error = false)
            } else {
                _status.value.copy(busy = false, message = if (config.value.value.peers.isEmpty()) "Még nincs párosított telefon." else "Nem található másik telefon a hálózaton." + (lastError?.let { " ($it)" } ?: ""), error = true)
            }
        }
    }

    // ------------------------------------------------------------------ párosítás (R11)

    override fun startHosting() {
        start("pairing")
        _pairing.value = PairUi(PairRole.HOST, PairStage.WAITING)
    }

    override fun answerHost(ok: Boolean) {
        hostDecision?.complete(ok)
        hostDecision = null
        if (ok) _pairing.value = _pairing.value.copy(stage = PairStage.WAIT_OTHER)
    }

    override fun join(host: String, port: Int, name: String) {
        stopScan()
        _pairing.value = PairUi(PairRole.JOIN, PairStage.CONNECTING, name)
        io.execute {
            try {
                val (hh, peer) = engine.pairWith(host, port) { hostName, sas ->
                    val f = CompletableFuture<Boolean>()
                    joinDecision = f
                    _pairing.value = PairUi(PairRole.JOIN, PairStage.CONFIRM, hostName, sas)
                    f
                }
                config.setHousehold(hh)
                config.recordPeer(peer.deviceId, peer.name, host, port, synced = false)
                runCatching { engine.syncWith(host, port) }.onSuccess {
                    config.recordPeer(it.deviceId, it.name, host, port, synced = true)
                    _status.value = _status.value.copy(lastSyncAt = System.currentTimeMillis(), lastPeer = it.name, message = null, error = false)
                }
                householdChanged()
                _pairing.value = PairUi(PairRole.JOIN, PairStage.SUCCESS, peer.name, message = "Csatlakoztál: ${peer.name}")
            } catch (e: Exception) {
                _pairing.value = PairUi(PairRole.JOIN, PairStage.FAILED, name, message = e.message ?: "Sikertelen párosítás")
            }
        }
    }

    override fun answerJoin(ok: Boolean) {
        joinDecision?.complete(ok)
        joinDecision = null
        if (ok) _pairing.value = _pairing.value.copy(stage = PairStage.WAIT_OTHER)
    }

    override fun endPairing() {
        hostDecision?.complete(false)
        joinDecision?.complete(false)
        stopScan()
        val wasHost = _pairing.value.role == PairRole.HOST
        _pairing.value = PairUi()
        if (wasHost) stop("pairing")
    }

    override fun localAddresses(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .filter { it.isSiteLocalAddress }
            .mapNotNull { it.hostAddress }
    }.getOrDefault(emptyList())
}
