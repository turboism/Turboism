#!/usr/bin/env python3
"""Unit verification of config.json lifecycle and Full/Thin plugin payload semantics.

This script mirrors the configuration policy of installer.nsi and configure_turboism.ps1:
  - Config validation, migration, and plugin selection commit precede any permanent payload write;
  - Fresh installs create config.json from the current template and write disabledPlugins from selection;
  - Existing current v1 configs update only disabledPlugins while preserving other valid user fields;
  - Other parseable own documents (legacy/future schemaVersion, unknown fields, invalid values)
    normalize to v1: valid known values carry over, others are dropped, then selection applies;
  - Fail closed only when format explicitly names another product or the file is corrupt/oversized/unparseable;
  - Full installs always carry all bundled plugin JARs; Thin installs write no new JARs and disable all bundled plugins;
  - Uninstall fail-closed cleanup ordering and exact LICENSE deletion remain unchanged.

The release plugin manifest defines the expected payload and installer selections.
Synthetic fixtures use independent module names because plugin descriptors define the actual IDs.
"""

import json
import sys
from pathlib import Path

_THIS_DIR = str(Path(__file__).resolve().parent)
if _THIS_DIR not in sys.path:
    sys.path.insert(0, _THIS_DIR)

from config_merge_installer_contracts import (
    check_config_migration_contract,
    check_configurator_flow_contract,
    check_java_installer_docs_contract,
    check_managed_graal_installer_contract,
    check_nsis_retirement_contract,
    check_pre_normalize_backup_contract,
)
from config_merge_payload_contracts import (
    check_eula_contract,
    check_explicit_java_validation_contract,
    check_graal_fallback_contract,
    check_icon_contract,
    check_jar_payload_contract,
    check_launcher_and_shortcut_contract,
    check_plugin_selection_page_contract,
    check_safe_mode_and_crash_recovery_contract,
    check_uninstall_config_option,
    check_uninstall_postcondition,
)
from config_merge_schema import (
    ACP_ID,
    BUNDLED_IDS,
    BUNDLED_MODULES,
    CURRENT_OPTIMIZATION_DEFAULTS_VERSION,
    LEGACY_PROMOTED_DEFAULT_OFF_FIELDS,
    MEMORY_PROFILES,
    OPTIMIZATION_DEFAULTS_VERSION_FIELD,
    RETIRED_MODULES,
    UNRELATED,
    V1_OPTIMIZATION_DEFAULTS_VERSION,
    check,
    installer_write_config,
    installer_write_config_with_backup,
    nsis_jars_after,
    validate_v1,
)


def _verify_basic_selection_and_v0_cases(a: str, c: str) -> tuple[str, str]:
    """Verify fresh Full/Thin selection and v0 migration config merge cases (T1-T6)."""
    # T1: A fresh Full installation uses bundled Java without disabledPlugins.
    out = installer_write_config("full", [], None)
    doc = json.loads(out)
    check(
        "T1 template fields",
        doc["worktreeId"] == "turboism-runtime"
        and doc["pluginDirs"] == ["plugins"]
        and doc["format"] == "turboism.runtime.config"
        and doc["schemaVersion"] == 1
        and doc.get(OPTIMIZATION_DEFAULTS_VERSION_FIELD) == CURRENT_OPTIMIZATION_DEFAULTS_VERSION
        and doc["launcher"] == {"cubismJvm": "bundled"}
        and doc["useTextIcon"] is False
        and doc["guide"] == {"showOnStartup": True},
    )
    check("T1 no disabledPlugins", "disabledPlugins" not in doc)

    # T2: Full with 2 plugins unselected and no existing config writes the list in ascending order
    out = installer_write_config("full", [c, a], None)
    doc = json.loads(out)
    check("T2 ascending order", doc["disabledPlugins"] == [a, c], str(doc.get("disabledPlugins")))
    # T2b: the JSON array shape holds no extra quote around the brackets, quotes each item once, and separates items with ","
    expected_fragment = '"disabledPlugins":["' + a + '","' + c + '"]'
    check(
        'T2b JSON array shape (no extra quotes, "," separated)',
        expected_fragment in out,
        f"fragment={expected_fragment}" + f" out={out[:160]}",
    )

    # T10: the onboarding state must survive an installer upgrade, because a lost state shows the once-only onboarding again.
    current_guide = (
        '{"format":"turboism.runtime.config","schemaVersion":1,'
        '"worktreeId":"guide-test","disabledPlugins":[],'
        '"guide":{"showOnStartup":false}}'
    )
    out = installer_write_config("full", [a], current_guide)
    check(
        "T10 current v1 update preserves guide state",
        json.loads(out)["guide"] == {"showOnStartup": False},
    )
    legacy_guide = '{"worktreeId":"legacy-guide","guide":{"showOnStartup":false},"future":1}'
    out = installer_write_config("full", [], legacy_guide)
    check(
        "T10 normalization preserves guide state",
        json.loads(out)["guide"] == {"showOnStartup": False},
    )
    out = installer_write_config("full", [], '{"guide":{"showOnStartup":"no"}}')
    check("T10 invalid guide state dropped", "guide" not in json.loads(out))

    # T3: a Full install applies the current selection: a checked bundled plugin is enabled
    # and an unrelated disabled id survives.
    existing = json.dumps(
        {
            "format": "turboism.runtime.config",
            "schemaVersion": 1,
            "worktreeId": "user-runtime",
            "pluginDirs": ["custom"],
            "disabledPlugins": [a, UNRELATED],
            "logLevel": "DEBUG",
            "useTextIcon": True,
        },
        indent=2,
    )
    out = installer_write_config("full", [], existing)
    doc = json.loads(out)
    check(
        "T3 current schema checked bundled plugin enabled",
        doc["disabledPlugins"] == [UNRELATED],
        str(doc.get("disabledPlugins")),
    )
    check(
        "T3 current schema preserves other user fields",
        doc["worktreeId"] == "user-runtime"
        and doc["pluginDirs"] == ["custom"]
        and doc["logLevel"] == "DEBUG"
        and doc["useTextIcon"] is True,
    )

    # T3b: a default all-checked Full install no longer keeps acp disabled.
    acp_bundled = BUNDLED_IDS + [ACP_ID]
    acp_disabled = json.dumps(
        {
            "format": "turboism.runtime.config",
            "schemaVersion": 1,
            "worktreeId": "acp-default",
            "disabledPlugins": [ACP_ID, UNRELATED],
        },
        indent=2,
    )
    out = installer_write_config("full", [], acp_disabled, bundled_ids=acp_bundled)
    doc = json.loads(out)
    check(
        "T3b default full enables acp",
        ACP_ID not in doc.get("disabledPlugins", []),
        str(doc.get("disabledPlugins")),
    )
    check(
        "T3b default full keeps an unrelated disabled plugin",
        UNRELATED in doc.get("disabledPlugins", []),
        str(doc.get("disabledPlugins")),
    )

    # T3c: an unchecked bundled plugin is still disabled.
    out = installer_write_config("full", [ACP_ID], None, bundled_ids=acp_bundled)
    doc = json.loads(out)
    check(
        "T3c unchecked acp is disabled",
        doc["disabledPlugins"] == [ACP_ID],
        str(doc.get("disabledPlugins")),
    )

    # T4: a Thin update keeps the existing disabledPlugins and also keeps an unrelated disabled entry and the other fields.
    out = installer_write_config("thin", [], existing)
    doc = json.loads(out)
    check(
        "T4 Thin update preserves existing disabledPlugins",
        doc["disabledPlugins"] == sorted([a, UNRELATED]),
    )
    check(
        "T4 Thin update preserves other user fields",
        doc["worktreeId"] == "user-runtime" and doc["pluginDirs"] == ["custom"],
    )

    # T5: fresh Thin install writes no disabledPlugins.
    out = installer_write_config("thin", [], None)
    doc = json.loads(out)
    check(
        "T5 fresh thin has no disabledPlugins",
        "disabledPlugins" not in doc or doc["disabledPlugins"] == [],
        str(doc.get("disabledPlugins")),
    )

    # T6: a schema-less v0 document migrates to v1, keeps known settings, and applies the selection.
    legacy = json.dumps(
        {
            "worktreeId": "legacy-runtime",
            "pluginDirs": ["custom"],
            "disabledPlugins": [a, UNRELATED],
            "logLevel": "DEBUG",
            "useTextIcon": True,
            "cubismJvm": "bundled",
        }
    )
    out = installer_write_config("full", [], legacy)
    doc = json.loads(out)
    check(
        "T6 v0 migrates to current schema",
        doc["format"] == "turboism.runtime.config" and doc["schemaVersion"] == 1,
    )
    check(
        "T6 v0 preserves user settings",
        doc["worktreeId"] == "legacy-runtime"
        and doc["pluginDirs"] == ["custom"]
        and doc["logLevel"] == "DEBUG"
        and doc["useTextIcon"] is True,
    )
    check(
        "T6 v0 checked bundled plugin enabled",
        doc["disabledPlugins"] == [UNRELATED],
        str(doc.get("disabledPlugins")),
    )
    check("T6 v0 JVM field migrated into launcher", doc["launcher"]["cubismJvm"] == "bundled")
    return existing, legacy


def _verify_normalization_and_fail_closed_cases(a: str, c: str, existing: str, legacy: str) -> None:
    """Verify unknown-field normalization and foreign-format fail-closed cases (T7-T8b)."""
    # T7: normalization drops an unknown field instead of failing closed.
    out = installer_write_config("full", [], '{"legacyUnknown":true}')
    doc = json.loads(out)
    check(
        "T7 unknown field dropped and normalized to v1",
        "legacyUnknown" not in doc
        and doc["schemaVersion"] == 1
        and doc["format"] == "turboism.runtime.config",
    )

    # T8: a future or illegal schemaVersion normalizes to the current version instead of refusing the installation.
    out = installer_write_config(
        "full",
        [],
        '{"format":"turboism.runtime.config","schemaVersion":2,'
        '"worktreeId":"future-test","futureField":true}',
    )
    doc = json.loads(out)
    check(
        "T8 future schema normalized to v1",
        doc["schemaVersion"] == 1
        and "futureField" not in doc
        and doc["worktreeId"] == "future-test",
    )

    for label, schema in (("string", '"1"'), ("float", "1.0")):
        out = installer_write_config(
            "full",
            [],
            '{"format":"turboism.runtime.config","schemaVersion":'
            + schema
            + ',"worktreeId":"token-test"}',
        )
        doc = json.loads(out)
        check(
            "T8 schemaVersion " + label + " token normalized",
            doc["schemaVersion"] == 1 and doc["worktreeId"] == "token-test",
        )

    # T8b: only a document that explicitly declares another product format still fails closed.
    try:
        installer_write_config("full", [], '{"format":"other.runtime.config","schemaVersion":1}')
        check("T8b foreign format fails closed", False)
    except ValueError:
        check("T8b foreign format fails closed", True)

    # T9: a current v1 document normalizes both an unknown field and an illegal known value, so a legal value carries over and the rest is dropped.
    invalid_current = (
        '{"format":"turboism.runtime.config","schemaVersion":1,'
        '"worktreeId":"current-test","futureCurrentField":true,'
        '"logLevel":"DEBUG"}'
    )
    out = installer_write_config("full", [a], invalid_current)
    doc = json.loads(out)
    check(
        "T9 current schema unknown field dropped",
        "futureCurrentField" not in doc
        and doc["worktreeId"] == "current-test"
        and doc["logLevel"] == "DEBUG"
        and doc["disabledPlugins"] == [a],
    )
    for label, legacy_invalid, field in (
        ("logLevel", '{"logLevel":"BOGUS"}', "logLevel"),
        ("safeMode type", '{"safeMode":"false"}', "safeMode"),
        ("useTextIcon type", '{"useTextIcon":"false"}', "useTextIcon"),
        ("launcher enum", '{"cubismJvm":"other"}', "launcher"),
        ("pluginDirs type", '{"pluginDirs":"plugins"}', None),
    ):
        out = installer_write_config("full", [], legacy_invalid)
        doc = json.loads(out)
        if field is None:
            ok = doc["pluginDirs"] == ["plugins"]
        elif field == "launcher":
            ok = "launcher" not in doc or "cubismJvm" not in doc.get("launcher", {})
        else:
            ok = field not in doc
        check("T9 invalid " + label + " dropped and normalized", ok and doc["schemaVersion"] == 1)

    # T9b: a normalization that overwrites an existing config.json keeps one pre-normalization mirror, while a current v1 document and a fresh install produce none.
    out, backup = installer_write_config_with_backup("full", [a], invalid_current)
    check(
        "T9b normalization preserves pre-normalize backup",
        backup == invalid_current and "futureCurrentField" not in out,
    )
    out, backup = installer_write_config_with_backup("full", [c], existing)
    check("T9b current v1 selection update creates no backup", backup is None and out != existing)
    out, backup = installer_write_config_with_backup("full", [], legacy)
    check(
        "T9b v0 migration preserves pre-normalize backup",
        backup == legacy and json.loads(out)["schemaVersion"] == 1,
    )
    out, backup = installer_write_config_with_backup("full", [], None)
    check("T9b fresh install creates no backup", backup is None)


def _verify_optimization_migration_cases(a: str, c: str) -> tuple[str, list[str]]:
    """Verify optimizationDefaultsVersion migration cases (TM1-TM6)."""
    # TM1: Real v0.70.2 Settings-saved config (16 promoted keys persisted false alongside enabled
    # pre-existing optimizations) promotes the 16 keys, preserves default-off/unrelated opt-outs,
    # records optimizationDefaultsVersion=3, and creates no corrupt backup.
    v0702_launcher = {
        "cubismJvm": "graalvm",
        "modelUpdateSkip": True,
        "uploadElision": False,  # explicit user opt-out of a pre-existing default-ON switch
        "meshSetupElision": True,
        "uniformLocationCache": False,
        "warpPositionProjection": False,
        "asyncReadback": False,
    }
    for key in LEGACY_PROMOTED_DEFAULT_OFF_FIELDS:
        v0702_launcher[key] = False
    v0702_saved = json.dumps(
        {
            "format": "turboism.runtime.config",
            "schemaVersion": 1,
            "worktreeId": "turboism-runtime",
            "pluginDirs": ["plugins"],
            "atlasLoading": True,
            "launcher": v0702_launcher,
        }
    )
    out, backup = installer_write_config_with_backup("full", [], v0702_saved)
    doc = json.loads(out)
    check("TM1 v0.70.2 migration creates no corrupt backup", backup is None)
    check(
        "TM1 v0.70.2 migration records defaults version",
        doc.get(OPTIMIZATION_DEFAULTS_VERSION_FIELD) == CURRENT_OPTIMIZATION_DEFAULTS_VERSION,
    )
    check(
        "TM1 all 16 promoted keys become True",
        all(doc["launcher"].get(key) is True for key in LEGACY_PROMOTED_DEFAULT_OFF_FIELDS),
    )
    check(
        "TM1 pre-existing opt-out and default-off keys remain False",
        doc["launcher"]["uploadElision"] is False
        and doc["launcher"]["uniformLocationCache"] is False
        and doc["launcher"]["warpPositionProjection"] is False
        and doc["launcher"]["asyncReadback"] is False,
    )

    # TM2: Explicit OFF preset (modelUpdateSkip=False, atlasLoading=False, zero True flags)
    # stays disabled across all switches and still records optimizationDefaultsVersion=2.
    off_launcher = {"cubismJvm": "graalvm", "modelUpdateSkip": False}
    for key in LEGACY_PROMOTED_DEFAULT_OFF_FIELDS:
        off_launcher[key] = False
    v0702_off = json.dumps(
        {
            "format": "turboism.runtime.config",
            "schemaVersion": 1,
            "worktreeId": "turboism-runtime",
            "pluginDirs": ["plugins"],
            "atlasLoading": False,
            "launcher": off_launcher,
        }
    )
    out_off, backup_off = installer_write_config_with_backup("full", [], v0702_off)
    doc_off = json.loads(out_off)
    check("TM2 OFF preset migration creates no corrupt backup", backup_off is None)
    check(
        "TM2 OFF preset preserves all false flags and sets defaults version",
        doc_off.get(OPTIMIZATION_DEFAULTS_VERSION_FIELD) == CURRENT_OPTIMIZATION_DEFAULTS_VERSION
        and all(doc_off["launcher"].get(key) is False for key in LEGACY_PROMOTED_DEFAULT_OFF_FIELDS)
        and doc_off["launcher"].get("warpDeformEditAcceleration") is False
        and doc_off.get("atlasInteractiveRender") is False,
    )

    # TM3: Post-migration explicit false opt-out stays false idempotently.
    doc["launcher"]["warpGridInterpolation"] = False
    doc["launcher"]["mesaGlThread"] = False
    post_migration = json.dumps(doc)
    re_upgraded = installer_write_config("full", [], post_migration)
    re_doc = json.loads(re_upgraded)
    check(
        "TM3 post-migration explicit false opt-out never re-flips to True",
        re_upgraded == post_migration
        and re_doc["launcher"]["warpGridInterpolation"] is False
        and re_doc["launcher"]["mesaGlThread"] is False
        and re_doc[OPTIMIZATION_DEFAULTS_VERSION_FIELD] == CURRENT_OPTIMIZATION_DEFAULTS_VERSION,
    )

    # TM4: v0.70.3-beta.3 (optimizationDefaultsVersion=1) promotes ONLY mesaGlThread while
    # keeping all other explicit v1 opt-outs verbatim.
    v1_saved = json.dumps(
        {
            "format": "turboism.runtime.config",
            "schemaVersion": 1,
            OPTIMIZATION_DEFAULTS_VERSION_FIELD: V1_OPTIMIZATION_DEFAULTS_VERSION,
            "worktreeId": "turboism-runtime",
            "pluginDirs": ["plugins"],
            "atlasLoading": True,
            "launcher": {
                "cubismJvm": "graalvm",
                "modelUpdateSkip": True,
                "mesaGlThread": False,
                "shaderUniform": False,
                "matrixScratch": False,
                "uploadElision": False,
                "uniformLocationCache": False,
            },
        }
    )
    out_v1, backup_v1 = installer_write_config_with_backup("full", [], v1_saved)
    doc_v1 = json.loads(out_v1)
    check("TM4 v1 migration creates no corrupt backup", backup_v1 is None)
    check(
        "TM4 v1 migration promotes only mesaGlThread and records defaults version 2",
        doc_v1.get(OPTIMIZATION_DEFAULTS_VERSION_FIELD) == CURRENT_OPTIMIZATION_DEFAULTS_VERSION
        and doc_v1["launcher"].get("mesaGlThread") is True
        and doc_v1["launcher"].get("shaderUniform") is False
        and doc_v1["launcher"].get("matrixScratch") is False
        and doc_v1["launcher"].get("uploadElision") is False
        and doc_v1["launcher"].get("uniformLocationCache") is False,
    )

    # TM5: Minimal v1 config with mesaGlThread=False promotes mesaGlThread and stamps version 2.
    v1_minimal = json.dumps(
        {
            "format": "turboism.runtime.config",
            "schemaVersion": 1,
            OPTIMIZATION_DEFAULTS_VERSION_FIELD: V1_OPTIMIZATION_DEFAULTS_VERSION,
            "worktreeId": "turboism-runtime",
            "pluginDirs": ["plugins"],
            "launcher": {"cubismJvm": "graalvm", "mesaGlThread": False},
        }
    )
    doc_v1_min = json.loads(installer_write_config("full", [], v1_minimal))
    check(
        "TM5 minimal v1 config promotes mesaGlThread to True",
        doc_v1_min.get(OPTIMIZATION_DEFAULTS_VERSION_FIELD) == CURRENT_OPTIMIZATION_DEFAULTS_VERSION
        and doc_v1_min["launcher"].get("mesaGlThread") is True,
    )

    # TM6: v1 explicit OFF preset keeps mesaGlThread=False and stamps version 2.
    v1_off = json.dumps(
        {
            "format": "turboism.runtime.config",
            "schemaVersion": 1,
            OPTIMIZATION_DEFAULTS_VERSION_FIELD: V1_OPTIMIZATION_DEFAULTS_VERSION,
            "worktreeId": "turboism-runtime",
            "pluginDirs": ["plugins"],
            "atlasLoading": False,
            "launcher": {
                "cubismJvm": "graalvm",
                "modelUpdateSkip": False,
                "mesaGlThread": False,
                "shaderUniform": False,
            },
        }
    )
    out_v1_off, backup_v1_off = installer_write_config_with_backup("full", [], v1_off)
    doc_v1_off = json.loads(out_v1_off)
    check("TM6 v1 OFF preset migration creates no corrupt backup", backup_v1_off is None)
    check(
        "TM6 v1 OFF preset keeps mesaGlThread=False and stamps version 3",
        doc_v1_off.get(OPTIMIZATION_DEFAULTS_VERSION_FIELD) == CURRENT_OPTIMIZATION_DEFAULTS_VERSION
        and doc_v1_off["launcher"].get("mesaGlThread") is False
        and doc_v1_off["launcher"].get("shaderUniform") is False
        and doc_v1_off["launcher"].get("warpDeformEditAcceleration") is False
        and doc_v1_off.get("atlasInteractiveRender") is False,
    )

    # TM7: v2 config promotes ONLY incrementalUpdate + incrementalUpdateAffecters and preserves other opt-outs.
    v2_saved = json.dumps(
        {
            "format": "turboism.runtime.config",
            "schemaVersion": 1,
            OPTIMIZATION_DEFAULTS_VERSION_FIELD: 2,
            "worktreeId": "turboism-runtime",
            "pluginDirs": ["plugins"],
            "atlasLoading": True,
            "launcher": {
                "cubismJvm": "graalvm",
                "modelUpdateSkip": True,
                "incrementalUpdate": False,
                "incrementalUpdateAffecters": False,
                "mesaGlThread": False,
                "uploadElision": False,
            },
        }
    )
    out_v2, backup_v2 = installer_write_config_with_backup("full", [], v2_saved)
    doc_v2 = json.loads(out_v2)
    check("TM7 v2 migration creates no corrupt backup", backup_v2 is None)
    check(
        "TM7 v2 migration promotes incrementalUpdate + incrementalUpdateAffecters and stamps version 3",
        doc_v2.get(OPTIMIZATION_DEFAULTS_VERSION_FIELD) == CURRENT_OPTIMIZATION_DEFAULTS_VERSION
        and doc_v2["launcher"].get("incrementalUpdate") is True
        and doc_v2["launcher"].get("incrementalUpdateAffecters") is True
        and doc_v2["launcher"].get("mesaGlThread") is False
        and doc_v2["launcher"].get("uploadElision") is False,
    )

    # ---- Plugin payload inventory simulation of the hidden payload section and the checkbox semantics ----
    # TI1: a fresh partial Full install with {a, c} unselected installs every JAR and writes disabledPlugins=[a,c]
    jars = nsis_jars_after("full", [])
    check("TI1 Full installs all JARs", jars == BUNDLED_MODULES, str(jars))
    out = installer_write_config("full", [a, c], None)
    doc = json.loads(out)
    check(
        "TI1 disabledPlugins == unchecked",
        doc["disabledPlugins"] == [a, c],
        str(doc.get("disabledPlugins")),
    )
    return out, jars


def _verify_payload_and_enum_cases(a: str, out: str, jars: list[str]) -> None:
    """Verify installer payload simulation and enum parity cases (TI2-TI3)."""
    # TI2: a later Full update lays every JAR and applies the current selection, so the two
    # previously unchecked bundled plugins become enabled again.
    out = installer_write_config("full", [], out)
    doc = json.loads(out)
    jars = nsis_jars_after("full", jars)
    check("TI2 updated JAR inventory complete", jars == BUNDLED_MODULES, str(jars))
    check(
        "TI2 update re-enables checked bundled plugins",
        doc.get("disabledPlugins", []) == [],
        str(doc.get("disabledPlugins")),
    )

    # TI2b: a legacy v0 config also has its checked bundled id enabled.
    existing = '{"disabledPlugins": ["' + a + '","' + UNRELATED + '"]}'
    out = installer_write_config("full", [], existing)
    doc = json.loads(out)
    check(
        "TI2b v0 migration enables checked bundled plugin",
        doc["disabledPlugins"] == [UNRELATED],
        str(doc.get("disabledPlugins")),
    )

    # TI3: fresh Thin -> no plugin JARs; no disabledPlugins
    jars = nsis_jars_after("thin", [])
    check("TI3 fresh Thin has no plugin JARs", jars == [], str(jars))
    out = installer_write_config("thin", [], None)
    doc = json.loads(out)
    check(
        "TI3 fresh Thin has no disabledPlugins",
        "disabledPlugins" not in doc or doc["disabledPlugins"] == [],
        str(doc.get("disabledPlugins")),
    )

    # TI4: Full to Thin writes no new JAR, keeps the plugins directory unchanged, and keeps the existing disabledPlugins.
    jars = nsis_jars_after("thin", BUNDLED_MODULES)
    check(
        "TI4 Full->Thin writes no new JARs (existing JARs stay on disk)",
        jars == BUNDLED_MODULES,
        str(jars),
    )
    existing = json.dumps(
        {
            "format": "turboism.runtime.config",
            "schemaVersion": 1,
            "worktreeId": "turboism-runtime",
            "pluginDirs": ["plugins"],
            "disabledPlugins": [a],
        }
    )
    out = installer_write_config("thin", [], existing)
    doc = json.loads(out)
    check("TI4 Full->Thin preserves existing disabledPlugins", doc["disabledPlugins"] == [a])

    # TI5: in an NSIS upgrade, a Thin upgrade deletes no plugin, and a Full upgrade retires the historical module and lays down the full set.
    jars = nsis_jars_after("thin", RETIRED_MODULES + BUNDLED_MODULES + ["third-party"])
    check(
        "TI5 Thin upgrade keeps all existing plugin JARs (including unknown and third-party JARs)",
        jars == sorted(RETIRED_MODULES + BUNDLED_MODULES + ["third-party"]),
        str(jars),
    )
    jars = nsis_jars_after("full", RETIRED_MODULES + ["third-party"])
    check(
        "TI5 Full upgrade retires historical JARs, installs full set, and keeps unknown JARs",
        jars == sorted(BUNDLED_MODULES + ["third-party"]),
        str(jars),
    )

    # Output validity: schemaVersion/format intact
    for _label, item_out in [("T3", out)]:
        doc = json.loads(item_out)
        assert doc["format"] == "turboism.runtime.config" and doc["schemaVersion"] == 1

    # Keep the offline mirror aligned with both installer enum validators.
    template = json.loads((Path(__file__).parent / "config.template.json").read_text())
    for profile in sorted(MEMORY_PROFILES):
        candidate = json.loads(json.dumps(template))
        candidate["launcher"]["memoryProfile"] = profile
        check("memoryProfile accepted " + profile, validate_v1(candidate) == candidate)
    for bad_profile in (None, 42, True, "", "balanced4G", "extreme16g"):
        candidate = json.loads(json.dumps(template))
        candidate["launcher"]["memoryProfile"] = bad_profile
        try:
            validate_v1(candidate)
        except ValueError:
            check("invalid memoryProfile rejected " + repr(bad_profile), True)
        else:
            check("invalid memoryProfile rejected " + repr(bad_profile), False)


def main() -> None:
    """Run all Windows installer config-merge simulations and static contract checks."""
    a, c = BUNDLED_IDS[0], BUNDLED_IDS[2]
    existing, legacy = _verify_basic_selection_and_v0_cases(a, c)
    _verify_normalization_and_fail_closed_cases(a, c, existing, legacy)
    out, jars = _verify_optimization_migration_cases(a, c)
    _verify_payload_and_enum_cases(a, out, jars)
    check_nsis_retirement_contract()
    check_config_migration_contract()
    check_pre_normalize_backup_contract()
    check_java_installer_docs_contract()
    check_managed_graal_installer_contract()
    check_configurator_flow_contract()
    check_jar_payload_contract()
    check_plugin_selection_page_contract()
    check_icon_contract()
    check_launcher_and_shortcut_contract()
    check_eula_contract()
    check_graal_fallback_contract()
    check_uninstall_config_option()
    check_uninstall_postcondition()
    check_safe_mode_and_crash_recovery_contract()
    check_explicit_java_validation_contract()
    print("config merge + payload simulation + uninstall postcondition verified: all cases ok")


if __name__ == "__main__":
    main()
