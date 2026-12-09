package net.colfer.chompclock

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

private const val repository = "PASSK3YS/chompclock"
private const val releasesPage = "https://github.com/$repository/releases"

private data class ApkRelease(val version: Triple<Int, Int, Int>, val tag: String, val url: String, val notes: String)
private val versionOrder = compareBy<Triple<Int, Int, Int>>({ it.first }, { it.second }, { it.third })
private val releaseTag = Regex("""v?(\d+)\.(\d+)\.(\d+)(?:-test)?""")

private fun versionOf(name: String): Triple<Int, Int, Int>? {
    val match = releaseTag.matchEntire(name) ?: return null
    val parts = match.groupValues.drop(1).map { it.toIntOrNull() ?: return null }
    return Triple(parts[0], parts[1], parts[2])
}

private class PrivateReleases : IOException()

private suspend fun latestApk(token: String): ApkRelease? = withContext(Dispatchers.IO) {
    var page = 1
    var latest: ApkRelease? = null
    do {
        ensureActive()
        val connection = URL("https://api.github.com/repos/$repository/releases?per_page=100&page=$page")
            .openConnection() as HttpURLConnection
        val releases = try {
            connection.connectTimeout = 10000
            connection.readTimeout = 15000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            if (token.isNotEmpty()) connection.setRequestProperty("Authorization", "Bearer $token")
            when (connection.responseCode) {
                200 -> JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
                401, 404 -> if (token.isEmpty()) throw PrivateReleases() else throw IOException("Check that the token has Contents read access to Chomp Clock.")
                403, 429 -> throw IOException("GitHub refused this check. Check repository access or try again later.")
                else -> throw IOException("GitHub could not check releases. Try again later.")
            }
        } finally {
            connection.disconnect()
        }
        for (i in 0 until releases.length()) {
            val release = releases.getJSONObject(i)
            if (release.optBoolean("draft")) continue
            val tag = release.optString("tag_name")
            val version = versionOf(tag) ?: continue
            val expectedUrl = "$releasesPage/download/$tag/chomp-clock-$tag.apk"
            val assets = release.getJSONArray("assets")
            val published = (0 until assets.length()).any {
                val asset = assets.getJSONObject(it)
                asset.optString("state") == "uploaded" && asset.optString("browser_download_url") == expectedUrl
            }
            if (published && (latest == null || versionOrder.compare(version, latest.version) > 0)) {
                val notes = if (release.isNull("body")) "" else release.optString("body").trim()
                latest = ApkRelease(version, tag, expectedUrl, notes)
            }
        }
        page++
    } while (releases.length() == 100)
    latest
}

@Composable
internal fun UpdateSection() {
    val context = LocalContext.current
    val installed = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    val browser = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf("") }
    var enterToken by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var available by remember { mutableStateOf<ApkRelease?>(null) }
    fun open(url: String) {
        try { browser.openUri(url) } catch (_: Exception) { status = "A browser is needed to open GitHub." }
    }
    fun check(credential: String) {
        busy = true
        status = ""
        available = null
        scope.launch {
            try {
                val latest = latestApk(credential)
                val current = versionOf(installed)
                status = when {
                    latest == null -> "No published APK found."
                    current == null -> "Latest APK: ${latest.tag}. Installed version: $installed."
                    versionOrder.compare(latest.version, current) > 0 -> {
                        available = latest
                        "Update available: ${latest.tag}. Tap Download APK to open it in your browser."
                    }
                    else -> "You’re up to date. Latest APK: ${latest.tag}."
                }
            } catch (e: CancellationException) { throw e }
            catch (_: PrivateReleases) { enterToken = true }
            catch (e: IOException) { status = if (e.javaClass == IOException::class.java) e.message.orEmpty() else "Couldn’t reach GitHub. Check your connection and try again." }
            catch (_: Exception) { status = "Couldn’t read GitHub releases. Try again later." }
            finally { busy = false }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Installed version $installed", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FilledTonalButton(enabled = !busy, onClick = { check("") }) {
            Text(if (busy) "Checking…" else "Check for updates")
        }
        if (status.isNotEmpty()) Text(status)
        available?.let { release ->
            Text("What’s new", style = MaterialTheme.typography.titleMedium)
            Text(release.notes.ifBlank { "No patch notes were published for this release." },
                style = MaterialTheme.typography.bodyMedium)
            Button(onClick = { open(release.url) }) { Text("Download APK") }
        }
        TextButton(onClick = { open(releasesPage) }) { Text("View releases on GitHub") }
    }
    if (enterToken) {
        fun dismiss() { token = ""; enterToken = false }
        AlertDialog(onDismissRequest = { dismiss() }, title = { Text("Check private releases") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Use a GitHub token with Contents read access to Chomp Clock for this check, or view releases in your signed-in browser.")
                    OutlinedTextField(token, { token = it }, singleLine = true,
                        label = { Text("GitHub token") }, visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                }
            },
            confirmButton = {
                TextButton(enabled = token.isNotBlank(), onClick = {
                    val credential = token.trim()
                    dismiss()
                    check(credential)
                }) { Text("Check") }
            },
            dismissButton = { TextButton(onClick = { dismiss(); open(releasesPage) }) { Text("Open GitHub") } })
    }
}
