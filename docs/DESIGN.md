# Overgrown design spec (v1, 24 Nov 2026)

For the agents building the UI. Reference mockups: https://claude.ai/artifact/2Wk7DPjJfxWoPFpEQUF1SF (Today, Plant, Add plant step 1). Where the mockups and this file disagree, this file wins. All items are decided by the owner (section 9); anything this file does not cover, ask.

## 1. Principles

1. **Colour means state.** A screen is only as loud as the number of things that need the person.
2. **Act where you read.** Anything the app asks for can be answered on the card that asks it.
3. **No model words.** The person never sees "water balance", "estimate", "K", "depletion", "confidence".
4. **Colour is never the only signal.** Every state also has words and an icon or glyph.
5. Light and dark themes both ship. No dynamic (wallpaper) colour.

## 2. Colour

### Roles

| Role | Light | Dark | Use |
|---|---|---|---|
| ground | `#EEF0EC` | `#121512` | screen background |
| surface | `#FFFFFF` | `#1E221E` | neutral cards, inputs, secondary buttons |
| ink | `#1B1B1B` | `#F2F4F0` | text, primary button fill |
| on-ink | `#FFFFFF` | `#121512` | text on primary button |
| muted | `#4D4D4D` | `#B4BAB2` | secondary text |
| outline | `#C9CDC6` | `#3A403A` | the app's own outlines: chip borders, dividers, OutlineButton. Material components that read `colorScheme.outline` (text-field borders, an unchecked switch's border and thumb, the TimePicker period border) use the muted colour (`#4D4D4D` / `#B4BAB2`) instead, so they reach 3:1 (D62) |

### State blocks (same in both themes; each block carries its own text colour)

| Block | Fill | Text on it | Means |
|---|---|---|---|
| sky | `#BFD9F2` | `#1B1B1B` | needs water |
| marigold | `#F2B632` | `#1B1B1B` | the app has a question (soil check, "did rain reach it?") |
| brick | `#B8401C` | `#FFFFFF` | weather alert, destructive confirmation |
| moss | `#31703F` | `#FFFFFF` | fine / resting; brand colour; selected state |

Tints for chips on surface: moss-tint `#DDE8D8`, brick-tint `#F3D9CF`. Gauge fill on neutral surfaces: moss in light, `#7FC08F` in dark.

Rules:
- One state block per card. Never nest a state block in another.
- A plant that is fine uses moss (featured) or surface (compact). It never uses sky or marigold.
- "Repot or expect daily watering" is a marigold card (a question/decision), not an alert.
- `ContrastTest` checks every colour pair the app uses, in both themes (D62). A selected moss fill on a surface below 3:1 also carries a check mark.

## 3. Type

Typeface: **Bricolage Grotesque**, bundled in the APK (no network font loading). It is SIL OFL 1.1: the owner allows OFL for bundled fonts only; extend the licence gate (D6) with that exception and list the font in the notices.

| Style | Size / weight | Use |
|---|---|---|
| display | 44 / 800, tracking -3% | screen titles ("Today"), plant name on its screen |
| title | 30 / 800, tracking -2% | plant name on an action card |
| card title | 22 / 800 | plant name on compact tiles, big numerals |
| body | 17 / 400 | action text |
| label | 16 / 600 | buttons, emphasised lines |
| secondary | 15 / 400 | supporting text |

Sizes are sp and must scale with the system font size up to 1.3x without clipping; cards grow, text never truncates plant names to fewer than 12 characters.

## 4. Shape and spacing

- 4 dp grid. Screen padding 20. Gap between cards 10. Card padding 16-18.
- Radius: card 20, button and input 12, bars 5-6.
- Touch targets at least 48 dp high. Button height 48.
- A long list inside a scrolling page (the plant screen's History and weighings) scrolls within a capped height, `Spacing.listCap` = 360 dp, so it never pushes the rest of the page down; a shorter list takes only its own height. The cap is in dp at every font scale: at large text more rows scroll. [D129]
- No shadows, no gradients, no borders on state blocks.

## 5. Components

**PotGauge.** Trapezoid pot (top wider than base, with a rim line) filled from the bottom to the share of water left. Sizes 40, 44, 84. On a state block: outline and fill in that block's text colour, empty part white. On surface: outline ink, fill moss. Content description: "Water left: N percent". The app icon is not this shape but Boris (D175). The percentage shown is water **left**, never "used".

**App icon** (D175). Boris's upper half on moss-tint `#DDE8D8`, full bleed: the tip and both eyes inside the 66 dp safe circle, the pot running off the lower edge. For themed icons one flat silhouette of the same crop with the eyes cut out.

**Glyph.** One per care profile, used on cards, on the picker and as the fallback when a plant has no chosen picture. A plant's chosen photo replaces the glyph, cropped round, at the same size (one shared PlantIcon); the glyph's chip is a circle of that size, so both share one footprint. Rules: 48 unit grid; filled shapes only, one colour; built from at most 6 primitives (ellipses, circles, triangles) plus stems; no outlines, faces, pots or shading; reads at 24 dp. Current set, one per archetype: conifer, succulent, leafy, fern, orchid, herb, and for the outdoor archetypes flower (annual bedding), geranium (tender perennial), fruit (fruiting vegetable), sprig (Mediterranean shrub), shrub (hardy flowering shrub), tree (tender evergreen). One new glyph per new archetype.

**ActionCard** (Today, "Do now"). State block; title = plant name; body = the action in plain words; glyph top right; then either:
- water: PotGauge + short level word + primary button **Watered**;
- soil check: three equal buttons **Wet / OK / Dry**.

**RestingTile** (Today, "All fine"). Half width, two per row, always surface. Glyph in a circular moss or moss-tint chip (a chosen picture takes the chip's place), small gauge, name, one line ("Fine. Check Thu."). A full moss card is used only for the plant-name block on the plant screen and for a selected tile. (The Today mockup shows a moss tile for Boris; that is superseded.)

**AlertCard.** Brick. One per weather event per day range, never one per day: "Cold nights Mon-Wed. Move Boris against the wall." Icon + text + **Done** (surface button). Several plants in one event are named in one card.

**DayStrip.** Ten columns: weather mark above (frost, rain, heat), bar showing predicted water left, weekday letter. The next action day is ink and bold. Frost marks are brick.

**LearningDots.** Surface card: "Still learning Boris: 3 of about 8 answers" and eight dots, filled ones marigold. When learned: "Knows Boris well" and the card collapses to one line.

**BorisHeader** (Today, top; D114 item 7). A quiet row on the ground colour, no card and no fill, at least 48 dp high: the mark (Boris at 96 dp in his voice, D131; the app mark at 44 dp in the plain voice), then one summary line in the chosen voice ("2 plants to water or check today.", "Next due Thu.", "Nothing to water this week."; Today's own line already says when nothing needs water today). The app mark is a drop over a leaf on moss (`mark_plain`), never Boris, so it is not the app icon, which shows him (D175). A tap opens the "This week" sheet: today and the next six days, each day's weather events and each plant's next prompt ("Fern: check the soil"), a tap on a plant opens it, and a muted line that later days follow the forecast. The sheet is plain in both voices. Not shown when there are no plants.

**Why? sheet.** A text button "Why?" in the card's text colour on the soil-check card and on the bring-in card, read by TalkBack with the plant's name. It opens a bottom sheet headed "Why". Soil check: one line per engine reason (still learning, winter check first, two dry weeks), voiced, then what the app does, plain. Bring-in: the event line and the sourced Why line of its "What to do" page, plain in both voices (D52 rule 7). No floating bubble anywhere.

**Buttons.** Primary: ink fill. Secondary: surface fill (on ground or on a state block), outline only when on surface. Destructive: brick fill, always behind a confirmation or followed by Undo.

**WizardProgress.** Four bars, done = ink, rest = surface, plus "1 of 4".

## 6. Screens

Mocked: Home (#196, D128), Plant, Add plant step 1 (name search + pick by look).

**Home, as built (D128).** The one main screen. Boris at the top: big (144.dp mark, D131; the row grows with his line, uncapped, so large text is never cut) when a plant needs you, small (96.dp mark, D131) with one line when nothing does, away mode included; with one ask his line leaves the dose to the card (D52). Below him, a card for each plant that needs you, then the other plants as tiles; a search field once more than 8 plants rest as tiles.

**Add plant 1, as built (D118).** The name search ignores case, Serbian script, diacritics and English plural endings on the typed name, ranks the whole name, then a whole word, then a word's start, then letters inside a word, and only when nothing matches as typed allows wrong letters: none under 4 letters, one from 4, two from 8. A row is labelled by a name in the script the person typed when one matched. Every plant sharing a shown name is listed, each with one line telling it apart (its hint, else its accepted name). Under "Not sure? Pick what it looks like." an Indoors / Outdoors pair of tiles switches the look tiles between the houseplant looks and the balcony looks; leafy herb is in both. Switching group drops a picked look the new group does not show.

Not mocked yet; build to the rules above and submit screenshots for review:
- **Add plant 2: where.** Indoors / outdoors as two large tiles; existing places as tiles; new place asks only a name and a city (search, or "Use my location": approximate-location permission only, requested on tap, coordinates rounded to about 1 km; nearest city name from a bundled offline list). No coordinates unless "Advanced" is opened.
- **Add plant 3: pot.** Width across the top in cm, shape (shallow / standard / tall) as drawn tiles, material, drainage holes. Volume is computed; litres only under "Advanced".
- **Add plant 4: exposure (D121).** Outdoors: "How much rain reaches the pot?" Fully open / Partly covered / Fully covered (Partly covered selected), and "How windy is it where the pot stands?" Sheltered / Normal / Exposed (Normal selected). Indoors: one light question, Direct sun / Bright, no direct sun / Medium / Dim (Medium selected), and the light check. Every answer has a one-line hint, the default says "Default", and the selected answer carries a check mark. No "Not sure": an unanswered question keeps its default. The place editor asks the same rain, wind and warmth questions in the same words; it has no light question, as light is each plant's own (D136). A new indoor spot made in the wizard also asks how warm it is and whether the air is dry. The button into this step reads "Next: rain and wind" outdoors and "Next: light" indoors.
- **Empty home.** One sentence on what the app does, one button "Add your first plant". No weather controls before a place exists.
- **Navigation (D128):** no bottom tabs; the app opens on home and back from home leaves the app. Places and Settings open from an icon in the top bar.
- **Places list** (edit, delete with Undo). Plants are deleted from their own screen, behind a confirm dialog.
- **Plant photo:** a plant's chosen picture (one of its photos) shows round wherever its glyph would; without one, the glyph.
- **Photos (D132)** on the plant screen: their own card above History, titled "Photos". With photos, the newest fills the card's width, cropped to 4:3, with the count under it ("12 photos"); a tap opens the viewer at it. Without photos, the card holds only "Add photo". Photos are not in the history.
- **Photo viewer (D132):** full screen on black, the plant's photos newest first, one per page, swiped left and right. The date at top left, Close at top right (Back also closes); "Use as picture" (when the photo is not already the picture) and the brick "Delete photo" at the bottom right, wrapping at large text. Delete asks first, then offers Undo; the viewer moves to the next photo, or closes when none is left. Each page is decoded at the screen's long side, only the page shown and its neighbours. A missing or unreadable file shows its placeholder line in place of the photo. TalkBack reads each page as "Photo from <date>".
- **History** on the plant screen: grouped by week, each entry editable and deletable. Events only.
- **Settings:** notification times, theme, units, export/import (import behind a brick confirmation), weighing (calibration), about.
- **Notifications:** water = "Pothos needs water, about 700 ml" + Watered / Snooze; soil check = Wet / OK / Dry; alert title starts with the event ("Frost Mon-Wed: Boris").

## 7. Words

| Never | Say |
|---|---|
| Soil water used 30 % | 70 % water left |
| Dry by the water balance | Soil is about dry |
| Uses water at 38 % of the first estimate | (omit) |
| Check the soil (after "Bone dry") | Water now |
| Nothing to do (next to an alert) | Nothing to water. Frost Mon-Wed. |
| No care data: general defaults | Using general care rules. Pick a plant type for better advice. |

Sentences are short, sentence case, no exclamation marks, no emoji.

## 8. Engineering rules

- All tokens in one Compose theme file; components take roles, never hex values.
- Roborazzi (or Paparazzi) screenshot test for every component state and every screen, light and dark, at 1.0x and 1.3x font scale. These images are what the owner reviews.
- TalkBack: every button labelled; gauge and DayStrip have text descriptions; state is announced in words.
- Bundle fonts and glyphs as resources; no runtime downloads.

## 9. Owner decisions (24 Nov 2026)

1. OFL allowed for bundled fonts.
2. "Use my location" added (reverses D26: approximate, on tap, optional; city search stays).
3. ~~Two tabs: Today, Plants. Places and Settings behind a top-bar icon.~~ Superseded by D128: one home screen, no tabs; Places and Settings stay behind the top-bar icon.
4. Soil answers: Wet / OK / Dry on Today cards and notifications; "Bone dry" also offered on the plant screen. Before building, confirm the learning rule (D18) handles the three-answer path: "Dry" from a quick answer covers the Dry and Bone dry bands together.
5. Pot size asked as width across the top + shape; litres computed, editable under "Advanced".
6. Rain and wind default to partly covered / normal when the person does not change them (D121); learning exposure from answers after rain is post-V1.
7. Glyphs on cards; a plant's chosen picture replaces its glyph everywhere, round.
8. Resting tiles are surface with a moss chip.
9. Indoor plants are in V1.
10. Launch coverage: about 12 owner-reviewed archetypes plus a name table of about 300 common plant names mapped to them. Archetype review comes before species entries.
11. Weighing (calibration) moves from developer options into Settings; the engine starts using it after V1.
12. Trademark check and lawyer review start now, in parallel.
13. Repositories go public at the first beta.
