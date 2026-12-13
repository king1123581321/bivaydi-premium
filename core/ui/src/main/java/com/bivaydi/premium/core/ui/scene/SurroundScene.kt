package com.bivaydi.premium.core.ui.scene

/**
 * "Sürüş sahnesi" (vites D) için TEK veri modeli — saf Kotlin, Android'siz.
 *
 * Hem orta ekranda hem göstergede (kadran katman yuvası) aynı model [SurroundSceneView] ile çizilir.
 * İçerik YALNIZ görsel ipucudur: nesneler ve mesafeler tek kameranın ≈ tahminidir; araca hiçbir komut gönderilmez.
 * Veri yoksa alan boş/null kalır ve çizilmez (ör. kör nokta bilgisi araçtan gelmiyorsa kırmızı vurgu yoktur).
 */

/** Sahnedeki nesne türü (kendi sade 2B sembolleriyle çizilir). */
enum class SceneObjectKind { CAR, MOTORCYCLE, HEAVY, PEDESTRIAN, BICYCLE }

enum class SceneSide { LEFT, RIGHT }

/** Görsel uyarı düzeyi. */
enum class SceneAlertLevel { NONE, CAUTION, WARNING }

/** Hava durumu (yalnız görsel efekt + "kaygan yol olabilir" notu için). */
enum class SceneWeather {
    CLEAR, RAIN, SNOW;

    companion object {
        /**
         * WMO hava kodu (Open-Meteo `weather_code`) → sahne havası. Bilinmeyen/null → [CLEAR] (efekt yok).
         * Çisenti/yağmur/donan yağmur/sağanak/gök gürültülü → RAIN; kar/kar taneleri/kar sağanağı → SNOW.
         */
        fun fromWmoCode(code: Int?): SceneWeather = when (code) {
            null -> CLEAR
            in 51..67, in 80..82, in 95..99 -> RAIN
            in 71..77, 85, 86 -> SNOW
            else -> CLEAR
        }
    }
}

/**
 * Sahnedeki bir nesne. Koordinatlar araç merkezli yol düzlemindedir.
 * @property distanceM İleri ≈ mesafe (m, tek kamera tahmini).
 * @property lateralM Yanal ≈ konum (m; − sol, + sağ).
 * @property highlighted Bu nesne bir görsel uyarının konusu (öndeki araç / yaya).
 */
data class SceneObject(
    val kind: SceneObjectKind,
    val distanceM: Float,
    val lateralM: Float,
    val inOurLane: Boolean,
    val highlighted: Boolean = false,
)

/**
 * @property speedKmh Gösterilen hız (GPS; [VehicleState.displaySpeedKmh]).
 * @property laneOffsetFraction Aracın şerit ortasına göre konumu (şerit genişliği cinsinden; − sol, + sağ).
 *   null = şerit algılanmadı → sahne sade (silik) şerit çizer.
 * @property blindSpotLeft/blindSpotRight Araçtan okunan kör nokta durumu; null = veri yok → hiç gösterilmez.
 * @property visionActive Kamera tespiti akıyor mu. false ise sahne yalnız yol + hız gösterir.
 * @property isDemo Demo verisi: sahnede açıkça "Demo" etiketi.
 */
data class SurroundScene(
    val speedKmh: Float = 0f,
    val objects: List<SceneObject> = emptyList(),
    val laneOffsetFraction: Float? = null,
    val laneWidthM: Float = DEFAULT_LANE_WIDTH_M,
    val blindSpotLeft: Boolean? = null,
    val blindSpotRight: Boolean? = null,
    val leadAlert: SceneAlertLevel = SceneAlertLevel.NONE,
    val leadDistanceM: Float? = null,
    val pedestrianAlert: Boolean = false,
    val laneAlert: SceneSide? = null,
    val weather: SceneWeather = SceneWeather.CLEAR,
    val visionActive: Boolean = false,
    val isDemo: Boolean = false,
) {
    val laneDetected: Boolean get() = laneOffsetFraction != null
    val slippery: Boolean get() = weather != SceneWeather.CLEAR

    /** Akış/efekt animasyonu gerekiyor mu (durağan sahnede çizim döngüsü durur). */
    val animated: Boolean get() = speedKmh >= 1f || weather != SceneWeather.CLEAR

    companion object {
        const val DEFAULT_LANE_WIDTH_M = 3.5f
        val EMPTY = SurroundScene()
    }
}

/** Sahne metinleri (saf; test edilir). "≈" ve "uyarı" dili; "güvenlik sistemi" denmez. */
object SceneTexts {
    const val DEMO = "Demo"
    const val SLIPPERY = "Kaygan yol olabilir"
    const val NO_CAMERA = "Kamera kapalı · yalnız yol"
    const val SPEED_UNIT = "km/s"

    fun distance(m: Float): String = "≈ ${m.toInt().coerceAtLeast(0)} m"

    fun weather(w: SceneWeather): String? = when (w) {
        SceneWeather.RAIN -> "Yağmur"
        SceneWeather.SNOW -> "Kar"
        SceneWeather.CLEAR -> null
    }

    /** O an gösterilecek tek uyarı satırı (öncelik: öndeki araç > yaya > kör nokta > şerit). Yoksa null. */
    fun alertCaption(s: SurroundScene): String? = when {
        s.leadAlert == SceneAlertLevel.WARNING ->
            "Öndeki araç çok yakın" + (s.leadDistanceM?.let { " · ${distance(it)}" } ?: "") + " · mesafe uyarısı"
        s.leadAlert == SceneAlertLevel.CAUTION ->
            "Öndeki araca yakın" + (s.leadDistanceM?.let { " · ${distance(it)}" } ?: "")
        s.pedestrianAlert -> "Önde yaya/bisikletli olabilir · uyarı"
        s.blindSpotLeft == true && s.blindSpotRight == true -> "Kör noktada araç · iki yan"
        s.blindSpotLeft == true -> "Kör noktada araç · sol"
        s.blindSpotRight == true -> "Kör noktada araç · sağ"
        s.laneAlert == SceneSide.LEFT -> "Sol şerit çizgisine yaklaşıldı"
        s.laneAlert == SceneSide.RIGHT -> "Sağ şerit çizgisine yaklaşıldı"
        else -> null
    }

    /** Uyarı satırının vurgusu kırmızı mı (WARNING / kör nokta), turuncu mu. */
    fun alertIsSevere(s: SurroundScene): Boolean =
        s.leadAlert == SceneAlertLevel.WARNING ||
            (s.leadAlert == SceneAlertLevel.NONE && !s.pedestrianAlert && (s.blindSpotLeft == true || s.blindSpotRight == true))
}
