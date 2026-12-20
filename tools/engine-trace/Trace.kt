// SPDX-License-Identifier: GPL-3.0-only
// Dumps one simulated plant's season, day by day, for the website's engine animation.
// Not part of the app or main. To regenerate src/engine-trace.json, in a checkout of main (with the submodule and
// local.properties) copy this file into engine-sim/src/main/kotlin/com/kostavukicevic/plants/sim/ and run
//   ./gradlew -I <this dir>/run.init.gradle.kts :engine-sim:engineTrace -PtraceArgs="<out.json> <seed> 2023-05-01 <main sha> 1-20"
// Args: output file, seed for the simulated plant and person, first day, main commit (recorded in the JSON), and an
// optional seed range to survey (one summary line per seed).
package com.kostavukicevic.plants.sim

import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.CareProfile
import com.kostavukicevic.plants.engine.Engine
import com.kostavukicevic.plants.engine.EngineState
import com.kostavukicevic.plants.engine.Event
import com.kostavukicevic.plants.engine.Moisture
import com.kostavukicevic.plants.engine.Place
import com.kostavukicevic.plants.engine.Plant
import com.kostavukicevic.plants.engine.Pot
import com.kostavukicevic.plants.engine.PotMaterial
import com.kostavukicevic.plants.engine.RainExposure
import com.kostavukicevic.plants.engine.Solar
import com.kostavukicevic.plants.engine.WaterBalance
import com.kostavukicevic.plants.engine.WaterStrategy
import kotlinx.datetime.LocalDate
import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

private const val SITE = "belgrade"
private const val LAT = 44.82
private const val DAYS = 120
private const val HORIZON = 60

private fun r(x: Double, places: Int = 3): String {
    val s = String.format(Locale.ROOT, "%.${places}f", x)
    return if ('.' in s) s.trimEnd('0').trimEnd('.') else s
}

/** Days until the engine, left alone with the real weather and its K shifted by [shiftSd] standard deviations, reaches dry. */
private fun daysToDry(plant: Plant, from: EngineState, weather: List<ObsDay>, start: Int, shiftSd: Double): Int? {
    val dry = WaterBalance.dryFraction(plant.profile)
    var s = from.copy(belief = from.belief.copy(logKMean = from.belief.logKMean + shiftSd * from.belief.sd))
    for (j in start until min(weather.size, start + HORIZON)) {
        if (s.depletion >= dry) return j - start
        s = Engine.advance(plant, s, weather[j].toWeatherDay(true))
    }
    return null
}

private fun truthDaysToDry(tp: TruthPlant, d0: Double, s0: Double, weather: List<ObsDay>, start: Int): Int? {
    val dry = WaterBalance.dryFraction(tp.plant.profile)
    var d = d0
    var s = s0
    for (j in start until min(weather.size, start + HORIZON)) {
        if (d >= dry) return j - start
        val day = Truth.day(tp, weather[j], d, s)
        d = day.endDepletion
        s = day.endSurface
    }
    return null
}

/**
 * Args: output file, the seed to write, first day, main commit, and optionally a seed range such as 1-20 to survey:
 * one line per seed on stdout, so the written seed can be compared with the rest.
 */
fun main(args: Array<String>) {
    val out = File(args[0])
    val seed = args.getOrNull(1)?.toInt() ?: 7
    val startDate = LocalDate.parse(args.getOrNull(2) ?: "2023-05-01")
    val sha = args.getOrNull(3) ?: "?"
    val all = loadWeather(SITE)
    val weather = all.subList(all.indexOfFirst { it.date == startDate }, all.size)
    args.getOrNull(4)?.split('-')?.let { (a, b) ->
        println("seed bias asks firstConfidentDay dryDays dryDaysAfterDay21 maxTrueDepletion")
        for (s in a.toInt()..b.toInt()) println(trace(s, weather, sha).second)
    }
    out.writeText(trace(seed, weather, sha).first)
    println("wrote ${out.absolutePath}")
}

/** The trace as JSON, and a one-line summary: days the true soil was past the dry fraction count as dry days. */
private fun trace(seed: Int, weather: List<ObsDay>, sha: String): Pair<String, String> {

    val plant = Plant(
        CareProfile(WaterStrategy.DRY_TOP_PART),
        canopyWidthCm = 35.0,
        pot = Pot(substrateVolumeL = 8.0, material = PotMaterial.PLASTIC),
        place = Place.Outdoor(LAT, RainExposure.PARTIAL),
    )
    val tp = TruthPlant.draw(plant, Random(seed))
    val person = Person.draw(Random(seed + 1000))
    val rng = Random(seed + 2000)
    val dry = WaterBalance.dryFraction(plant.profile)

    var state = Engine.initial(plant)
    var truthD = 0.0
    var truthS = 0.0

    fun perceive() = answerFor(truthD + person.bias + rng.gaussian() * person.noiseSd)
    fun water(doseMl: Double): Boolean {
        val ranOut = plant.pot.drainageHoles && doseMl >= truthD * tp.capacityMl
        truthD = max(0.0, truthD - doseMl / tp.capacityMl)
        truthS = surfaceAfterDose(tp, truthD, truthS, doseMl)
        return ranOut
    }
    fun word(m: Moisture?) = when (m) {
        Moisture.TOO_WET -> "wet"; Moisture.OK -> "moist"; Moisture.DRY -> "dry"; Moisture.BONE_DRY -> "bone dry"
        Moisture.DRY_OR_BONE_DRY -> "dry"; null -> null
    }

    val days = ArrayList<String>()
    var asks = 0
    var dryDays = 0
    var dryDaysLate = 0
    var maxTrue = 0.0
    var firstConfident = -1
    for (i in 0 until DAYS) {
        val obs = weather[i]
        val upcoming = (i until min(weather.size, i + 7)).map { weather[it].toWeatherDay(true) }
        val action = Engine.recommend(plant, state, upcoming).action
        val engineBefore = state.depletion
        val truthBefore = truthD
        var ask = false
        var answer: Moisture? = null
        var wateredMl = 0.0
        var hold: String? = null
        // As the harness, except that the person always does what is asked, so the trace has no skipped prompts.
        when (action) {
            is Action.WaterNow -> {
                val before = truthD
                val ranOut = water(action.doseMl.toDouble())
                wateredMl = (before - truthD) * tp.capacityMl
                state = Engine.apply(plant, state, Event.Watered(obs.date, ranOut))
            }
            is Action.CheckSoil -> {
                ask = true
                answer = perceive()
                state = Engine.apply(plant, state, Event.CheckIn(obs.date, answer))
                if (answer != Moisture.TOO_WET && answer != Moisture.OK) {
                    val before = truthD
                    val ranOut = water(truthD * tp.capacityMl * 1.15)
                    wateredMl = (before - truthD) * tp.capacityMl
                    state = Engine.apply(plant, state, Event.Watered(obs.date, ranOut))
                }
            }
            Action.RepotOrWaterDaily -> error("an 8 L pot should never need this")
            is Action.Hold -> hold = action.reason.name.lowercase()
            Action.None -> Unit
        }
        if (ask) asks++
        if (truthBefore > dry) {
            dryDays++
            if (i >= 21) dryDaysLate++
        }
        maxTrue = max(maxTrue, truthBefore)
        if (firstConfident < 0 && state.belief.sd < 0.2) firstConfident = i
        val early = daysToDry(plant, state, weather, i, +1.0)
        val likely = daysToDry(plant, state, weather, i, 0.0)
        val late = daysToDry(plant, state, weather, i, -1.0)
        val truthDry = truthDaysToDry(tp, truthD, truthS, weather, i)
        val engineD = state.depletion
        val trueD = truthD
        val sd = state.belief.sd
        val k = state.belief.k
        val day = Truth.day(tp, obs, truthD, truthS)
        truthD = day.endDepletion
        truthS = day.endSurface
        state = Engine.advance(plant, state, obs.toWeatherDay(true))

        val fields = listOfNotNull(
            "\"i\":$i", "\"date\":\"${obs.date}\"",
            "\"tmax\":${r(obs.tMaxC, 1)}", "\"tmin\":${r(obs.tMinC, 1)}", "\"rain\":${r(obs.precipitationMm, 1)}",
            "\"et0\":${r(obs.et0Mm, 2)}", "\"dayHours\":${r(Solar.dayLengthHours(LAT, obs.date.dayOfYear), 2)}",
            "\"engine0\":${r(engineBefore)}", "\"truth0\":${r(truthBefore)}",
            "\"engine\":${r(engineD)}", "\"truth\":${r(trueD)}", "\"sd\":${r(sd)}", "\"k\":${r(k)}",
            "\"range\":[${early ?: "null"},${likely ?: "null"},${late ?: "null"}]", "\"truthDry\":${truthDry ?: "null"}",
            "\"useMl\":${r(day.useMl, 0)}",
            if (ask) "\"asked\":true" else null,
            word(answer)?.let { "\"answer\":\"$it\"" },
            if (wateredMl > 0) "\"wateredMl\":${r(wateredMl, 0)}" else null,
            hold?.let { "\"hold\":\"$it\"" },
        )
        days += "{" + fields.joinToString(",") + "}"
    }

    val meta = listOf(
        "\"site\":\"Belgrade\"", "\"latitude\":$LAT", "\"seed\":$seed",
        "\"plant\":\"shrub that likes its top soil to dry, 8 L plastic pot, outdoors, partly sheltered from rain\"",
        "\"dryFraction\":${r(dry)}", "\"confidentSd\":0.2", "\"capacityMl\":${r(WaterBalance.capacityMl(plant), 0)}",
        "\"trueCapacityMl\":${r(tp.capacityMl, 0)}", "\"personBias\":${r(person.bias)}",
        "\"weather\":\"Open-Meteo Historical Weather API, CC BY 4.0 (Copernicus C3S reanalysis)\"",
        "\"generatedBy\":\"tools/engine-trace/Trace.kt on main $sha\"",
    )
    val json = "{" + meta.joinToString(",") + ",\"days\":[\n" + days.joinToString(",\n") + "\n]}\n"
    return json to "$seed ${r(person.bias)} $asks $firstConfident $dryDays $dryDaysLate ${r(maxTrue)}"
}
