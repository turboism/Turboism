#!/usr/bin/env python3
"""Fail-closed remote-hygiene checker for the Turboism repository.

Policy: forbidden from remote history
  - environment-variable values and environment files;
  - local configuration/state;
  - AI instructions, prompts, transcripts, tool state;
  - assistant attribution trailers on commits (they name an assistant as a co-author);
  - agent/task/research artifacts and editor swap files;
  - binary model/artwork assets (.cmo3, .can3, .cmo3.bak, .psd, .moc3; distributed via release corpus);
  - third-party Cubism runtime JAR archives (Live2D_Cubism.jar, Live2DCubismCore.jar,
    Live2DCubismMotionSync.jar, Live2DCubismPFUtils.jar, jogl-all.jar);

Allowed:
  - ordinary program local-variable names;
  - source references such as System.getenv("APPDATA");
  - CI secret-name references such as ${{ secrets.NAME }};
  - policy/guard code that names forbidden path classes.

Modes (exactly one):
  --staged             check the index (files staged for commit)
  --worktree           check every currently tracked index blob; used by devCheck
  --outgoing FROM..TO  check every commit in the pushed range, including an
                       add-then-delete intermediate commit and merge results
                       against every parent
  --outgoing-stdin     pre-push hook mode: read '<local-ref> <local-sha>
                       <remote-ref> <remote-sha>' lines from stdin and check
                       each push range; malformed non-empty input fails closed
  --push-url URL       exclude the destination main history for new branches
  --all                check all reachable history
  --commit-msg FILE    check a commit message file for assistant attribution
                       trailers and check the current Git author/committer
                       identities (used by the local commit-msg hook)
  --install-hooks      write local untracked pre-commit / commit-msg / pre-push
                       hooks that invoke this checker and fail closed; refuses
                       to overwrite a pre-existing differing hook

Optional modifiers:
  --strip-coauthor     with --commit-msg, strip assistant Co-authored-by
                       trailers in place instead of failing the commit
  --boundary-file PATH optional cache for incremental --all history scanning.
                       Contains JSON with {rules_fingerprint, tips: [...]}.
                       rules_fingerprint is the SHA-256 of this checker script and
                       the packaging/forbidden-cubism-jars.txt deny list.
                       On match, only new commits from "git rev-list --all --not <tips>"
                       are scanned, updating boundary tips upon a clean exit.
                       Missing, corrupt, or fingerprint-mismatched files fall back
                       to a full scan and rewrite the boundary file.
                       Known limitation: commits uniquely reachable on a deleted ref
                       that were never captured in tips may be omitted from incremental
                       scans (--all without boundary file remains the full-scan escape hatch).

Never prints forbidden file content or secret values. Violation lines are
'<path>: <rule>' and for secret-value signatures '<path>: value-signature=<rule>'
(rule name only, never the matched value). A commit-message violation names the
commit SHA in place of the path. Any diagnostic or path is redacted of
high-confidence token matches before printing. Path, content and message rules
are case-insensitive; env templates are forbidden like every other .env.* file.
Exit codes: 0 clean, 1 violations, 2 error (fail closed). Stdlib only.
"""

import argparse
import hashlib
import json
import os
import re
import stat
import subprocess
import sys
import threading
from pathlib import Path, PurePosixPath

_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

import remote_hygiene_rules as _rules  # noqa: E402
from remote_hygiene_rules import (  # noqa: E402, F401
    _BOM_ENCODINGS,
    ACCEPTED_COAUTHOR_BOTS,
    ALLOWED_ENV_TEMPLATES,
    ASSISTANT_AUTHOR_RULE,
    ASSISTANT_COAUTHOR_DOMAIN_PATTERN,
    ASSISTANT_COAUTHOR_DOMAINS,
    ASSISTANT_COAUTHOR_IDENTITIES,
    ASSISTANT_COAUTHOR_IDENTITY_PATTERN,
    ASSISTANT_COAUTHOR_RULE,
    ASSISTANT_COMMITTER_RULE,
    COAUTHOR_TRAILER_LINE,
    FORBIDDEN_ASSET_SUFFIXES,
    FORBIDDEN_BASENAMES,
    FORBIDDEN_CUBISM_JAR_BASENAMES,
    FORBIDDEN_CUBISM_JAR_LIST,
    FORBIDDEN_PATHS,
    FORBIDDEN_SEGMENTS,
    GIT_SCISSORS_LINE,
    HISTORICAL_EXEMPT_PATHS,
    KEY_MATERIAL_SUFFIXES,
    PROMPT_SUFFIX,
    QUOTE_ESCAPES,
    SECRET_RULES,
    SWAP_SUFFIXES,
    VALIDATION_OUTPUT_SEGMENTS,
    VALIDATION_OUTPUT_SUFFIXES,
    ZERO_SHA,
    _decode_text,
    _is_assistant_coauthor_line,
    _is_assistant_identity,
    _split_commit_msg_scissors,
    _strip_ident_timestamp,
    _unquote,
    classify_path,
    load_forbidden_cubism_jars,
    redact,
    scan_commit_headers,
    scan_commit_message,
    scan_content,
    scan_repository_content,
    strip_assistant_coauthor_trailers,
)


def _is_git_repo(repo):
    probe = subprocess.run(
        ["git", "rev-parse", "--git-dir"],
        cwd=repo,
        capture_output=True,
    )
    return probe.returncode == 0


def scan_current_git_identities(repo):
    """Check current Git author/committer identities via `git var`.

    Inside a Git repository, `git var GIT_AUTHOR_IDENT` and
    `git var GIT_COMMITTER_IDENT` are required and fail closed on error.
    Outside a Git repository (standalone `--commit-msg` file checks), explicit
    `GIT_AUTHOR_*`/`GIT_COMMITTER_*` env vars are still checked, while missing
    global Git identity is ignored.
    """
    rules = []
    if _is_git_repo(repo):
        author_ident = _git_bytes(repo, ["var", "GIT_AUTHOR_IDENT"]).decode(
            "utf-8", errors="replace"
        )
        committer_ident = _git_bytes(repo, ["var", "GIT_COMMITTER_IDENT"]).decode(
            "utf-8", errors="replace"
        )
        if _is_assistant_identity(author_ident):
            rules.append(ASSISTANT_AUTHOR_RULE)
        if _is_assistant_identity(committer_ident):
            rules.append(ASSISTANT_COMMITTER_RULE)
        return rules

    for var_name, name_env, email_env, rule in (
        ("GIT_AUTHOR_IDENT", "GIT_AUTHOR_NAME", "GIT_AUTHOR_EMAIL", ASSISTANT_AUTHOR_RULE),
        (
            "GIT_COMMITTER_IDENT",
            "GIT_COMMITTER_NAME",
            "GIT_COMMITTER_EMAIL",
            ASSISTANT_COMMITTER_RULE,
        ),
    ):
        probe = subprocess.run(
            ["git", "var", var_name],
            cwd=repo,
            capture_output=True,
        )
        if probe.returncode == 0:
            ident = probe.stdout.decode("utf-8", errors="replace")
            if _is_assistant_identity(ident):
                rules.append(rule)
        else:
            env_name = os.environ.get(name_env, "").strip()
            env_email = os.environ.get(email_env, "").strip()
            if env_name or env_email:
                candidate = f"{env_name} <{env_email}>" if env_email else env_name
                if _is_assistant_identity(candidate):
                    rules.append(rule)
    return rules


def scan_commit_msg_file(path, strip=False, repo=None):
    """Check (or strip) assistant co-author trailers in a commit message file
    and validate current Git author/committer identities.

    Returns (violations, stripped_count). Raises on unreadable/missing files so
    the CLI fails closed (exit 2). Even when strip=True removes Co-authored-by
    trailers, disallowed AI author/committer identities still fail closed.
    """
    with open(path, "rb") as fh:
        raw = fh.read()
    message, _ = _decode_text(raw)
    removed = 0
    if strip:
        cleaned, removed = strip_assistant_coauthor_trailers(message)
        if removed > 0:
            with open(path, "w", encoding="utf-8") as fh:
                fh.write(cleaned)
        message_rules = scan_commit_message(cleaned)
    else:
        message_rules = scan_commit_message(message)

    identity_rules = scan_current_git_identities(repo) if repo is not None else []
    violations = [(path, rule) for rule in identity_rules + message_rules]
    return violations, removed


def tracked_paths(repo):
    """Return tracked index paths without enumerating ignored local files."""
    return [
        path.decode("utf-8", errors="replace")
        for path in _git_bytes(repo, ["ls-files", "-z"]).split(b"\x00")
        if path
    ]


def worktree_blob(repo, path):
    """Read one tracked working-tree file without following tracked symlinks."""
    absolute = os.path.join(repo, *PurePosixPath(path).parts)
    if not os.path.lexists(absolute):
        return None  # tracked deletion: there is no current content to scan
    if os.path.islink(absolute):
        return os.readlink(absolute).encode("utf-8", errors="replace")
    with open(absolute, "rb") as handle:
        return handle.read()


def scan_worktree(repo):
    """Scan current tracked files used by devCheck; never opens ignored `.env`."""
    violations = []
    for path in tracked_paths(repo):
        rule = classify_path(path)
        if rule:
            violations.append((path, rule))
        data = worktree_blob(repo, path)
        if data is None:
            continue
        for content_rule in scan_repository_content(path, data):
            violations.append((path, "value-signature=" + content_rule))
    return violations


# --------------------------------------------------------------------------
# git plumbing (deterministic: --no-renames, merge-aware -m, one helper)
# --------------------------------------------------------------------------


def _git_bytes(repo, args):
    return subprocess.run(["git"] + args, cwd=repo, capture_output=True, check=True).stdout


def commit_list(repo, revs):
    """All commit SHAs in rev-list order for the given rev argument(s)."""
    out = _git_bytes(repo, ["rev-list", "--reverse"] + revs).split()
    return [s.decode("ascii") for s in out]


def changed_paths(repo, sha):
    """Added/modified paths in a commit, against every parent for merges.

    Pure deletions are cleanup and carry no new remote path or blob to reject.
    Rename detection stays disabled so a rename is represented as deletion plus
    addition and the new destination is checked normally.
    """
    raw = _git_bytes(
        repo,
        ["diff-tree", "-m", "--no-commit-id", "--root", "--no-renames", "--raw", "-r", "-z", sha],
    )
    toks = [t for t in raw.split(b"\x00") if t]
    results = []
    i = 0
    while i + 1 < len(toks):
        meta, path = toks[i], _unquote(toks[i + 1])
        i += 2
        if not meta.startswith(b":") or meta.startswith(b"::"):
            continue
        fields = meta.split()
        if len(fields) >= 5 and fields[4] in (b"A", b"M") and path:
            results.append(path.decode("utf-8", errors="replace"))
    return results


def changed_blobs(repo, sha, read_blob):
    """(path, rule) for secret signatures in added/modified blobs, scanning
    every parent of a merge so merge-resolution content is never skipped."""
    raw = _git_bytes(
        repo,
        ["diff-tree", "-m", "--no-commit-id", "--root", "--no-renames", "--raw", "-r", "-z", sha],
    )
    toks = [t for t in raw.split(b"\x00") if t]
    results = []
    i = 0
    while i + 1 < len(toks):
        meta, path = toks[i], _unquote(toks[i + 1])
        i += 2
        if not meta.startswith(b":") or meta.startswith(b"::"):
            continue
        fields = meta.split()
        # per-parent raw record: :mode oldmode oldsha newsha status
        if len(fields) < 5 or fields[4] not in (b"A", b"M"):
            continue
        new_sha = fields[3].decode("ascii")
        if new_sha == ZERO_SHA or not path:
            continue
        decoded_path = path.decode("utf-8", errors="replace")
        for rule in scan_repository_content(decoded_path, read_blob(new_sha)):
            results.append((decoded_path, "value-signature=" + rule))
    return results


class BlobReader:
    """Blob reader representation."""

    def __init__(self, repo):
        self._p = subprocess.Popen(
            ["git", "-C", repo, "cat-file", "--batch"],
            stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,
        )
        self._cache = {}

    def read_object(self, sha):
        """(object type, content) for one object; a missing object is empty."""
        if sha in self._cache:
            return self._cache[sha]
        self._p.stdin.write(sha.encode("ascii") + b"\n")
        self._p.stdin.flush()
        header = self._p.stdout.readline()
        parts = header.split()
        if len(parts) < 3:
            entry = (b"", b"")
        else:
            size = int(parts[2])
            entry = (parts[1], self._p.stdout.read(size + 1)[:-1])
        self._cache[sha] = entry
        return entry

    def read(self, sha):
        """Blob content; empty bytes for every other object type."""
        objtype, data = self.read_object(sha)
        return data if objtype == b"blob" else b""

    def close(self):
        """Handle close."""
        try:
            self._p.stdin.close()
            self._p.wait(timeout=10)
        except Exception:
            self._p.kill()


# --------------------------------------------------------------------------
# scan drivers
# --------------------------------------------------------------------------


def scan_staged(repo):
    """Scan staged."""
    violations = []
    reader = BlobReader(repo)
    try:
        raw = _git_bytes(repo, ["diff", "--cached", "--no-renames", "--raw", "-z"])
        toks = [t for t in raw.split(b"\x00") if t]
        i = 0
        while i + 1 < len(toks):
            meta, path = toks[i], _unquote(toks[i + 1])
            i += 2
            if not meta.startswith(b":") or meta.startswith(b"::"):
                continue
            fields = meta.split()
            if len(fields) < 5:
                continue
            status = fields[4]
            decoded_path = path.decode("utf-8", errors="replace")
            if status in (b"A", b"M"):
                rule = classify_path(decoded_path)
                if rule:
                    violations.append((decoded_path, rule))
                new_sha = fields[3].decode("ascii")
                if new_sha != ZERO_SHA:
                    for rule in scan_repository_content(decoded_path, reader.read(new_sha)):
                        violations.append((decoded_path, "value-signature=" + rule))
    finally:
        reader.close()
    return violations


DIFF_TREE_BATCH_ARGS = (
    "git",
    "diff-tree",
    "--stdin",
    "-m",
    "--no-commit-id",
    "--root",
    "--no-renames",
    "--raw",
    "-r",
    "-z",
)
CAT_FILE_BATCH_ARGS = ("git", "-C")
CAT_FILE_BATCH_SUFFIX = ("cat-file", "--batch")
SUBPROCESS_WAIT_TIMEOUT_SECONDS = 10


def _iter_git_objects(repo, shas):
    """Stream (sha, objtype, data) tuples through one batched git cat-file process."""
    if not shas:
        return
    proc = subprocess.Popen(
        [*CAT_FILE_BATCH_ARGS, repo, *CAT_FILE_BATCH_SUFFIX],
        stdin=subprocess.PIPE,
        stdout=subprocess.PIPE,
    )
    assert proc.stdin is not None and proc.stdout is not None
    feed_errors = []

    def _feed():
        try:
            proc.stdin.write(("\n".join(shas) + "\n").encode("ascii"))
            proc.stdin.close()
        except OSError as exc:
            feed_errors.append(exc)

    feeder = threading.Thread(target=_feed, daemon=True)
    feeder.start()
    try:
        for sha in shas:
            header = proc.stdout.readline()
            parts = header.split()
            if len(parts) < 3:
                yield sha, b"", b""
            else:
                size = int(parts[2])
                yield sha, parts[1], proc.stdout.read(size + 1)[:-1]
    finally:
        proc.stdout.close()
        feeder.join(timeout=SUBPROCESS_WAIT_TIMEOUT_SECONDS)
        try:
            proc.wait(timeout=SUBPROCESS_WAIT_TIMEOUT_SECONDS)
        except subprocess.TimeoutExpired:
            proc.kill()
            proc.wait()
    if proc.returncode != 0:
        raise subprocess.CalledProcessError(proc.returncode, proc.args)
    if feed_errors:
        raise feed_errors[0]


def scan_commits(repo, shas):
    """Scan commit headers, messages, changed paths, and unique added or modified blobs."""
    unique_shas = list(dict.fromkeys(shas))
    if not unique_shas:
        return []
    violations = []
    for sha, objtype, data in _iter_git_objects(repo, unique_shas):
        if objtype == b"commit":
            header_bytes, _sep, message_bytes = data.partition(b"\n\n")
            header_text = header_bytes.decode("utf-8", errors="replace")
            message = message_bytes.decode("utf-8", errors="replace")
            for rule in scan_commit_headers(header_text):
                violations.append((sha, rule))
            for rule in scan_commit_message(message):
                violations.append((sha, rule))
    diff_proc = subprocess.run(
        DIFF_TREE_BATCH_ARGS,
        cwd=repo,
        input=("\n".join(unique_shas) + "\n").encode("ascii"),
        capture_output=True,
        check=True,
    )
    toks = [t for t in diff_proc.stdout.split(b"\x00") if t]
    seen_paths = set()
    blob_to_paths = {}
    i = 0
    while i + 1 < len(toks):
        meta, path = toks[i], _unquote(toks[i + 1])
        i += 2
        if not meta.startswith(b":") or meta.startswith(b"::"):
            continue
        fields = meta.split()
        if len(fields) < 5 or fields[4] not in (b"A", b"M") or not path:
            continue
        decoded_path = path.decode("utf-8", errors="replace")
        if decoded_path not in seen_paths:
            seen_paths.add(decoded_path)
            rule = classify_path(decoded_path)
            if rule:
                violations.append((decoded_path, rule))
        new_sha = fields[3].decode("ascii")
        if new_sha != ZERO_SHA:
            blob_to_paths.setdefault(new_sha, set()).add(decoded_path)
    for new_sha, objtype, data in _iter_git_objects(repo, list(blob_to_paths)):
        if objtype != b"blob":
            continue
        content_rules = scan_repository_content("", data)
        if not content_rules:
            continue
        for decoded_path in blob_to_paths[new_sha]:
            for rule in content_rules:
                violations.append((decoded_path, "value-signature=" + rule))
    return violations


def parse_push_lines(raw):
    """Parse pre-push stdin: '<local-ref> <local-sha> <remote-ref> <remote-sha>'.
    Any malformed non-empty line raises (fail closed). Base resolution is done
    separately by resolve_push_base (remote may be unavailable locally)."""
    entries = []
    for lineno, line in enumerate(raw.splitlines(), 1):
        parts = line.split()
        if len(parts) != 4:
            raise ValueError(f"malformed push line {lineno}: got {len(parts)} fields, need 4")
        local_ref, local_sha, remote_ref, remote_sha = parts
        entries.append((local_ref, local_sha, remote_ref, remote_sha))
    return entries


BRANCH_PREFIX = "refs/heads/"
MAIN_REF = BRANCH_PREFIX + "main"
REMOTE_QUERY_TIMEOUTS_SECONDS = (15, 30)
REMOTE_UNAVAILABLE = "remote-hygiene: destination main unavailable, scanning full history"
REMOTE_BASE = "remote-hygiene: excluding existing destination main history at"
REMOTE_TIP_PATTERN = re.compile(rb"[0-9a-f]{40}")
REMOTE_QUERY = ("git", "ls-remote", "--refs", "--")
COMMIT_PROBE = ("git", "cat-file", "-e")
COMMIT_SUFFIX = "^{commit}"
PUSH_URL_OPTION = "--push-url"
PUSH_URL_HELP = "use the push destination to identify existing main history for new branches"


def query_destination_main(repo: str, url: str) -> list[bytes]:
    """Allow one retry when a transient transport failure prevents a remote lookup."""
    for timeout in REMOTE_QUERY_TIMEOUTS_SECONDS:
        try:
            result = subprocess.run(
                [*REMOTE_QUERY, url, MAIN_REF],
                cwd=repo,
                stdin=subprocess.DEVNULL,
                capture_output=True,
                timeout=timeout,
                check=True,
            )
            return result.stdout.split()
        except subprocess.SubprocessError:
            continue
    return []


def destination_main(repo: str, url: str) -> str | None:
    """Trust only a live destination ref that the local object database can resolve."""
    try:
        fields = query_destination_main(repo, url)
        if (
            not fields
            or fields[1:] != [MAIN_REF.encode()]
            or not REMOTE_TIP_PATTERN.fullmatch(fields[0])
        ):
            return None
        tip = fields[0].decode()
        subprocess.run(
            [*COMMIT_PROBE, tip + COMMIT_SUFFIX], cwd=repo, capture_output=True, check=True
        )
        return tip
    except (OSError, subprocess.SubprocessError):
        return None


def new_branch(remote_ref: str, remote_sha: str) -> bool:
    """Keep tag creation, main creation and existing ref updates on their original scan paths."""
    return (
        remote_sha == ZERO_SHA and remote_ref.startswith(BRANCH_PREFIX) and remote_ref != MAIN_REF
    )


def resolve_push_base(repo, local_sha, remote_sha):
    """Scan base for a pushed ref.

    - remote all-zero (new remote ref) -> None (scan the whole local branch);
    - remote commit unavailable locally (first history-rewrite push: the old
      remote SHA was sanitized away) or present but not an ancestor of the
      local tip (non-fast-forward) -> None (scan the whole local branch -
      strictly more coverage, never a skip);
    - remote available and an ancestor -> remote_sha (scan only remote..local).

    Unexpected Git errors raise (fail closed, redacted, no traceback); the
    expected missing-object (rev-parse --verify -q status 1) and the expected
    non-ancestor (merge-base --is-ancestor status 1) are handled."""
    if remote_sha == ZERO_SHA:
        return None
    probe = subprocess.run(
        ["git", "rev-parse", "--verify", "-q", remote_sha + "^{commit}"],
        cwd=repo,
        capture_output=True,
    )
    if probe.returncode == 1:
        return None  # expected: object unavailable locally
    if probe.returncode != 0:
        raise subprocess.CalledProcessError(
            probe.returncode,
            ["git", "rev-parse", "--verify", "-q", remote_sha + "^{commit}"],
            output=probe.stdout,
            stderr=probe.stderr,
        )
    ancestor = subprocess.run(
        ["git", "merge-base", "--is-ancestor", remote_sha, local_sha], cwd=repo, capture_output=True
    )
    if ancestor.returncode == 0:
        return remote_sha
    if ancestor.returncode == 1:
        return None  # expected: non-fast-forward
    raise subprocess.CalledProcessError(
        ancestor.returncode,
        ["git", "merge-base", "--is-ancestor", remote_sha, local_sha],
        output=ancestor.stdout,
        stderr=ancestor.stderr,
    )


# --------------------------------------------------------------------------
# boundary file & incremental scan helpers
# --------------------------------------------------------------------------


def compute_rules_fingerprint():
    """SHA-256 hex digest of this checker script, its rules module, and the forbidden Cubism JAR list.

    The deny list and rules module are part of the rule set, so editing them
    invalidates cached boundary files exactly like editing this script.
    """
    digest = hashlib.sha256()
    for path in (
        os.path.realpath(__file__),
        os.path.realpath(_rules.__file__),
        FORBIDDEN_CUBISM_JAR_LIST,
    ):
        with open(path, "rb") as fh:
            digest.update(fh.read())
    return digest.hexdigest()


def load_boundary_file(path):
    """Load boundary JSON. Returns dict if valid, else None (fail-safe fallback)."""
    if not os.path.isfile(path):
        return None
    try:
        with open(path, encoding="utf-8") as fh:
            data = json.load(fh)
        if not isinstance(data, dict):
            return None
        if not isinstance(data.get("rules_fingerprint"), str):
            return None
        tips = data.get("tips")
        if not isinstance(tips, list):
            return None
        for tip in tips:
            if not isinstance(tip, str):
                return None
        return data
    except Exception:
        return None


def write_boundary_file(path, data):
    """Write boundary JSON atomically."""
    dir_name = os.path.dirname(os.path.abspath(path))
    if dir_name:
        os.makedirs(dir_name, exist_ok=True)
    tmp_path = f"{path}.tmp.{os.getpid()}"
    content = json.dumps(data, indent=2, sort_keys=True) + "\n"
    with open(tmp_path, "w", encoding="utf-8") as fh:
        fh.write(content)
    os.replace(tmp_path, path)


def get_head_sha(repo):
    """Return HEAD commit SHA if resolvable, else None."""
    try:
        return _git_bytes(repo, ["rev-parse", "HEAD"]).decode("ascii").strip()
    except subprocess.CalledProcessError:
        return None


def scan_all_history(repo, boundary_file=None):
    """Scan reachable history, optionally using a boundary file for incremental speedup.

    Returns (violations, scanned_count, skipped_count).
    If boundary_file is specified and scan is clean, updates the boundary file.
    """
    all_commits = set(commit_list(repo, ["--all"]))
    total_commits = len(all_commits)

    if not boundary_file:
        commits = sorted(all_commits, key=lambda s: s)
        violations = scan_commits(repo, commits)
        return violations, len(commits), 0

    fingerprint = compute_rules_fingerprint()
    boundary = load_boundary_file(boundary_file)

    is_incremental = False
    valid_tips = []
    if boundary is not None and boundary.get("rules_fingerprint") == fingerprint:
        original_tips = boundary.get("tips", [])
        valid_tips = [t for t in original_tips if t in all_commits]
        if valid_tips:
            is_incremental = True

    if is_incremental:
        raw_commits = commit_list(repo, ["--all", "--not"] + valid_tips)
        commits_to_scan = sorted(set(raw_commits), key=lambda s: s)
    else:
        commits_to_scan = sorted(all_commits, key=lambda s: s)

    scanned_count = len(commits_to_scan)
    skipped_count = max(0, total_commits - scanned_count)

    violations = scan_commits(repo, commits_to_scan)

    if not violations:
        head = get_head_sha(repo)
        if is_incremental:
            new_tips = set(valid_tips)
            if head:
                new_tips.add(head)
        else:
            new_tips = set(commit_list(repo, ["--all", "--no-walk"]))
            if head:
                new_tips.add(head)
            if valid_tips:
                new_tips.update(valid_tips)

        write_boundary_file(
            boundary_file,
            {
                "rules_fingerprint": fingerprint,
                "tips": sorted(new_tips),
            },
        )
    return violations, scanned_count, skipped_count


# --------------------------------------------------------------------------
# hooks
# --------------------------------------------------------------------------

PRE_COMMIT_HOOK = """#!/bin/sh
# Generated by scripts/check_remote_hygiene.py --install-hooks (untracked, local-only).
# Fail closed: if the checker is missing or errors, the commit is refused.
set -eu
repo="$(git rev-parse --show-toplevel)"
if [ ! -f "$repo/scripts/check_remote_hygiene.py" ]; then
  echo "remote-hygiene: checker missing; refusing commit (fail closed)" >&2
  exit 1
fi
exec python3 "$repo/scripts/check_remote_hygiene.py" --staged
"""

PRE_PUSH_HOOK = """#!/bin/sh
# Generated by scripts/check_remote_hygiene.py --install-hooks (untracked, local-only).
# Fail closed: if the checker is missing or errors, the push is refused.
set -eu
repo="$(git rev-parse --show-toplevel)"
if [ ! -f "$repo/scripts/check_remote_hygiene.py" ]; then
  echo "remote-hygiene: checker missing; refusing push (fail closed)" >&2
  exit 1
fi
exec python3 "$repo/scripts/check_remote_hygiene.py" --outgoing-stdin --push-url="${2:-}"
"""

COMMIT_MSG_HOOK = """#!/bin/sh
# Generated by scripts/check_remote_hygiene.py --install-hooks (untracked, local-only).
# Fail closed: if the checker is missing or errors, the commit is refused.
set -eu
repo="$(git rev-parse --show-toplevel)"
if [ ! -f "$repo/scripts/check_remote_hygiene.py" ]; then
  echo "remote-hygiene: checker missing; refusing commit (fail closed)" >&2
  exit 1
fi
if [ "${TURBOISM_STRIP_COAUTHOR:-0}" = "1" ]; then
  exec python3 "$repo/scripts/check_remote_hygiene.py" -C "$repo" --commit-msg "$1" --strip-coauthor
fi
exec python3 "$repo/scripts/check_remote_hygiene.py" -C "$repo" --commit-msg "$1"
"""


def install_hooks(repo):
    """Preflight-atomic hook installation.
    First inspect all target hooks completely: any existing hook that is a
    symlink or differs from the generated bytes fails closed (exit 2)
    before anything is written or chmodded. After the full preflight passes,
    byte-identical existing hooks get the user-execute bit (all other mode
    bits preserved) and missing hooks are created executable. File creation
    and chmod only happen once every target has been validated."""
    hooks_dir = _git_bytes(repo, ["rev-parse", "--git-path", "hooks"]).decode().strip()
    if not os.path.isabs(hooks_dir):
        hooks_dir = os.path.join(repo, hooks_dir)
    hooks_dir = os.path.abspath(hooks_dir)
    os.makedirs(hooks_dir, exist_ok=True)
    generated = {
        "pre-commit": PRE_COMMIT_HOOK,
        "commit-msg": COMMIT_MSG_HOOK,
        "pre-push": PRE_PUSH_HOOK,
    }
    existing = {}
    for name in generated:
        path = os.path.join(hooks_dir, name)
        if os.path.lexists(path):
            if os.path.islink(path):
                raise RuntimeError(
                    f"existing hook at {path} is a symlink; refusing to touch it (fail closed)"
                )
            with open(path, "rb") as fh:
                existing[name] = (path, fh.read())
    # preflight: every existing hook must be byte-identical
    for name, body in generated.items():
        if name in existing:
            path, data = existing[name]
            if data != body.encode("utf-8"):
                raise RuntimeError(
                    f"existing hook at {path} differs from the generated hook; "
                    "refusing to overwrite (fail closed)"
                )
    # apply (only after the whole preflight passed)
    installed = []
    for name, body in generated.items():
        path = os.path.join(hooks_dir, name)
        if name in existing:
            mode = os.stat(path).st_mode
            os.chmod(path, mode | stat.S_IXUSR)  # user-executable, other bits kept
        else:
            with open(path, "w", encoding="utf-8") as fh:
                fh.write(body)
            os.chmod(path, 0o755)
        installed.append(path)
    return installed


# --------------------------------------------------------------------------
# CLI
# --------------------------------------------------------------------------


def run(argv, repo=None):
    """Handle run for argv, repo."""
    repo = repo or os.getcwd()
    parser = argparse.ArgumentParser(
        prog="check_remote_hygiene.py",
        description="Fail-closed remote-hygiene checker (stdlib only).",
    )
    parser.add_argument("-C", "--repo", default=repo, help="repository root to scan (default: cwd)")
    parser.add_argument(
        "--boundary-file", metavar="PATH", help="cache file for incremental --all history scanning"
    )
    parser.add_argument(
        "--strip-coauthor",
        action="store_true",
        help="with --commit-msg, strip assistant Co-authored-by trailers in place",
    )
    modes = parser.add_mutually_exclusive_group(required=False)
    modes.add_argument("--staged", action="store_true", help="check staged (index) changes")
    modes.add_argument(
        "--worktree", action="store_true", help="check every currently tracked index blob"
    )
    modes.add_argument(
        "--outgoing",
        metavar="FROM..TO",
        action="append",
        default=[],
        help="check every commit in the pushed range",
    )
    modes.add_argument(
        "--outgoing-stdin",
        action="store_true",
        help="read pre-push stdin push lines and check ranges",
    )
    parser.add_argument(PUSH_URL_OPTION, help=PUSH_URL_HELP)
    modes.add_argument("--all", action="store_true", help="check all reachable history")
    modes.add_argument(
        "--commit-msg",
        metavar="FILE",
        help="check a commit message file for assistant co-author trailers",
    )
    modes.add_argument(
        "--install-hooks",
        action="store_true",
        help="write local untracked pre-commit/commit-msg/pre-push hooks",
    )
    args = parser.parse_args(argv)
    if not any(
        [
            args.staged,
            args.worktree,
            args.outgoing,
            args.outgoing_stdin,
            args.all,
            args.commit_msg,
            args.install_hooks,
        ]
    ):
        if args.boundary_file:
            args.all = True
        else:
            parser.error(
                "one of the arguments --staged --worktree --outgoing "
                "--outgoing-stdin --all --commit-msg --install-hooks is required"
            )
    elif args.boundary_file and not args.all:
        parser.error("--boundary-file can only be used with --all")
    if args.strip_coauthor and not args.commit_msg:
        parser.error("--strip-coauthor can only be used with --commit-msg")
    boundary_file = args.boundary_file
    if boundary_file and not os.path.isabs(boundary_file):
        boundary_file = os.path.normpath(os.path.join(args.repo, boundary_file))
    scanned_count = None
    skipped_count = None
    stripped_count = 0
    try:
        if args.install_hooks:
            for path in install_hooks(args.repo):
                print("installed hook:", path)
            return 0
        if args.commit_msg:
            violations, stripped_count = scan_commit_msg_file(
                args.commit_msg, strip=args.strip_coauthor, repo=args.repo
            )
        elif args.staged:
            violations = scan_staged(args.repo)
        elif args.worktree:
            violations = scan_worktree(args.repo)
        elif args.outgoing:
            violations = scan_commits(args.repo, commit_list(args.repo, args.outgoing))
        elif args.outgoing_stdin:
            entries = parse_push_lines(sys.stdin.read())
            if not entries:
                print(
                    "remote-hygiene: no push refs on stdin; refusing (fail closed)", file=sys.stderr
                )
                return 2
            violations = []
            main_tip = None
            if args.push_url and any(new_branch(ref, sha) for _, _, ref, sha in entries):
                main_tip = destination_main(args.repo, args.push_url)
                if main_tip:
                    print(REMOTE_BASE, main_tip, file=sys.stderr)
                else:
                    print(REMOTE_UNAVAILABLE, file=sys.stderr)
            for _local_ref, local_sha, remote_ref, remote_sha in entries:
                base = (
                    main_tip
                    if new_branch(remote_ref, remote_sha)
                    else resolve_push_base(args.repo, local_sha, remote_sha)
                )
                if base is None:
                    ranges = [local_sha]  # new/unavailable/non-ff: whole branch
                else:
                    ranges = [base + ".." + local_sha]
                violations.extend(scan_commits(args.repo, commit_list(args.repo, ranges)))
        elif args.all:
            violations, scanned_count, skipped_count = scan_all_history(args.repo, boundary_file)
    except subprocess.CalledProcessError as exc:
        print(
            f"remote-hygiene: git error ({redact(exc.stderr or exc.stdout or str(exc))}); refusing (fail closed)",
            file=sys.stderr,
        )
        return 2
    except Exception as exc:  # noqa: BLE001 - fail closed on any checker error
        print(
            f"remote-hygiene: checker error: {redact(str(exc))}; refusing (fail closed)",
            file=sys.stderr,
        )
        return 2
    if violations:
        for path, rule in sorted(set(violations)):
            print(f"{redact(path)}: {rule}")
        if any(rule in (ASSISTANT_AUTHOR_RULE, ASSISTANT_COMMITTER_RULE) for _, rule in violations):
            print(
                "remote-hygiene: disallowed AI author/committer identity detected; "
                "set git user.name / user.email (or unset GIT_AUTHOR_* / GIT_COMMITTER_*) "
                "and retry (for existing commits, rewrite with "
                "`git commit --amend --reset-author --no-edit`).",
                file=sys.stderr,
            )
        return 1
    if args.boundary_file:
        print(f"remote-hygiene: clean (scanned {scanned_count}, skipped {skipped_count})")
    elif stripped_count > 0:
        print(f"remote-hygiene: stripped {stripped_count} assistant co-author trailer(s)")
    else:
        print("remote-hygiene: clean")
    return 0


def main():
    """CLI entry point for check_remote_hygiene.py."""
    sys.exit(run(sys.argv[1:]))


if __name__ == "__main__":
    main()
