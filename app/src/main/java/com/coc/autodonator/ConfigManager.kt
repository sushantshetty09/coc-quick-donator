package com.coc.autodonator

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Point
import com.coc.autodonator.models.CalibrationData
import com.coc.autodonator.models.CalibrationPoint
import com.coc.autodonator.models.TroopConfig
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import java.io.File

class ConfigManager(private val context: Context) {

    companion object {
        private const val PREFS_NAME = "coc_donator_prefs"
        private const val KEY_THRESHOLD = "match_threshold"
        private const val KEY_INTERVAL = "capture_interval"
        private const val KEY_JITTER_MIN = "jitter_min"
        private const val KEY_JITTER_MAX = "jitter_max"
        private const val KEY_AUTO_LEAVE_ENABLED = "auto_leave_enabled"
        private const val KEY_AUTO_LEAVE_MINUTES = "auto_leave_minutes"
        private const val KEY_TROOP_LIST = "troop_list"
        private const val KEY_BOT_RUNNING = "bot_running"

        private const val CALIBRATION_FILE = "calibration.json"

        const val DEFAULT_THRESHOLD = 0.75f
        const val DEFAULT_INTERVAL = 300L
        const val DEFAULT_JITTER_MIN = 150L
        const val DEFAULT_JITTER_MAX = 350L
        const val DEFAULT_AUTO_LEAVE_MINUTES = 5
    }

    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson: Gson = GsonBuilder().create()

    // --- Match threshold (0.60 – 0.95) ---
    var matchThreshold: Float
        get() = prefs.getFloat(KEY_THRESHOLD, DEFAULT_THRESHOLD)
        set(v) = prefs.edit().putFloat(KEY_THRESHOLD, v).apply()

    // --- Capture interval ms ---
    var captureIntervalMs: Long
        get() = prefs.getLong(KEY_INTERVAL, DEFAULT_INTERVAL)
        set(v) = prefs.edit().putLong(KEY_INTERVAL, v).apply()

    // --- Jitter ---
    var jitterMinMs: Long
        get() = prefs.getLong(KEY_JITTER_MIN, DEFAULT_JITTER_MIN)
        set(v) = prefs.edit().putLong(KEY_JITTER_MIN, v).apply()

    var jitterMaxMs: Long
        get() = prefs.getLong(KEY_JITTER_MAX, DEFAULT_JITTER_MAX)
        set(v) = prefs.edit().putLong(KEY_JITTER_MAX, v).apply()

    // --- Auto-leave ---
    var autoLeaveEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_LEAVE_ENABLED, false)
        set(v) = prefs.edit().putBoolean(KEY_AUTO_LEAVE_ENABLED, v).apply()

    var autoLeaveMinutes: Int
        get() = prefs.getInt(KEY_AUTO_LEAVE_MINUTES, DEFAULT_AUTO_LEAVE_MINUTES)
        set(v) = prefs.edit().putInt(KEY_AUTO_LEAVE_MINUTES, v).apply()

    // --- Troop list ---
    var troopList: List<TroopConfig>
        get() {
            val json = prefs.getString(KEY_TROOP_LIST, null) ?: return defaultTroopList()
            val type = object : TypeToken<List<TroopConfig>>() {}.type
            return try {
                gson.fromJson(json, type) ?: defaultTroopList()
            } catch (e: Exception) {
                defaultTroopList()
            }
        }
        set(v) = prefs.edit().putString(KEY_TROOP_LIST, gson.toJson(v)).apply()

    private fun defaultTroopList(): List<TroopConfig> = listOf(
        TroopConfig("barbarian", 1, 4, true, 0),
        TroopConfig("archer", 1, 4, true, 1),
        TroopConfig("dragon", 5, 2, true, 2)
    )

    // --- Calibration data (saved to JSON file) ---
    fun saveCalibration(data: CalibrationData) {
        val file = File(context.filesDir, CALIBRATION_FILE)
        file.writeText(gson.toJson(data))
    }

    fun loadCalibration(): CalibrationData? {
        val file = File(context.filesDir, CALIBRATION_FILE)
        if (!file.exists()) return null
        return try {
            gson.fromJson(file.readText(), CalibrationData::class.java)
        } catch (e: Exception) {
            null
        }
    }

    fun isCalibrated(): Boolean {
        val c = loadCalibration() ?: return false
        return c.requestBubble != null && c.donateButton != null && c.clanTab != null
    }

    fun calibrationPointToPoint(cp: CalibrationPoint?): Point? {
        cp ?: return null
        return Point(cp.x, cp.y)
    }

    // --- Reset ---
    fun resetAll() {
        prefs.edit().clear().apply()
        File(context.filesDir, CALIBRATION_FILE).delete()
    }

    // --- Log helpers ---
    private val logEntries = mutableListOf<String>()

    fun addLog(entry: String) {
        logEntries.add(entry)
        if (logEntries.size > 500) logEntries.removeAt(0)
    }

    fun getLog(): List<String> = logEntries.toList()

    fun clearLog() = logEntries.clear()
}
