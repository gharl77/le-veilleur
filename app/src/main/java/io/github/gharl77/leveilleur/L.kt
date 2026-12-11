package io.github.gharl77.leveilleur

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/** Langue de l'application (français / anglais), choisie dans les réglages ou suivant l'appareil. */
object L {
    private lateinit var app: Context
    private var cachedLang: String? = null
    private var cachedCtx: Context? = null

    fun init(context: Context) { app = context.applicationContext }

    /** "fr" ou "en" */
    fun lang(s: AppSettings = SettingsStore.current): String = when (s.language) {
        "fr", "en" -> s.language
        else -> if (Locale.getDefault().language == "fr") "fr" else "en"
    }

    /** Locale à utiliser : celle du système si elle est dans la bonne langue (garde les formats régionaux). */
    fun locale(): Locale {
        val l = lang()
        val sys = Locale.getDefault()
        return if (sys.language == l) sys else Locale(l)
    }

    fun wrap(base: Context): Context {
        val cfg = Configuration(base.resources.configuration)
        cfg.setLocale(locale())
        return base.createConfigurationContext(cfg)
    }

    @Synchronized
    private fun ctx(): Context {
        val l = lang()
        if (l != cachedLang || cachedCtx == null) {
            cachedCtx = wrap(app)
            cachedLang = l
        }
        return cachedCtx!!
    }

    fun s(id: Int, vararg args: Any): String = ctx().getString(id, *args)
}
