"""Stored authoring object verification, ordinary/head edits, and pose capture checks."""

from __future__ import annotations

import base64
import hashlib
import json
import math
import struct
import time
import urllib.error
from pathlib import Path
from typing import Any

from mcp_host_validation import client_hooks as _hooks
from mcp_host_validation.client_hooks import (
    history_guard_arguments,
    history_snapshot,
    resource_json,
    tool_call,
    tool_result,
)
from mcp_host_validation.transport import (
    McpClient,
    ValidationFailure,
    array_value,
    finite_number,
    object_value,
    publish_atomic,
    require,
    sanitize,
    text_value,
)


def read_stored_object(
    client: McpClient, kind: str, object_id: str, state: dict[str, Any]
) -> dict[str, Any]:
    """Read stored object."""
    domain = {"art_mesh": "meshes", "warp_deformer": "warps", "rotation_deformer": "rotations"}[
        kind
    ]
    tool = f"turboism.authoring.{domain}.read"
    arguments = {
        "documentId": state["documentId"],
        "modelId": state["modelId"],
        "objectId": object_id,
        "limit": 128,
    }
    first = tool_call(client, tool, arguments)
    snapshot = text_value(first.get("snapshotId"), "authoring snapshot ID")
    rows: list[Any] = []
    page = first
    for _ in range(1000):
        require(
            page.get("kind") == kind and page.get("objectId") == arguments["objectId"],
            "authoring target changed between pages",
        )
        require(
            page.get("snapshotId") == snapshot
            and page.get("sourceGuid") == first.get("sourceGuid")
            and page.get("state") == first.get("state")
            and page.get("totalRows") == first.get("totalRows"),
            "authoring pages do not belong to one snapshot",
        )
        require(page.get("offset") == len(rows), "authoring page offset mismatch")
        rows.extend(array_value(page.get("rows"), "authoring rows"))
        require(len(rows) <= 100000, "authoring row budget exceeded")
        next_offset = page.get("nextOffset")
        if next_offset is None:
            break
        require(next_offset == len(rows) and bool(page["rows"]), "authoring cursor did not advance")
        page = tool_call(client, tool, {**arguments, "snapshotId": snapshot, "offset": next_offset})
    else:
        raise ValidationFailure("authoring page budget exceeded")
    require(len(rows) == first.get("totalRows"), "authoring snapshot incomplete")
    binding = object_value(first.get("state"), "authoring binding")
    require(
        all(
            binding.get(key) == state[key]
            for key in ("documentId", "modelId", "historyGeneration", "historyRevision")
        ),
        "authoring state mismatch",
    )
    repeat = tool_call(client, tool, {**arguments, "snapshotId": snapshot})
    require(repeat == first, "immutable authoring page changed when reread")
    encoded = json.dumps(rows, sort_keys=True, separators=(",", ":")).encode()
    require(len(encoded) <= 4 * 1024 * 1024, "authoring byte budget exceeded")
    return {
        "kind": kind,
        "objectId": arguments["objectId"],
        "sourceGuid": first.get("sourceGuid"),
        "snapshotId": snapshot,
        "state": binding,
        "rowCount": len(rows),
        "rowsSha256": hashlib.sha256(encoded).hexdigest(),
        "rows": rows,
    }


def validate_stored_authoring(client: McpClient, state_root: Path) -> list[dict[str, Any]]:
    """Validate stored authoring."""
    before = tool_call(client, "turboism.render.state", {})
    state = object_value(before.get("state"), "authoring state")
    hierarchy = resource_json(client, "turboism://active/model/hierarchy")
    require(hierarchy.get("availability") == "AVAILABLE", "authoring hierarchy unavailable")
    pending = [object_value(hierarchy.get("root"), "hierarchy root")]
    objects: dict[str, list[str]] = {}
    count = 0
    kinds = {
        "ART_MESH": ("art_mesh", "meshes"),
        "WARP_DEFORMER": ("warp_deformer", "warps"),
        "ROTATION_DEFORMER": ("rotation_deformer", "rotations"),
    }
    while pending:
        node = object_value(pending.pop(), "hierarchy node")
        count += 1
        require(count <= 100000, "hierarchy exceeds client budget")
        kind = node.get("kind")
        if kind in kinds:
            objects.setdefault(kind, []).append(text_value(node.get("id"), "authoring object ID"))
        pending.extend(array_value(node.get("children"), "hierarchy children"))
    require(set(objects) == set(kinds), "fixture must contain Mesh, Warp and Rotation objects")
    evidence = []
    for kind, (wire_kind, domain) in kinds.items():
        tool = f"turboism.authoring.{domain}.read"
        attempts = []
        first = None
        arguments = {}
        for object_id in objects[kind][:32]:
            arguments = {
                "documentId": state["documentId"],
                "modelId": state["modelId"],
                "objectId": object_id,
                "limit": 128,
            }
            candidate = tool_result(client, tool, arguments)
            if candidate.get("ok") is True:
                if first is None:
                    first = candidate
                if any(
                    row.get("kind") == "ordinary_write_eligibility"
                    and row.get("snapshotEligible") is True
                    for row in array_value(candidate.get("rows"), "candidate rows")
                ):
                    first = candidate
                    break
                continue
            error = candidate.get("error")
            code = error.get("code") if isinstance(error, dict) else error
            attempts.append({"objectId": object_id, "code": code})
            require(
                code in {"INVALID_ARGUMENT", "UNAVAILABLE"}, "authoring read failed unexpectedly"
            )
        if first is None:
            (state_root / "mcp-stored-authoring-rejections.json").write_text(
                json.dumps({"kind": wire_kind, "rejectedCandidates": attempts}, indent=2) + "\n"
            )
            (state_root / "mcp-authoring-diagnostic-request").write_text("READ_ONLY\n")
            deadline = time.monotonic() + 15
            while (
                time.monotonic() < deadline
                and not (state_root / "mcp-authoring-diagnostic.json").is_file()
            ):
                time.sleep(0.1)
        require(first is not None, f"No readable {wire_kind} in bounded fixture candidates")
        assert first is not None
        # Scanning candidates may evict an earlier fallback from the bounded server cache.
        # Acquire the selected object again before consuming any pages or planning a write.
        selected = _hooks.read_stored_object(client, wire_kind, first["objectId"], state)
        selected["rejectedCandidates"] = attempts
        evidence.append(selected)
    after = tool_call(client, "turboism.render.state", {})
    require(before == after, "stored authoring read changed state or pose")
    (state_root / "mcp-stored-authoring.json").write_text(
        json.dumps(evidence, indent=2) + "\n", encoding="utf-8"
    )
    return evidence


def stored_rows_equal(actual: list[Any], expected: list[Any]) -> bool:
    """Compare SDK float32 values by bits, retaining exact integer/identity fields."""
    float_fields = {
        "x",
        "y",
        "angle",
        "originX",
        "originY",
        "scale",
        "opacity",
        "minimum",
        "maximum",
        "defaultValue",
        "value",
        "keys",
        "baseAngle",
    }

    def native(value, field=""):
        """Handle native for value, field."""
        if isinstance(value, dict):
            return {key: native(item, key) for key, item in value.items()}
        if isinstance(value, list):
            return [native(item, field) for item in value]
        if (
            field in float_fields
            and isinstance(value, (int, float))
            and not isinstance(value, bool)
        ):
            require(math.isfinite(value), "Nonfinite stored float")
            return ("float32", struct.pack("!f", value).hex())
        return value

    return native(actual) == native(expected)


def ordinary_edit(snapshot: dict[str, Any]) -> tuple[dict[str, Any], list[Any]]:
    """Build a small exact-float edit to an existing independent ordinary form only."""
    rows = snapshot["rows"]
    eligible = [
        row["formGuid"]
        for row in rows
        if row.get("kind") == "ordinary_write_eligibility" and row.get("snapshotEligible") is True
    ]
    require(bool(eligible), "No independent non-default ordinary form")
    axes = {row["parameterGuid"]: row for row in rows if row.get("kind") == "axis"}
    renderable = [
        row["formGuid"]
        for row in rows
        if row.get("kind") == "cell"
        and row.get("formGuid") in eligible
        and all(
            c["parameterGuid"] in axes
            and axes[c["parameterGuid"]]["minimum"]
            <= c["value"]
            <= axes[c["parameterGuid"]]["maximum"]
            for c in row["coordinates"]
        )
    ]
    guid = renderable[0] if renderable else eligible[0]
    cells = [row for row in rows if row.get("kind") == "cell" and row.get("formGuid") == guid]
    require(len(cells) == 1, "Ordinary target cell is not independent")
    edit = {"formGuid": guid, "coordinates": cells[0]["coordinates"]}
    expected = json.loads(json.dumps(rows))

    def delta(value, step):
        """Handle delta for value, step."""
        result = struct.unpack("!f", struct.pack("!f", value + step))[0]
        require(math.isfinite(result) and result != value, "No finite representable geometry delta")
        return result

    if snapshot["kind"] == "rotation_deformer":
        forms = [
            r for r in expected if r.get("kind") == "rotation_form" and r.get("formGuid") == guid
        ]
        require(len(forms) == 1, "Missing stored Rotation form")
        forms[0]["angle"] = delta(forms[0]["angle"], 5.0)
        edit["form"] = {
            key: forms[0][key]
            for key in ("angle", "originX", "originY", "scale", "reflectedX", "reflectedY")
        }
    else:
        points = sorted(
            [r for r in expected if r.get("kind") == "form_point" and r.get("formGuid") == guid],
            key=lambda row: row["index"],
        )
        require(
            0 < len(points) <= 4096 and [r["index"] for r in points] == list(range(len(points))),
            "Invalid or over-budget ordinary points",
        )
        points[0]["x"] = delta(points[0]["x"], 4.0)
        field = "positions" if snapshot["kind"] == "art_mesh" else "controlPoints"
        edit[field] = [{"x": row["x"], "y": row["y"]} for row in points]
    return {
        "kind": snapshot["kind"],
        "objectId": snapshot["objectId"],
        "snapshotId": snapshot["snapshotId"],
        "edits": [edit],
    }, expected


def bounded_head_edit(snapshot):
    """Test perturbation in the stored parent space; never a character-design algorithm."""
    rows = snapshot["rows"]
    axes = {r["parameterGuid"]: r for r in rows if r.get("kind") == "axis"}
    expected_ids = (
        {"ParamAngleZ"}
        if snapshot["kind"] == "rotation_deformer"
        else {"ParamAngleX", "ParamAngleY"}
    )
    require(
        len(axes) == len(expected_ids)
        and {a["parameterId"] for a in axes.values()} == expected_ids,
        "Head edit has unexpected or ambiguous axes",
    )
    positive_axis = "ParamAngleZ" if snapshot["kind"] == "rotation_deformer" else "ParamAngleX"
    cells = [
        r
        for r in rows
        if r.get("kind") == "cell"
        and len(r["coordinates"]) == len(axes)
        and {c["parameterGuid"] for c in r["coordinates"]} == set(axes)
        and all(
            c["value"] == (30 if axes[c["parameterGuid"]]["parameterId"] == positive_axis else 0)
            for c in r["coordinates"]
        )
    ]
    require(len(cells) == 1, "Head edit requires the exact positive-X or positive-Z cell")
    cell = cells[0]
    guid = cell["formGuid"]
    require(
        sum(r.get("kind") == "cell" and r.get("formGuid") == guid for r in rows) == 1,
        "Head edit rejects shared form",
    )
    eligibility = [
        r
        for r in rows
        if r.get("kind") == "ordinary_write_eligibility" and r.get("formGuid") == guid
    ]
    require(
        len(eligibility) == 1 and eligibility[0].get("snapshotEligible") is True,
        "Head edit requires an independent non-default ordinary form",
    )
    expected = json.loads(json.dumps(rows))
    edit = {"formGuid": guid, "coordinates": cell["coordinates"]}

    def float32(value):
        """Handle float32 for value."""
        require(math.isfinite(value), "Nonfinite head edit")
        try:
            return struct.unpack("!f", struct.pack("!f", value))[0]
        except (OverflowError, struct.error) as exc:
            raise ValidationFailure("Unrepresentable head edit") from exc

    if snapshot["kind"] == "rotation_deformer":
        forms = [
            r for r in expected if r.get("kind") == "rotation_form" and r.get("formGuid") == guid
        ]
        require(len(forms) == 1, "Head rotation form missing")
        old = finite_number(forms[0]["angle"], "head angle")
        changed = float32(old + 0.5)
        require(
            changed != float32(old) and abs(changed - float32(old)) <= 0.50001,
            "Head angular delta exceeds budget",
        )
        forms[0]["angle"] = changed
        edit["form"] = {
            k: forms[0][k]
            for k in ("angle", "originX", "originY", "scale", "reflectedX", "reflectedY")
        }
    else:
        points = sorted(
            [r for r in expected if r.get("kind") == "form_point" and r.get("formGuid") == guid],
            key=lambda r: r["index"],
        )
        require(
            1 < len(points) <= 4096 and [r["index"] for r in points] == list(range(len(points))),
            "Head point budget/order invalid",
        )
        xs = [finite_number(r["x"], "head local x") for r in points]
        span = max(xs) - min(xs)
        require(math.isfinite(span) and span > 0, "Head form has no finite positive local x extent")
        delta = span / 256
        for point in points:
            original = float32(point["x"])
            changed = float32(original + delta)
            require(
                math.isfinite(changed) and 0 < changed - original <= span / 128,
                "Head positional delta is not representable within budget",
            )
            point["x"] = changed
        field = "positions" if snapshot["kind"] == "art_mesh" else "controlPoints"
        edit[field] = [{"x": r["x"], "y": r["y"]} for r in points]
    return {
        "kind": snapshot["kind"],
        "objectId": snapshot["objectId"],
        "snapshotId": snapshot["snapshotId"],
        "edits": [edit],
    }, expected


def ordinary_poses(
    samples: list[dict[str, Any]], targets: list[dict[str, Any]]
) -> list[dict[str, Any]]:
    """Handle ordinary poses for samples, targets."""
    require(len(samples) == len(targets) and bool(samples), "Ordinary pose targets missing")
    poses = []
    for sample, target in zip(samples, targets, strict=False):
        axes = {row["parameterGuid"]: row for row in sample["rows"] if row.get("kind") == "axis"}
        values = []
        coordinates = target["edits"][0]["coordinates"]
        require(
            len(coordinates) == len(axes)
            and {c["parameterGuid"] for c in coordinates} == set(axes),
            "Ordinary pose must cover every native axis exactly once",
        )
        for coordinate in coordinates:
            axis = axes[coordinate["parameterGuid"]]
            require(
                axis["minimum"] <= coordinate["value"] <= axis["maximum"],
                "Stored form pose outside live range",
            )
            values.append({"parameterId": axis["parameterId"], "value": coordinate["value"]})
        require(
            values and len({v["parameterId"] for v in values}) == len(values),
            "Ambiguous ordinary pose parameter IDs",
        )
        poses.append({"label": sample["kind"], "values": values})
    return poses


HEAD_POSE_IDS = (
    "ParamAngleX",
    "ParamAngleY",
    "ParamAngleZ",
    "ParamEyeLOpen",
    "ParamEyeROpen",
    "ParamMouthOpenY",
)
HEAD_CROP = {"x": 256, "y": 0, "width": 512, "height": 384}


def head_combination_poses(parameters):
    """Handle head combination poses for parameters."""
    for parameter_id in HEAD_POSE_IDS:
        matches = [p for p in parameters if p.get("id") == parameter_id]
        require(len(matches) == 1, "Head QA requires unambiguous parameter definitions")
        p = matches[0]
        requested = (-30, 0, 30) if parameter_id.startswith("ParamAngle") else (0, 1)
        require(
            all(p["minimumValue"] <= value <= p["maximumValue"] for value in requested),
            "Head QA values exceed discovered parameter range",
        )
    poses, seen = [], set()

    def add(label, x=0, y=0, z=0, left=1, right=1, mouth=0):
        """Handle add for label, x, y."""
        values = (x, y, z, left, right, mouth)
        if values not in seen:
            seen.add(values)
            poses.append(
                {
                    "label": label,
                    "values": [
                        {"parameterId": k, "value": v}
                        for k, v in zip(HEAD_POSE_IDS, values, strict=False)
                    ],
                }
            )

    for y in (-30, 0, 30):
        for x in (-30, 0, 30):
            add(f"xy-{x}-{y}", x, y)
    for z in (-30, 30):
        for y in (-30, 30):
            for x in (-30, 30):
                add(f"xyz-{x}-{y}-{z}", x, y, z)
    for x, y, z in ((0, 0, 0), (-30, -30, -30), (30, 30, 30)):
        for eye in (0, 1):
            for mouth in (0, 1):
                add(f"expression-{x}-{y}-{z}-eye{eye}-mouth{mouth}", x, y, z, eye, eye, mouth)
    add("wink-left", left=0)
    add("wink-right", right=0)
    require(len(poses) == 28, "Head QA coverage changed; review the finite pose set")
    return poses


def validate_head_pose_suite(client, state_root, operation, poses):
    """Validate head pose suite."""
    require(len(poses) == 28, "Head QA pose budget/profile mismatch")
    initial = tool_call(client, "turboism.render.state", {})
    history = history_snapshot(client)
    frames, captures = [], set()
    summary = {
        "operationId": operation,
        "scope": "MULTIPLE_INDEPENDENT_SCANS",
        "status": "RUNNING",
        "artQuality": "NOT_AUTOMATICALLY_ACCEPTED",
        "renderWidth": 1024,
        "renderHeight": 1024,
        "crop": HEAD_CROP,
        "frames": frames,
        "parametersRestored": False,
        "historyPositionRestored": False,
    }
    try:
        for index, pose in enumerate(poses):
            scan_id = f"{operation}-q{index:02d}"
            result = _hooks.validate_ordinary_pose_capture(
                client, state_root, scan_id, [pose], width=1024, height=1024, crop=HEAD_CROP
            )
            frame = object_value(result["frames"][0], "head QA frame")
            require(
                frame["label"] == pose["label"] and frame["captureId"] not in captures,
                "Head QA frame order or capture mismatch",
            )
            require(
                all(
                    frame["state"].get(k) == initial["state"][k]
                    for k in ("documentId", "modelId", "historyGeneration")
                ),
                "Head QA frame scope changed between independent scans",
            )
            captures.add(frame["captureId"])
            frames.append({**frame, "suiteIndex": index, "scanOperationId": scan_id})
        final = tool_call(client, "turboism.render.state", {})
        require(
            final["parameters"] == initial["parameters"]
            and all(
                final["state"][k] == initial["state"][k]
                for k in ("documentId", "modelId", "historyGeneration")
            ),
            "Head QA suite failed to restore parameters or scope",
        )
        require(
            history_snapshot(client)["position"] == history["position"],
            "Head QA suite changed final history position",
        )
        summary.update(status="PASS", parametersRestored=True, historyPositionRestored=True)
        return summary
    except Exception as failure:
        summary.update(
            status="FAIL", exceptionClass=type(failure).__name__, failedSuiteIndex=len(frames)
        )
        raise
    finally:
        publish_atomic(state_root / f"{operation}-suite.json", json.dumps(summary, indent=2) + "\n")


def validate_ordinary_pose_capture(
    client: McpClient,
    state_root: Path,
    operation: str,
    poses: list[dict[str, Any]],
    *,
    width=512,
    height=512,
    crop=None,
) -> dict[str, Any]:
    """Validate ordinary pose capture."""
    initial = tool_call(client, "turboism.render.state", {})
    before = history_snapshot(client)
    metadata = None
    primary = None
    verification = {"operationId": operation, "status": "RUNNING", "scanHistoryRestored": False}
    image_files = []
    try:
        request = {
            "operationId": operation,
            "expectedState": initial["state"],
            "width": width,
            "height": height,
            "poses": poses,
            "restorePolicy": "always",
            "timeBudgetMs": 30000,
        }
        if crop is not None:
            request["crop"] = crop
        try:
            result = client.call(
                "tools/call", {"name": "turboism.render.pose_grid", "arguments": request}
            )
        except (TimeoutError, urllib.error.URLError):
            # Result lookup only. A transport timeout never authorizes replay of the scan.
            result = client.call(
                "tools/call",
                {
                    "name": "turboism.render.pose_grid.result",
                    "arguments": {"operationId": operation},
                },
            )
        deadline = time.monotonic() + 30
        metadata = object_value(result.get("structuredContent"), "pose scan metadata")
        while metadata.get("outcome") == "RUNNING" and time.monotonic() < deadline:
            time.sleep(0.1)
            result = client.call(
                "tools/call",
                {
                    "name": "turboism.render.pose_grid.result",
                    "arguments": {"operationId": operation},
                },
            )
            metadata = object_value(result.get("structuredContent"), "pose scan metadata")
        require(
            metadata.get("ok") is True
            and metadata.get("outcome") == "COMPLETED"
            and metadata.get("parametersRestored") is True,
            "Native pose scan did not complete with verified restoration",
        )
        require(
            metadata.get("operationId") == operation
            and metadata.get("initialState") == initial["state"]
            and metadata.get("initialParameters") == initial["parameters"],
            "Pose scan initial identity mismatch",
        )
        frames = array_value(metadata.get("frames"), "pose frames")
        contents = array_value(result.get("content"), "pose contents")
        require(
            len(frames) == len(poses) and len(contents) == len(poses) + 1,
            "Pose scan lost frames or typed images",
        )
        require(
            contents[0].get("type") == "text" and json.loads(contents[0]["text"]) == metadata,
            "Pose scan text differs from structured result",
        )
        baseline = {x["id"]: x["value"] for x in initial["parameters"]}
        target_ids = {value["parameterId"] for pose in poses for value in pose["values"]}
        seen_captures = set()
        for index, (pose, frame) in enumerate(zip(poses, frames, strict=False)):
            require(
                frame.get("index") == index
                and frame.get("label") == pose["label"]
                and frame.get("imageContentIndex") == index + 1,
                "Pose to image association mismatch",
            )
            require(
                frame.get("captureId") not in seen_captures
                and isinstance(frame.get("captureId"), str),
                "Pose scan reused a capture identity",
            )
            seen_captures.add(frame["captureId"])
            desired = {key: baseline[key] for key in target_ids}
            desired.update({v["parameterId"]: v["value"] for v in pose["values"]})
            actual = {x["id"]: x["value"] for x in frame["parameters"]}
            require(
                actual == desired and len(actual) == len(frame["parameters"]),
                "Frame parameters do not match requested pose",
            )
            require(
                all(
                    frame["state"].get(key) == initial["state"][key]
                    for key in ("documentId", "modelId", "historyGeneration")
                ),
                "Frame document/model/history changed",
            )
            block = contents[index + 1]
            require(
                block.get("type") == "image" and block.get("mimeType") == "image/png",
                "Pose image lost typed PNG",
            )
            encoded = text_value(block.get("data"), "pose image data")
            require(len(encoded) <= 4 * 1024 * 1024, "Pose image exceeds budget")
            pixels = base64.b64decode(encoded, validate=True)
            require(
                pixels[:16] == b"\x89PNG\r\n\x1a\n\x00\x00\x00\x0dIHDR" and len(pixels) >= 33,
                "Pose image is not PNG",
            )
            image_width, image_height = (
                (crop["width"], crop["height"]) if crop is not None else (width, height)
            )
            require(
                struct.unpack(">II", pixels[16:24]) == (image_width, image_height)
                and frame.get("width") == image_width
                and frame.get("height") == image_height,
                "Pose PNG dimensions mismatch",
            )
            if crop is not None:
                require(
                    frame.get("crop") == crop
                    and frame.get("renderWidth") == width
                    and frame.get("renderHeight") == height
                    and frame.get("pixelCoordinates") == "origin-top-left,x-right,y-down",
                    "Pose crop/source render metadata mismatch",
                )
            require(
                len(pixels) == frame.get("byteLength")
                and hashlib.sha256(pixels).hexdigest() == frame.get("sha256"),
                "Pose PNG bytes differ from metadata",
            )
            image_files.append((f"{operation}-{index}.png", pixels))
        after = tool_call(client, "turboism.render.state", {})
        require(
            after["parameters"] == initial["parameters"], "Pose scan did not restore all parameters"
        )
        verification["status"] = "PASS"
        return metadata
    except Exception as failure:
        primary = failure
        verification["failure"] = {
            "exceptionClass": type(failure).__name__,
            "message": sanitize(str(failure)),
        }
        raise
    finally:
        try:
            if (
                metadata is not None
                and metadata.get("outcome") != "RUNNING"
                and metadata.get("parametersRestored") is True
            ):
                after = history_snapshot(client)
                require(
                    after["generation"] == before["generation"],
                    "Pose scan changed history generation",
                )
                if after["position"] == before["position"] + 1:
                    receipt = object_value(metadata.get("receipt"), "pose transaction receipt")
                    args = history_guard_arguments(after, undo=True)
                    require(
                        args["expectedTopEntryId"] == receipt.get("historyEntryId")
                        and args.get("expectedTransactionId") == receipt.get("transactionId"),
                        "Pose history receipt mismatch",
                    )
                    tool_call(client, "turboism.history.undo", args)
                else:
                    require(
                        after["position"] == before["position"], "Unexpected pose history delta"
                    )
                restored = tool_call(client, "turboism.render.state", {})
                require(
                    restored["parameters"] == initial["parameters"]
                    and history_snapshot(client)["position"] == before["position"],
                    "Pose history cleanup changed restored parameters or position",
                )
                verification["scanHistoryRestored"] = True
                tool_call(client, "turboism.render.pose_grid.release", {"operationId": operation})
        except Exception as cleanup_failure:
            verification["status"] = "FAIL"
            verification["cleanupError"] = {"exceptionClass": type(cleanup_failure).__name__}
            if primary is None:
                raise
        finally:
            if verification["status"] != "PASS" or not verification["scanHistoryRestored"]:
                verification["status"] = "FAIL"
            verification["result"] = metadata
            (state_root / f"{operation}.json").write_text(json.dumps(verification, indent=2) + "\n")
            for filename, pixels in image_files:
                (state_root / filename).write_bytes(pixels)
