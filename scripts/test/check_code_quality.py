#!/usr/bin/env python3
"""Reject undocumented public API, retired naming, direct EDT waits, and
literal control characters.

Usage: check_code_quality.py [repo-root] [--rules RULE[,RULE...]] [--report]
"""

from __future__ import annotations

import sys
from pathlib import Path

_THIS_DIR = str(Path(__file__).resolve().parent)
if _THIS_DIR not in sys.path:
    sys.path.insert(0, _THIS_DIR)
_SCRIPTS_DIR = str(Path(__file__).resolve().parents[1])
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)
_SDK_API_DIR = str(Path(__file__).resolve().parents[1] / "sdk-api")
if _SDK_API_DIR not in sys.path:
    sys.path.insert(0, _SDK_API_DIR)

from code_quality.common import (  # noqa: E402, F401
    ALL_RULES,
    ASSET_ROOT,
    CUBISM_VERSION_TOKEN,
    DOCLINT_RELAXATION_RE,
    EDT_DISPATCH_EXEMPT,
    EDT_DISPATCH_SCAN_ROOT,
    EDT_DISPATCH_TOKEN,
    GRANDFATHERED_ASSETS,
    JAVA_TYPE_DECLARATION,
    JAVADOC_BACKLOG_MAXIMUM,
    JAVADOC_KIND_TO_RULE,
    JAVADOC_MODULES,
    JAVADOC_PLUGIN_BACKLOG_PATH,
    JAVADOC_SCAN_RULES,
    PLUGIN_ROOT,
    PRODUCTION_ROOTS,
    RETIRED_ASSET_TOKENS,
    RUNTIME_JAVADOC_NAMED_SUBDOMAINS,
    RUNTIME_JAVADOC_SUBDOMAINS,
    SOURCE_SCAN_ROOTS,
    QualityToolError,
    _load_plugin_javadoc_backlogs,
    java_sources,
)
from code_quality.host_mapping import (  # noqa: E402, F401
    ADAPTER_CLASS_FOR_NAME_PATTERN,
    ADAPTER_CLASS_VALUE_PATTERN,
    ADAPTER_CTOR_DECL_PATTERN,
    ADAPTER_CUBISM_ROOT,
    ADAPTER_CUSTOM_CLASSLOADER_PATTERN,
    ADAPTER_DIRECT_REFLECTION_PATTERN,
    ADAPTER_LEGACY_REFLECT_FACADE_PATTERN,
    ADAPTER_METHOD_DECL_PATTERN,
    ADAPTER_REFLECTION_GUARDRAIL_ALLOWLIST_PATH,
    ADAPTER_SYS_PROPERTIES_PATTERN,
    ADAPTER_WEAK_REFLECTION_CACHE_PATTERN,
    CORE_REFLECT_ROOT,
    HOST_ASM_MEMBER_CALL_PATTERN,
    HOST_ASM_MEMBER_EQUALS_PATTERN,
    HOST_ASM_TYPE_CALL_PATTERN,
    HOST_ASM_VISITOR_CONTEXT_PATTERN,
    HOST_CLASS_CACHE_LOAD_METHODS,
    HOST_CLASS_LOAD_ARG0_CALL_PATTERN,
    HOST_CLASS_LOAD_ARG1_CALL_PATTERN,
    HOST_CLASS_REF_PATTERN,
    HOST_EXTERNALIZED_API_PATTERN,
    HOST_HANDLE_BINDER_DESCRIPTOR_METHODS,
    HOST_HANDLE_BINDER_MEMBER_METHODS,
    HOST_MAPPING_GENERATED_EXEMPT,
    HOST_MAPPING_GUARDRAIL_ALLOWLIST_PATH,
    HOST_NON_OBFUSCATED_SHORT_MEMBERS,
    HOST_NON_OBFUSCATED_SHORT_SEGMENTS,
    HOST_REFLECT_ACCESS_MEMBER_METHODS,
    HOST_REFLECT_HANDLES_CLASS_METHODS,
    HOST_REFLECT_HANDLES_MEMBER_METHODS,
    HOST_REFLECTION_ARG0_CALL_PATTERN,
    HOST_REFLECTION_ARG1_CALL_PATTERN,
    HOST_SHORT_JVM_DESCRIPTOR_CLASS_PATTERN,
    HOST_SHORT_MEMBER_LITERAL_EXPR,
    HOST_SHORT_OBFUSCATED_CLASS_PATTERN,
    HOST_SIMPLE_IDENT_EXPR,
    HOST_STANDARD_LIBRARY_MEMBER_NAMES,
    HOST_STATIC_MEMBER_STRING_CONST_PATTERN,
    HOST_STATIC_SHORT_CLASS_CONST_PATTERN,
    HOST_STATIC_SHORT_STRING_CONST_PATTERN,
    HOST_STRICT_BINDER_ARG1_CALL_PATTERN,
    HOST_STRING_LITERAL_EXPR,
    HOST_STRING_LITERAL_PATTERN,
    HOST_VERSION_BRANCH_PATTERN,
    _find_adapter_reflection_violations,
    _find_hardcoded_host_mappings,
    _format_member_hit,
    _is_obfuscated_host_class_ref,
    _is_obfuscated_short_class_name,
    _load_adapter_reflection_allowlist,
    _load_host_mapping_allowlist,
    _resolve_short_class_arg,
    _resolve_short_member_arg,
    _split_call_args,
    check_adapter_reflection_guardrail,
    check_host_mapping_externalization,
)
from code_quality.javadoc import (  # noqa: E402, F401
    JAVADOC_COMPILE_TIMEOUT_SECONDS,
    JAVADOC_HELPER,
    JAVADOC_HELPER_MAIN,
    JAVADOC_HELPER_TIMEOUT_SECONDS,
    _check_stale_doclint_relaxations,
    _find_relaxed_doclint_groups,
    _format_javadoc_finding,
    _javadoc_findings,
    _javadoc_module_for_finding,
    _javadoc_plugin_for_finding,
    _javadoc_runtime_subdomain_for_finding,
    _jdk_executable,
    _jdk_home,
    _missing_package_info_findings,
    _scan_javadoc_buckets,
    check_javadoc,
    check_javadoc_constructors,
    check_javadoc_members,
    check_javadoc_packages,
    check_javadoc_tags,
)
from code_quality.ratchet import (  # noqa: E402, F401
    _parse_runtime_subdomain_dict,
    _ratchet,
    _replace_runtime_subdomain_dict,
    _tighten_ratchet,
    main,
)
from code_quality.source_rules import (  # noqa: E402, F401
    CONTROL_CHAR_JAVA_ROOTS,
    CONTROL_CHAR_PATTERN,
    DELEGATING_RECURSIVE_DELETE_PATTERN,
    FORBIDDEN_ATOMIC_MOVE_PATTERN,
    FORBIDDEN_DELETE_RECURSIVELY_DECL_PATTERN,
    FORBIDDEN_JSON_PARSER_METHOD_PATTERNS,
    FORBIDDEN_JSON_PARSER_TYPE_PATTERN,
    FORBIDDEN_SHA256_PATTERN,
    FORBIDDEN_TIMER_PATTERN,
    PYTHON_FORBIDDEN_TIMER_ATTRS,
    PYTHON_PLUGIN_CLI_PATH,
    PYTHON_RUNTIME_PATH,
    PYTHON_SDK_GENERATOR_PATH,
    PYTHON_SDK_GENERATOR_PKG_DIR,
    PYTHON_TIMER_EXCLUDED_PLUGIN_DIRS,
    PYTHON_TIMER_RUNTIME_ROOT,
    SDK_API_DIR,
    SHARED_UTILS_GUARDRAIL_ALLOWLIST_PATH,
    STARTUP_DIALOG_ACTUATION,
    STARTUP_DIALOG_EXEMPT,
    STARTUP_DIALOG_SCAN_ROOTS,
    STARTUP_DIALOG_SIGNATURE,
    TIMER_GUARDRAIL_ALLOWLIST_PATH,
    TURBOISM_DEV_PKG_DIR,
    _PYTHON_SHARED_JSON_NAMES,
    _PYTHON_SHARED_SHA256_NAMES,
    _PYTHON_SHARED_STRIP_NAMES,
    _ast_calls_attr,
    _check_python_shared_utils,
    _extract_java_brace_block,
    _find_python_timer_violations,
    _has_wait_timeout_argument,
    _is_none_literal,
    _is_split_submodule_facade,
    _load_shared_utils_allowlist,
    _load_task_plugin_aliases,
    _load_timer_allowlist,
    _record_timer_findings,
    _shared_utils_findings_for_source,
    check_assets,
    check_controlchars,
    check_edt_dispatch,
    check_naming,
    check_no_timers,
    check_python_runtime_docstrings,
    check_shared_utils,
    check_startup_dialogs,
    check_validation_catalog,
    python_runtime_and_plugin_sources,
)
from turboism_dev.java_source import (  # noqa: E402, F401
    strip_java_comments as _strip_java_comments,
    strip_java_comments_and_strings as _strip_java_comments_and_strings,
)

# Ratchet ceiling tables live directly in this entry-point module so
# `--tighten-ratchet` can update them in place.
JAVADOC_RUNTIME_CONSTRUCTOR_BACKLOG_BY_SUBDOMAIN: dict[str, int] = {
    "adapter": 0,
    "ui": 0,
    "core": 0,
    "exportsettings": 0,
    "pluginmanagement": 0,
    "update": 0,
    "config": 0,
    "mapping": 0,
    "kernel": 0,
    "runtime": 0,
    "script": 0,
    "other": 0,
}
JAVADOC_RUNTIME_MEMBER_BACKLOG_BY_SUBDOMAIN: dict[str, int] = {
    "adapter": 0,
    "ui": 0,
    "core": 0,
    "exportsettings": 0,
    "pluginmanagement": 0,
    "update": 0,
    "config": 0,
    "mapping": 0,
    "kernel": 0,
    "runtime": 0,
    "script": 0,
    "other": 0,
}
JAVADOC_RUNTIME_TAG_BACKLOG_BY_SUBDOMAIN: dict[str, int] = {
    "adapter": 0,
    "ui": 0,
    "core": 0,
    "exportsettings": 0,
    "pluginmanagement": 0,
    "update": 0,
    "config": 0,
    "mapping": 0,
    "kernel": 0,
    "runtime": 0,
    "script": 0,
    "other": 0,
}


(
    JAVADOC_PLUGIN_CONSTRUCTOR_BACKLOG_BY_PLUGIN,
    JAVADOC_PLUGIN_MEMBER_BACKLOG_BY_PLUGIN,
    JAVADOC_PLUGIN_TAG_BACKLOG_BY_PLUGIN,
    JAVADOC_PLUGIN_PACKAGE_INFO_BACKLOG_BY_PLUGIN,
) = _load_plugin_javadoc_backlogs()

JAVADOC_CONSTRUCTOR_BACKLOG_BY_MODULE: dict[str, int] = {
    "sdk": 0,
    "core": 0,
    "bootstrap": 0,
    "runtime": sum(JAVADOC_RUNTIME_CONSTRUCTOR_BACKLOG_BY_SUBDOMAIN.values()),
    "plugins": sum(JAVADOC_PLUGIN_CONSTRUCTOR_BACKLOG_BY_PLUGIN.values()),
    "scripts": 1,
}
JAVADOC_MEMBER_BACKLOG_BY_MODULE: dict[str, int] = {
    "sdk": 0,
    "core": 0,
    "bootstrap": 0,
    "runtime": sum(JAVADOC_RUNTIME_MEMBER_BACKLOG_BY_SUBDOMAIN.values()),
    "plugins": sum(JAVADOC_PLUGIN_MEMBER_BACKLOG_BY_PLUGIN.values()),
    "scripts": 540,
}
JAVADOC_TAG_BACKLOG_BY_MODULE: dict[str, int] = {
    "sdk": 0,
    "core": 0,
    "bootstrap": 0,
    "runtime": sum(JAVADOC_RUNTIME_TAG_BACKLOG_BY_SUBDOMAIN.values()),
    "plugins": sum(JAVADOC_PLUGIN_TAG_BACKLOG_BY_PLUGIN.values()),
    "scripts": 23,
}
JAVADOC_PACKAGE_INFO_BACKLOG_BY_MODULE: dict[str, int] = {
    "sdk": 0,
    "core": 0,
    "bootstrap": 0,
    "runtime": 0,
    "plugins": sum(JAVADOC_PLUGIN_PACKAGE_INFO_BACKLOG_BY_PLUGIN.values()),
    "scripts": 2,
}

JAVADOC_CONSTRUCTOR_BACKLOG_MAXIMUM = sum(JAVADOC_CONSTRUCTOR_BACKLOG_BY_MODULE.values())
JAVADOC_MEMBER_BACKLOG_MAXIMUM = sum(JAVADOC_MEMBER_BACKLOG_BY_MODULE.values())
JAVADOC_TAG_BACKLOG_MAXIMUM = sum(JAVADOC_TAG_BACKLOG_BY_MODULE.values())
JAVADOC_PACKAGE_INFO_BACKLOG_MAXIMUM = sum(JAVADOC_PACKAGE_INFO_BACKLOG_BY_MODULE.values())

JAVADOC_SCAN_RULES = (
    "javadoc",
    "javadoc-constructors",
    "javadoc-members",
    "javadoc-tags",
    "javadoc-packages",
)

RATCHET_CONSTANTS = {
    "javadoc": "JAVADOC_BACKLOG_MAXIMUM",
    "javadoc-constructors": "JAVADOC_CONSTRUCTOR_BACKLOG_MAXIMUM",
    "javadoc-members": "JAVADOC_MEMBER_BACKLOG_MAXIMUM",
    "javadoc-tags": "JAVADOC_TAG_BACKLOG_MAXIMUM",
    "javadoc-packages": "JAVADOC_PACKAGE_INFO_BACKLOG_MAXIMUM",
}

RATCHET_MODULE_MAPS: dict[str, tuple[str, dict[str, int]]] = {
    "javadoc-constructors": (
        "JAVADOC_CONSTRUCTOR_BACKLOG_BY_MODULE",
        JAVADOC_CONSTRUCTOR_BACKLOG_BY_MODULE,
    ),
    "javadoc-members": (
        "JAVADOC_MEMBER_BACKLOG_BY_MODULE",
        JAVADOC_MEMBER_BACKLOG_BY_MODULE,
    ),
    "javadoc-tags": (
        "JAVADOC_TAG_BACKLOG_BY_MODULE",
        JAVADOC_TAG_BACKLOG_BY_MODULE,
    ),
    "javadoc-packages": (
        "JAVADOC_PACKAGE_INFO_BACKLOG_BY_MODULE",
        JAVADOC_PACKAGE_INFO_BACKLOG_BY_MODULE,
    ),
}

RATCHET_RUNTIME_SUBDOMAIN_MAPS: dict[str, tuple[str, dict[str, int]]] = {
    "javadoc-constructors": (
        "JAVADOC_RUNTIME_CONSTRUCTOR_BACKLOG_BY_SUBDOMAIN",
        JAVADOC_RUNTIME_CONSTRUCTOR_BACKLOG_BY_SUBDOMAIN,
    ),
    "javadoc-members": (
        "JAVADOC_RUNTIME_MEMBER_BACKLOG_BY_SUBDOMAIN",
        JAVADOC_RUNTIME_MEMBER_BACKLOG_BY_SUBDOMAIN,
    ),
    "javadoc-tags": (
        "JAVADOC_RUNTIME_TAG_BACKLOG_BY_SUBDOMAIN",
        JAVADOC_RUNTIME_TAG_BACKLOG_BY_SUBDOMAIN,
    ),
}

RATCHET_PLUGIN_MAPS: dict[str, tuple[str, dict[str, int]]] = {
    "javadoc-constructors": ("constructors", JAVADOC_PLUGIN_CONSTRUCTOR_BACKLOG_BY_PLUGIN),
    "javadoc-members": ("members", JAVADOC_PLUGIN_MEMBER_BACKLOG_BY_PLUGIN),
    "javadoc-tags": ("tags", JAVADOC_PLUGIN_TAG_BACKLOG_BY_PLUGIN),
    "javadoc-packages": ("packages", JAVADOC_PLUGIN_PACKAGE_INFO_BACKLOG_BY_PLUGIN),
}


CHECKS = {
    "javadoc": check_javadoc,
    "javadoc-constructors": check_javadoc_constructors,
    "javadoc-members": check_javadoc_members,
    "javadoc-tags": check_javadoc_tags,
    "javadoc-packages": check_javadoc_packages,
    "naming": check_naming,
    "assets": check_assets,
    "edt-dispatch": check_edt_dispatch,
    "controlchars": check_controlchars,
    "startup-dialogs": check_startup_dialogs,
    "no-timers": check_no_timers,
    "shared-utils": check_shared_utils,
    "host-mapping-externalization": check_host_mapping_externalization,
    "adapter-reflection-guardrail": check_adapter_reflection_guardrail,
    "python-runtime-docstrings": check_python_runtime_docstrings,
    "validation-catalog": check_validation_catalog,
}


if __name__ == "__main__":
    raise SystemExit(main())
