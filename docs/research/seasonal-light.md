# How much a spot's light swings over the year, by window direction

Research and proposal only; no code changed. Refines option B of [seasonality.md](seasonality.md) (#200).

Every figure is either **FACT** (quoted, with a link) or **computed** by
[`seasonal-light/compute.py`](seasonal-light/compute.py) from the PVGIS responses saved as
`seasonal-light/pvgis_<site>_<plane>.json`. The script runs offline and exits 1 if any table below differs from
what it computes (`python3 docs/research/seasonal-light/compute.py`); every table between `compute.py` markers is
its output. [`seasonal-light/fetch.py`](seasonal-light/fetch.py) re-downloads the data; it sends only the three
sites' coordinates.

## 1. Question

The owner: "It should be able to understand how much light a plant really is getting; seasonality does exist but
depending on spot/orientation it's different."

1. How much does the light on a north, east, south and west window, and on open ground, change between June and
   December at a high, a middle and a low European latitude?
2. How far are today's engine (day length only) and option B of #200 (Ra) from that, per direction?
3. Can the engine learn a spot's seasonal amplitude from soil answers, or must the person tell it?
4. What should the engine do, with which constants, and how does the simulator test it?

## 2. Sources

- **PVGIS 5.3, DRcalc** (EU Joint Research Centre), SARAH3 satellite radiation 2005-2023, horizon from terrain
  (`"use_horizon":true,"horizon_db":"DEM-calculated"` in every saved response). For every month it gives the mean
  irradiance of each hour on a fixed plane, split into global G(i), beam Gb(i) and diffuse Gd(i). From the
  [API page](https://joint-research-centre.ec.europa.eu/photovoltaic-geographical-information-system-pvgis/getting-started-pvgis/api-non-interactive-service_en):
  DRcalc "it is also possible here to get values for all 12 months with a single call"; `global`: "Output the
  global, direct and diffuse in-plane irradiances"; `angle`: "Inclination angle from horizontal plane of the
  (fixed) PV system"; `aspect`: "Orientation (azimuth) angle of the (fixed) PV system, 0=south, 90=west,
  -90=east". FACT.
  - The brief named MRcalc. It takes no aspect: the API page's MRcalc table lists only `angle`, "Inclination angle
    for the selected inclination irradiation option", and a test call with `aspect=180`, `90`, `-179` returned the
    same south-facing numbers each time (azimuth 0 in the response). DRcalc honours `aspect`; `fetch.py` checks
    that the azimuth PVGIS echoes is the one asked and stops otherwise.
  - Sites: Belgrade 44.8 N 20.5 E, Edinburgh 55.95 N 3.19 W, Seville 37.4 N 5.98 W. Planes: vertical (`angle=90`)
    facing N (`aspect=180`), E (`-90`), S (`0`), W (`90`), and horizontal (`angle=0`).
- **FAO-56** eq. 21 (Ra), 24 (declination), 34 (day length)
  ([FAO-56 ch. 3](https://www.fao.org/4/x0490e/x0490e07.htm)), as implemented in engine `Solar.kt:26-47`. FACT form.
- **Beam on a tilted plane** (Sandia PV Performance Modeling Collaborative): "The plane of array (POA) beam
  component of irradiance is calculated by adjusting the direct normal irradiance", `E_b = DNI x cos(AOI)`
  ([POA beam](https://pvpmc.sandia.gov/modeling-guide/1-weather-design-inputs/plane-of-array-poa-irradiance/calculating-poa-irradiance/poa-beam/));
  cos(AOI) = cos(θZ) cos(θT) + sin(θZ) sin(θT) cos(θA − θA,array)
  ([angle of incidence](https://pvpmc.sandia.gov/modeling-guide/1-weather-design-inputs/plane-of-array-poa-irradiance/calculating-poa-irradiance/angle-of-incidence/)).
  FACT form.
- **Isotropic sky** (Sandia): "The isotropic sky diffuse model assumes that the diffuse radiation from the sky dome
  is uniform across the sky", `E_d,iso = DHI x (1 + cos θT) / 2`
  ([isotropic sky](https://pvpmc.sandia.gov/modeling-guide/1-weather-design-inputs/plane-of-array-poa-irradiance/calculating-poa-irradiance/poa-sky-diffuse/isotropic-sky-diffuse-model/)).
  For a vertical window θT = 90°, so the sky share is 0.5. FACT for the model's form only: option G uses Ra as a
  stand-in for sky light, so this 0.5 merges into the fitted weight w (section 3) and is not a constant of its own.
- **CIE daylight factor**: the "quotient of the illuminance at a point on a given plane due to the light received
  directly and indirectly" from the sky to the outdoor horizontal illuminance from the same sky
  ([CIE e-ILV 17-29-105](https://cie.co.at/node/7614)), as quoted in #200. A spot lit by sky light alone keeps a
  fixed share of outdoor sky light through the year. FACT.
- **Window direction for houseplants** (New York Botanical Garden library guide,
  [Houseplant Basics](https://libguides.nybg.org/houseplantbasics)): "South-facing windows provide the most light:
  direct sunlight within 2 to 3 feet of the window"; "East and west-facing windows provide some direct light up to
  3 feet and indirect light up to 5 feet away"; "North-facing windows provide semi-shade up to 5 feet away"; "Light
  intensity changes with the season. Plants that fare well in a southern exposure during the winter may have to be
  moved to an east- or north-facing window in summer when the light is more intense." No numbers. FACT,
  qualitative.

## 3. Method

All computed, in `compute.py`:

- **Monthly light on each plane**: the sum of PVGIS's 24 hourly mean irradiances (W/m²) for the month, which is the
  mean daily irradiation in Wh/m², shown in kWh/m² per day. Jun/Dec is June's over December's.
- **Today's engine**: the light term is (DLI / reference)^0.8 with DLI from a fixed lux and the day length
  (`WaterBalance.kt:106-107`, exponent `INDOOR_LIGHT_EXPONENT = 0.8`, `Coefficients.kt:141`). Its June/December
  swing is (day length Jun / Dec)^0.8.
- **Option B** (#200): DLI scales by Ra(day) / Ra(readDay), so the term swings (Ra Jun / Dec)^0.8.
- **Option G** (new here): Ra plus a weighted share of the sun's path across the window:

  `S_o(day) = Ra(day) + w x Rv_o(day)`

  Rv_o is the extraterrestrial beam on a vertical plane facing o: the solar constant x dr (FAO-56 eq. 21's terms)
  x the sum over the day of cos(AOI) while the sun is up and in front of the plane (Sandia's AOI with θT = 90°),
  integrated by minute. Ra stands in for the sky and ground light the window sees (the isotropic-sky form, with its
  0.5 folded into w). w = 0 is option B. Like B, G uses no weather and no network, only latitude, date and
  direction. Only the shape of S matters (the reading fixes the level), so w is the one free number.
- **Variants of G**, to see whether one w for all directions is the right split:
  - **G**: one w for all four directions.
  - **G-dir**: a w fitted per direction (four numbers).
  - **G-NS**: one w for north and south windows; east and west windows use Ra alone (w = 0, i.e. option B).
- **True term**: (PVGIS plane Jun/Dec)^0.8, i.e. the plant at the window sees a fixed share of the light on the
  glass (CIE daylight factor). **Miss** = true term / model term; 1.00 is right, above 1 the model swings too
  little, below 1 too much.
- **Carry error**: a reading taken in one month is carried to every other month by the model's curve. For each
  site and direction, the worst pair of months gives the largest error factor, in light-term units
  (exp(max − min of ln(truth / model)))^0.8. This is the number that matters for a reading taken on any day.
- **w**: the value in 0.00-3.00 (step 0.01) minimising the summed squared log carry error over the chosen
  site-window pairs. The fit is in-sample (section 4.3 says how much that flatters it, with a leave-one-site-out
  check).

## 4. Results

### 4.1 Monthly irradiation on each plane, PVGIS (kWh/m² per day)

Computed from the saved PVGIS responses (sources: the DRcalc calls in `fetch.py`).

<!-- compute.py:irradiation -->
| site | plane | Jan | Feb | Mar | Apr | May | Jun | Jul | Aug | Sep | Oct | Nov | Dec | Jun/Dec |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| Belgrade | N | 0.35 | 0.51 | 0.72 | 1.02 | 1.35 | 1.61 | 1.51 | 1.09 | 0.79 | 0.55 | 0.39 | 0.30 | 5.35 |
| Belgrade | E | 0.86 | 1.32 | 2.05 | 2.70 | 3.07 | 3.33 | 3.54 | 3.16 | 2.53 | 1.76 | 1.08 | 0.75 | 4.46 |
| Belgrade | S | 2.16 | 2.77 | 3.34 | 3.31 | 2.95 | 2.81 | 3.12 | 3.59 | 3.72 | 3.68 | 2.84 | 2.02 | 1.39 |
| Belgrade | W | 0.85 | 1.33 | 2.05 | 2.64 | 3.04 | 3.30 | 3.58 | 3.30 | 2.51 | 1.83 | 1.13 | 0.76 | 4.33 |
| Belgrade | H | 1.30 | 2.08 | 3.41 | 4.73 | 5.63 | 6.28 | 6.64 | 5.78 | 4.22 | 2.85 | 1.69 | 1.11 | 5.67 |
| Edinburgh | N | 0.15 | 0.31 | 0.59 | 0.97 | 1.38 | 1.61 | 1.52 | 1.15 | 0.73 | 0.40 | 0.20 | 0.11 | 14.19 |
| Edinburgh | E | 0.41 | 0.87 | 1.54 | 2.35 | 2.63 | 2.64 | 2.74 | 2.36 | 1.78 | 1.01 | 0.55 | 0.29 | 9.08 |
| Edinburgh | S | 1.30 | 2.05 | 2.60 | 3.06 | 2.91 | 2.66 | 2.74 | 2.76 | 2.70 | 2.09 | 1.74 | 1.10 | 2.42 |
| Edinburgh | W | 0.36 | 0.79 | 1.46 | 2.32 | 2.80 | 2.75 | 2.63 | 2.31 | 1.76 | 0.98 | 0.55 | 0.26 | 10.42 |
| Edinburgh | H | 0.51 | 1.14 | 2.20 | 3.67 | 4.54 | 4.66 | 4.56 | 3.77 | 2.67 | 1.43 | 0.73 | 0.38 | 12.33 |
| Seville | N | 0.40 | 0.57 | 0.78 | 1.04 | 1.45 | 1.74 | 1.57 | 1.03 | 0.77 | 0.63 | 0.47 | 0.38 | 4.55 |
| Seville | E | 1.85 | 2.23 | 2.74 | 3.27 | 3.78 | 3.98 | 4.07 | 3.82 | 3.07 | 2.40 | 1.77 | 1.65 | 2.41 |
| Seville | S | 4.79 | 4.65 | 4.13 | 3.45 | 2.85 | 2.48 | 2.71 | 3.49 | 4.26 | 4.58 | 4.51 | 4.61 | 0.54 |
| Seville | W | 1.79 | 2.24 | 2.72 | 3.28 | 3.69 | 4.09 | 4.31 | 3.90 | 3.26 | 2.48 | 1.82 | 1.60 | 2.56 |
| Seville | H | 2.74 | 3.63 | 4.72 | 5.93 | 7.12 | 7.84 | 8.06 | 7.18 | 5.62 | 4.08 | 2.93 | 2.46 | 3.19 |
<!-- /compute.py:irradiation -->

- North, east, west and open ground swing about as much as Ra (0.88-1.52 times its log swing, section 5); the
  north window's swing is close to open ground's.
- South windows swing far less: 1.39x at Belgrade, 2.42x at Edinburgh, and at Seville the south window gets more
  light in December than in June (0.54x). This is the owner's "depending on spot/orientation it's different", and
  the NYBG advice to move south-window plants back in summer reflects the plant's view of it (the summer sun is
  stronger per hour but strikes the glass at a steep angle).

Model curves by month (computed): day length (h), Ra and the vertical-plane beam Rv_o (MJ/m² per day):

<!-- compute.py:curves -->
| site | curve | Jan | Feb | Mar | Apr | May | Jun | Jul | Aug | Sep | Oct | Nov | Dec | Jun/Dec |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| Belgrade | day length, h | 9.0 | 10.2 | 11.7 | 13.3 | 14.6 | 15.3 | 15.0 | 13.8 | 12.3 | 10.7 | 9.3 | 8.7 | 1.77 |
| Belgrade | Ra | 12.3 | 17.6 | 25.2 | 33.3 | 39.2 | 41.7 | 40.4 | 35.3 | 27.8 | 19.7 | 13.4 | 10.8 | 3.87 |
| Belgrade | Rv N | 0.0 | 0.0 | 0.0 | 1.6 | 5.9 | 8.9 | 7.3 | 2.9 | 0.2 | 0.0 | 0.0 | 0.0 | - |
| Belgrade | Rv E | 11.3 | 14.3 | 18.2 | 21.4 | 23.3 | 23.8 | 23.5 | 22.0 | 19.2 | 15.4 | 11.9 | 10.3 | 2.32 |
| Belgrade | Rv S | 35.2 | 33.9 | 28.2 | 19.4 | 12.7 | 9.9 | 11.2 | 16.6 | 24.9 | 32.2 | 34.8 | 35.0 | 0.28 |
| Belgrade | Rv W | 11.3 | 14.3 | 18.2 | 21.4 | 23.3 | 23.8 | 23.5 | 22.0 | 19.2 | 15.4 | 11.9 | 10.3 | 2.32 |
| Edinburgh | day length, h | 7.4 | 9.3 | 11.5 | 13.9 | 16.1 | 17.2 | 16.6 | 14.7 | 12.4 | 10.0 | 7.9 | 6.8 | 2.54 |
| Edinburgh | Ra | 5.7 | 10.8 | 19.3 | 29.3 | 37.5 | 41.2 | 39.2 | 32.2 | 22.5 | 13.1 | 6.7 | 4.3 | 9.56 |
| Edinburgh | Rv N | 0.0 | 0.0 | 0.0 | 2.3 | 8.4 | 12.8 | 10.5 | 4.1 | 0.3 | 0.0 | 0.0 | 0.0 | - |
| Edinburgh | Rv E | 7.9 | 12.2 | 17.8 | 22.9 | 26.1 | 27.3 | 26.6 | 24.0 | 19.5 | 13.8 | 8.8 | 6.6 | 4.15 |
| Edinburgh | Rv S | 32.2 | 34.8 | 32.3 | 25.2 | 19.1 | 16.4 | 17.6 | 22.6 | 29.7 | 34.4 | 33.0 | 30.5 | 0.54 |
| Edinburgh | Rv W | 7.9 | 12.2 | 17.8 | 22.9 | 26.1 | 27.3 | 26.6 | 24.0 | 19.5 | 13.8 | 8.8 | 6.6 | 4.15 |
| Seville | day length, h | 9.7 | 10.6 | 11.8 | 13.0 | 14.0 | 14.5 | 14.3 | 13.4 | 12.2 | 11.0 | 9.9 | 9.5 | 1.54 |
| Seville | Ra | 16.9 | 21.8 | 28.6 | 35.3 | 39.9 | 41.6 | 40.6 | 36.8 | 30.7 | 23.7 | 17.9 | 15.3 | 2.71 |
| Seville | Rv N | 0.0 | 0.0 | 0.0 | 1.5 | 5.4 | 8.1 | 6.7 | 2.7 | 0.2 | 0.0 | 0.0 | 0.0 | - |
| Seville | Rv E | 12.9 | 15.3 | 18.3 | 20.7 | 21.9 | 22.2 | 22.0 | 21.0 | 19.1 | 16.1 | 13.3 | 12.0 | 1.85 |
| Seville | Rv S | 35.0 | 32.0 | 24.7 | 15.2 | 8.5 | 5.8 | 7.0 | 12.3 | 21.1 | 29.8 | 34.2 | 35.4 | 0.16 |
| Seville | Rv W | 12.9 | 15.3 | 18.3 | 20.7 | 21.9 | 22.2 | 22.0 | 21.0 | 19.1 | 16.1 | 13.3 | 12.0 | 1.85 |
<!-- /compute.py:curves -->

### 4.2 Swing against today's engine, option B and option G

June over December, monthly means, light-term units.

<!-- compute.py:ratios -->
| site | plane | PVGIS Jun/Dec | diffuse only | true term | today term | B term | G term | G-dir term | miss today | miss B | miss G | miss G-dir | miss G-NS |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| Belgrade | N | 5.35 | 4.44 | 3.83 | 1.58 | 2.95 | 3.30 | 3.76 | 2.42 | 1.30 | 1.16 | 1.02 | 1.10 |
| Belgrade | E | 4.46 | 3.88 | 3.31 | 1.58 | 2.95 | 2.57 | 2.92 | 2.09 | 1.12 | 1.29 | 1.13 | 1.12 |
| Belgrade | S | 1.39 | 2.11 | 1.30 | 1.58 | 2.95 | 1.29 | 1.09 | 0.82 | 0.44 | 1.00 | 1.19 | 1.22 |
| Belgrade | W | 4.33 | 3.96 | 3.23 | 1.58 | 2.95 | 2.57 | 2.95 | 2.04 | 1.09 | 1.26 | 1.09 | 1.09 |
| Belgrade | H | 5.67 | 3.88 | 4.00 | 1.58 | 2.95 | 2.95 | 2.95 | 2.54 | 1.36 | 1.36 | 1.36 | 1.36 |
| Edinburgh | N | 14.19 | 12.39 | 8.35 | 2.11 | 6.09 | 7.13 | 8.49 | 3.97 | 1.37 | 1.17 | 0.98 | 1.09 |
| Edinburgh | E | 9.08 | 10.49 | 5.84 | 2.11 | 6.09 | 4.61 | 5.93 | 2.77 | 0.96 | 1.27 | 0.99 | 0.96 |
| Edinburgh | S | 2.42 | 4.82 | 2.03 | 2.11 | 6.09 | 1.78 | 1.48 | 0.96 | 0.33 | 1.14 | 1.37 | 1.41 |
| Edinburgh | W | 10.42 | 10.57 | 6.52 | 2.11 | 6.09 | 4.61 | 6.09 | 3.10 | 1.07 | 1.41 | 1.07 | 1.07 |
| Edinburgh | H | 12.33 | 11.14 | 7.46 | 2.11 | 6.09 | 6.09 | 6.09 | 3.54 | 1.23 | 1.23 | 1.23 | 1.23 |
| Seville | N | 4.55 | 3.15 | 3.36 | 1.41 | 2.22 | 2.46 | 2.78 | 2.38 | 1.51 | 1.37 | 1.21 | 1.30 |
| Seville | E | 2.41 | 2.46 | 2.02 | 1.41 | 2.22 | 2.02 | 2.21 | 1.44 | 0.91 | 1.00 | 0.92 | 0.91 |
| Seville | S | 0.54 | 1.01 | 0.61 | 1.41 | 2.22 | 1.11 | 0.94 | 0.43 | 0.27 | 0.55 | 0.65 | 0.67 |
| Seville | W | 2.56 | 2.54 | 2.12 | 1.41 | 2.22 | 2.02 | 2.22 | 1.50 | 0.95 | 1.05 | 0.95 | 0.95 |
| Seville | H | 3.19 | 2.61 | 2.53 | 1.41 | 2.22 | 2.22 | 2.22 | 1.79 | 1.14 | 1.14 | 1.14 | 1.14 |
<!-- /compute.py:ratios -->

On the solstice days, as #200 quoted them (computed):

<!-- compute.py:solstice -->
| site | day length 21 Jun / 21 Dec | today term | Ra 21 Jun / 21 Dec | B term |
|---|---|---|---|---|
| Belgrade | 1.79 | 1.59 | 3.97 | 3.01 |
| Edinburgh | 2.59 | 2.14 | 10.09 | 6.35 |
| Seville | 1.55 | 1.42 | 2.76 | 2.25 |
<!-- /compute.py:solstice -->

- **Today** (1.59x at Belgrade on the solstices, 1.58x by month): north, east and west windows swing 2.0-2.4x more
  than the engine thinks at Belgrade, 2.8-4.0x at Edinburgh, 1.4-2.4x at Seville. A south window at Belgrade or
  Edinburgh happens to be close (0.82, 0.96); at Seville the engine has its sign wrong (0.43).
- **Option B**: north, east, west within 0.91-1.51 everywhere. South windows get a swing 2.3-3.7x too large
  (miss 0.44, 0.33, 0.27): a south window read in December would be predicted to use about 2.3x (Belgrade) to 3.0x
  (Edinburgh) too much in June. For a south window B is worse than today.
- **Option G (one w)** fixes south windows (miss 1.00, 1.14, 0.55) and helps north ones (1.16, 1.17, 1.37 against
  B's 1.30, 1.37, 1.51), but **it is worse than B for east and west windows at Belgrade and Edinburgh**: Belgrade E
  1.29 against 1.12, W 1.26 against 1.09; Edinburgh E 1.27 against 0.96, W 1.41 against 1.07. At Seville the two
  are about equal (E 1.00 against 0.91, W 1.05 against 0.95). The beam term flattens an east or west window's
  year, and the measured year is not flatter than Ra's, because winters are also cloudier.
- **G-NS** keeps B's numbers for east and west, and for north and south is about as good as G: north 1.10, 1.09,
  1.30; south 1.22, 1.41, 0.67.
- **Low-latitude south windows** stay the weak spot of every option. At Seville the true June light on a south
  window is 0.61 of December's in light-term units; G-NS gives 0.91, G 1.11, B 2.22. Read in December, G-NS
  predicts June use about 1.5x too high (0.91 / 0.61; G 1.8x, B 3.6x), so the person reports "still wet" and K
  comes down; read in June, it predicts December use about 1.5x too low, so the plant runs dry in winter until a
  "dry" answer raises K. Where the sun stands high in summer (Seville's noon sun is 76° on 21 June, 4.5), a south
  window's summer light is set more by the steep angle than any of these curves capture.
- **Diffuse only** (a spot that never gets the sun's beam): the directions converge, 2.11-4.44x at Belgrade against
  1.39-5.35x for the full light. See 4.5.

### 4.3 Carry error for a reading taken in any month

<!-- compute.py:carry -->
| site | true plane | today | B | G | G-dir | G-NS | G Not sure | G-NS Not sure |
|---|---|---|---|---|---|---|---|---|
| Belgrade | N | 2.42 | 1.30 | 1.16 | 1.05 | 1.10 | 1.78 | 1.96 |
| Belgrade | E | 2.24 | 1.24 | 1.38 | 1.25 | 1.24 | 1.65 | 1.82 |
| Belgrade | S | 1.66 | 2.51 | 1.40 | 1.47 | 1.48 | 1.94 | 1.86 |
| Belgrade | W | 2.23 | 1.27 | 1.42 | 1.27 | 1.27 | 1.68 | 1.85 |
| Belgrade | H | 2.70 | 1.46 | 1.46 | 1.46 | 1.46 | - | - |
| Edinburgh | N | 3.97 | 1.37 | 1.19 | 1.18 | 1.16 | 2.43 | 2.80 |
| Edinburgh | E | 2.99 | 1.21 | 1.45 | 1.19 | 1.21 | 1.94 | 2.25 |
| Edinburgh | S | 1.35 | 3.03 | 1.40 | 1.60 | 1.63 | 1.98 | 1.78 |
| Edinburgh | W | 3.32 | 1.25 | 1.55 | 1.25 | 1.25 | 2.08 | 2.41 |
| Edinburgh | H | 3.67 | 1.33 | 1.33 | 1.33 | 1.33 | - | - |
| Seville | N | 2.38 | 1.59 | 1.43 | 1.27 | 1.36 | 1.97 | 2.11 |
| Seville | E | 1.48 | 1.14 | 1.11 | 1.14 | 1.14 | 1.24 | 1.33 |
| Seville | S | 2.33 | 3.64 | 1.83 | 1.56 | 1.52 | 2.87 | 2.65 |
| Seville | W | 1.59 | 1.12 | 1.14 | 1.12 | 1.12 | 1.29 | 1.40 |
| Seville | H | 1.86 | 1.19 | 1.19 | 1.19 | 1.19 | - | - |
<!-- /compute.py:carry -->

With the direction known, over all 12 site-windows:

<!-- compute.py:own -->
| model, direction known | worst carry, 12 site-windows | rms carry |
|---|---|---|
| today | 3.97 | 2.35 |
| B | 3.64 | 1.83 |
| G | 1.83 | 1.40 |
| G-dir | 1.60 | 1.31 |
| G-NS | 1.63 | 1.32 |
<!-- /compute.py:own -->

Fitted w:

<!-- compute.py:fit -->
| fitted on | w |
|---|---|
| all 12 site-windows | 0.70 |
| Belgrade only | 0.69 |
| Edinburgh only | 0.53 |
| Seville only | 2.44 |
| N windows only (G-dir) | 1.66 |
| E windows only (G-dir) | 0.04 |
| S windows only (G-dir) | 1.02 |
| W windows only (G-dir) | 0.00 |
| all but Belgrade | 0.89 |
| all but Edinburgh | 1.19 |
| all but Seville | 0.54 |
| N and S windows, all sites (G-NS) | 1.08 |
| N and S windows, all but Belgrade | 1.55 |
| N and S windows, all but Edinburgh | 1.55 |
| N and S windows, all but Seville | 0.69 |
<!-- /compute.py:fit -->

- The honest trade for G: it removes B's large south-window error (B's worst 3.64 to G's 1.83) and trims north,
  but costs east and west windows at two of three sites (carry Edinburgh E 1.45 against 1.21, W 1.55 against 1.25;
  Belgrade E 1.38 against 1.24, W 1.42 against 1.27). The gain is almost all south windows, paid for with one
  question and one PRIOR.
- The per-direction fit says why: w for east and west comes out 0.04 and 0.00, i.e. B, while north wants 1.66 and
  south 1.02. G-dir (four fitted numbers) reaches worst 1.60. **G-NS** reaches worst 1.63 with one fitted number,
  equals B for east and west, and beats B for every north and south site-window. It is the variant recommended in
  section 6. It adds no unsourced constant beyond G's: one fitted PRIOR either way.
- **The fit is in-sample**: 12 points (6 for G-NS) at 3 sites, the same points then scored. Per-site fits of G's w
  run 0.53-2.44; Seville, the sunniest, is the outlier. Because PVGIS measures the light on the glass under real
  skies while Rv and Ra are the sun's light above the atmosphere, w also absorbs each site's cloud pattern; it is a
  calibration, not a physical beam share.
- **Leave-one-site-out**: each site scored with w fitted on the other two:

<!-- compute.py:holdout -->
| held-out site | window | B | G w, other two | G in-sample | G held out | G-NS w, other two | G-NS in-sample | G-NS held out |
|---|---|---|---|---|---|---|---|---|
| Belgrade | N | 1.30 | 0.89 | 1.16 | 1.13 | 1.55 | 1.10 | 1.05 |
| Belgrade | E | 1.24 | 0.89 | 1.38 | 1.41 | 1.55 | 1.24 | 1.24 |
| Belgrade | S | 2.51 | 0.89 | 1.40 | 1.44 | 1.55 | 1.48 | 1.67 |
| Belgrade | W | 1.27 | 0.89 | 1.42 | 1.44 | 1.55 | 1.27 | 1.27 |
| Edinburgh | N | 1.37 | 1.19 | 1.19 | 1.16 | 1.55 | 1.16 | 1.16 |
| Edinburgh | E | 1.21 | 1.19 | 1.45 | 1.55 | 1.55 | 1.21 | 1.21 |
| Edinburgh | S | 3.03 | 1.19 | 1.40 | 1.68 | 1.55 | 1.63 | 1.81 |
| Edinburgh | W | 1.25 | 1.19 | 1.55 | 1.66 | 1.55 | 1.25 | 1.25 |
| Seville | N | 1.59 | 0.54 | 1.43 | 1.46 | 0.69 | 1.36 | 1.43 |
| Seville | E | 1.14 | 0.54 | 1.11 | 1.10 | 0.69 | 1.14 | 1.14 |
| Seville | S | 3.64 | 0.54 | 1.83 | 2.02 | 0.69 | 1.52 | 1.84 |
| Seville | W | 1.12 | 0.54 | 1.14 | 1.13 | 0.69 | 1.12 | 1.12 |
<!-- /compute.py:holdout -->

  Held out, G-NS's worst is 1.84 (Seville S) and G's 2.02 (Seville S); G-NS stays at or below B on every
  site-window (equal for east and west by construction). Held-out w for G-NS spans 0.69-1.55, which is the PRIOR
  range given in section 6.

### 4.4 "Not sure"

If the person does not know the direction, the engine must pick one curve for all four. Worst and root-mean-square
carry error over the 12 site-direction pairs:

<!-- compute.py:not-sure -->
| Not sure uses | worst carry, 12 site-directions | rms carry |
|---|---|---|
| today (day length) | 3.97 | 2.35 |
| B (Ra) | 3.64 | 1.83 |
| G average of N, E, S, W | 2.87 | 1.93 |
| G-dir average of N, E, S, W | 2.75 | 2.01 |
| G-NS average of N, E, S, W | 2.80 | 2.04 |
<!-- /compute.py:not-sure -->

Every average of four direction curves has a smaller worst case than B (2.75-2.87 against 3.64); B has the smaller
typical error (1.83 against 1.93-2.04) because three of the four directions follow Ra. B's worst case is a south
window read in winter and over-watered in summer. Recommended: the average of the four G-NS curves (worst 2.80),
to stay with one model.

### 4.5 Edges from the brief

- **North windows**: the diffuse-only swing of a north window is 4.44, 12.39 and 3.15x (4.2). Its full
  swing (5.35, 14.19, 4.55x) is larger than Ra's (3.87, 9.56, 2.71x by month): summer mornings and
  evenings put the sun's beam on north glass (Rv N is zero from October to March at all three sites and up to 8.1-12.8
  MJ/m² in June, 4.1). G-NS comes closer (miss 1.09-1.30); B under-states it (miss 1.30-1.51).
- **South windows at high latitude**: the noon sun's beam reaches this far into the room per metre of window head
  height above the plant (1 / tan of noon elevation, computed):

<!-- compute.py:geometry -->
| site | noon sun 21 Dec, deg | beam depth per m, Dec | noon sun 21 Jun, deg | beam depth per m, Jun |
|---|---|---|---|---|
| Belgrade | 21.8 | 2.50 | 68.6 | 0.39 |
| Edinburgh | 10.6 | 5.33 | 57.5 | 0.64 |
| Seville | 29.2 | 1.79 | 76.0 | 0.25 |
<!-- /compute.py:geometry -->

  At Edinburgh in December the beam lies 5.3 m deep per metre of window height; in June 0.64 m. That is why the
  south window's swing (2.42x) is a quarter of Ra's (9.56x). G-NS models the angle on the glass; it does not model
  where in the room the beam lands, which K absorbs per spot.
- **A reading taken in one season**: with any curve S, `DLI(day) = DLI(lux, dayLength(readDay)) x S(day) /
  S(readDay)`. The engine must then know the day the light was set. A plant's light is set on add and on bring-in
  (D136); `Place.Indoor` stores no date today (`Inputs.kt:54-63`). A light class (no reading) is also the person's
  judgement on the day they chose it, so the same date anchors it.
- **Spots away from the window**: the beam reaches only the first metre or so in summer (table above) and the
  "diffuse only" swings are closer together across directions (Belgrade 2.11-4.44x) than the full light
  (1.39-5.35x). Deep in a room the curve tends to the sky curve, i.e. w -> 0, where G becomes B. Direction still
  matters there (diffuse swing S 2.11 against N 4.44 at Belgrade) but less than at the glass. No source gives a
  rule for how w falls with distance; that stays with K (see open questions).
- **Polar night**: Ra and every Rv are zero on days the sun does not rise, so S(lightSetDay) can be zero. Lowest
  daily Ra in the year by latitude (computed):

<!-- compute.py:polar -->
| latitude | lowest daily Ra in the year, MJ/m² |
|---|---|
| 60.0 | 2.12 |
| 65.0 | 0.27 |
| 66.0 | 0.06 |
| 66.5 | 0.00 |
| 67.0 | 0.00 |
<!-- /compute.py:polar -->

  Up to 66.0° Ra stays above zero every day; FAO-56's declination amplitude 0.409 rad (23.4°) puts the polar circle
  at 66.6°. The engine should evaluate S at the latitude clamped to ±66.0°, so the ratio is always defined. This is
  a numerical guard, not a model constant; north of it the seasonal curve is the one for 66°.
- **Southern hemisphere**: G and B take signed latitude, so the sunny direction flips with no special case. PVGIS
  SARAH3 does not cover Australia, so this is not tested against data here; the curves alone (w = W_ALL of G,
  computed) show the flip, with Sydney's north window swinging least and its south window most:

<!-- compute.py:southern -->
| site | latitude | Ra Jun/Dec | G N Jun/Dec | G E Jun/Dec | G S Jun/Dec | G W Jun/Dec |
|---|---|---|---|---|---|---|
| Sydney | -33.9 | 0.37 | 0.84 | 0.41 | 0.33 | 0.41 |
| Belgrade mirrored | -44.8 | 0.23 | 0.64 | 0.27 | 0.20 | 0.27 |
<!-- /compute.py:southern -->

## 5. What the engine can learn

The light swing in units of Ra's, b = ln(plane Jun/Dec) / ln(Ra Jun/Dec), computed:

<!-- compute.py:amplitude -->
| site | N | E | S | W | H |
|---|---|---|---|---|---|
| Belgrade | 1.24 | 1.11 | 0.24 | 1.08 | 1.28 |
| Edinburgh | 1.18 | 0.98 | 0.39 | 1.04 | 1.11 |
| Seville | 1.52 | 0.88 | -0.62 | 0.94 | 1.16 |
<!-- /compute.py:amplitude -->

N, E, W and open ground sit near b = 1 (0.88-1.52); south windows at 0.24, 0.39 and -0.62. Telling a south window
from the rest means resolving a difference in b of about 0.6-2.1.

Could per-plant answers find b, alongside log K, within one year? Computed example: a linear Kalman filter on
(log K, b) with log use = log K + b x 0.8 ln(Ra(day) / Ra(addDay)) at Belgrade, log K starting at sd 0.5
(`LOGK_INITIAL_SD`) and drifting at `PROCESS_VARIANCE_PER_DAY = 0.0001`, b starting at sd 0.5, one answer every 7
or 14 days with Gaussian error 0.5 (`OBSERVATION_SD`) or 1.0 log units. This is an optimistic bound: real answers
are bands, a slow-direction answer waits for a second one (`Learning.kt:111-126`), and checks come only near
watering time.

<!-- compute.py:learn -->
| added | days between answers | answer error, log | sd(b) day 120 | sd(b) day 365 |
|---|---|---|---|---|
| 21 Dec | 7 | 0.5 | 0.30 | 0.18 |
| 21 Dec | 7 | 1.0 | 0.40 | 0.28 |
| 21 Dec | 14 | 0.5 | 0.37 | 0.23 |
| 21 Dec | 14 | 1.0 | 0.44 | 0.33 |
| 21 Mar | 7 | 0.5 | 0.45 | 0.20 |
| 21 Mar | 7 | 1.0 | 0.48 | 0.30 |
| 21 Mar | 14 | 0.5 | 0.47 | 0.25 |
| 21 Mar | 14 | 1.0 | 0.48 | 0.36 |
| 21 Jun | 7 | 0.5 | 0.39 | 0.18 |
| 21 Jun | 7 | 1.0 | 0.46 | 0.29 |
| 21 Jun | 14 | 0.5 | 0.44 | 0.23 |
| 21 Jun | 14 | 1.0 | 0.48 | 0.35 |
<!-- /compute.py:learn -->

Sensitivity to the prior on b (plant added on 21 December, answer error 0.5; the gap is Belgrade's S-N difference in b,
1.00):

<!-- compute.py:learn-prior -->
| prior sd(b) | days between answers | sd(b) day 120 | share of prior left | sd(b) day 365 | S-N gap / sd, day 120 | S-N gap / sd, day 365 |
|---|---|---|---|---|---|---|
| 0.25 | 7 | 0.21 | 0.84 | 0.15 | 4.8 | 6.5 |
| 0.25 | 14 | 0.23 | 0.91 | 0.18 | 4.4 | 5.6 |
| 0.50 | 7 | 0.30 | 0.61 | 0.18 | 3.3 | 5.5 |
| 0.50 | 14 | 0.37 | 0.73 | 0.23 | 2.7 | 4.4 |
| 1.00 | 7 | 0.36 | 0.36 | 0.19 | 2.8 | 5.3 |
| 1.00 | 14 | 0.47 | 0.47 | 0.25 | 2.1 | 4.0 |
<!-- /compute.py:learn-prior -->

- By day 120 the sd of b is 0.30-0.48 from a prior of 0.5: the first season barely moves it, because log K and
  the seasonal term change together from the add date (the curve is anchored at zero on that day) and the season
  bends slowly. A plant added in March learns least, as the light then changes almost linearly with time and log K
  drift absorbs it.
- The prior does not rescue it. A tight prior (0.25) leaves 84-91 % of its sd after 120 days: the small sd is the
  prior's, and a prior that tight cannot hold a south window 1.0 away from a north one anyway. A wide prior (1.0)
  learns more in relative terms (36-47 % left) but is still at 0.36-0.47 on day 120.
- By day 365 it is 0.18-0.36 across the main table, which separates a Belgrade south window (b 0.24) from a north
  one (1.24) at 2.8-5.6 sd under the optimistic model, after a full year in which the plant was mis-watered for the
  season it was learning from.
- Learning b would add a second state per plant (a schema and export change) for an answer the person can give in
  one tap.

**Recommendation: fix by orientation; do not learn b now.** K keeps learning the level, as today. Whether a learned
residual on top of the orientation curve ("both") is worth it is for the sim to show after G-NS is in (section 7).

## 6. Recommendation

### Options

| option | form | new constants | consequence (carry, direction known) |
|---|---|---|---|
| A. today | DLI from day length | none | worst 3.97, rms 2.35; N/E/W windows miss 1.4-4.0x; Seville south has the sign wrong |
| B. Ra (#200) | S = Ra | none | worst 3.64, rms 1.83; best for E/W; south windows 2.3-3.7x too swingy, worse than today |
| G. one w | S = Ra + w Rv_o | w (PRIOR) | worst 1.83, rms 1.40; fixes south, worse than B for E/W at Belgrade and Edinburgh |
| G-dir | w per direction | 4 x w (PRIOR) | worst 1.60, rms 1.31; four fitted numbers from three points each |
| **G-NS** | S = Ra + w Rv_o for N, S; Ra for E, W | w (PRIOR) | worst 1.63, rms 1.32; never worse than B in-sample or held out |
| L. learn b | log use = log K + b x(t) | prior sd of b (PRIOR) | sd(b) 0.30-0.48 by day 120 even with optimistic answers; second learned state |

### Recommended: G-NS

Engine form (replaces the day-length factor in the DLI; does not stack on it):

```
lat'      = latitude clamped to [-66.0, 66.0]                    numerical guard (4.5)
S_N(day)  = Ra(lat', day) + w x Rv_N(lat', day)
S_S(day)  = Ra(lat', day) + w x Rv_S(lat', day)
S_E(day)  = S_W(day) = Ra(lat', day)
S_?(day)  = (S_N + S_E + S_S + S_W) / 4                          "Not sure"
DLI(day)  = DLI(lux, dayLength(lightSetDay)) x S_o(day) / S_o(lightSetDay)
lightTerm = max(INDOOR_LIGHT_TERM_FLOOR, (DLI(day) / referenceDli)^INDOOR_LIGHT_EXPONENT)   unchanged
Rv_o(day) = Gsc x dr(day) x sum over minutes with the sun up of max(0, cos AOI_o)          cos AOI with tilt 90°
```

N and S are the window's own direction: in the southern hemisphere the same two get the term, and the signed
latitude flips which of them is sunny.

Constants, all in `Coefficients.kt`:

- `WINDOW_SUN_WEIGHT` w = 1.08. PRIOR: the one fitted number of this model, weight of the window's extraterrestrial
  beam against Ra, fitted in-sample to PVGIS SARAH3 2005-2023 north and south windows at Belgrade, Edinburgh and
  Seville (this document, computed); leave-one-site-out fits 0.69-1.55. It absorbs the isotropic-sky 0.5 and the
  sites' cloud pattern; it is not a physical beam share.
- Window azimuths N 180, E -90, S 0, W 90 (degrees from south, west positive). FACT: PVGIS convention, quoted
  above; a definition, not a measurement.
- Solar constant, dr, declination, sunset angle: already in `Solar.kt` (FAO-56). FACT.
- The ±66.0° clamp is a numerical guard derived from FAO-56's declination (4.5), not a model constant.
- No other new constant. The engine stays deterministic: S depends only on latitude, date and the stored direction.

Direction question, asked with the light on add and on bring-in (D136), indoor plants only:

- **"Which way does the window face?"** N / E / S / W / Not sure. Default **Not sure**; one tap, no compass
  needed. Changing it later is a plant edit, like the light.

Stored per plant: the window direction (five values) and the day the light was last set. Both are schema and export
changes, for the coordinator. Existing plants migrate to Not sure with the light-set day = migration day, which
keeps their current light level as it stands that day.

Amends `docs/BRIEF.md:139` and `:141` (light term from lux and day length) as option B would have; owner decision.

### Not recommended now

- B alone: no new question, best for east and west, but south windows are worse than today (4.2).
- G with one w for all four: worse than B for east and west at two of three sites (4.2, 4.3).
- G-dir: barely better than G-NS (worst 1.60 against 1.63) for three more fitted numbers, two of which come out as
  zero.
- L: too slow and a second learned state (5). Revisit as "both" if the sim shows a residual per spot.
- Measured radiation (B2 of #200) on top: would add cloud seasonality (the remaining miss of open ground,
  1.14-1.36), but needs weather for indoor plants. Not first.

## 7. Sim check plan

The sim's indoor truth uses `trueLux` x day length (`engine-sim/.../Truth.kt:195`), the engine's own blind spot,
so the truth changes first:

1. **Truth gains a window.** Per indoor truth plant draw a continuous azimuth (uniform 0-360°, not just the four
   directions) and a true weight w_true wider than the PRIOR range (0.3-2.5), with the light-set day = add day.
   True daily light: `trueLux x P(day) / P(addDay)` with `P = (Rs / Ra) x (Ra + w_true x Rv(az_true))`, Rs the
   archive's measured daily radiation (`radiation_mj`), so truth carries clouds and east-west sun the engine does
   not.
2. **The person answers the direction** with the nearest of N/E/S/W, Not sure on a drawn share (for example 30 %),
   and a wrong neighbouring direction on a small drawn share.
3. **Runs**: options A (today), B, G and G-NS side by side on the same seeds; Belgrade, Edinburgh, Seville and
   Sydney (-33.9, fetched with `engine-sim/tools/fetch_weather.py`) so the southern hemisphere is tested on real
   weather; every archetype added on 21 December and on 21 June, as #200 section 6 planned.
4. **Metrics**, per month and per true direction bucket: median ratio of predicted to true days between
   waterings; stress days; "still wet" answers; days until the two add-date runs' log K agree within 0.1.
5. **Pass lines** (set before the run): G-NS's monthly median interval ratio within 0.8-1.25 for every direction
   bucket at every site after day 60; G-NS not worse than B for the east and west buckets nor than A for any
   bucket; south-bucket stress days not above A's.
6. **Engine unit tests**: Rv_N is zero on 21 December at 45 N and positive on 21 June; S for a south window at 37.4
   N is larger in December than in June; at Sydney (-33.9) S_N's June/December ratio is above Ra's (0.84 against
   0.37, 4.5) and S_S's is below it; a December-set and a June-set
   plant give the same use on the same day; Not sure equals the mean of the four curves; at 70 N the curve equals
   the 66 N one and no division by zero occurs.

## 8. Open questions for the owner

1. Should the app ask "Which way does the window face?" (north, east, south, west, or not sure) when a plant is
   added or brought in? With an answer, a plant by a south window keeps nearly the same watering rhythm all year,
   while one by a north, east or west window is expected to drink much more in summer than in winter. Without the
   question, the app has to treat every window alike, and plants by south windows would be predicted to need far
   more water in summer than they do.
2. If you tick "not sure", should the app assume a mix of all four directions? That keeps the worst mistake
   smaller (it never assumes a full summer jump for a plant that might be at a south window), at the cost of being
   a little less exact for the most common, non-south windows. The alternative is to assume a north, east or west
   window, which is usually closer but badly wrong for a south window.
3. For a plant well back from the window, should the app use the same window direction as for one on the sill, or
   treat it as getting only soft sky light, which changes with the seasons in a way closer to the same for every
   direction? Recommended: the same direction for now, and let the simulator show whether back-of-room plants
   need their own rule.
