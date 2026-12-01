//! `navi-mwm-catalog/v2` parser.

use std::collections::BTreeMap;

use serde::{Deserialize, Serialize};
use thiserror::Error;

/// Normative schema id.
pub const SCHEMA_V2: &str = "navi-mwm-catalog/v2";

/// Live release `261105` ships 224 country groups with 1159 routable leaves
/// (World + WorldCoasts are non-routable overlays).
pub const COUNTRY_GROUPS_ROUTABLE_TARGET: usize = 1159;

#[derive(Debug, Error)]
pub enum CatalogError {
    #[error("catalog json: {0}")]
    Json(#[from] serde_json::Error),
    #[error("unsupported catalog schema {0:?}; update the app")]
    UnsupportedSchema(String),
    #[error("catalog missing required field: {0}")]
    Missing(&'static str),
}

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct MwmCatalog {
    pub schema: String,
    pub mode: String,
    pub version: String,
    pub comaps: ComapsMeta,
    #[serde(default)]
    pub generator: Option<serde_json::Value>,
    #[serde(default)]
    pub limitation: Option<String>,
    pub leaves: Vec<CatalogLeaf>,
    #[serde(default)]
    pub region_to_leaves: BTreeMap<String, Vec<String>>,
    #[serde(default)]
    pub shared_leaves: BTreeMap<String, Vec<String>>,
    #[serde(default)]
    pub country_groups: Vec<CountryGroup>,
    #[serde(default)]
    pub country_groups_url: Option<String>,
    #[serde(default)]
    pub display_name_overrides: DisplayNameOverrides,
    #[serde(default)]
    pub region_migration_url: Option<String>,
    #[serde(default)]
    pub world_leaf_count: Option<u64>,
    #[serde(default)]
    pub elevation_policy_version: Option<u32>,
    #[serde(default)]
    pub non_routable_leaves: Vec<String>,
    /// Optional low-zoom overview MWMs (`NaviOverview-<region>.mwm`). Absent on older catalogs.
    #[serde(default)]
    pub overviews: Vec<CatalogOverview>,
}

/// One region overview MWM published beside the leaf set (geometry for scales 7–9).
///
/// Verified with catalog SHA-256 only — never against `countries.txt` SHA-1.
#[derive(Debug, Clone, Deserialize, Serialize, PartialEq, Eq)]
pub struct CatalogOverview {
    /// Matches a leaf region id (e.g. `Norway_Oppland`).
    pub region: String,
    /// File basename, typically `NaviOverview-<region>.mwm`.
    pub file: String,
    /// Path under `/mwm/` on navi-server (e.g. `261105/overviews/NaviOverview-Norway_Oppland.mwm`).
    pub url: String,
    pub bytes: u64,
    pub sha256: String,
    /// Draw scale range advertised by the publisher (usually `[7, 9]`).
    #[serde(default)]
    pub scales: Vec<u32>,
    /// Stable content fingerprint; skip re-download when unchanged on disk.
    pub content_id: String,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct ComapsMeta {
    pub map_series: String,
    pub release_version: u64,
    pub countries_txt_sha256: String,
    pub countries_txt_bytes: u64,
    #[serde(default)]
    pub countries_txt_sig_verified: Option<bool>,
    #[serde(default)]
    pub countries_txt_sig_sha256: Option<String>,
    pub countries_txt_pubkey_hex: String,
    pub metaserver_url: String,
    #[serde(default)]
    pub maps_json_url: Option<String>,
    #[serde(default)]
    pub note: Option<String>,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct CatalogLeaf {
    pub id: String,
    #[serde(default)]
    pub sidecar_url: Option<String>,
    #[serde(default)]
    pub sidecar_bytes: Option<u64>,
    #[serde(default)]
    pub sidecar_sha256: Option<String>,
    #[serde(default)]
    pub comaps_file: Option<String>,
    #[serde(default)]
    pub comaps_bytes: Option<u64>,
    #[serde(default)]
    pub comaps_sha1_base64: Option<String>,
    #[serde(default)]
    pub mwm_bytes: Option<u64>,
    #[serde(default)]
    pub mwm_sha256: Option<String>,
    #[serde(default)]
    pub mwm_fingerprint: Option<MwmFingerprint>,
    #[serde(default)]
    pub shared: bool,
    #[serde(default)]
    pub shared_with_regions: Vec<String>,
    #[serde(default)]
    pub no_sidecar: bool,
    #[serde(default)]
    pub elevation_policy_version: Option<u32>,
    /// Per-leaf vehicle_limits match coverage (optional until world publish).
    #[serde(default)]
    pub vehicle_limits_coverage: Option<VehicleLimitsCoverageCatalog>,
}

/// Catalog copy of the sidecar VL01 coverage header.
#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct VehicleLimitsCoverageCatalog {
    #[serde(default)]
    pub tagged_ways: u32,
    #[serde(default)]
    pub matched_ways: u32,
    #[serde(default)]
    pub match_rate: f64,
    #[serde(default)]
    pub non_numeric_no_limit: u32,
    #[serde(default)]
    pub unknown_value: u32,
    #[serde(default)]
    pub osm_data_date: String,
    #[serde(default)]
    pub map_release: String,
}

impl VehicleLimitsCoverageCatalog {
    pub fn meets_threshold(&self, threshold: f64) -> bool {
        self.match_rate + f64::EPSILON >= threshold
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Deserialize, Serialize)]
pub struct MwmFingerprint {
    pub size: u64,
    pub sha256: String,
}

#[derive(Debug, Clone, Deserialize, Serialize, Default)]
pub struct DisplayNameOverrides {
    #[serde(default)]
    pub leaves: BTreeMap<String, DisplayNameOverride>,
    #[serde(default)]
    pub likely_outdated_elsewhere: Vec<serde_json::Value>,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct DisplayNameOverride {
    pub display_name: String,
    #[serde(default)]
    pub note: Option<String>,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct CountryGroup {
    pub id: String,
    #[serde(default)]
    pub display_name: Option<String>,
    #[serde(default)]
    pub parent_groups: Vec<String>,
    #[serde(default)]
    pub leaf_count: Option<u64>,
    #[serde(default)]
    pub leaves: Vec<CountryGroupLeaf>,
    #[serde(default)]
    pub subgroups: Vec<CountryGroup>,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct CountryGroupLeaf {
    pub id: String,
    #[serde(default)]
    pub display_name: Option<String>,
    #[serde(default)]
    pub comaps_display_name: Option<String>,
    #[serde(default)]
    pub display_name_overridden: Option<bool>,
    #[serde(default)]
    pub comaps_bytes: Option<u64>,
    #[serde(default)]
    pub mwm_bytes: Option<u64>,
    #[serde(default)]
    pub sidecar_bytes: Option<u64>,
    #[serde(default)]
    pub total_bytes: Option<u64>,
}

impl CatalogLeaf {
    pub fn expects_sidecar(&self) -> bool {
        !self.no_sidecar
    }

    pub fn fingerprint(&self) -> Option<MwmFingerprint> {
        if let Some(fp) = &self.mwm_fingerprint {
            return Some(fp.clone());
        }
        match (self.mwm_bytes, self.mwm_sha256.as_ref()) {
            (Some(size), Some(sha256)) => Some(MwmFingerprint {
                size,
                sha256: sha256.clone(),
            }),
            _ => None,
        }
    }

    pub fn comaps_file_name(&self) -> String {
        self.comaps_file
            .clone()
            .unwrap_or_else(|| format!("{}.mwm", self.id))
    }
}

impl MwmCatalog {
    pub fn validate_schema(&self) -> Result<(), CatalogError> {
        if self.schema != SCHEMA_V2 {
            return Err(CatalogError::UnsupportedSchema(self.schema.clone()));
        }
        if self.version.is_empty() {
            return Err(CatalogError::Missing("version"));
        }
        if self.comaps.metaserver_url.is_empty() {
            return Err(CatalogError::Missing("comaps.metaserver_url"));
        }
        Ok(())
    }

    pub fn leaf(&self, id: &str) -> Option<&CatalogLeaf> {
        self.leaves.iter().find(|l| l.id == id)
    }

    /// Overview entry whose `region` equals `region_id`, if the catalog publishes one.
    pub fn overview_for_region(&self, region_id: &str) -> Option<&CatalogOverview> {
        self.overviews.iter().find(|o| o.region == region_id)
    }

    pub fn leaves_for_bake_id(&self, bake_id: &str) -> Option<&[String]> {
        self.region_to_leaves.get(bake_id).map(|v| v.as_slice())
    }

    /// Leaves to download for a bake id. Drops maps from another country
    /// (`Denmark_*` under `europe_norway_ostlandet`). Raw `region_to_leaves`
    /// is unchanged. If nothing matches, the original list is returned.
    pub fn install_leaves_for_bake_id(&self, bake_id: &str) -> Option<Vec<String>> {
        self.leaves_for_bake_id(bake_id)
            .map(|leaves| install_leaves_for_region(bake_id, leaves))
    }

    /// Unique leaf ids listed under `country_groups` (routable UI leaves).
    pub fn country_group_leaf_ids(&self) -> Vec<String> {
        let mut out = Vec::new();
        let mut seen = std::collections::BTreeSet::new();
        fn walk(
            groups: &[CountryGroup],
            out: &mut Vec<String>,
            seen: &mut std::collections::BTreeSet<String>,
        ) {
            for g in groups {
                for leaf in &g.leaves {
                    if seen.insert(leaf.id.clone()) {
                        out.push(leaf.id.clone());
                    }
                }
                walk(&g.subgroups, out, seen);
            }
        }
        walk(&self.country_groups, &mut out, &mut seen);
        out
    }
}

/// Country token of a Geofabrik bake id or path (`europe_norway_ostlandet`
/// or `europe/norway/ostlandet` → `norway`).
fn region_country_token(region_id: &str) -> Option<&str> {
    let id = region_id.trim().trim_matches('/');
    let rest = id
        .strip_prefix("europe_")
        .or_else(|| id.strip_prefix("europe/"))?;
    let token = rest.split(['_', '/']).next().filter(|t| !t.is_empty())?;
    Some(token)
}

fn leaf_is_country(leaf_id: &str, country_token: &str) -> bool {
    let prefix = leaf_id.split('_').next().unwrap_or("");
    prefix.eq_ignore_ascii_case(country_token)
}

/// Keep leaves whose id country matches the region (`Norway_*` for Østlandet).
/// Foreign overlap rows in the published catalog (Denmark, Sweden, …) are
/// dropped. An empty match returns [leaves] so unusual prefixes stay usable.
pub fn install_leaves_for_region(region_id: &str, leaves: &[String]) -> Vec<String> {
    let Some(token) = region_country_token(region_id) else {
        return leaves.to_vec();
    };
    let kept: Vec<String> = leaves
        .iter()
        .filter(|leaf| leaf_is_country(leaf, token))
        .cloned()
        .collect();
    if kept.is_empty() {
        leaves.to_vec()
    } else {
        kept
    }
}

/// Parse and schema-check a catalog JSON body.
pub fn parse_catalog_json(text: &str) -> Result<MwmCatalog, CatalogError> {
    let catalog: MwmCatalog = serde_json::from_str(text)?;
    catalog.validate_schema()?;
    Ok(catalog)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn example_json() -> &'static str {
        include_str!("../../tests/fixtures/mwm/catalog-v2.example.json")
    }

    #[test]
    fn parses_docs_example() {
        let c = parse_catalog_json(example_json()).expect("example catalog");
        assert_eq!(c.schema, SCHEMA_V2);
        assert_eq!(c.version, "261105");
        assert_eq!(c.mode, "comaps-release");
        assert_eq!(c.comaps.release_version, 261105);
        assert_eq!(c.leaves.len(), 2);
        let hedmark = c.leaf("Norway_Hedmark").expect("Hedmark");
        assert!(!hedmark.no_sidecar);
        assert_eq!(hedmark.sidecar_bytes, Some(261797));
        let fp = hedmark.fingerprint().expect("fp");
        assert_eq!(fp.size, 102194292);
        assert!(c.region_to_leaves.contains_key("europe_norway_ostlandet"));
        assert_eq!(
            c.shared_leaves.get("Norway_Southern").map(|v| v.len()),
            Some(2)
        );
        assert_eq!(c.country_groups.len(), 1);
        assert_eq!(c.country_group_leaf_ids().len(), 2);
        assert!(c
            .display_name_overrides
            .leaves
            .contains_key("Norway_Hedmark"));
        let install = c
            .install_leaves_for_bake_id("europe_norway_ostlandet")
            .expect("ostlandet");
        assert!(install.iter().all(|id| id.starts_with("Norway_")));
        assert_eq!(
            c.non_routable_leaves,
            vec!["World".to_string(), "WorldCoasts".to_string()]
        );
    }

    #[test]
    fn ostlandet_install_drops_denmark_and_sweden() {
        let raw = vec![
            "Norway_Hedmark".to_string(),
            "Norway_Oppland".to_string(),
            "Denmark_North Denmark Region".to_string(),
            "Sweden_Bergslagen".to_string(),
            "Sweden_Vastra Gotaland".to_string(),
            "Norway_Southern".to_string(),
        ];
        let kept = install_leaves_for_region("europe_norway_ostlandet", &raw);
        assert_eq!(
            kept,
            vec![
                "Norway_Hedmark".to_string(),
                "Norway_Oppland".to_string(),
                "Norway_Southern".to_string(),
            ]
        );
        let sor = install_leaves_for_region(
            "europe/norway/sorlandet",
            &[
                "Norway_Southern".into(),
                "Denmark_North Denmark Region".into(),
                "Norway_Rogaland".into(),
            ],
        );
        assert_eq!(
            sor,
            vec!["Norway_Southern".to_string(), "Norway_Rogaland".to_string()]
        );
    }

    #[test]
    fn rejects_unknown_schema() {
        let bad = example_json().replacen(SCHEMA_V2, "navi-mwm-catalog/v999", 1);
        let err = parse_catalog_json(&bad).unwrap_err();
        assert!(matches!(err, CatalogError::UnsupportedSchema(_)));
    }

    #[test]
    fn parses_catalog_without_overviews() {
        let c = parse_catalog_json(example_json()).expect("example catalog");
        assert!(c.overviews.is_empty());
        assert!(c.overview_for_region("Norway_Hedmark").is_none());
    }

    #[test]
    fn parses_optional_overviews_array() {
        let mut value: serde_json::Value = serde_json::from_str(example_json()).unwrap();
        value["overviews"] = serde_json::json!([{
            "region": "Norway_Oppland",
            "file": "NaviOverview-Norway_Oppland.mwm",
            "url": "261105/overviews/NaviOverview-Norway_Oppland.mwm",
            "bytes": 12,
            "sha256": "aa".repeat(32),
            "scales": [7, 9],
            "content_id": "ov-oppland-1"
        }]);
        let c = parse_catalog_json(&value.to_string()).expect("catalog with overviews");
        assert_eq!(c.overviews.len(), 1);
        let ov = c.overview_for_region("Norway_Oppland").expect("overview");
        assert_eq!(ov.content_id, "ov-oppland-1");
        assert_eq!(ov.scales, vec![7, 9]);
        assert_eq!(ov.file, "NaviOverview-Norway_Oppland.mwm");
    }
}
