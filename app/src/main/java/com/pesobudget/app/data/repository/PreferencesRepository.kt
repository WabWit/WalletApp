package com.pesobudget.app.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.pesobudget.app.domain.model.FilterDateRange
import com.pesobudget.app.domain.model.HistoryViewMode
import com.pesobudget.app.domain.model.STATS_DEFAULT_RANGE
import com.pesobudget.app.domain.model.TransactionFilter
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

    /**
     * How History is shown. Read from [HISTORY_VIEW_MODE]; where that was never written the
     * older on/off choice of [HISTORY_EXPANDED] decides, so nobody's setting is lost.
     */
    val historyViewMode: Flow<HistoryViewMode> = preferences.map { stored ->
        HistoryViewMode.entries.find { it.name == stored[HISTORY_VIEW_MODE] }
            ?: if (stored[HISTORY_EXPANDED] == true) HistoryViewMode.EXPANDED else HistoryViewMode.GROUPED
    }.distinctUntilChanged()

    /**
     * Whether History lists every split of a transaction as a row of its own. In the calendar
     * this is the list mode the view returns to, and the one the chosen day's rows use.
     */
    val historyExpanded: Flow<Boolean> = preferences.map { stored ->
        when (HistoryViewMode.entries.find { it.name == stored[HISTORY_VIEW_MODE] }) {
            HistoryViewMode.EXPANDED -> true
            HistoryViewMode.GROUPED -> false
            else -> stored[HISTORY_EXPANDED] ?: false
        }
    }.distinctUntilChanged()

    suspend fun setHistoryViewMode(mode: HistoryViewMode) {
        store.edit {
            it[HISTORY_VIEW_MODE] = mode.name
            if (mode != HistoryViewMode.CALENDAR) it[HISTORY_EXPANDED] = mode == HistoryViewMode.EXPANDED
        }
    }

    suspend fun setHistoryExpanded(expanded: Boolean) {
        setHistoryViewMode(if (expanded) HistoryViewMode.EXPANDED else HistoryViewMode.GROUPED)
    }

    /**
     * What History is narrowed to, search text and date range included, kept across restarts;
     * nothing, any time, until one is chosen. Independent of [statsFilter].
     */
    val historyFilter: Flow<TransactionFilter> =
        preferences.map { TransactionFilter.decode(it[HISTORY_FILTER]) }.distinctUntilChanged()

    suspend fun setHistoryFilter(filter: TransactionFilter) {
        store.edit {
            if (filter.isActive) it[HISTORY_FILTER] = filter.encode() else it.remove(HISTORY_FILTER)
        }
    }

    /**
     * What Statistics is narrowed to, its period included, kept across restarts; This month and
     * no filter until one is chosen. Independent of [historyFilter]. A value saved before the
     * two were one (a filter line without a period, and the period under its own key) is read
     * as the period and filter it was, and written in the new form the next time it is set.
     */
    val statsFilter: Flow<TransactionFilter> =
        preferences.map { readStats(it) }.distinctUntilChanged()

    private fun readStats(stored: Preferences): TransactionFilter {
        val text = stored[STATS_FILTER]
        val legacyRange = stored[STATS_RANGE]?.let { FilterDateRange.of(RangeSelection.decode(it)) }
        val hasRange = text?.split(';')?.any { it.startsWith("r=") } == true
        val default = if (hasRange) STATS_DEFAULT_RANGE else legacyRange ?: STATS_DEFAULT_RANGE
        return TransactionFilter.decode(text, default)
    }

    suspend fun setStatsFilter(filter: TransactionFilter) {
        store.edit { writeStats(it, filter) }
    }

    private fun writeStats(stored: MutablePreferences, filter: TransactionFilter) {
        if (filter.isActiveAgainst(STATS_DEFAULT_RANGE)) {
            stored[STATS_FILTER] = filter.encode(STATS_DEFAULT_RANGE)
        } else {
            stored.remove(STATS_FILTER)
        }
        // The period lives in the filter now.
        stored.remove(STATS_RANGE)
    }

    /** The period Statistics shows, which is part of [statsFilter]; This month until one is chosen. */
    val statsRange: Flow<RangeSelection> =
        statsFilter.map { it.dateRange.selection() ?: RangeSelection.DEFAULT }.distinctUntilChanged()

    /** Changes the period only; an anchor, if one is set, stays in force over it. */
    suspend fun setStatsRange(selection: RangeSelection) {
        store.edit {
            writeStats(it, readStats(it).withRange(FilterDateRange.of(selection)))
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
        val HISTORY_VIEW_MODE = stringPreferencesKey("history_view_mode")
        val STATS_RANGE = stringPreferencesKey("stats_range")
        val STATS_FILTER = stringPreferencesKey("stats_filter")
        val HISTORY_FILTER = stringPreferencesKey("history_filter")
    }
}
