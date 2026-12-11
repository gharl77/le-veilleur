package io.github.gharl77.leveilleur

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient

/** Réglages sur l'appareil : la même interface que la version web, servie en local. */
class SettingsActivity : Activity() {

    private lateinit var web: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = WebViewClient()
            setBackgroundColor(0xFF101418.toInt())
            addJavascriptInterface(Bridge(), "VeilleurApp")
        }
        setContentView(web)
        val section = intent.getStringExtra(EXTRA_SECTION).orEmpty()
        web.loadUrl("http://127.0.0.1:${App.WEB_PORT}/" + if (section.isNotEmpty()) "#$section" else "")
    }

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(L.wrap(newBase))

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }

    inner class Bridge {
        @JavascriptInterface
        fun close() = runOnUiThread { finish() }
    }

    companion object {
        const val EXTRA_SECTION = "section"
    }
}
