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
     */
    const val INDOOR_DRYING_SHARE = 0.5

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

    /** PRIOR: depletion after a watering where the person did not see water run out. */
    const val PARTIAL_WATERING_DEPLETION = 0.2

    /**
     * PRIOR (D120), from FACT for the form: FAO-56 chapter 8, https://www.fao.org/4/x0490e/x0490e0e.htm :
     * "Following heavy rain or irrigation, the soil water content in the root zone might exceed field
     * capacity", and "the total amount of water above field capacity is assumed to be lost the same day by
     * deep percolation". A pot drains more slowly than that: field weighings (D120) of drained pots kept
     * evenly moist or outdoors showed 0.10-0.20 of their volume above the settled full weight after the
     * drained watering, gone over 1-4 days; 0.15 is the middle. Share of the substrate volume. It is not
     * plant-available storage, so the bucket's capacity and the dose ignore it.
     */
    const val EXCESS_WATER_SHARE = 0.15

    /**
     * PRIOR (D120): share of the excess that drains or evaporates in a day with no demand on it. It drains at
     * the matching steady rate while it meets the day's use and evaporation. Field weighings (D120): most of it
     * went in the first day, nearly all by the third.
     */
    const val EXCESS_DRAIN_PER_DAY = 0.5

    /** PRIOR (D120): an excess below this, ml, is gone. A gram scale cannot see it. */
    const val EXCESS_GONE_ML = 1.0

    /**
     * FACT points, PRIOR mapping (D120): how sharply the excess a drained watering leaves falls as the pot dries.
     * Schulker, Jackson, Fonteno, Heitman and Albano (2020), "Comparison of Water Capture Efficiency through Two
     * Irrigation Techniques of Three Common Greenhouse Soilless Substrate Components", Agronomy 10:1389, Table 2:
     * surface-irrigated peat took up 17.8 %, 21.1 % and 67.6 % by volume in its first irrigation from 33 %, 50 %
     * and 67 % initial moisture, so 0.263, 0.312 and 1 of the moist figure; Fields, Fonteno and Jackson (2014),
     * HortScience 49(3):336-342: "initial moisture was the predominant effect". Water the mix does not take up
     * runs out of the holes and leaves no excess either. The share taken up at depletion d is
     * w + (1 - w)(1 - d)^n, with w = [EXCESS_SHARE_WHEN_DRY]; n = 3.92 puts it through all three points, 3.9
     * is that rounded. The PRIOR is the mapping: the paper's wettest level is a full pot (d = 0), its driest a pot with
     * no available water left (d = 1), linear between.
     */
    const val EXCESS_DRYING_EXPONENT = 3.9

    /** FACT (Schulker et al. 2020, Table 2, see [EXCESS_DRYING_EXPONENT]): share of the excess left at depletion 1. */
    const val EXCESS_SHARE_WHEN_DRY = 17.8 / 67.6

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

    /** PRIOR: indoor temperature effect, per degC from the reference, bounded at +/-20 %. */
    const val INDOOR_TEMP_REFERENCE_C = 21.0
    const val INDOOR_TEMP_EFFECT_PER_C = 0.03
    const val INDOOR_TERM_BOUND = 0.20

    /**
     * PRIOR (owner decision D114): typical temperatures of an indoor spot's warmth picks. "Warm", a normal heated room,
     * is [INDOOR_TEMP_REFERENCE_C]; a cool spot by a window or behind a curtain, an unheated room, and a spot by a heater.
     */
    const val ROOM_TEMP_COOL_SPOT_C = 17.0
    const val ROOM_TEMP_COLD_ROOM_C = 14.0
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
     * depth for field layers ("The depth normally ranges from 5 to 12 mm"), not a share for a pot; 0.4 is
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
}
