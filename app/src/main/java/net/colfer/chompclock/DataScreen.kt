package net.colfer.chompclock

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private fun dailyValues(metric: String, days: List<LocalDate>, rows: JSONArray, zone: ZoneId): List<Double?> {
    val values = mutableMapOf<LocalDate, Double>()
    val last = mutableMapOf<LocalDate, Long>()
    for (i in 0 until rows.length()) {
        val row = rows.getJSONObject(i)
        if (metric == "Fasting") {
            val start = row.getLong("start")
            val end = start + row.getLong("actual")
            for (day in days) {
                val from = maxOf(start, day.atStartOfDay(zone).toInstant().toEpochMilli())
                val until = minOf(end, day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
                if (until > from) values[day] = (values[day] ?: 0.0) + (until - from) / 60000.0
            }
        } else {
            val at = row.getLong("at")
            val day = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
            if (metric == "Calories" && !row.isNull("calories"))
                values[day] = (values[day] ?: 0.0) + row.getDouble("calories")
            if (metric == "Weight" && at >= (last[day] ?: Long.MIN_VALUE)) {
                values[day] = row.getDouble("kg")
                last[day] = at
            }
        }
    }
    return days.map { values[it] }
}

@Composable
internal fun DataScreen(modifier: Modifier, history: JSONArray, meals: JSONArray, weights: JSONArray, unit: String) {
    var metric by rememberSaveable { mutableStateOf("Fasting") }
    var count by rememberSaveable { mutableIntStateOf(7) }
    var selection by rememberSaveable(count) { mutableIntStateOf(count - 1) }
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val days = remember(today, count) { List(count) { today.minusDays((count - it - 1).toLong()) } }
    val rows = when (metric) { "Fasting" -> history; "Calories" -> meals; else -> weights }
    val values = remember(days, rows, metric, zone) { dailyValues(metric, days, rows, zone) }
    val max = values.filterNotNull().maxOrNull()?.coerceAtLeast(0.01) ?: 1.0
    fun label(value: Double?): String = when {
        value == null -> "No entry"
        metric == "Weight" -> displayWeight(value, unit)
        metric == "Calories" -> String.format(Locale.UK, "%.0f kcal", value)
        else -> value.roundToInt().let { "${it / 60}h ${it % 60}m" }
    }
    val dateFormat = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Text("Data", style = MaterialTheme.typography.headlineLarge) }
        item { Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (m in listOf("Fasting", "Calories", "Weight")) FilterChip(metric == m, { metric = m }, label = { Text(m) })
        } }
        item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (n in listOf(7, 30)) FilterChip(count == n, { count = n }, label = { Text("$n days") })
        } }
        item {
            AppPanel {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(when (metric) {
                    "Fasting" -> "Time fasted per day from finished fasts"
                    "Calories" -> "Logged calories per day"
                    else -> "Last weigh-in each day"
                }, style = MaterialTheme.typography.titleMedium)
                    if (values.all { it == null }) Text("No entries in these $count days.")
                    else key(count) {
                        val scroll = rememberLazyListState(initialFirstVisibleItemIndex = selection)
                        LazyRow(state = scroll) {
                            itemsIndexed(days) { index, day ->
                                val value = values[index]
                                val selected = index == selection
                                Column(Modifier.width(48.dp).selectable(selected = selected) { selection = index }
                                    .semantics { contentDescription = "${day.format(dateFormat)}, ${label(value)}" },
                                    horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(Modifier.height(120.dp), contentAlignment = Alignment.BottomCenter) {
                                        if (value != null) Spacer(Modifier.width(20.dp).height((116 * value / max).toFloat().coerceAtLeast(2f).dp)
                                            .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary))
                                    }
                                    HorizontalDivider()
                                    Text(day.dayOfMonth.toString(), color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        }
                        Text("${days[selection].format(dateFormat)} · ${label(values[selection])}", style = MaterialTheme.typography.titleMedium)
                        Text("Tap a day for details. Swipe to see earlier days.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
