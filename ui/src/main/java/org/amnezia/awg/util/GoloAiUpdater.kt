package org.amnezia.awg.util

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.amnezia.awg.BuildConfig
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID

object GoloAiUpdater {
    data class UpdateInfo(
        val versionCode: Int,
        val versionName: String,
        val url: String,
        val sha256: String,
        val notes: String,
        val forced: Boolean
    )

    private const val PREFS = "goloai_updater"
    private const val KEY_DEVICE_ID = "device_id"

    private fun deviceId(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(KEY_DEVICE_ID, null)?.let { return it }
        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull()
        val id = if (!androidId.isNullOrBlank()) androidId else UUID.randomUUID().toString()
        prefs.edit().putString(KEY_DEVICE_ID, id).apply()
        return id
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun clientQuery(context: Context): String =
        "deviceId=${enc(deviceId(context))}" +
            "&android=${enc(Build.VERSION.RELEASE ?: "")}" +
            "&model=${enc(Build.MODEL ?: "")}"

    suspend fun checkForUpdate(context: Context): UpdateInfo? = withContext(Dispatchers.IO) {
        val base = GoloAiAccount.getServerUrl(context).trimEnd('/')
        val url = "$base/api/app/version?versionCode=${BuildConfig.VERSION_CODE}" +
            "&versionName=${enc(BuildConfig.VERSION_NAME)}&${clientQuery(context)}"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 20000
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (conn.responseCode !in 200..299) return@withContext null
            val text = conn.inputStream?.bufferedReader()?.use(BufferedReader::readText).orEmpty()
            val data = JSONObject(text).optJSONObject("data") ?: return@withContext null
            val versionCode = data.optInt("versionCode", 0)
            if (versionCode <= BuildConfig.VERSION_CODE) return@withContext null
            val rawUrl = data.optString("url", "/api/app/download")
            val downloadUrl = if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) rawUrl else "$base$rawUrl"
            UpdateInfo(
                versionCode = versionCode,
                versionName = data.optString("versionName", versionCode.toString()),
                url = downloadUrl,
                sha256 = data.optString("sha256", ""),
                notes = data.optString("notes", ""),
                forced = data.optBoolean("forced", false)
            )
        } finally {
            conn.disconnect()
        }
    }

    suspend fun downloadUpdate(context: Context, info: UpdateInfo): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { if (it.isFile) it.delete() }
        val target = File(dir, "GOLOAi-${info.versionName}-${info.versionCode}.apk")
        val part = File(dir, "${target.name}.part")

        val separator = if (info.url.contains('?')) '&' else '?'
        val url = "${info.url}${separator}versionCode=${BuildConfig.VERSION_CODE}" +
            "&versionName=${enc(BuildConfig.VERSION_NAME)}&${clientQuery(context)}"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 60000
            instanceFollowRedirects = true
        }
        try {
            if (conn.responseCode !in 200..299) throw IllegalStateException("HTTP ${conn.responseCode}")
            val digest = MessageDigest.getInstance("SHA-256")
            conn.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                    }
                }
            }
            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            if (info.sha256.isNotBlank() && !actualSha.equals(info.sha256, ignoreCase = true)) {
                part.delete()
                throw IllegalStateException("Контрольная сумма APK не совпадает")
            }
            if (!part.renameTo(target)) {
                part.delete()
                throw IllegalStateException("Не удалось сохранить APK")
            }
            target
        } finally {
            conn.disconnect()
        }
    }

    suspend fun report(context: Context, event: String, message: String) = withContext(Dispatchers.IO) {
        try {
            val base = GoloAiAccount.getServerUrl(context).trimEnd('/')
            val body = JSONObject()
                .put("deviceId", deviceId(context))
                .put("versionCode", BuildConfig.VERSION_CODE)
                .put("versionName", BuildConfig.VERSION_NAME)
                .put("event", event)
                .put("message", message.take(1000))
                .put("android", Build.VERSION.RELEASE ?: "")
                .put("model", Build.MODEL ?: "")
                .toString()
            val conn = (URL("$base/api/app/report").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10000
                readTimeout = 15000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
            }
            try {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                conn.responseCode
            } finally {
                conn.disconnect()
            }
        } catch (_: Throwable) {
            // reporting is best-effort
        }
    }

    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        )
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun installApk(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updater", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
