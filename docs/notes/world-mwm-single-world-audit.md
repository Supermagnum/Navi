# Single-world audit (NaviOverview multi-WORLD draw)

NaviOverview-\* MWMs are CoMaps `MwmInfo::WORLD` (scale 0–9) but must not
replace official `World.mwm` for search, localities, or routing.

Status key: **fixed** (code changed for multi-world), **safe as is** (already
World-name or section-gated), **n/a** (not about MWM World type).

## Drawing / isolines

| Location | Status | Notes |
|----------|--------|-------|
| `DataSource::ForEachInIntervals` | fixed | Every intersecting WORLD MWM; single COASTS slot (0016) |
| `RuleDrawer` isolines toggle | fixed | Exempt `NaviOverview-*` when contours off (0016 / 0015) |
| `IsolinesManager` viewport / NoData | fixed | Ignore overview ids so missing `isolines_info` does not force NoData |

## Search / localities

| Location | Status | Notes |
|----------|--------|-------|
| `indexer::FindWorld` | fixed | Official name `World` only; never fall back to overview (0016) |
| `LocalityFinder::UpdateMaps` | fixed | `m_worldId` only when name == `World` (0016) |
| `search::Geocoder` (`FindWorld`, WORLD branches) | safe as is | Uses `FindWorld` / treats any WORLD as city-scale; overviews lack `sdx` |
| `CategoriesCache::Load` | fixed | Skip when `!HasSearchIndex()` (0018) |
| `CitiesBoundariesTable` | safe as is | `FindWorld` only |
| `feature_to_osm` / cities helpers | safe as is | `FindWorld` only |
| Navi search shim (`navi_comaps.cpp`) | fixed | Skips registering `NaviOverview-*` for search |

## Routing / graphs

| Location | Status | Notes |
|----------|--------|-------|
| `DeserializeIndexGraph` / `NumRoads` | fixed | Skip if `!IsExist(ROUTING_FILE_TAG)` (0018) |
| `RegionsSparseGraph` | safe as is | `FindWorld` + `ROUTING_WORLD_FILE_TAG` IsExist |
| `CrossMwmGraph` | safe as is | `GetSectionStatus` / NoSection; overviews not in Storage numMwmIds |
| RoutesBuilder `numMwmIds` (0012) | fixed | Skip `World` / `WorldCoasts` / `NaviOverview-*` |
| Transit / restriction / maxspeeds loaders | safe as is | Already `IsExist` gated |
| Traffic (`traffic_info`) | n/a | No World-type assumption; keys section gated |

## Storage / platform

| Location | Status | Notes |
|----------|--------|-------|
| `Storage::IsWorldCountryID` | safe as is | `starts_with("World")` — overviews do not match |
| Legacy `leaves/NaviOverview-*` scrub | fixed | Startup deletes hardlinks before Storage rescan (0017 dropped) |
| Overview registration (0019) | fixed | `Framework::RegisterMap` only; no Storage |
| Multi-world helpers + gtests (0020) | fixed | `SelectMwmsForIntervals` / `FindWorldInfo` / `ShouldDrawIsoline` |
| `local_country_file_utils` World at root | n/a | Official World / WorldCoasts layout only |
| `GetMwmsByRect` / countries.txt | safe as is | Overviews not listed as leaves |

## Unchanged product surfaces

- Official `World.mwm` / `WorldCoasts.mwm` download and root promotion
- Tint / hillshade (out of scope)
- Catalog without `overviews` key → download path is a no-op
