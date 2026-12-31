from __future__ import annotations

from model_import_3d_host_validation_tests.common import (
    VERIFY,
    copy,
    fixture,
    io,
    json,
    ordinary_fixture,
    unittest,
    zipfile,
)


class ProtocolReportTest(unittest.TestCase):
    def test_packaging_catalog_and_entrypoint_controls(self):
        base = "META-INF/turboism/i18n/messages"
        meta = {
            "id": "dev.turboism.validation.model-import-3d",
            "entrypoints": ["example.Probe"],
            "i18n": {"baseName": base, "locales": []},
        }

        def check(metadata, entries):
            contents = io.BytesIO()
            with zipfile.ZipFile(contents, "w") as jar:
                jar.writestr("META-INF/turboism/plugin.json", json.dumps(metadata))
                for name in entries:
                    jar.writestr(name, b"synthetic packaging control, never executed")
            with zipfile.ZipFile(contents) as jar:
                VERIFY.verify_probe_metadata(jar)

        entries = ["example/Probe.class", base + ".properties"]
        check(meta, entries)  # Empty locales still requires the implicit base catalog.
        with self.assertRaisesRegex(ValueError, "missing declared i18n catalog"):
            check(meta, entries[:1])
        with self.assertRaisesRegex(ValueError, "missing plugin entrypoint"):
            check(meta, entries[1:])
        with self.assertRaisesRegex(ValueError, "undeclared i18n catalog"):
            check(meta, entries + [base + "_zh_CN.properties"])
        localized = copy.deepcopy(meta)
        localized["i18n"]["locales"] = ["zh-CN", "base"]
        with self.assertRaisesRegex(ValueError, "missing declared i18n catalog"):
            check(localized, entries)
        check(localized, entries + [base + "_zh_CN.properties"])
        # A directory is not a catalog file.
        with self.assertRaisesRegex(ValueError, "missing declared i18n catalog"):
            check(meta, [entries[0], base + ".properties/"])

    def test_fixed_alias_grid_is_observable_not_writable(self):
        VERIFY.verify_observations(fixture(), "synthetic")

    def test_ordinary_report_and_missing_extension(self):
        VERIFY.verify_native(ordinary_fixture(), "synthetic")
        with self.assertRaises(KeyError):
            VERIFY.verify_native(fixture(), "synthetic")

    def test_post_redo_history_anchor_is_not_pre_undo_detail(self):
        r = ordinary_fixture()
        before = r["ordinaryWrite"]["states"]["before"]["history"]
        r["historyGridEntryIds"] = copy.deepcopy(before["entryIds"])
        r["historyGridRedoEntryIds"] = copy.deepcopy(before["entryIds"])
        r["historyGridRedo"] = {k: copy.deepcopy(v) for k, v in before.items() if k != "entryIds"}
        # Native undo objects may acquire redoData during the N2 Undo/Redo round trip.
        r["historyGrid"]["entries"][2] = "entry: post-state-unavailable before first Undo"
        r["historyGrid"]["revision"] = 0
        r["historyAfterGridRead"] = copy.deepcopy(r["historyGrid"])
        VERIFY.verify_native(r, "synthetic")

    def test_transaction_receipt_has_provider_local_counters(self):
        r = ordinary_fixture()
        # A separately instantiated history provider has its own generation/revision clocks.
        for name in ("write", "noop", "rollback"):
            for side in ("historyBefore", "historyAfter"):
                h = r["ordinaryWrite"][name]["receipt"][side]
                h["generation"] = 7
                h["revision"] += 100
        VERIFY.verify_native(r, "synthetic")

    def test_history_anchor_and_local_clock_negative_matrix(self):
        mutations = [
            lambda r: r.pop("historyGridRedo"),
            lambda r: r.pop("historyGridEntryIds"),
            lambda r: r.pop("historyGridRedoEntryIds"),
            lambda r: r["historyGridRedo"].__setitem__("revision", 999),
            lambda r: r["historyGridRedo"]["entries"].__setitem__(2, "changed detail"),
            lambda r: r["historyGridRedoEntryIds"].__setitem__(2, "replacement"),
            lambda r: r["historyGridEntryIds"].__setitem__(2, "replacement"),
            lambda r: r["historyGridEntryIds"].__setitem__(2, "i1"),
            lambda r: r["historyGridRedoEntryIds"].pop(),
            lambda r: r["historyGridRedo"].__setitem__("managerBindingId", "other"),
            lambda r: r["ordinaryWrite"]["write"]["receipt"]["historyBefore"].__setitem__(
                "generation", -1
            ),
            lambda r: r["ordinaryWrite"]["write"]["receipt"]["historyAfter"].__setitem__(
                "generation", 99
            ),
            lambda r: r["ordinaryWrite"]["write"]["receipt"]["historyAfter"].__setitem__(
                "revision", 1
            ),
            lambda r: r["ordinaryWrite"]["noop"]["receipt"]["historyBefore"].__setitem__(
                "revision", 0
            ),
            lambda r: r["ordinaryWrite"]["noop"]["receipt"]["historyAfter"].__setitem__(
                "revision", 3
            ),
            lambda r: r["ordinaryWrite"]["rollback"]["receipt"]["historyAfter"].__setitem__(
                "revision", 5
            ),
            lambda r: r["ordinaryWrite"]["write"]["receipt"]["historyAfter"]["entries"].__setitem__(
                2, "changed detail"
            ),
            lambda r: r["ordinaryWrite"]["write"]["receipt"]["historyAfter"][
                "entryIds"
            ].__setitem__(2, "replacement"),
            lambda r: r["ordinaryWrite"]["write"]["receipt"]["historyBefore"].__setitem__(
                "documentBindingId", "seed"
            ),
            lambda r: r["ordinaryWrite"]["noop"]["receipt"]["historyBefore"].__setitem__(
                "revision", True
            ),
            lambda r: r["ordinaryWrite"]["noop"]["receipt"]["historyBefore"].pop("generation"),
        ]
        for i, mutation in enumerate(mutations):
            with self.subTest(i=i):
                r = ordinary_fixture()
                mutation(r)
                with self.assertRaises((ValueError, KeyError)):
                    VERIFY.verify_native(r, "synthetic")

    def test_ordinary_negative_matrix(self):
        mutations = [
            lambda o: o.__setitem__("evaluationStatus", "PASS"),
            lambda o: o.__setitem__("coordinateSpace", "EVALUATED"),
            lambda o: o.__setitem__("status", "NOT_RUN"),
            lambda o: o.__setitem__("failure", "ignored"),
            lambda o: o["checks"].pop(),
            lambda o: o["checks"][0].__setitem__("evidenceKind", "OFFLINE_FIXTURE"),
            lambda o: o["checks"][0].__setitem__("actual", False),
            lambda o: o["targets"][0].__setitem__("formGuid", "form-4"),
            lambda o: o["targets"][0]["coordinates"].pop(),
            lambda o: o["states"]["written"]["snapshot"]["forms"][7]["positions"][0].__setitem__(
                0, 49
            ),
            lambda o: o["states"]["written"]["snapshot"]["forms"][4]["positions"][0].__setitem__(
                0, 999
            ),
            lambda o: o["states"]["written"]["snapshot"]["forms"][0].__setitem__("drawOrder", 501),
            lambda o: o["states"]["written"]["snapshot"]["positions"][0].__setitem__(0, 999),
            lambda o: o["states"]["noop"]["history"].__setitem__("revision", 999),
            lambda o: o["states"]["redone"]["parameters"].__setitem__(0, 1),
            lambda o: o["states"]["rollbackAfter"]["history"].__setitem__("revision", 999),
            lambda o: o["states"]["rollbackAfter"]["snapshot"]["forms"][1]["positions"][
                0
            ].__setitem__(0, 999),
            lambda o: o["states"]["rejectionsAfter"]["history"].__setitem__("revision", 999),
            lambda o: o["states"]["restored"]["history"].__setitem__("position", 5),
            lambda o: o["states"]["undone"]["history"].__setitem__("documentBindingId", "seed"),
            lambda o: o["states"]["redone"]["history"]["entryIds"].__setitem__(4, "different"),
            lambda o: o["rollbackMutated"]["forms"][7]["positions"][0].__setitem__(0, 999),
            lambda o: o.__setitem__("callbackFailure", "failed before writes"),
            lambda o: o["write"].__setitem__("outcome", "NO_CHANGE"),
            lambda o: o["rollback"].__setitem__("outcome", "RECOVERY_FAILED"),
            lambda o: o["rollback"].__setitem__("diagnosticId", None),
            lambda o: o["write"]["receipt"].__setitem__("historyEntryId", "wrong"),
            lambda o: o["noop"]["receipt"].__setitem__("historyEntryId", "extra"),
            lambda o: o["noop"]["receipt"].__setitem__("transactionId", "tx-write"),
            lambda o: o["write"]["receipt"]["historyAfter"].__setitem__("revision", 999),
            lambda o: o.__setitem__("defaultRejected", "NOT_REJECTED"),
            lambda o: o.__setitem__(
                "incompleteRejected", "java.lang.UnsupportedOperationException"
            ),
            lambda o: o.__setitem__("topologyRejected", "NOT_REJECTED"),
        ]
        for i, mutation in enumerate(mutations):
            with self.subTest(i=i):
                r = ordinary_fixture()
                mutation(r["ordinaryWrite"])
                with self.assertRaises((ValueError, KeyError)):
                    VERIFY.verify_native(r, "synthetic")
        r = ordinary_fixture()
        r["grid"] = fixture()["grid"]
        r["gridRedo"] = copy.deepcopy(r["grid"])
        r["ordinaryWrite"]["states"]["before"]["snapshot"] = copy.deepcopy(r["grid"])
        with self.assertRaisesRegex(ValueError, "nine independent forms"):
            VERIFY.verify_native(r, "synthetic")

    def test_native_report_negative_matrix(self):
        mutations = [
            lambda r: r["checks"].pop(),
            lambda r: r["deferred"].pop(),
            lambda r: r["grid"]["cells"].pop(),
            lambda r: r["grid"]["positions"][0].__setitem__(0, 999),
            lambda r: r["createdRedo"].__setitem__("sourceGuid", "new"),
            lambda r: r.__setitem__("hostIdentity", {"jar": "claimed"}),
            lambda r: r.__setitem__("stageAStatus", "PASS"),
            lambda r: r.__setitem__("finallyRestored", False),
            lambda r: r.__setitem__("seed", r["document"]),
            lambda r: r["checks"][0].__setitem__("actual", False),
            lambda r: r["restoredCounts"].__setitem__("meshes", 1),
            lambda r: r["historyRestored"].__setitem__("documentBindingId", "seed"),
            lambda r: r["grid"]["morphKeys"].append({"keyValue": 0}),
            lambda r: r["historyAfterGridRead"].__setitem__("revision", 999),
            lambda r: r["createdCounts"].__setitem__("meshes", 2),
            lambda r: r["grid"]["cells"].__setitem__(0, r["grid"]["cells"][1]),
            lambda r: r["document"].__setitem__("editorModelId", r["seed"]["editorModelId"]),
            lambda r: r["document"].pop("editorModelId"),
            lambda r: r.pop("documentWaitSEED"),
            lambda r: r["documentWaitNEW"].__setitem__("reason", "IDENTITY_CHANGED"),
            lambda r: r["documentWaitNEW"].__setitem__("snapshotModelId", "wrong-namespace"),
            lambda r: r["documentWaitSEED"].__setitem__("attempts", 0),
            lambda r: r["documentWaitNEW"].__setitem__("documentPresent", False),
            lambda r: r["documentWaitNEW"].__setitem__("kind", "OTHER"),
        ]
        for i, mutation in enumerate(mutations):
            with self.subTest(i=i):
                value = fixture()
                mutation(value)
                with self.assertRaises((ValueError, KeyError)):
                    VERIFY.verify_observations(value, "synthetic")

    def test_unobserved_or_wrong_lifecycle_cannot_pass(self):
        for value in (
            {},
            {"status": "PASS"},
            {"schemaVersion": 1, "runId": "wrong"},
            {"schemaVersion": 1, "runId": "synthetic", "finalizedBy": "runner"},
        ):
            with self.assertRaises((ValueError, KeyError)):
                VERIFY.verify_lifecycle(value, "synthetic", {})

    def test_json_ambiguity_rejected(self):
        for text in ('{"a":1,"a":2}', '{"x":NaN}', "/dev/null", "{"):
            with self.assertRaises(ValueError):
                VERIFY.loads(text)
