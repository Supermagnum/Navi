# Overview registration: DataSource-only (no Storage)

## Current path

Overviews live only under `releases/{ver}/overviews/` and are registered with
`Framework::RegisterMap` via `NaviDrape.nativeRegisterOverviews` (patch **0019**).
They never enter Storage's country tree.

- Catalog download writes `overviews/` + `.meta.json` (`content_id` skip).
- Startup scrub removes any legacy `leaves/NaviOverview-*` files/hardlinks and
  logs the count (`OverviewSideload.scrubLegacyOverviewLeaves`).
- Sideload from the app files dir is **debug / releasetest only**.

## Why Storage soft-fail (old 0017) was removed

Early trial builds hardlinked `NaviOverview-*.mwm` into `leaves/` so
`Storage::RegisterLocalFile` would discover them. That required soft-failing
`GetCountryFile` / `GetParentIdFor` for ids absent from `countries.txt`, and
risked leaking overviews into downloader lists, update counts, delete prompts,
missing-maps UI, and disk-usage rows.

With Framework-only registration and the startup scrub, patch **0017** is no
longer needed and has been dropped from `patches/comaps/series`.

## Surfaces that must never list `NaviOverview-*`

| Surface | How it stays clean |
|---------|--------------------|
| Downloader / country list / search | Not in `countries.txt`; scrubbed from `leaves/`; `is_overview_country_id` filter |
| Update / outdated counts | Catalog / Storage nodes only; overviews are not Storage nodes |
| Delete flows | No separate delete row; removed with the region leaf |
| Routing "missing maps" | Uses leaf coverage from Storage / catalog, not DataSource WORLD handles |
| Disk-usage figures | No separate row; overview bytes are folded into the parent leaf total |

Rust coverage: `scrub_removes_legacy_overview_leaves_only`,
`overview_stays_out_of_leaves_and_installed_list`,
`overview_never_listed_and_deletes_with_leaf`, `sideload_writes_overviews_only`.
