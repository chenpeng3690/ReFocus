package com.refocus.app.data

import android.content.Context
import android.content.SharedPreferences

class SettingsStore(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("refocus_settings", Context.MODE_PRIVATE)

    fun read(): AppSettings = AppSettings(
        earlyUnfreezeMode = runCatching {
            EarlyUnfreezeMode.valueOf(sp.getString(KEY_MODE, EarlyUnfreezeMode.ANYTIME.name)!!)
        }.getOrDefault(EarlyUnfreezeMode.ANYTIME),
        delayMinutes = sp.getInt(KEY_DELAY, 1).coerceIn(1, 60),
        prelockOnWarning = sp.getBoolean(KEY_PRELOCK, true),
        unfreezeNotify = sp.getBoolean(KEY_UNFREEZE_NOTIFY, true),
        themeMode = runCatching {
            ThemeMode.valueOf(sp.getString(KEY_THEME, ThemeMode.SYSTEM.name)!!)
        }.getOrDefault(ThemeMode.SYSTEM),
        backendPref = runCatching {
            BackendPref.valueOf(sp.getString(KEY_BACKEND, BackendPref.AUTO.name)!!)
        }.getOrDefault(BackendPref.AUTO),
        onboardingDone = sp.getBoolean(KEY_ONBOARDING, false),
        freezeConfirmShown = sp.getBoolean(KEY_CONFIRM_SHOWN, false),
        lastUsageMinutes = sp.getInt(KEY_LAST_USAGE, 15),
        lastFreezeMinutes = sp.getInt(KEY_LAST_FREEZE, 20),
        lastFreezeListId = sp.getLong(KEY_LAST_FREEZE_LIST, 0L)
    )

    fun setEarlyUnfreezeMode(mode: EarlyUnfreezeMode) = sp.edit().putString(KEY_MODE, mode.name).apply()
    fun setDelayMinutes(minutes: Int) = sp.edit().putInt(KEY_DELAY, minutes.coerceIn(1, 60)).apply()
    fun setPrelock(enabled: Boolean) = sp.edit().putBoolean(KEY_PRELOCK, enabled).apply()
    fun setUnfreezeNotify(enabled: Boolean) = sp.edit().putBoolean(KEY_UNFREEZE_NOTIFY, enabled).apply()
    fun setThemeMode(mode: ThemeMode) = sp.edit().putString(KEY_THEME, mode.name).apply()
    fun setBackendPref(pref: BackendPref) = sp.edit().putString(KEY_BACKEND, pref.name).apply()
    fun setOnboardingDone(done: Boolean) = sp.edit().putBoolean(KEY_ONBOARDING, done).apply()
    fun setFreezeConfirmShown(shown: Boolean) = sp.edit().putBoolean(KEY_CONFIRM_SHOWN, shown).apply()
    fun setLastUsageMinutes(minutes: Int) = sp.edit().putInt(KEY_LAST_USAGE, minutes).apply()
    fun setLastFreezeMinutes(minutes: Int) = sp.edit().putInt(KEY_LAST_FREEZE, minutes).apply()
    fun setLastFreezeListId(id: Long) = sp.edit().putLong(KEY_LAST_FREEZE_LIST, id).apply()

    fun setScheduledAlarmCodes(codes: Set<Int>) =
        sp.edit().putStringSet(KEY_ALARM_CODES, codes.map { it.toString() }.toSet()).apply()

    fun scheduledAlarmCodes(): Set<Int> =
        sp.getStringSet(KEY_ALARM_CODES, emptySet()).orEmpty().mapNotNull { it.toIntOrNull() }.toSet()

    companion object {
        private const val KEY_MODE = "early_unfreeze_mode"
        private const val KEY_DELAY = "early_unfreeze_delay_minutes"
        private const val KEY_PRELOCK = "prelock_on_warning"
        private const val KEY_UNFREEZE_NOTIFY = "unfreeze_notify"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_BACKEND = "backend_pref"
        private const val KEY_ONBOARDING = "onboarding_done"
        private const val KEY_CONFIRM_SHOWN = "freeze_confirm_shown"
        private const val KEY_LAST_USAGE = "last_usage_minutes"
        private const val KEY_LAST_FREEZE = "last_freeze_minutes"
        private const val KEY_LAST_FREEZE_LIST = "last_freeze_list_id"
        private const val KEY_ALARM_CODES = "scheduled_alarm_codes"
    }
}
