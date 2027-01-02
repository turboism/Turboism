# Architecture governance: boundaries, AST transforms and golden snapshots

## Scope and dependency direction

Existing `checkModuleBoundaries`, `checkPluginBoundaries`,
`checkPluginPermissionAudit`, `checkDependencyInventory`,
`checkAxiomaticDesignMatrix`, and SDK ABI gates remain authoritative. Do not
replace type-aware or compiled-class checks with AST search, and never claim
runtime functional independence from static dependency acyclicity alone; cross-plugin
and shared-host functional effects are governed separately in
`docs/architecture/AXIOMATIC_DESIGN.md` and `docs/architecture/design-matrix.json`
(harm mode if absent: unreviewed shared-state coupling, parameter lock bypass, or
feedback loops ship while static module graphs remain acyclic).

Pure kernel extraction (`:persistence-core` and `:compatibility-policy`) is
already complete; any further runtime split requires a prior import and
dependency-cycle inventory (`docs/architecture/DEPENDENCY_INVENTORY.md`) rather
than ad-hoc module fragmentation. No extracted kernel may reference the
composition layer or Cubism host to implement persistence or policy—keep
`:runtime` and host adapters responsible for host IO.

## Solo-Maintainer Governance Principles

This repository is maintained by one person. Governance therefore optimises for
*decisions that stay reviewable by their author tomorrow*, not for distributed
ownership ceremony. Three consequences:

1. **The Cubism version surface is the primary target.** Cubism Editor 5.2+ is
the supported host line, and **5.2.03 and 5.3.02+** are the Tier-1 deep
adaptation targets: they are where exact-version adapter work, host validation
runs and SDK parity claims must be proven. The older 5.0.x/5.1.x adapters stay as
shipped compatibility, not as places to invest new capability. Any claim about a
version outside the listed set fails closed rather than degrading silently.
2. **Framework first, then first-party plugins, then third-party plugins.** The
priority order is framework > first-party plugins > third-party plugins: the
first-party plugin set under `plugins/` is the supported consumer every change
must serve, and third-party plugin support is wanted but ranks lowest — it is
not frozen, and it is welcome wherever it falls out of framework work, because
stable SDK contracts, uniform unavailability semantics and documentation serve
it for free. Ecosystem-only mechanisms — marketplace submission rules,
sandboxing for untrusted authors, ABI guarantees beyond the SDK compatibility
policy — stay unbuilt until an actual external plugin consumer exists.
Speculating about a plugin ecosystem with no consumer produces API surface that
cannot be validated, and API surface is the most expensive thing here to
retract, so new SDK surface still needs a first-party consumer.
3. **Every verification gate must justify itself.** A new gate cites a concrete
user-harm mode — what breaks for a user if the gate is absent — or a specific
past incident with a date. "It would be good practice" is not a citation, and a
gate that cannot name its harm gets removed rather than maintained. All aggregate
gates are declared in exactly one manifest, `gradle/gates.txt`, and registered in
exactly one file, `gradle/verification.gradle.kts`; a new task registered anywhere
else is either a leaf helper or a wiring mistake, and
`scripts/test/test_ci_coverage.py` asserts the manifest stays complete. The leaf
tasks live in `gradle/verification/*.gradle.kts` by domain, so a leaf change does
not touch the file every branch edits; the contract scans that directory
recursively and fails if any script there re-opens an aggregate.

Review routing follows from the same reasoning: `.github/CODEOWNERS` is a single
default rule because a per-path table of the same owner carries no information.
The paths that need care are protected by the gates above, not by a routing list.

## ast-grep contract

`@ast-grep/cli` is required by `devCheck`.

```bash
npm install --global @ast-grep/cli
python3 scripts/check_ast_grep.py
# Review a scoped rewrite without applying it:
ast-grep scan --rule tooling/ast-grep/codemods/java17-empty-list.yml plugins/mcp
# Apply an explicitly reviewed rewrite interactively:
ast-grep scan --rule tooling/ast-grep/codemods/java17-empty-list.yml plugins/mcp --interactive
```

The AST JVM-termination rule exempts only
`plugins/mcp/src/main/java/dev/turboism/plugin/mcp/TurboismMcpBridge.java`:
it is a separately launched stdio bridge process whose fatal exit does not
terminate Cubism. This is not a general exception for the MCP in-host plugin.

The codemod directory is intentionally **excluded** from lint rule discovery.
No agent may call `--update-all` on a whole repository without a scoped file
list, a diff review, and subsequent compilation/tests. For nonlocal Java symbol
renames and type-sensitive rewrites, use a type-aware refactoring tool.

## Golden snapshot contract

`testing/fixtures/snapshots/manifest.json` is the immutable fixture inventory.
`checkGoldenSnapshotManifest` ensures each file is listed once with a stable SHA-256,
and `checkGoldenSnapshotManifestSelfTest` proves the checker rejects a changed hash,
an unlisted, missing or symlinked fixture, an escaped path and a bogus provenance
instead of passing silently.
`persistenceGoldenSnapshotsTest` replays the complete manifest using the real
RuntimeConfigRepository and RuntimeTypedPluginConfigRegistry. These are
independent offline tests, with no Cubism installation requirement.

Current fixtures only cover **synthetic v1 format examples**, not user archives
or all historical release versions. Release-derived samples must be captured,
sanitized, and provenance-reviewed separately, never invented.

Every new persisted schema version should add a fixture and expected semantic
assertions before production changes merge. Never change previous bytes to
make a failing migration pass. Tests must distinguish stored values from
fallback defaults and verify both repeated reads and byte-preservation on failure.

The next phase must cover actual release-generated documents, plugin-specific
storage, installation journals and signed update receipts (without changing signed
bytes). Do not claim atomic replacement alone is a transactional backup.

## Recovery point contract

A destructive migration may not replace the only copy of a user's stored bytes.
`TypedConfigDocumentStore` therefore captures a **recovery point** immediately
before the first read-time or write-time migration replaces a typed config
document; `RuntimeTypedPluginConfigRegistry` calls it on both paths, and no other
code path needs it.

- **Location and shape**: `<config root>/.recovery-points/<document path>.recovery/`
  holding `<schemaVersion>-r<revision>-<sha256>.bak`. The file *is* the document
  bytes, byte for byte, in the existing `turboism-typed-config-v1` envelope; the
  name records the state it holds and the SHA-256 of its content. No second
  format is introduced and no document format changed.
- **Atomic replace**: a point is written through the same owner-only temporary
  file, fsync and atomic rename as a document, so it is either absent or
  byte-identical — never partial. A crash before the rename leaves the old
  document, a crash after it leaves the new one; both are complete images.
- **Bounded retention**: at most `RECOVERY_POINT_RETENTION` (3) points per
  document, oldest document state pruned first, never the point just captured.
  Pruning runs only after a durable capture and is best effort: an extra retained
  copy cannot lose bytes, so it must not turn a capture into a failure.
- **Fail closed**: a capture that fails — unusable recovery area, unreadable
  document, or a concurrent writer that changed the bytes since they were read —
  aborts the migration with `PERSISTENCE_FAILED` and leaves the document
  untouched. A migration never proceeds on the strength of an older point.
- **Not a new single point of failure**: `read` never consults the recovery area,
  so a damaged or unwritable recovery area cannot take readable documents
  offline; it fails only the migrations that need it, and reports them. A damaged
  point with a matching name is rewritten on retry, never trusted.
- **Recovery**: restoring a point is a plain atomic write of those bytes back to
  the document path, after which the production reader returns the pre-migration
  schema version, revision and values. Recovery is deliberately not automatic:
  an automatic rollback would need a policy decision that this contract does not
  make.

Fault-injection evidence lives in `TypedConfigRecoveryPointTest` (IO errors,
interruption before and after the replacement rename, concurrent writers, symlink
and path-replacement attacks, damaged points, retention) plus the migration
regressions in `RuntimeTypedPluginConfigRegistryTest` and the immutable-fixture
replay in `PersistenceGoldenSnapshotsTest`. Every case asserts that the
pre-migration bytes stay recoverable. All of it runs offline, without a Cubism
host or an installed Editor.

Still open (requires evidence or an explicit release decision, tracked in `#69`):
release-derived fixtures with provenance, the legacy global `config.json` path
(it has no read-time migration yet), plugin install/enable journals, launcher
state and signed update receipts.

## Self-update maintenance red line

Self-update is the recovery channel for every shipped build. A defect in this
surface strands installed users on an old version and forces manual reinstalls.
Concrete incidents that justify this red line:

- `2026-12-07` (`#442`) and `2026-12-08` (`#462`): Windows UAC split-token ACL
  and owner-equality checks blocked non-elevated installs and receipt loads
  under `BUILTIN\Administrators`-owned roots (such as `G:\Turboism`).
- `2026-12-07` (`#451`): Expired dead `LAUNCHING` leases were not reaped,
  stalling subsequent self-update launches.
- `2026-12-08` (`#461`): Passing bundled plugin IDs through NSIS string
  variables exceeded `NSIS_MAX_STRLEN=1024`, aborting full-installer recovery
  before payload writes.

### Protected self-update surface

Treat the following paths as a frozen core:

- `runtime/src/main/java/dev/turboism/update/**`
- `runtime/src/main/java/dev/turboism/core/io/PrivateAclSupport.java`
- `packaging/windows-installer/bootstrap-receipt.ps1`
- `packaging/windows-installer/launch-cubism-turboism.ps1`
- `packaging/windows-installer/cubism-launch-common.ps1`
- `packaging/windows-installer/configure_turboism.ps1`
- `packaging/windows-installer/installer.nsi`
- `packaging/windows-installer/assemble-release.sh`
- `packaging/framework-update-layout.json`
- `scripts/release/**`

### Mandatory rules

1. **No drive-by refactors.** Do not edit protected self-update files inside
   unrelated feature, style, or cleanup pull requests. Isolate every
   self-update change in its own focused pull request.
2. **Preserve backward compatibility on all persisted contracts.** Never
   rename, remove, or narrow schema versions, fields, enum values, or file
   layouts for `update-state.json`, `update-preferences.json`,
   `installed-receipt.json`, `installed-build.json`, or `LAUNCHING` leases
   without keeping read and recovery compatibility for previously shipped
   releases.
3. **Preserve Windows UAC and NSIS boundaries.** Never tighten Windows ACL or
   owner checks to reject UAC split-token pairs (`BUILTIN\Administrators` root
   with active interactive user child, or vice versa). Never pass unbounded
   lists through NSIS string variables or `nsExec` command lines.
4. **Declare compatibility, rollback, and verification in every PR.** Any pull
   request that modifies the protected surface must state:
   - backward-compatibility impact on older installed builds;
   - rollback or recovery behavior when apply or startup fails;
   - verification evidence covering `GoldenUpdateStateSnapshotsTest`,
     `SignedReceiptAndUpdateJournalCompatibilityTest`,
     `FrameworkInstallationReceiptLoaderTest`, `FrameworkUpdateApplierTest`,
     `FrameworkUpdateNextLaunchTest`, `PrivateAclSupportTest`, and affected
     Windows installer or receipt checks.

## Delivery and merge policy

`devCheck` runs `checkArchitectureRules`, `checkGoldenSnapshotManifest` and the
focused JUnit golden test; `checkCompletedCommit` and `checkRelease` run
the static checks as well, and the normal runtime test suite includes the golden
JUnit class. `scripts/test/test_ci_coverage.py` asserts they stay declared in
`gradle/gates.txt`, so a gate cannot be dropped silently.

`.github/CODEOWNERS` is a single default rule for the sole maintainer. Ownership
of persistence formats, migrations, API baselines, verification wiring and the
governance tooling is recorded here and enforced by gates; see
"Solo-Maintainer Governance Principles".

`checkRelease` combines `checkCompletedCommit` with `checkReleasePackaging`.
Ordinary CI owns the former; the channel workflow executes the latter once
before validating each channel's packages. The CI coverage contract verifies
the combined task closure, preserving the full release gate without repeating
the completed-commit suite in each channel job.

Main is enforced by the repository ruleset `protect-main` (id 26441981,
`refs/heads/main`, active, no bypass actors), declared in
`tooling/rulesets/main-ruleset.json`:

- merges must arrive through a pull request (`required_approving_review_count: 0`,
  stale reviews dismissed on push, all merge methods allowed);
- **GitHub Merge Queue (`merge_queue`)** is enabled on `refs/heads/main` with
  `grouping_strategy: "ALLGREEN"`, `check_response_timeout_minutes: 60`
  (matching `.github/workflows/ci.yml` `timeout-minutes: 60`),
  `min_entries_to_merge: 1`, `max_entries_to_build: 5`,
  `max_entries_to_merge: 5`, `min_entries_to_merge_wait_minutes: 5`, and
  `merge_method: "SQUASH"`;
- `devCheck` and `scan reachable history` must pass on both `pull_request` and
  `merge_group` — so every queued PR is validated against a temporary merge
  commit built on the latest `main` (executing the full
  `:buildSrc:test :buildSrc:spotlessCheck devCheck checkCompletedCommit` closure
  with `TURBOISM_SDK_API_BASE_REF` bound to `github.event.merge_group.base_sha`
  plus reachable-history scanning) before landing;
- branch deletion and force push (non-fast-forward) are rejected.

### Merge queue, eviction handling, and global ratchet coordination

The repository maintains 10 global architecture ratchet baselines
(`gradle/boundaries/ratchets.json`,
`tooling/ast-grep/handwritten-callsites-ratchet.json`,
`tooling/ast-grep/runtime-string-alias-dispatch-ratchet.json`,
`runtime/src/test/resources/dev/turboism/mapping/verification/host-handle-binder-ratchet.json`,
`runtime/src/test/resources/dev/turboism/mapping/verification/imperative-reflection-ratchet.json`,
`runtime/src/test/resources/dev/turboism/mapping/verification/field-reflection-ratchet.json`,
`runtime/src/test/resources/dev/turboism/mapping/verification/dynamic-proxy-ratchet.json`,
`scripts/boundaries/script-ratchets.json`,
`scripts/test/python-typecheck-ratchet-allowlist.json`, and
`scripts/test/python-test-typecheck-ratchet-allowlist.json`). Within
`gradle/boundaries/ratchets.json`, the `permissionConvergence` section (evaluated
by `PermissionConvergenceRatchetEvaluator`) additionally caps legacy
`PermissionChecked*.java` decorators and explicit domain branches so permission
checks converge on the declarative policy contract. Alongside the four bytecode
reflection ratchets under `runtime/src/test/resources/dev/turboism/mapping/verification/`,
the zero-exemption ASM9 gate `HostHandlesDeclarativeGateTest` enforces declarative
host handle binding and forbids direct reflective invocation or accessibility
bypasses across `:runtime` and `:bootstrap`. Without a merge queue,
concurrent PRs validated against a stale `main` SHA could merge out of order
and violate a newly tightened ratchet on `main` (for example, on 2026-12-29 a
stale-base merge broke `:checkArchitectureRules` on `main` and blocked 5
unrelated PRs until a follow-up sync PR landed).

With `merge_queue` active under `ALLGREEN`:

- **Stale-base ratchet regressions are caught before merge**: when PR B is
  queued behind PR A, the queue constructs a merge group commit containing PR A
  and re-runs `devCheck` and `scan reachable history`. If PR B exceeds a
  ratchet tightened by PR A, `:checkArchitectureRules` (or the relevant gate)
  fails in the merge group, GitHub evicts PR B from the queue, and `main` plus
  unrelated PRs stay green.
- **Timeout and eviction handling**: if a required check fails, exceeds the
  60-minute `check_response_timeout_minutes` window, or hits a Git merge
  conflict (including two concurrent PRs editing the same ratchet JSON file),
  the queue evicts the affected PR without merging it. Rebase or update the PR
  against the latest `main`, resolve any ratchet delta or conflict, and
  re-enqueue.
- **Declarative audit and trigger guard**: `scripts/sync_downstream_rulesets.py
  --main --mode audit` performs read-only drift detection against
  `tooling/rulesets/main-ruleset.json` (catching disabled `merge_queue`,
  parameter drift, or required-check changes), and `--main --mode apply`
  idempotently reconciles `protect-main` with an explicit admin token.
  `scripts/test/test_ci_coverage.py` verifies that every required status check
  declared in `tooling/rulesets/main-ruleset.json` maps to a workflow job with
  an unfiltered `merge_group:` trigger, PR-only concurrency cancellation, and a
  job timeout within `check_response_timeout_minutes`, preventing new required
  checks from stalling the merge queue. Path-filtered PR-only checks such as
  `Check plugin version bumps` (`.github/workflows/check-plugin-version-bumps.yml`)
  intentionally stay outside `protect-main`'s `required_status_checks` because
  they do not declare `merge_group:` and would stall queued entries.
- **Automated read-only drift audit (`.github/workflows/audit-rulesets.yml`)**:
  runs once daily on `schedule`, on manual `workflow_dispatch`, and on `push`
  (`main`) or `pull_request` changes touching `tooling/rulesets/**`,
  `scripts/sync_downstream_rulesets.py`, or `.github/workflows/audit-rulesets.yml`.
  Every trigger runs `python3 scripts/sync_downstream_rulesets.py --main
  --validate-config` and `python3 scripts/test/test_sync_downstream_rulesets.py`
  offline. On `refs/heads/main` (`schedule`, `workflow_dispatch`, and `push`),
  the workflow executes `python3 scripts/sync_downstream_rulesets.py --main
  --mode audit` using only the standard `GITHUB_TOKEN` with top-level
  `permissions: contents: read` (never storing admin tokens or running
  `--mode apply` in CI) and fails the job if live drift (exit code `1`) or an
  API error (exit code `2`) is detected.
- **Manual admin reconciliation after an audit alert**:
  1. Confirm `main` is green (`devCheck` and `scan reachable history`) before
     enabling or updating `merge_queue`, so queued PRs are not evicted due to a
     pre-existing failure on `main`.
  2. Run `python3 scripts/sync_downstream_rulesets.py --main --mode audit`
     locally to inspect the reported diff against `tooling/rulesets/main-ruleset.json`.
  3. Reconcile `protect-main` (ID `26441981`) idempotently with an explicit
     repository-admin token:
     ```sh
     GITHUB_TOKEN="<admin-token>" python3 scripts/sync_downstream_rulesets.py --main --mode apply
     ```
  4. Re-run `python3 scripts/sync_downstream_rulesets.py --main --mode audit`
     (and optionally trigger `.github/workflows/audit-rulesets.yml` via
     `workflow_dispatch`) to verify `[IN_SYNC] turboism/Turboism (ruleset_id=26441981)`
     with exit code `0`.

There are deliberately **no bypass actors**. Every account with write access is
an administrator here, so a standing admin bypass would make the protection
nominal. The emergency exception is therefore an explicit, audited admin action:
edit or temporarily disable `protect-main` in the repository settings, land the
one change, and re-enable it. Treat that as an incident, not a workflow — main
stayed red for two hours on 2026-11-02 precisely because a direct push skipped
the gates.

Enabling "Require review from Code Owners" in the same ruleset is still pending a
second reviewer with write access; turning it on today would make the sole
owner's own pull requests unmergeable.

Verified: a direct push to `main` is rejected with `GH013 ... Changes must be
made through a pull request ... 2 of 2 required status checks are expected`.
Not yet verified: the required-check behaviour for a non-administrator
contributor (there is only one collaborator).

This document is the initial governance baseline. Track intended module splits
and follow-up evidence in issues rather than moving hundreds of classes blindly.
