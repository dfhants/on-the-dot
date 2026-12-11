# Tube Times - notes for Claude

Personal Android app (Kotlin, Compose, minSdk 26, target/compileSdk 36) showing live tube arrivals,
line status, a live countdown notification and walk-fast advice. Sideloaded debug APK. README.md
has the full design; read it first.

## Writing for the owner

British English, 24-hour time, spaced hyphen " - " not em dashes. Direct and pragmatic.

## Build on this Mac

- JDK: use Homebrew's openjdk@21 (JDK 17 is not required; the build targets JVM 17 bytecode).
  `export JAVA_HOME="$(brew --prefix openjdk@21)/libexec/openjdk.jdk/Contents/Home"`
- Android SDK: `/opt/homebrew/share/android-commandlinetools` (set in local.properties as sdk.dir).
  Needs `platforms;android-36` and `build-tools;36.0.0` (install with sdkmanager if missing).
- `./gradlew test assembleDebug`; APK at `app/build/outputs/apk/debug/app-debug.apk`.
- `./gradlew test -PtflLive=true` also runs live TfL tests and a Robolectric run of the real
  activity and service, writing screenshots to `app/build/ui/`.
- local.properties is git-ignored and may hold `tfl.appKey`. Never commit it or print the key.

## Code map

- `domain/` pure logic with unit tests: ArrivalProcessor (filter, dedupe, sort), ClockSync,
  Walk / WalkAdvice, Format, Backoff, Model (Preset, PlatformFilter, LineStatus, Seeds).
- `data/` TflClient (OkHttp), TflModels (kotlinx.serialization), AppRepository (DataStore).
- `live/` LiveController (15 s poller shared by UI and service), LiveService (foreground service,
  notification, location).
- `ui/` Compose screens: Home, Presets, EditPreset, Settings.

## Findings from live testing (2026-12-10) - do not undo

- TfL's CDN caches arrivals per URL for up to 60 s and ignores `Cache-Control: no-cache`. A query
  parameter named `_` is NOT part of the cache key; `cb` is. The client adds a unique `cb` per poll
  ("Bypass TfL cache" setting, on by default). This is the likely cause of the "stale with a key"
  forum report. Not yet compared with a valid key.
- The HTTP `Date` header is stamped fresh even on cache hits, so ClockSync uses it.
- An invalid app_key returns HTTP 429 with body "Invalid app_key is provided." - handled as an
  invalid key, not a rate limit.
- At Barbican, TfL lists some trains under both metropolitan and hammersmith-city (same vehicle and
  platform, 1 s apart). Filter by line first, then merge.
- TfL severities above 10 are not ordered (18 = No Issues, 20 = Service Closed); see
  LineStatus.worst.
- Station IDs confirmed: Stockwell 940GZZLUSKW, Barbican 940GZZLUBBN.

## Decisions taken

- targetSdk 36 (Android 16) for promoted live-update notifications; 37 is stable but untested.
- Running speed 2.5 m/s added (spec gave only normal 1.3 and fast 1.8) to bound "Run or wait".
- Foreground service type specialUse (+ location when granted), not dataSync (6 h/day cap).
- Notification re-rendered every second, re-posted only when its text changes, at most every 2 s.

## Not yet verified (needs the real phone)

1. Install and set the API key; compare fresh vs keyed responses (Age header in the app).
2. Live notification: minutes change on time, no flooding (`adb shell dumpsys notification`),
   Stop action, Android 16 live-update chip, permission prompts on Android 13/14+.
3. Location fix arrives while live; verdicts and highlighted train make sense when walking.
4. Countdowns stay correct with the phone clock set wrong on purpose.
5. No crashes in `adb logcat`.

Ask the owner before changing code while testing on the phone.
