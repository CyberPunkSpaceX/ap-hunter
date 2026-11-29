package dev.wirelesstools.aphunter

import android.view.View
import android.widget.ScrollView

class HelpScreen(act: MainActivity) : SubScreen(act) {
    override val view: View = ScrollView(act).apply {
        val col = act.vbox().apply { setPadding(act.dp(12), act.dp(12), act.dp(12), act.dp(24)) }
        col.addView(act.label("Help & limits", 22f, C.TEXT, true), lp())
        fun section(t: String, b: String) {
            col.addView(act.label(t, 16f, C.ACCENT, true), lp().m(0, act.dp(14), 0, act.dp(4)))
            col.addView(act.label(b, 13.5f, C.TEXT), lp())
        }
        section("Permissions",
            "Android treats Wi-Fi scans as location data (they can pinpoint you), so scan results are only delivered " +
                "when the app has Location (Android 12 and older) or Nearby Wi-Fi devices + Location (Android 13+) " +
                "permission AND the phone's Location toggle is on. Nothing leaves your phone and there are no analytics. The only network traffic is the Connection tester's ping/DNS/iPerf3, and only when you press its buttons.")
        section("Scan throttling (the big one)",
            "Android limits foreground apps to 4 scan requests every 2 minutes. That makes the AP finder painfully slow. " +
                "To fix it:\n1. Settings → About phone → tap 'Build number' 7 times to unlock Developer options.\n" +
                "2. Settings → System → Developer options → Networking → turn OFF 'Wi-Fi scan throttling'.\n" +
                "After that the Find tab updates about every 2–4 seconds (depends on the phone's Wi-Fi chip).")
        col.addView(act.button("Open Developer options") { act.openDeveloperOptions() }, lp(WRAP, WRAP).m(0, act.dp(8), 0, 0))
        section("Passive only",
            "AP Hunter only reads what the phone's normal Wi-Fi scan hears (beacons/probe responses). It never " +
                "connects, deauths, injects or transmits anything of its own.")
        section("Vendor lookup",
            "Vendors come from an offline copy of the IEEE OUI registry (54,000+ prefixes, Nov 2026). Extra SSIDs often use " +
                "'locally administered' BSSIDs that aren't registered; the app infers those from the real MAC or from " +
                "neighbouring BSSIDs on the same radio and marks them '(inferred)'. Cisco APs with the Aironet IE enabled " +
                "(CCX) also broadcast their AP hostname, shown as 'AP name'.")
        section("Finding an AP",
            "RSSI bounces ±5 dB even standing still, so trust the trend, not single readings. The distance estimate " +
                "uses a log-distance path-loss model and is deliberately labelled rough: one concrete wall can double it.")
        section("What Android can't do",
            "• No spectrum analysis: non-Wi-Fi interference is invisible.\n" +
                "• No monitor mode / packet capture, so no retry rates or per-client airtime.\n" +
                "• Channel utilization is only known when APs advertise BSS Load (Android 11+ needed to read it).\n" +
                "• Hidden SSIDs show as <hidden>; their names aren't revealed.")
        addView(col)
    }
}
