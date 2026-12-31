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
from pathlib import Path, PurePosixPath

# --------------------------------------------------------------------------
# path rules (canonical names are lowercase; matching is case-insensitive)
# --------------------------------------------------------------------------

FORBIDDEN_SEGMENTS = frozenset(
    {
        ".agent-artifacts",
        ".artifacts",
        ".research-artifacts",
        ".pi-subagents",
        ".claude",
        ".cursor",
        ".pi",
        ".specify",
        ".windsurf",
        "cubism-ref",
        "docs-internal",
        "docs_internal",
        "generated-references",
        "host-evidence",
        "prompts",
        "research",
        "specs",
        "validation-artifact",
    }
)

FORBIDDEN_PATHS = frozenset(
    {
        "evidence",
        "runtime/logs",
        "spec",
    }
)

FORBIDDEN_BASENAMES = frozenset(
    {
        "agents.md",
        "claude.md",
        "gemini.md",
        "copilot.md",
        ".agents.md.swp",
        ".env",
        ".envrc",
        "local.properties",
    }
)
FORBIDDEN_CUBISM_JAR_LIST = (
    Path(__file__).resolve().parents[1] / "packaging" / "forbidden-cubism-jars.txt"
)


def load_forbidden_cubism_jars(path=FORBIDDEN_CUBISM_JAR_LIST):
    """Load forbidden cubism jars."""
    names = frozenset(
        line.strip().lower()
        for line in path.read_text(encoding="utf-8").splitlines()
        if line.strip()
    )
    if not names:
        raise RuntimeError(f"forbidden Cubism JAR list is empty: {path}")
    return names


FORBIDDEN_CUBISM_JAR_BASENAMES = load_forbidden_cubism_jars()
ALLOWED_ENV_TEMPLATES = frozenset({".env.example"})

SWAP_SUFFIXES = (".swp", ".swo", ".swn", ".swx")
PROMPT_SUFFIX = ".prompt.md"
VALIDATION_OUTPUT_SEGMENTS = frozenset(
    {
        "build",
        "dist",
        "evidence",
        "log",
        "logs",
        "out",
        "result",
        "results",
    }
)
VALIDATION_OUTPUT_SUFFIXES = (".class", ".jar", ".log")
HISTORICAL_EXEMPT_PATHS = frozenset(
    {
        "validation/model-import-3d-auto-atlas/results/5304-native-r7-lifecycle.json",
        "validation/model-import-3d-auto-atlas/results/5304-native-r7.json",
    }
)
ZERO_SHA = "0" * 40

# --------------------------------------------------------------------------
# content rules: high-confidence secret-value signatures (name only on report)
# --------------------------------------------------------------------------

SECRET_RULES = (
    (re.compile(r"^-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----$", re.MULTILINE), "private-key-block"),
    (re.compile(r"\bgh[pousr]_[A-Za-z0-9]{36}\b"), "github-pat"),
    (re.compile(r"\bgithub_pat_[A-Za-z0-9_]{20,}\b"), "github-pat-fine"),
    (re.compile(r"\bAKIA[0-9A-Z]{16}\b"), "aws-access-key"),
    (re.compile(r"\bxox[baprs]-[A-Za-z0-9-]{10,}\b"), "slack-token"),
    (re.compile(r"\bsk-[A-Za-z0-9_-]{20,}\b"), "openai-api-key"),
    (re.compile(r"\bAIza[0-9A-Za-z_-]{35}\b"), "google-api-key"),
)

QUOTE_ESCAPES = {
    b"a": b"\a",
    b"b": b"\b",
    b"f": b"\f",
    b"n": b"\n",
    b"r": b"\r",
    b"t": b"\t",
    b"v": b"\v",
    b"\\": b"\\",
    b'"': b'"',
}

# --------------------------------------------------------------------------
# commit message rules: no assistant attribution on pushed commits
# --------------------------------------------------------------------------

# A co-author trailer names a person who wrote part of the change. An assistant
# identity or AI vendor email domain there misstates authorship and attaches
# the assistant to the remote contributor graph, so a trailer must name a human
# contributor or an explicitly accepted workspace automation bot.
ASSISTANT_COAUTHOR_IDENTITIES = (
    "aider",
    "amp",
    "claude",
    "cline",
    "codex",
    "copilot",
    "cursor",
    "deepseek",
    "devin",
    "gemini",
    "glm",
    "kiro",
    "mistral",
    "openhands",
    "sisyphus",
    "vibe",
    "windsurf",
)
ASSISTANT_COAUTHOR_DOMAINS = (
    "aider.chat",
    "all-hands.dev",
    "ampcode.com",
    "anthropic.com",
    "cline.bot",
    "codeium.com",
    "cognition.ai",
    "cursor.com",
    "deepseek.com",
    "mistral.ai",
    "openai.com",
    "zhipuai.cn",
)
ACCEPTED_COAUTHOR_BOTS = frozenset(
    {
        "google-labs-stitch[bot]",
        "github-actions[bot]",
        "turboism-plugin-directory[bot]",
        "turboism[bot]",
        "turboism-agent",
    }
)
COAUTHOR_TRAILER_LINE = re.compile(
    r"^[ \t]*co-authored-by:[ \t]*(.*)$",
    re.IGNORECASE,
)
ASSISTANT_COAUTHOR_IDENTITY_PATTERN = re.compile(
    r"\b(?:" + "|".join(ASSISTANT_COAUTHOR_IDENTITIES) + r")\b",
    re.IGNORECASE,
)
ASSISTANT_COAUTHOR_DOMAIN_PATTERN = re.compile(
    r"@(?:[a-z0-9-]+\.)*(?:"
    + "|".join(re.escape(domain) for domain in ASSISTANT_COAUTHOR_DOMAINS)
    + r")(?=$|[\s>,;])",
    re.IGNORECASE,
)
ASSISTANT_COAUTHOR_RULE = "assistant-coauthor-trailer"
ASSISTANT_AUTHOR_RULE = "assistant-author-identity"
ASSISTANT_COMMITTER_RULE = "assistant-committer-identity"
GIT_SCISSORS_LINE = "# ------------------------ >8 ------------------------"

# Private-key and keystore files are credential material by path alone, even when
# their contents would evade the value-signature rules below (e.g. encrypted PEM).
KEY_MATERIAL_SUFFIXES = (".pem", ".key", ".keystore", ".jks", ".p12", ".pfx")

# Model and artwork binary assets must not be committed directly to Git;
# they are distributed as versioned release assets via test corpus tooling.
FORBIDDEN_ASSET_SUFFIXES = (
    ".cmo3.bak",
    ".cmo3",
    ".can3",
    ".psd",
    ".moc3",
)

# BOMs mark encodings whose bytes contain NULs: the binary-skip heuristic must not
# fire on them, and secret signatures are only visible after decoding correctly.
# UTF-32 LE shares its first two bytes with the UTF-16 LE BOM, so it is tested first.
_BOM_ENCODINGS = (
    (b"\x00\x00\xfe\xff", "utf-32"),
    (b"\xff\xfe\x00\x00", "utf-32"),
    (b"\xef\xbb\xbf", "utf-8-sig"),
    (b"\xff\xfe", "utf-16"),
    (b"\xfe\xff", "utf-16"),
)


def _decode_text(data):
    """Return (text, had_bom): BOM-marked encodings decode under their own codec."""
    for bom, encoding in _BOM_ENCODINGS:
        if data.startswith(bom):
            return data.decode(encoding, errors="replace"), True
    return data.decode("utf-8", errors="replace"), False


def redact(text):
    """Replace high-confidence secret-shaped substrings with <redacted>.

    Unanchored on the left so a token embedded in a filename or prefix
    (e.g. 'zz_ghp_...log') is still redacted before any diagnostic echo.
    Over-redaction in diagnostics is safe. Accepts str or bytes (Git
    diagnostics) and never raises on bytes input."""
    if isinstance(text, bytes):
        text = text.decode("utf-8", errors="replace")
    for rx in (
        re.compile(r"gh[pousr]_[A-Za-z0-9]{36}"),
        re.compile(r"github_pat_[A-Za-z0-9_]{20,}"),
        re.compile(r"AKIA[0-9A-Z]{16}"),
        re.compile(r"xox[baprs]-[A-Za-z0-9-]{10,}"),
        re.compile(r"sk-[A-Za-z0-9_-]{20,}"),
        re.compile(r"AIza[0-9A-Za-z_-]{35}"),
        re.compile(r"-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----"),
    ):
        text = rx.sub("<redacted>", text)
    return text


def _unquote(path_token):
    """Undo git's C-style quoting of paths (used with the -z raw format)."""
    if not (path_token.startswith(b'"') and path_token.endswith(b'"')):
        return path_token
    out = bytearray()
    body = path_token[1:-1]
    i = 0
    while i < len(body):
        c = body[i : i + 1]
        if c == b"\\" and i + 1 < len(body):
            nxt = body[i + 1 : i + 2]
            if nxt in QUOTE_ESCAPES:
                out += QUOTE_ESCAPES[nxt]
            elif nxt == b"x" and i + 3 < len(body):
                out.append(int(body[i + 2 : i + 4], 16))
                i += 3
            elif nxt.isdigit() and i + 3 < len(body):
                out.append(int(body[i + 1 : i + 4], 8))
                i += 3
            else:
                out += nxt
            i += 1
        else:
            out += c
        i += 1
    return bytes(out)


def classify_path(path):
    """Return a lowercase canonical rule name if the path is forbidden, else None."""
    parts = list(PurePosixPath(path).parts)
    lows = [p.lower() for p in parts]
    normalized = "/".join(lows)
    if normalized in HISTORICAL_EXEMPT_PATHS:
        return None
    for forbidden in FORBIDDEN_PATHS:
        if normalized == forbidden or normalized.startswith(forbidden + "/"):
            return "path:" + forbidden
    for low in lows:
        if low in FORBIDDEN_SEGMENTS:
            return "segment:" + low
    if lows and lows[0] == "validation":
        for low in lows[1:-1]:
            if low in VALIDATION_OUTPUT_SEGMENTS:
                return "validation-output:" + low
        if lows[-1].endswith(VALIDATION_OUTPUT_SUFFIXES):
            return "validation-output:*" + PurePosixPath(lows[-1]).suffix
    base = parts[-1]
    low = base.lower()
    if low in FORBIDDEN_CUBISM_JAR_BASENAMES:
        return "cubism-jar:" + low
    if low in FORBIDDEN_BASENAMES:
        return "basename:" + low
    if low == "copilot-instructions.md":
        return "basename:copilot-instructions.md"
    if low.startswith(".env.") and not (len(parts) == 1 and low in ALLOWED_ENV_TEMPLATES):
        return "basename:.env.*"
    if re.search(r"\.local\.", low):
        return "basename:*.local.*"
    if base.startswith(".#"):  # emacs lock names are case-sensitive literals
        return "basename:emacs-lock"
    if low.endswith("~") and low != "~":
        return "basename:editor-backup"
    if low.endswith(SWAP_SUFFIXES):
        return "basename:editor-swap"
    if low.startswith(".aider"):
        return "basename:.aider*"
    if low.endswith(PROMPT_SUFFIX):
        return "suffix:*.prompt.md"
    if low == "spec.md" or (low.startswith("spec-") and low.endswith(".md")):
        return "basename:spec*.md"
    if low.endswith(KEY_MATERIAL_SUFFIXES):
        return "suffix:*" + PurePosixPath(low).suffix
    for suffix in FORBIDDEN_ASSET_SUFFIXES:
        if low.endswith(suffix):
            return "suffix:*" + suffix
    return None


def _split_commit_msg_scissors(message):
    """Split a commit message into (effective_message, scissors_tail)."""
    lines = message.splitlines(keepends=True)
    for idx, line in enumerate(lines):
        if line.rstrip("\r\n") == GIT_SCISSORS_LINE:
            return "".join(lines[:idx]), "".join(lines[idx:])
    return message, ""


def _strip_ident_timestamp(ident):
    """Drop trailing '<unix-ts> <tz>' from a Git ident line, keeping 'Name <email>'."""
    text = ident.strip()
    if ">" in text:
        return text[: text.rfind(">") + 1].strip()
    return text


def _is_assistant_identity(identity_value):
    """Return True if an identity value ('Name <email>' or Git ident) names a disallowed AI."""
    value = _strip_ident_timestamp(identity_value)
    if not value:
        return False
    name = value.split("<", 1)[0].strip().strip('"').strip().lower()
    if name in ACCEPTED_COAUTHOR_BOTS:
        return False
    return bool(
        ASSISTANT_COAUTHOR_IDENTITY_PATTERN.search(value)
        or ASSISTANT_COAUTHOR_DOMAIN_PATTERN.search(value)
    )


def _is_assistant_coauthor_line(line):
    """Return True if one commit-message line is a forbidden assistant Co-authored-by trailer."""
    match = COAUTHOR_TRAILER_LINE.match(line)
    if not match:
        return False
    return _is_assistant_identity(match.group(1))


def scan_commit_headers(header_text):
    """Rule names for disallowed AI identities in commit author/committer headers."""
    rules = []
    for line in header_text.splitlines():
        if line.startswith("author "):
            if ASSISTANT_AUTHOR_RULE not in rules and _is_assistant_identity(
                line[len("author ") :]
            ):
                rules.append(ASSISTANT_AUTHOR_RULE)
        elif line.startswith("committer "):
            if ASSISTANT_COMMITTER_RULE not in rules and _is_assistant_identity(
                line[len("committer ") :]
            ):
                rules.append(ASSISTANT_COMMITTER_RULE)
    return rules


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


def scan_commit_message(message):
    """Rule names for assistant attribution inside one commit message body."""
    effective, _ = _split_commit_msg_scissors(message)
    for line in effective.splitlines():
        if _is_assistant_coauthor_line(line):
            return [ASSISTANT_COAUTHOR_RULE]
    return []


def strip_assistant_coauthor_trailers(message):
    """Remove assistant Co-authored-by trailer lines from a commit message.

    Preserves human Co-authored-by trailers, accepted workspace bot trailers,
    comments, and any git commit -v scissors tail. Collapses excess blank lines
    left immediately before EOF or a trailing comment block.
    Returns (cleaned_message, removed_count).
    """
    effective, tail = _split_commit_msg_scissors(message)
    lines = effective.splitlines(keepends=True)
    kept = []
    removed = 0
    for line in lines:
        if _is_assistant_coauthor_line(line.rstrip("\r\n")):
            removed += 1
            continue
        kept.append(line)
    if removed == 0:
        return message, 0

    # Separate any trailing git comment block so blank lines left behind
    # directly above comments or EOF can be tidied without disturbing body text.
    trailing_comments = []
    while kept and kept[-1].lstrip().startswith("#"):
        trailing_comments.append(kept.pop())
    trailing_comments.reverse()

    while kept and kept[-1].strip() == "":
        kept.pop()

    if trailing_comments:
        if kept and not kept[-1].endswith(("\n", "\r")):
            kept[-1] = kept[-1] + "\n"
        if kept:
            kept.append("\n")
        cleaned_effective = "".join(kept) + "".join(trailing_comments)
    else:
        cleaned_effective = "".join(kept)
        if cleaned_effective and not cleaned_effective.endswith(("\n", "\r")):
            cleaned_effective += "\n"

    return cleaned_effective + tail, removed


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


def scan_content(data):
    """Secret-value signature rules over blob text; binaries are skipped."""
    text, had_bom = _decode_text(data)
    if not had_bom and b"\x00" in data[:8192]:
        return []
    return [name for rx, name in SECRET_RULES if rx.search(text)]


def scan_repository_content(path, data):
    """Repository-only local-machine identifiers beyond general secret shapes.

    Synthetic private paths remain useful in redaction tests. Real developer
    usernames and repository worktree paths are rejected from every tracked
    text file so local validation evidence cannot silently return.
    """
    rules = scan_content(data)
    text, had_bom = _decode_text(data)
    if not had_bom and b"\x00" in data[:8192]:
        return rules
    # The developer's account spellings, longest-first so the wider handle wins
    # over its prefix. Bare handles legitimately appear in history (About and
    # sponsor links), so only local-machine path/host shapes are gated.
    personal_users = "(?:raintrap341|raintrap|" + "r" + "ain" + ")"
    if re.search(r"/home/" + personal_users + r"(?!\w)", text):
        rules.append("local-machine-home")
    # The \Users\ spelling of the developer home is absent from reachable
    # history, so it can be rejected outright. \home\rain and the
    # Java-escaped \\Users\\rain already exist in history and --all has
    # no baseline, so gating those spellings needs a history rewrite.
    if re.search(r"[\\/]Users[\\/]" + personal_users + r"(?:[\\/]|$)", text):
        rules.append("local-machine-home")
    if re.search(r"/workspace/projects/" + "turboism" + r"(?:/|$)", text):
        rules.append("local-machine-workspace")
    if re.search(personal_users + r"@172\.17\.0\.1", text):
        rules.append("local-machine-ssh-host")
    if "id_ed25519_" + "turboism_arch_rebuild" in text:
        rules.append("local-machine-ssh-key-name")
    return rules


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


def scan_commits(repo, shas):
    """Scan commits."""
    violations = []
    reader = BlobReader(repo)
    try:
        for sha in shas:
            objtype, data = reader.read_object(sha)
            if objtype == b"commit":
                header_bytes, _sep, message_bytes = data.partition(b"\n\n")
                header_text = header_bytes.decode("utf-8", errors="replace")
                message = message_bytes.decode("utf-8", errors="replace")
                for rule in scan_commit_headers(header_text):
                    violations.append((sha, rule))
                for rule in scan_commit_message(message):
                    violations.append((sha, rule))
            for p in changed_paths(repo, sha):
                rule = classify_path(p)
                if rule:
                    violations.append((p, rule))
            for p, rule in changed_blobs(repo, sha, reader.read):
                violations.append((p, rule))
    finally:
        reader.close()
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
    """SHA-256 hex digest of this checker script and the forbidden Cubism JAR list.

    The deny list is part of the rule set, so editing it invalidates cached
    boundary files exactly like editing this script.
    """
    digest = hashlib.sha256()
    script_path = os.path.realpath(__file__)
    with open(script_path, "rb") as fh:
        digest.update(fh.read())
    with open(FORBIDDEN_CUBISM_JAR_LIST, "rb") as fh:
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
exec python3 "$repo/scripts/check_remote_hygiene.py" --outgoing-stdin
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
            for _local_ref, local_sha, _remote_ref, remote_sha in entries:
                base = resolve_push_base(args.repo, local_sha, remote_sha)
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
