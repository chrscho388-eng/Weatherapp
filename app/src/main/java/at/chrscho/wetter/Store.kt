package at.chrscho.wetter

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** Eigener Ort ("" = Ort der App) und Darstellung eines Widgets. */
data class WidgetConfig(val compact: Boolean = false, val placeId: String = "", val hourly: Boolean = false)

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
        WidgetConfig(getBoolean("w${id}_a", false), getString("w${id}_p", "") ?: "", getBoolean("w${id}_h", false))
    }

    fun saveWidget(c: Context, id: Int, w: WidgetConfig) = prefs(c).edit()
        .putBoolean("w${id}_a", w.compact).putString("w${id}_p", w.placeId).putBoolean("w${id}_h", w.hourly).apply()

    fun deleteWidget(c: Context, id: Int) =
        prefs(c).edit().remove("w${id}_a").remove("w${id}_p").remove("w${id}_h").apply()

    fun widgetPlace(c: Context, id: Int): Place {
        val pid = widget(c, id).placeId
        return places(c).firstOrNull { it.id == pid } ?: selected(c)
    }

    private fun file(c: Context, id: String) = File(c.filesDir, "w_$id.json")

    fun cached(c: Context, id: String): Weather? = runCatching {
        val o = JSONObject(file(c, id).readText())
        Weather.parse(o.getString("data"), o.getLong("t"))
    }.getOrNull()

    fun clearCache(c: Context, id: String) { file(c, id).delete() }

    /** Lädt das Wetter und legt es im Zwischenspeicher ab. Nicht im Hauptthread aufrufen. */
    fun fetch(c: Context, p: Place): Weather {
        val now = System.currentTimeMillis()
        val raw = get(
            "https://api.open-meteo.com/v1/forecast?latitude=${coord(p.lat)}&longitude=${coord(p.lon)}" +
                "&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,weather_code,pressure_msl," +
                "wind_speed_10m,wind_direction_10m,wind_gusts_10m" +
                "&hourly=temperature_2m,relative_humidity_2m,apparent_temperature,precipitation_probability," +
                "precipitation,weather_code,wind_speed_10m,is_day" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max," +
                "precipitation_sum,wind_speed_10m_max,uv_index_max,sunrise,sunset" +
                "&timezone=auto&forecast_days=7"
        )
        val w = Weather.parse(raw, now)
        val tmp = File.createTempFile("wx", null, c.cacheDir)
        tmp.writeText(JSONObject().put("t", now).put("data", raw).toString())
        tmp.copyTo(file(c, p.id), overwrite = true)
        tmp.delete()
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

    private fun get(url: String): String {
        val con = URL(url).openConnection() as HttpURLConnection
        con.connectTimeout = 15_000
        con.readTimeout = 15_000
        try {
            if (con.responseCode != 200) error("Wetterdienst antwortet mit ${con.responseCode}")
            return con.inputStream.bufferedReader().use { it.readText() }
        } finally {
            con.disconnect()
        }
    }
}
