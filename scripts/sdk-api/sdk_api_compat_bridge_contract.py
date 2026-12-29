"""Bridge wire contract schema parser, constants, and Java tokenizer helpers."""

from __future__ import annotations

import json
import re
from pathlib import Path
from typing import Any, NamedTuple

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
