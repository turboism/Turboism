#!/usr/bin/env python3
"""Verify downstream workspace callers pin the latest main-branch reusable commit-hygiene SHA.

Checks that every downstream repository calling
`turboism/Turboism/.github/workflows/reusable-commit-hygiene.yml`:
  1. References the reusable workflow with a full 40-character lowercase commit SHA
     (no mutable branches like `@main` and no mutable tags);
  2. Pins a commit SHA reachable on `turboism/Turboism`'s `main` branch (prevents
     pinning unmerged feature-branch commits such as `4875cee0`);
  3. Matches the latest commit on `main` that modified
     `.github/workflows/reusable-commit-hygiene.yml`.

Pure Python standard library only; strictly event-driven (no polling or sleep loops).
"""

from __future__ import annotations

import argparse
import base64
import json
import os
import re
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass
from pathlib import Path

REUSABLE_WORKFLOW_REL_PATH = ".github/workflows/reusable-commit-hygiene.yml"
REUSABLE_WORKFLOW_PREFIX = "turboism/Turboism/.github/workflows/reusable-commit-hygiene.yml"
FULL_SHA_RE = re.compile(r"^[0-9a-f]{40}$")
RUN_BLOCK_RE = re.compile(r"^(\s*(?:-\s+)?)run\s*:\s*([|>](?:[+-]\d*|\d*[+-]?)?)(?:\s+#.*)?$")
USES_RE = re.compile(r"^(\s*(?:-\s+)?)uses\s*:(.*)$")
SECRET_REDACT_PATTERNS = (
    re.compile(r"gh[pousr]_[A-Za-z0-9]{36}"),
    re.compile(r"github_pat_[A-Za-z0-9_]{20,}"),
    re.compile(r"Bearer\s+[A-Za-z0-9._-]+", re.IGNORECASE),
    re.compile(r"token\s+[A-Za-z0-9._-]+", re.IGNORECASE),
)


@dataclass(frozen=True)
class DownstreamCaller:
    """Metadata for a downstream repository invoking reusable-commit-hygiene.yml."""

    repo: str
    workflow_path: str = ".github/workflows/commit-hygiene.yml"
    default_branch: str = "main"
    private: bool = False
    token_env: str | None = None

    @property
    def repo_name(self) -> str:
        return self.repo.split("/", 1)[1]


# Single source of truth for all downstream callers of reusable-commit-hygiene.yml.
DOWNSTREAM_CALLERS: tuple[DownstreamCaller, ...] = (
    DownstreamCaller(repo="turboism/turboism-www"),
    DownstreamCaller(repo="turboism/turboism-docs"),
    DownstreamCaller(repo="turboism/turboism-plugin-directory"),
    DownstreamCaller(
        repo="turboism/cubism-host-artifacts",
        private=True,
        token_env="CUBISM_HOST_ARTIFACTS_TOKEN",
    ),
)


def redact(text: str | bytes) -> str:
    """Redact potential token or credential substrings before logging."""
    if isinstance(text, bytes):
        text = text.decode("utf-8", errors="replace")
    for pattern in SECRET_REDACT_PATTERNS:
        text = pattern.sub("<redacted>", text)
    return text


def strip_inline_comment(value: str) -> str:
    """Remove an unquoted YAML inline `#` comment."""
    in_single = False
    in_double = False
    for index, ch in enumerate(value):
        if ch == "'" and not in_double:
            in_single = not in_single
        elif ch == '"' and not in_single:
            in_double = not in_double
        elif ch == "#" and not in_single and not in_double:
            if index == 0 or value[index - 1].isspace():
                return value[:index].strip()
    return value.strip()


def unquote(value: str) -> str:
    cleaned = value.strip()
    if len(cleaned) >= 2 and cleaned[0] == cleaned[-1] and cleaned[0] in ("'", '"'):
        return cleaned[1:-1].strip()
    return cleaned


def extract_reusable_pins(workflow_text: str) -> list[tuple[int, str]]:
    """Return `(line_no, ref)` for every `uses:` line referencing reusable-commit-hygiene.yml."""
    pins: list[tuple[int, str]] = []
    lines = workflow_text.splitlines()
    index = 0
    total = len(lines)

    while index < total:
        raw = lines[index]
        stripped = raw.lstrip()
        if not stripped or stripped.startswith("#"):
            index += 1
            continue

        run_block = RUN_BLOCK_RE.match(raw)
        if run_block:
            key_indent = len(run_block.group(1))
            index += 1
            while index < total:
                block_line = lines[index]
                if not block_line.strip():
                    index += 1
                    continue
                if len(block_line) - len(block_line.lstrip()) <= key_indent:
                    break
                index += 1
            continue

        uses_match = USES_RE.match(raw)
        if uses_match:
            ref = unquote(strip_inline_comment(uses_match.group(2)))
            if ref == REUSABLE_WORKFLOW_PREFIX:
                pins.append((index + 1, ""))
            elif ref.startswith(REUSABLE_WORKFLOW_PREFIX + "@"):
                pins.append((index + 1, ref.split("@", 1)[1]))
        index += 1

    return pins


def _run_git(repo_root: Path, args: list[str]) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        ["git", *args],
        cwd=repo_root,
        capture_output=True,
        text=True,
    )


def git_ref_exists(repo_root: Path, ref: str) -> bool:
    probe = _run_git(repo_root, ["rev-parse", "--verify", "-q", f"{ref}^{{commit}}"])
    return probe.returncode == 0


def resolve_main_ref(repo_root: Path, requested_ref: str | None = None) -> str:
    """Resolve the git ref representing `turboism/Turboism`'s main branch."""
    if requested_ref:
        if not git_ref_exists(repo_root, requested_ref):
            raise ValueError(f"main ref '{requested_ref}' does not exist in {repo_root}")
        return requested_ref
    for candidate in ("refs/remotes/origin/main", "refs/heads/main", "HEAD"):
        if git_ref_exists(repo_root, candidate):
            return candidate
    raise ValueError(f"could not resolve a valid main ref in {repo_root}")


def is_commit_on_main(repo_root: Path, sha: str, main_ref: str) -> bool:
    """Return True if `sha` is a valid commit reachable from `main_ref`."""
    if not FULL_SHA_RE.match(sha):
        return False
    probe = _run_git(repo_root, ["merge-base", "--is-ancestor", sha, main_ref])
    if probe.returncode == 0:
        return True
    if probe.returncode in (1, 128):
        return False
    raise subprocess.CalledProcessError(
        probe.returncode,
        ["git", "merge-base", "--is-ancestor", sha, main_ref],
        output=probe.stdout,
        stderr=probe.stderr,
    )


def resolve_expected_sha(repo_root: Path, main_ref: str) -> str:
    """Return the latest commit SHA on `main_ref` touching reusable-commit-hygiene.yml."""
    proc = _run_git(
        repo_root,
        ["log", "-n", "1", "--format=%H", main_ref, "--", REUSABLE_WORKFLOW_REL_PATH],
    )
    if proc.returncode != 0:
        detail = redact(proc.stderr or proc.stdout).strip()
        raise RuntimeError(f"git log failed for {REUSABLE_WORKFLOW_REL_PATH}: {detail}")
    sha = proc.stdout.strip()
    if not FULL_SHA_RE.match(sha):
        raise RuntimeError(
            f"could not determine latest main SHA for {REUSABLE_WORKFLOW_REL_PATH} from '{main_ref}'"
        )
    return sha


def validate_workflow_text(
    repo_root: Path,
    caller: DownstreamCaller,
    workflow_text: str,
    expected_sha: str,
    main_ref: str,
) -> list[str]:
    """Validate that a downstream workflow file pins the expected `main` commit SHA."""
    location = f"{caller.repo}:{caller.workflow_path}"
    pins = extract_reusable_pins(workflow_text)
    if not pins:
        return [
            f"{location}: missing reference to {REUSABLE_WORKFLOW_PREFIX}@<40-char-sha> "
            f"(expected {expected_sha})"
        ]

    violations: list[str] = []
    for line_no, pin in pins:
        if not pin:
            violations.append(
                f"{location}:{line_no}: unpinned reference to {REUSABLE_WORKFLOW_PREFIX} "
                f"(must pin 40-character main SHA {expected_sha})"
            )
        elif not FULL_SHA_RE.match(pin):
            violations.append(
                f"{location}:{line_no}: non-SHA mutable ref '@{pin}' "
                f"(must pin 40-character main SHA {expected_sha})"
            )
        elif not is_commit_on_main(repo_root, pin, main_ref):
            violations.append(
                f"{location}:{line_no}: pinned SHA '{pin}' is not reachable on "
                f"turboism/Turboism main ('{main_ref}'); update to main SHA {expected_sha}"
            )
        elif pin != expected_sha:
            violations.append(
                f"{location}:{line_no}: pinned SHA '{pin}' lags behind latest "
                f"reusable-commit-hygiene.yml main SHA '{expected_sha}'"
            )
    return violations


def fetch_remote_workflow(
    caller: DownstreamCaller,
    token: str | None = None,
    timeout: int = 15,
    api_base: str = "https://api.github.com",
) -> str:
    """Fetch a downstream workflow file via a single GitHub Contents API request."""
    encoded_path = urllib.parse.quote(caller.workflow_path, safe="/")
    encoded_branch = urllib.parse.quote(caller.default_branch, safe="")
    url = f"{api_base.rstrip('/')}/repos/{caller.repo}/contents/{encoded_path}?ref={encoded_branch}"
    headers = {
        "Accept": "application/vnd.github+json",
        "User-Agent": "turboism-commit-hygiene-sync-check",
        "X-GitHub-Api-Version": "2022-11-28",
    }
    if token:
        headers["Authorization"] = f"Bearer {token}"

    request = urllib.request.Request(url, headers=headers)
    with urllib.request.urlopen(request, timeout=timeout) as response:
        payload = json.loads(response.read().decode("utf-8"))

    content = payload.get("content")
    encoding = payload.get("encoding")
    if not isinstance(content, str) or encoding != "base64":
        raise ValueError(
            f"unexpected GitHub Contents API payload for {caller.repo}:{caller.workflow_path}"
        )
    return base64.b64decode(content).decode("utf-8")


def parse_caller_file_overrides(entries: list[str]) -> dict[str, Path]:
    overrides: dict[str, Path] = {}
    for entry in entries:
        if "=" not in entry:
            raise ValueError(f"invalid --caller-file value '{entry}' (expected owner/repo=/path)")
        repo, raw_path = entry.split("=", 1)
        repo = repo.strip()
        path = Path(raw_path.strip())
        if not repo or not raw_path.strip():
            raise ValueError(f"invalid --caller-file value '{entry}' (expected owner/repo=/path)")
        overrides[repo] = path
    return overrides


def resolve_token_for_caller(
    caller: DownstreamCaller,
    env: dict[str, str],
) -> tuple[str | None, bool]:
    """Return `(token, has_dedicated_private_token)` for a caller."""
    if caller.token_env:
        dedicated = (env.get(caller.token_env) or "").strip()
        if dedicated:
            return dedicated, True
    fallback = (env.get("GITHUB_TOKEN") or "").strip()
    return (fallback or None), False


def check_callers(
    repo_root: Path,
    callers: tuple[DownstreamCaller, ...],
    expected_sha: str,
    main_ref: str,
    local_root: Path | None = None,
    caller_files: dict[str, Path] | None = None,
    allow_missing_private_token: bool = False,
    env: dict[str, str] | None = None,
    fetcher=fetch_remote_workflow,
) -> tuple[list[str], list[str], int]:
    """Check all configured downstream callers and return `(violations, notices, checked_count)`."""
    caller_files = caller_files or {}
    env_map = dict(os.environ) if env is None else env
    violations: list[str] = []
    notices: list[str] = []
    checked_count = 0

    for caller in callers:
        workflow_text: str | None = None
        if caller.repo in caller_files:
            path = caller_files[caller.repo]
            if not path.is_file():
                violations.append(f"{caller.repo}: local workflow file not found: {path}")
                continue
            workflow_text = path.read_text(encoding="utf-8")
        elif local_root is not None:
            path = local_root / caller.repo_name / caller.workflow_path
            if not path.is_file():
                violations.append(f"{caller.repo}: local workflow file not found: {path}")
                continue
            workflow_text = path.read_text(encoding="utf-8")
        else:
            token, has_dedicated = resolve_token_for_caller(caller, env_map)
            if caller.private and not has_dedicated and allow_missing_private_token:
                notices.append(
                    f"{caller.repo}: {caller.token_env} is not configured; skipping private "
                    "repository remote check (public downstream callers are still verified)."
                )
                continue
            try:
                workflow_text = fetcher(caller, token=token)
            except urllib.error.HTTPError as exc:
                if (
                    caller.private
                    and exc.code in (401, 403, 404)
                    and not has_dedicated
                    and allow_missing_private_token
                ):
                    notices.append(
                        f"{caller.repo}: HTTP {exc.code} without {caller.token_env}; skipping "
                        "private repository remote check."
                    )
                    continue
                violations.append(
                    f"{caller.repo}:{caller.workflow_path}: failed to fetch via GitHub API "
                    f"(HTTP {exc.code}: {redact(str(exc.reason))})"
                )
                continue
            except Exception as exc:  # noqa: BLE001 - fail closed on fetch error
                violations.append(
                    f"{caller.repo}:{caller.workflow_path}: failed to fetch via GitHub API "
                    f"({redact(str(exc))})"
                )
                continue

        checked_count += 1
        violations.extend(
            validate_workflow_text(repo_root, caller, workflow_text, expected_sha, main_ref)
        )

    return violations, notices, checked_count


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description=(
            "Check that all downstream workspace callers pin the latest main-branch commit SHA "
            "of turboism/Turboism/.github/workflows/reusable-commit-hygiene.yml."
        )
    )
    parser.add_argument(
        "--repo-root",
        type=Path,
        default=Path(__file__).resolve().parent.parent,
        help="Path to the turboism/Turboism git repository root.",
    )
    parser.add_argument(
        "--main-ref",
        default=None,
        help="Git ref representing turboism/Turboism main (defaults to origin/main, main, or HEAD).",
    )
    parser.add_argument(
        "--expected-sha",
        default=None,
        help=(
            "Explicit 40-character expected SHA on main (defaults to latest commit on --main-ref "
            "touching .github/workflows/reusable-commit-hygiene.yml)."
        ),
    )
    parser.add_argument(
        "--local-root",
        type=Path,
        default=None,
        help="Parent directory containing sibling clones of the downstream repositories.",
    )
    parser.add_argument(
        "--caller-file",
        action="append",
        default=[],
        help="Explicit local workflow file mapping in the form owner/repo=/path/to/commit-hygiene.yml.",
    )
    parser.add_argument(
        "--allow-missing-private-token",
        action="store_true",
        help="Skip private downstream repositories with a notice when their read token is absent.",
    )
    parser.add_argument(
        "--warn-only",
        action="store_true",
        help="Report drift violations as warnings and exit 0 (for advisory pull_request checks).",
    )
    args = parser.parse_args(argv)

    repo_root = args.repo_root.resolve()
    try:
        main_ref = resolve_main_ref(repo_root, args.main_ref)
        if args.expected_sha:
            expected_sha = args.expected_sha.strip()
            if not FULL_SHA_RE.match(expected_sha):
                raise ValueError(
                    f"--expected-sha must be a 40-character lowercase hex SHA, got '{expected_sha}'"
                )
            if not is_commit_on_main(repo_root, expected_sha, main_ref):
                raise ValueError(
                    f"--expected-sha '{expected_sha}' is not reachable on '{main_ref}'"
                )
        else:
            expected_sha = resolve_expected_sha(repo_root, main_ref)
        caller_files = parse_caller_file_overrides(args.caller_file)
    except Exception as exc:  # noqa: BLE001 - fail closed on configuration/git error
        print(f"ERROR: {redact(str(exc))}", file=sys.stderr)
        return 2

    violations, notices, checked_count = check_callers(
        repo_root=repo_root,
        callers=DOWNSTREAM_CALLERS,
        expected_sha=expected_sha,
        main_ref=main_ref,
        local_root=args.local_root,
        caller_files=caller_files,
        allow_missing_private_token=args.allow_missing_private_token,
    )

    for notice in notices:
        print(f"::notice::{notice}")

    if violations:
        prefix = "::warning::" if args.warn_only else "::error::"
        stream = sys.stdout if args.warn_only else sys.stderr
        print(
            f"Commit-hygiene downstream SHA sync check found {len(violations)} issue(s) "
            f"(expected main SHA: {expected_sha}):",
            file=stream,
        )
        for violation in violations:
            print(f"{prefix}{violation}", file=stream)
        print(
            "See docs/COMMIT_HYGIENE_SYNC.md for the cross-repository upgrade procedure.",
            file=stream,
        )
        return 0 if args.warn_only else 1

    print(f"OK: verified {checked_count} downstream caller(s) pinned to main SHA {expected_sha}.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
