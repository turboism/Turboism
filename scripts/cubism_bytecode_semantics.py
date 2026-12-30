#!/usr/bin/env python3
"""Bytecode semantic verifiers for reviewed Cubism Editor host JARs.

Verifies semantic invariants beyond structural class/member existence for:
1. ``CubismIdConverter`` To21/To30 dispatch targets in ``-editor-command-extended.json``.
2. Movie-track start/duration/bounds edits, anime scene fade-in/fade-out edits,
   Swing layer/track reorder edits, Morph Editor texture deletion (``morphEditor/a/a``),
   and point-shape add/remove edits (``view/event/aj$a``) in ``-editor-swing-history.json``.
"""

from __future__ import annotations

import struct
from typing import Any

_ID_CONVERTER_OWNER = "com/live2d/cubism/doc/model/io/IdConverter/CubismIdConverter"
_ID_CONVERTER_ENGINE_OWNER = "com/live2d/cubism/doc/model/io/IdConverter/d"
_ID_CONVERTER_DISPATCH_DESC = (
    "(Lcom/live2d/cubism/doc/model/io/IdConverter/"
    "CubismIdConverter$CubismIdConvertTarget;Ljava/lang/String;Z)Ljava/lang/String;"
)
_ID_CONVERTER_METHOD_DESC = "(Ljava/lang/String;Z)Ljava/lang/String;"
_ID_CONVERTER_ALIAS_BY_TARGET = {
    "To21": "cubism.editor-command.extended.id-converter.engine.convert-to-21",
    "To30": "cubism.editor-command.extended.id-converter.engine.convert-to-30",
}

_IMV_TRACK_OWNER = "jp/noids/movie/track/IMvTrack"
_MV_MOVIE_INFO_OWNER = "jp/noids/movie/core/MvMovieInfo"
_CONTAINER_LAYER_OWNER = "jp/noids/design/layer/core/ContainerLayer"
_LAYER_REF_OWNER = "jp/noids/design/layer/core/LayerRef"
_MV_TRACK_GROUP_OWNER = "jp/noids/movie/track/MvTrack_Group"

_SINGLE_INT_TRACK_UNDO_SPECS = (
    (
        "movie-track.start-edit",
        "cubism.editor-swing-history.movie-track.start-edit.class",
        "cubism.editor-swing-history.movie-track.start-edit.before",
        "cubism.editor-swing-history.movie-track.start-edit.after",
        "getStart",
        "setStart",
    ),
    (
        "movie-track.duration-edit",
        "cubism.editor-swing-history.movie-track.duration-edit.class",
        "cubism.editor-swing-history.movie-track.duration-edit.before",
        "cubism.editor-swing-history.movie-track.duration-edit.after",
        "getDuration",
        "setDuration",
    ),
)

_BOUNDS_EDIT_CLASS_ALIAS = "cubism.editor-swing-history.movie-track.bounds-edit.class"
_BOUNDS_EDIT_FIELD_SPECS = (
    (
        "cubism.editor-swing-history.movie-track.bounds-edit.before-start",
        "cubism.editor-swing-history.movie-track.bounds-edit.after-start",
        "getStart",
        "setStart",
    ),
    (
        "cubism.editor-swing-history.movie-track.bounds-edit.before-duration",
        "cubism.editor-swing-history.movie-track.bounds-edit.after-duration",
        "getDuration",
        "setDuration",
    ),
    (
        "cubism.editor-swing-history.movie-track.bounds-edit.before-offset",
        "cubism.editor-swing-history.movie-track.bounds-edit.after-offset",
        "getInternalOffset",
        "setInternalOffset",
    ),
)

_ANIME_FADE_CLASS_ALIAS = "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.class"
_ANIME_FADE_FIELD_SPECS = (
    (
        "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.before-fade-in-msec",
        "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.after-fade-in-msec",
        "getFadeInMSec",
        "setFadeInMSec",
        2,
    ),
    (
        "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.before-fade-out-msec",
        "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.after-fade-out-msec",
        "getFadeOutMSec",
        "setFadeOutMSec",
        3,
    ),
)

_TEXTURE_MANAGER_OWNER = "jp/live2d/cubism/ui/morphEditor/TextureManager"
_TEXTURE_IMAGE_DESC = "Ljp/live2d/cubism/ui/morphEditor/TextureImage;"
_MORPH_TEXTURE_REMOVE_CLASS_ALIAS = (
    "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-a.class"
)
_MORPH_TEXTURE_REMOVE_MANAGER_ALIAS = (
    "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-a.manager"
)
_MORPH_TEXTURE_REMOVE_TEXTURE_ALIAS = (
    "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-a.texture"
)
_MORPH_TEXTURE_REMOVE_INDEX_ALIAS = (
    "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-a.index"
)

_POINT_SHAPE_FILL_OWNER = "jp/noids/model3Dp/parts/draw/data/DDPointShapeFill"
_POINT_SHAPE_FILL_POINT_DESC = "Ljp/noids/model3Dp/parts/draw/data/DDPointShapeFill$a;"
_TYPE_EDITOR_POINT_DESC = "Ljp/live2d/type_editor/g;"
_POINT_SHAPE_INSERT_DESC = (
    f"({_TYPE_EDITOR_POINT_DESC}FZZ{_POINT_SHAPE_FILL_POINT_DESC}){_POINT_SHAPE_FILL_POINT_DESC}"
)
_POINT_SHAPE_DELETE_DESC = f"([{_POINT_SHAPE_FILL_POINT_DESC})Z"
_AJ_A_CLASS_ALIAS = (
    "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.class"
)
_AJ_A_TARGET_FILL_ALIAS = (
    "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.slot-0.target"
)
_AJ_A_TARGET_POINT_ALIAS = (
    "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.slot-1.target"
)
_AJ_A_ANCHOR_ALIAS = (
    "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.slot-2.count"
)
_AJ_A_COORD_ALIAS = (
    "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.slot-3.count"
)
_AJ_A_ADD_FLAG_ALIAS = (
    "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.slot-6.add-flag"
)

_REORDER_UNDO_SPECS = (
    (
        "atlas.layer-order-edit",
        "cubism.editor-swing-history.atlas.layer-order-edit.class",
        "cubism.editor-swing-history.atlas.layer-order-edit.before-index",
        "cubism.editor-swing-history.atlas.layer-order-edit.after-index",
        _CONTAINER_LAYER_OWNER,
        _LAYER_REF_OWNER,
        "removeChild",
        "(I)V",
        "addChildRef",
        f"(L{_LAYER_REF_OWNER};I)V",
    ),
    (
        "design-layer.reorder",
        "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-m-a.class",
        "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-m-a.before-index",
        "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-m-a.after-index",
        _CONTAINER_LAYER_OWNER,
        _LAYER_REF_OWNER,
        "removeChild",
        "(I)V",
        "addChildRef",
        f"(L{_LAYER_REF_OWNER};I)V",
    ),
    (
        "movie-editor.group-reorder",
        "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-p-a.class",
        "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-p-a.before-index",
        "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-p-a.after-index",
        _MV_TRACK_GROUP_OWNER,
        _IMV_TRACK_OWNER,
        "removeChild",
        "(I)V",
        "addChild",
        f"(L{_IMV_TRACK_OWNER};I)V",
    ),
)

_JVM_OP_LENGTH_2 = frozenset(
    {
        0x10,  # bipush
        0x12,  # ldc
        0x15,  # iload
        0x16,  # lload
        0x17,  # fload
        0x18,  # dload
        0x19,  # aload
        0x36,  # istore
        0x37,  # lstore
        0x38,  # fstore
        0x39,  # dstore
        0x3A,  # astore
        0xA9,  # ret
        0xBC,  # newarray
    }
)

_JVM_OP_LENGTH_3 = frozenset(
    {
        0x11,  # sipush
        0x13,  # ldc_w
        0x14,  # ldc2_w
        0x84,  # iinc
        0x99,  # ifeq
        0x9A,  # ifne
        0x9B,  # iflt
        0x9C,  # ifge
        0x9D,  # ifgt
        0x9E,  # ifle
        0x9F,  # if_icmpeq
        0xA0,  # if_icmpne
        0xA1,  # if_icmplt
        0xA2,  # if_icmpge
        0xA3,  # if_icmpgt
        0xA4,  # if_icmple
        0xA5,  # if_acmpeq
        0xA6,  # if_acmpne
        0xA7,  # goto
        0xA8,  # jsr
        0xB2,  # getstatic
        0xB3,  # putstatic
        0xB4,  # getfield
        0xB5,  # putfield
        0xB6,  # invokevirtual
        0xB7,  # invokespecial
        0xB8,  # invokestatic
        0xBB,  # new
        0xBD,  # anewarray
        0xC0,  # checkcast
        0xC1,  # instanceof
        0xC6,  # ifnull
        0xC7,  # ifnonnull
    }
)

_JVM_OP_LENGTH_5 = frozenset(
    {0xB9, 0xBA, 0xC8, 0xC9}
)  # invokeinterface, invokedynamic, goto_w, jsr_w


def _parse_class_method_code(
    jar_index: Any, owner_internal_name: str
) -> tuple[dict[tuple[str, str], bytes], list[Any], str | None]:
    """Parse constant pool and method Code bytes from a class inside jar_index."""
    entry = owner_internal_name + ".class"
    if entry not in jar_index.names:
        return {}, [], f"missing {entry}"
    data = jar_index.zf.read(entry)
    if len(data) < 10 or data[:4] != b"\xca\xfe\xba\xbe":
        return {}, [], f"invalid classfile header for {owner_internal_name}"
    pos = 8
    (cp_count,) = struct.unpack_from(">H", data, pos)
    pos += 2
    cp: list[Any] = [None] * cp_count
    i = 1
    while i < cp_count:
        tag = data[pos]
        pos += 1
        if tag == 1:
            (ln,) = struct.unpack_from(">H", data, pos)
            pos += 2
            cp[i] = ("utf8", data[pos : pos + ln].decode("utf-8", errors="replace"))
            pos += ln
        elif tag in (3, 4):
            pos += 4
        elif tag in (5, 6):
            pos += 8
            i += 1
        elif tag in (7, 8, 16, 19, 20):
            (idx,) = struct.unpack_from(">H", data, pos)
            cp[i] = (tag, idx)
            pos += 2
        elif tag in (9, 10, 11, 12, 17, 18):
            a, b = struct.unpack_from(">HH", data, pos)
            cp[i] = (tag, a, b)
            pos += 4
        elif tag == 15:
            pos += 3
        else:
            return {}, [], f"unsupported constant pool tag {tag} in {owner_internal_name}"
        i += 1

    def utf8(idx: int) -> str:
        """Return the UTF-8 string entry at constant-pool index ``idx``."""
        return cp[idx][1]

    pos += 6  # access, this, super
    (iface_count,) = struct.unpack_from(">H", data, pos)
    pos += 2 + iface_count * 2
    (field_count,) = struct.unpack_from(">H", data, pos)
    pos += 2
    for _ in range(field_count):
        pos += 6
        (ac,) = struct.unpack_from(">H", data, pos)
        pos += 2
        for _ in range(ac):
            pos += 2
            (ln,) = struct.unpack_from(">I", data, pos)
            pos += 4 + ln
    (method_count,) = struct.unpack_from(">H", data, pos)
    pos += 2
    methods: dict[tuple[str, str], bytes] = {}
    for _ in range(method_count):
        _, n_idx, d_idx = struct.unpack_from(">HHH", data, pos)
        pos += 6
        (ac,) = struct.unpack_from(">H", data, pos)
        pos += 2
        m_name = utf8(n_idx)
        m_desc = utf8(d_idx)
        for _ in range(ac):
            (an_idx,) = struct.unpack_from(">H", data, pos)
            pos += 2
            (ln,) = struct.unpack_from(">I", data, pos)
            pos += 4
            if utf8(an_idx) == "Code":
                (code_len,) = struct.unpack_from(">I", data, pos + 4)
                methods[(m_name, m_desc)] = data[pos + 8 : pos + 8 + code_len]
            pos += ln
    return methods, cp, None


def _decode_method_instructions_with_pc(
    code_bytes: bytes, cp: list[Any]
) -> list[tuple[int, int, Any]]:
    """Decode JVM bytecode into (pc, opcode, resolved_operand) tuples."""

    def utf8(idx: int) -> str:
        """Return the UTF-8 string entry at constant-pool index ``idx``."""
        return cp[idx][1]

    def member_ref(idx: int) -> tuple[str, str, str]:
        """Resolve a Fieldref/Methodref/InterfaceMethodref constant-pool entry to (owner, name, desc)."""
        _, c_idx, nt_idx = cp[idx]
        _, n_idx, d_idx = cp[nt_idx]
        return utf8(cp[c_idx][1]), utf8(n_idx), utf8(d_idx)

    instructions: list[tuple[int, int, Any]] = []
    pc = 0
    end = len(code_bytes)
    while pc < end:
        op = code_bytes[pc]
        if op in (0xB2, 0xB4, 0xB5, 0xB6, 0xB7, 0xB8):
            (idx,) = struct.unpack_from(">H", code_bytes, pc + 1)
            instructions.append((pc, op, member_ref(idx)))
            pc += 3
        elif op == 0xB9:  # invokeinterface
            (idx,) = struct.unpack_from(">H", code_bytes, pc + 1)
            instructions.append((pc, op, member_ref(idx)))
            pc += 5
        elif op in (0x99, 0x9A, 0xA7):  # ifeq, ifne, goto
            (offset,) = struct.unpack_from(">h", code_bytes, pc + 1)
            instructions.append((pc, op, pc + offset))
            pc += 3
        elif op == 0x15:  # iload <index>
            instructions.append((pc, op, code_bytes[pc + 1]))
            pc += 2
        elif op == 0xC4:  # wide
            sub_op = code_bytes[pc + 1]
            instructions.append((pc, op, sub_op))
            pc += 6 if sub_op == 0x84 else 4
        elif op == 0xC5:  # multianewarray
            instructions.append((pc, op, None))
            pc += 4
        elif op == 0xAA:  # tableswitch
            pad = (4 - ((pc + 1) % 4)) % 4
            base = pc + 1 + pad
            _default, low, high = struct.unpack_from(">iii", code_bytes, base)
            instructions.append((pc, op, None))
            pc = base + 12 + (high - low + 1) * 4
        elif op == 0xAB:  # lookupswitch
            pad = (4 - ((pc + 1) % 4)) % 4
            base = pc + 1 + pad
            _default, npairs = struct.unpack_from(">ii", code_bytes, base)
            instructions.append((pc, op, None))
            pc = base + 8 + npairs * 8
        elif op in _JVM_OP_LENGTH_2:
            instructions.append((pc, op, None))
            pc += 2
        elif op in _JVM_OP_LENGTH_3:
            instructions.append((pc, op, None))
            pc += 3
        elif op in _JVM_OP_LENGTH_5:
            instructions.append((pc, op, None))
            pc += 5
        else:
            instructions.append((pc, op, None))
            pc += 1
    return instructions


def _decode_method_instructions(code_bytes: bytes, cp: list[Any]) -> list[tuple[int, Any]]:
    """Decode JVM bytecode into (opcode, resolved_operand) tuples."""
    return [
        (op, operand) for _pc, op, operand in _decode_method_instructions_with_pc(code_bytes, cp)
    ]


def _extract_id_converter_dispatch_targets(
    jar_index: Any,
) -> tuple[dict[str, tuple[str, str, str]], str | None]:
    """Parse CubismIdConverter dispatch bytecode to map To21/To30 -> (owner, method, desc)."""
    methods, cp, error = _parse_class_method_code(jar_index, _ID_CONVERTER_OWNER)
    if error is not None:
        return {}, error
    code_bytes: bytes | None = None
    for (_m_name, m_desc), body in methods.items():
        if m_desc == _ID_CONVERTER_DISPATCH_DESC:
            code_bytes = body
            break
    if code_bytes is None:
        return {}, f"missing dispatch method {_ID_CONVERTER_DISPATCH_DESC} in {_ID_CONVERTER_OWNER}"

    dispatches: dict[str, tuple[str, str, str]] = {}
    current_enum: str | None = None
    for op, operand in _decode_method_instructions(code_bytes, cp):
        if op == 0xB2 and isinstance(operand, tuple):  # getstatic
            c, n, _d = operand
            if c.endswith("$CubismIdConvertTarget") and n in _ID_CONVERTER_ALIAS_BY_TARGET:
                current_enum = n
        elif op == 0xB6 and isinstance(operand, tuple):  # invokevirtual
            c, n, d = operand
            if (
                current_enum is not None
                and c == _ID_CONVERTER_ENGINE_OWNER
                and d == _ID_CONVERTER_METHOD_DESC
            ):
                dispatches[current_enum] = (c, n, d)
    return dispatches, None


def verify_id_converter_dispatch_semantics(
    filename: str, version: str, jar_index: Any, selectors: list[dict[str, Any]]
) -> list[str]:
    """Verify CubismIdConverter To21/To30 bytecode dispatch aligns with manifest selectors."""
    dispatches, error = _extract_id_converter_dispatch_targets(jar_index)
    if error is not None:
        return [f"{filename}: CubismIdConverter semantic check failed on {version}: {error}"]
    by_alias = {sel.get("alias"): sel for sel in selectors if isinstance(sel, dict)}
    failures: list[str] = []
    for target_enum, alias in _ID_CONVERTER_ALIAS_BY_TARGET.items():
        actual = dispatches.get(target_enum)
        if actual is None:
            failures.append(
                f"{filename}: CubismIdConverter on {version} did not dispatch {target_enum} to "
                f"{_ID_CONVERTER_ENGINE_OWNER}"
            )
            continue
        sel = by_alias.get(alias)
        if sel is None:
            failures.append(f"{filename}: missing required selector {alias!r} on {version}")
            continue
        declared = (sel.get("ownerInternalName"), sel.get("memberName"), sel.get("descriptor"))
        if declared != actual:
            failures.append(
                f"{filename}: selector {alias!r} on {version} declares {declared} but "
                f"CubismIdConverter.{target_enum} dispatches to {actual}"
            )
    return failures


def _extract_getter_setter_field_bindings(
    code_bytes: bytes, cp: list[Any], owner_internal_name: str
) -> tuple[
    dict[tuple[str, str, str], set[str]],
    dict[str, set[tuple[str, str, str]]],
    dict[int, set[str]],
    set[tuple[str, str, str]],
]:
    """Extract getter->putfield, getfield->setter, iload->putfield, and invoke calls."""
    instrs = _decode_method_instructions(code_bytes, cp)
    getter_to_fields: dict[tuple[str, str, str], set[str]] = {}
    field_to_setters: dict[str, set[tuple[str, str, str]]] = {}
    iload_to_fields: dict[int, set[str]] = {}
    invokes: set[tuple[str, str, str]] = set()
    for idx, (op, operand) in enumerate(instrs):
        if op in (0xB6, 0xB7, 0xB8, 0xB9) and isinstance(operand, tuple):
            invokes.add(operand)
        if idx + 1 >= len(instrs):
            continue
        next_op, next_operand = instrs[idx + 1]
        if (
            op in (0xB6, 0xB9)
            and isinstance(operand, tuple)
            and next_op == 0xB5
            and isinstance(next_operand, tuple)
            and next_operand[0] == owner_internal_name
            and next_operand[2] == "I"
        ):
            getter_to_fields.setdefault(operand, set()).add(next_operand[1])
        if (
            op == 0xB4
            and isinstance(operand, tuple)
            and operand[0] == owner_internal_name
            and operand[2] == "I"
            and next_op in (0xB6, 0xB9)
            and isinstance(next_operand, tuple)
        ):
            field_to_setters.setdefault(operand[1], set()).add(next_operand)
        if (
            next_op == 0xB5
            and isinstance(next_operand, tuple)
            and next_operand[0] == owner_internal_name
            and next_operand[2] == "I"
        ):
            slot: int | None = None
            if op == 0x1A:
                slot = 0
            elif op == 0x1B:
                slot = 1
            elif op == 0x1C:
                slot = 2
            elif op == 0x1D:
                slot = 3
            elif op == 0x15 and isinstance(operand, int):
                slot = operand
            if slot is not None:
                iload_to_fields.setdefault(slot, set()).add(next_operand[1])
    return getter_to_fields, field_to_setters, iload_to_fields, invokes


def _require_field_selector(
    by_alias: dict[str, dict[str, Any]],
    alias: str,
    expected_owner: str,
    expected_descriptor: str,
    filename: str,
    version: str,
    failures: list[str],
) -> str | None:
    """Validate that a field selector exists with expected_owner and expected_descriptor."""
    sel = by_alias.get(alias)
    if sel is None:
        failures.append(f"{filename}: missing required selector {alias!r} on {version}")
        return None
    if (
        sel.get("ownerInternalName") != expected_owner
        or sel.get("descriptor") != expected_descriptor
    ):
        failures.append(
            f"{filename}: selector {alias!r} on {version} declares "
            f"{sel.get('ownerInternalName')}.{sel.get('memberName')}:{sel.get('descriptor')}, "
            f"expected owner {expected_owner} with descriptor {expected_descriptor}"
        )
        return None
    member = sel.get("memberName")
    if not isinstance(member, str) or not member:
        failures.append(f"{filename}: selector {alias!r} on {version} has empty memberName")
        return None
    return member


def _require_int_field_selector(
    by_alias: dict[str, dict[str, Any]],
    alias: str,
    expected_owner: str,
    filename: str,
    version: str,
    failures: list[str],
) -> str | None:
    """Validate that an integer field selector exists and belongs to expected_owner."""
    return _require_field_selector(
        by_alias, alias, expected_owner, "I", filename, version, failures
    )


def _extract_flag_branch_invokes(
    code_bytes: bytes,
    cp: list[Any],
    owner_internal_name: str,
    flag_field: str,
    methods: dict[tuple[str, str], bytes],
) -> tuple[set[tuple[str, str, str]], set[tuple[str, str, str]]] | None:
    """Extract invoked method refs on the true/false branches of ``getfield <flag_field>:Z``."""
    instrs = _decode_method_instructions_with_pc(code_bytes, cp)
    flag_ref = (owner_internal_name, flag_field, "Z")

    def collect_invokes(start_pc: int, stop_pc: int | None) -> set[tuple[str, str, str]]:
        """Collect method calls from start_pc until stop_pc, goto, or return, inlining 1-hop owner helpers."""
        found: set[tuple[str, str, str]] = set()
        for pc, op, operand in instrs:
            if pc < start_pc:
                continue
            if stop_pc is not None and pc >= stop_pc:
                break
            if op in (0xA7, 0xB1):  # goto or return terminates branch
                break
            if op in (0xB6, 0xB7, 0xB8, 0xB9) and isinstance(operand, tuple):
                found.add(operand)
                if operand[0] == owner_internal_name and operand[2] == "()V":
                    helper_code = methods.get((operand[1], operand[2]))
                    if helper_code is not None:
                        _, _, _, helper_invokes = _extract_getter_setter_field_bindings(
                            helper_code, cp, owner_internal_name
                        )
                        found.update(helper_invokes)
        return found

    for idx in range(len(instrs) - 1):
        _pc, op, operand = instrs[idx]
        next_pc, next_op, next_operand = instrs[idx + 1]
        if (
            op == 0xB4
            and operand == flag_ref
            and next_op in (0x99, 0x9A)
            and isinstance(next_operand, int)
        ):
            fallthrough_pc = next_pc + 3
            jumped_pc = next_operand
            merge_pc: int | None = None
            for pc, b_op, b_operand in instrs:
                if fallthrough_pc <= pc < jumped_pc and b_op == 0xA7 and isinstance(b_operand, int):
                    merge_pc = b_operand
                    break
            fallthrough_invokes = collect_invokes(fallthrough_pc, jumped_pc)
            jumped_invokes = collect_invokes(jumped_pc, merge_pc)
            if next_op == 0x99:  # ifeq: jump when false, fallthrough when true
                return fallthrough_invokes, jumped_invokes
            return jumped_invokes, fallthrough_invokes
    return None


def _verify_anime_fade_edit_semantics(
    filename: str,
    version: str,
    jar_index: Any,
    by_alias: dict[str, dict[str, Any]],
    failures: list[str],
) -> None:
    """Verify anime scene fade-in/fade-out edit (jp/live2d/anime/ctrl/a/f)."""
    anime_cls_sel = by_alias.get(_ANIME_FADE_CLASS_ALIAS)
    if anime_cls_sel is None:
        failures.append(
            f"{filename}: missing required selector {_ANIME_FADE_CLASS_ALIAS!r} on {version}"
        )
        return
    anime_owner = anime_cls_sel.get("ownerInternalName")
    if not isinstance(anime_owner, str) or not anime_owner:
        failures.append(
            f"{filename}: selector {_ANIME_FADE_CLASS_ALIAS!r} has empty ownerInternalName on {version}"
        )
        return
    anime_methods, anime_cp, anime_error = _parse_class_method_code(jar_index, anime_owner)
    if anime_error is not None:
        failures.append(
            f"{filename}: anime.scene-fade semantic check failed on {version}: {anime_error}"
        )
        return
    anime_init = anime_methods.get(("<init>", "(Ljp/noids/movie/scene/MvScene;II)V"))
    anime_redo = anime_methods.get(("redo", "()V"))
    anime_undo = anime_methods.get(("undo", "()V"))
    if anime_init is None or anime_redo is None or anime_undo is None:
        failures.append(
            f"{filename}: anime.scene-fade ({anime_owner}) on {version} missing "
            "<init>(MvScene,int,int), redo(), or undo()"
        )
        return
    _, _, anime_init_iloads, anime_init_invokes = _extract_getter_setter_field_bindings(
        anime_init, anime_cp, anime_owner
    )
    anime_redo_getters, anime_redo_setters, _, _ = _extract_getter_setter_field_bindings(
        anime_redo, anime_cp, anime_owner
    )
    anime_undo_getters, anime_undo_setters, _, _ = _extract_getter_setter_field_bindings(
        anime_undo, anime_cp, anime_owner
    )
    if (anime_owner, "redo", "()V") not in anime_init_invokes:
        failures.append(
            f"{filename}: anime.scene-fade ({anime_owner}) on {version} <init> does not invoke redo()"
        )
    for (
        before_alias,
        after_alias,
        getter_name,
        setter_name,
        param_slot,
    ) in _ANIME_FADE_FIELD_SPECS:
        before_field = _require_int_field_selector(
            by_alias, before_alias, anime_owner, filename, version, failures
        )
        after_field = _require_int_field_selector(
            by_alias, after_alias, anime_owner, filename, version, failures
        )
        if before_field is None or after_field is None:
            continue
        getter_ref = (_MV_MOVIE_INFO_OWNER, getter_name, "()I")
        setter_ref = (_MV_MOVIE_INFO_OWNER, setter_name, "(I)V")
        if after_field not in anime_init_iloads.get(param_slot, set()):
            failures.append(
                f"{filename}: anime.scene-fade ({anime_owner}) on {version} <init> does not store "
                f"param slot {param_slot} into {after_alias!r} (field {after_field!r})"
            )
        if before_field not in anime_redo_getters.get(getter_ref, set()):
            failures.append(
                f"{filename}: anime.scene-fade ({anime_owner}) on {version} redo() does not store "
                f"MvMovieInfo.{getter_name}() into {before_alias!r} (field {before_field!r})"
            )
        if setter_ref not in anime_redo_setters.get(after_field, set()):
            failures.append(
                f"{filename}: anime.scene-fade ({anime_owner}) on {version} redo() does not pass "
                f"{after_alias!r} (field {after_field!r}) to MvMovieInfo.{setter_name}(I)"
            )
        if after_field not in anime_undo_getters.get(getter_ref, set()):
            failures.append(
                f"{filename}: anime.scene-fade ({anime_owner}) on {version} undo() does not store "
                f"MvMovieInfo.{getter_name}() into {after_alias!r} (field {after_field!r})"
            )
        if setter_ref not in anime_undo_setters.get(before_field, set()):
            failures.append(
                f"{filename}: anime.scene-fade ({anime_owner}) on {version} undo() does not pass "
                f"{before_alias!r} (field {before_field!r}) to MvMovieInfo.{setter_name}(I)"
            )


def _verify_reorder_edit_semantics(
    filename: str,
    version: str,
    jar_index: Any,
    by_alias: dict[str, dict[str, Any]],
    failures: list[str],
    spec: tuple[str, str, str, str, str, str, str, str, str, str],
) -> None:
    """Verify that a Swing reorder edit's <init>, redo(), and undo() bytecode matches its index selectors."""
    (
        label,
        class_alias,
        before_alias,
        after_alias,
        container_owner,
        item_owner,
        remove_name,
        remove_desc,
        add_name,
        add_desc,
    ) = spec
    cls_sel = by_alias.get(class_alias)
    if cls_sel is None:
        failures.append(f"{filename}: missing required selector {class_alias!r} on {version}")
        return
    owner = cls_sel.get("ownerInternalName")
    if not isinstance(owner, str) or not owner:
        failures.append(
            f"{filename}: selector {class_alias!r} has empty ownerInternalName on {version}"
        )
        return
    methods, cp, error = _parse_class_method_code(jar_index, owner)
    if error is not None:
        failures.append(f"{filename}: {label} semantic check failed on {version}: {error}")
        return
    outer_owner = owner.rsplit("$", 1)[0] if "$" in owner else owner
    expected_init_desc = f"(L{outer_owner};L{container_owner};L{item_owner};II)V"
    init_code = methods.get(("<init>", expected_init_desc))
    redo_code = methods.get(("redo", "()V"))
    undo_code = methods.get(("undo", "()V"))
    if init_code is None or redo_code is None or undo_code is None:
        failures.append(
            f"{filename}: {label} ({owner}) on {version} missing "
            f"<init>{expected_init_desc}, redo(), or undo()"
        )
        return
    _, _, init_iloads, _ = _extract_getter_setter_field_bindings(init_code, cp, owner)
    _, redo_setters, _, _ = _extract_getter_setter_field_bindings(redo_code, cp, owner)
    _, undo_setters, _, _ = _extract_getter_setter_field_bindings(undo_code, cp, owner)

    before_field = _require_int_field_selector(
        by_alias, before_alias, owner, filename, version, failures
    )
    after_field = _require_int_field_selector(
        by_alias, after_alias, owner, filename, version, failures
    )
    if before_field is None or after_field is None:
        return
    remove_ref = (container_owner, remove_name, remove_desc)
    add_ref = (container_owner, add_name, add_desc)
    if before_field not in init_iloads.get(4, set()):
        failures.append(
            f"{filename}: {label} ({owner}) on {version} <init> does not store "
            f"param slot 4 into {before_alias!r} (field {before_field!r})"
        )
    if after_field not in init_iloads.get(5, set()):
        failures.append(
            f"{filename}: {label} ({owner}) on {version} <init> does not store "
            f"param slot 5 into {after_alias!r} (field {after_field!r})"
        )
    if remove_ref not in redo_setters.get(before_field, set()):
        failures.append(
            f"{filename}: {label} ({owner}) on {version} redo() does not pass "
            f"{before_alias!r} (field {before_field!r}) to {container_owner}.{remove_name}{remove_desc}"
        )
    if add_ref not in redo_setters.get(after_field, set()):
        failures.append(
            f"{filename}: {label} ({owner}) on {version} redo() does not pass "
            f"{after_alias!r} (field {after_field!r}) to {container_owner}.{add_name}{add_desc}"
        )
    if remove_ref not in undo_setters.get(after_field, set()):
        failures.append(
            f"{filename}: {label} ({owner}) on {version} undo() does not pass "
            f"{after_alias!r} (field {after_field!r}) to {container_owner}.{remove_name}{remove_desc}"
        )
    if add_ref not in undo_setters.get(before_field, set()):
        failures.append(
            f"{filename}: {label} ({owner}) on {version} undo() does not pass "
            f"{before_alias!r} (field {before_field!r}) to {container_owner}.{add_name}{add_desc}"
        )


def _verify_morph_texture_remove_semantics(
    filename: str,
    version: str,
    jar_index: Any,
    by_alias: dict[str, dict[str, Any]],
    failures: list[str],
) -> None:
    """Verify Morph Editor texture deletion edit (jp/live2d/cubism/ui/morphEditor/a/a)."""
    cls_sel = by_alias.get(_MORPH_TEXTURE_REMOVE_CLASS_ALIAS)
    if cls_sel is None:
        failures.append(
            f"{filename}: missing required selector {_MORPH_TEXTURE_REMOVE_CLASS_ALIAS!r} on {version}"
        )
        return
    owner = cls_sel.get("ownerInternalName")
    if not isinstance(owner, str) or not owner:
        failures.append(
            f"{filename}: selector {_MORPH_TEXTURE_REMOVE_CLASS_ALIAS!r} has empty ownerInternalName on {version}"
        )
        return
    _require_field_selector(
        by_alias,
        _MORPH_TEXTURE_REMOVE_MANAGER_ALIAS,
        owner,
        f"L{_TEXTURE_MANAGER_OWNER};",
        filename,
        version,
        failures,
    )
    _require_field_selector(
        by_alias,
        _MORPH_TEXTURE_REMOVE_TEXTURE_ALIAS,
        owner,
        _TEXTURE_IMAGE_DESC,
        filename,
        version,
        failures,
    )
    index_field = _require_int_field_selector(
        by_alias, _MORPH_TEXTURE_REMOVE_INDEX_ALIAS, owner, filename, version, failures
    )
    if index_field is None:
        return
    methods, cp, error = _parse_class_method_code(jar_index, owner)
    if error is not None:
        failures.append(
            f"{filename}: morph-editor.texture-remove semantic check failed on {version}: {error}"
        )
        return
    redo_code = methods.get(("redo", "()V"))
    undo_code = methods.get(("undo", "()V"))
    if redo_code is None or undo_code is None:
        failures.append(
            f"{filename}: morph-editor.texture-remove ({owner}) on {version} missing redo() or undo()"
        )
        return
    redo_getters, _, _, redo_invokes = _extract_getter_setter_field_bindings(redo_code, cp, owner)
    _, undo_setters, _, undo_invokes = _extract_getter_setter_field_bindings(undo_code, cp, owner)
    get_no_ref = (_TEXTURE_MANAGER_OWNER, "getTextureImageNo", f"({_TEXTURE_IMAGE_DESC})I")
    delete_ref = (_TEXTURE_MANAGER_OWNER, "deleteTextureImage", f"({_TEXTURE_IMAGE_DESC})Z")
    insert_ref = (_TEXTURE_MANAGER_OWNER, "insertTextureImage", f"({_TEXTURE_IMAGE_DESC}I)I")
    if index_field not in redo_getters.get(get_no_ref, set()):
        failures.append(
            f"{filename}: morph-editor.texture-remove ({owner}) on {version} redo() does not store "
            f"TextureManager.getTextureImageNo() into {_MORPH_TEXTURE_REMOVE_INDEX_ALIAS!r} "
            f"(field {index_field!r})"
        )
    if delete_ref not in redo_invokes:
        failures.append(
            f"{filename}: morph-editor.texture-remove ({owner}) on {version} redo() does not call "
            "TextureManager.deleteTextureImage(TextureImage)"
        )
    if insert_ref in redo_invokes:
        failures.append(
            f"{filename}: morph-editor.texture-remove ({owner}) on {version} redo() unexpectedly calls "
            "TextureManager.insertTextureImage"
        )
    if insert_ref not in undo_setters.get(index_field, set()):
        failures.append(
            f"{filename}: morph-editor.texture-remove ({owner}) on {version} undo() does not pass "
            f"{_MORPH_TEXTURE_REMOVE_INDEX_ALIAS!r} (field {index_field!r}) to "
            "TextureManager.insertTextureImage(TextureImage, int)"
        )
    if delete_ref in undo_invokes:
        failures.append(
            f"{filename}: morph-editor.texture-remove ({owner}) on {version} undo() unexpectedly calls "
            "TextureManager.deleteTextureImage"
        )


def _verify_point_shape_add_remove_semantics(
    filename: str,
    version: str,
    jar_index: Any,
    by_alias: dict[str, dict[str, Any]],
    failures: list[str],
) -> None:
    """Verify point-shape add/remove dual-mode edit (jp/live2d/cubism/view/event/aj$a)."""
    cls_sel = by_alias.get(_AJ_A_CLASS_ALIAS)
    if cls_sel is None:
        failures.append(f"{filename}: missing required selector {_AJ_A_CLASS_ALIAS!r} on {version}")
        return
    owner = cls_sel.get("ownerInternalName")
    if not isinstance(owner, str) or not owner:
        failures.append(
            f"{filename}: selector {_AJ_A_CLASS_ALIAS!r} has empty ownerInternalName on {version}"
        )
        return
    _require_field_selector(
        by_alias,
        _AJ_A_TARGET_FILL_ALIAS,
        owner,
        f"L{_POINT_SHAPE_FILL_OWNER};",
        filename,
        version,
        failures,
    )
    _require_field_selector(
        by_alias,
        _AJ_A_TARGET_POINT_ALIAS,
        owner,
        _POINT_SHAPE_FILL_POINT_DESC,
        filename,
        version,
        failures,
    )
    _require_field_selector(
        by_alias,
        _AJ_A_ANCHOR_ALIAS,
        owner,
        _POINT_SHAPE_FILL_POINT_DESC,
        filename,
        version,
        failures,
    )
    _require_field_selector(
        by_alias,
        _AJ_A_COORD_ALIAS,
        owner,
        _TYPE_EDITOR_POINT_DESC,
        filename,
        version,
        failures,
    )
    add_flag_field = _require_field_selector(
        by_alias,
        _AJ_A_ADD_FLAG_ALIAS,
        owner,
        "Z",
        filename,
        version,
        failures,
    )
    if add_flag_field is None:
        return
    methods, cp, error = _parse_class_method_code(jar_index, owner)
    if error is not None:
        failures.append(f"{filename}: legacy-ui.aj$a semantic check failed on {version}: {error}")
        return
    redo_code = methods.get(("redo", "()V"))
    undo_code = methods.get(("undo", "()V"))
    if redo_code is None or undo_code is None:
        failures.append(
            f"{filename}: legacy-ui.aj$a ({owner}) on {version} missing redo() or undo()"
        )
        return
    insert_point_ref = (_POINT_SHAPE_FILL_OWNER, "insertNewPoint", _POINT_SHAPE_INSERT_DESC)
    delete_points_ref = (_POINT_SHAPE_FILL_OWNER, "deletePoints", _POINT_SHAPE_DELETE_DESC)

    redo_branches = _extract_flag_branch_invokes(redo_code, cp, owner, add_flag_field, methods)
    if redo_branches is None:
        failures.append(
            f"{filename}: legacy-ui.aj$a ({owner}) on {version} redo() does not branch on "
            f"{_AJ_A_ADD_FLAG_ALIAS!r} (field {add_flag_field!r})"
        )
    else:
        redo_true, redo_false = redo_branches
        if insert_point_ref not in redo_true or delete_points_ref in redo_true:
            failures.append(
                f"{filename}: legacy-ui.aj$a ({owner}) on {version} redo() true-branch for "
                f"{add_flag_field!r} must invoke DDPointShapeFill.insertNewPoint (not deletePoints)"
            )
        if delete_points_ref not in redo_false or insert_point_ref in redo_false:
            failures.append(
                f"{filename}: legacy-ui.aj$a ({owner}) on {version} redo() false-branch for "
                f"{add_flag_field!r} must invoke DDPointShapeFill.deletePoints (not insertNewPoint)"
            )

    undo_branches = _extract_flag_branch_invokes(undo_code, cp, owner, add_flag_field, methods)
    if undo_branches is None:
        failures.append(
            f"{filename}: legacy-ui.aj$a ({owner}) on {version} undo() does not branch on "
            f"{_AJ_A_ADD_FLAG_ALIAS!r} (field {add_flag_field!r})"
        )
    else:
        undo_true, undo_false = undo_branches
        if delete_points_ref not in undo_true or insert_point_ref in undo_true:
            failures.append(
                f"{filename}: legacy-ui.aj$a ({owner}) on {version} undo() true-branch for "
                f"{add_flag_field!r} must invoke DDPointShapeFill.deletePoints (not insertNewPoint)"
            )
        if insert_point_ref not in undo_false or delete_points_ref in undo_false:
            failures.append(
                f"{filename}: legacy-ui.aj$a ({owner}) on {version} undo() false-branch for "
                f"{add_flag_field!r} must invoke DDPointShapeFill.insertNewPoint (not deletePoints)"
            )


def verify_editor_swing_history_undo_semantics(
    filename: str, version: str, jar_index: Any, selectors: list[dict[str, Any]]
) -> list[str]:
    """Verify movie-track, anime fade, reorder, morph texture, and point-shape undo bytecode."""
    by_alias: dict[str, dict[str, Any]] = {
        alias: sel
        for sel in selectors
        if isinstance(sel, dict) and isinstance((alias := sel.get("alias")), str)
    }
    failures: list[str] = []

    def check_track_edit(
        label: str,
        class_alias: str,
        field_specs: tuple[tuple[str, str, str, str], ...],
    ) -> None:
        """Verify that a movie-track undo edit's <init>, redo(), and undo() bytecode matches its selectors."""
        cls_sel = by_alias.get(class_alias)
        if cls_sel is None:
            failures.append(f"{filename}: missing required selector {class_alias!r} on {version}")
            return
        owner = cls_sel.get("ownerInternalName")
        if not isinstance(owner, str) or not owner:
            failures.append(
                f"{filename}: selector {class_alias!r} has empty ownerInternalName on {version}"
            )
            return
        methods, cp, error = _parse_class_method_code(jar_index, owner)
        if error is not None:
            failures.append(f"{filename}: {label} semantic check failed on {version}: {error}")
            return
        init_code = methods.get(("<init>", f"(L{_IMV_TRACK_OWNER};)V"))
        redo_code = methods.get(("redo", "()V"))
        undo_code = methods.get(("undo", "()V"))
        if init_code is None or redo_code is None or undo_code is None:
            failures.append(
                f"{filename}: {label} ({owner}) on {version} missing <init>(IMvTrack), redo(), or undo()"
            )
            return
        init_getters, _, _, _ = _extract_getter_setter_field_bindings(init_code, cp, owner)
        redo_getters, redo_setters, _, _ = _extract_getter_setter_field_bindings(
            redo_code, cp, owner
        )
        undo_getters, undo_setters, _, _ = _extract_getter_setter_field_bindings(
            undo_code, cp, owner
        )

        for before_alias, after_alias, getter_name, setter_name in field_specs:
            before_field = _require_int_field_selector(
                by_alias, before_alias, owner, filename, version, failures
            )
            after_field = _require_int_field_selector(
                by_alias, after_alias, owner, filename, version, failures
            )
            if before_field is None or after_field is None:
                continue
            getter_ref = (_IMV_TRACK_OWNER, getter_name, "()I")
            setter_ref = (_IMV_TRACK_OWNER, setter_name, "(I)V")
            if before_field not in init_getters.get(getter_ref, set()):
                failures.append(
                    f"{filename}: {label} ({owner}) on {version} <init> does not store "
                    f"IMvTrack.{getter_name}() into {before_alias!r} (field {before_field!r})"
                )
            if before_field not in redo_getters.get(getter_ref, set()):
                failures.append(
                    f"{filename}: {label} ({owner}) on {version} redo() does not store "
                    f"IMvTrack.{getter_name}() into {before_alias!r} (field {before_field!r})"
                )
            if setter_ref not in redo_setters.get(after_field, set()):
                failures.append(
                    f"{filename}: {label} ({owner}) on {version} redo() does not pass "
                    f"{after_alias!r} (field {after_field!r}) to IMvTrack.{setter_name}(I)"
                )
            if after_field not in undo_getters.get(getter_ref, set()):
                failures.append(
                    f"{filename}: {label} ({owner}) on {version} undo() does not store "
                    f"IMvTrack.{getter_name}() into {after_alias!r} (field {after_field!r})"
                )
            if setter_ref not in undo_setters.get(before_field, set()):
                failures.append(
                    f"{filename}: {label} ({owner}) on {version} undo() does not pass "
                    f"{before_alias!r} (field {before_field!r}) to IMvTrack.{setter_name}(I)"
                )

    for (
        label,
        cls_alias,
        before_alias,
        after_alias,
        getter_name,
        setter_name,
    ) in _SINGLE_INT_TRACK_UNDO_SPECS:
        check_track_edit(label, cls_alias, ((before_alias, after_alias, getter_name, setter_name),))

    check_track_edit("movie-track.bounds-edit", _BOUNDS_EDIT_CLASS_ALIAS, _BOUNDS_EDIT_FIELD_SPECS)

    _verify_anime_fade_edit_semantics(filename, version, jar_index, by_alias, failures)
    for reorder_spec in _REORDER_UNDO_SPECS:
        _verify_reorder_edit_semantics(
            filename, version, jar_index, by_alias, failures, reorder_spec
        )
    _verify_morph_texture_remove_semantics(filename, version, jar_index, by_alias, failures)
    _verify_point_shape_add_remove_semantics(filename, version, jar_index, by_alias, failures)

    return failures
