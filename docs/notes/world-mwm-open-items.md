# NaviOverview open items (`feat/navi-overview-client`)

Nothing from this branch goes to `dev` until every item below is resolved or
explicitly deferred with owner approval.

| ID | Item | Status |
|----|------|--------|
| E2E | End-to-end on SM-P613 with live Scandinavia `overviews[]` (fresh download, content_id skip, delete, old catalog, Gjendebu/Oslo/Dalarna shots); sideload disabled | **Done** (2026-12-01) — see E2E report |
| NEIGH | Geographic neighbour overviews for non-installed adjacent regions | **Gap** — see follow-up (2026-12-01) |
| ROUTE | Oslo→Stockholm missing-maps prompt; no `NaviOverview-*` | **Done** (2026-12-01) — see follow-up |
| NEWVER | New CoMaps release: overviews hardlinked into the new version dir; client switches | **Untested** until next release; owner decides if merge-blocking |
| BAKE | Server weekly bake keeps `overviews` in `current.json` | **Verify after 2026-12-07 bake** |
| JANK | Baseline z7–z9 gfxinfo jank (~50% in earlier harness) | **Profiled** — see below; **own branch** if still pursued as product work |
| APK | Releasetest APK with 0018–0020 + Framework-only register + leaf scrub | **Done** (`versionCode=43`, `0.5.8-beta-releasetest`) |
| HOST | CoMaps host `indexer_tests --filter=NaviOverview` green after 0020 | **Done** (3/3 pass) |
| RUST | `cargo test -p driver-break-core --lib mwm::` | **Done** (103/103 pass) |
| ATEST | androidTest after MwmDataDir stub removal | **Compile/assemble green** (156 sources); see follow-up |
| MERGE | Push / PR / merge to `dev` | **Open** — ask before push/merge; NEIGH gap + NEWVER/BAKE noted |

## E2E report (2026-12-01, SM-P613 `R52TB0JQEDE`)

Catalog: `https://navigate-me.duckdns.org/mwm/current.json` (`261115`, **35** `overviews`, `content_id=prod-scandi-r4`).  
APK: releasetest `versionCode=43`, sideload **not** used.  
Artifacts: device `…/files/overview-e2e/`; host copies under `.tmp-world-mwm-shots/overview-e2e/`.

### 1. Fresh install → Norway (+ neighbour) download

- Installed **14 Norway leaves** + **Sweden_Bergslagen** (Dalarna neighbour) via `mwmInstallLeaves`.
- First cold install: **14** downloaded in ~165 s; later suite runs reused the tree (`already=15` including Bouvet).
- Overviews under `releases/261115/overviews/NaviOverview-*.mwm` (+ `.meta.json`).
- SHA-256 matched catalog for every installed leaf overview (15 files verified in `b_overviews.json`).

### 2. Relaunch / re-install: no re-download

- Second `mwmInstallLeaves`: `downloadedLeaves=0`, `already=15`; overview **mtimes unchanged**.
- Sample log lines (`NaviNative` + harness):

```
I/NaviNative: driver_break_core::mwm::download: skip re-download region=Norway_Oppland content_id=prod-scandi-r4 sha256=40f59ead9eeb58d7…
I/NaviNative: driver_break_core::mwm::download: skip re-download region=Sweden_Bergslagen content_id=prod-scandi-r4 sha256=…
I/OverviewLiveE2E: skip re-download file=NaviOverview-Norway_Oppland.mwm bytes=72214 mtime=… content_ids=[prod-scandi-r4]
```

### 3. Delete Norway; neighbour overview kept

- Deleted all `Norway_*` leaves via `mwmStorageDeleteLeaf`.
- `norway_overviews_after=[]`; **`NaviOverview-Sweden_Bergslagen.mwm` kept** (`neighbour_kept=true`).

### 4. Old catalog without `overviews`

- Local proxy `http://127.0.0.1:18080` (`adb reverse`) served stripped `current.json` (no `overviews`).
- Re-install: `ok=true`, overview mtimes unchanged (`before=1` Bergslagen file after Norway delete).

### 5. Screenshots (sideload disabled)

| Shot | Settled cam | Bytes |
|------|-------------|-------|
| Gjendebu z7 | z≈7.91 @ 61.49, 8.35 | 356503 |
| Gjendebu z9 | z=9 | 376093 |
| Gjendebu z10 | z=10 | 367104 |
| Oslo z9 | z=9 @ 59.91, 10.75 | 391544 |
| Dalarna z9 | z=9 @ 60.7, 15.0 | 177925 |

Paths: `.tmp-world-mwm-shots/overview-e2e/{gjendebu_z7,gjendebu_z9,gjendebu_z10,oslo_z9,dalarna_z9}.png`.

### 6. Map check (NaviOverview hidden)

- Storage summary JSON: **no** `NaviOverview` ids/names (overview bytes folded into leaf `mwm_bytes` only).
- CoMaps search query `NaviOverview`: **0 hits**.
- Update offer uses the same summary grouping (no overview rows).
- Routing missing-maps: see follow-up ROUTE (Oslo→Stockholm).

### Notes from the run

- Removed androidTest stub `app/src/androidTest/.../MwmDataDir.kt` (it shadowed production `hasWorldMwm` and crashed drape during shots).
- Added `log::info!(target: "NaviOverview", "skip re-download …")` in `download_one_overview` (surfaces under tag `NaviNative`).

## Follow-up (2026-12-01) — neighbours, routing, androidTest

### NEIGH — geographic neighbour overviews (**gap**)

Clean `pm clear`, installed **only** the 14 Norway leaves (no Sweden). Overviews on disk:

- All 14 `NaviOverview-Norway_*` present.
- **`sweden_overviews_fetched=[]`** — no Swedish border overview (Bergslagen, Västra Götaland, etc.).

**Why:** `install.rs` builds `overview_targets = requested ∪ installed_leaf_ids` and
`download_overviews_for_leaves` only downloads `catalog.overview_for_region(leaf_id)`.
The comment “also_neighbours” means other **already-installed** leaves in the same release,
not geographic adjacency to non-installed regions. No fake Sweden leaf installs were used.

Artifact: `n_neighbours.json` on device / `/tmp` pull from this session.

### ROUTE — Oslo → Stockholm missing-maps (**done**)

Norway installed, Sweden not. Planner + in-app `pendingTripPlan` auto-plan:

- `comaps_route_code=NEED_MORE_MAPS`
- `missing_leaves=Sweden_Stockholm` only — **no `NaviOverview-*`**
- Screenshot: `.tmp-world-mwm-shots/overview-e2e/oslo_stockholm_missing_maps.png`  
  Dialog title “Kart mangler for denne ruten”; body lists **Sweden Stockholm** only
  (location-permission system sheet may overlay; missing-maps text still visible).

### ATEST — stub removal gate

- `./gradlew :app:compileReleasetestAndroidTestKotlin` and `:app:assembleReleasetestAndroidTest`
  succeed with production `MwmDataDir` (156 androidTest sources).
- Remaining callers (`PilgrimLongTrip*`, `HikingLongTrip*`, `OverviewLiveE2e*`) use
  `MwmDataDir.resolve` / `mwmRoot` only — both exist on production.
- Full **connected** run of all UI campaigns was not executed in this pass (multi-hour);
  compile/assemble is the stub-dependency proof.

### NEWVER / BAKE (status only)

| ID | Status |
|----|--------|
| NEWVER | **Untested** until the next CoMaps release publishes a new version dir with overview hardlinks and the client switches. Owner decides whether this blocks merge. |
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
