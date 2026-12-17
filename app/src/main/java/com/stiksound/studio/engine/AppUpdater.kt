package com.stiksound.studio.engine

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * OTA updates from GitHub Releases (Zorin16/WAudioSticker).
 *
 * The Android Build workflow publishes a signed release APK as a GitHub Release
 * asset on every build. This checker reads the latest release, compares its tag
 * with the installed versionName, and if newer, downloads the APK and hands it
 * to the system installer. Updates install over the previous version as long as
 * every release is signed with the same keystore (see keystore/ + workflow).
 */
object AppUpdater {
    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/Zorin16/WAudioSticker/releases/latest"

    data class ReleaseInfo(
        val version: String,
        val notes: String,
        val apkUrl: String,
        val apkName: String
    )

    fun currentVersion(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"
    }.getOrDefault("0")

    /** True if [candidate] (e.g. "17.0.5") is newer than [current] (e.g. "17.0.4"). */
    fun isNewer(candidate: String, current: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").split(".")
            .map { it.takeWhile { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        val a = parts(candidate)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    suspend fun checkLatest(): ReleaseInfo? = withContext(Dispatchers.IO) {
        val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "WAudioSticker-OTA")
        }
        try {
            if (conn.responseCode != 200) return@withContext null
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            val version = json.optString("tag_name").trim().removePrefix("v")
            if (version.isEmpty()) return@withContext null
            val assets = json.optJSONArray("assets") ?: return@withContext null
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    return@withContext ReleaseInfo(
                        version = version,
                        notes = json.optString("body").trim(),
                        apkUrl = asset.optString("browser_download_url"),
                        apkName = name
                    )
                }
            }
            null
        } finally {
            conn.disconnect()
        }
    }

    suspend fun downloadApk(
        context: Context,
        info: ReleaseInfo,
        onProgress: (Float) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val out = File(dir, info.apkName.ifBlank { "WAudioSticker-v${info.version}.apk" })
        val conn = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "WAudioSticker-OTA")
        }
        try {
            if (conn.responseCode !in 200..299) error("Download failed (HTTP ${conn.responseCode})")
            val total = conn.contentLengthLong
            conn.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var downloaded = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (total > 0) {
                            val fraction = downloaded.toFloat() / total.toFloat()
                            withContext(Dispatchers.Main) { onProgress(fraction.coerceIn(0f, 1f)) }
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        if (!out.exists() || out.length() < 1024L) error("Downloaded file is empty")
        out
    }

    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings(context: Context) {
        runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    fun installApk(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

private sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class Available(val info: AppUpdater.ReleaseInfo) : UpdateUiState
    data class Downloading(val info: AppUpdater.ReleaseInfo, val progress: Float) : UpdateUiState
    data class Message(val text: String) : UpdateUiState
}

/**
 * Auto-check once per app launch; shows a dialog only if a newer release exists.
 * Place once near the root of the UI.
 */
@Composable
fun OtaUpdateHost() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<UpdateUiState>(UpdateUiState.Idle) }
    var dismissed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val info = runCatching { AppUpdater.checkLatest() }.getOrNull()
        if (info != null && AppUpdater.isNewer(info.version, AppUpdater.currentVersion(context))) {
            state = UpdateUiState.Available(info)
        }
    }

    val current = state
    if (dismissed) return
    when (current) {
        is UpdateUiState.Available -> {
            AlertDialog(
                onDismissRequest = { dismissed = true },
                title = { Text("Update available: v${current.info.version}") },
                text = {
                    Text(
                        current.info.notes.ifBlank { "A new version of WAudioSticker is ready." }
                            .take(600)
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (!AppUpdater.canInstall(context)) {
                            AppUpdater.openInstallPermissionSettings(context)
                            return@TextButton
                        }
                        state = UpdateUiState.Downloading(current.info, 0f)
                        scope.launch {
                            runCatching {
                                val apk = AppUpdater.downloadApk(context, current.info) { p ->
                                    state = UpdateUiState.Downloading(current.info, p)
                                }
                                AppUpdater.installApk(context, apk)
                                dismissed = true
                            }.onFailure {
                                state = UpdateUiState.Message(
                                    "Update failed: ${it.message ?: "unknown error"}"
                                )
                            }
                        }
                    }) { Text("Download & install") }
                },
                dismissButton = {
                    TextButton(onClick = { dismissed = true }) { Text("Later") }
                }
            )
        }
        is UpdateUiState.Downloading -> {
            AlertDialog(
                onDismissRequest = { },
                title = { Text("Downloading v${current.info.version}…") },
                text = {
                    Column {
                        LinearProgressIndicator(
                            progress = { current.progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        Text("${(current.progress * 100).toInt()}%")
                    }
                },
                confirmButton = { }
            )
        }
        is UpdateUiState.Message -> {
            AlertDialog(
                onDismissRequest = { dismissed = true },
                title = { Text("Update") },
                text = { Text(current.text) },
                confirmButton = {
                    TextButton(onClick = { dismissed = true }) { Text("OK") }
                }
            )
        }
        else -> Unit
    }
}

/** Manual "Check for updates" card for the Settings screen. */
@Composable
fun UpdateSettingsCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<UpdateUiState>(UpdateUiState.Idle) }
    val currentVersion = remember { AppUpdater.currentVersion(context) }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                "WAudioSticker v$currentVersion",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.height(4.dp))
            Text(
                when (val s = state) {
                    is UpdateUiState.Checking -> "Checking GitHub Releases…"
                    is UpdateUiState.Available -> "Update available: v${s.info.version}"
                    is UpdateUiState.Downloading ->
                        "Downloading v${s.info.version}… ${(s.progress * 100).toInt()}%"
                    is UpdateUiState.Message -> s.text
                    else -> "Updates are downloaded from GitHub Releases and installed in-app."
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val downloading = state as? UpdateUiState.Downloading
            if (downloading != null) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { downloading.progress },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(10.dp))
            val available = (state as? UpdateUiState.Available)?.info
            Button(
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth(),
                enabled = state !is UpdateUiState.Checking && state !is UpdateUiState.Downloading,
                onClick = {
                    if (available != null) {
                        if (!AppUpdater.canInstall(context)) {
                            AppUpdater.openInstallPermissionSettings(context)
                            state = UpdateUiState.Message(
                                "Allow WAudioSticker to install apps, then tap Download & install again."
                            )
                            return@Button
                        }
                        state = UpdateUiState.Downloading(available, 0f)
                        scope.launch {
                            runCatching {
                                val apk = AppUpdater.downloadApk(context, available) { p ->
                                    state = UpdateUiState.Downloading(available, p)
                                }
                                AppUpdater.installApk(context, apk)
                                state = UpdateUiState.Idle
                            }.onFailure {
                                state = UpdateUiState.Message(
                                    "Update failed: ${it.message ?: "unknown error"}"
                                )
                            }
                        }
                    } else {
                        state = UpdateUiState.Checking
                        scope.launch {
                            val info = runCatching { AppUpdater.checkLatest() }.getOrNull()
                            state = when {
                                info == null -> UpdateUiState.Message(
                                    "Could not check for updates. Check your connection and try again."
                                )
                                AppUpdater.isNewer(info.version, currentVersion) ->
                                    UpdateUiState.Available(info)
                                else -> UpdateUiState.Message("You're on the latest version (v$currentVersion).")
                            }
                        }
                    }
                }
            ) {
                Text(
                    when {
                        available != null -> "Download & install v${available.version}"
                        state is UpdateUiState.Checking -> "Checking…"
                        state is UpdateUiState.Downloading -> "Downloading…"
                        else -> "Check for updates"
                    }
                )
            }
        }
    }
}
