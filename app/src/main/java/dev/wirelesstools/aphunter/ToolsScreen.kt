package dev.wirelesstools.aphunter

import android.view.View
import android.widget.ScrollView

/** Base class for screens opened from the Tools tab. */
abstract class SubScreen(act: MainActivity) : Screen(act) {
    override val parent: Screen get() = act.toolsScreen
}

class ToolsScreen(act: MainActivity) : Screen(act) {
    private val heatmap by lazy { HeatmapScreen(act) }
    private val saved by lazy { SavedScreen(act) }
    private val walk by lazy { WalkScreen(act) }
    private val net by lazy { NetTestScreen(act) }
    private val snaps by lazy { SnapshotScreen(act) }
    private val export by lazy { ExportScreen(act) }
    private val help by lazy { HelpScreen(act) }

    override val view: View = ScrollView(act).apply {
        val col = act.vbox().apply { setPadding(act.dp(12), act.dp(16), act.dp(12), act.dp(24)) }
        col.addView(act.logoView(64), lp(WRAP, act.dp(64)).m(0, 0, 0, act.dp(4)))
        col.addView(act.label("AP Hunter toolkit", 20f, C.TEXT, true), lp().m(0, 0, 0, act.dp(12)))
        fun tool(icon: String, title: String, desc: String, open: () -> Screen) {
            val c = act.card().apply {
                background = ripple(roundBg(C.CARD, act.dp(10).toFloat()))
                isClickable = true
                setOnClickListener { act.show(open()) }
            }
            c.addView(act.label("$icon  $title", 16f, C.TEXT, true), lp())
            c.addView(act.label(desc, 13f, C.DIM), lp())
            col.addView(c, lp().m(0, 0, 0, act.dp(8)))
        }
        tool("🗺", "Floor-plan heatmap", "Load a floor-plan photo, tap where you stand while walking, and get a signal heatmap and an estimated AP spot.") { heatmap }
        tool("★", "Saved APs & rogue watch", "Your tagged APs with locations/notes (CSV export), plus an allow list that flags unknown APs and evil twins of your SSIDs.") { saved }
        tool("🚶", "Walk test: roaming + coverage holes", "Logs every roam while you walk, catches sticky clients and ping-pong roaming, and beeps when signal drops below your threshold.") { walk }
        tool("📶", "Connection tester", "Ping gateway, DNS and internet (latency, jitter, loss), DNS lookup time, and iPerf3 upload/download tests.") { net }
        tool("📸", "Survey snapshots", "Save the RF picture now, change something, save again, and compare before/after.") { snaps }
        tool("📄", "Export reports", "Current scan as CSV, health report as CSV or PDF for the client.") { export }
        tool("❓", "Help & limits", "Permissions, scan throttling, and what Android simply can't do.") { help }
        addView(col)
    }
}
