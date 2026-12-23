Run the following Navi test campaign in ONE uninterrupted run. No phases, no
pauses for confirmation, no extra steps beyond what is listed here.

HARD RULES
1. Do not create any branches. Work on the tests branch.
2. Do not modify any app, apk or plugin code. This is a test run, not a fix run.
   The only file change allowed is the version bump in the release step at the
   end.
3. Do not add this test to CI.
4. No stubs of any kind.
5. Do not change the emulator specs.
6. Use only Navi. No other navigation apps, routing services or reference tools.
7. Use the cat plugin, set to the dummy radio. Report repeaters found alond the route, with callsign/name.
8. Do not start any region download yourself. Long trip is on, so the app must
   request every region it needs on its own. 
10. Do not force any bridges, land hops, ferries, tunnels or road segments.
    Whatever the routing engine picks is the result.
11. Monitor only through the emulator's ADB (logcat, dumpsys meminfo,
    screencap, file listings). Monitoring must not change app state.
12. Prefer ADB commands over fiddling with the UI. Set and feed fake GPS, and
    inject the synthetic DATEX reroutes, over ADB. Use the UI only when ADB
    cannot perform the needed action.
13. Real data only: real downloads, real indexing, real app. The only synthetic
    items allowed are the DATEX reroutes.
14. Do not close, force-stop or restart the app at any point.
15. Take a screenshot each time the simulated position passes a town. Name each
    one after the town.
16. Do not change the expected values below. The result must fall within them.
    If it does not, report a failure. Do not adjust anything to make it pass.
17. Known gaps (listed below) must not be touched or worked around.
18. Use fake GPS.
19. Prefer ADB commands over fiddling with the UI.
- Confirm that the planned route is visible on the map.
- Confirm that the correct regions was downloaded.
- All regions must be downloaded and ready before any planning
- time and date MUST be set correctly on the emulator, or roads will be closed for the winter.
- confirm that the map renders correctly with cities, streets,rivers etc..


TEST SETUP
Emulator: Navi_8c_4G, used as-is (8 cores, 4 GB RAM, 128 GB internal storage,
512 GB SD card).

Route:
- Start: Wohnmobilstellplatz am Kurpark Bad Bevensen, Demminer Allee,
  Medingen, 29549 Bad Bevensen, Lower Saxony, Germany. Set fake GPS to
  this position before you open route planning.
  via:    Vågåvegen 80,Vågå,2680, Norway
- End: Dalsøren Camping, Lustravegen, Dale, 6872 Luster, Vestland, Norway
- Departure: 2026-06-01T08:00:00, local time

Profile: Mobile home, using the vehicle below. Enter the vehicle in the app's
vehicle settings through the UI.

Vehicle: VW Transporter T6 2.0 BiTDi 4Motion camper
| Spec                  | Value                                              |
|-----------------------|----------------------------------------------------|
| Engine / drive        | 2.0 L BiTDi twin-turbo I4, 199 PS, 4Motion (4x4)   |
| Wheelbase             | 3.400 m (LWB)                                      |
| Length                | 5.304 m                                            |
| Width excl. mirrors   | 1.904 m                                            |
| Width incl. mirrors   | 2.297 m                                            |
| Height                | 2.477 m                                            |
| Total weight (loaded) | 3020.4 kg (2 people + multi-day kit)               |
| Rear axle (loaded)    | 1661.2 kg                                          |
| Front axle (loaded)   | 1359.2 kg (reference only, no UI field)            |
| Fuel tank             | 70 L                                               |
| GVWR (reference)      | 2800 kg (loaded total is over)                     |
| GAWR front / rear     | 1710 / 1625 kg (loaded rear is over)               |

Fuel consumption (for the report's fuel-stop estimate only):
| Driving                                        | L/100 km |
|------------------------------------------------|----------|
| Calm country roads, 80 km/h                    | 8.5–9.5  |
| Mixed / typical touring                        | 9.5–11   |
| Motorway 110–120 km/h, headwind, mountains     | 11–14    |

Settings (set via the UI before planning):
- Eco: on
- Avoid toll roads: off
- Avoid ferries: off
- Soft daily budget: 6.0 h
- Soft break spacing: every 1.5 h, 15 min rest
- Use wild camping: on
- Long trip: on
- DATEX: on
- Nearby attractions: on
- CAT: on , set to use hamlib, set to the dummy radio!

Expected region downloads: all go to the SD card (the codebase is SD-card
aware), in order: the local region first, then the next closest along the
route, and so on.

DATEX reroutes: 3 to 8 in total, all synthetic, injected over ADB while the
GPS is being replayed. At least one each in Germany, Denmark, Sweden and
Norway. Each one must be applied as a penalty (soft cost), never as a hard
closure.

EXPECTED VALUES (do not change)
- Distance: 1461.3–1648.6 km, with nothing out of band
- Travel time: 17–22 h
- Navigation instructions: 55–100

KNOWN GAPS (do not touch)
- Fuel-stop planning is not implemented. FuelConfig (tankCapacityL /
  fuelAddedL) only feeds HUD and consumption estimates. planCarRouteAt has no
  fuel-stop or range lookahead planner (spec direction only:
  plugins/safety-resupply.md). The fuel-stop estimate is calculated only in
  the report, from the route length and the consumption table above, starting
  with a full 70 L tank and keeping a 100 km margin. Do not write code for it.

SEQUENCE
1. Using the UI, delete every region currently downloaded so the run starts
   from a clean state. Confirm with a file listing that the data is gone.
2. Enter the vehicle and settings above in the UI.
3. Set fake GPS to the start position.
4. Enter the route and start planning. Accept every region download the app
   asks for. Let each one finish downloading, processing and
   indexing. Confirm with logcat and file listings that each region is on the
   SD card and fully indexed.
5. When the route is ready, replay it by feeding GPS positions over ADB from
   start to end, following the planned route and the departure time. Inject
   the DATEX reroutes as specified. Take the screenshots required by rule 15.
6. Throughout the run, log RAM (dumpsys meminfo) and watch logcat for crashes,
   ANRs, OOM/LMK kills and errors.
7. Pull the planned route geometry read-only (from the app's export or its
   files), then compare it against bad-luster.kml.

THE REPORT MUST INCLUDE
- Pass/fail against each expected value (distance, travel time,
  instructions), with the measured numbers
- Regions downloaded, in order, with the time each took to download, process
  and index, and where each one was stored (path; SD card or internal)
- Disk space used, per region and in total, on SD and internal storage
- RAM usage: peak and typical, plus any memory pressure or LMK events
- Number of ferries used (name each crossing)
- Number of tunnels used
- Number of wild camping sites used. Must be more than 0, otherwise fail.
- Name and coordinates of each rest place
- Kilometres per day and total length
- Navigation instructions used: each type and how many times it was used
- Nearby attractions: total count and count per type (several are expected;
  a low count or zero is a failure)
- Estimated number of fuel stops (calculated as described under Known gaps;
  give the low and high consumption cases)
- Each DATEX reroute (there must be 3 to 8): the country, the affected road,
  the penalty applied, when it appeared relative to arrival at that road, and
  whether the route changed
- The town screenshots
- callsign/name of each repeater found. 
- Any crashes, ANRs, freezes, OOM kills or errors, with the matching logcat
  excerpts
- Comparison with bad-luster.kml: difference in distance and time, a list of
  the segments where the routes diverge (where each divergence starts and
  ends, which roads each route uses there, and the length of each one), and
  any ferries or tunnels that only one of the two routes uses

Replace /docs/test-results/bevensen-mobilehome-campaign.md with this report if everything passes, then show me
the KML comparison section in your reply.

