package dev.wirelesstools.aphunter

import kotlin.math.roundToInt

enum class Sev(val color: Int, val label: String, val rank: Int) {
    CRIT(C.BAD, "CRITICAL", 0), WARN(C.WARN, "WARNING", 1), INFO(C.INFO, "INFO", 2), OK(C.GOOD, "OK", 3)
}

class Finding(val sev: Sev, val title: String, val detail: String)

class ChannelStat(val band: Band, val channel: Int) {
    val aps = ArrayList<ApInfo>()
    /** physical radios on this channel, keyed by [ApInfo.radioKey] */
    val radios = LinkedHashMap<String, ArrayList<ApInfo>>()
    val ssids: Set<String> get() = aps.map { it.displaySsid }.toSet()
    /** radios loud enough to make us defer (co-channel contention) */
    val audibleRadios: List<List<ApInfo>> get() = radios.values.filter { r -> r.maxOf { it.rssi } >= Analyzer.CCI_RSSI }
    /** % airtime eaten by beacons we can hear, assuming 102.4 ms beacon interval */
    val beaconAirtimePct: Double get() = aps.filter { it.rssi >= Analyzer.AUDIBLE_RSSI }.sumOf { it.beaconAirtimePct }
    val maxUtil: BssLoadSample? get() = aps.filter { it.bssLoad != null }.maxByOrNull { it.bssLoad!!.utilizationPct }
        ?.let { BssLoadSample(it, it.bssLoad!!) }
    val strongest: Int get() = aps.maxOfOrNull { it.rssi } ?: -127
}

class BssLoadSample(val ap: ApInfo, val load: BssLoad)

object Analyzer {
    /** Beacons above roughly this level are decoded by everyone on the channel and cost airtime. */
    const val AUDIBLE_RSSI = -85
    /** Neighbours above this level are close enough to force channel sharing (CCI). */
    const val CCI_RSSI = -80

    fun channelStats(aps: List<ApInfo>): List<ChannelStat> {
        val m = LinkedHashMap<String, ChannelStat>()
        for (ap in aps) {
            if (ap.channel < 0) continue
            val s = m.getOrPut("${ap.band}-${ap.channel}") { ChannelStat(ap.band, ap.channel) }
            s.aps += ap
            s.radios.getOrPut(ap.radioKey) { ArrayList() } += ap
        }
        return m.values.sortedWith(cmp({ it.band.ordinal }, { it.channel }))
    }

    private fun radioName(r: List<ApInfo>): String {
        val top = r.maxByOrNull { it.rssi }!!
        val name = r.firstNotNullOfOrNull { it.apName }
        val v = top.vendor ?: "unknown vendor"
        return (if (name != null) "AP \"$name\" " else "") + "$v radio ${top.bssid.substring(0, 14)}x (${top.rssi} dBm)"
    }

    fun analyze(aps: List<ApInfo>, conn: ConnInfo?): List<Finding> {
        val f = ArrayList<Finding>()
        val stats = channelStats(aps)

        // 1. Too many SSIDs per radio
        for (s in stats) for ((_, r) in s.radios) {
            val n = r.size
            if (n > 4) {
                val air = r.sumOf { it.beaconAirtimePct }
                val ssids = r.joinToString(", ") { it.displaySsid }
                f += Finding(
                    if (n > 6) Sev.CRIT else Sev.WARN,
                    "$n SSIDs on one radio (ch ${s.channel}, ${s.band.label})",
                    "${radioName(r)} broadcasts: $ssids.\nIts beacons alone burn ≈${"%.1f".format(air)}% of airtime " +
                        "on every AP that can hear it. Rule of thumb: keep it to 3–4 SSIDs per radio; " +
                        "merge SSIDs using 802.1X/RADIUS VLAN assignment or iPSK/MPSK instead."
                )
            }
        }

        // 2. Beacon airtime per channel
        for (s in stats) {
            val pct = s.beaconAirtimePct
            if (pct >= 10) {
                val heard = s.aps.count { it.rssi >= AUDIBLE_RSSI }
                f += Finding(
                    if (pct >= 20) Sev.CRIT else Sev.WARN,
                    "Beacons eat ≈${pct.roundToInt()}% of ch ${s.channel} (${s.band.label})",
                    "$heard BSSIDs audible above $AUDIBLE_RSSI dBm on this channel. That airtime is gone before " +
                        "a single data frame is sent. Fewer SSIDs, higher minimum data rates, or fewer/better " +
                        "placed APs on this channel will help." +
                        if (s.aps.any { !it.beaconRateKnown }) "\n(Some APs didn't expose their rates; assumed " +
                            (if (s.band == Band.B24) "1" else "6") + " Mbps beacons.)" else ""
                )
            }
        }

        // 3. Legacy 1/2 Mbps basic rates on 2.4 GHz
        val slow = aps.filter { it.band == Band.B24 && it.beaconRateMbps != null && it.beaconRateMbps <= 2.0 && it.rssi >= AUDIBLE_RSSI }
        if (slow.isNotEmpty()) {
            val names = slow.map { it.displaySsid }.toSet().take(8).joinToString(", ")
            f += Finding(
                Sev.WARN, "${slow.size} BSSIDs beacon at 802.11b speed (1–2 Mbps)",
                "SSIDs: $names.\nA 1 Mbps beacon takes ~10× the airtime of a 12 Mbps one. Disable 802.11b rates " +
                    "(set mandatory/basic rate to 12 Mbps, or at least 6) unless you truly still have 802.11b gear."
            )
        }

        // 4. Channel utilization from BSS Load
        val reported = stats.filter { it.maxUtil != null }
        for (s in reported) {
            val m = s.maxUtil!!
            val u = m.load.utilizationPct
            if (u >= 50) f += Finding(
                if (u >= 75) Sev.CRIT else Sev.WARN,
                "Ch ${s.channel} (${s.band.label}) is $u% busy",
                "Reported by ${m.ap.displaySsid} / ${m.ap.bssid} (${m.ap.vendor ?: "unknown"}) via the BSS Load " +
                    "element, with ${m.load.stations} associated clients. Above ~50% users start to feel it; above 75% " +
                    "it's a parking lot. Note: this is the AP's own measurement, which includes non-Wi-Fi energy it detects."
            )
        }
        if (aps.isNotEmpty() && reported.isEmpty()) {
            f += Finding(
                Sev.INFO, "No AP advertises channel utilization",
                if (aps.none { it.ieAvailable }) "This phone's Android version doesn't expose raw beacon elements " +
                    "(needs Android 11+), so BSS Load can't be read."
                else "None of the visible APs include the BSS Load (QBSS) element. Enable it on the WLAN " +
                    "(Cisco: 'QBSS Load' / 802.11e, Aruba: 'QBSS Load', Meraki: on by default for most MR) to see real utilization here."
            )
        }

        // 5. Co-channel interference
        for (s in stats) {
            val loud = s.audibleRadios
            val warnAt = if (s.band == Band.B24) 3 else 4
            if (loud.size >= warnAt) {
                f += Finding(
                    if (loud.size >= warnAt + 2) Sev.CRIT else Sev.WARN,
                    "${loud.size} radios share ch ${s.channel} (${s.band.label})",
                    "Co-channel contention: all of these take turns on the same air (each louder than $CCI_RSSI dBm):\n" +
                        loud.sortedByDescending { r -> r.maxOf { it.rssi } }.take(8).joinToString("\n") { "• " + radioName(it) } +
                        "\nReduce transmit power, re-plan channels, or (on 2.4 GHz) turn off some 2.4 radios entirely."
                )
            }
        }

        // 6. Adjacent / partially overlapping channels
        val radiosAll = stats.flatMap { s -> s.radios.values.map { r -> r.maxByOrNull { it.rssi }!! } }.filter { it.rssi >= CCI_RSSI }
        val overlapPairs = HashMap<String, MutableSet<Int>>()
        for (i in radiosAll.indices) for (j in radiosAll.indices) {
            if (i == j) continue
            val a = radiosAll[i]; val b = radiosAll[j]
            if (a.band != b.band || a.channel == b.channel) continue
            if (a.spanLow < b.spanHigh && b.spanLow < a.spanHigh) {
                overlapPairs.getOrPut("${a.band}-${a.channel}") { HashSet() } += b.channel
            }
        }
        for (s in stats) {
            val others = overlapPairs["${s.band}-${s.channel}"] ?: continue
            if (s.band == Band.B24) {
                val bad = s.channel !in setOf(1, 6, 11)
                f += Finding(
                    if (bad) Sev.WARN else Sev.INFO,
                    "Ch ${s.channel} (2.4 GHz) overlaps ch ${others.sorted().joinToString(", ")}",
                    if (bad) "Channel ${s.channel} isn't one of 1/6/11, so it partially overlaps its neighbours. Partial overlap is " +
                        "worse than sharing: radios can't decode each other, so they don't politely take turns – they just " +
                        "corrupt each other's frames. Move it to 1, 6 or 11."
                    else "Someone near you is on a non-1/6/11 channel (or using 40 MHz) and bleeding into ch ${s.channel}."
                )
            } else {
                f += Finding(
                    Sev.INFO, "Ch ${s.channel} (${s.band.label}) partially overlaps ch ${others.sorted().joinToString(", ")}",
                    "Wide (40/80/160 MHz) channels are overlapping narrower or offset ones. In dense deployments use " +
                        "20 or 40 MHz on 5 GHz so channels can be reused cleanly."
                )
            }
        }

        // 7. 40 MHz on 2.4 GHz
        val wide24 = aps.filter { it.band == Band.B24 && it.widthMhz >= 40 && it.rssi >= AUDIBLE_RSSI }
        if (wide24.isNotEmpty()) f += Finding(
            Sev.WARN, "${wide24.size} BSSIDs use 40 MHz on 2.4 GHz",
            "SSIDs: ${wide24.map { it.displaySsid }.toSet().take(8).joinToString(", ")}.\n2.4 GHz only has room for three " +
                "non-overlapping 20 MHz channels; a 40 MHz channel stomps on two of them. Use 20 MHz."
        )

        // 8. Security
        val wep = aps.filter { it.security.contains("WEP") }
        if (wep.isNotEmpty()) f += Finding(Sev.CRIT, "${wep.size} BSSIDs still use WEP",
            "SSIDs: ${wep.map { it.displaySsid }.toSet().joinToString(", ")}. WEP is cracked in minutes. Also forces legacy rates.")
        val tkip = aps.filter { it.security.contains("TKIP") }
        if (tkip.isNotEmpty()) f += Finding(Sev.WARN, "${tkip.size} BSSIDs allow TKIP",
            "SSIDs: ${tkip.map { it.displaySsid }.toSet().take(8).joinToString(", ")}. TKIP caps clients at 54 Mbps (no 802.11n+) and is deprecated. Use AES/CCMP only.")
        val open = aps.filter { it.security == "Open" }
        if (open.isNotEmpty()) f += Finding(Sev.INFO, "${open.size} open (unencrypted) BSSIDs",
            "SSIDs: ${open.map { it.displaySsid }.toSet().take(8).joinToString(", ")}. Guest networks? Consider OWE (Enhanced Open) for encryption without a password.")

        // 8b. Rogue watch
        if (AllowList.enabled) {
            val imp = aps.filter { AllowList.verdict(it) == Verdict.IMPERSONATION }
            if (imp.isNotEmpty()) f += Finding(Sev.CRIT, "${imp.size} untrusted BSSIDs broadcast YOUR SSID",
                "Possible evil twin / rogue AP:\n" + imp.sortedByDescending { it.rssi }.take(10).joinToString("\n") {
                    "• ${it.displaySsid} ${it.bssid} (${it.vendor ?: "unknown vendor"}, ${it.rssi} dBm, ch ${it.channel})"
                } + "\nIf it's legit, long-press it in Scan → Trust. Otherwise go hunt it (tap it in Scan).")
            val unk = aps.filter { AllowList.verdict(it) == Verdict.UNKNOWN }
            if (unk.isNotEmpty()) f += Finding(Sev.WARN, "${unk.size} BSSIDs not on your allow list",
                unk.sortedByDescending { it.rssi }.take(10).joinToString("\n") {
                    "• ${it.displaySsid} ${it.bssid} (${it.vendor ?: "unknown vendor"}, ${it.rssi} dBm)"
                } + (if (unk.size > 10) "\n…and ${unk.size - 10} more." else "") +
                    "\nNeighbours' networks show up here too; the strong ones inside your building are the interesting ones.")
        }

        // 9. Lots of SSIDs overall
        val strongSsids = aps.filter { it.rssi >= -75 }.map { it.displaySsid }.toSet()
        if (strongSsids.size > 12) f += Finding(Sev.INFO, "${strongSsids.size} different SSIDs heard above -75 dBm",
            "That's a crowded neighbourhood. If most are yours, consolidate; if they're the neighbours', prefer 5/6 GHz.")

        // 10. Connected link
        if (conn != null) {
            val ch = WifiParser.channelOf(conn.freq)
            val sev = when { conn.rssi < -80 -> Sev.CRIT; conn.rssi < -70 -> Sev.WARN; else -> Sev.OK }
            f += Finding(sev, "Connected to ${conn.ssid.ifEmpty { "?" }} at ${conn.rssi} dBm",
                "BSSID ${conn.bssid ?: "hidden"} · ch $ch · link ${conn.linkMbps} Mbps.\n" +
                    when (sev) {
                        Sev.CRIT -> "Very weak. Expect retries, slow speeds and drops. Aim for -67 dBm or better for voice/video."
                        Sev.WARN -> "Marginal. -67 dBm or better is the usual design target for voice/video."
                        else -> "Healthy signal."
                    })
        }

        if (f.none { it.sev == Sev.CRIT || it.sev == Sev.WARN } && aps.isNotEmpty())
            f += Finding(Sev.OK, "Nothing scary found", "No SSID sprawl, overloaded channels or overlap detected in what this phone can hear. Suspicious, but congratulations.")

        f += Finding(Sev.INFO, "About spectrum analysis",
            "Stock Android only gives apps decoded Wi-Fi beacons – not raw RF. So microwaves, Bluetooth, video senders, " +
                "baby monitors and jammers are invisible here. 'Utilization' comes from what APs report (BSS Load) and from " +
                "beacon-airtime estimates. For real spectrum analysis use a dedicated USB analyzer or your AP's built-in " +
                "spectrum mode (e.g. Cisco CleanAir, Aruba Spectrum Monitor, Meraki 'RF spectrum' page).")

        return f.sortedBy { it.sev.rank }
    }
}
