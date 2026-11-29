package dev.wirelesstools.aphunter

import android.graphics.Typeface
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

class ScanScreen(act: MainActivity) : Screen(act) {
    private var vendorGroup: VendorGroup? = null
    private var band: Band? = null
    private var sort = 0
    private val sorts = listOf("Signal", "SSID", "Channel", "Vendor")
    private var auto = true
    private var grouped = false
    private var all: List<ApInfo> = emptyList()
    private var shown: List<ApInfo> = emptyList()

    private val status = act.label("", 12f, C.DIM)
    private val search = EditText(act).apply {
        hint = "Filter: SSID, BSSID (aa:bb:cc…), vendor, AP name"
        setHintTextColor(C.DIM)
        setTextColor(C.TEXT)
        textSize = 14f
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        background = roundBg(C.CARD2, act.dp(8).toFloat())
        setPadding(act.dp(12), act.dp(10), act.dp(12), act.dp(10))
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { render() }
        })
    }
    private val adapter = Adapter()
    private val bar = act.scanBar()
    private val vendorChips = ArrayList<Chip>()
    private val bandChips = ArrayList<Chip>()
    private lateinit var autoChip: Chip
    private lateinit var sortChip: Chip

    override val view: View = act.vbox().apply {
        setPadding(act.dp(12), act.dp(12), act.dp(12), 0)
        val head = act.hbox()
        val brand = act.hbox()
        brand.addView(act.logoView(30))
        brand.addView(act.label(" AP Hunter", 17f, C.TEXT, true))
        head.addView(brand, lp(0, WRAP, 1f))
        autoChip = head.addChip(Chip(act, "Auto", auto) { c -> auto = !auto; c.selectedState = auto; applyInterval() })
        scanBtn = act.button("Scan now") { manualScan() }
        head.addView(scanBtn)
        addView(head, lp())
        addView(bar, lp(MATCH, act.dp(4)).m(0, act.dp(4), 0, 0))
        addView(status, lp().m(0, act.dp(4), 0, act.dp(8)))
        addView(search, lp())

        val vrow = act.hbox()
        vrow.addChip(Chip(act, "All vendors", true) { c -> vendorGroup = null; vendorChips.forEach { it.selectedState = it === c }; render() }).also { vendorChips += it }
        for (g in VENDOR_GROUPS) vrow.addChip(Chip(act, g.label) { c ->
            vendorGroup = g; vendorChips.forEach { it.selectedState = it === c }; render()
        }).also { vendorChips += it }
        addView(HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(vrow) }, lp().m(0, act.dp(8), 0, 0))

        val brow = act.hbox()
        val bands = listOf<Band?>(null, Band.B24, Band.B5, Band.B6)
        for (b in bands) brow.addChip(Chip(act, b?.label ?: "All bands", b == null) { c ->
            band = b; bandChips.forEach { it.selectedState = it === c }; render()
        }).also { bandChips += it }
        brow.addChip(Chip(act, "Group by AP", grouped) { c -> grouped = !grouped; c.selectedState = grouped; render() })
        sortChip = brow.addChip(Chip(act, "Sort: Signal") { c ->
            sort = (sort + 1) % sorts.size; c.text = "Sort: ${sorts[sort]}"; render()
        })
        addView(HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(brow) }, lp().m(0, act.dp(6), 0, act.dp(6)))

        val list = ListView(act).apply {
            divider = null
            dividerHeight = act.dp(6)
            this.adapter = this@ScanScreen.adapter
            setOnItemClickListener { _, _, pos, _ -> act.openFind(shown[pos].bssid, if (grouped) 2 else -1) }
            setOnItemLongClickListener { _, _, pos, _ -> actions(shown[pos]); true }
        }
        addView(list, lp(MATCH, 0, 1f))
    }

    private fun applyInterval() = Scanner.setInterval(if (auto) Scanner.relaxedInterval() else 0)

    private lateinit var scanBtn: android.widget.TextView
    private val ticker = object : Runnable {
        override fun run() {
            updateStatus()
            scanBtn.text = if (Scanner.scanning) "Scanning…" else "Scan now"
            bar.visibility = if (Scanner.scanning) View.VISIBLE else View.INVISIBLE
            view.postDelayed(this, 1000)
        }
    }

    private fun manualScan() {
        act.manualScan()
        scanBtn.text = if (Scanner.scanning) "Scanning…" else "Scan now"
        bar.visibility = if (Scanner.scanning) View.VISIBLE else View.INVISIBLE
        render()
    }

    override fun onShow() { applyInterval(); view.removeCallbacks(ticker); view.post(ticker) }
    override fun onHide() { view.removeCallbacks(ticker) }

    override fun onResults(aps: List<ApInfo>) { all = aps; render() }

    private fun matchesQuery(ap: ApInfo, q: String): Boolean {
        if (q.isEmpty()) return true
        val ql = q.lowercase()
        val hexQ = ql.filter { it.isLetterOrDigit() }
        val looksHex = hexQ.length >= 4 && hexQ.all { it in '0'..'9' || it in 'a'..'f' }
        if (looksHex && ap.bssid.replace(":", "").contains(hexQ)) return true
        return ap.ssid.lowercase().contains(ql) || ap.bssid.contains(ql) ||
            (ap.vendor?.lowercase()?.contains(ql) ?: false) || (ap.apName?.lowercase()?.contains(ql) ?: false)
    }

    fun render() {
        val q = search.text.toString().trim()
        val vg = vendorGroup
        var list = all.filter { (vg == null || vg.matches(it)) && (band == null || it.band == band) && matchesQuery(it, q) }
        if (grouped) list = list.groupBy { Scanner.groupOf[it.bssid]?.key ?: it.bssid }.values.map { g -> g.maxByOrNull { it.rssi }!! }
        list = when (sort) {
            1 -> list.sortedWith(cmp({ it.ssid.lowercase() }, { -it.rssi }))
            2 -> list.sortedWith(cmp({ it.freq }, { -it.rssi }))
            3 -> list.sortedWith(cmp({ it.vendor ?: "~" }, { -it.rssi }))
            else -> list.sortedByDescending { it.rssi }
        }
        shown = list
        adapter.notifyDataSetChanged()
        updateStatus()
    }

    private fun updateStatus() {
        val ssids = shown.map { it.ssid }.toSet().size
        val db = if (OuiDb.loaded) "" else " · loading vendor DB…"
        val hint = if (all.isEmpty()) "Waiting for the first scan… (needs Location permission + Location ON)"
        else "Tap an AP to hunt it · long-press for save / trust / filter"
        status.text = "${shown.size} of ${all.size} BSSIDs · $ssids SSIDs · ${Scanner.statusLine()}$db\n$hint"
    }

    private fun actions(ap: ApInfo) {
        val g = Scanner.groupOf[ap.bssid]
        val items = arrayListOf<Pair<String, () -> Unit>>(
            "Hunt this BSSID" to { act.openFind(ap.bssid, 0) },
            "Hunt the whole physical AP" + (if (g != null && g.members.size > 1) " (${g.members.size} BSSIDs)" else "") to { act.openFind(ap.bssid, 2) },
            (if (SavedAps.map.containsKey(ap.bssid)) "Edit saved note…" else "★ Save AP with location/note…") to { saveDialog(ap) },
            "Trust this BSSID (rogue watch)" to { AllowList.add("bssid", ap.bssid); act.toast("Trusted ${ap.bssid}"); render() },
            "Trust this AP's OUI ${ap.bssid.substring(0, 8)}" to { AllowList.add("bssid", ap.bssid.substring(0, 8)); act.toast("Trusted OUI"); render() },
            "Mark \"${ap.displaySsid}\" as MY SSID (evil-twin alerts)" to { AllowList.add("ssid", ap.ssid); act.toast("Added SSID"); render() },
            "Filter list by this OUI" to { search.setText(ap.bssid.substring(0, 8)) },
            "Copy BSSID" to {
                val cm = act.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("BSSID", ap.bssid)); act.toast("Copied ${ap.bssid}")
            }
        )
        act.dialog().setTitle("${ap.displaySsid}  ${ap.bssid}")
            .setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }
            .show()
    }

    fun saveDialog(ap: ApInfo) = showSaveDialog(act, ap) { render() }

    private class Holder(val ssid: TextView, val rssi: TextView, val l2: TextView, val l3: TextView, val l4: TextView)

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(p: Int): Any = shown[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getView(p: Int, convert: View?, parent: ViewGroup?): View {
            val v: View
            val h: Holder
            if (convert == null) {
                val card = act.card()
                val top = act.hbox()
                val ssid = act.label("", 16f, C.TEXT, true)
                val rssi = act.label("", 16f, C.TEXT, true)
                top.addView(ssid, lp(0, WRAP, 1f))
                top.addView(rssi, lp(WRAP, WRAP))
                val l2 = act.label("", 12.5f, C.DIM).apply { typeface = Typeface.MONOSPACE }
                val l3 = act.label("", 12.5f, C.DIM)
                val l4 = act.label("", 12.5f, C.ACCENT, true)
                card.addView(top, lp()); card.addView(l2, lp()); card.addView(l3, lp()); card.addView(l4, lp())
                card.layoutParams = AbsListView.LayoutParams(MATCH, WRAP)
                h = Holder(ssid, rssi, l2, l3, l4)
                card.tag = h
                v = card
            } else { v = convert; h = convert.tag as Holder }
            val ap = shown[p]
            val saved = SavedAps.map[ap.bssid]
            h.ssid.text = (if (saved != null) "★ " else "") + ap.displaySsid
            h.ssid.setTextColor(if (ap.ssid.isEmpty()) C.DIM else C.TEXT)
            h.rssi.text = "${ap.rssi} dBm"
            h.rssi.setTextColor(rssiColor(ap.rssi))
            h.l2.text = "${ap.bssid}  ${ap.vendorLabel}"
            val extra = ArrayList<String>()
            extra += ap.bandChannel
            extra += ap.security
            if (ap.standard.isNotEmpty()) extra += ap.standard
            ap.bssLoad?.let { extra += "load ${it.utilizationPct}% / ${it.stations} clients" }
            ap.apName?.let { extra += "AP name: $it" }
            if (ap.ageMs > 30000) extra += "seen ${ap.ageMs / 1000}s ago"
            h.l3.text = extra.joinToString(" · ")
            val tags = ArrayList<String>()
            when (AllowList.verdict(ap)) {
                Verdict.IMPERSONATION -> tags += "⚠ EVIL TWIN? Your SSID from an untrusted AP"
                Verdict.UNKNOWN -> tags += "⚠ Not on your allow list"
                else -> {}
            }
            val g = Scanner.groupOf[ap.bssid]
            if (g != null && g.members.size > 1) tags += g.summary + if (grouped) ": " + g.ssids.take(6).joinToString(", ") else ""
            if (saved != null && (saved.location + saved.note).isNotBlank()) tags += "★ ${saved.location} ${saved.note}".trim()
            h.l4.text = tags.joinToString("\n")
            h.l4.visibility = if (tags.isEmpty()) View.GONE else View.VISIBLE
            h.l4.setTextColor(if (tags.firstOrNull()?.startsWith("⚠") == true) C.BAD else C.ACCENT)
            return v
        }
    }
}

/** Save / edit an AP with a location tag and note. */
fun showSaveDialog(act: MainActivity, ap: ApInfo, after: () -> Unit) {
    val cur = SavedAps.map[ap.bssid]
    val box = act.vbox().apply { setPadding(act.dp(20), act.dp(8), act.dp(20), 0) }
    val loc = act.input("Location (e.g. Bldg 2, 3rd floor, room 314)", cur?.location ?: "")
    val note = act.input("Note (e.g. replace – AIR-AP2802I, asset #4411)", cur?.note ?: "")
    box.addView(loc, lp().m(0, 0, 0, act.dp(8))); box.addView(note, lp())
    act.dialog().setTitle("★ ${ap.displaySsid} ${ap.bssid}").setView(box)
        .setPositiveButton("Save") { _, _ ->
            val l = loc.text.toString().trim(); val n = note.text.toString().trim()
            if (cur != null) { cur.location = l; cur.note = n; SavedAps.save() } else SavedAps.upsert(ap, l, n)
            act.toast("Saved"); after()
        }
        .setNegativeButton("Cancel", null)
        .apply { if (cur != null) setNeutralButton("Remove") { _, _ -> SavedAps.remove(ap.bssid); after() } }
        .show()
}
