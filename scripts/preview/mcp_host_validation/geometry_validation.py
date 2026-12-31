"""Native geometry rollback, persistence, and ordinary geometry authoring validators."""

from __future__ import annotations

import json
import re
import time
from pathlib import Path
from typing import Any

from mcp_host_validation import client_hooks as _hooks
from mcp_host_validation.client_hooks import (
    history_guard_arguments,
    history_snapshot,
    ordinary_edit,
    ordinary_poses,
    read_stored_object,
    tool_call,
    tool_result,
    validate_ordinary_pose_capture,
    validate_stored_authoring,
)
from mcp_host_validation.stored_and_poses import stored_rows_equal
from mcp_host_validation.transport import (
    McpClient,
    ValidationFailure,
    object_value,
    publish_atomic,
    reconcile_injected_keyform_write,
    require,
    sanitize,
)


def validate_native_geometry_rollback(
    state_root: Path,
    task_id: str,
    samples: list[dict[str, Any]],
    plans: list[dict[str, Any]],
    *,
    timeout_seconds: float = 150,
) -> dict[str, Any]:
    """Validate native geometry rollback."""
    require(len(samples) == len(plans) == 3, "Missing rollback targets")
    state = samples[0]["state"]
    request = {
        "runId": task_id,
        "documentId": state["documentId"],
        "modelId": state["modelId"],
        "targets": [
            {
                "kind": item["kind"],
                "objectId": item["objectId"],
                "sourceGuid": item["sourceGuid"],
                "formGuid": plan["edits"][0]["formGuid"],
            }
            for item, plan in zip(samples, plans, strict=False)
        ],
    }
    publish_atomic(state_root / "mcp-geometry-rollback-request.json", json.dumps(request))
    path = state_root / "mcp-geometry-rollback-result.json"
    deadline = time.monotonic() + timeout_seconds
    while time.monotonic() < deadline:
        if path.is_file():
            require(path.stat().st_size <= 65536, "Geometry rollback evidence exceeds budget")
            report = object_value(json.loads(path.read_text()), "geometry rollback report")
            require(
                report.get("runId") == task_id
                and report.get("status") == "PASS"
                and report.get("allSnapshotsRestored") is True,
                "Native geometry rollback not proven",
            )
            baseline = report.get("beforeSnapshotHashes")
            require(
                isinstance(baseline, list)
                and len(baseline) == 3
                and all(isinstance(x, str) and re.fullmatch(r"[a-f0-9]{64}", x) for x in baseline),
                "Missing native baseline fingerprints",
            )
            assert isinstance(baseline, list)
            attempts = report.get("attempts")
            require(
                isinstance(attempts, list) and len(attempts) == 3,
                "Missing native rollback boundaries",
            )
            assert isinstance(attempts, list)
            for boundary, attempt in enumerate(attempts, 1):
                require(
                    attempt.get("failureAfter") == boundary
                    and attempt.get("verifiedSetterCount") == boundary
                    and attempt.get("injected") is True
                    and attempt.get("outcome") == "ROLLED_BACK",
                    "Native fault did not follow confirmed setters",
                )
                require(
                    attempt.get("restoredSnapshotHashes") == baseline
                    and attempt.get("historyPositionBefore") == attempt.get("historyPositionAfter")
                    and isinstance(attempt.get("historyPositionBefore"), int)
                    and bool(attempt.get("transactionId"))
                    and bool(attempt.get("diagnosticId")),
                    "Missing native restoration receipt",
                )
                hashes = attempt.get("changedSnapshotHashes")
                for prefix in ("publicHistory", "transactionHistory"):
                    before_history = object_value(
                        attempt.get(prefix + "Before"), "native history before"
                    )
                    require(
                        set(before_history)
                        == {
                            "generation",
                            "revision",
                            "position",
                            "entriesSha256",
                            "entryCount",
                            "documentBindingId",
                            "managerBindingId",
                            "canUndo",
                            "canRedo",
                        }
                        and all(
                            type(before_history[key]) is int and before_history[key] >= 0
                            for key in ("generation", "revision", "position", "entryCount")
                        )
                        and before_history["position"] <= before_history["entryCount"]
                        and re.fullmatch(r"[a-f0-9]{64}", str(before_history["entriesSha256"]))
                        and all(
                            isinstance(before_history[key], str) and bool(before_history[key])
                            for key in ("documentBindingId", "managerBindingId")
                        )
                        and all(
                            type(before_history[key]) is bool for key in ("canUndo", "canRedo")
                        ),
                        "Incomplete native history observer evidence",
                    )
                    require(
                        before_history == attempt.get(prefix + "After")
                        and before_history.get("position") == attempt["historyPositionBefore"],
                        "Native history observer did not restore its own full baseline",
                    )
                require(
                    isinstance(hashes, list)
                    and len(hashes) == boundary
                    and all(
                        isinstance(x, str) and re.fullmatch(r"[a-f0-9]{64}", x) and x != baseline[i]
                        for i, x in enumerate(hashes)
                    ),
                    "No actual intermediate native geometry change",
                )
            return report
        time.sleep(min(0.25, max(0, deadline - time.monotonic())))
    raise ValidationFailure("Native geometry rollback timed out; no recovery retry is authorized")


def validate_native_geometry_persistence(
    state_root: Path,
    task_id: str,
    samples: list[dict[str, Any]],
    plans: list[dict[str, Any]],
    *,
    timeout_seconds: float = 420,
) -> dict[str, str]:
    """Validate native geometry persistence."""
    require(len(samples) == len(plans) == 3, "Missing geometry persistence targets")
    state = samples[0]["state"]
    request = {
        "runId": task_id,
        "documentId": state["documentId"],
        "modelId": state["modelId"],
        "targets": [
            {
                "kind": item["kind"],
                "objectId": item["objectId"],
                "sourceGuid": item["sourceGuid"],
                "formGuid": plan["edits"][0]["formGuid"],
            }
            for item, plan in zip(samples, plans, strict=False)
        ],
    }
    publish_atomic(state_root / "mcp-geometry-persistence-request.json", json.dumps(request))
    path = state_root / "mcp-geometry-persistence-result.properties"
    deadline = time.monotonic() + timeout_seconds
    while time.monotonic() < deadline:
        if path.is_file():
            require(path.stat().st_size <= 65536, "Geometry persistence evidence exceeds budget")
            report: dict[str, str] = {}
            for line in path.read_text().splitlines():
                if not line or line.startswith("#"):
                    continue
                key, separator, value = line.partition("=")
                require(
                    bool(separator) and key not in report, "Invalid geometry persistence report"
                )
                report[key] = value
            require(
                report.get("runId") == task_id
                and report.get("status") == "PASS"
                and report.get("geometrySaveReopen") == "PASS",
                "Native geometry persistence not proven",
            )
            require(
                all(
                    report.get(key) == "true"
                    for key in ("fixtureUnchanged", "originalReopened", "freshNativeDocument")
                )
                and report.get("persistenceObjectKinds") == "3",
                "Incomplete native geometry round-trip",
            )
            before_hashes = report.get("savedGeometryHashes", "").split(",")
            require(
                len(before_hashes) == 3
                and all(re.fullmatch(r"[a-f0-9]{64}", value) for value in before_hashes)
                and report["savedGeometryHashes"] == report.get("reopenedGeometryHashes"),
                "Stored geometry changed on disk round-trip",
            )
            require(
                re.fullmatch(r"[a-f0-9]{64}", report.get("savedBindingsHash", ""))
                and report["savedBindingsHash"] == report.get("reopenedBindingsHash")
                and re.fullmatch(r"[a-f0-9]{64}", report.get("savedFileSha256", "")),
                "Missing persisted binding/file fingerprints",
            )
            return report
        time.sleep(min(0.25, max(0, deadline - time.monotonic())))
    raise ValidationFailure(
        "Native geometry persistence timed out; old document/history handles must not be reused"
    )


def _prepare_rotation_fixture_if_needed(
    client: McpClient,
    task_id: str,
    current: list[dict[str, Any]],
    evidence: dict[str, Any],
    reread: Any,
) -> tuple[list[dict[str, Any]], dict[str, Any] | None, int | None]:
    """Initialize a discovered ordinary axis binding on an unbound rotation deformer when needed."""
    rotation = next(x for x in current if x["kind"] == "rotation_deformer")
    if any(r.get("snapshotEligible") is True for r in rotation["rows"]):
        return current, None, None
    require(
        not any(r.get("kind") == "axis" for r in rotation["rows"]),
        "Rotation has unsupported existing axes",
    )
    # Explicit fixture preparation uses a real discovered axis/GUID and the typed initializer.
    # This creates bindings/forms; it never edits or unlocks the default stored form.
    axes = [
        r
        for x in current
        for r in x["rows"]
        if r.get("kind") == "axis" and r["minimum"] < r["defaultValue"] < r["maximum"]
    ]
    require(bool(axes), "No discovered ordinary parameter for fixture preparation")
    axis = axes[0]
    plan = tool_call(
        client,
        "turboism.authoring.bindings.initialize_plan",
        {
            "documentId": rotation["state"]["documentId"],
            "modelId": rotation["state"]["modelId"],
            "objectId": rotation["objectId"],
            "kind": rotation["kind"],
            "authoringSnapshotId": rotation["snapshotId"],
            "axes": [
                {
                    "parameterId": axis["parameterId"],
                    "parameterGuid": axis["parameterGuid"],
                    "keys": [axis["minimum"], axis["defaultValue"], axis["maximum"]],
                }
            ],
        },
    )
    evidence["phase"] = "PREPARE_ROTATION"
    preparation_before = history_snapshot(client)
    prep_position = preparation_before["position"] + 1
    prepared = tool_result(
        client,
        "turboism.authoring.bindings.initialize",
        {
            "documentId": rotation["state"]["documentId"],
            "modelId": rotation["state"]["modelId"],
            "operationId": task_id + "-rotation-prepare",
            "planId": plan["planId"],
            "target": {
                "objectId": rotation["objectId"],
                "kind": rotation["kind"],
                "sourceGuid": rotation["sourceGuid"],
                "axes": plan["axes"],
            },
        },
    )
    prep_receipt = prepared.get("receipt")
    evidence["preparation"] = prepared
    require(
        prepared.get("ok") is True and prepared.get("outcome") == "APPLIED" and prep_receipt,
        "Rotation fixture preparation not confirmed",
    )
    require(
        history_snapshot(client)["position"] == prep_position,
        "Rotation preparation did not create one native Undo step",
    )
    return reread(current), prep_receipt, prep_position


def _undo_geometry_receipt(
    client: McpClient, receipt: dict[str, Any], expected_position: int | None = None
) -> None:
    """Guard-check history state and undo a previously recorded geometry receipt."""
    history = history_snapshot(client)
    position = (
        receipt["historyAfter"].get("position") if expected_position is None else expected_position
    )
    require(
        position is not None and history["position"] == position,
        "Cleanup history position changed",
    )
    args = history_guard_arguments(history, undo=True)
    require(
        args["expectedTopEntryId"] == receipt["historyEntryId"], "Cleanup history entry changed"
    )
    require(
        args.get("expectedTransactionId") == receipt["transactionId"],
        "Cleanup transaction changed",
    )
    tool_call(client, "turboism.history.undo", args)


def validate_ordinary_geometry(
    client: McpClient,
    state_root: Path,
    task_id: str,
    *,
    samples=None,
    planner=None,
    persistence=True,
    pose_override=None,
    capture=None,
    response_loss=False,
) -> None:
    """Validate three-kind ordinary geometry authoring, rollback, pose diff, Undo/Redo, and persistence."""
    evidence: dict[str, Any] = {
        "runId": task_id,
        "status": "RUNNING",
        "phase": "DISCOVER",
        "comparison": "SDK_FLOAT32_BITS_AND_EXACT_IDENTITIES",
    }
    path = state_root / "mcp-ordinary-geometry.json"
    planner = ordinary_edit if planner is None else planner
    capture = validate_ordinary_pose_capture if capture is None else capture
    originals = validate_stored_authoring(client, state_root) if samples is None else samples
    require(
        [x["kind"] for x in originals] == ["art_mesh", "warp_deformer", "rotation_deformer"],
        "Unexpected geometry target order",
    )
    current = originals
    prep_receipt = None
    prep_position = None
    write_receipt = None
    write_restored = False
    prep_restored = False
    native_rollback_known = True
    document_restoration_known = True

    def state():
        """Handle state."""
        return tool_call(client, "turboism.render.state", {})["state"]

    def reread(target_samples):
        """Handle reread for target_samples."""
        binding = state()
        return [
            read_stored_object(client, item["kind"], item["objectId"], binding)
            for item in target_samples
        ]

    def equal_rows(actual, expected, message):
        """Handle equal rows for actual, expected, message."""
        require(
            len(actual) == len(expected)
            and all(
                stored_rows_equal(a["rows"], b["rows"])
                for a, b in zip(actual, expected, strict=False)
            ),
            message,
        )

    try:
        current, prep_receipt, prep_position = _prepare_rotation_fixture_if_needed(
            client, task_id, current, evidence, reread
        )
        plans = [planner(item) for item in current]
        evidence["phase"] = "NATIVE_FAULT_ROLLBACK"
        native_before_state = state()
        native_rollback_known = False
        evidence["nativeRollback"] = _hooks.validate_native_geometry_rollback(
            state_root, task_id, current, [target for target, _ in plans]
        )
        native_after_state = state()
        require(
            all(
                native_before_state[key] == native_after_state[key]
                for key in ("documentId", "modelId", "historyGeneration", "poseHash")
            ),
            "Native rollback changed render scope or pose",
        )
        evidence["nativeRollbackRenderState"] = {
            "before": native_before_state,
            "after": native_after_state,
        }
        restored = reread(current)
        equal_rows(restored, current, "MCP readback disagrees with native rollback restoration")
        native_rollback_known = True
        current = restored
        plans = [planner(item) for item in current]
        poses = (
            ordinary_poses(current, [target for target, _ in plans])
            if pose_override is None
            else pose_override
        )
        evidence["phase"] = "RENDER_BEFORE"
        evidence["renderBefore"] = capture(client, state_root, task_id + "-poses-before", poses)
        current = reread(current)
        plans = [planner(item) for item in current]
        expected = [
            {**sample, "rows": expected_rows}
            for sample, (_, expected_rows) in zip(current, plans, strict=False)
        ]
        operation = task_id + "-ordinary-three-kinds"
        binding = state()
        request = {
            "documentId": binding["documentId"],
            "modelId": binding["modelId"],
            "operationId": operation,
            "targets": [plan for plan, _ in plans],
        }
        evidence["phase"] = "PREVIEW"
        preview = tool_call(client, "turboism.authoring.keyforms.preview", request)
        require(preview.get("applied") is False, "Preview reported a mutation")
        before = history_snapshot(client)
        evidence["request"] = request
        evidence["before"] = current
        evidence["phase"] = "WRITE"
        changed = (
            reconcile_injected_keyform_write(client, request, evidence)
            if response_loss
            else tool_result(client, "turboism.authoring.keyforms.write", request)
        )
        evidence["write"] = changed
        write_receipt = changed.get("receipt")
        require(
            changed.get("ok") is True and changed.get("outcome") == "APPLIED" and write_receipt,
            "Ordinary geometry write not confirmed",
        )
        require(
            all(x.get("readbackVerified") is True for x in changed["targets"]),
            "Writer readback not verified",
        )
        after = history_snapshot(client)
        require(
            after["position"] == before["position"] + 1,
            "Three-kind edit is not one native Undo step",
        )
        committed = reread(current)
        evidence["observedAfter"] = committed
        evidence["expectedAfter"] = expected
        equal_rows(
            committed,
            expected,
            "Stored write did not preserve exact expected geometry and other forms",
        )
        evidence["after"] = committed
        evidence["phase"] = "RENDER_AFTER"
        evidence["renderAfter"] = capture(client, state_root, task_id + "-poses-after", poses)
        before_frames, after_frames = (
            evidence["renderBefore"]["frames"],
            evidence["renderAfter"]["frames"],
        )
        evidence["poseImageChanges"] = [
            {
                "label": a["label"],
                "beforeSha256": a["sha256"],
                "afterSha256": b["sha256"],
                "changed": a["sha256"] != b["sha256"],
            }
            for a, b in zip(before_frames, after_frames, strict=False)
        ]
        require(
            any(x["changed"] for x in evidence["poseImageChanges"]),
            "No rendered pose changed after geometry writes",
        )
        evidence["phase"] = "UNDO"
        _undo_geometry_receipt(client, write_receipt)
        equal_rows(reread(current), current, "Undo did not exactly restore all stored rows")
        write_restored = True
        evidence["phase"] = "REDO"
        write_restored = False
        tool_call(
            client,
            "turboism.history.redo",
            history_guard_arguments(history_snapshot(client), undo=False),
        )
        equal_rows(reread(current), expected, "Redo did not exactly restore all edited rows")
        evidence["phase"] = "FINAL_UNDO"
        _undo_geometry_receipt(client, write_receipt)
        equal_rows(reread(current), current, "Final Undo did not restore prepared geometry")
        write_restored = True
        if persistence:
            evidence["phase"] = "PERSISTENCE_REDO"
            write_restored = False
            tool_call(
                client,
                "turboism.history.redo",
                history_guard_arguments(history_snapshot(client), undo=False),
            )
            persistence_samples = reread(current)
            equal_rows(
                persistence_samples, expected, "Persistence Redo differs from verified geometry"
            )
            evidence["phase"] = "SAVE_REOPEN"
            # Native close/reopen changes document, model and history bindings. Old receipts cannot
            # authorize cleanup after dispatch, including a failed or timed-out file workflow.
            document_restoration_known = False
            evidence["geometryPersistence"] = _hooks.validate_native_geometry_persistence(
                state_root, task_id, persistence_samples, request["targets"]
            )
            equal_rows(reread(originals), originals, "Fixture preparation was not exactly restored")
            write_restored = True
            prep_restored = bool(prep_receipt)
            document_restoration_known = True
        evidence["phase"] = "RESTORED"
        evidence["status"] = "PASS"
    except Exception as failure:
        evidence["failure"] = {
            "exceptionClass": failure.__class__.__name__,
            "message": sanitize(str(failure)),
        }
        raise
    finally:
        try:
            if (
                document_restoration_known
                and native_rollback_known
                and write_receipt
                and not write_restored
            ):
                _undo_geometry_receipt(client, write_receipt)
                equal_rows(reread(current), current, "Failure cleanup did not restore geometry")
                write_restored = True
            if (
                document_restoration_known
                and native_rollback_known
                and prep_receipt
                and not prep_restored
            ):
                _undo_geometry_receipt(client, prep_receipt, prep_position)
                equal_rows(
                    reread(originals),
                    originals,
                    "Failure cleanup did not restore original bindings",
                )
                prep_restored = True
        except Exception as cleanup_failure:
            evidence["cleanupError"] = {"exceptionClass": cleanup_failure.__class__.__name__}
            if "failure" not in evidence:
                raise
        finally:
            evidence["writeRestored"] = write_restored
            evidence["nativeRollbackVerified"] = (
                native_rollback_known and "nativeRollback" in evidence
            )
            evidence["geometryPersistenceVerified"] = (
                document_restoration_known and "geometryPersistence" in evidence
            )
            evidence["preparationRestored"] = prep_restored if prep_receipt else "NOT_NEEDED"
            if evidence["status"] != "PASS":
                evidence["status"] = "FAIL"
            path.write_text(json.dumps(evidence, indent=2) + "\n", encoding="utf-8")
