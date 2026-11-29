package dev.wirelesstools.aphunter

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Passive scanner. Android only lets apps *request* scans (foreground apps: 4 per 2 minutes
 * unless "Wi-Fi scan throttling" is disabled in Developer options); results also arrive
 * whenever the OS or another app scans. We never transmit anything beyond what the OS
 * scan itself does.
 */
object Scanner {
    private lateinit var app: Context
    private lateinit var wm: WifiManager
    private val main = Handler(Looper.getMainLooper())
    private var inited = false

    val listeners = ArrayList<(List<ApInfo>) -> Unit>()
    var results: List<ApInfo> = emptyList(); private set
    var groups: List<PhysAp> = emptyList(); private set
    var groupOf: Map<String, PhysAp> = emptyMap(); private set
    var lastResultsAt = 0L; private set
    var lastRequestAt = 0L; private set
    var lastRequestOk: Boolean? = null; private set
    var okCount = 0; private set
    var throttledCount = 0; private set
    var intervalMs = 0L; private set
    var resultsCount = 0; private set
    /** true between a successful scan request and the results broadcast */
    var scanning = false; private set
    private val okTimes = ArrayList<Long>()
    private var lastThrottledAt = 0L

    /** Proven (5+ accepted scans inside 2 min) that Developer-options throttling is off. Remembered. */
    var throttleOff = false; private set
    private fun prefs() = app.getSharedPreferences("scanner", Context.MODE_PRIVATE)

    /** Background polling for list/graph screens: slow enough to leave scan budget for Find. */
    fun relaxedInterval(): Long = if (throttleOff) 5_000L else 40_000L

    enum class Req { STARTED, THROTTLED, FAILED }

    private fun now() = SystemClock.elapsedRealtime()

    /** We've seen Android refuse a scan recently, so the 4-per-2-min limit is live on this phone. */
    val throttlingActive: Boolean get() = lastThrottledAt > 0 && now() - lastThrottledAt < 10 * 60_000L

    /** Best estimate of when Android will accept our next scan request (0 = now). */
    fun nextAllowedInMs(): Long {
        if (!throttlingActive) return 0
        val t = now()
        okTimes.removeAll { t - it > 120_000L }
        if (okTimes.size < 4) return 0
        return (okTimes[0] + 120_000L - t).coerceAtLeast(0)
    }

    /** With throttling on, polling faster than every 30 s just wastes the 4-scan budget. */
    fun effectiveInterval(): Long = if (throttlingActive) maxOf(intervalMs, 30_000L) else intervalMs

    private val tick = object : Runnable {
        override fun run() {
            if (intervalMs <= 0) return
            val wait = nextAllowedInMs()
            if (wait > 0) { main.postDelayed(this, wait + 300); return }
            requestScan()
            main.postDelayed(this, effectiveInterval())
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { scanning = false; refreshFromCache() }
    }

    fun init(ctx: Context) {
        if (inited) return
        app = ctx.applicationContext
        wm = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val f = IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, f, Context.RECEIVER_EXPORTED)
        else app.registerReceiver(receiver, f)
        inited = true
        throttleOff = prefs().getBoolean("throttleOff", false)
    }

    /** Set the polling interval. With [scanNow] the first request goes out immediately. */
    fun setInterval(ms: Long, scanNow: Boolean = false) {
        main.removeCallbacks(tick)
        intervalMs = ms
        if (ms <= 0) return
        val since = now() - lastRequestAt
        val delay = if (scanNow) 0L else (effectiveInterval() - since).coerceIn(0, effectiveInterval())
        main.postDelayed(tick, delay)
    }

    fun requestScan(): Boolean = scanNow() == Req.STARTED

    @Suppress("DEPRECATION")
    fun scanNow(): Req {
        if (!inited) return Req.FAILED
        lastRequestAt = now()
        val ok = try { wm.startScan() } catch (e: SecurityException) { lastRequestOk = false; return Req.FAILED }
        lastRequestOk = ok
        if (ok) {
            okCount++; scanning = true
            okTimes += lastRequestAt
            okTimes.removeAll { lastRequestAt - it > 120_000L }
            if (okTimes.size >= 5 && !throttleOff) { throttleOff = true; lastThrottledAt = 0; prefs().edit().putBoolean("throttleOff", true).apply() }
            // if results never arrive, don't show "scanning" forever
            main.postDelayed({ scanning = false }, 10_000L)
            return Req.STARTED
        }
        throttledCount++
        lastThrottledAt = lastRequestAt
        if (throttleOff) { throttleOff = false; prefs().edit().putBoolean("throttleOff", false).apply() }
        return Req.THROTTLED
    }

    fun refreshFromCache() {
        if (!inited) return
        val raw = try { wm.scanResults } catch (e: SecurityException) { null } ?: return
        results = WifiParser.parse(raw)
        groups = ApGroups.build(results)
        groupOf = HashMap<String, PhysAp>().also { m -> for (g in groups) for (a in g.members) m[a.bssid] = g }
        SavedAps.touch(results)
        resultsCount++
        lastResultsAt = SystemClock.elapsedRealtime()
        for (l in listeners.toList()) l(results)
    }

    val wifiEnabled: Boolean get() = inited && wm.isWifiEnabled
    @Suppress("DEPRECATION")
    val scanAlwaysAvailable: Boolean get() = inited && wm.isScanAlwaysAvailable

    @Suppress("DEPRECATION")
    fun connection(): ConnInfo? {
        if (!inited) return null
        val i = try { wm.connectionInfo } catch (e: SecurityException) { null } ?: return null
        if (i.networkId == -1 && (i.bssid == null || i.bssid == "02:00:00:00:00:00")) return null
        var ssid = i.ssid ?: ""
        if (ssid.startsWith("\"") && ssid.endsWith("\"") && ssid.length >= 2) ssid = ssid.substring(1, ssid.length - 1)
        return ConnInfo(ssid, i.bssid?.lowercase(), i.rssi, i.linkSpeed, i.frequency)
    }

    fun statusLine(): String {
        val now = SystemClock.elapsedRealtime()
        val age = if (lastResultsAt == 0L) "no results yet" else "update #$resultsCount, ${(now - lastResultsAt) / 1000}s ago"
        val wait = nextAllowedInMs()
        val thr = when {
            scanning -> " · scanning…"
            wait > 0 -> " · ⚠ Android throttling: next scan in ~${(wait + 999) / 1000}s"
            throttlingActive -> " · ⚠ throttled mode (1 scan / 30 s)"
            else -> ""
        }
        return "$age$thr"
    }
}
