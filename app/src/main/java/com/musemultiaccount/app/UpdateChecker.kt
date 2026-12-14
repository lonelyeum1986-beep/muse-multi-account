package com.musemultiaccount.app

import android.app.Activity
import android.app.AlertDialog
import android.app.ProgressDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * In-app updates from the project's GitHub Releases.
 *
 * Checks the latest release of lonelyeum1986-beep/muse-multi-account,
 * compares its tag with the installed version, and — when newer —
 * offers to download the APK asset and hand it to the system installer.
 * Nothing is downloaded or installed without the user tapping Update.
 * Auto-check runs at most once a day and stays silent when up to date;
 * tapping the footer on the main screen checks immediately.
 */
object UpdateChecker {

    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/lonelyeum1986-beep/muse-multi-account/releases/latest"
    private const val PREFS = "update_checker"
    private const val KEY_LAST_CHECK = "last_check_ms"
    private const val AUTO_CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000

    fun checkAutomatically(activity: Activity) {
        val prefs = activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(KEY_LAST_CHECK, 0) < AUTO_CHECK_INTERVAL_MS) return
        prefs.edit().putLong(KEY_LAST_CHECK, now).apply()
        check(activity, silentIfUpToDate = true)
    }

    fun checkManually(activity: Activity) {
        activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE)
            .edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()
        Toast.makeText(activity, "Checking for updates…", Toast.LENGTH_SHORT).show()
        check(activity, silentIfUpToDate = false)
    }

    private fun check(activity: Activity, silentIfUpToDate: Boolean) {
        Thread {
            val release = fetchLatestRelease()
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (release == null) {
                    if (!silentIfUpToDate) {
                        Toast.makeText(
                            activity,
                            "Could not check for updates. Check your connection.",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                    return@runOnUiThread
                }
                val current = currentVersion(activity)
                if (compareVersions(release.version, current) > 0) {
                    showUpdateDialog(activity, release, current)
                } else if (!silentIfUpToDate) {
                    Toast.makeText(
                        activity,
                        "You're on the latest version ($current).",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }.start()
    }

    private data class Release(
        val version: String,
        val notes: String,
        val apkUrl: String,
        val apkName: String,
    )

    private fun fetchLatestRelease(): Release? = try {
        val conn = URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "MuseMultiAccount-Android")
        conn.connectTimeout = 10_000
        conn.readTimeout = 10_000
        if (conn.responseCode != 200) {
            null
        } else {
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            val version = json.optString("tag_name").removePrefix("v").trim()
            val assets = json.optJSONArray("assets")
            var apkUrl = ""
            var apkName = "update.apk"
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.optString("name")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url")
                        apkName = name
                        break
                    }
                }
            }
            if (version.isEmpty() || apkUrl.isEmpty()) null
            else Release(version, json.optString("body").trim(), apkUrl, apkName)
        }
    } catch (e: Exception) {
        null
    }

    private fun currentVersion(activity: Activity): String = try {
        activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: "0"
    } catch (e: Exception) {
        "0"
    }

    /** Numeric dotted-version compare: "2.10" > "2.9". */
    private fun compareVersions(a: String, b: String): Int {
        val pa = a.split(".").map { it.takeWhile { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        val pb = b.split(".").map { it.takeWhile { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val diff = (pa.getOrElse(i) { 0 }) - (pb.getOrElse(i) { 0 })
            if (diff != 0) return diff
        }
        return 0
    }

    private fun showUpdateDialog(activity: Activity, release: Release, current: String) {
        val notes = release.notes.ifEmpty { "A new version is available." }
        AlertDialog.Builder(activity)
            .setTitle("Update available — v${release.version}")
            .setMessage("You have v$current.\n\n$notes")
            .setPositiveButton("Update now") { _, _ -> downloadAndInstall(activity, release) }
            .setNegativeButton("Later", null)
            .show()
    }

    private fun downloadAndInstall(activity: Activity, release: Release) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !activity.packageManager.canRequestPackageInstalls()
        ) {
            Toast.makeText(
                activity,
                "Allow installs from this app, then tap Update again.",
                Toast.LENGTH_LONG,
            ).show()
            activity.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${activity.packageName}"),
                ),
            )
            return
        }

        @Suppress("DEPRECATION")
        val progress = ProgressDialog(activity).apply {
            setMessage("Downloading v${release.version}…")
            setProgressStyle(ProgressDialog.STYLE_HORIZONTAL)
            setCancelable(false)
            show()
        }
        Thread {
            val file = try {
                val dir = File(activity.cacheDir, "updates").apply { mkdirs() }
                val out = File(dir, release.apkName)
                val conn = URL(release.apkUrl).openConnection() as HttpURLConnection
                conn.setRequestProperty("User-Agent", "MuseMultiAccount-Android")
                conn.instanceFollowRedirects = true
                conn.connectTimeout = 15_000
                conn.readTimeout = 30_000
                val total = conn.contentLengthLong
                conn.inputStream.use { input ->
                    out.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var downloaded = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (total > 0) {
                                val pct = (downloaded * 100 / total).toInt()
                                activity.runOnUiThread { progress.progress = pct }
                            }
                        }
                    }
                }
                out
            } catch (e: Exception) {
                null
            }
            activity.runOnUiThread {
                progress.dismiss()
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (file == null || !file.exists() || file.length() == 0L) {
                    Toast.makeText(
                        activity,
                        "Download failed. Try again later.",
                        Toast.LENGTH_LONG,
                    ).show()
                    return@runOnUiThread
                }
                val uri = FileProvider.getUriForFile(
                    activity,
                    "${activity.packageName}.fileprovider",
                    file,
                )
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                activity.startActivity(intent)
            }
        }.start()
    }
}
