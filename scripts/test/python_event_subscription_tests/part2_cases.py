from __future__ import annotations

from python_event_subscription_tests.common import (
    Any,
    ClassVar,
    PythonEventSubscriptionBase,
    RT,
    _FakeSelectionChangedEvent,
    io,
    threading,
    warnings,
)


class PythonEventSubscriptionTestPart2(PythonEventSubscriptionBase):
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
