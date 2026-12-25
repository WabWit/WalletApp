package com.pesobudget.app.ui.screens.statistics

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pesobudget.app.domain.period.PeriodLabels
import com.pesobudget.app.domain.period.RangePreset
import java.time.Month
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/** The options of the chooser, in groups. */
private val GROUPS = listOf(
    "Days" to listOf(
        RangePreset.TODAY, RangePreset.YESTERDAY, RangePreset.LAST_7_DAYS, RangePreset.LAST_30_DAYS,
    ),
    "Weeks" to listOf(RangePreset.THIS_WEEK, RangePreset.LAST_WEEK),
    "Months" to listOf(
        RangePreset.THIS_MONTH, RangePreset.LAST_MONTH, RangePreset.LAST_3_MONTHS,
        RangePreset.MONTH_PICKER,
    ),
    "Quarters" to listOf(RangePreset.THIS_QUARTER, RangePreset.LAST_QUARTER),
    "Years" to listOf(RangePreset.THIS_YEAR, RangePreset.LAST_YEAR, RangePreset.YEAR_PICKER),
    "Other" to listOf(RangePreset.CUSTOM),
)

private sealed interface ChooserRow {
    data class Header(val text: String) : ChooserRow
    data class Option(val preset: RangePreset) : ChooserRow
}

private val ROWS: List<ChooserRow> = GROUPS.flatMap { (title, presets) ->
    listOf<ChooserRow>(ChooserRow.Header(title)) + presets.map { ChooserRow.Option(it) }
}

/** Every period option in one list; [onPick] gets the option, including the two pickers. */
@Composable
internal fun PeriodChooserDialog(
    current: RangePreset,
    onPick: (RangePreset) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose period") },
        text = {
            LazyColumn(Modifier.fillMaxWidth().testTag("period_options")) {
                items(ROWS) { row ->
                    when (row) {
                        is ChooserRow.Header -> Text(
                            row.text,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(top = 12.dp, bottom = 4.dp)
                                .semantics { heading() },
                        )
                        is ChooserRow.Option -> Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .selectable(
                                    selected = row.preset == current,
                                    onClick = { onPick(row.preset) },
                                    role = Role.RadioButton,
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = row.preset == current, onClick = null)
                            Text(
                                PeriodLabels.optionName(row.preset),
                                Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Twelve months of one year; picking a month is the whole interaction. */
@Composable
internal fun MonthPickerDialog(
    initial: YearMonth,
    thisYear: Int,
    onPick: (YearMonth) -> Unit,
    onDismiss: () -> Unit,
) {
    var year by rememberSaveable { mutableIntStateOf(initial.year) }
    val locale = Locale.getDefault()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose month") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    IconButton(onClick = { year -= 1 }, enabled = year > MIN_YEAR) {
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Previous year")
                    }
                    Text(
                        "$year",
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                    )
                    IconButton(onClick = { year += 1 }, enabled = year < thisYear + FUTURE_YEARS) {
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Next year")
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    maxItemsInEachRow = 3,
                ) {
                    for (month in Month.entries) {
                        FilterChip(
                            selected = YearMonth.of(year, month) == initial,
                            onClick = { onPick(YearMonth.of(year, month)) },
                            label = { Text(month.getDisplayName(TextStyle.FULL, locale)) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A list of years, newest first; picking one is the whole interaction. */
@Composable
internal fun YearPickerDialog(
    initial: Int,
    thisYear: Int,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val years = (thisYear + FUTURE_YEARS downTo MIN_YEAR).toList()
    val state = rememberLazyListState(
        initialFirstVisibleItemIndex = (years.indexOf(initial) - 2).coerceAtLeast(0),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose year") },
        text = {
            LazyColumn(Modifier.fillMaxWidth().testTag("year_options"), state = state) {
                items(years) { year ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onPick(year) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = year == initial, onClick = null)
                        Text("$year", Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private const val MIN_YEAR = 2000
private const val FUTURE_YEARS = 1
