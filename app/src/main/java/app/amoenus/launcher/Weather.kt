// Amoenus Launcher
// Copyright © 2026 Lutor (https://github.com/Lutor-pl)

package app.amoenus.launcher

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue

/**
 * Wetter-Engine, übertragen aus dem Plex Launcher (dort Dart/Flutter).
 *
 * Wetterquellen (beide kostenlos, ohne Schlüssel, Weitergabe auch kommerziell erlaubt mit Quellenangabe):
 *  - Deutschland: offene Daten des Deutschen Wetterdienstes (GeoNutzV) über Bright Sky (brightsky.dev).
 *  - Weltweit und als Ersatz, falls der DWD nicht antwortet: MET Norway Locationforecast (CC BY 4.0).
 * Ortssuche: OpenStreetMap (Nominatim, ODbL, Quellenangabe „© OpenStreetMap-Mitwirkende“).
 */
/** Wetterlage auf den Kacheln; Text und Symbol kommen aus der Oberfläche. */
enum class WeatherCondition(val title: String) {
    Clear("Klar"), PartlyCloudy("Teilweise bewölkt"), Cloudy("Bewölkt"), Fog("Nebel"), Drizzle("Nieselregen"),
    Rain("Regen"), HeavyRain("Starker Regen"), Sleet("Schneeregen"), Snow("Schnee"), Hail("Hagel"),
    Thunderstorm("Gewitter"), Wind("Windig"),
}

data class WeatherPlace(val name: String, val region: String?, val lat: Double, val lon: Double, val countryCode: String? = null)

/** Ein Tag: heute mit aktueller Temperatur, später mit dem Tageshöchstwert. */
data class WeatherDay(
    val label: String,         // „HEUTE“ / „MORGEN“
    val condition: WeatherCondition,
    val now: Double?,
    val max: Double?,
    val min: Double?,
    val rainChance: Int?,
    val wind: Double?,
)

data class WeatherReport(val days: List<WeatherDay>, val source: String)

class WeatherController(context: Context) {
    private val sp = context.getSharedPreferences("weather" + Profiles.suffix, Context.MODE_PRIVATE)
    /** App-Kennung mit Projektseite als Kontakt – verlangen Nominatim und MET Norway. */
    private val userAgent = "AmoenusLauncher/" +
        (runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "1") +
        " (Android TV; +https://github.com/Lutor-pl/Amoenus-Launcher)"

    var imperial by mutableStateOf(sp.getBoolean("imperial", false)); private set
    var locationName by mutableStateOf(sp.getString("name", null)); private set
    private var lat by mutableStateOf(sp.getFloat("lat", Float.NaN).toDouble())
    private var lon by mutableStateOf(sp.getFloat("lon", Float.NaN).toDouble())
    private var countryCode by mutableStateOf(sp.getString("country", null))

    var report by mutableStateOf<WeatherReport?>(null); private set
    var loading by mutableStateOf(false); private set
    var failed by mutableStateOf(false); private set

    val hasLocation get() = !lat.isNaN() && !lon.isNaN()
    private val validLocation get() = validCoords(lat, lon)

    /** Ändert sich etwas davon, wird sofort neu geladen (wie im Plex Launcher). */
    val settingsKey get() = listOf(lat, lon, imperial, I18n.lang).joinToString("|")

    fun toggleUnits() { imperial = !imperial; sp.edit().putBoolean("imperial", imperial).apply() }
    fun choosePlace(p: WeatherPlace) {
        lat = p.lat; lon = p.lon; locationName = p.name; countryCode = p.countryCode
        sp.edit().putFloat("lat", p.lat.toFloat()).putFloat("lon", p.lon.toFloat())
            .putString("name", p.name).putString("country", p.countryCode).apply()
    }

    // ------------------------------------------------------------------ Abgleich

    suspend fun refresh() {
        if (!hasLocation || loading) return
        // Kaputt gespeicherter Ort (z. B. vertauschte Koordinaten aus der Postleitzahl-Suche): über den Namen neu ermitteln
        if (!validLocation) {
            val name = locationName ?: return
            android.util.Log.w(TAG, "Ungültige Koordinaten $lat/$lon für $name, ermittle neu")
            search(name).getOrNull()?.firstOrNull { it.countryCode == null || countryCode == null || it.countryCode.equals(countryCode, true) }
                ?.let { choosePlace(it.copy(name = name)) } ?: run { failed = true; return }
        }
        loading = true
        val germany = countryCode.orEmpty().uppercase() == "DE"
        android.util.Log.i(TAG, "Wetter wird abgerufen (${if (germany) "DWD" else "MET Norway"}, $lat/$lon, $countryCode)")
        try {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    if (germany) {
                        try {
                            WeatherReport(loadBrightSky(), "Deutscher Wetterdienst")
                        } catch (e: Exception) {
                            android.util.Log.w(TAG, "Bright Sky fehlgeschlagen, nehme MET Norway", e)
                            WeatherReport(loadMetNorway(), "MET Norway")
                        }
                    } else WeatherReport(loadMetNorway(), "MET Norway")
                }
            }
            failed = r.isFailure
            r.exceptionOrNull()?.let { android.util.Log.w(TAG, "Wetter-Abruf fehlgeschlagen", it) }
            r.getOrNull()?.let { report = it; android.util.Log.i(TAG, "Wetter geladen: ${it.source}, ${it.days.size} Tage") }
        } finally {
            loading = false
        }
    }

    private fun temp(c: Double) = if (imperial) c * 9 / 5 + 32 else c
    private fun windOf(kmh: Double) = if (imperial) kmh / 1.609344 else kmh

    // ------------------------------------------------------------------ MET Norway (weltweit)

    private fun loadMetNorway(): List<WeatherDay> {
        // MET verlangt höchstens 4 Nachkommastellen
        val url = "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=${"%.4f".format(Locale.US, lat)}&lon=${"%.4f".format(Locale.US, lon)}"
        val series = JSONObject(get(url)).getJSONObject("properties").getJSONArray("timeseries")
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US)
        class Rec(val cal: Calendar, val temp: Double?, val wind: Double?, val symbol: String?, val rain: Double)
        val recs = (0 until series.length()).mapNotNull { i ->
            val o = series.optJSONObject(i) ?: return@mapNotNull null
            val t = runCatching { iso.parse(o.optString("time").replace(Regex("Z$"), "+0000")) }.getOrNull() ?: return@mapNotNull null
            val data = o.optJSONObject("data") ?: return@mapNotNull null
            val d = data.optJSONObject("instant")?.optJSONObject("details")
            val next = data.optJSONObject("next_1_hours") ?: data.optJSONObject("next_6_hours")
            Rec(
                Calendar.getInstance().apply { time = t },
                d?.takeIf { it.has("air_temperature") }?.optDouble("air_temperature"),
                d?.takeIf { it.has("wind_speed") }?.optDouble("wind_speed")?.let { it * 3.6 }, // m/s → km/h
                next?.optJSONObject("summary")?.optString("symbol_code")?.takeIf { it.isNotBlank() },
                next?.optJSONObject("details")?.optDouble("precipitation_amount", 0.0) ?: 0.0,
            )
        }
        val now = Calendar.getInstance()
        val days = ArrayList<WeatherDay>()
        for (offset in 0..1) {
            val day = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, offset) }
            val hours = recs.filter { it.cal.get(Calendar.YEAR) == day.get(Calendar.YEAR) && it.cal.get(Calendar.DAY_OF_YEAR) == day.get(Calendar.DAY_OF_YEAR) }
            val temps = hours.mapNotNull { it.temp }
            if (temps.isEmpty()) continue
            // Heute: Wert der aktuellen bzw. nächsten Stunde; sonst Tageshöchstwert
            val current = if (offset == 0) hours.firstOrNull { !it.cal.before(now) || it.cal.get(Calendar.HOUR_OF_DAY) == now.get(Calendar.HOUR_OF_DAY) }?.temp ?: temps.max() else temps.max()
            val counts = HashMap<WeatherCondition, Int>()
            for (h in hours) {
                val hr = h.cal.get(Calendar.HOUR_OF_DAY)
                if (hr < 7 || hr > 20) continue
                val c = fromMetSymbol(h.symbol ?: continue)
                counts[c] = (counts[c] ?: 0) + 1
            }
            val severe = listOf(WeatherCondition.Thunderstorm, WeatherCondition.Snow, WeatherCondition.Sleet, WeatherCondition.HeavyRain).firstOrNull { (counts[it] ?: 0) >= 2 }
            val condition = severe ?: counts.entries.maxByOrNull { it.value }?.key
                ?: hours.firstNotNullOfOrNull { it.symbol }?.let(::fromMetSymbol) ?: WeatherCondition.Cloudy
            days += WeatherDay(
                label = if (offset == 0) "HEUTE" else "MORGEN",
                condition = condition,
                now = temp(current), max = temp(temps.max()), min = temp(temps.min()),
                rainChance = null, // MET liefert weltweit keine Regenwahrscheinlichkeit
                wind = hours.mapNotNull { it.wind }.maxOrNull()?.let { windOf(it) },
            )
        }
        if (days.isEmpty()) throw java.io.IOException("Keine MET-Daten für diesen Ort")
        return days
    }

    // ------------------------------------------------------------------ Bright Sky (DWD)

    private fun loadBrightSky(): List<WeatherDay> {
        val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        val today = cal.time
        val last = Date(today.time + 2 * 86_400_000L)
        val url = "https://api.brightsky.dev/weather?lat=$lat&lon=$lon&date=${dayFmt.format(today)}&last_date=${dayFmt.format(last)}&tz=Europe/Berlin"
        val records = JSONObject(get(url)).optJSONArray("weather") ?: throw java.io.IOException("Keine DWD-Daten")
        if (records.length() == 0) throw java.io.IOException("Keine DWD-Daten für diesen Ort")

        // „2026-11-26T00:00:00+01:00“ → Doppelpunkt im Versatz entfernen (Muster „X“ gibt es erst ab Android 7)
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US)
        class Rec(val cal: Calendar, val o: JSONObject)
        val recs = (0 until records.length()).mapNotNull { i ->
            val o = records.optJSONObject(i) ?: return@mapNotNull null
            val raw = o.optString("timestamp").replace(Regex("([+-]\\d{2}):(\\d{2})$"), "$1$2").replace(Regex("Z$"), "+0000")
            val t = runCatching { iso.parse(raw) }.getOrNull() ?: return@mapNotNull null
            Rec(Calendar.getInstance().apply { time = t }, o)
        }
        fun num(o: JSONObject, k: String) = if (o.isNull(k) || !o.has(k)) null else o.optDouble(k).takeIf { !it.isNaN() }
        val nowHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val days = ArrayList<WeatherDay>()
        for (offset in 0..1) {
            val day = Calendar.getInstance().apply { time = Date(today.time + offset * 86_400_000L) }
            val hours = recs.filter { it.cal.get(Calendar.YEAR) == day.get(Calendar.YEAR) && it.cal.get(Calendar.DAY_OF_YEAR) == day.get(Calendar.DAY_OF_YEAR) }
            if (hours.isEmpty()) continue
            val temps = hours.mapNotNull { num(it.o, "temperature") }
            if (temps.isEmpty()) continue
            val precip = hours.mapNotNull { num(it.o, "precipitation_probability") }
            val winds = hours.mapNotNull { num(it.o, "wind_speed") }
            // Heute: Temperatur der aktuellen Stunde; später: Tageshöchstwert
            var current = temps.max()
            if (offset == 0) hours.firstOrNull { it.cal.get(Calendar.HOUR_OF_DAY) == nowHour }?.let { h -> num(h.o, "temperature")?.let { current = it } }
            days += WeatherDay(
                label = if (offset == 0) "HEUTE" else "MORGEN",
                condition = dominantBrightSky(hours.map { it.cal to it.o }),
                now = temp(current), max = temp(temps.max()), min = temp(temps.min()),
                rainChance = precip.maxOrNull()?.let { Math.round(it).toInt() },
                wind = winds.maxOrNull()?.let { windOf(it) },
            )
        }
        if (days.isEmpty()) throw java.io.IOException("Keine DWD-Daten für diesen Ort")
        return days
    }

    /** Häufigste Wetterlage am Tag (7–20 Uhr); Gewitter, Hagel, Schnee, Schneeregen und Starkregen haben Vorrang. */
    private fun dominantBrightSky(hours: List<Pair<Calendar, JSONObject>>): WeatherCondition {
        val counts = HashMap<WeatherCondition, Int>()
        for ((c, o) in hours) {
            val h = c.get(Calendar.HOUR_OF_DAY)
            if (h < 7 || h > 20) continue
            val cond = fromBrightSkyIcon(o.optString("icon"), if (o.isNull("precipitation")) 0.0 else o.optDouble("precipitation", 0.0))
            counts[cond] = (counts[cond] ?: 0) + 1
        }
        if (counts.isEmpty()) return WeatherCondition.Cloudy
        for (severe in listOf(WeatherCondition.Thunderstorm, WeatherCondition.Hail, WeatherCondition.Snow, WeatherCondition.Sleet, WeatherCondition.HeavyRain)) {
            if ((counts[severe] ?: 0) >= 2) return severe
        }
        return counts.entries.maxByOrNull { it.value }!!.key
    }

    // ------------------------------------------------------------------ Ortssuche (OpenStreetMap)

    /**
     * Sucht Orte nach Name oder Postleitzahl über OpenStreetMap (Nominatim).
     * Nutzungsregeln von Nominatim: nur einzelne Suchen auf Knopfdruck (kein Tippen-Suchen),
     * eigene App-Kennung im User-Agent, Quellenangabe in der Oberfläche.
     */
    suspend fun search(query: String): Result<List<WeatherPlace>> = withContext(Dispatchers.IO) {
        runCatching {
            val q = query.trim()
            if (q.length < 2) return@runCatching emptyList()
            val lang = URLEncoder.encode(I18n.lang, "UTF-8")
            val base = "https://nominatim.openstreetmap.org/search?format=jsonv2&addressdetails=1&limit=8&accept-language=$lang"
            val url = if (Regex("^[0-9][0-9 -]{2,9}$").matches(q))
                // Postleitzahl: gezielt als Postleitzahl suchen (DE, PL, AT, CH)
                "$base&countrycodes=de,pl,at,ch&postalcode=" + URLEncoder.encode(q.replace(" ", ""), "UTF-8")
            else "$base&q=" + URLEncoder.encode(q, "UTF-8")
            val arr = org.json.JSONArray(get(url))
            val seen = HashSet<String>()
            List(arr.length()) { arr.getJSONObject(it) }.mapNotNull { r ->
                val a = r.optJSONObject("address") ?: JSONObject()
                val name = listOf("city", "town", "village", "municipality", "suburb", "hamlet")
                    .firstNotNullOfOrNull { k -> a.optString(k).takeIf { it.isNotBlank() } }
                    ?: r.optString("name").takeIf { it.isNotBlank() }
                    ?: r.optString("display_name").substringBefore(',')
                val la = r.optString("lat").toDoubleOrNull() ?: return@mapNotNull null
                val lo = r.optString("lon").toDoubleOrNull() ?: return@mapNotNull null
                if (!validCoords(la, lo)) return@mapNotNull null
                val region = listOfNotNull(
                    a.optString("postcode").takeIf { it.isNotBlank() },
                    a.optString("state").takeIf { it.isNotBlank() && it != name },
                    a.optString("country").takeIf { it.isNotBlank() },
                ).joinToString(" · ").ifBlank { null }
                if (!seen.add("$name|$region")) return@mapNotNull null
                WeatherPlace(name, region, la, lo, a.optString("country_code").uppercase().takeIf { it.isNotBlank() })
            }
        }
    }

    private fun get(url: String, timeout: Int = 12_000): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeout; c.readTimeout = timeout
        c.setRequestProperty("Accept", "application/json")
        // Nominatim verlangt eine eindeutige App-Kennung (keine persönlichen Daten)
        c.setRequestProperty("User-Agent", userAgent)
        try {
            if (c.responseCode != 200) throw java.io.IOException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    companion object {
        private const val TAG = "AmoenusWeather"
        const val REFRESH_MS = 30 * 60_000L

        fun validCoords(la: Double, lo: Double) = !la.isNaN() && !lo.isNaN() && la in -90.0..90.0 && lo in -180.0..180.0

        /** MET-Symbol („lightrainshowers_day“ …) → Wetterlage. */
        fun fromMetSymbol(symbol: String): WeatherCondition {
            val s = symbol.substringBefore('_')
            return when {
                "thunder" in s -> WeatherCondition.Thunderstorm
                "sleet" in s -> WeatherCondition.Sleet
                "snow" in s -> WeatherCondition.Snow
                s.startsWith("heavyrain") -> WeatherCondition.HeavyRain
                s.startsWith("lightrain") -> WeatherCondition.Drizzle
                "rain" in s -> WeatherCondition.Rain
                s == "fog" -> WeatherCondition.Fog
                s == "clearsky" || s == "fair" -> WeatherCondition.Clear
                s == "partlycloudy" -> WeatherCondition.PartlyCloudy
                else -> WeatherCondition.Cloudy
            }
        }

        fun fromBrightSkyIcon(icon: String, precipitation: Double): WeatherCondition = when (icon) {
            "clear-day", "clear-night" -> WeatherCondition.Clear
            "partly-cloudy-day", "partly-cloudy-night" -> WeatherCondition.PartlyCloudy
            "cloudy" -> WeatherCondition.Cloudy
            "fog" -> WeatherCondition.Fog
            "wind" -> WeatherCondition.Wind
            "rain" -> if (precipitation >= 2.5) WeatherCondition.HeavyRain else WeatherCondition.Rain
            "sleet" -> WeatherCondition.Sleet
            "snow" -> WeatherCondition.Snow
            "hail" -> WeatherCondition.Hail
            "thunderstorm" -> WeatherCondition.Thunderstorm
            else -> WeatherCondition.Cloudy
        }
    }
}
