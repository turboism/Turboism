"""Constants, paths, regular expressions, and static mappings for compatibility matrix."""

from __future__ import annotations

import re
from pathlib import Path

from turboism_dev.paths import (
    COMPATIBILITY_MATRIX,
    GENERATED_ROOT,
    repo_root,
)

from .labels import FEATURE_LABELS as FEATURE_LABELS
from .labels import GROUP_LABELS as GROUP_LABELS

LANGUAGES = ("en", "zh", "ja", "ko")

GENERATOR_VERSION = 1
MATRIX_FORMAT = "turboism.compatibility-matrix/v1"

REPO_ROOT = repo_root()

VERIFICATION_DIR = Path("build/generated/verification")
FAMILIES_DIR = Path("scripts/verification-sources/families")
# Generated build product (never committed): see turboism_dev.paths.
MATRIX_JSON = COMPATIBILITY_MATRIX
DOCS_DIR = Path("compatibility/cubism")
REVIEWED_HOST_ARTIFACTS = Path("compatibility/cubism/reviewed-releases.json")
SDK_MAIN = Path("sdk/src/main/java")
RUNTIME_MAIN = Path("runtime/src/main/java")
TEMPLATES_DIR = Path("scripts/verification-sources/templates")
COMMAND_ENUMS = (
    "sdk/src/main/java/dev/turboism/sdk/cubism/command/EditorCommand.java",
    "sdk/src/main/java/dev/turboism/sdk/cubism/command/EditorParameterizedCommand.java",
    "sdk/src/main/java/dev/turboism/sdk/cubism/command/EditorFileCommand.java",
)
SDK_BOUNDARY_CAPABILITIES = Path(
    "runtime/src/main/resources/dev/turboism/kernel/context/sdk-boundary-capabilities.json"
)
TARGET_CLASSES_DIR = Path("runtime/src/main/resources/dev/turboism/adapter/cubism/target-classes")
CAMPAIGN_JOBS = Path("validation/cubism-version-matrix/campaign-jobs.json")
MONOTONICITY_EXCEPTIONS = Path("scripts/version-monotonicity-exceptions.json")
VERSION_BOUNDARIES = Path("compatibility/cubism/version-boundaries.json")
OFFICIAL_TIMELINE = Path("compatibility/cubism/official-feature-timeline.json")
PLUGIN_DESCRIPTOR = Path("src/main/resources/META-INF/turboism/plugin.json")

BLOCK_BEGIN = "<!-- compatibility:begin -->"
BLOCK_END = "<!-- compatibility:end -->"


def is_generated_output(relative: str | Path) -> bool:
    """True when ``relative`` is an untracked build product, not a committed output."""
    return Path(relative).is_relative_to(GENERATED_ROOT)


README_HEADINGS = {
    "README.md": "## Requirements and compatibility",
    "README_zh.md": "## 要求与兼容性",
    "README_ja.md": "## 要件と互換性",
    "README_ko.md": "## 요구 사항 및 호환성",
}
README_LOCALE = {
    "README.md": "en",
    "README_zh.md": "zh",
    "README_ja.md": "ja",
    "README_ko.md": "ko",
}
DOC_SUFFIX = {"en": "", "zh": "_zh", "ja": "_ja", "ko": "_ko"}

VERSION_RE = re.compile(r"^\d+\.\d+\.\d+$")
ANNOTATION_RE = re.compile(r"@(?:dev\.turboism\.sdk\.)?CubismEditor\b(?:\s*\((.*?)\))?", re.DOTALL)
QUOTED_VERSIONS_RE = re.compile(r'"(\d+\.\d+\.\d+)"')
IMPORT_RE = re.compile(r"^import\s+([\w.]+)\s*;", re.MULTILINE)
SDK_IMPORT_RE = re.compile(r"^import\s+(dev\.turboism\.sdk\.[\w.]+)\s*;", re.MULTILINE)
FQCN_REF_RE = re.compile(r"\bdev\.turboism\.sdk\.[A-Z][\w.]*")
PACKAGE_RE = re.compile(r"^package\s+([\w.]+)\s*;", re.MULTILINE)
CAPABILITY_CONSTANT_RE = re.compile(r'\b\w*CAPABILITY\w*\s*=\s*"((?:cubism|ui|turboism)\.[\w.-]+)"')
SUPPORTED_SET_RE = re.compile(r"\b(\w*SUPPORTED\w*_VERSIONS)\s*=\s*([^;]+);", re.DOTALL)
TARGET_CLASS_LOAD_RE = re.compile(r'TargetClassTable\.load\("([\w.-]+)"\)')
ENUM_ENTRY_RE = re.compile(r"^ {4}([A-Z][A-Z0-9_]*)\s*\((.*?)\)\s*[,;]", re.MULTILINE | re.DOTALL)
TYPE_DECL_RE = re.compile(
    r"(?:public|protected|private|final|abstract|static|sealed|non-sealed|strictfp|\s)+"
    r"(class|interface|enum|@interface|record)\s+(\w+)"
)
MEMBER_RE = re.compile(
    r"(?:@[\w.]+(?:\([^)]*\))?\s*)*"
    r"(?:public|protected|private|final|abstract|static|default|synchronized|"
    r"strictfp|<[\w,\s?]+>|\s)*"
    r"([\w.$]+(?:<[\w.<>\[\],?\s]*>)?(?:\[\])?)\s+(\w+)\s*\("
)

# Declared plugin capability ids whose tokens do not resolve to verification
# capabilityIds on their own. Values are name mappings only: the associated
# version sets are always re-derived from records, contracts and pin tables.
DECLARED_CAPABILITY_ALIASES: dict[str, dict[str, list[str]]] = {
    "cubism.artmesh.mirror": {
        "capabilities": ["cubism.editor-model.warp-mirror"],
        "pins": ["warp-alt-mirror"],
    },
    "cubism.deformer.read": {
        "capabilities": [
            "cubism.editor-model.edit.deformer.get-deformer-structure",
            "cubism.editor-model.part-tree.read",
        ]
    },
    "cubism.deformer.warp-mirror": {"capabilities": ["cubism.editor-model.warp-mirror"]},
    "cubism.deformer.alt-axis-mirror": {
        "capabilities": ["cubism.editor-model.warp-mirror"],
        "pins": ["warp-alt-mirror"],
    },
    "cubism.editor-commands.execute": {"capabilities": ["cubism.editor-ui.top-menu"]},
    "cubism.model.objects.read": {"capabilities": ["cubism.editor-model.objects.read"]},
    "cubism.model.objects.write": {"capabilities": ["cubism.editor-model.object-hierarchy.edit"]},
    "cubism.model.read": {"capabilities": ["cubism.editor-model.read"]},
    # Model lifecycle observation needs model identity and project/document access.
    # Native hook installation remains a runtime condition, verified separately.
    "cubism.model.observe": {"capabilities": ["cubism.editor-model.read", "cubism.project.read"]},
    # ParameterHooks interception uses these three exact aliases in
    # VerifiedParameterHookInstaller, in addition to the model write contract.
    "cubism.model.intercept": {
        "capabilities": ["cubism.editor-model.write"],
        "selectors": [
            "cubism.editor-model.parameter-operation.set-value",
            "cubism.editor-model.parameter-source.id",
            "cubism.editor-model.id.value",
        ],
    },
    "cubism.model.write": {"capabilities": ["cubism.editor-model.write"]},
    "cubism.parameter.read": {
        "capabilities": [
            "cubism.editor-model.edit.parameter-structure.get-parameter-structure",
            "cubism.editor-model.parameter-groups.read",
        ]
    },
    "cubism.parameter.write": {"capabilities": ["cubism.editor-model.write"]},
    "cubism.parameter.bindings.invert": {
        "capabilities": ["cubism.editor-model.parameter-bindings.invert"]
    },
    "cubism.parameter.bindings.transfer": {
        "capabilities": ["cubism.editor-model.parameter-bindings.transfer"]
    },
    "cubism.parameter-bindings.read": {
        "capabilities": ["cubism.editor-model.parameter-bindings.read"]
    },
    "cubism.parameter-bindings.write": {
        "capabilities": [
            "cubism.editor-model.art-mesh.parameter-bindings.write",
            "cubism.editor-model.warp-deformer.parameter-bindings.write",
            "cubism.editor-model.rotation-deformer.parameter-bindings.write",
        ]
    },
    "cubism.mesh.read": {"capabilities": ["cubism.geometry.drawable.read"]},
    "cubism.mesh.custom-tools": {
        "capabilities": ["cubism.mesh-tool.session", "ui.mesh-toolbar.contribute"]
    },
    "cubism.modeling.custom-tools": {"capabilities": ["cubism.modeling-tool.selection-brush"]},
    "cubism.mesh.mirror-axis-angle": {"pins": ["mesh-mirror"]},
    "cubism.psd.external-edit": {"capabilities": ["cubism.editor-model.psd.raw-image.replace"]},
    "cubism.psd.layer-relationship.read": {
        "capabilities": ["cubism.editor-model.psd.snapshot.read"]
    },
    "cubism.clipmask.replace-ordered-sources": {
        "capabilities": ["cubism.editor-model.clip-mask.write"]
    },
    "cubism.transaction.real-write-undo": {
        "capabilities": ["cubism.editor-model.edit.session.edit-begin"]
    },
    "cubism.texture-atlas.layout": {"capabilities": ["cubism.texture-atlas.layout.write"]},
    "cubism.texture-atlas.statistics": {"capabilities": ["cubism.editor-model.statistics.read"]},
    "ui.embedded-panel.contribute": {"capabilities": ["cubism.editor-ui.embedded-panel"]},
    "ui.menu.contribute": {"capabilities": ["cubism.editor-ui.top-menu"]},
    "ui.context-menu.contribute": {"capabilities": ["ui.object-context-menu.contribute"]},
    "ui.context-source.read": {"capabilities": ["ui.canvas.hint"]},
    "ui.mesh-edit.mirror-axis-angle": {"capabilities": ["ui.mesh-toolbar.contribute"]},
    "performance.stats.read": {"capabilities": ["turboism.performance.stats.read"]},
}

# Declared capability ids in these namespaces describe host/UI plumbing rather
# than the plugin's feature itself; they never decide the supported range,
# only the per-version feature deltas.
NON_FUNCTIONAL_PREFIXES = ("ui.", "file.", "action.", "mcp.", "automation.")

# Campaign task base names -> plugin directory (name mapping only).
TASK_PLUGIN_ALIASES = {
    "clipmask-viewer": "clipmask-viewer",
    "mcp": "mcp",
    "parameter": "parameter",
    "parameter-batch-transfer": "parameter-batch-transfer",
    "selection-brush": "selection-brush",
    "warp-deformer": "warp-deformer-alt-symmetry",
    "warp-deformer-alt-symmetry": "warp-deformer-alt-symmetry",
    "boundingbox-warp-mirror": "boundingbox-warp-mirror",
    "recent-preview": "recent-preview",
    "protected-export": "protected-export",
    "theme": "ui-theme",
    "backup": "webdav-backup",
    "backup-webdav": "webdav-backup",
    "fps": "perf-stats",
    "psd-clip-mask": "psd-clip-mask-import",
    "atlas": "atlas-maxrects-bssf",
    "atlas-nesting": "atlas-bitmask-nesting",
    "atlas-polygon": "atlas-dalsoo-polygon",
    "external-psd-edit": "external-psd-edit",
    "external-psd-edit-pipeline": "external-psd-edit",
    "external-psd-fixture-preparation": "external-psd-edit",
    "semantic-history": "history-panel",
    "semantic-history-native-ui": "history-panel",
    "semantic-history-primary": "history-panel",
    "selection-brush-manual": "selection-brush",
    "selection-brush-coordinate-manual": "selection-brush",
    "selection-brush-round-manual": "selection-brush",
    "boundingbox-warp-mirror-manual": "boundingbox-warp-mirror",
    "acp": "acp",
    "automesh": "turbo-mesh",
    "turbo-mesh": "turbo-mesh",
    "model-import-3d": "model-import-3d",
    "model-import-3d-user-entry": "model-import-3d",
    "model-import-3d-n2": "model-import-3d",
    "atlas-folders": "atlas-folder-layout",
    "deformer-rename": "deformer-batch-rename",
    "mesh-edit": "mesh-edit-mirror-axis-enhance",
    "artmesh-mirror": "artmesh-mirror",
    "artmesh-mirror-manual": "artmesh-mirror",
    "scene-palette-enhancer": "scene-palette-enhancer",
    "parameter-lock": "parameter-lock",
    "modeling-guide": "modeling-guide",
    "paste-in-place": "paste-in-place",
    "mirror-relation": "mirror-relation",
    "rotation-chain-ik-fk": "rotation-chain-ik-fk",
    "physics-editor-group-batch": "physics-editor-group-batch",
    "physics-gif-recorder": "physics-gif-recorder",
    "physics-runtime-parameter-monitor": "physics-runtime-parameter-monitor",
    "physics-step-response-diagnostics": "physics-step-response-diagnostics",
    "parameter-sync": "parameter-sync",
    "animation-curve-tools": "animation-curve-tools",
    "canvas-breadcrumb-bar": "canvas-breadcrumb-bar",
    "command-palette": "command-palette",
    "cubism-tab-filter": "cubism-tab-filter",
    "demo": "demo",
    "frame-animation-import": "frame-animation-import",
    "geometric-mesh-layout": "geometric-mesh-layout",
    "main-view-ime-lock": "main-view-ime-lock",
    "model-template-workbench": "model-template-workbench",
    "palette-flyout": "palette-flyout",
    "palette-label-style": "palette-label-style",
    "project-inspector": "project-inspector",
    "project-work-time": "project-work-time",
    "recent-project-board": "recent-project-board",
    "shape-paste-workbench": "shape-paste-workbench",
    "skinning-weight-tools": "skinning-weight-tools",
    "texture-atlas-stats": "texture-atlas-stats",
    "viewport-solo-bar": "viewport-solo-bar",
    "viewport-temp-snapshot-bar": "viewport-temp-snapshot-bar",
    "virtual-bone-deformer": "virtual-bone-deformer",
    "warp-row-column-deform": "warp-row-column-deform",
}

# Campaign task base names -> capability group key for the developer matrix
# real-host table (name mapping only).
TASK_GROUP_ALIASES = {
    "core-acquisition": "core",
    "core-owned-moc": "core",
    "clipmask-viewer": "clipmask",
    "psd-clip-mask": "clipmask",
    "startup-suppression": "startup",
    "edit": "edit-session",
    "workspace": "workspace",
    "parameter": "parameter",
    "parameter-batch-transfer": "parameter",
    "animation-timeline": "animation",
    "texture-relations": "texture",
    "psd-export-observation": "psd",
    "protected-export": "protected-export",
    "fps": "performance",
    "theme": "editor-ui",
    "host-locale": "editor-ui",
    "status-bar": "plugin-ui",
    "recent-preview": "project-workspace",
    "selection-lag": "selection-edit",
    "mcp": "integration",
    "backup": "autobackup",
    "backup-webdav": "autobackup",
    "selection-brush": "modeling-tool",
    "atlas": "texture-atlas",
    "atlas-nesting": "texture-atlas",
    "scene-palette-enhancer": "animation",
    "parameter-lock": "parameter",
    "modeling-guide": "editor-ui",
    "physics-editor-group-batch": "physics",
    "physics-gif-recorder": "physics",
    "physics-runtime-parameter-monitor": "physics",
    "physics-step-response-diagnostics": "physics",
    "cubism5-deform-path": "deformer-edit",
    "cubism5-moc-metadata-export": "core",
    "cubism5-art-path": "misc",
    "cubism5-modeling-extensions": "rotate-3d",
}

# Ordered capabilityId prefix rules -> capability group key.
CAPABILITY_GROUP_RULES: tuple[tuple[str, str], ...] = (
    ("cubism.editor-model.edit.parameter-structure.", "parameter-structure-edit"),
    ("cubism.editor-model.edit.parameter-key.", "parameter-key-edit"),
    ("cubism.editor-model.edit.part-object.", "part-object-edit"),
    ("cubism.editor-model.edit.selection.", "selection-edit"),
    ("cubism.editor-model.edit.deformer.", "deformer-edit"),
    ("cubism.deformer.lifecycle.", "deformer-lifecycle"),
    ("cubism.editor-model.edit.session.", "edit-session"),
    ("cubism.editor-model.parameter-controller", "parameter-controller"),
    ("cubism.editor-model.parameter-", "parameter"),
    ("cubism.editor-model.part-", "part"),
    ("cubism.editor-model.object-hierarchy.", "object-hierarchy"),
    ("cubism.editor-model.art-mesh", "art-mesh"),
    ("cubism.editor-model.texture", "texture"),
    ("cubism.editor-model.psd.", "psd"),
    ("cubism.editor-model.animation", "animation"),
    ("cubism.editor-model.warp-mirror", "warp-mirror"),
    ("cubism.editor-model.physics", "physics"),
    ("cubism.editor-model.model-instance", "model-instance"),
    ("cubism.editor-model.auto-yure", "auto-yure"),
    ("cubism.editor-model.rotate-3d", "rotate-3d"),
    ("cubism.editor-model.auto-face", "auto-face"),
    ("cubism.editor-model.edit-level", "edit-level"),
    ("cubism.editor-model.undo", "undo"),
    ("cubism.editor-history.", "history"),
    ("cubism.editor-ui.", "editor-ui"),
    ("cubism.texture-atlas.", "texture-atlas"),
    ("cubism.clipmask.", "clipmask"),
    ("cubism.core.", "core"),
    ("cubism.autobackup.", "autobackup"),
    ("cubism.project.", "project-workspace"),
    ("cubism.workspace.", "workspace"),
    ("cubism.startup.", "startup"),
    ("cubism.protected-export.", "protected-export"),
    ("cubism.integration.", "integration"),
    ("cubism.mesh-tool.", "mesh-tool"),
    ("cubism.modeling-tool.", "modeling-tool"),
    ("cubism.geometry.", "geometry"),
    ("turboism.performance.", "performance"),
    ("ui.mesh-toolbar.", "mesh-toolbar"),
    ("ui.", "plugin-ui"),
)

# Triage categories that denote a real capability boundary (the feature is
# absent on that host), versus noise that must never surface as a failure on
# the user-facing page.
BOUNDARY_TRIAGE = frozenset({"CAPABILITY_BOUNDARY", "ADMISSION_STATIC"})
PENDING_TRIAGE = frozenset(
    {
        "INFRA_RETRYABLE",
        "SYSTEMIC",
        "PROBE_DRIFT",
        "FIXTURE_UNSUITABLE",
        "UNKNOWN",
        "NO_EVIDENCE",
    }
)
