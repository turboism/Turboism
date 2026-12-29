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

ASSUMPTION_CALL_RE = re.compile(r"\b(?:Assumptions\.|assumeTrue\s*\(|assumeFalse\s*\()")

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
        "DeferredHookContributor",
        "StaticMethodHookContributor",
    }
)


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

            # Check every @HostAppLibArtifactTest has a non-blank reason.
            for match in HOST_APP_LIB_MARKER_RE.finditer(text):
                args = _extract_annotation_args(text, match.end())
                if not _has_non_blank_reason(args):
                    violations.append(
                        f"{rel_path}: @HostAppLibArtifactTest must specify a non-blank reason"
                    )

            if ASSUMPTION_CALL_RE.search(text) is None:
                continue
            if not any(marker in text for marker in CUBISM_JAR_ASSUMPTION_MARKERS):
                continue

            has_reviewed = "@ReviewedCubismArtifactTest" in text
            has_host_app_lib = "@HostAppLibArtifactTest" in text
            if not (has_reviewed or has_host_app_lib):
                violations.append(
                    f"{rel_path}: Cubism-JAR assumption test must declare "
                    '@ReviewedCubismArtifactTest or @HostAppLibArtifactTest(reason = "...")'
                )
    return violations


def _collect_type_refs(text: str) -> set[str]:
    refs: set[str] = set()
    for match in TYPE_TOKEN_RE.finditer(text):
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

    tagged_test_texts: list[str] = []
    for module in ("runtime", "bootstrap"):
        test_root = repo_root / module / "src/test/java"
        if test_root.is_dir():
            for java_file in sorted(test_root.rglob("*.java")):
                text = java_file.read_text(encoding="utf-8")
                if "@ReviewedCubismArtifactTest" in text:
                    tagged_test_texts.append(text)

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
        if not any(ref_pattern.search(test_text) for test_text in tagged_test_texts):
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

    print(
        "OK: reviewedCubismArtifactTest tag wiring, test classification, and HookContributor coverage verified."
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
