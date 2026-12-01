# PR draft: `feat/navi-overview-client` → `dev`

**Do not open / push until explicitly asked.**

## Title

NaviOverview client: multi-world draw, neighbours, and same-content_id move on version change

## Summary

- Draw coarse `NaviOverview-*` MWMs at z7–z9 (and isoline handoff at z10) via multi-WORLD CoMaps selection, without listing them in Storage / downloader / search / missing-maps UI.
- Download overviews from live `current.json` (`content_id` + SHA-256); skip re-download when unchanged; on CoMaps version change **rename/move** matching overviews within the same storage (copy only if rename fails); never re-download when a match exists.
- Geographic neighbour overviews (150 km `packed_polygons` buffer) for border context without installing neighbour leaves.
- Scrub legacy `leaves/NaviOverview-*` hardlinks; Framework-only registration (patch 0019).
- Device E2E on SM-P613 against live Scandinavia bake (`261122`, 35 overviews, `prod-scandi-r4`), including real 261115→261122 version switch.

## CoMaps patches (NaviOverview-related)

| Patch | Purpose |
|-------|---------|
| **0012** | Skip World / WorldCoasts / NaviOverview-\* in RoutesBuilder `numMwmIds` |
| **0015** | Coarse overview isolines at z10 handoff (not user contours) |
| **0016** | Multi-WORLD draw for overview MWMs at z7–z9 |
| **0018** | Skip optional sections overviews omit (`sdx` / routing) |
| **0019** | Register `NaviOverview-*.mwm` via `Framework::RegisterMap` only (no Storage) |
| **0020** | Helpers + indexer gtests (`NaviOverview` filter, 3/3) |

Note: **0017** was dropped in favor of a Navi startup scrub of legacy leaf hardlinks.

## Test results (SM-P613 `R52TB0JQEDE`, releasetest)

| Suite / check | Result |
|---------------|--------|
| Live E2E (download, content_id skip, delete, shots) | Pass |
| Neighbour E2E (Norway-only, prune, Gjendebu z7 ± neighbours) | Pass |
| Oslo→Stockholm missing-maps (no `NaviOverview-*`) | Pass |
| NEWVER proxy `same_cid` / `new_cid` | Pass |
| Live version switch 261115→261122 (no proxy): overview bytes=0, **move** (same inode), 261115 cleaned | Pass |
| Gjendebu z9 after version switch | Pass (`.tmp-world-mwm-shots/overview-e2e/gjendebu_z9_after_version_switch.png`) |
| `ComapsPhase3RouteInstrumentedTest` + `MwmBreakPoisSmokeInstrumentedTest` clean tip | Pass / Pass |
| Same on base `cursor/overview-zoom-terrain-1343` | Pass / Pass |
| `cargo test -p driver-break-core --lib mwm::` | 107/107 |
| Host `indexer_tests --filter=NaviOverview` | 3/3 |

## Open items

All rows in [`docs/notes/world-mwm-open-items.md`](world-mwm-open-items.md) are **Resolved** or **Deferred** (JANK → dedicated perf branch; MERGE → wait for explicit push/open).

BAKE: resolved — live bake already carries overviews; 2026-12-07 weekly bake is confirmation only.

## Test plan (reviewer)

- [ ] Confirm live `current.json` still has `overviews[]` after next weekly bake
- [ ] Smoke: install Norway on releasetest; Gjendebu z7–z9 shows coarse overview; Storage has no `NaviOverview-*` rows
- [ ] On next CoMaps version with same `content_id`, confirm log `moved overview region=…` and no overview network fetch
- [ ] Oslo→Stockholm missing-maps lists leaf regions only
