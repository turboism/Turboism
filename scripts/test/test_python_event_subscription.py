#!/usr/bin/env python3
"""Unit tests for Python @subscribe_event validation, rollback, and async callback rejection."""

from __future__ import annotations

import importlib.util
import sys
import threading
import types
import unittest
import warnings
from pathlib import Path
from typing import Any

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
                return FakeReg(f"sub:{cls_ref['$cls']}")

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
            {"$cls": "dev.turboism.sdk.cubism.event.SelectionChangedEvent"},
        )
        self.assertEqual(calls[0][1][1], "HIGH")
        self.assertEqual(calls[1][0], "subscribe_custom")
        self.assertEqual(calls[1][1][:3], ("dev.example.p", "topic.one", "LOW"))

        # Failure case: second registration fails -> first handle must be rolled back (closed)
        closed.clear()
        with self.assertRaisesRegex(PermissionError, "custom topic denied"):
            RT.register_event_subscribers(FakeCtx(FakeBus(fail_on_custom=True)), Target())
        self.assertEqual(closed, ["sub:dev.turboism.sdk.cubism.event.SelectionChangedEvent"])

    def test_handle_callback_frame_closes_returned_coroutine_and_sends_error_cbr(self) -> None:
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


if __name__ == "__main__":
    unittest.main()
