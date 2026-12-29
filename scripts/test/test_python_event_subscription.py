#!/usr/bin/env python3
"""Unit tests for Python @subscribe_event validation, rollback, and async callback rejection."""

from __future__ import annotations

import importlib.util
import io
import struct
import sys
import threading
import types
import unittest
import warnings
from dataclasses import dataclass
from pathlib import Path
from typing import Any, ClassVar

ROOT = Path(__file__).resolve().parents[2]
RUNTIME_PATH = ROOT / "scripts" / "python_sdk_template" / "_runtime.py"


def _load_runtime_module() -> types.ModuleType:
    """Load scripts/python_sdk_template/_runtime.py with a synthetic turboism._dispatch_table."""
    pkg_name = "turboism"
    pkg = types.ModuleType(pkg_name)
    pkg.__path__ = []  # type: ignore[attr-defined]

    dispatch_mod = types.ModuleType(f"{pkg_name}._dispatch_table")
    dispatch_mod.TABLE_HASH = "test-hash"  # type: ignore[attr-defined]
    dispatch_mod.MEMBER_KEYS = ()  # type: ignore[attr-defined]
    dispatch_mod.EVENT_TYPES = frozenset(  # type: ignore[attr-defined]
        {
            "dev.turboism.sdk.cubism.event.SelectionChangedEvent",
            "dev.turboism.sdk.appearance.AppearanceChangedEvent",
            "dev.turboism.sdk.event.PluginCustomEvent",
        }
    )

    sys.modules[pkg_name] = pkg
    sys.modules[f"{pkg_name}._dispatch_table"] = dispatch_mod
    pkg._dispatch_table = dispatch_mod  # type: ignore[attr-defined]

    spec = importlib.util.spec_from_file_location(f"{pkg_name}._runtime", RUNTIME_PATH)
    assert spec is not None and spec.loader is not None
    mod = importlib.util.module_from_spec(spec)
    sys.modules[f"{pkg_name}._runtime"] = mod
    spec.loader.exec_module(mod)
    return mod


RT = _load_runtime_module()


class _FakeSelectionChangedEvent:
    __turboism_type__ = "dev.turboism.sdk.cubism.event.SelectionChangedEvent"


class _FakeAppearanceChangedEvent:
    __turboism_type__ = "dev.turboism.sdk.appearance.AppearanceChangedEvent"


class _FakeNonEventSdkType:
    __turboism_type__ = "dev.turboism.sdk.cubism.model.CubismModel"


class PythonEventSubscriptionTest(unittest.TestCase):
    def test_subscribe_event_accepts_valid_typed_and_custom_handlers(self) -> None:
        @RT.subscribe_event(
            _FakeSelectionChangedEvent,
            priority="HIGH",
            failure_boundary="my.boundary",
            no_failure_interception=True,
        )
        def on_sel(event: Any) -> None:
            pass

        @RT.subscribe_event(
            provider_id="dev.example.provider", event_id="demo.alert", priority="LOW"
        )
        def on_custom(event: Any) -> None:
            pass

        self.assertEqual(
            on_sel.__turboism_subscribe_event__,
            "dev.turboism.sdk.cubism.event.SelectionChangedEvent",
        )
        self.assertEqual(on_sel.__turboism_subscribe_priority__, "HIGH")
        self.assertEqual(on_sel.__turboism_failure_boundary__, "my.boundary")
        self.assertTrue(on_sel.__turboism_no_failure_interception__)

        self.assertEqual(
            on_custom.__turboism_subscribe_custom__,
            ("dev.example.provider", "demo.alert"),
        )
        self.assertEqual(on_custom.__turboism_subscribe_priority__, "LOW")

    def test_subscribe_event_rejects_invalid_event_targets(self) -> None:
        with self.assertRaisesRegex(TypeError, "TurboismEvent"):
            RT.subscribe_event(int)

        with self.assertRaisesRegex(TypeError, "TurboismEvent"):
            RT.subscribe_event(_FakeNonEventSdkType)

        with self.assertRaisesRegex(ValueError, "event_id"):
            RT.subscribe_event(provider_id="dev.example.provider")

        with self.assertRaisesRegex(ValueError, "provider_id"):
            RT.subscribe_event(event_id="demo.alert")

        with self.assertRaisesRegex(TypeError, "TurboismEvent"):
            RT.subscribe_event()

    def test_subscribe_event_rejects_async_and_wrong_arity_callables(self) -> None:
        with self.assertRaisesRegex(TypeError, "synchronous callable"):

            @RT.subscribe_event(_FakeSelectionChangedEvent)
            async def async_handler(event: Any) -> None:
                pass

        with self.assertRaisesRegex(TypeError, "synchronous callable"):

            @RT.subscribe_event(_FakeSelectionChangedEvent)
            async def async_gen_handler(event: Any):
                yield event

        with self.assertRaisesRegex(TypeError, "exactly one event parameter"):

            @RT.subscribe_event(_FakeSelectionChangedEvent)
            def zero_arg() -> None:
                pass

        with self.assertRaisesRegex(TypeError, "exactly one event parameter"):

            @RT.subscribe_event(_FakeSelectionChangedEvent)
            def two_arg(event: Any, extra: Any) -> None:
                pass

    def test_subscribe_event_validates_class_methods_excluding_self(self) -> None:
        class GoodPlugin:
            @RT.subscribe_event(_FakeSelectionChangedEvent)
            def on_sel(self, event: Any) -> None:
                pass

            @RT.subscribe_event(_FakeAppearanceChangedEvent)
            def on_app(self, event: Any) -> None:
                pass

        discovered = RT._discover_subscribed_events(GoodPlugin())
        self.assertEqual(len(discovered), 2)

        with self.assertRaisesRegex(TypeError, r"\(self, event\)"):

            class BadZeroArgMethod:
                @RT.subscribe_event(_FakeSelectionChangedEvent)
                def on_sel(self) -> None:
                    pass

            RT._discover_subscribed_events(BadZeroArgMethod())

        with self.assertRaisesRegex(TypeError, r"\(self, event\)"):

            class BadTwoArgMethod:
                @RT.subscribe_event(_FakeSelectionChangedEvent)
                def on_sel(self, event: Any, extra: Any) -> None:
                    pass

            RT._discover_subscribed_events(BadTwoArgMethod())

    def test_register_event_subscribers_passes_priority_on_non_sdk_bus_and_rolls_back_on_failure(
        self,
    ) -> None:
        closed: list[str] = []
        calls: list[tuple[str, tuple[Any, ...]]] = []

        class FakeReg:
            def __init__(self, label: str) -> None:
                self.label = label

            def close(self) -> None:
                closed.append(self.label)

        class FakeBus:
            def __init__(self, fail_on_custom: bool = False) -> None:
                self.fail_on_custom = fail_on_custom

            def subscribe(self, cls_ref: Any, priority: Any, fn: Any) -> FakeReg:
                calls.append(("subscribe", (cls_ref, priority, fn)))
                return FakeReg(f"sub:{cls_ref.class_name}")

            def subscribe_custom(
                self, provider_id: str, event_id: str, priority: Any, fn: Any
            ) -> FakeReg:
                calls.append(("subscribe_custom", (provider_id, event_id, priority, fn)))
                if self.fail_on_custom:
                    raise PermissionError("custom topic denied")
                return FakeReg(f"custom:{provider_id}:{event_id}")

        class FakeCtx:
            def __init__(self, bus: FakeBus) -> None:
                self._bus = bus

            def event_bus(self) -> FakeBus:
                return self._bus

        class Target:
            @RT.subscribe_event(_FakeSelectionChangedEvent, priority="HIGH")
            def a_first(self, event: Any) -> None:
                pass

            @RT.subscribe_event(provider_id="dev.example.p", event_id="topic.one", priority="LOW")
            def b_second(self, event: Any) -> None:
                pass

        # Success case: priority must be forwarded to non-SdkObject fallback bus.subscribe & subscribe_custom
        regs = RT.register_event_subscribers(FakeCtx(FakeBus(fail_on_custom=False)), Target())
        self.assertEqual(len(regs), 2)
        self.assertEqual(calls[0][0], "subscribe")
        self.assertEqual(
            calls[0][1][0],
            RT._WireClassRef("dev.turboism.sdk.cubism.event.SelectionChangedEvent"),
        )
        self.assertEqual(calls[0][1][1], "HIGH")
        self.assertEqual(calls[1][0], "subscribe_custom")
        self.assertEqual(calls[1][1][:3], ("dev.example.p", "topic.one", "LOW"))

        # Failure case: second registration fails -> first handle must be rolled back (closed)
        closed.clear()
        with self.assertRaisesRegex(PermissionError, "custom topic denied"):
            RT.register_event_subscribers(FakeCtx(FakeBus(fail_on_custom=True)), Target())
        self.assertEqual(closed, ["sub:dev.turboism.sdk.cubism.event.SelectionChangedEvent"])

    def test_handle_callback_frame_closes_returned_coroutine_and_sends_error_cbr(
        self,
    ) -> None:
        sent_frames: list[dict[str, Any]] = []

        async def _sample_coro() -> int:
            return 42

        def returns_coro() -> Any:
            return _sample_coro()

        class CustomAwaitable:
            def __await__(self):
                yield None
                return 1

        def returns_awaitable() -> Any:
            return CustomAwaitable()

        fake_client = RT.BridgeConnection.__new__(RT.BridgeConnection)
        fake_client._cb_lock = threading.Lock()
        fake_client._callbacks = {1: returns_coro, 2: returns_awaitable}
        fake_client.send_frame = lambda frame: sent_frames.append(frame)

        with warnings.catch_warnings(record=True) as caught:
            warnings.simplefilter("always")
            fake_client._handle_callback_frame({"cb": 1, "id": 101, "async": False, "args": []})
            fake_client._handle_callback_frame({"cb": 2, "id": 102, "async": False, "args": []})

        unawaited_warnings = [
            w
            for w in caught
            if issubclass(w.category, RuntimeWarning) and "never awaited" in str(w.message)
        ]
        self.assertFalse(
            unawaited_warnings,
            f"Coroutine must be closed without RuntimeWarning: {unawaited_warnings}",
        )

        self.assertEqual(len(sent_frames), 2)
        for idx, expected_req in enumerate((101, 102)):
            frame = sent_frames[idx]
            self.assertEqual(frame["t"], "CBR")
            self.assertEqual(frame["id"], expected_req)
            self.assertIs(frame["ok"], False)
            self.assertIn("async callbacks are not supported", frame["msg"])

    def test_interface_inheriting_record_wire_serialization_and_tx_checks(self) -> None:
        class _FakeTurboismEvent(RT.SdkObject):
            __turboism_type__: ClassVar[str] = "dev.turboism.sdk.event.EventBus$TurboismEvent"

        class _FakeParamEvent(_FakeTurboismEvent):
            __turboism_type__: ClassVar[str] = "dev.turboism.sdk.cubism.event.ParameterValueEvent"

        @dataclass(frozen=True)
        class _FakeParamEventOn(RT.SdkRecord, _FakeParamEvent):
            __turboism_type__: ClassVar[str] = (
                "dev.turboism.sdk.cubism.event.ParameterValueEvent$On"
            )
            parameter: Any = None
            old_value: float = 0.0
            new_value: float = 1.0

        class _FakeParamHandle(RT.SdkObject):
            __turboism_type__: ClassVar[str] = "dev.turboism.sdk.cubism.model.Parameter"

        conn = RT.BridgeConnection.__new__(RT.BridgeConnection)
        conn._closed = False
        conn._handle_lock = threading.Lock()
        conn._handle_proxies = {}
        conn.enqueue_release = lambda _hid: None

        # Classification helpers must exclude SdkRecord subclasses that inherit SdkObject interfaces
        self.assertFalse(RT._is_handle_proxy_class(_FakeParamEventOn))
        self.assertTrue(RT._is_handle_proxy_class(_FakeParamHandle))

        live_param = _FakeParamHandle(42, conn)
        ev = _FakeParamEventOn(parameter=live_param, old_value=0.25, new_value=0.75)
        self.assertIsInstance(ev, RT.SdkRecord)
        self.assertIsInstance(ev, _FakeParamEvent)
        self.assertIsInstance(ev, _FakeTurboismEvent)
        self.assertFalse(RT._is_handle_proxy(ev))
        self.assertTrue(RT._is_handle_proxy(live_param))
        self.assertIs(_FakeParamEventOn._invoke, RT.SdkRecord._invoke)
        self.assertIs(_FakeParamEventOn._invoke_overload, RT.SdkRecord._invoke_overload)

        # to_wire must encode the record as {"$r": ..., "f": ...}, never as a handle {"$h": ...}
        wire = conn.to_wire(ev)
        self.assertEqual(
            wire,
            {
                "$r": "dev.turboism.sdk.cubism.event.ParameterValueEvent$On",
                "f": {
                    "parameter": {
                        "$h": 42,
                        "$t": "dev.turboism.sdk.cubism.model.Parameter",
                    },
                    "old_value": 0.25,
                    "new_value": 0.75,
                },
            },
        )

        # _extract_handle must reject interface-inheriting SdkRecord instances
        with self.assertRaises(TypeError):
            RT._extract_handle(ev)

        # _contains_uncommitted_tx_ref must recurse into SdkRecord fields even when record inherits SdkObject
        tx = RT.DeferredAuthoringTransaction("Test Tx", conn)
        pending_param = _FakeParamHandle._create_pending(0, tx)
        ev_with_pending = _FakeParamEventOn(parameter=pending_param, old_value=0.0, new_value=1.0)
        self.assertFalse(RT._contains_uncommitted_tx_ref(ev))
        self.assertTrue(RT._contains_uncommitted_tx_ref(ev_with_pending))
        self.assertEqual(
            conn.to_wire(ev_with_pending)["f"]["parameter"],
            {"$tx_ref": 0},
        )

        # _make_pending_handle & from_wire("$h") must not instantiate SdkRecord classes as handle proxies
        prev_reg = RT._GENERATED_CLASSES.get(_FakeParamEventOn.__turboism_type__)
        RT._GENERATED_CLASSES[_FakeParamEventOn.__turboism_type__] = _FakeParamEventOn
        try:
            pending = tx._make_pending_handle(1, _FakeParamEventOn.__turboism_type__)
            self.assertIs(type(pending), RT.SdkObject)
            decoded_h = conn.from_wire({"$h": 99, "$t": _FakeParamEventOn.__turboism_type__})
            self.assertIs(type(decoded_h), RT.SdkObject)
        finally:
            if prev_reg is None:
                RT._GENERATED_CLASSES.pop(_FakeParamEventOn.__turboism_type__, None)
            else:
                RT._GENERATED_CLASSES[_FakeParamEventOn.__turboism_type__] = prev_reg

        # MRO fallback event type validation must accept interface-inheriting record events
        old_cache = RT._KNOWN_EVENT_TYPES_CACHE
        RT._KNOWN_EVENT_TYPES_CACHE = None
        try:
            self.assertTrue(
                RT._is_valid_event_type_class(
                    _FakeParamEventOn, _FakeParamEventOn.__turboism_type__
                )
            )
        finally:
            RT._KNOWN_EVENT_TYPES_CACHE = old_cache

    def test_subscribe_event_supports_thread_affinity_and_validates_values(self) -> None:
        @RT.subscribe_event(_FakeSelectionChangedEvent)
        def default_typed(event: Any) -> None:
            pass

        @RT.subscribe_event(_FakeSelectionChangedEvent, priority="HIGH", thread_affinity="UI")
        def ui_typed(event: Any) -> None:
            pass

        @RT.subscribe_event(
            provider_id="dev.example.provider",
            event_id="demo.alert",
            priority="LOW",
            thread_affinity=RT.SdkEnumValue("dev.turboism.sdk.event.EventThreadAffinity", "ASYNC"),
        )
        def async_custom(event: Any) -> None:
            pass

        self.assertEqual(default_typed.__turboism_subscribe_thread_affinity__, "ASYNC")
        self.assertEqual(ui_typed.__turboism_subscribe_thread_affinity__, "UI")
        self.assertEqual(async_custom.__turboism_subscribe_thread_affinity__, "ASYNC")

        class PluginObj:
            @RT.subscribe_event(_FakeSelectionChangedEvent, thread_affinity="UI")
            def on_sel(self, event: Any) -> None:
                pass

        descriptors = RT._discover_subscribed_event_descriptors(PluginObj())
        self.assertEqual(len(descriptors), 1)
        self.assertEqual(descriptors[0]["thread_affinity"].name, "UI")

        with self.assertRaisesRegex(ValueError, "EventThreadAffinity"):
            RT.subscribe_event(_FakeSelectionChangedEvent, thread_affinity="INVALID")

        with self.assertRaisesRegex(ValueError, "EventThreadAffinity"):
            RT.subscribe_event(
                _FakeSelectionChangedEvent,
                thread_affinity=RT.SdkEnumValue("dev.turboism.sdk.event.EventPriority", "HIGH"),
            )

    def test_handle_callback_frame_tracks_route_id_and_emits_ok_reset_after_slow(self) -> None:
        import time

        sent_frames: list[dict[str, Any]] = []
        should_sleep = [False]

        def handler() -> None:
            if should_sleep[0]:
                time.sleep(0.025)

        def failing_handler() -> None:
            raise ValueError("bad event payload")

        fake_client = RT.BridgeConnection.__new__(RT.BridgeConnection)
        fake_client._cb_lock = threading.Lock()
        fake_client._callbacks = {1: handler, 2: failing_handler}
        fake_client._slow_routes = set()
        fake_client.send_frame = lambda frame: sent_frames.append(frame)

        base_frame = {
            "cb": 1,
            "async": True,
            "evt": "dev.turboism.sdk.cubism.backup.BackupLifecycleEvent$Before",
            "slowNs": 15_000_000,
            "routeId": 77,
            "a": [],
        }

        # 1. Fast callback with no prior slow streak emits no CB_DIAG.
        fake_client._handle_callback_frame(base_frame)
        self.assertEqual(sent_frames, [])

        # 2. Slow callback emits CB_DIAG(status="slow", routeId=77).
        should_sleep[0] = True
        fake_client._handle_callback_frame(base_frame)
        self.assertEqual(len(sent_frames), 1)
        self.assertEqual(sent_frames[0]["t"], "CB_DIAG")
        self.assertEqual(sent_frames[0]["status"], "slow")
        self.assertEqual(sent_frames[0]["routeId"], 77)

        # 3. Timely callback on same routeId emits CB_DIAG(status="ok", routeId=77) to reset host streak.
        should_sleep[0] = False
        fake_client._handle_callback_frame(base_frame)
        self.assertEqual(len(sent_frames), 2)
        self.assertEqual(sent_frames[1]["t"], "CB_DIAG")
        self.assertEqual(sent_frames[1]["status"], "ok")
        self.assertEqual(sent_frames[1]["routeId"], 77)

        # 4. Subsequent timely callback emits no CB_DIAG once streak is cleared.
        fake_client._handle_callback_frame(base_frame)
        self.assertEqual(len(sent_frames), 2)

        # 5. Failing callback emits CB_DIAG(status="failed", routeId=88, errType="ValueError").
        fake_client._handle_callback_frame(
            {
                "cb": 2,
                "async": True,
                "evt": "dev.turboism.sdk.cubism.backup.BackupLifecycleEvent$Before",
                "routeId": 88,
                "a": [],
            }
        )
        self.assertEqual(len(sent_frames), 3)
        self.assertEqual(sent_frames[2]["t"], "CB_DIAG")
        self.assertEqual(sent_frames[2]["status"], "failed")
        self.assertEqual(sent_frames[2]["routeId"], 88)
        self.assertEqual(sent_frames[2]["errType"], "ValueError")
        self.assertIn("bad event payload", sent_frames[2]["msg"])

    def test_to_wire_escapes_all_reserved_wire_tags_and_preserves_general_conversions(
        self,
    ) -> None:
        conn = RT.BridgeConnection.__new__(RT.BridgeConnection)
        conn._closed = False

        # Internal _WireClassRef encodes as {"$cls": ...}
        self.assertEqual(
            conn.to_wire(RT._WireClassRef("dev.turboism.sdk.cubism.event.SelectionChangedEvent")),
            {"$cls": "dev.turboism.sdk.cubism.event.SelectionChangedEvent"},
        )

        # Every single one of the 15 reserved wire tags in user dicts must be $map-escaped
        self.assertEqual(len(RT._RESERVED_WIRE_TAGS), 15)
        for tag in sorted(RT._RESERVED_WIRE_TAGS):
            with self.subTest(tag=tag):
                self.assertEqual(conn.to_wire({tag: "val"}), {"$map": [[tag, "val"]]})
                self.assertEqual(
                    conn.to_wire({"nested": {tag: 1}}),
                    {"nested": {"$map": [[tag, 1]]}},
                )

        # General non-custom-event to_wire conversions must remain intact
        self.assertEqual(conn.to_wire(Path("/tmp/a")), "/tmp/a")
        self.assertEqual(conn.to_wire((1, 2)), [1, 2])
        self.assertEqual(sorted(conn.to_wire({1, 2})), [1, 2])

        active_host_path = RT._HostPathStr("/tmp/host", conn, "tok-1")
        self.assertEqual(conn.to_wire(active_host_path), {"$p": "tok-1"})
        conn._closed = True
        self.assertEqual(conn.to_wire(active_host_path), "/tmp/host")

    def test_custom_event_payload_encoder_pure_data_reserved_tags_and_depth(self) -> None:
        conn = RT.BridgeConnection.__new__(RT.BridgeConnection)
        conn._closed = False
        conn._handle_lock = threading.Lock()
        conn._handle_proxies = {}
        conn.enqueue_release = lambda _hid: None

        # None and empty dict
        self.assertIsNone(RT._encode_custom_event_payload(None))
        self.assertIsNone(conn.to_wire(RT._wrap_custom_event_payload(None)))
        self.assertEqual(RT._encode_custom_event_payload({}), {})

        # Valid pure-data scalars, bytearray -> bytes, lists, and nested dicts
        encoded = RT._encode_custom_event_payload(
            {
                "none": None,
                "bool": True,
                "int": 42,
                "float": 3.5,
                "str": "hello",
                "bytes": b"\x01\x02",
                "bytearray": bytearray(b"\x03\x04"),
                "list": [None, True, 1, "a", b"x", bytearray(b"y"), {"k": "v"}],
            }
        )
        assert encoded is not None
        self.assertIs(type(encoded["bytearray"]), bytes)
        self.assertEqual(encoded["bytearray"], b"\x03\x04")
        self.assertIs(type(encoded["list"][5]), bytes)
        self.assertEqual(encoded["list"][5], b"y")

        # All 15 reserved wire tags must be $map-escaped and NOT double-wrapped by to_wire
        for tag in sorted(RT._RESERVED_WIRE_TAGS):
            with self.subTest(tag=tag):
                top_expected = {"$map": [[tag, "v"]]}
                self.assertEqual(RT._encode_custom_event_payload({tag: "v"}), top_expected)
                self.assertEqual(
                    conn.to_wire(RT._wrap_custom_event_payload({tag: "v"})),
                    top_expected,
                )
                nested_expected = {"outer": {"$map": [[tag, "v"]]}}
                self.assertEqual(
                    RT._encode_custom_event_payload({"outer": {tag: "v"}}),
                    nested_expected,
                )
                self.assertEqual(
                    conn.to_wire(RT._wrap_custom_event_payload({"outer": {tag: "v"}})),
                    nested_expected,
                )

        # Fail-closed rejections: Path, active/closed _HostPathStr (value & key), set, tuple,
        # handle proxy, SdkEnum, SdkRecord, callable, arbitrary object, non-str key, non-dict root
        active_host_path = RT._HostPathStr("/tmp/live", conn, "tok-live")
        closed_conn = RT.BridgeConnection.__new__(RT.BridgeConnection)
        closed_conn._closed = True
        closed_host_path = RT._HostPathStr("/tmp/closed", closed_conn, "tok-closed")

        class _FakeHandle(RT.SdkObject):
            __turboism_type__: ClassVar[str] = "dev.turboism.sdk.plugin.PluginContext"

        @dataclass(frozen=True)
        class _FakeRecord(RT.SdkRecord):
            __turboism_type__: ClassVar[str] = "dev.turboism.sdk.event.ExampleRecord"
            x: int = 1

        class _Arbitrary:
            pass

        invalid_payloads: list[tuple[str, Any]] = [
            ("non_dict_root_list", [1, 2]),
            ("non_dict_root_str", "hello"),
            ("path_value", {"p": Path("/tmp/a")}),
            ("active_host_path_value", {"p": active_host_path}),
            ("closed_host_path_value", {"p": closed_host_path}),
            ("active_host_path_key", {active_host_path: "v"}),
            ("closed_host_path_key", {closed_host_path: "v"}),
            ("int_key", {1: "v"}),
            ("set_value", {"s": {1, 2}}),
            ("tuple_value", {"t": (1, 2)}),
            ("nested_tuple_in_list", {"items": [(1, 2)]}),
            ("handle_proxy", {"ctx": _FakeHandle(7, conn)}),
            ("sdk_enum", {"prio": RT.SdkEnumValue("dev.turboism.sdk.event.EventPriority", "HIGH")}),
            ("sdk_record", {"rec": _FakeRecord(1)}),
            ("callable", {"fn": lambda: None}),
            ("arbitrary_object", {"obj": _Arbitrary()}),
        ]
        for label, bad_payload in invalid_payloads:
            with self.subTest(case=label):
                with self.assertRaises(TypeError):
                    RT._encode_custom_event_payload(bad_payload)

        # Depth limit: 16 nested containers allowed, 17 rejected
        ok_nested: Any = "leaf"
        for _ in range(15):
            ok_nested = {"n": ok_nested}
        ok_root = {"n": ok_nested}  # 16 nested dicts
        self.assertIsInstance(RT._encode_custom_event_payload(ok_root), dict)

        too_deep_dict = {"n": ok_root}  # 17 nested dicts
        with self.assertRaisesRegex(ValueError, "nesting depth"):
            RT._encode_custom_event_payload(too_deep_dict)

        too_deep_list: Any = ["leaf"]
        for _ in range(15):
            too_deep_list = [too_deep_list]
        with self.assertRaisesRegex(ValueError, "nesting depth"):
            RT._encode_custom_event_payload({"items": too_deep_list})

    def test_bridge_connection_phase_aware_callback_ownership_and_cb_release(self) -> None:
        sent_frames: list[dict[str, Any]] = []
        conn = RT.BridgeConnection.__new__(RT.BridgeConnection)
        conn._cb_lock = threading.Lock()
        conn._callbacks = {}
        conn._owner_callbacks = {}
        conn._owner_phase_callbacks = {}
        conn._callback_owners = {}
        conn._next_cb_id = 1
        conn._slow_routes = set()
        conn.send_frame = lambda frame: sent_frames.append(frame)

        cb_init = conn.register_callback(lambda: "init", owner_id="plugin:a", phase="init")
        cb_en1 = conn.register_callback(lambda: "en1", owner_id="plugin:a", phase="enable")
        cb_en2 = conn.register_callback(lambda: "en2", owner_id="plugin:a", phase="enable")
        cb_other = conn.register_callback(lambda: "other", owner_id="plugin:b", phase="enable")

        self.assertEqual(len(conn._callbacks), 4)
        self.assertEqual(conn._owner_phase_callbacks[("plugin:a", "init")], {cb_init})
        self.assertEqual(conn._owner_phase_callbacks[("plugin:a", "enable")], {cb_en1, cb_en2})

        # Releasing enable phase for plugin:a only removes cb_en1 and cb_en2
        conn.release_owner_phase_callbacks("plugin:a", "enable")
        self.assertNotIn(cb_en1, conn._callbacks)
        self.assertNotIn(cb_en2, conn._callbacks)
        self.assertIn(cb_init, conn._callbacks)
        self.assertIn(cb_other, conn._callbacks)
        self.assertNotIn(("plugin:a", "enable"), conn._owner_phase_callbacks)

        # CB_RELEASE frame removes specific callbacks idempotently and ignores unknown IDs
        conn._handle_callback_release_frame(
            {"t": "CB_RELEASE", "owner": "plugin:a", "cbs": [cb_init, 99999]}
        )
        self.assertNotIn(cb_init, conn._callbacks)
        self.assertNotIn("plugin:a", conn._owner_callbacks)
        self.assertNotIn(("plugin:a", "init"), conn._owner_phase_callbacks)

        # Duplicate CB_RELEASE is a safe no-op
        conn._handle_callback_release_frame(
            {"t": "CB_RELEASE", "owner": "plugin:a", "cbs": [cb_init]}
        )

        # Invoking a released sync callback sends error CBR; async callback is a safe no-op
        conn._handle_callback_frame({"cb": cb_init, "id": 501, "async": False, "args": []})
        self.assertEqual(len(sent_frames), 1)
        self.assertEqual(sent_frames[0]["t"], "CBR")
        self.assertIs(sent_frames[0]["ok"], False)
        conn._handle_callback_frame({"cb": cb_init, "async": True, "args": []})
        self.assertEqual(len(sent_frames), 1)

        # Releasing entire owner removes all remaining callbacks for plugin:b
        conn.release_owner_callbacks("plugin:b")
        self.assertEqual(conn._callbacks, {})
        self.assertEqual(conn._owner_callbacks, {})
        self.assertEqual(conn._owner_phase_callbacks, {})
        self.assertEqual(conn._callback_owners, {})

    def test_register_event_subscribers_uses_subscribe_descriptor_on_sdk_handle_bus(self) -> None:
        closed: list[str] = []
        overload_calls: list[tuple[str, str, int, tuple[Any, ...]]] = []

        class FakeReg:
            def __init__(self, label: str) -> None:
                self.label = label

            def close(self) -> None:
                closed.append(self.label)

        class FakeConn:
            def __init__(self, fail_on_custom: bool = False) -> None:
                self._fail_on_custom = fail_on_custom

            def has_capability(self, name: str) -> bool:
                return name == "event_bus.subscribe_descriptor"

            def invoke_overload(
                self, owner: str, member: str, handle_id: int, args: tuple[Any, ...]
            ) -> Any:
                overload_calls.append((owner, member, handle_id, args))
                payload = args[0]
                if self._fail_on_custom and "providerId" in payload:
                    raise PermissionError("custom descriptor denied")
                return FakeReg(f"{member}:{payload.get('eventType') or payload.get('eventId')}")

        class FakeSdkBus(RT.SdkObject):
            __turboism_type__: ClassVar[str] = "dev.turboism.sdk.event.EventBus"

            def __init__(self, conn: Any) -> None:
                self._handle_id = 10
                self._conn = conn

        class FakeCtx:
            def __init__(self, bus: FakeSdkBus) -> None:
                self._bus = bus

            def event_bus(self) -> FakeSdkBus:
                return self._bus

        class Target:
            @RT.subscribe_event(
                _FakeSelectionChangedEvent,
                priority="HIGH",
                thread_affinity="UI",
                failure_boundary="my.typed.boundary",
                no_failure_interception=True,
            )
            def a_first(self, event: Any) -> None:
                pass

            @RT.subscribe_event(
                provider_id="dev.example.p",
                event_id="topic.one",
                priority="LOW",
                failure_boundary="my.custom.boundary",
                no_failure_interception=False,
            )
            def b_second(self, event: Any) -> None:
                pass

        prev_conn = getattr(RT._THREAD_STATE, "connection", None)
        try:
            conn_ok = FakeConn(fail_on_custom=False)
            RT._THREAD_STATE.connection = conn_ok
            regs = RT.register_event_subscribers(FakeCtx(FakeSdkBus(conn_ok)), Target())
            self.assertEqual(len(regs), 2)
            self.assertEqual(len(overload_calls), 2)

            owner0, method0, hid0, args0 = overload_calls[0]
            self.assertEqual(owner0, "dev.turboism.sdk.event.EventBus")
            self.assertEqual(method0, "subscribeDescriptor")
            self.assertEqual(hid0, 10)
            payload0 = args0[0]
            self.assertEqual(
                payload0["eventType"],
                "dev.turboism.sdk.cubism.event.SelectionChangedEvent",
            )
            self.assertEqual(payload0["priority"].name, "HIGH")
            self.assertEqual(payload0["threadAffinity"].name, "UI")
            self.assertEqual(payload0["failureBoundary"], "my.typed.boundary")
            self.assertIs(payload0["noFailureInterception"], True)
            self.assertIn("a_first", payload0["signature"])
            self.assertTrue(callable(payload0["listener"]))

            owner1, method1, hid1, args1 = overload_calls[1]
            self.assertEqual(owner1, "dev.turboism.sdk.event.EventBus")
            self.assertEqual(method1, "subscribeDescriptor")
            self.assertEqual(hid1, 10)
            payload1 = args1[0]
            self.assertEqual(payload1["providerId"], "dev.example.p")
            self.assertEqual(payload1["eventId"], "topic.one")
            self.assertEqual(payload1["priority"].name, "LOW")
            self.assertEqual(payload1["threadAffinity"].name, "ASYNC")
            self.assertEqual(payload1["failureBoundary"], "my.custom.boundary")
            self.assertIs(payload1["noFailureInterception"], False)
            self.assertIn("b_second", payload1["signature"])
            self.assertTrue(callable(payload1["listener"]))

            # Rollback on second descriptor failure
            closed.clear()
            conn_fail = FakeConn(fail_on_custom=True)
            RT._THREAD_STATE.connection = conn_fail
            with self.assertRaisesRegex(PermissionError, "custom descriptor denied"):
                RT.register_event_subscribers(FakeCtx(FakeSdkBus(conn_fail)), Target())
            self.assertEqual(len(closed), 1)
        finally:
            if prev_conn is None:
                if hasattr(RT._THREAD_STATE, "connection"):
                    delattr(RT._THREAD_STATE, "connection")
            else:
                RT._THREAD_STATE.connection = prev_conn

    def test_handle_callback_frame_propagates_active_plugin_phase_and_clears_in_finally(
        self,
    ) -> None:
        conn = RT.BridgeConnection.__new__(RT.BridgeConnection)
        conn._cb_lock = threading.Lock()
        conn._callbacks = {}
        conn._owner_callbacks = {}
        conn._owner_phase_callbacks = {}
        conn._callback_owners = {}
        conn._owner_active_phase = {}
        conn._next_cb_id = 1
        conn._slow_routes = set()
        conn.send_frame = lambda _frame: None

        observed: dict[str, Any] = {}
        nested_ids: list[int] = []

        def on_event() -> None:
            observed["owner_id"] = getattr(RT._THREAD_STATE, "owner_id", None)
            observed["callback_phase"] = getattr(RT._THREAD_STATE, "callback_phase", None)
            nested_ids.append(conn.register_callback(lambda: "nested"))

        # Register an init-phase callback, then transition plugin to active "enable" phase.
        init_cb = conn.register_callback(on_event, owner_id="plugin:demo", phase="init")
        conn._set_owner_phase("plugin:demo", "enable")

        after_thread_state: dict[str, Any] = {}

        def run_on_daemon() -> None:
            # Fresh thread starts with unset owner_id and callback_phase.
            conn._handle_callback_frame({"cb": init_cb, "async": True, "a": []})
            after_thread_state["owner_id"] = getattr(RT._THREAD_STATE, "owner_id", None)
            after_thread_state["callback_phase"] = getattr(RT._THREAD_STATE, "callback_phase", None)

        worker = threading.Thread(target=run_on_daemon, daemon=True)
        worker.start()
        worker.join(timeout=5.0)
        self.assertFalse(worker.is_alive())

        self.assertEqual(observed["owner_id"], "plugin:demo")
        self.assertEqual(observed["callback_phase"], "enable")
        self.assertIsNone(after_thread_state["owner_id"])
        self.assertIsNone(after_thread_state["callback_phase"])
        self.assertEqual(len(nested_ids), 1)
        nested_cb = nested_ids[0]
        self.assertIn(nested_cb, conn._owner_phase_callbacks[("plugin:demo", "enable")])

        # PL_DISABLE cleans up the nested enable-phase callback while preserving the init callback.
        released = conn.release_owner_phase_callbacks("plugin:demo", "enable")
        self.assertEqual(released, 1)
        self.assertNotIn(nested_cb, conn._callbacks)
        self.assertIn(init_cb, conn._callbacks)

    def test_failed_invoke_method_and_overload_release_allocated_callbacks(self) -> None:
        conn = RT.BridgeConnection.__new__(RT.BridgeConnection)
        conn._cb_lock = threading.Lock()
        conn._callbacks = {}
        conn._owner_callbacks = {}
        conn._owner_phase_callbacks = {}
        conn._callback_owners = {}
        conn._owner_active_phase = {}
        conn._next_cb_id = 1
        conn._closed = False

        def fail_request(_op: str, _body: dict[str, Any]) -> Any:
            raise RT.SdkException("permission denied", code="PERMISSION_DENIED")

        conn.request = fail_request  # type: ignore[method-assign]

        class CallbackObj:
            def on_event(self, _ev: Any) -> None:
                pass

            def on_error(self, _err: Any) -> None:
                pass

        prev_owner = getattr(RT._THREAD_STATE, "owner_id", None)
        prev_phase = getattr(RT._THREAD_STATE, "callback_phase", None)
        RT._THREAD_STATE.owner_id = "plugin:demo"
        RT._THREAD_STATE.callback_phase = "enable"
        try:
            # 1. Failed invoke_method releases both $cb and $cbm callback IDs.
            with self.assertRaises(RT.SdkException):
                conn.invoke_method(42, 10, (lambda _x: None, CallbackObj()))
            self.assertEqual(conn._callbacks, {})
            self.assertEqual(conn._owner_callbacks, {})
            self.assertEqual(conn._owner_phase_callbacks, {})
            self.assertEqual(conn._callback_owners, {})

            # 2. Failed invoke_overload releases nested $cb callback IDs (e.g. subscribeDescriptor map).
            with self.assertRaises(RT.SdkException):
                conn.invoke_overload(
                    "dev.turboism.sdk.event.EventBus",
                    "subscribeDescriptor",
                    10,
                    ({"eventType": "x", "listener": lambda _ev: None},),
                )
            self.assertEqual(conn._callbacks, {})
            self.assertEqual(conn._owner_callbacks, {})
            self.assertEqual(conn._owner_phase_callbacks, {})
            self.assertEqual(conn._callback_owners, {})

            # 3. Partial to_wire marshaling failure releases earlier callbacks from the same call.
            with self.assertRaises(TypeError):
                conn.invoke_method(42, 10, (lambda _x: None, object()))
            self.assertEqual(conn._callbacks, {})
            self.assertEqual(conn._owner_callbacks, {})
            self.assertEqual(conn._owner_phase_callbacks, {})
            self.assertEqual(conn._callback_owners, {})
        finally:
            RT._THREAD_STATE.owner_id = prev_owner
            RT._THREAD_STATE.callback_phase = prev_phase

    def test_request_inline_rel_cbs_releases_sync_one_shot_callbacks_without_leak(self) -> None:
        conn = RT.BridgeConnection.__new__(RT.BridgeConnection)
        conn._cb_lock = threading.Lock()
        conn._pending_lock = threading.Lock()
        conn._shm_ack_lock = threading.Lock()
        conn._callbacks = {}
        conn._owner_callbacks = {}
        conn._owner_phase_callbacks = {}
        conn._callback_owners = {}
        conn._pending = {}
        conn._next_cb_id = 1
        conn._next_req_id = 1
        conn._last_shm_acked_req_id = 0
        conn._closed = False
        conn._slow_routes = set()

        inline_release = True

        def fake_send_frame(frame: dict[str, Any]) -> None:
            req_id = frame["id"]
            with conn._pending_lock:
                evt, box, _exec_id = conn._pending.pop(req_id)
            cb_ids = [
                arg["$cb"]
                for arg in frame.get("a", [])
                if isinstance(arg, dict) and isinstance(arg.get("$cb"), int)
            ]
            resp: dict[str, Any] = {"t": "RES", "id": req_id, "ok": True, "v": "ok"}
            if inline_release and cb_ids:
                resp["relCbs"] = cb_ids
            box.append(resp)
            evt.set()

        conn.send_frame = fake_send_frame

        prev_owner = getattr(RT._THREAD_STATE, "owner_id", None)
        prev_phase = getattr(RT._THREAD_STATE, "callback_phase", None)
        RT._THREAD_STATE.owner_id = "plugin:sync-tx"
        RT._THREAD_STATE.callback_phase = "enable"
        try:
            # 10,000 synchronous one-shot invocations across INV and OVL paths leave zero leaked callbacks.
            for idx in range(5000):
                self.assertEqual(conn.invoke_method(10, 1, (lambda i=idx: i,)), "ok")
                self.assertEqual(
                    conn.invoke_overload(
                        "dev.turboism.sdk.cubism.transaction.AuthoringTransactionService",
                        "execute",
                        1,
                        (lambda i=idx: i,),
                    ),
                    "ok",
                )
            self.assertEqual(conn._callbacks, {})
            self.assertEqual(conn._owner_callbacks, {})
            self.assertEqual(conn._owner_phase_callbacks, {})
            self.assertEqual(conn._callback_owners, {})

            # Async or managed-handle calls omit relCbs so the callback stays registered.
            inline_release = False
            self.assertEqual(conn.invoke_method(11, 1, (lambda: "keep",)), "ok")
            self.assertEqual(len(conn._callbacks), 1)
            self.assertEqual(len(conn._owner_callbacks["plugin:sync-tx"]), 1)
            self.assertEqual(len(conn._owner_phase_callbacks[("plugin:sync-tx", "enable")]), 1)
        finally:
            RT._THREAD_STATE.owner_id = prev_owner
            RT._THREAD_STATE.callback_phase = prev_phase

    def test_cb_release_frame_phase_extension_releases_enable_phase_idempotently(self) -> None:
        conn = RT.BridgeConnection.__new__(RT.BridgeConnection)
        conn._cb_lock = threading.Lock()
        conn._callbacks = {}
        conn._owner_callbacks = {}
        conn._owner_phase_callbacks = {}
        conn._callback_owners = {}
        conn._next_cb_id = 1
        conn._slow_routes = set()

        cb_init = conn.register_callback(lambda: "init", owner_id="plugin:phase", phase="init")
        cb_en1 = conn.register_callback(lambda: "en1", owner_id="plugin:phase", phase="enable")
        cb_en2 = conn.register_callback(lambda: "en2", owner_id="plugin:phase", phase="enable")
        cb_other = conn.register_callback(lambda: "other", owner_id="plugin:other", phase="enable")

        conn._handle_callback_release_frame(
            {"t": "CB_RELEASE", "owner": "plugin:phase", "phase": "enable"}
        )
        self.assertNotIn(cb_en1, conn._callbacks)
        self.assertNotIn(cb_en2, conn._callbacks)
        self.assertIn(cb_init, conn._callbacks)
        self.assertIn(cb_other, conn._callbacks)
        self.assertNotIn(("plugin:phase", "enable"), conn._owner_phase_callbacks)

        # Repeated phase CB_RELEASE is a safe no-op.
        conn._handle_callback_release_frame(
            {"t": "CB_RELEASE", "owner": "plugin:phase", "phase": "enable"}
        )
        self.assertIn(cb_init, conn._callbacks)
        self.assertIn(cb_other, conn._callbacks)

    def test_bridge_connection_parses_hello_ack_capabilities_and_defaults_empty(self) -> None:
        import io

        conn = RT.BridgeConnection(io.BufferedReader(io.BytesIO()), io.BufferedWriter(io.BytesIO()))
        self.assertFalse(conn.has_capability("event_bus.subscribe_descriptor"))

        conn._set_capabilities(None)
        self.assertFalse(conn.has_capability("event_bus.subscribe_descriptor"))

        conn._set_capabilities(["event_bus.subscribe_descriptor", "", 123])
        self.assertTrue(conn.has_capability("event_bus.subscribe_descriptor"))
        self.assertFalse(conn.has_capability("unknown.capability"))

        # Verify dispatch_loop caches capabilities on HELLO_ACK and defaults empty when absent
        frames_with_caps = iter(
            [
                {
                    "t": "HELLO_ACK",
                    "v": 3,
                    "syncRequired": False,
                    "capabilities": ["event_bus.subscribe_descriptor"],
                },
                None,
            ]
        )
        ack_seen: list[dict[str, Any]] = []
        conn_modern = RT.BridgeConnection(
            io.BufferedReader(io.BytesIO()), io.BufferedWriter(io.BytesIO())
        )
        conn_modern.read_frame = lambda: next(frames_with_caps)  # type: ignore[method-assign]
        conn_modern.dispatch_loop(
            run_handler=lambda _f: None,
            hello_ack_handler=lambda f: ack_seen.append(f),
        )
        self.assertEqual(len(ack_seen), 1)
        self.assertTrue(conn_modern.has_capability("event_bus.subscribe_descriptor"))

        frames_legacy = iter(
            [
                {"t": "HELLO_ACK", "v": 3, "syncRequired": False},
                None,
            ]
        )
        conn_legacy = RT.BridgeConnection(
            io.BufferedReader(io.BytesIO()), io.BufferedWriter(io.BytesIO())
        )
        conn_legacy.read_frame = lambda: next(frames_legacy)  # type: ignore[method-assign]
        conn_legacy.dispatch_loop(run_handler=lambda _f: None)
        self.assertFalse(conn_legacy.has_capability("event_bus.subscribe_descriptor"))

    def test_register_event_subscribers_falls_back_on_legacy_host_without_capability(self) -> None:
        overload_calls: list[tuple[str, str, int, tuple[Any, ...]]] = []
        fallback_calls: list[tuple[str, tuple[Any, ...]]] = []

        class FakeReg:
            def __init__(self, label: str) -> None:
                self.label = label

            def close(self) -> None:
                pass

        class LegacyConn(RT.BridgeConnection):
            def __init__(self) -> None:
                self._capabilities = frozenset()
                self._warned_missing_capabilities = set()

            def invoke_overload(
                self, owner: str, member: str, handle_id: int, args: tuple[Any, ...]
            ) -> Any:
                overload_calls.append((owner, member, handle_id, args))
                raise AssertionError("subscribeDescriptor must not be called on legacy host")

        class FakeLegacySdkBus(RT.SdkObject):
            __turboism_type__: ClassVar[str] = "dev.turboism.sdk.event.EventBus"

            def __init__(self, conn: Any) -> None:
                self._handle_id = 11
                self._conn = conn

            def subscribe(self, *args: Any) -> FakeReg:
                fallback_calls.append(("subscribe", args))
                return FakeReg("sub")

            def subscribe_custom(self, *args: Any) -> FakeReg:
                fallback_calls.append(("subscribe_custom", args))
                return FakeReg("sub_custom")

        class FakeCtx:
            def __init__(self, bus: FakeLegacySdkBus) -> None:
                self._bus = bus

            def event_bus(self) -> FakeLegacySdkBus:
                return self._bus

        class Target:
            @RT.subscribe_event(
                _FakeSelectionChangedEvent,
                priority="HIGH",
                thread_affinity="UI",
                failure_boundary="my.typed.boundary",
                no_failure_interception=True,
            )
            def a_first(self, event: Any) -> None:
                pass

            @RT.subscribe_event(
                provider_id="dev.example.p",
                event_id="topic.one",
                priority="LOW",
                failure_boundary="my.custom.boundary",
            )
            def b_second(self, event: Any) -> None:
                pass

        prev_conn = getattr(RT._THREAD_STATE, "connection", None)
        try:
            legacy_conn = LegacyConn()
            RT._THREAD_STATE.connection = legacy_conn
            with warnings.catch_warnings(record=True) as caught:
                warnings.simplefilter("always")
                regs = RT.register_event_subscribers(
                    FakeCtx(FakeLegacySdkBus(legacy_conn)), Target()
                )
            self.assertEqual(len(regs), 2)
            self.assertEqual(overload_calls, [])
            self.assertEqual(len(fallback_calls), 2)
            self.assertEqual(fallback_calls[0][0], "subscribe")
            self.assertEqual(
                fallback_calls[0][1][0],
                RT._WireClassRef("dev.turboism.sdk.cubism.event.SelectionChangedEvent"),
            )
            self.assertEqual(fallback_calls[0][1][1].name, "HIGH")
            self.assertEqual(fallback_calls[0][1][2].name, "UI")
            self.assertEqual(fallback_calls[1][0], "subscribe_custom")
            self.assertEqual(fallback_calls[1][1][:2], ("dev.example.p", "topic.one"))
            self.assertEqual(fallback_calls[1][1][2].name, "LOW")

            # One-time warning emitted despite two subscribers having descriptor-only metadata
            user_warnings = [w for w in caught if issubclass(w.category, UserWarning)]
            self.assertEqual(len(user_warnings), 1)
            self.assertIn("event_bus.subscribe_descriptor", str(user_warnings[0].message))
        finally:
            if prev_conn is None:
                if hasattr(RT._THREAD_STATE, "connection"):
                    delattr(RT._THREAD_STATE, "connection")
            else:
                RT._THREAD_STATE.connection = prev_conn

    def test_async_callback_mailbox_preserves_per_owner_fifo_and_bounds_worker_threads(
        self,
    ) -> None:
        import io
        import time

        conn = RT.BridgeConnection(io.BytesIO(), io.BytesIO())
        conn._async_callback_max_workers = 3
        conn._async_mailbox_capacity = 256
        conn.send_frame = lambda _frame: None  # type: ignore[method-assign]

        lock = threading.Lock()
        alpha_order: list[int] = []
        beta_order: list[int] = []
        alpha_active = 0
        alpha_overlap = False
        seen_threads: set[int] = set()
        alpha_total = 120
        beta_total = 20
        alpha_done = threading.Event()
        beta_done = threading.Event()

        def on_alpha(seq: int) -> None:
            nonlocal alpha_active, alpha_overlap
            with lock:
                seen_threads.add(threading.get_ident())
                alpha_active += 1
                if alpha_active > 1:
                    alpha_overlap = True
            if seq % 25 == 0:
                time.sleep(0.004)
            with lock:
                alpha_order.append(seq)
                alpha_active -= 1
                if len(alpha_order) == alpha_total:
                    alpha_done.set()

        def on_beta(seq: int) -> None:
            with lock:
                seen_threads.add(threading.get_ident())
                beta_order.append(seq)
                if len(beta_order) == beta_total:
                    beta_done.set()

        cb_alpha = conn.register_callback(on_alpha, owner_id="plugin:alpha", phase="enable")
        cb_beta = conn.register_callback(on_beta, owner_id="plugin:beta", phase="enable")

        try:
            for i in range(alpha_total):
                conn._dispatch_callback_frame({"t": "CB", "cb": cb_alpha, "async": True, "a": [i]})
                if i < beta_total:
                    conn._dispatch_callback_frame(
                        {"t": "CB", "cb": cb_beta, "async": True, "a": [i]}
                    )

            self.assertTrue(alpha_done.wait(timeout=10.0), "alpha mailbox did not finish draining")
            self.assertTrue(beta_done.wait(timeout=10.0), "beta mailbox did not finish draining")
            self.assertFalse(alpha_overlap, "same-owner async callbacks must never overlap")
            self.assertEqual(alpha_order, list(range(alpha_total)))
            self.assertEqual(beta_order, list(range(beta_total)))
            self.assertLessEqual(len(seen_threads), 3)
        finally:
            conn._shutdown_callback_executors()

    def test_async_callback_mailbox_eliminates_slow_route_race_and_orders_diag_frames(
        self,
    ) -> None:
        import io
        import time

        conn = RT.BridgeConnection(io.BytesIO(), io.BytesIO())
        conn._async_callback_max_workers = 4
        sent_frames: list[dict[str, Any]] = []
        sent_lock = threading.Lock()
        all_done = threading.Event()

        def capture_frame(frame: dict[str, Any]) -> None:
            with sent_lock:
                sent_frames.append(frame)

        conn.send_frame = capture_frame  # type: ignore[method-assign]

        def handler(slow: bool) -> None:
            if slow:
                time.sleep(0.03)
            else:
                all_done.set()

        cb_id = conn.register_callback(handler, owner_id="plugin:slowrace", phase="enable")
        try:
            conn._dispatch_callback_frame(
                {
                    "t": "CB",
                    "cb": cb_id,
                    "owner": "plugin:slowrace",
                    "async": True,
                    "evt": "dev.turboism.sdk.runtime.PluginLifecycleEvent$Before",
                    "slowNs": 10_000_000,
                    "routeId": 901,
                    "a": [True],
                }
            )
            conn._dispatch_callback_frame(
                {
                    "t": "CB",
                    "cb": cb_id,
                    "owner": "plugin:slowrace",
                    "async": True,
                    "evt": "dev.turboism.sdk.runtime.PluginLifecycleEvent$Before",
                    "slowNs": 10_000_000,
                    "routeId": 901,
                    "a": [False],
                }
            )
            self.assertTrue(all_done.wait(timeout=5.0))
            # Wait for the mailbox drain worker to finish sending the final CB_DIAG(ok).
            pool = conn._async_callback_pool
            if pool is not None:
                pool.shutdown(wait=True)
                conn._async_callback_pool = None
            statuses = [f["status"] for f in sent_frames if f.get("t") == "CB_DIAG"]
            self.assertEqual(statuses, ["slow", "ok"])
            self.assertNotIn(901, conn._slow_routes)
        finally:
            conn._shutdown_callback_executors()

    def test_callback_release_paths_clean_slow_routes_and_idle_mailboxes(self) -> None:
        import io
        import time

        conn = RT.BridgeConnection(io.BytesIO(), io.BytesIO())
        conn.send_frame = lambda _frame: None  # type: ignore[method-assign]

        def slow_fn() -> None:
            time.sleep(0.015)

        cb1 = conn.register_callback(slow_fn, owner_id="plugin:r1", phase="init")
        cb2 = conn.register_callback(slow_fn, owner_id="plugin:r2", phase="enable")
        cb3 = conn.register_callback(slow_fn, owner_id="plugin:r3", phase="enable")
        cb4 = conn.register_callback(slow_fn, owner_id="plugin:r4", phase="init")
        cb5 = conn.register_callback(slow_fn, owner_id="plugin:r5", phase="init")

        for cid, route_id in ((cb1, 101), (cb2, 102), (cb3, 103), (cb4, 104), (cb5, 105)):
            conn._handle_callback_frame(
                {
                    "cb": cid,
                    "async": True,
                    "evt": "dev.turboism.sdk.runtime.PluginLifecycleEvent$Before",
                    "slowNs": 1_000_000,
                    "routeId": route_id,
                    "a": [],
                }
            )
        self.assertEqual(conn._slow_routes, {101, 102, 103, 104, 105})

        # Seed idle mailboxes to verify cleanup on release.
        for owner in ("plugin:r1", "plugin:r2", "plugin:r3", "plugin:r4", "plugin:r5"):
            conn._async_mailboxes[owner] = RT._OwnerCallbackMailbox(owner)

        self.assertTrue(conn.release_callback(cb1))
        self.assertNotIn(101, conn._slow_routes)
        self.assertNotIn("plugin:r1", conn._async_mailboxes)

        self.assertEqual(conn.release_callbacks([cb2]), 1)
        self.assertNotIn(102, conn._slow_routes)
        self.assertNotIn("plugin:r2", conn._async_mailboxes)

        self.assertEqual(conn.release_owner_phase_callbacks("plugin:r3", "enable"), 1)
        self.assertNotIn(103, conn._slow_routes)
        self.assertNotIn("plugin:r3", conn._async_mailboxes)

        self.assertEqual(conn.release_owner_callbacks("plugin:r4"), 1)
        self.assertNotIn(104, conn._slow_routes)
        self.assertNotIn("plugin:r4", conn._async_mailboxes)

        conn._handle_callback_release_frame({"t": "CB_RELEASE", "owner": "plugin:r5", "cb": cb5})
        self.assertNotIn(105, conn._slow_routes)
        self.assertNotIn("plugin:r5", conn._async_mailboxes)
        self.assertEqual(conn._slow_routes, set())
        self.assertEqual(conn._callback_routes, {})

    def test_handle_callback_frame_catches_base_exception_for_sync_and_async_without_killing_workers(
        self,
    ) -> None:
        import io

        conn = RT.BridgeConnection(io.BytesIO(), io.BytesIO())
        conn._async_callback_max_workers = 1
        conn._sync_callback_max_workers = 1
        sent_frames: list[dict[str, Any]] = []
        sent_lock = threading.Lock()
        sync_events: dict[int, threading.Event] = {}
        async_diag_done = threading.Event()
        async_followup_done = threading.Event()

        def capture_frame(frame: dict[str, Any]) -> None:
            with sent_lock:
                sent_frames.append(frame)
                if frame.get("t") == "CBR":
                    ev = sync_events.get(int(frame["id"]))
                    if ev is not None:
                        ev.set()
                elif frame.get("t") == "CB_DIAG" and frame.get("status") == "failed":
                    async_diag_done.set()

        conn.send_frame = capture_frame  # type: ignore[method-assign]

        def raise_sys_exit() -> None:
            raise SystemExit(1)

        def raise_kb_interrupt() -> None:
            raise KeyboardInterrupt("user interrupt")

        def raise_gen_exit() -> None:
            raise GeneratorExit()

        def ok_sync() -> str:
            return "alive"

        def ok_async() -> None:
            async_followup_done.set()

        cb_sys = conn.register_callback(raise_sys_exit, owner_id="plugin:be", phase="enable")
        cb_kb = conn.register_callback(raise_kb_interrupt, owner_id="plugin:be", phase="enable")
        cb_gen = conn.register_callback(raise_gen_exit, owner_id="plugin:be", phase="enable")
        cb_ok_sync = conn.register_callback(ok_sync, owner_id="plugin:be", phase="enable")
        cb_ok_async = conn.register_callback(ok_async, owner_id="plugin:be", phase="enable")

        try:
            for req_id, cid, expected_type in (
                (1, cb_sys, "SystemExit"),
                (2, cb_kb, "KeyboardInterrupt"),
                (3, cb_gen, "GeneratorExit"),
            ):
                ev = threading.Event()
                sync_events[req_id] = ev
                conn._dispatch_callback_frame(
                    {"t": "CB", "cb": cid, "id": req_id, "async": False, "a": []}
                )
                self.assertTrue(ev.wait(timeout=5.0), f"Missing CBR for {expected_type}")
                cbr = next(f for f in sent_frames if f.get("t") == "CBR" and f.get("id") == req_id)
                self.assertIs(cbr["ok"], False)
                self.assertIn(expected_type, cbr["msg"])

            # Single-worker sync pool must still be alive after BaseException.
            ok_ev = threading.Event()
            sync_events[4] = ok_ev
            conn._dispatch_callback_frame(
                {"t": "CB", "cb": cb_ok_sync, "id": 4, "async": False, "a": []}
            )
            self.assertTrue(ok_ev.wait(timeout=5.0))
            ok_cbr = next(f for f in sent_frames if f.get("t") == "CBR" and f.get("id") == 4)
            self.assertIs(ok_cbr["ok"], True)
            self.assertEqual(ok_cbr["v"], "alive")

            # Async SystemExit must emit CB_DIAG(status="failed", errType="SystemExit")
            # and keep the single-worker async pool alive for subsequent events.
            conn._dispatch_callback_frame(
                {
                    "t": "CB",
                    "cb": cb_sys,
                    "owner": "plugin:be",
                    "async": True,
                    "evt": "dev.turboism.sdk.cubism.backup.BackupLifecycleEvent$Before",
                    "routeId": 555,
                    "a": [],
                }
            )
            conn._dispatch_callback_frame(
                {"t": "CB", "cb": cb_ok_async, "owner": "plugin:be", "async": True, "a": []}
            )
            self.assertTrue(async_diag_done.wait(timeout=5.0))
            self.assertTrue(async_followup_done.wait(timeout=5.0))
            diag = next(f for f in sent_frames if f.get("t") == "CB_DIAG")
            self.assertEqual(diag["status"], "failed")
            self.assertEqual(diag["errType"], "SystemExit")
            self.assertEqual(diag["routeId"], 555)
        finally:
            conn._shutdown_callback_executors()

    def test_sync_callback_pool_isolated_from_slow_async_mailbox_and_enforces_capacity_and_close(
        self,
    ) -> None:
        import io

        conn = RT.BridgeConnection(io.BytesIO(), io.BytesIO())
        conn._async_callback_max_workers = 1
        conn._sync_callback_max_workers = 2
        conn._sync_callback_max_in_flight = 2
        sent_frames: list[dict[str, Any]] = []
        sent_lock = threading.Lock()
        cbr_events: dict[int, threading.Event] = {}

        def capture_frame(frame: dict[str, Any]) -> None:
            with sent_lock:
                sent_frames.append(frame)
                if frame.get("t") == "CBR":
                    ev = cbr_events.get(int(frame["id"]))
                    if ev is not None:
                        ev.set()

        conn.send_frame = capture_frame  # type: ignore[method-assign]

        async_entered = threading.Event()
        release_async = threading.Event()
        sync_entered = threading.Event()
        release_sync = threading.Event()

        def blocking_async() -> None:
            async_entered.set()
            release_async.wait(timeout=5.0)

        def fast_sync() -> str:
            return "fast-sync-ok"

        def blocking_sync() -> str:
            sync_entered.set()
            release_sync.wait(timeout=5.0)
            return "unblocked"

        cb_async = conn.register_callback(blocking_async, owner_id="plugin:iso", phase="enable")
        cb_sync_fast = conn.register_callback(fast_sync, owner_id="plugin:iso", phase="enable")

        cap_conn = RT.BridgeConnection(io.BytesIO(), io.BytesIO())
        cap_conn._sync_callback_max_workers = 2
        cap_conn._sync_callback_max_in_flight = 1
        cap_conn.send_frame = capture_frame  # type: ignore[method-assign]
        cb_sync_block = cap_conn.register_callback(
            blocking_sync, owner_id="plugin:cap", phase="enable"
        )
        cb_sync_fast2 = cap_conn.register_callback(fast_sync, owner_id="plugin:cap", phase="enable")

        try:
            # 1. Slow async callback on plugin:iso does NOT block sync callback on plugin:iso.
            conn._dispatch_callback_frame(
                {"t": "CB", "cb": cb_async, "owner": "plugin:iso", "async": True, "a": []}
            )
            self.assertTrue(async_entered.wait(timeout=5.0))

            ev_fast = threading.Event()
            cbr_events[10] = ev_fast
            conn._dispatch_callback_frame(
                {
                    "t": "CB",
                    "cb": cb_sync_fast,
                    "owner": "plugin:iso",
                    "id": 10,
                    "async": False,
                    "a": [],
                }
            )
            self.assertTrue(ev_fast.wait(timeout=5.0))
            fast_cbr = next(f for f in sent_frames if f.get("id") == 10)
            self.assertIs(fast_cbr["ok"], True)
            self.assertEqual(fast_cbr["v"], "fast-sync-ok")

            # 2. Saturating sync capacity (max_in_flight=1) fails fast with CBR(ok=False).
            ev_block = threading.Event()
            cbr_events[11] = ev_block
            cap_conn._dispatch_callback_frame(
                {"t": "CB", "cb": cb_sync_block, "id": 11, "async": False, "a": []}
            )
            self.assertTrue(sync_entered.wait(timeout=5.0))

            ev_overflow = threading.Event()
            cbr_events[12] = ev_overflow
            cap_conn._dispatch_callback_frame(
                {"t": "CB", "cb": cb_sync_fast2, "id": 12, "async": False, "a": []}
            )
            self.assertTrue(ev_overflow.wait(timeout=5.0))
            overflow_cbr = next(f for f in sent_frames if f.get("id") == 12)
            self.assertIs(overflow_cbr["ok"], False)
            self.assertIn("capacity exceeded", overflow_cbr["msg"])

            release_sync.set()
            self.assertTrue(ev_block.wait(timeout=5.0))

            # 3. Closed connection fails fast with CBR(ok=False).
            cap_conn._closed = True
            ev_closed = threading.Event()
            cbr_events[13] = ev_closed
            cap_conn._dispatch_callback_frame(
                {"t": "CB", "cb": cb_sync_fast2, "id": 13, "async": False, "a": []}
            )
            self.assertTrue(ev_closed.wait(timeout=5.0))
            closed_cbr = next(f for f in sent_frames if f.get("id") == 13)
            self.assertIs(closed_cbr["ok"], False)
            self.assertIn("closed", closed_cbr["msg"])
        finally:
            release_async.set()
            release_sync.set()
            conn._shutdown_callback_executors()
            cap_conn._shutdown_callback_executors()

    def test_async_mailbox_capacity_overflow_drops_deterministically_and_emits_diagnostic(
        self,
    ) -> None:
        import io

        conn = RT.BridgeConnection(io.BytesIO(), io.BytesIO())
        conn._async_callback_max_workers = 1
        conn._async_mailbox_capacity = 2
        sent_frames: list[dict[str, Any]] = []
        conn.send_frame = lambda frame: sent_frames.append(frame)  # type: ignore[method-assign]

        first_started = threading.Event()
        release_first = threading.Event()
        executed: list[int] = []
        done = threading.Event()

        def handler(seq: int) -> None:
            if seq == 0:
                first_started.set()
                release_first.wait(timeout=5.0)
            executed.append(seq)
            if len(executed) == 3:
                done.set()

        cb_id = conn.register_callback(handler, owner_id="plugin:cap", phase="enable")
        try:
            # Frame 0 starts executing and blocks; frames 1 and 2 fill capacity=2; frame 3 overflows.
            conn._dispatch_callback_frame(
                {"t": "CB", "cb": cb_id, "owner": "plugin:cap", "async": True, "a": [0]}
            )
            self.assertTrue(first_started.wait(timeout=5.0))
            conn._dispatch_callback_frame(
                {"t": "CB", "cb": cb_id, "owner": "plugin:cap", "async": True, "a": [1]}
            )
            conn._dispatch_callback_frame(
                {"t": "CB", "cb": cb_id, "owner": "plugin:cap", "async": True, "a": [2]}
            )
            conn._dispatch_callback_frame(
                {
                    "t": "CB",
                    "cb": cb_id,
                    "owner": "plugin:cap",
                    "async": True,
                    "evt": "dev.turboism.sdk.runtime.PluginLifecycleEvent$Before",
                    "routeId": 707,
                    "a": [3],
                }
            )
            release_first.set()
            self.assertTrue(done.wait(timeout=5.0))
            self.assertEqual(executed, [0, 1, 2])
            self.assertEqual(len(sent_frames), 1)
            self.assertEqual(sent_frames[0]["t"], "CB_DIAG")
            self.assertEqual(sent_frames[0]["status"], "failed")
            self.assertEqual(sent_frames[0]["errType"], "CallbackMailboxOverflow")
            self.assertEqual(sent_frames[0]["routeId"], 707)
        finally:
            release_first.set()
            conn._shutdown_callback_executors()

    def test_dispatch_loop_shutdown_clears_queues_slow_routes_and_shuts_down_executors(
        self,
    ) -> None:
        import io
        import struct

        frames_in = [
            {"t": "SHUTDOWN"},
        ]
        raw_in = bytearray()
        for frame in frames_in:
            payload = RT.msgpack_encode(frame)
            raw_in.extend(struct.pack(">I", len(payload)))
            raw_in.extend(payload)

        reader = io.BytesIO(bytes(raw_in))
        writer = io.BytesIO()
        conn = RT.BridgeConnection(reader, writer)  # type: ignore[arg-type]
        conn._slow_routes.add(42)
        conn._callback_routes[1] = {42}
        mailbox = RT._OwnerCallbackMailbox("plugin:shut")
        mailbox.queue.append({"t": "CB", "cb": 1, "async": True, "a": []})
        conn._async_mailboxes["plugin:shut"] = mailbox
        # Force lazy creation of both pools before shutdown.
        with conn._callback_pool_lock:
            conn._ensure_async_callback_pool_unlocked()
            conn._ensure_sync_callback_pool_unlocked()

        conn.dispatch_loop(run_handler=lambda _f: None)

        self.assertTrue(conn._closed)
        self.assertEqual(conn._slow_routes, set())
        self.assertEqual(conn._callback_routes, {})
        self.assertEqual(conn._async_mailboxes, {})
        self.assertIsNone(conn._async_callback_pool)
        self.assertIsNone(conn._sync_callback_pool)

    def test_rel_cbs_and_cb_release_reject_cross_owner_callbacks(self) -> None:
        import io

        conn = RT.BridgeConnection(io.BytesIO(), io.BytesIO())  # type: ignore[arg-type]
        cb_a1 = conn.register_callback(lambda: "a1", owner_id="script:owner-a")
        cb_a2 = conn.register_callback(lambda: "a2", owner_id="script:owner-a")
        cb_b = conn.register_callback(lambda: "b", owner_id="script:owner-b")

        # 1. Inline relCbs on RES must only release callbacks owned by the request's owner.
        def fake_send_frame(frame: dict[str, object]) -> None:
            req_id = int(frame["id"])  # type: ignore[arg-type]
            with conn._pending_lock:
                entry = conn._pending.pop(req_id, None)
            if entry is not None:
                evt, box, _eid = entry
                box.append(
                    {"t": "RES", "id": req_id, "ok": True, "v": "ok", "relCbs": [cb_a1, cb_b]}
                )
                evt.set()

        conn.send_frame = fake_send_frame  # type: ignore[method-assign]
        prev_owner = getattr(RT._THREAD_STATE, "owner_id", None)
        RT._THREAD_STATE.owner_id = "script:owner-a"
        try:
            self.assertEqual(conn.request("INV", {"m": 1, "h": None, "a": []}), "ok")
        finally:
            RT._THREAD_STATE.owner_id = prev_owner

        self.assertNotIn(cb_a1, conn._callbacks)
        self.assertIn(cb_b, conn._callbacks)
        self.assertEqual(conn._callback_owners.get(cb_b), ("script:owner-b", None))

        # 2. CB_RELEASE with cbs / cb must reject cross-owner and missing-owner releases.
        conn._handle_callback_release_frame(
            {"t": "CB_RELEASE", "owner": "script:owner-a", "cbs": [cb_a2, cb_b]}
        )
        self.assertNotIn(cb_a2, conn._callbacks)
        self.assertIn(cb_b, conn._callbacks)

        conn._handle_callback_release_frame(
            {"t": "CB_RELEASE", "owner": "script:owner-a", "cb": cb_b}
        )
        self.assertIn(cb_b, conn._callbacks)

        conn._handle_callback_release_frame({"t": "CB_RELEASE", "cbs": [cb_b]})
        self.assertIn(cb_b, conn._callbacks)

        # Matching owner release succeeds cleanly.
        conn._handle_callback_release_frame(
            {"t": "CB_RELEASE", "owner": "script:owner-b", "cb": cb_b}
        )
        self.assertNotIn(cb_b, conn._callbacks)
        self.assertEqual(conn._owner_callbacks, {})
        self.assertEqual(conn._callback_owners, {})

    def test_queued_async_and_sync_callbacks_survive_phase_release_after_enqueue(self) -> None:
        import io
        import time

        conn = RT.BridgeConnection(io.BytesIO(), io.BytesIO())  # type: ignore[arg-type]
        conn._sync_callback_max_workers = 1
        sent_frames: list[dict[str, object]] = []
        sent_lock = threading.Lock()

        def capture_send(frame: dict[str, object]) -> None:
            with sent_lock:
                sent_frames.append(dict(frame))

        conn.send_frame = capture_send  # type: ignore[method-assign]
        try:
            # --- Async mailbox path ---
            async_entered = threading.Event()
            async_release = threading.Event()
            async_target_done = threading.Event()
            async_results: list[str] = []

            def async_blocker() -> None:
                async_entered.set()
                async_release.wait(timeout=5.0)
                async_results.append("blocker")

            def async_target() -> None:
                async_results.append("target")
                async_target_done.set()

            cb_async_blocker = conn.register_callback(
                async_blocker, owner_id="plugin:queued-async", phase="enable"
            )
            cb_async_target = conn.register_callback(
                async_target, owner_id="plugin:queued-async", phase="enable"
            )

            conn._dispatch_callback_frame(
                {
                    "t": "CB",
                    "cb": cb_async_blocker,
                    "owner": "plugin:queued-async",
                    "async": True,
                    "a": [],
                }
            )
            self.assertTrue(async_entered.wait(timeout=5.0))
            # Enqueue target behind blocker, then immediately release the enable phase before it runs.
            conn._dispatch_callback_frame(
                {
                    "t": "CB",
                    "cb": cb_async_target,
                    "owner": "plugin:queued-async",
                    "async": True,
                    "a": [],
                }
            )
            conn._handle_callback_release_frame(
                {"t": "CB_RELEASE", "owner": "plugin:queued-async", "phase": "enable"}
            )
            self.assertNotIn(cb_async_target, conn._callbacks)
            async_release.set()
            self.assertTrue(async_target_done.wait(timeout=5.0))
            self.assertEqual(async_results, ["blocker", "target"])

            # --- Sync callback pool path ---
            sync_entered = threading.Event()
            sync_release = threading.Event()
            sync_target_done = threading.Event()

            def sync_blocker() -> str:
                sync_entered.set()
                sync_release.wait(timeout=5.0)
                return "sync-blocker"

            def sync_target() -> str:
                sync_target_done.set()
                return "sync-target-ok"

            cb_sync_blocker = conn.register_callback(
                sync_blocker, owner_id="plugin:queued-sync", phase="enable"
            )
            cb_sync_target = conn.register_callback(
                sync_target, owner_id="plugin:queued-sync", phase="enable"
            )

            conn._dispatch_callback_frame(
                {
                    "t": "CB",
                    "id": 9001,
                    "cb": cb_sync_blocker,
                    "owner": "plugin:queued-sync",
                    "async": False,
                    "a": [],
                }
            )
            self.assertTrue(sync_entered.wait(timeout=5.0))
            # Enqueue second sync callback on the single-worker pool, then release phase before it starts.
            conn._dispatch_callback_frame(
                {
                    "t": "CB",
                    "id": 9002,
                    "cb": cb_sync_target,
                    "owner": "plugin:queued-sync",
                    "async": False,
                    "a": [],
                }
            )
            conn._handle_callback_release_frame(
                {"t": "CB_RELEASE", "owner": "plugin:queued-sync", "phase": "enable"}
            )
            self.assertNotIn(cb_sync_target, conn._callbacks)
            sync_release.set()
            self.assertTrue(sync_target_done.wait(timeout=5.0))

            deadline = time.monotonic() + 5.0
            target_reply = None
            while time.monotonic() < deadline:
                with sent_lock:
                    for frame in sent_frames:
                        if frame.get("t") == "CBR" and frame.get("id") == 9002:
                            target_reply = frame
                            break
                if target_reply is not None:
                    break
                time.sleep(0.01)
            self.assertIsNotNone(target_reply)
            assert target_reply is not None
            self.assertTrue(target_reply.get("ok"), f"Expected ok=True CBR, got {target_reply}")
            self.assertEqual(target_reply.get("v"), "sync-target-ok")
        finally:
            conn._shutdown_callback_executors()

    def test_deferred_authoring_transaction_releases_callbacks_on_exception_and_commit_failure(
        self,
    ) -> None:
        conn = RT.BridgeConnection.__new__(RT.BridgeConnection)
        conn._cb_lock = threading.Lock()
        conn._callbacks = {}
        conn._callback_owners = {}
        conn._next_cb_id = 1
        conn._pending_releases = []
        conn._release_lock = threading.Lock()
        conn._default_owner_id = "plugin:tx-cb-test"
        conn._active_phase = "enable"

        # 1. Exception inside `with` block must release all callbacks recorded via record_call & record_overload
        with (
            self.assertRaisesRegex(RuntimeError, "boom inside tx"),
            RT.DeferredAuthoringTransaction("Abort Tx", conn) as tx,
        ):
            tx.record_call(10, 1, (lambda x: x,))
            tx.record_overload(
                "dev.turboism.sdk.event.EventBus",
                "subscribe",
                2,
                ({"$cls": "dev.turboism.sdk.cubism.event.SelectionChangedEvent"}, lambda e: None),
            )
            self.assertEqual(len(conn._callbacks), 2)
            raise RuntimeError("boom inside tx")
        self.assertEqual(
            len(conn._callbacks),
            0,
            "All callbacks allocated during a deferred transaction must be released on exception exit",
        )

        # 2. Failure in commit_transaction_batch must also release all recorded callbacks
        def failing_commit(label: str, ops: list[dict[str, Any]]) -> Any:
            raise RuntimeError("host rejected batch")

        conn.commit_transaction_batch = failing_commit  # type: ignore[method-assign]
        with (
            self.assertRaisesRegex(RuntimeError, "host rejected batch"),
            RT.DeferredAuthoringTransaction("Commit Fail Tx", conn) as tx,
        ):
            tx.record_call(11, 1, (lambda x: x > 0,))
            tx.record_overload(
                "dev.turboism.sdk.event.EventBus",
                "subscribe",
                2,
                ({"$cls": "dev.turboism.sdk.cubism.event.SelectionChangedEvent"}, lambda e: None),
            )
            self.assertEqual(len(conn._callbacks), 2)
        self.assertEqual(
            len(conn._callbacks),
            0,
            "All callbacks allocated during a deferred transaction must be released when commit fails",
        )

        # 3. Successful commit leaves non-relCbs callbacks live (registration ownership)
        committed_ops: list[dict[str, Any]] = []

        def succeeding_commit(label: str, ops: list[dict[str, Any]]) -> Any:
            committed_ops.extend(ops)
            return types.SimpleNamespace(outcome="COMMITTED", value=[None])

        conn.commit_transaction_batch = succeeding_commit  # type: ignore[method-assign]
        with RT.DeferredAuthoringTransaction("Commit OK Tx", conn) as tx:
            tx.record_overload(
                "dev.turboism.sdk.event.EventBus",
                "subscribe",
                2,
                ({"$cls": "dev.turboism.sdk.cubism.event.SelectionChangedEvent"}, lambda e: None),
            )
            self.assertEqual(len(conn._callbacks), 1)
        self.assertEqual(len(committed_ops), 1)
        self.assertEqual(
            len(conn._callbacks),
            1,
            "Successful commit must not prematurely release registration-owned callbacks",
        )

    def test_send_frame_writes_header_and_payload_in_single_call_and_matches_wire_bytes(
        self,
    ) -> None:
        class CountingWriter:
            def __init__(self) -> None:
                self.write_calls: list[bytes] = []
                self.flushes = 0

            def write(self, data: bytes | bytearray | memoryview) -> int:
                chunk = bytes(data)
                self.write_calls.append(chunk)
                return len(chunk)

            def flush(self) -> None:
                self.flushes += 1

        writer = CountingWriter()
        conn = RT.BridgeConnection(io.BytesIO(), writer)  # type: ignore[arg-type]
        frame = {
            "t": "INV",
            "id": 42,
            "m": 7,
            "h": 1001,
            "a": ["ParamAngleX", 0.5, True, None, {"utf8": "日本語🚀"}, b"\x00\xff"],
            "owner": "plugin:bench",
            "ctx": 1,
        }
        conn.send_frame(frame)
        self.assertEqual(
            len(writer.write_calls), 1, "send_frame must perform a single writer.write call"
        )
        self.assertEqual(writer.flushes, 1)

        wire = writer.write_calls[0]
        expected_payload = RT.msgpack_encode(frame)
        expected_wire = struct.pack(">I", len(expected_payload)) + expected_payload
        self.assertEqual(wire, expected_wire)

        # Round-trip decode via read_frame
        reader_conn = RT.BridgeConnection(io.BytesIO(wire), io.BytesIO())  # type: ignore[arg-type]
        decoded = reader_conn.read_frame()
        self.assertEqual(decoded, frame)
        self.assertIsNone(reader_conn.read_frame())

        # Large frame (> 64 KiB) must not retain oversized buffer in _THREAD_STATE.send_buf
        large_frame = {"t": "INV", "id": 43, "a": ["x" * (RT._MAX_REUSABLE_SEND_BUF_BYTES + 2048)]}
        conn.send_frame(large_frame)
        self.assertEqual(len(writer.write_calls), 2)
        self.assertIsNone(getattr(RT._THREAD_STATE, "send_buf", None))

    def test_request_reuses_thread_local_waiter_and_handles_cancel_eof_and_send_errors(
        self,
    ) -> None:
        conn = RT.BridgeConnection(io.BytesIO(), io.BytesIO())  # type: ignore[arg-type]

        seen_waiters: list[int] = []

        def auto_reply(frame: dict[str, Any]) -> None:
            req_id = int(frame["id"])
            with conn._pending_lock:
                entry = conn._pending.pop(req_id, None)
            assert entry is not None
            evt, box, _eid = entry
            seen_waiters.append(id(evt))
            box.append({"t": "RES", "id": req_id, "ok": True, "v": req_id * 10})
            evt.set()

        conn.send_frame = auto_reply  # type: ignore[method-assign]
        RT._THREAD_STATE.rpc_waiter = None
        try:
            self.assertEqual(conn.request("INV", {"m": 1, "h": 2, "a": []}), 10)
            self.assertEqual(conn.request("INV", {"m": 1, "h": 2, "a": []}), 20)
            self.assertEqual(conn.request("INV", {"m": 1, "h": 2, "a": []}), 30)
            self.assertEqual(
                len(set(seen_waiters)), 1, "sequential requests must reuse thread-local Event"
            )

            # Cancellation via cancel_pending_for_execution
            def trigger_cancel(_frame: dict[str, Any]) -> None:
                conn.cancel_pending_for_execution("exec-cancel-1")

            conn.send_frame = trigger_cancel  # type: ignore[method-assign]
            prev_exec = getattr(RT._THREAD_STATE, "exec_id", None)
            RT._THREAD_STATE.exec_id = "exec-cancel-1"
            try:
                with self.assertRaises(RT.SdkException) as ctx:
                    conn.request("INV", {"m": 1, "h": 2, "a": []})
                self.assertEqual(ctx.exception.code, "SCRIPT_CANCELLED")
            finally:
                RT._THREAD_STATE.exec_id = prev_exec

            # send_frame failure cleans up pending entry and preserves usability for subsequent requests
            def fail_send(_frame: dict[str, Any]) -> None:
                raise OSError("broken pipe")

            conn.send_frame = fail_send  # type: ignore[method-assign]
            with self.assertRaises(OSError):
                conn.request("INV", {"m": 1, "h": 2, "a": []})
            self.assertEqual(conn._pending, {})

            conn.send_frame = auto_reply  # type: ignore[method-assign]
            res_after = conn.request("INV", {"m": 1, "h": 2, "a": []})
            self.assertGreater(res_after, 30)
        finally:
            RT._THREAD_STATE.rpc_waiter = None

    def test_sdk_writable_stream_protocol_exported(self) -> None:
        self.assertIn("SdkWritableStream", RT.__all__)
        self.assertTrue(hasattr(RT, "SdkWritableStream"))
        self.assertTrue(hasattr(RT.SdkWritableStream, "write"))


if __name__ == "__main__":
    unittest.main()
