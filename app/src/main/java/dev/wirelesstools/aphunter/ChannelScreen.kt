package dev.wirelesstools.aphunter

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView

class ChannelGraphView(ctx: Context) : View(ctx) {
    var band: Band = Band.B24
    var aps: List<ApInfo> = emptyList()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    private fun range(): IntArray = when (band) {
        Band.B24 -> intArrayOf(2400, 2496)
        Band.B5 -> intArrayOf(5150, 5900)
        Band.B6 -> intArrayOf(5925, 7125)
        else -> intArrayOf(2400, 2500)
    }

    private val leftPad get() = context.dp(34).toFloat()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val screenW = resources.displayMetrics.widthPixels - context.dp(24)
        val r = range()
        val want = if (band == Band.B24) screenW else (leftPad + (r[1] - r[0]) * context.dp(2f) / 1f).toInt()
        setMeasuredDimension(maxOf(screenW, want), context.dp(260))
    }

    override fun onDraw(c: Canvas) {
        val r = range()
        val w = width.toFloat(); val h = height.toFloat()
        val top = context.dp(18).toFloat(); val bottom = h - context.dp(22)
        val plotW = w - leftPad - context.dp(6)
        fun fx(f: Int) = leftPad + (f - r[0]) / (r[1] - r[0]).toFloat() * plotW
        fun fy(rssi: Int) = bottom - ((rssi + 100).coerceIn(0, 75) / 75f) * (bottom - top)

        p.textSize = context.dp(10).toFloat()
        p.strokeWidth = 1f
        // grid
        for (db in -90..-30 step 10) {
            val y = fy(db)
            p.color = C.CARD2; p.style = Paint.Style.STROKE
            c.drawLine(leftPad, y, w, y, p)
            p.color = C.DIM; p.style = Paint.Style.FILL; p.textAlign = Paint.Align.RIGHT
            c.drawText("$db", leftPad - context.dp(4), y + context.dp(3), p)
        }
        // channel ticks
        p.textAlign = Paint.Align.CENTER
        val chans: List<Pair<Int, Boolean>> = when (band) {
            Band.B24 -> (1..14).map { it to true }
            Band.B5 -> ((36..64 step 4) + (100..144 step 4) + (149..177 step 4)).map { it to true }
            Band.B6 -> (1..233 step 4).map { it to ((it - 1) % 16 == 0) }
            else -> emptyList()
        }
        for ((ch, lab) in chans) {
            val f = when (band) { Band.B24 -> if (ch == 14) 2484 else 2407 + ch * 5; Band.B5 -> 5000 + ch * 5; else -> 5950 + ch * 5 }
            val x = fx(f)
            p.color = C.CARD2; p.style = Paint.Style.STROKE
            c.drawLine(x, bottom, x, bottom + context.dp(4), p)
            if (lab) { p.color = C.DIM; p.style = Paint.Style.FILL; c.drawText("$ch", x, h - context.dp(6), p) }
        }
        // APs (one shape per radio, strongest BSSID wins, labelled with SSID count)
        val radios = aps.filter { it.band == band }.groupBy { "${it.channel}-${it.radioKey}" }.values
            .map { g -> g.maxByOrNull { it.rssi }!! to g.size }.sortedBy { it.first.rssi }
        p.textSize = context.dp(10).toFloat()
        for ((ap, n) in radios) {
            val x1 = fx(ap.spanLow); val x2 = fx(ap.spanHigh); val y = fy(ap.rssi)
            val shoulder = (x2 - x1) * 0.18f
            path.reset()
            path.moveTo(x1, bottom)
            path.cubicTo(x1 + shoulder * 0.6f, y, x1 + shoulder, y, x1 + shoulder * 1.5f, y)
            path.lineTo(x2 - shoulder * 1.5f, y)
            path.cubicTo(x2 - shoulder, y, x2 - shoulder * 0.6f, y, x2, bottom)
            val col = hashColor(ap.ssid + ap.radioKey)
            p.style = Paint.Style.FILL; p.color = col; p.alpha = 38
            c.drawPath(path, p)
            p.style = Paint.Style.STROKE; p.alpha = 230; p.strokeWidth = context.dp(1.5f).toFloat()
            c.drawPath(path, p)
            p.style = Paint.Style.FILL; p.alpha = 255; p.strokeWidth = 1f
            val name = ap.displaySsid.take(14) + if (n > 1) " +${n - 1}" else ""
            c.drawText(name, (x1 + x2) / 2, y - context.dp(3), p)
        }
        if (radios.isEmpty()) {
            p.color = C.DIM; p.textSize = context.dp(13).toFloat()
            c.drawText("Nothing heard on ${band.label}", w / 2, h / 2, p)
        }
    }
}

class ChannelScreen(act: MainActivity) : Screen(act) {
    private var band = Band.B24
    private val graph = ChannelGraphView(act)
    private val table = act.vbox()
    private val bandChips = ArrayList<Chip>()
    private var aps: List<ApInfo> = emptyList()

    override val view: View = act.vbox().apply {
        setPadding(act.dp(12), act.dp(12), act.dp(12), 0)
        addView(act.label("Channels", 22f, C.TEXT, true), lp())
        val row = act.hbox()
        for (b in listOf(Band.B24, Band.B5, Band.B6)) row.addChip(Chip(act, b.label, b == band) { c ->
            band = b; bandChips.forEach { it.selectedState = it === c }; render()
        }).also { bandChips += it }
        addView(row, lp().m(0, act.dp(8), 0, act.dp(8)))
        addView(HorizontalScrollView(act).apply { addView(graph) }, lp())
        val sv = ScrollView(act)
        val inner = act.vbox().apply { setPadding(0, act.dp(8), 0, act.dp(24)) }
        inner.addView(table, lp())
        inner.addView(act.label(
            "Beacon airtime = estimated % of the channel used just by beacons you can hear (102.4 ms interval, " +
                "actual beacon size and basic rate when Android exposes them). Utilization comes from APs that broadcast " +
                "the BSS Load element. Radios = distinct physical AP radios (BSSIDs grouped by consecutive MACs).\n\n" +
                "Real spectrum analysis (non-Wi-Fi interference: microwaves, Bluetooth, cameras) isn't possible on stock " +
                "Android – the Wi-Fi chip only hands over decoded Wi-Fi frames.", 12f, C.DIM), lp().m(0, act.dp(10), 0, 0))
        sv.addView(inner)
        addView(sv, lp(MATCH, 0, 1f))
    }

    override fun onShow() { Scanner.setInterval(Scanner.relaxedInterval()) }

    override fun onResults(aps: List<ApInfo>) { this.aps = aps; render() }

    private fun render() {
        graph.band = band
        graph.aps = aps
        graph.requestLayout(); graph.invalidate()
        table.removeAllViews()
        val stats = Analyzer.channelStats(aps).filter { it.band == band }
        if (stats.isEmpty()) { table.addView(act.label("No networks on ${band.label}.", 14f, C.DIM)); return }
        for (s in stats.sortedByDescending { it.audibleRadios.size * 100 + it.aps.size }) {
            val card = act.card()
            val head = act.hbox()
            head.addView(act.label("Ch ${s.channel}", 17f, C.TEXT, true), lp(0, WRAP, 1f))
            val air = s.beaconAirtimePct
            head.addView(act.label("beacons ${"%.1f".format(air)}%", 13f,
                when { air >= 20 -> C.BAD; air >= 10 -> C.WARN; else -> C.GOOD }, true))
            card.addView(head, lp())
            val u = s.maxUtil
            val util = if (u != null) "Utilization ${u.load.utilizationPct}% (${u.load.stations} clients, per ${u.ap.displaySsid})"
            else "Utilization: not advertised"
            val maxPerRadio = s.radios.values.maxOf { it.size }
            card.addView(act.label(
                "${s.aps.size} BSSIDs · ${s.radios.size} radios (${s.audibleRadios.size} loud) · ${s.ssids.size} SSIDs · " +
                    "strongest ${s.strongest} dBm\nMax SSIDs on one radio: $maxPerRadio\n$util", 13f,
                if (u != null && u.load.utilizationPct >= 50) C.WARN else C.DIM), lp())
            table.addView(card, lp().m(0, 0, 0, act.dp(6)))
        }
    }
}
