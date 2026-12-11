package io.github.gharl77.leveilleur

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Mises à jour depuis les versions publiées sur GitHub (gharl77/le-veilleur).
 * Versions au format année.mois.n (ex. 2026.12.1), étiquettes « v2026.12.1 ».
 */
object Updater {
    data class Release(val version: String, val notes: String, val apkUrl: String?, val pageUrl: String, val date: String)

    /** idle, checking, downloading, permission, confirm, installing, error */
    @Volatile var state: String = "idle"
        private set
    @Volatile var progress: Int = 0
        private set
    @Volatile var error: String? = null
        private set
    @Volatile var latest: Release? = null
        private set
    @Volatile var lastCheck: Long = 0L
        private set

    private const val TAG = "LeVeilleur"
    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    }

    val current: String get() = BuildConfig.VERSION_NAME

    fun available(): Boolean = latest?.let { compare(it.version, current) > 0 } ?: false

    /** Compare deux versions « 2026.12.1 » champ par champ. */
    fun compare(a: String, b: String): Int {
        val x = a.trim().removePrefix("v").split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.trim().removePrefix("v").split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val c = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return 0
    }

    /** Le relancement automatique après une mise à jour exige « Afficher par-dessus d'autres applis ». */
    fun canRelaunch(ctx: Context) = Settings.canDrawOverlays(ctx)

    /** Ouvre l'écran système pour autoriser le relancement automatique. */
    fun openRelaunchSettings(ctx: Context) {
        try {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            Log.w(TAG, "overlay settings", e)
        }
    }

    fun statusJson(ctx: Context): JSONObject {
        val r = latest
        return JSONObject()
            .put("current", current)
            .put("repo", BuildConfig.UPDATE_REPO)
            .put("latest", r?.version ?: JSONObject.NULL)
            .put("notes", r?.notes ?: "")
            .put("url", r?.pageUrl ?: "https://github.com/${BuildConfig.UPDATE_REPO}/releases")
            .put("date", r?.date ?: "")
            .put("available", available())
            .put("state", state)
            .put("progress", progress)
            .put("error", error ?: JSONObject.NULL)
            .put("lastCheck", lastCheck)
            .put("autoRelaunch", canRelaunch(ctx))
    }

    /** Interroge GitHub pour la dernière version publiée (appel bloquant). */
    @Synchronized
    fun check(): Release {
        if (state == "idle" || state == "error") state = "checking"
        try {
            val req = Request.Builder()
                .url("${BuildConfig.UPDATE_API}/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "LeVeilleur/$current")
                .build()
            http.newCall(req).execute().use { resp ->
                if (resp.code == 404) throw Exception(L.s(R.string.upd_no_release))
                if (!resp.isSuccessful) throw Exception("HTTP ${resp.code}")
                val o = JSONObject(resp.body!!.string())
                val assets = o.optJSONArray("assets")
                var apk: String? = null
                if (assets != null) for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.optString("name").endsWith(".apk")) { apk = a.optString("browser_download_url"); break }
                }
                val r = Release(
                    version = o.optString("tag_name").removePrefix("v"),
                    notes = o.optString("body"),
                    apkUrl = apk,
                    pageUrl = o.optString("html_url"),
                    date = o.optString("published_at"),
                )
                latest = r
                lastCheck = System.currentTimeMillis()
                error = null
                if (state == "checking") state = "idle"
                return r
            }
        } catch (e: Exception) {
            if (state == "checking") state = "idle"
            error = e.message
            throw e
        }
    }

    /** Télécharge et installe la dernière version (en arrière-plan). */
    fun install(context: Context) {
        if (state == "downloading" || state == "installing") return
        val ctx = context.applicationContext
        state = "downloading"
        progress = 0
        error = null
        Thread {
            try {
                val r = latest?.takeIf { lastCheck > System.currentTimeMillis() - 10 * 60_000 } ?: check()
                if (compare(r.version, current) <= 0) { state = "idle"; return@Thread }
                val url = r.apkUrl ?: throw Exception(L.s(R.string.upd_no_apk))

                if (!ctx.packageManager.canRequestPackageInstalls()) {
                    // L'utilisateur doit autoriser l'installation d'applis pour Le Veilleur
                    state = "permission"
                    error = L.s(R.string.upd_permission)
                    ctx.startActivity(
                        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                    return@Thread
                }

                val file = File(ctx.cacheDir, "update.apk")
                download(url, file)
                verify(ctx, file)
                state = "installing"
                commit(ctx, file)
            } catch (e: Exception) {
                Log.e(TAG, "Mise à jour", e)
                error = e.message ?: e.toString()
                state = "error"
            }
        }.start()
    }

    private fun download(url: String, file: File) {
        val req = Request.Builder().url(url).header("User-Agent", "LeVeilleur/$current").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw Exception(L.s(R.string.upd_download_failed, "HTTP ${resp.code}"))
            val body = resp.body!!
            val total = body.contentLength()
            body.byteStream().use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) progress = (done * 100 / total).toInt()
                    }
                }
            }
        }
        progress = 100
    }

    /** Vérifie que l'APK est bien Le Veilleur, dans une version plus récente. */
    private fun verify(ctx: Context, file: File) {
        val info = ctx.packageManager.getPackageArchiveInfo(file.path, 0)
            ?: throw Exception(L.s(R.string.upd_bad_apk))
        @Suppress("DEPRECATION")
        val newCode = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        if (info.packageName != ctx.packageName || newCode <= BuildConfig.VERSION_CODE) {
            throw Exception(L.s(R.string.upd_bad_apk))
        }
    }

    private fun commit(ctx: Context, file: File) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            .apply { setAppPackageName(ctx.packageName) }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val pi = PendingIntent.getBroadcast(
                ctx, id, Intent(ctx, InstallReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            session.commit(pi.intentSender)
        }
    }

    internal fun onStatus(ctx: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // Android demande une confirmation à l'écran de l'appareil
                state = "confirm"
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { ctx.startActivity(it) }
            }
            PackageInstaller.STATUS_SUCCESS -> state = "idle"
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "code $status"
                error = L.s(R.string.upd_failed, msg)
                state = "error"
            }
        }
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Updater.onStatus(context, intent)
}
