// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.engine

import com.kostavukicevic.plants.engine.Coefficients as C
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Where a plant is, for its learned K: an outdoor plant brought inside for a while keeps one K for each (D116). */
enum class KContext {
    OUTDOOR, INDOOR;

    companion object {
        fun of(place: Place): KContext = if (place is Place.Indoor) INDOOR else OUTDOOR
    }
}

data class EngineState(
    /** 0 = full, 1 = empty. */
    val depletion: Double = 0.0,
    val belief: KBelief = KBelief(),
    /** The last [Coefficients.WINTER_MODE_WINDOW_DAYS] days of weather, oldest first. */
    val recent: List<WeatherDay> = emptyList(),
    /** Days since rain last refilled the pot. */
    val daysSinceRain: Int = 0,
    /** Consecutive days filled from climatology. */
    val gapStreak: Int = 0,
    val lastSoilCheck: LocalDate? = null,
    /** The pot "Repot or water daily" was already given for; it is not repeated until the pot changes. */
    val repotAdvisedFor: Pot? = null,
    /** K when the day began, before its events: what the day's first recommendation used. Null before the first [Engine.advance]. */
    val kAtDayStart: Double? = null,
    /** The context [belief] was learned in. Null until the engine first sees the plant; it then takes the plant's. */
    val kContext: KContext? = null,
    /** The belief for the other context, kept while the plant is away from it. Null until the plant has been there. */
    val parked: KBelief? = null,
    /**
     * Depletion of the pot's top layer, 0 = wet, 1 = dry (D117). A watering wets it; it is read as never
     * wetter than [depletion], so a state made with a depletion alone has a top as dry as the pot.
     */
    val surfaceDepletion: Double = 0.0,
    /**
     * Water above the pot's settled full weight, ml, left by a drained watering or by rain on a full pot (D120).
     * It is not in the bucket: it meets the day's use and evaporation before the bucket does, then drains away.
     */
    val excessMl: Double = 0.0,
) {
    /** The top layer as the engine reads it. */
    val surface: Double get() = max(surfaceDepletion, depletion)
}

/**
 * The water-balance engine: a bucket of plant-available water per pot, drawn down by predicted
 * use scaled by the learned K, refilled by rain and watering, with winter and alert rules on top.
 * Deterministic: the same inputs always give the same outputs.
 */
object Engine : WateringModel<EngineState> {

    override val name = "engine"

    override fun initial(plant: Plant) = EngineState()

    override fun k(state: EngineState) = state.belief.k

    override fun predictedDepletion(plant: Plant, state: EngineState, today: LocalDate) = state.depletion

    /** Transpiration and surface evaporation, as the day would start from [state]. */
    override fun predictedUseMl(plant: Plant, state: EngineState, day: WeatherDay) =
        WaterBalance.dailyUseMl(plant, day, inContext(plant, state).belief.k) + WaterBalance.surfaceEvaporationMl(plant, day, state.surface)

    /**
     * [state] with the K belief for [plant]'s context. K corrects the model's error, and the indoor and outdoor
     * models err differently, so an outdoor plant brought inside learns a separate K there, and its outdoor K waits
     * unchanged until it goes back out. The first time in a context the belief starts from the prior, as a new plant's
     * does. The depletion is the pot's and carries over. [advance], [apply], [recommend] and [predictedUseMl] call
     * this, so a caller only has to pass the plant as it is that day. [k], which takes no plant, reads the belief of the
     * context the state was last used in.
     */
    fun inContext(plant: Plant, state: EngineState): EngineState {
        val context = KContext.of(plant.place)
        return when (state.kContext) {
            null -> state.copy(kContext = context)
            context -> state
            else -> {
                val belief = state.parked ?: KBelief()
                // The day's first recommendation in the new context uses this K, so the repot advice is judged with it.
                state.copy(belief = belief, parked = state.belief, kContext = context, kAtDayStart = belief.k)
            }
        }
    }

    override fun advance(plant: Plant, state: EngineState, day: WeatherDay): EngineState = advanceHere(plant, inContext(plant, state), day)

    private fun advanceHere(plant: Plant, state: EngineState, day: WeatherDay): EngineState {
        val use = WaterBalance.dailyUseMl(plant, day, state.belief.k)
        val refill = WaterBalance.rainRefillMl(plant, day)
        val capacity = WaterBalance.capacityMl(plant)
        val evaporation = WaterBalance.surfaceEvaporationMl(plant, day, state.surface)
        // Water above the settled full weight meets the day's demand while it drains, so the bucket draws only the
        // demand left once it is gone.
        val demand = use + evaporation
        val (fromExcess, drained) = WaterBalance.drainExcess(state.excessMl, demand)
        val drawn = if (demand > 0) 1 - fromExcess / demand else 1.0
        val beforeRain = WaterBalance.stepDepletion(state.depletion, use * drawn, 0.0, capacity, WaterBalance.dryFraction(plant.profile), evaporation * drawn)
        val depletion = (beforeRain - refill / capacity).coerceIn(0.0, 1.0)
        // Rain beyond what fills the bucket runs through the pot as a watering does.
        val overflow = refill - beforeRain * capacity
        var excess = drained
        if (overflow > 0) excess = max(excess, min(overflow, WaterBalance.excessMl(plant)))
        if (excess < C.EXCESS_GONE_ML) excess = 0.0
        val surface = WaterBalance.stepSurface(state.surface, evaporation, refill, WaterBalance.surfaceLayerMl(plant), depletion)

        var belief = Learning.addVariance(state.belief, C.PROCESS_VARIANCE_PER_DAY)
        val gap = if (day.quality == WeatherQuality.CLIMATOLOGY_FILL) state.gapStreak + 1 else 0
        if (gap == C.WEATHER_GAP_DAYS) belief = Learning.addVariance(belief, C.VARIANCE_BUMP_WEATHER_GAP)

        return state.copy(
            depletion = depletion,
            surfaceDepletion = surface,
            excessMl = excess,
            belief = belief,
            // The plant's K away from here can drift as well; the weather-gap bump is about this context's weather only.
            parked = state.parked?.let { Learning.addVariance(it, C.PROCESS_VARIANCE_PER_DAY) },
            recent = (state.recent + day).takeLast(C.WINTER_MODE_WINDOW_DAYS),
            daysSinceRain = if (refill > 0) 0 else state.daysSinceRain + 1,
            gapStreak = gap,
            // Judged with the K the day started from, so the advice counts as given only if the
            // day's first recommendation gave it; a check-in that raised K today cannot mark it
            // given before it was shown.
            repotAdvisedFor = if (WaterBalance.dailyUseMl(plant, day, state.kAtDayStart ?: state.belief.k) > capacity) {
                plant.pot
            } else {
                state.repotAdvisedFor
            },
            kAtDayStart = belief.k,
        )
    }

    override fun apply(plant: Plant, state: EngineState, event: Event): EngineState = applyHere(plant, inContext(plant, state), event)

    private fun applyHere(plant: Plant, state: EngineState, event: Event): EngineState = when (event) {
        is Event.CheckIn -> checkIn(plant, state, event.moisture, event.date)
        is Event.Watered -> {
            val checked = event.moisture?.let { checkIn(plant, state, it, event.date) } ?: state
            // Water poured on top wets the top layer first. The layer still reads no wetter than the pot as a
            // whole ([EngineState.surface]), so after a partial watering it starts at the pot's depletion.
            // A watering that did not run out never leaves the pot drier than it was (D142). A drained watering
            // leaves water above the settled full weight (D120); a partial one adds none.
            val depletion = if (event.ranOutOfBottom) 0.0 else minOf(checked.depletion, C.PARTIAL_WATERING_DEPLETION)
            checked.copy(
                depletion = depletion,
                surfaceDepletion = 0.0,
                excessMl = if (event.ranOutOfBottom) WaterBalance.excessMl(plant) else checked.excessMl,
            )
        }
        // A move changes the demand, not the pot, so it does not repeat the repot advice.
        is Event.Moved -> state.copy(belief = Learning.addVariance(state.belief, C.VARIANCE_BUMP_CHANGE))
        // A new pot changes the plant in every context.
        is Event.Repotted -> state.copy(
            belief = Learning.addVariance(state.belief, C.VARIANCE_BUMP_CHANGE),
            parked = state.parked?.let { Learning.addVariance(it, C.VARIANCE_BUMP_CHANGE) },
            repotAdvisedFor = null,
        )
    }

    private fun inHeat(state: EngineState) = state.recent.lastOrNull()?.let { it.tMaxC >= C.HEAT_ALERT_MAX_C } ?: false

    private fun checkIn(plant: Plant, state: EngineState, moisture: Moisture, date: LocalDate): EngineState {
        val drySideFast = when (plant.profile.droughtAsymmetry) {
            DroughtAsymmetry.NONE -> false
            DroughtAsymmetry.ALWAYS -> true
            DroughtAsymmetry.IN_HEAT -> inHeat(state)
        }
        val fast = moisture == Moisture.TOO_WET && !plant.pot.drainageHoles
        val update = Learning.update(state.belief, state.depletion, moisture, drySideFast, fast, WaterBalance.kMax(plant))
        // The answer is read as the pot's depletion. A check-in adds no water, so the top layer keeps its own
        // state (still never read wetter than the pot); wetting it here would add evaporation that is not there.
        // A pot that feels dry holds no water above its full weight (D120); a wet or moist answer leaves the excess.
        val dry = moisture == Moisture.DRY || moisture == Moisture.BONE_DRY || moisture == Moisture.DRY_OR_BONE_DRY
        return state.copy(
            belief = update.belief,
            depletion = update.depletion,
            excessMl = if (dry) 0.0 else state.excessMl,
            lastSoilCheck = date,
        )
    }

    private fun inWinterMode(state: EngineState): Boolean =
        state.recent.isNotEmpty() && state.recent.sumOf { it.tMeanC } / state.recent.size < C.WINTER_MODE_MEAN_C

    override fun recommend(plant: Plant, state: EngineState, upcoming: List<WeatherDay>): Recommendation =
        recommend(plant, state, upcoming, askMargin = 1.0)

    /**
     * [recommend] with the ask margin set: an unsure plant gets a soil check once d x exp([askMargin] x sd) reaches its
     * dry fraction. The app uses 1.0; the simulation harness sets others to measure when a check teaches the most.
     */
    fun recommend(plant: Plant, state: EngineState, upcoming: List<WeatherDay>, askMargin: Double): Recommendation {
        require(upcoming.isNotEmpty()) { "upcoming must start with today" }
        return recommendHere(plant, inContext(plant, state), upcoming, askMargin)
    }

    private fun recommendHere(plant: Plant, state: EngineState, upcoming: List<WeatherDay>, askMargin: Double): Recommendation {
        val today = upcoming.first()
        val alerts = Alerts.forecastAlerts(plant, upcoming) +
            listOfNotNull(Alerts.waterlogging(plant, state.recent, today.date))
        return Recommendation(action(plant, state, upcoming, askMargin), alerts)
    }

    private fun action(plant: Plant, state: EngineState, upcoming: List<WeatherDay>, askMargin: Double): Action {
        val today = upcoming.first()
        val capacity = WaterBalance.capacityMl(plant)
        if (state.repotAdvisedFor != plant.pot && WaterBalance.dailyUseMl(plant, today, state.belief.k) > capacity) {
            return Action.RepotOrWaterDaily
        }

        val outdoor = plant.place is Place.Outdoor
        val dryFraction = WaterBalance.dryFraction(plant.profile)
        val d = state.depletion
        val sd = state.belief.sd
        val confident = sd < C.CONFIDENT_SD
        val due = d >= dryFraction
        // When unsure, check the soil once the plant could be dry if it uses water faster than believed.
        val possiblyDue = d * exp(sd) >= dryFraction
        // The same test with the ask margin, for the unsure check only; the winter rules keep the margin of 1.
        val askDue = d * exp(askMargin * sd) >= dryFraction
        val winter = outdoor && plant.profile.winterRules && inWinterMode(state)

        val candidate: Action = when {
            // The person answered today, so the depletion is the one their answer set: water if that is due,
            // and never ask the same question again the same day.
            state.lastSoilCheck == today.date ->
                if (due) Action.WaterNow(WaterBalance.doseMl(d, plant).roundToInt(), PromptReason.DRY_BY_MODEL) else Action.None
            winter && possiblyDue -> Action.CheckSoil(PromptReason.DRY_BY_MODEL)
            winter && state.daysSinceRain >= C.WINTER_FLOOR_DAYS &&
                (state.lastSoilCheck?.daysUntil(today.date) ?: Int.MAX_VALUE) >= C.WINTER_FLOOR_DAYS ->
                Action.CheckSoil(PromptReason.WINTER_FLOOR)
            winter -> Action.None
            due && confident -> Action.WaterNow(WaterBalance.doseMl(d, plant).roundToInt(), PromptReason.DRY_BY_MODEL)
            askDue && !confident -> Action.CheckSoil(PromptReason.UNCERTAIN)
            else -> Action.None
        }
        if (candidate == Action.None || !outdoor) return candidate

        val tonightMinC = (upcoming.getOrNull(1) ?: today).tMinC
        val frost = tonightMinC <= C.FROST_HOLD_MIN_C
        return when {
            winter && frost -> Action.Hold(HoldReason.FROST)
            winter && today.tMaxC <= C.WINTER_WINDOW_MIN_AIR_C -> Action.Hold(HoldReason.TOO_COLD)
            candidate is Action.WaterNow && frost -> Action.Hold(HoldReason.FROST)
            candidate is Action.WaterNow && upcoming.size > 1 &&
                WaterBalance.rainRefillMl(plant, upcoming[1]) >= C.RAIN_HOLD_SHARE * d * capacity ->
                Action.Hold(HoldReason.RAIN_EXPECTED)
            else -> candidate
        }
    }
}
