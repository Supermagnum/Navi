//! On-device MWM + sidecar directory layout.

use std::fs;
use std::path::{Path, PathBuf};

/// Root directory name under the app `data_dir`.
pub const MWM_ROOT: &str = "mwm";
pub const ACTIVE_FILE: &str = "active.json";
/// Records which CoMaps release the root `World*.mwm` overlays belong to.
pub const WORLD_RELEASE_FILE: &str = "world-release.json";
pub const WORLD_MWM_FILE: &str = "World.mwm";
pub const WORLD_COASTS_MWM_FILE: &str = "WorldCoasts.mwm";
/// Prefix for region overview MWMs (`NaviOverview-<region>.mwm`). Must not start with `World`.
pub const OVERVIEW_FILE_PREFIX: &str = "NaviOverview-";

#[derive(Debug, Clone)]
pub struct MwmPaths {
    pub root: PathBuf,
}

impl MwmPaths {
    pub fn new(data_dir: &Path) -> Self {
        Self {
            root: data_dir.join(MWM_ROOT),
        }
    }

    pub fn active_file(&self) -> PathBuf {
        self.root.join(ACTIVE_FILE)
    }

    pub fn world_release_file(&self) -> PathBuf {
        self.root.join(WORLD_RELEASE_FILE)
    }

    pub fn world_mwm(&self) -> PathBuf {
        self.root.join(WORLD_MWM_FILE)
    }

    pub fn world_coasts_mwm(&self) -> PathBuf {
        self.root.join(WORLD_COASTS_MWM_FILE)
    }

    pub fn releases(&self) -> PathBuf {
        self.root.join("releases")
    }

    pub fn staging(&self) -> PathBuf {
        self.root.join("staging")
    }

    pub fn migration_cache(&self) -> PathBuf {
        self.root.join("migration-cache")
    }

    pub fn release(&self, version: &str) -> PathBuf {
        self.releases().join(version)
    }

    pub fn staging_release(&self, version: &str) -> PathBuf {
        self.staging().join(version)
    }
}

pub fn active_path(data_dir: &Path) -> PathBuf {
    MwmPaths::new(data_dir).active_file()
}

pub fn release_dir(data_dir: &Path, version: &str) -> PathBuf {
    MwmPaths::new(data_dir).release(version)
}

pub fn staging_dir(data_dir: &Path, version: &str) -> PathBuf {
    MwmPaths::new(data_dir).staging_release(version)
}

pub fn leaf_mwm_path(release_or_staging: &Path, leaf_id: &str) -> PathBuf {
    release_or_staging
        .join("leaves")
        .join(format!("{leaf_id}.mwm"))
}

pub fn leaf_sidecar_path(release_or_staging: &Path, leaf_id: &str) -> PathBuf {
    release_or_staging
        .join("sidecars")
        .join(format!("{leaf_id}.navi-sidecar.v1.zst"))
}

/// Country-file name for a region overview (`NaviOverview-<region>`).
pub fn overview_country_id(region_id: &str) -> String {
    format!("{OVERVIEW_FILE_PREFIX}{region_id}")
}

/// True when `name` is a Navi region overview (draw-only World-type MWM).
pub fn is_overview_country_id(name: &str) -> bool {
    name.starts_with(OVERVIEW_FILE_PREFIX)
}

/// Canonical overview MWM path under `releases/{ver}/overviews/`.
pub fn overview_mwm_path(release_or_staging: &Path, region_id: &str) -> PathBuf {
    release_or_staging
        .join("overviews")
        .join(format!("{}.mwm", overview_country_id(region_id)))
}

/// Sidecar JSON next to the overview MWM that stores `content_id` for skip-download.
pub fn overview_meta_path(release_or_staging: &Path, region_id: &str) -> PathBuf {
    release_or_staging
        .join("overviews")
        .join(format!("{}.meta.json", overview_country_id(region_id)))
}

/// Legacy path under `leaves/` used by early builds that hardlinked overviews
/// into the CoMaps Storage scan tree. Current installs keep overviews only
/// under [`overview_mwm_path`] and register them via Framework::RegisterMap.
pub fn overview_leaf_link_path(release_or_staging: &Path, region_id: &str) -> PathBuf {
    release_or_staging
        .join("leaves")
        .join(format!("{}.mwm", overview_country_id(region_id)))
}

/// One-time / startup scrub: delete any `NaviOverview-*.mwm` files or hardlinks
/// left under `releases/{active}/leaves/` by older builds. Returns how many
/// paths were removed.
pub fn scrub_legacy_overview_leaves(data_dir: &Path) -> usize {
    let Ok(Some(active)) = super::release::read_active_version(data_dir) else {
        return 0;
    };
    let leaves = release_dir(data_dir, &active.version).join("leaves");
    let Ok(rd) = fs::read_dir(&leaves) else {
        return 0;
    };
    let mut n = 0usize;
    for entry in rd.flatten() {
        let name = entry.file_name();
        let name = name.to_string_lossy();
        if !name.starts_with(OVERVIEW_FILE_PREFIX) || !name.ends_with(".mwm") {
            continue;
        }
        let path = entry.path();
        if path.is_file() && fs::remove_file(&path).is_ok() {
            n += 1;
        }
    }
    n
}

pub fn catalog_snapshot_path(release_or_staging: &Path) -> PathBuf {
    release_or_staging.join("catalog.json")
}

pub fn attribution_json_path(release_or_staging: &Path) -> PathBuf {
    release_or_staging.join("attribution.json")
}

pub fn attribution_md_path(release_or_staging: &Path) -> PathBuf {
    release_or_staging.join("ATTRIBUTION.md")
}

pub fn world_release_path(data_dir: &Path) -> PathBuf {
    MwmPaths::new(data_dir).world_release_file()
}

pub fn world_mwm_path(data_dir: &Path) -> PathBuf {
    MwmPaths::new(data_dir).world_mwm()
}

pub fn world_coasts_mwm_path(data_dir: &Path) -> PathBuf {
    MwmPaths::new(data_dir).world_coasts_mwm()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn layout_paths() {
        let root = Path::new("/data");
        let p = MwmPaths::new(root);
        assert_eq!(p.root, PathBuf::from("/data/mwm"));
        assert_eq!(
            leaf_mwm_path(&p.release("261105"), "Norway_Hedmark"),
            PathBuf::from("/data/mwm/releases/261105/leaves/Norway_Hedmark.mwm")
        );
        assert_eq!(
            leaf_sidecar_path(&p.staging_release("261105"), "Norway_Hedmark"),
            PathBuf::from("/data/mwm/staging/261105/sidecars/Norway_Hedmark.navi-sidecar.v1.zst")
        );
        assert_eq!(
            overview_mwm_path(&p.release("261105"), "Norway_Oppland"),
            PathBuf::from("/data/mwm/releases/261105/overviews/NaviOverview-Norway_Oppland.mwm")
        );
        assert_eq!(
            overview_leaf_link_path(&p.release("261105"), "Norway_Oppland"),
            PathBuf::from("/data/mwm/releases/261105/leaves/NaviOverview-Norway_Oppland.mwm")
        );
        assert!(is_overview_country_id("NaviOverview-Norway_Oppland"));
        assert!(!is_overview_country_id("World"));
        assert_eq!(p.world_mwm(), PathBuf::from("/data/mwm/World.mwm"));
        assert_eq!(
            p.world_coasts_mwm(),
            PathBuf::from("/data/mwm/WorldCoasts.mwm")
        );
        assert_eq!(
            p.world_release_file(),
            PathBuf::from("/data/mwm/world-release.json")
        );
    }

    #[test]
    fn scrub_removes_legacy_overview_leaves_only() {
        use crate::mwm::release::write_active_version;
        use tempfile::tempdir;

        let dir = tempdir().unwrap();
        write_active_version(dir.path(), "261105").unwrap();
        let leaves = release_dir(dir.path(), "261105").join("leaves");
        fs::create_dir_all(&leaves).unwrap();
        fs::write(leaves.join("Norway_Hedmark.mwm"), b"leaf").unwrap();
        fs::write(leaves.join("NaviOverview-Norway_Hedmark.mwm"), b"ov1").unwrap();
        fs::write(leaves.join("NaviOverview-Norway_Oppland.mwm"), b"ov2").unwrap();
        assert_eq!(scrub_legacy_overview_leaves(dir.path()), 2);
        assert!(leaves.join("Norway_Hedmark.mwm").is_file());
        assert!(!leaves.join("NaviOverview-Norway_Hedmark.mwm").is_file());
        assert!(!leaves.join("NaviOverview-Norway_Oppland.mwm").is_file());
        assert_eq!(scrub_legacy_overview_leaves(dir.path()), 0);
    }
}
