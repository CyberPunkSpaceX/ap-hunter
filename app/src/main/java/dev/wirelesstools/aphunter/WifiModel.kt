package dev.wirelesstools.aphunter

import android.net.wifi.ScanResult
import android.os.Build
import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min

enum class Band(val label: String) { B24("2.4 GHz"), B5("5 GHz"), B6("6 GHz"), OTHER("other") }

/** BSS Load element (IE 11): what the AP itself says about how busy its channel is. */
class BssLoad(val stations: Int, val utilizationPct: Int, val admissionCapacity: Int)

class ApInfo(
    val ssid: String,
    val bssid: String,
    val rssi: Int,
    val freq: Int,
    val channel: Int,
    val band: Band,
    val widthMhz: Int,
    val centerFreq: Int,
    val security: String,
    val standard: String,
    var vendor: String?,
    var vendorInferred: Boolean,
    val bssLoad: BssLoad?,
    val apName: String?,
    /** On-air time of one beacon from this BSSID, microseconds. */
    val beaconAirtimeUs: Double,
    val beaconRateMbps: Double?,
    val beaconRateKnown: Boolean,
    val ageMs: Long,
    val timestampUs: Long,
    val ieAvailable: Boolean
) {
    val displaySsid: String get() = if (ssid.isEmpty()) "<hidden>" else ssid
    val octets: IntArray = parseOctets(bssid)

    /**
     * Heuristic key for "same physical radio": most enterprise APs (Cisco, Meraki, Aruba...)
     * hand out a block of 16 consecutive BSSIDs per radio, one per SSID. The first octet is
     * ignored because vendors also flip the locally-administered bit for extra BSSIDs.
     */
    val radioKey: String
        get() = "%02x%02x%02x%x".format(octets[2], octets[3], octets[4], octets[5] shr 4)

    val spanLow: Int get() = centerFreq - spanHalf()
    val spanHigh: Int get() = centerFreq + spanHalf()
    private fun spanHalf(): Int = if (band == Band.B24 && widthMhz == 20) 11 else widthMhz / 2

    /** Percent of air taken by this BSSID's beacons at the default 102.4 ms interval. */
    val beaconAirtimePct: Double get() = beaconAirtimeUs / 1024.0

    val vendorLabel: String
        get() = when {
            vendor == null -> if (OuiDb.isLocallyAdministered(bssid)) "Random/locally-administered MAC" else "Unknown vendor"
            vendorInferred -> "$vendor (inferred)"
            else -> vendor!!
        }

    val bandChannel: String get() = "ch $channel · ${band.label} · ${widthMhz} MHz"

    companion object {
        fun parseOctets(b: String): IntArray {
            val p = b.split(":")
            if (p.size != 6) return IntArray(6)
            return IntArray(6) { p[it].toIntOrNull(16) ?: 0 }
        }
    }
}

class ConnInfo(val ssid: String, val bssid: String?, val rssi: Int, val linkMbps: Int, val freq: Int)

object WifiParser {
    private val VALID_RATES = setOf(2, 4, 11, 22, 12, 18, 24, 36, 48, 72, 96, 108) // units of 500 kbps
    private val DSSS_RATES = setOf(1.0, 2.0, 5.5, 11.0)

    fun channelOf(f: Int): Int = when {
        f == 2484 -> 14
        f in 2412..2472 -> (f - 2407) / 5
        f == 5935 -> 2
        f in 5950..7125 -> (f - 5950) / 5
        f in 4910..5895 -> (f - 5000) / 5
        else -> -1
    }

    fun bandOf(f: Int): Band = when (f) {
        in 2400..2500 -> Band.B24
        in 4900..5900 -> Band.B5
        in 5925..7125 -> Band.B6
        else -> Band.OTHER
    }

    fun widthOf(cw: Int): Int = when (cw) {
        1 -> 40
        2 -> 80
        3, 4 -> 160
        5 -> 320
        else -> 20
    }

    fun security(cap: String): String {
        val c = cap.uppercase()
        val parts = ArrayList<String>()
        val ent = c.contains("EAP") || c.contains("802.1X")
        if (c.contains("SUITE_B") || c.contains("SUITE-B")) parts += "WPA3-Enterprise 192"
        else if (ent) parts += if (c.contains("RSN") || c.contains("WPA2")) "WPA2/3-Enterprise" else "WPA-Enterprise"
        if (c.contains("SAE")) parts += if (c.contains("PSK")) "WPA2/WPA3-Personal" else "WPA3-Personal"
        else if (c.contains("PSK")) parts += if (c.contains("WPA2") || c.contains("RSN")) "WPA2-Personal" else "WPA-Personal"
        if (c.contains("OWE")) parts += "OWE"
        if (parts.isEmpty()) parts += if (c.contains("WEP")) "WEP" else "Open"
        if (c.contains("TKIP")) parts += "TKIP"
        return parts.joinToString(" + ")
    }

    private fun standard(sr: ScanResult): String {
        if (Build.VERSION.SDK_INT < 30) return ""
        return when (sr.wifiStandard) {
            1 -> "Legacy a/b/g"
            4 -> "Wi-Fi 4"
            5 -> "Wi-Fi 5"
            6 -> "Wi-Fi 6/6E"
            7 -> "802.11ad"
            8 -> "Wi-Fi 7"
            else -> ""
        }
    }

    private class Ies {
        var available = false
        var bssLoad: BssLoad? = null
        var apName: String? = null
        var totalLen = 0
        var minBasicRate: Double? = null
    }

    private fun printableRun(b: ByteArray, from: Int, maxLen: Int): String {
        val sb = StringBuilder()
        var i = from
        while (i < b.size && i < from + maxLen) {
            val v = b[i].toInt() and 0xff
            if (v == 0) break
            if (v in 0x20..0x7e) sb.append(v.toChar()) else break
            i++
        }
        return sb.toString().trim()
    }

    private fun parseIes(sr: ScanResult): Ies {
        val d = Ies()
        if (Build.VERSION.SDK_INT < 30) return d
        val list = try { sr.informationElements } catch (t: Throwable) { return d }
        d.available = list.isNotEmpty()
        var minBasic = Double.MAX_VALUE
        for (ie in list) {
            val buf = ie.bytes.duplicate()
            val b = ByteArray(buf.remaining())
            buf.get(b)
            d.totalLen += 2 + b.size
            when (ie.id) {
                11 -> if (b.size >= 5) {
                    val st = (b[0].toInt() and 0xff) or ((b[1].toInt() and 0xff) shl 8)
                    val u = b[2].toInt() and 0xff
                    val ac = (b[3].toInt() and 0xff) or ((b[4].toInt() and 0xff) shl 8)
                    d.bssLoad = BssLoad(st, Math.round(u * 100f / 255f), ac)
                }
                1, 50 -> for (x in b) {
                    val v = x.toInt() and 0xff
                    if (v and 0x80 != 0 && (v and 0x7f) in VALID_RATES) minBasic = min(minBasic, (v and 0x7f) * 0.5)
                }
                // Cisco CCX "Aironet" element: AP name lives at offset 10, 16 bytes.
                133 -> if (b.size >= 26) {
                    val n = printableRun(b, 10, 16)
                    if (n.isNotEmpty()) d.apName = n
                }
                // Aruba vendor IE (OUI 00:0b:86) sometimes carries the AP name. Best effort.
                221 -> if (d.apName == null && b.size > 7 &&
                    (b[0].toInt() and 0xff) == 0x00 && (b[1].toInt() and 0xff) == 0x0b && (b[2].toInt() and 0xff) == 0x86
                ) {
                    var best = ""
                    for (start in 4 until b.size) {
                        val run = printableRun(b, start, 32)
                        if (run.length > best.length) best = run
                    }
                    if (best.length >= 4 && best.any { it.isLetter() }) d.apName = "$best (Aruba IE?)"
                }
            }
        }
        if (minBasic != Double.MAX_VALUE) d.minBasicRate = minBasic
        return d
    }

    fun beaconAirtimeUs(band: Band, frameBytes: Int, rate: Double): Double =
        if (band == Band.B24 && rate in DSSS_RATES) {
            192.0 + frameBytes * 8 / rate // DSSS long preamble
        } else {
            val bits = 16 + 8 * frameBytes + 6
            20.0 + ceil(bits / (4.0 * rate)) * 4.0 // OFDM: 20 us preamble + 4 us symbols
        }

    @Suppress("DEPRECATION")
    fun parse(results: List<ScanResult>): List<ApInfo> {
        val nowUs = SystemClock.elapsedRealtime() * 1000
        val out = ArrayList<ApInfo>(results.size)
        for (sr in results) {
            val bssid = (sr.BSSID ?: continue).lowercase()
            var ssid = sr.SSID ?: ""
            if (ssid.length >= 2 && ssid.startsWith("\"") && ssid.endsWith("\"")) ssid = ssid.substring(1, ssid.length - 1)
            if (ssid == "<unknown ssid>") ssid = ""
            val f = sr.frequency
            val band = bandOf(f)
            val width = widthOf(sr.channelWidth)
            val center = if (width > 20 && sr.centerFreq0 > 0) sr.centerFreq0 else f
            val ies = parseIes(sr)
            val frameLen = if (ies.available) 24 + 12 + ies.totalLen + 4 else 300
            val rateKnown = ies.minBasicRate != null
            val rate = ies.minBasicRate ?: if (band == Band.B24) 1.0 else 6.0
            val v = OuiDb.lookup(bssid)
            out += ApInfo(
                ssid = ssid, bssid = bssid, rssi = sr.level, freq = f, channel = channelOf(f), band = band,
                widthMhz = width, centerFreq = center, security = security(sr.capabilities ?: ""),
                standard = standard(sr), vendor = v?.name, vendorInferred = v?.inferred ?: false,
                bssLoad = ies.bssLoad, apName = ies.apName,
                beaconAirtimeUs = beaconAirtimeUs(band, frameLen, rate), beaconRateMbps = ies.minBasicRate,
                beaconRateKnown = rateKnown,
                ageMs = ((nowUs - sr.timestamp) / 1000).coerceAtLeast(0), timestampUs = sr.timestamp,
                ieAvailable = ies.available
            )
        }
        // Unknown/random BSSIDs that sit right next to a known BSSID on the same channel are
        // almost always extra SSIDs on the same radio: borrow the vendor.
        val known = out.filter { it.vendor != null && !it.vendorInferred }
        for (ap in out) if (ap.vendor == null) {
            val sib = known.firstOrNull {
                it.channel == ap.channel && it.octets[3] == ap.octets[3] && it.octets[4] == ap.octets[4] &&
                    abs(it.octets[5] - ap.octets[5]) < 16
            }
            if (sib != null) { ap.vendor = sib.vendor; ap.vendorInferred = true }
        }
        return out
    }
}
