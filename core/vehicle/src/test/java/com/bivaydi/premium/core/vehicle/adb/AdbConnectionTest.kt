package com.bivaydi.premium.core.vehicle.adb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.DataInputStream
import java.math.BigInteger
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * Sahte adbd (yerel ServerSocket) ile uçtan uca: CNXN → AUTH TOKEN → imza doğrulama → (gerekirse) açık anahtar → CNXN,
 * sonra OPEN shell: → OKAY → WRTE → CLSE.
 */
class AdbConnectionTest {

    private class FakeAdbd(
        private val trusted: MutableSet<BigInteger>,
        private val approveNewKeys: Boolean,
        private val stls: Boolean = false,
        private val noAuth: Boolean = false,
        private val outputFor: (String) -> String = { "out:$it\n" },
    ) : AutoCloseable {
        val server = ServerSocket(0)
        val port get() = server.localPort
        val opened = CopyOnWriteArrayList<String>()
        val publicKeysReceived = CopyOnWriteArrayList<String>()

        init {
            thread(isDaemon = true) {
                while (!server.isClosed) {
                    val s = runCatching { server.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) { runCatching { serve(s) }; runCatching { s.close() } }
                }
            }
        }

        private fun send(s: Socket, m: AdbMessage) { s.getOutputStream().write(m.encode()); s.getOutputStream().flush() }

        private fun serve(s: Socket) {
            val input = DataInputStream(s.getInputStream())
            val cnxn = AdbMessage.read(input)
            check(cnxn.command == AdbProtocol.A_CNXN)
            check(cnxn.payloadText() == "host::")
            if (stls) { send(s, AdbMessage(AdbProtocol.A_STLS, 0x01000000, 0)); return }
            val banner = "device::ro.product.model=SealU;features=cmd\u0000".toByteArray()
            if (!noAuth) {
                val token = ByteArray(20) { (it + 3).toByte() }
                send(s, AdbMessage.auth(AdbProtocol.AUTH_TOKEN, token))
                var ok = false
                while (!ok) {
                    val a = AdbMessage.read(input)
                    check(a.command == AdbProtocol.A_AUTH)
                    when (a.arg0) {
                        AdbProtocol.AUTH_SIGNATURE -> {
                            ok = trusted.any { n -> verify(n, token, a.payload) }
                            if (!ok) send(s, AdbMessage.auth(AdbProtocol.AUTH_TOKEN, token))
                        }
                        AdbProtocol.AUTH_RSAPUBLICKEY -> {
                            val text = a.payloadText()
                            publicKeysReceived += text
                            if (!approveNewKeys) return // kullanıcı onaylamadı: sessiz bekleme yerine kapat
                            val dec = AndroidPubKey.decode(java.util.Base64.getDecoder().decode(text.substringBefore(' ')))
                            trusted += dec.n
                            ok = true
                        }
                    }
                }
            }
            send(s, AdbMessage(AdbProtocol.A_CNXN, AdbProtocol.A_VERSION, 256 * 1024, banner))
            var remote = 100
            while (true) {
                val m = AdbMessage.read(input)
                when (m.command) {
                    AdbProtocol.A_OPEN -> {
                        val dest = m.payloadText()
                        opened += dest
                        val local = m.arg0
                        val id = remote++
                        if (!dest.startsWith("shell:")) { send(s, AdbMessage.close(0, local)); continue }
                        send(s, AdbMessage.okay(id, local))
                        val out = outputFor(dest.removePrefix("shell:")).toByteArray()
                        // İki parçada yaz, her biri için OKAY bekle.
                        val half = out.size / 2
                        for (chunk in listOf(out.copyOfRange(0, half), out.copyOfRange(half, out.size))) {
                            send(s, AdbMessage(AdbProtocol.A_WRTE, id, local, chunk))
                            val ack = AdbMessage.read(input)
                            check(ack.command == AdbProtocol.A_OKAY && ack.arg0 == local && ack.arg1 == id)
                        }
                        send(s, AdbMessage.close(id, local))
                        val cl = AdbMessage.read(input)
                        check(cl.command == AdbProtocol.A_CLSE && cl.arg0 == local && cl.arg1 == id)
                    }
                    else -> Unit
                }
            }
        }

        private fun verify(n: BigInteger, token: ByteArray, sig: ByteArray): Boolean {
            val em = BigInteger(1, sig).modPow(BigInteger.valueOf(65537), n)
            val expected = BigInteger(1, AdbSignature.encodePkcs1Sha1(token, 256))
            return em == expected
        }

        override fun close() { server.close() }
    }

    private val key = AdbKey.generate()

    @Test fun firstConnectionSendsPublicKeyThenRuns() {
        FakeAdbd(mutableSetOf(), approveNewKeys = true).use { d ->
            var awaiting = false
            val hs = AdbConnection.connect("127.0.0.1", d.port, key, allowPublicKey = true, onAwaitingApproval = { awaiting = true })
            assertTrue(hs is AdbConnection.Handshake.Connected)
            assertTrue(awaiting)
            assertEquals(1, d.publicKeysReceived.size)
            assertTrue(d.publicKeysReceived[0].endsWith(" bivaydi@dilink"))
            val c = (hs as AdbConnection.Handshake.Connected).connection
            assertTrue(c.banner.contains("SealU"))
            assertEquals("out:id -u\n", c.exec("id -u", 5_000))
            assertEquals("out:dumpsys meminfo -c\n", c.exec("dumpsys meminfo -c", 5_000))
            assertEquals(listOf("shell:id -u", "shell:dumpsys meminfo -c"), d.opened.toList())
            c.close()
        }
    }

    @Test fun trustedKeyConnectsSilently() {
        FakeAdbd(mutableSetOf(key.modulus), approveNewKeys = false).use { d ->
            val hs = AdbConnection.connect("127.0.0.1", d.port, key, allowPublicKey = false)
            assertTrue(hs is AdbConnection.Handshake.Connected)
            assertTrue(d.publicKeysReceived.isEmpty())
            (hs as AdbConnection.Handshake.Connected).connection.close()
        }
    }

    @Test fun silentModeNeverSendsPublicKey() {
        FakeAdbd(mutableSetOf(), approveNewKeys = true).use { d ->
            val hs = AdbConnection.connect("127.0.0.1", d.port, key, allowPublicKey = false)
            assertTrue(hs is AdbConnection.Handshake.NeedsApproval)
            Thread.sleep(100)
            assertTrue(d.publicKeysReceived.isEmpty())
        }
    }

    @Test fun noAuthDeviceConnects() {
        FakeAdbd(mutableSetOf(), approveNewKeys = false, noAuth = true).use { d ->
            val hs = AdbConnection.connect("127.0.0.1", d.port, key, allowPublicKey = false)
            assertTrue(hs is AdbConnection.Handshake.Connected)
        }
    }

    @Test fun tlsPortReported() {
        FakeAdbd(mutableSetOf(), approveNewKeys = false, stls = true).use { d ->
            try {
                AdbConnection.connect("127.0.0.1", d.port, key, allowPublicKey = true); fail()
            } catch (e: AdbTlsRequiredException) { /* beklenen */ }
        }
    }

    @Test fun largeOutputCapped() {
        FakeAdbd(mutableSetOf(key.modulus), approveNewKeys = false, outputFor = { "x".repeat(10_000) }).use { d ->
            val c = (AdbConnection.connect("127.0.0.1", d.port, key, false) as AdbConnection.Handshake.Connected).connection
            assertEquals(1_000, c.exec("dumpsys meminfo", 5_000, maxOutputBytes = 1_000).length)
            // Akış eşzamanı bozulmadı: sonraki komut da çalışır.
            assertEquals(10_000, c.exec("dumpsys meminfo", 5_000).length)
            c.close()
        }
    }
}
