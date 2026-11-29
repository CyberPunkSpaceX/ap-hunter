package dev.wirelesstools.aphunter

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** Map RSSI to 0 (arctic) .. 1 (you are licking the AP). */
fun heat(rssi: Double): Float = ((rssi + 92.0) / 62.0).coerceIn(0.0, 1.0).toFloat()

fun heatColor(h: Float): Int {
    // blue -> cyan -> yellow -> orange -> red
    val stops = intArrayOf(Color.parseColor("#2F6BFF"), Color.parseColor("#2FD3FF"), Color.parseColor("#FFE14D"),
        Color.parseColor("#FF8A1F"), Color.parseColor("#FF2D2D"))
    val x = h.coerceIn(0f, 1f) * (stops.size - 1)
    val i = x.toInt().coerceAtMost(stops.size - 2)
    val t = x - i
    val a = stops[i]; val b = stops[i + 1]
    fun ch(s: Int) = (((a shr s) and 0xff) * (1 - t) + ((b shr s) and 0xff) * t).toInt()
    return Color.rgb(ch(16), ch(8), ch(0))
}

fun heatWord(h: Float): String = when {
    h < 0.15f -> "FROZEN – it's not even in this building, probably"
    h < 0.32f -> "COLD"
    h < 0.48f -> "COOL"
    h < 0.62f -> "WARM"
    h < 0.76f -> "HOT"
    h < 0.88f -> "VERY HOT – same room or the ceiling right above"
    else -> "ON FIRE – look up. Hi, little AP."
}

class SignalMeterView(ctx: Context) : View(ctx) {
    var value: Float = 0f; set(v) { field = v; invalidate() }
    var peak: Float = -1f; set(v) { field = v; invalidate() }
    var bigText: String = "--"; set(v) { field = v; invalidate() }
    var subText: String = ""; set(v) { field = v; invalidate() }
    var active = false; set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        setMeasuredDimension(width, (width * 0.62f).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val stroke = w * 0.09f
        val r = (w / 2f - stroke).coerceAtMost(h - stroke * 1.2f)
        val cx = w / 2f; val cy = h - stroke * 0.6f
        rect.set(cx - r, cy - r, cx + r, cy + r)
        p.style = Paint.Style.STROKE
        p.strokeWidth = stroke
        p.strokeCap = Paint.Cap.BUTT
        val steps = 60
        for (i in 0 until steps) {
            val t0 = i / steps.toFloat()
            p.color = heatColor(t0)
            p.alpha = if (!active || t0 > value) 55 else 255
            c.drawArc(rect, 180f + t0 * 180f, 180f / steps + 0.6f, false, p)
        }
        // peak marker
        if (peak >= 0f) {
            val a = PI + peak * PI
            p.color = Color.WHITE; p.strokeWidth = context.dp(3).toFloat(); p.alpha = 200
            val r1 = r - stroke / 2f; val r2 = r + stroke / 2f
            c.drawLine(cx + (r1 * cos(a)).toFloat(), cy + (r1 * sin(a)).toFloat(), cx + (r2 * cos(a)).toFloat(), cy + (r2 * sin(a)).toFloat(), p)
        }
        // needle
        if (active) {
            val a = PI + value * PI
            p.color = Color.WHITE; p.alpha = 255; p.strokeWidth = context.dp(4).toFloat(); p.strokeCap = Paint.Cap.ROUND
            val len = r - stroke * 0.8f
            c.drawLine(cx, cy, cx + (len * cos(a)).toFloat(), cy + (len * sin(a)).toFloat(), p)
            p.style = Paint.Style.FILL
            c.drawCircle(cx, cy, context.dp(7).toFloat(), p)
        }
        p.style = Paint.Style.FILL
        p.textAlign = Paint.Align.CENTER
        p.color = if (active) heatColor(value) else C.DIM
        p.typeface = Typeface.DEFAULT_BOLD
        p.textSize = r * 0.42f
        c.drawText(bigText, cx, cy - r * 0.32f, p)
        p.color = C.TEXT
        p.typeface = Typeface.DEFAULT
        p.textSize = r * 0.13f
        c.drawText(subText, cx, cy - r * 0.12f, p)
    }
}

/** Geiger-counter style beeper: faster and higher pitched as you get closer. */
class Beeper(ctx: Context) {
    @Volatile var level: Float = -1f
    @Volatile var sound = true
    @Volatile var haptic = true
    @Volatile private var running = false
    private var thread: Thread? = null
    private val vib: Vibrator? = if (Build.VERSION.SDK_INT >= 31)
        (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
    else @Suppress("DEPRECATION") (ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator?)

    fun start() {
        if (running) return
        running = true
        thread = Thread({ loop() }, "beeper").apply { start() }
    }

    fun stop() { running = false; thread?.interrupt(); thread = null }

    private fun loop() {
        val rate = 22050
        val minBuf = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(minBuf, rate / 10 * 2))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        val chunk = ShortArray(rate / 50) // 20 ms
        try {
            track.play()
            while (running) {
                val lv = level
                if (lv < 0f || (!sound && !haptic)) { Thread.sleep(120); continue }
                val freq = 320.0 + lv * 1500.0
                val intervalMs = (1500 - lv * 1380).toInt().coerceAtLeast(90)
                val beepMs = 45
                if (haptic) vibrate(lv)
                var written = 0
                val total = rate * intervalMs / 1000
                val beepSamples = rate * beepMs / 1000
                while (written < total && running) {
                    val n = minOf(chunk.size, total - written)
                    for (i in 0 until n) {
                        val s = written + i
                        chunk[i] = if (sound && s < beepSamples) {
                            val env = minOf(1.0, minOf(s, beepSamples - s) / 80.0)
                            (sin(2 * PI * freq * s / rate) * 9000 * env).toInt().toShort()
                        } else 0
                    }
                    track.write(chunk, 0, n)
                    written += n
                    if (level != lv && written > beepSamples) break // react quickly to new readings
                }
            }
        } catch (_: InterruptedException) {
        } catch (_: Exception) {
        } finally {
            try { track.stop() } catch (_: Exception) {}
            track.release()
        }
    }

    private fun vibrate(lv: Float) {
        val v = vib ?: return
        try {
            val amp = if (v.hasAmplitudeControl()) (40 + lv * 215).toInt().coerceIn(1, 255) else VibrationEffect.DEFAULT_AMPLITUDE
            v.vibrate(VibrationEffect.createOneShot(25L + (lv * 25).toLong(), amp))
        } catch (_: Exception) {}
    }
}

class FindScreen(act: MainActivity) : Screen(act) {
    private var target: String? = null
    private var targetInfo: ApInfo? = null
    fun currentTarget(): String? = target
    private var ema: Double? = null
    private val history = ArrayList<Double>()
    private var peakRssi = -127
    private var samples = 0
    private var lastSampleTs = 0L
    private var lastSampleAt = 0L
    /** 0 = this BSSID only, 1 = whole radio (all SSIDs on that channel), 2 = whole physical AP (all bands) */
    private var mode = 1
    private val modes = listOf("Track: this BSSID", "Track: whole radio", "Track: whole AP (all bands)")
    private var modeChip: Chip? = null
    fun setMode(m: Int) { mode = m; modeChip?.text = modes[m]; resetSamples() }

    private fun matching(aps: List<ApInfo>, t: String, ref: ApInfo?): List<ApInfo> = when {
        ref == null -> aps.filter { it.bssid == t }
        mode == 2 -> {
            val key = Scanner.groupOf[t]?.key
            aps.filter { it.bssid == t || (key != null && Scanner.groupOf[it.bssid]?.key == key) }
        }
        mode == 1 -> aps.filter { it.bssid == t || (it.radioKey == ref.radioKey && it.channel == ref.channel) }
        else -> aps.filter { it.bssid == t }
    }
    private var envIdx = 1
    private val envs = listOf("Open space" to 2.2, "Office" to 2.8, "Thick walls" to 3.5)
    private val beeper = Beeper(act)
    private var visible = false

    private val input = EditText(act).apply {
        hint = "BSSID to hunt, e.g. 00:18:0a:12:34:56"
        setHintTextColor(C.DIM); setTextColor(C.TEXT); textSize = 14f; isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        typeface = Typeface.MONOSPACE
        background = roundBg(C.CARD2, act.dp(8).toFloat())
        setPadding(act.dp(12), act.dp(10), act.dp(12), act.dp(10))
    }
    private val title = act.label("No target yet", 18f, C.TEXT, true)
    private val details = act.label("Pick an AP on the Scan tab (tap it), or type a BSSID above.", 13f, C.DIM)
    private val meter = SignalMeterView(act)
    private val heatLabel = act.label("", 18f, C.TEXT, true).apply { gravity = android.view.Gravity.CENTER }
    private val stats = act.label("", 14f, C.TEXT)
    private val throttle = act.label("", 12.5f, C.WARN)
    private lateinit var envChip: Chip
    private val bar = act.scanBar()

    override val view: View = ScrollView(act).apply {
        val col = act.vbox().apply { setPadding(act.dp(12), act.dp(12), act.dp(12), act.dp(24)) }
        col.addView(act.label("Find AP", 22f, C.TEXT, true), lp())
        val row = act.hbox()
        row.addView(input, lp(0, WRAP, 1f).m(0, 0, act.dp(8), 0))
        row.addView(act.button("Hunt") { parseInput() })
        col.addView(row, lp().m(0, act.dp(8), 0, act.dp(4)))
        col.addView(bar, lp(MATCH, act.dp(4)).m(0, 0, 0, act.dp(6)))
        val tc = act.card()
        tc.addView(title, lp()); tc.addView(details, lp())
        col.addView(tc, lp())
        col.addView(meter, lp().m(0, act.dp(12), 0, 0))
        col.addView(heatLabel, lp().m(0, act.dp(4), 0, act.dp(8)))
        col.addView(stats, lp())
        col.addView(throttle, lp().m(0, act.dp(6), 0, 0))

        val toggles = act.hbox()
        toggles.addChip(Chip(act, "🔊 Sound", true) { c -> beeper.sound = !beeper.sound; c.selectedState = beeper.sound })
        toggles.addChip(Chip(act, "📳 Vibrate", true) { c -> beeper.haptic = !beeper.haptic; c.selectedState = beeper.haptic })
        modeChip = toggles.addChip(Chip(act, modes[mode], true) { _ -> setMode((mode + 1) % modes.size) })
        envChip = toggles.addChip(Chip(act, "Env: ${envs[envIdx].first}") { c ->
            envIdx = (envIdx + 1) % envs.size; c.text = "Env: ${envs[envIdx].first}"; renderStats()
        })
        col.addView(HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(toggles) }, lp().m(0, act.dp(10), 0, act.dp(10)))

        val dev = act.label("⚙ Open Developer options (to disable Wi-Fi scan throttling)", 13f, C.ACCENT, true).apply {
            setPadding(0, act.dp(4), 0, act.dp(8))
            setOnClickListener { act.openDeveloperOptions() }
        }
        col.addView(dev, lp())
        col.addView(act.label(TIPS, 13f, C.DIM), lp())
        addView(col)
    }

    fun setTarget(bssid: String) {
        val b = bssid.lowercase()
        if (b != target) {
            target = b
            input.setText(b)
            targetInfo = Scanner.results.firstOrNull { it.bssid == b }
            resetSamples()
            seedFromCache()
        }
        if (visible) Scanner.scanNow()
    }

    /** Show the last known reading instantly instead of a blank gauge while the first fresh scan runs. */
    private fun seedFromCache() {
        val ti = targetInfo ?: return
        val v = ti.rssi.toDouble()
        ema = v; history += v; peakRssi = ti.rssi
        lastSampleTs = ti.timestampUs
        lastSampleAt = SystemClock.elapsedRealtime() - ti.ageMs
        seeded = true
        renderTarget(); renderStats()
    }
    private var seeded = false

    private fun parseInput() {
        val hex = input.text.toString().lowercase().filter { it in '0'..'9' || it in 'a'..'f' }
        if (hex.isEmpty()) {
            act.toast("Pick the AP to hunt: tap it in the Scan list (or type its BSSID here)", true)
            act.show(act.scanScreen)
            return
        }
        if (hex.length != 12) {
            details.text = "That's not a BSSID. Need 12 hex digits, e.g. 00:18:0a:12:34:56."
            act.toast("Need 12 hex digits, e.g. 00:18:0a:12:34:56")
            return
        }
        val b = hex.chunked(2).joinToString(":")
        act.toast("Hunting $b…")
        target = null // force a fresh start even if it's the same BSSID
        setTarget(b)
        Scanner.refreshFromCache()
    }

    private fun resetSamples() {
        ema = null; history.clear(); peakRssi = -127; samples = 0; lastSampleTs = 0L; lastSampleAt = 0L; seeded = false
        beeper.level = -1f
        renderTarget(); renderStats()
    }

    override fun onShow() {
        visible = true
        Scanner.setInterval(2000, scanNow = target != null)
        act.keepScreenOn(true)
        beeper.start()
        view.removeCallbacks(ticker); view.post(ticker)
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (!visible) return
            renderStats()
            bar.visibility = if (Scanner.scanning) View.VISIBLE else View.INVISIBLE
            view.postDelayed(this, 1000)
        }
    }

    override fun onHide() {
        visible = false
        view.removeCallbacks(ticker)
        beeper.stop()
        act.keepScreenOn(false)
    }

    override fun onResults(aps: List<ApInfo>) {
        val t = target ?: run { renderStats(); return }
        val exact = aps.firstOrNull { it.bssid == t }
        if (exact != null) targetInfo = exact
        val ref = targetInfo
        val matches = matching(aps, t, ref)
        // only count fresh observations (Android also hands back cached results)
        val fresh = matches.filter { it.timestampUs > lastSampleTs && it.ageMs < 60000 }
        if (fresh.isNotEmpty()) {
            val v = fresh.maxOf { it.rssi }.toDouble()
            lastSampleTs = fresh.maxOf { it.timestampUs }
            lastSampleAt = SystemClock.elapsedRealtime()
            samples++
            seeded = false
            val e = ema
            ema = if (e == null) v else e * 0.4 + v * 0.6
            history += ema!!
            if (history.size > 50) history.removeAt(0)
            if (v > peakRssi) peakRssi = v.toInt()
        }
        renderTarget()
        renderStats()
    }

    private fun renderTarget() {
        val t = target
        if (t == null) { title.text = "No target yet"; return }
        val i = targetInfo
        if (i == null) {
            title.text = t
            val v = OuiDb.lookup(t)
            details.text = "${v?.name ?: "Unknown vendor"} · not heard yet. Keep walking (or wait for a scan)."
            return
        }
        title.text = i.displaySsid
        val sibs = matching(Scanner.results, i.bssid, i)
        val sib = sibs.size
        details.text = buildString {
            append("${i.bssid} · ${i.vendorLabel}\n${i.bandChannel} · ${i.security}")
            i.apName?.let { append("\nAP name: $it") }
            if (sib > 1) append("\nTracking $sib BSSIDs " + (if (mode == 2) "across ${sibs.map { it.band }.distinct().size} band(s) of this AP" else "on this radio") + " (more samples, same box)")
            Scanner.groupOf[i.bssid]?.let { if (it.members.size > 1) append("\n" + it.summary) }
            SavedAps.map[i.bssid]?.let { append("\n★ Saved: ${it.location} ${it.note}".trimEnd()) }
        }
    }

    private fun renderStats() {
        val e = ema
        val i = targetInfo
        val staleAfter = maxOf(15_000L, Scanner.effectiveInterval() * 5 / 2)
        val stale = lastSampleAt > 0 && SystemClock.elapsedRealtime() - lastSampleAt > staleAfter
        val wait = Scanner.nextAllowedInMs()
        val scanState = when {
            Scanner.scanning -> "📡 Scanning now…"
            wait > 0 -> "⏳ Android throttling: next scan in ~${(wait + 999) / 1000}s"
            else -> "📡 Next scan in ~${maxOf(1L, (Scanner.effectiveInterval() - (SystemClock.elapsedRealtime() - Scanner.lastRequestAt)) / 1000)}s"
        }
        if (target == null || e == null) {
            meter.active = false; meter.bigText = "--"; meter.subText = "dBm"
            heatLabel.text = if (target == null) "" else "⏳ Waiting for the first reading…"
            heatLabel.setTextColor(C.DIM)
            stats.text = if (target == null) "" else "$scanState\nThe AP hasn't been heard yet. If it stays silent, it's out of range – start walking."
            beeper.level = -1f
        } else {
            val h = heat(e)
            meter.active = true
            meter.value = h
            meter.peak = heat(peakRssi.toDouble())
            meter.bigText = "${e.toInt()}"
            meter.subText = "dBm (smoothed)"
            heatLabel.text = if (stale) "Not heard lately… colder than your ex's heart" else heatWord(h)
            heatLabel.setTextColor(if (stale) C.DIM else heatColor(h))
            beeper.level = if (stale) -1f else h
            val trend = if (history.size >= 3) e - history[history.size - 3] else 0.0
            val trendTxt = when {
                trend >= 3 -> "▲ Getting warmer (+${"%.0f".format(trend)} dB)"
                trend <= -3 -> "▼ Getting colder (${"%.0f".format(trend)} dB) – turn around"
                else -> "■ Steady"
            }
            val dist = estimateDistance(e, i?.band ?: Band.B24)
            stats.text = "$trendTxt\nPeak so far: $peakRssi dBm\nRough distance: ~${fmtDist(dist)} (±50%, walls lie)\n" +
                "Samples: $samples · last reading ${(SystemClock.elapsedRealtime() - lastSampleAt) / 1000}s ago" +
                (if (seeded) " (from the Scan list – refreshing)" else "") + "\n$scanState"
        }
        val thr = if (Scanner.throttlingActive)
            "⚠ Android is throttling scans (4 per 2 min). Updates will be slow. Disable Developer options → Wi-Fi scan throttling for ~2 s updates."
        else ""
        throttle.text = thr
    }

    private fun estimateDistance(rssi: Double, band: Band): Double {
        // log-distance path loss; RSSI at 1 m for a typical enterprise AP (~17–20 dBm EIRP) seen by a phone
        val ref1m = when (band) { Band.B24 -> -38.0; Band.B5 -> -45.0; else -> -48.0 }
        val n = envs[envIdx].second
        return 10.0.pow((ref1m - rssi) / (10 * n)).coerceIn(0.5, 300.0)
    }

    private fun fmtDist(m: Double) = if (m < 10) "%.1f m (%.0f ft)".format(m, m * 3.281) else "%.0f m (%.0f ft)".format(m, m * 3.281)

    companion object {
        const val TIPS = "How to hunt:\n" +
            "1. Walk steadily in one direction for 10–15 m and watch the trend. Colder? Turn around.\n" +
            "2. At junctions, pause ~5 s in each direction (wait for 2 updates).\n" +
            "3. Body-block trick: hold the phone against your chest and turn slowly in a circle. Your body " +
            "soaks up ~10–15 dB, so the direction where the signal is WEAKEST is behind you – the AP is the opposite way.\n" +
            "4. Near the top of the meter, look up: enterprise APs live on ceilings, above ceiling tiles, and in " +
            "closets nobody has opened since 2014.\n" +
            "5. 5 GHz attenuates faster through walls than 2.4 GHz, so it pinpoints better at close range – " +
            "hunt the AP's 5 GHz BSSID if it has one.\n" +
            "6. 'Track' mode: whole radio merges all SSIDs on the same radio; whole AP also merges its other bands. " +
            "More BSSIDs = more readings per scan. For the final few metres, switch to the 5 GHz BSSID alone."
    }
}
