package net.colfer.chompclock

import android.os.Bundle
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.WindowCompat
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var notificationAction by mutableIntStateOf(0)

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        if (intent.action == FastNotification.END_FAST) notificationAction++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null && intent?.action == FastNotification.END_FAST) notificationAction++
        val local = getSharedPreferences("chomp_clock", MODE_PRIVATE)
        setContent {
            var theme by remember { mutableStateOf(local.getString("theme", "System") ?: "System") }
            var section by rememberSaveable { mutableStateOf("Fast") }
            var unit by remember { mutableStateOf(local.getString("weight_unit", "kg") ?: "kg") }
            var weights by remember { mutableStateOf(JSONArray(local.getString("weights", "[]") ?: "[]")) }
            var meals by remember { mutableStateOf(JSONArray(local.getString("meals", "[]") ?: "[]")) }
            var calorieGoal by remember { mutableIntStateOf(local.getInt("calorie_goal", 0)) }
            var profileName by remember { mutableStateOf(local.getString("profile_name", "") ?: "") }
            var details by remember { mutableStateOf(ProfileDetails(local.getString("profile_sex", "") ?: "",
                local.getString("profile_height_cm", "") ?: "", local.getString("profile_photo", "") ?: "")) }
            var profileTarget by remember { mutableStateOf(local.getString("profile_target_kg", null)?.toDoubleOrNull()) }
            val context = LocalContext.current
            val amoled = theme == "AMOLED Black"
            val dark = amoled || theme == "Dark" || (theme == "System" && isSystemInDarkTheme())
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            val scheme = if (Build.VERSION.SDK_INT >= 31) {
                if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else if (dark) darkColorScheme() else lightColorScheme()
            val colours = if (amoled) scheme.copy(
                background = Color.Black, surface = Color.Black, surfaceDim = Color.Black,
                surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF0D0D0D),
                surfaceContainer = Color(0xFF101010), surfaceContainerHigh = Color(0xFF161616),
                surfaceContainerHighest = Color(0xFF202020)
            ) else scheme
            MaterialTheme(colorScheme = colours) {
                var start by remember { mutableLongStateOf(local.getLong("start", 0)) }
                var end by remember { mutableLongStateOf(local.getLong("end", 0)) }
                var history by remember { mutableStateOf(JSONArray(local.getString("history", "[]") ?: "[]")) }
                var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
                var pendingImport by remember { mutableStateOf<JSONObject?>(null) }
                var exportStatus by remember { mutableStateOf<String?>(null) }
                val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
                    if (uri != null) {
                        exportStatus = try {
                            val backup = JSONObject()
                                .put("schemaVersion", 1)
                                .put("exportedAtEpochMillis", System.currentTimeMillis())
                                .put("profile", JSONObject().put("name", profileName).put("targetKg", profileTarget ?: JSONObject.NULL)
                                    .put("sex", details.sex).put("heightCm", details.height).put("photo", details.photo))
                                .put("settings", JSONObject().put("appearance", theme).put("weightUnit", unit).put("calorieGoal", calorieGoal))
                                .put("mealHistory", meals)
                                .put("fastingHistory", history)
                                .put("weightHistory", weights)
                                .put("activeFast", if (start == 0L) JSONObject.NULL else JSONObject().put("start", start).put("end", end))
                            val stream = context.contentResolver.openOutputStream(uri)
                                ?: throw java.io.IOException("Could not open the file")
                            stream.bufferedWriter(Charsets.UTF_8).use { it.write(backup.toString(2)) }
                            "Backup saved."
                        } catch (_: Exception) {
                            "Couldn’t save the backup. Try a different folder."
                        }
                    }
                }
                val importBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    if (uri != null) {
                        exportStatus = null
                        try {
                            val stream = context.contentResolver.openInputStream(uri)
                                ?: throw java.io.IOException("Could not read the file")
                            val payload = stream.use { input ->
                                val output = java.io.ByteArrayOutputStream()
                                val buffer = ByteArray(8192)
                                while (true) {
                                    val n = input.read(buffer)
                                    if (n < 0) break
                                    require(output.size() + n <= 4 * 1024 * 1024)
                                    output.write(buffer, 0, n)
                                }
                                output.toString("UTF-8")
                            }
                            pendingImport = validatedBackup(payload)
                        } catch (_: Exception) {
                            exportStatus = "Couldn’t read a valid Chomp Clock backup. No data changed."
                        }
                    }
                }
                pendingImport?.let { backup ->
                    AlertDialog(
                        onDismissRequest = { pendingImport = null },
                        title = { Text("Restore backup?") },
                        text = {
                            Text("Restore " + backup.getJSONArray("fastingHistory").length() + " fasts and " +
                                backup.getJSONArray("weightHistory").length() +
                                " weight entries. This replaces existing logs, profile and settings on this phone.")
                        },
                        dismissButton = { TextButton(onClick = { pendingImport = null }) { Text("Cancel") } },
                        confirmButton = { TextButton(onClick = {
                            val settings = backup.getJSONObject("settings")
                            val profile = backup.getJSONObject("profile")
                            val fast = backup.optJSONObject("activeFast")
                            val timerStart = fast?.getLong("start") ?: 0L
                            val timerEnd = fast?.getLong("end") ?: 0L
                            val newTarget = if (profile.isNull("targetKg")) null else profile.getDouble("targetKg")
                            val newHistory = backup.getJSONArray("fastingHistory")
                            val newWeights = backup.getJSONArray("weightHistory")
                            val newMeals = backup.optJSONArray("mealHistory") ?: JSONArray()
                            val newCalorieGoal = settings.optInt("calorieGoal", 0)
                            val newTheme = settings.getString("appearance")
                            val newUnit = settings.getString("weightUnit")
                            val newDetails = ProfileDetails.from(profile)
                            val newName = profile.getString("name")
                            val changes = local.edit().putString("history", newHistory.toString())
                                .putString("weights", newWeights.toString()).putString("meals", newMeals.toString())
                                .putInt("calorie_goal", newCalorieGoal).putString("theme", newTheme)
                                .putString("weight_unit", newUnit).putString("profile_name", newName)
                                .putLong("start", timerStart).putLong("end", timerEnd)
                            newDetails.write(changes)
                            if (newTarget == null) changes.remove("profile_target_kg")
                            else changes.putString("profile_target_kg", newTarget.toString())
                            changes.apply()
                            history = newHistory
                            weights = newWeights
                            meals = newMeals
                            calorieGoal = newCalorieGoal
                            theme = newTheme
                            unit = newUnit
                            details = newDetails
                            profileName = newName
                            profileTarget = newTarget
                            start = timerStart
                            end = timerEnd
                            now = System.currentTimeMillis()
                            pendingImport = null
                            exportStatus = "Backup restored."
                        }) { Text("Replace with backup") } }
                    )
                }
                var selected by rememberSaveable { mutableIntStateOf(16) }
                var hours by rememberSaveable { mutableStateOf("16") }
                var minutes by rememberSaveable { mutableStateOf("0") }
                var confirm by rememberSaveable { mutableStateOf(false) }
                val duration = if (selected > 0) selected * 3_600_000L else FastMath.duration(hours, minutes)
                val remaining = FastMath.remaining(end, now)
                var handledAction by rememberSaveable { mutableIntStateOf(0) }
                val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                    if (granted && start > 0) FastNotification.show(context, end)
                }
                LaunchedEffect(start, end, remaining > 0) {
                    if (start > 0 && end > start) FastNotification.show(context, end)
                    else FastNotification.cancel(context)
                }
                LaunchedEffect(notificationAction) {
                    if (notificationAction > handledAction) {
                        handledAction = notificationAction
                        if (start > 0) {
                            section = "Fast"
                            confirm = true
                        }
                    }
                }
                LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(500) } }
                fun finish(at: Long) {
                    if (start <= 0) return
                    val next = JSONArray(history.toString())
                    next.put(JSONObject().put("start", start).put("actual", (at-start).coerceAtLeast(0L))
                        .put("target", end-start).put("completed", at >= end))
                    local.edit().putString("history",next.toString()).remove("start").remove("end").apply()
                    history = next
                    start = 0
                    end = 0
                }
                if (confirm && start > 0) {
                    AlertDialog(
                        onDismissRequest = { confirm = false },
                        title = { Text(if (remaining > 0) "End this fast?" else "Save this fast?") },
                        text = { Text("Your elapsed time will be saved in History.") },
                        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Keep going") } },
                        confirmButton = { TextButton(onClick = { finish(System.currentTimeMillis()); confirm = false }) { Text("End fast") } }
                    )
                }
                var deletingFast by rememberSaveable { mutableIntStateOf(-1) }
                if (deletingFast in 0 until history.length()) {
                    val entry = history.getJSONObject(deletingFast)
                    ConfirmEntryDeletion("Delete this fast?", DateFormat.getDateTimeInstance().format(Date(entry.getLong("start"))) +
                        " · " + clock(entry.getLong("actual")), onCancel = { deletingFast = -1 }) {
                        val next = JSONArray(history.toString())
                        next.remove(deletingFast)
                        local.edit().putString("history", next.toString()).apply()
                        history = next
                        deletingFast = -1
                    }
                }
                Scaffold(
                    bottomBar = {
                        NavigationBar {
                            for ((label, iconRes) in listOf(
                                "Fast" to R.drawable.nav_fast,
                                "Meals" to R.drawable.nav_meals,
                                "Data" to R.drawable.nav_data,
                                "Profile" to R.drawable.nav_profile,
                                "Settings" to R.drawable.nav_settings
                            )) {
                                NavigationBarItem(
                                    selected = section == label || (label == "Profile" && (section == "Weight" || section == "Achievements")),
                                    onClick = { section = label },
                                    icon = { Icon(painterResource(iconRes), contentDescription = null) },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                ) { insets ->
                    val badges = remember(history, meals, weights, java.time.ZoneId.systemDefault()) {
                        achievements(history, meals, weights, java.time.ZoneId.systemDefault())
                    }
                    when (section) {
                        "Achievements" -> AchievementsScreen(Modifier.padding(insets), badges) { section = "Profile" }
                        "Meals" -> MealsScreen(Modifier.padding(insets), meals, calorieGoal, onChange = { next ->
                            meals = next
                            local.edit().putString("meals", next.toString()).apply()
                        }, onGoal = { next ->
                            calorieGoal = next
                            local.edit().putInt("calorie_goal", next).apply()
                        })
                        "Data" -> DataScreen(Modifier.padding(insets), history, meals, weights, unit)
                        "Weight" -> WeightScreen(Modifier.padding(insets), unit, weights, onBack = { section = "Profile" }) { next ->
                            weights = next
                            local.edit().putString("weights", next.toString()).apply()
                        }
                        "Profile" -> ProfileScreen(
                            Modifier.padding(insets), unit, profileName, profileTarget, details,
                            latest = if (weights.length() == 0) null else weights.getJSONObject(weights.length()-1).getDouble("kg"),
                            badges = badges, onAchievements = { section = "Achievements" },
                            onLogWeight = { section = "Weight" },
                            onSave = { name, target, nextDetails ->
                                details = nextDetails
                                profileName = name
                                profileTarget = target
                                val changes = local.edit().putString("profile_name", name)
                                nextDetails.write(changes)
                                if (target == null) changes.remove("profile_target_kg") else changes.putString("profile_target_kg", target.toString())
                                changes.apply()
                            })
                        "Settings" -> SettingsScreen(Modifier.padding(insets), theme, unit,
                            onTheme = { theme = it; local.edit().putString("theme", it).apply() },
                            onUnit = { unit = it; local.edit().putString("weight_unit", it).apply() },
                            onExport = {
                                exportStatus = null
                                val date = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.UK).format(Date())
                                try { export.launch("chomp-clock-backup-$date.json") }
                                catch (_: Exception) { exportStatus = "Couldn’t open the file picker." }
                            },
                            onImport = {
                                exportStatus = null
                                try { importBackup.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
                                catch (_: Exception) { exportStatus = "Couldn’t open the file picker." }
                            },
                            exportStatus = exportStatus,
                            onReset = {
                                local.edit().clear().apply()
                                FastNotification.cancel(context)
                                startActivity(android.content.Intent(this@MainActivity, MainActivity::class.java).apply {
                                    flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK
                                })
                            })
                        else -> LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(insets),
                        contentPadding = PaddingValues(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        item {
                            val hour = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault()).hour
                            val greeting = when (hour) {
                                in 5..11 -> "Good morning"
                                in 12..17 -> "Good afternoon"
                                in 18..21 -> "Good evening"
                                else -> "Good night"
                            }
                            Text(if (profileName.isBlank()) greeting else "$greeting, $profileName",
                                style = MaterialTheme.typography.headlineLarge)
                            Text("Chomp Clock • Private on this phone", style = MaterialTheme.typography.bodyMedium)
                        }
                        item {
                            AppPanel {
                                Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(if(start == 0L) "Fasting timer" else if(remaining > 0) "Time remaining" else "Target reached",
                                        style = MaterialTheme.typography.titleMedium)
                                    Spacer(Modifier.height(12.dp))
                                    Box(Modifier.size(184.dp), contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator(
                                            progress = { FastMath.progress(start,end,now) },
                                            modifier = Modifier.fillMaxSize(),
                                            strokeWidth = 9.dp,
                                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                                        )
                                        Text(clock(if (start == 0L) duration else remaining), style = MaterialTheme.typography.headlineMedium)
                                    }
                                    if (start != 0L) {
                                        Spacer(Modifier.height(12.dp))
                                        Text("Target: " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(end)))
                                    }
                                }
                            }
                        }
                        if (start == 0L) {
                            item {
                                Text("Duration", style = MaterialTheme.typography.titleMedium)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    for (preset in listOf(14,16,18,0)) {
                                        FilterChip(selected == preset, { selected = preset }, label = { Text(if(preset == 0) "Custom" else "$preset:${24-preset}") })
                                    }
                                }
                                if (selected == 0) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(hours, { hours = it }, Modifier.weight(1f), label = { Text("Hours") }, singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                                    OutlinedTextField(minutes, { minutes = it }, Modifier.weight(1f), label = { Text("Minutes") }, singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                                }
                            }
                        }
                        item {
                            Button(modifier = Modifier.fillMaxWidth(), enabled = start > 0 || duration > 0, onClick = {
                                if(start > 0) {
                                    if (remaining > 0) confirm = true else finish(System.currentTimeMillis())
                                } else {
                                    now = System.currentTimeMillis()
                                    start = now
                                    end = now + duration
                                    local.edit().putLong("start",start).putLong("end",end).apply()
                                    if (Build.VERSION.SDK_INT >= 33 && !FastNotification.permitted(context)
                                        && !local.getBoolean("asked_notifications", false)) {
                                        local.edit().putBoolean("asked_notifications", true).apply()
                                        askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                }
                            }) { Text(if(start == 0L) "Start fast" else if(remaining > 0) "End fast" else "Save fast") }
                        }
                        item {
                            Text("History", style = MaterialTheme.typography.titleLarge)
                            if (history.length() == 0) Text("Your saved fasts will appear here.")
                        }
                        items((0 until history.length()).reversed().toList()) { i ->
                            val entry = history.getJSONObject(i)
                            AppPanel {
                                Column(Modifier.padding(14.dp)) {
                                    Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(entry.getLong("start"))))
                                    Text(clock(entry.getLong("actual")) + " / " + clock(entry.getLong("target")) +
                                        if (entry.getBoolean("completed")) "  •  Target reached" else "  •  Ended early")
                                    DeleteEntryButton { deletingFast = i }
                                }
                            }
                        }
                        }
                    }
                }
            }
        }
    }
}

private fun clock(ms: Long): String {
    val seconds = (ms + 999L) / 1000L
    return String.format(Locale.UK, "%02d:%02d:%02d", seconds / 3600L, (seconds / 60L) % 60L, seconds % 60L)
}

@Composable
private fun SettingsScreen(
    modifier: Modifier, theme: String, unit: String, onTheme: (String) -> Unit, onUnit: (String) -> Unit,
    onExport: () -> Unit, onImport: () -> Unit, exportStatus: String?, onReset: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset Chomp Clock?") },
            text = { Text("This ends any active fast, deletes your fasting, meal and weight history, removes your profile and photo, and restores default settings. To keep a copy, cancel and export a backup first.") },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
            confirmButton = {
                Button(onClick = { confirmReset = false; onReset() },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError)) {
                    Text("Reset app")
                }
            }
        )
    }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text("Settings", modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                style = MaterialTheme.typography.headlineLarge)
        }
        item {
            SettingsCard("Appearance", R.drawable.nav_settings) {
                val themes = listOf("System", "Light", "Dark", "AMOLED Black")
                for (pair in themes.chunked(2)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { option ->
                            val selected = theme == option
                            Surface(onClick = { onTheme(option) }, modifier = Modifier.weight(1f)
                                .semantics { this.selected = selected }, shape = MaterialTheme.shapes.medium,
                                color = if (selected) colors.secondaryContainer else colors.surface,
                                border = androidx.compose.foundation.BorderStroke(if (selected) 2.dp else 1.dp,
                                    if (selected) colors.primary else colors.outlineVariant)) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    val swatch = when (option) {
                                        "Light" -> Color(0xFFF7F5EE)
                                        "Dark" -> Color(0xFF35353D)
                                        "AMOLED Black" -> Color.Black
                                        else -> colors.primaryContainer
                                    }
                                    Surface(Modifier.fillMaxWidth().height(20.dp), shape = MaterialTheme.shapes.small,
                                        color = swatch, border = androidx.compose.foundation.BorderStroke(1.dp, colors.outlineVariant)) {}
                                    Text(option, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
            }
        }
        item {
            SettingsCard("Weight units", R.drawable.nav_weight) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (option in listOf("kg", "lb", "st + lb")) {
                        FilterChip(unit == option, { onUnit(option) }, label = { Text(option) })
                    }
                }
            }
        }
        item { SettingsCard("App updates", R.drawable.settings_update) { UpdateSection() } }
        item {
            SettingsCard("Backup", R.drawable.settings_backup) {
                Text("Export or restore your logs and profile. The JSON backup contains unencrypted personal data.",
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                FilledTonalButton(onClick = onExport, modifier = Modifier.fillMaxWidth()) { Text("Export backup") }
                OutlinedButton(onClick = onImport, modifier = Modifier.fillMaxWidth()) { Text("Import backup") }
                exportStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
        item {
            Surface(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
                color = colors.surfaceContainerLow, border = androidx.compose.foundation.BorderStroke(1.dp, colors.error)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Danger zone", style = MaterialTheme.typography.titleLarge, color = colors.error)
                    Text("Erase local data and restore default settings.", style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = { confirmReset = true },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error)) { Text("Reset app") }
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(title: String, icon: Int, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    AppPanel {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(bottom = 4.dp)) {
                Surface(shape = CircleShape, color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
                    Icon(painterResource(icon), contentDescription = null, modifier = Modifier.padding(9.dp).size(20.dp))
                }
                Text(title, style = MaterialTheme.typography.titleLarge)
            }
            content()
        }
    }
}

internal fun displayWeight(kg: Double, unit: String): String = when(unit) {
    "lb" -> String.format(Locale.UK, "%.1f lb", WeightUnits.kgToPounds(kg))
    "st + lb" -> {
        val p = WeightUnits.stoneDisplayTenthsOfPound(kg)
        String.format(Locale.UK, "%d st %.1f lb", p / 140, (p % 140) / 10.0)
    }
    else -> String.format(Locale.UK, "%.1f kg", kg)
}

@Composable
private fun WeightScreen(modifier: Modifier, unit: String, records: JSONArray, onBack: () -> Unit, onSave: (JSONArray) -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onBack)
    var primary by rememberSaveable(unit) { mutableStateOf("") }
    var secondary by rememberSaveable(unit) { mutableStateOf("") }
    var editing by rememberSaveable(unit) { mutableIntStateOf(-1) }
    var deleting by rememberSaveable { mutableIntStateOf(-1) }
    fun loadEntry(index: Int) {
        val kg = records.getJSONObject(index).getDouble("kg")
        when (unit) {
            "st + lb" -> {
                val tenths = WeightUnits.stoneDisplayTenthsOfPound(kg)
                primary = (tenths / 140).toString()
                secondary = ((tenths % 140) / 10.0).toString()
            }
            "lb" -> primary = WeightUnits.kgToPounds(kg).toString()
            else -> primary = kg.toString()
        }
        editing = index
    }
    val kg = try {
        when (unit) {
            "st + lb" -> WeightUnits.stoneToKg(primary.trim().toInt(), secondary.trim().ifEmpty { "0" }.toDouble())
            "lb" -> WeightUnits.poundsToKg(primary.trim().toDouble())
            else -> primary.trim().toDouble()
        }.takeIf { it.isFinite() && it > 0 }
    } catch (_: IllegalArgumentException) { null }
    if (deleting in 0 until records.length()) {
        val entry = records.getJSONObject(deleting)
        ConfirmEntryDeletion("Delete this weigh-in?", displayWeight(entry.getDouble("kg"), unit) + " · " + DateFormat.getDateTimeInstance().format(Date(entry.getLong("at"))), onCancel = { deleting = -1 }) {
            val next = JSONArray(records.toString())
            next.remove(deleting)
            onSave(next)
            deleting = -1
            editing = -1
            primary = ""
            secondary = ""
        }
    }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            TextButton(onClick = onBack) { Text("Back to Profile") }
            Text("Weight", style = MaterialTheme.typography.headlineLarge)
            Text("Entries stay on this device. Change units in Settings.")
        }
        item {
            AppPanel {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (editing >= 0) "Edit entry" else "Log weight", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(primary, { primary = it }, Modifier.weight(1f),
                            label = { Text(if (unit == "st + lb") "Stone" else unit) }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = if (unit == "st + lb") KeyboardType.Number else KeyboardType.Decimal))
                        if (unit == "st + lb") {
                            OutlinedTextField(secondary, { secondary = it }, Modifier.weight(1f),
                                label = { Text("Pounds") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                        }
                    }
                    if (unit == "st + lb") Text("Enter 0 to under 14 pounds.", style = MaterialTheme.typography.bodySmall)
                    Button(enabled = kg != null, onClick = {
                        val mass = kg ?: return@Button
                        val next = JSONArray(records.toString())
                        val date = if (editing >= 0) records.getJSONObject(editing).getLong("at") else System.currentTimeMillis()
                        val record = JSONObject().put("kg",mass).put("at",date)
                        if (editing >= 0) next.put(editing, record) else next.put(record)
                        onSave(next)
                        primary = ""
                        secondary = ""
                        editing = -1
                    }) { Text("Save weight") }
                    if (editing >= 0) TextButton(onClick = { editing = -1; primary = ""; secondary = "" }) { Text("Cancel edit") }
                }
            }
        }
        if (records.length() > 1) item {
            val recent = (maxOf(0, records.length()-30) until records.length()).map { records.getJSONObject(it).getDouble("kg") }
            val low = recent.min()
            val span = (recent.max() - low).coerceAtLeast(0.1)
            val tint = MaterialTheme.colorScheme.primary
            Text("Recent trend", style = MaterialTheme.typography.titleMedium)
            Canvas(Modifier.fillMaxWidth().height(100.dp).padding(vertical = 8.dp)) {
                val dots = recent.mapIndexed { i, value ->
                    Offset(5.dp.toPx() + (size.width-10.dp.toPx()) * i/(recent.size-1),
                        size.height - ((value-low)/span).toFloat() * size.height)
                }
                dots.zipWithNext().forEach { (a,b) -> drawLine(tint,a,b,strokeWidth=2.dp.toPx()) }
                dots.forEach { drawCircle(tint,radius=3.dp.toPx(),center=it) }
            }
        }
        item { Text("History", style = MaterialTheme.typography.titleLarge) }
        if (records.length() == 0) item { Text("No weights logged yet.") }
        items((0 until records.length()).reversed().toList()) { index ->
            val record = records.getJSONObject(index)
            AppPanel {
                Column(Modifier.padding(14.dp)) {
                    Text(displayWeight(record.getDouble("kg"),unit), style = MaterialTheme.typography.titleMedium)
                    Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT).format(Date(record.getLong("at"))))
                    Row {
                        TextButton(onClick = { loadEntry(index) }) { Text("Edit") }
                        DeleteEntryButton { deleting = index }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileScreen(
    modifier: Modifier, unit: String, savedName: String, targetKg: Double?, details: ProfileDetails, latest: Double?,
    badges: List<Milestone>, onAchievements: () -> Unit, onLogWeight: () -> Unit, onSave: (String, Double?, ProfileDetails) -> Unit
) {
    var name by rememberSaveable(savedName) { mutableStateOf(savedName) }
    val tenths = targetKg?.let { WeightUnits.stoneDisplayTenthsOfPound(it) }
    var amount by rememberSaveable(unit, targetKg) {
        mutableStateOf(when {
            targetKg == null -> ""
            unit == "st + lb" -> (tenths!! / 140).toString()
            unit == "lb" -> WeightUnits.kgToPounds(targetKg).toString()
            else -> targetKg.toString()
        })
    }
    var pounds by rememberSaveable(unit, targetKg) {
        mutableStateOf(if (unit == "st + lb" && tenths != null) ((tenths % 140) / 10.0).toString() else "")
    }
    var saved by rememberSaveable { mutableStateOf(false) }
    var sex by rememberSaveable(details.sex) { mutableStateOf(details.sex) }
    var height by rememberSaveable(details.height) { mutableStateOf(details.height) }
    var photo by rememberSaveable(details.photo) { mutableStateOf(details.photo) }
    var error by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            loading = true
            error = ""
            try {
                photo = withContext(Dispatchers.IO) { profileThumbnail(context, uri) }
                saved = false
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { error = "Couldn’t open that photo. Try another image." }
            finally { loading = false }
        }
    }
    val portrait = remember(photo) { decodePortrait(photo)?.asImageBitmap() }
    val heightValid = validHeight(height.trim())
    val empty = amount.isBlank() && (unit != "st + lb" || pounds.isBlank())
    val target = try {
        when (unit) {
            "st + lb" -> WeightUnits.stoneToKg(amount.trim().ifEmpty { "0" }.toInt(), pounds.trim().ifEmpty { "0" }.toDouble())
            "lb" -> WeightUnits.poundsToKg(amount.trim().toDouble())
            else -> amount.trim().toDouble()
        }.takeIf { it.isFinite() && it > 0 }
    } catch (_: IllegalArgumentException) { null }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text("Profile", style = MaterialTheme.typography.headlineLarge)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                    Box(Modifier.size(80.dp), contentAlignment = Alignment.Center) {
                        if (portrait != null) Image(portrait, "Profile photo", Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
                        else Text(name.trim().take(1).uppercase().ifEmpty { "•" }, style = MaterialTheme.typography.headlineMedium)
                    }
                }
                Column {
                    OutlinedButton(onClick = { picker.launch("image/*") }, enabled = !loading) {
                        Text(if (loading) "Loading…" else if (photo.isEmpty()) "Choose photo" else "Change photo")
                    }
                    if (photo.isNotEmpty()) TextButton(onClick = { photo = ""; saved = false }, enabled = !loading) { Text("Remove photo") }
                }
            }
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        }
        item {
            AppPanel {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Achievements", style = MaterialTheme.typography.titleLarge)
                    Text("${badges.count { it.earned }} of ${badges.size} earned")
                    OutlinedButton(onClick = onAchievements) { Text("View achievements") }
                }
            }
        }
        item {
            AppPanel {
                Column(Modifier.padding(16.dp)) {
                    Text("Latest weight", style = MaterialTheme.typography.titleMedium)
                    Text(latest?.let { displayWeight(it, unit) } ?: "No entries yet.")
                    TextButton(onClick = onLogWeight) { Text("Weight log and history") }
                }
            }
        }
        item {
            OutlinedTextField(name, { if (it.length <= 80) name = it; saved = false },
                Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
        }
        item {
            Text("Sex (optional)", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (option in listOf("Male", "Female")) FilterChip(selected = sex == option,
                    onClick = { sex = if (sex == option) "" else option; saved = false }, label = { Text(option) })
            }
        }
        item {
            OutlinedTextField(height, { height = it; saved = false }, Modifier.fillMaxWidth(),
                label = { Text("Height (cm)") }, singleLine = true, isError = !heightValid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            if (!heightValid) Text("Enter a positive height in centimetres.", color = MaterialTheme.colorScheme.error)
        }
        item {
            Text("Target weight (optional)", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(amount, { amount = it; saved = false }, Modifier.weight(1f),
                    label = { Text(if (unit == "st + lb") "Stone" else unit) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = if (unit == "st + lb") KeyboardType.Number else KeyboardType.Decimal))
                if (unit == "st + lb") OutlinedTextField(pounds, { pounds = it; saved = false },
                    Modifier.weight(1f), label = { Text("Pounds") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            }
            if (!empty && target == null) Text(
                if (unit == "st + lb") "Enter a positive weight with fewer than 14 pounds." else "Enter a positive weight.",
                color = MaterialTheme.colorScheme.error)
            if (targetKg != null) TextButton(onClick = { amount = ""; pounds = ""; saved = false }) { Text("Clear target") }
            Button(enabled = !loading && heightValid && (empty || target != null), onClick = {
                onSave(name.trim(), if (empty) null else target, ProfileDetails(sex, height.trim(), photo))
                saved = true
            }) { Text("Save profile") }
            if (saved) Text("Profile saved.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

private data class ProfileDetails(val sex: String, val height: String, val photo: String) {
    fun write(editor: android.content.SharedPreferences.Editor) {
        editor.putString("profile_sex", sex).putString("profile_height_cm", height).putString("profile_photo", photo)
    }
    companion object {
        fun from(json: JSONObject) = ProfileDetails(json.optString("sex"), json.optString("heightCm"), json.optString("photo"))
    }
}

private fun validHeight(value: String) = value.isEmpty() || value.replace(',', '.').toDoubleOrNull()?.let { it.isFinite() && it > 0 } == true

private fun decodePortrait(data: String): Bitmap? {
    if (data.isEmpty() || data.length > 180000) return null
    val bytes = Base64.decode(data, Base64.DEFAULT)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth !in 1..256 || bounds.outHeight !in 1..256) return null
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
}

private fun profileThumbnail(context: android.content.Context, uri: android.net.Uri): String {
    val resolver = context.contentResolver
    val thumb = if (Build.VERSION.SDK_INT >= 29) {
        resolver.loadThumbnail(uri, android.util.Size(256, 256), null)
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        require(bounds.outWidth > 0 && bounds.outHeight > 0)
        val options = BitmapFactory.Options()
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 512) sample *= 2
        options.inSampleSize = sample
        requireNotNull(resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) })
    }
    val side = minOf(thumb.width, thumb.height)
    val square = Bitmap.createBitmap(thumb, (thumb.width - side) / 2, (thumb.height - side) / 2, side, side)
    val size = minOf(side, 256)
    val scaled = Bitmap.createScaledBitmap(square, size, size, true)
    return java.io.ByteArrayOutputStream().use {
        check(scaled.compress(Bitmap.CompressFormat.JPEG, 85, it))
        Base64.encodeToString(it.toByteArray(), Base64.NO_WRAP)
    }
}

private fun validatedBackup(payload: String): JSONObject {
    val backup = JSONObject(payload)
    require(backup.getInt("schemaVersion") == 1)
    val profile = backup.getJSONObject("profile")
    require(profile.getString("name").length <= 80)
    val details = ProfileDetails.from(profile)
    require(details.sex in listOf("", "Male", "Female") && validHeight(details.height))
    require(details.photo.isEmpty() || decodePortrait(details.photo) != null)
    require(profile.has("targetKg"))
    if (!profile.isNull("targetKg")) require(profile.getDouble("targetKg").let { it.isFinite() && it > 0 })
    val settings = backup.getJSONObject("settings")
    require(settings.getString("appearance") in listOf("System", "Light", "Dark", "AMOLED Black"))
    require(settings.getString("weightUnit") in listOf("kg", "lb", "st + lb"))
    val history = backup.getJSONArray("fastingHistory")
    for (i in 0 until history.length()) {
        val row = history.getJSONObject(i)
        require(row.getLong("start") > 0 && row.getLong("actual") >= 0 && row.getLong("target") > 0)
        row.getBoolean("completed")
    }
    val weights = backup.getJSONArray("weightHistory")
    for (i in 0 until weights.length()) {
        val row = weights.getJSONObject(i)
        require(row.getLong("at") > 0 && row.getDouble("kg").let { it.isFinite() && it > 0 })
    }
    if (settings.has("calorieGoal")) require(settings.getInt("calorieGoal") >= 0)
    if (backup.has("mealHistory")) {
        val meals = backup.getJSONArray("mealHistory")
        for (i in 0 until meals.length()) {
            val row = meals.getJSONObject(i)
            require(row.getLong("at") > 0 && row.getString("name").length in 1..160)
            require(row.has("calories"))
            if (!row.isNull("calories")) require(row.getDouble("calories").let { it.isFinite() && it >= 0 })
        }
    }
    require(backup.has("activeFast"))
    if (!backup.isNull("activeFast")) {
        val fast = backup.getJSONObject("activeFast")
        require(fast.getLong("start") > 0 && fast.getLong("end") > fast.getLong("start"))
    }
    return backup
}
