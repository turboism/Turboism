from __future__ import annotations

from mcp_host_validation_client_tests.common import (
    CLIENT,
    McpHostValidationClientBase,
    Path,
    base64,
    json,
    mock,
    tempfile,
)


class McpHostValidationClientTestPart3(McpHostValidationClientBase):
    def test_three_kind_native_history_matrix_restores_after_success_and_readback_failure(self):
        for mode in (
            "success",
            "without_persistence",
            "readback_failure",
            "unknown",
            "cleanup_failure",
            "native_unknown",
            "persistence_unknown",
            "loss_success",
            "loss_unknown",
        ):
            corrupt = mode == "readback_failure"
            with self.subTest(mode=mode):
                originals = self.geometry_fixture()
                expected = [{**x, "rows": CLIENT.ordinary_edit(x)[1]} for x in originals]
                position = [0]
                phase = ["original"]
                written = [False]

                def history(client, *, _position=position):
                    return {
                        "availability": "AVAILABLE",
                        "generation": 1,
                        "revision": 10,
                        "position": _position[0],
                        "entries": [{"index": 0, "entryId": "entry", "transactionId": "tx"}],
                    }

                def call(client, name, args, *, _position=position, _phase=phase):
                    if name == "turboism.render.state":
                        return {
                            "state": {
                                "documentId": "doc",
                                "modelId": "model",
                                "historyGeneration": 1,
                                "poseHash": "pose",
                            }
                        }
                    if name == "turboism.authoring.keyforms.preview":
                        return {"ok": True, "applied": False}
                    if name == "turboism.history.undo":
                        _position[0] = 0
                        _phase[0] = "original"
                        return {"ok": True}
                    if name == "turboism.history.redo":
                        _position[0] = 1
                        _phase[0] = "changed"
                        return {"ok": True}
                    self.fail(name)

                def write(
                    client,
                    name,
                    args,
                    *,
                    _written=written,
                    _position=position,
                    _phase=phase,
                    _mode=mode,
                ):
                    if name == "turboism.authoring.keyforms.write":
                        self.assertFalse(_written[0], "A write must never be replayed")
                        _written[0] = True
                        _position[0] = 1
                        _phase[0] = "changed"
                        if _mode.startswith("loss_"):
                            raise CLIENT.InjectedWriteResponseLoss()
                    else:
                        self.assertEqual("turboism.authoring.keyforms.result", name)
                        self.assertEqual({"operationId": "task-ordinary-three-kinds"}, args)
                        self.assertEqual(1, _position[0])
                    if _mode in ("unknown", "loss_unknown"):
                        return {"ok": False, "outcome": "OUTCOME_UNKNOWN", "receipt": None}
                    return {
                        "ok": True,
                        "operationId": "task-ordinary-three-kinds",
                        "outcome": "APPLIED",
                        "receipt": {
                            "historyAfter": {"position": 1},
                            "historyEntryId": "entry",
                            "transactionId": "tx",
                        },
                        "targets": [{"readbackVerified": True}],
                    }

                def read(
                    client,
                    kind,
                    object_id,
                    state,
                    *,
                    _expected=expected,
                    _phase=phase,
                    _originals=originals,
                    _corrupt=corrupt,
                    _mode=mode,
                    _written=written,
                ):
                    source = _expected if _phase[0] == "changed" else _originals
                    item = json.loads(json.dumps(next(x for x in source if x["kind"] == kind)))
                    if (_corrupt and _phase[0] == "changed") or (
                        _mode == "cleanup_failure" and _written[0]
                    ):
                        item["rows"].append({"kind": "unexpected_source_change"})
                    return item

                def persist(*args, _mode=mode, _position=position, _phase=phase):
                    if _mode == "persistence_unknown":
                        raise CLIENT.ValidationFailure("uncertain native file result")
                    _position[0] = 0
                    _phase[0] = "original"
                    return {"status": "PASS"}

                with (
                    tempfile.TemporaryDirectory() as directory,
                    mock.patch.object(CLIENT, "validate_stored_authoring", return_value=originals),
                    mock.patch.object(CLIENT, "history_snapshot", side_effect=history),
                    mock.patch.object(CLIENT, "tool_call", side_effect=call),
                    mock.patch.object(CLIENT, "tool_result", side_effect=write) as writer,
                    mock.patch.object(
                        CLIENT,
                        "validate_native_geometry_rollback",
                        return_value={"status": "PASS"},
                        side_effect=CLIENT.ValidationFailure("uncertain native recovery")
                        if mode == "native_unknown"
                        else None,
                    ),
                    mock.patch.object(
                        CLIENT, "validate_native_geometry_persistence", side_effect=persist
                    ) as persistence,
                    mock.patch.object(
                        CLIENT,
                        "validate_ordinary_pose_capture",
                        side_effect=lambda *args, _phase=phase: {
                            "frames": [{"label": "pose", "sha256": _phase[0]}]
                        },
                    ),
                    mock.patch.object(CLIENT, "read_stored_object", side_effect=read),
                ):
                    if mode not in ("success", "without_persistence", "loss_success"):
                        with self.assertRaises(CLIENT.ValidationFailure):
                            CLIENT.validate_ordinary_geometry(
                                object(),
                                Path(directory),
                                "task",
                                response_loss=mode.startswith("loss_"),
                            )
                    else:
                        CLIENT.validate_ordinary_geometry(
                            object(),
                            Path(directory),
                            "task",
                            persistence=mode != "without_persistence",
                            response_loss=mode.startswith("loss_"),
                        )
                    if mode == "without_persistence":
                        persistence.assert_not_called()
                    result = json.loads(
                        (Path(directory) / "mcp-ordinary-geometry.json").read_text()
                    )
                    self.assertEqual(
                        "PASS"
                        if mode in ("success", "without_persistence", "loss_success")
                        else "FAIL",
                        result["status"],
                    )
                    self.assertEqual(
                        mode
                        not in (
                            "unknown",
                            "cleanup_failure",
                            "native_unknown",
                            "persistence_unknown",
                            "loss_unknown",
                        ),
                        result["writeRestored"],
                    )
                    if mode == "cleanup_failure":
                        self.assertEqual(
                            "ValidationFailure", result["cleanupError"]["exceptionClass"]
                        )
                    self.assertEqual(
                        1 if mode in ("unknown", "persistence_unknown", "loss_unknown") else 0,
                        position[0],
                    )
                    self.assertEqual(
                        0
                        if mode == "native_unknown"
                        else 3
                        if mode == "loss_success"
                        else 2
                        if mode == "loss_unknown"
                        else 1,
                        writer.call_count,
                        "Unknown writes must not be replayed",
                    )

    def test_geometry_persistence_requires_fresh_reopen_all_kinds_bindings_and_file_proof(self):
        samples = self.geometry_fixture()
        plans = [CLIENT.ordinary_edit(x)[0] for x in samples]
        for mode in (
            "success",
            "foreign",
            "cached",
            "geometry",
            "bindings",
            "file",
            "missing_kind",
            "timeout",
        ):
            with self.subTest(mode=mode), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                hashes = ",".join(["a" * 64, "b" * 64, "c" * 64])
                report = {
                    "runId": "task",
                    "status": "PASS",
                    "geometrySaveReopen": "PASS",
                    "fixtureUnchanged": "true",
                    "originalReopened": "true",
                    "freshNativeDocument": "true",
                    "persistenceObjectKinds": "3",
                    "savedGeometryHashes": hashes,
                    "reopenedGeometryHashes": hashes,
                    "savedBindingsHash": "d" * 64,
                    "reopenedBindingsHash": "d" * 64,
                    "savedFileSha256": "e" * 64,
                }
                if mode == "foreign":
                    report["runId"] = "foreign"
                if mode == "cached":
                    report["freshNativeDocument"] = "false"
                if mode == "geometry":
                    report["reopenedGeometryHashes"] = ",".join(["f" * 64] * 3)
                if mode == "bindings":
                    report["reopenedBindingsHash"] = "f" * 64
                if mode == "file":
                    report["savedFileSha256"] = ""
                if mode == "missing_kind":
                    report["persistenceObjectKinds"] = "2"
                if mode != "timeout":
                    (root / "mcp-geometry-persistence-result.properties").write_text(
                        "\n".join(k + "=" + v for k, v in report.items())
                    )
                if mode == "success":
                    self.assertEqual(
                        report,
                        CLIENT.validate_native_geometry_persistence(root, "task", samples, plans),
                    )
                else:
                    with self.assertRaises(CLIENT.ValidationFailure):
                        CLIENT.validate_native_geometry_persistence(
                            root, "task", samples, plans, timeout_seconds=0.001
                        )
                request = json.loads((root / "mcp-geometry-persistence-request.json").read_text())
                self.assertEqual(3, len(request["targets"]))
                self.assertNotIn("path", request)

    def test_ordinary_poses_require_complete_native_tuple_and_live_ranges(self):
        samples = self.geometry_fixture()
        targets = [CLIENT.ordinary_edit(x)[0] for x in samples]
        self.assertEqual(3, len(CLIENT.ordinary_poses(samples, targets)))
        for failure in ("missing_target", "missing_axis", "range"):
            broken = json.loads(json.dumps(targets))
            if failure == "missing_target":
                broken.pop()
            elif failure == "missing_axis":
                broken[0]["edits"][0]["coordinates"] = []
            else:
                broken[0]["edits"][0]["coordinates"][0]["value"] = 30
            with self.subTest(failure=failure), self.assertRaises(CLIENT.ValidationFailure):
                CLIENT.ordinary_poses(samples, broken)

    def test_native_geometry_rollback_requires_each_injected_boundary_and_restored_hashes(self):
        samples = self.geometry_fixture()
        plans = [CLIENT.ordinary_edit(x)[0] for x in samples]
        baseline = ["a" * 64, "b" * 64, "c" * 64]

        def history(generation, revision):
            return {
                "generation": generation,
                "revision": revision,
                "position": 1,
                "entryCount": 1,
                "entriesSha256": "f" * 64,
                "documentBindingId": "doc",
                "managerBindingId": "manager",
                "canUndo": True,
                "canRedo": False,
            }

        for mode in (
            "success",
            "foreign",
            "no_change",
            "incomplete",
            "restoration",
            "receipt",
            "history",
            "timeout",
        ):
            with self.subTest(mode=mode), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                report = {
                    "runId": "task",
                    "status": "PASS",
                    "allSnapshotsRestored": True,
                    "beforeSnapshotHashes": baseline,
                    "attempts": [
                        {
                            "failureAfter": i,
                            "verifiedSetterCount": i,
                            "injected": True,
                            "outcome": "ROLLED_BACK",
                            "transactionId": "tx",
                            "diagnosticId": "diagnostic",
                            "historyPositionBefore": 1,
                            "historyPositionAfter": 1,
                            "restoredSnapshotHashes": baseline,
                            "changedSnapshotHashes": ["d" * 64] * i,
                            "publicHistoryBefore": history(1, 1),
                            "publicHistoryAfter": history(1, 1),
                            "transactionHistoryBefore": history(41, 8),
                            "transactionHistoryAfter": history(41, 8),
                        }
                        for i in range(1, 4)
                    ],
                }
                if mode == "foreign":
                    report["runId"] = "foreign"
                if mode == "no_change":
                    report["attempts"][1]["changedSnapshotHashes"][0] = baseline[0]
                if mode == "incomplete":
                    report["attempts"].pop()
                if mode == "restoration":
                    report["attempts"][2]["restoredSnapshotHashes"] = ["d" * 64] * 3
                if mode == "receipt":
                    report["attempts"][1]["transactionId"] = None
                if mode == "history":
                    report["attempts"][1]["transactionHistoryAfter"]["revision"] += 1
                if mode != "timeout":
                    (root / "mcp-geometry-rollback-result.json").write_text(json.dumps(report))
                if mode == "success":
                    self.assertEqual(
                        report,
                        CLIENT.validate_native_geometry_rollback(root, "task", samples, plans),
                    )
                else:
                    with self.assertRaises(CLIENT.ValidationFailure):
                        CLIENT.validate_native_geometry_rollback(
                            root, "task", samples, plans, timeout_seconds=0.001
                        )
                request = json.loads((root / "mcp-geometry-rollback-request.json").read_text())
                self.assertEqual("edit", request["targets"][0]["formGuid"])
                self.assertNotIn("edits", request["targets"][0])

    def test_head_qa_paces_transport_and_never_replays_rate_limited_write(self):
        client = object.__new__(CLIENT.PacedHeadQaClient)
        client.next_id = 1
        now = [0.0]
        sleeps = []

        def sleep(delay):
            sleeps.append(delay)
            now[0] += delay

        with (
            mock.patch.object(CLIENT.time, "monotonic", side_effect=lambda: now[0]),
            mock.patch.object(CLIENT.time, "sleep", side_effect=sleep),
            mock.patch.object(CLIENT.McpClient, "_post", return_value=(429, {}, b"")) as post,
        ):
            with self.assertRaisesRegex(CLIENT.ValidationFailure, "HTTP status=429"):
                client.call(
                    "tools/call", {"name": "turboism.authoring.keyforms.write", "arguments": {}}
                )
            self.assertEqual(1, post.call_count)
            client._post({"method": "read"})
            self.assertEqual([0.2], sleeps)
            now[0] += 1
            client._post({"method": "read"})
            self.assertEqual([0.2], sleeps)

    def test_head_qa_has_exact_unique_xy_xyz_expression_and_wink_coverage(self):
        parameters = self.head_qa_parameters()
        poses = CLIENT.head_combination_poses(parameters)
        tuples = {tuple(v["value"] for v in p["values"]) for p in poses}
        self.assertEqual(28, len(tuples))
        for y in (-30, 0, 30):
            for x in (-30, 0, 30):
                self.assertIn((x, y, 0, 1, 1, 0), tuples)
        for z in (-30, 30):
            for y in (-30, 30):
                for x in (-30, 30):
                    self.assertIn((x, y, z, 1, 1, 0), tuples)
        for x, y, z in ((0, 0, 0), (-30, -30, -30), (30, 30, 30)):
            for eye in (0, 1):
                for mouth in (0, 1):
                    self.assertIn((x, y, z, eye, eye, mouth), tuples)
        self.assertIn((0, 0, 0, 0, 1, 0), tuples)
        self.assertIn((0, 0, 0, 1, 0, 0), tuples)
        with self.assertRaises(CLIENT.ValidationFailure):
            CLIENT.head_combination_poses(parameters + [parameters[0]])
        parameters[0]["maximumValue"] = 20
        with self.assertRaises(CLIENT.ValidationFailure):
            CLIENT.head_combination_poses(parameters)

    def test_head_qa_suite_releases_each_bounded_scan_and_never_replays_failure(self):
        poses = CLIENT.head_combination_poses(self.head_qa_parameters())
        state = {"documentId": "doc", "modelId": "model", "historyGeneration": 1}
        initial = {"state": state, "parameters": [{"id": "x", "value": 0}]}
        for mode in ("success", "failure", "restore"):
            with self.subTest(mode=mode), tempfile.TemporaryDirectory() as directory:
                captured = []

                def capture(
                    client,
                    root,
                    operation,
                    requested,
                    *,
                    _captured=captured,
                    _mode=mode,
                    **options,
                ):
                    self.assertEqual(
                        {"width": 1024, "height": 1024, "crop": CLIENT.HEAD_CROP}, options
                    )
                    self.assertEqual(1, len(requested))
                    _captured.append(operation)
                    if _mode == "failure" and len(_captured) == 2:
                        raise CLIENT.ValidationFailure("unknown scan outcome")
                    return {
                        "frames": [
                            {"label": requested[0]["label"], "captureId": operation, "state": state}
                        ]
                    }

                final = {**initial, "parameters": []} if mode == "restore" else initial
                with (
                    mock.patch.object(
                        CLIENT, "validate_ordinary_pose_capture", side_effect=capture
                    ),
                    mock.patch.object(CLIENT, "tool_call", side_effect=[initial, final]),
                    mock.patch.object(CLIENT, "history_snapshot", return_value={"position": 1}),
                ):
                    if mode == "success":
                        result = CLIENT.validate_head_pose_suite(
                            None, Path(directory), "suite", poses
                        )
                        self.assertEqual(28, len(result["frames"]))
                    else:
                        with self.assertRaises(CLIENT.ValidationFailure):
                            CLIENT.validate_head_pose_suite(None, Path(directory), "suite", poses)
                summary = json.loads((Path(directory) / "suite-suite.json").read_text())
                self.assertEqual("PASS" if mode == "success" else "FAIL", summary["status"])
                self.assertEqual(len(captured), len(set(captured)))
                self.assertEqual(2 if mode == "failure" else 28, len(captured))
                self.assertEqual("NOT_AUTOMATICALLY_ACCEPTED", summary["artQuality"])

    def test_pose_scan_validates_images_and_guarded_history_cleanup_without_replay(self):
        for mode in (
            "success",
            "timeout",
            "crop",
            "crop_mismatch",
            "image_index",
            "pose",
            "hash",
            "receipt",
            "unknown",
            "release",
        ):
            with self.subTest(mode=mode):
                initial, image, pixels = self.render_fixture(512)
                poses = [{"label": "angle", "values": [{"parameterId": "Angle", "value": 1}]}]
                frame = {
                    **image["structuredContent"],
                    "index": 0,
                    "label": "angle",
                    "imageContentIndex": 1,
                    "captureId": "capture",
                    "parameters": [{"id": "Angle", "value": 1}],
                }
                metadata = {
                    "ok": True,
                    "operationId": "scan",
                    "outcome": "COMPLETED",
                    "parametersRestored": True,
                    "initialState": initial["state"],
                    "initialParameters": initial["parameters"],
                    "frames": [frame],
                    "receipt": {"historyEntryId": "entry", "transactionId": "tx"},
                }
                if mode in ("crop", "crop_mismatch"):
                    frame.update(
                        renderWidth=1024,
                        renderHeight=1024,
                        pixelCoordinates="origin-top-left,x-right,y-down",
                        crop={
                            "x": 257 if mode == "crop_mismatch" else 256,
                            "y": 0,
                            "width": 512,
                            "height": 512,
                        },
                    )
                if mode == "image_index":
                    frame["imageContentIndex"] = 0
                if mode == "pose":
                    frame["parameters"][0]["value"] = 0
                if mode == "hash":
                    frame["sha256"] = "b" * 64
                if mode == "receipt":
                    metadata["receipt"]["historyEntryId"] = "foreign"
                if mode == "unknown":
                    metadata.update(ok=False, outcome="OUTCOME_UNKNOWN", parametersRestored=False)
                result = {
                    "structuredContent": metadata,
                    "content": [
                        {"type": "text", "text": json.dumps(metadata)},
                        image["content"][1],
                    ],
                }
                client = mock.Mock()
                client.call.side_effect = (
                    [TimeoutError(), result] if mode == "timeout" else [result]
                )
                position = [0]

                def history(_, *, _position=position):
                    current = _position[0]
                    _position[0] = 1
                    return {
                        "generation": 1,
                        "revision": 2,
                        "position": current,
                        "entries": [{"index": 0, "entryId": "entry", "transactionId": "tx"}],
                    }

                undone = []

                def call(
                    _,
                    tool,
                    args,
                    *,
                    _initial=initial,
                    _undone=undone,
                    _position=position,
                    _mode=mode,
                ):
                    if tool == "turboism.render.state":
                        return _initial
                    if tool == "turboism.history.undo":
                        _undone.append(args)
                        _position[0] = 0
                        return {"ok": True}
                    if tool == "turboism.render.pose_grid.release":
                        if _mode == "release":
                            raise CLIENT.ValidationFailure("release failed")
                        return {"ok": True}
                    self.fail(tool)

                with (
                    tempfile.TemporaryDirectory() as directory,
                    mock.patch.object(CLIENT, "history_snapshot", side_effect=history),
                    mock.patch.object(CLIENT, "tool_call", side_effect=call),
                ):
                    root = Path(directory)
                    if mode in ("success", "timeout", "crop"):
                        CLIENT.validate_ordinary_pose_capture(
                            client,
                            root,
                            "scan",
                            poses,
                            **(
                                {
                                    "width": 1024,
                                    "height": 1024,
                                    "crop": {"x": 256, "y": 0, "width": 512, "height": 512},
                                }
                                if mode in ("crop", "crop_mismatch")
                                else {}
                            ),
                        )
                        self.assertEqual(pixels, (root / "scan-0.png").read_bytes())
                    else:
                        with self.assertRaises(CLIENT.ValidationFailure):
                            CLIENT.validate_ordinary_pose_capture(
                                client,
                                root,
                                "scan",
                                poses,
                                **(
                                    {
                                        "width": 1024,
                                        "height": 1024,
                                        "crop": {"x": 256, "y": 0, "width": 512, "height": 512},
                                    }
                                    if mode in ("crop", "crop_mismatch")
                                    else {}
                                ),
                            )
                    report = json.loads((root / "scan.json").read_text())
                    self.assertEqual(
                        "PASS" if mode in ("success", "timeout", "crop") else "FAIL",
                        report["status"],
                    )
                    self.assertEqual(0 if mode in ("unknown", "receipt") else 1, len(undone))
                    names = [c.args[1]["name"] for c in client.call.call_args_list]
                    self.assertEqual(1, names.count("turboism.render.pose_grid"))
                    self.assertEqual(
                        1 if mode == "timeout" else 0,
                        names.count("turboism.render.pose_grid.result"),
                    )

    def test_native_render_persists_typed_png_only_after_state_and_hash_checks(self):
        before, result, pixels = self.render_fixture()
        client = mock.Mock()
        client.call.side_effect = [{"structuredContent": {"ok": False}, "content": []}, result]
        with (
            tempfile.TemporaryDirectory() as directory,
            mock.patch.object(CLIENT, "tool_call", side_effect=[before, before]),
        ):
            root = Path(directory)
            metadata = CLIENT.validate_native_render(client, root)
            self.assertEqual(pixels, (root / "mcp-native-render.png").read_bytes())
            self.assertEqual(metadata, json.loads((root / "mcp-native-render.json").read_text()))
            self.assertEqual(2, client.call.call_count)

    def test_native_render_rejects_lost_type_corrupt_bytes_stale_acceptance_and_state_drift(self):
        for failure in ("type", "hash", "pose", "stale"):
            with self.subTest(failure=failure):
                before, result, _ = self.render_fixture()
                rejected = {"structuredContent": {"ok": False}, "content": []}
                after = dict(before)
                if failure == "type":
                    result["content"][1]["type"] = "text"
                elif failure == "hash":
                    result["content"][1]["data"] = base64.b64encode(b"corrupted PNG").decode()
                elif failure == "pose":
                    after["state"] = {**before["state"], "poseHash": "b" * 64}
                else:
                    rejected["structuredContent"]["ok"] = True
                client = mock.Mock()
                client.call.side_effect = [rejected, result]
                with (
                    tempfile.TemporaryDirectory() as directory,
                    mock.patch.object(CLIENT, "tool_call", side_effect=[before, after]),
                ):
                    with self.assertRaises(CLIENT.ValidationFailure):
                        CLIENT.validate_native_render(client, Path(directory))
                    self.assertEqual([], list(Path(directory).iterdir()))

    def test_native_roundtrip_requires_all_current_run_evidence(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            digest = "a" * 64
            evidence = (
                "runId=queue-ours\nstatus=PASS\nfixtureUnchanged=true\noriginalReopened=true\n"
                "nativeLayerPixelUndoRedo=PASS\nsaveReopen=PASS\npersistenceOperationKinds=5\n"
                f"savedFingerprint={digest}\nreopenedFingerprint={digest}\n"
                f"rawPixelsBefore={digest}\nrawPixelsRestored={digest}\n"
            )
            (root / "mcp-texture-roundtrip-result.properties").write_text(evidence)
            result = CLIENT.validate_native_texture_roundtrip(
                root, "queue-ours", timeout_seconds=0.1
            )
            self.assertEqual("PASS", result["saveReopen"])
            self.assertEqual(
                "runId=queue-ours\nstatus=REQUESTED\n",
                (root / "mcp-texture-roundtrip-request.properties").read_text(),
            )

    def test_native_roundtrip_rejects_foreign_run_and_missing_pixel_proof(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for text in ("runId=foreign\nstatus=PASS\n", "runId=queue-ours\nstatus=PASS\n"):
                (root / "mcp-texture-roundtrip-result.properties").write_text(text)
                with self.assertRaises(CLIENT.ValidationFailure):
                    CLIENT.validate_native_texture_roundtrip(
                        root, "queue-ours", timeout_seconds=0.01
                    )

    def test_texture_projection_compares_actual_content_not_state_tokens(self) -> None:
        content = {
            "rawImages": [{"id": "raw", "name": "Raw", "width": 16, "height": 16}],
            "modelImageGroups": [],
            "textureAtlases": [],
        }
        self.assertEqual(
            content, CLIENT.texture_content({**content, "stateToken": {"historyRevision": 99}})
        )
        with self.assertRaises(CLIENT.ValidationFailure):
            CLIENT.texture_content({"rawImages": [], "modelImageGroups": []})

    def test_texture_snapshot_uses_the_public_state_object_not_the_correlation_token(self) -> None:
        snapshot = {
            "ok": True,
            "operation": "list",
            "stateToken": "request-correlation",
            "state": {
                "documentId": "doc",
                "modelId": "model",
                "historyGeneration": 1,
                "historyRevision": 2,
            },
            "rawImages": [],
            "modelImageGroups": [],
            "textureAtlases": [],
        }
        with mock.patch.object(CLIENT, "tool_call", return_value=snapshot):
            self.assertEqual(snapshot, CLIENT.texture_snapshot(object()))
