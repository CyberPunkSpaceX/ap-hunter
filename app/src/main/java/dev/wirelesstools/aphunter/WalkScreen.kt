package dev.wirelesstools.aphunter

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ScrollView

class WalkEvent(val t: Long, val kind: String, val text: String)
class RssiSample(val t: Long, val bssid: String?, val ssid: String, val rssi: Int?, val freq: Int)

/** Runs independently of which tab is visible, so you can walk with the Scan or Find tab open. */
object WalkLogger {
    var running = false; private set
    var holeAlarm = true
    var threshold = -70
    val events = ArrayList<WalkEvent>()
    val samples = ArrayList<RssiSample>()
    var roamCount = 0; private set
    var holeCount = 0; private set
    val listeners = ArrayList<() -> Unit>()

    private val h = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var tone: ToneGenerator? = null
    private var lastBssid: String? = null
    private var lastRssi = 0
    private var lastFreq = 0
    private var holeStart = 0L
    private var holeMin = 0
    private var lowSince = 0L
    private var lastSticky = 0L
    private var lastPingPong = 0L
    private val roams = ArrayList<Triple<Long, String, String>>()

    private val tick = object : Runnable {
        override fun run() { if (!running) return; step(); h.postDelayed(this, 1000) }
    }

    fun start(ctx: Context) {
        if (running) return
        app = ctx.applicationContext
        tone = try { ToneGenerator(AudioManager.STREAM_MUSIC, 90) } catch (e: Exception) { null }
        running = true
        lastBssid = null; holeStart = 0; lowSince = 0
        log("INFO", "Walk test started (hole threshold $threshold dBm)")
        h.post(tick)
    }

    fun stop() {
        if (!running) return
        running = false
        h.removeCallbacks(tick)
        closeHole(System.currentTimeMillis())
        log("INFO", "Walk test stopped: $roamCount roams, $holeCount coverage holes")
        tone?.release(); tone = null
        notifyListeners()
    }

    fun clear() { events.clear(); samples.clear(); roams.clear(); roamCount = 0; holeCount = 0; notifyListeners() }

    private fun log(kind: String, text: String) {
        events += WalkEvent(System.currentTimeMillis(), kind, text)
        if (events.size > 2000) events.removeAt(0)
    }

    private fun notifyListeners() { for (l in listeners.toList()) l() }

    private fun ch(f: Int) = WifiParser.channelOf(f)

    private fun closeHole(now: Long) {
        if (holeStart == 0L) return
        val dur = (now - holeStart) / 1000
        if (dur >= 2) { holeCount++; log("HOLE", "Coverage hole: ${dur}s below $threshold dBm (worst ${holeMin} dBm)") }
        holeStart = 0
    }

    private fun alarm() {
        try { tone?.startTone(ToneGenerator.TONE_PROP_NACK, 180) } catch (_: Exception) {}
        try {
            @Suppress("DEPRECATION") val v = app?.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator?
            v?.vibrate(VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Exception) {}
    }

    private fun step() {
        val now = System.currentTimeMillis()
        val c = Scanner.connection()
        samples += RssiSample(now, c?.bssid, c?.ssid ?: "", c?.rssi, c?.freq ?: 0)
        if (samples.size > 7200) samples.removeAt(0)

        if (c == null || c.bssid == null) {
            if (lastBssid != null) log("DISCONNECT", "Lost connection (last $lastBssid at $lastRssi dBm)")
            lastBssid = null
        } else {
            val prev = lastBssid
            if (prev == null) log("INFO", "Connected to ${c.ssid} ${c.bssid} at ${c.rssi} dBm, ch ${ch(c.freq)}")
            else if (prev != c.bssid) {
                roamCount++
                log("ROAM", "Roamed $prev ($lastRssi dBm, ch ${ch(lastFreq)}) → ${c.bssid} (${c.rssi} dBm, ch ${ch(c.freq)})")
                roams += Triple(now, prev, c.bssid)
                roams.removeAll { now - it.first > 60_000 }
                val involved = roams.flatMap { listOf(it.second, it.third) }.toSet()
                if (roams.size >= 3 && involved.size <= 2 && now - lastPingPong > 60_000) {
                    lastPingPong = now
                    log("PINGPONG", "Ping-pong roaming: ${roams.size} roams in 60 s between ${involved.joinToString(" ↔ ")}. " +
                        "Usually two APs with near-equal signal here; adjust power or roaming thresholds.")
                }
            }
            lastBssid = c.bssid; lastRssi = c.rssi; lastFreq = c.freq

            // sticky client: weak and staying put while a much better BSSID of the same SSID is right there
            if (c.rssi < -72) {
                if (lowSince == 0L) lowSince = now
                if (now - lowSince > 10_000 && now - lastSticky > 60_000) {
                    val better = Scanner.results.filter { it.ssid == c.ssid && it.bssid != c.bssid && it.ageMs < 30_000 && it.rssi >= c.rssi + 10 }
                        .maxByOrNull { it.rssi }
                    if (better != null) {
                        lastSticky = now
                        log("STICKY", "Sticky client: stuck on ${c.bssid} at ${c.rssi} dBm for ${(now - lowSince) / 1000}s while " +
                            "${better.bssid} offers ${better.rssi} dBm. Consider 802.11k/v/r, min-RSSI or lower AP power.")
                    }
                }
            } else lowSince = 0L
        }

        val weak = c == null || c.bssid == null || c.rssi < threshold
        if (holeAlarm && weak) {
            if (holeStart == 0L) { holeStart = now; holeMin = c?.rssi ?: -127 }
            holeMin = minOf(holeMin, c?.rssi ?: -127)
            alarm()
        } else closeHole(now)
        notifyListeners()
    }
}

class SparkView(ctx: Context) : View(ctx) {
    var values: List<Int?> = emptyList(); set(v) { field = v; invalidate() }
    var threshold = -70
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), context.dp(110))
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        fun y(r: Int) = h - ((r + 95).coerceIn(0, 65) / 65f) * h
        p.style = Paint.Style.FILL; p.color = C.CARD; c.drawRect(0f, 0f, w, h, p)
        p.color = C.BAD; p.alpha = 40; c.drawRect(0f, y(threshold), w, h, p); p.alpha = 255
        p.style = Paint.Style.STROKE; p.strokeWidth = 1f; p.color = C.BAD
        c.drawLine(0f, y(threshold), w, y(threshold), p)
        p.color = C.DIM; p.textSize = context.dp(10).toFloat(); p.style = Paint.Style.FILL
        c.drawText("$threshold dBm", context.dp(4).toFloat(), y(threshold) - context.dp(3), p)
        if (values.size < 2) return
        val n = values.size
        path.reset()
        var started = false
        for ((i, v) in values.withIndex()) {
            val x = i * w / (n - 1)
            if (v == null) { started = false; continue }
            if (!started) { path.moveTo(x, y(v)); started = true } else path.lineTo(x, y(v))
        }
        p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(2).toFloat(); p.color = C.ACCENT
        c.drawPath(path, p)
    }
}

class WalkScreen(act: MainActivity) : SubScreen(act) {
    private val big = act.label("--", 40f, C.TEXT, true)
    private val conn = act.label("", 13f, C.DIM)
    private val counts = act.label("", 14f, C.TEXT, true)
    private val spark = SparkView(act)
    private val list = act.vbox()
    private lateinit var startBtn: android.widget.TextView
    private val thrChips = ArrayList<Chip>()
    private val listener: () -> Unit = { render() }

    override val view: View = ScrollView(act).apply {
        val col = act.vbox().apply { setPadding(act.dp(12), act.dp(12), act.dp(12), act.dp(24)) }
        col.addView(act.label("Walk test", 22f, C.TEXT, true), lp())
        col.addView(act.label("Roaming log + coverage-hole alarm for the network you're connected to. Keeps running " +
            "(screen on) if you switch tabs, until you press Stop.", 13f, C.DIM), lp())
        val r = act.hbox()
        startBtn = act.button("▶ Start") {
            if (WalkLogger.running) { WalkLogger.stop(); act.keepScreenOn(false) } else { WalkLogger.start(act); act.keepScreenOn(true) }
            render()
        }
        r.addView(startBtn, lp(WRAP, WRAP).m(0, 0, act.dp(8), 0))
        r.addChip(Chip(act, "🔔 Hole alarm", WalkLogger.holeAlarm) { c -> WalkLogger.holeAlarm = !WalkLogger.holeAlarm; c.selectedState = WalkLogger.holeAlarm })
        r.addChip(Chip(act, "Clear") { _ -> WalkLogger.clear() })
        r.addChip(Chip(act, "⤓ CSV") { _ -> exportCsv() })
        col.addView(HorizontalScrollView(act).apply { addView(r) }, lp().m(0, act.dp(10), 0, act.dp(6)))
        val tr = act.hbox()
        tr.addView(act.label("Alarm below: ", 13f, C.DIM))
        for (t in listOf(-65, -67, -70, -75, -80)) tr.addChip(Chip(act, "$t", t == WalkLogger.threshold) { c ->
            WalkLogger.threshold = t; spark.threshold = t; thrChips.forEach { it.selectedState = it === c }; spark.invalidate()
        }).also { thrChips += it }
        col.addView(HorizontalScrollView(act).apply { addView(tr) }, lp().m(0, 0, 0, act.dp(8)))
        col.addView(big, lp())
        col.addView(conn, lp())
        col.addView(spark, lp().m(0, act.dp(8), 0, act.dp(8)))
        col.addView(counts, lp().m(0, 0, 0, act.dp(8)))
        col.addView(list, lp())
        addView(col)
    }

    override fun onShow() {
        spark.threshold = WalkLogger.threshold
        WalkLogger.listeners += listener
        Scanner.setInterval(Scanner.relaxedInterval())
        render()
    }

    override fun onHide() { WalkLogger.listeners -= listener }

    private fun render() {
        startBtn.text = if (WalkLogger.running) "■ Stop" else "▶ Start"
        val c = Scanner.connection()
        if (c == null) { big.text = "Not connected"; big.setTextColor(C.BAD); conn.text = "Connect to the Wi-Fi you want to test." }
        else {
            big.text = "${c.rssi} dBm"; big.setTextColor(if (c.rssi < WalkLogger.threshold) C.BAD else rssiColor(c.rssi))
            val v = c.bssid?.let { OuiDb.lookup(it)?.name } ?: ""
            conn.text = "${c.ssid} · ${c.bssid} $v\nch ${WifiParser.channelOf(c.freq)} · link ${c.linkMbps} Mbps"
        }
        spark.values = WalkLogger.samples.takeLast(180).map { it.rssi }
        counts.text = if (WalkLogger.running || WalkLogger.events.isNotEmpty())
            "Roams: ${WalkLogger.roamCount} · Coverage holes: ${WalkLogger.holeCount} · " +
                "Sticky: ${WalkLogger.events.count { it.kind == "STICKY" }} · Ping-pong: ${WalkLogger.events.count { it.kind == "PINGPONG" }}"
        else "Press Start, then walk your normal route."
        list.removeAllViews()
        for (e in WalkLogger.events.takeLast(150).asReversed()) {
            val col = when (e.kind) { "ROAM" -> C.ACCENT; "HOLE", "DISCONNECT" -> C.BAD; "STICKY", "PINGPONG" -> C.WARN; else -> C.DIM }
            list.addView(act.label("${ts(e.t, "HH:mm:ss")}  ${e.text}", 13f, col), lp().m(0, 0, 0, act.dp(4)))
        }
    }

    private fun exportCsv() = act.exportFile("walk-test-${ts(System.currentTimeMillis(), "yyyyMMdd-HHmm")}.csv", "text/csv") { out ->
        val sb = StringBuilder(csvRow("time", "type", "bssid", "ssid", "rssi_dbm", "channel", "detail"))
        val rows = ArrayList<Pair<Long, String>>()
        for (s in WalkLogger.samples) rows += s.t to csvRow(ts(s.t), "SAMPLE", s.bssid, s.ssid, s.rssi, if (s.freq > 0) WifiParser.channelOf(s.freq) else "", "")
        for (e in WalkLogger.events) rows += e.t to csvRow(ts(e.t), e.kind, "", "", "", "", e.text)
        rows.sortedBy { it.first }.forEach { sb.append(it.second) }
        out.write(sb.toString().toByteArray())
    }
}
