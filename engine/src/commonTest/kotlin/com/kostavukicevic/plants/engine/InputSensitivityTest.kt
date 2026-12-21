// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.engine

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertNotEquals

/**
 * Every input the engine declares changes what it says in at least one scenario, so no caller fills in a value that is
 * ignored (D167). The jvmTest InputListTest checks that no input is missing from [inputCases].
 */
class InputSensitivityTest {

    @Test
    fun everyInputChangesAnOutput() {
        for ((input, case) in inputCases) {
            assertNotEquals(outputs(case.first), outputs(case.second), "$input changes nothing")
        }
    }
}

/** The plant starts at [belief] and goes through [weather] day by day with no watering; [answer] is given on the last day. */
internal data class Scenario(val plant: Plant, val weather: List<WeatherDay>, val answer: Moisture? = null, val belief: KBelief = KBelief())

/**
 * What the engine says. Not the whole [EngineState]: its `recent` and `repotAdvisedFor` are copies of the inputs, so
 * they would differ for an input nothing reads. [Alert] dates are copies too, so the date's scenario raises no alert.
 */
private data class Outputs(
    val recommendations: List<Recommendation>,
    val useMl: List<Double>,
    val depletion: Double,
    val surfaceDepletion: Double,
    val belief: KBelief,
)

private fun outputs(s: Scenario): Outputs {
    var state = Engine.initial(s.plant).copy(belief = s.belief)
    val recommendations = mutableListOf<Recommendation>()
    val useMl = mutableListOf<Double>()
    s.weather.forEachIndexed { i, day ->
        recommendations += Engine.recommend(s.plant, state, s.weather.drop(i))
        useMl += Engine.predictedUseMl(s.plant, state, day)
        state = Engine.advance(s.plant, state, day)
    }
    s.answer?.let { state = Engine.apply(s.plant, state, Event.CheckIn(s.weather.last().date, it)) }
    return Outputs(recommendations, useMl, state.depletion, state.surfaceDepletion, state.belief)
}

private val june1 = LocalDate(2026, Month.JUNE, 1)
private val december1 = LocalDate(2026, Month.DECEMBER, 1)
private val march1 = LocalDate(2026, Month.MARCH, 1)

private fun days(n: Int, tMinC: Double, tMaxC: Double, from: LocalDate = june1, rainMm: Double = 0.0, windMs: Double? = null) =
    List(n) { WeatherDay(from.plus(DatePeriod(days = it)), tMinC, tMaxC, rainMm, meanWindMs = windMs) }

private val mild = days(7, 15.0, 25.0)
private val rainy = days(5, 15.0, 25.0, rainMm = 3.0)

private val onBalcony = Place.Outdoor(44.8, RainExposure.OPEN)
private val inRoom = Place.Indoor(44.8, LightClass.MEDIUM)
private val outdoor = Plant(CareProfile(WaterStrategy.EVENLY_MOIST), canopyWidthCm = 30.0, pot = Pot(5.0), place = onBalcony)
private val indoor = outdoor.copy(place = inRoom)

private fun plant(base: Plant = outdoor, weather: List<WeatherDay> = mild, answer: Moisture? = null, change: Plant.() -> Plant) =
    Scenario(base, weather, answer) to Scenario(base.change(), weather, answer)

private fun profile(weather: List<WeatherDay> = mild, answer: Moisture? = null, base: Plant = outdoor, change: CareProfile.() -> CareProfile) =
    plant(base, weather, answer) { copy(profile = profile.change()) }

private fun pot(answer: Moisture? = null, change: Pot.() -> Pot) = plant(answer = answer) { copy(pot = pot.change()) }

private fun outdoors(weather: List<WeatherDay> = mild, change: Place.Outdoor.() -> Place.Outdoor) =
    plant(weather = weather) { copy(place = onBalcony.change()) }

private fun indoors(from: Place.Indoor = inRoom, change: Place.Indoor.() -> Place.Indoor) =
    plant(indoor.copy(place = from)) { copy(place = from.change()) }

private fun weather(belief: KBelief = KBelief(), change: WeatherDay.() -> WeatherDay) =
    Scenario(outdoor, mild, belief = belief) to Scenario(outdoor, mild.map(change), belief = belief)

/** Per input, two scenarios that differ in that input alone. */
internal val inputCases: Map<String, Pair<Scenario, Scenario>> = mapOf(
    "Plant.profile" to plant { copy(profile = CareProfile(WaterStrategy.DRY_OUT_FULLY)) },
    "Plant.canopyWidthCm" to plant { copy(canopyWidthCm = 40.0) },
    "Plant.pot" to plant { copy(pot = Pot(8.0)) },
    "Plant.place" to plant { copy(place = inRoom) },

    "CareProfile.waterStrategy" to profile { copy(waterStrategy = WaterStrategy.DRY_OUT_FULLY) },
    "CareProfile.dryFraction" to profile { copy(dryFraction = 0.9) },
    "CareProfile.waterUseFactor" to profile { copy(waterUseFactor = 1.5) },
    // Indoors: outdoors in spring an answer moves K at once whatever the profile says.
    "CareProfile.droughtAsymmetry" to profile(answer = Moisture.BONE_DRY, base = indoor) { copy(droughtAsymmetry = DroughtAsymmetry.ALWAYS) },
    // Only a pot without holes, open to days of rain, gets the waterlogging alert.
    "CareProfile.waterloggingSensitive" to
        profile(rainy, base = outdoor.copy(pot = Pot(5.0, drainageHoles = false))) { copy(waterloggingSensitive = true) },
    "CareProfile.winterRules" to profile(days(20, 1.5, 7.0, from = december1)) { copy(winterRules = true) },
    "CareProfile.rootFreezeAlerts" to profile(days(1, -8.0, 1.0, from = december1)) { copy(rootFreezeAlerts = null) },
    // Between the sensitive and the normal wind limit.
    "CareProfile.windSensitive" to profile(days(1, 15.0, 25.0, windMs = 8.0)) { copy(windSensitive = true) },
    "CareProfile.minTempC" to profile(days(1, 8.0, 15.0)) { copy(minTempC = 10.0) },
    "CareProfile.frostClass" to profile(days(1, 1.0, 9.0, from = december1)) { copy(frostClass = FrostClass.TENDER) },

    "Pot.substrateVolumeL" to pot { copy(substrateVolumeL = 6.0) },
    "Pot.heightCm" to pot { copy(heightCm = 10.0) },
    "Pot.shape" to pot { copy(shape = PotShape.SHALLOW) },
    "Pot.material" to pot { copy(material = PotMaterial.UNGLAZED_TERRACOTTA) },
    // "Too wet" counts at once where water cannot drain.
    "Pot.drainageHoles" to pot(Moisture.TOO_WET) { copy(drainageHoles = false) },

    "Outdoor.latitudeDeg" to outdoors { copy(latitudeDeg = 20.0) },
    "Outdoor.rainExposure" to outdoors(rainy) { copy(rainExposure = RainExposure.COVERED) },
    "Outdoor.windExposure" to outdoors(days(1, 15.0, 25.0, windMs = 12.0)) { copy(windExposure = WindExposure.SHELTERED) },

    "Indoor.latitudeDeg" to indoors { copy(latitudeDeg = 60.0) },
    "Indoor.lightClass" to indoors { copy(lightClass = LightClass.HIGH) },
    "Indoor.lux" to indoors { copy(lux = 9000.0) },
    "Indoor.dryAir" to indoors { copy(dryAir = true) },
    "Indoor.roomTempC" to indoors { copy(roomTempC = 26.0) },
    // The window's curve counts only from the day the light was set.
    "Indoor.windowFacing" to indoors(inRoom.copy(lightSetOn = march1)) { copy(windowFacing = WindowFacing.SOUTH) },
    "Indoor.lightSetOn" to indoors { copy(lightSetOn = march1) },

    "WeatherDay.date" to weather { copy(date = date.plus(DatePeriod(months = 3))) },
    "WeatherDay.tMinC" to weather { copy(tMinC = 12.0) },
    "WeatherDay.tMaxC" to weather { copy(tMaxC = 29.0) },
    "WeatherDay.precipitationMm" to weather { copy(precipitationMm = 4.0) },
    "WeatherDay.meanWindMs" to weather { copy(meanWindMs = 12.0) },
    "WeatherDay.et0Mm" to weather { copy(et0Mm = 8.0) },
    // Filled days make the engine less sure of K, which shows only when it was surer than of a new plant.
    "WeatherDay.quality" to weather(KBelief(logKVariance = 0.01)) { copy(quality = WeatherQuality.CLIMATOLOGY_FILL) },
)
