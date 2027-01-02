"""Static public entrypoint consistency checks for official plugin READMEs.

Pure-static, zero-JVM scanner that extracts user-facing ActionRegistry command IDs
and JTabbedPane workbench tab declarations from a plugin's ``src/main/java`` tree
and verifies that the primary ``README.md`` documents them.

Internal widget/helper actions can be explicitly excluded either via the centralized
``INTERNAL_ACTION_EXCLUSIONS`` registry or by adding ``// readme-check: internal-action``
on the constant declaration or registration line in Java source.
"""

from __future__ import annotations

import re
from collections.abc import Mapping
from pathlib import Path

STRING_CONST_RE = re.compile(
    r"static\s+final\s+String\s+([A-Z0-9_]+)\s*=\s*\"([^\"]+)\"\s*;([^\n]*)"
)
ACTION_REGISTER_RE = re.compile(
    r"(?:\.actions\s*\(\)|\b[A-Za-z0-9_]*[Aa]ction[Rr]egistry|\bactions|\bregistry)"
    r"\s*\.register\s*\(\s*([A-Za-z0-9_.]+\b|\"[^\"]+\")\s*,"
)
ACTION_HELPER_CALL_RE = re.compile(
    r"\bregister[A-Za-z0-9_]*Action[A-Za-z0-9_]*\s*\([^;]*?"
    r"\b((?:[A-Za-z0-9_]+\.)?(?:[A-Z0-9_]*ACTION_ID|ACTION_[A-Z0-9_]+))\b",
    re.DOTALL,
)
TAB_CONST_RE = re.compile(r"public\s+static\s+final\s+int\s+(TAB_[A-Z0-9_]+)\s*=\s*\d+\s*;([^\n]*)")
INTERNAL_ACTION_MARKER = "readme-check: internal-action"
INTERNAL_TAB_MARKER = "readme-check: internal-tab"

# Centralized, auditable list of internal UI widget / menu-anchor actions that are
# registered with ActionRegistry for declarative toolbar/panel wiring rather than as
# standalone user-facing commands.
INTERNAL_ACTION_EXCLUSIONS: dict[str, frozenset[str]] = {
    "rotation-chain-ik-fk": frozenset(
        {
            "rotation-chain-ik-fk.ik.bend-auto",
            "rotation-chain-ik-fk.ik.bend-direction",
            "rotation-chain-ik-fk.ik.softness",
            "rotation-chain-ik-fk.ik.stretch",
            "rotation-chain-ik-fk.ik.compress",
            "rotation-chain-ik-fk.ik.mix",
            "rotation-chain-ik-fk.write-target",
            "rotation-chain-ik-fk.fk.space",
            "rotation-chain-ik-fk.fk.node-angle",
            "rotation-chain-ik-fk.fk.nudge-minus",
            "rotation-chain-ik-fk.fk.nudge-plus",
            "rotation-chain-ik-fk.fk.preview",
            "rotation-chain-ik-fk.fk.apply",
            "rotation-chain-ik-fk.fk.reset",
            "rotation-chain-ik-fk.storage.backend",
            "rotation-chain-ik-fk.bookmark.save",
            "rotation-chain-ik-fk.bookmark.load",
            "rotation-chain-ik-fk.bookmark.delete",
        }
    ),
    "viewport-solo-bar": frozenset({"viewport-solo-bar.preset-menu"}),
    "viewport-temp-snapshot-bar": frozenset({"viewport-temp-snapshot-bar.menu"}),
}

# Controlled legacy baseline of historical public action IDs in pre-existing plugins
# whose READMEs describe the feature in prose without listing the raw action ID string.
# New plugins and newly added actions must NOT be added here — document them in README.md.
LEGACY_UNDOCUMENTED_ACTION_BASELINE: dict[str, frozenset[str]] = {
    "atlas-folder-layout": frozenset({"texture-atlas.layout-folders"}),
    "canvas-breadcrumb-bar": frozenset(
        {"canvas-breadcrumb-bar.select", "canvas-breadcrumb-bar.focus"}
    ),
    "command-palette": frozenset({"command-palette.open"}),
    "deformer-batch-rename": frozenset({"deformer.rename.preview"}),
    "demo": frozenset({"demo.declarative_ui"}),
    "external-psd-edit": frozenset({"external-psd-edit.open"}),
    "frame-animation-import": frozenset({"frameAnimation.import.open"}),
    "history-panel": frozenset({"history.panel.toggle"}),
    "mcp": frozenset({"turboism.mcp.connection.open"}),
    "mesh-edit-mirror-axis-enhance": frozenset({"mesh.inspector.inspect"}),
    "mirror-relation": frozenset(
        {
            "mirror-relation.duplicate-and-link",
            "mirror-relation.link-existing",
            "mirror-relation.edit-selection",
            "mirror-relation.unbind-selection",
        }
    ),
    "model-template-workbench": frozenset(
        {"dev.turboism.plugin.model-template-workbench.open-workbench"}
    ),
    "modeling-guide": frozenset({"modeling-guide.reset-angles"}),
    "parameter": frozenset({"parameter.csv.export", "parameter.csv.import"}),
    "parameter-batch-transfer": frozenset({"parameter.batchTransfer.open"}),
    "parameter-sync": frozenset(
        {
            "parameter-sync.open",
            "parameter-sync.open-manager",
            "parameter-sync.quick-sync",
            "parameter-sync.toggle-global",
        }
    ),
    "paste-in-place": frozenset({"paste-in-place.duplicate", "paste-in-place.paste-to-targets"}),
    "perf-stats": frozenset({"perf-stats.window.show"}),
    "protected-export": frozenset(
        {"protected-export.inspect-watermark", "protected-export.preflight"}
    ),
    "psd-clip-mask-import": frozenset({"psd-clip-mask-import.import"}),
    "skinning-weight-tools": frozenset(
        {
            "dev.turboism.plugin.skinning-weight-tools.open-workbench",
            "dev.turboism.plugin.skinning-weight-tools.open-transfer",
            "dev.turboism.plugin.skinning-weight-tools.open-cleanup",
            "dev.turboism.plugin.skinning-weight-tools.quick-normalize",
            "dev.turboism.plugin.skinning-weight-tools.quick-prune-001",
            "dev.turboism.plugin.skinning-weight-tools.quick-limit-4",
        }
    ),
    "texture-atlas-stats": frozenset({"texture-atlas-stats.open-window"}),
    "turbo-mesh": frozenset({"turbo-mesh.generate", "turbo-mesh.apply"}),
    "ui-theme": frozenset(
        {
            "ui-theme.package.status.check",
            "ui-theme.manager.open",
            "ui-theme.appearance.apply-builtin",
        }
    ),
    "viewport-temp-snapshot-bar": frozenset(
        {"viewport-temp-snapshot-bar.hide", "viewport-temp-snapshot-bar.refresh"}
    ),
}


def _is_valid_action_id(value: str) -> bool:
    if not value or " " in value or value.endswith("."):
        return False
    return "." in value or "-" in value


def _line_has_marker(text: str, pos: int, marker: str) -> bool:
    line_start = text.rfind("\n", 0, pos) + 1
    line_end = text.find("\n", pos)
    if line_end == -1:
        line_end = len(text)
    return marker in text[line_start:line_end]


def extract_registered_action_ids(module: Path) -> list[str]:
    """Statically extract public ActionRegistry command IDs from a plugin's Java sources."""
    src_dir = module / "src/main/java"
    if not src_dir.is_dir():
        return []

    java_files = sorted(src_dir.rglob("*.java"))
    file_texts: dict[Path, str] = {}
    class_consts: dict[str, dict[str, tuple[str, bool]]] = {}
    file_consts: dict[Path, dict[str, tuple[str, bool]]] = {}

    for java_file in java_files:
        try:
            text = java_file.read_text(encoding="utf-8", errors="strict")
        except (OSError, UnicodeError):
            continue
        file_texts[java_file] = text
        cmap: dict[str, tuple[str, bool]] = {}
        for match in STRING_CONST_RE.finditer(text):
            const_name, const_value, trailing = match.groups()
            is_internal = INTERNAL_ACTION_MARKER in trailing
            cmap[const_name] = (const_value, is_internal)
        class_consts[java_file.stem] = cmap
        file_consts[java_file] = cmap

    def resolve(java_file: Path, expr: str) -> tuple[str | None, bool]:
        token = expr.strip()
        if token.startswith('"') and token.endswith('"'):
            return token[1:-1], False
        if "." in token:
            cls_name, const_name = token.rsplit(".", 1)
            entry = class_consts.get(cls_name, {}).get(const_name)
            if entry is not None:
                return entry
        entry = file_consts.get(java_file, {}).get(token)
        if entry is not None:
            return entry
        return None, False

    discovered: list[str] = []
    seen: set[str] = set()
    for java_file, text in file_texts.items():
        if "ActionRegistry" not in text and ".actions()" not in text:
            continue
        for pattern in (ACTION_REGISTER_RE, ACTION_HELPER_CALL_RE):
            for match in pattern.finditer(text):
                if _line_has_marker(text, match.start(), INTERNAL_ACTION_MARKER):
                    continue
                action_id, const_internal = resolve(java_file, match.group(1))
                if const_internal or action_id is None or not _is_valid_action_id(action_id):
                    continue
                if action_id not in seen:
                    seen.add(action_id)
                    discovered.append(action_id)
    return discovered


def extract_workbench_tab_constants(module: Path) -> list[str]:
    """Statically extract public ``TAB_*`` workbench tab constants from JTabbedPane classes."""
    src_dir = module / "src/main/java"
    if not src_dir.is_dir():
        return []

    discovered: list[str] = []
    seen: set[str] = set()
    for java_file in sorted(src_dir.rglob("*.java")):
        try:
            text = java_file.read_text(encoding="utf-8", errors="strict")
        except (OSError, UnicodeError):
            continue
        if "JTabbedPane" not in text and "addTab(" not in text:
            continue
        for match in TAB_CONST_RE.finditer(text):
            tab_const, trailing = match.groups()
            if INTERNAL_TAB_MARKER in trailing:
                continue
            if tab_const not in seen:
                seen.add(tab_const)
                discovered.append(tab_const)
    return discovered


def _tab_const_documented(tab_const: str, body: str) -> bool:
    if tab_const in body:
        return True
    words = [word for word in tab_const.removeprefix("TAB_").lower().split("_") if word]
    if not words:
        return True
    # Match contiguous phrase with spaces, hyphens, ampersands, slashes, or "and" between words
    # (e.g. TAB_EASING_REFINEMENT -> "Easing ... Refinement" or "Effect Bake" or "Parameter Bookmarks").
    strict_phrase = r"\b" + r"[\s\-_/]+".join(re.escape(w) for w in words) + r"\b"
    if re.search(strict_phrase, body, re.IGNORECASE):
        return True
    # Also accept a short intervening qualifier (up to 3 words) on the same line, such as
    # "Easing Presets & Curve Refinement" for TAB_EASING_REFINEMENT or
    # "Cross-Track Curve Paste" / "Multi-Track Selection Retime".
    if len(words) >= 2:
        relaxed_phrase = r"\b" + r"(?:[^\n]{0,30}\b)".join(re.escape(w) for w in words) + r"\b"
        if re.search(relaxed_phrase, body, re.IGNORECASE):
            return True
    return False


def check_public_entrypoint_consistency(
    module: Path,
    readme_text: str,
    *,
    excluded_actions: Mapping[str, frozenset[str]] | None = None,
    legacy_baseline: Mapping[str, frozenset[str]] | None = None,
    excluded_tabs: Mapping[str, frozenset[str]] | None = None,
) -> list[str]:
    """Verify primary README.md documents registered public Action IDs and workbench tabs."""
    errors: list[str] = []
    module_name = module.name

    internal_exclusions = (
        excluded_actions.get(module_name, frozenset())
        if excluded_actions is not None
        else INTERNAL_ACTION_EXCLUSIONS.get(module_name, frozenset())
    )
    baseline_exclusions = (
        legacy_baseline.get(module_name, frozenset())
        if legacy_baseline is not None
        else LEGACY_UNDOCUMENTED_ACTION_BASELINE.get(module_name, frozenset())
    )
    ignored_actions = internal_exclusions | baseline_exclusions

    missing_actions = [
        action_id
        for action_id in extract_registered_action_ids(module)
        if action_id not in ignored_actions and action_id not in readme_text
    ]
    if missing_actions:
        errors.append(
            "registered public action ID(s) missing from README.md: "
            + ", ".join(missing_actions)
            + " (document the command in README.md, or mark internal actions with "
            f"'// {INTERNAL_ACTION_MARKER}' / INTERNAL_ACTION_EXCLUSIONS)"
        )

    ignored_tabs = (
        excluded_tabs.get(module_name, frozenset()) if excluded_tabs is not None else frozenset()
    )
    missing_tabs = [
        tab_const
        for tab_const in extract_workbench_tab_constants(module)
        if tab_const not in ignored_tabs and not _tab_const_documented(tab_const, readme_text)
    ]
    if missing_tabs:
        errors.append(
            "workbench tab(s) missing from README.md: "
            + ", ".join(missing_tabs)
            + " (document each tab in README.md, or mark internal constants with "
            f"'// {INTERNAL_TAB_MARKER}')"
        )
    return errors
