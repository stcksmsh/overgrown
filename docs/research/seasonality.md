# Seasonal growth and dormancy in potted-plant water use

Question (owner): the plants were added in winter with no growth; in spring they grow and use more. How much does a
potted plant's water use change across the year beyond what the weather already explains, and how should the engine
model it? Research and proposal only; no code changed.

Code references are to `origin/main` at the time of writing. Figures marked *computed* are reproducible from the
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

### Outdoors

- Use is ET0 x canopy coefficient x canopy area x material x K
  (`engine/src/commonMain/kotlin/com/kostavukicevic/plants/engine/WaterBalance.kt:74-84`). ET0 is the provider's,
  else Hargreaves from temperature, latitude and day of year (`WaterBalance.kt:71-72`, `Solar.kt:73`). The weather
  season is fully in.
- The canopy coefficient is one constant all year, `OUTDOOR_CANOPY_COEFFICIENT = 0.75` (`Coefficients.kt:103`). No
  crop stage, no leaf-out, no leaf drop.
- Canopy area comes from `Plant.canopyWidthCm` (`WaterBalance.kt:129`, `Inputs.kt:92`), set when the plant is added
  and changed only if the person edits it. No growth over time.

### Indoors

- Use is reference use x canopy ratio x light term x temperature x humidity x material x K
  (`WaterBalance.kt:116-125`). The code comment reads "No season factor: day length and temperature already carry
  the season" (`WaterBalance.kt:118`), following `docs/BRIEF.md:141`.
- **Day length does vary by day of year:** the light term's daily light integral uses
  `Solar.dayLengthHours(place.latitudeDeg, day.date.dayOfYear)` (`WaterBalance.kt:132-135`, FAO-56 eq. 34 in
  `Solar.kt:45-47`). Latitude is signed, so this already follows the southern hemisphere.
- **Light intensity does not vary:** the lux is the place's stored reading or its class's typical value
  (`WaterBalance.kt:121`, `Inputs.kt:54-63`), the same every day. The place stores no date for the reading
  (`data/.../Planner.kt:104` passes only `plant.lux`).
- **Temperature does not carry the season indoors:** indoor plants run on synthetic days at
  `INDOOR_TEMP_REFERENCE_C` (`data/.../Planner.kt:210`), and the temperature term uses the place's fixed room
  temperature (`WaterBalance.kt:111-112`). So the brief's "temperature already carries the season" holds outdoors
  only. Dry air is a fixed per-place toggle (`Inputs.kt:59-60`).

### Learning and other pieces

- K drifts with process variance `PROCESS_VARIANCE_PER_DAY = 0.0001` (`Coefficients.kt:316`, applied daily at
  `Engine.kt:99`). Over 90 days that adds a standard deviation of sqrt(0.009) = 0.095 log units (*computed*); a
  doubling of use is ln 2 = 0.69. Faster movement comes only after a surprising check, +0.05 variance
  (`Learning.kt:113-114`, `Coefficients.kt:326`), so K catches a seasonal change only after a check has already
  come out wrong.
- Care data parses a `dormancy` field (none, winter rest, summer dormancy, deciduous; `docs/BRIEF.md:216`,
  `caredb/.../CareDb.kt:185`) but nothing passes it to `CareProfile` or the engine.
- `BASELINE_SEASON_WEIGHT` (`Coefficients.kt:344`, used at `Baseline.kt:48`) is indexed by calendar month with no
  latitude shift. It shapes only the naive baseline, not the engine, but it is wrong south of the equator.
- The simulator's truth has no plant-side season either: indoor truth uses a fixed `trueLux` with the day length,
  outdoor truth a fixed coefficient on ET0 (`engine-sim/.../Truth.kt:190-199`). The sim cannot see the gap today.
- The owner's release plan already includes growth tracking: "a 'has it grown?' prompt every 6-8 weeks in season
  ... and it updates the plant's width" (`docs/DECISIONS.md:1014`, D115).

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

### 3.2 Indoor weather-side swing (partly modelled)

- Indoor daylight follows outdoor sky light. The CIE defines the daylight factor as the "quotient of the
  illuminance at a point on a given plane due to the light received directly and indirectly" from the sky to the
  outdoor horizontal illuminance from the same sky ([CIE e-ILV 17-29-105](https://cie.co.at/node/7614)). A fixed
  ratio means indoor illuminance rises and falls with outdoor sky light through the year.
- What the engine varies: day length, June / December, FAO-56 eq. 34 *computed* as in `Solar.kt:46`: Belgrade
  15.4 / 8.6 h = 1.79x, light term 1.59x after the 0.8 exponent (`Coefficients.kt:131`); Edinburgh 17.3 / 6.7 h,
  light term 2.14x.
- What a window actually gets: extraterrestrial radiation Ra, FAO-56 eq. 21
  ([FAO-56 ch. 3](https://www.fao.org/4/x0490e/x0490e07.htm)), *computed* as in `Solar.kt:37`, 21 June / 21
  December: Belgrade 41.9 / 10.6 MJ = 3.97x, light term 3.01x; Edinburgh 41.5 / 4.1 = 10.1x, light term 6.35x;
  Sydney (-33.9) 16.2 / 44.3 = 0.37x, i.e. the swing reverses. Measured surface radiation (table above) swings more
  than Ra because winter is also cloudier.
- **Size of the miss:** at Belgrade the engine's indoor light term swings 1.59x between midwinter and midsummer; the
  light reaching a window swings about 3x by Ra and about 4x by measured radiation (5.6^0.8, *computed*). A
  plant added in December with a December lux reading is under-predicted by roughly 1.9-2.5x in June, all of it
  weather side. K must absorb that, at the drift rate above.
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

1. **Indoor light intensity through the year** (3.2): about a 2x miss at Belgrade between midwinter and midsummer,
   larger further north, reversed south. Weather side, deterministic from latitude and date, affects every indoor
   plant. This is the main reason the owner's winter-added plants will run dry in spring.
2. **Leaf habit outdoors** (3.3): a deciduous plant's coefficient changes about 4.75x between bare and full leaf at
   equal ET0; winter ET0 is low (3.1), so in absolute ml this matters mostly at leaf-out in spring and leaf drop in
   autumn, where ET0 is moderate.
3. **Canopy growth** (3.3, 3.4): up to about 3x in a season for young nursery plants, much less for established
   ones; species and age specific, no general rate found.
4. Learned K aliases all three: a K learned in winter absorbs the winter mismatch and carries it into spring, where
   it drifts back at 0.095 log units per 90 days unless a check comes out wrong (section 2).

## 5. Options

### A. No model change; let K learn the season

- Pro: nothing new to source; already in place.
- Con: K lags. A 2x change needs about 0.69 log units; drift gives 0.095 per 90 days, so the correction comes only
  through wrong checks, i.e. a plant that dries out or a "still wet" answer first. A plant added in winter and one
  added in summer end with different K for the same plant until both have been surprised. Fails the edge "a plant
  added in summer and one added in winter must both end up right".

### B. Indoor light follows the sun's path (weather side)

Scale the indoor daily light integral by Ra for the day over Ra for the day the light was read:
`DLI(day) = DLI(lux, dayLength(readDay)) x Ra(day) / Ra(readDay)`, Ra from FAO-56 eq. 21 (`Solar.kt:37`). Ra
already integrates day length, so this replaces the day-length factor; it does not stack on it.

- Pro: FACT form (FAO-56 eq. 21 and the CIE daylight factor), no new constant to source, deterministic from
  latitude and date, follows the southern hemisphere through signed latitude, no network or weather needed for
  synthetic indoor days. A plant read in winter and one read in summer at the same spot get the same use on any day.
- Con: needs the reading's date stored on the place (a schema and export change, which goes to the coordinator) and
  a rule for class-only places (no reading): anchor the class typical lux at the equinox, Ra(day) / Ra(equinox).
  Ra ignores cloudiness, so it under-states the swing (3.97x vs 5.6x measured at Belgrade); K takes the rest. A
  north-facing room or a spot lit mostly by lamps varies less than Ra says; K corrects, but a PRIOR damping
  exponent may be needed if the sim shows overshoot. Amends `docs/BRIEF.md:139` and `:141` (the light term is
  derived from lux and Ra instead of lux and day length), which is an owner decision.
- Variant B2: use the provider's measured shortwave radiation for indoor places instead of Ra. Captures clouds, but
  needs weather for indoor places and fills gaps from climatology. Not recommended first.

### C. Leaf-habit coefficient outdoors (plant side)

For care data `dormancy = deciduous`, multiply the canopy coefficient by a stage curve shaped on FAO-56 Table 12
(bare 0.20 / 0.95 of full, start 0.45 / 0.95, linear ramp over the development stage). Leaf-out and leaf drop
trigger from the place's own temperatures (FAO-56 footnote 4: the last and first -4 °C nights, or a running mean),
never the month, so the southern hemisphere works unchanged.

- Pro: sourced shape and ratios; temperature triggers come from the weather the engine already has; a plant added
  in either season starts in the right stage on its first day.
- Con: needs `dormancy` passed from care data into `CareProfile`; the ratios are FAO's orchard values, a PRIOR for
  potted ornamentals; ramp lengths for pots are unsourced (FAO gives orchard stages in days, Table 11); species with
  `dormancy` null stay evergreen. Winter ET0 is low, so the benefit is concentrated in spring and autumn.

### D. Canopy growth through width updates plus a spring variance bump

Use the planned growth prompt (D115) to update `canopyWidthCm`; the engine already scales by canopy area, so a new
width flows through. Add a variance bump to K when the place's growing season starts (same temperature trigger as
C) so K can move in spring without waiting for a wrong check.

- Pro: measured per plant, not a guessed growth rate; reuses the existing `VARIANCE_BUMP_CHANGE` mechanism
  (`Engine.kt:135-139`); covers evergreen houseplants, whose only plant-side change is growth.
- Con: relies on the person answering; the bump size is a PRIOR; a bump alone does not say which way K should move.

### Recommendation

B first, then D, then C.

- B removes the largest miss (section 4 item 1), applies to every indoor plant, and needs no unsourced constant. It
  needs the owner to accept the brief change and the coordinator to approve storing the reading date.
- D comes with the growth prompt already planned for 1.0; the spring variance bump is small and testable alone.
- C waits until `dormancy` is filled for the deciduous species in care data; until then a deciduous potted plant
  keeps the evergreen coefficient and K absorbs it.
- No calendar-month rule anywhere: every trigger is Ra by signed latitude or the place's own temperatures.

## 6. How to test it in engine-sim

The truth must change first, or the sim grades the engine against its own blind spot (`Truth.kt:190-199`).

1. **Truth gains a season.** Indoor: true DLI = trueLux at a drawn read day x Ra(day) / Ra(readDay), with a drawn
   damping exponent wider than the engine's (window orientation), and a share of days where measured radiation
   replaces Ra. Outdoor: a drawn leaf habit; deciduous plants get a truth Kc curve with leaf-out and leaf drop on
   drawn temperature thresholds around FAO's -4 °C; every plant gets a drawn canopy growth rate in its growing
   season, from near zero (mature) to the Fernandez range (young). Ranges wider than the engine's PRIORs on both
   sides, as D117 did.
2. **Add-date pairs.** Run every archetype twice per site, added on 21 December and 21 June, with the same truth
   plant and the same person. Sites: Belgrade, Edinburgh, Seville, plus one southern site fetched by
   `engine-sim/tools/fetch_weather.py` (for example Melbourne) so the hemisphere edge is tested on real weather.
3. **Metrics, per month.** Median ratio of predicted to true days between waterings; stress days; "still wet" soil
   answers; days until the two add-date runs' K agree within 0.1 log units.
4. **Pass lines** (proposed, set before the run): monthly median interval ratio within 0.8-1.25 in every month at
   every site after the first 60 days; the two add-date runs agree within 0.1 log K by day 120; stress days per year
   not above today's report for any archetype. Run options A and B side by side on the same seeds so the report
   shows the change, then D and C each against the previous best.
5. **Unit tests in engine.** B: a December-read and a June-read place give the same use on the same day; Sydney's June/December
   ratio is below 1 where Belgrade's is above 1. C: no stage change on any calendar date without the
   temperature trigger.

## 7. Open questions for the owner

- Accept amending `docs/BRIEF.md:139` and `:141` so indoor light follows Ra by date (option B)?
- Order: B, then D with the growth prompt, then C when deciduous care data is filled?
