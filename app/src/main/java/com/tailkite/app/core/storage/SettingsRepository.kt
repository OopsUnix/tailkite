package com.tailkite.app.core.storage

import android.content.Context
import android.content.SharedPreferences
import com.tailkite.app.model.AppLanguage
import com.tailkite.app.model.RoutePolicy
import com.tailkite.app.model.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsRepository(private val prefs: SharedPreferences) {
    private val _themeMode = MutableStateFlow(loadThemeMode())
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _appLanguage = MutableStateFlow(loadAppLanguage())
    val appLanguage: StateFlow<AppLanguage> = _appLanguage.asStateFlow()

    private val _routePolicy = MutableStateFlow(loadRoutePolicy())
    val routePolicy: StateFlow<RoutePolicy> = _routePolicy.asStateFlow()

    private val _selectedTargetId = MutableStateFlow(prefs.getString(KEY_SELECTED_TARGET_ID, null))
    val selectedTargetId: StateFlow<String?> = _selectedTargetId.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
    }

    fun setAppLanguage(language: AppLanguage) {
        _appLanguage.value = language
        prefs.edit().putString(KEY_APP_LANGUAGE, language.name).apply()
    }

    fun setRoutePolicy(policy: RoutePolicy) {
        _routePolicy.value = policy
        prefs.edit().putString(KEY_ROUTE_POLICY, policy.name).apply()
    }

    fun setSelectedTargetId(deviceId: String?) {
        _selectedTargetId.value = deviceId
        prefs.edit().putString(KEY_SELECTED_TARGET_ID, deviceId).apply()
    }

    private fun loadThemeMode(): ThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)
        return runCatching { ThemeMode.valueOf(raw ?: ThemeMode.SYSTEM.name) }.getOrDefault(ThemeMode.SYSTEM)
    }

    private fun loadAppLanguage(): AppLanguage {
        val raw = prefs.getString(KEY_APP_LANGUAGE, AppLanguage.SYSTEM.name)
        return runCatching { AppLanguage.valueOf(raw ?: AppLanguage.SYSTEM.name) }
            .getOrDefault(AppLanguage.SYSTEM)
    }

    private fun loadRoutePolicy(): RoutePolicy {
        val raw = prefs.getString(KEY_ROUTE_POLICY, RoutePolicy.DIRECT_FIRST.name)
        return runCatching { RoutePolicy.valueOf(raw ?: RoutePolicy.DIRECT_FIRST.name) }
            .getOrDefault(RoutePolicy.DIRECT_FIRST)
    }

    companion object {
        private const val PREF_NAME = "tailkite_settings"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_APP_LANGUAGE = "app_language"
        private const val KEY_ROUTE_POLICY = "route_policy"
        private const val KEY_SELECTED_TARGET_ID = "selected_target_id"

        fun create(context: Context): SettingsRepository {
            return SettingsRepository(context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE))
        }
    }
}
