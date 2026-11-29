package dev.wirelesstools.aphunter

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.pow
import kotlin.math.sqrt

/** One survey point: where you stood (0..1 of the plan) and every BSSID's RSSI there. */
class HeatPoint(val x: Float, val y: Float, val t: Long, val rssi: Map<String, Int>)

object HeatmapStore {
    var plan: String = ""
    var target: String = ""
    val points = ArrayList<HeatPoint>()

    fun load() {
        points.clear()
        val o = Store.read("heatmap.json") ?: return
        plan = o.optString("plan"); target = o.optString("target")
        for (j in o.optJSONArray("points")?.objects() ?: emptyList()) {
            val r = HashMap<String, Int>()
            val ro = j.getJSONObject("r")
            for (k in ro.keys()) r[k] = ro.getInt(k)
            points += HeatPoint(j.getDouble("x").toFloat(), j.getDouble("y").toFloat(), j.optLong("t"), r)
        }
    }

    fun save() {
        val a = JSONArray()
        for (p in points) {
            val r = JSONObject(); for ((k, v) in p.rssi) r.put(k, v)
            a.put(JSONObject().put("x", p.x.toDouble()).put("y", p.y.toDouble()).put("t", p.t).put("r", r))
        }
        Store.write("heatmap.json", JSONObject().put("plan", plan).put("target", target).put("points", a))
    }

    /** RSSI of the target at a point; with "whole AP" we take the best of its BSSIDs. */
    fun value(p: HeatPoint, bssids: Set<String>): Int? = bssids.mapNotNull { p.rssi[it] }.maxOrNull()

    /** Weighted centroid of the strongest readings (power-weighted). Needs 3+ points. */
    fun estimate(bssids: Set<String>): Pair<Float, Float>? {
        val v = points.mapNotNull { p -> value(p, bssids)?.let { p to it } }.sortedByDescending { it.second }.take(4)
        if (v.size < 3) return null
        var sx = 0.0; var sy = 0.0; var sw = 0.0
        for ((p, r) in v) { val w = 10.0.pow(r / 10.0); sx += p.x * w; sy += p.y * w; sw += w }
        return (sx / sw).toFloat() to (sy / sw).toFloat()
    }
}

class HeatmapView(ctx: Context) : View(ctx) {
    var plan: Bitmap? = null; set(v) { field = v; heat = null; requestLayout(); invalidate() }
    var bssids: Set<String> = emptySet(); set(v) { field = v; heat = null; invalidate() }
    var pending: Pair<Float, Float>? = null; set(v) { field = v; invalidate() }
    var onTapPoint: ((Float, Float) -> Unit)? = null
    private var heat: Bitmap? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dst = RectF()

    fun pointsChanged() { heat = null; invalidate() }

    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        val b = plan
        val height = if (b != null) (width.toFloat() * b.height / b.width).toInt() else (width * 1.3f).toInt()
        setMeasuredDimension(width, height)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_UP) {
            onTapPoint?.invoke((e.x / width).coerceIn(0f, 1f), (e.y / height).coerceIn(0f, 1f))
            performClick()
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    /** Inverse-distance-weighted interpolation on a coarse grid; blank far from any reading. */
    private fun buildHeat(): Bitmap? {
        val pts = HeatmapStore.points.mapNotNull { pt -> HeatmapStore.value(pt, bssids)?.let { Triple(pt.x, pt.y * height / width.toFloat(), it) } }
        if (pts.isEmpty() || width == 0) return null
        val cols = 60
        val rows = (cols * height / width.toFloat()).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(cols, rows, Bitmap.Config.ARGB_8888)
        val aspect = height / width.toFloat()
        for (cy in 0 until rows) for (cx in 0 until cols) {
            val x = (cx + 0.5f) / cols; val y = (cy + 0.5f) / rows * aspect
            var sw = 0.0; var sv = 0.0; var nearest = Float.MAX_VALUE
            for ((px, py, r) in pts) {
                val d2 = (px - x) * (px - x) + (py - y) * (py - y)
                nearest = minOf(nearest, d2)
                val w = 1.0 / (d2 + 0.0004).pow(1.5)
                sw += w; sv += w * r
            }
            val reach = sqrt(nearest)
            if (reach > 0.22f) continue
            val v = sv / sw
            val col = heatColor(heat(v))
            val alpha = (150 * (1f - reach / 0.22f)).toInt().coerceIn(0, 150)
            bmp.setPixel(cx, cy, (alpha shl 24) or (col and 0xFFFFFF))
        }
        return bmp
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val b = plan
        if (b != null) {
            dst.set(0f, 0f, w, h)
            c.drawBitmap(b, null, dst, p)
        } else {
            p.color = C.CARD; c.drawRect(0f, 0f, w, h, p)
            p.color = C.CARD2; p.strokeWidth = 1f
            val step = w / 12
            var x = 0f; while (x < w) { c.drawLine(x, 0f, x, h, p); x += step }
            var y = 0f; while (y < h) { c.drawLine(0f, y, w, y, p); y += step }
            p.color = C.DIM; p.textAlign = Paint.Align.CENTER; p.textSize = context.dp(13).toFloat()
            c.drawText("No floor plan: tap 'Load floor plan' or use this grid", w / 2, context.dp(24).toFloat(), p)
        }
        if (heat == null) heat = buildHeat()
        heat?.let { hb -> p.isFilterBitmap = true; dst.set(0f, 0f, w, h); c.drawBitmap(hb, Rect(0, 0, hb.width, hb.height), dst, p) }

        p.textAlign = Paint.Align.CENTER
        p.textSize = context.dp(10).toFloat()
        val r = context.dp(9).toFloat()
        for (pt in HeatmapStore.points) {
            val v = HeatmapStore.value(pt, bssids)
            val x = pt.x * w; val y = pt.y * h
            p.style = Paint.Style.FILL
            p.color = if (v == null) C.DIM else heatColor(heat(v.toDouble()))
            c.drawCircle(x, y, r, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(1.5f).toFloat(); p.color = C.BG
            c.drawCircle(x, y, r, p)
            p.style = Paint.Style.FILL; p.color = C.TEXT
            c.drawText(v?.toString() ?: "–", x, y - r - context.dp(3), p)
        }
        pending?.let { (px, py) ->
            p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(3).toFloat(); p.color = C.ACCENT
            c.drawCircle(px * w, py * h, r * 1.6f, p)
            p.style = Paint.Style.FILL
            c.drawText("measuring…", px * w, py * h + r * 3.2f, p)
        }
        HeatmapStore.estimate(bssids)?.let { (ex, ey) ->
            val x = ex * w; val y = ey * h; val s = context.dp(16).toFloat()
            p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(3).toFloat(); p.color = C.BAD
            c.drawCircle(x, y, s, p)
            c.drawLine(x - s * 1.6f, y, x + s * 1.6f, y, p); c.drawLine(x, y - s * 1.6f, x, y + s * 1.6f, p)
            p.style = Paint.Style.FILL; p.textSize = context.dp(12).toFloat(); p.typeface = android.graphics.Typeface.DEFAULT_BOLD
            c.drawText("AP probably here", x, y + s * 2.6f, p)
            p.typeface = android.graphics.Typeface.DEFAULT
        }
    }
}

class HeatmapScreen(act: MainActivity) : SubScreen(act) {
    private val map = HeatmapView(act)
    private val info = act.label("", 13f, C.DIM)
    private val targetLabel = act.label("", 14f, C.TEXT, true)
    private var pendingAt = 0L
    private var wholeAp = true

    init {
        HeatmapStore.load()
        loadPlan()
        map.onTapPoint = { x, y ->
            map.pending = x to y
            pendingAt = SystemClock.elapsedRealtime()
            val r = Scanner.scanNow()
            if (r == Scanner.Req.THROTTLED) act.toast("Android is throttling scans; this point will be recorded on the next scan (~${(Scanner.nextAllowedInMs() + 999) / 1000}s). Stand still.", true)
            renderInfo()
        }
    }

    override val view: View = ScrollView(act).apply {
        val col = act.vbox().apply { setPadding(act.dp(12), act.dp(12), act.dp(12), act.dp(24)) }
        col.addView(act.label("Floor-plan heatmap", 22f, C.TEXT, true), lp())
        val r1 = act.hbox()
        r1.addChip(Chip(act, "🖼 Load floor plan") { _ ->
            act.openDocument("image/*") { uri -> HeatmapStore.plan = uri.toString(); HeatmapStore.save(); loadPlan() }
        })
        r1.addChip(Chip(act, "🎯 Pick AP") { _ -> pickTarget() })
        r1.addChip(Chip(act, "Whole AP", wholeAp) { c -> wholeAp = !wholeAp; c.selectedState = wholeAp; applyTarget() })
        r1.addChip(Chip(act, "Use last scan") { _ -> map.pending?.let { (x, y) -> record(x, y, Scanner.results) } ?: act.toast("Tap your position on the plan first") })
        r1.addChip(Chip(act, "↶ Undo") { _ -> if (HeatmapStore.points.isNotEmpty()) { HeatmapStore.points.removeAt(HeatmapStore.points.size - 1); HeatmapStore.save(); map.pointsChanged(); renderInfo() } })
        r1.addChip(Chip(act, "🗑 Clear") { _ ->
            act.dialog().setTitle("Clear all survey points?").setPositiveButton("Clear") { _, _ ->
                HeatmapStore.points.clear(); HeatmapStore.save(); map.pointsChanged(); renderInfo()
            }.setNegativeButton("Cancel", null).show()
        })
        r1.addChip(Chip(act, "⤓ CSV") { _ -> exportCsv() })
        col.addView(HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(r1) }, lp().m(0, act.dp(8), 0, act.dp(6)))
        col.addView(targetLabel, lp())
        col.addView(info, lp().m(0, act.dp(2), 0, act.dp(8)))
        col.addView(map, lp())
        col.addView(act.label(
            "How to survey: pick the AP, then walk. Every few metres stand still, tap where you are on the plan, and wait for " +
                "the point to land (it records on the next fresh scan). Cover the area in a loose grid, especially around " +
                "the warm spots. Every point stores ALL APs, so you can switch the AP afterwards without re-walking. " +
                "The red crosshair is the power-weighted centre of your strongest readings: walls bend it, so finish " +
                "with the Find AP tab.", 12.5f, C.DIM), lp().m(0, act.dp(10), 0, 0))
        addView(col)
    }

    private fun loadPlan() {
        val u = HeatmapStore.plan
        if (u.isEmpty()) { map.plan = null; return }
        try {
            val uri = Uri.parse(u)
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            act.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, o) }
            var sample = 1
            while (o.outWidth / sample > 2048 || o.outHeight / sample > 2048) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            map.plan = act.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, opts) }
        } catch (e: Exception) {
            map.plan = null
            act.toast("Couldn't open the floor plan image (${e.message}). Load it again.")
        }
    }

    private fun targetSet(): Set<String> {
        val t = HeatmapStore.target
        if (t.isEmpty()) return emptySet()
        if (!wholeAp) return setOf(t)
        val g = Scanner.groupOf[t]
        return if (g != null) g.members.map { it.bssid }.toSet() + t else setOf(t)
    }

    private fun applyTarget() { map.bssids = targetSet(); renderInfo() }

    private fun pickTarget() {
        val aps = Scanner.results.sortedByDescending { it.rssi }.take(40)
        val ft = act.findScreen.currentTarget()
        val labels = ArrayList<String>()
        val vals = ArrayList<String>()
        if (ft != null) { labels += "Same as Find AP target ($ft)"; vals += ft }
        for (a in aps) { labels += "${a.displaySsid}  ${a.bssid}  ${a.rssi} dBm  ${a.vendor ?: ""}"; vals += a.bssid }
        if (labels.isEmpty()) { act.toast("No APs yet. Wait for a scan."); return }
        act.dialog().setTitle("Which AP?").setItems(labels.toTypedArray()) { _, i ->
            HeatmapStore.target = vals[i]; HeatmapStore.save(); applyTarget()
        }.show()
    }

    private fun record(x: Float, y: Float, aps: List<ApInfo>) {
        val m = HashMap<String, Int>()
        for (a in aps) if (a.ageMs < 30_000) m[a.bssid] = a.rssi
        HeatmapStore.points += HeatPoint(x, y, System.currentTimeMillis(), m)
        HeatmapStore.save()
        map.pending = null
        map.pointsChanged()
        val v = HeatmapStore.value(HeatmapStore.points.last(), targetSet())
        act.toast(if (v != null) "Point ${HeatmapStore.points.size}: $v dBm" else "Point ${HeatmapStore.points.size} saved (target not heard here)")
        renderInfo()
    }

    override fun onShow() {
        Scanner.setInterval(2000)
        act.keepScreenOn(true)
        applyTarget()
    }

    override fun onHide() { act.keepScreenOn(false) }

    override fun onResults(aps: List<ApInfo>) {
        val pend = map.pending
        if (pend != null) {
            // a reading counts if the scan happened after the tap
            val tapUs = pendingAt * 1000
            if (aps.any { it.timestampUs > tapUs }) record(pend.first, pend.second, aps.filter { it.timestampUs > tapUs - 3_000_000 })
        }
        if (map.bssids.isEmpty() || wholeAp) applyTarget() else renderInfo()
    }

    private fun renderInfo() {
        val t = HeatmapStore.target
        val ap = Scanner.results.firstOrNull { it.bssid == t }
        targetLabel.text = if (t.isEmpty()) "No AP picked: tap 🎯 Pick AP" else "AP: ${ap?.displaySsid ?: ""} $t" +
            (if (wholeAp && map.bssids.size > 1) " (+${map.bssids.size - 1} sibling BSSIDs)" else "") + (ap?.let { "  now ${it.rssi} dBm" } ?: "")
        val n = HeatmapStore.points.size
        val withT = HeatmapStore.points.count { HeatmapStore.value(it, map.bssids) != null }
        info.text = "$n points ($withT hear this AP) · ${Scanner.statusLine()}" +
            (if (map.pending != null) "\n⏳ Waiting for a fresh scan to record your tapped spot…" else "\nTap the plan where you're standing to add a point.") +
            (if (withT in 1..2) "\nNeed 3+ points that hear the AP for a location estimate." else "")
    }

    private fun exportCsv() = act.exportFile("heatmap-${ts(System.currentTimeMillis(), "yyyyMMdd-HHmm")}.csv", "text/csv") { out ->
        val sb = StringBuilder(csvRow("point", "time", "x_frac", "y_frac", "bssid", "ssid", "vendor", "rssi_dbm"))
        val names = Scanner.results.associateBy { it.bssid }
        for ((i, p) in HeatmapStore.points.withIndex()) for ((b, r) in p.rssi) {
            sb.append(csvRow(i + 1, ts(p.t), "%.4f".format(p.x), "%.4f".format(p.y), b, names[b]?.ssid ?: "", names[b]?.vendor ?: OuiDb.lookup(b)?.name ?: "", r))
        }
        out.write(sb.toString().toByteArray())
    }
}
