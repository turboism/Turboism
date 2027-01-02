"""Static architecture guard ensuring Swing top-level window tests carry @SwingUiTest."""

from __future__ import annotations

import re
from pathlib import Path

from turboism_dev.java_source import (
    strip_java_comments,
    strip_java_comments_and_strings,
)

JUNIT_TEST_ANNOTATION_PATTERN = re.compile(
    r"@(?:Test|ParameterizedTest|RepeatedTest|TestFactory|TestTemplate)\b"
)

TOP_LEVEL_WINDOW_USAGE_PATTERN = re.compile(
    r"(?:"
    r"\bnew\s+(?:javax\.swing\.)?(?:JFrame|JDialog|JWindow)\s*\("
    r"|\bnew\s+(?:java\.awt\.)?(?:Frame|Dialog|Window)\s*\("
    r"|\bextends\s+(?:javax\.swing\.)?(?:JFrame|JDialog|JWindow)\b"
    r"|\bStartupLoadingWindow\.open\w*\s*\("
    r"|\bCoreDialogs\.(?:create|createFrame|show)\s*\("
    r"|\bTurboismWindowFactory\.\w+\s*\("
    r"|\bJOptionPane\.show\w*\s*\("
    r")"
)

SWING_UI_TEST_ANNOTATION_PATTERN = re.compile(
    r"@(?:dev\.turboism\.test\.ui\.)?SwingUiTest\b"
)

SWING_UI_TAG_ANNOTATION_PATTERN = re.compile(r'@(?:\w+\.)*Tag\s*\(\s*"swing-ui"\s*\)')

SDK_TEST_PREFIX = "sdk/src/test/java/"

TEST_TREE_GLOBS = (
    "runtime/src/test/java",
    "bootstrap/src/test/java",
    "sdk/src/test/java",
)


def _iter_test_java_files(root: Path) -> list[Path]:
    """Return sorted Java test files across all modules in the repository."""
    files: set[Path] = set()
    for rel_dir in TEST_TREE_GLOBS:
        base = root / rel_dir
        if base.is_dir():
            files.update(base.rglob("*.java"))
    for container in ("core", "testing", "plugins"):
        container_dir = root / container
        if not container_dir.is_dir():
            continue
        for test_java_dir in container_dir.rglob("src/test/java"):
            if test_java_dir.is_dir():
                files.update(test_java_dir.rglob("*.java"))
    return sorted(files)


def check_swing_ui_test_guard(root: Path) -> list[str]:
    """Reject JUnit test classes that create or show top-level Swing windows without @SwingUiTest."""
    findings: list[str] = []
    for path in _iter_test_java_files(root):
        rel_path = path.relative_to(root).as_posix()
        source = path.read_text(encoding="utf-8")
        stripped = strip_java_comments_and_strings(source)
        if not JUNIT_TEST_ANNOTATION_PATTERN.search(stripped):
            continue
        if not TOP_LEVEL_WINDOW_USAGE_PATTERN.search(stripped):
            continue
        if SWING_UI_TEST_ANNOTATION_PATTERN.search(stripped):
            continue
        if rel_path.startswith(SDK_TEST_PREFIX):
            comment_stripped = strip_java_comments(source)
            if SWING_UI_TAG_ANNOTATION_PATTERN.search(comment_stripped):
                continue
            findings.append(
                'missing @Tag("swing-ui") on SDK Swing UI test '
                f"(instantiates or shows top-level window): {rel_path}"
            )
            continue
        findings.append(
            "missing @SwingUiTest on Swing UI test "
            f"(instantiates or shows top-level window): {rel_path}"
        )
    return findings
