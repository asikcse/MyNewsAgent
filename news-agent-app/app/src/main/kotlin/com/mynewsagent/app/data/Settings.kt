package com.mynewsagent.app.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class SettingsState(
    /** Hours between scheduled checks. 0 means only "Check now". */
    val intervalHours: Int = 0,
    val wifiOnly: Boolean = false,
    val notify: Boolean = true,
    val notifyMinPriority: Int = 3,
    val quietHours: Boolean = true,
    val quietFrom: Int = 22,
    val quietTo: Int = 7,
    val excluded: List<String> = emptyList(),
) {
    fun isQuiet(hour: Int): Boolean = quietHours && quietFrom != quietTo &&
        if (quietFrom < quietTo) hour in quietFrom until quietTo else hour >= quietFrom || hour < quietTo
}

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<SettingsState> = _state.asStateFlow()

    fun update(change: (SettingsState) -> SettingsState) {
        _state.update(change)
        val s = _state.value
        prefs.edit {
            putInt("interval", s.intervalHours); putBoolean("wifi", s.wifiOnly); putBoolean("notify", s.notify)
            putInt("minPriority", s.notifyMinPriority); putBoolean("quiet", s.quietHours)
            putInt("quietFrom", s.quietFrom); putInt("quietTo", s.quietTo); putString("excluded", s.excluded.asLines())
        }
    }

    /** True once after each app update, when stored articles deserve a fresh look by the new matching model. */
    fun isNewVersion(version: Long): Boolean {
        if (prefs.getLong("version", 0) == version) return false
        prefs.edit { putLong("version", version) }
        return true
    }

    private fun load(): SettingsState = SettingsState().let { d ->
        SettingsState(
            prefs.getInt("interval", d.intervalHours), prefs.getBoolean("wifi", d.wifiOnly), prefs.getBoolean("notify", d.notify),
            prefs.getInt("minPriority", d.notifyMinPriority), prefs.getBoolean("quiet", d.quietHours),
            prefs.getInt("quietFrom", d.quietFrom), prefs.getInt("quietTo", d.quietTo), prefs.getString("excluded", "")!!.toLines(),
        )
    }
}
