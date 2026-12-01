//! Geographic neighbour overview targets from CoMaps leaf border rects.
//!
//! For each installed leaf, also keep overview MWMs for catalog regions whose
//! packed_polygons limit rect intersects the installed leaf rect expanded by a
//! configurable buffer (default 150 km). Neighbours never trigger leaf downloads.

use std::collections::BTreeSet;
use std::path::{Path, PathBuf};
use std::sync::OnceLock;

use super::packed_polygons::{load_leaf_rects, LeafRect};
use super::storage::{is_overview_country_id, MwmPaths};

/// Default neighbour buffer around installed leaf borders.
pub const DEFAULT_NEIGHBOUR_BUFFER_KM: f64 = 150.0;

const BUFFER_ENV: &str = "NAVI_OVERVIEW_NEIGHBOUR_BUFFER_KM";

/// Resolve buffer metres from env or [DEFAULT_NEIGHBOUR_BUFFER_KM].
pub fn neighbour_buffer_m() -> f64 {
    static CACHED: OnceLock<f64> = OnceLock::new();
    *CACHED.get_or_init(|| {
        std::env::var(BUFFER_ENV)
            .ok()
            .and_then(|s| s.parse::<f64>().ok())
            .filter(|km| km.is_finite() && *km >= 0.0)
            .unwrap_or(DEFAULT_NEIGHBOUR_BUFFER_KM)
            * 1000.0
    })
}

/// Path to `packed_polygons.bin` staged next to World overlays.
pub fn packed_polygons_path(data_dir: &Path) -> PathBuf {
    MwmPaths::new(data_dir).root.join("packed_polygons.bin")
}

/// Installed leaf ids plus geographic neighbours that have an overview in
/// `overview_regions` (typically catalog overview region ids).
///
/// Soft-fails (returns installed only) when polygons are missing or unreadable.
pub fn overview_targets_with_neighbours(
    data_dir: &Path,
    installed_leaf_ids: &[String],
    overview_regions: &BTreeSet<String>,
) -> Vec<String> {
    overview_targets_with_neighbours_buf(
        data_dir,
        installed_leaf_ids,
        overview_regions,
        neighbour_buffer_m(),
    )
}

pub fn overview_targets_with_neighbours_buf(
    data_dir: &Path,
    installed_leaf_ids: &[String],
    overview_regions: &BTreeSet<String>,
    buffer_m: f64,
) -> Vec<String> {
    let mut targets: BTreeSet<String> = installed_leaf_ids
        .iter()
        .filter(|id| !is_overview_country_id(id) && *id != "World" && *id != "WorldCoasts")
        .cloned()
        .collect();

    let poly = packed_polygons_path(data_dir);
    let rects = match load_leaf_rects(&poly) {
        Ok(r) => r,
        Err(e) => {
            log::warn!(
                target: "NaviOverview",
                "neighbour overviews skipped (packed_polygons unavailable at {}: {e})",
                poly.display()
            );
            return targets.into_iter().collect();
        }
    };
    let by_id: std::collections::HashMap<&str, &LeafRect> =
        rects.iter().map(|r| (r.id.as_str(), r)).collect();

    let installed: BTreeSet<&str> = targets.iter().map(|s| s.as_str()).collect();
    let mut neighbour_hits: BTreeSet<String> = BTreeSet::new();

    for id in &installed {
        let Some(src) = by_id.get(id) else {
            continue;
        };
        for cand in overview_regions {
            if installed.contains(cand.as_str()) || targets.contains(cand) {
                continue;
            }
            let Some(other) = by_id.get(cand.as_str()) else {
                continue;
            };
            if src.intersects_expanded(other, buffer_m) {
                neighbour_hits.insert(cand.clone());
                log::info!(
                    target: "NaviOverview",
                    "neighbour overview region={} because installed={} buffer_m={buffer_m:.0}",
                    cand,
                    id
                );
            }
        }
    }
    targets.extend(neighbour_hits);
    targets.into_iter().collect()
}

/// Pure helper for tests: neighbours of `installed` among `all` rects.
pub fn neighbour_ids_for_installed(
    all: &[LeafRect],
    installed: &BTreeSet<String>,
    buffer_m: f64,
) -> BTreeSet<String> {
    let by_id: std::collections::HashMap<&str, &LeafRect> =
        all.iter().map(|r| (r.id.as_str(), r)).collect();
    let mut out = BTreeSet::new();
    for id in installed {
        let Some(src) = by_id.get(id.as_str()) else {
            continue;
        };
        for other in all {
            if installed.contains(&other.id) {
                continue;
            }
            if other.id.starts_with("World") {
                continue;
            }
            if src.intersects_expanded(other, buffer_m) {
                out.insert(other.id.clone());
            }
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::super::packed_polygons::load_leaf_rects;
    use super::*;

    fn fixture_path() -> Option<std::path::PathBuf> {
        let p = Path::new(env!("CARGO_MANIFEST_DIR"))
            .join("../third_party/comaps/data/packed_polygons.bin");
        p.is_file().then_some(p)
    }

    #[test]
    fn norway_pulls_swedish_border_within_150km() {
        let Some(path) = fixture_path() else {
            eprintln!("skip: packed_polygons.bin not vendored");
            return;
        };
        let rects = load_leaf_rects(&path).unwrap();
        let norway: BTreeSet<String> = rects
            .iter()
            .filter(|r| r.id.starts_with("Norway_"))
            .map(|r| r.id.clone())
            .collect();
        let neigh = neighbour_ids_for_installed(&rects, &norway, 150_000.0);
        assert!(
            neigh.contains("Sweden_Bergslagen"),
            "expected Bergslagen neighbour, got {neigh:?}"
        );
        assert!(neigh.contains("Sweden_Vastra Gotaland"));
        assert!(neigh.contains("Finland_Northern Finland"));
        assert!(
            !neigh.contains("Sweden_Stockholm"),
            "Stockholm should be outside 150km of Norway mainland AABBs"
        );
    }
}
