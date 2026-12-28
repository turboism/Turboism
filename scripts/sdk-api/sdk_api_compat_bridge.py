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
from collections.abc import Sequence
from pathlib import Path
from typing import Any

from sdk_api_compat_java import CompatibilityViolation

BRIDGE_CONTRACT_FORMAT = "turboism.python-bridge-wire-contract"
BRIDGE_CONTRACT_SCHEMA_VERSION = 1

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
    if data.get("schema_version") != BRIDGE_CONTRACT_SCHEMA_VERSION:
        raise BridgeContractError(
            f"Unsupported bridge wire contract schema_version: {data.get('schema_version')!r} "
            f"(expected {BRIDGE_CONTRACT_SCHEMA_VERSION})."
        )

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

    return {
        "format": BRIDGE_CONTRACT_FORMAT,
        "schema_version": BRIDGE_CONTRACT_SCHEMA_VERSION,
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


def load_python_runtime_sources(runtime_path: Path) -> list[str]:
    """Read ``_runtime.py`` and any sibling ``_runtime_*.py`` template submodules in deterministic order."""
    sources = [runtime_path.read_text(encoding="utf-8")]
    for sub_path in sorted(runtime_path.parent.glob("_runtime_*.py")):
        if sub_path.is_file():
            sources.append(sub_path.read_text(encoding="utf-8"))
    return sources


def extract_python_bridge_facts(runtime_source: str | Sequence[str]) -> dict[str, Any]:
    """Extract wire-protocol facts from ``scripts/python_sdk_template/_runtime*.py`` via AST."""
    sources = [runtime_source] if isinstance(runtime_source, str) else list(runtime_source)
    trees = [ast.parse(src) for src in sources]
    int_constants: dict[str, int] = {}
    str_constants: dict[str, str] = {}
    reserved_wire_tags: list[str] = []

    for tree in trees:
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

    for tree in trees:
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


def extract_java_gateway_facts(gateway_source: str) -> dict[str, Any]:
    """Extract wire tags and synthetic EventBus overloads from ``PythonSdkGatewaySession.java``."""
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
    }


def validate_bridge_wire_contract(
    contract: dict[str, Any],
    *,
    runtime_source: str | Sequence[str],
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

    return violations
