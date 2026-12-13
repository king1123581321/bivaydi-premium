package com.bivaydi.premium.automation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Araç (DiLink) açılışı. Manifestte varsayılan KAPALI; yalnız "araç açılınca" tetikli etkin akış varken
 * [AutomationRunner] etkinleştirir. Süreç başladığında Application.onCreate → çalıştırıcı başlar; burada yalnız işaretlenir.
 */
class AutomationBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) AutomationRunner.bootPending = true
    }
}
