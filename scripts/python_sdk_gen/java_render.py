"""Static Java SDK dispatcher code generation."""

from __future__ import annotations

import re
import sys
from collections import defaultdict
from collections.abc import Callable
from pathlib import Path

from python_sdk_gen.constants import to_snake_case
from python_sdk_gen.jvm_types import (
    AdmittedMember,
    ResolvedTypeDescriptor,
    parse_strict_field_signature,
    parse_type,
    render_type_descriptor_expr,
    resolve_class_type_env,
    resolve_sig_type,
)
from python_sdk_gen.model import (
    canonical_member_key,
    compute_dispatch_table_hash,
    descriptor_allowed_for_record,
)
from sdk_api_baseline_model import ClassInfo

#: Line budget for one generated dispatch class. ``javac`` caps a class constant pool at 65_534
#: entries (`too many constants`) and the emitted tables cost roughly one pool entry per line, so
#: bounded companion classes keep every generated class around 12k entries with room to grow.
JAVA_COMPANION_LINE_BUDGET = 12_000

#: Exact prefix every emitted dispatch helper method declaration starts with.
_JAVA_HELPER_DECLARATION = "    private static "

#: Primary dispatcher state that relocated helper families still read, qualified when moving them.
JAVA_COMPANION_BORROWED_STATE = ("TYPE_DESCRIPTORS",)

_INVOKE_CHUNK_SIZE = 200
_DESC_CHUNK_SIZE = 200
_NAME_CHUNK_SIZE = 500
_INDEX_CHUNK_SIZE = 250
_SIG_CHUNK_SIZE = 250
_CLASS_CHUNK_SIZE = 300
_REC_CHUNK_SIZE = 120


def split_java_helper_methods(block: list[str]) -> list[list[str]]:
    """Split emitted class-body lines into one block per generated helper method."""
    methods: list[list[str]] = []
    for line in block:
        if line.startswith(_JAVA_HELPER_DECLARATION):
            methods.append([line])
        elif methods:
            methods[-1].append(line)
        else:
            raise ValueError(f"Generated helper body starts without a declaration: {line!r}")
    return methods


def java_helper_method_name(method: list[str]) -> str:
    """Return the declared name of one emitted generated helper method."""
    match = re.match(r"    private static [\w.\[\]<>$,? ]+?(\w+)\(", method[0])
    if match is None:
        raise ValueError(f"Cannot parse a generated helper declaration: {method[0]!r}")
    return match.group(1)


class _JavaCompanionEmitter:
    """Collects primary dispatcher lines and relocates bulky helper families into companions."""

    def __init__(self, line_budget: int) -> None:
        self.lines: list[str] = []
        self.companions: list[list[str]] = []
        self.companion_by_method: dict[str, str] = {}
        self._companion_family = ""
        self._line_budget = line_budget

    def detach(self, start: int) -> list[str]:
        """Cut the lines emitted since ``start`` out of the primary dispatcher body."""
        block = self.lines[start:]
        del self.lines[start:]
        return block

    def adopt(self, family: str, block: list[str]) -> None:
        """Move one emitted helper family into line-bounded companion classes."""
        for method in split_java_helper_methods(block):
            name = java_helper_method_name(method)
            method[0] = method[0].replace(_JAVA_HELPER_DECLARATION, "    static ", 1)
            for index, line in enumerate(method):
                for state in JAVA_COMPANION_BORROWED_STATE:
                    line = line.replace(state + "[", "GeneratedSdkDispatcher." + state + "[")
                method[index] = line
            if (
                not self.companions
                or family != self._companion_family
                or len(self.companions[-1]) + len(method) > self._line_budget
            ):
                self.companions.append([])
                self._companion_family = family
            self.companions[-1].extend(method)
            self.companion_by_method[name] = (
                f"GeneratedSdkDispatcherCompanion{len(self.companions) - 1}"
            )

    def render_source(self) -> str:
        """Bind relocated helper call sites and append companion class declarations."""
        source = "\n".join(self.lines)
        for method_name, companion in self.companion_by_method.items():
            # Helper families are emitted unqualified, so bind the relocated ones at their call sites.
            source = source.replace(f"{method_name}(", f"{companion}.{method_name}(")
        for index, block in enumerate(self.companions):
            source += (
                "\n/**\n"
                f" * Generated constant-pool companion {index + 1} of {len(self.companions)} for"
                " {@code GeneratedSdkDispatcher}. The dispatch surface is spread over companion classes"
                " so no generated class approaches the JVM constant-pool limit.\n"
                " */\n"
                '@SuppressWarnings({"unchecked", "rawtypes", "deprecation", "removal"})\n'
                f"final class GeneratedSdkDispatcherCompanion{index} {{\n"
                "\n" + "\n".join(block) + "}\n"
            )
        return source


def _collect_type_descriptors(
    admitted_classes: list[ClassInfo],
    members: list[AdmittedMember],
) -> tuple[
    list[ClassInfo],
    dict[str, list[ResolvedTypeDescriptor]],
    dict[ResolvedTypeDescriptor, int],
    list[ResolvedTypeDescriptor],
]:
    """Pre-resolve record component descriptors and deduplicate parameterized type descriptors."""
    admitted_by_name = {c.name: c for c in admitted_classes}
    record_classes = [
        c
        for c in admitted_classes
        if c.is_record and descriptor_allowed_for_record(c, admitted_classes)
    ]
    record_comp_descriptors: dict[str, list[ResolvedTypeDescriptor]] = {}
    descriptor_index: dict[ResolvedTypeDescriptor, int] = {}
    ordered_descriptors: list[ResolvedTypeDescriptor] = []

    def register_descriptor(desc: ResolvedTypeDescriptor) -> int:
        """Assign and return a stable table index for a parameterized type descriptor."""
        existing = descriptor_index.get(desc)
        if existing is not None:
            return existing
        idx = len(ordered_descriptors)
        descriptor_index[desc] = idx
        ordered_descriptors.append(desc)
        return idx

    for m in members:
        for p_desc in m.param_type_descriptors:
            if p_desc.is_parameterized:
                register_descriptor(p_desc)

    for rc in record_classes:
        rc_type_env = resolve_class_type_env(rc, admitted_by_name)
        resolved_comps: list[ResolvedTypeDescriptor] = []
        for comp in rc.attributes.record_components:
            if comp.attributes.signature:
                comp_desc = resolve_sig_type(
                    parse_strict_field_signature(comp.attributes.signature),
                    rc_type_env,
                    by_name=admitted_by_name,
                )
            else:
                t, _ = parse_type(comp.descriptor)
                comp_desc = ResolvedTypeDescriptor(t)
            if comp_desc.is_parameterized:
                register_descriptor(comp_desc)
            resolved_comps.append(comp_desc)
        record_comp_descriptors[rc.name] = resolved_comps

    return record_classes, record_comp_descriptors, descriptor_index, ordered_descriptors


def _emit_dispatcher_header(
    lines: list[str],
    members: list[AdmittedMember],
    table_hash: str,
) -> None:
    """Emit package header, imports, ``Candidate`` record, and top-level dispatcher fields."""
    lines.append("package dev.turboism.script.gateway;")
    lines.append("")
    lines.append("import java.util.Arrays;")
    lines.append("import java.util.LinkedHashMap;")
    lines.append("import java.util.List;")
    lines.append("import java.util.Map;")
    lines.append("import java.util.Objects;")
    lines.append("")
    lines.append("/**")
    lines.append(" * Generated overload candidate carried by the dispatch index tables.")
    lines.append(" */")
    lines.append("record Candidate(int methodId, Class<?>[] paramTypes) {}")
    lines.append("")
    lines.append("/**")
    lines.append(
        " * Build-time generated zero-reflection static dispatch table for the public {@code :sdk} surface."
    )
    lines.append(" */")
    lines.append('@SuppressWarnings({"unchecked", "rawtypes", "deprecation", "removal"})')
    lines.append("public final class GeneratedSdkDispatcher implements SdkDispatchTable {")
    lines.append("")
    lines.append("    /** Shared stateless singleton dispatcher. */")
    lines.append(
        "    public static final GeneratedSdkDispatcher INSTANCE = new GeneratedSdkDispatcher();"
    )
    lines.append("")
    lines.append("    /** Total admitted SDK callable members. */")
    lines.append(f"    public static final int MEMBER_COUNT = {len(members)};")
    lines.append("")
    lines.append(
        "    /** Deterministic SHA-256 hex digest of the ordered canonical member keys. */"
    )
    lines.append(f'    public static final String TABLE_HASH = "{table_hash}";')
    lines.append("")
    lines.append(
        "    private static final Map<String, Candidate[]> OVERLOAD_INDEX = buildOverloadIndex();"
    )
    lines.append(
        "    private static final Map<String, Integer> SIGNATURE_INDEX = buildSignatureIndex();"
    )
    lines.append("    private static final Map<String, Class<?>> SDK_CLASSES = buildClassIndex();")
    lines.append("    static final SdkTypeDescriptor[] TYPE_DESCRIPTORS = buildTypeDescriptors();")
    lines.append("")
    lines.append("    private GeneratedSdkDispatcher() {}")
    lines.append("")


def _emit_type_descriptors(
    emitter: _JavaCompanionEmitter,
    ordered_descriptors: list[ResolvedTypeDescriptor],
) -> None:
    """Emit ``buildTypeDescriptors`` and its companion population chunks."""
    lines = emitter.lines
    num_desc_chunks = (len(ordered_descriptors) + _DESC_CHUNK_SIZE - 1) // _DESC_CHUNK_SIZE
    lines.append("    private static SdkTypeDescriptor[] buildTypeDescriptors() {")
    lines.append(
        f"        final SdkTypeDescriptor[] descriptors = new SdkTypeDescriptor[{len(ordered_descriptors)}];"
    )
    for idx in range(num_desc_chunks):
        lines.append(f"        populateTypeDescriptors{idx}(descriptors);")
    lines.append("        return descriptors;")
    lines.append("    }")
    lines.append("")
    companion_start = len(lines)
    for idx in range(num_desc_chunks):
        sub = ordered_descriptors[idx * _DESC_CHUNK_SIZE : (idx + 1) * _DESC_CHUNK_SIZE]
        lines.append(
            f"    private static void populateTypeDescriptors{idx}(final SdkTypeDescriptor[] descriptors) {{"
        )
        for offset, desc in enumerate(sub):
            tid = idx * _DESC_CHUNK_SIZE + offset
            lines.append(f"        descriptors[{tid}] = {render_type_descriptor_expr(desc)};")
        lines.append("    }")
        lines.append("")
    emitter.adopt("type-descriptors", emitter.detach(companion_start))


def _emit_invoke_case(
    lines: list[str],
    m: AdmittedMember,
    descriptor_index: dict[ResolvedTypeDescriptor, int],
) -> None:
    """Emit one ``case <methodId>`` arm inside ``invokeChunk*``."""
    lines.append(f"            case {m.method_id} -> {{")
    arg_exprs: list[str] = []
    for p_idx, p_type in enumerate(m.params):
        p_desc = m.param_type_descriptors[p_idx]
        if p_desc.is_parameterized:
            tid = descriptor_index[p_desc]
            arg_exprs.append(
                f"({p_type.java_source_name}) bridge.fromWire(args[{p_idx}], TYPE_DESCRIPTORS[{tid}])"
            )
        elif p_type.array_dims == 0 and p_type.base_kind in "ZBSCIJFD":
            arg_exprs.append(
                f"({p_type.java_source_name}) bridge.fromWire(args[{p_idx}], {p_type.java_boxed_name}.class)"
            )
        else:
            arg_exprs.append(f"bridge.fromWire(args[{p_idx}], {p_type.java_class_literal})")
    joined_args = ", ".join(arg_exprs)
    if m.is_field_getter:
        call_expr = f"{m.owner_java}.{m.name}"
    elif m.is_constructor:
        call_expr = f"new {m.owner_java}({joined_args})"
    elif m.is_static:
        call_expr = f"{m.owner_java}.{m.name}({joined_args})"
    else:
        call_expr = f'(({m.owner_java}) Objects.requireNonNull(receiver, "receiver")).{m.name}({joined_args})'

    # Handle EventSubscriberHandler#handle throwing Throwable
    throws_throwable = (
        m.owner_internal == "dev/turboism/sdk/event/EventSubscriberHandler" and m.name == "handle"
    )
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
        if (
            not m.is_constructor
            and m.return_type.base_kind == "V"
            and m.return_type.array_dims == 0
        ):
            lines.append(f"                {call_expr};")
            lines.append("                return null;")
        else:
            lines.append(f"                return {call_expr};")
    lines.append("            }")


def _emit_invoke_dispatch(
    emitter: _JavaCompanionEmitter,
    members: list[AdmittedMember],
    descriptor_index: dict[ResolvedTypeDescriptor, int],
) -> None:
    """Emit the top-level ``invoke`` router and companion ``invokeChunk*`` switch methods."""
    lines = emitter.lines
    lines.append("    @Override")
    lines.append("    public Object invoke(")
    lines.append("            final int methodId,")
    lines.append("            final Object receiver,")
    lines.append("            final Object[] args,")
    lines.append("            final SdkValueBridge bridge)")
    lines.append("            throws Exception {")
    lines.append('        Objects.requireNonNull(args, "args");')
    lines.append('        Objects.requireNonNull(bridge, "bridge");')
    if not members:
        lines.append(
            '        throw new IllegalArgumentException("Unknown SDK methodId: " + methodId);'
        )
    else:
        lines.append(f"        switch (methodId / {_INVOKE_CHUNK_SIZE}) {{")
        num_chunks = (len(members) + _INVOKE_CHUNK_SIZE - 1) // _INVOKE_CHUNK_SIZE
        for chunk_idx in range(num_chunks):
            lines.append(f"            case {chunk_idx} -> {{")
            lines.append(
                f"                return invokeChunk{chunk_idx}(methodId, receiver, args, bridge);"
            )
            lines.append("            }")
        lines.append(
            '            default -> throw new IllegalArgumentException("Unknown SDK methodId: " + methodId);'
        )
        lines.append("        }")
    lines.append("    }")
    lines.append("")

    companion_start = len(lines)
    for chunk_idx in range((len(members) + _INVOKE_CHUNK_SIZE - 1) // _INVOKE_CHUNK_SIZE):
        slice_members = members[
            chunk_idx * _INVOKE_CHUNK_SIZE : (chunk_idx + 1) * _INVOKE_CHUNK_SIZE
        ]
        lines.append(f"    private static Object invokeChunk{chunk_idx}(")
        lines.append("            final int methodId,")
        lines.append("            final Object receiver,")
        lines.append("            final Object[] args,")
        lines.append("            final SdkValueBridge bridge)")
        lines.append("            throws Exception {")
        lines.append("        switch (methodId) {")
        for m in slice_members:
            _emit_invoke_case(lines, m, descriptor_index)
        lines.append(
            '            default -> throw new IllegalArgumentException("Unknown SDK methodId: " + methodId);'
        )
        lines.append("        }")
        lines.append("    }")
        lines.append("")
    emitter.adopt("invoke-chunks", emitter.detach(companion_start))


def _emit_member_bitset(
    lines: list[str],
    members: list[AdmittedMember],
    field_name: str,
    method_name: str,
    predicate: Callable[[AdmittedMember], bool],
) -> None:
    """Emit a packed ``long[]`` member bitset constant and its boolean lookup method."""
    words = [0] * ((len(members) + 63) // 64 or 1)
    for m in members:
        if predicate(m):
            words[m.method_id // 64] |= 1 << (m.method_id % 64)
    word_literals = ", ".join(
        f"0x{w & 0xFFFFFFFFFFFFFFFF:016X}L"
        if w < (1 << 63)
        else f"0x{(w - (1 << 64)) & 0xFFFFFFFFFFFFFFFF:016X}L"
        for w in words
    )
    lines.append(f"    private static final long[] {field_name} = new long[] {{{word_literals}}};")
    lines.append("")
    lines.append("    @Override")
    lines.append(f"    public boolean {method_name}(final int methodId) {{")
    lines.append("        if (methodId < 0 || methodId >= MEMBER_COUNT) {")
    lines.append("            return false;")
    lines.append("        }")
    lines.append(f"        return ({field_name}[methodId >>> 6] & (1L << (methodId & 63))) != 0L;")
    lines.append("    }")
    lines.append("")


def _emit_member_name_tables(
    emitter: _JavaCompanionEmitter,
    members: list[AdmittedMember],
) -> None:
    """Emit chunked ``MEMBER_NAMES`` and ``OWNER_BINARY_NAMES`` lookup tables."""
    lines = emitter.lines
    num_name_chunks = (len(members) + _NAME_CHUNK_SIZE - 1) // _NAME_CHUNK_SIZE

    lines.append("    private static final String[] MEMBER_NAMES = buildMemberNames();")
    lines.append("")
    lines.append("    private static String[] buildMemberNames() {")
    lines.append("        final String[] names = new String[MEMBER_COUNT];")
    for idx in range(num_name_chunks):
        lines.append(f"        populateMemberNames{idx}(names);")
    lines.append("        return names;")
    lines.append("    }")
    lines.append("")
    companion_start = len(lines)
    for idx in range(num_name_chunks):
        name_sub = members[idx * _NAME_CHUNK_SIZE : (idx + 1) * _NAME_CHUNK_SIZE]
        lines.append(f"    private static void populateMemberNames{idx}(final String[] names) {{")
        for m in name_sub:
            lines.append(f'        names[{m.method_id}] = "{m.name}";')
        lines.append("    }")
        lines.append("")
    emitter.adopt("member-names", emitter.detach(companion_start))
    lines.append("    @Override")
    lines.append("    public String memberName(final int methodId) {")
    lines.append("        if (methodId < 0 || methodId >= MEMBER_COUNT) {")
    lines.append('            return "";')
    lines.append("        }")
    lines.append("        return MEMBER_NAMES[methodId];")
    lines.append("    }")
    lines.append("")

    lines.append("    private static final String[] OWNER_BINARY_NAMES = buildOwnerBinaryNames();")
    lines.append("")
    lines.append("    private static String[] buildOwnerBinaryNames() {")
    lines.append("        final String[] owners = new String[MEMBER_COUNT];")
    for idx in range(num_name_chunks):
        lines.append(f"        populateOwnerBinaryNames{idx}(owners);")
    lines.append("        return owners;")
    lines.append("    }")
    lines.append("")
    companion_start = len(lines)
    for idx in range(num_name_chunks):
        owner_sub = members[idx * _NAME_CHUNK_SIZE : (idx + 1) * _NAME_CHUNK_SIZE]
        lines.append(
            f"    private static void populateOwnerBinaryNames{idx}(final String[] owners) {{"
        )
        for m in owner_sub:
            lines.append(f'        owners[{m.method_id}] = "{m.owner_binary}";')
        lines.append("    }")
        lines.append("")
    emitter.adopt("owner-binary-names", emitter.detach(companion_start))
    lines.append("    @Override")
    lines.append("    public String ownerBinaryName(final int methodId) {")
    lines.append("        if (methodId < 0 || methodId >= MEMBER_COUNT) {")
    lines.append('            return "";')
    lines.append("        }")
    lines.append("        return OWNER_BINARY_NAMES[methodId];")
    lines.append("    }")
    lines.append("")


def _emit_overload_and_signature_indexes(
    emitter: _JavaCompanionEmitter,
    members: list[AdmittedMember],
) -> None:
    """Emit overload resolvers, ``OVERLOAD_INDEX``, and ``SIGNATURE_INDEX`` builders."""
    lines = emitter.lines
    lines.append("    @Override")
    lines.append("    public int resolveMethodId(")
    lines.append("            final String ownerBinaryName,")
    lines.append("            final String memberName,")
    lines.append("            final Object[] args,")
    lines.append("            final SdkValueBridge bridge) {")
    lines.append(
        '        final Candidate[] candidates = OVERLOAD_INDEX.get(ownerBinaryName + "#" + memberName + "/" + args.length);'
    )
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
    lines.append("    @Override")
    lines.append("    public int resolveMethodId(")
    lines.append("            final String ownerBinaryName,")
    lines.append("            final String memberName,")
    lines.append("            final Class<?>... parameterTypes) {")
    lines.append(
        "        if (ownerBinaryName == null || memberName == null || parameterTypes == null) {"
    )
    lines.append("            return -1;")
    lines.append("        }")
    lines.append(
        '        final Candidate[] candidates = OVERLOAD_INDEX.get(ownerBinaryName + "#" + memberName + "/" + parameterTypes.length);'
    )
    lines.append("        if (candidates == null) {")
    lines.append("            return -1;")
    lines.append("        }")
    lines.append("        for (Candidate candidate : candidates) {")
    lines.append("            if (Arrays.equals(candidate.paramTypes(), parameterTypes)) {")
    lines.append("                return candidate.methodId();")
    lines.append("            }")
    lines.append("        }")
    lines.append("        return -1;")
    lines.append("    }")
    lines.append("")

    # Group overloads into chunks so no method exceeds JVM bytecode 64KB limit
    grouped: dict[str, list[AdmittedMember]] = defaultdict(list)
    for m in members:
        if m.is_field_getter:
            continue
        key = f"{m.owner_binary}#{m.name}/{len(m.params)}"
        grouped[key].append(m)
    grouped_items = sorted(grouped.items())
    num_idx_chunks = (len(grouped_items) + _INDEX_CHUNK_SIZE - 1) // _INDEX_CHUNK_SIZE
    lines.append("    private static Map<String, Candidate[]> buildOverloadIndex() {")
    lines.append(
        f"        final Map<String, Candidate[]> map = new LinkedHashMap<>({len(grouped_items) * 2 + 16});"
    )
    for idx in range(num_idx_chunks):
        lines.append(f"        populateOverloadChunk{idx}(map);")
    lines.append("        return Map.copyOf(map);")
    lines.append("    }")
    lines.append("")
    companion_start = len(lines)
    for idx in range(num_idx_chunks):
        group_sub = grouped_items[idx * _INDEX_CHUNK_SIZE : (idx + 1) * _INDEX_CHUNK_SIZE]
        lines.append(
            f"    private static void populateOverloadChunk{idx}(final Map<String, Candidate[]> map) {{"
        )
        for key, cand_list in group_sub:
            cands_src = ", ".join(
                f"new Candidate({c.method_id}, new Class<?>[] {{{', '.join(p.java_class_literal for p in c.params)}}})"
                for c in cand_list
            )
            lines.append(f'        map.put("{key}", new Candidate[] {{{cands_src}}});')
        lines.append("    }")
        lines.append("")
    emitter.adopt("overload-index", emitter.detach(companion_start))

    lines.append("    @Override")
    lines.append("    public String tableHash() {")
    lines.append("        return TABLE_HASH;")
    lines.append("    }")
    lines.append("")
    lines.append("    @Override")
    lines.append("    public int resolveMethodIdByKey(final String memberKey) {")
    lines.append("        if (memberKey == null) {")
    lines.append("            return -1;")
    lines.append("        }")
    lines.append("        return SIGNATURE_INDEX.getOrDefault(memberKey, -1);")
    lines.append("    }")
    lines.append("")
    num_sig_chunks = (len(members) + _SIG_CHUNK_SIZE - 1) // _SIG_CHUNK_SIZE
    lines.append("    private static Map<String, Integer> buildSignatureIndex() {")
    lines.append(
        f"        final Map<String, Integer> map = new LinkedHashMap<>({len(members) * 2 + 16});"
    )
    for idx in range(num_sig_chunks):
        lines.append(f"        populateSignatureChunk{idx}(map);")
    lines.append("        return Map.copyOf(map);")
    lines.append("    }")
    lines.append("")
    companion_start = len(lines)
    for idx in range(num_sig_chunks):
        sig_sub = members[idx * _SIG_CHUNK_SIZE : (idx + 1) * _SIG_CHUNK_SIZE]
        lines.append(
            f"    private static void populateSignatureChunk{idx}(final Map<String, Integer> map) {{"
        )
        for m in sig_sub:
            lines.append(f'        map.put("{canonical_member_key(m)}", {m.method_id});')
        lines.append("    }")
        lines.append("")
    emitter.adopt("signature-index", emitter.detach(companion_start))


def _emit_class_index(
    emitter: _JavaCompanionEmitter,
    admitted_classes: list[ClassInfo],
) -> None:
    """Emit ``SDK_CLASSES`` map builder and ``resolveSdkClass`` lookup."""
    lines = emitter.lines
    num_cls_chunks = (len(admitted_classes) + _CLASS_CHUNK_SIZE - 1) // _CLASS_CHUNK_SIZE
    lines.append("    private static Map<String, Class<?>> buildClassIndex() {")
    lines.append(
        f"        final Map<String, Class<?>> map = new LinkedHashMap<>({len(admitted_classes) * 2 + 16});"
    )
    for idx in range(num_cls_chunks):
        lines.append(f"        populateClassChunk{idx}(map);")
    lines.append("        return Map.copyOf(map);")
    lines.append("    }")
    lines.append("")
    companion_start = len(lines)
    for idx in range(num_cls_chunks):
        cls_sub = admitted_classes[idx * _CLASS_CHUNK_SIZE : (idx + 1) * _CLASS_CHUNK_SIZE]
        lines.append(
            f"    private static void populateClassChunk{idx}(final Map<String, Class<?>> map) {{"
        )
        for cls in cls_sub:
            bname = cls.name.replace("/", ".")
            jname = bname.replace("$", ".")
            lines.append(f'        map.put("{bname}", {jname}.class);')
        lines.append("    }")
        lines.append("")
    emitter.adopt("class-index", emitter.detach(companion_start))

    lines.append("    @Override")
    lines.append("    public Class<?> resolveSdkClass(final String binaryTypeName) {")
    lines.append("        final Class<?> resolved = SDK_CLASSES.get(binaryTypeName);")
    lines.append("        if (resolved == null) {")
    lines.append(
        '            throw new IllegalArgumentException("Disallowed or unknown SDK class: " + binaryTypeName);'
    )
    lines.append("        }")
    lines.append("        return resolved;")
    lines.append("    }")
    lines.append("")


def _emit_record_codecs(
    emitter: _JavaCompanionEmitter,
    record_classes: list[ClassInfo],
    record_comp_descriptors: dict[str, list[ResolvedTypeDescriptor]],
    descriptor_index: dict[ResolvedTypeDescriptor, int],
) -> None:
    """Emit zero-reflection record/enum wire encoders and decoders."""
    lines = emitter.lines
    num_rec_chunks = (len(record_classes) + _REC_CHUNK_SIZE - 1) // _REC_CHUNK_SIZE
    lines.append("    @Override")
    lines.append(
        "    public Object tryEncodeRecord(final Object value, final SdkValueBridge bridge) throws Exception {"
    )
    lines.append("        if (!(value instanceof Record)) {")
    lines.append("            return null;")
    lines.append("        }")
    lines.append("        final String typeName = value.getClass().getName();")
    for idx in range(num_rec_chunks):
        lines.append(
            f"        final Object encoded{idx} = tryEncodeRecordChunk{idx}(typeName, value, bridge);"
        )
        lines.append(f"        if (encoded{idx} != null) {{")
        lines.append(f"            return encoded{idx};")
        lines.append("        }")
    lines.append("        return null;")
    lines.append("    }")
    lines.append("")

    companion_start = len(lines)
    for idx in range(num_rec_chunks):
        rec_sub = record_classes[idx * _REC_CHUNK_SIZE : (idx + 1) * _REC_CHUNK_SIZE]
        lines.append(f"    private static Object tryEncodeRecordChunk{idx}(")
        lines.append(
            "            final String typeName, final Object value, final SdkValueBridge bridge) throws Exception {"
        )
        lines.append("        switch (typeName) {")
        for rc in rec_sub:
            bname = rc.name.replace("/", ".")
            jname = bname.replace("$", ".")
            comps = rc.attributes.record_components
            lines.append(f'            case "{bname}" -> {{')
            lines.append(f"                final {jname} rec = ({jname}) value;")
            lines.append(
                f"                final Map<String, Object> fields = new LinkedHashMap<>({len(comps) * 2 + 2});"
            )
            for comp in comps:
                snake_comp = to_snake_case(comp.name)
                lines.append(
                    f'                fields.put("{snake_comp}", bridge.toWire(rec.{comp.name}()));'
                )
            lines.append("                final Map<String, Object> wire = new LinkedHashMap<>(4);")
            lines.append(f'                wire.put("$r", "{bname}");')
            lines.append('                wire.put("f", fields);')
            lines.append("                return wire;")
            lines.append("            }")
        lines.append("            default -> {")
        lines.append("                return null;")
        lines.append("            }")
        lines.append("        }")
        lines.append("    }")
        lines.append("")
    emitter.adopt("record-encode", emitter.detach(companion_start))

    lines.append("    @Override")
    lines.append("    public Object decodeValueType(")
    lines.append(
        "            final String binaryTypeName, final Object wirePayload, final SdkValueBridge bridge)"
    )
    lines.append("            throws Exception {")
    lines.append("        final Class<?> cls = SDK_CLASSES.get(binaryTypeName);")
    lines.append(
        "        if (cls != null && cls.isEnum() && wirePayload instanceof String constantName) {"
    )
    lines.append(
        "            return Enum.valueOf((Class<? extends Enum>) cls.asSubclass(Enum.class), constantName);"
    )
    lines.append("        }")
    lines.append("        if (wirePayload instanceof Map<?, ?> fieldMap) {")
    for idx in range(num_rec_chunks):
        lines.append(
            f"            final Object decoded{idx} = tryDecodeRecordChunk{idx}(binaryTypeName, fieldMap, bridge);"
        )
        lines.append(f"            if (decoded{idx} != null) {{")
        lines.append(f"                return decoded{idx};")
        lines.append("            }")
    lines.append("        }")
    lines.append(
        '        throw new IllegalArgumentException("Cannot decode SDK value type: " + binaryTypeName);'
    )
    lines.append("    }")
    lines.append("")

    companion_start = len(lines)
    for idx in range(num_rec_chunks):
        dec_sub = record_classes[idx * _REC_CHUNK_SIZE : (idx + 1) * _REC_CHUNK_SIZE]
        lines.append(f"    private static Object tryDecodeRecordChunk{idx}(")
        lines.append(
            "            final String typeName, final Map<?, ?> fields, final SdkValueBridge bridge)"
        )
        lines.append("            throws Exception {")
        lines.append("        switch (typeName) {")
        for rc in dec_sub:
            bname = rc.name.replace("/", ".")
            jname = bname.replace("$", ".")
            comps = rc.attributes.record_components
            lines.append(f'            case "{bname}" -> {{')
            ctor_args: list[str] = []
            comp_descs = record_comp_descriptors[rc.name]
            for c_idx, comp in enumerate(comps):
                snake_comp = to_snake_case(comp.name)
                t, _ = parse_type(comp.descriptor)
                comp_desc = comp_descs[c_idx]
                raw_expr = f'fields.containsKey("{snake_comp}") ? fields.get("{snake_comp}") : fields.get("{comp.name}")'
                if comp_desc.is_parameterized:
                    tid = descriptor_index[comp_desc]
                    ctor_args.append(
                        f"({t.java_source_name}) bridge.fromWire({raw_expr}, TYPE_DESCRIPTORS[{tid}])"
                    )
                elif t.array_dims == 0 and t.base_kind in "ZBSCIJFD":
                    ctor_args.append(
                        f"({t.java_source_name}) bridge.fromWire({raw_expr}, {t.java_boxed_name}.class)"
                    )
                else:
                    ctor_args.append(f"bridge.fromWire({raw_expr}, {t.java_class_literal})")
            lines.append(f"                return new {jname}({', '.join(ctor_args)});")
            lines.append("            }")
        lines.append("            default -> {")
        lines.append("                return null;")
        lines.append("            }")
        lines.append("        }")
        lines.append("    }")
    emitter.adopt("record-decode", emitter.detach(companion_start))


def render_java_dispatcher(
    admitted_classes: list[ClassInfo],
    members: list[AdmittedMember],
    output_file: Path,
) -> None:
    """Render the static zero-reflection ``GeneratedSdkDispatcher.java`` source file."""
    table_hash = compute_dispatch_table_hash(members)
    facade = sys.modules.get("generate_python_sdk")
    line_budget = (
        getattr(facade, "JAVA_COMPANION_LINE_BUDGET", JAVA_COMPANION_LINE_BUDGET)
        if facade is not None
        else JAVA_COMPANION_LINE_BUDGET
    )
    # The generated tables and dispatch case bodies cost about one constant-pool entry per emitted
    # line, and one class cannot exceed 65_534 entries. Bulky helper families are therefore emitted
    # into bounded companion classes in this same file: each class keeps its own pool, the split
    # follows the SDK surface automatically, and the public dispatcher entry points stay unchanged.
    emitter = _JavaCompanionEmitter(line_budget)
    record_classes, record_comp_descriptors, descriptor_index, ordered_descriptors = (
        _collect_type_descriptors(admitted_classes, members)
    )

    _emit_dispatcher_header(emitter.lines, members, table_hash)
    _emit_type_descriptors(emitter, ordered_descriptors)
    _emit_invoke_dispatch(emitter, members, descriptor_index)
    _emit_member_bitset(
        emitter.lines, members, "UI_THREAD_BITS", "requiresUiThread", lambda m: m.requires_ui_thread
    )
    _emit_member_bitset(
        emitter.lines,
        members,
        "FORBIDS_UI_THREAD_BITS",
        "forbidsUiThread",
        lambda m: m.forbids_ui_thread,
    )
    _emit_member_bitset(
        emitter.lines, members, "READ_ONLY_BITS", "isReadOnly", lambda m: m.is_read_only
    )
    _emit_member_bitset(
        emitter.lines, members, "STATIC_CALL_BITS", "isStaticCall", lambda m: m.is_static
    )
    _emit_member_name_tables(emitter, members)
    _emit_overload_and_signature_indexes(emitter, members)
    _emit_class_index(emitter, admitted_classes)
    _emit_record_codecs(emitter, record_classes, record_comp_descriptors, descriptor_index)

    emitter.lines.append("}")
    emitter.lines.append("")

    output_file.parent.mkdir(parents=True, exist_ok=True)
    output_file.write_text(emitter.render_source(), encoding="utf-8")
