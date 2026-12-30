"""Bytecode semantic verifiers for legacy-ui Swing UndoableEdit classes.

Split out of ``cubism_bytecode_semantics.py`` so each verification module and
helper stays small and focused under the repository script size ratchets.
"""

from __future__ import annotations

from collections.abc import Callable
from dataclasses import dataclass
from typing import Any

_LEGACY_UI_PREFIX = "cubism.editor-swing-history.domain.legacy-ui."

ParseClassMethodCode = Callable[
    [Any, str], tuple[dict[tuple[str, str], bytes], list[Any], str | None]
]
DecodeMethodInstructions = Callable[[bytes, list[Any]], list[tuple[int, Any]]]
RequireFieldSelector = Callable[
    [dict[str, dict[str, Any]], str, str, str, str, str, list[str]], str | None
]


@dataclass(frozen=True)
class LegacyUiVerificationContext:
    """Shared inputs and bytecode helpers for legacy-ui undo semantic checks."""

    filename: str
    version: str
    jar_index: Any
    by_alias: dict[str, dict[str, Any]]
    failures: list[str]
    parse_class_method_code: ParseClassMethodCode
    decode_method_instructions: DecodeMethodInstructions
    require_field_selector: RequireFieldSelector

    def load_class(self, slug: str) -> tuple[str | None, dict[tuple[str, str], bytes], list[Any]]:
        """Load the owner internal name, method bytecode map, and constant pool for a legacy-ui slug."""
        cls_alias = f"{_LEGACY_UI_PREFIX}{slug}.class"
        cls_sel = self.by_alias.get(cls_alias)
        if cls_sel is None:
            self.failures.append(
                f"{self.filename}: missing required selector {cls_alias!r} on {self.version}"
            )
            return None, {}, []
        owner = cls_sel.get("ownerInternalName")
        if not isinstance(owner, str) or not owner:
            self.failures.append(
                f"{self.filename}: selector {cls_alias!r} has empty ownerInternalName on "
                f"{self.version}"
            )
            return None, {}, []
        methods, cp, error = self.parse_class_method_code(self.jar_index, owner)
        if error is not None:
            self.failures.append(
                f"{self.filename}: legacy-ui.{slug} semantic check failed on "
                f"{self.version}: {error}"
            )
            return None, {}, []
        return owner, methods, cp

    def require_field(
        self, slug: str, slot_suffix: str, owner: str, expected_descriptor: str
    ) -> str | None:
        """Require a legacy-ui field selector matching the expected owner and JVM descriptor."""
        return self.require_field_selector(
            self.by_alias,
            f"{_LEGACY_UI_PREFIX}{slug}.{slot_suffix}",
            owner,
            expected_descriptor,
            self.filename,
            self.version,
            self.failures,
        )

    def extract_flow(
        self, code_bytes: bytes, cp: list[Any], owner_internal_name: str
    ) -> dict[str, Any]:
        """Extract reference/array field read, write, and two-field invocation flows from method bytecode."""
        return _extract_reference_field_flow(
            code_bytes, cp, owner_internal_name, self.decode_method_instructions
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
    code_bytes: bytes,
    cp: list[Any],
    owner_internal_name: str,
    decode_method_instructions: DecodeMethodInstructions,
) -> dict[str, Any]:
    """Extract reference/array field read/write and two-field invocation flows."""
    instrs = decode_method_instructions(code_bytes, cp)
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
        if op == 0xB5 and isinstance(operand, tuple) and operand[0] == owner_internal_name:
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
                        aload_getter_to_fields.setdefault((prev_slot, operand), set()).add(
                            next_operand[1]
                        )
                    elif (
                        prev_op == 0xB4
                        and isinstance(prev_operand, tuple)
                        and prev_operand[0] == owner_internal_name
                    ):
                        field_getter_to_fields.setdefault((prev_operand[1], operand), set()).add(
                            next_operand[1]
                        )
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


def _verify_ui_cap_a_g_g(ctx: LegacyUiVerificationContext) -> None:
    """Verify jp/live2d/cubism/ui/A/g$g: target=a, before=b, after=c (lazy capture in undo())."""
    slug = "jp-live2d-cubism-ui-cap-a-g-g"
    owner, methods, cp = ctx.load_class(slug)
    if owner is None:
        return
    aff_desc = "Ljp/live2d/type_editor/a;"
    target_f = ctx.require_field(slug, "slot-0.target", owner, aff_desc)
    before_f = ctx.require_field(slug, "slot-1.before", owner, aff_desc)
    after_f = ctx.require_field(slug, "slot-2.after", owner, aff_desc)
    init_code = methods.get(("<init>", "(Ljp/live2d/cubism/ui/A/g;Ljp/live2d/type_editor/a;)V"))
    redo_code = methods.get(("redo", "()V"))
    undo_code = methods.get(("undo", "()V"))
    if init_code is None or redo_code is None or undo_code is None:
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} missing "
            "<init>, redo(), or undo()"
        )
        return
    if not (target_f and before_f and after_f):
        return
    clone_ref = ("jp/live2d/type_editor/a", "a", "()Ljp/live2d/type_editor/a;")
    set_tx_ref = (
        "jp/live2d/type_editor/a",
        "setTransform",
        "(Ljava/awt/geom/AffineTransform;)V",
    )
    init_flow = ctx.extract_flow(init_code, cp, owner)
    redo_flow = ctx.extract_flow(redo_code, cp, owner)
    undo_flow = ctx.extract_flow(undo_code, cp, owner)
    if target_f not in init_flow["aload_to_fields"].get(2, set()):
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} <init> does not store "
            f"param slot 2 into target field {target_f!r}"
        )
    if before_f not in init_flow["aload_getter_to_fields"].get((2, clone_ref), set()):
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} <init> does not clone "
            f"param slot 2 into before field {before_f!r}"
        )
    if after_f in init_flow["written_fields"]:
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} <init> unexpectedly "
            f"writes lazy after field {after_f!r}"
        )
    if after_f not in undo_flow["ifnonnull_fields"] or after_f not in undo_flow[
        "field_getter_to_fields"
    ].get((target_f, clone_ref), set()):
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} undo() does not lazily "
            f"capture target field {target_f!r} into after field {after_f!r}"
        )
    if (target_f, before_f, set_tx_ref) not in undo_flow["two_field_invokes"]:
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} undo() does not apply "
            f"before field {before_f!r} onto target field {target_f!r}"
        )
    if before_f not in redo_flow["field_getter_to_fields"].get((target_f, clone_ref), set()):
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} redo() does not capture "
            f"target field {target_f!r} into before field {before_f!r}"
        )
    if (target_f, after_f, set_tx_ref) not in redo_flow["two_field_invokes"]:
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} redo() does not apply "
            f"after field {after_f!r} onto target field {target_f!r}"
        )


def _verify_f_z(ctx: LegacyUiVerificationContext) -> None:
    """Verify jp/live2d/cubism/f/z: before=a, after=b, target=c."""
    slug = "jp-live2d-cubism-f-z"
    owner, methods, cp = ctx.load_class(slug)
    if owner is None:
        return
    model_desc = "Ljp/noids/model3Dp/Model;"
    before_f = ctx.require_field(slug, "slot-0.before", owner, model_desc)
    after_f = ctx.require_field(slug, "slot-1.after", owner, model_desc)
    target_f = ctx.require_field(slug, "slot-2.target", owner, model_desc)
    init_code = methods.get(
        ("<init>", "(Ljava/lang/String;Ljp/noids/model3Dp/Model;Ljp/noids/model3Dp/Model;)V")
    )
    redo_code = methods.get(("redo", "()V"))
    undo_code = methods.get(("undo", "()V"))
    if init_code is None or redo_code is None or undo_code is None:
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} missing "
            "<init>, redo(), or undo()"
        )
        return
    if not (before_f and after_f and target_f):
        return
    clone_ref = (
        "jp/noids/model3Dp/Model",
        "deepClone_sharedTexture",
        "()Ljp/noids/model3Dp/Model;",
    )
    init_ref = ("jp/noids/model3Dp/Model", "init_sharedTexture", "(Ljava/lang/Object;)V")
    init_flow = ctx.extract_flow(init_code, cp, owner)
    redo_flow = ctx.extract_flow(redo_code, cp, owner)
    undo_flow = ctx.extract_flow(undo_code, cp, owner)
    if target_f not in init_flow["aload_to_fields"].get(2, set()):
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} <init> does not store "
            f"param slot 2 into target field {target_f!r}"
        )
    if after_f not in init_flow["aload_to_fields"].get(3, set()):
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} <init> does not store "
            f"param slot 3 into after field {after_f!r}"
        )
    if (owner, "redo", "()V") not in init_flow["invokes"]:
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} <init> does not invoke "
            "redo()"
        )
    if before_f not in redo_flow["field_getter_to_fields"].get((target_f, clone_ref), set()):
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} redo() does not clone "
            f"target field {target_f!r} into before field {before_f!r}"
        )
    if (target_f, after_f, init_ref) not in redo_flow["two_field_invokes"]:
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} redo() does not apply "
            f"after field {after_f!r} onto target field {target_f!r}"
        )
    if after_f not in undo_flow["field_getter_to_fields"].get((target_f, clone_ref), set()):
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} undo() does not clone "
            f"target field {target_f!r} into after field {after_f!r}"
        )
    if (target_f, before_f, init_ref) not in undo_flow["two_field_invokes"]:
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} undo() does not apply "
            f"before field {before_f!r} onto target field {target_f!r}"
        )


def _verify_f_e(ctx: LegacyUiVerificationContext) -> None:
    """Verify jp/live2d/cubism/f/e: target=a, after=b, before=c."""
    slug = "jp-live2d-cubism-f-e"
    owner, methods, cp = ctx.load_class(slug)
    if owner is None:
        return
    base_creator_desc = "Ljp/noids/model3Dp/parts/base/creator/IBaseDataCreator;"
    base_id_desc = "Ljp/noids/model3Dp/IDa$BaseData;"
    target_f = ctx.require_field(slug, "slot-0.target", owner, base_creator_desc)
    after_f = ctx.require_field(slug, "slot-1.after", owner, base_id_desc)
    before_f = ctx.require_field(slug, "slot-2.before", owner, base_id_desc)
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
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} missing "
            "<init>, redo(), or undo()"
        )
        return
    if not (target_f and after_f and before_f):
        return
    get_target_ref = (
        "jp/noids/model3Dp/parts/base/creator/IBaseDataCreator",
        "getTargetBaseDataID",
        "()Ljp/noids/model3Dp/IDa$BaseData;",
    )
    apply_ref = (owner, "a", f"({base_id_desc}{base_id_desc})V")
    init_flow = ctx.extract_flow(init_code, cp, owner)
    redo_flow = ctx.extract_flow(redo_code, cp, owner)
    undo_flow = ctx.extract_flow(undo_code, cp, owner)
    if target_f not in init_flow["aload_to_fields"].get(2, set()):
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} <init> does not store "
            f"param slot 2 into target field {target_f!r}"
        )
    if after_f not in init_flow["aload_to_fields"].get(3, set()):
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} <init> does not store "
            f"param slot 3 into after field {after_f!r}"
        )
    if (owner, "redo", "()V") not in init_flow["invokes"]:
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} <init> does not invoke "
            "redo()"
        )
    if before_f not in redo_flow["getter_to_fields"].get(get_target_ref, set()):
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} redo() does not capture "
            f"getTargetBaseDataID() into before field {before_f!r}"
        )
    if (before_f, after_f, apply_ref) not in redo_flow["two_field_invokes"]:
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} redo() does not invoke "
            f"a({before_f!r}, {after_f!r})"
        )
    if (after_f, before_f, apply_ref) not in undo_flow["two_field_invokes"]:
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} undo() does not invoke "
            f"a({after_f!r}, {before_f!r})"
        )


def _verify_f_f(ctx: LegacyUiVerificationContext) -> None:
    """Verify jp/live2d/cubism/f/f: target=a, after=b, before=c."""
    slug = "jp-live2d-cubism-f-f"
    owner, methods, cp = ctx.load_class(slug)
    if owner is None:
        return
    draw_creator_desc = "Ljp/noids/model3Dp/parts/draw/creator/DrawDataCreator;"
    base_id_desc = "Ljp/noids/model3Dp/IDa$BaseData;"
    target_f = ctx.require_field(slug, "slot-0.target", owner, draw_creator_desc)
    after_f = ctx.require_field(slug, "slot-1.after", owner, base_id_desc)
    before_f = ctx.require_field(slug, "slot-2.before", owner, base_id_desc)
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
    if init_code is None or redo_code is None or redo_helper_code is None or undo_code is None:
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} missing "
            "<init>, redo(), a()V, or undo()"
        )
        return
    if not (target_f and after_f and before_f):
        return
    get_target_ref = (
        "jp/noids/model3Dp/parts/draw/creator/DrawDataCreator",
        "getTargetBaseDataID",
        "()Ljp/noids/model3Dp/IDa$BaseData;",
    )
    apply_ref = (owner, "a", f"({base_id_desc}{base_id_desc})V")
    init_flow = ctx.extract_flow(init_code, cp, owner)
    redo_flow = ctx.extract_flow(redo_code, cp, owner)
    helper_flow = ctx.extract_flow(redo_helper_code, cp, owner)
    undo_flow = ctx.extract_flow(undo_code, cp, owner)
    if target_f not in init_flow["aload_to_fields"].get(2, set()):
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} <init> does not store "
            f"param slot 2 into target field {target_f!r}"
        )
    if after_f not in init_flow["aload_to_fields"].get(3, set()):
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} <init> does not store "
            f"param slot 3 into after field {after_f!r}"
        )
    if (owner, "a", "()V") not in init_flow["invokes"]:
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} <init> does not invoke "
            "a()V"
        )
    if (owner, "a", "()V") not in redo_flow["invokes"]:
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} redo() does not invoke "
            "a()V"
        )
    if before_f not in helper_flow["field_getter_to_fields"].get((target_f, get_target_ref), set()):
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} a()V does not capture "
            f"target field {target_f!r}.getTargetBaseDataID() into before field {before_f!r}"
        )
    if (before_f, after_f, apply_ref) not in helper_flow["two_field_invokes"]:
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} a()V does not invoke "
            f"a({before_f!r}, {after_f!r})"
        )
    if after_f not in undo_flow["field_getter_to_fields"].get((target_f, get_target_ref), set()):
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} undo() does not capture "
            f"target field {target_f!r}.getTargetBaseDataID() into after field {after_f!r}"
        )
    if (after_f, before_f, apply_ref) not in undo_flow["two_field_invokes"]:
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} undo() does not invoke "
            f"a({after_f!r}, {before_f!r})"
        )


def _verify_f_a(ctx: LegacyUiVerificationContext) -> None:
    """Verify jp/live2d/cubism/f/a: before=a, after=b."""
    slug = "jp-live2d-cubism-f-a"
    owner, methods, cp = ctx.load_class(slug)
    if owner is None:
        return
    before_f = ctx.require_field(slug, "slot-0.before", owner, "[D")
    after_f = ctx.require_field(slug, "slot-1.after", owner, "[D")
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
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} missing "
            "<init>, redo(), or undo()"
        )
        return
    if not (before_f and after_f):
        return
    apply_ref = (owner, "a", "([D[D)V")
    init_flow = ctx.extract_flow(init_code, cp, owner)
    redo_flow = ctx.extract_flow(redo_code, cp, owner)
    undo_flow = ctx.extract_flow(undo_code, cp, owner)
    if before_f not in init_flow["aload_to_fields"].get(4, set()):
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} <init> does not store "
            f"param slot 4 into before field {before_f!r}"
        )
    if after_f not in init_flow["aload_to_fields"].get(5, set()):
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} <init> does not store "
            f"param slot 5 into after field {after_f!r}"
        )
    if (owner, "redo", "()V") not in init_flow["invokes"]:
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} <init> does not invoke "
            "redo()"
        )
    if (before_f, after_f, apply_ref) not in redo_flow["two_field_invokes"]:
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} redo() does not invoke "
            f"a({before_f!r}, {after_f!r})"
        )
    if (after_f, before_f, apply_ref) not in undo_flow["two_field_invokes"]:
        ctx.failures.append(
            f"{ctx.filename}: legacy-ui.{slug} ({owner}) on {ctx.version} undo() does not invoke "
            f"a({after_f!r}, {before_f!r})"
        )


def verify_legacy_ui_undo_semantics(ctx: LegacyUiVerificationContext) -> None:
    """Verify constructor/redo()/undo() polarity and lazy capture for 5 legacy-ui undo edits."""
    _verify_ui_cap_a_g_g(ctx)
    _verify_f_z(ctx)
    _verify_f_e(ctx)
    _verify_f_f(ctx)
    _verify_f_a(ctx)
