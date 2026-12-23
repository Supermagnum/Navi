Run the following Navi test campaign in ONE uninterrupted run on the
Samsung tablet, in the tests branch. No phases, no pauses for confirmation, no extra steps
beyond what is listed here. The whole test is driven with adb.


HARD RULES
1. Work on the tests branch. Create it only if it does not exist. Do not create
   any other branches.
2. Do not modify any app or plugin code. This is a test run, not a fix run.
3. Do not add this test to CI.
4. Instrumented tests allowed. No stubs of any kind.
5. Use only Navi. No other navigation apps, routing services or reference tools.
6. Prefer ADB commands over fiddling with the UI. Drive everything with adb:
   every setting, every accepted download, the route planning, fake GPS, the
   DATEX reroutes and all monitoring. Settings, downloads and planning go
   through the app's real UI, operated with "adb shell input" and read with
   "uiautomator dump". Do not set them by editing preferences, databases or
   files.
7. Use fake GPS.
8. Do not start any region download yourself. The only downloads are the ones
   the app requests on its own (Long trip), and you accept them in the UI.
9. Do not compute the final route until every region the route needs is
   downloaded, has its databases and is fully indexed.
10. Do not force any bridges, land hops, ferries or road segments, and do not
    alter the route plan. Whatever the routing engine picks is the result.
11. Monitoring must not change app state.
12. Real data only: real downloads, real indexing, real app. The only synthetic
    items allowed are the DATEX reroutes.
13. Do not close, force-stop or restart the app at any point. Never use
    "am force-stop", "am kill", "am start -S", "pm clear", "adb install",
    "adb uninstall" or "adb reboot" during the run.
14. Take a screenshot each time the simulated position passes a town. Name each
    one after the town.
15. Do not change the expected values below. The result must fall within them.
    If it does not, report a failure. Do not adjust anything to make it pass.
    - All regions must be downloaded and ready before any planning


ROUTE
- Start: Elsa's caravan & galleri, Norway (69.9740909, 29.6338065, elevation 4 m)
- End: Sjuvasslia Camping, Norway

Profile: Car, using the vehicle below.

Vehicle: VW Transporter T6 2.0 BiTDi 4Motion camper
| Spec                  | Value                                              |
|-----------------------|----------------------------------------------------|
| Engine / drive        | 2.0 L BiTDi twin-turbo I4, 199 PS, 4Motion (4x4)   |
| Wheelbase             | 3.400 m (LWB)                                      |
| Length                | 5.304 m                                            |
| Width excl. mirrors   | 1.904 m                                            |
| Width incl. mirrors   | 2.297 m                                            |
| Height                | 2.477 m                                            |
| Total weight (loaded) | 3020.4 kg                                          |
| Rear axle (loaded)    | 1661.2 kg                                          |
| Front axle (loaded)   | 1359.2 kg (reference only, no UI field)            |
| Fuel tank             | 70 L                                               |
| Range                 | 500–600 miles (805–965 km) on a full tank          |
| GVWR (reference)      | 2800 kg (loaded total is over)                     |
| GAWR front / rear     | 1710 / 1625 kg (loaded rear is over)               |

Settings (set before planning):
- Eco: on
- Avoid toll roads: off
- Avoid ferries: off
- Soft daily budget: 6.0 h
- Soft break spacing: every 1.5 h, 15 min rest
- Use wild camping: on
- Long trip: on
- DATEX: on
- Nearby attractions: on
- CAT: on, set to use hamlib, set to the dummy radio!

Expected region downloads: all go to the SD card (the codebase is SD-card
aware), in order: the local region first, then the next closest along the
route, and so on.

DATEX reroutes: 3 to 6 in total, all synthetic, injected over adb while the
GPS is being replayed. Each one must:
- be applied as a penalty (soft cost), never as a hard closure
- appear between 30 and 5 minutes before the vehicle reaches the affected road

EXPECTED VALUES (do not change)
- Distance: 1600–2300 km
- Total travel time: 15–31 h
- Maneuvers: 1–170


ADB SETUP (bash; save this block to a file and source it in every shell you use)

```bash
export ANDROID_SERIAL=R52TB0JQEDE       # confirm with: adb devices -l
PKG=no.navi.app                         # confirm with: adb shell pm list packages | grep -i navi
OUT=.tmp-elsa-adb; mkdir -p "$OUT"      # do not commit this folder

# Print the current screen as XML
ui() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null; adb exec-out cat /sdcard/ui.xml; }

# find_ui text  LABEL        -> "x y" of the element with that text
# find_ui check LABEL        -> "x y true|false" of the switch on that row
find_ui() { ui | python3 -c '
import re, sys, xml.etree.ElementTree as E
mode, want = sys.argv[1], sys.argv[2].lower()
N = []
for n in E.fromstring(sys.stdin.read()).iter("node"):
    a, b, c, d = map(int, re.findall(r"-?\d+", n.get("bounds")))
    N.append((n, (a + c) // 2, (b + d) // 2))
def names(n): return [n.get("text", "").lower(), n.get("content-desc", "").lower()]
hit = [t for t in N if want in names(t[0])] or [t for t in N if any(want in s for s in names(t[0]))]
if not hit: sys.exit("not on screen: " + want)
n, x, y = hit[0]
if mode == "check":
    sw = [t for t in N if t[0].get("checkable") == "true"]
    if not sw: sys.exit("no switch on screen")
    n, x, y = min(sw, key=lambda t: abs(t[2] - y))
    print(x, y, n.get("checked"))
else: print(x, y)
' "$1" "$2"; }

tap()    { local p; p=$(find_ui text "$1") || return 1; adb shell input tap $p; sleep 1; }
toggle() { # toggle LABEL true|false
  local x y s; read -r x y s < <(find_ui check "$1"); [ -n "$s" ] || return 1
  [ "$s" = "$2" ] || adb shell input tap "$x" "$y"; sleep 1
  read -r x y s < <(find_ui check "$1"); [ "$s" = "$2" ]; }
clear_field() { adb shell input keyevent 123; adb shell input keyevent $(printf '67 %.0s' {1..40}); }
enter()  { tap "$1" && clear_field && adb shell input text "$2"; }   # spaces as %s
scroll() { adb shell input swipe 500 1400 500 600 400; }             # adjust to: adb shell wm size
shot()   { adb exec-out screencap -p > "$OUT/$1.png"; }
```

Fake GPS: use the fake GPS position support already built into Navi, sent over
adb. Find its exact command and parameters in the source before starting, and
fill it in here. Do not write or change any code for it, and do not use another
mock location app.

```bash
# gps LON LAT ALT SPEED
gps() { adb shell <Navi fake GPS command with $1 $2 $3 $4> </dev/null >/dev/null; }
```

Use the labels exactly as they appear in the ui output. If an element has no
text, read its bounds from the ui output and use "adb shell input tap X Y".


SEQUENCE

1. Start the logs, then open the app only if it is not already running.

    adb logcat -b main,system,crash,events -v threadtime > "$OUT/logcat.txt" &
    ( while true; do date -Is; adb shell dumpsys meminfo $PKG; sleep 60; done ) > "$OUT/meminfo.txt" 2>&1 &
    adb shell df -k > "$OUT/df-before.txt"
    adb shell pidof $PKG || adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1
    adb shell pidof $PKG | tee "$OUT/pid-start.txt"

2. Enter the vehicle and settings above in the UI. Pattern:

    enter  "Length" 5.304            # same for every vehicle field the UI has
    toggle "Eco" true
    toggle "Avoid toll roads" false
    toggle "Avoid ferries" false
    enter  "Soft daily budget" 6.0
    toggle "Use wild camping" true
    toggle "Long trip" true
    toggle "DATEX" true
    toggle "Nearby attractions" true
    toggle "CAT" true                # then tap hamlib and the dummy radio
    shot settings

   Set the remaining fields in the list the same way, and read every value back
   with "ui" before continuing.

3. Set Navi's fake GPS to the start position at 4 m elevation, and confirm on
   the map that the position is correct.

    gps 29.6338065 69.9740909 4 0
    shot start-position

4. Enter the route and start planning.

    adb shell input text "Elsa\'s%scaravan%s\&%sgalleri"     # in the From field
    adb shell input text "Sjuvasslia%sCamping"               # in the To field

   Pick the matching search result for each with tap, then start planning with
   tap. Accept every region download the app asks for with tap. Let each one
   finish downloading, processing and indexing. Confirm for each region that it
   is on the SD card and fully indexed before the final route is computed:

    adb shell sm list-volumes public                         # last column = SD card UUID
    SD=/storage/<UUID>/Android/data/$PKG/files
    INT=/sdcard/Android/data/$PKG/files
    adb shell ls -lR $SD
    adb shell "du -k $SD $INT"
    adb shell run-as $PKG du -k .                            # private storage, debug build only
    grep -iE "download|index|skeleton|region" "$OUT/logcat.txt" | tail -50

5. When the route is ready, take a screenshot and pull the planned route geometry
   read-only, from the app's export or its files.

    shot route-ready
    adb pull <route file on device> "$OUT/"

6. Replay the route from start to end, following the planned route and the
   departure time. Build replay.txt from the pulled geometry, one line per second
   of driving: longitude latitude altitude speed (in the unit the fake GPS
   command expects).

    while read -r lon lat alt speed; do
      gps $lon $lat $alt $speed
      sleep 1
    done < "$OUT/replay.txt"

   During the replay:
   a) Inject the DATEX reroutes as specified, using the injection entry point the
      app already has. Find its action and extras in the source and with:

    adb shell dumpsys package $PKG | grep -i -B2 -A5 datex
    adb shell am broadcast -p $PKG -a <DATEX action> <extras>

      Write the exact command and time of each injection in the report. If the app
      has no such entry point, report it as a failure. Do not write one.
   b) Take the screenshots required by rule 14, as each town is passed:

    shot town-<name>

7. Throughout the run, watch for crashes, ANRs, OOM/LMK kills and errors:

    grep -nE "FATAL EXCEPTION|Fatal signal|ANR in|am_anr|am_crash|OutOfMemory|lowmemorykiller|lmkd|am_kill" "$OUT/logcat.txt"
    adb shell dumpsys activity exit-info $PKG
    adb shell pidof $PKG                 # must be the same pid as in pid-start.txt

8. When the replay has ended, record the disk use and stop the log jobs:

    adb shell df -k > "$OUT/df-after.txt"
    kill $(jobs -p)

9. Compare the pulled route geometry against elsa-sjuvass.kml.


KNOWN GAPS
- Fuel-stop planning is not implemented. FuelConfig (tankCapacityL /
  fuelAddedL) only feeds HUD and consumption estimates. planCarRouteAt has no
  fuel-stop or range lookahead planner (spec direction only:
  plugins/safety-resupply.md). The fuel-stop estimate is calculated only in
  the report, from the route length and the 500–600 mile range, starting with
  a full tank and keeping a 100 km margin. Do not write code for it.


THE REPORT MUST INCLUDE
- Pass/fail against each expected value (distance, travel time, maneuvers),
  with the measured numbers
- Regions downloaded, in order, with the time each took to download, process
  and index, and where each one was stored (path; SD card or internal)
- Disk space used, per region and in total, on SD and internal storage
- Number of ferries used
- Number of tunnels used
- Number of wild camping sites used. Must be more than 0, otherwise fail.
- Name and coordinates of each rest place
- Kilometres per day and total length
- Navigation instructions used: each type and how many times it was used
- Nearby attractions: total count and count per type (several are expected;
  a low count or zero is a failure)
- Estimated number of fuel stops (calculated as described under Known gaps)
- Each DATEX reroute (there must be 3 to 6): the affected road, the penalty
  applied, how many minutes before arrival at that road it appeared, and
  whether the route changed
- The town screenshots
- Any crashes, ANRs, freezes, OOM kills, memory peaks or errors, with the
  matching logcat excerpts
- Comparison with elsa-sjuvass.kml: difference in distance and time, a list
  of the segments where the routes diverge (where each divergence starts and
  ends, which roads each route uses there, and the length of each one), and
  any ferries or tunnels that only one of the two routes uses

Replace docs/Elsa-Sjuvasslia.md with this report if it passes, then show me the KML
comparison section in your reply.
