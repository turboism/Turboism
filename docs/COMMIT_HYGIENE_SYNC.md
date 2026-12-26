# Reusable Commit Hygiene Sync Guide

This document defines the cross-repository upgrade procedure, pinning rules, and
historical-commit guardrails for
[`.github/workflows/reusable-commit-hygiene.yml`](../.github/workflows/reusable-commit-hygiene.yml).

## Security Invariants

`.github/workflows/reusable-commit-hygiene.yml` enforces a single, consistent AI coding agent
identity check covering **Author**, **Committer**, and **Co-authored-by** trailers across all
workspace repositories. All changes to the reusable workflow and its callers must preserve:

- Minimum permissions (`permissions: contents: read`);
- Full history checkout with `fetch-depth: 0` and `persist-credentials: false`;
- Pure Python standard library implementation with zero external downloads;
- Fail-closed behavior on git or checker errors (never print commit message bodies, diffs, or
  secrets in logs);
- Full 40-character immutable commit SHA pins for all external actions and reusable workflow
  references.

## Downstream Caller Inventory

All four workspace repositories below call `reusable-commit-hygiene.yml` without path filters:

| Repository | Caller Workflow | Visibility | Current Pinned `main` SHA |
| --- | --- | --- | --- |
| `turboism/turboism-www` | `.github/workflows/commit-hygiene.yml` | Public | `84a790319a5fd04b25be2d9783e6d927b1855446` |
| `turboism/turboism-docs` | `.github/workflows/commit-hygiene.yml` | Public | `84a790319a5fd04b25be2d9783e6d927b1855446` |
| `turboism/turboism-plugin-directory` | `.github/workflows/commit-hygiene.yml` | Public | `84a790319a5fd04b25be2d9783e6d927b1855446` |
| `turboism/cubism-host-artifacts` | `.github/workflows/commit-hygiene.yml` | Private | `84a790319a5fd04b25be2d9783e6d927b1855446` |

This inventory is enforced by `scripts/check_commit_hygiene_sync.py`.

## Upgrade and Cross-Repository Sync Procedure

1. **Merge upstream changes into `turboism/Turboism` `main` first.**
   Never point a downstream repository to an unmerged PR or feature-branch SHA. Pinning an
   unmerged SHA (as previously happened with `4875cee0` in `turboism/cubism-host-artifacts`)
   breaks GitHub Actions reusable workflow resolution once the branch is deleted or rewritten.
2. **Resolve the immutable 40-character `main` commit SHA:**
   ```sh
   git log -n 1 --format=%H origin/main -- .github/workflows/reusable-commit-hygiene.yml
   ```
3. **Update all four downstream repositories.**
   In each repository's `.github/workflows/commit-hygiene.yml`, update the `uses:` reference to
   `turboism/Turboism/.github/workflows/reusable-commit-hygiene.yml@<40-char-main-sha>`.
   Mutable branch references (`@main`) and mutable tags are prohibited.
4. **Verify synchronization.**
   - Locally against sibling checkouts:
     ```sh
     python3 scripts/check_commit_hygiene_sync.py --local-root ..
     ```
   - Remotely via GitHub API (set `CUBISM_HOST_ARTIFACTS_TOKEN` to also verify the private
     `turboism/cubism-host-artifacts` repository, or pass `--allow-missing-private-token` to
     verify the three public repositories):
     ```sh
     python3 scripts/check_commit_hygiene_sync.py
     ```
   - In GitHub Actions: `.github/workflows/commit-hygiene-sync.yml` runs automatically on
     event-driven `push` to `main` and `pull_request` events affecting the reusable workflow or
     sync checker, and can be triggered on demand via `workflow_dispatch`. No scheduled polling
     is used.

## Historical Legacy Commits and `push` Fallback Mitigation

### Known Legacy Commits

Four pre-existing commits from `2026-12-24` authored or committed by `Mistral Vibe <vibe@mistral.ai>`
remain on the default `main` branches of the three web repositories:

- `turboism/turboism-www`: `30c708621a2b4afa139a0d0b471ae7938c595275` (Author and Committer)
- `turboism/turboism-docs`: `3a2f811bae864806218f3dcd73a71a393864fc10` (Author and Committer)
- `turboism/turboism-docs`: `aed90e67ac13f0ec61d309b31b23834758f597e4` (Author and Committer)
- `turboism/turboism-plugin-directory`: `fe4384aeb5557ad271147ad5ac90c8ef863f8c3` (Author)

### Why Routine PRs and Pushes Do Not False-Positive

In `.github/workflows/reusable-commit-hygiene.yml` (`resolve_rev_args`, lines 175-190):

- On `pull_request`, only `PR_BASE_SHA..PR_HEAD_SHA` is scanned; pre-existing history is never
  scanned.
- On `push`, when `PUSH_BEFORE_SHA` is non-empty, not all-zero
  (`0000000000000000000000000000000000000000`), and reachable in local git history, only
  `before..after` is scanned.
- Only when `PUSH_BEFORE_SHA` is empty, all-zero, or unreachable in local history does the
  checker fall back to `[after]`, scanning all reachable history and flagging the four legacy
  commits above.

### Operational Guardrail

- All upgrade PRs and routine changes to `main` in `turboism-www`, `turboism-docs`, and
  `turboism-plugin-directory` **must** be integrated via standard merge commits, squash merges,
  or fast-forward pushes so `PUSH_BEFORE_SHA` remains valid and reachable.
- **Do not** force-push to `main` or recreate `main` without a reachable baseline commit.

### Future Permanent Remediation Options

If the team later decides to eliminate even the fallback-scan exposure on those four historical
commits, choose one of the following follow-up tracks:

1. Add an optional `baseline_sha` workflow input to `reusable-commit-hygiene.yml` so fallback
   `push` scans stop at a declared historical boundary rather than scanning root history; or
2. Coordinate a dedicated, one-time history rewrite of the four commits across the three web
   repositories as an explicit maintenance event.
