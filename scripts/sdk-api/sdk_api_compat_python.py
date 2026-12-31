"""Python SDK public surface extractor and backward-compatibility checker.

Re-exports the extraction, surface discovery, type-compatibility, and comparison
submodules through a single stable module boundary.
"""

from __future__ import annotations

from sdk_api_compat_python_compare import (  # noqa: F401
    _check_python_deprecations,
    _resolve_transitive_bases,
    check_python_compatibility,
    find_record_interface_method_collisions,
)
from sdk_api_compat_python_extract import (  # noqa: F401
    _DATACLASS_OPTION_DEFAULTS,
    _ENUM_BASE_NAMES,
    _FOR_REMOVAL_RE,
    _IGNORED_EXPORT_NAMES,
    _IGNORED_IMPORT_MODULES,
    _SINCE_RE,
    _SYNTHETIC_PARAM_NAME_RE,
    PUBLIC_DUNDERS,
    PYTHON_SURFACE_FORMAT,
    PYTHON_SURFACE_SCHEMA_VERSION,
    _attr_chain,
    _const_bool,
    _const_str,
    _decorator_names,
    _extract_class,
    _extract_dataclass_field_flags,
    _extract_dataclass_options,
    _extract_decorator_deprecation,
    _extract_descriptor_deprecation,
    _extract_docstring_deprecation,
    _extract_module_ast,
    _extract_safe_literal,
    _extract_sdk_enum_value,
    _extract_signature,
    _extract_type_var_bound,
    _extract_warn_call_deprecation,
    _following_docstring,
    _is_classvar_annotation,
    _is_enum_class,
    _is_initvar_annotation,
    _is_kw_only_sentinel,
    _is_public_method_name,
    _is_public_name,
    _literal_values_equal,
    _make_deprecation,
    _merge_deprecation,
    _parse_deprecation_message,
    _unparse_opt,
    extract_python_module_from_source,
)
from sdk_api_compat_python_policy import validate_python_compat_policy  # noqa: F401
from sdk_api_compat_python_surface import (  # noqa: F401
    _check_stub_runtime_callable_consistency,
    _discover_public_python_modules,
    _non_typing_bases,
    _runtime_accepts_stub_signature,
    extract_python_package_surface,
    serialize_python_surface,
)
from sdk_api_compat_python_types import (  # noqa: F401
    _COVARIANT_SAME_BASE,
    _FIRST_ARG_COVARIANT_SUPERTYPES,
    _STRIPPED_QUALIFIERS,
    _TOP_TYPES,
    _check_callable_overloads,
    _is_subtype,
    _matching_baseline_sig_deprecation,
    _normalize_base_name,
    _param_type_compatible,
    _parse_callable_params,
    _parse_generic,
    _return_type_compatible,
    _signature_incompatible_reason,
    _split_top_level,
    _split_union_types,
    _substitute_type_vars,
)

__all__ = [
    "PUBLIC_DUNDERS",
    "PYTHON_SURFACE_FORMAT",
    "PYTHON_SURFACE_SCHEMA_VERSION",
    "check_python_compatibility",
    "extract_python_module_from_source",
    "extract_python_package_surface",
    "find_record_interface_method_collisions",
    "serialize_python_surface",
    "validate_python_compat_policy",
]
