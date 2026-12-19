# How much a spot's light swings over the year, by window direction

Research and proposal only; no code changed. Refines option B of [seasonality.md](seasonality.md) (#200).

Every figure is either **FACT** (quoted, with a link) or **computed** by
[`seasonal-light/compute.py`](seasonal-light/compute.py) from the PVGIS responses saved under
[`seasonal-light/data/`](seasonal-light/data/). The script runs offline and exits 1 if any table below differs from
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
  For a vertical window θT = 90°, so the sky share is 0.5. FACT.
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
- **Option G** (new here): the window's share of the sun's path, from geometry, plus sky light:

  `S_o(day) = f x Rv_o(day) + (1 - f) x 0.5 x Ra(day)`

  Rv_o is the extraterrestrial beam on a vertical plane facing o: the solar constant x dr (FAO-56 eq. 21's terms)
  x the sum over the day of cos(AOI) while the sun is up and in front of the plane (Sandia's AOI with θT = 90°),
  integrated by minute. 0.5 x Ra stands for the sky and ground light a vertical window sees (isotropic sky). f is
  the beam share, fitted (below). Like B, G uses no weather and no network, only latitude, date and direction.
- **True term**: (PVGIS plane Jun/Dec)^0.8, i.e. the plant at the window sees a fixed share of the light on the
  glass (CIE daylight factor). **Miss** = true term / model term; 1.00 is right, above 1 the model swings too
  little.
- **Carry error**: a reading taken in one month is carried to every other month by the model's curve. For each
  site and direction, the worst pair of months gives the largest error factor, in light-term units
  (exp(max − min of ln(truth / model)))^0.8. This is the number that matters for a reading taken on any day.
- **f**: the value in 0.00-0.99 minimising the summed squared log carry error over the 12 site-window pairs, and
  per site for the range.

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

### 4.2 Swing against today's engine and option B

June over December, monthly means. "Today term" is day length^0.8; "B term" Ra^0.8; "G term" option G at f below.

<!-- compute.py:ratios -->
| site | plane | PVGIS Jun/Dec | diffuse only | true term | today term | B term | G term | miss today | miss B | miss G |
|---|---|---|---|---|---|---|---|---|---|---|
| Belgrade | N | 5.35 | 4.44 | 3.83 | 1.58 | 2.95 | 3.30 | 2.42 | 1.30 | 1.16 |
| Belgrade | E | 4.46 | 3.88 | 3.31 | 1.58 | 2.95 | 2.57 | 2.09 | 1.12 | 1.29 |
| Belgrade | S | 1.39 | 2.11 | 1.30 | 1.58 | 2.95 | 1.29 | 0.82 | 0.44 | 1.01 |
| Belgrade | W | 4.33 | 3.96 | 3.23 | 1.58 | 2.95 | 2.57 | 2.04 | 1.09 | 1.26 |
| Belgrade | H | 5.67 | 3.88 | 4.00 | 1.58 | 2.95 | 2.95 | 2.54 | 1.36 | 1.36 |
| Edinburgh | N | 14.19 | 12.39 | 8.35 | 2.11 | 6.09 | 7.13 | 3.97 | 1.37 | 1.17 |
| Edinburgh | E | 9.08 | 10.49 | 5.84 | 2.11 | 6.09 | 4.61 | 2.77 | 0.96 | 1.27 |
| Edinburgh | S | 2.42 | 4.82 | 2.03 | 2.11 | 6.09 | 1.77 | 0.96 | 0.33 | 1.14 |
| Edinburgh | W | 10.42 | 10.57 | 6.52 | 2.11 | 6.09 | 4.61 | 3.10 | 1.07 | 1.41 |
| Edinburgh | H | 12.33 | 11.14 | 7.46 | 2.11 | 6.09 | 6.09 | 3.54 | 1.23 | 1.23 |
| Seville | N | 4.55 | 3.15 | 3.36 | 1.41 | 2.22 | 2.46 | 2.38 | 1.51 | 1.37 |
| Seville | E | 2.41 | 2.46 | 2.02 | 1.41 | 2.22 | 2.02 | 1.44 | 0.91 | 1.00 |
| Seville | S | 0.54 | 1.01 | 0.61 | 1.41 | 2.22 | 1.11 | 0.43 | 0.27 | 0.55 |
| Seville | W | 2.56 | 2.54 | 2.12 | 1.41 | 2.22 | 2.02 | 1.50 | 0.95 | 1.05 |
| Seville | H | 3.19 | 2.61 | 2.53 | 1.41 | 2.22 | 2.22 | 1.79 | 1.14 | 1.14 |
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
- **Option G**: within 0.55-1.41 everywhere; within 1.00-1.41 except the Seville south window (0.55), the only
  plane whose light falls from winter to summer.
- **Diffuse only** (a spot that never gets the sun's beam): the directions converge, 2.11-4.44x at Belgrade against
  1.39-5.35x for the full light. See 4.5.

### 4.3 Carry error for a reading taken in any month

<!-- compute.py:carry -->
| site | true plane | today | B | G, own direction | G, Not sure |
|---|---|---|---|---|---|
| Belgrade | N | 2.42 | 1.30 | 1.16 | 1.78 |
| Belgrade | E | 2.24 | 1.24 | 1.38 | 1.66 |
| Belgrade | S | 1.66 | 2.51 | 1.40 | 1.94 |
| Belgrade | W | 2.23 | 1.27 | 1.42 | 1.68 |
| Belgrade | H | 2.70 | 1.46 | 1.46 | - |
| Edinburgh | N | 3.97 | 1.37 | 1.19 | 2.43 |
| Edinburgh | E | 2.99 | 1.21 | 1.45 | 1.94 |
| Edinburgh | S | 1.35 | 3.03 | 1.40 | 1.97 |
| Edinburgh | W | 3.32 | 1.25 | 1.55 | 2.08 |
| Edinburgh | H | 3.67 | 1.33 | 1.33 | - |
| Seville | N | 2.38 | 1.59 | 1.43 | 1.97 |
| Seville | E | 1.48 | 1.14 | 1.11 | 1.25 |
| Seville | S | 2.33 | 3.64 | 1.83 | 2.87 |
| Seville | W | 1.59 | 1.12 | 1.14 | 1.29 |
| Seville | H | 1.86 | 1.19 | 1.19 | - |
<!-- /compute.py:carry -->

Fitted f:

<!-- compute.py:fit -->
| fitted on | f |
|---|---|
| all three | 0.26 |
| Belgrade | 0.26 |
| Edinburgh | 0.21 |
| Seville | 0.55 |
<!-- /compute.py:fit -->

f = 0.26 fits Belgrade and Edinburgh; the sunnier Seville fits 0.55. With 0.26 everywhere, G's worst carry error
is 1.83 (Seville south), against 3.64 for B (Seville south) and 3.97 for today (Edinburgh north).

### 4.4 "Not sure"

If the person does not know the direction, the engine must pick one curve for all four. Worst and root-mean-square
carry error over the 12 site-direction pairs:

<!-- compute.py:not-sure -->
| Not sure uses | worst carry, 12 site-directions | rms carry |
|---|---|---|
| today (day length) | 3.97 | 2.35 |
| B (Ra) | 3.64 | 1.83 |
| G average of N, E, S, W | 2.87 | 1.93 |
<!-- /compute.py:not-sure -->

The average of the four G curves has the smallest worst case (2.87, against 3.64 for B); B has a slightly smaller
typical error (1.83 against 1.93) because three of the four directions follow Ra. The worst case for B is a south
window read in winter and over-watered in summer, which the person cannot correct by answering until the pot
stays wet. Recommended: the average of the four G curves.

### 4.5 Edges from the brief

- **North windows**: the diffuse-only swing of a north window is 4.44, 12.39 and 3.15x (4.2). Its full
  swing (5.35, 14.19, 4.55x) is larger than Ra's (3.87, 9.56, 2.71x by month): summer mornings and
  evenings put the sun's beam on north glass (Rv N is zero from October to March at all three sites and up to 8.1-12.8
  MJ/m² in June, 4.1). G comes closer (miss 1.16-1.37); B under-states it (miss 1.30-1.51).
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
  south window's swing (2.42x) is a quarter of Ra's (9.56x). G models the angle on the glass (G term 1.77 against
  true 2.03); it does not model where in the room the beam lands, which K absorbs per spot.
- **A reading taken in one season**: with any curve S, `DLI(day) = DLI(lux, dayLength(readDay)) x S(day) /
  S(readDay)`. The engine must then know the day the light was set. A plant's light is set on add and on bring-in
  (D136); `Place.Indoor` stores no date today (`Inputs.kt:54-63`). A light class (no reading) is also the person's
  judgement on the day they chose it, so the same date anchors it.
- **Spots away from the window**: the beam reaches only the first metre or so in summer (table above) and the
  "diffuse only" swings are closer together across directions (Belgrade 2.11-4.44x) than the full light
  (1.39-5.35x). Deep in a room the curve tends to the sky curve, i.e. f -> 0, where G becomes B. Direction still
  matters there (diffuse swing S 2.11 against N 4.44 at Belgrade) but less than at the glass. No source gives a
  rule for how f falls with distance; that stays with K (see open questions).
- **Southern hemisphere**: G and B take signed latitude, so a north window there is the sunny one with no
  special case. PVGIS SARAH3 does not cover Australia, so this is untested against data here; the sim's southern
  site tests it (section 7).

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

- By day 120 the sd of b is 0.30-0.48, against a starting 0.50: the first season barely moves it, because log K and
  the seasonal term change together from the add date (the curve is anchored at zero on that day) and the season
  bends slowly. A plant added in March learns least, as the light then changes almost linearly with time and log K
  drift absorbs it.
- By day 365 it is 0.18-0.36. At Belgrade that separates a south window (b 0.24) from a north one (1.24) at
  2.8-5.6 sd under the optimistic model, after a full year in which the plant was mis-watered for
  the season it was learning from.
- Learning b would add a second state per plant (a schema and export change) for an answer the person can give in
  one tap.

**Recommendation: fix by orientation; do not learn b now.** K keeps learning the level, as today. Whether a learned
residual on top of the orientation curve ("both") is worth it is for the sim to show after G is in (section 7).

## 6. Recommendation

### Options

| option | form | new constants | consequence |
|---|---|---|---|
| A. today | DLI from day length | none | indoor swing 1.4-2.1x by month at the three sites; N/E/W windows miss 1.4-4.0x, Seville south has the sign wrong |
| B. Ra (#200) | S = Ra | none | N/E/W/open within 0.91-1.51; south windows swing 2.3-3.7x too much; worse than today for south |
| G. orientation | S = f Rv_o + (1-f) 0.5 Ra | f (PRIOR); direction per plant | within 0.55-1.41, 1.00-1.41 except Seville south; one more question on add and bring-in |
| L. learn b | log use = log K + b x(t) | prior sd of b (PRIOR) | sd(b) 0.30-0.48 by day 120 even with optimistic answers; second learned state per plant |

### Recommended: option G

Engine form (replaces the day-length factor in the DLI; does not stack on it):

```
S_o(day)  = f x Rv_o(day) + (1 - f) x 0.5 x Ra(day)            o in {N, E, S, W}
S_?(day)  = (S_N + S_E + S_S + S_W) / 4                         "Not sure"
DLI(day)  = DLI(lux, dayLength(lightSetDay)) x S_o(day) / S_o(lightSetDay)
lightTerm = max(INDOOR_LIGHT_TERM_FLOOR, (DLI(day) / referenceDli)^INDOOR_LIGHT_EXPONENT)   unchanged
Rv_o(day) = Gsc x dr(day) x sum over minutes with the sun up of max(0, cos AOI_o)          cos AOI with tilt 90°
```

Constants, all in `Coefficients.kt`:

- `WINDOW_BEAM_SHARE` f = 0.26. PRIOR: fitted to PVGIS SARAH3 2005-2023 at Belgrade, Edinburgh and Seville
  (this document, computed); per-site fits 0.21-0.55.
- `VERTICAL_SKY_VIEW` = 0.5. FACT: isotropic sky, (1 + cos 90°) / 2 (Sandia, linked above).
- Window azimuths N 180, E -90, S 0, W 90 (degrees from south, west positive). FACT: PVGIS convention, quoted
  above; a definition, not a measurement.
- Solar constant, dr, declination, sunset angle: already in `Solar.kt` (FAO-56). FACT.
- No other new constant. The engine stays deterministic: S depends only on latitude, date and the stored direction.

Direction question, asked with the light on add and on bring-in (D136), indoor plants only:

- **"Which way does the window face?"** N / E / S / W / Not sure. Default **Not sure**; one tap, no compass
  needed. Changing it later is a plant edit, like the light.

Stored per plant: the window direction (five values) and the day the light was last set. Both are schema and export
changes, for the coordinator. Existing plants migrate to Not sure with the light-set day = migration day, which
keeps their current light level as it stands that day.

Amends `docs/BRIEF.md:139` and `:141` (light term from lux and day length) as option B would have; owner decision.

### Not recommended now

- B alone: no new question, but south windows are worse than today (4.2).
- L: too slow and a second learned state (5). Revisit as "both" if the sim shows a residual per spot.
- Measured radiation (B2 of #200) on top of G: would add cloud seasonality (the remaining miss of open ground,
  1.14-1.36), but needs weather for indoor plants. Not first.

## 7. Sim check plan

The sim's indoor truth uses `trueLux` x day length (`engine-sim/.../Truth.kt:195`), the engine's own blind spot,
so the truth changes first:

1. **Truth gains a window.** Per indoor truth plant draw a continuous azimuth (uniform 0-360°, not just the four
   directions), a true beam share f_true wider than the PRIOR range (0.10-0.65), and a light-set day = add day.
   True daily light: `trueLux x P(day) / P(addDay)` with `P = f_true x Rv(az_true) x (Rs / Ra) + (1 - f_true) x 0.5
   x Rs`, Rs the archive's measured daily radiation (`radiation_mj`), so truth carries clouds the engine does not.
2. **The person answers the direction** with the nearest of N/E/S/W, Not sure on a drawn share (for example 30 %),
   and a wrong neighbouring direction on a small drawn share.
3. **Runs**: options A (today), B and G side by side on the same seeds; Belgrade, Edinburgh, Seville and a southern
   site fetched with `engine-sim/tools/fetch_weather.py`; every archetype added on 21 December and on 21 June, as
   #200 section 6 planned.
4. **Metrics**, per month and per true direction bucket: median ratio of predicted to true days between
   waterings; stress days; "still wet" answers; days until the two add-date runs' log K agree within 0.1.
5. **Pass lines** (set before the run): G's monthly median interval ratio within 0.8-1.25 for every direction
   bucket at every site after day 60; G not worse than A for any bucket; south-bucket stress days not above A's.
6. **Engine unit tests**: Rv_N is zero on 21 December at 45 N and positive on 21 June; S for a south window at 37.4
   N is larger in December than in June; a December-set and a June-set plant give the same use on the same day;
   Not sure equals the mean of the four curves; a southern latitude mirrors north and south.

## 8. Open questions for the owner

1. Accept option G (window direction question, Not sure as default) over option B, and the brief amendment it
   needs?
2. "Not sure" as the average of the four directions (smallest worst case) or as B (slightly smaller typical
   error)? Recommended: the average.
3. Spots away from the window: keep one curve per direction for every spot (K absorbs the rest), or let a Low light
   spot use the sky curve (f = 0, i.e. B)? Recommended: one curve now; let the sim's per-bucket results decide.
