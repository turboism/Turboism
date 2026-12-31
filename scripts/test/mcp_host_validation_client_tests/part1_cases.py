from __future__ import annotations

from mcp_host_validation_client_tests.common import (
    CLIENT,
    CLIENT_PATH,
    REPO_ROOT,
    McpHostValidationClientBase,
    Path,
    base64,
    hashlib,
    json,
    mock,
    shutil,
    struct,
    subprocess,
    sys,
    tempfile,
)


class McpHostValidationClientTestPart1(McpHostValidationClientBase):
    def test_native_observer_rejects_writes_paths_and_oversized_captures_before_transport(self):
        with tempfile.TemporaryDirectory() as root:
            transport = mock.Mock()
            proxy = CLIENT.NativeObservationProxy(transport, Path(root), "test-run")
            proxy.initialized = True
            forbidden = [
                ("tools/call", {"name": name, "arguments": {}})
                for name in (
                    "turboism.parameters.apply",
                    "turboism.history.undo",
                    "turboism.documents.open",
                )
            ]
            forbidden += [
                ("resources/read", {"uri": "file:///tmp/secret"}),
                ("resources/read", {"uri": "turboism://host/editor-commands"}),
                ("unknown", {}),
                ("tools/list", {"cursor": "arbitrary"}),
            ]
            for args in (
                {"expectedState": {}, "width": 1024, "height": 512},
                {"expectedState": {}, "width": 512, "height": 512, "crop": {}},
                {"expectedState": {}, "width": 512.0, "height": 512},
            ):
                forbidden.append(
                    ("tools/call", {"name": "turboism.render.capture", "arguments": args})
                )
            for method, params in forbidden:
                with (
                    self.subTest(method=method, params=params),
                    self.assertRaises(CLIENT.ValidationFailure),
                ):
                    proxy.dispatch(method, params)
            transport.call.assert_not_called()

    def test_claude_observer_requires_private_canary_gate_before_host_reads(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            transport = mock.Mock()
            transport.initialize.return_value = {}
            transport.call.return_value = {"ok": True}
            proxy = CLIENT.NativeObservationProxy(
                transport, root, "run", require_vision_canary=True
            )
            proxy.dispatch("initialize", {})
            ready = root / "native-observe-vision-ready.json"
            request = {"name": "turboism.render.state", "arguments": {}}
            for malformed in (
                None,
                {},
                {
                    "schemaVersion": 1,
                    "harness": "claude",
                    "visionCanaryPassed": False,
                    "model": "actual",
                },
            ):
                if malformed is not None:
                    ready.write_text(json.dumps(malformed))
                with self.assertRaises(CLIENT.ValidationFailure):
                    proxy.dispatch("tools/call", request)
            transport.call.assert_not_called()
            ready.write_text(
                json.dumps(
                    {
                        "schemaVersion": 1,
                        "harness": "claude",
                        "visionCanaryPassed": True,
                        "model": "actual",
                    }
                )
            )
            self.assertEqual({"ok": True}, proxy.dispatch("tools/call", request))
            self.assertTrue(proxy.trace["visionCanaryGateVerified"])
            ready.unlink()
            target = root / "other.json"
            target.write_text(
                json.dumps(
                    {
                        "schemaVersion": 1,
                        "harness": "claude",
                        "visionCanaryPassed": True,
                        "model": "actual",
                    }
                )
            )
            ready.symlink_to(target)
            with self.assertRaises(CLIENT.ValidationFailure):
                proxy.dispatch("tools/call", request)

    def test_codex_protocol_extensions_are_ignored_without_reaching_host(self):
        with tempfile.TemporaryDirectory() as directory:
            transport = mock.Mock()
            transport.call.return_value = {"ok": True}
            transport.initialize.return_value = {}
            proxy = CLIENT.NativeObservationProxy(transport, Path(directory), "run")
            proxy.dispatch("initialize", {})
            request = {
                "name": "turboism.render.state",
                "arguments": {},
                "_meta": {"progressToken": 3},
            }
            self.assertEqual({"ok": True}, proxy.dispatch("tools/call", request))
            transport.call.assert_called_once_with(
                "tools/call", {"name": "turboism.render.state", "arguments": {}}
            )
            for method, result in (
                ("tools/list", {"tools": []}),
                ("resources/list", {"resources": []}),
                ("resources/templates/list", {"resourceTemplates": []}),
            ):
                with mock.patch.object(CLIENT, "collect_pages", return_value=[]):
                    self.assertEqual(
                        result,
                        proxy.dispatch(method, {"_meta": {"progressToken": 0}, "cursor": None}),
                    )
            for meta in (
                None,
                {"other": 1},
                {"progressToken": True},
                {"progressToken": []},
                {"progressToken": "x" * 129},
            ):
                with self.subTest(meta=meta):
                    self.assertEqual(
                        {"ok": True},
                        proxy.dispatch(
                            "tools/call",
                            {**request, "_meta": meta, "futureExtension": {"value": 1}},
                        ),
                    )
            self.assertEqual(
                {"ok": True},
                proxy.dispatch(
                    "resources/read", {"uri": "turboism://active/document", "path": "/tmp/secret"}
                ),
            )
            self.assertEqual(
                mock.call("resources/read", {"uri": "turboism://active/document"}),
                transport.call.call_args,
            )
            self.assertTrue(
                all(
                    "_meta" not in call.args[1] and "futureExtension" not in call.args[1]
                    for call in transport.call.call_args_list
                )
            )
            transport.reset_mock()
            self.assertEqual(
                {"ok": True},
                proxy.dispatch(
                    "tools/call", {"name": "turboism.render.state", "futureExtension": True}
                ),
            )
            transport.call.assert_called_once_with(
                "tools/call", {"name": "turboism.render.state", "arguments": {}}
            )
            for arguments in ({"widht": 512}, {"force": True}):
                with self.assertRaises(CLIENT.ValidationFailure):
                    proxy.dispatch(
                        "tools/call", {"name": "turboism.render.state", "arguments": arguments}
                    )
            self.assertEqual(1, transport.call.call_count)

    def test_native_editor_requires_read_exact_preview_and_never_replays_write(self):
        with tempfile.TemporaryDirectory() as directory:
            proxy, transport, request = self.edit_proxy_fixture(directory)
            write = "turboism.authoring.keyforms.write"
            with self.assertRaises(CLIENT.ValidationFailure):
                proxy.edit_dispatch(write, request)
            transport.call.assert_not_called()
            proxy.edit_dispatch(
                "turboism.authoring.meshes.read",
                {"documentId": "doc", "modelId": "model", "objectId": "mesh", "limit": 512},
            )
            with self.assertRaises(CLIENT.ValidationFailure):
                proxy.edit_dispatch(write, request)
            proxy.edit_dispatch("turboism.authoring.keyforms.preview", request)
            proxy.edit_dispatch(write, request)
            with self.assertRaises(CLIENT.ValidationFailure):
                proxy.edit_dispatch(write, request)
            self.assertEqual(
                1, sum(c.args[1]["name"] == write for c in transport.call.call_args_list)
            )
            self.assertTrue(proxy.trace["previewVerified"])
            self.assertTrue(proxy.trace["writeAttempted"])
            self.assertTrue((Path(directory) / "mcp-native-edit-plan-private.json").exists())

    def test_native_editor_rejects_scope_and_geometry_changes_before_host(self):
        with tempfile.TemporaryDirectory() as directory:
            proxy, transport, request = self.edit_proxy_fixture(directory)
            proxy.edit_dispatch(
                "turboism.authoring.meshes.read",
                {"documentId": "doc", "modelId": "model", "objectId": "mesh"},
            )
            transport.reset_mock()
            invalid = []

            def changed(fn):
                r = json.loads(json.dumps(request))
                fn(r)
                invalid.append(r)

            changed(lambda r: r.update(operationId="other"))
            changed(lambda r: r["targets"][0].update(objectId="other"))
            changed(lambda r: r["targets"][0]["edits"][0].update(formGuid="default"))
            changed(lambda r: r["targets"][0]["edits"][0].update(coordinates=[]))
            changed(lambda r: r["targets"][0]["edits"][0].update(opacity=0))
            changed(lambda r: r["targets"][0]["edits"][0]["positions"][0].update(x=3))
            changed(lambda r: r["targets"][0]["edits"][0]["positions"][0].update(y=1))
            changed(lambda r: r["targets"][0]["edits"][0]["positions"][1].update(x=65))
            for r in invalid:
                with self.assertRaises(CLIENT.ValidationFailure):
                    proxy.edit_dispatch("turboism.authoring.keyforms.preview", r)
            transport.call.assert_not_called()

    def test_native_editor_result_lookup_recovers_receipt_without_replay(self):
        with tempfile.TemporaryDirectory() as directory:
            proxy, transport, request = self.edit_proxy_fixture(directory)
            proxy.trace["writeAttempted"] = True
            proxy.edit_dispatch("turboism.authoring.keyforms.result", {"operationId": "operation"})
            self.assertEqual("APPLIED", proxy.trace["write"]["outcome"])
            transport.call.assert_called_once_with(
                "tools/call",
                {
                    "name": "turboism.authoring.keyforms.result",
                    "arguments": {"operationId": "operation"},
                },
            )
            with self.assertRaises(CLIENT.ValidationFailure):
                proxy.edit_dispatch("turboism.authoring.keyforms.result", {"operationId": "other"})

    def test_native_editor_verifies_history_and_restores_after_agent_failure(self):
        for uncertain in (False, True):
            with self.subTest(uncertain=uncertain), tempfile.TemporaryDirectory() as directory:
                home = Path(directory)
                state = home / "state"
                state.mkdir()
                sample = {
                    "kind": "art_mesh",
                    "objectId": "mesh",
                    "sourceGuid": "source",
                    "rows": [{"kind": "form_point", "x": 0, "y": 0}],
                }
                expected = [{"kind": "form_point", "x": 1, "y": 0}]
                target = {"edits": [{"formGuid": "form", "coordinates": []}]}
                position = [0]
                moves = []
                receipt = {
                    "historyAfter": {"position": 1},
                    "historyBefore": {"position": 0},
                    "historyEntryId": "entry",
                    "transactionId": "tx",
                }
                render = {
                    "state": {"documentId": "doc", "modelId": "model", "historyGeneration": 1},
                    "parameters": [],
                }

                def tool(
                    client,
                    name,
                    args,
                    *,
                    _render=render,
                    _moves=moves,
                    _position=position,
                ):
                    if name == "turboism.render.state":
                        return _render
                    if name.startswith("turboism.history."):
                        _moves.append(name)
                        _position[0] = 0 if name.endswith("undo") else 1
                        return {"outcome": "MOVED"}
                    raise AssertionError(name)

                def observer(
                    *args,
                    _uncertain=uncertain,
                    _position=position,
                    _receipt=receipt,
                    _state=state,
                    _sample=sample,
                    _expected=expected,
                    **kwargs,
                ):
                    trace = {"writeAttempted": True}
                    if not _uncertain:
                        _position[0] = 1
                        trace.update(
                            write={"outcome": "APPLIED", "receipt": _receipt},
                            previewVerified=True,
                            agentReadbackVerified=True,
                        )
                        (_state / "mcp-native-edit-plan-private.json").write_text(
                            json.dumps({"before": _sample["rows"], "expected": _expected})
                        )
                    (_state / "mcp-native-observe-proxy.json").write_text(json.dumps(trace))
                    raise CLIENT.ValidationFailure("Agent disconnected after attempted write")

                with (
                    mock.patch.object(CLIENT, "ordinary_edit", return_value=(target, expected)),
                    mock.patch.object(CLIENT, "ordinary_poses", return_value=[]),
                    mock.patch.object(CLIENT, "tool_call", side_effect=tool),
                    mock.patch.object(
                        CLIENT,
                        "history_snapshot",
                        side_effect=lambda client, _position=position: {"position": _position[0]},
                    ),
                    mock.patch.object(
                        CLIENT,
                        "history_guard_arguments",
                        return_value={"expectedTopEntryId": "entry", "expectedTransactionId": "tx"},
                    ),
                    mock.patch.object(
                        CLIENT,
                        "validate_ordinary_pose_capture",
                        return_value={"frames": [{"sha256": "before"}]},
                    ),
                    mock.patch.object(CLIENT, "validate_native_observer", side_effect=observer),
                    mock.patch.object(
                        CLIENT,
                        "read_stored_object",
                        side_effect=lambda *args, _sample=sample, _expected=expected, _position=position: {
                            **_sample,
                            "rows": _expected if _position[0] else _sample["rows"],
                        },
                    ),
                ):
                    with self.assertRaises(CLIENT.ValidationFailure):
                        CLIENT.validate_native_editor(home, "test-run", mock.Mock(), [sample])
                evidence = json.loads((state / "mcp-native-edit-verification.json").read_text())
                self.assertEqual("FAIL", evidence["status"])
                self.assertEqual(not uncertain, evidence["restored"])
                self.assertEqual([] if uncertain else ["turboism.history.undo"], moves)
                self.assertEqual(uncertain, evidence.get("outcomeUnknown", False))

    def test_codex_canary_gate_rejects_wrong_harness_or_model(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            transport = mock.Mock()
            transport.call.return_value = {"ok": True}
            proxy = CLIENT.NativeObservationProxy(
                transport, root, "run", require_vision_canary=True, expected_harness="codex"
            )
            proxy.initialized = True
            ready = root / "native-observe-vision-ready.json"
            request = {"name": "turboism.render.state", "arguments": {}}
            for harness, model in (("claude", "gpt-6.1-sol"), ("codex", "other")):
                ready.write_text(
                    json.dumps(
                        {
                            "schemaVersion": 1,
                            "harness": harness,
                            "model": model,
                            "visionCanaryPassed": True,
                        }
                    )
                )
                with self.assertRaises(CLIENT.ValidationFailure):
                    proxy.dispatch("tools/call", request)
            transport.call.assert_not_called()
            ready.write_text(
                json.dumps(
                    {
                        "schemaVersion": 1,
                        "harness": "codex",
                        "model": "gpt-6.1-sol",
                        "visionCanaryPassed": True,
                    }
                )
            )
            self.assertEqual({"ok": True}, proxy.dispatch("tools/call", request))

    def test_native_observer_records_exact_typed_image_and_enforces_capture_budget(self):
        data = b"\x89PNG\r\n\x1a\n\x00\x00\x00\x0dIHDR" + struct.pack(">II", 512, 512) + b"\x00" * 9
        digest = hashlib.sha256(data).hexdigest()
        metadata = {
            "ok": True,
            "sha256": digest,
            "captureId": "capture",
            "state": {},
            "width": 512,
            "height": 512,
            "byteLength": len(data),
        }
        result = {
            "structuredContent": metadata,
            "content": [
                {"type": "image", "mimeType": "image/png", "data": base64.b64encode(data).decode()}
            ],
        }
        with tempfile.TemporaryDirectory() as root:
            transport = mock.Mock()
            transport.call.return_value = result
            proxy = CLIENT.NativeObservationProxy(transport, Path(root), "test-run")
            proxy.initialized = True
            request = {
                "name": "turboism.render.capture",
                "arguments": {"expectedState": {}, "width": 512, "height": 512},
            }
            self.assertEqual(result, proxy.dispatch("tools/call", request))
            self.assertEqual(data, (Path(root) / "mcp-native-observe-1.png").read_bytes())
            self.assertEqual(digest, proxy.trace["images"][0]["sha256"])
            proxy.dispatch("tools/call", request)
            with self.assertRaises(CLIENT.ValidationFailure):
                proxy.dispatch("tools/call", request)
            self.assertEqual(2, transport.call.call_count)

    def test_native_observer_never_replays_failed_capture_or_accepts_wrong_hash(self):
        with tempfile.TemporaryDirectory() as root:
            transport = mock.Mock()
            transport.call.side_effect = CLIENT.ValidationFailure("unknown result")
            proxy = CLIENT.NativeObservationProxy(transport, Path(root), "test-run")
            proxy.initialized = True
            request = {
                "name": "turboism.render.capture",
                "arguments": {"expectedState": {}, "width": 512, "height": 512},
            }
            with self.assertRaises(CLIENT.ValidationFailure):
                proxy.dispatch("tools/call", request)
            self.assertEqual(1, transport.call.call_count)
            self.assertEqual([], proxy.trace["images"])
            transport.call.side_effect = None
            transport.call.return_value = {
                "structuredContent": {"ok": True, "sha256": "wrong"},
                "content": [{"type": "image", "mimeType": "image/png", "data": "cG5n"}],
            }
            with self.assertRaises(CLIENT.ValidationFailure):
                proxy.dispatch("tools/call", request)
            self.assertEqual([], list(Path(root).glob("*.png")))

    def test_native_observer_timeout_terminates_only_its_new_sidecar_group(self):
        with tempfile.TemporaryDirectory() as root:
            home = Path(root)
            (home / "native-observe").mkdir()
            (home / "native-observe/runtime.json").write_text(
                json.dumps({"javaExecutable": "/test/java"})
            )
            process = mock.Mock(pid=4242)
            process.wait.side_effect = [subprocess.TimeoutExpired("probe", 300), 0]
            with (
                mock.patch.object(CLIENT.subprocess, "Popen", return_value=process) as spawn,
                mock.patch.object(CLIENT.os, "killpg") as terminate,
                mock.patch.object(
                    CLIENT, "tool_call", return_value={"state": {"documentId": "doc"}}
                ) as tools,
            ):
                with self.assertRaises(subprocess.TimeoutExpired):
                    CLIENT.validate_native_observer(home, "run", mock.Mock())
                self.assertTrue(spawn.call_args.kwargs["start_new_session"])
                terminate.assert_called_once_with(4242, CLIENT.signal.SIGTERM)
                self.assertEqual(
                    ["turboism.render.state"], [c.args[1] for c in tools.call_args_list]
                )

    def test_read_only_inspection_rejects_writes_before_transport(self):
        client = object.__new__(CLIENT.ReadOnlyInspectionClient)
        with mock.patch.object(CLIENT.McpClient, "call", return_value={}) as transport:
            for name in CLIENT.EXPECTED_TOOLS - CLIENT.ReadOnlyInspectionClient.TOOLS:
                with self.subTest(name=name), self.assertRaises(CLIENT.ValidationFailure):
                    client.call("tools/call", {"name": name, "arguments": {}})
            for method, params in [
                ("unknown", {}),
                ("resources/read", {"uri": "file:///arbitrary"}),
                ("prompts/get", {"name": "unknown"}),
            ]:
                with self.assertRaises(CLIENT.ValidationFailure):
                    client.call(method, params)
            transport.assert_not_called()
            for name in CLIENT.ReadOnlyInspectionClient.TOOLS:
                client.call("tools/call", {"name": name, "arguments": {}})
            self.assertEqual(len(CLIENT.ReadOnlyInspectionClient.TOOLS), transport.call_count)

    def test_read_only_inspection_requires_history_preservation_before_success(self):
        before = {
            "availability": "AVAILABLE",
            "generation": 1,
            "revision": 2,
            "position": 0,
            "entries": [],
        }
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            with mock.patch.object(
                CLIENT, "history_snapshot", return_value={**before, "revision": 3}
            ):
                with self.assertRaises(CLIENT.ValidationFailure):
                    CLIENT.finish_read_only_inspection(None, root, "run", before, [], {})
            self.assertFalse((root / "mcp-read-only-inspection.json").exists())
            render = {"state": {"documentId": "doc", "modelId": "model"}, "sha256": "a" * 64}
            row = {
                "kind": "art_mesh",
                "objectId": "mesh",
                "sourceGuid": "guid",
                "rowCount": 2,
                "rowsSha256": "b" * 64,
                "rows": [{"positions": [1, 2]}],
            }
            with mock.patch.object(CLIENT, "history_snapshot", return_value=before):
                result = CLIENT.finish_read_only_inspection(
                    None, root, "run", before, [row], render
                )
            self.assertEqual("NONE", result["modelMutation"])
            self.assertNotIn("rows", result["objects"][0])

    def test_private_inventory_repeated_reads_and_summary_omit_resource_payloads(self):
        state = {"documentId": "doc", "modelId": "model", "historyRevision": 1}
        resources = {
            "turboism://active/model/hierarchy": {
                "availability": "AVAILABLE",
                "root": {
                    "kind": "MODEL",
                    "name": "private model",
                    "children": [
                        {"kind": "ART_MESH", "id": "mesh", "name": "private face", "children": []}
                    ],
                },
            },
            "turboism://active/model/parameters": {
                "parameters": [{"id": "p", "name": "private axis"}]
            },
            "turboism://active/model/parameter-bindings": {"parameterBindings": []},
        }
        for changed in (False, True):
            with self.subTest(changed=changed), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                reads = []

                def read(client, uri, *, _reads=reads, _changed=changed):
                    _reads.append(uri)
                    if _changed and len(_reads) == 4:
                        return {"availability": "UNAVAILABLE"}
                    return resources[uri]

                with (
                    mock.patch.object(CLIENT, "tool_call", return_value={"state": state}),
                    mock.patch.object(CLIENT, "resource_json", side_effect=read),
                ):
                    if changed:
                        with self.assertRaises(CLIENT.ValidationFailure):
                            CLIENT.capture_read_only_inventory(None, root, state)
                        self.assertEqual([], list(root.iterdir()))
                    else:
                        summary = CLIENT.capture_read_only_inventory(None, root, state)
                        self.assertEqual(6, len(reads))
                        self.assertEqual(2, summary["nodeCount"])
                        self.assertEqual("NOT_VERIFIED", summary["semanticMapping"])
                        self.assertNotIn("private face", json.dumps(summary))
                        self.assertEqual(
                            resources,
                            json.loads((root / "mcp-read-only-inventory-private.json").read_text()),
                        )

    def test_private_inventory_rejects_stale_state_before_resource_read(self):
        with (
            tempfile.TemporaryDirectory() as directory,
            mock.patch.object(CLIENT, "tool_call", return_value={"state": {"historyRevision": 2}}),
            mock.patch.object(CLIENT, "resource_json") as read,
        ):
            with self.assertRaises(CLIENT.ValidationFailure):
                CLIENT.capture_read_only_inventory(None, Path(directory), {"historyRevision": 1})
            read.assert_not_called()
            self.assertEqual([], list(Path(directory).iterdir()))

    def test_head_candidates_require_names_parent_and_exact_axis_bindings(self):
        import copy

        base = self.head_profile_resources()
        selected = CLIENT.select_head_candidates(base)
        self.assertEqual(
            ["face_rotation", "face_warp", "face_contour"], [c["role"] for c in selected]
        )
        for mode in ("parent", "duplicate-name", "wrong-axis", "duplicate-parameter"):
            with self.subTest(mode=mode):
                resources = copy.deepcopy(base)
                nodes = resources["turboism://active/model/hierarchy"]["root"]["children"]
                if mode == "parent":
                    nodes[1]["parentId"] = "body"
                elif mode == "duplicate-name":
                    nodes.append(copy.deepcopy(nodes[1]))
                elif mode == "wrong-axis":
                    resources["turboism://active/model/parameter-bindings"]["parameterBindings"][0][
                        "bindings"
                    ][0]["points"][0]["value"] = -10
                else:
                    resources["turboism://active/model/parameters"]["parameters"].append(
                        {"id": "ParamAngleX"}
                    )
                with self.assertRaises(CLIENT.ValidationFailure):
                    CLIENT.select_head_candidates(resources)
        base["turboism://active/model/hierarchy"]["root"]["children"][0]["name"] = "other"
        self.assertEqual([], CLIENT.select_head_candidates(base))

    def test_head_candidate_native_tuple_form_and_eligibility_validation(self):
        import copy

        candidate = {
            "kind": "rotation_deformer",
            "role": "face_rotation",
            "objectId": "r",
            "parameterIds": ["ParamAngleZ"],
        }
        rows = [
            {
                "kind": "axis",
                "parameterGuid": "native-z",
                "parameterId": "ParamAngleZ",
                "keys": [-30, 0, 30],
            }
        ]
        for i, key in enumerate([-30, 0, 30]):
            rows.extend(
                [
                    {
                        "kind": "cell",
                        "formGuid": str(i),
                        "coordinates": [{"parameterGuid": "native-z", "value": key}],
                    },
                    {"kind": "rotation_form", "formGuid": str(i)},
                    {
                        "kind": "ordinary_write_eligibility",
                        "formGuid": str(i),
                        "snapshotEligible": key != 0,
                    },
                ]
            )
        snapshot = {
            "sourceGuid": "native-source",
            "rowCount": len(rows),
            "rowsSha256": "a" * 64,
            "rows": rows,
        }
        result = CLIENT.summarize_head_candidate(candidate, snapshot)
        self.assertEqual(2, result["eligibleFormCount"])
        self.assertEqual("UNPROVEN", result["hostWriteAdmission"])
        self.assertNotIn("rows", result)
        for mode in (
            "tuple",
            "unknown-form",
            "missing-cell",
            "duplicate-axis",
            "missing-eligibility",
        ):
            with self.subTest(mode=mode):
                changed = copy.deepcopy(snapshot)
                if mode == "tuple":
                    changed["rows"][1]["coordinates"] = []
                elif mode == "unknown-form":
                    changed["rows"][1]["formGuid"] = "missing"
                elif mode == "missing-cell":
                    del changed["rows"][1]
                elif mode == "duplicate-axis":
                    changed["rows"].append(copy.deepcopy(rows[0]))
                else:
                    changed["rows"].pop()
                with self.assertRaises(CLIENT.ValidationFailure):
                    CLIENT.summarize_head_candidate(candidate, changed)

    def test_head_candidate_state_change_cannot_publish_success(self):
        state = {"documentId": "doc"}
        candidate = {"kind": "rotation_deformer", "objectId": "r"}
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "mcp-read-only-inventory-private.json").write_text("{}")
            with (
                mock.patch.object(CLIENT, "select_head_candidates", return_value=[candidate]),
                mock.patch.object(
                    CLIENT,
                    "tool_call",
                    side_effect=[{"state": state}, {"state": {"documentId": "other"}}],
                ),
                mock.patch.object(CLIENT, "read_stored_object", return_value={}),
                mock.patch.object(CLIENT, "summarize_head_candidate", return_value={}),
            ):
                with self.assertRaises(CLIENT.ValidationFailure):
                    CLIENT.capture_head_candidate_authoring(None, root, state)
            self.assertFalse((root / "mcp-head-candidates.json").exists())
            self.assertFalse((root / "mcp-head-candidate-authoring-private.json").exists())

    def test_unknown_inspection_mode_fails_before_connection(self):
        with (
            mock.patch.object(sys, "argv", ["client", "home", "run", "--unknown"]),
            mock.patch.object(CLIENT, "await_connection") as connection,
        ):
            self.assertEqual(2, CLIENT.main())
            connection.assert_not_called()

    def test_isolated_task_reads_staged_json_and_fails_without_it(self):
        with tempfile.TemporaryDirectory() as temp:
            directory = Path(temp)
            client = directory / CLIENT_PATH.name
            shutil.copy(CLIENT_PATH, client)
            shutil.copytree(
                CLIENT_PATH.parent / "mcp_host_validation", directory / "mcp_host_validation"
            )
            table = directory / "reviewed-releases.json"
            shutil.copy(REPO_ROOT / "compatibility/cubism/reviewed-releases.json", table)
            command = [
                sys.executable,
                "-I",
                "-c",
                'import runpy,sys,json; print(json.dumps(runpy.run_path(sys.argv[1])["ALL_REVIEWED_VERSIONS"]))',
                str(client),
            ]
            result = subprocess.run(command, text=True, capture_output=True)
            self.assertEqual(0, result.returncode, result.stderr)
            self.assertEqual(CLIENT.ALL_REVIEWED_VERSIONS, json.loads(result.stdout))
            table.unlink()
            self.assertNotEqual(0, subprocess.run(command, capture_output=True).returncode)
