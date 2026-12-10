# State

Handover for the next coordinator. Read this, then run `nonslop status` in BOTH repos. The brief is `docs/BRIEF.md` (gates: section 10, fixtures: section 11). `docs/DESIGN.md` is the UI spec; `docs/DECISIONS.md` records every choice and its reason.

## Repositories and process

- `stcksmsh/overgrown` (public, GPL-3.0-only): app, engine, weather, storage. Local `/secondary/Programming/Github/Overgrown` (main checkout is a stale detached HEAD: read `git show origin/main:docs/STATE.md`; build in worktrees from origin/main). Submodule `overgrown-data` pinned at `a671f8b` (PR #139).
- `stcksmsh/overgrown-data` (private, AGPL-3.0-only): 12 reviewed archetypes; 15 reviewed species (basil, boxwood, lemon tree, impatiens, Lawson cypress, snake plant, tomato, pepper, rosemary, English lavender, geranium/Pelargonium, petunia, parsley, mint/Mentha, monstera); monstera toxicity reviewed by the owner (D103: humans toxic, other categories unknown). 286 name files. Skills `.claude/skills/next-entry` and `.claude/skills/data-review`. The owner merges data PRs in the browser ("Create a merge commit").
- CI runs on pushes to main, `v*` tags and manual dispatch only (D50). PRs have no CI: the local full test command is the PR gate (`allow_no_ci = true`).
- Merging app PRs: the coordinator merges after `nonslop slice verify` passes at the head, a fresh review (clean/minor) is recorded at that head, the branch contains main, and the coordinator's OWN full run with `--rerun-tasks` at the head is green.
- Builders put decision text in the PR body; the coordinator appends it to DECISIONS after merge.
- Test APKs: `./gradlew --no-daemon :app:assembleFossBeta` from a worktree at origin/main; send `app/build/outputs/apk/foss/beta/app-foss-beta.apk`; never ask the owner to uninstall.
- MEMORY LIMIT: one full build uses 12-14 GB on a 30 GB machine. One builder at a time; every gradle command gets `-Dorg.gradle.workers.max=4 -Pkotlin.compiler.execution.strategy=in-process`; `./gradlew --stop` after; the coordinator's own run only when no builder builds; reviewers read code only.

## Done (this round)

App #149 (D107, 3abc48d), #150 (D108, 70b84fb), #152 (D109), #153 (D110), #154 (D111), #156 (D112, d9582c0), #158 (D113, 817579a), #160 planner copy fixes (eba174e), #161 Warmth 4 (D114, 85a95ff; main CI green on rerun, flake in D116). Last APK sent: 85a95ff.

## In flight

- PR #162 `claude/bring-in-flow` (D115), worktree `.claude/worktrees/agent-a830a2ee7d1380137`. Review round 1 must-fix at 5db58e4: "safe" in `bring_in_explainer`, whole-number lows, D115 AlertHelpTest list, ROOT_FREEZE_CAUTION step order, 2.0x Warm box width. The [merge] table has no `coordinator = "auto"`: the owner merges.

## Next, in order

The owner's order (D114, D116).

1. Bring-in flow (PR #162), then per-context K (D116), folding in the #161 minor (Warmth temperatures to `Coefficients.kt`).
2. Flake slice: `WeighingEditTest.aCommaIsADecimalMark` and the `BeforeYouGoCardTest` hang (D116).
3. Surface-evaporation term (planner item 4, D114, done means in D116); revisit D112's halving afterwards.
4. Data, toxicity first (planner item 5, D114): hardy herbaceous perennial archetype and 11 species. V1 species-coverage research pass, no build, can run alongside (D116).
5. Wizard name matching and outdoor pick-by-look tiles (planner item 6, D114).
6. Boris: Today header and "Why?" sheets (planner item 7, D114, D115). Pose concept: `.claude/tmp/c29/boris-ref/` (local only, not shippable art).
7. Launch: Play closed test, then Play and F-Droid production (planner item 8, D114).
8. Evenly-moist indoor use: a fern-type pot is under-predicted about 3x when wet; wait for more weighings. Cleanups from the #158 review: stale rewettingShare comment in engine-sim Truth.kt (~line 81), a debug println in IndoorTruthTest.
9. The old items. Data docs: D20 rosemary -3.8 stays; D17/PIPELINE WFO-synonym tie, P171 genus names. outdoor-hardy-flowering-shrub min_temp_c still null. Pelargonium 55 F line is generic (data D22). Polish backlog `.claude/tmp/c26/backlog-open.md`. WizardTest split. Owner report 4 (2026-11-29): a walk-through of add-plant and the daily check-in with captures.

## Waiting on the owner

- Merge PR #162 once it is merge-ready (status in the PR).
- Bring-in spot light: let the place editor change a spot's light, "add" (recommended) or "leave" (D115 open item). Warmth chips stacked one per row: "ok" or "one row" (captures in PR #161).
- Disk: 19 finished worktrees (3.0G, merged or closed PRs) hold the overgrown-data submodule, so `nonslop clean --apply` cannot remove them; removing needs `git submodule deinit` or `git worktree remove --force` in each: allow one, or keep them. `.claude/worktrees/agent-` + a12c62ea69506dcb5 (#160), a32b39e1013e2393d (#133), a3ee7e300b7c34477 (#139), a401af2f219ce9586 (#140), a4487790946776518 (#121), a5f21ad18e0491c9e (#124), a791e579a70e10466 (#120), a8ef3a5f34e77f4d9 (#128), a8f339ca60ffce887 (#157), a9c11d435149413e7 (#138), a9ed0aa895928f9ba (#136), aa0d0242f31f46f0f (#147), aabba486a40ee1ab6 (#122 closed), ab55f127110007f2d (#130), ac3d2295465c19bca (#158), ad0c600d1db48d303 (#161), ad0db71843204a62f (#145), af4d6a739a9575217 (#125), af97fa49e66de4cd0 (#116). Keep agent-a02fc0b427d3e87e8 (dirty) and agent-ab72df36849cd2fed (unpushed) unless he says delete; spare agent-a5a60b555899aeeb9 (no edits) can go.
- Test the APK at 85a95ff (Warmth 4 and everything since d9582c0). Pachira: photo of a leaf underside (spider mites or cold glass). Root-freeze title "Frost Mon-Wed: Boris": keep or reword.
- Owner tasks from the planner: bare-pot control, cling film on the fern for one cycle, daily weighing before and 1 h after watering, room min/max, a log of Boris's indoor days; from March paired pots and a rain-gauge cup.
- Optional CI changes (PR #63 body snippet; archetypeReport in the report step). Before release: trademark, lawyer, developer verification, signing key, contact address, privacy policy, Open-Meteo letter, repo visibility, Boris art. Re-enable PR CI before the first beta to others.

## Decisions (do not re-argue)

Earlier: D31-D45 owner answers; advisor answers (D18 interval likelihood, engine constants as PRIORs with citations, Open-Meteo default, winter floor "dry", Chamaecyparis 50 %). Pre-release, behaviour changes are fine: prefer the right fix over cautious patches. Weighings never become a customer feature. Answer bands follow D82; do not cap OK answers. Notifications allow three action buttons, so quick answers stay three. Large font sizes: fine as long as nothing is egregious; no app-wide revamp. Plant picture: round, everywhere a plant's glyph shows, one shared icon composable; no strip look. Before you go: a new tick of a line replaces its older stored tick, so untick deletes only the latest action (D100, option A). Pot height field: while focused and empty it stays empty; only on leaving it empty does the nearest shape refit (option A, PR #133). Monstera toxicity approved as drafted (D103). Engine calibration: the owner delegated the calls ("a functional engine is most important"); D107 reference 40, AWF unchanged; D108 stress threshold = dry fraction. Tune within published ranges; the owner's weighings choose where, never a fit to one pot.

## Hard-won facts

- PRs have no CI, so main can go red unseen: after each merge, watch the main run to the end (`gh run watch <id> --exit-status`).
- Run `gh pr merge` with `-R stcksmsh/overgrown` from the app checkout, as a single command; `gh pr ready` separately.
- Worktrees need `git submodule update --init`, `ANDROID_HOME=~/Android/Sdk` and local.properties. `nonslop slice new` parses parentheses in Scope lines as paths.
- `gradle build` does not regenerate docs/reports: run `:engine-sim:archetypeReport :engine-sim:simReport`. The archetype report records the data commit and species table: every data pin changes it.
- Builders can loop re-sending their report after DONE: once pushed and clean, TaskStop them. A builder's worktree guard can refuse git commands in another builder's worktree; a resuming builder checks out the branch in its own worktree and pushes with `git push origin HEAD:<branch>`. A resuming builder whose branch is still checked out in a dead builder's worktree works on `<branch>-2` and pushes `HEAD:<branch>`; its done-check then says "no pull request": a false positive, verify the remote branch instead.
- Name rows inherit archetype cold fields: a frost-tender plant must not map to a hardy archetype. Data worktrees of names-batch-5/6 hold staged name rows never pushed (acer-palmatum, hatiora, abutilon, amelanchier, lonicera, plectranthus, citrus-aurantiifolia, edits to a few others): check whether they were dropped on purpose before removing.
- App tests depend on fixture plants being due on a given day: an engine change can fail them; change test inputs, never assertions, and re-record only the goldens whose numbers changed.
- Screenshot harnesses must wrap content in Surface(color = ground) or text without an explicit colour renders black (PR #154).
- The owner has limited usage: one slice at a time; builders that hit the usage limit are resumed after the reset, not re-dispatched.
