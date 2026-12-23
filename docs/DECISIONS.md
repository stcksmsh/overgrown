# Decisions

Each entry: the decision, and why. Newest last.

## D1. Default branch is `main`; gate work arrives by pull request

The first commit (G0 foundations) goes straight to `main` because an empty repository has nothing to branch from. Later work is proposed on a branch and merged by the owner.

## D2. Toolchain and library versions

Pinned in `gradle/libs.versions.toml` and `gradle/wrapper/gradle-wrapper.properties` (with the distribution checksum). Chosen as the newest stable release of each on Google Maven, Maven Central and services.gradle.org when G0 was set up: Gradle 9.9.2, Android Gradle Plugin 9.5.2, Kotlin 2.4.21, JDK 21, build-tools 36.0.0 (the AGP default, pinned explicitly). Stable means no alpha, beta, RC or milestone tag. The wrapper jar's SHA-256 matches the checksum Gradle publishes for 9.9.2.

`targetSdk` is 36 as the brief requires. `compileSdk` is 37.1 because the current stable AndroidX releases (Compose foundation 1.13, core 1.19, activity 1.13) refuse to build against anything lower. Compiling against a newer API level does not change runtime behaviour; only `targetSdk` does.

Room 2.8.5, SQLite 2.7.1 and DataStore 1.3.0 match the versions the brief lists as stable Kotlin Multiplatform libraries.

## D3. `kotlinx-datetime` 0.8.0

The brief marked its stability UNVERIFIED. Checked: 0.8.0 is the newest release on Maven Central; there is no 1.0. The library is still pre-1.0, so its API may change between minor versions. It is Apache-2.0 and is the only time library allowed in `:engine`, so it is used, but the engine keeps its use to dates (`LocalDate`, day-of-year arithmetic), which is the most stable part of the API.

## D4. `:engine` targets: JVM, `iosArm64`, `iosSimulatorArm64`

JVM is what Android and the simulation harness consume. The two iOS targets exist only so CI proves the engine compiles without the JVM (rule 5). Kotlin compiles Apple-target klibs on Linux with `kotlin.native.enableKlibsCrossCompilation`, so CI does not need a macOS runner. Linking an iOS binary does need macOS and is not attempted.

## D5. `minSdk` 26

The brief does not name one. Android 8.0 (API 26) is the first with notification channels, which every alert in this app needs, and it covers nearly all phones still in use. Lower would add compatibility code for no real users.

## D6. Dependency-licence check with Licensee

`app.cash.licensee` (Apache-2.0, Maven Central) runs as part of `check` on every module that ships, with an allow-list of Apache-2.0, MIT, BSD-2-Clause and BSD-3-Clause. A dependency with any other licence, or none, fails the build. `:engine-sim` is test tooling and is not checked.

## D7. Reproducible-build check runs on every CI run, not only on tags

The brief requires it on each tagged commit. It also runs on pull requests and on `main`, so a change that breaks reproducibility is caught when it is made, not at release time. The two builds use separate checkout directories and no build cache, so a path or cache dependence shows up as a difference.

## D8. Release builds use R8

`isMinifyEnabled` and `isShrinkResources` are on for release. R8 output is deterministic for fixed inputs, and CI's double build checks that.

## D9. No contact address published yet

The brief allows "GitHub issue or the owner's address" for commercial enquiries and lists "publisher and contact" for the privacy policy. The owner's address is personal data, so it is left out until the owner chooses which address to publish.

## D10. CLA is signed by a pull-request comment

A comment naming the commit of `CLA.md` and the contributor's full name is the simplest record that needs no third-party service or account. Subject to the owner's legal review.

## D11. Open-Meteo provides ET0, radiation and history (checks the brief's UNVERIFIED items)

Checked against the live API and its licence page (https://open-meteo.com/en/licence):
(a) daily FAO-56 Penman-Monteith reference evapotranspiration, `et0_fao_evapotranspiration`, is available on the forecast and the historical API; (b) daily `shortwave_radiation_sum` is available; (c) a historical archive exists at `archive-api.open-meteo.com`, with reanalysis from the Copernicus Climate Change Service. All API data is under CC BY 4.0. The licence asks for a link "next to any location Open-Meteo data are displayed", so the app's weather screens must carry "Weather data by Open-Meteo.com" with a link, not only the About screen.

Consequences: the engine uses the provider's ET0 when it is present and Hargreaves-Samani otherwise (MET Norway fallback). The simulation harness runs on real 2015-2024 history for three climates, committed under `engine-sim/src/main/resources/weather/` with attribution.

Still open: how Open-Meteo counts its daily limit (per address or per application).

## D12. Pot height and available water

The brief gives the height effect as -1.5 to -2.5 percentage points of container capacity per cm between 4 and 15 cm. Available water is roughly half of container capacity, so the engine applies +0.01 available-water fraction per cm below 15 cm, inside 4-15 cm only, clamped to 0.20-0.35. A pot 15 cm or taller has 0.30. Shapes without a measurement map to 8 cm (shallow), 15 cm (standard) and 25 cm (tall). All PRIOR. Pot-top area, needed for rain capture, is substrate volume divided by height.

## D13. Values the brief does not give, chosen as PRIORs

All in `Coefficients.kt` with their reasons:
- Dry fraction for wet-feet plants 0.3 and for epiphyte soak 0.6.
- Light-class typical lux when there is no reading: geometric mean of the class bounds (540, 2415, 7637), and 21 600 for direct.
- Indoor light-term floor 0.15; temperature effect 3 % per degC from 21 degC; dry-air factor 1.15; both bounded at +/-20 %.
- Winter mode: mean temperature of the last 7 days below 5 degC. Winter rules apply only to outdoor plants whose care profile says so (evergreen containers).
- Winter floor: no rain refill for 14 days and no soil check for 14 days. The brief's "dry, windy, sunny spell" is reduced to "dry", because there is no solar radiation from MET Norway and the check is a safety net.
- Root-freeze alerts 2 degC earlier for pots under 10 litres or wind-exposed places.
- Waterlogging caution after 3 consecutive days of at least 2 mm on an open, undrained pot.
- Rain hold: "water now" is held for a day when tomorrow's expected rain refill covers at least half the deficit.
- Observation noise 0.5 log units, 0.4 when an undrained pot is reported too wet; variance bump 0.10 after a move or repot, 0.05 after 3 gap-filled days, 0.05 after a surprising answer; "water now" instead of "check the soil" below a log-K standard deviation of 0.2.

## D14. Learning: how three of the brief's rules are read

1. **"If the predicted depletion lies inside the reported band, do not update."** K is not moved, but the variance shrinks, no further than the band's width allows (see D18). Without the shrink the engine never becomes confident and keeps asking: in the first harness run it prompted twice as often as the baseline and 57 % of answers were "still wet".
2. **"Increase variance after a surprising answer."** Surprising means any disagreement while the engine is confident, or a disagreement larger than two standard deviations at any time. Without the first test, agreeing answers shrink the variance until real errors can no longer move K.
3. **"Require two consistent answers before increasing water."** Two answers asking for the same direction of change. An agreeing answer in between does not cancel a pending one; an opposite one does. While K waits, the bucket is still set to what the person reported.

Process noise was lowered from 0.0005 to 0.0001 per day: at 0.0005 a year without answers returns the standard deviation almost to its starting value.

## D15. Limits of learning from four answer bands

Found by the property tests. With the brief's rule (move log K to the nearest band edge), corrections shrank towards zero near band edges, K could stay off by up to about a factor of two, and wet-feet plants (prompted at 0.3, the edge between "too wet" and "ok") could not learn at all. The owner was asked and allowed a change to the plan: see D18.

What remains after D18: an answer that agrees does not move K, so where truth and prediction share a band at the prompt, K can still stay up to about a factor of two off (in 1000 random plants: median final error 7 %, 90th percentile a factor of 1.6, worst a factor of 2). Wet-feet plants learn from "too wet" and "dry" answers but not from "ok". The kitchen scale is what pins K down further.

## D16. Simulation harness design

- Truth richer than the engine: hourly demand shaped by sun angle and vapour-pressure deficit and scaled by Penman-Monteith ET0; random plant coefficient (0.35-1.2), available water (0.25-0.35), terracotta wall loss, rain capture and wind sensitivity; uptake falls as soil dries; rain at a pseudo-random hour, with the first millimetre intercepted.
- Person: answers with a personal bias (sd 0.08) and noise (sd 0.12), acts on 90 % of prompts, and gives a moisture answer with 25 % of waterings.
- The baseline's summer interval is the engine's own dry-out time for the plant on the site's mean July day at K = 1, so both start from the same knowledge. The brief gives the baseline's rules but not where its summer interval comes from; the care database has no "water every N days" field by design.
- The models see a perfect 7-day forecast. Real forecasts are worse; the harness shows robustness, not real-world accuracy.
- "Check-ins until accurate" is reported as answers (check-ins plus answers given when watering), because the baseline never asks for a check-in.

## D17. Feeding and repotting reminders are not in G1

They are rule-based reminders that need the care database's feeding months, so they come with G2/G3 instead of the engine gate.

## D18. Learning update: interval likelihood instead of nearest band edge (departs from brief 5.7, approved by the owner)

The owner allowed a change to the brief's learning rule when the dead zones in D15 were reported.

A disagreeing answer is now treated as what it says: the true depletion lies somewhere in the band. If the engine predicted depletion d, the true depletion is about d x exp(delta), where delta is the error in log K, so the answer bounds delta to [ln(low/d), ln(high/d)], blurred by the person's error (observation noise 0.5). The normal belief about delta is multiplied by that likelihood and summarised again by its mean and variance (moment matching, by quadrature on 801 points; deterministic and `commonMain`-only). "Bone dry" is open above, because an empty pot hides how long it has been empty.

An agreeing answer keeps K where it is (the brief's rule) and shrinks the variance only as far as the same likelihood allows. Moving K towards the band's middle on agreeing answers was tried and rejected: K crept until the plant was reported too wet, again and again.

Everything else is kept: the asymmetry and the two-answer rule, the surprise rule, the clamps, "watered" without an answer never changing K.

Measured (property test, 1000 random plants mis-specified by a factor of two):

| | Nearest band edge (brief) | Interval likelihood (now) |
|---|---|---|
| Harmful answers stop by | answer 21 | answer 9 |
| Wet-feet plants learn | no | partly |

Measured (simulation harness, stress days per plant-year, outdoor, engine with provider ET0):

| | Nearest band edge | Interval likelihood | Baseline |
|---|---:|---:|---:|
| Belgrade | 14.6 | 18.2 | 50.4 |
| Seville | 16.8 | 22.9 | 39.7 |
| Edinburgh | 15.2 | 18.7 | 39.8 |

Waterings of still-wet soil fell (Belgrade 0.6 to 0.3 a year). Stress days rose because the simulated person's answers are noisy and biased, and "too wet", which the brief says to act on at once, now moves K further. That is a real trade-off for the owner to weigh; G5's kitchen-scale data is the way to settle it. Reverting is a one-function change in `Learning.kt`.

## D19. G3 storage: replay, not stored state

Nothing the engine derives is stored. Each plant's state is replayed from its first day over the stored daily weather and its events. The engine is deterministic and a few years of days take milliseconds, so this costs nothing. It means an engine change, an import or a corrected event always gives a consistent result, and there is no state to migrate. Each day's last stored forecast is that day's pseudo-observation (brief section 7); gaps are filled from five-year monthly means from the Open-Meteo archive, fetched once per place in the foreground.

## D20. HTTP without a library

`:weather` defines a one-method `HttpTransport`; the app implements it with the platform's `HttpURLConnection`. All network rules live in shared code and are tested with a fake transport, and no HTTP library is added.

## D21. Notifications through WorkManager, no exact alarms

Prompts and alerts are planned ahead from the cached forecast at every fetch and every change, as WorkManager one-time jobs with a delay. No exact-alarm permission. WorkManager restores its jobs after a reboot, which covers "reschedule on boot". Each job re-checks that its prompt is still due when it fires. Times (PRIOR): prompts at 09:00; winter soil checks (November-March) at 12:00, the brief's midday window; weather alerts at 18:00 the evening before, so there is time to move or wrap a pot; each alert once per plant, type and day. If the newest forecast is 3 days old, one notification asks the person to open the app, where MET Norway may be used.

Superseded in part by D92 (timing).

## D22. "Watered" from a notification

A notification cannot ask whether water ran out of the bottom. The dose shown already includes extra to run through a drained pot, so "Watered" from a notification records `ran out = yes` when the pot has drainage holes and `no` when it has none. In the app, the question is asked.

## D23. Weather fetch limits

Open-Meteo is asked at most once an hour per place, in any state; in the background once a day, at this install's own minute of the day (from a random number drawn once and kept). After 3 consecutive Open-Meteo failures, or any rate limit, the app falls back to MET Norway, only in the foreground, and probes Open-Meteo again before each MET request. MET Norway backs off 10 minutes, doubling to 6 hours, on errors; it honours `Retry-After` on 429, and waits 24 hours after a 403, which it reports as a bug.

## D24. Before the care entry is reviewed

The compiled asset holds only reviewed entries, and none is reviewed yet. Until then the app offers "General defaults (no care data)", the engine's own defaults (dry top part, no winter rules). As soon as an entry is reviewed and the submodule re-pinned, the species and its profile appear in the picker.

## D25. Pot watering point for Chamaecyparis lawsoniana

The owner did not choose between 50 % and 40 %. Kept at the archetype's 50 % (the brief's PRIOR for a conifer in a pot); the kitchen-scale log decides.

## D26. Place entry

Places are found by city name through Open-Meteo's geocoding API (CC BY 4.0, foreground, on the person's request), or by typing coordinates. No location permission is requested in G3.

## D27. Indoor places

From G4 the place editor offers Indoors or Outdoors. An indoor place takes a light class (low, medium, high, direct; medium preselected so one is always stored) and a dry-air switch, and hides rain and wind exposure. Indoor places reuse the same city search and coordinate fields as outdoor ones: the engine still needs the latitude for day length, and one location input is less to build and to learn than a second one. No weather is fetched for an indoor place, so a garden of only indoor places makes no network request and the Today screen shows no forecast age, credit or refresh for it.

Indoors the engine reads only each day's date, so the planner replays an indoor plant over one day per date at the indoor reference temperature (`INDOOR_TEMP_REFERENCE_C`), which keeps the temperature-based heat and winter rules neutral, instead of over stored weather. Weather stored for a place that is switched from outdoors to indoors stays in the database but is not used while the place is indoors.

## D28. Light check reports a class only

On an indoor place, "Check the light" reads the phone's ambient light sensor (`Sensor.TYPE_LIGHT`, framework API, no permission) for about 3 seconds, takes the median of the readings, and selects `WaterBalance.lightClassOf(median)` in the light choice, where the person can still change it. The message names the class and never shows a lux number. A device without a light sensor does not show the action; no reading within the 3 seconds shows "No reading; try again" and changes nothing. A second check replaces the first selection.

The reading is not stored: the check sets `lightClass` only and leaves `lux` null. A single momentary reading is not a day's light (time of day, clouds, the angle the phone is held at), so it must not replace the class's typical lux in the engine. For the same reason the class chosen in the editor is authoritative: saving an indoor place sets `lux` to null, so a lux value stored earlier (for example by an import) cannot silently override the class the person picked. The 3-second window is a UI choice, not a model constant, so it lives in the app beside the check.

## D29. Feeding and repotting reminders

Reminders come from the care database's season fields (D17), resolved like the watering profile: the species' block for the plant's context (indoor or outdoor container), else its archetype's defaults. A field that is missing gives no reminder of that kind; feeding needs both the months and the interval.

- Feeding is due when the current month is a feeding month and there is no FED event within `feeding_interval_weeks` (or none at all). South of the equator (place latitude below 0) the northern-hemisphere months are shifted by six months.
- Repotting is due when `lastRepotOn`, else the plant's acquired date, plus `repot_interval_months` is on or before today. The existing "Repotted" action clears it.

Feeding is recorded with a new event type, FED, logged by a "Fed" button on the plant screen. It is a new value of the existing `type` column, so there is no schema change; it changes no watering state, and export and import carry it. The owner accepted that older builds cannot import an export that contains FED ("Older builds are allowed to be broken, noone is using it").

The owner chose to show reminders both on the Today list and in the notification. A due reminder appears on the plant's Today card and on its screen. A plant has one notification, which carries its watering prompt, its reminders, or both; watering prompts are scheduled and posted as before. A watering prompt includes the reminders due that day. Reminders are also scheduled ahead, at 09:00, each time the app recomputes (any logged action, an app refresh, or the daily background refresh): today's while they are due and not yet shown (at once if 09:00 has passed, so a job delayed past a recompute is not lost), else on the next day a reminder is due, which the planner works out from the current log (the end of the feeding interval moved into the next feeding month, the repot date). When the job fires it recomputes the plant and posts reminders only, never the watering prompt: nothing if a feed or repot logged since has cleared them, if they were already shown that day, or if a watering prompt is due that day (the prompt's own job carries them, at its usual time). A posted reminder is recorded as shown for that day, so reminders alone appear at most once a day, without the Watered and Snooze buttons. The job then queues the plant's next reminder itself, so the chain continues without a weather refresh or network. WorkManager can still deliver late when the device is off or in deep idle at 09:00; the Today list shows due reminders at any time.

The shipped asset has no reviewed entry with feeding data yet, so no reminder appears on a device until one is reviewed.

## D30. Plant photos

The owner asked for photos and a timeline of each plant kept on the phone, possibly to be used later. He chose that photos come from the camera app or the gallery ("Camera and gallery"), and that the garden export includes them as a zip ("Yes, export as a zip"; older builds may break, nobody uses them). Nothing analyses the photos now; each keeps its plant and its date so later uses stay possible.

- Adding: "Add photo" on the plant screen offers "Take a photo" (`ActivityResultContracts.TakePicture`, written by the camera app into `cacheDir/camera/` through a `FileProvider` that shares only that folder) or "Choose from gallery" (`PickVisualMedia`, the system photo picker). No permission is added. The picked or taken image is copied into the app's own storage, so deleting it from the gallery does not remove it from the plant.
- Storage: `filesDir/photos/`, one file per photo under a random name (`<uuid>.jpg` or `.png`; no extension when the format is neither). This folder was already excluded from Auto Backup and device transfer in `data_extraction_rules.xml` and `backup_rules.xml`, so a photo leaves the phone only in an export the person starts. The image is stored byte for byte as taken; only one above 4 MB is decoded (power-of-two subsampling, then an exact scale combined with the upright rotation in one step, so its long side is at most 3000 px) and re-encoded as JPEG 90, a size the owner can revisit. An image too large to decode in memory is refused with a message rather than crashing; so is an empty file, or a camera that reports success without writing one.
- Date: the EXIF date the photo was taken, when it has one that is not in the future, else today. A photo from the gallery thus lands on the day it was taken.
- Timeline: the plant's history lists events and photos together, newest first by date; on the same day the events come before the photo. Each photo can be deleted from there. The history shows the newest 30 photos as thumbnails at most 240 dp on the long side, decoded at that size; older photos stay stored and exported. Because the photo files are excluded from Auto Backup while the database is not, a restored phone has photo rows without files: the history then says the photo is not on this phone. Only the export zip carries photos to another phone.
- Deleting a photo deletes its file. Deleting a plant, or a place with its plants, deletes their photo files after the database rows are gone.
- Database: version 2 adds the `photo` table (`id`, `plantId`, `date`, `file`) and changes nothing else, so Room's `AutoMigration(from = 1, to = 2)` applies; existing places, plants and events are kept. There is no destructive fallback. `MigrationTest` builds a version 1 database from the exported `1.json` schema and opens it with the version 2 code.
- Export: format version 2 adds a `photos` list to the JSON. The export is a zip: `garden.json` at the root (the same JSON as before) and each photo file as `photos/<file>`. Import accepts that zip and a plain `.json` export from older builds (detected by the zip's `PK` signature). A photo listed in the JSON whose file is not in the zip is left out and counted, and the rest is imported; the app says how many were left out. Import still replaces everything or nothing: an entry whose path is absolute or contains `..`, a photo entry that is not a plain file name, or a photo whose `file` in the JSON is not a plain file name refuses the whole file before anything changes. New photo files are copied in before the database transaction, and every file the import created is removed again if a copy or the transaction fails; the old ones are deleted only after it succeeds. A live photo file is never overwritten: names are random, so a name already in use is the same photo and its file is kept. The zip is bounded before anything is kept in memory or on disk: `garden.json` (and a plain JSON file) at most 32 MB, each photo at most 32 MB, 1 GB in all and 20 000 entries, counting the bytes actually inflated rather than what the zip claims; a larger file is refused and changes nothing. Photos are unpacked to a staging folder and then copied, so an import briefly needs about twice their size; before copying, import checks that the photos plus a 64 MB margin fit in the free space and otherwise refuses the file. The rollback and the cleanup of old and staged files run to the end even if the import is cancelled.

## D31. Design spec v1 and the owner's UI decisions

The owner reviewed the planning package with an outside planning agent and returned a design spec, now `docs/DESIGN.md`, with reference mockups (Today, Plant, Add plant step 1) in `docs/design/mockups/`. Where the mockups and the spec disagree, the spec wins. The spec's section 9 records his decisions:

1. SIL OFL 1.1 is allowed for bundled fonts only. The licence gate (D6) gains that one exception; the bundled typeface is Bricolage Grotesque, listed in the notices.
2. "Use my location" is added, which reverses part of D26: approximate location only, requested on tap, optional, coordinates rounded to about 1 km, the nearest city name from a bundled offline list. City search stays.
3. Two bottom tabs, Today and Plants; Places and Settings open from a top-bar icon.
4. Soil answers on Today cards and in notifications are Wet / OK / Dry; the plant screen also offers "Bone dry". A quick "Dry" covers the Dry and Bone dry bands together. D18's interval likelihood works on any [low, high] interval, but the code needs a small change before this ships: `Learning.band()` maps each `Moisture` value to its band and `update()` treats only `Moisture.BONE_DRY` as open above, so a quick "Dry" needs its own answer value whose band runs from the Dry band's lower edge and is open above, with the open-above test keyed to the band rather than to `BONE_DRY`, and tests. The learning rule itself does not change.
5. Pot size is asked as the width across the top plus a shape; the volume is computed and editable under "Advanced".
6. "Not sure" for rain and wind stores partly and normal; learning exposure from answers after rain is after V1.
7. Cards and tiles use the care profile's glyph; a plant photo appears only on the plant screen in V1.
8. Resting tiles are surface coloured with a moss chip.
9. Indoor plants are in V1.
10. Launch coverage: about 12 owner-reviewed archetypes and a table of about 300 common plant names mapped to them; archetypes are reviewed before species entries.
11. Weighing (calibration) moves from developer options into Settings; the engine starts using weights after V1.
12. The trademark check and the lawyer review of the licences start now, in parallel.
13. The repositories go public at the first beta.

Screenshot tests (Roborazzi or Paparazzi) of every component state and screen, in light and dark and at 1.0x and 1.3x font scale, are what the owner reviews.

## D32. Design foundation: theme tokens, bundled font, screenshot tests

**Licence gate exception (D6, per D31.1).** SIL OFL 1.1 is allowed for bundled fonts and for nothing else. The only such font is Bricolage Grotesque, version 1.001, taken from the typeface's upstream repository https://github.com/ateliertriay/bricolage at commit `84745e5b96261ae5f8c6c856e262fe78d1d6efdd` (the commit Google Fonts imports from): the static `fonts/ttf/BricolageGrotesque-Regular.ttf`, `-SemiBold.ttf` and `-ExtraBold.ttf` (the three weights the six type styles use) and `OFL.txt`. The fonts are in `app/src/main/res/font/`, the licence text ships as `res/raw/ofl_bricolage_grotesque.txt`, and Settings, About names the font and shows the licence. Licensee checks Maven dependencies only, so its allow-list is unchanged; a font arrives only by this route and needs this entry. Static instances were chosen over the variable font because they need no variation settings and render the same under Robolectric.

**Tokens.** Every colour, type style, radius and spacing value from `docs/DESIGN.md` sections 2-4 is in `app/src/main/kotlin/com/kostavukicevic/plants/ui/theme/Theme.kt`, each hex value once. Ranges in the spec are kept as two tokens: card padding 16 and 18, bar radius 5 and 6. The Material 3 colour, type and shape slots map onto these tokens so the existing screens take the new look without layout changes: primary is ink (primary buttons are ink), the surface containers are all surface, and every type slot is one of the six styles.

**Error text in dark.** The existing screens write warnings in the Material `error` colour. Brick as text fails in dark (2.91:1 on dark surface, 3.32:1 on dark ground), so dark error text uses the brick-tint value `#F3D9CF` (over 12:1 on both). Light error text is brick (4.83:1 on ground, 5.54:1 on surface). No new colour is introduced. This goes away when later slices replace those lines with brick alert cards.

**Contrast check.** `ContrastTest` checks every text/fill pair at 4.5:1, and the gauge outlines, gauge fill and tint chips at 3:1, in both themes. All dark values from DESIGN.md pass as written, so none changed. The `outline` role (secondary-button borders) is not a text or gauge colour and is not checked; it measures 1.61:1 light and 1.52:1 dark.

**Screenshot tests.** Roborazzi 1.79.0 with Robolectric 4.18.1 (test-only, Maven Central, Apache-2.0), plus Compose `ui-test-junit4` from the existing Compose BOM. Every unit-test run compares against the goldens in `app/src/test/snapshots/` with Roborazzi's default comparator, so `./gradlew build` fails when an image changes; `-Proborazzi.record=true` re-records them. The Roborazzi Gradle plugin is not used: two system properties do the same job.

**PotGauge on brick and moss (owner's choice).** DESIGN.md section 5 draws a gauge on a state block in the block's text colour with a white empty part. On brick and moss the text colour is white, so the pot would be solid white at every level. The owner compared captures of a transparent empty part and a translucent (30 % alpha) white one, and chose transparent over both that and the spec-literal white: on white-text blocks the empty part shows the block colour, with a white outline and fill (white on brick 5.54:1, on moss 6.37:1; checked in `ContrastTest`). Sky, marigold and surface follow the spec as written. A full gauge fills to the rim line.

## D33. Glyphs (PR #20)

Six vector drawables from the add-plant mockup's SVGs. Stems are drawn as 3-unit round-capped strokes, because the mockup's zero-width stems left the fern blank. The succulent rosette is scaled 0.85 about its base so it fits the 48-unit box. A plant with no archetype, or an unknown one, gets the leafy glyph; the owner can change this fallback. On the moss-tint chip the glyph uses the fixed dark ink, because moss-tint is the same in both themes and the dark theme's light ink would not show on it.

## D34. Navigation (PR #21)

One ⋮ menu in the top bar holds Places and Settings, rather than two icons, because the app has no icon assets and the menu keeps the bar uncluttered. The two tabs are plain selectable boxes in theme roles, not Material's NavigationBar, for the same reason. A place that still has plants cannot be deleted: `Garden.deletePlace` would delete its plants too, so the app names them instead. Delete with Undo hides the item and deletes it only when the snackbar closes without Undo; the snackbar is `SnackbarDuration.Short`, because Material makes a snackbar with an action indefinite, so the delete would never run. If the activity is recreated while the snackbar shows, the delete is dropped and the item comes back (safe direction). A delete that fails brings the item back and says so.

## D35. Alert events, Done and Dismiss

D33 and D34 were not on `main` when this was written, so this entry is D35.

**Grouping.** Today shows one alert card per weather event (`docs/DESIGN.md` section 5, AlertCard). `alertEvents(statuses, today)` in `data/.../AlertEvents.kt` turns each plant's per-day alerts into events: one kind over a run of consecutive days, with every plant that has that kind on any of those days. Root-freeze caution and strong are one kind, cold; the event's severity is its strongest day. Heat, heavy rain, wind and waterlogging are the other kinds. A day without the kind ends the run, so the same kind on Mon-Tue and Thu is two events. Plants in different places share an event, because the card names plants, not places. Days before today are ignored. The function is pure; storage is separate.

**Done and Dismiss (owner's decision).** The card has two buttons. Done ("I protected the plants") hides the event for its whole range; it shows again only if it gets more severe (cold caution to strong) or a plant that was not in it at Done time joins it. Dismiss ("not now") hides it for the day it was pressed; it shows again the next day if still forecast, and at once if it gets more severe the same day (a frost warning hidden by "not now" is the dangerous case). Pressing Done again on an event that came back replaces the earlier Done, so the new severity and plants are the baseline.

**Event identity.** A stored Done or Dismiss matches an event of the same kind whose date range overlaps the stored range. Kind plus start date was rejected because a refresh that drops or adds the first day would lose the Done; kind plus plant set was rejected because a new plant joining must bring the event back as the same event, not hide it as a different one. When a Done matches an event that now ends later, the stored end moves to the event's end, so an event extended by a refresh (Mon-Wed to Mon-Thu) stays hidden until its new end rather than reappearing on Thursday. The cost of overlap matching: a new event of the same kind that touches a Done event's range is treated as the same event, and is hidden unless it is worse or reaches a new plant.

**Storage.** One DataStore Preferences key, `alert_acks`, holding a JSON list of `{kind, start, end, severity, plantIds, dismissedOn}` (`dismissedOn` null for Done). No database change. Each read prunes entries whose range ended before today and dismissals from earlier days, in the same DataStore transaction, and writes only when something changed: a garden with no alerts stores nothing. An unreadable value counts as no entries, so the alerts show again instead of the app failing.

## D36. Care-data pin moved to the indoor archetypes

The `overgrown-data` submodule moves from `06d0079` to `7756c25` (data PR #7), which marks the four indoor archetypes `reviewed`. The compiler ships only `status: reviewed` entries, so the asset now holds five archetypes: `hardy-potted-conifer`, `indoor-epiphytic-orchid`, `indoor-moisture-loving`, `indoor-succulent`, `indoor-tropical-foliage`. The species entries (`dracaena-trifasciata`, `chamaecyparis-lawsoniana`) stay draft and are not in it.

`CareDataPinTest` (in `:data` jvmTest) reads the pinned YAML and asserts exactly those five archetypes are reviewed and none is draft, and that the snake plant species is draft. It tests the source files rather than the compiled JSON because the compile task lives in `:app` and a test in `:caredb` or `:data` cannot reach it without a build change; the compiler's only filter is the same `status` field. The compiled `caredb.json` was also inspected once by hand and holds the five ids and no species. The older tests use inline fixture JSON and did not assert the shipped set, so none needed updating.

## D37. CI off until close to V1 (owner's decision)

The owner asked to switch CI off and drop it as a merge requirement until the app is close to V1, because each CI run took about 12 minutes and every fix round or merge of `main` triggered another, which made iteration slow. The `CI` workflow is disabled in GitHub (`gh workflow disable CI`; the workflow file is unchanged, so `gh workflow enable CI` restores it). `.nonslop.toml` sets `[merge] allow_no_ci = true`, so the coordinator's merge check accepts a pull request with no checks. Every builder brief still requires the full test command (`./gradlew build :engine:compileKotlinIosArm64 :engine:compileKotlinIosSimulatorArm64`) to pass locally, and the reproducible-build check (D7) does not run until CI is back. Re-enable both before the first beta.

## D38. Add-plant wizard

The single add/edit plant form is replaced by four steps (`ui/AddPlantWizard.kt`, `docs/DESIGN.md` section 6): what plant, where, the pot, sun and rain. Editing a plant opens the same steps filled in, with Save on every step. `EditPlantScreen` is removed; `EditPlaceScreen` stays for the Places list. No schema change.

**Pot geometry.** The pot is modelled as a frustum whose base is 0.75 of the top width, with height over top width 0.5 (shallow), 0.9 (standard) and 1.5 (tall). Litres = pi h (D^2 + Dd + d^2) / 12 / 1000. A 20 cm standard pot comes to about 4.4 litres. These are geometry, not care data, so they sit in the UI file. The width is not stored: the wizard stores the computed height in `potHeightCm` (which the engine already uses for the column height), and editing reads the width back from it, or from the volume for plants saved before the wizard. A stored volume more than 1 % off the computed one is shown as the Advanced litres override. Stored numbers are shown to six significant digits, so typed values such as 0.25 L come back as typed. Saving an edit keeps the stored volume, height and plant width unless the width, shape, litres or plant width field differs from what was shown; only then are they computed again. Widths of 0, empty, or above 300 cm are refused, for the pot and for the plant.

**Step 1.** The name search covers species (common and accepted names) and, because no species ship yet (D36), archetype names too. Picking a result fills the name, shows the pick as a moss row with Change, and stops searching while the name is edited, so "No match" never shows under a pick. A typed name with no match is kept as the name. Herb has no archetype, so picking it means the general care rules. Selected tiles are moss with a check mark and no border (DESIGN wins over the mockup's outlined tile).

**Step 2.** No places of the chosen kind means the new-place form shows at once. The new place asks a name and a city; coordinates are only under Advanced. "Use my location" (DESIGN section 9, item 2) is not in this slice. A failed city search says it cannot search right now. A new outdoor place triggers a weather refresh on save, as `EditPlaceScreen` does, but the screen leaves as soon as the plant is written: the fetch runs in a scope that outlives the screen, and a failed fetch is only logged (Today already shows a failed fetch).

**Step 4.** Exposure is the place's, so answering for an existing place changes that place; when other plants share it the step names them. Rain Yes / A little / No / Not sure stores OPEN / PARTIAL / COVERED / PARTIAL; wind Yes / No / Not sure stores EXPOSED / SHELTERED / NORMAL. "Not sure" is not recorded separately yet (DESIGN asks for it; it needs a column, so it waits for a schema change). Indoors, "Does sun fall on the leaves?" Yes / A little / No / Not sure sets the light class to DIRECT / HIGH / MEDIUM / MEDIUM, which the light choices and the light check can then change. Changing an indoor place's class clears its stored lux, which the engine would otherwise use in place of the class (`WaterBalance`), as `EditPlaceScreen` does.

**Not asked.** Root-bound and the place's dry-air flag are not wizard questions; editing keeps their stored values.

**State.** All answers and the step are saved with the instance state, so rotation and process death keep them. Back on step 1 leaves without saving; system back goes to the previous step. Save is idempotent: the written plant's id is kept in the saved state and a created place becomes the selected place, so saving again after a rotation updates them instead of adding another. Editing a plant deleted elsewhere says so and offers only Back. A stored species this build's database lacks shows the stored name as the pick, without searching.

## D39. Settings: reminder time, theme, import confirmation, weighing

Settings now holds what `docs/DESIGN.md` section 6 lists, with the owner's answers S1-S3 (`docs/STATE.md`). New keys in the existing DataStore: `reminder_minute` (minutes after midnight), `theme` (`SYSTEM`, `LIGHT` or `DARK`) and `weighing`. A missing or unreadable value reads as the default.

**Reminder time.** One time a day, default 08:00 (S2), for every watering prompt (water, soil check, repot-or-water-daily) and for the feeding and repotting reminders: the owner asked for one reminder time, so the 09:00 they used before is replaced, not kept beside it. The winter soil check at 12:00 is dropped rather than moved to the chosen time plus three hours: it was a fixed midday window, and an offset from a time the person picks (say 20:00) lands somewhere meaningless; one time is also what the owner asked for. Weather alerts stay at 18:00 the evening before, because their point is time to move or cover pots before the night. Changing the time reschedules all pending work at once. A prompt or reminder whose time today has already passed waits for the same time tomorrow instead of posting at once; before, any prompt for today was posted within a minute on every reschedule after 09:00, which also meant every app resume posted it again. A watering prompt is now recorded as shown for the day (one SharedPreferences value per plant, the last day shown, so nothing accumulates), and neither the scheduler nor the worker posts it again that day. After posting, the job arms the next day's at the chosen time, so an unanswered prompt comes back each morning without waiting for the daily refresh; a reschedule that finds today's prompt already shown arms tomorrow's too. A prompt shown yesterday and still unanswered keeps its daily slot: if a late job or a reschedule means that slot has passed today, it is posted at once rather than skipped to tomorrow, so an ignored prompt never drops to every other day. The shown-prompt record is cleared on import (plant ids are reused) and for plants that no longer exist. The cost: a prompt that first becomes due after the chosen time (a forecast change found by the daily refresh in the afternoon) is notified the next morning; the Today screen shows it at once.

**Theme.** Follows the system by default, with Light and Dark as choices (S3). The choice is read before anything is drawn, so a chosen theme does not flash the system's first, and a change applies at once without restarting the activity. The system bar icons follow the app's theme, not the system's. No units switch: the app is metric only (S1), and Settings says so in one line.

**Import confirmation.** Import opens a brick dialog ("Replace your plants?") before the file picker; Cancel, back and a tap outside leave everything as it is, and Cancel is the filled button.

**Weighing.** Pot weighing (`DESIGN` 9.11, D31.11) has its own switch in Settings; it shows the weighing card on each plant's page, and the engine does not use the weights before V1. Until the switch is first set it follows developer mode, which showed the card before, so a phone that had developer mode on keeps the card. Developer options remain only for the calibration CSV export.

## D40. "Use my location" from an offline city list

The add-plant wizard's new-place form for an outdoor place has a "Use my location" button (DESIGN section 9, item 2; D38 left it out). Only a tap asks for permission, and only `ACCESS_COARSE_LOCATION`; the manifest declares no fine or background location, and a Robolectric test reads the merged manifest's requested permissions to keep it so. One fix is taken with `LocationManagerCompat.getCurrentLocation` (framework `LocationManager`, no Google Play Services; androidx.core covers API 26-29 with a single update). The provider is the first enabled of fused (API 31+), network, GPS. No fix within 10 s, location off, or the permission taken away all give one short message and leave the fields as they were; a denied permission gives another and the city search still works. Nothing is saved while waiting: a rotation cancels the request with the screen's scope, and the button is there again.

**Rounding.** The fix is rounded to two decimals of a degree (at most about 1.1 km north-south, less east-west) before anything is kept, which matches the existing "about 1 km" privacy note. The rounded values are what the latitude and longitude fields hold and what the place stores.

**Nearest city.** A plain haversine (6371 km sphere) over every entry of the list, no index: about 7,300 entries take well under a frame, and only on a tap. Within 50 km the label is the city and country ("Near Belgrade, Serbia" through the existing `wizard_city_picked`); farther away (at sea, remote places) the coordinates are still used and the label adds the distance, "Near Horta, Portugal (1408 km)", so it does not claim the person is in that city. A place name the person already typed is kept (owner decision W2); an empty name is filled with the city's name only within 50 km, since a far city is not a fitting name, and then the person names it.

**City list (owner decision W1).** Natural Earth 1:10m Populated Places, simple version, 5.1.2, from https://www.naturalearthdata.com/downloads/10m-cultural-vectors/10m-populated-places/ (file `ne_10m_populated_places_simple.zip`, served from https://naciscdn.org/naturalearth/10m/cultural/ne_10m_populated_places_simple.zip, SHA-256 `2963ee08f7743f13f37d5243acd77a2f7a510e26a36c7e04b920f1b381f2b251`). The terms page (https://www.naturalearthdata.com/about/terms-of-use/), checked for this slice, says: "All versions of Natural Earth raster + vector map data found on this website are in the public domain." and "No permission is needed to use Natural Earth." and "Crediting the authors is unnecessary." `tools/ne_cities.py` (Python standard library only) reads the zip's `.dbf` table and writes `app/src/main/assets/cities.tsv`: one line per place with `name`, `adm0name`, latitude and longitude to two decimals, tab-separated, sorted, duplicates dropped. Rebuild with `python3 -I tools/ne_cities.py <zip> app/src/main/assets/cities.tsv`. The asset has 7,342 lines and is 235,258 bytes; the raw download is not committed.

## D41. Today matches the mockup (owner's choice)

Between current `main` and PR #26 (`claude/today-look`, opened from an older `main`), the owner chose "whichever is closer to the mockup" (`docs/design/mockups/today.html`). PR #26's look is ported by hand onto current `main`; PR #26 itself is not merged.

- **Buttons on a state block are white with dark ink in both themes.** This covers the soil answers (Wet, OK, Dry), the alert card's Done and the Cancel of the brick import confirmation in Settings. DESIGN.md section 5 says secondary buttons on a block use the surface fill, which in the dark theme drew dark buttons on marigold and brick. The mockup draws them white, and the owner chose the mockup, so this departs from DESIGN.md section 5 on purpose. The fill and ink are one token, `BlockButton` in `Theme.kt`.
- **Taken from PR #26:** an icon per alert kind (cold is the mockup's six-arm asterisk; heat, rain and wind), the alert sentence in label weight (16/600), a solid moss chip with a white glyph on resting tiles (DESIGN.md section 9.8), the top bar and tabs on the ground colour, Today's title at display size (44/800), and page padding 20 and item gap 10 from the spacing tokens instead of 16 and 12.
- **Kept from `main`:** the alert sentence as `main` writes it ("Move Boris against the wall."), which is the mockup's wording; the second button "Dismiss" and its behaviour (Done hides the event's range, Dismiss hides today only, D35), not PR #26's "Not now"; and all of PR #27's alert logic (one card per event, grouping, Done and Dismiss wiring). `main` is already what the mockup shows there, and PR #26 predates it.

## D42. Notification minors from #10, #27 and #32

- **A prompt that cannot be posted** (notifications off, permission revoked) arms tomorrow's job at the chosen time, exactly once per run, so it neither waits for the daily refresh nor retries in a loop. It is not recorded as shown.
- **Import keeps shown prompts of the same plants.** Import keeps the file's plant ids, so an id alone does not say whether it is the same plant: a file from another phone can reuse id 1 for another plant. A plant whose id, name and acquired date are all unchanged by the import keeps its "prompt shown today" record, so today's prompt is not posted again; every other id starts clean, as before. A restored backup of the same garden therefore repeats nothing; a different garden is prompted afresh.
- **Posted alert events are read, checked and written under one process-wide lock.** `postEvent` checks, posts and records inside it, so two workers at once post an event once; the database read stays outside the lock.
- **The "overlap split case" (#27).** A refresh can split one posted event at a milder middle day into two events, both covered by the one notification. Done or Dismiss on that notification used to store the answer for the first part only, leaving the second on Today though the person had answered it. It now stores it for every visible event the notification covers (matched as `alreadyPosted` matches, so a part that got worse still stores nothing).
- **No prompt or reminder at night.** A prompt or reminder job that runs between 22:00 and 07:00 local time more than 3 hours after the chosen time last came round was held up (Doze, phone off). It posts nothing and is armed again for the next occurrence of the chosen time. A chosen time at night is still honoured: a job within 3 hours of it posts. The rule needs no stored schedule, because these jobs are only ever armed at the chosen time.
- **BigTextStyle stays on every prompt.** Text that fits reads the same expanded and collapsed, and the notification expands anyway because of its action buttons. A single long sentence (large font, narrow screen) would be cut to one line without it, and "more than one sentence" cannot tell whether text fits. No change.

## D43. Polish after the wizard, location and Places fixes

Small fixes found in review of #21, #25, #29, #31 and #33. Each has a test or a re-recorded golden.

- **Wizard save.** An exception thrown while saving no longer crashes the app: the wizard stays open with its answers and shows "Could not save the plant. Try again." Cancellation is still passed on. A second tap on Save that lands before the disabled button is drawn does nothing, so a double tap saves once.
- **Pot widths over 300 cm on edit (amends D38).** A typed pot width must still be at most 300 cm. A width loaded from an existing plant and left as it was is accepted at any positive value, so a plant stored before the limit (or imported) can be edited and saved. Exactly 300 is accepted either way. A stored 301 left untouched saves unchanged; changing it to any other width above 300 (for example 302) is refused with the usual message, as on a new plant.
- **Location without GPS (amends D40).** The provider list is fused (API 31+), then network. GPS is dropped: the app asks only for approximate location, which does not cover GPS, and asking GPS for a fix without fine permission throws. With only GPS on, or location off, the person gets the "could not find your location" message and the fields stay as they were.
- **Dates.** `Texts.date` writes the day without a leading zero, "4 Nov", everywhere it is used: plant history lines and week headings, the "forecast fetched" line on Today and calibration entries.
- **Delete buttons.** Every delete is one `DeleteButton`: brick fill and brick text (DESIGN section 5). Each is followed by an Undo (history entries, list rows, photos) or behind a confirmation. Deleting a whole plant from its page used to happen at once with no Undo; it now asks "Delete Boris? Its history and photos go too." first, with Cancel.
- **Learning dots.** Empty dots use the `outline` token in both themes. `ground` nearly matched the dark surface, so the empty dots disappeared; in light the empty dots are now a little darker than the mockup's.
- **Choice chips.** At 1.3x font scale a long chip label wraps to two lines inside a taller chip, and chip rows keep a gap, instead of clipping the second line.
- **Places.** A test now holds the plants query back and shows that no Delete is offered until the plants are known, so a delete cannot skip the in-use check (#33).

## D44. Screen transitions, three variants to choose from

Screens no longer swap at once. Three variants are built so the owner can compare them on the phone. They are chosen under Settings > Developer options > Transitions (Shared, Slide, Fade). The choice is stored in `Settings.transition`, and the default is Shared. The choice stays a developer option until the owner picks one; the other two then go.

- **Shared.** Opening a plant from a Today card, a resting tile or a Plants row grows the card into the plant screen's moss name block. The plant's name and glyph move into place, and the two screens crossfade around them (`SharedTransitionLayout`, `sharedBounds` keyed `card/plant:<id>`, `name/…`, `glyph/…`). Back reverses it. Every other push and pop uses Slide.
- **Slide.** The pushed screen slides in from the right over the old one, which moves 20% of its width to the left. A pop is the same in reverse, with the leaving screen kept on top.
- **Fade.** Material fade through: the old screen fades out over the first 35%, then the new one fades in while it grows from 92% scale.
- **Tabs.** Today and Plants always crossfade, whatever the variant. The new tab fades in over the old one, which stays opaque until the end; fading both at once let the background show through and dimmed the tab bar halfway. No shared elements run during a tab switch: Today and Plants show the same plant under the same keys, and Shared would otherwise morph a Today card into its Plants row.
- **Timing.** Pushes and pops take 300 ms (Material `medium2`); the tab crossfade takes 200 ms (`short4`). Moves use emphasized easing, `CubicBezier(0.2, 0, 0, 1)`. Fade through uses emphasized decelerate `(0.05, 0.7, 0.1, 1)` coming in and emphasized accelerate `(0.3, 0, 0.8, 0.15)` going out. The values live in `Motion` in `Theme.kt`.
- **Predictive back.** The shown screen follows the top of the back stack through a `SeekableTransitionState`. The system back gesture (`PredictiveBackHandler`) drags the pop with the finger. Letting go completes it. A cancelled gesture plays the pop backwards from where the finger was, then rests on whatever is on top of the stack by then.
- **Remove animations.** When the system animator duration scale is 0, the screen is drawn without the animated container and changes on the next frame. The scale is read again each time the app resumes, so changing it in system settings takes effect on return.
- **The tabs moved into the two tab screens.** They were the Scaffold's bottom bar, so a pushed screen could not slide over them. The snackbar is offset by their height and its shadow is clipped at their edge, so it sits and draws where it did before; the goldens are unchanged.
- **A second tap pushes once.** A screen's buttons act only while that screen is the top of the stack, so a second tap on a card that is already leaving does nothing. Its back buttons work the same way. A leaving screen also turns off its own back handlers (the wizard's, through `LocalScreenIsTop`), so a back press during a pop goes to the screen below instead of being swallowed by the screen on its way out.
- **The choice is read in the background.** Until the stored value arrives (a few milliseconds after start), Shared is used.
- **Edges.**
  - Back during a push ends on the screen under it.
  - Rotation in the middle of a transition restores the saved stack and shows its top without animation.
  - A plant opened from a notification starts with the plant on top, so it has no enter animation.
  - Deleting a plant from its own page pops like Back. The leaving page may lose its body as the plant goes.
  - Shared with a card that is partly scrolled off screen still grows from where the card is, including the part off screen; it looks right. A card scrolled fully out of the list is not composed, so there is nothing to grow from; the plant screen then crossfades in alone.

## D45. Shared is the transition; test builds are optimised

The owner tried the three variants of D44 in a release build and kept the default: "The transitions in the app as it stands look ok". Shared is now the only transition.

- **The switch is gone.** The variant enum, `Settings.transition` and the Settings > Developer options > Transitions row are removed, with the Slide and Fade code. Opening a plant from a list still grows its card into the plant screen; every other push and pop slides, as it did under Shared. Tabs, predictive back, `LocalScreenIsTop` and the timings are unchanged.
- **A stored choice is ignored.** Phones that stored Slide or Fade keep a `transition` key in their preferences. Nothing reads it, so the app starts with Shared; no migration removes it, since an unused string costs nothing.
- **One tree with animations removed.** D44 drew the screen in a plain box when the animator duration scale was 0, so changing the scale while the app was away swapped the whole tree on return and dropped every screen's unsaved state (an open menu, a dialog). The animated container now stays; with the scale at 0 its specs are empty, no shared elements run, and each change of the back stack snaps the transition in the same frame, so the new screen still shows on the next frame.
- **Beta build type.** Debug builds felt janky on the owner's phone and a release build of the same code was "good now". `:app:assembleFossBeta` builds the release configuration (R8, resource shrinking, the same `proguard-rules.pro`) signed with the debug key and under the same application id, so it installs over the debug builds already on the phone. The release build type is unchanged. Test APKs are built this way from now on.

## D46. A one-of-several choice reads as radio buttons

DESIGN section 8 asks that state is announced in words. Material's `FilterChip` announces itself as a checkbox, which tells a TalkBack user they may tick several. Every chip row in the app (`Choice`: theme, pot material, light, place kind, rain, wind) takes exactly one answer, so each chip now says "radio button" inside a selectable group, as the wizard tiles already did. The answers in the history entry dialog (Wet / OK / Dry / Bone dry) do the same: each says whether it is the chosen one, where before only the chosen one carried a state. Nothing drawn changes.

`TalkBackTest` guards this: every tappable node on every screen and dialog must have words, and tabs, tiles, chips, switches and the gauge and day strip must expose their role, state or data.

## D47. Care-data pin moved to the outdoor archetypes

The `overgrown-data` submodule moves from `7756c25` to `ec9efde` (data PR #9), which marks `outdoor-mediterranean-shrub`, `outdoor-tender-perennial` and `outdoor-fruiting-vegetable` `reviewed`. The compiled asset now holds eight archetypes (the five of D36 and these three) and still no species. `CareDataPinTest` asserts those eight ids; flipping any of the three new ones to draft fails it.

The new archetypes are reached through the wizard's name search (D38), which matches the archetype's name only: "Outdoor fruiting vegetable" is found by "fruiting", not by "tomato", which appears only in its description. They use the leafy fallback glyph for now; outdoor glyphs and "pick by look" tiles for outdoor types are a later, separate slice, so this bump changes no production code.

## D48. Leftover review minors

- Place delete (#21): `Garden.deletePlace` checks for plants inside the same write transaction as the delete and returns false, changing nothing, when one is there. A plant added between the screen's check and the delete is no longer lost with the place; the caller (`PlacesScreen`) already ignores the result and behaves as before. Superseded in part by D176: a plant inside a spot for the winter keeps it in use too, and the screen now reads the result.
- Reminder day (#35): a reminder job carries the day it was armed for, and its once-a-day record and its unique name use that day, not the day it happens to run. A job that runs after midnight still belongs to the day it was meant for.
- Night rule (#35): a test now covers feed and repot reminders being held at night and posted when not late, as watering prompts already were. The reminder job's logic moved from `NotifyWorker` to `Scheduler.runReminder` so it can be tested without a work-testing dependency.
- Wizard location test (#36): the fake location fix is set before the wait, so `waitUntil` observes the result and can fail.

## D49. Care-data pin moved to all twelve reviewed archetypes

The `overgrown-data` submodule moves from `ec9efde` to `764d914` (data PR #11), which marks `outdoor-annual-bedding`, `outdoor-hardy-flowering-shrub`, `outdoor-leafy-herb` and `outdoor-tender-evergreen` `reviewed`. The compiled asset now holds twelve archetypes and still no species; the species drafts `dracaena-trifasciata` and `chamaecyparis-lawsoniana` stay out. `CareDataPinTest` asserts the twelve ids; flipping any of the four new ones to draft fails it.

As in D47, the new archetypes are found by name only (D38): "Outdoor leafy herb" by "herb". They use the leafy fallback glyph; this bump changes no production code.

## D50. The brief is in the repository; CI back on main pushes only

The owner committed the brief as `docs/BRIEF.md` (previously only outside the repository as `OVERGROWN_MASTER_PLAN.md`). Section 10 there defines the gates and their exit conditions.

CI comes back in a cheaper form, on the advisor's answer to the status report (accepted by the owner): the `CI` workflow runs the full `check` job and the reproducible double build on pushes to `main`, on `v*` tags and on manual dispatch, no longer on every pull request. Merges stay fast, `main` is checked within minutes of each merge, and reproducibility is never more than one merge stale. The local full test command stays the pull-request gate, so `.nonslop.toml` keeps `allow_no_ci = true` (pull requests have no checks to wait for). This replaces D37's "off until close to V1".

## D51. Repot advice once per pot (PR #51)

**Repot advice is given once per pot.** The sim report showed 11.4 repot prompts per plant-year for Belgrade indoor. All of them came from one of 30 plants, which got 3434 prompts in 3653 days. That plant really outgrows its pot (true use 445 ml/day against 451 ml capacity), so the advice was right but repeated every day. The repeats also blocked every check-in, which froze K. The engine now gives "Repot or water daily" once for a pot (`EngineState.repotAdvisedFor`) and then falls back to the normal rules. It is given again after a Repotted event, or when the plant's pot changes. A move does not repeat it, because it changes the plant's water use, not what the pot holds. Whether the advice was given is judged with the K at the start of the day (`kAtDayStart`), so an answer later in the day cannot mark it as given before it was shown. After the change, the plant gets 1 repot prompt in ten years, and Belgrade indoor repot prompts go from 11.4 to 0.0 per plant-year.

Follow-up: `data/Planner` replays history with the current pot, so a pot edit without a Repotted event, or a backdated acquisition date, could mark the advice as given before it was shown. The harness half (the dry-out error pooled over all refills, which made Belgrade indoor read 0.0) is resolved by D64. The Planner half is resolved by D65: nullable `addedOn` and `potChangedOn` plant columns with an AutoMigration.

## D52. Boris voice (PR #53)

**Boris voice.** The app has two voices: Plain and Boris. Boris is the default. Boris is the app's mascot: a false cypress (*Chamaecyparis lawsoniana*) in a black 0.5 L nursery pot on a covered balcony in Belgrade. He is dry, short and against overwatering. He speaks for the app; the user's plants never speak.

*Architecture.* Every voiced string has a plain string that is always complete, and a twin `<plain_key>_boris` in `strings_boris.xml` with the same placeholders in the same order. The bool `boris_voice_available` (true in `values/`) says whether a language has Boris lines. `Voice.string` / `Voice.plural` return the twin only when Settings, Voice is Boris and the flag is true. In every other case, including a missing twin, they return the plain string. Twins are listed in an explicit map in `Voice.kt`, not found by name at runtime, so resource shrinking keeps them. Compose reads the voice from `LocalBoris`. Notifications read it from Settings when they are posted. There is no Boris image and no large notification icon.

*Hard rules.* (1) The action comes first; the dose, the plant name, the time and any warning are identical to the plain string. (2) Notification titles never change. (6) Boris adds no care advice. The reference for rule 6 is the approved sample lines in `docs/reports/advisor-status.md` (Voice guide): a Boris line may restate what the plain twin or the engine says and add flavour, never a care fact or instruction of its own. (7) No Boris for toxicity, safety, data loss, permissions, privacy or legal text. Rules 1 and 7 are enforced by tests on placeholders and on a protected set of keys, and rule 2 by a test over every notification kind.

*Scope of the first copy.* Today's resting lines and empty states, the Plants and Places empty states, forecast stale and failed messages, and notification bodies for watering, soil check, repot, weather alerts and the stale forecast. Feed and repot reminder lines have no twins. The alert cards on Today and the plant screen use the plain advice; only the notification body is voiced. The Voice control is two chips like Theme, not a switch.

*Known risk.* A user may name a plant "Boris". A plain line such as "Move Boris against a wall." or a tile titled "Boris" could then read as the mascot speaking or being spoken about. The voice never puts Boris's name into a line, so the name only appears where the user put it.


## D53. Care-data pin moved to the first four reviewed species (PR #55)

The `overgrown-data` submodule moves from `f708cbf` to `fd05404` (data PR #13), which marks `ocimum-basilicum`, `buxus-sempervirens`, `citrus-limon` and `impatiens-walleriana` `reviewed`. The compiled asset now holds the twelve archetypes and these four species; `dracaena-trifasciata` and `chamaecyparis-lawsoniana` stay draft and out. `CareDataPinTest` asserts the four species ids; flipping any of them to draft fails it.

- **Fallback.** The data schema says a missing species field inherits from the archetype and an explicit null means unknown and does not inherit. The data compiler already applies this to a species' top-level groups, so the app takes those values as they are: basil's explicit-null `winter_rules` gives the engine default (off), not the leafy-herb group's true. Context blocks hold values that apply only in that context, so the app now fills each block field by field from the species' top-level values when it parses the asset; a field the block sets, even to null, wins in that context. The lemon's indoor ideal range (explicit null) therefore stays unknown indoors and its `frost_free` class still holds there and in a pot outdoors. Plants created from archetypes are unchanged.
- **Search.** Name search stays as D38 built it: species by every common name in the asset (English, German, Serbian) and the accepted name, then archetypes by name, case-insensitive substring, at most eight rows. When a species and its archetype both match, both are shown, species first: the species row shows the common name that matched with the accepted name under it, the archetype row its own name. Picking the species stores the species and its archetype; picking the archetype stores only the archetype.
- **Glyph.** A species plant uses its archetype's glyph through `glyphFor`. The outdoor archetypes, including `outdoor-leafy-herb`, still fall back to the leafy glyph (D33); mapping basil's group to the herb glyph is left to the owner (DESIGN.md: one glyph per archetype).
- **Toxicity.** All four species ship toxicity `unknown`, and the app shows no toxicity anywhere yet, so nothing can show as safe; a test asserts every shipped species reads as `UNKNOWN`.
- Running the wizard twice for the same species creates two plants: nothing in this change touches how the wizard saves.

## D54. Gate mapping

The repo's milestone labels G1 to G6 (used in D15 to D30 and in the advisor report) are mapped to `docs/BRIEF.md` section 10, which is now the reference. Each gate closes only when every exit condition holds.

- **G0 Foundations.** Exit: CI with build, tests, licence check, iOS compile and the double build; the MET Norway acceptance file. Status: set up (D50, `docs/acceptance/met-norway-2026-11-23.md`). The double build is intermittently non-deterministic (STATE); that blocks G6, not G0's setup.
- **G1 Engine.** Exit: section 11 fixtures and property tests pass; the harness reports both models. Status: met as far as checked (`:engine`, `:engine-sim`, the full test command passes, `docs/reports/sim-report.md`); coverage of BRIEF section 11 by `FixtureTest` and the property tests was not checked.
- **G2 Care data.** Exit: validator in CI; asset built in Gradle from the pinned submodule; the owner has reviewed the Chamaecyparis entry. Status: not met. The asset builds from the pin (D36, D47, D49, D53), but `species/chamaecyparis-lawsoniana.yaml` is still `status: draft` in the data repo. Whether the data repo's CI runs the validator: unknown.
- **G3 Personal use, outdoor.** Exit: the owner's cypress runs on the ADB-installed app with forecast, notifications with actions, frost, heat, rain and wind alerts, rain-exposure setting, export and calibration mode. Status: features merged; the owner's on-device confirmation of each item: unknown.
- **G4 Indoor.** Exit: indoor plants run; each weighed pot has several complete dry-down cycles logged; export and import round-trip. Status: open. Indoor and export/import are merged. G4 stays open until the owner logs several complete dry-down cycles per weighed pot; he now has a 1 g scale and starts weighing Boris.
- **G5 Proof.** Exit: baseline comparison and the archetype test, written up and published in the repository whatever they show. The baseline comparison is the section 10 metric list over both models, against the scale measurements; the archetype test runs every reviewed species with and without its entry. Status: not started (no scale data; the archetype run is not built). Four species are reviewed (D53).
- **G6 Hardening.** Exit: onboarding, accessibility, battery-saver guidance, privacy policy, disclaimers, store metadata; reproducible build verified. Status: partly (D31 to D46; `docs/PRIVACY.md` is a draft; the reproducible build is not verified).

Earlier entries that say "G5's kitchen-scale data" (D15, D18, D25) mean the weighing log that closes G4 and feeds G5.

## D55. Weather credit on the plant screen; Herb glyph for herbs (PR #58)

- The plant screen shows the weather credit under the day strip, for outdoor places with a stored forecast only, with the same provider choice and link form as Today. Reason: CC BY 4.0 attribution where Open-Meteo data is shown; indoor plants and never-fetched outdoor places show nothing from Open-Meteo. The Plants list's water gauges are model state, not shown forecast data, so they carry no credit.
- `outdoor-leafy-herb` uses the Herb glyph (supersedes D33's Leafy for herbs).

## D56. The credit names the providers of the data shown

D55 credited the provider of the newest stored weather row anywhere, but fallback to MET Norway is decided per place, so one place's fetch could set the credit on another place's screen. Each weather row stores its provider, so the credit now comes from the rows of the places shown.

- **Plant screen.** Credits every provider with stored days at the plant's place. A place whose range fell back part way has days from both and credits both.
- **Today.** Credits every provider with stored days at any outdoor place it shows, one credit line per provider, each linking to its own source, in the existing string style. No outdoor place or no fetch: no credit, as before. Lines are in provider-id order (MET Norway, then Open-Meteo), so they do not swap with each fetch.
- **Accessibility.** The credit has the button role, as the links in Settings (`TextButton`) do, so TalkBack announces it as something to activate.
- **Test hook.** The plant screen sets a semantics property (`WeatherProviders`) once its provider lookup has finished, empty for none. Accessibility services ignore it; it lets a test tell "no credit" from "not looked up yet" without sleeping.

## D57. Unknown engine flags in an outdoor pot (PR #59)

Decision (coordinator, final): an unknown `root_freeze_alerts` counts as ON for a plant in an outdoor container (a spurious alert costs a tap; a missed one can kill the plant). An unknown `winter_rules` keeps the engine default it has today unless the test shows it removes a cold or frost alert, in which case it is also ON for outdoor containers. Indoor and in-ground behaviour unchanged. Known values (true/false) are always used as given.

- `winter_rules` changes the watering action only (winter holds and checks in `Engine.action`). It does not touch `forecastAlerts`, so an unknown value removes no cold or frost alert (`winterRulesDoNotChangeAlerts`). It therefore stays at its default, false. Watering is held on a frost night (`FROST_HOLD_MIN_C` 1 °C) with or without winter rules; that is an action, not an alert.
- Archetypes: only 4 of 12 (hardy-potted-conifer, outdoor-hardy-flowering-shrub, outdoor-mediterranean-shrub, outdoor-leafy-herb) set these flags, all to true. The other 8 have no engine block, so the flags are null and root-freeze alerts are on when such a plant is placed outdoors.
- In-ground: the engine has no in-ground place, so nothing changes.
- At the time the engine read neither `min_temp_c` nor `frost_class`, so a tender plant got no alert between its minimum and the root-freeze threshold. D58 closes that gap.

## D58. Cold and frost alerts for tender plants

The engine now reads `min_temp_c` and `frost_class` for the plant's context (`Planner.profile`, D53). Outdoor plants only; indoor plants get no cold alerts, as before.

- **COLD (caution):** forecast `tMinC` below the plant's `min_temp_c`. Unknown minimum: no cold alert.
- **FROST (strong):** forecast `tMinC` at or below `FROST_ALERT_C` (2 °C, PRIOR) for frost class `tender` or `frost_free`. `light_frost`, `hardy` and `very_hardy` get none: root freeze covers their pots. Unknown class: no frost alert. 2 °C rather than 0 °C because the forecast is air temperature at 2 m, and on clear, still nights leaves and pots cool below the air, so frost can reach a plant while the forecast minimum is still above zero. A lemon (`frost_free`, minimum unknown) in a pot outside at 2 °C gets a frost alert.
- **One cold alert per plant per day**, the strongest: frost, then root freeze strong, then cold, then root freeze caution. At the same level the plant's own limit wins over the pot's, because bringing a plant in or covering it also protects its roots, while root-freeze advice ("move the pot against a wall") leaves a tender plant's leaves in the frost. So a tender basil on a -12 °C night gets the frost alert, not root freeze strong. The same order picks an event's severity when several plants share one cold card (`AlertEvents.precedence`); acks and "notify again" still compare only the two levels, caution and strong, so cold turning to frost shows and notifies again.
- **One kind.** Cold and frost are the cold kind (the asterisk icon), so a day never shows a second card for the same plant.
- **Words.** Cold: card "Cold nights Tue-Wed. Bring Basil indoors or cover for the night.", notification title "Cold Tue-Wed: Basil". Frost: card "Frost Tue-Wed. ...", title "Frost Tue-Wed: Basil". The plant screen line says the plant is below its minimum or frost-tender. New strings are in `strings_cold_alert.xml`.
- **Boris.** The notification body has a twin, `event_do_tender_boris`: "Bring Basil indoors or cover for the night. Tender. Not built for this." (the plain sentence first and whole, then flavour, D52 rules 1 and 6). It lives in `strings_cold_alert.xml` with the strings it twins and is registered in `Voice.strings`. Titles and the Today card stay plain in both voices.
- **Storage.** Alert types are not in Room. Acks and posted records store the type's enum name as JSON in DataStore, so the new names need no migration.
- **Sim report.** The simulated profiles set no minimum or frost class, so `docs/reports/sim-report.md` does not change.

## D59. Toxicity on the plant screen; care notice in About

BRIEF sections 6.5 and 9.

- **Where.** The care data card on the plant screen, after the care source and hardiness lines and before "Report wrong data": a "Toxicity" heading, one line per category the data has (cats, dogs, horses, people), then the disclaimer. Plain text in `strings_toxicity.xml`, no Boris twins (D52 rule 7).
- **Which plants.** A species with care data shows its own values. A plant known only by its profile (archetype) shows every category as unknown, because archetypes carry no toxicity and saying nothing would read as no warning. A plant with no care data (custom, no profile) shows no toxicity and no disclaimer.
- **Words.** `unknown`: "Cats: unknown", in the muted colour; nothing more, because unknown covers unchecked, unreviewed and disagreeing references, and archetype-only plants. `no_known_toxicity`: "Cats: no known toxicity in the sources checked", in normal ink. `mild_irritant`: "Dogs: caution, can irritate"; `toxic`: "Cats: caution, toxic"; both semibold, never in the error colour, so a caution is not louder than the data. The word "safe" appears nowhere; a test scans every string resource that is in `strings_toxicity.xml` or mentions toxicity or poison.
- **Disclaimer.** "General information, not veterinary or medical advice. This data is incomplete. The absence of a warning does not mean a plant is harmless. If a pet or person has eaten a plant, contact a vet or a poison centre." It follows the lines in the same card, so TalkBack reads the lines and then the disclaimer.
- **Close relatives.** Not implemented. The data has no link from a species to its genus or family (`taxon` has `rank` and identifiers, nothing pointing at a relative), so there is nothing to read a relative's toxicity from, and the slice does not invent one.
- **About.** The existing `about_care_notice` ("Care advice is general information. Plants, pots and places differ; watch your plant.") lacked "no guarantee". A second line follows it: "Check your own plant: there is no guarantee that this advice suits it." It lives in `strings_toxicity.xml` because `strings.xml` was outside this slice.
- **Testing.** `PlantScreen` takes the care database as a parameter defaulting to the bundled one, as `AddPlantWizard` does, so tests and goldens can show fixture species with every toxicity value.

## D60. Onboarding: the notification question after the first plant, and battery-saver guidance

BRIEF sections 8 and 10 (G6).

- **First run.** The empty Today (one sentence, "Add your first plant") was already as DESIGN.md says; no intro carousel. The empty state and the wizard are the onboarding.
- **When the permission is asked.** Right after a new plant is saved, on Android 13 and later, if it is not granted; never at launch. Editing a plant does not ask. Saving a new plant also asks again for someone who said Not now before.
- **How.** A dialog with the existing reason ("Overgrown tells you when a plant needs water or protection from weather. Allow notifications for those reminders.") and Allow notifications / Not now, shown over whichever screen the wizard returns to (App hosts it, since a plant added from Plants returns to Plants). Allow opens the system's dialog, which cannot give a reason itself. After two refusals the system stops showing that dialog and refuses at once; it signals this only by no longer wanting a rationale (`shouldShowRequestPermissionRationale` false after a refusal). The app then stores `notifications_blocked`, and from then on Allow opens the app's notification settings instead of a request that would do nothing. A first dialog dismissed without an answer can look the same; the settings page still lets the person turn reminders on, so the cost is one extra tap. The old card on Today, shown whenever plants existed without the permission, is gone: it asked at launch for every user who had not granted.
- **Reminders off.** While the permission is missing or notifications are off in the system's settings (`NotificationManagerCompat.areNotificationsEnabled`, which covers Android 12 and below), Today shows a short line, "Reminders are off, so Overgrown cannot tell you when a plant needs water or protection from weather.", with Notification settings (the app's own notification page) and Hide (not Dismiss, which an alert card on the same screen already uses). It is read again on each resume, so turning reminders on in the system's settings removes it.
- **Dismissal.** Kept across restarts in a private `SharedPreferences` file `onboarding` with three booleans, `ask_notifications` (a new plant was saved without the permission and the question is due), `reminders_off_dismissed` and `notifications_blocked`. Saving a new plant clears the dismissal. They are written only from the wizard's save and the dialogs' callbacks, never while composing. SharedPreferences rather than the app's DataStore settings, because those live in `data/`, outside the slice; the three flags are UI state, not part of the export.
- **Battery-saver guidance.** A Settings row "Reminders not arriving?" under Reminders opens a screen that says the app checks once a day in the background, names the setting to check (battery: Unrestricted, or Don't optimise), offers "Open battery settings" (`Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS`, falling back to the app's details page where a vendor build lacks it) and links to https://dontkillmyapp.com/ for vendor steps. The app never requests `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (a Play policy risk); a test checks the merged manifest. No vendor detection.
- **Voice.** All of this text is plain, in `strings_onboarding.xml`, with keys under `notifications_` (and `link_no_app` under `link_`, a prefix `VoiceTest` now protects) so the voice test keeps them plain.
- **Links without a browser.** Every link in the app (weather credits, licence, privacy, source, care-data report, dontkillmyapp.com) opens through one helper that catches `ActivityNotFoundException` and shows "No app on this phone can open links." instead of ending the app, as Compose's `UriHandler` did.

## D61. R8 non-determinism in the release build (PR #63)

R8 non-determinism in the release build: keep `FlowKt__LimitKt.*emitAbort*` from being optimised (proguard-rules.pro). This was chosen over disabling baseline profiles, which would not help because the dex itself differs, over `-dontoptimize`, which costs size and speed everywhere, and over pinning another R8 from Google Maven, which is a new dependency and no fixed version is known. If the double build fails again, the next site will show the same way: diff the two `mapping.txt` files.

## D62. Accessibility pass: touch targets, contrast, 2.0x font scale, headings

BRIEF section 10 (G6), DESIGN.md section 8.

- **Audit.** `A11yAudit.kt` checks one screen at a time, and `AccessibilityTest` runs it over Today (cards and alerts), Plants, the plant screen and its dialogs, the four wizard steps, Places, Settings, reminders help and the edit screens, at 1.0x and 2.0x font scale, in a 360 dp wide window (the narrowest common phone) with the same side padding the screen has. Guard tests prove that each check fails on a bad example.
- **Touch targets.** Every node with a click action must be at least 48 x 48 dp, measured as the bounds of its click modifier, so padding placed before `clickable` does not count; only Material's `minimumInteractiveComponentSize` widens the area to the space it reserves. The weather credit link was 18 dp tall for that reason and is now clickable over its whole 48 dp row. Text links count. One exception: the AM/PM toggle inside Material's `TimePicker` is 52 x 38 dp, a size Material fixes; it is named in the test, not hidden.
- **Clipped text.** A text fails if it overflows its box or line count, ends in an ellipsis, breaks a word across lines, is cut by a parent's bounds, or overlaps another text. A word broken mid-way counts because at 2.0x it reads as cut text even when nothing is hidden.
- **2.0x font scale.** Android 14 and later scale large fonts nonlinearly; 2.0x exists only there. The tests use the system's converter for scales above 1.3x (`Density(createConfigurationContext(...))`), so 2.0x goldens show what a phone shows: 17 sp body text is 29 dp, the 44 sp display style 50 dp. 1.0x and 1.3x stay linear, as on every version. All screenshot tests now also record 2.0x goldens.
- **Fixes for 2.0x.** Display titles (screen titles, plant names on the plant screen, Today's cards and tiles) shrink in 10 % steps, to no less than half their size, only until no word breaks across lines; at normal scales nothing changes. Rows of equal buttons and wizard tiles (`EvenRows`) take fewer columns when a label's longest word would not fit, instead of breaking it. Rows of text plus buttons (`BesideOrUnder`: Today's water card, the plant history, the Plants and Places list rows; the plant screen's glyph goes under the name when the name would break a word beside it even at its smallest size) put the buttons under the text only when the text's longest word would not fit beside them. Under an unbounded width (a parent measuring intrinsics) `EvenRows` and `BesideOrUnder` lay everything out in one row instead of failing. A day-strip letter shrinks to fit its tenth of the card. A 12-letter one-word name ("Philodendron") stays whole on Today, Plants and the plant screen at 2.0x on a 360 dp phone; `aTwelveLetterNameIsNeverCut` checks it. At 1.0x and 1.3x every existing golden is unchanged by these.
- **Headings.** Screen titles, the plant name, section titles (Settings, the plant screen's History and Calibration) and dialog titles carry `heading()`, so TalkBack can jump between them; a test per screen checks the expected set.
- **Contrast.** `ContrastTest` also checks what Material draws from the scheme. Two pairs failed WCAG 1.4.11 (3:1):
  - A text field's border and an off switch use Material's `outline`, which was the DESIGN outline `#C9CDC6` / `#3A403A` (1.4 to 1.7:1). It is now the muted colour (`#4D4D4D` / `#B4BAB2`), as Material's own outline is about 4.5:1. `outlineVariant` keeps the DESIGN outline, so chip and secondary-button borders, whose text already identifies them, are unchanged.
  - A selected chip or tile shows its state by its moss fill; on the dark ground it was 2.89:1. Moss goes from `#2F6B3F` to `#31703F` (3.0:1 there; white on it stays 6.0:1). This is a DESIGN colour change and an owner decision; DESIGN.md was outside the slice and still says `#2F6B3F`.
  - Moss on a card or dialog surface is under 3:1 in dark (2.70:1). A moss selection on a surface (a wizard tile, the chosen answer in the edit-entry dialog) therefore also shows a check mark. `ContrastTest` lets a graphic pair under 3:1 pass only when it names that mark, and `assertSelectionsMarked` fails any chosen radio button without it.
- **Not checked, on purpose.** The learning dots and the unfilled wizard progress segments are below 3:1, but the same information is in text next to them ("2 of about 8 answers", "3 of 4"). A disabled button is exempt under WCAG. Decorative glyphs have no description and are not focusable.

## D63. Today names a single notification channel that is off (PR #70)

Today's reminders-off line also shows when one of the app's reminder channels, watering reminders (`prompts`) or weather alerts (`alerts`), is turned off in the system's settings. The line names the channel, and its button opens that channel's settings (`ACTION_CHANNEL_NOTIFICATION_SETTINGS` with the app package and the channel id). A phone without that page falls back to the app's notification settings, then to the app's details page.

- The `status` channel does not count. It only reports background work, so turning it off stops no reminder.
- A channel is off only when its importance is `IMPORTANCE_NONE`. A channel that has not been created yet counts as on.
- Each channel has its own sentence (`notifications_prompts_off`, `notifications_alerts_off`) instead of a format string built from the channel name, so each line can say what is lost. Plain text, no Boris twin.
- When both channels are off, or the app's own switch is off, the line is the general one and its button opens the app's notification settings, as before.

## D64. Dry-out error is a median over plants (D51 follow-up) (PR #71)

The harness and archetype test take the dry-out error as the median over plants of each plant's own median error over its refills with a dry-out prediction, in days and relative. The old median, pooled over all refills, let a plant with thousands of refills decide the metric; Belgrade indoor read 0.0 for that reason. Plants with no dry-out prediction (none of their refills had both crossings within the 90-day horizon) have no error, are left out, and are counted in both reports. A run where no plant has a prediction is no data, not 0.0. Because each plant's median is a whole or half day, the median over plants is a multiple of a quarter day, so the archetype test's 20 % dry-out tolerance allows no increase below 1.25 days. No archetype verdict changed.

## D65. Repot advice re-arms on a pot edit and never counts before the plant was added (D51 follow-up)

`PlantEntity` gains two nullable ISO date columns, `addedOn` and `potChangedOn` (Room schema 3, `AutoMigration(from = 2, to = 3)`). `Garden.savePlant` sets `addedOn` to today when it inserts a plant, and `potChangedOn` to today when an update changes the pot as the engine sees it (`Planner.pot`: volume, height, shape, material, drainage, nursery pot, root-bound); an edit that keeps the same pot leaves it alone. The planner still replays with the current pot, and re-arms "Repot or water daily" on the day the plant was added and on the day the pot last changed, before that day's events, as a Repotted event does. So a backdated acquisition date cannot mark the advice given for days before the person had the plant in the app, and a pot edit without a Repotted event shows the advice again for the new pot if it is outgrown too. A Repotted event and a pot edit on the same day re-arm it once.

- The owner chose this over new event types or leaving it as it was: the columns default to null, so existing plants replay exactly as before and older exports still import (missing fields read as null). The export format version stays 2, since an older app ignores the two unknown keys.
- The re-arm is done in the planner by clearing `EngineState.repotAdvisedFor`; the engine is unchanged, so the simulation report is unchanged.
- Import validates both dates like the other plant dates.

## D66. Care-data pin moved to six reviewed species: Lawson cypress and snake plant

The `overgrown-data` submodule moves from `fd05404` to `c337cdc` (data PR #14, which also carries #15). `chamaecyparis-lawsoniana` and `dracaena-trifasciata` are now `reviewed`, so the compiled asset holds the twelve archetypes and six species and no draft species remains; `CareDataPinTest` asserts the six ids and that none is draft. In the wizard's name search both are now found by their common names and accepted names (D38, D53). The snake plant's cat and dog toxicity read unknown; the app shows no toxicity yet, so nothing shows as safe. The cypress has `light_class` null (explicit unknown, not inherited from the archetype), no in-ground minimum temperature, and the archetype's `hardy` frost class; its pot values (`dry_top_part`, waterlogging sensitive, `hardy`) are as before, so watering and frost advice for a cypress in a pot outdoors do not change. The archetype test now reports 5 of 6 species passing; only basil still needs its own entry, for the reason already recorded in the report.

## D67. Add-plant search finds the name table (data D17)

`CareDb` reads the compiled asset's top-level `names` object into `names: Map<String, NameRow>`; an asset without the key (compiled before the name table) parses with it empty. A `NameRow` holds the archetype, the taxon (same `Taxon` as a species), the common names per language (same shape as a species) and the source URLs, and no care data. The wizard's `searchCare` now lists species rows, then name rows, then archetype rows, still at most 8. A name row matches, case-insensitively, on any of its common names in any language or on its accepted name, as a species does, and shows the first name that matched with the accepted name under it, in the species row's look. Picking it stores the archetype and no species slug, exactly like picking an archetype row, so the plant takes the archetype's defaults and an edit later shows the archetype.

- A name row whose accepted name equals that of a species already in the results is left out: the species row carries the care data. It still shows when only its own names match.
- Name rows match on the accepted name too, not only on common names, so typing a genus such as "monstera" finds its row even when no common name contains it.
- The `overgrown-data` pin moves from `c337cdc` to `f794c39` (data PR #16). Its name rows are all draft, so the compiled `names` is empty and the shipped search is unchanged until rows are reviewed; tests use fixtures.

## D68. Care-data pin moved to the first ten reviewed names

The `overgrown-data` submodule moves from `f794c39` to `4d3196f` (data PR #17). Ten name-table rows are now `reviewed`, so the compiled asset's `names` holds them and the add-plant search (D67) finds them: tomato, chilli, sweet pepper, rosemary, lavender, geranium, petunia, parsley, mint and monstera. This is user-visible: a person typing one of these names now gets a name row instead of nothing. Picking it stores the archetype and no species slug, as D67 describes, so the plant takes the archetype's defaults. `NameTablePinTest` asserts the ten row ids in the real compiled asset and that searching it for "mint" returns a name row for `outdoor-leafy-herb`. The simulation report is unchanged; the archetype report only carries the new data commit.

## D69. Care-data pin moved to fifty reviewed names; the asset task sees name edits

The `overgrown-data` submodule moves from `4d3196f` to `ab7d73a` (data PR #18). Forty more name-table rows are `reviewed`, fifty in total, so add-plant search (D67) finds forty more names. This is user-visible: for example "peace lily" now gives a name row for `indoor-moisture-loving`. `NameTablePinTest` asserts the fifty row ids in the real compiled asset and the "peace lily" search. The simulation report is unchanged; the archetype report only carries the new data commit.

Two build gaps found in the review of PR #76 are closed. `compileCareAsset` now lists `names/**` among its inputs, so editing a name row reruns it instead of relying on the pinned commit changing. App unit tests declare the task's output as an input, which makes Gradle run the task before them and rerun the tests when the asset changes, rather than depending on task order. The asset bytes for the same data are unchanged.

## D70. Care-data pin moved to ninety-nine reviewed names

The `overgrown-data` submodule moves from `ab7d73a` to `dec2e85`. 49 more reviewed name rows (99 in total) ship, so add-plant search finds them (user-visible). Ranking is unchanged.

## D71. Care-data pin moved to 145 reviewed names

The `overgrown-data` submodule moves from `dec2e85` to `00a0328` (data PR #20). 46 more reviewed name rows (145 in total) ship, so add-plant search finds them (user-visible): for example "dragon tree" now gives a name row for `indoor-tropical-foliage`. `NameTablePinTest` asserts the 145 row ids in the real compiled asset and the "dragon tree" search. Ranking is unchanged.

## D72. Care-data pin moved to 193 reviewed names

The `overgrown-data` submodule moves from `00a0328` to `fe49d40` (data PR #21). 48 more reviewed name rows (193 in total) ship, so add-plant search finds them (user-visible): for example "lilac" now gives a name row for `outdoor-hardy-flowering-shrub`. `NameTablePinTest` asserts the 193 row ids in the real compiled asset and the "lilac" search. Ranking is unchanged.

## D73. Care-data pin moved to 238 reviewed names

The `overgrown-data` submodule moves from `fe49d40` to `676f969` (data PR #22). 45 more reviewed name rows (238 in total) ship, so add-plant search finds them (user-visible): for example "Goethe plant" now gives a name row for `indoor-succulent` (Kalanchoe pinnata). `NameTablePinTest` asserts the 238 row ids in the real compiled asset and the "Goethe plant" search. Ranking is unchanged.

## D74. Care-data pin moved to 286 reviewed names

The `overgrown-data` submodule moves from `676f969` to `e4366ba` (data PR #23). 48 more reviewed name rows (286 in total) ship, so add-plant search finds them (user-visible): for example "wild thyme" now gives a name row for `outdoor-mediterranean-shrub` (Thymus serpyllum). `NameTablePinTest` asserts the 286 row ids in the real compiled asset and the "wild thyme" search. Ranking is unchanged.

## D75. Deleting with Undo and leaving the screen at once now deletes

Before, `UndoDelete` committed only when its snackbar closed, and leaving the screen cancelled the snackbar's scope, so the delete was lost and the entry came back (owner report). Now a cancelled wait without Undo commits under `NonCancellable` and rethrows; Undo still keeps the entry. No soft-delete column, no schema change. If the app dies before the commit, the entry survives. Open: Undo pressed and the screen left within the same frame can still delete (PR #84 review).

## D76. Writes and rescheduling run in an app-level scope, not the screen's

Every database write, settings write and scheduler call used to run in the screen's `rememberCoroutineScope`, so leaving the screen cancelled unfinished work: tapping "Watered" and pressing Back at once could store the event but skip the reschedule, leaving notifications stale. `Graph` now holds one `scope` (`SupervisorJob` on `Dispatchers.Default.limitedParallelism(1)`, so writes started in order start in order, as on the main thread) and screens launch writes there. Where a screen acts on the result by navigating (place editor, add-plant wizard) it awaits `Graph.outlive`, which runs the work in that scope: leaving early stops the wait, not the write, and a failure no screen will show is logged. Undo commits go through `outlive` too; the Undo snackbar wait stays on the screen, where its timeout runs. A failure in fire-and-forget work is not caught, so it ends the app as before. Not on the main looper: Compose tests do not drain it, and a write's UI state updates are plain snapshot writes that need no main thread. No WorkManager, no new dependency. If the process dies mid-write, the work is lost as before.

## D77. A new outdoor place gets its first forecast even if the wizard is left mid-save

The add-plant wizard started the first forecast fetch for a new outdoor place on its own coroutine after the save, so leaving the wizard before the save finished dropped it; the place waited for the next resume or the daily refresh. The fetch now starts in the app scope inside the same work as the save, reschedule and `changed()`, and is not awaited by the screen (PR #87).

## D78. Cold alerts open a "What to do" page with sourced steps (PR #90)

Tapping a cold alert (root freeze caution, root freeze strong, cold, frost), on its Today card or its notification, opens a "What to do" page: the plants involved, every night of the event with its forecast minimum in °C (coldest night marked; in a mixed event the strong nights too), numbered steps for the strongest severity, one Why line and a Done button. Heat, rain, wind and waterlogging keep their tap behaviour. A stale or unknown event opens Today.

Steps per severity: ROOT_FREEZE_CAUTION: wall, floor, wrap, night_in, back_out, drain, no_frozen_water. ROOT_FREEZE_STRONG: shelter, then the caution steps. COLD: bring_in, cover, indoor_spot. FROST: the COLD steps, then drain and no_frozen_water.

Every string in `strings_alert_help.xml` restates a quoted public extension source in our own words; the quote and URL sit in a comment beside it. Nothing came from the banned sites or any plant app.
- `help_step_wall`, `help_step_floor`: Chicago Botanic Garden, chicagobotanic.org/plant-information/overwintering-evergreens-containers
- `help_step_wrap`, `help_step_drain`: University of Maryland Extension, ask.extension.org/kb/faq.php?id=922603
- `help_step_no_frozen_water`: University of Maryland Extension, ask.extension.org/kb/faq.php?id=917705
- `help_step_shelter`: Penn State Extension, extension.psu.edu/overwintering-plants-in-containers, and Illinois Extension, extension.illinois.edu/blogs/good-growing/2020-11-18-overwintering-potted-plants (20 to 45 °F, about −6.7 to 7.2 °C, given as a resting range, not a safe limit)
- `help_step_night_in`, `help_step_back_out`: NC State Extension, content.ces.ncsu.edu/selection-and-care-of-living-christmas-trees (`night_in` also content.ces.ncsu.edu/extension-gardener-handbook/18-plants-grown-in-containers); `back_out` is limited to conifers, as the source is
- `help_why_root`: Illinois Extension (URL above) and Penn State Extension, extension.psu.edu/preventing-winter-burn-on-evergreen-landscape-plants
- `help_step_bring_in`, `help_step_cover`, `help_why_frost`: Iowa State Extension, yardandgarden.extension.iastate.edu/how-to/how-protect-plants-frost-and-freeze
- `help_step_indoor_spot`, `help_why_cold`: NC State Extension, content.ces.ncsu.edu/extension-gardener-handbook/18-plants-grown-in-containers

Omitted as unsourced: "an old blanket", "Paper is too thin", "back outside in the morning", "days in a warm room weaken its winter hardiness" (which also applied a conifer claim to every plant), "put it by a window" (sources say only a cool spot away from heat and direct sun) and "an unheated stairwell".

Choices: only cold cards are tappable (role Button, click label "Open what to do", no visual change, so the Today goldens are unchanged). Strong and frost marks show only in a mixed event, since otherwise the title says it. The page is plain text, no Boris voice. The page finds its event by `maxOf(start, today)`, because an ongoing event's start moves to today; no match goes back. `PlantStatus` gains `forecast`, the days its alerts were read from, in memory only, not in Room.

## D79. Heat, rain, wind and waterlogging alerts open a "What to do" page (PR #92)

Tapping a heat, heavy-rain, wind or waterlogging alert, on its Today card or its notification, opens the same "What to do" page as cold (D78): each day's value with the peak marked, numbered steps, one Why line, a Done button. Alert logic and thresholds are unchanged. All sources are public university extension pages; every string restates its quote in our own words, with the quote and URL in a comment beside it. Nothing came from the banned sites or any plant app.
- `help_step_heat_shade`: Iowa State, yardandgarden.extension.iastate.edu/how-to/managing-garden-extreme-heat; UC Solano Master Gardeners, ucanr.edu/blog/under-solano-sun/article/caring-container-plants-during-heatwaves
- `help_step_heat_water`: Iowa State (above); Oregon State, extension.oregonstate.edu/catalog/em-9556-heat-wave-garden-how-identify-prevent-heat-stress-plants (a wilted plant is watered as soon as is reasonable)
- `help_step_heat_pots`: NC State, content.ces.ncsu.edu/extension-gardener-handbook/18-plants-grown-in-containers; UMD, extension.umd.edu/resource/growing-vegetables-containers-and-salad-tables
- `help_step_heat_wait`: Oregon State (above). `help_why_heat`: NC State (above)
- `help_step_rain_drain`: NC State (above); Illinois, extension.illinois.edu/container-gardens/container-drainage-options
- `help_step_rain_skip`, `help_why_rain`: NC State and UMD (above)
- `help_step_wind_shelter`: UMD; UF/IFAS, gardeningsolutions.ifas.ufl.edu/care/weather/hurricane-landscaping/
- `help_step_wind_tall`: UMD; UF/IFAS. `help_step_wind_check`: UMD; NC State. `help_why_wind`: UMD
- `help_step_wet_tip`: Illinois and NC State. `help_step_wet_holes`: UMD. `help_step_wet_dry`: Illinois; UMD. `help_why_wet`: Illinois

Omitted as unsourced: heavy rain "move the pot under cover" (UMD's overhang line describes drying, not shelter); wind "tears and dries leaves" (NC State's line is about plants on a truck); wind "group pots together" and "stake or tie tall stems" (the staking line is about repotting); waterlogging "raise the pot on feet" (the alert fires only for pots without drainage holes, where feet do nothing). Oklahoma State and UC Marin/Alameda pages refused automated fetches, so they were not used.

Choices: each day shows the most extreme reading among the event's places (max for heat, rain, wind; min for cold); a climatology-filled day shows no number, never 0. Wind is in m/s. A waterlogging page lists the trailing run of wet days that raised it (`precipitationMm >= RAIN_MIN_MM`, as the engine counts), or just the alert's date with no recent data. `EventNight.minC` became `value`. Spoken values use tenths. The old cold test that asserted a heat notification opens the app plainly was changed to a stale-forecast notification, since that behaviour is what this change replaces.

## D80. Care-data pin moved to fcbaf46: cold minima for three archetypes and lemon

The `overgrown-data` submodule moves from `e4366ba` to `fcbaf46` (data PRs #24, #25, #26). Data #26 adds `min_temp_c` to three archetypes: `indoor-moisture-loving` 16.2 °C, `outdoor-annual-bedding` 12.8 °C, `outdoor-tender-evergreen` 10.0 °C; data #24 makes the validator require a cold field and sets `citrus-limon` to 10.0 °C. So COLD alerts now fire (user-visible) for moisture-loving indoor plants below 16.2 °C, bedding annuals below 12.8 °C, and tender evergreens and lemon below 10 °C. Data #25 drops 8 common-name entries that Wikidata also gives to another plant; the 286 name ids are unchanged. `ColdMinimaPinTest` asserts the four values in the real compiled asset.

Known consequence (data D18): petunia, calibrachoa and marigold, as bedding annuals, get COLD alerts on mild spring and autumn nights.

## D81. A "How to weigh" page and the change between pot weights (PR #94)

The owner had to ask how to weigh his pot and what the numbers mean, so the weighing card now links to a "How to weigh" page (`Screen.WeighingHelp`), built like the alert "What to do" page of D78: numbered steps, then "What the numbers tell". The procedure is BRIEF section 12 and D25. The app still does not use the weights for its advice; the page says so (`weigh_numbers_not_used`), and no storage or engine code changed.

Sources (public extension pages; each string restates its source in our own words, with the quote and URL in a comment above it):
- `weigh_step_full`: NC State Extension, content.ces.ncsu.edu/extension-gardener-handbook/18-plants-grown-in-containers (water until it runs out of the bottom; empty the saucer); Virginia Cooperative Extension SPES-750, pubs.ext.vt.edu/SPES/spes-750.html (drain about an hour)
- `weigh_step_soon`: SPES-750 (weigh after an hour of drainage)
- `weigh_step_frozen`: University of Maryland Extension, ask.extension.org/kb/faq.php?id=917705 (frozen soil takes up little or no water); "keep weighing as usual" is app procedure
- `weigh_numbers_drop`: SPES-750 (evaporation and transpiration both lose water)
- The other lines are app procedure or arithmetic on the readings.

Omitted as unsourced, after review: "do not weigh while the soil is frozen". No source says it, and a frozen pot's weight is still its weight.

Log change: each entry after the first shows its change from the entry before it in time, in grams, with "+" for a gain, and grams per calendar day (device time zone) when the two entries are on different days, e.g. `−3 g, −1.5 g/day`. The first entry shows none. TalkBack reads it in words ("3 grams less, 1.5 grams a day").

## D82. Soil answers follow the plant's water strategy (PR #97)

**Choosing the bands.** The check shows from dryFraction x e^-0.5 of depletion upwards: DOF 0.58, DTP and ES 0.36, EM 0.24, WF 0.18. Under the winter rules it can show at any depletion. A plant's answers must cover every depletion at which it can be asked:
- When the check shows only above 0.3 (DOF, DTP, ES indoors), the answers are OK / Dry / Bone dry.
- When it can show lower (EM, WF, any plant under winter rules), the answers are Wet / OK / Dry, where Dry covers both Dry and Bone dry.

After an answer, the plant is watered now if the depletion is at or above dryFraction. An answer whose band holds the model's depletion keeps that depletion. Any other answer moves the depletion into the band.

| Strategy (dryFraction) | Hint | Answer → band → outcome |
|---|---|---|
| DRY_OUT_FULLY (0.95) | Push a wooden stick to the bottom of the pot… | Still damp inside → OK → nothing; Damp deep down → DRY → nothing; Dry all the way down → BONE_DRY → water now |
| DRY_TOP_PART indoors (0.6) | Push a finger 2–3 cm into the soil. | Top 2–3 cm dry → OK → water now if the model says 0.6–0.7, otherwise nothing; Dry deeper down → DRY → water now; Dry all the way down → BONE_DRY → water now |
| DRY_TOP_PART, winter rules (0.6; conifer 0.5) | same | Top still moist → TOO_WET → nothing; Top 2–3 cm dry → OK → water now if the model says dryFraction–0.7, otherwise nothing; Dry deeper down → DRY_OR_BONE_DRY → water now |
| EVENLY_MOIST (0.4) | Touch the soil surface. | Still wet → TOO_WET → nothing; Surface drying → OK → water now if the model says 0.4–0.7, otherwise nothing; Dry → DRY_OR_BONE_DRY → water now |
| WET_FEET (0.3) | Touch the soil surface. | Wet → TOO_WET → nothing; Just damp → OK → water now; Dry → DRY_OR_BONE_DRY → water now |
| EPIPHYTE_SOAK (0.6) | Push a finger into the potting mix. | Still damp → OK → water now if the model says 0.6–0.7, otherwise nothing; Nearly dry → DRY → water now; Dry right through → BONE_DRY → water now |
| none (generic) | none | Wet → TOO_WET → nothing; OK → OK → water now if the model says 0.6–0.7, otherwise nothing; Dry → DRY_OR_BONE_DRY → water now |

Under the winter rules, "water now" is still held for frost (Hold FROST) or for a day at or under WINTER_WINDOW_MIN_AIR_C (Hold TOO_COLD).

Why:
- **The engine owns the choice.** `Learning.soilAnswers` sits next to the bands and the CheckSoil threshold, so the test can check them together. The app only adds the words (`Texts.soilWords`).
- **Every band has words.** The Plant screen offers all four bands, in the strategy's words, so a manual entry can still record any state.
- **Notification allowlist.** `ActionReceiver` accepts any Moisture name, because the offered set now depends on the profile.
- **Centring.** Answer text is centred only for strategy questions. That keeps the generic Wet / OK / Dry goldens unchanged.
- **Stored values.** Check-ins still store the existing Moisture names, and the Room schema is unchanged.
- **Voice.** The answers and hints are plain in both voices. They are instructions, so they have no Boris twin.

## D83. Pin overgrown-data at 02b7e20 (data #27, #28)

The pin moves from fcbaf46 to 02b7e20. Data #27 adds data D18 (the reasons behind the archetype minimum temperatures) and fixes the notes of two species; the `min_temp_c` values themselves came in data #26, pinned in D80. Data #28 changes the data format so that a row may carry `tell_apart` hints keyed by language, a name row may cite an extension page with a quote and title, and `taxon.synonyms` exists; validator and compiler in `tools/` changed and no name rows changed.

Users see nothing yet: this is format only, so the next name rows ("money tree", "asparagus fern") can ship. The caredb compiler in this repo already accepts the new data without changes, so there is no app change and no asset format change.

The generated care asset (`caredb.json`) is byte-identical apart from its `source_commit` field, checked by building it at both pins and diffing. The `docs/reports/archetype-test.md` header hash is regenerated; `sim-report.md` is unchanged and no archetype verdict changed. `NameTablePinTest` passes unchanged.

## D84. Add-plant search tells apart plants that share a name

The owner: "if someone has a money tree it should tell him 'there are two different species of money tree, are yours roots tangled or one big one'".

When two or more search results matched by the same name (ignoring case), a line above the results says how many plants are called that and asks the person to pick the one that looks like theirs ("2 plants are called “money tree”. Pick the one that looks like yours."). Under each of those results is its `tell_apart` hint from the care asset: the hint in the phone's language, else the English one, else none. A name only one plant has looks as before: no line and no hint, even when that row has a hint. The count is the real number of results sharing the name. Picking a result stores what it stored before (D67).

Why:
- **The data decides what tells plants apart.** The hints come from overgrown-data (data D19), each with a quoted source. The app strings hold no plant facts: only the count, the name and the instruction.
- **Same name, not same query.** The line is shown for results whose matched names are equal, not for every query with several results. "mint" finds several mints that are named differently, which is not a shared name.
- **English fallback.** No Serbian hint exists yet; an English hint is better than none for telling two plants apart.
- **Voice.** The line has a Boris twin that keeps the plain instruction first and whole (D52, rule 1). The hints are care data and are plain in both voices.
- **Format.** `CareDb` reads the `tell_apart` object the compiler already writes on species and name rows. An asset without it still loads; rows without it have no hint.

## D85. Pin overgrown-data at 7eb4cd5 (data #29)

The pin moves from 02b7e20 to 7eb4cd5. Data #29 adds the English name "money tree" to the Pachira aquatica and Crassula ovata name rows, each with a `tell_apart` hint, and "asparagus fern" to the Asparagus setaceus row. It adds no rows: the shipped name-row id set is unchanged, and `NameTablePinTest` now also checks that "money tree" finds exactly those two rows and "asparagus fern" finds Asparagus setaceus.

No care value changed. The `docs/reports/archetype-test.md` header hash is regenerated; `sim-report.md` is unchanged and no archetype verdict changed.

## D86. Soil answers follow the real check threshold; shared names group on any name (PR #100)

D82 amendment: the soil answer set follows the check's real threshold, `dryFraction · e^-LOGK_INITIAL_SD`, using the care data's dry_fraction when it sets one. The quick three are offered when that threshold is under BAND_TOO_WET_MAX or under the winter rules. Otherwise OK/DRY/BONE_DRY. Reason: an overridden dry_fraction can make the check show inside the wet band, where the strategy-only set had no honest answer.

D84 amendment: search hits group on any name they share, not only their first matching name (label). The typed name is tried first, then longer names before shorter, and each hit is in one group at most. Reason: "tree" labelled the two money trees differently and hid the line and hints.

Grouped results are labelled by the shared name in the row's own spelling, and picking one fills the name field with that label; what is stored is unchanged (D67).

## D87. Light belongs to each plant (PR #102)

- Decision: the light class and lux move from `PlaceEntity` to `PlantEntity`. The place columns stay in the schema but are no longer read or written.
- Migration: Room `AutoMigration(4, 5)` with `LightToPlant`. It copies the place's lightClass and lux onto every plant in that place. A place with no light gives its plants null. Outdoor plants carry the copy, but it is unused.
- Export format: version 3. Import refuses a plant lux that is negative or not finite, and still refuses an unknown place light class. Importing an export older than version 3 copies the place's light onto its plants, and doing it twice gives the same result.
- New plant default: the light of the most recently added plant (highest id) in the chosen place. If there is none, the place's old stored light class (its lux is not copied). Otherwise it stays unset and the user must answer, as today.
- Editing and moving: editing keeps the plant's own light, and moving a plant to another place keeps it too. Outdoor plants store null.
- D28 stays, per plant: the light check sets only the class and stores no lux.
- Smaller changes: the shared-place notice on the exposure step now shows only for outdoor places, since rain and wind are the only shared settings left.
- Why: plants in one room sit in different spots. The owner chose option A.

## D88. "What it needs" while choosing a plant's spot

The owner asked that adding a plant show where it should go: its light need, its lowest temperature and its humidity from the care data, compared with the spot being chosen.

- Where: indoors on the light step, outdoors on the place step once a place (or a new one) is picked: each is where that spot is chosen. Editing a plant uses the same wizard, so the edit screen shows the same block, indoors and outdoors.
- What: the care values of the picked species for that context (indoor or outdoor container), else its archetype's defaults, resolved like the care profile (`Planner.careGroups`). In both contexts the light class, `min_temp_c` and `season.humidity_class`; outdoors the frost class too, worded from the care data's definition of each class. Frost classes refer to the plant in the ground, so the frost-surviving ones add that roots in a pot freeze sooner. An unknown value is a "No data on …" line, never a number or a guess. With no species or archetype picked, one line says nothing is known yet.
- Light names: indoors the light step's own labels. Those describe a room ("near a bright window"), and the care data's schema gives the light classes no definition, so outdoors the class is named in plain words (low, medium, high, direct sun).
- Light: indoors, when the chosen class is below the plant's class, a warning says it needs more light and what to do. Equal or more: no warning. The care data has one class per plant, not a range. Outdoors light is not chosen, so it is not compared.
- Humidity: caredb now parses `humidity_class` (low, medium or high) from the season group, which the compiled asset already carried. Indoors, when the plant's class is high and the place is marked dry air, a line says exactly that, with no advice, since none is sourced. Other classes, and outdoors, are not compared.
- Cold: outdoors, when `min_temp_c` is above the lowest fetched forecast minimum of the coming nights at that place, a warning gives that minimum and what to do. The minimum is read as the cold alerts read it, from the statuses of the plants at that place, leaving out days filled from climatology (`Planner.forecastMinC`); no network call is made. A new place, or one with no fetched forecast (including one with no plants yet), says the forecast is not loaded and compares nothing. With `min_temp_c` unknown there is nothing to compare.
- Nothing blocks saving. A place made in the wizard has no dry-air answer, so it is not compared.
- No Boris twins: the lines are care facts and instructions, plain in both voices.
- Why: the owner's request. Light is now the plant's own (D87), so the plant's need can be compared with its own spot.

## D89. Plants without care data get the finger-test soil check

A plant added with no species or archetype was asked the quick Wet / OK / Dry, and "Dry" recorded the open band from OK up to bone dry. The owner answered "Dry" for a pot that was only dry in its top part, and the app then assumed a nearly empty pot and suggested about twice the water the soil held (measured by weighing).

- The generic profile is already the dry-top-part strategy (D82, D86), so the soil check now says so: the finger-test hint and the answers `Learning.soilAnswers` gives that profile, in the dry-top-part words (top is dry, dry deeper down, dry all the way). Today cards, notifications and the plant screen (its answer list and history) all use them.
- "Dry deeper down" records the Dry band (OK band top to the Dry band top), not the open band to the bottom of the scale. A past generic answer stored as the open band keeps its words in the history ("dry deeper down").
- Unchanged: the care-source line and the "report wrong data" button still say the plant has no care data, since it has none; no dose or model change. A plant later given a species or archetype follows its strategy as before.
- Why: the quick words fit no particular way of watering, and the one honest answer for a mostly dry pot was too coarse. The profile was already the finger test, so the words now match what the model assumes.

## D90. Pin overgrown-data at aa2c641 (data #30)

The pin moves from 7eb4cd5 to aa2c641. Data #30 adds English common names to 42 name rows that had none, for example "Ponytail Palm", "Sweet Alyssum", "Smokebush", "Pineapple Sage" and "Aluminum plant". It adds and removes no rows, so the shipped name-row id set is unchanged and users can now find these plants by their English names in add-plant.

`NameTablePinTest` now also checks that "ponytail palm" finds Beaucarnea recurvata, "sweet alyssum" finds Lobularia maritima and "smokebush" finds Cotinus coggygria. The check fails against the 7eb4cd5 asset, where the rows have no English names.

No care value changed. The `docs/reports/archetype-test.md` header hash is regenerated; `sim-report.md` is unchanged and no archetype verdict changed.

## D91. Pin overgrown-data at 6b0b14c (data #31)

The pin moves from aa2c641 to 6b0b14c. Data #31 (data D20) sets `min_temp_c` on two archetypes: outdoor-mediterranean-shrub -3.8 °C (rosemary, lavender, thyme, sage) and outdoor-leafy-herb -1.1 °C (parsley, mint, chives). Users with those plants outdoors now get a COLD alert when the forecast minimum falls below those values, and the "What to do" pages read the same value. outdoor-hardy-flowering-shrub (the hydrangea group) stays null, so it still gets no COLD alert. The existing rule is strict: COLD fires when the forecast minimum is below `min_temp_c`, not at it. The same data change rewraps notes in impatiens-walleriana and citrus-limon with no value change.

`ColdMinimaPinTest` checks on the real asset that the mediterranean shrub gets COLD at a forecast minimum of -4.0 and none at -3.0, the leafy herb gets it at -1.5 and none at -0.5, and the hydrangea group has no minimum. The check fails against the aa2c641 asset, where both archetypes have no minimum.

`min_temp_c` is not a watering input. The `docs/reports/archetype-test.md` header hash is regenerated; `sim-report.md` is unchanged and no archetype verdict changed.

## D92. Cold alerts timed by the sun, once per night

Cold alerts are timed by the sun and come once per night. This supersedes D21's 18:00 timing for every alert.

`Solar.sunriseSunset` uses the FAO-56 declination and equation of time (eq. 24, 32–33) with the standard −0.833° altitude for refraction and the solar disc. Those constants stay in Solar beside its other formula constants, because they are geometry, not model coefficients. It agrees with timeanddate.com (NOAA method) for Belgrade within about 3 min. Times come from the first plant's place. Where the sun does not set or rise, or the place is unknown, the fallbacks are 18:00 for the evening and 09:00 for the morning.

A COLD event's first evening posts the usual event alert. Each later evening posts "Tonight about −N °C" in the same notification slot. On each event day whose forecast high is above 0 °C, a morning nudge with no actions replaces it. The high used is the lowest fetched maximum across the event's places, and no nudge is sent without a fetched forecast.

Owner's rule: Done or Dismiss on an evening notification (the first night's alert or a later "Tonight about") answers that night only. Nothing is stored for the event and the notification is taken down; later evenings and mornings still come. Done on the alert's card in the app ends the spell: no more evening or morning notifications, also after later reschedules. Dismiss on the card follows D35, hiding the event today only. Today's evening and morning are skipped, and later ones are still scheduled. Heat, rain and wind notifications keep their event-level Done and Dismiss.

A past evening is not scheduled. An event that starts today gets its morning nudge at the usual time if that is still ahead; if that time has passed it posts at once before noon, and after noon it is skipped. Once-only records (`cold-night|date`, `cold-morning|date`) are pruned when their day has passed. Jobs are unique by name (`night-<date>`, `morning-<date>`) and replaced on every reschedule, so they never duplicate. Heat, rain and wind alerts still get one alert each, moved from 18:00 to sunset the evening before.

Known and accepted edge: on the first reschedule after upgrading, an event already alerted under the old scheme may get one more evening notification.

## D93. Pin overgrown-data at 018582c (data #32), four species

The `overgrown-data` submodule moves from `6b0b14c` to `018582c` (data PR #32). Four reviewed species ship: tomato (solanum-lycopersicum), pepper (capsicum-annuum, sweet and chilli), rosemary (salvia-rosmarinus) and English lavender (lavandula-angustifolia). User-visible: add-plant search now returns a species with its own care data, and a rosemary plant gets the archetype's -3.8 C cold minimum. Toxicity is unknown for all four and is not shown as safe. A name on both a species and a name row of the same taxon (tomato, rosemary, sweet pepper) shows one result: the existing rule leaves out the name row when the species matched, so no D84/D85 grouping applies. "chilli pepper" stays on the Capsicum genus row; "lavender" shows both the Lavandula genus row and English lavender. `CareDataPinTest` asserts the ten species ids and `SpeciesPin2Test` the searches and the rosemary minimum. The simulation report is unchanged; the archetype report carries the new data commit.

## D94. Small-pot root-freeze caution line (PR #118)

A root-freeze caution line for a small pot says to bring it in for the night, reusing the engine's small-pot rule (`potVolumeL < SMALL_POT_LITRES`, the same one that alerts small pots 2 C earlier) rather than a new constant. Reason: the wall does not protect a 0.5 L pot, and the What to do page already advises bringing it in. `potVolumeL` is a non-null Double, so the "unknown volume keeps the wall line" edge cannot occur. Mixed events use the small-pot line because it still names the wall. The Boris line keeps the existing dry sentence and adds no advice.

## D95. Going away (PR #120)

Going away: Today gets a "Going away" entry that stores a trip as two local dates (leave, back) in the DataStore settings, never in the export.

- **Entry.** One chip per return day for the next 14 days: weekday names for the first week, then "Mon 14 Dec". One tap saves. Leave defaults to today, or to tomorrow from 16:00 on. The owner chose this entry (A) on the captures, 2026-12-03. The other entry built for comparison (B, "Away for − 3 nights +" with Save) was removed, together with its strings and capture.
- **Pause.** On days from leave up to, but not including, back, watering prompts, soil-check prompts and feed/repot reminders are neither planned nor posted. They wait for the morning of the return day, and nothing missed is posted afterwards. Weather alerts are not paused; a later slice decides.
- **Ending.** The trip ends on the morning of the return day, or on "I'm back", which reschedules at once. A new trip replaces the stored one.
- **Banner.** The banner shows as soon as a trip is saved, at any time before leaving, so a trip saved by mistake can be ended from Today. This is intended.
- **Why.** The owner asked for something quicker than a date picker. Local dates keep the trip's days through clock or time-zone changes.

## D96. K_MIN lowered to 0.1 (PR #123)

K_MIN 0.3 -> 0.1 (PRIOR). Field weighings of a slow indoor pot showed use at about an eighth of the model's; with a 0.3 floor repeated "Too wet" answers could never take K below it. The indoor calibration itself waits for more data. Reason for 0.1 and not lower: still an order of magnitude below the model while keeping K positive and bounded.

## D97. Pin overgrown-data at 888236f (data #33), five species (PR #121)

Pin overgrown-data at 888236f, adding geranium (pelargonium, genus rank), petunia, parsley, mint (mentha, genus rank) and monstera as species. Why: they are reviewed in data PR #33. "mint" moves from the genus name row to the mentha species by the D84/D85 grouping. Monstera's draft toxicity ships as unknown until the owner reviews it. archetype-test.md is regenerated because it records the data commit and the species table.

## D98. Plant picture (PR #125)

Plant picture (one of the plant's own photos in place of its glyph): stored as a nullable `plant.pictureId` (database 6, automatic migration 5 to 6, so existing plants keep their glyph). Deleting the photo clears it in the same transaction. Import clears an id whose photo was not imported or belongs to another plant. The export format version is unchanged: the field is optional and older exports import with the glyph. Round photo, circle at the glyph's size, everywhere a plant's glyph shows, through one shared PlantIcon; the glyph sits on a circle tile of the same size; no strip, no shape switch; owner's pick from captures. The picture is decoded per icon, downsampled to its spot, off the main thread, with no cache. It uses the glyph's shared-element key. "Show glyph instead" is in the plant screen's action row, so it works even when the picture's photo is past the 30-photo history cap.

## D99. App-scope work ends before Robolectric teardown (PR #128)

Use `Application.onTerminate` to end app-scope work in tests, instead of a JUnit rule in every test class. Robolectric calls it before each teardown and a device never calls it, so it covers every Robolectric test that uses the app class without touching each test or changing device behaviour. Work still running after 10 s fails the test that started it.

## D100. Before you go card (PR #130)

Away mode part 2, "Before you go":

- **Water now.** A plant whose planner next prompt (WaterNow, CheckSoil or RepotOrWaterDaily) falls before the return morning. The dose is `WaterBalance.doseMl` at today's depletion. A plant watered today is not listed unless it was ticked on the card.
- **Protect.** Outdoor plants only, with COLD alerts on the nights away (dates after leave up to back, since a cold day is the night ending on it) and HEAT alerts on days leave..back. Grouped like AlertEvents. Only events still shown on Today (not marked Done or dismissed) get a line, because the line opens that event's page.
- **Past the forecast.** Past the 10-day forecast, the planner's own behaviour stands. The "(forecast covers up to <day>)" note sits on the fine line, which is the call that depends on days past the horizon.
- **Ticks.** Keyed by plant (water) or by kind plus plants (protect), so a forecast refresh that moves an event keeps its tick. Stored in DataStore `away_ticks` next to the trip, never exported, cleared by a new trip or "I'm back".
- **Card states.** When every line is ticked, the card shows only "Ready to go". With no lines at all it shows only the fine line. The card disappears at the start of the day after leaving.
- **Notification.** Once per trip (keyed by leave and back), at the reminder time the day before leaving, or after a minute when that has passed. It goes on the prompts channel with tag `before`. Tapping it opens Today. It is not posted when nothing is left, and is checked again when it runs.
- **Wording.** "protect N plant(s)" rather than the brief's "bring N in", because heat and root-freeze advice is not "bring in". The line itself uses the AlertEvents wording.
- **Untick deletes the watering.** The tick stores the id of the watering event it logged, and unticking a water line deletes exactly that event.
- **Still moist.** Soil-check lines have a second action, "Still moist". It logs the soil card's moist answer and ticks the line as "Checked"; unticking deletes that check-in.
- **Ticked stays today.** A line ticked today stays on the card, ticked, for the rest of that day.
- **Latest tick only.** A new tick of a line replaces that line's older stored tick without deleting its event, so untick only ever deletes the latest action. The owner chose this (option A) after review round 3.
- **Layout.** At font scale above 1.5, and on two-action lines, the actions sit under the sentence, start-aligned.

## D101. Pot height follows the shape until typed (PR #133)

Pot height follows the shape until typed. The pot step's height field shows the selected shape's height (width x ratio, whole cm) and follows the width; a typed height deselects the shape and stays put; tapping a shape refits; a cleared field stays empty while it is focused, and only when it is left empty (focus moves away, IME Done, Next, Back or Save) is the shape nearest the last height selected (Standard without a width), so a new height can be typed from scratch (owner's option A). With a typed height the stored shape is the one nearest height over width, because every plant has a shape. The stored height for a shape stays unrounded so volumes match earlier saves. Without a schema change a typed height exactly equal to a shape's height reopens as that shape selected, as the stored plant cannot tell the two apart; the pot is the same either way.

## D102. Welcome back (PR #136)

On a trip's return day, Today opens with "Back from N nights away".
- It lists one line per plant whose watering prompt fell on a day away: "<plant>: due since <weekday>", longest wait first. "Due since" is the first day of the last unbroken run of prompting days before the return, replayed with the planner from the events and weather stored up to each day. Days before a plant was added do not count.
- After the plant lines come the weather events the outdoor plants had while away, over every day of the trip (the replay repeats from each forecast window's first day, so a 14-night trip is covered): cold from the day after leaving through the return day, and every other kind from the leave day to the day before the return. They are worded as on Today, followed by "Look over <plants>." A weather line opens its first plant, because a past event has no "what to do" page.
- The close button hides the card for the rest of the day. The card is gone the next day. "I'm back" mid-trip ends the trip today, so it counts only the nights actually away. A trip with no nights shows nothing.
- That morning, at the reminder time (or at once if that time has passed), one "Welcome back: N plants need you" notification goes out on the prompts channel, tagged `back`, opening Today with no actions. N counts the waited plants that still need water. It replaces those plants' own prompts for the day once it is posted; if it cannot be posted, each plant's own prompt is tried as on any other day. Their feed and repot reminders keep their own job.
- The notification is posted at most once per trip, keyed `back|leave|back`, and never when nothing waited.
- The replay of a trip is computed once and kept while the plants, their events before the return, their places and the weather are unchanged, so Today's refreshes and the morning's jobs do not repeat it.
- The ended trip is kept in app-private SharedPreferences (`away_back`) until the day after its return. The data module's stored trip is cleared on its return morning, and the data module is out of scope. These preferences are not part of the JSON export.

## D103. Monstera toxicity reviewed (PR #139)

The owner reviewed the monstera (*Monstera deliciosa*) toxicity draft and approved it as written (data PR #34). Only the human category is known: toxic, from calcium oxalate crystals, as NC State Extension and Clemson both say. Cats, dogs and horses stay unknown, because only NC State names them, and they are shown as unknown, never as safe. The pin moves to data a671f8b so the compiled asset carries the reviewed block. Toxicity is read from the asset by species, so plants added earlier show it too.

## D104. Welcome back reads every day away (PR #140)

The Welcome back card now takes weather alerts from the replay of every day of the trip, not only from the leave day and each forecast window after it (this replaces that part of D102). Waterlogging is raised only for the day being replayed, so a waterlogged day partway through a trip used to be missed. The replays already ran for every day to find the waiting plants, so this adds no planner runs. A plant added during the trip gets alert lines from the day it was added (before, it got none). Cold still counts from the day after leaving through the return day, and every other kind from the leave day to the day before the return. The replay cache key now includes each place's climatology, so a climatology filled in after the card was first read is picked up.

## D105. UI precepts (PR #142)

`docs/PRECEPTS.md` holds the UI's invariants (never traded), ranked priorities, anti-goals and worked conflicts, each with its source. UI slice briefs cite the IDs that a slice touches, and the reviewer names the ID that each UI finding breaks. The owner settled the three points the sources left open: P1 to P3 follow DESIGN section 1 order, and P4 to P6 rank below them in the order shown; DESIGN wins over the mockups by default, and D41 is a one-off; 360 dp is the narrowest width the UI must support (with 2.0x font scale, D62).

## D106. Welcome back replay cache not keyed on today (PR #147)

The Welcome back replay cache is keyed on the trip and the stored inputs, but not on today. The replay reads only the trip's own days, from the leave day to the day before the return, so the current date never changes its result. Keying on it only made a read after midnight replay the whole trip again. The card and the notifications show the same as before.

## D107. Indoor reference use 73 -> 40 ml/day from field weighings (PR #149)

The engine over-predicted indoor use. Three indoor pots weighed in winter (plastic, with drainage holes, peat mix, MEDIUM light, heated flat; mass loss taken as water use) were replayed at K = 1 on synthetic early-December indoor days:

| pot | use pred before | use pred after | measured (wet) | ratio before -> after |
|---|---|---|---|---|
| P (1.495 l, canopy 37 cm, dry top part) | 96.2 | 52.7 | 31.2 | 3.08 -> 1.69 |
| S (0.94 l, canopy 14 cm, succulent) | 13.8 | 7.5 | 4.5 | 3.06 -> 1.68 |
| F (0.725 l, canopy 20 cm, evenly moist) | 28.1 | 15.4 | 25.6 | 1.10 -> 0.60 |

The problem was general, not one plant: two of three pots were over-predicted about 3x. The pachira's earlier 7.8x was partly its wrong light class (HIGH instead of MEDIUM, about 2.5x). Temperature, humidity and material terms are all neutral here. Why the level and not another term:

- The light term cannot carry the fix: halving it needs MEDIUM's typical lux below the class floor.
- No canopy exponent fits: P vs F wants sublinear scaling, S vs F wants superlinear.
- 40 is the minimax level in log space.

The available-water fraction is unchanged. The like-for-like figure, the refill from the engine's dry fraction (the person watered when it felt dry), is within 2x: P 291 vs 169 g held, F 102 vs 174. Doses are therefore unchanged.

Known and not fixed: P's full-bucket capacity is 484 ml against 169 g held (the dry peat probably did not fully re-wet), and the linear bucket had no stress term, which D108 adds. Outdoor paths are untouched. The sim's true plant stays centred on the study's 73 ml (engine-sim Truth.kt unchanged), so the sim does not grade the engine against its own new prior; its stress days rise for that reason. BRIEF 5.5 `reference_use` and the section 11 indoor fixture now say 40, with the UF/IFAS study kept as the original anchor.

## D108. Water stress slows use as the pot dries, FAO-56 eq. 84 (PR #150)

- **Form (FACT).** FAO-56 chapter 8, https://www.fao.org/4/x0490e/x0490e0e.htm, says: "Ks is a dimensionless transpiration reduction factor dependent on available soil water [0 - 1]"; "When the root zone depletion is smaller than RAW, Ks = 1"; "For Dr > RAW, Ks is given by" Ks = (TAW - Dr) / ((1 - p) TAW), with RAW = p TAW. In the bucket's terms, Ks = 1 for d <= p and (1 - d) / (1 - p) above it.
- **Threshold p (PRIOR).** p is the plant's dry fraction, the strategy default or the care data's value. That is the depletion the plant is meant to reach before it needs water. With this choice stress starts where the engine prompts, so the prompt day and the wet-end calibration from D107 do not change.
  - FAO-56 gives no p for container plants. It says "A value of 0.50 for p is commonly used for many crops", and the dry fractions (0.3 to 0.95) bracket that value.
  - Every plant has a dry fraction, because each strategy has a default, so no FAO 0.5 fallback is needed in code.
- **Within the day.** The day is integrated exactly: linear up to p, then exponential decay of the water above it, so a large day cannot jump past p and d never passes 1.
- **Anchors, before -> after.**
  - P days 1-2: 52.7 -> 52.7 ml/day against 31 measured (unchanged by design).
  - P days 4-8 average: 52.7 -> 45.5 ml/day against 14 measured, which moves the error from 3.8x to 3.25x.
  - Outdoor control B is not tuned for.
  - The remaining gap at the dry end is bucket size, not the stress form. P's peat did not re-wet: it held 0.11 of its volume, against 0.22-0.24 for the other pots. That calibration belongs to a separate AWF slice: at 283 ml the same form gives a days 4-8 average of about 22 ml/day (x1.6).
- **Prompt timing per archetype.** Use below p is unchanged, so every archetype reaches its dry-fraction prompt on the same day as before. Only a pot left past its prompt dries more slowly. ocimum-basilicum's extra stress days from its archetype go from 1.7 to 1.0, at the 1.0 limit, so it now passes (14/15 -> 15/15); this verdict sits on the pass line.
- BRIEF 5.3 now describes the stress term. `predictedUseMl` still returns the unstressed use; the repot rule still uses a full pot's use; engine-sim Truth.kt keeps its own stress term.

## D109. Bringing an outdoor plant inside for a while (PR #152)

- **State model.** Two new event types: `BROUGHT_IN`, which stores the destination in a new nullable column `event.placeId`, and `TAKEN_OUT`. Nothing derived is stored. The planner replays the events: the latest `BROUGHT_IN` with no `TAKEN_OUT` after it means the plant is inside, and `PlantStatus.inside` names the place. A second `BROUGHT_IN` replaces the destination. If the destination is deleted, its id no longer resolves, so the plant counts as outside. Only an outdoor plant can be brought in, and only to an indoor place: `Garden.broughtInside` refuses anything else, and an indoor plant ignores the events. When a plant is given another place while it is inside, `Garden.savePlant` stores `TAKEN_OUT` that day, so an old `BROUGHT_IN` cannot take it inside again at the new place or after a later move back outdoors.
- **Why not extend `MOVED`.** `MOVED` is a permanent change of place: the engine maps it to `Event.Moved`, which widens the learning variance. A cold spell indoors is temporary and changes nothing the learning measures, so `BROUGHT_IN` and `TAKEN_OUT` map to no engine event and neither raise the variance nor reset K. A test checks that the belief after a stay inside equals that of a plant that never moved.
- **Engine rule.** The engine is unchanged. From the day of `BROUGHT_IN` the planner advances the plant as `Place.Indoor` at the destination's latitude, light class (the engine's indoor default when the place has none) and dry air, over the same synthetic indoor days an indoor plant uses (21 degC, no precipitation), with the plant's own care profile. From the day of `TAKEN_OUT` it goes back to the outdoor place and its weather. A switch takes effect on the event's date, so a plant taken out the same day it came in counts that day as outside. The forecast and the day strip use the indoor path while the plant is inside.
- **Alerts.** While inside, the plant's engine place is indoor, so `Alerts` raises nothing for it (cold, frost, heat, rain, wind, waterlogging), the dry-spell reason is not shown, and the strip has no frost or rain marks. Other outdoor plants in the same place keep their alerts. After "Taken out" its alerts are computed from that day on.
- **Export v4.** `overgrown-export` goes from version 3 to 4: events carry `placeId`, and `BROUGHT_IN` and `TAKEN_OUT` are valid from v4 only. A v3 file still imports, with no plant inside. On import a `placeId` is cleared when it names a place not in the file, a place that is not indoors, or when the event's plant is not outdoors; such a move counts as outside. A `placeId` on any other event type refuses the whole file. Clearing rather than refusing is deliberate: the app writes these itself (a deleted destination re-exports as null, a place or plant whose kind is edited later leaves a move that no longer fits), and refusing them would make the app refuse its own exports. Room schema 7 adds the column by auto-migration from 6, null on existing rows.
- One tap on a place stores the move and one tap on "Taken out" ends it, on the plant screen and on the Today card or tile. The place buttons appear only once the places have loaded; a tap on a place that has gone or changed kind stores nothing and does not crash.

## D110. Prompts to bring a plant in and take it back out (PR #153)

- **Who is prompted.** Every outdoor plant named in a cold-family event (cold, frost, root freeze) that is not already inside.
- **Look A (default, `BRING_IN_LOOK = BringInLook.WhatToDoPage`).** The cold alert's "What to do" page gets one section per plant: "Bring Boris in from Balcony", its sourced steps each with a tick, and "Where did it go?" with one button per indoor place. **Look B (`BringInLook.TodayCard`).** A compact Today card per plant, place buttons on the card, steps behind "How?". The owner picks a look; the other is removed in a follow-up.
- **Steps.** Only the existing sourced strings of the "What to do" page: tender plants (cold, frost): bring in, indoor spot; strong root freeze: shelter, night in, back out; root freeze caution: night in, back out.
- **Ticks.** Per plant per event, in memory only: not in Room, not in the export, and ticking stores nothing. In look A the steps in a plant's tick card are dropped from the page's own "Steps" list, so no line appears twice. Choosing a place stores `BROUGHT_IN` (one tap, no form) and clears that plant's ticks.
- **No indoor place.** The prompt offers "Add an indoor place", which opens the place editor; Back returns to the prompt.
- **Notification.** The evening cold notification's actions become Brought in, Done, Dismiss (still three). "Brought in" stores the move when the event has one plant and its place is known; the place is the indoor place it last went to if that is still indoor, else the only indoor place. If the place or plant changed since the notification was posted (the place deleted or made outdoor), nothing is stored and the notification stays up. With several plants, or no known place, it opens the prompt instead: the event's page in look A, Today in look B. Done and Dismiss are unchanged; no other kind of event gets the action.
- **Take-out.** Only plants brought in while a cold event named them get it: Garden records the `BROUGHT_IN` id when the as-if-outside status still has a cold alert from today on. From the morning (sunrise + 2 h, as the morning nudge) after the plant's last cold night, Today shows "Take Boris back out to Balcony" with "Taken out" (stores `TAKEN_OUT`), and a notification with the same text and a "Taken out" action is posted once per stay. It never comes while a cold night is still ahead; a job that falls due at night waits for the morning. With no forecast for the coming night at the plant's outdoor place (failed fetch, cleared cache) nothing says the cold has passed, so no prompt is posted; the stay is kept, a later forecast with no cold ahead brings the prompt, and the plant's own card still has "Taken out". The take-out is its own morning notification, timed like the D92 morning nudge but not folded into it.
- **Away.** It does not pause these prompts (D95): a cold night is not a reminder to skip.
- **Known edge.** A plant brought in on the afternoon of the event's last day gets its take-out prompt at once, since that morning has passed.
- On Today an inside plant's own card (D109) and the take-out card both have "Taken out". At 2.0x the "What to do" step numbers wrap because their column has a fixed width (unchanged from main; left for its own slice).

## D111. Weighings can be edited, deleted and undone (PR #154)

Weighings can be edited (grams and note only, never the time), deleted, and a delete undone for the snackbar's few seconds, using the same Edit/Delete row and Undo as history entries (`UndoDelete`: hide, commit when the snackbar goes or the screen is left). Why: the owner could not correct a wrong note and had to log a second entry saying the first was an accident.

- Grams limit: above 0 and at most 100000 g, a typo guard at the trust boundary. Invalid grams keep Save disabled with "Enter a mass above 0 and up to 100000 g."; `Garden.updateMass` refuses them too, and the Log form uses the same limit.
- An empty note is stored as "" (the column is non-null; making it nullable would be a Room schema and export format change). It reads as no note everywhere.
- Mass-change lines are computed from the visible entries, so they follow an edit or delete. Deleting the only weighing leaves the card's title and log form.
- No schema change, export format unchanged; the engine still never reads weighings.

## D112. Indoor plants left to dry: half bucket, half use (PR #156)

- **Evidence:** field weighings, indoor, 4 pots (gram scale, plastic nursery pots with holes, 1 h drain).
  - Indoor pots of plants left to dry kept only 0.085-0.12 of their volume after a drained watering from the state the person judged dry. The engine assumed about 0.33.
  - Their use was about 1.7x below prediction. Prompt timing matched only because the two errors cancelled, so the dose was 2-3x what the pot took.
  - A pot kept evenly moist kept 0.24 of its volume, and an outdoor pot 0.22. Both are near Bilderback's 25-35 % reservoir.
- **Mechanism (a hypothesis, no citation claimed):** dried nursery mix re-wets only in part from one pour, which runs through and out. The evidence is that more water poured meant more kept: 169 against 127 g.
- **Decision:** PRIOR `INDOOR_DRYING_SHARE = 0.5` on both capacity and use for indoor dry-out-fully and dry-top-part plants. Prompt timing is unchanged and the dose matches the pot.
  - `AVAILABLE_WATER_FRACTION` stays FACT, as the saturated reservoir.
  - Evenly-moist, wet-feet, epiphyte and outdoor pots are unchanged: no anchor supports moving them, and the outdoor control fits as is.
  - The sim truth draws a re-wetting share of 0.4-1.0 for the same plants.
  - `WaterBalance.capacityMl(plant)` and `doseMl(depletion, plant)` are the plant-level forms; `capacityMl(pot)` returns the saturated reservoir. The pot overload of `doseMl` is removed: the before-you-go list now uses the plant dose.
- **Checks:** predicted vs measured uptake P 145 vs 127 g (1.14x), S 161 vs 114 (1.41x), F 102 vs 174 (0.59x); on main P was 291 (2.29x) and S 321 (2.82x). Dose P 167 ml vs 146 (1.14x), S 176 vs 131 (1.34x); on main 334 and 351 ml. Days from full to prompt at K = 1: P 6, S 41, F 7, unchanged.
- **Sim effect:** indoor truth use is still centred on 73 ml a day, the UF/IFAS pothos figure, but the field weighings show indoor use far lower. The truth bucket now shrinks to 0.4-1.0 of the reservoir while its use stays on 73 ml, so the truth dries faster than the engine expects, and indoor sim stress and error rose:
  - Belgrade indoor, engine: stress days 47.7 -> 72.5, dry-out error 11 % -> 25 %, never accurate 10 % -> 17 %, use error 29 % -> 40 %.
  - Belgrade indoor, baseline: stress days 163.1 -> 226.2.
  - Archetypes: monstera 26.8 -> 77.1 stress days, dracaena 61.9 -> 106.8.
  - Every sim gate and archetype verdict still passes.
  - Follow-up: recentre the indoor truth use on the field data.
- **Citrus and salvia:** these outdoor species (10.7 -> 23.3 and 11.1 -> 23.6 stress days, both passing) moved only as a random-sequence artifact. The new truth draw shifts the shared random sequence for the plants after it, and their engine is unchanged.
- **Known open item:** the evenly-moist anchor F is under-predicted about 3x on wet use (15 against 47 g/day). One pot does not justify a shared change, so it is not fixed here.
- Goldens re-recorded: the pothos dose "about 900 ml" -> "about 450 ml" on the Plant screen (6 variants), and the before-you-go lines for fern and pachira "about 700 ml" -> "about 350 ml".

## D113. Sim truth: indoor plants left to dry use what the field pots used (PR #158)

- **Old truth:** indoor use = 73 ml x canopy ratio x light term (lux x U(0.5, 2), exponent U(0.75, 0.95)) x material x lognormal multiplier (sd 0.4) x dry-air 1.15, for every indoor strategy; bucket x re-wetting share U(0.4, 1.0) for dry-out-fully and dry-top-part (D112). Those pots dried far faster than real ones and indoor sim stress rose.
- **New truth:** the same, times an indoor dry-use share U(0.14, 0.42) for indoor dry-out-fully and dry-top-part plants only (`WaterBalance.dryingShare < 1`). Everything else is 1.0. It is a sim assumption, not a FACT, and is labelled so in Truth.kt. It is drawn last from each plant's own `Random`, so no other draw moves.
- **Why:** field pots P (31 g/day wet against 96 predicted at 73 ml) and S (4.5 against 14), D107, used about a third of the study level. This truth gives pot P a median of 110 ml/day at 73 ml, so the share is centred on 0.28. For pot P on an early-December day the truth has p10 13, median 30, p90 62 ml/day, against 31 measured and the engine's 26 (40 x 0.5). The spread straddles the engine, so it is not graded against its own prior.
- **Unchanged:** evenly-moist and wet-feet indoor truths (field pot F used about 3x the engine's figure) keep 73; epiphytes have no anchor; the outdoor truth, and every outdoor row of the sim report, is byte-identical.
- **Brief discrepancy:** the brief gave the dry-strategy ratio as 0.55-0.6 of the 73 ml-scaled use. The D107 numbers give 0.55-0.6 against the 40 ml figure and 0.32-0.33 against 73. The truth follows D107.
- **Sim effect, Belgrade indoor, before -> after:**
  - Engine: stress days 72.5 -> 16.0, overwet 0.6 -> 0.6, waterings while wet 0.3 -> 0.3, prompts 94.4 -> 64.5, still wet 14 % -> 25 %, dry-out error 1.5 d (25 %) -> 2.0 d (14 %), answers to accurate 10.0 -> 9.5, never accurate 17 % -> 13 %, use error 40 % -> 20 %, plants with no dry-out prediction 0 -> 3.
  - Baseline: stress days 226.2 -> 95.7, dry-out error 6.0 d (233 %) -> 5.0 d (45 %), use error 38 % -> 24 %.
  - The engine still beats the baseline on stress days (16.0 against 95.7), dry-out error (14 % against 45 %) and use error (20 % against 24 %). Its still-wet share is higher, as before (25 % against 8 %).
- **Archetypes, stress days before -> after:** monstera-deliciosa 77.1 -> 8.6, dracaena-trifasciata 106.8 -> 24.8, citrus-limon 23.3 -> 6.1, salvia-rosmarinus 23.6 -> 6.5. Every verdict still passes; species tested only outdoors are unchanged.
- **Correction to D112:** D112 put the citrus and salvia moves down to the shared random sequence. That is wrong: both species have an indoor block, so their archetype run includes the "belgrade, indoor" scenario, and that scenario is what moved. Each truth plant draws from its own `Random`, so there is no shared sequence.
- **Test:** `IndoorTruthTest.truthForPStraddlesTheEngineAndCentresOnTheWeighing` (p10 13.1 < engine 26.4 < p90 62.2, median 30.0 within 15 % of the measured 31.2) fails with the share at 1.0 (median 110); `onlyIndoorPlantsLeftToDryGetTheLowerUse` checks that evenly-moist and outdoor plants keep 1.0.

## D114. Owner decisions: Warmth 4, the bring-in flow, the release plan, the planner work order

Owner decisions not recorded before. Warmth 4 is built in this PR; the rest is the order of work that follows.

- **Warmth 4:** indoor places become "spots". Each indoor spot has one of four warmth picks, a single row of taps on the place edit screen, each with one hint line in the user's words:
  - Warm (default; a normal heated room): 21 °C.
  - Cool spot (by a window or behind a curtain, a cold sill): 17 °C.
  - Cold room (unheated): 14 °C.
  - By a heater: 25 °C.
  - The pick is passed to the engine's existing indoor temperature term as `roomTempC` (`WaterBalance.indoorTempTerm`, 0.03 per °C from 21 °C, bounded ±20 %), both for a plant in the spot and for an outdoor plant brought into it. Outdoor places pass nothing. Light stays a per-plant pick.
  - Stored as the enum name in `place.warmth` (database version 8, WARM on every existing row, so no plan changes on upgrade). An export without the field, or with a name this app does not know, imports as Warm. The export format version stays 4: the field has a default, so older and newer files both read.
  - The four temperatures sit in the data module's `Warmth` enum, labelled PRIOR, because this slice was fenced off the engine. Warm equals the engine's indoor reference, so it changes nothing. Move them to `Coefficients.kt` when the engine is next touched.
  - The add-plant wizard creates a new indoor spot as Warm; the pick is on the place edit screen. Changing a spot's warmth affects predictions from then on (the replay uses the current spot), and no logged entry is rewritten.
  - A cold-glass warning (leaves touching a cold window) comes later.
- **Bring-in flow layers:**
  - Notification actions "Brought in" and "Details".
  - Today card in look B, plus a one-line reason, and a one-time explainer.
  - "Brought in" always opens a spot chooser: saved spots, Change, and New spot, all by taps.
  - A Details page ordered: why -> bring-in steps -> "If it stays outside".
  - Drop the "Done" ticks. Remove `BRING_IN_LOOK` (look A goes).
  - Per-context K for plants that move between outside and a spot.
- **Release plan (pending owner confirmation):** closed beta late December, open beta February, 1.0 May-June.
- **Planner work order, items 4-8:**
  4. Surface-evaporation term (FAO-56 dual coefficient, ch. 7 eq. 69): top 2 cm layer store, full after watering; stage-1 indoor rate PRIOR 2 mm/day (1-4) x unshaded pot-top area, falling as it dries; outdoor Ke per FAO-56; no new learned number; sim truth gets the same mechanism with a wide range. Revisit D112's halving afterwards. Sources: FAO-56 ch. 7; Kerschen 2016 HortTechnology 26(6); Gubb 2018 AQAH 11; VT Extension SPES-750.
  5. Data, toxicity first: hardy herbaceous perennial archetype; 11 species (peace lily, aloe, kalanchoe, dieffenbachia, oleander, then ZZ, poinsettia, cyclamen, hydrangea, heather, olive); toxicity references NC State Plant Toolbox plus UC ANR; name rows to the planner's row 64; Serbian common names as search aliases; cultivar/trade names map to species; "not supported yet" for air plant, lucky bamboo in water, Venus flytrap.
  6. Wizard: ambiguous names show every match with one distinguishing line; matching ignores diacritics, allows edit distance 1-2, accepts plurals; outdoor pick-by-look tiles.
  7. Boris: a quiet Today header (44-48 dp, placeholder glyph, one summary line, tap opens a "This week" sheet) and a "Why?" sheet on the soil-check and bring-in cards; no floating bubble; voice rules D52.
  8. Launch: Play closed test with 12+ testers for 14 days, then Play and F-Droid production; opt-in "Send feedback"; watch one-week retention.
- **Test:** `WarmthTest` (temperatures per pick, in a spot and brought inside; cold room < cool spot < warm < by a heater in predicted daily use; outdoor places unaffected; imports without the field or with an unknown value read Warm), `MigrationTest.versionSevenMigratesWithEveryPlaceWarm`, `PlaceEditorTest.anIndoorSpotKeepsTheWarmthPickedAndAnOutdoorPlaceHasNone`. Goldens: `place_editor_indoor_light_1.0x` re-recorded with the warmth row; new `place_editor_indoor_light_{1.0,2.0}x_full`.

## D115. Bring-in flow, and the owner's release plan of 10 Dec

- **Flow.** Look A and the `BRING_IN_LOOK` switch are gone; look B's per-plant Today card stays.
  - **Notification.** The cold evening notification has two actions, "Brought in" and "Details"; Done and Dismiss are dropped for cold. They only took the notification down and stored nothing, so nothing is lost. Other kinds keep Done and Dismiss. "Brought in" is an activity intent: with the app closed it opens on the spot chooser. Nothing is stored from the notification itself. The title is unchanged.
  - **Today card.** Title as before, plus one line with the coldest forecast low in whole degrees, as the notification title gives it, and its night (the event's nights when no low is known). A low that rounds to 0 reads "0 °C", never "−0 °C". Then "Brought in" and "Details". The first card ever shown also has one explainer line. It is stored in the onboarding preferences once shown, so it never comes back, also after a restart, and it is once ever, not once per plant.
  - **Spot chooser** ("Where did Boris go?"), opened by every "Brought in", also with exactly one indoor spot. Each saved spot is one tap target with its name and its warmth and light in words. One tap stores `BROUGHT_IN` there and goes back. The spot last used for this plant is listed first. "Change" opens the place editor for that spot. "New spot" asks warmth (the four D114 picks with their hints) and light (the four light classes) by taps; the name is optional ("Indoors", then "Indoors 2", ...). "Brought in here" appears once both are picked, saves the spot at the plant's place's latitude and longitude, and stores the plant in it. With no indoor spot only "New spot" shows.
  - **Details page** (from "Details" on the card and the notification): the why with the nights' lows, the bring-in steps, then "If it stays outside" with the remaining steps of the event. It ends with one "Brought in" button while a plant is still out. There are no ticks and no Done. Other kinds of event keep their page as it was.
- **Edges.**
  - Several plants in one event: the chooser asks for each plant in turn (one screen per plant, the simpler choice). An "all to the same spot" default would need a second control on every row. The notification names them all; Today has one card per plant.
  - Double tap, or a plant already inside: the chooser stores each plant once, and `Scheduler.broughtIn` refuses a plant already inside, so no second stay is stored. A chooser opened for a plant already inside goes straight back.
  - At 2.0x font the chooser rows and the Details page wrap and nothing is cut (captures in the PR). Options with a hint line (the warmth picks) are full-width rows everywhere `Choice` shows them, so a short one is not narrower than the rest.
- **Spot light.** `PlaceEntity.lightClass` is read again for indoor spots: it is the light a plant brought in for a cold spell gets (`Planner.insidePlant`; null reads as medium). "New spot" sets it. The place editor still has no light row (D87: light belongs to each plant), so "Change" can change a spot's name and warmth but not its light, and an older spot with no light reads "medium light". Open: whether the editor should get a light row for spots used for bringing plants in.
- **Text and sources.** No new care step: the bring-in and stay-outside steps are the existing sourced strings, split between the two sections (`bringInSteps`, and the rest of the event's steps). For root freeze caution the bring-in section now starts with the shelter step (unheated garage, shed or cold cellar; Penn State and Illinois Extension, as on the strong level). "No unheated room? Bring it in for the night" then follows the step it answers. New text is the explainer only, which never says "safe": "Bringing it in is the easiest way to protect it: the soil in a pot gets much colder than soil in the ground." Sources: Iowa State University Extension, "Bringing plants indoors is the easiest way to protect them from frost or freeze damage" (yardandgarden.extension.iastate.edu/how-to/how-protect-plants-frost-and-freeze); University of Illinois Extension, potted plants' "amount of media is small and will get much colder than soil in a landscape" (extension.illinois.edu/blogs/good-growing/2020-11-18-overwintering-potted-plants).
- **Tests replaced.** They tested the one-tap store and the cold Done/Dismiss, which no longer exist:
  - NotificationsTest: `broughtInOnTheEveningNotificationStoresTheOnePlantInItsOnlyIndoorPlace`, `broughtInToAPlaceNoLongerIndoorsLeavesTheNotificationUp`, `withTwoIndoorPlacesTheOneLastUsedIsChosen`, `withNoIndoorPlaceOrSeveralPlantsBroughtInOpensThePromptAndStoresNothing`, `doneOnTonightsNotificationAnswersThatNightOnly`, `dismissOnTonightsNotificationAnswersThatNightOnly`.
  - BringInTest: look A's `theColdPageShowsEachPlantsStepsWithTicks...` and `withNoIndoorPlaceThePageOffersToAddOne...`.
  - AlertHelpTest: a cold event's page no longer has the "Nights" and "Steps" headings. Its nights sit under "Why", and its steps are split into "Bringing it in" and "If it stays outside". So `theTitleAndSectionsAreHeadings` checks help_why, help_bring_in and help_stay_out instead of help_nights and help_steps. The tests that waited for help_nights to know the cold page was open (or asserted it absent) use help_bring_in. The frost test clicks the page's "Brought in" instead of Done, which the cold page no longer has.
  - Their replacements are listed in the PR.
- **Release plan (owner, 10 Dec; replaces D114's release line).**
  - Closed alpha in December: Play closed test plus F-Droid.
  - Open beta in February, with the indoor engine tuned.
  - 1.0 after a spring of outdoor data, May-June.
  - 1.0 adds growth tracking: a "has it grown?" prompt every 6-8 weeks in season, an optional photo, and it updates the plant's width.
  - 1.0 adds a symptom checker: the user taps symptoms; the plant's own history comes first, then sourced per-species problems. No photo or AI diagnosis, and it never says "safe". This narrows the brief's out-of-scope "diagnosis" to photo or AI diagnosis. Moved from 1.0 to 1.1 by D172.
  - Full Boris mascot art in 1.0, in the Today header (D114 item 7), not a bubble.
- **PR #161 review minors.** The four Warmth temperatures move from the data module's `Warmth` enum to `Coefficients.kt` when the engine is next touched. Cold room 14 °C already sits on the -20 % bound of the indoor temperature term (0.03 per °C x 7 °C = 21 %, clamped to 20 %).

## D116. Owner decisions of 10 Dec not yet recorded: planner work-order details, spots, V1 species target

D115 records PR #162 (bring-in flow, release plan, 1.0 scope, Boris in the Today header). This entry records the rest of the coordinator handover of session c29, so it no longer lives only in the coordinator's scratch.

- **Planner item 1 (copy and principle fixes)** was built in PR #160: `reason_dry` "Should be dry by now.", weighing under Developer options, one overflow per history row, a wet answer on every Today soil card, step numbers sized to the font.
- **Places are spots, not rooms.** A cold-glass warning for frost-tender plants comes later (D114).
- **Bring-in flow, planner additions:** one verb per action and a single bottom button (planner C.5.5).
- **Per-context K** (planner B2.3, the next engine slice): a separate learned log K for indoor and outdoor; soil answers during an indoor stay update the indoor K only.
- **Surface evaporation, done means** (planner item 4): the fern-type pot's use within a factor of 1.4 of measured over a cycle; the pachira's day 1-3 decline reproduced; the snake plant unchanged; the harness no worse.
- **Data** (planner item 5): the bulb archetype comes after V1, and so do the three bulb entries (D172). Toxicity references are NC State Plant Toolbox and UC ANR, never ASPCA.
- **Wizard tiles** (planner item 6): Balcony flowers, Vegetables, Shrub or small tree (or tiles by place).
- **Boris** (planner item 7): art comes later, five flat states with two dot eyes, from the owner's sketches; the owner approved a pose concept (not shippable art) to be redrawn as flat vectors in the Boris slice. Fallback if the header adds noise: empty states, About and the voice only.
- **Launch** (planner item 8): store listing per the planner's section D.1; feedback is a prefilled GitHub issue plus e-mail.
- **V1 species target:** as many species as cover about 80 % of the plants people own. A research pass (no build) ranks species by open popularity proxies (Wikipedia pageviews, Google Trends, iNaturalist cultivated observations, market top lists, houseplant forums), Europe first, plots cumulative coverage, tags each with effort (reviewed / name row on an archetype / new species entry), and proposes a cut line to the owner. Banned sources still apply. V1's last coverage step is in D172.
- **Owner's own pot data:** days a plant spent indoors are left out of outdoor tuning; this is offline calibration only, the app needs no change (weighings never become a runtime input). Check that the pot height correction reads pot height and the rain area reads pot-top width.
- **Flakes:** `WeighingEditTest.aCommaIsADecimalMark` failed main CI once at 85a95ff (Play variant, rows not yet loaded at `openEntryMenu`), and `BeforeYouGoCardTest.stillMoistAnswersTheSoilCheckAndUntickingDeletesTheAnswer` hung once (`runBlocking` in `plan()` inside `waitUntil`). One slice fixes both.

## D116, as built. Per-context K for a plant brought inside

PR #165 (85b3578). Code cites D116, which records the owner's definition; this records the implementation. It replaces D109's "BROUGHT_IN and TAKEN_OUT ... neither raise the variance nor reset K".
- **Two contexts, not one per spot.** OUTDOOR and INDOOR, by the engine place's kind. K corrects the model's error, and the outdoor (ET0-driven) and indoor (reference-use) models err differently: D107 and D112 recalibrated indoors while the outdoor control fit. Indoor spots differ mostly in inputs the model already takes (light, warmth), and one K per spot would rarely get enough answers to learn.
- **The first stay inside starts from the prior** (`KBelief()`), the same start a new indoor plant gets. Seeding it from the outdoor mean was rejected: an outdoor K pulled low by outdoor-only error would carry inside and delay the prompt, and the indoor model is the one calibrated on field weighings. The cost is earlier soil checks during a first stay, because the prior is unsure (sd 0.5).
- **While away**, the parked K gains the daily process variance, as it would have at home, so a stay with no answers leaves the outdoor K exactly as if the plant had never moved (InsideTest). The weather-gap bump goes only to the active K, because it concerns the active context's weather. A repot widens both, because the pot is shared. A move widens only the active one.
- **Carried over:** depletion, the last soil check and the repot advice belong to the pot. `kAtDayStart` takes the new K on a switch, so the repot advice that day is judged with it.
- **Learning dots:** a plant brought inside shows the inside K's progress (answers given inside, against the inside K's confidence). A plant that never moves is unchanged. Answers dated before the plant's acquired date are no longer counted, because the replay never learned from them.
- **Warmth temperatures** are now PRIORs in `Coefficients.kt` (`ROOM_TEMP_*`). Warm is `INDOOR_TEMP_REFERENCE_C`.
- No schema or export change: nothing derived is stored. The sim report should be byte-identical, because no sim plant changes context.

## D117. Surface evaporation from the pot top; D112's use halving replaced

PR #166 (94c8a48). The top 2 cm (PRIOR) of the pot is tracked as its own layer, FAO-56 chapter 7: wetted by any watering and by rain, evaporating at a stage-1 rate over the exposed share of the pot top, Kr = 1 until 40 % of the layer's water is gone (PRIOR; FAO gives REW as a depth) and in proportion to what is left after (eq. 74). Indoors the rate is 2 mm/day (PRIOR, planner range 1-4) and a canopy shades at most half the top (PRIOR). Outdoors Ke = min(Kr (Kc max - Kcb), few Kc max) x ET0, Kc max 1.2 (eq. 72), Kcb the canopy coefficient over the covered share, few = 1 - geometric cover, because the outdoor canopy coefficient was measured on whole containers and already holds a covered top's evaporation. The term is not scaled by K, pot material, water-use factor or water stress. D112's halved bucket stays; its halved use becomes a use share of 0.35 (PRIOR): pot P's dry-end use (14 g/day) sets the level, anchor S (dry top, never watered) only bounds it from below. Evenly-moist pot F keeps use share 1, so the surface term adds to it; F's measured wet-day loss (25.6 g/day against 22.7 predicted) leaves room for that.
Known limits: K learns more slowly, since `Learning.update` assumes predicted depletion scales with K and the evaporation part does not (KMinTest needs 10 days, was 8); a check-in is read as the pot's depletion and leaves the top layer as it was, because wetting it would add evaporation that is not there; the indoor rate's sources (Kerschen 2016, Gubb 2018, VT SPES-750, from the D114 planner) were not re-checked; pot P's stage 1 runs a little long against its weighings.

Laptop merge with #165: the top layer belongs to the pot, so it is not parked with the other context's K; `PerContextKTest.theTopLayerBelongsToThePotAndCarriesOverWhenThePlantComesInside`. Review minors left open: the baseline's interval (`Baseline.kt` ~135) still uses `dailyUseMl` alone, so for indoor plants left to dry it got about 1.4x longer and is no longer "the same knowledge as the engine"; with K_MAX 3.0 and the 0.35 share, the most an indoor dry-strategy plant's learned use can reach is about 1.05x the indoor reference (was 1.5x), so a pot really drying in 5 days stays on soil checks (TodayTest moved to fourteen-day cycles); closed by D127.

## D118. Add-plant name matching and outdoor looks

PR #167 (0d8e6d6). The name search compares names folded: lower case, Serbian Cyrillic written as Latin without diacritics (ђ and đ as "dj"), diacritics and apostrophes dropped, other punctuation as one space. Only the typed name is also tried in its English singular forms (-ies to -y, -es and -s dropped where English adds them, cacti to cactus); stored names are never changed, because some only look plural (Abies). A hit ranks by how it holds the typed name: the whole name, a whole word, a word's start, inside a word. Only when nothing matches that way may a name differ from the typed name: no letters under 4 typed letters, one from 4, two from 8 (optimal string alignment, against the start of any word). At most 8 hits show, except every hit sharing a name with a shown one, so a shared name always shows all its plants (D84); under a shared name each row shows its tell_apart hint where it has one, else the accepted name, never both. A row is labelled by a name in the script the person typed when one matched. English plurals only: Serbian plural endings ("sukulenti", "kaktusi") are not handled.
The look tiles split into Indoors and Outdoors; the group follows the person's choice, else the picked look, else where the plant lives. Every shipped archetype has exactly one look: succulent, leafy, fern, orchid indoors; summer flowers, geranium or fuchsia, tomato or pepper, rosemary or lavender, flowering shrub, citrus or olive, conifer outdoors; leafy herb in both. This amends D38: Herb now carries the archetype outdoor-leafy-herb rather than none. Plants saved with the old Herb pick keep no archetype and are not migrated.
Review minors fixed in PR #187: the Indoors/Outdoors switch is now a `Choice` chip group, so it no longer looks like the look picks, and its title is the chip group's label (same string); `WizardStateSaverTest` round-trips the saved look group (null, false, true) and the picked look.

## D119. Boris quiet Today header and Why? sheets

PR #168 (7a759bc), D114 item 7. Today opens with one summary line and a 44 dp mark; a tap opens the week (today plus six days: weather events and each plant's next prompt from `nextPrompt`). The mark is the app's launcher icon on moss in the plain voice; in the Boris voice it is `boris_front`, and the Boris voice also puts a 40 dp pose beside the Why heading (`boris_question` on the soil check, `boris_explaining` on the bring-in), fixed in dp so large font scales do not crowd the heading. The art is v3 (`boris_front/question/explaining.xml`); v4 replaces it under the same file names. Each Why now draws its own heading (`WhyHeading`), so it can choose its pose. Voiced (D52): the header line, and the first line of a soil-check Why. Plain in both voices: the week sheet, the soil Why details, and the whole bring-in Why (event plus its sourced Why line, rule 7). The soil Why describes the engine reason (UNCERTAIN, winter DRY_BY_MODEL, WINTER_FLOOR) and gives no care advice. The bring-in Why is on `BringInCard`, the only bring-in card since #162, so it shows by default; its button row is a FlowRow so the three buttons wrap at large font scales.
Review minors fixed in PR #187: the soil card's Why? uses `WhyButton(flushStart = true)`, which pulls the button back by its own start padding so the word starts at the answer buttons' edge (the bring-in card's Why? sits inline after other buttons, not indented, so it is unchanged); in the week sheet each day's heading now sits directly on its rows, which keep `Spacing.grid * 2` between them, so the gap under a heading is no larger than between rows and the day-to-day gap is unchanged.

## D121. Add-plant questions: one light, plain rain and wind, defaults shown

PR #176, question audit items 6, 7, 8, 14, 15, 16. The sun question is gone: light is one choice (Direct sun / Bright, no direct sun / Medium / Dim) with Medium selected. Rain is Fully open / Partly covered / Fully covered and wind Sheltered / Normal / Exposed, each with a hint; the default is selected and its hint starts "Default". "Not sure" is removed everywhere, so a skipped question keeps the default (partly covered, normal, medium). The place editor uses the same composables, words and defaults, so a place made in either screen starts the same (the editor's old default was fully open). Answers are tiles with a check mark (I5). A light class has one name on every screen. Looks gets "Other / not sure", stored with no archetype, so the general defaults apply; a typed-name plant reopens with no look selected, since Other cannot be told apart from no look. Alerts: the wind alert is not raised for a SHELTERED place.

## D122. A place with plants cannot be switched to indoor

Question audit D3. Switching an outdoor place to indoor would leave its plants with no light class. Asking every plant's light in the place editor is a larger change than the editor needs, so Save is blocked with a short reason while the place has plants; an empty place switches freely. To move plants indoors, put them in an indoor place first.

## D123. Porous pot material is stored as unglazed terracotta

Question audit item 14. "Porous: concrete, fabric, wood" is a wizard choice only. It is stored as UNGLAZED_TERRACOTTA because the engine's PotMaterial enum and its factors are outside this slice, and porous pots dry like terracotta. A plant saved as Porous reopens showing Unglazed terracotta. The owner may want a real enum value later.

## D124. Cold events: one name per severity; held plants before a trip

Question audit D6 and D10. A cold event is named by its severity, alike on the alert card, the Today line and the notification title: "Severe frost" for roots freezing hard in the pot (ROOT_FREEZE_STRONG), "Frost" for a tender plant's frost or the milder root freeze (FROST, ROOT_FREEZE_CAUTION, whose advice says how bad), and "Cold nights" for a night below the plant's own minimum (COLD). LabelTableTest holds each severity to one name across the three surfaces and keeps the three names apart. The day strip marks frost on exactly the days the plant gets a cold alert named frost (frost or either root freeze), so a hardy plant at 2 °C shows no frost the alerts do not raise, and a hardy pot below the root-freeze threshold keeps its mark. Before you go: a plant held today (frost, cold or rain) whose care falls due before the return gets its own line, "Basil: Due, but wait: frost tonight. Check it when you're back", with "Got it". It counts as left to do on the card's "Ready to go" and in the before-you-go notification until ticked. The Medium light class is named "Medium light" everywhere, so a spot reads "Cool spot · Medium light".

## D125. Boris blinks and sways, only in the app and only with animations on

Boris's Today mark and the Why? sheet poses move gently: the eyes blink (scaleY to 0.1 about the eye line and back in 150 ms, at random gaps of 3 to 6 s) and the body and eyes sway ±1.5° about the top of the pot on a 4 s sine, while the pot stays still. Every duration is multiplied by the system animator duration scale, and at 0 the art is the exact still. The three pose drawables gain named groups (`sway_body_0`, `sway_body_1`, `sway_eyes`, `blink`) and no path changes; the at-rest `captureToImage` tests (`BorisMotionTest` `atRest*`) are what guarantee the moving art at rest is pixel-identical to the still. `LocalBorisMotion` defaults to false and only the app root turns it on, when animations are not off, so previews, goldens and existing screen tests draw the exact still and do not depend on animation timing. The compose test clock also cancels the loop while it auto-advances, and a test drives it only on a paused clock. A test that builds `MainActivity` directly sets the scale to 0 first, as the Today fetch test does.

## D126. Strings stay split per screen and are translated on Hosted Weblate

The app's English text stays in one `strings*.xml` file per screen under `app/src/main/res/values/`, and Hosted Weblate (the project "Overgrown" exists in a trial workspace; whether the Libre plan covers it, as it does Aegis, is unverified) finds each file as its own component through component discovery, with translations in `values-<language>/` under Weblate's Android language code style (so Serbian Latin is `values-b+sr+Latn`). Weblate pushes its commits to the `weblate` branch of this repository (GitHub pull request VCS, push branch `weblate`, write access through the Hosted Weblate GitHub App) and opens pull requests from it to `main`, so translations pass the same review and checks as code and never land on `main` directly. Small per-screen components keep each translator's queue short and make merge conflicts between a code change and a translation rare, and discovery means a new screen file needs no Weblate setup. Strings that only join other strings (`two_sentences`, `list_pair`, `sentence`), format codes and the app name are `translatable="false"`, so translators see only words; counts use plurals and placeholders are positional, so a language can reorder them. The app offers a language only once at least 95% of its translatable entries are filled, as Aegis does: the `TranslatedLocales` value source in `app/build.gradle.kts` counts each `values-<language>/` folder against `values/` (a string-array counts once, and only when it has as many items as the English one, all filled and all different, because kotlinx-datetime rejects anything else; plurals count by their `other` item), the `writeLocalesConfig` task writes `xml/locales_config.xml` from that list, the manifest names it as `android:localeConfig`, and `localeFilters` keeps only English and those languages in the APK (`localeFilters` takes the folder qualifiers such as `pt-rBR` and `b+sr+Latn`; only `locales_config.xml` gets BCP-47 tags such as `pt-BR`), so the per-app language list in Android settings follows the translations without a hand-kept list and a half-done language never ships. A string still missing in an offered language falls back to English, and lint reports `MissingTranslation` as a warning instead of an error so a partial translation from Weblate never breaks the build. The care database's plant text is data, not app text, and stays out of Weblate. Month and weekday names come from `<string-array>` resources in `strings_dates.xml`, so they are translated like any other string; if a translated array still has the wrong count, a blank or a repeated name, `Texts.DateNames` uses the English names instead of crashing.

## D127. The baseline's interval comes from the engine; indoor dry plants can learn up to 1.5x reference use

Two review minors left open by D117.

The baseline's summer interval (`Baseline.summerIntervalFromEngine`) divided the dry fraction by `dailyUseMl` alone, so it left out the surface evaporation the engine adds and, for indoor plants left to dry, came out longer than the engine's own interval. It now steps `Engine.advance` from `Engine.initial(plant)` on the midsummer day with rain set to zero (the baseline handles rain with its own holds) until the depletion reaches the dry fraction, and counts the last day part-way. There is no second copy of the water balance: transpiration, surface evaporation and, outdoors, the Ke term all come from the engine. For a pachira (dry top part, 37 cm canopy, 1.5 L pot, high indoor light, 44.8° N) the interval goes from 1.87 to 1.65 days. The engine-sim report's baseline column uses this function, so its baseline numbers change. The engine-sim report calls it once per plant on every scheduled day, so `Baseline` keeps each plant's interval after the first call (`Plant` is a value type and the midsummer day is fixed per `Baseline`). Its 365-day loop guard, which is also the longest interval it returns, moved to `Coefficients` as the prior `BASELINE_MAX_INTERVAL_DAYS`.

Learned K was capped at `K_MAX` = 3.0 for every plant. D117 drew indoor dry-strategy plants' use from a drying layer that is half the pot (`dryingShare` 0.5) at 0.35 of the plant's use (`INDOOR_DRYING_USE_SHARE`), so the most use such a plant could learn was `K_MAX` × 0.35 = 1.05 times the indoor reference, against 1.5 before. A pot drying faster than that could not be learned. The ceiling is now per plant: `WaterBalance.kMax(plant)` = `K_MAX` × `dryingShare` / `dryingUseShare`, which is 4.29 for indoor dry-strategy plants (4.29 × 0.35 = 1.5 times the reference, as before D117) and stays 3.0 wherever the drying share is 1, so outdoor and evenly-moist plants are unchanged. `Learning.update` takes the ceiling as a parameter with `K_MAX` as its default; the engine and the baseline pass `kMax(plant)`. No new tuning constant. The engine-sim report's engine numbers change for indoor dry-strategy plants that learn past 3.0.

`D127Test` pins the ceiling on an indoor dry pot (50 cm canopy, 2 L, 20 cm tall, medium light) whose true K is 4.0, between the old and the new ceiling, with every soil check answered from that truth over 150 days from midsummer. Before, K stayed pinned at 3.0 and the predicted gap was longer than the true one. Now the learned K passes 3.3 and the predicted gap equals the true gap. The test does not ask the pot to move off soil checks. The model's spread (sd) moves only through the variance updates of each check-in, not through the ceiling, so it ends near 0.19 with and without this change, just under the 0.2 confidence line, and the check-in count does not tell the two apart. Learning here stops short of the truth: K stops moving once its spread falls under the 0.2 confidence line and soil checks end, which two ports of the loop put at about 3.6 to 3.8 for a true 4.0. That is enough for the true gap, which is the same for any K above about 3.3, so the test asserts K past 3.3 rather than closeness to 4.0.

Rejected: raising `K_MAX` for all plants (changes share-1 plants, which D117 did not touch); `K_MAX` / 0.35 = 8.6 for indoor dry plants (far looser than any plant was allowed before D117); a separate constant for the indoor ceiling (the ratio already follows from the two shares). Tests: `D127Test`.

## D128. One home screen replaces the Today and Plants tabs

Reverses DESIGN section 9, decision 3 (two tabs, Today and Plants). The owner found the two-tab layout bad and the tabs unnecessary, and wanted Boris more prominent: big but not ridiculously big, small when he has nothing to say, and there until you do what he asks. The mock in #196 was approved in the owner's words "looks good, wire it".

The app now opens on one home screen (`HomeScreen`): Boris at the top, then a card for each plant that needs you, then the other plants as tiles. There are no bottom tabs; back from home leaves the app, and every route that used to land on Today or Plants lands on home. Places and Settings stay behind the top-bar icon. When Boris wants something his mark is `BIG_BORIS_MARK` = 112.dp, well under a quarter of the screen,; his row grows with his line and is never capped, so the line is never clipped at large font sizes. With nothing to ask he is small and says one line. A search field shows only when more than `HOME_SEARCH_THRESHOLD` = 8 plants rest as tiles.

With one ask on screen, Boris's line names the plant and what to do but not the dose; the card carries the amount (D52), in both voices. `TodayScreen.kt` became `HomeScreen.kt`, and `PlantsScreen.kt` and the old `TodayContent` list are removed rather than kept beside home. `TodayCards.kt` stays: home draws its alert cards, action cards and resting tiles. Deleting a plant now happens only from its own screen, behind a confirm dialog; Undo stays on places, events and weighings.

Rejected: keeping the tabs with Boris added on top (the owner called the tabs unnecessary); keeping the Plants list as a second screen behind an icon (a near-duplicate of the home tiles).


Follow-up (#196 test round): the first wiring capped the Boris row at 200.dp. At font scale 2 the cap cut Boris's line off (`AccessibilityTest` at 2x), so the cap was removed; the mark stays 112.dp and only the line grows. Three tests had a premise from the tab layout and were changed to keep what they check: `AccessibilityTest.aTwelveLetterNameIsNeverCut` opened the plant from a Plants-tab row, and now opens it by the click action of the first node carrying the name (on home that is Boris's card, whose centre is an answer button); `AlertHelpOtherKindsTest.tapCardAndExpect` taps the alert card by its click action after scrolling to it, since on the default small test screen the card sits below Boris; the two cleared-alert notification tests waited for "Today" twice (top bar and tab) and now wait for the home title heading.

## D129. Long lists on the plant screen scroll inside a capped height

The owner asked that a plant's history, both the activity and the weights, have a maximum length and scroll. The History card's timeline and the weighing entries under Calibration each grew with every entry and pushed the care info, the calibration card and Delete far down the page. Each list now sits in `CappedList` (`PlantParts.kt`): a column with `heightIn(max = Spacing.listCap)` and its own `verticalScroll`, inside the page's scroll. `Spacing.listCap` is 360 dp, one theme token used by both lists; about six history rows or four weighings with their changes show before the list scrolls. `heightIn(max)` rather than a fixed height, so a short list takes only its own height; an empty history shows its empty line with no list, and no weighings draws no list at all, so neither reserves space. The `take(50)`, `take(30)` and `MAX_TIMELINE_PHOTOS` caps stay, because the page is not a lazy list and every photo shown is decoded.

Nested scrolling is Compose's default: a drag on the page outside a list scrolls the page, and a drag that reaches a list's end carries on to the page. The weighing being edited stays inline in the list; focusing one of its fields brings it into view through both scrolls, so the keyboard does not cover it. TalkBack reaches every row through the list's scroll actions. A list that fits is not a scroll container of its own (`verticalScroll(enabled = maxValue > 0)`), so TalkBack does not call it scrollable and the page's scroll reaches its rows. Compose's test `performScrollTo` scrolls only a node's nearest scrolling parent, so a test reaching a row inside a list longer than the cap first scrolls the list onto the page; `WeighingEditTest` saves that way now, because the open editor makes its list longer than the cap (its assertions are unchanged). The `weighing_*` goldens change because their harness held the entries in an unspaced column; the list now carries the card's 10 dp gap, as the plant screen already showed.

Rejected: a "Show more" button (one more tap, and the list still grows the page once opened); turning the page into a lazy list (a rewrite of the whole plant screen for two lists); a cap per list (one token keeps the two cards alike). Tests: `HistoryScrollTest`; goldens `history_events_*` and `history_weighings_*`.

## D130. Soil checks keep the ask margin of one standard deviation (PR #198)

The owner asked whether checks timed nearer the point where "dry" and "not dry" are equally likely would learn a plant's drinking rate faster, like a binary search. The engine asks an unsure check when `d * exp(k * sd)` reaches the dry fraction, with k = 1.0.

`./gradlew :engine-sim:askTiming` (docs/reports/ask-timing.md) ran the same plants, people and weather under k = 1.0, 0.5, 0.0 and an expected-information rule (ask at d = 0.7, where P(dry or drier) is 0.5). The sd of log K after 3, 5 and 10 answers was about 0.29, 0.24 and 0.20 under every rule: answer noise (0.5 log units) caps what one answer teaches, so a later ask does not teach more, it only spaces answers out and delays confidence (indoor median 35.5 days at k = 1.0, 86 at k = 0.0). Expected information gave 2-3x the stress days; k = 0.0 doubled indoor stress; k = 0.5 cut outdoor stress by 2-3 days a plant-year but raised indoor stress and delayed confidence everywhere.

Decision: keep k = 1.0. The margin stays a parameter of `Engine.recommend` for later experiments; the shipped path passes 1.0. A per-plant margin in days of slack (owner, 18 Dec: daily use as a share of the pot sets how long a fast plant can sit past dry) is parked: it would be a safety change, and these numbers give later asks no learning gain to buy.

## D131. Boris on home: 96 dp when nothing is asked, 144 dp while something is (PR #203)
The owner found Boris too small on home (18 Dec, on the beta): 44 dp in the compact header, which is also what he sees in away mode, and 112 dp in the block while something is asked. PR #203 rendered three variants of each on the home page, light, at 1.0x and 2.0x: compact 44, 72 and 96 dp in away mode, big 112, 144 and 176 dp with one water ask. The owner picked compact 96 dp and big 144 dp from those captures; 176 squeezed the ask line to four lines.

Decision: `HEADER_MARK` = 96.dp and `BIG_BORIS_MARK` = 144.dp, in Boris's voice only. The plain voice's app mark keeps its 44 dp slot (`APP_MARK`, D114), in the header and in the ask block, so the plain screens do not change. The look switch used for the captures is removed. At 2.0x the header line and the ask line wrap beside the mark and are not clipped (goldens `boris_header_boris_light_2.0x`, `today_full_boris_light_2.0x`).

## D132. Photos get their own card and a full-screen viewer
The owner (18 Dec, on the beta) asked that photos not be mixed into the history: a separate thing to tap with the newest shown, opened full screen and flicked through, the same from the plant's picture. He also found the image not good; the history showed each photo as a 240 dp thumbnail, so quality could not be judged.

Decision: History lists events only. A Photos card above it shows the newest photo across the card's width, cropped to 4:3 so the card keeps one height whichever way the photo was taken, and the count; tapping it opens `PhotoViewer` at the newest. "Add photo" moves from the action buttons into this card, which shows only that button when there are no photos. The viewer is Compose foundation's `HorizontalPager` (no new dependency) on black, newest first, with the date, Close, "Use as picture" and Delete for the photo shown. Each page is decoded with the existing `thumbnail` at the screen's longer side in px (`viewerLongSidePx`), not the 240 dp thumbnail, so the photo is seen at screen sharpness; the pager composes only the page shown and one neighbour each side, so at most three are decoded at a time. Stored photos are unchanged (originals up to 4 MB, else 3000 px long side).

The viewer is drawn over the plant screen inside its Scaffold rather than in a dialog, so the screen's snackbar, and with it Undo, shows over it. Deleting a photo keeps its confirm dialog and now also offers Undo, like every other delete on the screen (I10): the photo leaves the card and the viewer at once and is deleted when the snackbar goes; deleting the picture's photo still gives the glyph back, once the delete commits. The viewer's open state is not saved: a rotation closes it. "Use as picture" is offered for every photo but the current picture, including one whose file is missing; such a picture shows the glyph, as a missing picture does today.

Rejected: a grid of all photos (one more screen before the photo itself); decoding at the stored size (up to 3000 px, several times the screen's pixels for no visible gain). Tests: `PhotoViewerTest`, `PlantPictureTest`; goldens `photos_card_light_1.0x`, `photos_viewer_light_1.0x`.

## D133. The photo viewer draws a decoded preview at once, then the sharp photo
The owner (19 Dec, on the beta at 4e3934a) found that tapping a photo showed a black screen for a while before the photo appeared. The viewer drew nothing until it had decoded the photo at the screen's long side, which for a stored photo of up to 3000 px or 4 MB means reading and decoding the whole JPEG.

Decision: a process-wide in-memory cache of decoded photos (`PhotoCache` in Photos.kt, an `android.util.LruCache` keyed by file and requested long side, bounded in bytes at an eighth of the heap) sits behind `thumbnail`, and so behind `cover`, which the Photos card and the round plant picture already use. A viewer page draws, in its first frame, the largest decode of its photo already in the cache, fitted to the screen as the sharp one will be; the photo is uncropped at every size, so the swap keeps the same bounds and nothing moves. The screen-size decode runs off the main thread as before and replaces it, and is cached too, so reopening a photo is instant. Only when a page has neither after 150 ms does it show a centred progress indicator, so a fast load never flashes one; a missing or unreadable file shows its placeholder and no indicator. Pages are still composed for the current photo and one neighbour each side.

Cost, from the sample sizes: for a 3000 x 4000 photo on a 2400 px screen the viewer's decode samples at 1 (4000 / 2 is below 2400), a full 12 MP decode, then a scale. The card's decode on a 1080 x 810 px slot asks for 1440 px, samples at 2, a 3 MP decode, and is already in memory when the viewer opens, so the first frame costs no decode at all. Cached files are named once by UUID and never rewritten, so an entry cannot go stale; one for a deleted photo ages out of the LRU.

Rejected: an image-loading library (a new dependency for one cache); a spinner with no preview (still a blank page on every open); decoding a smaller preview first in the viewer (a second decode on the critical path when the card has usually decoded one already). Tests: `PhotoCacheTest`; `PhotoViewerTest.theViewerDrawsWhatTheCardDecodedBeforeTheSharpPhotoIsReady`, `aSlowLoadShowsTheSpinnerOnlyAfterTheDelayAndUntilThePhotoArrives`, `aMissingFileShowsThePlaceholderAndNoSpinner`.

## D134. Owner picks of 19 Dec, part A: porous pots, the light warning and frost copy
The owner (19 Dec) decided four things.

1. Porous pots (concrete, fabric, wood) are saved as their own `POROUS` value instead of `UNGLAZED_TERRACOTTA`, so the edit screen reopens them as Porous. The engine gains `PotMaterial.POROUS`, which `WaterBalance.materialFactor` maps to the terracotta factor, so its output is bit-identical to terracotta (`aPorousPotGivesTheSameOutputAsUnglazedTerracotta`). Pots already saved as terracotta stay terracotta: they cannot be told apart. The simulator's truth model (`Truth.draw`) still tests for terracotta only and is outside this slice.
2. The wizard's "Needs more light" warning needs the light question to have been shown: `WizardState.lightSeen` is set when the indoor exposure step is first composed, is saved with the instance state, and until it is set the chosen class is not compared. Going Back and forward keeps it set.
3. "or cover" is dropped from every English cold and frost string (`event_do_tender`, its Boris twin, `alert_cold`, `alert_frost`); a Covered action is post-V1. The help page's separate "if it cannot be moved, cover it" step is advice, not an alternative offered, and stays. `NoCoverCopyTest` fails if "or cover" returns to a string.
4. Frost notification titles read "Frost Mon–Wed. Bring Boris in." and "Severe frost Mon–Wed. Bring Boris in.", under new keys `notif_event_frost_bring` and `notif_event_cold_strong_bring` because the shape changed (the old keys are removed; other locales fall back to English until translated). Several plants join through the app's list helper: "Bring Boris, Fern and Ivy in." The title's day range uses an en dash (`today_day_range_title`); I applied it to every event title, so "Cold nights Tue–Wed: Basil" matches, while cards and lines keep the hyphen.

## D135. Owner picks of 19 Dec, part B: a "Very cold" indoor spot at 10 °C
The owner (19 Dec) asked for a "Very cold" warmth level for a stairwell, an unheated hall or an overwintering spot, about 10 °C; no "Hot" level.

1. `Warmth.VERY_COLD` is `Coefficients.ROOM_TEMP_VERY_COLD_C` = 10 °C, a PRIOR from the owner's stairwell. It is stored by name like the other levels, so an older build reads it as Warm (`Warmth.of`). The pickers list `Warmth.entries`, so it sits after Cold room and before By a heater, next to Cold room; its hint is "A stairwell or an unheated hall, around 10 °C".
2. The indoor temperature term was `1 + 0.03 (T - 21)` bounded at ±20 %, so 14 °C already sat on the 0.80 floor and 10 °C would have been read as a cold room. The fixed cold floor had no source. FAO-56 (https://www.fao.org/4/x0490e/x0490e07.htm) calls the vapour pressure deficit "an accurate indicator of the actual evaporative capacity of the air"; at equal relative humidity it scales with the saturation vapour pressure, eq. 11, e°(T) = 0.6108 exp(17.27 T / (T + 237.3)), which Annex 2 Table 2.3 gives as 1.228 kPa at 10 °C and 2.487 kPa at 21 °C. So the cold side now stops at e°(T) / e°(21 °C), the drop in the air's drying power, instead of at 0.80: the plant's use cannot fall by more than that from cold air alone. The 0.03 per °C slope stays (PRIOR); it lies above the ratio down to about -8 °C, so indoors the new floor only keeps the term positive. The warm side keeps its +20 % bound.
3. Terms before and after: Warm (21 °C) 1.00 and 1.00; Cool spot (17 °C) 0.88 and 0.88; Cold room (14 °C) 0.80 and 0.79 (the old floor no longer clips it, -1.25 % use); Very cold (10 °C) new, 0.67 (0.80 had the old floor applied); By a heater (25 °C) 1.12 and 1.12. The simulator never passes a room temperature, so no simulator row moves.
4. No warning compares a plant's minimum temperature with an indoor spot's warmth: the cold alerts read the outdoor forecast only. A tender plant in a Very cold spot is therefore not warned; whether it should be is left to the owner.

## D136. Owner picks of 19 Dec, part C1: one light per plant; the bring-in flow asks it
The owner (19 Dec) decided that a plant has one light setting, its own, and that the light of a plant brought in can be set when it is brought in. Read with D87 (light belongs to each plant) and D115 (a spot's stored light was what a plant brought in got), the light asked on bring-in is the plant's own `PlantEntity.lightClass`, not a place field.

1. **No place light on any screen.** The place editor loses its light question (it had one again since D115's open item); saving keeps whatever light the place stored before, unseen. A spot in the chooser reads only its warmth ("Cool spot"), so `spot_words` is gone. "New spot" asks warmth and the plant's light and saves the spot with no light. The database column stays (no migration).
2. **Shape of the light step.** A tap on a saved spot no longer stores at once: the chooser shows the spot's name, the light question "How much light does Boris get here?" (the same four tiles as the wizard, under a question about the plant, not the spot) and "Brought in here", with "Another spot" to go back to the list. "New spot" keeps one screen with warmth, light, name and "Brought in here". This is one more tap for a saved spot; it was chosen over a light row above the spot list because the preselect depends on the spot picked. "Brought in here" saves the light as the plant's own, then stores `BROUGHT_IN`.
3. **Preselect.** The plant's own light (from an earlier stay, or from when it lived indoors), else the light the spot stored before this change, else Medium. So a first bring-in to an old spot plans exactly as before unless the person changes it, and a second bring-in starts from the first one's light.
4. **Planner.** `insidePlant` uses the plant's own light, else the spot's stored light, else Medium. Stays recorded before this change, for a plant with no light of its own, therefore plan as they did. The plant has one light, so every past stay replays with its current light, also stays in another spot.
5. **The wizard keeps an outdoor plant's light** when it is edited (it used to clear it), so editing the pot does not undo the light asked on bring-in. It is unused outdoors.
6. **Known edge.** Database version 5 copied each place's light onto its plants, outdoor ones too. An outdoor plant never edited since may still carry that old light; it is now preselected and used for its past stays instead of the spot's. No outdoor place screen has asked for light since D87, so this is expected to be rare.
7. **Tests replaced.** PlaceEditorTest's `anIndoorPlaceLightCanBeChangedAndAMissingOneReadsAsMedium` and `anIndoorPlaceWithNoLightShowsMediumAndSavesIt` tested the removed light row; `anIndoorPlaceWithNoLightSavesNone` replaces them, and the first test asserts no light question or answer is on the editor. BringInTest's saved-spot tests tap "Brought in here" after the spot.

## D137. Owner picks of 19 Dec, part C2: longer trips and a later leave day
The owner (19 Dec, "Allow both") allowed away mode to take trips longer than 14 days and a leave day later than tomorrow. Days past the forecast are planned on typical weather (the climatology fill of D104), and the person is told so.

1. **Limits.** Leave up to 14 days from today (`AWAY_LATEST_LEAVE`); trips up to 28 days (`AWAY_MAX_DAYS`). `AwayPeriod` itself has no limit, as before.
2. **Shape of the sheet.** Still chips only, one tap per choice. The leave row is "Leaving today", "Leaving tomorrow" and "Later…"; "Later…" adds a row of leave days from the day after tomorrow to 14 days on, labelled like the return chips ("Sun", then "Sun 6 Dec"). The first 14 return days show at once, as before, so a trip of up to 14 days from today or tomorrow takes the same taps as before; a last "Longer…" chip adds days 15 to 28. The return days are split in two groups: those whose every night away is in the forecast (back on or before today + `Planner.FORECAST_DAYS`), then the line "The forecast ends Sat 5 Dec. Later days are planned on typical weather." and the rest. TalkBack reads "Typical weather" on each chip of the second group. The sheet scrolls, for 2.0x text with every day shown.
3. **The note on the sheet.** The return day is chosen by the tap that saves, so the sheet cannot show the note for the trip chosen. The note heads the chips past the forecast and each of those chips says it to TalkBack; a 7-day trip's chip has neither (AwayTest).
4. **Before you go.** For a trip back after the forecast, each plant's next watering is planned up to the return on typical weather (`Planner.status` takes how many days to plan; `Garden.beforeYouGo` plans that far and takes only the next watering from it, so the alerts stay the forecast's). A plant due on day 15 of a 20-day trip now gets a water line instead of being "fine" until the forecast's end. The card's last line is the same typical-weather note, with the forecast's last day; it replaces "(forecast covers up to …)" after the fine plants and shows even when no plant is fine.
5. **Upcoming trips.** A trip whose leave day has not come pauses nothing (`AwayPeriod.pauses`, read by every reminder and prompt job). Today shows it as "Away from Sunday until Sun 6 Dec" with "Cancel trip", which ends it as "I'm back" does; Homecoming keeps no trip for one ended before leaving, so there is no Welcome back. On its leave day the banner turns to "Away until …" with "I'm back", also on a screen left open over midnight. A trip saved for tomorrow is now upcoming until tomorrow too (it used to read "Away until" at once); the banner golden therefore stores a trip that left today. Editing is saving another trip from the sheet, which replaces it, as before. "Before you go" shows from saving the trip, as before, also for one leaving in two weeks; its notification still comes the day before leaving.

## D138. Review minors from the owner-picks slices (D133, D134, D136, D137)

1. **Back-out text (D134).** `event_back_out` and its Boris twin say "can go back out for the day"; "or be uncovered" is gone with the cover alternative. `help_step_uncover` is removed from the strings and from the tender steps, since the cold help no longer tells anyone to take a cover off; `help_step_cover` stays as D134 decided. `NoCoverCopyTest` fails if "uncovered" returns to either variant.
3. **New spot light (D136).** The New spot form asks "How much light does <plant> get here?" like the saved-spot step. The `PlaceEntity.lightClass` KDoc says it is the preselect and the fallback for a plant with no light of its own.
4. **Later… chip (D137).** "Later…" is selected while a later leave day is chosen, and a tap on it toggles the row of leave days, so a second tap folds them away and the chip never does nothing.
5. **Tests.** A prompt job runs with a trip leaving in five days and still posts (`aTripLeavingInFiveDaysStillPostsTodaysPrompt`); the round picture opens the viewer with its image and no spinner (D133).

## D139. Review minors from the photo viewer (D133)

1. **Save failure under the viewer.** The "Could not add the photo" message is part of the Photos card, which the full-screen viewer covers. While the viewer is open it now shows the same message in white above its buttons (`PhotoViewer(message = ...)`); the look is otherwise unchanged. Test: `aFailedSaveWhileTheViewerIsOpenShowsItsMessageOnTopOfTheViewer`.
2. **Round picture during an Undo.** A photo waiting out its delete's Undo is already gone from the card and the viewer, but the round picture still drew it and a tap opened the viewer at the newest photo instead. The round picture now gives the glyph back while its own photo waits out Undo, so a tap opens nothing; Undo brings the picture back, and a commit leaves the glyph, as before. Deleting a different photo leaves the picture and a tap opens at its photo. Tests: `tappingThePictureWhileAnotherPhotoWaitsOutItsUndoOpensAtThePicturesPhoto`, `tappingThePictureWhileItsOwnPhotoWaitsOutItsUndoOpensNothing`.
3. **`PhotoCache.largest` in composition.** It copied the whole cache to find a file's largest decode, on the main thread, for each viewer page. The cache now keeps the largest decode per file, updated under a lock where entries are added or evicted (off the main thread, in `get`), so `largest` is one map lookup and copies nothing. Behaviour is the same, including falling back to a smaller decode when the largest is evicted (`PhotoCacheTest`). It stays a lookup inside `remember` rather than moving to a background coroutine, which would have lost the first-frame preview D133 depends on.

## D140. Large-font and locale minors (PR #215), and the simulator's Porous pot

1. **Mass and unit stay together.** Weighing lines keep the mass and its unit together with a no-break space in the resource strings (`calibration_entry`, `weigh_change`, `weigh_change_rate`), so comma locales keep it too. `LocaleFormatTest`'s list test calls `Texts.joined`.
2. **Bring-in Why?.** It is always on its own row, flush start, because its wrap inside the FlowRow cannot be known. At 1.0x the card is about 40px taller, matching the soil card.
3. **Spacing.** Boris week sheet text rows get `Spacing.grid` under their heading. `Choice` gains `labelGap` (default `Spacing.grid`); only the wizard look group passes `Spacing.grid * 2`, which moves wizard step 1 at all scales.
4. **Porous pots in the simulator (D134).** The engine treats `POROUS` as unglazed terracotta (`WaterBalance`), so `TruthPlant.draw` gives it the terracotta material range (1.05 to 1.45) instead of the plastic-like one. The sim report does not change, since `Report.kt` never draws a Porous pot. Test: `aPorousPotDrawsTheTerracottaMaterialFactor`.

## D141. Indoor light follows the window's direction through the year

The research in [seasonal-light.md](research/seasonal-light.md) found that indoor light at a window swings much more than day length for north and south windows (a south window at 45 N gets more direct sun in winter than in summer), while east and west windows track the extraterrestrial radiation Ra. It recommended model G-NS (section 6); this builds it.

1. **The question.** The add-plant wizard's indoor light step and the bring-in light step (saved spot and New spot) ask "Which way does the window face?" with North, East, South, West and Not sure, Not sure preselected. Bring-in starts from the plant's own stored direction when it has one. "Use compass" (rotation-vector sensor, no permission, hidden on a phone without one) selects the nearest of the four. The owner asked that the phone be held up with its back pointing out of the window, like a photo of the view, not laid flat: within 60 degrees of upright the rotation matrix is remapped (`remapCoordinateSystem(AXIS_X, AXIS_Z)`) so the azimuth is where the back faces; held nearer flat, the top's azimuth is used. a heading exactly half-way goes to the next direction clockwise (45 is East), and the heading is magnetic, a few degrees off true north, which does not change the nearest of four.
2. **The engine (G-NS).** `Solar.windowLight` is Ra for East and West, Ra + w x Rv for North and South, with Rv the analytic extraterrestrial beam on a vertical plane facing that way (`Solar.verticalBeam`, the closed form of compute.py's `ra_vertical`), and the mean of the four for Not sure. `WaterBalance.indoorLightHours` gives the day's light hours as the set day's day length times S(day) / S(set day), so the DLI on the set day is exactly the old one. `WINDOW_SUN_WEIGHT` w = 1.08 is a PRIOR fitted in-sample (range 0.69 to 1.55); latitude is clamped to 66 degrees (FACT: beyond it Ra and day length reach zero at the solstice); the ratio is bounded to 1/14.2 to 14.2 (PRIOR: the largest the research measured, a north window in Edinburgh). A set day in polar night takes its day length at 66 degrees.
3. **The set day (`lightSetOn`).** A plant's light counts as set, and its date stored, when the plant is added, when its light class, lux or window direction changes, when the wizard's light check is run, and when it is brought in (which always confirms the light). Days before the set day keep the plain day-length light, so a history replay does not change.
4. **Migration (DB 8 to 9).** `plant.windowFacing` (null = Not sure) and `plant.lightSetOn` are added. Every existing plant gets `lightSetOn` = the upgrade day (SQLite's local date), not its add date: with the add date, a plant added in June would drop to its winter curve on the upgrade day, a jump in its forecast the person never caused. With the upgrade day the new term equals the old one exactly that day (MigrationTest) and the season is applied from then on. Exports gain both fields (export version 5); an older export imported sets every plant's light on the import day for the same reason, and an import with an unknown direction or a bad date is refused.
5. **Simulation.** The sim's indoor truth gains a window at any angle (uniform), a true sun weight drawn wider than the PRIOR range (0.3 to 2.5), and the measured daily radiation from the archive, so its light is `trueLux x P(day) / P(set day)` with `P = (Rs / Ra) x (Ra + w x Rv)`; the set day's P uses the site's mean Rs / Ra, so `trueLux` stands for a day of typical weather. The person answers the nearest of four, Not sure on 30 % of plants and a neighbouring direction on 10 % (sim assumptions). The report gains Sydney (-33.87, fetched with `fetch_weather.py`) and indoor plants at every site; the baseline's midsummer day is January's in Sydney. Belgrade indoor's engine stress days rose from 10.6 to 27.5 a year, but almost all of that is the new truth (clouds and sun on east and west windows the engine does not see): with the same truth and the old day-length light the engine had 33.7, and its relative dry-out error fell from 33 % to 27 % with the window model (Edinburgh 64.7 to 49.1 stress days, 32 % to 25 %). Seville's relative error rose (20 % to 29 %) at the same 2.0 days; Sydney is about the same. The archetype and ask-timing reports keep the older truth (their plants have no set day) and their sites, so they do not move.
6. **Tests.** `SeasonalLightTest` (engine): the Belgrade June/December table within 1 %, East equals West equals Ra, Rv for E/W fails the test, Not sure is the mean, Sydney's north window swings least, the set day is exact, a 70 N plant equals the 66 N one with no division by zero. Data: migration, export round-trip, old export, bad direction, when the light counts as set. App: the wizard and bring-in save South and show it again, a fake rotation sensor held upright with its back at 170 degrees picks South (80 picks East; flat with the top at 170 also picks South), no compass without the sensor. Sim: the window truth equals the old truth on and before the set day.

## D142. A plant left to dry fully gets a smaller bucket, and a partial watering never leaves a pot drier

Owner kitchen-scale weighings, Dec 2026 (private), compared the engine's pot water against the scale for four small indoor and outdoor pots. Weights only set the PRIORs below offline; they are never an engine input.

1. **Capacity comparison.** Like for like: the scale's grams between full and the state that was weighed against the engine's water between full and that same state. For a pot weighed against the state the person judged dry this is the engine's ml to its dry fraction; for one weighed from bone dry it is the whole bucket.

   | Pot | Scale reference | Engine before | Engine after | Before vs scale | After vs scale |
   |---|---|---:|---:|---:|---:|
   | 0.5 L 9 cm pot, outdoors, dries its top part | full to judged dry | 87.5 ml | 87.5 ml | -17 to -21 % | -17 to -21 % |
   | 1.5 L 12.6 cm nursery pot, indoors, dries its top part | full to judged dry | 145.3 ml | 145.3 ml | -14 to +14 % | -14 to +14 % |
   | 0.94 L 10.8 cm nursery pot, indoors, dries fully | full to bone dry (bucket) | 161.0 ml | 141.7 ml | +41 % | +24 % |
   | 0.73 L 9.9 cm nursery pot, indoors, kept evenly moist | full to bone dry after a soak (bucket) | 253.8 ml | 253.8 ml | +12 % | +12 % |

   Only the 0.94 L pot was outside 25 %. The 0.73 L pot's engine ml to its dry fraction (101.5 ml) is 35-37 % below what the scale saw above the pot's chosen dry point, but that dry point is about 0.7 of the bucket, deeper than the 0.4 the engine lets a plant kept evenly moist dry; at that depth the engine holds about 180 ml (+11 to +18 %). That is a question of the dry fraction, not of capacity, and is left open. The halved bucket of the 0.5 L pot's plant when it is brought indoors (D112) is also left open.

2. **Model: re-wetting depends on how dry the mix gets.** FACT, the form: Fields, Fonteno & Jackson 2014, HortScience 49(3):336-342 (https://woodsubstrates.cals.ncsu.edu/wp-content/uploads/sites/39/2020/02/hydration-efficiency.pdf): "At 50% IM, all three commercial mixes wet up to CC with the first hydration"; "at 25% IM, none of the mixes hydrated fully with the first hydration event". A plant left to dry fully starts its watering drier than one left to dry its top part, so its share of the pot's reservoir is smaller. PRIOR `INDOOR_DRY_OUT_FULLY_SHARE` = 0.44 (range 0.3-0.5); plants that dry their top part keep `INDOOR_DRYING_SHARE` = 0.5. The 0.94 L pot kept 0.35 of the pot-only reservoir from bone dry. 0.44 is the lowest value that keeps that pot's days from full to the prompt within 30 % of their value before D112 (`IndoorCalibrationTest`: 29 days against 41; 0.43 gives 28), and it puts the bucket within 25 % of the scale (+24 %). Both bounds are close and the value is fragile: it sits at the edge of the `IndoorCalibrationTest` guard (`daysFromFullToPromptMoveNoMoreThanThirtyPercent`), so any later change that shortens that pot's days to the prompt, or lowers this share, fails that test, and any change that raises its bucket can push it past 25 % of the scale. The use ceiling `kMax` stays on `INDOOR_DRYING_SHARE`, so D127 does not move. The AWF rule for small pots (0.30 plus 0.01 per cm below 15 cm, at most 0.35) is unchanged: the two pots that dry their top part and the soaked pot are within 25 % with it.

3. **Partial watering.** A watering that did not run out of the bottom still sets depletion to `PARTIAL_WATERING_DEPLETION` = 0.2, for pots with and without holes, but a pot already wetter than that keeps its depletion: `min(depletion, 0.2)`. Before, a nearly full pot was set to 0.2, drier than before the watering. A share of the deficit (0.8 refilled, the undrained pot by the app's dose) was tried and dropped: it believes a pot wetter after a top-up than the flat 0.2, the private replay showed the engine already late after the 0.73 L pot's top-ups, and in the simulation it cost about 4 indoor stress days per plant-year in Belgrade.

4. **Simulation.** The truth's re-wetting share for a plant left to dry fully is drawn from 0.3 to 1.0 (0.4 to 1.0 before, and still for plants that dry their top part), so the truth still reaches below the engine's share and below the field pot. Every row of `docs/reports` that moved against main, with every cell that moved:
   - `sim-report.md`, outdoor: no row moved. The bucket share applies indoors only and the partial-watering edge changed no outdoor row.
   - `sim-report.md`, indoor engine (provider ET0), from the wider truth and the smaller bucket of plants left to dry fully. Main's engine on the new truth has stress 27.8, 49.5, 50.2 and 35.5, so the stress rise is the truth's, and this engine is slightly below main's on the same truth in every city.
     - Belgrade: stress 27.5 to 27.1, prompts 73.1 to 74.2, answers to accurate 21.0 to 13.0, use error 31 to 32 %.
     - Seville: stress 44.6 to 49.0, prompts 87.5 to 88.9, use error 33 to 34 %.
     - Edinburgh: stress 49.1 to 50.0, prompts 97.5 to 99.4, answers to accurate 8.5 to 10.0, never accurate 13 to 10 %.
     - Sydney: stress 33.3 to 35.1, prompts 71.3 to 71.6, dry-out error 1.5 to 2.0 days and 24 to 25 %, answers to accurate 7.0 to 7.5, never accurate 37 to 33 %, use error 35 to 34 %, plants with no dry-out prediction 8 to 7.
   - `sim-report.md`, indoor baseline, from the wider truth and the smaller bucket, which the baseline's dose and use also take from `WaterBalance.capacityMl`:
     - Belgrade: stress 61.7 to 61.4, prompts 62.9 to 64.1, still wet 10 to 9 %, dry-out error 5.5 to 5.0 days, answers to accurate 8.0 to 7.5, never accurate 23 to 27 %, use error 44 to 45 %.
     - Seville: stress 103.1 to 105.6, prompts 76.0 to 76.9, still wet 9 to 8 %, use error 42 to 43 %.
     - Edinburgh: stress 79.0 to 80.0, prompts 98.5 to 99.6, dry-out error 5.0 to 4.5 days and 46 to 44 %.
     - Sydney: stress 103.9 to 107.0, prompts 61.2 to 61.9, dry-out error 5.0 to 4.0 days, answers to accurate 4.0 to 4.5, plants with no dry-out prediction 9 to 10.
   - `sim-report.md`, headline still-wet table: Belgrade indoor baseline 10 to 9 %, Seville indoor baseline 9 to 8 %, the same cells as above.
   - `ask-timing.md`, indoor (Belgrade), from the same two causes; the outdoor tables did not move.
     - k = 1.0: stress 10.6 to 10.5, checks 20.5 to 20.6.
     - k = 0.5: stress 11.3 to 11.1, checks 19.7 to 19.8, sd after 10 answers 0.21 to 0.20.
     - k = 0.0: stress 21.3 to 20.8, checks 17.4 to 17.3, sd after 10 answers 0.21 (29 plants) to 0.20 (30).
     - Expected information: stress 26.5 to 26.8, checks 16.1 to 16.5, never confident 1 to 0.
   - `archetype-test.md`: only the indoor succulent (left to dry fully), in both runs. Stress 13.1 to 16.1, dry-out error 3.8 d (16 %) to 4.0 d (22 %), plants with no dry-out prediction 10 to 11; still a pass.

5. **Tests.** `PotCapacityTest`: the 9 cm 0.5 L pot (AWF 0.35, 175 ml, 87.5 indoors when it dries its top part), the 0.94 L 10.8 cm nursery pot of a plant left to dry fully (141.4 ml, smaller than the same pot drying its top part), pots of 15 cm and taller, tall and default pots (AWF 0.30, 600 ml for 2 L), a watering that did not run out (0.2, never full, with and without holes) and one on a pot wetter than 0.2 (keeps its depletion; fails on main's rule). `DryingShareTest` splits the two indoor shares and pins that `kMax` is the same for both. No app pixels change; no stored data changes.

## D143. Outdoor plants learn fast in spring

[spring-learning.md](research/spring-learning.md) sections 4 Q2 and 5 found that what slows spring learning is the asymmetry rule, not the process noise: for a plant whose `droughtAsymmetry` is NONE, or IN_HEAT on a cool day, a "drier than predicted" answer waits for a second one before K moves, and in spring nearly every surprise is in that direction. The owner wants the beta to work through spring.

1. **Rule.** In `Engine.checkIn`, for an outdoor plant on a spring day, `drySideFast = Learning.band(moisture).start > depletion`: the answer's own direction is the fast one, so a drier answer raises K at once and a wetter one lowers it at once. Nothing main applies at once is delayed. Indoor plants, and outdoor plants on any other day, keep the care data's `droughtAsymmetry` rule exactly; indoor rows of every report are unchanged.
2. **Spring day** (`Engine.isSpringDay`): the day length on the check-in date (FAO-56 eq. 34) at least `SPRING_DAY_LENGTH_H` = 12.0 h (PRIOR, 11.5-12.5) and longer than the day before, and the mean of the last `WINTER_MODE_WINDOW_DAYS` (7) days' mean temperature at least `SPRING_MEAN_C` = 8.0 °C (PRIOR, 5-10). Signed latitude, so at Sydney spring is September to December. **The day-length rule ends spring at the summer solstice**, when the days stop getting longer, however cool it still is; a cold spring that warms late gets fewer fast days.
3. **Edges.** Missing weather days: the mean is over the days there are, and a spring day needs at least `SPRING_MIN_WEATHER_DAYS` = 4 (PRIOR, 3-7, a majority of the window), so a plant added in spring with no history keeps the care-data rule for its first days. Latitude is held within `WINDOW_LATITUDE_LIMIT_DEG` (66.0, D141): beyond the polar circle the day length sticks at 24 h from late April and would end spring weeks before the solstice; held at 66.0 it keeps rising to the solstice.
4. **The sim's research model** keeps its own `isSpringDay` (no 4-day minimum, next-day day-length comparison, no latitude clamp), so `docs/research/spring-learning/results.md` still regenerates unchanged; pointing it at the engine's moved up to 105 of its rows by 0.1-0.2. `SpringModel`'s default config is now the engine before D143: still main's engine exactly indoors (`theDefaultConfigIsMainsEngine` now compares indoor runs, and asserts the outdoor runs differ).
5. **Noise threshold.** A report row counts as worse only if its full-year stress rises by more than 0.5 day per plant per year (PRIOR: the research's constants sweep moved rows by up to 0.4 d and called that the same). No outdoor row rose; every one fell.
6. **Moved cells**, before (origin/main 6a85bc6) to after. Every outdoor cell that moved, with its reason; no indoor cell moved. The common reason is item 1: answers in spring now move K at once in both directions, so K catches the spring rise sooner (stress down) and the higher K carries on into summer, autumn and winter (a few more prompts, and slightly more waterings on still-wet soil).
   - `sim-report.md`, outdoor (stress, over-wet, wet waterings, prompts, still wet, dry-out error days and relative, answers to accurate, never accurate, use error):
     - Belgrade, provider ET0: stress 18.4 to 15.8, over-wet 0.1 to 0.2, wet waterings 0.5 to 0.7, prompts 66.6 to 67.8, dry-out rel. 15 to 17 %, answers to accurate 8.5 to 8.0, use error 29 to 30 %.
     - Belgrade, Hargreaves: stress 23.7 to 20.3, over-wet 0.1 to 0.3, wet waterings 0.7 to 1.0, prompts 66.7 to 67.8, dry-out rel. 19 to 16 %, answers to accurate 9.0 to 8.5, use error 37 to 38 %.
     - Seville, provider ET0: stress 23.6 to 20.9, over-wet 0.1 to 0.2, wet waterings 0.4 to 0.6, prompts 83.7 to 83.8, still wet 31 to 30 %, use error 28 to 27 %.
     - Seville, Hargreaves: stress 24.6 to 21.9, wet waterings 0.7 to 0.8, prompts 83.5 to 84.1, still wet 31 to 30 %, answers to accurate 13.5 to 12.5.
     - Edinburgh, provider ET0: stress 18.4 to 17.6, over-wet 0.1 to 0.2, prompts 45.9 to 46.1, dry-out error 2.0 to 1.0 d and 24 to 20 %, answers to accurate 14.0 to 14.5, use error 29 to 30 %.
     - Edinburgh, Hargreaves: stress 31.3 to 28.6, over-wet 0.2 to 0.3, wet waterings 0.7 to 0.8, prompts 43.9 to 44.2, dry-out rel. 24 to 23 %, answers to accurate 10.0 to 10.5, never accurate 10 to 7 %, use error 44 to 45 %.
     - Sydney, provider ET0: stress 12.6 to 11.5, over-wet 0.3 to 0.5, wet waterings 1.1 to 1.5, still wet 31 to 30 %, dry-out rel. 16 to 15 %, use error 25 to 26 %.
     - Sydney, Hargreaves: stress 16.5 to 14.7, over-wet 0.5 to 0.6, wet waterings 1.7 to 2.0, prompts 70.2 to 70.9, dry-out error 1.5 to 1.0 d.
     - Headline still-wet table: Seville outdoor 31 to 30 %, Sydney outdoor 31 to 30 %, the same cells as above.
   - `ask-timing.md`, outdoor (stress, checks, sd after 3 / 5 / 10, days to confident); the indoor table did not move:
     - Belgrade: k = 1.0 stress 18.4 to 15.8, checks 23.8 to 23.4; k = 0.5 stress 15.8 to 14.0, checks 23.3 to 21.8, sd after 3 0.30 to 0.29, after 5 0.25 to 0.24; k = 0.0 stress 16.3 to 15.4, checks 22.3 to 21.7, sd after 5 0.25 to 0.24, days to confident 108.5 to 106.0; expected information stress 50.5 to 41.9, checks 17.7 to 17.3, sd 0.29 / 0.24 / 0.20 to 0.27 / 0.23 / 0.19, days to confident 137.5 to 135.5.
     - Seville: k = 1.0 stress 23.6 to 20.9, checks 26.5 to 24.0; k = 0.5 stress 20.9 to 19.9, checks 25.6 to 23.7; k = 0.0 stress 20.3 to 17.3, checks 23.9 to 22.0; expected information stress 49.4 to 46.6, checks 18.0 to 17.1, sd after 5 0.23 to 0.22, after 10 0.20 to 0.19, days to confident 97.5 to 94.0.
     - Edinburgh: k = 1.0 stress 18.4 to 17.6, checks 20.0 to 19.3; k = 0.5 stress 16.4 to 15.2, checks 18.9 to 17.2, sd after 3 0.31 to 0.30, days to confident 111.5 to 110.5; k = 0.0 stress 15.2 to 14.4, checks 16.6 to 16.7, sd after 3 0.31 to 0.30; expected information stress 47.9 to 42.2, checks 12.7 to 12.6, sd 0.31 / 0.25 / 0.21 to 0.30 / 0.24 / 0.20, days to confident 171.5 to 165.5.
   - `archetype-test.md` (all outdoor containers; both runs of a species equal by construction except basil):
     - Stress, both runs: buxus-sempervirens, mentha and petroselinum-crispum 39.3 to 35.5; capsicum-annuum, impatiens-walleriana, petunia and solanum-lycopersicum 38.3 to 33.1; chamaecyparis-lawsoniana 14.3 to 12.9; citrus-limon 4.6 to 4.2; lavandula-angustifolia 6.0 to 5.3; pelargonium 5.4 to 4.8; salvia-rosmarinus 5.1 to 4.6.
     - Dry-out relative error, both runs: buxus, mentha, petroselinum 32 to 27 %; capsicum, impatiens, petunia, solanum 33 to 25 %; chamaecyparis 17 to 15 %; citrus 15 to 14 %; lavandula 14 to 13 %; salvia 17 to 14 %.
     - ocimum-basilicum: species run stress 38.3 to 33.1, archetype run 39.3 to 35.5, extra stress 0.9 to 2.4, dry-out 33 to 25 % and 32 to 27 %, pass to **fail: stress**. The verdict goes from 15 to 14 of 15, still above four in five. The only field that differs is winter rules; the spring rule cuts the stress of the run without winter rules more (per plant-year by season, measured with a scratch split of this report's runs: Belgrade -5.0 against -3.3 d, Edinburgh -3.5 against -0.8 d, Seville identical), so the cost the winter rules already showed widens. The verdict agrees with basil's care data, which already leaves winter rules unset, so nothing changes in the data.
7. **By season** (outdoor sim-report plants; meteorological seasons, flipped for Sydney; a scratch split of the same runs, not a committed report; stress days / prompts / still-wet share, per plant per year). Summer was not measured by the research.

   | Site, ET0 | Spring | Summer | Autumn | Winter |
   |---|---|---|---|---|
   | Belgrade, provider | 5.7 / 19.8 / 30 % to 4.6 / 19.7 / 30 % | 5.8 / 27.5 / 26 % to 5.0 / 27.9 / 26 % | 2.9 / 14.0 / 29 % to 2.8 / 14.6 / 31 % | 4.1 / 5.4 / 45 % to 3.5 / 5.6 / 48 % |
   | Belgrade, Hargreaves | 6.4 / 20.4 / 32 % to 5.6 / 20.5 / 31 % | 5.5 / 27.9 / 26 % to 4.3 / 28.6 / 26 % | 5.4 / 13.3 / 30 % to 4.6 / 13.8 / 30 % | 6.4 / 5.1 / 47 % to 5.7 / 5.0 / 45 % |
   | Seville, provider | 7.1 / 21.7 / 30 % to 6.4 / 21.8 / 30 % | 7.8 / 35.2 / 29 % to 6.5 / 34.9 / 28 % | 4.2 / 16.8 / 32 % to 3.9 / 16.8 / 30 % | 4.4 / 10.0 / 37 % to 4.0 / 10.3 / 40 % |
   | Seville, Hargreaves | 6.7 / 22.5 / 32 % to 5.8 / 22.3 / 30 % | 7.8 / 34.6 / 28 % to 6.5 / 35.5 / 28 % | 5.2 / 16.5 / 30 % to 4.6 / 16.4 / 30 % | 4.9 / 9.9 / 39 % to 4.9 / 9.9 / 40 % |
   | Edinburgh, provider | 4.7 / 14.2 / 38 % to 4.6 / 14.5 / 38 % | 6.5 / 18.2 / 30 % to 5.8 / 18.1 / 30 % | 3.6 / 7.9 / 36 % to 3.8 / 7.9 / 36 % | 3.6 / 5.6 / 56 % to 3.3 / 5.7 / 56 % |
   | Edinburgh, Hargreaves | 5.6 / 15.6 / 40 % to 5.5 / 15.4 / 39 % | 5.7 / 19.1 / 31 % to 4.9 / 19.3 / 31 % | 8.7 / 6.2 / 32 % to 7.7 / 6.6 / 33 % | 11.3 / 3.0 / 47 % to 10.5 / 2.9 / 46 % |
   | Sydney, provider | 3.9 / 21.0 / 30 % to 3.2 / 20.6 / 27 % | 4.5 / 23.4 / 30 % to 4.0 / 23.5 / 30 % | 2.3 / 14.5 / 32 % to 2.2 / 14.8 / 32 % | 1.9 / 12.1 / 34 % to 2.0 / 12.0 / 34 % |
   | Sydney, Hargreaves | 4.1 / 21.7 / 31 % to 3.5 / 21.6 / 30 % | 4.8 / 22.9 / 29 % to 4.1 / 23.5 / 30 % | 3.1 / 14.1 / 32 % to 2.9 / 14.1 / 32 % | 4.4 / 11.5 / 32 % to 4.1 / 11.7 / 35 % |

   Summer stress falls in every row (0.5-1.3 d) and summer still-wet does not rise except Sydney with Hargreaves (29 to 30 %, one rounded point). Within noise, two cells rise: Edinburgh provider autumn stress 3.6 to 3.8 and Sydney provider winter 1.9 to 2.0. Winter still-wet rises 3 points in Belgrade and Seville (provider) and Sydney (Hargreaves), on 5-12 winter prompts a year: the K learned in spring stays higher into winter.
8. **Tests.** `SpringLearningTest` (engine): an outdoor NONE plant on a Belgrade April day raises K on the first DRY answer and lowers it on the first TOO_WET; an ALWAYS plant lowers it on the first TOO_WET too, where main waits; the same plants in January and indoors in April keep main's rule. With the spring gate forced off the two April tests fail; with it forced on the January, indoor and no-history tests fail. The NONE TOO_WET assertion holds on main as well, by design (the rule delays nothing main applies at once); the ALWAYS assertion is the one that fails without the gate. Sydney: 15 October is spring, 15 April is not, and the reverse at Belgrade. Spring ends at the solstice (19 June spring, 24 June not), a 5 °C week is not spring, fewer than 4 days of weather is not spring, and at ±78° spring runs to the solstice. No app pixels change; no stored data changes.

## D144. Soil answers name what the finger feels

Owner decision (option a after [spring-learning.md](research/spring-learning.md) Q3): people answered wetter than the soil was ("OK" at a bone-dry pot), and in the simulator wet-biased answers triple the stress days. Instead of a calibration step, each answer now names a felt condition: what the finger or stick meets, and the pot's weight to tell a dry band from an empty pot. The recorded Moisture bands, their order (wettest first), the answer sets and the engine are unchanged; only the words change.

1. **D82's band table still holds.** Each label describes the condition D82 puts in that band, so a pot at a strategy's watering point still records the same band as before (a dry top 2-3 cm is OK for a dry-top-part plant; a dry surface is OK for an evenly moist one). Labels per strategy, in the order TOO_WET, OK, DRY, BONE_DRY; DRY_OR_BONE_DRY is the quick "dry":
   - Dry out fully (finger as deep as it goes, or a wooden stick such as a chopstick, then lift the pot): Wet near the top, Damp most of the way, Damp deep or pot heavy, Dry deep down, pot light; quick: Dry deep down (Dry most or all the way since D147). Many owners have no stick, so the stick is optional and the answers describe the soil and the pot, not the tool. DRY covers soil that is dry deep down while the pot still has weight; BONE_DRY needs both dry soil deep down and a light pot.
   - Dry top part and the generic finger test (finger 2-3 cm): Top still damp, Top 3 cm dry, damp below, Dry past 3 cm, pot not light, Dry through, pot light; quick: Dry past 3 cm.
   - Evenly moist and wet feet (touch the surface, the same hint, so the same words; since D147 the hint adds a finger 2-3 cm in): Wet, sticks to finger, Not sticky, damp below, Dry deeper, pot not light, Dry through, pot light; quick: Dry under the surface. OK covers both a damp surface that does not stick and a surface just dry over damp soil, which is where both strategies' watering points sit.
   - Epiphyte soak (finger into the mix): Mix leaves finger wet, Mix still damp, Mix nearly dry, Dry through, pot light; quick: Mix dry.
2. **Answers stand alone.** A notification shows no hint, so each answer names where it is felt (the top, deep down, the mix, the pot) and none repeats the hint's words or names a tool.
3. **Every band has its own words.** The quick "dry" used to share words with Dry in three strategies; now all five bands differ per strategy, so the history never shows two bands as one. `LabelTableTest` asserts this.
4. **Notification actions.** The three answers a notification offers differ in their first 10 characters for every strategy (`LabelTableTest`), so they stay distinguishable if the action row cuts them short. No notification-specific labels: the card, the notification and the history keep one set of words.
5. **Keys.** The old answer keys were renamed to the new words; the generic `answer_wet` and `answer_dry` are removed as unused. There are no translations, so none went stale. "3\u00A0cm" keeps the number and unit on one line at 2.0x font.

## D145. Boris's explaining face: level eyes, one brow raised

Owner, from the live app: the explaining pose looked drowsy. The right eye sat about 10 units below the left and both brows were flat on the eyes. The owner chose variant B3: level eyes (centres 322 and 320) glancing towards the motion lines, a low left brow and a raised, arched right brow. Only the four face paths in `boris_explaining.xml` changed, inside the existing `blink` group, so the sway and blink still work. The blink pivot `eyeY` for the pose moved from 324 to 321, the new eye line, so the lids close about the eyes. `BorisMotionTest` checks the eyes and the raised brow by pixel on the still pose. Goldens that show the pose were re-recorded: the Today screen, home asks, the why-bring-in sheet header.

## D146. HistoryScrollTest pins the time zone

Main CI failed `HistoryScrollTest.longWeighingGoldens` (the exact compare in `captureTopAndBottom`) on both flavours while it passed on the owner's machine. The weighing rows show each entry's time through `Texts.dateTime`, which formats in the device's default zone. The goldens had been recorded on a CET machine, so the rows read one hour later than on the UTC runner and every pixel row of the list differed. The other screenshot tests (`WeighingEditScreenshotTest`, `TodayScreenshotTest`, `HomeScreenshotTest`) already pin UTC; this one did not. `HistoryScrollTest` now sets the default zone to UTC in `setUp` and restores it in `@After`, and the two `history_weighings_*` goldens were re-recorded under UTC. The comparison stays exact (`changeThreshold = 0f`, `maxDistance = 0f`). Checked with `TZ=UTC` and `TZ=Pacific/Kiritimati`.

## D147. Due plants go quiet while away

Owner decision: while a trip pauses today (`AwayPeriod.pauses(today)`), Today shows no soil-check or water card for a due plant, as nobody is home to answer it, and notifications are already paused (D95). In their place `WaitingLine`: one sentence on the ground colour, no card, muted secondary text, under the asks and above the tiles: "Snake Plant is due. It waits until you're back.", or for several "Fern, Pachira and Aloe are due. They wait until you're back." (names joined as in the weather alerts, by `event_names_last`). No answer buttons. A line per plant with its own touch target was tried first; four due plants made a tall, loose block, so the line is one sentence. The due plants keep their tiles, so each still opens from Today, also when a weather alert makes Boris big and his week sheet is out of reach; their tile line says "Waits until you're back." in place of "Fine." and ahead of a feed or repot reminder. Boris's header does not count them as today's: his week dates them on the return day, so the line reads "Next due Monday." and the week sheet lists them under Monday. A trip longer than the week still lists them on its return day, so the header never says "Nothing to water this week." while a plant waits. On the leave day "Before you go" already asks for some plants; those are not waiting: the line leaves them out (and does not show when it would name none), their tiles say "Check before you go." (also ahead of a reminder), as no due plant's tile may say "Fine." while a trip pauses today, and the header counts them as today's. Weather alerts, bring-in and take-out prompts and "Before you go" are unchanged (D100), and with no alert Boris stays small, as DESIGN.md has it for away mode. A trip saved for tomorrow (after 16:00, D137) does not pause today, so today's cards stay; on the return day, or at once after "I'm back", the cards come back and the welcome-back card still lists the plants that waited (D103, D104). `AwayTest` covers all three and the leave day, where the fern's tile says "Check before you go." and no tile says "Fine."; `HomeScreenTest` covers the header's exact line in both voices and for a trip past the week, the week items on the return day, the tile line over a feed reminder, a due plant opened from its tile under an alert, and the line leaving out what "Before you go" lists. `AwayScreenshotTest` has the goldens (`away_due_*` light and dark at 1.0x and 2.0x, a trip that left yesterday, so "Before you go" is gone; `away_tomorrow_light_1.0x`; `away_banner_light_1.0x` is the leave day, with both listed tiles saying "Check before you go.").

Two soil-check copy fixes from the D144 review, no recorded band changes (D82, D144):
- The evenly moist and wet feet hint was "Touch the soil surface.", but its OK and quick-dry answers ("Not sticky, damp below", "Dry under the surface") need a feel below the surface. It now reads "Touch the surface, then push a finger 2–3 cm in."
- Under the winter rules a dry-out-fully plant is offered the quick three, and the quick dry "Dry deep down" left soil damp only deep down (D82's DRY band, which DRY_OR_BONE_DRY covers) with no answer. It now reads "Dry most or all the way" (key `answer_dry_most_or_all`), distinct from the others in its first 10 characters. `LabelTableTest` checks that no quick dry only names the Bone dry condition and that the surface hint asks for the finger 2-3 cm in.

## D148. Boris's state poses drawn as flat vectors

The owner asked for all the poses on the approved expression sheet (D114 item 7, D119). The app had three (`boris_front`, `boris_question`, `boris_explaining`); ten new drawables complete the sheet's twelve states: `boris_fine`, `boris_thirsty`, `boris_too_wet`, `boris_just_watered`, `boris_cold`, `boris_hot`, `boris_windy`, `boris_asleep`, `boris_brought_in`, `boris_all_done`. No screen uses them yet; a later slice wires them in.

1. **Ten, not nine.** The brief says "the other nine" but names ten states, fine among them. The sheet's fine has open round eyes where `boris_front` has heavy lids, so fine is its own drawable and `boris_front` stays as it is, the default pose outside the sheet. The sheet's twelve are the ten plus question and explaining.
2. **One body, thirsty tipped (C3a).** Every new pose reuses `boris_front`'s traced body, pot and colours (#3C7F45, #295F34, #1A1E1C), so the family reads as one plant and each pose shares the front pose's pot pivots (potTop 541, potCx 366). The first thirsty (a band hanging down the right flank, closed eyes) looked bad to the owner, who on 20 Dec picked variant C, then C3, then C3a. Thirsty now keeps the traced body with its top tipped over about 45 degrees, with an empty water drop (outline #5FA8D8 around a water-coloured fill) beside the pot, a sweat drop outside the blink group, a dry-soil strip (#C8A878, new to the app) in the pot with three cracks, and half-open eyes under two lids, so thirsty blinks. Only its pivot changes (eyeY 316 to 318). Windy leans every body outline away from the wind lines, 17 degrees from the pot rim up: a point h units above the rim moves h·tan 17° to the left, so the traced edge keeps its shape and nothing tears.
3. **Faces.** Open dot eyes on fine, too wet (sad brows, outer ends low), just watered and brought in (eyes glancing across), and windy's left eye, with the right eye squeezed shut against the wind so it differs from cold; those five, and thirsty with its half-open eyes (item 2), have a `blink` group. Closed or squeezed eyes have none: cold (> <), hot (flat lines), asleep (cups), all done (arches, so it reads happy and differs from asleep). Closed-eye strokes are 12 units, wider than the 7-unit lids of the traced poses, so they still show at 44 dp. Each face sits in `sway_eyes`, so it sways with the body.
4. **Props stay still.** Scarf, snowflakes, sun, drops (too wet's drip beside the pot is 18 units round, so it shows at 44 dp), puddle, wind lines, z z, check mark and the window with its curtain and sill sit outside the sway groups. The one exception is hot's sweat drop, which sits beside the right eye inside `sway_eyes`, as it belongs to the face and would slide off it otherwise.
5. **Checks.** `BorisPosesTest` lists the twelve: each has pivots in `borisPivots`, draws at least an eighth of its box, and draws at rest exactly as its still; each has `sway_body_0` and `sway_eyes`, and a `blink` group exactly when its eyes are open. `BorisPosesScreenshotTest` records the sheet at 160 dp and 44 dp on the light and the dark ground (`boris_poses_{160,44}dp_{light,dark}.png`). Plain SVG exports for review are in `docs/design/boris/`.
6. **Dark ground.** On the dark ground the bodies and coloured props read, but the dark pot, and the ink marks (z z, the question mark, explaining's lines) nearly vanish, and the pale pot shadow shows as a light sliver. This holds for the three existing poses as well; today the poses sit on light or marigold cards, so nothing changes in the app. A screen that puts a pose straight on the dark ground needs a light disc or card behind it.

## D149. Boris's pose follows the day on Today

The owner asked for the animations done and the app polished. The ten state poses (D148) were drawn but unused; Today's header always drew `boris_front` when compact, and `boris_explaining` or `boris_question` when big. Now both headers draw the day's pose, in Boris's voice only; the plain voice keeps the app mark and runs none of this.

1. **The rules** (coordinator decision), first match wins, in `borisPose` in `BorisPose.kt`: a cold alert shown → cold; a "Brought in" stored today → brought in; heat → hot; wind → windy; heavy rain or waterlogging → too wet; a trip pausing today → asleep; any plant to water or check today → thirsty; nothing left and a watering stored today → just watered; nothing left and a soil answer stored today → all done; otherwise fine. The alerts are the ones the screen shows, so one marked Done or dismissed no longer sets the pose. `BorisPoseTest` covers each rule and the order.
2. **No winter-rest rule.** The brief's rule 7 (all plants dormant → asleep) applies only if the app knows dormancy; neither the engine nor the care data has it, so the rule is left out.
3. **What was answered today** is read on home from each plant's stored events dated today (WATERED, CHECK_IN, BROUGHT_IN), only in Boris's voice.
4. **Explaining and question leave home.** The big header showed explaining for water and alerts and question for soil checks; the day's pose replaces both (an alert's pose, or thirsty). They stay on the Why sheets, and `boris_front` stays the pose outside Today.
5. **Motion**, only while `LocalBorisMotion` is on and the system animation scale is above zero, every duration times that scale: a new pose fades in over 250 ms and keeps swaying and blinking; Watered makes Boris hop 6 dp up and back over 300 ms, and so does the last soil answer of the day: home waits for what is due after the answer and hops only if nothing is, so an answer that turns a Check into a Water ask does not hop (hop trigger corrected after #227). A pose that changes during a hop waits for it to land, so the last answer reads as the hop, then the new pose. The hop and that wait are held by home, not the header, so they carry over when the answer turns the big header compact. With motion off the pose is drawn at once and nothing moves. `BorisWireTest` taps Watered on a paused clock and sees the mark rise with motion on and stay put with it off.
6. **After the last watering the pose is just watered, not all done.** The brief's motion line says all done after the last answer, but its rules put just watered first whenever a watering was stored today; the rules decide, so all done follows a last soil answer.
7. **Dark theme.** On the dark ground the dark pot and ink marks vanish (D148.6), so in the dark theme the pose sits on a moss-tint card (`Tints.moss`, the chip tint, with the card radius) the size of the mark. A disc was tried first and cut off the z z and other props near the drawable's corners.
8. **Fallback.** A pose without pivots in `borisPivots` draws `boris_front`, never crashes.
9. **Goldens.** `BorisDayScreenshotTest` records Today's top in each of the ten poses, light and dark at 1.0x (`boris_day_<pose>_<theme>.png`): the states that ask something draw the big header (cold, hot, windy, too wet, thirsty), the others the compact one (asleep, brought in, just watered, all done, fine), as the app does. The Boris-voice home and Today goldens change where the pose changes: `home_{frost,idle,one_ask,one_ask_dark,one_ask_font130,several_asks}_boris.png` and `today_full_boris_{light,dark}_{1.0,1.3,2.0}x.png`. The plain-voice goldens do not change.

## D150. Cold-glass line for tender plants in a cool spot

D114 deferred a cold-glass warning (leaves touching a cold window). The plant screen now shows one care line under the status, after the feed and repot reminders: "Keep its leaves off the cold glass, and keep it back from the window." It is not on Today, in a notification or in a card of its own.

1. **The rule** (`Planner.coldGlass`, `PlantStatus.coldGlass`). The spot the plant is in today is indoors and picked as "Cool spot" (D114), the plant's care minimum (`min_temp_c` of its species for its context, else its archetype) is at or above `TENDER_MIN_TEMP_C` = 10 °C, and the FAO-56 solar declination has the opposite sign to the spot's latitude (`Solar.longNights`), which holds from the autumn to the spring equinox there; the check uses only that sign. An outdoor plant brought into a Cool spot gets the line while it is inside. Warm, Cold room, Very cold and By a heater spots, outdoor places and an unknown minimum get none. Changing a spot from Cool to Warm removes the line on the next status, as every status is recomputed from the stored place.
2. **The season follows the sun, not the month** (as D141): in Sydney the line shows from the March to the September equinox, so in June to August and not in December; on the equator never. `ColdGlassTest` covers Belgrade and Sydney in December and June, every other warmth, null and below-10 minima, and an outdoor plant brought in and taken out.
3. **The 10 °C threshold.** Iowa State University Extension, "What is the proper temperature for houseplants during the winter months?" (https://yardandgarden.extension.iastate.edu/faq/what-proper-temperature-houseplants-during-winter-months): "Temperatures below 50°F or rapid temperature fluctuations may harm some plants." NC State Extension, Extension Gardener Handbook chapter 18 (https://content.ces.ncsu.edu/extension-gardener-handbook/18-plants-grown-in-containers): "In winter, many tropical plants can incur damage at temperatures below 50°F." 50 °F is 10 °C, the care data's tender threshold. It is a PRIOR in Coefficients.kt.
4. **The care sentence's sources.** "Keep its leaves off the cold glass" rests on Iowa State; "keep it back from the window" on the two Illinois pages (away from cold windows, cold glass damages foliage). The sentence says nothing about nights, as no source does. Iowa State University Extension, same page: "Also make sure houseplant foliage doesn't touch cold windows." University of Illinois Extension, "How to overwinter house plants" (https://extension.illinois.edu/blogs/garden-scoop/2019-11-23-how-overwinter-house-plants): "Take care to be sure houseplants are away from drafts, cold windows, or heat vents." University of Illinois Extension, houseplant care (https://extension.illinois.edu/houseplants/care): "Take special care near cold window panes too. Cold glass can damage foliage."
5. **Voice.** The Boris twin `cold_glass_boris` keeps the plain sentence whole and first and adds "Glass is no blanket.", no care fact of its own (D52).
6. **Warmth temperatures.** The PR #161 minor (Warmth temperatures as PRIOR constants in Coefficients.kt, read by `Warmth`) was already on main (`ROOM_TEMP_*_C`, D114, D135); nothing moved.
7. **Golden.** `PlantScreenshotTest.coldGlass` records a pothos (indoor-tropical-foliage, minimum 10 °C) on a cool sill at 44.8 N in November, light and dark at 1.0x, 1.3x and 2.0x (`plant_cold_glass_*.png`). Existing plant goldens use Warm spots and do not change.

## D151. Pin overgrown-data 869d7ba: ten more reviewed species

The pin moves from a671f8b to 869d7ba (fast-forward, data PRs up to #36). The care asset now ships ten more species: peace lily (spathiphyllum), aloe (aloe-vera), kalanchoe (kalanchoe-blossfeldiana), dieffenbachia, ZZ plant (zamioculcas-zamiifolia), poinsettia (euphorbia-pulcherrima), cyclamen (cyclamen-persicum), olive (olea-europaea), plus oleander (nerium-oleander) and hydrangea, which the range also reviewed.

1. **Toxicity** shows only what the data marks reviewed: peace lily and oleander read toxic to humans (owner-reviewed), every other new species and category reads unknown. `SpeciesPin4Test` asserts peace lily toxic and aloe unknown, and that searches for each new common name find its species.
2. **Cold fields.** Cyclamen maps to indoor-moisture-loving and poinsettia to indoor-tropical-foliage (15.6 C minimum of its own), olive and oleander to outdoor-tender-evergreen (frost-free, 10 C); none maps a frost-tender plant to a hardy archetype. Hydrangea is outdoor-hardy-flowering-shrub, a hardy plant.
3. **Tests.** `CareDataPinTest` lists the twenty-five reviewed species. `NameTablePinTest` counts 287 name rows (cyclamen added) and expects peace lily to find the species, not the name row; `WizardNameTest` expects human toxicity toxic for peace lily and oleander as well as monstera. No fixture-plant input or golden changed; `docs/reports/archetype-test.md` is regenerated.

## D152. Pin overgrown-data dfbaa4d: hardy perennial archetype and Serbian names

The pin moves from 869d7ba to dfbaa4d (fast-forward, data PRs #37 and #38).

1. **What it adds.** A thirteenth reviewed archetype, `outdoor-hardy-herbaceous-perennial` (data D26): frost class light_frost, deciduous dormancy, no `min_temp_c` and no `root_kill_temp_c`. No name row or species points to it yet (WFO returned 403 during data review). Serbian `sr` names for seven rows, among them Bamija (okra), Vres (heather), рододендрон (rhododendron) and Mačija trava (catnip).
2. **Perennial look and glyph.** D118 wants every shipped archetype reachable from the look picker with a glyph of its own, so the outdoor group gains `Look.Perennial` (label "Hosta or daylily", after Flowering shrub; outdoor looks are named by example, like "Geranium or fuchsia", and a geranium is itself a perennial) with `GlyphKind.Perennial` and `glyph_perennial.xml`: five long leaves fanning from one crown on a soil line, a hosta or daylily clump, on the 48-unit grid with the same 3-unit round stroke as the other glyphs. It reads apart from the shrub's mound on stems and the leafy tropical's single stem at 24 dp.
3. **Null temperatures.** `HardyPerennialPinTest` loads the archetype, checks both temperature limits are null, runs the engine through 120 days of a freezing winter and checks the frost and root-freeze alerts: a -15 C forecast raises ROOT_FREEZE_STRONG, a 3 C one raises no frost or cold alert.
4. **Tests and goldens.** `CareDataPinTest` pins dfbaa4d; `GlyphTest` maps the new archetype to its glyph; `LookTest` expects `Look.Perennial` after Flowering shrub in the outdoor group (expected data only, coordinator decision). Re-recorded goldens: `glyph_light.png` and `glyph_dark.png` (the strip gains the thirteenth glyph) and the six `wizard_step1_outdoor_looks_other_*` (the outdoor grid gains the Hosta or daylily tile). No fixture-plant input changed; `docs/reports/archetype-test.md` is regenerated.

## D153. "Not supported yet" line in the add-plant name search

D114 item 5. Three plants do not follow the soil-in-a-pot model the engine predicts: air plants (Tillandsia, no soil), lucky bamboo (Dracaena sanderiana or braunii, stands in water) and the Venus flytrap (Dionaea muscipula, a constantly wet bog pot).

1. **App-side.** The data repo's name-row schema requires an archetype, so these cannot be rows there. `Unsupported` in `NameMatch.kt` lists each plant's English and scientific names, plus the one telling word ("bamboo", "flytrap", "dionaea"). Serbian: only the flytrap has a Wikidata `sr` label (Q155825, "Венерина мухоловка"), so only it is added; Tillandsia (Q157270), Dracaena sanderiana (Q27686509) and Dracaena braunii (Q31318) have none.
2. **Matching.** `unsupportedFor` uses the search's own `fold` and `queryForms`, so case, script, diacritics and plurals are ignored ("air plants", "Venus flytraps"); a name matches whole, as a prefix of a one-word name or of a typed phrase from four letters ("tillan", "venus fl"), or within the search's allowed letter slips ("venus fly trap", "tilandsia"). A bare "dracaena" or "plant" says nothing. Empty and one-letter queries are unchanged.
3. **Beside real hits.** The line shows under the name field in addition to any supported hits ("bamboo" shows both) and replaces only the "No match" line. Nothing blocks the wizard; "Other / not sure" and every look stay.
4. **Copy.** "Air plants grow without soil, so Overgrown can't predict their watering yet." / "Lucky bamboo stands in water, so Overgrown can't predict its watering yet. If yours grows in soil, pick Leafy tropical instead." / "Venus flytraps sit in a constantly wet bog pot, so Overgrown can't predict their watering yet." The lucky bamboo line names the look by its real label.
5. **Tests.** `NameMatchTest` (names, no firing on generic or short queries, overlap with a supported row), `WizardNameTest` (line shown, no "No match", looks still there), and new goldens `wizard_step1_not_supported_*` (light/dark, 1.0x/1.3x/2.0x).

## D154. Hop and unsupported-name minors

Closes the minors left by the reviews of #228 and #236.

1. **Hop (D149).** `lastAsked` in `HomeContent` is keyed by today's date, so an answer from yesterday cannot hop today. The hop check no longer clears it when the due list changes to another non-empty list, so an answer whose status updates in two steps still hops once, after the step that leaves nothing due. An answer that leaves something due still does not hop. `BorisWireTest` covers both.
2. **Unsupported names (D153).** Any name whose first word is the genus Tillandsia or Dionaea matches ("Tillandsia ionantha", "Dionaea muscipula 'B52'"). Dracaena has no genus entry, as most Dracaena are supported. `NameMatchTest` covers it.
3. **PlantPictureTest.** The delete test advances the snackbar clock only once the Undo is showing and waits on the stored picture, not on a fixed time.

## D155. Plant screen polish: care line, cold lines, answer buttons

From the V1 polish audit of the plant screen against PRECEPTS and DESIGN.

1. **Care line (P3, DESIGN 7).** "No care data: general defaults…" was on DESIGN 7's "Never" list and `profile "…"` was jargon. It now reads "Care rules for: Monstera" for a species or a profile, with no quotes, and "Using general care rules. Pick a plant type for better advice." for neither. `PlantPolishTest` covers all three and fails if any string says "No care data" or `profile "`.
2. **Cold lines (P6, D124).** The status card showed one line per cold night, each repeating the whole sentence with a date the day strip did not use. Each cold kind is now one line under its D124 name, with its nights in the strip's weekday words and runs: "Frost Fri and Mon. Move the pot against a wall or insulate it." One night has no "and"; two read "A and B"; three or more take the strip's comma list ("Fri-Sat, Mon, Wed"). Kinds that share a name (frost for a tender plant and the milder root freeze) keep a line each, as their advice differs. Heat, rain, wind and waterlogging alerts are unchanged.
3. **Answer buttons (DESIGN 4, I2).** The plant screen's four soil answers were a two-column grid with ragged heights and left-aligned wrapped labels. They now use Today's soil-card layout, `AnswerRows` (made internal in TodayCards.kt): side by side only when every label fits on one line, otherwise stacked at full width, all one height, lines centred. Watered and Snooze stay in their own row below, both as tall as the taller with centred labels. `PlantPolishTest` checks both.

## D156. Add-plant wizard polish: spots, whole degrees, labels

From the V1 polish audit of the wizard goldens against P3, I1, I2 and DESIGN 7.

1. **Spot, not place, indoors (D114).** The place step says "Which spot?", "New spot", "Name of the spot" and "Pick a spot." for indoors, as the bring-in flow does; outdoors keeps "place".
2. **Whole degrees in "What it needs".** The minimum and the coming nights' low show in whole degrees with a true minus ("−4 °C" for −3.8), because the care data and forecasts are not precise to tenths (P3). Outdoors the minimum line is left out when the frost line already states the same limit (tender 10 °C, frost-free 0 °C, light frost −5 °C, hardy −15 °C); otherwise, and always indoors, it stays. Stored values and the cold comparison are unchanged.
3. **Disabled Search and the check mark.** The city Search button's text is muted while it is disabled, so it does not read as enabled (I1). A label-only tile reserves the check mark's inset, size and one grid step, so the mark does not touch the label at 2.0x.
4. **No match.** "No match. The name is kept." The look question below it gives the instruction, so it is said once.
5. **Labels.** "Which place/spot?", "Shape" and "When did you get it?" use the semibold label style every other question uses. The plant width field reads "Plant width, cm", which fits on one line at 2.0x.

## D157. Today polish: alert header summary, unbreakable units, week-sheet events

From the V1 polish audit of the Today and home goldens (P4, I2, DESIGN 7).

1. **Alert header.** When an alert leads the asks, the line beside Boris no longer repeats the alert card's advice word for word. It sums the alerts up: what the first alert's weather does, then how many plants all alerts name, "Severe frost Wed. 1 plant to protect." (D169 rewords it.) The Boris twin adds one dry line ("Just the one." / "I counted."), as the week summary does. "Most severe" is read as the first alert: alerts are ordered by day, as the asks are, and the card right under the line is that one; kinds have no severity order between them. No alert: the header is unchanged.
2. **Stacked at large font.** From font scale 1.3 the Boris mark sits above the header line instead of beside it, in the big block and the compact header alike, so the line is not squeezed to a word or two per row. The plain voice's 44 dp mark leaves room and stays beside the line.
3. **No-break spaces.** "Water about 700 ml", "2–3 cm" in the finger hint, and both sides of "·" in the level line use no-break spaces. The level line's percent is "20%", the same form as the plant screen's "80%"; the locale helpers from #193 have no percent formatter, so the plant screen's form is the app's one form.
4. **Week sheet.** A weather event is one line with its plants and its days with an en dash, "Frost Wed–Thu: Boris", instead of the event and a separate "For Boris." line.
5. **Why text.** The uncertain-soil detail names Overgrown instead of "it", which also stood for the plant.
6. **Not here.** "Nothing to water." for the plant screen's `action_none` and the lower-case action after "Next:" are plant-screen strings and wait for a slice after the plant polish.

## D158. Place editor matches the wizard

From the V1 polish audit of `place_editor_indoor_light_2.0x_full` against DESIGN 6 and P1.

1. **One location block.** The wizard's city search, "Use my location" and the coordinates under Advanced are `LocationFields`, used by the wizard's new place and by the place editor. Both hold their answers through `PlaceLocation`. Like the wizard, the editor offers "Use my location" outdoors only, and a denied permission says so and leaves the fields as they were.
2. **An existing place.** No city is stored with a place, so the editor names the nearest city from the offline list ("Near Belgrade, Serbia") and keeps Advanced closed. The coordinates are kept exactly as stored until a search, a fix or Advanced changes them.
3. **Order and Save.** Indoors comes before Outdoors, as in the wizard. Save is the wizard's bottom button: full width, ink. A new place still starts on Outdoors.
4. **Delete in the places list.** Each row's Delete is a text action in the error colour (brick, a lighter brick in dark), not a filled brick button, since deleting asks nothing of the person (P1) and the Undo snackbar already covers a slip (I10). It is set in `ListRow` in Common.kt, which only the places list uses. The photo viewer's Delete is unchanged.

## D159. Polish: small wording fixes

From the V1 polish audit; text only, nothing stored changes.

1. **Next prompt.** "Next: water on Fri", not "Next: Water on Fri". The plant screen takes the action from `Texts.nextAction`, which reads its own lower-case strings (`next_water`, `next_check_soil`) so it works in any locale without lower-casing a translation; `Texts.action` keeps its capitals for the Today card, notifications and the rest. The dose is left out after "Next:" since it is a day away. An action that is not a prompt (nothing, a hold) gives no next line text, so "Next: nothing to water on Fri" cannot appear; the "No prompt expected" line shows instead.
2. **Nothing to water.** The plant screen reads "Nothing to water." whenever nothing is due, not only beside a frost warning, because the screen is about watering. `action_none` ("Nothing to do") stays for the other `Action.None` caller, the notification text, which has no watering context to lean on; Today shows no card for it.
3. **Hint rule.** Every hint ends with a full stop, phrase or sentence, as the wizard's other hints do ("Nothing above the pot."). The five warmth and three shape hints gained one; a test holds it.
4. **Spot.** The indoor location note says "this spot", as the wizard and the place editor do (D156, D158).
5. **Unused string.** `city_error` is removed; #240 left it unused.
6. **Translations.** `app/src/main/res` has only `values/`; there are no other locales to keep in step. No changed string has a `_boris` twin.

## D160. Polish: one button shape, one text action

From the V1 polish audit. Shape, alignment and colour only; no text, behaviour or stored value changes.

1. **One radius.** Every filled `Button` and `OutlinedButton` in the app passes `RoundedCornerShape(Radius.button)` (12 dp); Material's default pill is gone. `ButtonsTest` scans `ui/` and fails on a call without it. The wizard's and the place editor's disabled Search (D156, D158) only gains the shape and keeps its disabled look.
2. **One text action.** Every in-page text button is `TextAction` (`ui/Common.kt`): the label in `Type.label`, underlined like the weather credit so it reads as an action and stays quiet (P1), with a 48 dp touch target. `Flush.Start` drops the button's start inset so the label starts on the text column, `Flush.End` drops the end inset so it ends on it, `Flush.None` keeps both, for an action that follows another. A wrapped label at 2.0x stays on the column. Top-bar Back and the last top-bar action pad past the bar's 4 dp slot inset so they sit on the 20 dp page column; list rows use the card padding on both sides, so Edit and Delete end on the card's column. Tests assert both edges.
3. **Not converted.** Dialog confirm and dismiss rows stay Material dialog `TextButton`s, the platform convention for dialogs. "Advanced" is a toggle row whose +/− already says it opens; it only loses its start inset. Add photo, a secondary button before, becomes a text action because it sits alone under the Photos heading.
4. **Why? spacing.** When "Why?" is the last line of a Today card (the soil card), the card's bottom padding is 12 dp less, taking up the touch target's slack under the label, so the space below matches the other cards.
5. **Dark Delete.** Dark `errorText` is now a lighter brick, `#E46C48` (same hue; brick itself fails on dark, D32), not the pale `#F3D9CF` tint, so Delete and every dark error line read as the brick warning colour. It is about 5:1 on the dark surface and 6:1 on the dark ground; `ContrastTest` holds the hue, saturation and both contrasts. This supersedes D32's dark error value.
6. **ListPage menu.** `ListPage`'s `menu` is nullable so a page without one puts its add action flush on the column.
7. **Known imperfection.** At large font, when a list row moves Edit and Delete under the title, Edit keeps its 12 dp start inset.

## D161. Polish: minors left from earlier reviews

Layout and string joining only; no stored value changes.

1. **Bring-in "Why?".** Already `TextAction` with `Flush.Start` (D160); a `ButtonsTest` case now asserts its start edge equals the card title's at 2.0x, so the alignment cannot regress.
2. **Week sheet text alerts.** An alert line is the same 48 dp row as a plant line (`heightIn(min = minTouchTarget)`, centred), so both have the same air under the day heading at 2.0x.
3. **Wizard "Not sure?" label.** The label-to-chips gap is 12 dp (`Spacing.grid * 3`); 8 dp still read as tight when the label wraps to two lines at 2.0x.
4. **Place names.** `PlacesScreen` and `LocaleFormatTest.listsJoinThroughListPair` already go through `Texts.joined` (#193/#195); no on-screen `joinToString(", ")` is left, so nothing changed there.
5. **Weighing times.** `Texts.dateTime` joins the clock time with no-break spaces, so "8:00 AM" is one word and its colon never starts a line; 24-hour times have no space and cannot wrap. `LocaleFormatTest` asserts no breaking space in the time for both clocks.

## D162. Name search edges: shared names past the cap, unknown names indoors

From the D114 polish list ("shared-name hits past the 8 limit", "Other-name indoor preset").

1. **Shared names past the cap: the group shows whole.** The search still shows at most 8 hits, but every hit that shares a matched name with a shown hit is shown too, and so on from those, so no shared-name group is ever cut and the list needs no "N more" line. A "more" line would hide the very plants the shared-name line asks the person to tell apart, and narrowing the typed name cannot split plants that share it. Before, the cap only added groups as `sharedNames` formed them over all hits; a hit could share a name with a shown hit and still be cut when its own group was another, longer name. A query with 8 or fewer hits, or one with no shared names, is unchanged: the list stays short unless plants really share a name. `NameMatchTest` covers a group straddling the cap and the chained case. Over the shipped care data, a sweep of 4,008 queries (every name, word and two-to-four-letter word start) never shows more than 9 hits; only "tr" passes 8, where the two money trees show together.
2. **Unknown name indoors: already a sensible indoor default, no code change.** A name that matches nothing, saved with no look, stores no species and no archetype. `Planner.profile` then gives the GENERIC profile: `dry_top_part` watering, the same strategy as the indoor leafy look's `indoor-tropical-foliage` archetype, with no winter rules, no root-freeze alerts and no frost class or minimum temperature (cold limits it cannot know are left unknown, P3). The wizard and the plant screen say "Using general care rules. Pick a plant type for better advice." No outdoor archetype is ever assigned. Giving such a plant the leafy archetype instead would claim care rules for a plant nobody identified and drop that line. `WizardNameTest.anUnknownNameAddedIndoorsWithNoLookGetsTheGeneralIndoorRulesAndNoArchetype` pins it. Outdoors the same plant gets the same GENERIC profile on an outdoor place, with the same general rules line; that case is unchanged.

## D163. Test JVM: filtered PlantPictureTest abort, MigrationTest speed

1. **Abort cause.** Running `PlantPictureTest` (or one test, or one alongside another class) in a fresh JVM aborted it with `JniConstants: Class not found: java/nio/FloatBuffer` (sometimes `ShortBuffer`), exit 134. The plant picture decodes its file with `BitmapFactory.decodeFile` on `Dispatchers.IO`; when that is the JVM's first such decode, Robolectric's native graphics resolves its `java.nio` classes on that pool thread, cannot, and aborts. The full build never hit it because an earlier class already made a decode on a test thread. It is the order, not the test: it reproduced on every `--rerun` before the change and on origin/main.
2. **Fix.** `PlantPictureTest.setUp` decodes one real photo file on the test thread first, which initialises the native side where it works. Three `--rerun` runs of `--tests '*PlantPictureTest*'` pass. A test-JVM argument was not needed, so no build file changed. Any new test that is the first to decode a file on a background thread needs the same one-line warm-up.
3. **MigrationTest is not slow.** Its eight cases take 0.03-0.2 s each (a temp SQLite file and one Room open apiece, no migration chain repeated); `:data:jvmTest --tests '*MigrationTest*' --rerun-tasks` finishes in 16 s. The only slow part is the first test loading the bundled SQLite library and Room, which a loaded machine (compiles running beside it, as with `--rerun-tasks`) stretches; that is what the 5-minute `FIRST_LOAD` timeout covers. Nothing to fix; left as it is.

## D164. Back home: hold the return, then one screen for what waited

Replaces the D102 Welcome back card. The old card listed the plants and weather on Today while the same plants also showed as due cards and tiles, so one plant could be on the screen twice, and nothing said when the trip was really over.

1. **The return day holds what waited.** On the return day (and the day after, when it was not confirmed), Today keeps the D147 hold for the plants the replay says came due while away: no check or water card, and each tile says it waits. Only those plants are held; a plant first due on the return day itself is a normal card. One card replaces Boris's header at the top: "Back from N nights away", "N plants need you." (or a weather line when only the weather reached plants), "I'm back" and a quiet "Not yet". The Waiting line is not shown then, since the card gives the count. Nothing waited and no weather: no card, and the trip simply ends.
2. **"I'm back" opens Back home.** A separate full-screen page in Today's visual language lists every plant that waited, longest wait first, each as its usual check or water card with "Due since <weekday>" under the name, then the weather look-over lines (D102/D104 wording; a line still opens its first plant). Answering a card removes it; "Done" at the bottom returns to Today, and so does answering the last card when there are no weather lines. Unanswered plants are due on Today as any other plant. The mid-trip banner's "I'm back" ends the trip and goes straight to Back home when anything waited.
3. **Confirmation is stored with the trip.** "I'm back" writes the trip's key to the `away_back` prefs (replacing the old per-day "closed" flag), so a restart does not ask again. Unconfirmed, the hold ends at the end of the day after the return; the ended trip is kept until then and then forgotten, as D102 kept it for the return day.
4. **"Not yet" moves the return.** It opens the existing "Back on…" sheet without the leave chips (the trip is under way) and saves the trip as leaving on its original day and back on the new one, so the replay still covers the whole trip and "Before you go" does not come back. The moved return is a new trip key, so its return day asks again and the morning "Welcome back" notification fires once for it.
5. **Notifications unchanged.** The morning "Welcome back: N plants need you" notification stays once per trip and opens Today with the card. Per-plant reminders on the day after the return are unchanged (out of this slice's scope).
6. **Strings.** "Due since %1$s" has no full stop: it is a label under the name. Only `values/strings_away.xml` exists; there are no other locales to fill.
7. **Amendments (back-home follow-ups).**
   - The day after an unconfirmed return the held plants' own water prompts stay suppressed, as Today still holds them: the return notification is the only one. Confirmed, or once the hold ends, their prompts resume. When the return notification could not be posted, each plant's own prompt is tried as before. The day after, a held plant stays quiet even if none was posted (nothing was due on the return day), as no water prompt posts while the hold is active. Item 5's "unchanged" no longer applies to this day.
   - The mid-trip banner's "I'm back" opens Back home only when any plant needs water or the weather reached a plant (the check `returning()` uses); otherwise it ends the trip and stays on Today.
   - Before "I'm back" every due plant is held, including one first due on the return day or the day after (it has no "Due since" line; a return with only such plants gets the card too): the card counts them all and Back home lists them all, the newly due after those that waited. No per-plant water prompt posts while the hold is active. The return notification reads "Back today? N plants are waiting." since the person may not be home yet.
   - Once "I'm back" is said, no return notification posts and a shown one is cancelled; each plant still due gets its own prompt at the reminder time. Feed and repot reminders of a held plant stay quiet with it and come with a later prompt or reminder job.
   - The return job works out what waits without a lock, then checks "I'm back", posts and records under the lock that `confirm()` also takes to store the answer and cancel, so a tap during the job leaves no notification. The lock covers no computation, as `confirm()` runs from the screen.
   - The dead per-day `closed` pref key is removed from `away_back` when the trip is read.

## D165. Weighings: one form for logging and editing

Edit on a weighing used to open a second grams and note form inside the capped list (D129), under the log form: cut off by the list's edge, and two near-identical forms on top of each other.

1. **One form.** While a weighing is edited, the form at the top of the card is the edit form: "Editing <date and time>", its grams and note, Save and Cancel in place of Log. The list holds rows only. No dialog: the fields are already on the card.
2. **The edited row stays and is marked** with the app's check mark and semibold text, and TalkBack says it is selected. The other rows say nothing about selection, so the list is not read as a chooser.
3. **Edit brings the form to the person.** The line and the grams field scroll into view and the grams field takes focus, with the cursor after the number. Only those two are asked for, not the whole form, because at 2.0x the form can be taller than the space over the keyboard. The focus waits until the row's menu has closed, since the menu is a window of its own. A rotation is not a tap on Edit, so it moves nothing.
4. **The log draft is kept** while a weighing is edited and comes back after Save, Cancel or deleting that weighing. Edit on another weighing switches to it and drops the unsaved change. The draft and the edit survive rotation and process recreation. Deleting a different weighing no longer ends the edit.
5. **Grams as stored.** `Texts.grams` drops a trailing ".0" and uses the locale's decimal comma: "903", "903.5". It never rounds, and its digits stay ASCII, because the edit field starts from the same text and Save must read back what was stored. The weight changes beside the rows keep their own rounding to a tenth. Both grams fields are one line with the decimal keyboard.

## D166. Owner-reviewed pet toxicity

The overgrown-data pin moves from dfbaa4d to 7b10e9c (data D27, PRs #39 and #40). The owner approved these values on 21 December 2026. They add Pet Poison Helpline as a second publisher.

| Species | Approved |
| --- | --- |
| Aloe | dogs toxic |
| Kalanchoe | cats toxic, dogs toxic |
| Poinsettia | cats mild irritant, dogs mild irritant |
| Cyclamen | dogs toxic |
| Snake plant | cats toxic |
| Boxwood | dogs toxic, horses toxic |
| Pelargonium | cats toxic |
| Tomato | dogs toxic |

Every other pet category of these species stays unknown, and so does every category not reviewed before; the app never says "safe". Only toxicity changed in the data, so no schedule moves.

## D167. Engine inputs: nothing declared that the engine ignores

A question audit found inputs the engine declared and no rule or formula read, so a caller could believe they mattered. No prompt, alert or schedule changes.

1. **Removed from the engine.** `Pot.inNurseryPot`, `Pot.rootBound`, `WeatherDay.meanRelativeHumidityPct` and the unused constant `LIGHT_LOW_MIN_LUX` (its value, 270 lux, stays in the source note of the light bands).
2. **The stored data stays.** The database columns, the export format, the wizard's nursery-pot question and the weather module's `DailyWeather` humidity are unchanged: they are the person's answers and the provider's values, dropping them would need a migration and lose data, and a later rule may use them. Only the copying into the engine's inputs is gone (`Planner.pot`, `DailyWeather.toWeatherDay`, the simulation harness).
3. **D65's pot comparison is unchanged, in a new place.** Changing the nursery-pot or root-bound answer still counts as a pot change: it sets `potChangedOn` and shows "Repot or water daily" again. It used to follow from comparing the engine's `Pot`; `Garden.savePlant` now compares the two stored columns beside `Planner.pot`. `GardenTest` pins it.
4. **Guard.** `InputSensitivityTest` holds, for every field of the engine's plant, care profile, pot, place and weather day, two scenarios that differ in that field alone and must give different outputs. `InputListTest` (JVM only, for its reflection) fails when an input class has a field without a case. No other ignored input was found.
5. **Two frost limits, different on purpose.** `FROST_HOLD_MIN_C` (1.0) holds a watering so that freshly wetted soil does not freeze tonight. `FROST_ALERT_C` (2.0) warns early about tender leaves, because on clear nights plants cool below the forecast air temperature. Neither value changed, and each constant's KDoc points to the other.

## D168. Dialogs, sheets and menus at large text sizes

A dialog, a bottom sheet and a menu are windows of their own and take their text size from the device, not from the composition that opens them. The screenshot and accessibility tests set the size only in the composition (`FontScaled`), so their "1.3x" and "2.0x" windows had 1.0x text and nothing checked them.

1. **Tests set the device's font scale too.** The rule `DeviceFontScale` sets it before the activity starts and puts it back to 1.0 after each test, so it does not reach the next one. The tests that show a window and run at several scales use it. `AwayScreenshotTest` and `LargeTextWindowsTest` fix the scale per test or class and set it on the device with Robolectric's own `@Config(fontScale = 2.0f)`. `DeviceFontScaleTest` proves that the rule reaches a dialog and that it is put back. Pages keep `FontScaled`, so no page golden changes. At 1.3x a page's text therefore still grows linearly (D62) while a window's grows on Android's own curve.
2. **Each window has a 2.0x light golden** in `LargeTextWindowsTest`, on a 360 x 640 dp phone, and a check that all its text and buttons can be reached and that no text is cut, ellipsized, broken mid-word or overlapping. The menu's is in `ListsScreenshotTest` and the return-day sheet's in `AwayScreenshotTest`. The add-plant date picker is Material's own and opens at the real date, so it has the check and no golden.
3. **Fixed: the edit entry dialog.** On a small phone at 2.0x it lost the fourth answer and cut the error, because Material's dialog cuts tall text and does not scroll it. The fields now scroll, and each time Save is refused the error scrolls into view, also when it is the same error again.
4. **Fixed: the date picker's next-month arrow.** Beside a full month name at 2.0x it was squeezed to 6 dp wide in September. Above 1.0x the picker shows the short month, "Sep 2026". Shortening the month keeps the text at the size the person chose, which a cap on the scale would not.
5. **Nothing else was changed.** The other windows wrap and grow taller, which is fine, and nothing changes at 1.0x.

## D169. The alert line cannot read as a date; "Other / not sure" label

1. **Alert line.** "Frost Wed. 1 plant to protect." could be read as the date "Wed 1". The line D157 introduced now never has a number right after the day: "Frost Wed. One plant to protect." for one plant and "Frost Wed. Protect 2 plants." for more. The Boris twin still ends with "Just the one." or "I counted." What is counted is unchanged: every plant all the alerts name. A language whose "one" plural form also covers other numbers must write the number there; the translator comments say so.
2. **"Other / not sure".** It is the only look tile without a picture, so its label sat at the top while every other look's sits at the bottom. The tile now keeps room for the check mark where the others have the picture, which puts the label at the bottom, level with its neighbour's, and below the mark at 2.0x too. It does not keep the picture's full room: at 2.0x that made the tile taller.

## D170. Feedback by e-mail or a GitHub issue; current store text

1. **Two actions in Settings, About.** "Send feedback" (`ACTION_SENDTO` with a `mailto:` URI, so only mail apps answer) and "Open a GitHub issue" (a prefilled issue in the app repository). Reason: D114 and D116 ask for an opt-in feedback path that is a prefilled GitHub issue plus e-mail, and people need a way to write before the app goes to others. The About text says an issue is public; the label is short because a two-line text button is clipped at 2.0x.
2. **What is prefilled.** A subject and two lines, app version and Android version, which the person can see and delete. No plant data and no identifiers, and the app sends nothing itself. Opening the GitHub page does send GitHub the prefilled lines, in the link, and the phone's IP address; the privacy policy says so. The mail body uses CR LF line breaks (RFC 6068).
3. **Address.** support.overgrown@kostavukicevic.com, given by the owner and meant to be public. It is one constant in the code and is written in the About text, so a phone with no mail app still shows it. The privacy policy names it as the contact.
4. **Store text.** It gives the counts as "25 species, about 300 plant names and 13 general care profiles". It no longer says the developer reviews the code: changes are merged after automated checks and an agent review, and About claims only the owner's direction.

## D171. A plant's width is dated history

The data half of the growth check (D115). The plan replays a plant's whole history on every calculation, and the use of each day depends on the plant's width. With one width per plant, storing growth would have raised the use of every past day, the past soil answers would then have taught a lower K, and that lower K would have cancelled the growth.

1. **The shape.** A new event type, `SIZED`, carries `event.widthCm`: the plant is that wide from that day on. An answer of "not grown" is a `SIZED` event too, with the same width. `plant.startWidthCm` keeps the width from before the first `SIZED` event and is null while there is none. `plant.canopyWidthCm` stays the current width, so every screen that reads it is unchanged. Reason for events and not a table of widths: the replay, the history list, delete, re-date, export and import already work on events.
2. **The replay** starts with the start width and changes it at each `SIZED` event, so every day has the width it had then, inside and outside alike. K carries on across a width change: it describes the plant, its soil and its spot, not its size. A plant without a `SIZED` event has exactly the plan it had. A width dated before the replay starts, possible once the acquired day has been moved, is the one the replay starts with.
3. **The current width follows the history.** It is the newest `SIZED` event's. On one day the later entry counts. Deleting or re-dating one recalculates it, and deleting the last one brings the start width back.
4. **An edit is a correction, not growth.** A width changed in the plant's edit form replaces the current width: from the newest `SIZED` event's day on, or for the whole history when there is none. Earlier widths stay. Growth is only ever stored by `Garden.sized`.
5. **Checks.** A width that is zero, negative or not finite is refused, on `Garden.sized`, on saving a plant and on import.
6. **Export version 6** carries both fields. Older files import as before, and `SIZED` in one is refused like any unknown type. In a version 6 file a `SIZED` event without a width, a width on another event type and a `SIZED` event of a plant without a start width are refused with the event or plant named. If the plant's current width differs from its history, the history counts.

## D172. The width history made safe for the growth card; symptom checker in 1.1

Four faults the review of D171 left. They matter once the app asks "Has it grown?".

1. **History line.** A `SIZED` entry reads "24 Nov: 45 cm wide" and no longer "snoozed". The number is written as in the edit form.
2. **An untouched width is not a correction.** The edit form remembers the width it loaded, also across rotation and process death, and compares the field with that instead of with the stored width. Untouched, the save keeps the width stored at that moment (`savePlant(keepWidth = true)`, read in the save's own transaction), so a growth answer given while the form was open stays. A typed width still wins as a correction (D171 point 4).
3. **One transaction for a read and its write.** `Garden.savePlant`, `repotted` and `syncLastRepot` read the plant and write the whole row in one transaction. A `sized` in between used to leave its event without a start width.
4. **Import reads the widths back.** The current width is set from the events after they are stored, in the import's transaction: the database gives an entry without an id its id, and of two entries with one id the later in the file stays. A `startWidthCm` in a file older than version 6 is ignored.

The owner's decisions of 22 December:

5. **The symptom checker moves from 1.0 to 1.1** (changes D115), because it needs sourced data per species. The growth check stays in 1.0, because it improves watering.
6. **The three bulb entries come after V1.** The 15 name rows of overgrown-data #41 are V1's last coverage step (D116).
7. **The growth card is variant B:** the last width and three wider ones, all shown at once, one tap to answer.

## D173. When Today asks whether a plant has grown

The growth check of D115, with the card of D172 on the width history of D171. The rule is one pure function, `Planner.growthQuestion`.

1. **Due.** A plant is asked about when 56 days have passed since its last known width, 14 days since "Not now", and today is in its season. The last known width is from its newest `SIZED` event or the day it was added (acquired, for a plant stored without that day), whichever is later. "Same" is a `SIZED` event too, so it starts the 56 days again. A correction in the edit form is not an answer and does not.
2. **Season.** The feeding months of the plant's care data, because the months a source says to feed in are the months it grows in. Without them, or with an empty list, April to September. Both shift by six months south of the equator. A plant inside, for good or for now, is asked by the same rule.
3. **The three numbers are PRIORs.** 56 days: in eight weeks of the season a growing plant has widened enough to see. 14 days: long enough not to nag, short enough to ask again within the season. April to September: most plants grow in the longer days. They stand in `Planner` and not in the engine's `Coefficients.kt`, because they decide when to ask and no plan is calculated from them.
4. **One plant, one answer a day.** The plant waiting longest is asked, then by name. A width stored or a "Not now" is the day's one answer: the next plant is asked on the next day at the earliest. Reason: a garden set up in one afternoon would otherwise bring every plant up in a row.
5. **It is not an ask.** The card is under the water and soil cards and above the tiles. Boris does not count it, and it has no notification, no badge and no line on the week sheet. Reason: a missed growth question harms no plant.
6. **When it waits.** While a trip pauses today, on the return before "I'm back", and for a plant that needs water or a soil check. Only an open ask holds a plant back. Once it is answered the plant can be asked the same day, or one watered every day would never be asked.
7. **After an answer** the card says what was saved, with "Undo" and "Add a photo", until the screen is left. "Undo" deletes that one event, and D171 brings the width back. On a screen left open past midnight the next question takes the line's place, if there is one.
8. **"Not now" is a setting on the phone,** by plant, not an event: it says nothing about the plant. It is not exported, and an import clears it, because the ids then name other plants.
9. **"Brought inside" keeps the stored width.** Its screen saves the plant too, and passes `keepWidth` (D172 point 2), so it cannot undo a growth answer.
10. **The card moves nothing under a finger.** Today is first drawn with the card in its place, and waits at most one second for the card's read, so a slow one cannot keep the page empty. After that second Today is drawn without the card, and the late card then moves the tiles down. After a tap on a width the question stays, taking no other answer, until the saved line takes its place in one step. Only a screen made again during the store, as when the phone is turned, forgets the tap: its question takes an answer until the reload, and a second tap stores a second width.
11. **The card's icon takes part in no transition.** The plant's tile is on the same page and grows into the plant's page. Two icons with one shared key pull it between their two places for ever, and the page never comes to rest.

## D174. The store pictures are recorded by a test

The five phone pictures for the stores were copies of goldens, taken once, and showed an app that no longer exists. `StoreScreenshotTest` now records seven of the current app.

1. **One copy.** The test writes and compares `fastlane/metadata/android/en-US/images/phoneScreenshots/1.png` to `7.png` directly, with no golden beside them. Reason: a second copy could be up to date while the store's one is not. A change to a screen shown here fails the test until the pictures are recorded again with `-Proborazzi.record=true`, and whoever records them looks at them. The folder is an input of the app's test tasks, so a change to a picture alone runs the test too.
2. **What they are.** One phone screen of 360 x 720 dp at 3x (1080 x 2160 px), light theme, 1.0x text, English, Boris's voice. No device frame, no caption, no drawn status bar: a visitor sees what the app shows. The plants and places are made up, with names a visitor knows.
3. **Which screens, best first.** Today with Boris, a water card and tiles; Today with Boris and a soil check; Today with a frost alert for two outdoor plants; a plant's page that has learned, with the water left, the ten-day strip and the weather credit; adding a plant, the search results; adding a plant, the pot; Today with the growth card.
4. **The soil check has a picture of its own,** the second. The question sets the app apart, and Boris with his water card, a whole soil card and a row of tiles are higher than one screen.
5. **The weather credit is on picture 4.** On Today it stands under the tiles, too far down to share a screen with the frost alert, so picture 3 ends above it.
6. **Animations are off,** as on a phone with animations removed, so Boris stands still and the same bytes come out each time.

## D175. Boris is the launcher icon

The owner's choice, from a sheet of sketches: Boris takes the place of the drop and leaf.

1. **Upper half.** Cropped to his upper half he is recognisable at 48 dp. Whole, his face is too small there.
2. **Pale green ground, `#DDE8D8`, the app's moss tint.** He stands out most against it of the three grounds tried: contrast 3.9, against 3.3 on sky and 2.7 on marigold. It is also the app's quiet green, while marigold means "the app has a question" and sky means "needs water".
3. **The same Boris.** `ic_launcher_foreground.xml` holds the paths of `boris_front.xml` unchanged, placed and scaled by one group, without the shadow beside the pot; a test compares them. In the sketch a round mask cut the bent tip, so he stands lower and is slightly larger (90 dp high, not 84). The tip and both eyes are now inside the 66 dp circle that no mask cuts, the lower leaves run out of it, and the pot runs off the canvas, so no gap shows under him when a launcher moves the layers.
4. **Themed icons get their own layer,** `ic_launcher_monochrome.xml`: his outline as one flat shape with the eyes cut out, because one colour over all his paths would leave him without a face.
5. **The plain voice keeps the drop and leaf,** now in `mark_plain.xml`, because that voice never shows Boris. The icon is one for both voices.
6. **The store's `icon.png` is made by a test.** `LauncherIconTest` draws the 72 dp a launcher shows, square and without alpha at 512 x 512, and compares the file with it. `-Proborazzi.record=true` writes it again.

## D176. A spot with a plant inside for the winter is in use

A place is in use while a plant lives in it or is inside it for the winter. `Garden.deletePlace` refuses such a place, and `broughtInside` checks the plant and the spot in the same write transaction as the move it stores, so neither side can slip in between the other's check and write. The cold-night replay only reads and stays outside that transaction.

`deletePlace` replays every plant to find who is inside. Accepted: a delete is rare, and "inside" keeps its one definition in the Planner.
