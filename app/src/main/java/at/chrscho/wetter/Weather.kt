package at.chrscho.wetter

import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

const val GPS_ID = "gps"

data class Place(val id: String, val name: String, val region: String, val lat: Double, val lon: Double)

/** Liste zum Durchtippen. app = Ort der App, wenn das Widget ihm folgt; fehlt er in der Liste, kommt er davor. */
fun widgetCycle(list: List<Place>, app: Place?): List<Place> =
    if (app == null || list.any { it.id == app.id }) list else listOf(app) + list

/** Nächster Ort nach current, reihum. null, wenn es nichts zu wechseln gibt. */
fun nextPlace(list: List<Place>, current: String): Place? {
    if (list.isEmpty()) return null
    val next = list[(list.indexOfFirst { it.id == current } + 1) % list.size]
    return next.takeIf { it.id != current }
}

data class Hour(
    val time: LocalDateTime, val temp: Double, val feels: Double, val rainProb: Int, val rain: Double,
    val code: Int, val wind: Double, val humidity: Int, val isDay: Boolean,
)

data class Day(
    val date: LocalDate, val code: Int, val max: Double, val min: Double, val rainProb: Int, val rain: Double,
    val wind: Double, val uv: Double, val sunrise: LocalDateTime?, val sunset: LocalDateTime?,
)

data class Current(
    val temp: Double, val feels: Double, val humidity: Int, val isDay: Boolean, val code: Int,
    val pressure: Double?, val wind: Double, val windDir: Int?, val gusts: Double?,
)

data class Weather(
    val fetched: Long, val offsetSec: Int, private val current: Current, val hours: List<Hour>, val days: List<Day>,
) {
    /** Ortszeit am Wetterort. */
    fun localNow(now: Long = System.currentTimeMillis()): LocalDateTime =
        LocalDateTime.ofEpochSecond(now / 1000 + offsetSec, 0, ZoneOffset.UTC)

    /** Älter als 30 min oder (nach Umstellen der Uhr) scheinbar aus der Zukunft. */
    fun isStale(now: Long = System.currentTimeMillis()) = now - fetched !in 0..30 * 60_000L

    fun nextHours(count: Int, now: Long = System.currentTimeMillis()): List<Hour> {
        val start = localNow(now).truncatedTo(ChronoUnit.HOURS)
        return hours.filter { !it.time.isBefore(start) }.take(count)
    }

    fun hoursOf(date: LocalDate) = hours.filter { it.time.toLocalDate() == date }

    /** Heute + 5 Tage. */
    fun nextDays(now: Long = System.currentTimeMillis()): List<Day> {
        val today = localNow(now).toLocalDate()
        return days.filter { !it.date.isBefore(today) }.take(6)
    }

    /** Messwert von jetzt; bei älteren Daten der passende Stundenwert der Vorhersage. */
    fun now(now: Long = System.currentTimeMillis()): Current {
        if (now - fetched in -90 * 60_000L until 90 * 60_000L) return current
        val h = nextHours(1, now).firstOrNull() ?: return current
        return Current(h.temp, h.feels, h.humidity, h.isDay, h.code, null, h.wind, null, null)
    }

    companion object {
        fun parse(json: String, fetched: Long): Weather {
            val o = JSONObject(json)
            val c = o.getJSONObject("current")
            val h = o.getJSONObject("hourly")
            val d = o.getJSONObject("daily")
            val current = Current(
                c.getDouble("temperature_2m"), c.optDouble("apparent_temperature", c.getDouble("temperature_2m")),
                c.optInt("relative_humidity_2m"), c.optInt("is_day", 1) == 1, c.optInt("weather_code"),
                c.optDouble("pressure_msl").takeUnless { it.isNaN() },
                c.optDouble("wind_speed_10m", 0.0), c.optDouble("wind_direction_10m").takeUnless { it.isNaN() }?.roundToInt(),
                c.optDouble("wind_gusts_10m").takeUnless { it.isNaN() },
            )
            val ht = h.getJSONArray("time")
            val hours = (0 until ht.length()).mapNotNull { i ->
                val t = h.num("temperature_2m", i) ?: return@mapNotNull null
                Hour(
                    LocalDateTime.parse(ht.getString(i)), t, h.num("apparent_temperature", i) ?: t,
                    h.int("precipitation_probability", i), h.num("precipitation", i) ?: 0.0,
                    h.int("weather_code", i), h.num("wind_speed_10m", i) ?: 0.0,
                    h.int("relative_humidity_2m", i), h.int("is_day", i) == 1,
                )
            }
            val dt = d.getJSONArray("time")
            val days = (0 until dt.length()).mapNotNull { i ->
                Day(
                    LocalDate.parse(dt.getString(i)), d.int("weather_code", i),
                    d.num("temperature_2m_max", i) ?: return@mapNotNull null,
                    d.num("temperature_2m_min", i) ?: return@mapNotNull null,
                    d.int("precipitation_probability_max", i), d.num("precipitation_sum", i) ?: 0.0,
                    d.num("wind_speed_10m_max", i) ?: 0.0, d.num("uv_index_max", i) ?: 0.0,
                    d.time("sunrise", i), d.time("sunset", i),
                )
            }
            return Weather(fetched, o.optInt("utc_offset_seconds"), current, hours, days)
        }

        private fun JSONObject.num(key: String, i: Int): Double? {
            val a: JSONArray = optJSONArray(key) ?: return null
            return if (i >= a.length() || a.isNull(i)) null else a.getDouble(i)
        }

        private fun JSONObject.int(key: String, i: Int) = num(key, i)?.roundToInt() ?: 0

        private fun JSONObject.time(key: String, i: Int): LocalDateTime? =
            optJSONArray(key)?.optString(i)?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
    }
}

enum class Sky(val top: Long, val bottom: Long) {
    CLEAR_DAY(0xFF1B62C4, 0xFF3F7FCB), CLEAR_NIGHT(0xFF0F1B3D, 0xFF3A3F7A),
    CLOUD_DAY(0xFF47627C, 0xFF64809A), CLOUD_NIGHT(0xFF1B2636, 0xFF3D4E63),
    RAIN(0xFF2A435E, 0xFF4F7093), SNOW(0xFF4A6C92, 0xFF6484A8), THUNDER(0xFF2B2A4A, 0xFF5A4E82),
}

/** WMO-Wettercodes, wie sie Open-Meteo liefert. */
fun codeText(code: Int): String = when (code) {
    0 -> "Klar"
    1 -> "Überwiegend klar"
    2 -> "Teils bewölkt"
    3 -> "Bedeckt"
    45, 48 -> "Nebel"
    51, 53, 55 -> "Nieselregen"
    56, 57, 66, 67 -> "Gefrierender Regen"
    61 -> "Leichter Regen"
    63 -> "Regen"
    65 -> "Starker Regen"
    71 -> "Leichter Schneefall"
    73 -> "Schneefall"
    75 -> "Starker Schneefall"
    77 -> "Schneegriesel"
    80, 81, 82 -> "Regenschauer"
    85, 86 -> "Schneeschauer"
    95 -> "Gewitter"
    96, 99 -> "Gewitter mit Hagel"
    else -> "Wechselhaft"
}

fun skyOf(code: Int, isDay: Boolean): Sky = when (code) {
    0, 1 -> if (isDay) Sky.CLEAR_DAY else Sky.CLEAR_NIGHT
    in 51..67, in 80..82 -> Sky.RAIN
    in 71..77, 85, 86 -> Sky.SNOW
    in 95..99 -> Sky.THUNDER
    else -> if (isDay) Sky.CLOUD_DAY else Sky.CLOUD_NIGHT
}

data class Settings(
    val fahrenheit: Boolean = false,
    val windUnit: Int = 0,
    val theme: Int = 0,
    val intervalMin: Int = 60,
) {
    fun tempValue(c: Double) = if (fahrenheit) c * 1.8 + 32 else c
    fun temp(c: Double) = minus(tempValue(c).roundToInt()) + "°"
    val windName get() = WIND_UNITS[windUnit]
    fun windValue(kmh: Double) = when (windUnit) { 1 -> kmh / 3.6; 2 -> kmh / 1.852; else -> kmh }
    fun wind(kmh: Double) = "${windValue(kmh).roundToInt()} $windName"
}

val WIND_UNITS = listOf("km/h", "m/s", "kn")

fun minus(v: Int) = v.toString().replace('-', '−')
/** Index des Diagrammpunkts, der x am nächsten liegt. pad = Rand links und rechts. */
fun nearestPoint(x: Float, width: Float, pad: Float, last: Int): Int =
    ((x - pad) / (width - 2 * pad).coerceAtLeast(1f) * last).roundToInt().coerceIn(0, last)

fun compass(deg: Int) = listOf("N", "NO", "O", "SO", "S", "SW", "W", "NW")[((deg % 360 + 22.5) / 45).toInt() % 8]
fun mm(v: Double) = String.format(Locale.GERMAN, "%.1f mm", v)

private val HM = DateTimeFormatter.ofPattern("HH:mm")
private val WD = DateTimeFormatter.ofPattern("EE", Locale.GERMAN)
fun hm(t: LocalDateTime): String = t.format(HM)
fun dayName(d: LocalDate, today: LocalDate): String = if (d == today) "Heute" else d.format(WD).trimEnd('.')

/** Anteil des Tages zwischen Sonnenauf- und -untergang, null bei Nacht. */
fun sunProgress(d: Day, now: LocalDateTime): Float? {
    val a = d.sunrise ?: return null
    val b = d.sunset ?: return null
    if (now.isBefore(a) || now.isAfter(b) || !b.isAfter(a)) return null
    return Duration.between(a, now).seconds.toFloat() / Duration.between(a, b).seconds
}
