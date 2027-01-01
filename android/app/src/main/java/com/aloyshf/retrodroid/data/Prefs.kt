package com.aloyshf.retrodroid.data

import android.content.Context
import android.content.pm.ActivityInfo
import com.aloyshf.retrodroid.model.SystemInfo
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Local calendar day (yyyy-MM-dd) used for once-per-day UI state. */
fun localDay(): String = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())

class Prefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("retrodroid", Context.MODE_PRIVATE)

    fun optionsJson(core: String): String =
        prefs.getString("options_$core", null) ?: "{}"

    fun option(core: String, key: String, default: String): String =
        runCatching { JSONObject(optionsJson(core)).optString(key, default) }.getOrDefault(default)

    fun setOption(core: String, key: String, value: String) {
        val current = runCatching { JSONObject(optionsJson(core)) }.getOrElse { JSONObject() }
        current.put(key, value)
        prefs.edit().putString("options_$core", current.toString()).apply()
    }

    fun scaling(systemId: String): Scaling =
        Scaling.entries.getOrElse(prefs.getInt("scaling_$systemId", 0)) { Scaling.FIT }

    fun setScaling(systemId: String, scaling: Scaling) {
        prefs.edit().putInt("scaling_$systemId", scaling.ordinal).apply()
    }

    fun gameLayout(): GameLayout =
        GameLayout.entries.getOrElse(prefs.getInt("game_layout", 0)) { GameLayout.LIST }

    fun setGameLayout(layout: GameLayout) {
        prefs.edit().putInt("game_layout", layout.ordinal).apply()
    }

    fun gameSort(): GameSort =
        GameSort.entries.getOrElse(prefs.getInt("game_sort", 0)) { GameSort.NAME }

    fun setGameSort(sort: GameSort) {
        prefs.edit().putInt("game_sort", sort.ordinal).apply()
    }

    fun themeMode(): ThemeMode =
        ThemeMode.entries.getOrElse(prefs.getInt("theme_mode", ThemeMode.DARK.ordinal)) { ThemeMode.DARK }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putInt("theme_mode", mode.ordinal).apply()
    }

    fun language(): AppLanguage =
        AppLanguage.entries.getOrElse(prefs.getInt("language", 0)) { AppLanguage.SYSTEM }

    fun setLanguage(language: AppLanguage) {
        prefs.edit().putInt("language", language.ordinal).apply()
    }

    fun screenOrientation(): ScreenOrientation =
        ScreenOrientation.entries.getOrElse(prefs.getInt("screen_orientation", 0)) { ScreenOrientation.SYSTEM }

    fun setScreenOrientation(orientation: ScreenOrientation) {
        prefs.edit().putInt("screen_orientation", orientation.ordinal).apply()
    }

    fun autoUpdateCheck(): Boolean = prefs.getBoolean("auto_update_check", true)

    fun setAutoUpdateCheck(enabled: Boolean) {
        prefs.edit().putBoolean("auto_update_check", enabled).apply()
    }

    fun showControls(): Boolean = prefs.getBoolean("show_controls", true)

    fun setShowControls(enabled: Boolean) {
        prefs.edit().putBoolean("show_controls", enabled).apply()
    }

    /** Saved on-screen control layout for a system; null groups use the default placement. */
    fun controlLayout(systemId: String): ControlLayout {
        val raw = prefs.getString("control_layout_$systemId", null) ?: return ControlLayout()
        return runCatching {
            val root = JSONObject(raw)
            ControlLayout(
                dpad = decodeControlGroup(root.optJSONObject("dpad")),
                face = decodeControlGroup(root.optJSONObject("face")),
            )
        }.getOrDefault(ControlLayout())
    }

    fun setControlLayout(systemId: String, layout: ControlLayout) {
        val root = JSONObject()
        layout.dpad?.let { root.put("dpad", encodeControlGroup(it)) }
        layout.face?.let { root.put("face", encodeControlGroup(it)) }
        prefs.edit().putString("control_layout_$systemId", root.toString()).apply()
    }

    fun clearControlLayout(systemId: String) {
        prefs.edit().remove("control_layout_$systemId").apply()
    }

    fun lastUpdateCheck(): Long = prefs.getLong("last_update_check", 0L)

    fun setLastUpdateCheck(time: Long) {
        prefs.edit().putLong("last_update_check", time).apply()
    }

    /** Saved system ids of the home screen, empty means the registry order. */
    fun systemOrder(): List<String> =
        prefs.getString("system_order", null)
            ?.split(',')
            ?.filter { it.isNotBlank() }
            .orEmpty()

    fun setSystemOrder(order: List<String>) {
        prefs.edit().putString("system_order", order.joinToString(",")).apply()
    }

    /** Local calendar day on which the daily welcome dialog was last dismissed. */
    fun welcomeShownDate(): String? = prefs.getString("welcome_shown_date", null)

    fun setWelcomeShownDate(day: String) {
        prefs.edit().putString("welcome_shown_date", day).apply()
    }

    fun shouldShowWelcomeToday(): Boolean = welcomeShownDate() != localDay()
}

enum class Scaling {
    FIT,
    STRETCH,
    INTEGER,
}

/** On-screen control layout for one system; null groups keep the default placement. */
data class ControlLayout(
    val dpad: ControlGroupLayout? = null,
    val face: ControlGroupLayout? = null,
)

/** A movable/resizable button group: center in 0..1 of the overlay area and a size multiplier. */
data class ControlGroupLayout(
    val centerX: Float,
    val centerY: Float,
    val scale: Float = 1f,
)

private fun decodeControlGroup(json: JSONObject?): ControlGroupLayout? {
    if (json == null) return null
    return ControlGroupLayout(
        centerX = json.optDouble("x", 0.5).toFloat(),
        centerY = json.optDouble("y", 0.5).toFloat(),
        scale = json.optDouble("scale", 1.0).toFloat(),
    )
}

private fun encodeControlGroup(group: ControlGroupLayout): JSONObject = JSONObject().apply {
    put("x", group.centerX.toDouble())
    put("y", group.centerY.toDouble())
    put("scale", group.scale.toDouble())
}

enum class GameLayout {
    LIST,
    GRID,
}

enum class ThemeMode {
    SYSTEM,
    DARK,
    LIGHT,
}

enum class AppLanguage(val tag: String?) {
    SYSTEM(null),
    CHINESE("zh"),
    ENGLISH("en"),
}

enum class ScreenOrientation(val activityValue: Int) {
    SYSTEM(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED),
    PORTRAIT(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT),
    LANDSCAPE(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE),
    SENSOR(ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR),
    RECOMMENDED(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED),
    ;

    /** Orientation to request; `system` is only available while a game runs. */
    fun resolve(system: SystemInfo?): Int = when (this) {
        RECOMMENDED -> when (system?.orientation) {
            "portrait" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            "landscape" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        else -> activityValue
    }
}
