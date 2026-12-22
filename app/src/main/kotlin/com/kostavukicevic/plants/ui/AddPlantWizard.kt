// SPDX-License-Identifier: GPL-3.0-only
package com.kostavukicevic.plants.ui

import android.Manifest
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kostavukicevic.plants.Graph
import com.kostavukicevic.plants.R
import com.kostavukicevic.plants.Texts
import com.kostavukicevic.plants.caredb.CareDb
import com.kostavukicevic.plants.caredb.CareGroups
import com.kostavukicevic.plants.caredb.CommonName
import com.kostavukicevic.plants.caredb.hintFor
import com.kostavukicevic.plants.data.PlaceEntity
import com.kostavukicevic.plants.data.PlantEntity
import com.kostavukicevic.plants.data.Planner
import com.kostavukicevic.plants.data.Warmth
import com.kostavukicevic.plants.engine.LightClass
import com.kostavukicevic.plants.engine.RainExposure
import com.kostavukicevic.plants.engine.WindExposure
import com.kostavukicevic.plants.ui.theme.Overgrown
import com.kostavukicevic.plants.ui.theme.Radius
import com.kostavukicevic.plants.ui.theme.Spacing
import com.kostavukicevic.plants.ui.theme.StateBlock
import com.kostavukicevic.plants.ui.theme.Type
import com.kostavukicevic.plants.voicedPlural
import com.kostavukicevic.plants.weather.PlaceMatch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.roundToInt
import kotlin.math.roundToLong

// ---- Pot geometry (docs/DECISIONS.md D38) -----------------------------------------------
// The pot is a frustum: top width W, base width POT_BASE_TO_TOP * W, height as entered or (ratio for the shape) * W.
// Geometry, not care data, so these live here rather than in the engine's Coefficients.

/** Base diameter over top diameter of a usual tapered pot. */
internal const val POT_BASE_TO_TOP = 0.75

/** Height over top width: a bowl or pan. */
internal const val SHALLOW_HEIGHT_TO_WIDTH = 0.5

/** Height over top width: a usual nursery or flower pot, slightly lower than it is wide. */
internal const val STANDARD_HEIGHT_TO_WIDTH = 0.9

/** Height over top width: a long-tom or orchid-style tall pot. */
internal const val TALL_HEIGHT_TO_WIDTH = 1.5

/** Largest width the wizard takes, for the pot and for the plant; also the largest pot height. */
internal const val MAX_WIDTH_CM = 300.0

internal fun heightToWidth(shape: String): Double = when (shape) {
    "SHALLOW" -> SHALLOW_HEIGHT_TO_WIDTH
    "TALL" -> TALL_HEIGHT_TO_WIDTH
    else -> STANDARD_HEIGHT_TO_WIDTH
}

/** The shape whose height over width is nearest [heightCm] over [widthCm]; Standard without both. */
internal fun nearestShape(heightCm: Double?, widthCm: Double?): String =
    if (heightCm == null || widthCm == null) {
        "STANDARD"
    } else {
        listOf("SHALLOW", "STANDARD", "TALL").minBy { abs(heightToWidth(it) - heightCm / widthCm) }
    }

private const val FRUSTUM_FACTOR = 1 + POT_BASE_TO_TOP + POT_BASE_TO_TOP * POT_BASE_TO_TOP

/** Litres held by a pot [widthCm] across the top, of [shape]. */
internal fun potVolumeL(widthCm: Double, shape: String): Double =
    PI * heightToWidth(shape) * widthCm * widthCm * widthCm * FRUSTUM_FACTOR / 12 / 1000

/** Litres held by a pot [widthCm] across the top and [heightCm] tall. */
internal fun potVolumeL(widthCm: Double, heightCm: Double): Double =
    PI * heightCm * widthCm * widthCm * FRUSTUM_FACTOR / 12 / 1000

/** The top width that gives [volumeL] for [shape]: the inverse of [potVolumeL]. */
internal fun potWidthCm(volumeL: Double, shape: String): Double =
    cbrt(volumeL * 1000 * 12 / (PI * heightToWidth(shape) * FRUSTUM_FACTOR))

/** Share of the shape's height within which a stored height counts as the shape's, not one typed in. */
private const val HEIGHT_MATCH = 1e-6

/** A width the wizard accepts: above 0 and at most [MAX_WIDTH_CM]. */
internal fun width(s: String): Double? = positive(s)?.takeIf { it <= MAX_WIDTH_CM }

/**
 * One decimal, without a trailing ".0", with [locale]'s decimal separator. The default, a dot, is the style [positive]
 * reads back; the screen passes the app's locale for a number that is only shown.
 */
internal fun oneDecimal(x: Double, locale: Locale = Locale.ROOT): String {
    val tenths = (x * 10).roundToLong()
    return if (tenths % 10 == 0L) (tenths / 10).toString() else String.format(locale, "%.1f", tenths / 10.0)
}

/** The species' first common name in [language], else its first English one, else its accepted name. */
internal fun commonName(names: Map<String, List<CommonName>>, accepted: String, language: String): String =
    names[language]?.firstOrNull()?.name ?: names["en"]?.firstOrNull()?.name ?: accepted

/** Significant digits a stored number is shown with: enough to give back what was typed, few enough to drop float noise. */
private const val STORED_DIGITS = 6

/** A stored number as the fields show it, so 0.25 stays 0.25 and 13.999999999999998 reads 14. */
internal fun plain(x: Double): String = BigDecimal(x).round(MathContext(STORED_DIGITS)).stripTrailingZeros().toPlainString()

/** A stored volume within this share of the computed one counts as computed, so it is not shown as an override. */
private const val VOLUME_MATCH = 0.01

/**
 * The pot step's width, height and litres fields for a stored plant. The height is blank when it is the shape's,
 * and the litres are blank when they follow from the width and height.
 */
internal fun storedPot(p: PlantEntity): Triple<String, String, String> {
    // Plants saved without a stored width have the height the wizard computed from the shape, which gives the width
    // back; older plants only have a volume.
    val wCm = p.potWidthCm ?: p.potHeightCm?.let { it / heightToWidth(p.potShape) } ?: potWidthCm(p.potVolumeL, p.potShape)
    val typed = p.potHeightCm?.takeIf { p.potWidthCm != null && abs(it - wCm * heightToWidth(p.potShape)) > it * HEIGHT_MATCH }
    val w = plain(wCm)
    val h = typed?.let(::plain).orEmpty()
    val computed = width(w)?.let { if (typed == null) potVolumeL(it, p.potShape) else width(h)?.let { hCm -> potVolumeL(it, hCm) } }
    val matches = computed != null && abs(computed - p.potVolumeL) <= p.potVolumeL * VOLUME_MATCH
    return Triple(w, h, if (matches) "" else plain(p.potVolumeL))
}

// ---- Answers ------------------------------------------------------------------------------

/**
 * The add-plant picker's looks, one per archetype (D118), shown in an indoor and an outdoor group in this order.
 * Leafy herb is in both: parsley or basil grows on a windowsill as well as on a balcony.
 */
enum class Look(val glyph: GlyphKind?, val archetype: String?, @StringRes val label: Int, val indoor: Boolean, val outdoor: Boolean) {
    Succulent(GlyphKind.Succulent, "indoor-succulent", R.string.look_succulent, indoor = true, outdoor = false),
    Leafy(GlyphKind.Leafy, "indoor-tropical-foliage", R.string.look_leafy, indoor = true, outdoor = false),
    Fern(GlyphKind.Fern, "indoor-moisture-loving", R.string.look_fern, indoor = true, outdoor = false),
    Orchid(GlyphKind.Orchid, "indoor-epiphytic-orchid", R.string.look_orchid, indoor = true, outdoor = false),
    Flowers(GlyphKind.Flower, "outdoor-annual-bedding", R.string.look_flowers, indoor = false, outdoor = true),
    Geranium(GlyphKind.Geranium, "outdoor-tender-perennial", R.string.look_geranium, indoor = false, outdoor = true),
    Vegetable(GlyphKind.Fruit, "outdoor-fruiting-vegetable", R.string.look_vegetable, indoor = false, outdoor = true),
    Herb(GlyphKind.Herb, "outdoor-leafy-herb", R.string.look_herb, indoor = true, outdoor = true),
    WoodyHerb(GlyphKind.Sprig, "outdoor-mediterranean-shrub", R.string.look_woody_herb, indoor = false, outdoor = true),
    Shrub(GlyphKind.Shrub, "outdoor-hardy-flowering-shrub", R.string.look_shrub, indoor = false, outdoor = true),
    Perennial(GlyphKind.Perennial, "outdoor-hardy-herbaceous-perennial", R.string.look_perennial, indoor = false, outdoor = true),
    Citrus(GlyphKind.Tree, "outdoor-tender-evergreen", R.string.look_citrus, indoor = false, outdoor = true),
    Conifer(GlyphKind.Conifer, "hardy-potted-conifer", R.string.look_conifer, indoor = false, outdoor = true),
    /** No archetype: the plant gets the general rules a name-only plant gets, and says so. */
    Other(null, null, R.string.look_other, indoor = true, outdoor = true),
}

/** What a wizard question starts on, shown selected and marked as the default; the place editor's own defaults are its own. */
private const val DEFAULT_RAIN = "PARTIAL"
private const val DEFAULT_WIND = "NORMAL"
private const val DEFAULT_LIGHT = "MEDIUM"

/** The pot-material entry for concrete, fabric and wood: saved as its own value so the edit screen reopens it, and the engine treats it like unglazed terracotta. */
internal const val POROUS = "POROUS"

/** The pot-material answers, in the order the wizard lists them. */
internal val materialChoices = listOf("PLASTIC", "GLAZED_CERAMIC", "UNGLAZED_TERRACOTTA", POROUS)

@StringRes
internal fun materialLabel(choice: String) = when (choice) {
    "PLASTIC" -> R.string.material_plastic
    "GLAZED_CERAMIC" -> R.string.material_glazed
    "UNGLAZED_TERRACOTTA" -> R.string.material_terracotta
    POROUS -> R.string.material_porous
    else -> error("Unknown pot material $choice")
}

// ---- State --------------------------------------------------------------------------------

/** A new place's name and location: the wizard's answers, and the place editor's. */
internal interface PlaceLocation {
    var placeName: String
    var cityQuery: String
    /** What "Near" shows: the city searched for, or the nearest one to a fix. */
    var cityPicked: String?
    var lat: String
    var lon: String
    /** Whether the coordinate fields are shown (DESIGN 6). */
    var placeAdvanced: Boolean

    /**
     * A location fix: rounded before it is kept, labelled by the nearest city; a typed place name stays. [far] is
     * R.string.wizard_city_far, [pair] R.string.wizard_city_country and [coordinates] R.string.wizard_coordinates.
     * The coordinates keep ASCII digits and a dot: they are the values the coordinate fields read back.
     */
    fun useLocation(
        latitude: Double, longitude: Double, cities: List<City>, far: String,
        pair: String = CITY_COUNTRY, coordinates: String = CITY_COUNTRY,
    ) {
        val la = roundCoordinate(latitude)
        val lo = roundCoordinate(longitude)
        lat = plain(la); lon = plain(lo)
        val near = nearestCity(cities, la, lo)
        cityPicked = near?.let { cityLabel(it, far, pair) } ?: String.format(Locale.ROOT, coordinates, lat, lon)
        // A far city is not a fitting name, so the person names the place then.
        if (placeName.isBlank() && near != null && near.km <= NEAR_KM) placeName = near.city.name
    }

    fun latitude() = lat.replace(',', '.').toDoubleOrNull()?.takeIf { it in -90.0..90.0 }
    fun longitude() = lon.replace(',', '.').toDoubleOrNull()?.takeIf { it in -180.0..180.0 }
}

/** Every answer of the wizard. Saved with the instance state, so rotation and process death keep the step and answers. */
internal class WizardState(acquiredOn: String) : PlaceLocation {
    var step by mutableStateOf(1)
    var loaded by mutableStateOf(false)
    var showErrors by mutableStateOf(false)

    var name by mutableStateOf("")
    var speciesSlug by mutableStateOf<String?>(null)
    var speciesLabel by mutableStateOf<String?>(null)
    var archetype by mutableStateOf<String?>(null)
    var look by mutableStateOf<Look?>(null)
    /** The look group the person chose; null until they choose, when [looksOutdoor] decides. */
    var lookGroupOutdoor by mutableStateOf<Boolean?>(null)

    var outdoor by mutableStateOf<Boolean?>(null)
    var placeId by mutableStateOf<Long?>(null)
    var newPlace by mutableStateOf(false)
    override var placeName by mutableStateOf("")
    override var cityQuery by mutableStateOf("")
    override var cityPicked by mutableStateOf<String?>(null)
    override var lat by mutableStateOf("")
    override var lon by mutableStateOf("")
    override var placeAdvanced by mutableStateOf(false)

    var potWidth by mutableStateOf("")
    /** The width as loaded for an edit. Left as it is, it is accepted even above [MAX_WIDTH_CM], so an older large pot still saves. */
    var storedPotWidth by mutableStateOf<String?>(null)
    /** The typed height; blank while [shape] sets it. */
    var potHeight by mutableStateOf("")
    /** Null once a height is typed: the height is then the person's and no longer follows the width. */
    var shape by mutableStateOf<String?>("STANDARD")
    var material by mutableStateOf("PLASTIC")
    var drainage by mutableStateOf(true)
    var nursery by mutableStateOf(false)
    var canopy by mutableStateOf("")
    /** The plant's width as loaded for an edit. Left as it is, the save keeps whatever width is stored by then (D172). */
    var storedCanopy by mutableStateOf<String?>(null)
    var volumeOverride by mutableStateOf("")
    var potAdvanced by mutableStateOf(false)
    var acquiredOn by mutableStateOf(acquiredOn)

    // Each starts on its default, which is shown selected: nobody is asked "not sure", the default is the answer.
    var rain by mutableStateOf(DEFAULT_RAIN)
    var wind by mutableStateOf(DEFAULT_WIND)
    var light by mutableStateOf(DEFAULT_LIGHT)

    /** Set once the light question has been on screen; until then the default must not trigger the "needs more light" warning. */
    var lightSeen by mutableStateOf(false)
    /** The way the window faces, a WindowFacing name; null is Not sure, which starts selected (D141). */
    var facing by mutableStateOf<String?>(null)
    /** Set when the light check gave a class, which counts as the light confirmed today even if it is unchanged (D141). */
    var lightChecked by mutableStateOf(false)

    /** A new indoor place's answers, which the place editor asks too. */
    var warmth by mutableStateOf(Warmth.WARM.name)
    var dryAir by mutableStateOf(false)

    /** The plant this wizard has written, so a second Save updates it instead of adding another. */
    var savedPlantId by mutableStateOf<Long?>(null)

    /** Every answer, so a change to any of them can be noticed. */
    val answers get() = listOf(
        name, speciesSlug, archetype, look, outdoor, placeId, newPlace, placeName, cityQuery, cityPicked, lat, lon,
        potWidth, potHeight, shape, material, drainage, nursery, canopy, volumeOverride, acquiredOn, rain, wind, light, warmth, dryAir, facing,
    )

    /** The plant goes to a place this wizard creates: chosen, or no place of the kind exists yet. */
    fun creating(places: List<PlaceEntity>) = newPlace || places.none { it.outdoor == outdoor }

    fun pickSpecies(m: CareMatch) {
        speciesSlug = m.slug; speciesLabel = m.label; archetype = m.archetype; look = null; name = m.label
    }

    fun clearSpecies() {
        speciesSlug = null; speciesLabel = null; archetype = null
    }

    fun pickLook(l: Look) {
        look = l; archetype = l.archetype; speciesSlug = null; speciesLabel = null
    }

    /**
     * Shows the outdoor looks or the indoor ones. A picked look that is not in that group is dropped, so the plant
     * never saves a look the screen no longer shows.
     */
    fun pickLookGroup(outdoorLooks: Boolean) {
        lookGroupOutdoor = outdoorLooks
        val l = look ?: return
        if (if (outdoorLooks) !l.outdoor else !l.indoor) {
            look = null; archetype = null
        }
    }

    /**
     * Whether the outdoor looks are shown: the group the person chose, else the group of the picked look when it is
     * in one group only, else outdoors when the plant lives outdoors (back from step 2, or editing), else indoors.
     */
    fun looksOutdoor(): Boolean = lookGroupOutdoor ?: look?.takeIf { it.indoor != it.outdoor }?.outdoor ?: (outdoor == true)

    fun pickKind(out: Boolean) {
        if (outdoor != out) { placeId = null; newPlace = false; rain = DEFAULT_RAIN; wind = DEFAULT_WIND; light = DEFAULT_LIGHT }
        outdoor = out
    }

    /** [plantLight] is the light at the plant's spot: its own when editing, else a guess from its neighbours. */
    fun pickPlace(p: PlaceEntity, plantLight: String?) {
        placeId = p.id; newPlace = false
        rain = p.rainExposure; wind = p.windExposure; light = plantLight ?: DEFAULT_LIGHT
    }

    fun pickNewPlace() {
        newPlace = true; placeId = null; rain = DEFAULT_RAIN; wind = DEFAULT_WIND; light = DEFAULT_LIGHT
    }

    fun potWidthValue(): Double? = if (potWidth == storedPotWidth) positive(potWidth) else width(potWidth)

    /** The typed height, or null when it is blank or out of range. */
    fun potHeightValue(): Double? = width(potHeight)

    /** What the height field shows: the shape's height for the width in whole cm, or the typed height. */
    fun potHeightShown(): String =
        shape?.let { s -> potWidthValue()?.let { (it * heightToWidth(s)).roundToLong().toString() }.orEmpty() } ?: potHeight

    fun pickShape(s: String) {
        shape = s; potHeight = ""
    }

    /** The height shown before the field was cleared; the shape nearest it comes back when the field is left empty. */
    var heightBeforeClear: Double? = null

    /** A typed height replaces the shape. Cleared, the field stays empty while the person is still in it. */
    fun typeHeight(text: String) {
        if (text.isBlank() && potHeightShown().isNotBlank()) heightBeforeClear = width(potHeightShown())
        shape = null; potHeight = text
    }

    /** Leaving the height field empty selects the shape nearest the height it showed before it was cleared. */
    fun leaveHeight() {
        if (shape == null && potHeight.isBlank()) pickShape(nearestShape(heightBeforeClear, potWidthValue()))
    }

    fun computedVolumeL(): Double? = potWidthValue()?.let { w ->
        shape?.let { potVolumeL(w, it) } ?: potHeightValue()?.let { potVolumeL(w, it) }
    }

    fun volumeL(): Double? = if (volumeOverride.isBlank()) computedVolumeL() else positive(volumeOverride)

    fun valid(s: Int, places: List<PlaceEntity>): Boolean = when (s) {
        1 -> name.isNotBlank()
        2 -> outdoor != null && if (creating(places)) {
            placeName.isNotBlank() && latitude() != null && longitude() != null
        } else {
            places.any { it.id == placeId && it.outdoor == outdoor }
        }
        3 -> potWidthValue() != null && (shape != null || potHeightValue() != null) && width(canopy) != null &&
            volumeL() != null && acquiredOn.isNotEmpty()
        else -> true
    }

    companion object {
        val saver: Saver<WizardState, Any> = Saver(
            save = { s ->
                arrayListOf<Any?>(
                    s.step, s.loaded, s.showErrors, s.name, s.speciesSlug, s.speciesLabel, s.archetype, s.look?.ordinal, s.lookGroupOutdoor,
                    s.outdoor, s.placeId, s.newPlace, s.placeName, s.cityQuery, s.cityPicked, s.lat, s.lon, s.placeAdvanced,
                    s.potWidth, s.storedPotWidth, s.potHeight, s.shape, s.material, s.drainage, s.nursery, s.canopy, s.storedCanopy, s.volumeOverride, s.potAdvanced, s.acquiredOn,
                    s.rain, s.wind, s.light, s.warmth, s.dryAir, s.savedPlantId, s.heightBeforeClear, s.lightSeen,
                    s.facing, s.lightChecked,
                )
            },
            restore = { saved ->
                val v = (saved as List<*>).iterator()
                fun int() = v.next() as Int
                fun bool() = v.next() as Boolean
                fun str() = v.next() as String
                fun strOrNull() = v.next() as String?
                WizardState("").apply {
                    step = int(); loaded = bool(); showErrors = bool(); name = str(); speciesSlug = strOrNull(); speciesLabel = strOrNull()
                    archetype = strOrNull(); look = (v.next() as Int?)?.let(Look.entries::get); lookGroupOutdoor = v.next() as Boolean?
                    outdoor = v.next() as Boolean?; placeId = v.next() as Long?; newPlace = bool(); placeName = str(); cityQuery = str()
                    cityPicked = strOrNull(); lat = str(); lon = str(); placeAdvanced = bool()
                    potWidth = str(); storedPotWidth = strOrNull(); potHeight = str(); shape = strOrNull(); material = str(); drainage = bool(); nursery = bool(); canopy = str()
                    storedCanopy = strOrNull(); volumeOverride = str(); potAdvanced = bool(); acquiredOn = str()
                    rain = str(); wind = str(); light = str(); warmth = str(); dryAir = bool(); savedPlantId = v.next() as Long?
                    heightBeforeClear = v.next() as Double?
                    lightSeen = bool()
                    facing = strOrNull(); lightChecked = bool()
                    // The field is not focused after a restore, so a cleared height counts as left.
                    leaveHeight()
                }
            },
        )
    }
}

private const val STEPS = 4

/**
 * Adding a plant, or editing one ([plantId]), in four steps: what plant, where, the pot, sun and rain.
 * [careDb] is the shipped care database; tests pass their own.
 */
@Composable
fun AddPlantWizard(plantId: Long?, onDone: () -> Unit, careDb: CareDb? = rememberGraph().careDb) {
    val g = rememberGraph()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val places by g.garden.places.collectAsState(null)
    val plants by g.garden.plants.collectAsState(emptyList())
    val st = rememberSaveable(saver = WizardState.saver) { WizardState(g.garden.today().toString()) }
    var saving by remember { mutableStateOf(false) }
    // The step and answers a save failed on: the message shows only while they are unchanged. Taken after the failure,
    // so answers the save itself wrote (a new place's id) do not count as the user's change.
    var failedOn by remember { mutableStateOf<Pair<Int, List<Any?>>?>(null) }
    val saveFailed = failedOn != null && failedOn == (st.step to st.answers)
    var missing by remember { mutableStateOf(false) }

    val language = LocalConfiguration.current.locales[0].language
    LaunchedEffect(plantId) {
        if (plantId == null || st.loaded) return@LaunchedEffect
        val p = g.garden.plant(plantId)
        if (p == null) { missing = true; return@LaunchedEffect }
        val place = g.garden.place(p.placeId)
        st.name = p.name; st.speciesSlug = p.speciesSlug; st.archetype = p.archetypeId
        st.speciesLabel = p.speciesSlug?.let { careDb?.species(it) }?.let { commonName(it.commonNames, it.taxon.acceptedName, language) }
            // A species this build's database lacks keeps its stored name rather than searching again.
            ?: p.speciesSlug?.let { p.name }
        // Other has no archetype, so a plant saved with only a name cannot be told from one picked as Other: neither reopens with a look selected.
        if (p.speciesSlug == null) st.look = Look.entries.firstOrNull { it.archetype != null && it.archetype == p.archetypeId }
        if (place != null) { st.outdoor = place.outdoor; st.pickPlace(place, p.lightClass) }
        st.facing = p.windowFacing
        st.material = p.potMaterial; st.drainage = p.drainageHoles; st.nursery = p.inNurseryPot
        st.canopy = plain(p.canopyWidthCm); st.storedCanopy = st.canopy; st.acquiredOn = p.acquiredOn
        val (w, h, litres) = storedPot(p)
        // A stored height that is not the shape's was typed, so no shape is selected.
        st.shape = p.potShape.takeIf { h.isEmpty() }
        st.potWidth = w; st.storedPotWidth = w; st.potHeight = h; st.volumeOverride = litres; st.potAdvanced = litres.isNotEmpty()
        st.loaded = true
    }
    if (missing) { MissingPlant(onDone); return }

    val known = places ?: emptyList()
    fun back() {
        st.leaveHeight()
        if (st.step > 1) { st.step--; st.showErrors = false } else onDone()
    }
    BackHandler(enabled = st.step > 1 && LocalScreenIsTop.current) { back() }

    fun save() {
        // A second tap can land before the disabled button is drawn.
        if (saving) return
        st.leaveHeight()
        val firstBad = (1..STEPS).firstOrNull { !st.valid(it, known) }
        if (firstBad != null) { st.step = firstBad; st.showErrors = true; return }
        saving = true
        failedOn = null
        scope.launch {
            try {
                // The save outlives the wizard; only closing it waits on it here.
                g.outlive {
                    val newOutdoorPlace = savePlantAndPlace(g, st, plantId, known)
                    if (plantId == null) Onboarding.plantAdded(context)
                    g.scheduler.reschedule(); g.changed()
                    // A new outdoor place has no forecast yet, as in EditPlaceScreen. Launched, not awaited, so the
                    // wizard closes without waiting for it and leaving the wizard first does not stop it.
                    if (newOutdoorPlace) g.scope.launch { refreshAfterSave(g) }
                }
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A database failure; the answers stay, so Save can be tried again.
                android.util.Log.w("Overgrown", "wizard save failed", e)
                failedOn = st.step to st.answers
            } finally {
                saving = false
            }
        }
    }

    Scaffold(
        containerColor = Overgrown.colors.ground,
        topBar = { WizardTop(st.step, ::back) },
        bottomBar = {
            WizardBottom(
                step = st.step,
                outdoor = st.outdoor == true,
                editing = plantId != null,
                enabled = !saving && (plantId == null || st.loaded) && places != null,
                onNext = { st.leaveHeight(); if (st.valid(st.step, known)) { st.step++; st.showErrors = false } else st.showErrors = true },
                onSave = ::save,
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.screen, vertical = Spacing.grid * 3),
            verticalArrangement = Arrangement.spacedBy(Spacing.grid * 4),
        ) {
            when (st.step) {
                1 -> PlantStep(st, careDb)
                2 -> WhereStep(st, known, plants, plantId, careDb)
                3 -> PotStep(st)
                else -> ExposureStep(st, known, plants, plantId, careDb)
            }
            if (st.showErrors && !st.valid(st.step, known)) ErrorText(stringResource(R.string.wizard_fix_above))
            if (saveFailed) ErrorText(stringResource(R.string.wizard_save_failed))
        }
    }
}

private suspend fun refreshAfterSave(g: Graph) {
    // A thrown fetch is already marked failed; only keep it from ending the app.
    try {
        g.refreshWeather(foreground = true)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        android.util.Log.w("Overgrown", "weather refresh failed", e)
    }
    g.scheduler.reschedule()
    g.changed()
}

/** Writes the answers; true when it created an outdoor place. */
private suspend fun savePlantAndPlace(g: Graph, st: WizardState, plantId: Long?, places: List<PlaceEntity>): Boolean {
    val outdoor = st.outdoor == true
    val rain = st.rain
    val wind = st.wind
    val creating = st.creating(places)
    // save() checked every step before calling this, so none of these returns is taken.
    val volume = st.volumeL() ?: return false
    val potWidth = st.potWidthValue() ?: return false
    val canopy = width(st.canopy) ?: return false
    val placeId = if (creating) {
        val lat = st.latitude() ?: return false
        val lon = st.longitude() ?: return false
        g.garden.savePlace(
            PlaceEntity(
                name = st.placeName.trim(), outdoor = outdoor, latitude = lat, longitude = lon,
                rainExposure = if (outdoor) rain else "OPEN", windExposure = if (outdoor) wind else "NORMAL",
                warmth = if (outdoor) Warmth.WARM.name else st.warmth, dryAir = !outdoor && st.dryAir,
            ),
        ).also {
            // From here on the wizard points at the place it made, so a second Save does not make another.
            st.placeId = it; st.newPlace = false
        }
    } else {
        val p = places.first { it.id == st.placeId }
        // Indoors the wizard changes nothing on the place: the light is the plant's own.
        if (p.outdoor) p.copy(rainExposure = rain, windExposure = wind).let { if (it != p) g.garden.savePlace(it) }
        p.id
    }
    val stored = (plantId ?: st.savedPlantId)?.let { g.garden.plant(it) }
    val base = stored ?: PlantEntity(name = "", placeId = placeId, canopyWidthCm = canopy, potVolumeL = volume, acquiredOn = st.acquiredOn)
    // Fields showing what was stored keep the stored number: rounding for display must not rewrite it.
    val potKept = stored != null && storedPot(stored).let { shown ->
        shown == Triple(st.potWidth, st.potHeight, st.volumeOverride) && st.shape == stored.potShape.takeIf { shown.second.isEmpty() }
    }
    // A typed height is stored with the shape nearest it, as every plant has a shape.
    val shape = st.shape ?: nearestShape(st.potHeightValue(), potWidth)
    st.savedPlantId = g.garden.savePlant(
        base.copy(
            name = st.name.trim(), placeId = placeId, speciesSlug = st.speciesSlug, archetypeId = st.archetype,
            canopyWidthCm = canopy,
            potVolumeL = if (potKept) base.potVolumeL else volume,
            potHeightCm = if (potKept) base.potHeightCm else st.potHeightValue() ?: (potWidth * heightToWidth(shape)),
            potWidthCm = if (potKept) base.potWidthCm else potWidth,
            potShape = if (potKept) base.potShape else shape, potMaterial = st.material, drainageHoles = st.drainage, inNurseryPot = st.nursery,
            acquiredOn = st.acquiredOn,
            // Outdoors the light is the one asked when it was last brought in (D136), kept for the next time.
            lightClass = if (outdoor) base.lightClass else st.light,
            // A stored lux wins over the class in WaterBalance, so a changed class clears it (D28).
            lux = if (!outdoor && st.light == base.lightClass) base.lux else null,
            // Outdoors, like the light, the window asked when it was last brought in.
            windowFacing = if (outdoor) base.windowFacing else st.facing,
        ),
        confirmedLight = !outdoor && st.lightChecked,
        keepWidth = st.canopy == st.storedCanopy,
    )
    // Stored now, so if a later step fails and Save is tried again, only another change counts as typed.
    st.storedCanopy = st.canopy
    return creating && outdoor
}

// ---- Frame --------------------------------------------------------------------------------

/** The plant to edit is gone, deleted elsewhere: say so, and the only button leaves. */
@Composable
private fun MissingPlant(onDone: () -> Unit) {
    val c = Overgrown.colors
    BackHandler(enabled = LocalScreenIsTop.current, onBack = onDone)
    Column(
        Modifier.fillMaxSize().background(c.ground).statusBarsPadding().navigationBarsPadding().padding(Spacing.screen),
        verticalArrangement = Arrangement.spacedBy(Spacing.grid * 4),
    ) {
        Text(stringResource(R.string.wizard_plant_missing), style = Type.body, color = c.ink)
        Button(onClick = onDone, modifier = Modifier.heightIn(min = Spacing.minTouchTarget), shape = RoundedCornerShape(Radius.button)) {
            Text(stringResource(R.string.back), style = Type.label)
        }
    }
}

@Composable
private fun WizardTop(step: Int, onBack: () -> Unit) {
    val c = Overgrown.colors
    val description = stringResource(R.string.wizard_progress_description, step, STEPS)
    Row(
        Modifier.fillMaxWidth().background(c.ground).statusBarsPadding()
            .padding(top = Spacing.grid * 2, start = Spacing.screen, end = Spacing.screen),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.grid * 2),
    ) {
        TextAction(stringResource(R.string.back), onBack, color = c.ink)
        Row(
            Modifier.weight(1f).clearAndSetSemantics { contentDescription = description },
            horizontalArrangement = Arrangement.spacedBy(Spacing.grid + 2.dp),
        ) {
            for (i in 1..STEPS) {
                Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(Radius.barNarrow)).background(if (i <= step) c.ink else c.surface))
            }
        }
        Text(stringResource(R.string.wizard_progress, step, STEPS), Modifier.clearAndSetSemantics { }, style = Type.secondary, color = c.ink)
    }
}

@Composable
private fun WizardBottom(step: Int, editing: Boolean, outdoor: Boolean, enabled: Boolean, onNext: () -> Unit, onSave: () -> Unit) {
    val c = Overgrown.colors
    val primary = ButtonDefaults.buttonColors(containerColor = c.ink, contentColor = c.onInk)
    Row(
        Modifier.fillMaxWidth().background(c.ground).navigationBarsPadding()
            .padding(start = Spacing.screen, end = Spacing.screen, top = Spacing.grid * 3, bottom = Spacing.grid * 5),
        horizontalArrangement = Arrangement.spacedBy(Spacing.cardGap),
    ) {
        val next = when (step) {
            1 -> R.string.wizard_next_where
            2 -> R.string.wizard_next_pot
            3 -> if (outdoor) R.string.wizard_next_weather else R.string.wizard_next_light
            else -> null
        }
        if (editing && next != null) {
            OutlinedButton(onClick = onSave, enabled = enabled, modifier = Modifier.heightIn(min = Spacing.buttonHeight), shape = RoundedCornerShape(Radius.button)) {
                Text(stringResource(R.string.save), style = Type.label, color = c.ink)
            }
        }
        // A new button per step, so the last step's press does not carry over onto the next one.
        key(step) {
            Button(
                onClick = if (next == null) onSave else onNext,
                enabled = enabled,
                shape = RoundedCornerShape(Radius.button),
                colors = primary,
                modifier = Modifier.weight(1f).heightIn(min = Spacing.buttonHeight),
            ) { Text(stringResource(next ?: R.string.save), style = Type.label) }
        }
    }
}

// ---- Step 1: what plant -------------------------------------------------------------------

@Composable
private fun PlantStep(st: WizardState, db: CareDb?) {
    val c = Overgrown.colors
    Title(stringResource(R.string.wizard_plant_title))
    val noName = st.showErrors && st.name.isBlank()
    OutlinedTextField(
        st.name, { st.name = it },
        label = { Text(stringResource(R.string.wizard_name)) },
        isError = noName,
        supportingText = if (noName) ({ Text(stringResource(R.string.wizard_name_needed)) }) else null,
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    val picked = st.speciesLabel
    if (picked != null) {
        // The picked result stands as the choice, so editing the name above does not search again.
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(StateBlock.Moss.fill)
                .padding(start = Spacing.cardPadding, top = Spacing.grid * 2, bottom = Spacing.grid * 2, end = Spacing.cardPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Glyph(glyphFor(st.archetype), StateBlock.Moss.text, null, size = 32.dp)
            Text(picked, Modifier.weight(1f).padding(horizontal = Spacing.grid * 3), style = Type.label, color = StateBlock.Moss.text)
            val change = stringResource(R.string.wizard_change_named, picked)
            TextAction(stringResource(R.string.wizard_change), st::clearSpecies, Modifier.semantics { contentDescription = change }, flush = Flush.End, color = StateBlock.Moss.text)
        }
    } else if (st.name.trim().length >= 2) {
        val matches = remember(db, st.name) { searchCare(db, st.name) }
        val unsupported = remember(st.name) { unsupportedFor(st.name) }
        if (matches.isEmpty() && unsupported.isEmpty()) {
            Text(stringResource(R.string.wizard_no_match), style = Type.secondary, color = c.muted)
        }
        // Said beside any real hits, never instead of them; the wizard goes on as for any name.
        for (u in unsupported) Text(stringResource(unsupportedLine(u)), style = Type.secondary, color = c.ink)
        val shared = remember(matches) { sharedNames(matches, st.name) }
        for ((sharedName, group) in shared) {
            // The typed spelling when it is the whole name, so the line repeats what the person wrote.
            val name = st.name.trim().takeIf { sameName(it, sharedName) } ?: sharedName
            Text(voicedPlural(R.plurals.wizard_shared_name, group.size, group.size, name), style = Type.secondary, color = c.ink)
        }
        val language = LocalConfiguration.current.locales[0].language
        for (m in matches) {
            val sharedName = shared.firstOrNull { (_, g) -> m in g }?.first
            // One line tells a plant from others of its name: the hint where the data has one, else the accepted name.
            val hint = m.tellApart.hintFor(language)?.takeIf { sharedName != null }
            val detail = m.detail.takeIf { hint == null }
            // Under a shared-name line the row is labelled by that name, in its own spelling, so line and rows agree.
            val label = sharedName?.let { n -> m.names.first { sameName(it, n) } } ?: m.label
            Row(
                Modifier.fillMaxWidth().heightIn(min = Spacing.minTouchTarget).clip(RoundedCornerShape(Radius.button))
                    .background(c.surface).clickable(role = Role.Button) { st.pickSpecies(m.copy(label = label)) }
                    .padding(horizontal = Spacing.cardPadding, vertical = Spacing.grid * 2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(glyphFor(m.archetype), c.ink, null, size = 28.dp)
                Column(Modifier.padding(start = Spacing.grid * 3)) {
                    Text(label, style = Type.label, color = c.ink)
                    detail?.let { Text(it, style = Type.secondary, color = c.muted) }
                    hint?.let { Text(it, style = Type.secondary, color = c.ink) }
                }
            }
        }
    }
    val outdoorLooks = st.looksOutdoor()
    // Which group of looks shows; choosing one picks nothing for the plant, and drops a look the other group held.
    // Chips, not tiles, so the switch does not read as one more look to pick.
    Choice(
        stringResource(R.string.wizard_look_title),
        listOf(false to stringResource(R.string.wizard_looks_indoor), true to stringResource(R.string.wizard_looks_outdoor)),
        outdoorLooks,
        // The label wraps to two lines at large text and sat tight on the chips.
        labelGap = Spacing.grid * 3,
    ) { st.pickLookGroup(it) }
    TileGrid(Look.entries.filter { if (outdoorLooks) it.outdoor else it.indoor }, columns = 2, minHeight = 122.dp) { l, m ->
        Tile(stringResource(l.label), st.look == l, { st.pickLook(l) }, m) { color ->
            // Without a picture, the mark's room stands in for it, so the label sits at the bottom like the others', clear of the mark.
            l.glyph?.let { Glyph(it, color, null, size = 40.dp) } ?: Spacer(Modifier.size(CHECK_SIZE))
        }
    }
    if (st.archetype == null) Text(stringResource(R.string.wizard_general_rules), style = Type.secondary, color = c.muted)
}

// ---- Step 2: where ------------------------------------------------------------------------

@Composable
private fun WhereStep(st: WizardState, places: List<PlaceEntity>, plants: List<PlantEntity>, plantId: Long?, careDb: CareDb?) {
    val g = rememberGraph()
    val c = Overgrown.colors
    Title(stringResource(R.string.wizard_where_title))
    TileGrid(listOf(false, true), columns = 2, minHeight = 96.dp) { out, m ->
        Tile(stringResource(if (out) R.string.place_outdoor else R.string.place_indoor), st.outdoor == out, { st.pickKind(out) }, m)
    }
    if (st.showErrors && st.outdoor == null) ErrorText(stringResource(R.string.wizard_kind_needed))
    val outdoor = st.outdoor ?: return
    val ofKind = places.filter { it.outdoor == outdoor }
    if (ofKind.isNotEmpty()) {
        Text(stringResource(if (outdoor) R.string.wizard_which_place else R.string.wizard_which_spot), style = Type.label, color = c.ink)
        TileGrid(ofKind + null, columns = 2, minHeight = 64.dp) { p, m ->
            if (p == null) {
                Tile(stringResource(if (outdoor) R.string.wizard_new_place else R.string.wizard_new_spot), st.newPlace, st::pickNewPlace, m)
            } else {
                Tile(p.name, st.placeId == p.id && !st.newPlace, { st.pickPlace(p, if (plantId != null) st.light else neighbourLight(plants, p, st.savedPlantId)) }, m)
            }
        }
        if (st.showErrors && !st.creating(places) && st.placeId == null) ErrorText(stringResource(if (outdoor) R.string.wizard_place_needed else R.string.wizard_spot_needed))
    }
    // Outdoors the place sets the cold the plant meets, so its needs show where the place is picked.
    if (outdoor && (st.creating(places) || st.placeId != null)) {
        val placeId = if (st.creating(places)) null else st.placeId
        // Null while the forecast is read; then the place's forecast minimum, which a new place has none of.
        val forecast by produceState<Pair<Long?, Double?>?>(null, placeId) {
            value = placeId to placeId?.let { id -> g.garden.forecast(id).minOfOrNull { it.tMinC } }
        }
        PlantNeeds(
            Planner.careGroups(st.speciesSlug, st.archetype, outdoor = true, db = careDb), outdoor = true, light = null,
            dryAir = false, forecastRead = forecast?.let { it.first == placeId } == true, forecastMinC = forecast?.second,
        )
    }
    if (!st.creating(places)) return

    OutlinedTextField(
        st.placeName, { st.placeName = it },
        label = { Text(stringResource(if (outdoor) R.string.wizard_place_name else R.string.wizard_spot_name)) },
        isError = st.showErrors && st.placeName.isBlank(),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    LocationFields(st, outdoor, st.showErrors)
    // Same questions and defaults as the place editor: a place made here is not left on Warm with moist air unasked.
    if (!outdoor) {
        WarmthChoice(Warmth.of(st.warmth)) { st.warmth = it.name }
        SwitchRow(stringResource(R.string.field_dry_air), st.dryAir) { st.dryAir = it }
    }
}

/**
 * A new place's location, in the wizard and the place editor: a city search, "Use my location" outdoors, and the
 * coordinates only under Advanced (DESIGN 6). [loc.placeName] is filled from a picked city when still blank.
 */
@Composable
internal fun LocationFields(loc: PlaceLocation, outdoor: Boolean, showErrors: Boolean) {
    val g = rememberGraph()
    val scope = rememberCoroutineScope()
    val c = Overgrown.colors
    var matches by remember { mutableStateOf<List<PlaceMatch>>(emptyList()) }
    var searched by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    OutlinedTextField(
        loc.cityQuery, { loc.cityQuery = it },
        label = { Text(stringResource(R.string.field_city)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedButton(
        onClick = {
            scope.launch {
                g.openMeteo.searchPlaces(loc.cityQuery)
                    .onSuccess { matches = it; failed = false; searched = true }
                    .onFailure { failed = true; matches = emptyList() }
            }
        },
        enabled = loc.cityQuery.isNotBlank(),
        modifier = Modifier.heightIn(min = Spacing.minTouchTarget),
        shape = RoundedCornerShape(Radius.button),
        // Ink on a disabled button reads as enabled (I1).
    ) { Text(stringResource(R.string.city_search), style = Type.label, color = if (loc.cityQuery.isNotBlank()) c.ink else c.muted) }
    if (outdoor) UseMyLocation(loc)
    if (failed) ErrorText(stringResource(R.string.wizard_city_offline))
    if (searched && !failed && matches.isEmpty()) Text(stringResource(R.string.city_none), style = Type.secondary, color = c.ink)
    val res = LocalResources.current
    for (m in matches) {
        val label = Texts.joined(res, listOf(m.name, m.region).filter { it.isNotBlank() })
        Text(
            label,
            Modifier.fillMaxWidth().heightIn(min = Spacing.minTouchTarget).clip(RoundedCornerShape(Radius.button))
                .background(c.surface).clickable(role = Role.Button) {
                    loc.lat = m.latitude.toString(); loc.lon = m.longitude.toString(); loc.cityPicked = label
                    if (loc.placeName.isBlank()) loc.placeName = m.name
                    matches = emptyList(); searched = false
                }.padding(horizontal = Spacing.cardPadding, vertical = Spacing.grid * 3),
            style = Type.body, color = c.ink,
        )
    }
    loc.cityPicked?.let { Text(stringResource(R.string.wizard_city_picked, it), style = Type.label, color = c.ink) }
    if (showErrors && (loc.latitude() == null || loc.longitude() == null)) ErrorText(stringResource(R.string.invalid_coordinates))
    AdvancedToggle(loc.placeAdvanced) { loc.placeAdvanced = it }
    if (loc.placeAdvanced) {
        DecimalField(stringResource(R.string.field_latitude), loc.lat, showErrors && loc.latitude() == null) { loc.lat = it; loc.cityPicked = null }
        DecimalField(stringResource(R.string.field_longitude), loc.lon, showErrors && loc.longitude() == null) { loc.lon = it; loc.cityPicked = null }
    }
    Text(stringResource(if (outdoor) R.string.location_privacy else R.string.location_indoor), style = Type.secondary, color = c.muted)
}

/** Asks for approximate location only on tap, takes one fix and fills the coordinates and city; any failure leaves the fields as they were. */
@Composable
private fun UseMyLocation(st: PlaceLocation) {
    val c = Overgrown.colors
    val context = LocalContext.current
    val far = stringResource(R.string.wizard_city_far)
    val pair = stringResource(R.string.wizard_city_country)
    val coordinates = stringResource(R.string.wizard_coordinates)
    // Not saved: rotation cancels the fix with this scope, and the button is simply there again.
    val scope = rememberCoroutineScope()
    var locating by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Int?>(null) }
    fun locate() {
        locating = true; problem = null
        scope.launch {
            try {
                val fix = currentLocation(context)
                if (fix == null) problem = R.string.wizard_location_unavailable else st.useLocation(fix.latitude, fix.longitude, loadCities(context), far, pair, coordinates)
            } finally {
                locating = false
            }
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) locate() else problem = R.string.wizard_location_denied
    }
    OutlinedButton(
        onClick = { if (hasCoarseLocation(context)) locate() else ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION) },
        enabled = !locating,
        modifier = Modifier.heightIn(min = Spacing.minTouchTarget),
        shape = RoundedCornerShape(Radius.button),
    ) { Text(stringResource(if (locating) R.string.wizard_location_finding else R.string.wizard_use_location), style = Type.label, color = c.ink) }
    problem?.let { ErrorText(stringResource(it)) }
}

// ---- Step 3: pot --------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PotStep(st: WizardState) {
    val c = Overgrown.colors
    Title(stringResource(R.string.wizard_pot_title))
    val badWidth = st.showErrors && st.potWidthValue() == null
    val widthMessage = stringResource(R.string.wizard_width_invalid)
    DecimalField(stringResource(R.string.wizard_pot_width), st.potWidth, badWidth, widthMessage.takeIf { badWidth }) { st.potWidth = it }
    val badHeight = st.showErrors && st.shape == null && st.potHeightValue() == null
    DecimalField(
        stringResource(R.string.wizard_pot_height), st.potHeightShown(), badHeight,
        when {
            badHeight -> stringResource(R.string.wizard_height_invalid)
            // A typed height is the person's own, so the hint no longer applies.
            st.shape == null -> null
            else -> stringResource(R.string.wizard_pot_height_hint)
        },
        onLeave = st::leaveHeight,
    ) { st.typeHeight(it) }
    Text(stringResource(R.string.wizard_pot_shape), style = Type.label, color = c.ink)
    TileGrid(listOf("SHALLOW", "STANDARD", "TALL"), columns = 3, minHeight = 104.dp) { shape, m ->
        val label = when (shape) {
            "SHALLOW" -> R.string.shape_shallow
            "TALL" -> R.string.shape_tall
            else -> R.string.shape_standard
        }
        val hint = when (shape) {
            "SHALLOW" -> R.string.shape_shallow_hint
            "TALL" -> R.string.shape_tall_hint
            else -> R.string.shape_standard_hint
        }
        Tile(stringResource(label), st.shape == shape, { st.pickShape(shape) }, m, hint = stringResource(hint)) { color -> PotOutline(shape, color) }
    }
    Choice(stringResource(R.string.field_pot_material), materialChoices.map { it to stringResource(materialLabel(it)) }, st.material) { st.material = it }
    SwitchRow(stringResource(R.string.field_drainage), st.drainage) { st.drainage = it }
    SwitchRow(stringResource(R.string.field_nursery_pot), st.nursery) { st.nursery = it }
    val badCanopy = st.showErrors && width(st.canopy) == null
    DecimalField(stringResource(R.string.wizard_plant_width), st.canopy, badCanopy, widthMessage.takeIf { badCanopy }) { st.canopy = it }

    var picking by remember { mutableStateOf(false) }
    val date = parseDate(st.acquiredOn)
    val shown = date?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)) ?: st.acquiredOn
    val dateLabel = stringResource(R.string.wizard_acquired_button, shown)
    Text(stringResource(R.string.wizard_acquired), style = Type.label, color = c.ink)
    OutlinedButton(
        onClick = { picking = true },
        modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.minTouchTarget).semantics { contentDescription = dateLabel },
        shape = RoundedCornerShape(Radius.button),
    ) { Text(shown, style = Type.label, color = c.ink) }
    if (picking) {
        val todayMs = LocalDate.now().toEpochDay() * DAY_MS
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date?.toEpochDay()?.times(DAY_MS),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= todayMs
            },
        )
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { st.acquiredOn = LocalDate.ofEpochDay(it / DAY_MS).toString() }
                    picking = false
                }) { Text(stringResource(R.string.wizard_ok)) }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text(stringResource(R.string.cancel)) } },
        ) {
            // Larger text squeezes the next-month arrow off the edge beside a full month name, so the month is short there.
            val largeText = LocalDensity.current.fontScale > 1f
            DatePicker(
                state,
                dateFormatter = remember(largeText) {
                    if (largeText) DatePickerDefaults.dateFormatter(yearSelectionSkeleton = "yMMM") else DatePickerDefaults.dateFormatter()
                },
            )
        }
    }

    AdvancedToggle(st.potAdvanced) { st.potAdvanced = it }
    if (st.potAdvanced) {
        val computedLine = if (st.shape != null) R.string.wizard_volume_computed else R.string.wizard_volume_computed_height
        st.computedVolumeL()?.let { Text(stringResource(computedLine, oneDecimal(it, LocalConfiguration.current.locales[0])), style = Type.secondary, color = c.ink) }
        val badVolume = st.showErrors && st.volumeOverride.isNotBlank() && positive(st.volumeOverride) == null
        DecimalField(
            stringResource(R.string.field_pot_volume), st.volumeOverride, badVolume,
            stringResource(if (badVolume) R.string.invalid_number else R.string.wizard_volume_hint),
        ) { st.volumeOverride = it }
    }
}

private const val DAY_MS = 86_400_000L

/** The stored date, or null when it is not an ISO date; the raw text is then shown as it is. */
private fun parseDate(s: String): LocalDate? =
    try {
        LocalDate.parse(s)
    } catch (e: DateTimeParseException) {
        null
    }

/** The pot's side view at its real proportions, scaled to fit the tile. */
@Composable
private fun PotOutline(shape: String, color: Color) {
    Canvas(Modifier.size(width = 56.dp, height = 44.dp)) {
        val ratio = heightToWidth(shape).toFloat()
        val stroke = 3.dp.toPx()
        val w = minOf(size.width - stroke, (size.height - stroke) / ratio)
        val bottom = size.height - stroke / 2
        val top = bottom - w * ratio
        val left = (size.width - w) / 2
        val inset = w * (1 - POT_BASE_TO_TOP.toFloat()) / 2
        val path = Path().apply {
            moveTo(left, top); lineTo(left + w, top); lineTo(left + w - inset, bottom); lineTo(left + inset, bottom); close()
        }
        drawPath(path, color, style = Stroke(width = stroke))
        drawLine(color, Offset(left, top + stroke * 1.5f), Offset(left + w, top + stroke * 1.5f), strokeWidth = stroke, cap = StrokeCap.Round)
    }
}

/**
 * A new plant in a place is most likely lit like the plant added there last. With no plant there yet,
 * the light the place had before light moved to the plant (D87) is the best guess left.
 */
private fun neighbourLight(plants: List<PlantEntity>, place: PlaceEntity, self: Long?): String? =
    plants.filter { it.placeId == place.id && it.id != self }.maxByOrNull { it.id }?.lightClass ?: place.lightClass

// ---- Step 4: exposure ---------------------------------------------------------------------

@Composable
private fun ExposureStep(st: WizardState, places: List<PlaceEntity>, plants: List<PlantEntity>, plantId: Long?, careDb: CareDb?) {
    val outdoor = st.outdoor == true
    Title(stringResource(if (outdoor) R.string.wizard_exposure_outdoor_title else R.string.wizard_exposure_indoor_title))
    // Only the outdoor answers are the place's; indoor light is this plant's alone.
    if (outdoor && !st.creating(places)) {
        val place = places.firstOrNull { it.id == st.placeId }
        val others = plants.filter { it.placeId == st.placeId && it.id != (plantId ?: st.savedPlantId) }
        if (place != null && others.isNotEmpty()) {
            val res = LocalResources.current
            val names = Texts.joined(res, others.map { it.name })
            Text(
                stringResource(R.string.wizard_shared_place, place.name, names),
                Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(StateBlock.Marigold.fill).padding(Spacing.cardPadding),
                style = Type.body, color = StateBlock.Marigold.text,
            )
        }
    }
    if (outdoor) {
        RainChoice(st.rain) { st.rain = it }
        WindChoice(st.wind) { st.wind = it }
    } else {
        LaunchedEffect(Unit) { st.lightSeen = true }
        LightChoice(st.light) { st.light = it }
        LightCheck(st.light) { st.light = it.name; st.lightChecked = true }
        WindowFacingChoice(st.facing) { st.facing = it }
        // A place made in this wizard has the dry-air answer given on the place step.
        val dryAir = if (st.creating(places)) st.dryAir else places.firstOrNull { it.id == st.placeId }?.dryAir == true
        PlantNeeds(
            Planner.careGroups(st.speciesSlug, st.archetype, outdoor = false, db = careDb), outdoor = false, light = st.light.takeIf { st.lightSeen },
            dryAir = dryAir, forecastRead = false, forecastMinC = null,
        )
    }
}

/** The light classes in the order every screen lists them, brightest first. */
internal val lightOrder = listOf(LightClass.DIRECT, LightClass.HIGH, LightClass.MEDIUM, LightClass.LOW)

@StringRes
internal fun lightLabel(c: LightClass) = when (c) {
    LightClass.LOW -> R.string.wizard_light_low
    LightClass.MEDIUM -> R.string.wizard_light_medium
    LightClass.HIGH -> R.string.wizard_light_high
    LightClass.DIRECT -> R.string.wizard_light_direct
}

@StringRes
internal fun lightHint(c: LightClass) = when (c) {
    LightClass.LOW -> R.string.wizard_light_low_hint
    LightClass.MEDIUM -> R.string.wizard_light_medium_hint
    LightClass.HIGH -> R.string.wizard_light_high_hint
    LightClass.DIRECT -> R.string.wizard_light_direct_hint
}

/** One question with its answers as tiles, so the chosen answer carries a check mark and not only a fill. */
@Composable
internal fun <T> TileChoice(label: String, options: List<Triple<T, String, String?>>, selected: T, onSelect: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.grid)) {
        Text(label, style = Type.label, color = Overgrown.colors.ink)
        TileGrid(options, columns = 1, minHeight = 56.dp) { (value, text, hint), m ->
            Tile(text, value == selected, { onSelect(value) }, m, hint)
        }
    }
}

@Composable
internal fun LightChoice(value: String, label: String = stringResource(R.string.wizard_light), onSelect: (String) -> Unit) = TileChoice(
    label,
    lightOrder.map { Triple(it.name, stringResource(lightLabel(it)), stringResource(lightHint(it))) },
    value, onSelect,
)

@Composable
internal fun RainChoice(value: String, onSelect: (String) -> Unit) = TileChoice(
    stringResource(R.string.wizard_rain),
    RainExposure.entries.map { Triple(it.name, stringResource(rainLabel(it)), stringResource(rainHint(it))) },
    value, onSelect,
)

@StringRes
internal fun rainLabel(r: RainExposure) = when (r) {
    RainExposure.OPEN -> R.string.rain_wizard_open
    RainExposure.PARTIAL -> R.string.rain_wizard_partial
    RainExposure.COVERED -> R.string.rain_wizard_covered
}

@StringRes
internal fun rainHint(r: RainExposure) = when (r) {
    RainExposure.OPEN -> R.string.rain_open_hint
    RainExposure.PARTIAL -> R.string.rain_partial_hint
    RainExposure.COVERED -> R.string.rain_covered_hint
}

@Composable
internal fun WindChoice(value: String, onSelect: (String) -> Unit) = TileChoice(
    stringResource(R.string.wizard_wind),
    WindExposure.entries.map { Triple(it.name, stringResource(windLabel(it)), stringResource(windHint(it))) },
    value, onSelect,
)

@StringRes
internal fun windLabel(w: WindExposure) = when (w) {
    WindExposure.SHELTERED -> R.string.wind_sheltered
    WindExposure.NORMAL -> R.string.wind_normal
    WindExposure.EXPOSED -> R.string.wind_exposed
}

@StringRes
internal fun windHint(w: WindExposure) = when (w) {
    WindExposure.SHELTERED -> R.string.wind_sheltered_hint
    WindExposure.NORMAL -> R.string.wind_normal_hint
    WindExposure.EXPOSED -> R.string.wind_exposed_hint
}

@Composable
internal fun WarmthChoice(value: Warmth, onSelect: (Warmth) -> Unit) = TileChoice(
    stringResource(R.string.field_warmth),
    Warmth.entries.map { Triple(it, stringResource(warmthName(it)), stringResource(warmthHint(it))) },
    value, onSelect,
)

// The labels above describe a room; outdoors the class is named without them.
@StringRes
private fun outdoorLightLabel(c: LightClass) = when (c) {
    LightClass.LOW -> R.string.needs_light_outdoor_low
    LightClass.MEDIUM -> R.string.needs_light_outdoor_medium
    LightClass.HIGH -> R.string.needs_light_outdoor_high
    LightClass.DIRECT -> R.string.needs_light_outdoor_direct
}

/**
 * What the picked plant needs from its spot, from the care data alone (D88): the light, the lowest temperature and the
 * humidity, and outdoors frost too. An unknown value says so and is never guessed. A spot that falls short gets a line
 * saying so; nothing here blocks saving. Indoors [light] is the chosen class and [dryAir] the place's flag. Outdoor
 * light is not chosen, so it is not compared. Outdoors [forecastMinC] is the coming nights' lowest fetched forecast minimum, null when none is loaded; until [forecastRead]
 * neither the cold line nor the "not loaded" line shows.
 */
@Composable
private fun PlantNeeds(care: CareGroups?, outdoor: Boolean, light: String?, dryAir: Boolean, forecastRead: Boolean, forecastMinC: Double?) {
    val c = Overgrown.colors
    val context = LocalContext.current
    @Composable
    fun line(text: String) = Text(text, style = Type.body, color = c.ink)
    @Composable
    fun warning(text: String) = Text(
        text,
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(StateBlock.Marigold.fill).padding(Spacing.cardPadding),
        style = Type.body, color = StateBlock.Marigold.text,
    )
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.grid * 2)) {
        Text(stringResource(R.string.needs_title), style = Type.label, color = c.ink)
        if (care == null) {
            line(stringResource(R.string.needs_nothing_known))
            return@Column
        }
        // The care data has one class per plant, not a range, so the comparison is with that class.
        val need = care.light?.lightClass?.let { n -> LightClass.entries.find { it.name.equals(n, ignoreCase = true) } }
        line(
            need?.let { stringResource(R.string.needs_light, stringResource(if (outdoor) outdoorLightLabel(it) else lightLabel(it))) }
                ?: stringResource(R.string.needs_light_none),
        )
        val minC = care.temperature?.minTempC
        val frostClass = care.temperature?.frostClass
        // Outdoors the frost line below already says the limit when it is the same number.
        if (!(outdoor && minC != null && frostLimitC(frostClass) == minC.roundToInt())) {
            line(minC?.let { stringResource(R.string.needs_min_temp, wholeDegrees(context, it)) } ?: stringResource(R.string.needs_min_temp_none))
        }
        if (outdoor) {
            line(
                stringResource(
                    when (frostClass) {
                        "tender" -> R.string.needs_frost_tender
                        "frost_free" -> R.string.needs_frost_free
                        "light_frost" -> R.string.needs_frost_light
                        "hardy" -> R.string.needs_frost_hardy
                        "very_hardy" -> R.string.needs_frost_very_hardy
                        else -> R.string.needs_frost_none
                    },
                ),
            )
        }
        val humidity = care.season?.humidityClass
        line(
            stringResource(
                when (humidity) {
                    "low" -> R.string.needs_humidity_low
                    "medium" -> R.string.needs_humidity_medium
                    "high" -> R.string.needs_humidity_high
                    else -> R.string.needs_humidity_none
                },
            ),
        )
        val chosen = light?.let { l -> LightClass.entries.find { it.name == l } }
        if (!outdoor && need != null && chosen != null && chosen < need) warning(stringResource(R.string.needs_more_light))
        if (!outdoor && humidity == "high" && dryAir) warning(stringResource(R.string.needs_humid_dry_air))
        if (outdoor && minC != null && forecastRead) {
            if (forecastMinC == null) {
                line(stringResource(R.string.needs_no_forecast))
            } else if (forecastMinC < minC) {
                warning(stringResource(R.string.needs_colder, wholeDegrees(context, forecastMinC)))
            }
        }
    }
}

/** The limit each frost line states, in whole degrees; very hardy and unknown state none. */
internal fun frostLimitC(frostClass: String?): Int? = when (frostClass) {
    "tender" -> 10
    "frost_free" -> 0
    "light_frost" -> -5
    "hardy" -> -15
    else -> null
}

/** A temperature in whole degrees with a true minus sign, "−4 °C": the care data and forecasts are rough, so tenths would claim too much (P3). */
internal fun wholeDegrees(context: Context, c: Double): String {
    val n = c.roundToInt()
    val digits = String.format(context.resources.configuration.locales[0], "%d", abs(n))
    return context.getString(R.string.help_low, if (n < 0) "\u2212$digits" else digits)
}

// ---- Parts --------------------------------------------------------------------------------

@Composable
private fun Title(text: String) =
    Text(text, Modifier.semantics { heading() }, style = Type.display, color = Overgrown.colors.ink)

@Composable
private fun ErrorText(text: String) = Text(text, style = Type.secondary, color = Overgrown.colors.errorText)

@Composable
private fun DecimalField(
    label: String,
    value: String,
    error: Boolean,
    supporting: String? = null,
    onLeave: () -> Unit = {},
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value, onChange,
        label = { Text(label) },
        isError = error,
        supportingText = supporting?.let { { Text(it) } },
        singleLine = true,
        // Done, what a single line gets by default, named so the action below is the one it runs.
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        // Done hides the keyboard but keeps focus, so it counts as leaving the field too.
        keyboardActions = KeyboardActions(onDone = { onLeave(); defaultKeyboardAction(ImeAction.Done) }),
        modifier = Modifier.fillMaxWidth().onFocusChanged { if (!it.isFocused) onLeave() },
    )
}

@Composable
private fun AdvancedToggle(open: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Spacing.minTouchTarget).clip(RoundedCornerShape(Radius.button))
            // No start inset: "Advanced" starts on the text column, as every text action does (D160).
            .toggleable(open, role = Role.Switch, onValueChange = onChange).padding(end = Spacing.grid),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.wizard_advanced), Modifier.weight(1f), style = Type.label, color = Overgrown.colors.ink)
        Text(if (open) "−" else "+", Modifier.clearAndSetSemantics { }, style = Type.cardTitle, color = Overgrown.colors.ink)
    }
}

/** [items] in rows of [columns], fewer when a label's word would not fit; tiles in a row share the tallest one's height. */
@Composable
private fun <T> TileGrid(items: List<T>, columns: Int, minHeight: Dp, tile: @Composable (T, Modifier) -> Unit) {
    EvenRows(columns, Modifier.fillMaxWidth().selectableGroup(), gap = Spacing.cardGap) {
        for (item in items) tile(item, Modifier.fillMaxHeight().heightIn(min = minHeight))
    }
}

/**
 * A choice tile: surface, or moss with a check mark when selected, so the state is not shown by colour alone. The mark
 * is drawn over the tile's top corner, so selecting a tile changes neither its height nor where its label sits.
 */
@Composable
private fun Tile(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier, hint: String? = null, art: (@Composable (Color) -> Unit)? = null) {
    val fill = if (selected) StateBlock.Moss.fill else Overgrown.colors.surface
    val text = if (selected) StateBlock.Moss.text else Overgrown.colors.ink
    Box(modifier.clip(RoundedCornerShape(Radius.card)).background(fill).selectable(selected, role = Role.RadioButton, onClick = onClick)) {
        Column(
            Modifier.fillMaxSize()
                // Narrow side padding so "Standard" fits a third of the width at 1.3x text.
                .padding(horizontal = Spacing.grid * 2, vertical = Spacing.grid * 3),
            verticalArrangement = if (art == null) Arrangement.Center else Arrangement.SpaceBetween,
        ) {
            art?.invoke(text)
            // Without art the label is the top line, so it leaves the mark's corner clear.
            // The mark's inset and size plus a grid step of air, less the column's side padding, so at large text they never touch.
            Text(label, Modifier.padding(end = if (art == null) CHECK_SIZE + Spacing.grid + Spacing.grid - Spacing.grid * 2 else 0.dp), style = Type.label, color = text)
            hint?.let { Text(it, style = Type.secondary, color = text) }
        }
        if (selected) Box(Modifier.align(Alignment.TopEnd).padding(Spacing.grid)) { Check(text) }
    }
}

/** Test tag of [Check], so a test can tell that a selection is marked by more than its fill. */
internal const val SELECTED_MARK = "selected-mark"

private val CHECK_SIZE = 20.dp

/** The check mark on a selected tile or answer, so the selection is not shown by colour alone. */
@Composable
internal fun Check(color: Color) {
    Canvas(Modifier.size(CHECK_SIZE).testTag(SELECTED_MARK)) {
        val s = size.width
        val path = Path().apply { moveTo(s * 0.18f, s * 0.52f); lineTo(s * 0.42f, s * 0.76f); lineTo(s * 0.84f, s * 0.28f) }
        drawPath(path, color, style = Stroke(width = s * 0.14f, cap = StrokeCap.Round))
    }
}

private fun unsupportedLine(u: Unsupported): Int = when (u) {
    Unsupported.AirPlant -> R.string.wizard_unsupported_air_plant
    Unsupported.LuckyBamboo -> R.string.wizard_unsupported_lucky_bamboo
    Unsupported.Flytrap -> R.string.wizard_unsupported_flytrap
}
