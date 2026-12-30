package com.aerostrike.sim.engine.storage

import android.content.Context
import com.aerostrike.sim.core.settings.SimSettings

/**
 * Local persistence for SimSettings JSON and Mission/Training star progress.
 */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("aerostrike_prefs_v1", Context.MODE_PRIVATE)

    fun loadSettings(): SimSettings {
        val raw = prefs.getString("settings_json", null) ?: return SimSettings()
        return runCatching { SimSettings.fromJson(raw) }.getOrDefault(SimSettings())
    }

    fun saveSettings(settings: SimSettings) {
        prefs.edit().putString("settings_json", settings.clamped().toJson()).apply()
    }

    fun loadStars(missionId: String): Int = prefs.getInt("stars_$missionId", 0)

    fun saveStarsIfBetter(missionId: String, stars: Int) {
        val prev = loadStars(missionId)
        if (stars > prev) {
            prefs.edit().putInt("stars_$missionId", stars.coerceIn(0, 3)).apply()
        }
    }

    fun clearAllProgress() {
        val ed = prefs.edit()
        for (k in prefs.all.keys) {
            if (k.startsWith("stars_")) ed.remove(k)
        }
        ed.apply()
    }

    fun exportJson(settings: SimSettings): String = settings.clamped().toJson()

    fun importJson(json: String): SimSettings? = runCatching {
        val s = SimSettings.fromJson(json)
        saveSettings(s)
        s
    }.getOrNull()
}
