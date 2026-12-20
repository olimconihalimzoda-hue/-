package com.evdiag.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Обновление самого приложения: версия и APK лежат в разделе Releases репозитория GitHub. */
object AppUpdater {
    const val BASE = "https://github.com/olimconihalimzoda-hue/-/releases/latest/download/"

    class Info(val versionCode: Long, val versionName: String, val notes: String)

    fun currentVersionCode(ctx: Context): Long =
        PackageInfoCompat.getLongVersionCode(ctx.packageManager.getPackageInfo(ctx.packageName, 0))

    fun currentVersionName(ctx: Context): String =
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""

    suspend fun fetchLatest(): Info = withContext(Dispatchers.IO) {
        val c = URL(BASE + "version.json").openConnection() as HttpURLConnection
        c.connectTimeout = 10000
        c.readTimeout = 15000
        try {
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            Info(j.getLong("versionCode"), j.optString("versionName"), j.optString("notes"))
        } finally {
            c.disconnect()
        }
    }

    /** Скачивает APK во внутреннюю папку приложения. onProgress получает долю 0..1 (или -1, если размер неизвестен). */
    suspend fun download(ctx: Context, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "update")
        dir.mkdirs()
        val out = File(dir, "evdiag-update.apk")
        if (out.exists()) out.delete()
        val c = URL(BASE + "evdiag.apk").openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 30000
        try {
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            val total = c.contentLengthLong
            var done = 0L
            c.inputStream.use { input ->
                out.outputStream().use { o ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        done += n
                        onProgress(if (total > 0) done.toFloat() / total else -1f)
                    }
                }
            }
            if (out.length() < 100_000) error("файл обновления повреждён")
            out
        } finally {
            c.disconnect()
        }
    }

    /** true — окно установки открыто; false — сначала нужно выдать разрешение на установку из этого приложения. */
    fun install(ctx: Context, apk: File): Boolean {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
            return false
        }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", apk)
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        return true
    }
}
