package com.pesobudget.app.ui.screens.statistics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberBottom
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberStart
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoZoomState
import com.patrykandpatrick.vico.compose.common.ProvideVicoTheme
import com.patrykandpatrick.vico.compose.common.component.rememberLineComponent
import com.patrykandpatrick.vico.compose.common.fill
import com.patrykandpatrick.vico.compose.m3.common.rememberM3VicoTheme
import com.patrykandpatrick.vico.core.cartesian.Zoom
import com.patrykandpatrick.vico.core.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.core.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.core.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.core.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.core.cartesian.data.columnSeries
import com.patrykandpatrick.vico.core.cartesian.layer.ColumnCartesianLayer
import com.pesobudget.app.data.dao.CategoryTotal
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.money.MoneyMask
import com.pesobudget.app.domain.usecase.StatsMath
import com.pesobudget.app.ui.components.AmountText
import com.pesobudget.app.ui.theme.tabularFigures

/**
 * Share per category, with a legend giving names, percentages and amounts. Slices use each
 * category's own colour unless [colors] gives one for each.
 */
@Composable
fun CategoryDonut(categories: List<CategoryTotal>, colors: List<Color>? = null) {
    fun colorOf(index: Int) = colors?.getOrNull(index) ?: Color(categories[index].color)
    val shares = StatsMath.permilleShares(categories.map { it.total })
    val total = categories.sumOf { it.total }
    val largeText = LocalDensity.current.fontScale > 1.3f
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            // The legend below says the same thing in text.
            Canvas(Modifier.size(192.dp)) {
                val width = 36.dp.toPx()
                val arcSize = Size(size.width - width, size.height - width)
                val gap = if (categories.size > 1) 1.5f else 0f
                var start = -90f
                categories.forEachIndexed { index, category ->
                    val sweep = shares[index] * 360f / 1000f
                    if (sweep > 0f) {
                        drawArc(
                            color = colorOf(index),
                            startAngle = start,
                            sweepAngle = (sweep - gap).coerceAtLeast(0.5f),
                            useCenter = false,
                            topLeft = Offset(width / 2, width / 2),
                            size = arcSize,
                            style = Stroke(width),
                        )
                    }
                    start += sweep
                }
            }
            if (!largeText) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Total", style = MaterialTheme.typography.labelMedium)
                    Text(
                        Money.formatAxis(total),
                        style = MaterialTheme.typography.titleMedium.tabularFigures(),
                    )
                }
            }
        }
        categories.forEachIndexed { index, category ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier
                        .size(14.dp)
                        .background(colorOf(index), CircleShape),
                )
                Column(Modifier.weight(1f)) {
                    Text(category.name)
                    Text(
                        StatsMath.formatPermille(shares[index]),
                        style = MaterialTheme.typography.bodySmall.tabularFigures(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                AmountText(category.total)
            }
        }
    }
}

/** A bar chart of peso amounts in centavos, one bar per label. Values must not be empty. */
@Composable
fun AmountBarChart(
    values: List<Long>,
    labels: List<String>,
    maxLabels: Int,
    description: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    val producer = remember { CartesianChartModelProducer() }
    LaunchedEffect(values) {
        producer.runTransaction { columnSeries { series(values) } }
    }
    val xFormatter = remember(labels) {
        // A label can briefly lag behind new data; Vico rejects empty strings.
        CartesianValueFormatter { _, x, _ -> labels.getOrNull(x.toInt()) ?: " " }
    }
    // Read while composing, so hiding balances replaces the axis labels as well.
    val hidden = MoneyMask.isHidden()
    val yFormatter = remember(hidden) {
        CartesianValueFormatter { _, y, _ -> Money.formatAxis(y.toLong()) }
    }
    val spacing = ((labels.size + maxLabels - 1) / maxLabels).coerceAtLeast(1)
    // Many bars shrink to fit the width; a few keep their natural size.
    val zoom = remember { Zoom.min(Zoom.fixed(1f), Zoom.Content) }

    ProvideVicoTheme(rememberM3VicoTheme()) {
        CartesianChartHost(
            chart = rememberCartesianChart(
                rememberColumnCartesianLayer(
                    columnProvider = ColumnCartesianLayer.ColumnProvider.series(
                        rememberLineComponent(fill = fill(color), thickness = 16.dp),
                    ),
                ),
                startAxis = VerticalAxis.rememberStart(valueFormatter = yFormatter),
                bottomAxis = HorizontalAxis.rememberBottom(
                    valueFormatter = xFormatter,
                    itemPlacer = remember(spacing) {
                        HorizontalAxis.ItemPlacer.aligned(spacing = { spacing })
                    },
                ),
            ),
            modelProducer = producer,
            modifier = modifier
                .fillMaxWidth()
                .height(220.dp)
                .semantics { contentDescription = description },
            scrollState = rememberVicoScrollState(scrollEnabled = false),
            zoomState = rememberVicoZoomState(
                zoomEnabled = false,
                initialZoom = zoom,
                minZoom = zoom,
            ),
        )
    }
}
