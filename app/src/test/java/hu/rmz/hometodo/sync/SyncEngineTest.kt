package hu.rmz.hometodo.sync

import hu.rmz.hometodo.model.HomeData
import hu.rmz.hometodo.model.HomeStore
import hu.rmz.hometodo.model.conflicts
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.crypto.AEADBadTagException

/** R11, R12: kriptográfia. */
class CryptoTest {
    @Test
    fun sealOpenRoundTripAndTamperDetection() {
        val key = Crypto.random(32)
        val sealed = Crypto.seal(key, "titok".toByteArray(), "aad")
        assertEquals("titok", Crypto.open(key, sealed, "aad").decodeToString())
        assertNotEquals(Crypto.b64(sealed), Crypto.b64(Crypto.seal(key, "titok".toByteArray(), "aad"))) // friss nonce
        val tampered = sealed.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        assertThrows { Crypto.open(key, tampered, "aad") }
        assertThrows { Crypto.open(key, sealed, "másik aad") }
        assertThrows { Crypto.open(Crypto.random(32), sealed, "aad") }
    }

    @Test
    fun ecdhGivesSameSasOnBothSidesAndDifferentWithMitm() {
        val host = Crypto.ecKeyPair(); val joiner = Crypto.ecKeyPair(); val mallory = Crypto.ecKeyPair()
        val hp = Crypto.encodePub(host.public); val jp = Crypto.encodePub(joiner.public); val mp = Crypto.encodePub(mallory.public)
        val (k1, sas1) = Crypto.pairSecrets(Crypto.ecdh(host.private, Crypto.decodePub(jp)), hp, jp)
        val (k2, sas2) = Crypto.pairSecrets(Crypto.ecdh(joiner.private, Crypto.decodePub(hp)), hp, jp)
        assertEquals(sas1, sas2)
        assertArrayEquals(k1, k2)
        assertTrue(Regex("""\d{3} \d{3}""").matches(sas1))
        // közbeékelődő: mindkét fél a támadóval cserél kulcsot -> eltérő kódok
        val (_, hostSeen) = Crypto.pairSecrets(Crypto.ecdh(host.private, Crypto.decodePub(mp)), hp, mp)
        val (_, joinerSeen) = Crypto.pairSecrets(Crypto.ecdh(joiner.private, Crypto.decodePub(mp)), mp, jp)
        assertNotEquals(hostSeen, joinerSeen)
    }

    @Test
    fun hkdfMatchesRfc5869Case1() {
        val ikm = ByteArray(22) { 0x0b }
        val salt = ByteArray(13) { it.toByte() }
        val info = ByteArray(10) { (0xf0 + it).toByte() }
        assertEquals(
            "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865",
            Crypto.hex(Crypto.hkdf(ikm, salt, info, 42)),
        )
    }
}

private fun assertThrows(block: () -> Unit) {
    try { block(); fail("kivételt vártunk") } catch (e: java.security.GeneralSecurityException) { /* ok */ }
}

/** R10–R12, R15: valódi TCP kapcsolaton, két „telefonnal”. */
class SyncEngineTest {
    private val pool = Executors.newCachedThreadPool()
    private val servers = mutableListOf<ServerSocket>()

    @After
    fun tearDown() {
        servers.forEach { it.close() }
        pool.shutdownNow()
    }

    private class Phone(val id: String, var hh: Household?) {
        val store = HomeStore(HomeData(), id, persist = {})
        val engine = SyncEngine(store, { hh }, id, { "tel-$id" })
    }

    private fun serve(p: Phone): Int {
        val ss = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        servers += ss
        pool.execute {
            while (!ss.isClosed) {
                val s = runCatching { ss.accept() }.getOrNull() ?: break
                pool.execute { p.engine.serve(s) }
            }
        }
        return ss.localPort
    }

    private val localhost = "127.0.0.1"

    @Test
    fun twoWaySync() {
        val hh = Household.create()
        val a = Phone("A", hh); val b = Phone("B", hh)
        a.store.edit { addMember("Anna", 1, id = "a"); addShop("tej", 1.0, byId = "a") }
        b.store.edit { addMember("Béla", 2, id = "b"); addShop("kenyér", 1.0, byId = "b") }
        // a szerver a válasz elküldése után hívja a visszajelzést -> megvárjuk (különben versenyhelyzet)
        val serverSaw = CompletableFuture<PeerInfo>()
        a.engine.onPeerSynced = { peer, _, _ -> serverSaw.complete(peer) }
        val port = serve(a)
        val peer = b.engine.syncWith(localhost, port)
        assertEquals(PeerInfo("A", "tel-A"), peer)
        assertEquals(PeerInfo("B", "tel-B"), serverSaw.get(5, TimeUnit.SECONDS))
        assertEquals(a.store.data.value, b.store.data.value)
        assertEquals(setOf("tej", "kenyér"), a.store.data.value.liveShopping.map { it.name }.toSet())
        // ismételt szinkron: idempotens
        b.engine.syncWith(localhost, port)
        assertEquals(a.store.data.value, b.store.data.value)
    }

    @Test
    fun wrongHouseholdIsRejectedAndNothingIsWritten() {
        val a = Phone("A", Household.create()); val eve = Phone("E", Household.create())
        a.store.edit { addShop("titkos tétel", 1.0) }
        eve.store.edit { addShop("hamis", 1.0) }
        val port = serve(a)
        try {
            eve.engine.syncWith(localhost, port)
            fail("el kellett utasítani")
        } catch (e: SyncException) {
            assertTrue(e.message!!, e.message!!.contains("Hitelesítési"))
        }
        assertEquals(listOf("titkos tétel"), a.store.data.value.liveShopping.map { it.name })
        assertEquals(listOf("hamis"), eve.store.data.value.liveShopping.map { it.name })
    }

    private class Host(private val accept: Boolean) : PairingHost {
        override val accepting = true
        var sas: String? = null
        var result: Boolean? = null
        override fun confirm(peerName: String, sas: String): Boolean { this.sas = sas; return accept }
        override fun finished(peerName: String, ok: Boolean) { result = ok }
    }

    @Test
    fun pairingTransfersHouseholdAfterBothConfirmThenSyncWorks() {
        val hh = Household.create()
        val a = Phone("A", hh); val b = Phone("B", null)
        a.store.edit { addMember("Anna", 1, id = "a") }
        val host = Host(accept = true)
        a.engine.pairingHost = host
        val port = serve(a)
        var joinerSas: String? = null
        val (got, peer) = b.engine.pairWith(localhost, port) { _, sas -> joinerSas = sas; CompletableFuture.completedFuture(true) }
        assertEquals(hh.id, got.id)
        assertArrayEquals(hh.key, got.key)
        assertEquals("A", peer.deviceId)
        assertEquals(host.sas, joinerSas)
        waitFor { host.result == true }
        b.hh = got
        b.engine.syncWith(localhost, port)
        assertEquals("Anna", b.store.data.value.liveMembers.single().name)
    }

    @Test
    fun hostRejectionGivesNoKey() {
        val a = Phone("A", Household.create()); val b = Phone("B", null)
        a.engine.pairingHost = Host(accept = false)
        val port = serve(a)
        try {
            b.engine.pairWith(localhost, port) { _, _ -> CompletableFuture.completedFuture(true) }
            fail("el kellett utasítani")
        } catch (e: SyncException) {
            assertTrue(e.message!!.contains("elutasították"))
        }
        assertNull(b.hh)
    }

    @Test
    fun joinerRejectionAbortsEvenIfHostAccepts() {
        val a = Phone("A", Household.create()); val b = Phone("B", null)
        val gate = CompletableFuture<Boolean>()
        a.engine.pairingHost = object : PairingHost {
            override val accepting = true
            override fun confirm(peerName: String, sas: String) = gate.get(5, TimeUnit.SECONDS)
            override fun finished(peerName: String, ok: Boolean) {}
        }
        val port = serve(a)
        try {
            b.engine.pairWith(localhost, port) { _, _ -> gate.complete(true); CompletableFuture.completedFuture(false) }
            fail("meg kellett szakadnia")
        } catch (e: SyncException) {
            // ok
        }
    }

    @Test
    fun pairingRefusedWhenHostNotInPairingMode() {
        val a = Phone("A", Household.create()); val b = Phone("B", null)
        val port = serve(a)
        try {
            b.engine.pairWith(localhost, port) { _, _ -> CompletableFuture.completedFuture(true) }
            fail()
        } catch (e: SyncException) {
            assertTrue(e.message!!.contains("párosítási módban"))
        }
    }

    @Test
    fun encryptedFileFallback() {
        val hh = Household.create()
        val a = Phone("A", hh); val b = Phone("B", hh); val eve = Phone("E", Household.create())
        a.store.edit { addShop("alma", 2.0, "kg") }
        val file = a.engine.exportFile()
        assertFalse(file.decodeToString().contains("alma"))
        assertTrue(b.engine.importFile(file))
        assertEquals("alma", b.store.data.value.liveShopping.single().name)
        assertFalse(b.engine.importFile(file))
        try { eve.engine.importFile(file); fail() } catch (e: SyncException) { /* ok */ }
    }

    /** R19: az ütközés valódi szinkron után mindkét telefonon látszik, és bármelyiken feloldható. */
    @Test
    fun conflictShowsOnBothPhonesAndResolvesEverywhere() {
        val hh = Household.create()
        val a = Phone("A", hh); val b = Phone("B", hh)
        a.store.edit { addShop("tej", 1.0) }
        val port = serve(a)
        b.engine.syncWith(localhost, port)
        val id = a.store.data.value.liveShopping.single().id
        a.store.edit { updateShop(id, "tej", 2.0, "l", null) }
        b.store.edit { updateShop(id, "tej", 3.0, "l", null) }
        b.engine.syncWith(localhost, port)
        assertEquals(a.store.data.value, b.store.data.value)
        assertEquals(1, a.store.data.value.conflicts().size)
        assertEquals(1, b.store.data.value.conflicts().size)
        // B-n oldják fel: az A-n beírt 2 litert tartják meg
        val c = b.store.data.value.conflicts().single()
        val useOther = (c.current as hu.rmz.hometodo.model.ShopItem).amount != 2.0
        b.store.edit { resolve(c.kind, c.id, useOther) }
        b.engine.syncWith(localhost, port)
        assertTrue(a.store.data.value.conflicts().isEmpty())
        assertTrue(b.store.data.value.conflicts().isEmpty())
        assertEquals(2.0, a.store.data.value.shopping[id]!!.amount)
    }

    private fun waitFor(cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 3000
        while (!cond()) {
            if (System.currentTimeMillis() > end) fail("időtúllépés")
            Thread.sleep(10)
        }
    }
}
