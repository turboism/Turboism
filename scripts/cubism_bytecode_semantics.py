#!/usr/bin/env python3
"""Bytecode semantic verifiers for reviewed Cubism Editor host JARs.

Verifies semantic invariants beyond structural class/member existence for:
1. ``CubismIdConverter`` To21/To30 dispatch targets in ``-editor-command-extended.json``.
2. Movie-track start/duration/bounds edits and anime scene fade-in/fade-out edits in
   ``-editor-swing-history.json``.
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

_ANIME_FADE_CLASS_ALIAS = (
    "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.class"
)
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
            return (
                {},
                [],
                f"unsupported constant pool tag {tag} in {owner_internal_name}",
            )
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


def _decode_method_instructions(
    code_bytes: bytes, cp: list[Any]
) -> list[tuple[int, Any]]:
    """Decode JVM bytecode into (opcode, resolved_operand) tuples."""

    def utf8(idx: int) -> str:
        """Return the UTF-8 string entry at constant-pool index ``idx``."""
        return cp[idx][1]

    def member_ref(idx: int) -> tuple[str, str, str]:
        """Resolve a Fieldref/Methodref/InterfaceMethodref constant-pool entry to (owner, name, desc)."""
        _, c_idx, nt_idx = cp[idx]
        _, n_idx, d_idx = cp[nt_idx]
        return utf8(cp[c_idx][1]), utf8(n_idx), utf8(d_idx)

    instructions: list[tuple[int, Any]] = []
    pc = 0
    end = len(code_bytes)
    while pc < end:
        op = code_bytes[pc]
        if op in (0xB2, 0xB4, 0xB5, 0xB6, 0xB7, 0xB8):
            (idx,) = struct.unpack_from(">H", code_bytes, pc + 1)
            instructions.append((op, member_ref(idx)))
            pc += 3
        elif op == 0xB9:  # invokeinterface
            (idx,) = struct.unpack_from(">H", code_bytes, pc + 1)
            instructions.append((op, member_ref(idx)))
            pc += 5
        elif op in (0x15, 0x19):  # iload <index>, aload <index>
            instructions.append((op, code_bytes[pc + 1]))
            pc += 2
        elif op == 0xC4:  # wide
            sub_op = code_bytes[pc + 1]
            instructions.append((op, sub_op))
            pc += 6 if sub_op == 0x84 else 4
        elif op == 0xC5:  # multianewarray
            instructions.append((op, None))
            pc += 4
        elif op == 0xAA:  # tableswitch
            pad = (4 - ((pc + 1) % 4)) % 4
            base = pc + 1 + pad
            _default, low, high = struct.unpack_from(">iii", code_bytes, base)
            instructions.append((op, None))
            pc = base + 12 + (high - low + 1) * 4
        elif op == 0xAB:  # lookupswitch
            pad = (4 - ((pc + 1) % 4)) % 4
            base = pc + 1 + pad
            _default, npairs = struct.unpack_from(">ii", code_bytes, base)
            instructions.append((op, None))
            pc = base + 8 + npairs * 8
        elif op in _JVM_OP_LENGTH_2:
            instructions.append((op, None))
            pc += 2
        elif op in _JVM_OP_LENGTH_3:
            instructions.append((op, None))
            pc += 3
        elif op in _JVM_OP_LENGTH_5:
            instructions.append((op, None))
            pc += 5
        else:
            instructions.append((op, None))
            pc += 1
    return instructions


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
        return (
            {},
            f"missing dispatch method {_ID_CONVERTER_DISPATCH_DESC} in {_ID_CONVERTER_OWNER}",
        )

    dispatches: dict[str, tuple[str, str, str]] = {}
    current_enum: str | None = None
    for op, operand in _decode_method_instructions(code_bytes, cp):
        if op == 0xB2 and isinstance(operand, tuple):  # getstatic
            c, n, _d = operand
            if (
                c.endswith("$CubismIdConvertTarget")
                and n in _ID_CONVERTER_ALIAS_BY_TARGET
            ):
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
        return [
            f"{filename}: CubismIdConverter semantic check failed on {version}: {error}"
        ]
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
            failures.append(
                f"{filename}: missing required selector {alias!r} on {version}"
            )
            continue
        declared = (
            sel.get("ownerInternalName"),
            sel.get("memberName"),
            sel.get("descriptor"),
        )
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
    """Validate that a field selector exists with the expected owner and descriptor."""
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
        failures.append(
            f"{filename}: selector {alias!r} on {version} has empty memberName"
        )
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


def _aload_slot(op: int, operand: Any) -> int | None:
    """Return local variable slot for aload/aload_0..3 instructions, or None."""
    if op == 0x2A:
        return 0
    if op == 0x2B:
        return 1
    if op == 0x2C:
        return 2
    if op == 0x2D:
        return 3
    if op == 0x19 and isinstance(operand, int):
        return operand
    return None


def _extract_reference_field_flow(
    code_bytes: bytes, cp: list[Any], owner_internal_name: str
) -> dict[str, Any]:
    """Extract reference/array field read/write and two-field invocation flows."""
    instrs = _decode_method_instructions(code_bytes, cp)
    aload_to_fields: dict[int, set[str]] = {}
    aload_getter_to_fields: dict[tuple[int, tuple[str, str, str]], set[str]] = {}
    field_getter_to_fields: dict[tuple[str, tuple[str, str, str]], set[str]] = {}
    getter_to_fields: dict[tuple[str, str, str], set[str]] = {}
    two_field_invokes: set[tuple[str, str, tuple[str, str, str]]] = set()
    ifnonnull_fields: set[str] = set()
    written_fields: set[str] = set()
    invokes: set[tuple[str, str, str]] = set()

    n = len(instrs)
    for idx, (op, operand) in enumerate(instrs):
        if op in (0xB6, 0xB7, 0xB8, 0xB9) and isinstance(operand, tuple):
            invokes.add(operand)
        if (
            op == 0xB5
            and isinstance(operand, tuple)
            and operand[0] == owner_internal_name
        ):
            written_fields.add(operand[1])
        if idx + 1 < n:
            next_op, next_operand = instrs[idx + 1]
            # aload <slot>; putfield owner.f
            slot = _aload_slot(op, operand)
            if (
                slot is not None
                and next_op == 0xB5
                and isinstance(next_operand, tuple)
                and next_operand[0] == owner_internal_name
            ):
                aload_to_fields.setdefault(slot, set()).add(next_operand[1])
            # getfield owner.f; ifnonnull
            if (
                op == 0xB4
                and isinstance(operand, tuple)
                and operand[0] == owner_internal_name
                and next_op == 0xC7
            ):
                ifnonnull_fields.add(operand[1])
            # invoke* getter; putfield owner.dst
            if (
                op in (0xB6, 0xB7, 0xB8, 0xB9)
                and isinstance(operand, tuple)
                and next_op == 0xB5
                and isinstance(next_operand, tuple)
                and next_operand[0] == owner_internal_name
            ):
                getter_to_fields.setdefault(operand, set()).add(next_operand[1])
                if idx >= 1:
                    prev_op, prev_operand = instrs[idx - 1]
                    prev_slot = _aload_slot(prev_op, prev_operand)
                    if prev_slot is not None:
                        aload_getter_to_fields.setdefault(
                            (prev_slot, operand), set()
                        ).add(next_operand[1])
                    elif (
                        prev_op == 0xB4
                        and isinstance(prev_operand, tuple)
                        and prev_operand[0] == owner_internal_name
                    ):
                        field_getter_to_fields.setdefault(
                            (prev_operand[1], operand), set()
                        ).add(next_operand[1])
        # aload_0; getfield owner.f1; aload_0; getfield owner.f2; invoke* method_ref
        if idx + 4 < n:
            op0, _ = instrs[idx]
            op1, opd1 = instrs[idx + 1]
            op2, _ = instrs[idx + 2]
            op3, opd3 = instrs[idx + 3]
            op4, opd4 = instrs[idx + 4]
            if (
                op0 == 0x2A
                and op1 == 0xB4
                and isinstance(opd1, tuple)
                and opd1[0] == owner_internal_name
                and op2 == 0x2A
                and op3 == 0xB4
                and isinstance(opd3, tuple)
                and opd3[0] == owner_internal_name
                and op4 in (0xB6, 0xB7, 0xB8, 0xB9)
                and isinstance(opd4, tuple)
            ):
                two_field_invokes.add((opd1[1], opd3[1], opd4))

    return {
        "aload_to_fields": aload_to_fields,
        "aload_getter_to_fields": aload_getter_to_fields,
        "field_getter_to_fields": field_getter_to_fields,
        "getter_to_fields": getter_to_fields,
        "two_field_invokes": two_field_invokes,
        "ifnonnull_fields": ifnonnull_fields,
        "written_fields": written_fields,
        "invokes": invokes,
    }


def _verify_legacy_ui_undo_semantics(
    filename: str,
    version: str,
    jar_index: Any,
    by_alias: dict[str, dict[str, Any]],
    failures: list[str],
) -> None:
    """Verify constructor/redo()/undo() polarity and lazy capture for 5 legacy-ui undo edits."""
    prefix = "cubism.editor-swing-history.domain.legacy-ui."

    def load_class(
        slug: str,
    ) -> tuple[str | None, dict[tuple[str, str], bytes], list[Any]]:
        cls_alias = f"{prefix}{slug}.class"
        cls_sel = by_alias.get(cls_alias)
        if cls_sel is None:
            failures.append(
                f"{filename}: missing required selector {cls_alias!r} on {version}"
            )
            return None, {}, []
        owner = cls_sel.get("ownerInternalName")
        if not isinstance(owner, str) or not owner:
            failures.append(
                f"{filename}: selector {cls_alias!r} has empty ownerInternalName on {version}"
            )
            return None, {}, []
        methods, cp, error = _parse_class_method_code(jar_index, owner)
        if error is not None:
            failures.append(
                f"{filename}: legacy-ui.{slug} semantic check failed on {version}: {error}"
            )
            return None, {}, []
        return owner, methods, cp

    # 1) jp/live2d/cubism/ui/A/g$g: target=a, before=b, after=c (lazy capture in undo())
    slug = "jp-live2d-cubism-ui-cap-a-g-g"
    owner, methods, cp = load_class(slug)
    if owner is not None:
        aff_desc = "Ljp/live2d/type_editor/a;"
        target_f = _require_field_selector(
            by_alias,
            f"{prefix}{slug}.slot-0.target",
            owner,
            aff_desc,
            filename,
            version,
            failures,
        )
        before_f = _require_field_selector(
            by_alias,
            f"{prefix}{slug}.slot-1.before",
            owner,
            aff_desc,
            filename,
            version,
            failures,
        )
        after_f = _require_field_selector(
            by_alias,
            f"{prefix}{slug}.slot-2.after",
            owner,
            aff_desc,
            filename,
            version,
            failures,
        )
        init_code = methods.get(
            ("<init>", "(Ljp/live2d/cubism/ui/A/g;Ljp/live2d/type_editor/a;)V")
        )
        redo_code = methods.get(("redo", "()V"))
        undo_code = methods.get(("undo", "()V"))
        if init_code is None or redo_code is None or undo_code is None:
            failures.append(
                f"{filename}: legacy-ui.{slug} ({owner}) on {version} missing <init>, redo(), or undo()"
            )
        elif target_f and before_f and after_f:
            clone_ref = ("jp/live2d/type_editor/a", "a", "()Ljp/live2d/type_editor/a;")
            set_tx_ref = (
                "jp/live2d/type_editor/a",
                "setTransform",
                "(Ljava/awt/geom/AffineTransform;)V",
            )
            init_flow = _extract_reference_field_flow(init_code, cp, owner)
            redo_flow = _extract_reference_field_flow(redo_code, cp, owner)
            undo_flow = _extract_reference_field_flow(undo_code, cp, owner)
            if target_f not in init_flow["aload_to_fields"].get(2, set()):
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} <init> does not store "
                    f"param slot 2 into target field {target_f!r}"
                )
            if before_f not in init_flow["aload_getter_to_fields"].get(
                (2, clone_ref), set()
            ):
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} <init> does not clone "
                    f"param slot 2 into before field {before_f!r}"
                )
            if after_f in init_flow["written_fields"]:
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} <init> unexpectedly writes "
                    f"lazy after field {after_f!r}"
                )
            if after_f not in undo_flow["ifnonnull_fields"] or after_f not in undo_flow[
                "field_getter_to_fields"
            ].get((target_f, clone_ref), set()):
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} undo() does not lazily "
                    f"capture target field {target_f!r} into after field {after_f!r}"
                )
            if (target_f, before_f, set_tx_ref) not in undo_flow["two_field_invokes"]:
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} undo() does not apply "
                    f"before field {before_f!r} onto target field {target_f!r}"
                )
            if before_f not in redo_flow["field_getter_to_fields"].get(
                (target_f, clone_ref), set()
            ):
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} redo() does not capture "
                    f"target field {target_f!r} into before field {before_f!r}"
                )
            if (target_f, after_f, set_tx_ref) not in redo_flow["two_field_invokes"]:
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} redo() does not apply "
                    f"after field {after_f!r} onto target field {target_f!r}"
                )

    # 2) jp/live2d/cubism/f/z: before=a, after=b, target=c
    slug = "jp-live2d-cubism-f-z"
    owner, methods, cp = load_class(slug)
    if owner is not None:
        model_desc = "Ljp/noids/model3Dp/Model;"
        before_f = _require_field_selector(
            by_alias,
            f"{prefix}{slug}.slot-0.before",
            owner,
            model_desc,
            filename,
            version,
            failures,
        )
        after_f = _require_field_selector(
            by_alias,
            f"{prefix}{slug}.slot-1.after",
            owner,
            model_desc,
            filename,
            version,
            failures,
        )
        target_f = _require_field_selector(
            by_alias,
            f"{prefix}{slug}.slot-2.target",
            owner,
            model_desc,
            filename,
            version,
            failures,
        )
        init_code = methods.get(
            (
                "<init>",
                "(Ljava/lang/String;Ljp/noids/model3Dp/Model;Ljp/noids/model3Dp/Model;)V",
            )
        )
        redo_code = methods.get(("redo", "()V"))
        undo_code = methods.get(("undo", "()V"))
        if init_code is None or redo_code is None or undo_code is None:
            failures.append(
                f"{filename}: legacy-ui.{slug} ({owner}) on {version} missing <init>, redo(), or undo()"
            )
        elif before_f and after_f and target_f:
            clone_ref = (
                "jp/noids/model3Dp/Model",
                "deepClone_sharedTexture",
                "()Ljp/noids/model3Dp/Model;",
            )
            init_ref = (
                "jp/noids/model3Dp/Model",
                "init_sharedTexture",
                "(Ljava/lang/Object;)V",
            )
            init_flow = _extract_reference_field_flow(init_code, cp, owner)
            redo_flow = _extract_reference_field_flow(redo_code, cp, owner)
            undo_flow = _extract_reference_field_flow(undo_code, cp, owner)
            if target_f not in init_flow["aload_to_fields"].get(2, set()):
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} <init> does not store "
                    f"param slot 2 into target field {target_f!r}"
                )
            if after_f not in init_flow["aload_to_fields"].get(3, set()):
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} <init> does not store "
                    f"param slot 3 into after field {after_f!r}"
                )
            if (owner, "redo", "()V") not in init_flow["invokes"]:
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} <init> does not invoke redo()"
                )
            if before_f not in redo_flow["field_getter_to_fields"].get(
                (target_f, clone_ref), set()
            ):
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} redo() does not clone "
                    f"target field {target_f!r} into before field {before_f!r}"
                )
            if (target_f, after_f, init_ref) not in redo_flow["two_field_invokes"]:
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} redo() does not apply "
                    f"after field {after_f!r} onto target field {target_f!r}"
                )
            if after_f not in undo_flow["field_getter_to_fields"].get(
                (target_f, clone_ref), set()
            ):
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} undo() does not clone "
                    f"target field {target_f!r} into after field {after_f!r}"
                )
            if (target_f, before_f, init_ref) not in undo_flow["two_field_invokes"]:
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} undo() does not apply "
                    f"before field {before_f!r} onto target field {target_f!r}"
                )

    # 3) jp/live2d/cubism/f/e: target=a, after=b, before=c
    slug = "jp-live2d-cubism-f-e"
    owner, methods, cp = load_class(slug)
    if owner is not None:
        base_creator_desc = "Ljp/noids/model3Dp/parts/base/creator/IBaseDataCreator;"
        base_id_desc = "Ljp/noids/model3Dp/IDa$BaseData;"
        target_f = _require_field_selector(
            by_alias,
            f"{prefix}{slug}.slot-0.target",
            owner,
            base_creator_desc,
            filename,
            version,
            failures,
        )
        after_f = _require_field_selector(
            by_alias,
            f"{prefix}{slug}.slot-1.after",
            owner,
            base_id_desc,
            filename,
            version,
            failures,
        )
        before_f = _require_field_selector(
            by_alias,
            f"{prefix}{slug}.slot-2.before",
            owner,
            base_id_desc,
            filename,
            version,
            failures,
        )
        init_code = methods.get(
            (
                "<init>",
                (
                    "(Ljp/noids/model3Dp/Model;Ljp/noids/model3Dp/parts/base/creator/IBaseDataCreator;"
                    "Ljp/noids/model3Dp/IDa$BaseData;Ljava/util/HashMap;Ljp/live2d/cubism/e/b;)V"
                ),
            )
        )
        redo_code = methods.get(("redo", "()V"))
        undo_code = methods.get(("undo", "()V"))
        if init_code is None or redo_code is None or undo_code is None:
            failures.append(
                f"{filename}: legacy-ui.{slug} ({owner}) on {version} missing <init>, redo(), or undo()"
            )
        elif target_f and after_f and before_f:
            get_target_ref = (
                "jp/noids/model3Dp/parts/base/creator/IBaseDataCreator",
                "getTargetBaseDataID",
                "()Ljp/noids/model3Dp/IDa$BaseData;",
            )
            apply_ref = (owner, "a", f"({base_id_desc}{base_id_desc})V")
            init_flow = _extract_reference_field_flow(init_code, cp, owner)
            redo_flow = _extract_reference_field_flow(redo_code, cp, owner)
            undo_flow = _extract_reference_field_flow(undo_code, cp, owner)
            if target_f not in init_flow["aload_to_fields"].get(2, set()):
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} <init> does not store "
                    f"param slot 2 into target field {target_f!r}"
                )
            if after_f not in init_flow["aload_to_fields"].get(3, set()):
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} <init> does not store "
                    f"param slot 3 into after field {after_f!r}"
                )
            if (owner, "redo", "()V") not in init_flow["invokes"]:
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} <init> does not invoke redo()"
                )
            if before_f not in redo_flow["getter_to_fields"].get(get_target_ref, set()):
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} redo() does not capture "
                    f"getTargetBaseDataID() into before field {before_f!r}"
                )
            if (before_f, after_f, apply_ref) not in redo_flow["two_field_invokes"]:
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} redo() does not invoke "
                    f"a({before_f!r}, {after_f!r})"
                )
            if (after_f, before_f, apply_ref) not in undo_flow["two_field_invokes"]:
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} undo() does not invoke "
                    f"a({after_f!r}, {before_f!r})"
                )

    # 4) jp/live2d/cubism/f/f: target=a, after=b, before=c
    slug = "jp-live2d-cubism-f-f"
    owner, methods, cp = load_class(slug)
    if owner is not None:
        draw_creator_desc = "Ljp/noids/model3Dp/parts/draw/creator/DrawDataCreator;"
        base_id_desc = "Ljp/noids/model3Dp/IDa$BaseData;"
        target_f = _require_field_selector(
            by_alias,
            f"{prefix}{slug}.slot-0.target",
            owner,
            draw_creator_desc,
            filename,
            version,
            failures,
        )
        after_f = _require_field_selector(
            by_alias,
            f"{prefix}{slug}.slot-1.after",
            owner,
            base_id_desc,
            filename,
            version,
            failures,
        )
        before_f = _require_field_selector(
            by_alias,
            f"{prefix}{slug}.slot-2.before",
            owner,
            base_id_desc,
            filename,
            version,
            failures,
        )
        init_code = methods.get(
            (
                "<init>",
                (
                    "(Ljp/noids/model3Dp/Model;Ljp/noids/model3Dp/parts/draw/creator/DrawDataCreator;"
                    "Ljp/noids/model3Dp/IDa$BaseData;Ljava/util/HashMap;Ljp/live2d/cubism/e/b;)V"
                ),
            )
        )
        redo_code = methods.get(("redo", "()V"))
        redo_helper_code = methods.get(("a", "()V"))
        undo_code = methods.get(("undo", "()V"))
        if (
            init_code is None
            or redo_code is None
            or redo_helper_code is None
            or undo_code is None
        ):
            failures.append(
                f"{filename}: legacy-ui.{slug} ({owner}) on {version} missing "
                "<init>, redo(), a()V, or undo()"
            )
        elif target_f and after_f and before_f:
            get_target_ref = (
                "jp/noids/model3Dp/parts/draw/creator/DrawDataCreator",
                "getTargetBaseDataID",
                "()Ljp/noids/model3Dp/IDa$BaseData;",
            )
            apply_ref = (owner, "a", f"({base_id_desc}{base_id_desc})V")
            init_flow = _extract_reference_field_flow(init_code, cp, owner)
            redo_flow = _extract_reference_field_flow(redo_code, cp, owner)
            helper_flow = _extract_reference_field_flow(redo_helper_code, cp, owner)
            undo_flow = _extract_reference_field_flow(undo_code, cp, owner)
            if target_f not in init_flow["aload_to_fields"].get(2, set()):
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} <init> does not store "
                    f"param slot 2 into target field {target_f!r}"
                )
            if after_f not in init_flow["aload_to_fields"].get(3, set()):
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} <init> does not store "
                    f"param slot 3 into after field {after_f!r}"
                )
            if (owner, "a", "()V") not in init_flow["invokes"]:
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} <init> does not invoke a()V"
                )
            if (owner, "a", "()V") not in redo_flow["invokes"]:
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} redo() does not invoke a()V"
                )
            if before_f not in helper_flow["field_getter_to_fields"].get(
                (target_f, get_target_ref), set()
            ):
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} a()V does not capture "
                    f"target field {target_f!r}.getTargetBaseDataID() into before field {before_f!r}"
                )
            if (before_f, after_f, apply_ref) not in helper_flow["two_field_invokes"]:
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} a()V does not invoke "
                    f"a({before_f!r}, {after_f!r})"
                )
            if after_f not in undo_flow["field_getter_to_fields"].get(
                (target_f, get_target_ref), set()
            ):
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} undo() does not capture "
                    f"target field {target_f!r}.getTargetBaseDataID() into after field {after_f!r}"
                )
            if (after_f, before_f, apply_ref) not in undo_flow["two_field_invokes"]:
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} undo() does not invoke "
                    f"a({after_f!r}, {before_f!r})"
                )

    # 5) jp/live2d/cubism/f/a: before=a, after=b
    slug = "jp-live2d-cubism-f-a"
    owner, methods, cp = load_class(slug)
    if owner is not None:
        before_f = _require_field_selector(
            by_alias,
            f"{prefix}{slug}.slot-0.before",
            owner,
            "[D",
            filename,
            version,
            failures,
        )
        after_f = _require_field_selector(
            by_alias,
            f"{prefix}{slug}.slot-1.after",
            owner,
            "[D",
            filename,
            version,
            failures,
        )
        init_code = methods.get(
            (
                "<init>",
                (
                    "(Ljp/noids/model3Dp/parts/b;[Ljp/noids/graphics/interpolate/IInterpolatable;"
                    "Ljp/noids/framework/ID$Param;[D[D)V"
                ),
            )
        )
        redo_code = methods.get(("redo", "()V"))
        undo_code = methods.get(("undo", "()V"))
        if init_code is None or redo_code is None or undo_code is None:
            failures.append(
                f"{filename}: legacy-ui.{slug} ({owner}) on {version} missing <init>, redo(), or undo()"
            )
        elif before_f and after_f:
            apply_ref = (owner, "a", "([D[D)V")
            init_flow = _extract_reference_field_flow(init_code, cp, owner)
            redo_flow = _extract_reference_field_flow(redo_code, cp, owner)
            undo_flow = _extract_reference_field_flow(undo_code, cp, owner)
            if before_f not in init_flow["aload_to_fields"].get(4, set()):
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} <init> does not store "
                    f"param slot 4 into before field {before_f!r}"
                )
            if after_f not in init_flow["aload_to_fields"].get(5, set()):
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} <init> does not store "
                    f"param slot 5 into after field {after_f!r}"
                )
            if (owner, "redo", "()V") not in init_flow["invokes"]:
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} <init> does not invoke redo()"
                )
            if (before_f, after_f, apply_ref) not in redo_flow["two_field_invokes"]:
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} redo() does not invoke "
                    f"a({before_f!r}, {after_f!r})"
                )
            if (after_f, before_f, apply_ref) not in undo_flow["two_field_invokes"]:
                failures.append(
                    f"{filename}: legacy-ui.{slug} ({owner}) on {version} undo() does not invoke "
                    f"a({after_f!r}, {before_f!r})"
                )


def verify_editor_swing_history_undo_semantics(
    filename: str, version: str, jar_index: Any, selectors: list[dict[str, Any]]
) -> list[str]:
    """Verify movie-track start/duration/bounds and anime fade undo bytecode matches selectors."""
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
            failures.append(
                f"{filename}: missing required selector {class_alias!r} on {version}"
            )
            return
        owner = cls_sel.get("ownerInternalName")
        if not isinstance(owner, str) or not owner:
            failures.append(
                f"{filename}: selector {class_alias!r} has empty ownerInternalName on {version}"
            )
            return
        methods, cp, error = _parse_class_method_code(jar_index, owner)
        if error is not None:
            failures.append(
                f"{filename}: {label} semantic check failed on {version}: {error}"
            )
            return
        init_code = methods.get(("<init>", f"(L{_IMV_TRACK_OWNER};)V"))
        redo_code = methods.get(("redo", "()V"))
        undo_code = methods.get(("undo", "()V"))
        if init_code is None or redo_code is None or undo_code is None:
            failures.append(
                f"{filename}: {label} ({owner}) on {version} missing <init>(IMvTrack), redo(), or undo()"
            )
            return
        init_getters, _, _, _ = _extract_getter_setter_field_bindings(
            init_code, cp, owner
        )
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
        check_track_edit(
            label, cls_alias, ((before_alias, after_alias, getter_name, setter_name),)
        )

    check_track_edit(
        "movie-track.bounds-edit", _BOUNDS_EDIT_CLASS_ALIAS, _BOUNDS_EDIT_FIELD_SPECS
    )

    # Verify anime scene fade-in/fade-out edit (jp/live2d/anime/ctrl/a/f)
    anime_cls_sel = by_alias.get(_ANIME_FADE_CLASS_ALIAS)
    if anime_cls_sel is None:
        failures.append(
            f"{filename}: missing required selector {_ANIME_FADE_CLASS_ALIAS!r} on {version}"
        )
        return failures
    anime_owner = anime_cls_sel.get("ownerInternalName")
    if not isinstance(anime_owner, str) or not anime_owner:
        failures.append(
            f"{filename}: selector {_ANIME_FADE_CLASS_ALIAS!r} has empty ownerInternalName on {version}"
        )
        return failures
    anime_methods, anime_cp, anime_error = _parse_class_method_code(
        jar_index, anime_owner
    )
    if anime_error is not None:
        failures.append(
            f"{filename}: anime.scene-fade semantic check failed on {version}: {anime_error}"
        )
        return failures
    anime_init = anime_methods.get(("<init>", "(Ljp/noids/movie/scene/MvScene;II)V"))
    anime_redo = anime_methods.get(("redo", "()V"))
    anime_undo = anime_methods.get(("undo", "()V"))
    if anime_init is None or anime_redo is None or anime_undo is None:
        failures.append(
            f"{filename}: anime.scene-fade ({anime_owner}) on {version} missing "
            "<init>(MvScene,int,int), redo(), or undo()"
        )
        return failures
    _, _, anime_init_iloads, anime_init_invokes = _extract_getter_setter_field_bindings(
        anime_init, anime_cp, anime_owner
    )
    anime_redo_getters, anime_redo_setters, _, _ = (
        _extract_getter_setter_field_bindings(anime_redo, anime_cp, anime_owner)
    )
    anime_undo_getters, anime_undo_setters, _, _ = (
        _extract_getter_setter_field_bindings(anime_undo, anime_cp, anime_owner)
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

    _verify_legacy_ui_undo_semantics(filename, version, jar_index, by_alias, failures)

    return failures
