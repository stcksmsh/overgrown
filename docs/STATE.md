# State

Handover for the next coordinator. Read this, then run `nonslop status` in BOTH repos. The brief is `docs/BRIEF.md` (gates: section 10, fixtures: section 11). `docs/DESIGN.md` is the UI spec; `docs/DECISIONS.md` records every choice and its reason.

## Repositories and process

- `stcksmsh/overgrown` (public, GPL-3.0-only): app, engine, weather, storage. Local `/secondary/Programming/Github/Overgrown` (main checkout is a stale detached HEAD: read `git show origin/main:docs/STATE.md`; build in worktrees from origin/main). Submodule `overgrown-data` pinned at `888236f` (PR #121).
- `stcksmsh/overgrown-data` (private, AGPL-3.0-only): 12 reviewed archetypes; 15 reviewed species (basil, boxwood, lemon tree, impatiens, Lawson cypress, snake plant, tomato, pepper, rosemary, English lavender, geranium/Pelargonium, petunia, parsley, mint/Mentha, monstera); monstera toxicity (humans toxic, two publishers) is still draft for the owner's review and compiles to "unknown". 286 name files. Skills `.claude/skills/next-entry` and `.claude/skills/data-review`. The owner merges data PRs in the browser ("Create a merge commit").
- CI runs on pushes to main, `v*` tags and manual dispatch only (D50). PRs have no CI: the local full test command is the PR gate (`allow_no_ci = true`).
- Merging app PRs: the coordinator merges after `nonslop slice verify` passes at the head, a fresh review (clean/minor) is recorded at that head, the branch contains main, and the coordinator's OWN full run with `--rerun-tasks` at the head is green.
- Builders put decision text in the PR body; the coordinator appends it to DECISIONS after merge.
- Test APKs: `./gradlew --no-daemon :app:assembleFossBeta` from a worktree at origin/main; send `app/build/outputs/apk/foss/beta/app-foss-beta.apk`; never ask the owner to uninstall.
- MEMORY LIMIT: one full build uses 12-14 GB on a 30 GB machine. One builder at a time; every gradle command gets `-Dorg.gradle.workers.max=4 -Pkotlin.compiler.execution.strategy=in-process`; `./gradlew --stop` after; the coordinator's own run only when no builder builds; reviewers read code only.

## Done (this round)

App #120 away mode (D95, variant A chips; reminders on away days move to the return morning; weather alerts not paused); #121 pin 888236f (D97); #123 K_MIN 0.3 -> 0.1 (D96). Data #33 five species (data D22). Closed unmerged: #122 (capping the depletion after an OK answer fights D82, where "Top 2-3 cm dry" is meant to lead to watering, and made learning run the wrong way). Last APK sent: 16e4b40.

## In flight

- PR #125 plant picture (claude/plant-picture @ 8c2f7be, verify ok there, review NOT yet at this head): round photo instead of glyph through one shared `PlantIcon` (Glyph.kt); falls back to the glyph; the glyph sits on a tile of the same shape. Shape switch `PICTURE_SHAPE` (tests: `LocalPictureShape`): a Circle, b LargeCircle 1.5x, c Oval 3:4. Waiting on the owner's pick (captures sent). Then: set the constant, drop the other variants and goldens, verify, fresh review, own full run with --rerun-tasks (TodayAlertTest flake: re-run once), merge, D98 from the PR body, send an APK. Follow-up: docs/DESIGN.md 9.8 still says rounded-square glyph chip.

## Next, in order

1. Indoor calibration, waiting on about a week more field weighings: the indoor model over-predicts a 1.5 L HIGH-light pot about 7x (241 vs 33 ml/day); a fern fits (28 vs 27). A fit needs the BRIEF section 11 indoor fixture (73 ml/day at the reference, UF/IFAS pothos) moved to about 31 ml, a flatter canopy term and a flatter light term above the reference: an owner decision on real data. Brief draft `.claude/tmp/c25/briefs/indoor-calibration.md`. Weighings are an internal calibration tool only: the engine never reads weights.
2. Away mode part 2: evening-before checklist (water / bring in), catch-up on return.
3. Data docs: D20 rosemary -3.8 stays (reason in the old STATE); D17/PIPELINE WFO-synonym tie, P171 genus names.
4. outdoor-hardy-flowering-shrub min_temp_c still null. Pelargonium archetype question: 55 F move-indoors line is generic (data D22).
5. Polish backlog `.claude/tmp/fffc12d9/polish-backlog.md` (check against main first).

## Waiting on the owner

- Pick the plant picture shape a/b/c (PR #125 captures sent 3 Dec).
- Test the APK at 16e4b40: "Going away" under Today, the banner and "I'm back"; search "geranium", "petunia", "parsley", "mint", "monstera"; plus older checks in git history of this file.
- Review monstera toxicity (data repo). Confirm the pachira's light class (HIGH vs MEDIUM).
- Optional CI changes (PR #63 body snippet; archetypeReport in the report step).
- Before release: trademark, lawyer, developer verification, signing key, contact address, privacy policy, Open-Meteo letter, repo visibility, Boris art. Re-enable PR CI before the first beta to others.

## Decisions (do not re-argue)

Earlier: D31-D45 owner answers; advisor answers (D18 interval likelihood, engine constants as PRIORs with citations, Open-Meteo default, winter floor "dry", Chamaecyparis 50 %). Pre-release, behaviour changes are fine: prefer the right fix over cautious patches. Weighings never become a customer feature. Answer bands follow D82; do not cap OK answers. Notifications allow three action buttons, so quick answers stay three. Plant picture (3 Dec): round, everywhere a plant's glyph shows, one shared icon composable; no strip look.

## Hard-won facts

- Run `gh pr merge` with `-R stcksmsh/overgrown` from the app checkout, as a single command; `gh pr ready` separately.
- Worktrees need `git submodule update --init`, `ANDROID_HOME=~/Android/Sdk` and local.properties.
- `nonslop slice new` parses parentheses in Scope lines as paths.
- `gradle build` does not regenerate docs/reports: run `:engine-sim:archetypeReport :engine-sim:simReport`.
- Builders can loop re-sending their report after DONE: once pushed and clean, TaskStop them.
- A builder whose branch is checked out in another worktree pushes with `git push origin HEAD:<branch>`.
- The archetype report records the data commit and species table: every data pin changes it.
- Known flake: TodayAlertTest.doneOnTodayTakesDownThePostedNotificationAndBlocksALaterOne fails with UncaughtExceptionsBeforeTest when an earlier test's app-scope coroutine (TodayScreen.kt:118 -> Scheduler.cancelEvent) reads SharedPreferences after Robolectric teardown. Worth a polish slice.
- Data worktrees of names-batch-5/6 hold staged name rows never pushed (acer-palmatum, hatiora, abutilon, amelanchier, lonicera, plectranthus, citrus-aurantiifolia, edits to a few others): check whether they were dropped on purpose before removing.
- Name rows inherit archetype cold fields: a frost-tender plant must not map to a hardy archetype.
