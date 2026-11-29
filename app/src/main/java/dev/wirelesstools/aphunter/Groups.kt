package dev.wirelesstools.aphunter

import kotlin.math.abs

/** One physical access point: all radios (2.4/5/6 GHz) and all SSIDs it broadcasts. */
class PhysAp(val members: List<ApInfo>) {
    val strongest: ApInfo = members.maxByOrNull { it.rssi }!!
    val key: String = members.minOf { it.bssid }
    val bands: List<Band> = members.map { it.band }.distinct().sortedBy { it.ordinal }
    val ssids: List<String> = members.map { it.displaySsid }.distinct()
    val radios: Int = members.map { "${it.band}-${it.channel}" }.distinct().size
    val name: String? = members.firstNotNullOfOrNull { it.apName }
    val summary: String
        get() = "Physical AP: $radios radio${if (radios > 1) "s" else ""} (${bands.joinToString("/") { it.label.removeSuffix(" GHz") }} GHz) · " +
            "${members.size} BSSIDs · ${ssids.size} SSID${if (ssids.size > 1) "s" else ""}"
}

/**
 * Groups BSSIDs into physical APs. Enterprise vendors derive every BSSID of an AP (all radios, all
 * SSIDs) from one base MAC block, so the BSSIDs share octets 3-5 except the low bits of the last one.
 * Octets 1-2 are ignored because locally-administered variants flip bits there. A matching AP name
 * (Cisco Aironet IE) also links radios. Heuristic, but right for Cisco, Meraki, Aruba, Mist, Ruckus.
 */
object ApGroups {
    private fun sameAp(a: ApInfo, b: ApInfo): Boolean {
        if (a.apName != null && a.apName == b.apName) return true
        if (a.vendor != null && b.vendor != null && a.vendor != b.vendor) return false
        return a.octets[2] == b.octets[2] && a.octets[3] == b.octets[3] && a.octets[4] == b.octets[4] &&
            abs(a.octets[5] - b.octets[5]) <= 0x3f
    }

    fun build(aps: List<ApInfo>): List<PhysAp> {
        val parent = IntArray(aps.size) { it }
        fun find(x: Int): Int { var i = x; while (parent[i] != i) { parent[i] = parent[parent[i]]; i = parent[i] }; return i }
        for (i in aps.indices) for (j in i + 1 until aps.size) {
            if (sameAp(aps[i], aps[j])) { val a = find(i); val b = find(j); if (a != b) parent[a] = b }
        }
        val groups = LinkedHashMap<Int, ArrayList<ApInfo>>()
        for (i in aps.indices) groups.getOrPut(find(i)) { ArrayList() } += aps[i]
        return groups.values.map { PhysAp(it) }
    }
}
