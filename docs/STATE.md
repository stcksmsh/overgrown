# State

Handover for the next coordinator. Read this, then run `nonslop status` in BOTH repos. The brief is `docs/BRIEF.md` (gates: section 10, fixtures: section 11). `docs/DESIGN.md` is the UI spec; `docs/DECISIONS.md` records every choice and its reason.

## Repositories and process

- `stcksmsh/overgrown` (public, GPL-3.0-only): app, engine, weather, storage. Local `/secondary/Programming/Github/Overgrown` (detached HEAD: build in worktrees from origin/main). Submodule `overgrown-data` pinned at 7b10e9c (#255).
- `stcksmsh/overgrown-data` (private, AGPL-3.0-only): reviewed archetypes, species and name rows. Toxicity is never delegated (data D14): only the owner approves a value other than unknown. Skills `.claude/skills/next-entry` and `.claude/skills/data-review`. The owner merges data PRs in the browser ("Create a merge commit").
- CI runs on pushes to main, `v*` tags and manual dispatch only (D50). PRs have no CI: the local full test command is the PR gate (`allow_no_ci = true`).
- Merging app PRs: the coordinator merges after `nonslop slice verify` passes at the head, a fresh review (clean or minor) is recorded at that head, the branch contains main, and a full build of the head passed. Read the test-result XML in the builder's worktree as evidence.
- Builders append their own D entry to DECISIONS; the brief names the number.
- Test APKs: `./gradlew --no-daemon :app:assembleFossBeta` from a worktree at origin/main; send `app/build/outputs/apk/foss/beta/app-foss-beta.apk`; never ask the owner to uninstall.
- Everything local (owner, 17 Dec: "everything local, no cloud anywhere"; budget): the coordinator, builders and reviewers run on the laptop. No cloud sessions, no Duet. The laptop is shared with other coordinators: keep 10+ GB RAM free.
- Branches: every slice gets a fresh `claude/<slice>` branch from origin/main (owner: "Yes, branch per slice"). The coordinator squash-merges with an explicit title and message.
- Builds: every Gradle call goes through `nonslop heavy -- ./gradlew ...`, which admits it by free memory. `.claude/tmp/runner/build-pr.sh <N>` is the older per-PR runner.
- When the merge check refuses a finding the owner accepted (for example a lint settings change he approved), hand the owner a ready `gh pr merge <N> -R stcksmsh/overgrown --squash --admin` command and he merges.
- Commits: subject at most 72 characters, every commit has a body, no Claude attribution anywhere (no Co-Authored-By, no "Generated with").
- MEMORY LIMIT: one full build uses 12-14 GB on a 30 GB machine. Every Gradle command gets `-Dorg.gradle.workers.max=4 -Pkotlin.compiler.execution.strategy=in-process`; never `./gradlew --stop`, as other builds share the machine; reviewers read code only.

## Done (this round)

The PRs merged up to #255 and DECISIONS (D107-D166) hold the details; #174 (parked) and #202 (strip attribution, workflow file, waits on the owner) are still open. 21 Dec: #251 and #254 Back home (D164), #253 one weighing form (D165), #255 owner-approved pet toxicity (D166). Beta APK 95fec16 sent to the owner.

## Translations

- The owner set up the Hosted Weblate project "Overgrown" with component discovery as `docs/TRANSLATING.md` says.
- Weblate opens PRs from branch `weblate`; each gets a review and a laptop build like any slice.
- Unverified: whether the Libre plan covers this project (the owner's Libre approval was for Aegis). Check before the trial ends.

## In flight

- Engine investigation (no branch): why indoor plants are asked early. Private inputs and report in `.claude/tmp/c36/replay/` (laptop only, never committed).
- #174 engine-drain-evap PARKED at 2325e22 (PR open, record closed): the gate passes, but prompts equal main by construction. The lateness is the wet-pot use rate inside the bucket, not water above full. Worktree `agent-a59415db4e951acbc` holds local leftovers.

## Next, in order

Owner 20 Dec: work autonomously as long as possible; app fully polished; only engine-tuning data points left missing. Done since: all Boris poses and wiring (#223, #226-#228, #233), polish audit (#238-#245), seasonal light (#212, #217), spring learning (#220, #221), pot capacity (#218), away and Back home (#210, #225, #251). Details are in the PRs and D134-D165. 

- Engine learning: a generic "Dry" before the first watering pushes K too far; one BONE_DRY finger answer empties the estimate although the finger feels only the top of the pot; "OK" at bone dry; wet-pot use rate (#174); the small-pot dry-fraction gap (EVENLY_MOIST dry point); the cold-side warmth slope is a PRIOR. Idea from the owner (18 Dec): a per-plant safe margin in days of slack, not a fixed k. A slice follows from the investigation's report.
- q-engine-defaults (question audit): `inNurseryPot`, `rootBound` and `meanRelativeHumidityPct` are declared but never read; `LIGHT_LOW_MIN_LUX` is unused; `FROST_HOLD_MIN_C` is 1.0 while `FROST_ALERT_C` is 2.0; no input-sensitivity test. Also check what is left of q-soil-scale after #222. List in `.claude/tmp/c31/question-audit.md` (laptop).
- WFO matching returned 403 on 21 Dec, so name rows for hardy perennials are blocked. Heather has a name row but no species entry, for lack of a second care publisher (data D25). The archetype itself is reachable through the "Hosta or daylily" look (#235). Retry; never fill ids from memory.
- Small minors: #254: D164 point 7 says "waited plant" where the code opens Back home for any due plant, `runBack` reads `confirmed()` before `waiting()` and outside POSTED_LOCK (narrow race with "I'm back"), no test for a feed or repot reminder when the hold expires unconfirmed; event_back_out(_boris) still say "or be uncovered"; New spot form still asks "the spot"; save-then-broughtIn is not atomic; hop: lastAsked is not cleared on a day change; "Later…" chip stays tappable; RanOutScreenshotTest does not scale the dialog; #250 temp file not deleted in finally; #182: no Garden test that outlook sets `strong`, stripFrost derives its word from the event string.
- Growth prompt is a 1.0 item (D115). "Send feedback" waits on the owner's contact address. Website animation v2 is live; the `claude/website-*` branches have no PR on purpose.

The owner's order (D114, D116). Each PR: laptop build (re-record goldens via the `laptop-record` label), fresh review, then merge.

3. Data: ten of the eleven D114 species and the hardy perennial archetype shipped (#234, #235); heather is open. V1 species-coverage research pass, no build, can run alongside (D116).
4. Launch: Play closed test, then Play and F-Droid production (planner item 8, D114, D115).
5. Evenly-moist indoor use: a fern-type pot is under-predicted about 3x when wet; wait for more weighings.
6. The old items. Data docs: D20 rosemary -3.8 stays; D17/PIPELINE WFO-synonym tie, P171 genus names. outdoor-hardy-flowering-shrub min_temp_c still null. Pelargonium 55 F line is generic (data D22). Polish backlog `.claude/tmp/c26/backlog-open.md`. Owner report 4: a walk-through of add-plant and the daily check-in with captures.

## Waiting on the owner

- `nonslop clean --apply` can't remove worktrees holding the submodule: needs nonslop support.
- Owner tasks from the planner: the calibration measurements agreed with the owner (list kept privately).
- Optional CI changes (PR #63 body snippet; archetypeReport in the report step). Before release: trademark, lawyer, developer verification, signing key, contact address, privacy policy, Open-Meteo letter, repo visibility. Re-enable PR CI before the first beta to others.

## Decisions (do not re-argue)
Owner 19 Dec, seasonal light (#212 doc section 8): Q1 ask "Which way does the window face?" N/E/S/W/Not sure (owner also asked "can we also use satellite?": coordinator answer = phone compass to fill the direction, plus a later sim-checked slice scaling indoor light by the day's measured sunshine from the weather already fetched; no satellite map service). Q2 Not sure = least harm = average of the four directions. Q3 back-of-room plants use the same direction (least harm).
Owner 19 Dec on the pending list: seasonal light must follow the spot: orientation/spot sets how much the light swings over the year, and the engine should learn how much light a plant really gets (replaces plain option B; owner agreed 19 Dec: research slice for sourced swing per window direction, then engine + sim check, optional window direction N/E/S/W/Not sure per spot). Porous -> stored value "Unglazed terracotta" with migration. Light warning in the wizard only after the question is seen. Add warmth "Very cold" (~10 C) only, no "Hot". Greenhouse/porch place: after V1. Away mode: allow longer than 14 days and a later start, days past the 10-day forecast use typical weather with a note. Cold alert: drop "or cover"; a Covered action is post-V1. Light: the plant's own setting only, hide the place light. Bring-in: the place editor can change a spot's light. Warmth chips: stay stacked. "Water about 300 ml" after "Surface drying" for an evenly-moist plant stays (care-data delegation).
Boris art: trace the existing Boris, simple animations only, never a new character. Owner wish beyond D125: idle and transition animations, Boris shivering in cold and damp in rain. 
Ask timing (D130): keep today's ask margin k = 1.0. In the sim, later asks do not make each answer teach more (sd of log K after 3/5/10 answers about 0.29/0.24/0.20 under every rule); they only space answers out. Expected information (ask at d = 0.7) gives 2-3x stress days; k = 0 doubles indoor stress. Answer noise caps what one answer can teach. Earlier: D31-D45 owner answers; advisor answers (D18 interval likelihood, engine constants as PRIORs with citations, Open-Meteo default, winter floor "dry", Chamaecyparis 50 %). Boris motion: blink and sway only in the real app with animations on, still elsewhere (D125). Pre-release, behaviour changes are fine: prefer the right fix over cautious patches. Weighings never become a customer feature. Answer bands follow D82; do not cap OK answers. Notifications allow three action buttons, so quick answers stay three. Large font sizes: fine as long as nothing is egregious; no app-wide revamp. Plant picture: round, everywhere a plant's glyph shows, one shared icon composable; no strip look. Before you go: a new tick of a line replaces its older stored tick, so untick deletes only the latest action (D100, option A). Pot height field: while focused and empty it stays empty; only on leaving it empty does the nearest shape refit (option A, PR #133). Monstera toxicity approved as drafted (D103). Engine calibration: the owner delegated the calls ("a functional engine is most important"); D107 reference 40, AWF unchanged; D108 stress threshold = dry fraction. Tune within published ranges; the owner's weighings choose where, never a fit to one pot.

## Hard-won facts

- `nonslop` can drop off PATH mid-session: call `~/.claude/plugins/cache/nonslop/nonslop/<version>/cli/nonslop`. Builds go through `nonslop heavy -- ./gradlew ...` (0.2.108 or later); builders never run `./gradlew --stop`.
- Every builder commit needs a body: `slice verify` rejects bare WIP commits (#246 and #248 had to be remade). The owner set three slices in flight, as a local-only config edit.
- `nonslop clean` cannot remove worktrees with the submodule: check status and upstream, then `git worktree remove --force`.
- Draft decision numbers in cloud PR bodies collide: match the numbers the merged code comments cite (`git grep 'D11[0-9]' -- '*.kt'`).
- Laptop full runs with `--rerun-tasks`: `MigrationTest` sometimes hits its 1 min runTest timeout under load; rerun with `--continue` and no `--rerun-tasks` (passed app tests stay UP-TO-DATE).
- App unit tests can hang (no output) when the foss and play test tasks run together; alone the suite takes 2 min. #172 adds a 25 min timeout and STARTED lines: read them to name the test.
- CI runs only on push to main and workflow_dispatch: dispatch it on a PR branch (`gh workflow run CI -R stcksmsh/overgrown --ref <branch>`) before merging, and after each merge watch the main run to the end (`gh run watch <id> --exit-status`). Run `gh pr merge -R stcksmsh/overgrown` from the app checkout as a single command; `gh pr ready` separately.
- Worktrees need `git submodule update --init`, `ANDROID_HOME=~/Android/Sdk` and local.properties. `nonslop slice new` parses parentheses in Scope lines as paths.
- `gradle build` does not regenerate docs/reports: run `:engine-sim:archetypeReport :engine-sim:simReport`. The archetype report records the data commit and species table: every data pin changes it.
- Builders can loop re-sending their report after DONE: once pushed and clean, TaskStop them. A builder's worktree guard can refuse git commands in another builder's worktree; a resuming builder checks out the branch in its own worktree and pushes with `git push origin HEAD:<branch>`. A resuming builder whose branch is still checked out in a dead builder's worktree works on `<branch>-2` and pushes `HEAD:<branch>`; its done-check then says "no pull request": a false positive, verify the remote branch instead.
- Name rows inherit archetype cold fields: a frost-tender plant must not map to a hardy archetype. Data worktrees of names-batch-5/6 hold staged name rows never pushed (acer-palmatum, hatiora, abutilon, amelanchier, lonicera, plectranthus, citrus-aurantiifolia, edits to a few others): check whether they were dropped on purpose before removing.
- App tests depend on fixture plants being due on a given day: an engine change can fail them; change test inputs, never assertions, and re-record only the goldens whose numbers changed.
- Screenshot harnesses must wrap content in Surface(color = ground) or text without an explicit colour renders black (PR #154).
- The owner has limited usage: at most three slices in flight, fewer when work overlaps; builders that hit the usage limit are resumed after the reset, not re-dispatched.
