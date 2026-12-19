// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.engine

/**
 * Every model constant, in one place (rule 7).
 *
 * Status labels:
 * - FACT: a linked source states it.
 * - PRIOR: a reasoned starting value; tunable, and corrected per plant by the learning loop.
 *
 * Enumerations from the care data are mapped to numbers here, not in the data, so that
 * tuning the engine never rewrites species files.
 */
object Coefficients {

    // ---- Solar geometry and reference evapotranspiration -------------------------------
    // FACT: FAO-56 chapter 3, equations 21-25 and 52. https://www.fao.org/4/x0490e/x0490e07.htm

    /** FACT (FAO-56): solar constant, MJ m-2 min-1. */
    const val SOLAR_CONSTANT = 0.0820

    /** FACT (FAO-56 eq. 52): Hargreaves-Samani coefficient. */
    const val HARGREAVES_COEFFICIENT = 0.0023

    /** FACT (FAO-56 eq. 52): temperature offset, degC. */
    const val HARGREAVES_TEMP_OFFSET_C = 17.8

    /** FACT (FAO-56): converts MJ m-2 day-1 to mm day-1 of evaporation. */
    const val MJ_TO_MM = 0.408

    /**
     * FACT, FAO-56 eq. 11, https://www.fao.org/4/x0490e/x0490e07.htm : saturation vapour pressure
     * e°(T) = 0.6108 exp(17.27 T / (T + 237.3)) kPa (Annex 2 Table 2.3: 1.228 kPa at 10 °C, 2.487 kPa at 21 °C).
     * FAO-56 calls the vapour pressure deficit "an accurate indicator of the actual evaporative capacity of the air";
     * at equal relative humidity it scales with e°(T), so e°(T) / e°(21 °C) is the floor of the indoor cold-side term (D135).
     */
    const val SAT_VAPOUR_PRESSURE_KPA = 0.6108
    const val SAT_VAPOUR_PRESSURE_A = 17.27
    const val SAT_VAPOUR_PRESSURE_B_C = 237.3

    // ---- Bucket -------------------------------------------------------------------------

    /**
     * FACT range 25-35 % of substrate volume (Bilderback et al. 2005,
     * https://www.ars.usda.gov/ARSUserFiles/11847/bilderback_etal_2005_Hort%20Tech%2015(4)%20pp%20747-751.pdf).
     * Used here as the reservoir of a fully wetted, drained pot.
     * PRIOR: 0.30 for a pot 15 cm tall or taller.
     */
    const val AVAILABLE_WATER_FRACTION = 0.30
    const val AVAILABLE_WATER_FRACTION_MIN = 0.20
    const val AVAILABLE_WATER_FRACTION_MAX = 0.35

    /**
     * PRIOR: field weighings, indoor, 4 pots, see D112. Indoor pots of plants left to dry
     * (dry-out-fully, dry-top-part) kept only 0.085-0.12 of their volume after a drained watering
     * from the state the person judged dry, while a pot kept moist (0.24) and an outdoor pot (0.22)
     * were near the reservoir above. Hypothesis, not a cited fact: dried nursery mix re-wets only in
     * part from one pour, which runs through and out; more poured was more kept (169 against 127 g).
     * The same pots' use was about half the reference prediction, so D112 scaled both the bucket and the
     * use of those plants by this share. Since D117 it scales the bucket only; use has its own share below.
     * Since D142 it is the share of plants that dry their top part; a plant that dries out fully has
     * [INDOOR_DRY_OUT_FULLY_SHARE].
     */
    const val INDOOR_DRYING_SHARE = 0.5

    /**
     * FACT, the form: a mix re-wets less from one watering the drier it starts. Fields, Fonteno & Jackson 2014,
     * HortScience 49(3):336-342, https://woodsubstrates.cals.ncsu.edu/wp-content/uploads/sites/39/2020/02/hydration-efficiency.pdf :
     * "At 50% IM, all three commercial mixes wet up to CC with the first hydration"; "at 25% IM, none of the mixes
     * hydrated fully with the first hydration event"; "Across all experiments, IM had a significant effect on IHI".
     * Their commercial peat mixes, from 25 % initial moisture by weight, needed several waterings to reach container
     * capacity (their Fig. 8B).
     * PRIOR, the value, range 0.3-0.5: the bucket share of an indoor plant that dries out fully between waterings,
     * below [INDOOR_DRYING_SHARE] because its mix starts the watering drier. Owner kitchen-scale weighings, Dec 2026
     * (private): a 0.94 L nursery pot of a plant left to dry fully kept 0.35 of the engine's pot-only reservoir from
     * bone dry after a drained watering, outside the D112 share. 0.44 is the lowest value that keeps that pot's days
     * from full to the prompt within 30 % of their value before D112 (the D112 timing guard), and it puts the pot's
     * bucket within 25 % of the scale (D142).
     */
    const val INDOOR_DRY_OUT_FULLY_SHARE = 0.44

    /**
     * PRIOR: field weighings, indoor, see D112 and D117. The share of the reference use (transpiration)
     * for indoor plants left to dry. D112's 0.5 matched the pots' whole mass loss; since D117 the surface
     * term carries the wet days' evaporation, so transpiration alone is lower. Pot P lost 33, 28, 20, then
     * about 14 g/day after watering, and its dry end sets the level; pot S (4.5 g/day, already dry, no
     * surface evaporation) bounds it from below: 0.35 keeps both within 2x and P's prompt on day 6.
     */
    const val INDOOR_DRYING_USE_SHARE = 0.35

    /**
     * FACT: taller pots hold less water per litre, about 1.5 to 2.5 percentage points of
     * container capacity per cm between 4 and 15 cm (Owen & Altland 2008,
     * https://journals.ashs.org/view/journals/hortsci/43/2/article-p505.xml).
     * PRIOR: applied to available water at half that rate (available water is roughly half of
     * container capacity), as +0.01 per cm below the reference height, inside 4-15 cm only.
     */
    const val AWF_PER_CM_BELOW_REFERENCE = 0.01
    const val POT_REFERENCE_HEIGHT_CM = 15.0
    const val POT_HEIGHT_EFFECT_MIN_CM = 4.0

    /** PRIOR: heights used when the person gives a shape instead of a measurement. */
    const val SHALLOW_POT_HEIGHT_CM = 8.0
    const val STANDARD_POT_HEIGHT_CM = 15.0
    const val TALL_POT_HEIGHT_CM = 25.0

    /** PRIOR: dose is the deficit plus this share when the pot drains, so some runs through. */
    const val DOSE_DRAINED_EXTRA = 0.15

    /** PRIOR: dose is the deficit less this share when the pot has no drainage holes. */
    const val DOSE_UNDRAINED_REDUCTION = 0.20

    /**
     * PRIOR: depletion after a watering where the person did not see water run out. A pot already wetter than this
     * keeps its depletion, so a partial watering never leaves it drier (D142).
     */
    const val PARTIAL_WATERING_DEPLETION = 0.2

    /**
     * PRIOR (D120), from FACT for the form: FAO-56 chapter 8, https://www.fao.org/4/x0490e/x0490e0e.htm :
     * "Following heavy rain or irrigation, the soil water content in the root zone might exceed field
     * capacity", and "the total amount of water above field capacity is assumed to be lost the same day by
     * deep percolation". A pot drains more slowly than that, over 1-4 days. Share of the bucket
     * ([WaterBalance.capacityMl], indoor drying share included): the excess is held in the part of the pot a
     * watering wets, so a partly re-wetted pot holds less, and it can never exceed what that part took up. Range
     * 0.15-0.45: owner kitchen-scale weighings, Dec 2026 (private), of a small outdoor pot showed 0.14-0.43 of its
     * bucket above the settled full weight in the first 1-1.5 days, and pots kept evenly moist 0.10-0.20 of their
     * volume, 0.29-0.57 of a bucket at AWF 0.35. 0.2 is the value inside that range that keeps the three indoor
     * calibration anchors of D112 within their bands (`IndoorCalibrationTest`; about 0.18-0.26 do). It is not
     * plant-available storage, so the bucket's capacity and the dose ignore it.
     *
     * It does not depend on how dry the pot was. FACT: peat that is too dry takes up less of a pour, and the rest runs
     * out (Fields, Fonteno and Jackson 2014, HortScience 49(3):336-342: "initial moisture was the predominant effect").
     * Schulker, Jackson, Fonteno, Heitman and Albano (2020), Agronomy 10:1389, Table 2: surface-irrigated peat took up
     * 17.8 %, 21.1 % and 67.6 % by volume in its first irrigation from 33 %, 50 % and 67 % initial moisture by weight,
     * and "an IMC of 50% (by weight) was actually 12% to 15% v v-1 (moisture) for peat". Moisture by weight m is
     * m / (1 - m) g of water per g of peat, so the three levels are 0.49, 1.0 and 2.0 times the 13.5 % v/v of the
     * middle one: 6.6 %, 13.5 % and 27 % v/v. Only below 27 % v/v did peat take up less. PRIOR (the same relation as
     * [AWF_PER_CM_BELOW_REFERENCE]): container capacity is about twice the available water, so a pot at the end of its
     * bucket still holds about its available-water fraction, at least 0.30 by volume, above that point. Within the
     * bucket a drained watering always takes up the full excess.
     */
    const val EXCESS_WATER_SHARE = 0.2

    /**
     * PRIOR (D120): share of the excess that leaves in a day, by drainage and evaporation from the wet top, on its
     * own time course: the plant's use does not draw on it. Range 0.4-0.7. Field weighings (D120): most of it went in
     * the first day, nearly all by the third; 0.5 leaves a quarter after two days.
     */
    const val EXCESS_DRAIN_PER_DAY = 0.5

    /**
     * PRIOR (D120): an excess below this share of what a drained watering forms is gone, so none outlasts the fourth
     * day at [EXCESS_DRAIN_PER_DAY] (0.5^4 = 0.06). The weighings saw none past day 4.
     */
    const val EXCESS_GONE_SHARE = 0.1

    // ---- Pot material -------------------------------------------------------------------

    /** PRIOR: unglazed terracotta loses water through its walls. No measured ratio found. */
    const val MATERIAL_FACTOR_TERRACOTTA = 1.25
    const val MATERIAL_FACTOR_PLASTIC = 1.0
    const val MATERIAL_FACTOR_GLAZED = 1.0

    // ---- Outdoor demand -----------------------------------------------------------------

    /**
     * PRIOR, from FACT: published coefficients for container ornamentals on canopy area are
     * about 0.50-0.63 (Beeson 2010,
     * https://journals.ashs.org/downloadpdf/view/journals/hortsci/45/8/article-p1260.pdf).
     * 0.75 starts on the generous side; the learned K corrects it. Bounds 0.5-1.0 before K.
     */
    const val OUTDOOR_CANOPY_COEFFICIENT = 0.75

    /** PRIOR: no study of rain capture on balconies was found. */
    const val RAIN_EXPOSURE_OPEN = 1.0
    const val RAIN_EXPOSURE_PARTIAL = 0.5
    const val RAIN_EXPOSURE_COVERED = 0.0

    /** PRIOR: days with less rain than this do not refill the pot. */
    const val RAIN_MIN_MM = 2.0

    // ---- Indoor demand ------------------------------------------------------------------

    /**
     * FACT: a pothos in a 15 cm pot used about 73 ml a day at about 2150 lux, and days between
     * waterings rose from 6-8 at about 2150 lux to 16-22 at about 540 lux (UF/IFAS,
     * https://mrec.ifas.ufl.edu/foliage/resrpts/rh_93_15.htm). One study. The lux and photoperiod
     * below are that anchor's.
     * PRIOR: field weighings, indoor winter, 3 pots, see D107. At 73 the engine predicted about 3x the
     * measured use for two of the three pots and 1.1x for the third; 40 puts all three within 1.7x.
     */
    const val INDOOR_REFERENCE_USE_ML = 40.0
    const val INDOOR_REFERENCE_LUX = 2150.0
    const val INDOOR_REFERENCE_PHOTOPERIOD_H = 12.0

    /** PRIOR: the study gives no canopy size; about 30 cm wide. */
    const val INDOOR_REFERENCE_CANOPY_M2 = 0.07

    /** PRIOR, one study: range 0.75-0.95. */
    const val INDOOR_LIGHT_EXPONENT = 0.8

    /** PRIOR: a plant in near darkness still transpires a little. */
    const val INDOOR_LIGHT_TERM_FLOOR = 0.15

    // ---- Indoor light over the year (D141, docs/research/seasonal-light.md) -------------------

    /**
     * PRIOR, range 0.69-1.55: weight of a north or south window's extraterrestrial beam against Ra in the seasonal light
     * curve (model G-NS). The one fitted number of the model, fitted in-sample to PVGIS SARAH3 2005-2023 north and south
     * windows at Belgrade, Edinburgh and Seville, the same six points then scored; the choice to give the beam to north
     * and south windows only was also made in-sample. The range is the leave-one-site-out fits. It absorbs the isotropic
     * sky's 0.5 and the sites' cloud pattern: a calibration, not a physical beam share.
     */
    const val WINDOW_SUN_WEIGHT = 1.08

    /**
     * FACT, a definition (PVGIS convention, docs/research/seasonal-light.md section 6): a window's azimuth, degrees from
     * south, west positive. East and west windows take no beam term, so they need none.
     */
    const val WINDOW_AZIMUTH_NORTH_DEG = 180.0
    const val WINDOW_AZIMUTH_SOUTH_DEG = 0.0

    /**
     * FACT, derived from FAO-56's declination (amplitude 0.409 rad, 23.4 degrees, so the polar circle is at 66.6): the
     * window curve is evaluated at a latitude held within +-66.0 degrees, the last whole-tenth latitude where the sun
     * rises every day (lowest daily Ra 0.06 MJ m-2, docs/research/seasonal-light.md 4.5), so the curve is never zero.
     * North of it the 66.0 curve is used.
     */
    const val WINDOW_LATITUDE_LIMIT_DEG = 66.0

    /**
     * PRIOR: the window curve's ratio between any day and the day the light was set is held within 1/14.2 to 14.2. Near
     * the limit latitude the model's own ratio reaches about 1300 (north window at 66.0; Ra alone 700), which would turn
     * a December reading into a June light term about 300 times too high. 14.2 is the largest swing measured in the
     * research data, Edinburgh's north window, 14.19 June over December (PVGIS); the model's curves stay below it up to
     * Edinburgh's latitude (13.6 at 55.95), so it changes nothing where the model was checked and caps it beyond.
     */
    const val WINDOW_LIGHT_RATIO_MAX = 14.2

    /** FACT as prior art: lux to photosynthetic photon flux for sunlight, umol m-2 s-1 per lux. Range 0.013-0.020. */
    const val LUX_TO_PPFD_SUNLIGHT = 0.0185

    /**
     * FACT, extension rule of thumb (Maryland Extension,
     * https://extension.umd.edu/resource/natural-lighting-indoor-plants):
     * low 270-1080, medium 1080-5400, high 5400-10 800, direct above 10 800 lux.
     */
    const val LIGHT_LOW_MIN_LUX = 270.0
    const val LIGHT_MEDIUM_MIN_LUX = 1080.0
    const val LIGHT_HIGH_MIN_LUX = 5400.0
    const val LIGHT_DIRECT_MIN_LUX = 10_800.0

    /** PRIOR: lux used for a class when there is no reading: geometric mean of its bounds, twice the floor for direct. */
    const val LIGHT_LOW_TYPICAL_LUX = 540.0
    const val LIGHT_MEDIUM_TYPICAL_LUX = 2415.0
    const val LIGHT_HIGH_TYPICAL_LUX = 7637.0
    const val LIGHT_DIRECT_TYPICAL_LUX = 21_600.0

    /**
     * PRIOR: indoor temperature effect, per degC from the reference, bounded at +20 % on the warm side. The cold side is
     * bounded by the saturation vapour pressure ratio instead (D135), so a very cold spot is not read as a cold room.
     */
    const val INDOOR_TEMP_REFERENCE_C = 21.0
    const val INDOOR_TEMP_EFFECT_PER_C = 0.03
    const val INDOOR_TERM_BOUND = 0.20

    /**
     * PRIOR (owner decision D114): typical temperatures of an indoor spot's warmth picks. "Warm", a normal heated room,
     * is [INDOOR_TEMP_REFERENCE_C]; a cool spot by a window or behind a curtain, an unheated room, and a spot by a heater.
     */
    const val ROOM_TEMP_COOL_SPOT_C = 17.0
    const val ROOM_TEMP_COLD_ROOM_C = 14.0
    const val ROOM_TEMP_VERY_COLD_C = 10.0 // PRIOR (owner decision D135): a stairwell or an unheated hall, about 10 °C.
    const val ROOM_TEMP_BY_HEATER_C = 25.0

    /** PRIOR: dry heated air in the heating season. Within the +/-20 % bound. */
    const val INDOOR_DRY_AIR_FACTOR = 1.15

    // ---- Surface evaporation (D117) ----------------------------------------------------
    // FAO-56 chapter 7, dual crop coefficient, https://www.fao.org/4/x0490e/x0490e0c.htm :
    // "Ke = Kr (Kc max - Kcb) <= few Kc max" (eq. 71); "few = min(1 - fc, fw)" (eq. 75), "fc is the
    // average fraction of soil surface covered by vegetation"; stage 1, Kr = 1, at "the maximum rate
    // limited only by energy availability"; stage 2 "starts when De exceeds REW", with evaporation that
    // "decreases in proportion to the amount of water remaining in the surface soil layer" (eq. 74,
    // Kr = (TEW - De) / (TEW - REW)); after a complete wetting "the depletion De, i ... is zero".

    /**
     * PRIOR (D114 planner): depth of the top layer that evaporates, cm. FAO-56 recommends 0.10-0.15 m for
     * field soils; a pot is shallow and dries from the top, so the planner set 2 cm.
     */
    const val SURFACE_LAYER_DEPTH_CM = 2.0

    /**
     * PRIOR (D120), from FACT: share of the top layer's water a dry-out-fully plant's gritty mix holds.
     * Clemson HGIC, Indoor Cacti, https://hgic.clemson.edu/factsheet/indoor-cacti/ : "Their soil must be
     * very well-drained."; a mix can be made "by combining equal volumes of peat-based potting soil and very
     * coarse sand or grit." FAO-56 Table 19, https://www.fao.org/4/x0490e/x0490e0c.htm , gives TEW for a
     * 0.10 m layer of 6-12 mm in sand against 16-22 mm in loam: about half. Field weighings (D120): the
     * succulent pot lost far less from its top than the 2 cm layer at the full fraction predicted.
     */
    const val SURFACE_LAYER_SHARE_DRY_OUT_FULLY = 0.5

    /**
     * PRIOR: readily evaporable water as a share of the layer's water (REW / TEW). FAO-56 gives REW as a
     * depth in field layers ("The depth normally ranges from 5 to 12 mm"), not a share of a pot; 0.4 is
     * a starting value.
     */
    const val SURFACE_REW_SHARE = 0.4

    /**
     * PRIOR (D114 planner, range 1-4): stage-1 evaporation from an exposed indoor pot top, mm/day. The
     * planner's sources for this item (Kerschen 2016, Gubb 2018, VT Extension SPES-750) were not re-checked here.
     */
    const val SURFACE_EVAP_INDOOR_MM = 2.0

    /**
     * PRIOR, indoor pots only: the most of the pot top a canopy over it shades (fc in FAO-56 eq. 75 at full
     * cover). Leaves held above a pot leave gaps, and indoors the room air, not the sun, drives evaporation.
     * No measured value found. Field pots P and F (D107, D112), both under a canopy wider than the pot, lost
     * far more on their first days after watering than later, before water stress could slow them; full
     * shading would give them no surface term at all. Outdoors fc is the canopy's geometric cover (see
     * [WaterBalance.exposedShare]).
     */
    const val SURFACE_CANOPY_SHADE_MAX = 0.5

    /**
     * PRIOR, from FACT (FAO-56 eq. 72, same page): "Kc max represents an upper limit on the evaporation
     * and transpiration from any cropped surface"; "A value of 1.2 instead of 1 is used for Kc max in
     * Equation 72 because of the effect of increased aerodynamic roughness"; it "ranges from about 1.05 to
     * 1.30". The wind, humidity and height correction is left out (no such input here), and the value is
     * applied to a pot top. Outdoor pots only.
     */
    const val SURFACE_KC_MAX = 1.2

    // ---- Dry fraction by water strategy ---------------------------------------------------

    /** PRIOR. Also the water-stress threshold p (FAO-56 eq. 84), see WaterBalance.stepDepletion. */
    const val DRY_FRACTION_DRY_OUT_FULLY = 0.95
    const val DRY_FRACTION_DRY_TOP_PART = 0.6
    const val DRY_FRACTION_EVENLY_MOIST = 0.4
    const val DRY_FRACTION_CONIFER_IN_POT = 0.5

    /**
     * PRIOR: no value given in the brief; wetter than evenly moist. Not below the top of the
     * "too wet" answer band (0.3), or check-in answers could never show the plant had dried.
     */
    const val DRY_FRACTION_WET_FEET = 0.3

    /** PRIOR: epiphytes are soaked and left to dry, like dry-top-part plants. */
    const val DRY_FRACTION_EPIPHYTE_SOAK = 0.6

    // ---- Winter and alert rules ---------------------------------------------------------

    /** PRIOR: never "water now" when the coming night's minimum is at or below this. */
    const val FROST_HOLD_MIN_C = 1.0

    /**
     * PRIOR, from in-ground guidance (Colorado State Extension,
     * https://extension.colostate.edu/topic-areas/yard-garden/fall-and-winter-watering-7-211):
     * winter soil checks only when the air is above about 4-5 degC.
     */
    const val WINTER_WINDOW_MIN_AIR_C = 4.5

    /** PRIOR: winter rules apply while the mean of the last 7 days is below this. */
    const val WINTER_MODE_MEAN_C = 5.0
    const val WINTER_MODE_WINDOW_DAYS = 7

    /**
     * PRIOR (UMass Extension,
     * https://www.umass.edu/agriculture-food-environment/greenhouse-floriculture/fact-sheets/overwintering-container-grown-ornamentals):
     * in a dry spell, check soil about every two weeks regardless of the balance.
     */
    const val WINTER_FLOOR_DAYS = 14

    /**
     * FACT: -5 degC is the level a UK nursery body treats as serious for container roots (AHDB,
     * https://archive.ahdb.org.uk/knowledge-library/causes-of-winter-injury-in-container-grown-nursery-stock).
     * PRIOR: -10 degC for a strong alert. Nothing specific to Chamaecyparis was found.
     */
    const val ROOT_FREEZE_CAUTION_C = -5.0
    const val ROOT_FREEZE_STRONG_C = -10.0

    /**
     * PRIOR: a frost alert for tender and frost-free plants at or below this forecast minimum. The forecast is
     * air temperature at 2 m; on clear, still nights leaves and pots cool below the air, so frost can reach a
     * plant while the forecast minimum is still a little above 0 degC. A missed frost kills a tender plant; a
     * spurious alert costs a tap.
     */
    const val FROST_ALERT_C = 2.0

    /** PRIOR: small pots and exposed places get alerts this many degrees earlier. */
    const val ROOT_FREEZE_STRICTER_BY_C = 2.0
    const val SMALL_POT_LITRES = 10.0

    /** PRIOR: "prolonged rain" for the waterlogging caution. */
    const val WATERLOGGING_WET_DAYS = 3

    /** PRIOR: hold "water now" when rain expected tomorrow would refill at least this share of the deficit. */
    const val RAIN_HOLD_SHARE = 0.5

    /** PRIOR. */
    const val HEAT_ALERT_MAX_C = 32.0
    const val HEAVY_RAIN_ALERT_MM = 20.0
    const val WIND_ALERT_MEAN_MS = 10.0

    /** PRIOR: wind alert threshold for plants whose care data says they need shelter from wind. */
    const val WIND_ALERT_SENSITIVE_MEAN_MS = 7.0

    // ---- Learning -----------------------------------------------------------------------

    /** PRIOR: start at K = 1 with standard deviation 0.5 in log units; clamp K to 0.1-3. */
    const val LOGK_INITIAL_MEAN = 0.0
    const val LOGK_INITIAL_SD = 0.5

    /** PRIOR: slow indoor pots weighed at about an eighth of the model's use; 0.3 held them far above (D96). */
    const val K_MIN = 0.1

    /**
     * PRIOR: learned use tops out at 3x the reference. Indoor plants left to dry scale this clamp by
     * [INDOOR_DRYING_SHARE] / [INDOOR_DRYING_USE_SHARE] (`WaterBalance.kMax`), so their ceiling stays at
     * 3 x [INDOOR_DRYING_SHARE] = 1.5x the reference rather than 3 x 0.35 = 1.05x (D127).
     */
    const val K_MAX = 3.0

    /** PRIOR: observation noise, 0.4-0.5 log units. The lower value is used where "too wet" must act faster. */
    const val OBSERVATION_SD = 0.5
    const val OBSERVATION_SD_FAST = 0.4

    /**
     * PRIOR: daily process noise variance on logK. 0.0001 a day lets a year without answers raise
     * the standard deviation by about 0.19 log units; plants change slowly unless moved or repotted,
     * which add their own variance.
     */
    const val PROCESS_VARIANCE_PER_DAY = 0.0001

    /** PRIOR: variance added after a repot or a move. */
    const val VARIANCE_BUMP_CHANGE = 0.10

    /** PRIOR: variance added after this many consecutive gap-filled weather days. */
    const val VARIANCE_BUMP_WEATHER_GAP = 0.05
    const val WEATHER_GAP_DAYS = 3

    /** PRIOR: variance added for an answer further than this many standard deviations from the prediction. */
    const val VARIANCE_BUMP_SURPRISE = 0.05
    const val SURPRISE_SD = 2.0

    /** PRIOR: smallest predicted depletion used when comparing with an answer, to keep the log finite. */
    const val MIN_PREDICTED_DEPLETION = 0.05

    /** PRIOR: check-in answer bands, as depletion. */
    const val BAND_TOO_WET_MAX = 0.3
    const val BAND_OK_MAX = 0.7
    const val BAND_DRY_MAX = 0.95

    /** PRIOR: below this standard deviation of logK, the engine says "water now" instead of "check the soil". */
    const val CONFIDENT_SD = 0.2

    // ---- Baseline model ---------------------------------------------------------------
    // From ahaverty/plants (MIT licence), https://github.com/ahaverty/plants, plants/schedule.py.

    /** Monthly weight between the winter (0) and summer (1) interval, January first. */
    val BASELINE_SEASON_WEIGHT = doubleArrayOf(0.0, 0.0, 0.25, 0.5, 0.8, 1.0, 1.0, 1.0, 0.6, 0.35, 0.1, 0.0)
    const val BASELINE_POT_SMALL = 0.85
    const val BASELINE_POT_MEDIUM = 1.0
    const val BASELINE_POT_LARGE = 1.2
    const val BASELINE_LIGHT_LOW = 1.15
    const val BASELINE_LIGHT_MEDIUM = 1.0
    const val BASELINE_LIGHT_BRIGHT = 0.9
    const val BASELINE_WINTER_MULTIPLE = 3.0
    const val BASELINE_RAIN_MM = 4.0
    const val BASELINE_FROST_C = 1.0
    const val BASELINE_SKIP_FRACTION = 0.35
    const val BASELINE_SKIP_MIN_DAYS = 2

    /** PRIOR: pot-size classes for the baseline multipliers, litres. */
    const val BASELINE_SMALL_POT_MAX_L = 2.0
    const val BASELINE_LARGE_POT_MIN_L = 10.0

    /**
     * PRIOR: the longest baseline summer interval, days, and the guard for stepping the engine to it.
     * A bucket that takes longer than a year to reach the dry fraction is not drying.
     */
    const val BASELINE_MAX_INTERVAL_DAYS = 365
}
