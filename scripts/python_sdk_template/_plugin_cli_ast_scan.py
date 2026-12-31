"""Static Python AST capability scanning and permission auditing for plugin_cli."""

from __future__ import annotations

import ast
import io
import re
import tokenize
import unicodedata
from typing import Any

from ._plugin_cli_contracts import (
    _ALLOWED_PEP263_ENCODINGS,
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
    _IO_LIKE_MODULES,
    _MAX_ALIAS_HOPS,
    _MAX_AST_DEPTH,
    _NAMESPACE_REFLECTION_BUILTINS,
    _NATIVE_UNSAFE_MODULES,
    _NETWORK_MODULES,
    _OS_LIKE_MODULES,
    _PERM_FILE_READ,
    _PERM_FILE_WRITE,
    _PERM_HOST_UNSAFE,
    _PERM_NETWORK_FETCH,
    _PERM_PROCESS_RUN,
    _PROCESS_MODULES,
    _PYTHON_KEYWORDS,
    _PYTHON_SOURCE_EXTENSIONS,
    _REFLECTION_BUILTINS,
    _SENSITIVE_DUNDER_ATTRS,
    _SENSITIVE_FRAME_ATTRS,
    _SENSITIVE_WILDCARD_EXTRA_MODULES,
    _check_ast_deadline,
    _normalize_relative_path,
)

_RE_OPEN_WRITE_MODE = re.compile(r"[wax+]")
_RE_SYS_MODULES_SUBSCRIPT = re.compile(r'^sys\.modules\["([^"]+)"\](?:\.(.+))?$')
_RE_PEP263_CODING = re.compile(r"^[ \t\f]*#.*?coding[:=][ \t]*([-\w.]+)")
_DYNAMIC_IDENTIFIER_NAMES: frozenset[str] = (
    _DYNAMIC_BUILTINS | _NAMESPACE_REFLECTION_BUILTINS | frozenset({"__builtins__"})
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
    if not canonical or "." not in canonical:
        return None
    segments = canonical.split(".")
    for seg in segments[1:]:
        clean = re.split(r"[([]", seg, maxsplit=1)[0]
        if clean in _SENSITIVE_DUNDER_ATTRS or clean in _SENSITIVE_FRAME_ATTRS:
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
