"""JDK-backed Javadoc scanner and module/subdomain/plugin grouping helpers."""

from __future__ import annotations

import os
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

from code_quality.common import (
    DOCLINT_RELAXATION_RE,
    JAVADOC_KIND_TO_RULE,
    JAVADOC_SCAN_RULES,
    PLUGIN_ROOT,
    PRODUCTION_ROOTS,
    RUNTIME_JAVADOC_NAMED_SUBDOMAINS,
    QualityToolError,
    java_sources,
)

JAVADOC_HELPER = Path(__file__).resolve().parents[1] / "java" / "JavadocPublicApiScan.java"
JAVADOC_HELPER_MAIN = "JavadocPublicApiScan"
JAVADOC_HELPER_TIMEOUT_SECONDS = 600
JAVADOC_COMPILE_TIMEOUT_SECONDS = 180


def _jdk_executable(home: Path, name: str) -> Path | None:
    """Resolves a JDK tool, accepting the Windows .exe suffix."""
    for filename in (name, f"{name}.exe"):
        candidate = home / "bin" / filename
        if candidate.is_file():
            return candidate
    return None


def _jdk_home() -> Path:
    """Resolves the JDK 17+ home used for the Javadoc scan; prefers the toolchain Gradle wires in."""
    for variable in ("TURBOISM_QUALITY_JAVA_HOME", "JAVA17_HOME", "JAVA_HOME"):
        candidate = os.environ.get(variable)
        if candidate and _jdk_executable(Path(candidate), "javac"):
            return Path(candidate)
    javac = shutil.which("javac")
    if javac:
        return Path(javac).resolve().parent.parent
    raise QualityToolError(
        "javadoc rule requires a JDK 17 toolchain with javac; set "
        "TURBOISM_QUALITY_JAVA_HOME or JAVA_HOME, or put javac on PATH"
    )


def _javadoc_findings(root: Path, sources: list[Path]) -> list[tuple[str, str, str, str]]:
    """Compiles the helper once, parses every source in one batch, returns (kind, name, path, line)."""
    home = _jdk_home()
    javac = _jdk_executable(home, "javac")
    java = _jdk_executable(home, "java")
    if javac is None:
        raise QualityToolError(
            f"javadoc rule requires a complete JDK; {home / 'bin' / 'javac'} is missing"
        )
    if java is None:
        raise QualityToolError(
            f"javadoc rule requires a complete JDK; {home / 'bin' / 'java'} is missing"
        )
    try:
        with tempfile.TemporaryDirectory(prefix="turboism-quality-javadoc-") as work:
            workdir = Path(work)
            classes = workdir / "classes"
            classes.mkdir()
            compile_result = subprocess.run(
                [
                    str(javac),
                    "--release",
                    "17",
                    "-encoding",
                    "UTF-8",
                    "-d",
                    str(classes),
                    str(JAVADOC_HELPER),
                ],
                capture_output=True,
                text=True,
                timeout=JAVADOC_COMPILE_TIMEOUT_SECONDS,
            )
            if compile_result.returncode != 0:
                raise QualityToolError(
                    f"javadoc helper failed to compile with {javac} "
                    f"(exit {compile_result.returncode}): "
                    f"{(compile_result.stderr or compile_result.stdout).strip()}"
                )
            listing = workdir / "sources.txt"
            listing.write_text(
                "".join(f"{source.relative_to(root).as_posix()}\t{source}\n" for source in sources),
                encoding="utf-8",
            )
            run = subprocess.run(
                [str(java), "-cp", str(classes), JAVADOC_HELPER_MAIN, str(listing)],
                capture_output=True,
                text=True,
                timeout=JAVADOC_HELPER_TIMEOUT_SECONDS,
            )
    except (OSError, subprocess.TimeoutExpired) as failure:
        raise QualityToolError(f"javadoc helper could not run: {failure}") from failure
    if run.returncode != 0:
        raise QualityToolError(
            f"javadoc scan failed (helper exit {run.returncode}): "
            f"{(run.stderr or run.stdout).strip()}"
        )
    findings = []
    for line in run.stdout.splitlines():
        fields = line.split("\t")
        if len(fields) != 5 or fields[0] != "FINDING":
            raise QualityToolError(f"javadoc helper produced unrecognised output: {line!r}")
        findings.append((fields[1], fields[2], fields[3], fields[4]))
    return findings


def _format_javadoc_finding(kind: str, name: str, display: str, line: str) -> str:
    if kind == "param":
        return f"missing @param tag for {name}: {display}:{line}"
    if kind == "return":
        return f"missing @return tag for {name}: {display}:{line}"
    if kind == "package-info":
        return f"undocumented package-info.java for {name}: {display}:{line}"
    return f"undocumented public {kind} {name}: {display}:{line}"


def _missing_package_info_findings(root: Path) -> list[str]:
    failures = []
    for relative in PRODUCTION_ROOTS + (PLUGIN_ROOT,):
        package_dirs = sorted(
            {
                source.parent
                for source in java_sources(root, relative)
                if source.name != "package-info.java"
            }
        )
        for package_dir in package_dirs:
            if not (package_dir / "package-info.java").is_file():
                display = package_dir.relative_to(root).as_posix()
                failures.append(f"missing package-info.java: {display}")
    return failures


def _scan_javadoc_buckets(
    root: Path,
    *,
    include_package_info: bool,
) -> dict[str, list[str]]:
    buckets: dict[str, list[str]] = {rule: [] for rule in JAVADOC_SCAN_RULES}
    sources = [
        source
        for relative in PRODUCTION_ROOTS + (PLUGIN_ROOT,)
        for source in java_sources(root, relative)
        if source.name != "package-info.java"
    ]
    if include_package_info:
        sources.extend(
            source
            for relative in PRODUCTION_ROOTS + (PLUGIN_ROOT,)
            for source in java_sources(root, relative)
            if source.name == "package-info.java"
        )
        buckets["javadoc-packages"].extend(_missing_package_info_findings(root))
    for kind, name, display, line in _javadoc_findings(root, sources):
        rule = JAVADOC_KIND_TO_RULE.get(kind)
        if rule is None:
            raise QualityToolError(f"javadoc helper produced unknown finding kind: {kind!r}")
        buckets[rule].append(_format_javadoc_finding(kind, name, display, line))
    return buckets


def check_javadoc(root: Path) -> list[str]:
    return _scan_javadoc_buckets(root, include_package_info=False)["javadoc"]


def check_javadoc_constructors(root: Path) -> list[str]:
    return _scan_javadoc_buckets(root, include_package_info=False)["javadoc-constructors"]


def check_javadoc_members(root: Path) -> list[str]:
    return _scan_javadoc_buckets(root, include_package_info=False)["javadoc-members"]


def check_javadoc_tags(root: Path) -> list[str]:
    return _scan_javadoc_buckets(root, include_package_info=False)["javadoc-tags"]


def check_javadoc_packages(root: Path) -> list[str]:
    return _scan_javadoc_buckets(root, include_package_info=True)["javadoc-packages"]


def _javadoc_module_for_finding(finding: str) -> str:
    """Classify a formatted Javadoc finding into its owning module ratchet bucket."""
    path_part = finding.rsplit(": ", 1)[-1]
    if path_part.startswith("sdk/"):
        return "sdk"
    if path_part.startswith("core/"):
        return "core"
    if path_part.startswith("bootstrap/"):
        return "bootstrap"
    if path_part.startswith("runtime/"):
        return "runtime"
    if path_part.startswith("plugins/"):
        return "plugins"
    if path_part.startswith("scripts/"):
        return "scripts"
    return path_part.split("/", 1)[0]


def _javadoc_runtime_subdomain_for_finding(finding: str) -> str:
    """Classify a formatted :runtime Javadoc finding into its top-level package subdomain bucket."""
    path_part = finding.rsplit(": ", 1)[-1].split(":", 1)[0]
    parts = path_part.split("/")
    if "dev" in parts and "turboism" in parts:
        idx = parts.index("turboism")
        if idx + 1 < len(parts) and not parts[idx + 1].endswith(".java"):
            candidate = parts[idx + 1]
            if candidate in RUNTIME_JAVADOC_NAMED_SUBDOMAINS:
                return candidate
    return "other"


def _javadoc_plugin_for_finding(finding: str) -> str:
    """Classify a formatted plugin Javadoc finding into its owning plugin or shared-library key."""
    path_part = finding.rsplit(": ", 1)[-1].split(":", 1)[0]
    parts = path_part.split("/")
    if len(parts) >= 3 and parts[0] == PLUGIN_ROOT and parts[1] == "shared":
        return f"shared/{parts[2]}"
    if len(parts) >= 2 and parts[0] == PLUGIN_ROOT:
        return parts[1]
    return "other"


def _find_relaxed_doclint_groups(build_file: Path) -> str | None:
    """Returns the non-'all' doclintGroups value set in a build.gradle.kts file, or None."""
    if not build_file.is_file():
        return None
    text = build_file.read_text(encoding="utf-8")
    for line in text.splitlines():
        code = line.split("//", 1)[0]
        match = DOCLINT_RELAXATION_RE.search(code)
        if match and match.group(1).strip() != "all":
            return match.group(1).strip()
    return None


def _check_stale_doclint_relaxations(
    root: Path,
    runtime_subdomain_overrides: dict[str, dict[str, int]],
    plugin_overrides: dict[str, dict[str, int]],
) -> list[str]:
    """Fail closed if :runtime or any plugin keeps a doclint relaxation after depth backlog hits 0."""
    facade = None
    for mod_name in (
        "scripts.test.check_code_quality",
        "check_code_quality",
        "check_code_quality_under_test",
        "__main__",
    ):
        mod = sys.modules.get(mod_name)
        if mod is not None and hasattr(mod, "RATCHET_RUNTIME_SUBDOMAIN_MAPS"):
            facade = mod
            break
    if facade is None:
        import check_code_quality as facade
    RATCHET_RUNTIME_SUBDOMAIN_MAPS = facade.RATCHET_RUNTIME_SUBDOMAIN_MAPS
    RATCHET_PLUGIN_MAPS = facade.RATCHET_PLUGIN_MAPS
    failures: list[str] = []
    depth_rules = ("javadoc-constructors", "javadoc-members", "javadoc-tags")

    runtime_total = sum(
        sum(runtime_subdomain_overrides.get(rule, RATCHET_RUNTIME_SUBDOMAIN_MAPS[rule][1]).values())
        for rule in depth_rules
    )
    if runtime_total == 0:
        relaxed = _find_relaxed_doclint_groups(root / "runtime/build.gradle.kts")
        if relaxed is not None:
            failures.append(
                f":runtime Javadoc depth backlogs have all reached 0, but "
                f"runtime/build.gradle.kts still sets doclintGroups.set({relaxed!r}); "
                "delete the transitional turboismJavadoc block so :runtime inherits "
                "-Xdoclint:all -Xwerror"
            )

    plugins_dir = root / PLUGIN_ROOT
    if plugins_dir.is_dir():
        for build_file in sorted(plugins_dir.rglob("build.gradle.kts")):
            rel_parent = build_file.parent.relative_to(plugins_dir).as_posix()
            if rel_parent in (".", "shared"):
                continue
            plugin_total = sum(
                plugin_overrides.get(rule, RATCHET_PLUGIN_MAPS[rule][1]).get(rel_parent, 0)
                for rule in depth_rules
            )
            if plugin_total == 0:
                relaxed = _find_relaxed_doclint_groups(build_file)
                if relaxed is not None:
                    rel_file = build_file.relative_to(root).as_posix()
                    failures.append(
                        f"plugins/{rel_parent} Javadoc depth backlogs have all reached 0, but "
                        f"{rel_file} still sets doclintGroups.set({relaxed!r}); "
                        "delete the transitional turboismJavadoc block so it inherits "
                        "-Xdoclint:all -Xwerror"
                    )
    return failures
