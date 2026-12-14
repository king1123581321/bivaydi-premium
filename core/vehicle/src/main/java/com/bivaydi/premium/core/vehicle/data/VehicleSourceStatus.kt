package com.bivaydi.premium.core.vehicle.data

import com.bivaydi.premium.core.vehicle.model.DataSourceKind

/** Tanılama satırının tonu: OK = yeşil, WARN = turuncu (kullanıcı bir şey yapabilir), INFO = gri (normal / bilgi). */
enum class SourceTone { OK, WARN, INFO }

data class SourceLine(val title: String, val status: String, val detail: String?, val tone: SourceTone)

/**
 * "Araç verisi kaynakları" tanılama satırları (saf, testli). Önemli: bir kaynağın bu araçta olmaması HATA değildir;
 * ör. "android.car yok" DiLink'in Android Automotive olmadığı anlamına gelir → gri bilgi satırı.
 */
object VehicleSourceStatus {
    const val PRIORITY = "Öncelik: OverDrive > BYDAuto > CarProperty > ADB > demo"

    fun label(k: DataSourceKind): String = when (k) {
        DataSourceKind.OVERDRIVE -> "OverDrive"
        DataSourceKind.BYD_AUTO -> "BYDAuto (BYD çerçevesi)"
        DataSourceKind.ADB_BRIDGE -> "ADB köprüsü"
        DataSourceKind.MOCK -> "Demo"
    }

    fun active(k: DataSourceKind): SourceLine = SourceLine(
        "Etkin kaynak", label(k),
        if (k == DataSourceKind.MOCK) "Gerçek araç verisi okunamıyor; değerler DEMO olarak işaretlenir" else null,
        if (k == DataSourceKind.MOCK) SourceTone.WARN else SourceTone.OK,
    )

    fun overDrive(active: DataSourceKind): SourceLine =
        if (active == DataSourceKind.OVERDRIVE) SourceLine("OverDrive", "Etkin", "127.0.0.1:8080 · salt okunur", SourceTone.OK)
        else SourceLine("OverDrive", "Bulunamadı", "OverDrive uygulaması kurulu ve açık değilse normal", SourceTone.INFO)

    fun bydAuto(p: BydAutoProbe, active: DataSourceKind): SourceLine = when {
        !p.tried -> SourceLine("BYDAuto", "Henüz denenmedi", null, SourceTone.INFO)
        !p.classesFound -> SourceLine("BYDAuto", "Bu araçta yok", p.note ?: "android.hardware.bydauto sınıfları bulunamadı", SourceTone.INFO)
        p.anyReadable -> SourceLine(
            "BYDAuto",
            if (active == DataSourceKind.BYD_AUTO) "Etkin · okunuyor" else "Okunuyor",
            listOfNotNull(p.classSource, "${p.devices.count { it.readable }}/${p.devices.count { it.classFound }} cihaz").joinToString(" · "),
            SourceTone.OK,
        )
        p.missingGrants.isNotEmpty() -> SourceLine("BYDAuto", "İzin gerekli", "${p.missingGrants.size} izin ADB ile verilebilir · ${p.classSource ?: ""}", SourceTone.WARN)
        else -> SourceLine("BYDAuto", "Sınıflar var, okunamıyor", p.note ?: p.classSource, SourceTone.WARN)
    }

    fun carProperty(p: CarPropertyProbe): SourceLine = when {
        !p.tried -> SourceLine("CarPropertyManager", "Henüz denenmedi", null, SourceTone.INFO)
        !p.libraryPresent -> SourceLine(
            "CarPropertyManager", "Kullanılmıyor",
            "Bu araç Android Automotive değil — normal. android.car kütüphanesi yok; araç verisi OverDrive / BYDAuto yolundan okunur.",
            SourceTone.INFO,
        )
        !p.connected -> SourceLine("CarPropertyManager", "Bağlanamadı", p.error, SourceTone.INFO)
        p.anyReadable -> SourceLine("CarPropertyManager", "Okunuyor", "${p.props.count { it.status == CarPropStatus.READABLE }}/${p.props.size} özellik", SourceTone.OK)
        else -> SourceLine("CarPropertyManager", "Bağlı · okunamıyor", "Özellik ayrıntısı aşağıda", SourceTone.INFO)
    }

    fun adb(active: DataSourceKind): SourceLine =
        if (active == DataSourceKind.ADB_BRIDGE) SourceLine("ADB köprüsü", "Etkin", "service call autoservice (hız, vites)", SourceTone.OK)
        else SourceLine("ADB köprüsü", "Kullanılmıyor", "Yalnız ADB kabuğunda çalışır; daha öncelikli kaynak varsa ya da kabuk yoksa normal", SourceTone.INFO)

    fun demo(active: DataSourceKind): SourceLine =
        if (active == DataSourceKind.MOCK) SourceLine("Demo", "Etkin", "Değerler gerçek değil (DEMO rozeti)", SourceTone.WARN)
        else SourceLine("Demo", "Kapalı", null, SourceTone.INFO)
}
