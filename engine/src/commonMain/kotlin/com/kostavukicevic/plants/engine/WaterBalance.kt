// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.engine

import com.kostavukicevic.plants.engine.Coefficients as C
import kotlinx.datetime.LocalDate
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** The pot as a bucket of plant-available water, and the daily draw on it. */
object WaterBalance {

    fun potHeightCm(pot: Pot): Double = pot.heightCm ?: when (pot.shape) {
        PotShape.SHALLOW -> C.SHALLOW_POT_HEIGHT_CM
        PotShape.STANDARD -> C.STANDARD_POT_HEIGHT_CM
        PotShape.TALL -> C.TALL_POT_HEIGHT_CM
    }

    fun availableWaterFraction(pot: Pot): Double {
        val h = potHeightCm(pot).coerceIn(C.POT_HEIGHT_EFFECT_MIN_CM, C.POT_REFERENCE_HEIGHT_CM)
        return (C.AVAILABLE_WATER_FRACTION + C.AWF_PER_CM_BELOW_REFERENCE * (C.POT_REFERENCE_HEIGHT_CM - h))
            .coerceIn(C.AVAILABLE_WATER_FRACTION_MIN, C.AVAILABLE_WATER_FRACTION_MAX)
    }

    /** The saturated reservoir of the pot alone, before what a watering restores for this plant. */
    fun capacityMl(pot: Pot): Double = pot.substrateVolumeL * 1000 * availableWaterFraction(pot)

    /**
     * Share of the reservoir a drained watering restores for this plant indoors: [Coefficients.INDOOR_DRY_OUT_FULLY_SHARE]
     * for a plant left to dry fully, [Coefficients.INDOOR_DRYING_SHARE] for one left to dry its top part, else 1 (D142).
     */
    fun dryingShare(plant: Plant): Double {
        if (plant.place !is Place.Indoor) return 1.0
        return when (plant.profile.waterStrategy) {
            WaterStrategy.DRY_OUT_FULLY -> C.INDOOR_DRY_OUT_FULLY_SHARE
            WaterStrategy.DRY_TOP_PART -> C.INDOOR_DRYING_SHARE
            else -> 1.0
        }
    }

    /** Share of the reference use for this plant: [Coefficients.INDOOR_DRYING_USE_SHARE] where [dryingShare] applies, else 1. */
    fun dryingUseShare(plant: Plant): Double = if (dryingShare(plant) < 1.0) C.INDOOR_DRYING_USE_SHARE else 1.0

    /**
     * Upper clamp on this plant's learned K: [Coefficients.K_MAX] scaled by [Coefficients.INDOOR_DRYING_SHARE] /
     * [dryingUseShare] (D127), so learned use can reach K_MAX x [Coefficients.INDOOR_DRYING_SHARE] of the reference
     * (1.5x indoors when left to dry), as before D117. The smaller bucket of a plant left to dry fully (D142) does not
     * lower its use ceiling. Plants whose use share is 1 keep [Coefficients.K_MAX].
     */
    fun kMax(plant: Plant): Double = if (dryingUseShare(plant) < 1.0) C.K_MAX * C.INDOOR_DRYING_SHARE / dryingUseShare(plant) else C.K_MAX

    /** The bucket the engine draws on for this plant, ml. */
    fun capacityMl(plant: Plant): Double = capacityMl(plant.pot) * dryingShare(plant)

    /** Top area of the pot, treating it as a cylinder of its substrate volume and height. */
    fun potTopAreaM2(pot: Pot): Double = pot.substrateVolumeL * 1000 / potHeightCm(pot) / 10_000

    fun canopyAreaM2(canopyWidthCm: Double): Double {
        val r = canopyWidthCm / 100 / 2
        return PI * r * r
    }

    fun materialFactor(material: PotMaterial): Double = when (material) {
        PotMaterial.PLASTIC -> C.MATERIAL_FACTOR_PLASTIC
        PotMaterial.GLAZED_CERAMIC -> C.MATERIAL_FACTOR_GLAZED
        PotMaterial.UNGLAZED_TERRACOTTA, PotMaterial.POROUS -> C.MATERIAL_FACTOR_TERRACOTTA
    }

    fun dryFraction(profile: CareProfile): Double = profile.dryFraction ?: when (profile.waterStrategy) {
        WaterStrategy.DRY_OUT_FULLY -> C.DRY_FRACTION_DRY_OUT_FULLY
        WaterStrategy.DRY_TOP_PART -> C.DRY_FRACTION_DRY_TOP_PART
        WaterStrategy.EVENLY_MOIST -> C.DRY_FRACTION_EVENLY_MOIST
        WaterStrategy.WET_FEET -> C.DRY_FRACTION_WET_FEET
        WaterStrategy.EPIPHYTE_SOAK -> C.DRY_FRACTION_EPIPHYTE_SOAK
    }

    /** ET0 for the day: the provider's value if it gave one, otherwise Hargreaves-Samani. */
    fun et0Mm(day: WeatherDay, latitudeDeg: Double): Double =
        day.et0Mm ?: Solar.hargreavesEt0(day.tMinC, day.tMaxC, latitudeDeg, day.date.dayOfYear)

    /**
     * Outdoor use, ml/day: ET0 x coefficient x canopy area x 1000 x material x K.
     * Canopy area, not pot area: coefficients on pot-top area are several times larger.
     */
    fun outdoorUseMl(
        et0Mm: Double,
        canopyAreaM2: Double,
        material: PotMaterial,
        k: Double,
        coefficient: Double = C.OUTDOOR_CANOPY_COEFFICIENT,
    ): Double = et0Mm * coefficient * canopyAreaM2 * 1000 * materialFactor(material) * k

    fun typicalLux(lightClass: LightClass): Double = when (lightClass) {
        LightClass.LOW -> C.LIGHT_LOW_TYPICAL_LUX
        LightClass.MEDIUM -> C.LIGHT_MEDIUM_TYPICAL_LUX
        LightClass.HIGH -> C.LIGHT_HIGH_TYPICAL_LUX
        LightClass.DIRECT -> C.LIGHT_DIRECT_TYPICAL_LUX
    }

    fun lightClassOf(lux: Double): LightClass = when {
        lux >= C.LIGHT_DIRECT_MIN_LUX -> LightClass.DIRECT
        lux >= C.LIGHT_HIGH_MIN_LUX -> LightClass.HIGH
        lux >= C.LIGHT_MEDIUM_MIN_LUX -> LightClass.MEDIUM
        else -> LightClass.LOW
    }

    /** Daily light integral, mol m-2 day-1. */
    fun dailyLightIntegral(lux: Double, photoperiodHours: Double): Double =
        lux * C.LUX_TO_PPFD_SUNLIGHT * photoperiodHours * 3600 / 1_000_000

    private val referenceDli = dailyLightIntegral(C.INDOOR_REFERENCE_LUX, C.INDOOR_REFERENCE_PHOTOPERIOD_H)

    fun indoorLightTerm(lux: Double, photoperiodHours: Double): Double =
        max(C.INDOOR_LIGHT_TERM_FLOOR, (dailyLightIntegral(lux, photoperiodHours) / referenceDli).pow(C.INDOOR_LIGHT_EXPONENT))

    /**
     * The hours of light at the set level that give [date]'s daily light integral indoors (D141): the day length on the
     * day the light was set, times the window curve's ratio between [date] and that day, held within
     * [Coefficients.WINDOW_LIGHT_RATIO_MAX]. On the day the light was set the ratio is exactly 1, so the light term is
     * the day-length one and nothing jumps when the light is set or changed. A place with no set day, and any day before
     * the set day, keeps [date]'s day length, so a replay up to the set day is what it was before. A light set in polar night, where the day length is zero, takes the day length at
     * [Coefficients.WINDOW_LATITUDE_LIMIT_DEG] instead, so it is not dark all year.
     */
    fun indoorLightHours(place: Place.Indoor, date: LocalDate): Double {
        val lat = place.latitudeDeg
        val set = place.lightSetOn?.takeIf { it <= date } ?: return Solar.dayLengthHours(lat, date.dayOfYear)
        val ratio = Solar.windowLight(lat, date.dayOfYear, place.windowFacing) / Solar.windowLight(lat, set.dayOfYear, place.windowFacing)
        val setHours = Solar.dayLengthHours(lat, set.dayOfYear).takeIf { it > 0 }
            ?: Solar.dayLengthHours(lat.coerceIn(-C.WINDOW_LATITUDE_LIMIT_DEG, C.WINDOW_LATITUDE_LIMIT_DEG), set.dayOfYear)
        return setHours * ratio.coerceIn(1 / C.WINDOW_LIGHT_RATIO_MAX, C.WINDOW_LIGHT_RATIO_MAX)
    }

    private fun bounded(x: Double) = x.coerceIn(1 - C.INDOOR_TERM_BOUND, 1 + C.INDOOR_TERM_BOUND)

    /** Saturation vapour pressure, kPa (FAO-56 eq. 11). */
    fun saturationVapourPressureKpa(tempC: Double): Double =
        C.SAT_VAPOUR_PRESSURE_KPA * exp(C.SAT_VAPOUR_PRESSURE_A * tempC / (tempC + C.SAT_VAPOUR_PRESSURE_B_C))

    /**
     * Linear in the room temperature; warm side bounded at +20 %, cold side floored at the drop in the air's evaporative
     * capacity at equal relative humidity, e°(T) / e°(reference) (D135). Above about -8 °C the linear term is the
     * higher, so indoors the floor only keeps the term positive.
     */
    fun indoorTempTerm(roomTempC: Double?): Double {
        if (roomTempC == null) return 1.0
        val linear = 1 + C.INDOOR_TEMP_EFFECT_PER_C * (roomTempC - C.INDOOR_TEMP_REFERENCE_C)
        if (roomTempC >= C.INDOOR_TEMP_REFERENCE_C) return bounded(linear)
        return max(linear, saturationVapourPressureKpa(roomTempC) / saturationVapourPressureKpa(C.INDOOR_TEMP_REFERENCE_C))
    }

    fun indoorHumidityTerm(dryAir: Boolean): Double = bounded(if (dryAir) C.INDOOR_DRY_AIR_FACTOR else 1.0)

    /**
     * Indoor use, ml/day: reference use x canopy ratio x light x temperature x humidity x material x K.
     * No season factor: the light's seasonal curve ([indoorLightHours]) and temperature already carry the season.
     */
    fun indoorUseMl(place: Place.Indoor, canopyAreaM2: Double, material: PotMaterial, k: Double, photoperiodHours: Double): Double {
        val lux = place.lux ?: typicalLux(place.lightClass)
        return C.INDOOR_REFERENCE_USE_ML * (canopyAreaM2 / C.INDOOR_REFERENCE_CANOPY_M2) *
            indoorLightTerm(lux, photoperiodHours) * indoorTempTerm(place.roomTempC) *
            indoorHumidityTerm(place.dryAir) * materialFactor(material) * k
    }

    /** Predicted use (transpiration) for one plant on one day, ml, with correction factor [k]. Surface evaporation is [surfaceEvaporationMl]. */
    fun dailyUseMl(plant: Plant, day: WeatherDay, k: Double): Double {
        val canopy = canopyAreaM2(plant.canopyWidthCm)
        val base = when (val place = plant.place) {
            is Place.Outdoor -> outdoorUseMl(et0Mm(day, place.latitudeDeg), canopy, plant.pot.material, k)
            is Place.Indoor -> indoorUseMl(place, canopy, plant.pot.material, k, indoorLightHours(place, day.date))
        }
        return base * plant.profile.waterUseFactor * dryingUseShare(plant)
    }

    /**
     * Water the top [Coefficients.SURFACE_LAYER_DEPTH_CM] of the pot can lose to evaporation, ml: the
     * layer's available water, FAO-56's TEW in the bucket's terms, times
     * [Coefficients.SURFACE_LAYER_SHARE_DRY_OUT_FULLY] for a dry-out-fully plant's gritty mix. Never more
     * than the plant's bucket.
     */
    fun surfaceLayerMl(plant: Plant): Double {
        val depthCm = min(C.SURFACE_LAYER_DEPTH_CM, potHeightCm(plant.pot))
        val mix = if (plant.profile.waterStrategy == WaterStrategy.DRY_OUT_FULLY) C.SURFACE_LAYER_SHARE_DRY_OUT_FULLY else 1.0
        return min(potTopAreaM2(plant.pot) * 10_000 * depthCm * availableWaterFraction(plant.pot) * mix, capacityMl(plant))
    }

    /** Share of the pot top under the canopy, 0 to 1. */
    fun canopyCover(plant: Plant): Double = min(1.0, canopyAreaM2(plant.canopyWidthCm) / potTopAreaM2(plant.pot))

    /**
     * Share of the pot top that is exposed and wetted, few in FAO-56 eq. 75 with fw = 1 (a watering wets the
     * whole top). Outdoors fc is the canopy's cover: the canopy coefficient was measured on whole containers
     * under their canopy, so it already holds the evaporation of a covered top. Indoors fc is at most
     * [Coefficients.SURFACE_CANOPY_SHADE_MAX].
     */
    fun exposedShare(plant: Plant): Double = when (plant.place) {
        is Place.Outdoor -> 1 - canopyCover(plant)
        is Place.Indoor -> 1 - C.SURFACE_CANOPY_SHADE_MAX * canopyCover(plant)
    }

    /** Kr of FAO-56 eq. 74: 1 until the layer has lost [Coefficients.SURFACE_REW_SHARE] of its water, then in proportion to what is left. */
    fun evaporationReduction(surfaceDepletion: Double): Double {
        val s = surfaceDepletion.coerceIn(0.0, 1.0)
        return if (s <= C.SURFACE_REW_SHARE) 1.0 else (1 - s) / (1 - C.SURFACE_REW_SHARE)
    }

    /**
     * Evaporation from the pot top on [day], ml, from a layer at [surfaceDepletion] (0 = wet, 1 = dry). Not
     * scaled by K, the material or the plant's water-use factor: those correct transpiration.
     * - Indoors: Kr x [Coefficients.SURFACE_EVAP_INDOOR_MM] over the exposed share.
     * - Outdoors: FAO-56 eq. 71, Ke = min(Kr (Kc max - Kcb), few Kc max), times ET0 over the pot top, with
     *   Kcb the canopy coefficient over the share of the top the canopy covers.
     * A daily step, as FAO-56 takes it, never more than the layer holds.
     */
    fun surfaceEvaporationMl(plant: Plant, day: WeatherDay, surfaceDepletion: Double): Double {
        val s = surfaceDepletion.coerceIn(0.0, 1.0)
        val kr = evaporationReduction(s)
        val top = potTopAreaM2(plant.pot)
        val rate = when (val place = plant.place) {
            is Place.Indoor -> kr * C.SURFACE_EVAP_INDOOR_MM * exposedShare(plant) * top * 1000
            is Place.Outdoor -> {
                val kcb = C.OUTDOOR_CANOPY_COEFFICIENT * canopyCover(plant)
                val ke = max(0.0, min(kr * (C.SURFACE_KC_MAX - kcb), exposedShare(plant) * C.SURFACE_KC_MAX))
                ke * et0Mm(day, place.latitudeDeg) * top * 1000
            }
        }
        return min(rate, (1 - s) * surfaceLayerMl(plant))
    }

    /** Stage-1 evaporation from the pot top, ml/day: the rate while the layer is wet (Kr = 1). */
    fun surfaceStageOneMl(plant: Plant, day: WeatherDay): Double = surfaceEvaporationMl(plant, day, 0.0)

    fun rainExposureFactor(exposure: RainExposure): Double = when (exposure) {
        RainExposure.OPEN -> C.RAIN_EXPOSURE_OPEN
        RainExposure.PARTIAL -> C.RAIN_EXPOSURE_PARTIAL
        RainExposure.COVERED -> C.RAIN_EXPOSURE_COVERED
    }

    /** Rain caught by the pot, ml, before capping at the deficit. Zero indoors and on days under the minimum. */
    fun rainRefillMl(plant: Plant, day: WeatherDay): Double {
        val place = plant.place as? Place.Outdoor ?: return 0.0
        if (day.precipitationMm < C.RAIN_MIN_MM) return 0.0
        return day.precipitationMm * potTopAreaM2(plant.pot) * 1000 * rainExposureFactor(place.rainExposure)
    }

    /**
     * One day of the bucket: draw down by use, slowed by water stress once depletion passes
     * [stressThreshold], then by surface evaporation, then refill by rain up to the deficit. [useMl] is
     * the unstressed use. Water stress does not slow [evaporationMl]: FAO-56 applies Ks to transpiration only.
     */
    fun stepDepletion(
        depletion: Double,
        useMl: Double,
        refillMl: Double,
        capacityMl: Double,
        stressThreshold: Double,
        evaporationMl: Double = 0.0,
    ): Double {
        val afterUse = drawDown(depletion.coerceIn(0.0, 1.0), useMl / capacityMl, stressThreshold)
        val afterEvaporation = (afterUse + evaporationMl / capacityMl).coerceAtMost(1.0)
        return (afterEvaporation - refillMl / capacityMl).coerceIn(0.0, 1.0)
    }

    /**
     * The top layer after one day: [evaporationMl] taken out, [refillMl] of rain put back. It is never
     * wetter than the pot as a whole: [potDepletion] is the bucket's depletion at the day's end.
     */
    fun stepSurface(surfaceDepletion: Double, evaporationMl: Double, refillMl: Double, layerMl: Double, potDepletion: Double): Double {
        if (layerMl <= 0.0) return 1.0
        val s = (surfaceDepletion + (evaporationMl - refillMl) / layerMl).coerceIn(0.0, 1.0)
        return max(s, potDepletion)
    }

    /**
     * Depletion after one day of drawing [rate] (share of capacity per day, unstressed) from [d].
     *
     * FACT, the form: FAO-56 chapter 8, equation 84, https://www.fao.org/4/x0490e/x0490e0e.htm :
     * "Ks is a dimensionless transpiration reduction factor dependent on available soil water [0 - 1]";
     * "When the root zone depletion is smaller than RAW, Ks = 1"; "For Dr > RAW, Ks is given by"
     * Ks = (TAW - Dr) / ((1 - p) TAW), with RAW = p TAW and "p fraction of TAW that a crop can extract
     * from the root zone without suffering water stress". With d = Dr / TAW: Ks = 1 for d <= p,
     * else (1 - d) / (1 - p).
     *
     * PRIOR, the threshold p: the plant's dry fraction, the depletion its care data says it takes
     * before it needs water, so stress starts where the engine prompts and the wet end is unchanged.
     * FAO-56 gives no p for container plants ("A value of 0.50 for p is commonly used for many
     * crops", same page); the dry fractions, 0.3 to 0.95, bracket it.
     *
     * Within the day the rate is integrated exactly rather than applied at the day's start, so a
     * large day's use cannot carry the pot far past the threshold: linear up to p, then
     * dd/dt = rate (1 - d) / (1 - p), whose solution is 1 - d = (1 - d_p) exp(-rate t / (1 - p)).
     * Depletion approaches 1 but never passes it.
     */
    private fun drawDown(d: Double, rate: Double, p: Double): Double {
        val linear = d + rate
        if (linear <= p || p >= 1.0) return linear.coerceAtMost(1.0)
        val start = max(d, p)
        val daysAbove = if (d >= p) 1.0 else 1.0 - (p - d) / rate
        return 1 - (1 - start) * exp(-rate * daysAbove / (1 - p))
    }

    /**
     * Water a drained pot holds above its settled full weight just after it is filled from [depletionBefore], ml
     * (D120). A pot without drainage holes keeps none: nothing runs out, so nothing waits to drain. It is the same
     * from any depletion: the bucket never reaches the dryness at which peat takes up less of a pour
     * ([Coefficients.EXCESS_WATER_SHARE]). It depends on the pot only, never on where the plant stands or how it is
     * watered.
     */
    fun excessMl(plant: Plant): Double {
        if (!plant.pot.drainageHoles) return 0.0
        return plant.pot.substrateVolumeL * 1000 * C.EXCESS_WATER_SHARE
    }

    /**
     * One day of the excess, [excessMl] at the start, meeting a steady [demandMl] while it drains at the steady rate
     * that leaves 1 - [Coefficients.EXCESS_DRAIN_PER_DAY] of it after a day with no demand: dE/dt = -rE - demand.
     * Returns the ml of the demand it met and the ml left at the end of the day.
     */
    fun drainExcess(excessMl: Double, demandMl: Double): Pair<Double, Double> {
        if (excessMl <= 0.0) return 0.0 to 0.0
        val r = -ln(1 - C.EXCESS_DRAIN_PER_DAY)
        if (demandMl <= 0.0) return 0.0 to excessMl * (1 - C.EXCESS_DRAIN_PER_DAY)
        val q = demandMl / r
        val end = (excessMl + q) * exp(-r) - q
        if (end >= 0.0) return demandMl to end
        // Gone before the day ends: it met the demand until then.
        return demandMl * ln(1 + excessMl / q) / r to 0.0
    }

    /** Dose to bring the pot back to full: more if it drains so some runs through, less if it has no holes. */
    fun doseMl(depletion: Double, plant: Plant): Double {
        val deficit = depletion * capacityMl(plant)
        return if (plant.pot.drainageHoles) deficit * (1 + C.DOSE_DRAINED_EXTRA) else deficit * (1 - C.DOSE_UNDRAINED_REDUCTION)
    }
}
