"""Classfile and JAR parsing and structural selector verification."""

from __future__ import annotations

import struct
import zipfile
from pathlib import Path


def decode_mutf8(data: bytes) -> str:
    """Decode Java modified UTF-8 the way DataInputStream.readUTF does."""
    chars = []
    i = 0
    while i < len(data):
        b = data[i]
        if b < 0x80:
            chars.append(chr(b))
            i += 1
        elif b & 0xE0 == 0xC0:
            chars.append(chr(((b & 0x1F) << 6) | (data[i + 1] & 0x3F)))
            i += 2
        else:
            chars.append(
                chr(((b & 0x0F) << 12) | ((data[i + 1] & 0x3F) << 6) | (data[i + 2] & 0x3F))
            )
            i += 3
    text = "".join(chars)
    # Supplementary characters are encoded as surrogate pairs; recombine them so
    # name comparisons match readUTF behaviour.
    out = []
    i = 0
    while i < len(text):
        c = text[i]
        if (
            i + 1 < len(text)
            and 0xD800 <= ord(c) <= 0xDBFF
            and 0xDC00 <= ord(text[i + 1]) <= 0xDFFF
        ):
            out.append(chr(0x10000 + ((ord(c) - 0xD800) << 10) + (ord(text[i + 1]) - 0xDC00)))
            i += 2
        else:
            out.append(c)
            i += 1
    return "".join(out)


def parse_class(data: bytes):
    """Return (access, this_name, super_name, interfaces, fields, methods)."""
    if len(data) < 10 or data[:4] != b"\xca\xfe\xba\xbe":
        raise ValueError("bad magic")
    pos = 8
    (cp_count,) = struct.unpack_from(">H", data, pos)
    pos += 2
    utf8: list[str | None] = [None] * cp_count
    cls = [0] * cp_count
    i = 1
    while i < cp_count:
        tag = data[pos]
        pos += 1
        if tag == 1:
            (ln,) = struct.unpack_from(">H", data, pos)
            pos += 2
            utf8[i] = decode_mutf8(data[pos : pos + ln])
            pos += ln
        elif tag in (3, 4):
            pos += 4
        elif tag in (5, 6):
            pos += 8
            i += 1
        elif tag == 7:
            (cls[i],) = struct.unpack_from(">H", data, pos)
            pos += 2
        elif tag in (8, 16, 19, 20):
            pos += 2
        elif tag in (9, 10, 11, 12, 17, 18):
            pos += 4
        elif tag == 15:
            pos += 3
        else:
            raise ValueError(f"bad constant-pool tag {tag}")
        i += 1

    def cname(idx):
        """Handle cname for idx."""
        if idx <= 0 or idx >= cp_count:
            return None
        ni = cls[idx]
        return utf8[ni] if ni else None

    access, this_i, super_i = struct.unpack_from(">HHH", data, pos)
    pos += 6
    (iface_count,) = struct.unpack_from(">H", data, pos)
    pos += 2
    interfaces = []
    for _ in range(iface_count):
        (ci,) = struct.unpack_from(">H", data, pos)
        pos += 2
        interfaces.append(cname(ci))

    def members():
        """Handle members."""
        nonlocal pos
        (count,) = struct.unpack_from(">H", data, pos)
        pos += 2
        out = []
        for _ in range(count):
            a, n, d = struct.unpack_from(">HHH", data, pos)
            pos += 6
            (ac,) = struct.unpack_from(">H", data, pos)
            pos += 2
            for _ in range(ac):
                pos += 2
                (ln,) = struct.unpack_from(">I", data, pos)
                pos += 4 + ln
            out.append((utf8[n], utf8[d], a))
        return out

    fields = members()
    methods = members()
    return access, cname(this_i), cname(super_i), interfaces, fields, methods


_OPCODE_LENGTHS: dict[int, int] = {
    **{op: 1 for op in range(0x10)},
    0x10: 2,  # bipush
    0x11: 3,  # sipush
    0x12: 2,  # ldc
    0x13: 3,  # ldc_w
    0x14: 3,  # ldc2_w
    **{op: 2 for op in range(0x15, 0x1A)},  # iload..aload
    **{op: 1 for op in range(0x1A, 0x36)},
    **{op: 2 for op in range(0x36, 0x3B)},  # istore..astore
    **{op: 1 for op in range(0x3B, 0x84)},
    0x84: 3,  # iinc
    **{op: 1 for op in range(0x85, 0x99)},
    **{op: 3 for op in range(0x99, 0xA9)},  # if* / goto / jsr
    0xA9: 2,  # ret
    **{op: 1 for op in range(0xAC, 0xB2)},  # *return
    **{op: 3 for op in range(0xB2, 0xB9)},  # get*/put*/invoke*
    0xB9: 5,  # invokeinterface
    0xBA: 5,  # invokedynamic
    0xBB: 3,  # new
    0xBC: 2,  # newarray
    0xBD: 3,  # anewarray
    0xBE: 1,
    0xBF: 1,
    0xC0: 3,  # checkcast
    0xC1: 3,  # instanceof
    0xC2: 1,
    0xC3: 1,
    0xC5: 4,  # multianewarray
    0xC6: 3,  # ifnull
    0xC7: 3,  # ifnonnull
    0xC8: 5,  # goto_w
    0xC9: 5,  # jsr_w
}


def descriptor_param_slots(descriptor: str, is_static: bool) -> dict[int, int]:
    """Map JVM local-variable slot index -> 0-based parameter index."""
    if not descriptor.startswith("("):
        return {}
    end = descriptor.find(")")
    if end < 0:
        return {}
    params = descriptor[1:end]
    slot = 0 if is_static else 1
    param_index = 0
    mapping: dict[int, int] = {}
    i = 0
    while i < len(params):
        mapping[slot] = param_index
        c = params[i]
        if c in ("J", "D"):
            slot += 2
            i += 1
        elif c == "L":
            semi = params.index(";", i)
            slot += 1
            i = semi + 1
        elif c == "[":
            while i < len(params) and params[i] == "[":
                i += 1
            if i < len(params) and params[i] == "L":
                i = params.index(";", i) + 1
            else:
                i += 1
            slot += 1
        else:
            slot += 1
            i += 1
        param_index += 1
    return mapping


def _parse_generic_type_params(signature: str) -> list[str]:
    """Split the parameter list of a JVM method generic Signature."""
    if not signature:
        return []
    start = signature.find("(")
    if start < 0:
        return []
    i = start + 1
    params: list[str] = []
    while i < len(signature) and signature[i] != ")":
        t_start = i
        while i < len(signature) and signature[i] == "[":
            i += 1
        if i >= len(signature):
            break
        c = signature[i]
        if c in ("L", "T"):
            depth = 0
            i += 1
            while i < len(signature):
                ch = signature[i]
                if ch == "<":
                    depth += 1
                elif ch == ">":
                    depth -= 1
                elif ch == ";" and depth == 0:
                    i += 1
                    break
                i += 1
        else:
            i += 1
        params.append(signature[t_start:i])
    return params


def extract_generic_param_element_types(signature: str | None) -> dict[int, str]:
    """Extract {param_index: erased_element_internal_name} from a JVM method Signature."""
    if not signature:
        return {}
    result: dict[int, str] = {}
    for idx, param in enumerate(_parse_generic_type_params(signature)):
        lt = param.find("<")
        if lt < 0:
            continue
        inner = param[lt + 1 :]
        if inner.startswith(("+", "-")):
            inner = inner[1:]
        if not inner.startswith("L"):
            continue
        inner = inner[1:]
        end = len(inner)
        for sep in ("<", ";"):
            pos = inner.find(sep)
            if 0 <= pos < end:
                end = pos
        if end > 0:
            result[idx] = inner[:end]
    return result


def parse_class_contracts(data: bytes) -> dict:
    """Parse classfile constant pool, method Signatures, and Code bytecode for contract checks."""
    if len(data) < 10 or data[:4] != b"\xca\xfe\xba\xbe":
        raise ValueError("bad magic")
    pos = 8
    (cp_count,) = struct.unpack_from(">H", data, pos)
    pos += 2
    utf8: list[str | None] = [None] * cp_count
    cls: list[int] = [0] * cp_count
    nat: list[tuple[int, int] | None] = [None] * cp_count
    refs: list[tuple[int, int, int] | None] = [None] * cp_count
    i = 1
    while i < cp_count:
        tag = data[pos]
        pos += 1
        if tag == 1:
            (ln,) = struct.unpack_from(">H", data, pos)
            pos += 2
            utf8[i] = decode_mutf8(data[pos : pos + ln])
            pos += ln
        elif tag in (3, 4):
            pos += 4
        elif tag in (5, 6):
            pos += 8
            i += 1
        elif tag == 7:
            (cls[i],) = struct.unpack_from(">H", data, pos)
            pos += 2
        elif tag in (8, 16, 19, 20):
            pos += 2
        elif tag in (9, 10, 11):
            c_idx, nat_idx = struct.unpack_from(">HH", data, pos)
            refs[i] = (tag, c_idx, nat_idx)
            pos += 4
        elif tag == 12:
            n_idx, d_idx = struct.unpack_from(">HH", data, pos)
            nat[i] = (n_idx, d_idx)
            pos += 4
        elif tag in (17, 18):
            pos += 4
        elif tag == 15:
            pos += 3
        else:
            raise ValueError(f"bad constant-pool tag {tag}")
        i += 1

    def cname(idx: int) -> str | None:
        """Handle cname for idx."""
        if idx <= 0 or idx >= cp_count:
            return None
        ni = cls[idx]
        return utf8[ni] if ni else None

    def ref_info(idx: int) -> tuple[str | None, str | None, str | None]:
        """Handle ref info for idx."""
        ref = refs[idx] if 0 < idx < cp_count else None
        if ref is None:
            return None, None, None
        _tag, c_idx, nat_idx = ref
        owner = cname(c_idx)
        pair = nat[nat_idx] if 0 < nat_idx < cp_count else None
        if pair is None:
            return owner, None, None
        return owner, utf8[pair[0]], utf8[pair[1]]

    _access, this_i, _super_i = struct.unpack_from(">HHH", data, pos)
    pos += 6
    (iface_count,) = struct.unpack_from(">H", data, pos)
    pos += 2 + 2 * iface_count

    # Skip fields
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

    # Parse methods with Signature and Code attributes
    (method_count,) = struct.unpack_from(">H", data, pos)
    pos += 2
    methods: dict[tuple[str, str], dict] = {}
    for _ in range(method_count):
        m_access, n_idx, d_idx = struct.unpack_from(">HHH", data, pos)
        pos += 6
        m_name = utf8[n_idx] or ""
        m_desc = utf8[d_idx] or ""
        (ac,) = struct.unpack_from(">H", data, pos)
        pos += 2
        m_sig: str | None = None
        code_bytes: bytes | None = None
        for _ in range(ac):
            attr_name_idx, attr_len = struct.unpack_from(">HI", data, pos)
            pos += 6
            attr_name = utf8[attr_name_idx]
            attr_data = data[pos : pos + attr_len]
            pos += attr_len
            if attr_name == "Signature" and attr_len >= 2:
                (sig_idx,) = struct.unpack_from(">H", attr_data, 0)
                m_sig = utf8[sig_idx]
            elif attr_name == "Code" and attr_len >= 8:
                (code_len,) = struct.unpack_from(">I", attr_data, 4)
                code_bytes = attr_data[8 : 8 + code_len]

        invoked: list[tuple[int, str, str, str]] = []
        referenced_owners: set[str] = set()
        non_null_params: set[int] = set()
        table_switch_param_bounds: dict[int, list[int]] = {}
        if code_bytes is not None:
            is_static = bool(m_access & 0x0008)
            slot_to_param = descriptor_param_slots(m_desc, is_static)
            insns: list[tuple[int, int | None]] = []
            prev_iload_slot: int | None = None
            pc = 0
            code_len = len(code_bytes)
            while pc < code_len:
                op = code_bytes[pc]
                operand: int | None = None
                current_iload_slot: int | None = None
                if op in (0x1A, 0x1B, 0x1C, 0x1D):  # iload_0..iload_3
                    operand = op - 0x1A
                    current_iload_slot = operand
                    step = 1
                elif op == 0x15:  # iload
                    operand = code_bytes[pc + 1]
                    current_iload_slot = operand
                    step = 2
                elif op in (0x2A, 0x2B, 0x2C, 0x2D):  # aload_0..aload_3
                    operand = op - 0x2A
                    step = 1
                elif op == 0x19:  # aload
                    operand = code_bytes[pc + 1]
                    step = 2
                elif op in (0xB2, 0xB3, 0xB4, 0xB5, 0xB6, 0xB7, 0xB8, 0xB9):
                    (cp_idx,) = struct.unpack_from(">H", code_bytes, pc + 1)
                    operand = cp_idx
                    owner, name, desc = ref_info(cp_idx)
                    if owner:
                        referenced_owners.add(owner)
                    if op in (0xB6, 0xB7, 0xB8, 0xB9) and owner and name and desc:
                        invoked.append((op, owner, name, desc))
                    step = _OPCODE_LENGTHS[op]
                elif op in (0xBB, 0xBD, 0xC0, 0xC1, 0xC5):
                    (cp_idx,) = struct.unpack_from(">H", code_bytes, pc + 1)
                    owner = cname(cp_idx)
                    if owner:
                        referenced_owners.add(owner)
                    step = _OPCODE_LENGTHS[op]
                elif op == 0xAA:  # tableswitch
                    pad = (4 - ((pc + 1) % 4)) % 4
                    base = pc + 1 + pad
                    _default, low, high = struct.unpack_from(">iii", code_bytes, base)
                    if prev_iload_slot is not None and prev_iload_slot in slot_to_param:
                        table_switch_param_bounds[slot_to_param[prev_iload_slot]] = [low, high]
                    step = (base - pc) + 12 + (high - low + 1) * 4
                elif op == 0xAB:  # lookupswitch
                    pad = (4 - ((pc + 1) % 4)) % 4
                    base = pc + 1 + pad
                    _default, npairs = struct.unpack_from(">ii", code_bytes, base)
                    step = (base - pc) + 8 + npairs * 8
                elif op == 0xC4:  # wide
                    sub = code_bytes[pc + 1]
                    if sub == 0x19:
                        (operand,) = struct.unpack_from(">H", code_bytes, pc + 2)
                    elif sub == 0x15:
                        (operand,) = struct.unpack_from(">H", code_bytes, pc + 2)
                        current_iload_slot = operand
                    step = 6 if sub == 0x84 else 4
                else:
                    step = _OPCODE_LENGTHS.get(op, 1)
                insns.append((op, operand))
                prev_iload_slot = current_iload_slot
                pc += step

            # Detect aload <slot>; ldc/ldc_w <str>; invokestatic Intrinsics.checkNotNullParameter
            for idx, (op, operand) in enumerate(insns):
                if op != 0xB8 or operand is None:
                    continue
                owner, name, desc = ref_info(operand)
                if (
                    owner == "kotlin/jvm/internal/Intrinsics"
                    and name == "checkNotNullParameter"
                    and desc == "(Ljava/lang/Object;Ljava/lang/String;)V"
                    and idx >= 2
                ):
                    prev_op, _prev_val = insns[idx - 1]
                    load_op, load_slot = insns[idx - 2]
                    if (
                        prev_op in (0x12, 0x13)
                        and load_op in (0x19, 0x2A, 0x2B, 0x2C, 0x2D, 0xC4)
                        and load_slot in slot_to_param
                    ):
                        non_null_params.add(slot_to_param[load_slot])

        methods[(m_name, m_desc)] = {
            "access": m_access,
            "signature": m_sig,
            "invoked": invoked,
            "referencedOwners": referenced_owners,
            "nonNullParams": sorted(non_null_params),
            "tableSwitchParamBounds": table_switch_param_bounds,
        }

    return {
        "thisName": cname(this_i),
        "methods": methods,
    }


class JarIndex:
    """Class-metadata index over one jar, faithful to StaticSelectorVerifier."""

    def __init__(self, path: Path):
        self.path = path
        self.zf = zipfile.ZipFile(path)
        self.names = set(self.zf.namelist())
        self._cache: dict[str, object] = {}
        self._contract_cache: dict[str, dict | None] = {}

    def metadata(self, owner: str):
        """Handle metadata for owner."""
        if owner in self._cache:
            return self._cache[owner]
        entry = owner + ".class"
        if entry not in self.names:
            self._cache[owner] = None
            return None
        try:
            meta = parse_class(self.zf.read(entry))
        except Exception:
            meta = "invalid"
        if meta != "invalid" and meta[1] != owner:
            meta = "invalid"
        self._cache[owner] = meta
        return meta

    def contract_metadata(self, owner: str) -> dict | None:
        """Handle contract metadata for owner."""
        if owner in self._contract_cache:
            return self._contract_cache[owner]
        entry = owner + ".class"
        if entry not in self.names:
            self._contract_cache[owner] = None
            return None
        try:
            meta = parse_class_contracts(self.zf.read(entry))
        except (ValueError, IndexError, KeyError, struct.error, zipfile.BadZipFile):
            meta = None
        self._contract_cache[owner] = meta
        return meta


def verify_selector(jar: JarIndex, sel: dict) -> str:
    """Verify selector."""
    owner = sel["ownerInternalName"]
    kind = sel["kind"]
    meta = jar.metadata(owner)
    if meta is None:
        return "CLASS_MISSING"
    if meta == "invalid":
        return "INVALID_CLASS_FILE"
    access, _this, super_name, interfaces, fields, methods = meta
    req = sel.get("requiredAccessFlags", 0)
    forb = sel.get("forbiddenAccessFlags", 0)
    if kind == "class":
        return (
            "VERIFIED_STATIC"
            if (access & req) == req and (access & forb) == 0
            else "ACCESS_MISMATCH"
        )
    if kind == "inherits":
        ancestor = sel["memberName"]
        return (
            "VERIFIED_STATIC"
            if ancestor == super_name or ancestor in interfaces
            else "SUPERTYPE_MISMATCH"
        )
    pool = fields if kind == "field" else methods
    same_name = [m for m in pool if m[0] == sel["memberName"]]
    if not same_name:
        return "MEMBER_MISSING"
    same_desc = [m for m in same_name if m[1] == sel["descriptor"]]
    if not same_desc:
        return "DESCRIPTOR_MISMATCH"
    for _n, _d, a in same_desc:
        if (a & req) == req and (a & forb) == 0:
            return "VERIFIED_STATIC"
    return "ACCESS_MISMATCH"


def verified_aliases(jar: JarIndex, record: dict) -> set[str]:
    """Handle verified aliases for jar, record."""
    return {s["alias"] for s in record["selectors"] if verify_selector(jar, s) == "VERIFIED_STATIC"}
