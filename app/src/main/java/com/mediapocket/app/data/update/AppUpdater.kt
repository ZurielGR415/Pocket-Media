package com.mediapocket.app.data.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.mediapocket.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class AppUpdateInfo(
    val versionLabel: String,
    val downloadUrl: String,
    val assetName: String,
    val isPrerelease: Boolean,
)

sealed interface AppUpdateCheckResult {
    data class Available(val info: AppUpdateInfo) : AppUpdateCheckResult
    data object UpToDate : AppUpdateCheckResult
}

enum class InstallLaunchOutcome {
    LAUNCHED_INSTALLER,
    OPENED_PERMISSION_SETTINGS,
}

/**
 * Checks GitHub Releases for newer MediaPocket builds and downloads/launches the APK
 * strictly over HTTPS using Android's FileProvider.
 */
object AppUpdater {

    private const val RELEASES_API_URL =
        "https://api.github.com/repos/ZurielGR415/Pocket-Media/releases?per_page=10"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000

    private val BUILD_SHA_REGEX = Regex("""build-sha:([0-9a-fA-F]{7,40})""")
    private val SEMVER_REGEX = Regex("""^v?(\d+)\.(\d+)\.(\d+)$""")

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun checkForUpdate(
        currentVersionName: String = BuildConfig.VERSION_NAME,
        currentCommitSha: String = BuildConfig.BUILD_COMMIT_SHA,
        isDebugBuild: Boolean = BuildConfig.DEBUG,
    ): AppUpdateCheckResult = withContext(Dispatchers.IO) {
        val rawJson = fetchText(RELEASES_API_URL)
        val releases = json.decodeFromString<List<GhRelease>>(rawJson)
            .filter { !it.draft }

        if (isDebugBuild) {
            val latestPre = releases.firstOrNull { it.tagName == "latest" }
                ?: return@withContext AppUpdateCheckResult.UpToDate
            val apkAsset = latestPre.assets.firstOrNull {
                it.name.endsWith(".apk", ignoreCase = true) && it.browserDownloadUrl.startsWith("https://")
            } ?: return@withContext AppUpdateCheckResult.UpToDate

            val remoteSha = extractRemoteSha(latestPre)?.lowercase().orEmpty()
            val localSha = currentCommitSha.lowercase()

            if (remoteSha.isNotEmpty() && localSha != "local" && remoteSha.startsWith(localSha.take(7))) {
                return@withContext AppUpdateCheckResult.UpToDate
            }

            val label = if (remoteSha.isNotEmpty()) {
                "latest (${remoteSha.take(7)})"
            } else {
                "latest"
            }
            AppUpdateCheckResult.Available(
                AppUpdateInfo(
                    versionLabel = label,
                    downloadUrl = apkAsset.browserDownloadUrl,
                    assetName = apkAsset.name,
                    isPrerelease = true,
                ),
            )
        } else {
            val stableRelease = releases
                .filter { !it.prerelease && SEMVER_REGEX.matches(it.tagName) }
                .maxWithOrNull { a, b -> compareSemver(a.tagName, b.tagName) }
                ?: return@withContext AppUpdateCheckResult.UpToDate

            if (compareSemver(stableRelease.tagName, currentVersionName) <= 0) {
                return@withContext AppUpdateCheckResult.UpToDate
            }

            val apkAsset = stableRelease.assets.firstOrNull {
                it.name.endsWith(".apk", ignoreCase = true) && it.browserDownloadUrl.startsWith("https://")
            } ?: return@withContext AppUpdateCheckResult.UpToDate

            AppUpdateCheckResult.Available(
                AppUpdateInfo(
                    versionLabel = stableRelease.tagName,
                    downloadUrl = apkAsset.browserDownloadUrl,
                    assetName = apkAsset.name,
                    isPrerelease = false,
                ),
            )
        }
    }

    suspend fun downloadApk(
        context: Context,
        updateInfo: AppUpdateInfo,
        onProgress: (percent: Int) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        require(updateInfo.downloadUrl.startsWith("https://")) { "Only HTTPS update URLs are allowed." }

        val updatesDir = File(context.cacheDir, "updates")
        if (!updatesDir.exists() && !updatesDir.mkdirs()) {
            throw IllegalStateException("Could not create updates cache directory.")
        }

        val targetFile = File(updatesDir, "MediaPocket-update.apk")
        if (targetFile.exists()) targetFile.delete()

        val connection = openHttpsConnection(updateInfo.downloadUrl)
        try {
            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                throw IllegalStateException("HTTP $responseCode while downloading update.")
            }

            val totalBytes = connection.contentLengthLong
            var downloadedBytes = 0L
            var lastPercent = -1

            connection.inputStream.use { input ->
                targetFile.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloadedBytes += read
                        if (totalBytes > 0L) {
                            val pct = ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            if (pct != lastPercent) {
                                lastPercent = pct
                                onProgress(pct)
                            }
                        }
                    }
                }
            }

            if (targetFile.length() <= 0L) {
                throw IllegalStateException("Downloaded APK file is empty.")
            }
            onProgress(100)
            targetFile
        } catch (t: Throwable) {
            targetFile.delete()
            throw t
        } finally {
            connection.disconnect()
        }
    }

    fun launchInstaller(context: Context, apkFile: File): InstallLaunchOutcome {
        if (!context.packageManager.canRequestPackageInstalls()) {
            val settingsIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(settingsIntent)
            return InstallLaunchOutcome.OPENED_PERMISSION_SETTINGS
        }

        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
        return InstallLaunchOutcome.LAUNCHED_INSTALLER
    }

    private fun extractRemoteSha(release: GhRelease): String? {
        val fromBody = release.body?.let { BUILD_SHA_REGEX.find(it)?.groupValues?.getOrNull(1) }
        if (!fromBody.isNullOrBlank()) return fromBody
        val commitish = release.targetCommitish?.trim()
        return if (!commitish.isNullOrBlank() && commitish.matches(Regex("^[0-9a-fA-F]{7,40}$"))) {
            commitish
        } else {
            null
        }
    }

    private fun compareSemver(a: String, b: String): Int {
        val pa = parseSemver(a) ?: return 0
        val pb = parseSemver(b) ?: return 0
        for (i in 0..2) {
            if (pa[i] != pb[i]) return pa[i].compareTo(pb[i])
        }
        return 0
    }

    private fun parseSemver(raw: String): List<Int>? {
        val clean = raw.trim().substringBefore('-')
        val match = SEMVER_REGEX.matchEntire(clean) ?: return null
        return match.groupValues.drop(1).map { it.toInt() }
    }

    private fun fetchText(urlString: String): String {
        val connection = openHttpsConnection(urlString).apply {
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        return try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code while checking updates.")
            }
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun openHttpsConnection(urlString: String): HttpURLConnection {
        val url = URL(urlString)
        require(url.protocol.equals("https", ignoreCase = true)) { "Only HTTPS connections are allowed." }
        return (url.openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("User-Agent", "MediaPocket-Android/${BuildConfig.VERSION_NAME}")
        }
    }

    @Serializable
    private data class GhRelease(
        @SerialName("tag_name")
        val tagName: String = "",
        val body: String? = null,
        val draft: Boolean = false,
        val prerelease: Boolean = false,
        @SerialName("target_commitish")
        val targetCommitish: String? = null,
        val assets: List<GhAsset> = emptyList(),
    )

    @Serializable
    private data class GhAsset(
        val name: String = "",
        @SerialName("browser_download_url")
        val browserDownloadUrl: String = "",
    )
}
