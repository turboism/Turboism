"""Static Python AST capability scanning and permission auditing for plugin_cli."""

from __future__ import annotations

import ast
import re
import time
from typing import Any

from ._plugin_cli_ast_scan import (
    _RE_SYS_MODULES_SUBSCRIPT,
    _classify_module_name,
    _extract_pep263_encoding,
    _extract_sensitive_dunder_attr,
    _is_allowed_pep263_encoding,
    _is_python_source_path,
    _is_sensitive_alias_source,
    _is_sensitive_wildcard_module,
    _max_ast_tree_depth,
    _normalize_declared_permissions,
    _normalize_vendor_dir_for_audit,
    _PythonAstCapabilityVisitor,
    _resolve_canonical_target,
    _resolve_open_permissions,
    _scan_tokens_for_depth_and_unicode,
)
from ._plugin_cli_contracts import (
    _AST_SCAN_FILE_TIMEOUT_SECONDS,
    _AST_SCAN_TOTAL_TIMEOUT_SECONDS,
    _ASYNCIO_NETWORK_ATTRS,
    _ASYNCIO_PROCESS_ATTRS,
    _CAT_DYNAMIC_REFLECTION,
    _CAT_FILESYSTEM_IO,
    _CAT_NATIVE_OR_UNSAFE,
    _CAT_NETWORK_IO,
    _CAT_PROCESS_EXECUTION,
    _DYNAMIC_BUILTINS,
    _HIGH_RISK_CATEGORIES,
    _IO_LIKE_MODULES,
    _IO_OPEN_ATTRS,
    _MAX_ALIAS_PASSES,
    _MAX_AST_DEPTH,
    _MAX_PYTHON_FILE_BYTES,
    _MAX_PYTHON_FILES,
    _MAX_TOTAL_PYTHON_BYTES,
    _MAX_TOTAL_VENDORED_PYTHON_BYTES,
    _MAX_VENDORED_PYTHON_FILES,
    _NAMESPACE_REFLECTION_BUILTINS,
    _OPERATOR_DYNAMIC_ATTRS,
    _OS_LIKE_MODULES,
    _OS_PROCESS_ATTRS,
    _OS_READ_ATTRS,
    _OS_WRITE_ATTRS,
    _PARTIAL_SENSITIVE_MODULES,
    _PATHLIB_PATH_CLASSES,
    _PATHLIB_READ_METHODS,
    _PATHLIB_WRITE_METHODS,
    _PERM_FILE_READ,
    _PERM_FILE_WRITE,
    _PERM_HOST_UNSAFE,
    _PERM_NETWORK_FETCH,
    _PERM_PROCESS_RUN,
    _RECOMMENDED_PERMS_BY_CATEGORY,
    _REFLECTION_BUILTINS,
    _RISK_HIGH,
    _RISK_LOW,
    _RISK_MEDIUM,
    _SENSITIVE_FRAME_ATTRS,
    _SHUTIL_WRITE_ATTRS,
    _SYS_DYNAMIC_ATTRS,
    _TEMPFILE_WRITE_ATTRS,
    _UNDECLARED_HIGH_RISK_CATEGORIES,
    _UNDECLARED_HIGH_RISK_THRESHOLD,
    ValidationIssue,
    _facade_value,
    _match_native_extension_suffix,
    _parse_ast_with_deadline,
    _PythonAstTimeoutError,
)


class _AstFindingRecorder:
    """Collects deduplicated static capability findings for one Python source file."""

    def __init__(self, entry_name: str, declared_permissions: frozenset[str]) -> None:
        self.entry_name = entry_name
        self.declared_permissions = declared_permissions
        self.findings: list[dict[str, Any]] = []
        self._findings_by_key: dict[tuple[str, str, str], dict[str, Any]] = {}

    def add(self, category: str, symbol: str, required_permissions: tuple[str, ...]) -> None:
        """Append a deduplicated static capability finding for the current source file."""
        key = (category, self.entry_name, symbol)
        existing = self._findings_by_key.get(key)
        if existing is not None:
            merged_perms = list(existing["requiredPermissions"])
            changed = False
            for perm in required_permissions:
                if perm not in merged_perms:
                    merged_perms.append(perm)
                    changed = True
            if changed:
                existing["requiredPermissions"] = merged_perms
                existing["declaredPermissionMatched"] = bool(merged_perms) and all(
                    perm in self.declared_permissions for perm in merged_perms
                )
            return
        declared_matched = bool(required_permissions) and all(
            perm in self.declared_permissions for perm in required_permissions
        )
        entry = {
            "category": category,
            "className": self.entry_name,
            "symbol": symbol,
            "declaredPermissionMatched": declared_matched,
            "requiredPermissions": list(required_permissions),
        }
        self._findings_by_key[key] = entry
        self.findings.append(entry)


def _collect_import_and_alias_bindings(
    visitor: _PythonAstCapabilityVisitor,
    recorder: _AstFindingRecorder,
) -> tuple[dict[str, str], set[str], set[str]]:
    """Process AST import and assignment nodes to build canonical alias and wildcard maps."""
    alias_map: dict[str, str] = {}
    wildcard_imports: set[str] = set()
    imported_partial_sensitive_modules: set[str] = set()

    for imp in visitor.imports:
        if isinstance(imp, ast.Import):
            for alias in imp.names:
                root_mod = alias.name.split(".", 1)[0]
                if root_mod in _PARTIAL_SENSITIVE_MODULES:
                    imported_partial_sensitive_modules.add(root_mod)
                local_name = alias.asname or root_mod
                alias_map[local_name] = alias.name if alias.asname else root_mod
                match = _classify_module_name(alias.name)
                if match is not None:
                    recorder.add(match[0], f"import {alias.name}", match[1])
        elif isinstance(imp, ast.ImportFrom):
            if imp.level > 0:
                continue
            mod = imp.module or ""
            root_mod = mod.split(".", 1)[0]
            if root_mod in _PARTIAL_SENSITIVE_MODULES:
                imported_partial_sensitive_modules.add(root_mod)
            mod_match = _classify_module_name(mod)
            for alias in imp.names:
                full_name = f"{mod}.{alias.name}" if mod else alias.name
                if alias.name == "*":
                    if mod:
                        wildcard_imports.add(mod)
                        if _is_sensitive_wildcard_module(mod):
                            recorder.add(
                                _CAT_DYNAMIC_REFLECTION,
                                f"from {mod} import *",
                                (_PERM_HOST_UNSAFE,),
                            )
                    if mod_match is not None:
                        recorder.add(mod_match[0], full_name, mod_match[1])
                    continue
                local_name = alias.asname or alias.name
                alias_map[local_name] = full_name
                full_match = _classify_module_name(full_name)
                if full_match is not None:
                    recorder.add(full_match[0], full_name, full_match[1])
                elif mod_match is not None:
                    recorder.add(mod_match[0], full_name, mod_match[1])
                elif mod in _OS_LIKE_MODULES:
                    if alias.name in _OS_PROCESS_ATTRS:
                        recorder.add(_CAT_PROCESS_EXECUTION, full_name, (_PERM_PROCESS_RUN,))
                    elif alias.name in _OS_WRITE_ATTRS:
                        recorder.add(_CAT_FILESYSTEM_IO, full_name, (_PERM_FILE_WRITE,))
                    elif alias.name in _OS_READ_ATTRS:
                        recorder.add(_CAT_FILESYSTEM_IO, full_name, (_PERM_FILE_READ,))
                elif mod == "shutil" and alias.name in _SHUTIL_WRITE_ATTRS:
                    recorder.add(_CAT_FILESYSTEM_IO, full_name, (_PERM_FILE_WRITE,))
                elif mod in _IO_LIKE_MODULES and alias.name in _IO_OPEN_ATTRS:
                    recorder.add(_CAT_FILESYSTEM_IO, full_name, (_PERM_FILE_READ, _PERM_FILE_WRITE))

    if visitor.assignments:
        for _ in range(_MAX_ALIAS_PASSES):
            changed = False
            for target_name, source_expr in visitor.assignments:
                if target_name in alias_map:
                    continue
                resolved = _resolve_canonical_target(source_expr, alias_map)
                if resolved == target_name:
                    continue
                if _is_sensitive_alias_source(resolved):
                    alias_map[target_name] = resolved
                    changed = True
            if not changed:
                break

    return alias_map, wildcard_imports, imported_partial_sensitive_modules


def _is_suspicious_reflection_call(
    args: list[dict[str, Any]] | None,
    alias_map: dict[str, str],
) -> bool:
    """Return whether a reflection call expression targets sensitive attributes or objects."""
    if not isinstance(args, list) or len(args) < 2:
        return True
    target_arg = args[0]
    attr_arg = args[1]
    if target_arg.get("hasCallOrSubscript"):
        return True
    ident_value = target_arg.get("identValue")
    if isinstance(ident_value, str):
        target_root = ident_value.split(".", 1)[0]
        if (
            target_root in ("__builtins__", "builtins")
            or target_root in alias_map
            or target_root in _OS_LIKE_MODULES
            or target_root in _IO_LIKE_MODULES
            or _classify_module_name(ident_value) is not None
        ):
            return True
    attr_str = attr_arg.get("stringValue")
    if not isinstance(attr_str, str):
        return True
    return (
        attr_str.startswith("__")
        or attr_str in _SENSITIVE_FRAME_ATTRS
        or attr_str in _DYNAMIC_BUILTINS
        or attr_str in _OS_PROCESS_ATTRS
    )


def _inspect_wildcard_symbol(
    canonical: str,
    args: list[dict[str, Any]] | None,
    wildcard_imports: set[str],
    recorder: _AstFindingRecorder,
) -> bool:
    """Inspect an unqualified symbol against active wildcard imports; return True if handled."""
    for wildcard_mod in sorted(wildcard_imports):
        if wildcard_mod in _OS_LIKE_MODULES:
            if canonical in _OS_PROCESS_ATTRS:
                recorder.add(
                    _CAT_PROCESS_EXECUTION,
                    f"{wildcard_mod}.{canonical}",
                    (_PERM_PROCESS_RUN,),
                )
                return True
            if canonical in _OS_WRITE_ATTRS:
                recorder.add(
                    _CAT_FILESYSTEM_IO,
                    f"{wildcard_mod}.{canonical}",
                    (_PERM_FILE_WRITE,),
                )
                return True
            if canonical in _OS_READ_ATTRS:
                recorder.add(
                    _CAT_FILESYSTEM_IO,
                    f"{wildcard_mod}.{canonical}",
                    (_PERM_FILE_READ,),
                )
                return True
        if wildcard_mod == "shutil" and canonical in _SHUTIL_WRITE_ATTRS:
            recorder.add(_CAT_FILESYSTEM_IO, f"shutil.{canonical}", (_PERM_FILE_WRITE,))
            return True
        if wildcard_mod in _IO_LIKE_MODULES and canonical in _IO_OPEN_ATTRS:
            perms = (
                _resolve_open_permissions(args)
                if args is not None
                else (_PERM_FILE_READ, _PERM_FILE_WRITE)
            )
            recorder.add(_CAT_FILESYSTEM_IO, f"{wildcard_mod}.{canonical}", perms)
            return True
        if wildcard_mod == "tempfile" and canonical in _TEMPFILE_WRITE_ATTRS:
            recorder.add(_CAT_FILESYSTEM_IO, f"tempfile.{canonical}", (_PERM_FILE_WRITE,))
            return True
        if wildcard_mod == "asyncio" and canonical in _ASYNCIO_PROCESS_ATTRS:
            recorder.add(_CAT_PROCESS_EXECUTION, f"asyncio.{canonical}", (_PERM_PROCESS_RUN,))
            return True
        if wildcard_mod == "asyncio" and canonical in _ASYNCIO_NETWORK_ATTRS:
            recorder.add(_CAT_NETWORK_IO, f"asyncio.{canonical}", (_PERM_NETWORK_FETCH,))
            return True
        if wildcard_mod in ("operator", "_operator") and canonical in _OPERATOR_DYNAMIC_ATTRS:
            recorder.add(
                _CAT_DYNAMIC_REFLECTION, f"{wildcard_mod}.{canonical}", (_PERM_HOST_UNSAFE,)
            )
            return True
        if wildcard_mod == "sys" and canonical in _SYS_DYNAMIC_ATTRS:
            recorder.add(_CAT_DYNAMIC_REFLECTION, f"sys.{canonical}", (_PERM_HOST_UNSAFE,))
            return True
    return False


def _inspect_qualified_symbol(
    canonical: str,
    dot_idx: int,
    args: list[dict[str, Any]] | None,
    imported_partial_sensitive_modules: set[str],
    recorder: _AstFindingRecorder,
) -> None:
    """Inspect a dotted canonical symbol reference for module and fallback method capabilities."""
    mod = canonical[:dot_idx]
    attr = re.split(r"[.([]", canonical[dot_idx + 1 :], maxsplit=1)[0]
    if mod in _OS_LIKE_MODULES:
        if attr in _OS_PROCESS_ATTRS:
            recorder.add(_CAT_PROCESS_EXECUTION, f"{mod}.{attr}", (_PERM_PROCESS_RUN,))
            return
        if attr in _OS_WRITE_ATTRS:
            recorder.add(_CAT_FILESYSTEM_IO, f"{mod}.{attr}", (_PERM_FILE_WRITE,))
            return
        if attr in _OS_READ_ATTRS:
            recorder.add(_CAT_FILESYSTEM_IO, f"{mod}.{attr}", (_PERM_FILE_READ,))
            return
    if mod in _IO_LIKE_MODULES and attr in _IO_OPEN_ATTRS:
        perms = (
            _resolve_open_permissions(args)
            if args is not None
            else (_PERM_FILE_READ, _PERM_FILE_WRITE)
        )
        recorder.add(_CAT_FILESYSTEM_IO, f"{mod}.{attr}", perms)
        return
    if mod == "shutil" and attr in _SHUTIL_WRITE_ATTRS:
        recorder.add(_CAT_FILESYSTEM_IO, f"shutil.{attr}", (_PERM_FILE_WRITE,))
        return
    if mod == "tempfile":
        recorder.add(_CAT_FILESYSTEM_IO, f"tempfile.{attr}", (_PERM_FILE_WRITE,))
        return
    if mod == "builtins" and attr in _DYNAMIC_BUILTINS:
        recorder.add(_CAT_DYNAMIC_REFLECTION, f"builtins.{attr}", (_PERM_HOST_UNSAFE,))
        return
    mod_cls = _classify_module_name(canonical)
    if mod_cls is not None:
        recorder.add(mod_cls[0], canonical, mod_cls[1])
        return

    if not imported_partial_sensitive_modules:
        return

    segments = canonical.split(".")[1:]
    method_name = re.split(r"[([]", segments[-1], maxsplit=1)[0]

    if "sys" in imported_partial_sensitive_modules:
        for seg in segments:
            clean_seg = re.split(r"[([]", seg, maxsplit=1)[0]
            if clean_seg in _SYS_DYNAMIC_ATTRS:
                recorder.add(_CAT_DYNAMIC_REFLECTION, f"*.{clean_seg}", (_PERM_HOST_UNSAFE,))

    if imported_partial_sensitive_modules & _OS_LIKE_MODULES:
        if method_name in _OS_PROCESS_ATTRS:
            recorder.add(_CAT_PROCESS_EXECUTION, f"*.{method_name}", (_PERM_PROCESS_RUN,))
        if method_name in _OS_WRITE_ATTRS:
            recorder.add(_CAT_FILESYSTEM_IO, f"*.{method_name}", (_PERM_FILE_WRITE,))
        if method_name in _OS_READ_ATTRS:
            recorder.add(_CAT_FILESYSTEM_IO, f"*.{method_name}", (_PERM_FILE_READ,))

    if "asyncio" in imported_partial_sensitive_modules:
        if method_name in _ASYNCIO_PROCESS_ATTRS:
            recorder.add(_CAT_PROCESS_EXECUTION, f"*.{method_name}", (_PERM_PROCESS_RUN,))
        if method_name in _ASYNCIO_NETWORK_ATTRS:
            recorder.add(_CAT_NETWORK_IO, f"*.{method_name}", (_PERM_NETWORK_FETCH,))

    if (
        imported_partial_sensitive_modules & {"operator", "_operator"}
        and method_name in _OPERATOR_DYNAMIC_ATTRS
    ):
        recorder.add(_CAT_DYNAMIC_REFLECTION, f"*.{method_name}", (_PERM_HOST_UNSAFE,))

    if imported_partial_sensitive_modules & _IO_LIKE_MODULES and method_name in _IO_OPEN_ATTRS:
        perms = (
            _resolve_open_permissions(args)
            if args is not None
            else (_PERM_FILE_READ, _PERM_FILE_WRITE)
        )
        recorder.add(_CAT_FILESYSTEM_IO, f"*.{method_name}", perms)

    if "shutil" in imported_partial_sensitive_modules and method_name in _SHUTIL_WRITE_ATTRS:
        recorder.add(_CAT_FILESYSTEM_IO, f"*.{method_name}", (_PERM_FILE_WRITE,))

    if "tempfile" in imported_partial_sensitive_modules and method_name in _TEMPFILE_WRITE_ATTRS:
        recorder.add(_CAT_FILESYSTEM_IO, f"*.{method_name}", (_PERM_FILE_WRITE,))

    if "pathlib" in imported_partial_sensitive_modules:
        if method_name == "open":
            perms = (
                _resolve_open_permissions(args, mode_arg_index=0)
                if args is not None
                else (_PERM_FILE_READ, _PERM_FILE_WRITE)
            )
            recorder.add(_CAT_FILESYSTEM_IO, "*.open", perms)
        elif method_name in _PATHLIB_WRITE_METHODS:
            recorder.add(_CAT_FILESYSTEM_IO, f"*.{method_name}", (_PERM_FILE_WRITE,))
        elif method_name in _PATHLIB_READ_METHODS:
            recorder.add(_CAT_FILESYSTEM_IO, f"*.{method_name}", (_PERM_FILE_READ,))


def _inspect_canonical_symbol(
    canonical: str,
    args: list[dict[str, Any]] | None,
    alias_map: dict[str, str],
    wildcard_imports: set[str],
    imported_partial_sensitive_modules: set[str],
    recorder: _AstFindingRecorder,
) -> None:
    """Classify a resolved canonical symbol reference into capability findings."""
    sensitive_dunder = _extract_sensitive_dunder_attr(canonical)
    if sensitive_dunder is not None:
        recorder.add(_CAT_DYNAMIC_REFLECTION, f".{sensitive_dunder}", (_PERM_HOST_UNSAFE,))

    if canonical.startswith("sys.modules["):
        recorder.add(_CAT_DYNAMIC_REFLECTION, "sys.modules", (_PERM_HOST_UNSAFE,))
        mod_match_re = _RE_SYS_MODULES_SUBSCRIPT.match(canonical)
        if mod_match_re:
            mod_name = mod_match_re.group(1)
            attr_tail = mod_match_re.group(2)
            if attr_tail:
                _inspect_canonical_symbol(
                    f"{mod_name}.{attr_tail}",
                    args,
                    alias_map,
                    wildcard_imports,
                    imported_partial_sensitive_modules,
                    recorder,
                )
            else:
                mod_cls = _classify_module_name(mod_name)
                if mod_cls is not None:
                    recorder.add(mod_cls[0], f'sys.modules["{mod_name}"]', mod_cls[1])
        return

    if canonical in _DYNAMIC_BUILTINS:
        recorder.add(_CAT_DYNAMIC_REFLECTION, canonical, (_PERM_HOST_UNSAFE,))
        return

    call_chain_root = canonical.split("()", 1)[0]
    is_namespace_builtin_call_or_ref = (
        call_chain_root in _NAMESPACE_REFLECTION_BUILTINS
        and (args is not None or canonical.startswith(f"{call_chain_root}()"))
    ) or (
        call_chain_root.startswith("builtins.")
        and call_chain_root[9:] in _NAMESPACE_REFLECTION_BUILTINS
    )
    if is_namespace_builtin_call_or_ref:
        recorder.add(_CAT_DYNAMIC_REFLECTION, call_chain_root, (_PERM_HOST_UNSAFE,))
        return

    if canonical in _REFLECTION_BUILTINS or (
        canonical.startswith("builtins.") and canonical[9:] in _REFLECTION_BUILTINS
    ):
        if _is_suspicious_reflection_call(args, alias_map):
            recorder.add(_CAT_DYNAMIC_REFLECTION, canonical, (_PERM_HOST_UNSAFE,))
            if (
                isinstance(args, list)
                and len(args) >= 2
                and isinstance(args[0].get("identValue"), str)
                and isinstance(args[1].get("stringValue"), str)
            ):
                resolved_target = _resolve_canonical_target(args[0]["identValue"], alias_map)
                _inspect_canonical_symbol(
                    f"{resolved_target}.{args[1]['stringValue']}",
                    None,
                    alias_map,
                    wildcard_imports,
                    imported_partial_sensitive_modules,
                    recorder,
                )
        return

    if canonical in ("open", "io.open", "_io.open", "builtins.open"):
        perms = (
            _resolve_open_permissions(args)
            if args is not None
            else (_PERM_FILE_READ, _PERM_FILE_WRITE)
        )
        recorder.add(_CAT_FILESYSTEM_IO, canonical, perms)
        return

    chain_idx = canonical.find("().")
    if chain_idx != -1:
        receiver = canonical[:chain_idx]
        method = re.split(r"[([]", canonical.rsplit(".", 1)[1], maxsplit=1)[0]
        if receiver in _PATHLIB_PATH_CLASSES:
            if method == "open":
                perms = (
                    _resolve_open_permissions(args, mode_arg_index=0)
                    if args is not None
                    else (_PERM_FILE_READ, _PERM_FILE_WRITE)
                )
                recorder.add(_CAT_FILESYSTEM_IO, "pathlib.Path.open", perms)
                return
            if method in _PATHLIB_WRITE_METHODS:
                recorder.add(_CAT_FILESYSTEM_IO, f"pathlib.Path.{method}", (_PERM_FILE_WRITE,))
                return
            if method in _PATHLIB_READ_METHODS:
                recorder.add(_CAT_FILESYSTEM_IO, f"pathlib.Path.{method}", (_PERM_FILE_READ,))
                return

    dot_idx = canonical.find(".")
    if dot_idx == -1 and wildcard_imports:
        if _inspect_wildcard_symbol(canonical, args, wildcard_imports, recorder):
            return

    if dot_idx != -1:
        _inspect_qualified_symbol(
            canonical, dot_idx, args, imported_partial_sensitive_modules, recorder
        )


def _scan_python_source_ast(
    source_text: str,
    entry_name: str,
    declared_permissions: frozenset[str],
    *,
    deadline: float | None = None,
) -> tuple[list[dict[str, Any]], str | None, str | None, str | None]:
    recorder = _AstFindingRecorder(entry_name, declared_permissions)

    # Fail-closed on non-UTF-8 PEP 263 source encoding declarations (e.g. unicode_escape,
    # raw_unicode_escape, latin-1) that rewrite the character stream before Python lexing.
    declared_encoding = _extract_pep263_encoding(source_text)
    if declared_encoding is not None and not _is_allowed_pep263_encoding(declared_encoding):
        recorder.add(_CAT_DYNAMIC_REFLECTION, f"pep263-encoding ({declared_encoding})", ())

    parse_source = source_text[1:] if source_text.startswith("\ufeff") else source_text

    try:
        delim_depth, unicode_sensitive = _scan_tokens_for_depth_and_unicode(
            parse_source, deadline=deadline, entry_name=entry_name
        )
    except _PythonAstTimeoutError as exc:
        reason = str(exc)
        recorder.add(_CAT_DYNAMIC_REFLECTION, f"ast-scan-timeout ({reason})", ())
        return recorder.findings, None, None, reason

    for ident in unicode_sensitive:
        recorder.add(_CAT_DYNAMIC_REFLECTION, f"unicode {ident}", (_PERM_HOST_UNSAFE,))

    if delim_depth > _MAX_AST_DEPTH:
        reason = f"Python AST exceeds maximum nesting depth of {_MAX_AST_DEPTH}"
        recorder.add(_CAT_DYNAMIC_REFLECTION, f"ast-parse-error ({reason})", ())
        return recorder.findings, reason, None, None

    try:
        tree = _parse_ast_with_deadline(parse_source, entry_name, deadline)
    except _PythonAstTimeoutError as exc:
        reason = str(exc)
        recorder.add(_CAT_DYNAMIC_REFLECTION, f"ast-scan-timeout ({reason})", ())
        return recorder.findings, None, None, reason
    except (RecursionError, MemoryError, OverflowError):
        reason = f"Python AST exceeds maximum nesting depth of {_MAX_AST_DEPTH}"
        recorder.add(_CAT_DYNAMIC_REFLECTION, f"ast-parse-error ({reason})", ())
        return recorder.findings, reason, None, None
    except SyntaxError as exc:
        reason = f"SyntaxError in {entry_name} (line {exc.lineno}): {exc.msg}"
        recorder.add(_CAT_DYNAMIC_REFLECTION, f"ast-parse-error ({reason})", ())
        return recorder.findings, None, reason, None

    try:
        if _max_ast_tree_depth(tree, deadline=deadline, entry_name=entry_name) > _MAX_AST_DEPTH:
            reason = f"Python AST exceeds maximum nesting depth of {_MAX_AST_DEPTH}"
            recorder.add(_CAT_DYNAMIC_REFLECTION, f"ast-parse-error ({reason})", ())
            return recorder.findings, reason, None, None

        visitor = _PythonAstCapabilityVisitor(deadline=deadline, entry_name=entry_name)
        visitor.visit(tree)
    except _PythonAstTimeoutError as exc:
        reason = str(exc)
        recorder.add(_CAT_DYNAMIC_REFLECTION, f"ast-scan-timeout ({reason})", ())
        return recorder.findings, None, None, reason
    except (RecursionError, MemoryError, OverflowError):
        reason = f"Python AST exceeds maximum nesting depth of {_MAX_AST_DEPTH}"
        recorder.add(_CAT_DYNAMIC_REFLECTION, f"ast-parse-error ({reason})", ())
        return recorder.findings, reason, None, None

    alias_map, wildcard_imports, imported_partial_sensitive_modules = (
        _collect_import_and_alias_bindings(visitor, recorder)
    )

    for bare_name in visitor.bare_dynamic_names:
        recorder.add(_CAT_DYNAMIC_REFLECTION, f"token {bare_name}", (_PERM_HOST_UNSAFE,))

    for _bare_open in visitor.bare_open_names:
        recorder.add(_CAT_FILESYSTEM_IO, "open", (_PERM_FILE_READ, _PERM_FILE_WRITE))

    for call_target, call_args in visitor.calls:
        canonical = _resolve_canonical_target(call_target, alias_map)
        _inspect_canonical_symbol(
            canonical,
            call_args,
            alias_map,
            wildcard_imports,
            imported_partial_sensitive_modules,
            recorder,
        )

    for attr_target in visitor.attributes:
        canonical = _resolve_canonical_target(attr_target, alias_map)
        _inspect_canonical_symbol(
            canonical,
            None,
            alias_map,
            wildcard_imports,
            imported_partial_sensitive_modules,
            recorder,
        )

    return recorder.findings, None, None, None


def _compute_risk_level(findings: list[dict[str, Any]], undeclared_capabilities: list[str]) -> str:
    if not findings:
        return _RISK_LOW
    if any(f["category"] in _HIGH_RISK_CATEGORIES for f in findings):
        return _RISK_HIGH
    if (
        any(cat in _UNDECLARED_HIGH_RISK_CATEGORIES for cat in undeclared_capabilities)
        or len(undeclared_capabilities) >= _UNDECLARED_HIGH_RISK_THRESHOLD
    ):
        return _RISK_HIGH
    return _RISK_MEDIUM


def _finalize_capability_findings(findings: list[dict[str, Any]]) -> dict[str, Any]:
    sorted_findings = sorted(
        findings,
        key=lambda f: (str(f["category"]), str(f["className"]), str(f["symbol"])),
    )
    undeclared_capabilities = sorted(
        {str(f["category"]) for f in sorted_findings if not f.get("declaredPermissionMatched")}
    )
    risk_level = _compute_risk_level(sorted_findings, undeclared_capabilities)
    return {
        "findings": sorted_findings,
        "undeclaredCapabilities": undeclared_capabilities,
        "riskLevel": risk_level,
    }


def _format_undeclared_capability_message(finding: dict[str, Any], risk_level: str) -> str:
    category = str(finding["category"])
    symbol = str(finding["symbol"])
    required = finding.get("requiredPermissions")
    if isinstance(required, list) and required:
        recommended = [str(p) for p in required]
    else:
        recommended = list(_RECOMMENDED_PERMS_BY_CATEGORY.get(category, ()))
    if recommended:
        perm_hint = f"Declare {', '.join(repr(p) for p in recommended)} in plugin.json permissions"
    else:
        perm_hint = "Resolve the static analysis error before submitting"
    review_note = (
        f"; '{category}' also triggers manual maintainer security review in turboism-plugin-directory"
        if category in _HIGH_RISK_CATEGORIES
        else ""
    )
    return (
        f"Undeclared capability '{category}' via '{symbol}' (risk={risk_level}). "
        f"{perm_hint}{review_note}."
    )


def _audit_python_sources(
    manifest: Any,
    relative_files: dict[str, bytes],
    *,
    strict_preflight: bool = False,
    skip_entry_paths: set[str] | None = None,
    max_scan_seconds: float | None = None,
    max_file_scan_seconds: float | None = None,
) -> tuple[list[ValidationIssue], dict[str, Any]]:
    issues: list[ValidationIssue] = []
    declared_permissions = _normalize_declared_permissions(
        manifest.get("permissions") if isinstance(manifest, dict) else None
    )
    vendor_dir = _normalize_vendor_dir_for_audit(manifest)
    vendor_prefix = f"{vendor_dir}/"

    total_budget = (
        float(_facade_value("_AST_SCAN_TOTAL_TIMEOUT_SECONDS", _AST_SCAN_TOTAL_TIMEOUT_SECONDS))
        if max_scan_seconds is None
        else float(max_scan_seconds)
    )
    file_budget = (
        float(_facade_value("_AST_SCAN_FILE_TIMEOUT_SECONDS", _AST_SCAN_FILE_TIMEOUT_SECONDS))
        if max_file_scan_seconds is None
        else float(max_file_scan_seconds)
    )
    total_deadline = time.monotonic() + total_budget

    first_party_files = 0
    first_party_bytes = 0
    vendored_files = 0
    vendored_bytes = 0
    reported_first_party_count = False
    reported_first_party_bytes = False
    reported_vendored_count = False
    reported_vendored_bytes = False

    native_extension_files: list[str] = []
    all_findings: list[dict[str, Any]] = []
    skip_entry_paths = skip_entry_paths or set()

    for rel_path in sorted(relative_files):
        raw_bytes = relative_files[rel_path]
        native_suffix = _match_native_extension_suffix(rel_path)
        if native_suffix is not None:
            native_extension_files.append(rel_path)
            all_findings.append(
                {
                    "category": _CAT_NATIVE_OR_UNSAFE,
                    "className": rel_path,
                    "symbol": f"native extension ({native_suffix})",
                    "declaredPermissionMatched": _PERM_HOST_UNSAFE in declared_permissions,
                    "requiredPermissions": [_PERM_HOST_UNSAFE],
                }
            )
            continue

        if not _is_python_source_path(rel_path):
            continue

        file_size = len(raw_bytes)
        is_vendored = rel_path.startswith(vendor_prefix)
        if file_size > _MAX_PYTHON_FILE_BYTES:
            issues.append(
                ValidationIssue(
                    "PYTHON_SOURCE_FILE_TOO_LARGE",
                    rel_path,
                    f'Python source entry "{rel_path}" ({file_size} bytes) exceeds {_MAX_PYTHON_FILE_BYTES} bytes.',
                )
            )
            continue

        if is_vendored:
            vendored_files += 1
            vendored_bytes += file_size
            if vendored_files > _MAX_VENDORED_PYTHON_FILES and not reported_vendored_count:
                reported_vendored_count = True
                issues.append(
                    ValidationIssue(
                        "PYTHON_VENDORED_TOO_MANY_FILES",
                        vendor_dir,
                        f"Vendored Python directory '{vendor_dir}' contains more than {_MAX_VENDORED_PYTHON_FILES} Python source files.",
                    )
                )
            if vendored_bytes > _MAX_TOTAL_VENDORED_PYTHON_BYTES and not reported_vendored_bytes:
                reported_vendored_bytes = True
                issues.append(
                    ValidationIssue(
                        "PYTHON_VENDORED_TOO_LARGE",
                        vendor_dir,
                        f"Total vendored Python source bytes ({vendored_bytes} bytes) exceed {_MAX_TOTAL_VENDORED_PYTHON_BYTES} bytes.",
                    )
                )
        else:
            first_party_files += 1
            first_party_bytes += file_size
            if first_party_files > _MAX_PYTHON_FILES and not reported_first_party_count:
                reported_first_party_count = True
                issues.append(
                    ValidationIssue(
                        "PYTHON_SOURCE_TOO_MANY_FILES",
                        ".",
                        f"Plugin contains more than {_MAX_PYTHON_FILES} first-party Python source files.",
                    )
                )
            if first_party_bytes > _MAX_TOTAL_PYTHON_BYTES and not reported_first_party_bytes:
                reported_first_party_bytes = True
                issues.append(
                    ValidationIssue(
                        "PYTHON_SOURCE_TOO_LARGE",
                        ".",
                        f"Total first-party Python source bytes ({first_party_bytes} bytes) exceed {_MAX_TOTAL_PYTHON_BYTES} bytes.",
                    )
                )

        try:
            source_text = raw_bytes.decode("utf-8")
        except UnicodeDecodeError:
            if rel_path not in skip_entry_paths:
                issues.append(
                    ValidationIssue(
                        "PYTHON_SOURCE_INVALID_UTF8",
                        rel_path,
                        f'Python source entry "{rel_path}" is not valid UTF-8.',
                    )
                )
            continue

        now = time.monotonic()
        if now > total_deadline:
            reason = f"Python AST scan exceeded total time budget of {total_budget:.2f}s"
            all_findings.append(
                {
                    "category": _CAT_DYNAMIC_REFLECTION,
                    "className": rel_path,
                    "symbol": f"ast-scan-timeout ({reason})",
                    "declaredPermissionMatched": False,
                    "requiredPermissions": [],
                }
            )
            issues.append(
                ValidationIssue(
                    "PYTHON_AST_TIMEOUT",
                    rel_path,
                    f'Python source entry "{rel_path}": {reason}.',
                )
            )
            break

        file_deadline = min(total_deadline, now + file_budget)
        file_findings, depth_error, syntax_error, timeout_error = _scan_python_source_ast(
            source_text, rel_path, declared_permissions, deadline=file_deadline
        )
        all_findings.extend(file_findings)
        if timeout_error is not None:
            issues.append(
                ValidationIssue(
                    "PYTHON_AST_TIMEOUT",
                    rel_path,
                    f'Python source entry "{rel_path}": {timeout_error}.',
                )
            )
            if time.monotonic() > total_deadline:
                break
        elif depth_error is not None:
            issues.append(
                ValidationIssue(
                    "PYTHON_AST_DEPTH_EXCEEDED",
                    rel_path,
                    f'Python source entry "{rel_path}": {depth_error}.',
                )
            )
        elif syntax_error is not None and rel_path not in skip_entry_paths:
            issues.append(
                ValidationIssue(
                    "PYTHON_SOURCE_SYNTAX_ERROR",
                    rel_path,
                    syntax_error,
                )
            )

    finalized = _finalize_capability_findings(all_findings)
    risk_level = finalized["riskLevel"]
    undeclared_severity = "error" if strict_preflight else "warning"
    for finding in finalized["findings"]:
        if not finding["declaredPermissionMatched"]:
            if not strict_preflight and str(finding["symbol"]).startswith("native extension ("):
                continue
            issues.append(
                ValidationIssue(
                    "PYTHON_AST_UNDECLARED_CAPABILITY",
                    str(finding["className"]),
                    _format_undeclared_capability_message(finding, risk_level),
                    severity=undeclared_severity,
                )
            )

    report: dict[str, Any] = {
        "status": "python-ast",
        "scannedFileCount": first_party_files + vendored_files,
        "firstPartyFileCount": first_party_files,
        "vendoredFileCount": vendored_files,
        "firstPartyBytes": first_party_bytes,
        "vendoredBytes": vendored_bytes,
        "nativeExtensionFiles": sorted(native_extension_files),
        "riskLevel": risk_level,
        "undeclaredCapabilities": finalized["undeclaredCapabilities"],
        "findings": [
            {
                "category": f["category"],
                "className": f["className"],
                "symbol": f["symbol"],
                "declaredPermissionMatched": f["declaredPermissionMatched"],
            }
            for f in finalized["findings"]
        ],
    }
    return issues, report
