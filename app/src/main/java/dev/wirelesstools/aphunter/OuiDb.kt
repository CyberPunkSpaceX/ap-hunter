package dev.wirelesstools.aphunter

import android.content.Context
import java.util.zip.GZIPInputStream

/**
 * Offline IEEE MA-L (OUI) registry, bundled as assets/oui.tsv.gz ("aabbcc\tVendor").
 * Source: IEEE registry via the oui-data package. No network needed in the field.
 */
object OuiDb {
    @Volatile private var map: HashMap<Int, String>? = null
    val loaded: Boolean get() = map != null
    val size: Int get() = map?.size ?: 0

    fun load(ctx: Context) {
        if (map != null) return
        val m = HashMap<Int, String>(70000)
        GZIPInputStream(ctx.assets.open("oui.tsv.gz")).bufferedReader().useLines { lines ->
            lines.forEach { l ->
                if (l.length > 7 && l[6] == '\t') {
                    val k = l.substring(0, 6).toIntOrNull(16)
                    if (k != null) m[k] = l.substring(7)
                }
            }
        }
        map = m
    }

    class Result(val name: String, val inferred: Boolean)

    fun lookup(bssid: String): Result? {
        val m = map ?: return null
        val hex = bssid.filter { it.isLetterOrDigit() }
        if (hex.length < 6) return null
        val oui = hex.substring(0, 6).toIntOrNull(16) ?: return null
        m[oui]?.let { return Result(it, false) }
        // Locally-administered BSSID (2nd bit of 1st octet set): vendors often derive extra
        // BSSIDs by flipping that bit on their real MAC. Try clearing it.
        if ((oui shr 16) and 0x02 != 0) {
            m[oui and 0xFDFFFF]?.let { return Result(it, true) }
        }
        return null
    }

    fun isLocallyAdministered(bssid: String): Boolean {
        val first = bssid.take(2).toIntOrNull(16) ?: return false
        return first and 0x02 != 0
    }
}

class VendorGroup(val label: String, private val include: List<String>, private val exclude: List<String> = emptyList()) {
    fun matches(ap: ApInfo): Boolean {
        val v = ap.vendor ?: return include.isEmpty()
        if (include.isEmpty()) return false
        val l = v.lowercase()
        return include.any { l.contains(it) } && exclude.none { l.contains(it) }
    }
}

val VENDOR_GROUPS = listOf(
    VendorGroup("Cisco / Meraki", listOf("cisco", "meraki"), listOf("linksys", "spvtg")),
    VendorGroup("Aruba / HPE", listOf("aruba", "hewlett packard enterprise")),
    VendorGroup("Ubiquiti", listOf("ubiquiti")),
    VendorGroup("Ruckus", listOf("ruckus", "commscope")),
    VendorGroup("Juniper / Mist", listOf("juniper networks", "mist systems")),
    VendorGroup("Extreme / Aerohive", listOf("extreme networks", "aerohive")),
    VendorGroup("Fortinet", listOf("fortinet")),
    VendorGroup("Cambium", listOf("cambium")),
    VendorGroup("TP-Link", listOf("tp-link")),
    VendorGroup("Netgear", listOf("netgear")),
    VendorGroup("Huawei", listOf("huawei")),
    VendorGroup("Unknown / random", emptyList())
)
