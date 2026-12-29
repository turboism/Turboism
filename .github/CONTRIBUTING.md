# Contributing to Turboism

For third-party plugin development, start with the [plugin author guide](../sdk/plugin-author-guide.md)
and the standalone templates ([Java](https://github.com/turboism/turboism-plugin-template) / [Python](https://github.com/turboism/turboism-python-plugin-template)).

## UI appearance

New or changed UI must follow the [UI appearance and dark mode requirements](../sdk/plugin-author-guide.md#ui-appearance-and-dark-mode).
Review the containing surface, glyph contrast, interaction states, actual display
size/DPI, and live theme switching in both light and dark modes. For first-party
icon sources and regeneration, see the [artwork guide](../scripts/artwork/README.md#light-and-dark-mode-adaptation).

### Plugin control icons

A first-party `PanelView` control takes its icon from the bundled Lucide 0.468.0 set. Do not
draw an ad-hoc glyph and do not add a second icon family.

- Ship the unmodified upstream SVG next to an 80×80 glyph in
  `plugins/<plugin>/src/main/resources/icons/lucide/`.
- A transport or action control uses the solid variant: the same stroke geometry with a filled
  interior. A passive indicator may keep the outline variant.
- A control that signals meaning by colour uses `PanelView.colorIconButton` with a coloured glyph.
  A theme-tinted `PanelView.iconButton` mask stays correct for a monochrome control.
- A disabled control passes `enabled=false`. The runtime rejects its input and paints the glyph at
  reduced opacity at the same size, so a state change never reflows the surrounding layout.
- Record every icon source, colour and the rasterization command in the plugin's
  `META-INF/licenses/` directory. The GIF control strip in `physics-editor` is the reference
  implementation.

## Self-update red line

Self-update and installer recovery paths are governed as a frozen core to prevent regressions that strand installed users. Before modifying `runtime/src/main/java/dev/turboism/update/**`, `PrivateAclSupport.java`, Windows installer/receipt scripts, or `scripts/release/**`, follow the mandatory red-line rules and PR checklist in [`docs/architecture/ARCHITECTURE_GOVERNANCE.md#self-update-maintenance-red-line`](../docs/architecture/ARCHITECTURE_GOVERNANCE.md#self-update-maintenance-red-line).

## Repository hygiene policy

Remote history must never contain:

- environment-variable values and environment files;
- local configuration/state;
- AI instructions, prompts, transcripts, or tool state;
- assistant attribution trailers in commit messages naming AI coding assistants or AI vendor email domains, such as `Co-authored-by: Copilot <223556219+Copilot@users.noreply.github.com>` or `Co-authored-by: <noreply@anthropic.com>`;
- agent/task/research artifacts and editor swap files;
- binary model, animation, and artwork assets (`*.cmo3`, `*.can3`, `*.cmo3.bak`, `*.psd`, `*.moc3`; distributed via release corpus).

Allowed in committed code, and not flagged:

- ordinary program local-variable names (e.g. `prompt`, `agent`, `apiKey`);
- source references such as `System.getenv("APPDATA")`;
- CI secret-name references such as `${{ secrets.NAME }}`;
- policy/guard code (like this policy) that names the forbidden path classes
  without any real prompt/transcript/value;
- `Co-authored-by:` trailers naming human contributors or accepted workspace automation bots (`google-labs-stitch[bot]`, `github-actions[bot]`, `turboism-plugin-directory[bot]`, `turboism[bot]`, and `turboism-agent`).

## Before you push

Run the checker on your staged files and on the outgoing commit range:

```sh
python3 scripts/check_remote_hygiene.py --staged
python3 scripts/check_remote_hygiene.py --outgoing main..HEAD
```

Replace `main` with the intended remote base when pushing another branch lineage. The `--all` mode audits all reachable historical commits and is reserved for history-cleanup work; existing remote history is not a normal change gate.

Activate the versioned `pre-commit`, `commit-msg`, and `pre-push` hooks in `.githooks/` with:

```sh
git config core.hooksPath .githooks
```

Do not add AI coding agent `Co-authored-by` trailers (such as Claude, Copilot, Codex, Cursor, Devin, DeepSeek, Gemini, Aider, GLM, OpenHands, or Sisyphus) to commit messages. Human `Co-authored-by` trailers and accepted workspace bots (`google-labs-stitch[bot]`, `github-actions[bot]`, `turboism-plugin-directory[bot]`, `turboism[bot]`, and `turboism-agent`) remain permitted.

**Warning:** `core.hooksPath` overrides `.git/hooks/`, so any scripts placed only in `.git/hooks/` will not run while `core.hooksPath` is set. `.githooks/pre-commit`, `.githooks/commit-msg`, and `.githooks/pre-push` wrap `scripts/check_remote_hygiene.py --staged`, `--commit-msg`, and `--outgoing-stdin` directly so enabling `core.hooksPath` preserves all existing hygiene checks through a single checker. Avoid bypassing local hooks with `--no-verify` or unsetting `core.hooksPath` without keeping equivalent checks active. If you rely on custom hooks in `.git/hooks/`, you can still install the untracked local `pre-commit`, `commit-msg`, and `pre-push` hooks with:

```sh
python3 scripts/check_remote_hygiene.py --install-hooks
```

To inspect or automatically strip AI co-author trailers from a commit message
file, use:

```sh
python3 scripts/check_remote_hygiene.py --commit-msg .git/COMMIT_EDITMSG
python3 scripts/check_remote_hygiene.py --commit-msg .git/COMMIT_EDITMSG --strip-coauthor
```

Set `TURBOISM_STRIP_COAUTHOR=1` in your environment if you prefer either
`.githooks/commit-msg` or the `--install-hooks` `commit-msg` hook to strip
matching AI co-author trailers automatically instead of rejecting the commit.

The hooks fail closed: if the checker or `python3` is missing or errors, the
commit or push is refused.

## Test corpus

Large binary test assets (`*.cmo3`, `*.can3`, `*.psd`, `*.moc3`) are never committed to Git. They are tracked via `testing/assets/corpus.json` and distributed through versioned GitHub Release assets.

- Overview, licenses, cache structure, and adding new datasets: see [`testing/assets/README.md`](../testing/assets/README.md).
- Fetch test assets into shared cache and link to worktree:
  ```sh
  python3 scripts/test_corpus.py fetch --all
  ```
- Verify local test fixtures against manifest checksums:
  ```sh
  python3 scripts/test_corpus.py verify --all
  ```

## Verification

### Gate cheat sheet

| Gate | What it checks | When to run it |
| --- | --- | --- |
| focused compile/test | the narrowest affected `:module:compileJava`, `:module:test --tests '<class>'` | during implementation |
| `devCheck` | production compilation, focused admission suites, plugin and module boundaries, code quality, duplicate imports, package layout, fatal-error containment, generated catalogs, dependency inventories, AST architecture rules, golden snapshots, localized changelogs, Python lint, shell lint and its fail-closed regression fixtures | pull-request CI gate; structural, metadata, quality, or hygiene changes |
| `checkIntegration` | `devCheck` plus packaged and cross-module behavior: async host-read foundation, Cubism Core API inventory/member/selector policies, plugin inspection runtime, first-party plugin metadata and READMEs, distribution protocol contract, preview bundle layout, packaged host-validation bundle checks, locale host-validation wrapper contract (`:testing:integration-tests:hostValidationScriptContractTest`), preview bootstrap bridge and plugin runtime, external plugin-template consumer check | when a change crosses module, packaging, or preview-agent seams |
| `checkCompletedCommit` | `checkIntegration` plus every subproject `test`, `:sdk:javadoc`, `spotlessCheck`, localized changelogs and selftest, official-plugin i18n completeness and README checks, SDK API baseline tool and current-surface check, plugin event reference determinism | `main`-branch CI gate; once, when a coherent change is ready to land |
| `checkRelease` | `checkCompletedCommit` plus supply-chain and release-artifact checks: ASM admission and resolved bytecode dependency graph, release tooling selftests, SDK exact-API audits for every anchored baseline — all historical baselines plus the newest live one — and linkage, market release metadata, Java/Windows installer and localization checks | release work only; requires `-PinstallerVersion=<release-version> -PturboismRelease=true` matching the framework version |
| host validation | exact-version Cubism runs through `validate*Host<version>` tasks (parameter, workspace, theme, clip-mask, PSD import, FPS, status bar, bounding-box overlay, separate save path); these tasks launch the shared Runner and need the Linux Proton environment | explicitly selected per affected feature and Cubism version; needs a separately installed licensed Editor; never part of a default aggregate |

### Build wiring

`build.gradle.kts` applies eight scripts from `gradle/`:

- `common-java.gradle.kts` — JDK 17 toolchain, the single framework-version source, and stable/beta/nightly channel identity for all modules.
- `module-boundaries.gradle.kts` — `checkModuleBoundaries`: dependency direction and forbidden import/package/host-UI-traversal scanning.
- `asm-admission.gradle.kts` — bytecode-tool supply chain: only `:runtime` may resolve the pinned ASM artifact; other bytecode libraries fail closed.
- `runtime-verification.gradle.kts` — plugin metadata validation and static host-selector verification CLIs.
- `sdk-api.gradle.kts` — SDK public-API baseline tooling and exact-version compatibility checks.
- `distribution-preview.gradle.kts` — preview bundle assembly plus distribution protocol and bundle-layout contracts.
- `verification.gradle.kts` — the aggregate gates in the table above, registered from the manifest `gates.txt`, plus the `@token` collections and the root `check` alias. The leaf tasks live in `gradle/verification/`: `code-quality`, `tooling-contracts`, `plugin-contracts`, `cubism-contracts`, `host-validation` and `release-gates`. A leaf change touches one small script; membership still has exactly one statement, `gates.txt`.
- `image-archive-validation.gradle.kts` — builds the test-only native PNG/float validators and checks they stay out of product artifacts.

`scripts/preview/` holds the local host-validation machinery those `validate*Host` tasks invoke: the `host_validation.py` admission queue and containment, packaging/launch scripts, and per-feature probes. It is opt-in, uses one UID-scoped queue root and host-admission lock, and is never installed or started by Gradle; see `scripts/preview/README-host-validation-scheduling.md`.

`scripts/sdk-api/` contains the SDK baseline CLI and class-file tooling.
Its mutation tests and Java fixture builder remain in `scripts/test/`.
`test_reviewed_releases.py` covers trust roots, record indexes, range consumers, and host tasks.
The R1, R2, and R3 suites retain their separate rule fixtures.

`checkShellLint` runs the missing-tool, lint-failure, format-failure, and clean-run fixtures before linting and format-checking tracked shell scripts.
The task preserves the former `checkShellLintRequiresShellcheck` rule and fails when `shellcheck` or `shfmt` is absent.
The four Java source gates remain separate because their inputs and harm contracts differ.
Duplicate imports covers all `src` trees; package layout covers SDK and runtime production sources.
Containment also covers generated templates; code quality also covers assets, tests, and tooling.

The supported host and validation environments are **native Windows x64** and **Linux**. Windows x64 runs the full Cubism Editor host validation directly; on Linux the same validation runs through Proton (Wine), and headless Gradle, lint and unit-test checks run under Xvfb. The shared tooling modules (`scripts/preview/hvq/`, `scripts/preview/host_validation_containment.py`) import and run on both host classes — POSIX-only primitives are optional, and containment selects the host's backend. The queue entry point and the Runner admission gate still require Linux (systemd user scopes, unified cgroup v2, `/proc`), so a native Windows host runs the offline gates and the Windows Job Object containment backend, not the scheduled queue.

Exact-host entry points per host class:

- **Linux + Proton**: `./gradlew validate<Feature>Host<version>` tasks, or the
  local admission queue (`python3 scripts/preview/host_validation.py list` and
  onward; see the [scheduling README](../scripts/preview/README-host-validation-scheduling.md)).
- **Native Windows**: package the feature's validation bundle
  (`bash scripts/preview/package-windows-<feature>-validation.sh`) and launch it
  with its packaged PowerShell launcher
  (`launch-cubism-<feature>-validation.ps1`, or the workspace BAT template);
  `-ProbeOnly`/`-ProbeAgent` never start Cubism. Keep one Cubism session per
  exact version because the queue's cross-session admission does not apply.
  The [scheduling README](../scripts/preview/README-host-validation-scheduling.md#native-windows-evidence-path)
  documents this path and its evidence contract.

### Running the gates

Verification is proportionate to the change. During implementation, run only the
narrowest affected compile or test task. Documentation, packaging metadata, and
pure configuration changes need no test run.

Examples:

```sh
./gradlew :sdk:test --tests '<affected test class>'
./gradlew :runtime:test --tests '<affected test class>'
./gradlew :plugins:<plugin>:test
```

`devCheck` is optional and reserved for slices that touch structural boundaries,
plugin metadata, code-quality ratchets, or repository hygiene:

```sh
./gradlew devCheck
```

The full automated repository gate is reserved for final acceptance of a
coherent change — before promoting to `main`, preparing a release, or when
explicitly requested. It is not a per-commit step:

```sh
./gradlew checkCompletedCommit
```

For local final acceptance, first integrate the intended remote base and finish
source changes, then run this gate on that tree. Run CI's workflow/source-coverage
guard and workflow pinning audit as well; they check that tests are reachable from
the declared commands and that `.github/workflows/` pins explicit OS runners and
Node 24 commit SHAs. On Linux, visible-AWT tests need a display:

```sh
python3 scripts/test/test_ci_coverage.py
python3 scripts/check-workflows.py
xvfb-run -a -s '-screen 0 1920x1080x24' \
  ./gradlew --no-daemon checkCompletedCommit --console=plain
```

Keep the command, revision (and dirty-file fingerprints if applicable), result,
and skipped-test reasons with the local evidence. Distinguish executed tests from
cached or up-to-date results. Later source changes need verification of the
affected surface; an earlier gate must not be reported as covering them.
Coordinate builds and formatting in a shared worktree so they do not race other
writers. For selected real-host checks, follow the
[local acceptance sequence](../scripts/preview/README-host-validation-scheduling.md#acceptance-sequence)
after offline verification, and keep machine-specific configuration and raw
evidence outside Git. Finish with the staged and outgoing hygiene checks above.

`checkRelease -PinstallerVersion=<release-version> -PturboismRelease=true` adds supply-chain, historical, Java-installer, and other release-artifact checks and is reserved for release-oriented work. The installer version must exactly match the framework version. Exact-host validation runs only when real-host evidence must be collected or at final feature acceptance; it requires a separately installed, licensed Live2D Cubism Editor and is never part of a default aggregate.

`:plugins:model-import-3d:test` includes contract tests that depend on gitignored local 3D model fixtures (`artifacts/cat-textured/`, `artifacts/apple-textured/`, `artifacts/cube-textured/`, `artifacts/plane-textured/`) and hash-pinned inputs (`build/model-import-3d-inputs/cube-985496727e50/cube.glb`). When these assets are absent (e.g. on CI or fresh checkouts), the affected tests skip via JUnit `Assumptions`. To stage assets locally, symlink `artifacts/` and `build/model-import-3d-inputs/` from a provisioned workspace or set `TURBOISM_IMPORT_3D_ARTIFACTS` / `TURBOISM_IMPORT_3D_INPUTS` (or `TURBOISM_IMPORT_3D_FIXTURES`). Pass `-Pturboism.requireImport3dFixtures=true` (or set `TURBOISM_REQUIRE_IMPORT_3D_FIXTURES=true`) to require fixtures and fail if any are missing.

## Cubism version adaptation

Version adaptation is an acceptance condition for every feature, fix, and
first-party plugin — never implement for a few versions and move on.

- **Cover every reviewed version.** The target is the full set admitted in
  `runtime/.../ReviewedHostArtifacts.java` (`CUBISM_*_VERSION` constants).
  Exclude a version only when bytecode evidence proves that Cubism release
  lacks the feature, and record the evidence in
  `compatibility/cubism/version-boundaries.json` or
  `scripts/version-monotonicity-exceptions.json`.
- **Patch lines are monotonic.** Inside one minor line a newer patch's
  capability set is a superset of every older patch's (5.3.04 ⊇ 5.3.03 ⊇
  5.3.02 …). The R2 patch-closure check inside `checkReviewedReleases` in
  `devCheck` enforces upward closure across verification records, annotations,
  class pins, validation tasks, and literal sets; sanctioned violations live in
  `scripts/version-monotonicity-exceptions.json` with a `pending` owner or
  `evidence`.
- **Derive, do not hand-write.** Review a selector or record on one reference
  version, then propagate with
  `python3 scripts/dev/cubism_version_matrix.py propagate --family <F> --from <V> --to all`;
  resolve obfuscated-name differences with `scripts/dev/cubism_symbol_map.py`,
  and record a per-version reason for every version the propagation cannot
  reach. New literal version sets in production sources
  (`Set.of("5.x.yy", …)`, `SUPPORTED_VERSIONS`, dispatch tables) must be
  registered in `scripts/reviewed-release-literal-exceptions.json` with a basis
  and reason — the R3 literal-set check inside `checkReviewedReleases` fails on
  unregistered or stale entries.
- **Annotate SDK API.** New public types and methods under
  `dev.turboism.sdk.cubism` must carry `@CubismEditor` — on the member or on
  its owning type. Exact `value` lists admit only the named reviewed
  versions; `from`/`to` ranges can also satisfy unreviewed
  compatibility-admitted hosts; `exclude` always removes a version. The
  legacy backlog is frozen in
  `sdk/api-contracts/cubism-annotation-baseline.json`; `checkSdkCubismEditorAnnotations`
  blocks new gaps and shrinks as the backlog is annotated.
- **First-party plugins** get their supported-version set derived from
  declared capabilities and SDK usage — it lands in the generated block of
  each `plugins/*/README*`, in `build/generated/compatibility/cubism/compatibility-matrix.json`,
  and in the packaged `META-INF/turboism/cubism-versions.json` sidecar.
  After any coverage change run
  `python3 scripts/generate_compatibility_matrix.py`; `checkCompatibilityMatrix`
  rejects stale tracked output and materializes the untracked matrix in one pass.
- **Real-host confirmation is representative, not exhaustive.** Validate on
  the lowest and highest patch of each affected minor line, and run the
  offline preflight `:runtime:admissionPreflightTest` first.

### Test suite expectations

Prefer behavioral regression tests over structural probes. Extend an existing
test class that already covers the contract instead of opening a new class for
every small change; delete or merge tests that only duplicate existing coverage.
Admission, profile, and hook-installer tests pin bytecode-injection contracts
per exact host artifact; treat them as behavioral safety tests and preserve
their asserted contracts when consolidating.

The public SDK has one tier. `@CubismEditor` and exact command catalogs describe Editor-version availability; permissions, session state, verified adapters, and capabilities remain separate runtime checks.

New optional plugin-facing services land on `PluginContext#services()` and `PluginService` instead of gaining a `PluginContext` accessor: add the `PluginService` member and resolve the service through the directory — the context's core contract does not grow per feature. Pre-directory accessors stay as deprecated bridges for binary compatibility; do not remove them.

`PluginServiceDirectory#get` returns `null` when a service is absent, so never leave a bare `get` result to be dereferenced. Use `require` where the service is required — it fails with a typed `PluginServiceUnavailableException`, the structured replacement for the old sentinel throw. Where the surrounding path must tolerate absence the way a pre-directory accessor did (deferred-use fields, fail-soft paths with their own catch), restore the service's `unavailable()` sentinel explicitly instead.

Do not commit generated runtime logs, prompts or transcripts, agent/tool output, local absolute paths, proprietary Cubism material, raw host traces, credentials, or verification claims without a reproducible tracked command or accepted evidence source.

Run repository hygiene checks before completing and pushing a change:

```sh
python3 scripts/test/test_check_remote_hygiene.py
python3 scripts/check_remote_hygiene.py --staged
python3 scripts/check_remote_hygiene.py --outgoing main..HEAD
```

Use `--all` only for an explicit audit of all reachable repository history, not as the normal completed-change or push gate.

## Build requirements

- **Java**: a JDK 17 toolchain is required (`java` and `javac` on `PATH`).
- **Host platform**: development and verification run on **native Windows x64**
  (full Cubism Editor host validation) and on **Linux** (the same validation
  under Proton, plus headless Gradle/lint/test runs under `xvfb-run`). Use
  `gradlew.bat` on Windows and `./gradlew` on Linux.
- **CI workflow guard**: `test_ci_coverage.py` needs PyYAML; CI pins
  `python3 -m pip install 'PyYAML==6.0.3'`.
- **Python lint**: `devCheck` runs `checkPythonLint` over `scripts/` and
  `validation/`, which needs the pinned ruff release
  (`python3 -m pip install "ruff==0.16.9"` or an equivalent `ruff` binary on
  `PATH`). The rule set lives in `tooling/ruff.toml`.
- **Python typecheck**: `devCheck` runs `checkPythonTypecheck` over all
  non-test Python scripts under `scripts/` (excluding `scripts/test/**` and
  `test_*.py`), enforcing zero errors across SDK, release, compatibility-matrix,
  and root governance scripts while pinning legacy `scripts/dev/` and
  `scripts/preview/` files to exact per-file ceilings in
  `scripts/test/python-typecheck-ratchet-allowlist.json`. It requires the pinned
  mypy release (`python3 -m pip install "mypy==2.4.1"` or an equivalent `mypy`
  binary on `PATH`). The gate and Python SDK stub tests fail closed when `mypy`
  is absent or mismatched, or when a ratchet ceiling is exceeded or stale.
- **AST architecture rules**: `devCheck` runs `checkArchitectureRules`, which needs the
  ast-grep CLI (`npm install --global '@ast-grep/cli'`). The gate fails
  closed when the binary is missing or an unrelated tool is first on `PATH`, so a
  missing install fails the gate instead of weakening it. See
  [`docs/architecture/ARCHITECTURE_GOVERNANCE.md`](../docs/architecture/ARCHITECTURE_GOVERNANCE.md) for the rule and codemod
  policy.
- **Shell lint and formatting**: `devCheck` runs `checkShellLint`, which requires `shellcheck`
  and `shfmt` 3.x (`apt-get install shellcheck shfmt` on Debian/Ubuntu,
  `brew install shellcheck shfmt` on macOS). The gate fails closed when either binary is
  missing instead of skipping, so install both before running `devCheck` or the final gates.
  Set `SHELLCHECK_BIN` / `SHFMT_BIN` to use non-default paths, and run `./gradlew formatShell`
  (or `bash scripts/check_shell_lint.sh --format`) to format managed shell scripts.
- **Git**: the cleanup and worktree gates shell out to `git`, so run them from a
  normal checkout with a configured identity.

See the project documentation at https://docs.turboism.dev for the current
architecture and contributor guidance.
