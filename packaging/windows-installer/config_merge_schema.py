"""Shared schema validation, normalization, migration, and NSIS helper routines for Windows installer verification."""

from __future__ import annotations

import json
import re
import sys
from pathlib import Path

MANIFEST_PATH = Path(__file__).resolve().parent.parent / "release-plugins.txt"
INSTALLER_NSI = Path(__file__).resolve().parent / "installer.nsi"
EULA_DIR = Path(__file__).resolve().parent.parent / "eula"
ICON_DIR = Path(__file__).resolve().parent / "assets"

# The three public excluded modules must stay absent from the list and from every release payload and selection surface, which is the regression oracle
EXCLUDED = {"demo", "parameter", "project-inspector"}


def check(name, cond, detail=""):
    """Assert a config-merge schema verification condition or exit with status 1."""
    if not cond:
        print(f"FAIL: {name} {detail}")
        sys.exit(1)
    print(f"  ok: {name}")


def load_manifest():
    """Validate the release manifest before using it to check the installer payload."""
    raw = MANIFEST_PATH.read_text(encoding="utf-8").splitlines()
    invalid = [line for line in raw if not line.strip() or line.strip().startswith("#")]
    check("manifest has no blank lines or comments", not invalid, f"found={invalid[:3]}")
    lines = [line.strip() for line in raw if line.strip() and not line.strip().startswith("#")]
    check("manifest has plugin entries", bool(lines))
    entry = re.compile(r"^:plugins:[a-z0-9-]+$")
    bad = [line for line in lines if not entry.match(line)]
    check("all manifest entries are plugin paths", not bad, f"bad={bad[:3]}")
    check("manifest has no duplicates", len(set(lines)) == len(lines))
    check("manifest is sorted in ASCII ascending order", lines == sorted(lines))
    modules = [line[len(":plugins:") :] for line in lines]
    check(
        "public-exclusion modules absent from manifest",
        not (set(modules) & EXCLUDED),
        f"found={set(modules) & EXCLUDED}",
    )
    return modules


# A standalone synthetic fixture whose three id and module pairs mirror the NSIS config merge and
# the payload section semantics only. It never derives from the real plugin list, because a Gradle
# module name is no general convention for a plugin id. The real bundled ids come from
# verify-installer.py and assemble-release.sh reading each JAR's plugin.json.
BUNDLED = [
    ("dev.turboism.plugin.alpha", "plugin-alpha"),
    ("dev.turboism.plugin.beta", "plugin-beta"),
    ("dev.turboism.plugin.gamma", "plugin-gamma"),
]
BUNDLED_IDS = [i for i, _ in BUNDLED]
BUNDLED_MODULES = sorted(m for _, m in BUNDLED)
UNRELATED = "dev.turboism.plugin.not-bundled"
ACP_ID = "dev.turboism.plugin.acp"
RETIRED_IDS = [
    "dev.turboism.plugin.clipmask",
    "dev.turboism.plugin.logfilter",
    "dev.turboism.plugin.perfopt",
    "dev.turboism.plugin.renderopt",
    # superseded official id (webdav-backup rename), not a fake
    "dev.turboism.plugin.backup",
]
# "backup" is the old module and delivery name of webdav-backup before the rename, so
# plugins/backup.jar must disappear after an upgrade. The real mechanism deletes by the embedded
# old id, and this check mirrors the same result by file name.
RETIRED_MODULES = ["backup", "clip-mask", "log-filter", "perf-opt", "render-opt"]

REAL_MODULES = load_manifest()


CURRENT_SCHEMA = 1
OPTIMIZATION_DEFAULTS_VERSION_FIELD = "optimizationDefaultsVersion"
UNVERSIONED_OPTIMIZATION_DEFAULTS_VERSION = 0
V1_OPTIMIZATION_DEFAULTS_VERSION = 1
V2_OPTIMIZATION_DEFAULTS_VERSION = 2
CURRENT_OPTIMIZATION_DEFAULTS_VERSION = 3
MESA_GL_THREAD_FIELD = "mesaGlThread"
V2_PROMOTED_DEFAULT_OFF_FIELDS = {
    "incrementalUpdate",
    "incrementalUpdateAffecters",
}
V1_FIELDS = {
    "format",
    "schemaVersion",
    OPTIMIZATION_DEFAULTS_VERSION_FIELD,
    "worktreeId",
    "pluginDirs",
    "disabledPlugins",
    "logLevel",
    "maxLogStorageMiB",
    "locale",
    "safeMode",
    "useTextIcon",
    "diagnostics",
    "hooks",
    "guide",
    "launcher",
    "textureAtlas",
    "reduceAutoBackup",
    "meshTriangulationHashFix",
    "atlasTileBbox",
    "atlasCacheReuse",
    "meshTriangulationEdgeIndex",
    "atlasLoading",
    "atlasInteractiveRender",
    "triangulationSpatialIndex",
    "modelOpenAcceleration",
    "runtimeExportAcceleration",
    "meshEditAcceleration",
    "memoryLeakMitigation",
    "psdPassThroughBlend",
    "clipMaskPicker",
    "animationBaking",
}
ROOT_OPTIMIZATION_FIELDS = {
    "meshTriangulationHashFix",
    "atlasTileBbox",
    "atlasCacheReuse",
    "meshTriangulationEdgeIndex",
    "atlasLoading",
    "atlasInteractiveRender",
    "triangulationSpatialIndex",
    "modelOpenAcceleration",
    "runtimeExportAcceleration",
    "meshEditAcceleration",
    "memoryLeakMitigation",
    "psdPassThroughBlend",
    "clipMaskPicker",
    "animationBaking",
}
LEGACY_PROMOTED_DEFAULT_OFF_FIELDS = {
    "incrementalUpdate",
    "incrementalUpdateAffecters",
    "mesaGlThread",
    "meshInterpolation",
    "shaderUniform",
    "matrixScratch",
    "modelInstanceCoalesce",
    "extendedInterpolationSiblingElision",
    "warpGridInterpolation",
    "warpNormalPointElision",
    "cameraMatrixCache",
    "renderPassTraversal",
    "meshHitTest",
    "sceneHandlerCache",
    "cursorValidationElision",
    "parameterRowRepaint",
}
LOG_LEVELS = {"TRACE", "DEBUG", "INFO", "WARN", "ERROR", "FATAL"}
LOCALES = {"system", "en", "ja", "ko", "zh-Hans", "zh-Hant"}
HOOK_FIELDS = {"disabledIds", "denylistedClasses", "startup"}
STARTUP_FIELDS = {
    "skipUpdateCheck",
    "skipSplash",
    "skipInformation",
    "separateExportSaveDirectory",
}
GUIDE_FIELDS = {"showOnStartup"}
LAUNCHER_FIELDS = {
    "cubismJvm",
    "graalVmPath",
    "gc",
    "zgc",
    "memoryProfile",
    "modelUpdateSkip",
    "incrementalUpdate",
    "incrementalUpdateAffecters",
    "uniformLocationCache",
    "uploadElision",
    "meshSetupElision",
    "inputPathElision",
    "mesaGlThread",
    "asyncReadback",
    "meshInterpolation",
    "shaderUniform",
    "matrixScratch",
    "imageArchiveReuse",
    "floatArrayParseCache",
    "textureUploadPreparation",
    "warpPositionProjection",
    "reinitPairElision",
    "clipMaskDeduplication",
    "clipMaskScissorClear",
    "extendedInterpolationIncrementalSetup",
    "modelInstanceCoalesce",
    "inspectorPropertyBypass",
    "extendedInterpolationSiblingElision",
    "warpGridInterpolation",
    "warpNormalPointElision",
    "cameraMatrixCache",
    "renderPassTraversal",
    "meshHitTest",
    "sceneHandlerCache",
    "cursorValidationElision",
    "parameterRowRepaint",
    "warpDeformEditAcceleration",
}
TEXTURE_ATLAS_FIELDS = {"algorithmId", "parallel"}
LEGACY_ROOT_LAUNCHER_FIELDS = {"cubismJvm", "graalVmPath"}
BOOLEAN_LAUNCHER_FIELDS = {
    "zgc",
    "modelUpdateSkip",
    "incrementalUpdate",
    "incrementalUpdateAffecters",
    "uniformLocationCache",
    "uploadElision",
    "meshSetupElision",
    "inputPathElision",
    "mesaGlThread",
    "asyncReadback",
    "meshInterpolation",
    "shaderUniform",
    "matrixScratch",
    "imageArchiveReuse",
    "floatArrayParseCache",
    "textureUploadPreparation",
    "warpPositionProjection",
    "reinitPairElision",
    "clipMaskDeduplication",
    "clipMaskScissorClear",
    "extendedInterpolationIncrementalSetup",
    "modelInstanceCoalesce",
    "inspectorPropertyBypass",
    "extendedInterpolationSiblingElision",
    "warpGridInterpolation",
    "warpNormalPointElision",
    "cameraMatrixCache",
    "renderPassTraversal",
    "meshHitTest",
    "sceneHandlerCache",
    "cursorValidationElision",
    "parameterRowRepaint",
    "warpDeformEditAcceleration",
}
BOOLEAN_V1_FIELDS = {
    "reduceAutoBackup",
    "meshTriangulationHashFix",
    "atlasTileBbox",
    "atlasCacheReuse",
    "meshTriangulationEdgeIndex",
    "atlasLoading",
    "atlasInteractiveRender",
    "triangulationSpatialIndex",
    "modelOpenAcceleration",
    "runtimeExportAcceleration",
    "meshEditAcceleration",
    "memoryLeakMitigation",
    "psdPassThroughBlend",
    "clipMaskPicker",
    "animationBaking",
}
CUBISM_JVMS = {"graalvm", "bundled"}
GC_MODES = {"g1", "zgc", "shenandoah"}
MEMORY_PROFILES = {"system", "balanced4g", "balanced4gFastSoft"}


def require_string_array(value, name):
    """Validate that ``value`` is a list of strings or raise ``ValueError``."""
    if not isinstance(value, list) or any(not isinstance(item, str) for item in value):
        raise ValueError(f"{name} must be an array of strings")


def validate_v1(doc):
    """Strictly validate a runtime ``config.json`` v1 document and return it."""
    if not isinstance(doc, dict):
        raise ValueError("runtime config root must be an object")
    unknown = set(doc) - V1_FIELDS
    if unknown:
        raise ValueError("unknown v1 fields: " + ",".join(sorted(unknown)))
    if doc.get("format") != "turboism.runtime.config":
        raise ValueError("current schema format mismatch")
    if type(doc.get("schemaVersion")) is not int or doc["schemaVersion"] != CURRENT_SCHEMA:
        raise ValueError("schemaVersion must be the JSON integer 1")
    if OPTIMIZATION_DEFAULTS_VERSION_FIELD in doc:
        defaults_ver = doc[OPTIMIZATION_DEFAULTS_VERSION_FIELD]
        if type(defaults_ver) is not int or defaults_ver < 1:
            raise ValueError("optimizationDefaultsVersion must be a positive integer")
    worktree = doc.get("worktreeId")
    if not isinstance(worktree, str) or not re.fullmatch(r"[a-z][a-z0-9-]{2,63}", worktree):
        raise ValueError("worktreeId is invalid")
    if "pluginDirs" in doc:
        require_string_array(doc["pluginDirs"], "pluginDirs")
        for path in doc["pluginDirs"]:
            if path.startswith("/") or path.startswith("\\\\") or ".." in path:
                raise ValueError("pluginDirs contains an unsafe path")
    if "disabledPlugins" in doc:
        require_string_array(doc["disabledPlugins"], "disabledPlugins")
    if "logLevel" in doc and doc["logLevel"] is not None:
        if not isinstance(doc["logLevel"], str) or doc["logLevel"] not in LOG_LEVELS:
            raise ValueError("logLevel is invalid")
    if "maxLogStorageMiB" in doc:
        value = doc["maxLogStorageMiB"]
        if type(value) is not int or not 1 <= value <= 4096:
            raise ValueError("maxLogStorageMiB is invalid")
    if "locale" in doc:
        if not isinstance(doc["locale"], str) or doc["locale"] not in LOCALES:
            raise ValueError("locale is invalid")
    if "safeMode" in doc and type(doc["safeMode"]) is not bool:
        raise ValueError("safeMode must be boolean")
    if "useTextIcon" in doc and type(doc["useTextIcon"]) is not bool:
        raise ValueError("useTextIcon must be boolean")
    for field in BOOLEAN_V1_FIELDS:
        if field in doc and type(doc[field]) is not bool:
            raise ValueError(field + " must be boolean")
    if "hooks" in doc:
        hooks = doc["hooks"]
        if not isinstance(hooks, dict) or set(hooks) - HOOK_FIELDS:
            raise ValueError("hooks is invalid")
        for field in ("disabledIds", "denylistedClasses"):
            if field in hooks:
                require_string_array(hooks[field], "hooks." + field)
        if "startup" in hooks:
            startup = hooks["startup"]
            if not isinstance(startup, dict) or set(startup) - STARTUP_FIELDS:
                raise ValueError("hooks.startup is invalid")
            if any(type(value) is not bool for value in startup.values()):
                raise ValueError("hooks.startup values must be boolean")
    if "launcher" in doc:
        launcher = doc["launcher"]
        if not isinstance(launcher, dict) or set(launcher) - LAUNCHER_FIELDS:
            raise ValueError("launcher is invalid")
        if "cubismJvm" in launcher:
            if (
                not isinstance(launcher["cubismJvm"], str)
                or launcher["cubismJvm"] not in CUBISM_JVMS
            ):
                raise ValueError("launcher.cubismJvm is invalid")
        if "gc" in launcher:
            if not isinstance(launcher["gc"], str) or launcher["gc"] not in GC_MODES:
                raise ValueError("launcher.gc is invalid")
        if "memoryProfile" in launcher:
            if (
                not isinstance(launcher["memoryProfile"], str)
                or launcher["memoryProfile"] not in MEMORY_PROFILES
            ):
                raise ValueError("launcher.memoryProfile is invalid")
        for field in BOOLEAN_LAUNCHER_FIELDS:
            if field in launcher and type(launcher[field]) is not bool:
                raise ValueError("launcher." + field + " must be boolean")
        if "graalVmPath" in launcher:
            path = launcher["graalVmPath"]
            if (
                not isinstance(path, str)
                or not path.strip()
                or len(path) > 4096
                or any(ord(character) < 0x20 for character in path)
            ):
                raise ValueError("launcher.graalVmPath is invalid")
    if "textureAtlas" in doc:
        atlas = doc["textureAtlas"]
        if not isinstance(atlas, dict) or set(atlas) - TEXTURE_ATLAS_FIELDS:
            raise ValueError("textureAtlas is invalid")
        if "algorithmId" in atlas:
            algorithm = atlas["algorithmId"]
            if algorithm is not None and (not isinstance(algorithm, str) or not algorithm.strip()):
                raise ValueError("textureAtlas.algorithmId is invalid")
        if "parallel" in atlas and type(atlas["parallel"]) is not bool:
            raise ValueError("textureAtlas.parallel must be boolean")
    if "guide" in doc:
        guide = doc["guide"]
        if not isinstance(guide, dict) or set(guide) - GUIDE_FIELDS:
            raise ValueError("guide is invalid")
        if "showOnStartup" in guide and type(guide["showOnStartup"]) is not bool:
            raise ValueError("guide.showOnStartup must be boolean")
    return doc


def _valid_graal_path(value):
    return (
        isinstance(value, str)
        and value.strip()
        and len(value) <= 4096
        and not any(ord(character) < 0x20 for character in value)
    )


def _string_list_or_none(value):
    if not isinstance(value, list) or any(not isinstance(item, str) for item in value):
        return None
    return list(value)


def normalize_v1(doc):
    """Tolerant normalization: promote any parseable own document to current v1.

    Carry over valid known field values; drop unknown fields and invalid values instead of
    rejecting; promote legacy root cubismJvm/graalVmPath into launcher (launcher wins). Fail
    closed only when format explicitly names another product. Result must pass full v1 checks."""
    if not isinstance(doc, dict):
        raise ValueError("runtime config root must be an object")
    if isinstance(doc.get("format"), str) and doc["format"] != "turboism.runtime.config":
        raise ValueError("foreign config format")
    normalized = {
        "format": "turboism.runtime.config",
        "schemaVersion": CURRENT_SCHEMA,
    }
    if (
        type(doc.get(OPTIMIZATION_DEFAULTS_VERSION_FIELD)) is int
        and doc[OPTIMIZATION_DEFAULTS_VERSION_FIELD] >= 1
    ):
        normalized[OPTIMIZATION_DEFAULTS_VERSION_FIELD] = doc[OPTIMIZATION_DEFAULTS_VERSION_FIELD]
    worktree = doc.get("worktreeId")
    normalized["worktreeId"] = (
        worktree
        if isinstance(worktree, str) and re.fullmatch(r"[a-z][a-z0-9-]{2,63}", worktree)
        else "turboism-runtime"
    )
    dirs = _string_list_or_none(doc.get("pluginDirs"))
    if dirs is None:
        normalized["pluginDirs"] = ["plugins"]
    else:
        normalized["pluginDirs"] = [
            p for p in dirs if not p.startswith("/") and not p.startswith("\\\\") and ".." not in p
        ]
    disabled = _string_list_or_none(doc.get("disabledPlugins"))
    if disabled is not None:
        normalized["disabledPlugins"] = [i for i in disabled if i != ""]
    if isinstance(doc.get("logLevel"), str) and doc["logLevel"] in LOG_LEVELS:
        normalized["logLevel"] = doc["logLevel"]
    if type(doc.get("maxLogStorageMiB")) is int and 1 <= doc["maxLogStorageMiB"] <= 4096:
        normalized["maxLogStorageMiB"] = doc["maxLogStorageMiB"]
    if isinstance(doc.get("locale"), str) and doc["locale"] in LOCALES:
        normalized["locale"] = doc["locale"]
    for field in ("safeMode", "useTextIcon") + tuple(sorted(BOOLEAN_V1_FIELDS)):
        if type(doc.get(field)) is bool:
            normalized[field] = doc[field]
    if "diagnostics" in doc:
        normalized["diagnostics"] = doc["diagnostics"]
    if isinstance(doc.get("hooks"), dict):
        hooks = {}
        for field in ("disabledIds", "denylistedClasses"):
            values = _string_list_or_none(doc["hooks"].get(field))
            if values is not None:
                hooks[field] = values
        startup = doc["hooks"].get("startup")
        if isinstance(startup, dict):
            hooks["startup"] = {
                key: value
                for key, value in startup.items()
                if key in STARTUP_FIELDS and type(value) is bool
            }
        normalized["hooks"] = hooks
    if isinstance(doc.get("textureAtlas"), dict):
        atlas = {}
        if "algorithmId" in doc["textureAtlas"]:
            algorithm = doc["textureAtlas"]["algorithmId"]
            if algorithm is None or (isinstance(algorithm, str) and algorithm.strip()):
                atlas["algorithmId"] = algorithm
        if type(doc["textureAtlas"].get("parallel")) is bool:
            atlas["parallel"] = doc["textureAtlas"]["parallel"]
        normalized["textureAtlas"] = atlas
    if isinstance(doc.get("guide"), dict):
        guide = {}
        if type(doc["guide"].get("showOnStartup")) is bool:
            guide["showOnStartup"] = doc["guide"]["showOnStartup"]
        if guide:
            normalized["guide"] = guide
    launcher = {}
    source_launcher = doc.get("launcher")
    if isinstance(source_launcher, dict):
        cubism_jvm = source_launcher.get("cubismJvm")
        if isinstance(cubism_jvm, str) and cubism_jvm in CUBISM_JVMS:
            launcher["cubismJvm"] = cubism_jvm
        if _valid_graal_path(source_launcher.get("graalVmPath")):
            launcher["graalVmPath"] = source_launcher["graalVmPath"]
        gc_mode = source_launcher.get("gc")
        if isinstance(gc_mode, str) and gc_mode in GC_MODES:
            launcher["gc"] = gc_mode
        profile = source_launcher.get("memoryProfile")
        if isinstance(profile, str) and profile in MEMORY_PROFILES:
            launcher["memoryProfile"] = profile
        for field in BOOLEAN_LAUNCHER_FIELDS:
            if type(source_launcher.get(field)) is bool:
                launcher[field] = source_launcher[field]
    for field in LEGACY_ROOT_LAUNCHER_FIELDS:
        if field in doc and field not in launcher:
            value = doc[field]
            ok = (
                (isinstance(value, str) and value in CUBISM_JVMS)
                if field == "cubismJvm"
                else _valid_graal_path(value)
            )
            if ok:
                launcher[field] = value
    if launcher:
        normalized["launcher"] = launcher
    return validate_v1(normalized)


def _has_enabled_optimization(doc):
    for field in ROOT_OPTIMIZATION_FIELDS:
        if doc.get(field) is True:
            return True
    launcher = doc.get("launcher")
    if isinstance(launcher, dict):
        for field in BOOLEAN_LAUNCHER_FIELDS - {"zgc"}:
            if launcher.get(field) is True:
                return True
    return False


def _is_explicit_off_preset(doc):
    launcher = doc.get("launcher")
    return (
        doc.get("atlasLoading") is False
        and isinstance(launcher, dict)
        and launcher.get("modelUpdateSkip") is False
        and not _has_enabled_optimization(doc)
    )


def _optimization_defaults_version(doc):
    if not isinstance(doc, dict):
        return UNVERSIONED_OPTIMIZATION_DEFAULTS_VERSION
    raw = doc.get(OPTIMIZATION_DEFAULTS_VERSION_FIELD)
    if type(raw) is not int or raw < V1_OPTIMIZATION_DEFAULTS_VERSION:
        return UNVERSIONED_OPTIMIZATION_DEFAULTS_VERSION
    return raw


def migrate_optimization_defaults(doc):
    """Upgrade legacy optimization defaults in ``doc`` in place and return whether it changed."""
    if not isinstance(doc, dict):
        return False
    version = _optimization_defaults_version(doc)
    if version >= CURRENT_OPTIMIZATION_DEFAULTS_VERSION:
        return False
    explicit_off = _is_explicit_off_preset(doc)
    if (
        version < V1_OPTIMIZATION_DEFAULTS_VERSION
        and not explicit_off
        and not _has_enabled_optimization(doc)
    ):
        return False
    launcher = dict(doc["launcher"]) if isinstance(doc.get("launcher"), dict) else {}
    if explicit_off:
        for field in ROOT_OPTIMIZATION_FIELDS:
            if type(doc.get(field)) is not bool:
                doc[field] = False
        for field in BOOLEAN_LAUNCHER_FIELDS - {"zgc"}:
            if type(launcher.get(field)) is not bool:
                launcher[field] = False
        if launcher:
            doc["launcher"] = launcher
    elif version == V1_OPTIMIZATION_DEFAULTS_VERSION:
        if launcher.get(MESA_GL_THREAD_FIELD) is False:
            launcher[MESA_GL_THREAD_FIELD] = True
        for field in V2_PROMOTED_DEFAULT_OFF_FIELDS:
            if launcher.get(field) is False:
                launcher[field] = True
        if launcher:
            doc["launcher"] = launcher
    elif version == V2_OPTIMIZATION_DEFAULTS_VERSION:
        for field in V2_PROMOTED_DEFAULT_OFF_FIELDS:
            if launcher.get(field) is False:
                launcher[field] = True
        if launcher:
            doc["launcher"] = launcher
    elif launcher:
        for field in LEGACY_PROMOTED_DEFAULT_OFF_FIELDS:
            if launcher.get(field) is False:
                launcher[field] = True
        doc["launcher"] = launcher
    doc[OPTIMIZATION_DEFAULTS_VERSION_FIELD] = CURRENT_OPTIMIZATION_DEFAULTS_VERSION
    return True


def desired_disabled(doc, mode="full", unchecked=None, bundled_ids=BUNDLED_IDS):
    """Compute the sorted ``disabledPlugins`` list for an installer ``mode`` and selection."""
    existing = list(doc.get("disabledPlugins", []))
    require_string_array(existing, "disabledPlugins")
    requested = set(unchecked or [])
    if not requested <= set(bundled_ids):
        raise ValueError("unchecked plugin is not bundled")
    if mode == "thin":
        # A thin install owns no bundled plugin, so it only prunes retired ids.
        return sorted(set(existing) - set(RETIRED_IDS))
    # A full install applies the page selection: a checked bundled id is enabled, an
    # unchecked one is disabled, and ids outside the bundle keep their current state.
    return sorted((set(existing) - set(bundled_ids) - set(RETIRED_IDS)) | requested)


def installer_write_config(mode, unchecked, existing_text, bundled_ids=BUNDLED_IDS):
    """Mirror pre-install SecConfig: validate/migrate then apply selection; installer updates only disabledPlugins."""
    current = None
    if existing_text is None:
        document = {
            "format": "turboism.runtime.config",
            "schemaVersion": CURRENT_SCHEMA,
            OPTIMIZATION_DEFAULTS_VERSION_FIELD: CURRENT_OPTIMIZATION_DEFAULTS_VERSION,
            "worktreeId": "turboism-runtime",
            "pluginDirs": ["plugins"],
            "useTextIcon": False,
            "guide": {"showOnStartup": True},
            "launcher": {"cubismJvm": "bundled"},
        }
    else:
        document = json.loads(existing_text)
        try:
            validate_v1(document)
            current = json.loads(existing_text)
        except ValueError:
            document = normalize_v1(document)

    defaults_migrated = migrate_optimization_defaults(document)
    disabled = desired_disabled(document, mode, unchecked, bundled_ids)
    updated = dict(document)
    if disabled:
        updated["disabledPlugins"] = disabled
    else:
        updated.pop("disabledPlugins", None)
    validate_v1(updated)

    if (
        current is not None
        and not defaults_migrated
        and sorted(set(current.get("disabledPlugins", []))) == disabled
    ):
        return existing_text
    return json.dumps(updated, ensure_ascii=False, separators=(",", ":")) + "\r\n"


PRE_NORMALIZE_BACKUP = "config.json.corrupt.bak"


def installer_write_config_with_backup(mode, unchecked, existing_text, bundled_ids=BUNDLED_IDS):
    """Mirror SecConfig pre-normalization backup: keep one snapshot only when normalization overwrites
    existing config.json. Returns (written text, backup bytes or None); neither current v1
    updates nor fresh template creation produce config.json.corrupt.bak."""
    output = installer_write_config(mode, unchecked, existing_text, bundled_ids)
    if existing_text is None:
        return output, None
    try:
        validate_v1(json.loads(existing_text))
    except ValueError:
        return output, existing_text
    return output, None


def nsis_jars_after(mode, prev_jars):
    """Mirror NSIS upgrade: Full retires legacy official JARs and installs all current plugins;
    Thin installer skips retirement and writes no new JARs (plugins/ stays intact)."""
    if mode in ("thin", "lite"):
        return sorted(prev_jars)
    retained = [module for module in prev_jars if module not in RETIRED_MODULES]
    if mode == "full":
        return sorted(set(retained) | set(BUNDLED_MODULES))
    return sorted(retained)


def uninstall_statements():
    """Return non-empty, non-comment Uninstall Section statements as (line_number, text) in order."""
    lines = INSTALLER_NSI.read_text(encoding="utf-8").splitlines()
    start = next(i for i, line in enumerate(lines) if line.strip() == 'Section "Uninstall"')
    end = next(i for i in range(start + 1, len(lines)) if lines[i].strip() == "SectionEnd")
    return [
        (i + 1, line.strip())
        for i, line in enumerate(lines[start + 1 : end])
        if line.strip() and not line.strip().startswith(";")
    ]


def find_stmt(texts, pred):
    """Return the index of the first statement in ``texts`` matching ``pred``, or ``None``."""
    for i, t in enumerate(texts):
        if pred(t):
            return i
    return None


def ps_function_body(text, name):
    """Return the body of a top-level PowerShell function up to the next top-level function."""
    start = text.index("function " + name)
    end = text.find("\nfunction ", start + 1)
    return text[start:] if end == -1 else text[start:end]
