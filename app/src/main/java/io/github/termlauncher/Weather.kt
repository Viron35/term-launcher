package io.github.termlauncher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.roundToInt

@Serializable
data class Weather(
    val place: String, val temp: Int, val code: Int, val max: Int, val min: Int, val rain: Int?,
    val at: Long, val lat: Double, val lon: Double,
) {
    fun line() = "$place $temp° ${describe(code)} ↑$max ↓$min" + (rain?.let { " pioggia\u00A0$it%" } ?: "")
}

@Serializable
private data class Forecast(val current: Current, val daily: Daily)

@Serializable
private data class Current(val temperature_2m: Double, val weather_code: Int)

@Serializable
private data class Daily(
    val temperature_2m_max: List<Double>,
    val temperature_2m_min: List<Double>,
    val precipitation_probability_max: List<Int?> = emptyList(),
)

@Serializable
private data class GeoResponse(val results: List<GeoResult> = emptyList())

@Serializable
data class GeoResult(
    val name: String, val latitude: Double, val longitude: Double,
    val admin1: String? = null, val country: String? = null,
) {
    val label get() = listOfNotNull(name, admin1, country).joinToString(", ")
}

fun parseForecast(body: String, city: City, now: Long): Weather {
    val f = json.decodeFromString<Forecast>(body)
    return Weather(
        place = city.name,
        temp = f.current.temperature_2m.roundToInt(),
        code = f.current.weather_code,
        max = f.daily.temperature_2m_max.first().roundToInt(),
        min = f.daily.temperature_2m_min.first().roundToInt(),
        rain = f.daily.precipitation_probability_max.firstOrNull(),
        at = now, lat = city.lat, lon = city.lon,
    )
}

fun parseCities(body: String): List<GeoResult> = json.decodeFromString<GeoResponse>(body).results

/** Codici WMO usati da Open-Meteo. */
fun describe(code: Int) = when (code) {
    0 -> "sereno"
    1 -> "quasi sereno"
    2 -> "poco nuvoloso"
    3 -> "coperto"
    45, 48 -> "nebbia"
    in 51..57 -> "pioviggine"
    in 61..67 -> "pioggia"
    in 71..77 -> "neve"
    in 80..82 -> "rovesci"
    85, 86 -> "rovesci di neve"
    in 95..99 -> "temporale"
    else -> "?"
}

suspend fun fetchWeather(city: City): Weather {
    // Due decimali (circa 1 km) bastano per il meteo e non rivelano la posizione precisa.
    val pos = String.format(Locale.ROOT, "latitude=%.2f&longitude=%.2f", city.lat, city.lon)
    val body = get(
        "https://api.open-meteo.com/v1/forecast?$pos&current=temperature_2m,weather_code" +
            "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=auto&forecast_days=1",
    )
    return parseForecast(body, city, System.currentTimeMillis())
}

suspend fun findCities(name: String): List<GeoResult> = parseCities(
    get("https://geocoding-api.open-meteo.com/v1/search?count=6&language=it&name=" + URLEncoder.encode(name, "UTF-8")),
)

internal suspend fun get(url: String): String = withContext(Dispatchers.IO) {
    val c = URL(url).openConnection() as HttpURLConnection
    try {
        // Senza questo Android invia modello e versione del telefono.
        c.setRequestProperty("User-Agent", "term-launcher")
        c.connectTimeout = 10_000
        c.readTimeout = 10_000
        check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
        c.inputStream.bufferedReader().readText()
    } finally {
        c.disconnect()
    }
}
