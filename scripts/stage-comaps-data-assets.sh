#!/usr/bin/env bash
# Stage CoMaps resource data into APK assets (generated at build time from pin).
# Does not commit World.mwm / WorldCoasts.mwm — those are Phase 1 downloads.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PIN_JSON="${ROOT}/third_party/comaps.pin.json"
SRC="${NAVI_COMAPS_SRC:-${ROOT}/third_party/comaps}"
# Prefer a warm local-artifacts cache when the gitignored clone is absent.
if [[ ! -d "$SRC/data" ]]; then
  SHA="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["sha"][:8])' "$PIN_JSON")"
  ALT="/mnt/2e9a1e9f-2097-408c-ab9a-a01b32f11d28/github-projects/Navi-local-artifacts/comaps-${SHA}"
  if [[ -d "$ALT/data" ]]; then
    SRC="$ALT"
  fi
fi
if [[ ! -d "$SRC/data" ]]; then
  "$ROOT/scripts/fetch-comaps.sh"
  SRC="${NAVI_COMAPS_SRC:-${ROOT}/third_party/comaps}"
fi

OUT="${ROOT}/app/src/main/assets/comaps-data"
mkdir -p "$OUT"

# Routing / classificator / country-info minimum (no drape styles required for
# RoutesBuilder headless routing). Keep the list explicit for F-Droid review.
FILES=(
  classificator.txt
  types.txt
  visibility.txt
  countries.txt
  packed_polygons.bin
  categories.txt
  categories_brands.txt
  subtypes.csv
  countries_meta.txt
  colors.txt
  patterns.txt
)

MANIFEST="$OUT/MANIFEST.txt"
: >"$MANIFEST"
echo "# CoMaps resource assets staged from $SRC" >>"$MANIFEST"
echo "# pin=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["sha"])' "$PIN_JSON")" >>"$MANIFEST"
echo "# generated=$(date -u +%Y-%m-%dT%H:%M:%SZ)" >>"$MANIFEST"

total=0
stage_one() {
  local f="$1"
  local src="$SRC/data/$f"
  [[ -f "$src" ]] || { echo "error: missing $src" >&2; exit 1; }
  cp -f "$src" "$OUT/$f"
  local sz
  sz=$(stat -c%s "$OUT/$f")
  total=$((total + sz))
  printf '%s\t%s\n' "$f" "$sz" | tee -a "$MANIFEST"
}

for f in "${FILES[@]}"; do
  stage_one "$f"
done

# Search / CountryInfoGetter locale names (nb + en only — keep APK lean).
for loc in en nb; do
  src_loc="$SRC/data/countries-strings/${loc}.json/localize.json"
  if [[ -f "$src_loc" ]]; then
    mkdir -p "$OUT/countries-strings/${loc}.json"
    cp -f "$src_loc" "$OUT/countries-strings/${loc}.json/localize.json"
    sz=$(stat -c%s "$OUT/countries-strings/${loc}.json/localize.json")
    total=$((total + sz))
    printf 'countries-strings/%s.json/localize.json\t%s\n' "$loc" "$sz" | tee -a "$MANIFEST"
  fi
done

# RoutesBuilder / map style reader pulls vehicle-specific drules at init
# (e.g. drules_proto_walking_light.bin). Bundle the full proto set from pin.
shopt -s nullglob
for src in "$SRC/data"/drules_proto*.bin; do
  stage_one "$(basename "$src")"
done
shopt -u nullglob

# Navi overview-isoline style overlay (patch 0015): replace default light/dark
# bins after staging so APK assets match MapCSS without regenerating all styles.
DRULES_OVERVIEW="${ROOT}/patches/comaps/drules-overview"
if [[ -d "$DRULES_OVERVIEW" ]]; then
  for f in drules_proto_default_light.bin drules_proto_default_dark.bin; do
    if [[ -f "$DRULES_OVERVIEW/$f" ]]; then
      cp -f "$DRULES_OVERVIEW/$f" "$OUT/$f"
      cp -f "$DRULES_OVERVIEW/$f" "$SRC/data/$f"
      sz=$(stat -c%s "$OUT/$f")
      printf 'OVERLAY\t%s\t%s\n' "$f" "$sz" | tee -a "$MANIFEST"
    fi
  done
fi

printf 'TOTAL_BYTES\t%s\n' "$total" | tee -a "$MANIFEST"
echo "Staged CoMaps data assets under $OUT ($total bytes)"
