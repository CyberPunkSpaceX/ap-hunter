package dev.wirelesstools.aphunter

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Tiny JSON-file persistence in the app's private storage. */
object Store {
    private var dir: File? = null
    fun init(ctx: Context) {
        if (dir != null) return
        dir = ctx.filesDir
        SavedAps.load(); AllowList.load(); Snapshots.load()
    }

    fun read(name: String): JSONObject? = try {
        val f = File(dir, name)
        if (f.exists()) JSONObject(f.readText()) else null
    } catch (e: Exception) { null }

    fun write(name: String, o: JSONObject) {
        val d = dir ?: return
        val tmp = File(d, "$name.tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(File(d, name))
    }
}

fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
fun JSONArray.strings(): List<String> = (0 until length()).map { getString(it) }

// ---------------------------------------------------------------- saved APs
class SavedAp(
    val bssid: String, var ssid: String, var vendor: String?, var location: String, var note: String,
    val savedAt: Long, var lastRssi: Int = -127, var lastSeenAt: Long = 0L
)

object SavedAps {
    val map = LinkedHashMap<String, SavedAp>()

    fun load() {
        map.clear()
        val o = Store.read("saved.json") ?: return
        for (j in o.optJSONArray("aps")?.objects() ?: emptyList()) {
            val s = SavedAp(j.getString("bssid"), j.optString("ssid"), j.optString("vendor").ifEmpty { null },
                j.optString("location"), j.optString("note"), j.optLong("savedAt"), j.optInt("lastRssi", -127), j.optLong("lastSeenAt"))
            map[s.bssid] = s
        }
    }

    fun save() {
        val a = JSONArray()
        for (s in map.values) a.put(JSONObject().put("bssid", s.bssid).put("ssid", s.ssid).put("vendor", s.vendor ?: "")
            .put("location", s.location).put("note", s.note).put("savedAt", s.savedAt).put("lastRssi", s.lastRssi).put("lastSeenAt", s.lastSeenAt))
        Store.write("saved.json", JSONObject().put("aps", a))
    }

    fun upsert(ap: ApInfo, location: String, note: String) {
        val s = map[ap.bssid] ?: SavedAp(ap.bssid, ap.ssid, ap.vendor, "", "", System.currentTimeMillis())
        s.ssid = ap.ssid; s.vendor = ap.vendor; s.location = location; s.note = note
        s.lastRssi = ap.rssi; s.lastSeenAt = System.currentTimeMillis()
        map[ap.bssid] = s
        save()
    }

    fun remove(bssid: String) { map.remove(bssid); save() }

    private var lastTouchSave = 0L
    fun touch(aps: List<ApInfo>) {
        if (map.isEmpty()) return
        val now = System.currentTimeMillis()
        var changed = false
        for (ap in aps) map[ap.bssid]?.let { if (ap.ageMs < 30000) { it.lastRssi = ap.rssi; it.lastSeenAt = now; changed = true } }
        if (changed && now - lastTouchSave > 60_000) { lastTouchSave = now; save() }
    }
}

// ---------------------------------------------------------------- allow list / rogue watch
enum class Verdict { OK, UNKNOWN, IMPERSONATION }

object AllowList {
    var enabled = false
    /** entries look like "vendor:cisco", "bssid:00180a" (prefix, hex only) or "ssid:CorpWiFi" */
    val entries = ArrayList<String>()

    fun load() {
        entries.clear()
        val o = Store.read("allow.json") ?: return
        enabled = o.optBoolean("enabled")
        entries += o.optJSONArray("entries")?.strings() ?: emptyList()
    }

    fun save() {
        val a = JSONArray(); entries.forEach { a.put(it) }
        Store.write("allow.json", JSONObject().put("enabled", enabled).put("entries", a))
    }

    fun add(type: String, value: String): Boolean {
        val v = value.trim()
        if (v.isEmpty()) return false
        val e = when (type) {
            "bssid" -> "bssid:" + v.lowercase().filter { it in '0'..'9' || it in 'a'..'f' }.also { if (it.length < 6) return false }
            "vendor" -> "vendor:" + v.lowercase()
            else -> "ssid:$v"
        }
        if (e in entries) return false
        entries += e; save(); return true
    }

    fun remove(e: String) { entries.remove(e); save() }

    fun pretty(e: String): String {
        val (t, v) = e.split(":", limit = 2).let { it[0] to (it.getOrNull(1) ?: "") }
        return when (t) {
            "bssid" -> "BSSID ${v.chunked(2).joinToString(":")}${if (v.length < 12) "…" else ""}"
            "vendor" -> "Vendor contains \"$v\""
            else -> "My SSID \"$v\""
        }
    }

    private fun known(ap: ApInfo): Boolean {
        val hex = ap.bssid.replace(":", "")
        for (e in entries) {
            if (e.startsWith("bssid:") && hex.startsWith(e.substring(6))) return true
            if (e.startsWith("vendor:") && (ap.vendor?.lowercase()?.contains(e.substring(7)) == true)) return true
        }
        return false
    }

    private fun mine(ap: ApInfo) = ap.ssid.isNotEmpty() && entries.any { it.startsWith("ssid:") && it.substring(5) == ap.ssid }

    fun verdict(ap: ApInfo): Verdict? {
        if (!enabled || entries.isEmpty()) return null
        val k = known(ap)
        return when {
            !k && mine(ap) -> Verdict.IMPERSONATION
            !k && entries.any { !it.startsWith("ssid:") } -> Verdict.UNKNOWN
            else -> Verdict.OK
        }
    }
}

// ---------------------------------------------------------------- survey snapshots
class Snapshot(val id: Long, val label: String, val aps: List<ApInfo>)

object Snapshots {
    val list = ArrayList<Snapshot>()

    fun apToJson(a: ApInfo): JSONObject = JSONObject()
        .put("s", a.ssid).put("b", a.bssid).put("r", a.rssi).put("f", a.freq).put("w", a.widthMhz).put("cf", a.centerFreq)
        .put("sec", a.security).put("std", a.standard).put("v", a.vendor ?: "").put("vi", a.vendorInferred)
        .put("n", a.apName ?: "").put("air", a.beaconAirtimeUs).put("rate", a.beaconRateMbps ?: -1.0)
        .put("ie", a.ieAvailable).apply {
            a.bssLoad?.let { put("ls", it.stations).put("lu", it.utilizationPct).put("la", it.admissionCapacity) }
        }

    fun apFromJson(j: JSONObject): ApInfo {
        val f = j.getInt("f")
        val rate = j.optDouble("rate", -1.0)
        return ApInfo(
            ssid = j.optString("s"), bssid = j.getString("b"), rssi = j.getInt("r"), freq = f, channel = WifiParser.channelOf(f),
            band = WifiParser.bandOf(f), widthMhz = j.optInt("w", 20), centerFreq = j.optInt("cf", f), security = j.optString("sec"),
            standard = j.optString("std"), vendor = j.optString("v").ifEmpty { null }, vendorInferred = j.optBoolean("vi"),
            bssLoad = if (j.has("lu")) BssLoad(j.optInt("ls"), j.optInt("lu"), j.optInt("la")) else null,
            apName = j.optString("n").ifEmpty { null }, beaconAirtimeUs = j.optDouble("air", 0.0),
            beaconRateMbps = if (rate > 0) rate else null, beaconRateKnown = rate > 0, ageMs = 0, timestampUs = 0,
            ieAvailable = j.optBoolean("ie")
        )
    }

    fun load() {
        list.clear()
        val o = Store.read("snapshots.json") ?: return
        for (j in o.optJSONArray("snaps")?.objects() ?: emptyList()) {
            list += Snapshot(j.getLong("id"), j.optString("label"), j.getJSONArray("aps").objects().map { apFromJson(it) })
        }
    }

    fun save() {
        val a = JSONArray()
        for (s in list) {
            val aps = JSONArray(); s.aps.forEach { aps.put(apToJson(it)) }
            a.put(JSONObject().put("id", s.id).put("label", s.label).put("aps", aps))
        }
        Store.write("snapshots.json", JSONObject().put("snaps", a))
    }

    fun add(label: String, aps: List<ApInfo>) {
        list.add(0, Snapshot(System.currentTimeMillis(), label, aps.filter { it.ageMs < 60_000 || it.timestampUs == 0L }))
        while (list.size > 30) list.removeAt(list.size - 1)
        save()
    }

    fun remove(s: Snapshot) { list.remove(s); save() }
}
