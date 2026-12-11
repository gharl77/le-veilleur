package io.github.gharl77.leveilleur

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.text.format.DateFormat
import android.view.View
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Horloge plein écran dessinée sur Canvas.
 * Styles : digital, thin, analog, segment, words.
 */
class ClockView(context: Context) : View(context) {

    var settings: AppSettings = AppSettings()
        set(value) { field = value; invalidate() }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        fontFeatureSettings = "tnum" // chiffres à chasse fixe : l'heure ne « danse » pas
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val path = Path()
    private val bounds = Rect()
    private val cal: Calendar = Calendar.getInstance()

    private val ticker = object : Runnable {
        override fun run() {
            invalidate()
            val now = System.currentTimeMillis()
            postDelayed(this, 1000 - now % 1000 + 5)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post(ticker)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    private val color get() = Ui.parseColor(settings.clockColor, Color.WHITE)
    private val dimColor get() = Ui.withAlpha(color, 150)

    override fun onDraw(canvas: Canvas) {
        cal.timeInMillis = System.currentTimeMillis()
        canvas.drawColor(Color.BLACK)

        // Léger décalage chaque minute pour limiter le marquage de l'écran
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val dx = ((minuteOfDay * 37) % 13 - 6).toFloat()
        val dy = ((minuteOfDay * 53) % 9 - 4).toFloat()
        canvas.save()
        canvas.translate(dx, dy)
        when (settings.clockStyle) {
            "thin" -> drawText(canvas, Typeface.create("sans-serif-thin", Typeface.NORMAL))
            "analog" -> drawAnalog(canvas)
            "segment" -> drawSegment(canvas)
            "words" -> drawWords(canvas)
            else -> drawText(canvas, Typeface.create("sans-serif-black", Typeface.NORMAL))
        }
        canvas.restore()
    }

    // ---------- Utilitaires ----------

    private fun hourValue(): Int {
        val h = cal.get(Calendar.HOUR_OF_DAY)
        if (settings.use24h) return h
        val h12 = h % 12
        return if (h12 == 0) 12 else h12
    }

    private fun amPm() = if (cal.get(Calendar.HOUR_OF_DAY) < 12) "AM" else "PM"

    private fun dateText(): String {
        val s = SimpleDateFormat(DateFormat.getBestDateTimePattern(L.locale(), "EEEEdMMMM"), L.locale()).format(cal.time)
        return s.replaceFirstChar { it.titlecase(L.locale()) }
    }

    /** Taille de police pour que [text] tienne dans maxW × maxH (hauteur des chiffres). */
    private fun fitSize(paint: Paint, text: String, maxW: Float, maxH: Float): Float {
        paint.textSize = 100f
        paint.getTextBounds("0", 0, 1, bounds)
        val digitRatio = bounds.height() / 100f
        var size = maxH / digitRatio
        paint.textSize = size
        val w = paint.measureText(text)
        if (w > maxW) size *= maxW / w
        return size
    }

    private fun drawDateLine(canvas: Canvas, centerX: Float, baseline: Float, maxW: Float, size: Float) {
        if (!settings.showDate) return
        textPaint.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        textPaint.color = dimColor
        textPaint.textSize = size
        val text = dateText()
        val w = textPaint.measureText(text)
        if (w > maxW) textPaint.textSize = size * maxW / w
        canvas.drawText(text, centerX - textPaint.measureText(text) / 2, baseline, textPaint)
    }

    // ---------- Styles numériques (gras / fin) ----------

    private fun drawText(canvas: Canvas, typeface: Typeface) {
        val w = width.toFloat()
        val h = height.toFloat()
        val main = String.format(Locale.US, "%d:%02d", hourValue(), cal.get(Calendar.MINUTE))
            .let { if (settings.use24h) it.padStart(5, '0') else it }
        val secs = String.format(Locale.US, "%02d", cal.get(Calendar.SECOND))
        val suffix = when {
            settings.showSeconds -> secs
            !settings.use24h -> amPm()
            else -> ""
        }

        val dateH = if (settings.showDate) h * 0.11f else 0f
        val availH = h * 0.56f - dateH * 0.3f
        val availW = w * 0.92f

        textPaint.typeface = typeface
        // La partie secondaire (secondes / AM-PM) fait 30 % de la taille principale
        val ratio = 0.30f
        textPaint.textSize = 100f
        val mainW100 = textPaint.measureText(main)
        val sufW100 = if (suffix.isEmpty()) 0f else textPaint.measureText(" $suffix") * ratio
        var size = fitSize(textPaint, main, availW * mainW100 / (mainW100 + sufW100), availH)
        textPaint.textSize = size
        textPaint.getTextBounds("0", 0, 1, bounds)
        val digitH = bounds.height().toFloat()
        val mainW = textPaint.measureText(main)
        val sufSize = size * ratio
        textPaint.textSize = sufSize
        val sufW = if (suffix.isEmpty()) 0f else textPaint.measureText(" $suffix")

        val total = mainW + sufW
        val x = (w - total) / 2
        val blockH = digitH + if (settings.showDate) dateH * 1.6f else 0f
        val baseline = (h - blockH) / 2 + digitH

        textPaint.color = color
        textPaint.textSize = size
        canvas.drawText(main, x, baseline, textPaint)
        if (suffix.isNotEmpty()) {
            textPaint.textSize = sufSize
            textPaint.color = dimColor
            canvas.drawText(" $suffix", x + mainW, baseline, textPaint)
        }
        drawDateLine(canvas, w / 2, baseline + dateH * 1.55f, w * 0.9f, dateH)
    }

    // ---------- Analogique ----------

    private fun drawAnalog(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = h * 0.42f
        val cx = if (settings.showDate) w * 0.30f else w / 2
        val cy = h / 2

        // Graduations
        for (i in 0 until 60) {
            val big = i % 5 == 0
            val a = Math.toRadians(i * 6.0 - 90)
            val r1 = r * (if (big) 0.86f else 0.93f)
            strokePaint.color = if (big) color else Ui.withAlpha(color, 90)
            strokePaint.strokeWidth = if (big) r * 0.035f else r * 0.012f
            canvas.drawLine(
                cx + (r1 * cos(a)).toFloat(), cy + (r1 * sin(a)).toFloat(),
                cx + (r * cos(a)).toFloat(), cy + (r * sin(a)).toFloat(), strokePaint
            )
        }

        val sec = cal.get(Calendar.SECOND)
        val min = cal.get(Calendar.MINUTE) + sec / 60f
        val hr = cal.get(Calendar.HOUR) + min / 60f

        fun hand(angleDeg: Float, len: Float, width: Float, c: Int) {
            val a = Math.toRadians(angleDeg - 90.0)
            strokePaint.color = c
            strokePaint.strokeWidth = width
            canvas.drawLine(
                cx - (len * 0.12f * cos(a)).toFloat(), cy - (len * 0.12f * sin(a)).toFloat(),
                cx + (len * cos(a)).toFloat(), cy + (len * sin(a)).toFloat(), strokePaint
            )
        }
        hand(hr * 30f, r * 0.52f, r * 0.07f, color)
        hand(min * 6f, r * 0.78f, r * 0.045f, color)
        val accent = Color.parseColor("#FF7043")
        if (settings.showSeconds) hand(sec * 6f, r * 0.85f, r * 0.018f, accent)
        fillPaint.color = if (settings.showSeconds) accent else color
        canvas.drawCircle(cx, cy, r * 0.05f, fillPaint)

        if (settings.showDate) {
            // Jour, date et heure numérique à droite
            val left = w * 0.58f
            val maxW = w * 0.40f
            val dayName = SimpleDateFormat("EEEE", L.locale()).format(cal.time)
                .replaceFirstChar { it.titlecase(L.locale()) }
            val dayMonth = SimpleDateFormat(DateFormat.getBestDateTimePattern(L.locale(), "dMMMM"), L.locale()).format(cal.time)
            textPaint.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            textPaint.color = color
            textPaint.textSize = min(h * 0.14f, maxW / maxOf(1f, dayName.length * 0.5f))
            canvas.drawText(dayName, left, h * 0.44f, textPaint)
            textPaint.color = dimColor
            textPaint.textSize = h * 0.09f
            canvas.drawText(dayMonth, left, h * 0.58f, textPaint)
            val digital = String.format(Locale.US, "%d:%02d", hourValue(), cal.get(Calendar.MINUTE)) +
                if (settings.use24h) "" else " " + amPm()
            textPaint.textSize = h * 0.07f
            canvas.drawText(digital, left, h * 0.70f, textPaint)
        }
    }

    // ---------- Afficheur 7 segments ----------

    private val segMap = intArrayOf(
        0b1111110, 0b0110000, 0b1101101, 0b1111001, 0b0110011,
        0b1011011, 0b1011111, 0b1110000, 0b1111111, 0b1111011
    ) // bits a b c d e f g (a = bit 6)

    private fun drawSegment(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val hour = hourValue()
        val digits = mutableListOf(
            if (!settings.use24h && hour < 10) -1 else hour / 10, hour % 10,
            -2, // deux-points
            cal.get(Calendar.MINUTE) / 10, cal.get(Calendar.MINUTE) % 10
        )
        if (settings.showSeconds) {
            digits += -2
            digits += cal.get(Calendar.SECOND) / 10
            digits += cal.get(Calendar.SECOND) % 10
        }
        val nDigits = digits.count { it != -2 }
        val nColons = digits.count { it == -2 }

        val dateH = if (settings.showDate) h * 0.10f else 0f
        val maxH = h * 0.58f - dateH * 0.4f
        // Largeur d'un chiffre = 0.55 × hauteur ; espacement 0.18 × largeur ; deux-points 0.45 × largeur
        var dh = maxH
        var dw = dh * 0.55f
        val unit = nDigits * dw + (digits.size - 1) * dw * 0.18f + nColons * dw * 0.45f
        if (unit > w * 0.9f) {
            val k = w * 0.9f / unit
            dh *= k; dw *= k
        }
        val totalW = nDigits * dw + (digits.size - 1) * dw * 0.18f + nColons * dw * 0.45f
        val blockH = dh + if (settings.showDate) dateH * 1.7f else 0f
        val top = (h - blockH) / 2
        var x = (w - totalW) / 2
        val t = dw * 0.17f

        canvas.save()
        canvas.skew(-0.08f, 0f)
        canvas.translate(top * 0.08f + dh * 0.04f, 0f)
        val blink = settings.showSeconds || cal.get(Calendar.SECOND) % 2 == 0
        for (d in digits) {
            if (d == -2) {
                val cw = dw * 0.45f
                fillPaint.color = if (blink) color else Ui.withAlpha(color, 30)
                val s = t * 1.1f
                canvas.drawRect(x + cw / 2 - s / 2, top + dh * 0.30f - s / 2, x + cw / 2 + s / 2, top + dh * 0.30f + s / 2, fillPaint)
                canvas.drawRect(x + cw / 2 - s / 2, top + dh * 0.70f - s / 2, x + cw / 2 + s / 2, top + dh * 0.70f + s / 2, fillPaint)
                x += cw + dw * 0.18f
            } else {
                drawDigit(canvas, x, top, dw, dh, t, if (d < 0) 0 else segMap[d])
                x += dw + dw * 0.18f
            }
        }
        canvas.restore()
        drawDateLine(canvas, w / 2, top + dh + dateH * 1.6f, w * 0.9f, dateH)
    }

    private fun drawDigit(canvas: Canvas, x: Float, y: Float, w: Float, h: Float, t: Float, bits: Int) {
        val g = t * 0.18f
        val on = color
        val off = Ui.withAlpha(color, 22)
        fun seg(bit: Int) = if (bits and (1 shl (6 - bit)) != 0) on else off
        val midY = y + h / 2
        horiz(canvas, x + g, x + w - g, y + t / 2, t, seg(0))           // a
        vert(canvas, x + w - t / 2, y + g, midY - g, t, seg(1))         // b
        vert(canvas, x + w - t / 2, midY + g, y + h - g, t, seg(2))     // c
        horiz(canvas, x + g, x + w - g, y + h - t / 2, t, seg(3))       // d
        vert(canvas, x + t / 2, midY + g, y + h - g, t, seg(4))         // e
        vert(canvas, x + t / 2, y + g, midY - g, t, seg(5))             // f
        horiz(canvas, x + g, x + w - g, midY, t, seg(6))                // g
    }

    private fun horiz(c: Canvas, x0: Float, x1: Float, y: Float, t: Float, col: Int) {
        path.reset()
        path.moveTo(x0, y)
        path.lineTo(x0 + t / 2, y - t / 2)
        path.lineTo(x1 - t / 2, y - t / 2)
        path.lineTo(x1, y)
        path.lineTo(x1 - t / 2, y + t / 2)
        path.lineTo(x0 + t / 2, y + t / 2)
        path.close()
        fillPaint.color = col
        c.drawPath(path, fillPaint)
    }

    private fun vert(c: Canvas, x: Float, y0: Float, y1: Float, t: Float, col: Int) {
        path.reset()
        path.moveTo(x, y0)
        path.lineTo(x + t / 2, y0 + t / 2)
        path.lineTo(x + t / 2, y1 - t / 2)
        path.lineTo(x, y1)
        path.lineTo(x - t / 2, y1 - t / 2)
        path.lineTo(x - t / 2, y0 + t / 2)
        path.close()
        fillPaint.color = col
        c.drawPath(path, fillPaint)
    }

    // ---------- En toutes lettres ----------

    private fun drawWords(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val (line1, line2) = TimeWords.words(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), L.lang())
        val lines = listOf(line1, line2).filter { it.isNotEmpty() }

        textPaint.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        val dateH = if (settings.showDate) h * 0.09f else 0f
        val lineH = (h * 0.66f - dateH) / 2
        var size = lineH * 0.95f
        textPaint.textSize = size
        val widest = lines.maxOf { textPaint.measureText(it) }
        if (widest > w * 0.9f) size *= w * 0.9f / widest
        textPaint.textSize = size

        val gap = size * 1.12f
        val dateBlock = if (settings.showDate) size * 0.25f + dateH * 1.3f else 0f
        val blockH = gap * lines.size + dateBlock
        var baseline = (h - blockH) / 2 + size * 0.85f
        lines.forEachIndexed { i, line ->
            textPaint.color = if (i == 0) color else Ui.withAlpha(color, 200)
            canvas.drawText(line, (w - textPaint.measureText(line)) / 2, baseline, textPaint)
            baseline += gap
        }
        drawDateLine(canvas, w / 2, baseline - gap + size * 0.25f + dateH * 1.3f, w * 0.9f, dateH)
    }
}

/** L'heure en toutes lettres, en français ou en anglais. */
object TimeWords {
    private val unitsFr = arrayOf(
        "zéro", "un", "deux", "trois", "quatre", "cinq", "six", "sept", "huit", "neuf", "dix",
        "onze", "douze", "treize", "quatorze", "quinze", "seize", "dix-sept", "dix-huit", "dix-neuf"
    )
    private val tensFr = mapOf(2 to "vingt", 3 to "trente", 4 to "quarante", 5 to "cinquante")

    private val unitsEn = arrayOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
        "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen"
    )
    private val tensEn = mapOf(2 to "twenty", 3 to "thirty", 4 to "forty", 5 to "fifty")

    fun numberFr(n: Int, feminine: Boolean = false): String {
        val s = when {
            n < 20 -> unitsFr[n]
            n % 10 == 0 -> tensFr.getValue(n / 10)
            n % 10 == 1 -> tensFr.getValue(n / 10) + " et un"
            else -> tensFr.getValue(n / 10) + "-" + unitsFr[n % 10]
        }
        return if (feminine && s.endsWith("un")) s.dropLast(2) + "une" else s
    }

    fun numberEn(n: Int): String = when {
        n < 20 -> unitsEn[n]
        n % 10 == 0 -> tensEn.getValue(n / 10)
        else -> tensEn.getValue(n / 10) + "-" + unitsEn[n % 10]
    }

    fun words(hour: Int, minute: Int, lang: String): Pair<String, String> =
        if (lang == "fr") fr(hour, minute) else en(hour, minute)

    private fun fr(hour: Int, minute: Int): Pair<String, String> {
        val h = when (hour) {
            0 -> "minuit"
            12 -> "midi"
            1 -> "une heure"
            else -> numberFr(hour, feminine = true) + " heures"
        }
        val m = if (minute == 0) "pile" else numberFr(minute)
        return h.replaceFirstChar { it.uppercase() } to m
    }

    /** « Seven » / « forty-five », « Noon », « Midnight », « o'clock », « oh five ». */
    private fun en(hour: Int, minute: Int): Pair<String, String> {
        if (minute == 0 && hour == 0) return "Midnight" to ""
        if (minute == 0 && hour == 12) return "Noon" to ""
        val h12 = (hour % 12).let { if (it == 0) 12 else it }
        val m = when {
            minute == 0 -> "o'clock"
            minute < 10 -> "oh " + unitsEn[minute]
            else -> numberEn(minute)
        }
        return numberEn(h12).replaceFirstChar { it.uppercase() } to m
    }
}
