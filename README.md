# Tube Times

Live London Underground arrivals and line status for stations you choose, a live notification
counting down in whole minutes, and a verdict on whether you need to walk fast to catch a train.
Personal use; installed by sideloading a debug APK.

## Build

Requirements: JDK 17 or newer and the Android SDK (platform 36, build-tools 36).

1. Create `local.properties` in the project root (it is git-ignored):

   ```
   sdk.dir=/path/to/Android/sdk
   # Optional - see "API key" below
   tfl.appKey=YOUR_TFL_KEY
   ```

2. Build and test:

   ```
   ./gradlew test assembleDebug
   ```

   The APK is at `app/build/outputs/apk/debug/app-debug.apk`.

   `./gradlew test -PtflLive=true` also runs tests against the live TfL API, including a
   Robolectric run of the real activity and service that writes screenshots to `app/build/ui/`.

## Install

Either:

- USB: enable Developer options and USB debugging on the phone, then
  `adb install -r app/build/outputs/apk/debug/app-debug.apk`
- Copy the APK to the phone (cloud drive, email, USB file transfer), open it from Files and allow
  "Install unknown apps" for that app when asked.

## API key

The key is optional. Without one, TfL applies a lower anonymous rate limit; with one, the limit is
500 requests a minute. The app makes about 5 requests a minute while a preset is live (arrivals
every 15 s, line status every 60 s), so either works.

A key pasted in Settings on the phone overrides the build-time key from `local.properties`. The
key is never committed. An invalid key makes TfL return HTTP 429 with "Invalid app_key is
provided."; the app reports that as an invalid key rather than a rate limit.

### Stale data and the forum report

Tested against live data on 2026-12-10:

- TfL's CDN caches `/StopPoint/{id}/Arrivals` per URL for up to 60 s
  (`cache-control: max-age=30, s-maxage=60`). Responses with `x-cache: HIT` and `Age` up to 59 s
  were common, meaning predictions up to ~70 s old.
- `Cache-Control: no-cache` and `Pragma: no-cache` request headers are ignored.
- A query parameter named `_` is excluded from the cache key; other names (`cb`, `t`, `x`) are
  included, and a unique value always produced `x-cache: MISS`, `Age: 0`.

This is the likely cause of the forum report: a URL with your own `app_key` is requested only by
you, so 15-second polling keeps returning your own cached copy for up to a minute, while the
shared keyless URL is refreshed more often by other users. It could not be compared with a valid
key here (none was available in the build environment), so the key is optional and the app
removes the problem either way: with "Bypass TfL cache" on (the default), each arrivals request
carries a unique `cb` parameter. The app shows the CDN `Age` next to "Updated …" if a cached copy
ever comes back.

## How timing works

- Arrivals are polled every 15 s for the selected preset while the app is on screen or the live
  notification is running. One request per station; lines and direction are filtered locally.
- Between polls, countdowns run locally from `expectedArrival`, never from `timeToStation`.
- Clock correction: the HTTP `Date` header (stamped by the CDN even on cache hits) gives the
  server time to within a second. Each response bounds the offset between server time and the
  phone's monotonic clock; intersecting recent bounds narrows it to a few hundred milliseconds.
  Countdowns use that, so a wrong phone clock (or the clock changing) does not affect them.
- The app shows minutes and seconds; the notification shows whole minutes and "Due" under 60 s.
- "Updated Ns ago" shows the age of the last successful fetch; after 60 s it turns red and says
  "Stale". The notification adds "Stale" too.
- 429s back off using `Retry-After` when present, otherwise doubling from 30 s (max 5 min).
- Negative predictions are dropped, duplicates merged (TfL lists some Barbican trains under both
  Metropolitan and Hammersmith & City with the same vehicle and platform), and trains are sorted
  by `expectedArrival`. A train stays as "Due" for 15 s past its expected time.

## Live notification

Start and stop it from the home screen, or use the notification's Stop action. It shows, for
example, "Stockwell, Northern northbound: 2, 6, 9 min", adds any line not on Good Service, and
gives the walk verdict for the first train you can realistically catch.

The notification is re-rendered every second but only re-posted when its text changes (at most
once every 2 s), so the minutes change on time without flooding the notification system. On
Android 16 it asks to be shown as a promoted live update with a "N min" chip; elsewhere it is a
normal ongoing notification.

Foreground service types: `specialUse` (Android 14+) plus `location` when location permission is
granted.

## Walk fast

Location is read only while the live notification is running, stays on the phone and is never
sent anywhere.

Walking time = straight-line distance × 1.3 ÷ speed + the preset's allowance for gates,
escalators and platform access (default 90 s). Speeds default to normal 1.3 m/s, fast 1.8 m/s and
running 2.5 m/s, all editable in Settings. For each train:

| Verdict | When |
|---|---|
| Stroll | time to train ≥ normal walking time |
| Walk fast | fast walking time ≤ time to train < normal walking time |
| Run or wait for the next | running time ≤ time to train < fast walking time |
| Missed | time to train < running time |

The spec gave two speeds; the running speed is an added default so "Run or wait" and "Missed" have
a defined boundary. The first train you can catch by strolling or walking fast is highlighted.

## Presets

A preset is a station, a set of lines and an optional direction ("Northbound") or exact platform
filter. Stockwell (Northern, Victoria) and Barbican (Circle, Hammersmith & City, Metropolitan) are
seeded; their IDs and coordinates were confirmed with `/StopPoint/Search` and `/StopPoint/{id}`.
Add, edit, delete and reorder presets from the pencil icon. Station search covers any tube
station; coordinates and lines come from the API, and the direction and platform options come
from the station's live arrivals.
