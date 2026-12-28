# Contributing to Navi

Thank you for considering a contribution. Navi is a **solo-maintained**,
**AI-assisted** offline navigation project (see the [AI assistance](../README.md#ai-assistance)
note in the README — that background is intentional and ongoing). Contributions
of **all kinds** are welcome: code, testing, documentation, translations,
jurisdiction packs, plugins, icons, and bug reports from real driving.

Start with these orientation docs before changing code:

| Doc | Use it for |
|---|---|
| [`architecture.md`](architecture.md) | How the pieces fit together (`core`, `plugin-host` / `plugin-sdk`, Android `app`, UniFFI) |
| [`codebase-map.md`](codebase-map.md) | Where to change a given feature (files for zoom, HUD, routing, rest, map styles, …) |
| [`API.md`](API.md) | Callable surfaces: UniFFI host API, plugin HostApi, and what is not an API |
| [`plugins.md`](plugins.md) | Plugin sandbox, capability gate, enable/disable, isolation limits |
| [`fuzzing.md`](fuzzing.md) | Fuzz targets, how to run them, and how crash artifacts are handled |

---

## Fork from `dev` and basic GitHub usage

The public repo is [github.com/Supermagnum/Navi](https://github.com/Supermagnum/Navi).

**Branches:** New work lands on **`dev`**. **`main`** is GitHub’s default clone
target. You fork the **whole repository**, then work from **`dev`**. GitHub
does not fork a single branch by itself; after the fork, check out `dev`.

If you only want to **build or install** and will not open a pull request, clone
the upstream repo and `git checkout dev` as in the [README](../README.md#building-and-installing).
That checkout cannot receive your pull requests. Use a **fork** for contributions.

### 1. Register a GitHub account (if needed)

You need a free GitHub account to fork the repo and open pull requests.

1. Open [github.com/signup](https://github.com/signup) (or **Sign up** on
   [github.com](https://github.com)).
2. Enter an email you can access, a password, and a username. Confirm you are
   not a robot when asked.
3. Verify the account from the email GitHub sends (check spam if it is missing).
4. Optional but recommended: turn on
   [two-factor authentication](https://docs.github.com/en/authentication/securing-your-account-with-two-factor-authentication-2fa)
   under **Settings → Password and authentication**.
5. You do not need a paid plan for contributing to Navi.

Official help: [Creating an account on GitHub](https://docs.github.com/en/get-started/start-your-journey/creating-an-account-on-github).

### 2. Fork the repository

1. Sign in to GitHub.
2. Open [github.com/Supermagnum/Navi](https://github.com/Supermagnum/Navi).
3. Click **Fork** (top right). Keep the name `Navi` unless you have a reason
   not to. You now have `https://github.com/<your-user>/Navi`.
4. On **your** fork, use the branch dropdown and select **`dev`**. The fork’s
   default branch is usually **`main`** (same as upstream). Do not start work
   from `main` unless you mean to.

### 3. Clone your fork and check out `dev`

Install Git if needed (`sudo apt install git` on Debian/Ubuntu; other systems:
[`build-linux.md`](build-linux.md#getting-the-code)).

```bash
git clone https://github.com/<your-user>/Navi.git
cd Navi
git checkout dev
```

A plain `git clone` checks out **`main`**. Always switch to **`dev`** before
new work. One-step:

```bash
git clone -b dev https://github.com/<your-user>/Navi.git
cd Navi
```

If `dev` is missing locally: `git fetch origin` then
`git checkout -b dev origin/dev`.

### 4. Add `upstream` (the original repo)

Your clone’s `origin` is **your fork**. Add the Navi repo as `upstream` so you
can pull new commits:

```bash
git remote add upstream https://github.com/Supermagnum/Navi.git
git fetch upstream
git remote -v
```

`origin` should be `https://github.com/<your-user>/Navi.git`.  
`upstream` should be `https://github.com/Supermagnum/Navi.git`.

### 5. Keep your `dev` in sync

Before starting a change (and when GitHub shows your fork is behind):

```bash
git checkout dev
git fetch upstream
git merge upstream/dev
git push origin dev
```

On the GitHub website you can also open your fork and use **Sync fork**.
Do not force-push to `dev` or `main`.

### 6. Branch, push, and open a pull request

1. Create a topic branch **from latest `dev`**, not from `main`:

   ```bash
   git checkout dev
   git fetch upstream
   git merge upstream/dev
   git checkout -b my-change
   ```

2. Make the change, commit, then push to **your fork**:

   ```bash
   git push -u origin my-change
   ```

3. On GitHub, open a **Pull request**.
   - **base repository:** `Supermagnum/Navi`
   - **base branch:** **`dev`** (not `main`)
   - **compare:** your `my-change` branch on your fork

You cannot push directly to `Supermagnum/Navi` unless the maintainer has given
you write access. Fork plus pull request is the normal path.

### When to use Issue, Discussion, or Pull request

| Use | For |
|---|---|
| **Issue** | Bugs, hardware reports, small requests |
| **Discussion** | Design questions before large work (see below) |
| **Pull request** | A proposed change; must target **`dev`** |

---

## Ways to contribute (beyond code)

These match the project’s **actual current needs**, not a generic “PRs welcome”
list.

### Hardware testing

Development has been **emulator-heavy**. Real Android Automotive / head-unit
hardware (Xtrons, Atoto, Joying, and similar) and rugged/tablet form factors
differ for GPS, MapLibre, Vulkan/GLES, and performance. That gap is explicit —
use the checklist in [`real-hardware-testing.md`](real-hardware-testing.md)
and report what you ran, on which device, and what failed.

### Regional testing

Most routing / POI / eco evidence so far is **Norway-centric** (Østlandet
extracts, DNT-style networks). Accuracy testing outside Norway — other Geofabrik
regions, local road classes, rest/overnight POIs, official trail networks —
is highly valuable. Prefer real regional PBFs and real GPS when practical.

### Translation / localization

- **UI language packs** are specified but not shipped (English-only UI today):
  [`plugins/i18n-translation-spec.md`](plugins/i18n-translation-spec.md)
  and the working catalog [`plugins/translations.csv`](plugins/translations.csv)
  with sense notes in
  [`plugins/translations-context.md`](plugins/translations-context.md).
  The English column header lists countries/regions; dialect columns use
  `country, - area, - dialect`. Do not infer UI language from GPS or SIM
  country; do not add a language toggle until that plugin exists. Fallback to
  English is part of the spec.
- **Voice guidance** is planned as a plugin; phrase design must respect
  per-language **concatenation vs whole-phrase** recordings — see
  [`voice-guidance.md`](voice-guidance.md).
- Parallel documentation (`docs/Norwegian.md`, `docs/bilder.md`, …) is welcome;
  that is **docs**, not in-app i18n.

### Jurisdiction rule sets

Country/region packs (driving-hour families, right-to-roam / outdoor-access,
future horse-access style rules) follow the pattern in
[`jurisdiction-rules.md`](jurisdiction-rules.md). Adding a pack for a
jurisdiction you know well — with honest “decline rather than guess” behaviour
when rules are unclear — is a first-class contribution.

### Plugin development

The **plugin host is implemented and tested**; **product content plugins are
not shipped yet on purpose**. Specs exist for contributors to pick up (camping /
allemannsretten, safety resupply, **weather** (Meteocons assets under
`plugins/weather/`), instrument cluster / AGL, UI translation, animated icons,
custom alert sounds, adaptive speed warning, horse trekking, voice, APRS/CAT,
…). See [`plugins.md`](plugins.md) and files under [`plugins/`](plugins/).
Weather: [`plugins/weather-plugin.md`](plugins/weather-plugin.md),
icon meanings: [`plugins/weather-icons-reference.md`](plugins/weather-icons-reference.md).
This is an open invitation, not an incomplete core feature.
Every plugin contribution must keep the sandbox and enable/disable rules in
[Plugin isolation](#plugin-isolation).

### Signs and icons

Custom static icons: SVG / SVGZ, Inkscape workflow, semantic key naming —
[`icons.md`](icons.md). Animated icons: Synfig frame packs —
[`plugins/animated-icons-spec.md`](plugins/animated-icons-spec.md). Weather
Meteocons icons: [`plugins/weather-plugin.md`](plugins/weather-plugin.md),
[`plugins/weather-icons-reference.md`](plugins/weather-icons-reference.md).
Regional road **warning / traffic sign** artwork and licensing review are
welcome; any new asset must document provenance the same way as the Navit /
APRS sets (see Licensing below).

### Bug reports from real usage

Especially issues that only appear on **real hardware** or **real driving**
(GPS drift, GPU quirks, thermal throttling, head-unit permissions). Unit tests
alone have missed several of these; a short reproduction with device model,
OS build, region PBF, and logcat / screenshots helps far more than “it broke.”

---

## Development environment

Do not duplicate long build recipes here — use the maintained guides:

| Goal | Doc |
|---|---|
| Where to edit a feature | [`codebase-map.md`](codebase-map.md) |
| UniFFI / plugin HostApi | [`API.md`](API.md) |
| Crate wiring / databases | [`architecture.md`](architecture.md) |
| Rust core, host integration tests, optional gpsd/IMU (Linux) | [`build-linux.md`](build-linux.md) |
| macOS build host (tools, Android NDK, adb) | [`build-macos.md`](build-macos.md) |
| Windows build host (MSVC, tools, Android NDK, adb) | [`build-windows.md`](build-windows.md) |
| Native `libnavi.so`, UniFFI Kotlin, Gradle APK, AAOS emulator | [`android-build.md`](android-build.md) |
| Host + Android debug loops | [`debugging.md`](debugging.md) |
| Launch / install on emulator | `./scripts/launch-navi-emulator.sh` (see Android build doc) |

Workspace layout is summarized in the README and
[`architecture.md`](architecture.md).

---

## Code contribution expectations

These are the standards the project has held to in practice:

1. **Evidence over claims**  
   Compiling or a green unit test is not “done” for user-facing behaviour.
   Prefer route-level or on-device evidence: screenshots, log excerpts with
   numbers, or a described real test run (emulator GPS / physical device).

2. **Real GPS / real data where practical**  
   Prefer live or emulator GPS fixes and real region extracts over hardcoded
   synthetic corridors when a real fixture is reasonably obtainable. Synthetic
   stubs are for unit geometry only, not as a substitute for routing PASS.

3. **Full command output in issues / PRs**  
   Do not paste truncated shell output via `tail` / `head` (or similar) when
   sharing failures — full relevant output preferred so context is not lost.

4. **Document known limitations honestly**  
   If something is deferred, stub, simplified, or emulator-only, say so in
   docs or comments. Overstated “Done” labels have already had to be corrected
   in-tree; accuracy beats polish.

5. **Match existing style**  
   Follow nearby code and docs (plain professional text, no emojis in code or
   documentation). Ask before large refactors unrelated to the change.

Repository code license: see root `LICENSE` (GPL-3.0-or-later unless noted).

---

## Contributor guide

These three rules apply to every code contribution, including plugins, parsers,
and host changes. Fork from **`dev`** first
([Fork from `dev` and basic GitHub usage](#fork-from-dev-and-basic-github-usage)).

### Plugin isolation

Plugins run **isolated from the host**. Guest code is loaded by `plugin-host`
in a wasmtime sandbox (`plugin-sdk` helpers, fixtures and product guests under
`plugins/`). The host process must stay up if a guest busy-loops, traps, or
exhausts memory. Guests receive only the capabilities declared in the plugin
manifest and granted by host policy. WASI filesystem and network are not
linked. Hardware I/O stays host-mediated.

Contributions must not:

- break the sandbox (fuel, epoch timeout, or linear-memory limits)
- grant a guest undeclared host access, raw sockets, or extra HostApi imports
- bypass per-plugin **enable/disable** (disabled plugins must not run; new
  plugins default **OFF** unless a ship checklist documents an exception)
- link `navi-plugin-host` from `navi-desktop` or `navi-linux` before that
  product-link gate is cleared

Read [`plugins.md`](plugins.md) (sandbox, capabilities, enable/disable,
isolation limits) and the crate map in [`architecture.md`](architecture.md).
Enable state is host-owned in
[`plugin-host/src/plugin_enable.rs`](../plugin-host/src/plugin_enable.rs).
The wasmtime feature and premature-link guards are
[`scripts/check-plugin-host-gate.sh`](../scripts/check-plugin-host-gate.sh).

Isolation tests (run these when you touch `plugin-host`, `plugin-sdk`,
`plugins/`, plugin FFI, or enable/disable UI):

```bash
cargo test -p navi-plugin-host --test isolation -- --nocapture
bash scripts/check-plugin-host-gate.sh
```

[`plugin-host/tests/isolation.rs`](../plugin-host/tests/isolation.rs) covers
`log-hello` load/call, busy-loop fuel or timeout kill, capability deny,
trap classification, and memory-bomb `MemoryExceeded`. Product default-off
checks live in the Android unit tests, for example
`app/src/test/java/no/navi/app/CatPluginDefaultOffTest.kt`,
`CampingPluginDefaultOffTest.kt`, `DatexPluginDefaultOffTest.kt`, and
`WeatherPluginDefaultOffTest.kt`. Plugin-host isolation is also listed on
the manual CI workflow
([`.github/workflows/ci-manual.yml`](../.github/workflows/ci-manual.yml)).

### Fuzzing requirement

**Contributions must be tested with fuzzing.** Coverage-guided fuzzing is
required. Use the in-tree targets; do not substitute unit tests alone.

How to run, target inventory, size caps, and crash handling:
[`fuzzing.md`](fuzzing.md). Targets live under `fuzz/fuzz_targets/`. The
pinned nightly and commands are:

```bash
rustup install nightly-2026-06-15
cargo +nightly-2026-06-15 install cargo-fuzz
cd fuzz
cargo +nightly-2026-06-15 fuzz list
cargo +nightly-2026-06-15 fuzz run gpx_import -- -max_total_time=60
```

Run every target that covers the code you changed. If you add or change a
parser, add or extend a target in the same PR. Plugin-manifest parsing is
`plugin_manifest`. Misbehaving WASM guests are covered by the isolation
tests above, not by a libFuzzer binary.

The Fuzzing workflow
([`.github/workflows/fuzz.yml`](../.github/workflows/fuzz.yml)) is
`workflow_dispatch` only. Merge CI does not run fuzzing for you. Recorded
campaigns used **1 hour per target** (see
[`test-results/fuzzing-issue-167.md`](test-results/fuzzing-issue-167.md) and
[`test-results/fuzzing-issue-167-expanded.md`](test-results/fuzzing-issue-167-expanded.md)).
State the duration you actually ran. Do not commit a grown `fuzz/corpus/`
tree; minimize with `cargo fuzz cmin`. If a crash, timeout, or OOM appears,
minimize the reproducer, fix the bug, and add the case to the normal test
suite.

A documentation-only change that cannot affect runtime parsing or the plugin
host may skip a new fuzz campaign; say so in the PR.

### Test results in the pull request

**Test results must be included in the PR.** Paste or attach both the unit /
CI results and the fuzzing results. Do not truncate command output with
`tail` or `head`.

Include:

1. **Unit and CI results** — the commands from
   [CI expectations](#ci-expectations-github-actions) that apply to the
   change (`cargo fmt --all -- --check`, the relevant `cargo test` lines,
   `./gradlew :app:ktlintCheck`, `./gradlew :app:testDebugUnitTest`,
   assemble when Android is touched). Paste pass/fail and the test counts
   or failing names. Plugin or host changes also paste the isolation test
   command and result.
2. **Fuzzing results** — for each target: the exact `cargo fuzz run` command,
   duration, and crash / timeout / OOM counts. Include coverage or corpus
   notes when libFuzzer printed them (`cov`, feature count, corpus size,
   exec/s), matching the tables in the issue #167 campaign reports.
3. **Failures** — any crash artifact path, minimized reproducer, and the
   follow-up test that now covers it.

A PR that omits these results is incomplete.

---

## Licensing awareness (assets)

Icon and symbol provenance is tracked explicitly:

- Bundled POI / nav / status icons under `core/src/icons`: **Navit-derived GPL v2**
  — [`icons.md`](icons.md).
- Custom SVG overrides: document **your** license next to the override set.
- APRS symbol sets: per-symbol notes under `core/src/icons/aprs/COPYRIGHT.md`
  (and the app asset copy).

Contributed artwork must include the same tracking. Do not drop opaque binary
icon packs without license text.

---

## Discuss before large work

Before starting a **substantial** effort (new plugin, new jurisdiction pack,
major UI surface, new radio/ECU ingest path), please open a **GitHub Discussion**
or **Issue** first. That avoids duplicated work and misalignment with project
direction — especially important here because AI assistance is used to help turn
**clear maintainer direction** into code. A short design note up front saves
everyone time.

Small fixes, docs typos, and “I tested device X and found Y” reports do not need
a prior discussion — open a PR or issue directly.

---

## Pull requests

Fork from **`dev`** first ([Fork from `dev` and basic GitHub usage](#fork-from-dev-and-basic-github-usage)).
Then:

- Keep PRs focused; one concern per PR when practical.
- Include the evidence you used (test names, device, region, screenshot paths).
- Follow the [Contributor guide](#contributor-guide): keep plugin isolation,
  run fuzzing on the affected targets, and paste unit/CI plus fuzzing results
  in the PR ([Test results in the pull request](#test-results-in-the-pull-request)).
- Target pull requests at **`dev`** (that is where new work lands). Do not open
  PRs against `main` unless the maintainer asks.
- **CI must pass locally before you open a PR.** Run the commands in
  [CI expectations](#ci-expectations-github-actions) and do not open the PR
  until they succeed. GitHub Actions is a second check, not a substitute for a
  local run.
- **Fuzzing must be run locally** for code contributions that can affect
  parsers, plugins, or host input handling. See
  [Fuzzing requirement](#fuzzing-requirement). GitHub Fuzzing is manual and
  does not replace that local run.
- Do not force-push to `main` or `dev`; do not skip hooks unless the maintainer asks.
- The maintainer may ask clarifying questions before merge — that is normal for
  a solo-maintained tree.

### CI expectations (GitHub Actions)

Every push and every PR runs [`.github/workflows/ci.yml`](../.github/workflows/ci.yml)
unless the change touches only documentation or reference-route files. Jobs
are independent. A newer commit on the same branch or PR cancels the older
run. Warm-cache wall time must stay at or under 10 minutes.

| Job | What it checks |
|---|---|
| `rust-fmt` | `cargo fmt --all -- --check` |
| `rust-lib-tests` | `cargo test -p driver-break-core --lib` and `cargo test -p navi-ffi --lib` (`NAVI_MWM_CLIENT_ENABLED=1`) |
| ~~`rust-lib-tests-mwm-off`~~ | Removed in Phase 8 prep (`docs/mwm-phase8-rkyv-retire.md`); classic path remains in-tree until G3–G4 |
| `android-native-compile` | `cargo build -p navi-ffi --target aarch64-linux-android --lib` |
| `kotlin-fast` | ktlint and `./gradlew :app:testDebugUnitTest` |
| `android-app-compile` | `./gradlew :app:assembleDebug -PnaviAbis=arm64-v8a` |

**Not** automatic (start [`.github/workflows/ci-manual.yml`](../.github/workflows/ci-manual.yml)
by hand, or run locally):

- Clippy (`-D warnings`), `cargo test --workspace`, plugin-host isolation,
  `cargo deny`, `cargo audit`, Linux workspace build, detekt, plugin-host
  Android aarch64 smoke, and the old regression-guards Rust integration tests
  (`motor_access_barrier`, `budorvegen_service_detour`, `wetland_apply_identity`,
  `wetland_pack_identity`, `poi_discovery`).
- Weekly (Monday 06:00 UTC, same workflow, `schedule` only): clippy, `cargo deny`,
  and `cargo audit`. That run does not block merges or the automatic `CI`
  workflow. A red weekly run shows as **CI manual** in the Actions tab.
- The regression gate — local packs required; see
  [`regression-gate.md`](regression-gate.md). Required before merging routing
  or map changes.
- Rust `#[ignore]` OSM/DEM integration tests (fixtures under
  `core/target/integration-fixtures` — see [`build-linux.md`](build-linux.md)).
- Android instrumented tests —
  [`.github/workflows/android-instrumented.yml`](../.github/workflows/android-instrumented.yml)
  (`workflow_dispatch` only).

**Required** before opening a PR: the automatic set must already be green
**on your machine**. Do not open a PR hoping CI will catch failures.
Run the same commands the automatic jobs run (do not substitute a broader
`cargo test` or `assemble` for `fmt` / `ktlint`):

```bash
# rust-fmt
cargo fmt --all -- --check

# rust-lib-tests
cargo test -p driver-break-core --lib
cargo test -p navi-ffi --lib

# kotlin-fast
./gradlew :app:ktlintCheck --no-daemon
./gradlew :app:testDebugUnitTest --no-daemon

# android-app-compile
./gradlew :app:assembleDebug -PnaviAbis=arm64-v8a --no-daemon
```

The `android-native-compile` job is `cargo build -p navi-ffi --target aarch64-linux-android --lib` with the NDK clang as linker and `CC`. Run that when the NDK is installed.

The merge of `wip/fu3-plan-diag-index-snapshot` into `dev` (`83208f16`) reached GitHub with rustfmt and ktlint failures even though local verification was reported clean. That local run used `cargo test`, Gradle unit tests, and `assemble` — not `cargo fmt --all -- --check` and not `:app:ktlintCheck`. Those two commands are part of the automatic set above and must not be skipped.

Routing or map changes also need the [regression gate](regression-gate.md)
locally. Clippy, deny/audit, detekt, and the workspace build are the manual
workflow, not the merge gate.

Rust toolchain is pinned by `rust-toolchain.toml` (**1.98** reproducibility
pin — not a proven MSRV matrix; see [`build-linux.md`](build-linux.md)).
Raised from 1.88 because wasmtime 48 requires Rust >= 1.95.

## Dependency maintenance watch

Run a short dependency freshness pass **at least once per quarter** (or before
any release / store submission). Checklist:

1. **Rust (crates.io)** — `cargo outdated -w` (or equivalent) on the workspace;
   skim `cargo deny check` / `cargo audit` (manual workflow).
2. **Near-term flags** (called out by the 2026-07 future-proofing audit):
   - `wee_alloc` (example WASM guests only; `RUSTSEC-2022-0054` allowed in
     `deny.toml`) — **schedule replacement review** before shipping production
     guests that need a custom allocator; host does not use it. Swap can wait
     until a guest allocator is actually needed in a released plugin.
   - `gpsd_proto` (`core` feature `gpsd`) — last-release age was notably stale at
     audit time; **review for maintained fork / alternate** when next touching
     Linux GPS wiring. Keep until a drop-in is validated (pure TCP/JSON, no
     `libgps`).
3. **Lower-priority periodic checks:** `osm4routing`, `geotiff` — low churn;
   verify still compile and license-clean when bumping related map/DEM work.
4. **Gradle / Android** — Compose BOM, AGP, Kotlin, MapLibre; see
   [`android-api36-plan.md`](android-api36-plan.md) for the API 36 bump
   plan. Prefer one coordinated bump PR over silent drift.
5. Record the review date in the PR or in
   [`future-proofing-audit-2026-07.md`](future-proofing-audit-2026-07.md)
   priority-6 notes when closing a watch cycle.

This is a **process** deliverable: do not mass-upgrade dependencies in the same
PR as unrelated features.
