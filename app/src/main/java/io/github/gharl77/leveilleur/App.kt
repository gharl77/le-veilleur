package io.github.gharl77.leveilleur

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.net.Inet4Address
import java.net.NetworkInterface

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        L.init(this)
        SettingsStore.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_SERVICE, L.s(R.string.channel_service), NotificationManager.IMPORTANCE_MIN)
        )
        ServerService.start(this)
        AlarmScheduler.schedule(this)
    }

    companion object {
        const val CHANNEL_SERVICE = "service"
        const val WEB_PORT = 8080

        /** Première adresse IPv4 locale (Wi-Fi), ou null. */
        fun localIp(): String? = try {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { it.isSiteLocalAddress }?.hostAddress
        } catch (e: Exception) {
            null
        }

        fun webUrl(): String = "http://${localIp() ?: "<ip>"}:$WEB_PORT"

        /** Adresse par nom local (mDNS), ex. http://veilleur.local:8080 */
        fun nameUrl(): String = "http://${SettingsStore.current.deviceName}.local:$WEB_PORT"
    }
}

object AlarmScheduler {
    /** Heure de la dernière alarme déclenchée : évite de reprogrammer la même minute. */
    @Volatile
    var lastFiredAt: Long = 0L

    fun schedule(context: Context) {
        val ctx = context.applicationContext
        val am = ctx.getSystemService(AlarmManager::class.java)
        val now = maxOf(System.currentTimeMillis(), lastFiredAt)
        val next = SettingsStore.nextAlarm(now = now)
        val fire = Intent(ctx, AlarmActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        if (next == null) {
            am.cancel(PendingIntent.getActivity(ctx, 1, fire, flags()))
            return
        }
        fire.putExtra(AlarmActivity.EXTRA_ALARM_ID, next.alarm?.id)
            .putExtra(AlarmActivity.EXTRA_SNOOZE, next.isSnooze)
            .putExtra(AlarmActivity.EXTRA_AT, next.timeMillis)
        val firePi = PendingIntent.getActivity(ctx, 1, fire, flags())
        val showPi = PendingIntent.getActivity(
            ctx, 2, Intent(ctx, ClockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags()
        )
        am.setAlarmClock(AlarmManager.AlarmClockInfo(next.timeMillis, showPi), firePi)
    }

    private fun flags() = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // App.onCreate a déjà démarré le service ; on reprogramme les alarmes.
        AlarmScheduler.schedule(context)
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            // Après une mise à jour, on revient sur l'horloge. Android 11 ne le permet depuis
            // l'arrière-plan que si « Afficher par-dessus d'autres applis » est autorisé.
            try {
                context.startActivity(
                    Intent(context, ClockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) { }
        }
    }
}
