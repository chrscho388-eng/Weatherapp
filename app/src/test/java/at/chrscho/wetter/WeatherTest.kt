package at.chrscho.wetter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneOffset

class WeatherTest {
    private val start = LocalDate.of(2026, 12, 25)
    private val fetched = start.atTime(13, 20).toEpochSecond(ZoneOffset.UTC) * 1000 // 14:20 Ortszeit

    private fun arr(n: Int, f: (Int) -> Any) = (0 until n).joinToString(",", "[", "]") { f(it).toString() }

    private val json = """{"utc_offset_seconds":3600,
      "current":{"time":"2026-12-25T14:15","temperature_2m":3.2,"relative_humidity_2m":78,"apparent_temperature":-0.4,
        "is_day":1,"weather_code":2,"pressure_msl":1021.3,"wind_speed_10m":12.0,"wind_direction_10m":315,"wind_gusts_10m":20.0},
      "hourly":{"time":${arr(168) { "\"" + start.atStartOfDay().plusHours(it.toLong()) + "\"" }},
        "temperature_2m":${arr(168) { it / 10.0 }},"precipitation_probability":${arr(168) { if (it == 15) "null" else it % 100 }}},
      "daily":{"time":${arr(7) { "\"" + start.plusDays(it.toLong()) + "\"" }},"weather_code":${arr(7) { 61 }},
        "temperature_2m_max":${arr(7) { 5 }},"temperature_2m_min":${arr(7) { -2.5 }},
        "sunrise":${arr(7) { "\"" + start.plusDays(it.toLong()) + "T07:41\"" }},
        "sunset":${arr(7) { "\"" + start.plusDays(it.toLong()) + "T16:13\"" }}}}"""

    @Test fun stundenBeginnenJetztUndSindStuendlich() {
        val h = Weather.parse(json, fetched).nextHours(8, fetched)
        assertEquals((14..21).toList(), h.map { it.time.hour })
        assertEquals(0, h[1].rainProb)
    }

    @Test fun heuteUndFuenfTage() {
        val w = Weather.parse(json, fetched)
        assertEquals(6, w.nextDays(fetched).size)
        assertEquals("Heute", dayName(w.nextDays(fetched)[0].date, start))
        assertEquals(start.plusDays(1), w.nextDays(fetched + 12 * 3_600_000L)[0].date)
    }

    @Test fun alteDatenNutzenVorhersage() {
        val w = Weather.parse(json, fetched)
        assertEquals(3.2, w.now(fetched).temp, 0.0)
        assertEquals(1.6, w.now(fetched + 2 * 3_600_000L).temp, 0.001)
        assertNull(w.now(fetched + 2 * 3_600_000L).pressure)
    }

    @Test fun speichernUndLaden() {
        val dir = Files.createTempDirectory("wetter").toFile()
        try {
            val f = dir.resolve("w_graz.json")
            assertNull(Store.read(f))
            Store.write(f, dir, json, fetched)
            assertEquals(Weather.parse(json, fetched), Store.read(f))
            assertEquals(listOf("w_graz.json"), dir.list()!!.toList())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun fehlermeldungenUnterscheidenUrsache() {
        assertEquals("Keine Internetverbindung.", errorText(Store.netException(UnknownHostException())))
        assertEquals(
            "Der Wetterdienst antwortet nicht. Bitte später erneut versuchen.",
            errorText(Store.netException(SocketTimeoutException())),
        )
        assertTrue(Store.netException(ConnectException("Network is unreachable")).offline)
        assertFalse(Store.netException(ConnectException("Connection refused")).offline)
        assertEquals(LIMIT_TEXT, errorText(Store.httpError(429)))
        assertFalse(Store.httpError(500).limit)
        assertEquals("Interner Fehler (IOException).", errorText(IOException("Speicher voll")))
    }

    @Test fun veraltetAuchNachZurueckgestellterUhr() {
        val w = Weather.parse(json, fetched)
        assertFalse(w.isStale(fetched + 29 * 60_000L))
        assertTrue(w.isStale(fetched + 31 * 60_000L))
        assertTrue(w.isStale(fetched - 60 * 60_000L))
    }

    @Test fun fehlendeWindrichtungBleibtLeer() {
        assertEquals(315, Weather.parse(json, fetched).now(fetched).windDir)
        val ohne = json.replace("\"wind_direction_10m\":315", "\"wind_direction_10m\":null")
        assertNull(Weather.parse(ohne, fetched).now(fetched).windDir)
    }

    @Test fun antippenTrifftJedenPunkt() {
        val (width, pad) = 328f to 12f
        for (i in 0..23) assertEquals(i, nearestPoint(pad + i * (width - 2 * pad) / 23, width, pad, 23))
        assertEquals(0, nearestPoint(0f, width, pad, 23))
        assertEquals(23, nearestPoint(width, width, pad, 23))
    }

    @Test fun updateVersionenVergleichen() {
        assertEquals("1.0.12", Updater.versionOf("https://github.com/x/y/releases/tag/v1.0.12"))
        assertNull(Updater.versionOf("https://github.com/x/y/releases"))
        assertTrue(Updater.isNewer("1.0.10", "1.0.9"))
        assertTrue(Updater.isNewer("1.1", "1.0.99"))
        assertFalse(Updater.isNewer("1.0.4", "1.0.4"))
        assertFalse(Updater.isNewer("1.0.4", "1.0.5"))
    }

    @Test fun widgetWechseltReihum() {
        val (a, b, x) = listOf("a", "b", "x").map { Place(it, it, "", 0.0, 0.0) }
        assertEquals("b", nextPlace(listOf(a, b, x), "a")?.id)
        assertEquals("a", nextPlace(listOf(a, b, x), "x")?.id)
        assertEquals("a", nextPlace(listOf(a, b), "fehlt")?.id)
        assertNull(nextPlace(listOf(a), "a"))
        assertNull(nextPlace(emptyList(), "a"))
    }

    @Test fun ortDerAppBleibtBeimWechselnErreichbar() {
        val (a, b, x) = listOf("a", "b", "x").map { Place(it, it, "", 0.0, 0.0) }
        assertEquals(listOf(a, b), widgetCycle(listOf(a, b), null))
        assertEquals(listOf(a, b), widgetCycle(listOf(a, b), b))
        val cycle = widgetCycle(listOf(a), x)
        assertEquals("a", nextPlace(cycle, "x")?.id)
        assertEquals("x", nextPlace(cycle, "a")?.id)
    }

    @Test fun formate() {
        assertEquals("−3°", Settings().temp(-2.6))
        assertEquals("37°", Settings(fahrenheit = true).temp(3.0))
        assertEquals("NW", compass(315))
        assertEquals("N", compass(350))
    }
}
