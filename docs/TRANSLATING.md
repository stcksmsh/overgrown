# Translating Overgrown

Overgrown is translated on Hosted Weblate. This page tells translators what they are editing and tells the owner how the Weblate project is set up.

## For translators

- Every string the app shows lives in `app/src/main/res/values/`, one file per screen or feature: `strings.xml` for shared text, `strings_wizard.xml` for adding a plant, `strings_settings.xml` for Settings, and so on. Each file is its own Weblate component.
- English is the source language. A translation goes into the matching file in `values-<language>/`, which Weblate creates for you.
- Translate the text, never the key (`name="..."`).
- Keep every placeholder. They are numbered (`%1$s`, `%2$d`), so you can move them to wherever your language needs them. `%%` is a literal percent sign.
- Count-dependent text is a `<plurals>` entry. Weblate shows one box for each plural form your language has; fill in each one.
- Some strings are marked `translatable="false"` (the app name, sentence joins, unit formats). Weblate does not show them.
- Plant names, care advice and toxicity text come from the care database (`overgrown-data`). They are not in Weblate and are not translated here.
- A translation is a Contribution under `CLA.md`. That agreement is still a draft, and no outside contribution can be merged until the reviewed version is in place.

## For the owner: Hosted Weblate settings

Create one project, then add the components through discovery.

1. Add a component from the repository:
   - Source code repository: `https://github.com/stcksmsh/overgrown.git`
   - Repository branch: `main`
   - Version control system: GitHub pull request
   - Push branch: `weblate`. Weblate pushes its commits to the `weblate` branch of this repository and opens a pull request from it to `main`. It never pushes to `main` itself. Hosted Weblate needs write access to the repository for this, which the GitHub App in step 3 gives.
   - File format: Android String Resource
   - File mask: `app/src/main/res/values-*/strings.xml`
   - Monolingual base language file: `app/src/main/res/values/strings.xml`
   - Template for new translations: leave empty
   - Language code style: Android style
   - Source language: English
2. On that component, enable the "Component discovery" add-on. Its fields, by their names in the Weblate 2026.12 add-on:
   - `match` (regular expression to match translation files): `app/src/main/res/values/(?P<component>strings[^/]*)\.xml`
   - `file_format`: Android String Resource
   - `name_template` (component name): `{{ component }}`
   - `base_file_template` (monolingual base file): `app/src/main/res/values/{{ component }}.xml`
   - `new_base_template` (base file for new translations): leave empty
   - `filemask_template` (file mask): `app/src/main/res/values-*/{{ component }}.xml`

   The expression matches the English base files, so discovery finds every component even before any translation exists. It takes every `strings*.xml` file and skips `bools_boris.xml`. Check the discovery preview before saving. It should list one component per `strings*.xml` file in `values/`. Unverified: that the preview accepts a `match` with no `language` group in this layout. If it lists nothing, add each remaining component by hand with the step 1 settings and its own file name in the masks.
3. Install the Hosted Weblate GitHub App on the repository. It lets Weblate push the `weblate` branch and tells Weblate about each change to `main`. Alternative: add the Weblate webhook (`https://hosted.weblate.org/hooks/github/`, content type JSON) under the repository's Settings > Webhooks and give Weblate push access another way. Unverified: the App's exact name in the GitHub Marketplace; search for "Weblate".

### Language codes

Android folder names differ from Weblate's codes. With the Android language code style, Weblate writes:

| Weblate language | Android folder |
| --- | --- |
| Serbian (Cyrillic), `sr` | `values-sr` |
| Serbian (Latin), `sr_Latn` | `values-b+sr+Latn` |
| Portuguese (Brazil), `pt_BR` | `values-pt-rBR` |

Serbian has two scripts. `values-sr` holds Cyrillic and `values-b+sr+Latn` holds Latin. Before merging Weblate's first Serbian pull request, check that the folder names match this table.

### What the build does with new languages

- `res/resources.properties` sets `unqualifiedResLocale=en`, so the plain `values/` folder is English.
- `androidResources { generateLocaleConfig = true }` in `app/build.gradle.kts` lists every `values-*` folder in a generated locale config. Android 13 and later then offer the language in the app's language setting, with no manifest change.
- A language that is only partly translated falls back to English string by string.
