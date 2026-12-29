"""Python runtime/CLI source resolution and bridge wire fact extraction."""

from __future__ import annotations

import ast
from collections.abc import Sequence
from pathlib import Path
from typing import Any

from sdk_api_compat_bridge_contract import _HANDSHAKE_FRAME_TYPES


def _const_str(node: ast.AST | None) -> str | None:
    if isinstance(node, ast.Constant) and isinstance(node.value, str):
        return node.value
    return None


def _const_int(node: ast.AST | None) -> int | None:
    if (
        isinstance(node, ast.Constant)
        and isinstance(node.value, int)
        and not isinstance(node.value, bool)
    ):
        return node.value
    return None


def _extract_dict_string_keys(node: ast.Dict) -> list[str]:
    keys: list[str] = []
    for key_node in node.keys:
        key_str = _const_str(key_node)
        if key_str is not None:
            keys.append(key_str)
    return sorted(set(keys))


def _resolve_string_expr(node: ast.AST | None, constants: dict[str, str]) -> str | None:
    literal = _const_str(node)
    if literal is not None:
        return literal
    if isinstance(node, ast.Name) and node.id in constants:
        return constants[node.id]
    return None


def _collect_python_dict_reads(node: ast.AST, var_names: set[str]) -> set[str]:
    """Collect string literal keys read via ``var[key]`` or ``var.get(key, ...)``."""
    keys: set[str] = set()
    for inner in ast.walk(node):
        if (
            isinstance(inner, ast.Subscript)
            and isinstance(inner.value, ast.Name)
            and inner.value.id in var_names
        ):
            key = _const_str(inner.slice)
            if key is not None:
                keys.add(key)
        elif (
            isinstance(inner, ast.Call)
            and isinstance(inner.func, ast.Attribute)
            and isinstance(inner.func.value, ast.Name)
            and inner.func.value.id in var_names
            and inner.func.attr == "get"
            and len(inner.args) >= 1
        ):
            key = _const_str(inner.args[0])
            if key is not None:
                keys.add(key)
    return keys


def _collect_python_dict_writes(node: ast.AST, var_names: set[str]) -> set[str]:
    """Collect string literal keys written via ``var[key] = ...``."""
    keys: set[str] = set()
    for inner in ast.walk(node):
        if (
            isinstance(inner, ast.Assign)
            and len(inner.targets) == 1
            and isinstance(inner.targets[0], ast.Subscript)
            and isinstance(inner.targets[0].value, ast.Name)
            and inner.targets[0].value.id in var_names
        ):
            key = _const_str(inner.targets[0].slice)
            if key is not None:
                keys.add(key)
    return keys


def _inspect_static_dict(node: ast.Dict) -> tuple[str | None, set[str], bool]:
    """Return ``(frame_type_or_none, literal_keys, is_dynamic)`` for an ``ast.Dict``."""
    keys: set[str] = set()
    ftype: str | None = None
    is_dynamic = False
    for k, v in zip(node.keys, node.values, strict=False):
        key_str = _const_str(k)
        if key_str is None:
            is_dynamic = True
            continue
        keys.add(key_str)
        if key_str == "t":
            val_str = _const_str(v)
            if val_str is None:
                is_dynamic = True
            else:
                ftype = val_str
    return ftype, keys, is_dynamic


def _iter_direct_expr_calls(node: ast.AST) -> list[ast.Call]:
    """Walk an expression (not entering nested statements/functions) and return ``ast.Call`` nodes."""
    calls: list[ast.Call] = []
    stack: list[ast.AST] = [node]
    while stack:
        cur = stack.pop()
        if isinstance(cur, (ast.FunctionDef, ast.AsyncFunctionDef, ast.ClassDef)):
            continue
        if isinstance(cur, ast.Call):
            calls.append(cur)
        for child in ast.iter_child_nodes(cur):
            if not isinstance(child, ast.stmt):
                stack.append(child)
    return calls


def _extract_python_runtime_frames(tree: ast.Module) -> dict[str, Any]:
    """Extract sent and received runtime frames and their field sets from ``_runtime.py``."""
    sent_sites: dict[str, list[tuple[set[str], set[str]]]] = {}
    unclassified_sends: list[str] = []

    def _record_sent(frame_type: str, always_keys: set[str], all_keys: set[str]) -> None:
        if frame_type in _HANDSHAKE_FRAME_TYPES:
            return
        sent_sites.setdefault(frame_type, []).append((set(always_keys), set(all_keys)))

    def _scan_scope(stmts: list[ast.stmt], fn_name: str | None) -> None:
        local_dicts: dict[str, dict[str, Any]] = {}

        def _classify_call(call: ast.Call) -> None:
            if not isinstance(call.func, ast.Attribute):
                return
            attr = call.func.attr
            lineno = getattr(call, "lineno", 0)

            if attr == "request":
                if len(call.args) < 2:
                    unclassified_sends.append(f"line {lineno}: request() with <2 args")
                    return
                op = _const_str(call.args[0])
                if op is None:
                    unclassified_sends.append(f"line {lineno}: request() with non-literal op")
                    return
                body_arg = call.args[1]
                if isinstance(body_arg, ast.Dict):
                    _ft, body_keys, is_dyn = _inspect_static_dict(body_arg)
                    if is_dyn:
                        unclassified_sends.append(
                            f"line {lineno}: request({op!r}, ...) with dynamic dict body"
                        )
                        return
                    keys = {"t", "id"} | body_keys
                    _record_sent(op, keys, keys)
                    return
                if isinstance(body_arg, ast.Name) and body_arg.id in local_dicts:
                    entry = local_dicts[body_arg.id]
                    if entry["dynamic"]:
                        unclassified_sends.append(
                            f"line {lineno}: request({op!r}, {body_arg.id}) uses dynamic dict"
                        )
                        return
                    _record_sent(
                        op,
                        {"t", "id"} | entry["always"],
                        {"t", "id"} | entry["all"],
                    )
                    return
                unclassified_sends.append(
                    f"line {lineno}: request({op!r}, ...) with unclassified body argument"
                )
                return

            if attr == "send_frame":
                # Single explicit forwarding call inside BridgeConnection.request(op, body)
                if (
                    fn_name == "request"
                    and len(call.args) == 1
                    and isinstance(call.args[0], ast.Name)
                    and call.args[0].id == "frame"
                ):
                    return
                if len(call.args) != 1 or call.keywords:
                    unclassified_sends.append(f"line {lineno}: send_frame() with unexpected args")
                    return
                arg = call.args[0]
                if isinstance(arg, ast.Dict):
                    ftype, keys, is_dyn = _inspect_static_dict(arg)
                    if ftype is None or is_dyn:
                        unclassified_sends.append(
                            f"line {lineno}: send_frame({{...}}) missing literal 't' or has dynamic keys"
                        )
                        return
                    _record_sent(ftype, keys, keys)
                    return
                if isinstance(arg, ast.Name) and arg.id in local_dicts:
                    entry = local_dicts[arg.id]
                    if entry["ftype"] is None or entry["dynamic"]:
                        unclassified_sends.append(
                            f"line {lineno}: send_frame({arg.id}) has unclassified or dynamic frame"
                        )
                        return
                    _record_sent(entry["ftype"], entry["always"], entry["all"])
                    return
                unclassified_sends.append(
                    f"line {lineno}: send_frame() argument cannot be statically classified"
                )

        def _apply_dict_update(var_name: str, call: ast.Call, conditional: bool) -> None:
            entry = local_dicts[var_name]
            if len(call.args) > 1:
                entry["dynamic"] = True
                return
            if len(call.args) == 1:
                arg0 = call.args[0]
                if isinstance(arg0, ast.Dict):
                    ftype, keys, is_dyn = _inspect_static_dict(arg0)
                    if is_dyn:
                        entry["dynamic"] = True
                    else:
                        entry["all"].update(keys)
                        if not conditional:
                            entry["always"].update(keys)
                        if ftype is not None:
                            if entry["ftype"] is not None and entry["ftype"] != ftype:
                                entry["dynamic"] = True
                            else:
                                entry["ftype"] = ftype
                else:
                    entry["dynamic"] = True
            for kw in call.keywords:
                if kw.arg is None:
                    entry["dynamic"] = True
                    continue
                entry["all"].add(kw.arg)
                if not conditional:
                    entry["always"].add(kw.arg)
                if kw.arg == "t":
                    t_val = _const_str(kw.value)
                    if t_val is None:
                        entry["dynamic"] = True
                    elif entry["ftype"] is not None and entry["ftype"] != t_val:
                        entry["dynamic"] = True
                    else:
                        entry["ftype"] = t_val

        def _scan_stmts(body: list[ast.stmt], conditional: bool) -> None:
            for stmt in body:
                if isinstance(stmt, (ast.FunctionDef, ast.AsyncFunctionDef, ast.ClassDef)):
                    continue

                # Track local dict initialization / reassignment
                if isinstance(stmt, ast.AnnAssign) and isinstance(stmt.target, ast.Name):
                    var = stmt.target.id
                    if isinstance(stmt.value, ast.Dict):
                        ftype, init_keys, is_dyn = _inspect_static_dict(stmt.value)
                        local_dicts[var] = {
                            "ftype": ftype,
                            "always": set(init_keys),
                            "all": set(init_keys),
                            "dynamic": is_dyn,
                        }
                    elif (
                        isinstance(stmt.value, ast.Call)
                        and isinstance(stmt.value.func, ast.Name)
                        and stmt.value.func.id == "dict"
                        and not stmt.value.args
                    ):
                        local_dicts[var] = {
                            "ftype": None,
                            "always": set(),
                            "all": set(),
                            "dynamic": False,
                        }
                        if stmt.value.keywords:
                            _apply_dict_update(var, stmt.value, conditional)
                    elif stmt.value is not None:
                        local_dicts.pop(var, None)
                elif (
                    isinstance(stmt, ast.Assign)
                    and len(stmt.targets) == 1
                    and isinstance(stmt.targets[0], ast.Name)
                ):
                    var = stmt.targets[0].id
                    if isinstance(stmt.value, ast.Dict):
                        ftype, init_keys, is_dyn = _inspect_static_dict(stmt.value)
                        local_dicts[var] = {
                            "ftype": ftype,
                            "always": set(init_keys),
                            "all": set(init_keys),
                            "dynamic": is_dyn,
                        }
                    elif (
                        isinstance(stmt.value, ast.Call)
                        and isinstance(stmt.value.func, ast.Name)
                        and stmt.value.func.id == "dict"
                        and not stmt.value.args
                    ):
                        local_dicts[var] = {
                            "ftype": None,
                            "always": set(),
                            "all": set(),
                            "dynamic": False,
                        }
                        if stmt.value.keywords:
                            _apply_dict_update(var, stmt.value, conditional)
                    else:
                        local_dicts.pop(var, None)
                elif (
                    isinstance(stmt, ast.Assign)
                    and len(stmt.targets) == 1
                    and isinstance(stmt.targets[0], ast.Subscript)
                    and isinstance(stmt.targets[0].value, ast.Name)
                    and stmt.targets[0].value.id in local_dicts
                ):
                    entry = local_dicts[stmt.targets[0].value.id]
                    sub_key = _const_str(stmt.targets[0].slice)
                    if sub_key is None:
                        entry["dynamic"] = True
                    else:
                        entry["all"].add(sub_key)
                        if not conditional:
                            entry["always"].add(sub_key)
                        if sub_key == "t":
                            t_val = _const_str(stmt.value)
                            if t_val is None:
                                entry["dynamic"] = True
                            elif entry["ftype"] is not None and entry["ftype"] != t_val:
                                entry["dynamic"] = True
                            else:
                                entry["ftype"] = t_val
                elif (
                    isinstance(stmt, ast.Expr)
                    and isinstance(stmt.value, ast.Call)
                    and isinstance(stmt.value.func, ast.Attribute)
                    and isinstance(stmt.value.func.value, ast.Name)
                    and stmt.value.func.attr == "update"
                    and stmt.value.func.value.id in local_dicts
                ):
                    _apply_dict_update(stmt.value.func.value.id, stmt.value, conditional)

                # Classify send_frame / request calls in this statement's direct expressions
                for call in _iter_direct_expr_calls(stmt):
                    _classify_call(call)

                if isinstance(stmt, ast.If):
                    _scan_stmts(stmt.body, True)
                    _scan_stmts(stmt.orelse, True)
                elif isinstance(stmt, (ast.For, ast.AsyncFor, ast.While)):
                    _scan_stmts(stmt.body, True)
                    _scan_stmts(stmt.orelse, True)
                elif isinstance(stmt, ast.Try):
                    _scan_stmts(stmt.body, conditional)
                    for handler in stmt.handlers:
                        _scan_stmts(handler.body, True)
                    _scan_stmts(stmt.orelse, True)
                    _scan_stmts(stmt.finalbody, conditional)
                elif isinstance(stmt, (ast.With, ast.AsyncWith)):
                    _scan_stmts(stmt.body, conditional)

        _scan_stmts(stmts, False)

    _scan_scope(tree.body, None)
    for node in ast.walk(tree):
        if isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef)):
            _scan_scope(node.body, node.name)

    sent_frames: dict[str, dict[str, list[str]]] = {}
    for frame_type, sites in sorted(sent_sites.items()):
        always_union_init = set(sites[0][0])
        all_union: set[str] = set()
        for always_k, all_k in sites:
            always_union_init &= always_k
            all_union |= all_k
        sent_frames[frame_type] = {
            "always": sorted(always_union_init),
            "all": sorted(all_union),
        }

    received_reads: dict[str, set[str]] = {}

    def _record_recv(frame_type: str, keys: set[str] | None = None) -> None:
        if frame_type in _HANDSHAKE_FRAME_TYPES:
            return
        bucket = received_reads.setdefault(frame_type, {"t"})
        if keys:
            bucket.update(keys)

    def _matched_ftypes_from_test(test: ast.expr) -> list[str]:
        matched: list[str] = []
        for sub in ast.walk(test):
            if (
                isinstance(sub, ast.Compare)
                and isinstance(sub.left, ast.Name)
                and sub.left.id == "ftype"
                and len(sub.ops) == 1
                and len(sub.comparators) == 1
            ):
                op = sub.ops[0]
                comp = sub.comparators[0]
                if isinstance(op, ast.Eq):
                    lit = _const_str(comp)
                    if lit is not None:
                        matched.append(lit)
                elif isinstance(op, ast.In) and isinstance(comp, (ast.Tuple, ast.List, ast.Set)):
                    for elt in comp.elts:
                        lit = _const_str(elt)
                        if lit is not None:
                            matched.append(lit)
        return matched

    func_by_name: dict[str, ast.FunctionDef] = {}
    for node in ast.walk(tree):
        if isinstance(node, ast.FunctionDef):
            func_by_name[node.name] = node

    dispatch_fn = func_by_name.get("dispatch_loop")
    if dispatch_fn is not None:
        for inner in ast.walk(dispatch_fn):
            if isinstance(inner, ast.If):
                matched = _matched_ftypes_from_test(inner.test)
                if matched:
                    branch_keys: set[str] = set()
                    for stmt in inner.body:
                        branch_keys |= _collect_python_dict_reads(stmt, {"frame"})
                    for ftype in matched:
                        _record_recv(ftype, branch_keys)

    handler_frame_map = {
        "execute_run": "RUN",
        "_handle_callback_frame": "CB",
        "_handle_callback_release_frame": "CB_RELEASE",
        "_handle_future_done_frame": "FUT_DONE",
    }
    for fn_name, ftype in handler_frame_map.items():
        fn_node = func_by_name.get(fn_name)
        if fn_node is not None and ftype in received_reads:
            received_reads[ftype] |= _collect_python_dict_reads(fn_node, {"frame"})

    request_fn = func_by_name.get("request")
    if request_fn is not None and "RES" in received_reads:
        received_reads["RES"] |= _collect_python_dict_reads(request_fn, {"resp"})

    pl_fn = func_by_name.get("execute_plugin_lifecycle")
    if pl_fn is not None:
        # Collect top-level reads (before the try/if branches) and branch-specific reads.
        common_pl_keys: set[str] = set()
        for stmt in pl_fn.body:
            if isinstance(stmt, ast.Try):
                continue
            common_pl_keys |= _collect_python_dict_reads(stmt, {"frame"})
        for ftype in (
            "PL_LOAD",
            "PL_INIT",
            "PL_RUN_INIT",
            "PL_ENABLE",
            "PL_DISABLE",
            "PL_SHUTDOWN",
        ):
            if ftype in received_reads:
                received_reads[ftype] |= common_pl_keys
        for inner in ast.walk(pl_fn):
            if isinstance(inner, ast.If):
                matched = _matched_ftypes_from_test(inner.test)
                if matched:
                    branch_keys = set()
                    for stmt in inner.body:
                        branch_keys |= _collect_python_dict_reads(stmt, {"frame"})
                    for ftype in matched:
                        if ftype in received_reads:
                            received_reads[ftype] |= branch_keys

    return {
        "sent": sent_frames,
        "received": {k: sorted(v) for k, v in sorted(received_reads.items())},
        "unclassified_sends": unclassified_sends,
    }


def _extract_python_envelope_fields(tree: ast.Module) -> dict[str, Any]:
    """Extract cross-frame envelope keys written/read by ``_runtime.py``."""
    py_to_host: set[str] = set()
    host_to_py: set[str] = set()
    err_keys: set[str] = set()

    for node in ast.walk(tree):
        if isinstance(node, ast.FunctionDef) and node.name == "send_frame":
            py_to_host |= _collect_python_dict_writes(node, {"frame"})
        elif isinstance(node, ast.FunctionDef) and node.name == "request":
            py_to_host |= _collect_python_dict_writes(node, {"frame"}) - {"t", "id"}
            resp_reads = _collect_python_dict_reads(node, {"resp"})
            host_to_py |= resp_reads - {"ok", "v"}
            err_keys |= _collect_python_dict_reads(node, {"err"})

    return {
        "python_to_host": sorted(py_to_host),
        "host_to_python": sorted(host_to_py),
        "err_payload_fields": sorted(err_keys),
    }


PYTHON_RUNTIME_SUBMODULE_FILENAMES: tuple[str, ...] = (
    "_runtime_wire.py",
    "_runtime_sandbox.py",
    "_runtime_state.py",
    "_runtime_handles.py",
    "_runtime_streams_tx.py",
    "_runtime_events.py",
    "_runtime_transport.py",
    "_runtime_worker.py",
)


def resolve_python_runtime_files(
    runtime_path: Path, *, require_submodules: bool = True
) -> list[Path]:
    """Return ``_runtime.py`` and all expected ``_runtime_*.py`` submodules, failing closed if any are missing."""
    if not runtime_path.is_file():
        raise FileNotFoundError(f"Missing required Python runtime entry file: {runtime_path}")
    if not require_submodules:
        return [runtime_path]
    parent = runtime_path.parent
    expected = [parent / name for name in PYTHON_RUNTIME_SUBMODULE_FILENAMES]
    missing = [path.name for path in expected if not path.is_file()]
    if missing:
        raise FileNotFoundError(
            f"Missing required Python runtime submodule(s) in {parent}: {', '.join(missing)}"
        )
    expected_set = set(PYTHON_RUNTIME_SUBMODULE_FILENAMES)
    unexpected = sorted(
        path.name
        for path in parent.glob("_runtime_*.py")
        if path.is_file() and path.name not in expected_set
    )
    if unexpected:
        raise ValueError(
            f"Unexpected Python runtime submodule(s) not listed in "
            f"PYTHON_RUNTIME_SUBMODULE_FILENAMES in {parent}: {', '.join(unexpected)}"
        )
    return [runtime_path, *expected]


PYTHON_PLUGIN_CLI_SUBMODULE_FILENAMES: tuple[str, ...] = (
    "_plugin_cli_contracts.py",
    "_plugin_cli_manifest_fields.py",
    "_plugin_cli_manifest.py",
    "_plugin_cli_ast_scan.py",
    "_plugin_cli_ast_audit.py",
    "_plugin_cli_validate.py",
    "_plugin_cli_package.py",
    "_plugin_cli_scaffold.py",
    "_plugin_cli_commands.py",
)

_GENERATED_PLUGIN_CLI_DATA_FILENAME = "_plugin_cli_data.py"


def resolve_python_plugin_cli_files(
    cli_path: Path, *, require_submodules: bool = True
) -> list[Path]:
    """Return ``plugin_cli.py`` and all expected ``_plugin_cli_*.py`` submodules, failing closed if any are missing."""
    if not cli_path.is_file():
        raise FileNotFoundError(f"Missing required Python plugin CLI entry file: {cli_path}")
    if not require_submodules:
        return [cli_path]
    parent = cli_path.parent
    expected = [parent / name for name in PYTHON_PLUGIN_CLI_SUBMODULE_FILENAMES]
    missing = [path.name for path in expected if not path.is_file()]
    if missing:
        raise FileNotFoundError(
            f"Missing required Python plugin CLI submodule(s) in {parent}: {', '.join(missing)}"
        )
    expected_set = set(PYTHON_PLUGIN_CLI_SUBMODULE_FILENAMES) | {
        _GENERATED_PLUGIN_CLI_DATA_FILENAME
    }
    unexpected = sorted(
        path.name
        for path in parent.glob("_plugin_cli_*.py")
        if path.is_file() and path.name not in expected_set
    )
    if unexpected:
        raise ValueError(
            f"Unexpected Python plugin CLI submodule(s) not listed in "
            f"PYTHON_PLUGIN_CLI_SUBMODULE_FILENAMES in {parent}: {', '.join(unexpected)}"
        )
    return [cli_path, *expected]


def load_python_runtime_sources(runtime_path: Path) -> list[str]:
    """Read ``_runtime.py`` and all expected sibling ``_runtime_*.py`` submodules in deterministic order."""
    return [
        path.read_text(encoding="utf-8")
        for path in resolve_python_runtime_files(runtime_path, require_submodules=True)
    ]


def load_java_package_sources(primary_path: Path) -> str:
    """Read a Java bridge source file together with all sibling ``*.java`` collaborators in its package."""
    parts = [primary_path.read_text(encoding="utf-8")]
    for sibling in sorted(primary_path.parent.glob("*.java")):
        if sibling.is_file() and sibling != primary_path:
            parts.append(sibling.read_text(encoding="utf-8"))
    return "\n".join(parts)


def extract_python_bridge_facts(runtime_source: str | Sequence[str]) -> dict[str, Any]:
    """Extract wire-protocol facts from ``scripts/python_sdk_template/_runtime*.py`` via AST."""
    sources = [runtime_source] if isinstance(runtime_source, str) else list(runtime_source)
    trees = [ast.parse(src) for src in sources]
    tree = (
        trees[0]
        if len(trees) == 1
        else ast.Module(
            body=[stmt for sub_tree in trees for stmt in sub_tree.body],
            type_ignores=[],
        )
    )
    int_constants: dict[str, int] = {}
    str_constants: dict[str, str] = {}
    reserved_wire_tags: list[str] = []

    for stmt in tree.body:
        target_name: str | None = None
        value_node: ast.expr | None = None
        if (
            isinstance(stmt, ast.Assign)
            and len(stmt.targets) == 1
            and isinstance(stmt.targets[0], ast.Name)
        ):
            target_name = stmt.targets[0].id
            value_node = stmt.value
        elif isinstance(stmt, ast.AnnAssign) and isinstance(stmt.target, ast.Name):
            target_name = stmt.target.id
            value_node = stmt.value
        if target_name is None or value_node is None:
            continue

        int_val = _const_int(value_node)
        if int_val is not None:
            int_constants[target_name] = int_val
        str_val = _const_str(value_node)
        if str_val is not None:
            str_constants[target_name] = str_val

        if target_name == "_RESERVED_WIRE_TAGS":
            if (
                isinstance(value_node, ast.Call)
                and isinstance(value_node.func, ast.Name)
                and value_node.func.id in {"frozenset", "set"}
                and len(value_node.args) == 1
                and isinstance(value_node.args[0], (ast.Set, ast.List, ast.Tuple))
            ):
                tags = [_const_str(elt) for elt in value_node.args[0].elts]
                reserved_wire_tags = sorted(t for t in tags if t is not None)
            elif isinstance(value_node, (ast.Set, ast.List, ast.Tuple)):
                tags = [_const_str(elt) for elt in value_node.elts]
                reserved_wire_tags = sorted(t for t in tags if t is not None)

    hello_fields: list[str] = []
    sync_table_fields: list[str] = []
    hello_ack_accessed_keys: set[str] = set()
    queried_capabilities: set[str] = set()
    subscribe_descriptor_required: set[str] = set()
    subscribe_descriptor_optional: set[str] = set()
    subscribe_descriptor_invoked = False
    subscribe_descriptor_capability_checked: set[str] = set()

    for node in ast.walk(tree):
        # Look for send_frame({"t": "HELLO", ...}) and send_frame({"t": "SYNC_TABLE", ...})
        if (
            isinstance(node, ast.Call)
            and isinstance(node.func, ast.Attribute)
            and node.func.attr == "send_frame"
            and len(node.args) >= 1
            and isinstance(node.args[0], ast.Dict)
        ):
            frame_dict = node.args[0]
            frame_type: str | None = None
            for k, v in zip(frame_dict.keys, frame_dict.values, strict=False):
                if _const_str(k) == "t":
                    frame_type = _const_str(v)
                    break
            if frame_type == "HELLO":
                hello_fields = _extract_dict_string_keys(frame_dict)
            elif frame_type == "SYNC_TABLE":
                sync_table_fields = _extract_dict_string_keys(frame_dict)

        # Look for has_capability(...) calls
        if (
            isinstance(node, ast.Call)
            and isinstance(node.func, ast.Attribute)
            and node.func.attr == "has_capability"
            and len(node.args) == 1
        ):
            cap = _resolve_string_expr(node.args[0], str_constants)
            if cap is not None:
                queried_capabilities.add(cap)

        # Look for handle_hello_ack(ack_frame)
        if isinstance(node, ast.FunctionDef) and node.name == "handle_hello_ack":
            for inner in ast.walk(node):
                if (
                    isinstance(inner, ast.Call)
                    and isinstance(inner.func, ast.Attribute)
                    and inner.func.attr == "get"
                    and len(inner.args) >= 1
                ):
                    key = _const_str(inner.args[0])
                    if key is not None:
                        hello_ack_accessed_keys.add(key)

        # Look for register_event_subscribers(...)
        if isinstance(node, ast.FunctionDef) and node.name == "register_event_subscribers":
            for inner in ast.walk(node):
                if (
                    isinstance(inner, ast.Call)
                    and isinstance(inner.func, ast.Attribute)
                    and inner.func.attr == "has_capability"
                    and len(inner.args) == 1
                ):
                    cap = _resolve_string_expr(inner.args[0], str_constants)
                    if cap is not None:
                        subscribe_descriptor_capability_checked.add(cap)

                if (
                    isinstance(inner, ast.Call)
                    and isinstance(inner.func, ast.Name)
                    and inner.func.id == "_invoke_overload"
                    and len(inner.args) >= 2
                    and _const_str(inner.args[0]) == "dev.turboism.sdk.event.EventBus"
                    and _const_str(inner.args[1]) == "subscribeDescriptor"
                ):
                    subscribe_descriptor_invoked = True

                # Initial dict literal assignment: descriptor_payload = {...}
                if (
                    isinstance(inner, ast.AnnAssign)
                    and isinstance(inner.target, ast.Name)
                    and inner.target.id == "descriptor_payload"
                    and isinstance(inner.value, ast.Dict)
                ):
                    subscribe_descriptor_required.update(_extract_dict_string_keys(inner.value))
                elif (
                    isinstance(inner, ast.Assign)
                    and len(inner.targets) == 1
                    and isinstance(inner.targets[0], ast.Name)
                    and inner.targets[0].id == "descriptor_payload"
                    and isinstance(inner.value, ast.Dict)
                ):
                    subscribe_descriptor_required.update(_extract_dict_string_keys(inner.value))

                # Conditional subscript assignments: descriptor_payload["..."] = ...
                if (
                    isinstance(inner, ast.Assign)
                    and len(inner.targets) == 1
                    and isinstance(inner.targets[0], ast.Subscript)
                    and isinstance(inner.targets[0].value, ast.Name)
                    and inner.targets[0].value.id == "descriptor_payload"
                ):
                    sub_key = _const_str(inner.targets[0].slice)
                    if sub_key is not None and sub_key not in subscribe_descriptor_required:
                        subscribe_descriptor_optional.add(sub_key)

    runtime_frames = _extract_python_runtime_frames(tree)
    envelope_fields = _extract_python_envelope_fields(tree)

    return {
        "protocol": {
            "legacy_version": int_constants.get("PROTOCOL_VERSION"),
            "min_version": int_constants.get("MIN_PROTOCOL_VERSION"),
            "max_version": int_constants.get("MAX_PROTOCOL_VERSION"),
        },
        "reserved_wire_tags": reserved_wire_tags,
        "hello_fields": hello_fields,
        "sync_table_fields": sync_table_fields,
        "hello_ack_accessed_keys": sorted(hello_ack_accessed_keys),
        "queried_capabilities": sorted(queried_capabilities),
        "subscribe_descriptor": {
            "invoked": subscribe_descriptor_invoked,
            "checked_capabilities": sorted(subscribe_descriptor_capability_checked),
            "required_fields": sorted(subscribe_descriptor_required),
            "optional_fields": sorted(subscribe_descriptor_optional),
        },
        "runtime_frames": runtime_frames,
        "envelope_fields": envelope_fields,
    }
