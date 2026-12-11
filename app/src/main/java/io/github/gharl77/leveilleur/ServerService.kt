package io.github.gharl77.leveilleur

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.util.Base64
import android.util.Log
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/** Service au premier plan qui héberge l'interface web de réglages (port 8080). */
class ServerService : Service() {

    private var server: WebServer? = null
    private var mdns: MdnsResponder? = null
    private var lastName = ""
    private var scheduler: ScheduledExecutorService? = null
    private val nameListener: (AppSettings) -> Unit = { s ->
        if (s.deviceName != lastName) {
            lastName = s.deviceName
            mdns?.announce()
        }
    }

    override fun onCreate() {
        super.onCreate()
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, ClockActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, App.CHANNEL_SERVICE)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(L.s(R.string.app_name))
            .setContentText(L.s(R.string.notif_text, App.nameUrl()))
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        startForeground(1, n)
        try {
            server = WebServer(applicationContext).also { it.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false) }
        } catch (e: Exception) {
            Log.e(TAG, "Impossible de démarrer le serveur web", e)
        }
        lastName = SettingsStore.current.deviceName
        mdns = MdnsResponder(this).also { it.start() }
        SettingsStore.addListener(nameListener)

        // Vérification automatique des mises à jour : 1 min après le démarrage, puis toutes les 6 h
        scheduler = Executors.newSingleThreadScheduledExecutor().also {
            it.scheduleWithFixedDelay({
                if (SettingsStore.current.autoCheckUpdates) {
                    try { Updater.check() } catch (e: Exception) { Log.w(TAG, "Vérification des mises à jour : ${e.message}") }
                }
            }, 1, 6 * 60, TimeUnit.MINUTES)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        SettingsStore.removeListener(nameListener)
        scheduler?.shutdownNow()
        mdns?.stop()
        server?.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "LeVeilleur"

        fun start(context: Context) {
            context.startForegroundService(Intent(context, ServerService::class.java))
        }
    }
}

class WebServer(private val context: Context) : NanoHTTPD(App.WEB_PORT) {

    override fun serve(session: IHTTPSession): Response {
        return try {
            if (!authorized(session)) {
                return newFixedLengthResponse(Response.Status.UNAUTHORIZED, "text/plain; charset=utf-8", L.s(R.string.password_required))
                    .apply { addHeader("WWW-Authenticate", "Basic realm=\"Le Veilleur\", charset=\"UTF-8\"") }
            }
            route(session)
        } catch (e: Exception) {
            json(Response.Status.INTERNAL_ERROR, JSONObject().put("ok", false).put("error", e.message ?: e.toString()))
        }
    }

    /** Mot de passe facultatif, exigé seulement pour les accès depuis le réseau (pas depuis l'appareil). */
    private fun authorized(session: IHTTPSession): Boolean {
        val pwd = SettingsStore.current.webPassword
        if (pwd.isEmpty()) return true
        val ip = session.remoteIpAddress ?: ""
        if (ip == "127.0.0.1" || ip == "::1" || ip == "0:0:0:0:0:0:0:1") return true
        val header = session.headers["authorization"] ?: return false
        if (!header.startsWith("Basic ", ignoreCase = true)) return false
        val decoded = try {
            String(Base64.decode(header.substring(6).trim(), Base64.DEFAULT), Charsets.UTF_8)
        } catch (_: Exception) {
            return false
        }
        return decoded.substringAfter(':', "") == pwd
    }

    private fun route(session: IHTTPSession): Response {
        val uri = session.uri
        val method = session.method
        return when {
            method == Method.GET && (uri == "/" || uri == "/index.html") -> asset("web/index.html", "text/html; charset=utf-8")
            method == Method.GET && uri == "/api/settings" -> json(Response.Status.OK, settingsPayload())
            method == Method.POST && uri == "/api/settings" -> {
                val body = JSONObject(readBody(session))
                SettingsStore.update { it.merge(body) }
                json(Response.Status.OK, settingsPayload())
            }
            method == Method.GET && uri == "/api/entities" -> {
                val s = SettingsStore.current
                val client = HaClient(s)
                val list = client.states().sortedBy { it.entityId }
                // Un switch est proposé s'il est l'entité principale d'un appareil, et pas un port réseau
                val physical = client.physicalSwitches(list)
                    ?.filter { id -> list.firstOrNull { it.entityId == id }?.deviceClass != "switch" }?.toSet()
                val arr = JSONArray(list.map { e ->
                    e.toJson().apply {
                        // true / false pour les switch si on a pu les classer ; absent sinon
                        if (e.domain == "switch" && physical != null) put("physical", e.entityId in physical)
                    }
                })
                json(Response.Status.OK, JSONObject().put("ok", true).put("physicalKnown", physical != null).put("physicalError", client.lastRegistryError ?: JSONObject.NULL).put("entities", arr))
            }
            method == Method.POST && uri == "/api/ha/test" -> {
                // Teste l'adresse / le jeton fournis, ou ceux déjà enregistrés
                val body = JSONObject(readBody(session).ifBlank { "{}" })
                val s = SettingsStore.current
                val url = body.optString("haUrl").trim().trimEnd('/').ifBlank { s.haUrl }
                // Le jeton enregistré n'est utilisé que pour l'adresse enregistrée
                val token = body.optString("haToken").trim()
                    .ifBlank { if (url == s.haUrl) s.haToken else "" }
                try {
                    val (name, version) = HaClient(url, token).ping()
                    json(Response.Status.OK, JSONObject().put("ok", true).put("message", L.s(R.string.ha_connected, name, version)))
                } catch (e: Exception) {
                    json(Response.Status.OK, JSONObject().put("ok", false).put("message", e.message))
                }
            }
            method == Method.GET && uri == "/api/update" -> json(Response.Status.OK, Updater.statusJson(context))
            method == Method.POST && uri == "/api/update/check" -> {
                try { Updater.check() } catch (_: Exception) { }
                json(Response.Status.OK, Updater.statusJson(context))
            }
            method == Method.POST && uri == "/api/update/install" -> {
                Updater.install(context)
                json(Response.Status.OK, Updater.statusJson(context))
            }
            method == Method.POST && uri == "/api/update/relaunch" -> {
                Updater.openRelaunchSettings(context)
                json(Response.Status.OK, Updater.statusJson(context))
            }
            method == Method.POST && uri == "/api/alarm/test" -> {
                AlarmActivity.test(context)
                json(Response.Status.OK, JSONObject().put("ok", true))
            }
            else -> newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Not found")
        }
    }

    private fun settingsPayload(): JSONObject {
        val s = SettingsStore.current
        val next = SettingsStore.nextAlarm(s)
        return JSONObject()
            .put("ok", true)
            .put("settings", s.toJson(includeSecrets = false))
            .put("nextAlarm", next?.timeMillis ?: JSONObject.NULL)
            .put("webUrl", App.webUrl())
            .put("nameUrl", App.nameUrl())
            .put("styles", JSONArray(AppSettings.CLOCK_STYLES))
            .put("version", BuildConfig.VERSION_NAME)
            .put("lang", L.lang(s))
            .put("update", Updater.statusJson(context))
    }

    /** Lit le corps en UTF-8 (NanoHTTPD suppose sinon de l'ASCII). */
    private fun readBody(session: IHTTPSession): String {
        val len = session.headers["content-length"]?.toIntOrNull() ?: return ""
        if (len <= 0) return ""
        require(len <= 256 * 1024) { "Request too large" }
        val buf = ByteArray(len)
        var read = 0
        val input = session.inputStream
        while (read < len) {
            val n = input.read(buf, read, len - read)
            if (n < 0) break
            read += n
        }
        return String(buf, 0, read, Charsets.UTF_8)
    }

    private fun asset(path: String, mime: String): Response {
        val bytes = context.assets.open(path).use { it.readBytes() }
        return newFixedLengthResponse(Response.Status.OK, mime, bytes.inputStream(), bytes.size.toLong())
            .apply { addHeader("Cache-Control", "no-store") }
    }

    private fun json(status: Response.Status, o: JSONObject): Response =
        newFixedLengthResponse(status, "application/json; charset=utf-8", o.toString())
            .apply { addHeader("Cache-Control", "no-store") }
}
