package hu.rmz.hometodo.sync

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class SyncStatus(
    val running: Boolean = false,
    val busy: Boolean = false,
    val lastSyncAt: Long = 0,
    val lastPeer: String? = null,
    val message: String? = null,
    val error: Boolean = false,
)

enum class PairRole { NONE, HOST, JOIN }
enum class PairStage { IDLE, WAITING, CONNECTING, CONFIRM, WAIT_OTHER, SUCCESS, FAILED }

data class PairUi(
    val role: PairRole = PairRole.NONE,
    val stage: PairStage = PairStage.IDLE,
    val peerName: String? = null,
    val sas: String? = null,
    val message: String? = null,
)

data class FoundDevice(val deviceId: String, val name: String, val host: String, val port: Int, val tag: String?)

/** Amit a felület a szinkronból lát. */
interface SyncController {
    val status: StateFlow<SyncStatus>
    val pairing: StateFlow<PairUi>
    val found: StateFlow<List<FoundDevice>>
    val port: Int?

    fun start(tag: String)
    fun stop(tag: String)
    /** A háztartás létrejött / megváltozott: szerver (újra)indítása, ha kell. */
    fun householdChanged()
    fun syncNow()

    fun startHosting()
    fun answerHost(ok: Boolean)
    fun startScan()
    fun stopScan()
    fun join(host: String, port: Int, name: String)
    fun answerJoin(ok: Boolean)
    fun endPairing()

    fun localAddresses(): List<String>
}

/** Hálózat nélküli változat (tesztekhez). */
class NoopSync : SyncController {
    override val status = MutableStateFlow(SyncStatus())
    override val pairing = MutableStateFlow(PairUi())
    override val found = MutableStateFlow(emptyList<FoundDevice>())
    override val port: Int? = null
    var syncRequests = 0

    override fun start(tag: String) {}
    override fun stop(tag: String) {}
    override fun householdChanged() {}
    override fun syncNow() { syncRequests++ }
    override fun startHosting() { pairing.value = PairUi(PairRole.HOST, PairStage.WAITING) }
    override fun answerHost(ok: Boolean) {}
    override fun startScan() {}
    override fun stopScan() {}
    override fun join(host: String, port: Int, name: String) {}
    override fun answerJoin(ok: Boolean) {}
    override fun endPairing() { pairing.value = PairUi() }
    override fun localAddresses(): List<String> = emptyList()
}
