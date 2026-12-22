#!/usr/bin/env python3
"""Generate the static Java SDK dispatch table and Pythonic ``turboism`` SDK + ``.pyi`` stubs.

Single source of truth: the compiled ``:sdk`` classes (``dev.turboism.sdk.**``), parsed directly from
bytecode using ``scripts/sdk-api`` without runtime reflection.

Boundaries enforced at generation time:
- Only globally ``public`` types under ``dev.turboism.sdk.**`` are admitted.
- Raw JDK Swing/AWT/OpenGL window types under ``dev.turboism.sdk.ui.window.**`` (and any member
  whose descriptor exposes ``javax.swing.*`` or ``java.awt.*``) are excluded by architectural policy.
- ``dev.turboism.internal.**`` and ``com.live2d.**`` are physically unreachable.
"""
from __future__ import annotations

import argparse
import keyword
import re
import sys
from collections import defaultdict
from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts" / "sdk-api"))

from sdk_api_baseline_common import (
    ACC_ABSTRACT,
    ACC_ANNOTATION,
    ACC_BRIDGE,
    ACC_ENUM,
    ACC_INTERFACE,
    ACC_PUBLIC,
    ACC_STATIC,
    ACC_SYNTHETIC,
)
from sdk_api_baseline_model import ClassInfo, MethodInfo
from sdk_api_baseline_parse import load_parsed_classes

SDK_PREFIX = "dev/turboism/sdk/"
EXCLUDED_PREFIXES = (
    "dev/turboism/sdk/ui/window/",
)
FORBIDDEN_DESCRIPTOR_TOKENS = (
    "Ljavax/swing/",
    "Ljava/awt/",
    "Lcom/live2d/",
    "Ldev/turboism/internal/",
)
FORBIDDEN_PARAM_TYPES = (
    "java/nio/file/Path",
)

PYTHON_RESERVED = set(keyword.kwlist) | {"None", "True", "False", "self", "cls"}

CAMEL_1 = re.compile(r"([A-Z]+)([A-Z][a-z])")
CAMEL_2 = re.compile(r"([a-z0-9])([A-Z])")


def to_snake_case(name: str) -> str:
    s = CAMEL_1.sub(r"\1_\2", name)
    s = CAMEL_2.sub(r"\1_\2", s).lower()
    if s in PYTHON_RESERVED:
        return s + "_"
    return s


@dataclass(frozen=True)
class JvmType:
    descriptor: str
    array_dims: int
    base_kind: str  # 'V','Z','B','S','C','I','J','F','D','L'
    internal_name: str | None  # e.g. 'java/lang/String' when base_kind == 'L'

    @property
    def binary_name(self) -> str:
        if self.array_dims > 0:
            elem = JvmType(self.descriptor[self.array_dims:], 0, self.base_kind, self.internal_name)
            return elem.java_source_name + ("[]" * self.array_dims)
        return self.java_source_name

    @property
    def java_source_name(self) -> str:
        if self.array_dims > 0:
            elem = JvmType(self.descriptor[self.array_dims:], 0, self.base_kind, self.internal_name)
            return elem.java_source_name + ("[]" * self.array_dims)
        primitives = {
            "V": "void",
            "Z": "boolean",
            "B": "byte",
            "S": "short",
            "C": "char",
            "I": "int",
            "J": "long",
            "F": "float",
            "D": "double",
        }
        if self.base_kind in primitives:
            return primitives[self.base_kind]
        assert self.internal_name is not None
        return self.internal_name.replace("/", ".").replace("$", ".")

    @property
    def java_class_literal(self) -> str:
        return self.java_source_name + ".class"

    @property
    def java_boxed_name(self) -> str:
        if self.array_dims > 0:
            return self.java_source_name
        boxed = {
            "V": "Void",
            "Z": "Boolean",
            "B": "Byte",
            "S": "Short",
            "C": "Character",
            "I": "Integer",
            "J": "Long",
            "F": "Float",
            "D": "Double",
        }
        if self.base_kind in boxed:
            return boxed[self.base_kind]
        return self.java_source_name


def parse_type(desc: str, pos: int = 0) -> tuple[JvmType, int]:
    dims = 0
    start = pos
    while desc[pos] == "[":
        dims += 1
        pos += 1
    ch = desc[pos]
    if ch in "VZBSCIFJD":
        return JvmType(desc[start:pos + 1], dims, ch, None), pos + 1
    if ch == "L":
        semi = desc.index(";", pos)
        internal = desc[pos + 1:semi]
        return JvmType(desc[start:semi + 1], dims, "L", internal), semi + 1
    raise ValueError(f"Invalid JVM type descriptor: {desc} at {pos}")


def parse_method_descriptor(desc: str) -> tuple[list[JvmType], JvmType]:
    assert desc[0] == "("
    pos = 1
    params: list[JvmType] = []
    while desc[pos] != ")":
        t, pos = parse_type(desc, pos)
        params.append(t)
    ret, end = parse_type(desc, pos + 1)
    assert end == len(desc)
    return params, ret


@dataclass
class AdmittedMember:
    method_id: int
    owner_internal: str
    owner_binary: str
    owner_java: str
    owner_is_interface: bool
    name: str
    snake_name: str
    descriptor: str
    is_static: bool
    is_constructor: bool
    params: list[JvmType]
    param_names: list[str]
    return_type: JvmType
    requires_ui_thread: bool
    is_read_only: bool = False


def is_globally_public(info: ClassInfo, by_name: dict[str, ClassInfo]) -> bool:
    if not (info.effective_access & ACC_PUBLIC):
        return False
    cur = info.name
    while "$" in cur:
        cur = cur.rsplit("$", 1)[0]
        parent = by_name.get(cur)
        if parent is None or not (parent.effective_access & ACC_PUBLIC):
            return False
    return True


def is_admitted_class(info: ClassInfo, by_name: dict[str, ClassInfo]) -> bool:
    if not info.name.startswith(SDK_PREFIX):
        return False
    if info.name.endswith("/package-info") or info.name.endswith("/module-info"):
        return False
    if any(info.name.startswith(p) for p in EXCLUDED_PREFIXES):
        return False
    if info.access & (ACC_SYNTHETIC | ACC_ANNOTATION):
        return False
    return is_globally_public(info, by_name)


def descriptor_allowed(desc: str, by_name: dict[str, ClassInfo]) -> bool:
    if any(tok in desc for tok in FORBIDDEN_DESCRIPTOR_TOKENS):
        return False
    params, ret = parse_method_descriptor(desc) if desc.startswith("(") else ([], parse_type(desc)[0])
    for t in params:
        if t.base_kind == "L" and t.internal_name in FORBIDDEN_PARAM_TYPES:
            return False
    for t in [*params, ret]:
        if t.base_kind == "L" and t.internal_name is not None and t.internal_name.startswith(SDK_PREFIX):
                target = by_name.get(t.internal_name)
                if target is None or not is_admitted_class(target, by_name):
                    return False
    return True


def method_requires_ui_thread(owner_internal: str, method_name: str, is_static: bool, is_ctor: bool) -> bool:
    if is_ctor:
        return False
    if is_static and method_name in (
        "unavailable",
        "of",
        "empty",
        "builder",
        "values",
        "valueOf",
        "fromId",
        "allow",
        "rejected",
        "acceptAll",
    ):
        return False
    # Value/metadata packages that are thread-safe without hopping to Swing EDT
    non_ui_prefixes = (
        "dev/turboism/sdk/geometry/",
        "dev/turboism/sdk/json/",
        "dev/turboism/sdk/io/",
        "dev/turboism/sdk/permission/",
        "dev/turboism/sdk/i18n/",
        "dev/turboism/sdk/storage/",
        "dev/turboism/sdk/config/",
        "dev/turboism/sdk/cubism/id/",
        "dev/turboism/sdk/cubism/event/",
    )
    if any(owner_internal.startswith(p) for p in non_ui_prefixes):
        return False
    # Cubism and UI authoring/query operations run safely on the Cubism UI thread
    return owner_internal.startswith(("dev/turboism/sdk/cubism/", "dev/turboism/sdk/ui/", "dev/turboism/sdk/menu/", "dev/turboism/sdk/action/"))


_MUTATING_VERBS = (
    "add",
    "append",
    "apply",
    "assign",
    "attach",
    "backup",
    "bake",
    "begin",
    "bind",
    "cancel",
    "capture",
    "change",
    "clear",
    "close",
    "commit",
    "connect",
    "contribute",
    "copy",
    "create",
    "delete",
    "deselect",
    "detach",
    "disable",
    "disconnect",
    "dispatch",
    "dispose",
    "duplicate",
    "edit",
    "emit",
    "enable",
    "end",
    "execute",
    "export",
    "fill",
    "flip",
    "flush",
    "focus",
    "hide",
    "import",
    "insert",
    "install",
    "invalidate",
    "invoke",
    "link",
    "load",
    "lock",
    "mark",
    "merge",
    "mirror",
    "modify",
    "move",
    "mutate",
    "notify",
    "open",
    "paint",
    "participate",
    "paste",
    "pause",
    "perform",
    "pop",
    "post",
    "publish",
    "push",
    "put",
    "rebuild",
    "record",
    "redo",
    "refresh",
    "register",
    "release",
    "remove",
    "rename",
    "reparent",
    "replace",
    "request",
    "reset",
    "resize",
    "restore",
    "resume",
    "revert",
    "rollback",
    "rotate",
    "run",
    "save",
    "scale",
    "schedule",
    "select",
    "send",
    "set",
    "show",
    "split",
    "start",
    "stop",
    "store",
    "submit",
    "subscribe",
    "swap",
    "switch",
    "sync",
    "toggle",
    "transform",
    "translate",
    "trigger",
    "unbind",
    "undo",
    "uninstall",
    "unlink",
    "unlock",
    "unregister",
    "unsubscribe",
    "update",
    "write",
)

_PURE_STATIC_FACTORIES = frozenset({
    "unavailable",
    "of",
    "empty",
    "builder",
    "values",
    "valueOf",
    "fromId",
    "parseObject",
    "parseArray",
    "stringify",
    "bytes",
    "committed",
    "noChange",
    "rolledBack",
    "failed",
    "rejected",
    "rejectedStale",
    "readNBytes",
})


def _starts_with_camel_verb(method_name: str, verb: str) -> bool:
    if method_name == verb:
        return True
    if method_name.startswith(verb) and len(method_name) > len(verb):
        return method_name[len(verb)].isupper()
    return False


def method_is_read_only(
    owner_internal: str,
    method_name: str,
    is_static: bool,
    is_ctor: bool,
    return_type: JvmType,
    owner_is_value_type: bool,
) -> bool:
    """Classify whether an admitted SDK member is read-only (safe to execute live inside a transaction)."""
    if is_ctor:
        return not method_requires_ui_thread(owner_internal, method_name, is_static, is_ctor)
    if return_type.base_kind == "V" and return_type.array_dims == 0:
        return False
    if owner_is_value_type:
        return True
    if is_static and method_name in _PURE_STATIC_FACTORIES:
        return True
    return not any(_starts_with_camel_verb(method_name, verb) for verb in _MUTATING_VERBS)


def _return_type_binary(return_type: JvmType) -> str:
    if return_type.array_dims == 0 and return_type.base_kind == "L" and return_type.internal_name:
        return return_type.internal_name.replace("/", ".")
    return ""


def sanitize_param_names(method: MethodInfo, count: int) -> list[str]:
    raw = [name for name, _acc in method.attributes.method_parameters if name]
    result: list[str] = []
    used: set[str] = {"self", "cls"}
    for idx in range(count):
        candidate = to_snake_case(raw[idx]) if idx < len(raw) and raw[idx] else f"arg_{idx}"
        if not candidate.isidentifier() or candidate in PYTHON_RESERVED or candidate in used:
            candidate = f"{candidate}_{idx}"
        used.add(candidate)
        result.append(candidate)
    return result


def collect_sdk_model(sdk_input: Path) -> tuple[list[ClassInfo], list[AdmittedMember], dict[str, ClassInfo]]:
    parsed_list, _sha, _size = load_parsed_classes(sdk_input, "dev.turboism.sdk")
    by_name: dict[str, ClassInfo] = {p.info.name: p.info for p in parsed_list}
    admitted_classes = sorted(
        (info for info in by_name.values() if is_admitted_class(info, by_name)),
        key=lambda c: c.name,
    )

    members: list[AdmittedMember] = []
    next_id = 0
    object_methods = {
        ("equals", "(Ljava/lang/Object;)Z"),
        ("hashCode", "()I"),
        ("toString", "()Ljava/lang/String;"),
    }

    for cls in admitted_classes:
        owner_binary = cls.name.replace("/", ".")
        owner_java = owner_binary.replace("$", ".")
        is_iface = bool(cls.access & ACC_INTERFACE)
        is_abstract_cls = bool(cls.access & ACC_ABSTRACT) and not is_iface

        for m in sorted(cls.methods, key=lambda item: (item.name, item.descriptor)):
            if not (m.access & ACC_PUBLIC):
                continue
            if m.access & (ACC_BRIDGE | ACC_SYNTHETIC):
                continue
            if m.name == "<clinit>":
                continue
            is_ctor = m.name == "<init>"
            if is_ctor and (is_iface or is_abstract_cls or (cls.access & ACC_ENUM)):
                continue
            if (m.name, m.descriptor) in object_methods and cls.is_record:
                continue
            if not descriptor_allowed(m.descriptor, by_name):
                continue
            params, ret = parse_method_descriptor(m.descriptor)
            is_static = bool(m.access & ACC_STATIC)
            p_names = sanitize_param_names(m, len(params))
            snake = "__init__" if is_ctor else to_snake_case(m.name)
            owner_is_value = cls.is_record or bool(cls.access & ACC_ENUM)
            ui_thread = False if owner_is_value else method_requires_ui_thread(
                cls.name, m.name, is_static, is_ctor
            )
            read_only = method_is_read_only(cls.name, m.name, is_static, is_ctor, ret, owner_is_value)
            members.append(
                AdmittedMember(
                    method_id=next_id,
                    owner_internal=cls.name,
                    owner_binary=owner_binary,
                    owner_java=owner_java,
                    owner_is_interface=is_iface,
                    name=m.name,
                    snake_name=snake,
                    descriptor=m.descriptor,
                    is_static=is_static,
                    is_constructor=is_ctor,
                    params=params,
                    param_names=p_names,
                    return_type=ret,
                    requires_ui_thread=ui_thread,
                    is_read_only=read_only,
                )
            )
            next_id += 1

    return admitted_classes, members, by_name


def render_java_dispatcher(
    admitted_classes: list[ClassInfo],
    members: list[AdmittedMember],
    output_file: Path,
) -> None:
    CHUNK_SIZE = 200
    lines: list[str] = []
    lines.append("package dev.turboism.script.gateway;")
    lines.append("")
    lines.append("import java.util.LinkedHashMap;")
    lines.append("import java.util.List;")
    lines.append("import java.util.Map;")
    lines.append("import java.util.Objects;")
    lines.append("")
    lines.append("/**")
    lines.append(" * Build-time generated zero-reflection static dispatch table for the public {@code :sdk} surface.")
    lines.append(" */")
    lines.append("@SuppressWarnings({\"unchecked\", \"rawtypes\", \"deprecation\", \"removal\"})")
    lines.append("public final class GeneratedSdkDispatcher implements SdkDispatchTable {")
    lines.append("")
    lines.append("    /** Shared stateless singleton dispatcher. */")
    lines.append("    public static final GeneratedSdkDispatcher INSTANCE = new GeneratedSdkDispatcher();")
    lines.append("")
    lines.append("    /** Total admitted SDK callable members. */")
    lines.append(f"    public static final int MEMBER_COUNT = {len(members)};")
    lines.append("")
    lines.append("    private record Candidate(int methodId, Class<?>[] paramTypes) {}")
    lines.append("")
    lines.append("    private static final Map<String, Candidate[]> OVERLOAD_INDEX = buildOverloadIndex();")
    lines.append("    private static final Map<String, Class<?>> SDK_CLASSES = buildClassIndex();")
    lines.append("")
    lines.append("    private GeneratedSdkDispatcher() {}")
    lines.append("")

    # invoke(...) router
    lines.append("    @Override")
    lines.append("    public Object invoke(")
    lines.append("            final int methodId,")
    lines.append("            final Object receiver,")
    lines.append("            final Object[] args,")
    lines.append("            final SdkValueBridge bridge)")
    lines.append("            throws Exception {")
    lines.append("        Objects.requireNonNull(args, \"args\");")
    lines.append("        Objects.requireNonNull(bridge, \"bridge\");")
    if not members:
        lines.append("        throw new IllegalArgumentException(\"Unknown SDK methodId: \" + methodId);")
    else:
        lines.append(f"        switch (methodId / {CHUNK_SIZE}) {{")
        num_chunks = (len(members) + CHUNK_SIZE - 1) // CHUNK_SIZE
        for chunk_idx in range(num_chunks):
            lines.append(f"            case {chunk_idx} -> {{")
            lines.append(f"                return invokeChunk{chunk_idx}(methodId, receiver, args, bridge);")
            lines.append("            }")
        lines.append("            default -> throw new IllegalArgumentException(\"Unknown SDK methodId: \" + methodId);")
        lines.append("        }")
    lines.append("    }")
    lines.append("")

    # Chunk methods
    for chunk_idx in range((len(members) + CHUNK_SIZE - 1) // CHUNK_SIZE):
        slice_members = members[chunk_idx * CHUNK_SIZE:(chunk_idx + 1) * CHUNK_SIZE]
        lines.append(f"    private static Object invokeChunk{chunk_idx}(")
        lines.append("            final int methodId,")
        lines.append("            final Object receiver,")
        lines.append("            final Object[] args,")
        lines.append("            final SdkValueBridge bridge)")
        lines.append("            throws Exception {")
        lines.append("        switch (methodId) {")
        for m in slice_members:
            lines.append(f"            case {m.method_id} -> {{")
            arg_exprs: list[str] = []
            for p_idx, p_type in enumerate(m.params):
                if p_type.array_dims == 0 and p_type.base_kind in "ZBSCIJFD":
                    arg_exprs.append(
                        f"({p_type.java_source_name}) bridge.fromWire(args[{p_idx}], {p_type.java_boxed_name}.class)"
                    )
                else:
                    arg_exprs.append(
                        f"({p_type.java_source_name}) bridge.fromWire(args[{p_idx}], {p_type.java_class_literal})"
                    )
            joined_args = ", ".join(arg_exprs)
            if m.is_constructor:
                call_expr = f"new {m.owner_java}({joined_args})"
            elif m.is_static:
                call_expr = f"{m.owner_java}.{m.name}({joined_args})"
            else:
                call_expr = f"(({m.owner_java}) Objects.requireNonNull(receiver, \"receiver\")).{m.name}({joined_args})"

            # Handle EventSubscriberHandler#handle throwing Throwable
            throws_throwable = m.owner_internal == "dev/turboism/sdk/event/EventSubscriberHandler" and m.name == "handle"
            if throws_throwable:
                lines.append("                try {")
                if m.return_type.base_kind == "V" and m.return_type.array_dims == 0:
                    lines.append(f"                    {call_expr};")
                    lines.append("                    return null;")
                else:
                    lines.append(f"                    return {call_expr};")
                lines.append("                } catch (ThreadDeath | VirtualMachineError fatal) {")
                lines.append("                    throw fatal;")
                lines.append("                } catch (Throwable failure) {")
                lines.append("                    if (failure instanceof Exception ex) {")
                lines.append("                        throw ex;")
                lines.append("                    }")
                lines.append("                    throw new RuntimeException(failure);")
                lines.append("                }")
            else:
                if not m.is_constructor and m.return_type.base_kind == "V" and m.return_type.array_dims == 0:
                    lines.append(f"                {call_expr};")
                    lines.append("                return null;")
                else:
                    lines.append(f"                return {call_expr};")
            lines.append("            }")
        lines.append("            default -> throw new IllegalArgumentException(\"Unknown SDK methodId: \" + methodId);")
        lines.append("        }")
        lines.append("    }")
        lines.append("")

    # requiresUiThread bitset
    words = [0] * ((len(members) + 63) // 64 or 1)
    for m in members:
        if m.requires_ui_thread:
            words[m.method_id // 64] |= 1 << (m.method_id % 64)
    word_literals = ", ".join(
        f"0x{w & 0xFFFFFFFFFFFFFFFF:016X}L" if w < (1 << 63) else f"0x{(w - (1 << 64)) & 0xFFFFFFFFFFFFFFFF:016X}L"
        for w in words
    )
    lines.append(f"    private static final long[] UI_THREAD_BITS = new long[] {{{word_literals}}};")
    lines.append("")
    lines.append("    @Override")
    lines.append("    public boolean requiresUiThread(final int methodId) {")
    lines.append("        if (methodId < 0 || methodId >= MEMBER_COUNT) {")
    lines.append("            return false;")
    lines.append("        }")
    lines.append("        return (UI_THREAD_BITS[methodId >>> 6] & (1L << (methodId & 63))) != 0L;")
    lines.append("    }")
    lines.append("")
    NAME_CHUNK = 500
    num_name_chunks = (len(members) + NAME_CHUNK - 1) // NAME_CHUNK
    lines.append("    private static final String[] MEMBER_NAMES = buildMemberNames();")
    lines.append("")
    lines.append("    private static String[] buildMemberNames() {")
    lines.append("        final String[] names = new String[MEMBER_COUNT];")
    for idx in range(num_name_chunks):
        lines.append(f"        populateMemberNames{idx}(names);")
    lines.append("        return names;")
    lines.append("    }")
    lines.append("")
    for idx in range(num_name_chunks):
        sub = members[idx * NAME_CHUNK:(idx + 1) * NAME_CHUNK]
        lines.append(f"    private static void populateMemberNames{idx}(final String[] names) {{")
        for m in sub:
            lines.append(f'        names[{m.method_id}] = "{m.name}";')
        lines.append("    }")
        lines.append("")
    lines.append("    @Override")
    lines.append("    public String memberName(final int methodId) {")
    lines.append("        if (methodId < 0 || methodId >= MEMBER_COUNT) {")
    lines.append('            return "";')
    lines.append("        }")
    lines.append("        return MEMBER_NAMES[methodId];")
    lines.append("    }")
    lines.append("")

    # Overload resolution
    lines.append("    @Override")
    lines.append("    public int resolveMethodId(")
    lines.append("            final String ownerBinaryName,")
    lines.append("            final String memberName,")
    lines.append("            final Object[] args,")
    lines.append("            final SdkValueBridge bridge) {")
    lines.append("        final Candidate[] candidates = OVERLOAD_INDEX.get(ownerBinaryName + \"#\" + memberName + \"/\" + args.length);")
    lines.append("        if (candidates == null || candidates.length == 0) {")
    lines.append("            return -1;")
    lines.append("        }")
    lines.append("        if (candidates.length == 1) {")
    lines.append("            return candidates[0].methodId();")
    lines.append("        }")
    lines.append("        int bestId = -1;")
    lines.append("        int bestScore = -1;")
    lines.append("        for (Candidate candidate : candidates) {")
    lines.append("            int total = 0;")
    lines.append("            boolean ok = true;")
    lines.append("            final Class<?>[] types = candidate.paramTypes();")
    lines.append("            for (int i = 0; i < types.length; i++) {")
    lines.append("                final int score = bridge.compatibilityScore(args[i], types[i]);")
    lines.append("                if (score < 0) {")
    lines.append("                    ok = false;")
    lines.append("                    break;")
    lines.append("                }")
    lines.append("                total += score;")
    lines.append("            }")
    lines.append("            if (ok && total > bestScore) {")
    lines.append("                bestScore = total;")
    lines.append("                bestId = candidate.methodId();")
    lines.append("            }")
    lines.append("        }")
    lines.append("        return bestId;")
    lines.append("    }")
    lines.append("")

    # Group overloads into chunks so no method exceeds JVM bytecode 64KB limit
    grouped: dict[str, list[AdmittedMember]] = defaultdict(list)
    for m in members:
        key = f"{m.owner_binary}#{m.name}/{len(m.params)}"
        grouped[key].append(m)
    grouped_items = sorted(grouped.items())
    INDEX_CHUNK = 250
    num_idx_chunks = (len(grouped_items) + INDEX_CHUNK - 1) // INDEX_CHUNK
    lines.append("    private static Map<String, Candidate[]> buildOverloadIndex() {")
    lines.append(f"        final Map<String, Candidate[]> map = new LinkedHashMap<>({len(grouped_items) * 2 + 16});")
    for idx in range(num_idx_chunks):
        lines.append(f"        populateOverloadChunk{idx}(map);")
    lines.append("        return Map.copyOf(map);")
    lines.append("    }")
    lines.append("")
    for idx in range(num_idx_chunks):
        sub = grouped_items[idx * INDEX_CHUNK:(idx + 1) * INDEX_CHUNK]
        lines.append(f"    private static void populateOverloadChunk{idx}(final Map<String, Candidate[]> map) {{")
        for key, cand_list in sub:
            cands_src = ", ".join(
                f"new Candidate({c.method_id}, new Class<?>[] {{{', '.join(p.java_class_literal for p in c.params)}}})"
                for c in cand_list
            )
            lines.append(f"        map.put(\"{key}\", new Candidate[] {{{cands_src}}});")
        lines.append("    }")
        lines.append("")

    # Class index
    CLASS_CHUNK = 300
    num_cls_chunks = (len(admitted_classes) + CLASS_CHUNK - 1) // CLASS_CHUNK
    lines.append("    private static Map<String, Class<?>> buildClassIndex() {")
    lines.append(f"        final Map<String, Class<?>> map = new LinkedHashMap<>({len(admitted_classes) * 2 + 16});")
    for idx in range(num_cls_chunks):
        lines.append(f"        populateClassChunk{idx}(map);")
    lines.append("        return Map.copyOf(map);")
    lines.append("    }")
    lines.append("")
    for idx in range(num_cls_chunks):
        sub = admitted_classes[idx * CLASS_CHUNK:(idx + 1) * CLASS_CHUNK]
        lines.append(f"    private static void populateClassChunk{idx}(final Map<String, Class<?>> map) {{")
        for cls in sub:
            bname = cls.name.replace("/", ".")
            jname = bname.replace("$", ".")
            lines.append(f"        map.put(\"{bname}\", {jname}.class);")
        lines.append("    }")
        lines.append("")

    lines.append("    @Override")
    lines.append("    public Class<?> resolveSdkClass(final String binaryTypeName) {")
    lines.append("        final Class<?> resolved = SDK_CLASSES.get(binaryTypeName);")
    lines.append("        if (resolved == null) {")
    lines.append("            throw new IllegalArgumentException(\"Disallowed or unknown SDK class: \" + binaryTypeName);")
    lines.append("        }")
    lines.append("        return resolved;")
    lines.append("    }")
    lines.append("")

    # Record & Enum static value codecs (zero reflection!)
    record_classes = [c for c in admitted_classes if c.is_record and descriptor_allowed_for_record(c, admitted_classes)]

    REC_CHUNK = 120
    num_rec_chunks = (len(record_classes) + REC_CHUNK - 1) // REC_CHUNK
    lines.append("    @Override")
    lines.append("    public Object tryEncodeRecord(final Object value, final SdkValueBridge bridge) throws Exception {")
    lines.append("        if (!(value instanceof Record)) {")
    lines.append("            return null;")
    lines.append("        }")
    lines.append("        final String typeName = value.getClass().getName();")
    for idx in range(num_rec_chunks):
        lines.append(f"        final Object encoded{idx} = tryEncodeRecordChunk{idx}(typeName, value, bridge);")
        lines.append(f"        if (encoded{idx} != null) {{")
        lines.append(f"            return encoded{idx};")
        lines.append("        }")
    lines.append("        return null;")
    lines.append("    }")
    lines.append("")

    for idx in range(num_rec_chunks):
        sub = record_classes[idx * REC_CHUNK:(idx + 1) * REC_CHUNK]
        lines.append(f"    private static Object tryEncodeRecordChunk{idx}(")
        lines.append("            final String typeName, final Object value, final SdkValueBridge bridge) throws Exception {")
        lines.append("        switch (typeName) {")
        for rc in sub:
            bname = rc.name.replace("/", ".")
            jname = bname.replace("$", ".")
            comps = rc.attributes.record_components
            lines.append(f"            case \"{bname}\" -> {{")
            lines.append(f"                final {jname} rec = ({jname}) value;")
            lines.append(f"                final Map<String, Object> fields = new LinkedHashMap<>({len(comps) * 2 + 2});")
            for comp in comps:
                snake_comp = to_snake_case(comp.name)
                lines.append(f"                fields.put(\"{snake_comp}\", bridge.toWire(rec.{comp.name}()));")
            lines.append("                final Map<String, Object> wire = new LinkedHashMap<>(4);")
            lines.append(f"                wire.put(\"$r\", \"{bname}\");")
            lines.append("                wire.put(\"f\", fields);")
            lines.append("                return wire;")
            lines.append("            }")
        lines.append("            default -> {")
        lines.append("                return null;")
        lines.append("            }")
        lines.append("        }")
        lines.append("    }")
        lines.append("")

    lines.append("    @Override")
    lines.append("    public Object decodeValueType(")
    lines.append("            final String binaryTypeName, final Object wirePayload, final SdkValueBridge bridge)")
    lines.append("            throws Exception {")
    lines.append("        final Class<?> cls = SDK_CLASSES.get(binaryTypeName);")
    lines.append("        if (cls != null && cls.isEnum() && wirePayload instanceof String constantName) {")
    lines.append("            return Enum.valueOf((Class<? extends Enum>) cls.asSubclass(Enum.class), constantName);")
    lines.append("        }")
    lines.append("        if (wirePayload instanceof Map<?, ?> fieldMap) {")
    for idx in range(num_rec_chunks):
        lines.append(f"            final Object decoded{idx} = tryDecodeRecordChunk{idx}(binaryTypeName, fieldMap, bridge);")
        lines.append(f"            if (decoded{idx} != null) {{")
        lines.append(f"                return decoded{idx};")
        lines.append("            }")
    lines.append("        }")
    lines.append("        throw new IllegalArgumentException(\"Cannot decode SDK value type: \" + binaryTypeName);")
    lines.append("    }")
    lines.append("")

    for idx in range(num_rec_chunks):
        sub = record_classes[idx * REC_CHUNK:(idx + 1) * REC_CHUNK]
        lines.append(f"    private static Object tryDecodeRecordChunk{idx}(")
        lines.append("            final String typeName, final Map<?, ?> fields, final SdkValueBridge bridge)")
        lines.append("            throws Exception {")
        lines.append("        switch (typeName) {")
        for rc in sub:
            bname = rc.name.replace("/", ".")
            jname = bname.replace("$", ".")
            comps = rc.attributes.record_components
            lines.append(f"            case \"{bname}\" -> {{")
            ctor_args: list[str] = []
            for comp in comps:
                snake_comp = to_snake_case(comp.name)
                t, _ = parse_type(comp.descriptor)
                raw_expr = f"fields.containsKey(\"{snake_comp}\") ? fields.get(\"{snake_comp}\") : fields.get(\"{comp.name}\")"
                if t.array_dims == 0 and t.base_kind in "ZBSCIJFD":
                    ctor_args.append(
                        f"({t.java_source_name}) bridge.fromWire({raw_expr}, {t.java_boxed_name}.class)"
                    )
                else:
                    ctor_args.append(
                        f"({t.java_source_name}) bridge.fromWire({raw_expr}, {t.java_class_literal})"
                    )
            lines.append(f"                return new {jname}({', '.join(ctor_args)});")
            lines.append("            }")
        lines.append("            default -> {")
        lines.append("                return null;")
        lines.append("            }")
        lines.append("        }")
        lines.append("    }")

    lines.append("}")
    lines.append("")
    output_file.parent.mkdir(parents=True, exist_ok=True)
    output_file.write_text("\n".join(lines), encoding="utf-8")


def descriptor_allowed_for_record(rc: ClassInfo, admitted_classes: list[ClassInfo]) -> bool:
    admitted_set = {c.name for c in admitted_classes}
    # Check canonical constructor exists and is public
    comp_desc = "(" + "".join(c.descriptor for c in rc.attributes.record_components) + ")V"
    has_public_canonical = any(
        m.name == "<init>" and m.descriptor == comp_desc and (m.access & ACC_PUBLIC)
        for m in rc.methods
    )
    if not has_public_canonical:
        return False
    for c in rc.attributes.record_components:
        if any(tok in c.descriptor for tok in FORBIDDEN_DESCRIPTOR_TOKENS):
            return False
        t, _ = parse_type(c.descriptor)
        if t.base_kind == "L" and t.internal_name is not None and t.internal_name.startswith(SDK_PREFIX) and t.internal_name not in admitted_set:
                return False
    return True


def _escape_python_ident(name: str) -> str:
    return name + "_" if name in PYTHON_RESERVED else name


def sdk_module_alias(mod_key: str) -> str:
    if not mod_key:
        return "_sdk_root"
    return "_sdk_" + mod_key.replace("_", "__").replace(".", "_")


def build_sdk_type_index(admitted_classes: list[ClassInfo]) -> dict[str, tuple[str, str]]:
    """Map admitted JVM internal names to ``(mod_key, python_qual_name)``."""
    admitted_by_name = {c.name: c for c in admitted_classes}
    index: dict[str, tuple[str, str]] = {}
    for cls in admitted_classes:
        chain: list[str] = []
        cur = cls.name
        while "$" in cur:
            outer, inner = cur.rsplit("$", 1)
            chain.append(_escape_python_ident(inner))
            if outer in admitted_by_name:
                cur = outer
            else:
                break
        else:
            chain.append(_escape_python_ident(cur.rsplit("/", 1)[-1]))
        rel = cur[len(SDK_PREFIX):]
        mod_parts = rel.split("/")[:-1]
        mod_key = ".".join(mod_parts)
        qual_name = ".".join(reversed(chain))
        index[cls.name] = (mod_key, qual_name)
    return index


def _split_top_level_union(type_expr: str) -> list[str]:
    parts: list[str] = []
    depth = 0
    start = 0
    for idx, ch in enumerate(type_expr):
        if ch in "([":
            depth += 1
        elif ch in ")]":
            depth = max(0, depth - 1)
        elif ch == "|" and depth == 0:
            part = type_expr[start:idx].strip()
            if part:
                parts.append(part)
            start = idx + 1
    tail = type_expr[start:].strip()
    if tail:
        parts.append(tail)
    return parts


def _merge_return_hints(existing: str, incoming: str) -> str:
    if existing == incoming:
        return existing
    merged: list[str] = []
    for expr in (existing, incoming):
        for part in _split_top_level_union(expr):
            if part not in merged:
                merged.append(part)
    return " | ".join(merged)


def deduplicate_overloads(
    overloads: list[AdmittedMember],
    sdk_type_index: dict[str, tuple[str, str]] | None,
    current_mod_key: str,
    pyi_imports: dict[str, str] | None,
) -> list[tuple[list[tuple[str, str]], str]]:
    """Collapse Java overloads that erase to identical Python parameter type tuples.

    Returns ``[(typed_params, return_hint), ...]`` where ``typed_params`` is a list of
    ``(param_name, type_hint)`` pairs. When two Java overloads have identical erased
    Python parameter types, their return hints are unioned.
    """
    seen_order: list[tuple[str, ...]] = []
    by_param_types: dict[tuple[str, ...], tuple[list[tuple[str, str]], str]] = {}
    for m in overloads:
        param_hints = [
            python_type_hint(pt, sdk_type_index, current_mod_key, pyi_imports)
            for pt in m.params
        ]
        key = tuple(param_hints)
        ret_hint = python_type_hint(m.return_type, sdk_type_index, current_mod_key, pyi_imports)
        if key not in by_param_types:
            seen_order.append(key)
            by_param_types[key] = (list(zip(m.param_names, param_hints)), ret_hint)
        else:
            existing_params, existing_ret = by_param_types[key]
            by_param_types[key] = (existing_params, _merge_return_hints(existing_ret, ret_hint))
    return [by_param_types[k] for k in seen_order]


def python_type_hint(
    t: JvmType,
    sdk_type_index: dict[str, tuple[str, str]] | None = None,
    current_mod_key: str = "",
    pyi_imports: dict[str, str] | None = None,
) -> str:
    if t.array_dims > 0:
        if t.array_dims == 1 and t.base_kind == "B":
            return "bytes | bytearray | memoryview"
        if t.array_dims == 1 and t.base_kind in ("F", "D", "I"):
            return "Sequence[float | int] | Any"
        elem = JvmType(t.descriptor[1:], t.array_dims - 1, t.base_kind, t.internal_name)
        return f"list[{python_type_hint(elem, sdk_type_index, current_mod_key, pyi_imports)}]"
    primitives = {
        "V": "None",
        "Z": "bool",
        "B": "int",
        "S": "int",
        "C": "str",
        "I": "int",
        "J": "int",
        "F": "float",
        "D": "float",
    }
    if t.base_kind in primitives:
        return primitives[t.base_kind]
    internal = t.internal_name or "java/lang/Object"
    mapping = {
        "java/lang/String": "str",
        "java/lang/Boolean": "bool",
        "java/lang/Integer": "int",
        "java/lang/Long": "int",
        "java/lang/Float": "float",
        "java/lang/Double": "float",
        "java/lang/Object": "Any",
        "java/util/Optional": "Any | None",
        "java/util/OptionalInt": "int | None",
        "java/util/OptionalDouble": "float | None",
        "java/util/List": "list[Any]",
        "java/util/Set": "set[Any] | list[Any]",
        "java/util/Map": "dict[Any, Any]",
        "java/nio/file/Path": "str",
        "java/net/URI": "str",
        "java/time/Duration": "float",
        "java/time/Instant": "float",
        "java/util/Locale": "str",
        "java/lang/Runnable": "Callable[[], None]",
        "java/lang/AutoCloseable": "Callable[[], None]",
        "java/util/function/Consumer": "Callable[[Any], None]",
        "java/util/function/BiConsumer": "Callable[[Any, Any], None]",
        "java/util/function/Function": "Callable[[Any], Any]",
        "java/util/function/Predicate": "Callable[[Any], bool]",
        "java/util/function/Supplier": "Callable[[], Any]",
        "java/util/function/BooleanSupplier": "Callable[[], bool]",
        "java/lang/Class": "type[Any] | str",
        "java/util/concurrent/CompletionStage": "SdkFuture",
        "java/util/concurrent/CompletableFuture": "SdkFuture",
        "java/lang/Throwable": "BaseException",
        "java/lang/Exception": "BaseException",
        "java/io/InputStream": "bytes | bytearray | memoryview",
        "java/io/Reader": "str | bytes",
    }
    if internal in mapping:
        return mapping[internal]
    if sdk_type_index is not None and internal in sdk_type_index:
        target_mod_key, qual_name = sdk_type_index[internal]
        if target_mod_key == current_mod_key:
            return qual_name
        alias = sdk_module_alias(target_mod_key)
        if pyi_imports is not None:
            full_mod = f"turboism.{target_mod_key}" if target_mod_key else "turboism"
            pyi_imports[alias] = full_mod
        return f"{alias}.{qual_name}"
    return "Any"


def render_python_sdk_package(
    admitted_classes: list[ClassInfo],
    members: list[AdmittedMember],
    output_dir: Path,
) -> None:
    """Render the complete ``turboism`` Python SDK package + ``.pyi`` stubs + embedded worker runtime."""
    pkg_root = output_dir / "turboism"
    pkg_root.mkdir(parents=True, exist_ok=True)
    (pkg_root / "py.typed").write_text("", encoding="utf-8")

    # Group top-level classes by Python subpackage (dev.turboism.sdk.<subpkg> -> turboism.<subpkg>)
    by_module: dict[str, list[ClassInfo]] = defaultdict(list)
    children_by_outer: dict[str, list[ClassInfo]] = defaultdict(list)
    members_by_owner: dict[str, list[AdmittedMember]] = defaultdict(list)
    for m in members:
        members_by_owner[m.owner_internal].append(m)

    admitted_by_name = {c.name: c for c in admitted_classes}
    sdk_type_index = build_sdk_type_index(admitted_classes)
    for cls in admitted_classes:
        if "$" in cls.name:
            outer = cls.name.rsplit("$", 1)[0]
            if outer in admitted_by_name:
                children_by_outer[outer].append(cls)
                continue
        rel = cls.name[len(SDK_PREFIX):]
        mod_parts = rel.split("/")[:-1]
        mod_key = ".".join(mod_parts)  # "" for root dev.turboism.sdk.*
        by_module[mod_key].append(cls)

    # Ensure every intermediate package directory has __init__.py and __init__.pyi
    all_mod_keys: set[str] = {""}
    for mod_key in list(by_module.keys()):
        if mod_key:
            parts = mod_key.split(".")
            for i in range(1, len(parts) + 1):
                all_mod_keys.add(".".join(parts[:i]))

    for mod_key in sorted(all_mod_keys):
        mod_dir = pkg_root if not mod_key else pkg_root / Path(*mod_key.split("."))
        mod_dir.mkdir(parents=True, exist_ok=True)
        classes_here = by_module.get(mod_key, [])
        child_submodules = sorted(
            {
                other.split(".")[len(mod_key.split(".")) if mod_key else 0]
                for other in all_mod_keys
                if other
                and (
                    (not mod_key and "." not in other)
                    or (mod_key and other.startswith(mod_key + ".") and "." not in other[len(mod_key) + 1:])
                )
            }
        )
        py_code, pyi_code = render_module_files(
            mod_key,
            classes_here,
            child_submodules,
            children_by_outer,
            members_by_owner,
            admitted_classes,
            sdk_type_index=sdk_type_index,
        )
        (mod_dir / "__init__.py").write_text(py_code, encoding="utf-8")
        (mod_dir / "__init__.pyi").write_text(pyi_code, encoding="utf-8")

    # Copy pure-Python runtime core and emit deterministic sdk-files.txt index
    runtime_src = ROOT / "scripts/python_sdk_template/_runtime.py"
    if runtime_src.is_file():
        (pkg_root / "_runtime.py").write_bytes(runtime_src.read_bytes())
    manifest_entries = sorted(
        path.relative_to(output_dir).as_posix()
        for path in pkg_root.rglob("*")
        if path.is_file()
    )
    (output_dir / "sdk-files.txt").write_text("\n".join(manifest_entries) + "\n", encoding="utf-8")


def render_class_def(
    cls: ClassInfo,
    indent: str,
    children_by_outer: dict[str, list[ClassInfo]],
    members_by_owner: dict[str, list[AdmittedMember]],
    admitted_classes: list[ClassInfo],
    sdk_type_index: dict[str, tuple[str, str]] | None = None,
    current_mod_key: str = "",
    pyi_imports: dict[str, str] | None = None,
) -> tuple[list[str], list[str]]:
    if sdk_type_index is None:
        sdk_type_index = build_sdk_type_index(admitted_classes)

    py_lines: list[str] = []
    pyi_lines: list[str] = []
    simple_name = _escape_python_ident(cls.name.rsplit("/", 1)[-1].rsplit("$", 1)[-1])
    qual_name = sdk_type_index[cls.name][1] if cls.name in sdk_type_index else simple_name
    bname = cls.name.replace("/", ".")
    cls_members = members_by_owner.get(cls.name, [])
    nested = children_by_outer.get(cls.name, [])

    is_enum = bool(cls.access & ACC_ENUM)
    is_rec = cls.is_record and descriptor_allowed_for_record(cls, admitted_classes)
    is_exc = (cls.super_name or "").endswith("Exception") or cls.name.endswith("Exception")
    record_field_names: set[str] = set()

    if is_enum:
        py_lines.append(f"{indent}class {simple_name}(SdkEnum):")
        py_lines.append(f'{indent}    __turboism_type__ = "{bname}"')
        pyi_lines.append(f"{indent}class {simple_name}(SdkEnum):")
        pyi_lines.append(f"{indent}    __turboism_type__: str")
        enum_constants = [
            f.name
            for f in cls.fields
            if (f.access & ACC_ENUM) and (f.access & ACC_PUBLIC)
        ]
        for c_name in enum_constants:
            safe_c = c_name + "_" if c_name in PYTHON_RESERVED else c_name
            py_lines.append(f'{indent}    {safe_c} = SdkEnumValue("{bname}", "{c_name}")')
            pyi_lines.append(f"{indent}    {safe_c}: {qual_name}")
        if not enum_constants and not nested and not cls_members:
            py_lines.append(f"{indent}    pass")
    elif is_rec:
        comps = cls.attributes.record_components
        py_lines.append(f"{indent}@dataclass(frozen=True)")
        py_lines.append(f"{indent}class {simple_name}(SdkRecord):")
        py_lines.append(f'{indent}    __turboism_type__: ClassVar[str] = "{bname}"')
        pyi_lines.append(f"{indent}@dataclass(frozen=True)")
        pyi_lines.append(f"{indent}class {simple_name}(SdkRecord):")
        pyi_lines.append(f"{indent}    __turboism_type__: ClassVar[str]")
        for comp in comps:
            sc = to_snake_case(comp.name)
            record_field_names.add(sc)
            t, _ = parse_type(comp.descriptor)
            hint = python_type_hint(t, sdk_type_index, current_mod_key, pyi_imports)
            py_lines.append(f"{indent}    {sc}: Any = None")
            pyi_lines.append(f"{indent}    {sc}: {hint} = ...")
        if not comps and not nested:
            py_lines.append(f"{indent}    pass")
    else:
        base_cls = "SdkException" if is_exc else "SdkObject"
        py_lines.append(f"{indent}class {simple_name}({base_cls}):")
        py_lines.append(f'{indent}    __turboism_type__ = "{bname}"')
        pyi_lines.append(f"{indent}class {simple_name}({base_cls}):")
        pyi_lines.append(f"{indent}    __turboism_type__: str")

    # Nested types first
    nested_names: set[str] = set()
    for child in nested:
        nested_names.add(_escape_python_ident(child.name.rsplit("/", 1)[-1].rsplit("$", 1)[-1]))
        c_py, c_pyi = render_class_def(
            child,
            indent + "    ",
            children_by_outer,
            members_by_owner,
            admitted_classes,
            sdk_type_index=sdk_type_index,
            current_mod_key=current_mod_key,
            pyi_imports=pyi_imports,
        )
        py_lines.extend(c_py)
        pyi_lines.extend(c_pyi)

    # Group methods by snake_name
    grouped_methods: dict[str, list[AdmittedMember]] = defaultdict(list)
    for m in cls_members:
        if is_enum and m.name in ("values", "valueOf"):
            continue
        if (is_rec or is_exc) and m.is_constructor:
            continue
        if is_rec and not m.is_static and m.snake_name in record_field_names and len(m.params) == 0:
            continue
        grouped_methods[m.snake_name].append(m)

    used_names: set[str] = record_field_names | nested_names | set(grouped_methods.keys())

    for snake_name, overloads in sorted(grouped_methods.items()):
        if snake_name == "__init__":
            if len(overloads) == 1:
                m = overloads[0]
                sig_params = ", ".join(["self", *m.param_names])
                arg_tuple = ", ".join(m.param_names)
                if len(m.param_names) == 1:
                    arg_tuple += ","
                py_lines.append(f"{indent}    def __init__({sig_params}) -> None:")
                py_lines.append(f"{indent}        _h = _invoke_static({m.method_id}, ({arg_tuple}), read_only={m.is_read_only!r})")
                py_lines.append(f"{indent}        super().__init__(_extract_handle(_h))")
                typed_params = ", ".join(
                    [
                        "self",
                        *[
                            f"{pn}: {python_type_hint(pt, sdk_type_index, current_mod_key, pyi_imports)}"
                            for pn, pt in zip(m.param_names, m.params)
                        ],
                    ]
                )
                pyi_lines.append(f"{indent}    def __init__({typed_params}) -> None: ...")
            else:
                ctor_read_only = all(m.is_read_only for m in overloads)
                py_lines.append(f"{indent}    def __init__(self, *args: Any) -> None:")
                py_lines.append(f'{indent}        _h = _invoke_overload("{bname}", "<init>", None, args, read_only={ctor_read_only!r})')
                py_lines.append(f"{indent}        super().__init__(_extract_handle(_h))")
                deduped = deduplicate_overloads(overloads, sdk_type_index, current_mod_key, pyi_imports)
                for typed_param_list, _ret in deduped:
                    typed_params = ", ".join(
                        ["self", *[f"{pn}: {ph}" for pn, ph in typed_param_list]]
                    )
                    if len(deduped) > 1:
                        pyi_lines.append(f"{indent}    @overload")
                    pyi_lines.append(f"{indent}    def __init__({typed_params}) -> None: ...")
            continue

        all_static = all(m.is_static for m in overloads)
        emitted_name = snake_name
        if is_rec and snake_name in record_field_names:
            suffix = "_factory" if all_static else "_method"
            candidate = f"{snake_name}{suffix}"
            counter = 2
            while candidate in used_names:
                candidate = f"{snake_name}{suffix}_{counter}"
                counter += 1
            emitted_name = candidate
            used_names.add(emitted_name)

        if len(overloads) == 1:
            m = overloads[0]
            ret_hint = python_type_hint(m.return_type, sdk_type_index, current_mod_key, pyi_imports)
            ret_bin = _return_type_binary(m.return_type)
            ret_kw = f', return_type="{ret_bin}"' if (not m.is_read_only and ret_bin) else ""
            if all_static:
                py_lines.append(f"{indent}    @staticmethod")
                sig_params = ", ".join(m.param_names)
                arg_tuple = ", ".join(m.param_names) + ("," if len(m.param_names) == 1 else "")
                py_lines.append(f"{indent}    def {emitted_name}({sig_params}) -> Any:")
                py_lines.append(f"{indent}        return _invoke_static({m.method_id}, ({arg_tuple}), read_only={m.is_read_only!r}{ret_kw})")
                typed_params = ", ".join(
                    f"{pn}: {python_type_hint(pt, sdk_type_index, current_mod_key, pyi_imports)}"
                    for pn, pt in zip(m.param_names, m.params)
                )
                pyi_lines.append(f"{indent}    @staticmethod")
                pyi_lines.append(f"{indent}    def {emitted_name}({typed_params}) -> {ret_hint}: ...")
            else:
                sig_params = ", ".join(["self", *m.param_names])
                arg_tuple = ", ".join(m.param_names) + ("," if len(m.param_names) == 1 else "")
                py_lines.append(f"{indent}    def {emitted_name}({sig_params}) -> Any:")
                py_lines.append(f"{indent}        return self._invoke({m.method_id}, ({arg_tuple}), read_only={m.is_read_only!r}{ret_kw})")
                typed_params = ", ".join(
                    [
                        "self",
                        *[
                            f"{pn}: {python_type_hint(pt, sdk_type_index, current_mod_key, pyi_imports)}"
                            for pn, pt in zip(m.param_names, m.params)
                        ],
                    ]
                )
                pyi_lines.append(f"{indent}    def {emitted_name}({typed_params}) -> {ret_hint}: ...")
        else:
            java_name = overloads[0].name
            ov_read_only = all(m.is_read_only for m in overloads)
            ret_bins = {_return_type_binary(m.return_type) for m in overloads}
            common_ret = next(iter(ret_bins)) if len(ret_bins) == 1 else ""
            ret_kw = f', return_type="{common_ret}"' if (not ov_read_only and common_ret) else ""
            deduped = deduplicate_overloads(overloads, sdk_type_index, current_mod_key, pyi_imports)
            if all_static:
                py_lines.append(f"{indent}    @staticmethod")
                py_lines.append(f"{indent}    def {emitted_name}(*args: Any) -> Any:")
                py_lines.append(f'{indent}        return _invoke_overload("{bname}", "{java_name}", None, args, read_only={ov_read_only!r}{ret_kw})')
                for typed_param_list, ret_hint in deduped:
                    typed_params = ", ".join(f"{pn}: {ph}" for pn, ph in typed_param_list)
                    if len(deduped) > 1:
                        pyi_lines.append(f"{indent}    @overload")
                    pyi_lines.append(f"{indent}    @staticmethod")
                    pyi_lines.append(f"{indent}    def {emitted_name}({typed_params}) -> {ret_hint}: ...")
            else:
                py_lines.append(f"{indent}    def {emitted_name}(self, *args: Any) -> Any:")
                py_lines.append(f'{indent}        return self._invoke_overload("{bname}", "{java_name}", args, read_only={ov_read_only!r}{ret_kw})')
                for typed_param_list, ret_hint in deduped:
                    typed_params = ", ".join(
                        ["self", *[f"{pn}: {ph}" for pn, ph in typed_param_list]]
                    )
                    if len(deduped) > 1:
                        pyi_lines.append(f"{indent}    @overload")
                    pyi_lines.append(f"{indent}    def {emitted_name}({typed_params}) -> {ret_hint}: ...")

    return py_lines, pyi_lines


def render_module_files(
    mod_key: str,
    classes_here: list[ClassInfo],
    child_submodules: list[str],
    children_by_outer: dict[str, list[ClassInfo]],
    members_by_owner: dict[str, list[AdmittedMember]],
    admitted_classes: list[ClassInfo],
    sdk_type_index: dict[str, tuple[str, str]] | None = None,
) -> tuple[str, str]:
    if sdk_type_index is None:
        sdk_type_index = build_sdk_type_index(admitted_classes)

    py_lines = [
        '"""Generated Pythonic Turboism SDK bindings."""',
        "from __future__ import annotations",
        "",
        "from dataclasses import dataclass",
        "from typing import Any, Callable, ClassVar, Sequence",
        "",
        "from turboism._runtime import (",
        "    SdkEnum,",
        "    SdkEnumValue,",
        "    SdkException,",
        "    SdkObject,",
        "    SdkRecord,",
        "    _extract_handle,",
        "    _invoke_overload,",
        "    _invoke_static,",
        "     register_generated_class,",
        ")",
    ]
    pyi_lines = [
        "from __future__ import annotations",
        "from dataclasses import dataclass",
        "from typing import Any, Callable, ClassVar, Sequence, overload",
        "from turboism._runtime import SdkEnum, SdkException, SdkFuture, SdkObject, SdkRecord",
    ]

    if not mod_key:
        py_lines.extend(
            [
                "from turboism._runtime import (",
                "    DeferredAuthoringTransaction,",
                "    SdkFuture,",
                "    SharedArrayView,",
                "    active_context,",
                "    authoring_transaction,",
                "    register_event_subscribers,",
                "    script_args,",
                "    subscribe_event,",
                ")",
            ]
        )
        pyi_lines.extend(
            [
                "from turboism._runtime import (",
                "    DeferredAuthoringTransaction as DeferredAuthoringTransaction,",
                "    SdkFuture as SdkFuture,",
                "    SharedArrayView as SharedArrayView,",
                "    active_context as active_context,",
                "    authoring_transaction as authoring_transaction,",
                "    register_event_subscribers as register_event_subscribers,",
                "    script_args as script_args,",
                "    subscribe_event as subscribe_event,",
                ")",
            ]
        )

    def collect_registrations(c: ClassInfo, prefix: str) -> list[tuple[str, str]]:
        sname = _escape_python_ident(c.name.rsplit("/", 1)[-1].rsplit("$", 1)[-1])
        qual = f"{prefix}.{sname}" if prefix else sname
        regs = [(c.name.replace("/", "."), qual)]
        for ch in children_by_outer.get(c.name, []):
            regs.extend(collect_registrations(ch, qual))
        return regs

    pyi_imports: dict[str, str] = {}
    body_py_lines: list[str] = []
    body_pyi_lines: list[str] = []
    all_regs: list[tuple[str, str]] = []
    for cls in classes_here:
        c_py, c_pyi = render_class_def(
            cls,
            "",
            children_by_outer,
            members_by_owner,
            admitted_classes,
            sdk_type_index=sdk_type_index,
            current_mod_key=mod_key,
            pyi_imports=pyi_imports,
        )
        body_py_lines.extend(c_py)
        body_py_lines.append("")
        body_pyi_lines.extend(c_pyi)
        body_pyi_lines.append("")
        all_regs.extend(collect_registrations(cls, ""))

    for alias, full_mod in sorted(pyi_imports.items()):
        pyi_lines.append(f"import {full_mod} as {alias}")

    for sub in child_submodules:
        full_mod = f"turboism.{mod_key}.{sub}" if mod_key else f"turboism.{sub}"
        py_lines.append(f"from {full_mod} import *  # noqa: F401, F403")
        py_lines.append(f"import {full_mod} as {sub}  # noqa: F401")
        pyi_lines.append(f"from {full_mod} import *")
        pyi_lines.append(f"import {full_mod} as {sub}")

    py_lines.append("")
    pyi_lines.append("")
    py_lines.extend(body_py_lines)
    pyi_lines.extend(body_pyi_lines)

    top_level_names = {
        (c.name.rsplit("/", 1)[-1].rsplit("$", 1)[-1] + ("_" if c.name.rsplit("/", 1)[-1].rsplit("$", 1)[-1] in PYTHON_RESERVED else ""))
        for c in classes_here
    } | set(child_submodules)
    nested_candidates: dict[str, list[str]] = defaultdict(list)
    for _bname, qual in all_regs:
        if "." in qual:
            leaf = qual.rsplit(".", 1)[-1]
            if leaf not in top_level_names and leaf not in ("On", "Before", "After", "Unavailable", "Builder", "Value"):
                nested_candidates[leaf].append(qual)

    for bname, qual in all_regs:
        py_lines.append(f'register_generated_class("{bname}", {qual})')
    for leaf, quals in sorted(nested_candidates.items()):
        if len(quals) == 1:
            py_lines.append(f"{leaf} = {quals[0]}")
            pyi_lines.append(f"{leaf} = {quals[0]}")

    py_lines.append("")
    pyi_lines.append("")
    return "\n".join(py_lines), "\n".join(pyi_lines)




def to_pep440_version(version: str) -> str:
    """Convert a Turboism SemVer/channel version string into a canonical PEP 440 version."""
    import re

    cleaned = version.strip()
    if cleaned.endswith("-SNAPSHOT"):
        return cleaned[: -len("-SNAPSHOT")] + ".dev0"
    nightly = re.fullmatch(r"(.+)-0\.nightly\.([1-9]\d*)", cleaned)
    if nightly:
        return f"{nightly.group(1)}.dev{nightly.group(2)}"
    pre = re.fullmatch(r"(.+)-(alpha|beta|rc)\.(0|[1-9]\d*)", cleaned)
    if pre:
        tag = {"alpha": "a", "beta": "b", "rc": "rc"}[pre.group(2)]
        return f"{pre.group(1)}{tag}{pre.group(3)}"
    return cleaned


def build_pure_python_wheel(
    dist_dir: Path,
    version: str,
    readme_text: str,
) -> Path:
    """Build a deterministic, PEP 427-compliant pure-Python wheel without external build deps."""
    import base64
    import csv
    import hashlib
    import io
    import zipfile

    pep440_version = to_pep440_version(version)
    wheel_dir = dist_dir / "dist"
    if wheel_dir.exists():
        import shutil

        shutil.rmtree(wheel_dir)
    wheel_dir.mkdir(parents=True, exist_ok=True)
    wheel_name = f"turboism_sdk-{pep440_version}-py3-none-any.whl"
    wheel_path = wheel_dir / wheel_name
    dist_info = f"turboism_sdk-{pep440_version}.dist-info"
    src_root = dist_dir / "src"

    metadata = (
        "Metadata-Version: 2.1\n"
        "Name: turboism-sdk\n"
        f"Version: {pep440_version}\n"
        "Summary: Official Pythonic SDK and type stubs for the Turboism Live2D Cubism Editor framework\n"
        "Home-page: https://turboism.dev\n"
        "Author: Turboism Contributors\n"
        "License: AGPL-3.0-only\n"
        "Project-URL: Homepage, https://turboism.dev\n"
        "Project-URL: Repository, https://github.com/turboism/Turboism\n"
        "Project-URL: Issues, https://github.com/turboism/Turboism/issues\n"
        "Keywords: live2d,cubism,turboism,sdk,plugin,automation\n"
        "Classifier: Development Status :: 4 - Beta\n"
        "Classifier: Intended Audience :: Developers\n"
        "Classifier: License :: OSI Approved :: GNU Affero General Public License v3\n"
        "Classifier: Operating System :: Microsoft :: Windows\n"
        "Classifier: Operating System :: POSIX :: Linux\n"
        "Classifier: Programming Language :: Python :: 3\n"
        "Classifier: Programming Language :: Python :: 3.10\n"
        "Classifier: Programming Language :: Python :: 3.11\n"
        "Classifier: Programming Language :: Python :: 3.12\n"
        "Classifier: Programming Language :: Python :: 3.13\n"
        "Classifier: Typing :: Typed\n"
        "Requires-Python: >=3.10\n"
        "Description-Content-Type: text/markdown\n"
        "Provides-Extra: scientific\n"
        'Requires-Dist: numpy>=1.26; extra == "scientific"\n'
        "\n"
        + readme_text
    )
    wheel_meta = (
        "Wheel-Version: 1.0\n"
        "Generator: turboism-generate-python-sdk\n"
        "Root-Is-Purelib: true\n"
        "Tag: py3-none-any\n"
    )

    entries: list[tuple[str, bytes]] = []
    for file_path in sorted(p for p in (src_root / "turboism").rglob("*") if p.is_file()):
        arcname = file_path.relative_to(src_root).as_posix()
        entries.append((arcname, file_path.read_bytes()))
    entries.append((f"{dist_info}/METADATA", metadata.encode("utf-8")))
    entries.append((f"{dist_info}/WHEEL", wheel_meta.encode("utf-8")))

    record_rows: list[tuple[str, str, str]] = []
    with zipfile.ZipFile(wheel_path, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as zf:
        for arcname, payload in entries:
            info = zipfile.ZipInfo(arcname, date_time=(1980, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o644 << 16
            zf.writestr(info, payload)
            digest = base64.urlsafe_b64encode(hashlib.sha256(payload).digest()).rstrip(b"=").decode("ascii")
            record_rows.append((arcname, f"sha256={digest}", str(len(payload))))

        record_arcname = f"{dist_info}/RECORD"
        record_rows.append((record_arcname, "", ""))
        buf = io.StringIO()
        writer = csv.writer(buf, lineterminator="\n")
        writer.writerows(record_rows)
        record_info = zipfile.ZipInfo(record_arcname, date_time=(1980, 1, 1, 0, 0, 0))
        record_info.compress_type = zipfile.ZIP_DEFLATED
        record_info.external_attr = 0o644 << 16
        zf.writestr(record_info, buf.getvalue().encode("utf-8"))

    return wheel_path


def render_pyproject_dist(
    dist_dir: Path,
    package_source_dir: Path,
    version: str,
) -> None:
    """Emit a standalone PEP 621 PyPI-ready distribution layout and pure-Python wheel under ``dist_dir``."""
    import shutil

    dist_dir.mkdir(parents=True, exist_ok=True)
    src_pkg = dist_dir / "src" / "turboism"
    if src_pkg.exists():
        shutil.rmtree(src_pkg)
    shutil.copytree(package_source_dir / "turboism", src_pkg)

    pep440_version = to_pep440_version(version)
    pyproject = f"""[build-system]
requires = ["setuptools>=68.0"]
build-backend = "setuptools.build_meta"

[project]
name = "turboism-sdk"
version = "{pep440_version}"
description = "Official Pythonic SDK and type stubs for the Turboism Live2D Cubism Editor framework"
readme = "README.md"
license = {{ text = "AGPL-3.0-only" }}
requires-python = ">=3.10"
authors = [{{ name = "Turboism Contributors" }}]
keywords = ["live2d", "cubism", "turboism", "sdk", "plugin", "automation"]
classifiers = [
    "Development Status :: 4 - Beta",
    "Intended Audience :: Developers",
    "License :: OSI Approved :: GNU Affero General Public License v3",
    "Operating System :: Microsoft :: Windows",
    "Operating System :: POSIX :: Linux",
    "Programming Language :: Python :: 3",
    "Programming Language :: Python :: 3.10",
    "Programming Language :: Python :: 3.11",
    "Programming Language :: Python :: 3.12",
    "Programming Language :: Python :: 3.13",
    "Typing :: Typed",
]
dependencies = []

[project.optional-dependencies]
scientific = ["numpy>=1.26"]

[project.urls]
Homepage = "https://turboism.dev"
Repository = "https://github.com/turboism/Turboism"
Issues = "https://github.com/turboism/Turboism/issues"

[tool.setuptools.packages.find]
where = ["src"]

[tool.setuptools.package-data]
turboism = ["py.typed", "**/*.pyi"]
"""
    (dist_dir / "pyproject.toml").write_text(pyproject, encoding="utf-8")
    readme = f"""# turboism-sdk ({pep440_version})

Official Pythonic SDK and `.pyi` type stubs generated directly from `dev.turboism:sdk`.

## Installation

```bash
pip install turboism_sdk-{pep440_version}-py3-none-any.whl
# Optional zero-copy NumPy shared-memory array views:
pip install "turboism_sdk-{pep440_version}-py3-none-any.whl[scientific]"
```

## Quick Example

```python
from turboism import active_context, authoring_transaction, script_args
from turboism.cubism.id import ParameterId

ctx = active_context()
args = script_args()
model = ctx.cubism().model().active()

with authoring_transaction("Batch Update Parameters"):
    param = model.parameters().find(ParameterId("ParamAngleX"))
    if param is not None:
        param.set_value(15.0)
```
"""
    (dist_dir / "README.md").write_text(readme, encoding="utf-8")
    build_pure_python_wheel(dist_dir, version, readme)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sdk-input", type=Path, required=True, help="Compiled :sdk classes dir or JAR")
    parser.add_argument("--java-output", type=Path, required=True, help="Output GeneratedSdkDispatcher.java")
    parser.add_argument("--python-output-dir", type=Path, required=True, help="Output directory for turboism Python package")
    parser.add_argument("--pypi-dist-dir", type=Path, default=None, help="Optional output directory for standalone PEP 621 PyPI package")
    parser.add_argument("--version", type=str, default="0.70.17", help="SDK version string for pyproject.toml")
    args = parser.parse_args()

    admitted_classes, members, _by_name = collect_sdk_model(args.sdk_input)
    render_java_dispatcher(admitted_classes, members, args.java_output)
    render_python_sdk_package(admitted_classes, members, args.python_output_dir)
    if args.pypi_dist_dir is not None:
        render_pyproject_dist(args.pypi_dist_dir, args.python_output_dir, args.version)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
