// SPDX-License-Identifier: GPL-3.0-only
// Dumps one simulated plant's season, day by day, for the website's engine animation.
// Not part of the app or main. To regenerate src/engine-trace.json, in a checkout of main (with the submodule and
// local.properties) copy this file into engine-sim/src/main/kotlin/com/kostavukicevic/plants/sim/ and run
//   ./gradlew -I <this dir>/run.init.gradle.kts :engine-sim:engineTrace -PtraceArgs="<out.json> <seed> 2023-05-01 <main sha> 1-20"
// Args: output file, seed for the simulated plant and person, first day, main commit (recorded in the JSON), and an
// optional seed range to survey (one summary line per seed). The site uses seed 17: it shows the most rules at work.
// Check the result with: node tools/engine-trace/validate.mjs <out.json>
//
// The person does what the app shows, as the app shows it: a soil check is answered from the Today card's four
// answers; after an answer the engine is asked again, as the app does, and a "water" it then gives is poured at the
// app's dose; after pouring, "Did water run out of the bottom?" is answered truthfully. The forecast is the weather
// that came, for the 7 days the engine reads.
package com.kostavukicevic.plants.sim

import com.kostavukicevic.plants.engine.Action
import com.kostavukicevic.plants.engine.CareProfile
import com.kostavukicevic.plants.engine.Engine
import com.kostavukicevic.plants.engine.EngineState
import com.kostavukicevic.plants.engine.Event
import com.kostavukicevic.plants.engine.Learning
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
import kotlin.math.exp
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

/**
 * The engine left alone from [from] on day [start] with the weather that came: its depletion each day with its K as
 * believed (mid), with K one standard deviation lower (slow: the plant drinks slower than believed), and the
 * engine's own "could be dry" depletion d x exp(sd) (fast), which is what it tests to ask (Engine.recommend).
 * Each list stops the day after the slow curve reaches the dry fraction, or at the horizon.
 */
private class Projection(val mid: List<Double>, val fast: List<Double>, val slow: List<Double>)

private fun project(plant: Plant, from: EngineState, weather: List<ObsDay>, start: Int): Projection {
    val dry = WaterBalance.dryFraction(plant.profile)
    var s = from
    var slow = from.copy(belief = from.belief.copy(logKMean = from.belief.logKMean - from.belief.sd))
    val mid = ArrayList<Double>()
    val fast = ArrayList<Double>()
    val slowL = ArrayList<Double>()
    var after = -1
    for (j in start until min(weather.size, start + HORIZON)) {
        mid += s.depletion
        fast += min(1.0, s.depletion * exp(s.belief.sd))
        slowL += slow.depletion
        if (after < 0 && slow.depletion >= dry) after = 1
        else if (after > 0 && --after <= 0) break
        val w = weather[j].toWeatherDay(true)
        s = Engine.advance(plant, s, w)
        slow = Engine.advance(plant, slow, w)
    }
    return Projection(mid, fast, slowL)
}

/**
 * What the app shows as the plant's next prompt after today (Planner.status: Engine.recommend stepped day by day over
 * the [Planner.FORECAST_DAYS] = 10 days of forecast): days from today and "check" or "water", or null.
 */
private fun nextPrompt(plant: Plant, afterToday: EngineState, weather: List<ObsDay>, i: Int): Pair<Int, String>? {
    var s = afterToday
    for (j in i + 1 until min(weather.size, i + 1 + 10)) {
        val up = (j until min(weather.size, i + 1 + 10)).map { weather[it].toWeatherDay(true) }
        when (Engine.recommend(plant, s, up).action) {
            is Action.CheckSoil -> return (j - i) to "check"
            is Action.WaterNow -> return (j - i) to "water"
            else -> Unit
        }
        s = Engine.advance(plant, s, weather[j].toWeatherDay(true))
    }
    return null
}

private fun firstAtLeast(xs: List<Double>, v: Double): Int? = xs.indexOfFirst { it >= v }.takeIf { it >= 0 }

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
        println("seed bias asks waits holds firstConfidentDay dryDays dryDaysAfterDay21 maxTrueDepletion")
        for (s in a.toInt()..b.toInt()) println(trace(s, weather, sha).second)
    }
    out.writeText(trace(seed, weather, sha).first)
    println("wrote ${out.absolutePath}")
}

private fun list(xs: List<Double>) = xs.joinToString(",", "[", "]") { r(it) }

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

    val days = ArrayList<String>()
    var asks = 0
    var waits = 0
    var holds = 0
    var dryDays = 0
    var dryDaysLate = 0
    var maxTrue = 0.0
    var firstConfident = -1
    for (i in 0 until DAYS) {
        val obs = weather[i]
        val upcoming = (i until min(weather.size, i + 7)).map { weather[it].toWeatherDay(true) }
        val sd0 = Engine.inContext(plant, state).belief.sd
        val sure = sd0 < 0.2
        val action = Engine.recommend(plant, state, upcoming).action
        val engineBefore = state.depletion
        val truthBefore = truthD
        val kBefore = state.belief.k
        var answer: Moisture? = null
        var engineAnswered: Double? = null
        var learn: String? = null
        var spring = false
        var doseMl = 0
        var ranOut: Boolean? = null
        var hold: String? = null
        var reason: String? = null
        fun pour(a: Action.WaterNow) {
            doseMl = a.doseMl
            ranOut = water(a.doseMl.toDouble())
            state = Engine.apply(plant, state, Event.Watered(obs.date, ranOut!!))
        }
        when (action) {
            is Action.WaterNow -> { reason = action.reason.name.lowercase(); pour(action) }
            is Action.CheckSoil -> {
                reason = action.reason.name.lowercase()
                val m = perceive()
                answer = m
                spring = Engine.isSpringDay(LAT, obs.date, state.recent)
                val before = state.belief
                val inBand = state.depletion in Learning.band(m)
                state = Engine.apply(plant, state, Event.CheckIn(obs.date, m))
                engineAnswered = state.depletion
                val after = state.belief
                learn = when {
                    inBand -> "fits"
                    after.pendingIncrease > before.pendingIncrease || after.pendingDecrease > before.pendingDecrease -> "waits"
                    else -> "moved"
                }
                if (learn == "waits") waits++
                // The app asks the engine again once the answer is saved (Engine.recommend's same-day rule).
                val next = Engine.recommend(plant, state, upcoming).action
                if (next is Action.WaterNow) pour(next)
                else if (next is Action.Hold) hold = next.reason.name.lowercase()
            }
            Action.RepotOrWaterDaily -> error("an 8 L pot should never need this")
            is Action.Hold -> hold = action.reason.name.lowercase()
            Action.None -> Unit
        }
        if (hold != null) holds++
        if (answer != null) asks++
        if (truthBefore > dry) {
            dryDays++
            if (i >= 21) dryDaysLate++
        }
        maxTrue = max(maxTrue, truthBefore)
        if (firstConfident < 0 && state.belief.sd < 0.2) firstConfident = i
        val p = project(plant, state, weather, i)
        val truthDry = truthDaysToDry(tp, truthD, truthS, weather, i)
        val engineD = state.depletion
        val trueD = truthD
        val sd = state.belief.sd
        val k = state.belief.k
        val refill = WaterBalance.rainRefillMl(plant, obs.toWeatherDay(true))
        val day = Truth.day(tp, obs, truthD, truthS)
        truthD = day.endDepletion
        truthS = day.endSurface
        state = Engine.advance(plant, state, obs.toWeatherDay(true))
        val next = nextPrompt(plant, state, weather, i)

        val fields = listOfNotNull(
            "\"i\":$i", "\"date\":\"${obs.date}\"",
            "\"tmax\":${r(obs.tMaxC, 1)}", "\"tmin\":${r(obs.tMinC, 1)}", "\"rain\":${r(obs.precipitationMm, 1)}",
            "\"et0\":${r(obs.et0Mm, 2)}", "\"dayHours\":${r(Solar.dayLengthHours(LAT, obs.date.dayOfYear), 2)}",
            "\"engine0\":${r(engineBefore)}", "\"truth0\":${r(truthBefore)}",
            "\"engine\":${r(engineD)}", "\"truth\":${r(trueD)}", "\"sd\":${r(sd)}", "\"sd0\":${r(sd0)}", "\"k0\":${r(kBefore)}", "\"k\":${r(k)}",
            "\"sure\":$sure",
            "\"range\":[${firstAtLeast(p.fast, dry) ?: "null"},${firstAtLeast(p.mid, dry) ?: "null"},${firstAtLeast(p.slow, dry) ?: "null"}]",
            "\"mid\":${list(p.mid)}", "\"fast\":${list(p.fast)}", "\"slow\":${list(p.slow)}",
            "\"next\":${next?.let { (n, a) -> "[$n,\"$a\"]" } ?: "null"}",
            "\"truthDry\":${truthDry ?: "null"}",
            "\"useMl\":${r(day.useMl, 0)}", "\"rainMl\":${r(refill, 0)}",
            reason?.let { "\"reason\":\"$it\"" },
            answer?.let { "\"answer\":\"${it.name.lowercase()}\"" },
            engineAnswered?.let { "\"engineAnswered\":${r(it)}" },
            learn?.let { "\"learn\":\"$it\"" },
            if (answer != null) "\"spring\":$spring" else null,
            if (doseMl > 0) "\"doseMl\":$doseMl" else null,
            ranOut?.let { "\"ranOut\":$it" },
            hold?.let { "\"hold\":\"$it\"" },
        )
        days += "{" + fields.joinToString(",") + "}"
    }

    val meta = listOf(
        "\"site\":\"Belgrade\"", "\"latitude\":$LAT", "\"seed\":$seed",
        "\"plant\":\"shrub that likes its top soil to dry, 8 L plastic pot with drainage holes, outdoors, partly sheltered from rain\"",
        "\"dryFraction\":${r(dry)}", "\"confidentSd\":0.2", "\"capacityMl\":${r(WaterBalance.capacityMl(plant), 0)}",
        "\"trueCapacityMl\":${r(tp.capacityMl, 0)}", "\"personBias\":${r(person.bias)}", "\"personNoiseSd\":${r(person.noiseSd)}",
        "\"weather\":\"Open-Meteo Historical Weather API, CC BY 4.0 (Copernicus C3S reanalysis)\"",
        "\"generatedBy\":\"tools/engine-trace/Trace.kt on main $sha\"",
    )
    val json = "{" + meta.joinToString(",") + ",\"days\":[\n" + days.joinToString(",\n") + "\n]}\n"
    return json to "$seed ${r(person.bias)} $asks $waits $holds $firstConfident $dryDays $dryDaysLate ${r(maxTrue)}"
}
