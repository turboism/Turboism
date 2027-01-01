#!/usr/bin/env python3
"""Declarative sync and drift audit for downstream GitHub Repository Rulesets.

Aligns the public downstream repositories (turboism-www, turboism-docs,
turboism-plugin-directory) with the turboism/Turboism `protect-main` Ruleset
baseline (ID 26441981), while recording and reporting known GitHub Free
private-repository exceptions (such as turboism/cubism-host-artifacts) without
triggering unhandled HTTP 403 failures.

Modes:
  --mode audit (default)  Read-only comparison of live /branches/main and
                          /rulesets against tooling/rulesets/downstream-rulesets.json.
  --mode apply            Idempotently POST or PUT `protect-main` on managed
                          repositories. Requires an explicit admin token in
                          GITHUB_TOKEN (or GH_TOKEN / --token-env); never
                          hardcodes credentials.
  --validate-config       Offline validation of the declarative JSON config.

Exit codes:
  0  All selected managed repositories are in sync (or applied cleanly), and
     any selected exceptions matched expected exception posture.
  1  Drift detected in audit mode (or default branch not protected).
  2  Invalid configuration, missing token for apply mode, or unexpected API
     error (fail closed).

Stdlib only (zero external dependencies).
"""

from __future__ import annotations

import argparse
import copy
import json
import os
import re
import sys
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any, TypeGuard

DEFAULT_CONFIG_PATH = (
    Path(__file__).resolve().parents[1] / "tooling" / "rulesets" / "downstream-rulesets.json"
)
MAIN_RULESET_CONFIG_PATH = (
    Path(__file__).resolve().parents[1] / "tooling" / "rulesets" / "main-ruleset.json"
)
DEFAULT_API_BASE = "https://api.github.com"
API_VERSION = "2022-11-28"
VALID_MERGE_QUEUE_GROUPING_STRATEGIES = frozenset({"ALLGREEN", "HEADGREEN"})
VALID_MERGE_QUEUE_MERGE_METHODS = frozenset({"MERGE", "SQUASH", "REBASE"})

SECRET_REDACT_PATTERNS = (
    re.compile(r"gh[pousr]_[A-Za-z0-9]{20,}"),
    re.compile(r"github_pat_[A-Za-z0-9_]{20,}"),
    re.compile(r"Bearer\s+[A-Za-z0-9._-]+", re.IGNORECASE),
)


class RulesetSyncError(RuntimeError):
    """Fail-closed error for configuration or GitHub API failures."""


def redact(text: str) -> str:
    """Redact potential GitHub tokens or bearer headers from error output."""
    result = text
    for pattern in SECRET_REDACT_PATTERNS:
        result = pattern.sub("<redacted>", result)
    return result


def load_config(config_path: Path) -> dict[str, Any]:
    """Load and validate the declarative downstream ruleset JSON config."""
    try:
        raw = json.loads(config_path.read_text(encoding="utf-8"))
    except OSError as exc:
        raise RulesetSyncError(f"failed to read config {config_path}: {exc}") from exc
    except json.JSONDecodeError as exc:
        raise RulesetSyncError(f"invalid JSON in config {config_path}: {exc}") from exc

    validate_config(raw)
    return raw


def validate_config(config: dict[str, Any]) -> None:
    """Validate declarative config structure and required baseline invariants."""
    if not isinstance(config, dict):
        raise RulesetSyncError("config root must be a JSON object")
    if config.get("schema_version") != 1:
        raise RulesetSyncError("config schema_version must be 1")

    baseline = config.get("baseline")
    if not isinstance(baseline, dict):
        raise RulesetSyncError("config.baseline must be an object")

    for field in ("ruleset_name", "target", "enforcement"):
        val = baseline.get(field)
        if not isinstance(val, str) or not val.strip():
            raise RulesetSyncError(f"config.baseline.{field} must be a non-empty string")

    conditions = baseline.get("conditions")
    if not isinstance(conditions, dict) or not isinstance(conditions.get("ref_name"), dict):
        raise RulesetSyncError("config.baseline.conditions.ref_name must be an object")
    include_refs = conditions["ref_name"].get("include")
    if not isinstance(include_refs, list) or not include_refs:
        raise RulesetSyncError("config.baseline.conditions.ref_name.include must be non-empty")

    rules = baseline.get("rules")
    if not isinstance(rules, list) or not rules:
        raise RulesetSyncError("config.baseline.rules must be a non-empty list")
    rule_types = {r.get("type") for r in rules if isinstance(r, dict)}
    required_types = {"deletion", "non_fast_forward", "pull_request", "required_status_checks"}
    missing_types = sorted(required_types - rule_types)
    if missing_types:
        raise RulesetSyncError(f"config.baseline.rules missing required rule(s): {missing_types}")

    for rule in rules:
        if not isinstance(rule, dict):
            raise RulesetSyncError("every rule entry must be an object")
        if rule.get("type") == "required_status_checks":
            params = rule.get("parameters") or {}
            checks = params.get("required_status_checks") or []
            if not isinstance(checks, list) or not checks:
                raise RulesetSyncError("required_status_checks must list at least one check")
            for check in checks:
                if not isinstance(check, dict) or not check.get("context"):
                    raise RulesetSyncError("each required status check must define a context")
                if not isinstance(check.get("integration_id"), int):
                    raise RulesetSyncError(
                        f"required status check {check.get('context')!r} must define integer integration_id"
                    )
        elif rule.get("type") == "merge_queue":
            _validate_merge_queue_rule(rule)

    managed = config.get("managed_repositories")
    if not isinstance(managed, list) or not managed:
        raise RulesetSyncError("config.managed_repositories must be a non-empty list")

    seen_repos: set[str] = set()
    for entry in managed:
        repo = _validate_repo_entry(entry, "managed_repositories")
        if repo in seen_repos:
            raise RulesetSyncError(f"duplicate repository entry: {repo}")
        seen_repos.add(repo)
        expected_id = entry.get("expected_ruleset_id")
        if expected_id is not None and (
            isinstance(expected_id, bool) or not isinstance(expected_id, int) or expected_id <= 0
        ):
            raise RulesetSyncError(
                f"managed repository {repo} expected_ruleset_id must be a positive integer"
            )

    exceptions = config.get("exceptions", [])
    if not isinstance(exceptions, list):
        raise RulesetSyncError("config.exceptions must be a list")
    for entry in exceptions:
        repo = _validate_repo_entry(entry, "exceptions")
        if repo in seen_repos:
            raise RulesetSyncError(f"repository listed in both managed and exceptions: {repo}")
        seen_repos.add(repo)
        if not entry.get("reason"):
            raise RulesetSyncError(f"exception {repo} must specify reason")
        if not entry.get("alternative_governance"):
            raise RulesetSyncError(f"exception {repo} must specify alternative_governance")
        if not entry.get("upgrade_onboarding_steps"):
            raise RulesetSyncError(f"exception {repo} must specify upgrade_onboarding_steps")


def _is_int(value: Any) -> TypeGuard[int]:
    return isinstance(value, int) and not isinstance(value, bool)


def _validate_merge_queue_rule(rule: dict[str, Any]) -> None:
    params = rule.get("parameters")
    if not isinstance(params, dict):
        raise RulesetSyncError("merge_queue rule must define a parameters object")

    strategy = params.get("grouping_strategy")
    if strategy not in VALID_MERGE_QUEUE_GROUPING_STRATEGIES:
        raise RulesetSyncError(
            f"merge_queue.grouping_strategy must be one of "
            f"{sorted(VALID_MERGE_QUEUE_GROUPING_STRATEGIES)}, got {strategy!r}"
        )

    merge_method = params.get("merge_method")
    if merge_method not in VALID_MERGE_QUEUE_MERGE_METHODS:
        raise RulesetSyncError(
            f"merge_queue.merge_method must be one of "
            f"{sorted(VALID_MERGE_QUEUE_MERGE_METHODS)}, got {merge_method!r}"
        )

    timeout = params.get("check_response_timeout_minutes")
    if not _is_int(timeout) or not (1 <= timeout <= 360):
        raise RulesetSyncError(
            f"merge_queue.check_response_timeout_minutes must be an integer in 1..360, got {timeout!r}"
        )

    min_merge = params.get("min_entries_to_merge")
    max_build = params.get("max_entries_to_build")
    max_merge = params.get("max_entries_to_merge")
    if not _is_int(min_merge) or min_merge < 1:
        raise RulesetSyncError(f"merge_queue.min_entries_to_merge must be >= 1, got {min_merge!r}")
    if not _is_int(max_build) or max_build < 1:
        raise RulesetSyncError(f"merge_queue.max_entries_to_build must be >= 1, got {max_build!r}")
    if not _is_int(max_merge) or max_merge < min_merge:
        raise RulesetSyncError(
            f"merge_queue.max_entries_to_merge must be >= min_entries_to_merge ({min_merge}), "
            f"got {max_merge!r}"
        )

    wait_minutes = params.get("min_entries_to_merge_wait_minutes")
    if not _is_int(wait_minutes) or not (0 <= wait_minutes <= 360):
        raise RulesetSyncError(
            f"merge_queue.min_entries_to_merge_wait_minutes must be an integer in 0..360, "
            f"got {wait_minutes!r}"
        )


def _validate_repo_entry(entry: Any, section: str) -> str:
    if not isinstance(entry, dict):
        raise RulesetSyncError(f"{section} entries must be objects")
    repo = entry.get("repository")
    if not isinstance(repo, str) or "/" not in repo or len(repo.split("/")) != 2:
        raise RulesetSyncError(f"invalid repository identifier in {section}: {repo!r}")
    return repo


def build_desired_ruleset_payload(
    baseline: dict[str, Any], repo_entry: dict[str, Any]
) -> dict[str, Any]:
    """Build the exact GitHub REST API payload for POST/PUT /repos/{o}/{r}/rulesets."""
    rules = copy.deepcopy(baseline["rules"])
    custom_checks = repo_entry.get("required_status_checks")
    if custom_checks is not None:
        for rule in rules:
            if rule.get("type") == "required_status_checks":
                rule.setdefault("parameters", {})["required_status_checks"] = copy.deepcopy(
                    custom_checks
                )

    bypass_actors = copy.deepcopy(
        repo_entry.get("bypass_actors", baseline.get("bypass_actors", []))
    )
    conditions = copy.deepcopy(repo_entry.get("conditions", baseline["conditions"]))

    return {
        "name": baseline["ruleset_name"],
        "target": baseline["target"],
        "enforcement": baseline["enforcement"],
        "bypass_actors": bypass_actors,
        "conditions": conditions,
        "rules": rules,
    }


def _normalize_checks(checks: list[dict[str, Any]]) -> list[tuple[str, int | None]]:
    normalized = [
        (str(item.get("context", "")), item.get("integration_id"))
        for item in checks
        if isinstance(item, dict)
    ]
    return sorted(normalized, key=lambda pair: (pair[0], -1 if pair[1] is None else pair[1]))


def _normalize_bypass_actors(actors: list[dict[str, Any]]) -> list[tuple[Any, Any, Any]]:
    normalized = [
        (a.get("actor_id"), a.get("actor_type"), a.get("bypass_mode"))
        for a in actors
        if isinstance(a, dict)
    ]
    return sorted(normalized, key=lambda item: tuple("" if x is None else str(x) for x in item))


def diff_ruleset(desired: dict[str, Any], actual: dict[str, Any]) -> list[str]:
    """Compare live GitHub ruleset detail against desired payload and return drift descriptions."""
    diffs: list[str] = []

    for field in ("name", "target", "enforcement"):
        if actual.get(field) != desired.get(field):
            diffs.append(f"{field}: expected {desired.get(field)!r}, got {actual.get(field)!r}")

    desired_bypass = _normalize_bypass_actors(desired.get("bypass_actors") or [])
    actual_bypass = _normalize_bypass_actors(actual.get("bypass_actors") or [])
    if actual_bypass != desired_bypass:
        diffs.append(f"bypass_actors: expected {desired_bypass!r}, got {actual_bypass!r}")

    desired_ref = (desired.get("conditions") or {}).get("ref_name") or {}
    actual_ref = (actual.get("conditions") or {}).get("ref_name") or {}
    if sorted(actual_ref.get("include") or []) != sorted(desired_ref.get("include") or []):
        diffs.append(
            f"conditions.ref_name.include: expected {desired_ref.get('include')!r}, "
            f"got {actual_ref.get('include')!r}"
        )
    if sorted(actual_ref.get("exclude") or []) != sorted(desired_ref.get("exclude") or []):
        diffs.append(
            f"conditions.ref_name.exclude: expected {desired_ref.get('exclude')!r}, "
            f"got {actual_ref.get('exclude')!r}"
        )

    desired_by_type = {r["type"]: r for r in desired.get("rules") or [] if isinstance(r, dict)}
    actual_by_type = {r["type"]: r for r in actual.get("rules") or [] if isinstance(r, dict)}

    for rule_type, desired_rule in desired_by_type.items():
        if rule_type not in actual_by_type:
            diffs.append(f"rules.{rule_type}: missing")
            continue
        actual_rule = actual_by_type[rule_type]
        desired_params = desired_rule.get("parameters") or {}
        actual_params = actual_rule.get("parameters") or {}

        if rule_type == "required_status_checks":
            for key in ("strict_required_status_checks_policy", "do_not_enforce_on_create"):
                if key in desired_params and actual_params.get(key) != desired_params[key]:
                    diffs.append(
                        f"rules.required_status_checks.{key}: expected "
                        f"{desired_params[key]!r}, got {actual_params.get(key)!r}"
                    )
            expected_checks = _normalize_checks(desired_params.get("required_status_checks") or [])
            got_checks = _normalize_checks(actual_params.get("required_status_checks") or [])
            if got_checks != expected_checks:
                diffs.append(
                    f"rules.required_status_checks.required_status_checks: expected "
                    f"{expected_checks!r}, got {got_checks!r}"
                )
        elif rule_type == "pull_request":
            for key, expected_val in desired_params.items():
                got_val = actual_params.get(key)
                if key == "allowed_merge_methods":
                    if sorted(got_val or []) != sorted(expected_val or []):
                        diffs.append(
                            f"rules.pull_request.{key}: expected {expected_val!r}, got {got_val!r}"
                        )
                elif got_val != expected_val:
                    diffs.append(
                        f"rules.pull_request.{key}: expected {expected_val!r}, got {got_val!r}"
                    )
        else:
            for key, expected_val in desired_params.items():
                if actual_params.get(key) != expected_val:
                    diffs.append(
                        f"rules.{rule_type}.{key}: expected {expected_val!r}, "
                        f"got {actual_params.get(key)!r}"
                    )

    extra_types = sorted(set(actual_by_type) - set(desired_by_type))
    if extra_types:
        diffs.append(f"rules: unexpected extra rule type(s) {extra_types!r}")

    return diffs


class GitHubApiClient:
    """Minimal stdlib HTTP client for the GitHub REST API."""

    def __init__(self, api_base: str, token: str | None = None, timeout: int = 20) -> None:
        self.api_base = api_base.rstrip("/")
        self.token = token
        self.timeout = timeout

    def request(
        self, method: str, path: str, payload: dict[str, Any] | None = None
    ) -> tuple[int, Any]:
        """Handle request for method, path, payload."""
        url = f"{self.api_base}{path}"
        headers = {
            "Accept": "application/vnd.github+json",
            "X-GitHub-Api-Version": API_VERSION,
            "User-Agent": "turboism-downstream-ruleset-sync/1",
        }
        if self.token:
            headers["Authorization"] = f"Bearer {self.token}"

        data: bytes | None = None
        if payload is not None:
            data = json.dumps(payload).encode("utf-8")
            headers["Content-Type"] = "application/json"

        req = urllib.request.Request(url, data=data, headers=headers, method=method)
        try:
            with urllib.request.urlopen(req, timeout=self.timeout) as resp:
                body = resp.read().decode("utf-8", errors="replace")
                return resp.status, json.loads(body) if body.strip() else None
        except urllib.error.HTTPError as exc:
            body = exc.read().decode("utf-8", errors="replace")
            parsed: Any
            try:
                parsed = json.loads(body) if body.strip() else {"message": exc.reason}
            except json.JSONDecodeError:
                parsed = {"message": body.strip() or str(exc.reason)}
            return exc.code, parsed
        except urllib.error.URLError as exc:
            raise RulesetSyncError(
                f"network error calling {method} {path}: {redact(str(exc.reason))}"
            ) from exc


def resolve_token(token_env: str | None) -> str | None:
    """Resolve explicit token from environment without hardcoding credentials."""
    if token_env:
        val = (os.environ.get(token_env) or "").strip()
        return val or None
    for env_name in ("GITHUB_TOKEN", "GH_TOKEN"):
        val = (os.environ.get(env_name) or "").strip()
        if val:
            return val
    return None


def _api_error_message(body: Any) -> str:
    if isinstance(body, dict) and body.get("message"):
        return redact(str(body["message"]))
    return redact(str(body))


def _find_ruleset_by_name(
    client: GitHubApiClient, repo: str, ruleset_name: str
) -> tuple[int, dict[str, Any] | None, Any]:
    status, listing = client.request("GET", f"/repos/{repo}/rulesets")
    if status != 200:
        return status, None, listing
    if not isinstance(listing, list):
        raise RulesetSyncError(f"unexpected /rulesets response for {repo}: expected list")

    matched = [
        item for item in listing if isinstance(item, dict) and item.get("name") == ruleset_name
    ]
    if not matched:
        return 200, None, listing

    ruleset_id = matched[0].get("id")
    if ruleset_id is None:
        return 200, matched[0], listing

    detail_status, detail = client.request("GET", f"/repos/{repo}/rulesets/{ruleset_id}")
    if detail_status != 200 or not isinstance(detail, dict):
        raise RulesetSyncError(
            f"failed to fetch ruleset detail {ruleset_id} for {repo}: "
            f"HTTP {detail_status} ({_api_error_message(detail)})"
        )
    return 200, detail, listing


def audit_managed_repo(
    client: GitHubApiClient, baseline: dict[str, Any], repo_entry: dict[str, Any]
) -> dict[str, Any]:
    """Audit a single managed repository against the declarative ruleset baseline."""
    repo = repo_entry["repository"]
    branch = repo_entry.get("default_branch", "main")
    desired = build_desired_ruleset_payload(baseline, repo_entry)

    branch_status, branch_body = client.request("GET", f"/repos/{repo}/branches/{branch}")
    if branch_status != 200 or not isinstance(branch_body, dict):
        raise RulesetSyncError(
            f"failed to inspect branch {branch} on {repo}: "
            f"HTTP {branch_status} ({_api_error_message(branch_body)})"
        )
    branch_protected = bool(branch_body.get("protected", False))

    rs_status, existing, rs_body = _find_ruleset_by_name(client, repo, desired["name"])
    if rs_status != 200:
        raise RulesetSyncError(
            f"failed to list rulesets on {repo}: HTTP {rs_status} ({_api_error_message(rs_body)})"
        )

    diffs: list[str] = []
    if not branch_protected:
        diffs.append(f"branches/{branch}.protected: expected True, got False")
    if existing is None:
        diffs.append(f"ruleset {desired['name']!r}: missing")
    else:
        expected_id = repo_entry.get("expected_ruleset_id")
        if expected_id is not None and existing.get("id") != expected_id:
            diffs.append(f"ruleset_id: expected {expected_id!r}, got {existing.get('id')!r}")
        diffs.extend(diff_ruleset(desired, existing))

    return {
        "repository": repo,
        "category": "managed",
        "status": "IN_SYNC" if not diffs else "DRIFT",
        "branch": branch,
        "branch_protected": branch_protected,
        "ruleset_id": existing.get("id") if existing else None,
        "diffs": diffs,
        "direct_main_push_workflows": repo_entry.get("direct_main_push_workflows", []),
    }


def _has_merge_queue_rule(desired: dict[str, Any]) -> bool:
    return any(
        isinstance(rule, dict) and rule.get("type") == "merge_queue"
        for rule in desired.get("rules") or []
    )


def _extract_required_status_checks(desired: dict[str, Any]) -> list[dict[str, Any]]:
    for rule in desired.get("rules") or []:
        if isinstance(rule, dict) and rule.get("type") == "required_status_checks":
            checks = (rule.get("parameters") or {}).get("required_status_checks") or []
            return [c for c in checks if isinstance(c, dict) and c.get("context")]
    return []


def verify_branch_required_checks_green(
    client: GitHubApiClient, repo: str, branch: str, desired: dict[str, Any]
) -> None:
    """Verify all required status checks on `branch` HEAD completed with success."""
    required_checks = _extract_required_status_checks(desired)
    if not required_checks:
        return

    per_page = 100
    page = 1
    fetched = 0
    check_runs: list[dict[str, Any]] = []
    while True:
        status, body = client.request(
            "GET", f"/repos/{repo}/commits/{branch}/check-runs?per_page={per_page}&page={page}"
        )
        if (
            status != 200
            or not isinstance(body, dict)
            or not isinstance(body.get("check_runs"), list)
        ):
            raise RulesetSyncError(
                f"failed to inspect required status checks on {repo}@{branch}: "
                f"HTTP {status} ({_api_error_message(body)}); refusing to apply merge_queue "
                f"(fail closed)"
            )
        raw_runs = body["check_runs"]
        fetched += len(raw_runs)
        check_runs.extend(run for run in raw_runs if isinstance(run, dict))
        total_count = body.get("total_count")
        if (
            not raw_runs
            or len(raw_runs) < per_page
            or (_is_int(total_count) and fetched >= total_count)
        ):
            break
        page += 1
    problems: list[str] = []
    for req in required_checks:
        context = str(req["context"])
        expected_integration = req.get("integration_id")
        matching: list[dict[str, Any]] = []
        for run in check_runs:
            if run.get("name") != context:
                continue
            app = run.get("app")
            if (
                isinstance(expected_integration, int)
                and isinstance(app, dict)
                and isinstance(app.get("id"), int)
                and app["id"] != expected_integration
            ):
                continue
            matching.append(run)

        if not matching:
            problems.append(f"{context}: missing on {branch} HEAD")
            continue

        latest = max(
            enumerate(matching),
            key=lambda pair: (
                pair[1]["id"] if _is_int(pair[1].get("id")) else -1,
                pair[0],
            ),
        )[1]
        run_status = latest.get("status")
        conclusion = latest.get("conclusion")
        if run_status != "completed" or conclusion != "success":
            problems.append(f"{context}: status={run_status!r}, conclusion={conclusion!r}")

    if problems:
        details = "; ".join(problems)
        raise RulesetSyncError(
            f"refusing to apply merge_queue on {repo} while {branch} required status checks "
            f"are not green ({details}); wait for {branch} to pass or pass "
            f"--skip-main-status-check for emergency recovery (fail closed)"
        )


def apply_managed_repo(
    client: GitHubApiClient,
    baseline: dict[str, Any],
    repo_entry: dict[str, Any],
    *,
    skip_main_status_check: bool = False,
) -> dict[str, Any]:
    """Idempotently create or update `protect-main` on a managed repository."""
    repo = repo_entry["repository"]
    branch = repo_entry.get("default_branch", "main")
    desired = build_desired_ruleset_payload(baseline, repo_entry)

    rs_status, existing, rs_body = _find_ruleset_by_name(client, repo, desired["name"])
    if rs_status != 200:
        raise RulesetSyncError(
            f"failed to list rulesets on {repo}: HTTP {rs_status} ({_api_error_message(rs_body)})"
        )

    if existing is None:
        if _has_merge_queue_rule(desired) and not skip_main_status_check:
            verify_branch_required_checks_green(client, repo, branch, desired)
        create_status, created = client.request("POST", f"/repos/{repo}/rulesets", payload=desired)
        if create_status not in (200, 201) or not isinstance(created, dict):
            raise RulesetSyncError(
                f"failed to create ruleset {desired['name']!r} on {repo}: "
                f"HTTP {create_status} ({_api_error_message(created)})"
            )
        return {
            "repository": repo,
            "category": "managed",
            "status": "CREATED",
            "ruleset_id": created.get("id"),
            "diffs": [],
            "direct_main_push_workflows": repo_entry.get("direct_main_push_workflows", []),
        }

    diffs = diff_ruleset(desired, existing)
    if not diffs:
        return {
            "repository": repo,
            "category": "managed",
            "status": "UNCHANGED",
            "ruleset_id": existing.get("id"),
            "diffs": [],
            "direct_main_push_workflows": repo_entry.get("direct_main_push_workflows", []),
        }

    if _has_merge_queue_rule(desired) and not skip_main_status_check:
        verify_branch_required_checks_green(client, repo, branch, desired)

    ruleset_id = existing.get("id")
    update_status, updated = client.request(
        "PUT", f"/repos/{repo}/rulesets/{ruleset_id}", payload=desired
    )
    if update_status != 200 or not isinstance(updated, dict):
        raise RulesetSyncError(
            f"failed to update ruleset {ruleset_id} on {repo}: "
            f"HTTP {update_status} ({_api_error_message(updated)})"
        )
    return {
        "repository": repo,
        "category": "managed",
        "status": "UPDATED",
        "ruleset_id": updated.get("id", ruleset_id),
        "diffs": diffs,
        "direct_main_push_workflows": repo_entry.get("direct_main_push_workflows", []),
    }


def evaluate_exception_repo(
    client: GitHubApiClient, entry: dict[str, Any], mode: str
) -> dict[str, Any]:
    """Evaluate a known exception repository without failing on expected HTTP 403."""
    repo = entry["repository"]
    expected_http = entry.get("expected_http_status", 403)
    observed_http: int | None = None
    ready_to_onboard = False

    if mode == "audit":
        status, _body = client.request("GET", f"/repos/{repo}/rulesets")
        observed_http = status
        if status == 200:
            ready_to_onboard = True
        elif status not in (expected_http, 401, 403, 404):
            raise RulesetSyncError(
                f"unexpected HTTP {status} while checking exception repository {repo}"
            )

    return {
        "repository": repo,
        "category": "exception",
        "status": "KNOWN_EXCEPTION",
        "reason": entry["reason"],
        "do_not_make_public": bool(entry.get("do_not_make_public", False)),
        "observed_http_status": observed_http,
        "ready_to_onboard": ready_to_onboard,
        "summary": entry.get("summary", ""),
        "actions_billing_incident": entry.get("actions_billing_incident"),
        "alternative_governance": entry.get("alternative_governance", []),
        "upgrade_onboarding_steps": entry.get("upgrade_onboarding_steps", []),
    }


def format_human_report(mode: str, results: list[dict[str, Any]], *, is_main: bool = False) -> str:
    """Render a concise human-readable audit or apply summary."""
    lines = [f"downstream-rulesets ({mode}):"]
    for item in results:
        repo = item["repository"]
        status = item["status"]
        if item["category"] == "managed":
            rs_id = item.get("ruleset_id")
            suffix = f" (ruleset_id={rs_id})" if rs_id is not None else ""
            lines.append(f"  [{status}] {repo}{suffix}")
            for diff in item.get("diffs") or []:
                lines.append(f"    - {diff}")
            direct_workflows = item.get("direct_main_push_workflows") or []
            if direct_workflows:
                lines.append(
                    "    ! note: direct-to-main workflows present: " + ", ".join(direct_workflows)
                )
        else:
            lines.append(f"  [{status}] {repo} (reason={item['reason']})")
            if item.get("summary"):
                lines.append(f"    - {item['summary']}")
            if item.get("ready_to_onboard"):
                lines.append(
                    "    ! Rulesets API returned HTTP 200; plan appears upgraded and ready "
                    "to move into managed_repositories."
                )
            lines.append("    - Alternative local governance:")
            for step in item.get("alternative_governance") or []:
                lines.append(f"      * {step}")
            lines.append("    - Upgrade & onboarding steps:")
            for step in item.get("upgrade_onboarding_steps") or []:
                lines.append(f"      * {step}")
    if mode == "apply" and any(
        item["category"] == "managed" and item["status"] in ("CREATED", "UPDATED")
        for item in results
    ):
        main_flag = "--main " if is_main else ""
        lines.append(
            f"  Next step: verify sync with "
            f"`python3 scripts/sync_downstream_rulesets.py {main_flag}--mode audit`"
        )
    return "\n".join(lines)


def render_remediation_summary(
    config: dict[str, Any],
    *,
    is_main: bool,
    drifted_results: list[dict[str, Any]] | None = None,
) -> str:
    """Render Markdown remediation summary for GITHUB_STEP_SUMMARY."""
    baseline = config.get("baseline") or {}
    ruleset_name = baseline.get("ruleset_name", "protect-main")
    config_rel = (
        "tooling/rulesets/main-ruleset.json"
        if is_main
        else "tooling/rulesets/downstream-rulesets.json"
    )
    managed = config.get("managed_repositories") or []
    if not managed:
        return (
            f"## Repository Ruleset Remediation Summary (`{ruleset_name}`)\n\n"
            f"No managed repositories are configured in `{config_rel}`; nothing to reconcile.\n"
        )
    primary_entry = managed[0]
    primary_repo = primary_entry["repository"]
    ruleset_id = primary_entry.get("expected_ruleset_id") or (
        baseline.get("source_ruleset_id") if is_main else None
    )
    required_checks = [
        f"`{c['context']}`" for c in _extract_required_status_checks(baseline) if c.get("context")
    ]
    checks_text = " and ".join(required_checks) if required_checks else "all required status checks"
    main_flag = "--main " if is_main else ""
    id_label = f" (ID `{ruleset_id}`)" if ruleset_id is not None else ""
    sync_label = (
        f"[IN_SYNC] {primary_repo} (ruleset_id={ruleset_id})"
        if ruleset_id is not None
        else f"[IN_SYNC] {primary_repo}"
    )
    has_merge_queue = any(
        isinstance(rule, dict) and rule.get("type") == "merge_queue"
        for rule in (baseline.get("rules") or [])
    )

    lines: list[str] = []
    if drifted_results is not None:
        lines.append(f"## Repository Ruleset Drift Detected (`{ruleset_name}`)")
        lines.append("")
        lines.append(
            f"Live ruleset configuration drifted from declarative baseline `{config_rel}`:"
        )
        lines.append("")
        for item in drifted_results:
            rs_id = item.get("ruleset_id")
            suffix = f" (ruleset_id=`{rs_id}`)" if rs_id is not None else ""
            lines.append(f"- **`{item['repository']}`**{suffix}")
            for diff in item.get("diffs") or []:
                lines.append(f"  - `{diff}`")
            direct_workflows = item.get("direct_main_push_workflows") or []
            if direct_workflows:
                lines.append(
                    "  - Direct-to-main workflows present: "
                    + ", ".join(f"`{wf}`" for wf in direct_workflows)
                )
    else:
        lines.append(f"## Manual Admin Sync Reminder (`{config_rel}` modified)")
        lines.append("")
        lines.append(
            f"This pull request modifies `{config_rel}`. Because CI enforces a "
            "zero-standing-admin-credentials policy and runs read-only audits only, "
            f"a repository administrator must reconcile live `{ruleset_name}`{id_label} "
            "after this PR merges."
        )

    step1_text = (
        f"1. Confirm `main` is green ({checks_text}) before enabling or updating "
        "`merge_queue`, so queued PRs are not evicted due to a pre-existing failure on `main`."
        if has_merge_queue
        else f"1. Confirm `main` is green ({checks_text}) before enabling or updating "
        "`required_status_checks`."
    )
    checklist_doc = (
        "docs/architecture/ARCHITECTURE_GOVERNANCE.md"
        if is_main
        else "docs/architecture/DOWNSTREAM_RULESETS.md"
    )
    lines.extend(
        [
            "",
            f"### Admin Reconciliation Checklist (`{checklist_doc}`)",
            "",
            step1_text,
            f"2. Run `python3 scripts/sync_downstream_rulesets.py {main_flag}--mode audit` "
            f"locally to inspect the reported diff against `{config_rel}`.",
            f"3. Reconcile `{ruleset_name}`{id_label} idempotently with an explicit temporary "
            "repository-admin token:",
            "   ```sh",
            f'   GITHUB_TOKEN="<admin-token>" python3 scripts/sync_downstream_rulesets.py '
            f"{main_flag}--mode apply",
            "   ```",
            f"4. Re-run `python3 scripts/sync_downstream_rulesets.py {main_flag}--mode audit` "
            "(and optionally trigger `.github/workflows/audit-rulesets.yml` via "
            f"`workflow_dispatch`) to verify `{sync_label}` with exit code `0`.",
            "",
        ]
    )
    return "\n".join(lines)


def render_exception_summary(exception_results: list[dict[str, Any]]) -> str:
    """Render Markdown governance status for known exception repositories."""
    lines = ["## Known Exception Repositories", ""]
    for item in exception_results:
        repo = item["repository"]
        status = item["status"]
        reason = item.get("reason", "unknown")
        http_status = item.get("observed_http_status")
        http_label = f"HTTP `{http_status}`" if http_status is not None else "unprobed"
        lines.append(
            f"- **`{repo}`** (`{status}`, reason: `{reason}`, rulesets probe: {http_label})"
        )
        if item.get("summary"):
            lines.append(f"  - {item['summary']}")
        if item.get("ready_to_onboard"):
            lines.append(
                "  - **Plan upgrade detected**: Rulesets API returned HTTP `200`; ready to move "
                "into `managed_repositories` in `tooling/rulesets/downstream-rulesets.json`."
            )
        else:
            lines.append(
                "  - Plan upgrade probe: `ready_to_onboard=false` (remains under local hook governance)."
            )
    lines.append("")
    return "\n".join(lines)


def append_github_step_summary(markdown: str) -> bool:
    """Append Markdown content to GITHUB_STEP_SUMMARY when running in GitHub Actions."""
    summary_path = (os.environ.get("GITHUB_STEP_SUMMARY") or "").strip()
    if not summary_path:
        return False
    try:
        with Path(summary_path).open("a", encoding="utf-8") as handle:
            handle.write(markdown)
            if not markdown.endswith("\n"):
                handle.write("\n")
    except OSError as exc:
        raise RulesetSyncError(
            f"failed to write GITHUB_STEP_SUMMARY ({summary_path}): {exc}"
        ) from exc
    return True


def run(argv: list[str] | None = None) -> int:
    """Handle run for argv."""
    parser = argparse.ArgumentParser(
        description="Audit or idempotently apply downstream GitHub Repository Rulesets."
    )
    parser.add_argument(
        "--config",
        type=Path,
        default=None,
        help="Path to declarative ruleset JSON (default: tooling/rulesets/downstream-rulesets.json).",
    )
    parser.add_argument(
        "--main",
        action="store_true",
        help="Use tooling/rulesets/main-ruleset.json to audit or apply turboism/Turboism protect-main.",
    )
    parser.add_argument(
        "--mode",
        choices=("audit", "apply"),
        default="audit",
        help="audit (read-only drift detection) or apply (idempotent POST/PUT).",
    )
    parser.add_argument(
        "--repo",
        action="append",
        dest="repos",
        help="Limit operation to specific owner/repo (repeatable).",
    )
    parser.add_argument(
        "--api-base",
        default=DEFAULT_API_BASE,
        help="GitHub REST API base URL (default: https://api.github.com).",
    )
    parser.add_argument(
        "--token-env",
        default=None,
        help="Environment variable holding GitHub token (default: GITHUB_TOKEN or GH_TOKEN).",
    )
    parser.add_argument(
        "--validate-config",
        action="store_true",
        help="Validate declarative config offline and exit without network requests.",
    )
    parser.add_argument(
        "--skip-main-status-check",
        action="store_true",
        help=(
            "Emergency override: bypass the preflight check requiring default-branch "
            "required status checks to be green before applying merge_queue."
        ),
    )
    parser.add_argument(
        "--github-step-summary",
        action="store_true",
        help="Append Markdown drift/remediation guidance to GITHUB_STEP_SUMMARY when set.",
    )
    parser.add_argument(
        "--print-remediation-summary",
        action="store_true",
        help=(
            "Offline mode: validate config and output the manual admin reconciliation "
            "checklist (also appending to GITHUB_STEP_SUMMARY when --github-step-summary is set)."
        ),
    )
    parser.add_argument(
        "--json",
        action="store_true",
        dest="json_output",
        help="Emit machine-readable JSON summary.",
    )
    args = parser.parse_args(argv)

    try:
        if args.main and args.config is not None:
            raise RulesetSyncError("--main cannot be combined with an explicit --config path")
        config_path = (
            MAIN_RULESET_CONFIG_PATH if args.main else (args.config or DEFAULT_CONFIG_PATH)
        )
        config = load_config(config_path)
        if args.print_remediation_summary:
            markdown = render_remediation_summary(config, is_main=args.main)
            if args.github_step_summary:
                append_github_step_summary(markdown)
            print(markdown)
            return 0
        if args.validate_config:
            summary = {
                "config": str(config_path),
                "ruleset_name": config["baseline"]["ruleset_name"],
                "managed_repositories": [
                    entry["repository"] for entry in config["managed_repositories"]
                ],
                "exceptions": [entry["repository"] for entry in config.get("exceptions", [])],
                "status": "VALID",
            }
            if args.json_output:
                print(json.dumps(summary, indent=2))
            else:
                print(
                    f"downstream-rulesets: config valid "
                    f"({len(summary['managed_repositories'])} managed, "
                    f"{len(summary['exceptions'])} exception(s))"
                )
            return 0

        token = resolve_token(args.token_env)
        if args.mode == "apply" and not token:
            env_hint = args.token_env or "GITHUB_TOKEN / GH_TOKEN"
            raise RulesetSyncError(
                f"--mode apply requires an explicit admin token in {env_hint}; refusing (fail closed)"
            )

        selected = set(args.repos) if args.repos else None
        all_known = {entry["repository"] for entry in config["managed_repositories"]} | {
            entry["repository"] for entry in config.get("exceptions", [])
        }
        if selected:
            unknown = sorted(selected - all_known)
            if unknown:
                raise RulesetSyncError(f"unknown repository filter(s): {unknown}")

        client = GitHubApiClient(api_base=args.api_base, token=token)
        baseline = config["baseline"]
        results: list[dict[str, Any]] = []

        for entry in config["managed_repositories"]:
            if selected and entry["repository"] not in selected:
                continue
            if args.mode == "audit":
                results.append(audit_managed_repo(client, baseline, entry))
            else:
                results.append(
                    apply_managed_repo(
                        client,
                        baseline,
                        entry,
                        skip_main_status_check=args.skip_main_status_check,
                    )
                )

        for entry in config.get("exceptions", []):
            if selected and entry["repository"] not in selected:
                continue
            results.append(evaluate_exception_repo(client, entry, args.mode))

        if args.json_output:
            print(json.dumps({"mode": args.mode, "results": results}, indent=2))
        else:
            print(format_human_report(args.mode, results, is_main=args.main))

        drifted = [
            item
            for item in results
            if item["category"] == "managed" and item["status"] != "IN_SYNC"
        ]
        exceptions = [item for item in results if item["category"] == "exception"]
        if args.mode == "audit":
            if args.github_step_summary:
                if drifted:
                    append_github_step_summary(
                        render_remediation_summary(
                            config, is_main=args.main, drifted_results=drifted
                        )
                    )
                if exceptions:
                    append_github_step_summary(render_exception_summary(exceptions))
            if drifted:
                return 1
        return 0
    except RulesetSyncError as exc:
        print(f"downstream-rulesets: error: {redact(str(exc))}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(run())
