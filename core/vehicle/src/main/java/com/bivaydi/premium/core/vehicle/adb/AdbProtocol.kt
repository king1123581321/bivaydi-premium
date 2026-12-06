package com.bivaydi.premium.core.vehicle.adb

import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream

/**
 * ADB kablo protokolü (AOSP `packages/modules/adb/protocol.txt`): 24 baytlık küçük-endian başlık + yük.
 *
 *   command, arg0, arg1, data_length, data_check (yük baytlarının işaretsiz toplamı), magic (= command xor 0xFFFFFFFF)
 *
 * Saf Kotlin/JVM; Android'e bağımlı değil (birim testli).
 */
object AdbProtocol {
    const val A_SYNC = 0x434e5953
    const val A_CNXN = 0x4e584e43
    const val A_AUTH = 0x48545541
    const val A_OPEN = 0x4e45504f
    const val A_OKAY = 0x59414b4f
    const val A_CLSE = 0x45534c43
    const val A_WRTE = 0x45545257
    const val A_STLS = 0x534c5453

    /** 0x01000001: "data_check atlanabilir" sürümü; biz yine de doğru toplamı göndeririz. */
    const val A_VERSION = 0x01000001
    const val MAX_PAYLOAD = 1024 * 1024
    /** Okumada kabul edilen en büyük yük (cihaz daha büyüğünü göndermemeli). */
    const val MAX_ACCEPTED_PAYLOAD = 1024 * 1024

    const val AUTH_TOKEN = 1
    const val AUTH_SIGNATURE = 2
    const val AUTH_RSAPUBLICKEY = 3

    const val HEADER_SIZE = 24

    /** "host::" bağlantı kimliği; özellik listesi yok → cihaz klasik (v1) kabuk kullanır. */
    val HOST_BANNER: ByteArray = "host::\u0000".toByteArray(Charsets.US_ASCII)

    fun checksum(data: ByteArray, offset: Int = 0, length: Int = data.size): Int {
        var sum = 0
        for (i in offset until offset + length) sum += data[i].toInt() and 0xFF
        return sum
    }

    fun commandName(cmd: Int): String = when (cmd) {
        A_SYNC -> "SYNC"; A_CNXN -> "CNXN"; A_AUTH -> "AUTH"; A_OPEN -> "OPEN"
        A_OKAY -> "OKAY"; A_CLSE -> "CLSE"; A_WRTE -> "WRTE"; A_STLS -> "STLS"
        else -> "0x%08x".format(cmd)
    }

    internal fun putIntLe(b: ByteArray, off: Int, v: Int) {
        b[off] = v.toByte()
        b[off + 1] = (v ushr 8).toByte()
        b[off + 2] = (v ushr 16).toByte()
        b[off + 3] = (v ushr 24).toByte()
    }

    internal fun getIntLe(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or
            ((b[off + 3].toInt() and 0xFF) shl 24)
}

class AdbProtocolException(message: String) : IOException(message)

class AdbMessage(
    val command: Int,
    val arg0: Int,
    val arg1: Int,
    val payload: ByteArray = EMPTY,
) {
    /** Başlık + yük, tek dizi (tek write çağrısı). */
    fun encode(): ByteArray {
        val out = ByteArray(AdbProtocol.HEADER_SIZE + payload.size)
        AdbProtocol.putIntLe(out, 0, command)
        AdbProtocol.putIntLe(out, 4, arg0)
        AdbProtocol.putIntLe(out, 8, arg1)
        AdbProtocol.putIntLe(out, 12, payload.size)
        AdbProtocol.putIntLe(out, 16, AdbProtocol.checksum(payload))
        AdbProtocol.putIntLe(out, 20, command xor -1)
        System.arraycopy(payload, 0, out, AdbProtocol.HEADER_SIZE, payload.size)
        return out
    }

    /** Yükü (sondaki NUL'lar atılarak) metin olarak. */
    fun payloadText(): String = String(payload, Charsets.UTF_8).trimEnd('\u0000')

    override fun toString(): String =
        "${AdbProtocol.commandName(command)}(${arg0}, ${arg1}, ${payload.size}B)"

    data class Header(val command: Int, val arg0: Int, val arg1: Int, val length: Int, val check: Int, val magic: Int)

    companion object {
        val EMPTY = ByteArray(0)

        /** 24 baytlık başlığı çözer ve doğrular (magic, uzunluk). */
        fun decodeHeader(h: ByteArray, maxPayload: Int = AdbProtocol.MAX_ACCEPTED_PAYLOAD): Header {
            if (h.size < AdbProtocol.HEADER_SIZE) throw AdbProtocolException("Kısa başlık: ${h.size}")
            val hd = Header(
                command = AdbProtocol.getIntLe(h, 0),
                arg0 = AdbProtocol.getIntLe(h, 4),
                arg1 = AdbProtocol.getIntLe(h, 8),
                length = AdbProtocol.getIntLe(h, 12),
                check = AdbProtocol.getIntLe(h, 16),
                magic = AdbProtocol.getIntLe(h, 20),
            )
            if (hd.magic != (hd.command xor -1)) throw AdbProtocolException("Bozuk magic: ${AdbProtocol.commandName(hd.command)}")
            if (hd.length < 0 || hd.length > maxPayload) throw AdbProtocolException("Geçersiz yük uzunluğu: ${hd.length}")
            return hd
        }

        /**
         * Akıştan bir ileti okur. Yeni adbd sürümleri data_check = 0 gönderir; sıfır değilse ve tutmuyorsa hata.
         */
        fun read(input: InputStream, maxPayload: Int = AdbProtocol.MAX_ACCEPTED_PAYLOAD): AdbMessage {
            val din = if (input is DataInputStream) input else DataInputStream(input)
            val h = ByteArray(AdbProtocol.HEADER_SIZE)
            din.readFully(h)
            val hd = decodeHeader(h, maxPayload)
            val payload = if (hd.length == 0) EMPTY else ByteArray(hd.length).also { din.readFully(it) }
            if (hd.check != 0 && hd.check != AdbProtocol.checksum(payload)) {
                throw AdbProtocolException("Sağlama toplamı tutmuyor: ${AdbProtocol.commandName(hd.command)}")
            }
            return AdbMessage(hd.command, hd.arg0, hd.arg1, payload)
        }

        fun cnxn(): AdbMessage = AdbMessage(AdbProtocol.A_CNXN, AdbProtocol.A_VERSION, AdbProtocol.MAX_PAYLOAD, AdbProtocol.HOST_BANNER)
        fun auth(type: Int, data: ByteArray): AdbMessage = AdbMessage(AdbProtocol.A_AUTH, type, 0, data)
        fun open(localId: Int, destination: String): AdbMessage =
            AdbMessage(AdbProtocol.A_OPEN, localId, 0, (destination + "\u0000").toByteArray(Charsets.UTF_8))
        fun okay(localId: Int, remoteId: Int): AdbMessage = AdbMessage(AdbProtocol.A_OKAY, localId, remoteId)
        fun close(localId: Int, remoteId: Int): AdbMessage = AdbMessage(AdbProtocol.A_CLSE, localId, remoteId)
    }
}
