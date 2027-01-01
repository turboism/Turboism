"""R2 patch-monotonicity checks for reviewed Cubism releases."""

from __future__ import annotations

import json
import re
from dataclasses import dataclass
from pathlib import Path

from materialize_verification_records import render_records
from reviewed_releases.common import (
    COMPACT_LITERAL,
    COMPACT_TOKEN,
    HOST_TASKS,
    RELEASES,
    TARGET_CLASSES_DIR,
    VERIFICATION_DIR,
    ReleaseCheckError,
    admitted_versions,
    compact_to_dotted,
    facade_attr,
    parse_dotted,
    read_source,
)
from turboism_dev import class_pins
from turboism_dev.java_source import strip_java_comments as strip_comments
from turboism_dev.json_io import read_json
from turboism_dev.plugin_sources import plugin_main_roots
from turboism_dev.versions import (
    missing_higher,
    reviewed_range_versions,
)

r2_REVIEWED_HOST_ARTIFACTS = RELEASES
r2_VERIFICATION_DIR = VERIFICATION_DIR
r2_TARGET_CLASSES_DIR = TARGET_CLASSES_DIR
r2_HOST_VALIDATION_TASKS = HOST_TASKS
r2_MCP_SDK_COVERAGE = Path("plugins/mcp/src/main/resources/META-INF/turboism/mcp-sdk-coverage.json")
r2_EXCEPTIONS_FILE = Path("scripts/version-monotonicity-exceptions.json")

# Frozen exception discriminator. r2_apply_exceptions matches an exception entry on
# (kind, path, site), so this literal is a persisted contract with the tracked
# exceptions file and must not follow the resource directory rename.
r2_TARGET_CLASSES_KIND = "class-pins"

r2_JAVA_ROOTS = (
    "sdk/src/main",
    "runtime/src/main",
    "bootstrap/src/main",
    "core/contract/src/main",
    "core/io/src/main",
    "core/persistence/src/main",
    "core/compatibility-policy/src/main",
    "core/event-processor/src/main",
    "packaging/java-installer/listener-src",
    "buildSrc/src/main",
    "scripts/verification-sources/templates",
)
r2_JAVA_ROOT_GLOBS = ("plugins/**/src/main",)
r2_JAVA_EXCLUDE = re.compile(
    r"(?:^|/)(?:src/test|test|selfcheck|regression-src|isolationFixtures)(?:/|$)"
)


r2_RECORD_FILENAME = re.compile(r"^cubism-(5\.\d{1,2}\.\d{2})-(.+)\.json$")

# Java-site patterns.
r2_ANNOTATION_OPEN = re.compile(r"@(?:dev\.turboism\.sdk\.)?CubismEditor\s*\(")
r2_COLLECTION_OPEN = re.compile(
    r"\b(?:java\.util\.)?(?:Set|List|Map|EnumSet)\s*\.\s*"
    r"(?:of|ofEntries|copyOf)\s*\("
)
r2_DOTTED_LITERAL = re.compile(r'"(5\.\d{1,2}\.\d{2})"')
r2_RANGE_LITERAL = re.compile(r'"(5\.\d{1,2}\.\d{2})-(5\.\d{1,2}\.\d{2})"')
r2_CONST_REF = re.compile(
    r"\bCUBISM_(?:VERSION_)?5_(\d{1,2})_(\d{2})(?:_VERSION)?\b"
    r"|\bCUBISM_5(\d{1,2})(\d{2})\b"
)


r2_MonotonicityError = ReleaseCheckError


@dataclass
class r2_Finding:
    """One non-monotonic version set (or a stale exception)."""

    kind: str
    path: str
    site: str
    missing: tuple[str, ...] = ()
    detail: str = ""

    def message(self) -> str:
        """Format this monotonicity finding as a human-readable diagnostic line."""
        if self.kind == "stale-exception":
            return f"{self.path}: exception '{self.site}' matches no live violation"
        if self.kind == "error":
            return self.site
        missing = ", ".join(self.missing)
        return f"{self.path}: {self.site} skips {missing} ({self.detail})"


def r2_range_versions(text: str, admitted: set[str]) -> set[str]:
    """Expand ``ReviewedVersions`` range expressions against ``admitted`` versions."""
    try:
        return reviewed_range_versions(text, admitted)
    except ValueError as exc:
        raise r2_MonotonicityError(str(exc)) from exc


def strip_reviewed_ranges(text: str) -> str:
    """Range boundaries are selections from generated data, not literal rosters."""
    return re.sub(
        r"\bReviewedVersions\.(?:since|line|between)\([^)]*\)",
        lambda match: " " * len(match.group()),
        text,
    )


def r2_match_paren(text: str, open_index: int) -> int:
    """Index just past the ')' balancing text[open_index] == '('."""
    depth = 0
    i, n = open_index, len(text)
    in_string = in_char = in_textblock = False
    while i < n:
        c = text[i]
        if in_string:
            if c == "\\":
                i += 1
            elif c == '"':
                in_string = False
        elif in_char:
            if c == "\\":
                i += 1
            elif c == "'":
                in_char = False
        elif in_textblock:
            if text.startswith('"""', i):
                in_textblock = False
                i += 2
        elif c == '"':
            if text.startswith('"""', i):
                in_textblock = True
                i += 2
            else:
                in_string = True
        elif c == "'":
            in_char = True
        elif c == "(":
            depth += 1
        elif c == ")":
            depth -= 1
            if depth == 0:
                return i + 1
        i += 1
    raise r2_MonotonicityError(f"unbalanced '(' at offset {open_index}")


def r2_literal_versions(span: str, admitted: set[str]) -> set[str]:
    """Exact/range string literals and CUBISM_* constant refs inside a span."""
    versions: set[str] = set()
    covered: list[tuple[int, int]] = []
    for match in r2_RANGE_LITERAL.finditer(span):
        lo, hi = parse_dotted(match.group(1)), parse_dotted(match.group(2))
        for version in admitted:
            parsed = parse_dotted(version)
            if lo <= parsed <= hi:
                versions.add(version)
        covered.append(match.span())
    for match in r2_DOTTED_LITERAL.finditer(span):
        if any(s <= match.start() < e for s, e in covered):
            continue
        versions.add(match.group(1))
    for match in COMPACT_LITERAL.finditer(span):
        versions.add(compact_to_dotted(match.group(1)))
    for match in r2_CONST_REF.finditer(span):
        if match.group(1) is not None:
            versions.add(f"5.{int(match.group(1))}.{int(match.group(2)):0>2}")
        else:
            versions.add(f"5.{int(match.group(3))}.{int(match.group(4)):0>2}")
    return versions


def r2_annotation_versions(span: str, admitted: set[str]) -> set[str]:
    """The set selected by one @CubismEditor(...) annotation body."""
    excluded: set[str] = set()
    rest = span
    for attr in ("exclude",):
        match = re.search(attr + r"\s*=\s*(\{[^}]*\}|\"[^\"]*\")", rest)
        if match:
            excluded |= set(r2_DOTTED_LITERAL.findall(match.group(1)))
            rest = rest[: match.start()] + " " + rest[match.end() :]
    bounds: dict[str, tuple[int, int] | None] = {"from": None, "to": None}
    for attr in bounds:
        match = re.search(attr + r'\s*=\s*"(5\.\d{1,2}\.\d{2})"', rest)
        if match:
            bounds[attr] = parse_dotted(match.group(1))
            rest = rest[: match.start()] + " " + rest[match.end() :]
    array = re.search(r"\{([^}]*)\}", rest)
    scalar = re.search(r'"(5\.\d{1,2}\.\d{2})"', rest)
    if array:
        selected = set(r2_DOTTED_LITERAL.findall(array.group(1)))
    elif scalar:
        selected = {scalar.group(1)}
    else:
        selected = set()
        for version in admitted:
            parsed = parse_dotted(version)
            if bounds["from"] is not None and parsed < bounds["from"]:
                continue
            if bounds["to"] is not None and parsed > bounds["to"]:
                continue
            selected.add(version)
    return selected - excluded


def r2_line_of(text: str, offset: int) -> int:
    """Return the 1-based line number corresponding to a character offset in ``text``."""
    return text.count("\n", 0, offset) + 1


def r2_java_findings(
    relative: str, text: str, admitted: set[str]
) -> tuple[list[r2_Finding], list[str]]:
    """Scan a Java source file for non-monotonic version annotations, sets, literals, and ranges."""
    findings: list[r2_Finding] = []
    problems: list[str] = []
    stripped = strip_reviewed_ranges(strip_comments(text))
    spans: list[tuple[int, int]] = []
    for match in r2_ANNOTATION_OPEN.finditer(stripped):
        try:
            end = r2_match_paren(stripped, match.end() - 1)
        except r2_MonotonicityError as exc:
            problems.append(f"{relative}: {exc}")
            continue
        spans.append((match.start(), end))
        declared = r2_annotation_versions(stripped[match.end() : end - 1], admitted)
        if not declared:
            continue
        missing = missing_higher(declared, admitted)
        if missing:
            findings.append(
                r2_Finding(
                    "java-annotation",
                    relative,
                    ",".join(sorted(declared, key=parse_dotted)),
                    tuple(sorted(missing, key=parse_dotted)),
                    f"@CubismEditor at line {r2_line_of(text, match.start())} "
                    f"admits {sorted(declared)}",
                )
            )
    for match in r2_COLLECTION_OPEN.finditer(stripped):
        try:
            end = r2_match_paren(stripped, match.end() - 1)
        except r2_MonotonicityError as exc:
            problems.append(f"{relative}: {exc}")
            continue
        spans.append((match.start(), end))
        declared = r2_literal_versions(stripped[match.start() : end], admitted)
        if not declared:
            continue
        missing = missing_higher(declared, admitted)
        if missing:
            findings.append(
                r2_Finding(
                    "java-set",
                    relative,
                    ",".join(sorted(declared, key=parse_dotted)),
                    tuple(sorted(missing, key=parse_dotted)),
                    f"collection literal at line {r2_line_of(text, match.start())} "
                    f"admits {sorted(declared)}",
                )
            )
    residual = list(stripped)
    for start, end in spans:
        for i in range(start, end):
            if residual[i] != "\n":
                residual[i] = " "
    declared = r2_literal_versions("".join(residual), admitted)
    missing = missing_higher(declared, admitted)
    if missing:
        findings.append(
            r2_Finding(
                "java-file",
                relative,
                ",".join(sorted(declared, key=parse_dotted)),
                tuple(sorted(missing, key=parse_dotted)),
                f"version tokens outside collection literals admit {sorted(declared)}",
            )
        )
    ranges = r2_range_versions(strip_comments(text), admitted)
    missing = missing_higher(ranges, admitted)
    if missing:
        findings.append(
            r2_Finding(
                "java-range",
                relative,
                ",".join(sorted(ranges, key=parse_dotted)),
                tuple(sorted(missing, key=parse_dotted)),
                "reviewed range selections",
            )
        )
    return findings, problems


def r2_java_roots(root: Path) -> list[Path]:
    """Return all Java source roots (core, runtime, bootstrap, and first-party plugins) to scan."""
    resolved = [root / base for base in r2_JAVA_ROOTS]
    resolved.extend(plugin_main_roots(root))
    return resolved


def r2_collect_java(root: Path, admitted: set[str]) -> tuple[list[r2_Finding], list[str]]:
    """Collect R2 monotonicity findings across all scanned Java sources."""
    findings: list[r2_Finding] = []
    problems: list[str] = []
    for base in r2_java_roots(root):
        if not base.is_dir():
            continue
        for source in sorted(base.rglob("*.java")):
            relative = source.relative_to(root).as_posix()
            if r2_JAVA_EXCLUDE.search(relative):
                continue
            file_findings, file_problems = r2_java_findings(relative, read_source(source), admitted)
            findings.extend(file_findings)
            problems.extend(file_problems)
    return findings, problems


# --------------------------------------------------------------------------
# JSON surfaces
# --------------------------------------------------------------------------


def r2_collect_verification_records(
    root: Path, admitted: set[str]
) -> tuple[list[r2_Finding], list[str]]:
    """Check verification record families for upward-closure gaps and dropped capabilities/aliases."""
    findings: list[r2_Finding] = []
    problems: list[str] = []
    records: dict[str, dict[str, tuple[set[str], set[str]]]] = {}
    active_render = facade_attr("render_records", render_records)
    for name, raw in sorted(active_render(root).items()):
        name_match = r2_RECORD_FILENAME.match(name)
        if name_match is None:
            continue
        try:
            document = json.loads(raw)
        except json.JSONDecodeError as exc:
            problems.append(f"{name}: invalid JSON: {exc}")
            continue
        family = name_match.group(2)
        version = name_match.group(1)
        capabilities = set(document.get("capabilityIds", []))
        aliases = {
            str(selector.get("alias"))
            for selector in document.get("selectors", [])
            if isinstance(selector, dict) and "alias" in selector
        }
        records.setdefault(family, {})[version] = (capabilities, aliases)
    for family, by_version in sorted(records.items()):
        coverage_missing = missing_higher(set(by_version) & admitted, admitted)
        if coverage_missing:
            findings.append(
                r2_Finding(
                    "verification-record",
                    "compatibility/cubism/verification",
                    f"{family} record coverage",
                    tuple(sorted(coverage_missing, key=parse_dotted)),
                    f"{family} has records for {sorted(by_version)}",
                )
            )
        known = [v for v in sorted(by_version, key=parse_dotted) if v in admitted]
        for older, newer in zip(known, known[1:], strict=False):
            if parse_dotted(older)[0] != parse_dotted(newer)[0]:
                continue
            old_caps, old_aliases = by_version[older]
            new_caps, new_aliases = by_version[newer]
            for label, lost in (
                ("capabilityIds", old_caps - new_caps),
                ("aliases", old_aliases - new_aliases),
            ):
                if lost:
                    findings.append(
                        r2_Finding(
                            "verification-record",
                            "compatibility/cubism/verification",
                            f"{family} {older}>{newer} {label}",
                            tuple(sorted(lost)),
                            f"{family} record {newer} drops {len(lost)} {label} present in {older}",
                        )
                    )
    return findings, problems


def r2_collect_target_classes(root: Path, admitted: set[str]) -> tuple[list[r2_Finding], list[str]]:
    """Check target-class pin tables for non-monotonic version coverage."""
    findings: list[r2_Finding] = []
    problems: list[str] = []
    base = root / r2_TARGET_CLASSES_DIR
    if not base.is_dir():
        problems.append(f"{r2_TARGET_CLASSES_DIR}: directory missing")
        return findings, problems
    for pin in sorted(base.glob("*.json")):
        try:
            document = read_json(pin)
        except json.JSONDecodeError as exc:
            problems.append(f"{r2_TARGET_CLASSES_DIR}/{pin.name}: invalid JSON: {exc}")
            continue
        if not isinstance(document, dict):
            problems.append(f"{r2_TARGET_CLASSES_DIR}/{pin.name}: top-level object expected")
            continue
        if class_pins.is_compact(document):
            # `default` restates every admitted version, so a compact table has no
            # patch hole by construction; its overrides are validated by R1.
            try:
                class_pins.expand(document, sorted(admitted, key=parse_dotted))
            except class_pins.ClassPinError as exc:
                problems.append(f"{r2_TARGET_CLASSES_DIR}/{pin.name}: {exc}")
            continue
        declared = {str(v) for v in document}
        missing = missing_higher(declared, admitted)
        if missing:
            findings.append(
                r2_Finding(
                    r2_TARGET_CLASSES_KIND,
                    f"{r2_TARGET_CLASSES_DIR.as_posix()}/{pin.name}",
                    pin.name,
                    tuple(sorted(missing, key=parse_dotted)),
                    f"pins cover {sorted(declared)}",
                )
            )
    return findings, problems


def r2_collect_host_validation_tasks(
    root: Path, admitted: set[str]
) -> tuple[list[r2_Finding], list[str]]:
    """Check host-validation task version rosters for upward-closure monotonicity gaps."""
    findings: list[r2_Finding] = []
    problems: list[str] = []
    try:
        document = json.loads(read_source(root, r2_HOST_VALIDATION_TASKS))
    except json.JSONDecodeError as exc:
        raise r2_MonotonicityError(f"{r2_HOST_VALIDATION_TASKS}: invalid JSON: {exc}") from exc
    for name, task in sorted(document.get("tasks", {}).items()):
        declared = set()
        for token in task.get("versions", []):
            if not COMPACT_TOKEN.fullmatch(str(token)):
                problems.append(
                    f"{r2_HOST_VALIDATION_TASKS}: task {name} has non-exact version {token!r}"
                )
                continue
            declared.add(compact_to_dotted(str(token)))
        missing = missing_higher(declared, admitted)
        if missing:
            findings.append(
                r2_Finding(
                    "host-validation-task",
                    r2_HOST_VALIDATION_TASKS.as_posix(),
                    name,
                    tuple(sorted(missing, key=parse_dotted)),
                    f"task {name} runs on {sorted(declared)}",
                )
            )
    return findings, problems


def r2_collect_mcp_coverage(root: Path, admitted: set[str]) -> tuple[list[r2_Finding], list[str]]:
    """Check MCP SDK coverage entries for upward-closure monotonicity gaps."""
    findings: list[r2_Finding] = []
    problems: list[str] = []
    path = root / r2_MCP_SDK_COVERAGE
    if not path.is_file():
        return findings, problems
    try:
        document = read_json(path)
    except json.JSONDecodeError as exc:
        problems.append(f"{r2_MCP_SDK_COVERAGE}: invalid JSON: {exc}")
        return findings, problems
    for index, entry in enumerate(document.get("entries", [])):
        versions = entry.get("supportedVersions")
        if not isinstance(versions, list):
            continue
        declared = {str(v) for v in versions}
        missing = missing_higher(declared, admitted)
        if missing:
            findings.append(
                r2_Finding(
                    "mcp-coverage",
                    r2_MCP_SDK_COVERAGE.as_posix(),
                    str(entry.get("sdkMethod", f"entries[{index}]")),
                    tuple(sorted(missing, key=parse_dotted)),
                    f"entry {index} covers {sorted(declared)}",
                )
            )
    return findings, problems


# --------------------------------------------------------------------------
# Exceptions
# --------------------------------------------------------------------------


_R2_EVIDENCE_PATH = re.compile(r"[\w./-]+\.(?:md|json|java|py)\b")


def r2_cites_checkable_source(root: Path, evidence: str) -> bool:
    """Require a repository evidence reference, not merely an inspection command."""
    for token in _R2_EVIDENCE_PATH.findall(evidence):
        path = (root / token).resolve()
        if (
            path.is_relative_to(root.resolve())
            and path.is_file()
            and path != (root / r2_EXCEPTIONS_FILE).resolve()
        ):
            return True
    return False


def r2_load_exceptions(root: Path) -> tuple[list[dict], list[str]]:
    """Load and validate R2 monotonicity exception entries from disk."""
    path = root / r2_EXCEPTIONS_FILE
    if not path.is_file():
        return [], []
    try:
        document = read_json(path)
    except json.JSONDecodeError as exc:
        raise r2_MonotonicityError(f"{r2_EXCEPTIONS_FILE}: invalid JSON: {exc}") from exc
    problems = []
    entries = document.get("exceptions")
    if not isinstance(entries, list):
        raise r2_MonotonicityError(f"{r2_EXCEPTIONS_FILE}: 'exceptions' list not found")
    for index, entry in enumerate(entries):
        for key in ("kind", "path", "site", "missing", "reason"):
            if key not in entry:
                problems.append(f"{r2_EXCEPTIONS_FILE}: exception {index} lacks {key!r}")
        if "pending" not in entry and "evidence" not in entry:
            problems.append(
                f"{r2_EXCEPTIONS_FILE}: exception {index} needs 'pending' or 'evidence'"
            )
        for key in ("pending", "evidence"):
            if key in entry and (not isinstance(entry[key], str) or not entry[key].strip()):
                problems.append(
                    f"{r2_EXCEPTIONS_FILE}: exception {index} {key!r} must be a non-empty string"
                )
        if (
            entry.get("kind") == "verification-record"
            and "pending" not in entry
            and isinstance(entry.get("evidence"), str)
            and not r2_cites_checkable_source(root, entry["evidence"])
        ):
            problems.append(
                f"{r2_EXCEPTIONS_FILE}: exception {index} 'evidence' for a verification-record "
                "gap must cite an existing repository evidence file; "
                "use 'pending' for a gap that is not yet checked"
            )
        if not isinstance(entry.get("missing", []), list):
            problems.append(f"{r2_EXCEPTIONS_FILE}: exception {index} 'missing' must be a list")
    return entries, problems


def r2_apply_exceptions(
    findings: list[r2_Finding], exceptions: list[dict]
) -> tuple[list[r2_Finding], list[r2_Finding]]:
    """Split findings into (suppressed, live); append stale-exception findings."""
    suppressed: list[r2_Finding] = []
    live: list[r2_Finding] = []
    used = [False] * len(exceptions)
    for finding in findings:
        remainder = list(finding.missing)
        for index, entry in enumerate(exceptions):
            if (
                entry.get("kind") == finding.kind
                and entry.get("path") == finding.path
                and entry.get("site") == finding.site
            ):
                covered_missing = set(entry.get("missing", []))
                remainder = [m for m in remainder if m not in covered_missing]
                used[index] = True
        if not remainder:
            suppressed.append(finding)
        else:
            live.append(
                r2_Finding(
                    finding.kind, finding.path, finding.site, tuple(remainder), finding.detail
                )
            )
    for index, entry in enumerate(exceptions):
        if not used[index]:
            live.append(
                r2_Finding(
                    "stale-exception",
                    r2_EXCEPTIONS_FILE.as_posix(),
                    f"{entry.get('kind')} {entry.get('path')} {entry.get('site')}",
                )
            )
    return suppressed, live


# --------------------------------------------------------------------------
# Driver
# --------------------------------------------------------------------------


def r2_collect(root: Path) -> tuple[list[r2_Finding], list[str]]:
    """Run all R2 monotonicity collectors across Java sources and JSON metadata surfaces."""
    admitted = admitted_versions(root)
    findings: list[r2_Finding] = []
    problems: list[str] = []
    for collector in (
        r2_collect_verification_records,
        r2_collect_target_classes,
        r2_collect_host_validation_tasks,
        r2_collect_mcp_coverage,
        r2_collect_java,
    ):
        partial, partial_problems = collector(root, admitted)
        findings.extend(partial)
        problems.extend(partial_problems)
    return findings, problems


def r2_check(root: Path) -> tuple[list[r2_Finding], list[r2_Finding]]:
    """Evaluate R2 monotonicity checks and partition findings into suppressed and live lists."""
    findings, problems = r2_collect(root)
    live = [r2_Finding("error", "", p) for p in problems]
    exceptions, exception_problems = r2_load_exceptions(root)
    live.extend(r2_Finding("error", r2_EXCEPTIONS_FILE.as_posix(), p) for p in exception_problems)
    suppressed, remainder = r2_apply_exceptions(findings, exceptions)
    live.extend(remainder)
    return suppressed, live
