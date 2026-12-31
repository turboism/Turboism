from __future__ import annotations

from model_import_3d_morph_order_tests.common import (
    FQ,
    FQ2,
    PARAM_IDS,
    B,
    V,
    change_history,
    copy,
    history_of,
    json,
    load_protocol,
    unittest,
)


class MorphOrderProtocolTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.protocol = load_protocol()
        cls.verify = cls.protocol.VERIFY
        # JSON copies model the wire boundary and avoid repeatedly building unrelated matrices.
        cls.fixture_json = json.dumps(cls.protocol.ordinary_fixture())

    def setUp(self):
        self.fixture = json.loads(self.fixture_json)

    def verify_section(self, report):
        return self.verify.MORPH_ORDER["verify_morph_order"](
            report, self.verify.snapshot, self.verify.EVALUATION
        )

    def test_positive_and_missing_morph_order(self):
        self.verify.verify_native(self.fixture, "synthetic")
        r = json.loads(self.fixture_json)
        r.pop("morphOrder")
        with self.assertRaises((ValueError, KeyError, TypeError)):
            self.verify.verify_native(r, "synthetic")
        r = json.loads(self.fixture_json)
        r["morphOrder"]["schemaVersion"] = "mi3d-native-n4b-v1"
        with self.assertRaises((ValueError, KeyError, TypeError)):
            self.verify.verify_native(r, "synthetic")

    def reject(self, mutation, reason=None):
        r = json.loads(self.fixture_json)
        mutation(r["morphOrder"])
        try:
            self.verify_section(r)
        except (ValueError, KeyError, TypeError) as error:
            if reason is not None:
                self.assertIn(reason, str(error))
            return str(error)
        self.fail("mutation accepted")

    def test_morph_order_negative_matrix(self):
        mutations = [
            ("unrun", lambda e: e.update(status="NOT_RUN"), None),
            ("failed", lambda e: e.update(failure="error"), None),
            (
                "receipt_diagnostic_foreign",
                lambda e: e["controls"]["triple"]["result"].update(
                    diagnosticId="authoring.foreign-code: IllegalStateException: x"
                ),
                None,
            ),
            (
                "receipt_diagnostic_wrong_type",
                lambda e: e["controls"]["triple"]["result"].update(diagnosticId=7),
                None,
            ),
            ("restore", lambda e: e.update(finallyRestored=False), None),
            ("missing_check", lambda e: e["checks"].pop(), None),
            ("duplicate_check", lambda e: e["checks"].__setitem__(0, e["checks"][1]), None),
            ("check_failed", lambda e: e["checks"][0].update(status="FAIL"), None),
            ("missing_sample", lambda e: e["samples"].pop(), None),
            ("sample_order", lambda e: e["samples"].reverse(), None),
            (
                "materialized_base",
                lambda e: e["baselineMorphKeys"].append({"parameterGuid": "gm"}),
                None,
            ),
            (
                "materialized_key",
                lambda e: e["baseline"]["morphKeys"].append({"parameterGuid": "gm"}),
                None,
            ),
            ("old_source", lambda e: e["baseline"].update(sourceGuid="morph-source"), None),
            ("old_form", lambda e: e["baseline"]["forms"][0].update(guid="morph-fU"), None),
            (
                "parameter_count",
                lambda e: e["fixtureCounts"].update(
                    parameters=e["fixtureCounts"]["parameters"] - 1
                ),
                None,
            ),
            (
                "guid_alias",
                lambda e: e["morphParameters"]["N"].update(guid=e["morphParameters"]["M"]["guid"]),
                None,
            ),
            ("id_as_guid", lambda e: e["morphParameters"]["M"].update(guid=PARAM_IDS["M"]), None),
            (
                "axis_guid",
                lambda e: e["morphParameters"]["M"].update(guid=e["morphParameters"]["X"]["guid"]),
                None,
            ),
            ("axis_id", lambda e: e["baseline"]["axes"][0].update(id="ParamMI3DN2X"), None),
            ("baseline_order", lambda e: e["baseline"]["forms"][0].update(drawOrder=600), None),
            ("baseline_cell", lambda e: e["baseline"]["cells"].pop(), None),
            ("seed_order", lambda e: e["creates"]["seedM"].update(drawOrder=600), None),
            ("seed_positions", lambda e: e["creates"]["seedN"].update(positions=V), None),
            ("triple_value", lambda e: e["creates"]["triples"][0].update(keyValue=0.5), None),
            (
                "triple_guid",
                lambda e: e["creates"]["triples"][1].update(
                    parameterGuid=e["morphParameters"]["M"]["guid"]
                ),
                None,
            ),
            ("create_outcome", lambda e: e["creates"]["result"].update(outcome="NO_CHANGE"), None),
            ("create_steps", lambda e: e["creates"].update(steps=3), None),
            (
                "create_snapshot",
                lambda e: e["creates"]["snapshot"]["morphKeys"][0].update(formGuid="n4b-f-x"),
                None,
            ),
            (
                "mid_order",
                lambda e: e["nonCurrent"]["midMutation"]["snapshot"]["forms"][9].update(
                    drawOrder=999
                ),
                None,
            ),
            (
                "mutated_order",
                lambda e: e["nonCurrent"]["mutated"]["snapshot"]["forms"][10].update(drawOrder=5),
                None,
            ),
            (
                "noncurrent_outcome",
                lambda e: e["nonCurrent"]["result"].update(outcome="NO_CHANGE"),
                None,
            ),
            ("handle_stale", lambda e: e["nonCurrent"].update(handleAfterCommit="STALE"), None),
            (
                "noop_outcome",
                lambda e: e["nonCurrent"]["noop"]["result"].update(outcome="COMMITTED"),
                None,
            ),
            ("noop_handle", lambda e: e["nonCurrent"]["noop"].update(handle="STALE"), None),
            (
                "noop_state",
                lambda e: e["nonCurrent"]["noop"]["state"]["snapshot"]["forms"][9].update(
                    drawOrder=0
                ),
                None,
            ),
            ("stale_valid", lambda e: e["nonCurrent"]["undoCycle"].update(oldHandle="VALID"), None),
            (
                "fresh_drift",
                lambda e: e["nonCurrent"]["undoCycle"]["fresh"].update(drawOrder=700),
                None,
            ),
            (
                "detached_drift",
                lambda e: e["nonCurrent"]["undoCycle"]["detached"].update(drawOrder=0),
                None,
            ),
            (
                "fresh_handle",
                lambda e: e["nonCurrent"]["undoCycle"]["freshHandle"].update(
                    parameterGuid=e["morphParameters"]["N"]["guid"]
                ),
                None,
            ),
            (
                "undo_snapshot",
                lambda e: e["nonCurrent"]["undoCycle"]["undone1"]["snapshot"]["forms"][9].update(
                    drawOrder=1000
                ),
                None,
            ),
            (
                "sample_order_wrong",
                lambda e: (
                    e["samples"][4]["actual"]["calculated"].update(drawOrder=749),
                    e["samples"][4]["lastObservation"]["calculated"].update(drawOrder=749),
                ),
                None,
            ),
            (
                "sample_stored",
                lambda e: e["samples"][5].update(
                    stored=e["samples"][5]["stored"] | {"morphKeys": []}
                ),
                None,
            ),
            (
                "sample_positions",
                lambda e: (
                    e["samples"][8]["actual"]["calculated"]["positions"][0].__setitem__(0, 999),
                    e["samples"][8]["lastObservation"]["calculated"]["positions"][0].__setitem__(
                        0, 999
                    ),
                ),
                None,
            ),
            (
                "sample_first_consumed",
                lambda e: (
                    e["samples"][0]["actual"]["consumed"].update(
                        updateVersion=e["samples"][0]["requested"]["consumed"]["updateVersion"]
                    ),
                    e["samples"][0]["lastObservation"]["consumed"].update(
                        updateVersion=e["samples"][0]["requested"]["consumed"]["updateVersion"]
                    ),
                ),
                None,
            ),
            ("trunc_seed", lambda e: e["secondKey"]["seed"].update(drawOrder=601), None),
            ("half_seed", lambda e: e["secondKey"]["seed"].update(positions=V), None),
            (
                "half_write",
                lambda e: e["secondKey"]["written"]["snapshot"]["forms"][11].update(drawOrder=300),
                None,
            ),
            (
                "twokey_quarter",
                lambda e: (
                    e["samples"][11]["actual"]["calculated"].update(drawOrder=400),
                    e["samples"][11]["lastObservation"]["calculated"].update(drawOrder=400),
                ),
                None,
            ),
            (
                "pair_outcome",
                lambda e: e["controls"]["pair-false-false"]["result"].update(outcome="COMMITTED"),
                None,
            ),
            ("pair_steps", lambda e: e["controls"]["pair-true-true"].update(steps=3), None),
            (
                "pair_sentinel",
                lambda e: e["controls"]["pair-false-true"].update(callbackFailure="WRONG"),
                None,
            ),
            (
                "pair_mutated",
                lambda e: e["controls"]["pair-true-false"]["mutated"]["snapshot"]["forms"][
                    10
                ].update(positions=B),
                None,
            ),
            (
                "pair_restore",
                lambda e: e["controls"]["pair-false-false"]["after"]["snapshot"]["forms"][9].update(
                    drawOrder=800
                ),
                None,
            ),
            ("triple_steps", lambda e: e["controls"]["triple"].update(steps=2), None),
            (
                "triple_mutated",
                lambda e: e["controls"]["triple"]["mutated"]["snapshot"]["forms"][9].update(
                    drawOrder=700
                ),
                None,
            ),
            ("mixed_steps", lambda e: e["controls"]["mixedCommit"].update(steps=3), None),
            (
                "mixed_seed",
                lambda e: e["controls"]["mixedCommit"]["seed"].update(drawOrder=400),
                None,
            ),
            (
                "mixed_undo",
                lambda e: e["controls"]["mixedCommit"]["undone1"]["snapshot"]["morphKeys"].pop(),
                None,
            ),
            (
                "mixed_rb_outcome",
                lambda e: e["controls"]["mixedRollback"]["result"].update(outcome="COMMITTED"),
                None,
            ),
            (
                "mixed_rb_pre",
                lambda e: e["controls"]["mixedRollback"]["preFailure"].update(nHandle="STALE"),
                None,
            ),
            (
                "mixed_rb_post",
                lambda e: e["controls"]["mixedRollback"]["postFailure"].update(nHandle="VALID"),
                None,
            ),
            (
                "mixed_rb_relooked",
                lambda e: e["controls"]["mixedRollback"]["postFailure"]["relooked"].update(
                    drawOrder=500
                ),
                None,
            ),
            ("rejection_missing", lambda e: e["rejections"].pop("staleRead"), None),
            (
                "rejection_class",
                lambda e: e["rejections"]["orderRange-1"].update(
                    exception="java.lang.IllegalStateException"
                ),
                None,
            ),
            (
                "rejection_state",
                lambda e: e["rejections"]["staleOrderWrite"]["after"]["snapshot"]["forms"][
                    9
                ].update(drawOrder=500),
                None,
            ),
            (
                "restored_root",
                lambda e: history_of(e, e["restoredHistory"]).update(position=3),
                None,
            ),
            ("counts_drift", lambda e: e["restoredCounts"].update(meshes=1), None),
            # Targeted review replay: each asserts its designated reason.
            (
                "unmapped_history_key",
                lambda e: e.update(junk={"history": copy.deepcopy(e["initialHistory"])}),
                "unmapped schema position",
            ),
            (
                "unmapped_receipt_shape",
                lambda e: e.update(junk=copy.deepcopy(e["creates"]["result"]["receipt"])),
                None,
            ),
            (
                "malformed_bank_value",
                lambda e: (
                    e["historyBank"].update(
                        bad={"historyDomain": "FACADE", "history": {"garbage": 1}}
                    ),
                    e["controls"].update(junk={"historyRef": "bad", "historyDomain": "FACADE"}),
                ),
                None,
            ),
            (
                "malformed_ref_tag",
                lambda e: e["creates"].update(
                    before={"historyRef": "absent", "historyDomain": "FACADE", "extra": True}
                ),
                "reference tag",
            ),
            (
                "ref_under_junk",
                lambda e: e.update(
                    junk={
                        "history": {
                            "historyRef": e["initialHistory"]["historyRef"],
                            "historyDomain": "FACADE",
                        }
                    }
                ),
                "unmapped schema position",
            ),
            (
                "malformed_ref_under_junk",
                lambda e: e.update(
                    junk={"history": {"historyRef": "x", "historyDomain": "FACADE", "extra": 1}}
                ),
                "unmapped schema position",
            ),
            (
                "rollback_source_damage",
                lambda e: e["controls"]["mixedRollback"]["mutated"]["snapshot"].update(
                    sourceGuid="polluted"
                ),
                "unexpected stored",
            ),
            (
                "inline_at_mapped",
                lambda e: e["creates"].update(
                    before=copy.deepcopy(history_of(e, e["creates"]["before"]))
                ),
                "reference tag",
            ),
            (
                "receipt_entry_id_ref",
                lambda e: e["creates"]["result"]["receipt"].update(
                    historyEntryId={"historyRef": "h0", "historyDomain": "TRANSACTION"}
                ),
                "unmapped schema position",
            ),
            (
                "second_key_params",
                lambda e: e["secondKey"]["written"].update(parameters=[0, 0, 1, 0]),
                None,
            ),
            (
                "rollback_guid_reused",
                lambda e: (
                    e["controls"]["mixedRollback"]["triple"].update(formGuid=FQ),
                    e["controls"]["mixedRollback"]["seed"].update(formGuid=FQ),
                    e["controls"]["mixedRollback"]["mutated"]["snapshot"].update(
                        forms=[
                            f if f["guid"] != FQ2 else dict(f, guid=FQ)
                            for f in e["controls"]["mixedRollback"]["mutated"]["snapshot"]["forms"]
                        ]
                    ),
                    e["controls"]["mixedRollback"]["mutated"]["snapshot"].update(
                        morphKeys=[
                            k if k["formGuid"] != FQ2 else dict(k, formGuid=FQ)
                            for k in e["controls"]["mixedRollback"]["mutated"]["snapshot"][
                                "morphKeys"
                            ]
                        ]
                    ),
                ),
                "fresh member identity",
            ),
            (
                "rollback_triple_wrong",
                lambda e: e["controls"]["mixedRollback"]["triple"].update(keyValue=0.5),
                None,
            ),
            (
                "redo_entry_id",
                lambda e: history_of(e, e["controls"]["mixedCommit"]["redone2"]["history"])[
                    "entryIds"
                ].__setitem__(-1, "wrong-entry"),
                "committed entry identity",
            ),
            (
                "noncurrent_clock_backward",
                lambda e: change_history(
                    e,
                    ["nonCurrent", "undoCycle", "redone1", "history"],
                    lambda h: h.update(revision=0),
                ),
                "undo/redo history identity",
            ),
            (
                "noncurrent_clock_equal",
                lambda e: change_history(
                    e,
                    ["nonCurrent", "undoCycle", "redone1", "history"],
                    lambda h: h.update(
                        revision=history_of(e, e["nonCurrent"]["undoCycle"]["state"]["history"])[
                            "revision"
                        ]
                    ),
                ),
                "undo/redo history identity",
            ),
            (
                "mixed_redo_clock_backward",
                lambda e: change_history(
                    e,
                    ["controls", "mixedCommit", "redone1", "history"],
                    lambda h: h.update(revision=0),
                ),
                "undo/redo history identity",
            ),
            (
                "before_live_wrong",
                lambda e: e["samples"][4]["before"]["live"]["parameters"][2].update(value=0.875),
                "before live parameters",
            ),
            (
                "before_live_missing",
                lambda e: e["samples"][4]["before"]["live"]["parameters"].pop(2),
                "before live parameters",
            ),
            (
                "before_live_wrong_id",
                lambda e: e["samples"][4]["before"]["live"]["parameters"][2].update(
                    id="ParamMI3DN4BN"
                ),
                "before live parameters",
            ),
            (
                "parameters_before_forged",
                lambda e: e["samples"][4].update(parametersBefore=[0, 0, 0, 0]),
                "sample parameter transition",
            ),
            (
                "eval_mid_extra_entry",
                lambda e: history_of(e, e["samples"][4]["actionHistoryAfter"]).update(
                    entryIds=history_of(e, e["samples"][4]["actionHistoryAfter"])["entryIds"]
                    + ["extra"],
                    entries=history_of(e, e["samples"][4]["actionHistoryAfter"])["entries"]
                    + ["extra"],
                ),
                None,
            ),
            (
                "undo_entry_drop",
                lambda e: history_of(e, e["samples"][2]["actionHistoryAfter"])["entryIds"].pop(),
                None,
            ),
            (
                "param_label_wrong",
                lambda e: history_of(e, e["samples"][4]["actionHistoryAfter"])[
                    "entries"
                ].__setitem__(
                    history_of(e, e["samples"][4]["actionHistoryAfter"])["position"] - 1,
                    "wrong label",
                ),
                None,
            ),
        ]
        for name, mutation, reason in mutations:
            with self.subTest(control=name):
                self.reject(mutation, reason)

    def test_targeted_601_requires_synchronized_observation(self):
        # The 601 defect only reaches the order oracle when actual==lastObservation stays intact.
        def sync_601(e):
            e["samples"][8]["actual"]["calculated"].update(drawOrder=601)
            e["samples"][8]["lastObservation"]["calculated"].update(drawOrder=601)

        self.reject(sync_601, "calculated order truncMid")
        self.reject(lambda e: e["samples"][8]["actual"]["calculated"].update(drawOrder=601), None)

    def test_history_bank_negative_matrix(self):
        def ref_at(e, node):
            return e["historyBank"][node["historyRef"]]

        mutations = [
            ("bank_missing", lambda e: e.pop("historyBank")),
            ("bank_empty", lambda e: e.update(historyBank={})),
            (
                "bank_orphan",
                lambda e: e["historyBank"].update(
                    orphan={
                        "historyDomain": "FACADE",
                        "history": dict(
                            availability="AVAILABLE",
                            documentBindingId="x",
                            managerBindingId="y",
                            generation=1,
                            revision=1,
                            position=0,
                            entries=[],
                            entryIds=[],
                        ),
                    }
                ),
            ),
            (
                "bank_domain",
                lambda e: ref_at(e, e["initialHistory"]).update(historyDomain="TRANSACTION"),
            ),
            ("bank_ref_missing", lambda e: e["initialHistory"].update(historyRef="absent")),
            ("bank_ref_domain", lambda e: e["initialHistory"].update(historyDomain="TRANSACTION")),
            (
                "bank_nested_ref",
                lambda e: ref_at(e, e["initialHistory"]).update(
                    history={"historyRef": "h0", "historyDomain": "FACADE"}
                ),
            ),
            (
                "bank_dup_value",
                lambda e: e["historyBank"].update(
                    dup=copy.deepcopy(ref_at(e, e["initialHistory"]))
                ),
            ),
            ("bank_shape", lambda e: ref_at(e, e["initialHistory"]).update(extra=1)),
            (
                "receipt_ref_domain",
                lambda e: e["creates"]["result"]["receipt"].update(
                    historyBefore={
                        "historyRef": e["initialHistory"]["historyRef"],
                        "historyDomain": "FACADE",
                    }
                ),
            ),
            (
                "bank_entry_incomplete",
                lambda e: ref_at(e, e["initialHistory"])["history"].pop("entryIds"),
            ),
            (
                "bank_entry_extra_field",
                lambda e: ref_at(e, e["initialHistory"])["history"].update(extra=1),
            ),
            (
                "bank_entry_bad_type",
                lambda e: ref_at(e, e["initialHistory"])["history"].update(position="7"),
            ),
            (
                "bank_oversized",
                lambda e: e["historyBank"].update(
                    {
                        f"x{i}": {
                            "historyDomain": "FACADE",
                            "history": dict(
                                availability="AVAILABLE",
                                documentBindingId="x",
                                managerBindingId="y",
                                generation=1,
                                revision=1,
                                position=0,
                                entries=[f"e{i}"],
                                entryIds=[f"id{i}"],
                            ),
                        }
                        for i in range(257)
                    }
                ),
            ),
        ]
        for name, mutation in mutations:
            with self.subTest(control=name):
                self.reject(mutation)

    def _sized_history(self, target_bytes, fill="x"):
        """One complete eight-field history whose compact UTF-8 size is exactly target_bytes."""
        oracle = self.verify.MORPH_ORDER
        history = dict(
            availability="AVAILABLE",
            documentBindingId="d",
            managerBindingId="m",
            generation=1,
            revision=1,
            position=1,
            entries=[""],
            entryIds=["giant"],
        )
        overhead = oracle["compact"](history)
        width = len(fill.encode("utf-8"))
        payload = target_bytes - overhead
        history["entries"] = [fill * (payload // width) + "x" * (payload % width)]
        self.assertEqual(oracle["compact"](history), target_bytes)
        return history

    def _ref_probe(self, history, ref_count, bank_id="big"):
        """A minimal section whose mapped positions carry ref_count references to one bank value."""
        ref = {"historyRef": bank_id, "historyDomain": "FACADE"}
        keys = (
            "actionHistoryBefore",
            "actionHistoryAfter",
            "history",
            "readHistoryBefore",
            "readHistoryAfter",
        )
        samples, remaining = [], ref_count - 1
        while remaining >= len(keys):
            samples.append({k: dict(ref) for k in keys})
            remaining -= len(keys)
        if remaining:
            samples.append({k: dict(ref) for k in keys[:remaining]})
        return {
            "historyBank": {bank_id: {"historyDomain": "FACADE", "history": history}},
            "initialHistory": dict(ref),
            "samples": samples,
        }

    def test_transport_budgets_and_utf8(self):
        oracle = self.verify.MORPH_ORDER
        e = self.fixture["morphOrder"]
        # Section compact UTF-8 boundary: ==4 MiB accepted; +1 rejected.
        section_max = 4 * 1024 * 1024
        pad = section_max - oracle["compact"](dict(e, pad=""))
        r = copy.deepcopy(e)
        r["pad"] = "x" * pad
        self.assertEqual(oracle["compact"](r), section_max)
        oracle["expand_section"](r)
        r = copy.deepcopy(e)
        r["pad"] = "x" * (pad + 1)
        with self.assertRaises(ValueError):
            oracle["expand_section"](r)
        # 32 MiB expansion boundary through expand_section (this exercises the transport
        # decoder only; the archive member path is covered by the shared archive tests).
        limit = 32 * 1024 * 1024
        per = 512 * 1024
        history = self._sized_history(per)
        exact = self._ref_probe(history, 64)  # 64 refs x 512 KiB = exactly 32 MiB
        oracle["expand_section"](exact)
        over = self._ref_probe(history, 64)
        over["historyBank"]["big2"] = {
            "historyDomain": "FACADE",
            "history": self._sized_history(per + 1),
        }
        over["initialHistory"] = {"historyRef": "big2", "historyDomain": "FACADE"}
        self.assertEqual(oracle["compact"](history) * 63 + per + 1, limit + 1)
        # Both unique values must fit the compact budget so this tests expansion, not that earlier guard.
        self.assertLessEqual(oracle["compact"](over), section_max)
        with self.assertRaisesRegex(
            ValueError, "history expansion exceeds the 32 MiB decode budget"
        ):
            oracle["expand_section"](over)
        # The fixed schema whitelist maps fewer positions than 512, so the retained-reference
        # budget is unreachable through legal positions alone; the Java 512/513 guard and the
        # 256/257 bank-entry guard remain the authoritative boundary for that layer.
        self.assertLess(len(oracle["REF_POSITIONS"]), 512)
        # UTF-8 accounting: equal compact bytes, ASCII vs non-ASCII content — neither may be
        # mischarged. 35 mapped refs x ~900k stay under the expansion budget.
        for char in ("x", "融"):
            probe = self._ref_probe(self._sized_history(900_000, char), 35)
            oracle["expand_section"](probe)
        # And a full section whose compact UTF-8 size fits 4 MiB but whose ASCII-escaped
        # encoding would exceed it must be accepted under ensure_ascii=False accounting.
        base = oracle["compact"](dict(e, pad=""))
        pad_chars = (section_max - base) // 4
        r = copy.deepcopy(e)
        r["pad"] = "融" * pad_chars
        self.assertGreater(
            len(json.dumps(r, separators=(",", ":"), ensure_ascii=True).encode("ascii")),
            section_max,
        )
        self.assertLessEqual(oracle["compact"](r), section_max)
        oracle["expand_section"](r)

    def _count_refs(self, node):
        if isinstance(node, dict):
            if set(node) == {"historyRef", "historyDomain"}:
                yield node["historyRef"]
            else:
                for v in node.values():
                    yield from self._count_refs(v)
        elif isinstance(node, list):
            for v in node:
                yield from self._count_refs(v)
