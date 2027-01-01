package pl.mati.carlauncher.data

import pl.mati.carlauncher.BuildConfig

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow

/** Profil kierowcy i auta z kreatora pierwszego uruchomienia. */
data class Profile(
    val name: String = "",
    val brand: String = "",
    val model: String = "",
    val engine: String = "",
    val year: String = "",
    val fuel: String = "Diesel",
    val home: String = "",
    val work: String = "",
    val setupDone: Boolean = false,
    /** Współrzędne domu / pracy (np. ustawione z telefonu) – trasa bez szukania adresu. */
    val homeLat: Double? = null,
    val homeLon: Double? = null,
    val workLat: Double? = null,
    val workLon: Double? = null,
) {
    val carName: String
        get() = listOf(brand, model, engine).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Mój samochód" }
    val shortCar: String
        get() = listOf(model, engine).filter { it.isNotBlank() }.joinToString(" ")
    val isDiesel: Boolean get() = fuel == "Diesel"
    val rpmMax: Int get() = if (isDiesel) 5000 else 7000
    val rpmRed: Int get() = if (isDiesel) 4200 else 6200
}

object Prefs {
    const val DEFAULT_ACCENT = 0xFF2FD3F0.toInt()

    private var sp: SharedPreferences? = null

    val accent = MutableStateFlow(DEFAULT_ACCENT)
    val obdMac = MutableStateFlow<String?>(null)
    /** Gdzie auto ma temperaturę oleju (blok VAG „moduł:blok:pole”), znalezione automatycznie. */
    val obdOil = MutableStateFlow<String?>(null)
    /** Odświeżanie danych z auta (ekran „Informacje” w MainApp): -1 wył., 0 tylko po starcie, N = co N min. */
    val carInfoRefresh = MutableStateFlow(15)
    /** Ręcznie wybrany ekran z danymi auta (ComponentName.flattenToString), null = sam wykryj. */
    val carInfoApp = MutableStateFlow<String?>(null)
    /** Odświeżanie pod zasłoną (zrzut CAR OS nad ekranem „Informacje”). */
    val carInfoHidden = MutableStateFlow(true)
    val profile = MutableStateFlow(Profile())
    val wallpaper = MutableStateFlow(0)
    val autoNight = MutableStateFlow(true)
    val nightNow = MutableStateFlow(false)
    val bootAnim = MutableStateFlow(true)
    val autoUpdate = MutableStateFlow(true)
    val updateWifiOnly = MutableStateFlow(true)
    /** Kanał aktualizacji: wersje testowe (beta 2.0) zamiast stabilnych. W wersji beta domyślnie włączony. */
    val updateBeta = MutableStateFlow(BuildConfig.BETA)
    val reverseCam = MutableStateFlow(true)
    /** Podpowiedź zmiany biegu (↑ / ↓) przy wskazaniu biegu. */
    val gearHint = MutableStateFlow(true)
    /** Dodatek CAR OS ADAS: włączony, kiedy startuje ("auto" przy jeździe, "always", "manual"), po ilu min postoju gaśnie. */
    val adasEnabled = MutableStateFlow(true)
    val adasMode = MutableStateFlow("auto")
    val adasStopMin = MutableStateFlow(5)
    /** Ostrzeżenia ADAS na ekranie CAR OS (baner i czerwona ramka). */
    val adasAlerts = MutableStateFlow(true)
    /** Progi podpowiedzi zmiany biegu (obr/min): wyższy od [gearUpRpm], niższy od [gearDownRpm] w dół. */
    val gearUpRpm = MutableStateFlow(2500)
    val gearDownRpm = MutableStateFlow(1800)
    /** Nauczone przełożenia skrzyni (histogram km/h na 1000 obr). */
    val gearHist = MutableStateFlow<String?>(null)
    val mapsInBackground = MutableStateFlow(true)
    /** Korki (TomTom): klucz, warstwa na mapie, czas z korkami, komunikat głosowy o korku. */
    val tomtomKey = MutableStateFlow("")
    val trafficMap = MutableStateFlow(true)
    val trafficEta = MutableStateFlow(true)
    /** W czasie jazdy proponuj szybszą trasę omijającą korki / zamknięte drogi. */
    val smartReroute = MutableStateFlow(true)
    /** Minimalny zasięg paliwa (km) – zapas przy planowaniu tankowania na trasie. */
    val minFuelRange = MutableStateFlow(100)
    val trafficVoice = MutableStateFlow(true)
    /** Pozycja na żywo do telefonu: co ile sekund (0 – na bieżąco) i adres bazy Firebase (pusty – tylko przekaźnik). */
    val liveInterval = MutableStateFlow(10)
    val fbUrl = MutableStateFlow("")
    val homeTiles = MutableStateFlow("speed,coolant,boost")
    /** Układ ekranu głównego: udział mapy w szerokości, mapa po prawej, widoczność mapy i muzyki. */
    val homeSplit = MutableStateFlow(0.6f)
    /** Testowy wygląd 2.0 ekranu głównego (styl minimalistyczny). */
    val ui2 = MutableStateFlow(false)
    /** Motyw systemu: "classic" (CAR OS 1) albo "minimal" (2.0). */
    val uiTheme = MutableStateFlow("classic")
    val homeSwap = MutableStateFlow(false)
    val homeShowMap = MutableStateFlow(true)
    val homeShowMedia = MutableStateFlow(true)
    val autoResumeMusic = MutableStateFlow(true)
    val suggestHome = MutableStateFlow(true)
    val homeFrom = MutableStateFlow(14)
    val homeTo = MutableStateFlow(19)
    val homeWeekdaysOnly = MutableStateFlow(true)
    /** Wybrane aplikacje źródeł: "pakiet/aktywność", pusto = wykrywanie automatyczne. */
    val radioApp = MutableStateFlow("")
    val btApp = MutableStateFlow("")
    val animations = MutableStateFlow(true)
    /** Zima: „auto” (1.12–6.01), „on” (zawsze), „off”. */
    val winter = MutableStateFlow("auto")
    /** Ostrzeżenie „Uwaga, ślisko” przy temperaturze ≤ 4 °C. */
    val iceWarn = MutableStateFlow(true)
    /** Pogoda na ekranie: śnieg, deszcz, burza, mgła, słońce, gwiazdy – wg pogody. */
    val weatherFx = MutableStateFlow(true)
    /** Rok, w którym był już noworoczny pokaz (raz w roku). */
    val newYearShown = MutableStateFlow(0)
    /** Dźwięk petard i fajerwerków. */
    val fireworksSound = MutableStateFlow(true)
    /** Interfejs Glass w stylu iOS 26 (wczesny dostęp) – nakładka na każdy motyw. */
    val glassUi = MutableStateFlow(false)
    /** Animacja kropli w menu Glass (wył. = kropla od razu przeskakuje, wygląd zostaje). */
    val glassAnim = MutableStateFlow(true)
    /** Styl szkła: false = gładkie (przejrzyste, załamanie na krawędziach), true = matowe (rozmyte). */
    val glassFrost = MutableStateFlow(false)
    /** Wygląd (Glass, jasny / ciemny, akcent) taki sam jak w CAR OS Connect – w obie strony. */
    val lookSync = MutableStateFlow(true)
    /** Nie pozwalaj wysuwać systemowego paska / zasłony powiadomień nad CAR OS. */
    val blockStatusBar = MutableStateFlow(true)
    /** Tryb dzień/noc: "lights" (światła auta), "sun", "light", "dark". */
    val themeMode = MutableStateFlow("lights")
    /** Jasny wariant: "perla", "piasek", "mgla". */
    val lightVariant = MutableStateFlow("perla")
    /** Jasność ekranu (%) w dzień i w nocy (-1 = jeszcze nie zapamiętana). */
    val briDay = MutableStateFlow(-1)
    val briNight = MutableStateFlow(35)
    /** Mapa: "vector" = OpenFreeMap 3D (MapLibre), "osm" = klasyczne kafelki OSM. */
    val mapEngine = MutableStateFlow("vector")
    val map3d = MutableStateFlow(true)
    /** Numery domów na mapie (od dużego przybliżenia). */
    val mapHouseNumbers = MutableStateFlow(true)
    /** Styl mapy: "std" – standardowy (dzień/noc), "miami" – zachód słońca / neon. */
    val mapTheme = MutableStateFlow("std")
    /** Budynki 3D jak prawdziwe (okna, dachy, sklepy) zamiast gładkich brył. */
    val mapRealBuildings = MutableStateFlow(true)
    val mapHeadingUp = MutableStateFlow(true)
    /** Przyciąganie pozycji auta do drogi na mapie. */
    val mapSnap = MutableStateFlow(true)
    /** Kamera adaptacyjna: oddala się przed skrętem (bardziej na dużych skrzyżowaniach), mniej pochylona, budynki półprzezroczyste. */
    val mapAdaptive = MutableStateFlow(true)
    /** Światła, STOP, ustąp, przejścia, przejazdy, fotoradary na mapie (OSM). */
    val mapSigns = MutableStateFlow(true)
    val turboTimer = MutableStateFlow(true)
    // alarmy auta z OBD (cały ekran)
    val alarmsOn = MutableStateFlow(true)
    /** Wyłączone rodzaje (id z CarAlarm.Kind). */
    val alarmsOff = MutableStateFlow<Set<String>>(emptySet())
    val alarmVoice = MutableStateFlow(true)
    val alarmCoolant = MutableStateFlow(115)
    val alarmOil = MutableStateFlow(135)
    /** Kto prowadzi: "caros" (własna nawigacja z głosem) albo "google" (Mapy Google w tle). */
    val navEngine = MutableStateFlow("caros")
    val navVoice = MutableStateFlow(true)
    /** Pasy ruchu na banerze nawigacji i „Zajmij prawy pas” w komunikatach. */
    val navLanes = MutableStateFlow(true)
    /** Pozycja auta na żywo w CAR OS Connect (gdy auto jedzie). */
    val shareLive = MutableStateFlow(true)
    /** Ile razy licznik rozciąga obraz z radia w poziomie (1 = bez dopasowania). */
    val clusterStretch = MutableStateFlow(1f)
    /** Powiększenie przycisków i napisów na mapie pełnoekranowej (licznik). */
    val clusterUiScale = MutableStateFlow(1.5f)
    /** Widok licznika na mapie pełnoekranowej: auto, nav (mapa 3D), adas (asystent), classic (własny układ). */
    val clusterView = MutableStateFlow("auto")
    /** Licznik: mapa 60 klatek/s (domyślnie 30 – lżej dla radia). */
    val clusterSmooth = MutableStateFlow(false)
    /** Rozdzielczość mapy na liczniku w % (100 = 1920 × 720, budynki wg mapy; mniej = mniejszy obraz i proste bryły). */
    val clusterRes = MutableStateFlow(50)
    /** Ikona auta na mapie: typ nadwozia i kolor lakieru. */
    val carBody = MutableStateFlow("minivan")
    val carPaint = MutableStateFlow(0xFFC3C8CF.toInt())
    val speedLimits = MutableStateFlow(true)
    val speedTolerance = MutableStateFlow(5)
    val speedBeep = MutableStateFlow(false)
    /** Własny ekran rozmowy (imię i zdjęcie z książki, odbierz / odrzuć / wycisz). */
    val callScreen = MutableStateFlow(true)
    /** Ostrzeżenia: fotoradary, odcinkowy pomiar prędkości; dźwięk ostrzeżenia. */
    // za granicą: przypomnienie przed granicą, głos, strefy ekologiczne, winiety (kraj → ważna do)
    val abroadOn = MutableStateFlow(true)
    val abroadVoice = MutableStateFlow(true)
    val abroadZones = MutableStateFlow(true)
    /** Zielona plakietka (Umweltplakette) na szybie. */
    val greenSticker = MutableStateFlow(false)
    val vignettes = MutableStateFlow<Map<String, Long>>(emptyMap())
    /** Kraje i strefy, o których nie przypominać. */
    val abroadMuted = MutableStateFlow<Set<String>>(emptySet())
    val cameraAlerts = MutableStateFlow(true)
    val sectionAlerts = MutableStateFlow(true)
    val cameraSound = MutableStateFlow(true)
    /** Podpowiedzi celu z dziennika tras (rano praca, wieczorem dom). */
    val destSuggest = MutableStateFlow(true)
    /** Opony: "" – nie wiadomo, "summer", "winter", "all"; kiedy zmienione; przypomnienie odłożone do. */
    val tireType = MutableStateFlow("")
    val tireChanged = MutableStateFlow(0L)
    val tireSnooze = MutableStateFlow(0L)

    /** Surowy dostęp dla repozytoriów (trasy, serwis) i kopii zapasowej. */
    val store: SharedPreferences? get() = sp

    fun init(context: Context) {
        if (sp != null) return
        val p = context.applicationContext.getSharedPreferences("car_launcher", Context.MODE_PRIVATE)
        sp = p
        accent.value = p.getInt("accent", DEFAULT_ACCENT)
        obdMac.value = p.getString("obd_mac", null)
        obdOil.value = p.getString("obd_oil", null)
        carInfoRefresh.value = p.getInt("car_info_refresh", 15)
        carInfoApp.value = p.getString("car_info_app", null)
        carInfoHidden.value = p.getBoolean("car_info_hidden", true)
        wallpaper.value = p.getInt("wallpaper", 0)
        autoNight.value = p.getBoolean("auto_night", true)
        nightNow.value = p.getBoolean("night_now", false)
        bootAnim.value = p.getBoolean("boot_anim", true)
        autoUpdate.value = p.getBoolean("auto_update", true)
        updateWifiOnly.value = p.getBoolean("update_wifi_only", true)
        updateBeta.value = p.getBoolean("update_beta", BuildConfig.BETA)
        reverseCam.value = p.getBoolean("reverse_cam", true)
        gearHint.value = p.getBoolean("gear_hint", true)
        adasEnabled.value = p.getBoolean("adas_enabled", true)
        adasMode.value = p.getString("adas_mode", "auto") ?: "auto"
        adasStopMin.value = p.getInt("adas_stop_min", 5)
        adasAlerts.value = p.getBoolean("adas_alerts", true)
        gearUpRpm.value = p.getInt("gear_up_rpm", 2500)
        gearDownRpm.value = p.getInt("gear_down_rpm", 1800)
        gearHist.value = p.getString("gear_hist", null)
        mapsInBackground.value = p.getBoolean("maps_bg", true)
        tomtomKey.value = p.getString("tomtom_key", "") ?: ""
        trafficMap.value = p.getBoolean("traffic_map", true)
        trafficEta.value = p.getBoolean("traffic_eta", true)
        smartReroute.value = p.getBoolean("smart_reroute", true)
        minFuelRange.value = p.getInt("min_fuel_range", 100)
        trafficVoice.value = p.getBoolean("traffic_voice", true)
        liveInterval.value = p.getInt("live_iv", 10)
        fbUrl.value = p.getString("fb_url", "") ?: ""
        homeTiles.value = p.getString("home_tiles", "speed,coolant,boost") ?: "speed,coolant,boost"
        homeSplit.value = p.getFloat("home_split", 0.6f)
        uiTheme.value = p.getString("ui_theme", null) ?: if (p.getBoolean("ui2", false)) "minimal" else "classic"
        ui2.value = uiTheme.value == "minimal"
        homeSwap.value = p.getBoolean("home_swap", false)
        homeShowMap.value = p.getBoolean("home_map", true)
        homeShowMedia.value = p.getBoolean("home_media", true)
        autoResumeMusic.value = p.getBoolean("auto_music", true)
        suggestHome.value = p.getBoolean("suggest_home", true)
        homeFrom.value = p.getInt("home_from", 14)
        homeTo.value = p.getInt("home_to", 19)
        homeWeekdaysOnly.value = p.getBoolean("home_weekdays", true)
        radioApp.value = p.getString("radio_app", "") ?: ""
        btApp.value = p.getString("bt_app", "") ?: ""
        animations.value = p.getBoolean("animations", true)
        winter.value = p.getString("winter", "auto") ?: "auto"
        iceWarn.value = p.getBoolean("ice_warn", true)
        weatherFx.value = p.getBoolean("weather_fx", true)
        newYearShown.value = p.getInt("new_year_shown", 0)
        fireworksSound.value = p.getBoolean("fireworks_sound", true)
        glassUi.value = p.getBoolean("glass_ui", false)
        glassAnim.value = p.getBoolean("glass_anim", true)
        glassFrost.value = p.getBoolean("glass_frost", false)
        lookSync.value = p.getBoolean("look_sync", true)
        blockStatusBar.value = p.getBoolean("block_status_bar", true)
        themeMode.value = p.getString("theme_mode", "lights") ?: "lights"
        lightVariant.value = p.getString("light_variant", "perla") ?: "perla"
        briDay.value = p.getInt("bri_day", -1)
        briNight.value = p.getInt("bri_night", 35)
        mapEngine.value = p.getString("map_engine", "vector") ?: "vector"
        map3d.value = p.getBoolean("map_3d", true)
        mapHouseNumbers.value = p.getBoolean("map_housenum", true)
        mapTheme.value = p.getString("map_theme", "std") ?: "std"
        mapRealBuildings.value = p.getBoolean("map_real_bld", true)
        mapHeadingUp.value = p.getBoolean("map_heading_up", true)
        mapSnap.value = p.getBoolean("map_snap", true)
        mapAdaptive.value = p.getBoolean("map_adaptive", true)
        mapSigns.value = p.getBoolean("map_signs", true)
        turboTimer.value = p.getBoolean("turbo_timer", true)
        alarmsOn.value = p.getBoolean("al_on", true)
        alarmsOff.value = (p.getString("al_off", "") ?: "").split(',').filter { it.isNotBlank() }.toSet()
        alarmVoice.value = p.getBoolean("al_voice", true)
        alarmCoolant.value = p.getInt("al_coolant", 115)
        alarmOil.value = p.getInt("al_oil", 135)
        navEngine.value = p.getString("nav_engine", "caros") ?: "caros"
        navVoice.value = p.getBoolean("nav_voice", true)
        navLanes.value = p.getBoolean("nav_lanes", true)
        shareLive.value = p.getBoolean("share_live", true)
        clusterStretch.value = p.getFloat("cluster_stretch", 1f)
        clusterUiScale.value = p.getFloat("cluster_ui", 1.5f)
        // widoki: automatycznie, klasyczny, asystent (dawna „mapa 3D” → automatycznie)
        clusterView.value = when (val v = p.getString("cluster_view", "auto")) { "adas", "classic" -> v; else -> "auto" }
        clusterSmooth.value = p.getBoolean("cluster_smooth", false)
        clusterRes.value = p.getInt("cluster_res", if (p.getString("cluster_quality", null) == "high") 100 else 50)
        carBody.value = p.getString("car_body", "minivan") ?: "minivan"
        carPaint.value = p.getInt("car_paint", 0xFFC3C8CF.toInt())
        speedLimits.value = p.getBoolean("speed_limits", true)
        speedTolerance.value = p.getInt("speed_tol", 5)
        speedBeep.value = p.getBoolean("speed_beep", false)
        callScreen.value = p.getBoolean("call_screen", true)
        cameraAlerts.value = p.getBoolean("camera_alerts", true)
        abroadOn.value = p.getBoolean("ab_on", true)
        abroadVoice.value = p.getBoolean("ab_voice", true)
        abroadZones.value = p.getBoolean("ab_zones", true)
        greenSticker.value = p.getBoolean("ab_green", false)
        vignettes.value = vignettesFrom(p.getString("ab_vig", null))
        abroadMuted.value = (p.getString("ab_mute", "") ?: "").split('\n').filter { it.isNotBlank() }.toSet()
        sectionAlerts.value = p.getBoolean("section_alerts", true)
        cameraSound.value = p.getBoolean("camera_sound", true)
        destSuggest.value = p.getBoolean("dest_suggest", true)
        tireType.value = p.getString("tire_type", "") ?: ""
        tireChanged.value = p.getLong("tire_changed", 0L)
        tireSnooze.value = p.getLong("tire_snooze", 0L)
        profile.value = Profile(
            name = p.getString("p_name", "") ?: "",
            brand = p.getString("p_brand", "") ?: "",
            model = p.getString("p_model", "") ?: "",
            engine = p.getString("p_engine", "") ?: "",
            year = p.getString("p_year", "") ?: "",
            fuel = p.getString("p_fuel", "Diesel") ?: "Diesel",
            home = p.getString("p_home", "") ?: "",
            work = p.getString("p_work", "") ?: "",
            setupDone = p.getBoolean("p_done", false),
            homeLat = p.getString("p_home_lat", null)?.toDoubleOrNull(),
            homeLon = p.getString("p_home_lon", null)?.toDoubleOrNull(),
            workLat = p.getString("p_work_lat", null)?.toDoubleOrNull(),
            workLon = p.getString("p_work_lon", null)?.toDoubleOrNull(),
        )
    }

    private fun edit(block: SharedPreferences.Editor.() -> Unit) {
        sp?.edit()?.apply { block(); apply() }
    }

    fun setAccent(color: Int) { accent.value = color; edit { putInt("accent", color) } }
    fun setObdMac(mac: String?) { obdMac.value = mac; edit { putString("obd_mac", mac) } }
    fun setObdOil(src: String?) { obdOil.value = src; edit { putString("obd_oil", src) } }
    fun setCarInfoRefresh(v: Int) { carInfoRefresh.value = v; edit { putInt("car_info_refresh", v) } }
    fun setCarInfoApp(v: String?) { carInfoApp.value = v; edit { putString("car_info_app", v) } }
    fun setCarInfoHidden(v: Boolean) { carInfoHidden.value = v; edit { putBoolean("car_info_hidden", v) } }
    fun setWallpaper(i: Int) { wallpaper.value = i; edit { putInt("wallpaper", i) } }
    fun setAutoNight(v: Boolean) { autoNight.value = v; edit { putBoolean("auto_night", v) } }
    fun setNightNow(v: Boolean) { nightNow.value = v; edit { putBoolean("night_now", v) } }
    fun setBootAnim(v: Boolean) { bootAnim.value = v; edit { putBoolean("boot_anim", v) } }
    fun setAutoUpdate(v: Boolean) { autoUpdate.value = v; edit { putBoolean("auto_update", v) } }
    fun setUpdateWifiOnly(v: Boolean) { updateWifiOnly.value = v; edit { putBoolean("update_wifi_only", v) } }
    fun setUpdateBeta(v: Boolean) { updateBeta.value = v; edit { putBoolean("update_beta", v) } }
    fun setReverseCam(v: Boolean) { reverseCam.value = v; edit { putBoolean("reverse_cam", v) } }
    fun setGearHint(v: Boolean) { gearHint.value = v; edit { putBoolean("gear_hint", v) } }
    fun setAdasEnabled(v: Boolean) { adasEnabled.value = v; edit { putBoolean("adas_enabled", v) } }
    fun setAdasMode(v: String) { adasMode.value = v; edit { putString("adas_mode", v) } }
    fun setAdasStopMin(v: Int) { adasStopMin.value = v; edit { putInt("adas_stop_min", v) } }
    fun setAdasAlerts(v: Boolean) { adasAlerts.value = v; edit { putBoolean("adas_alerts", v) } }
    fun setGearUpRpm(v: Int) { gearUpRpm.value = v; edit { putInt("gear_up_rpm", v) } }
    fun setGearDownRpm(v: Int) { gearDownRpm.value = v; edit { putInt("gear_down_rpm", v) } }
    fun setGearHist(v: String?) { gearHist.value = v; edit { putString("gear_hist", v) } }
    fun setHomeTiles(v: String) { homeTiles.value = v; edit { putString("home_tiles", v) } }
    fun setHomeSplit(v: Float) { val c = v.coerceIn(0.35f, 0.8f); homeSplit.value = c; edit { putFloat("home_split", c) } }
    fun setUiTheme(t: String) { uiTheme.value = t; ui2.value = t == "minimal"; edit { putString("ui_theme", t) } }
    fun setHomeSwap(v: Boolean) { homeSwap.value = v; edit { putBoolean("home_swap", v) } }
    fun setHomeShowMap(v: Boolean) { homeShowMap.value = v; edit { putBoolean("home_map", v) } }
    fun setHomeShowMedia(v: Boolean) { homeShowMedia.value = v; edit { putBoolean("home_media", v) } }
    fun resetHomeLayout() {
        setHomeSplit(0.6f); setHomeSwap(false); setHomeShowMap(true); setHomeShowMedia(true); setHomeTiles("speed,coolant,boost")
    }
    fun setAutoResumeMusic(v: Boolean) { autoResumeMusic.value = v; edit { putBoolean("auto_music", v) } }
    fun setSuggestHome(v: Boolean) { suggestHome.value = v; edit { putBoolean("suggest_home", v) } }
    fun setHomeFrom(v: Int) { homeFrom.value = v.coerceIn(0, 23); edit { putInt("home_from", homeFrom.value) } }
    fun setHomeTo(v: Int) { homeTo.value = v.coerceIn(1, 24); edit { putInt("home_to", homeTo.value) } }
    fun setRadioApp(v: String) { radioApp.value = v; edit { putString("radio_app", v) } }
    fun setBtApp(v: String) { btApp.value = v; edit { putString("bt_app", v) } }
    fun setHomeWeekdaysOnly(v: Boolean) { homeWeekdaysOnly.value = v; edit { putBoolean("home_weekdays", v) } }
    fun setTomtomKey(v: String) { tomtomKey.value = v.trim(); edit { putString("tomtom_key", v.trim()) } }
    fun setTrafficMap(v: Boolean) { trafficMap.value = v; edit { putBoolean("traffic_map", v) } }
    fun setTrafficEta(v: Boolean) { trafficEta.value = v; edit { putBoolean("traffic_eta", v) } }
    fun setSmartReroute(v: Boolean) { smartReroute.value = v; edit { putBoolean("smart_reroute", v) } }
    fun setMinFuelRange(v: Int) { val x = v.coerceIn(20, 300); minFuelRange.value = x; edit { putInt("min_fuel_range", x) } }
    fun setTrafficVoice(v: Boolean) { trafficVoice.value = v; edit { putBoolean("traffic_voice", v) } }
    fun setLiveInterval(v: Int) { liveInterval.value = v; edit { putInt("live_iv", v) } }
    fun setFbUrl(v: String) { fbUrl.value = v; edit { putString("fb_url", v) } }
    fun setCarBody(v: String) { carBody.value = v; edit { putString("car_body", v) }; ConnectRepository.publishStatusSoon() }
    fun setCarPaint(v: Int) { carPaint.value = v; edit { putInt("car_paint", v) }; ConnectRepository.publishStatusSoon() }
    fun setMapEngine(v: String) { mapEngine.value = v; edit { putString("map_engine", v) } }
    fun setMap3d(v: Boolean) { map3d.value = v; edit { putBoolean("map_3d", v) } }
    fun setMapHouseNumbers(v: Boolean) { mapHouseNumbers.value = v; edit { putBoolean("map_housenum", v) } }
    fun setMapTheme(v: String) { mapTheme.value = v; edit { putString("map_theme", v) } }
    fun setMapRealBuildings(v: Boolean) { mapRealBuildings.value = v; edit { putBoolean("map_real_bld", v) } }
    fun setNavEngine(v: String) { navEngine.value = v; edit { putString("nav_engine", v) } }
    fun setClusterStretch(v: Float) {
        val r = (Math.round(v.coerceIn(1f, 2.2f) * 100) / 100f)
        clusterStretch.value = r
        edit { putFloat("cluster_stretch", r) }
    }
    fun setClusterView(v: String) { clusterView.value = v; edit { putString("cluster_view", v) } }
    fun setClusterSmooth(v: Boolean) { clusterSmooth.value = v; edit { putBoolean("cluster_smooth", v) } }
    fun setClusterRes(v: Int) { clusterRes.value = v; edit { putInt("cluster_res", v) } }
    fun setClusterUiScale(v: Float) {
        val r = Math.round(v.coerceIn(1f, 2.5f) * 10) / 10f
        clusterUiScale.value = r
        edit { putFloat("cluster_ui", r) }
    }
    fun setShareLive(v: Boolean) { shareLive.value = v; edit { putBoolean("share_live", v) } }
    fun setNavVoice(v: Boolean) { navVoice.value = v; edit { putBoolean("nav_voice", v) } }
    fun setNavLanes(v: Boolean) { navLanes.value = v; edit { putBoolean("nav_lanes", v) } }
    fun setMapSigns(v: Boolean) { mapSigns.value = v; edit { putBoolean("map_signs", v) } }
    fun setAlarmsOn(v: Boolean) { alarmsOn.value = v; edit { putBoolean("al_on", v) } }
    fun setAlarmKind(id: String, on: Boolean) {
        alarmsOff.value = if (on) alarmsOff.value - id else alarmsOff.value + id
        edit { putString("al_off", alarmsOff.value.joinToString(",")) }
    }
    fun setAlarmVoice(v: Boolean) { alarmVoice.value = v; edit { putBoolean("al_voice", v) } }
    fun setAlarmCoolant(v: Int) { alarmCoolant.value = v.coerceIn(105, 125); edit { putInt("al_coolant", alarmCoolant.value) } }
    fun setAlarmOil(v: Int) { alarmOil.value = v.coerceIn(120, 155); edit { putInt("al_oil", alarmOil.value) } }
    fun setTurboTimer(v: Boolean) { turboTimer.value = v; edit { putBoolean("turbo_timer", v) } }
    fun setMapSnap(v: Boolean) { mapSnap.value = v; edit { putBoolean("map_snap", v) } }
    fun setMapAdaptive(v: Boolean) { mapAdaptive.value = v; edit { putBoolean("map_adaptive", v) } }
    fun setMapHeadingUp(v: Boolean) { mapHeadingUp.value = v; edit { putBoolean("map_heading_up", v) } }
    fun setThemeMode(v: String) { themeMode.value = v; edit { putString("theme_mode", v) } }
    fun setBriDay(v: Int) { briDay.value = v; edit { putInt("bri_day", v) } }
    fun setBriNight(v: Int) { briNight.value = v.coerceIn(5, 100); edit { putInt("bri_night", briNight.value) } }
    fun setLightVariant(v: String) { lightVariant.value = v; edit { putString("light_variant", v) } }
    fun setBlockStatusBar(v: Boolean) { blockStatusBar.value = v; edit { putBoolean("block_status_bar", v) } }
    fun setAnimations(v: Boolean) { animations.value = v; edit { putBoolean("animations", v) } }
    fun setWinter(v: String) { winter.value = v; edit { putString("winter", v) } }
    fun setIceWarn(v: Boolean) { iceWarn.value = v; edit { putBoolean("ice_warn", v) } }
    fun setWeatherFx(v: Boolean) { weatherFx.value = v; edit { putBoolean("weather_fx", v) } }
    fun setNewYearShown(v: Int) { newYearShown.value = v; edit { putInt("new_year_shown", v) } }
    fun setFireworksSound(v: Boolean) { fireworksSound.value = v; edit { putBoolean("fireworks_sound", v) } }
    fun setGlassUi(v: Boolean) { glassUi.value = v; edit { putBoolean("glass_ui", v) } }
    fun setGlassAnim(v: Boolean) { glassAnim.value = v; edit { putBoolean("glass_anim", v) } }
    fun setGlassFrost(v: Boolean) { glassFrost.value = v; edit { putBoolean("glass_frost", v) } }
    fun setLookSync(v: Boolean) { lookSync.value = v; edit { putBoolean("look_sync", v) } }
    fun setSpeedLimits(v: Boolean) { speedLimits.value = v; edit { putBoolean("speed_limits", v) } }
    fun setSpeedTolerance(v: Int) { speedTolerance.value = v.coerceIn(0, 20); edit { putInt("speed_tol", speedTolerance.value) } }
    fun setSpeedBeep(v: Boolean) { speedBeep.value = v; edit { putBoolean("speed_beep", v) } }
    fun setCallScreen(v: Boolean) { callScreen.value = v; edit { putBoolean("call_screen", v) } }
    fun setAbroadOn(v: Boolean) { abroadOn.value = v; edit { putBoolean("ab_on", v) } }
    fun setAbroadVoice(v: Boolean) { abroadVoice.value = v; edit { putBoolean("ab_voice", v) } }
    fun setAbroadZones(v: Boolean) { abroadZones.value = v; edit { putBoolean("ab_zones", v) } }
    fun setGreenSticker(v: Boolean) { greenSticker.value = v; edit { putBoolean("ab_green", v) }; ConnectRepository.publishStatusSoon() }
    fun setAbroadMuted(id: String, v: Boolean) {
        abroadMuted.value = if (v) abroadMuted.value + id else abroadMuted.value - id
        edit { putString("ab_mute", abroadMuted.value.joinToString("\n")) }
    }
    private fun vignettesFrom(t: String?): Map<String, Long> = try {
        val o = org.json.JSONObject(t ?: "{}")
        o.keys().asSequence().associateWith { o.getLong(it) }
    } catch (_: Exception) { emptyMap() }
    /** Winieta ważna do [until] (null – nie mam). */
    fun setVignette(iso: String, until: Long?) {
        vignettes.value = if (until == null) vignettes.value - iso else vignettes.value + (iso to until)
        edit { putString("ab_vig", org.json.JSONObject(vignettes.value as Map<*, *>).toString()) }
        ConnectRepository.publishStatusSoon()
    }
    fun setCameraAlerts(v: Boolean) { cameraAlerts.value = v; edit { putBoolean("camera_alerts", v) } }
    fun setSectionAlerts(v: Boolean) { sectionAlerts.value = v; edit { putBoolean("section_alerts", v) } }
    fun setCameraSound(v: Boolean) { cameraSound.value = v; edit { putBoolean("camera_sound", v) } }
    fun setDestSuggest(v: Boolean) { destSuggest.value = v; edit { putBoolean("dest_suggest", v) } }
    fun setTires(type: String, changedAt: Long = System.currentTimeMillis()) {
        tireType.value = type; tireChanged.value = changedAt; tireSnooze.value = 0L
        edit { putString("tire_type", type); putLong("tire_changed", changedAt); putLong("tire_snooze", 0L) }
    }
    fun setTireSnooze(until: Long) { tireSnooze.value = until; edit { putLong("tire_snooze", until) } }
    fun setMapsInBackground(v: Boolean) { mapsInBackground.value = v; edit { putBoolean("maps_bg", v) } }

    fun setProfile(np: Profile) {
        val old = profile.value
        // adres zmieniony ręcznie w radiu → stare współrzędne już nie pasują
        var p = np
        if (p.home != old.home && p.homeLat == old.homeLat) p = p.copy(homeLat = null, homeLon = null)
        if (p.work != old.work && p.workLat == old.workLat) p = p.copy(workLat = null, workLon = null)
        profile.value = p
        edit {
            putString("p_name", p.name)
            putString("p_brand", p.brand)
            putString("p_model", p.model)
            putString("p_engine", p.engine)
            putString("p_year", p.year)
            putString("p_fuel", p.fuel)
            putString("p_home", p.home)
            putString("p_work", p.work)
            putBoolean("p_done", p.setupDone)
            putString("p_home_lat", p.homeLat?.toString())
            putString("p_home_lon", p.homeLon?.toString())
            putString("p_work_lat", p.workLat?.toString())
            putString("p_work_lon", p.workLon?.toString())
        }
        if (old.home != p.home || old.work != p.work || old.homeLat != p.homeLat || old.workLat != p.workLat) {
            ConnectRepository.publishStatusSoon()
        }
    }

    /** Dom albo praca (np. z CAR OS Connect): adres + opcjonalnie współrzędne. Pusty adres = usuń. */
    fun setPlace(work: Boolean, address: String, lat: Double?, lon: Double?) {
        val a = address.trim()
        val ok = a.isNotBlank() && lat != null && lon != null
        val p = profile.value
        setProfile(
            if (work) p.copy(work = a, workLat = if (ok) lat else null, workLon = if (ok) lon else null)
            else p.copy(home = a, homeLat = if (ok) lat else null, homeLon = if (ok) lon else null),
        )
    }

    fun resetLook() {
        setAccent(DEFAULT_ACCENT); setWallpaper(0); setAutoNight(true); setNightNow(false); setBootAnim(true); setAnimations(true)
    }
}
