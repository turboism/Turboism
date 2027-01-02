"""Shared constants, source discovery, and error types for code-quality gates."""

from __future__ import annotations

import json
import re
from pathlib import Path

PRODUCTION_ROOTS = (
    "sdk/src/main/java",
    "runtime/src/main/java",
    # Build-time review tooling compiled in :runtime but excluded from the runtime JAR. It is
    # production source for the CLI lanes, so it keeps Javadoc and naming coverage.
    "runtime/src/tooling/java",
    "bootstrap/src/main/java",
    "core/contract/src/main/java",
    "core/io/src/main/java",
    "core/persistence/src/main/java",
    "core/compatibility-policy/src/main/java",
    "core/event-processor/src/main/java",
    # Generated verification manifests/contracts are authored as templates here;
    # scanning them keeps Javadoc and naming coverage on the production source
    # of truth instead of the byte-identical build output.
    "scripts/verification-sources/templates",
)
PLUGIN_ROOT = "plugins"
VALIDATION_ROOT = "validation"
VALIDATION_GUARDRAIL_ALLOWLIST_PATH = "scripts/test/validation-guardrail-allowlist.json"

SOURCE_SCAN_ROOTS = PRODUCTION_ROOTS + (
    PLUGIN_ROOT,
    "runtime/src/test/java",
    # Runtime test fixtures (`dev.turboism.testkit`) are consumed by :testing:integration-tests
    # tests too, so they carry the same rules as the test trees they serve.
    "runtime/src/testFixtures/java",
    "core/io/src/test/java",
    "core/persistence/src/test/java",
    "core/compatibility-policy/src/test/java",
    "bootstrap/src/test/java",
    "testing/integration-tests/src/test/java",
)

RETIRED_ASSET_TOKENS = ("m14", "m15")
ASSET_ROOT = "compatibility/cubism"

# Synchronous EDT dispatch is centralized in EdtDispatch (and exposed to plugins via
# UiScheduler.callOnUiThread / runUiTeardown) so interrupt/timeout abandonment is provable.
# The unqualified token is banned in runtime and plugin production sources (after stripping
# comments and string/char literals) outside the dispatcher itself; invokeLater posts do not
# block and stay legal.
EDT_DISPATCH_SCAN_ROOT = "runtime/src/main/java"
EDT_DISPATCH_EXEMPT = "runtime/src/main/java/dev/turboism/ui/host/EdtDispatch.java"
EDT_DISPATCH_TOKEN = re.compile(r"\binvokeAndWait\b")

# A Cubism version fused into a type name appears as a digit run shaped like the governed
# versions: "52"/"53" encode major.minor and may be followed by a one- or two-digit patch
# ("520", "5203", "5302", "5303"). Runs of other shapes are not version claims and stay
# legal: non-52/53 minors (v55, Moc500, Sha256), digit runs longer than four digits
# (Manifest52030Overflow), and runs not starting with 5 (Point2, M12ReadSnapshotSource).
# A bare "52"/"53" still counts even at the end of a name -- it is the exact major.minor
# shape, so a Vector53-style suffix remains flagged by design.
CUBISM_VERSION_TOKEN = re.compile(r"(?<!\d)5[23]\d{0,2}(?!\d)")

# Type declarations are matched after stripping comments and string/char literals so only
# real class/interface/enum/record names count (mirrors the Gradle-side stripping rules).
JAVA_TYPE_DECLARATION = re.compile(
    r"\b(?:class|interface|enum|record|@interface)\s+([A-Za-z_$][\w$]*)"
)


ALL_RULES = (
    "javadoc",
    "javadoc-constructors",
    "javadoc-members",
    "javadoc-tags",
    "javadoc-packages",
    "kdoc",
    "naming",
    "assets",
    "edt-dispatch",
    "controlchars",
    "startup-dialogs",
    "no-timers",
    "shared-utils",
    "host-mapping-externalization",
    "adapter-reflection-guardrail",
    "python-runtime-docstrings",
    "validation-catalog",
    "edt-affinity-guard",
    "swing-ui-test-guard",
    "script-path-depth",
)


# All production, plugin, verification-template, installer, test-support, and buildSrc Javadoc
# backlogs are closed and held at zero. Any undocumented public type, non-@Override public method,
# constructor, enum constant, public field, @param/@return tag, or missing package-info.java fails
# immediately.
JAVADOC_SCAN_ROOTS = PRODUCTION_ROOTS + (
    PLUGIN_ROOT,
    "buildSrc/src/main/java",
    "packaging/java-installer/listener-src",
    "testing/test-support/src/main/java",
)
JAVADOC_MODULES = (
    "sdk",
    "core",
    "bootstrap",
    "runtime",
    "plugins",
    "scripts",
    "buildSrc",
    "packaging",
    "testing",
)
KDOC_SCAN_ROOTS = ("buildSrc/src/main/kotlin",)
RUNTIME_JAVADOC_NAMED_SUBDOMAINS = (
    "adapter",
    "ui",
    "core",
    "exportsettings",
    "pluginmanagement",
    "update",
    "config",
    "mapping",
    "kernel",
    "runtime",
    "script",
)
RUNTIME_JAVADOC_SUBDOMAINS = (*RUNTIME_JAVADOC_NAMED_SUBDOMAINS, "other")

JAVADOC_KIND_TO_RULE = {
    "type": "javadoc",
    "method": "javadoc",
    "constructor": "javadoc-constructors",
    "enum-constant": "javadoc-members",
    "field": "javadoc-members",
    "param": "javadoc-tags",
    "return": "javadoc-tags",
    "deprecated": "javadoc-tags",
    "deprecated-since": "javadoc-tags",
    "package-info": "javadoc-packages",
}

JAVADOC_SCAN_RULES = (
    "javadoc",
    "javadoc-constructors",
    "javadoc-members",
    "javadoc-tags",
    "javadoc-packages",
)


def java_sources(root: Path, relative: str) -> list[Path]:
    base = root / relative
    if not base.exists():
        return []
    if relative == PLUGIN_ROOT:
        return sorted(p for p in base.rglob("*.java") if "/src/main/" in p.as_posix())
    return sorted(base.rglob("*.java"))


class QualityToolError(Exception):
    """A required verification tool could not produce a trustworthy result."""


def load_validation_guardrail_allowlist(root: Path, section: str) -> dict[str, dict[str, object]]:
    """Load one ratcheted section ('hostMapping', 'reflection', or 'timers') from the validation allowlist."""
    allowlist_file = root / VALIDATION_GUARDRAIL_ALLOWLIST_PATH
    if not allowlist_file.is_file():
        return {}
    try:
        payload = json.loads(allowlist_file.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        raise QualityToolError(
            f"failed to parse {VALIDATION_GUARDRAIL_ALLOWLIST_PATH}: {error}"
        ) from error
    if not isinstance(payload, dict):
        raise QualityToolError(f"{VALIDATION_GUARDRAIL_ALLOWLIST_PATH} must contain a JSON object")
    entries = payload.get(section, {})
    if not isinstance(entries, dict):
        raise QualityToolError(
            f"{VALIDATION_GUARDRAIL_ALLOWLIST_PATH} must contain a JSON object '{section}'"
        )
    validated: dict[str, dict[str, object]] = {}
    for rel_path, meta in entries.items():
        max_occ = meta.get("maxOccurrences") if isinstance(meta, dict) else None
        if (
            not isinstance(rel_path, str)
            or not rel_path.startswith(f"{VALIDATION_ROOT}/")
            or not isinstance(meta, dict)
            or isinstance(max_occ, bool)
            or not isinstance(max_occ, int)
            or max_occ < 1
        ):
            raise QualityToolError(
                f"invalid '{section}' entry in {VALIDATION_GUARDRAIL_ALLOWLIST_PATH}: {rel_path!r}"
            )
        validated[rel_path] = meta
    return validated
