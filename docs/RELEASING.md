# Releasing Turboism

## One product identity, three channels

The product uses one global `buildNumber` sequence and one source-bound build
workflow, `release.yml`, for `stable`, `beta`, and `nightly`. Version, channel,
number, source SHA and run attempt are fixed **before** packaging. Publishing and
R2 synchronization never rebuild, relabel, or allocate another number.

| Channel | Version | Trigger | Publication |
| --- | --- | --- | --- |
| stable | committed `X.Y.Z` | explicit candidate request | protected, explicit promotion |
| beta | committed base plus `-beta.N`, `-rc.N` or `-alpha.N` | explicit candidate request with version | protected, explicit prerelease promotion |
| nightly | `X.Y.Z-0.nightly.BUILD` | daily **04:20 Asia/Shanghai**, or manual request | automatic after every release gate passes |

The UTC schedule is `20 20 * * *`; GitHub scheduling is best effort, not an exact
start-time guarantee. Nightly compares its fixed main SHA with the **last fully
published, verified Nightly**. Unchanged source is skipped before number
allocation. Drafts and failed runs never advance the success baseline. An older
queued source cannot replace a newer published source. First use builds if no
Nightly exists. A released stable base moves the Nightly base to at least its next
patch, without changing the committed product version or consuming stable versions.

### Local development and identity inspection

A local build is not a fourth update channel: it has a selected target channel,
but defaults to `buildKind=local` and no official number. It never contacts the
update service to guess its own identity, and never increments the ledger.

```bash
# Print resolved settings without packaging, publication, or number allocation
./gradlew -q printBuildInfo
./gradlew -q printBuildInfo -PturboismChannel=beta -PturboismVersion=0.43.10-beta.1
./gradlew -q printBuildInfo -PturboismChannel=nightly

# Build a local development agent (replace ./gradlew with .\gradlew.bat on Windows)
./gradlew :bootstrap:jar -PturboismChannel=beta -PturboismVersion=0.43.10-beta.1

# The Python wrapper also supports metadata inspection
python3 scripts/release/product.py inspect --channel nightly
python3 scripts/release/product.py info --jar /path/to/turboism-agent.jar
```

Normal local builds carry a `-SNAPSHOT` suffix. With no explicit preview version,
Beta uses `<base>-beta.local-SNAPSHOT` and Nightly uses
`<base>-0.nightly.local-SNAPSHOT`. `-PturboismRelease=true` removes SNAPSHOT for
packaging checks; it does **not** authorize publication or claim an official build.
Do not manually set `TURBOISM_BUILD_NUMBER`. Public numbers come from the CI ledger.

CI supplies `TURBOISM_BUILD_VERSION`, `TURBOISM_BUILD_CHANNEL`,
`TURBOISM_BUILD_NUMBER`, and `TURBOISM_SOURCE_REVISION` from one allocation.
Conflicting Gradle overrides, mismatched source, dirty numbered builds, and a
Nightly suffix different from its number are rejected. All channels use the same
runtime metadata resource; stale channel information invalidates Gradle inputs.
The frozen SDK and independent plugin versions are not product build counters.

### Request a source-bound candidate from a local terminal

Choose the next stable **base** in `gradle/common-java.gradle.kts`, prepare the
base's dated `docs/en/CHANGELOG.md` section and merge the intended source to main. Beta
release notes use that reviewed base section; Beta's precise prerelease version
is selected in the workflow input, not by rewriting the stable base for every try.
Do **not** push a public version tag to trigger a build.
Reviewed Simplified Chinese, Japanese and Korean notes for that base live in
`distribution/release-notes/<version>.json`, bound to the release `version` and
`schemaVersion`. A base without that file is published with its English notes
only. Nightly notes are generated from a frozen published baseline; they take no
reviewed file.

`distribution/release-notes/<version>.json` is the single source for localized changelog
text: `scripts/release/render_localized_changelogs.py` rewrites every
JSON-covered section of `docs/zh/CHANGELOG.md`/`docs/ja/CHANGELOG.md`/`docs/ko/CHANGELOG.md`
verbatim, keeps pre-JSON history and the `Unreleased` sections as committed,
and `checkLocalizedChangelogs` fails on drift. Never hand-edit a
JSON-covered section; sections predating the JSON scheme remain authored in
the localized files themselves.

```bash
# Default is a dry run; --submit actually dispatches GitHub Actions.
python3 scripts/release/product.py candidate --channel stable --submit
python3 scripts/release/product.py candidate --channel stable --from-beta --submit
python3 scripts/release/product.py candidate --channel beta --version 0.43.10-beta.1 --submit
python3 scripts/release/product.py candidate --channel nightly --submit
```

When a same-commit Beta candidate has already passed full `checkRelease` and native
Windows verification on `main`, `--from-beta` (or explicit `--from-beta-run` and
`--from-beta-attempt`) dispatches the fast Stable path in `release.yml`. Preflight and
the `build-fast-stable` job verify the Beta run, its `build` and
`windows-release-verification` job conclusions, and its `build-ledger` entry at the
exact source SHA. The workflow then allocates a new Stable `buildNumber`, reuses the
Gradle build cache to assemble native Stable packages, re-verifies all artifacts and
bundled plugins, and runs the normal signing and promotion steps. This path does not
relabel a Beta artifact and does not depend on expired Beta Actions artifacts.

The wrapper rejects local uncommitted files or HEAD different from remote main.
It does not push local changes. A manual Nightly request follows the same
changed-only check as the schedule and publishes only after a successful build.
Stable/Beta requests produce candidate artifacts, not public releases, and never
publish `turboism_sdk` wheels to PyPI.

Equivalent direct GitHub CLI (Bash/WSL; use PowerShell variable syntax on Windows):

```bash
git fetch origin
SOURCE_SHA=$(git rev-parse origin/main)
gh workflow run release.yml --repo turboism/Turboism --ref main \
  -f channel=beta -f version=0.43.10-beta.1 -f expected_source_sha="$SOURCE_SHA"
```

If main changes before dispatch, the SHA check fails rather than building a
moving target. Global allocation happens only after preflight. The candidate
identity is source SHA + workflow run ID + attempt; read its `build-identity.json`
for the actual number. Do not read the latest API number or the current counter
as if it belonged to this candidate. Re-run **all build jobs including the
allocator** when rebuilding; publication-only retries retain the original number.

Each candidate passes native Windows installer-configuration and updater checks
before packaging. The checks use temporary installations without Cubism. They
cover upgrade and shortcut recovery, installation receipt permissions, and
rollback when Windows locks a file.

### Explicitly publish Stable or Beta without rebuilding

Review the successful candidate's eight files, receipt and source identity.
Use the **original** source SHA and successful run attempt, even if main advanced.

```bash
python3 scripts/release/product.py promote \
  --run-id <candidate-run-id> --attempt <successful-attempt> \
  --source <original-source-sha> --submit
```

The wrapper dispatches `release-github-only.yml` into the
`production-release` environment. The publisher checks the candidate source,
run, channel, receipt, file bytes and tag before it publishes the framework.
Explicit promotion via `.github/workflows/release-github-only.yml` also owns
PyPI publication: when `PYPI_PUBLISH_ENABLED` is enabled, it publishes the
verified `turboism_sdk` wheel to PyPI only after `publish` succeeds.

Promotion also publishes Plugin Directory content. Before the framework
publication, the wrapper looks up the plugin candidate of the same source commit.
A candidate that staged plugin JARs is published first and verified, because the
publisher then writes the signed catalog. A candidate without staged content
publishes nothing. A failed, cancelled or expired candidate fails closed, so a
framework release cannot ship plugin content that never reached the Plugin
Directory. Pass `--plugins none` only for a deliberate plugin-free release.

The wrapper dispatches the plugin candidate workflow only when the source commit
has no candidate run yet, which keeps the check mandatory for every release.

A staged plugin candidate can also be published on its own, without a framework
release:

```bash
python3 scripts/release/product.py plugins \
  --run-id <plugin-candidate-run-id> --attempt <successful-attempt> \
  --source <plugin-candidate-source-sha> --submit
```

That command dispatches the same publisher with `framework_publish=none`, so only
the signed Plugin Directory catalog and its JARs change. Framework self-update
feed admission runs only for product candidates (`turboism-release-candidate-*`),
so dispatching `release-github-only.yml` for a plugin candidate with the default
`framework_publish=admit` also skips framework admission cleanly (explicit
framework-only flags such as `framework_publish=initialize` or
`framework_reactivate=true` are rejected during preflight before any remote
writes).

Stable remains a final release; Beta is always a prerelease and never GitHub's
stable latest. The publisher has no channel override: a Beta candidate cannot
become Stable by unchecking the GitHub prerelease box. A different embedded
version requires a new candidate and a newly allocated build number. The legacy
`release-publisher.yml` workflow, `turboism/turboism-updates`, and
`UPDATES_RELEASE_DISPATCH_TOKEN` are retired and superseded by
`release-github-only.yml` and `notify-release-api.yml`.

Retries resume the same immutable draft/tag/assets; never delete/move tags or use
`--clobber`. Conflicting bytes, a changed receipt or an incomplete already-public
release fail closed. Candidate artifacts expire after seven days; expiry is not
permission to skip verification. Failures before publication may reuse the same
intended product version; once a public tag exists it is bound to its candidate.

### Release API Worker pin travels with the release

`https://api.turboism.dev/v1/...` is served by the Worker in `distribution/`, deployed
from `deploy-release-api.yml` in `turboism/turboism-learn`, which pins one exact product
revision in `RELEASE_API_SOURCE`. Every release changes `distribution/changelog.json` and
`distribution/beta-changelog.json`, so the same release must move that pin to its own
`main` tip. A published release with an unmoved pin advertises the new version through
`releases/<channel>.json` while `/v1/changelog` still serves the previous bundle. The pin
is a root: bump it by committed edit only, to a commit whose
`node --test distribution/test/*.test.mjs` passes, and let merging the pinned file on that
repository's `main` dispatch the deployment.

### Runtime and update client contract

`META-INF/turboism/framework-version.properties` embeds `version`, `channel`,
`buildNumber`, `sourceRevision`, `buildKind`, `dirty`, and `displayVersion`.
`dev.turboism.core.FrameworkBuildInfo.current()` exposes the runtime identity;
`buildNumber()` is an `OptionalLong`, not a fabricated zero. Startup and About
read this same generated resource. Older version-only resources remain readable
with unknown number; missing/corrupt identity is reported as unknown.

The installed artifact's `channel` is distinct from a user's future
`updateChannel` preference. Changing update preferences does not mutate installed
identity. Compare the installed identity against the selected feed at
`https://api.turboism.dev/v1/releases/{stable,beta,nightly}.json`. A later build of
an older maintenance series must not silently downgrade a newer development line.
No updater/UI preference migration or automatic replacement of running Cubism files
is performed by this build-tooling change.

GitHub's published release triggers the existing OIDC notification and verified
R2 mirror. The completed product workflow also triggers notification because a
Release created with `GITHUB_TOKEN` does not itself start another ordinary workflow.
The 15-minute reconciliation remains the fallback. The new pipeline does not read
or update the legacy Updates service.

## Version and digest model

One rule governs every value below. An **independent root** changes only through
an explicit committed edit (or CI ledger allocation for `buildNumber`). A
**derived** value changes only when its root changes. No build step invents a
root. `./gradlew -q printBuildInfo` prints the resolved identity of the current
checkout.

### First-party plugins are independent of the framework version

A first-party plugin behaves exactly like a third-party plugin. Its `version` is
independent of `turboismFrameworkVersion`. Raising the framework version never
bumps an unchanged first-party plugin. A plugin bumps its own SemVer only when its
own packaged code, resources or descriptor contract changes. Compatibility between
framework and plugin is expressed only by `turboismApi` and the descriptor
`schemaVersion`.

Commit each new plugin version in `plugin.json` before release.
Framework bundles and Plugin Directory candidates use that version and the built JAR.
Both workflows reject versions below the signed catalog or changed content at its current version.
The framework publisher checks the catalog again before publication.

### The SDK surface is frozen per published base

`turboismApi` floors name a `MAJOR.MINOR.PATCH`, and `apiVersion` drops the
prerelease suffix. Two betas of one base therefore satisfy the same floor. A type
that appears only in the second beta still reaches a client that passes the floor
check, and that client fails to link the plugin. Ship SDK surface changes only in a
new base version. Bump `turboismFrameworkVersion` before the surface change lands.
`checkPluginApiFloors` fails while the declared base has a published tag whose
`sdk/api-contracts/current.txt` differs from the working tree.

### Version values and external digest anchors

SHA-256 digests are restricted to **external trust boundaries and external binary
identification**. Re-hashing entries inside an already-verified archive, hashing a
document inside itself, requiring hashes on local user scripts or local state
journals, and duplicating Git/CODEOWNERS tracking with committed hash ratchets are
prohibited.

Kind codes: **root** = independent version root; **derived** = derived or bounded
version value; **digest** = retained external trust-boundary or transfer digest.

| Value / Digest | Kind | Owner (declared in) | Consumer | Bump / Update rule |
| --- | --- | --- | --- | --- |
| `turboismFrameworkVersion` | root | `gradle/common-java.gradle.kts` | Gradle build, `FrameworkBuildInfo`, update pipeline | One committed `X.Y.Z` edit per Stable base. Never a build counter. |
| `buildNumber` | root | `build-ledger` branch (`allocate-build.yml`) | `FrameworkBuildInfo`, `UpdateDiscoveryParser`, installer | Monotonic global counter allocated once per CI source/run/attempt. Never hand-set. |
| Plugin `version` | root | `plugins/*/src/main/resources/META-INF/turboism/plugin.json` | `PluginDescriptorParser`, `PluginMarketService`, `RuntimePluginAutoUpdater` | Plugin's own SemVer (independent of framework version). Bump only when that plugin's packaged code, resources or descriptor contract changes. |
| Descriptor `schemaVersion` | root | same `plugin.json` | `PluginDescriptorParser` (`DescriptorSchemaTier`) | Monotonic. Increment only when the admitted descriptor field set changes. |
| `turboismReadmeSchema` | root | `plugins/*/README.md` front matter | `checkOfficialPluginReadmes` | Monotonic. Increment only when the README front-matter field set changes. |
| Format `schemaVersion` | root | each JSON contract (`turboism.mapping.pack`, `turboism.plugin.pending`, `turboism.runtime.config`, signed catalog, update manifest, incremental candidate, release notes) | format-specific reader/validator | One version per format, owned by its reader. Increment only with a reader that still accepts the previous version. |
| Managed runtime pins | root | `packaging/managed-graal.json` | `ManagedGraalRuntimeService`, Windows installer scripts | Bump version, URL and archive digest together. |
| SDK API baseline | root | `compatibility/sdk-api-since.json` (`baseline`) | `scripts/sdk_api_since.py`, `checkPluginApiFloors` | Fixed at `0.67.0`. Advance only with a documented re-baseline. |
| Runtime `version` | derived | `gradle/common-java.gradle.kts` + `TURBOISM_BUILD_VERSION` | `framework-version.properties`, JAR manifests, `FrameworkBuildInfo` | Derived from `turboismFrameworkVersion` (`-SNAPSHOT` locally unless `-PturboismRelease=true`). Never hand-edited. |
| `apiVersion` | derived | `turboismFrameworkVersion.substringBefore('-')` | `KernelPluginDiscovery` | Derived automatically; prerelease suffixes never lower it. The SDK surface of a published base stays frozen, so a floor separates bases. |
| Plugin `turboismApi` | derived | `plugin.json` (bounded `[floor, 1.0.0)`) | `KernelPluginDiscovery`, `PluginMarketService`, `checkPluginApiFloors` | Lower bound is the oldest SDK version providing every linked member; raise only when linking newer SDK APIs, then sync via `python3 scripts/sync_plugin_api.py --write`. |
| README `version`, `turboismApi` | derived | `plugins/*/README*.md` front matter | `checkOfficialPluginReadmes`, `checkPluginApiRanges`, market publisher | Exact copies of `plugin.json`. Never hand-edited independently. |
| `minimumUpdaterVersion` | derived | signed framework update manifest | `FrameworkUpdateApplier`, `UpdateManifest` | Advance only when installed clients below the floor cannot apply the target update format. |
| `turboismSdkVersion` | derived | plugin-template repository | `sync-from-turboism.yml`, template consumers | Written automatically from the published release tag. |
| `catalogVersion` | derived | signed plugin catalog | `PluginCatalogVerifier`, `PluginCatalogStateStore` | Strictly increasing monotonic counter emitted per catalog publication. |
| Framework update `manifestSha256`, entry `sha256`, `objectsSha256` | digest | update signature envelope, signed update manifest, incremental candidate descriptor | `UpdateManifestVerifier`, `UpdateManifest`, `FrameworkUpdateApplier`, `FrameworkInstallationReceiptLoader`, `distribution/incremental.mjs` | Written at update packaging/signing time. Authenticates untrusted CDN/R2 update transfers. |
| Plugin catalog `catalogSha256`, `artifact.sha256`, `descriptorSha256`, `files[].sha256` | digest | Ed25519-signed catalog envelope, `releases[].artifact`, `.tplugin` file list | `PluginCatalogVerifier`, `PluginMarketService`, `RuntimePluginAutoUpdater`, `LocalPluginPackageInspector` | Written by the Plugin Directory publisher/packager. Verifies downloaded plugin archives against the signed catalog. |
| External dependency & archive `sha256` | digest | `gradle/wrapper/gradle-wrapper.properties`, `gradle/verification-metadata.xml`, `packaging/managed-graal.json` | Gradle wrapper, Gradle dependency verification, `ManagedGraalRuntimeService`, Windows installer scripts | Pinned per external binary upgrade. Authenticates third-party downloads outside the repository. |
| Reviewed host artifact `sha256` | digest | `compatibility/cubism/reviewed-releases.json` | `ReviewedHostArtifacts`, `ReviewedHostContract`, `CubismHostCompatibilityResolver`, `CubismNativeIconResolver` | Authoritative inventory of reviewed Cubism releases (single whole-JAR declaration per release; do not hardcode counts); `scripts/generate_reviewed_releases.py` regenerates the Java table. |
| Release asset `.sha256` sidecars | digest | GitHub Release assets | `verify-release.py`, `mirror.mjs`, plugin-template `setup.sh` | Generated once at release packaging for transfer integrity. |

### Retired internal digests and reader compatibility

The following non-boundary digests are retired and must not be reintroduced:

- **Inner host re-hashing** — per-class `class-pins/*.json` digests (1,816 entries; replaced by target class-name lists + `ReviewedHostArtifacts` whole-JAR identity + ASM `MethodShapeSpec`), per-PNG `CubismNativeIconCatalog` digests (120 entries), `VerifiedInstall` close-time bytecode restoration re-hashing (`beforeSha256`), and performance-probe `performanceProbeAgentSha256` / `performanceProbeFixtureSha256` options.
- **Same-container & local script self-hashes** — `.tplugin` `packageHash` and `pluginDescriptorSha256`, user script `sourceSha256` in `ScriptRegistry`, and descriptor/catalog event `abiSha256` (`PublicEventAbi`). Event compatibility is governed by `(id, contractVersion, eventType)` and the shared SDK loader.
- **Local state & duplicate wire fields** — plugin staging journal `rawSha256`, update journal `agentSha256`, `installed-receipt.json` index `manifestSha256` (active receipt lives at `state/receipts/current/`), Windows launcher discovery `verifierSha256`, kernel report `digestSha256`, and independent `UpdateManifestEntry.contentId` storage (`"sha256:" + sha256` is derived when needed).
- **Git-redundant build & release ratchets** — `mapping-packs/draft/frozen.json`, mapping-pack `exactArtifactSha256` and `metadata.verificationRecordSha256`, verification `recordSha256` provenance plumbing, `release-notes/*.json` `englishSha256`, `sdk-api-since.json` `surfaceSha256`, `prerelease.py` `notesSha256`, `prepare-market-release.py` `contentSha256`, and `check_golden_snapshots.py` file `sha256` pins.

**Backward-compatibility rule**: Readers of persisted local state (`PendingPluginOperations`, `FrameworkUpdateApplier`, `FrameworkInstallationReceiptLoader`, `cubism-launch-common.ps1`, `ScriptRegistry`) and published contracts (`PluginDescriptorParser`, `PluginCatalogVerifier`, `PluginManifestReader`, `UpdateManifest`, `prerelease.py`) accept and ignore retired legacy fields when present, so installed upgrades and already-published catalog/archive entries continue to load without migration failures.

### Authoritative metadata inventories

Instead of hardcoding counts here, inspect the authoritative sources directly:

- **First-party plugins & descriptors**: `plugins/*/src/main/resources/META-INF/turboism/plugin.json` (`version`, `turboismApi`, `schemaVersion`, with runtime admission supporting descriptor schema versions 2–5).
- **External digest anchor families**: framework update manifests, signed plugin catalog, third-party download pins (`gradle/verification-metadata.xml`, `gradle-wrapper.properties`, `managed-graal.json`), reviewed Cubism host JARs (`compatibility/cubism/reviewed-releases.json`), and release `.sha256` sidecars (per-class and per-icon inner host digests are retired).
- **Mapping-pack evidence**: `compatibility/cubism/mapping-packs/draft/baseline/` and `overrides/`.

## Legacy coordinated and independent plugin publication

Run `publish-selected-plugins.yml` to build an independent Plugin release candidate.
The workflow compares each eligible plugin with its latest signed catalog release.
It stages new or changed plugin content and approved channel promotions.
Runtime compatibility resources count as plugin content.
Promote the plugin candidate by its run ID, attempt, and source SHA.
The publisher dispatches the Plugin Directory workflow and verifies the signed catalog and published JARs.

The protected publisher also accepts successful legacy product **push-tag** candidates.
Legacy GitHub-only calls can omit the attempt.
The legacy coordinated route requires its external service credentials and rejects manually dispatched product candidates.

The legacy orchestrator is planned by one public command and published by protected CI. The planner distinguishes four outcomes:

- `none`: published state already matches the candidate;
- `framework`: only the framework release changes;
- `plugins`: only one or more independent Plugin Directory entries change;
- `combined`: plugins are published and verified before the framework release.

The framework bundle roster and Plugin Directory roster are independent contracts:

- `packaging/release-plugins.txt` controls plugins bundled in the standard installer/archive (`TurboismInstaller-<version>.exe` and `turboism-<version>.zip`).
- `packaging/market-plugins.txt` controls which first-party plugins are published to the Plugin Directory (generating `packaging/market-plugins.json`).
- `packaging/market-plugins.json` is the Git-reviewed publication manifest with derived compatibility and channel metadata.

Each manifest entry carries a `publication` decision. `approved` lets the plugin enter the next
publication batch; `withheld` keeps it in the roster while blocking publication. Regeneration
preserves existing decisions and defaults every newly rostered plugin to `withheld`, so adding a
plugin to `market-plugins.txt` never publishes it. An approved plugin whose `required` dependency
is withheld fails staging unless the signed catalog already serves a compatible release.

Commit a new plugin version to promote a preview to Stable.
Catalog versions advance in order across channels, so a promotion needs a new version.
Staging leaves an unchanged Stable release in its existing channel.

A plugin bundled in the standard installer/archive is not thereby published to the Plugin Directory, and a plugin published to the Plugin Directory does not need to be bundled in the standard installer/archive.

## One-command dry run

Build the normal framework and market payloads first, then run:

```bash
python3 scripts/release/turboism-release.py release \
  --require-tag \
  --dist build/windows-installer/dist \
  --market-dir build/market-release \
  --plugin-directory-repo /path/to/turboism-plugin-directory
```

The command writes canonical JSON under `build/release-orchestrator/` and prints the detected `intent`. It does not mutate remote state by default. Repository paths are runtime arguments and are never written into the release documents.

Individual phases are also available:

```bash
python3 scripts/release/turboism-release.py build --require-tag --dist <dist> --market-dir <market-dir>
python3 scripts/release/turboism-release.py plan --candidate <candidate.json> --plugin-directory-repo <directory-repo>
python3 scripts/release/turboism-release.py verify --plan <plan.json>
```

For reproducible tests, `plan` accepts JSON observations instead of contacting services:

```bash
python3 scripts/release/turboism-release.py plan \
  --candidate <candidate.json> \
  --github-observation <github.json> \
  --updates-observation <updates.json> \
  --catalog-observation <catalog.json>
```

A missing or unreadable canonical service is an error when its state is required; it is never interpreted as “unchanged”.

## Production boundary

Local production mode does not upload files directly. It dispatches the protected publisher workflow for the exact source revision and plan. The one-command path accepts the same completed candidate run identity:

```bash
python3 scripts/release/turboism-release.py release \
  --require-tag \
  --dist <dist> \
  --market-dir <market-dir> \
  --plugin-directory-repo <directory-repo> \
  --candidate-run-id <completed-actions-run-id> \
  --production \
  --confirm publish:<40-character-source-sha>
```

A previously generated plan can be dispatched or resumed without rebuilding:

```bash
python3 scripts/release/turboism-release.py publish \
  --plan <plan.json> \
  --candidate-run-id <completed-actions-run-id> \
  --production \
  --confirm publish:<40-character-source-sha>
```

Generic `--yes` confirmation is intentionally unsupported. The run ID must identify a completed allowlisted candidate workflow whose exact source SHA and immutable Actions artifact match the plan. The protected workflow must re-fetch all remote observations before each mutation.

## Immutable release rules

- The public SDK surface of a published base is immutable. A new type or member requires a new `MAJOR.MINOR.PATCH`, because a `turboismApi` floor cannot separate two betas of the same base.
- A framework version has exactly eight GitHub Release assets: the standard Windows installer (`TurboismInstaller-<version>.exe`), portable package (`turboism-<version>.zip`), and their SHA-256 sidecars, plus the SDK and event-processor JARs and their sidecars. Both standard packages contain all bundled plugins and the staged SDK JAR. Users can install a compatible GraalVM runtime from Turboism Settings. The public download API accepts only this standard EXE/ZIP layout. The standalone SDK JAR matches the staged SDK JAR byte for byte.
- The SDK and event-processor pairs are GitHub-only developer artifacts: they never enter the Updates `release.json` media contract, the distribution API's two public downloads, or the R2 mirror. The candidate binds them under `framework.developerArtifacts` separately from the four product files and checksums.
- Framework self-update documents and payload objects are not GitHub Release assets and do not change this count or the EXE/ZIP whitelist; they are admitted into R2 through the authenticated path in `distribution/INCREMENTAL.md` ("Production service"), before the release is published.
- The reviewed Updates `release.json` is transferred as a digest-bound Actions artifact and is never a ninth GitHub Release asset.
- Existing assets and versioned R2 objects are reused only after exact name, size, and SHA-256 equality.
- Trust model: GitHub Release `.sha256` sidecars and the plugin-template `setup.sh` sidecar check are same-origin integrity checks (they catch corruption, not tampering). Independent anchors are the Ed25519-signed framework update manifest, the Ed25519-signed plugin catalog, pinned Gradle verification metadata / wrapper `distributionSha256Sum` / ManagedGraal archive pins, reviewed whole-JAR host digests (`reviewed-releases.json`), and R2 write verification.
- Same-version different bytes fail with a version-not-bumped error. Assets are never overwritten.
- Partial publication is resumable by uploading only absent immutable objects.
- Plugin versions are independent of the framework version.
  The installer and Plugin Directory carry the version from the committed descriptor.
  Commit a version above the latest catalog release when plugin content changes.
  Add a matching README changelog entry.
- Plugin publication uses immutable GitHub Releases and a verified Ed25519-signed catalog v2.
- Combined releases publish and publicly verify plugins first, then framework GitHub assets, then R2 immutable files. Mutable channel pointers are updated last.
- v0.42.0 is an immutable baseline and must not be edited or backfilled with fabricated historical counts.

## Resume state

The orchestrator writes three contracts outside source history:

- `turboism.release-candidate`: verified local identities;
- `turboism.release-plan`: immutable decision and ordered steps; its canonical hash is `planId`, a consistency check that detects a resumed state drifting from the plan, not a tamper defense;
- `turboism.release-state`: mutable attempts and verified remote step results.

Resume refuses a state whose `planId` or step set differs from the plan. When a protected publisher run already uploaded `turboism-release-plan-<planId>`, a manual resume recovers and validates that exact Actions artifact instead of deriving a different plan from partially published remote state.

## Required release gates

Before publication CI must run:

```bash
python3 scripts/check_remote_hygiene.py --all
./gradlew --no-daemon checkRelease -PinstallerVersion=<version> -PturboismRelease=true --console=plain
bash packaging/windows-installer/assemble-release.sh <version>
python3 scripts/release/verify-release.py \
  --version <version> \
  --dist build/windows-installer/dist \
  --release-plugins packaging/release-plugins.txt \
  --windows-stage build/windows-installer/staging
```

Release notes are always extracted from the exact version section of `docs/en/CHANGELOG.md`.

## Credentials and repository hygiene

Core release behavior belongs in tracked scripts, tests, and workflows. Do not place release decisions or credentials in `AGENTS.md`, `.claude/`, local specifications, or operator prompts. Optional user-level automation may only invoke this CLI.

The candidate build never receives signing keys or Cloudflare credentials. Its separate framework signing job uses
the dedicated key in `framework-release-signing`; the protected `release-github-only.yml` publisher uses R2
credentials from `production-release`. Both environments are limited to main. The Plugin Directory signing key
remains in the Plugin Directory's own signing environment and is not framework signing authority.

### Host-table 21-JAR verification token (`CUBISM_HOST_ARTIFACTS_TOKEN`)

Full candidate releases in `.github/workflows/release.yml` require the reusable `.github/workflows/host-table-jar-verification.yml`
gate with literal `require_token: true` (fail-closed) and `secrets: inherit`, keeping `release.yml` free of direct
`${{ secrets.* }}` references. The same repository-level Actions secret is also inherited by `ci.yml` (`require_token: false`)
and `commit-hygiene-sync.yml`.

- **Minimal permissions**: Provision `CUBISM_HOST_ARTIFACTS_TOKEN` as a repository-level Actions secret in `turboism/Turboism`
  using a GitHub App installation token installed solely on the private `turboism/cubism-host-artifacts` repository with
  `contents: read` (or an equivalent Fine-Grained Personal Access Token restricted to `turboism/cubism-host-artifacts` with
  `Contents: Read-only`). Never grant write permissions or access to additional repositories.
- **Rotation and read-only dry-run verification**: After configuring or rotating `CUBISM_HOST_ARTIFACTS_TOKEN`, validate
  token connectivity and the full 21-JAR check on `main` without modifying `release.yml`, allocating a build number, or
  publishing any artifacts:

```bash
gh workflow run host-table-jar-verification.yml --repo turboism/Turboism --ref main
```

The manual `workflow_dispatch` entry point is restricted to `turboism/Turboism` `refs/heads/main`, defaults
`require_token` to `true`, binds `source_sha` to the immutable `github.sha`, and executes
`./gradlew --no-daemon verifyReviewedCubismArtifacts checkCubismVersionCoverage -PturboismRequireCubismJars=true --console=plain`.
Confirm that the run succeeds without emitting the missing-token notice or fail-closed error summary.

### Updating repository rulesets via GitHub CLI

When managing repository rulesets with the GitHub CLI (`gh`), REST `PATCH /repos/{owner}/{repo}/rulesets/{id}`
can return `404` under the `gh` OAuth token even when `GET`, `POST`, and `DELETE` succeed on the same resource.
Update existing rulesets through the GraphQL `updateRepositoryRuleset` mutation (via `gh api graphql`) instead.

## Global build ledger

The reusable `allocate-build.yml` workflow atomically reserves a number in the
independent `build-ledger` branch using fast-forward-only Git updates. Never merge
this branch into product source or use a per-workflow `run_number` as the global
counter. Repeated allocation of the same source/version/run/attempt is idempotent;
a rebuild attempt is new and failures may leave harmless gaps.

Numbered product JARs and the Java installer carry `Turboism-Version`,
`Turboism-Channel`, `Turboism-Build-Number`, and `Turboism-Source-Revision`.
`build-identity.json` stays in the Actions candidate artifact, not a ninth
public Release asset. Protected promotion checks it against the ledger, JAR manifests,
and the embedded runtime resource, and publishes the matching machine-readable
receipt in Release notes. Historical releases keep `buildNumber: null`.

## Standalone plugin template repository sync

The public GitHub Template repository
[`turboism/turboism-plugin-template`](https://github.com/turboism/turboism-plugin-template)
is standalone and serves as the single source of truth for the plugin template.
No cross-repository secret or push step runs from `turboism/Turboism`: instead,
`.github/workflows/sync-sdk-version.yml` runs inside the template repository (on
a daily schedule and via `workflow_dispatch`):

1. Resolves the latest published `stable` (or requested `beta`/tag) release from
   `https://api.turboism.dev/v1/releases/<channel>.json` (falling back to the
   GitHub Releases API).
2. Updates `turboismSdkVersion` in `gradle.properties` and the version lists in
   `src/main/resources/META-INF/turboism/cubism-versions.json` when a newer
   release is published.
3. Opens a pull request against `main` using the template repository's own
   `GITHUB_TOKEN` without overwriting template source files.

### Framework update signing and publication

When `FRAMEWORK_UPDATE_SIGNING_ENABLED=true`, Stable, Beta, and Nightly candidates bundle the reviewed public keyring
and client policy before the agent is assembled. The protected signing job signs the exact numbered payload, packages
the initial installation receipt in both the ZIP and EXE, and rechecks the final bytes. The minimum updater version is
the first compatible enabled release and must remain supported by earlier installed clients as subsequent targets
advance.

Stable and Beta promotion defaults to `framework_publish=admit`, which stages immutable objects, obtains a real GitHub
OIDC identity, and verifies public reachability before completing the GitHub release. Use `framework_publish=initialize`
for the first candidate of a channel, or `framework_publish=none` (`--framework-publish none`) to publish only the full
packages. Nightly publication runs through `.github/workflows/framework-nightly-publish.yml` in `production-release`,
where the Release API scopes `release.yml` OIDC tokens strictly to the `nightly` channel.
The setup and package contract are documented in
[BOOTSTRAP_RECEIPT.md](../packaging/windows-installer/BOOTSTRAP_RECEIPT.md).

`writeFrameworkPayloadInventory` is an explicit, unsigned build-inventory task for
numbered, clean CI builds. It depends on `stageInstallerPayload` and writes
`build/windows-installer/generated/framework-payload-inventory.json` from the
explicit Windows package roots and the resolved Graal build output. It does not
sign, upload, or change the ordinary release asset contract. Its inventory is a
trusted build input, **not** a receipt proving ownership of a user's installation.

The offline producer accepts the existing release candidate and allocated build
identity receipt from that same protected build, its standard Windows ZIP, and
that inventory:

```sh
python3 scripts/release/build-framework-update.py \
  --candidate CANDIDATE_JSON --receipt BUILD_IDENTITY_JSON \
  --inventory FRAMEWORK_PAYLOAD_INVENTORY_JSON --archive STANDARD_ZIP \
  --version VERSION --channel CHANNEL --build-number BUILD_NUMBER \
  --source-revision SOURCE_SHA --minimum-updater UPDATER_VERSION \
  --key-id KEY_ID --trusted-keys PUBLIC_KEYRING_JSON \
  --private-key PRIVATE_PEM_FILE --output LOCAL_OUTPUT_DIRECTORY
```

The local public keyring maps approved key IDs to base64 X.509 DER Ed25519 public
keys. The supplied private PEM must match the selected public key and be private
to its owner on POSIX. Missing, unknown, encrypted, or mismatched signing material
fails closed; no key material is emitted in the output or error diagnostics.
Tests generate disposable keys and require the existing OpenSSL command-line
provider; this introduces no Python cryptography dependency.

The output is a versioned manifest, its detached v1 signature envelope, an object
inventory, a v1 incremental-candidate descriptor, and `objects/<sha256>/payload`. Existing exact objects are rechecked and
reused without overwriting. These are local paths, not promises of public download
URLs. The producer checks candidate archive hashes, build/source identities,
embedded Agent/runtime metadata, and the complete inventory before signing.
Configuration, installed state and independent plugins are explicitly excluded;
unknown files or unsafe archive aliases fail closed. The supported layout is the
standard Windows ZIP; it does not describe installed private GraalVM downloads or
historical NSIS path differences. No installer receipt persistence, downloader,
apply helper or production admission is supplied by this command.

Focused verification:

```sh
./gradlew checkFrameworkUpdateTooling
./gradlew :runtime:test --tests 'dev.turboism.update.*'
```

Ordinary `checkCompletedCommit` reaches the offline tool tests and the Java test
that consumes real producer output. `checkReleaseTooling` also retains the
existing release tests. Signing and publication remain separate operations.

The offline [incremental admission contract](../distribution/INCREMENTAL.md) consumes
the descriptor, authenticates the exact manifest, recomputes its object closure,
and verifies actual bytes before immutable registration and a final channel CAS.
Its storage interface is exercised with an in-memory adapter by
`node --test distribution/test/*.test.mjs`. The production Worker uses R2 with a Durable Object registration and
channel authority, and serves only admitted resources. Historical full-package releases remain valid without an
incremental descriptor; adding signing configuration does not retroactively make them self-update capable.
