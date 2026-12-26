# Downstream Repository Rulesets Governance

This document defines the declarative branch-protection baseline for Turboism downstream repositories and explains how to audit, apply, and maintain parity with the main `turboism/Turboism` `protect-main` Repository Ruleset (ID `26441981`).

## Baseline Summary

Source of truth:

- Declarative specification: `tooling/rulesets/downstream-rulesets.json`
- Idempotent audit and sync tool: `scripts/sync_downstream_rulesets.py`
- Unit tests: `scripts/test/test_sync_downstream_rulesets.py`

All managed public downstream repositories (`turboism/turboism-www`, `turboism/turboism-docs`, and `turboism/turboism-plugin-directory`) converge on a single active `protect-main` Ruleset aligned with `turboism/Turboism` Ruleset `26441981`:

- **Target**: `branch` (`conditions.ref_name.include: ["refs/heads/main"]`, `exclude: []`)
- **Enforcement**: `active`
- **Bypass**: `bypass_actors: []` (`current_user_can_bypass: "never"`)
- **Rules**:
  - `deletion` (blocks deleting `main`)
  - `non_fast_forward` (blocks force pushes to `main`)
  - `pull_request` (`required_approving_review_count: 0`, `dismiss_stale_reviews_on_push: true`, `require_extra_approval_for_unattributed_changes: true`, `allowed_merge_methods: ["merge", "squash", "rebase"]`)
  - `required_status_checks` (`strict_required_status_checks_policy: false`, `do_not_enforce_on_create: false`) binding GitHub Actions (`integration_id: 15368`) contexts:
    - `Commit hygiene / Check commit messages`
    - `Check and build`
    - `Browser verify`

## Verified Workflow Preconditions

Before requiring status checks or blocking direct pushes to `main`, every public downstream repository was verified against two guardrails:

1. **No pending-forever path filters**: `.github/workflows/commit-hygiene.yml` and `.github/workflows/ci.yml` in `turboism-www`, `turboism-docs`, and `turboism-plugin-directory` all listen on `pull_request:` with no top-level `paths` or `paths-ignore` filters, so all three required status checks report on every pull request.
2. **Direct-to-main automation audit**:
   - `turboism/turboism-www`: no workflow pushes directly to `refs/heads/main`.
   - `turboism/turboism-docs`: `.github/workflows/sync-sdk-docs.yml` already pushes to `automation/sync-sdk-docs-*` and opens or updates a pull request targeting `main`.
   - `turboism/turboism-plugin-directory`: `.github/workflows/publish-plugin-directory-v2.yml` and `.github/workflows/migrate-combined-release.yml` currently push signed catalog commits directly to `refs/heads/main` using `GITHUB_TOKEN`. Before relying on automated catalog publishing under `pull_request` enforcement with `bypass_actors: []`, either migrate those two workflows to open/merge pull requests or authorize a minimal dedicated publishing GitHub App in `bypass_actors` for `turboism/turboism-plugin-directory`.

## Running Audit and Apply

Validate the declarative JSON offline (no network or token required):

```sh
python3 scripts/sync_downstream_rulesets.py --validate-config
```

Audit all downstream repositories against live GitHub API state (read-only):

```sh
python3 scripts/sync_downstream_rulesets.py --mode audit
```

Apply the declarative `protect-main` Ruleset idempotently with an explicit repository-admin token (never hardcode tokens in tracked files):

```sh
GITHUB_TOKEN="<admin-token>" python3 scripts/sync_downstream_rulesets.py --mode apply
```

Re-run `--mode audit` after applying to confirm `branches/main` reports `protected: true` and all three public repositories report `IN_SYNC`.

## Private Repository Exception: `turboism/cubism-host-artifacts`

`turboism/cubism-host-artifacts` is a private reference archive of proprietary Live2D Cubism Editor JARs. It **must not** be made public to gain free Repository Rulesets.

- **Plan limitation**: Under GitHub Free, `GET /repos/turboism/cubism-host-artifacts/rulesets` returns HTTP 403 (`"Upgrade to GitHub Pro or make this repository public to enable this feature."`). The audit script treats this as a known exception (`KNOWN_EXCEPTION`) rather than a fatal error.
- **Actions job `160150737455` root cause**: Job `160150737455` on commit `c42d005b544f13548b85b5201e0e7ce7263d93a7` did not fail due to a commit-hygiene or AI co-author violation. It was blocked from starting by private-repository GitHub Actions billing or spending limits (`"The job was not started because recent account payments have failed or your spending limit needs to be increased."`).
- **Transitional local governance**: Maintainers run `./scripts/install-git-hooks.sh` in `cubism-host-artifacts` to activate `.githooks/pre-commit`, `.githooks/commit-msg`, and `.githooks/pre-push`, enforcing the same AI identity, vendor domain, and `Co-authored-by` checks locally before pushing.
- **Upgrade and onboarding path**:
  1. Resolve private-repository Actions billing or spending limits under **Settings -> Billing & plans**.
  2. Upgrade the owner account or organization to **GitHub Pro** or **GitHub Team**.
  3. Move `turboism/cubism-host-artifacts` from `exceptions` to `managed_repositories` in `tooling/rulesets/downstream-rulesets.json`, setting its per-repo `required_status_checks` to `Commit hygiene / Check commit messages` and `Verify manifest and scripts` (`integration_id: 15368`).
  4. Run `scripts/sync_downstream_rulesets.py --mode apply --repo turboism/cubism-host-artifacts` with an admin token, then verify with `--mode audit`.
