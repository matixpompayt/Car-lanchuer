package pl.mati.carlauncher.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import pl.mati.caros.core.Parkings
import pl.mati.carlauncher.ui.Screen
import pl.mati.carlauncher.ui.Toaster
import pl.mati.carlauncher.ui.UiState

/**
 * Parkingi przy celu (OpenStreetMap) – tylko po dotknięciu ikonki P. Po wyborze nawigacja jedzie na parking,
 * a prawdziwy cel zostaje w trasie ([RouteRepository.Route.finalDest]) – telefon prowadzi do niego dalej pieszo.
 */
object ParkNear {
    data class State(
        /** Miejsce, do którego naprawdę jedziemy. */
        val target: RouteRepository.Place,
        val loading: Boolean = true,
        val spots: List<Parkings.Spot> = emptyList(),
        val error: Boolean = false,
        /** Podświetlony na mapie. */
        val selected: String? = null,
        /** Otwarte z mapy na pełnym ekranie – po wyborze wracamy na nią. */
        val fromFull: Boolean = false,
    )

    val state = MutableStateFlow<State?>(null)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    /** Ostatnie wyniki – ponowne otwarcie bez czekania. */
    private val cache = LinkedHashMap<String, Pair<Long, List<Parkings.Spot>>>()

    private fun key(p: RouteRepository.Place) = "%.4f,%.4f".format(java.util.Locale.ROOT, p.lat, p.lon)

    /** Ikonka P: lista i pinezki dla celu planowanej albo trwającej trasy. */
    fun open() {
        val p = RouteRepository.plan.value
        val r = RouteRepository.route.value
        val target = if (p != null) p.finalDest ?: p.dest else if (r != null) r.finalDest ?: r.dest else return
        val full = UiState.mapFull.value
        state.value = State(target, fromFull = full)
        if (full) UiState.mapFull.value = false
        UiState.go(Screen.NAV)
        load()
    }

    fun retry() {
        state.value = state.value?.copy(loading = true, error = false) ?: return
        load()
    }

    private fun load() {
        val t = state.value?.target ?: return
        job?.cancel()
        cache[key(t)]?.let { (at, l) ->
            if (System.currentTimeMillis() - at < 30 * 60_000L) { state.value = state.value?.copy(loading = false, spots = l); return }
        }
        job = scope.launch {
            val l = try { Parkings.near(t.lat, t.lon) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
            if (l != null) {
                cache[key(t)] = System.currentTimeMillis() to l
                while (cache.size > 12) cache.remove(cache.keys.first())
            }
            val s = state.value ?: return@launch
            if (s.target == t) state.value = s.copy(loading = false, spots = l.orEmpty(), error = l == null)
        }
    }

    fun select(id: String) {
        state.value = state.value?.let { it.copy(selected = if (it.selected == id) null else id) }
    }

    fun close() {
        job?.cancel()
        state.value = null
    }

    /** Zamknięcie listy krzyżykiem: z powrotem na pełny ekran, jeśli stamtąd przyszliśmy. */
    fun dismiss() {
        val full = state.value?.fromFull == true
        close()
        if (full && RouteRepository.route.value != null) { UiState.go(Screen.HOME); UiState.mapFull.value = true }
    }

    fun placeOf(s: Parkings.Spot, target: RouteRepository.Place) =
        RouteRepository.Place(s.name.ifBlank { kindName(s) }, "przy: ${target.name}", s.lat, s.lon)

    fun kindName(s: Parkings.Spot) = when (s.kind) {
        Parkings.Kind.UNDERGROUND -> "Parking podziemny"
        Parkings.Kind.GARAGE -> "Parking piętrowy"
        Parkings.Kind.ROOF -> "Parking na dachu"
        Parkings.Kind.STREET -> "Parking przy ulicy"
        Parkings.Kind.SURFACE -> if (s.ride) "Parking P+R" else "Parking"
    }

    /** Prowadź na ten parking (null – jednak prosto do celu). */
    fun go(ctx: Context, s: Parkings.Spot?) {
        val st = state.value ?: return
        val place = s?.let { placeOf(it, st.target) }
        if (RouteRepository.plan.value != null) {
            close()
            RouteRepository.planParking(place)
            return
        }
        state.value = st.copy(loading = true)
        RouteRepository.divertToParking(ctx, place) { ok ->
            if (!ok) {
                state.value = state.value?.copy(loading = false)
                Toaster.show("Nie udało się wyznaczyć trasy – sprawdź internet")
                return@divertToParking
            }
            val full = st.fromFull
            close()
            if (s != null) Toaster.show("Jedziesz na parking, potem ${s.walkM} m pieszo")
            UiState.go(Screen.HOME)
            if (full) UiState.mapFull.value = true
        }
    }
}
