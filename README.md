# On the Dot

Gets you and your train to the platform at the same moment. Formerly Tube Times.

Live London Underground arrivals and line status for stations you choose, a live notification
counting down in minutes and seconds, and a verdict on whether you need to walk fast to catch a train.
A personal project for Android 8 or later, not on the Play Store and not connected to TfL.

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

Download the APK from the [latest release](https://github.com/dfhants/on-the-dot/releases/latest) on the
phone, open it, and allow "Install unknown apps" when asked.

Or, with your own build:

- USB: enable Developer options and USB debugging on the phone, then
  `adb install -r app/build/outputs/apk/debug/app-debug.apk`
- Copy the APK to the phone (cloud drive, email, USB file transfer), open it from Files and allow
  "Install unknown apps" for that app when asked.

## API key

The key is optional. Without one, TfL applies a lower anonymous rate limit; with one, the limit is
500 requests a minute. At the default refresh of 15 s the app makes about 5 requests a minute while
the live notification is running, and 4 per station plus 1 on the home screen (line status is always
every 60 s), so either works. Refreshing every 10 s with many stations gets closer to the limit
without a key.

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
carries a unique `cb` parameter. If a cached
copy ever comes back, its `Age` is added to the data age shown in the app.

## How timing works

- Arrivals are polled every 10, 15, 30 or 60 s (set in Settings, 15 s by default) for the selected preset while the app is on screen or the live
  notification is running. One request per station; lines and direction are filtered locally.
- Between polls, countdowns run locally from `expectedArrival`, never from `timeToStation`.
- Clock correction: the HTTP `Date` header (stamped by the CDN even on cache hits) gives the
  server time to within a second. Each response bounds the offset between server time and the
  phone's monotonic clock; intersecting recent bounds narrows it to a few hundred milliseconds.
  Countdowns use that, so a wrong phone clock (or the clock changing) does not affect them.
- The app and the notification count down in minutes and seconds. With the screen off, the
  notification drops to whole minutes to save battery, because seconds would freeze.
- The countdown is only as good as TfL's estimate. Sampled every 15 s for two minutes on 2026-12-11,
  times came in 30 s steps and often moved by 10-35 s when TfL updated them.
- The refresh icon turns red on an error, or when the data (time since the fetch, plus any CDN `Age`)
  is over 60 s old, or 120 s when refreshing every 60 s. The notification says "Out of date" then too.
- 429s back off using `Retry-After` when present, otherwise doubling from 30 s (max 5 min).
- Duplicates are merged (TfL lists some Barbican trains under both
  Metropolitan and Hammersmith & City with the same vehicle and platform), and trains are sorted
  by `expectedArrival`. A train counts below zero ("-0:08") until 15 s past its expected time, then goes. Settings
  has 0, 15, 30 and 60 s.
- TfL often stops listing a train before that, sometimes with up to a minute to go, and may list it again later.
  In an hour of recordings on 2026-12-12, 15% of trains went with 0-60 s left. The app keeps these counting until
  the same limit, unless the new data has that vehicle on the platform, or any train there within 59 s.

## Direction

With location on, each favourite starts from the end you are nearer (at least 20% closer), checked when the app opens. Cards
are ordered by distance to their From station. The arrows on a card, or on the edit screen, turn it round by hand, and
that holds until you are nearer the other end. It doesn't turn round by itself while its live notification is running,
if both directions are favourites, or if there is no direct train back.

## Timetabled trains

TfL only predicts a train once it is about to leave its first station. So the live notice a few stops along is just
the minutes it takes to get there, and at the first station there is none. From the first four stations of a line, the app
adds trains from TfL's timetable after the last live one, marked with a small clock. Everywhere else is live only.

- They cover the next 30 minutes, or more if that isn't four trains (60 minutes at most).
- The timetable is fetched when needed and every 12 hours, per line and station (about 7 KB).
- A live train replaces any timetabled one up to 59 s after it.
- They are left out while a line has severe delays or isn't running.
- TfL has no Monday to Thursday timetable for the Central line, and none for Tuesday to Thursday on the Piccadilly
  (checked 2026-12-12), so those days stay live only. Bank holidays use the normal day's timetable, which may be wrong.
- Times are whole minutes, so expect them to be off by a minute or so. Replaying an hour of the Night Tube: of 711
  checks of a train 4-15 minutes away, 67% were within 1 minute, 83% within 2 and 91% within 3.
- Half an hour on Saturday afternoon, 2026-12-12, gave 73%, 92% and 96%. But where trains run every 2-4 minutes, such
  as the Victoria line, that is no better than chance (a train is always due about then). There the timetable tells you how
  often trains come, not when yours will. It is a real help where trains are 5 minutes or more apart, such as
  Night Tube, Heathrow and the Hainault loop.
- TfL listed no live trains at all that afternoon at the first stops of the District's Wimbledon and Richmond branches or
  the Piccadilly's Uxbridge branch, so every train there is from the timetable, and its accuracy wasn't checked.

## Live notification

Start and stop it from the home screen, or use the notification's Stop action. It helps you pick
which train to aim for. It shows the next four, all the same size, because the next train usually
isn't the one to aim for. Each has a bar in its line's colour. With location on, each also has a
coloured icon for the pace it needs: green walker to stroll, amber walker with speed lines to walk fast,
red runner to run, or a grey cross if running at your own run speed isn't enough. The times themselves
are plain text, red once below zero. The pace is a rough estimate that you learn to adjust for, so no train is ever hidden.
Within 100 m of the station there is no pace.

Destinations and delays are left out: every train shown goes your way, and the times already include
delays. Delays appear only when there are no trains.

It is re-rendered every second and re-posted when its text changes: every second with the screen on,
once a minute with it off. It is an ordinary ongoing notification with a custom layout, not an
Android live update. Those show the countdown in the status bar, but strip text colours and don't
allow custom layouts, so the line colours couldn't sit next to the times.

Foreground service types: `specialUse` (Android 14+) plus `location` when location permission is
granted.

## Walk fast

Location is read only while the live notification is running, and once each time you open the
home screen or the form to add or edit a favourite. It stays on the phone and is never
sent anywhere.

Walking time = straight-line distance × 1.3 ÷ speed + an allowance of 90 s for gates,
escalators and platform access. Speeds default to normal 1.3 m/s, fast
1.8 m/s and running 2.5 m/s, all editable in Settings. For each train:

| Verdict | When |
|---|---|
| Stroll | time to train ≥ normal walking time |
| Walk fast | fast walking time ≤ time to train < normal walking time |
| Run | running time ≤ time to train < fast walking time |
| Too late (cross) | time to train < running time |

Trains that are too late still show, as the estimate isn't good enough to rule them out. Within
100 m of the station there are no verdicts, as the allowance no longer holds.

## Home screen

One card per favourite, with any disruption and its trains; swipe the trains across for
later ones. The bell starts the live notification for that
favourite, or moves it there from another, and closes the app. Cards are ordered by how close you are to their From
station, nearest first, so there is no manual order. Without location they stay in the order they were
added. Tap a card to edit it; the bin there deletes it, with a few seconds to undo. The red + button
adds one; it sits with settings and refresh at the bottom, in reach of a thumb.
Adding and editing use one form with three fields: From, To and Line. Up to five
stations are suggested. For From: ones within a mile, nearest first, then recent ones, then A-Z. For To:
recent ones, then A-Z. Before you type there is no A-Z part, and From shows the nearest three if there
are recent ones to fit in. Line offers every line with a direct train between the two, all on to begin with; tap one to leave
its trains out. Changing the From keeps the To, unless there is no direct train to it. The tick saves.
There is no separate train list page: the app is for people who know
the route and only need to know when the trains are.

While the home screen is showing, the app makes one arrivals request per station at each refresh, however
many favourites start there, plus one line status request a minute.

A favourite always has a destination, so only trains going that way are shown. There are none to begin
with, and any saved without a destination by an older version are dropped.
The code calls them presets. The station pickers use a list bundled in the app, so they work offline.

## Matching trains to a destination

Only direct trains are covered, so stations that need a change are greyed out when you search for one.

How a train is matched to the destination:

- Each prediction names the train's last stop. The train is shown if the destination comes after
  your station and no later than that last stop, on a regular route of that line and direction.
- Where a line has two ways round (Northern via Bank or Charing Cross), TfL's "via" text decides.
- If TfL doesn't say enough ("Check front of train"), the train is listed with a question mark, and is
  left out of the live notification.
- Non-stopping trains (fast Metropolitan services, for example) are not detected.

`app/src/main/assets/network.json` holds the stations and routes. Regenerate it with
`python3 scripts/update_network.py` if TfL opens a station or changes a route.

TfL lists trains that start near your station only shortly before they leave, so there may be none
for some trips, such as Stockwell to Walthamstow Central. See [docs/IDEAS.md](docs/IDEAS.md).

## Licence

Free to use, change and share for any non-commercial purpose, under the
[PolyForm Noncommercial License 1.0.0](LICENSE.md). Station, route and train data come from TfL and
are covered by TfL's own terms, not this licence.
