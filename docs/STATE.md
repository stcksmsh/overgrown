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

App #120 away mode (D95, variant A chips; reminders on away days move to the return morning; weather alerts not paused); #121 pin 888236f (D97); #123 K_MIN 0.3 -> 0.1 (D96); #125 plant picture (D98, round photo instead of glyph through one PlantIcon, merged at e27dee9). Data #33 five species (data D22). Closed unmerged: #122 (capping the depletion after an OK answer fights D82, where "Top 2-3 cm dry" is meant to lead to watering, and made learning run the wrong way). #128 app-scope work ends before Robolectric teardown (D99). Last APK sent: e27dee9.

## In flight

- PR #130 Before you go card (claude/away-before, brief `.claude/tmp/ca99/briefs/away-before.md`): review round 2 must-fix sent to the builder at 62fa5e9; check `nonslop status` for newer commits. Decided fixes: "Mark not done" on a water line deletes the watering that tick logged (store its event id; Garden.deleteEvent); soil-check lines get a second action "Still moist" (same check-in as the soil card's moist answer, ticks as "Checked", untick removes it); a line ticked today stays on the card ticked for that day; at font scale above 1.5 actions go under the sentence, start-aligned, tight spacing (owner: the 2.0x captures looked bad; 1.0x good). Then verify, review, own full run, merge, D100 from the PR body, APK.

## Next, in order

1. Indoor calibration, waiting on more field weighings: the indoor model over-predicts a 1.5 L HIGH-light pot about 7x (241 vs 33 ml/day); a fern fits (28 vs 27). A fit needs the BRIEF section 11 indoor fixture (73 ml/day at the reference, UF/IFAS pothos) moved to about 31 ml, a flatter canopy term and a flatter light term above the reference: an owner decision on real data. Brief draft `.claude/tmp/c25/briefs/indoor-calibration.md`. Weighings are an internal calibration tool only: the engine never reads weights.
2. Pot step: the height follows the chosen shape until typed; typing deselects the shape (owner's ask). Brief `.claude/tmp/ca99/briefs/pot-height-fit.md`; dispatch after PR #130 merges (same ui files). Run `nonslop slice new` on it first.
3. Away mode part 3: catch-up on return.
4. Data docs: D20 rosemary -3.8 stays (reason in the old STATE); D17/PIPELINE WFO-synonym tie, P171 genus names.
5. outdoor-hardy-flowering-shrub min_temp_c still null. Pelargonium archetype question: 55 F move-indoors line is generic (data D22).
6. Polish backlog `.claude/tmp/fffc12d9/polish-backlog.md` (check against main first).

## Waiting on the owner

- Test the APK at e27dee9: add a photo, Yes on 'Use as <plant>'s picture?', the round picture on Today and the plant screen, 'Use as picture' in history, 'Show glyph instead'.
- Review monstera toxicity (data repo). Confirm the pachira's light class (HIGH vs MEDIUM).
- Pachira: yellow dots and crumbly leaves; photo of a leaf underside to tell spider mites from cold glass.
- Optional CI changes (PR #63 body snippet; archetypeReport in the report step).
- Before release: trademark, lawyer, developer verification, signing key, contact address, privacy policy, Open-Meteo letter, repo visibility, Boris art. Re-enable PR CI before the first beta to others.

## Decisions (do not re-argue)

Earlier: D31-D45 owner answers; advisor answers (D18 interval likelihood, engine constants as PRIORs with citations, Open-Meteo default, winter floor "dry", Chamaecyparis 50 %). Pre-release, behaviour changes are fine: prefer the right fix over cautious patches. Weighings never become a customer feature. Answer bands follow D82; do not cap OK answers. Notifications allow three action buttons, so quick answers stay three. Large font sizes: fine as long as nothing is egregious; no app-wide revamp. Plant picture: round, everywhere a plant's glyph shows, one shared icon composable; no strip look.

## Hard-won facts

- Run `gh pr merge` with `-R stcksmsh/overgrown` from the app checkout, as a single command; `gh pr ready` separately.
- Worktrees need `git submodule update --init`, `ANDROID_HOME=~/Android/Sdk` and local.properties.
- `nonslop slice new` parses parentheses in Scope lines as paths.
- `gradle build` does not regenerate docs/reports: run `:engine-sim:archetypeReport :engine-sim:simReport`.
- Builders can loop re-sending their report after DONE: once pushed and clean, TaskStop them.
- A builder whose branch is checked out in another worktree pushes with `git push origin HEAD:<branch>`.
- The archetype report records the data commit and species table: every data pin changes it.
- Data worktrees of names-batch-5/6 hold staged name rows never pushed (acer-palmatum, hatiora, abutilon, amelanchier, lonicera, plectranthus, citrus-aurantiifolia, edits to a few others): check whether they were dropped on purpose before removing.
- Name rows inherit archetype cold fields: a frost-tender plant must not map to a hardy archetype.
