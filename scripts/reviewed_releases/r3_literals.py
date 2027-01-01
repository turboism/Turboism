"""R3 bare-version literal bans and version-branch guard checks."""

from __future__ import annotations

import re
from pathlib import Path

from reviewed_releases.common import (
    ReleaseCheckError,
    admitted_versions,
    compact_to_dotted,
    read_source,
)
from reviewed_releases.r2_monotonicity import (
    r2_ANNOTATION_OPEN,
    r2_COLLECTION_OPEN,
    r2_JAVA_EXCLUDE,
    r2_java_roots,
    r2_literal_versions,
    r2_match_paren,
    r2_MonotonicityError,
    strip_reviewed_ranges,
)
from turboism_dev.java_source import strip_java_comments as strip_comments
from turboism_dev.json_io import read_json
from turboism_dev.plugin_sources import plugin_main_java_roots
from turboism_dev.versions import cubism_version_key

r3_LITERAL_EXCEPTIONS = Path("scripts/reviewed-release-literal-exceptions.json")
r3_LITERAL_EXCEPTIONS_FORMAT = "turboism.reviewed-release-literal-exceptions/v1"
r3_PREVIEW_WRAPPERS_DIR = Path("scripts/preview")
r3_GENERIC_RUNNER_NAME = "run-cubism-host-validation.sh"
r3_SHELL_COMPACT_VERSION = re.compile(r"\b(5[0-3]\d{2})\b")
r3_SHELL_DOTTED_VERSION = re.compile(r"\b(5\.\d{1,2}\.\d{2})\b")


r3_LiteralExceptionError = ReleaseCheckError


def r3_sort_versions(versions: set[str]) -> list[str]:
    """Sort Cubism version strings in ascending semantic order."""
    return sorted(versions, key=cubism_version_key)


def wrapper_versions(root: Path, admitted: set[str]):
    """Yield ``(relative_path, versions)`` for preview shell wrappers naming admitted versions."""
    for wrapper in sorted((root / r3_PREVIEW_WRAPPERS_DIR).glob("run-*.sh")):
        if wrapper.name == r3_GENERIC_RUNNER_NAME:
            continue
        code = "\n".join(
            line for line in read_source(wrapper).splitlines() if not line.lstrip().startswith("#")
        )
        versions = {compact_to_dotted(token) for token in r3_SHELL_COMPACT_VERSION.findall(code)}
        versions.update(r3_SHELL_DOTTED_VERSION.findall(code))
        yield wrapper.relative_to(root).as_posix(), versions & admitted


def r3_collect_sites(root: Path) -> dict[tuple[str, str, str], int]:
    """Observed sites: (kind, path, sorted-version-csv) -> occurrence count.

    ``kind`` is ``collection`` for collection literals and ``file`` for the
    per-file residual set.
    """
    from generate_reviewed_releases import HOST, RANGE_OUTPUTS, TABLE

    generated_paths = {path.as_posix() for path in (HOST, TABLE, *RANGE_OUTPUTS)}
    admitted = admitted_versions(root)
    sites: dict[tuple[str, str, str], int] = {}
    for base in r2_java_roots(root):
        if not base.is_dir():
            continue
        for source in sorted(base.rglob("*.java")):
            relative = source.relative_to(root).as_posix()
            # These outputs are checked byte-for-byte against the table by completeness.
            if relative in generated_paths or r2_JAVA_EXCLUDE.search(relative):
                continue
            stripped = strip_reviewed_ranges(strip_comments(read_source(source)))
            spans: list[tuple[int, int]] = []
            for match in r2_ANNOTATION_OPEN.finditer(stripped):
                try:
                    end = r2_match_paren(stripped, match.end() - 1)
                except r2_MonotonicityError:
                    continue
                spans.append((match.start(), end))
            for match in r2_COLLECTION_OPEN.finditer(stripped):
                try:
                    end = r2_match_paren(stripped, match.end() - 1)
                except r2_MonotonicityError:
                    continue
                spans.append((match.start(), end))
                declared = r2_literal_versions(stripped[match.start() : end], admitted)
                if declared:
                    key = (
                        "collection",
                        relative,
                        ",".join(r3_sort_versions(declared)),
                    )
                    sites[key] = sites.get(key, 0) + 1
            residual = list(stripped)
            for start, end in spans:
                for i in range(start, end):
                    if residual[i] != "\n":
                        residual[i] = " "
            declared = r2_literal_versions("".join(residual), admitted)
            if declared:
                key = ("file", relative, ",".join(r3_sort_versions(declared)))
                sites[key] = sites.get(key, 0) + 1
    for relative, declared in wrapper_versions(root, admitted):
        if declared:
            key = ("file", relative, ",".join(r3_sort_versions(declared)))
            sites[key] = sites.get(key, 0) + 1
    return sites


def r3_load_literal_exceptions(root: Path) -> tuple[list[dict], list[str]]:
    """Load and validate the R3 literal version exception registry."""
    path = root / r3_LITERAL_EXCEPTIONS
    if not path.is_file():
        return [], []
    document = read_json(path)
    if document.get("format") != r3_LITERAL_EXCEPTIONS_FORMAT:
        raise r3_LiteralExceptionError(f"{path}: unexpected exception format")
    entries = document.get("sites")
    if not isinstance(entries, list):
        raise r3_LiteralExceptionError(f"{path}: 'sites' list not found")
    problems = []
    seen = set()
    for index, entry in enumerate(entries):
        entry.setdefault("kind", "file")
        if entry["kind"] not in ("collection", "file"):
            problems.append(f"site {index}: invalid exception kind")
        if not isinstance(entry.get("path"), str) or not entry["path"]:
            problems.append(f"site {index}: 'path' missing")
        if not isinstance(entry.get("evidence"), str) or not entry["evidence"].strip():
            problems.append(f"site {index}: 'evidence' must justify the exception")
        versions = entry.get("versions")
        if versions is not None and (
            not isinstance(versions, list)
            or not versions
            or versions != r3_sort_versions(set(versions))
        ):
            problems.append(f"site {index}: versions must be nonempty, unique and sorted")
        if entry["kind"] == "collection" and versions is None:
            problems.append(f"site {index}: collection exception needs exact versions")
        count = entry.get("count", 1)
        if not isinstance(count, int) or count < 1:
            problems.append(f"site {index}: count must be positive")
        key = (entry["kind"], entry.get("path"), tuple(versions or ()))
        if key in seen:
            problems.append(f"site {index}: duplicate exception")
        seen.add(key)
    return entries, problems


def r3_bare_version_sets(root: Path) -> set[tuple[str, str]]:
    """File-level value-table exceptions never permit a bare Set.of roster."""
    bare = set()
    for base in r2_java_roots(root):
        if not base.is_dir():
            continue
        for source in base.rglob("*.java"):
            relative = source.relative_to(root).as_posix()
            if r2_JAVA_EXCLUDE.search(relative):
                continue
            text = strip_comments(read_source(source))
            for match in r2_COLLECTION_OPEN.finditer(text):
                end = r2_match_paren(text, match.end() - 1)
                body = text[match.end() : end - 1]
                if re.fullmatch(r'\s*(?:"5\.\d{1,2}\.\d{2}"\s*,?\s*)+', body):
                    versions = r2_literal_versions(body, set())
                    bare.add((relative, ",".join(r3_sort_versions(versions))))
    return bare


def r3_check(root: Path) -> list[str]:
    """Verify all literal version sets in Java sources and wrappers have valid R3 exceptions."""
    observed = r3_collect_sites(root)
    entries, problems = r3_load_literal_exceptions(root)
    if problems:
        return problems
    bare = r3_bare_version_sets(root)
    used = set()
    for (kind, path, csv), count in sorted(observed.items()):
        explicit = [
            i
            for i, entry in enumerate(entries)
            if entry["path"] == path
            and entry["kind"] == kind
            and entry.get("versions") == csv.split(",")
        ]
        general = [
            i
            for i, entry in enumerate(entries)
            if entry["path"] == path and entry["kind"] == "file" and "versions" not in entry
        ]
        matches = explicit or ([] if (path, csv) in bare else general)
        if not matches:
            problems.append(
                f"unregistered {kind} version set at {path}: {csv}; "
                "derive a range or document an evidence-backed exception"
            )
            continue
        for index in matches:
            used.add(index)
            entry = entries[index]
            if kind == "collection" and index in explicit and entry.get("count", 1) != count:
                problems.append(
                    f"{path}: set {csv} occurs {count} time(s), "
                    f"exception declares {entry.get('count', 1)}"
                )
    for index, entry in enumerate(entries):
        if index not in used:
            problems.append(f"stale literal exception: {entry['path']}")
    return problems


r3_PREFIX_CHECK = re.compile(r'\.startsWith\(\s*"5\.')
# A minor-line prefix literal states the same version selection without a startsWith call,
# so a named constant such as PREFIX = "5.3." would otherwise escape the prefix check.
r3_VERSION_PREFIX_LITERAL = re.compile(r'"5\.\d+\."')
r3_RANGE_BRANCH = re.compile(r"\bReviewedVersions\.(?:between|line)\(")
# Frozen residual runtime/bootstrap sites that still select by reviewed range or line.
# Empty on purpose: the last four sites moved into target-classes tables. Keep it empty —
# a new entry needs a documented reason and its own removal plan.
r3_FROZEN_RANGE_BRANCH_SITES: frozenset[str] = frozenset()


def r3_check_version_branch_guard(root: Path) -> list[str]:
    """Blocks new Cubism version prefix checks, prefix literals, and range branches."""
    violations: list[str] = []
    shipped_roots = [
        root / "runtime/src/main/java",
        root / "bootstrap/src/main/java",
        root / "sdk/src/main/java",
    ]
    shipped_roots.extend(plugin_main_java_roots(root))

    observed_range_sites: set[str] = set()
    for base in shipped_roots:
        if not base.is_dir():
            continue
        check_ranges = base in (root / "runtime/src/main/java", root / "bootstrap/src/main/java")
        for source in sorted(base.rglob("*.java")):
            relative = source.relative_to(root).as_posix()
            code = strip_comments(read_source(source))
            if r3_PREFIX_CHECK.search(code):
                violations.append(
                    f'{relative}: Cubism version prefix check (startsWith("5.")) is forbidden; '
                    "move version-varying values into target-classes/*.json or verification records"
                )
            if r3_VERSION_PREFIX_LITERAL.search(code):
                violations.append(
                    f'{relative}: Cubism version prefix literal ("5.<minor>.") is forbidden; '
                    "move version-varying values into target-classes/*.json or verification records"
                )
            if check_ranges and r3_RANGE_BRANCH.search(code):
                observed_range_sites.add(relative)
                if relative not in r3_FROZEN_RANGE_BRANCH_SITES:
                    violations.append(
                        f"{relative}: new ReviewedVersions.between/line branch is forbidden in runtime/bootstrap; "
                        "move version-varying mappings into target-classes/*.json or verification records"
                    )

    for stale in sorted(r3_FROZEN_RANGE_BRANCH_SITES - observed_range_sites):
        if (root / stale).is_file():
            violations.append(
                f"{stale}: stale entry in r3_FROZEN_RANGE_BRANCH_SITES (no longer uses between/line)"
            )
    return violations


r3_VERSION_CONSTANT_GATE = re.compile(r"\bCUBISM_5_[0-9A-Z_]+\b")
r3_VERSION_CONSTANT_EXEMPT = frozenset(
    {
        "runtime/src/main/java/dev/turboism/mapping/verification/contract/ReviewedHostArtifacts.java",
    }
)


def r3_check_version_constant_gates(root: Path) -> list[str]:
    """Blocks hardcoded CUBISM_5_* version constant gates in runtime/bootstrap Java."""
    violations: list[str] = []
    for base in (root / "runtime/src/main/java", root / "bootstrap/src/main/java"):
        if not base.is_dir():
            continue
        for source in sorted(base.rglob("*.java")):
            relative = source.relative_to(root).as_posix()
            if relative in r3_VERSION_CONSTANT_EXEMPT:
                continue
            code = strip_comments(read_source(source))
            matches = sorted(set(r3_VERSION_CONSTANT_GATE.findall(code)))
            if matches:
                violations.append(
                    f"{relative}: hardcoded version constant gate(s) {matches} are forbidden in runtime/bootstrap; "
                    "derive version-varying capability/scope/target data from JSON tables or verification manifests"
                )
    return violations
