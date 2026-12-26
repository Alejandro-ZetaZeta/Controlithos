package com.controlithos.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(
    val tag: String,
    val version: String,
    val name: String,
    val notes: String,
    val apkUrl: String,
    val htmlUrl: String,
    val size: Long,
)

object UpdateManager {
    private const val REPO = "Alejandro-ZetaZeta/Controlithos"
    private const val API_URL = "https://api.github.com/repos/$REPO/releases/latest"
    private const val UA = "Controlithos"

    fun currentVersion(context: Context): String {
        return try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.0.0"
        } catch (_: Exception) {
            "0.0.0"
        }
    }

    fun normalizeVersion(tag: String): String = tag.trim().removePrefix("v").removePrefix("V")

    fun isNewer(latestTag: String, current: String): Boolean {
        fun parts(s: String): List<Int> =
            normalizeVersion(s).substringBefore('-').split('.').mapNotNull { it.toIntOrNull() }
        val a = parts(latestTag)
        val b = parts(current)
        if (a.isEmpty()) return false
        val n = maxOf(a.size, b.size)
        for (i in 0 until n) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (av != bv) return av > bv
        }
        return false
    }

    fun checkLatest(): ReleaseInfo {
        val conn = (URL(API_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 12000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", UA)
        }
        try {
            val code = conn.responseCode
            if (code == 404) throw ApiException("Todavía no hay releases publicados")
            if (code == 403) throw ApiException("GitHub limitó las consultas; intenta más tarde")
            if (code !in 200..299) throw ApiException("GitHub respondió HTTP $code")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val obj = JSONObject(body)
            val tag = obj.optString("tag_name")
            val assets = obj.optJSONArray("assets")
            var apkUrl = ""
            var size = 0L
            if (assets != null) {
                var fallback = ""
                var fallbackSize = 0L
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    val name = a.optString("name")
                    if (!name.endsWith(".apk", ignoreCase = true)) continue
                    val url = a.optString("browser_download_url")
                    val sz = a.optLong("size", 0L)
                    if (name.contains("debug", ignoreCase = true)) {
                        if (fallback.isEmpty()) {
                            fallback = url
                            fallbackSize = sz
                        }
                    } else {
                        apkUrl = url
                        size = sz
                        break
                    }
                }
                if (apkUrl.isEmpty() && fallback.isNotEmpty()) {
                    apkUrl = fallback
                    size = fallbackSize
                }
            }
            if (tag.isBlank()) throw ApiException("Release sin tag")
            if (apkUrl.isBlank()) throw ApiException("El último release no incluye APK")
            return ReleaseInfo(
                tag = tag,
                version = normalizeVersion(tag),
                name = obj.optString("name").ifBlank { tag },
                notes = obj.optString("body", ""),
                apkUrl = apkUrl,
                htmlUrl = obj.optString("html_url", ""),
                size = size,
            )
        } finally {
            conn.disconnect()
        }
    }

    fun downloadApk(context: Context, info: ReleaseInfo, onProgress: (Int) -> Unit): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(dir, "controlithos-${info.version}.apk")
        if (target.exists() && target.length() > 0 && (info.size <= 0 || target.length() == info.size)) {
            onProgress(100)
            return target
        }
        val tmp = File(dir, "controlithos-${info.version}.apk.part")
        val conn = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 30000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", UA)
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw ApiException("Descarga falló (HTTP $code)")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: info.size
            var done = 0L
            conn.inputStream.use { inp ->
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var lastPct = -1
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val pct = ((done * 100) / total).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                }
            }
            if (tmp.length() < 1024) throw ApiException("El APK descargado está vacío")
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            onProgress(100)
            return target
        } catch (e: Exception) {
            tmp.delete()
            throw e
        } finally {
            conn.disconnect()
        }
    }

    fun installApk(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openInstallPermissionSettings(context: Context) {
        val pkgUri = Uri.parse("package:${context.packageName}")
        try {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, pkgUri)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: Exception) {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun canInstallPackages(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()
}
