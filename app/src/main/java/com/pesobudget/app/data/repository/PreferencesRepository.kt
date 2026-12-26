package com.pesobudget.app.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.pesobudget.app.domain.model.StatisticsFilter
import com.pesobudget.app.domain.model.ThemeMode
import com.pesobudget.app.domain.period.RangeSelection
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException

class PreferencesRepository(private val store: DataStore<Preferences>) {
    private val preferences: Flow<Preferences> = store.data.catch { e ->
        if (e is IOException) emit(emptyPreferences()) else throw e
    }

    val onboardingDone: Flow<Boolean> =
        preferences.map { it[ONBOARDING] ?: false }.distinctUntilChanged()

    /** Dark until the user chooses otherwise. */
    val themeMode: Flow<ThemeMode> = preferences.map { stored ->
        ThemeMode.entries.find { it.name == stored[THEME] } ?: ThemeMode.DARK
    }.distinctUntilChanged()

    /** Whether the dashboard leaves out everything but balances to hand, and the latest. */
    val dashboardCompact: Flow<Boolean> =
        preferences.map { it[DASHBOARD_COMPACT] ?: false }.distinctUntilChanged()

    suspend fun setDashboardCompact(compact: Boolean) {
        store.edit { it[DASHBOARD_COMPACT] = compact }
    }

    /** Whether History lists every split of a transaction as a row of its own. */
    val historyExpanded: Flow<Boolean> =
        preferences.map { it[HISTORY_EXPANDED] ?: false }.distinctUntilChanged()

    suspend fun setHistoryExpanded(expanded: Boolean) {
        store.edit { it[HISTORY_EXPANDED] = expanded }
    }

    /** The period Statistics shows, kept across restarts; This month until one is chosen. */
    val statsRange: Flow<RangeSelection> =
        preferences.map { RangeSelection.decode(it[STATS_RANGE]) }.distinctUntilChanged()

    suspend fun setStatsRange(selection: RangeSelection) {
        store.edit { it[STATS_RANGE] = selection.encode() }
    }

    /** What Statistics is narrowed to, kept across restarts; nothing until one is chosen. */
    val statsFilter: Flow<StatisticsFilter> =
        preferences.map { StatisticsFilter.decode(it[STATS_FILTER]) }.distinctUntilChanged()

    suspend fun setStatsFilter(filter: StatisticsFilter) {
        store.edit {
            if (filter.isActive) it[STATS_FILTER] = filter.encode() else it.remove(STATS_FILTER)
        }
    }

    suspend fun setOnboardingDone(done: Boolean) {
        store.edit { it[ONBOARDING] = done }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        store.edit { it[THEME] = mode.name }
    }

    private companion object {
        val ONBOARDING = booleanPreferencesKey("onboarding_done")
        val THEME = stringPreferencesKey("theme_mode")
        val DASHBOARD_COMPACT = booleanPreferencesKey("dashboard_compact")
        val HISTORY_EXPANDED = booleanPreferencesKey("history_expanded")
        val STATS_RANGE = stringPreferencesKey("stats_range")
        val STATS_FILTER = stringPreferencesKey("stats_filter")
    }
}
