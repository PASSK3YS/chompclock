
package net.colfer.chompclock

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun MealsScreen(modifier: Modifier, meals: JSONArray, goal: Int, onChange: (JSONArray) -> Unit, onGoal: (Int) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var calories by rememberSaveable { mutableStateOf("") }
    var portion by rememberSaveable { mutableStateOf("") }
    var perHundred by rememberSaveable { mutableStateOf(false) }
    var liquid by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableIntStateOf(-1) }
    var deleting by rememberSaveable { mutableIntStateOf(-1) }
    var status by rememberSaveable { mutableStateOf<String?>(null) }
    var goalOpen by rememberSaveable { mutableStateOf(false) }
    var goalText by rememberSaveable { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var browsing by rememberSaveable { mutableStateOf(false) }
    fun selectFood(food: FoodMatch) {
        name = food.name.take(160)
        calories = food.kcal?.toString() ?: ""
        perHundred = food.kcal != null
        portion = ""
        liquid = food.liquid
        editing = -1
        status = if (food.kcal == null) "Food found, but no calories listed. Check the pack."
            else "Check the pack and enter your portion."
    }
    if (browsing) FoodPicker(onClose = { browsing = false }, onSelect = {
        selectFood(it)
        browsing = false
    })
    val scan = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let { barcode ->
            scope.launch {
                loading = true
                status = null
                try {
                    val food = withContext(Dispatchers.IO) { lookupFood(barcode) }
                    if (food == null) {
                        status = "No match. Use the nutrition label to log it manually."
                    } else {
                        selectFood(food)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    status = "Couldn’t look that up. You can still log it manually."
                } finally {
                    loading = false
                }
            }
        }
    }
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val dayEntries = (0 until meals.length()).filter { i ->
        Instant.ofEpochMilli(meals.getJSONObject(i).getLong("at")).atZone(zone).toLocalDate() == today
    }
    val total = dayEntries.sumOf { meals.getJSONObject(it).optDouble("calories", 0.0) }
    val withoutCalories = dayEntries.count { meals.getJSONObject(it).isNull("calories") }
    val input = calories.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
    val amount = portion.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
    val estimated = if (perHundred) (if (input != null && amount != null) input * amount / 100 else null) else input
    val kcal = estimated?.takeIf { it.isFinite() && it <= 1_000_000 }
    fun clear() {
        name = ""; calories = ""; portion = ""; perHundred = false; liquid = false; editing = -1; status = null
    }
    if (goalOpen) {
        val value = goalText.trim().toIntOrNull()?.takeIf { it > 0 }
        AlertDialog(onDismissRequest = { goalOpen = false }, title = { Text("Daily calorie target") },
            text = { Column {
                Text("Optional. Set your own target, or leave blank to turn it off.")
                OutlinedTextField(goalText, { goalText = it }, label = { Text("kcal per day") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            } },
            dismissButton = { TextButton(onClick = { goalOpen = false }) { Text("Cancel") } },
            confirmButton = { TextButton(enabled = value != null || goalText.isBlank(), onClick = { onGoal(value ?: 0); goalOpen = false }) { Text("Save") } })
    }
    if (deleting in 0 until meals.length()) {
        AlertDialog(onDismissRequest = { deleting = -1 }, title = { Text("Delete this meal?") },
            dismissButton = { TextButton(onClick = { deleting = -1 }) { Text("Keep") } },
            confirmButton = { TextButton(onClick = {
                val next = JSONArray(meals.toString()); next.remove(deleting); onChange(next); deleting = -1; clear()
            }) { Text("Delete") } })
    }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text("Meals", style = MaterialTheme.typography.headlineLarge)
            Text("Today", style = MaterialTheme.typography.titleMedium)
            Text(formatCalories(total) + if (goal > 0) " / $goal kcal" else " kcal logged",
                style = MaterialTheme.typography.headlineSmall)
            if (withoutCalories > 0) Text("$withoutCalories entries without calories")
            TextButton(onClick = { goalText = if (goal == 0) "" else goal.toString(); goalOpen = true }) {
                Text(if (goal > 0) "Edit calorie target" else "Set calorie target")
            }
        }
        item {
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (editing >= 0) "Edit meal" else "Log food", style = MaterialTheme.typography.titleMedium)
                    Button(enabled = !loading, onClick = { browsing = true }) { Text("Browse UK foods") }
                    OutlinedButton(enabled = !loading, onClick = {
                        try {
                            scan.launch(ScanOptions().setDesiredBarcodeFormats("EAN_13", "EAN_8", "UPC_A", "UPC_E")
                                .setPrompt("Point the camera at the food barcode").setBeepEnabled(false))
                        } catch (_: Exception) { status = "Couldn’t open the scanner. Use manual entry." }
                    }) { Text(if (loading) "Looking up food…" else "Scan barcode") }
                    status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    OutlinedTextField(name, { if (it.length <= 160) name = it }, Modifier.fillMaxWidth(),
                        label = { Text("Food or meal") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!perHundred, { perHundred = false }, label = { Text("Total kcal") })
                        FilterChip(perHundred, { perHundred = true }, label = { Text("Per 100 g/ml") })
                    }
                    if (perHundred) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(!liquid, { liquid = false }, label = { Text("g") })
                            FilterChip(liquid, { liquid = true }, label = { Text("ml") })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(calories, { calories = it }, Modifier.weight(1f),
                            label = { Text(if (!perHundred) "Calories (optional)" else if (liquid) "kcal / 100 ml" else "kcal / 100 g") },
                            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                        if (perHundred) OutlinedTextField(portion, { portion = it }, Modifier.weight(1f),
                            label = { Text(if (liquid) "Portion (ml)" else "Portion (g)") },
                            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    }
                    if (perHundred && kcal != null) Text("Portion: ${formatCalories(kcal)} kcal")
                    Button(enabled = !loading && name.isNotBlank() && (calories.isBlank() || kcal != null), onClick = {
                        val next = JSONArray(meals.toString())
                        val at = if (editing >= 0) meals.getJSONObject(editing).getLong("at") else System.currentTimeMillis()
                        val entry = JSONObject().put("name", name.trim()).put("calories", kcal ?: JSONObject.NULL).put("at", at)
                        if (editing >= 0) next.put(editing, entry) else next.put(entry)
                        onChange(next)
                        clear()
                    }) { Text("Save meal") }
                    if (editing >= 0) TextButton(onClick = { clear() }) { Text("Cancel edit") }
                }
            }
        }
        item { Text("History", style = MaterialTheme.typography.titleLarge) }
        if (meals.length() == 0) item { Text("No meals logged yet.") }
        items((0 until meals.length()).reversed().toList()) { index ->
            val row = meals.getJSONObject(index)
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text(row.getString("name"), style = MaterialTheme.typography.titleMedium)
                    if (!row.isNull("calories")) Text("${formatCalories(row.getDouble("calories"))} kcal")
                    Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(row.getLong("at"))))
                    Row {
                        TextButton(onClick = {
                            clear(); editing = index; name = row.getString("name")
                            calories = if (row.isNull("calories")) "" else row.getDouble("calories").toString()
                        }) { Text("Edit") }
                        TextButton(onClick = { deleting = index }) { Text("Delete") }
                    }
                }
            }
        }
    }
}

private fun formatCalories(value: Double): String = String.format(Locale.UK, "%.0f", value)
private data class FoodMatch(val name: String, val kcal: Double?, val liquid: Boolean)

private fun lookupFood(barcode: String): FoodMatch? {
    if (!barcode.matches(Regex("[0-9]{6,14}"))) return null
    val url = URL("https://world.openfoodfacts.org/api/v2/product/$barcode.json?fields=product_name,product_name_en,brands,nutriments,nutrition_data_per,nutrition_data_prepared_per")
    val connection = url.openConnection() as HttpURLConnection
    connection.connectTimeout = 6000
    connection.readTimeout = 6000
    connection.instanceFollowRedirects = false
    connection.setRequestProperty("User-Agent", "ChompClock/0.3.0 (Android; https://github.com/PASSK3YS/chompclock)")
    try {
        if (connection.responseCode == 404) return null
        check(connection.responseCode == 200)
        val response = connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
            val text = StringBuilder()
            val buffer = CharArray(4096)
            while (true) {
                val n = reader.read(buffer)
                if (n < 0) break
                check(text.length + n <= 128_000)
                text.append(buffer, 0, n)
            }
            JSONObject(text.toString())
        }
        if (response.optInt("status") != 1) return null
        return foodMatch(response.getJSONObject("product"), "Barcode $barcode")
    } finally {
        connection.disconnect()
    }
}

private fun foodMatch(product: JSONObject, fallback: String): FoodMatch {
    val name = product.optString("product_name_en").trim().ifEmpty { product.optString("product_name").trim() }.ifEmpty { fallback }
    val brand = product.optString("brands").trim()
    val kcal = product.optJSONObject("nutriments")?.optDouble("energy-kcal_100g")
        ?.takeIf { it.isFinite() && it >= 0 }
    return FoodMatch(if (brand.isEmpty()) name else "$name · $brand", kcal, product.optString("nutrition_data_per") == "100ml")

}

private val supermarkets = listOf("All shops", "Tesco", "Sainsbury's", "Asda", "Aldi", "Lidl", "Morrisons", "Waitrose")
private val starterFoods = listOf(
    // Retailer listings: Tesco 254853776, Sainsbury's 6439, ASDA 217403. Values as sold.
    FoodMatch("Scottish Oats Porridge · Tesco", 370.0, false),
    FoodMatch("Scottish Porridge Oats · Sainsbury's", 362.0, false),
    FoodMatch("Just Essentials Porridge Oats · Asda", 372.0, false)
)

private fun searchFoods(query: String, shop: String, page: Int): List<FoodMatch> {
    fun encode(value: String) = java.net.URLEncoder.encode(value, "UTF-8")
    val storeFilter = if (shop == "All shops") "" else "&tagtype_0=stores&tag_contains_0=contains&tag_0=" + encode(shop)
    val url = URL("https://uk.openfoodfacts.org/cgi/search.pl?action=process&json=1&page_size=20&page=$page" +
        "&fields=product_name,product_name_en,brands,nutriments,nutrition_data_per&search_terms=" + encode(query) + storeFilter)
    val connection = url.openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 8000
        connection.readTimeout = 15000
        connection.setRequestProperty("User-Agent", "ChompClock/0.4.1 (Android; https://github.com/PASSK3YS/chompclock)")
        check(connection.responseCode == 200)
        val products = connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }.getJSONArray("products")
        return (0 until products.length()).mapNotNull {
            val product = products.getJSONObject(it)
            if (product.optString("product_name_en").isBlank() && product.optString("product_name").isBlank()) null
            else foodMatch(product, "")
        }
    } finally { connection.disconnect() }
}

@Composable
private fun FoodPicker(onClose: () -> Unit, onSelect: (FoodMatch) -> Unit) {
    var shop by rememberSaveable { mutableStateOf(supermarkets.first()) }
    var query by rememberSaveable { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }
    var page by remember { mutableIntStateOf(1) }
    var request by remember { mutableIntStateOf(0) }
    var results by remember { mutableStateOf(emptyList<FoodMatch>()) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var more by remember { mutableStateOf(false) }
    fun reset() { request = 0; page = 1; results = emptyList(); message = ""; more = false; loading = false }
    LaunchedEffect(request, shop, query) {
        if (request == 0) return@LaunchedEffect
        loading = true
        message = ""
        try {
            val found = withContext(Dispatchers.IO) { searchFoods(query.trim(), shop, page) }
            results = (if (page == 1) found else results + found).distinct()
            more = found.size == 20
            if (found.isEmpty()) message = "No more matching foods."
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { message = "Online search unavailable. Try again or scan the pack." }
        finally { loading = false }
    }
    val foods = (starterFoods.filter { (shop == "All shops" || it.name.endsWith(shop)) && it.name.contains(query.trim(), true) } + results).distinct()
    AlertDialog(onDismissRequest = onClose, title = { Text("UK food database") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box {
                OutlinedButton(onClick = { expanded = true }) { Text("Shop: $shop ▾") }
                DropdownMenu(expanded, { expanded = false }) {
                    supermarkets.forEach { option -> DropdownMenuItem(text = { Text(option) }, onClick = {
                        shop = option; expanded = false; reset(); request++
                    }) }
                }
            }
            OutlinedTextField(query, { query = it; reset() }, label = { Text("Food name") }, singleLine = true)
            OutlinedButton(enabled = !loading, onClick = { page = 1; request++ }) {
                Text(if (loading) "Searching…" else "Search Open Food Facts")
            }
            if (message.isNotEmpty()) Text(message)
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(foods) { food ->
                    TextButton(onClick = { onSelect(food) }) {
                        Column {
                            Text(food.name)
                            Text(food.kcal?.let { "${formatCalories(it)} kcal / 100 ${if (food.liquid) "ml" else "g"}" }
                                ?: "Calories unavailable", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (more) item { TextButton(enabled = !loading, onClick = { page++; request++ }) { Text("More foods") } }
            }
        } }, confirmButton = { TextButton(onClick = onClose) { Text("Close") } })
}
