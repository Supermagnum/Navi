# Navi campaign tests

This folder holds manual Navi test campaigns and one campaign result. The files are operator scripts: each campaign says which device or emulator to use, which route and profile to run, which hard rules apply, and what the report must contain.

These notes are not part of CI. They are meant to be run by hand against a real Navi build.

## Shared hard rules

Every campaign in this folder uses these standing rules:

- Use fake GPS.
- Prefer ADB commands over fiddling with the UI.

Follow any extra hard rules written in the campaign file itself.

## Campaigns

| File | What it is |
|---|---|
| `car-elsa.md` | Emulator car campaign: Elsa's caravan and galleri to Sjuvasslia Camping, with DATEX reroutes, fake GPS replay, and a KML comparison. |
| `samsung-elsa.md` | Same Elsa to Sjuvasslia car campaign on the Samsung tablet. |
| `test-bergen.md` | Car campaign from Raufoss to Bergen busstasjon, including DATEX reroutes. |
| `test-bergen-samsung.md` | Same Raufoss to Bergen car campaign on the Samsung device, with CAT on the dummy radio. |
| `test-germany-mobilehome.md` | Mobile-home campaign from Bad Bevensen to Dalsoren Camping via Vaga, with CAT repeaters and DATEX reroutes. |
| `test-hike-pilgrim.md` | Hiking pilgrim campaign from Mariakirken in Oslo to Nidaros Pilgrimsgard in Trondheim, run on the emulator. |
| `test-hike-samsung.md` | Same Oslo to Trondheim pilgrim hike on the Samsung device. |
| `fmx-volvo.md` | Truck campaign for a Volvo FMX 500 Vadso loop. Results belong in `FMX-500.md`. |
| `gpx-test.md` | GPX import and export check using real pilgrim tracks, visual tablet review, and a CAT Hamlib dummy-rig check. |

## Results

| File | What it is |
|---|---|
| `FMX-500.md` | Recorded result of the `fmx-volvo.md` campaign. The 2026-12-23 run was blocked because Nord-Norge maps were not installed. |
