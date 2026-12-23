Run the following test campaign for Navi  from current tests branch.
No phases, no pauses for confirmation, no extra steps beyond what
is listed here. 

HARD RULES
1. Do not modify any app or plugin code. This is a test run, not a fix run.
2. Do not add this test to CI.
3. Do not change the emulator specs.
4. Use only Navi. No other navigation apps, routing services or reference tools.
5. Drive everything through the app's UI on the emulator if possible: every setting, region
   download, region deletion and the route planning itself.
6. Monitor only through the emulator's ADB (logcat, dumpsys meminfo, screenshot,
   file listings). Monitoring must not change app state.
7. ADB input is allowed for exactly one thing the UI cannot do: setting and
   feeding the emulator's GPS position and date. Nothing else.
8. Do not close, force-stop or restart the app at any point.
9. Do not force any bridges, land hops, ferries or road segments. Whatever the
   routing engine picks is the result.
10. 
    - Confirm that the planned route is visible on the map.
    - Confirm that the correct regions was downloaded BEFORE ANY ROUTE PLANNING.
    DO NOT CREATE NEW BRANCHES!
    SET TIME AND DATE CORRECTLY!

TEST SETUP
Emulator: Navi_8c_4G, used as-is (8 cores, 4 GB RAM, 128 GB internal storage,
512 GB SD card).

Profile: Hiking

Settings (set via the UI before planning):
- Avoid ferries: off (ferries allowed)
- Use wild camping: on
- Long trip: on
- DATEX: off
- Nearby attractions: on
- Follow pilgrim routes: on
- use open cabins: on
- use networked cabins: on 


Route:
- Start: Mariakirken, Oslo 
- Via 1: Pilegrimssenter Oslo
- via 2: Pilegrimssenter Hamar
- via 3: Åmot kirke 
- End: Nidaros Pilgrimsgård, Trondheim  
- Departure: 2026-06-01T08:00:00, local time

SEQUENCE
1. Using the UI, delete every region currently downloaded expect world.mwm so the run starts
   from a clean state. Confirm with a file listing that the data is gone.
2. Using the UI, download the starting region first
4. Enter the route and settings above and start planning. With Long trip on,
   the app should ask for other regions by itself during planning. Accept it in the
   UI and let it download. The expected download order is the
   local region first, then the next closest along the route, and so on. Every
   region must land on the SD card.
5. When the route is ready, replay it by feeding GPS positions over ADB from
   start to end, following the planned route and the departure time.
6. Throughout, log memory (dumpsys meminfo) and watch logcat for crashes, ANRs,
   OOM/LMK kills and errors.

THE REPORT MUST INCLUDE
- Regions downloaded, in order, with the time each took to download, process
  and index, and where each one was stored (SD card or internal; give the path)
- Number of ferries used
- Number of tunnels used ( MUST BE 0, hiking trough a tunnel is NOT SAFE! )
- Number of wild camping sites used
- Name and coordinates of each rest place
- Nearby attractions found: total count, and count per type (several are
  expected; if the number is low or zero, report that as a failure)
- Water sources found
- Estimated number of stops
- Kilometres per day and total route length
- Navigation instructions used: each instruction type and how many times it
  was used
-  Any crashes, ANRs, freezes, OOM kills, memory peaks or errors seen, with the
  matching logcat excerpts

Write the report to docs/test-results/pilgrim-long-test.md.
