//! Per-settlement weather samples for low-zoom map symbols.
//!
//! Deliberately separate from [`super::cache::WeatherCache`]'s single-row HUD
//! table (`weather_samples` CHECK id = 1). Extending that table would risk
//! regressing HUD upsert/nearest/meta semantics; a new table keeps the chip
//! path unmodified.
//!
//! Regional map symbols (place-source backed): settlements (`place:city` /
//! `town` / `village`), `place:island` points, `natural:peak`, and
//! `mountain_pass:yes` nodes. Island relations and unnamed / misnamed road
//! crossings that never appear in place-source are out of scope.
//!
//! # Decision 2/3 — display / qualification constants
//! - [`MAP_WEATHER_ZOOM_MAX`] = 12: visible at z12 and lower; hidden z13+.
//! - [`MAP_WEATHER_ICON_OFFSET_Y_PX`] = -40: fixed pixel offset above the
//!   place/peak marker so the icon never covers the dot or label.
//! - [`MAP_WEATHER_MIN_PIXEL_SPACING`] = 56: keep the proven city declutter.
//! - [`MAP_WEATHER_MAX_SYMBOLS`] = 48: soft display bound; priority + spacing
//!   do the real thinning (hard cap 10 was city-only Ostlandet).
//! - [`MAP_WEATHER_MIN_PEAK_ELE_M`] = 1000: qualify peaks with known elevation
//!   at/above this; unknown `ele` is kept so partial indexes do not drop majors.
//! - No island-area or settlement-population minimum (area not in index;
//!   population is tie-break only).
//!
//! # Throttle path
//! Same ~45 min jittered per-place interval and at most one HTTPS fetch per
//! map UI tick (~15 s). Thinning bounds on-screen icon count and request volume.
//!
//! # Selection order (priority + spacing + soft cap)
//! Candidates are sorted by weather priority rank (city → town → mountain
//! pass → village/island → peak), then population / prominence / elevation
//! within a rank. A greedy pass then applies pixel spacing and the soft cap.

use anyhow::{Context, Result};
use rusqlite::{params, Connection};
use serde::{Deserialize, Serialize};
use std::path::Path;

use crate::weather::cache::WeatherSample;
use crate::weather::providers::{fetch_weather, ProviderId};
use crate::weather::throttle::{
    jittered_interval_secs, ThrottleConfig, DEFAULT_ACTIVE_INTERVAL_SECS,
};

/// Legacy single-kind string kept for UniFFI compatibility; regional query uses
/// [`MAP_WEATHER_PLACE_KINDS`].
pub const MAP_WEATHER_PLACE_KIND: &str = "place:city";

/// Kinds drawn on the regional weather-symbols layer (place-source index).
pub const MAP_WEATHER_PLACE_KINDS: &[&str] = &[
    "place:city",
    "place:town",
    "place:village",
    "place:island",
    "natural:peak",
    "mountain_pass:yes",
];

/// Show map weather symbols only when MapLibre zoom is at or below this.
pub const MAP_WEATHER_ZOOM_MAX: f64 = 12.0;

/// Fixed horizontal pixel offset from the place/peak marker (MapLibre iconOffset).
pub const MAP_WEATHER_ICON_OFFSET_X_PX: f64 = 0.0;

/// Fixed vertical pixel offset (negative = above marker) so the icon clears
/// the place dot / label / peak marker.
pub const MAP_WEATHER_ICON_OFFSET_Y_PX: f64 = -40.0;

/// Skip a symbol if it would land within this many screen pixels of one already kept.
pub const MAP_WEATHER_MIN_PIXEL_SPACING: f64 = 56.0;

/// Soft cap on symbols drawn in one viewport after priority + spacing.
pub const MAP_WEATHER_MAX_SYMBOLS: usize = 48;

/// Minimum known peak elevation (metres) to qualify `natural:peak` candidates.
pub const MAP_WEATHER_MIN_PEAK_ELE_M: f64 = 1000.0;

/// Product default: map weather symbols OFF even when the main weather plugin is ON.
pub const MAP_WEATHER_SYMBOLS_DEFAULT_ENABLED: bool = false;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct WeatherPlaceSample {
    pub place_osm_id: i64,
    pub name: String,
    pub kind: String,
    pub sample: WeatherSample,
    /// Earliest unix time another network fetch is allowed for this place.
    pub next_fetch_unix: i64,
}

/// One place-index row considered for map weather symbols.
#[derive(Debug, Clone, PartialEq)]
pub struct MapWeatherCandidate {
    pub osm_id: i64,
    pub name: String,
    pub kind: String,
    pub lat: f64,
    pub lon: f64,
    pub population: Option<i64>,
    pub ele_m: Option<f64>,
    pub prominence_m: Option<f64>,
}

pub struct WeatherPlaceCache {
    conn: Connection,
}

impl WeatherPlaceCache {
    pub fn open(path: impl AsRef<Path>) -> Result<Self> {
        let conn = Connection::open(path).context("open weather sqlite for places")?;
        let cache = Self { conn };
        cache.migrate()?;
        Ok(cache)
    }

    pub fn open_in_memory() -> Result<Self> {
        let conn = Connection::open_in_memory()?;
        let cache = Self { conn };
        cache.migrate()?;
        Ok(cache)
    }

    fn migrate(&self) -> Result<()> {
        // Same DB file as HUD cache; create place table without touching weather_samples.
        self.conn.execute_batch(
            "
            CREATE TABLE IF NOT EXISTS weather_place_samples (
                place_osm_id INTEGER PRIMARY KEY NOT NULL,
                name TEXT NOT NULL,
                kind TEXT NOT NULL,
                lat REAL NOT NULL,
                lon REAL NOT NULL,
                icon_slug TEXT NOT NULL,
                temp_c REAL,
                wind_ms REAL,
                precip_mm REAL,
                pressure_hpa REAL,
                provider TEXT NOT NULL,
                fetched_at_unix INTEGER NOT NULL,
                observation_unix INTEGER,
                summary TEXT NOT NULL DEFAULT '',
                next_fetch_unix INTEGER NOT NULL,
                payload_json TEXT NOT NULL DEFAULT '{}'
            );
            CREATE INDEX IF NOT EXISTS idx_weather_place_latlon
                ON weather_place_samples(lat, lon);
            ",
        )?;
        Ok(())
    }

    pub fn get(&self, place_osm_id: i64) -> Option<WeatherPlaceSample> {
        self.conn
            .query_row(
                "SELECT payload_json FROM weather_place_samples WHERE place_osm_id = ?1",
                params![place_osm_id],
                |row| row.get::<_, String>(0),
            )
            .ok()
            .and_then(|j| serde_json::from_str(&j).ok())
    }

    pub fn upsert(&self, place: &WeatherPlaceSample) -> Result<()> {
        let payload = serde_json::to_string(place)?;
        let s = &place.sample;
        self.conn.execute(
            "INSERT INTO weather_place_samples (
                place_osm_id, name, kind, lat, lon, icon_slug, temp_c, wind_ms, precip_mm,
                pressure_hpa, provider, fetched_at_unix, observation_unix, summary,
                next_fetch_unix, payload_json
             ) VALUES (?1,?2,?3,?4,?5,?6,?7,?8,?9,?10,?11,?12,?13,?14,?15,?16)
             ON CONFLICT(place_osm_id) DO UPDATE SET
                name=excluded.name, kind=excluded.kind, lat=excluded.lat, lon=excluded.lon,
                icon_slug=excluded.icon_slug, temp_c=excluded.temp_c, wind_ms=excluded.wind_ms,
                precip_mm=excluded.precip_mm, pressure_hpa=excluded.pressure_hpa,
                provider=excluded.provider, fetched_at_unix=excluded.fetched_at_unix,
                observation_unix=excluded.observation_unix, summary=excluded.summary,
                next_fetch_unix=excluded.next_fetch_unix, payload_json=excluded.payload_json",
            params![
                place.place_osm_id,
                place.name,
                place.kind,
                s.lat,
                s.lon,
                s.icon_slug,
                s.temp_c,
                s.wind_ms,
                s.precip_mm,
                s.pressure_hpa,
                s.provider,
                s.fetched_at_unix,
                s.observation_unix,
                s.summary,
                place.next_fetch_unix,
                payload,
            ],
        )?;
        Ok(())
    }

    pub fn list_in_bbox(
        &self,
        min_lat: f64,
        min_lon: f64,
        max_lat: f64,
        max_lon: f64,
    ) -> Result<Vec<WeatherPlaceSample>> {
        let mut stmt = self.conn.prepare(
            "SELECT payload_json FROM weather_place_samples
             WHERE lat BETWEEN ?1 AND ?2 AND lon BETWEEN ?3 AND ?4",
        )?;
        let rows = stmt.query_map(params![min_lat, max_lat, min_lon, max_lon], |row| {
            row.get::<_, String>(0)
        })?;
        let mut out = Vec::new();
        for j in rows.flatten() {
            if let Ok(p) = serde_json::from_str(&j) {
                out.push(p);
            }
        }
        Ok(out)
    }
}

/// Whether a network fetch is due for this place under the per-place active interval.
pub fn place_fetch_due(existing: Option<&WeatherPlaceSample>, now_unix: i64) -> bool {
    match existing {
        None => true,
        Some(p) => now_unix >= p.next_fetch_unix,
    }
}

/// Mark sample stale when older than the active refresh cadence.
pub fn apply_stale_flag(sample: &mut WeatherSample, now_unix: i64) {
    let age = now_unix.saturating_sub(sample.fetched_at_unix);
    sample.stale = age > DEFAULT_ACTIVE_INTERVAL_SECS;
}

/// Fetch one place if due; otherwise return cached (possibly stale).
///
/// When `allow_network` is false, never opens a socket (used to pace at most one
/// fetch per map UI tick while still painting cached symbols).
pub fn refresh_place_if_allowed(
    cache: &WeatherPlaceCache,
    place_osm_id: i64,
    name: &str,
    kind: &str,
    lat: f64,
    lon: f64,
    weather_plugin_enabled: bool,
    map_symbols_enabled: bool,
    app_active: bool,
    allow_network: bool,
    now_unix: i64,
) -> PlaceRefreshResult {
    if !weather_plugin_enabled || !map_symbols_enabled {
        return PlaceRefreshResult {
            fetched: false,
            reason: "map_weather_disabled".into(),
            place: None,
        };
    }

    let existing = cache.get(place_osm_id);
    let serve_cache = |reason: &str, mut place: Option<WeatherPlaceSample>| {
        if let Some(ref mut p) = place {
            apply_stale_flag(&mut p.sample, now_unix);
        }
        PlaceRefreshResult {
            fetched: false,
            reason: reason.into(),
            place,
        }
    };

    if !app_active {
        return serve_cache("app_backgrounded", existing);
    }
    if !allow_network {
        return serve_cache(
            if place_fetch_due(existing.as_ref(), now_unix) {
                "paced_wait"
            } else {
                "place_throttled"
            },
            existing,
        );
    }
    if !place_fetch_due(existing.as_ref(), now_unix) {
        return serve_cache("place_throttled", existing);
    }

    match fetch_weather(lat, lon, None) {
        Ok(outcome) => {
            let mut sample = outcome.sample;
            sample.fetched_at_unix = now_unix;
            sample.stale = false;
            let next = now_unix + jittered_interval_secs(ThrottleConfig::default());
            let place = WeatherPlaceSample {
                place_osm_id,
                name: name.to_string(),
                kind: kind.to_string(),
                sample,
                next_fetch_unix: next,
            };
            let _ = cache.upsert(&place);
            log::info!(
                "weather_map: provider={} place={} id={} slug={}",
                outcome.provider.as_diag_str(),
                name,
                place_osm_id,
                place.sample.icon_slug
            );
            PlaceRefreshResult {
                fetched: true,
                reason: "fetched".into(),
                place: Some(place),
            }
        }
        Err(e) => {
            log::warn!("weather_map: fetch failed for {name}: {e}");
            serve_cache(&format!("fetch_error:{e}"), existing)
        }
    }
}

#[derive(Debug, Clone)]
pub struct PlaceRefreshResult {
    pub fetched: bool,
    pub reason: String,
    pub place: Option<WeatherPlaceSample>,
}

/// Priority rank for thinning (lower = kept first).
pub fn weather_priority_rank(kind: &str) -> u8 {
    match kind {
        "place:city" => 0,
        "place:town" => 1,
        "mountain_pass:yes" => 2,
        "place:village" | "place:island" => 3,
        "natural:peak" => 4,
        _ => 255,
    }
}

/// True when `kind` is eligible for the regional weather-symbols layer.
pub fn is_map_weather_kind(kind: &str) -> bool {
    MAP_WEATHER_PLACE_KINDS.contains(&kind)
}

/// Peak qualification: drop when elevation is known and below the minimum.
/// Unknown elevation is kept so partial indexes do not hide major peaks.
pub fn peak_qualifies_for_map_weather(kind: &str, ele_m: Option<f64>) -> bool {
    if kind != "natural:peak" {
        return true;
    }
    match ele_m {
        Some(e) => e >= MAP_WEATHER_MIN_PEAK_ELE_M,
        None => true,
    }
}

/// Acceptance / fixture name match: exact (case-insensitive) or simple
/// Norwegian definite-suffix alias (`Glittertind` ↔ `Glittertinden`).
pub fn weather_place_names_match(required: &str, actual: &str) -> bool {
    let a = required.trim().to_lowercase();
    let b = actual.trim().to_lowercase();
    if a.is_empty() || b.is_empty() {
        return false;
    }
    if a == b {
        return true;
    }
    if a.strip_suffix('n').is_some_and(|stem| stem == b)
        || b.strip_suffix('n').is_some_and(|stem| stem == a)
    {
        return true;
    }
    if a.strip_suffix("en").is_some_and(|stem| stem == b)
        || b.strip_suffix("en").is_some_and(|stem| stem == a)
    {
        return true;
    }
    false
}

fn metric_tie_break(c: &MapWeatherCandidate) -> (i64, i64) {
    // Higher population / prominence / elevation wins (negate for ascending sort).
    let pop = c.population.unwrap_or(0);
    let prom = c.prominence_m.map(|v| (v * 100.0) as i64).unwrap_or(0);
    let ele = c.ele_m.map(|v| (v * 100.0) as i64).unwrap_or(0);
    match c.kind.as_str() {
        "place:city" | "place:town" | "place:village" | "place:island" => (-pop, 0),
        "natural:peak" | "mountain_pass:yes" => {
            if prom != 0 {
                (-prom, -ele)
            } else {
                (-ele, 0)
            }
        }
        _ => (0, 0),
    }
}

fn candidate_sort_key(c: &MapWeatherCandidate) -> (u8, i64, i64, &str, i64) {
    let (m0, m1) = metric_tie_break(c);
    (
        weather_priority_rank(&c.kind),
        m0,
        m1,
        c.name.as_str(),
        c.osm_id,
    )
}

/// Declutter: keep up to `max` places with min screen-pixel spacing at `zoom`.
///
/// **Input must already be priority-ordered**. This function only applies the
/// greedy spacing filter and soft cap — it does not re-rank.
pub fn declutter_places_by_pixel_spacing(
    places: &[MapWeatherCandidate],
    zoom: f64,
    min_pixel_spacing: f64,
    max: usize,
) -> Vec<MapWeatherCandidate> {
    let mut kept: Vec<MapWeatherCandidate> = Vec::new();
    for p in places {
        if kept.len() >= max {
            break;
        }
        let ok = kept
            .iter()
            .all(|k| pixel_distance(p.lat, p.lon, k.lat, k.lon, zoom) >= min_pixel_spacing);
        if ok {
            kept.push(p.clone());
        }
    }
    kept
}

/// Rank by weather priority + metrics, then apply spacing + soft cap.
pub fn select_map_weather_places(
    places: &[MapWeatherCandidate],
    zoom: f64,
    min_pixel_spacing: f64,
    max: usize,
) -> Vec<MapWeatherCandidate> {
    let mut ranked: Vec<MapWeatherCandidate> = places
        .iter()
        .filter(|c| is_map_weather_kind(&c.kind))
        .filter(|c| peak_qualifies_for_map_weather(&c.kind, c.ele_m))
        .cloned()
        .collect();
    ranked.sort_by(|a, b| {
        let ka = candidate_sort_key(a);
        let kb = candidate_sort_key(b);
        ka.0.cmp(&kb.0)
            .then_with(|| ka.1.cmp(&kb.1))
            .then_with(|| ka.2.cmp(&kb.2))
            .then_with(|| ka.3.cmp(kb.3))
            .then_with(|| ka.4.cmp(&kb.4))
    });
    declutter_places_by_pixel_spacing(&ranked, zoom, min_pixel_spacing, max)
}

/// Convert a fixed pixel offset at `zoom` into a lat/lon delta (for renderers
/// that only accept geographic positions). Not used for MapLibre (iconOffset).
pub fn offset_lat_lon_by_pixels(
    lat: f64,
    lon: f64,
    zoom: f64,
    dx_px: f64,
    dy_px: f64,
) -> (f64, f64) {
    let scale = 512.0 * 2f64.powf(zoom);
    let (x, y) = mercator_norm(lat, lon);
    let nx = x + dx_px / scale;
    let ny = y + dy_px / scale;
    mercator_norm_inv(nx, ny)
}

fn pixel_distance(lat1: f64, lon1: f64, lat2: f64, lon2: f64, zoom: f64) -> f64 {
    // Web mercator, 512px tiles (MapLibre default).
    let scale = 512.0 * 2f64.powf(zoom);
    let (x1, y1) = mercator_norm(lat1, lon1);
    let (x2, y2) = mercator_norm(lat2, lon2);
    ((x1 - x2) * scale).hypot((y1 - y2) * scale)
}

fn mercator_norm(lat: f64, lon: f64) -> (f64, f64) {
    let x = (lon + 180.0) / 360.0;
    let siny = lat.to_radians().sin().clamp(-0.9999, 0.9999);
    let y = 0.5 - ((1.0 + siny) / (1.0 - siny)).ln() / (4.0 * std::f64::consts::PI);
    (x, y)
}

fn mercator_norm_inv(x: f64, y: f64) -> (f64, f64) {
    let lon = x * 360.0 - 180.0;
    let n = std::f64::consts::PI * (1.0 - 2.0 * y);
    let lat = (2.0 * n.exp().atan() - std::f64::consts::FRAC_PI_2).to_degrees();
    (lat, lon)
}

#[allow(dead_code)]
fn _provider_diag_ok(p: ProviderId) -> bool {
    !p.as_diag_str().contains("yr")
}

#[cfg(test)]
mod tests {
    use super::*;

    fn cand(
        id: i64,
        name: &str,
        kind: &str,
        lat: f64,
        lon: f64,
        pop: Option<i64>,
        ele: Option<f64>,
        prom: Option<f64>,
    ) -> MapWeatherCandidate {
        MapWeatherCandidate {
            osm_id: id,
            name: name.into(),
            kind: kind.into(),
            lat,
            lon,
            population: pop,
            ele_m: ele,
            prominence_m: prom,
        }
    }

    #[test]
    fn map_weather_symbols_default_off() {
        const _: () = assert!(!MAP_WEATHER_SYMBOLS_DEFAULT_ENABLED);
    }

    #[test]
    fn zoom_max_is_twelve() {
        assert_eq!(MAP_WEATHER_ZOOM_MAX, 12.0);
    }

    #[test]
    fn icon_offset_named_constants() {
        assert_eq!(MAP_WEATHER_ICON_OFFSET_X_PX, 0.0);
        assert_eq!(MAP_WEATHER_ICON_OFFSET_Y_PX, -40.0);
    }

    #[test]
    fn regional_kinds_include_town_village_island_peak_pass() {
        assert!(is_map_weather_kind("place:city"));
        assert!(is_map_weather_kind("place:town"));
        assert!(is_map_weather_kind("place:village"));
        assert!(is_map_weather_kind("place:island"));
        assert!(is_map_weather_kind("natural:peak"));
        assert!(is_map_weather_kind("mountain_pass:yes"));
        assert!(!is_map_weather_kind("place:islet"));
        assert!(!is_map_weather_kind("amenity:cafe"));
    }

    #[test]
    fn peak_ele_threshold() {
        assert!(peak_qualifies_for_map_weather("natural:peak", Some(1000.0)));
        assert!(peak_qualifies_for_map_weather("natural:peak", Some(2469.0)));
        assert!(!peak_qualifies_for_map_weather("natural:peak", Some(999.0)));
        assert!(peak_qualifies_for_map_weather("natural:peak", None));
        assert!(peak_qualifies_for_map_weather("place:city", Some(10.0)));
    }

    #[test]
    fn glittertind_alias_match() {
        assert!(weather_place_names_match("Glittertind", "Glittertinden"));
        assert!(weather_place_names_match("Glittertinden", "Glittertind"));
        assert!(weather_place_names_match("Snøhetta", "Snøhetta"));
        assert!(!weather_place_names_match("Galdhøpiggen", "Glittertinden"));
    }

    #[test]
    fn place_cache_independent_of_hud_row() {
        let path = tempfile::NamedTempFile::new().unwrap();
        let hud = crate::weather::WeatherCache::open(path.path()).unwrap();
        let places = WeatherPlaceCache::open(path.path()).unwrap();
        let s = WeatherSample {
            lat: 59.91,
            lon: 10.75,
            icon_slug: "clear-day".into(),
            temp_c: Some(1.0),
            wind_ms: None,
            precip_mm: None,
            pressure_hpa: None,
            provider: "met_norway".into(),
            fetched_at_unix: 100,
            observation_unix: None,
            stale: false,
            summary: "clear".into(),
        };
        hud.upsert_sample(&s).unwrap();
        places
            .upsert(&WeatherPlaceSample {
                place_osm_id: 42,
                name: "Oslo".into(),
                kind: "place:city".into(),
                sample: WeatherSample {
                    icon_slug: "rain".into(),
                    ..s.clone()
                },
                next_fetch_unix: 200,
            })
            .unwrap();
        assert_eq!(hud.latest().unwrap().icon_slug, "clear-day");
        assert_eq!(places.get(42).unwrap().sample.icon_slug, "rain");
    }

    #[test]
    fn priority_city_beats_nearby_peak() {
        // Same spot: city must win over peak under spacing.
        let places = vec![
            cand(
                1,
                "Peak",
                "natural:peak",
                60.0,
                10.0,
                None,
                Some(2000.0),
                Some(1500.0),
            ),
            cand(
                2,
                "Town",
                "place:city",
                60.0,
                10.0,
                Some(100_000),
                None,
                None,
            ),
        ];
        let kept = select_map_weather_places(&places, 12.0, 56.0, 10);
        assert_eq!(kept.len(), 1);
        assert_eq!(kept[0].osm_id, 2);
        assert_eq!(kept[0].kind, "place:city");
    }

    #[test]
    fn priority_order_across_kinds() {
        // Well-spaced so only priority order matters for the first few.
        let places = vec![
            cand(
                1,
                "PeakA",
                "natural:peak",
                61.0,
                8.0,
                None,
                Some(2400.0),
                None,
            ),
            cand(
                2,
                "Pass",
                "mountain_pass:yes",
                61.4,
                8.8,
                None,
                Some(1389.0),
                None,
            ),
            cand(
                3,
                "Vil",
                "place:village",
                60.7,
                10.8,
                Some(2000),
                None,
                None,
            ),
            cand(4, "Twn", "place:town", 60.7, 10.6, Some(8000), None, None),
            cand(
                5,
                "City",
                "place:city",
                59.9,
                10.7,
                Some(700_000),
                None,
                None,
            ),
        ];
        let kept = select_map_weather_places(&places, 8.0, 1.0, 5);
        let kinds: Vec<&str> = kept.iter().map(|c| c.kind.as_str()).collect();
        assert_eq!(
            kinds,
            vec![
                "place:city",
                "place:town",
                "mountain_pass:yes",
                "place:village",
                "natural:peak",
            ]
        );
    }

    #[test]
    fn declutter_drops_close_neighbours() {
        let places = vec![
            cand(1, "A", "place:city", 59.14, 9.65, Some(1), None, None),
            cand(2, "B", "place:city", 59.21, 9.61, Some(1), None, None),
            cand(3, "C", "place:city", 60.79, 11.07, Some(1), None, None),
        ];
        let kept = declutter_places_by_pixel_spacing(&places, 5.0, 56.0, 10);
        assert!(kept.len() < places.len());
        assert!(kept.iter().any(|p| p.osm_id == 1) || kept.iter().any(|p| p.osm_id == 2));
        assert!(kept.iter().any(|p| p.osm_id == 3));
    }

    #[test]
    fn soft_cap_trims_after_priority() {
        let mut places = Vec::new();
        for i in 0..20 {
            places.push(cand(
                i,
                &format!("City{i}"),
                "place:city",
                58.0 + f64::from(i as i32) * 0.5,
                8.0 + f64::from(i as i32) * 0.5,
                Some(1000 + i),
                None,
                None,
            ));
        }
        let kept = select_map_weather_places(&places, 8.0, 1.0, 10);
        assert_eq!(kept.len(), 10);
        // Higher population first within city rank.
        assert!(kept[0].population >= kept[1].population);
    }

    #[test]
    fn place_fetch_due_respects_next_fetch() {
        let p = WeatherPlaceSample {
            place_osm_id: 1,
            name: "Hamar".into(),
            kind: "place:city".into(),
            sample: WeatherSample {
                lat: 60.8,
                lon: 11.0,
                icon_slug: "cloudy".into(),
                temp_c: None,
                wind_ms: None,
                precip_mm: None,
                pressure_hpa: None,
                provider: "met_norway".into(),
                fetched_at_unix: 1000,
                observation_unix: None,
                stale: false,
                summary: "cloudy".into(),
            },
            next_fetch_unix: 2000,
        };
        assert!(!place_fetch_due(Some(&p), 1500));
        assert!(place_fetch_due(Some(&p), 2000));
        assert!(place_fetch_due(None, 0));
    }

    #[test]
    fn offset_pixels_moves_north_for_negative_y() {
        let (lat, lon) = offset_lat_lon_by_pixels(60.0, 10.0, 12.0, 0.0, -40.0);
        assert!((lon - 10.0).abs() < 1e-9, "x offset 0 must keep lon: {lon}");
        assert!(lat > 60.0, "negative y (up) must increase lat: {lat}");
    }
}
