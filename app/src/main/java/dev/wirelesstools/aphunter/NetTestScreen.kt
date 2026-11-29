package dev.wirelesstools.aphunter

import android.content.Context
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.concurrent.thread
import kotlin.math.abs

class PingResult(val host: String, val label: String, val sent: Int, val rtts: List<Double>, val method: String, val error: String?) {
    val loss: Double get() = if (sent == 0) 100.0 else (sent - rtts.size) * 100.0 / sent
    val avg: Double get() = if (rtts.isEmpty()) 0.0 else rtts.average()
    val min: Double get() = rtts.minOrNull() ?: 0.0
    val max: Double get() = rtts.maxOrNull() ?: 0.0
    /** mean absolute difference between consecutive RTTs (RFC 3550-style jitter) */
    val jitter: Double get() = if (rtts.size < 2) 0.0 else rtts.zipWithNext { a, b -> abs(b - a) }.average()
}

object NetTools {
    private val TIME = Regex("time[=<]([0-9.]+)")

    fun ping(host: String, label: String, count: Int = 20): PingResult {
        try {
            val p = ProcessBuilder("/system/bin/ping", "-c", "$count", "-i", "0.2", "-W", "2", host).redirectErrorStream(true).start()
            val rtts = ArrayList<Double>()
            p.inputStream.bufferedReader().forEachLine { l -> TIME.find(l)?.groupValues?.get(1)?.toDoubleOrNull()?.let { rtts += it } }
            p.waitFor()
            if (rtts.isNotEmpty() || p.exitValue() == 1) return PingResult(host, label, count, rtts, "ICMP", null)
        } catch (_: Exception) {}
        // ICMP not allowed on this phone: fall back to TCP connect time (DNS port, then HTTPS)
        val rtts = ArrayList<Double>()
        var err: String? = null
        for (i in 0 until 10) for (port in intArrayOf(53, 443)) {
            try {
                val t = System.nanoTime()
                Socket().use { it.connect(InetSocketAddress(host, port), 1500) }
                rtts += (System.nanoTime() - t) / 1e6
                break
            } catch (e: Exception) { err = e.message }
        }
        return PingResult(host, label, 10, rtts, "TCP connect", if (rtts.isEmpty()) err else null)
    }

    fun dnsTime(name: String): Pair<Double, String> {
        val t = System.nanoTime()
        val r = try { InetAddress.getAllByName(name).firstOrNull()?.hostAddress ?: "?" } catch (e: Exception) { "NXDOMAIN/err" }
        return (System.nanoTime() - t) / 1e6 to r
    }

    class LinkInfo(val gateway: String?, val dns: List<String>, val ip: String?)

    @Suppress("DEPRECATION")
    fun linkInfo(ctx: Context): LinkInfo {
        var gw: String? = null; val dns = ArrayList<String>(); var ip: String? = null
        try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val lp = cm.getLinkProperties(cm.activeNetwork)
            if (lp != null) {
                for (r in lp.routes) if (r.destination.prefixLength == 0 && r.gateway != null && r.gateway is Inet4Address) gw = r.gateway!!.hostAddress
                lp.dnsServers.forEach { dns += it.hostAddress ?: "" }
                ip = lp.linkAddresses.firstOrNull { it.address is Inet4Address }?.address?.hostAddress
            }
        } catch (_: Exception) {}
        if (gw == null) try {
            val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val g = wm.dhcpInfo.gateway
            if (g != 0) gw = "${g and 0xff}.${(g shr 8) and 0xff}.${(g shr 16) and 0xff}.${(g shr 24) and 0xff}"
        } catch (_: Exception) {}
        return LinkInfo(gw, dns.filter { it.isNotEmpty() }, ip)
    }
}

class NetTestScreen(act: MainActivity) : SubScreen(act) {
    private val linkTxt = act.label("", 13.5f, C.TEXT)
    private val pingOut = act.vbox()
    private val iperfLive = act.label("", 15f, C.ACCENT, true)
    private val iperfOut = act.vbox()
    private val prefs = act.getSharedPreferences("nettest", Context.MODE_PRIVATE)
    private val host = act.input("iPerf3 server IP or name", prefs.getString("host", "") ?: "")
    private val port = act.input("port", prefs.getString("port", "5201") ?: "5201").apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER }
    private var secs = 10
    private val secChips = ArrayList<Chip>()
    @Volatile private var busy = false
    private var iperf: Iperf3? = null
    private lateinit var pingBtn: android.widget.TextView

    override val view: View = ScrollView(act).apply {
        val col = act.vbox().apply { setPadding(act.dp(12), act.dp(12), act.dp(12), act.dp(24)) }
        col.addView(act.label("Connection tester", 22f, C.TEXT, true), lp())
        col.addView(linkTxt, lp().m(0, act.dp(6), 0, act.dp(10)))
        pingBtn = act.button("Run ping + DNS tests") { runPings() }
        col.addView(pingBtn, lp(WRAP, WRAP))
        col.addView(pingOut, lp().m(0, act.dp(8), 0, act.dp(16)))

        col.addView(act.label("iPerf3 throughput", 18f, C.TEXT, true), lp())
        col.addView(act.label("Run `iperf3 -s` on a wired PC or server on the same LAN, then test here. That measures the " +
            "Wi-Fi + LAN path without the internet in the way. Public iPerf servers work too but are often busy.", 12.5f, C.DIM), lp())
        val hr = act.hbox()
        hr.addView(host, lp(0, WRAP, 1f).m(0, act.dp(6), act.dp(6), act.dp(6)))
        hr.addView(port, lp(act.dp(80), WRAP))
        col.addView(hr, lp())
        val sr = act.hbox()
        sr.addView(act.label("Duration: ", 13f, C.DIM))
        for (s in listOf(5, 10, 20, 30)) sr.addChip(Chip(act, "${s}s", s == secs) { c -> secs = s; secChips.forEach { it.selectedState = it === c } }).also { secChips += it }
        col.addView(HorizontalScrollView(act).apply { addView(sr) }, lp())
        val br = act.hbox()
        br.addView(act.button("⬆ Upload") { runIperf(false) }, lp(WRAP, WRAP).m(0, act.dp(8), act.dp(8), act.dp(8)))
        br.addView(act.button("⬇ Download") { runIperf(true) }, lp(WRAP, WRAP).m(0, act.dp(8), act.dp(8), act.dp(8)))
        br.addChip(Chip(act, "Stop") { _ -> iperf?.cancelled = true })
        col.addView(br, lp())
        col.addView(iperfLive, lp())
        col.addView(iperfOut, lp().m(0, act.dp(6), 0, 0))
        addView(col)
    }

    override fun onShow() { renderLink() }

    private fun renderLink() {
        val c = Scanner.connection()
        val li = NetTools.linkInfo(act)
        linkTxt.text = if (c == null) "Not connected to Wi-Fi. Tests will use whatever network is active." else
            "Wi-Fi: ${c.ssid} · ${c.bssid}\n${c.rssi} dBm · ch ${WifiParser.channelOf(c.freq)} · link ${c.linkMbps} Mbps\n" +
                "IP ${li.ip ?: "?"} · gateway ${li.gateway ?: "?"} · DNS ${li.dns.joinToString(", ").ifEmpty { "?" }}"
    }

    private fun verdict(r: PingResult, isGw: Boolean): Pair<Int, String> {
        if (r.rtts.isEmpty()) return C.BAD to "no replies" + (r.error?.let { " ($it)" } ?: "")
        val issues = ArrayList<String>()
        if (r.loss > 0) issues += "${"%.0f".format(r.loss)}% loss"
        if (isGw && r.avg > 20) issues += "slow to the gateway: Wi-Fi congestion, interference or a busy AP"
        if (!isGw && r.avg > 100) issues += "high internet latency"
        if (r.jitter > 10) issues += "high jitter: voice/video will stutter"
        val col = when { r.loss >= 5 || (isGw && r.avg > 50) -> C.BAD; issues.isNotEmpty() -> C.WARN; else -> C.GOOD }
        return col to (if (issues.isEmpty()) "healthy" else issues.joinToString("; "))
    }

    private fun runPings() {
        if (busy) { act.toast("A test is already running"); return }
        busy = true
        pingBtn.text = "Running…"
        pingOut.removeAllViews()
        pingOut.addView(act.label("⏳ Pinging (20 pings each, ~5 s per target)…", 13f, C.DIM))
        renderLink()
        val li = NetTools.linkInfo(act)
        thread(name = "ping") {
            val targets = ArrayList<Triple<String, String, Boolean>>()
            li.gateway?.let { targets += Triple(it, "Gateway", true) }
            li.dns.firstOrNull()?.let { targets += Triple(it, "DNS server", false) }
            targets += Triple("1.1.1.1", "Internet (Cloudflare)", false)
            targets += Triple("8.8.8.8", "Internet (Google)", false)
            for ((h, l, gw) in targets) {
                val r = NetTools.ping(h, l)
                act.runOnUiThread {
                    val (col, v) = verdict(r, gw)
                    val c = act.card()
                    c.addView(act.label("$l  $h", 15f, C.TEXT, true), lp())
                    c.addView(act.label(if (r.rtts.isEmpty()) "No replies" else
                        "avg ${"%.1f".format(r.avg)} ms · min ${"%.1f".format(r.min)} · max ${"%.1f".format(r.max)} · " +
                            "jitter ${"%.1f".format(r.jitter)} ms · loss ${"%.0f".format(r.loss)}% (${r.method})", 13f, C.DIM), lp())
                    c.addView(act.label(v, 13f, col, true), lp())
                    pingOut.addView(c, lp().m(0, act.dp(6), 0, 0))
                }
            }
            val names = listOf("www.google.com", "www.cloudflare.com", "nx${System.nanoTime() % 1000000}.example.com")
            val dns = names.map { it to NetTools.dnsTime(it) }
            act.runOnUiThread {
                val c = act.card()
                c.addView(act.label("DNS lookups", 15f, C.TEXT, true), lp())
                for ((n, r) in dns) c.addView(act.label("$n: ${"%.0f".format(r.first)} ms → ${r.second}", 13f,
                    if (r.first > 200) C.WARN else C.DIM), lp())
                c.addView(act.label("The random name can't be cached, so it shows the resolver's real round trip. Over ~150 ms feels sluggish.", 12f, C.DIM), lp())
                pingOut.addView(c, lp().m(0, act.dp(6), 0, 0))
                pingOut.removeViewAt(0)
                pingBtn.text = "Run ping + DNS tests"
                busy = false
            }
        }
    }

    private fun runIperf(reverse: Boolean) {
        if (busy) { act.toast("A test is already running"); return }
        val h = host.text.toString().trim()
        val p = port.text.toString().toIntOrNull() ?: 5201
        if (h.isEmpty()) { act.toast("Enter the iPerf3 server address first"); return }
        prefs.edit().putString("host", h).putString("port", "$p").apply()
        busy = true
        val dir = if (reverse) "Download" else "Upload"
        iperfLive.text = "⏳ $dir: connecting to $h:$p…"
        val ip = Iperf3(h, p, secs)
        iperf = ip
        thread(name = "iperf") {
            val msg = try {
                val r = ip.run(reverse) { t, m -> act.runOnUiThread { iperfLive.text = "$dir: ${"%.0f".format(t)} s · ${"%.1f".format(m)} Mbps" } }
                "$dir ${"%.1f".format(r.mbps)} Mbps over ${"%.0f".format(r.seconds)} s" + (r.retransmits?.let { " · $it TCP retransmits" } ?: "")
            } catch (e: Exception) { "$dir failed: ${e.message ?: e.javaClass.simpleName}" }
            act.runOnUiThread {
                val c = Scanner.connection()
                iperfLive.text = msg
                iperfOut.addView(act.label("${ts(System.currentTimeMillis(), "HH:mm:ss")}  $msg" +
                    (c?.let { " (at ${it.rssi} dBm, link ${it.linkMbps} Mbps)" } ?: ""), 13f, if (msg.contains("failed")) C.BAD else C.TEXT), 0)
                busy = false; iperf = null
            }
        }
    }
}
