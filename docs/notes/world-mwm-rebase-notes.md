# Vendored CoMaps patches for NaviOverview (rebase notes)

One-line purpose for each overview-related patch (and neighbours in the same
stack). Full series: `patches/comaps/series`.

| Patch | Purpose |
|-------|---------|
| **0012** | Skip World / WorldCoasts / NaviOverview-\* when building RoutesBuilder `numMwmIds` |
| **0015** | Show coarse overview isolines at z10 handoff without treating them as user contours |
| **0016** | Multi-WORLD draw in `ForEachInIntervals`; pin FindWorld / LocalityFinder to official World; overview isolines / landcover z7–z9 |
| **0017** | Soft-fail Storage `RegisterLocalFile` / `GetParentIdFor` for fake overview ids (safety net if a legacy `leaves/` hardlink exists) |
| **0018** | Skip optional MWM sections overview files omit (`sdx` via HasSearchIndex; routing via `ROUTING_FILE_TAG` IsExist) |
| **0019** | Register `NaviOverview-*.mwm` via `Framework::RegisterMap` only (no Storage) |

Related earlier patches (not overview-specific but often rebased with this stack):
0001–0011, 0013–0014 (wetland shim, headless JNI, drape camera, FPS/puck, null
platform, vehicle limits / segments / tunnel JSON, world-writable scope,
nonmotor / car tunnel avoid).
