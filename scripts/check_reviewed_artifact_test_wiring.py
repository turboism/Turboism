#!/usr/bin/env python3
"""Offline static audit gate for 21-JAR reviewed Cubism artifact test wiring.

Enforces three structural invariants without requiring licensed Cubism JARs:
1. Both :runtime and :bootstrap `reviewedCubismArtifactTest` Gradle tasks use
   JUnit 5 tag discovery (`includeTags("reviewed-21jar")`) and contain zero
   manual `includeTestsMatching` whitelist entries.
2. Every Cubism-JAR `Assumptions`-guarded test class in `runtime/src/test/java`
   and `bootstrap/src/test/java` explicitly classifies itself with either
   `@ReviewedCubismArtifactTest` or `@HostAppLibArtifactTest(reason = "...")`
   with a non-blank reason.
3. Every concrete `HookContributor` in `bootstrap/src/main/java` has direct or
   1-hop `@ReviewedCubismArtifactTest` coverage, or is grandfathered in the
   monotonic shrinking baseline `compatibility/cubism/hook-contributor-21jar-baseline.json`.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from turboism_dev.java_source import strip_java_comments_and_strings

CUBISM_JAR_ASSUMPTION_MARKERS: tuple[str, ...] = (
    "TURBOISM_CUBISM_REF",
    "cubism-host-artifacts",
    "ReviewedCubismArtifactRoots",
    "ReviewedCubismArtifactTestPaths",
    "Live2D_Cubism",
    "cubismEditorJar",
    "cubism5305Jar",
    "cubism5302Jar",
    "cubismHostJar",
    "TURBOISM_UNIFORM_HOST_JAR",
    "cubism-5.2-exact",
    "cubism-5.3-exact",
    "cubism-reference",
    "app/lib",
    "LEGACY_EVIDENCE",
    "TURBOISM_LEGACY_CUBISM_REF",
    "TURBOISM_EXACT_ARTIFACTS",
    "cubismCoreJar",
)

ASSUMPTION_CALL_RE = re.compile(
    r"\b(?:Assumptions\.|assumeTrue\s*\(|assumeFalse\s*\(|assumingThat\s*\()"
)
TEST_ANNOTATION_RE = re.compile(
    r"@(?:Test|ParameterizedTest|RepeatedTest|TestFactory|TestTemplate)\b"
)
LIFECYCLE_ANNOTATION_RE = re.compile(r"@(?:BeforeAll|BeforeEach)\b")
CALLED_IDENT_RE = re.compile(r"\b([A-Za-z_][A-Za-z0-9_]*)\s*\(")
METHOD_NAME_BEFORE_PAREN_RE = re.compile(r"\b([A-Za-z_][A-Za-z0-9_]*)\s*\(")
CONTROL_KEYWORDS: frozenset[str] = frozenset(
    {
        "if",
        "for",
        "while",
        "switch",
        "catch",
        "synchronized",
        "try",
        "else",
        "return",
        "throw",
        "new",
    }
)

HOST_APP_LIB_MARKER_RE = re.compile(r"@HostAppLibArtifactTest\b")

REASON_START_RE = re.compile(r"\breason\s*=\s*")

JAVA_STRING_LITERAL_RE = re.compile(r'"((?:\\.|[^"\\])*)"')

CONCRETE_CONTRIBUTOR_RE = re.compile(
    r"\b(?:implements|extends)\b[^{]*\b[A-Za-z0-9_]*HookContributor\b"
)

TYPE_TOKEN_RE = re.compile(r"\b([A-Z][A-Za-z0-9_]+)\b")

REF_SUFFIXES: tuple[str, ...] = (
    "Contributor",
    "Installer",
    "Transformer",
    "Profile",
    "Patcher",
    "Hook",
    "Weaving",
    "VerificationManifest",
)

EXCLUDED_TYPE_NAMES: frozenset[str] = frozenset(
    {
        "HookContributor",
        "HookInstaller",
        "ClassFileTransformer",
        "VerificationManifest",
        "AbstractHookContributor",
        "AbstractAccelerationHookContributor",
        "DeferredHookContributor",
        "StaticMethodHookContributor",
        "Transformer",
        "PremainTransformerInstaller",
        "StartupSuppressionInstaller",
    }
)

REVIEWED_ARTIFACT_MARKER_RE = re.compile(r"@ReviewedCubismArtifactTest\b")
TYPE_DECLARATION_RE = re.compile(r"\b(?:class|interface|record|enum)\b")

# Tests tagged @ReviewedCubismArtifactTest that only inspect a single-JAR admission
# sample (e.g., turboism.test.cubismEditorJar) rather than 21-JAR bytecode weaving.
EXCLUDED_COVERAGE_TEST_FILES: frozenset[str] = frozenset(
    {
        "bootstrap/src/test/java/dev/turboism/bootstrap/RepackedHostHookAdmissionTest.java",
    }
)


def _strip_java_imports(text: str) -> str:
    """Remove Java import statements so imported names cannot trigger false matches."""
    return re.sub(r"^\s*import\s+[^;]+;\s*$", "", text, flags=re.MULTILINE)


def _sanitize_java_source(text: str) -> str:
    """Strip comments, string/char literals, and import statements from Java source."""
    return _strip_java_imports(strip_java_comments_and_strings(text))


def _find_annotated_declaration_open_brace(cleaned: str, start_idx: int) -> int | None:
    """Find the opening '{' of the class or method declaration following an annotation."""
    paren_depth = 0
    idx = start_idx
    length = len(cleaned)
    while idx < length:
        ch = cleaned[idx]
        if ch == "(":
            paren_depth += 1
        elif ch == ")":
            paren_depth = max(0, paren_depth - 1)
        elif paren_depth == 0:
            if ch == "{":
                return idx
            if ch in (";", "}"):
                return None
        idx += 1
    return None


def _extract_brace_block(text: str, open_brace_idx: int) -> str:
    """Extract a balanced brace block starting at open_brace_idx."""
    depth = 1
    idx = open_brace_idx + 1
    length = len(text)
    while idx < length and depth > 0:
        ch = text[idx]
        if ch == "{":
            depth += 1
        elif ch == "}":
            depth -= 1
        idx += 1
    return text[open_brace_idx:idx]


def _strip_parenthesized_groups(text: str) -> str:
    """Remove parenthesized argument lists from a sanitized declaration header."""
    out: list[str] = []
    depth = 0
    for ch in text:
        if ch == "(":
            depth += 1
        elif ch == ")":
            depth = max(0, depth - 1)
        elif depth == 0:
            out.append(ch)
    return "".join(out)


def _has_class_level_annotation(cleaned: str, marker_re: re.Pattern[str]) -> bool:
    """Return True when marker_re annotates a type declaration (class/record/enum/interface)."""
    for match in marker_re.finditer(cleaned):
        open_brace = _find_annotated_declaration_open_brace(cleaned, match.end())
        if open_brace is None:
            continue
        header = _strip_parenthesized_groups(cleaned[match.end() : open_brace])
        if TYPE_DECLARATION_RE.search(header) is not None:
            return True
    return False


def _extract_reviewed_test_scopes(cleaned: str) -> list[str]:
    """Extract lexically sanitized declaration scopes annotated with @ReviewedCubismArtifactTest."""
    scopes: list[str] = []
    for match in REVIEWED_ARTIFACT_MARKER_RE.finditer(cleaned):
        open_brace = _find_annotated_declaration_open_brace(cleaned, match.end())
        if open_brace is None:
            continue
        header = cleaned[match.end() : open_brace]
        block = _extract_brace_block(cleaned, open_brace)
        scopes.append(header + block)
    return scopes


def _extract_gradle_task_block(build_text: str, task_name: str) -> str | None:
    patterns = (
        re.compile(
            rf"\bval\s+{re.escape(task_name)}\s+by\s+tasks\.registering\(\s*Test::class\s*\)\s*\{{"
        ),
        re.compile(rf'tasks\.register<Test>\(\s*"{re.escape(task_name)}"\s*\)\s*\{{'),
        re.compile(rf'tasks\.register\(\s*"{re.escape(task_name)}"\s*,\s*Test::class\s*\)\s*\{{'),
    )
    match: re.Match[str] | None = None
    for pattern in patterns:
        match = pattern.search(build_text)
        if match is not None:
            break
    if match is None:
        return None
    depth = 1
    idx = match.end()
    while idx < len(build_text) and depth > 0:
        ch = build_text[idx]
        if ch == "{":
            depth += 1
        elif ch == "}":
            depth -= 1
        idx += 1
    return build_text[match.start() : idx]


def _extract_annotation_args(text: str, start_idx: int) -> str | None:
    idx = start_idx
    while idx < len(text) and text[idx].isspace():
        idx += 1
    if idx >= len(text) or text[idx] != "(":
        return None
    depth = 1
    idx += 1
    arg_start = idx
    in_string = False
    escaped = False
    while idx < len(text) and depth > 0:
        ch = text[idx]
        if in_string:
            if escaped:
                escaped = False
            elif ch == "\\":
                escaped = True
            elif ch == '"':
                in_string = False
        else:
            if ch == '"':
                in_string = True
            elif ch == "(":
                depth += 1
            elif ch == ")":
                depth -= 1
        idx += 1
    if depth != 0:
        return None
    return text[arg_start : idx - 1]


def _has_non_blank_reason(args: str | None) -> bool:
    if args is None:
        return False
    reason_match = REASON_START_RE.search(args)
    if reason_match is None:
        return False
    tail = args[reason_match.end() :]
    literals = JAVA_STRING_LITERAL_RE.findall(tail)
    return bool("".join(literals).strip())


def check_gradle_tag_discovery(repo_root: Path) -> list[str]:
    """Verify :runtime and :bootstrap reviewedCubismArtifactTest use tag discovery."""
    violations: list[str] = []
    for rel_path in ("runtime/build.gradle.kts", "bootstrap/build.gradle.kts"):
        build_file = repo_root / rel_path
        if not build_file.is_file():
            violations.append(f"Missing Gradle build script: {rel_path}")
            continue
        text = build_file.read_text(encoding="utf-8")
        block = _extract_gradle_task_block(text, "reviewedCubismArtifactTest")
        if block is None:
            violations.append(
                f'{rel_path}: missing tasks.register<Test>("reviewedCubismArtifactTest") block'
            )
            continue
        if 'includeTags("reviewed-21jar")' not in block:
            violations.append(
                f'{rel_path}: reviewedCubismArtifactTest must call includeTags("reviewed-21jar")'
            )
        if "includeTestsMatching" in block:
            violations.append(
                f"{rel_path}: reviewedCubismArtifactTest must not contain manual includeTestsMatching entries"
            )
    return violations


def summarize_test_classification(repo_root: Path) -> dict[str, list[str]]:
    """Summarize Cubism artifact test classification into reviewed, mixed, and host-app-lib buckets."""
    summary: dict[str, list[str]] = {
        "reviewed_only": [],
        "method_level_mixed": [],
        "class_level_host_app_lib": [],
        "method_level_host_app_lib": [],
    }
    for module in ("runtime", "bootstrap"):
        test_root = repo_root / module / "src/test/java"
        if not test_root.is_dir():
            continue
        for java_file in sorted(test_root.rglob("*Test.java")):
            rel_path = java_file.relative_to(repo_root).as_posix()
            cleaned = _sanitize_java_source(java_file.read_text(encoding="utf-8"))
            has_reviewed = REVIEWED_ARTIFACT_MARKER_RE.search(cleaned) is not None
            has_host_app_lib = HOST_APP_LIB_MARKER_RE.search(cleaned) is not None
            if not (has_reviewed or has_host_app_lib):
                continue
            class_level_host = _has_class_level_annotation(cleaned, HOST_APP_LIB_MARKER_RE)
            if has_reviewed and has_host_app_lib and not class_level_host:
                summary["method_level_mixed"].append(rel_path)
            elif has_reviewed and not has_host_app_lib:
                summary["reviewed_only"].append(rel_path)
            elif class_level_host:
                summary["class_level_host_app_lib"].append(rel_path)
            else:
                summary["method_level_host_app_lib"].append(rel_path)
    return summary


def _find_trapped_pure_test_methods(cleaned: str) -> list[str]:
    """Return JUnit test method names in a class-level @HostAppLibArtifactTest file
    that do not transitively invoke any JUnit Assumptions guard.

    If a @BeforeAll or @BeforeEach lifecycle method transitively invokes an Assumptions
    guard, every test method in the class is assumption-guarded and no methods are trapped.
    """
    type_match = TYPE_DECLARATION_RE.search(cleaned)
    if type_match is None:
        return []
    class_open = cleaned.find("{", type_match.end())
    if class_open == -1:
        return []
    raw_class_block = _extract_brace_block(cleaned, class_open)
    if len(raw_class_block) < 2:
        return []
    class_body = raw_class_block[1:-1]

    method_bodies: dict[str, list[str]] = {}
    test_methods: list[str] = []
    lifecycle_methods: list[str] = []

    depth = 0
    paren_depth = 0
    stmt_start = 0
    idx = 0
    length = len(class_body)
    while idx < length:
        ch = class_body[idx]
        if ch == "(":
            paren_depth += 1
        elif ch == ")":
            paren_depth = max(0, paren_depth - 1)
        elif ch == "{":
            if depth == 0 and paren_depth == 0:
                header = class_body[stmt_start:idx]
                body = _extract_brace_block(class_body, idx)
                end_idx = idx + len(body)
                if TYPE_DECLARATION_RE.search(header) is None:
                    name_match = _extract_method_name_from_header(header)
                    if name_match is not None:
                        method_bodies.setdefault(name_match, []).append(body)
                        if TEST_ANNOTATION_RE.search(header) is not None:
                            test_methods.append(name_match)
                        if LIFECYCLE_ANNOTATION_RE.search(header) is not None:
                            lifecycle_methods.append(name_match)
                idx = end_idx
                stmt_start = end_idx
                continue
            depth += 1
        elif ch == "}":
            if depth > 0:
                depth -= 1
            if depth == 0:
                stmt_start = idx + 1
        elif ch == ";" and depth == 0 and paren_depth == 0:
            stmt_start = idx + 1
        idx += 1

    if not test_methods:
        return []

    calls_by_method: dict[str, set[str]] = {}
    assumption_methods: set[str] = set()
    for name, bodies in method_bodies.items():
        combined = "\n".join(bodies)
        if ASSUMPTION_CALL_RE.search(combined) is not None:
            assumption_methods.add(name)
        calls_by_method[name] = set(CALLED_IDENT_RE.findall(combined))

    changed = True
    while changed:
        changed = False
        for name, callees in calls_by_method.items():
            if name not in assumption_methods and (callees & assumption_methods):
                assumption_methods.add(name)
                changed = True

    if any(name in assumption_methods for name in lifecycle_methods):
        return []

    trapped: list[str] = []
    seen: set[str] = set()
    for name in test_methods:
        if name not in assumption_methods and name not in seen:
            trapped.append(name)
            seen.add(name)
    return trapped


def _extract_method_name_from_header(header: str) -> str | None:
    """Extract the method identifier from a class-member declaration header before '{'."""
    # Strip leading annotations (which may contain parenthesized arguments).
    idx = 0
    length = len(header)
    while idx < length:
        while idx < length and header[idx].isspace():
            idx += 1
        if idx >= length or header[idx] != "@":
            break
        idx += 1
        while idx < length and (header[idx].isalnum() or header[idx] in "._$"):
            idx += 1
        while idx < length and header[idx].isspace():
            idx += 1
        if idx < length and header[idx] == "(":
            depth = 1
            idx += 1
            while idx < length and depth > 0:
                if header[idx] == "(":
                    depth += 1
                elif header[idx] == ")":
                    depth -= 1
                idx += 1
    sig = header[idx:]
    match = METHOD_NAME_BEFORE_PAREN_RE.search(sig)
    if match is None:
        return None
    name = match.group(1)
    if name in CONTROL_KEYWORDS:
        return None
    return name


def check_test_classification(repo_root: Path) -> list[str]:
    """Verify every Cubism-JAR assumption test is classified and every reason is non-blank."""
    violations: list[str] = []
    for module in ("runtime", "bootstrap"):
        test_root = repo_root / module / "src/test/java"
        if not test_root.is_dir():
            continue
        for java_file in sorted(test_root.rglob("*Test.java")):
            rel_path = java_file.relative_to(repo_root).as_posix()
            text = java_file.read_text(encoding="utf-8")
            cleaned = _sanitize_java_source(text)

            # Check every @HostAppLibArtifactTest has a non-blank reason.
            for match in HOST_APP_LIB_MARKER_RE.finditer(text):
                args = _extract_annotation_args(text, match.end())
                if not _has_non_blank_reason(args):
                    violations.append(
                        f"{rel_path}: @HostAppLibArtifactTest must specify a non-blank reason"
                    )

            has_reviewed = REVIEWED_ARTIFACT_MARKER_RE.search(cleaned) is not None
            has_host_app_lib = HOST_APP_LIB_MARKER_RE.search(cleaned) is not None
            class_level_host = has_host_app_lib and _has_class_level_annotation(
                cleaned, HOST_APP_LIB_MARKER_RE
            )
            if has_reviewed and class_level_host:
                violations.append(
                    f"{rel_path}: class-level @HostAppLibArtifactTest must not be combined "
                    "with @ReviewedCubismArtifactTest; move @HostAppLibArtifactTest to "
                    "individual app/lib-dependent methods."
                )
            elif class_level_host:
                trapped = _find_trapped_pure_test_methods(cleaned)
                if trapped:
                    preview = ", ".join(trapped[:5])
                    suffix = f" (+{len(trapped) - 5} more)" if len(trapped) > 5 else ""
                    violations.append(
                        f"{rel_path}: class-level @HostAppLibArtifactTest traps "
                        f"{len(trapped)} pure @Test method(s) without Assumptions guards "
                        f"({preview}{suffix}); move @HostAppLibArtifactTest to individual "
                        "host-dependent test methods."
                    )

            if ASSUMPTION_CALL_RE.search(text) is None:
                continue
            if not any(marker in text for marker in CUBISM_JAR_ASSUMPTION_MARKERS):
                continue

            if not (has_reviewed or has_host_app_lib):
                violations.append(
                    f"{rel_path}: Cubism-JAR assumption test must declare "
                    '@ReviewedCubismArtifactTest or @HostAppLibArtifactTest(reason = "...")'
                )
    return violations


def _collect_type_refs(text: str) -> set[str]:
    cleaned = _sanitize_java_source(text)
    refs: set[str] = set()
    for match in TYPE_TOKEN_RE.finditer(cleaned):
        name = match.group(1)
        if name not in EXCLUDED_TYPE_NAMES and name.endswith(REF_SUFFIXES):
            refs.add(name)
    return refs


def check_hook_contributor_coverage(repo_root: Path) -> list[str]:
    """Verify concrete HookContributors have @ReviewedCubismArtifactTest coverage or baseline entry."""
    violations: list[str] = []
    bootstrap_main = repo_root / "bootstrap/src/main/java"
    if not bootstrap_main.is_dir():
        return violations

    baseline_path = repo_root / "compatibility/cubism/hook-contributor-21jar-baseline.json"
    if not baseline_path.is_file():
        return [
            "Missing HookContributor 21-JAR baseline: "
            "compatibility/cubism/hook-contributor-21jar-baseline.json"
        ]

    baseline_data = json.loads(baseline_path.read_text(encoding="utf-8"))
    baseline_raw = baseline_data.get("uncoveredHookContributors", [])
    if not isinstance(baseline_raw, list) or not all(
        isinstance(item, str) for item in baseline_raw
    ):
        return [
            "compatibility/cubism/hook-contributor-21jar-baseline.json: "
            "uncoveredHookContributors must be a list of strings"
        ]
    baseline_set = set(baseline_raw)

    all_main_by_name: dict[str, Path] = {}
    for module in ("bootstrap", "runtime"):
        main_root = repo_root / module / "src/main/java"
        if main_root.is_dir():
            for java_file in main_root.rglob("*.java"):
                all_main_by_name[java_file.stem] = java_file

    tagged_test_scopes: list[str] = []
    for module in ("runtime", "bootstrap"):
        test_root = repo_root / module / "src/test/java"
        if test_root.is_dir():
            for java_file in sorted(test_root.rglob("*.java")):
                rel_path = java_file.relative_to(repo_root).as_posix()
                if rel_path in EXCLUDED_COVERAGE_TEST_FILES:
                    continue
                text = java_file.read_text(encoding="utf-8")
                if "@ReviewedCubismArtifactTest" not in text:
                    continue
                cleaned = _sanitize_java_source(text)
                tagged_test_scopes.extend(_extract_reviewed_test_scopes(cleaned))

    uncovered_contributors: set[str] = set()
    all_concrete_contributors: set[str] = set()

    for java_file in sorted(bootstrap_main.rglob("*.java")):
        text = java_file.read_text(encoding="utf-8")
        cls_name = java_file.stem
        if CONCRETE_CONTRIBUTOR_RE.search(text) is None:
            continue
        if re.search(rf"\b(?:abstract\s+class|interface)\s+{re.escape(cls_name)}\b", text):
            continue

        all_concrete_contributors.add(cls_name)
        refs = {cls_name} | _collect_type_refs(text)
        for ref in list(refs):
            ref_path = all_main_by_name.get(ref)
            if ref_path is not None and ref.endswith(("Installer", "Hook", "Factory")):
                refs |= _collect_type_refs(ref_path.read_text(encoding="utf-8"))

        stem = cls_name.removesuffix("HookContributor").removesuffix("Contributor")
        if len(stem) >= 6:
            refs.update(
                {
                    f"{stem}Transformer",
                    f"{stem}HookTransformer",
                    f"{stem}Installer",
                    f"{stem}HookInstaller",
                }
            )

        ref_pattern = re.compile(r"\b(?:" + "|".join(re.escape(r) for r in sorted(refs)) + r")\b")
        if not any(ref_pattern.search(scope) for scope in tagged_test_scopes):
            uncovered_contributors.add(cls_name)

    new_uncovered = sorted(uncovered_contributors - baseline_set)
    for name in new_uncovered:
        violations.append(
            f"HookContributor '{name}' has no @ReviewedCubismArtifactTest coverage. "
            "Add a real 21-JAR static bytecode verification test tagged with @ReviewedCubismArtifactTest."
        )

    stale_baseline = sorted(baseline_set - uncovered_contributors)
    for name in stale_baseline:
        reason = (
            "is now covered by @ReviewedCubismArtifactTest"
            if name in all_concrete_contributors
            else "no longer exists as a concrete HookContributor"
        )
        violations.append(
            f"compatibility/cubism/hook-contributor-21jar-baseline.json: stale entry '{name}' ({reason}); "
            "remove it to keep the baseline shrinking."
        )

    return violations


def run_audit(repo_root: Path) -> list[str]:
    """Run all offline reviewed-artifact test wiring checks and return violations."""
    violations: list[str] = []
    violations.extend(check_gradle_tag_discovery(repo_root))
    violations.extend(check_test_classification(repo_root))
    violations.extend(check_hook_contributor_coverage(repo_root))
    return violations


def main(argv: list[str] | None = None) -> int:
    """Run the offline reviewed-artifact test wiring audit CLI."""
    parser = argparse.ArgumentParser(
        description="Audit JUnit 5 tag-based 21-JAR reviewed Cubism artifact test wiring."
    )
    parser.add_argument(
        "repo_root",
        nargs="?",
        default=".",
        help="Path to the repository root (defaults to current working directory).",
    )
    args = parser.parse_args(argv)
    repo_root = Path(args.repo_root).resolve()

    violations = run_audit(repo_root)
    if violations:
        print(
            f"FAIL: checkReviewedArtifactTestWiring found {len(violations)} violation(s):",
            file=sys.stderr,
        )
        for violation in violations:
            print(f"  - {violation}", file=sys.stderr)
        return 1

    summary = summarize_test_classification(repo_root)
    print(
        "OK: reviewedCubismArtifactTest tag wiring, test classification, and HookContributor coverage verified."
    )
    print(
        "Classification summary: "
        f"{len(summary['reviewed_only'])} reviewed-only, "
        f"{len(summary['method_level_mixed'])} method-level mixed, "
        f"{len(summary['class_level_host_app_lib'])} class-level @HostAppLibArtifactTest "
        "(prefer method-level annotations when pure static 21-JAR checks can be split out), "
        f"{len(summary['method_level_host_app_lib'])} method-level @HostAppLibArtifactTest."
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
