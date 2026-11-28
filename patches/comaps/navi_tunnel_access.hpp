#pragma once
// Navi tunnel access / soft-avoid for CoMaps estimators.
//
// Non-motor (Pedestrian / Bicycle): HardAvoid ×1e6 unless the tunnel has
// at least one of:
//   - hwtag|yesfoot (hiking) or hwtag|yesbicycle (bike)  [foot/bicycle=yes|designated]
//   - a sidewalk type (highway|footway|sidewalk), or yesfoot from sidewalk=* encoding
//   - highway = footway / cycleway / path
//
// Car (soft avoid when UI toggle is on): ×kTunnelSoftAvoidMult. Finite so
// tunnel-only destinations stay reachable; severe enough that short E6
// tunnels (Skarpsnotunnelen) lose to a surface alternative.

#include "routing/geometry.hpp"
#include "routing/segment.hpp"

#include "routing_common/vehicle_model.hpp"

#include <atomic>

namespace navi_spike
{

inline constexpr double kTunnelHardAvoidMult = 1.0e6;
/** Match Rust `TUNNEL_AVOID_PENALTY_MULT` — short motorway tunnels stay cheap at ×50. */
inline constexpr double kTunnelSoftAvoidMult = 500.0;

inline std::atomic<bool> & AvoidTunnelsSoftFlag()
{
  static std::atomic<bool> flag{false};
  return flag;
}

inline void SetAvoidTunnelsSoft(bool on) { AvoidTunnelsSoftFlag().store(on, std::memory_order_relaxed); }

inline bool AvoidTunnelsSoftEnabled() { return AvoidTunnelsSoftFlag().load(std::memory_order_relaxed); }

inline bool IsPedestrianOrCyclePathHighway(std::optional<routing::HighwayType> hw)
{
  if (!hw)
    return false;
  using routing::HighwayType;
  return *hw == HighwayType::HighwayFootway || *hw == HighwayType::HighwayCycleway ||
         *hw == HighwayType::HighwayPath;
}

/** Hiking / pedestrian: yesfoot, sidewalk type, or footway/cycleway/path. */
inline bool TunnelAllowedForPedestrian(routing::RoadGeometry const & road)
{
  if (!road.IsTunnel())
    return true;
  if (IsPedestrianOrCyclePathHighway(road.GetHighwayType()))
    return true;
  if (road.HasSidewalkType())
    return true;
  return road.HasYesFoot();
}

/** Bicycle / e-bike: yesbicycle, sidewalk type, or footway/cycleway/path. */
inline bool TunnelAllowedForBicycle(routing::RoadGeometry const & road)
{
  if (!road.IsTunnel())
    return true;
  if (IsPedestrianOrCyclePathHighway(road.GetHighwayType()))
    return true;
  if (road.HasSidewalkType())
    return true;
  return road.HasYesBicycle();
}

inline double ApplyPedestrianTunnelAccessCost(routing::RoadGeometry const & road, double weightSeconds)
{
  if (TunnelAllowedForPedestrian(road))
    return weightSeconds;
  return weightSeconds * kTunnelHardAvoidMult;
}

inline double ApplyBicycleTunnelAccessCost(routing::RoadGeometry const & road, double weightSeconds)
{
  if (TunnelAllowedForBicycle(road))
    return weightSeconds;
  return weightSeconds * kTunnelHardAvoidMult;
}

/** Soft-avoid for car / motorcycle when the UI toggle is on. */
inline double ApplyCarTunnelSoftAvoidCost(routing::RoadGeometry const & road, double weightSeconds)
{
  if (!AvoidTunnelsSoftEnabled() || !road.IsTunnel())
    return weightSeconds;
  return weightSeconds * kTunnelSoftAvoidMult;
}

}  // namespace navi_spike
