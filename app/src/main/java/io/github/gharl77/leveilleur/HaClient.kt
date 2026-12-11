package io.github.gharl77.leveilleur

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** État simplifié d'une entité Home Assistant. */
data class HaState(
    val entityId: String,
    val state: String,
    val name: String,
    val unit: String,
    val deviceClass: String,
) {
    val domain: String get() = entityId.substringBefore('.')
    val isOn: Boolean get() = state in setOf("on", "open", "opening", "unlocked", "playing", "home")
    val available: Boolean get() = state != "unavailable" && state != "unknown"

    fun toJson(): JSONObject = JSONObject()
        .put("entity_id", entityId)
        .put("state", state)
        .put("name", name)
        .put("unit", unit)
        .put("device_class", deviceClass)
        .put("domain", domain)

    companion object {
        fun fromJson(o: JSONObject): HaState {
            val attrs = o.optJSONObject("attributes") ?: JSONObject()
            val id = o.optString("entity_id")
            return HaState(
                entityId = id,
                state = o.optString("state"),
                name = attrs.optString("friendly_name").ifBlank { id },
                unit = attrs.optString("unit_of_measurement"),
                deviceClass = attrs.optString("device_class"),
            )
        }
    }
}

class HaException(message: String) : IOException(message)

/** Client REST minimal pour Home Assistant (jeton d'accès longue durée). */
class HaClient(private val baseUrl: String, private val token: String) {

    constructor(s: AppSettings) : this(s.haUrl, s.haToken)

    /** Nom et version de Home Assistant. */
    fun ping(): Pair<String, String> {
        val o = JSONObject(request("GET", "/api/config"))
        return o.optString("location_name", "Home Assistant") to o.optString("version")
    }

    fun state(entityId: String): HaState = HaState.fromJson(JSONObject(request("GET", "/api/states/$entityId")))

    fun states(): List<HaState> {
        val a = JSONArray(request("GET", "/api/states"))
        return (0 until a.length()).map { HaState.fromJson(a.getJSONObject(it)) }
    }

    var lastRegistryError: String? = null
        private set

    /**
     * Interrupteurs « physiques » : entité principale d'un appareil réel (prise, interrupteur mural…),
     * pas une option de configuration (LED, mode nuit, détection…) ni un service.
     * Lit le registre des entités par WebSocket (accessible sans compte administrateur).
     * Renvoie null si le registre est inaccessible.
     */
    fun physicalSwitches(states: List<HaState>): Set<String>? = try {
        val res = ws(
            listOf(
                JSONObject().put("type", "config/entity_registry/list_for_display"),
                JSONObject().put("type", "config/device_registry/list"),
            )
        )
        val entities = res[0].optJSONObject("result")?.optJSONArray("entities")
            ?: throw HaException(L.s(R.string.err_registry))
        // Registre des appareils : facultatif (peut être réservé aux administrateurs)
        val devices = if (res[1].optBoolean("success")) res[1].optJSONArray("result") else null
        val serviceDevices = mutableSetOf<String>()
        val deviceNames = mutableMapOf<String, String>()
        if (devices != null) for (i in 0 until devices.length()) {
            val d = devices.getJSONObject(i)
            val id = d.optString("id")
            if (d.optString("entry_type") == "service") serviceDevices += id
            deviceNames[id] = d.optString("name_by_user").takeIf { it.isNotBlank() && it != "null" }
                ?: d.optString("name")
        }
        val friendly = states.associate { it.entityId to it.name }
        val out = mutableSetOf<String>()
        for (i in 0 until entities.length()) {
            val e = entities.getJSONObject(i)
            val id = e.optString("ei")
            if (!id.startsWith("switch.")) continue
            val dev = e.optString("di").takeIf { it.isNotBlank() } ?: continue // pas d'appareil : interrupteur virtuel
            if (e.has("ec") || e.optBoolean("hb")) continue                   // option de config / diagnostic, ou masqué
            if (dev in serviceDevices) continue                                // service (Pi-hole, cloud…)
            val main = if (e.optBoolean("hn")) {
                e.optString("en").isEmpty()          // entité principale : pas de nom propre
            } else {
                deviceNames[dev]?.let { it == friendly[id] } ?: true
            }
            if (main) out += id
        }
        lastRegistryError = null
        out
    } catch (e: Exception) {
        lastRegistryError = e.message
        null
    }

    /** Envoie des commandes WebSocket (après authentification) et renvoie leurs résultats dans l'ordre. */
    private fun ws(commands: List<JSONObject>): List<JSONObject> {
        val wsUrl = baseUrl.trimEnd('/').replaceFirst(Regex("^http", RegexOption.IGNORE_CASE), "ws") + "/api/websocket"
        val http = OkHttpClient.Builder().readTimeout(20, TimeUnit.SECONDS).build()
        val done = CountDownLatch(1)
        val results = java.util.concurrent.ConcurrentHashMap<Int, JSONObject>()
        var error: String? = null
        val socket = http.newWebSocket(Request.Builder().url(wsUrl).build(), object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val o = try { JSONObject(text) } catch (_: Exception) { return }
                when (o.optString("type")) {
                    "auth_required" -> webSocket.send(JSONObject().put("type", "auth").put("access_token", token).toString())
                    "auth_invalid" -> { error = L.s(R.string.err_401); done.countDown() }
                    "auth_ok" -> commands.forEachIndexed { i, c ->
                        webSocket.send(JSONObject(c.toString()).put("id", i + 1).toString())
                    }
                    "result" -> {
                        results[o.optInt("id")] = o
                        if (results.size == commands.size) done.countDown()
                    }
                }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                error = t.message ?: L.s(R.string.err_network)
                done.countDown()
            }
        })
        try {
            val finished = done.await(25, TimeUnit.SECONDS)
            error?.let { throw HaException(it) }
            if (!finished) throw HaException(L.s(R.string.err_timeout))
            return commands.indices.map { results.getValue(it + 1) }
        } finally {
            socket.close(1000, null)
            http.dispatcher.executorService.shutdown()
        }
    }

    /** Bascule une entité selon son domaine. */
    fun toggle(entityId: String) {
        val domain = entityId.substringBefore('.')
        val (svcDomain, service) = when (domain) {
            "script" -> "script" to "turn_on"
            "scene" -> "scene" to "turn_on"
            "button", "input_button" -> domain to "press"
            "cover" -> "cover" to "toggle"
            "lock" -> {
                val st = state(entityId)
                "lock" to if (st.state == "locked") "unlock" else "lock"
            }
            "light", "switch", "input_boolean", "fan", "media_player", "climate", "humidifier" -> domain to "toggle"
            else -> "homeassistant" to "toggle"
        }
        request("POST", "/api/services/$svcDomain/$service", JSONObject().put("entity_id", entityId).toString())
    }

    private fun request(method: String, path: String, body: String? = null): String {
        if (baseUrl.isBlank() || token.isBlank()) throw HaException(L.s(R.string.err_not_configured))
        val conn = try {
            URL(baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection
        } catch (e: Exception) {
            throw HaException(L.s(R.string.err_bad_url, baseUrl))
        }
        try {
            conn.requestMethod = method
            conn.connectTimeout = 5000
            conn.readTimeout = 8000
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Content-Type", "application/json")
            if (body != null) {
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            if (code == 401) throw HaException(L.s(R.string.err_401))
            if (code == 404) throw HaException(L.s(R.string.err_404, path))
            if (code !in 200..299) throw HaException(L.s(R.string.err_http, code))
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: HaException) {
            throw e
        } catch (e: java.net.UnknownHostException) {
            throw HaException(L.s(R.string.err_unknown_host, e.message ?: baseUrl))
        } catch (e: java.net.SocketTimeoutException) {
            throw HaException(L.s(R.string.err_timeout))
        } catch (e: java.net.ConnectException) {
            throw HaException(L.s(R.string.err_connect))
        } catch (e: IOException) {
            throw HaException(e.message ?: L.s(R.string.err_network))
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        /** Icône (emoji) par défaut selon le domaine. */
        fun defaultIcon(entityId: String): String = when (entityId.substringBefore('.')) {
            "light" -> "💡"
            "switch" -> "🔌"
            "fan" -> "🌀"
            "cover" -> "🪟"
            "lock" -> "🔒"
            "script" -> "▶️"
            "scene" -> "🎬"
            "media_player" -> "📺"
            "climate" -> "🌡️"
            "button", "input_button" -> "🔘"
            else -> "⚡"
        }
    }
}
