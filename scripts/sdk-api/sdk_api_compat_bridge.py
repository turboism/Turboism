"""Static extractor and backward-compatibility checker for the Python-Java bridge wire contract.

Validates that ``sdk/api-contracts/python-bridge-wire-contract.json`` matches the live
Python runtime (``scripts/python_sdk_template/_runtime.py``) and Java host/gateway sources
(``PythonHostManager.java`` and ``PythonSdkGatewaySession.java``), and blocks breaking
wire-protocol changes against git release/base baselines.
"""

from __future__ import annotations

import ast
import json
import re
from pathlib import Path
from typing import Any

from sdk_api_compat_java import CompatibilityViolation

BRIDGE_CONTRACT_FORMAT = "turboism.python-bridge-wire-contract"
BRIDGE_CONTRACT_SCHEMA_VERSION = 2
SUPPORTED_BRIDGE_CONTRACT_SCHEMA_VERSIONS = frozenset({1, 2})

_HANDSHAKE_FRAME_TYPES = frozenset({"HELLO", "HELLO_ACK", "SYNC_TABLE"})
_VALID_DIRECTIONS = frozenset({"python_to_host", "host_to_python"})
_VALID_SIDES = frozenset({"host", "python"})
_SNAKE_CASE_RE = re.compile(r"^[a-z][a-z0-9_]*$")

PYTHON_BRIDGE_CONTRACT_REL = "sdk/api-contracts/python-bridge-wire-contract.json"
PYTHON_RUNTIME_REL = "scripts/python_sdk_template/_runtime.py"
PYTHON_HOST_MANAGER_REL = "runtime/src/main/java/dev/turboism/script/host/PythonHostManager.java"
PYTHON_GATEWAY_SESSION_REL = (
    "runtime/src/main/java/dev/turboism/script/gateway/PythonSdkGatewaySession.java"
)

_JAVA_INT_CONST_RE = re.compile(
    r"\bstatic\s+final\s+int\s+(PROTOCOL_VERSION|MIN_PROTOCOL_VERSION|MAX_PROTOCOL_VERSION|PROTOCOL_VERSION_HELLO_ACK)\s*=\s*(\d+)\s*;"
)
_JAVA_STRING_CONST_RE = re.compile(
    r'\bstatic\s+final\s+String\s+(CAPABILITY_[A-Z0-9_]+)\s*=\s*"([^"]+)"\s*;'
)
_JAVA_HOST_CAPABILITIES_RE = re.compile(
    r"\bstatic\s+final\s+List<String>\s+HOST_CAPABILITIES\s*=\s*List\.of\(([^)]*)\)\s*;",
    re.DOTALL,
)
_JAVA_RESERVED_TAGS_RE = re.compile(
    r"\bstatic\s+final\s+Set<String>\s+RESERVED_WIRE_TAGS\s*=\s*Set\.of\(([^)]*)\)\s*;",
    re.DOTALL,
)
_JAVA_STRING_LITERAL_RE = re.compile(r'"([^"\\]*(?:\\.[^"\\]*)*)"')
_JAVA_PUT_KEY_RE = re.compile(r'\bhelloAck\.put\(\s*"([^"]+)"')
_JAVA_DESCMAP_GET_RE = re.compile(r'\bdescMap\.get\(\s*"([^"]+)"\s*\)')
_JAVA_EVENT_BUS_BRANCH_RE = re.compile(
    r'if\s*\(\s*receiver\s+instanceof\s+EventBus\s+\w+\s*&&\s*"([^"]+)"\.equals\(memberName\)\s*&&\s*([^{]+)\)\s*\{',
    re.DOTALL,
)
_JAVA_ARGS_LEN_RE = re.compile(r"\bargs\.length\s*==\s*(\d+)\b")
_JAVA_HANDLE_OVERLOAD_INTERNAL_RE = re.compile(
    r"\bprivate\s+[A-Za-z_][\w$.<>]*\s+handleOverloadInternal\s*\("
)
_JAVA_ENCODE_EXCEPTION_FIELDS_RE = re.compile(
    r"\bpublic\s+Map<String,\s*Object>\s+encodeExceptionFields\s*\("
)
_JAVA_PUT_TYPE_RE = re.compile(r'\b([A-Za-z_]\w*)\.put\(\s*"t"\s*,\s*"([A-Z0-9_]+)"\s*\)')
_JAVA_MAP_OF_TYPE_RE = re.compile(r'\bMap\.of\(\s*"t"\s*,\s*"([A-Z0-9_]+)"([^)]*)\)', re.DOTALL)
_JAVA_TYPE_EQUALS_RE = re.compile(r'"([A-Z0-9_]+)"\.equals\(\s*type\s*\)')
_JAVA_FRAME_GET_RE = re.compile(r'\bframe\.get\(\s*"([^"]+)"\s*\)')
_JAVA_RESPONSE_GET_RE = re.compile(r'\bresponse\.get\(\s*"([^"]+)"\s*\)')
_JAVA_ERR_PUT_RE = re.compile(r'\berr\.put\(\s*"([^"]+)"')
_JAVA_FIELDS_PUT_RE = re.compile(r'\bfields\.put\(\s*"([^"]+)"')
_JAVA_INSTANCEOF_IF_RE = re.compile(
    r"\bif\s*\(\s*failure\s+instanceof\s+([A-Za-z_]\w*)\s+[A-Za-z_]\w*\s*\)\s*\{"
)


class BridgeContractError(ValueError):
    """Raised when ``python-bridge-wire-contract.json`` is malformed."""


def _require_str_list(obj: Any, field_name: str) -> list[str]:
    if not isinstance(obj, list) or not all(isinstance(x, str) and x.strip() for x in obj):
        raise BridgeContractError(f"Expected non-empty string list for '{field_name}'.")
    if len(set(obj)) != len(obj):
        raise BridgeContractError(f"Duplicate entries found in '{field_name}'.")
    return sorted(obj)


def _require_int_list(obj: Any, field_name: str) -> list[int]:
    if not isinstance(obj, list) or not all(
        isinstance(x, int) and not isinstance(x, bool) and x >= 0 for x in obj
    ):
        raise BridgeContractError(f"Expected non-negative int list for '{field_name}'.")
    if len(set(obj)) != len(obj):
        raise BridgeContractError(f"Duplicate entries found in '{field_name}'.")
    return sorted(obj)


def parse_bridge_contract(raw: str | dict[str, Any]) -> dict[str, Any]:
    """Parse and validate a bridge wire contract JSON document."""
    try:
        data = json.loads(raw) if isinstance(raw, str) else raw
    except json.JSONDecodeError as exc:
        raise BridgeContractError(f"Invalid JSON in bridge wire contract: {exc}") from exc

    if not isinstance(data, dict):
        raise BridgeContractError("Bridge wire contract root must be a JSON object.")
    if data.get("format") != BRIDGE_CONTRACT_FORMAT:
        raise BridgeContractError(
            f"Unsupported bridge wire contract format: {data.get('format')!r} "
            f"(expected {BRIDGE_CONTRACT_FORMAT!r})."
        )
    raw_schema_version = data.get("schema_version")
    if (
        not isinstance(raw_schema_version, int)
        or isinstance(raw_schema_version, bool)
        or raw_schema_version not in SUPPORTED_BRIDGE_CONTRACT_SCHEMA_VERSIONS
    ):
        raise BridgeContractError(
            f"Unsupported bridge wire contract schema_version: {raw_schema_version!r} "
            f"(expected one of {sorted(SUPPORTED_BRIDGE_CONTRACT_SCHEMA_VERSIONS)})."
        )
    schema_version = raw_schema_version

    protocol = data.get("protocol")
    if not isinstance(protocol, dict):
        raise BridgeContractError("Missing 'protocol' object in bridge wire contract.")
    for key in ("legacy_version", "min_version", "max_version", "hello_ack_min_version"):
        val = protocol.get(key)
        if not isinstance(val, int) or isinstance(val, bool) or val < 1:
            raise BridgeContractError(f"protocol.{key} must be a positive integer.")
    if protocol["min_version"] > protocol["max_version"]:
        raise BridgeContractError("protocol.min_version must be <= protocol.max_version.")

    handshake = data.get("handshake")
    if not isinstance(handshake, dict):
        raise BridgeContractError("Missing 'handshake' object in bridge wire contract.")
    hello_fields = _require_str_list(handshake.get("hello_fields"), "handshake.hello_fields")
    sync_table_fields = _require_str_list(
        handshake.get("sync_table_fields"), "handshake.sync_table_fields"
    )
    hello_ack_fields = handshake.get("hello_ack_fields")
    if not isinstance(hello_ack_fields, dict):
        raise BridgeContractError("Missing 'handshake.hello_ack_fields' object.")
    hello_ack_required = _require_str_list(
        hello_ack_fields.get("required"), "handshake.hello_ack_fields.required"
    )
    hello_ack_optional = _require_str_list(
        hello_ack_fields.get("optional"), "handshake.hello_ack_fields.optional"
    )
    if set(hello_ack_required) & set(hello_ack_optional):
        raise BridgeContractError(
            "handshake.hello_ack_fields.required and optional must be disjoint."
        )

    capabilities = _require_str_list(data.get("capabilities"), "capabilities")
    reserved_wire_tags = _require_str_list(data.get("reserved_wire_tags"), "reserved_wire_tags")

    raw_overloads = data.get("synthetic_overloads")
    if not isinstance(raw_overloads, dict) or not raw_overloads:
        raise BridgeContractError("Missing or empty 'synthetic_overloads' object.")
    synthetic_overloads: dict[str, dict[str, dict[str, Any]]] = {}
    for owner, members in sorted(raw_overloads.items()):
        if not isinstance(owner, str) or not owner.strip() or not isinstance(members, dict):
            raise BridgeContractError(f"Invalid synthetic_overloads owner entry: {owner!r}.")
        parsed_members: dict[str, dict[str, Any]] = {}
        for member, spec in sorted(members.items()):
            if not isinstance(member, str) or not member.strip() or not isinstance(spec, dict):
                raise BridgeContractError(f"Invalid synthetic overload spec for {owner}#{member}.")
            arities = _require_int_list(
                spec.get("arities"), f"synthetic_overloads.{owner}.{member}.arities"
            )
            payload_fields = spec.get("payload_fields")
            if not isinstance(payload_fields, dict):
                raise BridgeContractError(
                    f"Missing payload_fields for synthetic overload {owner}#{member}."
                )
            req_fields = _require_str_list(
                payload_fields.get("required"),
                f"synthetic_overloads.{owner}.{member}.payload_fields.required",
            )
            opt_fields = _require_str_list(
                payload_fields.get("optional"),
                f"synthetic_overloads.{owner}.{member}.payload_fields.optional",
            )
            if set(req_fields) & set(opt_fields):
                raise BridgeContractError(
                    f"Overlapping required/optional payload_fields for {owner}#{member}."
                )
            capability = spec.get("capability")
            if capability is not None and (
                not isinstance(capability, str) or not capability.strip()
            ):
                raise BridgeContractError(
                    f"Invalid capability for synthetic overload {owner}#{member}: {capability!r}."
                )
            entry: dict[str, Any] = {
                "arities": arities,
                "payload_fields": {"required": req_fields, "optional": opt_fields},
            }
            if capability is not None:
                entry["capability"] = capability
            parsed_members[member] = entry
        synthetic_overloads[owner] = parsed_members

    result: dict[str, Any] = {
        "format": BRIDGE_CONTRACT_FORMAT,
        "schema_version": schema_version,
        "protocol": {
            "legacy_version": protocol["legacy_version"],
            "min_version": protocol["min_version"],
            "max_version": protocol["max_version"],
            "hello_ack_min_version": protocol["hello_ack_min_version"],
        },
        "handshake": {
            "hello_fields": hello_fields,
            "hello_ack_fields": {
                "required": hello_ack_required,
                "optional": hello_ack_optional,
            },
            "sync_table_fields": sync_table_fields,
        },
        "capabilities": capabilities,
        "reserved_wire_tags": reserved_wire_tags,
        "synthetic_overloads": synthetic_overloads,
    }

    # Optional in schema_version 1 (historical baselines), required in schema_version >= 2.
    raw_runtime_frames = data.get("runtime_frames")
    if raw_runtime_frames is None:
        if schema_version >= 2:
            raise BridgeContractError("Missing 'runtime_frames' object in bridge wire contract.")
    else:
        if not isinstance(raw_runtime_frames, dict) or not raw_runtime_frames:
            raise BridgeContractError(
                "Expected non-empty 'runtime_frames' object in bridge wire contract."
            )
        parsed_frames: dict[str, dict[str, Any]] = {}
        for frame_name, spec in sorted(raw_runtime_frames.items()):
            if (
                not isinstance(frame_name, str)
                or not frame_name.strip()
                or not isinstance(spec, dict)
            ):
                raise BridgeContractError(f"Invalid runtime_frames entry: {frame_name!r}.")
            if frame_name in _HANDSHAKE_FRAME_TYPES:
                raise BridgeContractError(
                    f"Handshake frame {frame_name!r} must not be declared under 'runtime_frames'."
                )
            direction = spec.get("direction")
            if direction not in _VALID_DIRECTIONS:
                raise BridgeContractError(
                    f"Invalid direction for runtime_frames.{frame_name}: {direction!r} "
                    f"(expected one of {sorted(_VALID_DIRECTIONS)})."
                )
            sides = _require_str_list(spec.get("sides"), f"runtime_frames.{frame_name}.sides")
            if not sides or not set(sides).issubset(_VALID_SIDES):
                raise BridgeContractError(
                    f"Invalid sides for runtime_frames.{frame_name}: {sides!r} "
                    f"(expected non-empty subset of {sorted(_VALID_SIDES)})."
                )
            fields_obj = spec.get("fields")
            if not isinstance(fields_obj, dict):
                raise BridgeContractError(
                    f"Missing 'fields' object for runtime_frames.{frame_name}."
                )
            req_fields = _require_str_list(
                fields_obj.get("required"), f"runtime_frames.{frame_name}.fields.required"
            )
            opt_fields = _require_str_list(
                fields_obj.get("optional"), f"runtime_frames.{frame_name}.fields.optional"
            )
            if "t" not in req_fields:
                raise BridgeContractError(
                    f"runtime_frames.{frame_name}.fields.required must include frame discriminator 't'."
                )
            if set(req_fields) & set(opt_fields):
                raise BridgeContractError(
                    f"Overlapping required/optional fields for runtime_frames.{frame_name}."
                )
            parsed_frames[frame_name] = {
                "direction": direction,
                "sides": sides,
                "fields": {"required": req_fields, "optional": opt_fields},
            }
        result["runtime_frames"] = parsed_frames

    raw_envelope_fields = data.get("envelope_fields")
    if raw_envelope_fields is None:
        if schema_version >= 2:
            raise BridgeContractError("Missing 'envelope_fields' object in bridge wire contract.")
    else:
        if not isinstance(raw_envelope_fields, dict):
            raise BridgeContractError("Expected 'envelope_fields' object in bridge wire contract.")
        py_to_host_env = _require_str_list(
            raw_envelope_fields.get("python_to_host"), "envelope_fields.python_to_host"
        )
        host_to_py_env = _require_str_list(
            raw_envelope_fields.get("host_to_python"), "envelope_fields.host_to_python"
        )
        if not py_to_host_env or not host_to_py_env:
            raise BridgeContractError(
                "envelope_fields.python_to_host and host_to_python must be non-empty."
            )
        err_payload = raw_envelope_fields.get("err_payload_fields")
        if not isinstance(err_payload, dict):
            raise BridgeContractError("Missing 'envelope_fields.err_payload_fields' object.")
        err_req = _require_str_list(
            err_payload.get("required"), "envelope_fields.err_payload_fields.required"
        )
        err_opt = _require_str_list(
            err_payload.get("optional"), "envelope_fields.err_payload_fields.optional"
        )
        if not err_req:
            raise BridgeContractError(
                "envelope_fields.err_payload_fields.required must be non-empty."
            )
        if set(err_req) & set(err_opt):
            raise BridgeContractError(
                "Overlapping required/optional keys in envelope_fields.err_payload_fields."
            )
        result["envelope_fields"] = {
            "python_to_host": py_to_host_env,
            "host_to_python": host_to_py_env,
            "err_payload_fields": {"required": err_req, "optional": err_opt},
        }

    raw_exception_fields = data.get("exception_fields")
    if raw_exception_fields is None:
        if schema_version >= 2:
            raise BridgeContractError("Missing 'exception_fields' object in bridge wire contract.")
    else:
        if not isinstance(raw_exception_fields, dict) or not raw_exception_fields:
            raise BridgeContractError(
                "Expected non-empty 'exception_fields' object in bridge wire contract."
            )
        parsed_exceptions: dict[str, list[str]] = {}
        for exc_name, raw_keys in sorted(raw_exception_fields.items()):
            if not isinstance(exc_name, str) or not exc_name.strip():
                raise BridgeContractError(f"Invalid exception_fields class name: {exc_name!r}.")
            keys = _require_str_list(raw_keys, f"exception_fields.{exc_name}")
            if not keys:
                raise BridgeContractError(f"exception_fields.{exc_name} must be non-empty.")
            for key in keys:
                if not _SNAKE_CASE_RE.match(key):
                    raise BridgeContractError(
                        f"exception_fields.{exc_name} contains non-snake_case key: {key!r}."
                    )
            parsed_exceptions[exc_name] = keys
        result["exception_fields"] = parsed_exceptions

    return result


def load_bridge_contract(path: Path) -> dict[str, Any]:
    """Load and validate a bridge wire contract JSON file from disk."""
    if not path.is_file():
        raise BridgeContractError(f"Bridge wire contract file not found: {path}")
    return parse_bridge_contract(path.read_text(encoding="utf-8"))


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


def _frame_type_from_dict(node: ast.Dict) -> str | None:
    for k, v in zip(node.keys, node.values):
        if _const_str(k) == "t":
            return _const_str(v)
    return None


def _extract_python_runtime_frames(tree: ast.Module) -> dict[str, Any]:
    """Extract sent and received runtime frames and their field sets from ``_runtime.py``."""
    sent_sites: dict[str, list[tuple[set[str], set[str]]]] = {}

    def _record_sent(frame_type: str, always_keys: set[str], all_keys: set[str]) -> None:
        if frame_type in _HANDSHAKE_FRAME_TYPES:
            return
        sent_sites.setdefault(frame_type, []).append((set(always_keys), set(all_keys)))

    for node in ast.walk(tree):
        # 1. self.request("OP", { ... })
        if (
            isinstance(node, ast.Call)
            and isinstance(node.func, ast.Attribute)
            and node.func.attr == "request"
            and len(node.args) >= 2
            and isinstance(node.args[1], ast.Dict)
        ):
            op = _const_str(node.args[0])
            if op is not None:
                keys = {"t", "id"} | set(_extract_dict_string_keys(node.args[1]))
                _record_sent(op, keys, keys)

        # 2. <obj>.send_frame({"t": "...", ...})
        if (
            isinstance(node, ast.Call)
            and isinstance(node.func, ast.Attribute)
            and node.func.attr == "send_frame"
            and len(node.args) >= 1
            and isinstance(node.args[0], ast.Dict)
        ):
            ftype = _frame_type_from_dict(node.args[0])
            if ftype is not None:
                keys = set(_extract_dict_string_keys(node.args[0]))
                _record_sent(ftype, keys, keys)

        # 3. Local dict variable built with conditional subscript assignments and passed to send_frame(var)
        if isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef)):
            local_dicts: dict[str, tuple[str, set[str], set[str]]] = {}

            def _scan_stmts(stmts: list[ast.stmt], conditional: bool) -> None:
                for stmt in stmts:
                    if (
                        isinstance(stmt, ast.AnnAssign)
                        and isinstance(stmt.target, ast.Name)
                        and isinstance(stmt.value, ast.Dict)
                    ):
                        ftype = _frame_type_from_dict(stmt.value)
                        if ftype is not None:
                            init_keys = set(_extract_dict_string_keys(stmt.value))
                            local_dicts[stmt.target.id] = (ftype, set(init_keys), set(init_keys))
                    elif (
                        isinstance(stmt, ast.Assign)
                        and len(stmt.targets) == 1
                        and isinstance(stmt.targets[0], ast.Name)
                        and isinstance(stmt.value, ast.Dict)
                    ):
                        ftype = _frame_type_from_dict(stmt.value)
                        if ftype is not None:
                            init_keys = set(_extract_dict_string_keys(stmt.value))
                            local_dicts[stmt.targets[0].id] = (
                                ftype,
                                set(init_keys),
                                set(init_keys),
                            )
                    elif (
                        isinstance(stmt, ast.Assign)
                        and len(stmt.targets) == 1
                        and isinstance(stmt.targets[0], ast.Subscript)
                        and isinstance(stmt.targets[0].value, ast.Name)
                        and stmt.targets[0].value.id in local_dicts
                    ):
                        sub_key = _const_str(stmt.targets[0].slice)
                        if sub_key is not None:
                            _ftype, always_k, all_k = local_dicts[stmt.targets[0].value.id]
                            all_k.add(sub_key)
                            if not conditional:
                                always_k.add(sub_key)

                    for child in ast.walk(stmt):
                        if (
                            isinstance(child, ast.Call)
                            and isinstance(child.func, ast.Attribute)
                            and child.func.attr == "send_frame"
                            and len(child.args) >= 1
                            and isinstance(child.args[0], ast.Name)
                            and child.args[0].id in local_dicts
                        ):
                            ftype, always_k, all_k = local_dicts[child.args[0].id]
                            _record_sent(ftype, always_k, all_k)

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

            _scan_stmts(node.body, False)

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
            py_to_host |= _collect_python_dict_writes(node, {"frame"})
            resp_reads = _collect_python_dict_reads(node, {"resp"})
            host_to_py |= resp_reads - {"ok", "v"}
            err_keys |= _collect_python_dict_reads(node, {"err"})

    return {
        "python_to_host": sorted(py_to_host),
        "host_to_python": sorted(host_to_py),
        "err_payload_fields": sorted(err_keys),
    }


def extract_python_bridge_facts(runtime_source: str) -> dict[str, Any]:
    """Extract wire-protocol facts from ``scripts/python_sdk_template/_runtime.py`` via AST."""
    tree = ast.parse(runtime_source)
    int_constants: dict[str, int] = {}
    str_constants: dict[str, str] = {}
    reserved_wire_tags: list[str] = []

    for node in tree.body:
        target_name: str | None = None
        value_node: ast.expr | None = None
        if (
            isinstance(node, ast.Assign)
            and len(node.targets) == 1
            and isinstance(node.targets[0], ast.Name)
        ):
            target_name = node.targets[0].id
            value_node = node.value
        elif isinstance(node, ast.AnnAssign) and isinstance(node.target, ast.Name):
            target_name = node.target.id
            value_node = node.value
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
            for k, v in zip(frame_dict.keys, frame_dict.values):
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


def _slice_java_brace_block(source: str, brace_start: int) -> tuple[str, int]:
    """Slice a balanced ``{ ... }`` block starting at ``brace_start``, ignoring strings/comments."""
    if brace_start < 0 or brace_start >= len(source) or source[brace_start] != "{":
        return "", brace_start
    depth = 0
    in_string = False
    in_char = False
    in_line_comment = False
    in_block_comment = False
    escape = False
    pos = brace_start
    n = len(source)
    while pos < n:
        ch = source[pos]
        nxt = source[pos + 1] if pos + 1 < n else ""
        if in_line_comment:
            if ch == "\n":
                in_line_comment = False
            pos += 1
            continue
        if in_block_comment:
            if ch == "*" and nxt == "/":
                in_block_comment = False
                pos += 2
                continue
            pos += 1
            continue
        if in_string:
            if escape:
                escape = False
            elif ch == "\\":
                escape = True
            elif ch == '"':
                in_string = False
            pos += 1
            continue
        if in_char:
            if escape:
                escape = False
            elif ch == "\\":
                escape = True
            elif ch == "'":
                in_char = False
            pos += 1
            continue
        if ch == "/" and nxt == "/":
            in_line_comment = True
            pos += 2
            continue
        if ch == "/" and nxt == "*":
            in_block_comment = True
            pos += 2
            continue
        if ch == '"':
            in_string = True
        elif ch == "'":
            in_char = True
        elif ch == "{":
            depth += 1
        elif ch == "}":
            depth -= 1
            if depth == 0:
                return source[brace_start : pos + 1], pos + 1
        pos += 1
    return source[brace_start:], n


def _find_enclosing_brace_start(source: str, pos: int) -> int:
    """Walk backward from ``pos`` to find the opening ``{`` of the enclosing block."""
    depth = 0
    in_string = False
    i = pos
    while i >= 0:
        ch = source[i]
        if ch == '"' and (i == 0 or source[i - 1] != "\\"):
            in_string = not in_string
        elif not in_string:
            if ch == "}":
                depth += 1
            elif ch == "{":
                if depth == 0:
                    return i
                depth -= 1
        i -= 1
    return -1


def _extract_java_puts_with_depth(block: str, var_name: str) -> tuple[set[str], set[str]]:
    """Return ``(unconditional_keys, all_keys)`` for ``<var_name>.put("key", ...)`` inside ``block``."""
    pattern = re.compile(rf'\b{re.escape(var_name)}\.put\(\s*"([^"]+)"')
    always_keys: set[str] = set()
    all_keys: set[str] = set()
    # Build depth map at each character position inside the block.
    depth = 0
    in_string = False
    in_char = False
    in_line_comment = False
    in_block_comment = False
    escape = False
    depths = [0] * len(block)
    i = 0
    n = len(block)
    while i < n:
        ch = block[i]
        nxt = block[i + 1] if i + 1 < n else ""
        depths[i] = depth
        if in_line_comment:
            if ch == "\n":
                in_line_comment = False
            i += 1
            continue
        if in_block_comment:
            if ch == "*" and nxt == "/":
                in_block_comment = False
                i += 2
                continue
            i += 1
            continue
        if in_string:
            if escape:
                escape = False
            elif ch == "\\":
                escape = True
            elif ch == '"':
                in_string = False
            i += 1
            continue
        if in_char:
            if escape:
                escape = False
            elif ch == "\\":
                escape = True
            elif ch == "'":
                in_char = False
            i += 1
            continue
        if ch == "/" and nxt == "/":
            in_line_comment = True
            i += 2
            continue
        if ch == "/" and nxt == "*":
            in_block_comment = True
            i += 2
            continue
        if ch == '"':
            in_string = True
        elif ch == "'":
            in_char = True
        elif ch == "{":
            depth += 1
        elif ch == "}":
            depth = max(0, depth - 1)
        i += 1

    for match in pattern.finditer(block):
        key = match.group(1)
        all_keys.add(key)
        if depths[match.start()] == 1:
            always_keys.add(key)
    return always_keys, all_keys


def _extract_java_sent_frames(host_manager_source: str) -> dict[str, dict[str, list[str]]]:
    """Extract Java-sent runtime frames and their keys from ``PythonHostManager.java``."""
    sent_sites: dict[str, list[tuple[set[str], set[str]]]] = {}

    def _record(frame_type: str, always_keys: set[str], all_keys: set[str]) -> None:
        if frame_type in _HANDSHAKE_FRAME_TYPES:
            return
        sent_sites.setdefault(frame_type, []).append((set(always_keys), set(all_keys)))

    for match in _JAVA_PUT_TYPE_RE.finditer(host_manager_source):
        var_name = match.group(1)
        frame_type = match.group(2)
        if frame_type in _HANDSHAKE_FRAME_TYPES:
            continue
        brace_start = _find_enclosing_brace_start(host_manager_source, match.start())
        if brace_start < 0:
            continue
        block, _ = _slice_java_brace_block(host_manager_source, brace_start)
        always_k, all_k = _extract_java_puts_with_depth(block, var_name)
        if re.search(rf"\bsendLifecycleCall\([^,]+,\s*{re.escape(var_name)}\s*\)", block):
            always_k.add("id")
            all_k.add("id")
        _record(frame_type, always_k, all_k)

    for match in _JAVA_MAP_OF_TYPE_RE.finditer(host_manager_source):
        frame_type = match.group(1)
        rest = match.group(2)
        keys = {"t"}
        if rest.strip():
            parts = [p.strip() for p in rest.split(",") if p.strip()]
            for idx in range(0, len(parts), 2):
                lit = _JAVA_STRING_LITERAL_RE.fullmatch(parts[idx])
                if lit:
                    keys.add(lit.group(1))
        _record(frame_type, keys, keys)

    result: dict[str, dict[str, list[str]]] = {}
    for frame_type, sites in sorted(sent_sites.items()):
        always_inter = set(sites[0][0])
        all_union: set[str] = set()
        for always_k, all_k in sites:
            always_inter &= always_k
            all_union |= all_k
        result[frame_type] = {"always": sorted(always_inter), "all": sorted(all_union)}
    return result


def _extract_java_received_frames(host_manager_source: str) -> dict[str, list[str]]:
    """Extract Java-received runtime frames and accessed keys from ``PythonHostManager.java``."""
    received: dict[str, set[str]] = {}
    incoming_body = _slice_java_method_body(
        host_manager_source, "private void handleIncomingFrame("
    )
    for match in _JAVA_TYPE_EQUALS_RE.finditer(incoming_body):
        ftype = match.group(1)
        if ftype not in _HANDSHAKE_FRAME_TYPES:
            received.setdefault(ftype, {"t"})

    # Extract per-branch reads in handleIncomingFrame for PL_RES, DONE, CBR
    for ftype in ("PL_RES", "DONE", "CBR"):
        if ftype not in received:
            continue
        branch_match = re.search(rf'if\s*\(\s*"{ftype}"\.equals\(type\)\s*\)\s*\{{', incoming_body)
        if branch_match:
            block, _ = _slice_java_brace_block(incoming_body, branch_match.end() - 1)
            keys = set(_JAVA_FRAME_GET_RE.findall(block))
            if ftype == "DONE":
                keys.discard("rel")  # piggybacked envelope key
            received[ftype] |= keys

    # PL_RES response body is also parsed by parseDeclaredHooks / parseSubscribedEvents / parseEventSubscribers
    if "PL_RES" in received:
        for helper_sig in (
            re.compile(r"\bprivate\s+static\s+Map<String,\s*Integer>\s+parseDeclaredHooks\s*\("),
            re.compile(r"\bprivate\s+static\s+Set<String>\s+parseSubscribedEvents\s*\("),
            re.compile(
                r"\bprivate\s+static\s+List<DiscoveredEventSubscriber>\s+parseEventSubscribers\s*\("
            ),
        ):
            helper_body = _slice_java_method_body(host_manager_source, helper_sig)
            received["PL_RES"] |= set(_JAVA_RESPONSE_GET_RE.findall(helper_body))

    # CB_DIAG is handled in handleCallbackDiagnosticFrame
    if "CB_DIAG" in received:
        diag_body = _slice_java_method_body(
            host_manager_source, "private void handleCallbackDiagnosticFrame("
        )
        received["CB_DIAG"] |= set(_JAVA_FRAME_GET_RE.findall(diag_body))
        if "resolveGatewaySession(" in diag_body:
            received["CB_DIAG"] |= {"owner", "ctx"}

    # RPC frames share "id" from handleIncomingFrame and branch in dispatchRpcCall
    rpc_body = _slice_java_method_body(host_manager_source, "private void dispatchRpcCall(")
    for ftype in ("INV", "OVL", "FUT_CANCEL", "STREAM_READ", "STREAM_CLOSE"):
        if ftype not in received:
            continue
        received[ftype].add("id")
        branch_match = re.search(rf'if\s*\(\s*"{ftype}"\.equals\(type\)\s*\)\s*\{{', rpc_body)
        if branch_match:
            block, _ = _slice_java_brace_block(rpc_body, branch_match.end() - 1)
            received[ftype] |= set(_JAVA_FRAME_GET_RE.findall(block))

    if "TXB" in received:
        received["TXB"].add("id")
        # TXB is handled in the final else block after STREAM_CLOSE
        sc_match = re.search(r'if\s*\(\s*"STREAM_CLOSE"\.equals\(type\)\s*\)\s*\{', rpc_body)
        if sc_match:
            _, sc_end = _slice_java_brace_block(rpc_body, sc_match.end() - 1)
            else_match = re.search(r"\belse\s*\{", rpc_body[sc_end:])
            if else_match:
                else_block, _ = _slice_java_brace_block(rpc_body, sc_end + else_match.end() - 1)
                received["TXB"] |= set(_JAVA_FRAME_GET_RE.findall(else_block))

    return {k: sorted(v) for k, v in sorted(received.items())}


def _extract_java_envelope_fields(host_manager_source: str) -> dict[str, Any]:
    """Extract cross-frame envelope keys read/written by ``PythonHostManager.java``."""
    py_to_host: set[str] = set()
    resolve_body = _slice_java_method_body(
        host_manager_source,
        re.compile(r"\bPythonSdkGatewaySession\s+resolveGatewaySession\s*\("),
    )
    py_to_host |= set(_JAVA_FRAME_GET_RE.findall(resolve_body)) - {"t"}

    sync_cb_body = _slice_java_method_body(
        host_manager_source,
        re.compile(r"\bprivate\s+boolean\s+tryDispatchToSyncCallbackTurn\s*\("),
    )
    py_to_host |= set(_JAVA_FRAME_GET_RE.findall(sync_cb_body)) - {"t"}

    rpc_body = _slice_java_method_body(host_manager_source, "private void dispatchRpcCall(")
    wire_res_idx = rpc_body.find("final Object wireResult;")
    rpc_preamble = rpc_body[:wire_res_idx] if wire_res_idx >= 0 else ""
    py_to_host |= set(_JAVA_FRAME_GET_RE.findall(rpc_preamble)) - {"t"}

    host_to_py: set[str] = set()
    _, rpc_resp_all = _extract_java_puts_with_depth(rpc_body, "response")
    host_to_py |= rpc_resp_all - {"t", "id", "ok", "v"}

    err_method_sig = re.compile(
        r"\bprivate\s+void\s+sendRpcError\s*\([^)]*PythonSdkGatewaySession\s+\w+\s*\)\s*\{"
    )
    err_body = _slice_java_method_body(host_manager_source, err_method_sig)
    _, err_resp_all = _extract_java_puts_with_depth(err_body, "response")
    host_to_py |= err_resp_all - {"t", "id", "ok"}

    err_always, err_all = _extract_java_puts_with_depth(err_body, "err")
    return {
        "python_to_host": sorted(py_to_host),
        "host_to_python": sorted(host_to_py),
        "err_payload_fields": {
            "required": sorted(err_always),
            "optional": sorted(err_all - err_always),
        },
    }


def extract_java_host_facts(host_manager_source: str) -> dict[str, Any]:
    """Extract handshake and capability facts from ``PythonHostManager.java``."""
    int_constants: dict[str, int] = {}
    for match in _JAVA_INT_CONST_RE.finditer(host_manager_source):
        int_constants[match.group(1)] = int(match.group(2))

    cap_constants: dict[str, str] = {}
    for match in _JAVA_STRING_CONST_RE.finditer(host_manager_source):
        cap_constants[match.group(1)] = match.group(2)

    host_capabilities: list[str] = []
    caps_match = _JAVA_HOST_CAPABILITIES_RE.search(host_manager_source)
    if caps_match:
        body = caps_match.group(1)
        for token in body.split(","):
            cleaned = token.strip()
            if not cleaned:
                continue
            lit = _JAVA_STRING_LITERAL_RE.fullmatch(cleaned)
            if lit:
                host_capabilities.append(lit.group(1))
            elif cleaned in cap_constants:
                host_capabilities.append(cap_constants[cleaned])

    hello_ack_keys = sorted(set(_JAVA_PUT_KEY_RE.findall(host_manager_source)))

    return {
        "protocol": {
            "legacy_version": int_constants.get("PROTOCOL_VERSION"),
            "min_version": int_constants.get("MIN_PROTOCOL_VERSION"),
            "max_version": int_constants.get("MAX_PROTOCOL_VERSION"),
            "hello_ack_min_version": int_constants.get("PROTOCOL_VERSION_HELLO_ACK"),
        },
        "capabilities": sorted(set(host_capabilities)),
        "hello_ack_keys": hello_ack_keys,
        "runtime_frames": {
            "sent": _extract_java_sent_frames(host_manager_source),
            "received": _extract_java_received_frames(host_manager_source),
        },
        "envelope_fields": _extract_java_envelope_fields(host_manager_source),
    }


def _slice_java_method_body(source: str, signature: str | re.Pattern[str]) -> str:
    if isinstance(signature, re.Pattern):
        match = signature.search(source)
        idx = match.start() if match else -1
    else:
        idx = source.find(signature)
    if idx < 0:
        return ""
    brace_start = source.find("{", idx)
    if brace_start < 0:
        return ""
    depth = 0
    in_string = False
    escape = False
    for pos in range(brace_start, len(source)):
        ch = source[pos]
        if in_string:
            if escape:
                escape = False
            elif ch == "\\":
                escape = True
            elif ch == '"':
                in_string = False
            continue
        if ch == '"':
            in_string = True
        elif ch == "{":
            depth += 1
        elif ch == "}":
            depth -= 1
            if depth == 0:
                return source[brace_start : pos + 1]
    return source[brace_start:]


def _extract_java_exception_fields(gateway_source: str) -> dict[str, list[str]]:
    """Extract typed exception ``snake_case`` field mappings from ``encodeExceptionFields``."""
    method_body = _slice_java_method_body(gateway_source, _JAVA_ENCODE_EXCEPTION_FIELDS_RE)
    if not method_body:
        return {}

    extracted: dict[str, list[str]] = {}

    def _walk_instanceof_blocks(scope_text: str, inherited_keys: set[str]) -> None:
        pos = 0
        while pos < len(scope_text):
            match = _JAVA_INSTANCEOF_IF_RE.search(scope_text, pos)
            if not match:
                break
            exc_name = match.group(1)
            block_start = match.end() - 1
            block_text, block_end = _slice_java_brace_block(scope_text, block_start)
            direct_keys, _ = _extract_java_puts_with_depth(block_text, "fields")
            combined = inherited_keys | direct_keys
            extracted[exc_name] = sorted(combined)
            # Recurse into the interior of block_text to pick up nested instanceof subclasses
            if len(block_text) > 2:
                _walk_instanceof_blocks(block_text[1:-1], combined)
            pos = block_end

    _walk_instanceof_blocks(method_body, set())
    return dict(sorted(extracted.items()))


def extract_java_gateway_facts(gateway_source: str) -> dict[str, Any]:
    """Extract wire tags, EventBus overloads, and exception fields from ``PythonSdkGatewaySession.java``."""
    reserved_wire_tags: list[str] = []
    tags_match = _JAVA_RESERVED_TAGS_RE.search(gateway_source)
    if tags_match:
        reserved_wire_tags = sorted(set(_JAVA_STRING_LITERAL_RE.findall(tags_match.group(1))))

    method_body = _slice_java_method_body(gateway_source, _JAVA_HANDLE_OVERLOAD_INTERNAL_RE)
    resolve_idx = method_body.find("resolveTargetMethodId(")
    intercept_section = method_body[:resolve_idx] if resolve_idx >= 0 else method_body

    event_bus_overloads: dict[str, dict[str, Any]] = {}
    matches = list(_JAVA_EVENT_BUS_BRANCH_RE.finditer(intercept_section))
    for i, match in enumerate(matches):
        member_name = match.group(1)
        condition_expr = match.group(2)
        arities = sorted(set(int(n) for n in _JAVA_ARGS_LEN_RE.findall(condition_expr)))
        branch_start = match.end()
        branch_end = matches[i + 1].start() if i + 1 < len(matches) else len(intercept_section)
        branch_body = intercept_section[branch_start:branch_end]
        payload_keys = (
            sorted(set(_JAVA_DESCMAP_GET_RE.findall(branch_body)))
            if member_name == "subscribeDescriptor"
            else []
        )
        event_bus_overloads[member_name] = {
            "arities": arities,
            "payload_keys": payload_keys,
        }

    return {
        "reserved_wire_tags": reserved_wire_tags,
        "event_bus_overloads": event_bus_overloads,
        "exception_fields": _extract_java_exception_fields(gateway_source),
    }


def validate_bridge_wire_contract(
    contract: dict[str, Any],
    *,
    runtime_source: str,
    host_manager_source: str,
    gateway_source: str,
) -> list[CompatibilityViolation]:
    """Verify live Python and Java bridge sources match the committed bridge contract snapshot."""
    violations: list[CompatibilityViolation] = []
    py_facts = extract_python_bridge_facts(runtime_source)
    java_host_facts = extract_java_host_facts(host_manager_source)
    java_gw_facts = extract_java_gateway_facts(gateway_source)

    def _fail(code: str, symbol: str, message: str, remediation: str) -> None:
        violations.append(
            CompatibilityViolation(
                surface="bridge",
                code=code,
                symbol=symbol,
                message=message,
                remediation=remediation,
            )
        )

    # 1. Protocol versions
    contract_proto = contract["protocol"]
    for key in ("legacy_version", "min_version", "max_version"):
        py_val = py_facts["protocol"].get(key)
        java_val = java_host_facts["protocol"].get(key)
        expected = contract_proto[key]
        if py_val != expected:
            _fail(
                "BRIDGE_PROTOCOL_VERSION_MISMATCH",
                f"protocol.{key}",
                f"Python _runtime.py protocol.{key}={py_val!r} does not match contract {expected!r}.",
                f"Align scripts/python_sdk_template/_runtime.py with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )
        if java_val != expected:
            _fail(
                "BRIDGE_PROTOCOL_VERSION_MISMATCH",
                f"protocol.{key}",
                f"Java PythonHostManager protocol.{key}={java_val!r} does not match contract {expected!r}.",
                f"Align {PYTHON_HOST_MANAGER_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )
    java_ack_min = java_host_facts["protocol"].get("hello_ack_min_version")
    if java_ack_min != contract_proto["hello_ack_min_version"]:
        _fail(
            "BRIDGE_PROTOCOL_VERSION_MISMATCH",
            "protocol.hello_ack_min_version",
            f"Java PROTOCOL_VERSION_HELLO_ACK={java_ack_min!r} does not match contract "
            f"{contract_proto['hello_ack_min_version']!r}.",
            f"Align {PYTHON_HOST_MANAGER_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
        )

    # 2. Reserved wire tags (Python, Java, contract)
    expected_tags = set(contract["reserved_wire_tags"])
    py_tags = set(py_facts["reserved_wire_tags"])
    java_tags = set(java_gw_facts["reserved_wire_tags"])
    if py_tags != expected_tags:
        missing = sorted(expected_tags - py_tags)
        extra = sorted(py_tags - expected_tags)
        _fail(
            "BRIDGE_WIRE_TAGS_MISMATCH",
            "reserved_wire_tags.python",
            f"Python _RESERVED_WIRE_TAGS differs from contract (missing={missing}, extra={extra}).",
            f"Keep _RESERVED_WIRE_TAGS in {PYTHON_RUNTIME_REL} synchronized with {PYTHON_BRIDGE_CONTRACT_REL}.",
        )
    if java_tags != expected_tags:
        missing = sorted(expected_tags - java_tags)
        extra = sorted(java_tags - expected_tags)
        _fail(
            "BRIDGE_WIRE_TAGS_MISMATCH",
            "reserved_wire_tags.java",
            f"Java RESERVED_WIRE_TAGS differs from contract (missing={missing}, extra={extra}).",
            f"Keep RESERVED_WIRE_TAGS in {PYTHON_GATEWAY_SESSION_REL} synchronized with {PYTHON_BRIDGE_CONTRACT_REL}.",
        )

    # 3. Handshake frames
    expected_hello = set(contract["handshake"]["hello_fields"])
    py_hello = set(py_facts["hello_fields"])
    if py_hello != expected_hello:
        _fail(
            "BRIDGE_HANDSHAKE_FIELDS_MISMATCH",
            "handshake.hello_fields",
            f"Python HELLO frame keys differ from contract "
            f"(missing={sorted(expected_hello - py_hello)}, extra={sorted(py_hello - expected_hello)}).",
            f"Synchronize HELLO frame keys in {PYTHON_RUNTIME_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
        )

    expected_sync = set(contract["handshake"]["sync_table_fields"])
    py_sync = set(py_facts["sync_table_fields"])
    if py_sync != expected_sync:
        _fail(
            "BRIDGE_HANDSHAKE_FIELDS_MISMATCH",
            "handshake.sync_table_fields",
            f"Python SYNC_TABLE frame keys differ from contract "
            f"(missing={sorted(expected_sync - py_sync)}, extra={sorted(py_sync - expected_sync)}).",
            f"Synchronize SYNC_TABLE frame keys in {PYTHON_RUNTIME_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
        )

    expected_ack_all = set(contract["handshake"]["hello_ack_fields"]["required"]) | set(
        contract["handshake"]["hello_ack_fields"]["optional"]
    )
    java_ack_keys = set(java_host_facts["hello_ack_keys"])
    if java_ack_keys != expected_ack_all:
        _fail(
            "BRIDGE_HANDSHAKE_FIELDS_MISMATCH",
            "handshake.hello_ack_fields.java",
            f"Java HELLO_ACK frame keys differ from contract "
            f"(missing={sorted(expected_ack_all - java_ack_keys)}, extra={sorted(java_ack_keys - expected_ack_all)}).",
            f"Synchronize HELLO_ACK frame keys in {PYTHON_HOST_MANAGER_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
        )
    py_ack_keys = set(py_facts["hello_ack_accessed_keys"])
    unknown_py_ack = sorted(py_ack_keys - expected_ack_all)
    if unknown_py_ack:
        _fail(
            "BRIDGE_HANDSHAKE_FIELDS_MISMATCH",
            "handshake.hello_ack_fields.python",
            f"Python handle_hello_ack reads undeclared HELLO_ACK keys: {unknown_py_ack}.",
            f"Declare all HELLO_ACK fields in {PYTHON_BRIDGE_CONTRACT_REL}.",
        )
    if "capabilities" not in py_ack_keys:
        _fail(
            "BRIDGE_HANDSHAKE_CAPABILITIES_UNREAD",
            "handshake.hello_ack_fields.capabilities",
            "Python handle_hello_ack does not read 'capabilities' from HELLO_ACK.",
            f"Parse ack_frame.get('capabilities') in handle_hello_ack in {PYTHON_RUNTIME_REL}.",
        )

    # 4. Capabilities
    expected_caps = set(contract["capabilities"])
    java_caps = set(java_host_facts["capabilities"])
    py_caps = set(py_facts["queried_capabilities"])
    if java_caps != expected_caps:
        _fail(
            "BRIDGE_CAPABILITIES_MISMATCH",
            "capabilities.java",
            f"Java HOST_CAPABILITIES differs from contract "
            f"(missing={sorted(expected_caps - java_caps)}, extra={sorted(java_caps - expected_caps)}).",
            f"Keep HOST_CAPABILITIES in {PYTHON_HOST_MANAGER_REL} synchronized with {PYTHON_BRIDGE_CONTRACT_REL}.",
        )
    unknown_py_caps = sorted(py_caps - expected_caps)
    if unknown_py_caps:
        _fail(
            "BRIDGE_CAPABILITIES_MISMATCH",
            "capabilities.python",
            f"Python _runtime.py queries undeclared capabilities: {unknown_py_caps}.",
            f"Register queried capabilities in {PYTHON_BRIDGE_CONTRACT_REL} and {PYTHON_HOST_MANAGER_REL}.",
        )

    # 5. Synthetic overloads (EventBus)
    event_bus_owner = "dev.turboism.sdk.event.EventBus"
    contract_event_bus = contract["synthetic_overloads"].get(event_bus_owner, {})
    java_event_bus = java_gw_facts["event_bus_overloads"]
    expected_members = set(contract_event_bus.keys())
    actual_java_members = set(java_event_bus.keys())
    if actual_java_members != expected_members:
        _fail(
            "BRIDGE_SYNTHETIC_OVERLOAD_MISMATCH",
            event_bus_owner,
            f"Java handleOverloadInternal EventBus branches differ from contract "
            f"(missing={sorted(expected_members - actual_java_members)}, "
            f"extra={sorted(actual_java_members - expected_members)}).",
            f"Keep EventBus synthetic overload branches in {PYTHON_GATEWAY_SESSION_REL} "
            f"synchronized with {PYTHON_BRIDGE_CONTRACT_REL}.",
        )

    for member_name, spec in sorted(contract_event_bus.items()):
        if member_name not in java_event_bus:
            continue
        java_arities = java_event_bus[member_name]["arities"]
        if java_arities != spec["arities"]:
            _fail(
                "BRIDGE_SYNTHETIC_OVERLOAD_ARITY_MISMATCH",
                f"{event_bus_owner}#{member_name}",
                f"Java arities {java_arities} do not match contract arities {spec['arities']}.",
                f"Synchronize arities for {event_bus_owner}#{member_name} in {PYTHON_BRIDGE_CONTRACT_REL}.",
            )

    if "subscribeDescriptor" in contract_event_bus:
        sd_spec = contract_event_bus["subscribeDescriptor"]
        expected_req = set(sd_spec["payload_fields"]["required"])
        expected_opt = set(sd_spec["payload_fields"]["optional"])
        expected_all = expected_req | expected_opt
        py_sd = py_facts["subscribe_descriptor"]
        if not py_sd["invoked"]:
            _fail(
                "BRIDGE_SYNTHETIC_OVERLOAD_MISSING_CALLER",
                f"{event_bus_owner}#subscribeDescriptor",
                "Python register_event_subscribers no longer invokes subscribeDescriptor.",
                f"Verify subscribeDescriptor invocation in {PYTHON_RUNTIME_REL}.",
            )
        expected_cap = sd_spec.get("capability")
        if expected_cap and expected_cap not in py_sd["checked_capabilities"]:
            _fail(
                "BRIDGE_CAPABILITY_GUARD_MISSING",
                f"{event_bus_owner}#subscribeDescriptor",
                f"Python register_event_subscribers does not check capability {expected_cap!r} "
                "before invoking subscribeDescriptor.",
                f"Gate subscribeDescriptor on conn.has_capability({expected_cap!r}) in {PYTHON_RUNTIME_REL}.",
            )
        py_req = set(py_sd["required_fields"])
        py_opt = set(py_sd["optional_fields"])
        if py_req != expected_req or py_opt != expected_opt:
            _fail(
                "BRIDGE_PAYLOAD_FIELDS_MISMATCH",
                f"{event_bus_owner}#subscribeDescriptor.python",
                f"Python descriptor_payload keys differ from contract "
                f"(python required={sorted(py_req)}, optional={sorted(py_opt)}; "
                f"contract required={sorted(expected_req)}, optional={sorted(expected_opt)}).",
                f"Synchronize descriptor_payload fields in {PYTHON_RUNTIME_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )
        if "subscribeDescriptor" in java_event_bus:
            java_sd_keys = set(java_event_bus["subscribeDescriptor"]["payload_keys"])
            if java_sd_keys != expected_all:
                _fail(
                    "BRIDGE_PAYLOAD_FIELDS_MISMATCH",
                    f"{event_bus_owner}#subscribeDescriptor.java",
                    f"Java subscribeDescriptor descMap.get(...) keys differ from contract "
                    f"(missing={sorted(expected_all - java_sd_keys)}, "
                    f"extra={sorted(java_sd_keys - expected_all)}).",
                    f"Synchronize subscribeDescriptor field reads in {PYTHON_GATEWAY_SESSION_REL} "
                    f"with {PYTHON_BRIDGE_CONTRACT_REL}.",
                )

    # 6. Runtime frames (bidirectional Java & Python)
    contract_frames = contract.get("runtime_frames")
    if contract_frames is None:
        _fail(
            "BRIDGE_CONTRACT_SECTION_MISSING",
            "runtime_frames",
            "Current bridge wire contract is missing 'runtime_frames'.",
            f"Upgrade {PYTHON_BRIDGE_CONTRACT_REL} to schema_version {BRIDGE_CONTRACT_SCHEMA_VERSION}.",
        )
    else:
        py_rf = py_facts["runtime_frames"]
        java_rf = java_host_facts["runtime_frames"]

        expected_py_sent = {
            f
            for f, spec in contract_frames.items()
            if "python" in spec["sides"] and spec["direction"] == "python_to_host"
        }
        expected_py_recv = {
            f
            for f, spec in contract_frames.items()
            if "python" in spec["sides"] and spec["direction"] == "host_to_python"
        }
        expected_java_sent = {
            f
            for f, spec in contract_frames.items()
            if "host" in spec["sides"] and spec["direction"] == "host_to_python"
        }
        expected_java_recv = {
            f
            for f, spec in contract_frames.items()
            if "host" in spec["sides"] and spec["direction"] == "python_to_host"
        }

        actual_py_sent = set(py_rf["sent"].keys())
        actual_py_recv = set(py_rf["received"].keys())
        actual_java_sent = set(java_rf["sent"].keys())
        actual_java_recv = set(java_rf["received"].keys())

        if actual_py_sent != expected_py_sent:
            _fail(
                "BRIDGE_RUNTIME_FRAMES_MISMATCH",
                "runtime_frames.python.sent",
                f"Python sent runtime frames differ from contract "
                f"(missing={sorted(expected_py_sent - actual_py_sent)}, "
                f"extra={sorted(actual_py_sent - expected_py_sent)}).",
                f"Synchronize sent runtime frames in {PYTHON_RUNTIME_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )
        if actual_py_recv != expected_py_recv:
            _fail(
                "BRIDGE_RUNTIME_FRAMES_MISMATCH",
                "runtime_frames.python.received",
                f"Python received runtime frames differ from contract "
                f"(missing={sorted(expected_py_recv - actual_py_recv)}, "
                f"extra={sorted(actual_py_recv - expected_py_recv)}).",
                f"Synchronize received runtime frames in {PYTHON_RUNTIME_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )
        if actual_java_sent != expected_java_sent:
            _fail(
                "BRIDGE_RUNTIME_FRAMES_MISMATCH",
                "runtime_frames.java.sent",
                f"Java sent runtime frames differ from contract "
                f"(missing={sorted(expected_java_sent - actual_java_sent)}, "
                f"extra={sorted(actual_java_sent - expected_java_sent)}).",
                f"Synchronize sent runtime frames in {PYTHON_HOST_MANAGER_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )
        if actual_java_recv != expected_java_recv:
            _fail(
                "BRIDGE_RUNTIME_FRAMES_MISMATCH",
                "runtime_frames.java.received",
                f"Java received runtime frames differ from contract "
                f"(missing={sorted(expected_java_recv - actual_java_recv)}, "
                f"extra={sorted(actual_java_recv - expected_java_recv)}).",
                f"Synchronize received runtime frames in {PYTHON_HOST_MANAGER_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )

        for frame_name, spec in sorted(contract_frames.items()):
            req_fields = set(spec["fields"]["required"])
            opt_fields = set(spec["fields"]["optional"])
            declared_all = req_fields | opt_fields
            sides = set(spec["sides"])
            direction = spec["direction"]

            sender_side = "python" if direction == "python_to_host" else "host"
            receiver_side = "host" if direction == "python_to_host" else "python"

            sender_always: set[str] = set()
            sender_all: set[str] = set()
            if sender_side in sides:
                sender_map = py_rf["sent"] if sender_side == "python" else java_rf["sent"]
                if frame_name in sender_map:
                    sender_always = set(sender_map[frame_name]["always"])
                    sender_all = set(sender_map[frame_name]["all"])
                    missing_req = sorted(req_fields - sender_always)
                    extra_sent = sorted(sender_all - declared_all)
                    if missing_req or extra_sent:
                        _fail(
                            "BRIDGE_RUNTIME_FRAME_FIELDS_MISMATCH",
                            f"runtime_frames.{frame_name}.{sender_side}",
                            f"{sender_side} sender for runtime frame '{frame_name}' differs from contract "
                            f"(missing_required={missing_req}, undeclared_sent={extra_sent}).",
                            f"Synchronize '{frame_name}' fields with {PYTHON_BRIDGE_CONTRACT_REL}.",
                        )

            receiver_reads: set[str] = set()
            if receiver_side in sides:
                recv_map = py_rf["received"] if receiver_side == "python" else java_rf["received"]
                if frame_name in recv_map:
                    receiver_reads = set(recv_map[frame_name])
                    extra_read = sorted(receiver_reads - declared_all)
                    if extra_read:
                        _fail(
                            "BRIDGE_RUNTIME_FRAME_FIELDS_MISMATCH",
                            f"runtime_frames.{frame_name}.{receiver_side}",
                            f"{receiver_side} receiver for runtime frame '{frame_name}' reads undeclared "
                            f"fields: {extra_read}.",
                            f"Declare all '{frame_name}' fields in {PYTHON_BRIDGE_CONTRACT_REL}.",
                        )

            # Ensure every declared field is actually sent or read by at least one active side.
            if (sender_side in sides and sender_all) or (receiver_side in sides and receiver_reads):
                observed = sender_all | receiver_reads | {"t"}
                unused_declared = sorted(declared_all - observed)
                if unused_declared:
                    _fail(
                        "BRIDGE_RUNTIME_FRAME_FIELDS_MISMATCH",
                        f"runtime_frames.{frame_name}.declared",
                        f"Runtime frame '{frame_name}' declares fields not observed in live sources: "
                        f"{unused_declared}.",
                        f"Synchronize '{frame_name}' fields in {PYTHON_BRIDGE_CONTRACT_REL} with live code.",
                    )

    # 7. Cross-frame envelope fields (bidirectional Java & Python)
    contract_env = contract.get("envelope_fields")
    if contract_env is None:
        _fail(
            "BRIDGE_CONTRACT_SECTION_MISSING",
            "envelope_fields",
            "Current bridge wire contract is missing 'envelope_fields'.",
            f"Upgrade {PYTHON_BRIDGE_CONTRACT_REL} to schema_version {BRIDGE_CONTRACT_SCHEMA_VERSION}.",
        )
    else:
        py_env = py_facts["envelope_fields"]
        java_env = java_host_facts["envelope_fields"]

        exp_py_to_host = set(contract_env["python_to_host"])
        if set(py_env["python_to_host"]) != exp_py_to_host:
            _fail(
                "BRIDGE_ENVELOPE_FIELDS_MISMATCH",
                "envelope_fields.python_to_host.python",
                f"Python written envelope keys differ from contract "
                f"(missing={sorted(exp_py_to_host - set(py_env['python_to_host']))}, "
                f"extra={sorted(set(py_env['python_to_host']) - exp_py_to_host)}).",
                f"Synchronize request/send_frame envelope keys in {PYTHON_RUNTIME_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )
        if set(java_env["python_to_host"]) != exp_py_to_host:
            _fail(
                "BRIDGE_ENVELOPE_FIELDS_MISMATCH",
                "envelope_fields.python_to_host.java",
                f"Java read envelope keys differ from contract "
                f"(missing={sorted(exp_py_to_host - set(java_env['python_to_host']))}, "
                f"extra={sorted(set(java_env['python_to_host']) - exp_py_to_host)}).",
                f"Synchronize envelope key reads in {PYTHON_HOST_MANAGER_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )

        exp_host_to_py = set(contract_env["host_to_python"])
        if set(java_env["host_to_python"]) != exp_host_to_py:
            _fail(
                "BRIDGE_ENVELOPE_FIELDS_MISMATCH",
                "envelope_fields.host_to_python.java",
                f"Java written response envelope keys differ from contract "
                f"(missing={sorted(exp_host_to_py - set(java_env['host_to_python']))}, "
                f"extra={sorted(set(java_env['host_to_python']) - exp_host_to_py)}).",
                f"Synchronize response envelope keys in {PYTHON_HOST_MANAGER_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )
        if set(py_env["host_to_python"]) != exp_host_to_py:
            _fail(
                "BRIDGE_ENVELOPE_FIELDS_MISMATCH",
                "envelope_fields.host_to_python.python",
                f"Python read response envelope keys differ from contract "
                f"(missing={sorted(exp_host_to_py - set(py_env['host_to_python']))}, "
                f"extra={sorted(set(py_env['host_to_python']) - exp_host_to_py)}).",
                f"Synchronize response envelope key reads in {PYTHON_RUNTIME_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )

        exp_err_req = set(contract_env["err_payload_fields"]["required"])
        exp_err_opt = set(contract_env["err_payload_fields"]["optional"])
        exp_err_all = exp_err_req | exp_err_opt
        java_err_req = set(java_env["err_payload_fields"]["required"])
        java_err_opt = set(java_env["err_payload_fields"]["optional"])
        if java_err_req != exp_err_req or java_err_opt != exp_err_opt:
            _fail(
                "BRIDGE_ENVELOPE_FIELDS_MISMATCH",
                "envelope_fields.err_payload_fields.java",
                f"Java sendRpcError err payload keys differ from contract "
                f"(java required={sorted(java_err_req)}, optional={sorted(java_err_opt)}; "
                f"contract required={sorted(exp_err_req)}, optional={sorted(exp_err_opt)}).",
                f"Synchronize err payload keys in {PYTHON_HOST_MANAGER_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )
        py_err_keys = set(py_env["err_payload_fields"])
        if py_err_keys != exp_err_all:
            _fail(
                "BRIDGE_ENVELOPE_FIELDS_MISMATCH",
                "envelope_fields.err_payload_fields.python",
                f"Python request() err payload key reads differ from contract "
                f"(missing={sorted(exp_err_all - py_err_keys)}, "
                f"extra={sorted(py_err_keys - exp_err_all)}).",
                f"Synchronize err payload key reads in {PYTHON_RUNTIME_REL} with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )

    # 8. Typed exception fields (Java encodeExceptionFields)
    contract_exc = contract.get("exception_fields")
    if contract_exc is None:
        _fail(
            "BRIDGE_CONTRACT_SECTION_MISSING",
            "exception_fields",
            "Current bridge wire contract is missing 'exception_fields'.",
            f"Upgrade {PYTHON_BRIDGE_CONTRACT_REL} to schema_version {BRIDGE_CONTRACT_SCHEMA_VERSION}.",
        )
    else:
        java_exc = java_gw_facts["exception_fields"]
        expected_exc_types = set(contract_exc.keys())
        actual_exc_types = set(java_exc.keys())
        if actual_exc_types != expected_exc_types:
            _fail(
                "BRIDGE_EXCEPTION_FIELDS_MISMATCH",
                "exception_fields",
                f"Java encodeExceptionFields exception classes differ from contract "
                f"(missing={sorted(expected_exc_types - actual_exc_types)}, "
                f"extra={sorted(actual_exc_types - expected_exc_types)}).",
                f"Synchronize encodeExceptionFields in {PYTHON_GATEWAY_SESSION_REL} "
                f"with {PYTHON_BRIDGE_CONTRACT_REL}.",
            )
        for exc_name, expected_keys in sorted(contract_exc.items()):
            if exc_name not in java_exc:
                continue
            actual_keys = java_exc[exc_name]
            if actual_keys != expected_keys:
                _fail(
                    "BRIDGE_EXCEPTION_FIELDS_MISMATCH",
                    f"exception_fields.{exc_name}",
                    f"Java encodeExceptionFields keys for {exc_name} differ from contract "
                    f"(missing={sorted(set(expected_keys) - set(actual_keys))}, "
                    f"extra={sorted(set(actual_keys) - set(expected_keys))}).",
                    f"Keep snake_case exception field mappings for {exc_name} in "
                    f"{PYTHON_GATEWAY_SESSION_REL} synchronized with {PYTHON_BRIDGE_CONTRACT_REL}.",
                )

    return violations


def check_bridge_wire_compatibility(
    baseline: dict[str, Any],
    current: dict[str, Any],
) -> list[CompatibilityViolation]:
    """Detect breaking bridge wire-protocol changes between baseline and current contracts."""
    violations: list[CompatibilityViolation] = []

    def _fail(code: str, symbol: str, message: str, remediation: str) -> None:
        violations.append(
            CompatibilityViolation(
                surface="bridge",
                code=code,
                symbol=symbol,
                message=message,
                remediation=remediation,
            )
        )

    # 1. Protocol version range cannot shrink
    b_proto = baseline["protocol"]
    c_proto = current["protocol"]
    if c_proto["min_version"] > b_proto["min_version"]:
        _fail(
            "BRIDGE_PROTOCOL_MIN_VERSION_RAISED",
            "protocol.min_version",
            f"Minimum protocol version was raised from {b_proto['min_version']} to {c_proto['min_version']}.",
            "Preserve backward compatibility with older protocol versions instead of raising min_version.",
        )
    if c_proto["max_version"] < b_proto["max_version"]:
        _fail(
            "BRIDGE_PROTOCOL_MAX_VERSION_LOWERED",
            "protocol.max_version",
            f"Maximum protocol version was lowered from {b_proto['max_version']} to {c_proto['max_version']}.",
            "Do not shrink the supported protocol version range.",
        )
    if c_proto["legacy_version"] != b_proto["legacy_version"]:
        _fail(
            "BRIDGE_PROTOCOL_LEGACY_VERSION_CHANGED",
            "protocol.legacy_version",
            f"Legacy protocol version changed from {b_proto['legacy_version']} to {c_proto['legacy_version']}.",
            "Keep PROTOCOL_VERSION unchanged for legacy worker/host compatibility.",
        )
    if c_proto["hello_ack_min_version"] > b_proto["hello_ack_min_version"]:
        _fail(
            "BRIDGE_PROTOCOL_HELLO_ACK_MIN_VERSION_RAISED",
            "protocol.hello_ack_min_version",
            f"HELLO_ACK minimum version was raised from {b_proto['hello_ack_min_version']} "
            f"to {c_proto['hello_ack_min_version']}.",
            "Keep PROTOCOL_VERSION_HELLO_ACK backward compatible with existing v3 workers.",
        )

    # 2. Wire tags cannot be removed or renamed
    c_tags = set(current["reserved_wire_tags"])
    for tag in baseline["reserved_wire_tags"]:
        if tag not in c_tags:
            _fail(
                "BRIDGE_WIRE_TAG_REMOVED",
                f"reserved_wire_tags.{tag}",
                f"Reserved wire tag '{tag}' was removed or renamed.",
                "Never remove or rename existing wire tags; add new tags additively instead.",
            )

    # 3. Capabilities cannot be removed or renamed
    c_caps = set(current["capabilities"])
    for cap in baseline["capabilities"]:
        if cap not in c_caps:
            _fail(
                "BRIDGE_CAPABILITY_REMOVED",
                f"capabilities.{cap}",
                f"Bridge capability '{cap}' was removed or renamed.",
                "Keep existing capability identifiers stable so already-published wheels continue to negotiate.",
            )

    # 4. Handshake fields cannot be removed or renamed
    b_hs = baseline["handshake"]
    c_hs = current["handshake"]
    for field_name in ("hello_fields", "sync_table_fields"):
        c_set = set(c_hs[field_name])
        for key in b_hs[field_name]:
            if key not in c_set:
                _fail(
                    "BRIDGE_HANDSHAKE_FIELD_REMOVED",
                    f"handshake.{field_name}.{key}",
                    f"Handshake field '{key}' was removed from {field_name}.",
                    "Preserve existing handshake frame fields for cross-version compatibility.",
                )

    b_ack_req = set(b_hs["hello_ack_fields"]["required"])
    b_ack_opt = set(b_hs["hello_ack_fields"]["optional"])
    c_ack_req = set(c_hs["hello_ack_fields"]["required"])
    c_ack_opt = set(c_hs["hello_ack_fields"]["optional"])
    c_ack_all = c_ack_req | c_ack_opt
    for key in sorted(b_ack_req):
        if key not in c_ack_req:
            _fail(
                "BRIDGE_HANDSHAKE_FIELD_REMOVED",
                f"handshake.hello_ack_fields.{key}",
                f"Required HELLO_ACK field '{key}' was removed or weakened.",
                "Keep all required HELLO_ACK fields present.",
            )
    for key in sorted(b_ack_opt):
        if key not in c_ack_all:
            _fail(
                "BRIDGE_HANDSHAKE_FIELD_REMOVED",
                f"handshake.hello_ack_fields.{key}",
                f"Optional HELLO_ACK field '{key}' was removed or renamed.",
                "Preserve existing optional HELLO_ACK fields.",
            )
    for key in sorted(c_ack_req - b_ack_req):
        _fail(
            "BRIDGE_HANDSHAKE_REQUIRED_FIELD_ADDED",
            f"handshake.hello_ack_fields.{key}",
            f"New required HELLO_ACK field '{key}' breaks compatibility with older hosts.",
            "Add new HELLO_ACK fields under handshake.hello_ack_fields.optional instead.",
        )

    # 5. Synthetic overloads & payload fields
    b_ovls = baseline["synthetic_overloads"]
    c_ovls = current["synthetic_overloads"]
    for owner, b_members in sorted(b_ovls.items()):
        c_members = c_ovls.get(owner)
        if c_members is None:
            _fail(
                "BRIDGE_SYNTHETIC_OVERLOAD_REMOVED",
                owner,
                f"Synthetic overload owner '{owner}' was removed.",
                "Keep existing synthetic overload handlers for backward compatibility.",
            )
            continue
        for member, b_spec in sorted(b_members.items()):
            sym = f"{owner}#{member}"
            c_spec = c_members.get(member)
            if c_spec is None:
                _fail(
                    "BRIDGE_SYNTHETIC_OVERLOAD_REMOVED",
                    sym,
                    f"Synthetic overload '{sym}' was removed or renamed.",
                    "Preserve existing synthetic overload names on the Java gateway.",
                )
                continue
            c_arities = set(c_spec["arities"])
            for arity in b_spec["arities"]:
                if arity not in c_arities:
                    _fail(
                        "BRIDGE_SYNTHETIC_OVERLOAD_ARITY_REMOVED",
                        sym,
                        f"Supported arity {arity} was removed from synthetic overload '{sym}'.",
                        "Keep existing synthetic overload arities supported.",
                    )
            if b_spec.get("capability") and c_spec.get("capability") != b_spec.get("capability"):
                _fail(
                    "BRIDGE_SYNTHETIC_OVERLOAD_CAPABILITY_CHANGED",
                    sym,
                    f"Capability gate for '{sym}' changed from {b_spec.get('capability')!r} "
                    f"to {c_spec.get('capability')!r}.",
                    "Keep the capability identifier for existing synthetic overloads stable.",
                )

            b_req = set(b_spec["payload_fields"]["required"])
            b_opt = set(b_spec["payload_fields"]["optional"])
            c_req = set(c_spec["payload_fields"]["required"])
            c_opt = set(c_spec["payload_fields"]["optional"])
            c_all = c_req | c_opt
            for field in sorted(b_req | b_opt):
                if field not in c_all:
                    _fail(
                        "BRIDGE_PAYLOAD_FIELD_REMOVED",
                        f"{sym}.{field}",
                        f"Payload field '{field}' was removed or renamed on '{sym}'.",
                        "Preserve existing synthetic overload payload keys; add new keys as optional.",
                    )
            for field in sorted(c_req - b_req):
                _fail(
                    "BRIDGE_PAYLOAD_REQUIRED_FIELD_ADDED",
                    f"{sym}.{field}",
                    f"Payload field '{field}' was newly marked required on '{sym}', "
                    "which breaks older Python wheels that do not send it.",
                    "Add new payload fields as optional with a default on the Java gateway.",
                )

    # 6. Runtime frames (skipped when comparing against historical schema_version 1 baselines)
    b_frames = baseline.get("runtime_frames")
    if b_frames is not None:
        c_frames = current.get("runtime_frames")
        if c_frames is None:
            _fail(
                "BRIDGE_RUNTIME_FRAME_REMOVED",
                "runtime_frames",
                "The 'runtime_frames' contract section was removed.",
                "Do not downgrade or drop runtime_frames from the bridge wire contract.",
            )
        else:
            for frame_name, b_spec in sorted(b_frames.items()):
                c_spec = c_frames.get(frame_name)
                if c_spec is None:
                    _fail(
                        "BRIDGE_RUNTIME_FRAME_REMOVED",
                        f"runtime_frames.{frame_name}",
                        f"Runtime wire frame '{frame_name}' was removed or renamed.",
                        "Preserve existing runtime wire frames for cross-version compatibility.",
                    )
                    continue
                if c_spec["direction"] != b_spec["direction"]:
                    _fail(
                        "BRIDGE_RUNTIME_FRAME_DIRECTION_CHANGED",
                        f"runtime_frames.{frame_name}",
                        f"Direction of runtime frame '{frame_name}' changed from "
                        f"{b_spec['direction']!r} to {c_spec['direction']!r}.",
                        "Keep existing runtime frame directions stable.",
                    )
                c_sides = set(c_spec["sides"])
                for side in b_spec["sides"]:
                    if side not in c_sides:
                        _fail(
                            "BRIDGE_RUNTIME_FRAME_SIDE_REMOVED",
                            f"runtime_frames.{frame_name}.{side}",
                            f"Support for runtime frame '{frame_name}' on side '{side}' was removed.",
                            "Keep existing runtime frame handlers active on both sides.",
                        )
                b_req = set(b_spec["fields"]["required"])
                b_opt = set(b_spec["fields"]["optional"])
                c_req = set(c_spec["fields"]["required"])
                c_opt = set(c_spec["fields"]["optional"])
                c_all = c_req | c_opt
                for field in sorted(b_req):
                    if field not in c_req:
                        _fail(
                            "BRIDGE_RUNTIME_FRAME_FIELD_REMOVED",
                            f"runtime_frames.{frame_name}.{field}",
                            f"Required field '{field}' on runtime frame '{frame_name}' was removed or weakened.",
                            "Keep all required fields present on existing runtime frames.",
                        )
                for field in sorted(b_opt):
                    if field not in c_all:
                        _fail(
                            "BRIDGE_RUNTIME_FRAME_FIELD_REMOVED",
                            f"runtime_frames.{frame_name}.{field}",
                            f"Optional field '{field}' on runtime frame '{frame_name}' was removed or renamed.",
                            "Preserve existing optional runtime frame fields.",
                        )
                for field in sorted(c_req - b_req):
                    _fail(
                        "BRIDGE_RUNTIME_FRAME_REQUIRED_FIELD_ADDED",
                        f"runtime_frames.{frame_name}.{field}",
                        f"Field '{field}' was newly marked required on runtime frame '{frame_name}', "
                        "which breaks older peers that do not send it.",
                        "Add new runtime frame fields under fields.optional with backward-compatible defaults.",
                    )

    # 7. Envelope fields (skipped when comparing against historical schema_version 1 baselines)
    b_env = baseline.get("envelope_fields")
    if b_env is not None:
        c_env = current.get("envelope_fields")
        if c_env is None:
            _fail(
                "BRIDGE_ENVELOPE_FIELD_REMOVED",
                "envelope_fields",
                "The 'envelope_fields' contract section was removed.",
                "Do not downgrade or drop envelope_fields from the bridge wire contract.",
            )
        else:
            for dir_key in ("python_to_host", "host_to_python"):
                c_keys = set(c_env[dir_key])
                for key in b_env[dir_key]:
                    if key not in c_keys:
                        _fail(
                            "BRIDGE_ENVELOPE_FIELD_REMOVED",
                            f"envelope_fields.{dir_key}.{key}",
                            f"Cross-frame envelope key '{key}' was removed from {dir_key}.",
                            "Keep existing cross-frame envelope keys stable.",
                        )
            b_err_req = set(b_env["err_payload_fields"]["required"])
            b_err_opt = set(b_env["err_payload_fields"]["optional"])
            c_err_req = set(c_env["err_payload_fields"]["required"])
            c_err_opt = set(c_env["err_payload_fields"]["optional"])
            c_err_all = c_err_req | c_err_opt
            for key in sorted(b_err_req):
                if key not in c_err_req:
                    _fail(
                        "BRIDGE_ENVELOPE_FIELD_REMOVED",
                        f"envelope_fields.err_payload_fields.{key}",
                        f"Required error payload field '{key}' was removed or weakened.",
                        "Keep all required error payload fields present.",
                    )
            for key in sorted(b_err_opt):
                if key not in c_err_all:
                    _fail(
                        "BRIDGE_ENVELOPE_FIELD_REMOVED",
                        f"envelope_fields.err_payload_fields.{key}",
                        f"Optional error payload field '{key}' was removed or renamed.",
                        "Preserve existing optional error payload fields.",
                    )
            for key in sorted(c_err_req - b_err_req):
                _fail(
                    "BRIDGE_ENVELOPE_REQUIRED_FIELD_ADDED",
                    f"envelope_fields.err_payload_fields.{key}",
                    f"Error payload field '{key}' was newly marked required.",
                    "Add new error payload fields under err_payload_fields.optional instead.",
                )

    # 8. Typed exception fields (skipped when comparing against historical schema_version 1 baselines)
    b_exc = baseline.get("exception_fields")
    if b_exc is not None:
        c_exc = current.get("exception_fields")
        if c_exc is None:
            _fail(
                "BRIDGE_EXCEPTION_TYPE_REMOVED",
                "exception_fields",
                "The 'exception_fields' contract section was removed.",
                "Do not downgrade or drop exception_fields from the bridge wire contract.",
            )
        else:
            for exc_name, b_keys in sorted(b_exc.items()):
                c_keys = c_exc.get(exc_name)
                if c_keys is None:
                    _fail(
                        "BRIDGE_EXCEPTION_TYPE_REMOVED",
                        f"exception_fields.{exc_name}",
                        f"Typed exception '{exc_name}' was removed from exception_fields.",
                        "Preserve existing typed exception field serializers for Python plugins.",
                    )
                    continue
                c_key_set = set(c_keys)
                for key in b_keys:
                    if key not in c_key_set:
                        _fail(
                            "BRIDGE_EXCEPTION_FIELD_REMOVED",
                            f"exception_fields.{exc_name}.{key}",
                            f"Typed exception field '{key}' was removed or renamed on '{exc_name}'.",
                            "Keep existing snake_case exception field keys stable; add new keys additively.",
                        )

    return violations
