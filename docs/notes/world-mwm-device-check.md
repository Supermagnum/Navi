# Device check: NaviOverview z7–z10 (SM-P613)

Ran on SM-P613 (`R52TB0JQEDE`) with `releasetest` + CoMaps patches 0015–0018.
Screenshots: `.tmp-world-mwm-shots/{gjendebu,oslo,dalarna}_z{7,8,9,10}.png`.

## Prep

1. Install a debug/releasetest build of `world-mwm` with CoMaps drape.
2. Ensure Norway_Oppland (Jotunheimen), Oslo leaf, and a Dalarna leaf are installed.
3. Until Scandinavia is live, sideload trial overviews:

```bash
# App-private path (scoped storage): the process cannot list /sdcard/navi-overview-trial.
adb push .tmp-navi-overview-trial/. \
  /sdcard/Android/data/no.navi.app.releasetest/files/navi-overview-trial/
adb shell am start -n no.navi.app.releasetest/no.navi.app.MainActivity \
  --es navi_overview_sideload_dir \
  /sdcard/Android/data/no.navi.app.releasetest/files/navi-overview-trial \
  --ez navi_contours_enabled false
```

4. Re-open the map so `ComapsSessionBootstrap.onMwmsChanged` re-registers maps.

## Viewports (screenshots)

For each place, capture z7, z8, z9, and z10 (focus on the z9→z10 handoff):

| Place | Approx |
|-------|--------|
| Gjendebu / Jotunheimen | 61.49 N, 8.35 E |
| Oslo | 59.91 N, 10.75 E |
| Dalarna | 60.7 N, 15.0 E |

## Expect

- z7–z9: forest/scrub/heath fills + coarse isolines (1000 m from z7, 200 m /
  step_100 from z9) even with contours toggle **off**.
- z10: leaf landcover + Kartverket-brown step_500/1000; no harsh jump from z9.
- World.mwm lakes remain above overview forest.
- Contours toggle still controls leaf isolines only.
