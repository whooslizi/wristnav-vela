# WristNav

Turn-by-turn directions and speed/red-light camera alerts on the Xiaomi Smart Band 10 and 11, driven by Google Maps or Waze through an Android companion app.

> WristNav is not affiliated with, endorsed by, or connected to Xiaomi, Waze or Google. Camera data © OpenStreetMap contributors, available under the ODbL.

## What you get on the band

- the next turn's arrow, the distance to it, and the street name
- the ETA, plus the remaining distance and time
- a camera alert panel (speed camera, red-light camera, police) with the distance and, when known, the speed limit
- vibrations before turns (default 200 m and 50 m, configurable) and stronger ones before cameras (300 m and 100 m)
- the band app closes itself when navigation ends
- English and Vietnamese

What each source provides:

| Source | Turns | Cameras/police |
|---|---|---|
| Google Maps | yes (read from its notification) | OpenStreetMap cameras (no police) |
| Stock Waze | **no**, Waze doesn't share them | OpenStreetMap cameras (no police) |
| Waze Mod (modified Waze, installed by you) | yes | Waze's own alerts, including police |

The details are in [docs/research.md](docs/research.md).

Connection to the band: through Mi Fitness (default, two-way), or through Gadgetbridge's Intent API (phone → band only) if you don't use Mi Fitness.

## Things to know

- **Waze Mod and your Waze account:** the Waze Mod is a modified Waze. Using it almost certainly breaks Waze's terms of service, and Waze can ban the account signed in to it. WristNav doesn't ship, link to or need the mod. Google Maps, or stock Waze with OSM camera alerts, work with official apps only, with no ban risk.
- **Camera alerts and the law:** some countries ban speed-camera warnings while driving. Germany and Switzerland do; France only allows "danger zones". Check the rules where you drive. You can turn camera and police alerts off in the companion app.
- **Privacy:** your location stays on your phone. The only exception is "Download cameras near me", which sends your approximate location to the OpenStreetMap Overpass API (overpass-api.de) to fetch nearby cameras.

## Credits

- Camera data © OpenStreetMap contributors (ODbL).
- The Waze Mod interface details and code tables come from [VietNav companion](https://github.com/phucdt1234/Vietnav-companion-app) (MIT).

## Install

See [docs/install.md](docs/install.md).

## Repo layout

```
band/      Vela quick app (.rpk), built with aiot-toolkit
android/   Kotlin companion app
docs/      research.md, protocol.md, install.md
tools/     band-sign.sh (derives the band's signing PEMs from the Android keystore)
```

## Building

Xiaomi's messaging only works when the band app and the phone app share one package name (`dev.whooslizi.wristnav`) and one signing certificate.

```bash
# One signing key for both apps (keep it safe, every future release needs it)
keytool -genkeypair -keystore wristnav.jks -alias wristnav -keyalg RSA -keysize 2048 -validity 10000

export WRISTNAV_KEYSTORE=$PWD/wristnav.jks WRISTNAV_KEY_ALIAS=wristnav
export WRISTNAV_STORE_PASSWORD=... WRISTNAV_KEY_PASSWORD=...

tools/band-sign.sh                        # writes band/sign/{debug,release}/*.pem (gitignored)
(cd band && npm ci && npm test && npx aiot release)                     # band/dist/*.rpk
(cd android && ./gradlew testReleaseUnitTest assembleRelease)           # android/app/build/outputs/apk/release/
```

Notes:
- The first Android build downloads Xiaomi's wearable SDK (`xms-wearable-lib`) from Xiaomi's CDN and checks its sha256. The SDK ships with no license, so it isn't committed.
- To regenerate the band's arrow icons, run `python3 band/tools/gen_icons.py`.

## Releases

Pushing a tag `v*` runs [.github/workflows/release.yml](.github/workflows/release.yml). You can also start it by hand from the Actions tab (**Run workflow**) with a tag such as `v1.0.0`. The tag is created on the chosen branch's latest commit if it doesn't exist yet. The workflow:
1. builds the .rpk and the signed APK
2. checks that both carry the same certificate
3. attaches both files to the GitHub release

It needs these repository secrets:

| Secret | Value |
|---|---|
| `WRISTNAV_KEYSTORE_BASE64` | `base64 -i wristnav.jks` |
| `WRISTNAV_STORE_PASSWORD` | keystore password |
| `WRISTNAV_KEY_ALIAS` | key alias |
| `WRISTNAV_KEY_PASSWORD` | key password |
