from __future__ import annotations

from python_event_subscription_tests.common import (
    Any,
    PythonEventSubscriptionBase,
    RT,
    io,
    struct,
    threading,
    types,
)


class PythonEventSubscriptionTestPart3(PythonEventSubscriptionBase):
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
