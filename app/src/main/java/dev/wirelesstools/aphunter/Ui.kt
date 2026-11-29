package dev.wirelesstools.aphunter

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/** Colour palette: dark, because Wi-Fi survey work happens in ceiling voids and server closets. */
object C {
    val BG = Color.parseColor("#0E1116")
    val CARD = Color.parseColor("#181D25")
    val CARD2 = Color.parseColor("#252C38")
    val TEXT = Color.parseColor("#E8ECF2")
    val DIM = Color.parseColor("#8C96A5")
    val ACCENT = Color.parseColor("#39D0C8")
    val GOOD = Color.parseColor("#4CD964")
    val OK = Color.parseColor("#C6D94C")
    val WARN = Color.parseColor("#FFB020")
    val BAD = Color.parseColor("#FF4D4D")
    val INFO = Color.parseColor("#5AA9FF")
}

fun Context.dp(v: Float): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun Context.dp(v: Int): Int = dp(v.toFloat())

fun rssiColor(rssi: Int): Int = when {
    rssi >= -55 -> C.GOOD
    rssi >= -67 -> C.OK
    rssi >= -75 -> C.WARN
    else -> C.BAD
}

fun Context.label(s: CharSequence = "", size: Float = 14f, color: Int = C.TEXT, bold: Boolean = false): TextView =
    TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
    }

fun roundBg(color: Int, radius: Float, stroke: Int = 0, strokeColor: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
        if (stroke > 0) setStroke(stroke, strokeColor)
    }

fun Context.vbox(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
fun Context.hbox(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
}

fun ripple(bg: android.graphics.drawable.Drawable): android.graphics.drawable.Drawable =
    android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x66FFFFFF), bg, null)

fun Context.button(text: String, onClick: () -> Unit): TextView = label(text, 14f, C.BG, true).apply {
    background = ripple(roundBg(C.ACCENT, dp(8).toFloat()))
    setPadding(dp(14), dp(8), dp(14), dp(8))
    gravity = Gravity.CENTER
    setOnClickListener { onClick() }
}

fun Context.card(): LinearLayout = vbox().apply {
    background = roundBg(C.CARD, dp(10).toFloat())
    setPadding(dp(12), dp(10), dp(12), dp(10))
}

fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT, weight: Float = 0f) =
    LinearLayout.LayoutParams(w, h, weight)

fun LinearLayout.LayoutParams.m(l: Int, t: Int, r: Int, b: Int): LinearLayout.LayoutParams = apply { setMargins(l, t, r, b) }

const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT

/** A pill-shaped toggle. */
class Chip(ctx: Context, text: String, selected: Boolean = false, private val onTap: (Chip) -> Unit) : TextView(ctx) {
    var selectedState: Boolean = selected
        set(v) { field = v; refresh() }

    init {
        this.text = text
        textSize = 13f
        setPadding(ctx.dp(12), ctx.dp(6), ctx.dp(12), ctx.dp(6))
        setOnClickListener { onTap(this) }
        refresh()
    }

    private fun refresh() {
        val r = context.dp(16).toFloat()
        background = ripple(if (selectedState) roundBg(C.ACCENT, r) else roundBg(C.CARD2, r))
        setTextColor(if (selectedState) C.BG else C.TEXT)
    }
}

fun LinearLayout.addChip(chip: Chip): Chip {
    addView(chip, lp(WRAP, WRAP).m(0, 0, context.dp(6), 0))
    return chip
}

fun android.content.Context.toast(msg: String, long: Boolean = false) =
    android.widget.Toast.makeText(this, msg, if (long) android.widget.Toast.LENGTH_LONG else android.widget.Toast.LENGTH_SHORT).show()

/** Thin indeterminate bar shown while a scan is in flight. */
fun Context.scanBar(): android.widget.ProgressBar =
    android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
        isIndeterminate = true
        indeterminateTintList = android.content.res.ColorStateList.valueOf(C.ACCENT)
        visibility = android.view.View.INVISIBLE
    }

fun hashColor(s: String): Int {
    val h = ((s.hashCode() and 0x7fffffff) % 360).toFloat()
    return Color.HSVToColor(floatArrayOf(h, 0.65f, 0.95f))
}

/**
 * Multi-key comparator. (Deliberately not kotlin's vararg compareBy(): that one is compiled with
 * invokedynamic in the stdlib, which the no-Gradle dx build can't desugar.)
 */
fun <T> cmp(vararg sel: (T) -> Comparable<*>?): Comparator<T> = object : Comparator<T> {
    @Suppress("UNCHECKED_CAST")
    override fun compare(a: T, b: T): Int {
        for (f in sel) {
            val x = f(a) as Comparable<Any>?
            val y = f(b) as Comparable<Any>?
            val r = when {
                x === y -> 0
                x == null -> -1
                y == null -> 1
                else -> x.compareTo(y)
            }
            if (r != 0) return r
        }
        return 0
    }
}

fun Context.dialog(): android.app.AlertDialog.Builder =
    android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)

fun Context.input(hint: String, value: String = ""): android.widget.EditText = android.widget.EditText(this).apply {
    this.hint = hint
    setText(value)
    setHintTextColor(C.DIM); setTextColor(C.TEXT); textSize = 14f; isSingleLine = true
    background = roundBg(C.CARD2, dp(8).toFloat())
    setPadding(dp(12), dp(10), dp(12), dp(10))
}

object Logo {
    private var bmp: android.graphics.Bitmap? = null
    fun bitmap(ctx: Context): android.graphics.Bitmap? {
        if (bmp == null) bmp = try { ctx.assets.open("logo.png").use { android.graphics.BitmapFactory.decodeStream(it) } } catch (e: Exception) { null }
        return bmp
    }
}

/** The CPSX logo, scaled to the given height. */
fun Context.logoView(heightDp: Int): android.widget.ImageView = android.widget.ImageView(this).apply {
    setImageBitmap(Logo.bitmap(this@logoView))
    adjustViewBounds = true
    scaleType = android.widget.ImageView.ScaleType.FIT_START
    maxHeight = dp(heightDp)
    layoutParams = LinearLayout.LayoutParams(WRAP, dp(heightDp))
}

fun ts(ms: Long, pattern: String = "yyyy-MM-dd HH:mm:ss"): String =
    java.text.SimpleDateFormat(pattern, java.util.Locale.US).format(java.util.Date(ms))

fun csvCell(v: Any?): String {
    val s = v?.toString() ?: ""
    return if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
}
fun csvRow(vararg v: Any?): String = v.joinToString(",") { csvCell(it) } + "\n"
