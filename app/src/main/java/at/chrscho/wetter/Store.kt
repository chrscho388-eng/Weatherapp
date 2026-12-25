package at.chrscho.wetter

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.Locale

/** Gezeigter Ort ("" = Ort der App) und Darstellung eines Widgets. followApp = beim Einrichten „Wie in der App“ gewählt. */
data class WidgetConfig(
    val compact: Boolean = false, val placeId: String = "", val hourly: Boolean = false,
    val followApp: Boolean = placeId == "",
) : java.io.Serializable

/** Fehler beim Netzabruf. offline = Gerät ohne Verbindung, limit = zu viele Abrufe, sonst liegt es am Wetterdienst. */
class NetException(
    val offline: Boolean, message: String, cause: Throwable? = null, val limit: Boolean = false,
) : IOException(message, cause)

const val LIMIT_TEXT = "Abruflimit des Wetterdienstes erreicht. Bitte später erneut versuchen."

fun errorText(e: Throwable): String = when {
    e is NetException && e.offline -> "Keine Internetverbindung."
    e is NetException && e.limit -> LIMIT_TEXT
    e is NetException -> "Der Wetterdienst antwortet nicht. Bitte später erneut versuchen."
    else -> "Interner Fehler (${e.javaClass.simpleName})."
}

object Store {
    private val GRAZ = Place("graz", "Graz", "Steiermark, Österreich", 47.0707, 15.4395)

    private fun prefs(c: Context): SharedPreferences =
        c.applicationContext.getSharedPreferences("wetter", Context.MODE_PRIVATE)

    fun places(c: Context): List<Place> {
        val raw = prefs(c).getString("places", null) ?: return listOf(GRAZ)
        val a = JSONArray(raw)
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Place(o.getString("id"), o.getString("name"), o.optString("region"), o.getDouble("lat"), o.getDouble("lon"))
        }.ifEmpty { listOf(GRAZ) }
    }

    fun savePlaces(c: Context, list: List<Place>) {
        val a = JSONArray()
        list.forEach {
            a.put(JSONObject().put("id", it.id).put("name", it.name).put("region", it.region).put("lat", it.lat).put("lon", it.lon))
        }
        prefs(c).edit().putString("places", a.toString()).apply()
    }

    fun selected(c: Context): Place {
        val id = prefs(c).getString("selected", null)
        val all = places(c)
        return all.firstOrNull { it.id == id } ?: all.first()
    }

    fun select(c: Context, id: String) = prefs(c).edit().putString("selected", id).apply()

    fun settings(c: Context) = prefs(c).run {
        Settings(getBoolean("f", false), getInt("wind", 0), getInt("theme", 0), getInt("interval", 60))
    }

    fun saveSettings(c: Context, s: Settings) = prefs(c).edit()
        .putBoolean("f", s.fahrenheit).putInt("wind", s.windUnit).putInt("theme", s.theme)
        .putInt("interval", s.intervalMin).apply()

    fun widget(c: Context, id: Int) = prefs(c).run {
        val place = getString("w${id}_p", "") ?: ""
        WidgetConfig(getBoolean("w${id}_a", false), place, getBoolean("w${id}_h", false), getBoolean("w${id}_f", place == ""))
    }

    fun saveWidget(c: Context, id: Int, w: WidgetConfig) = prefs(c).edit()
        .putBoolean("w${id}_a", w.compact).putString("w${id}_p", w.placeId).putBoolean("w${id}_h", w.hourly)
        .putBoolean("w${id}_f", w.followApp).apply()

    fun deleteWidget(c: Context, id: Int) =
        prefs(c).edit().remove("w${id}_a").remove("w${id}_p").remove("w${id}_h").remove("w${id}_f").apply()

    fun widgetPlace(c: Context, id: Int): Place {
        val pid = widget(c, id).placeId
        if (pid == "") return selected(c)
        val list = widgetPlaces(c)
        return list.firstOrNull { it.id == pid } ?: list.firstOrNull() ?: selected(c)
    }

    /** Ort nach dem nächsten Tippen auf den Ortsnamen oder null. */
    fun nextWidgetPlace(c: Context, id: Int): Place? {
        val app = if (widget(c, id).followApp) selected(c) else null
        return nextPlace(widgetCycle(widgetPlaces(c), app), widgetPlace(c, id).id)
    }

    /** Wechselt das Widget zum nächsten Ort. Steht der nicht in der Liste, ist es der Ort der App. */
    fun showNext(c: Context, id: Int): Place? = nextWidgetPlace(c, id)?.also { next ->
        val listed = widgetPlaces(c).any { it.id == next.id }
        saveWidget(c, id, widget(c, id).copy(placeId = if (listed) next.id else ""))
    }

    /** Orte, zwischen denen die Widgets wechseln. Beim ersten Mal alle gespeicherten Orte. */
    fun widgetPlaces(c: Context): List<Place> {
        val all = places(c)
        val raw = prefs(c).getString("wplaces", null)
        if (raw == null) {
            saveWidgetPlaces(c, all)
            return all
        }
        val ids = JSONArray(raw)
        return (0 until ids.length()).mapNotNull { i -> all.firstOrNull { it.id == ids.getString(i) } }
    }

    fun saveWidgetPlaces(c: Context, list: List<Place>) =
        prefs(c).edit().putString("wplaces", JSONArray(list.map { it.id }).toString()).apply()

    /** Nimmt den Ort in die Orte der App und in die Liste der Widgets auf. */
    fun addWidgetPlace(c: Context, p: Place) {
        val list = widgetPlaces(c)
        val all = places(c)
        if (all.none { it.id == p.id }) savePlaces(c, all + p)
        if (list.none { it.id == p.id }) saveWidgetPlaces(c, list + p)
    }

    private fun file(c: Context, id: String) = File(c.filesDir, "w_$id.json")

    fun cached(c: Context, id: String): Weather? = read(file(c, id))

    internal fun read(f: File): Weather? = runCatching {
        val o = JSONObject(f.readText())
        Weather.parse(o.getString("data"), o.getLong("t"))
    }.getOrNull()

    internal fun write(f: File, tmpDir: File, raw: String, fetched: Long) {
        val tmp = File.createTempFile("wetter", null, tmpDir)
        try {
            tmp.writeText(JSONObject().put("t", fetched).put("data", raw).toString())
            // Umbenennen im selben Ordner: Leser sehen nie eine halb geschriebene Datei.
            if (!tmp.renameTo(f)) tmp.copyTo(f, overwrite = true)
        } finally {
            tmp.delete()
        }
    }

    private val cacheLock = Any()

    /** Speichert die Orte und verwirft die Werte eines verschobenen Orts, ohne dass ein laufender Abruf dazwischenkommt. */
    fun savePlacesAndClear(c: Context, l: List<Place>, id: String) = synchronized(cacheLock) {
        savePlaces(c, l)
        clearCache(c, id)
    }

    fun clearCache(c: Context, id: String) { file(c, id).delete() }

    /** Nach erreichtem Abruflimit 30 min lang nicht von selbst neu laden. */
    fun limitPause(c: Context) =
        System.currentTimeMillis() - prefs(c).getLong("limit", 0) in 0..30 * 60_000L

    /** Lädt das Wetter und legt es im Zwischenspeicher ab. Nicht im Hauptthread aufrufen. */
    fun fetch(c: Context, p: Place): Weather {
        val now = System.currentTimeMillis()
        val raw = try { get(
            "https://api.open-meteo.com/v1/forecast?latitude=${coord(p.lat)}&longitude=${coord(p.lon)}" +
                "&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,weather_code,pressure_msl," +
                "wind_speed_10m,wind_direction_10m,wind_gusts_10m" +
                "&hourly=temperature_2m,relative_humidity_2m,apparent_temperature,precipitation_probability," +
                "precipitation,weather_code,wind_speed_10m,is_day" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max," +
                "precipitation_sum,wind_speed_10m_max,uv_index_max,sunrise,sunset" +
                "&timezone=auto&forecast_days=7"
        ) } catch (e: NetException) {
            if (e.limit) prefs(c).edit().putLong("limit", now).apply()
            throw e
        }
        val w = Weather.parse(raw, now)
        synchronized(cacheLock) {
            // Hat sich der Standort während des Abrufs geändert, gehören die Werte zum alten Ort.
            val current = places(c).firstOrNull { it.id == p.id }
            if (current == null || current.lat == p.lat && current.lon == p.lon) write(file(c, p.id), c.filesDir, raw, now)
        }
        return w
    }

    fun search(query: String): List<Place> {
        val q = URLEncoder.encode(query, "UTF-8")
        val r = JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=10&language=de&format=json"))
            .optJSONArray("results") ?: return emptyList()
        return (0 until r.length()).map {
            val o = r.getJSONObject(it)
            val region = listOf(o.optString("admin1"), o.optString("country")).filter { s -> s.isNotEmpty() }
            Place(o.get("id").toString(), o.getString("name"), region.joinToString(", "), o.getDouble("latitude"), o.getDouble("longitude"))
        }
    }

    private fun coord(v: Double) = String.format(Locale.US, "%.4f", v)

    internal fun netException(e: IOException) = NetException(
        e is UnknownHostException || e is NoRouteToHostException || e is ConnectException && !refused(e), e.toString(), e,
    )

    /** Der Server ist erreichbar, lehnt die Verbindung aber ab. */
    private fun refused(e: Throwable) = generateSequence(e) { it.cause }.take(5)
        .any { it.message.orEmpty().let { m -> "ECONNREFUSED" in m || "refused" in m } }

    internal fun httpError(code: Int) = NetException(false, "HTTP $code", limit = code == 429)

    private fun get(url: String): String {
        val con = URL(url).openConnection() as HttpURLConnection
        con.connectTimeout = 15_000
        con.readTimeout = 15_000
        try {
            if (con.responseCode != 200) throw httpError(con.responseCode)
            return con.inputStream.bufferedReader().use { it.readText() }
        } catch (e: NetException) {
            throw e
        } catch (e: IOException) {
            throw netException(e)
        } finally {
            con.disconnect()
        }
    }
}
