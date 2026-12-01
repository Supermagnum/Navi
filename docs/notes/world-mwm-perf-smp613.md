# SM-P613 frame time z7–z9 (with / without 8 overviews)

Device: Samsung SM-P613 (`R52TB0JQEDE`), releasetest, USB powered.
Viewport: Gjendebu ~61.49 N, 8.35 E; contours off; pan swipes + zoom 7→9 via
`navi_camera_*` intents. Metric: `dumpsys gfxinfo` after reset (Choreographer /
UI frame times; includes intent-driven camera animation).

| Condition | Frames | Janky | p50 | p90 | p95 | Missed vsync |
|-----------|--------|-------|-----|-----|-----|--------------|
| No overviews | 359 | 179 (49.9%) | 61 ms | 150 ms | 150 ms | 12 |
| 8× NaviOverview-\* in leaves+overviews | 435 | 192 (44.1%) | 48 ms | 117 ms | 129 ms | 13 |

Reading: loading eight overview MWMs did not regress p50/p90 vs the same
pan/zoom script without them on this pass. Absolute ms are inflated by animated
`am start` camera moves; treat as relative A/B, not steady-state drape FPS.

Note: baseline jank at z7–z9 is already ~50% **without** overviews. Track that
as a separate issue; it is not introduced by NaviOverview.
