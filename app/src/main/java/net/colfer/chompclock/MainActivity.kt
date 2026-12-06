package net.colfer.chompclock

import android.os.Bundle
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val local = getSharedPreferences("chomp_clock", MODE_PRIVATE)
        setContent {
            var theme by remember { mutableStateOf(local.getString("theme", "System") ?: "System") }
            val context = LocalContext.current
            val dark = theme == "Dark" || (theme == "System" && isSystemInDarkTheme())
            val scheme = if (Build.VERSION.SDK_INT >= 31) {
                if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else if (dark) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = scheme) {
                var start by remember { mutableLongStateOf(local.getLong("start", 0)) }
                var end by remember { mutableLongStateOf(local.getLong("end", 0)) }
                var history by remember { mutableStateOf(JSONArray(local.getString("history", "[]") ?: "[]")) }
                var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
                var selected by rememberSaveable { mutableIntStateOf(16) }
                var hours by rememberSaveable { mutableStateOf("16") }
                var minutes by rememberSaveable { mutableStateOf("0") }
                var confirm by rememberSaveable { mutableStateOf(false) }
                val duration = if (selected > 0) selected * 3_600_000L else FastMath.duration(hours, minutes)
                val remaining = FastMath.remaining(end, now)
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
                        title = { Text("End this fast?") },
                        text = { Text("Your elapsed time will be saved in History.") },
                        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Keep going") } },
                        confirmButton = { TextButton(onClick = { finish(System.currentTimeMillis()); confirm = false }) { Text("End fast") } }
                    )
                }
                Surface(Modifier.fillMaxSize()) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().safeDrawingPadding(),
                        contentPadding = PaddingValues(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        item {
                            Text("Chomp Clock", style = MaterialTheme.typography.headlineLarge)
                            Text("Private • on this phone", style = MaterialTheme.typography.bodyMedium)
                        }
                        item {
                            ElevatedCard(Modifier.fillMaxWidth()) {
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
                                }
                            }) { Text(if(start == 0L) "Start fast" else if(remaining > 0) "End fast" else "Save fast") }
                        }
                        item {
                            Text("History", style = MaterialTheme.typography.titleLarge)
                            if (history.length() == 0) Text("Your saved fasts will appear here.")
                        }
                        items((0 until history.length()).reversed().toList()) { i ->
                            val entry = history.getJSONObject(i)
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(14.dp)) {
                                    Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(entry.getLong("start"))))
                                    Text(clock(entry.getLong("actual")) + " / " + clock(entry.getLong("target")) +
                                        if (entry.getBoolean("completed")) "  •  Target reached" else "  •  Ended early")
                                }
                            }
                        }
                        item {
                            Text("Appearance", style = MaterialTheme.typography.titleMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (option in listOf("System", "Light", "Dark")) {
                                    FilterChip(theme == option, { theme = option; local.edit().putString("theme", option).apply() },
                                        label = { Text(option) })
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
