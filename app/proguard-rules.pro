# ---- bivaydi premium R8 kuralları ----
# Daha okunur yığın izleri
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod
-renamesourcefileattribute SourceFile

# WebView JavaScript köprüleri (map.html → BivaydiBridge)
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Gösterge paneli Presentation / ekran yansıtma etkinlikleri ve servisler
-keep class * extends android.app.Presentation { *; }
-keep class com.bivaydi.premium.** extends android.app.Activity { *; }
-keep class com.bivaydi.premium.** extends android.app.Service { *; }
-keep class com.bivaydi.premium.** extends android.service.notification.NotificationListenerService { *; }

# Veri / model sınıfları (JSON ayrıştırma, StateFlow, ayarlar)
-keep class com.bivaydi.premium.core.vehicle.model.** { *; }
-keep class com.bivaydi.premium.core.vehicle.hud.** { *; }
-keep class com.bivaydi.premium.feature.navigation.RouteResult { *; }
-keep class com.bivaydi.premium.feature.navigation.RouteStep { *; }
-keep class com.bivaydi.premium.feature.navigation.RouteRequest { *; }
-keep class com.bivaydi.premium.feature.navigation.ChargingStation { *; }
-keepclassmembers enum * { public static **[] values(); public static ** valueOf(java.lang.String); }


# TensorFlow Lite (JNI; NNAPI + GPU temsilcileri yansıma/JNI ile yüklenir)
-keep class org.tensorflow.lite.** { *; }
-dontwarn org.tensorflow.lite.gpu.**

# IPTV (Media3 ExoPlayer + HLS): AAR'lar kendi tüketici kurallarını getirir (yansıma ile yüklenen isteğe bağlı
# çözücü/eklenti sınıfları -if ile korunur). Guava bağımlılığının derleme-zamanı ek açıklamaları için uyarı kapalı.
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.j2objc.annotations.**
-dontwarn org.checkerframework.**
-dontwarn afu.org.checkerframework.**
-dontwarn kotlin.annotations.jvm.**
# Önbellek JSON'u elle yazılıp okunur (yansıma yok); kategori adları enum.valueOf ile okunur → yukarıdaki enum kuralı yeterli.

# WebRTC (JNI: yerel kod Java sınıf/yöntem adlarını çağırır)
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**
# OkHttp kendi tüketici kurallarını getirir; isteğe bağlı TLS sağlayıcıları için uyarı kapalı.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Diğer
-dontwarn org.jetbrains.annotations.**
-dontwarn javax.annotation.**

# ---- Performans denetimi (2026-12, docs/performance.md) ----
# Release'de R8 (isMinifyEnabled + isShrinkResources) AÇIK. Yansıma envanteri: yalnız CarPropertySource →
# platformun android.car.* sınıfları (uygulama kodu değil; R8 dokunmaz). org.json platformda; kotlinx.serialization yok.
# WebView JS köprüleri yukarıdaki @JavascriptInterface kuralıyla, manifest bileşenleri AAPT kurallarıyla korunur.
# androidx.profileinstaller kendi tüketici kurallarını getirir.
-dontwarn android.car.**
