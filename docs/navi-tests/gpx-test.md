TASK: Verify and fix GPX import and export in Navi

HARD RULES
- Use fake GPS.
- Prefer ADB commands over fiddling with the UI.

Repo: Navi client. Create branch `fix/gpx-import-export` from the latest `dev`. Commit and push only to that branch, and open a PR against `dev`. Do not merge it. I decide on merging. Never run sudo yourself. If a step needs root, give me the exact commands and I'll run them.

GOAL
GPX import and export must work correctly. An imported track must look exactly like the source data: no sudden detours, no jumps, no stray lines (for example lines between separate tracks or segments, or lines to 0,0), and no reordering. Export must write back what the app holds without losing anything.

TEST DATA (real files, these three only)
1. https://www.pilegrimsleden.no/assets/maptracks/Nordleden.Pilegrimsleden.NPS.MJ.09.01.2025.gpx
2. https://stolavsleden.com/wp-content/uploads/2022/06/st-olavsleden-hiking-2022.gpx
3. Google Drive file id 1mUjQ4J9HZn0O6hmwKYRJKM723b78dwab
   Try https://drive.google.com/uc?export=download&id=1mUjQ4J9HZn0O6hmwKYRJKM723b78dwab
   If you get an HTML page (virus-scan or login wall) instead of GPX, stop and ask me to download the file by hand. Don't try to work around it.
- Put the files in a gitignored folder (e.g. `testdata/gpx-external/`). Never commit them, because the licence is unclear. Tests that need them must skip cleanly with a clear message when the files are missing.
- Check what each file actually holds before writing any code: GPX version, namespaces, number of trk/trkseg/rte/wpt, point counts, extensions, encoding/BOM, and whether there are ele/time values. Write this into the report.
- This task is about GPX, so these files are the exception to the standing "no GPX files in tests" rule. Small hand-written XML snippets are allowed only as parser unit tests for edge cases. They are not routes.

IMPORT: REQUIREMENTS
- Support GPX 1.0 and 1.1: trk/trkseg/trkpt, rte/rtept, wpt. Handle several tracks and several segments per track. Ignore unknown extensions/namespaces without failing. Handle a UTF-8 BOM, Norwegian/Swedish characters (æøå, äö) in names, and large files (St. Olavsleden is big).
- Every trkseg and every rte is its own line (MultiLineString). Never draw a connecting line between segments, tracks or routes. This is the most likely cause of "strange lines". Check it explicitly.
- Keep the point order exactly as in the file. Don't sort, don't merge segments, and don't reverse anything.
- Points with missing, NaN, out-of-range or 0/0 coordinates must be dropped and reported. They must never be drawn. Check that lat and lon aren't swapped anywhere.
- Waypoints (wpt) are shown as points, not as part of a line.
- Find jumps: for each segment, list gaps between consecutive points over a threshold (start at 500 m for hiking data). If time is present, also list implausible speeds. Report them, but don't change the source data silently. If a jump is in the original file, say so. If it was introduced by Navi, that's a bug and must be fixed.
- Simplification and zoom: lines must not lose shape or "short-circuit" at any zoom level. Check MapLibre line-join/line-cap and any client-side simplification.
- If an imported track can be used as the basis for route planning or "follow track", the snapped route must follow the track. That means no U-turns, no detours to other roads, and no shortcuts. Measure the deviation (Hausdorff distance and max deviation per km) between the track and the snapped route, and report the stretches over 50 m with coordinates. Use the hiking profile. Check that the densify fix from PR #141 also holds here.

EXPORT: REQUIREMENTS
- Export of an imported GPX: round trip import → export → import must give the same number of tracks, segments and points, coordinates within 1e-7°, and unchanged ele, time, names and segment boundaries.
- Export of a route planned in the app: the line in the exported file must match the polyline on screen point for point, as a trk (and rte if that's supported). Plan real routes in the app with fake GPS set to the route's start, for example along part of Nordleden and part of St. Olavsleden.
- Output must be valid GPX 1.1. Validate against the official XSD with xmllint and include the result in the report. Use UTF-8, a correct namespace and creator="Navi <version>".
- Filenames with æøå must work through Android SAF and through share.

REGIONS
St. Olavsleden runs from Selånger (Sweden) to Trondheim, so you need the Swedish packs as well as the Norwegian ones. Make sure the relevant regions are installed, indexed and have finished skeletons before you plan routes. If a pack is missing, the app must show the download dialog. It must not hang.

TESTING
- Rust/Kotlin unit tests for the parser and writer, plus a round-trip test on the three files (skipped if the files are missing).
- Visual check on the Samsung tablet: import all three files and take screenshots at overview, mid zoom and close zoom, including the places where segments start and end. Compare against a reference plot made from the raw coordinates outside the app (e.g. a small Python/matplotlib script that draws each segment separately). Put the screenshots and reference plots side by side in the report.
- Watch RAM and CPU on the tablet during import of the biggest file: keep a reasonable amount of RAM free and allow no OOM. Report peak values and import time.
- Before any push, also run the standing test of CAT via Hamlib (dummy rig) on the tablet. The CAT status pill must turn green.

REPORT
Write docs/gpx/gpx-import-export-check.md with:
- a content summary per file
- the jumps found, with coordinates and whether each comes from the source or from Navi
- the bugs found and how each was fixed
- deviation figures for track vs. snapped route
- the round-trip results and XSD validation results
- screenshots vs. reference plots
- RAM/CPU figures

Finish with a short summary in the PR and a list of anything that's still open.
