# 20 test-region place-source fetch + index round-trip

**Result: PASS** (2026-12-17, SM-P613 `R52TB0JQEDE`)

## Client URL behavior

Already uses `/packs/<region>/latest/` first (then flat hardlink sibling, then stamp generation). Does **not** probe retired pack-root `/current.json` for place-source.

- Manifest: `{base}/packs/{region_id}/latest/manifest.json`
- Download: `{base}/packs/{region_id}/latest/{filename}` then `{base}/packs/{region_id}.navi-place-source.osm.pbf`
- Code: `core/src/pack_server/place_source.rs` (`fetch_manifest_json`, `download_place_source`)
- Harness: `navi_place_index_pack_region` + scratch DB under `files/place-source-rt/`

No additional client URL fix was required for this re-verify beyond the branch changes already present (`place_source.rs`, `PlaceIndexBackground.kt`, debug harness in `MainActivity.kt`). UniFFI bindgen was not regenerated for this step.

## On-device round-trip

Real server fetches into scratch DB:

`/data/user/0/no.navi.app/files/place-source-rt/place_index.db`

| Metric | Value |
| --- | --- |
| Regions attempted | 20 / 20 live place-source regions |
| `PlaceIndexBg` PASS + `source=place-source` | 20 / 20 |
| DB `name_index_build.index_source='place-source'` | **20** |
| `current.json` probes in RT logs | **0** |
| All download URLs | `https://navigate-me.duckdns.org/packs/<region>/latest/*.navi-place-source.osm.pbf` |

### Example log lines

```
place-source downloaded from https://navigate-me.duckdns.org/packs/europe/sweden/halland/latest/europe_sweden_halland-latest.navi-place-source.osm.pbf (724128 bytes)
PlaceIndexBg: finished ... report=PASS
PlaceIndexBg: region_id=europe/sweden/halland
PlaceIndexBg: source=place-source
PlaceIndexBg: action=built
PlaceIndexBg: indexed=33458
IdlePackJobs: debug place-source done region=europe/sweden/halland ...
```

### Per-region (indexed counts)

CSV: `place-source-20-rt.csv`

| region_id | indexed | download_bytes |
| --- | ---: | ---: |
| europe/sweden/halland | 33458 | 724128 |
| europe/sweden/jamtland | 35958 | 857244 |
| europe/sweden/vasterbotten | 40695 | 1044108 |
| europe/sweden/vasternorrland | 56048 | 1176373 |
| europe/sweden/gavleborg | 71624 | 1214094 |
| europe/sweden/varmland | 53164 | 1222882 |
| europe/sweden/norrbotten | 42675 | 1245118 |
| europe/sweden/dalarna | 53647 | 1466265 |
| europe/norway/hedmark | 197105 | 3292558 |
| europe/norway/sorlandet | 235092 | 3638096 |
| europe/sweden/skane | 215446 | 4003046 |
| europe/sweden/vastra_gotaland | 280058 | 5148911 |
| europe/norway/trondelag | 328650 | 5217243 |
| europe/norway/nord-norge | 415647 | 7247674 |
| europe/germany/hamburg | 339046 | 7892693 |
| europe/norway/vestlandet | 791498 | 12157824 |
| europe/germany/mecklenburg-vorpommern | 576511 | 13596009 |
| europe/germany/schleswig-holstein | 836790 | 19727325 |
| europe/norway/ostlandet | 1489493 | 22442443 |
| europe/germany/niedersachsen | 2913381 | 64372861 |

Indexed sum across 20 regions: 9_005_986 name entries.
