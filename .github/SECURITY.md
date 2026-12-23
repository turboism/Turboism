# Security Policy

## Supported versions

Turboism publishes installers, archives, SDK artifacts, and plugin packages through
GitHub Releases. Maintainers handle security fixes on a best-effort basis on the
current development line and ship them in the next tagged release.

- **Latest stable release** (`vX.Y.Z`) — supported; check the latest stable tag
  on the [Releases page](https://github.com/turboism/Turboism/releases).
- **Beta prereleases** (`vX.Y.Z-beta.N`, `-alpha.N`, `-rc.N`) — prerelease
  previews; security fixes ship in the next prerelease or stable release.
- **Nightly builds** (`vX.Y.Z-0.nightly.N`) — development snapshots; not
  separately supported, update to the latest build.
- **Older release lines** — unsupported with no backports; upgrade to the latest
  stable release.

## Integrity and trust anchors

Release `.sha256` sidecars and the standalone template setup scripts
(`turboism-plugin-template`, `turboism-python-plugin-template`)
ship beside the files they check. They detect transfer corruption, not tampering.

Independent trust anchors include:

- GitHub build provenance attestations (`actions/attest-build-provenance`) on
  published release assets and staged plugin JARs (verify with `gh attestation verify`);
- the Ed25519-signed framework update manifest (Stable and Beta);
- the Ed25519-signed plugin catalog;
- pinned Gradle verification metadata and wrapper/runtime archive hashes;
- whole-JAR reviewed host identities (`compatibility/cubism/reviewed-releases.json`);
- R2 write verification.

Installers do not carry OS code-signing signatures (such as Windows Authenticode).

Turboism retired internal re-hashing inside already-verified archives (per-class
or per-icon pins), self-hashes inside unsigned package manifests (`packageHash`),
local script/journal hashes (`sourceSha256`, `rawSha256`, `agentSha256`,
`verifierSha256`), and verification record self-hashes. Runtime admission checks
schema, whole-artifact identity, `CodeSource` attestation, and structural
bytecode/selector shapes directly.

## Reporting a vulnerability

Do **not** open a public issue for a security concern. Report vulnerabilities
privately by email to the Turboism maintainers:

- **contact@turboism.dev**, with `[SECURITY]` in the subject line.

Include these details when available:

- a description of the vulnerability and its impact;
- the affected component and version;
- steps to reproduce (minimal fixture or scenario);
- any proof-of-concept you can share.

## Scope

This policy covers the Turboism source code, runtime, first-party plugins, Java
and Python SDKs, packaging, and release tooling. It does not cover Live2D Cubism
Editor, its bundled JRE, or other separately installed components. Report issues
in third-party components to their respective vendors.
