@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.example.expenses

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.expenses.data.*
import java.time.LocalDate
import java.util.Locale
import androidx.navigation.NavHostController

private val chartColors = listOf(
    Color(0xFF0C3B2E), Color(0xFF6D9773), Color(0xFFBB8A52), Color(0xFF3F6747),
    Color(0xFFA2D0BE), Color(0xFF7F5623), Color(0xFF536878)
)

private fun percent(value: Long, total: Long): String =
    if (total <= 0) "0%" else String.format(Locale.US, "%.0f%%", value.toDouble() * 100 / total)

private data class PeriodChoice(val label: String, val months: Int, val offset: Int = 0)
private val periods = listOf(PeriodChoice("This month", 1), PeriodChoice("Last month", 1, 1),
    PeriodChoice("Last 3 months", 3), PeriodChoice("Last 6 months", 6))

@Composable
fun AnalysisScreen(
    back: () -> Unit, transactions: List<ExpenseTransaction>, categories: List<Category>,
    splits: List<TransactionSplit>, budgets: List<Budget>, salaryDay: Int, nav: NavHostController
) {
    var period by remember { mutableIntStateOf(0) }
    var chart by remember { mutableStateOf("Trend") }
    var line by remember { mutableStateOf(false) }
    val today = LocalDate.now()
    val choice = periods[period]
    val window = remember(today, salaryDay, choice) { analysisWindow(today, salaryDay, choice.months, choice.offset) }
    val report = remember(transactions, categories, splits, budgets, window, today) {
        spendingReport(transactions, categories, splits, budgets, window, today = today)
    }
    Screen("Spending analysis", back, bottomBar = { AppNavigationBar(nav, "analysis") }) {
        Text("Period", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            periods.forEachIndexed { index, p -> FilterChip(period == index, { period = index }, label = { Text(p.label) }) }
        }
        Text("${window.start} to ${window.end.minusDays(1)} · Salary-month periods",
            style = MaterialTheme.typography.bodySmall)
        Card(Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Total spent", color = MaterialTheme.colorScheme.secondaryContainer,
                    style = MaterialTheme.typography.titleMedium)
                Text(money(report.spent), color = MaterialTheme.colorScheme.onPrimaryContainer,
                    style = MaterialTheme.typography.headlineLarge)
                Text("${report.count} spending transactions", color = MaterialTheme.colorScheme.onPrimaryContainer)
                HorizontalDivider(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.24f))
                Text("Received · ${money(report.received)}", color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text("Net flow · ${money(report.received - report.spent)}",
                    color = MaterialTheme.colorScheme.secondaryContainer)
                if (report.previousSpent > 0) {
                    val change = (report.spent.toDouble() - report.previousSpent) * 100 / report.previousSpent
                    val direction = if (change > 0) "higher" else if (change < 0) "lower" else "unchanged"
                    Text(if (direction == "unchanged") "Spending unchanged from the previous comparable period"
                        else "${String.format(Locale.US, "%.0f%%", kotlin.math.abs(change))} $direction than the previous comparable period",
                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                } else Text("Previous comparable period · ${money(report.previousSpent)}",
                    color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
        Text("Explore charts", style = MaterialTheme.typography.titleLarge)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Trend", "Categories", "Payment type", "Merchants", "Budgets").forEach { option ->
                FilterChip(chart == option, { chart = option }, label = { Text(option) })
            }
        }
        when (chart) {
            "Trend" -> {
                Text("Spending over time", style = MaterialTheme.typography.titleLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!line, { line = false }, label = { Text("Bars") })
                    FilterChip(line, { line = true }, label = { Text("Line") })
                }
                if (report.spent == 0L) Text("No spending in this period.")
                else {
                    TrendChart(report.trend, line)
                    Text(if (choice.months == 1) "Daily spending" else "Monthly spending",
                        style = MaterialTheme.typography.bodySmall)
                    val peak = report.trend.maxByOrNull { it.amount }
                    if (peak != null) Text("Highest: ${peak.label} · ${money(peak.amount)}")
                }
            }
            "Categories" -> {
                Text("Spending by category", style = MaterialTheme.typography.titleLarge)
                if (report.categories.isEmpty()) Text("No spending in this period.")
                else {
                    DonutChart(report.categories, report.spent)
                    report.categories.forEachIndexed { index, slice ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.size(14.dp).background(chartColors[index % chartColors.size], CircleShape))
                                Text(slice.label)
                            }
                            Text("${money(slice.amount)} · ${percent(slice.amount, report.spent)}")
                        }
                    }
                }
            }
            "Payment type" -> {
                Text("Spending by payment type", style = MaterialTheme.typography.titleLarge)
                if (report.paymentTypes.isEmpty()) Text("No spending in this period.")
                report.paymentTypes.forEach { SliceBar(it.label, it.amount, report.spent) }
            }
            "Merchants" -> {
                Text("Top merchants", style = MaterialTheme.typography.titleLarge)
                if (report.merchants.isEmpty()) Text("No spending in this period.")
                report.merchants.take(10).forEach { SliceBar(it.label, it.amount, report.spent) }
                Text("Ranked by total spending.", style = MaterialTheme.typography.bodySmall)
            }
            "Budgets" -> {
                Text("Budget usage", style = MaterialTheme.typography.titleLarge)
                if (report.budgets.isEmpty()) Text("Set category limits on the Budgets screen first.")
                report.budgets.forEach { budget ->
                    Text("${budget.name} · ${percent(budget.spent, budget.limit)}")
                    LinearProgressIndicator(progress = {
                        if (budget.limit <= 0) 0f else (budget.spent.toDouble() / budget.limit).toFloat().coerceIn(0f, 1f)
                    }, modifier = Modifier.fillMaxWidth(),
                        color = if (budget.spent >= budget.limit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                    Text("${money(budget.spent)} of ${money(budget.limit)}",
                        style = MaterialTheme.typography.bodySmall)
                }
                Text("Limits repeat each salary month. Historical views use your current limits.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        HorizontalDivider()
        Text("Spending includes debits and excludes transactions marked as transfers. Credits and refunds appear in received. Category splits are included.",
            style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun DonutChart(slices: List<AnalysisSlice>, total: Long) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(Modifier.fillMaxWidth().height(190.dp).semantics {
        contentDescription = "Category distribution. Values are listed below."
    }) {
        val stroke = 32.dp.toPx()
        val diameter = (size.minDimension - stroke).coerceAtLeast(0f)
        val top = Offset((size.width - diameter) / 2, (size.height - diameter) / 2)
        val arcSize = Size(diameter, diameter)
        drawArc(track, 0f, 360f, false, top, arcSize, style = Stroke(stroke))
        var angle = -90f
        slices.forEachIndexed { index, slice ->
            val sweep = if (total > 0) (slice.amount.toDouble() / total * 360).toFloat() else 0f
            drawArc(chartColors[index % chartColors.size], angle, sweep, false, top, arcSize, style = Stroke(stroke))
            angle += sweep
        }
    }
}

@Composable
private fun TrendChart(points: List<TrendPoint>, line: Boolean) {
    val color = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val max = points.maxOfOrNull { it.amount }?.coerceAtLeast(1) ?: 1L
    Canvas(Modifier.fillMaxWidth().height(180.dp).semantics {
        contentDescription = if (line) "Spending trend line chart" else "Spending trend bar chart"
    }) {
        val bottom = size.height - 2.dp.toPx()
        val top = 8.dp.toPx()
        val height = bottom - top
        for (i in 0..4) {
            val y = bottom - height * i / 4
            drawLine(grid, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
        }
        if (points.isNotEmpty()) {
            val step = size.width / points.size
            fun point(i: Int) = Offset(step * (i + 0.5f), bottom - height * (points[i].amount.toDouble() / max).toFloat())
            if (line) {
                val path = Path()
                points.indices.forEach { i ->
                    val p = point(i)
                    if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                }
                drawPath(path, color, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                points.indices.forEach { i -> if (points[i].amount > 0) drawCircle(color, 3.dp.toPx(), point(i)) }
            } else {
                points.indices.forEach { i ->
                    val p = point(i)
                    val width = step * 0.68f
                    if (points[i].amount > 0) drawRoundRect(color, Offset(p.x - width / 2, p.y),
                        Size(width, (bottom - p.y).coerceAtLeast(1f)), CornerRadius(2.dp.toPx()))
                }
            }
        }
    }
    if (points.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(points.first().label, style = MaterialTheme.typography.bodySmall)
        if (points.size > 3) Text(points[points.size / 2].label, style = MaterialTheme.typography.bodySmall)
        Text(points.last().label, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun SliceBar(label: String, amount: Long, total: Long) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("$label · ${money(amount)} · ${percent(amount, total)}")
        LinearProgressIndicator(progress = { if (total <= 0) 0f else (amount.toDouble() / total).toFloat().coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth())
    }
}
