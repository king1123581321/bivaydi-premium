package com.bivaydi.premium.carbar

import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bivaydi.premium.AppContainer
import com.bivaydi.premium.core.ui.CarBarEditorSheet
import com.bivaydi.premium.core.ui.CarBarItem
import com.bivaydi.premium.core.ui.CarBarLive
import com.bivaydi.premium.core.ui.CarControlBar
import com.bivaydi.premium.core.ui.appleSpring
import com.bivaydi.premium.core.ui.barHeightDp
import com.bivaydi.premium.core.ui.rememberCarBarStore
import com.bivaydi.premium.core.vehicle.control.ComfortCommand
import com.bivaydi.premium.core.vehicle.control.ComfortFeature
import com.bivaydi.premium.core.vehicle.control.ComfortOrigin
import com.bivaydi.premium.core.vehicle.control.DefrostTarget
import com.bivaydi.premium.core.vehicle.control.SeatPos
import com.bivaydi.premium.feature.launcher.cockpit.BydScreen
import com.bivaydi.premium.feature.launcher.cockpit.BydScreens
import com.bivaydi.premium.feature.launcher.cockpit.CockpitLaunchers
import com.bivaydi.premium.feature.media.NowPlaying
import com.bivaydi.premium.home.HomeRedirect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Araç kontrol çubuğunu uygulama köküne bağlar: ayarı okur, canlı değerleri toplar, öğe eylemlerini yürütür ve
 * uzun basınca "Kontrol çubuğunu düzenle" sayfasını açar. Kökte tüm içeriğin ALTINDA, tam genişlikte durur
 * (yan/alt dock ve Kokpit'in kendi çubuğu onun üstünde kalır).
 *
 * Klima/koltuk/buğu/fan/araç: "Araç konfor kontrolleri (deneysel)" açık VE araç ilgili özelliği yazılabilir bildiriyorsa
 * gerçek konfor komutu (ComfortController: politika + geri okuma + günlük; CLAUDE.md 2026-12-14); değilse eskisi gibi
 * BYD'nin kendi ekranını AÇAR. Mevcut değer okunamıyorsa (koltuk kademesi, buz çözme durumu) tahmin edilmez, ekran açılır.
 * Medya: etkin medya oturumu / medya tuşu (uygulama düzeyi) ve ünitenin medya sesi (AudioManager).
 */
@Composable
fun CarBarHost(
    container: AppContainer,
    inCockpit: Boolean,
    outsideTempC: Int?,
    homeSelected: Boolean,
    splitActive: Boolean,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onAppLibrary: () -> Unit,
    onSplit: () -> Unit,
    onSettings: () -> Unit,
    /** "Araç" düğmesi, konfor kontrolleri açıkken: bivaydi'nin Araç kontrolleri sayfası. */
    onVehicleControls: () -> Unit = {},
    /** İçerik tam ekranken (Medya web / tarayıcı "Tam ekran") çubuk yayla çekilir. */
    hidden: Boolean = false,
) {
    val ctx = LocalContext.current
    val store = rememberCarBarStore()
    val config by store.config.collectAsStateWithLifecycle()
    val climatePkg by container.settings.climatePackage.collectAsStateWithLifecycle()
    val nowPlaying by NowPlaying.state.collectAsStateWithLifecycle()
    val comfortOn by container.settings.comfortControls.collectAsStateWithLifecycle()
    val comfortDiag by container.comfort.diagnostics.collectAsStateWithLifecycle()
    val comfortState by container.comfort.state.collectAsStateWithLifecycle()
    fun canSend(f: ComfortFeature) = comfortOn && comfortDiag.writable(f)
    fun send(cmd: ComfortCommand) {
        container.comfort.sendAsync(cmd, ComfortOrigin.USER) { r ->
            if (!r.ok) android.os.Handler(android.os.Looper.getMainLooper()).post { CockpitLaunchers.toast(ctx, "${r.kind}: ${r.detail}") }
        }
    }
    var editing by remember { mutableStateOf(false) }
    // İlk dokunuşta gecikme olmasın: BYD ekran adayları arka planda bir kez okunur.
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { BydScreens.prewarm(ctx.applicationContext) } }

    val live = CarBarLive(
        // Kabin sıcaklığı yalnız aracın kendi bildirdiği (HVAC_TEMPERATURE_CURRENT, konfor açık ve okunabiliyorsa); yoksa null.
        cabinTempC = if (comfortOn) comfortState.cabinTempC?.let { Math.round(it) } else null,
        outsideTempC = outsideTempC,
        playing = nowPlaying?.playing == true,
        homeSelected = homeSelected,
        splitActive = splitActive,
    )
    val onItem: (CarBarItem) -> Unit = { item ->
        when (item) {
            CarBarItem.BACK -> onBack()
            CarBarItem.HOME -> onHome()
            CarBarItem.BYD_HOME -> CarBarActions.openSystemHome(ctx)
            CarBarItem.CLIMATE_LOWER ->
                if (canSend(ComfortFeature.CLIMATE_TEMP)) send(ComfortCommand.StepTemperature(up = false)) else CarBarActions.openClimate(ctx, climatePkg)
            CarBarItem.CLIMATE_RAISE ->
                if (canSend(ComfortFeature.CLIMATE_TEMP)) send(ComfortCommand.StepTemperature(up = true)) else CarBarActions.openClimate(ctx, climatePkg)
            CarBarItem.CLIMATE_TEMP -> if (canSend(ComfortFeature.CLIMATE_TEMP)) onVehicleControls() else CarBarActions.openClimate(ctx, climatePkg)
            CarBarItem.SEAT -> {
                val cmd = if (canSend(ComfortFeature.SEAT_HEAT)) container.comfort.nextSeatHeat(SeatPos.DRIVER) else null
                if (cmd != null) send(cmd) else BydScreens.open(ctx, BydScreen.SEAT, climatePkg)
            }
            CarBarItem.DEFROST -> {
                val cmd = if (canSend(ComfortFeature.DEFROST_FRONT)) container.comfort.toggleDefrost(DefrostTarget.FRONT) else null
                if (cmd != null) send(cmd) else BydScreens.open(ctx, BydScreen.DEFROST, climatePkg)
            }
            CarBarItem.FAN ->
                if (canSend(ComfortFeature.FAN)) send(ComfortCommand.StepFan(up = true, wrap = true)) else BydScreens.open(ctx, BydScreen.FAN, climatePkg)
            CarBarItem.VEHICLE -> if (comfortOn && comfortDiag.anyWritable) onVehicleControls() else BydScreens.open(ctx, BydScreen.VEHICLE, climatePkg)
            CarBarItem.PLAY_PAUSE -> { NowPlaying.attach(ctx); NowPlaying.playPause() }
            CarBarItem.NEXT -> { NowPlaying.attach(ctx); NowPlaying.next() }
            CarBarItem.VOLUME_DOWN -> CockpitLaunchers.adjustMediaVolume(ctx, up = false)
            CarBarItem.VOLUME_UP -> CockpitLaunchers.adjustMediaVolume(ctx, up = true)
            CarBarItem.APP_LIBRARY -> onAppLibrary()
            CarBarItem.SPLIT -> onSplit()
            CarBarItem.SETTINGS -> onSettings()
        }
    }

    AnimatedVisibility(
        visible = !hidden && config.barHeightDp(inCockpit) > 0,
        enter = expandVertically(appleSpring(), expandFrom = Alignment.Top) + fadeIn(appleSpring()),
        exit = shrinkVertically(appleSpring(), shrinkTowards = Alignment.Top) + fadeOut(appleSpring()),
        label = "carBar",
    ) {
        CarControlBar(config, live, onItem = onItem, onEdit = { editing = true })
    }
    if (editing) CarBarEditorSheet(config, store::update, onDismiss = { editing = false }, live = live)
}

/** Çubuğun dış eylemleri (yalnız ekran açar; konfor komutları CarBarHost'ta ComfortController'a gider). */
internal object CarBarActions {
    /** BYD klima ekranı: sıcaklığı biz değiştirmeyiz, ‹ › oklar da yalnız bu ekranı açar. */
    fun openClimate(ctx: Context, climatePkg: String) {
        val ok = CockpitLaunchers.climateIntent(ctx, climatePkg)?.let { CockpitLaunchers.start(ctx, it) } ?: false
        if (!ok) CockpitLaunchers.toast(ctx, "Klima ekranı bulunamadı")
    }

    /**
     * Sistemin (BYD) ana ekranı. "Ana ekran tuşu bivaydi'yi açsın" açıksa önce kaçış işaretlenir; yoksa yönlendirme
     * servisi kullanıcıyı hemen bivaydi'ye geri getirirdi.
     */
    fun openSystemHome(ctx: Context) {
        HomeRedirect.noteOpeningSystemHome()
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!CockpitLaunchers.start(ctx, i)) CockpitLaunchers.toast(ctx, "BYD ana ekranı açılamadı")
    }
}
