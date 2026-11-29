package dev.wirelesstools.aphunter

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.concurrent.thread

abstract class Screen(val act: MainActivity) {
    abstract val view: View
    open fun onShow() {}
    open fun onHide() {}
    open fun onResults(aps: List<ApInfo>) {}
    /** sub-screens of the Tools tab return it here, so Back and tab highlighting work */
    open val parent: Screen? get() = null
}

class MainActivity : Activity() {
    private lateinit var content: FrameLayout
    private lateinit var banner: TextView
    private val tabViews = ArrayList<TextView>()
    private lateinit var screens: List<Pair<String, Screen>>
    lateinit var scanScreen: ScanScreen
    lateinit var findScreen: FindScreen
    lateinit var toolsScreen: ToolsScreen
    private val alerted = HashSet<String>()
    private var current: Screen? = null
    private var resumed = false

    private val listener: (List<ApInfo>) -> Unit = { aps -> current?.onResults(aps); rogueCheck(aps) }

    private fun rogueCheck(aps: List<ApInfo>) {
        if (!AllowList.enabled) return
        val bad = aps.filter { it.ageMs < 30_000 && (AllowList.verdict(it) ?: Verdict.OK) != Verdict.OK && alerted.add(it.bssid) }
        if (bad.isEmpty()) return
        val imp = bad.filter { AllowList.verdict(it) == Verdict.IMPERSONATION }
        val first = (imp.firstOrNull() ?: bad[0])
        val what = if (imp.isNotEmpty()) "⚠ Possible evil twin of YOUR SSID" else "⚠ Unknown AP"
        toast("$what: ${first.displaySsid} (${first.bssid}, ${first.vendor ?: "unknown vendor"})" +
            if (bad.size > 1) " +${bad.size - 1} more. See Health." else "", true)
        try {
            val v = getSystemService(VIBRATOR_SERVICE) as android.os.Vibrator
            @Suppress("DEPRECATION") v.vibrate(android.os.VibrationEffect.createWaveform(longArrayOf(0, 120, 80, 120), -1))
        } catch (_: Exception) {}
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = C.BG
        window.navigationBarColor = C.CARD
        Store.init(this)
        Scanner.init(this)
        thread(name = "oui-load") {
            OuiDb.load(applicationContext)
            runOnUiThread { Scanner.refreshFromCache() }
        }

        val root = vbox().apply { setBackgroundColor(C.BG) }
        banner = label("", 13f, C.BG, true).apply {
            setBackgroundColor(C.WARN)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            visibility = View.GONE
        }
        content = FrameLayout(this)
        val tabBar = hbox().apply { setBackgroundColor(C.CARD) }
        root.addView(banner, lp())
        root.addView(content, lp(MATCH, 0, 1f))
        root.addView(tabBar, lp())

        scanScreen = ScanScreen(this)
        findScreen = FindScreen(this)
        toolsScreen = ToolsScreen(this)
        screens = listOf(
            "Scan" to scanScreen,
            "Find AP" to findScreen,
            "Channels" to ChannelScreen(this),
            "Health" to HealthScreen(this),
            "Tools" to toolsScreen
        )
        for ((name, s) in screens) {
            val t = label(name, 13f, C.DIM, true).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(14), 0, dp(14))
                setOnClickListener { show(s) }
            }
            tabViews += t
            tabBar.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        setContentView(root)
        Scanner.listeners += listener
        show(scanScreen)
        if (!hasPermissions()) requestPerms()
    }

    override fun onDestroy() {
        Scanner.listeners -= listener
        super.onDestroy()
    }

    fun show(s: Screen) {
        if (current === s) return
        if (resumed) current?.onHide()
        current = s
        content.removeAllViews()
        content.addView(s.view, FrameLayout.LayoutParams(MATCH, MATCH))
        for ((i, p) in screens.withIndex()) tabViews[i].setTextColor(if (p.second === s || p.second === s.parent) C.ACCENT else C.DIM)
        if (resumed) { s.onShow(); s.onResults(Scanner.results) }
    }

    fun openFind(bssid: String, mode: Int = -1) {
        if (mode >= 0) findScreen.setMode(mode)
        findScreen.setTarget(bssid)
        show(findScreen)
    }

    @Deprecated("still the simplest way without AndroidX")
    override fun onBackPressed() {
        val p = current?.parent
        if (p != null) show(p) else @Suppress("DEPRECATION") super.onBackPressed()
    }

    // ---- documents (Storage Access Framework: no storage permission needed) ----
    private var docCallback: ((Uri) -> Unit)? = null

    fun createDocument(name: String, mime: String, cb: (Uri) -> Unit) {
        docCallback = cb
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE, name)
        try { startActivityForResult(i, 77) } catch (e: Exception) { toast("No file picker available: ${e.message}") }
    }

    fun openDocument(mime: String, cb: (Uri) -> Unit) {
        docCallback = cb
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime)
        try { startActivityForResult(i, 78) } catch (e: Exception) { toast("No file picker available: ${e.message}") }
    }

    /** Write a file the user picks, on a background thread, with a toast at the end. */
    fun exportFile(name: String, mime: String, writer: (java.io.OutputStream) -> Unit) = createDocument(name, mime) { uri ->
        thread(name = "export") {
            val msg = try {
                contentResolver.openOutputStream(uri)!!.use { writer(it) }
                "Saved $name"
            } catch (e: Exception) { "Export failed: ${e.message}" }
            runOnUiThread { toast(msg, true) }
        }
    }

    @Deprecated("still the simplest way without AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        val cb = docCallback
        docCallback = null
        if (resultCode != RESULT_OK || uri == null || cb == null) return
        if (requestCode == 78) try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {}
        cb(uri)
    }

    fun keepScreenOn(on: Boolean) {
        if (on || WalkLogger.running) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        updateBanner()
        Scanner.refreshFromCache()
        current?.onShow()
        current?.onResults(Scanner.results)
    }

    override fun onPause() {
        resumed = false
        current?.onHide()
        Scanner.setInterval(0)
        super.onPause()
    }

    // ---- permissions & preconditions ----
    private fun neededPerms(): Array<String> {
        val p = arrayListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) p += Manifest.permission.NEARBY_WIFI_DEVICES
        return p.toTypedArray()
    }

    fun hasPermissions(): Boolean {
        val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val nearby = Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED
        return fine && nearby
    }

    private fun requestPerms() = requestPermissions(neededPerms(), 42)

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        updateBanner()
        if (hasPermissions()) { Scanner.scanNow(); Scanner.refreshFromCache() }
    }

    private fun locationOn(): Boolean {
        val lm = getSystemService(LOCATION_SERVICE) as LocationManager
        return if (Build.VERSION.SDK_INT >= 28) lm.isLocationEnabled
        else @Suppress("DEPRECATION") (Settings.Secure.getInt(contentResolver, Settings.Secure.LOCATION_MODE, 0) != 0)
    }

    fun updateBanner() {
        val (msg, action) = when {
            !hasPermissions() -> "Location / Nearby-devices permission is required: Android hides Wi-Fi scan results without it. Tap to grant." to { requestPerms() }
            !locationOn() -> "Location services are OFF, so Android returns zero scan results. Tap to turn Location on." to {
                startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }
            !Scanner.wifiEnabled && !Scanner.scanAlwaysAvailable -> "Wi-Fi is off. Tap to open Wi-Fi settings." to {
                startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
            }
            else -> null to {}
        }
        if (msg == null) { banner.visibility = View.GONE; return }
        banner.text = msg
        banner.visibility = View.VISIBLE
        banner.setOnClickListener {
            if (!hasPermissions() && !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) && askedBefore) {
                // permanently denied: send them to app settings
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            } else action()
            askedBefore = true
        }
    }
    private var askedBefore = false

    /** Manual scan with visible feedback. Returns the request outcome. */
    fun manualScan(): Scanner.Req {
        if (!hasPermissions()) { toast("Permission needed first: Android won't hand over scan results without it."); requestPerms(); return Scanner.Req.FAILED }
        val r = Scanner.scanNow()
        when (r) {
            Scanner.Req.STARTED -> toast("Scanning… results in 2–4 s")
            Scanner.Req.THROTTLED -> {
                val w = Scanner.nextAllowedInMs()
                toast("Android throttled this scan (max 4 per 2 min)" + (if (w > 0) ", next in ~${(w + 999) / 1000}s" else "") +
                    ". Showing the latest results. Turn off Developer options → Wi-Fi scan throttling to remove the limit.", true)
            }
            Scanner.Req.FAILED -> toast("Scan failed: is Wi-Fi or Location off?", true)
        }
        Scanner.refreshFromCache()
        return r
    }

    fun openDeveloperOptions() {
        try { startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
        catch (e: Exception) { startActivity(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) }
    }
}
