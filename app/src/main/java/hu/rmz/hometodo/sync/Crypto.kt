package hu.rmz.hometodo.sync

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** A háztartás azonosítója és közös 256 bites kulcsa. */
class Household(val id: String, val key: ByteArray) {
    init {
        require(key.size == 32) { "A kulcs 32 bájt kell legyen" }
    }

    /** Rövid, nem titkos címke a hálózati felderítéshez (a saját háztartás telefonjainak szűrésére). */
    val tag: String get() = Crypto.hex(Crypto.sha256(("rmzhome-tag:" + id).toByteArray())).take(12)

    companion object {
        fun create(): Household = Household(Crypto.hex(Crypto.random(16)), Crypto.random(32))
    }
}

/** Kriptográfiai alapműveletek (R11, R12): AES-256-GCM, ECDH P-256, HKDF-SHA256. */
object Crypto {
    private val rng = SecureRandom()
    private const val NONCE = 12

    fun random(n: Int): ByteArray = ByteArray(n).also { rng.nextBytes(it) }

    fun sha256(vararg parts: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").run { parts.forEach { update(it) }; digest() }

    fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }

    fun b64(b: ByteArray): String = Base64.getEncoder().encodeToString(b)
    fun unb64(s: String): ByteArray = Base64.getDecoder().decode(s)

    /** nonce(12) || AES-GCM(ciphertext + tag). Az [aad] hitelesített, de nem titkosított kontextus. */
    fun seal(key: ByteArray, plain: ByteArray, aad: String): ByteArray {
        val nonce = random(NONCE)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        c.updateAAD(aad.toByteArray())
        return nonce + c.doFinal(plain)
    }

    /** Kibontás; hamisított vagy rossz kulcsú adatnál [java.security.GeneralSecurityException]-t dob. */
    fun open(key: ByteArray, sealed: ByteArray, aad: String): ByteArray {
        if (sealed.size < NONCE + 16) throw javax.crypto.AEADBadTagException("túl rövid")
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, sealed, 0, NONCE))
        c.updateAAD(aad.toByteArray())
        return c.doFinal(sealed, NONCE, sealed.size - NONCE)
    }

    fun hkdf(ikm: ByteArray, salt: ByteArray, info: String, len: Int): ByteArray = hkdf(ikm, salt, info.toByteArray(), len)

    /** HKDF-SHA256 (RFC 5869). */
    fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray, len: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(salt.takeIf { it.isNotEmpty() } ?: ByteArray(32), "HmacSHA256"))
        val prk = mac.doFinal(ikm)
        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        val out = ByteArrayOutputStream()
        var t = ByteArray(0)
        var i = 1
        while (out.size() < len) {
            mac.update(t)
            mac.update(info)
            mac.update(i.toByte())
            t = mac.doFinal()
            out.write(t)
            i++
        }
        return out.toByteArray().copyOf(len)
    }

    fun ecKeyPair(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1"), rng) }.generateKeyPair()

    fun encodePub(k: PublicKey): String = b64(k.encoded)

    fun decodePub(s: String): PublicKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(unb64(s)))

    fun ecdh(priv: PrivateKey, peer: PublicKey): ByteArray =
        KeyAgreement.getInstance("ECDH").run { init(priv); doPhase(peer, true); generateSecret() }

    /**
     * Párosítási titkok a közös ECDH titokból. A sorrend rögzített (meglévő telefon, csatlakozó telefon),
     * így mindkét oldal ugyanazt kapja, közbeékelődő támadónál viszont eltér a kód.
     * @return (ideiglenes kulcs a háztartás kulcsának átadásához, 6 jegyű ellenőrző kód)
     */
    fun pairSecrets(shared: ByteArray, hostPub: String, joinerPub: String): Pair<ByteArray, String> {
        val salt = sha256(hostPub.toByteArray(), byteArrayOf(0), joinerPub.toByteArray())
        val key = hkdf(shared, salt, "rmz-home-todo pair key v1", 32)
        val sasBytes = hkdf(shared, salt, "rmz-home-todo sas v1", 4)
        val n = ((sasBytes[0].toLong() and 0xff) shl 24 or ((sasBytes[1].toLong() and 0xff) shl 16) or
            ((sasBytes[2].toLong() and 0xff) shl 8) or (sasBytes[3].toLong() and 0xff)) % 1_000_000
        val digits = "%06d".format(n)
        return key to "${digits.substring(0, 3)} ${digits.substring(3)}"
    }

    fun gzip(b: ByteArray): ByteArray = ByteArrayOutputStream().also { bo -> GZIPOutputStream(bo).use { it.write(b) } }.toByteArray()

    fun gunzip(b: ByteArray, max: Int = 64 shl 20): ByteArray = GZIPInputStream(ByteArrayInputStream(b)).use { inp ->
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = inp.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > max) throw java.io.IOException("túl nagy adat")
        }
        out.toByteArray()
    }
}
