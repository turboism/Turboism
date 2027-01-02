#!/usr/bin/env python3
"""Build-time zero-reflection Java source generator for Cubism entity permission wrappers.

Reads the canonical ``sdk-permission-policy.json`` contract and compiled ``:sdk`` bytecode to emit
the standalone ``PermissionChecked*.java`` entity wrapper classes under
``build/generated/sources/permission-wrappers/java/main/dev/turboism/adapter/cubism/permission/``.
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path
from typing import Any

REPO_ROOT = Path(__file__).resolve().parent.parent
SDK_API_DIR = REPO_ROOT / "scripts" / "sdk-api"
if str(SDK_API_DIR) not in sys.path:
    sys.path.insert(0, str(SDK_API_DIR))

import sdk_api_baseline_parse as bp  # noqa: E402

ACC_PUBLIC = 0x0001
ACC_STATIC = 0x0008
ACC_BRIDGE = 0x0040
ACC_SYNTHETIC = 0x1000

PERM_ID_TO_CALL = {
    "turboism.cubism.model.read": "requireModelRead",
    "turboism.cubism.model.write": "requireModelWrite",
    "turboism.file.read": "requireFileRead",
    "turboism.file.write": "requireFileWrite",
}

PRIMITIVE_NAMES = {
    "V": "void",
    "Z": "boolean",
    "B": "byte",
    "C": "char",
    "S": "short",
    "I": "int",
    "J": "long",
    "F": "float",
    "D": "double",
}

WRAP_RETURN_INTERFACE = {
    "PermissionCheckedAnimationAttribute": "dev.turboism.sdk.cubism.model.AnimationAttribute",
    "PermissionCheckedAnimationDocument": "dev.turboism.sdk.cubism.model.AnimationDocument",
    "PermissionCheckedAnimationFormAnimation": "dev.turboism.sdk.cubism.model.AnimationFormAnimation",
    "PermissionCheckedAnimationParameterGroup": "dev.turboism.sdk.cubism.model.AnimationParameterGroup",
    "PermissionCheckedAnimationScene": "dev.turboism.sdk.cubism.model.AnimationScene",
    "PermissionCheckedAnimationTrack": "dev.turboism.sdk.cubism.model.AnimationTrack",
    "PermissionCheckedPart": "dev.turboism.sdk.cubism.model.Part",
}


class _SigReader:
    """Minimal JVM generic signature / descriptor parser rendering valid Java type syntax."""

    def __init__(self, text: str) -> None:
        self.text = text
        self.pos = 0

    def peek(self) -> str:
        """Return the current signature character without advancing the cursor."""
        return self.text[self.pos] if self.pos < len(self.text) else ""

    def consume(self, expected: str) -> None:
        """Consume ``expected`` at the cursor or raise ``ValueError``."""
        if self.peek() != expected:
            raise ValueError(f"Expected '{expected}' at {self.pos} in {self.text!r}")
        self.pos += 1

    def parse_type(self) -> str:
        """Parse one JVM type signature or descriptor into Java type syntax."""
        ch = self.peek()
        if ch in PRIMITIVE_NAMES:
            self.pos += 1
            return PRIMITIVE_NAMES[ch]
        if ch == "[":
            self.pos += 1
            return self.parse_type() + "[]"
        if ch == "T":
            self.pos += 1
            end = self.text.index(";", self.pos)
            name = self.text[self.pos : end]
            self.pos = end + 1
            return name
        if ch == "L":
            return self.parse_class_type()
        raise ValueError(f"Unexpected signature char '{ch}' at {self.pos} in {self.text!r}")

    def parse_class_type(self) -> str:
        """Parse a JVM class type signature (``L...;``) including nested types and type arguments."""
        self.consume("L")
        parts: list[str] = []
        while True:
            start = self.pos
            while self.pos < len(self.text) and self.text[self.pos] not in (";", "<", "."):
                self.pos += 1
            segment = self.text[start : self.pos].replace("/", ".").replace("$", ".")
            if self.peek() == "<":
                type_args = self.parse_type_args()
                segment = f"{segment}<{', '.join(type_args)}>"
            parts.append(segment)
            if self.peek() == ".":
                self.pos += 1
                continue
            self.consume(";")
            break
        return ".".join(parts)

    def parse_type_args(self) -> list[str]:
        """Parse a generic type argument list (``<...>``) into Java type argument strings."""
        self.consume("<")
        args: list[str] = []
        while self.peek() != ">":
            ch = self.peek()
            if ch == "*":
                self.pos += 1
                args.append("?")
            elif ch == "+":
                self.pos += 1
                args.append("? extends " + self.parse_type())
            elif ch == "-":
                self.pos += 1
                args.append("? super " + self.parse_type())
            else:
                args.append(self.parse_type())
        self.consume(">")
        return args

    def parse_method(self) -> tuple[str, list[str], str, list[str]]:
        """Parse a JVM method signature into ``(type_params, param_types, return_type, throws)``."""
        type_params = ""
        if self.peek() == "<":
            type_params = self.parse_formal_type_params()
        self.consume("(")
        params: list[str] = []
        while self.peek() != ")":
            params.append(self.parse_type())
        self.consume(")")
        ret = self.parse_type()
        throws_list: list[str] = []
        while self.peek() == "^":
            self.pos += 1
            throws_list.append(self.parse_type())
        return type_params, params, ret, throws_list

    def parse_formal_type_params(self) -> str:
        """Parse formal method type parameters (``<T:Bound>``) into a Java type-parameter prefix."""
        self.consume("<")
        params: list[str] = []
        while self.peek() != ">":
            colon = self.text.index(":", self.pos)
            name = self.text[self.pos : colon]
            self.pos = colon
            bounds: list[str] = []
            while self.peek() == ":":
                self.pos += 1
                if self.peek() in (":", ">"):
                    continue
                bound = self.parse_type()
                if bound != "java.lang.Object":
                    bounds.append(bound)
            if bounds:
                params.append(f"{name} extends {' & '.join(bounds)}")
            else:
                params.append(name)
        self.consume(">")
        return f"<{', '.join(params)}> "


def _parse_method_signature(method: Any) -> tuple[str, list[str], str, list[str]]:
    attrs = method.attributes
    sig = getattr(attrs, "signature", None)
    raw = sig if sig else method.descriptor
    type_params, param_types, ret_type, sig_throws = _SigReader(raw).parse_method()
    throws_types = sig_throws
    exceptions = getattr(attrs, "exceptions", None)
    if not throws_types and exceptions:
        throws_types = [exc.replace("/", ".").replace("$", ".") for exc in exceptions]
    return type_params, param_types, ret_type, throws_types


def _extract_param_names(method: Any, count: int) -> list[str]:
    # Deterministic synthetic parameter names (arg0, arg1, ...) avoid reliance on debug tables.
    return [f"arg{i}" for i in range(count)]


def _normalize_subject_expr(expr: str, target_field: str) -> str:
    # Ensure standalone id() calls target the delegate when needed
    expr = re.sub(r"(?<!\.)\bid\(\)\.value\(\)", f"{target_field}.id().value()", expr)
    return expr


def _render_wrap_return(expr: str, wrap_return: str, target_field: str) -> str:
    if wrap_return.startswith("Optional<") and wrap_return.endswith(">"):
        inner = wrap_return[len("Optional<") : -1]
        iface = WRAP_RETURN_INTERFACE[inner]
        return f"{expr}.map(item -> ({iface}) new {inner}(facade, item))"
    if wrap_return.startswith("List<") and wrap_return.endswith(">"):
        inner = wrap_return[len("List<") : -1]
        iface = WRAP_RETURN_INTERFACE[inner]
        return f"{expr}.stream().map(item -> ({iface}) new {inner}(facade, item)).toList()"
    return f"new {wrap_return}(facade, {expr})"


def _render_method(
    entity_api: str,
    ctor_kind: str,
    method_info: Any,
    policy_entry: dict[str, Any],
) -> str:
    type_params, param_types, ret_type, throws_types = _parse_method_signature(method_info)
    param_names = _extract_param_names(method_info, len(param_types))
    params_sig = ", ".join(f"final {t} {n}" for t, n in zip(param_types, param_names, strict=True))
    throws_clause = f" throws {', '.join(throws_types)}" if throws_types else ""
    is_deprecated = any(
        ann.descriptor == "Ljava/lang/Deprecated;"
        for ann in getattr(method_info.attributes, "visible_annotations", ())
    )
    deprecated_line = "    @Deprecated\n" if is_deprecated else ""
    header = f"    @Override\n{deprecated_line}    public {type_params}{ret_type} {method_info.name}({params_sig}){throws_clause} {{"

    target_field = (
        "warp"
        if ctor_kind == "WARP_DEFORMER"
        else ("rotation" if ctor_kind == "ROTATION_DEFORMER" else "delegate")
    )
    owner_field = (
        "owner"
        if ctor_kind in ("FACADE_ANIM_OWNER_DELEGATE", "FACADE_OWNER_DELEGATE")
        and entity_api.endswith(".Part")
        else ("owner" if ctor_kind == "FACADE_ANIM_OWNER_DELEGATE" else "wrapperOwner")
    )

    hook_kind = policy_entry.get("hook")
    if hook_kind:
        hook_class = (
            "PermissionCheckedKeyformHooks"
            if hook_kind == "keyform"
            else "PermissionCheckedEntityHooks"
        )
        call_args = ["facade"]
        if hook_kind == "entity" and method_info.name == "setParent":
            call_args.append(owner_field)
        elif ctor_kind == "FACADE_SUBJECT_DELEGATE":
            call_args.append("subject")
        call_args.append(target_field)
        call_args.extend(param_names)
        call = f"{hook_class}.{method_info.name}({', '.join(call_args)});"
        stmt = f"        {call}" if ret_type == "void" else f"        return {call}"
        return f"{header}\n{stmt}\n    }}"

    lines: list[str] = []
    op_id = policy_entry["operationId"]

    if policy_entry.get("readOnlyProbe"):
        lines.append(
            f'        return facade.probeOrdinaryKeyformWriteSupport("{op_id}", {target_field}::{method_info.name});'
        )
        return f"{header}\n" + "\n".join(lines) + "\n    }"

    for perm_id in policy_entry["requiredAllPermissions"]:
        perm_call = PERM_ID_TO_CALL.get(perm_id)
        if perm_call is None:
            raise ValueError(
                f"Unsupported entity permission ID {perm_id!r} on {entity_api}#{method_info.name}"
            )
        lines.append(f'        facade.{perm_call}("{op_id}");')

    # Handle nonNullParams & unwrapParams
    # Map original param positions via policy metadata (nonNullParams / unwrapParams may reference
    # original Java param names; if present, map by position when count==1 or emit null checks on all ref params).
    # For generated methods, nonNullParams/unwrapParams are recorded as indices or names — let's handle both!
    effective_args = list(param_names)
    non_null_params = policy_entry.get("nonNullParams", [])
    if non_null_params:
        # Resolve parameter indices: support {"index": i, "name": label}, ints, or positional fallback
        for idx, item in enumerate(non_null_params):
            if isinstance(item, dict):
                p_idx = int(item["index"])
                label = str(item["name"])
            elif isinstance(item, int):
                p_idx = item
                label = param_names[p_idx]
            else:
                p_idx = idx if idx < len(param_names) else 0
                label = str(item)
            lines.append(f'        Objects.requireNonNull({param_names[p_idx]}, "{label}");')

    unwrap_params = policy_entry.get("unwrapParams", {})
    if unwrap_params:
        for idx, (key, fn_name) in enumerate(unwrap_params.items()):
            p_idx = int(key) if key.isdigit() else (idx if idx < len(param_names) else 0)
            p_type = param_types[p_idx]
            p_name = param_names[p_idx]
            unwrapped_var = f"unwrapped{p_idx}"
            if fn_name == "unwrapDrawable":
                lines.append(
                    f"        final {p_type} {unwrapped_var} = PermissionCheckedUnwrappers.{fn_name}({p_name});"
                )
            else:
                lines.append(
                    f"        final {p_type} {unwrapped_var} = PermissionCheckedUnwrappers.{fn_name}({owner_field}, {p_name});"
                )
            effective_args[p_idx] = unwrapped_var

    delegate_call = f"{target_field}.{method_info.name}({', '.join(effective_args)})"
    wrap_return = policy_entry.get("wrapReturn")
    semantic = policy_entry.get("semantic")

    if semantic is None:
        if ret_type == "void":
            lines.append(f"        {delegate_call};")
        elif wrap_return:
            lines.append(
                f"        return {_render_wrap_return(delegate_call, wrap_return, target_field)};"
            )
        else:
            lines.append(f"        return {delegate_call};")
        return f"{header}\n" + "\n".join(lines) + "\n    }"

    kind = semantic["kind"]
    op_enum = f"CubismOperation.{semantic['operation']}"
    subj_expr = _normalize_subject_expr(semantic["subject"], target_field)
    lifecycle = semantic.get("lifecycle")
    if lifecycle:
        coordinator = lifecycle["coordinator"]
        lc_method = lifecycle["method"]
        value_expr = lifecycle["valueExpr"] if "valueExpr" in lifecycle else effective_args[0]
        delegate_method = lifecycle.get("delegateMethod", method_info.name)
        lambda_expr = (
            f"() -> facade.{coordinator}.{lc_method}(this, {value_expr}, "
            f"{target_field}::{delegate_method})"
        )
    else:
        lambda_expr = f"() -> {delegate_call}"

    if kind == "runSemanticConfirmed":
        sem_call = f"facade.runSemanticConfirmed({op_enum}, {subj_expr}, {lambda_expr})"
    elif kind == "runSemantic":
        state_expr = semantic["state"]
        sem_call = f"facade.runSemantic({op_enum}, {subj_expr}, {state_expr}, {lambda_expr})"
    elif kind == "runSemanticComparingTo":
        state_expr = semantic["state"]
        final_state = semantic["finalState"]
        # Replace original param name with arg0 when single-arg setter compares to param
        if (
            len(param_names) == 1
            and re.fullmatch(r"[a-zA-Z_]\w*", final_state)
            and final_state not in ("true", "false", "null")
        ):
            final_state = param_names[0]
        sem_call = f"facade.runSemanticComparingTo({op_enum}, {subj_expr}, {state_expr}, {final_state}, {lambda_expr})"
    elif kind == "runSemanticWithOutcome":
        pred = semantic.get("confirmedPredicate")
        if pred:
            sem_call = (
                f"facade.runSemanticWithOutcome({op_enum}, {subj_expr}, {lambda_expr}, {pred})"
            )
        else:
            sem_call = f"facade.runSemanticWithOutcome({op_enum}, {subj_expr}, {lambda_expr})"
    elif kind == "runSemanticAsyncWithOutcome":
        sem_call = f"facade.runSemanticAsyncWithOutcome({op_enum}, {subj_expr}, {lambda_expr})"
    elif kind == "runVetoGuardedSemanticConfirmed":
        sem_call = f"facade.runVetoGuardedSemanticConfirmed({target_field}, {op_enum}, {subj_expr}, {lambda_expr})"
    elif kind == "runVetoGuardedSemantic":
        pred = semantic.get("confirmedPredicate")
        if pred:
            sem_call = f"facade.runVetoGuardedSemantic({target_field}, {op_enum}, {subj_expr}, {lambda_expr}, {pred})"
        else:
            sem_call = f"facade.runVetoGuardedSemantic({target_field}, {op_enum}, {subj_expr}, {lambda_expr})"
    elif kind == "runVetoGuardedSemanticAsync":
        sem_call = f"facade.runVetoGuardedSemanticAsync({target_field}, {op_enum}, {subj_expr}, {lambda_expr})"
    else:
        raise ValueError(f"Unsupported semantic kind {kind!r} on {entity_api}#{method_info.name}")

    erp = semantic.get("entityRenderingProperty")
    if erp:
        erp_kind = (
            "dev.turboism.sdk.cubism.modeling.EntityRenderingPropertyLifecycleEvent.EntityKind."
            + erp["entityKind"]
        )
        erp_op = (
            "dev.turboism.sdk.cubism.modeling.EntityRenderingPropertyLifecycleEvent.Operation."
            + erp["operation"]
        )
        lines.append(f"        final String targetId = {subj_expr};")
        sem_call = sem_call.replace(f", {subj_expr}, ", ", targetId, ", 1)
        lines.append(
            f"        facade.runEntityRenderingPropertyWrite({erp_kind}, {erp_op}, targetId, () -> {sem_call});"
        )
        return f"{header}\n" + "\n".join(lines) + "\n    }"

    if ret_type == "void":
        lines.append(f"        {sem_call};")
    elif wrap_return:
        lines.append(f"        return {_render_wrap_return(sem_call, wrap_return, target_field)};")
    else:
        lines.append(f"        return {sem_call};")

    return f"{header}\n" + "\n".join(lines) + "\n    }"


def _render_class_body(
    entity_entry: dict[str, Any],
    parsed_classes: dict[str, Any],
) -> str:
    api = entity_entry["api"]
    internal = api.replace(".", "/")
    cname = entity_entry["wrapperClass"]
    ctor_kind = entity_entry["wrapperCtor"]

    ci = parsed_classes.get(internal)
    if ci is None:
        raise ValueError(f"Entity interface {api} not found in compiled :sdk classes")

    methods = [
        m
        for m in ci.methods
        if (m.access & ACC_PUBLIC)
        and not (m.access & (ACC_STATIC | ACC_BRIDGE | ACC_SYNTHETIC))
        and m.name not in ("<init>", "<clinit>")
    ]
    if internal == "dev/turboism/sdk/cubism/model/Part":
        paa = parsed_classes["dev/turboism/sdk/cubism/model/PartAppearanceAccess"]
        methods.extend(
            m
            for m in paa.methods
            if (m.access & ACC_PUBLIC)
            and not (m.access & (ACC_STATIC | ACC_BRIDGE | ACC_SYNTHETIC))
        )

    # Index policy methods by (name, descriptor) and by name
    by_exact: dict[tuple[str, str], dict[str, Any]] = {}
    by_name: dict[str, dict[str, Any]] = {}
    for entry in entity_entry["methods"]:
        desc = entry.get("descriptor")
        if desc:
            by_exact[(entry["method"], desc)] = entry
        else:
            by_name[entry["method"]] = entry

    rendered_methods: list[str] = []
    matched_keys: set[tuple[str, str | None]] = set()
    for m in methods:
        policy_entry = by_exact.get((m.name, m.descriptor))
        if policy_entry is not None:
            matched_keys.add((m.name, m.descriptor))
        else:
            policy_entry = by_name.get(m.name)
            if policy_entry is None:
                raise ValueError(
                    f"Missing cubismEntities policy entry for {api}#{m.name}{m.descriptor}"
                )
            matched_keys.add((m.name, None))
        rendered_methods.append(_render_method(api, ctor_kind, m, policy_entry))

    # Fail closed on stale policy entries that no longer exist in :sdk bytecode
    for entry in entity_entry["methods"]:
        key = (entry["method"], entry.get("descriptor"))
        if key not in matched_keys:
            raise ValueError(f"Stale cubismEntities policy entry for {api}#{key[0]}{key[1] or ''}")

    if ctor_kind == "FACADE_DELEGATE":
        header = f"""final class {cname} implements {api} {{
    private final PermissionCheckedFacadeSupport facade;
    final {api} delegate;

    {cname}(final PermissionCheckedFacadeSupport facade, final {api} delegate) {{
        this.facade = Objects.requireNonNull(facade, "facade");
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }}"""
    elif ctor_kind == "FACADE_ANIM_OWNER_DELEGATE":
        header = f"""final class {cname} implements {api} {{
    private final PermissionCheckedFacadeSupport facade;
    final Object owner;
    final {api} delegate;

    {cname}(final PermissionCheckedFacadeSupport facade, final {api} delegate) {{
        this.facade = Objects.requireNonNull(facade, "facade");
        this.owner = facade.animationGraphOwner();
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }}"""
    elif ctor_kind == "FACADE_OWNER_DELEGATE":
        owner_field = "owner" if api.endswith(".Part") else "wrapperOwner"
        header = f"""final class {cname} implements {api} {{
    private final PermissionCheckedFacadeSupport facade;
    final Object {owner_field};
    final {api} delegate;

    {cname}(
            final PermissionCheckedFacadeSupport facade,
            final Object {owner_field},
            final {api} delegate) {{
        this.facade = facade;
        this.{owner_field} = Objects.requireNonNull({owner_field}, "{owner_field}");
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }}"""
    elif ctor_kind == "FACADE_OWNER_DELEGATE_OPEN":
        header = f"""class {cname} implements {api} {{
    protected final PermissionCheckedFacadeSupport facade;
    protected final Object wrapperOwner;
    protected final {api} delegate;

    {cname}(
            final PermissionCheckedFacadeSupport facade,
            final Object wrapperOwner,
            final {api} delegate) {{
        this.facade = facade;
        this.wrapperOwner = Objects.requireNonNull(wrapperOwner, "wrapperOwner");
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }}

    final boolean ownedBy(final Object owner) {{
        return wrapperOwner == owner;
    }}"""
    elif ctor_kind == "WARP_DEFORMER":
        header = f"""final class {cname} extends PermissionCheckedDeformer implements {api} {{
    final {api} warp;

    {cname}(
            final PermissionCheckedFacadeSupport facade,
            final Object wrapperOwner,
            final {api} warp) {{
        super(facade, wrapperOwner, warp);
        this.warp = warp;
    }}"""
    elif ctor_kind == "ROTATION_DEFORMER":
        header = f"""final class {cname} extends PermissionCheckedDeformer implements {api} {{
    final {api} rotation;

    {cname}(
            final PermissionCheckedFacadeSupport facade,
            final Object wrapperOwner,
            final {api} rotation) {{
        super(facade, wrapperOwner, rotation);
        this.rotation = rotation;
    }}"""
    elif ctor_kind == "FACADE_SUBJECT_DELEGATE":
        header = f"""final class {cname} implements {api} {{
    private final PermissionCheckedFacadeSupport facade;
    private final String subject;
    private final {api} delegate;

    {cname}(
            final PermissionCheckedFacadeSupport facade,
            final String subject,
            final {api} delegate) {{
        this.facade = Objects.requireNonNull(facade, "facade");
        this.subject = Objects.requireNonNull(subject, "subject");
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }}"""
    else:
        raise ValueError(f"Unsupported wrapperCtor {ctor_kind!r} on {api}")

    return header + "\n\n" + "\n\n".join(rendered_methods) + "\n}\n"


def generate_wrappers(sdk_classes_dir: Path, policy_path: Path, out_dir: Path) -> int:
    """Generate all standalone ``PermissionChecked*.java`` wrapper files from policy and bytecode."""
    items, _, _ = bp.load_parsed_classes(sdk_classes_dir, "dev/turboism/sdk/")
    parsed_classes = {pc.info.name: pc.info for pc in items}
    policy = json.loads(policy_path.read_text(encoding="utf-8"))

    pkg_dir = out_dir / "dev" / "turboism" / "adapter" / "cubism" / "permission"
    pkg_dir.mkdir(parents=True, exist_ok=True)

    # Group deformer subclasses into PermissionCheckedDeformer.java (preserving package layout)
    deformer_entries: dict[str, dict[str, Any]] = {}
    standalone_entries: list[dict[str, Any]] = []
    for entity in policy["cubismEntities"]:
        if "wrapperClass" not in entity:
            continue
        cname = entity["wrapperClass"]
        if cname in (
            "PermissionCheckedDeformer",
            "PermissionCheckedWarpDeformer",
            "PermissionCheckedRotationDeformer",
        ):
            deformer_entries[cname] = entity
        else:
            standalone_entries.append(entity)

    file_header = (
        "// GENERATED FILE — DO NOT EDIT. Generated by scripts/generate_permission_wrappers.py\n"
        "// from runtime/src/main/resources/dev/turboism/permissions/sdk-permission-policy.json.\n"
        "package dev.turboism.adapter.cubism.permission;\n\n"
        "import dev.turboism.sdk.cubism.event.CubismOperation;\n"
        "import java.util.Objects;\n\n"
    )

    written = 0
    expected_files: set[str] = set()
    for entity in standalone_entries:
        cname = entity["wrapperClass"]
        file_name = f"{cname}.java"
        expected_files.add(file_name)
        content = file_header + _render_class_body(entity, parsed_classes)
        target = pkg_dir / file_name
        if not target.exists() or target.read_text(encoding="utf-8") != content:
            target.write_text(content, encoding="utf-8")
        written += 1

    if deformer_entries:
        file_name = "PermissionCheckedDeformer.java"
        expected_files.add(file_name)
        parts = [
            _render_class_body(deformer_entries[name], parsed_classes)
            for name in (
                "PermissionCheckedDeformer",
                "PermissionCheckedWarpDeformer",
                "PermissionCheckedRotationDeformer",
            )
        ]
        content = file_header + "\n".join(parts)
        target = pkg_dir / file_name
        if not target.exists() or target.read_text(encoding="utf-8") != content:
            target.write_text(content, encoding="utf-8")
        written += 1

    # Sweep stale generated files
    for existing in pkg_dir.glob("*.java"):
        if existing.name not in expected_files:
            existing.unlink()

    return written


def main(argv: list[str] | None = None) -> int:
    """CLI entry point for build-time Cubism entity permission wrapper generation."""
    parser = argparse.ArgumentParser(
        description="Generate zero-reflection Cubism entity permission wrappers."
    )
    parser.add_argument(
        "--sdk-classes", required=True, type=Path, help="Compiled :sdk classes directory"
    )
    parser.add_argument(
        "--policy", required=True, type=Path, help="Path to sdk-permission-policy.json"
    )
    parser.add_argument(
        "--out-dir", required=True, type=Path, help="Generated Java source root directory"
    )
    args = parser.parse_args(argv)
    count = generate_wrappers(args.sdk_classes, args.policy, args.out_dir)
    print(f"Generated {count} permission-checked Cubism entity wrapper files in {args.out_dir}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
