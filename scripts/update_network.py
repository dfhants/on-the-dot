#!/usr/bin/env python3
"""Regenerates app/src/main/assets/network.json (stations and ordered routes) from the TfL API.

Run from anywhere: python3 scripts/update_network.py
Needed only when TfL opens, closes or renames a station, or changes a line's regular routes.
"""
import html
import json
import pathlib
import re
import time
import urllib.request

LINES = ["bakerloo", "central", "circle", "district", "hammersmith-city", "jubilee",
         "metropolitan", "northern", "piccadilly", "victoria", "waterloo-city"]
OUT = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/assets/network.json"


def fetch(line, direction):
    url = (f"https://api.tfl.gov.uk/Line/{line}/Route/Sequence/{direction}"
           "?serviceTypes=Regular&excludeCrowding=true")
    # TfL answers 403 to urllib's default User-Agent.
    request = urllib.request.Request(url, headers={"User-Agent": "network-update-script/1.0"})
    for attempt in range(4):
        try:
            with urllib.request.urlopen(request, timeout=30) as r:
                return json.load(r)
        except OSError:
            if attempt == 3:
                raise
            time.sleep(10 * (attempt + 1))


def short(name):
    return re.sub(r"(-| )Underground( Station)?$", "", name).strip()


stations, routes = {}, []
for line in LINES:
    for direction in ("outbound", "inbound"):
        data = fetch(line, direction)
        for seq in data["stopPointSequences"]:
            for s in seq["stopPoint"]:
                stations[s["id"]] = {"id": s["id"], "name": short(s["name"]), "lat": s["lat"], "lon": s["lon"]}
        for r in data["orderedLineRoutes"]:
            route = {"line": line, "direction": direction, "stops": r["naptanIds"]}
            via = re.search(r" via (.+)$", html.unescape(r["name"]).strip())
            if via:
                route["via"] = via.group(1).strip()
            routes.append(route)
        time.sleep(1)

used = {s for r in routes for s in r["stops"]}
missing = used - stations.keys()
if missing:
    raise SystemExit(f"Stops without details: {sorted(missing)}")
ordered = sorted((s for s in stations.values() if s["id"] in used), key=lambda s: s["name"])
OUT.write_text(json.dumps({"stations": ordered, "routes": routes}, ensure_ascii=False, separators=(",", ":")) + "\n")
print(f"{len(ordered)} stations, {len(routes)} routes, {OUT.stat().st_size} bytes")
