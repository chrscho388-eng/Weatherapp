package at.chrscho.wetter

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/** Ab dieser Entfernung in Metern gilt der Standort als neuer Ort. */
private const val MOVED_M = 3_000f

data class UiState(
    val places: List<Place>,
    val selected: Place,
    val weather: Weather?,
    val settings: Settings,
    val loading: Boolean = false,
    val error: String? = null,
    val results: List<Place> = emptyList(),
    val searchInfo: String? = null,
    val widgetPlaces: List<Place> = emptyList(),
    val update: UpdateState = UpdateState(),
)

/** version = gefundene neuere Version, info = Meldung unter dem Button. */
data class UpdateState(val version: String? = null, val busy: Boolean = false, val info: String? = null)

class WeatherViewModel(app: Application) : AndroidViewModel(app) {
    private val c: Context get() = getApplication()
    private val _state = MutableStateFlow(
        Store.selected(app).let { UiState(Store.places(app), it, Store.cached(app, it.id), Store.settings(app)) }
    )
    val state: StateFlow<UiState> = _state
    private var loadJob: Job? = null
    private var searchJob: Job? = null
    private var locateJob: Job? = null

    init { RefreshWorker.schedule(app) }

    /** Beim Öffnen der App: Standort nachziehen und veraltete Daten laden. */
    fun onResume() {
        // Das Suchfenster des Widgets kann inzwischen Orte ergänzt haben.
        _state.update { it.copy(places = Store.places(c), widgetPlaces = Store.widgetPlaces(c)) }
        // Nach der Standortfreigabe kommt onResume, während die Suche schon läuft: nicht abbrechen.
        if (locateJob?.isActive == true) return
        if (_state.value.selected.id == GPS_ID && hasLocationPermission()) locate()
        else refreshIfStale()
    }

    fun select(id: String) {
        val p = Store.places(c).firstOrNull { it.id == id } ?: return
        loadJob?.cancel()
        Store.select(c, id)
        _state.update {
            it.copy(places = Store.places(c), selected = p, weather = Store.cached(c, id), loading = false, error = null)
        }
        refreshIfStale()
    }

    /** Lädt nur veraltete Daten neu. note bleibt als Hinweis stehen, wenn kein Fehler dazukommt. */
    private fun refreshIfStale(note: String? = null) {
        val stale = _state.value.weather?.isStale() != false
        if (stale && !Store.limitPause(c)) return refresh(note)
        _state.update { it.copy(loading = false, error = if (stale) LIMIT_TEXT else note) }
        WeatherWidget.updateAll(c)
    }

    fun refresh(note: String? = null) {
        loadJob?.cancel()
        val p = _state.value.selected
        loadJob = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val r = withContext(Dispatchers.IO) { runCatching { Store.fetch(c, p) } }
            _state.update {
                if (it.selected.id != p.id) it
                else it.copy(
                    loading = false, weather = r.getOrNull() ?: it.weather,
                    error = r.exceptionOrNull()?.let(::errorText) ?: note,
                )
            }
            WeatherWidget.updateAll(c)
        }
    }

    fun search(q: String) {
        searchJob?.cancel()
        if (q.trim().length < 2) {
            _state.update { it.copy(results = emptyList(), searchInfo = null) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(350)
            val r = withContext(Dispatchers.IO) { runCatching { Store.search(q.trim()) } }
            val list = r.getOrNull().orEmpty()
            _state.update {
                it.copy(
                    results = list,
                    searchInfo = when {
                        r.isFailure -> errorText(r.exceptionOrNull()!!)
                        list.isEmpty() -> "Kein Ort gefunden."
                        else -> null
                    },
                )
            }
        }
    }

    fun add(p: Place) {
        val all = Store.places(c)
        if (all.none { it.id == p.id }) Store.savePlaces(c, all + p)
        search("")
        select(p.id)
    }

    fun remove(p: Place) {
        val rest = Store.places(c).filter { it.id != p.id }
        if (rest.isEmpty()) return
        val widget = Store.widgetPlaces(c).filter { it.id != p.id }
        Store.savePlaces(c, rest)
        Store.saveWidgetPlaces(c, widget)
        Store.clearCache(c, p.id)
        _state.update { it.copy(widgetPlaces = widget) }
        if (_state.value.selected.id == p.id) select(rest.first().id)
        else _state.update { it.copy(places = rest) }
        WeatherWidget.updateAll(c)
    }

    fun moveUp(p: Place) {
        val l = Store.places(c).toMutableList()
        val i = l.indexOfFirst { it.id == p.id }
        if (i <= 0) return
        l.add(i - 1, l.removeAt(i))
        Store.savePlaces(c, l)
        _state.update { it.copy(places = l) }
    }

    /** Ort in die Widget-Liste aufnehmen; mit widgetId zeigt dieses Widget ihn sofort. */
    fun addToWidget(p: Place, widgetId: Int = 0) {
        Store.addWidgetPlace(c, p)
        if (widgetId != 0) Store.saveWidget(c, widgetId, Store.widget(c, widgetId).copy(placeId = p.id))
        _state.update { it.copy(places = Store.places(c)) }
        search("")
        showWidgetPlaces(Store.widgetPlaces(c))
        RefreshWorker.runNow(c)
    }

    fun removeFromWidget(p: Place) {
        val rest = Store.widgetPlaces(c).filter { it.id != p.id }
        if (rest.isEmpty()) return
        Store.saveWidgetPlaces(c, rest)
        showWidgetPlaces(rest)
    }

    fun moveUpInWidget(p: Place) {
        val l = Store.widgetPlaces(c).toMutableList()
        val i = l.indexOfFirst { it.id == p.id }
        if (i <= 0) return
        l.add(i - 1, l.removeAt(i))
        Store.saveWidgetPlaces(c, l)
        showWidgetPlaces(l)
    }

    private fun showWidgetPlaces(l: List<Place>) {
        _state.update { it.copy(widgetPlaces = l) }
        WeatherWidget.updateAll(c)
    }

    fun save(s: Settings) {
        Store.saveSettings(c, s)
        _state.update { it.copy(settings = s) }
        RefreshWorker.schedule(c)
        WeatherWidget.updateAll(c)
    }

    private fun hasLocationPermission() =
        ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun locationDenied() = _state.update { it.copy(searchInfo = "Ohne Standortfreigabe geht nur die Ortssuche.") }

    fun locate() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.update { it.copy(loading = true, searchInfo = null) }
            val loc = currentLocation()
            if (loc == null) {
                val msg = "Standort nicht gefunden. Ist die Ortung eingeschaltet?"
                _state.update { it.copy(searchInfo = msg) }
                refreshIfStale(msg)
                return@launch
            }
            val name = withContext(Dispatchers.IO) {
                runCatching {
                    @Suppress("DEPRECATION")
                    Geocoder(c, Locale.GERMAN).getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull()?.locality
                }.getOrNull()
            }
            val all = Store.places(c)
            val old = all.firstOrNull { it.id == GPS_ID }
            val moved = old == null || distance(old, loc) > MOVED_M
            val label = name ?: old?.name?.takeUnless { moved } ?: "Mein Standort"
            val p = Place(GPS_ID, label, "Aktueller Standort", loc.latitude, loc.longitude)
            val list = if (old != null) all.map { if (it.id == GPS_ID) p else it } else listOf(p) + all
            // Werte vom alten Standort nicht unter dem neuen Ortsnamen zeigen.
            if (moved) Store.savePlacesAndClear(c, list, GPS_ID) else Store.savePlaces(c, list)
            Store.select(c, GPS_ID)
            _state.update { it.copy(places = Store.places(c), selected = p, weather = Store.cached(c, GPS_ID)) }
            refreshIfStale()
        }
        locateJob = loadJob
    }

    fun checkUpdate() {
        if (_state.value.update.busy) return
        viewModelScope.launch {
            setUpdate(UpdateState(busy = true, info = "Suche nach Updates …"))
            val r = withContext(Dispatchers.IO) { runCatching { Updater.check(c) } }
            setUpdate(
                r.fold(
                    { v -> if (v == null) UpdateState(info = "Die App ist aktuell.") else UpdateState(v, info = "Version $v ist verfügbar.") },
                    { UpdateState(info = Updater.errorText(it)) },
                )
            )
        }
    }

    fun installUpdate() {
        val u = _state.value.update
        val v = u.version ?: return
        if (u.busy) return
        viewModelScope.launch {
            setUpdate(UpdateState(v, busy = true, info = "Version $v wird geladen …"))
            val r = withContext(Dispatchers.IO) { runCatching { Updater.download(c, v) } }
                .mapCatching { Updater.install(c, it) }
            val info = r.exceptionOrNull()?.let(Updater::errorText) ?: "Bitte die Installation bestätigen."
            setUpdate(UpdateState(v, info = info))
        }
    }

    private fun setUpdate(u: UpdateState) = _state.update { it.copy(update = u) }

    private fun distance(p: Place, l: Location): Float =
        FloatArray(1).also { Location.distanceBetween(p.lat, p.lon, l.latitude, l.longitude, it) }[0]

    @SuppressLint("MissingPermission")
    private suspend fun currentLocation(): Location? {
        if (!hasLocationPermission()) return null
        val lm = c.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val provider = listOf("fused", LocationManager.NETWORK_PROVIDER)
            .firstOrNull { p -> runCatching { lm.isProviderEnabled(p) }.getOrDefault(false) }
        val fresh = if (provider == null) null else withTimeoutOrNull(12_000) {
            suspendCancellableCoroutine<Location?> { cont ->
                val signal = CancellationSignal()
                cont.invokeOnCancellation { signal.cancel() }
                runCatching {
                    LocationManagerCompat.getCurrentLocation(lm, provider, signal, ContextCompat.getMainExecutor(c)) { l: Location? ->
                        if (cont.isActive) cont.resume(l)
                    }
                }.onFailure { if (cont.isActive) cont.resume(null) }
            }
        }
        return fresh ?: lm.getProviders(true)
            .mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
            .maxByOrNull { it.time }
    }
}
