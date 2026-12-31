"""Generated Python SDK test cases."""

from __future__ import annotations

import importlib
import importlib.util
import subprocess
import sys
import tempfile
from pathlib import Path
from typing import Any

from generate_python_sdk_tests.common import (
    _find_compiled_sdk_dir,
    _make_class,
    _make_member,
    gen,
)
from generate_python_sdk_tests.deprecation_base import _RuntimeDeprecationWarningBase


class RuntimeDeprecationWarningPart3Test(_RuntimeDeprecationWarningBase):
    def test_polymorphic_lifecycle_events_and_model_object_snapshot_runtime_and_mypy(self) -> None:
        sdk_dir = _find_compiled_sdk_dir()
        if sdk_dir is None:
            self.skipTest("Compiled :sdk classes not found; run :sdk:classes first")

        admitted, members, constants_by_owner, _by_name = gen.collect_sdk_model(sdk_dir)
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            pkg_out = tmp_path / "pkg"
            gen.render_python_sdk_package(admitted, members, constants_by_owner, pkg_out)

            # 1. Runtime polymorphism across 3 lifecycle event families (Before/BeforeVeto/On/After)
            #    plus ModelObjectSnapshot, verifying RPC dispatch and read-only enforcement.
            runtime_check = tmp_path / "poly_runtime_check.py"
            runtime_check.write_text(
                """
import dataclasses
import sys
from unittest import mock

from turboism import SdkObject
from turboism.action import ActionRegistry
from turboism.cubism import ArtMeshSnapshot, ModelObjectSnapshot
from turboism.cubism.event import (
    AuthoringTransactionLifecycleEvent,
    EditSessionLifecycleEvent,
    ModelObjectLifecycleEvent,
)
from turboism.cubism.model import Canvas


class _StubConn:
    def enqueue_release(self, _handle_id: int) -> None:
        pass


_STUB_CONN = _StubConn()


def _make_proxy(cls, handle_id: int):
    obj = cls.__new__(cls)
    SdkObject.__init__(obj, handle_id, connection=_STUB_CONN)
    return obj


def read_edit_session(event: EditSessionLifecycleEvent) -> tuple[object, object, str]:
    return (event.kind, event.document, event.plugin_id)


def read_authoring_tx(event: AuthoringTransactionLifecycleEvent) -> tuple[object, str, str]:
    return (event.kind, event.label, event.plugin_id)


def read_model_obj(event: ModelObjectLifecycleEvent) -> tuple[object, object, object]:
    return (event.operation, event.kind, event.target)


def read_snapshot(item: ModelObjectSnapshot) -> tuple[str, str]:
    return (item.id, item.name)


# --- 1. EditSessionLifecycleEvent (Before, BeforeVeto, On, After) ---
es_before = EditSessionLifecycleEvent.Before(
    kind="BEGIN", document="doc-1", plugin_id="plug.es"
)
es_on = EditSessionLifecycleEvent.On(
    kind="BEGIN", document="doc-1", plugin_id="plug.es"
)
es_after = EditSessionLifecycleEvent.After(
    kind="BEGIN", document="doc-1", plugin_id="plug.es", succeeded=True
)
es_veto = _make_proxy(EditSessionLifecycleEvent.BeforeVeto, 101)
es_calls = []
def _es_invoke(method_id, args, *, read_only=False, return_type=""):
    es_calls.append((method_id, args, read_only))
    return ["BEGIN", "doc-1", "plug.es"][(len(es_calls) - 1) % 3]

with mock.patch.object(es_veto, "_invoke", side_effect=_es_invoke):
    assert read_edit_session(es_before) == ("BEGIN", "doc-1", "plug.es")
    assert read_edit_session(es_veto) == ("BEGIN", "doc-1", "plug.es")
    assert read_edit_session(es_on) == ("BEGIN", "doc-1", "plug.es")
    assert read_edit_session(es_after) == ("BEGIN", "doc-1", "plug.es")
    # Second read must hit RPC again (no stale caching)
    assert read_edit_session(es_veto) == ("BEGIN", "doc-1", "plug.es")
    assert len(es_calls) == 6
    assert all(args == () for _, args, _ in es_calls)

# --- 2. AuthoringTransactionLifecycleEvent (Before, BeforeVeto, On, After) ---
tx_before = AuthoringTransactionLifecycleEvent.Before(
    kind="EXECUTE", plugin_id="plug.tx", label="Move", transaction_id="tx-1"
)
tx_on = AuthoringTransactionLifecycleEvent.On(
    kind="EXECUTE", plugin_id="plug.tx", label="Move", transaction_id="tx-1", outcome="COMMITTED"
)
tx_after = AuthoringTransactionLifecycleEvent.After(
    kind="EXECUTE", plugin_id="plug.tx", label="Move", transaction_id="tx-1",
    succeeded=True, outcome="COMMITTED",
)
tx_veto = _make_proxy(AuthoringTransactionLifecycleEvent.BeforeVeto, 102)
tx_calls = []
def _tx_invoke(method_id, args, *, read_only=False, return_type=""):
    tx_calls.append((method_id, args, read_only))
    return ["EXECUTE", "Move", "plug.tx"][len(tx_calls) - 1]

with mock.patch.object(tx_veto, "_invoke", side_effect=_tx_invoke):
    assert read_authoring_tx(tx_before) == ("EXECUTE", "Move", "plug.tx")
    assert read_authoring_tx(tx_veto) == ("EXECUTE", "Move", "plug.tx")
    assert read_authoring_tx(tx_on) == ("EXECUTE", "Move", "plug.tx")
    assert read_authoring_tx(tx_after) == ("EXECUTE", "Move", "plug.tx")
    assert len(tx_calls) == 3

# --- 3. ModelObjectLifecycleEvent (Before, BeforeVeto, On, After) ---
mo_before = ModelObjectLifecycleEvent.Before(
    operation="CREATE", kind="ART_MESH", target="mesh-1", parent="part-1", delete_policy=None
)
mo_on = ModelObjectLifecycleEvent.On(
    operation="CREATE", kind="ART_MESH", target="mesh-1", parent="part-1", delete_policy=None
)
mo_after = ModelObjectLifecycleEvent.After(
    operation="CREATE", kind="ART_MESH", target="mesh-1", parent="part-1", delete_policy=None,
    succeeded=True,
)
mo_veto = _make_proxy(ModelObjectLifecycleEvent.BeforeVeto, 103)
mo_calls = []
def _mo_invoke(method_id, args, *, read_only=False, return_type=""):
    mo_calls.append((method_id, args, read_only))
    return ["CREATE", "ART_MESH", "mesh-1"][len(mo_calls) - 1]

with mock.patch.object(mo_veto, "_invoke", side_effect=_mo_invoke):
    assert read_model_obj(mo_before) == ("CREATE", "ART_MESH", "mesh-1")
    assert read_model_obj(mo_veto) == ("CREATE", "ART_MESH", "mesh-1")
    assert read_model_obj(mo_on) == ("CREATE", "ART_MESH", "mesh-1")
    assert read_model_obj(mo_after) == ("CREATE", "ART_MESH", "mesh-1")
    assert len(mo_calls) == 3

# --- 4. ModelObjectSnapshot (record + remote proxy) ---
snap_rec = ArtMeshSnapshot(id="m-1", name="Hair")
snap_proxy = _make_proxy(ModelObjectSnapshot, 104)
snap_calls = []
def _snap_invoke(method_id, args, *, read_only=False, return_type=""):
    snap_calls.append((method_id, args, read_only))
    return ["m-2", "Face"][len(snap_calls) - 1]

with mock.patch.object(snap_proxy, "_invoke", side_effect=_snap_invoke):
    assert read_snapshot(snap_rec) == ("m-1", "Hair")
    assert read_snapshot(snap_proxy) == ("m-2", "Face")
    assert len(snap_calls) == 2

# --- 5. Read-only contract on both records and proxies ---
for obj, attr in ((es_before, "kind"), (es_veto, "kind"), (snap_rec, "id"), (snap_proxy, "id")):
    try:
        setattr(obj, attr, "mutated")
    except (AttributeError, dataclasses.FrozenInstanceError):
        pass
    else:
        raise AssertionError(f"Expected read-only failure setting {attr} on {type(obj)}")

# --- 6. Parameterized/side-effect methods remain methods ---
assert callable(es_veto.cancel)
assert isinstance(ActionRegistry.Action.id, property)
assert isinstance(Canvas.width_pixels, property)
print("POLY_RUNTIME_OK")
""",
                encoding="utf-8",
            )
            env = dict(sys.modules["os"].environ, PYTHONPATH=str(pkg_out))
            proc = subprocess.run(
                [sys.executable, str(runtime_check)],
                capture_output=True,
                text=True,
                env=env,
                check=False,
            )
            self.assertEqual(
                proc.returncode,
                0,
                f"Polymorphic runtime check failed:\nstdout={proc.stdout}\nstderr={proc.stderr}",
            )
            self.assertIn("POLY_RUNTIME_OK", proc.stdout)

            # 2. Static type-checking under mypy --strict (fail-closed if mypy is absent)
            import shutil

            mypy_bin = shutil.which("mypy")
            if mypy_bin is None:
                self.fail(
                    "mypy is required for Python SDK stub type checking; "
                    'install with: python3 -m pip install "mypy==2.4.1"'
                )
            if mypy_bin:
                mypy_check = tmp_path / "poly_mypy_check.py"
                mypy_check.write_text(
                    """
from turboism.action import ActionRegistry
from turboism.cubism import ArtMeshSnapshot, ModelObjectSnapshot
from turboism.cubism.event import (
    AuthoringTransactionLifecycleEvent,
    EditSessionLifecycleEvent,
    ModelObjectLifecycleEvent,
)
from turboism.cubism.model import Canvas


def handle_edit(event: EditSessionLifecycleEvent) -> tuple[object, object, str]:
    return (event.kind, event.document, event.plugin_id)


def handle_tx(event: AuthoringTransactionLifecycleEvent) -> tuple[object, str, str]:
    return (event.kind, event.label, event.plugin_id)


def handle_model_obj(event: ModelObjectLifecycleEvent) -> tuple[object, object, object]:
    return (event.operation, event.kind, event.target)


def handle_snapshot(item: ModelObjectSnapshot) -> tuple[str, str]:
    return (item.id, item.name)


def handle_action(action: ActionRegistry.Action) -> tuple[str, str]:
    return (action.id, action.label)


def handle_canvas(canvas: Canvas) -> tuple[float, float]:
    return (canvas.width_pixels, canvas.height_pixels)


def verify_all(
    es_b: EditSessionLifecycleEvent.Before,
    es_v: EditSessionLifecycleEvent.BeforeVeto,
    es_o: EditSessionLifecycleEvent.On,
    es_a: EditSessionLifecycleEvent.After,
    tx_b: AuthoringTransactionLifecycleEvent.Before,
    tx_v: AuthoringTransactionLifecycleEvent.BeforeVeto,
    tx_o: AuthoringTransactionLifecycleEvent.On,
    tx_a: AuthoringTransactionLifecycleEvent.After,
    mo_b: ModelObjectLifecycleEvent.Before,
    mo_v: ModelObjectLifecycleEvent.BeforeVeto,
    mo_o: ModelObjectLifecycleEvent.On,
    mo_a: ModelObjectLifecycleEvent.After,
    snap_r: ArtMeshSnapshot,
    snap_p: ModelObjectSnapshot,
) -> None:
    handle_edit(es_b)
    handle_edit(es_v)
    handle_edit(es_o)
    handle_edit(es_a)
    handle_tx(tx_b)
    handle_tx(tx_v)
    handle_tx(tx_o)
    handle_tx(tx_a)
    handle_model_obj(mo_b)
    handle_model_obj(mo_v)
    handle_model_obj(mo_o)
    handle_model_obj(mo_a)
    handle_snapshot(snap_r)
    handle_snapshot(snap_p)
""",
                    encoding="utf-8",
                )
                mypy_env = dict(sys.modules["os"].environ, MYPYPATH=str(pkg_out))
                mypy_proc = subprocess.run(
                    [
                        mypy_bin,
                        "--strict",
                        "--follow-imports=silent",
                        "--cache-dir",
                        str(tmp_path / ".mypy_cache"),
                        str(mypy_check),
                    ],
                    capture_output=True,
                    text=True,
                    env=mypy_env,
                    check=False,
                )
                error_lines = [line for line in mypy_proc.stdout.splitlines() if ": error:" in line]
                consumer_errors = [line for line in error_lines if str(mypy_check) in line]
                event_stub_errors = [
                    line
                    for line in error_lines
                    if "turboism/cubism/event/__init__.pyi" in line or "ModelObjectSnapshot" in line
                ]
                self.assertEqual(
                    consumer_errors,
                    [],
                    "mypy --strict failed on polymorphic handlers:\n" + "\n".join(consumer_errors),
                )
                self.assertEqual(
                    event_stub_errors,
                    [],
                    "mypy --strict failed on lifecycle event / snapshot stubs:\n"
                    + "\n".join(event_stub_errors),
                )

    def test_overload_kwargs_binding_mixed_errors_disambiguation_and_bake_motion_sync_alignment(
        self,
    ) -> None:
        from sdk_api_compat_python import extract_python_package_surface

        event_bus = _make_class("dev/turboism/sdk/event/EventBus")
        action_outer = _make_class("dev/turboism/sdk/action/ActionRegistry")
        action_cls = _make_class("dev/turboism/sdk/action/ActionRegistry$Action")
        cmd_svc = _make_class("dev/turboism/sdk/cubism/command/EditorCommandService")
        anim_attr = _make_class("dev/turboism/sdk/cubism/model/AnimationAttribute")
        mesh_ed = _make_class("dev/turboism/sdk/cubism/mesh/MeshEditor")
        cubism_model = _make_class("dev/turboism/sdk/cubism/model/CubismModel")
        ms_settings = _make_class("dev/turboism/sdk/cubism/model/MotionSyncSettings")
        ms_bake_req = _make_class(
            "dev/turboism/sdk/cubism/model/MotionSyncSettings$BakeRequest",
            is_record=True,
            record_components=[("settingId", "Ljava/lang/String;")],
        )
        ms_user_req = _make_class(
            "dev/turboism/sdk/cubism/model/MotionSyncSettings$UserFileBakeRequest",
            is_record=True,
            record_components=[("settingId", "Ljava/lang/String;")],
        )
        ms_bake_res = _make_class(
            "dev/turboism/sdk/cubism/model/MotionSyncSettings$BakeResult",
            is_record=True,
            record_components=[("ok", "Z")],
        )
        ctor_cls = _make_class("dev/turboism/sdk/event/OverloadedWidget")

        admitted = [
            event_bus,
            action_outer,
            action_cls,
            cmd_svc,
            anim_attr,
            mesh_ed,
            cubism_model,
            ms_settings,
            ms_bake_req,
            ms_user_req,
            ms_bake_res,
            ctor_cls,
        ]
        members_by_owner = {
            ctor_cls.name: [
                _make_member(
                    1,
                    ctor_cls.name,
                    "<init>",
                    "(Ljava/lang/String;)V",
                    is_constructor=True,
                    param_names=["label"],
                ),
                _make_member(
                    2,
                    ctor_cls.name,
                    "<init>",
                    "(Ljava/lang/String;I)V",
                    is_constructor=True,
                    param_names=["label", "width"],
                ),
            ],
            event_bus.name: [
                _make_member(
                    10,
                    event_bus.name,
                    "subscribe",
                    "(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/Object;",
                    param_names=["type", "priority", "thread_affinity", "listener"],
                ),
                _make_member(
                    11,
                    event_bus.name,
                    "subscribe",
                    "(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/Object;",
                    param_names=["type", "priority", "listener"],
                ),
                _make_member(
                    12,
                    event_bus.name,
                    "subscribe",
                    "(Ljava/lang/Class;ILjava/lang/Object;)Ljava/lang/Object;",
                    param_names=["type", "thread_affinity", "listener"],
                ),
                _make_member(
                    13,
                    event_bus.name,
                    "subscribe",
                    "(Ljava/lang/Class;Ljava/lang/Object;)Ljava/lang/Object;",
                    param_names=["type", "listener"],
                ),
                _make_member(
                    14,
                    event_bus.name,
                    "subscribeCustom",
                    "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/Object;",
                    param_names=[
                        "provider_id",
                        "event_id",
                        "priority",
                        "thread_affinity",
                        "listener",
                    ],
                ),
                _make_member(
                    15,
                    event_bus.name,
                    "subscribeCustom",
                    "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/Object;",
                    param_names=["provider_id", "event_id", "priority", "listener"],
                ),
                _make_member(
                    16,
                    event_bus.name,
                    "subscribeCustom",
                    "(Ljava/lang/String;Ljava/lang/String;ILjava/lang/Object;)Ljava/lang/Object;",
                    param_names=["provider_id", "event_id", "thread_affinity", "listener"],
                ),
                _make_member(
                    17,
                    event_bus.name,
                    "subscribeCustom",
                    "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/Object;",
                    param_names=["provider_id", "event_id", "listener"],
                ),
            ],
            action_cls.name: [
                _make_member(
                    20,
                    action_cls.name,
                    "of",
                    "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/Object;)Ldev/turboism/sdk/action/ActionRegistry$Action;",
                    is_static=True,
                    param_names=["id", "label", "default_shortcut", "handler"],
                ),
                _make_member(
                    21,
                    action_cls.name,
                    "of",
                    "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Object;)Ldev/turboism/sdk/action/ActionRegistry$Action;",
                    is_static=True,
                    param_names=["id", "label", "handler"],
                ),
            ],
            cmd_svc.name: [
                _make_member(
                    30,
                    cmd_svc.name,
                    "execute",
                    "(Ljava/lang/String;)Ljava/lang/Object;",
                    param_names=["command"],
                ),
                _make_member(
                    31,
                    cmd_svc.name,
                    "execute",
                    "(I)Ljava/lang/Object;",
                    param_names=["request"],
                ),
                _make_member(
                    32,
                    cmd_svc.name,
                    "execute",
                    "(D)Ljava/lang/Object;",
                    param_names=["request"],
                ),
            ],
            anim_attr.name: [
                _make_member(
                    40,
                    anim_attr.name,
                    "setKeyframe",
                    "(ID)V",
                    param_names=["frame", "value"],
                ),
                _make_member(
                    41,
                    anim_attr.name,
                    "setKeyframe",
                    "(IDLjava/lang/String;)V",
                    param_names=["frame", "value", "curve_type"],
                ),
                _make_member(
                    42,
                    anim_attr.name,
                    "setKeyframe",
                    "(IDD)V",
                    param_names=["frame", "x", "y"],
                ),
            ],
            mesh_ed.name: [
                _make_member(
                    50,
                    mesh_ed.name,
                    "select",
                    "(Ljava/lang/Object;)V",
                    param_names=["selection"],
                ),
                _make_member(
                    51,
                    mesh_ed.name,
                    "select",
                    "(Ljava/lang/Object;Ljava/lang/String;)V",
                    param_names=["selection", "mode"],
                ),
            ],
            cubism_model.name: [
                _make_member(
                    60,
                    cubism_model.name,
                    "bakeMotionSync",
                    "(Ldev/turboism/sdk/cubism/model/MotionSyncSettings$UserFileBakeRequest;)Ldev/turboism/sdk/cubism/model/MotionSyncSettings$BakeResult;",
                    param_names=["request"],
                ),
            ],
        }

        with tempfile.TemporaryDirectory() as tmp:
            pkg_out = Path(tmp) / "pkg"
            all_members = [m for ms in members_by_owner.values() for m in ms]
            gen.render_python_sdk_package(admitted, all_members, {}, pkg_out)

            # Verify CubismModel.bake_motion_sync stub & runtime alignment has zero divergences.
            surface = extract_python_package_surface(pkg_out / "turboism")
            self.assertEqual(surface.get("stub_divergences", []), [])
            model_pyi = (pkg_out / "turboism/cubism/model/__init__.pyi").read_text(encoding="utf-8")
            self.assertIn(
                "def bake_motion_sync(self, request: MotionSyncSettings.BakeRequest) -> MotionSyncSettings.BakeResult: ...",
                model_pyi,
            )
            self.assertNotIn("arg_0", model_pyi)

            saved_mods = {
                k: v for k, v in sys.modules.items() if k == "turboism" or k.startswith("turboism.")
            }
            for k in list(saved_mods):
                sys.modules.pop(k, None)
            sys.path.insert(0, str(pkg_out))
            try:
                rt = importlib.import_module("turboism._runtime")
                ev_mod = importlib.import_module("turboism.event")
                act_mod = importlib.import_module("turboism.action")
                cmd_mod = importlib.import_module("turboism.cubism.command")
                mdl_mod = importlib.import_module("turboism.cubism.model")
                mesh_mod = importlib.import_module("turboism.cubism.mesh")

                recorded: list[tuple[str, str, Any, tuple[Any, ...]]] = []

                class _FakeConn:
                    def enqueue_release(self, _hid: int) -> None:
                        pass

                    def invoke_overload(
                        self,
                        *,
                        owner: str,
                        member: str,
                        handle_id: Any,
                        args: tuple[Any, ...],
                    ) -> Any:
                        recorded.append((owner, member, handle_id, args))
                        return 99 if member == "<init>" else ("ok", member, args)

                conn = _FakeConn()
                rt._THREAD_STATE.connection = conn
                try:
                    # 1. Overloaded constructor: positional, pure keyword, mixed
                    w1 = ev_mod.OverloadedWidget("alpha")
                    self.assertEqual(w1._handle_id, 99)
                    w2 = ev_mod.OverloadedWidget(width=200, label="beta")
                    self.assertEqual(w2._handle_id, 99)
                    w3 = ev_mod.OverloadedWidget("gamma", width=300)
                    self.assertEqual(w3._handle_id, 99)
                    self.assertEqual(
                        [r[3] for r in recorded[-3:]],
                        [("alpha",), ("beta", 200), ("gamma", 300)],
                    )

                    # 2. EventBus.subscribe: positional, pure keyword, mixed, and same-trailing-name disambiguation
                    bus = ev_mod.EventBus(1, conn)
                    bus.subscribe("Ev", "fn")
                    bus.subscribe(listener="fn", type="Ev")
                    bus.subscribe(type="Ev", priority="HIGH", listener="fn")
                    bus.subscribe(type="Ev", thread_affinity="EDT", listener="fn")
                    bus.subscribe(listener="fn", thread_affinity="EDT", priority="HIGH", type="Ev")
                    bus.subscribe("Ev", "HIGH", listener="fn")
                    self.assertEqual(
                        [r[3] for r in recorded[-6:]],
                        [
                            ("Ev", "fn"),
                            ("Ev", "fn"),
                            ("Ev", "HIGH", "fn"),
                            ("Ev", "EDT", "fn"),
                            ("Ev", "HIGH", "EDT", "fn"),
                            ("Ev", "HIGH", "fn"),
                        ],
                    )

                    # 3. EventBus.subscribe_custom: positional, pure keyword, mixed
                    bus.subscribe_custom("p", "e", "fn")
                    bus.subscribe_custom(listener="fn", event_id="e", provider_id="p")
                    bus.subscribe_custom("p", "e", thread_affinity="EDT", listener="fn")
                    self.assertEqual(
                        [r[3] for r in recorded[-3:]],
                        [
                            ("p", "e", "fn"),
                            ("p", "e", "fn"),
                            ("p", "e", "EDT", "fn"),
                        ],
                    )

                    # 4. ActionRegistry.Action.of (static method): positional, pure keyword, mixed
                    act_mod.ActionRegistry.Action.of("a.id", "Label", "cb")
                    act_mod.ActionRegistry.Action.of(handler="cb", label="Label", id="a.id")
                    act_mod.ActionRegistry.Action.of(
                        "a.id", "Label", handler="cb", default_shortcut="Ctrl+K"
                    )
                    self.assertEqual(
                        [r[3] for r in recorded[-3:]],
                        [
                            ("a.id", "Label", "cb"),
                            ("a.id", "Label", "cb"),
                            ("a.id", "Label", "Ctrl+K", "cb"),
                        ],
                    )

                    # 5. EditorCommandService.execute: same-arity shared 'request' param name
                    svc = cmd_mod.EditorCommandService(2, conn)
                    svc.execute("cmd-obj")
                    svc.execute(command="cmd-obj")
                    svc.execute(request=42)
                    svc.execute(request=3.14)
                    self.assertEqual(
                        [r[3] for r in recorded[-4:]],
                        [("cmd-obj",), ("cmd-obj",), (42,), (3.14,)],
                    )

                    # 6. AnimationAttribute.set_keyframe: same-arity different param names
                    attr = mdl_mod.AnimationAttribute(3, conn)
                    attr.set_keyframe(10, 0.5)
                    attr.set_keyframe(value=0.5, frame=10)
                    attr.set_keyframe(10, curve_type="LINEAR", value=0.5)
                    attr.set_keyframe(frame=10, y=2.0, x=1.0)
                    self.assertEqual(
                        [r[3] for r in recorded[-4:]],
                        [(10, 0.5), (10, 0.5), (10, 0.5, "LINEAR"), (10, 1.0, 2.0)],
                    )

                    # 7. MeshEditor.select: positional, pure keyword, mixed
                    editor = mesh_mod.MeshEditor(4, conn)
                    editor.select("verts")
                    editor.select(selection="verts")
                    editor.select("verts", mode="ADD")
                    editor.select(mode="ADD", selection="verts")
                    self.assertEqual(
                        [r[3] for r in recorded[-4:]],
                        [("verts",), ("verts",), ("verts", "ADD"), ("verts", "ADD")],
                    )

                    # 8. Fast path: pure positional call must NOT invoke _bind_overload_args
                    bind_calls: list[str] = []
                    real_bind = ev_mod._bind_overload_args

                    def _spy_bind(
                        symbol: str,
                        overloads: tuple[tuple[tuple[str, ...], int], ...],
                        args: tuple[Any, ...],
                        kwargs: dict[str, Any],
                    ) -> tuple[Any, ...]:
                        bind_calls.append(symbol)
                        return real_bind(symbol, overloads, args, kwargs)

                    ev_mod._bind_overload_args = _spy_bind
                    try:
                        bus.subscribe("Ev", "fn")
                        self.assertEqual(bind_calls, [])
                        bus.subscribe("Ev", listener="fn")
                        self.assertEqual(bind_calls, ["EventBus.subscribe"])
                    finally:
                        ev_mod._bind_overload_args = real_bind

                    # 9. Diagnostic TypeError cases
                    with self.assertRaisesRegex(TypeError, "unexpected keyword argument.*'bogus'"):
                        bus.subscribe(type="Ev", bogus=1)

                    with self.assertRaisesRegex(TypeError, "multiple values for argument.*'type'"):
                        bus.subscribe("Ev", type="Ev", listener="fn")

                    with self.assertRaisesRegex(
                        TypeError, "multiple values for argument.*'selection'"
                    ):
                        editor.select("verts", selection="verts")

                    with self.assertRaisesRegex(TypeError, "no matching overload"):
                        attr.set_keyframe(frame=10, value=0.5, x=1.0)

                    with self.assertRaisesRegex(TypeError, "no matching overload"):
                        bus.subscribe(type="Ev")

                    with self.assertRaisesRegex(TypeError, "ambiguous across overloads"):
                        rt._bind_overload_args(
                            "Demo.ambig",
                            ((("a", "b"), 2), (("b", "a"), 2)),
                            (),
                            {"a": 1, "b": 2},
                        )
                finally:
                    rt._THREAD_STATE.connection = None
            finally:
                sys.path.remove(str(pkg_out))
                for k in list(sys.modules):
                    if k == "turboism" or k.startswith("turboism."):
                        sys.modules.pop(k, None)
                sys.modules.update(saved_mods)
