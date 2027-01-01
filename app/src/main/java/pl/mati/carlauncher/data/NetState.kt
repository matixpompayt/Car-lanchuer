package pl.mati.carlauncher.data

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Skąd radio ma internet: hotspot telefonu, Wi-Fi, karta SIM albo znikąd. Hotspot włącza sam CAR OS Connect po połączeniu
 * Bluetooth; radio łączy się z zapamiętaną siecią samo, a CAR OS przyspiesza to, prosząc o szukanie sieci
 * (Android sam szuka coraz rzadziej).
 */
object NetState {
    enum class Kind { HOTSPOT, WIFI, SIM, NONE }

    /** [ok] – internet potwierdzony przez system, [ssid] – nazwa sieci (gdy radio ją zdradza). */
    data class State(val kind: Kind = Kind.NONE, val ok: Boolean = false, val ssid: String? = null)

    val state = MutableStateFlow(State())
    /** Brak internetu dłużej niż chwilę (nie miga przy starcie i zmianie sieci). */
    val offline = MutableStateFlow(false)
    /** Karta „Wi-Fi w radiu jest wyłączone” – raz na uruchomienie. */
    val askWifi = MutableStateFlow(false)

    private var app: Context? = null
    private var asked = false
    private var noneSince = 0L
    private val kick = MutableStateFlow(0)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Przerwy (s) między szukaniami sieci; aplikacja na ekranie może prosić 4 razy na 2 min. */
    private val GAPS = longArrayOf(4, 8, 12, 20, 34)

    @OptIn(ExperimentalCoroutinesApi::class)
    fun start(ctx: Context) {
        if (app != null) return
        val c = ctx.applicationContext
        app = c
        SystemControls.wifiOn.value = wifiEnabled(c)
        try {
            c.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(x: Context?, i: Intent?) {
                    if (i?.action == WifiManager.WIFI_STATE_CHANGED_ACTION) {
                        SystemControls.wifiOn.value = wifiEnabled(c)
                        if (SystemControls.wifiOn.value) askWifi.value = false
                    }
                    // telefon właśnie się połączył, za chwilę włączy hotspot
                    kick.value++
                }
            }, IntentFilter().apply {
                addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction("com.ts.bt.CONNECT_STATE_CHANGE")
            })
        } catch (_: Exception) {
        }
        scope.launch {
            combine(state.map { it.kind == Kind.NONE }.distinctUntilChanged(), kick) { none, _ -> none }.collectLatest { none ->
                if (!none) { noneSince = 0L; offline.value = false; askWifi.value = false; return@collectLatest }
                if (noneSince == 0L) noneSince = SystemClock.elapsedRealtime()
                var k = 0
                while (true) {
                    delay(GAPS[minOf(k++, GAPS.size - 1)] * 1000)
                    if (SystemClock.elapsedRealtime() - noneSince >= 20_000) offline.value = true
                    if (SystemControls.wifiOn.value) scan(c)
                    else if (offline.value && !asked && ConnectRepository.paired.value) { asked = true; askWifi.value = true }
                }
            }
        }
    }

    private fun wifiEnabled(c: Context) = try { c.getSystemService(WifiManager::class.java)?.isWifiEnabled == true } catch (_: Exception) { false }

    @Suppress("DEPRECATION")
    private fun scan(c: Context) {
        try { c.getSystemService(WifiManager::class.java)?.startScan() } catch (_: Exception) {}
    }

    /** Woła [Diag] przy każdej zmianie sieci. */
    fun update(caps: NetworkCapabilities?) {
        val kind = when {
            caps == null -> Kind.NONE
            // telefon ogłasza hotspot jako sieć z limitem danych
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) Kind.WIFI else Kind.HOTSPOT
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Kind.SIM
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> Kind.WIFI
            else -> Kind.NONE
        }
        val s = State(kind, caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true, if (kind == Kind.HOTSPOT || kind == Kind.WIFI) ssid() else null)
        if (state.value != s) state.value = s
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    private fun ssid(): String? = try {
        app?.getSystemService(WifiManager::class.java)?.connectionInfo?.ssid?.trim('"')?.takeIf { it.isNotBlank() && !it.startsWith("<") }
    } catch (_: Exception) {
        null
    }

    /** Opis do centrum sterowania i ustawień. */
    fun text(s: State, wifi: Boolean): String {
        val name = Lang.raw(s.ssid)
        return when {
            s.kind == Kind.HOTSPOT && !s.ok -> if (name == null) "Hotspot, czekam na internet" else "Hotspot $name, czekam na internet"
            s.kind == Kind.HOTSPOT -> if (name == null) "Hotspot telefonu" else "Hotspot $name"
            s.kind == Kind.WIFI && wifi -> if (name == null) "Połączono" else "Połączono z $name"
            !wifi -> "Wyłączone"
            s.kind == Kind.SIM -> "Internet z karty SIM"
            else -> "Szukam sieci…"
        }
    }
}
