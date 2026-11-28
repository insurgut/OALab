package ru.lisurgut.oalab

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import android.text.format.Formatter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import android.os.SystemClock
import android.os.Build
import android.content.pm.PackageManager
import android.content.pm.PackageInfo
import java.io.File
import java.security.MessageDigest

data class ChangeLine(val kind: Char, val message: String)
data class UpdateInfo(
    val version: String,
    val apkUrl: String,
    val lines: List<ChangeLine>,
    val sha256: String? = null,
    val size: Long = 0L
)
data class UpdateScan(
    val update: UpdateInfo? = null,
    val error: String? = null,
    val checked: Boolean = false
)

internal data class UpdateDownload(val status: Int, val bytes: Long, val total: Long, val reason: Int) {
    val ready get() = status == DownloadManager.STATUS_SUCCESSFUL
    val failed get() = status == DownloadManager.STATUS_FAILED
    val paused get() = status == DownloadManager.STATUS_PAUSED
}

object OAlabUpdates {
    private const val RELEASES = "https://api.github.com/repos/insurgut/OALab/releases?per_page=15"
    private const val ANONYMOUS_UPDATES = "https://insurgut.github.io/OALab/update.json"
    private const val ANONYMOUS_BASE = "https://insurgut.github.io/OALab/"
    val changes = listOf('+', '-', '*')
    @Volatile private var lastNetworkAttemptMs = 0L
    @Volatile private var cachedScan: UpdateScan? = null
    @Volatile private var publicFeedHealthy = false
    @Volatile private var lastManifestBody: String? = null
    @Volatile private var lastManifestEtag: String? = null

    fun parseChangelog(raw: String): List<ChangeLine> = raw.lines()
        .map { it.trim() }
        .filter { it.length > 1 && it[0] in changes }
        .map { ChangeLine(it[0], it.substring(1).trim().trimStart(':').trim()) }
        .filter { it.message.isNotBlank() && !it.message.startsWith("ВНИМАНИЕ: приложение подписано", ignoreCase = true) }

    private fun digest(value: String): String? = value.removePrefix("sha256:").lowercase()
        .takeIf { it.matches(Regex("[0-9a-f]{64}")) }

    private fun getText(uri: String): String {
        require(uri.startsWith("https://")) { "Требуется HTTPS" }
        val connection = URL(uri).openConnection() as HttpURLConnection
        connection.connectTimeout = 12_000
        connection.readTimeout = 12_000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "OAlab-Android-Updater")
        if (uri == ANONYMOUS_UPDATES) {
            lastManifestEtag?.let { connection.setRequestProperty("If-None-Match", it) }
        }
        try {
            val status = connection.responseCode
            if (status == HttpURLConnection.HTTP_NOT_MODIFIED &&
                uri == ANONYMOUS_UPDATES && lastManifestBody != null) {
                return lastManifestBody!!
            }
            if (status == 404) error("GitHub-репозиторий закрыт для публичной проверки обновлений.")
            if (status !in 200..299) error("GitHub HTTP " + status)
            val result = connection.inputStream.bufferedReader().use { reader ->
                val out = StringBuilder()
                val buffer = CharArray(4096)
                while (true) {
                    val length = reader.read(buffer)
                    if (length < 0) break
                    out.append(buffer, 0, length)
                    if (out.length > 512_000) error("Слишком большой ответ")
                }
                out.toString()
            }
            if (uri == ANONYMOUS_UPDATES) {
                lastManifestBody = result
                lastManifestEtag = connection.getHeaderField("ETag")
            }
            return result
        } finally { connection.disconnect() }
    }

    suspend fun check(
        context: Context,
        force: Boolean = false
    ): UpdateScan = withContext(Dispatchers.IO) {
        val now = SystemClock.elapsedRealtime()
        val previous = cachedScan
        if (!UpdatePollingPolicy.shouldRequest(
                elapsedMs = now,
                lastAttemptMs = lastNetworkAttemptMs,
                resultPresent = previous != null,
                lastError = previous?.error != null,
                forced = force,
                publicFeedActive = publicFeedHealthy
            )) {
            return@withContext previous ?: UpdateScan(checked = false)
        }
        lastNetworkAttemptMs = now
        val result = try {
            val installed = context.packageManager.getPackageInfo(context.packageName, 0)
                .versionName ?: "0.0.0"
            // GitHub Pages serves only the APK and changelog, keeping source code private.
            // If Pages is available, updates work without GitHub login.
            try {
                val manifest = org.json.JSONObject(getText(ANONYMOUS_UPDATES))
                publicFeedHealthy = true
                val version = manifest.optString("version")
                val apk = manifest.optString("apk")
                val notesUrl = manifest.optString("notes")
                if (apk.startsWith(ANONYMOUS_BASE) && notesUrl.startsWith(ANONYMOUS_BASE)) {
                    if (UpdatePollingPolicy.isNewer(version, installed)) {
                        val found = UpdateScan(
                            update = UpdateInfo(
                                version = version,
                                apkUrl = apk,
                                lines = parseChangelog(getText(notesUrl)),
                                sha256 = digest(manifest.optString("sha256")),
                                size = manifest.optLong("size")
                            ),
                            checked = true
                        )
                        cachedScan = found
                        return@withContext found
                    }
                    val upToDate = UpdateScan(checked = true)
                    cachedScan = upToDate
                    return@withContext upToDate
                }
            } catch (_: Exception) {
                publicFeedHealthy = false
                // Fallback only when the publicly hosted feed is unavailable.
            }
            val versions = JSONArray(getText(RELEASES))
            for (index in 0 until versions.length()) {
                val item = versions.getJSONObject(index)
                if (item.optBoolean("draft")) continue
                val tag = item.optString("tag_name")
                if (!UpdatePollingPolicy.isNewer(tag, installed)) continue
                val assets = item.optJSONArray("assets") ?: JSONArray()
                var apk: String? = null
                var notes: String? = null
                var sha256: String? = null
                var size = 0L
                for (a in 0 until assets.length()) {
                    val asset = assets.getJSONObject(a)
                    val url = asset.optString("browser_download_url")
                    if (!url.startsWith("https://github.com/insurgut/OALab/releases/download/")) continue
                    val name = asset.optString("name")
                    if (name == "OAlab-v" + tag.removePrefix("v") + ".apk") {
                        apk = url
                        sha256 = digest(asset.optString("digest"))
                        size = asset.optLong("size")
                    }
                    if (name == "lupd.txt") notes = url
                }
                if (apk == null) continue
                val changelog = if (notes == null) item.optString("body") else
                    try { getText(notes) } catch (_: Exception) { item.optString("body") }
                val found = UpdateScan(
                    update = UpdateInfo(tag.removePrefix("v"), apk, parseChangelog(changelog), sha256, size),
                    checked = true
                )
                cachedScan = found
                return@withContext found
            }
            UpdateScan(checked = true)
        } catch (e: Exception) {
            val failed = UpdateScan(
                update = cachedScan?.update,
                error = e.localizedMessage ?: "Ошибка проверки обновлений",
                checked = true
            )
            failed
        }
        cachedScan = result
        result
    }

    fun download(context: Context, update: UpdateInfo): Long {
        require(
            update.apkUrl.startsWith("https://github.com/insurgut/OALab/releases/download/") ||
                update.apkUrl.startsWith(ANONYMOUS_BASE)
        ) { "Недоверенный адрес загрузки" }
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val file = "OAlab-" + update.version.replace(Regex("[^0-9A-Za-z.-]"), "") + ".apk"
        val id = manager.enqueue(DownloadManager.Request(Uri.parse(update.apkUrl)).apply {
            setTitle("OAlab " + update.version)
            setDescription("Обновление OAlab")
            setMimeType("application/vnd.android.package-archive")
            setAllowedOverMetered(true)
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, file)
        })
        context.getSharedPreferences("updates", Context.MODE_PRIVATE).edit().putLong(update.version, id).apply()
        return id
    }

    internal fun savedDownload(context: Context, update: UpdateInfo): Long =
        context.getSharedPreferences("updates", Context.MODE_PRIVATE).getLong(update.version, -1)

    internal fun cancel(context: Context, update: UpdateInfo, id: Long) {
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        manager.remove(id)
        context.getSharedPreferences("updates", Context.MODE_PRIVATE).edit().remove(update.version).apply()
    }

    internal suspend fun downloadStatus(context: Context, id: Long): UpdateDownload? = withContext(Dispatchers.IO) {
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        manager.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            UpdateDownload(
                cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
                cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)),
                cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): Set<String> {
        if (Build.VERSION.SDK_INT >= 28) {
            val signing = info.signingInfo ?: return emptySet()
            return signing.apkContentsSigners?.map { it.toCharsString() }?.toSet()
                ?: emptySet()
        }
        return info.signatures?.map { it.toCharsString() }?.toSet() ?: emptySet()
    }

    @Suppress("DEPRECATION")
    suspend fun install(context: Context, id: Long, update: UpdateInfo): Boolean {
        val intent = withContext(Dispatchers.IO) { verifiedInstaller(context, id, update) }
        if (!context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return false
        }
        context.startActivity(intent)
        return true
    }

    @Suppress("DEPRECATION")
    private fun verifiedInstaller(context: Context, id: Long, update: UpdateInfo): Intent {
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val uri = manager.getUriForDownloadedFile(id) ?: error("APK не найден")
        // Validate that the downloaded APK truly belongs to OAlab, is newer,
        // and is signed by the same certificate BEFORE opening Android installer.
        val local = manager.query(DownloadManager.Query().setFilterById(id))?.use { c ->
            if (c.moveToFirst()) {
                c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI))
            } else null
        }
        val file = local?.let { Uri.parse(it).path }?.let(::File)
            ?: error("Не удалось проверить файл APK")
        if (!file.isFile) error("Загруженный APK отсутствует")
        if (update.size > 0L && file.length() != update.size) error("Размер APK отличается от файла в релизе")
        if (update.sha256 != null) {
            val sha = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered(128 * 1024).use { input ->
                val chunk = ByteArray(128 * 1024)
                while (true) {
                    val count = input.read(chunk)
                    if (count < 0) break
                    sha.update(chunk, 0, count)
                }
            }
            val actual = sha.digest().joinToString("") { "%02x".format(it) }
            if (actual != update.sha256) error("Контрольная сумма APK отличается от файла в релизе")
        }
        val flags = if (Build.VERSION.SDK_INT >= 28)
            PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val pm = context.packageManager
        val candidate = pm.getPackageArchiveInfo(file.absolutePath, flags)
            ?: error("Неверный формат APK")
        if (candidate.packageName != context.packageName)
            error("APK относится к другому приложению")
        if (candidate.versionName != update.version) error("Версия APK отличается от версии релиза")
        val current = pm.getPackageInfo(context.packageName, flags)
        val candidateVersion = if (Build.VERSION.SDK_INT >= 28)
            candidate.longVersionCode else candidate.versionCode.toLong()
        val currentVersion = if (Build.VERSION.SDK_INT >= 28)
            current.longVersionCode else current.versionCode.toLong()
        if (candidateVersion <= currentVersion) error("Эта версия уже установлена")
        if (signers(candidate).isEmpty() || signers(candidate) != signers(current)) {
            error(
                "Подпись обновления отличается от установленной версии. " +
                "Без исходного ключа Android не разрешит обновить её поверх старой. " +
                "Не удаляй приложение, пока не сохранишь локальные данные."
            )
        }
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            this.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
        }
    }
}

@Composable
fun UpdateBubble(onClick: () -> Unit) {
    SmallFloatingActionButton(
        onClick = onClick,
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        shape = CircleShape,
        modifier = Modifier.size(52.dp)
    ) { Icon(Icons.Rounded.Update, contentDescription = "Доступно обновление") }
}

@Composable
fun UpdatesScreen(
    scan: UpdateScan,
    checking: Boolean,
    onBack: () -> Unit,
    onRescan: () -> Unit
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val installed = remember(context) {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }
    LazyColumn(
        Modifier.fillMaxSize().background(scheme.background).statusBarsPadding().navigationBarsPadding(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Назад") }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text("Обновления", style = MaterialTheme.typography.headlineSmall)
                    Text("Установлена " + installed, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
                IconButton(onClick = onRescan, enabled = !checking) { Icon(Icons.Rounded.Update, "Проверить обновления") }
            }
        }
        if (checking || !scan.checked) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        val release = scan.update
        if (release != null) {
            item(key = release.version) { ReleaseDownloadCard(release) }
            if (release.lines.isNotEmpty()) {
                item { Text("Что изменилось", style = MaterialTheme.typography.titleLarge) }
                items(release.lines) { line ->
                    val color = when (line.kind) {
                        '+' -> scheme.primary
                        '-' -> scheme.error
                        else -> scheme.tertiary
                    }
                    Surface(shape = RoundedCornerShape(17.dp), color = scheme.surfaceContainer) {
                        Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(29.dp).background(color.copy(alpha = .15f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(line.kind.toString(), color = color, fontWeight = FontWeight.Bold)
                            }
                            Text(line.message, Modifier.padding(start = 11.dp), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        } else if (scan.checked && !checking) {
            item {
                Surface(shape = RoundedCornerShape(24.dp), color = scheme.surfaceContainer) {
                    Column(
                        Modifier.fillMaxWidth().padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            if (scan.error == null) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                            null, Modifier.size(34.dp), tint = scheme.primary
                        )
                        Text(
                            if (scan.error == null) "Уже стоит последняя версия" else "Проверка недоступна",
                            style = MaterialTheme.typography.titleMedium
                        )
                        scan.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant) }
                        if (scan.error != null) TextButton(onClick = onRescan) { Text("Повторить") }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReleaseDownloadCard(release: UpdateInfo) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    var id by rememberSaveable(release.version) { mutableLongStateOf(OAlabUpdates.savedDownload(context, release)) }
    var download by remember(release.version) { mutableStateOf<UpdateDownload?>(null) }
    var message by remember(release.version) { mutableStateOf<String?>(null) }
    var verifying by remember(release.version) { mutableStateOf(false) }

    LaunchedEffect(id) {
        val requested = id
        if (requested < 0) return@LaunchedEffect
        while (true) {
            val status = OAlabUpdates.downloadStatus(context, requested)
            if (id != requested) return@LaunchedEffect
            download = status
            if (status == null) {
                id = -1L
                return@LaunchedEffect
            }
            if (status.ready || status.failed) return@LaunchedEffect
            delay(500)
        }
    }

    val status = download
    val downloading = id >= 0 && status?.ready != true && status?.failed != true
    val total = status?.total?.takeIf { it > 0 } ?: release.size
    val percent = if (total > 0 && status != null) (status.bytes.toDouble() / total).coerceIn(0.0, 1.0).toFloat() else 0f
    val progress by animateFloatAsState(percent, label = "APK download")
    val bytes = status?.bytes ?: 0L

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
            .background(Brush.verticalGradient(listOf(scheme.primaryContainer, scheme.surfaceContainerHigh)))
            .padding(17.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(28.dp), tint = scheme.onPrimaryContainer)
            Column {
                Text("OA Lab " + release.version, style = MaterialTheme.typography.headlineSmall)
                if (release.size > 0) Text(
                    "APK · " + Formatter.formatShortFileSize(context, release.size),
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant
                )
            }
        }
        if (downloading) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    when {
                        status?.paused == true -> "Ожидание сети"
                        bytes == 0L -> "Подготовка загрузки"
                        else -> "Скачивание"
                    },
                    style = MaterialTheme.typography.labelLarge
                )
                if (total > 0) Text((percent * 100).toInt().toString() + "%", style = MaterialTheme.typography.labelLarge)
            }
            if (total > 0 && bytes > 0) LinearProgressIndicator(
                progress = { progress }, modifier = Modifier.fillMaxWidth().height(6.dp)
            ) else LinearProgressIndicator(Modifier.fillMaxWidth().height(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    Formatter.formatShortFileSize(context, bytes) +
                        if (total > 0) " из " + Formatter.formatShortFileSize(context, total) else "",
                    Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant
                )
                TextButton(onClick = {
                    OAlabUpdates.cancel(context, release, id)
                    id = -1L
                    download = null
                }) { Text("Отменить") }
            }
        } else {
            if (status?.failed == true) Text(
                if (status.reason == DownloadManager.ERROR_INSUFFICIENT_SPACE) "Не хватает места для APK"
                else "Загрузка прервалась",
                color = scheme.error, style = MaterialTheme.typography.bodySmall
            )
            Button(
                modifier = Modifier.fillMaxWidth(),
                enabled = !verifying,
                onClick = {
                    message = null
                    if (status?.ready == true) {
                        verifying = true
                        scope.launch {
                            try {
                                if (!OAlabUpdates.install(context, id, release)) {
                                    message = "Разреши установку из OA Lab и снова нажми «Установить»"
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                message = error.localizedMessage ?: "Не удалось проверить APK"
                            } finally {
                                verifying = false
                            }
                        }
                    } else {
                        try {
                            if (id >= 0) OAlabUpdates.cancel(context, release, id)
                            id = -1
                            download = null
                            id = OAlabUpdates.download(context, release)
                        } catch (error: Exception) {
                            message = error.localizedMessage ?: "Не удалось начать загрузку"
                        }
                    }
                }
            ) {
                Icon(if (status?.ready == true) Icons.Rounded.CheckCircle else Icons.Rounded.Download, null)
                Spacer(Modifier.width(7.dp))
                Text(when {
                    verifying -> "Проверяем APK"
                    status?.ready == true -> "Установить"
                    status?.failed == true -> "Скачать ещё раз"
                    else -> "Скачать обновление"
                })
            }
            if (status?.ready == true && !verifying) {
                TextButton(onClick = {
                    OAlabUpdates.cancel(context, release, id)
                    id = -1
                    download = null
                    message = null
                }) { Text("Удалить загруженный APK") }
            }
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant) }
    }
}
