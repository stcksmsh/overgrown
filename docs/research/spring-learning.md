# Learning that keeps up through spring

Research and a recommendation; the engine, data and app were unchanged by it. Section 5's rule is built in D143
(`Engine.isSpringDay`, `Engine.checkIn`); the simulator's own spring-day test here stays as measured. This builds on
[seasonality.md](seasonality.md) (#200), whose options A-D it refers to, and tests them in the simulator against a
plant whose own water use grows through spring.

Every number in the tables comes from
[`spring-learning/results.md`](spring-learning/results.md). That file is generated, deterministic and complete (every
scenario, every variant). Regenerate it with:

```
./gradlew -I engine-sim/tools/spring-learning.init.gradle.kts :engine-sim:springLearning
```

The code is `engine-sim/src/main/kotlin/com/kostavukicevic/plants/sim/SpringLearning.kt`, plus two truth options in
`Truth.kt` that are off by default, so `simReport` is unchanged. Real-plant observations come from owner
kitchen-scale weighings, Dec 2026 (private), and are described here only in general terms.

## 1. Questions

1. **Spring wake-up and growth.** Beyond what weather and light already explain, how much does a potted plant's
   water use rise from winter to late spring? Should the engine get a per-archetype seasonal factor, a K that moves
   faster in spring, or nothing?
2. **Learning speed.** Which process noise or update rule lets K follow use that doubles over 6-8 weeks without
   making prompts noisy?
3. **Bad answers.** How should the engine weight a person's first answers before any watering, and answers that do
   not fit the evidence?
4. **Wet-pot use.** A small pot loses water faster in the first 1-2 days after a watering. Should the engine model
   that as a higher use rate while the soil is wet?
5. **Moving outside in spring.** When a plant goes back out after a stay inside, what resets, and how fast should
   the engine re-learn?

## 2. Sources

- **FAO-56 ch. 6** (Allen et al. 1998), <https://www.fao.org/4/x0490e/x0490e0b.htm>.
  - "Changes in vegetation and ground cover mean that the crop coefficient Kc varies during the growing period."
  - "The lengths of the initial and development periods may be relatively short for deciduous trees and shrubs that
    can develop new leaves in the spring at relatively fast rates."
- **Fernandez, Pershey, Andresen and Cregg 2019**, *Water* 11(10):2070,
  <https://www.mdpi.com/2073-4441/11/10/2070/htm>. This is container-grown woody ornamentals in Michigan.
  - "For both years, DWU generally increased from June to mid-August, declined in September, and plateaued late
    September through October"
  - "most taxa had the lowest KC or KCadj in June or July when GI was low before plant canopies had covered the
    substrate surface."
- **UVM Extension**, "Houseplant care during winter months",
  <https://www.uvm.edu/extension/news/houseplant-care-during-winter-months>: "For most houseplants, quiescence means
  that their growth slows considerably."
- **Illinois Extension**, 2022-02-07,
  <https://extension.illinois.edu/blogs/over-garden-fence/2022-02-07-houseplants-winter-watering-and-humidity>:
  "Nearly all of our houseplants are “coasting” all winter long. They are not actively growing so they are not able to
  use water the way they used to".
- **Welch and Bishop**, *An Introduction to the Kalman Filter*, UNC TR 95-041,
  <https://techreports.cs.unc.edu/papers/95-041.pdf>.
  - "Sometimes a relatively simple (poor) process model can produce acceptable results if one “injects” enough
    uncertainty into the process via the selection of Q."
  - "R = 0.0001. The filter responds to measurements quickly, increasing the estimate variance."
  - They show the trade-off by changing R. My reading is that the ratio of Q to R is what matters, so a larger Q
    has the same effect.
- **Roth, Ardeshiri, Özkan and Gustafsson 2017**, "Robust Bayesian Filtering and Smoothing Using Student's t
  Distribution", <https://arxiv.org/abs/1703.02428>.
  - "an outlier at k = 9 results in a filtering density that does not cover the true state well. The measurement
    has a too large influence."
  - "An attempt to use gating in the KF, in order to discard measurement outliers, often leads to divergence."
- **FAO-56 ch. 8**, <https://www.fao.org/4/x0490e/x0490e0e.htm>: "the total amount of water above field capacity is
  assumed to be lost the same day by deep percolation, following any ET for that day."
- **FAO-56 ch. 7**, <https://www.fao.org/4/x0490e/x0490e0c.htm>: "When the soil surface is wet, Kr is 1." and "During
  stage 1 of the drying process, the soil surface remains wet and it is assumed that evaporation from soil exposed to
  the atmosphere will occur at the maximum rate limited only by energy availability at the soil surface."
- **Fonteno, Bailey and Nelson 1995**, "Properties of Greenhouse Substrates", NCSU,
  <https://hortscans.ces.ncsu.edu/uploads/p/r/properti_53ed0ad57a574.pdf>: "After watering a container, there will
  always be a portion of the substrate at the bottom of the container that does not drain, and pores remain saturated
  with water."
- **University of Maryland Extension**, "Moving Indoor Plants Outside",
  <https://extension.umd.edu/resource/moving-indoor-plants-outside>.
  - "Slowly introduce indoor plants that like sun into a sunnier location over a period of two weeks."
  - "Fertilize and water your indoor plants outdoors more often than when they are indoors because of increased
    photosynthesis and growth."
- **Illinois Extension**, 2025-05-30,
  <https://extension.illinois.edu/blogs/flowers-fruits-and-frass/2025-05-30-take-your-houseplants-summer-vacationto-patio>:
  "After a couple of weeks of acclimating to outdoor conditions, plants can gradually be moved to areas with partial
  shade."
- **No source found** for two claims:
  - a number for how much a typical potted plant's use rises in spring beyond the weather;
  - transpiration or uptake being highest in the wettest substrate.

## 3. Method

### Truth: a plant whose own use grows in spring

`TruthPlant.growth` (`SpringGrowth`) multiplies the truth's daily demand.

- The multiplier is 1 until an onset date, then ramps linearly to a factor over 42-56 days, which is the brief's
  "6-8 weeks".
- The factor is 1.0 (no plant-side growth, the control), 1.5 or 2.0.
- The site's onset is the first day after 1 January (1 July in Sydney) whose 10-day mean temperature reaches the
  annual mean minus 3 °C. Each plant jitters it by ±10 days.
- FAO-56 ties stage dates to temperature, not the calendar. This truth onset uses a different rule from any variant
  below, so no variant is graded against its own rule.

This is the plant side only. The weather side (ET0 outdoors; day length and, since D141, the window's light indoors)
is in both the truth and the engine already.

### Population, sites and seasons

- 20 plants per site-year, drawn from the simulator's outdoor and indoor populations with `TruthPlant.draw` and
  `Person.draw`.
- Every variant of a scenario runs the same plants and the same people.
- Sites:
  - Belgrade 2016-2024, 9 springs;
  - Sydney 2015-2024, 10 springs, which tests the southern spring of September-December through signed latitude.
- Two starts:
  - **Carried:** added on 1 October (1 April in Sydney), so the plant has a winter of learned K behind it.
  - **Added:** added on 1 March (1 September in Sydney), with no history.
- The measured spring is 1 March-30 June (Sydney 1 September-31 December).

### Metrics

All figures are per plant per spring, as a mean over plants.

- **Stress:** days the truth spent past the dry point.
- **Prompts:** soil checks plus "water now" prompts.
- **Still wet:** the share of prompts answered too wet or OK.
- **Dry-out error:** the mean absolute error in days of the predicted dry day after a refill.
- **Signed error:** the same with its sign; positive means late.
- **Late use ratio:** model use over truth use in the last 30 days. Below 1 means K is still behind the plant.
- **Before:** prompts from the start of the run to the measured spring, which is the winter cost.

### Variants

Each variant is the main engine with one change, in `SpringModel`.

- `SpringModel(MAIN)` reproduces `Engine` exactly. The test `SpringLearningTest.theDefaultConfigIsMainsEngine`
  checks this.
- A **spring day** is a day whose day length is at least 12 h and rising (from signed latitude), with a 7-day mean
  temperature of at least 8 °C. The rule needs only what the engine already has.
- Main's `Learning.update` makes one direction wait for a second consistent answer before K moves:
  `slow = if (drySideFast) !increase else increase`. With `drySideFast = false` (care data `droughtAsymmetry` NONE,
  or IN_HEAT on a cool day) a drier answer waits and a "too wet" answer moves K at once; with `true` it is the other
  way round.

| Variant | Rule |
|---|---|
| q 0.001 / 0.003 all year | `PROCESS_VARIANCE_PER_DAY` raised all year (main 0.0001) |
| spring q 0.003 | 0.003 a day only on spring days |
| spring bump 0.10 | variance +0.10 once, on the first spring day |
| spring both-fast | on spring days the answer's own direction acts at once: no waiting for a second answer either way, all plants |
| **spring both-fast, outdoor** | the same for outdoor plants only; indoor plants keep main's rule |
| spring both-fast, outdoor, 5 / 10 °C, 11.5 / 12.5 h | the same with the spring day's mean temperature or day length moved |
| both-fast all year | both-fast every day, all plants |
| spring dry-side fast, outdoor | on spring days, for outdoor plants, `drySideFast = true`: a drier answer acts at once, and a "too wet" answer now waits for a second one where main applied it at once (NONE, or IN_HEAT on a cool day) |
| dry-side fast all year, outdoor | the same every day |
| seasonal x1.3 / x1.5 | a fixed use factor ramping from 1 to 1.3 or 1.5 over 49 days from the first spring day (option C without care data) |

## 4. Results and answers

### Q1. Spring wake-up and growth

**Sources.** FAO-56 and Fernandez et al. show the plant side is real:

- FAO-56 Kc changes with ground cover, fast in deciduous plants in spring.
- Fernandez et al. find container shrubs' daily use rising from June to mid-August as canopies close.
- Extension sources say houseplants "coast" in winter.

No source gives a number for a typical potted plant beyond the weather, so the sim tests factors of 1.0, 1.5 and 2.0.
[seasonality.md](seasonality.md) §3.3-3.4 has the deciduous figures (Kc 0.20 bare to 0.95 in leaf) and notes that
evergreen Kc is nearly flat.

**Sim.** Belgrade, outdoor, carried over from winter:

| Truth growth | Variant | Stress d | Prompts | Still wet | Dry-out err d | Signed d | Late use ratio |
|---|---|---:|---:|---:|---:|---:|---:|
| x1.0 | main | 9.7 | 28.6 | 30 % | 2.2 | 1.2 | 1.00 |
| x1.0 | seasonal x1.5 | 6.9 | 32.6 | 32 % | 2.1 | -0.4 | 1.22 |
| x1.0 | spring both-fast, outdoor | 8.7 | 28.7 | 29 % | 2.1 | 0.9 | 1.05 |
| x2.0 | main | 27.6 | 34.6 | 21 % | 3.2 | 3.1 | 0.80 |
| x2.0 | seasonal x1.5 | 19.5 | 39.1 | 24 % | 1.8 | 1.5 | 0.90 |
| x2.0 | spring both-fast, outdoor | 25.6 | 35.9 | 21 % | 2.4 | 2.2 | 0.87 |

Indoor, carried over, Belgrade:

| Truth growth | Variant | Stress d | Prompts | Still wet | Dry-out err d | Signed d | Late use ratio |
|---|---|---:|---:|---:|---:|---:|---:|
| x1.0 | main | 8.9 | 29.3 | 27 % | 6.0 | -2.3 | 0.84 |
| x1.0 | seasonal x1.5 | 7.4 | 32.0 | 29 % | 7.0 | -5.4 | 1.02 |
| x2.0 | main | 21.4 | 31.9 | 21 % | 6.3 | 3.2 | 0.65 |
| x2.0 | seasonal x1.5 | 17.0 | 34.5 | 23 % | 4.9 | -0.2 | 0.79 |

**Answer.**

- A fixed seasonal factor helps a plant that grows, and harms one that does not:
  - indoors it doubles the early error, from -2.3 d to -5.4 d;
  - outdoors use overshoots by 22 %;
  - it costs 2.7-4.5 prompts per spring.
- Without knowing which plants grow, the factor does not pay. Keep it as seasonality option C: a stage curve for
  care data `dormancy = deciduous` only, once that field reaches `CareProfile`.
- For everything else, the answer is a faster K in spring (Q2), not a factor.

### Q2. Learning speed

**Sources.** Welch and Bishop: more process noise (Q) relative to measurement noise makes the filter follow the
measurements faster, at the cost of a noisier estimate. That is the prompt noise the brief wants to avoid.

**Sim.** Main against the two learning-speed families: more process noise, or an increase that acts at once. Belgrade
and Sydney, outdoor; the full grid, including the bump and threshold variants, is in results.md.

| Site, start, growth | Variant | Stress d | Prompts | Still wet | Dry-out err d | Signed d | Late use ratio | Before |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| Belgrade carried x1.0 | main | 9.7 | 28.6 | 30 % | 2.2 | 1.2 | 1.00 | 17.7 |
| | spring q 0.003 | 12.0 | 44.7 | 54 % | 2.3 | 1.2 | 1.05 | 17.7 |
| | **spring both-fast, outdoor** | 8.7 | 28.7 | 29 % | 2.1 | 0.9 | 1.05 | 17.7 |
| | spring dry-side fast | 8.1 | 29.7 | 31 % | 1.9 | 0.7 | 1.09 | 17.7 |
| | both-fast all year | 7.0 | 29.7 | 29 % | 2.1 | 0.4 | 1.12 | 17.9 |
| | dry-side fast all year | 5.1 | 32.2 | 31 % | 1.8 | -0.9 | 1.20 | 20.1 |
| Belgrade carried x2.0 | main | 27.6 | 34.6 | 21 % | 3.2 | 3.1 | 0.80 | 17.7 |
| | spring q 0.003 | 22.6 | 45.4 | 37 % | 2.6 | 2.4 | 0.96 | 17.7 |
| | **spring both-fast, outdoor** | 25.6 | 35.9 | 21 % | 2.4 | 2.2 | 0.87 | 17.7 |
| | spring dry-side fast | 24.9 | 36.3 | 21 % | 2.5 | 2.2 | 0.88 | 17.7 |
| | both-fast all year | 22.1 | 37.3 | 21 % | 2.3 | 1.9 | 0.89 | 17.9 |
| | dry-side fast all year | 19.0 | 39.3 | 23 % | 1.7 | 1.1 | 0.95 | 20.1 |
| Belgrade added x1.0 | main | 8.7 | 33.2 | 39 % | 2.4 | 1.3 | 1.00 | 0 |
| | **spring both-fast, outdoor** | 7.5 | 32.8 | 38 % | 2.1 | 0.7 | 1.08 | 0 |
| | spring dry-side fast | 6.9 | 34.1 | 39 % | 1.9 | 0.1 | 1.15 | 0 |
| Belgrade added x2.0 | main | 24.4 | 39.0 | 30 % | 2.9 | 2.7 | 0.82 | 0 |
| | **spring both-fast, outdoor** | 22.2 | 40.8 | 30 % | 2.1 | 1.9 | 0.91 | 0 |
| | spring dry-side fast | 21.0 | 41.4 | 30 % | 2.0 | 1.7 | 0.92 | 0 |
| Sydney carried x1.0 | main | 9.8 | 35.4 | 27 % | 1.9 | 1.3 | 0.92 | 30.6 |
| | spring q 0.003 | 12.9 | 51.6 | 50 % | 2.0 | 1.4 | 1.00 | 30.6 |
| | **spring both-fast, outdoor** | 8.8 | 35.3 | 26 % | 1.8 | 1.2 | 0.98 | 30.6 |
| | spring dry-side fast | 8.3 | 36.7 | 28 % | 1.7 | 0.8 | 1.02 | 30.6 |
| | dry-side fast all year | 5.5 | 38.6 | 28 % | 1.3 | -0.4 | 1.12 | 33.3 |
| Sydney carried x2.0 | main | 33.4 | 45.9 | 19 % | 2.6 | 2.5 | 0.83 | 30.6 |
| | spring q 0.003 | 27.9 | 56.4 | 32 % | 2.2 | 2.1 | 0.99 | 30.6 |
| | **spring both-fast, outdoor** | 31.8 | 47.3 | 19 % | 2.1 | 2.0 | 0.87 | 30.6 |
| | spring dry-side fast | 30.9 | 47.8 | 19 % | 2.1 | 1.9 | 0.89 | 30.6 |
| | dry-side fast all year | 25.1 | 50.9 | 20 % | 1.5 | 1.2 | 0.94 | 33.5 |
| Sydney added x2.0 | main | 30.2 | 49.9 | 25 % | 2.2 | 2.1 | 0.85 | 0 |
| | **spring both-fast, outdoor** | 27.4 | 51.5 | 23 % | 1.7 | 1.5 | 0.91 | 0 |
| | spring dry-side fast | 26.7 | 52.4 | 24 % | 1.5 | 1.3 | 0.95 | 0 |

The constants sweep on the recommended rule (spring both-fast, outdoor), stress days, outdoor:

| Site, start, growth | 8 °C, 12 h (chosen) | 5 °C | 10 °C | 11.5 h | 12.5 h |
|---|---:|---:|---:|---:|---:|
| Belgrade carried x1.0 | 8.7 | 8.7 | 8.8 | 8.7 | 8.8 |
| Belgrade carried x1.5 | 17.4 | 17.4 | 17.8 | 17.4 | 17.6 |
| Belgrade carried x2.0 | 25.6 | 25.4 | 25.9 | 25.3 | 25.7 |
| Belgrade added x2.0 | 22.2 | 22.1 | 22.3 | 21.6 | 22.4 |
| Sydney carried x2.0 | 31.8 | 31.8 | 31.8 | 31.1 | 31.9 |
| Sydney added x1.0 | 8.6 | 8.6 | 8.6 | 7.8 | 9.0 |
| Sydney added x2.0 | 27.4 | 27.4 | 27.4 | 26.7 | 27.8 |

**Answer.**

- **Do not raise the process noise.**
  - Spring q 0.003 follows the plant: the late ratio reaches about 0.96-1.0.
  - It buys that with 10-16 more prompts per spring and a still-wet share of 32-54 %.
  - It even raises stress when nothing grows (9.7 to 12.0 d).
  - Q all year also raises winter prompts (results.md: 17.7 to 25.9 at q 0.001, and 33.2 at q 0.003).
  - A one-off spring bump of 0.10 changes little.
- **What slows main down is the rule, not the noise.**
  - For a plant whose `droughtAsymmetry` is NONE, or IN_HEAT on a cool day, a "drier than predicted" answer waits
    for a second one before K moves.
  - In spring nearly every surprise is in that direction.
  - This fits the slow K seen on a real outdoor plant (owner kitchen-scale weighings, Dec 2026 (private)).
- Both answers to that are to let the spring surprise act at once. The two rules that do it differ on the other
  direction:
  - **Spring dry-side fast** sets `drySideFast = true` outdoors in spring. For NONE and cool-day IN_HEAT plants that
    also makes a "too wet" answer wait for a second one, where main applies it at once. That is a new delay on the
    overwatering side, the less conservative one.
  - **Spring both-fast** makes the answer's own direction the fast one, so a drier answer and a "too wet" answer both
    act at once. Nothing that main applies at once is delayed.
- On the doc's own numbers (outdoor, both sites, carried and added, x1.0-2.0):
  - Spring both-fast, outdoor cuts stress by 1.0-2.8 d per spring (about 5-13 %) and dry-out error by 0.1-0.8 d,
    for -0.4 to +1.8 prompts. Its still-wet share is never above main's (0-2 points lower). When nothing grows
    (x1.0) its overshoot is a late ratio of 1.05-1.08 at Belgrade, with the signed error still positive (0.7-0.9 d).
  - Spring dry-side fast cuts 0.5-1.2 d more stress. Its dry-out error is also lower than both-fast's in 5 of the 7
    rows of the table above (Belgrade carried x1.0, Belgrade added x1.0, Belgrade added x2.0, Sydney carried x1.0 and
    Sydney added x2.0; e.g. Belgrade carried x1.0 1.9 against 2.1 d, Sydney added x2.0 1.5 against 1.7 d), equal in
    Sydney carried x2.0 (2.1 against 2.1 d), and higher in Belgrade carried x2.0 (2.5 against 2.4 d); its signed error is closer to 0 in most rows (Belgrade carried x1.0: 0.7 against
    0.9 d). It costs 0.4-1.4 more prompts than both-fast, a still-wet share 0-2 points above both-fast's (up to 1
    point above main's, in three rows), more overshoot (1.09 against 1.05, and 1.15 against 1.08 at Belgrade x1.0),
    and the delayed "too wet" answer above.
- So both-fast gives up 0.5-1.2 d of stress relief and 0.1-0.2 d of dry-out error against dry-side fast, and wins
  on prompts, still-wet share and overshoot. The deciding reason is the "too wet" answer: dry-side fast delays it
  for NONE and cool-day IN_HEAT plants, where main applies it at once, and both-fast delays nothing main applies at
  once. The rule to build is **spring both-fast, outdoor**.
- Indoors, both-fast for all plants is mixed (stress -0.2 to +0.3 d against main, still-wet 0-2 points lower), so
  the rule stays outdoor only and indoor plants keep main's rule.
- **Both-fast all year** gains more (Belgrade carried x1.0: 9.7 to 7.0 d), but costs 0.2 winter prompts, a 1.12-1.13
  overshoot at Belgrade x1.0, and drops the care data's drought asymmetry all year; summer was not measured.
  **Dry-side fast all year** gains more again at 2.4 winter prompts and 1.20-1.23 overshoot.
- **Constants sweep** (table above; full rows in results.md):
  - 7-day mean 5 / 8 / 10 °C: up to 0.4 d apart at Belgrade (17.4 / 17.4 / 17.8 at carried x1.5; 25.4 / 25.6 / 25.9
    at carried x2.0) and identical at Sydney, whose spring is warm by the time the day passes 12 h. 8 °C sits in the
    middle; 10 °C is the worst of the three in every Belgrade row.
  - Day length 11.5 / 12 / 12.5 h: 11.5 h starts the rule earlier and cuts up to 0.8 d more stress (Sydney added
    x1.0: 8.6 to 7.8 d) for up to 1.3 more prompts (Sydney added x1.5: 45.9 to 47.2); 12.5 h gives back 0.1-0.5 d.
    12 h, the equinox, is a physical anchor and inside that band.

### Q3. Bad answers

**Reading of "scale-free evidence".** An answer is about where the soil is. It says something about K, the plant's
rate, only when the engine knows where the soil started. That is after a watering (or rain that fills the pot), the
event that fixes the depletion at a known point. Before the first watering the depletion is the add-time guess, so a
"Dry" mostly corrects the guess, not the rate. The private case of a generic "Dry" before the first watering pushing K
up (later corrected, still wrong) fits that reading.

**Sources.** Roth et al.: a Gaussian filter gives an outlier "a too large influence". They recommend a heavy-tailed
(Student's t) likelihood and warn that gating outliers out "often leads to divergence".

**Sim.** Belgrade, outdoor.

- "Unknown start" means a plant added at a random depletion between 0 and 1 that the person answers on the add day.
- "Wet-biased" means a person whose answers read the soil 0.2 wetter than it is (OK at nearly dry).

| Scenario | Variant | Stress d | Prompts | Still wet | Dry-out err d | Signed d | Late use ratio | Before |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| carried, honest x1.0 | main | 9.7 | 28.6 | 30 % | 2.2 | 1.2 | 1.00 | 17.7 |
| | no K before first watering | 10.0 | 29.8 | 31 % | 2.5 | 0.8 | 1.02 | 23.2 |
| | mixture 0.1 | 10.5 | 29.3 | 32 % | 2.6 | 1.7 | 1.03 | 18.6 |
| added, unknown start x1.0 | main | 8.1 | 34.0 | 38 % | 2.4 | 0.3 | 1.10 | 0 |
| | no K before first watering | 8.8 | 36.3 | 42 % | 2.5 | 1.0 | 1.00 | 0 |
| | mixture 0.1 | 10.0 | 36.1 | 41 % | 2.3 | -0.2 | 1.09 | 0 |
| | spring dry-side fast | 6.0 | 35.4 | 37 % | 2.1 | -0.8 | 1.18 | 0 |
| | spring both-fast, outdoor | 6.9 | 34.1 | 37 % | 2.1 | -0.3 | 1.14 | 0 |
| 10 % random x1.0 | main | 10.7 | 29.0 | 31 % | 2.3 | 1.3 | 0.99 | 17.6 |
| | mixture 0.1 | 10.3 | 29.5 | 31 % | 2.2 | 1.2 | 0.98 | 18.4 |
| | spring both-fast, outdoor | 9.2 | 29.2 | 30 % | 2.0 | 0.9 | 1.03 | 17.6 |
| wet-biased x1.0 | main | 29.8 | 23.1 | 34 % | 5.8 | 5.7 | 0.80 | 16.0 |
| | no K before first watering | 28.3 | 24.7 | 38 % | 5.4 | 4.9 | 0.79 | 26.6 |
| | mixture 0.1 | 29.3 | 23.2 | 35 % | 6.1 | 5.9 | 0.79 | 17.0 |
| | spring dry-side fast | 26.5 | 24.4 | 35 % | 4.5 | 4.3 | 0.86 | 16.0 |
| | spring both-fast, outdoor | 27.9 | 23.4 | 33 % | 4.9 | 4.8 | 0.82 | 16.0 |

Sydney shows the same (added, unknown start: main 9.5 d, no-K 10.8 d, mixture 11.0 d, both-fast 8.5 d; wet-biased:
main 29.5 d, both-fast 28.1 d, dry-side fast 26.6 d). Indoors, no-K before the first watering moves the added plant's
signed error from -6.2 to -4.7 d, but adds 1.3 stress days.

- "No K before first watering": answers before the first watering correct the depletion but leave K alone.
- "Mixture 0.1": a 10 % outlier component in the answer likelihood, a cheap heavy tail.

**Answer.** Change no weighting.

- No K before the first watering does remove the early overshoot (late ratio 1.10 to 1.00). It costs stress (+0.7
  d), prompts (+2.3) and, for carried plants, 5.5 winter prompts. The early K error it removes is what keeps an added
  plant safe in spring.
- The outlier mixture helps slightly with random and wet-biased answers:
  - Outdoors at Belgrade: 10 % random answers 10.7 to 10.3 d (x1.0) and 28.7 to 27.8 d (x2.0); wet-biased 29.8 to
    29.3 d (x1.0). Spring both-fast helps more in each of those rows.
  - Indoors, where spring both-fast equals main: wet-biased answers 23.0 to 21.8 d and 39.1 to 37.3 d at Belgrade,
    23.0 to 21.0 d and 42.1 to 41.9 d at Sydney; random answers 9.8 to 9.6 d at Belgrade x1.0, and 10.0 to 9.4 d and
    25.0 to 24.1 d at Sydney (Belgrade x2.0 is 21.8 to 22.0 d, slightly worse).
  - It is worse with honest answers outdoors (Belgrade 9.7 to 10.5 d), at Sydney outdoors with random answers (10.7
    to 11.5 d), and with an unknown start everywhere (outdoors Belgrade 8.1 to 10.0 d; indoors 8.3 to 10.7 d and 17.9
    to 20.8 d at Belgrade, 8.5 to 11.0 d and 19.3 to 22.2 d at Sydney). It adds 0.8-1.9 winter prompts indoors.
  - So it is not worth building as a general rule; its indoor wet-biased gain is noted under owner questions.
- A wet-biased person is the real failure: stress triples (9.7 to 29.8 d; 27.6 to 54.5 d at x2.0), and no weighting
  rule fixes it. The answers are consistent, just shifted, so nothing in them looks like an outlier. Both learning
  rules soften it a little (Belgrade x1.0: 29.8 to 27.9 d with both-fast).
- The fix is on the person's side (answer copy, or a one-time calibration against a weighing or a known-dry pot).
  That is a product decision, so it is listed as an owner question.
- The private "OK at bone dry" plant had a roughly right K. Its problems were its dry point and top-ups, which this
  slice does not cover.

### Q4. Wet-pot use

**Sources.**

- FAO-56 ch. 8 treats water above field capacity as gone the same day. That is the post-watering excess modelled in
  #174 (parked), which moved no prompt.
- FAO-56 ch. 7 says a wet surface evaporates at the full energy-limited rate (stage 1) until it dries, which is a
  wetter-is-faster use inside the bucket.
- Fonteno et al. describe the saturated perched layer left after watering.
- No source found for uptake or transpiration peaking in the wettest substrate.

**Truth and variant.** `TruthPlant.wetLoss` (`WetLoss`) adds an hourly loss of `rate x (1 - depletion / below)` of
capacity while depletion is below `below`, with rate U(0.3, 0.8) a day and below U(0.1, 0.35). That puts most of the
extra loss in the first 1-2 days after a watering, as in the private finding. The engine variant adds the same form with fixed constants.

| Site, pots | Truth wet loss | Variant | Stress d | Prompts | Still wet | Dry-out err d | Signed d |
|---|---|---|---:|---:|---:|---:|---:|
| Belgrade 0.5-3 L | off | main | 7.5 | 28.0 | 30 % | 2.6 | 1.5 |
| | off | wet rate 0.5 below 0.2 | 10.7 | 29.8 | 33 % | 2.7 | 1.5 |
| | on | main | 7.8 | 35.3 | 29 % | 2.0 | 1.3 |
| | on | wet rate 0.5 below 0.2 | 7.6 | 37.6 | 30 % | 1.8 | 0.9 |
| Belgrade 3-20 L | on | main | 8.8 | 35.8 | 28 % | 1.8 | 1.1 |
| | on | wet rate 0.5 below 0.2 | 9.7 | 37.2 | 29 % | 2.0 | 1.4 |
| Sydney 0.5-3 L | off | main | 8.6 | 34.5 | 27 % | 1.9 | 1.2 |
| | off | wet rate 0.5 below 0.2 | 10.7 | 36.9 | 30 % | 2.4 | 1.8 |
| | on | main | 8.5 | 41.3 | 24 % | 1.5 | 1.1 |
| | on | wet rate 0.5 below 0.2 | 7.2 | 44.0 | 26 % | 1.5 | 0.9 |

**Answer.** Not worth building.

- When the truth has the loss, main's K absorbs most of it: main's stress is already as low with the loss as without
  (7.8 against 7.5 d).
- Modelling the loss saves at most 1.3 stress days in small pots. It costs 1.4-2.7 prompts and makes larger pots
  worse.
- Where the truth has no such loss, modelling it adds 2-4 stress days.
- The days-late finding is the fixed dry day of a bucket whose top layer dries faster than its mean. That is a timing
  shape, not a rate K could learn, and the payoff is within noise. This agrees with #174.

### Q5. Moving outside in spring

The engine has this since D116: K is kept per context, indoor and outdoor. On bring-in the outdoor K is parked and
gains daily process variance; on take-out it comes back.

Indoor light (`lightSetOn`, the window direction) belongs to the indoor place, so an outdoor plant has no light state
to reset. Outdoors the light is in ET0.

**Sources.** Maryland and Illinois Extension: acclimatise over about two weeks, and water more often outdoors because
of "increased photosynthesis and growth". The rise is real, and in the direction a spring rule should speed up.

**Sim.** Outdoor plants brought in on 1 November and taken out on 1 April (Sydney 1 May / 1 October), measured from
the take-out day.

| Site, growth | Variant | Stress d | Prompts | Still wet | Dry-out err d | Signed d | Late use ratio |
|---|---|---:|---:|---:|---:|---:|---:|
| Belgrade x1.0 | main (keep parked K) | 7.3 | 25.6 | 33 % | 2.5 | 1.5 | 1.00 |
| | take-out bump 0.10 | 7.9 | 27.5 | 39 % | 2.8 | 1.7 | 1.00 |
| | take-out reset to prior | 7.6 | 28.1 | 39 % | 2.6 | 0.9 | 1.04 |
| | spring q 0.003 | 9.5 | 39.3 | 56 % | 2.3 | 1.2 | 1.05 |
| | spring dry-side fast | 5.4 | 27.1 | 34 % | 2.2 | 0.5 | 1.13 |
| | **spring both-fast, outdoor** | 6.6 | 25.7 | 32 % | 2.3 | 0.9 | 1.06 |
| Belgrade x2.0 | main (keep parked K) | 24.5 | 30.8 | 23 % | 3.3 | 3.1 | 0.81 |
| | take-out bump 0.10 | 23.0 | 33.1 | 27 % | 3.0 | 2.9 | 0.80 |
| | take-out reset to prior | 22.6 | 33.9 | 28 % | 2.8 | 2.5 | 0.85 |
| | spring dry-side fast | 21.3 | 33.1 | 23 % | 2.4 | 2.1 | 0.93 |
| | **spring both-fast, outdoor** | 22.1 | 32.3 | 22 % | 2.7 | 2.5 | 0.92 |
| Sydney x1.0 | main (keep parked K) | 8.7 | 29.3 | 31 % | 2.1 | 1.5 | 0.93 |
| | take-out reset to prior | 9.0 | 31.5 | 36 % | 2.3 | 1.1 | 0.96 |
| | spring dry-side fast | 6.3 | 30.7 | 32 % | 1.7 | 0.5 | 1.04 |
| | **spring both-fast, outdoor** | 7.0 | 29.5 | 29 % | 2.0 | 1.1 | 0.98 |
| Sydney x2.0 | main (keep parked K) | 28.9 | 37.5 | 19 % | 2.7 | 2.7 | 0.83 |
| | take-out reset to prior | 25.1 | 41.2 | 23 % | 2.0 | 1.9 | 0.87 |
| | spring dry-side fast | 24.9 | 40.3 | 20 % | 1.9 | 1.7 | 0.95 |
| | **spring both-fast, outdoor** | 25.9 | 39.5 | 19 % | 2.0 | 1.9 | 0.90 |

**Answer.** Reset nothing.

- Keep D116's parked outdoor K.
- A bump or a reset adds 2-4 prompts and a higher still-wet share. It helps only when the plant has grown, and then
  less than either spring rule does.
- With spring both-fast the re-learning after take-out is about as fast as the evidence allows: the first surprising
  answer moves K, either way. Stress falls 0.7-3.0 d at both sites (Belgrade 7.3 to 6.6 and 24.5 to 22.1; Sydney 8.7
  to 7.0 and 28.9 to 25.9), for 0.1-2.0 more prompts, with a still-wet share 0-2 points below main's.
- Spring dry-side fast falls 1.9-4.0 d (Sydney x2.0: 28.9 to 24.9) for 1.4-2.8 more prompts, at the costs given in Q2.

### Edges

- **Southern spring.** Sydney runs September-December. The spring-day rule follows signed latitude, so day length is
  rising from the June solstice. Sydney's gains are of the same size as Belgrade's in every table.
- **Added in spring against carried over.** Spring both-fast helps both. Added plants gain slightly more (Belgrade
  x2.0: 24.4 to 22.2 d against 27.6 to 25.6 d), because their K is unsure from the start.
- **Indoor plants with no move.** The recommended rule is outdoor only, and its indoor rows are identical to main's.
  - Both-fast for all plants moved indoor stress by -0.2 to +0.3 d (results.md), nothing useful.
  - Indoors, main under-predicts late-spring use at x1.0 (late ratio 0.84-0.90), before any plant-side growth. That
    is a weather-side or calibration gap, listed under open.

## 5. Recommendation: the slice to build next

**Spring surprises act at once, outdoors, in either direction.**

Rule, in `Engine.checkIn`: for a plant whose place is outdoor, on a spring day, pass
`drySideFast = Learning.band(moisture).start > depletion` to `Learning.update`, so the answer's own direction is the
fast one: a drier-than-predicted answer raises K at once, and a wetter one lowers it at once. Otherwise use the care
data's `droughtAsymmetry` as now. No answer that main applies at once is delayed. A spring day is one where all of
these hold:

- `Solar.dayLengthHours(lat, doy) >= SPRING_DAY_LENGTH_H`;
- the day length is greater than the previous day's;
- the mean of the 7 most recent days' (tMax + tMin) / 2 is at least `SPRING_MEAN_C`.

Constants for `Coefficients.kt`:

| Constant | Value | Label | Range | Source |
|---|---|---|---|---|
| `SPRING_DAY_LENGTH_H` | 12.0 | PRIOR | 11.5-12.5 | the equinox, where day length passes 12 h going up (FAO-56 eq. 34, `Solar.kt`); swept here: 11.5 h cuts up to 0.8 d more stress for up to 1.3 more prompts, 12.5 h gives back 0.1-0.5 d |
| `SPRING_MEAN_C` | 8.0 | PRIOR | 5-10 | swept here: 5 and 8 °C within 0.2 d of each other, 10 °C up to 0.4 d worse at Belgrade, identical at Sydney |
| `SPRING_WINDOW_DAYS` | 7 | PRIOR | 5-10 | reuse `WINTER_MODE_WINDOW_DAYS` (D116) |

What it buys and costs, in this experiment's numbers, per plant per spring, outdoors:

- It buys 1.0-2.8 fewer stress days and 0.1-0.8 d less dry-out error at Belgrade and Sydney, for carried and added
  plants, and 0.7-3.0 fewer stress days for plants taken out after a winter inside.
- It costs -0.4 to +2.0 prompts, a still-wet share 0-2 points below main's, no winter cost, and a late ratio of up to
  1.08 when nothing grows.
- It does not touch indoor plants.
- Against spring dry-side fast it gives up 0.5-1.2 d of stress relief and 0.1-0.2 d of dry-out error, for fewer
  prompts, a lower still-wet share, less overshoot and no new delay on "too wet" answers.

Done means for that slice:

- `simReport` moves only outdoor spring cells and does not raise outdoor summer still-wet.
- A unit test shows a spring "Bone dry" moving K on the first answer for a NONE plant, where main waits.
- A unit test shows a spring "Too wet" still moving K on the first answer for an ALWAYS plant, where main waits, and
  one for a NONE plant, as main does.
- A unit test shows an indoor plant unchanged.

Not recommended:

- Spring dry-side fast: it adds a wait to "too wet" answers for NONE and cool-day IN_HEAT plants, the less
  conservative side for overwatering, for 0.5-1.2 d more stress relief and 0.1-0.2 d less dry-out error.
- More process noise (Q2): noisier prompts.
- A generic seasonal factor (Q1): it harms plants that do not grow. Keep it as seasonality option C for deciduous
  plants once `dormancy` reaches `CareProfile`.
- A K freeze before the first watering, or an outlier mixture (Q3).
- A wet-pot use rate (Q4).
- A take-out reset (Q5).

A follow-up the same slice can measure: both-fast all year outdoors gains more in spring (Belgrade carried x1.0: 9.7
to 7.0 d), costs 0.2 winter prompts and a 1.12-1.13 overshoot for plants that do not grow, and drops the care data's
drought asymmetry all year. Build it only if the full-year sim report shows summer still-wet does not rise.

## 6. Owner questions

1. **Answers that read wetter than the soil** (Q3). A person who says OK when the pot is nearly dry triples the stress
   days, and no learning rule can see it. Should the app:
   - (a) change the answer copy (for example, describe each answer by touch at a stated depth);
   - (b) offer a one-time calibration (answer once on a known-dry pot or after a weighing);
   - (c) leave it?

   This is a product decision; the engine slice above does not depend on it. An engine-side candidate for the indoor
   case: a mixture-style down-weighting of surprising answers (Q3, "mixture 0.1") cut indoor wet-biased stress by
   0.2-2.0 d (Belgrade x2.0: 39.1 to 37.3 d; Sydney x1.0: 23.0 to 21.0 d), but costs 2.4-2.9 d with an unknown start
   indoors, so it would need its own slice to make it pay.

## 7. Open

- Indoor late-spring use is under-predicted at x1.0 (late ratio 0.84-0.90 at Belgrade and Sydney) with no plant-side
  growth in the truth. This is a weather-side or calibration gap on main, not part of this slice.
- No source gives a typical potted plant's spring rise beyond the weather. The 1.5x and 2.0x truths are bounds, not
  estimates.
- Summer was not measured. The follow-up in section 5 needs it.
