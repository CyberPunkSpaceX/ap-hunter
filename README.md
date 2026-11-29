<p align="center"><img src="docs/images/hero.png" alt="AP Hunter by CPSX" width="100%"></p>

# AP Hunter by CPSX – Wi-Fi scanner, AP vendor finder & locator for Android

Passive Wi-Fi survey tool: list every BSSID, identify the AP vendor, filter down to (say) your
Cisco/Meraki APs, then walk to the one you need to replace with a hot/cold meter that beeps
like a Geiger counter. Plus troubleshooting for SSID sprawl, co-/adjacent-channel interference
and channel utilization.

No analytics and no dependencies beyond the Android framework and Kotlin stdlib. The only netwo## Install the ready-made APK
1. Download [`release/ap-hunter-v1.2.apk`](release/ap-hunter-v1.2.apk) and copy it to the phone (Android 8.0 / API 26 or newer).
2. Open it, and allow "Install unknown apps" for your file manager when asked.
3. Launch **AP Hunter** and allow **Location → Precise, While using the app** (on Android 13+, also *Nearby devices*).
   Keep the phone's Location toggle ON. Android hides Wi-Fi scan results otherwise.
4. **Strongly recommended:** Settings → About phone → tap *Build number* 7× → Settings → System →
   Developer options → Networking → turn **OFF "Wi-Fi scan throttling"**. Otherwise Android allows only
   4 scans per 2 minutes and the AP finder is about as responsive as a ticket queue.

<table><tr>
<td align="center"><img src="docs/images/permission.png" alt="Location permission dialog" width="260"><br><sub>Step 3: pick <b>Precise</b> + <b>While using the app</b></sub></td>
<td align="center"><img src="docs/images/throttling.png" alt="Developer options, Wi-Fi scan throttling" width="260"><br><sub>Step 4: <b>Wi-Fi scan throttling</b> OFF</sub></td>
</tr></table>

The APK is signed with a throwaway key kept outside this repo. If you later install a build from Android Studio,
uninstall this one first (different signature).

> Screenshots in this guide are mockups with sample data, drawn to match the app's real layout and colours.

## The tabs

<table>
<tr><td width="270"><img src="docs/images/scan.png" alt="Scan tab" width="260"></td><td>

### Scan
SSID, BSSID, RSSI, channel/band/width, security, Wi-Fi generation, **vendor** (offline IEEE OUI database, 54k prefixes),
BSS Load (utilization + client count) and the AP's **hostname** when it broadcasts one (Cisco Aironet/CCX IE; best-effort Aruba).

* Filter by vendor group (**Cisco / Meraki**, Aruba/HPE, Ubiquiti, Ruckus, Juniper/Mist, Extreme, Fortinet…), band, or free text (SSID, BSSID fragment, vendor, AP name).
* **Group by AP** collapses all radios and SSIDs of one physical box into one row.
* **Tap** an AP to hunt it. **Long-press** to save it with a note, trust it (rogue watch), mark the SSID as yours, filter by its OUI, or copy the BSSID.
* ★ marks saved APs. Red tags flag unknown APs and possible evil twins.
</td></tr>

<tr><td><img src="docs/images/find.png" alt="Find AP tab" width="260"></td><td>

### Find AP
Your hot/cold meter for walking up to a specific AP.

* Smoothed RSSI, gauge with peak marker, **warmer/colder trend**, and a rough distance (log-distance model; choose open space, office or thick walls).
* **Geiger-counter beeps** that speed up and rise in pitch as you get closer, plus haptic pulses. The screen stays on.
* **Track:** this BSSID / whole radio / **whole AP (all bands)**. More BSSIDs means more readings per scan.
* Shows "Scanning now", "Next scan in ~Ns", or the throttling countdown, so you always know it's alive.
* Tip: hold the phone against your chest and turn slowly. Your body blocks 10–15 dB, so the AP is opposite the weakest direction.
</td></tr>

<tr><td><img src="docs/images/channels.png" alt="Channels tab" width="260"></td><td>

### Channels
Per-band channel graph (2.4 / 5 / 6 GHz): one curve per physical radio, drawn at its real width and signal.
Below it, a per-channel table: BSSIDs, radios (and how many are loud enough to share airtime), SSIDs, max SSIDs per radio,
**estimated beacon airtime %**, and **utilization reported by the APs** (BSS Load).
</td></tr>

<tr><td><img src="docs/images/health.png" alt="Health tab" width="260"></td><td>

### Health
Automatic findings, worst first:
* **Too many SSIDs per radio**, with the airtime their beacons burn
* Beacon airtime overload per channel, and 802.11b (1–2 Mbps) basic rates
* High **channel utilization** (BSS Load)
* **Co-channel** contention and **adjacent/overlapping** channels (2.4 GHz off 1/6/11, wide 5 GHz channels), 40 MHz on 2.4 GHz
* WEP/TKIP/open networks, rogue watch hits, and a weak connected link
</td></tr>

<tr><td><img src="docs/images/tools.png" alt="Tools tab" width="260"></td><td>

### Tools
The toolkit (below), plus Help & limits.
</td></tr>
</table>

## The toolkit

<table>
<tr><td width="270"><img src="docs/images/heatmap.png" alt="Floor-plan heatmap" width="260"></td><td>

### 🗺 Floor-plan heatmap
1. **Load floor plan**: any photo or screenshot of the floor plan (or use the built-in grid).
2. **Pick AP** (or use the Find AP target). Keep **Whole AP** on to merge its bands.
3. Walk. Every few metres stand still and **tap where you are**. The point records every AP's RSSI on the next fresh scan.
4. After 3+ points, the red crosshair marks **"AP probably here"** (power-weighted centre of your strongest readings).

Every point stores all APs, so you can switch the AP afterwards without re-walking. Points export to CSV.
</td></tr>

<tr><td><img src="docs/images/walk.png" alt="Walk test" width="260"></td><td>

### 🚶 Walk test: roaming + coverage holes
Press **Start** and walk your normal route while connected.
* Logs every **roam** (from → to, RSSI, channel)
* Detects **sticky clients** (stuck on a weak AP while a 10 dB better one is available) and **ping-pong** roaming
* **Hole alarm** beeps and vibrates below your threshold (-65 to -80 dBm; default -70)
* Live RSSI graph, CSV export. It keeps running if you switch tabs.
</td></tr>

<tr><td><img src="docs/images/nettest.png" alt="Connection tester" width="260"></td><td>

### 📶 Connection tester
* **Ping** the gateway, your DNS server and the internet: avg/min/max, **jitter**, loss. Falls back to TCP timing if ICMP is blocked.
* **DNS lookup** timing, including an uncacheable name that shows the resolver's real round trip
* Built-in **iPerf3** client: run `iperf3 -s` on a wired PC and test **upload** and **download** over Wi-Fi
</td></tr>
</table>

### ★ Saved APs & rogue watch
* **Saved APs:** long-press in Scan → save with a location and note (e.g. "Bldg 2, 3F east, AP2802I to replace"). Hunt it, edit it, export to CSV.
* **Rogue watch:** an allow list of vendors, BSSID/OUI prefixes and *your* SSIDs. Unknown APs get flagged.
  An untrusted AP broadcasting **your** SSID is flagged as a possible **evil twin**, with a pop-up and vibration.
  Quick buttons: trust Cisco/Meraki, or trust everything visible now as a baseline.

### 📸 Survey snapshots
Save the RF picture, change something (channels, power, SSIDs), save again from the same spot, then compare **A → B**:
findings fixed or new, per-channel changes, new or gone BSSIDs, and signal deltas.

### 📄 Export
Health report as **PDF** (with the CPSX logo, findings, channel table and AP list) or CSV, and the full scan as CSV.
Physical-AP grouping, saved notes and rogue status are included.

ltas. |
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
