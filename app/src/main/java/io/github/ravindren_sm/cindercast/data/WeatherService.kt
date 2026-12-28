package io.github.ravindren_sm.cindercast.data

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

enum class WeatherCondition {
    CLEAR_DAY,
    CLEAR_NIGHT,
    PARTLY_CLOUDY,
    CLOUDY,
    FOG,
    RAIN,
    SNOW,
    STORM,
}

data class GeoLocation(
    val name: String,
    val region: String?,
    val latitude: Double,
    val longitude: Double,
) {
    val label: String
        get() = if (!region.isNullOrBlank()) "$name, $region" else name
}

data class WeatherSnapshot(
    val locationLabel: String,
    val temp: Int,
    val feelsLike: Int,
    val fahrenheit: Boolean,
    val condition: WeatherCondition,
    val conditionLabel: String,
    val fetchedAtMs: Long,
) {
    val tempLabel: String get() = "$temp°"
}

/** Pure JSON and WMO-code helpers for Open-Meteo responses (unit-testable without network). */
object WeatherLogic {
    private val json = Json { ignoreUnknownKeys = true }

    fun conditionFromWmo(code: Int, isDay: Boolean): Pair<WeatherCondition, String> = when (code) {
        0 -> (if (isDay) WeatherCondition.CLEAR_DAY else WeatherCondition.CLEAR_NIGHT) to "Clear"
        1, 2 -> WeatherCondition.PARTLY_CLOUDY to "Partly cloudy"
        3 -> WeatherCondition.CLOUDY to "Overcast"
        45, 48 -> WeatherCondition.FOG to "Fog"
        in 51..67, in 80..82 -> WeatherCondition.RAIN to "Rain"
        in 71..77, 85, 86 -> WeatherCondition.SNOW to "Snow"
        in 95..99 -> WeatherCondition.STORM to "Storm"
        else -> WeatherCondition.CLOUDY to "Cloudy"
    }

    fun parseGeocodeJson(jsonText: String): GeoLocation? = try {
        val root = json.parseToJsonElement(jsonText) as? JsonObject ?: return null
        val first = (root["results"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val name = (first["name"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val region = (first["admin1"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        val lat = (first["latitude"] as? JsonPrimitive)?.doubleOrNull ?: return null
        val lon = (first["longitude"] as? JsonPrimitive)?.doubleOrNull ?: return null
        GeoLocation(name = name, region = region, latitude = lat, longitude = lon)
    } catch (_: Exception) {
        null
    }

    fun parseZippopotamJson(jsonText: String): GeoLocation? = try {
        val root = json.parseToJsonElement(jsonText) as? JsonObject ?: return null
        val first = (root["places"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val name = (first["place name"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val region = (first["state"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        val lat = (first["latitude"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull() ?: return null
        val lon = (first["longitude"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull() ?: return null
        GeoLocation(name = name, region = region, latitude = lat, longitude = lon)
    } catch (_: Exception) {
        null
    }

    fun isUsZipCode(query: String): Boolean = US_ZIP_REGEX.matches(query.trim())

    private val US_ZIP_REGEX = Regex("^\\d{5}$")

    fun parseForecastJson(
        jsonText: String,
        locationLabel: String,
        fahrenheit: Boolean,
        nowMs: Long,
    ): WeatherSnapshot? = try {
        val root = json.parseToJsonElement(jsonText) as? JsonObject ?: return null
        val current = root["current"] as? JsonObject ?: return null
        val temp = (current["temperature_2m"] as? JsonPrimitive)?.doubleOrNull?.roundToInt() ?: return null
        val feels = (current["apparent_temperature"] as? JsonPrimitive)?.doubleOrNull?.roundToInt() ?: temp
        val code = (current["weather_code"] as? JsonPrimitive)?.intOrNull ?: 3
        val isDay = ((current["is_day"] as? JsonPrimitive)?.intOrNull ?: 1) != 0
        val (condition, label) = conditionFromWmo(code, isDay)
        WeatherSnapshot(
            locationLabel = locationLabel,
            temp = temp,
            feelsLike = feels,
            fahrenheit = fahrenheit,
            condition = condition,
            conditionLabel = label,
            fetchedAtMs = nowMs,
        )
    } catch (_: Exception) {
        null
    }
}

/**
 * Fetches current local weather from Open-Meteo (free, no API key required) with a 30-minute
 * memory and disk cache. Never makes a network request when the user has not set a location.
 */
class WeatherService(
    context: Context,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    private val prefs = context.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE)
    private val client = OkHttpClient.Builder()
        .followSslRedirects(false)
        .addNetworkInterceptor { chain ->
            if (!chain.request().url.isHttps) throw java.io.IOException("Non-HTTPS request blocked.")
            chain.proceed(chain.request())
        }
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var cachedSnapshot: WeatherSnapshot? = loadCached()
    @Volatile
    private var cachedQuery: String = prefs.getString(KEY_QUERY, "").orEmpty()

    fun cached(query: String, fahrenheit: Boolean): WeatherSnapshot? {
        val normalized = query.trim().lowercase()
        val snap = cachedSnapshot ?: return null
        if (normalized.isEmpty()) return null
        if (prefs.getInt(KEY_GEO_VERSION, 0) != GEO_VERSION) return null
        return snap.takeIf { cachedQuery == normalized && it.fahrenheit == fahrenheit }
    }

    /** Blocking: call off the main thread. Resolves a city/ZIP name (US 5-digit ZIPs via Zippopotam.us, else Open-Meteo). */
    fun resolveLocation(query: String): GeoLocation? {
        val q = query.trim()
        if (q.isEmpty()) return null
        // Open-Meteo's geocoder misses unincorporated US ZIP codes (e.g. 97229) and can match an unrelated country (e.g. Martinique).
        if (WeatherLogic.isUsZipCode(q)) {
            fetchString("https://api.zippopotam.us/us/$q")?.let { body ->
                WeatherLogic.parseZippopotamJson(body)?.let { return it }
            }
        }
        val encoded = URLEncoder.encode(q, "UTF-8")
        val url = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1&language=en&format=json"
        val body = fetchString(url) ?: return null
        return WeatherLogic.parseGeocodeJson(body)
    }

    /** Blocking: call off the main thread. Returns cached weather if fresh, otherwise fetches from Open-Meteo. */
    fun loadCurrent(query: String, fahrenheit: Boolean, force: Boolean = false): WeatherSnapshot? {
        val q = query.trim()
        if (q.isEmpty()) return null
        val normalized = q.lowercase()
        val now = nowMillis()
        val existing = cached(q, fahrenheit)
        if (!force && existing != null && (now - existing.fetchedAtMs) < CACHE_TTL_MS) {
            return existing
        }

        val savedGeoQuery = prefs.getString(KEY_GEO_QUERY, "").orEmpty()
        val geoVersion = prefs.getInt(KEY_GEO_VERSION, 0)
        val geo = if (geoVersion == GEO_VERSION && savedGeoQuery == normalized && prefs.contains(KEY_GEO_LAT) && prefs.contains(KEY_GEO_LON)) {
            GeoLocation(
                name = prefs.getString(KEY_GEO_NAME, q).orEmpty().ifBlank { q },
                region = prefs.getString(KEY_GEO_REGION, null),
                latitude = Double.fromBits(prefs.getLong(KEY_GEO_LAT, 0L)),
                longitude = Double.fromBits(prefs.getLong(KEY_GEO_LON, 0L)),
            )
        } else {
            resolveLocation(q)?.also { loc ->
                prefs.edit()
                    .putInt(KEY_GEO_VERSION, GEO_VERSION)
                    .putString(KEY_GEO_QUERY, normalized)
                    .putString(KEY_GEO_NAME, loc.name)
                    .putString(KEY_GEO_REGION, loc.region)
                    .putLong(KEY_GEO_LAT, loc.latitude.toRawBits())
                    .putLong(KEY_GEO_LON, loc.longitude.toRawBits())
                    .apply()
            }
        } ?: return existing

        val unit = if (fahrenheit) "fahrenheit" else "celsius"
        val url = "https://api.open-meteo.com/v1/forecast?latitude=${geo.latitude}&longitude=${geo.longitude}" +
            "&current=temperature_2m,apparent_temperature,weather_code,is_day&temperature_unit=$unit"
        val body = fetchString(url) ?: return existing
        val parsed = WeatherLogic.parseForecastJson(body, geo.name, fahrenheit, now) ?: return existing
        cachedSnapshot = parsed
        cachedQuery = normalized
        saveCached(normalized, parsed)
        return parsed
    }

    private fun fetchString(url: String): String? = try {
        val req = Request.Builder().url(url).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) null
            else resp.body?.byteStream()?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(4 * 1024)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > 512 * 1024) return@use null
                    out.write(buf, 0, n)
                }
                out.toString(Charsets.UTF_8.name())
            }
        }
    } catch (_: Exception) {
        null
    }

    private fun loadCached(): WeatherSnapshot? {
        if (!prefs.contains(KEY_TEMP)) return null
        val condName = prefs.getString(KEY_CONDITION, null) ?: return null
        val condition = runCatching { WeatherCondition.valueOf(condName) }.getOrNull() ?: return null
        return WeatherSnapshot(
            locationLabel = prefs.getString(KEY_LOC_LABEL, "").orEmpty(),
            temp = prefs.getInt(KEY_TEMP, 0),
            feelsLike = prefs.getInt(KEY_FEELS_LIKE, 0),
            fahrenheit = prefs.getBoolean(KEY_FAHRENHEIT, true),
            condition = condition,
            conditionLabel = prefs.getString(KEY_COND_LABEL, "").orEmpty(),
            fetchedAtMs = prefs.getLong(KEY_FETCHED_AT, 0L),
        )
    }

    private fun saveCached(normalizedQuery: String, s: WeatherSnapshot) {
        prefs.edit()
            .putString(KEY_QUERY, normalizedQuery)
            .putString(KEY_LOC_LABEL, s.locationLabel)
            .putInt(KEY_TEMP, s.temp)
            .putInt(KEY_FEELS_LIKE, s.feelsLike)
            .putBoolean(KEY_FAHRENHEIT, s.fahrenheit)
            .putString(KEY_CONDITION, s.condition.name)
            .putString(KEY_COND_LABEL, s.conditionLabel)
            .putLong(KEY_FETCHED_AT, s.fetchedAtMs)
            .apply()
    }

    companion object {
        const val CACHE_TTL_MS = 30 * 60_000L
        private const val CACHE_PREFS = "weather_cache"
        private const val KEY_QUERY = "query"
        private const val KEY_LOC_LABEL = "loc_label"
        private const val KEY_TEMP = "temp"
        private const val KEY_FEELS_LIKE = "feels_like"
        private const val KEY_FAHRENHEIT = "fahrenheit"
        private const val KEY_CONDITION = "condition"
        private const val KEY_COND_LABEL = "cond_label"
        private const val KEY_FETCHED_AT = "fetched_at"
        private const val KEY_GEO_VERSION = "geo_version"
        private const val GEO_VERSION = 2
        private const val KEY_GEO_QUERY = "geo_query"
        private const val KEY_GEO_NAME = "geo_name"
        private const val KEY_GEO_REGION = "geo_region"
        private const val KEY_GEO_LAT = "geo_lat"
        private const val KEY_GEO_LON = "geo_lon"
    }
}
