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
from typing import Any, NamedTuple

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
PYTHON_MSGPACK_CODEC_REL = "runtime/src/main/java/dev/turboism/script/msgpack/MessagePackCodec.java"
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
    r"(?:\b(?:private|public|protected)\s+)?[A-Za-z_][\w$.<>]*\s+handleOverloadInternal\s*\("
)
_JAVA_ENCODE_EXCEPTION_FIELDS_RE = re.compile(
    r"(?:\b(?:private|public|protected)\s+)?Map<String,\s*Object>\s+encodeExceptionFields\s*\("
)
_JAVA_PUT_TYPE_RE = re.compile(r'\b([A-Za-z_]\w*)\.put\(\s*"t"\s*,\s*"([A-Z0-9_]+)"\s*\)')
_JAVA_PREENCODED_KEY_RE = re.compile(
    r'\bstatic\s+final\s+byte\[\]\s+(KEY_[A-Z0-9_]+)\s*=\s*preencodeFixStr\(\s*"([^"]+)"\s*\)\s*;'
)
_JAVA_OUT_WRITE_KEY_RE = re.compile(r"\bout\.writeBytes\(\s*(KEY_[A-Z0-9_]+)\s*\)")
_JAVA_FRAME_GET_RE = re.compile(r'\bframe\.get\(\s*"([^"]+)"\s*\)')
_JAVA_RESPONSE_GET_RE = re.compile(r'\bresponse\.get\(\s*"([^"]+)"\s*\)')
_JAVA_ERR_PUT_RE = re.compile(r'\berr\.put\(\s*"([^"]+)"')
_JAVA_FIELDS_PUT_RE = re.compile(r'\bfields\.put\(\s*"([^"]+)"')
_JAVA_TYPE_COMPARISON_METHODS = frozenset(
    {
        "equals",
        "equalsIgnoreCase",
        "startsWith",
        "endsWith",
        "contentEquals",
        "matches",
        "compareTo",
        "compareToIgnoreCase",
    }
)


class _JavaToken(NamedTuple):
    kind: str  # "IDENT" | "STRING" | "CHAR" | "NUMBER" | "PUNCT"
    value: str
    start: int
    end: int


def _decode_java_string(raw: str) -> str:
    """Decode common Java string escape sequences inside quotes."""
    out: list[str] = []
    i = 0
    n = len(raw)
    while i < n:
        ch = raw[i]
        if ch == "\\" and i + 1 < n:
            nxt = raw[i + 1]
            if nxt == "n":
                out.append("\n")
            elif nxt == "r":
                out.append("\r")
            elif nxt == "t":
                out.append("\t")
            elif nxt == '"':
                out.append('"')
            elif nxt == "\\":
                out.append("\\")
            else:
                out.append(nxt)
            i += 2
        else:
            out.append(ch)
            i += 1
    return "".join(out)


def _tokenize_java(source: str) -> list[_JavaToken]:
    """Tokenize Java source while skipping whitespace and line/block comments."""
    tokens: list[_JavaToken] = []
    i = 0
    n = len(source)
    while i < n:
        ch = source[i]
        if ch.isspace():
            i += 1
            continue
        nxt = source[i + 1] if i + 1 < n else ""
        if ch == "/" and nxt == "/":
            nl = source.find("\n", i + 2)
            i = n if nl < 0 else nl + 1
            continue
        if ch == "/" and nxt == "*":
            end = source.find("*/", i + 2)
            i = n if end < 0 else end + 2
            continue
        if ch == '"':
            start = i
            if source[i : i + 3] == '"""':
                i += 3
                end = source.find('"""', i)
                if end < 0:
                    tokens.append(_JavaToken("STRING", source[i:], start, n))
                    break
                tokens.append(_JavaToken("STRING", source[i:end], start, end + 3))
                i = end + 3
                continue
            i += 1
            buf_start = i
            escaped = False
            while i < n:
                c = source[i]
                if escaped:
                    escaped = False
                elif c == "\\":
                    escaped = True
                elif c == '"':
                    break
                i += 1
            val = _decode_java_string(source[buf_start:i])
            end_pos = i + 1 if i < n else n
            tokens.append(_JavaToken("STRING", val, start, end_pos))
            i = end_pos
            continue
        if ch == "'":
            start = i
            i += 1
            buf_start = i
            escaped = False
            while i < n:
                c = source[i]
                if escaped:
                    escaped = False
                elif c == "\\":
                    escaped = True
                elif c == "'":
                    break
                i += 1
            end_pos = i + 1 if i < n else n
            tokens.append(_JavaToken("CHAR", source[buf_start:i], start, end_pos))
            i = end_pos
            continue
        if ch.isalpha() or ch in {"_", "$"}:
            start = i
            i += 1
            while i < n and (source[i].isalnum() or source[i] in {"_", "$"}):
                i += 1
            tokens.append(_JavaToken("IDENT", source[start:i], start, i))
            continue
        if ch.isdigit():
            start = i
            i += 1
            while i < n and (source[i].isalnum() or source[i] in {"_", "."}):
                i += 1
            tokens.append(_JavaToken("NUMBER", source[start:i], start, i))
            continue
        two = source[i : i + 2]
        if two in {"==", "!=", "->", "&&", "||", "<=", ">="}:
            tokens.append(_JavaToken("PUNCT", two, i, i + 2))
            i += 2
            continue
        tokens.append(_JavaToken("PUNCT", ch, i, i + 1))
        i += 1
    return tokens


def _find_matching_token(
    tokens: list[_JavaToken], open_idx: int, open_ch: str, close_ch: str
) -> int:
    """Return index of the matching closing delimiter for ``tokens[open_idx]``, or ``-1``."""
    if open_idx < 0 or open_idx >= len(tokens):
        return -1
    if tokens[open_idx].kind != "PUNCT" or tokens[open_idx].value != open_ch:
        return -1
    depth = 0
    for idx in range(open_idx, len(tokens)):
        tok = tokens[idx]
        if tok.kind == "PUNCT":
            if tok.value == open_ch:
                depth += 1
            elif tok.value == close_ch:
                depth -= 1
                if depth == 0:
                    return idx
    return -1


def _split_top_level_args(tokens: list[_JavaToken]) -> list[list[_JavaToken]]:
    """Split a call's inner token list on top-level commas, respecting balanced delimiters."""
    if not tokens:
        return []
    args: list[list[_JavaToken]] = []
    cur: list[_JavaToken] = []
    paren = 0
    brace = 0
    bracket = 0
    for tok in tokens:
        if tok.kind == "PUNCT":
            if tok.value == "(":
                paren += 1
            elif tok.value == ")":
                paren = max(0, paren - 1)
            elif tok.value == "{":
                brace += 1
            elif tok.value == "}":
                brace = max(0, brace - 1)
            elif tok.value == "[":
                bracket += 1
            elif tok.value == "]":
                bracket = max(0, bracket - 1)
            elif tok.value == "," and paren == 0 and brace == 0 and bracket == 0:
                args.append(cur)
                cur = []
                continue
        cur.append(tok)
    args.append(cur)
    return args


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
            raw_legacy_recv = spec.get("legacy_receive_only", False)
            if not isinstance(raw_legacy_recv, bool):
                raise BridgeContractError(
                    f"runtime_frames.{frame_name}.legacy_receive_only must be a boolean."
                )
            sender_side = "python" if direction == "python_to_host" else "host"
            receiver_side = "host" if direction == "python_to_host" else "python"
            if sender_side not in sides:
                if not raw_legacy_recv:
                    raise BridgeContractError(
                        f"runtime_frames.{frame_name} omits sender side {sender_side!r} without "
                        "explicitly setting 'legacy_receive_only': true."
                    )
            elif raw_legacy_recv:
                raise BridgeContractError(
                    f"runtime_frames.{frame_name} sets 'legacy_receive_only': true while sender "
                    f"side {sender_side!r} is present in sides."
                )
            if raw_legacy_recv and receiver_side not in sides:
                raise BridgeContractError(
                    f"runtime_frames.{frame_name} sets 'legacy_receive_only': true without "
                    f"receiver side {receiver_side!r} in sides."
                )
            frame_entry: dict[str, Any] = {
                "direction": direction,
                "sides": sides,
                "fields": {"required": req_fields, "optional": opt_fields},
            }
            if raw_legacy_recv:
                frame_entry["legacy_receive_only"] = True
            parsed_frames[frame_name] = frame_entry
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
    "_plugin_cli_manifest.py",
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


def _parse_java_map_of_call(
    tokens: list[_JavaToken], open_paren_idx: int
) -> tuple[str | None, set[str], bool, str | None]:
    """Parse ``Map.of(...)`` tokens starting at ``(``.

    Returns ``(frame_type_or_none, literal_keys, has_t_key, error_reason)``.
    """
    close_paren_idx = _find_matching_token(tokens, open_paren_idx, "(", ")")
    if close_paren_idx < 0:
        return None, set(), False, "unbalanced Map.of("
    inner = tokens[open_paren_idx + 1 : close_paren_idx]
    if not inner:
        return None, set(), False, None
    args = _split_top_level_args(inner)
    if len(args) % 2 != 0:
        return None, set(), False, f"Map.of(...) has odd argument count ({len(args)})"
    keys: set[str] = set()
    frame_type: str | None = None
    has_t_key = False
    non_literal_key = False
    for idx in range(0, len(args), 2):
        key_toks = args[idx]
        val_toks = args[idx + 1]
        if len(key_toks) == 1 and key_toks[0].kind == "STRING":
            key = key_toks[0].value
            keys.add(key)
            if key == "t":
                has_t_key = True
                if len(val_toks) == 1 and val_toks[0].kind == "STRING":
                    frame_type = val_toks[0].value
                else:
                    return None, keys, True, "Map.of(...) has non-literal 't' frame type"
        else:
            non_literal_key = True
    if has_t_key and non_literal_key:
        return None, keys, True, "Map.of(...) with 't' contains non-literal key"
    return frame_type, keys, has_t_key, None


def _resolve_java_codec_source(codec_source: str | None) -> str | None:
    """Return ``codec_source`` or fall back to reading ``MessagePackCodec.java`` from the repo."""
    if codec_source is not None:
        return codec_source
    default_path = Path(__file__).resolve().parents[2] / PYTHON_MSGPACK_CODEC_REL
    if default_path.is_file():
        return default_path.read_text(encoding="utf-8")
    return None


def _extract_java_direct_response_fields(codec_source: str | None) -> tuple[set[str], set[str]]:
    """Extract ``(always_keys, all_keys)`` written by ``MessagePackCodec.writeResponseFrame``."""
    resolved = _resolve_java_codec_source(codec_source)
    if not resolved:
        return set(), set()
    key_table = {m.group(1): m.group(2) for m in _JAVA_PREENCODED_KEY_RE.finditer(resolved)}
    if not key_table:
        return set(), set()
    method_body = _slice_java_method_body(resolved, "public static void writeResponseFrame(")
    if not method_body:
        return set(), set()
    scan_block = method_body
    try_match = re.search(r"\btry\s*\{", method_body)
    if try_match:
        try_block, _ = _slice_java_brace_block(method_body, try_match.end() - 1)
        if len(try_block) >= 2 and try_block[0] == "{" and try_block[-1] == "}":
            scan_block = try_block[1:-1]
        else:
            scan_block = try_block

    depth = 0
    in_string = False
    in_char = False
    in_line_comment = False
    in_block_comment = False
    escape = False
    depths = [0] * len(scan_block)
    i = 0
    n = len(scan_block)
    while i < n:
        ch = scan_block[i]
        nxt = scan_block[i + 1] if i + 1 < n else ""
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
            i += 1
            continue
        if ch == "'":
            in_char = True
            i += 1
            continue
        if ch == "{":
            depth += 1
        elif ch == "}":
            depth = max(0, depth - 1)
        i += 1

    always_keys: set[str] = set()
    all_keys: set[str] = set()
    for match in _JAVA_OUT_WRITE_KEY_RE.finditer(scan_block):
        key = key_table.get(match.group(1))
        if key is None:
            continue
        all_keys.add(key)
        if depths[match.start()] == 0:
            always_keys.add(key)
    return always_keys, all_keys


def _extract_java_sent_frames(
    host_manager_source: str,
    codec_source: str | None = None,
) -> dict[str, Any]:
    """Extract Java-sent runtime frames and their keys from ``PythonHostManager.java``."""
    sent_sites: dict[str, list[tuple[set[str], set[str]]]] = {}
    unclassified_sends: list[str] = []
    classified_var_spans: list[tuple[str, int, int]] = []

    def _record(frame_type: str, always_keys: set[str], all_keys: set[str]) -> None:
        if frame_type in _HANDSHAKE_FRAME_TYPES:
            return
        sent_sites.setdefault(frame_type, []).append((set(always_keys), set(all_keys)))

    for match in _JAVA_PUT_TYPE_RE.finditer(host_manager_source):
        var_name = match.group(1)
        frame_type = match.group(2)
        brace_start = _find_enclosing_brace_start(host_manager_source, match.start())
        if brace_start < 0:
            continue
        block, block_end = _slice_java_brace_block(host_manager_source, brace_start)
        classified_var_spans.append((var_name, brace_start, block_end))
        if frame_type in _HANDSHAKE_FRAME_TYPES:
            continue
        always_k, all_k = _extract_java_puts_with_depth(block, var_name)
        if re.search(rf"\bsendLifecycleCall\([^,]+,\s*{re.escape(var_name)}\s*\)", block):
            always_k.add("id")
            all_k.add("id")
        _record(frame_type, always_k, all_k)

    def _is_var_classified_at(var_name: str, char_pos: int) -> bool:
        return any(
            v == var_name and start <= char_pos < end for v, start, end in classified_var_spans
        )

    # Locate sendLifecycleCall body span so its single forwarding worker.sendFrame(frame) is allowed
    lifecycle_sig = re.search(
        r"\bprivate\s+Map<\?,\s*\?>\s+sendLifecycleCall\s*\(", host_manager_source
    )
    lifecycle_span: tuple[int, int] = (-1, -1)
    if lifecycle_sig:
        lb_start = host_manager_source.find("{", lifecycle_sig.start())
        if lb_start >= 0:
            _, lb_end = _slice_java_brace_block(host_manager_source, lb_start)
            lifecycle_span = (lb_start, lb_end)

    tokens = _tokenize_java(host_manager_source)
    n_tok = len(tokens)
    parsed_map_of_opens: set[int] = set()

    # 1. Token-based extraction of all Map.of(...) calls containing "t" (independent of key order)
    for i in range(n_tok - 3):
        if (
            tokens[i].kind == "IDENT"
            and tokens[i].value == "Map"
            and tokens[i + 1].kind == "PUNCT"
            and tokens[i + 1].value == "."
            and tokens[i + 2].kind == "IDENT"
            and tokens[i + 2].value == "of"
            and tokens[i + 3].kind == "PUNCT"
            and tokens[i + 3].value == "("
        ):
            open_idx = i + 3
            parsed_map_of_opens.add(open_idx)
            ftype, keys, has_t, err = _parse_java_map_of_call(tokens, open_idx)
            if has_t:
                if err is not None or ftype is None:
                    unclassified_sends.append(
                        f"offset {tokens[i].start}: {err or 'unclassified Map.of'}"
                    )
                else:
                    _record(ftype, keys, keys)

    # 2. Fail-closed audit of all sendFrame(...) and sendLifecycleCall(...) call sites
    for i in range(n_tok - 1):
        tok = tokens[i]
        if tok.kind != "IDENT" or tok.value not in {"sendFrame", "sendLifecycleCall"}:
            continue
        if tokens[i + 1].kind != "PUNCT" or tokens[i + 1].value != "(":
            continue
        close_idx = _find_matching_token(tokens, i + 1, "(", ")")
        if close_idx < 0:
            unclassified_sends.append(f"offset {tok.start}: unbalanced {tok.value}(")
            continue
        # Skip method declarations: followed by '{' or 'throws'
        if close_idx + 1 < n_tok and (
            (tokens[close_idx + 1].kind == "PUNCT" and tokens[close_idx + 1].value == "{")
            or (tokens[close_idx + 1].kind == "IDENT" and tokens[close_idx + 1].value == "throws")
        ):
            continue

        args = _split_top_level_args(tokens[i + 2 : close_idx])
        if tok.value == "sendLifecycleCall":
            if len(args) != 2:
                unclassified_sends.append(
                    f"offset {tok.start}: sendLifecycleCall() expected 2 args, got {len(args)}"
                )
                continue
            frame_arg = args[1]
        else:
            if len(args) != 1:
                unclassified_sends.append(
                    f"offset {tok.start}: sendFrame() expected 1 arg, got {len(args)}"
                )
                continue
            frame_arg = args[0]

        if not frame_arg:
            unclassified_sends.append(f"offset {tok.start}: empty {tok.value}() argument")
            continue

        # Case A: Map.of(...)
        if (
            len(frame_arg) >= 4
            and frame_arg[0].kind == "IDENT"
            and frame_arg[0].value == "Map"
            and frame_arg[1].kind == "PUNCT"
            and frame_arg[1].value == "."
            and frame_arg[2].kind == "IDENT"
            and frame_arg[2].value == "of"
            and frame_arg[3].kind == "PUNCT"
            and frame_arg[3].value == "("
            and frame_arg[-1].kind == "PUNCT"
            and frame_arg[-1].value == ")"
            and _find_matching_token(frame_arg, 3, "(", ")") == len(frame_arg) - 1
        ):
            ftype, _keys, has_t, err = _parse_java_map_of_call(frame_arg, 3)
            if not has_t or err is not None or ftype is None:
                unclassified_sends.append(
                    f"offset {tok.start}: {tok.value}(Map.of(...)) cannot be statically classified "
                    f"({err or 'missing literal t'})"
                )
            continue

        # Case B: Single local map variable
        if len(frame_arg) == 1 and frame_arg[0].kind == "IDENT":
            var_name = frame_arg[0].value
            if _is_var_classified_at(var_name, tok.start):
                continue
            # Allow forwarding parameter `frame` inside sendLifecycleCall
            if (
                tok.value == "sendFrame"
                and var_name == "frame"
                and lifecycle_span[0] <= tok.start < lifecycle_span[1]
            ):
                continue
            unclassified_sends.append(
                f"offset {tok.start}: {tok.value}({var_name}) has no statically classified 't' put"
            )
            continue

        # Case C: Any other dynamic expression (Map.ofEntries, helper call, etc.)
        unclassified_sends.append(
            f"offset {tok.start}: {tok.value}(...) argument cannot be statically classified"
        )

    rpc_body = _slice_java_method_body(host_manager_source, "private void dispatchRpcCall(")
    if "sendResponseFrame(" in rpc_body:
        direct_always, direct_all = _extract_java_direct_response_fields(codec_source)
        if direct_all:
            _record("RES", direct_always, direct_all)

    sent_frames: dict[str, dict[str, list[str]]] = {}
    for frame_type, sites in sorted(sent_sites.items()):
        always_inter = set(sites[0][0])
        all_union: set[str] = set()
        for always_k, all_k in sites:
            always_inter &= always_k
            all_union |= all_k
        sent_frames[frame_type] = {"always": sorted(always_inter), "all": sorted(all_union)}
    return {"sent": sent_frames, "unclassified_sends": unclassified_sends}


def _extract_java_type_branches(
    method_body: str,
) -> tuple[dict[str, set[str]], list[str]]:
    """Extract frame types and per-branch ``frame.get(...)`` reads from a Java method body.

    Recognizes ``"X".equals(type)``, ``type.equals("X")``, ``Objects.equals("X", type)``,
    ``Objects.equals(type, "X")``, and ``switch (type)`` (both colon and arrow cases).
    Fails closed by returning diagnostics for any unclassified ``type`` comparison or case label.
    """
    received: dict[str, set[str]] = {}
    unclassified: list[str] = []
    tokens = _tokenize_java(method_body)
    n = len(tokens)
    classified_type_indices: set[int] = set()

    def _record_type(ftype: str, keys: set[str] | None = None) -> None:
        if ftype in _HANDSHAKE_FRAME_TYPES:
            return
        bucket = received.setdefault(ftype, {"t"})
        if keys:
            bucket.update(keys)

    def _extract_equals_in_range(start_idx: int, end_idx: int) -> list[str]:
        matched: list[str] = []
        j = start_idx
        while j < end_idx:
            # "X".equals(type)
            if (
                j + 5 < end_idx
                and tokens[j].kind == "STRING"
                and tokens[j + 1].kind == "PUNCT"
                and tokens[j + 1].value == "."
                and tokens[j + 2].kind == "IDENT"
                and tokens[j + 2].value == "equals"
                and tokens[j + 3].kind == "PUNCT"
                and tokens[j + 3].value == "("
                and tokens[j + 4].kind == "IDENT"
                and tokens[j + 4].value == "type"
                and tokens[j + 5].kind == "PUNCT"
                and tokens[j + 5].value == ")"
            ):
                classified_type_indices.add(j + 4)
                matched.append(tokens[j].value)
                j += 6
                continue
            # type.equals("X")
            if (
                j + 5 < end_idx
                and tokens[j].kind == "IDENT"
                and tokens[j].value == "type"
                and tokens[j + 1].kind == "PUNCT"
                and tokens[j + 1].value == "."
                and tokens[j + 2].kind == "IDENT"
                and tokens[j + 2].value == "equals"
                and tokens[j + 3].kind == "PUNCT"
                and tokens[j + 3].value == "("
                and tokens[j + 4].kind == "STRING"
                and tokens[j + 5].kind == "PUNCT"
                and tokens[j + 5].value == ")"
            ):
                classified_type_indices.add(j)
                matched.append(tokens[j + 4].value)
                j += 6
                continue
            # Objects.equals("X", type) or Objects.equals(type, "X")
            if (
                j + 7 < end_idx
                and tokens[j].kind == "IDENT"
                and tokens[j].value == "Objects"
                and tokens[j + 1].kind == "PUNCT"
                and tokens[j + 1].value == "."
                and tokens[j + 2].kind == "IDENT"
                and tokens[j + 2].value == "equals"
                and tokens[j + 3].kind == "PUNCT"
                and tokens[j + 3].value == "("
                and tokens[j + 5].kind == "PUNCT"
                and tokens[j + 5].value == ","
                and tokens[j + 7].kind == "PUNCT"
                and tokens[j + 7].value == ")"
            ):
                a, b = tokens[j + 4], tokens[j + 6]
                if a.kind == "STRING" and b.kind == "IDENT" and b.value == "type":
                    classified_type_indices.add(j + 6)
                    matched.append(a.value)
                    j += 8
                    continue
                if a.kind == "IDENT" and a.value == "type" and b.kind == "STRING":
                    classified_type_indices.add(j + 4)
                    matched.append(b.value)
                    j += 8
                    continue
            j += 1
        return matched

    # 1. Scan if (...) { ... } statements for type comparisons
    for i in range(n):
        tok = tokens[i]
        if (
            tok.kind == "IDENT"
            and tok.value == "if"
            and i + 1 < n
            and tokens[i + 1].kind == "PUNCT"
            and tokens[i + 1].value == "("
        ):
            cond_close = _find_matching_token(tokens, i + 1, "(", ")")
            if cond_close < 0:
                continue
            matched_types = _extract_equals_in_range(i + 2, cond_close)
            if not matched_types:
                continue
            body_keys: set[str] = set()
            if (
                cond_close + 1 < n
                and tokens[cond_close + 1].kind == "PUNCT"
                and tokens[cond_close + 1].value == "{"
            ):
                body_close = _find_matching_token(tokens, cond_close + 1, "{", "}")
                if body_close > cond_close + 1:
                    block_src = method_body[tokens[cond_close + 1].start : tokens[body_close].end]
                    if len(matched_types) == 1:
                        body_keys = set(_JAVA_FRAME_GET_RE.findall(block_src))
            for ftype in matched_types:
                keys_for_type = set(body_keys)
                if ftype == "DONE":
                    keys_for_type.discard("rel")  # piggybacked envelope key
                _record_type(ftype, keys_for_type)

    # 2. Scan switch (type) { ... } blocks
    for i in range(n - 4):
        if (
            tokens[i].kind == "IDENT"
            and tokens[i].value == "switch"
            and tokens[i + 1].kind == "PUNCT"
            and tokens[i + 1].value == "("
            and tokens[i + 2].kind == "IDENT"
            and tokens[i + 2].value == "type"
            and tokens[i + 3].kind == "PUNCT"
            and tokens[i + 3].value == ")"
            and tokens[i + 4].kind == "PUNCT"
            and tokens[i + 4].value == "{"
        ):
            classified_type_indices.add(i + 2)
            sw_close = _find_matching_token(tokens, i + 4, "{", "}")
            if sw_close < 0:
                unclassified.append(f"offset {tokens[i].start}: unbalanced switch (type)")
                continue
            # Walk switch body at brace depth 0 relative to switch block
            brace_depth = 0
            cur_labels: list[str] = []
            cur_body_start: int | None = None
            k = i + 5
            while k < sw_close:
                tk = tokens[k]
                if tk.kind == "PUNCT" and tk.value == "{":
                    brace_depth += 1
                    k += 1
                    continue
                if tk.kind == "PUNCT" and tk.value == "}":
                    brace_depth = max(0, brace_depth - 1)
                    k += 1
                    continue
                if brace_depth == 0 and tk.kind == "IDENT" and tk.value in {"case", "default"}:
                    if cur_labels and cur_body_start is not None:
                        seg = method_body[cur_body_start : tk.start]
                        seg_keys = set(_JAVA_FRAME_GET_RE.findall(seg))
                        for lbl in cur_labels:
                            keys_for_lbl = set(seg_keys)
                            if lbl == "DONE":
                                keys_for_lbl.discard("rel")
                            _record_type(lbl, keys_for_lbl)
                    if tk.value == "default":
                        cur_labels = []
                        # Advance past ':' or '->'
                        k += 1
                        while k < sw_close and not (
                            tokens[k].kind == "PUNCT" and tokens[k].value in {":", "->"}
                        ):
                            k += 1
                        k += 1
                        cur_body_start = tokens[k].start if k < sw_close else None
                        continue
                    # Parse case label(s) up to ':' or '->'
                    # If previous case had no body yet (fallthrough), keep accumulating labels
                    if (
                        cur_body_start is not None
                        and not method_body[cur_body_start : tk.start].strip()
                    ):
                        new_labels = list(cur_labels)
                    else:
                        new_labels = []
                    k += 1
                    label_toks: list[_JavaToken] = []
                    while k < sw_close and not (
                        tokens[k].kind == "PUNCT" and tokens[k].value in {":", "->"}
                    ):
                        label_toks.append(tokens[k])
                        k += 1
                    sep_tok = tokens[k] if k < sw_close else None
                    k += 1
                    for part in _split_top_level_args(label_toks):
                        if len(part) == 1 and part[0].kind == "STRING":
                            new_labels.append(part[0].value)
                            _record_type(part[0].value)
                        else:
                            unclassified.append(
                                f"offset {tk.start}: non-literal switch(type) case label"
                            )
                    cur_labels = new_labels
                    if sep_tok is not None and sep_tok.value == "->":
                        # Arrow case: either block { ... } or single statement ending in ';'
                        if k < sw_close and tokens[k].kind == "PUNCT" and tokens[k].value == "{":
                            arm_close = _find_matching_token(tokens, k, "{", "}")
                            if arm_close > k:
                                seg = method_body[tokens[k].start : tokens[arm_close].end]
                                seg_keys = set(_JAVA_FRAME_GET_RE.findall(seg))
                                for lbl in cur_labels:
                                    keys_for_lbl = set(seg_keys)
                                    if lbl == "DONE":
                                        keys_for_lbl.discard("rel")
                                    _record_type(lbl, keys_for_lbl)
                                k = arm_close + 1
                            cur_labels = []
                            cur_body_start = None
                            continue
                        stmt_start = tokens[k].start if k < sw_close else None
                        stmt_paren = 0
                        while k < sw_close:
                            if tokens[k].kind == "PUNCT" and tokens[k].value == "(":
                                stmt_paren += 1
                            elif tokens[k].kind == "PUNCT" and tokens[k].value == ")":
                                stmt_paren = max(0, stmt_paren - 1)
                            elif (
                                tokens[k].kind == "PUNCT"
                                and tokens[k].value == ";"
                                and stmt_paren == 0
                            ):
                                break
                            k += 1
                        if stmt_start is not None and k < sw_close:
                            seg = method_body[stmt_start : tokens[k].end]
                            seg_keys = set(_JAVA_FRAME_GET_RE.findall(seg))
                            for lbl in cur_labels:
                                keys_for_lbl = set(seg_keys)
                                if lbl == "DONE":
                                    keys_for_lbl.discard("rel")
                                _record_type(lbl, keys_for_lbl)
                            k += 1
                        cur_labels = []
                        cur_body_start = None
                        continue
                    cur_body_start = tokens[k].start if k < sw_close else None
                    continue
                k += 1
            if cur_labels and cur_body_start is not None:
                seg = method_body[cur_body_start : tokens[sw_close].start]
                seg_keys = set(_JAVA_FRAME_GET_RE.findall(seg))
                for lbl in cur_labels:
                    keys_for_lbl = set(seg_keys)
                    if lbl == "DONE":
                        keys_for_lbl.discard("rel")
                    _record_type(lbl, keys_for_lbl)

    # 3. Also classify any standalone equals calls outside if-conditions (e.g. helper boolean)
    _extract_equals_in_range(0, n)

    # 4. Fail-closed audit: every comparison/dispatch on `type` must be in classified_type_indices
    for i, tok in enumerate(tokens):
        if tok.kind != "IDENT" or tok.value != "type" or i in classified_type_indices:
            continue
        # type.<comparisonMethod>(...)
        if (
            i + 3 < n
            and tokens[i + 1].kind == "PUNCT"
            and tokens[i + 1].value == "."
            and tokens[i + 2].kind == "IDENT"
            and tokens[i + 2].value in _JAVA_TYPE_COMPARISON_METHODS
            and tokens[i + 3].kind == "PUNCT"
            and tokens[i + 3].value == "("
        ):
            unclassified.append(
                f"offset {tok.start}: unclassified type.{tokens[i + 2].value}(...) comparison"
            )
            continue
        # <expr>.<comparisonMethod>(type)
        if (
            i >= 3
            and tokens[i - 1].kind == "PUNCT"
            and tokens[i - 1].value == "("
            and tokens[i - 2].kind == "IDENT"
            and tokens[i - 2].value in _JAVA_TYPE_COMPARISON_METHODS
            and tokens[i - 3].kind == "PUNCT"
            and tokens[i - 3].value == "."
        ):
            unclassified.append(
                f"offset {tok.start}: unclassified .{tokens[i - 2].value}(type) comparison"
            )
            continue
        # Objects.equals(..., type) or Objects.equals(type, ...)
        if (
            i >= 4
            and tokens[i - 1].kind == "PUNCT"
            and tokens[i - 1].value in {"(", ","}
            and any(
                k >= 2
                and tokens[k - 2].kind == "IDENT"
                and tokens[k - 2].value == "Objects"
                and tokens[k - 1].kind == "PUNCT"
                and tokens[k - 1].value == "."
                and tokens[k].kind == "IDENT"
                and tokens[k].value == "equals"
                for k in range(max(0, i - 6), i)
            )
        ):
            unclassified.append(
                f"offset {tok.start}: unclassified Objects.equals comparison on type"
            )
            continue
        # type == <non-null> / <non-null> == type / type != <non-null>
        if (
            i + 2 < n
            and tokens[i + 1].kind == "PUNCT"
            and tokens[i + 1].value in {"==", "!="}
            and not (tokens[i + 2].kind == "IDENT" and tokens[i + 2].value == "null")
        ) or (
            i >= 2
            and tokens[i - 1].kind == "PUNCT"
            and tokens[i - 1].value in {"==", "!="}
            and not (tokens[i - 2].kind == "IDENT" and tokens[i - 2].value == "null")
        ):
            unclassified.append(f"offset {tok.start}: unclassified equality comparison on type")
            continue
        # switch (... type ...)
        if i >= 2 and tokens[i - 2].kind == "IDENT" and tokens[i - 2].value == "switch":
            unclassified.append(f"offset {tok.start}: unclassified switch on type")

    return received, unclassified


def _extract_java_received_frames(host_manager_source: str) -> dict[str, Any]:
    """Extract Java-received runtime frames and accessed keys from ``PythonHostManager.java``."""
    incoming_body = _slice_java_method_body(
        host_manager_source, "private void handleIncomingFrame("
    )
    received, unclassified_received = _extract_java_type_branches(incoming_body)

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
    rpc_branches, rpc_unclassified = _extract_java_type_branches(rpc_body)
    unclassified_received.extend(f"dispatchRpcCall: {msg}" for msg in rpc_unclassified)
    for ftype in ("INV", "OVL", "FUT_CANCEL", "STREAM_READ", "STREAM_CLOSE"):
        if ftype not in received:
            continue
        received[ftype].add("id")
        if ftype in rpc_branches:
            received[ftype] |= rpc_branches[ftype]

    if "TXB" in received:
        received["TXB"].add("id")
        if "TXB" in rpc_branches:
            received["TXB"] |= rpc_branches["TXB"]
        else:
            # TXB is handled in the final else block after STREAM_CLOSE
            sc_match = re.search(
                r'if\s*\(\s*(?:"STREAM_CLOSE"\.equals\(type\)|type\.equals\("STREAM_CLOSE"\))\s*\)\s*\{',
                rpc_body,
            )
            if sc_match:
                _, sc_end = _slice_java_brace_block(rpc_body, sc_match.end() - 1)
                else_match = re.search(r"\belse\s*\{", rpc_body[sc_end:])
                if else_match:
                    else_block, _ = _slice_java_brace_block(rpc_body, sc_end + else_match.end() - 1)
                    received["TXB"] |= set(_JAVA_FRAME_GET_RE.findall(else_block))

    return {
        "received": {k: sorted(v) for k, v in sorted(received.items())},
        "unclassified_received": unclassified_received,
    }


def _extract_java_envelope_fields(
    host_manager_source: str,
    codec_source: str | None = None,
) -> dict[str, Any]:
    """Extract cross-frame envelope keys read/written by ``PythonHostManager.java``."""
    py_to_host: set[str] = set()
    resolve_body = "\n".join(
        _slice_java_method_bodies(
            host_manager_source,
            re.compile(r"\bPythonSdkGatewaySession\s+resolveGatewaySession\s*\("),
        )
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
    if "sendResponseFrame(" in rpc_body:
        _, direct_resp_all = _extract_java_direct_response_fields(codec_source)
        host_to_py |= direct_resp_all - {"t", "id", "ok", "v"}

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


def extract_java_host_facts(
    host_manager_source: str,
    codec_source: str | None = None,
) -> dict[str, Any]:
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

    sent_info = _extract_java_sent_frames(host_manager_source, codec_source=codec_source)
    recv_info = _extract_java_received_frames(host_manager_source)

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
            "sent": sent_info["sent"],
            "received": recv_info["received"],
            "unclassified_sends": sent_info["unclassified_sends"],
            "unclassified_received": recv_info["unclassified_received"],
        },
        "envelope_fields": _extract_java_envelope_fields(
            host_manager_source, codec_source=codec_source
        ),
    }


def _slice_java_method_bodies(source: str, signature: str | re.Pattern[str]) -> list[str]:
    bodies: list[str] = []
    if isinstance(signature, re.Pattern):
        starts = [match.start() for match in signature.finditer(source)]
    else:
        starts = []
        pos = 0
        while True:
            idx = source.find(signature, pos)
            if idx < 0:
                break
            starts.append(idx)
            pos = idx + len(signature)
    for idx in starts:
        brace_start = source.find("{", idx)
        if brace_start < 0:
            continue
        block, _ = _slice_java_brace_block(source, brace_start)
        if block:
            bodies.append(block)
    return bodies


def _slice_java_method_body(source: str, signature: str | re.Pattern[str]) -> str:
    bodies = _slice_java_method_bodies(source, signature)
    return bodies[0] if bodies else ""


def _extract_java_exception_fields(gateway_source: str) -> tuple[dict[str, list[str]], list[str]]:
    """Extract typed exception ``snake_case`` field mappings from ``encodeExceptionFields``.

    Tokenizes ``encodeExceptionFields`` and fails closed by returning diagnostics if any
    ``instanceof``, ``fields.put(...)``, or ``else`` construct cannot be statically classified.
    """
    method_bodies = _slice_java_method_bodies(gateway_source, _JAVA_ENCODE_EXCEPTION_FIELDS_RE)
    if not method_bodies:
        return {}, ["encodeExceptionFields method body not found"]

    extracted: dict[str, set[str]] = {}
    unclassified: list[str] = []
    for method_body in method_bodies:
        body_extracted, body_unclassified = _extract_java_exception_fields_from_body(method_body)
        for exc_name, keys in body_extracted.items():
            extracted.setdefault(exc_name, set()).update(keys)
        unclassified.extend(body_unclassified)
    return {k: sorted(v) for k, v in sorted(extracted.items())}, unclassified


def _extract_java_exception_fields_from_body(
    method_body: str,
) -> tuple[dict[str, list[str]], list[str]]:

    tokens = _tokenize_java(method_body)
    n = len(tokens)
    extracted: dict[str, set[str]] = {}
    unclassified: list[str] = []
    classified_instanceof: set[int] = set()
    classified_fields_put: set[int] = set()
    classified_else: set[int] = set()

    def _match_instanceof_cond(cond_start: int, cond_end: int) -> tuple[str | None, int | None]:
        """Match ``failure instanceof <ClassName>`` or ``failure instanceof <ClassName> <var>``."""
        cond = tokens[cond_start:cond_end]
        if len(cond) in {3, 4}:
            if (
                cond[0].kind == "IDENT"
                and cond[0].value == "failure"
                and cond[1].kind == "IDENT"
                and cond[1].value == "instanceof"
                and cond[2].kind == "IDENT"
                and (len(cond) == 3 or cond[3].kind == "IDENT")
            ):
                return cond[2].value, cond_start + 1
        return None, None

    def _walk_scope(
        start_idx: int, end_idx: int, inherited_keys: set[str], current_exc: str | None
    ) -> None:
        direct_keys: set[str] = set()
        nested_blocks: list[tuple[int, int, str]] = []
        i = start_idx
        while i < end_idx:
            tok = tokens[i]
            # Handle try { ... } catch (...) { ... }
            if (
                tok.kind == "IDENT"
                and tok.value == "try"
                and i + 1 < end_idx
                and tokens[i + 1].kind == "PUNCT"
                and tokens[i + 1].value == "{"
            ):
                try_close = _find_matching_token(tokens, i + 1, "{", "}")
                if try_close > i + 1 and try_close <= end_idx:
                    _walk_scope(i + 2, try_close, inherited_keys, current_exc)
                    i = try_close + 1
                    continue

            # Handle fields.put("key", ...) directly in an exception scope
            if (
                current_exc is not None
                and i + 3 < end_idx
                and tok.kind == "IDENT"
                and tok.value == "fields"
                and tokens[i + 1].kind == "PUNCT"
                and tokens[i + 1].value == "."
                and tokens[i + 2].kind == "IDENT"
                and tokens[i + 2].value == "put"
                and tokens[i + 3].kind == "PUNCT"
                and tokens[i + 3].value == "("
            ):
                call_close = _find_matching_token(tokens, i + 3, "(", ")")
                if call_close > i + 3 and call_close <= end_idx:
                    args = _split_top_level_args(tokens[i + 4 : call_close])
                    if len(args) == 2 and len(args[0]) == 1 and args[0][0].kind == "STRING":
                        direct_keys.add(args[0][0].value)
                        classified_fields_put.add(i)
                    else:
                        unclassified.append(
                            f"offset {tok.start}: fields.put(...) has non-literal key in {current_exc}"
                        )
                    i = call_close + 1
                    continue

            # Handle if (...) { ... }
            if (
                tok.kind == "IDENT"
                and tok.value == "if"
                and i + 1 < end_idx
                and tokens[i + 1].kind == "PUNCT"
                and tokens[i + 1].value == "("
            ):
                cond_close = _find_matching_token(tokens, i + 1, "(", ")")
                if cond_close < 0 or cond_close >= end_idx:
                    i += 1
                    continue
                exc_name, inst_idx = _match_instanceof_cond(i + 2, cond_close)
                if exc_name is not None and inst_idx is not None:
                    # Must have a braced body '{ ... }'
                    if (
                        cond_close + 1 < end_idx
                        and tokens[cond_close + 1].kind == "PUNCT"
                        and tokens[cond_close + 1].value == "{"
                    ):
                        body_close = _find_matching_token(tokens, cond_close + 1, "{", "}")
                        if body_close > cond_close + 1 and body_close <= end_idx:
                            classified_instanceof.add(inst_idx)
                            nested_blocks.append((cond_close + 2, body_close, exc_name))
                            # Check for trailing else / else if
                            after = body_close + 1
                            if (
                                after < end_idx
                                and tokens[after].kind == "IDENT"
                                and tokens[after].value == "else"
                            ):
                                if (
                                    after + 2 < end_idx
                                    and tokens[after + 1].kind == "IDENT"
                                    and tokens[after + 1].value == "if"
                                    and tokens[after + 2].kind == "PUNCT"
                                    and tokens[after + 2].value == "("
                                ):
                                    next_cond_close = _find_matching_token(
                                        tokens, after + 2, "(", ")"
                                    )
                                    next_exc, _ = (
                                        _match_instanceof_cond(after + 3, next_cond_close)
                                        if next_cond_close > after + 2
                                        else (None, None)
                                    )
                                    if next_exc is not None:
                                        classified_else.add(after)
                                        i = after + 1
                                        continue
                                unclassified.append(
                                    f"offset {tokens[after].start}: unsupported 'else' branch in encodeExceptionFields"
                                )
                            i = body_close + 1
                            continue
                    # Unbraced instanceof branch -> fail closed
                    unclassified.append(
                        f"offset {tok.start}: unbraced instanceof branch for {exc_name}"
                    )
                    i = cond_close + 1
                    continue
                # Non-instanceof if (e.g. if (failure == null) { return Map.of(); }) -> skip body without classifying fields.put
                if (
                    cond_close + 1 < end_idx
                    and tokens[cond_close + 1].kind == "PUNCT"
                    and tokens[cond_close + 1].value == "{"
                ):
                    body_close = _find_matching_token(tokens, cond_close + 1, "{", "}")
                    if body_close > cond_close + 1 and body_close <= end_idx:
                        i = body_close + 1
                        continue
                i = cond_close + 1
                continue

            i += 1

        combined = inherited_keys | direct_keys
        if current_exc is not None:
            extracted.setdefault(current_exc, set()).update(combined)
        for sub_start, sub_end, sub_exc in nested_blocks:
            _walk_scope(sub_start, sub_end, combined, sub_exc)

    if n >= 2 and tokens[0].kind == "PUNCT" and tokens[0].value == "{":
        _walk_scope(1, n - 1, set(), None)

    # Fail-closed audit across the entire method body
    for idx, tok in enumerate(tokens):
        if tok.kind == "IDENT" and tok.value == "instanceof" and idx not in classified_instanceof:
            unclassified.append(
                f"offset {tok.start}: unclassified instanceof construct in encodeExceptionFields"
            )
        if tok.kind == "IDENT" and tok.value == "else" and idx not in classified_else:
            unclassified.append(
                f"offset {tok.start}: unclassified else branch in encodeExceptionFields"
            )
        if (
            idx + 3 < n
            and tok.kind == "IDENT"
            and tok.value == "fields"
            and tokens[idx + 1].kind == "PUNCT"
            and tokens[idx + 1].value == "."
            and tokens[idx + 2].kind == "IDENT"
            and tokens[idx + 2].value == "put"
            and tokens[idx + 3].kind == "PUNCT"
            and tokens[idx + 3].value == "("
            and idx not in classified_fields_put
        ):
            unclassified.append(
                f"offset {tok.start}: unclassified fields.put(...) in encodeExceptionFields"
            )

    return {k: sorted(v) for k, v in sorted(extracted.items())}, unclassified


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

    exception_fields, unclassified_exception_fields = _extract_java_exception_fields(gateway_source)
    return {
        "reserved_wire_tags": reserved_wire_tags,
        "event_bus_overloads": event_bus_overloads,
        "exception_fields": exception_fields,
        "unclassified_exception_fields": unclassified_exception_fields,
    }


def validate_bridge_wire_contract(
    contract: dict[str, Any],
    *,
    runtime_source: str | Sequence[str],
    host_manager_source: str,
    gateway_source: str,
    codec_source: str | None = None,
) -> list[CompatibilityViolation]:
    """Verify live Python and Java bridge sources match the committed bridge contract snapshot."""
    violations: list[CompatibilityViolation] = []
    py_facts = extract_python_bridge_facts(runtime_source)
    java_host_facts = extract_java_host_facts(host_manager_source, codec_source=codec_source)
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

        if py_rf.get("unclassified_sends"):
            _fail(
                "BRIDGE_RUNTIME_FRAMES_MISMATCH",
                "runtime_frames.python.sent.unclassified",
                "Python _runtime.py contains send_frame()/request() calls that cannot be statically "
                f"classified: {py_rf['unclassified_sends']}.",
                f"Construct sent frames statically with literal 't' keys in {PYTHON_RUNTIME_REL}.",
            )
        if java_rf.get("unclassified_sends"):
            _fail(
                "BRIDGE_RUNTIME_FRAMES_MISMATCH",
                "runtime_frames.java.sent.unclassified",
                "Java PythonHostManager contains sendFrame()/Map.of() calls that cannot be statically "
                f"classified: {java_rf['unclassified_sends']}.",
                f"Construct sent frames statically with literal 't' keys in {PYTHON_HOST_MANAGER_REL}.",
            )
        if java_rf.get("unclassified_received"):
            _fail(
                "BRIDGE_RUNTIME_FRAMES_MISMATCH",
                "runtime_frames.java.received.unclassified",
                "Java PythonHostManager contains frame type comparisons that cannot be statically "
                f"classified: {java_rf['unclassified_received']}.",
                f"Compare frame type against string literals in {PYTHON_HOST_MANAGER_REL}.",
            )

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
        unclassified_exc = java_gw_facts.get("unclassified_exception_fields") or []
        if unclassified_exc:
            _fail(
                "BRIDGE_EXCEPTION_FIELDS_MISMATCH",
                "exception_fields.unclassified",
                "Java encodeExceptionFields contains unsupported instanceof/else/fields.put "
                f"constructs: {unclassified_exc}.",
                f"Use braced 'if (failure instanceof ...)' blocks with literal fields.put(...) "
                f"keys in {PYTHON_GATEWAY_SESSION_REL}.",
            )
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

    # 0. Schema version cannot be downgraded
    b_schema = baseline["schema_version"]
    c_schema = current["schema_version"]
    if c_schema < b_schema:
        _fail(
            "BRIDGE_SCHEMA_VERSION_DOWNGRADED",
            "schema_version",
            f"Bridge wire contract schema_version was downgraded from {b_schema} to {c_schema}.",
            "Never downgrade schema_version; keep schema_version monotonically non-decreasing.",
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
