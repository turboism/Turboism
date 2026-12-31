#!/usr/bin/env python3
"""Synthetic N4b morph draw-order protocol controls; no host, queue, or exact-host evidence is produced."""

import copy
import json
import sys
import unittest as unittest

sys.dont_write_bytecode = True

B = [[16, 24], [272, 24], [272, 152], [16, 152]]
V = [[8, 64], [264, 64], [264, 192], [8, 192]]
CHECKS = [
    "canvas",
    "baselineMorphKeys",
    "fixture",
    "createsCommitted",
    "createsSeed",
    "createsCounts",
    "nonCurrentCommitted",
    "nonCurrentHandleValid",
    "nonCurrentNoop",
    "nonCurrentStale",
    "nonCurrentRedo1",
    "nonCurrentUndo1",
    "nonCurrentRedo2",
    "nonCurrentUndo2",
    "nonCurrentFinal",
    "evalBaseline",
    "evalWritten",
    "evalWriteCommitted",
    "evalUndone",
    "evalRedone",
    "evalMid",
    "evalDefault",
    "evalNWritten",
    "evalNMid",
    "truncReset",
    "truncWriteCommitted",
    "truncMid",
    "truncEnd",
    "secondKeyReset",
    "halfCreateCommitted",
    "halfSeed",
    "halfCounts",
    "halfWriteCommitted",
    "twoKeyZero",
    "twoKeyQuarter",
    "twoKeyHalf",
    "twoKeyThreeQuarter",
    "twoKeyEnd",
    "controlsReset",
    "pair-false-false",
    "pair-false-true",
    "pair-true-false",
    "pair-true-true",
    "triple",
    "mixedCommitted",
    "mixedSeed",
    "mixedCounts",
    "mixedUndo1",
    "mixedRedo1",
    "mixedUndo2",
    "mixedRedo2",
    "mixedFinal",
    "mixedRollback",
    "mixedStaleN",
    "orderRange-1",
    "orderRange1001",
    "orderRange-2147483648",
    "orderRange2147483647",
    "staleRead",
    "staleOrderWrite",
    "stalePositionWrite",
    "restored",
]
SAMPLES = [
    ("evalBaseline", 1, 0, 500),
    ("evalWritten", 1, 0, 1000),
    ("evalUndone", 1, 0, 500),
    ("evalRedone", 1, 0, 1000),
    ("evalMid", 0.5, 0, 750),
    ("evalDefault", 0, 0, 500),
    ("evalNWritten", 0, 1, 0),
    ("evalNMid", 0, 0.5, 250),
    ("truncMid", 0.5, 0, 600),
    ("truncEnd", 1, 0, 701),
    ("twoKeyZero", 0, 0, 500),
    ("twoKeyQuarter", 0.25, 0, 399),
    ("twoKeyHalf", 0.5, 0, 299),
    ("twoKeyThreeQuarter", 0.75, 0, 500),
    ("twoKeyEnd", 1, 0, 701),
]
REJECTS = {
    "orderRange-1": "java.lang.IllegalArgumentException",
    "orderRange1001": "java.lang.IllegalArgumentException",
    "orderRange-2147483648": "java.lang.IllegalArgumentException",
    "orderRange2147483647": "java.lang.IllegalArgumentException",
    "staleRead": "java.lang.IllegalStateException",
    "staleOrderWrite": "java.lang.IllegalStateException",
    "stalePositionWrite": "java.lang.IllegalStateException",
}
PARAM_IDS = {"X": "ParamMI3DN4BX", "Y": "ParamMI3DN4BY", "M": "ParamMI3DN4BM", "N": "ParamMI3DN4BN"}
FM, FN, FH, FQ, FQ2 = "n4b-fm", "n4b-fn", "n4b-fh", "n4b-fq", "n4b-fq2"


def attach(r):
    # Test-owned synthetic values; not the verifier's constants or any Java implementation.
    e = dict(
        schemaVersion="mi3d-native-n4b-v2",
        status="PASS",
        failure=None,
        coordinateSpace="EDITOR_CALCULATED_ROOT_PIXELS",
        finallyRestored=True,
    )
    old = r["morph"]
    for k in (
        "configuration",
        "initialCounts",
        "restoredCounts",
        "initialCanvas",
        "restoredCanvas",
        "canvas",
        "canvasCommand",
    ):
        e[k] = copy.deepcopy(old[k])
    e["fixtureCounts"] = {
        **e["initialCounts"],
        "meshes": 1,
        "parameters": e["initialCounts"]["parameters"] + 4,
    }
    b = copy.deepcopy(old["baseline"])
    b["sourceGuid"] = "n4b-source"
    b["artMeshId"] = "n4b-mesh"
    for f in b["forms"]:
        f["guid"] = "n4b-" + f["guid"]
    for c in b["cells"]:
        c["formGuid"] = "n4b-" + c["formGuid"]
    for a in b["axes"]:
        a["id"] = "ParamMI3DN4B" + a["id"][-1]
        a["guid"] = "n4b-" + a["guid"]
    for c in b["cells"]:
        for v in c["coordinates"]:
            v["guid"] = "n4b-" + v["guid"]
    e["baseline"] = b
    e["baselineMorphKeys"] = []
    axes = {a["id"]: a["guid"] for a in b["axes"]}
    gx, gy = axes[PARAM_IDS["X"]], axes[PARAM_IDS["Y"]]
    gm, gn = "n4b-gm", "n4b-gn"
    e["morphParameters"] = {
        "X": {"id": PARAM_IDS["X"], "guid": gx},
        "Y": {"id": PARAM_IDS["Y"], "guid": gy},
        "M": {"id": PARAM_IDS["M"], "guid": gm},
        "N": {"id": PARAM_IDS["N"], "guid": gn},
    }

    def key(guid, value, form):
        return {
            "parameterGuid": guid,
            "keyValue": value,
            "formGuid": form,
            "basicIdentity": "UNKNOWN",
        }

    def form(guid, positions, order):
        return {"guid": guid, "positions": copy.deepcopy(positions), "drawOrder": order}

    def expect(snapshot, forms, keys):
        s = copy.deepcopy(snapshot)
        s["forms"] += forms
        s["morphKeys"] += keys
        return s

    def ordered(snapshot, guid, order):
        s = copy.deepcopy(snapshot)
        for f in s["forms"]:
            if f["guid"] == guid:
                f["drawOrder"] = order
        return s

    def moved(snapshot, guid, positions):
        s = copy.deepcopy(snapshot)
        for f in s["forms"]:
            if f["guid"] == guid:
                f["positions"] = copy.deepcopy(positions)
        return s

    created = expect(b, [form(FM, B, 500), form(FN, B, 500)], [key(gm, 1, FM), key(gn, 1, FN)])
    eval_written = ordered(ordered(created, FM, 1000), FN, 0)
    trunc_written = ordered(ordered(created, FM, 701), FN, 0)
    with_half = expect(trunc_written, [form(FH, B, 600)], [key(gm, 0.5, FH)])
    half_written = ordered(with_half, FH, 299)
    mixed = ordered(expect(half_written, [form(FQ, V, 700)], [key(gm, 0.25, FQ)]), FM, 900)
    mixed_rb = ordered(expect(half_written, [form(FQ2, V, 700)], [key(gm, 0.25, FQ2)]), FM, 900)

    bank = {}

    def ref(domain, hist):
        for ref_id, (d, value) in bank.items():
            if d == domain and value == hist:
                return {"historyRef": ref_id, "historyDomain": domain}
        ref_id = f"h{len(bank)}"
        bank[ref_id] = (domain, copy.deepcopy(hist))
        return {"historyRef": ref_id, "historyDomain": domain}

    # Live facade history tracker: real phase sequence with branches, tails and local revision.
    doc = old["restoredHistory"]["documentBindingId"]
    mgr = old["restoredHistory"]["managerBindingId"]
    gen = old["restoredHistory"]["generation"]
    live = {"rev": 80, "entries": [], "entryIds": [], "position": 0, "seq": 0}

    def snap_h():
        return dict(
            availability="AVAILABLE",
            documentBindingId=doc,
            managerBindingId=mgr,
            generation=gen,
            revision=live["rev"],
            position=live["position"],
            entries=list(live["entries"]),
            entryIds=list(live["entryIds"]),
        )

    def commit(label):
        # New branch keeps the applied prefix, appends one entry, and cuts the redo tail.
        live["seq"] += 1
        live["entries"] = live["entries"][: live["position"]] + [label]
        live["entryIds"] = live["entryIds"][: live["position"]] + [f"n4b-entry-{live['seq']}"]
        live["position"] += 1
        live["rev"] += 1
        return snap_h()

    def tx(label):
        return commit("MI3D N4b " + label)

    def param():
        return commit("Turboism: Set Parameter Value")

    def jump(position):
        live["position"] = position
        live["rev"] += 1
        return snap_h()

    def state(snapshot, hist, parameters=(0, 0, 0, 0)):
        return dict(
            snapshot=copy.deepcopy(snapshot),
            history=ref("FACADE", hist),
            parameters=list(parameters),
        )

    clock = [400]

    def result(name, outcome, before, after):
        hb, ha = copy.deepcopy(before), copy.deepcopy(after)
        hb.update(generation=7, revision=clock[0])
        if outcome == "COMMITTED":
            clock[0] += 1
        ha.update(generation=7, revision=clock[0])
        return dict(
            outcome=outcome,
            diagnosticId=(
                "authoring.callback-failed: IllegalStateException: deliberate callback failure"
            )
            if outcome == "ROLLED_BACK"
            else None,
            receipt=dict(
                transactionId="n4b-tx-" + name,
                label="MI3D N4b " + name,
                historyBefore=ref("TRANSACTION", hb),
                historyAfter=ref("TRANSACTION", ha),
                historyEntryId=after["entryIds"][after["position"] - 1]
                if outcome == "COMMITTED"
                else None,
            ),
        )

    initial = snap_h()
    e["initialHistory"] = ref("FACADE", initial)
    for i in range(6):
        commit(f"n4b fixture setup {i}")
    fixture_hist = snap_h()
    e["fixtureHistory"] = ref("FACADE", fixture_hist)
    c_before = snap_h()
    c_after = tx("create M1 N1")
    e["creates"] = dict(
        result=result("create M1 N1", "COMMITTED", c_before, c_after),
        steps=2,
        seedM={"formGuid": FM, "positions": copy.deepcopy(B), "drawOrder": 500},
        seedN={"formGuid": FN, "positions": copy.deepcopy(B), "drawOrder": 500},
        triples=[
            {"parameterGuid": gm, "keyValue": 1, "formGuid": FM},
            {"parameterGuid": gn, "keyValue": 1, "formGuid": FN},
        ],
        before=ref("FACADE", c_before),
        after=ref("FACADE", c_after),
        snapshot=copy.deepcopy(created),
    )
    nc_before, nc_after = c_after, tx("noncurrent order")
    nc_result = result("noncurrent order", "COMMITTED", nc_before, nc_after)
    # Java order: first undo (state), then redone/undone per round, then redone3 and final undo.
    nc_state = jump(7)
    nc_r1, nc_u1 = jump(8), jump(7)
    nc_r2, nc_u2 = jump(8), jump(7)
    nc_r3, nc_final = jump(8), jump(7)
    e["nonCurrent"] = dict(
        before=state(created, nc_before),
        midMutation=state(ordered(created, FM, 1000), nc_before),
        mutated=state(eval_written, nc_before),
        result=nc_result,
        historyBefore=ref("FACADE", nc_before),
        historyAfter=ref("FACADE", nc_after),
        written=state(eval_written, nc_after),
        handleAfterCommit="VALID",
        noop=dict(
            result=result("noop", "NO_CHANGE", nc_after, nc_after),
            state=state(eval_written, nc_after),
            handle="VALID",
        ),
        undoCycle=dict(
            oldHandle="STALE",
            detached={"formGuid": FM, "positions": copy.deepcopy(B), "drawOrder": 1000},
            fresh={"formGuid": FM, "positions": copy.deepcopy(B), "drawOrder": 500},
            freshHandle={"parameterGuid": gm, "keyValue": 1},
            state=state(created, nc_state),
            undone1=state(created, nc_u1),
            redone1=state(eval_written, nc_r1),
            undone2=state(created, nc_u2),
            redone2=state(eval_written, nc_r2),
            redone3=state(eval_written, nc_r3),
            final=state(created, nc_final),
        ),
    )
    # Positions: 6=fixture, 7=create, 8=nonCurrent. The final undo keeps the redo tail attached.
    # Every action records its own before/after anchors in program order.
    action_for = {}
    eval_baseline_before = snap_h()
    eo_before = param()
    action_for["evalBaseline"] = (eval_baseline_before, eo_before, [0, 0, 0, 0])
    eval_written_before = snap_h()
    eo_after = tx("evaluated order")
    action_for["evalWritten"] = (eval_written_before, eo_after, [0, 0, 1, 0])
    e["evalOrder"] = dict(
        before=ref("FACADE", eo_before),
        anchor=ref("FACADE", eo_before),
        after=ref("FACADE", eo_after),
        result=result("evaluated order", "COMMITTED", eo_before, eo_after),
    )
    eval_undone_before = snap_h()
    eval_undone_after = jump(8)
    action_for["evalUndone"] = (eval_undone_before, eval_undone_after, [0, 0, 1, 0])
    eval_redone_before = snap_h()
    eval_redone_after = jump(9)
    action_for["evalRedone"] = (eval_redone_before, eval_redone_after, [0, 0, 1, 0])
    for name, params in (
        ("evalMid", [0, 0, 1, 0]),
        ("evalDefault", [0, 0, 0.5, 0]),
        ("evalNWritten", [0, 0, 0, 0]),
        ("evalNMid", [0, 0, 0, 1]),
    ):
        before = snap_h()
        action_for[name] = (before, param(), params)
    tr_reset_before = snap_h()
    tr_reset_mid = snap_h()  # M is already 0: the same-value write commits nothing.
    tr_reset_after = param()  # N .5 -> 0 commits its own parameter entry.
    tr_after = tx("truncating order")
    e["truncation"] = dict(
        reset=dict(
            parametersBefore=[0, 0, 0, 0.5],
            writes=[
                dict(
                    parameter="M",
                    historyBefore=ref("FACADE", tr_reset_before),
                    historyAfter=ref("FACADE", tr_reset_mid),
                ),
                dict(
                    parameter="N",
                    historyBefore=ref("FACADE", tr_reset_mid),
                    historyAfter=ref("FACADE", tr_reset_after),
                ),
            ],
            parametersAfter=[0, 0, 0, 0],
        ),
        writeBefore=ref("FACADE", tr_reset_after),
        writeAfter=ref("FACADE", tr_after),
        writeResult=result("truncating order", "COMMITTED", tr_reset_after, tr_after),
        written=state(trunc_written, tr_after),
    )
    for name, params in (("truncMid", [0, 0, 0, 0]), ("truncEnd", [0, 0, 0.5, 0])):
        before = snap_h()
        action_for[name] = (before, param(), params)
    sk_reset_before = snap_h()
    sk_reset_mid = param()  # M 1 -> 0 commits its own parameter entry.
    sk_reset_after = snap_h()  # N is already 0: nothing commits.
    hc_after = tx("create M.5")
    hw_after = tx("write M.5 order")
    e["secondKey"] = dict(
        reset=dict(
            parametersBefore=[0, 0, 1, 0],
            writes=[
                dict(
                    parameter="M",
                    historyBefore=ref("FACADE", sk_reset_before),
                    historyAfter=ref("FACADE", sk_reset_mid),
                ),
                dict(
                    parameter="N",
                    historyBefore=ref("FACADE", sk_reset_mid),
                    historyAfter=ref("FACADE", sk_reset_after),
                ),
            ],
            parametersAfter=[0, 0, 0, 0],
        ),
        createBefore=ref("FACADE", sk_reset_after),
        createAfter=ref("FACADE", hc_after),
        createResult=result("create M.5", "COMMITTED", sk_reset_after, hc_after),
        seed={"formGuid": FH, "positions": copy.deepcopy(B), "drawOrder": 600},
        triple={"parameterGuid": gm, "keyValue": 0.5, "formGuid": FH},
        snapshot=copy.deepcopy(with_half),
        writeBefore=ref("FACADE", hc_after),
        writeAfter=ref("FACADE", hw_after),
        writeResult=result("write M.5 order", "COMMITTED", hc_after, hw_after),
        written=state(half_written, hw_after),
    )
    for name, params, changed in (
        ("twoKeyZero", [0, 0, 0, 0], False),
        ("twoKeyQuarter", [0, 0, 0, 0], True),
        ("twoKeyHalf", [0, 0, 0.25, 0], True),
        ("twoKeyThreeQuarter", [0, 0, 0.5, 0], True),
        ("twoKeyEnd", [0, 0, 0.75, 0], True),
    ):
        before = snap_h()
        action_for[name] = (before, param() if changed else snap_h(), params)
    ct_reset_before = snap_h()
    ct_reset_mid = param()  # M 1 -> 0 commits its own parameter entry.
    ct_reset_after = snap_h()
    controls_hist = ct_reset_after
    controls = dict(
        reset=dict(
            parametersBefore=[0, 0, 1, 0],
            writes=[
                dict(
                    parameter="M",
                    historyBefore=ref("FACADE", ct_reset_before),
                    historyAfter=ref("FACADE", ct_reset_mid),
                ),
                dict(
                    parameter="N",
                    historyBefore=ref("FACADE", ct_reset_mid),
                    historyAfter=ref("FACADE", ct_reset_after),
                ),
            ],
            parametersAfter=[0, 0, 0, 0],
        ),
        before=state(half_written, controls_hist),
    )
    for order_first in (False, True):
        for same in (False, True):
            name = f"pair-{str(order_first).lower()}-{str(same).lower()}"
            controls[name] = dict(
                before=state(half_written, controls_hist),
                after=state(half_written, controls_hist),
                mutated=state(
                    moved(ordered(half_written, FM, 800), FM if same else FN, V), controls_hist
                ),
                callbackFailure="N4B_ABORT",
                steps=2,
                result=result(name, "ROLLED_BACK", controls_hist, controls_hist),
            )
    controls["triple"] = dict(
        before=state(half_written, controls_hist),
        after=state(half_written, controls_hist),
        mutated=state(ordered(half_written, FM, 900), controls_hist),
        callbackFailure="N4B_ABORT",
        steps=3,
        result=result("triple", "ROLLED_BACK", controls_hist, controls_hist),
    )
    mc_after = tx("mixed member")
    controls["mixedCommit"] = dict(
        before=state(half_written, controls_hist),
        after=state(mixed, mc_after),
        mutated=state(mixed, controls_hist),
        steps=4,
        result=result("mixed member", "COMMITTED", controls_hist, mc_after),
        seed={"formGuid": FQ, "positions": copy.deepcopy(B), "drawOrder": 399},
        triple={"parameterGuid": gm, "keyValue": 0.25, "formGuid": FQ},
        undone1=state(half_written, jump(mc_after["position"] - 1)),
        redone1=state(mixed, jump(mc_after["position"])),
        undone2=state(half_written, jump(mc_after["position"] - 1)),
        redone2=state(mixed, jump(mc_after["position"])),
        final=state(half_written, jump(mc_after["position"] - 1)),
    )
    controls["mixedRollback"] = dict(
        before=state(half_written, snap_h()),
        after=state(half_written, snap_h()),
        mutated=state(mixed_rb, snap_h()),
        seed={"formGuid": FQ2, "positions": copy.deepcopy(B), "drawOrder": 399},
        triple={"parameterGuid": gm, "keyValue": 0.25, "formGuid": FQ2},
        callbackFailure="N4B_ABORT",
        steps=4,
        result=result("mixed rollback", "ROLLED_BACK", snap_h(), snap_h()),
        preFailure=dict(
            nHandle="VALID",
            handle={"parameterGuid": gn, "keyValue": 1},
            detached={"formGuid": FN, "positions": copy.deepcopy(B), "drawOrder": 0},
        ),
        postFailure=dict(
            nHandle="STALE",
            relooked={"formGuid": FN, "positions": copy.deepcopy(B), "drawOrder": 0},
            relookedHandle={"parameterGuid": gn, "keyValue": 1},
            detached={"formGuid": FN, "positions": copy.deepcopy(B), "drawOrder": 0},
        ),
    )
    e["controls"] = controls
    e["rejections"] = {
        k: dict(
            before=state(half_written, snap_h()), after=state(half_written, snap_h()), exception=v
        )
        for k, v in REJECTS.items()
    }
    e["restoredHistory"] = ref("FACADE", jump(0))
    stored_for = {
        "evalBaseline": created,
        "evalWritten": eval_written,
        "evalUndone": created,
        "evalRedone": eval_written,
        "evalMid": eval_written,
        "evalDefault": eval_written,
        "evalNWritten": eval_written,
        "evalNMid": eval_written,
        "truncMid": trunc_written,
        "truncEnd": trunc_written,
        "twoKeyZero": half_written,
        "twoKeyQuarter": half_written,
        "twoKeyHalf": half_written,
        "twoKeyThreeQuarter": half_written,
        "twoKeyEnd": half_written,
    }
    params_after = {
        "evalBaseline": [0, 0, 1, 0],
        "evalWritten": [0, 0, 1, 0],
        "evalUndone": [0, 0, 1, 0],
        "evalRedone": [0, 0, 1, 0],
        "evalMid": [0, 0, 0.5, 0],
        "evalDefault": [0, 0, 0, 0],
        "evalNWritten": [0, 0, 0, 1],
        "evalNMid": [0, 0, 0, 0.5],
        "truncMid": [0, 0, 0.5, 0],
        "truncEnd": [0, 0, 1, 0],
        "twoKeyZero": [0, 0, 0, 0],
        "twoKeyQuarter": [0, 0, 0.25, 0],
        "twoKeyHalf": [0, 0, 0.5, 0],
        "twoKeyThreeQuarter": [0, 0, 0.75, 0],
        "twoKeyEnd": [0, 0, 1, 0],
    }
    e["samples"] = []

    def observed(m, n, step, consumed_version, order):
        return observed_values([0, 0, m, n], step, consumed_version, order)

    def observed_values(values, step, consumed_version, order):
        x, y, m, n = values
        params = [
            {"guid": gx, "id": PARAM_IDS["X"], "value": x},
            {"guid": gy, "id": PARAM_IDS["Y"], "value": y},
            {"guid": gm, "id": PARAM_IDS["M"], "value": m},
            {"guid": gn, "id": PARAM_IDS["N"], "value": n},
        ]
        return dict(
            artMeshId=b["artMeshId"],
            sourceGuid=b["sourceGuid"],
            passEntryTimeMillis=200 + step,
            live=dict(updateVersion=900 + step, parameters=copy.deepcopy(params)),
            consumed=dict(updateVersion=consumed_version, parameters=copy.deepcopy(params)),
            calculated=dict(
                positions=copy.deepcopy(B),
                drawOrder=order,
                coordinateType="DeformerLocal",
                interpolated=True,
            ),
        )

    for i, (name, m, n, order) in enumerate(SAMPLES):
        stored = stored_for[name]
        action_before, action_after, params_before = action_for[name]
        # The pre-action observation carries the real pre-action live values, not the post-action ones.
        before = observed_values(params_before, i, 49 + i, 500)
        requested = observed(m, n, i, 50 + i, 500)
        actual = observed(m, n, i, 51 + i, order)
        e["samples"].append(
            dict(
                id=name,
                m=m,
                x=0,
                y=0,
                n=n,
                status="PASS",
                expectedOrder=order,
                expectedPositions=copy.deepcopy(B),
                waitLimitMillis=15000,
                before=before,
                requested=requested,
                actual=actual,
                lastObservation=copy.deepcopy(actual),
                attempts=2,
                elapsedMillis=25,
                waitReason="CONSUMED",
                maxErrorPixels=0,
                stored=copy.deepcopy(stored),
                observedStored=copy.deepcopy(stored),
                parametersBefore=params_before,
                parametersAfter=params_after[name],
                actionHistoryBefore=ref("FACADE", action_before),
                actionHistoryAfter=ref("FACADE", action_after),
                history=ref("FACADE", action_after),
                readHistoryBefore=ref("FACADE", action_after),
                readHistoryAfter=ref("FACADE", action_after),
            )
        )
    e["checks"] = [
        dict(id=k, status="PASS", actual=True, evidenceKind="EXACT_HOST") for k in CHECKS
    ]
    e["historyBank"] = {
        ref_id: {"historyDomain": domain, "history": value}
        for ref_id, (domain, value) in bank.items()
    }
    r["morphOrder"] = e
    return r


def load_protocol():
    from scripts.test import test_model_import_3d_host_validation

    return test_model_import_3d_host_validation


def history_of(section, node):
    return section["historyBank"][node["historyRef"]]["history"]


def canonical_bank(section):
    """Repacks every explicit ref through complete bank values; drops orphans, dedupes by value."""
    old = section["historyBank"]
    bank, by_value = {}, {}

    def walk(node):
        if isinstance(node, dict):
            if set(node) == {"historyRef", "historyDomain"}:
                entry = old[node["historyRef"]]
                sig = json.dumps(entry, sort_keys=True, ensure_ascii=False, separators=(",", ":"))
                if sig not in by_value:
                    ref_id = f"rb{len(bank)}"
                    by_value[sig] = ref_id
                    bank[ref_id] = copy.deepcopy(entry)
                return dict(historyRef=by_value[sig], historyDomain=node["historyDomain"])
            return {k: walk(v) for k, v in node.items() if k != "historyBank"}
        if isinstance(node, list):
            return [walk(v) for v in node]
        return node

    rebuilt = walk(section)
    rebuilt["historyBank"] = bank
    section.clear()
    section.update(rebuilt)


def change_history(section, path, mutate):
    """Mutates one referenced history in place via a fresh bank id, then repacks the bank."""
    node = section
    for key in path:
        node = node[key]
    value = copy.deepcopy(section["historyBank"][node["historyRef"]])
    mutate(value["history"])
    ref_id = f"mut{len(section['historyBank'])}"
    section["historyBank"][ref_id] = value
    node["historyRef"] = ref_id
    canonical_bank(section)
