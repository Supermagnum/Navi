# NaviOverview open items (`feat/navi-overview-client`)

Nothing from this branch goes to `dev` until every item below is resolved or
explicitly deferred with owner approval.

| ID | Item | Status |
|----|------|--------|
| E2E | End-to-end on SM-P613 with live Scandinavia `overviews[]` (fresh download, content_id skip, delete, old catalog, Gjendebu/Oslo/Dalarna shots); sideload disabled | **Done** (2026-12-01) — see E2E report |
| NEIGH | Geographic neighbour overviews (150 km packed_polygons buffer) | **Done** (2026-12-01) — see NEIGH follow-up |
| ROUTE | Oslo→Stockholm missing-maps prompt; no `NaviOverview-*` | **Done** (2026-12-01) |
| NEWVER | New CoMaps release: overviews hardlinked / content_id reuse; old release cleanup | **Simulated done** (2026-12-01) via local proxy — see NEWVER |
| BAKE | Server weekly bake keeps `overviews` in `current.json` | **Verify after 2026-12-07 bake** |
| JANK | Baseline z7–z9 gfxinfo jank (~50% in earlier harness) | **Profiled** — see below; **own branch** if still pursued as product work |
| APK | Releasetest APK with 0018–0020 + Framework-only register + leaf scrub | **Done** (`versionCode=43`, `0.5.8-beta-releasetest`) |
| HOST | CoMaps host `indexer_tests --filter=NaviOverview` green after 0020 | **Done** (3/3 pass) |
| RUST | `cargo test -p driver-break-core --lib mwm::` | **Done** (107/107 pass after neighbour modules) |
| ATEST | Connected Mwm/overview/storage subset on SM-P613 | **Partial** — see ATEST |
| MERGE | Push / PR / merge to `dev` | **Open** — ask before push/merge |

## NEIGH follow-up (2026-12-01) — implemented

### Behaviour

- `core/src/mwm/packed_polygons.rs` reads CoMaps `mwm/packed_polygons.bin` INFO leaf rects.
- `core/src/mwm/overview_neighbours.rs` expands each installed leaf rect by
  `NAVI_OVERVIEW_NEIGHBOUR_BUFFER_KM` (default **150**) and adds catalog overview
  regions that intersect.
- `sync_overviews_for_installed` downloads installed ∪ neighbours, then
  `prune_unneeded_overviews`.
- `delete_leaf` prunes overviews that no remaining installed leaf still needs.
- Neighbours never trigger leaf downloads; never appear as storage/search/update rows
  (orphan overview bytes fold into `leaves_bytes` only).
- `ComapsSessionBootstrap.ensureResourcesStaged` (+ `MwmMapDownloader` before install)
  stages `packed_polygons.bin` so neighbour selection works before session open.

### Clean Norway-only device result (SM-P613)

From `n_neighbours.json`:

| Field | Value |
|-------|--------|
| Neighbour overviews | `Denmark_North Denmark Region`, `Finland_Northern Finland`, `Sweden_Bergslagen`, `Sweden_Mellannorrland`, `Sweden_Norra Sverige`, `Sweden_Ostra Gotaland`, `Sweden_Vastra Gotaland` |
| Neighbour total bytes | **894103** |
| Swedish leaves installed | none |
| Delete Norway | neighbour-only overviews pruned (`d_delete_prune.json` `pass_prune=true`) |

Logs (`NaviNative` / `NaviOverview`): `neighbour overview region=Sweden_Bergslagen because installed=Norway_Oppland buffer_m=150000` (and similar).

### Gjendebu z7 shots

| Shot | Path |
|------|------|
| With neighbours | `.tmp-world-mwm-shots/overview-e2e/gjendebu_z7_with_neighbours.png` |
| Without neighbours | `.tmp-world-mwm-shots/overview-e2e/gjendebu_z7_without_neighbours.png` |

## NEWVER simulation (2026-12-01)

Host: `tools/overview-newver-proxy.py` + `adb reverse tcp:18080 tcp:18080`.

| Step | Result |
|------|--------|
| `OVERVIEW_PROXY_MODE=same_cid` → version `261201`, same `content_id` | Client switched to `releases/261201/`; leaves `downloaded=0`; overview meta kept `prod-scandi-r4`; old `261115` removed via `mwmStorageDeleteOldReleases` while overview file survived (`newver_same_cid.json`) |
| `OVERVIEW_PROXY_MODE=new_cid` | Overview `content_id` changed to `prod-scandi-r4-newver-test`; file mtime updated (re-download) (`newver_new_cid.json`) |

Hardlink reuse across releases is implemented in
`download_one_overview` / `try_hardlink_overview_from_prior` (falls back to copy).
Device tree prep for the simulation used per-file `Os.link` when staging `261201`
from `261115` so leaves were not re-fetched.

## ATEST (2026-12-01, SM-P613)

| Suite | Result |
|-------|--------|
| `OverviewNeighbourRoutingE2eInstrumentedTest` | **Pass** on clean `pm clear` run (neighbours + prune + routing). Dirty shared-state re-runs can fail if Sweden leaves remain — scrub added at start of step a. |
| `OverviewNewverE2eInstrumentedTest` | **Pass** when proxy mode matches the step (`same_cid` then `new_cid`) |
| `OverviewLiveE2eInstrumentedTest` a–e | **Pass** in subset; **f** updated for geographic prune and **pass**; **g** skips unless proxy is `no_overviews` |
| `MwmLowZoomNorwayScreenshotTest` | **Pass** |
| `ComapsPhase3RouteInstrumentedTest` | **Fail** in this dirty env (`navi-mwm-test` missing classificator) — not overview-specific |
| `MwmBreakPoisSmokeInstrumentedTest` | Process crash in earlier subset — not overview-specific |

Rust: `cargo test -p driver-break-core --lib mwm::` → **107/107**.

## E2E report (2026-12-01, SM-P613 `R52TB0JQEDE`) — earlier live run

Catalog: `https://navigate-me.duckdns.org/mwm/current.json` (`261115`, **35** `overviews`, `content_id=prod-scandi-r4`).  
APK: releasetest `versionCode=43`, sideload **not** used.  
Artifacts: device `…/files/overview-e2e/`; host copies under `.tmp-world-mwm-shots/overview-e2e/`.

### Notes from the earlier run

- Removed androidTest stub `app/src/androidTest/.../MwmDataDir.kt` (shadowed production `hasWorldMwm`).
- Added `log::info!(target: "NaviOverview", "skip re-download …")` in `download_one_overview`.

## BAKE

| ID | Status |
|----|--------|
| BAKE | **Verify after the 2026-12-07 weekly bake** that `overviews` remains in live `mwm/current.json`. |

## JANK profile (SM-P613, no overviews)

Earlier ~50% jank came from a harness that hammered `am start` camera zoom
changes (animated camera moves). Attribution from that run:

| gfxinfo bucket | Count (intent-zoom harness) |
|----------------|-----------------------------|
| Slow issue draw commands | ≈ all janky frames |
| Slow UI thread | near zero |
| Slow bitmap uploads | 0 |

That points at **RenderThread / GPU draw-command issue**, not tile decode on
the UI thread and not bitmap upload. With GPS follow held off and **pan-only**
at fixed z7 / z8 / z9, jank dropped to **~0%** (p50 ≈ 8–16 ms). Intent zoom
churn still reproduces high jank — that is camera-animation / input latency,
not steady-state overview drawing.

**Branch call:** do **not** fix inside `feat/navi-overview-client`. If product
still wants lower jank during animated zoom/camera, open a dedicated perf
branch. Update `world-mwm-perf-smp613.md` after that work.
