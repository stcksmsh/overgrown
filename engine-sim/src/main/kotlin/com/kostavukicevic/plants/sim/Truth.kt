// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.sim

import com.kostavukicevic.plants.engine.Place
import com.kostavukicevic.plants.engine.Plant
import com.kostavukicevic.plants.engine.PotMaterial
import com.kostavukicevic.plants.engine.RainExposure
import com.kostavukicevic.plants.engine.Solar
import com.kostavukicevic.plants.engine.WaterBalance
import com.kostavukicevic.plants.engine.WaterStrategy
import kotlinx.datetime.LocalDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** One day of observed weather from the archive. */
data class ObsDay(
    val date: LocalDate,
    val tMaxC: Double,
    val tMinC: Double,
    val precipitationMm: Double,
    val windMs: Double,
    val rhPct: Double,
    /** FAO Penman-Monteith ET0 from real radiation, wind and humidity. */
    val et0Mm: Double,
    /** Measured shortwave radiation, MJ m-2; NaN where a test gives none. */
    val radiationMj: Double = Double.NaN,
)

/**
 * The simulated plant's real behaviour. Deliberately richer than the engine, so that a good
 * result is not the engine recognising its own equations:
 * - hourly demand shaped by sun angle and vapour-pressure deficit, scaled by Penman-Monteith ET0
 *   (wind, humidity, radiation) instead of the engine's Hargreaves or provider value alone;
 * - a plant coefficient, bucket size, pot-wall loss, rain capture and wind sensitivity drawn
 *   at random from wide ranges;
 * - uptake that falls as the soil dries (stomata close), with its own threshold and floor;
 * - rain at a random hour, with the first millimetre intercepted by the canopy;
 * - evaporation from the pot top, the engine's FAO-56 form (D117) with every number drawn from a wide range,
 *   hour by hour;
 * - water above the settled full weight after a drained watering or rain on a full pot, which meets the day's
 *   demand first and drains away hour by hour (D120), its amount and rate drawn from wide ranges.
 */
data class TruthPlant(
    val plant: Plant,
    val availableWaterFraction: Double,
    val coefficient: Double,
    val materialFactor: Double,
    val rainCapture: Double,
    val windSensitivity: Double,
    /** Indoor only. */
    val trueLux: Double,
    val lightExponent: Double,
    val indoorUseMultiplier: Double,
    /** Share of the reservoir a watering restores; below 1 only for indoor plants left to dry. */
    val rewettingShare: Double,
    /** Share of the study's indoor use; below 1 only for indoor plants left to dry. */
    val indoorDryUseShare: Double,
    /** Depth of the top layer that evaporates, cm. */
    val surfaceDepthCm: Double,
    /** Readily evaporable share of the layer's water. */
    val surfaceRewShare: Double,
    /** Stage-1 evaporation from an exposed indoor pot top, mm/day. */
    val surfaceIndoorMm: Double,
    /** Most of the pot top a canopy shades. */
    val surfaceShadeMax: Double,
    /** FAO-56 Kc max, outdoor pots. */
    val kcMax: Double,
    /** Water above the settled full weight a drained watering of a moist pot leaves, share of [capacityMl]. */
    val excessShare: Double,
    /** Share of the excess that drains or evaporates each day, whatever the plant uses. */
    val excessDrainPerDay: Double,
    /** Share of [excessShare] the mix takes up when watered dry; it re-wets poorly once dry. */
    val excessShareWhenDry: Double,
    /** How sharply the taken-up excess falls as the mix dries; 1 is linear in depletion, more falls faster at first. */
    val excessDryingExponent: Double,
    /** Indoor only: the window's direction, degrees from south with west positive (PVGIS), any angle. */
    val windowAzimuthDeg: Double = 0.0,
    /** Indoor only: how much of the window's direct sun reaches the plant, against the diffuse light. */
    val windowWeight: Double = 0.0,
    /**
     * The day [trueLux] was measured. Null keeps the older truth, light from day length alone; set, the light follows
     * the window and the measured weather (D141).
     */
    val lightSetOn: LocalDate? = null,
    /** The site's mean Rs/Ra, so [trueLux] stands for a day of typical weather, not the set day's own clouds. */
    val siteClearness: Double = 1.0,
) {
    /**
     * Water above the settled full weight just after a drained watering of the pot at [depletionBefore], ml; none
     * without drainage holes. It is held in the part of the pot a watering wets, the true bucket, and a drier mix holds
     * less of the water poured through it.
     */
    fun excessMl(depletionBefore: Double): Double {
        if (!plant.pot.drainageHoles) return 0.0
        val taken = excessShareWhenDry + (1 - excessShareWhenDry) * (1 - depletionBefore.coerceIn(0.0, 1.0)).pow(excessDryingExponent)
        return capacityMl * excessShare * taken
    }

    val capacityMl: Double get() = plant.pot.substrateVolumeL * 1000 * availableWaterFraction * rewettingShare

    /** Water the top layer can lose to evaporation, ml; never more than the bucket. */
    val surfaceLayerMl: Double get() {
        val depth = kotlin.math.min(surfaceDepthCm, WaterBalance.potHeightCm(plant.pot))
        return kotlin.math.min(WaterBalance.potTopAreaM2(plant.pot) * 10_000 * depth * availableWaterFraction, capacityMl)
    }

    companion object {
        fun draw(plant: Plant, rng: Random): TruthPlant {
            val terracotta = plant.pot.material == PotMaterial.UNGLAZED_TERRACOTTA || plant.pot.material == PotMaterial.POROUS
            val place = plant.place
            val capture = when ((place as? Place.Outdoor)?.rainExposure) {
                RainExposure.OPEN -> rng.uniform(0.6, 1.0)
                RainExposure.PARTIAL -> rng.uniform(0.15, 0.8)
                RainExposure.COVERED -> rng.uniform(0.0, 0.1)
                null -> 0.0
            }
            val dries = WaterBalance.dryingShare(plant) < 1.0
            val lux = if (place is Place.Indoor) (place.lux ?: WaterBalance.typicalLux(place.lightClass)) * rng.uniform(0.5, 2.0) else 0.0
            return TruthPlant(
                plant = plant,
                availableWaterFraction = rng.uniform(0.25, 0.35),
                coefficient = rng.uniform(0.35, 1.2),
                materialFactor = if (terracotta) rng.uniform(1.05, 1.45) else rng.uniform(0.95, 1.05),
                rainCapture = capture,
                windSensitivity = rng.uniform(0.0, 0.3),
                trueLux = lux,
                lightExponent = rng.uniform(0.75, 0.95),
                indoorUseMultiplier = exp(rng.gaussian() * 0.4),
                // Drawn after the draws older than it and only where it applies, so the other plants keep their
                // draws. Wider than and centred above the engine's drying shares, so the engine is not graded
                // against itself. A plant left to dry fully reaches down to 0.3, below the field pot that kept 0.35 (D142).
                rewettingShare = if (dries) rng.uniform(if (plant.profile.waterStrategy == WaterStrategy.DRY_OUT_FULLY) 0.3 else 0.4, 1.0) else 1.0,
                // Sim assumption, not a FACT (D113, recentred in D117). Indoor pots left to dry used about a third of
                // what the 73 ml study level predicts: field pots P (31 g/day wet against 96 predicted) and S (4.5
                // against 14), D107. Since D117 the truth's 31 g/day for P is uptake plus surface evaporation (about
                // 15 ml at the truth's middle values), so uptake alone is centred on 0.15 of the study level and the
                // median of P's whole wet day lands on the weighing (IndoorTruthTest). The range is wide, and with the
                // use multiplier the spread reaches well above and below the engine, so the engine is not graded
                // against its own prior. Drawn after the older draws, so every other one keeps its value.
                indoorDryUseShare = if (dries) rng.uniform(0.04, 0.26) else 1.0,
                // Sim assumptions around the engine's PRIORs (D117), each range wider than the engine's value on
                // both sides: layer 1-3 cm (engine 2), REW share 0.2-0.55 (0.4), indoor rate 1-4 mm/day (2, the
                // planner's range), canopy shade 0.25-0.75 (0.5), Kc max 1.05-1.30 (1.2, FAO-56's range).
                // Drawn after every older draw, so those keep their values.
                surfaceDepthCm = rng.uniform(1.0, 3.0),
                surfaceRewShare = rng.uniform(0.2, 0.55),
                surfaceIndoorMm = rng.uniform(1.0, 4.0),
                surfaceShadeMax = rng.uniform(0.25, 0.75),
                kcMax = rng.uniform(1.05, 1.3),
                // Sim assumptions (D141, docs/research/seasonal-light.md section 7): any window direction, not just the
                // four the person can answer, and a direct-sun weight wider than the engine's PRIOR range (0.69-1.55)
                // on both sides, so the engine is not graded against its own window model. Drawn after every older
                // draw and only indoors, so every other plant keeps its values.
                windowAzimuthDeg = if (place is Place.Indoor) rng.uniform(-180.0, 180.0) else 0.0,
                windowWeight = if (place is Place.Indoor) rng.uniform(0.3, 2.5) else 0.0,
                // Sim assumptions around the engine's PRIORs (D120), drawn after every older draw. The excess share of
                // a moist pot spans 0.15-0.45 of its true bucket (engine 0.2) and drains 0.4-0.7 of itself a day (engine
                // 0.5). A pot watered dry takes up 0.1-0.6 of that (the papers' driest peat: 0.26 and 0.38), falling
                // with depletion along a curve from linear to as sharp as Schulker et al. (2020)'s peat, whose uptake
                // collapses within the driest part of its range (exponent 1-8). The engine assumes no fall: its bucket
                // ends wetter than where peat's uptake falls (D120). The share is the mix's; the bucket is the truth's own.
                excessShare = rng.uniform(0.15, 0.45),
                excessDrainPerDay = rng.uniform(0.4, 0.7),
                excessShareWhenDry = rng.uniform(0.1, 0.6),
                excessDryingExponent = exp(rng.uniform(0.0, ln(8.0))),
            )
        }
    }
}

fun Random.uniform(lo: Double, hi: Double) = lo + nextDouble() * (hi - lo)

/** Standard normal, Box-Muller. */
fun Random.gaussian(): Double {
    val u1 = nextDouble().coerceAtLeast(1e-12)
    val u2 = nextDouble()
    return kotlin.math.sqrt(-2 * kotlin.math.ln(u1)) * cos(2 * PI * u2)
}

object Truth {

    /** Uptake falls linearly from full at 0.6 depletion to 15 % at 1.0. */
    private fun stress(d: Double) = if (d < 0.6) 1.0 else max(0.15, 1 - (d - 0.6) / 0.4 * 0.85)

    private fun saturationVapourPressure(t: Double) = 0.6108 * exp(17.27 * t / (t + 237.3))

    /** Deterministic per date, so the truth can be run forward to find a future dry-out day. */
    private fun rainHour(date: LocalDate) = ((date.toEpochDays().toLong() * 2654435761L) ushr 7).mod(24L).toInt()

    /**
     * [useMl] is uptake plus surface evaporation; [endSurface] is the top layer's depletion, 0 = wet; [endExcessMl]
     * the water above the settled full weight.
     */
    data class DayResult(val endDepletion: Double, val maxDepletion: Double, val useMl: Double, val endSurface: Double, val endExcessMl: Double = 0.0)

    /**
     * Evaporation from the pot top for the day at Kr [kr], ml: the engine's form (FAO-56 eq. 71 outdoors,
     * Kr inside the min) with the truth's numbers. Outdoors the exposed share is the canopy's geometric
     * cover, as in the engine; indoors the truth draws its own shade cap.
     */
    private fun surfaceRateMl(tp: TruthPlant, obs: ObsDay, kr: Double): Double {
        val plant = tp.plant
        val top = WaterBalance.potTopAreaM2(plant.pot)
        val cover = WaterBalance.canopyCover(plant)
        return when (plant.place) {
            is Place.Indoor -> kr * tp.surfaceIndoorMm * (1 - tp.surfaceShadeMax * cover) * top * 1000
            is Place.Outdoor -> {
                val ke = max(0.0, kotlin.math.min(kr * (tp.kcMax - tp.coefficient * cover), (1 - cover) * tp.kcMax))
                ke * obs.et0Mm * top * 1000
            }
        }
    }

    /**
     * The day's light through the window, mol m-2: the set day's light times P(day) / P(set day), with
     * P = (Rs / Ra) x (Ra + w x Rv(azimuth)), so it carries the measured clouds and the sun on east and west windows the
     * engine leaves out. Null without a set day or before it.
     */
    private fun windowLight(tp: TruthPlant, obs: ObsDay): Double? {
        val set = tp.lightSetOn?.takeIf { it <= obs.date } ?: return null
        val lat = tp.plant.place.latitudeDeg
        fun window(doy: Int) = Solar.extraterrestrialRadiation(lat, doy) + tp.windowWeight * Solar.verticalBeam(lat, doy, tp.windowAzimuthDeg)
        val ra = Solar.extraterrestrialRadiation(lat, obs.date.dayOfYear)
        val p = obs.radiationMj / ra * window(obs.date.dayOfYear)
        val pSet = tp.siteClearness * window(set.dayOfYear)
        return WaterBalance.dailyLightIntegral(tp.trueLux, Solar.dayLengthHours(lat, set.dayOfYear)) * p / pSet
    }

    /**
     * One day, hour by hour, from [startDepletion], with the top layer at [startSurface] and [startExcessMl] above
     * the settled full weight. The top is never wetter than the pot as a whole, so it starts no wetter than
     * [startDepletion]. The excess drains and evaporates a share each hour on its own; the plant draws on the pot.
     */
    fun day(tp: TruthPlant, obs: ObsDay, startDepletion: Double, startSurface: Double, startExcessMl: Double = 0.0): DayResult {
        val plant = tp.plant
        val lat = plant.place.latitudeDeg
        val doy = obs.date.dayOfYear
        val dayLength = Solar.dayLengthHours(lat, doy)
        val sunrise = 12 - dayLength / 2

        // Hourly weights: sun angle and vapour-pressure deficit.
        val ea = obs.rhPct / 100 * saturationVapourPressure((obs.tMaxC + obs.tMinC) / 2)
        val sun = DoubleArray(24) { h ->
            val x = (h + 0.5 - sunrise) / dayLength
            if (x in 0.0..1.0) sin(PI * x) else 0.0
        }
        val vpd = DoubleArray(24) { h ->
            val t = obs.tMinC + (obs.tMaxC - obs.tMinC) * (1 + cos(PI * ((h + 0.5) - 15) / 12)) / 2
            max(0.0, saturationVapourPressure(t) - ea)
        }
        val sunSum = sun.sum().takeIf { it > 0 } ?: 1.0
        val vpdSum = vpd.sum().takeIf { it > 0 } ?: 1.0
        val weights = DoubleArray(24) { 0.7 * sun[it] / sunSum + 0.3 * vpd[it] / vpdSum }

        val canopy = WaterBalance.canopyAreaM2(plant.canopyWidthCm)
        val dailyDemand = when (val place = plant.place) {
            is Place.Outdoor -> obs.et0Mm * tp.coefficient * canopy * 1000 * tp.materialFactor *
                (1 + tp.windSensitivity * (obs.windMs - 2.0) / 2.0).coerceIn(0.7, 1.5)
            is Place.Indoor -> {
                val dli = windowLight(tp, obs) ?: WaterBalance.dailyLightIntegral(tp.trueLux, dayLength)
                val ref = WaterBalance.dailyLightIntegral(2150.0, 12.0)
                73.0 * (canopy / 0.07) * max(0.1, (dli / ref).pow(tp.lightExponent)) *
                    tp.materialFactor * tp.indoorUseMultiplier * tp.indoorDryUseShare * (if (place.dryAir) 1.15 else 1.0)
            }
        }

        val rainMl = if (plant.place is Place.Outdoor) {
            max(0.0, obs.precipitationMm - 1.0) * WaterBalance.potTopAreaM2(plant.pot) * 1000 * tp.rainCapture
        } else 0.0
        val rainAt = rainHour(obs.date)

        val layer = tp.surfaceLayerMl
        var d = startDepletion
        var s = max(startSurface, startDepletion)
        var maxD = d
        var used = 0.0
        var excess = startExcessMl
        val drainPerHour = 1 - (1 - tp.excessDrainPerDay).pow(1.0 / 24)
        for (h in 0 until 24) {
            val uptake = dailyDemand * weights[h] * stress(d) * tp.plant.profile.waterUseFactor
            val kr = if (s <= tp.surfaceRewShare) 1.0 else (1 - s) / (1 - tp.surfaceRewShare)
            val evaporation = kotlin.math.min(surfaceRateMl(tp, obs, kr) * weights[h], (1 - s) * layer)
            used += uptake + evaporation
            excess *= 1 - drainPerHour
            d = (d + (uptake + evaporation) / tp.capacityMl).coerceIn(0.0, 1.0)
            s = if (layer > 0) (s + evaporation / layer).coerceIn(0.0, 1.0) else 1.0
            maxD = max(maxD, d)
            if (h == rainAt && rainMl > 0) {
                // Rain beyond what fills the pot runs through it as a watering does.
                val overflow = rainMl - d * tp.capacityMl
                if (overflow > 0) excess = max(excess, kotlin.math.min(overflow, tp.excessMl(d)))
                d = max(0.0, d - rainMl / tp.capacityMl)
                s = if (layer > 0) max(0.0, s - rainMl / layer) else 1.0
            }
            s = max(s, d)
        }
        // A gram scale saw none past the fourth day; 0.6^4 is under this share at the slowest drain.
        if (excess < tp.capacityMl * tp.excessShare * 0.15) excess = 0.0
        return DayResult(d, maxD, used, s, excess)
    }
}

/** How the simulated person answers and acts. Answers are noisy and biased, as people are. */
data class Person(val bias: Double, val noiseSd: Double, val compliance: Double, val answersWhenWatering: Double) {
    companion object {
        fun draw(rng: Random) = Person(
            bias = rng.gaussian() * 0.08,
            noiseSd = 0.12,
            compliance = 0.9,
            answersWhenWatering = 0.25,
        )
    }
}
