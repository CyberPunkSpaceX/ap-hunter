package dev.wirelesstools.aphunter

import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ScrollView

class SavedScreen(act: MainActivity) : SubScreen(act) {
    private val savedList = act.vbox()
    private val allowList = act.vbox()
    private val rogueSummary = act.label("", 13f, C.DIM)
    private lateinit var enableChip: Chip
    private var addType = "vendor"
    private val typeChips = ArrayList<Chip>()
    private val entry = act.input("e.g. cisco   /   00:18:0a   /   CorpWiFi")

    override val view: View = ScrollView(act).apply {
        val col = act.vbox().apply { setPadding(act.dp(12), act.dp(12), act.dp(12), act.dp(24)) }
        col.addView(act.label("Saved APs", 22f, C.TEXT, true), lp())
        col.addView(act.label("Long-press any AP in the Scan list → Save to add it here with a location and note.", 13f, C.DIM), lp())
        col.addView(act.button("Export saved APs (CSV)") { exportSaved() }, lp(WRAP, WRAP).m(0, act.dp(8), 0, act.dp(8)))
        col.addView(savedList, lp())

        col.addView(act.label("Rogue watch", 22f, C.TEXT, true), lp().m(0, act.dp(20), 0, 0))
        col.addView(act.label(
            "Anything not matching a Vendor or BSSID rule is flagged as unknown. An untrusted AP broadcasting one of " +
                "your SSIDs is flagged as a possible evil twin (critical). Alerts pop up while the app is open and show in Health.",
            13f, C.DIM), lp())
        val r1 = act.hbox()
        enableChip = r1.addChip(Chip(act, "Rogue watch ON", AllowList.enabled) { c ->
            AllowList.enabled = !AllowList.enabled; AllowList.save(); c.selectedState = AllowList.enabled
            c.text = if (AllowList.enabled) "Rogue watch ON" else "Rogue watch OFF"; renderAllow()
        })
        enableChip.text = if (AllowList.enabled) "Rogue watch ON" else "Rogue watch OFF"
        col.addView(r1, lp().m(0, act.dp(8), 0, act.dp(4)))
        col.addView(rogueSummary, lp().m(0, 0, 0, act.dp(8)))

        val tr = act.hbox()
        for ((t, l) in listOf("vendor" to "Vendor", "bssid" to "BSSID / OUI prefix", "ssid" to "My SSID")) tr.addChip(Chip(act, l, t == addType) { c ->
            addType = t; typeChips.forEach { it.selectedState = it === c }
        }).also { typeChips += it }
        col.addView(HorizontalScrollView(act).apply { addView(tr) }, lp())
        val ar = act.hbox()
        ar.addView(entry, lp(0, WRAP, 1f).m(0, act.dp(6), act.dp(8), act.dp(6)))
        ar.addView(act.button("Add") {
            if (AllowList.add(addType, entry.text.toString())) { entry.setText(""); renderAllow() } else act.toast("Not added (empty, duplicate, or BSSID shorter than 6 hex digits)")
        })
        col.addView(ar, lp())
        val q = act.hbox()
        q.addChip(Chip(act, "+ Cisco/Meraki vendors") { _ -> AllowList.add("vendor", "cisco"); AllowList.add("vendor", "meraki"); renderAllow() })
        q.addChip(Chip(act, "+ Trust everything visible now") { _ ->
            act.dialog().setTitle("Baseline").setMessage("Add all ${Scanner.results.size} currently visible BSSIDs as trusted? Anything new after this gets flagged.")
                .setPositiveButton("Add all") { _, _ -> Scanner.results.forEach { AllowList.add("bssid", it.bssid) }; renderAllow() }
                .setNegativeButton("Cancel", null).show()
        })
        q.addChip(Chip(act, "Clear list") { _ ->
            act.dialog().setTitle("Clear allow list?").setPositiveButton("Clear") { _, _ -> AllowList.entries.clear(); AllowList.save(); renderAllow() }
                .setNegativeButton("Cancel", null).show()
        })
        col.addView(HorizontalScrollView(act).apply { addView(q) }, lp().m(0, 0, 0, act.dp(8)))
        col.addView(allowList, lp())
        addView(col)
    }

    override fun onShow() { Scanner.setInterval(Scanner.relaxedInterval()); renderSaved(); renderAllow() }
    override fun onResults(aps: List<ApInfo>) { renderSaved(); renderAllow() }

    private fun renderSaved() {
        savedList.removeAllViews()
        if (SavedAps.map.isEmpty()) { savedList.addView(act.label("Nothing saved yet.", 14f, C.DIM)); return }
        val live = Scanner.results.associateBy { it.bssid }
        for (s in SavedAps.map.values.sortedByDescending { it.savedAt }) {
            val c = act.card()
            val now = live[s.bssid]
            c.addView(act.label("★ ${s.ssid.ifEmpty { "<hidden>" }}", 16f, C.TEXT, true), lp())
            c.addView(act.label("${s.bssid} · ${s.vendor ?: "unknown vendor"}", 12.5f, C.DIM).apply { typeface = android.graphics.Typeface.MONOSPACE }, lp())
            if (s.location.isNotBlank()) c.addView(act.label("📍 ${s.location}", 13.5f, C.TEXT), lp())
            if (s.note.isNotBlank()) c.addView(act.label("📝 ${s.note}", 13.5f, C.TEXT), lp())
            c.addView(act.label(
                if (now != null) "Visible now: ${now.rssi} dBm, ch ${now.channel}"
                else if (s.lastSeenAt > 0) "Last seen ${ts(s.lastSeenAt, "MMM d HH:mm")} at ${s.lastRssi} dBm" else "Not seen yet",
                12.5f, if (now != null) rssiColor(now.rssi) else C.DIM), lp())
            val b = act.hbox()
            b.addChip(Chip(act, "🎯 Hunt") { _ -> act.openFind(s.bssid) })
            b.addChip(Chip(act, "✎ Edit") { _ ->
                val ap = now ?: Snapshots.apFromJson(org.json.JSONObject().put("b", s.bssid).put("s", s.ssid).put("r", s.lastRssi).put("f", 2412).put("v", s.vendor ?: ""))
                showSaveDialog(act, ap) { renderSaved() }
            })
            b.addChip(Chip(act, "🗑 Remove") { _ -> SavedAps.remove(s.bssid); renderSaved() })
            c.addView(b, lp().m(0, act.dp(6), 0, 0))
            savedList.addView(c, lp().m(0, 0, 0, act.dp(6)))
        }
    }

    private fun renderAllow() {
        allowList.removeAllViews()
        val unk = Scanner.results.count { AllowList.verdict(it) == Verdict.UNKNOWN }
        val imp = Scanner.results.count { AllowList.verdict(it) == Verdict.IMPERSONATION }
        rogueSummary.text = if (!AllowList.enabled) "Off. Add rules, then switch it on."
        else "Now visible: $imp possible evil twins · $unk unknown APs · ${Scanner.results.size - unk - imp} trusted"
        rogueSummary.setTextColor(if (imp > 0) C.BAD else if (unk > 0) C.WARN else C.DIM)
        if (AllowList.entries.isEmpty()) { allowList.addView(act.label("No rules yet.", 14f, C.DIM)); return }
        for (e in AllowList.entries.toList()) {
            val r = act.hbox().apply { background = roundBg(C.CARD, act.dp(8).toFloat()); setPadding(act.dp(12), act.dp(8), act.dp(8), act.dp(8)) }
            r.addView(act.label(AllowList.pretty(e), 14f, C.TEXT), lp(0, WRAP, 1f))
            r.addView(act.label("✕", 18f, C.BAD, true).apply { setPadding(act.dp(12), 0, act.dp(8), 0); setOnClickListener { AllowList.remove(e); renderAllow() } })
            allowList.addView(r, lp().m(0, 0, 0, act.dp(4)))
        }
    }

    private fun exportSaved() = act.exportFile("saved-aps-${ts(System.currentTimeMillis(), "yyyyMMdd-HHmm")}.csv", "text/csv") { out ->
        val sb = StringBuilder(csvRow("bssid", "ssid", "vendor", "location", "note", "saved_at", "last_seen", "last_rssi_dbm"))
        for (s in SavedAps.map.values) sb.append(csvRow(s.bssid, s.ssid, s.vendor, s.location, s.note, ts(s.savedAt),
            if (s.lastSeenAt > 0) ts(s.lastSeenAt) else "", s.lastRssi))
        out.write(sb.toString().toByteArray())
    }
}
