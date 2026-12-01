//! Polite MWM + sidecar downloads (resume, backoff, mirror failover).

use std::collections::BTreeSet;
use std::fs;
use std::path::{Path, PathBuf};
use std::thread;
use std::time::Duration;

use reqwest::header::{HeaderMap, HeaderValue, USER_AGENT};
use thiserror::Error;

use super::catalog::{CatalogLeaf, CatalogOverview, MwmCatalog};
use super::checksum::{verify_path_sha1_base64, verify_path_sha256, ChecksumError};
use super::comaps::{percent_encode_leaf_id, ComapsDiscovery, CountriesTxt};
use super::fingerprint::{
    check_local_mwm_fingerprint, FingerprintStatus, FINGERPRINT_USER_WARNING,
};
use super::flag::mwm_client_enabled;
use super::overview_neighbours::overview_targets_with_neighbours;
use super::release::{begin_staging, mark_staging_complete, ReleaseSwitchError};
use super::storage::{
    attribution_json_path, attribution_md_path, catalog_snapshot_path, leaf_mwm_path,
    leaf_sidecar_path, overview_leaf_link_path, overview_meta_path, overview_mwm_path, MwmPaths,
    OVERVIEW_FILE_PREFIX,
};
use crate::download::http::{
    progress_label_for_resume, stream_get_to_file_blocking, StreamDownloadOpts, DEFAULT_RETRIES,
};
use crate::pack_server::{http_get_bytes, http_get_text, PackServerError};

/// Identify Navi to CoMaps mirrors / navi-server.
pub const NAVI_MWM_USER_AGENT: &str =
    "Navi/0.1.0 (+https://github.com/Supermagnum/Navi; contact=https://github.com/Supermagnum/Navi/issues)";

/// Error text of a download stopped by the cancel flag (pause); the staging tree is kept.
pub const CANCELLED: &str = "cancelled";

/// Max concurrent MWM downloads (navi-server uses 2).
pub const DEFAULT_MWM_CONCURRENCY: usize = 2;

#[derive(Debug, Error)]
pub enum MwmDownloadError {
    #[error("mwm client feature flag is off")]
    Disabled,
    #[error("http: {0}")]
    Http(#[from] PackServerError),
    #[error("checksum: {0}")]
    Checksum(#[from] ChecksumError),
    #[error("io: {0}")]
    Io(#[from] std::io::Error),
    #[error("release: {0}")]
    Release(#[from] ReleaseSwitchError),
    #[error("download failed: {0}")]
    Other(String),
    #[error("leaf {0} missing from catalog")]
    MissingLeaf(String),
    #[error("leaf {0} missing from countries.txt")]
    MissingCountriesLeaf(String),
}

#[derive(Debug, Clone, Default)]
pub struct DownloadProgress {
    pub completed_leaves: usize,
    pub total_leaves: usize,
    pub current_label: String,
}

#[derive(Debug, Clone)]
pub struct DownloadPlan {
    pub version: String,
    pub leaf_ids: Vec<String>,
    pub navi_origin: String,
}

#[derive(Debug, Clone)]
pub struct LeafDownloadResult {
    pub leaf_id: String,
    pub mwm_path: PathBuf,
    pub sidecar_path: Option<PathBuf>,
    pub fingerprint: FingerprintStatus,
    pub navi_layers_available: bool,
    pub warning: Option<String>,
}

fn ua_headers() -> HeaderMap {
    let mut h = HeaderMap::new();
    h.insert(USER_AGENT, HeaderValue::from_static(NAVI_MWM_USER_AGENT));
    h
}

pub(crate) fn join_url(base: &str, rel: &str) -> String {
    let base = base.trim().trim_end_matches('/');
    let rel = rel.trim().trim_start_matches('/');
    format!("{base}/{rel}")
}

fn backoff_sleep(attempt: u32) {
    let base_ms = 200u64.saturating_mul(1u64 << attempt.min(5));
    let jitter = (attempt as u64).saturating_mul(37) % 100;
    thread::sleep(Duration::from_millis(base_ms + jitter));
}

type CancelFlag<'a> = Option<&'a std::sync::atomic::AtomicBool>;

fn cancelled(cancel: CancelFlag<'_>) -> bool {
    cancel.is_some_and(|c| c.load(std::sync::atomic::Ordering::SeqCst))
}

fn download_with_mirrors(
    mirrors: &[String],
    relative_path: &str,
    dest: &Path,
    expected_bytes: Option<u64>,
    label: &str,
    cancel: CancelFlag<'_>,
) -> Result<(), MwmDownloadError> {
    if let Some(parent) = dest.parent() {
        fs::create_dir_all(parent)?;
    }
    let mut last_err = None;
    for mirror in mirrors {
        let url = join_url(mirror, relative_path);
        for attempt in 0..DEFAULT_RETRIES {
            let partial = PathBuf::from(format!("{}.partial", dest.display()));
            let resume_from = if partial.is_file() {
                fs::metadata(&partial).map(|m| m.len()).unwrap_or(0)
            } else {
                0
            };
            let ui = progress_label_for_resume(label, resume_from);
            match stream_get_to_file_blocking(StreamDownloadOpts {
                url: &url,
                dest,
                headers: ua_headers(),
                resume_from,
                expected_bytes,
                retries: 1,
                progress_label: &ui,
                allow_not_found: false,
                cancel,
            }) {
                Ok(Some(_)) => return Ok(()),
                Ok(None) => {
                    last_err = Some(MwmDownloadError::Other(format!("not found: {url}")));
                }
                Err(e) => {
                    let msg = e.to_string();
                    if msg == crate::download::http::DOWNLOAD_CANCELLED || cancelled(cancel) {
                        return Err(MwmDownloadError::Other(CANCELLED.into()));
                    }
                    last_err = Some(MwmDownloadError::Other(msg.clone()));
                    if msg.contains("429") || msg.contains("503") || msg.contains("502") {
                        backoff_sleep(attempt);
                        continue;
                    }
                    break;
                }
            }
            backoff_sleep(attempt);
        }
    }
    Err(last_err.unwrap_or_else(|| MwmDownloadError::Other("all mirrors failed".into())))
}

fn download_navi_file(
    origin: &str,
    relative: &str,
    dest: &Path,
    cancel: CancelFlag<'_>,
) -> Result<(), MwmDownloadError> {
    if let Some(parent) = dest.parent() {
        fs::create_dir_all(parent)?;
    }
    let url = join_url(origin, &format!("mwm/{relative}"));
    let partial = PathBuf::from(format!("{}.partial", dest.display()));
    let resume_from = if partial.is_file() {
        fs::metadata(&partial).map(|m| m.len()).unwrap_or(0)
    } else {
        0
    };
    let ui = progress_label_for_resume(relative, resume_from);
    stream_get_to_file_blocking(StreamDownloadOpts {
        url: &url,
        dest,
        headers: ua_headers(),
        resume_from,
        expected_bytes: None,
        retries: DEFAULT_RETRIES,
        progress_label: &ui,
        allow_not_found: false,
        cancel,
    })
    .map_err(|e| MwmDownloadError::Other(e.to_string()))?
    .ok_or_else(|| MwmDownloadError::Other(format!("not found: {url}")))?;
    Ok(())
}

fn unique_leaf_ids(ids: &[String]) -> Vec<String> {
    let mut seen = BTreeSet::new();
    let mut out = Vec::new();
    for id in ids {
        if seen.insert(id.clone()) {
            out.push(id.clone());
        }
    }
    out
}

fn download_one_leaf(
    staging: &Path,
    leaf: &CatalogLeaf,
    countries: &CountriesTxt,
    discovery: &ComapsDiscovery,
    navi_origin: &str,
    cancel: CancelFlag<'_>,
    allow_missing_sidecar: bool,
) -> Result<LeafDownloadResult, MwmDownloadError> {
    let mwm_dest = leaf_mwm_path(staging, &leaf.id);
    let countries_leaf = countries
        .leaves
        .get(&leaf.id)
        .ok_or_else(|| MwmDownloadError::MissingCountriesLeaf(leaf.id.clone()))?;

    let need_mwm = !(mwm_dest.is_file()
        && fs::metadata(&mwm_dest).map(|m| m.len()).unwrap_or(0) == countries_leaf.size);
    if need_mwm {
        let rel = format!(
            "maps/{}/{}/{}.mwm",
            discovery.map_series,
            discovery.release_version,
            percent_encode_leaf_id(&leaf.id)
        );
        download_with_mirrors(
            &discovery.mirrors,
            &rel,
            &mwm_dest,
            Some(countries_leaf.size),
            &format!("MWM {}", leaf.id),
            cancel,
        )?;
    }
    verify_path_sha1_base64(
        &mwm_dest,
        Some(countries_leaf.size),
        &countries_leaf.sha1_base64,
    )?;

    if leaf.no_sidecar {
        return Ok(LeafDownloadResult {
            leaf_id: leaf.id.clone(),
            mwm_path: mwm_dest,
            sidecar_path: None,
            fingerprint: FingerprintStatus::NoSidecar,
            navi_layers_available: false,
            warning: Some("no Navi sidecar for this overlay leaf".into()),
        });
    }

    let sc_dest = leaf_sidecar_path(staging, &leaf.id);
    let sidecar_result = (|| -> Result<(), MwmDownloadError> {
        let sc_url = leaf.sidecar_url.as_ref().ok_or_else(|| {
            MwmDownloadError::Other(format!("missing sidecar_url for {}", leaf.id))
        })?;
        let sc_sha = leaf.sidecar_sha256.as_ref().ok_or_else(|| {
            MwmDownloadError::Other(format!("missing sidecar_sha256 for {}", leaf.id))
        })?;
        // Re-fetch when missing, size changed, or catalog SHA no longer matches so
        // same-release sidecar updates do not require re-downloading the MWM.
        let need_sc = {
            let meta_ok = sc_dest.is_file()
                && leaf
                    .sidecar_bytes
                    .map(|b| fs::metadata(&sc_dest).map(|m| m.len()).unwrap_or(0) == b)
                    .unwrap_or(true);
            if !meta_ok {
                true
            } else {
                verify_path_sha256(&sc_dest, leaf.sidecar_bytes, sc_sha).is_err()
            }
        };
        if need_sc {
            // Drop a stale same-size file so the downloader replaces it.
            let _ = fs::remove_file(&sc_dest);
            download_navi_file(navi_origin, sc_url, &sc_dest, cancel)?;
        }
        verify_path_sha256(&sc_dest, leaf.sidecar_bytes, sc_sha)?;
        Ok(())
    })();

    if let Err(e) = sidecar_result {
        if allow_missing_sidecar {
            return Ok(LeafDownloadResult {
                leaf_id: leaf.id.clone(),
                mwm_path: mwm_dest,
                sidecar_path: None,
                fingerprint: FingerprintStatus::NoSidecar,
                navi_layers_available: false,
                warning: Some(format!(
                    "sidecar unavailable (vehicle limits offline for this leaf): {e}"
                )),
            });
        }
        return Err(e);
    }

    let fp = leaf
        .fingerprint()
        .ok_or_else(|| MwmDownloadError::Other("missing fingerprint".into()))?;
    let status = check_local_mwm_fingerprint(&leaf.id, &mwm_dest, &fp)
        .map_err(|e| MwmDownloadError::Other(e.to_string()))?;
    let (navi_layers_available, warning) = match &status {
        FingerprintStatus::Match => (true, None),
        FingerprintStatus::Mismatch(_) => (false, Some(FINGERPRINT_USER_WARNING.to_string())),
        FingerprintStatus::NoSidecar => (false, None),
    };

    Ok(LeafDownloadResult {
        leaf_id: leaf.id.clone(),
        mwm_path: mwm_dest,
        sidecar_path: Some(sc_dest),
        fingerprint: status,
        navi_layers_available,
        warning,
    })
}

/// Download a leaf set into staging, verify digests + fingerprints, mark complete.
///
/// Always includes `World` + `WorldCoasts` (prepended) so
/// [`super::release::activate_release`] can promote root overlays with the
/// release. Shared leaves are stored once under `leaves/` / `sidecars/`. Does
/// **not** activate the release (call [`super::release::activate_release`]
/// after).
///
/// Concurrency is capped at [`DEFAULT_MWM_CONCURRENCY`] conceptually; this
/// implementation downloads leaves sequentially (safe / polite). Callers may
/// parallelize later without changing on-disk layout.
pub fn download_leaf_set(
    data_dir: &Path,
    catalog: &MwmCatalog,
    countries: &CountriesTxt,
    discovery: &ComapsDiscovery,
    navi_origin: &str,
    leaf_ids: &[String],
    progress: &mut DownloadProgress,
) -> Result<Vec<LeafDownloadResult>, MwmDownloadError> {
    download_leaf_set_with(
        data_dir,
        catalog,
        countries,
        discovery,
        navi_origin,
        leaf_ids,
        progress,
        &LeafSetOptions::default(),
    )
}

/// Options for [`download_leaf_set_with`].
#[derive(Debug, Clone, Copy)]
pub struct LeafSetOptions<'a> {
    /// Prepend `World` + `WorldCoasts` (needed for a new release; an incremental leaf
    /// download into the already active release must not re-fetch them).
    pub include_world: bool,
    /// Checked between leaves and before each leaf; when set the download stops with
    /// [`MwmDownloadError::Other`] `"cancelled"` and keeps the staging tree for resume.
    pub cancel: Option<&'a std::sync::atomic::AtomicBool>,
    /// When true, a missing/unreachable Navi sidecar does not fail the leaf: the MWM is
    /// kept and vehicle-limits honesty reports the leaf as unavailable. Used for disk-cache
    /// / CoMaps-direct catalog fallback (never for a healthy live navi catalog).
    pub allow_missing_sidecar: bool,
    /// Full catalog JSON for `releases/{version}/catalog.json` (VL coverage store). When
    /// `None`, serializes `catalog`.
    pub catalog_json: Option<&'a str>,
}

impl Default for LeafSetOptions<'_> {
    fn default() -> Self {
        Self {
            include_world: true,
            cancel: None,
            allow_missing_sidecar: false,
            catalog_json: None,
        }
    }
}

/// [`download_leaf_set`] with [`LeafSetOptions`].
pub fn download_leaf_set_with(
    data_dir: &Path,
    catalog: &MwmCatalog,
    countries: &CountriesTxt,
    discovery: &ComapsDiscovery,
    navi_origin: &str,
    leaf_ids: &[String],
    progress: &mut DownloadProgress,
    opts: &LeafSetOptions<'_>,
) -> Result<Vec<LeafDownloadResult>, MwmDownloadError> {
    if !mwm_client_enabled() {
        return Err(MwmDownloadError::Disabled);
    }
    let version = &catalog.version;
    let staging = begin_staging(data_dir, version)?;
    // Persist the full catalog so VehicleLimitsCoverageStore can read per-leaf
    // `vehicle_limits_coverage` offline (never a version-only stub).
    let snapshot = match opts.catalog_json {
        Some(raw) => raw.to_string(),
        None => serde_json::to_string(catalog)
            .map_err(|e| MwmDownloadError::Other(format!("catalog snapshot: {e}")))?,
    };
    fs::write(catalog_snapshot_path(&staging), snapshot)?;

    let attr_rel = format!("{version}/attribution.json");
    let attr_md_rel = format!("{version}/ATTRIBUTION.md");
    if let Ok(text) = http_get_text(
        &join_url(navi_origin, &format!("mwm/{attr_rel}")),
        Duration::from_secs(60),
    ) {
        fs::write(attribution_json_path(&staging), text)?;
    }
    if let Ok(bytes) = http_get_bytes(
        &join_url(navi_origin, &format!("mwm/{attr_md_rel}")),
        Duration::from_secs(60),
    ) {
        let _ = fs::write(attribution_md_path(&staging), bytes);
    }

    let leaves = if opts.include_world {
        unique_leaf_ids(&leaf_ids_with_world_overlays(leaf_ids))
    } else {
        unique_leaf_ids(leaf_ids)
    };
    progress.total_leaves = leaves.len();
    progress.completed_leaves = 0;

    let mut results = Vec::new();
    for leaf_id in &leaves {
        if opts
            .cancel
            .map(|c| c.load(std::sync::atomic::Ordering::SeqCst))
            .unwrap_or(false)
        {
            return Err(MwmDownloadError::Other(CANCELLED.into()));
        }
        progress.current_label = leaf_id.clone();
        let catalog_leaf = catalog
            .leaf(leaf_id)
            .ok_or_else(|| MwmDownloadError::MissingLeaf(leaf_id.clone()))?;
        let result = download_one_leaf(
            &staging,
            catalog_leaf,
            countries,
            discovery,
            navi_origin,
            opts.cancel,
            opts.allow_missing_sidecar,
        )?;
        progress.completed_leaves += 1;
        results.push(result);
    }

    // Overview MWMs are optional: old catalogs without `overviews` are unchanged.
    // Soft-fail so a missing overview publish cannot block leaf installs.
    // Geographic neighbours of the leaf set are included when packed_polygons is present.
    let overview_regions: BTreeSet<String> =
        catalog.overviews.iter().map(|o| o.region.clone()).collect();
    let overview_targets = overview_targets_with_neighbours(data_dir, &leaves, &overview_regions);
    if let Err(e) = download_overviews_for_leaves(
        data_dir,
        &staging,
        catalog,
        navi_origin,
        &overview_targets,
        opts.cancel,
        progress,
    ) {
        if e.to_string() == CANCELLED {
            return Err(e);
        }
        // Keep going; sync_overviews_for_installed may retry later.
        let _ = e;
    }

    mark_staging_complete(&staging)?;
    Ok(results)
}

#[derive(Debug, Clone, serde::Serialize, serde::Deserialize)]
struct OverviewMetaOnDisk {
    content_id: String,
    sha256: String,
    bytes: u64,
}

fn read_overview_meta(path: &Path) -> Option<OverviewMetaOnDisk> {
    let text = fs::read_to_string(path).ok()?;
    serde_json::from_str(&text).ok()
}

fn write_overview_meta(path: &Path, meta: &OverviewMetaOnDisk) -> Result<(), MwmDownloadError> {
    if let Some(parent) = path.parent() {
        fs::create_dir_all(parent)?;
    }
    let text = serde_json::to_string(meta)
        .map_err(|e| MwmDownloadError::Other(format!("overview meta: {e}")))?;
    fs::write(path, text)?;
    Ok(())
}

/// Remove a legacy `leaves/NaviOverview-*` hardlink from earlier builds that
/// registered overviews through Storage. Overviews now live only under
/// `overviews/` and are registered via Framework::RegisterMap.
fn remove_legacy_overview_leaf_link(release_or_staging: &Path, region_id: &str) {
    let dest = overview_leaf_link_path(release_or_staging, region_id);
    if dest.is_file() {
        let _ = fs::remove_file(&dest);
    }
}

fn overview_up_to_date(release_or_staging: &Path, ov: &CatalogOverview) -> bool {
    let mwm = overview_mwm_path(release_or_staging, &ov.region);
    let meta_path = overview_meta_path(release_or_staging, &ov.region);
    let Some(meta) = read_overview_meta(&meta_path) else {
        return false;
    };
    if meta.content_id != ov.content_id {
        return false;
    }
    verify_path_sha256(&mwm, Some(ov.bytes), &ov.sha256).is_ok()
}

/// Reuse an identical overview from another release tree under the same MWM
/// root (same `content_id` + sha256) before hitting the network.
///
/// Prefer `rename`/`move` within the same storage so version upgrades do not
/// duplicate bytes; fall back to a byte copy only when rename fails (for
/// example cross-device). Never re-downloads when a matching prior file exists.
fn try_reuse_overview_from_prior(
    data_dir: &Path,
    release_or_staging: &Path,
    ov: &CatalogOverview,
) -> bool {
    let dest = overview_mwm_path(release_or_staging, &ov.region);
    let dest_meta = overview_meta_path(release_or_staging, &ov.region);
    let releases = MwmPaths::new(data_dir).releases();
    let Ok(rd) = fs::read_dir(&releases) else {
        return false;
    };
    for entry in rd.flatten() {
        let other = entry.path();
        if other == release_or_staging {
            continue;
        }
        if !other.is_dir() {
            continue;
        }
        let src = overview_mwm_path(&other, &ov.region);
        let src_meta = overview_meta_path(&other, &ov.region);
        let Some(meta) = read_overview_meta(&src_meta) else {
            continue;
        };
        if meta.content_id != ov.content_id || meta.sha256 != ov.sha256 {
            continue;
        }
        if verify_path_sha256(&src, Some(ov.bytes), &ov.sha256).is_err() {
            continue;
        }
        if let Some(parent) = dest.parent() {
            let _ = fs::create_dir_all(parent);
        }
        let _ = fs::remove_file(&dest);
        let _ = fs::remove_file(&dest_meta);
        if fs::rename(&src, &dest).is_ok() {
            if fs::rename(&src_meta, &dest_meta).is_err() {
                let _ = write_overview_meta(
                    &dest_meta,
                    &OverviewMetaOnDisk {
                        content_id: ov.content_id.clone(),
                        sha256: ov.sha256.clone(),
                        bytes: ov.bytes,
                    },
                );
                let _ = fs::remove_file(&src_meta);
            }
            log::info!(
                target: "NaviOverview",
                "moved overview region={} content_id={} from {}",
                ov.region,
                ov.content_id,
                other.display()
            );
            remove_legacy_overview_leaf_link(release_or_staging, &ov.region);
            return true;
        }
        // Cross-device or FS that cannot rename across dirs: byte-copy fallback.
        if fs::copy(&src, &dest).is_err() {
            continue;
        }
        let _ = write_overview_meta(
            &dest_meta,
            &OverviewMetaOnDisk {
                content_id: ov.content_id.clone(),
                sha256: ov.sha256.clone(),
                bytes: ov.bytes,
            },
        );
        log::info!(
            target: "NaviOverview",
            "copied overview region={} content_id={} from {}",
            ov.region,
            ov.content_id,
            other.display()
        );
        remove_legacy_overview_leaf_link(release_or_staging, &ov.region);
        return true;
    }
    false
}

/// Fetch one overview MWM (SHA-256 from catalog; never countries.txt SHA-1).
/// Returns `true` when bytes were newly acquired from the network.
fn download_one_overview(
    data_dir: &Path,
    release_or_staging: &Path,
    ov: &CatalogOverview,
    navi_origin: &str,
    cancel: CancelFlag<'_>,
) -> Result<bool, MwmDownloadError> {
    if overview_up_to_date(release_or_staging, ov) {
        log::info!(
            target: "NaviOverview",
            "skip re-download region={} content_id={} sha256={}",
            ov.region,
            ov.content_id,
            ov.sha256
        );
        remove_legacy_overview_leaf_link(release_or_staging, &ov.region);
        return Ok(false);
    }
    if try_reuse_overview_from_prior(data_dir, release_or_staging, ov) {
        return Ok(false);
    }
    let dest = overview_mwm_path(release_or_staging, &ov.region);
    if dest.is_file() {
        let _ = fs::remove_file(&dest);
    }
    download_navi_file(navi_origin, &ov.url, &dest, cancel)?;
    verify_path_sha256(&dest, Some(ov.bytes), &ov.sha256)?;
    write_overview_meta(
        &overview_meta_path(release_or_staging, &ov.region),
        &OverviewMetaOnDisk {
            content_id: ov.content_id.clone(),
            sha256: ov.sha256.clone(),
            bytes: ov.bytes,
        },
    )?;
    remove_legacy_overview_leaf_link(release_or_staging, &ov.region);
    Ok(true)
}

/// Download overview files for the given leaf / neighbour region ids.
pub fn download_overviews_for_leaves(
    data_dir: &Path,
    release_or_staging: &Path,
    catalog: &MwmCatalog,
    navi_origin: &str,
    leaf_ids: &[String],
    cancel: CancelFlag<'_>,
    progress: &mut DownloadProgress,
) -> Result<usize, MwmDownloadError> {
    if catalog.overviews.is_empty() {
        return Ok(0);
    }
    let mut downloaded = 0usize;
    let mut seen = BTreeSet::new();
    for leaf_id in leaf_ids {
        if WORLD_OVERLAY_LEAF_IDS.contains(&leaf_id.as_str()) {
            continue;
        }
        if !seen.insert(leaf_id.clone()) {
            continue;
        }
        let Some(ov) = catalog.overview_for_region(leaf_id) else {
            continue;
        };
        if cancelled(cancel) {
            return Err(MwmDownloadError::Other(CANCELLED.into()));
        }
        progress.current_label = format!("overview {}", ov.region);
        if download_one_overview(data_dir, release_or_staging, ov, navi_origin, cancel)? {
            downloaded += 1;
        }
    }
    Ok(downloaded)
}

/// Drop overview files that are neither an installed leaf nor a geographic
/// neighbour still required by remaining installed leaves.
pub fn prune_unneeded_overviews(release: &Path, needed_regions: &BTreeSet<String>) -> u64 {
    let dir = release.join("overviews");
    let Ok(rd) = fs::read_dir(&dir) else {
        return 0;
    };
    let mut freed = 0u64;
    for entry in rd.flatten() {
        let name = entry.file_name().to_string_lossy().into_owned();
        let region = if let Some(stem) = name
            .strip_prefix(OVERVIEW_FILE_PREFIX)
            .and_then(|s| s.strip_suffix(".mwm"))
        {
            stem.to_string()
        } else if let Some(stem) = name
            .strip_prefix(OVERVIEW_FILE_PREFIX)
            .and_then(|s| s.strip_suffix(".meta.json"))
        {
            stem.to_string()
        } else {
            continue;
        };
        if needed_regions.contains(&region) {
            continue;
        }
        let path = entry.path();
        if path.is_file() {
            freed += fs::metadata(&path).map(|m| m.len()).unwrap_or(0);
            let _ = fs::remove_file(&path);
            log::info!(
                target: "NaviOverview",
                "pruned overview file={} (region {} no longer needed)",
                name,
                region
            );
        }
        remove_legacy_overview_leaf_link(release, &region);
    }
    freed
}

/// Debug/trial helper: copy `NaviOverview-*.mwm` from [trial_dir] into the
/// active release `overviews/` only (no `leaves/` hardlink — Framework
/// registers them without Storage). SHA-256 becomes the `content_id`.
/// Returns the number of files installed.
pub fn sideload_overviews_from_dir(data_dir: &Path, trial_dir: &Path) -> Result<usize, String> {
    let version = super::release::read_active_version(data_dir)
        .map_err(|e| e.to_string())?
        .ok_or_else(|| "no active release".to_string())?
        .version;
    let release = super::storage::release_dir(data_dir, &version);
    fs::create_dir_all(release.join("overviews")).map_err(|e| e.to_string())?;
    let mut n = 0usize;
    let rd = fs::read_dir(trial_dir).map_err(|e| e.to_string())?;
    for entry in rd.flatten() {
        let path = entry.path();
        let name = entry.file_name().to_string_lossy().into_owned();
        if !name.starts_with(super::storage::OVERVIEW_FILE_PREFIX) || !name.ends_with(".mwm") {
            continue;
        }
        let stem = name.trim_end_matches(".mwm");
        let region = stem
            .strip_prefix(super::storage::OVERVIEW_FILE_PREFIX)
            .unwrap_or(stem);
        let bytes = fs::read(&path).map_err(|e| e.to_string())?;
        let sha = super::checksum::sha256_hex_of_bytes(&bytes);
        let dest = overview_mwm_path(&release, region);
        fs::write(&dest, &bytes).map_err(|e| e.to_string())?;
        write_overview_meta(
            &overview_meta_path(&release, region),
            &OverviewMetaOnDisk {
                content_id: sha.clone(),
                sha256: sha,
                bytes: bytes.len() as u64,
            },
        )
        .map_err(|e| e.to_string())?;
        remove_legacy_overview_leaf_link(&release, region);
        n += 1;
    }
    Ok(n)
}

/// Ensure overviews exist for every installed leaf and geographic neighbour
/// that has a catalog entry, then prune overviews that are no longer needed.
pub fn sync_overviews_for_installed(
    data_dir: &Path,
    catalog: &MwmCatalog,
    navi_origin: &str,
    leaf_ids: &[String],
    cancel: CancelFlag<'_>,
    progress: &mut DownloadProgress,
) -> Result<usize, MwmDownloadError> {
    if catalog.overviews.is_empty() {
        return Ok(0);
    }
    let release = super::storage::release_dir(data_dir, &catalog.version);
    fs::create_dir_all(release.join("overviews"))?;
    let overview_regions: BTreeSet<String> =
        catalog.overviews.iter().map(|o| o.region.clone()).collect();
    let targets = overview_targets_with_neighbours(data_dir, leaf_ids, &overview_regions);
    let needed: BTreeSet<String> = targets.iter().cloned().collect();
    let n = download_overviews_for_leaves(
        data_dir,
        &release,
        catalog,
        navi_origin,
        &targets,
        cancel,
        progress,
    )?;
    let _ = prune_unneeded_overviews(&release, &needed);
    Ok(n)
}

/// After a leaf delete: drop overview files that no remaining installed leaf
/// (or its geographic neighbours) still require.
pub fn prune_overviews_after_leaf_change(
    data_dir: &Path,
    version: &str,
    remaining_installed: &[String],
) -> u64 {
    let release = super::storage::release_dir(data_dir, version);
    // Prefer catalog snapshot on the release for overview region set; if absent,
    // only keep overviews that match remaining installed leaf ids.
    let overview_regions = read_overview_regions_from_snapshot(&release);
    let needed: BTreeSet<String> = if overview_regions.is_empty() {
        remaining_installed.iter().cloned().collect()
    } else {
        overview_targets_with_neighbours(data_dir, remaining_installed, &overview_regions)
            .into_iter()
            .collect()
    };
    prune_unneeded_overviews(&release, &needed)
}

fn read_overview_regions_from_snapshot(release: &Path) -> BTreeSet<String> {
    let path = catalog_snapshot_path(release);
    let Ok(text) = fs::read_to_string(path) else {
        return BTreeSet::new();
    };
    let Ok(cat) = super::catalog::parse_catalog_json(&text) else {
        return BTreeSet::new();
    };
    cat.overviews.into_iter().map(|o| o.region).collect()
}

/// Test-friendly install of already-fetched bytes into staging (shared-leaf +
/// fingerprint logic without network).
pub fn install_leaf_bytes_for_test(
    staging: &Path,
    leaf: &CatalogLeaf,
    mwm_bytes: &[u8],
    sidecar_bytes: Option<&[u8]>,
) -> Result<LeafDownloadResult, MwmDownloadError> {
    let mwm_dest = leaf_mwm_path(staging, &leaf.id);
    if let Some(parent) = mwm_dest.parent() {
        fs::create_dir_all(parent)?;
    }
    if !mwm_dest.is_file() {
        fs::write(&mwm_dest, mwm_bytes)?;
    }
    if let Some(exp) = leaf.comaps_bytes.or(leaf.mwm_bytes) {
        let got = fs::metadata(&mwm_dest)?.len();
        if got != exp {
            return Err(MwmDownloadError::Checksum(ChecksumError::SizeMismatch {
                got,
                expected: exp,
            }));
        }
    }
    if let Some(sha1) = &leaf.comaps_sha1_base64 {
        verify_path_sha1_base64(&mwm_dest, leaf.comaps_bytes.or(leaf.mwm_bytes), sha1)?;
    }

    if leaf.no_sidecar {
        return Ok(LeafDownloadResult {
            leaf_id: leaf.id.clone(),
            mwm_path: mwm_dest,
            sidecar_path: None,
            fingerprint: FingerprintStatus::NoSidecar,
            navi_layers_available: false,
            warning: None,
        });
    }

    let sc_dest = leaf_sidecar_path(staging, &leaf.id);
    if let Some(parent) = sc_dest.parent() {
        fs::create_dir_all(parent)?;
    }
    if let Some(bytes) = sidecar_bytes {
        if !sc_dest.is_file() {
            fs::write(&sc_dest, bytes)?;
        }
        if let Some(sha) = &leaf.sidecar_sha256 {
            verify_path_sha256(&sc_dest, leaf.sidecar_bytes, sha)?;
        }
    }

    let fp = leaf
        .fingerprint()
        .ok_or_else(|| MwmDownloadError::Other("missing fingerprint".into()))?;
    let status = check_local_mwm_fingerprint(&leaf.id, &mwm_dest, &fp)
        .map_err(|e| MwmDownloadError::Other(e.to_string()))?;
    let (navi_layers_available, warning) = match &status {
        FingerprintStatus::Match => (sidecar_bytes.is_some(), None),
        FingerprintStatus::Mismatch(_) => (false, Some(FINGERPRINT_USER_WARNING.to_string())),
        FingerprintStatus::NoSidecar => (false, None),
    };

    Ok(LeafDownloadResult {
        leaf_id: leaf.id.clone(),
        mwm_path: mwm_dest,
        sidecar_path: if sc_dest.is_file() {
            Some(sc_dest)
        } else {
            None
        },
        fingerprint: status,
        navi_layers_available,
        warning,
    })
}

/// Fetch catalog from navi-server DocumentRoot (`/mwm/current.json`).
pub fn fetch_current_catalog(navi_origin: &str) -> Result<MwmCatalog, MwmDownloadError> {
    fetch_current_catalog_text(navi_origin).map(|(c, _)| c)
}

/// [`fetch_current_catalog`] that also returns the JSON body (a migration pins it on disk).
pub fn fetch_current_catalog_text(
    navi_origin: &str,
) -> Result<(MwmCatalog, String), MwmDownloadError> {
    if !mwm_client_enabled() {
        return Err(MwmDownloadError::Disabled);
    }
    let url = join_url(navi_origin, "mwm/current.json");
    let text = http_get_text(&url, Duration::from_secs(120))?;
    let catalog = super::catalog::parse_catalog_json(&text)
        .map_err(|e| MwmDownloadError::Other(e.to_string()))?;
    Ok((catalog, text))
}

/// World + WorldCoasts overlay leaf ids (catalog `non_routable_leaves`, no sidecar).
pub const WORLD_OVERLAY_LEAF_IDS: &[&str] = &["World", "WorldCoasts"];

/// Prepend World / WorldCoasts to a leaf set so every release also fetches the
/// non-routable overlays (checksum-verified like other leaves; `no_sidecar`).
pub fn leaf_ids_with_world_overlays(leaf_ids: &[String]) -> Vec<String> {
    let mut out: Vec<String> = WORLD_OVERLAY_LEAF_IDS
        .iter()
        .map(|s| (*s).to_string())
        .collect();
    for id in leaf_ids {
        if !out.iter().any(|x| x == id) {
            out.push(id.clone());
        }
    }
    out
}

/// Download `World` + `WorldCoasts` into staging (Phase 1 no_sidecar path).
pub fn download_world_overlays(
    data_dir: &Path,
    catalog: &MwmCatalog,
    countries: &CountriesTxt,
    discovery: &ComapsDiscovery,
    navi_origin: &str,
    progress: &mut DownloadProgress,
) -> Result<Vec<LeafDownloadResult>, MwmDownloadError> {
    let ids: Vec<String> = WORLD_OVERLAY_LEAF_IDS
        .iter()
        .map(|s| (*s).to_string())
        .collect();
    download_leaf_set(
        data_dir,
        catalog,
        countries,
        discovery,
        navi_origin,
        &ids,
        progress,
    )
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::mwm::catalog::parse_catalog_json;
    use crate::mwm::checksum::{sha1_base64_of_bytes, sha256_hex_of_bytes};
    use crate::mwm::flag::with_mwm_client_override;
    use crate::mwm::release::begin_staging;
    use tempfile::tempdir;

    #[test]
    fn shared_leaf_downloaded_once() {
        with_mwm_client_override(Some(true), || {
            let dir = tempdir().unwrap();
            let staging = begin_staging(dir.path(), "261105").unwrap();
            let mwm = b"shared-mwm-bytes-xxxx";
            let leaf = CatalogLeaf {
                id: "Norway_Southern".into(),
                sidecar_url: Some("261105/Norway_Southern.navi-sidecar.v1.zst".into()),
                sidecar_bytes: Some(4),
                sidecar_sha256: Some(sha256_hex_of_bytes(b"side")),
                comaps_file: Some("Norway_Southern.mwm".into()),
                comaps_bytes: Some(mwm.len() as u64),
                comaps_sha1_base64: Some(sha1_base64_of_bytes(mwm)),
                mwm_bytes: Some(mwm.len() as u64),
                mwm_sha256: Some(sha256_hex_of_bytes(mwm)),
                mwm_fingerprint: Some(crate::mwm::catalog::MwmFingerprint {
                    size: mwm.len() as u64,
                    sha256: sha256_hex_of_bytes(mwm),
                }),
                shared: true,
                shared_with_regions: vec![
                    "europe_norway_ostlandet".into(),
                    "europe_norway_sorlandet".into(),
                ],
                no_sidecar: false,
                elevation_policy_version: Some(1),
                vehicle_limits_coverage: None,
            };
            let r1 = install_leaf_bytes_for_test(&staging, &leaf, mwm, Some(b"side")).unwrap();
            assert!(r1.navi_layers_available);
            let mtime1 = fs::metadata(&r1.mwm_path).unwrap().modified().unwrap();
            let r2 = install_leaf_bytes_for_test(&staging, &leaf, mwm, Some(b"side")).unwrap();
            let mtime2 = fs::metadata(&r2.mwm_path).unwrap().modified().unwrap();
            assert_eq!(r1.mwm_path, r2.mwm_path);
            assert_eq!(mtime1, mtime2);
        });
    }

    #[test]
    fn fingerprint_mismatch_disables_navi_layers() {
        with_mwm_client_override(Some(true), || {
            let dir = tempdir().unwrap();
            let staging = begin_staging(dir.path(), "261105").unwrap();
            let mwm = b"local-mwm";
            let leaf = CatalogLeaf {
                id: "Norway_Hedmark".into(),
                sidecar_url: Some("x".into()),
                sidecar_bytes: Some(4),
                sidecar_sha256: Some(sha256_hex_of_bytes(b"side")),
                comaps_file: None,
                comaps_bytes: Some(mwm.len() as u64),
                comaps_sha1_base64: Some(sha1_base64_of_bytes(mwm)),
                mwm_bytes: Some(mwm.len() as u64),
                mwm_sha256: Some(sha256_hex_of_bytes(mwm)),
                mwm_fingerprint: Some(crate::mwm::catalog::MwmFingerprint {
                    size: mwm.len() as u64,
                    sha256: "ab".repeat(32),
                }),
                shared: false,
                shared_with_regions: vec![],
                no_sidecar: false,
                elevation_policy_version: Some(1),
                vehicle_limits_coverage: None,
            };
            let r = install_leaf_bytes_for_test(&staging, &leaf, mwm, Some(b"side")).unwrap();
            assert!(!r.navi_layers_available);
            assert_eq!(r.warning.as_deref(), Some(FINGERPRINT_USER_WARNING));
        });
    }

    #[test]
    fn parse_example_catalog_for_download_plan() {
        let c = parse_catalog_json(include_str!(
            "../../tests/fixtures/mwm/catalog-v2.example.json"
        ))
        .unwrap();
        let leaves = c.leaves_for_bake_id("europe_norway_ostlandet").unwrap();
        assert!(leaves.contains(&"Norway_Hedmark".to_string()));
        assert!(leaves.contains(&"Norway_Southern".to_string()));
    }

    #[test]
    fn flag_off_blocks_fetch() {
        with_mwm_client_override(Some(false), || {
            let err = fetch_current_catalog("https://example.invalid").unwrap_err();
            assert!(matches!(err, MwmDownloadError::Disabled));
        });
    }

    #[test]
    fn world_overlays_prepended_once() {
        let ids = leaf_ids_with_world_overlays(&[
            "World".into(),
            "Norway_Hedmark".into(),
            "WorldCoasts".into(),
        ]);
        assert_eq!(
            ids,
            vec![
                "World".to_string(),
                "WorldCoasts".to_string(),
                "Norway_Hedmark".to_string(),
            ]
        );
    }

    #[test]
    fn empty_overviews_catalog_is_noop() {
        with_mwm_client_override(Some(true), || {
            let dir = tempdir().unwrap();
            let staging = begin_staging(dir.path(), "261105").unwrap();
            let catalog = parse_catalog_json(include_str!(
                "../../tests/fixtures/mwm/catalog-v2.example.json"
            ))
            .unwrap();
            assert!(catalog.overviews.is_empty());
            let mut progress = DownloadProgress::default();
            let n = download_overviews_for_leaves(
                dir.path(),
                &staging,
                &catalog,
                "https://example.invalid",
                &["Norway_Hedmark".into()],
                None,
                &mut progress,
            )
            .unwrap();
            assert_eq!(n, 0);
            assert!(
                !staging.join("overviews").exists()
                    || staging
                        .join("overviews")
                        .read_dir()
                        .map(|rd| rd.count())
                        .unwrap_or(0)
                        == 0
            );
        });
    }

    #[test]
    fn overview_skips_when_content_id_unchanged() {
        with_mwm_client_override(Some(true), || {
            let dir = tempdir().unwrap();
            let staging = begin_staging(dir.path(), "261105").unwrap();
            let bytes = b"overview-mwm-bytes";
            let sha = sha256_hex_of_bytes(bytes);
            let ov = CatalogOverview {
                region: "Norway_Oppland".into(),
                file: "NaviOverview-Norway_Oppland.mwm".into(),
                url: "261105/overviews/NaviOverview-Norway_Oppland.mwm".into(),
                bytes: bytes.len() as u64,
                sha256: sha.clone(),
                scales: vec![7, 9],
                content_id: "cid-1".into(),
            };
            let mwm = overview_mwm_path(&staging, &ov.region);
            fs::create_dir_all(mwm.parent().unwrap()).unwrap();
            fs::write(&mwm, bytes).unwrap();
            write_overview_meta(
                &overview_meta_path(&staging, &ov.region),
                &OverviewMetaOnDisk {
                    content_id: "cid-1".into(),
                    sha256: sha,
                    bytes: ov.bytes,
                },
            )
            .unwrap();
            assert!(overview_up_to_date(&staging, &ov));
            let mut changed = ov.clone();
            changed.content_id = "cid-2".into();
            assert!(!overview_up_to_date(&staging, &changed));
        });
    }

    #[test]
    fn overview_stays_out_of_leaves_and_installed_list() {
        with_mwm_client_override(Some(true), || {
            let dir = tempdir().unwrap();
            let data = dir.path();
            let staging = begin_staging(data, "261105").unwrap();
            let bytes = b"overview-only";
            let sha = sha256_hex_of_bytes(bytes);
            let ov = CatalogOverview {
                region: "Norway_Oppland".into(),
                file: "NaviOverview-Norway_Oppland.mwm".into(),
                url: "261105/overviews/NaviOverview-Norway_Oppland.mwm".into(),
                bytes: bytes.len() as u64,
                sha256: sha.clone(),
                scales: vec![7, 9],
                content_id: "cid-leaf-free".into(),
            };
            // Simulate a legacy leaves/ hardlink that must be scrubbed.
            let legacy = overview_leaf_link_path(&staging, &ov.region);
            fs::create_dir_all(legacy.parent().unwrap()).unwrap();
            fs::write(&legacy, b"stale").unwrap();
            let mwm = overview_mwm_path(&staging, &ov.region);
            fs::create_dir_all(mwm.parent().unwrap()).unwrap();
            fs::write(&mwm, bytes).unwrap();
            write_overview_meta(
                &overview_meta_path(&staging, &ov.region),
                &OverviewMetaOnDisk {
                    content_id: ov.content_id.clone(),
                    sha256: sha,
                    bytes: ov.bytes,
                },
            )
            .unwrap();
            assert!(overview_up_to_date(&staging, &ov));
            remove_legacy_overview_leaf_link(&staging, &ov.region);
            assert!(!legacy.is_file(), "legacy leaves hardlink must be removed");
            assert!(mwm.is_file(), "canonical overviews/ path kept");
            // Promote staging layout into a release tree for installed_leaf_ids.
            let release = super::super::storage::release_dir(data, "261105");
            fs::create_dir_all(release.join("leaves")).unwrap();
            fs::create_dir_all(release.join("overviews")).unwrap();
            fs::write(release.join("leaves/Norway_Oppland.mwm"), b"leaf").unwrap();
            fs::copy(&mwm, overview_mwm_path(&release, &ov.region)).unwrap();
            // Fake active.json so helpers that need an active release can run.
            let mwm_root = super::super::storage::MwmPaths::new(data).root;
            fs::create_dir_all(&mwm_root).unwrap();
            fs::write(mwm_root.join("active.json"), r#"{"version":"261105"}"#).unwrap();
            let ids = super::super::install::installed_leaf_ids(data, "261105");
            assert_eq!(ids, vec!["Norway_Oppland".to_string()]);
            assert!(
                !ids.iter().any(|id| id.starts_with("NaviOverview-")),
                "overviews must not appear in installed leaf / downloader lists"
            );
        });
    }

    #[test]
    fn sideload_writes_overviews_only() {
        with_mwm_client_override(Some(true), || {
            let dir = tempdir().unwrap();
            let data = dir.path();
            let mwm_root = super::super::storage::MwmPaths::new(data).root;
            fs::create_dir_all(mwm_root.join("releases/261105/leaves")).unwrap();
            fs::create_dir_all(mwm_root.join("releases/261105/overviews")).unwrap();
            fs::write(mwm_root.join("active.json"), r#"{"version":"261105"}"#).unwrap();
            let trial = dir.path().join("trial");
            fs::create_dir_all(&trial).unwrap();
            fs::write(trial.join("NaviOverview-Norway_Oppland.mwm"), b"trial-ov").unwrap();
            let n = sideload_overviews_from_dir(data, &trial).unwrap();
            assert_eq!(n, 1);
            assert!(overview_mwm_path(
                &super::super::storage::release_dir(data, "261105"),
                "Norway_Oppland"
            )
            .is_file());
            assert!(
                !overview_leaf_link_path(
                    &super::super::storage::release_dir(data, "261105"),
                    "Norway_Oppland"
                )
                .is_file(),
                "sideload must not place overviews under leaves/"
            );
        });
    }

    #[test]
    fn reuse_moves_same_content_id_across_releases() {
        with_mwm_client_override(Some(true), || {
            let dir = tempdir().unwrap();
            let data = dir.path();
            let bytes = b"overview-same-cid";
            let sha = sha256_hex_of_bytes(bytes);
            let ov = CatalogOverview {
                region: "Norway_Oppland".into(),
                file: "NaviOverview-Norway_Oppland.mwm".into(),
                url: "261122/NaviOverview-Norway_Oppland.mwm".into(),
                bytes: bytes.len() as u64,
                sha256: sha.clone(),
                scales: vec![7, 9],
                content_id: "prod-scandi-r4".into(),
            };
            let old = super::super::storage::release_dir(data, "261115");
            fs::create_dir_all(old.join("overviews")).unwrap();
            fs::write(overview_mwm_path(&old, &ov.region), bytes).unwrap();
            write_overview_meta(
                &overview_meta_path(&old, &ov.region),
                &OverviewMetaOnDisk {
                    content_id: ov.content_id.clone(),
                    sha256: sha.clone(),
                    bytes: ov.bytes,
                },
            )
            .unwrap();
            let new_rel = super::super::storage::release_dir(data, "261122");
            fs::create_dir_all(new_rel.join("overviews")).unwrap();
            assert!(try_reuse_overview_from_prior(data, &new_rel, &ov));
            assert!(overview_up_to_date(&new_rel, &ov));
            assert!(
                !overview_mwm_path(&old, &ov.region).is_file(),
                "same-cid reuse must move (not leave a source copy)"
            );
            assert!(!overview_meta_path(&old, &ov.region).is_file());
            // Changing content_id must not reuse the prior file as up-to-date.
            let mut changed = ov.clone();
            changed.content_id = "prod-scandi-r5".into();
            assert!(!overview_up_to_date(&new_rel, &changed));
        });
    }

    #[test]
    fn prune_drops_neighbour_when_no_installed_need() {
        let dir = tempdir().unwrap();
        let rel = super::super::storage::release_dir(dir.path(), "261105");
        fs::create_dir_all(rel.join("overviews")).unwrap();
        fs::write(overview_mwm_path(&rel, "Sweden_Bergslagen"), b"ov").unwrap();
        fs::write(overview_meta_path(&rel, "Sweden_Bergslagen"), b"{}").unwrap();
        let needed = BTreeSet::from(["Norway_Oppland".to_string()]);
        let freed = prune_unneeded_overviews(&rel, &needed);
        assert!(freed >= 2);
        assert!(!overview_mwm_path(&rel, "Sweden_Bergslagen").is_file());
    }
}
