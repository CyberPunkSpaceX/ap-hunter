package dev.wirelesstools.aphunter

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View
import android.widget.ScrollView
import java.io.OutputStream

object Reports {
    fun scanCsv(aps: List<ApInfo>): String {
        val groups = ApGroups.build(aps)
        val gOf = HashMap<String, PhysAp>(); for (g in groups) for (m in g.members) gOf[m.bssid] = g
        val sb = StringBuilder(csvRow("ssid", "bssid", "vendor", "vendor_inferred", "rssi_dbm", "channel", "band", "width_mhz", "freq_mhz",
            "security", "wifi_standard", "bss_load_util_pct", "bss_load_clients", "ap_name", "physical_ap_key", "physical_ap_bssids",
            "beacon_airtime_pct", "saved_location", "saved_note", "rogue_watch"))
        for (a in aps.sortedByDescending { it.rssi }) {
            val g = gOf[a.bssid]; val s = SavedAps.map[a.bssid]
            sb.append(csvRow(a.ssid, a.bssid, a.vendor ?: "", a.vendorInferred, a.rssi, a.channel, a.band.label, a.widthMhz, a.freq,
                a.security, a.standard, a.bssLoad?.utilizationPct ?: "", a.bssLoad?.stations ?: "", a.apName ?: "", g?.key ?: "",
                g?.members?.size ?: 1, "%.2f".format(a.beaconAirtimePct), s?.location ?: "", s?.note ?: "", AllowList.verdict(a)?.name ?: ""))
        }
        return sb.toString()
    }

    fun healthCsv(aps: List<ApInfo>, conn: ConnInfo?): String {
        val sb = StringBuilder(csvRow("section", "severity", "item", "detail"))
        for (f in Analyzer.analyze(aps, conn)) sb.append(csvRow("finding", f.sev.label, f.title, f.detail))
        for (s in Analyzer.channelStats(aps)) {
            val u = s.maxUtil
            sb.append(csvRow("channel", "", "${s.band.label} ch ${s.channel}",
                "bssids=${s.aps.size}; radios=${s.radios.size}; loud_radios=${s.audibleRadios.size}; ssids=${s.ssids.size}; " +
                    "beacon_airtime_pct=${"%.1f".format(s.beaconAirtimePct)}; util_pct=${u?.load?.utilizationPct ?: ""}; strongest_dbm=${s.strongest}"))
        }
        return sb.toString()
    }

    /** Simple paginated PDF writer (A4, 72 dpi points). */
    private class Pdf(val ctx: Context, val out: OutputStream) {
        val doc = PdfDocument()
        val W = 595; val H = 842; val M = 40f
        var page: PdfDocument.Page? = null
        var y = 0f
        var n = 0
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)

        fun newPage() {
            page?.let { footer(); doc.finishPage(it) }
            n++
            page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, n).create())
            y = M
        }

        private fun footer() {
            val c = page!!.canvas
            tp.textSize = 8f; tp.color = Color.GRAY; tp.typeface = Typeface.DEFAULT
            c.drawText("AP Hunter by CPSX · ${ts(System.currentTimeMillis())} · page $n", M, H - 20f, tp)
        }

        fun text(s: String, size: Float = 10f, color: Int = Color.rgb(30, 30, 30), bold: Boolean = false, mono: Boolean = false, gapAfter: Float = 4f) {
            tp.textSize = size; tp.color = color
            tp.typeface = if (mono) Typeface.MONOSPACE else if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            val width = (W - 2 * M).toInt()
            val l = StaticLayout.Builder.obtain(s, 0, s.length, tp, width).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
            if (page == null || y + l.height > H - M - 10) newPage()
            val c = page!!.canvas
            c.save(); c.translate(M, y); l.draw(c); c.restore()
            y += l.height + gapAfter
        }

        fun logo() {
            val b = Logo.bitmap(ctx) ?: return
            if (page == null) newPage()
            val h = 46f; val w = h * b.width / b.height
            page!!.canvas.drawBitmap(b, null, RectF(M, y, M + w, y + h), Paint(Paint.FILTER_BITMAP_FLAG))
            y += h + 8
        }

        fun finish() { page?.let { footer(); doc.finishPage(it) }; doc.writeTo(out); doc.close() }
    }

    fun pdf(ctx: Context, aps: List<ApInfo>, conn: ConnInfo?, out: OutputStream) {
        val p = Pdf(ctx, out)
        p.newPage()
        p.logo()
        p.text("Wireless Health Report", 20f, bold = true)
        p.text("Generated ${ts(System.currentTimeMillis())} on ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})", 9f, Color.GRAY, gapAfter = 10f)
        if (conn != null) p.text("Connected: ${conn.ssid} · ${conn.bssid} · ${conn.rssi} dBm · ch ${WifiParser.channelOf(conn.freq)} · ${conn.linkMbps} Mbps", 10f)
        val findings = Analyzer.analyze(aps, conn)
        val groups = ApGroups.build(aps)
        p.text("Heard ${aps.size} BSSIDs from ${groups.size} physical APs, ${aps.map { it.ssid }.toSet().size} SSIDs. " +
            "${findings.count { it.sev == Sev.CRIT }} critical, ${findings.count { it.sev == Sev.WARN }} warnings.", 11f, bold = true, gapAfter = 12f)

        p.text("Findings", 15f, bold = true)
        for (f in findings) {
            val col = when (f.sev) { Sev.CRIT -> Color.rgb(200, 30, 30); Sev.WARN -> Color.rgb(200, 120, 0); Sev.OK -> Color.rgb(20, 140, 60); else -> Color.rgb(30, 90, 180) }
            p.text("[${f.sev.label}] ${f.title}", 11f, col, bold = true, gapAfter = 1f)
            p.text(f.detail, 9.5f, Color.rgb(60, 60, 60), gapAfter = 8f)
        }

        p.text("Channels", 15f, bold = true, gapAfter = 2f)
        p.text(String.format("%-8s %4s %7s %6s %6s %6s %8s %6s", "Band", "Ch", "BSSIDs", "Radios", "Loud", "SSIDs", "Beacon%", "Util%"), 8.5f, mono = true, bold = true, gapAfter = 0f)
        for (s in Analyzer.channelStats(aps)) {
            p.text(String.format("%-8s %4d %7d %6d %6d %6d %8.1f %6s", s.band.label, s.channel, s.aps.size, s.radios.size,
                s.audibleRadios.size, s.ssids.size, s.beaconAirtimePct, s.maxUtil?.load?.utilizationPct?.toString() ?: "-"), 8.5f, mono = true, gapAfter = 0f)
        }
        p.y += 10

        p.text("Access points (strongest first)", 15f, bold = true, gapAfter = 2f)
        p.text(String.format("%5s %4s %-22s %-17s %-24s", "dBm", "Ch", "SSID", "BSSID", "Vendor"), 8f, mono = true, bold = true, gapAfter = 0f)
        for (a in aps.sortedByDescending { it.rssi }.take(400)) {
            val flag = when (AllowList.verdict(a)) { Verdict.IMPERSONATION -> " !!TWIN"; Verdict.UNKNOWN -> " ?"; else -> "" }
            p.text(String.format("%5d %4d %-22s %-17s %-24s", a.rssi, a.channel, a.displaySsid.take(22), a.bssid,
                (a.vendor ?: "?").take(24)) + flag, 8f, mono = true, gapAfter = 0f)
        }
        p.y += 10
        p.text("Limits: stock Android sees decoded Wi-Fi only (no spectrum analysis, no non-Wi-Fi interference). Utilization comes " +
            "from BSS Load elements advertised by APs; beacon airtime is estimated from beacon size and basic rate. Physical-AP " +
            "grouping is a BSSID-pattern heuristic.", 8.5f, Color.GRAY)
        p.finish()
    }
}

class ExportScreen(act: MainActivity) : SubScreen(act) {
    override val view: View = ScrollView(act).apply {
        val col = act.vbox().apply { setPadding(act.dp(12), act.dp(12), act.dp(12), act.dp(24)) }
        col.addView(act.label("Export", 22f, C.TEXT, true), lp())
        col.addView(act.label("Exports use the latest scan. You choose where the file goes (Downloads, Drive, …).", 13f, C.DIM), lp().m(0, 0, 0, act.dp(10)))
        fun item(t: String, d: String, go: () -> Unit) {
            val c = act.card().apply { background = ripple(roundBg(C.CARD, act.dp(10).toFloat())); isClickable = true; setOnClickListener { go() } }
            c.addView(act.label(t, 16f, C.TEXT, true), lp()); c.addView(act.label(d, 13f, C.DIM), lp())
            col.addView(c, lp().m(0, 0, 0, act.dp(8)))
        }
        val stamp = { ts(System.currentTimeMillis(), "yyyyMMdd-HHmm") }
        fun need(): Boolean { if (Scanner.results.isEmpty()) { act.toast("No scan results yet"); return false }; return true }
        item("📄 Health report (PDF)", "Logo, findings, channel table and AP list, ready to hand to a client.") {
            if (need()) { val aps = Scanner.results; val c = Scanner.connection()
                act.exportFile("wifi-health-${stamp()}.pdf", "application/pdf") { Reports.pdf(act, aps, c, it) } }
        }
        item("📊 Health report (CSV)", "Findings plus per-channel statistics.") {
            if (need()) { val aps = Scanner.results; val c = Scanner.connection()
                act.exportFile("wifi-health-${stamp()}.csv", "text/csv") { it.write(Reports.healthCsv(aps, c).toByteArray()) } }
        }
        item("📋 Current scan (CSV)", "Every BSSID with vendor, channel, security, BSS Load, physical-AP grouping, saved notes and rogue status.") {
            if (need()) { val aps = Scanner.results
                act.exportFile("wifi-scan-${stamp()}.csv", "text/csv") { it.write(Reports.scanCsv(aps).toByteArray()) } }
        }
        col.addView(act.label("Other exports live with their tools: Saved APs, Walk test, Heatmap points and Snapshots each have a CSV button.", 12.5f, C.DIM), lp().m(0, act.dp(6), 0, 0))
        addView(col)
    }
}
