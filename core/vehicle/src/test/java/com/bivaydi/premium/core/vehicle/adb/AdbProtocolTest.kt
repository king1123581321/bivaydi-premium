package com.bivaydi.premium.core.vehicle.adb

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.math.BigInteger
import java.security.MessageDigest
import javax.crypto.Cipher

class AdbProtocolTest {

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    @Test fun commandConstantsAreAsciiLittleEndian() {
        fun ascii(c: Int) = String(ByteArray(4) { (c ushr (8 * it)).toByte() }, Charsets.US_ASCII)
        assertEquals("CNXN", ascii(AdbProtocol.A_CNXN))
        assertEquals("AUTH", ascii(AdbProtocol.A_AUTH))
        assertEquals("OPEN", ascii(AdbProtocol.A_OPEN))
        assertEquals("OKAY", ascii(AdbProtocol.A_OKAY))
        assertEquals("CLSE", ascii(AdbProtocol.A_CLSE))
        assertEquals("WRTE", ascii(AdbProtocol.A_WRTE))
        assertEquals("STLS", ascii(AdbProtocol.A_STLS))
        assertEquals("SYNC", ascii(AdbProtocol.A_SYNC))
    }

    @Test fun checksumIsUnsignedByteSum() {
        assertEquals(0, AdbProtocol.checksum(ByteArray(0)))
        assertEquals(562, AdbProtocol.checksum("host::\u0000".toByteArray()))
        assertEquals(255 * 3, AdbProtocol.checksum(byteArrayOf(-1, -1, -1)))
    }

    @Test fun cnxnFramingKnownBytes() {
        val b = AdbMessage.cnxn().encode()
        assertEquals(24 + 7, b.size)
        // CNXN, version 0x01000001, maxdata 1 MiB, len 7, check 562 (0x232), magic ~CNXN
        assertEquals(
            "434e584e" + "01000001" + "00001000" + "07000000" + "32020000" + "bcb1a7b1" + hex("host::\u0000".toByteArray()),
            hex(b),
        )
    }

    @Test fun roundTrip() {
        val payload = ByteArray(1000) { (it * 7).toByte() }
        val m = AdbMessage(AdbProtocol.A_WRTE, 5, 9, payload)
        val back = AdbMessage.read(ByteArrayInputStream(m.encode()))
        assertEquals(AdbProtocol.A_WRTE, back.command)
        assertEquals(5, back.arg0)
        assertEquals(9, back.arg1)
        assertArrayEquals(payload, back.payload)
    }

    @Test fun openPayloadIsNulTerminated() {
        val m = AdbMessage.open(3, "shell:id -u")
        assertEquals("shell:id -u\u0000", String(m.payload))
        assertEquals("shell:id -u", m.payloadText())
    }

    @Test fun zeroChecksumAccepted() {
        // Yeni adbd data_check = 0 gönderir.
        val b = AdbMessage(AdbProtocol.A_WRTE, 1, 2, "abc".toByteArray()).encode()
        AdbProtocol.putIntLe(b, 16, 0)
        assertEquals("abc", AdbMessage.read(ByteArrayInputStream(b)).payloadText())
    }

    @Test fun badChecksumMagicAndLengthRejected() {
        val good = AdbMessage(AdbProtocol.A_WRTE, 1, 2, "abc".toByteArray()).encode()
        val badCheck = good.copyOf().also { AdbProtocol.putIntLe(it, 16, 1) }
        val badMagic = good.copyOf().also { AdbProtocol.putIntLe(it, 20, 0) }
        val badLen = good.copyOf().also { AdbProtocol.putIntLe(it, 12, AdbProtocol.MAX_ACCEPTED_PAYLOAD + 1) }
        for (b in listOf(badCheck, badMagic, badLen)) {
            try {
                AdbMessage.read(ByteArrayInputStream(b)); fail("hata bekleniyordu")
            } catch (e: AdbProtocolException) { /* beklenen */ }
        }
        try {
            AdbMessage.read(ByteArrayInputStream(good.copyOf(25))); fail("kısa yük")
        } catch (e: EOFException) { /* beklenen */ }
    }

    // ---------------------------------------------------------------- RSA / android_pubkey

    /** Bağımsız (Python) hesaplanmış vektör: n = 2^2047 | (0x1234567890ABCDEF << 500) | 0xD1B54A32D192ED03, e = 65537. */
    @Test fun androidPubKeyKnownVector() {
        val n = BigInteger.ONE.shiftLeft(2047)
            .or(BigInteger("1234567890ABCDEF", 16).shiftLeft(500))
            .or(BigInteger("D1B54A32D192ED03", 16))
        val enc = AndroidPubKey.encode(n, BigInteger.valueOf(65537))
        assertEquals(524, enc.size)
        assertEquals(0x5bb71a55, AndroidPubKey.n0inv(n))
        assertEquals("40000000551ab75b03ed92d1324ab5d1", hex(enc.copyOf(16)))
        assertEquals(
            "119c15e39a33c35b41ba7050a0935f7136673081022f014b9aca9aedfbb46c72",
            hex(MessageDigest.getInstance("SHA-256").digest(enc)),
        )
        val d = AndroidPubKey.decode(enc)
        assertEquals(n, d.n)
        assertEquals(BigInteger.valueOf(65537), d.e)
        assertEquals(BigInteger.ONE.shiftLeft(4096).mod(n), d.rr)
    }

    @Test fun generatedKeyInvariants() {
        val k = AdbKey.generate()
        val enc = AndroidPubKey.encode(k.modulus, k.publicExponent)
        val d = AndroidPubKey.decode(enc)
        assertEquals(k.modulus, d.n)
        // n0inv * n ≡ -1 (mod 2^32)
        val r32 = BigInteger.ONE.shiftLeft(32)
        val prod = BigInteger.valueOf(d.n0inv.toLong() and 0xFFFFFFFFL).multiply(k.modulus).mod(r32)
        assertEquals(r32.subtract(BigInteger.ONE), prod)
        // Yük: base64 + " ad" + NUL
        val payload = String(k.publicKeyPayload("bivaydi@dilink"), Charsets.US_ASCII)
        assertTrue(payload.endsWith(" bivaydi@dilink\u0000"))
        assertArrayEquals(enc, java.util.Base64.getDecoder().decode(payload.substringBefore(' ')))
        // Ad süzgeci: boşluk/denetim karakteri yüke girmez
        assertTrue(String(k.publicKeyPayload("a b\nc")).endsWith(" abc\u0000"))
        assertEquals(47, k.fingerprint().length)
    }

    @Test fun signatureVerifiesAsPkcs1Sha1() {
        val k = AdbKey.generate()
        val token = ByteArray(20) { (it * 13 + 1).toByte() }
        val sig = k.signToken(token)
        assertEquals(256, sig.size)
        // Bağımsız doğrulama: JCE açık anahtarla PKCS#1 tip-1 dolgusunu söker → DigestInfo(SHA-1) || token.
        val c = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        c.init(Cipher.DECRYPT_MODE, AdbKey.publicKeyOf(k.modulus, k.publicExponent))
        val plain = c.doFinal(sig)
        assertArrayEquals(AdbSignature.SHA1_DIGEST_INFO + token, plain)
    }

    @Test fun paddingLayout() {
        val em = AdbSignature.encodePkcs1Sha1(ByteArray(20), 256)
        assertEquals(0, em[0].toInt())
        assertEquals(1, em[1].toInt())
        assertEquals(256 - 35 - 1, (2 until 256).first { em[it].toInt() != -1 })
        assertEquals(0, em[256 - 35 - 1].toInt())
    }

    @Test fun pemRoundTrip() {
        val k = AdbKey.generate()
        val pem = k.toPkcs8Pem()
        assertTrue(pem.startsWith("-----BEGIN PRIVATE KEY-----\n"))
        val back = AdbKey.fromPkcs8Pem(pem)!!
        assertEquals(k.modulus, back.modulus)
        val token = ByteArray(20) { it.toByte() }
        assertArrayEquals(k.signToken(token), back.signToken(token))
        assertEquals(null, AdbKey.fromPkcs8Pem("çöp"))
    }
}
