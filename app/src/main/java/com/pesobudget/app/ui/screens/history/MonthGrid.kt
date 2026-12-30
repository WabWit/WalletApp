package com.pesobudget.app.ui.screens.history

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.period.DateRange
import com.pesobudget.app.ui.components.rememberFormats
import com.pesobudget.app.ui.theme.LocalStatusColors
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** The calendar's weeks always start on Monday, as the date-range presets do. */
internal val CALENDAR_FIRST_DAY = DayOfWeek.MONDAY

/** The tag of the cell of [date], and of the net amount inside it. */
internal fun calendarDayTag(date: LocalDate) = "cal_day_$date"

internal fun calendarNetTag(date: LocalDate) = "cal_net_$date"

/**
 * One month as a grid of days. A day with transactions that match the History filters shows
 * its net in [nets]; a day outside [allowed] (when a date range is set) is greyed and cannot
 * be tapped. [month] is the first day of the month shown.
 */
@Composable
internal fun MonthGrid(
    month: LocalDate,
    nets: Map<LocalDate, Long>,
    allowed: DateRange?,
    selected: LocalDate?,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
    onSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val formats = rememberFormats()
    Column(modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrevious) {
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, contentDescription = "Previous month")
            }
            Text(
                formats.month(month),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .weight(1f)
                    .testTag("cal_month")
                    .semantics { heading() },
            )
            IconButton(onClick = onNext) {
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = "Next month")
            }
            TextButton(onClick = onToday) { Text("Today") }
        }
        Row(Modifier.fillMaxWidth()) {
            for (offset in 0 until 7) {
                val day = CALENDAR_FIRST_DAY.plus(offset.toLong())
                Text(
                    day.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 4.dp)
                        .clearAndSetSemantics { },
                )
            }
        }
        val leading = leadingBlanks(month)
        val cells = leading + month.lengthOfMonth()
        val weeks = (cells + 6) / 7
        for (week in 0 until weeks) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for (column in 0 until 7) {
                    val dayOfMonth = week * 7 + column - leading + 1
                    if (dayOfMonth < 1 || dayOfMonth > month.lengthOfMonth()) {
                        Spacer(Modifier.weight(1f).height(CELL_HEIGHT))
                    } else {
                        val date = month.withDayOfMonth(dayOfMonth)
                        DayCell(
                            date = date,
                            net = nets[date],
                            enabled = allowed == null || date in allowed,
                            isSelected = date == selected,
                            onClick = { onSelect(date) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
        }
    }
}

/** How many empty cells come before the first of [month] in a Monday-first week. */
internal fun leadingBlanks(month: LocalDate): Int =
    (month.dayOfWeek.value - CALENDAR_FIRST_DAY.value + 7) % 7

private val CELL_HEIGHT = 52.dp

@Composable
private fun DayCell(
    date: LocalDate,
    net: Long?,
    enabled: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(8.dp)
    Column(
        modifier
            .height(CELL_HEIGHT)
            .alpha(if (enabled) 1f else 0.38f)
            .background(
                if (isSelected) colors.primaryContainer else colors.surfaceVariant.copy(alpha = 0.35f),
                shape,
            )
            .clickable(enabled = enabled, onClick = onClick)
            .semantics(mergeDescendants = true) { this.selected = isSelected }
            .testTag(calendarDayTag(date))
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "${date.dayOfMonth}",
            style = MaterialTheme.typography.labelMedium,
            color = if (isSelected) colors.onPrimaryContainer else colors.onSurfaceVariant,
        )
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            if (net != null) {
                Text(
                    Money.formatAxis(net),
                    style = MaterialTheme.typography.labelSmall,
                    color = netColor(net, isSelected),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.testTag(calendarNetTag(date)),
                )
            }
        }
    }
}

@Composable
private fun netColor(net: Long, isSelected: Boolean): Color {
    val status = LocalStatusColors.current
    return when {
        net < 0 -> status.negative
        net > 0 -> status.positive
        isSelected -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}
