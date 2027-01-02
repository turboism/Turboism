#!/usr/bin/env python3
"""Reject undocumented public API, retired naming, direct EDT waits, and
literal control characters.

Usage: check_code_quality.py [repo-root] [--rules RULE[,RULE...]] [--ratchet] [--tighten-ratchet] [--report]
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

from code_quality.common import (  # noqa: F401
    ALL_RULES,
    ASSET_ROOT,
    CUBISM_VERSION_TOKEN,
    EDT_DISPATCH_EXEMPT,
    EDT_DISPATCH_SCAN_ROOT,
    EDT_DISPATCH_TOKEN,
    JAVA_TYPE_DECLARATION,
    JAVADOC_KIND_TO_RULE,
    JAVADOC_MODULES,
    JAVADOC_SCAN_ROOTS,
    JAVADOC_SCAN_RULES,
    KDOC_SCAN_ROOTS,
    PLUGIN_ROOT,
    PRODUCTION_ROOTS,
    RETIRED_ASSET_TOKENS,
    RUNTIME_JAVADOC_NAMED_SUBDOMAINS,
    RUNTIME_JAVADOC_SUBDOMAINS,
    SOURCE_SCAN_ROOTS,
    VALIDATION_GUARDRAIL_ALLOWLIST_PATH,
    VALIDATION_ROOT,
    QualityToolError,
    java_sources,
    load_validation_guardrail_allowlist,
)
from code_quality.edt_affinity_guard import (  # noqa: F401
    ADAPTER_CUBISM_SCAN_ROOT,
    EDT_AFFINITY_GUARD_CONFIG_REL_PATH,
    THREAD_AFFINITY_MANIFEST_REL_PATH,
    check_edt_affinity_guard,
)
from code_quality.host_mapping import (  # noqa: F401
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
    HOST_METHOD_HANDLE_CACHE_MEMBER_METHODS,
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
from code_quality.javadoc import (  # noqa: F401
    JAVADOC_COMPILE_TIMEOUT_SECONDS,
    JAVADOC_HELPER,
    JAVADOC_HELPER_MAIN,
    JAVADOC_HELPER_TIMEOUT_SECONDS,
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
from code_quality.kdoc import check_kdoc  # noqa: F401
from code_quality.ratchet import main  # noqa: F401
from code_quality.script_path_rules import check_script_path_depth  # noqa: F401
from code_quality.source_rules import (  # noqa: F401
    _PYTHON_SHARED_JSON_NAMES,
    _PYTHON_SHARED_SHA256_NAMES,
    _PYTHON_SHARED_STRIP_NAMES,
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
from code_quality.swing_ui_test_guard import (  # noqa: F401
    check_swing_ui_test_guard,
)
from turboism_dev.java_source import (  # noqa: F401
    strip_java_comments as _strip_java_comments,
)

# Python docstring ratchet ceiling table lives directly in this entry-point module so
# `--tighten-ratchet` can update it in place.
PYTHON_DOCSTRING_BACKLOG_BY_DIR: dict[str, int] = {
    "<root>": 0,
    "artwork": 0,
    "compat_matrix": 0,
    "dev": 0,
    "monitor": 0,
    "packaging": 0,
    "plugins": 0,
    "preview": 0,
    "python_sdk_gen": 0,
    "python_sdk_template": 0,
    "release": 0,
    "reviewed_releases": 0,
    "sdk-api": 0,
    "testing": 0,
    "turboism_dev": 0,
}
PYTHON_DOCSTRING_BACKLOG_MAXIMUM = sum(PYTHON_DOCSTRING_BACKLOG_BY_DIR.values())

RATCHET_CONSTANTS = {
    "python-runtime-docstrings": "PYTHON_DOCSTRING_BACKLOG_MAXIMUM",
}

RATCHET_PYTHON_DOCSTRING_MAP: tuple[str, dict[str, int]] = (
    "PYTHON_DOCSTRING_BACKLOG_BY_DIR",
    PYTHON_DOCSTRING_BACKLOG_BY_DIR,
)

CHECKS = {
    "javadoc": check_javadoc,
    "javadoc-constructors": check_javadoc_constructors,
    "javadoc-members": check_javadoc_members,
    "javadoc-tags": check_javadoc_tags,
    "javadoc-packages": check_javadoc_packages,
    "kdoc": check_kdoc,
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
    "edt-affinity-guard": check_edt_affinity_guard,
    "swing-ui-test-guard": check_swing_ui_test_guard,
    "script-path-depth": check_script_path_depth,
}


if __name__ == "__main__":
    raise SystemExit(main())
