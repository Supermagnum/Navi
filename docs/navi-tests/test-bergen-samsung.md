Run the following test campaign on the samsung device, in the tests branch.
Only create it if it does not exist.

HARD RULES
- Use fake GPS.
- Prefer ADB commands over fiddling with the UI.
- Do not alter any code that belongs to the app or the plugins.
- Do not add this test to CI.
- Use only Navi
- Download østlandet first,- the app will ask for Vestlandet by it  self during planning, make sure that too are downloaded.
- All regions must be downloaded and ready before any planning
- Do not force any bridges, land hops, ferries or road segments.
- Monitor the test through the devices ADB (logcat, dumpsys meminfo,
  file listings). Monitoring must not change app state.
- Prefer ADB commands over fiddling with the UI. Set and feed fake GPS over ADB.
- Do not close the app.
- Number of nearby attractions found must be reported, several is expected.
- Delete the downloaded regions before route planning. Prefer ADB commands over
  fiddling with the UI for that deletion.
- Do not alter expected values, kilometers, Maneuvers and total travel time must be within those. 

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
- CAT: on , set to use hamlib, set to the dummy radio!

Car profile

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

