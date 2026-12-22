# Installing WristNav

You need:
- an Android phone
- Gadgetbridge connected to your band (the default, see section 4), or Mi Fitness installed and paired with it
- a Xiaomi Smart Band 10 or 11 (Pro models are untested)

Download `wristnav-<version>.rpk` and `wristnav-<version>.apk` from the same GitHub release. Both files are signed with the same key, and the band only accepts messages from the phone app if they match.

## 1. Put the band app on the band

Mi Fitness can't install third-party band apps, so use one of the tools below. Menu names change between versions, so look for the matching item if yours differ. I haven't checked these steps against the current versions of either tool.

**AstroBox** (by AstralSightStudios):
1. Install AstroBox and connect it to your band, following its own pairing guide.
2. Open the **Install**/quick-app section and choose `wristnav-<version>.rpk`.
3. Wait for the transfer to finish. WristNav then shows up in the band's app list.

**Notify for Xiaomi** (by OneZeroBit):
1. Pair the band in Notify. It can run alongside Mi Fitness.
2. Open the band's **Apps** (or "Install app/.rpk") section and choose `wristnav-<version>.rpk`.
3. Wait for the transfer to finish.

To update, uninstall the old WristNav from the band first. The band won't replace an app that has the same package name.

## 2. Install the companion app

1. Install `wristnav-<version>.apk`. Allow installs from your browser or file manager when Android asks.
2. Open **WristNav** and go down the buttons:
   - **Grant notification access**: turn WristNav on. This lets it read Google Maps' navigation notification and see whether Waze is running.
   - **Allow band access (Mi Fitness)**: only shown when the connection is set to Mi Fitness. Approve the prompt, or the phone can't message the band.
   - **Grant location (camera alerts)**: choose *While using*, then *Allow all the time*. GPS only runs during navigation, and only when the navigation source has no camera data.
   - **Battery and autostart settings**: allow unrestricted battery use. On Xiaomi/Redmi/POCO (HyperOS or MIUI) it then opens the Autostart list: turn on **WristNav** and **Mi Fitness**. In each app's battery settings, also choose **No restrictions**. HyperOS kills background apps aggressively otherwise.
   - **Download cameras near me**: fetches OpenStreetMap speed and red-light cameras within 150 km. Repeat this when you travel somewhere else. This sends your approximate location to overpass-api.de. Nothing else leaves your phone.
   - **Send a test screen to the band**: the band should open WristNav, show a sample turn with a speed camera, vibrate once, and close itself after about 12 s.
3. Pick a **Navigation source**. *Auto* uses whichever app is navigating.
4. **Camera and police alerts** are on by default. Some countries ban camera warnings while driving (Germany and Switzerland, for example; France only allows "danger zones"), so turn this off where they aren't allowed.

## 3. Waze

- **Stock Waze** doesn't share directions or camera alerts with other apps. While it's open, WristNav shows OpenStreetMap camera alerts but no turns.
- **Waze Mod** is a modified Waze build that exports navigation data. If you install it (it replaces `com.waze`), tap **Enable Waze Mod** and approve WristNav in the mod's consent screen. You'll then get turns plus Waze's police, speed-camera and red-light alerts. WristNav doesn't ship or link to the mod. A modified Waze almost certainly breaks Waze's terms of service, and Waze can ban the account you sign in with. If you don't want that risk, use Google Maps, or stock Waze with OSM camera alerts.

## 4. Gadgetbridge (default)

Gadgetbridge is the default connection:
1. Use Gadgetbridge 2026.11.0 or newer, connected to the band.
2. In Gadgetbridge, open the band's settings → **Developer settings** → turn on **Intent API**. Once it's on, any app on your phone can send messages to apps on your band.
3. In WristNav, keep **Connection to the band** on **Gadgetbridge** and enter the band's MAC address, which Gadgetbridge shows in the device's info.
4. Tap **Send a test screen to the band**.

Limits: messages only go phone → band, so WristNav can't tell when you close the band app, and the next update reopens it. The **Allow band access (Mi Fitness)** button doesn't apply.

## Troubleshooting

- **See what WristNav sent**: tap **See log** under *Test and troubleshoot*. It shows every message sent to the band, or why one wasn't sent (no band, Gadgetbridge not installed, bad MAC). **Share** sends it as text for a bug report.
- **"Band: not found"**: open Mi Fitness and make sure the band is connected.
- **Gadgetbridge: nothing reaches the band**: check the MAC address, that Gadgetbridge is connected, and that its Intent API is on for this band.
- **vivo/iQOO phones**: in Settings → Battery → Background power consumption management, allow WristNav and Gadgetbridge to run in the background.
- **The band stays on "Waiting for navigation…"**: start navigating in Maps or Waze. If it's still waiting, check notification access and the HyperOS autostart and battery settings.
- **Google Maps turns are wrong or missing**: tick **Log navigation notifications**, drive a short route, then run `adb logcat -s WristNavCapture` and open an issue with the output. The Maps parser is still built on guessed wording.
