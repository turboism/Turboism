"""Java host frame emission and type-branch fact extraction for the Python bridge."""

from __future__ import annotations

import re
from pathlib import Path
from typing import Any

from sdk_api_compat_bridge_contract import (
    _HANDSHAKE_FRAME_TYPES,
    _JAVA_DESCMAP_GET_RE,
    _JAVA_EVENT_BUS_BRANCH_RE,
    _JAVA_FRAME_GET_RE,
    _JAVA_HANDLE_OVERLOAD_INTERNAL_RE,
    _JAVA_OUT_WRITE_KEY_RE,
    _JAVA_PREENCODED_KEY_RE,
    _JAVA_PUT_KEY_RE,
    _JAVA_PUT_TYPE_RE,
    _JAVA_RESPONSE_GET_RE,
    _JAVA_STRING_LITERAL_RE,
    _JAVA_TYPE_COMPARISON_METHODS,
    PYTHON_MSGPACK_CODEC_REL,
    _JavaToken,
    _decode_java_string,
    _find_matching_token,
    _split_top_level_args,
    _tokenize_java,
)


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
