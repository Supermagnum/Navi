package no.navi.app

import uniffi.navi.TravelProfile

/**
 * Same aggregate eco energy model as [no.navi] core EcoConfig: flat rolling +
 * drag energy plus climb PE. Used to score MWM polylines when CoMaps has no
 * per-edge joule weights.
 */
internal object MwmEcoEnergy {
    private const val AIR_DENSITY = 1.225
    private const val GRAVITY = 9.80665
    private const val ROLLING = 0.015
    private const val CRUISE_M_S = 25.0

    fun tripEnergyJ(
        profile: TravelProfile,
        distanceM: Double,
        climbM: Double,
        descentM: Double,
    ): Double {
        val p = params(profile)
        val fRolling = ROLLING * p.massKg * GRAVITY
        val fDrag = 0.5 * AIR_DENSITY * p.cd * p.areaM2 * CRUISE_M_S * CRUISE_M_S
        val flat = (fRolling + fDrag) * distanceM.coerceAtLeast(0.0)
        val pe = p.massKg * GRAVITY * climbM.coerceAtLeast(0.0)
        val regen = p.regen * p.massKg * GRAVITY * descentM.coerceAtLeast(0.0)
        return (flat + pe - regen).coerceAtLeast(flat * 0.01)
    }

    private data class Params(
        val cd: Double,
        val areaM2: Double,
        val massKg: Double,
        val regen: Double,
    )

    private fun params(profile: TravelProfile): Params =
        when (profile) {
            TravelProfile.MOTORCYCLE -> Params(0.65, 0.60, 220.0, 0.0)
            TravelProfile.MOTORCYCLE_ELECTRIC -> Params(0.65, 0.60, 220.0, 0.4)
            TravelProfile.CAR, TravelProfile.CAR_ELECTRIC ->
                Params(0.28, 2.2, 1500.0, if (profile == TravelProfile.CAR_ELECTRIC) 0.4 else 0.0)
            TravelProfile.BICYCLE, TravelProfile.BICYCLE_ELECTRIC ->
                Params(0.9, 0.55, 100.0, if (profile == TravelProfile.BICYCLE_ELECTRIC) 0.4 else 0.0)
            else -> Params(0.32, 2.2, 1500.0, 0.0)
        }
}
