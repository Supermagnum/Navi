//! Road network graph construction and elevation reweighting.
//!
//! ## Graph engine choice
//!
//! [`routx`] was evaluated for on-device OSM routing. This pass uses
//! [`osm4routing`] (the Rust rewrite of osm4routing2) plus [`pathfinding`] because:
//!
//! - We need a post-build edge reweighting pass for eco-mode energy costs.
//! - `osm4routing` exposes full edge geometry and tags for custom profile filtering.
//! - Edge weights are mutable in our adjacency structure after the initial graph build.
//!
//! `routx` remains a valid alternative if its profile/tag API grows; swap the builder
//! in [`builder`] without changing elevation or rest logic.

mod bbox_build;
mod bike_suitability;
mod builder;
mod cache;
mod network_pref;
mod reweight;
mod road_near;
mod surface_quality;

pub use bbox_build::TiledBuildTimings;
pub use bike_suitability::{
    apply_bike_suitability, apply_bike_suitability_from_pbf, apply_bike_surface_preference,
    edge_bike_soft_multiplier, load_way_terrain_tags, tags_unsuitable_for, way_id_from_edge_id,
    BikeCapability,
};
pub use builder::{
    append_seasonal_closure_report, clearance_restriction_user_message,
    drop_pack_edges_replaced_by_overlay_ferry, edge_is_motorway_grade, ferry_base_weight_m,
    ferry_base_weight_m_with_interval, ferry_crossing_and_wait_min, ferry_crossing_minutes,
    ferry_drive_equiv_m_per_s, ferry_wait_minutes, format_route_avoidance_report,
    highway_is_motorway, is_construction_or_proposed_highway, is_tunnel_tag, max_waypoint_snap_m,
    nearest_clearance_block_message, options_need_filtered_components_pub,
    pack_edge_matches_overlay_ferry, parse_metric, profile_locks_avoid_motorways,
    profile_locks_avoid_tunnels, rewire_overlay_ferry_ends_to_nearest_pack, road_base_weight_m,
    time_base_weight_for_edge, GraphEdge, PathSearchStats, RouteGraph, RouteOptions,
    RoutingProfile, SnapRole, SnapTooFar, TravelHit, WetlandApplyStats,
    FERRY_CAR_BOARDING_PENALTY_MIN, FERRY_DRIVE_EQUIV_KMH, FERRY_FALLBACK_SPEED_KMH,
    FERRY_WAIT_CROSSING_FRACTION, FERRY_WAIT_FLOOR_MIN,
};
pub use cache::{
    graph_cache_path, load_or_build_reweighted, load_or_build_reweighted_bbox,
    load_reweighted_graph, save_reweighted_graph, GraphCacheFingerprint,
};
pub use network_pref::{
    apply_official_network_preference, apply_slow_road_preference, difficulty_notes_for_path,
    is_official_route_relation, is_pilgrim_route_relation, load_named_route_entries,
    load_official_network_way_ids, load_pilgrim_route_way_ids, load_way_difficulty_tags,
    slow_road_edge_multiplier, NamedRouteEntry, OfficialNetworkKind, HIGH_SPEED_ROAD_KMH,
    HIGH_SPEED_ROAD_PENALTY, NON_NETWORK_PENALTY,
};
pub use reweight::{compute_eco_weights, eco_joules_for_edge, reweight_graph_for_eco};
pub use road_near::{
    edge_distance_m, nearest_road_hit, nearest_road_label, NearestRoadHit, RoadLabelSticky,
    RoadNodeIndex,
};
pub use surface_quality::{
    apply_surface_preference, apply_surface_quality_from_pbf, best_incident_surface,
    classify_surface_tags, edge_has_posted_maxspeed, edge_highway_class_multiplier,
    edge_maxspeed_multiplier, edge_motor_soft_multiplier, edge_rough_surface_speed_factor,
    edge_surface_multiplier, infer_surface_from_highway, surface_transition_cost_m,
    worst_incident_surface, MotorSoftCostProfile, SurfaceQuality, SurfaceRoutingMode,
    HIGHWAY_CLASS_SECONDARY, MAXSPEED_MISSING_CAR, MAXSPEED_MISSING_TRUCK,
    SNAP_VIRTUAL_APPROACH_SURFACE, SURFACE_MARGINAL_EDGE_PENALTY, SURFACE_MARGINAL_MOBILE_HOME,
    SURFACE_MARGINAL_MOTORCYCLE, SURFACE_MARGINAL_TRUCK, SURFACE_POOR_EDGE_PENALTY,
    SURFACE_POOR_MOBILE_HOME, SURFACE_POOR_MOTORCYCLE, SURFACE_POOR_TRUCK,
    SURFACE_TRANSITION_MAX_CLASS_DROP, SURFACE_TRANSITION_PENALTY_M, SURFACE_UNKNOWN_EDGE_PENALTY,
};
