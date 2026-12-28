# Verification ledger

What is currently claimed about this application, at what level of evidence,
and what remains unverified. Kept because a claim's verification level turned
out to matter as much as the claim: three fixes in one development session
were reported as done and then falsified by the project manager's testing —
each a mechanism verified without verifying the path to it.

Levels:

- **OBSERVED** — executed against the artefact; output on record.
- **TESTED** — automated test exists *and has been shown able to fail*
  (`bb mutate`, or a witnessed failure during development).
- **DERIVED** — concluded from reading source or bytecode; not executed.
- **PENDING-USER** — only verifiable on a real display/keyboard; steps given.

Nothing may be reported as *done* unless OBSERVED or TESTED. The falsification
record at the bottom is a metric, not a confession box: it says where claims
from this project's own development proved unreliable, so a reader can weight
the rest accordingly.

## Active claims — build `2f9c995` (v2.2.0 candidate)

| Claim | Level | Evidence |
|---|---|---|
| Splitting is byte-faithful; concatenating output reproduces input | TESTED | `samples_test/every-sample-splits-and-rejoins-byte-for-byte`; scanner mutations caught |
| Nothing on disk is overwritten without consent | TESTED | collision tests + API `nothing-already-on-disk-is-replaced`; mutation caught |
| API refuses without token; input modes enforced; loopback only | OBSERVED + TESTED | live smoke on real socket (401/400/202/404 on record); 5 API mutations caught |
| Installer bundles locale data; packaged binary starts | OBSERVED | build inspects its own image and launches it; `It starts: CSV Cleaver 2.2.0 (33ce16b)` — the 2026-09-05 smoke build of this branch, whose parenthetical is the pre-bump parent because the version bump was still uncommitted when it built |
| macOS icon centred | OBSERVED | margins L49 R49 T49 B49 read from shipped icns bytes; generator refuses asymmetry |
| Get Info shows canonical copyright | OBSERVED | `plutil -extract NSHumanReadableCopyright` on the built app; re-run on the 2.2.0 smoke image, 2026-09-05: `Copyright © 2026 Andrew David Nimmo` |
| One file dialog at a time; stale scans discarded | TESTED | claim-guard + scan-epoch tests; 3 mutations caught. Dialog modality itself is platform behaviour: PENDING-USER below |
| Dialog cards never outgrow the window | TESTED | layout-bounds fx test at 420×320; mutation caught. The earlier version of this test measured the drop-shadow and was discarded |
| Single-line dialog titles cannot clip ink | TESTED for shape, **PENDING-USER for the pixels** | titles are Text nodes, which do not clip by construction; the two prior padding fixes were falsified on a Retina display, so this one is not "done" until seen there |
| Alt/Option + About reveals hidden languages | TESTED for wiring, **PENDING-USER for the keystroke** | real KeyEvent driven through the real scene; the focus path from a physical key press cannot be exercised headless |
| Session survives ⌘Q / Glass Quit / kill | TESTED for mechanism | geometry-tracking + shutdown-hook tests; the ⌘Q path itself on a live Mac is PENDING-USER |
| macOS app menu carries Quit (Glass's own) | DERIVED + user-observed | `MacApplication.installDefaultMenus` read from bytecode; the user reports Quit present |
| macOS app menu carries About, translated, opening the About overlay | OBSERVED + TESTED + **user-verified** | installed via the Objective-C runtime (JNA) after the public-API route was proven absent; the fx test reads the item's title back **from AppKit** and fires it through `performActionForItemAtIndex:` — AppKit's own click dispatch — asserting the overlay opens. Probe run on record: install → "About CSV Cleaver" → retitle "Acerca de CSV Cleaver" → perform → handler fired |
| A selected mode/theme pill cannot be switched off | TESTED (armed) + **user-verified** | the first guard consumed the press in a same-node handler, which cannot block a control's own behavior — its handler-level test passed while the running app still deselected. Now a capturing scene filter; the test fires the full press/release/click at the real pill and asserts both directions: no guard → deselects, guard → cannot. Live click PENDING-USER |
| Option-reveal of hidden languages lasts exactly one About | TESTED + **user-verified** | opening plainly or closing conceals; the command-line reveal is a separate session-long flag that concealing never touches; mutation caught |
| Eight visible languages complete; two hidden ones partial-by-design | TESTED | parity/plural/placeholder suites; egg-bundle contract test |
| Signing scaffolding inert and wired | OBSERVED + TESTED | unsigned `bb package` unchanged with the scaffolding in place; entitlements, script wiring and workflow steps pinned by test, two mutations caught. The *sufficiency* of the entitlements for notarisation is DERIVED until the first signed build — the JNA `disable-library-validation` need is the expected round-trip, stated in SIGNING.md |
| Raw default-locale text operations cannot enter `src/` or `dev/` (R85) | TESTED | `bb locale-lint` in CI and pinned by the suite — zero hits *and* ≥20 files scanned, because a lint over nothing reports clean; six mutations caught, including the lint quietly scanning nothing and losing a pattern |
| A Turkish machine keeps Italian: `--locale IT` and `--theme LIGHT` parse | TESTED | regressions force tr_TR around the call; mutations restoring the raw folds caught. Before the gate, both were live defects nothing exercised |
| The whole suite passes under tr_TR | OBSERVED | `bb test-tr` green locally and on the Linux CI leg on every run since the gate merged |
| The jackson-databind pin is load-bearing; at 2.22.4 since 2026-12-25 | OBSERVED | at 2.22.2 (2026-09-05): pin removed → `bb audit` refused the tree (all seven CVEs, exit 255); restored, bumped, scanned clean over 69 dependencies. Newest stable reitit (0.10.1) still resolves 2.21.1. On 2026-12-25 `bb sec`, on its first run, found GHSA-p6pp-m3f8-5c89 and GHSA-7hhh-6rmp-j9qf (both HIGH, both fixed in 2.22.3) on the jackson-core 2.22.2 that pin brought in; the NVD audit had reported neither. Raised to 2.22.4, the newest on the 2.22 line. Scans of scratch copies of `deps.edn` that day: pin removed → jackson-core 2.21.1, 3 advisories, exit status 1; pin at 2.22.4 → "Vulnerable dependencies found: 0", exit status 0. The released v2.2.0 carries 2.22.2 |
| The audit runs on the self-hosted runner and never for a fork PR | OBSERVED | push and scheduled runs green on the runner (first cron firing 2026-09-05); `audit.yml` has no `pull_request` trigger; fork-PR approval set to all outside collaborators. Nightly it was not, from 2026-11-08 to 2026-12-25 — see *The audit lapse* below |
| JavaFX 26.0.2 renders every screen as 25.0.4 did | OBSERVED | 18 of 20 `bb shots` byte-identical across the bump; the done screen differs by ~1% sub-pixel rasterisation, deterministic (26-vs-26 control render 0.00%); suites green on all three CI platforms |
| No button is narrower than its label needs | TESTED | layout invariant over five screens at the window's own size, in a shown window; mutation caught — after the test's first version was itself caught passing with the fix removed, and hardened with a deliberately deep fixture path |
| Every registered mutation caught | OBSERVED | full `bb mutate` sweep on the release-2.2.0 tree, 2026-09-05: 58 of 59 caught, the 59th reported STALE — its anchor was the very fold the locale gate migrated, which is the stale check working — re-anchored and caught individually the same day |
| Every action the workflows run is named by a full commit SHA, with its release in a comment on the same line | TESTED + OBSERVED | `workflows_test/every-action-is-pinned-by-commit-sha` reads every `uses:` line of every workflow in the folder. Written before the pins and seen to fail (30 failures, a failure for each line), green after; a mutation that puts the release action back on a tag is registered in `dev/mutations.edn`. On 2026-12-25 each SHA was read from the GitHub API as the commit its tag then named, and checked back from the release in its comment: 30 uses lines checked, 10 distinct pins, 0 pins whose version tag is a different commit. Not shown when this row was written: any workflow run with the pins |
| README.md and docs/*.md are checked for table structure, fences, heading levels, relative links and GitHub's own rendering, by `bb check` and by CI | TESTED + OBSERVED | `bb docs-check` (`dev/docs_check.clj`), ported on 2026-12-25 from a sibling project's check with one stated difference: an escaped pipe inside a code span is a literal pipe (GFM specification, example 200), not a cell break. `docs_check_test` holds each rule to the documentation rule and GFM's table syntax, and a mutation that switches each rule off is registered in `dev/mutations.edn`. Run over the documents as merged at `2f441a8`, the port and the sibling's own file printed the same lines, and both failed `docs/SECURITY.md` line 45, where an unescaped pipe in a code span cut the cell short on GitHub. That line is fixed in the same change, and the task then passed every document offline, through GitHub's renderer, and when started from a folder that is not the repository. Not shown when this row was written: the step running in CI |
| Every alias's dependencies are checked against GitHub's advisory database, by `bb check` and by CI on every pull request and push; a finding fails the build | TESTED + OBSERVED | `bb sec` (`dev/sec.clj`) runs clj-watson v6.2.0, named in `deps.edn` by release tag and full commit SHA, over every alias with the GitHub Advisory strategy and a failing exit on any finding. `sec_test` holds the command line, the token's sources, the failure when there is no token, the exit status passed on, the token kept out of the output, the form of the pin, the gate's dependency and the CI step; each has a mutation registered in `dev/mutations.edn`. OBSERVED 2026-12-25 on the branch: `bb sec` exit status 0, "Dependencies scanned: 80", "Vulnerable dependencies found: 0". The same task over a scratch copy with the pin back at 2.22.2: exit status 1, 2 advisories named. With no token variable and no GitHub CLI on the path: exit status 1, "NOT RUN". The token goes only to GitHub's GraphQL API (read in clj-watson's source at the pinned commit) |
| The window's other background work ends whatever it dies of: a clicked update check leaves "checking" with its failure text, and work nobody asked for (the look at the output folder, the update check at startup, the saving of settings) fails without a message (R36) | TESTED | each of them catches every `Throwable`. `updates_test/a-check-that-dies-of-an-error-still-answers` makes the fetch throw `OutOfMemoryError` and `StackOverflowError`, expects the check's error status and passes it through the state machine: a clicked check leaves "checking", a startup check leaves no trace. `app_test/a-look-at-the-output-folder-that-fails-says-nothing` makes the folder read throw those errors and an ordinary exception, and expects no event. `prefs_test/a-save-that-dies-of-an-error-fails-quietly` expects false and no file. Each was written first and seen to fail; a mutation for each catch is registered in `dev/mutations.edn`. Not shown: a real `Error` in any of them (the tests use stand-in work), and a real window |
| Background work that dies of a Java `Error` (out of memory, out of stack) ends with the generic message in the user's language, and the window leaves its waiting screen (R36) | TESTED + OBSERVED | the workers in `app.clj` catch every `Throwable`, and `friendly-message` gives an `Error` the generic key, never the runtime's own words. `app_test/work-that-dies-of-an-error-still-ends-with-a-message` gives each worker stand-in work that throws `OutOfMemoryError` and `StackOverflowError`, expects exactly one failure event with the generic key and passes it through the state machine; it was written first and seen to fail on the old code, and a mutation for each catch and for the `Error` rule is registered in `dev/mutations.edn`. OBSERVED 2026-12-25 with real files in child JVMs under `-Xmx256m` (a header cell that overflows the stack in the header check, and a line of 600000000 bytes with no break): on main's source 2 hostile files let a Throwable out of the worker and no event was dispatched; with this change 2 hostile files ended with a single scan-failed event carrying the generic key. Not shown: a real window; the HTTP service's direct survey calls |
| Every CI job keeps a dependency cache of its own: no job, in any workflow, saves under another job's key or looks for another job's cache | TESTED | `workflows_test/every-job-keeps-a-dependency-cache-of-its-own` reads the cache steps of every workflow and fails on a key shared between jobs, on a restore prefix that is not the start of its own key, and on one that would find another job's cache. It was written first and seen to fail on the key that every job of `ci.yml` shared with the release build; a mutation for each rule is registered in `dev/mutations.edn`. Why: a cache is saved once and never added to, so on the shared key the advisory scanner and the coverage tooling were downloaded again on every run, and a registry's refusal failed the Coverage job (seen 2026-12-25). Not shown here: that a later run then downloads nothing, which the first run after main has saved the new caches will say |
| Closing the window prints no exception: the session is saved at once, and the platform is told to exit only after JavaFX has closed the window | TESTED | `app/close-requested!` saves, then leaves the exit for a later turn of the JavaFX thread. `fx_smoke_test/the-platform-is-told-to-exit-only-after-the-window-has-closed` sends a real stage a close request through the application's handler, with stand-ins for the save and the exit that note whether the window was still showing; written first and seen to fail on the old order. A mutation for the order and another for the save are registered in `dev/mutations.edn`. OBSERVED 2026-12-25 in a child JVM with the real exit: the old code threw `IllegalStateException` ("Not on FX application thread") on the JavaFX thread, the new code closed cleanly. Not shown: the close button of the packaged application |
| No test run writes the settings of whoever runs it: the suite, run in a home of its own that holds a seeded settings file in each place R54 names, leaves every one as it was | TESTED + OBSERVED | `bb test-home` (`dev/test_home.clj`) runs the whole suite with `user.home`, `APPDATA` and `XDG_CONFIG_HOME` inside `target/test-home` and fails when a seeded file is rewritten or gone; `bb check` runs it before `test` and `test-tr`. `test_home_test` pins the command, the places, the verdicts and the guard's position in the gate, with a stand-in for the suite; a mutation for each is registered in `dev/mutations.edn`, and a further entry puts a real registration back into `app_test` and is judged by the task itself, since under it every test passes. The cause: `app_test` registered the application's real shutdown hook, which fired as the test process ended and saved the test's state over the developer's own settings, on every local run since commit `e2047cb` (2026-08-05). `app/add-shutdown-hook!` now stands between `install-shutdown-save!` and the JVM; the test takes the hook through it, runs it against a stand-in and expects the session's own settings to be saved; written first and seen to fail on the old registration. OBSERVED 2026-12-25 on macOS: the task failed on main's code, naming the rewritten file, while every test passed; it passed on this change. Not shown: the task on Linux or Windows. It does not run in CI, and `bb test`, `bb test-tr`, `bb coverage` and `bb mutate` still run in the real home |
| `bb package` builds the copy of the repository its `bb.edn` belongs to, from whatever folder it is started in, and no build script empties `dist`: a build removes from it at most the file it is about to write | TESTED + OBSERVED | The task takes its root from `babashka.config` and names the platform's script by its full path under that root (`dev/package_task.clj`); a root that is not a full path, or that holds no build script, is refused before anything starts, and the task leaves with the build's own status. `package_task_test` pins each of those with a stand-in build, and the real process's folder and status with one harmless shell (not on Windows); it was written first and seen to fail against the old behaviour. The same namespace sweeps every `build-*` script in `package/`, found by listing the folder, as source: no line that deletes names `dist`; a file a script removes from `dist` is one file named for the version being built; the macOS script removes that image before jpackage runs and fails if it is not there afterwards. A mutation for each is registered in `dev/mutations.edn`. The cause: the task ran `./package/build-mac.sh`, a path read against the working directory, and every script began by deleting `dist`, the folder installers of earlier versions are kept in. OBSERVED 2026-12-26 on macOS (arm64), commit `911361a`, in a scratch clone whose `dist` held stand-ins for an older installer, a file that is not an installer and a stale file under the new image's name: `bb --config <clone>/bb.edn package`, started from another folder, built that clone ("It starts: CSV Cleaver 2.2.1 (911361a)"); the older installer's stand-in and the other file kept their SHA-256, the stale file was replaced by an image that `hdiutil verify` reports VALID, and the folder the build was started from kept the SHA-256 of the files in its own `dist` and a clean tree. Not shown: no automated test runs a build script, so what a script leaves in `dist` is seen only by building; the Linux and Windows scripts were not run (their change is `dist` taken out of a delete and, on Windows, a `mkdir` asked for only when the folder is missing) and first run for real in the release workflow; a jpackage that ends without writing its image was not provoked. `clojure -T:build uber` still deletes `target` |

## Release v2.0.0 — run 31091724587, commit `082779a`

| Claim | Level | Evidence |
|---|---|---|
| Five installers published: AppImage, deb, two dmgs, msi | OBSERVED | asset list read back from the GitHub API after publish |
| SHA256SUMS covers all five; digests are real | OBSERVED | AppImage re-downloaded and re-hashed locally; digest matches the published one |
| The Intel dmg is x86_64, built on the ARM runner under Rosetta | OBSERVED | x64 JDK in the job log; `lipo -archs` assertion in the workflow fails on mismatch and passed; the packaged binary started under Rosetta ("It starts: 2.0.0") |
| The AppImage stage works | OBSERVED twice | first in an amd64 container against the real script logic (emulation divergences on record in the test script), then live on the runner |
| CVSS ≥ 7.0 fails the audit; the gate is read | OBSERVED | nvd-clojure's startup echo shows the config at the level it reads |
| The published MSI installs and the application works on real Windows 11 | **user-verified** | installed from the release page by the project manager, 2026-08-06 — the first shipped installer confirmed on real hardware rather than a runner |
| The published Apple Silicon dmg installs and the application works on a real Mac | **user-verified** | installed and tested by the project manager, 2026-08-06. General "works as expected"; the two specific checks below were not named and stay open |

## Release v2.1.0 — run 31155781836, commit `fc51793`

All five jobs green on the first attempt — the first release to need no
round-trips. Five installers plus SHA256SUMS published; the MSI's digest
re-verified by downloading and re-hashing (OBSERVED). Along the way this
release's CI surfaced and closed two standing defects: the audit gate's
first live catch (a CVSS 7.5 false positive, answered by removing the
msgpack jar rather than suppressing — see the commit "What is not on the
classpath cannot have a CVE"), and the timestamped-folder flake, which
fired under cloverage exactly as its own assertion message was armed to
report, and was cured by removing the shared state read it depended on.

## Release v2.2.0 — run 33985098661, commit `ab40d1d`

| Claim | Level | Evidence |
|---|---|---|
| Five installers plus SHA256SUMS published | OBSERVED | asset list read back from the GitHub API after publish |
| The digests are real | OBSERVED | the deb re-downloaded and re-hashed locally; digest matches the published one |
| The published artefacts are built from the release commit | OBSERVED | the near-miss below is why this line exists |

The near-miss worth its own paragraph: minutes before the real release, a
stale lightweight `v2.2.0` tag reached origin pointing at an August commit —
a tree whose branding still said 2.1.0 — and its workflow was already
building wrong installers under the right version number. Created, almost
certainly, by a bare `git tag v2.2.0` in a checkout whose HEAD predated five
merged PRs. The run was cancelled mid-build (nothing published; the release
list was read back to confirm), the tag deleted and re-created as an
annotated tag at the release commit, and the run that followed is the one
above. The falsification record's rule — a value written from memory is an
assumption wearing a pin's clothes — gains a sibling: **a tag created in a
stale checkout is a release of whatever that checkout last saw.** Tag from
the commit, not from wherever HEAD happens to be: `git tag -a v<x> <sha>`.

## Release v2.2.1 — run 51906038532, commit `a3beb3e`

| Claim | Level | Evidence |
|---|---|---|
| The AppImage, the deb, the Apple Silicon dmg, the Intel dmg, the msi and SHA256SUMS are published | OBSERVED | asset list read back from the GitHub API after publish, every file in state `uploaded`; the release is not a draft, and the latest-release address the update check reads answers `v2.2.1` |
| Every published installer carries the digest SHA256SUMS gives for it | OBSERVED | SHA256SUMS was fetched after publish: its own SHA-256 equals the digest the GitHub API reports for it, and the hash on each of its lines equals the digest the API reports for the published file of that name. The sums write the macOS and Windows names with a space where the published names have a dot, and the lines were matched to the files by that rule. The comparison script was first tried on hand-set fixtures and on a copy with its comparison broken, which failed. Not shown: no installer was downloaded and hashed again, as one was for each earlier release |
| The published artefacts are built from the release commit | OBSERVED | the tag `v2.2.1` is annotated, was created at `a3beb3e` by the commit's full SHA and was pushed by the project manager; the tag on GitHub resolves to that commit, the run's head commit is the same, and each macOS job printed `It starts: CSV Cleaver 2.2.1 (a3beb3e)` |
| Every job of the release run is green on its first attempt | OBSERVED | run 51906038532, read after it ended: the Linux, Windows, macOS Apple Silicon and macOS Intel builds and the publish job each ended in success, and no step failed |
| The release workflow builds the installers with its actions pinned by commit SHA, with setup-clojure 13.7.0, and with build scripts that leave `dist` alone | OBSERVED | this run is the first of `release.yml` since each of those changes; every build script ended `==> Done` and uploaded its installers |
| The packaged macOS applications start and hold the locale data | OBSERVED | each macOS job printed `Locale data is in the runtime` and the `It starts` line above. A local build of the release commit on macOS (arm64), made before the tag in a scratch clone, printed the same line, and `hdiutil verify` reports its image VALID. Not shown: that the Linux and Windows installers start, since their build scripts do not start the packaged application; no published installer had been downloaded, installed or opened when this was written. Nothing is signed |
| The published Apple Silicon dmg installs and runs on a real Mac, and an installed 2.2.0 offers the update | **user-verified** | verified by the project manager on real hardware and reported in those terms, 2026-12-28. Not named in that report, so still open: that the About screen reads 2.2.1 (a3beb3e). Nothing of the kind is on record for the Linux and Windows installers of this release |

## The update check — commit `5ff3e90`

| Claim | Level | Evidence |
|---|---|---|
| Update check: manual button, opt-in startup, quiet by contract, `--no-update-check` removes it | TESTED | offline tests replay every answer GitHub can give, including none; 3 mutations caught — `newer?` inverted, the quiet check nagging, a rebranded fork phoning this repository. The third was caught only after the gate exposed the first version of its test as unable to fail: its non-GitHub URL had a one-segment path that even the mutated regex rejected |
| Headless/API modes never check | DERIVED | the check is wired only in `start-window!`, which headless runs never reach — the same structural guarantee the no-cljfx rule rests on |
| The live endpoint answers as the tests assume | **user-verified, both paths** | up-to-date: the project manager pressed the button against the real endpoint, 2026-08-06. Update-available: an installed 2.0.0 found v2.1.0 the day it was published and its release-page link worked, 2026-08-07. Every status this feature can show has now been seen on real hardware |

## The audit lapse — 2026-11-08 to 2026-12-25

| Claim | Level | Evidence |
|---|---|---|
| The audit workflow is enabled again | OBSERVED | `gh workflow list --all` read `disabled_inactivity` for Audit on 2026-12-25, and `active` straight after `gh workflow enable audit.yml` |
| The audit is clean on main as of 2026-12-25 | OBSERVED | run 51695056015 (started by hand, commit `ae34ce8`) and run 51759530462 (push, commit `83e5004`), both on the self-hosted runner: nvd-clojure 5.3.0 with dependency-check 12.2.2, `0 vulnerabilities detected`, `Scanned 69 dependencies.` The first fetched 99,403 NVD records to bring the runner's mirror up to date |
| setup-clojure 13.7.0 serves the audit on the self-hosted runner | OBSERVED, short of the one thing it changes | run 51759530462 was its first run there: tools set up, `bb audit` and `bb outdated` ran. What 13.7.0 changes is which Babashka build it downloads on Linux, and no Babashka download appears in the log, so that path is not shown to have run |
| setup-clojure 13.7.0 builds the installers | OBSERVED | release run 51906038532 for `v2.2.1`, on 2026-12-26, was its first run in `release.yml`, and every build job ended in success (see *Release v2.2.1* above). Until then this row read DERIVED: CI's test jobs on Linux, macOS and Windows and the Pages build were green with it (runs 51759530482 and 51759530336) |
| The schedule fires again | DERIVED | the workflow is active and its cron line is unchanged, but no scheduled run was on record when this was written. The first one makes this OBSERVED |

What happened, because this ledger is where such things go. The last commit
on main was dated 2026-09-05 and Dependabot's pull request arrived on
2026-09-09. The audit's scheduled run of 2026-11-08 was its last: GitHub
disables scheduled workflows in a public repository when it has seen no
repository activity for 60 days, and the workflow's state read
`disabled_inactivity`. A disabled workflow is not triggered at all, so for 47
days nothing audited the dependencies, and the drift report — this project's
watch for dependency-check 13 — was silent with it. Nothing failed, so
nothing turned red. It was found on 2026-12-25, when the project was picked
up again and its state was read by command before any work began. The
workflow was re-enabled and run that day on the project manager's word, and
the setup-clojure bump that had waited since September was merged after it.
The first run after the lapse found nothing. The lesson is narrower than the
ones above and just as general: **a check that has stopped reports no
failures either.** Nothing watches for a recurrence yet — by GitHub's rule
the schedule stops again after another 60 quiet days, and bringing it back is
by hand (DEVELOPING.md, *The vulnerability audit needs a key*).

## To verify on the next build (PENDING-USER)

1. ~~App menu ▸ About~~ — **verified by the project manager**.
2. ~~Selected pill stays selected~~ — **verified by the project manager**.
3. ~~Option-About reveals for one About only~~ — **verified by the project
   manager**.
4. Help and About titles intact at the right edge (Text nodes).
5. One file dialog at a time; ⌘Q quits cleanly with one open; window
   position remembered across a ⌘Q.
6. ~~Check for updates answers~~ — **verified by the project manager**
   (up-to-date path). Still open: the startup checkbox sticking across a
   restart, `--no-update-check` removing the section, and the bottom
   spacing of the About card after the tightness fix.
7. ~~The 2.2.0 smoke dmg installs and runs on a real Mac~~ — **verified by
   the project manager**, 2026-09-05, before the release was tagged: the
   first artefact on the JavaFX 26 toolkit, smoke-tested from the branch
   build of the release commit's tree.
8. ~~The 2.2.1 Apple Silicon dmg from the release page installs and runs on a real Mac; an installed 2.2.0 offers the update~~ —
   **verified by the project manager**, 2026-12-28. Still open: that its
   About screen reads 2.2.1 (a3beb3e), which the report did not name.
   Nothing of the kind is on record yet for the Linux and Windows
   installers of this release.

## Falsification record

Claims stated as done during development and later disproven by the project
manager's testing of the real artefact. All five cluster in desktop-UI and
platform-integration territory; none of the engine or API "done" claims has
been falsified to date. The pattern in every case: a mechanism was verified
without verifying the path to it.

| Claim as stated | Falsified by | Root cause |
|---|---|---|
| "Locale formatting fixed" (first fix) | numbers still English in the app | fixed one layer (language switch) while the defect had a second home (settings file) and a third (runtime missing locale data) |
| "Locale formatting fixed" (second fix) | same symptom, screenshots | the artefact's runtime lacked `jdk.localedata`; every test ran on a full JDK where it cannot be missing |
| "Icon wired in and verified" | Dock screenshot: uncentred | "verified" meant the binary launched; nobody had read the icon's pixels — snapshot had silently discarded the centring transform |
| "Title clipping fixed" (padding) | 'p' still clipped on Retina | padding widens a Label *and moves its text*, leaving the same knife-edge; fix verified at 1× for a 2× defect |
| "Alt reveals hidden languages" | keypress did nothing | handlers sat on a node that never has focus; tests dispatched synthetic maps, proving the handler worked if reached, never that anything reached it |
| "macOS app menu carries About, tested" | no such menu item exists | `Desktop.setAboutHandler` handles an event AWT never receives under JavaFX, whose Glass toolkit owns the menu; "tested" meant handlers installed without error |
| "Selected pill cannot be switched off, TESTED" | both pills still clickable to grey | the guard consumed the press in a same-node handler, which cannot block a control's own behavior handlers; the test proved the flag was set, not that the toggle was prevented — the seventh instance of mechanism-without-path, caught this time within a day by the PENDING-USER step |

Seven falsified claims across roughly twenty substantive reports in the same
period. The corrective in force: every claim now carries one of the four
levels above, and "done" is reserved for OBSERVED or TESTED.

The release added a second column of falsifier: the first live run. These
claims were stated at DERIVED or below and disproven by the machine before
any user saw them — the ledger records them because "the scaffolding is
wired" had been reported with more confidence than a never-executed branch
deserved.

| Claim as stated | Falsified by | Root cause |
|---|---|---|
| "Release workflow wired, TESTED" | tag run: zero jobs, no log | a generator wrote `\1` as byte 0x01; GitHub rejected the whole file; the source-level tests checked for strings, not for validity |
| "Signing/release scaffolding inert and correct" | first Linux release leg | the AppImage branch had never executed anywhere: tool never installed, pin URL recalled from memory (404), and an AppDir layout appimagetool rejects |
| "Actions deprecation bump, versions checked" | every job, in seconds | 13.6 assumed from the old two-part tag pattern; the tag that exists is 13.6.1 |

The pattern is the same one as above — mechanism verified without the path —
plus one refinement worth keeping: a pin, a URL, or a version written from
memory is an assumption wearing a pin's clothes. Every such value now gets
checked against the live source before it is committed.

December added a third falsifier: time. This claim was true when it was
written and stopped being true with no change to the repository.

| Claim as stated | Falsified by | Root cause |
|---|---|---|
| "That workflow runs on the self-hosted runner, on pushes to main and nightly" (DEVELOPING.md) | the workflow list, 2026-12-25: Audit `disabled_inactivity`, last run 2026-11-08 | observed once, in September, and never read again; GitHub had disabled the schedule for inactivity. The level was right for the day it was written — OBSERVED carries a date, and a claim about something that recurs is only as fresh as its last look |

Resolution note: the app-menu About found its real implementation afterwards —
through the Objective-C runtime, verified by reading AppKit's own state — so
the falsified entry above records the false *claim*, not a permanent
impossibility. "Impossible via public API" had been the true part; treating it
as the end of the road was the error the project manager corrected.
