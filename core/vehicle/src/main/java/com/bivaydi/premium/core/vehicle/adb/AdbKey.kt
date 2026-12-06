package com.bivaydi.premium.core.vehicle.adb

import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateCrtKey
import java.security.interfaces.RSAPrivateKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAKeyGenParameterSpec
import java.security.spec.RSAPublicKeySpec
import java.util.Base64

/**
 * ADB istemci anahtarı (RSA-2048, e = 65537). Özel anahtar yalnız uygulamanın özel dizininde PKCS#8 PEM
 * olarak saklanır (adb'nin `~/.android/adbkey` biçimi); hiçbir yere gönderilmez. Cihaza yalnız açık anahtar
 * ([publicKeyPayload]) ve 20 baytlık belirteç imzası gider.
 */
class AdbKey(
    val modulus: BigInteger,
    val publicExponent: BigInteger,
    private val privateExponent: BigInteger,
    /** Üretimdeki/okunan özgün PKCS#8 DER (CRT); yoksa CRT'siz kodlanır. */
    private val pkcs8: ByteArray? = null,
) {

    init {
        require(modulus.bitLength() == AndroidPubKey.KEY_BITS) { "Yalnız 2048-bit RSA" }
    }

    /**
     * adbd `AUTH TOKEN` belirtecini imzalar: adbd `RSA_verify(NID_sha1, token, 20, sig)` ile doğrular, yani belirteç
     * zaten SHA-1 özeti gibi ele alınır → EM = 00 01 FF…FF 00 || DigestInfo(SHA-1) || token, imza = EM^d mod n.
     */
    fun signToken(token: ByteArray): ByteArray {
        val em = AdbSignature.encodePkcs1Sha1(token, AndroidPubKey.MODULUS_BYTES)
        val s = BigInteger(1, em).modPow(privateExponent, modulus)
        return AndroidPubKey.toFixedBigEndian(s, AndroidPubKey.MODULUS_BYTES)
    }

    /** `AUTH RSAPUBLICKEY` yükü: base64(android_pubkey) + " " + ad + NUL. */
    fun publicKeyPayload(name: String = DEFAULT_NAME): ByteArray {
        val safeName = name.filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "@._-" }.ifEmpty { DEFAULT_NAME }
        val b64 = Base64.getEncoder().encodeToString(AndroidPubKey.encode(modulus, publicExponent))
        return "$b64 $safeName\u0000".toByteArray(Charsets.US_ASCII)
    }

    /** Ekranda çıkan "RSA anahtarı parmak izi" (adb: açık anahtar yükünün MD5'i, iki nokta ayrımlı). */
    fun fingerprint(): String {
        val md = java.security.MessageDigest.getInstance("MD5").digest(AndroidPubKey.encode(modulus, publicExponent))
        return md.joinToString(":") { "%02X".format(it.toInt() and 0xFF) }
    }

    fun toPkcs8Pem(): String {
        val der = pkcs8 ?: KeyFactory.getInstance("RSA")
            .generatePrivate(java.security.spec.RSAPrivateKeySpec(modulus, privateExponent)).encoded
            ?: error("PKCS#8 kodlanamadı")
        return pem(der)
    }

    companion object {
        const val DEFAULT_NAME = "bivaydi@dilink"
        private const val PEM_BEGIN = "-----BEGIN PRIVATE KEY-----"
        private const val PEM_END = "-----END PRIVATE KEY-----"

        fun generate(): AdbKey {
            val g = KeyPairGenerator.getInstance("RSA")
            g.initialize(RSAKeyGenParameterSpec(AndroidPubKey.KEY_BITS, RSAKeyGenParameterSpec.F4))
            val kp = g.generateKeyPair()
            val priv = kp.private as RSAPrivateKey
            val pub = kp.public as java.security.interfaces.RSAPublicKey
            return AdbKey(pub.modulus, pub.publicExponent, priv.privateExponent, priv.encoded)
        }

        /** PKCS#8 PEM'den yükler (CRT yoksa e = 65537 varsayılır; biz hep F4 üretiriz); geçersizse null. */
        fun fromPkcs8Pem(text: String): AdbKey? = runCatching {
            if (!text.contains(PEM_BEGIN) || !text.contains(PEM_END)) return null
            val body = text.substringAfter(PEM_BEGIN).substringBefore(PEM_END).filterNot { it.isWhitespace() }
            val der = Base64.getDecoder().decode(body)
            val priv = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(der)) as RSAPrivateKey
            val e = (priv as? RSAPrivateCrtKey)?.publicExponent ?: RSAKeyGenParameterSpec.F4
            if (priv.modulus.bitLength() != AndroidPubKey.KEY_BITS) return null
            AdbKey(priv.modulus, e, priv.privateExponent, der)
        }.getOrNull()

        /** Elle (test) anahtar: n, e, d. */
        fun of(n: BigInteger, e: BigInteger, d: BigInteger): AdbKey = AdbKey(n, e, d)

        internal fun pem(der: ByteArray): String {
            val b64 = Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(der)
            return "$PEM_BEGIN\n$b64\n$PEM_END\n"
        }

        /** JVM/Android KeyFactory ile açık anahtar nesnesi (doğrulama testleri için). */
        internal fun publicKeyOf(n: BigInteger, e: BigInteger) = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(n, e))
    }
}

/** PKCS#1 v1.5 (tip 1) imza dolgusu, SHA-1 DigestInfo ile. */
object AdbSignature {
    /** DER: SEQUENCE { SEQUENCE { OID 1.3.14.3.2.26 (sha1), NULL }, OCTET STRING(20) } */
    val SHA1_DIGEST_INFO: ByteArray = byteArrayOf(
        0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14,
    )
    const val TOKEN_SIZE = 20

    fun encodePkcs1Sha1(token: ByteArray, k: Int): ByteArray {
        require(token.size == TOKEN_SIZE) { "ADB belirteci 20 bayt olmalı (gelen ${token.size})" }
        val tLen = SHA1_DIGEST_INFO.size + token.size
        require(k >= tLen + 11) { "Anahtar çok kısa" }
        val em = ByteArray(k)
        em[0] = 0x00
        em[1] = 0x01
        val psEnd = k - tLen - 1
        for (i in 2 until psEnd) em[i] = 0xFF.toByte()
        em[psEnd] = 0x00
        System.arraycopy(SHA1_DIGEST_INFO, 0, em, psEnd + 1, SHA1_DIGEST_INFO.size)
        System.arraycopy(token, 0, em, psEnd + 1 + SHA1_DIGEST_INFO.size, token.size)
        return em
    }
}

/**
 * AOSP `libcrypto_utils/android_pubkey.cpp` biçimi (524 bayt, hepsi küçük-endian):
 *   uint32 modulus_size_words (= 64), uint32 n0inv (= -1/n[0] mod 2^32),
 *   uint8 modulus[256], uint8 rr[256] (= 2^4096 mod n), uint32 exponent.
 */
object AndroidPubKey {
    const val KEY_BITS = 2048
    const val MODULUS_BYTES = KEY_BITS / 8
    const val MODULUS_WORDS = MODULUS_BYTES / 4
    const val ENCODED_SIZE = 4 + 4 + MODULUS_BYTES + MODULUS_BYTES + 4

    private val R32: BigInteger = BigInteger.ONE.shiftLeft(32)

    fun n0inv(n: BigInteger): Int = n.mod(R32).modInverse(R32).negate().mod(R32).toLong().toInt()

    fun rr(n: BigInteger): BigInteger = BigInteger.ONE.shiftLeft(2 * KEY_BITS).mod(n)

    fun encode(n: BigInteger, e: BigInteger): ByteArray {
        require(n.bitLength() == KEY_BITS) { "Yalnız 2048-bit modül" }
        require(e.bitLength() <= 32) { "Üs 32 biti aşamaz" }
        val out = ByteArray(ENCODED_SIZE)
        AdbProtocol.putIntLe(out, 0, MODULUS_WORDS)
        AdbProtocol.putIntLe(out, 4, n0inv(n))
        toLittleEndian(n, MODULUS_BYTES).copyInto(out, 8)
        toLittleEndian(rr(n), MODULUS_BYTES).copyInto(out, 8 + MODULUS_BYTES)
        AdbProtocol.putIntLe(out, 8 + 2 * MODULUS_BYTES, e.toLong().toInt())
        return out
    }

    data class Decoded(val n: BigInteger, val e: BigInteger, val n0inv: Int, val rr: BigInteger)

    fun decode(b: ByteArray): Decoded {
        require(b.size == ENCODED_SIZE) { "Uzunluk ${b.size} ≠ $ENCODED_SIZE" }
        require(AdbProtocol.getIntLe(b, 0) == MODULUS_WORDS) { "modulus_size_words ≠ 64" }
        val n = fromLittleEndian(b, 8, MODULUS_BYTES)
        val rr = fromLittleEndian(b, 8 + MODULUS_BYTES, MODULUS_BYTES)
        val e = BigInteger.valueOf(AdbProtocol.getIntLe(b, 8 + 2 * MODULUS_BYTES).toLong() and 0xFFFFFFFFL)
        return Decoded(n, e, AdbProtocol.getIntLe(b, 4), rr)
    }

    fun toLittleEndian(v: BigInteger, size: Int): ByteArray = toFixedBigEndian(v, size).reversedArray()

    fun toFixedBigEndian(v: BigInteger, size: Int): ByteArray {
        require(v.signum() >= 0)
        val raw = v.toByteArray()
        val start = if (raw.size > size) raw.size - size else 0
        require(raw.size - start <= size && raw.copyOfRange(0, start).all { it.toInt() == 0 }) { "Değer $size bayta sığmıyor" }
        val out = ByteArray(size)
        System.arraycopy(raw, start, out, size - (raw.size - start), raw.size - start)
        return out
    }

    private fun fromLittleEndian(b: ByteArray, off: Int, len: Int): BigInteger =
        BigInteger(1, b.copyOfRange(off, off + len).reversedArray())
}
