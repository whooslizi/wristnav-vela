# Research: what we can actually reach

Status: approach confirmed 2026-12-17 (see "Decisions" at the end). Everything marked **unverified** still needs a check on a real phone or band.

## 1. Phone → band transport (Xiaomi interconnect)

**Band side** (`@system.interconnect`, [Vela docs](https://iot.mi.com/vela/quickapp/en/features/network/interconnect.html)):
- Declare `{ "name": "system.interconnect" }` in `manifest.json` features.
- `const conn = interconnect.instance()`. Xiaomi sets up and tears down the connection. The app doesn't.
- Events are assigned as properties: `conn.onmessage = ({data}) => …` (where `data` is a **string**), plus `onopen` (`isReconnected`), `onclose`, and `onerror` (1001 = phone app not installed, 1006 = disconnected).
- `conn.send({data: Object, success, fail})` goes from the band to the phone. `conn.getReadyState()` returns 1 for connected and 2 for disconnected. `conn.diagnosis()` is also available.
- The Vela FAQ notes that reading the state as soon as a page opens often returns DISCONNECTED. Wait for `onopen`, or for the first message, before trusting it.

**Phone side**: Xiaomi's `xms-wearable-lib_1.4_release.aar`. It comes only inside the official demo zip, `https://cdn.cnbj3-fusion.fds.api.mi-img.com/quickapp-vela/interconnect_dev_test_demo.zip` (zip sha256 `8e3d74ee…95ca7`, aar sha256 `9c40fd1c…bc195`). It isn't on Maven, and the zip contains no license file.
- `Wearable.getNodeApi(ctx).getConnectedNodes()` returns the paired band as a `Node`.
- `Wearable.getAuthApi(ctx).requestPermission(nodeId, Permission.DEVICE_MANAGER)`: messaging needs this, and the user approves it once in Mi Fitness.
- `NodeApi.isWearAppInstalled(nodeId)` and `NodeApi.launchWearApp(nodeId, uri)`, where `uri` is a page path. **This is how we open the band app when navigation starts.**
- `Wearable.getMessageApi(ctx).sendMessage(nodeId, bytes)` sends to the band. `addListener(nodeId, OnMessageReceivedListener)` receives from it.
- `ServiceApi.registerServiceConnectionListener(…)` tells us whether the link to Mi Fitness is up.
- The SDK's manifest queries `com.xiaomi.wearable` (Mi Fitness) and `com.mi.health` (Mi Health, China), so **Mi Fitness must stay installed and paired**.

**Hard requirements:**
- The band `manifest.json` `package` must equal the Android `applicationId`. The two current names (`dev.whooslizi.wristnav` and `dev.whooslizi.wristnav.companion`) don't match. **See question Q1.**
- Both builds must be signed with the same certificate. The band build reads PEM files from `band/sign/{debug,release}/{private,certificate}.pem`, converted from the Android keystore with `keytool` → p12 → `openssl pkcs12 -nodes`.
- Messages sent to a band app that isn't running are **dropped silently** (Gadgetbridge PR [#7250](https://codeberg.org/Freeyourgadget/Gadgetbridge/pulls/7250)). The phone calls `launchWearApp` first and waits for the band's `hello`.

**Size limit:** Xiaomi doesn't document one. VietNav, which works on Band 10, caps its payloads at 240 bytes and spaces messages at least 220 ms apart. These are its own empirical caps. **Unverified as hard limits.** We'll keep messages ≤ 240 bytes of UTF-8 (see protocol.md).

**Prior art:** [phucdt1234/Vietnav-companion-app](https://github.com/phucdt1234/Vietnav-companion-app) (MIT) is a working Band 10 + Waze Mod + interconnect app with the same architecture. We use it as a reference only. We don't copy it in.

## 2. Waze

| Candidate | Turns/distance/street/ETA | Speed cam/red light/police | Cost to the user |
|---|---|---|---|
| (a) Stock Waze notification | **No.** Without Android Auto, stock Waze posts only "Waze — Running" ([waze-notify-patcher README](https://github.com/carlosrpg/waze-notify-patcher)). **Unverified on our phone.** | **No** | none |
| (b) Android Auto/media session | **No.** Waze sends Android Auto data through the car-app session, which third-party apps can't read. Its media session only carries music. | **No** | n/a |
| (c) Waze Mod data API | **Yes.** `navigating`, `turn` (enum), `turn_distance_m`, `roundabout_exit`, `next_street`/`current_street`, `eta_clock`/`eta_minutes`, `speed_limit` | **Yes.** `alerts[]` with `type` + `distance_m`. Classes used by VietNav: 1 = police, 2/40–46 = speed cam, 3 = red light, 43 = average-speed section | The user must install a **modified Waze APK** that replaces `com.waze` and approve our app in the mod's consent screen. |
| (d) waze-notify-patcher | Yes, in standard notification extras | No (its alert overlay is a separate head-unit patch) | Also a modified APK |

How the Waze Mod API works (from VietNav's `WazeModClient.kt`): bind to `com.waze` with action `com.wazemod.api.action.BIND`. The interface uses raw Binder calls, not AIDL: descriptor `com.wazemod.api.IWazeModData`, transact 4 registers a listener, and pushes arrive as `ON_UPDATE(Bundle)` on `com.wazemod.api.IWazeModListener`. Without a grant, calls throw `SecurityException`, and access is requested with `com.wazemod.api.action.REQUEST_ACCESS`.

Risks of (c):
- I found no public source or release page for the mod itself.
- It probably breaks Waze's ToS.
- Its field names and alert class numbers are known only from VietNav's code and could change with any mod update.

**Plain answer:** stock Waze gives us **no** turns and **no** camera alerts. Option (c) is the only way to get Waze's camera data. With stock Waze we can still show OSM camera alerts (section 4), but no turn guidance.

## 3. Google Maps

- We read the navigation notification through `NotificationListenerService`: package `com.google.android.apps.maps`, `category == navigation`, ongoing.
- VietNav parses it as text from `EXTRA_TITLE`/`EXTRA_TEXT`/`EXTRA_SUB_TEXT`/`EXTRA_BIG_TEXT`, falling back to the text inside its RemoteViews. Older Maps builds used custom RemoteViews only ([GMapsParser](https://github.com/3v1n0/GMapsParser)).
- Typical fields: title = distance to the turn, text = instruction or street, sub-text = ETA and remaining distance/time. **The exact current format is unverified** and depends on the phone's language.
- **Arrow:** Maps puts the manoeuvre in the large-icon bitmap. There is no direction enum.
  - Option A: map the bitmap to an arrow through a table of known icon hashes. This breaks when Maps changes the icons or the screen density differs.
  - Option B: parse direction words from the instruction text ("Turn left", "Rẽ trái", …). This works only for languages we have word lists for.
  - **Recommendation:** use B (EN + VI) first and A as the fallback. In both cases the companion gets a debug "capture notification" switch that logs the extras and the icon hash, so we can build from real samples. See Q3.
- **No camera data, speed limit, or police alerts.** Maps doesn't expose them.

## 4. Fallback camera alerts: OpenStreetMap

- Tags we use:
  - `highway=speed_camera` nodes
  - `type=enforcement` relations with `enforcement=maxspeed|traffic_signals|average_speed`, using the `device` member as the location and `maxspeed` for the limit
  - `highway=traffic_signals` nodes that also carry a camera tag (`enforcement` or `camera:type`)
- Download through Overpass on demand (a button in the companion: everything within 150 km of the phone). Store it offline as a small TSV file and scan it linearly with a lat/lon box filter. That's fine for a few thousand cameras.
- Matching runs only while navigation is active. A camera is alerted when it's ahead (bearing to the camera within ±30° of the GPS heading), within 400 m, and its `direction` tag matches our heading when the tag is present. Each camera is alerted once per pass.
- OSM data has **no police alerts**. Coverage varies a lot by country, and Vietnam's is likely sparse. We show what OSM has and say so in the UI. We never invent cameras.
- The data is ODbL, so the app and README need the "© OpenStreetMap contributors" credit.

## 5. Gadgetbridge (optional second path)

- PR [#7204](https://codeberg.org/Freeyourgadget/Gadgetbridge/issues/7204), merged 2026-11-02, adds phone→rpk messages through Gadgetbridge's Intent API. It was tested on a Band 10.
  - Action `nodomain.freeyourgadget.gadgetbridge.command.SEND_WATCH_APP_MESSAGE`, with extras `device` (band MAC), `appId` (the band app's package) and `payload` (UTF-8 string).
  - The Intent API is off by default and is turned on per device in Gadgetbridge's Developer settings.
  - For each message, Gadgetbridge launches the app, waits for "launched", sends the message, then ends the session.
- Gadgetbridge 2026.11.0 was released on 2026-11-03, the day after the merge, so it probably includes #7204. **Unverified** against its changelog.
- Two-way messaging ([PR #7250](https://codeberg.org/Freeyourgadget/Gadgetbridge/pulls/7250)) is still open (checked 2026-12-17). Until it merges, Gadgetbridge is phone → band only.
- Gadgetbridge replaces Mi Fitness: only one app can be connected to the band. Pairing needs the band's auth key.
- Once the Intent API is on, any app on the phone can message band apps. That's Gadgetbridge's design.
- **Unverified:** whether Gadgetbridge checks that the band app and phone app share a signature, as Mi Fitness does.
- WristNav only sends broadcasts to Gadgetbridge and doesn't link any of its code, so Gadgetbridge's AGPL doesn't apply to WristNav.

## 6. Band hardware

| Model | Resolution | Source | Runs third-party Vela apps? |
|---|---|---|---|
| Smart Band 10 | 212×520 capsule | Vela multi-screen docs ("Wristband 10") | Yes (VietNav, Gadgetbridge tests) |
| Smart Band 11 | 212×520 | [mi.com spec page](https://www.mi.com/global/product/xiaomi-smart-band-11/specs/) | **Unverified.** Not in the Vela docs yet. |
| Smart Band 10 Pro | 336×480 | [mi.com spec page](https://www.mi.com/global/product/xiaomi-smart-band-10-pro/specs/) | **Unverified.** Not in the Vela docs (the 8 Pro and 9 Pro are listed at 336×480 rectangular). |
| Smart Band 11 Pro | — | no spec page found | Unknown whether it exists |

Other band details:
- The Vela platform level for these bands (`minPlatformVersion`, which is 1200 in Xiaomi's demo) is **unverified**.
- The vibration API (`@system.vibrator`) and how to exit the app when navigation ends need checking against the Vela API docs and a real device.

## 7. HyperOS/MIUI battery killers

- **Detection:** `Build.MANUFACTURER` is xiaomi/redmi/poco, or `ro.miui.ui.version.name` is set.
- **Autostart:** a deep link to `com.miui.securitycenter/com.miui.permcenter.autostart.AutoStartManagementActivity`, falling back to the app details screen.
- **Battery:** `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, plus a hint to set "No restrictions" in the app's battery settings.
- **While navigating:** a foreground service of type `location`. It runs only while navigation is active.

## Decisions (confirmed 2026-12-17)

1. **Package:** both apps use `dev.whooslizi.wristnav`.
2. **Waze:** the Waze Mod data API supplies turns and cameras. With stock Waze, OSM camera alerts run while Waze is open (its "running" notification is the only signal we get), with no turn guidance.
3. **Google Maps arrow:** text parsing (EN + VI) for now. The companion's "Log navigation notifications" switch records real samples and icon hashes (logcat tag `WristNavCapture`) so the patterns and an icon table can be built from them.
4. **Xiaomi SDK:** not committed. `android/app/build.gradle.kts` downloads Xiaomi's demo zip and checks the AAR's sha256.
5. **Gadgetbridge:** added as an optional phone → band transport (companion setting "Connection to the band").
6. **Legal and privacy (2026-12-17):** camera and police alerts can be turned off (with a note about countries that ban them). The Overpass location request is disclosed in the app and docs. VietNav is credited in the README.
7. **Pro models:** still unverified on a device. The band layout uses flexbox and has a `@media (shape: rect)` block for 336×480-style screens.
