# AP Hunter by CPSX – Wi-Fi scanner, AP vendor finder & locator for Android

Passive Wi-Fi survey tool: list every BSSID, identify the AP vendor, filter down to (say) your
Cisco/Meraki APs, then walk to the one you need to replace with a hot/cold meter that beeps
like a Geiger counter. Plus troubleshooting for SSID sprawl, co-/adjacent-channel interference
and channel utilization.

No analytics and no dependencies beyond the Android framework and Kotlin stdlib. The only network traffic is the Connection tester (ping/DNS/iPerf3), and only when you press its buttons.

## Install the ready-made APK
1. Download [`release/ap-hunter-v1.2.apk`](release/ap-hunter-v1.2.apk) and copy it to the phone (Android 8.0 / API 26 or newer).
2. Open it, allow "Install unknown apps" for your file manager when asked.
3. Launch **AP Hunter**, grant *Location* (and on Android 13+ *Nearby devices*), and make sure the
   phone's Location toggle is ON. Android hides Wi-Fi scan results otherwise.
4. **Strongly recommended:** Settings → About phone → tap *Build number* 7× → Settings → System →
   Developer options → Networking → turn **OFF "Wi-Fi scan throttling"**. Otherwise Android allows only
   4 scans per 2 minutes and the AP finder is about as responsive as a ticket queue.

The APK is signed with a throwaway debug key. If you later install a build from Android Studio,
uninstall this one first (different signature).

## Tabs
| Tab | What it does |
|---|---|
| **Scan** | SSID, BSSID, RSSI, channel/band/width, security, Wi-Fi generation, vendor (offline IEEE OUI DB, 54k prefixes), BSS Load (utilization + client count) and the AP's hostname when broadcast (Cisco Aironet/CCX IE; best-effort Aruba). Filter by vendor group (Cisco/Meraki, Aruba/HPE, Ubiquiti, Ruckus, Juniper/Mist, Extreme, Fortinet…), band, or free text (SSID, BSSID fragment, vendor, AP name). Long-press an AP to filter by its OUI. Tap an AP to hunt it. |
| **Find AP** | Tracks one BSSID (tap from Scan, or type it). Smoothed RSSI, hot/cold gauge, warmer/colder trend, peak marker, rough distance (log-distance path loss, selectable environment), Geiger beeps whose rate and pitch rise as you get closer, haptic pulses. "Whole radio" merges all SSIDs on the same physical radio for more samples per scan. Keeps the screen on. |
| **Channels** | Per-band channel graph (2.4 / 5 / 6 GHz) of every radio's channel width and signal, plus a per-channel table: BSSIDs, radios, SSIDs, max SSIDs per radio, estimated beacon airtime %, reported utilization. |
| **Health** | Automatic findings: too many SSIDs per radio, beacon airtime overload, 802.11b (1–2 Mbps) basic rates, high BSS Load utilization, co-channel contention, 2.4 GHz channels off 1/6/11 and other partial overlaps, 40 MHz on 2.4 GHz, WEP/TKIP/open networks, weak connected link. |
| **Tools** | The toolkit below, plus Help. |

### Tools (v1.2)
| Tool | What it does |
|---|---|
| **Floor-plan heatmap** | Load a floor-plan photo (or use a grid), pick an AP, tap where you stand while walking. Each point records every AP's RSSI on the next fresh scan. Shows an interpolated heatmap and a red crosshair at the power-weighted "AP probably here" spot (3+ points). Switch AP anytime without re-walking. CSV export. |
| **Physical-AP grouping** | Links the 2.4/5/6 GHz radios and all SSIDs of one box (consecutive BSSID blocks + Cisco AP name). "Group by AP" chip in Scan, "Track: whole AP" in Find. |
| **Saved APs** | Long-press an AP in Scan → save it with a location and a note. Hunt, edit, CSV export. |
| **Rogue watch** | Allow list of vendors, BSSID/OUI prefixes and *your* SSIDs. Unknown APs get flagged; an untrusted AP broadcasting your SSID is flagged as a possible evil twin. You get a pop-up and vibration while the app is open, and they show in Health and the PDF. |
| **Walk test** | Logs roams (from → to, RSSI, channel), detects sticky clients and ping-pong roaming, and beeps/vibrates below a coverage threshold (default -70 dBm). Live RSSI graph, CSV export. Keeps running across tabs until you stop it. |
| **Connection tester** | Ping gateway, DNS server and the internet (avg/min/max, jitter, loss; falls back to TCP timing if ICMP is blocked), DNS lookup times, and a built-in iPerf3 client (upload/download) for any stock `iperf3 -s` server. |
| **Survey snapshots** | Save the RF picture, change something, save again, and compare A→B: findings fixed or new, per-channel changes, new or gone BSSIDs, signal deltas. |
| **Export** | Health report as PDF (with logo) or CSV, and the full scan as CSV. |

## Honest limits (also shown in-app)
* **No real spectrum analysis.** Stock Android only gives apps decoded Wi-Fi beacons, not raw RF, so
  microwaves, Bluetooth, analog video, etc. are invisible. "Utilization" comes from the BSS Load element
  that APs advertise (needs Android 11+ to read and the AP to have QBSS/BSS Load enabled) plus beacon
  airtime estimates calculated from real beacon size and basic rate.
* RSSI jitters ±5 dB; distance is a rough model. Trust the trend and the body-block trick (see the Find tab).
* Radio grouping ("same physical AP") is a heuristic based on consecutive BSSIDs, which is how Cisco,
  Meraki, Aruba and most enterprise vendors assign them.
* Passive only: the app never connects, injects, or deauths anything.

## Build it yourself

### Option A: Android Studio (easiest)
Open this folder in Android Studio (Ladybug or newer), let Gradle sync, then *Run* or
*Build → Build APK(s)*. Command line equivalent:
```
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
```
(Uses AGP 8.7.3, Kotlin 2.0.21, Gradle 8.10.2, compileSdk 34. There are no third-party libraries.)

### Option B: no Gradle (how the bundled APK was built)
On Debian/Ubuntu:
```
sudo apt install android-sdk-build-tools apksigner zipalign dalvik-exchange
# Kotlin compiler: https://github.com/JetBrains/kotlin/releases (kotlin-compiler-2.0.21.zip)
# android.jar for API 34: from an Android SDK (platforms/android-34/android.jar)
ANDROID_JAR=/path/to/android.jar KOTLINC=/path/to/kotlinc/bin/kotlinc ./build-apk.sh
# -> build-manual/ap-hunter.apk
```

## Code map
```
app/src/main/java/dev/wirelesstools/aphunter/
  MainActivity.kt   tabs, permission/location banner
  Scanner.kt        scan requests, throttle tracking, result broadcast
  WifiModel.kt      ScanResult → ApInfo: channel/band/width, security, IE parsing (BSS Load, rates, AP name), beacon airtime
  OuiDb.kt          offline OUI lookup (+ locally-administered MAC inference), vendor groups
  Analyzer.kt       channel stats and health findings
  ScanScreen.kt     list + filters
  FindScreen.kt     locator, gauge view, Geiger beeper
  ChannelScreen.kt  channel graph + table
  HealthScreen.kt, HelpScreen.kt, Ui.kt
app/src/main/assets/oui.tsv.gz   IEEE MA-L registry (via the oui-data npm package, Nov 2026)
```
Update the vendor DB by regenerating `oui.tsv.gz` as `aabbcc<TAB>Vendor Name` lines from the IEEE
`oui.csv` (https://standards-oui.ieee.org/oui/oui.csv), gzipped.
