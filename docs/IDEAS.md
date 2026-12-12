# Ideas - not being worked on

## Better times for timetabled trains

Timetabled trains were added on 2026-12-12 (see README.md). Trains keep their vehicle ID when they turn round,
so the one coming in could tell you the next one out will be late. An early test looked good, but it paired trains
with their scheduled times using hindsight. Replayed with only what the app would know at the time, it made no real
difference: 83-85% within 2 minutes, against 83% for the timetable alone. Not worth building unless pairing gets better.
