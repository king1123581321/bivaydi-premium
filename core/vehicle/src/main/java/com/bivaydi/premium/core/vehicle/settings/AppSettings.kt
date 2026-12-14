package com.bivaydi.premium.core.vehicle.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Basit, kalıcı kullanıcı tercihleri (SharedPreferences + StateFlow). */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("bivaydi_settings", Context.MODE_PRIVATE)

    private fun intFlow(key: String, def: Int) = MutableStateFlow(prefs.getInt(key, def))
    private fun boolFlow(key: String, def: Boolean) = MutableStateFlow(prefs.getBoolean(key, def))
    private fun floatFlow(key: String, def: Float) = MutableStateFlow(prefs.getFloat(key, def))

    private val _projectionFps = intFlow("projection_fps", 30)
    val projectionFps: StateFlow<Int> = _projectionFps.asStateFlow()
    fun setProjectionFps(v: Int) { prefs.edit().putInt("projection_fps", v).apply(); _projectionFps.value = v }

    private val _preferHevc = boolFlow("prefer_hevc", false)
    val preferHevc: StateFlow<Boolean> = _preferHevc.asStateFlow()
    fun setPreferHevc(v: Boolean) { prefs.edit().putBoolean("prefer_hevc", v).apply(); _preferHevc.value = v }

    /** 0 = 12.3", 1 = 10.25", 2 = 8.8" */
    private val _clusterProfile = intFlow("cluster_profile", 1)
    val clusterProfile: StateFlow<Int> = _clusterProfile.asStateFlow()
    fun setClusterProfile(v: Int) { prefs.edit().putInt("cluster_profile", v).apply(); _clusterProfile.value = v }

    /** 0 = harita (_0), 1 = sade (_1) */
    private val _clusterLayout = intFlow("cluster_layout", 0)
    val clusterLayout: StateFlow<Int> = _clusterLayout.asStateFlow()
    fun setClusterLayout(v: Int) { prefs.edit().putInt("cluster_layout", v).apply(); _clusterLayout.value = v }

    /** Ekran HUD'u (telefon/tablet torpidoda ya da orta ekran) ayna modu açık mı. */
    private val _hudMirror = boolFlow("hud_mirror", true)
    val hudMirror: StateFlow<Boolean> = _hudMirror.asStateFlow()
    fun setHudMirror(v: Boolean) { prefs.edit().putBoolean("hud_mirror", v).apply(); _hudMirror.value = v }

    /**
     * Ayna ekseni: 0 = dikey (scaleY −1; cihazın üst kenarı cama dönük — ön cam yansıması),
     * 1 = yatay (scaleX −1; cihaz ters konmuş, üst kenarı sürücüye dönük).
     */
    private val _hudMirrorAxis = intFlow("hud_mirror_axis", 0)
    val hudMirrorAxis: StateFlow<Int> = _hudMirrorAxis.asStateFlow()
    fun setHudMirrorAxis(v: Int) { prefs.edit().putInt("hud_mirror_axis", v).apply(); _hudMirrorAxis.value = v }

    /** Ekran HUD tasarımı: 0 Yalnız Hız, 1 Önce Rota, 2 Dinamik Yay, 3 Spor, 4 Eko Süzülüş, 5 ADAS Şerit, 6 Ralli. */
    private val _hudDesign = intFlow("hud_design", 0)
    val hudDesign: StateFlow<Int> = _hudDesign.asStateFlow()
    fun setHudDesign(v: Int) { prefs.edit().putInt("hud_design", v).apply(); _hudDesign.value = v }

    private val _hudBroadcastEnabled = boolFlow("hud_broadcast", false)
    val hudBroadcastEnabled: StateFlow<Boolean> = _hudBroadcastEnabled.asStateFlow()
    fun setHudBroadcastEnabled(v: Boolean) { prefs.edit().putBoolean("hud_broadcast", v).apply(); _hudBroadcastEnabled.value = v }

    private val _electricityPrice = floatFlow("electricity_price", 8.0f)
    val electricityPrice: StateFlow<Float> = _electricityPrice.asStateFlow()
    fun setElectricityPrice(v: Float) { prefs.edit().putFloat("electricity_price", v).apply(); _electricityPrice.value = v }

    private val _fuelPrice = floatFlow("fuel_price", 45.0f)
    val fuelPrice: StateFlow<Float> = _fuelPrice.asStateFlow()
    fun setFuelPrice(v: Float) { prefs.edit().putFloat("fuel_price", v).apply(); _fuelPrice.value = v }

    private val _iceConsumption = floatFlow("ice_l_100", 7.0f)
    val iceConsumption: StateFlow<Float> = _iceConsumption.asStateFlow()
    fun setIceConsumption(v: Float) { prefs.edit().putFloat("ice_l_100", v).apply(); _iceConsumption.value = v }

    // ---- Tasarım seçimleri ----
    /**
     * Gösterge tasarımı (ClusterDesign sırası): 0 Halkalar, 1 Ufuk Çizgisi, 2 Odak, 3 Tam Ekran Harita,
     * 4 Precision Minimal, 5 Dual Chrono, 6 Performance GT, 7 EV Flow, 8 Nav-Centric, 9 Retro Digital, 10 Overland.
     */
    private val _clusterDesign = intFlow("cluster_design", 0)
    val clusterDesign: StateFlow<Int> = _clusterDesign.asStateFlow()
    fun setClusterDesign(v: Int) { prefs.edit().putInt("cluster_design", v).apply(); _clusterDesign.value = v }

    /** Görünüm: 0 otomatik (saate göre), 1 gece, 2 gündüz. */
    private val _appearance = intFlow("appearance", 0)
    val appearance: StateFlow<Int> = _appearance.asStateFlow()
    fun setAppearance(v: Int) { prefs.edit().putInt("appearance", v).apply(); _appearance.value = v }

    /** Halkalar tasarımında ortada araç yerine harita. */
    private val _ringsCenterMap = boolFlow("rings_center_map", false)
    val ringsCenterMap: StateFlow<Boolean> = _ringsCenterMap.asStateFlow()
    fun setRingsCenterMap(v: Boolean) { prefs.edit().putBoolean("rings_center_map", v).apply(); _ringsCenterMap.value = v }

    /** Launcher düzeni her sürüş durumu için: 0 Stüdyo, 1 Bölünmüş, 2 Izgara, 3 Kokpit (LauncherStyle sırası). */
    private val _layoutPark = intFlow("layout_park", 0)
    val layoutPark: StateFlow<Int> = _layoutPark.asStateFlow()
    private val _layoutDrive = intFlow("layout_drive", 1)
    val layoutDrive: StateFlow<Int> = _layoutDrive.asStateFlow()
    private val _layoutCharge = intFlow("layout_charge", 2)
    val layoutCharge: StateFlow<Int> = _layoutCharge.asStateFlow()
    fun setLayout(mode: Int, style: Int) {
        when (mode) {
            0 -> { prefs.edit().putInt("layout_park", style).apply(); _layoutPark.value = style }
            1 -> { prefs.edit().putInt("layout_drive", style).apply(); _layoutDrive.value = style }
            else -> { prefs.edit().putInt("layout_charge", style).apply(); _layoutCharge.value = style }
        }
    }

    /** 3D araç boya rengi (ARGB). Varsayılan: beyaz (Seal U EV). */
    private val _carPaint = intFlow("car_paint", 0xFFF2F3F5.toInt())
    val carPaint: StateFlow<Int> = _carPaint.asStateFlow()
    fun setCarPaint(v: Int) { prefs.edit().putInt("car_paint", v).apply(); _carPaint.value = v }

    /** CarPlay (DiPlay) aktifken göstergeyi ona bırak. */
    /** Aracın göstergesinde ne çizilsin: false = yalnız harita (BYD penceresi), true = seçili kadran tasarımı. */
    private val _clusterShowDesign = boolFlow("cluster_show_design", false)
    val clusterShowDesign: StateFlow<Boolean> = _clusterShowDesign.asStateFlow()
    fun setClusterShowDesign(v: Boolean) { prefs.edit().putBoolean("cluster_show_design", v).apply(); _clusterShowDesign.value = v }

    /** "Kadran rengi duvar kâğıdını izlesin": gösterge paleti duvar kâğıdının tonu + vurgusundan (yalnız arayüz). */
    private val _clusterFollowWallpaper = boolFlow("cluster_follow_wallpaper", true)
    val clusterFollowWallpaper: StateFlow<Boolean> = _clusterFollowWallpaper.asStateFlow()
    fun setClusterFollowWallpaper(v: Boolean) { prefs.edit().putBoolean("cluster_follow_wallpaper", v).apply(); _clusterFollowWallpaper.value = v }

    private val _yieldClusterToCarPlay = boolFlow("yield_cluster_carplay", true)
    val yieldClusterToCarPlay: StateFlow<Boolean> = _yieldClusterToCarPlay.asStateFlow()
    fun setYieldClusterToCarPlay(v: Boolean) { prefs.edit().putBoolean("yield_cluster_carplay", v).apply(); _yieldClusterToCarPlay.value = v }

    // ---- Sürüş asistanı UYARILARI (yalnız görsel + ses; araca komut yok) ----
    /** AR ekranında şerit dışına çıkma uyarısı (kısa ton + kenar parlaması). */
    // Varsayılan kapalı: araçtan sinyal bilgisi gelene kadar şerit değiştirirken de uyarırdı.
    private val _assistLaneWarning = boolFlow("assist_lane_warning", false)
    val assistLaneWarning: StateFlow<Boolean> = _assistLaneWarning.asStateFlow()
    fun setAssistLaneWarning(v: Boolean) { prefs.edit().putBoolean("assist_lane_warning", v).apply(); _assistLaneWarning.value = v }

    /** AR ekranında takip mesafesi (≈ zaman aralığı) uyarısı. */
    private val _assistHeadwayWarning = boolFlow("assist_headway_warning", true)
    val assistHeadwayWarning: StateFlow<Boolean> = _assistHeadwayWarning.asStateFlow()
    fun setAssistHeadwayWarning(v: Boolean) { prefs.edit().putBoolean("assist_headway_warning", v).apply(); _assistHeadwayWarning.value = v }

    /** AR ekranında ≈ çarpışma zamanı uyarısı (deneysel). Varsayılan kapalı: mesafeler tek kamera tahminidir. */
    private val _assistCollisionWarning = boolFlow("assist_collision_warning", false)
    val assistCollisionWarning: StateFlow<Boolean> = _assistCollisionWarning.asStateFlow()
    fun setAssistCollisionWarning(v: Boolean) { prefs.edit().putBoolean("assist_collision_warning", v).apply(); _assistCollisionWarning.value = v }

    /** Dururken "öndeki araç kalktı" bildirimi. Varsayılan kapalı. */
    private val _assistLeadDeparted = boolFlow("assist_lead_departed", false)
    val assistLeadDeparted: StateFlow<Boolean> = _assistLeadDeparted.asStateFlow()
    fun setAssistLeadDeparted(v: Boolean) { prefs.edit().putBoolean("assist_lead_departed", v).apply(); _assistLeadDeparted.value = v }

    // ---- Sürüş sahnesi (vites D; yalnız görsel, araca komut yok) ----
    /** Vites D'ye geçince orta ekran Sürüş sahnesine otomatik geçsin. Varsayılan KAPALI. */
    private val _driveSceneAutoD = boolFlow("drive_scene_auto_d", false)
    val driveSceneAutoD: StateFlow<Boolean> = _driveSceneAutoD.asStateFlow()
    fun setDriveSceneAutoD(v: Boolean) { prefs.edit().putBoolean("drive_scene_auto_d", v).apply(); _driveSceneAutoD.value = v }

    /** Sahne göstergede de (kadran katman yuvası) gösterilsin. Varsayılan KAPALI. */
    private val _driveSceneOnCluster = boolFlow("drive_scene_on_cluster", false)
    val driveSceneOnCluster: StateFlow<Boolean> = _driveSceneOnCluster.asStateFlow()
    fun setDriveSceneOnCluster(v: Boolean) { prefs.edit().putBoolean("drive_scene_on_cluster", v).apply(); _driveSceneOnCluster.value = v }

    /** Sahnede öndeki araç vurgusu (≈ zaman aralığı). */
    private val _driveSceneLead = boolFlow("drive_scene_lead", true)
    val driveSceneLead: StateFlow<Boolean> = _driveSceneLead.asStateFlow()
    fun setDriveSceneLead(v: Boolean) { prefs.edit().putBoolean("drive_scene_lead", v).apply(); _driveSceneLead.value = v }

    /** Sahnede önde yaya/bisikletli vurgusu. */
    private val _driveScenePedestrian = boolFlow("drive_scene_pedestrian", true)
    val driveScenePedestrian: StateFlow<Boolean> = _driveScenePedestrian.asStateFlow()
    fun setDriveScenePedestrian(v: Boolean) { prefs.edit().putBoolean("drive_scene_pedestrian", v).apply(); _driveScenePedestrian.value = v }

    /** Sahnede şerit çizgisine yaklaşma vurgusu. Varsayılan kapalı (sinyal bilgisi her araçta gelmiyor). */
    private val _driveSceneLane = boolFlow("drive_scene_lane", false)
    val driveSceneLane: StateFlow<Boolean> = _driveSceneLane.asStateFlow()
    fun setDriveSceneLane(v: Boolean) { prefs.edit().putBoolean("drive_scene_lane", v).apply(); _driveSceneLane.value = v }

    /** Sahnede kör nokta kırmızısı (yalnız araçtan veri geliyorsa). */
    private val _driveSceneBlindSpot = boolFlow("drive_scene_blind_spot", true)
    val driveSceneBlindSpot: StateFlow<Boolean> = _driveSceneBlindSpot.asStateFlow()
    fun setDriveSceneBlindSpot(v: Boolean) { prefs.edit().putBoolean("drive_scene_blind_spot", v).apply(); _driveSceneBlindSpot.value = v }

    /** Sahnede yağmur/kar efekti ve "kaygan yol olabilir" notu. */
    private val _driveSceneWeather = boolFlow("drive_scene_weather", true)
    val driveSceneWeather: StateFlow<Boolean> = _driveSceneWeather.asStateFlow()
    fun setDriveSceneWeather(v: Boolean) { prefs.edit().putBoolean("drive_scene_weather", v).apply(); _driveSceneWeather.value = v }

    // ---- Kör nokta kamerası (aracın kendi radarı uyarınca; yalnız görüntü, araca komut yok) ----
    private fun stringFlow(key: String, def: String) = MutableStateFlow(prefs.getString(key, def) ?: def)

    private val _blindSpotCameraEnabled = boolFlow("blind_spot_camera", true)
    val blindSpotCameraEnabled: StateFlow<Boolean> = _blindSpotCameraEnabled.asStateFlow()
    fun setBlindSpotCameraEnabled(v: Boolean) { prefs.edit().putBoolean("blind_spot_camera", v).apply(); _blindSpotCameraEnabled.value = v }

    /** Sol kör nokta için Camera2 kimliği; "" = seçilmedi (eşleme doğrulanmadığı için kullanıcı seçer). */
    private val _blindSpotLeftCameraId = stringFlow("blind_spot_left_cam", "")
    val blindSpotLeftCameraId: StateFlow<String> = _blindSpotLeftCameraId.asStateFlow()
    fun setBlindSpotLeftCameraId(v: String) { prefs.edit().putString("blind_spot_left_cam", v).apply(); _blindSpotLeftCameraId.value = v }

    /** Sağ kör nokta için Camera2 kimliği; "" = seçilmedi. */
    private val _blindSpotRightCameraId = stringFlow("blind_spot_right_cam", "")
    val blindSpotRightCameraId: StateFlow<String> = _blindSpotRightCameraId.asStateFlow()
    fun setBlindSpotRightCameraId(v: String) { prefs.edit().putString("blind_spot_right_cam", v).apply(); _blindSpotRightCameraId.value = v }

    /** Kör nokta penceresinin yeri: 0 = sağ üst köşe, 1 = sol üst köşe. */
    private val _blindSpotPosition = intFlow("blind_spot_position", 0)
    val blindSpotPosition: StateFlow<Int> = _blindSpotPosition.asStateFlow()
    fun setBlindSpotPosition(v: Int) { prefs.edit().putInt("blind_spot_position", v).apply(); _blindSpotPosition.value = v }

    /** Sinyal verilince o tarafın kamerasını göster (yalnız sinyal GERÇEKTEN okunuyorsa, ör. CarPropertyManager). */
    private val _blindSpotOnSignal = boolFlow("blind_spot_on_signal", true)
    val blindSpotOnSignal: StateFlow<Boolean> = _blindSpotOnSignal.asStateFlow()
    fun setBlindSpotOnSignal(v: Boolean) { prefs.edit().putBoolean("blind_spot_on_signal", v).apply(); _blindSpotOnSignal.value = v }

    // ---- CarPlay yönlendirmesi (bildirimden; ikincil kaynak) ----
    /** Kendi rotamız yokken CarPlay talimatlarını da sesli oku. Varsayılan KAPALI: CarPlay zaten kendi sesiyle okur. */
    private val _carPlayVoice = boolFlow("carplay_voice", false)
    val carPlayVoice: StateFlow<Boolean> = _carPlayVoice.asStateFlow()
    fun setCarPlayVoice(v: Boolean) { prefs.edit().putBoolean("carplay_voice", v).apply(); _carPlayVoice.value = v }

    // ---- Kokpit (Tesla tarzı ana ekran) ----
    /** Hızlı "Klasik / Kokpit" geçişi: true → ana ekran (yatayda) her sürüş durumunda Kokpit. */
    private val _homeCockpit = boolFlow("home_cockpit", false)
    val homeCockpit: StateFlow<Boolean> = _homeCockpit.asStateFlow()
    fun setHomeCockpit(v: Boolean) { prefs.edit().putBoolean("home_cockpit", v).apply(); _homeCockpit.value = v }

    /**
     * Klasik dock'un yeri (core:ui DockPosition.index): 0 = Sol (varsayılan), 1 = Alt, 2 = Üst, 3 = Sağ.
     * Dikeyde Sol/Sağ alta düşer; Kokpit etkilenmez. Yüzen mini dock (uygulamaların üstünde) da bu kenarı izler.
     */
    private val _dockPosition = intFlow("dock_position", 0)
    val dockPosition: StateFlow<Int> = _dockPosition.asStateFlow()
    fun setDockPosition(v: Int) {
        val c = if (v in 0..3) v else 0
        prefs.edit().putInt("dock_position", c).apply(); _dockPosition.value = c
    }

    /**
     * "Uygulamaların üstünde göster" (yüzen bivaydi): 0 = Kapalı (varsayılan), 1 = Balon, 2 = Mini dock, 3 = Bilgi hapı.
     * Yalnız "Diğer uygulamaların üzerinde gösterme" izni varken çizilir; bivaydi öndeyken ve ekran kapalıyken gizli.
     */
    private val _floatingMode = intFlow("floating_mode", 0)
    val floatingMode: StateFlow<Int> = _floatingMode.asStateFlow()
    fun setFloatingMode(v: Int) {
        val c = if (v in 0..3) v else 0
        prefs.edit().putInt("floating_mode", c).apply(); _floatingMode.value = c
    }

    /**
     * Bölünmüş ekranın son düzeni (iki bölmenin içeriği, yatay/dikey oranlar, yatay/dikey diziliş). Biçimi uygulama
     * kökündeki `SplitConfig.encode/decode` belirler; burada yalnız saklanır. "" = varsayılan.
     */
    private val _splitConfig = stringFlow("split_config", "")
    val splitConfig: StateFlow<String> = _splitConfig.asStateFlow()
    fun setSplitConfig(v: String) {
        if (v == _splitConfig.value) return
        prefs.edit().putString("split_config", v).apply(); _splitConfig.value = v
    }

    /**
     * Kokpit "Klima" düğmesinin açacağı BYD paketi ("" = aday listesi + otomatik arama).
     * Yalnız BYD'nin kendi klima ekranını AÇAR; araca hiçbir komut gönderilmez.
     */
    private val _climatePackage = stringFlow("climate_package", "")
    val climatePackage: StateFlow<String> = _climatePackage.asStateFlow()
    fun setClimatePackage(v: String) { prefs.edit().putString("climate_package", v.trim()).apply(); _climatePackage.value = v.trim() }

    // ---- Sesli komut (deneysel; varsayılan KAPALI; yalnız bas-konuş, sürekli mikrofon yok) ----
    /** Tüm sürüş kilitlerini kaldır (varsayılan kapalı). Bkz. SafetyOverride. */
    private val _allLocksOff = boolFlow("all_locks_off", false).also { com.bivaydi.premium.core.vehicle.SafetyOverride.allLocksOff = it.value }
    val allLocksOff: StateFlow<Boolean> = _allLocksOff.asStateFlow()
    fun setAllLocksOff(v: Boolean) {
        prefs.edit().putBoolean("all_locks_off", v).apply(); _allLocksOff.value = v
        com.bivaydi.premium.core.vehicle.SafetyOverride.allLocksOff = v
    }

    /**
     * "Araç konfor kontrolleri (deneysel)" ana anahtarı (CLAUDE.md 2026-12-14). Varsayılan KAPALI; açılması onay
     * diyaloğu ister; açıkken turuncu rozet. Kapanınca kilit açma otomasyonu onayı da düşer. Bkz. control/ComfortController.
     */
    private val _comfortControls = boolFlow("comfort_controls", false)
    val comfortControls: StateFlow<Boolean> = _comfortControls.asStateFlow()
    fun setComfortControls(v: Boolean) {
        prefs.edit().putBoolean("comfort_controls", v).apply(); _comfortControls.value = v
        if (!v) setComfortUnlockAutomation(false)
    }

    /** Otomasyonların kapı kilidini AÇABİLMESİ için ayrı ek onay (varsayılan KAPALI). */
    private val _comfortUnlockAutomation = boolFlow("comfort_unlock_automation", false)
    val comfortUnlockAutomation: StateFlow<Boolean> = _comfortUnlockAutomation.asStateFlow()
    fun setComfortUnlockAutomation(v: Boolean) {
        prefs.edit().putBoolean("comfort_unlock_automation", v).apply(); _comfortUnlockAutomation.value = v
    }

    private val _voiceCommandsEnabled = boolFlow("voice_commands", false)
    val voiceCommandsEnabled: StateFlow<Boolean> = _voiceCommandsEnabled.asStateFlow()
    fun setVoiceCommandsEnabled(v: Boolean) { prefs.edit().putBoolean("voice_commands", v).apply(); _voiceCommandsEnabled.value = v }

    /** Kayıtlı yerler "enlem,boylam" (ör. "41.0151,28.9795"); "" = kayıtlı değil. Biçim: navigation.voice.SavedPlace. */
    private val _homePlace = stringFlow("place_home", "")
    val homePlace: StateFlow<String> = _homePlace.asStateFlow()
    fun setHomePlace(v: String) { prefs.edit().putString("place_home", v.trim()).apply(); _homePlace.value = v.trim() }

    private val _workPlace = stringFlow("place_work", "")
    val workPlace: StateFlow<String> = _workPlace.asStateFlow()
    fun setWorkPlace(v: String) { prefs.edit().putString("place_work", v.trim()).apply(); _workPlace.value = v.trim() }

    /**
     * "Tam ekran" (varsayılan AÇIK): sistem çubukları gizlenir, kenardan kaydırınca geçici görünür. Yalnız kendi
     * penceremiz; araca komut yok. BYD çubukları gizlenemiyorsa Ayarlar'da belirtilir (core:ui FullScreen).
     */
    private val _immersive = boolFlow("immersive", true)
    val immersive: StateFlow<Boolean> = _immersive.asStateFlow()
    fun setImmersive(v: Boolean) { prefs.edit().putBoolean("immersive", v).apply(); _immersive.value = v }

    /**
     * "Ana ekran tuşu bivaydi'yi açsın" (varsayılan KAPALI). Uygulama HOME başlatıcısı OLMAZ (CLAUDE.md); sistem
     * başlatıcısı öne gelince kullanım olaylarından algılanıp bivaydi öne getirilir. Bkz. app/home/HomeRedirect.
     */
    private val _homeButtonRedirect = boolFlow("home_button_redirect", false)
    val homeButtonRedirect: StateFlow<Boolean> = _homeButtonRedirect.asStateFlow()
    fun setHomeButtonRedirect(v: Boolean) { prefs.edit().putBoolean("home_button_redirect", v).apply(); _homeButtonRedirect.value = v }

    // ---- Widget ana ekranı (feature:launcher/widgets; LauncherStyle.WIDGETS) ----
    /** Widget düzeni JSON'u (P/Sürüş/Şarj sayfaları, üst şerit, alt çubuk); biçim `WidgetJson`. "" = varsayılan. */
    private val _widgetLayout = stringFlow("widget_layout", "")
    val widgetLayout: StateFlow<String> = _widgetLayout.asStateFlow()
    fun setWidgetLayout(v: String) {
        if (v == _widgetLayout.value) return
        prefs.edit().putString("widget_layout", v).apply(); _widgetLayout.value = v
    }

    /** Birim tercihleri ("km,c,kw,bar,24"); biçim [UnitPrefs]. "" = varsayılan (metrik, 24 saat). */
    private val _units = stringFlow("units", "")
    val units: StateFlow<String> = _units.asStateFlow()
    fun setUnits(v: String) { prefs.edit().putString("units", v).apply(); _units.value = v }

    // ---- Kokpit yuvaları (sol kart / sağ büyük alan) ----
    /**
     * Kokpit içerik seçicisi: "map", "drive", "diplay", "iptv", "browser", "media", "scene", "camera" ya da
     * "app:<paket>". Biçim ve doğrulama `feature.launcher.cockpit.CockpitSlot`. Varsayılan: sol sürüş, sağ harita.
     */
    private val _cockpitLeftSlot = stringFlow("cockpit_left_slot", "drive")
    val cockpitLeftSlot: StateFlow<String> = _cockpitLeftSlot.asStateFlow()
    fun setCockpitLeftSlot(v: String) { prefs.edit().putString("cockpit_left_slot", v).apply(); _cockpitLeftSlot.value = v }

    private val _cockpitRightSlot = stringFlow("cockpit_right_slot", "map")
    val cockpitRightSlot: StateFlow<String> = _cockpitRightSlot.asStateFlow()
    fun setCockpitRightSlot(v: String) { prefs.edit().putString("cockpit_right_slot", v).apply(); _cockpitRightSlot.value = v }

    /**
     * Ana ekran harita alanının kaynağı: "auto" (DiPlay akıyorsa DiPlay, yoksa bivaydi; varsayılan), "bivaydi", "diplay".
     * Çözümleme `feature.navigation.HomeMapSource`. Gösterge (aracın ekranı) etkilenmez.
     */
    private val _homeMapSource = stringFlow("home_map_source", "auto")
    val homeMapSource: StateFlow<String> = _homeMapSource.asStateFlow()
    fun setHomeMapSource(v: String) { prefs.edit().putString("home_map_source", v).apply(); _homeMapSource.value = v }
}
