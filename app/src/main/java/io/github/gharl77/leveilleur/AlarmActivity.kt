package io.github.gharl77.leveilleur

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Écran de sonnerie : heure, libellé, boutons Rappel / Arrêter. */
class AlarmActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var tone: ToneGenerator? = null
    private var volume = 0.15f
    private lateinit var timeView: TextView
    private lateinit var labelView: TextView
    private var isTest = false

    private val tick = object : Runnable {
        override fun run() {
            timeView.text = formatTime(System.currentTimeMillis())
            handler.postDelayed(this, 1000)
        }
    }
    private val ramp = object : Runnable {
        override fun run() {
            // Montée progressive du volume sur ~30 s
            volume = (volume + 0.05f).coerceAtMost(1f)
            player?.setVolume(volume, volume)
            if (volume < 1f) handler.postDelayed(this, 1500)
        }
    }
    private val beep = object : Runnable {
        override fun run() {
            tone?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 600)
            handler.postDelayed(this, 1200)
        }
    }
    private val autoStop = Runnable { finishAlarm() }

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(L.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )
        buildUi()
        handleIntent(intent)
        Ui.hideSystemBars(window)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        isTest = intent.getBooleanExtra(EXTRA_TEST, false)
        val s = SettingsStore.current
        val alarmId = intent.getStringExtra(EXTRA_ALARM_ID)
        val alarm = s.alarms.firstOrNull { it.id == alarmId }
        val snooze = intent.getBooleanExtra(EXTRA_SNOOZE, false)

        labelView.text = when {
            isTest -> getString(R.string.alarm_test)
            snooze -> getString(R.string.alarm_snooze_label)
            alarm != null && alarm.label.isNotBlank() -> alarm.label
            else -> getString(R.string.alarm_default)
        }

        if (!isTest) {
            AlarmScheduler.lastFiredAt = intent.getLongExtra(EXTRA_AT, System.currentTimeMillis())
            // Désactive une alarme ponctuelle, efface le rappel, puis reprogramme la suivante
            SettingsStore.update { cur ->
                cur.copy(
                    alarms = cur.alarms.map {
                        if (it.id == alarmId && it.days.isEmpty()) it.copy(enabled = false) else it
                    },
                    snoozeUntil = if (snooze) 0L else cur.snoozeUntil,
                )
            }
        }

        handler.removeCallbacks(autoStop)
        handler.postDelayed(autoStop, s.alarmMaxMinutes * 60_000L)
        startSound(s.alarmVolume)
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.BLACK)
        }
        timeView = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 150f)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
        labelView = TextView(this).apply {
            setTextColor(Color.parseColor("#FFB74D"))
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 34f)
            gravity = Gravity.CENTER
            setPadding(0, 4, 0, 28)
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val snoozeMin = SettingsStore.current.snoozeMinutes
        row.addView(bigButton(getString(R.string.btn_snooze, snoozeMin), "#37474F") { snooze() })
        row.addView(bigButton(getString(R.string.btn_stop), "#E65100") { finishAlarm() })
        root.addView(timeView)
        root.addView(labelView)
        root.addView(row)
        setContentView(root)
        handler.post(tick)
    }

    private fun bigButton(text: String, color: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, 32f)
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            cornerRadius = 48f
            setColor(Color.parseColor(color))
        }
        layoutParams = LinearLayout.LayoutParams(330, 96).apply { setMargins(18, 0, 18, 0) }
        setOnClickListener { onClick() }
    }

    private fun startSound(volumePercent: Int) {
        if (player != null || tone != null) return
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        try {
            am.setStreamVolume(AudioManager.STREAM_ALARM, (max * volumePercent / 100f).toInt().coerceIn(1, max), 0)
        } catch (_: Exception) { }

        val uri: Uri? = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(this@AlarmActivity, uri ?: throw IllegalStateException("aucune sonnerie"))
                isLooping = true
                prepare()
                setVolume(volume, volume)
                start()
            }
            handler.post(ramp)
        } catch (e: Exception) {
            player?.release()
            player = null
            // Pas de sonnerie disponible : bip généré
            tone = ToneGenerator(AudioManager.STREAM_ALARM, 100)
            handler.post(beep)
        }
    }

    private fun stopSound() {
        handler.removeCallbacks(ramp)
        handler.removeCallbacks(beep)
        player?.let { try { it.stop() } catch (_: Exception) { }; it.release() }
        player = null
        tone?.release()
        tone = null
    }

    private fun snooze() {
        if (!isTest) {
            val until = System.currentTimeMillis() + SettingsStore.current.snoozeMinutes * 60_000L
            SettingsStore.update { it.copy(snoozeUntil = until) }
        }
        finishAlarm()
    }

    private fun finishAlarm() {
        stopSound()
        handler.removeCallbacksAndMessages(null)
        finish()
    }

    override fun onDestroy() {
        stopSound()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Le bouton retour ne coupe pas l'alarme : il faut choisir Rappel ou Arrêter.
    }

    private fun formatTime(t: Long): String {
        val pattern = if (SettingsStore.current.use24h) "HH:mm" else "h:mm"
        return SimpleDateFormat(pattern, L.locale()).format(Date(t))
    }

    companion object {
        const val EXTRA_ALARM_ID = "alarmId"
        const val EXTRA_SNOOZE = "snooze"
        const val EXTRA_AT = "at"
        const val EXTRA_TEST = "test"

        fun test(context: Context) {
            context.startActivity(
                Intent(context, AlarmActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(EXTRA_TEST, true)
            )
        }
    }
}
