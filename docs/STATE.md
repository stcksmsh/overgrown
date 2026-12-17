# State

Handover for the next coordinator. Read this, then run `nonslop status` in BOTH repos. The brief is `docs/BRIEF.md` (gates: section 10, fixtures: section 11). `docs/DESIGN.md` is the UI spec; `docs/DECISIONS.md` records every choice and its reason.

## Repositories and process

- `stcksmsh/overgrown` (public, GPL-3.0-only): app, engine, weather, storage. Local `/secondary/Programming/Github/Overgrown` (main checkout is a stale detached HEAD: read `git show origin/main:docs/STATE.md`; build in worktrees from origin/main). Submodule `overgrown-data` pinned at `a671f8b` (PR #139).
- `stcksmsh/overgrown-data` (private, AGPL-3.0-only): 12 reviewed archetypes; 15 reviewed species (basil, boxwood, lemon tree, impatiens, Lawson cypress, snake plant, tomato, pepper, rosemary, English lavender, geranium/Pelargonium, petunia, parsley, mint/Mentha, monstera); monstera toxicity reviewed by the owner (D103: humans toxic, other categories unknown). 286 name files. Skills `.claude/skills/next-entry` and `.claude/skills/data-review`. The owner merges data PRs in the browser ("Create a merge commit").
- CI runs on pushes to main, `v*` tags and manual dispatch only (D50). PRs have no CI: the local full test command is the PR gate (`allow_no_ci = true`).
- Merging app PRs: the coordinator merges after `nonslop slice verify` passes at the head, a fresh review (clean/minor) is recorded at that head, the branch contains main, and the coordinator's OWN full run with `--rerun-tasks` at the head is green.
- Builders put decision text in the PR body; the coordinator appends it to DECISIONS after merge.
- Test APKs: `./gradlew --no-daemon :app:assembleFossBeta` from a worktree at origin/main; send `app/build/outputs/apk/foss/beta/app-foss-beta.apk`; never ask the owner to uninstall.
- Cloud + laptop split: coding, PRs and reviews run in a cloud coordinator; builds, tests, goldens and APKs on the owner's laptop, never in the cloud.
- Branches: every slice gets a fresh `claude/<slice>` branch from origin/main (owner: "Yes, branch per slice"). The coordinator squash-merges with an explicit title and message.
- Laptop builds: the cloud coordinator posts `Laptop build: #N` in its thread; the owner's channel session passes it to the laptop build runner, which builds the head once and comments `Laptop build <sha>: PASS|FAIL` on the PR, listing the lint errors on a lint failure. For golden re-records, add the `laptop-record` label before asking. The runner also commits a regenerated simulation report when asked. No polling (owner: "We don't need polling").
- When the merge check refuses a finding the owner accepted (for example a lint settings change he approved), hand the owner a ready `gh pr merge <N> -R stcksmsh/overgrown --squash --admin` command and he merges.
- Commits: subject at most 72 characters, every commit has a body, no Claude attribution anywhere (no Co-Authored-By, no "Generated with").
- MEMORY LIMIT: one full build uses 12-14 GB on a 30 GB machine. One builder at a time; every gradle command gets `-Dorg.gradle.workers.max=4 -Pkotlin.compiler.execution.strategy=in-process`; `./gradlew --stop` after; the coordinator's own run only when no builder builds; reviewers read code only.

## Done (this round)

App #149 (D107, 3abc48d), #150 (D108, 70b84fb), #152 (D109), #153 (D110), #154 (D111), #156 (D112, d9582c0), #158 (D113, 817579a), #160 planner copy fixes (eba174e), #161 Warmth 4 (D114, 85a95ff; main CI green on rerun, flake in D116), #162 bring-in flow (D115, 53a1124), #163 docs (D116), #169 TodayTest pinned to a fixed date (it read the wall clock and failed in December), #165 per-context K (D116 as built, 85b3578), #166 surface evaporation (D117, 94c8a48; one golden now says water for a surface-drying fern), #171 CI flakes and the bring-in chooser race (BringIn.kt closed itself when the status load won; 13ef9d5), #167 name matching and outdoor looks (D118, 0d8e6d6), #168 Boris Today header and Why? sheets (D119, 7a759bc), #172 app test hang guard (25 min timeout, STARTED lines). Question audit (owner 13 Dec: "fix all of the questions", audit `.claude/tmp/c31/question-audit.md`): #173 q-spots, #175 q-records (d408007), #176 q-wizard (74d1914), #177 q-labels (f9ade83). #179 Boris art in the header mark and Why sheets (d87c7dc), #180 v3 polish, #181 final v9 stills (owner-approved; simple animations next, separate slice). Done during the park at the owner's request. #183 Boris blink and sway (D125, 7b1e248). #185 cleanups (550508a). Last APK built: foss debug at 7a759bc, `.claude/tmp/c31/apk/overgrown-foss-debug-7a759bc.apk`.

Merged in the cloud + laptop run:
- #187 review minors from D118/D119: wizard look switch as chips, saver test, Why? alignment, week sheet spacing (4855757).
- #188 WizardTest split by topic, `waitUntilRead` in TestWaits.kt (4302e68).
- #189 translation setup: strings ready for Weblate, `docs/TRANSLATING.md` (D126, 6db07b7).
- #190 README rewrite (ab0a6bb).
- #192 baseline interval from the engine and indoor dry learned-use ceiling 1.5x reference (D127, 2b127bb).
- #193 locale-aware times, decimals and lists (d4ef030).

## Translations

- The owner set up the Hosted Weblate project "Overgrown" with component discovery as `docs/TRANSLATING.md` says.
- Weblate opens PRs from branch `weblate`; each gets a review and a laptop build like any slice.
- Unverified: whether the Libre plan covers this project (the owner's Libre approval was for Aegis). Check before the trial ends.

## In flight

- #174 engine-drain-evap paused: remote head 89edb24 (review must-fix); round-4 work local only on the laptop, branch drain-r4 at dec96ec in `.claude/worktrees/agent-a2771d5de4343f414`. Fails 4 pot-P anchors (small indoor nursery pots hold 0.09-0.12 of volume full-to-dry vs engine AWF ~0.32). Blocked on owner decisions 1-2 below. Brief `.claude/tmp/c31/briefs/engine-drain-evap.md` (laptop).
- q-label-minors #182 open minors: no Garden test that outlook sets `strong`; stripFrost derives its word from the event string.

## Next, in order

The owner's order (D114, D116). Cloud-written PRs: the laptop builds each, re-records its goldens and reviews it before merging.

1. D114 polish (sent to the owner; owner picks): Other-name indoor preset; warmth temps to tuning; cold-glass warning; evenly-moist indoors (item 5); shared-name hits past the 8 limit; "not supported yet" names (air plant, lucky bamboo, Venus flytrap) need data rows; opt-in "Send feedback" (launch); test hygiene from #171/#172 (`runBlocking` on the main looper in `logged()`, MigrationTest only got a timeout raise); find the intermittent app test hang from the STARTED lines when it recurs.
2. Minors left from the #187 and #193 reviews: bring-in "Why?" indent at large fonts; week sheet text-alert rows sit tight under the heading; "Not sure?" label tight to its chips at 2.0x; `PlacesScreen.kt` ~43 joins on-screen names with `joinToString(", ")`; LocaleFormatTest `listsJoinThroughListPair` rebuilds the join instead of calling the screens; weighing entries at 2.0x wrap times like "8:00 AM:" before the mass (goldens `weighing_entries_light_2.0x`, `weighing_edit_light_2.0x`).
3. Data, toxicity first (planner item 5, D114): hardy herbaceous perennial archetype and 11 species. V1 species-coverage research pass, no build, can run alongside (D116).
4. Launch: Play closed test, then Play and F-Droid production (planner item 8, D114, D115).
5. Evenly-moist indoor use: a fern-type pot is under-predicted about 3x when wet; wait for more weighings.
6. The old items. Data docs: D20 rosemary -3.8 stays; D17/PIPELINE WFO-synonym tie, P171 genus names. outdoor-hardy-flowering-shrub min_temp_c still null. Pelargonium 55 F line is generic (data D22). Polish backlog `.claude/tmp/c26/backlog-open.md`. Owner report 4: a walk-through of add-plant and the daily check-in with captures.

## Waiting on the owner

- Question-audit decisions (full text in the audit file, "Waiting on owner"): 1 #174 root cause (recommend capacity-first slice for small indoor pots); 2 #174 worse sim rows (recommend accept); 3 Porous reopens as Unglazed terracotta (recommend new stored value); 4 medium-light preselect warning (recommend show after seen); 5 more warmth levels; 6 greenhouse/porch kind; 7 away >14 days / later leave date; 8 cold alert "or cover": Covered action or drop copy; D17 place vs plant light source. Then: q-soil-scale, q-engine-defaults (incl. Engine.kt:208 frost hold 1.0 vs alert 2.0, D8 winter hold, D7 wind), q-places-away.
- Check after #166: a week-old evenly-moist fern answered "Surface drying" now gets "Water about 300 ml" (was "Fine. Check Wed."), golden `checkin_fern_after_ok_light`. The reviewer judged it correct for evenly-moist plants.
- Bring-in spot light: let the place editor change a spot's light, "add" (recommended) or "leave" (D115 open item). Warmth chips stacked one per row: "ok" or "one row" (captures in PR #161).
- Test the APK at 85a95ff (Warmth 4 and everything since d9582c0). Pachira: photo of a leaf underside (spider mites or cold glass). Root-freeze title "Frost Mon-Wed: Boris": keep or reword.
- `nonslop clean --apply` can't remove worktrees holding the submodule: needs nonslop support.
- Owner tasks from the planner: bare-pot control, cling film on the fern for one cycle, daily weighing before and 1 h after watering, room min/max, a log of Boris's indoor days; from March paired pots and a rain-gauge cup.
- Optional CI changes (PR #63 body snippet; archetypeReport in the report step). Before release: trademark, lawyer, developer verification, signing key, contact address, privacy policy, Open-Meteo letter, repo visibility. Re-enable PR CI before the first beta to others.

## Decisions (do not re-argue)

Earlier: D31-D45 owner answers; advisor answers (D18 interval likelihood, engine constants as PRIORs with citations, Open-Meteo default, winter floor "dry", Chamaecyparis 50 %). Boris motion: blink and sway only in the real app with animations on, still elsewhere (D125). Pre-release, behaviour changes are fine: prefer the right fix over cautious patches. Weighings never become a customer feature. Answer bands follow D82; do not cap OK answers. Notifications allow three action buttons, so quick answers stay three. Large font sizes: fine as long as nothing is egregious; no app-wide revamp. Plant picture: round, everywhere a plant's glyph shows, one shared icon composable; no strip look. Before you go: a new tick of a line replaces its older stored tick, so untick deletes only the latest action (D100, option A). Pot height field: while focused and empty it stays empty; only on leaving it empty does the nearest shape refit (option A, PR #133). Monstera toxicity approved as drafted (D103). Engine calibration: the owner delegated the calls ("a functional engine is most important"); D107 reference 40, AWF unchanged; D108 stress threshold = dry fraction. Tune within published ranges; the owner's weighings choose where, never a fit to one pot.

## Hard-won facts

- Draft decision numbers in cloud PR bodies collide: match the numbers the merged code comments cite (`git grep 'D11[0-9]' -- '*.kt'`).
- Laptop full runs with `--rerun-tasks`: `MigrationTest` sometimes hits its 1 min runTest timeout under load; rerun with `--continue` and no `--rerun-tasks` (passed app tests stay UP-TO-DATE).
- App unit tests can hang (no output) when the foss and play test tasks run together; alone the suite takes 2 min. #172 adds a 25 min timeout and STARTED lines: read them to name the test. Wrap every gradle run in `flock /tmp/heavy-build.lock` (other coordinators share the laptop).
- CI runs only on push to main and workflow_dispatch: dispatch it on a PR branch (`gh workflow run CI -R stcksmsh/overgrown --ref <branch>`) before merging, and after each merge watch the main run to the end (`gh run watch <id> --exit-status`). Run `gh pr merge -R stcksmsh/overgrown` from the app checkout as a single command; `gh pr ready` separately.
- Worktrees need `git submodule update --init`, `ANDROID_HOME=~/Android/Sdk` and local.properties. `nonslop slice new` parses parentheses in Scope lines as paths.
- `gradle build` does not regenerate docs/reports: run `:engine-sim:archetypeReport :engine-sim:simReport`. The archetype report records the data commit and species table: every data pin changes it.
- Builders can loop re-sending their report after DONE: once pushed and clean, TaskStop them. A builder's worktree guard can refuse git commands in another builder's worktree; a resuming builder checks out the branch in its own worktree and pushes with `git push origin HEAD:<branch>`. A resuming builder whose branch is still checked out in a dead builder's worktree works on `<branch>-2` and pushes `HEAD:<branch>`; its done-check then says "no pull request": a false positive, verify the remote branch instead.
- Name rows inherit archetype cold fields: a frost-tender plant must not map to a hardy archetype. Data worktrees of names-batch-5/6 hold staged name rows never pushed (acer-palmatum, hatiora, abutilon, amelanchier, lonicera, plectranthus, citrus-aurantiifolia, edits to a few others): check whether they were dropped on purpose before removing.
- App tests depend on fixture plants being due on a given day: an engine change can fail them; change test inputs, never assertions, and re-record only the goldens whose numbers changed.
- Screenshot harnesses must wrap content in Surface(color = ground) or text without an explicit colour renders black (PR #154).
- The owner has limited usage: one slice at a time; builders that hit the usage limit are resumed after the reset, not re-dispatched.
