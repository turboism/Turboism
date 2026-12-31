"""Authorized model open, file grants, and production save/open roundtrip validators."""

from __future__ import annotations

import json
import re
import time
from pathlib import Path
from typing import Any

from mcp_host_validation import client_hooks as _hooks
from mcp_host_validation.client_hooks import (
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
    assert_no_absolute_paths,
    object_value,
    publish_atomic,
    require,
    sanitize,
)


def validate_authorized_model_open(
    client: McpClient, state_root: Path, task_id: str, *, timeout_seconds: float = 60
) -> dict[str, Any]:
    """Exercise the production chooser grant and OPEN on the already-open task copy.

    The test-only responder approves that exact READ purpose and task fixture once.
    This proves dispatch/focus behavior, not first-open deserialization or persistence.
    """
    before = tool_call(client, "turboism.documents.read", {})
    operation = task_id + "-authorized-open"
    grant_operation = operation + "-grant"
    grant = tool_call(
        client,
        "turboism.files.request_grant",
        {
            "operationId": grant_operation,
            "purpose": "Turboism validation CMO3 OPEN " + task_id,
            "mode": "READ",
            "allowedExtensions": ["cmo3"],
        },
    )
    deadline = time.monotonic() + timeout_seconds
    while grant.get("state") == "PENDING" and time.monotonic() < deadline:
        time.sleep(0.25)
        grant = tool_call(client, "turboism.files.grant_status", {"operationId": grant_operation})
    require(
        grant.get("state") == "GRANTED" and grant.get("grantId"),
        "Test READ chooser grant was not granted",
    )
    request = {
        "operationId": operation,
        "grantId": grant["grantId"],
        "documentSnapshotId": before["snapshotId"],
    }
    result = tool_call(client, "turboism.documents.open", request)
    require(
        result.get("outcome") == "EXECUTED"
        and result.get("code") == "NATIVE_OPEN_DISPATCHED_REDISCOVER_DOCUMENTS",
        "Authorized OPEN was not dispatched",
    )
    require(
        result.get("persistenceVerified") is False and result.get("reopenVerified") is False,
        "OPEN incorrectly claimed persistence",
    )
    require(
        tool_call(client, "turboism.documents.file_result", {"operationId": operation}) == result,
        "OPEN retained result differs",
    )
    require(tool_call(client, "turboism.documents.open", request) == result, "OPEN replay differs")
    after = tool_call(client, "turboism.documents.read", {})
    require(
        before.get("state") == after.get("state"),
        "Already-open task copy changed document inventory or authoring state",
    )
    consumed = tool_call(client, "turboism.files.grant_status", {"operationId": grant_operation})
    require(consumed.get("state") == "CONSUMED", "OPEN did not consume READ grant")
    evidence = {
        "status": "PASS",
        "scope": "ALREADY_OPEN_TASK_COPY",
        "runId": task_id,
        "testChooserApproval": True,
        "result": result,
        "before": before,
        "after": after,
        "grantState": consumed["state"],
        "firstOpenVerified": False,
        "persistenceVerified": False,
        "reopenVerified": False,
    }
    assert_no_absolute_paths(evidence)
    publish_atomic(state_root / "mcp-authorized-open.json", json.dumps(evidence, indent=2) + "\n")
    return evidence


def await_fresh_open_report(
    state_root: Path, name: str, task_id: str, expected_status: str, timeout_seconds: float = 150
) -> dict[str, Any]:
    """Handle await fresh open report for state_root, name, task_id."""
    path = state_root / name
    deadline = time.monotonic() + timeout_seconds
    while time.monotonic() < deadline:
        if path.is_file():
            require(
                not path.is_symlink() and path.stat().st_size <= 256 * 1024,
                "Invalid fresh OPEN evidence",
            )
            value = object_value(json.loads(path.read_text()), "fresh OPEN evidence")
            require(
                value.get("runId") == task_id and value.get("status") == expected_status,
                "Fresh OPEN native stage did not confirm " + expected_status,
            )
            return value
        time.sleep(0.25)
    raise ValidationFailure("Fresh OPEN native stage timed out; no replay or cleanup writes")


def validate_authorized_fresh_model_open(
    client: McpClient, state_root: Path, task_id: str, *, timeout_seconds: float = 60
) -> dict[str, Any]:
    """Close only the owned task document via test probe; production MCP alone reopens it."""
    evidence: dict[str, Any] = {
        "runId": task_id,
        "status": "FAIL",
        "phase": "INSPECT",
        "testChooserApproval": True,
        "scope": "CLOSED_TASK_COPY_FRESH_LOAD",
        "persistenceVerified": False,
    }
    try:
        samples = validate_stored_authoring(client, state_root)
        state = tool_call(client, "turboism.render.state", {})["state"]
        request = {
            "runId": task_id,
            "documentId": state["documentId"],
            "modelId": state["modelId"],
            "targets": [
                {
                    "kind": item["kind"],
                    "objectId": item["objectId"],
                    "sourceGuid": item["sourceGuid"],
                    "formGuid": next(
                        row["formGuid"] for row in item["rows"] if row.get("formGuid")
                    ),
                }
                for item in samples
            ],
        }
        evidence["before"] = samples
        evidence["phase"] = "CLOSE_OWNED_TASK_DOCUMENT"
        publish_atomic(state_root / "mcp-fresh-open-prepare.json", json.dumps(request))
        closed = _hooks.await_fresh_open_report(
            state_root, "mcp-fresh-open-closed.json", task_id, "CLOSED"
        )
        require(
            closed.get("noActiveDocument") is True, "Probe did not confirm an empty active document"
        )
        evidence["closed"] = closed
        empty = tool_call(client, "turboism.documents.read", {})
        require(
            empty.get("state", {}).get("activeDocument") is None
            and empty.get("state", {}).get("authoringState") is None,
            "Public document inventory still has an authoring document",
        )
        evidence["emptyInventory"] = empty
        evidence["phase"] = "READ_GRANT"
        operation = task_id + "-fresh-open"
        grant_operation = operation + "-grant"
        grant = tool_call(
            client,
            "turboism.files.request_grant",
            {
                "operationId": grant_operation,
                "purpose": "Turboism validation CMO3 FRESH OPEN " + task_id,
                "mode": "READ",
                "allowedExtensions": ["cmo3"],
            },
        )
        deadline = time.monotonic() + timeout_seconds
        while grant.get("state") == "PENDING" and time.monotonic() < deadline:
            time.sleep(0.25)
            grant = tool_call(
                client, "turboism.files.grant_status", {"operationId": grant_operation}
            )
        require(
            grant.get("state") == "GRANTED" and grant.get("grantId"), "Fresh READ grant unavailable"
        )
        evidence["phase"] = "PRODUCTION_OPEN"
        result = tool_call(
            client,
            "turboism.documents.open",
            {
                "operationId": operation,
                "grantId": grant["grantId"],
                "documentSnapshotId": empty["snapshotId"],
            },
        )
        evidence["openResult"] = result
        require(
            result.get("outcome") == "EXECUTED"
            and result.get("code") == "NATIVE_OPEN_DISPATCHED_REDISCOVER_DOCUMENTS",
            "Fresh OPEN dispatch unconfirmed; never replay",
        )
        require(
            result.get("persistenceVerified") is False and result.get("reopenVerified") is False,
            "Dispatch incorrectly claims persistence or reopened content",
        )
        require(
            tool_call(client, "turboism.documents.file_result", {"operationId": operation})
            == result,
            "Retained fresh OPEN result mismatch",
        )
        evidence["phase"] = "REDISCOVER"
        deadline = time.monotonic() + timeout_seconds
        while True:
            discovered = tool_call(client, "turboism.documents.read", {})
            active = discovered.get("state", {}).get("activeDocument")
            if (
                isinstance(active, dict)
                and active.get("kind") == "MODEL"
                and discovered["state"].get("authoringState")
            ):
                break
            require(
                time.monotonic() < deadline, "Fresh document readiness timed out; do not redispatch"
            )
            time.sleep(0.25)
        evidence["loadedInventory"] = discovered
        loaded_state = tool_call(client, "turboism.render.state", {})["state"]
        after = [
            read_stored_object(client, item["kind"], item["objectId"], loaded_state)
            for item in samples
        ]
        for before, observed in zip(samples, after, strict=False):
            require(
                before["sourceGuid"] == observed["sourceGuid"]
                and stored_rows_equal(before["rows"], observed["rows"]),
                "Production fresh OPEN changed source identity or complete stored rows",
            )
        evidence["after"] = after
        evidence["phase"] = "VERIFY_NATIVE_IDENTITY_AND_FULL_RECORDS"
        publish_atomic(state_root / "mcp-fresh-open-verify.json", json.dumps({"runId": task_id}))
        native = _hooks.await_fresh_open_report(
            state_root, "mcp-fresh-open-result.json", task_id, "PASS"
        )
        require(
            native.get("freshNativeDocument") is True
            and native.get("geometryKinds") == 3
            and native.get("bindingsEqual") is True
            and native.get("taskFileIdentityVerified") is True
            and native.get("fixtureUnchanged") is True,
            "Fresh native identity/geometry/bindings not verified",
        )
        for key in ("GeometryHashes", "BindingsHash"):
            require(
                native.get("before" + key) and native["before" + key] == native.get("after" + key),
                "Fresh OPEN complete native record hashes differ",
            )
        hashes = native.get("beforeGeometryHashes")
        require(
            isinstance(hashes, list)
            and len(hashes) == 3
            and all(isinstance(h, str) and re.fullmatch(r"[0-9a-f]{64}", h) for h in hashes)
            and isinstance(native.get("beforeBindingsHash"), str)
            and re.fullmatch(r"[0-9a-f]{64}", native["beforeBindingsHash"]),
            "Incomplete native geometry/binding hashes",
        )
        require(
            isinstance(closed.get("fixtureSha256"), str)
            and re.fullmatch(r"[0-9a-f]{64}", closed["fixtureSha256"])
            and native.get("fixtureSha256") == closed["fixtureSha256"],
            "Task fixture bytes changed",
        )
        require(
            tool_call(client, "turboism.files.grant_status", {"operationId": grant_operation}).get(
                "state"
            )
            == "CONSUMED",
            "Fresh OPEN did not consume READ grant",
        )
        evidence["nativeVerification"] = native
        evidence["firstOpenFromNoDocumentVerified"] = True
        evidence["reopenedGeometryBindingsVerified"] = True
        evidence["phase"] = "READY_VERIFIED"
        evidence["status"] = "PASS"
        return evidence
    except Exception as failure:
        evidence["failure"] = {
            "exceptionClass": failure.__class__.__name__,
            "message": sanitize(str(failure)),
        }
        raise
    finally:
        assert_no_absolute_paths(evidence)
        publish_atomic(
            state_root / "mcp-authorized-fresh-open.json", json.dumps(evidence, indent=2) + "\n"
        )


def validation_grant(
    client: McpClient,
    task_id: str,
    operation: str,
    purpose: str,
    mode: str,
    timeout_seconds: float = 60,
) -> str:
    """Handle validation grant for client, task_id, operation."""
    value = tool_call(
        client,
        "turboism.files.request_grant",
        {
            "operationId": operation,
            "purpose": "Turboism validation " + purpose + " " + task_id,
            "mode": mode,
            "allowedExtensions": ["cmo3"],
        },
    )
    deadline = time.monotonic() + timeout_seconds
    while value.get("state") == "PENDING" and time.monotonic() < deadline:
        time.sleep(0.25)
        value = tool_call(client, "turboism.files.grant_status", {"operationId": operation})
    require(
        value.get("state") == "GRANTED" and value.get("grantId"),
        "Validation file grant unavailable",
    )
    return value["grantId"]


def validation_file_dispatch(client: McpClient, tool: str, args: dict[str, Any]) -> dict[str, Any]:
    """Handle validation file dispatch for client, tool, args."""
    require(
        tool in {"turboism.documents.open", "turboism.documents.save_as"},
        "Unexpected validation file command",
    )
    try:
        result = tool_result(client, tool, args)
    except Exception:
        # Read-only reconciliation, never repeat the write or invent a new operation ID.
        result = tool_result(
            client, "turboism.documents.file_result", {"operationId": args["operationId"]}
        )
    require(
        result.get("outcome") == "EXECUTED"
        and result.get("persistenceVerified") is False
        and result.get("reopenVerified") is False,
        "File dispatch outcome unconfirmed; no retry or cleanup writes",
    )
    require(
        tool_result(client, "turboism.documents.file_result", {"operationId": args["operationId"]})
        == result,
        "File dispatch retained outcome mismatch",
    )
    return result


def validation_open_from_empty(
    client: McpClient, grant: str, operation: str, timeout_seconds: float = 60
) -> dict[str, Any]:
    """Handle validation open from empty for client, grant, operation."""
    empty = tool_call(client, "turboism.documents.read", {})
    require(
        empty.get("state", {}).get("activeDocument") is None
        and empty.get("state", {}).get("authoringState") is None,
        "Owned document was not closed",
    )
    result = _hooks.validation_file_dispatch(
        client,
        "turboism.documents.open",
        {"operationId": operation, "grantId": grant, "documentSnapshotId": empty["snapshotId"]},
    )
    require(
        result.get("code") == "NATIVE_OPEN_DISPATCHED_REDISCOVER_DOCUMENTS",
        "OPEN dispatch code mismatch",
    )
    deadline = time.monotonic() + timeout_seconds
    while True:
        inventory = tool_call(client, "turboism.documents.read", {})
        active = inventory.get("state", {}).get("activeDocument")
        if (
            isinstance(active, dict)
            and active.get("kind") == "MODEL"
            and inventory["state"].get("authoringState")
        ):
            return {"emptyInventory": empty, "result": result, "loadedInventory": inventory}
        require(time.monotonic() < deadline, "Model readiness timed out; never repeat OPEN")
        time.sleep(0.25)


def persistence_request(
    task_id: str, state: dict[str, Any], samples: list[dict[str, Any]]
) -> dict[str, Any]:
    """Handle persistence request for task_id, state, samples."""
    return {
        "runId": task_id,
        "documentId": state["documentId"],
        "modelId": state["modelId"],
        "targets": [
            {
                "kind": item["kind"],
                "objectId": item["objectId"],
                "sourceGuid": item["sourceGuid"],
                "formGuid": next(row["formGuid"] for row in item["rows"] if row.get("formGuid")),
            }
            for item in samples
        ],
    }


def _verify_saved_document_reopen_and_restore(
    client: McpClient,
    state_root: Path,
    task_id: str,
    original: list[dict[str, Any]],
    baseline: dict[str, Any],
    modified: list[dict[str, Any]],
    expected: list[dict[str, Any]],
    poses: Any,
    initialize_binding: bool,
    evidence: dict[str, Any],
    state: Any,
    reread: Any,
    equal: Any,
) -> None:
    """Execute SAVE_AS, close, reopen, verify native/pixel persistence, and restore the original document."""
    evidence["phase"] = "WRITE_GRANT_SAVE_AS"
    save_operation = task_id + "-production-save-as"
    save_grant_op = save_operation + "-grant"
    grant = _hooks.validation_grant(client, task_id, save_grant_op, "SAVE AS", "WRITE")
    # Chooser interaction may change state; only a fresh complete binding may authorize SAVE_AS.
    modified = reread(modified)
    equal(modified, expected, "Geometry changed during SAVE_AS authorization")
    save = _hooks.validation_file_dispatch(
        client,
        "turboism.documents.save_as",
        {
            "operationId": save_operation,
            "grantId": grant,
            "expectedState": modified[0]["state"],
            "overwritePolicy": "REJECT_EXISTING",
        },
    )
    evidence["saveResult"] = save
    require(
        tool_call(client, "turboism.files.grant_status", {"operationId": save_grant_op}).get(
            "state"
        )
        == "CONSUMED",
        "SAVE_AS did not consume WRITE grant",
    )
    evidence["phase"] = "CLOSE_SAVED_DOCUMENT"
    saved_samples = reread(modified)
    equal(saved_samples, expected, "SAVE_AS changed geometry")
    publish_atomic(
        state_root / "mcp-production-save-prepare.json",
        json.dumps(persistence_request(task_id, state(), saved_samples)),
    )
    closed = _hooks.await_fresh_open_report(
        state_root, "mcp-production-save-closed.json", task_id, "CLOSED"
    )
    evidence["nativeClosed"] = closed
    evidence["phase"] = "READ_GRANT_OPEN_SAVED"
    read_op = task_id + "-production-saved-open"
    grant = _hooks.validation_grant(client, task_id, read_op + "-grant", "SAVED CMO3 OPEN", "READ")
    evidence["savedOpen"] = _hooks.validation_open_from_empty(client, grant, read_op)
    loaded = reread(saved_samples)
    equal(loaded, expected, "Saved file did not retain modified complete geometry")
    evidence["loaded"] = loaded
    publish_atomic(state_root / "mcp-production-save-verify.json", json.dumps({"runId": task_id}))
    native = _hooks.await_fresh_open_report(
        state_root, "mcp-production-save-result.json", task_id, "PASS"
    )
    require(
        native.get("freshNativeDocument") is True
        and native.get("bindingsEqual") is True
        and native.get("taskFileIdentityVerified") is True
        and native.get("geometryKinds") == 3,
        "Saved file native identity or complete records not verified",
    )
    for key in ("GeometryHashes", "BindingsHash"):
        require(
            native.get("before" + key) and native["before" + key] == native.get("after" + key),
            "Saved file complete native records differ",
        )
    if initialize_binding:
        require(
            native["beforeBindingsHash"] != baseline["bindingsHash"],
            "Binding modification was not exercised",
        )
    else:
        require(
            native["beforeBindingsHash"] == baseline["bindingsHash"],
            "Existing head bindings changed before save",
        )
    require(
        native.get("savedFileSha256") == closed.get("savedFileSha256")
        and isinstance(native.get("savedFileSha256"), str)
        and re.fullmatch(r"[0-9a-f]{64}", native["savedFileSha256"]),
        "Saved file hash unverified",
    )
    evidence["nativeSavedVerification"] = native
    evidence["phase"] = "RENDER_RELOADED"
    evidence["renderReloaded"] = validate_ordinary_pose_capture(
        client, state_root, task_id + "-save-reloaded", poses
    )
    require(
        [x["sha256"] for x in evidence["renderModified"]["frames"]]
        == [x["sha256"] for x in evidence["renderReloaded"]["frames"]],
        "Saved/reloaded pose pixels differ",
    )
    evidence["phase"] = "RESTORE_ORIGINAL_DOCUMENT"
    publish_atomic(
        state_root / "mcp-production-save-restore-close.json", json.dumps({"runId": task_id})
    )
    evidence["restoreClosed"] = _hooks.await_fresh_open_report(
        state_root, "mcp-production-save-restore-closed.json", task_id, "RESTORE_CLOSED"
    )
    restore_op = task_id + "-production-restore"
    grant = _hooks.validation_grant(
        client, task_id, restore_op + "-grant", "ORIGINAL CMO3 RESTORE", "READ"
    )
    evidence["originalOpen"] = _hooks.validation_open_from_empty(client, grant, restore_op)
    equal(reread(original), original, "Original task geometry not restored")
    publish_atomic(
        state_root / "mcp-production-save-restore-verify.json", json.dumps({"runId": task_id})
    )
    restored = _hooks.await_fresh_open_report(
        state_root, "mcp-production-save-restore-result.json", task_id, "PASS"
    )
    require(
        restored.get("originalRestored") is True
        and restored.get("fixtureSha256") == baseline.get("fixtureSha256")
        and restored.get("restoredGeometryHashes") == baseline.get("geometryHashes")
        and restored.get("restoredBindingsHash") == baseline.get("bindingsHash")
        and restored.get("savedFileSha256") == native.get("savedFileSha256"),
        "Original/native/file restoration not proven",
    )
    evidence["restoration"] = restored


def validate_production_save_open(
    client: McpClient,
    state_root: Path,
    task_id: str,
    *,
    samples=None,
    planner=None,
    initialize_binding=True,
) -> dict[str, Any]:
    """Validate production SAVE_AS, close, reopen, native/pixel persistence, and document restore."""
    evidence: dict[str, Any] = {
        "runId": task_id,
        "status": "FAIL",
        "phase": "BASELINE",
        "scope": "PRODUCTION_GRANT_SAVE_AS_CLOSE_GRANT_OPEN_RESTORE",
        "testChooserApproval": True,
    }

    def state():
        """Handle state."""
        return tool_call(client, "turboism.render.state", {})["state"]

    def reread(target_samples):
        """Handle reread for target_samples."""
        current = state()
        return [
            read_stored_object(client, x["kind"], x["objectId"], current) for x in target_samples
        ]

    def equal(actual, expected, message):
        """Handle equal for actual, expected, message."""
        require(
            len(actual) == len(expected)
            and all(
                a["sourceGuid"] == b["sourceGuid"] and stored_rows_equal(a["rows"], b["rows"])
                for a, b in zip(actual, expected, strict=False)
            ),
            message,
        )

    planner = ordinary_edit if planner is None else planner
    try:
        original = validate_stored_authoring(client, state_root) if samples is None else samples
        require(
            [x["kind"] for x in original] == ["art_mesh", "warp_deformer", "rotation_deformer"],
            "Unexpected persistence target order",
        )
        evidence["original"] = original
        publish_atomic(
            state_root / "mcp-production-save-baseline.json",
            json.dumps(persistence_request(task_id, state(), original)),
        )
        baseline = _hooks.await_fresh_open_report(
            state_root, "mcp-production-save-baseline-result.json", task_id, "BASELINE"
        )
        evidence["nativeBaseline"] = baseline
        rotation = next(x for x in original if x["kind"] == "rotation_deformer")
        if initialize_binding:
            require(
                not any(r.get("kind") == "axis" for r in rotation["rows"]),
                "Persistence fixture Rotation must start unbound",
            )
            axis = next(
                r
                for x in original
                for r in x["rows"]
                if r.get("kind") == "axis" and r["minimum"] < r["defaultValue"] < r["maximum"]
            )
            evidence["phase"] = "INITIALIZE_BINDING"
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
            initialized = tool_call(
                client,
                "turboism.authoring.bindings.initialize",
                {
                    "documentId": rotation["state"]["documentId"],
                    "modelId": rotation["state"]["modelId"],
                    "operationId": task_id + "-production-save-bind",
                    "planId": plan["planId"],
                    "target": {
                        "objectId": rotation["objectId"],
                        "kind": rotation["kind"],
                        "sourceGuid": rotation["sourceGuid"],
                        "axes": plan["axes"],
                    },
                },
            )
            require(
                initialized.get("outcome") == "APPLIED",
                "Persistence binding initialization unconfirmed",
            )
            evidence["initialization"] = initialized
        else:
            require(
                any(r.get("kind") == "axis" for r in rotation["rows"])
                and any(r.get("snapshotEligible") is True for r in rotation["rows"]),
                "Prebound persistence requires existing eligible Rotation forms",
            )
            evidence["initialization"] = "NOT_NEEDED_EXISTING_BINDINGS_PRESERVED"
        prepared = reread(original)
        edits = [planner(item) for item in prepared]
        poses = ordinary_poses(prepared, [target for target, _ in edits])
        evidence["phase"] = "RENDER_BEFORE"
        evidence["renderBefore"] = validate_ordinary_pose_capture(
            client, state_root, task_id + "-save-before", poses
        )
        prepared = reread(prepared)
        edits = [planner(item) for item in prepared]
        request = {
            "documentId": prepared[0]["state"]["documentId"],
            "modelId": prepared[0]["state"]["modelId"],
            "operationId": task_id + "-production-save-geometry",
            "targets": [x for x, _ in edits],
        }
        evidence["phase"] = "WRITE_GEOMETRY"
        tool_call(client, "turboism.authoring.keyforms.preview", request)
        write = tool_call(client, "turboism.authoring.keyforms.write", request)
        evidence["write"] = write
        require(
            write.get("outcome") == "APPLIED"
            and all(x.get("readbackVerified") is True for x in write["targets"]),
            "Production persistence geometry write unconfirmed",
        )
        modified = reread(prepared)
        expected = [
            {**sample, "rows": rows} for sample, (_, rows) in zip(prepared, edits, strict=False)
        ]
        equal(modified, expected, "Geometry differs from planned complete rows")
        require(
            all(
                not stored_rows_equal(a["rows"], b["rows"])
                for a, b in zip(modified, prepared, strict=False)
            ),
            "Every primitive must contain an actual geometry edit",
        )
        evidence["modified"] = modified
        evidence["phase"] = "RENDER_MODIFIED"
        evidence["renderModified"] = validate_ordinary_pose_capture(
            client, state_root, task_id + "-save-modified", poses
        )
        require(
            any(
                a["sha256"] != b["sha256"]
                for a, b in zip(
                    evidence["renderBefore"]["frames"],
                    evidence["renderModified"]["frames"],
                    strict=False,
                )
            ),
            "Modified geometry has no rendered difference",
        )
        modified = reread(modified)
        _verify_saved_document_reopen_and_restore(
            client,
            state_root,
            task_id,
            original,
            baseline,
            modified,
            expected,
            poses,
            initialize_binding,
            evidence,
            state,
            reread,
            equal,
        )
        evidence["phase"] = "RESTORED"
        evidence["geometryBindingsPersistenceVerified"] = True
        evidence["posePixelsPersistenceVerified"] = True
        evidence["status"] = "PASS"
        return evidence
    except Exception as failure:
        evidence["failure"] = {
            "exceptionClass": failure.__class__.__name__,
            "message": sanitize(str(failure)),
        }
        raise
    finally:
        # File dispatch may change document/model/history bindings or have an unknown outcome.
        # Never undo against old receipts, close another document, or replay SAVE_AS/OPEN here.
        assert_no_absolute_paths(evidence)
        publish_atomic(
            state_root / "mcp-production-save-open.json", json.dumps(evidence, indent=2) + "\n"
        )
