"""Static source-quality rules: naming, assets, EDT, startup dialogs, timers, shared utils, docstrings, validation catalog."""

from __future__ import annotations

import ast
import json
import os
import re
import sys
from pathlib import Path

_SCRIPTS_DIR = str(Path(__file__).resolve().parents[2])
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)
_SDK_API_DIR = str(Path(__file__).resolve().parents[2] / "sdk-api")
if _SDK_API_DIR not in sys.path:
    sys.path.insert(0, _SDK_API_DIR)

from sdk_api_compat_bridge import (
    resolve_python_plugin_cli_files,
    resolve_python_runtime_files,
)
from turboism_dev.java_source import (
    strip_java_comments as _strip_java_comments,
)
from turboism_dev.java_source import (
    strip_java_comments_and_strings as _strip_java_comments_and_strings,
)
from turboism_dev.plugin_sources import iter_plugin_main_java_files

from code_quality.common import (
    ASSET_ROOT,
    CUBISM_VERSION_TOKEN,
    EDT_DISPATCH_EXEMPT,
    EDT_DISPATCH_SCAN_ROOT,
    EDT_DISPATCH_TOKEN,
    JAVA_TYPE_DECLARATION,
    PLUGIN_ROOT,
    PRODUCTION_ROOTS,
    RETIRED_ASSET_TOKENS,
    SOURCE_SCAN_ROOTS,
    VALIDATION_GUARDRAIL_ALLOWLIST_PATH,
    VALIDATION_ROOT,
    QualityToolError,
    java_sources,
    load_validation_guardrail_allowlist,
)

PYTHON_RUNTIME_PATH = "scripts/python_sdk_template/_runtime.py"
PYTHON_PLUGIN_CLI_PATH = "scripts/python_sdk_template/plugin_cli.py"
PYTHON_SDK_GENERATOR_PATH = "scripts/generate_python_sdk.py"
PYTHON_SDK_GENERATOR_PKG_DIR = "scripts/python_sdk_gen"
TURBOISM_DEV_PKG_DIR = "scripts/turboism_dev"
SDK_API_DIR = "scripts/sdk-api"


TIMER_GUARDRAIL_ALLOWLIST_PATH = "scripts/test/timer-guardrail-allowlist.json"
SHARED_UTILS_GUARDRAIL_ALLOWLIST_PATH = "scripts/test/shared-utils-guardrail-allowlist.json"
FORBIDDEN_ATOMIC_MOVE_PATTERN = re.compile(r"\bStandardCopyOption\.ATOMIC_MOVE\b")
FORBIDDEN_DELETE_RECURSIVELY_DECL_PATTERN = re.compile(
    r"\b(?:void|boolean)\s+(deleteRecursively[A-Za-z0-9_]*)\s*\([^)]*\)[^{;]*\{"
)
DELEGATING_RECURSIVE_DELETE_PATTERN = re.compile(
    r"\b(?:RecursiveDeletes\.(?:delete|deleteQuietly)|ProtectedExportStaging\.deleteRecursively)\s*\("
)
FORBIDDEN_SHA256_PATTERN = re.compile(r"\bMessageDigest\.getInstance\s*\(")
FORBIDDEN_JSON_PARSER_TYPE_PATTERN = re.compile(
    r"\b(?:class|record)\s+(?:Json(?:Parser|Reader|Lexer|Scanner|Tokenizer))\b"
)
FORBIDDEN_JSON_PARSER_METHOD_PATTERNS = (
    re.compile(r"\b(?:parseObject|readObject)\s*\("),
    re.compile(r"\b(?:parseArray|readArray)\s*\("),
    re.compile(r"\b(?:parseValue|readValue)\s*\("),
    re.compile(r"\b(?:parseString|readString)\s*\("),
)
FORBIDDEN_TIMER_PATTERN = re.compile(
    r"\bjavax\.swing\.Timer\b"
    r"|\bjava\.util\.Timer\b"
    r"|\bnew\s+(?:javax\.swing\.|java\.util\.)?Timer\s*\("
    r"|\.scheduleAtFixedRate\s*\("
    r"|\.scheduleWithFixedDelay\s*\("
    r"|\.schedule\s*\((?=\s*[^)\s])"
    r"|\bRuntimeThreads\.serialTimer\s*\("
    r"|\bThread\.sleep\s*\("
    r"|\bTimeUnit\.[A-Z_]+\.sleep\s*\("
    r"|\bCompletableFuture\.delayedExecutor\s*\("
    r"|\bExecutors\.newSingleThreadScheduledExecutor\s*\("
    r"|\bExecutors\.newScheduledThreadPool\s*\("
    r"|\bScheduledThreadPoolExecutor\b"
    r"|\bLockSupport\.parkNanos\s*\("
    r"|\.wait\s*\((?=\s*[^)\s])"
    r"|\.tryAcquire\s*\((?=[^;()]*(?:\([^;()]*\)[^;()]*)*,)"
)
PYTHON_TIMER_RUNTIME_ROOT = "scripts/python_sdk_template"
PYTHON_TIMER_EXCLUDED_PLUGIN_DIRS = frozenset(
    {
        "build",
        ".gradle",
        ".git",
        "__pycache__",
        "node_modules",
        "prototypes",
        "fixtures",
        "selfcheck",
        "regression-src",
        "isolationFixtures",
        "artwork",
        "tests",
        "test",
        "scripts",
    }
)
PYTHON_FORBIDDEN_TIMER_ATTRS: dict[str, frozenset[str]] = {
    "time": frozenset({"sleep"}),
    "asyncio": frozenset({"sleep"}),
    "threading": frozenset({"Timer"}),
    "sched": frozenset({"scheduler"}),
}

# License/startup/version-warning answering has exactly one audited implementation,
# dev.turboism.validation.NativeFreeStartup. A file is suspect only when it both names an
# audited prompt and carries a UI actuation primitive: holding prompt fixture text (self
# checks, triage fixtures) or clicking unrelated dialogs stays legal. The signature phrases
# are taken from the observed native prompts; the actuation set covers every way a responder
# could press or dismiss a control (button click, option-pane value, synthetic keys, Robot,
# event dispatch, window dispose).
STARTUP_DIALOG_SCAN_ROOTS = (
    "validation",
    "testing",
    PLUGIN_ROOT,
    "runtime/src",
    "sdk/src",
    "bootstrap/src",
    "buildSrc",
)
STARTUP_DIALOG_SIGNATURE = re.compile(
    r"Start as FREE version|Start PRO Version|newer version|"
    r"new version has been released|News and Release Notes|"
    r"limited period of 42 days|Trial license will expire|"
    r"Parameters allowed per object|meeting the restrictions|"
    r"AnnouncementDialog|appCtrlImpl\.ui\.dialog\.a"
)
STARTUP_DIALOG_ACTUATION = re.compile(
    r"\bdoClick\b|\.setValue\(|keyPress|keyRelease|VK_ENTER|VK_ESCAPE|"
    r"\bRobot\b|dispatchEvent|\.dispose\(\)|setVisible\(false\)"
)
STARTUP_DIALOG_EXEMPT = (
    # The single audited responder itself.
    "validation/shared/src/dev/turboism/validation/NativeFreeStartup.java",
    # Close-path discard responder: the news markers only identify the Home window it must
    # ignore while closing the host; its clicks answer task-owned save prompts at close.
    "testing/integration-tests/src/test/java/dev/turboism/tests/plugin/WindowsHistoryNativeUiHostClose.java",
)

# Tab, LF and CR are the only control bytes legitimate in text sources; the rest must be
# written as escape sequences so they stay visible in review.
CONTROL_CHAR_PATTERN = re.compile(rb"[\x00-\x08\x0b\x0c\x0e-\x1f]")
CONTROL_CHAR_JAVA_ROOTS = SOURCE_SCAN_ROOTS + ("buildSrc/src/main/java",)


def check_naming(root: Path) -> list[str]:
    failures = []
    for relative in PRODUCTION_ROOTS + (PLUGIN_ROOT,):
        for source in java_sources(root, relative):
            display = source.relative_to(root).as_posix()
            if CUBISM_VERSION_TOKEN.search(source.stem):
                failures.append(f"production type name encodes a Cubism version: {display}")
                continue
            stripped = _strip_java_comments_and_strings(source.read_text(encoding="utf-8"))
            if any(
                CUBISM_VERSION_TOKEN.search(name)
                for name in JAVA_TYPE_DECLARATION.findall(stripped)
            ):
                failures.append(f"production type name encodes a Cubism version: {display}")
    return failures


def check_assets(root: Path) -> list[str]:
    base = root / ASSET_ROOT
    if not base.exists():
        return []
    failures = []
    for asset in sorted(base.rglob("*.json")):
        relative = asset.relative_to(root).as_posix()
        parts = asset.stem.lower().split("-")
        if any(token in part for part in parts for token in RETIRED_ASSET_TOKENS):
            failures.append(f"retired governance token in asset name: {relative}")
    return failures


def check_edt_dispatch(root: Path) -> list[str]:
    failures = []
    sources = sorted(
        {
            *java_sources(root, EDT_DISPATCH_SCAN_ROOT),
            *iter_plugin_main_java_files(root),
        },
        key=lambda path: path.relative_to(root).as_posix(),
    )
    for source in sources:
        relative = source.relative_to(root).as_posix()
        if relative == EDT_DISPATCH_EXEMPT:
            continue
        stripped = _strip_java_comments_and_strings(source.read_text(encoding="utf-8"))
        for lineno, line in enumerate(stripped.splitlines(), 1):
            if EDT_DISPATCH_TOKEN.search(line):
                failures.append(
                    "direct invokeAndWait dispatch is forbidden; route through EdtDispatch "
                    f"(or UiScheduler for plugins): {relative}:{lineno}"
                )
    return failures


def check_startup_dialogs(root: Path) -> list[str]:
    failures = []
    for relative in STARTUP_DIALOG_SCAN_ROOTS:
        for source in java_sources(root, relative):
            relative_path = source.relative_to(root).as_posix()
            if relative_path in STARTUP_DIALOG_EXEMPT:
                continue
            text = source.read_text(encoding="utf-8")
            signature = STARTUP_DIALOG_SIGNATURE.search(text)
            if not signature:
                continue
            actuation = STARTUP_DIALOG_ACTUATION.search(text)
            if actuation:
                failures.append(
                    "startup/warning prompt handled outside NativeFreeStartup "
                    f"(signature={signature.group()!r}, actuation={actuation.group()!r}): "
                    f"{relative_path}"
                )
    return failures


def check_controlchars(root: Path) -> list[str]:
    candidates = [
        source for relative in CONTROL_CHAR_JAVA_ROOTS for source in java_sources(root, relative)
    ]
    scripts = root / "scripts"
    if scripts.exists():
        candidates.extend(sorted(scripts.rglob("*.py")))
    candidates.extend(sorted(root.glob("*.gradle.kts")))
    for scope in (root / "gradle", root / "buildSrc"):
        if scope.exists():
            candidates.extend(sorted(scope.rglob("*.kts")))
    failures = []
    for source in candidates:
        data = source.read_bytes()
        match = CONTROL_CHAR_PATTERN.search(data)
        if match:
            line = data.count(b"\n", 0, match.start()) + 1
            failures.append(
                f"literal control character 0x{match.group()[0]:02x} in source: "
                f"{source.relative_to(root).as_posix()}:{line}"
            )
    return failures


def _load_timer_allowlist(root: Path) -> dict[str, dict[str, object]]:
    allowlist_file = root / TIMER_GUARDRAIL_ALLOWLIST_PATH
    if not allowlist_file.exists():
        return {}
    try:
        payload = json.loads(allowlist_file.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        raise QualityToolError(
            f"failed to parse {TIMER_GUARDRAIL_ALLOWLIST_PATH}: {error}"
        ) from error
    if not isinstance(payload, dict) or not isinstance(payload.get("entries"), dict):
        raise QualityToolError(f"{TIMER_GUARDRAIL_ALLOWLIST_PATH} must contain an 'entries' object")
    entries: dict[str, dict[str, object]] = {}
    for rel_path, meta in payload["entries"].items():
        max_matches = meta.get("max_matches") if isinstance(meta, dict) else None
        if (
            not isinstance(rel_path, str)
            or not rel_path
            or not isinstance(meta, dict)
            or not isinstance(meta.get("category"), str)
            or not meta["category"].strip()
            or not isinstance(meta.get("rationale"), str)
            or not meta["rationale"].strip()
            or isinstance(max_matches, bool)
            or not isinstance(max_matches, int)
            or max_matches < 1
        ):
            raise QualityToolError(
                f"invalid allowlist entry in {TIMER_GUARDRAIL_ALLOWLIST_PATH}: {rel_path!r}"
            )
        entries[rel_path] = meta
    return entries


def python_runtime_and_plugin_sources(root: Path) -> list[Path]:
    """Return sorted Python runtime and production plugin source files under ``root``."""
    candidates: list[Path] = []
    runtime_template_dir = root / PYTHON_TIMER_RUNTIME_ROOT
    if runtime_template_dir.is_dir():
        candidates.extend(sorted(runtime_template_dir.rglob("*.py")))
    runtime_resources_dir = root / "runtime/src/main/resources"
    if runtime_resources_dir.is_dir():
        candidates.extend(sorted(runtime_resources_dir.rglob("*.py")))
    plugins_dir = root / PLUGIN_ROOT
    if plugins_dir.is_dir():
        for current, dirnames, filenames in os.walk(plugins_dir):
            current_path = Path(current)
            if current_path.name == "src":
                dirnames[:] = [name for name in sorted(dirnames) if name == "main"]
            else:
                dirnames[:] = sorted(
                    name
                    for name in dirnames
                    if not name.startswith(".") and name not in PYTHON_TIMER_EXCLUDED_PLUGIN_DIRS
                )
            for filename in sorted(filenames):
                if filename.endswith(".py"):
                    candidates.append(current_path / filename)
    return sorted(set(candidates))


def _is_none_literal(node: ast.expr) -> bool:
    return isinstance(node, ast.Constant) and node.value is None


def _has_wait_timeout_argument(call: ast.Call) -> bool:
    if call.args and not _is_none_literal(call.args[0]):
        return True
    for keyword in call.keywords:
        if keyword.arg == "timeout" and not _is_none_literal(keyword.value):
            return True
    return False


def _find_python_timer_violations(source_text: str, relative_path: str) -> list[tuple[int, str]]:
    """Parse a Python source file and return ``(lineno, token)`` timer/polling violations."""
    try:
        tree = ast.parse(source_text, filename=relative_path)
    except SyntaxError as error:
        raise QualityToolError(f"failed to parse Python source {relative_path}: {error}") from error

    module_aliases: dict[str, str] = {}
    symbol_aliases: dict[str, str] = {}
    violations: list[tuple[int, str]] = []

    class _Visitor(ast.NodeVisitor):
        def __init__(self) -> None:
            self.loop_depth = 0

        def visit_Import(self, node: ast.Import) -> None:
            for alias in node.names:
                if alias.name in PYTHON_FORBIDDEN_TIMER_ATTRS:
                    local_name = alias.asname or alias.name
                    module_aliases[local_name] = alias.name
            self.generic_visit(node)

        def visit_ImportFrom(self, node: ast.ImportFrom) -> None:
            if node.level == 0 and node.module in PYTHON_FORBIDDEN_TIMER_ATTRS:
                forbidden_attrs = PYTHON_FORBIDDEN_TIMER_ATTRS[node.module]
                for alias in node.names:
                    if alias.name in forbidden_attrs:
                        local_name = alias.asname or alias.name
                        symbol_aliases[local_name] = f"{node.module}.{alias.name}"
            self.generic_visit(node)

        def visit_While(self, node: ast.While) -> None:
            self.loop_depth += 1
            try:
                self.generic_visit(node)
            finally:
                self.loop_depth -= 1

        def visit_For(self, node: ast.For) -> None:
            self.loop_depth += 1
            try:
                self.generic_visit(node)
            finally:
                self.loop_depth -= 1

        def visit_AsyncFor(self, node: ast.AsyncFor) -> None:
            self.loop_depth += 1
            try:
                self.generic_visit(node)
            finally:
                self.loop_depth -= 1

        def visit_Call(self, node: ast.Call) -> None:
            func = node.func
            if isinstance(func, ast.Attribute) and isinstance(func.value, ast.Name):
                canonical_module = module_aliases.get(func.value.id)
                if canonical_module and func.attr in PYTHON_FORBIDDEN_TIMER_ATTRS[canonical_module]:
                    violations.append((node.lineno, f"{canonical_module}.{func.attr}()"))
                elif (
                    self.loop_depth > 0 and func.attr == "wait" and _has_wait_timeout_argument(node)
                ):
                    violations.append((node.lineno, "polling-loop .wait(timeout)"))
            elif isinstance(func, ast.Name) and func.id in symbol_aliases:
                violations.append((node.lineno, f"{symbol_aliases[func.id]}()"))
            elif (
                self.loop_depth > 0
                and isinstance(func, ast.Attribute)
                and func.attr == "wait"
                and _has_wait_timeout_argument(node)
            ):
                violations.append((node.lineno, "polling-loop .wait(timeout)"))
            self.generic_visit(node)

    _Visitor().visit(tree)
    return sorted(violations)


def _record_timer_findings(
    relative_path: str,
    findings: list[tuple[int, str]],
    allowlist: dict[str, dict[str, object]],
    matched_allowlisted: set[str],
    failures: list[str],
    *,
    guidance: str,
) -> None:
    if not findings:
        return
    if relative_path in allowlist:
        matched_allowlisted.add(relative_path)
        max_matches = int(allowlist[relative_path]["max_matches"])
        actual = len(findings)
        if actual > max_matches:
            details = ", ".join(f"L{line}:{token}" for line, token in findings)
            failures.append(
                f"timer-guardrail allowlist count exceeded for {relative_path}: "
                f"found {actual} forbidden token(s), max_matches={max_matches} ({details})"
            )
        elif actual < max_matches:
            failures.append(
                f"stale timer-guardrail allowlist max_matches for {relative_path}: "
                f"found {actual} forbidden token(s), lower max_matches from {max_matches} "
                f"to {actual} in {TIMER_GUARDRAIL_ALLOWLIST_PATH}"
            )
        return
    for line, token in findings:
        failures.append(
            f"timer or polling-loop primitive ({token}) in {guidance}: {relative_path}:{line}"
        )


def check_no_timers(root: Path) -> list[str]:
    allowlist = _load_timer_allowlist(root)
    candidates: list[Path] = []
    for relative in PRODUCTION_ROOTS:
        candidates.extend(java_sources(root, relative))
    candidates.extend(java_sources(root, PLUGIN_ROOT))

    matched_allowlisted: set[str] = set()
    failures: list[str] = []
    for source in sorted(set(candidates)):
        relative_path = source.relative_to(root).as_posix()
        stripped = _strip_java_comments_and_strings(source.read_text(encoding="utf-8"))
        matches = [
            (stripped.count("\n", 0, match.start()) + 1, match.group().strip())
            for match in FORBIDDEN_TIMER_PATTERN.finditer(stripped)
        ]
        _record_timer_findings(
            relative_path,
            matches,
            allowlist,
            matched_allowlisted,
            failures,
            guidance="production source (use event-driven hooks/listeners instead)",
        )

    for source in python_runtime_and_plugin_sources(root):
        relative_path = source.relative_to(root).as_posix()
        violations = _find_python_timer_violations(
            source.read_text(encoding="utf-8"), relative_path
        )
        _record_timer_findings(
            relative_path,
            violations,
            allowlist,
            matched_allowlisted,
            failures,
            guidance="Python runtime/plugin source (use event callbacks or async completion signals instead)",
        )

    for rel_path in sorted(set(allowlist) - matched_allowlisted):
        failures.append(
            f"stale timer-guardrail allowlist entry (remove from "
            f"{TIMER_GUARDRAIL_ALLOWLIST_PATH}): {rel_path}"
        )

    validation_allowlist = load_validation_guardrail_allowlist(root, "timers")
    matched_validation: set[str] = set()
    for source in java_sources(root, VALIDATION_ROOT):
        relative_path = source.relative_to(root).as_posix()
        stripped = _strip_java_comments_and_strings(source.read_text(encoding="utf-8"))
        matches = [
            (stripped.count("\n", 0, match.start()) + 1, match.group().strip())
            for match in FORBIDDEN_TIMER_PATTERN.finditer(stripped)
        ]
        if not matches:
            continue
        if relative_path in validation_allowlist:
            matched_validation.add(relative_path)
            max_occurrences = validation_allowlist[relative_path]["maxOccurrences"]
            if isinstance(max_occurrences, int):
                if len(matches) > max_occurrences:
                    failures.append(
                        f"validation timer/sleep count ({len(matches)}) exceeds allowlisted "
                        f"maxOccurrences ({max_occurrences}) in {relative_path}; use event-driven "
                        "callbacks or CompletableFuture completion signals instead"
                    )
                elif len(matches) < max_occurrences:
                    failures.append(
                        f"stale validation-guardrail allowlist maxOccurrences (timers) in "
                        f"{VALIDATION_GUARDRAIL_ALLOWLIST_PATH}: {relative_path} has "
                        f"{len(matches)} occurrence(s), lower maxOccurrences from {max_occurrences}"
                    )
            continue
        line, token = matches[0]
        failures.append(
            f"timer or polling-loop primitive ({token}) in validation probe "
            f"(use event-driven callbacks or CompletableFuture signals instead): "
            f"{relative_path}:{line}"
        )
    for rel_path in sorted(set(validation_allowlist) - matched_validation):
        failures.append(
            f"stale validation-guardrail allowlist entry (timers; remove from "
            f"{VALIDATION_GUARDRAIL_ALLOWLIST_PATH}): {rel_path}"
        )
    return sorted(failures)


def _load_shared_utils_allowlist(root: Path) -> dict[str, dict[str, object]]:
    allowlist_file = root / SHARED_UTILS_GUARDRAIL_ALLOWLIST_PATH
    if not allowlist_file.exists():
        return {}
    try:
        payload = json.loads(allowlist_file.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        raise QualityToolError(
            f"failed to parse {SHARED_UTILS_GUARDRAIL_ALLOWLIST_PATH}: {error}"
        ) from error
    if not isinstance(payload, dict) or not isinstance(payload.get("entries"), dict):
        raise QualityToolError(
            f"{SHARED_UTILS_GUARDRAIL_ALLOWLIST_PATH} must contain an 'entries' object"
        )
    entries: dict[str, dict[str, object]] = {}
    for rel_path, meta in payload["entries"].items():
        max_matches = meta.get("max_matches") if isinstance(meta, dict) else None
        if (
            not isinstance(rel_path, str)
            or not rel_path
            or not isinstance(meta, dict)
            or not isinstance(meta.get("category"), str)
            or not meta["category"].strip()
            or not isinstance(meta.get("rationale"), str)
            or not meta["rationale"].strip()
            or isinstance(max_matches, bool)
            or not isinstance(max_matches, int)
            or max_matches < 1
        ):
            raise QualityToolError(
                f"invalid allowlist entry in {SHARED_UTILS_GUARDRAIL_ALLOWLIST_PATH}: {rel_path!r}"
            )
        entries[rel_path] = meta
    return entries


def _extract_java_brace_block(source: str, open_brace_index: int) -> str:
    """Extracts a balanced `{...}` block starting at `open_brace_index`."""
    depth = 0
    for idx in range(open_brace_index, len(source)):
        ch = source[idx]
        if ch == "{":
            depth += 1
        elif ch == "}":
            depth -= 1
            if depth == 0:
                return source[open_brace_index : idx + 1]
    return source[open_brace_index:]


def _shared_utils_findings_for_source(source: Path) -> list[tuple[int, str, str]]:
    """Returns (line, kind, detail) tuples for raw atomic-move, deleteRecursively, SHA-256, or JSON parser code."""
    text = source.read_text(encoding="utf-8")
    stripped = _strip_java_comments_and_strings(text)
    code_only = _strip_java_comments(text)
    findings: list[tuple[int, str, str]] = []

    for match in FORBIDDEN_ATOMIC_MOVE_PATTERN.finditer(stripped):
        line = stripped.count("\n", 0, match.start()) + 1
        findings.append(
            (
                line,
                "atomic-move",
                "raw StandardCopyOption.ATOMIC_MOVE (use DurableFile or AtomicMoves in :runtime or "
                "PluginAtomicFiles in plugins)",
            )
        )

    for match in FORBIDDEN_DELETE_RECURSIVELY_DECL_PATTERN.finditer(stripped):
        body = _extract_java_brace_block(stripped, match.end() - 1)
        if DELEGATING_RECURSIVE_DELETE_PATTERN.search(body):
            continue
        line = stripped.count("\n", 0, match.start()) + 1
        findings.append(
            (
                line,
                "delete-recursively",
                f"handwritten {match.group(1)}(...) implementation "
                "(use dev.turboism.core.io.RecursiveDeletes)",
            )
        )

    for match in FORBIDDEN_SHA256_PATTERN.finditer(code_only):
        line = code_only.count("\n", 0, match.start()) + 1
        findings.append(
            (
                line,
                "sha256",
                "raw MessageDigest.getInstance (use dev.turboism.core.io.Sha256 in :runtime "
                "or PluginSha256 in plugins)",
            )
        )

    type_matches = list(FORBIDDEN_JSON_PARSER_TYPE_PATTERN.finditer(stripped))
    if type_matches:
        for match in type_matches:
            line = stripped.count("\n", 0, match.start()) + 1
            findings.append(
                (
                    line,
                    "json-parser",
                    f"handwritten JSON parser type ({match.group().strip()}); "
                    "use dev.turboism.sdk.json.Json or RuntimeJson.strict()",
                )
            )
    else:
        cluster_hits = [
            match
            for pattern in FORBIDDEN_JSON_PARSER_METHOD_PATTERNS
            if (match := pattern.search(stripped)) is not None
        ]
        if len(cluster_hits) >= 3:
            first = min(cluster_hits, key=lambda m: m.start())
            line = stripped.count("\n", 0, first.start()) + 1
            findings.append(
                (
                    line,
                    "json-parser",
                    "handwritten recursive-descent JSON parser; "
                    "use dev.turboism.sdk.json.Json or RuntimeJson.strict()",
                )
            )

    return findings


_PYTHON_SHARED_SHA256_NAMES = frozenset(
    {
        "sha256",
        "sha256_bytes",
        "sha256_file",
        "sha256_text",
        "sha256_json",
        "_sha256_json",
        "sha256_file_and_size",
        "file_digest",
    }
)
_PYTHON_SHARED_STRIP_NAMES = frozenset(
    {
        "mask_java_source",
        "_mask_java_source",
        "strip_java_noise",
        "strip_java",
        "_strip_java",
        "strip_java_comments",
        "_strip_java_comments",
        "strip_java_comments_and_strings",
        "_strip_java_comments_and_strings",
        "_strip_java_comments_and_literals",
        "strip_comments",
        "strip_comments_and_strings",
        "strip_kotlin_comments",
        "_strip_kotlin_comments",
        "strip_inline_comment",
    }
)
_PYTHON_SHARED_JSON_NAMES = frozenset(
    {
        "read_json",
        "write_json",
        "dump_json",
        "atomic_write_json",
        "_atomic_write_json",
        "load_json",
    }
)


def _ast_calls_attr(node: ast.AST, module_name: str, attr_names: frozenset[str]) -> bool:
    for child in ast.walk(node):
        if (
            isinstance(child, ast.Call)
            and isinstance(child.func, ast.Attribute)
            and isinstance(child.func.value, ast.Name)
            and child.func.value.id == module_name
            and child.func.attr in attr_names
        ):
            return True
    return False


def _check_python_shared_utils(root: Path) -> list[str]:
    scripts_dir = root / "scripts"
    if not scripts_dir.is_dir():
        return []
    failures: list[str] = []
    for path in sorted(scripts_dir.rglob("*.py")):
        rel_path = path.relative_to(root).as_posix()
        if (
            rel_path.startswith("scripts/turboism_dev/")
            or rel_path.startswith("scripts/python_sdk_template/")
            or path.name.startswith("test_")
            or "selftest" in path.name
            or "fixture" in path.name
        ):
            continue
        try:
            tree = ast.parse(path.read_text(encoding="utf-8"), filename=str(path))
        except (OSError, SyntaxError) as error:
            raise QualityToolError(f"failed to parse {rel_path}: {error}") from error

        for node in ast.walk(tree):
            if not isinstance(node, ast.FunctionDef):
                continue
            if node.name in _PYTHON_SHARED_SHA256_NAMES and _ast_calls_attr(
                node, "hashlib", frozenset({"sha256"})
            ):
                failures.append(
                    f"duplicate Python SHA-256 helper {node.name} "
                    f"(import from turboism_dev.hashing): {rel_path}:{node.lineno}"
                )
            elif node.name in _PYTHON_SHARED_STRIP_NAMES:
                failures.append(
                    f"duplicate Python comment/literal stripper {node.name} "
                    f"(import from turboism_dev.java_source): {rel_path}:{node.lineno}"
                )
            elif node.name in _PYTHON_SHARED_JSON_NAMES and (
                _ast_calls_attr(node, "json", frozenset({"load", "loads", "dump", "dumps"}))
                or _ast_calls_attr(node, "os", frozenset({"replace"}))
            ):
                failures.append(
                    f"duplicate Python JSON I/O helper {node.name} "
                    f"(import from turboism_dev.json_io): {rel_path}:{node.lineno}"
                )
    return failures


def check_shared_utils(root: Path) -> list[str]:
    allowlist = _load_shared_utils_allowlist(root)
    candidates: list[Path] = []
    for relative in PRODUCTION_ROOTS:
        candidates.extend(java_sources(root, relative))
    candidates.extend(java_sources(root, PLUGIN_ROOT))

    matched_allowlisted: set[str] = set()
    failures: list[str] = []
    for source in sorted(set(candidates)):
        relative_path = source.relative_to(root).as_posix()
        findings = _shared_utils_findings_for_source(source)
        if not findings:
            continue
        if relative_path in allowlist:
            matched_allowlisted.add(relative_path)
            max_matches = int(allowlist[relative_path]["max_matches"])
            actual = len(findings)
            if actual > max_matches:
                details = ", ".join(f"L{line}:{kind}" for line, kind, _ in findings)
                failures.append(
                    f"shared-utils allowlist count exceeded for {relative_path}: "
                    f"found {actual} match(es), max_matches={max_matches} ({details})"
                )
            elif actual < max_matches:
                failures.append(
                    f"stale shared-utils allowlist max_matches for {relative_path}: "
                    f"found {actual} match(es), lower max_matches from {max_matches} "
                    f"to {actual} in {SHARED_UTILS_GUARDRAIL_ALLOWLIST_PATH}"
                )
            continue
        for line, _kind, message in findings:
            failures.append(f"{message}: {relative_path}:{line}")

    for rel_path in sorted(set(allowlist) - matched_allowlisted):
        failures.append(
            f"stale shared-utils allowlist entry (remove from "
            f"{SHARED_UTILS_GUARDRAIL_ALLOWLIST_PATH}): {rel_path}"
        )
    failures.extend(_check_python_shared_utils(root))
    return sorted(failures)


def _is_split_submodule_facade(entry_file: Path, rel_label: str) -> bool:
    try:
        entry_source = entry_file.read_text(encoding="utf-8")
        entry_tree = ast.parse(entry_source, filename=str(entry_file))
    except (OSError, SyntaxError) as error:
        raise QualityToolError(f"failed to parse {rel_label}: {error}") from error
    return any(
        (
            isinstance(node, ast.Assign)
            and any(isinstance(t, ast.Name) and t.id == "_SUBMODULES" for t in node.targets)
        )
        or (
            isinstance(node, ast.AnnAssign)
            and isinstance(node.target, ast.Name)
            and node.target.id == "_SUBMODULES"
        )
        for node in entry_tree.body
    )


def check_python_runtime_docstrings(root: Path) -> list[str]:
    """Require non-empty module docstrings and public class/callable docstrings across active Python directories."""
    candidate_files: list[Path] = []
    seen_candidates: set[Path] = set()

    def _add_candidate(path: Path) -> None:
        resolved = path.resolve()
        if resolved not in seen_candidates:
            seen_candidates.add(resolved)
            candidate_files.append(path)

    runtime_file = root / PYTHON_RUNTIME_PATH
    if runtime_file.is_file():
        is_split_facade = _is_split_submodule_facade(runtime_file, PYTHON_RUNTIME_PATH)
        has_siblings = any(p.is_file() for p in runtime_file.parent.glob("_runtime_*.py"))
        try:
            for p in resolve_python_runtime_files(
                runtime_file, require_submodules=(is_split_facade or has_siblings)
            ):
                _add_candidate(p)
        except (FileNotFoundError, ValueError) as error:
            raise QualityToolError(str(error)) from error

    plugin_cli_file = root / PYTHON_PLUGIN_CLI_PATH
    if plugin_cli_file.is_file():
        is_split_cli_facade = _is_split_submodule_facade(plugin_cli_file, PYTHON_PLUGIN_CLI_PATH)
        has_cli_siblings = any(
            p.is_file() and p.name != "_plugin_cli_data.py"
            for p in plugin_cli_file.parent.glob("_plugin_cli_*.py")
        )
        try:
            for p in resolve_python_plugin_cli_files(
                plugin_cli_file, require_submodules=(is_split_cli_facade or has_cli_siblings)
            ):
                _add_candidate(p)
        except (FileNotFoundError, ValueError) as error:
            raise QualityToolError(str(error)) from error

    for dir_name in ("scripts", "packaging", "plugins", "testing"):
        base_dir = root / dir_name
        if not base_dir.is_dir():
            continue
        for path in sorted(base_dir.rglob("*.py")):
            if not path.is_file() or "__pycache__" in path.parts:
                continue
            if dir_name == "scripts":
                rel_scripts = path.relative_to(base_dir)
                if rel_scripts.parts[0] == "test" or path.name.startswith("test_"):
                    continue
            _add_candidate(path)

    candidate_files.sort(key=lambda p: p.relative_to(root).as_posix())

    failures: list[str] = []
    for candidate in candidate_files:
        rel_path = candidate.relative_to(root).as_posix()
        try:
            source = candidate.read_text(encoding="utf-8")
            tree = ast.parse(source, filename=str(candidate))
        except (OSError, SyntaxError) as error:
            raise QualityToolError(f"failed to parse {rel_path}: {error}") from error

        mod_doc = ast.get_docstring(tree)
        if not mod_doc or not mod_doc.strip():
            failures.append(f"missing Python module docstring: {rel_path}:1")

        for node in sorted(ast.walk(tree), key=lambda item: getattr(item, "lineno", 0)):
            if isinstance(node, ast.ClassDef) and not node.name.startswith("_"):
                doc = ast.get_docstring(node)
                if not doc or not doc.strip():
                    failures.append(
                        f"undocumented public Python runtime class {node.name}: "
                        f"{rel_path}:{node.lineno}"
                    )
            elif isinstance(
                node, (ast.FunctionDef, ast.AsyncFunctionDef)
            ) and not node.name.startswith("_"):
                doc = ast.get_docstring(node)
                if not doc or not doc.strip():
                    failures.append(
                        f"undocumented public Python runtime callable {node.name}: "
                        f"{rel_path}:{node.lineno}"
                    )
    return failures


def _load_task_plugin_aliases(root: Path) -> tuple[dict[str, str], list[str]]:
    constants_path = root / "scripts/compat_matrix/constants.py"
    if not constants_path.is_file():
        return {}, ["missing scripts/compat_matrix/constants.py for validation-catalog check"]
    try:
        tree = ast.parse(constants_path.read_text(encoding="utf-8"), filename=str(constants_path))
    except SyntaxError as error:
        return {}, [f"cannot parse scripts/compat_matrix/constants.py: {error}"]
    for node in tree.body:
        if isinstance(node, ast.Assign):
            for target in node.targets:
                if isinstance(target, ast.Name) and target.id == "TASK_PLUGIN_ALIASES":
                    try:
                        value = ast.literal_eval(node.value)
                    except (ValueError, SyntaxError) as error:
                        return {}, [f"TASK_PLUGIN_ALIASES is not a literal dict: {error}"]
                    if isinstance(value, dict):
                        return {str(k): str(v) for k, v in value.items()}, []
    return {}, ["TASK_PLUGIN_ALIASES not found in scripts/compat_matrix/constants.py"]


def check_validation_catalog(root: Path) -> list[str]:
    """Fail closed if any first-party plugin lacks an active task or points to a deleted module."""
    plugins_dir = root / PLUGIN_ROOT
    discovered = (
        sorted(
            path.relative_to(plugins_dir).parts[0]
            for path in plugins_dir.glob("*/src/main/resources/META-INF/turboism/plugin.json")
        )
        if plugins_dir.is_dir()
        else []
    )
    discovered_set = set(discovered)

    manifest_path = root / "scripts/preview/host-validation-tasks.json"
    if not manifest_path.is_file():
        return ["missing scripts/preview/host-validation-tasks.json for validation-catalog check"]
    try:
        tasks = json.loads(manifest_path.read_text(encoding="utf-8")).get("tasks") or {}
    except (OSError, ValueError) as error:
        return [f"cannot parse scripts/preview/host-validation-tasks.json: {error}"]

    aliases, alias_errors = _load_task_plugin_aliases(root)
    failures: list[str] = list(alias_errors)

    active_plugins_with_task: set[str] = set()
    for task_name, task in sorted(tasks.items()):
        if not isinstance(task, dict):
            continue
        declared_plugin = task.get("plugin")
        alias_plugin = aliases.get(task_name)
        if declared_plugin is not None:
            if declared_plugin not in discovered_set:
                failures.append(
                    f"scripts/preview/host-validation-tasks.json: task '{task_name}' "
                    f"references missing plugin module 'plugins/{declared_plugin}'"
                )
            elif alias_plugin is not None and alias_plugin != declared_plugin:
                failures.append(
                    f"scripts/compat_matrix/constants.py: TASK_PLUGIN_ALIASES['{task_name}']="
                    f"'{alias_plugin}' disagrees with catalog plugin '{declared_plugin}'"
                )
        resolved = alias_plugin or declared_plugin
        if task.get("runnable", True) and resolved in discovered_set:
            active_plugins_with_task.add(resolved)

    for task_name, target_plugin in sorted(aliases.items()):
        if target_plugin not in discovered_set:
            failures.append(
                f"scripts/compat_matrix/constants.py: TASK_PLUGIN_ALIASES['{task_name}'] "
                f"references missing plugin module 'plugins/{target_plugin}'"
            )

    aliased_plugins = set(aliases.values())
    for plugin in discovered:
        if plugin not in active_plugins_with_task:
            failures.append(
                f"plugins/{plugin}: first-party plugin has no active runnable task in "
                "scripts/preview/host-validation-tasks.json"
            )
        if plugin not in aliased_plugins:
            failures.append(
                f"plugins/{plugin}: first-party plugin is missing from TASK_PLUGIN_ALIASES in "
                "scripts/compat_matrix/constants.py"
            )
    return sorted(failures)


def _is_file_path_expr(node: ast.AST, file_path_vars: set[str]) -> bool:
    """Return True if ``node`` derives directly from ``Path(__file__)``."""
    if isinstance(node, ast.Name) and node.id in file_path_vars:
        return True
    if isinstance(node, ast.Call):
        func = node.func
        if (
            (isinstance(func, ast.Name) and func.id == "Path")
            or (isinstance(func, ast.Attribute) and func.attr == "Path")
        ) and len(node.args) == 1:
            arg = node.args[0]
            if isinstance(arg, ast.Name) and arg.id == "__file__":
                return True
        if isinstance(func, ast.Attribute) and func.attr in ("resolve", "absolute"):
            return _is_file_path_expr(func.value, file_path_vars)
    return False


def _find_script_path_depth_violations(source: str, rel_path: str) -> list[str]:
    """Return AST violations for ``Path(__file__)[.resolve()].parents[N]`` in ``source``."""
    try:
        tree = ast.parse(source, filename=rel_path)
    except SyntaxError as exc:
        return [
            f"{rel_path}:{exc.lineno or 1}: syntax error while scanning script-path-depth: {exc.msg}"
        ]

    file_path_vars: set[str] = set()
    for node in ast.walk(tree):
        if isinstance(node, ast.Assign) and _is_file_path_expr(node.value, file_path_vars):
            for target in node.targets:
                if isinstance(target, ast.Name):
                    file_path_vars.add(target.id)
        elif (
            isinstance(node, ast.AnnAssign)
            and node.value is not None
            and isinstance(node.target, ast.Name)
            and _is_file_path_expr(node.value, file_path_vars)
        ):
            file_path_vars.add(node.target.id)

    violations: list[str] = []
    for node in ast.walk(tree):
        if not isinstance(node, ast.Subscript):
            continue
        val = node.value
        if not (isinstance(val, ast.Attribute) and val.attr == "parents"):
            continue
        if _is_file_path_expr(val.value, file_path_vars):
            violations.append(
                f"{rel_path}:{node.lineno}: hardcoded Path(__file__).parents[N] depth index is "
                "forbidden; use turboism_dev.paths.repo_root(__file__) / scripts_dir(__file__) "
                "or upward marker-file search instead"
            )
    return sorted(violations)


def check_script_path_depth(root: Path) -> list[str]:
    """Reject hardcoded ``Path(__file__)[.resolve()].parents[N]`` in non-test scripts."""
    scripts_root = root / "scripts"
    if not scripts_root.is_dir():
        return []
    violations: list[str] = []
    for path in sorted(scripts_root.rglob("*.py")):
        rel = path.relative_to(root)
        rel_parts = rel.parts
        if "__pycache__" in rel_parts:
            continue
        if len(rel_parts) >= 2 and rel_parts[1] == "test":
            continue
        try:
            source = path.read_text(encoding="utf-8")
        except OSError as exc:
            violations.append(f"{rel.as_posix()}: cannot read script: {exc}")
            continue
        violations.extend(_find_script_path_depth_violations(source, rel.as_posix()))
    return sorted(violations)
