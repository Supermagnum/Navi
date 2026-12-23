Run the following test campaign in ONE go from main branch. No phases, no
stops, no extra steps.

HARD RULES
- Use fake GPS.
- Prefer ADB commands over fiddling with the UI.
- Do not alter any code that belongs to the app or the plugins.
- Do not add this test to CI.

- Use only Navi
- Download østlandet first if missing,- the app will ask for Vestlandet by it  self during planning, make sure that too are downloaded.
- - All regions must be downloaded and ready before any planning
- Do not force any bridges, land hops, ferries or road segments.
- Confirm that the planned route is visible on the map. 
- Confirm that the correct regions was downloaded.
- Monitor the test through the devices's ADB (logcat, dumpsys meminfo, ,
  file listings). Monitoring must not change app state.
- Prefer ADB commands over fiddling with the UI. Set and feed fake GPS, and
  inject the synthetic DATEX reroutes, over ADB.
- Do not close the app.
- Number of nearby attractions found must be reported, several is expected.
- Do not alter expected values, kilometers, Maneuvers and total travel time must be within those. 
- DO NOT CREATE NEW BRANCHES!

MUST BE IN THE REPORT:
- Number of ferries used
- Type and number of attractions found
- Name and coordinates of each rest place
- Number of wild camping sites used
- Number of tunnels used
- Kilometres per day, and total length
- Navigation instructions used and type.
- Estimated number of fuel stops (100 km fuel margin, starting with a full tank)
- Regions downloaded, in order, disk usage.



Route:
- Start: Raufoss, Norway . 60.7277483,10.6109403  Set fake GPS to
  start position, elevation 311 m.
- End: Bergen busstasjon, Marken, Skuteviken, Bergenhus, Bergen, Vestland, 5008, Norge
- Departure: 2026-06-01T   08:00:00 local

Settings:
- Eco: on
- Avoid toll roads: off
- avoid ferries: off 
- Soft daily budget: 6.0 h
- Soft break spacing: 1.5 h interval, 15 min rest
- Use wild camping:OFF
- Long trip: OFF
- DATEX: on
- Nearby attractions: on

Car profile

DATEX reroutes: 3 to 6 in total, synthetic. Each one must appear between 30 and 5
minutes before the vehicle reaches the affected road, to mimic real conditions.

Expected region downloads: downloads to the SD card (the codebase is memory-card aware), in
order: local region first, then the closest, and so on along the route.

Expected distance: 0  to 500 km. Time: 3 to 8 hours  
Expected Maneuvers: 1 to 170 .

KNOWN GAPS
- Fuel-stop planning is unimplemented. FuelConfig (tankCapacityL / fuelAddedL) is
  tank/fill learning input for HUD / consumption estimates only. There is no
  fuel-stop / range lookahead planner inside planCarRouteAt. Spec direction only:
  plugins/safety-resupply.md.
  The fuel-stop estimate in the report is computed in the report only, from the
  route length and the stated 500–600 mile range, starting with a full tank and
  keeping a 100 km margin. No code for it.



when all conditions has passed,-  write raufoss-bergen.md in docs. 













    
