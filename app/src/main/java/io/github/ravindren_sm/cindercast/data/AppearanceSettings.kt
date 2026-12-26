package io.github.ravindren_sm.cindercast.data

import android.content.Context

enum class NavLayout(val label: String) {
    LEFT_RAIL_AUTO("Left rail (auto-expand)"),
    LEFT_RAIL_EXPANDED("Left rail (always expanded)"),
    LEFT_RAIL_MANTLE("Left rail (mantle lower)"),
    TOP_BAR("Top bar"),
}

enum class HomeLayout(val label: String) {
    SHELVES("Standard shelves"),
    MANTLE_SPOTLIGHT("Mantle spotlight"),
}

enum class ThemePreset(val label: String) {
    EMBER_CINEMA("Ember Cinema"),
    WARM_SLATE("Warm Slate"),
    OLED_WARM("OLED Warm Black"),
    CLASSIC_SLATE("Classic Slate"),
}

enum class FontPreset(val label: String) {
    PLUS_JAKARTA("Plus Jakarta Sans"),
    ATKINSON("Atkinson Hyperlegible"),
    SYSTEM("System default"),
}

enum class TextScalePreset(val scale: Float, val label: String) {
    STANDARD(1.0f, "Standard"),
    LARGE(1.12f, "Large"),
    EXTRA_LARGE(1.24f, "Extra large"),
}

enum class ClockWeatherPlacement(val label: String) {
    RAIL_BOTTOM("Bottom of left rail"),
    TOP_RIGHT("Top right"),
    OFF("Off"),
}

enum class IdleTimeoutPreset(val millis: Long, val label: String) {
    OFF(0L, "Off"),
    ONE_MIN(60_000L, "After 1 minute"),
    THREE_MIN(180_000L, "After 3 minutes"),
}

enum class StylePreset(val label: String) {
    OPTION_A_EMBER("Option A · Ember Cinema"),
    OPTION_B_HYPERLEGIBLE("Option B · Expanded Hyperlegible"),
    OPTION_C_MANTLE("Option C · Mantle Spotlight"),
    CLASSIC("Classic Top Bar"),
}

data class AppearanceSettings(
    val navLayout: NavLayout,
    val homeLayout: HomeLayout,
    val theme: ThemePreset,
    val font: FontPreset,
    val textScale: TextScalePreset = TextScalePreset.STANDARD,
    val clockWeatherPlacement: ClockWeatherPlacement,
    val idleTimeout: IdleTimeoutPreset = IdleTimeoutPreset.ONE_MIN,
    val weatherLocation: String = "",
    val weatherUnitFahrenheit: Boolean = true,
    val posterMoodWash: Boolean,
) {
    fun withPreset(preset: StylePreset): AppearanceSettings = when (preset) {
        StylePreset.OPTION_A_EMBER -> copy(
            navLayout = NavLayout.LEFT_RAIL_AUTO,
            homeLayout = HomeLayout.SHELVES,
            theme = ThemePreset.EMBER_CINEMA,
            font = FontPreset.PLUS_JAKARTA,
            clockWeatherPlacement = ClockWeatherPlacement.TOP_RIGHT,
            posterMoodWash = true,
        )
        StylePreset.OPTION_B_HYPERLEGIBLE -> copy(
            navLayout = NavLayout.LEFT_RAIL_EXPANDED,
            homeLayout = HomeLayout.SHELVES,
            theme = ThemePreset.WARM_SLATE,
            font = FontPreset.ATKINSON,
            clockWeatherPlacement = ClockWeatherPlacement.RAIL_BOTTOM,
            posterMoodWash = true,
        )
        StylePreset.OPTION_C_MANTLE -> copy(
            navLayout = NavLayout.LEFT_RAIL_MANTLE,
            homeLayout = HomeLayout.MANTLE_SPOTLIGHT,
            theme = ThemePreset.OLED_WARM,
            font = FontPreset.PLUS_JAKARTA,
            clockWeatherPlacement = ClockWeatherPlacement.RAIL_BOTTOM,
            posterMoodWash = true,
        )
        StylePreset.CLASSIC -> copy(
            navLayout = NavLayout.TOP_BAR,
            homeLayout = HomeLayout.SHELVES,
            theme = ThemePreset.CLASSIC_SLATE,
            font = FontPreset.SYSTEM,
            clockWeatherPlacement = ClockWeatherPlacement.TOP_RIGHT,
            posterMoodWash = false,
        )
    }

    /** Returns the preset matching the current visual configuration, or null when customized. */
    fun activePreset(): StylePreset? = StylePreset.entries.firstOrNull { preset ->
        val ref = DEFAULT.withPreset(preset)
        navLayout == ref.navLayout &&
            homeLayout == ref.homeLayout &&
            theme == ref.theme &&
            font == ref.font &&
            clockWeatherPlacement == ref.clockWeatherPlacement &&
            posterMoodWash == ref.posterMoodWash
    }

    companion object {
        val DEFAULT = AppearanceSettings(
            navLayout = NavLayout.LEFT_RAIL_AUTO,
            homeLayout = HomeLayout.SHELVES,
            theme = ThemePreset.EMBER_CINEMA,
            font = FontPreset.PLUS_JAKARTA,
            textScale = TextScalePreset.STANDARD,
            clockWeatherPlacement = ClockWeatherPlacement.TOP_RIGHT,
            idleTimeout = IdleTimeoutPreset.ONE_MIN,
            weatherLocation = "",
            weatherUnitFahrenheit = true,
            posterMoodWash = true,
        )
    }
}

/** Persists [AppearanceSettings] in private SharedPreferences. */
class AppearanceStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): AppearanceSettings {
        val d = AppearanceSettings.DEFAULT
        return AppearanceSettings(
            navLayout = enumOrDefault(prefs.getString(KEY_NAV_LAYOUT, null), d.navLayout),
            homeLayout = enumOrDefault(prefs.getString(KEY_HOME_LAYOUT, null), d.homeLayout),
            theme = enumOrDefault(prefs.getString(KEY_THEME, null), d.theme),
            font = enumOrDefault(prefs.getString(KEY_FONT, null), d.font),
            textScale = enumOrDefault(prefs.getString(KEY_TEXT_SCALE, null), d.textScale),
            clockWeatherPlacement = enumOrDefault(prefs.getString(KEY_CLOCK_WEATHER, null), d.clockWeatherPlacement),
            idleTimeout = enumOrDefault(prefs.getString(KEY_IDLE_TIMEOUT, null), d.idleTimeout),
            weatherLocation = prefs.getString(KEY_WEATHER_LOCATION, d.weatherLocation).orEmpty(),
            weatherUnitFahrenheit = prefs.getBoolean(KEY_WEATHER_FAHRENHEIT, d.weatherUnitFahrenheit),
            posterMoodWash = prefs.getBoolean(KEY_POSTER_MOOD_WASH, d.posterMoodWash),
        )
    }

    fun save(settings: AppearanceSettings) {
        prefs.edit()
            .putString(KEY_NAV_LAYOUT, settings.navLayout.name)
            .putString(KEY_HOME_LAYOUT, settings.homeLayout.name)
            .putString(KEY_THEME, settings.theme.name)
            .putString(KEY_FONT, settings.font.name)
            .putString(KEY_TEXT_SCALE, settings.textScale.name)
            .putString(KEY_CLOCK_WEATHER, settings.clockWeatherPlacement.name)
            .putString(KEY_IDLE_TIMEOUT, settings.idleTimeout.name)
            .putString(KEY_WEATHER_LOCATION, settings.weatherLocation.trim())
            .putBoolean(KEY_WEATHER_FAHRENHEIT, settings.weatherUnitFahrenheit)
            .putBoolean(KEY_POSTER_MOOD_WASH, settings.posterMoodWash)
            .apply()
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, default: T): T =
        if (name == null) default else runCatching { enumValueOf<T>(name) }.getOrDefault(default)

    companion object {
        const val PREFS_NAME = "appearance"
        private const val KEY_NAV_LAYOUT = "nav_layout"
        private const val KEY_HOME_LAYOUT = "home_layout"
        private const val KEY_THEME = "theme"
        private const val KEY_FONT = "font"
        private const val KEY_TEXT_SCALE = "text_scale"
        private const val KEY_CLOCK_WEATHER = "clock_weather"
        private const val KEY_IDLE_TIMEOUT = "idle_timeout"
        private const val KEY_WEATHER_LOCATION = "weather_location"
        private const val KEY_WEATHER_FAHRENHEIT = "weather_fahrenheit"
        private const val KEY_POSTER_MOOD_WASH = "poster_mood_wash"
    }
}
