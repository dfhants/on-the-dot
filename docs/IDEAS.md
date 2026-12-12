# Ideas - not being worked on

## Timetabled departures near the start of a line

Parked by the owner on 2026-12-11.

**Problem.** TfL seems to predict a train only once it is about to leave, or has left, its first
station. Stockwell is one stop from Brixton, so northbound Victoria trains get about a minute's
notice, while southbound trains are listed up to about 28 minutes ahead. Seen live on 2026-12-11
at 20:36: one Walthamstow Central train (58 s away, location "Brixton Area") against ten to
Brixton, then none northbound once it had gone. If the walk takes longer than that, the app
cannot help with those trains. The same probably applies near the start of any line.

**Idea.** Fill the gap with timetabled departures, clearly marked "scheduled" and never mixed up
with live predictions.

**To check first.**

- Whether `/Line/{id}/Timetable/{fromStopPointId}` gives usable times at Stockwell, or only
  frequencies ("every 2-5 minutes").
- How to drop a scheduled train once its live prediction appears.
- What to show during delays or cancellations, when the timetable is wrong.
- Whether the walk verdict should ever use a scheduled time.

**Alternative.** Estimate from southbound trains arriving at Brixton plus a turnaround time. This
follows the real service, but needs the turnaround measured first.
