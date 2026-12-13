package com.bivaydi.premium.carbar

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.core.ui.CupertinoSegmented
import com.bivaydi.premium.core.ui.FullScreen
import com.bivaydi.premium.core.ui.FullScreenStatus
import com.bivaydi.premium.core.ui.GroupedRow
import com.bivaydi.premium.core.ui.LocalApplePalette
import com.bivaydi.premium.core.ui.PillButton
import com.bivaydi.premium.core.vehicle.adb.SystemBarKeys
import com.bivaydi.premium.core.vehicle.settings.AppSettings
import kotlinx.coroutines.delay

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Ayardan türetilen mod: Tam ekran kapalı → Kapalı; açık + "her yerde" → Her yerde; aksi Yalnız bivaydi'de. */
fun systemBarModeOf(immersive: Boolean, everywhere: Boolean): SystemBarMode = when {
    !immersive -> SystemBarMode.OFF
    everywhere -> SystemBarMode.EVERYWHERE
    else -> SystemBarMode.APP_ONLY
}

/** Altbilgi notu: klima vb. araç kontrolleri. */
const val SystemBarClimateNote =
    "bivaydi klima, koltuk, fan gibi araç kontrollerini göstermez ve çalıştırmaz. Çubuk gizliyken bunlara aracın kendi " +
        "menüsünden (ekranın kenarından kaydırarak ya da aracın fiziksel tuşlarıyla) erişin."

/**
 * "Aracın kontrol çubuğunu gizle: Kapalı / Yalnız bivaydi'de / Her yerde (deneysel)". [DisplaySettingsSection]'daki
 * "Tam ekran" satırının yerini alır (Yalnız bivaydi'de = eski "Tam ekran açık"). Her yerde: [SystemBarHider].
 * Satırlar [GroupedSection] içine konur.
 */
@Composable
fun SystemBarModeRows(settings: AppSettings) {
    val p = LocalApplePalette.current
    val ctx = LocalContext.current
    val hider = remember { SystemBarHider.get(ctx) }
    val immersive by settings.immersive.collectAsStateWithLifecycle()
    val status by FullScreen.status.collectAsStateWithLifecycle()
    val st by hider.state.collectAsStateWithLifecycle()
    val mode = systemBarModeOf(immersive, st.everywhere)
    var showAdbSetup by remember { mutableStateOf(false) }
    // "Her yerde" açılmadan önceki ölçüm: çubuk zaten Android gezinme çubuğu olarak görünmüyorsa sınama anlamsızdır.
    var baseline by remember { mutableStateOf<FullScreen.BarProbe?>(null) }
    var probeTick by remember { mutableStateOf(0) }
    val hasChanges = st.policyApplied || st.appliedKeys.isNotEmpty()

    fun probe() {
        val act = ctx.findActivity() ?: return hider.reportProbe(null, "etkinlik bulunamadı")
        FullScreen.probeNavigationBar(act) { r ->
            when {
                r == null -> hider.reportProbe(null, "bölünmüş pencere ya da ölçüm yok")
                baseline?.hiddenDespiteShow == true -> hider.reportProbe(
                    null, "çubuk bu araçta Android gezinme çubuğu olarak raporlanmıyor; ${r.describe()}",
                )
                else -> hider.reportProbe(r.hiddenDespiteShow, r.describe())
            }
        }
    }

    fun select(m: SystemBarMode) {
        when (m) {
            SystemBarMode.OFF, SystemBarMode.APP_ONLY -> {
                settings.setImmersive(m == SystemBarMode.APP_ONLY)
                if (st.everywhere || hider.hasSystemChanges) hider.restore()
            }
            SystemBarMode.EVERYWHERE -> {
                if (!hider.adbReady()) { showAdbSetup = true; return }
                settings.setImmersive(true)
                val act = ctx.findActivity()
                if (act != null && !hider.hasSystemChanges) {
                    // Önce bugünkü hâli ölç, sonra yaz; sınama aşağıdaki LaunchedEffect'te.
                    FullScreen.probeNavigationBar(act) { r ->
                        baseline = r
                        hider.setEverywhere(true) { probeTick++ }
                    }
                } else hider.setEverywhere(true) { probeTick++ }
            }
        }
    }

    LaunchedEffect(probeTick) {
        if (probeTick == 0) return@LaunchedEffect
        delay(400)
        val now = hider.state.value
        if (now.policyApplied || now.appliedKeys.isNotEmpty()) probe()
    }

    GroupedRow(
        "Aracın kontrol çubuğunu gizle",
        subtitle = when (mode) {
            SystemBarMode.OFF -> FullScreenStatus.Off.text
            SystemBarMode.APP_ONLY -> status.text
            SystemBarMode.EVERYWHERE -> when {
                st.busy -> "Uygulanıyor…"
                st.works == true -> "Her yerde · çalışıyor görünüyor"
                st.works == false -> "Her yerde · bu araçta etkisiz (yalnız bivaydi'de gizli)"
                st.policyApplied -> "Her yerde · sistem ayarı yazıldı"
                else -> "Her yerde · sistem ayarı uygulanmadı"
            }
        },
        icon = Icons.Rounded.Fullscreen, iconTint = p.blue,
    )
    Box(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 14.dp)) {
        CupertinoSegmented(
            options = SystemBarMode.entries.map { it.label },
            selected = mode.ordinal,
            onSelect = { i -> select(SystemBarMode.entries[i]) },
        )
    }
    if (mode == SystemBarMode.EVERYWHERE || hasChanges) {
        GroupedRow(
            "Her yerde (deneysel) durumu",
            subtitle = st.message ?: ("policy_control: " + (st.policyValue ?: "boş")),
            icon = Icons.Rounded.Science, iconTint = p.orange,
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PillButton("Sına", onClick = { probe() }, enabled = !st.busy && st.policyApplied)
            PillButton("BYD anahtarlarını ara", onClick = { hider.scan() }, enabled = !st.busy)
            PillButton("Geri al", onClick = { hider.restore() }, tint = p.red, enabled = !st.busy && hasChanges)
        }
        st.candidates.forEach { c ->
            val applied = st.appliedKeys.any { it.namespace == c.namespace && it.key == c.key }
            GroupedRow(
                c.key,
                subtitle = "${c.namespace} · şu an ${c.value} · gizlemek için ${SystemBarKeys.hideValue(c.key)}" +
                    if (applied) " · denendi (Geri al ile eski değer yazılır)" else "",
                value = if (applied) "Denendi" else null,
                onClick = if (st.busy || applied) null else ({ hider.tryKey(c) { probeTick++ } }),
            )
        }
        st.appliedKeys.forEach { k ->
            if (st.candidates.none { it.namespace == k.namespace && it.key == k.key }) {
                GroupedRow(
                    k.key,
                    subtitle = "${k.namespace} · eski değer ${k.original} (Geri al ile yazılır)",
                    icon = Icons.Rounded.Restore, iconTint = p.gray,
                )
            }
        }
    }
    if (showAdbSetup) com.bivaydi.premium.feature.media.adb.AdbSetupDialog(onDismiss = { showAdbSetup = false })
}

/** Ekran ve araç çubuğu bölümünün altbilgisine eklenecek dürüst açıklama. */
fun systemBarFooter(everywhereVisible: Boolean): String = buildString {
    append(SystemBarClimateNote)
    if (everywhereVisible) {
        append(" Her yerde (deneysel): Android 12'de diğer uygulamalarda çubuğu gizlemenin resmî yolu yok; yerel ADB ile ")
        append("yalnız geri alınabilir bir sistem ayarı (policy_control) denenir, çoğu yazılım bunu yok sayar. Sistem uygulaması ")
        append("kapatılmaz, ekran boyutu değiştirilmez. Ayar kalıcıdır ve uygulama kaldırılınca kendiliğinden geri alınmaz: ")
        append("kaldırmadan önce \"Geri al\"a basın; kaldırdıysanız bilgisayardan \"${SystemBarHider.MANUAL_UNDO}\" çalıştırın ")
        append("(BYD anahtarı denediyseniz ekranda yazan eski değeri \"adb shell settings put <alan> <anahtar> <değer>\" ile yazın).")
    }
}
