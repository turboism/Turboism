"""Read-only inventory, head-candidate selection, history guards, and capability ledger checks."""

from __future__ import annotations

import hashlib
import json
import math
from typing import Any

from mcp_host_validation import client_hooks as _hooks
from mcp_host_validation.client_hooks import (
    read_stored_object,
    resource_json,
    tool_call,
    tool_result,
)
from mcp_host_validation.transport import (
    ALL_REVIEWED_VERSIONS,
    EXPECTED_TOOLS,
    McpClient,
    ValidationFailure,
    array_value,
    assert_no_absolute_paths,
    finite_number,
    integer_value,
    object_value,
    publish_atomic,
    require,
    sanitize,
    text_value,
)


def capture_read_only_inventory(client, state_root, expected_state):
    """Private semantic inputs, with bounded, repeated reads; no inferred labels or GUIDs."""
    uris = (
        "turboism://active/model/hierarchy",
        "turboism://active/model/parameters",
        "turboism://active/model/parameter-bindings",
    )
    before = tool_call(client, "turboism.render.state", {})
    require(before.get("state") == expected_state, "Inventory started with stale render state")
    resources = {uri: resource_json(client, uri) for uri in uris}
    encoded = json.dumps(
        resources, ensure_ascii=False, sort_keys=True, separators=(",", ":")
    ).encode()
    require(len(encoded) <= 4 * 1024 * 1024, "Inventory byte budget exceeded")
    assert_no_absolute_paths(resources)
    hierarchy = resources[uris[0]]
    require(hierarchy.get("availability") == "AVAILABLE", "Inventory hierarchy unavailable")
    pending = [object_value(hierarchy.get("root"), "inventory root")]
    counts = {}
    node_count = 0
    while pending:
        node = object_value(pending.pop(), "inventory node")
        node_count += 1
        require(node_count <= 100000, "Inventory hierarchy node budget exceeded")
        kind = text_value(node.get("kind"), "inventory node kind")
        counts[kind] = counts.get(kind, 0) + 1
        pending.extend(array_value(node.get("children"), "inventory node children"))
    parameters = array_value(resources[uris[1]].get("parameters"), "inventory parameters")
    bindings = array_value(
        resources[uris[2]].get("parameterBindings"), "inventory parameter bindings"
    )
    require(
        len(parameters) <= 10000 and len(bindings) <= 10000, "Inventory parameter budget exceeded"
    )
    require(
        resources == {uri: resource_json(client, uri) for uri in uris},
        "Inventory resources changed between reads",
    )
    require(
        before == tool_call(client, "turboism.render.state", {}), "Inventory changed state or pose"
    )
    summary = {
        "status": "PASS",
        "state": expected_state,
        "resourceCount": len(uris),
        "nodeCount": node_count,
        "nodeKinds": counts,
        "parameterCount": len(parameters),
        "parameterBindingGroupCount": len(bindings),
        "canonicalResourcesBytes": len(encoded),
        "canonicalResourcesSha256": hashlib.sha256(encoded).hexdigest(),
        "semanticMapping": "NOT_VERIFIED",
        "identityLimit": "Display IDs are not native GUIDs",
    }
    # Full resources remain private to the task, never part of the public audit summary.
    publish_atomic(state_root / "mcp-read-only-inventory-private.json", encoded.decode() + "\n")
    publish_atomic(
        state_root / "mcp-read-only-inventory.json", json.dumps(summary, indent=2) + "\n"
    )
    return summary


# A test-only candidate profile, never an authorization or a general semantic classifier.
HEAD_CANDIDATE_PROFILE = (
    (
        "face_rotation",
        "ROTATION_DEFORMER",
        "Face Rotation",
        "rotation_deformer",
        ("ParamAngleZ",),
        None,
    ),
    (
        "face_warp",
        "WARP_DEFORMER",
        "Face Warp",
        "warp_deformer",
        ("ParamAngleX", "ParamAngleY"),
        "face_rotation",
    ),
    (
        "face_contour",
        "ART_MESH",
        "Contour",
        "art_mesh",
        ("ParamAngleX", "ParamAngleY"),
        "face_warp",
    ),
)


def select_head_candidates(resources):
    """Handle select head candidates for resources."""
    hierarchy = resources["turboism://active/model/hierarchy"]
    require(hierarchy.get("availability") == "AVAILABLE", "Head candidate hierarchy unavailable")
    pending = [object_value(hierarchy.get("root"), "head candidate root")]
    nodes = []
    while pending:
        node = object_value(pending.pop(), "head candidate node")
        nodes.append(node)
        require(len(nodes) <= 100000, "Head candidate node budget exceeded")
        pending.extend(array_value(node.get("children"), "head candidate children"))
    parameters = array_value(
        resources["turboism://active/model/parameters"].get("parameters"), "head parameters"
    )
    groups = array_value(
        resources["turboism://active/model/parameter-bindings"].get("parameterBindings"),
        "head bindings",
    )
    selected = {}
    for role, kind, name, wire_kind, axes, parent_role in HEAD_CANDIDATE_PROFILE:
        candidates = [n for n in nodes if n.get("kind") == kind and n.get("name") == name]
        if not candidates:
            return []  # This fixture does not match the reviewed candidate profile.
        require(len(candidates) == 1, "Head candidate name is ambiguous")
        node = candidates[0]
        require(
            sum(n.get("kind") == kind and n.get("id") == node.get("id") for n in nodes) == 1,
            "Head candidate object identity is ambiguous",
        )
        if parent_role:
            require(
                node.get("parentId") == selected[parent_role]["objectId"],
                "Head candidate parent mismatch",
            )
        bindings = {}
        for group in groups:
            for binding in array_value(group.get("bindings"), "head binding group"):
                target = object_value(binding.get("target"), "head binding target")
                if target.get("type") == wire_kind and target.get("id") == node.get("id"):
                    parameter_id = text_value(group.get("parameterId"), "head binding parameter")
                    require(
                        binding.get("parameterId") == parameter_id
                        and binding.get("family") == "keyform_grid",
                        "Head candidate binding family or parameter mismatch",
                    )
                    require(
                        parameter_id not in bindings, "Head candidate duplicate parameter binding"
                    )
                    bindings[parameter_id] = [point.get("value") for point in binding["points"]]
        require(
            set(bindings) == set(axes)
            and all(sorted(v) == [-30.0, 0.0, 30.0] for v in bindings.values()),
            "Head candidate axis/key profile mismatch",
        )
        require(
            all(sum(p.get("id") == axis for p in parameters) == 1 for axis in axes),
            "Head candidate parameter display identity is ambiguous",
        )
        selected[role] = {
            "role": role,
            "kind": wire_kind,
            "objectId": text_value(node.get("id"), "head object ID"),
            "parameterIds": list(axes),
        }
    return list(selected.values())


def summarize_head_candidate(candidate, snapshot):
    """Handle summarize head candidate for candidate, snapshot."""
    rows = snapshot["rows"]
    axes = [r for r in rows if r.get("kind") == "axis"]
    require(
        len(axes) == len(candidate["parameterIds"])
        and {a["parameterId"] for a in axes} == set(candidate["parameterIds"]),
        "Head stored axes differ from inspected bindings",
    )
    by_guid = {a["parameterGuid"]: a for a in axes}
    require(
        len(by_guid) == len(axes) and all(sorted(a["keys"]) == [-30.0, 0.0, 30.0] for a in axes),
        "Head stored native axes are ambiguous or have unexpected keys",
    )
    cells = [r for r in rows if r.get("kind") == "cell"]
    form_kind = {
        "art_mesh": "mesh_form",
        "warp_deformer": "warp_form",
        "rotation_deformer": "rotation_form",
    }[candidate["kind"]]
    forms = [r["formGuid"] for r in rows if r.get("kind") == form_kind]
    require(len(forms) == len(set(forms)), "Head stored form identity is ambiguous")
    tuples = set()
    for cell in cells:
        coordinates = cell["coordinates"]
        require(
            len(coordinates) == len(axes)
            and {c["parameterGuid"] for c in coordinates} == set(by_guid),
            "Head stored cell has an incomplete tuple",
        )
        require(
            all(c["value"] in by_guid[c["parameterGuid"]]["keys"] for c in coordinates),
            "Head stored cell has an unknown axis key",
        )
        value_tuple = tuple(sorted((c["parameterGuid"], c["value"]) for c in coordinates))
        require(
            value_tuple not in tuples and cell["formGuid"] in forms,
            "Head stored cell duplicates or references an unknown form",
        )
        tuples.add(value_tuple)
    require(len(cells) == 3 ** len(axes), "Head stored cell grid is incomplete")
    eligibility = [r for r in rows if r.get("kind") == "ordinary_write_eligibility"]
    require(
        len(eligibility) == len(forms) and {r["formGuid"] for r in eligibility} == set(forms),
        "Head form eligibility is incomplete",
    )
    return {
        **candidate,
        **{k: snapshot[k] for k in ("sourceGuid", "rowCount", "rowsSha256")},
        "axes": [{k: a[k] for k in ("parameterId", "parameterGuid", "keys")} for a in axes],
        "cellCount": len(cells),
        "formCount": len(forms),
        "eligibleFormCount": sum(r.get("snapshotEligible") is True for r in eligibility),
        "hostWriteAdmission": "UNPROVEN",
        "semanticMapping": "CANDIDATE_ONLY",
    }


def capture_head_candidate_authoring(client, state_root, expected_state):
    """Handle capture head candidate authoring for client, state_root, expected_state."""
    resources = json.loads(
        (state_root / "mcp-read-only-inventory-private.json").read_text(encoding="utf-8")
    )
    candidates = _hooks.select_head_candidates(resources)
    if not candidates:
        summary = {
            "status": "UNAVAILABLE",
            "reason": "CANDIDATE_PROFILE_NOT_MATCHED",
            "objects": [],
        }
    else:
        before = tool_call(client, "turboism.render.state", {})
        require(before.get("state") == expected_state, "Head candidates started with stale state")
        snapshots = [
            read_stored_object(client, c["kind"], c["objectId"], expected_state) for c in candidates
        ]
        objects = [
            _hooks.summarize_head_candidate(c, s)
            for c, s in zip(candidates, snapshots, strict=False)
        ]
        require(
            before == tool_call(client, "turboism.render.state", {}),
            "Head candidate reads changed state or pose",
        )
        # The ordinary inventory resources are not immutable server snapshots; check them again.
        require(
            resources == {uri: resource_json(client, uri) for uri in resources},
            "Head candidate inventory changed",
        )
        summary = {
            "status": "READ_VERIFIED_CANDIDATE_ONLY",
            "state": expected_state,
            "objects": objects,
            "profile": "Hiyori PRO t11 names, hierarchy and ordinary bindings; not a general classifier",
        }
        publish_atomic(
            state_root / "mcp-head-candidate-authoring-private.json",
            json.dumps(snapshots, indent=2) + "\n",
        )
    publish_atomic(state_root / "mcp-head-candidates.json", json.dumps(summary, indent=2) + "\n")
    return summary


def finish_read_only_inspection(client, state_root, task_id, before, authoring, render):
    """Handle finish read only inspection for client, state_root, task_id."""
    require_history_unchanged(
        before, _hooks.history_snapshot(client), "Read-only inspection changed history"
    )
    summary = {
        "runId": task_id,
        "mode": "READ_ONLY_INSPECTION",
        "status": "PASS",
        "modelMutation": "NONE",
        "historyUnchanged": True,
        "renderStatePreserved": True,
        "nativeRenderSha256": render["sha256"],
        "state": render["state"],
        "objects": [
            {key: row[key] for key in ("kind", "objectId", "sourceGuid", "rowCount", "rowsSha256")}
            for row in authoring
        ],
    }
    assert_no_absolute_paths(summary)
    publish_atomic(
        state_root / "mcp-read-only-inspection.json", json.dumps(summary, indent=2) + "\n"
    )
    return summary


def choose_glue_intensity_mutation(
    glues: list[Any],
) -> tuple[str, float, float]:
    """Returns one bounded mutation, preferring a Glue with two distinct endpoints."""
    candidates = [object_value(item, "glue") for item in glues]
    for require_distinct_endpoints in (True, False):
        for glue in candidates:
            first = glue.get("drawableAId")
            second = glue.get("drawableBId")
            if require_distinct_endpoints and (not isinstance(first, str) or first == second):
                continue
            glue_id = text_value(glue.get("id"), "glue.id")
            original = finite_number(glue.get("intensity"), "glue.intensity")
            require(0.0 <= original <= 1.0, "Glue intensity is outside [0,1]")
            candidate = original + 0.1 if original <= 0.9 else original - 0.1
            candidate = max(0.0, min(1.0, candidate))
            if not math.isclose(candidate, original, rel_tol=0.0, abs_tol=1.0e-6):
                return glue_id, original, candidate
    raise ValidationFailure("no reversible Glue intensity mutation candidate is available")


def history_guard_arguments(
    snapshot: dict[str, Any],
    *,
    undo: bool,
    steps: int = 1,
) -> dict[str, Any]:
    """Builds stale-safe history arguments for the top Undo or next Redo entry."""
    require(steps > 0, "history steps must be positive")
    generation = integer_value(snapshot.get("generation"), "history.generation")
    revision = integer_value(snapshot.get("revision"), "history.revision")
    position = integer_value(snapshot.get("position"), "history.position")
    entries = array_value(snapshot.get("entries"), "history.entries")
    guarded_index = position - 1 if undo else position
    require(0 <= guarded_index < len(entries), "guarded history entry is unavailable")
    entry = object_value(entries[guarded_index], "history entry")
    entry_id = text_value(entry.get("entryId"), "history entryId")
    arguments: dict[str, Any] = {
        "expectedGeneration": generation,
        "expectedRevision": revision,
        "steps": steps,
        "expectedTopEntryId": entry_id,
    }
    transaction_id = entry.get("transactionId")
    if transaction_id is not None:
        arguments["expectedTransactionId"] = text_value(
            transaction_id,
            "history transactionId",
        )
    return arguments


def history_snapshot(client: McpClient) -> dict[str, Any]:
    """Handle history snapshot for client."""
    result = tool_call(client, "turboism.history.read", {})
    snapshot = object_value(result.get("snapshot"), "history snapshot")
    require(snapshot.get("availability") == "AVAILABLE", "native history is unavailable")
    entries = array_value(snapshot.get("entries"), "history.entries")
    for expected_index, item in enumerate(entries):
        entry = object_value(item, f"history.entries[{expected_index}]")
        require(
            integer_value(entry.get("index"), "history entry index") == expected_index,
            "history entry indexes are not contiguous",
        )
        text_value(entry.get("entryId"), "history entryId")
        transaction_id = entry.get("transactionId")
        if transaction_id is not None:
            text_value(transaction_id, "history transactionId")
    return snapshot


def history_identity(snapshot: dict[str, Any]) -> tuple[Any, ...]:
    """Handle history identity for snapshot."""
    entries = []
    for item in array_value(snapshot.get("entries"), "history.entries"):
        entry = object_value(item, "history entry")
        entries.append(
            (
                entry.get("entryId"),
                entry.get("transactionId"),
                entry.get("label"),
                entry.get("significant"),
            )
        )
    return (
        snapshot.get("availability"),
        integer_value(snapshot.get("generation"), "history.generation"),
        integer_value(snapshot.get("revision"), "history.revision"),
        integer_value(snapshot.get("position"), "history.position"),
        tuple(entries),
    )


def require_history_unchanged(
    expected: dict[str, Any],
    actual: dict[str, Any],
    label: str,
) -> None:
    """Require history unchanged."""
    require(history_identity(expected) == history_identity(actual), label)


def glue_get_result(client: McpClient, glue_id: str) -> dict[str, Any]:
    """Handle glue get result for client, glue_id."""
    result = tool_call(
        client,
        "turboism.glues.read",
        {
            "operation": "get",
            "id": glue_id,
        },
    )
    require(result.get("availability") == "AVAILABLE", "Glue provider is unavailable")
    object_value(result.get("stateToken"), "Glue state token")
    object_value(result.get("result"), "Glue projection")
    return result


def optional_glue_get_result(
    client: McpClient,
    glue_id: str,
) -> dict[str, Any] | None:
    """Handle optional glue get result for client, glue_id."""
    result = tool_result(
        client,
        "turboism.glues.read",
        {
            "operation": "get",
            "id": glue_id,
        },
    )
    if result.get("ok") is True:
        return result
    error = object_value(result.get("error"), "Glue read error")
    if error.get("code") == "GLUE_NOT_FOUND":
        return None
    raise ValidationFailure("Glue lookup failed unexpectedly: " + sanitize(str(error.get("code"))))


def validate_capability_ledger(client: McpClient) -> tuple[int, int]:
    """Validate capability ledger."""
    result = tool_call(client, "turboism.capabilities.read", {})
    operations = {
        text_value(
            object_value(item, "capability operation").get("name"), "operation.name"
        ): object_value(item, "capability operation")
        for item in array_value(result.get("operations"), "capability operations")
    }
    require(set(operations) == EXPECTED_TOOLS, "capability operation catalog mismatch")
    require("turboism.history.move" not in operations, "legacy history.move remains public")
    for name, effect in (
        ("turboism.history.read", "READ"),
        ("turboism.history.undo", "HISTORY_CONTROL"),
        ("turboism.history.redo", "HISTORY_CONTROL"),
    ):
        operation = operations[name]
        require(operation.get("effect") == effect, f"{name} effect mismatch")
        require(operation.get("affinity") == "UI_THREAD", f"{name} is not UI-thread bound")
        require(
            operation.get("transactionEligible") is False,
            f"{name} must not be transaction eligible",
        )
        require(
            array_value(operation.get("supportedVersions"), "history versions")
            == ALL_REVIEWED_VERSIONS,
            f"{name} exact-version set mismatch",
        )

    glue_write = operations["turboism.glues.write"]
    require(glue_write.get("effect") == "UNDOABLE_WRITE", "Glue write effect is not undoable")
    require(glue_write.get("affinity") == "UI_THREAD", "Glue write affinity is not UI_THREAD")
    require(glue_write.get("transactionEligible") is True, "Glue write is not transaction eligible")
    supported = array_value(glue_write.get("supportedVersions"), "Glue supported versions")
    require(supported == ALL_REVIEWED_VERSIONS, "Glue provider versions are not exact or complete")
    write_operations = {
        text_value(
            object_value(item, "Glue operation").get("operation"), "Glue operation name"
        ): object_value(item, "Glue operation")
        for item in array_value(glue_write.get("operations"), "Glue operation availability")
    }
    require(
        set(write_operations)
        == {
            "set_name",
            "set_id",
            "set_intensity",
            "set_drawable_a",
            "set_drawable_b",
            "create",
            "delete",
        },
        "Glue operation availability ledger is incomplete",
    )
    for name in (
        "set_name",
        "set_id",
        "set_intensity",
        "set_drawable_a",
        "set_drawable_b",
    ):
        operation = write_operations[name]
        require(
            operation.get("availability") == "AVAILABLE", f"Glue operation {name} is not available"
        )
        require(
            operation.get("effect") == "UNDOABLE_WRITE",
            f"Glue operation {name} has the wrong effect",
        )
        require(
            operation.get("transactionEligible") is True,
            f"Glue operation {name} is not transaction eligible",
        )
        require(
            operation.get("undoVerification")
            in {
                "RUNTIME_VERIFIED",
                "EXACT_HOST_VERIFIED",
            },
            f"Glue operation {name} has no Undo verification",
        )
        require(
            array_value(operation.get("supportedVersions"), "operation versions") == supported,
            f"Glue operation {name} version set differs from the provider",
        )
    for name in ("create", "delete"):
        operation = write_operations[name]
        require(
            operation.get("availability") == "RUNTIME_UNAVAILABLE",
            f"Glue operation {name} must be explicitly unavailable",
        )
        require(
            operation.get("transactionEligible") is False,
            f"Unavailable Glue operation {name} is transaction eligible",
        )
        require(
            "verified Editor provider" in text_value(operation.get("reason"), "reason"),
            f"Glue operation {name} has no provider-gap reason",
        )

    coverage = object_value(result.get("coverage"), "SDK coverage ledger")
    require(
        integer_value(coverage.get("schemaVersion"), "coverage.schemaVersion") == 1,
        "SDK coverage schema version mismatch",
    )
    tracked = array_value(coverage.get("trackedOwners"), "coverage trackedOwners")
    require(
        "dev.turboism.sdk.cubism.model.Glue" in tracked, "Glue SDK owner is absent from coverage"
    )
    entries = array_value(coverage.get("entries"), "coverage entries")
    exceptions = array_value(
        coverage.get("temporaryPublicExceptions"),
        "coverage temporary exceptions",
    )
    exception_names = {
        text_value(object_value(item, "temporary exception").get("endpoint"), "endpoint")
        for item in exceptions
    }
    require(
        exception_names
        == {
            "turboism.model_objects.apply",
            "turboism.parameters.apply",
            "turboism.parameter_bindings.apply",
        },
        "temporary apply exception set is unexpected",
    )
    return len(entries), len(exceptions)


def alternate_intensity(original: float, delta: float) -> float:
    """Handle alternate intensity for original, delta."""
    candidate = original + delta if original + delta <= 1.0 else original - delta
    candidate = max(0.0, min(1.0, candidate))
    require(
        not math.isclose(candidate, original, rel_tol=0.0, abs_tol=1.0e-6),
        "could not choose a different Glue intensity",
    )
    return candidate


def choose_temporary_glue_id(client: McpClient, task_id: str) -> str:
    """Handle choose temporary glue id for client, task_id."""
    digest = hashlib.sha256(task_id.encode("utf-8")).hexdigest()[:12]
    for sequence in range(100):
        candidate = f"McpGlueProbe{digest}{sequence:02d}"
        if optional_glue_get_result(client, candidate) is None:
            return candidate
    raise ValidationFailure("could not allocate a task-unique Glue ID")


def transaction_ref(step: str, pointer: str) -> dict[str, Any]:
    """Handle transaction ref for step, pointer."""
    return {"$ref": {"step": step, "pointer": pointer}}


def require_glue_state(
    client: McpClient,
    glue_id: str,
    *,
    name: str,
    intensity: float,
    drawable_a: str,
    drawable_b: str,
) -> dict[str, Any]:
    """Require glue state."""
    result = glue_get_result(client, glue_id)
    glue = object_value(result.get("result"), "Glue projection")
    require(glue.get("id") == glue_id, "Glue ID readback mismatch")
    require(glue.get("name") == name, "Glue name readback mismatch")
    require(
        math.isclose(
            finite_number(glue.get("intensity"), "Glue intensity"),
            intensity,
            rel_tol=0.0,
            abs_tol=1.0e-5,
        ),
        "Glue intensity readback mismatch",
    )
    require(glue.get("drawableAId") == drawable_a, "Glue drawable A readback mismatch")
    require(glue.get("drawableBId") == drawable_b, "Glue drawable B readback mismatch")
    return result


def restore_glue_direct(
    client: McpClient,
    original_id: str,
    temporary_id: str,
    original_name: str,
    original_intensity: float,
    original_drawable_a: str,
    original_drawable_b: str,
) -> None:
    """Handle restore glue direct for client, original_id, temporary_id."""
    current = optional_glue_get_result(client, original_id)
    current_id = original_id
    if current is None:
        current = optional_glue_get_result(client, temporary_id)
        current_id = temporary_id
    require(current is not None, "Glue cleanup cannot locate the original or temporary ID")
    assert current is not None

    projection = object_value(current.get("result"), "Glue cleanup projection")
    repairs: list[tuple[str, str, Any]] = []
    if projection.get("name") != original_name:
        repairs.append(("set_name", "name", original_name))
    if not math.isclose(
        finite_number(projection.get("intensity"), "Glue cleanup intensity"),
        original_intensity,
        rel_tol=0.0,
        abs_tol=1.0e-5,
    ):
        repairs.append(("set_intensity", "intensity", original_intensity))
    if projection.get("drawableAId") != original_drawable_a:
        repairs.append(("set_drawable_a", "drawableId", original_drawable_a))
    if projection.get("drawableBId") != original_drawable_b:
        repairs.append(("set_drawable_b", "drawableId", original_drawable_b))
    for operation, field, value in repairs:
        tool_call(
            client,
            "turboism.glues.write",
            {
                "operation": operation,
                "id": current_id,
                field: value,
            },
        )
    if current_id != original_id:
        tool_call(
            client,
            "turboism.glues.write",
            {
                "operation": "set_id",
                "id": current_id,
                "newId": original_id,
            },
        )
    require_glue_state(
        client,
        original_id,
        name=original_name,
        intensity=original_intensity,
        drawable_a=original_drawable_a,
        drawable_b=original_drawable_b,
    )
