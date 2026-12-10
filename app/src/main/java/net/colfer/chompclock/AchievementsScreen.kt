package net.colfer.chompclock

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal data class Milestone(val group: String, val title: String, val description: String, val count: Int, val goal: Int) {
    val earned get() = count >= goal
}

private fun dates(rows: JSONArray, key: String, zone: ZoneId): Set<LocalDate> =
    (0 until rows.length()).mapTo(mutableSetOf()) {
        Instant.ofEpochMilli(rows.getJSONObject(it).getLong(key)).atZone(zone).toLocalDate()
    }

internal fun achievements(fasts: JSONArray, meals: JSONArray, weights: JSONArray, zone: ZoneId): List<Milestone> {
    val fastDays = dates(fasts, "start", zone)
    val mealDays = dates(meals, "at", zone)
    val weightDays = dates(weights, "at", zone)
    val allDays = fastDays + mealDays + weightDays
    val mixedDays = allDays.count { day -> listOf(fastDays, mealDays, weightDays).count { day in it } >= 2 }
    val weeks = allDays.map { it.minusDays((it.dayOfWeek.value - 1).toLong()) }.distinct().size
    val months = allDays.distinctBy { java.time.YearMonth.from(it) }.size
    return buildList {
        fun series(group: String, count: Int, goals: List<Int>, titles: List<String>, description: (Int) -> String) {
            goals.zip(titles).forEach { (goal, title) -> add(Milestone(group, title, description(goal), count, goal)) }
        }
        val days = listOf(1, 3, 7, 14, 30, 60)
        series("Fast journal", fastDays.size, days,
            listOf("First page", "Making notes", "Seven starts", "Timekeeper", "Clockwatcher", "Clock archivist")) {
            "Save fasts started on $it distinct ${if (it == 1) "day" else "days"}."
        }
        series("Meal journal", mealDays.size, days,
            listOf("First bite", "Table for three", "Weekly menu", "Kitchen notebook", "Menu collector", "Meal archivist")) {
            "Log food on $it distinct ${if (it == 1) "day" else "days"}."
        }
        series("Weight journal", weightDays.size, listOf(1, 2, 4, 8, 16, 24),
            listOf("First mark", "Two points", "Plot forming", "Trend spotter", "Chart keeper", "Long view")) {
            "Record a weigh-in on $it distinct ${if (it == 1) "day" else "days"}."
        }
        series("Mixed entries", mixedDays, days,
            listOf("Connecting dots", "Double take", "Joined up", "Bigger picture", "Field notes", "Panorama")) {
            "Use at least two journals on $it distinct ${if (it == 1) "day" else "days"}."
        }
        series("Weekly chapters", weeks, listOf(1, 2, 4, 8, 13, 26),
            listOf("Opening week", "Second chapter", "Four corners", "Eight chapters", "Quarterly notes", "Collected works")) {
            "Log an entry in $it different calendar ${if (it == 1) "week" else "weeks"}."
        }
        series("Monthly chapters", months, listOf(1, 2, 3, 6, 9, 12),
            listOf("New calendar", "Page turner", "Three chapters", "Half a volume", "Nine chapters", "Yearbook")) {
            "Log an entry in $it different calendar ${if (it == 1) "month" else "months"}."
        }
    }
}

@Composable
internal fun AchievementsScreen(modifier: Modifier, badges: List<Milestone>, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    var filter by rememberSaveable { mutableStateOf("All") }
    val visible = badges.filter { when (filter) { "Earned" -> it.earned; "In progress" -> !it.earned; else -> true } }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            TextButton(onClick = onBack) { Text("Back to Profile") }
            Text("Achievements", style = MaterialTheme.typography.headlineLarge)
            Text("${badges.count { it.earned }} of ${badges.size} earned from your saved logs.")
        }
        item { Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (option in listOf("All", "Earned", "In progress")) FilterChip(filter == option, { filter = option }, label = { Text(option) })
        } }
        if (visible.isEmpty()) item { Text(if (filter == "Earned") "Add your first journal entry to earn an achievement." else "You’ve earned every achievement.") }
        for ((group, entries) in visible.groupBy { it.group }) {
            item(key = group) { Text(group, style = MaterialTheme.typography.titleLarge) }
            items(entries, key = { it.title }) { badge ->
                AppPanel {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(badge.title, style = MaterialTheme.typography.titleMedium)
                        Text(badge.description)
                        if (badge.earned) Text("✓ Earned", color = MaterialTheme.colorScheme.primary)
                        else {
                            LinearProgressIndicator(progress = { badge.count.toFloat() / badge.goal }, modifier = Modifier.fillMaxWidth())
                            Text("${badge.count} / ${badge.goal}", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}
