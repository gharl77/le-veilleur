package io.github.gharl77.leveilleur

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.concurrent.CopyOnWriteArrayList

/** Une alarme. [days] : 1 = lundi … 7 = dimanche ; vide = une seule fois. */
data class Alarm(
    val id: String,
    val hour: Int,
    val minute: Int,
    val days: Set<Int> = emptySet(),
    val enabled: Boolean = true,
    val label: String = "",
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("hour", hour)
        .put("minute", minute)
        .put("days", JSONArray(days.sorted()))
        .put("enabled", enabled)
        .put("label", label)

    companion object {
        fun fromJson(o: JSONObject): Alarm {
            val d = o.optJSONArray("days") ?: JSONArray()
            val days = (0 until d.length()).map { d.getInt(it) }.filter { it in 1..7 }.toSet()
            return Alarm(
                id = o.optString("id").ifBlank { newId() },
                hour = o.optInt("hour", 7).coerceIn(0, 23),
                minute = o.optInt("minute", 0).coerceIn(0, 59),
                days = days,
                enabled = o.optBoolean("enabled", true),
                label = o.optString("label").take(40),
            )
        }

        fun newId(): String = java.lang.Long.toString(System.nanoTime() and 0xFFFFFFFFFFL, 36)
    }
}

/** Un bouton Home Assistant affiché au toucher. */
data class HaButton(val entityId: String, val label: String = "", val icon: String = "") {
    fun toJson(): JSONObject = JSONObject()
        .put("entityId", entityId)
        .put("label", label)
        .put("icon", icon)

    companion object {
        fun fromJson(o: JSONObject) = HaButton(
            entityId = o.optString("entityId").trim(),
            label = o.optString("label").take(24),
            icon = o.optString("icon").take(8),
        )
    }
}

data class AppSettings(
    val clockStyle: String = "digital",
    val clockColor: String = "#FFFFFF",
    val use24h: Boolean = true,
    val showSeconds: Boolean = false,
    val showDate: Boolean = true,
    val alarms: List<Alarm> = emptyList(),
    val alarmVolume: Int = 70,
    val snoozeMinutes: Int = 9,
    val alarmMaxMinutes: Int = 10,
    val snoozeUntil: Long = 0L,
    val haUrl: String = "",
    val haToken: String = "",
    val tempEntity: String = "",
    val humidityEntity: String = "",
    val buttons: List<HaButton> = emptyList(),
    val overlayTimeout: Int = 10,
    val webPassword: String = "",
    val deviceName: String = "veilleur",
    val language: String = "auto",
    val autoCheckUpdates: Boolean = true,
    val brightness: Int = 80,
    val nightEnabled: Boolean = false,
    val nightStart: Int = 22 * 60,
    val nightEnd: Int = 7 * 60,
    val nightBrightness: Int = 10,
) {
    val haConfigured: Boolean get() = haUrl.isNotBlank() && haToken.isNotBlank()

    /** JSON complet, secrets compris (stockage interne seulement). */
    fun toJson(includeSecrets: Boolean = true): JSONObject {
        val o = JSONObject()
            .put("clockStyle", clockStyle)
            .put("clockColor", clockColor)
            .put("use24h", use24h)
            .put("showSeconds", showSeconds)
            .put("showDate", showDate)
            .put("alarms", JSONArray(alarms.map { it.toJson() }))
            .put("alarmVolume", alarmVolume)
            .put("snoozeMinutes", snoozeMinutes)
            .put("alarmMaxMinutes", alarmMaxMinutes)
            .put("snoozeUntil", snoozeUntil)
            .put("haUrl", haUrl)
            .put("tempEntity", tempEntity)
            .put("humidityEntity", humidityEntity)
            .put("buttons", JSONArray(buttons.map { it.toJson() }))
            .put("overlayTimeout", overlayTimeout)
            .put("deviceName", deviceName)
            .put("language", language)
            .put("autoCheckUpdates", autoCheckUpdates)
            .put("brightness", brightness)
            .put("nightEnabled", nightEnabled)
            .put("nightStart", nightStart)
            .put("nightEnd", nightEnd)
            .put("nightBrightness", nightBrightness)
        if (includeSecrets) {
            o.put("haToken", haToken).put("webPassword", webPassword)
        } else {
            o.put("haTokenSet", haToken.isNotBlank()).put("webPasswordSet", webPassword.isNotBlank())
        }
        return o
    }

    /**
     * Fusionne un JSON reçu (interface web) dans les réglages actuels.
     * Les secrets ne sont remplacés que s'ils sont fournis et non vides ;
     * haTokenClear / webPasswordClear les effacent.
     */
    fun merge(o: JSONObject): AppSettings {
        fun str(key: String, cur: String) = if (o.has(key)) o.optString(key).trim() else cur
        fun bool(key: String, cur: Boolean) = if (o.has(key)) o.optBoolean(key, cur) else cur
        fun int(key: String, cur: Int, min: Int, max: Int) =
            if (o.has(key)) o.optInt(key, cur).coerceIn(min, max) else cur

        val newAlarms = o.optJSONArray("alarms")?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(Alarm::fromJson) }.take(20)
        } ?: alarms
        val newButtons = o.optJSONArray("buttons")?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(HaButton::fromJson) }
                .filter { it.entityId.isNotBlank() }.take(4)
        } ?: buttons

        val newUrl = str("haUrl", haUrl).trimEnd('/')
        val token = when {
            o.optBoolean("haTokenClear") -> ""
            o.optString("haToken").isNotBlank() -> o.optString("haToken").trim()
            // Nouvelle adresse sans nouveau jeton : on n'envoie pas l'ancien jeton ailleurs
            newUrl != haUrl -> ""
            else -> haToken
        }
        val pwd = when {
            o.optBoolean("webPasswordClear") -> ""
            o.optString("webPassword").isNotBlank() -> o.optString("webPassword")
            else -> webPassword
        }
        val style = str("clockStyle", clockStyle).takeIf { it in CLOCK_STYLES } ?: clockStyle
        val color = str("clockColor", clockColor).takeIf { Regex("^#[0-9A-Fa-f]{6}$").matches(it) } ?: clockColor

        return copy(
            clockStyle = style,
            clockColor = color,
            use24h = bool("use24h", use24h),
            showSeconds = bool("showSeconds", showSeconds),
            showDate = bool("showDate", showDate),
            alarms = newAlarms,
            alarmVolume = int("alarmVolume", alarmVolume, 0, 100),
            snoozeMinutes = int("snoozeMinutes", snoozeMinutes, 1, 60),
            alarmMaxMinutes = int("alarmMaxMinutes", alarmMaxMinutes, 1, 60),
            haUrl = newUrl,
            haToken = token,
            tempEntity = str("tempEntity", tempEntity),
            humidityEntity = str("humidityEntity", humidityEntity),
            buttons = newButtons,
            overlayTimeout = int("overlayTimeout", overlayTimeout, 3, 120),
            webPassword = pwd,
            deviceName = if (o.has("deviceName")) sanitizeName(o.optString("deviceName")) ?: deviceName else deviceName,
            language = str("language", language).takeIf { it in setOf("auto", "fr", "en") } ?: language,
            autoCheckUpdates = bool("autoCheckUpdates", autoCheckUpdates),
            brightness = int("brightness", brightness, 1, 100),
            nightEnabled = bool("nightEnabled", nightEnabled),
            nightStart = int("nightStart", nightStart, 0, 1439),
            nightEnd = int("nightEnd", nightEnd, 0, 1439),
            nightBrightness = int("nightBrightness", nightBrightness, 1, 100),
            // Modifier les alarmes annule un éventuel rappel en cours
            snoozeUntil = if (newAlarms != alarms) 0L else snoozeUntil,
        )
    }

    /** Vrai si [minuteOfDay] tombe dans la plage de nuit (qui peut passer minuit). */
    fun isNight(minuteOfDay: Int): Boolean {
        if (!nightEnabled || nightStart == nightEnd) return false
        return if (nightStart < nightEnd) minuteOfDay in nightStart until nightEnd
        else minuteOfDay >= nightStart || minuteOfDay < nightEnd
    }

    fun brightnessAt(minuteOfDay: Int): Int = if (isNight(minuteOfDay)) nightBrightness else brightness

    companion object {
        /** Nom d'hôte valide (a-z, 0-9, tirets), ou null s'il ne reste rien. */
        fun sanitizeName(raw: String): String? {
            val n = java.text.Normalizer.normalize(raw.trim().lowercase(), java.text.Normalizer.Form.NFD)
                .replace(Regex("\\p{M}+"), "")
                .replace(Regex("[^a-z0-9-]+"), "-")
                .replace(Regex("-+"), "-")
                .trim('-')
                .take(63)
                .trim('-')
            return n.ifEmpty { null }
        }

        val CLOCK_STYLES = listOf("digital", "thin", "analog", "segment", "words")

        fun fromJson(o: JSONObject): AppSettings {
            val base = AppSettings().merge(o)
            return base.copy(snoozeUntil = o.optLong("snoozeUntil", 0L))
        }
    }
}

/** Prochaine occurrence d'une alarme ou d'un rappel. */
data class NextAlarm(val timeMillis: Long, val alarm: Alarm?, val isSnooze: Boolean)

object SettingsStore {
    private const val PREFS = "veilleur"
    private const val KEY = "settings"

    private lateinit var appContext: Context
    @Volatile
    var current: AppSettings = AppSettings()
        private set

    private val listeners = CopyOnWriteArrayList<(AppSettings) -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    fun init(context: Context) {
        appContext = context.applicationContext
        val raw = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        current = try {
            if (raw != null) AppSettings.fromJson(JSONObject(raw)) else AppSettings()
        } catch (e: Exception) {
            AppSettings()
        }
    }

    @Synchronized
    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(current)
        current = next
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, next.toJson(includeSecrets = true).toString()).apply()
        AlarmScheduler.schedule(appContext)
        main.post { listeners.forEach { it(next) } }
    }

    fun addListener(l: (AppSettings) -> Unit) { listeners.add(l) }
    fun removeListener(l: (AppSettings) -> Unit) { listeners.remove(l) }

    /** Calcule la prochaine alarme active (rappel compris) après [now]. */
    fun nextAlarm(s: AppSettings = current, now: Long = System.currentTimeMillis()): NextAlarm? {
        var best: NextAlarm? = null
        if (s.snoozeUntil > now) best = NextAlarm(s.snoozeUntil, null, true)
        for (a in s.alarms) {
            if (!a.enabled) continue
            val t = nextOccurrence(a, now)
            if (best == null || t < best.timeMillis) best = NextAlarm(t, a, false)
        }
        return best
    }

    fun nextOccurrence(a: Alarm, now: Long): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = now
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        c.set(Calendar.HOUR_OF_DAY, a.hour)
        c.set(Calendar.MINUTE, a.minute)
        for (i in 0..7) {
            if (c.timeInMillis > now) {
                // Calendar : dimanche = 1 … samedi = 7  →  lundi = 1 … dimanche = 7
                val dow = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1
                if (a.days.isEmpty() || dow in a.days) return c.timeInMillis
            }
            c.add(Calendar.DAY_OF_YEAR, 1)
            c.set(Calendar.HOUR_OF_DAY, a.hour)
            c.set(Calendar.MINUTE, a.minute)
        }
        return c.timeInMillis
    }
}
