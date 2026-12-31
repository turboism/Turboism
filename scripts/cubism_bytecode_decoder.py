#!/usr/bin/env python3
"""JVM classfile and bytecode decoding helpers for Cubism semantic verifiers."""

from __future__ import annotations

import struct
from typing import Any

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


def parse_class_method_code(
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


def decode_method_instructions_with_pc(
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
        elif op in (0x15, 0x19):  # iload <index>, aload <index>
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


def decode_method_instructions(code_bytes: bytes, cp: list[Any]) -> list[tuple[int, Any]]:
    """Decode JVM bytecode into (opcode, resolved_operand) tuples."""
    return [
        (op, operand) for _pc, op, operand in decode_method_instructions_with_pc(code_bytes, cp)
    ]


def extract_getter_setter_field_bindings(
    code_bytes: bytes, cp: list[Any], owner_internal_name: str
) -> tuple[
    dict[tuple[str, str, str], set[str]],
    dict[str, set[tuple[str, str, str]]],
    dict[int, set[str]],
    set[tuple[str, str, str]],
]:
    """Extract getter->putfield, getfield->setter, iload->putfield, and invoke calls."""
    instrs = decode_method_instructions(code_bytes, cp)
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


def require_field_selector(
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


def require_int_field_selector(
    by_alias: dict[str, dict[str, Any]],
    alias: str,
    expected_owner: str,
    filename: str,
    version: str,
    failures: list[str],
) -> str | None:
    """Validate that an integer field selector exists and belongs to expected_owner."""
    return require_field_selector(by_alias, alias, expected_owner, "I", filename, version, failures)


def extract_flag_branch_invokes(
    code_bytes: bytes,
    cp: list[Any],
    owner_internal_name: str,
    flag_field: str,
    methods: dict[tuple[str, str], bytes],
) -> tuple[set[tuple[str, str, str]], set[tuple[str, str, str]]] | None:
    """Extract invoked method refs on the true/false branches of ``getfield <flag_field>:Z``."""
    instrs = decode_method_instructions_with_pc(code_bytes, cp)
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
                        _, _, _, helper_invokes = extract_getter_setter_field_bindings(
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
