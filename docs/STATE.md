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

App #143 D105 UI precepts recorded. #144 wall-clock NotificationsTest flake: the test helper `hoursAgo` gave yesterday evening's time just after local midnight; test-only fix plus a 00:xx variant (merged 359af37). #145 test that potWidthCm (14.0 and null) survives JSON and zip export/import (merged 6f99600). Main CI green after each. Last APK sent: 72b17d3.

## In flight

- claude/replay-key-today: builder deciding whether `today` belongs in the Welcome back replay cache key (PR #140 minor; brief `.claude/tmp/c27/briefs/replay-key-today.md`). On its report: verify, review, own full run, merge; D106 from the PR body if production changes.

## Next, in order

1. Indoor calibration, waits for the owner's pachira check on Monday 7 Dec (light class) and more weighings: the indoor model over-predicts a 1.5 L HIGH-light pot about 7x (241 vs 33 ml/day); a fern fits (28 vs 27). A fit needs the BRIEF section 11 indoor fixture (73 ml/day at the reference, UF/IFAS pothos) moved to about 31 ml, a flatter canopy term and a flatter light term above the reference: an owner decision on real data. Brief draft `.claude/tmp/c25/briefs/indoor-calibration.md`. Weighings are an internal calibration tool only: the engine never reads weights.
2. Data docs: D20 rosemary -3.8 stays (reason in the old STATE); D17/PIPELINE WFO-synonym tie, P171 genus names.
3. outdoor-hardy-flowering-shrub min_temp_c still null. Pelargonium archetype question: 55 F move-indoors line is generic (data D22).
4. Polish backlog, checked against main 2026-12-04: open items in `.claude/tmp/c26/backlog-open.md` (the older `.claude/tmp/fffc12d9/polish-backlog.md` is mostly done). App: WizardTest split (1507 lines, groups listed in the file). Root-freeze "Frost" notification title: asked the owner 2026-12-08 whether to change it (wording, his call).
5. Owner report 4 (2026-11-29) still open: a coordinator walk-through of add-plant and the daily check-in with captures.

## Waiting on the owner

- Test the APK at 72b17d3: a monstera's plant screen shows humans toxic. The checks for 60eef70 still apply: Welcome back card and its return-morning notification, pot step heights, "Before you go", plant picture.
- Pachira light class (HIGH vs MEDIUM): the owner checks on Monday 7 Dec when home.
- Pachira: yellow dots and crumbly leaves; photo of a leaf underside to tell spider mites from cold glass.
- Root-freeze notification title "Frost Mon-Wed: Boris": keep, or word it for roots (variants as captures if he wants a change).
- Optional CI changes (PR #63 body snippet; archetypeReport in the report step).
- Before release: trademark, lawyer, developer verification, signing key, contact address, privacy policy, Open-Meteo letter, repo visibility, Boris art. Re-enable PR CI before the first beta to others.

## Decisions (do not re-argue)

Earlier: D31-D45 owner answers; advisor answers (D18 interval likelihood, engine constants as PRIORs with citations, Open-Meteo default, winter floor "dry", Chamaecyparis 50 %). Pre-release, behaviour changes are fine: prefer the right fix over cautious patches. Weighings never become a customer feature. Answer bands follow D82; do not cap OK answers. Notifications allow three action buttons, so quick answers stay three. Large font sizes: fine as long as nothing is egregious; no app-wide revamp. Plant picture: round, everywhere a plant's glyph shows, one shared icon composable; no strip look. Before you go: a new tick of a line replaces its older stored tick, so untick deletes only the latest action (D100, option A). Pot height field: while focused and empty it stays empty; only on leaving it empty does the nearest shape refit (option A, PR #133). Monstera toxicity approved as drafted (D103).

## Hard-won facts

- PRs have no CI, so main can go red unseen: after each merge, watch the main run to the end (`gh run watch <id> --exit-status`).
- Run `gh pr merge` with `-R stcksmsh/overgrown` from the app checkout, as a single command; `gh pr ready` separately.
- Worktrees need `git submodule update --init`, `ANDROID_HOME=~/Android/Sdk` and local.properties.
- `nonslop slice new` parses parentheses in Scope lines as paths.
- `gradle build` does not regenerate docs/reports: run `:engine-sim:archetypeReport :engine-sim:simReport`.
- Builders can loop re-sending their report after DONE: once pushed and clean, TaskStop them.
- A builder's worktree guard can refuse git commands in another builder's worktree; a resuming builder checks out the branch in its own worktree and pushes with `git push origin HEAD:<branch>`.
- The archetype report records the data commit and species table: every data pin changes it.
- Data worktrees of names-batch-5/6 hold staged name rows never pushed (acer-palmatum, hatiora, abutilon, amelanchier, lonicera, plectranthus, citrus-aurantiifolia, edits to a few others): check whether they were dropped on purpose before removing.
- Name rows inherit archetype cold fields: a frost-tender plant must not map to a hardy archetype.
- A resuming builder whose branch is still checked out in a dead builder's worktree works on `<branch>-2` and pushes `HEAD:<branch>`; its done-check then says "no pull request": a false positive, verify the remote branch instead.
