package com.terin.gatepulse.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

enum class UiMode { SYSTEM, LIGHT, DARK }
enum class Language { ENGLISH, VIETNAMESE }
enum class DateFormatPreference { DMY, YMD }

data class SettingsState(
    val uiMode: UiMode = UiMode.SYSTEM,
    val language: Language = Language.ENGLISH,
    val dateFormat: DateFormatPreference = DateFormatPreference.DMY,
    val windowSec: Double = 1.0,
    val hopSec: Double = 0.5,
    val mergeGapSec: Double = 3.0,
    val minEventSec: Double = 0.5,
    val preRollSec: Double = 2.0,
    val postRollSec: Double = 3.0,
    val topN: Int = 50,
    val threshold: Double = -1.0,
)

class AppSettings(private val context: Context) {
    private val uiModeKey = stringPreferencesKey("ui_mode")
    private val languageKey = stringPreferencesKey("language")
    private val dateFormatKey = stringPreferencesKey("date_format")
    private val windowKey = doublePreferencesKey("window_sec")
    private val hopKey = doublePreferencesKey("hop_sec")
    private val mergeKey = doublePreferencesKey("merge_gap_sec")
    private val minEventKey = doublePreferencesKey("min_event_sec")
    private val preRollKey = doublePreferencesKey("pre_roll_sec")
    private val postRollKey = doublePreferencesKey("post_roll_sec")
    private val topNKey = intPreferencesKey("top_n")
    private val thresholdKey = doublePreferencesKey("threshold")

    val state: Flow<SettingsState> = context.dataStore.data.map { prefs ->
        SettingsState(
            uiMode = prefs[uiModeKey]?.let(UiMode::valueOf) ?: UiMode.SYSTEM,
            language = prefs[languageKey]?.let(Language::valueOf) ?: Language.ENGLISH,
            dateFormat = prefs[dateFormatKey]?.let(DateFormatPreference::valueOf) ?: DateFormatPreference.DMY,
            windowSec = prefs[windowKey] ?: 1.0,
            hopSec = prefs[hopKey] ?: 0.5,
            mergeGapSec = prefs[mergeKey] ?: 3.0,
            minEventSec = prefs[minEventKey] ?: 0.5,
            preRollSec = prefs[preRollKey] ?: 2.0,
            postRollSec = prefs[postRollKey] ?: 3.0,
            topN = prefs[topNKey] ?: 50,
            threshold = prefs[thresholdKey] ?: -1.0,
        )
    }

    suspend fun setUiMode(value: UiMode) = context.dataStore.edit { it[uiModeKey] = value.name }
    suspend fun setLanguage(value: Language) = context.dataStore.edit { it[languageKey] = value.name }
    suspend fun setDateFormat(value: DateFormatPreference) = context.dataStore.edit { it[dateFormatKey] = value.name }
    suspend fun setAnalysisDefaults(state: SettingsState) = context.dataStore.edit {
        it[windowKey] = state.windowSec
        it[hopKey] = state.hopSec
        it[mergeKey] = state.mergeGapSec
        it[minEventKey] = state.minEventSec
        it[preRollKey] = state.preRollSec
        it[postRollKey] = state.postRollSec
        it[topNKey] = state.topN
        it[thresholdKey] = state.threshold
    }
}
