# NaviOverview open items (`feat/navi-overview-client`)

| ID | Item | Status |
|----|------|--------|
| E2E | End-to-end on SM-P613 with live Scandinavia `overviews[]` (fresh download, content_id skip, delete, old catalog, Gjendebu/Oslo/Dalarna shots); sideload disabled | **Resolved** (2026-12-01) |
| NEIGH | Geographic neighbour overviews (150 km packed_polygons buffer) | **Resolved** (2026-12-01) |
| ROUTE | Oslo→Stockholm missing-maps prompt; no `NaviOverview-*` | **Resolved** (2026-12-01) |
| NEWVER | New CoMaps release: overviews moved / content_id reuse; old release cleanup | **Resolved** (2026-12-01) — simulated + live 261115→261122 |
| BAKE | Server weekly bake keeps `overviews` in `current.json` | **Resolved** (2026-12-01) — live bake carried overviews (`261122`, 35, `prod-scandi-r4`); 2026-12-07 weekly bake is confirmation only |
| JANK | Baseline z7–z9 gfxinfo jank (~50% in earlier harness) | **Deferred** — animated zoom/camera jank; pursue on a dedicated perf branch if product still wants it |
| APK | Releasetest APK with 0018–0020 + Framework-only register + leaf scrub | **Resolved** (shipped with `0.5.12-beta` / versionCode 47) |
| HOST | CoMaps host `indexer_tests --filter=NaviOverview` green after 0020 | **Resolved** (3/3 pass) |
| RUST | `cargo test -p driver-break-core --lib mwm::` | **Resolved** (107/107; move-reuse test included) |
| ATEST | Connected Mwm/overview/storage subset on SM-P613 | **Resolved** — neighbour / NEWVER / live version-switch / Phase3+BreakPois clean pass |
| P3BP | Clean-install Phase3 + BreakPois vs base | **Resolved** (2026-12-01) — tip and base both Pass/Pass |
| MERGE | Push / PR / merge to `dev` and `main` | **Resolved** — merge with `0.5.12-beta` (versionCode 47); see `docs/notes/world-mwm-pr.md` |

## Production same-`content_id` overview path

On a CoMaps version change, `download_one_overview` / `try_reuse_overview_from_prior`:

1. If the new release/staging already has matching `content_id` + sha → **skip** (no network).
2. Else scan other `releases/*` for a matching overview → **`fs::rename` (move)** `.mwm` + meta into the new tree.
3. If rename fails (cross-device) → **byte copy** only.
4. Never re-download when a matching prior file exists.

Live SM-P613 261115→261122 (no proxy): `overview_bytes_downloaded=0`, same inode
(`93835`), prior overview path gone after reuse, `261115` removed via
`mwmStorageDeleteOldReleases`. Shot:
`.tmp-world-mwm-shots/overview-e2e/gjendebu_z9_after_version_switch.png`.

## NEIGH (resolved)

Neighbour overviews from packed_polygons INFO AABBs + 150 km buffer; never leaf
rows; Norway-only E2E + delete prune + Gjendebu z7 with/without neighbours done.

## NEWVER (resolved)

Proxy simulation (`same_cid` / `new_cid`) and live bake switch both done. See
production path above.

## P3BP (resolved)

| Ref | Phase3 | BreakPois |
|-----|--------|-----------|
| (a) `feat/navi-overview-client` | Pass | Pass (`MwmDataDir.mwmRoot`) |
| (b) `cursor/overview-zoom-terrain-1343` | Pass | Pass |

## BAKE (resolved)

Live `current.json` is `261122` with **35** overviews and `content_id=prod-scandi-r4`
(carried from `261115`). Next weekly bake (2026-12-07) is confirmation only.

## JANK (deferred)

Intent-zoom harness attributed jank to RenderThread draw commands; pan-only at
fixed z7–z9 ≈ 0%. Do not fix inside this branch.

## PR draft

See `docs/notes/world-mwm-pr.md` (not opened / not pushed).
