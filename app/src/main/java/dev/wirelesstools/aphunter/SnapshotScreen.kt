package dev.wirelesstools.aphunter

import android.view.View
import android.widget.ScrollView

class SnapshotScreen(act: MainActivity) : SubScreen(act) {
    private val name = act.input("Label, e.g. 'Before: 2.4 GHz off on floor 3'")
    private val list = act.vbox()
    private val result = act.vbox()
    private var a: Long? = null
    private var b: Long? = null

    override val view: View = ScrollView(act).apply {
        val col = act.vbox().apply { setPadding(act.dp(12), act.dp(12), act.dp(12), act.dp(24)) }
        col.addView(act.label("Survey snapshots", 22f, C.TEXT, true), lp())
        col.addView(act.label("Save a snapshot where you stand, make your change (channels, power, SSIDs), come back to " +
            "the same spot, save again, then pick A (before) and B (after) to compare.", 13f, C.DIM), lp())
        col.addView(name, lp().m(0, act.dp(8), 0, act.dp(6)))
        col.addView(act.button("📸 Save snapshot now") {
            if (Scanner.results.isEmpty()) { act.toast("No scan results yet"); return@button }
            val l = name.text.toString().trim().ifEmpty { "Snapshot ${ts(System.currentTimeMillis(), "MMM d HH:mm")}" }
            Snapshots.add(l, Scanner.results)
            name.setText("")
            act.toast("Saved \"$l\" (${Scanner.results.size} BSSIDs)")
            render()
        }, lp(WRAP, WRAP))
        col.addView(list, lp().m(0, act.dp(10), 0, 0))
        col.addView(result, lp().m(0, act.dp(10), 0, 0))
        addView(col)
    }

    override fun onShow() { Scanner.setInterval(Scanner.relaxedInterval()); render() }

    private fun render() {
        list.removeAllViews()
        if (Snapshots.list.isEmpty()) list.addView(act.label("No snapshots yet.", 14f, C.DIM))
        for (s in Snapshots.list) {
            val c = act.card()
            val tag = (if (s.id == a) "🅰 " else "") + (if (s.id == b) "🅱 " else "")
            c.addView(act.label("$tag${s.label}", 15f, C.TEXT, true), lp())
            c.addView(act.label("${ts(s.id, "MMM d HH:mm")} · ${s.aps.size} BSSIDs · ${s.aps.map { it.ssid }.toSet().size} SSIDs", 12.5f, C.DIM), lp())
            val r = act.hbox()
            r.addChip(Chip(act, "A (before)", s.id == a) { _ -> a = s.id; render(); compare() })
            r.addChip(Chip(act, "B (after)", s.id == b) { _ -> b = s.id; render(); compare() })
            r.addChip(Chip(act, "⤓ CSV") { _ -> act.exportFile("snapshot-${ts(s.id, "yyyyMMdd-HHmm")}.csv", "text/csv") { it.write(Reports.scanCsv(s.aps).toByteArray()) } })
            r.addChip(Chip(act, "🗑") { _ -> Snapshots.remove(s); if (a == s.id) a = null; if (b == s.id) b = null; render(); compare() })
            c.addView(android.widget.HorizontalScrollView(act).apply { addView(r) }, lp().m(0, act.dp(6), 0, 0))
            list.addView(c, lp().m(0, 0, 0, act.dp(6)))
        }
    }

    private fun compare() {
        result.removeAllViews()
        val sa = Snapshots.list.firstOrNull { it.id == a } ?: return
        val sb = Snapshots.list.firstOrNull { it.id == b } ?: run {
            result.addView(act.label("Now pick B (after).", 14f, C.DIM)); return
        }
        result.addView(act.label("Compare: ${sa.label} → ${sb.label}", 18f, C.TEXT, true), lp().m(0, 0, 0, act.dp(6)))
        fun line(t: String, col: Int = C.TEXT) = result.addView(act.label(t, 13.5f, col), lp().m(0, 0, 0, act.dp(3)))
        fun head(t: String) = result.addView(act.label(t, 15f, C.ACCENT, true), lp().m(0, act.dp(10), 0, act.dp(4)))
        fun arrow(x: Number, y: Number) = "$x → $y"

        val fa = Analyzer.analyze(sa.aps, null); val fb = Analyzer.analyze(sb.aps, null)
        head("Overview")
        line("BSSIDs: ${arrow(sa.aps.size, sb.aps.size)} · SSIDs: ${arrow(sa.aps.map { it.ssid }.toSet().size, sb.aps.map { it.ssid }.toSet().size)} · " +
            "physical APs: ${arrow(ApGroups.build(sa.aps).size, ApGroups.build(sb.aps).size)}")
        val ca = fa.count { it.sev == Sev.CRIT }; val cb = fb.count { it.sev == Sev.CRIT }
        val wa = fa.count { it.sev == Sev.WARN }; val wb = fb.count { it.sev == Sev.WARN }
        line("Critical: ${arrow(ca, cb)} · Warnings: ${arrow(wa, wb)}", if (cb + wb < ca + wa) C.GOOD else if (cb + wb > ca + wa) C.BAD else C.TEXT)

        val ta = fa.filter { it.sev == Sev.CRIT || it.sev == Sev.WARN }.map { it.title }.toSet()
        val tb = fb.filter { it.sev == Sev.CRIT || it.sev == Sev.WARN }.map { it.title }.toSet()
        (ta - tb).forEach { line("✓ fixed: $it", C.GOOD) }
        (tb - ta).forEach { line("✗ new: $it", C.BAD) }

        head("Channels (changed only)")
        val sA = Analyzer.channelStats(sa.aps).associateBy { "${it.band.label} ch ${it.channel}" }
        val sB = Analyzer.channelStats(sb.aps).associateBy { "${it.band.label} ch ${it.channel}" }
        var any = false
        for (k in (sA.keys + sB.keys)) {
            val x = sA[k]; val y = sB[k]
            val parts = ArrayList<String>()
            val n1 = x?.aps?.size ?: 0; val n2 = y?.aps?.size ?: 0
            if (n1 != n2) parts += "BSSIDs ${arrow(n1, n2)}"
            val r1 = x?.audibleRadios?.size ?: 0; val r2 = y?.audibleRadios?.size ?: 0
            if (r1 != r2) parts += "loud radios ${arrow(r1, r2)}"
            val b1 = x?.beaconAirtimePct ?: 0.0; val b2 = y?.beaconAirtimePct ?: 0.0
            if (Math.abs(b1 - b2) >= 1) parts += "beacons ${"%.0f".format(b1)}% → ${"%.0f".format(b2)}%"
            val u1 = x?.maxUtil?.load?.utilizationPct; val u2 = y?.maxUtil?.load?.utilizationPct
            if (u1 != u2 && (u1 != null || u2 != null)) parts += "util ${u1 ?: "–"}% → ${u2 ?: "–"}%"
            if (parts.isNotEmpty()) { any = true; line("$k: ${parts.joinToString(" · ")}") }
        }
        if (!any) line("No channel-level changes.", C.DIM)

        val mA = sa.aps.associateBy { it.bssid }; val mB = sb.aps.associateBy { it.bssid }
        val added = sb.aps.filter { it.bssid !in mA }.sortedByDescending { it.rssi }
        val gone = sa.aps.filter { it.bssid !in mB }.sortedByDescending { it.rssi }
        head("New BSSIDs (${added.size})")
        added.take(10).forEach { line("+ ${it.displaySsid} ${it.bssid} ${it.rssi} dBm ch ${it.channel} ${it.vendor ?: ""}") }
        head("Gone BSSIDs (${gone.size})")
        gone.take(10).forEach { line("− ${it.displaySsid} ${it.bssid} ${it.rssi} dBm ch ${it.channel} ${it.vendor ?: ""}") }
        val common = sa.aps.filter { it.bssid in mB }.map { it to mB[it.bssid]!! }
        if (common.isNotEmpty()) {
            head("Signal changes (${common.size} BSSIDs in both)")
            line("Average change: ${"%+.1f".format(common.map { it.second.rssi - it.first.rssi }.average())} dB")
            common.sortedByDescending { Math.abs(it.second.rssi - it.first.rssi) }.take(6).forEach { (x, y) ->
                line("${x.displaySsid} ${x.bssid}: ${x.rssi} → ${y.rssi} dBm" + if (x.channel != y.channel) " (ch ${x.channel} → ${y.channel})" else "")
            }
        }
    }
}
