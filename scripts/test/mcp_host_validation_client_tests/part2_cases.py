from __future__ import annotations

from mcp_host_validation_client_tests.common import (
    CLIENT,
    REPO_ROOT,
    McpHostValidationClientBase,
    Path,
    json,
    mock,
    re,
    tempfile,
)


class McpHostValidationClientTestPart2(McpHostValidationClientBase):
    def test_authorized_open_dispatch_is_reconciled_without_claiming_first_open(self):
        for mode in ("ok", "wrong-result", "changed-state", "ungranted"):
            with self.subTest(mode=mode), tempfile.TemporaryDirectory() as directory:
                calls = []
                state = {"activeDocument": {"documentId": "task"}}
                dispatched = {
                    "ok": True,
                    "outcome": "EXECUTED",
                    "code": "NATIVE_OPEN_DISPATCHED_REDISCOVER_DOCUMENTS",
                    "persistenceVerified": False,
                    "reopenVerified": False,
                }

                def call(
                    client,
                    name,
                    args,
                    *,
                    _calls=calls,
                    _mode=mode,
                    _state=state,
                    _dispatched=dispatched,
                ):
                    _calls.append((name, args))
                    if name == "turboism.documents.read":
                        changed = _mode == "changed-state" and any(
                            n == "turboism.documents.open" for n, _ in _calls
                        )
                        return {
                            "ok": True,
                            "snapshotId": "snapshot",
                            "state": {} if changed else _state,
                        }
                    if name == "turboism.files.request_grant":
                        return (
                            {"state": "CANCELED"}
                            if _mode == "ungranted"
                            else {"state": "GRANTED", "grantId": "opaque"}
                        )
                    if name == "turboism.files.grant_status":
                        return {"state": "CONSUMED"}
                    if name == "turboism.documents.file_result":
                        return {} if _mode == "wrong-result" else _dispatched
                    if name == "turboism.documents.open":
                        return _dispatched
                    self.fail(name)

                with mock.patch.object(CLIENT, "tool_call", side_effect=call):
                    if mode == "ok":
                        result = CLIENT.validate_authorized_model_open(
                            object(), Path(directory), "task-test"
                        )
                        self.assertEqual("PASS", result["status"])
                        self.assertFalse(result["firstOpenVerified"])
                        self.assertTrue((Path(directory) / "mcp-authorized-open.json").is_file())
                    else:
                        with self.assertRaises(CLIENT.ValidationFailure):
                            CLIENT.validate_authorized_model_open(
                                object(), Path(directory), "task-test"
                            )
                        self.assertFalse((Path(directory) / "mcp-authorized-open.json").exists())
                self.assertLessEqual(sum(n == "turboism.documents.open" for n, _ in calls), 2)

    def test_fresh_open_requires_empty_inventory_fresh_native_identity_and_complete_rows(self):
        for mode in (
            "ok",
            "still-open",
            "unknown",
            "not-ready",
            "row-change",
            "not-fresh",
            "partial-hashes",
        ):
            with self.subTest(mode=mode), tempfile.TemporaryDirectory() as directory:
                calls = []
                samples = [
                    {
                        "kind": k,
                        "objectId": k,
                        "sourceGuid": "source-" + k,
                        "rows": [{"formGuid": "form-" + k, "value": 1}],
                    }
                    for k in ("art_mesh", "warp_deformer", "rotation_deformer")
                ]
                native = {
                    "freshNativeDocument": mode != "not-fresh",
                    "geometryKinds": 3,
                    "bindingsEqual": True,
                    "taskFileIdentityVerified": True,
                    "fixtureUnchanged": True,
                    "beforeGeometryHashes": ["a" * 64] * (1 if mode == "partial-hashes" else 3),
                    "afterGeometryHashes": ["a" * 64] * (1 if mode == "partial-hashes" else 3),
                    "beforeBindingsHash": "b" * 64,
                    "afterBindingsHash": "b" * 64,
                    "fixtureSha256": "c" * 64,
                }
                result = {
                    "outcome": "OUTCOME_UNKNOWN" if mode == "unknown" else "EXECUTED",
                    "code": "NATIVE_OPEN_DISPATCHED_REDISCOVER_DOCUMENTS",
                    "persistenceVerified": False,
                    "reopenVerified": False,
                }

                def call(client, name, args, *, _calls=calls, _mode=mode, _result=result):
                    _calls.append(name)
                    if name == "turboism.render.state":
                        return {"state": {"documentId": "doc", "modelId": "model"}}
                    if name == "turboism.documents.read":
                        opened = "turboism.documents.open" in _calls
                        ready = _mode == "still-open" or (opened and _mode != "not-ready")
                        return {
                            "snapshotId": "snapshot",
                            "state": {
                                "activeDocument": {"kind": "MODEL"} if ready else None,
                                "authoringState": {"documentId": "doc"} if ready else None,
                            },
                        }
                    if name == "turboism.files.request_grant":
                        return {"state": "GRANTED", "grantId": "opaque"}
                    if name in ("turboism.documents.open", "turboism.documents.file_result"):
                        return _result
                    if name == "turboism.files.grant_status":
                        return {"state": "CONSUMED"}
                    self.fail(name)

                def read(client, kind, object_id, state, *, _samples=samples, _mode=mode):
                    sample = next(x for x in _samples if x["kind"] == kind)
                    return (
                        {**sample, "rows": [{"formGuid": "different"}]}
                        if _mode == "row-change"
                        else sample
                    )

                def report(root, name, task, status, *, _native=native):
                    return (
                        {
                            "runId": task,
                            "status": status,
                            "noActiveDocument": True,
                            "fixtureSha256": "c" * 64,
                        }
                        if status == "CLOSED"
                        else _native
                    )

                with (
                    mock.patch.object(CLIENT, "tool_call", side_effect=call),
                    mock.patch.object(CLIENT, "validate_stored_authoring", return_value=samples),
                    mock.patch.object(CLIENT, "read_stored_object", side_effect=read),
                    mock.patch.object(CLIENT, "await_fresh_open_report", side_effect=report),
                ):
                    if mode == "ok":
                        out = CLIENT.validate_authorized_fresh_model_open(
                            object(), Path(directory), "task-test", timeout_seconds=0
                        )
                        self.assertEqual("PASS", out["status"])
                        self.assertTrue(out["firstOpenFromNoDocumentVerified"])
                    else:
                        with self.assertRaises(CLIENT.ValidationFailure):
                            CLIENT.validate_authorized_fresh_model_open(
                                object(), Path(directory), "task-test", timeout_seconds=0
                            )
                    saved = json.loads(
                        (Path(directory) / "mcp-authorized-fresh-open.json").read_text()
                    )
                    self.assertEqual("PASS" if mode == "ok" else "FAIL", saved["status"])
                self.assertEqual(
                    0 if mode == "still-open" else 1, calls.count("turboism.documents.open")
                )
                self.assertFalse(any("history." in name for name in calls))

    def test_fresh_open_report_rejects_foreign_and_failed_native_evidence(self):
        for mode in ("foreign", "failed"):
            with self.subTest(mode=mode), tempfile.TemporaryDirectory() as directory:
                Path(directory, "result.json").write_text(
                    json.dumps(
                        {
                            "runId": "foreign" if mode == "foreign" else "task-test",
                            "status": "FAIL" if mode == "failed" else "PASS",
                        }
                    )
                )
                with self.assertRaises(CLIENT.ValidationFailure):
                    CLIENT.await_fresh_open_report(
                        Path(directory), "result.json", "task-test", "PASS", 0.1
                    )

    def test_file_dispatch_response_loss_reconciles_without_replaying_write(self):
        for mode in ("success", "lost", "unknown", "mismatch"):
            with self.subTest(mode=mode):
                calls = []
                result = {
                    "outcome": "OUTCOME_UNKNOWN" if mode == "unknown" else "EXECUTED",
                    "persistenceVerified": False,
                    "reopenVerified": False,
                }

                def call(client, tool, arguments, *, _calls=calls, _mode=mode, _result=result):
                    _calls.append(tool)
                    if tool == "turboism.documents.save_as" and _mode == "lost":
                        raise TimeoutError()
                    if tool == "turboism.documents.file_result" and _mode == "mismatch":
                        return {}
                    return _result

                with mock.patch.object(CLIENT, "tool_result", side_effect=call):
                    if mode in ("success", "lost"):
                        self.assertEqual(
                            result,
                            CLIENT.validation_file_dispatch(
                                object(), "turboism.documents.save_as", {"operationId": "op"}
                            ),
                        )
                    else:
                        with self.assertRaises(CLIENT.ValidationFailure):
                            CLIENT.validation_file_dispatch(
                                object(), "turboism.documents.save_as", {"operationId": "op"}
                            )
                self.assertEqual(1, calls.count("turboism.documents.save_as"))
                self.assertTrue(
                    all(
                        x in ("turboism.documents.save_as", "turboism.documents.file_result")
                        for x in calls
                    )
                )

    def test_validation_open_requires_empty_inventory_and_observed_model_readiness(self):
        for mode in ("ok", "not-empty", "not-ready"):
            with self.subTest(mode=mode):
                calls = []

                def read(client, name, args, *, _calls=calls, _mode=mode):
                    _calls.append(name)
                    loaded = _mode == "not-empty" or (len(_calls) > 1 and _mode == "ok")
                    return {
                        "snapshotId": "snapshot",
                        "state": {
                            "activeDocument": {"kind": "MODEL"} if loaded else None,
                            "authoringState": {"documentId": "doc"} if loaded else None,
                        },
                    }

                with (
                    mock.patch.object(CLIENT, "tool_call", side_effect=read),
                    mock.patch.object(
                        CLIENT,
                        "validation_file_dispatch",
                        return_value={"code": "NATIVE_OPEN_DISPATCHED_REDISCOVER_DOCUMENTS"},
                    ) as dispatch,
                ):
                    if mode == "ok":
                        CLIENT.validation_open_from_empty(
                            object(), "opaque", "op", timeout_seconds=0
                        )
                    else:
                        with self.assertRaises(CLIENT.ValidationFailure):
                            CLIENT.validation_open_from_empty(
                                object(), "opaque", "op", timeout_seconds=0
                            )
                    self.assertEqual(0 if mode == "not-empty" else 1, dispatch.call_count)

    def test_prebound_head_persistence_preserves_bindings_and_rejects_unexpected_changes(self):
        for changed_bindings in (False, True):
            with (
                self.subTest(changed_bindings=changed_bindings),
                tempfile.TemporaryDirectory() as directory,
            ):
                original = self.geometry_fixture()
                expected = [{**x, "rows": CLIENT.ordinary_edit(x)[1]} for x in original]
                stage = ["original"]
                calls = []

                def read(
                    client,
                    kind,
                    object_id,
                    current,
                    *,
                    _expected=expected,
                    _stage=stage,
                    _original=original,
                ):
                    source = _expected if _stage[0] in ("modified", "loaded") else _original
                    return next(x for x in source if x["kind"] == kind)

                def call(client, name, args, *, _calls=calls, _original=original, _stage=stage):
                    _calls.append(name)
                    if name == "turboism.render.state":
                        return {"state": _original[0]["state"]}
                    if name == "turboism.authoring.keyforms.preview":
                        return {"applied": False}
                    if name == "turboism.authoring.keyforms.write":
                        _stage[0] = "modified"
                        return {"outcome": "APPLIED", "targets": [{"readbackVerified": True}] * 3}
                    if name == "turboism.files.grant_status":
                        return {"state": "CONSUMED"}
                    self.fail(name)

                def open_saved(client, grant, operation, *, _stage=stage):
                    _stage[0] = "loaded" if _stage[0] == "modified" else "original"
                    return {"loaded": True}

                baseline = {
                    "bindingsHash": "b" * 64,
                    "fixtureSha256": "f" * 64,
                    "geometryHashes": ["original"] * 3,
                }
                bindings_hash = "d" * 64 if changed_bindings else baseline["bindingsHash"]
                native = {
                    "freshNativeDocument": True,
                    "bindingsEqual": True,
                    "taskFileIdentityVerified": True,
                    "geometryKinds": 3,
                    "beforeGeometryHashes": ["modified"] * 3,
                    "afterGeometryHashes": ["modified"] * 3,
                    "beforeBindingsHash": bindings_hash,
                    "afterBindingsHash": bindings_hash,
                    "savedFileSha256": "c" * 64,
                }
                restored = {
                    "originalRestored": True,
                    "fixtureSha256": baseline["fixtureSha256"],
                    "restoredGeometryHashes": baseline["geometryHashes"],
                    "restoredBindingsHash": baseline["bindingsHash"],
                    "savedFileSha256": native["savedFileSha256"],
                }
                reports = [baseline, {"savedFileSha256": "c" * 64}, native, {}, restored]
                images = [
                    {"frames": [{"sha256": value}]} for value in ("before", "modified", "modified")
                ]
                with (
                    mock.patch.object(CLIENT, "tool_call", side_effect=call),
                    mock.patch.object(CLIENT, "read_stored_object", side_effect=read),
                    mock.patch.object(CLIENT, "await_fresh_open_report", side_effect=reports),
                    mock.patch.object(CLIENT, "ordinary_poses", return_value=[]),
                    mock.patch.object(CLIENT, "validate_ordinary_pose_capture", side_effect=images),
                    mock.patch.object(CLIENT, "validation_grant", return_value="opaque"),
                    mock.patch.object(
                        CLIENT, "validation_file_dispatch", return_value={"outcome": "EXECUTED"}
                    ) as dispatch,
                    mock.patch.object(
                        CLIENT, "validation_open_from_empty", side_effect=open_saved
                    ) as opener,
                ):
                    if changed_bindings:
                        with self.assertRaisesRegex(
                            CLIENT.ValidationFailure, "Existing head bindings changed"
                        ):
                            CLIENT.validate_production_save_open(
                                None,
                                Path(directory),
                                "task",
                                samples=original,
                                planner=CLIENT.ordinary_edit,
                                initialize_binding=False,
                            )
                        self.assertEqual(1, opener.call_count)
                    else:
                        result = CLIENT.validate_production_save_open(
                            None,
                            Path(directory),
                            "task",
                            samples=original,
                            planner=CLIENT.ordinary_edit,
                            initialize_binding=False,
                        )
                        self.assertEqual("PASS", result["status"])
                        self.assertTrue(result["geometryBindingsPersistenceVerified"])
                        self.assertEqual(
                            "NOT_NEEDED_EXISTING_BINDINGS_PRESERVED", result["initialization"]
                        )
                        self.assertEqual(2, opener.call_count)
                    self.assertEqual(1, dispatch.call_count)
                    self.assertFalse(
                        any("bindings.initialize" in name or "history." in name for name in calls)
                    )

    def test_head_persistence_transport_rejects_binding_and_asset_mutations(self):
        client = object.__new__(CLIENT.HeadPersistenceClient)
        with mock.patch.object(CLIENT.McpClient, "call", return_value={}) as transport:
            for name in CLIENT.EXPECTED_TOOLS - CLIENT.HeadPersistenceClient.TOOLS:
                with self.subTest(name=name), self.assertRaises(CLIENT.ValidationFailure):
                    client.call("tools/call", {"name": name, "arguments": {}})
            transport.assert_not_called()
            for name in CLIENT.HeadPersistenceClient.TOOLS:
                client.call("tools/call", {"name": name, "arguments": {}})
            self.assertEqual(len(CLIENT.HeadPersistenceClient.TOOLS), transport.call_count)

    def test_production_save_unknown_stops_without_open_or_old_history_cleanup(self):
        with tempfile.TemporaryDirectory() as directory:
            state = {"documentId": "doc", "modelId": "model"}
            axis = {
                "kind": "axis",
                "parameterId": "angle",
                "parameterGuid": "axis-guid",
                "minimum": -30,
                "defaultValue": 0,
                "maximum": 30,
            }
            samples = [
                {
                    "kind": k,
                    "objectId": k,
                    "sourceGuid": "source-" + k,
                    "snapshotId": "snapshot",
                    "state": state,
                    "rows": ([axis] if k != "rotation_deformer" else [])
                    + [{"kind": "point", "formGuid": "form-" + k, "x": 0}],
                }
                for k in ("art_mesh", "warp_deformer", "rotation_deformer")
            ]
            calls = []
            written = False

            def read(client, kind, object_id, current):
                sample = next(x for x in samples if x["kind"] == kind)
                return {
                    **sample,
                    "rows": [
                        {**r, "x": 1} if r["kind"] == "point" and written else r
                        for r in sample["rows"]
                    ],
                }

            def call(client, name, args):
                nonlocal written
                calls.append(name)
                if name == "turboism.render.state":
                    return {"state": state}
                if name == "turboism.authoring.bindings.initialize_plan":
                    return {"planId": "plan", "axes": [axis]}
                if name == "turboism.authoring.bindings.initialize":
                    return {"outcome": "APPLIED"}
                if name == "turboism.authoring.keyforms.preview":
                    return {"applied": False}
                if name == "turboism.authoring.keyforms.write":
                    written = True
                    return {"outcome": "APPLIED", "targets": [{"readbackVerified": True}] * 3}
                self.fail(name)

            def edit(sample):
                return (
                    {"kind": sample["kind"], "objectId": sample["objectId"]},
                    [{**r, "x": 1} if r["kind"] == "point" else r for r in sample["rows"]],
                )

            images = [{"frames": [{"sha256": "before"}]}, {"frames": [{"sha256": "modified"}]}]
            with (
                mock.patch.object(CLIENT, "validate_stored_authoring", return_value=samples),
                mock.patch.object(CLIENT, "tool_call", side_effect=call),
                mock.patch.object(CLIENT, "read_stored_object", side_effect=read),
                mock.patch.object(
                    CLIENT, "await_fresh_open_report", return_value={"status": "BASELINE"}
                ),
                mock.patch.object(CLIENT, "ordinary_edit", side_effect=edit),
                mock.patch.object(CLIENT, "ordinary_poses", return_value=[]),
                mock.patch.object(CLIENT, "validate_ordinary_pose_capture", side_effect=images),
                mock.patch.object(CLIENT, "validation_grant", return_value="opaque"),
                mock.patch.object(
                    CLIENT,
                    "validation_file_dispatch",
                    side_effect=CLIENT.ValidationFailure("unknown"),
                ) as dispatch,
            ):
                with self.assertRaises(CLIENT.ValidationFailure):
                    CLIENT.validate_production_save_open(object(), Path(directory), "task-test")
                self.assertEqual(1, dispatch.call_count)
                self.assertEqual("turboism.documents.save_as", dispatch.call_args.args[1])
            saved = json.loads((Path(directory) / "mcp-production-save-open.json").read_text())
            self.assertEqual("FAIL", saved["status"])
            self.assertEqual("WRITE_GRANT_SAVE_AS", saved["phase"])
            self.assertFalse(any("history." in x or "documents.open" in x for x in calls))
            self.assertFalse((Path(directory) / "mcp-production-save-prepare.json").exists())
            self.assertFalse((Path(directory) / "mcp-production-save-restore-close.json").exists())

    def test_public_catalog_matches_production_domain_constants(self) -> None:
        root = REPO_ROOT / "plugins/mcp/src/main/java/dev/turboism/plugin/mcp/domain"
        sources = list(root.glob("*Domain.java")) + [
            root / "McpProductionDomainCatalog.java",
            root / "McpInterpolationSchemas.java",
        ]
        expected = set()
        for source in sources:
            for declaration in re.findall(r"static final String\s+[^;]+;", source.read_text()):
                expected.update(re.findall(r'"(turboism\.[a-z_.]+)"', declaration))
        self.assertEqual(83, len(CLIENT.EXPECTED_TOOLS))
        self.assertTrue(CLIENT.EXPECTED_TOOLS <= expected)
        self.assertNotIn("turboism.validation.raster", expected)
        self.assertNotIn("turboism.validation.raster", CLIENT.EXPECTED_TOOLS)
        self.assertNotIn("turboism.history.move", CLIENT.EXPECTED_TOOLS)
        self.assertTrue(
            {
                "turboism://active/model/parameter-bindings",
                "turboism://environment/runtime-diagnostics",
            }
            <= CLIENT.EXPECTED_RESOURCES
        )

    def test_stored_authoring_reads_three_kinds_with_immutable_pagination(self):
        state = {
            "documentId": "doc",
            "modelId": "model",
            "historyGeneration": 1,
            "historyRevision": 2,
            "poseHash": "a" * 64,
        }
        before = {"ok": True, "state": state, "parameters": []}
        kinds = {
            "meshes": ("ART_MESH", "art_mesh"),
            "warps": ("WARP_DEFORMER", "warp_deformer"),
            "rotations": ("ROTATION_DEFORMER", "rotation_deformer"),
        }
        hierarchy = {
            "availability": "AVAILABLE",
            "root": {
                "kind": "MODEL",
                "children": [
                    {"id": domain + suffix, "kind": upper, "children": []}
                    for domain, (upper, _) in kinds.items()
                    for suffix in ("-editable", "-default")
                ],
            },
        }

        def call(client, tool, arguments):
            if tool == "turboism.render.state":
                return before
            domain = tool.split(".")[-2]
            offset = arguments.get("offset", 0)
            return {
                "ok": True,
                "kind": kinds[domain][1],
                "objectId": arguments["objectId"],
                "sourceGuid": "source-" + arguments["objectId"],
                "snapshotId": "snapshot-" + arguments["objectId"],
                "state": {k: v for k, v in state.items() if k != "poseHash"},
                "offset": offset,
                "totalRows": 2,
                "nextOffset": 1 if offset == 0 else None,
                "rows": [
                    {
                        "kind": "ordinary_write_eligibility",
                        "index": offset,
                        "snapshotEligible": arguments["objectId"].endswith("-editable"),
                    }
                ],
            }

        with (
            tempfile.TemporaryDirectory() as directory,
            mock.patch.object(CLIENT, "tool_call", side_effect=call),
            mock.patch.object(CLIENT, "tool_result", side_effect=call),
            mock.patch.object(CLIENT, "resource_json", return_value=hierarchy),
        ):
            result = CLIENT.validate_stored_authoring(object(), Path(directory))
            self.assertEqual(3, len(result))
            self.assertTrue(all(item["rowCount"] == 2 for item in result))
            self.assertTrue(all(item["objectId"].endswith("-editable") for item in result))
            self.assertTrue((Path(directory) / "mcp-stored-authoring.json").is_file())

        def drift(client, tool, arguments):
            page = call(client, tool, arguments)
            if arguments.get("offset") == 1:
                page["snapshotId"] = "foreign-snapshot"
            return page

        with (
            tempfile.TemporaryDirectory() as directory,
            mock.patch.object(CLIENT, "tool_call", side_effect=drift),
            mock.patch.object(CLIENT, "tool_result", side_effect=drift),
            mock.patch.object(CLIENT, "resource_json", return_value=hierarchy),
        ):
            with self.assertRaises(CLIENT.ValidationFailure):
                CLIENT.validate_stored_authoring(object(), Path(directory))
            self.assertEqual([], list(Path(directory).iterdir()))

    def test_stored_numeric_comparison_uses_native_float_bits_and_exact_indices(self):
        actual = [{"kind": "form_point", "index": 1, "formGuid": "form", "x": 356.53055, "y": 0}]
        expected = [{**actual[0], "x": 356.5305480957031}]
        self.assertTrue(CLIENT.stored_rows_equal(actual, expected))
        for field, value in (("x", 356.5306), ("index", 1.00000001), ("formGuid", "other")):
            with self.subTest(field=field):
                self.assertFalse(CLIENT.stored_rows_equal(actual, [{**expected[0], field: value}]))
        self.assertFalse(CLIENT.stored_rows_equal(actual, [{**expected[0], "y": -0.0}]))

    def test_ordinary_plan_uses_exact_tuple_and_preserves_source_and_default(self):
        for sample in self.geometry_fixture():
            original = json.loads(json.dumps(sample))
            target, changed = CLIENT.ordinary_edit(sample)
            self.assertEqual(original, sample)
            self.assertEqual("edit", target["edits"][0]["formGuid"])
            self.assertEqual(
                [{"parameterGuid": "axis", "value": 1}], target["edits"][0]["coordinates"]
            )
            self.assertNotEqual(sample["rows"], changed)
            self.assertEqual(
                [r for r in sample["rows"] if r.get("formGuid") != "edit"],
                [r for r in changed if r.get("formGuid") != "edit"],
            )
            for row in sample["rows"]:
                if row.get("kind") == "ordinary_write_eligibility":
                    row["snapshotEligible"] = False
            with self.assertRaises(CLIENT.ValidationFailure):
                CLIENT.ordinary_edit(sample)

    def test_head_edit_scales_to_parent_space_and_preserves_other_forms(self):
        for kind in ("art_mesh", "warp_deformer", "rotation_deformer"):
            for scale in (0.001, 1, 1000):
                with self.subTest(kind=kind, scale=scale):
                    sample = next(x for x in self.geometry_fixture() if x["kind"] == kind)
                    rows = sample["rows"]
                    rows[:] = [r for r in rows if r["kind"] not in ("axis", "cell", "form_point")]
                    ids = (
                        ["ParamAngleZ"]
                        if kind == "rotation_deformer"
                        else ["ParamAngleX", "ParamAngleY"]
                    )
                    rows.extend(
                        {"kind": "axis", "parameterGuid": axis, "parameterId": axis} for axis in ids
                    )
                    rows.append(
                        {
                            "kind": "cell",
                            "formGuid": "edit",
                            "coordinates": [
                                {"parameterGuid": axis, "value": 0 if axis == "ParamAngleY" else 30}
                                for axis in ids
                            ],
                        }
                    )
                    if kind != "rotation_deformer":
                        rows.extend(
                            {"kind": "form_point", "formGuid": guid, "index": i, "x": x, "y": i}
                            for guid in ("edit", "default")
                            for i, x in enumerate((0, scale))
                        )
                    original = json.loads(json.dumps(sample))
                    target, changed = CLIENT.bounded_head_edit(sample)
                    self.assertEqual(original, sample)
                    self.assertEqual(
                        [r for r in rows if r.get("formGuid") != "edit"],
                        [r for r in changed if r.get("formGuid") != "edit"],
                    )
                    edit = target["edits"][0]
                    if kind == "rotation_deformer":
                        self.assertEqual(0.5, edit["form"]["angle"])
                    else:
                        points = edit["positions" if kind == "art_mesh" else "controlPoints"]
                        self.assertTrue(
                            all(
                                0 < p["x"] - x <= scale / 128
                                for p, x in zip(points, (0, scale), strict=False)
                            )
                        )
                        self.assertEqual([0, 1], [p["y"] for p in points])
                        sample["rows"].append(
                            {"kind": "cell", "formGuid": "edit", "coordinates": []}
                        )
                        with self.assertRaises(CLIENT.ValidationFailure):
                            CLIENT.bounded_head_edit(sample)

    def test_head_edit_transport_cannot_request_file_structure_or_binding_mutations(self):
        client = object.__new__(CLIENT.HeadEditingClient)
        with mock.patch.object(CLIENT.McpClient, "call", return_value={}) as transport:
            for name in CLIENT.EXPECTED_TOOLS - CLIENT.HeadEditingClient.TOOLS:
                with self.subTest(name=name), self.assertRaises(CLIENT.ValidationFailure):
                    client.call("tools/call", {"name": name, "arguments": {}})
            transport.assert_not_called()
            for name in CLIENT.HeadEditingClient.TOOLS:
                client.call("tools/call", {"name": name, "arguments": {}})
            self.assertEqual(len(CLIENT.HeadEditingClient.TOOLS), transport.call_count)

    def test_response_loss_discards_only_first_write_before_rpc_decode(self):
        client = object.__new__(CLIENT.ResponseLossHeadEditingClient)
        message = {"method": "tools/call", "params": {"name": "turboism.authoring.keyforms.write"}}
        # Deliberately invalid RPC body: injection must happen before parsing it.
        with mock.patch.object(
            CLIENT.McpClient, "_post", return_value=(200, {}, b"invalid-rpc")
        ) as post:
            with self.assertRaises(CLIENT.InjectedWriteResponseLoss):
                client._post(message)
            self.assertEqual(1, client.injected_response_losses)
            result_query = {
                "method": "tools/call",
                "params": {"name": "turboism.authoring.keyforms.result"},
            }
            self.assertEqual((200, {}, b"invalid-rpc"), client._post(result_query))
            self.assertEqual((200, {}, b"invalid-rpc"), client._post(message))
            self.assertEqual(3, post.call_count)
        other = object.__new__(CLIENT.ResponseLossHeadEditingClient)
        self.assertEqual(0, other.injected_response_losses)
        with mock.patch.object(CLIENT.McpClient, "_post", side_effect=TimeoutError):
            with self.assertRaises(TimeoutError):
                other._post(message)
        self.assertEqual(0, other.injected_response_losses)

    def test_response_loss_reconciles_only_same_operation_with_stable_receipt(self):
        for mode in (
            "success",
            "unknown",
            "wrong_id",
            "no_receipt",
            "warning",
            "unstable",
            "query_failure",
            "no_injection",
        ):
            with self.subTest(mode=mode):
                calls = []
                evidence = {}
                result = {
                    "operationId": "op",
                    "ok": True,
                    "outcome": "APPLIED",
                    "receipt": {"historyEntryId": "entry"},
                }

                def call(client, name, args, *, _calls=calls, _mode=mode, _result=result):
                    _calls.append((name, args))
                    if name.endswith(".write"):
                        if _mode == "no_injection":
                            return _result
                        raise CLIENT.InjectedWriteResponseLoss()
                    self.assertEqual("turboism.authoring.keyforms.result", name)
                    self.assertEqual({"operationId": "op"}, args)
                    if _mode == "query_failure":
                        raise TimeoutError()
                    if _mode == "unknown":
                        return {**_result, "ok": False, "outcome": "OUTCOME_UNKNOWN"}
                    if _mode == "wrong_id":
                        return {**_result, "operationId": "other"}
                    if _mode == "no_receipt":
                        return {**_result, "receipt": None}
                    if _mode == "warning":
                        return {**_result, "outcome": "APPLIED_WITH_READBACK_WARNING"}
                    if _mode == "unstable" and len(_calls) == 3:
                        return {**_result, "receipt": {"historyEntryId": "other"}}
                    return _result

                with mock.patch.object(CLIENT, "tool_result", side_effect=call):
                    if mode == "success":
                        self.assertEqual(
                            result,
                            CLIENT.reconcile_injected_keyform_write(
                                object(), {"operationId": "op"}, evidence
                            ),
                        )
                        self.assertTrue(evidence["responseLoss"]["retainedResultStable"])
                    else:
                        with self.assertRaises((CLIENT.ValidationFailure, TimeoutError)):
                            CLIENT.reconcile_injected_keyform_write(
                                object(), {"operationId": "op"}, evidence
                            )
                self.assertEqual(1, sum(name.endswith(".write") for name, _ in calls))
                self.assertFalse(evidence["responseLoss"]["writeReplayed"])
