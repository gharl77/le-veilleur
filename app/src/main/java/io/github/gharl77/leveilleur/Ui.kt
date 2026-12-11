package io.github.gharl77.leveilleur

import android.graphics.Color
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController

object Ui {
    fun parseColor(s: String, fallback: Int): Int = try { Color.parseColor(s) } catch (_: Exception) { fallback }

    fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

    /** Plein écran immersif : barres système masquées, réapparition temporaire par glissement. */
    fun hideSystemBars(window: Window) {
        window.setDecorFitsSystemWindows(false)
        window.insetsController?.let {
            it.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}
