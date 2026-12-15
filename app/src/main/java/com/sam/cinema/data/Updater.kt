package com.sam.cinema.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * Self-update from GitHub Releases.
 *
 * Every release made by release.sh carries an `update.json` next to the APK. We read it through
 * the "latest/download" link (served by GitHub's CDN, so it is not limited to 60 checks an hour
 * like the GitHub API), download the APK, check its SHA-256 and hand it to Android's installer.
 * Android only accepts it if it is signed with the same key as the installed app.
 */
object Updater {
    private const val REPO = "bhsam787/sam-cinema"
    private const val INFO_URL = "https://github.com/$REPO/releases/latest/download/update.json"

    data class Release(
        val versionCode: Long,
        val versionName: String,
        val notes: String,
        val apkUrl: String,
        val size: Long,
        val sha256: String,
    )

    private fun dir(ctx: Context): File =
        // Android 6's installer can't read our private files; it needs a plain file it can open.
        if (Build.VERSION.SDK_INT < 24) File(ctx.externalCacheDir ?: ctx.cacheDir, "updates")
        else File(ctx.cacheDir, "updates")

    /** Removes a downloaded update (installed or abandoned): nothing stays on the TV. */
    fun cleanup(ctx: Context) {
        dir(ctx).deleteRecursively()
    }

    fun installedVersionCode(ctx: Context): Long {
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        @Suppress("DEPRECATION")
        return if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    }

    fun installedVersionName(ctx: Context): String =
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""

    /** The latest published release. Throws when GitHub can't be reached. */
    suspend fun latest(): Release = withContext(Dispatchers.IO) {
        val json = Net.client.newCall(Request.Builder().url(INFO_URL).build()).execute().use {
            if (!it.isSuccessful) error("HTTP ${it.code}")
            it.body!!.string()
        }
        val o = JSONObject(json)
        Release(
            versionCode = o.getLong("versionCode"),
            versionName = o.getString("versionName"),
            notes = o.optString("notes"),
            apkUrl = o.getString("apk"),
            size = o.optLong("size"),
            sha256 = o.getString("sha256").lowercase(),
        )
    }

    /** The newer release, or null when up to date / offline / GitHub unreachable. */
    suspend fun check(ctx: Context): Release? =
        runCatching { latest() }.getOrNull()?.takeIf { it.versionCode > installedVersionCode(ctx) }

    /** Downloads and verifies the APK. [onProgress] gets 0..1 (or -1 when the size is unknown). */
    suspend fun download(ctx: Context, r: Release, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        cleanup(ctx)
        val out = File(dir(ctx).apply { mkdirs() }, "SamCinema-${r.versionName}.apk")
        val digest = MessageDigest.getInstance("SHA-256")
        Net.client.newCall(Request.Builder().url(r.apkUrl).build()).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            val body = resp.body!!
            val total = body.contentLength().takeIf { it > 0 } ?: r.size
            body.byteStream().use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastShown = -1
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        done += n
                        val pct = if (total > 0) (done * 100 / total).toInt() else -1
                        if (pct != lastShown) {
                            lastShown = pct
                            withContext(Dispatchers.Main) { onProgress(if (pct < 0) -1f else pct / 100f) }
                        }
                    }
                }
            }
        }
        val got = digest.digest().joinToString("") { "%02x".format(it) }
        if (got != r.sha256) {
            out.delete()
            error("The download was damaged (checksum mismatch)")
        }
        if (Build.VERSION.SDK_INT < 24) out.setReadable(true, false)
        out
    }

    /** Android 8+ asks once per app whether it may install apps. */
    fun canInstall(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    /** Opens the "Install unknown apps" switch for Sam Cinema. False if the TV has no such screen. */
    fun openInstallPermission(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 26) return false
        return try {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }

    /** Hands the APK to Android's installer, which shows its own "Install" screen. */
    fun install(ctx: Context, apk: File) {
        val uri = if (Build.VERSION.SDK_INT >= 24)
            FileProvider.getUriForFile(ctx, "${ctx.packageName}.updates", apk)
        else Uri.fromFile(apk)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
