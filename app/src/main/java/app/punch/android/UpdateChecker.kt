package app.punch.android

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Phone auto-update without AndroidX.
 *
 * Checks GitHub Releases `version.json`, downloads the newer APK with
 * DownloadManager, then asks the user (via [onUpdateReady]) before opening
 * Android's installer. Installation itself is always confirmed by Android /
 * the user — Punch never installs silently.
 */
object UpdateChecker {
    private const val VERSION_URL =
        "https://github.com/JojoBlock/Punch-Android/releases/latest/download/version.json"

    /**
     * @param onUpdateReady called on the main thread with the new version name
     * and an install action to run only after the user agrees.
     * @param onNoUpdate optional, called on the main thread when already latest
     * (used by the manual "Update check karo" button; silent auto-check passes null).
     */
    fun check(
        context: Context,
        onUpdateReady: (String, () -> Unit) -> Unit,
        onNoUpdate: (() -> Unit)? = null,
    ) {
        val appContext = context.applicationContext
        Thread {
            try {
                val json = JSONObject(fetchText(VERSION_URL))
                val remoteCode = json.getInt("versionCode")
                val versionName = json.getString("versionName")
                val apkUrl = json.getString("apkUrl")
                if (remoteCode <= currentVersionCode(appContext)) {
                    onNoUpdate?.let { postToMain(it) }
                    return@Thread
                }
                download(appContext, versionName, apkUrl, onUpdateReady)
            } catch (_: Exception) {
                // Offline / no release yet: stay silent, try again next launch.
                onNoUpdate?.let { postToMain(it) }
            }
        }.start()
    }

    private fun currentVersionCode(context: Context): Long {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
    }

    private fun fetchText(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", "Punch-Android")
        return connection.inputStream.bufferedReader().use { it.readText() }
    }

    private fun download(
        context: Context,
        versionName: String,
        apkUrl: String,
        onUpdateReady: (String, () -> Unit) -> Unit,
    ) {
        val fileName = "Punch-$versionName.apk"
        val destDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: context.filesDir
        val dest = File(destDir, fileName)
        if (dest.exists()) dest.delete()

        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val request = DownloadManager.Request(Uri.parse(apkUrl))
            .setTitle("Punch $versionName")
            .setDescription("Naya Punch version download ho raha hai")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationUri(Uri.fromFile(dest))
        val downloadId = dm.enqueue(request)

        // Poll instead of a broadcast receiver: works on every Android
        // version without exported-receiver complications.
        Thread {
            while (true) {
                Thread.sleep(1_500)
                val cursor = dm.query(DownloadManager.Query().setFilterById(downloadId))
                var status = -1
                cursor.use {
                    if (it.moveToFirst()) {
                        status = it.getInt(
                            it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
                        )
                    }
                }
                when (status) {
                    DownloadManager.STATUS_SUCCESSFUL -> {
                        postToMain { onUpdateReady(versionName) { installApk(context, dest) } }
                        return@Thread
                    }
                    DownloadManager.STATUS_FAILED, -1 -> return@Thread
                }
            }
        }.start()
    }

    private fun installApk(context: Context, apkFile: File) {
        // Android 8+: user must allow Punch to install unknown apps once.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val settings = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(settings)
            return
        }
        // Served by our own ApkFileProvider — no AndroidX FileProvider needed.
        val uri = Uri.Builder()
            .scheme("content")
            .authority("${context.packageName}.provider")
            .appendPath(apkFile.name)
            .build()
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }

    private fun postToMain(block: () -> Unit) {
        Handler(Looper.getMainLooper()).post(block)
    }
}
