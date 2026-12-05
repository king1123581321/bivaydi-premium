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

# Google Filament (JNI: yerel kod Java alanlarına/metotlarına adla erişir)
-keep class com.google.android.filament.** { *; }
-dontwarn com.google.android.filament.**

# TensorFlow Lite (JNI; GPU temsilcisi bilerek eklenmedi → eksik sınıf uyarıları susturulur)
-keep class org.tensorflow.lite.** { *; }
-dontwarn org.tensorflow.lite.gpu.**

# Diğer
-dontwarn org.jetbrains.annotations.**
-dontwarn javax.annotation.**
