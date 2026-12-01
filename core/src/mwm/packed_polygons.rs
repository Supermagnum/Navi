//! Read leaf limit rects from CoMaps `packed_polygons.bin` (INFO section).
//!
//! Layout matches `storage::CountryInfoReader`: FilesContainer with an `info`
//! tag holding a vector of `CountryDef` (id + obsolete-encoded mercator rect).
//! Used for overview neighbour selection without calling into the CoMaps shim.

use std::fs;
use std::path::Path;

/// Axis-aligned leaf border in CoMaps mercator degrees (x = lon, y = mercator).
#[derive(Debug, Clone, PartialEq)]
pub struct LeafRect {
    pub id: String,
    pub min_x: f64,
    pub min_y: f64,
    pub max_x: f64,
    pub max_y: f64,
}

impl LeafRect {
    pub fn expand(&self, meters: f64) -> (f64, f64, f64, f64) {
        let d = meters_to_mercator(meters);
        (
            self.min_x - d,
            self.min_y - d,
            self.max_x + d,
            self.max_y + d,
        )
    }

    pub fn intersects_expanded(&self, other: &LeafRect, buffer_m: f64) -> bool {
        let (a0, a1, a2, a3) = self.expand(buffer_m);
        !(a2 < other.min_x || other.max_x < a0 || a3 < other.min_y || other.max_y < a1)
    }
}

/// CoMaps `mercator::Bounds::kDegreesInMeter` (approx).
const DEGREES_IN_METER: f64 = 360.0 / 40_008_245.0;
const COORD_BITS: u8 = 30;
const MERC_MIN: f64 = -180.0;
const MERC_MAX: f64 = 180.0;

pub fn meters_to_mercator(meters: f64) -> f64 {
    meters * DEGREES_IN_METER
}

/// Load every leaf rect from `packed_polygons.bin`.
pub fn load_leaf_rects(path: &Path) -> Result<Vec<LeafRect>, String> {
    let bytes = fs::read(path).map_err(|e| format!("read {}: {e}", path.display()))?;
    parse_leaf_rects(&bytes)
}

pub fn parse_leaf_rects(bytes: &[u8]) -> Result<Vec<LeafRect>, String> {
    if bytes.len() < 8 {
        return Err("packed_polygons.bin too short".into());
    }
    let table_off = u64::from_le_bytes(bytes[0..8].try_into().unwrap()) as usize;
    if table_off >= bytes.len() {
        return Err("bad FilesContainer offset".into());
    }
    let mut i = table_off;
    let (tag_count, ni) = read_varuint(bytes, i)?;
    i = ni;
    let mut info_off = None;
    let mut info_size = 0usize;
    for _ in 0..tag_count {
        let (tag, ni) = read_string(bytes, i)?;
        i = ni;
        let (toff, ni) = read_varuint(bytes, i)?;
        i = ni;
        let (tsz, ni) = read_varuint(bytes, i)?;
        i = ni;
        if tag == "info" {
            info_off = Some(toff as usize);
            info_size = tsz as usize;
        }
    }
    let info_off = info_off.ok_or_else(|| "missing info section".to_string())?;
    let end = info_off
        .checked_add(info_size)
        .filter(|e| *e <= bytes.len())
        .ok_or_else(|| "info section out of range".to_string())?;
    parse_country_defs(&bytes[info_off..end])
}

fn parse_country_defs(sec: &[u8]) -> Result<Vec<LeafRect>, String> {
    let mut i = 0usize;
    let (n, ni) = read_varuint(sec, i)?;
    i = ni;
    let mut out = Vec::with_capacity(n as usize);
    for _ in 0..n {
        let (id, ni) = read_string(sec, i)?;
        i = ni;
        let (p1, ni) = read_varint(sec, i)?;
        i = ni;
        let (p2, ni) = read_varint(sec, i)?;
        i = ni;
        let (x1, y1) = int64_to_point(p1);
        let (x2, y2) = int64_to_point(p2);
        out.push(LeafRect {
            id,
            min_x: x1.min(x2),
            min_y: y1.min(y2),
            max_x: x1.max(x2),
            max_y: y1.max(y2),
        });
    }
    Ok(out)
}

fn read_varuint(buf: &[u8], mut i: usize) -> Result<(u64, usize), String> {
    let mut shift = 0u32;
    let mut n = 0u64;
    loop {
        if i >= buf.len() {
            return Err("truncated varuint".into());
        }
        let b = buf[i];
        i += 1;
        n |= u64::from(b & 0x7f) << shift;
        if b < 0x80 {
            return Ok((n, i));
        }
        shift += 7;
        if shift > 63 {
            return Err("varuint overflow".into());
        }
    }
}

fn read_varint(buf: &[u8], i: usize) -> Result<(i64, usize), String> {
    let (u, ni) = read_varuint(buf, i)?;
    let x = ((u >> 1) as i64) ^ (-((u & 1) as i64));
    Ok((x, ni))
}

fn read_string(buf: &[u8], i: usize) -> Result<(String, usize), String> {
    let (len, ni) = read_varuint(buf, i)?;
    let len = len as usize;
    let end = ni
        .checked_add(len)
        .filter(|e| *e <= buf.len())
        .ok_or_else(|| "truncated string".to_string())?;
    let s = std::str::from_utf8(&buf[ni..end])
        .map_err(|e| format!("utf8: {e}"))?
        .to_string();
    Ok((s, end))
}

fn bitwise_split(v: u64) -> (u32, u32) {
    // Inverse of CoMaps bits::BitwiseMerge: even bits → x, odd bits → y.
    let mut x = 0u32;
    let mut y = 0u32;
    for bit in 0..32 {
        if v & (1u64 << (2 * bit)) != 0 {
            x |= 1u32 << bit;
        }
        if v & (1u64 << (2 * bit + 1)) != 0 {
            y |= 1u32 << bit;
        }
    }
    (x, y)
}

fn uint32_to_double(v: u32, min_v: f64, max_v: f64, coord_bits: u8) -> f64 {
    let max_val = ((1u64 << coord_bits) - 1) as f64;
    min_v + (max_v - min_v) * (f64::from(v) / max_val)
}

fn int64_to_point(v: i64) -> (f64, f64) {
    let (ux, uy) = bitwise_split(v as u64);
    (
        uint32_to_double(ux, MERC_MIN, MERC_MAX, COORD_BITS),
        uint32_to_double(uy, MERC_MIN, MERC_MAX, COORD_BITS),
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    fn fixture_path() -> Option<std::path::PathBuf> {
        let p = Path::new(env!("CARGO_MANIFEST_DIR"))
            .join("../third_party/comaps/data/packed_polygons.bin");
        p.is_file().then_some(p)
    }

    #[test]
    fn parses_norway_oppland_rect() {
        let Some(path) = fixture_path() else {
            eprintln!("skip: packed_polygons.bin not vendored");
            return;
        };
        let rects = load_leaf_rects(&path).expect("parse");
        assert!(rects.len() > 100);
        let oppland = rects
            .iter()
            .find(|r| r.id == "Norway_Oppland")
            .expect("Oppland");
        assert!(oppland.min_x > 5.0 && oppland.max_x < 15.0);
        assert!(oppland.min_y > 70.0 && oppland.max_y < 85.0);
    }
}
