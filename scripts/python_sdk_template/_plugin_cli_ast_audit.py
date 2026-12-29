"""Static Python AST capability scanning and permission auditing for plugin_cli."""

from __future__ import annotations

import ast
import io
import re
import time
import tokenize
import unicodedata
from typing import Any

from ._plugin_cli_contracts import (
    _ALLOWED_PEP263_ENCODINGS,
    _AST_SCAN_FILE_TIMEOUT_SECONDS,
    _AST_SCAN_TOTAL_TIMEOUT_SECONDS,
    _ASYNCIO_PROCESS_ATTRS,
    _CAT_DYNAMIC_REFLECTION,
    _CAT_FILESYSTEM_IO,
    _CAT_NATIVE_OR_UNSAFE,
    _CAT_NETWORK_IO,
    _CAT_PROCESS_EXECUTION,
    _DEFAULT_VENDOR_DIR,
    _DYNAMIC_BUILTINS,
    _DYNAMIC_MODULES,
    _EXTRA_SENSITIVE_BUILTINS,
    _FILESYSTEM_MODULES,
    _HIGH_RISK_CATEGORIES,
    _IO_LIKE_MODULES,
    _IO_OPEN_ATTRS,
    _MAX_ALIAS_HOPS,
    _MAX_ALIAS_PASSES,
    _MAX_AST_DEPTH,
    _MAX_PYTHON_FILE_BYTES,
    _MAX_PYTHON_FILES,
    _MAX_TOTAL_PYTHON_BYTES,
    _MAX_TOTAL_VENDORED_PYTHON_BYTES,
    _MAX_VENDORED_PYTHON_FILES,
    _NAMESPACE_REFLECTION_BUILTINS,
    _NATIVE_UNSAFE_MODULES,
    _NETWORK_MODULES,
    _OS_LIKE_MODULES,
    _OS_PROCESS_ATTRS,
    _OS_READ_ATTRS,
    _OS_WRITE_ATTRS,
    _PATHLIB_PATH_CLASSES,
    _PATHLIB_READ_METHODS,
    _PATHLIB_WRITE_METHODS,
    _PERM_FILE_READ,
    _PERM_FILE_WRITE,
    _PERM_HOST_UNSAFE,
    _PERM_NETWORK_FETCH,
    _PERM_PROCESS_RUN,
    _PROCESS_MODULES,
    _PYTHON_KEYWORDS,
    _PYTHON_SOURCE_EXTENSIONS,
    _RECOMMENDED_PERMS_BY_CATEGORY,
    _REFLECTION_BUILTINS,
    _RISK_HIGH,
    _RISK_LOW,
    _RISK_MEDIUM,
    _SENSITIVE_DUNDER_ATTRS,
    _SENSITIVE_WILDCARD_EXTRA_MODULES,
    _SHUTIL_WRITE_ATTRS,
    _TEMPFILE_WRITE_ATTRS,
    _UNDECLARED_HIGH_RISK_CATEGORIES,
    _UNDECLARED_HIGH_RISK_THRESHOLD,
    ValidationIssue,
    _check_ast_deadline,
    _facade_value,
    _match_native_extension_suffix,
    _normalize_relative_path,
    _parse_ast_with_deadline,
    _PythonAstTimeoutError,
)

_RE_OPEN_WRITE_MODE = re.compile(r"[wax+]")
_RE_SYS_MODULES_SUBSCRIPT = re.compile(r'^sys\.modules\["([^"]+)"\](?:\.(.+))?$')
_RE_PEP263_CODING = re.compile(r"^[ \t\f]*#.*?coding[:=][ \t]*([-\w.]+)")
_DYNAMIC_IDENTIFIER_NAMES: frozenset[str] = _DYNAMIC_BUILTINS | frozenset(
    {"__builtins__", "globals", "locals"}
)


def _normalize_declared_permissions(declared_permissions: Any) -> frozenset[str]:
    result: set[str] = set()
    if not isinstance(declared_permissions, list):
        return frozenset()
    for item in declared_permissions:
        if isinstance(item, str):
            trimmed = item.strip()
            if trimmed:
                result.add(trimmed)
        elif isinstance(item, dict) and isinstance(item.get("id"), str):
            trimmed = item["id"].strip()
            if trimmed:
                result.add(trimmed)
    return frozenset(result)


def _normalize_vendor_dir_for_audit(manifest: Any) -> str:
    raw_vendor: Any = None
    if isinstance(manifest, dict):
        python_cfg = manifest.get("python")
        if isinstance(python_cfg, dict) and isinstance(python_cfg.get("vendorDir"), str):
            raw_vendor = python_cfg["vendorDir"]
    if not isinstance(raw_vendor, str):
        return _DEFAULT_VENDOR_DIR
    norm = _normalize_relative_path(raw_vendor.strip())
    return norm if norm is not None else _DEFAULT_VENDOR_DIR


def _is_python_source_path(rel_path: str) -> bool:
    lower = rel_path.lower()
    return any(lower.endswith(ext) for ext in _PYTHON_SOURCE_EXTENSIONS)


def _classify_module_name(module_name: str) -> tuple[str, tuple[str, ...]] | None:
    if not module_name:
        return None
    clean_name = re.split(r"[([]", module_name, maxsplit=1)[0]
    if not clean_name:
        return None
    parts = clean_name.split(".")
    for length in range(len(parts), 0, -1):
        prefix = ".".join(parts[:length])
        if prefix in _PROCESS_MODULES:
            return _CAT_PROCESS_EXECUTION, (_PERM_PROCESS_RUN,)
        if prefix in _NATIVE_UNSAFE_MODULES:
            return _CAT_NATIVE_OR_UNSAFE, (_PERM_HOST_UNSAFE,)
        if prefix in _DYNAMIC_MODULES:
            return _CAT_DYNAMIC_REFLECTION, (_PERM_HOST_UNSAFE,)
        if prefix in _NETWORK_MODULES:
            return _CAT_NETWORK_IO, (_PERM_NETWORK_FETCH,)
        if prefix in _FILESYSTEM_MODULES:
            return _CAT_FILESYSTEM_IO, (_PERM_FILE_READ, _PERM_FILE_WRITE)
    return None


def _is_sensitive_wildcard_module(mod: str) -> bool:
    if not mod:
        return False
    if _classify_module_name(mod) is not None:
        return True
    return (
        mod in _OS_LIKE_MODULES
        or mod in _IO_LIKE_MODULES
        or mod in _SENSITIVE_WILDCARD_EXTRA_MODULES
    )


def _is_sensitive_normalized_identifier(name: str) -> bool:
    if not name:
        return False
    if name in _PYTHON_KEYWORDS:
        return True
    if (
        name in _DYNAMIC_BUILTINS
        or name in _REFLECTION_BUILTINS
        or name in _EXTRA_SENSITIVE_BUILTINS
    ):
        return True
    if (
        _classify_module_name(name) is not None
        or name in _OS_LIKE_MODULES
        or name in _IO_LIKE_MODULES
        or name in _SENSITIVE_WILDCARD_EXTRA_MODULES
        or name in ("pathlib", "urllib")
    ):
        return True
    return name.startswith("__") and name.endswith("__") and len(name) > 4


def _is_sensitive_alias_source(canonical: str) -> bool:
    if not canonical:
        return False
    clean_root = re.split(r"[.([]", canonical, maxsplit=1)[0]
    if not clean_root:
        return False
    if _classify_module_name(canonical) is not None:
        return True
    return (
        clean_root in _OS_LIKE_MODULES
        or clean_root in _IO_LIKE_MODULES
        or clean_root in _DYNAMIC_BUILTINS
        or clean_root in _REFLECTION_BUILTINS
        or clean_root in _NAMESPACE_REFLECTION_BUILTINS
        or clean_root in _SENSITIVE_WILDCARD_EXTRA_MODULES
        or clean_root
        in (
            "open",
            "builtins",
            "__builtins__",
            "pathlib",
            "Path",
            "PosixPath",
            "WindowsPath",
            "urllib",
        )
    )


def _extract_pep263_encoding(source: str) -> str | None:
    if not source:
        return None
    normalized = source[1:] if source.startswith("\ufeff") else source
    for line in re.split(r"\r\n|\r|\n", normalized, maxsplit=2)[:2]:
        match = _RE_PEP263_CODING.match(line)
        if match is not None:
            return match.group(1)
    return None


def _is_allowed_pep263_encoding(encoding: str) -> bool:
    normalized = re.sub(r"[_-]+", "-", encoding.strip().lower())
    return normalized in _ALLOWED_PEP263_ENCODINGS


def _extract_sensitive_dunder_attr(canonical: str) -> str | None:
    if not canonical or "__" not in canonical:
        return None
    segments = canonical.split(".")
    for seg in segments[1:]:
        clean = re.split(r"[([]", seg, maxsplit=1)[0]
        if clean in _SENSITIVE_DUNDER_ATTRS:
            return clean
    return None


def _resolve_canonical_target(
    target: str,
    alias_map: dict[str, str],
    visited: frozenset[str] = frozenset(),
    hops: int = 0,
) -> str:
    if hops >= _MAX_ALIAS_HOPS:
        return target
    paren_idx = target.find("()")
    if paren_idx != -1:
        head = target[:paren_idx]
        tail = target[paren_idx:]
        resolved_head = _resolve_canonical_target(head, alias_map, visited, hops + 1)
        return f"{resolved_head}{tail}"
    bracket_idx = target.find("[")
    if bracket_idx != -1:
        head = target[:bracket_idx]
        tail = target[bracket_idx:]
        return f"{_resolve_canonical_target(head, alias_map, visited, hops + 1)}{tail}"
    parts = target.split(".")
    if parts[0] in alias_map and parts[0] not in visited:
        next_visited = visited | {parts[0]}
        mapped = alias_map[parts[0]]
        expanded = mapped if len(parts) == 1 else f"{mapped}.{'.'.join(parts[1:])}"
        if expanded != target:
            return _resolve_canonical_target(expanded, alias_map, next_visited, hops + 1)
        return expanded
    return target


def _ast_expr_to_target(node: ast.AST) -> str:
    if isinstance(node, ast.Name):
        return node.id
    if isinstance(node, ast.Attribute):
        base = _ast_expr_to_target(node.value)
        return f"{base}.{node.attr}" if base else f"<expr>.{node.attr}"
    if isinstance(node, ast.Subscript):
        base = _ast_expr_to_target(node.value) or "<expr>"
        slc = node.slice
        if isinstance(slc, ast.Constant) and isinstance(slc.value, str):
            return f'{base}["{slc.value}"]'
        return f"{base}[...]"
    if isinstance(node, ast.Call):
        func_target = _ast_expr_to_target(node.func) or "<expr>"
        return f"{func_target}()"
    if isinstance(node, ast.NamedExpr):
        return _ast_expr_to_target(node.value)
    if isinstance(node, ast.BinOp) and isinstance(node.op, ast.Div):
        left = _ast_expr_to_target(node.left)
        if left != "<expr>":
            return left
    return "<expr>"


def _extract_dotted_ident(node: ast.AST) -> str | None:
    if isinstance(node, ast.Name):
        return node.id
    if isinstance(node, ast.Attribute):
        base = _extract_dotted_ident(node.value)
        if base is not None:
            return f"{base}.{node.attr}"
    return None


def _expr_has_call_or_subscript(node: ast.AST) -> bool:
    stack: list[ast.AST] = [node]
    while stack:
        current = stack.pop()
        if isinstance(current, (ast.Call, ast.Subscript)):
            return True
        stack.extend(ast.iter_child_nodes(current))
    return False


def _extract_call_arg_info(call: ast.Call) -> list[dict[str, Any]]:
    arg_infos: list[dict[str, Any]] = []
    for arg in call.args:
        arg_infos.append(
            {
                "keyword": None,
                "isStarred": isinstance(arg, ast.Starred),
                "isKwargs": False,
                "stringValue": arg.value
                if isinstance(arg, ast.Constant) and isinstance(arg.value, str)
                else None,
                "identValue": _extract_dotted_ident(arg),
                "hasCallOrSubscript": _expr_has_call_or_subscript(arg),
            }
        )
    for kw in call.keywords:
        val = kw.value
        arg_infos.append(
            {
                "keyword": kw.arg,
                "isStarred": False,
                "isKwargs": kw.arg is None,
                "stringValue": val.value
                if isinstance(val, ast.Constant) and isinstance(val.value, str)
                else None,
                "identValue": _extract_dotted_ident(val),
                "hasCallOrSubscript": _expr_has_call_or_subscript(val),
            }
        )
    return arg_infos


def _resolve_open_permissions(
    args: list[dict[str, Any]], *, mode_arg_index: int = 1
) -> tuple[str, ...]:
    mode: str | None = None
    has_unknown_mode = False
    for arg in args:
        if arg.get("keyword") == "mode":
            if isinstance(arg.get("stringValue"), str):
                mode = arg["stringValue"]
            else:
                has_unknown_mode = True
            break
        if arg.get("isStarred"):
            has_unknown_mode = True
    if mode is None and not has_unknown_mode:
        if (
            len(args) > mode_arg_index
            and args[mode_arg_index].get("keyword") is None
            and not args[mode_arg_index].get("isKwargs")
        ):
            val = args[mode_arg_index].get("stringValue")
            if isinstance(val, str):
                mode = val
            else:
                has_unknown_mode = True
        elif any(arg.get("isKwargs") for arg in args):
            has_unknown_mode = True
    if mode is None:
        if has_unknown_mode or (mode_arg_index == 1 and len(args) >= 2):
            return (_PERM_FILE_READ, _PERM_FILE_WRITE)
        return (_PERM_FILE_READ,)
    if _RE_OPEN_WRITE_MODE.search(mode):
        return (_PERM_FILE_WRITE,)
    return (_PERM_FILE_READ,)


def _max_ast_tree_depth(
    tree: ast.AST, *, deadline: float | None = None, entry_name: str = "<source>"
) -> int:
    max_depth = 0
    steps = 0
    stack: list[tuple[ast.AST, int]] = [(tree, 0)]
    while stack:
        steps += 1
        if (steps & 4095) == 0:
            _check_ast_deadline(deadline, entry_name)
        node, depth = stack.pop()
        if depth > max_depth:
            max_depth = depth
        if max_depth > _MAX_AST_DEPTH:
            return max_depth
        for child in ast.iter_child_nodes(node):
            if isinstance(child, (ast.Load, ast.Store, ast.Del)):
                continue
            stack.append((child, depth + 1))
    return max_depth


def _scan_tokens_for_depth_and_unicode(
    source_text: str, *, deadline: float | None = None, entry_name: str = "<source>"
) -> tuple[int, list[str]]:
    max_delim_depth = 0
    delim_depth = 0
    unicode_sensitive: list[str] = []
    steps = 0
    try:
        for tok in tokenize.generate_tokens(io.StringIO(source_text).readline):
            steps += 1
            if (steps & 4095) == 0:
                _check_ast_deadline(deadline, entry_name)
            if tok.type == tokenize.OP:
                if tok.string in ("(", "[", "{"):
                    delim_depth += 1
                    if delim_depth > max_delim_depth:
                        max_delim_depth = delim_depth
                elif tok.string in (")", "]", "}"):
                    delim_depth = max(0, delim_depth - 1)
            elif tok.type == tokenize.NAME and not tok.string.isascii():
                normalized = unicodedata.normalize("NFKC", tok.string)
                if _is_sensitive_normalized_identifier(normalized):
                    unicode_sensitive.append(normalized)
    except (tokenize.TokenError, IndentationError):
        pass
    except (RecursionError, MemoryError, OverflowError):
        return _MAX_AST_DEPTH + 1, unicode_sensitive
    return max_delim_depth, unicode_sensitive


class _PythonAstCapabilityVisitor(ast.NodeVisitor):
    """Read-only static AST visitor collecting imports, aliases, calls, and attributes."""

    def __init__(self, *, deadline: float | None = None, entry_name: str = "<source>") -> None:
        self.imports: list[ast.Import | ast.ImportFrom] = []
        self.assignments: list[tuple[str, str]] = []
        self.calls: list[tuple[str, list[dict[str, Any]]]] = []
        self.attributes: list[str] = []
        self.bare_dynamic_names: list[str] = []
        self.bare_open_names: list[str] = []
        self._call_func_nodes: set[int] = set()
        self._deadline = deadline
        self._entry_name = entry_name
        self._visit_steps = 0

    def visit(self, node: ast.AST) -> Any:
        """Visit an AST node while enforcing the per-file and total scan deadline."""
        self._visit_steps += 1
        if (self._visit_steps & 4095) == 0:
            _check_ast_deadline(self._deadline, self._entry_name)
        return super().visit(node)

    def visit_Import(self, node: ast.Import) -> None:
        """Record ``import`` statement aliases and traverse child nodes."""
        self.imports.append(node)

    def visit_ImportFrom(self, node: ast.ImportFrom) -> None:
        """Record ``from ... import`` aliases and traverse child nodes."""
        self.imports.append(node)

    def _collect_target_names(self, target: ast.AST, out: list[str]) -> None:
        if isinstance(target, ast.Name):
            if target.id != "_":
                out.append(target.id)
        elif isinstance(target, ast.Starred):
            self._collect_target_names(target.value, out)
        elif isinstance(target, (ast.Tuple, ast.List)):
            for elt in target.elts:
                self._collect_target_names(elt, out)

    def _collect_value_targets(self, value: ast.AST, out: list[str]) -> None:
        if isinstance(value, (ast.Tuple, ast.List)):
            for elt in value.elts:
                self._collect_value_targets(elt, out)
            return
        source_target = _ast_expr_to_target(value)
        if source_target != "<expr>":
            out.append(source_target)

    def _record_assign_binding(self, target: ast.AST, value: ast.AST) -> None:
        if isinstance(target, ast.Name):
            if target.id == "_":
                return
            if isinstance(value, (ast.Tuple, ast.List)):
                sources: list[str] = []
                self._collect_value_targets(value, sources)
                for src in sources:
                    self.assignments.append((target.id, src))
            else:
                source_target = _ast_expr_to_target(value)
                if source_target != "<expr>":
                    self.assignments.append((target.id, source_target))
            return
        if isinstance(target, ast.Starred):
            self._record_assign_binding(target.value, value)
            return
        if isinstance(target, (ast.Tuple, ast.List)):
            if isinstance(value, (ast.Tuple, ast.List)):
                t_elts = target.elts
                v_elts = value.elts
                star_indices = [i for i, elt in enumerate(t_elts) if isinstance(elt, ast.Starred)]
                if not star_indices and len(t_elts) == len(v_elts):
                    for t_elt, v_elt in zip(t_elts, v_elts, strict=True):
                        self._record_assign_binding(t_elt, v_elt)
                    return
                if len(star_indices) == 1 and len(v_elts) >= len(t_elts) - 1:
                    star_idx = star_indices[0]
                    suffix_count = len(t_elts) - 1 - star_idx
                    for i in range(star_idx):
                        self._record_assign_binding(t_elts[i], v_elts[i])
                    for i in range(suffix_count):
                        self._record_assign_binding(t_elts[-1 - i], v_elts[-1 - i])
                    mid_end = len(v_elts) - suffix_count
                    for i in range(star_idx, mid_end):
                        self._record_assign_binding(t_elts[star_idx], v_elts[i])
                    return
            target_names: list[str] = []
            value_sources: list[str] = []
            self._collect_target_names(target, target_names)
            self._collect_value_targets(value, value_sources)
            for name in target_names:
                for src in value_sources:
                    self.assignments.append((name, src))

    def visit_Assign(self, node: ast.Assign) -> None:
        """Record assignment aliases (including tuple/list unpacking) for capability resolution."""
        for target in node.targets:
            self._record_assign_binding(target, node.value)
        self.generic_visit(node)

    def visit_AnnAssign(self, node: ast.AnnAssign) -> None:
        """Record annotated assignment aliases for capability target resolution."""
        if node.value is not None:
            self._record_assign_binding(node.target, node.value)
        self.generic_visit(node)

    def visit_NamedExpr(self, node: ast.NamedExpr) -> None:
        """Record walrus operator (``:=``) aliases for capability target resolution."""
        self._record_assign_binding(node.target, node.value)
        self.generic_visit(node)

    def visit_Call(self, node: ast.Call) -> None:
        """Record call expressions for static capability classification."""
        self._call_func_nodes.add(id(node.func))
        target = _ast_expr_to_target(node.func)
        if target != "<expr>":
            self.calls.append((target, _extract_call_arg_info(node)))
        self.generic_visit(node)

    def visit_Attribute(self, node: ast.Attribute) -> None:
        """Record attribute accesses for sensitive dunder and reflection detection."""
        if id(node) not in self._call_func_nodes:
            target = _ast_expr_to_target(node)
            if target != "<expr>":
                self.attributes.append(target)
        self.generic_visit(node)

    def visit_Subscript(self, node: ast.Subscript) -> None:
        """Record subscript expressions for ``sys.modules`` and builtin lookup detection."""
        if id(node) not in self._call_func_nodes:
            target = _ast_expr_to_target(node)
            if target != "<expr>":
                self.attributes.append(target)
        self.generic_visit(node)

    def visit_Name(self, node: ast.Name) -> None:
        """Record bare identifier references for sensitive builtin detection."""
        if node.id in _DYNAMIC_IDENTIFIER_NAMES:
            self.bare_dynamic_names.append(node.id)
        elif node.id == "open" and id(node) not in self._call_func_nodes:
            self.bare_open_names.append(node.id)
        self.generic_visit(node)


def _scan_python_source_ast(
    source_text: str,
    entry_name: str,
    declared_permissions: frozenset[str],
    *,
    deadline: float | None = None,
) -> tuple[list[dict[str, Any]], str | None, str | None, str | None]:
    findings: list[dict[str, Any]] = []
    findings_by_key: dict[tuple[str, str, str], dict[str, Any]] = {}

    def add_finding(category: str, symbol: str, required_permissions: tuple[str, ...]) -> None:
        """Append a deduplicated static capability finding for the current source file."""
        key = (category, entry_name, symbol)
        existing = findings_by_key.get(key)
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
                    perm in declared_permissions for perm in merged_perms
                )
            return
        declared_matched = bool(required_permissions) and all(
            perm in declared_permissions for perm in required_permissions
        )
        entry = {
            "category": category,
            "className": entry_name,
            "symbol": symbol,
            "declaredPermissionMatched": declared_matched,
            "requiredPermissions": list(required_permissions),
        }
        findings_by_key[key] = entry
        findings.append(entry)

    # Fail-closed on non-UTF-8 PEP 263 source encoding declarations (e.g. unicode_escape,
    # raw_unicode_escape, latin-1) that rewrite the character stream before Python lexing.
    declared_encoding = _extract_pep263_encoding(source_text)
    if declared_encoding is not None and not _is_allowed_pep263_encoding(declared_encoding):
        add_finding(_CAT_DYNAMIC_REFLECTION, f"pep263-encoding ({declared_encoding})", ())

    parse_source = source_text[1:] if source_text.startswith("\ufeff") else source_text

    try:
        delim_depth, unicode_sensitive = _scan_tokens_for_depth_and_unicode(
            parse_source, deadline=deadline, entry_name=entry_name
        )
    except _PythonAstTimeoutError as exc:
        reason = str(exc)
        add_finding(_CAT_DYNAMIC_REFLECTION, f"ast-scan-timeout ({reason})", ())
        return findings, None, None, reason

    for ident in unicode_sensitive:
        add_finding(_CAT_DYNAMIC_REFLECTION, f"unicode {ident}", (_PERM_HOST_UNSAFE,))

    if delim_depth > _MAX_AST_DEPTH:
        reason = f"Python AST exceeds maximum nesting depth of {_MAX_AST_DEPTH}"
        add_finding(_CAT_DYNAMIC_REFLECTION, f"ast-parse-error ({reason})", ())
        return findings, reason, None, None

    try:
        tree = _parse_ast_with_deadline(parse_source, entry_name, deadline)
    except _PythonAstTimeoutError as exc:
        reason = str(exc)
        add_finding(_CAT_DYNAMIC_REFLECTION, f"ast-scan-timeout ({reason})", ())
        return findings, None, None, reason
    except (RecursionError, MemoryError, OverflowError):
        reason = f"Python AST exceeds maximum nesting depth of {_MAX_AST_DEPTH}"
        add_finding(_CAT_DYNAMIC_REFLECTION, f"ast-parse-error ({reason})", ())
        return findings, reason, None, None
    except SyntaxError as exc:
        reason = f"SyntaxError in {entry_name} (line {exc.lineno}): {exc.msg}"
        add_finding(_CAT_DYNAMIC_REFLECTION, f"ast-parse-error ({reason})", ())
        return findings, None, reason, None

    try:
        if _max_ast_tree_depth(tree, deadline=deadline, entry_name=entry_name) > _MAX_AST_DEPTH:
            reason = f"Python AST exceeds maximum nesting depth of {_MAX_AST_DEPTH}"
            add_finding(_CAT_DYNAMIC_REFLECTION, f"ast-parse-error ({reason})", ())
            return findings, reason, None, None

        visitor = _PythonAstCapabilityVisitor(deadline=deadline, entry_name=entry_name)
        visitor.visit(tree)
    except _PythonAstTimeoutError as exc:
        reason = str(exc)
        add_finding(_CAT_DYNAMIC_REFLECTION, f"ast-scan-timeout ({reason})", ())
        return findings, None, None, reason
    except (RecursionError, MemoryError, OverflowError):
        reason = f"Python AST exceeds maximum nesting depth of {_MAX_AST_DEPTH}"
        add_finding(_CAT_DYNAMIC_REFLECTION, f"ast-parse-error ({reason})", ())
        return findings, reason, None, None

    alias_map: dict[str, str] = {}
    wildcard_imports: set[str] = set()
    imported_os_like_modules: set[str] = set()

    for imp in visitor.imports:
        if isinstance(imp, ast.Import):
            for alias in imp.names:
                root_mod = alias.name.split(".", 1)[0]
                if root_mod in _OS_LIKE_MODULES:
                    imported_os_like_modules.add(root_mod)
                local_name = alias.asname or root_mod
                alias_map[local_name] = alias.name if alias.asname else root_mod
                match = _classify_module_name(alias.name)
                if match is not None:
                    add_finding(match[0], f"import {alias.name}", match[1])
        elif isinstance(imp, ast.ImportFrom):
            if imp.level > 0:
                continue
            mod = imp.module or ""
            if mod in _OS_LIKE_MODULES:
                imported_os_like_modules.add(mod)
            mod_match = _classify_module_name(mod)
            for alias in imp.names:
                full_name = f"{mod}.{alias.name}" if mod else alias.name
                if alias.name == "*":
                    if mod:
                        wildcard_imports.add(mod)
                        if _is_sensitive_wildcard_module(mod):
                            add_finding(
                                _CAT_DYNAMIC_REFLECTION,
                                f"from {mod} import *",
                                (_PERM_HOST_UNSAFE,),
                            )
                    if mod_match is not None:
                        add_finding(mod_match[0], full_name, mod_match[1])
                    continue
                local_name = alias.asname or alias.name
                alias_map[local_name] = full_name
                full_match = _classify_module_name(full_name)
                if full_match is not None:
                    add_finding(full_match[0], full_name, full_match[1])
                elif mod_match is not None:
                    add_finding(mod_match[0], full_name, mod_match[1])
                elif mod in _OS_LIKE_MODULES:
                    if alias.name in _OS_PROCESS_ATTRS:
                        add_finding(_CAT_PROCESS_EXECUTION, full_name, (_PERM_PROCESS_RUN,))
                    elif alias.name in _OS_WRITE_ATTRS:
                        add_finding(_CAT_FILESYSTEM_IO, full_name, (_PERM_FILE_WRITE,))
                    elif alias.name in _OS_READ_ATTRS:
                        add_finding(_CAT_FILESYSTEM_IO, full_name, (_PERM_FILE_READ,))
                elif mod == "shutil" and alias.name in _SHUTIL_WRITE_ATTRS:
                    add_finding(_CAT_FILESYSTEM_IO, full_name, (_PERM_FILE_WRITE,))
                elif mod in _IO_LIKE_MODULES and alias.name in _IO_OPEN_ATTRS:
                    add_finding(_CAT_FILESYSTEM_IO, full_name, (_PERM_FILE_READ, _PERM_FILE_WRITE))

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

    def is_suspicious_reflection_call(args: list[dict[str, Any]] | None) -> bool:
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
            or attr_str in _DYNAMIC_BUILTINS
            or attr_str in _OS_PROCESS_ATTRS
        )

    def inspect_symbol(canonical: str, args: list[dict[str, Any]] | None) -> None:
        """Classify a resolved canonical symbol reference into capability findings."""
        sensitive_dunder = _extract_sensitive_dunder_attr(canonical)
        if sensitive_dunder is not None:
            add_finding(_CAT_DYNAMIC_REFLECTION, f".{sensitive_dunder}", (_PERM_HOST_UNSAFE,))

        if canonical.startswith("sys.modules["):
            add_finding(_CAT_DYNAMIC_REFLECTION, "sys.modules", (_PERM_HOST_UNSAFE,))
            mod_match_re = _RE_SYS_MODULES_SUBSCRIPT.match(canonical)
            if mod_match_re:
                mod_name = mod_match_re.group(1)
                attr_tail = mod_match_re.group(2)
                if attr_tail:
                    inspect_symbol(f"{mod_name}.{attr_tail}", args)
                else:
                    mod_cls = _classify_module_name(mod_name)
                    if mod_cls is not None:
                        add_finding(mod_cls[0], f'sys.modules["{mod_name}"]', mod_cls[1])
            return

        if canonical in _DYNAMIC_BUILTINS:
            add_finding(_CAT_DYNAMIC_REFLECTION, canonical, (_PERM_HOST_UNSAFE,))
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
            add_finding(_CAT_DYNAMIC_REFLECTION, call_chain_root, (_PERM_HOST_UNSAFE,))
            return

        if canonical in _REFLECTION_BUILTINS or (
            canonical.startswith("builtins.") and canonical[9:] in _REFLECTION_BUILTINS
        ):
            if is_suspicious_reflection_call(args):
                add_finding(_CAT_DYNAMIC_REFLECTION, canonical, (_PERM_HOST_UNSAFE,))
                if (
                    isinstance(args, list)
                    and len(args) >= 2
                    and isinstance(args[0].get("identValue"), str)
                    and isinstance(args[1].get("stringValue"), str)
                ):
                    resolved_target = _resolve_canonical_target(args[0]["identValue"], alias_map)
                    inspect_symbol(f"{resolved_target}.{args[1]['stringValue']}", None)
            return

        if canonical in ("open", "io.open", "_io.open", "builtins.open"):
            perms = (
                _resolve_open_permissions(args)
                if args is not None
                else (_PERM_FILE_READ, _PERM_FILE_WRITE)
            )
            add_finding(_CAT_FILESYSTEM_IO, canonical, perms)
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
                    add_finding(_CAT_FILESYSTEM_IO, "pathlib.Path.open", perms)
                    return
                if method in _PATHLIB_WRITE_METHODS:
                    add_finding(_CAT_FILESYSTEM_IO, f"pathlib.Path.{method}", (_PERM_FILE_WRITE,))
                    return
                if method in _PATHLIB_READ_METHODS:
                    add_finding(_CAT_FILESYSTEM_IO, f"pathlib.Path.{method}", (_PERM_FILE_READ,))
                    return

        dot_idx = canonical.find(".")
        if dot_idx == -1 and wildcard_imports:
            for wildcard_mod in sorted(wildcard_imports):
                if wildcard_mod in _OS_LIKE_MODULES:
                    if canonical in _OS_PROCESS_ATTRS:
                        add_finding(
                            _CAT_PROCESS_EXECUTION,
                            f"{wildcard_mod}.{canonical}",
                            (_PERM_PROCESS_RUN,),
                        )
                        return
                    if canonical in _OS_WRITE_ATTRS:
                        add_finding(
                            _CAT_FILESYSTEM_IO,
                            f"{wildcard_mod}.{canonical}",
                            (_PERM_FILE_WRITE,),
                        )
                        return
                    if canonical in _OS_READ_ATTRS:
                        add_finding(
                            _CAT_FILESYSTEM_IO,
                            f"{wildcard_mod}.{canonical}",
                            (_PERM_FILE_READ,),
                        )
                        return
                if wildcard_mod == "shutil" and canonical in _SHUTIL_WRITE_ATTRS:
                    add_finding(_CAT_FILESYSTEM_IO, f"shutil.{canonical}", (_PERM_FILE_WRITE,))
                    return
                if wildcard_mod in _IO_LIKE_MODULES and canonical in _IO_OPEN_ATTRS:
                    perms = (
                        _resolve_open_permissions(args)
                        if args is not None
                        else (_PERM_FILE_READ, _PERM_FILE_WRITE)
                    )
                    add_finding(_CAT_FILESYSTEM_IO, f"{wildcard_mod}.{canonical}", perms)
                    return
                if wildcard_mod == "tempfile" and canonical in _TEMPFILE_WRITE_ATTRS:
                    add_finding(_CAT_FILESYSTEM_IO, f"tempfile.{canonical}", (_PERM_FILE_WRITE,))
                    return
                if wildcard_mod == "asyncio" and canonical in _ASYNCIO_PROCESS_ATTRS:
                    add_finding(
                        _CAT_PROCESS_EXECUTION, f"asyncio.{canonical}", (_PERM_PROCESS_RUN,)
                    )
                    return
                if wildcard_mod == "operator" and canonical == "attrgetter":
                    add_finding(
                        _CAT_DYNAMIC_REFLECTION, "operator.attrgetter", (_PERM_HOST_UNSAFE,)
                    )
                    return
                if wildcard_mod == "sys" and canonical == "modules":
                    add_finding(_CAT_DYNAMIC_REFLECTION, "sys.modules", (_PERM_HOST_UNSAFE,))
                    return

        if dot_idx != -1:
            mod = canonical[:dot_idx]
            attr = re.split(r"[.([]", canonical[dot_idx + 1 :], maxsplit=1)[0]
            if mod in _OS_LIKE_MODULES:
                if attr in _OS_PROCESS_ATTRS:
                    add_finding(_CAT_PROCESS_EXECUTION, f"{mod}.{attr}", (_PERM_PROCESS_RUN,))
                    return
                if attr in _OS_WRITE_ATTRS:
                    add_finding(_CAT_FILESYSTEM_IO, f"{mod}.{attr}", (_PERM_FILE_WRITE,))
                    return
                if attr in _OS_READ_ATTRS:
                    add_finding(_CAT_FILESYSTEM_IO, f"{mod}.{attr}", (_PERM_FILE_READ,))
                    return
            if mod in _IO_LIKE_MODULES and attr in _IO_OPEN_ATTRS:
                perms = (
                    _resolve_open_permissions(args)
                    if args is not None
                    else (_PERM_FILE_READ, _PERM_FILE_WRITE)
                )
                add_finding(_CAT_FILESYSTEM_IO, f"{mod}.{attr}", perms)
                return
            if mod == "shutil" and attr in _SHUTIL_WRITE_ATTRS:
                add_finding(_CAT_FILESYSTEM_IO, f"shutil.{attr}", (_PERM_FILE_WRITE,))
                return
            if mod == "tempfile":
                add_finding(_CAT_FILESYSTEM_IO, f"tempfile.{attr}", (_PERM_FILE_WRITE,))
                return
            if mod == "builtins" and attr in _DYNAMIC_BUILTINS:
                add_finding(_CAT_DYNAMIC_REFLECTION, f"builtins.{attr}", (_PERM_HOST_UNSAFE,))
                return
            mod_cls = _classify_module_name(canonical)
            if mod_cls is not None:
                add_finding(mod_cls[0], canonical, mod_cls[1])
                return

        if dot_idx != -1 and args is not None:
            method_name = canonical.rsplit(".", 1)[1]
            if imported_os_like_modules and method_name in _OS_PROCESS_ATTRS:
                add_finding(_CAT_PROCESS_EXECUTION, f"*.{method_name}", (_PERM_PROCESS_RUN,))
            elif imported_os_like_modules and method_name in _OS_WRITE_ATTRS:
                add_finding(_CAT_FILESYSTEM_IO, f"*.{method_name}", (_PERM_FILE_WRITE,))
            elif imported_os_like_modules and method_name in _OS_READ_ATTRS:
                add_finding(_CAT_FILESYSTEM_IO, f"*.{method_name}", (_PERM_FILE_READ,))
            elif method_name in _PATHLIB_WRITE_METHODS:
                add_finding(_CAT_FILESYSTEM_IO, f"*.{method_name}", (_PERM_FILE_WRITE,))
            elif method_name in ("read_text", "read_bytes"):
                add_finding(_CAT_FILESYSTEM_IO, f"*.{method_name}", (_PERM_FILE_READ,))

    for bare_name in visitor.bare_dynamic_names:
        add_finding(_CAT_DYNAMIC_REFLECTION, f"token {bare_name}", (_PERM_HOST_UNSAFE,))

    for _bare_open in visitor.bare_open_names:
        add_finding(_CAT_FILESYSTEM_IO, "open", (_PERM_FILE_READ, _PERM_FILE_WRITE))

    for call_target, call_args in visitor.calls:
        canonical = _resolve_canonical_target(call_target, alias_map)
        inspect_symbol(canonical, call_args)

    for attr_target in visitor.attributes:
        canonical = _resolve_canonical_target(attr_target, alias_map)
        inspect_symbol(canonical, None)

    return findings, None, None, None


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
