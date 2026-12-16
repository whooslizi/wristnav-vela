# WristNav phone ↔ band protocol, v1

Each message is one JSON object, at most **240 bytes** of UTF-8. The same messages go over either transport.

## Transports

**Mi Fitness (default):** Xiaomi interconnect (see research.md §1).
- Phone → band: `MessageApi.sendMessage(nodeId, utf8Bytes)`. The band gets the string in `conn.onmessage` as `data`.
- Band → phone: `conn.send({data: obj})`. The phone gets the bytes in `OnMessageReceivedListener`.

**Gadgetbridge (optional, phone → band only):** one broadcast per message to Gadgetbridge's Intent API (research.md §5):
```
action  nodomain.freeyourgadget.gadgetbridge.command.SEND_WATCH_APP_MESSAGE
package nodomain.freeyourgadget.gadgetbridge
extras  device=<band MAC>  appId=dev.whooslizi.wristnav  payload=<the JSON, as a string>
```
- Gadgetbridge opens the band app before every message, so the phone skips `launchWearApp`.
- Band → phone messages don't arrive yet, so `hello` and `bye` are lost. Nothing depends on them: the phone doesn't wait for `hello`. But after the user closes the band app, the next message reopens it.

## Rules

- **Full state every time.** Each `nav` message carries the whole screen state, so a dropped message is fixed by the next one. There are no deltas and no acks.
- **Rate.** The phone sends at most 1 message per second. It sends immediately when `arrow`, `street` or `alert.kind` changes, when a vibration is due, or on `end`. Otherwise it skips messages that are identical to the last one sent.
- **Spacing.** Messages are at least 250 ms apart, even when sent "immediately".
- **Versioning.** Each message has an integer `v`. The band ignores any message whose `v` is newer than it supports and shows "Update WristNav" (localized). Adding optional fields does not bump `v`. Renaming or removing a field does.
- **Units.** Distances are integer metres. Times are integer seconds. The ETA is local `HH:MM`. The band formats text in the user's language (EN/VI): `850 m`, `1.2 km`, `1 h 05 min`.
- **Unknown values.** A field whose value is unknown is left out. Clients must ignore keys they don't recognize.
- **Size.** If the message is over 240 bytes, the phone shortens `street` until it fits.

## Phone → band

### `nav`
```json
{"v":1,"type":"nav","src":"gmaps","arrow":"right","dist":180,"street":"Nguyễn Huệ",
 "eta":"14:32","remain":{"dist":5400,"time":780},
 "alert":{"kind":"speed","dist":290,"limit":60,"src":"osm"},"vib":"cam1"}
```
| key | type | meaning |
|---|---|---|
| `src` | `"waze"` \| `"gmaps"` | Which app the turns come from (shown as a small label) |
| `arrow` | enum below | Next manoeuvre |
| `exit` | int, optional | Roundabout exit number |
| `dist` | int m | Distance to the next manoeuvre |
| `street` | string | Street the manoeuvre leads onto |
| `eta` | `"HH:MM"` | Arrival time |
| `remain.dist`/`remain.time` | int m/int s | Distance and time to the destination |
| `alert` | object, optional | Nearest camera or police alert ahead. If it's missing, the band hides the overlay. |
| `alert.kind` | `"speed"` \| `"red"` \| `"police"` | Alert type |
| `alert.dist` | int m | Distance to the alert |
| `alert.limit` | int km/h, optional | Speed limit, sent only when the source gives one |
| `alert.src` | `"waze"` \| `"osm"` | Where the alert came from |
| `vib` | enum, optional | Vibrate once on receipt. Sent in exactly one message per threshold crossing. |

When there's no turn source (stock Waze, OSM cameras only), the phone still sends `nav`. It leaves out `arrow`, `dist` and `street`, and the band shows only the alert overlay and the clock.

**`arrow`:** `straight`, `left`, `right`, `slight_left`, `slight_right`, `sharp_left`, `sharp_right`, `uturn_left`, `uturn_right`, `fork_left`, `fork_right`, `ramp_left`, `ramp_right`, `merge`, `roundabout`, `arrive`, `unknown`.

**`vib`:** the phone decides when to vibrate, because it holds the user's thresholds. The band only plays the pattern.

| value | when (defaults, configurable) | pattern on the band |
|---|---|---|
| `turn1` | turn at ≤ 200 m | 1 long |
| `turn2` | turn at ≤ 50 m | 2 long |
| `cam1` | alert at ≤ 300 m | 3 long (strong) |
| `cam2` | alert at ≤ 100 m | 4 long (strong) |

### `end`
```json
{"v":1,"type":"end"}
```
Navigation is over. The band shows "Navigation ended" for 3 s, then exits the app (`app.terminate()`). A `nav` arriving within those 3 s cancels the exit.

## Band → phone

### `hello`
```json
{"v":1,"type":"hello"}
```
The band sends this when its page opens and on every `onopen`. The phone treats it as "band app ready": it sends the current state right away and stops retrying `launchWearApp`.

### `bye`
```json
{"v":1,"type":"bye"}
```
The user closed the band app by hand. The phone stops sending until the next navigation start or a new `hello`, and doesn't relaunch the band app during this trip.

## Session flow

1. The phone sees navigation start (Waze Mod snapshot `navigating=true`, or a Google Maps navigation notification is posted).
2. The phone starts its foreground service, plus GPS if OSM matching is needed.
3. The phone checks `isWearAppInstalled`, then calls `launchWearApp(node, "/pages/index")`. It retries every 5 s, at most 3 times, until `hello` arrives.
4. The phone sends `nav` messages under the rate rules above. It doesn't wait for `hello`: a band app that was already open won't send one again. A `hello` only triggers an immediate resend.
5. Navigation stops (snapshot `navigating=false`, or the Maps notification is removed for more than 10 s, which allows for reroute flicker). The phone sends `end`, stops GPS, and stops the service.

## Size check

The example `nav` above is 207 bytes of UTF-8 (measured), which leaves about 30 bytes of headroom for long Vietnamese street names before they get shortened.
