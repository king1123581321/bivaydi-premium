package com.bivaydi.premium.core.vehicle.adb

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/** Cihaz bu portta TLS istiyor (Android 11+ Kablosuz hata ayıklama portu) — desteklenmiyor. */
class AdbTlsRequiredException : IOException("Bu port TLS istiyor (Kablosuz hata ayıklama); 'ADB over network' / tcpip 5555 gerekli")

/** Kullanıcı ekrandaki izin penceresini onaylamadı (ya da süre doldu). */
class AdbApprovalTimeoutException : IOException("Ekrandaki 'USB hata ayıklamaya izin ver' onayı gelmedi")

/** Komut süresi doldu; bağlantı kapatıldı (akış eşzamanı bozulmuş olabilir). */
class AdbCommandTimeoutException(cmd: String) : IOException("Zaman aşımı: $cmd")

/** Akış hiç açılamadan bağlantı koptu → yeniden bağlanıp bir kez denemek güvenli (komut çalışmadı). */
class AdbStaleConnectionException(cause: Throwable) : IOException("Bağlantı kopmuş: ${cause.message}", cause)

/** Cihaz `OPEN` isteğini reddetti (hizmet yok / izin yok). */
class AdbOpenRejectedException(dest: String) : IOException("Cihaz komutu açmadı: $dest")

/**
 * Tek bir ADB TCP bağlantısı (klasik, TLS'siz: `adb tcpip` / "ADB over network"). İş parçacığı güvenli değil:
 * [LocalAdb] tüm çağrıları tek kilitle sıralar. Komutlar eski (v1, ham) `shell:` hizmetiyle çalışır;
 * çıkış kodu yoktur, stdout+stderr birlikte gelir.
 */
class AdbConnection private constructor(private val socket: Socket) : Closeable {
    private val input = DataInputStream(BufferedInputStream(socket.getInputStream(), 64 * 1024))
    private val output = BufferedOutputStream(socket.getOutputStream(), 64 * 1024)
    private var nextLocalId = 1

    /** Cihazın CNXN yükü, ör. "device::ro.product.name=…;features=…". */
    var banner: String = ""
        private set
    var maxPayload: Int = AdbProtocol.MAX_PAYLOAD
        private set

    val isOpen: Boolean get() = !socket.isClosed

    sealed interface Handshake {
        class Connected(val connection: AdbConnection) : Handshake
        /** İmzamız tanınmadı; sessiz kipte açık anahtar gönderilmedi (ekranda pencere açılmasın). */
        object NeedsApproval : Handshake
    }

    private fun send(m: AdbMessage) {
        output.write(m.encode())
        output.flush()
    }

    private fun read(): AdbMessage = AdbMessage.read(input)

    /**
     * CNXN + AUTH. İlk denemede imza gönderilir; cihaz tanımazsa ve [allowPublicKey] true ise açık anahtar
     * gönderilir → araç ekranında "USB hata ayıklamaya izin verilsin mi?" penceresi çıkar ([onAwaitingApproval]).
     */
    private fun handshake(
        key: AdbKey,
        allowPublicKey: Boolean,
        readTimeoutMs: Int,
        approvalTimeoutMs: Int,
        onAwaitingApproval: () -> Unit,
    ): Handshake {
        socket.soTimeout = readTimeoutMs
        send(AdbMessage.cnxn())
        var sentSignature = false
        var sentPublicKey = false
        while (true) {
            val m = try {
                read()
            } catch (e: SocketTimeoutException) {
                throw if (sentPublicKey) AdbApprovalTimeoutException() else e
            }
            when (m.command) {
                AdbProtocol.A_CNXN -> {
                    banner = m.payloadText()
                    maxPayload = m.arg1.coerceIn(4 * 1024, AdbProtocol.MAX_PAYLOAD)
                    socket.soTimeout = readTimeoutMs
                    return Handshake.Connected(this)
                }
                AdbProtocol.A_STLS -> throw AdbTlsRequiredException()
                AdbProtocol.A_AUTH -> {
                    if (m.arg0 != AdbProtocol.AUTH_TOKEN) continue
                    when {
                        !sentSignature -> {
                            send(AdbMessage.auth(AdbProtocol.AUTH_SIGNATURE, key.signToken(m.payload)))
                            sentSignature = true
                        }
                        !sentPublicKey && allowPublicKey -> {
                            send(AdbMessage.auth(AdbProtocol.AUTH_RSAPUBLICKEY, key.publicKeyPayload()))
                            sentPublicKey = true
                            socket.soTimeout = approvalTimeoutMs
                            onAwaitingApproval()
                        }
                        !sentPublicKey -> return Handshake.NeedsApproval
                        else -> throw AdbApprovalTimeoutException()
                    }
                }
                else -> Unit // el sıkışma sırasında başka ileti beklenmez; yok say
            }
        }
    }

    /**
     * `shell:<cmd>` akışını açar, çıktıyı toplar. Zaman aşımında bağlantı KAPATILIR (yarım ileti eşzamanı bozar);
     * [LocalAdb] sonraki çağrıda sessizce yeniden bağlanır.
     */
    fun exec(command: String, timeoutMs: Long, maxOutputBytes: Int = DEFAULT_MAX_OUTPUT): String {
        val localId = nextLocalId++
        if (nextLocalId <= 0) nextLocalId = 1
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        var remoteId = 0
        val out = java.io.ByteArrayOutputStream()
        try {
            send(AdbMessage.open(localId, "shell:$command"))
        } catch (e: IOException) {
            close(); throw AdbStaleConnectionException(e)
        }
        try {
            while (true) {
                val leftMs = (deadline - System.nanoTime()) / 1_000_000L
                if (leftMs <= 0) throw AdbCommandTimeoutException(command)
                socket.soTimeout = leftMs.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
                val m = try {
                    read()
                } catch (e: SocketTimeoutException) {
                    throw AdbCommandTimeoutException(command)
                } catch (e: IOException) {
                    if (remoteId == 0 && out.size() == 0) throw AdbStaleConnectionException(e) else throw e
                }
                val forUs = m.arg1 == localId
                when (m.command) {
                    AdbProtocol.A_OKAY -> if (forUs && remoteId == 0) remoteId = m.arg0
                    AdbProtocol.A_WRTE -> if (forUs) {
                        if (remoteId == 0) remoteId = m.arg0
                        val room = maxOutputBytes - out.size()
                        if (room > 0) out.write(m.payload, 0, minOf(room, m.payload.size))
                        send(AdbMessage.okay(localId, m.arg0))
                    } else {
                        // Eski (zaman aşımına uğramış) akış: kapat.
                        send(AdbMessage.close(m.arg1, m.arg0))
                    }
                    AdbProtocol.A_CLSE -> if (forUs) {
                        if (remoteId == 0 && m.arg0 == 0) throw AdbOpenRejectedException("shell")
                        send(AdbMessage.close(localId, m.arg0))
                        return String(out.toByteArray(), Charsets.UTF_8)
                    }
                    else -> Unit
                }
            }
        } catch (e: AdbOpenRejectedException) {
            throw e
        } catch (e: IOException) {
            close()
            throw e
        }
    }

    override fun close() {
        runCatching { socket.close() }
    }

    companion object {
        const val DEFAULT_MAX_OUTPUT = 2 * 1024 * 1024

        /**
         * [host]:[port]'a bağlanır ve el sıkışır. Başarısızlıkta soket kapatılır ve istisna fırlatılır;
         * sessiz kipte imza tanınmazsa [Handshake.NeedsApproval] döner.
         */
        fun connect(
            host: String,
            port: Int,
            key: AdbKey,
            allowPublicKey: Boolean,
            connectTimeoutMs: Int = 3_000,
            readTimeoutMs: Int = 8_000,
            approvalTimeoutMs: Int = 90_000,
            onAwaitingApproval: () -> Unit = {},
        ): Handshake {
            val s = Socket()
            try {
                s.tcpNoDelay = true
                s.connect(InetSocketAddress(host, port), connectTimeoutMs)
                val c = AdbConnection(s)
                val r = c.handshake(key, allowPublicKey, readTimeoutMs, approvalTimeoutMs, onAwaitingApproval)
                if (r !is Handshake.Connected) c.close()
                return r
            } catch (e: Throwable) {
                runCatching { s.close() }
                throw e
            }
        }
    }
}
