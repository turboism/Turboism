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
    "core/persistence/src/main/java",
    "core/compatibility-policy/src/main/java",
    "core/event-processor/src/main/java",
    # Generated verification manifests/contracts are authored as templates here;
    # scanning them keeps Javadoc and naming coverage on the production source
    # of truth instead of the byte-identical build output.
    "scripts/verification-sources/templates",
)
PLUGIN_ROOT = "plugins"

SOURCE_SCAN_ROOTS = PRODUCTION_ROOTS + (
    PLUGIN_ROOT,
    "runtime/src/test/java",
    # Runtime test fixtures (`dev.turboism.testkit`) are consumed by :testing:integration-tests
    # tests too, so they carry the same rules as the test trees they serve.
    "runtime/src/testFixtures/java",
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

# All legacy m14/m15 DRAFT mapping-pack files have been retired into draft-src/.
GRANDFATHERED_ASSETS: tuple[str, ...] = ()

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
)


JAVADOC_BACKLOG_MAXIMUM = 0
JAVADOC_MODULES = ("sdk", "core", "bootstrap", "runtime", "plugins", "scripts")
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



JAVADOC_PLUGIN_BACKLOG_PATH = Path(__file__).resolve().parents[1] / "javadoc-plugin-backlog.json"


def _load_plugin_javadoc_backlogs() -> tuple[
    dict[str, int], dict[str, int], dict[str, int], dict[str, int]
]:
    """Loads per-plugin Javadoc depth and package-info ceilings from javadoc-plugin-backlog.json."""
    if not JAVADOC_PLUGIN_BACKLOG_PATH.is_file():
        return {}, {}, {}, {}
    payload = json.loads(JAVADOC_PLUGIN_BACKLOG_PATH.read_text(encoding="utf-8"))
    plugins = payload.get("plugins") or {}
    constructors: dict[str, int] = {}
    members: dict[str, int] = {}
    tags: dict[str, int] = {}
    packages: dict[str, int] = {}
    for plugin_key, entry in sorted(plugins.items()):
        constructors[str(plugin_key)] = int(entry.get("constructors", 0))
        members[str(plugin_key)] = int(entry.get("members", 0))
        tags[str(plugin_key)] = int(entry.get("tags", 0))
        packages[str(plugin_key)] = int(entry.get("packages", 0))
    return constructors, members, tags, packages


DOCLINT_RELAXATION_RE = re.compile(r'doclintGroups\.set\(\s*"([^"]+)"\s*\)')

JAVADOC_KIND_TO_RULE = {
    "type": "javadoc",
    "method": "javadoc",
    "constructor": "javadoc-constructors",
    "enum-constant": "javadoc-members",
    "field": "javadoc-members",
    "param": "javadoc-tags",
    "return": "javadoc-tags",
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
