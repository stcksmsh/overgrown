# State

Handover for the next coordinator. Read this, then run `nonslop status` in BOTH repos. The brief is `docs/BRIEF.md` (gates: section 10). `docs/DESIGN.md` is the UI spec; `docs/DECISIONS.md` records every choice and its reason. The advisor's answers (`docs/reports/advisor-status.md`) were accepted by the owner; they are summarised under Decisions below.

## Repositories and process

- `stcksmsh/overgrown` (public, GPL-3.0-only): app, engine, weather, storage. Local `/secondary/Programming/Github/Overgrown` (its main checkout is a stale detached HEAD: the session-start hook reads that STATE.md, so coordinators read `git show origin/main:docs/STATE.md`; build in worktrees from origin/main). Submodule `overgrown-data` pinned at `018582c` (PR #115).
- `stcksmsh/overgrown-data` (private, AGPL-3.0-only): 12 reviewed archetypes; species basil, boxwood, lemon tree, impatiens, Lawson cypress, snake plant, tomato, pepper (Capsicum annuum, sweet and chilli), rosemary, English lavender reviewed; name table `names/` (D17) with 286 name files; data main 018582c (#32 four species, data D21; #31 min_temp_c rosemary group -3.8, leafy herb -1.1, data D20; #30 en names for 42 rows; #28 format: rows may share a common name with a `tell_apart` hint, extension pages as name sources; #29 "money tree" on Pachira and Crassula with hints, "asparagus fern"). Plant queue `queue.md`; skills `.claude/skills/next-entry` (one batch, max 5, one runner) and `.claude/skills/data-review` (fresh reviewer). Data PRs: the owner merges them in the browser (he works over Remote Control, where `!` lines arrive as text and do not run): give him the PR URL and "Create a merge commit".
- CI: runs on pushes to main, `v*` tags and manual dispatch only (D50); the double build of the foss release APK was made reproducible by an R8 keep rule (D61), green at 606cbd0. PRs have no CI: the local full test command is the PR gate (`.nonslop.toml allow_no_ci = true`). Agents cannot edit CI config (slopstop gate): the owner applies such changes by merging.
- Merging app PRs: the coordinator merges after `nonslop slice verify` passes at the head, a fresh review (clean/minor) is recorded at that head, the branch contains main, and the coordinator's OWN full test run with `--rerun-tasks` at the head is green. Builders' "passed" is not proof.
- Review rule: delegated (agent) review is recorded as `reviewed_by: agent (delegated by owner, <date>)`. Toxicity other than `unknown` always needs two references and the owner's own review.
- Builders put decision text in the PR body ("Decision entry"); the coordinator appends it to DECISIONS after merge, so parallel slices never share DECISIONS.md.
- Scratch: every brief must say "delete only a new folder you created under .claude/tmp/". One builder deleted the coordinator's whole scratch folder once.
- Test APKs: `:app:assembleFossBeta` from a worktree at origin/main, send `app/build/outputs/apk/foss/beta/app-foss-beta.apk` with SendUserFile; never ask the owner to uninstall.

## Done (this round)

Session 1 Dec: app #113 TodayTest flake fixed. Data #32 (tomato, pepper, rosemary, English lavender; chilli skipped, its name stays on the Capsicum genus row; data D21); app #115 pins 018582c (D93). App #116 (D92): cold spells notify every evening at local sunset (engine Solar sunrise/sunset), a morning "back out" nudge at sunrise + 2 h on days with forecast max > 0 °C; owner chose automatic times, no setting; Done/Dismiss on a cold notification covers that night only, Done on the in-app card ends the spell, card Dismiss per D35; heat/rain/wind alerts also moved from 18:00 to sunset. Earlier rounds: see git history of this file. App #118 (D94, text in the PR body, NOT yet in DECISIONS.md): root-freeze caution with any pot under SMALL_POT_LITRES says "Bring <plants> in for the night, or at least against a wall." Last APK sent: a7e7685.

## In flight

Stopped at session end 1 Dec to save usage; continue, do not redo:
- App `claude/away-1` (brief `.claude/tmp/c25/briefs/away-1.md`): 13 uncommitted files in `.claude/worktrees/agent-a791e579a70e10466`, nothing pushed. Send a builder to that worktree's branch to finish (owner rejected a dates form: "Not in dates, quicker/nicer"; variants A chips / B nights stepper as captures for him to pick). Later slices: evening-before checklist (water / bring in), catch-up on return.
- Data `claude/entries-geranium` (brief `.claude/tmp/c25/briefs/entries-geranium.md`): drafts commit ef1f2c8 pushed, no PR yet; species files/queue/DECISIONS may be unfinished. Resume a builder on that branch, then data-review, marking, CI, owner merges, app pin.

## Next, in order

1. Add D94 (PR #118 body) to docs/DECISIONS.md in the next handover slice.
2. Data docs slice: record that D20's rosemary -3.8 stays (decided 1 Dec): the UW-Madison/Illinois/Penn State "bring in before first frost" quotes are overwinter-indoors advice for cold-winter regions with no figure; Arkansas's potted "below 25 degrees" is the only figure for a pot left outside. Same slice: D17/PIPELINE WFO-synonym tie, P171 genus names, "unless clearly meant", ancestor/descendant rule.
3. First dose for an unlearned plant: needs a before/after weighing at a normal watering (owner), then decide whether to lower the first dose.
4. Owner judges #97 answer words.
5. outdoor-hardy-flowering-shrub min_temp_c still null (no D4-cleared source).
6. Polish backlog `.claude/tmp/fffc12d9/polish-backlog.md` (many early items are already fixed on main: check before slicing; new: PR #116 afterToday test gap, data #32 duplicate name rows, root-freeze caution title says "Frost").

## Waiting on the owner

- Test the APK at a7e7685 (adds the small-pot line) and 00a5fbc's checks: on a cold evening a "Tonight about −N °C" notification near sunset, a morning "Above freezing today" nudge; Done on a notification keeps the next night's; search "tomato", "rosemary", "English lavender", "sweet pepper". Older checks from 836433c: pot step hides the height hint once a height is typed; a rosemary/thyme/parsley-type plant outdoors gets a cold alert below -3.8 / -1.1 °C. From 8a0d9fa: search "ponytail palm", "sweet alyssum", "smokebush". From 83c7d92: a plant with no species shows the finger hint and "Top 2–3 cm dry", "Dry deeper down", "Dry all the way down". Also from ce2bb72: plants survive the Room v5 update (Boris kept), light now per plant (place editor has none; wizard/edit have it), "What it needs" block and warnings; edit the pachira and pick "money tree" (Pachira aquatica). Earlier 259f26d checks: soil answers per plant (snake plant, asparagus fern, money tree), no repeat ask after an answer, search "money tree" and "asparagus fern". Older checks from 372c199: tap any alert card or notification, the "What to do" page opens; plant screen "How to weigh" link and weight changes; Boris kept; pot edit re-arms repot advice; delete a history entry and leave at once (stays deleted); Watered then Back (event kept, reminder updated); search "wild thyme", "lilac".
- Optional CI changes: upload both APKs and mapping.txt when the double-build compare fails (snippet in the PR #63 body); run `:engine-sim:archetypeReport` in the "Simulation report is current" step.
- Boris: inside from 1 Dec (-7 °C) until the owner is back Monday 7 Dec (away Fri-Mon, unheated flat, by the window, not touching glass); water Friday morning indoors with before/after-1h weighing (also the app's full mark). Agreed 30 Nov: on evenings with a forecast low of -4 °C or colder he comes inside for the night to a cool spot, out by day; not indoors long term. A winter spot is being checked (details in coordinator memory). Several days below 0 °C even at midday: change the plan. Weigh daily; readings only in coordinator memory. At the next real watering weigh before and an hour after. Boris: *Chamaecyparis lawsoniana* in a black 0.5 L nursery pot inside a ceramic outer pot, covered balcony, Belgrade. Watering point 50 % (D25). Repot in spring.
- Before release: trademark, lawyer, developer verification, signing key, contact address, privacy policy, Open-Meteo letter, repo visibility, Boris art. Re-enable PR CI before the first beta to others.

## Decisions (do not re-argue)

Earlier owner answers A–E, W1–W2, P1–P2, S1–S3, gauge A, Today look: see D31–D45. Advisor answers (owner-accepted): keep interval likelihood (D18); keep engine constants and their AHDB/UMass/UF citations as PRIORs, add an open source for -5 °C when found; Open-Meteo per-address default; winter floor stays "dry"; Chamaecyparis pot keeps dry_top_part and 50 %; FixtureTest table is BRIEF section 11; reviewed_by names the agent; species overrides as normal drafts. Boris: default voice, hard rules 1/2/6/7, approved sample lines in the advisor report are the reference for rule 6, no image until the owner's art.

This round: pot history option A (D65). Name table option A (data D17): separate `names/` rows, no care data, picking one stores only the archetype (app D67). Data `.nonslop.toml` line 35: the agent marks reviewed after a fresh data-review; toxicity other than `unknown` stays owner-only.

## Hard-won facts

- The merge guard looks the PR up from the current directory: run `gh pr merge` with `-R stcksmsh/overgrown` from the app checkout, never from overgrown-data, and as a single command (not inside a compound one).
- Worktrees need `git submodule update --init`, `ANDROID_HOME=~/Android/Sdk` and a copy of `local.properties`. Worktrees with the submodule need `--force` to remove; leave them.
- `nonslop slice new` parses parentheses in Scope lines as paths: keep Scope lines to plain comma-separated paths.
- Robolectric: wait with `compose.waitUntil`, never sleeps.
- Full test runs fail intermittently under heavy parallel load: re-run once before blaming the PR.
- Builders can report edits that never landed (PR #77): check the diff yourself before trusting a report.
- Name rows inherit archetype cold fields: a frost-tender plant must not map to a hardy archetype (lemongrass). Other name-row must-fixes: unplaced WFO id (P7715 must equal the accepted wfo_id), names from a group item without a quoted P171/P225 tie, WFO placing the plant people mean in another genus (schefflera, hatiora), trees or climbers on the shrub archetype, Wikidata P225 vs WFO name disagreement, names Wikidata also gives an unrelated plant, unless this plant is clearly what growers here mean (genus/family or species-within-genus overlaps get a note only).
- Data builders can loop re-sending their report after DONE: once pushed and clean, TaskStop them. Dispatch each builder from its own repo's root (cd first): the worktree is made from the coordinator's current directory.
- `gradle build` does not regenerate docs/reports/archetype-test.md: pin slices run `:engine-sim:archetypeReport :engine-sim:simReport`.
- A DIRTY worktree with no PR is not proof of a dead builder: check ListAgents before committing in it or dispatching onto it (30 Nov a live builder was taken for dead). A worktree-isolated builder cannot reach another worktree; hand over work by pushing the branch.
