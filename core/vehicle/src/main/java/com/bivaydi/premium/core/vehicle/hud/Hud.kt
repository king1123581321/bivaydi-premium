package com.bivaydi.premium.core.vehicle.hud

import android.content.Context
import android.content.Intent

enum class Maneuver { STRAIGHT, LEFT, RIGHT, SLIGHT_LEFT, SLIGHT_RIGHT, SHARP_LEFT, SHARP_RIGHT, UTURN, ROUNDABOUT, ARRIVE }

data class HudInstruction(
    val maneuver: Maneuver,
    val distanceMeters: Int,
    val street: String,
    val roundaboutExit: Int? = null,
)

/**
 * DiPlay `BYD_NAVIGATION.md`: sokak adı, kurulu HAL'in UTF-16LE parça protokolüyle
 * en fazla 48 UTF-16 birimlik parçalar hâlinde gönderilir; vekil (surrogate) çift bölünmez.
 */
object HudTextChunker {
    const val MAX_UNITS = 48

    fun chunk(text: String, maxUnits: Int = MAX_UNITS): List<String> {
        require(maxUnits >= 2)
        if (text.isEmpty()) return emptyList()
        val out = mutableListOf<String>()
        var start = 0
        while (start < text.length) {
            var end = minOf(start + maxUnits, text.length)
            if (end < text.length && Character.isHighSurrogate(text[end - 1])) end--
            out += text.substring(start, end)
            start = end
        }
        return out
    }

    fun toUtf16Le(s: String): ByteArray = s.toByteArray(Charsets.UTF_16LE)
}

/**
 * Ön cam HUD / gösterge yayını.
 *
 * DOĞRULANAN: `com.byd.clusterdebug` paketindeki alıcı `com.byd.cluster.spi` action'ını dinler
 * (adricl/byd-tablet-decompiled), DiPlay navigasyon yayınlarını normal uygulama UID'siyle
 * bu alıcıya gönderir.
 *
 * DOĞRULANMAYAN: Intent extra anahtarları ve değer formatı. Hiçbir açık kaynakta yayımlanmadığı
 * için burada uydurulmadı. [extraKeys] boş olduğu sürece [send] hiçbir şey göndermez ve
 * [SendResult.NotConfigured] döner. Anahtarları DiPlay/DiAuto kaynak kodundan doğrulayıp
 * [HudExtraKeys] ile verin. Yayın yalnızca navigasyon verisi taşır, araç kontrolü yapmaz.
 */
class HudBroadcaster(private val context: Context) {

    companion object {
        const val ACTION = "com.byd.cluster.spi"
        const val TARGET_PACKAGE = "com.byd.clusterdebug"
    }

    data class HudExtraKeys(
        val maneuver: String,
        val distance: String,
        val streetChunk: String,
        val chunkIndex: String,
        val chunkCount: String,
        val roundaboutExit: String,
    )

    sealed interface SendResult {
        data object Sent : SendResult
        data object NotConfigured : SendResult
        data object ReceiverMissing : SendResult
        data class Failed(val message: String) : SendResult
    }

    @Volatile var extraKeys: HudExtraKeys? = null
    @Volatile var maneuverCodes: Map<Maneuver, Int> = emptyMap()

    fun isReceiverInstalled(): Boolean = runCatching {
        context.packageManager.getPackageInfo(TARGET_PACKAGE, 0); true
    }.getOrDefault(false)

    fun send(instruction: HudInstruction): SendResult {
        val keys = extraKeys ?: return SendResult.NotConfigured
        val code = maneuverCodes[instruction.maneuver] ?: return SendResult.NotConfigured
        if (!isReceiverInstalled()) return SendResult.ReceiverMissing
        return runCatching {
            val chunks = HudTextChunker.chunk(instruction.street).ifEmpty { listOf("") }
            chunks.forEachIndexed { i, part ->
                val intent = Intent(ACTION).setPackage(TARGET_PACKAGE).apply {
                    putExtra(keys.maneuver, code)
                    putExtra(keys.distance, instruction.distanceMeters)
                    putExtra(keys.streetChunk, HudTextChunker.toUtf16Le(part))
                    putExtra(keys.chunkIndex, i)
                    putExtra(keys.chunkCount, chunks.size)
                    instruction.roundaboutExit?.let { putExtra(keys.roundaboutExit, it) }
                }
                context.sendBroadcast(intent)
            }
            SendResult.Sent
        }.getOrElse { SendResult.Failed(it.message ?: it.javaClass.simpleName) }
    }
}
