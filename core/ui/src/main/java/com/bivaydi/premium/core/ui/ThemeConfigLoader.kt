package com.bivaydi.premium.core.ui

import android.content.Context
import java.io.File

/**
 * Öncelik: uygulama dosyalarındaki `ui_config.json` (kullanıcı/ADB ile değiştirilebilir)
 * → APK içindeki `assets/ui_config.json` → kod varsayılanı.
 *
 * Araçta yeniden derlemeden tema değiştirmek için:
 * adb push ui_config.json /sdcard/Android/data/com.bivaydi.premium/files/ui_config.json
 */
object ThemeConfigLoader {
    const val FILE_NAME = "ui_config.json"
    /** Uzaktan Tanılama Bağlantısının (CarLink) doğrulanmış görünüm değişiklikleri; ui_config üstüne bindirilir. */
    const val OVERRIDE_FILE_NAME = "ui_override.json"

    fun overrideFile(context: Context): File = File(context.filesDir, OVERRIDE_FILE_NAME)

    fun load(context: Context): ThemeConfig {
        val external = context.getExternalFilesDir(null)?.let { File(it, FILE_NAME) }
        val internal = File(context.filesDir, FILE_NAME)
        val text = listOfNotNull(external, internal).firstOrNull { it.isFile }
            ?.let { runCatching { it.readText() }.getOrNull() }
            ?: runCatching { context.assets.open(FILE_NAME).bufferedReader().use { it.readText() } }.getOrNull()
        val override = overrideFile(context).takeIf { it.isFile }?.let { runCatching { it.readText() }.getOrNull() }
        return ThemeConfigParser.parseWithOverride(text, override)
    }
}
