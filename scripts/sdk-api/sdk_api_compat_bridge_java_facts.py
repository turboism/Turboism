"""Java host and gateway bridge fact extractors (envelopes, received frames, exceptions)."""

from __future__ import annotations

import re
from typing import Any

from sdk_api_compat_bridge_contract import (
    _JAVA_ARGS_LEN_RE,
    _JAVA_DESCMAP_GET_RE,
    _JAVA_ENCODE_EXCEPTION_FIELDS_RE,
    _JAVA_ERR_PUT_RE,
    _JAVA_EVENT_BUS_BRANCH_RE,
    _JAVA_FIELDS_PUT_RE,
    _JAVA_FRAME_GET_RE,
    _JAVA_HANDLE_OVERLOAD_INTERNAL_RE,
    _JAVA_HOST_CAPABILITIES_RE,
    _JAVA_INT_CONST_RE,
    _JAVA_PUT_KEY_RE,
    _JAVA_RESERVED_TAGS_RE,
    _JAVA_RESPONSE_GET_RE,
    _JAVA_STRING_CONST_RE,
    _JAVA_STRING_LITERAL_RE,
    _find_matching_token,
    _split_top_level_args,
    _tokenize_java,
)
from sdk_api_compat_bridge_java_frames import (
    _extract_java_direct_response_fields,
    _extract_java_puts_with_depth,
    _extract_java_sent_frames,
    _extract_java_type_branches,
    _parse_java_map_of_call,
    _resolve_java_codec_source,
    _slice_java_brace_block,
    _slice_java_method_bodies,
    _slice_java_method_body,
)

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
