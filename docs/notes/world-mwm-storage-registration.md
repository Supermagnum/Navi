# Why Storage registration existed (patch 0017) and why we prefer DataSource-only

## Early path (fake country)

Trial builds hardlinked `NaviOverview-*.mwm` into `releases/{ver}/leaves/` so
CoMaps `Storage::RegisterAllLocalFiles` / `RegisterLocalFile` would discover them
the same way as leaf MWMs. That forced two Storage soft-fails (patch **0017**):

1. **`RegisterLocalFile`** — fake ids are absent from `countries.txt`, so
   `GetCountryFile(countryId)` CHECKed / warned on size mismatch. Guarded with
   `IsLeaf(countryId)` before size compare.
2. **`GetParentIdFor`** — `CHECK(!nodes.empty())` aborted when a fake overview id
   was not in the country tree. Softened to return `{}`.

Storage registration also risked leaking overviews into downloader lists, update
counts, delete prompts, missing-maps routing UI, and disk-usage rows.

## Current path (Framework / DataSource only)

Overviews live only under `releases/{ver}/overviews/` and are registered with
`Framework::RegisterMap` via `NaviDrape.nativeRegisterOverviews` (patch **0019**).
They never enter Storage's country tree.

- Catalog download writes `overviews/` + `.meta.json` (`content_id` skip).
- Legacy `leaves/NaviOverview-*` hardlinks are deleted on download / sideload /
  leaf delete.
- **0017 remains** as a safety net if a stale hardlink is still present on disk.
- Sideload from the app files dir is **debug / releasetest only**.

## Surfaces that must never list `NaviOverview-*`

| Surface | How it stays clean |
|---------|--------------------|
| Downloader / country list / search | Not in `countries.txt`; not under `leaves/` scan as an installed leaf (`is_overview_country_id` filter) |
| Update / outdated counts | Catalog / Storage nodes only; overviews are not Storage nodes |
| Delete flows | No separate delete row; removed with the region leaf |
| Routing "missing maps" | Uses leaf coverage from Storage / catalog, not DataSource WORLD handles |
| Disk-usage figures | No separate row; overview bytes are folded into the parent leaf total |

Rust coverage: `overview_stays_out_of_leaves_and_installed_list`,
`overview_never_listed_and_deletes_with_leaf`, `sideload_writes_overviews_only`.
