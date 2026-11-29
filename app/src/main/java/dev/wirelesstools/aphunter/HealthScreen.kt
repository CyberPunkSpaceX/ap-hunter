package dev.wirelesstools.aphunter

import android.view.View
import android.widget.ScrollView

class HealthScreen(act: MainActivity) : Screen(act) {
    private val list = act.vbox()
    private val summary = act.label("", 13f, C.DIM)

    override val view: View = ScrollView(act).apply {
        val col = act.vbox().apply { setPadding(act.dp(12), act.dp(12), act.dp(12), act.dp(24)) }
        val head = act.hbox()
        head.addView(act.label("Health check", 22f, C.TEXT, true), lp(0, WRAP, 1f))
        head.addView(act.button("Re-scan") { act.manualScan() })
        col.addView(head, lp())
        col.addView(summary, lp().m(0, act.dp(4), 0, act.dp(10)))
        col.addView(list, lp())
        addView(col)
    }

    override fun onShow() { Scanner.setInterval(Scanner.relaxedInterval()) }

    override fun onResults(aps: List<ApInfo>) {
        val findings = Analyzer.analyze(aps, Scanner.connection())
        val crit = findings.count { it.sev == Sev.CRIT }
        val warn = findings.count { it.sev == Sev.WARN }
        summary.text = "${aps.size} BSSIDs · ${aps.map { it.ssid }.toSet().size} SSIDs · $crit critical · $warn warnings · ${Scanner.statusLine()}"
        list.removeAllViews()
        if (aps.isEmpty()) list.addView(act.label("No scan results yet. Check the banner at the top for permissions/location.", 14f, C.DIM))
        for (f in findings) {
            val card = act.card().apply {
                background = roundBg(C.CARD, act.dp(10).toFloat(), act.dp(1), f.sev.color)
            }
            card.addView(act.label(f.sev.label, 11f, f.sev.color, true), lp())
            card.addView(act.label(f.title, 15.5f, C.TEXT, true), lp())
            card.addView(act.label(f.detail, 13f, C.DIM), lp().m(0, act.dp(4), 0, 0))
            list.addView(card, lp().m(0, 0, 0, act.dp(8)))
        }
    }
}
