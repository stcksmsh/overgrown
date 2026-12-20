# Seasonal growth and dormancy in potted-plant water use

Question (owner): the plants were added in winter with no growth; in spring they grow and use more. How much does a
potted plant's water use change across the year beyond what the weather already explains, and how should the engine
model it? Research and proposal only; no code changed.

Code references are to `origin/main` at 0621dc1. Figures marked *computed* are reproducible from the
cited equation and the named input; every other figure carries a quote and a link.

## 1. Two kinds of seasonal change

- **Weather side.** Demand from the air and light: outdoor reference evapotranspiration ET0, and indoors the light
  that reaches the spot. FAO-56 puts this in ET0 and keeps the plant out of it: "The Kc coefficient incorporates
  crop characteristics and averaged effects of evaporation from the soil", with weather in ETo
  ([FAO-56 ch. 6](https://www.fao.org/4/x0490e/x0490e0b.htm)).
- **Plant side.** Leaf area and activity: canopy growth, leaf-out and leaf drop, rest. FAO-56: "Changes in vegetation
  and ground cover mean that the crop coefficient Kc varies during the growing period"
  ([FAO-56 ch. 6](https://www.fao.org/4/x0490e/x0490e0b.htm)).

The owner's case (no growth in winter, growth in spring) is both at once: more light and heat, and more leaves.

## 2. What the engine models today

Checked at `origin/main` 0621dc1, after the window-light work (D141, PR #217) and fast spring learning outdoors
(D143, PR #221). `E/` is `engine/src/commonMain/kotlin/com/kostavukicevic/plants/engine/`.

### Outdoors

- Use is ET0 x canopy coefficient x canopy area x material x K (`E/WaterBalance.kt:87-93`, called at
  `E/WaterBalance.kt:170`). ET0 is the provider's, else Hargreaves from temperature, latitude and day of year
  (`E/WaterBalance.kt:80-81`, `E/Solar.kt:134`). The weather season is fully in.
- The canopy coefficient is one constant all year, `OUTDOOR_CANOPY_COEFFICIENT = 0.75` (`E/Coefficients.kt:134`).
  No crop stage, no leaf-out, no leaf drop.
- Canopy area comes from `Plant.canopyWidthCm` (`E/WaterBalance.kt:168`, `E/Inputs.kt:103`), set when the plant is
  added and changed only if the person edits it. The planned growth prompt (D115, `docs/DECISIONS.md:1014`) is not
  built: no code in `app`, `data` or `engine` asks whether a plant has grown.
- On a spring day (day length at least 12 h and rising, 7-day mean at least 8 °C; `E/Engine.kt:158-164`,
  `E/Coefficients.kt:417`, `:424`) a check-in answer moves K at once in its own direction (`E/Engine.kt:167-169`).
  This speeds learning; it does not predict the rise, so a check must still come out wrong first.

### Indoors

- Use is reference use x canopy ratio x light term x temperature x humidity x material x K
  (`E/WaterBalance.kt:159-164`). The comment reads "No season factor: the light's seasonal curve ([indoorLightHours])
  and temperature already carry the season" (`E/WaterBalance.kt:157`), following `docs/BRIEF.md:139` and `:141`.
- **Indoor light does vary by day of year, by window direction.** `indoorLightHours` (`E/WaterBalance.kt:126-133`)
  gives the set day's day length times S(day) / S(set day), with S = `Solar.windowLight` (`E/Solar.kt:94-104`): Ra
  (FAO-56 eq. 21, `E/Solar.kt:41-48`) for east and west, Ra + w x Rv for north and south with
  `WINDOW_SUN_WEIGHT = 1.08` (PRIOR, `E/Coefficients.kt:176`), the mean of the four for Not sure. The ratio is bounded
  at 14.2 (`E/Coefficients.kt:200`) and latitude at 66 degrees (`E/Coefficients.kt:191`). Latitude is signed, so the
  curve reverses south of the equator. The set day and direction are the plant's (`E/Inputs.kt:67`, `:73`;
  `data/src/commonMain/kotlin/com/kostavukicevic/plants/data/Planner.kt:108`); with no set day, or before it, the
  light follows day length only (`E/WaterBalance.kt:128`).
- **Light does not follow clouds:** S is light above the atmosphere; the lux is the plant's stored reading or its
  class's typical value (`E/WaterBalance.kt:160`), fixed apart from the curve.
- **Temperature does not carry the season indoors:** indoor plants run on synthetic days at
  `INDOOR_TEMP_REFERENCE_C` (`Planner.kt:215`), and the temperature term uses the spot's fixed warmth class
  (`Planner.kt:107`, `E/WaterBalance.kt:146`). Dry air is a fixed toggle (`E/Inputs.kt:63`). So "temperature already
  carries the season" holds outdoors only.
- The fast spring rule above is outdoor only (`E/Engine.kt:167`); indoor plants keep the care data's asymmetry.

### Learning and other pieces

- K drifts with process variance `PROCESS_VARIANCE_PER_DAY = 0.0001` (`E/Coefficients.kt:386`, applied daily at
  `E/Engine.kt:101`). Over 90 days that adds a standard deviation of sqrt(0.009) = 0.095 log units (*computed*); a
  doubling of use is ln 2 = 0.69. Faster movement comes after a surprising check, +0.05 variance
  (`E/Learning.kt:113-114`, `E/Coefficients.kt:396`).
- Care data parses a `dormancy` field (none, winter rest, summer dormancy, deciduous; `docs/BRIEF.md:216`,
  `caredb/src/commonMain/kotlin/com/kostavukicevic/plants/caredb/CareDb.kt:185`), but no file under `engine/src` or
  `data/src` reads it.
- `BASELINE_SEASON_WEIGHT` (`E/Coefficients.kt:436`, used at `E/Baseline.kt:48`) is indexed by calendar month with no
  latitude shift. It shapes only the naive baseline, not the engine, but it is wrong south of the equator.
- The simulator's truth now has the indoor window season with measured clouds
  (`engine-sim/src/main/kotlin/com/kostavukicevic/plants/sim/Truth.kt:218-226`) but no plant-side season: outdoor
  truth is a fixed coefficient on ET0 and every canopy is fixed (`Truth.kt:253-256`). The sim cannot see a leaf-habit
  or growth gap today.

## 3. Findings

### 3.1 Outdoor weather-side swing (already modelled)

Monthly means of the sim's weather archive (Open-Meteo, 2015-2024, `engine-sim/src/main/resources/weather/`),
*computed* with awk over the `et0_mm` and `radiation_mj` columns:

| site | ET0 Dec | ET0 Jul | Jul/Dec | radiation Dec | radiation Jul | Jul/Dec |
|---|---|---|---|---|---|---|
| Belgrade 44.8 N | 0.69 mm | 5.20 mm | 7.5x | 4.2 MJ | 23.5 MJ | 5.6x |
| Edinburgh 56.0 N | 0.53 mm | 2.89 mm | 5.5x | 1.3 MJ | 16.6 MJ | 12.8x |
| Seville 37.4 N | 1.45 mm | 7.30 mm | 5.0x | 8.3 MJ | 28.1 MJ | 3.4x |

Outdoors the engine already scales use by these ratios through ET0. The owner's "more usage in spring" is mostly
this, for an outdoor plant.

### 3.2 Indoor weather-side swing (modelled since D141, clear sky only)

- Indoor daylight follows outdoor sky light. The CIE defines the daylight factor as the "quotient of the
  illuminance at a point on a given plane due to the light received directly and indirectly" from the sky to the
  outdoor horizontal illuminance from the same sky ([CIE e-ILV 17-29-105](https://cie.co.at/node/7614)). A fixed
  ratio means indoor illuminance rises and falls with outdoor sky light through the year.
- Day length alone, June / December, FAO-56 eq. 34 *computed* as in `E/Solar.kt:107`: Belgrade 15.4 / 8.6 h =
  1.79x, light term 1.59x after the 0.8 exponent (`E/Coefficients.kt:162`); Edinburgh 17.3 / 6.7 h, light term 2.14x.
  This was the whole indoor season before D141, and is still what a plant with no set day gets.
- Extraterrestrial radiation Ra, FAO-56 eq. 21 ([FAO-56 ch. 3](https://www.fao.org/4/x0490e/x0490e07.htm)),
  *computed* as in `E/Solar.kt:42`, 21 June / 21 December: Belgrade 41.9 / 10.6 MJ = 3.97x, light term 3.01x;
  Edinburgh 41.5 / 4.1 = 10.1x, light term 6.35x; Sydney (-33.9) 16.2 / 44.3 = 0.37x, the swing reversed.
- Measured window planes swing differently by direction: PVGIS SARAH3 June / December at Belgrade, north 5.35x, east
  4.46x, south 1.39x, west 4.33x, horizontal 5.67x (`docs/research/seasonal-light.md:162-166`, from the
  [PVGIS API](https://joint-research-centre.ec.europa.eu/photovoltaic-geographical-information-system-pvgis/getting-started-pvgis/api-non-interactive-service_en)).
  Against that, the June / December miss in light-term units at Belgrade was 2.42x north, 2.09x east, 0.82x south
  (over-predicted) and 2.04x west with day length alone, and is 1.10x, 1.12x, 1.22x and 1.09x with the engine's G-NS
  curve; Edinburgh's south window keeps the largest, 1.41x (same table, `seasonal-light.md:162-170`). The engine's
  Belgrade light-term swings are pinned in
  `engine/src/commonTest/kotlin/com/kostavukicevic/plants/engine/SeasonalLightTest.kt:58-60`.
- **What is left:** the curve has no clouds. In the sim, whose truth uses measured radiation, D141 cut Belgrade
  indoor relative dry-out error from 33 % to 27 % and Edinburgh's from 32 % to 25 %, while Seville's rose from 20 %
  to 29 % (`docs/DECISIONS.md:1217`). The large indoor weather-side miss this research first found is closed; a
  residual of about 1.1-1.2x by window, and day-to-day cloud, remain for K.
- Extension sources tie the indoor winter slowdown to light, not to a set dormancy: "During the short days of
  winter, plants experience a rest period and usually need very little or no additional fertilizer"
  ([Illinois Extension](https://extension.illinois.edu/houseplants/care)); "A plant in a warm, dry, sunny location
  needs more frequent watering than one in a cool, low-light environment"
  ([Clemson HGIC](https://hgic.clemson.edu/factsheet/indoor-plants-watering/)). Neither gives a number. No study
  was found that measured houseplant water use summer against winter at equal light.

### 3.3 Plant side: deciduous and herbaceous outdoor plants

- FAO-56 Table 12, apples, cherries, pears, no ground cover, killing frost: "0.45 | 0.95 | 0.70" for Kc ini, mid,
  end; footnote 18: "These Kc end values represent Kc prior to leaf drop. After leaf drop, Kc end » 0.20 for bare,
  dry soil or dead ground cover" ([FAO-56 ch. 6](https://www.fao.org/4/x0490e/x0490e0b.htm)). At equal ET0 a leafy
  deciduous tree uses 0.95 / 0.20 = 4.75x what it uses bare (*computed* from the quoted values), and the start of
  the season (0.45) is half of mid-season.
- Leaf-out timing follows temperature, not the calendar: stage dates "are affected by weather conditions in general
  and by mean daily air temperature in particular", and "the length of time between planting and effective full
  cover will vary with climate, latitude, elevation and planting date"
  ([FAO-56 ch. 6](https://www.fao.org/4/x0490e/x0490e0b.htm)). FAO-56's frost-bound seasons, Table 11 footnote 4:
  "alfalfa: last -4° C in spring until first -4° C in fall"; "grass: 7 days before last -4° C in spring and 7 days
  after last -4° C in fall" (same page). FAO-56 also: "The lengths of the initial and development periods may be
  relatively short for deciduous trees and shrubs that can develop new leaves in the spring at relatively fast
  rates" (same page).
- Canopy growth in pots: container shrubs grown from plugs (Michigan, 10.2 L pots) had monthly Kc for Hydrangea
  arborescens 'Abetwo' control of 1.56 in June and 5.07 in August (Table 4), 3.2x in two months (*computed*), and
  "most taxa had the lowest KC or KCadj in June or July when GI was low"; "Crop coefficients have been shown to
  increase as plants grow" ([Fernandez et al. 2019, Water 11:2070](https://mdpi.com/2073-4441/11/10/2070)). These
  are young, fast-growing nursery plants; a mature potted shrub grows far less in a season.

### 3.4 Plant side: evergreens

- FAO-56 Table 12, citrus without ground cover, 70 % canopy: "0.70 | 0.65 | 0.70"; conifer trees "1.00 | 1.00 |
  1.00" ([FAO-56 ch. 6](https://www.fao.org/4/x0490e/x0490e0b.htm)). Evergreen Kc is nearly flat through the year;
  the season is in ET0.
- For container shrubs Fernandez et al. cite: "KC of container-grown shrubs was relatively consistent across warm
  and cool phases of a production cycle" ([Fernandez et al. 2019](https://mdpi.com/2073-4441/11/10/2070)).
- Evergreen houseplants: the sources above give only qualitative slowdown, attributed to short days (3.2). Their
  plant-side change is canopy growth, which is slow and continuous.

## 4. What the engine misses, in order of size

1. **Leaf habit outdoors** (3.3): a deciduous plant's coefficient changes about 4.75x between bare and full leaf at
   equal ET0; winter ET0 is low (3.1), so in absolute ml this matters mostly at leaf-out in spring and leaf drop in
   autumn, where ET0 is moderate. Nothing reads `dormancy` (section 2).
2. **Canopy growth**, indoors and out (3.3, 3.4): up to about 3x in a season for young nursery plants, much less for
   established ones; species and age specific, no general rate found. The width is fixed at add time.
3. **Indoor clouds and the window residual** (3.2): about 1.1-1.2x by window at Belgrade, 1.4x for a south window in
   Edinburgh, plus day-to-day cloud. Weather side; the large indoor miss is closed by D141.
4. **Indoor learning in spring**: the fast spring rule is outdoor only, so an indoor plant's growth is caught at the
   drift rate (0.095 log units per 90 days) or after a surprising check.

## 5. Options

### A. No model change; let K learn the plant-side season

- Pro: nothing new to source; outdoors D143 already lets spring answers move K at once.
- Con: K lags and then overshoots. A deciduous plant needs about ln 4.75 = 1.56 log units between bare and full
  leaf (*computed*), and back again in autumn; every step costs a wrong check (a dry pot or a "still wet" answer). A
  plant added in winter and one added in summer carry different K until both are surprised, which fails the edge "a
  plant added in summer and one added in winter must both end up right". Indoors there is no fast rule at all.

### B. Indoor light follows the sun's path (weather side) — built

Proposed here first as Ra(day) / Ra(read day), refined by [seasonal-light.md](seasonal-light.md) into the
direction-aware G-NS curve and built as D141 (`docs/DECISIONS.md:1209-1218`). It met the edges this research set:
a December-set and a June-set plant at the same spot agree on any day (`SeasonalLightTest.kt:144-155`), and Sydney's
curve reverses (`SeasonalLightTest.kt:101-105`). Nothing further is proposed for indoor light here; a cloud term
(the provider's measured radiation for indoor places) stays open, with the cost that indoor places would need
weather.

### C. Leaf-habit coefficient outdoors (plant side)

For care data `dormancy = deciduous`, multiply the canopy coefficient by a stage curve shaped on FAO-56 Table 12
(bare 0.20 / 0.95 of full, start 0.45 / 0.95, linear ramp over the development stage). Leaf-out and leaf drop
trigger from the place's own temperatures (FAO-56 footnote 4: the last and first -4 °C nights, or a running mean),
never the month, so the southern hemisphere works unchanged.

- Pro: sourced shape and ratios; temperature triggers come from the weather the engine already has (the same
  `recent` window `isSpringDay` reads, `E/Engine.kt:158`); a plant added in either season starts in the right stage on
  its first day.
- Con: needs `dormancy` passed from care data into `CareProfile`; the ratios are FAO's orchard values, a PRIOR for
  potted ornamentals; ramp lengths for pots are unsourced (FAO gives orchard stages in days, Table 11); species with
  `dormancy` null stay evergreen. Winter ET0 is low, so the benefit is concentrated in spring and autumn.

### D. Canopy growth through width updates

Build the planned growth prompt (D115) so it updates `canopyWidthCm`; the engine already scales use by canopy area
(`E/WaterBalance.kt:168`), so a new width flows through. Optionally give a width change the variance bump a move or
repot already gets (`VARIANCE_BUMP_CHANGE`, `E/Engine.kt:139-143`), so K can settle around the new size.

- Pro: measured per plant, not a guessed growth rate; covers evergreen houseplants, whose only plant-side change is
  growth; needs no new model constant.
- Con: relies on the person answering; a width says nothing about leaf density; the prompt's "in season" timing needs
  its own trigger (the spring-day rule, `E/Engine.kt:158`, is one, and follows latitude).

### Recommendation

D first, then C. A stays the fallback for whatever D and C do not cover. A fixed growth rate per archetype was
considered and rejected: no source gives a general rate (3.3), and a wrong rate compounds every day.

- D addresses the owner's case directly ("no growth now, but come spring there's going to be growth"), for indoor and
  outdoor plants alike, with a measured width rather than a guessed rate. The prompt is already in the release plan.
- C follows once `dormancy` is filled for the deciduous species in care data; until then a deciduous potted plant
  keeps the evergreen coefficient and K, with D143's fast spring answers, absorbs it.
- No calendar-month rule anywhere: every trigger is solar geometry by signed latitude or the place's own
  temperatures.

## 6. How to test it in engine-sim

The truth must change first, or the sim grades the engine against its own blind spot (`Truth.kt:253-256`).

1. **Truth gains a plant-side season.** Outdoor: a drawn leaf habit; deciduous plants get a truth Kc curve with
   leaf-out and leaf drop on drawn temperature thresholds around FAO's -4 °C. Every plant, indoor and outdoor, gets a
   drawn canopy growth rate in its growing season, from near zero (mature) to the Fernandez range (young). Ranges wider
   than the engine's PRIORs on both sides, as D117 did. The person model answers the growth prompt with a drawn error
   and a drawn skip rate.
2. **Add-date pairs.** Run every archetype twice per site, added on 21 December and 21 June, with the same truth
   plant and the same person. Sites: Belgrade, Edinburgh, Seville and Sydney (already in the report, D141), so the
   hemisphere edge runs on real weather.
3. **Metrics, per month.** Median ratio of predicted to true days between waterings; stress days; "still wet" soil
   answers; days until the two add-date runs' K agree within 0.1 log units.
4. **Pass lines** (proposed, set before the run): monthly median interval ratio within 0.8-1.25 in every month at
   every site after the first 60 days; the two add-date runs agree within 0.1 log K by day 120; stress days per year
   not above today's report for any archetype. Run A (today's engine) and D side by side on the same seeds, then C
   against D.
5. **Unit tests in engine.** D: a wider canopy raises use by the area ratio on the same day. C: no stage change on
   any calendar date without the temperature trigger; a Sydney plant leafs out in the southern spring.

## 7. Open questions for the owner

- Order: D (the growth prompt) before C (deciduous leaf habit once care data has it)?
- Should indoor plants also get a fast spring rule like D143, or wait for D's width updates?
