package io.github.gharl77.leveilleur

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class ClockActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()

    private lateinit var clock: ClockView
    private lateinit var alarmLabel: TextView
    private lateinit var climateLabel: TextView
    private lateinit var overlay: FrameLayout
    private lateinit var buttonRow: LinearLayout
    private lateinit var messageView: TextView
    private lateinit var infoView: TextView
    private lateinit var brightnessBar: SeekBar
    private lateinit var brightnessLabel: TextView
    private var appliedBrightness = -1

    private val buttonViews = mutableMapOf<String, ButtonHolder>()
    private val states = mutableMapOf<String, HaState>()
    private var resumed = false

    private var currentLang = ""
    private val settingsListener: (AppSettings) -> Unit = { s ->
        // Changement de langue : on reconstruit l'écran
        if (L.lang(s) != currentLang) recreate() else applySettings(s)
    }

    private val hideOverlay = Runnable { setOverlayVisible(false) }

    private val climateLoop = object : Runnable {
        override fun run() {
            refreshClimate()
            handler.postDelayed(this, 60_000)
        }
    }
    private val alarmLoop = object : Runnable {
        override fun run() {
            updateAlarmLabel()
            applyBrightness()
            handler.postDelayed(this, 20_000)
        }
    }
    private val buttonLoop = object : Runnable {
        override fun run() {
            refreshButtons()
            handler.postDelayed(this, 5_000)
        }
    }

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(L.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        currentLang = L.lang()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildUi()
        SettingsStore.addListener(settingsListener)
        applySettings(SettingsStore.current)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        Ui.hideSystemBars(window)
        ServerService.start(this)
        handler.post(climateLoop)
        handler.post(alarmLoop)
    }

    override fun onPause() {
        resumed = false
        handler.removeCallbacks(climateLoop)
        handler.removeCallbacks(alarmLoop)
        setOverlayVisible(false)
        super.onPause()
    }

    override fun onDestroy() {
        SettingsStore.removeListener(settingsListener)
        handler.removeCallbacksAndMessages(null)
        io.shutdownNow()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) Ui.hideSystemBars(window)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Écran d'accueil possible : le retour ferme seulement la superposition.
        if (overlay.visibility == View.VISIBLE) setOverlayVisible(false)
    }

    // ---------- Construction de l'interface ----------

    private fun px(v: Float) = v // l'écran fait 960×480 : on travaille directement en pixels

    private fun label(sizePx: Float, color: Int = Color.WHITE) = TextView(this).apply {
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, sizePx)
        includeFontPadding = false
    }

    private fun buildUi() {
        val root = FrameLayout(this)
        clock = ClockView(this)
        root.addView(clock, FrameLayout.LayoutParams(-1, -1))

        alarmLabel = label(px(26f), Color.argb(200, 255, 255, 255))
        root.addView(alarmLabel, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply {
            setMargins(0, 16, 22, 0)
        })
        climateLabel = label(px(26f), Color.argb(200, 255, 255, 255))
        root.addView(climateLabel, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply {
            setMargins(22, 0, 0, 16)
        })

        // Superposition affichée au toucher
        overlay = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(225, 8, 10, 14))
            visibility = View.GONE
            isClickable = true
            setOnClickListener { setOverlayVisible(false) }
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        buttonRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        messageView = label(px(24f), Color.argb(220, 255, 255, 255)).apply {
            gravity = Gravity.CENTER
            setPadding(30, 0, 30, 0)
        }
        column.addView(buttonRow)
        column.addView(messageView, LinearLayout.LayoutParams(-1, -2))
        overlay.addView(column, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply { bottomMargin = 40 })

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(22, 0, 22, 18)
        }
        infoView = label(px(18f), Color.argb(140, 255, 255, 255))
        bottomBar.addView(infoView, LinearLayout.LayoutParams(0, -2, 1f))
        bottomBar.addView(pill(getString(R.string.overlay_alarms)) { openSettings("alarms") })
        bottomBar.addView(View(this), LinearLayout.LayoutParams(14, 1))
        bottomBar.addView(pill(getString(R.string.overlay_settings)) { openSettings("") })
        overlay.addView(bottomBar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        // Réglage rapide de la luminosité (jour ou nuit selon l'heure)
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(26, 6, 26, 6)
            background = GradientDrawable().apply {
                cornerRadius = 40f
                setColor(Color.argb(255, 32, 36, 42))
            }
            isClickable = true
        }
        topBar.addView(label(px(26f)).apply { text = "☀" })
        brightnessBar = SeekBar(this).apply {
            min = 1
            max = 100
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, value: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    setWindowBrightness(value)
                    brightnessLabel.text = "$value %"
                    bumpOverlayTimer()
                }
                override fun onStartTrackingTouch(sb: SeekBar) = bumpOverlayTimer()
                override fun onStopTrackingTouch(sb: SeekBar) {
                    val v = sb.progress
                    val night = SettingsStore.current.isNight(minuteOfDay())
                    SettingsStore.update { if (night) it.copy(nightBrightness = v) else it.copy(brightness = v) }
                }
            })
        }
        topBar.addView(brightnessBar, LinearLayout.LayoutParams(360, -2))
        brightnessLabel = label(px(20f), Color.argb(200, 255, 255, 255))
        topBar.addView(brightnessLabel, LinearLayout.LayoutParams(130, -2))
        overlay.addView(topBar, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = 18
        })

        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        root.setOnClickListener { setOverlayVisible(true) }
        setContentView(root)
    }

    private fun pill(text: String, onClick: () -> Unit) = label(px(24f)).apply {
        this.text = text
        gravity = Gravity.CENTER
        setPadding(28, 16, 28, 16)
        background = GradientDrawable().apply {
            cornerRadius = 40f
            setColor(Color.argb(255, 42, 47, 54))
        }
        setOnClickListener { bumpOverlayTimer(); onClick() }
    }

    private class ButtonHolder(val root: View, val circle: GradientDrawable, val icon: TextView, val state: TextView)

    private fun rebuildButtons(s: AppSettings) {
        buttonRow.removeAllViews()
        buttonViews.clear()
        if (!s.haConfigured || s.buttons.isEmpty()) return
        for (b in s.buttons) {
            val circle = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(OFF_COLOR)
            }
            val icon = label(px(58f)).apply {
                text = b.icon.ifBlank { HaClient.defaultIcon(b.entityId) }
                gravity = Gravity.CENTER
                background = circle
            }
            val name = label(px(22f)).apply {
                text = b.label.ifBlank { states[b.entityId]?.name ?: b.entityId.substringAfter('.') }
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, 12, 0, 2)
            }
            val state = label(px(17f), Color.argb(150, 255, 255, 255)).apply {
                gravity = Gravity.CENTER
                maxLines = 1
            }
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(icon, LinearLayout.LayoutParams(132, 132))
                addView(name, LinearLayout.LayoutParams(-1, -2))
                addView(state, LinearLayout.LayoutParams(-1, -2))
                setPadding(10, 0, 10, 0)
                setOnClickListener { onButton(b) }
            }
            buttonRow.addView(cell, LinearLayout.LayoutParams(210, ViewGroup.LayoutParams.WRAP_CONTENT))
            buttonViews[b.entityId] = ButtonHolder(cell, circle, icon, state)
            states[b.entityId]?.let { renderButton(b.entityId, it) }
        }
    }

    private fun renderButton(entityId: String, st: HaState?) {
        val h = buttonViews[entityId] ?: return
        when {
            st == null -> {
                h.circle.setColor(OFF_COLOR)
                h.state.text = "…"
                h.root.alpha = 1f
            }
            !st.available -> {
                h.circle.setColor(OFF_COLOR)
                h.state.text = getString(R.string.state_unavailable)
                h.root.alpha = 0.45f
            }
            else -> {
                h.circle.setColor(if (st.isOn) ON_COLOR else OFF_COLOR)
                h.state.text = stateText(st)
                h.root.alpha = 1f
            }
        }
    }

    private fun stateText(st: HaState) = when (st.state) {
        "on" -> getString(R.string.state_on)
        "off" -> getString(R.string.state_off)
        "open" -> getString(R.string.state_open)
        "closed" -> getString(R.string.state_closed)
        "locked" -> getString(R.string.state_locked)
        "unlocked" -> getString(R.string.state_unlocked)
        else -> if (st.domain in setOf("script", "scene", "button", "input_button")) "" else st.state
    }

    // ---------- Comportement ----------

    private fun minuteOfDay(): Int {
        val c = Calendar.getInstance()
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
    }

    private fun setWindowBrightness(percent: Int) {
        val lp = window.attributes
        lp.screenBrightness = (percent.coerceIn(1, 100) / 100f).coerceAtLeast(0.01f)
        window.attributes = lp
    }

    /** Applique la luminosité de jour ou de nuit selon l'heure. */
    private fun applyBrightness() {
        val s = SettingsStore.current
        val v = s.brightnessAt(minuteOfDay())
        if (v != appliedBrightness) {
            appliedBrightness = v
            setWindowBrightness(v)
        }
    }

    private fun applySettings(s: AppSettings) {
        appliedBrightness = -1
        applyBrightness()
        clock.settings = s
        rebuildButtons(s)
        updateAlarmLabel()
        refreshClimate()
        if (overlay.visibility == View.VISIBLE) updateOverlayText(s)
    }

    private fun setOverlayVisible(visible: Boolean) {
        handler.removeCallbacks(hideOverlay)
        handler.removeCallbacks(buttonLoop)
        if (visible) {
            updateOverlayText(SettingsStore.current)
            overlay.visibility = View.VISIBLE
            overlay.alpha = 0f
            overlay.animate().alpha(1f).setDuration(150).start()
            handler.post(buttonLoop)
            bumpOverlayTimer()
        } else {
            overlay.visibility = View.GONE
        }
        // La barre du bas du panneau occupe le coin de la température
        climateLabel.visibility = if (visible) View.INVISIBLE else View.VISIBLE
    }

    private fun bumpOverlayTimer() {
        handler.removeCallbacks(hideOverlay)
        handler.postDelayed(hideOverlay, SettingsStore.current.overlayTimeout * 1000L)
    }

    private fun updateOverlayText(s: AppSettings) {
        infoView.text = getString(R.string.overlay_web, App.nameUrl(), App.webUrl()) +
            if (Updater.available()) "\n" + getString(R.string.overlay_update, Updater.latest?.version ?: "") else ""
        val v = s.brightnessAt(minuteOfDay())
        brightnessBar.progress = v
        brightnessLabel.text = "$v %" + if (s.isNight(minuteOfDay())) "  🌙" else ""
        messageView.text = when {
            !s.haConfigured -> getString(R.string.ha_not_configured)
            s.buttons.isEmpty() -> getString(R.string.no_buttons)
            else -> ""
        }
        messageView.visibility = if (messageView.text.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun onButton(b: HaButton) {
        bumpOverlayTimer()
        val s = SettingsStore.current
        // Affichage immédiat, puis confirmation par Home Assistant
        states[b.entityId]?.let { st ->
            if (st.domain !in setOf("script", "scene", "button", "input_button")) {
                val flipped = st.copy(state = if (st.isOn) "off" else "on")
                renderButton(b.entityId, flipped)
            }
        }
        buttonViews[b.entityId]?.icon?.animate()?.scaleX(0.9f)?.scaleY(0.9f)?.setDuration(80)
            ?.withEndAction { buttonViews[b.entityId]?.icon?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(80)?.start() }
            ?.start()
        io.execute {
            try {
                HaClient(s).toggle(b.entityId)
                Thread.sleep(400)
                val st = HaClient(s).state(b.entityId)
                handler.post {
                    states[b.entityId] = st
                    renderButton(b.entityId, st)
                    showError(null)
                }
            } catch (e: Exception) {
                handler.post {
                    renderButton(b.entityId, states[b.entityId])
                    showError(e.message)
                }
            }
        }
    }

    private fun showError(msg: String?) {
        val s = SettingsStore.current
        if (msg == null) {
            updateOverlayText(s)
        } else {
            messageView.text = "⚠ $msg"
            messageView.visibility = View.VISIBLE
        }
    }

    private fun refreshButtons() {
        val s = SettingsStore.current
        if (!s.haConfigured || s.buttons.isEmpty()) return
        io.execute {
            val result = mutableMapOf<String, HaState>()
            var error: String? = null
            for (b in s.buttons) {
                try {
                    result[b.entityId] = HaClient(s).state(b.entityId)
                } catch (e: Exception) {
                    error = e.message
                }
            }
            handler.post {
                states.putAll(result)
                for (b in s.buttons) {
                    renderButton(b.entityId, states[b.entityId])
                    // Nom par défaut = nom convivial dans Home Assistant
                    if (b.label.isBlank()) {
                        (buttonViews[b.entityId]?.root as? LinearLayout)?.getChildAt(1)
                            ?.let { (it as TextView).text = states[b.entityId]?.name ?: b.entityId }
                    }
                }
                if (overlay.visibility == View.VISIBLE) showError(error)
            }
        }
    }

    private fun refreshClimate() {
        val s = SettingsStore.current
        if (!s.haConfigured || (s.tempEntity.isBlank() && s.humidityEntity.isBlank())) {
            climateLabel.text = ""
            return
        }
        io.execute {
            val parts = mutableListOf<String>()
            try {
                val client = HaClient(s)
                if (s.tempEntity.isNotBlank()) {
                    val t = client.state(s.tempEntity)
                    if (t.available) parts += "🌡 ${formatNumber(t.state)} ${t.unit.ifBlank { "°" }}"
                }
                if (s.humidityEntity.isNotBlank()) {
                    val hm = client.state(s.humidityEntity)
                    if (hm.available) parts += "💧 ${formatNumber(hm.state, 0)} ${hm.unit.ifBlank { "%" }}"
                }
            } catch (_: Exception) {
                // On garde la dernière valeur affichée si Home Assistant ne répond pas
                return@execute
            }
            handler.post { climateLabel.text = parts.joinToString("     ") }
        }
    }

    private fun formatNumber(raw: String, decimals: Int = 1): String {
        val v = raw.toDoubleOrNull() ?: return raw
        return String.format(L.locale(), "%.${decimals}f", v)
    }

    private fun updateAlarmLabel() {
        val s = SettingsStore.current
        val next = SettingsStore.nextAlarm(s)
        if (next == null) {
            alarmLabel.text = ""
            return
        }
        val pattern = if (s.use24h) "HH:mm" else "h:mm a"
        val time = SimpleDateFormat(pattern, L.locale()).format(Date(next.timeMillis))
        val within24h = next.timeMillis - System.currentTimeMillis() < 24 * 3600_000L
        val day = if (within24h) "" else
            SimpleDateFormat("EEE", L.locale()).format(Date(next.timeMillis)) + " "
        alarmLabel.text = (if (next.isSnooze) "💤 " else "⏰ ") + day + time
    }

    private fun openSettings(section: String) {
        setOverlayVisible(false)
        startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_SECTION, section))
    }

    companion object {
        private val ON_COLOR = Color.rgb(255, 179, 0)
        private val OFF_COLOR = Color.rgb(42, 47, 54)
    }
}
