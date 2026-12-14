package com.autosilent.app

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import org.json.JSONObject

object UpdateManager {
    // Derived from this repository's origin: https://github.com/ajithmahast-lab/auto-silent-app
    const val REPO_OWNER = "ajithmahast-lab"
    const val REPO_NAME = "auto-silent-app"
    private const val RELEASE_API =
        "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    private const val APK_PREFIX =
        "https://github.com/$REPO_OWNER/$REPO_NAME/releases/download/"

    data class Release(
        val tag: String,
        val versionCode: Long,
        val notes: String,
        val apkUrl: String,
        val sha256Url: String?
    )

    interface Callback {
        fun onChecking()
        fun onNoUpdate()
        fun onUpdateAvailable(release: Release)
        fun onProgress(percent: Int)
        fun onReadyToInstall()
        fun onError(message: String)
    }

    fun installedVersionCode(context: Context): Long {
        val info = if (Build.VERSION.SDK_INT >= 28) {
            context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionCode.toLong()
        }
        return info
    }

    fun installedVersionName(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0"

    fun check(context: Context, callback: Callback) {
        callback.onChecking()
        Thread {
            try {
                val connection = (URL(RELEASE_API).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10000
                    readTimeout = 15000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "AutoSilent-Android-App")
                    setRequestProperty("Accept", "application/vnd.github+json")
                }
                val release = try {
                    if (connection.responseCode !in 200..299) {
                        throw IllegalStateException("GitHub returned HTTP ${connection.responseCode}")
                    }
                    parseRelease(JSONObject(connection.inputStream.bufferedReader().use { it.readText() }))
                } finally {
                    connection.disconnect()
                }
                val current = installedVersionCode(context)
                main { if (release.versionCode > current) callback.onUpdateAvailable(release) else callback.onNoUpdate() }
            } catch (_: Exception) {
                // No dialog or toast for offline/API failures; the dashboard shows a quiet retry hint.
                main { callback.onError("") }
            }
        }.start()
    }

    private fun parseRelease(json: JSONObject): Release {
        val tag = json.optString("tag_name")
        val body = json.optString("body")
        val tagCode = Regex("(?:^|\\.)(\\d+)$").find(tag)?.groupValues?.get(1)?.toLongOrNull()
            ?: throw IllegalArgumentException("Release tag has no numeric version: $tag")
        // CI embeds the actual versionCode because its value is run_number + 10.
        val code = Regex("(?m)^AUTO_SILENT_VERSION_CODE=(\\d+)\\s*$")
            .find(body)?.groupValues?.get(1)?.toLongOrNull() ?: tagCode
        val assets = json.optJSONArray("assets") ?: throw IllegalArgumentException("Release has no assets")
        var apk: String? = null
        var checksum: String? = null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name")
            val url = asset.optString("browser_download_url")
            if (name.endsWith(".apk", ignoreCase = true)) apk = url
            if (name.endsWith(".sha256", ignoreCase = true)) checksum = url
        }
        val safeApk = apk ?: throw IllegalArgumentException("Release APK asset is missing")
        require(safeApk.startsWith(APK_PREFIX)) { "Rejected APK URL outside this repository's GitHub Releases" }
        if (checksum != null) require(checksum.startsWith(APK_PREFIX)) {
            "Rejected checksum URL outside this repository's GitHub Releases"
        }
        return Release(tag, code, body, safeApk, checksum)
    }

    fun downloadAndInstall(context: Context, release: Release, callback: Callback) {
        Thread {
            try {
                val updateDir = File(context.cacheDir, "updates").apply { mkdirs() }
                val apkFile = File(updateDir, "update.apk")
                val connection = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 15000
                    readTimeout = 30000
                    setRequestProperty("User-Agent", "AutoSilent-Android-App")
                    setRequestProperty("Accept", "application/vnd.github+json")
                }
                try {
                    if (connection.responseCode !in 200..299) {
                        throw IllegalStateException("APK download failed: HTTP ${connection.responseCode}")
                    }
                    requireTrustedGithubAsset(connection.url)
                    val total = connection.contentLengthLong
                    BufferedInputStream(connection.inputStream).use { input ->
                        FileOutputStream(apkFile).use { output ->
                            val buffer = ByteArray(32 * 1024)
                            var copied = 0L
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                output.write(buffer, 0, count)
                                copied += count
                                if (total > 0) main {
                                    callback.onProgress(((copied * 100) / total).toInt().coerceIn(0, 100))
                                }
                            }
                            output.fd.sync()
                        }
                    }
                } finally {
                    connection.disconnect()
                }

                if (release.sha256Url != null) {
                    val expectedConnection = (URL(release.sha256Url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 10000
                        readTimeout = 10000
                        setRequestProperty("User-Agent", "AutoSilent-Android-App")
                    setRequestProperty("Accept", "application/vnd.github+json")
                    }
                    val expected = try {
                        if (expectedConnection.responseCode !in 200..299) {
                            throw IllegalStateException("Checksum download failed: HTTP " + expectedConnection.responseCode)
                        }
                        val text = expectedConnection.inputStream.bufferedReader().use { it.readText() }
                        requireTrustedGithubAsset(expectedConnection.url)
                        text.trim().split(Regex("\\s+")).first().lowercase()
                    } finally { expectedConnection.disconnect() }
                    val actual = sha256(apkFile)
                    require(expected.matches(Regex("[0-9a-f]{64}")) && actual == expected) {
                        "APK SHA-256 verification failed"
                    }
                }

                main {
                    try {
                        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
                            val settings = Intent(
                                android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:${context.packageName}")
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(settings)
                            callback.onError("Allow installs from this app, then tap Install Update again.")
                        } else {
                            val uri = Uri.parse("content://${context.packageName}.fileprovider/updates/update.apk")
                            val install = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, "application/vnd.android.package-archive")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(install)
                            callback.onReadyToInstall()
                        }
                    } catch (e: Exception) {
                        callback.onError(e.message ?: "Could not open Android package installer")
                    }
                }
            } catch (e: Exception) {
                main { callback.onError(e.message ?: "Update download failed") }
            }
        }.start()
    }

    private fun requireTrustedGithubAsset(url: URL) {
        val host = url.host.lowercase()
        require(url.protocol == "https" && (host == "github.com" || host.endsWith(".githubusercontent.com"))) {
            "Rejected redirected download outside trusted GitHub asset hosts"
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun main(block: () -> Unit) {
        Handler(Looper.getMainLooper()).post(block)
    }
}
