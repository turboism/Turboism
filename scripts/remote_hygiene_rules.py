"""Path, content, and commit-message policy rules for remote hygiene checks."""

from __future__ import annotations

import re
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


def _repo_root(anchor: Path | str = __file__) -> Path:
    """Resolve the Turboism repository root by searching upward from ``anchor``."""
    path = Path(anchor).resolve()
    root = next(
        (
            p
            for p in (path, *path.parents)
            if (p / "gradle/common-java.gradle.kts").is_file()
            or ((p / "settings.gradle.kts").is_file() and (p / "scripts").is_dir())
        ),
        None,
    )
    if root is None:
        raise ValueError(f"no Turboism repository root above {path}")
    return root


FORBIDDEN_CUBISM_JAR_LIST = _repo_root() / "packaging" / "forbidden-cubism-jars.txt"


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


BINARY_PROBE_BYTES = 8192
_PERSONAL_USERS = "(?:raintrap341|raintrap|" + "r" + "ain" + ")"
_LOCAL_SSH_KEY_NAME = "id_ed25519_" + "turboism_arch_rebuild"
_SECRET_RULE_ANCHORS = (
    ("PRIVATE KEY-----",),
    ("ghp_", "gho_", "ghu_", "ghs_", "ghr_"),
    ("github_pat_",),
    ("AKIA",),
    ("xox",),
    ("sk-",),
    ("AIza",),
)
_SECRET_RULE_GATES = tuple(
    (anchors, rx, name)
    for anchors, (rx, name) in zip(_SECRET_RULE_ANCHORS, SECRET_RULES, strict=True)
)
_LOCAL_MACHINE_RULE_GATES = (
    (("/home/",), re.compile(r"/home/" + _PERSONAL_USERS + r"(?!\w)"), "local-machine-home"),
    (
        ("Users/", "Users\\"),
        re.compile(r"[\\/]Users[\\/]" + _PERSONAL_USERS + r"(?:[\\/]|$)"),
        "local-machine-home",
    ),
    (
        ("/workspace/projects/" + "turboism",),
        re.compile(r"/workspace/projects/" + "turboism" + r"(?:/|$)"),
        "local-machine-workspace",
    ),
    (
        ("@172.17.0.1",),
        re.compile(_PERSONAL_USERS + r"@172\.17\.0\.1"),
        "local-machine-ssh-host",
    ),
)


def _decode_scannable_text(data):
    """Return decoded text for non-binary blobs, or None when binary bytes appear without a BOM."""
    for bom, encoding in _BOM_ENCODINGS:
        if data.startswith(bom):
            return data.decode(encoding, errors="replace")
    if b"\x00" in data[:BINARY_PROBE_BYTES]:
        return None
    return data.decode("utf-8", errors="replace")


def _match_gated_rules(text, gates):
    """Run each compiled regex only when one of its required literal anchors appears in text."""
    return [
        name
        for anchors, rx, name in gates
        if any(anchor in text for anchor in anchors) and rx.search(text)
    ]


def scan_content(data):
    """Secret-value signature rules over blob text; binaries are skipped."""
    text = _decode_scannable_text(data)
    if text is None:
        return []
    return _match_gated_rules(text, _SECRET_RULE_GATES)


def scan_repository_content(path, data):
    """Repository-only local-machine identifiers beyond general secret shapes.

    Synthetic private paths remain useful in redaction tests. Real developer
    usernames and repository worktree paths are rejected from every tracked
    text file so local validation evidence cannot silently return.
    """
    text = _decode_scannable_text(data)
    if text is None:
        return []
    rules = _match_gated_rules(text, _SECRET_RULE_GATES)
    rules.extend(_match_gated_rules(text, _LOCAL_MACHINE_RULE_GATES))
    if _LOCAL_SSH_KEY_NAME in text:
        rules.append("local-machine-ssh-key-name")
    return rules
