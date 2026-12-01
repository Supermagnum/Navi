# NaviOverview open items (`feat/navi-overview-client`)

Nothing from this branch goes to `dev` until every item below is resolved or
explicitly deferred with owner approval.

| ID | Item | Status |
|----|------|--------|
| E2E | End-to-end on SM-P613 with live Scandinavia `overviews[]` (fresh download, content_id skip, delete, old catalog, Gjendebu z7/z9/z10 shots); sideload disabled | **Waiting** on navi-server publish (“Scandinavia overviews live”) |
| JANK | Baseline z7–z9 gfxinfo jank (~50% in earlier harness) | **Profiled** — see below; **own branch** if still pursued as product work |
| APK | Releasetest APK rebuilt with 0018–0020 + Framework-only register + leaf scrub (device still on pre-wrap-up build for drawing) | **Open** — needed before E2E / merge confidence on device |
| HOST | CoMaps host `indexer_tests --filter=NaviOverview` green after 0020 | **Done** (3/3 pass; commands in session report) |
| RUST | `cargo test -p driver-break-core --lib mwm::` | **Done** (103/103 pass) |
| MERGE | Push / PR / merge to `dev` | **Blocked** until E2E + remaining opens cleared |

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
branch (drape camera path / dual MapLibre+drape compositing). Update
`world-mwm-perf-smp613.md` after that work.

## E2E checklist (run when live)

1. Fresh install / clear overviews; download Norway; confirm overview (+ neighbours) under `releases/{ver}/overviews/`, SHA-256 OK.
2. Relaunch: no re-download (`content_id` unchanged).
3. Delete Norway: overview removed.
4. Catalog without `overviews`: no errors; map unchanged.
5. Screenshots Gjendebu z7 / z9 / z10; sideload disabled.
