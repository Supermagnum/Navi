# Single-world audit (NaviOverview multi-WORLD draw)

NaviOverview-\* MWMs are CoMaps `MwmInfo::WORLD` (scale 0–9) but must not
replace official `World.mwm` for search, localities, or routing.

## Changed for multi-world drawing

| Location | Change | Why |
|----------|--------|-----|
| `DataSource::ForEachInIntervals` | Invoke callback for **every** intersecting WORLD MWM; keep single COASTS slot | Draw official World + each `NaviOverview-*` at z7–z9 |
| `RuleDrawer` | Exempt isolines from `NaviOverview-*` when contours toggle is off | Overview relief is base map, not optional contours |
| `IsolinesManager` | Ignore `NaviOverview-*` in viewport / state | No `isolines_info` must not force NoData / UI change |

## Kept World-only (name == `World`)

| Location | Change | Why |
|----------|--------|-----|
| `indexer::FindWorld` | Prefer country name `World`; fallback only if missing | Search, cities boundaries, cross-border graph |
| `LocalityFinder::UpdateMaps` | Set `m_worldId` only for `World` | Locality geometry |
| `RegionsSparseGraph` | Unchanged (`FindWorld`) | Cross-border routing graph |
| `Storage::IsWorldCountryID` | Unchanged (`starts_with("World")`) | `NaviOverview-*` is not matched |
| RoutesBuilder (patch 0012) | Also skip `NaviOverview-*` | Keep out of `numMwmIds` |
| Navi search shim | Skip registering `NaviOverview-*` | Draw-only |
| `Storage::RegisterLocalFile` (0017) | Skip `GetCountryFile` for non-leaves | Fake overview MWMs |
| `Storage::GetParentIdFor` (0017) | Return empty if absent from tree | Avoid CHECK on overview ids |
| `CategoriesCache::Load` (0018) | No-op without `sdx` | Overview MWMs have no search index |
| `FindWorld` (0016) | Official `World` only (no overview fallback) | Search must not open overview `sdx` |

## Unchanged / not World-MWM

- Official `World.mwm` / `WorldCoasts.mwm` download and root promotion
- `GetMwmsByRect` (countries.txt leaves only; overviews not listed)
- Tint / hillshade (out of scope)
