"""Reversible glue authoring, native render, and visual inspection validators."""

from __future__ import annotations

import base64
import hashlib
import json
import math
import struct
from pathlib import Path
from typing import Any

from mcp_host_validation.client_hooks import (
    history_guard_arguments,
    history_snapshot,
    resource_json,
    tool_call,
    tool_result,
)
from mcp_host_validation.inventory_and_capability import (
    alternate_intensity,
    choose_glue_intensity_mutation,
    choose_temporary_glue_id,
    glue_get_result,
    require_glue_state,
    require_history_unchanged,
    restore_glue_direct,
    transaction_ref,
)
from mcp_host_validation.transport import (
    ALL_REVIEWED_VERSIONS,
    McpClient,
    ValidationFailure,
    array_value,
    finite_number,
    integer_value,
    object_value,
    require,
    text_value,
)


def _validate_glue_guards_and_standalone(
    client: McpClient,
    original_id: str,
    original_name: str,
    original_intensity: float,
    standalone_intensity: float,
    original_drawable_a: str,
    original_drawable_b: str,
) -> None:
    """Verify unavailable operations, stale guards, no-op, and standalone Glue intensity Undo/Redo."""
    baseline_history = history_snapshot(client)
    require(
        integer_value(baseline_history.get("position"), "history.position")
        == len(array_value(baseline_history.get("entries"), "history.entries")),
        "exact-host Glue validation requires history to start at its tip",
    )

    for operation, arguments in (
        ("create", {"operation": "create"}),
        ("delete", {"operation": "delete", "id": original_id}),
    ):
        rejected = tool_result(client, "turboism.glues.write", arguments)
        require(rejected.get("ok") is False, f"Glue {operation} unexpectedly succeeded")
        require(
            rejected.get("outcome") == "UNAVAILABLE",
            f"Glue {operation} was not explicitly unavailable",
        )
        error = object_value(rejected.get("error"), "Glue provider-gap error")
        require(
            error.get("code") == "NO_VERIFIED_PROVIDER",
            f"Glue {operation} did not report the provider gap",
        )
    require_history_unchanged(
        baseline_history,
        history_snapshot(client),
        "unavailable Glue operations changed history",
    )

    current = glue_get_result(client, original_id)
    stale_state = dict(object_value(current.get("stateToken"), "Glue state token"))
    stale_state["historyRevision"] = (
        integer_value(
            stale_state.get("historyRevision"),
            "Glue state historyRevision",
        )
        + 1
    )
    stale = tool_result(
        client,
        "turboism.glues.write",
        {
            "operation": "set_intensity",
            "id": original_id,
            "intensity": standalone_intensity,
            "expectedState": stale_state,
        },
    )
    require(
        stale.get("ok") is False and stale.get("outcome") == "REJECTED_STALE",
        "stale Glue write was not rejected",
    )
    require_glue_state(
        client,
        original_id,
        name=original_name,
        intensity=original_intensity,
        drawable_a=original_drawable_a,
        drawable_b=original_drawable_b,
    )
    require_history_unchanged(
        baseline_history,
        history_snapshot(client),
        "stale Glue write changed history",
    )

    current = glue_get_result(client, original_id)
    no_change = tool_call(
        client,
        "turboism.glues.write",
        {
            "operation": "set_intensity",
            "id": original_id,
            "intensity": original_intensity,
            "expectedState": object_value(current.get("stateToken"), "Glue state token"),
        },
    )
    require(no_change.get("outcome") == "NO_CHANGE", "Glue no-op did not report NO_CHANGE")
    no_change_history = object_value(no_change.get("history"), "Glue no-op history")
    require(
        integer_value(no_change_history.get("entriesAdded"), "entriesAdded") == 0,
        "Glue no-op created an Undo entry",
    )
    require_history_unchanged(
        baseline_history,
        history_snapshot(client),
        "Glue no-op changed history",
    )

    current = glue_get_result(client, original_id)
    standalone_before = history_snapshot(client)
    changed = tool_call(
        client,
        "turboism.glues.write",
        {
            "operation": "set_intensity",
            "id": original_id,
            "intensity": standalone_intensity,
            "expectedState": object_value(current.get("stateToken"), "Glue state token"),
        },
    )
    require(changed.get("outcome") == "APPLIED", "standalone Glue write was not applied")
    changed_projection = object_value(
        object_value(changed.get("result"), "Glue write result").get("readback"),
        "Glue write readback",
    )
    require(
        math.isclose(
            finite_number(changed_projection.get("intensity"), "Glue write intensity"),
            standalone_intensity,
            rel_tol=0.0,
            abs_tol=1.0e-5,
        ),
        "standalone Glue write readback is incorrect",
    )
    standalone_after = history_snapshot(client)
    require(
        integer_value(standalone_after.get("position"), "history.position")
        == integer_value(standalone_before.get("position"), "history.position") + 1,
        "standalone Glue write did not append one Undo entry",
    )
    top = object_value(
        array_value(standalone_after.get("entries"), "history.entries")[
            integer_value(standalone_after.get("position"), "history.position") - 1
        ],
        "standalone Glue history entry",
    )
    entry_id = text_value(top.get("entryId"), "standalone history entryId")
    transaction_id = text_value(
        top.get("transactionId"),
        "standalone history transactionId",
    )
    changed_history = object_value(changed.get("history"), "Glue write history")
    require(
        changed_history.get("entryId") == entry_id,
        "standalone Glue result entryId differs from history",
    )
    require(
        changed_history.get("transactionId") == transaction_id,
        "standalone Glue result transactionId differs from history",
    )

    undo = tool_call(
        client,
        "turboism.history.undo",
        history_guard_arguments(standalone_after, undo=True),
    )
    require(undo.get("outcome") == "MOVED", "standalone Glue Undo did not move")
    require_glue_state(
        client,
        original_id,
        name=original_name,
        intensity=original_intensity,
        drawable_a=original_drawable_a,
        drawable_b=original_drawable_b,
    )
    undone = history_snapshot(client)
    redo = tool_call(
        client,
        "turboism.history.redo",
        history_guard_arguments(undone, undo=False),
    )
    require(redo.get("outcome") == "MOVED", "standalone Glue Redo did not move")
    require_glue_state(
        client,
        original_id,
        name=original_name,
        intensity=standalone_intensity,
        drawable_a=original_drawable_a,
        drawable_b=original_drawable_b,
    )
    redone = history_snapshot(client)
    final_standalone_undo = tool_call(
        client,
        "turboism.history.undo",
        history_guard_arguments(redone, undo=True),
    )
    require(
        final_standalone_undo.get("outcome") == "MOVED",
        "standalone Glue final Undo did not move",
    )
    require_glue_state(
        client,
        original_id,
        name=original_name,
        intensity=original_intensity,
        drawable_a=original_drawable_a,
        drawable_b=original_drawable_b,
    )


def _validate_glue_transaction_and_rollback(
    client: McpClient,
    original_id: str,
    temporary_id: str,
    short_tag: str,
    original_name: str,
    transaction_name: str,
    rollback_name: str,
    original_intensity: float,
    transaction_intensity: float,
    original_drawable_a: str,
    original_drawable_b: str,
    missing_art_mesh: str,
) -> None:
    """Verify atomic multi-step Glue transaction Undo/Redo and failed transaction rollback."""
    transaction_before = history_snapshot(client)
    transaction = tool_call(
        client,
        "turboism.transaction.execute",
        {
            "label": "MCP Glue all-writes " + short_tag,
            "steps": [
                {
                    "id": "read",
                    "tool": "turboism.glues.read",
                    "arguments": {"operation": "get", "id": original_id},
                },
                {
                    "id": "name",
                    "tool": "turboism.glues.write",
                    "arguments": {
                        "operation": "set_name",
                        "id": transaction_ref("read", "/result/id"),
                        "name": transaction_name,
                    },
                },
                {
                    "id": "intensity",
                    "tool": "turboism.glues.write",
                    "arguments": {
                        "operation": "set_intensity",
                        "id": transaction_ref("name", "/result/readback/id"),
                        "intensity": transaction_intensity,
                    },
                },
                {
                    "id": "drawableA",
                    "tool": "turboism.glues.write",
                    "arguments": {
                        "operation": "set_drawable_a",
                        "id": transaction_ref("intensity", "/result/readback/id"),
                        "drawableId": original_drawable_b,
                    },
                },
                {
                    "id": "drawableB",
                    "tool": "turboism.glues.write",
                    "arguments": {
                        "operation": "set_drawable_b",
                        "id": transaction_ref("drawableA", "/result/readback/id"),
                        "drawableId": original_drawable_a,
                    },
                },
                {
                    "id": "identifier",
                    "tool": "turboism.glues.write",
                    "arguments": {
                        "operation": "set_id",
                        "id": transaction_ref("drawableB", "/result/readback/id"),
                        "newId": temporary_id,
                    },
                },
                {
                    "id": "verify",
                    "tool": "turboism.glues.read",
                    "arguments": {
                        "operation": "get",
                        "id": transaction_ref("identifier", "/result/readback/id"),
                    },
                },
            ],
        },
    )
    require(transaction.get("outcome") == "COMMITTED", "Glue all-writes transaction did not commit")
    require(
        len(array_value(transaction.get("steps"), "transaction steps")) == 7,
        "Glue transaction did not execute every step",
    )
    receipt = object_value(transaction.get("receipt"), "transaction receipt")
    receipt_entry_id = text_value(receipt.get("historyEntryId"), "receipt historyEntryId")
    receipt_transaction_id = text_value(receipt.get("transactionId"), "receipt transactionId")
    transaction_after = history_snapshot(client)
    require(
        integer_value(transaction_after.get("position"), "history.position")
        == integer_value(transaction_before.get("position"), "history.position") + 1,
        "Glue transaction did not create exactly one Undo position",
    )
    transaction_entry = object_value(
        array_value(transaction_after.get("entries"), "history.entries")[
            integer_value(transaction_after.get("position"), "history.position") - 1
        ],
        "Glue transaction history entry",
    )
    require(
        transaction_entry.get("entryId") == receipt_entry_id,
        "transaction receipt entryId differs from history",
    )
    require(
        transaction_entry.get("transactionId") == receipt_transaction_id,
        "transaction receipt transactionId differs from history",
    )
    require_glue_state(
        client,
        temporary_id,
        name=transaction_name,
        intensity=transaction_intensity,
        drawable_a=original_drawable_b,
        drawable_b=original_drawable_a,
    )

    transaction_undo = tool_call(
        client,
        "turboism.history.undo",
        history_guard_arguments(transaction_after, undo=True),
    )
    require(transaction_undo.get("outcome") == "MOVED", "Glue transaction Undo failed")
    require_glue_state(
        client,
        original_id,
        name=original_name,
        intensity=original_intensity,
        drawable_a=original_drawable_a,
        drawable_b=original_drawable_b,
    )
    transaction_undone = history_snapshot(client)
    transaction_redo = tool_call(
        client,
        "turboism.history.redo",
        history_guard_arguments(transaction_undone, undo=False),
    )
    require(transaction_redo.get("outcome") == "MOVED", "Glue transaction Redo failed")
    require_glue_state(
        client,
        temporary_id,
        name=transaction_name,
        intensity=transaction_intensity,
        drawable_a=original_drawable_b,
        drawable_b=original_drawable_a,
    )
    transaction_redone = history_snapshot(client)
    transaction_final_undo = tool_call(
        client,
        "turboism.history.undo",
        history_guard_arguments(transaction_redone, undo=True),
    )
    require(transaction_final_undo.get("outcome") == "MOVED", "Glue transaction final Undo failed")
    require_glue_state(
        client,
        original_id,
        name=original_name,
        intensity=original_intensity,
        drawable_a=original_drawable_a,
        drawable_b=original_drawable_b,
    )

    rollback_before = history_snapshot(client)
    rolled_back = tool_result(
        client,
        "turboism.transaction.execute",
        {
            "label": "MCP Glue rollback " + short_tag,
            "steps": [
                {
                    "id": "read",
                    "tool": "turboism.glues.read",
                    "arguments": {"operation": "get", "id": original_id},
                },
                {
                    "id": "name",
                    "tool": "turboism.glues.write",
                    "arguments": {
                        "operation": "set_name",
                        "id": transaction_ref("read", "/result/id"),
                        "name": rollback_name,
                    },
                },
                {
                    "id": "invalid",
                    "tool": "turboism.glues.write",
                    "arguments": {
                        "operation": "set_drawable_a",
                        "id": transaction_ref("name", "/result/readback/id"),
                        "drawableId": missing_art_mesh,
                    },
                },
            ],
        },
    )
    require(
        rolled_back.get("ok") is False and rolled_back.get("outcome") == "ROLLED_BACK",
        "failed Glue transaction did not report ROLLED_BACK",
    )
    require_glue_state(
        client,
        original_id,
        name=original_name,
        intensity=original_intensity,
        drawable_a=original_drawable_a,
        drawable_b=original_drawable_b,
    )
    require_history_unchanged(
        rollback_before,
        history_snapshot(client),
        "rolled-back Glue transaction changed native history",
    )


def validate_reversible_glue_authoring(
    client: McpClient,
    task_id: str,
) -> tuple[str, str]:
    """Validate Glue read/write, stale guards, transactions, rollback, and restoration."""
    listed = tool_call(
        client,
        "turboism.glues.read",
        {
            "operation": "list",
            "offset": 0,
            "limit": 200,
        },
    )
    provider = object_value(listed.get("provider"), "Glue provider")
    active_version = text_value(provider.get("activeVersion"), "Glue activeVersion")
    require(
        active_version in ALL_REVIEWED_VERSIONS,
        "Glue provider is not bound to an exact reviewed version",
    )
    page = object_value(listed.get("result"), "Glue page")
    glues = array_value(page.get("items"), "Glue items")
    require(bool(glues), "the exact-host fixture contains no Glue relation")
    original_id, original_intensity, standalone_intensity = choose_glue_intensity_mutation(glues)
    initial = glue_get_result(client, original_id)
    original = object_value(initial.get("result"), "original Glue")
    original_name = text_value(original.get("name"), "Glue name")
    original_drawable_a = text_value(original.get("drawableAId"), "Glue drawable A")
    original_drawable_b = text_value(original.get("drawableBId"), "Glue drawable B")
    require(
        original_drawable_a != original_drawable_b,
        "the selected Glue does not have two distinct ArtMesh endpoints",
    )
    temporary_id = choose_temporary_glue_id(client, task_id)
    short_tag = hashlib.sha256(task_id.encode("utf-8")).hexdigest()[:8]
    transaction_name = (original_name + " MCP " + short_tag)[:1024]
    if transaction_name == original_name:
        transaction_name = ("MCP Glue " + short_tag)[:1024]
    rollback_name = ("MCP rollback " + short_tag)[:1024]
    transaction_intensity = alternate_intensity(original_intensity, 0.2)
    missing_art_mesh = "McpMissingArtMesh" + short_tag
    completed = False
    primary_failure: Exception | None = None

    try:
        _validate_glue_guards_and_standalone(
            client,
            original_id,
            original_name,
            original_intensity,
            standalone_intensity,
            original_drawable_a,
            original_drawable_b,
        )
        _validate_glue_transaction_and_rollback(
            client,
            original_id,
            temporary_id,
            short_tag,
            original_name,
            transaction_name,
            rollback_name,
            original_intensity,
            transaction_intensity,
            original_drawable_a,
            original_drawable_b,
            missing_art_mesh,
        )
        completed = True
        return "GLUE_ALL_WRITES_CHANGED_UNDONE_REDONE_RESTORED", active_version
    except Exception as failure:
        primary_failure = failure
        raise
    finally:
        if not completed:
            try:
                restore_glue_direct(
                    client,
                    original_id,
                    temporary_id,
                    original_name,
                    original_intensity,
                    original_drawable_a,
                    original_drawable_b,
                )
            except Exception as cleanup_failure:
                if primary_failure is None:
                    raise
                raise ValidationFailure(
                    "Glue validation failed and direct cleanup also failed "
                    f"({cleanup_failure.__class__.__name__})"
                ) from primary_failure


def validate_native_render(client: McpClient, state_root: Path) -> dict[str, Any]:
    """Require current native pixels through the public typed MCP result, never a thumbnail."""
    before = tool_call(client, "turboism.render.state", {})
    state = object_value(before.get("state"), "render state")
    parameters = array_value(before.get("parameters"), "render parameters")
    stale = dict(state)
    stale["poseHash"] = "0" * 64 if state.get("poseHash") != "0" * 64 else "1" * 64
    rejected = client.call(
        "tools/call",
        {
            "name": "turboism.render.capture",
            "arguments": {"expectedState": stale, "width": 256, "height": 256},
        },
    )
    require(
        object_value(rejected.get("structuredContent"), "stale render").get("ok") is False,
        "stale render state was accepted",
    )
    require(
        not any(
            isinstance(block, dict) and block.get("type") == "image"
            for block in array_value(rejected.get("content"), "stale content")
        ),
        "stale render returned an image",
    )
    result = client.call(
        "tools/call",
        {
            "name": "turboism.render.capture",
            "arguments": {"expectedState": state, "width": 256, "height": 256},
        },
    )
    metadata = object_value(result.get("structuredContent"), "render metadata")
    require(
        result.get("isError") is not True and metadata.get("ok") is True,
        "native render capture unavailable or failed",
    )
    require(
        metadata.get("state") == state and metadata.get("parameters") == parameters,
        "native render pose or state mismatch",
    )
    require(
        metadata.get("renderer") == "cubism.native.renderPixels",
        "native renderer identity mismatch",
    )
    require(
        metadata.get("width") == 256 and metadata.get("height") == 256,
        "native render dimensions mismatch",
    )
    blocks = array_value(result.get("content"), "render content")
    require(len(blocks) == 2, "typed render must return JSON and one image")
    text = object_value(blocks[0], "render JSON")
    require(
        text.get("type") == "text"
        and json.loads(text_value(text.get("text"), "render text")) == metadata,
        "render text differs from metadata",
    )
    image = object_value(blocks[1], "render image")
    require(
        image.get("type") == "image" and image.get("mimeType") == "image/png",
        "render lost its typed PNG image",
    )
    encoded = text_value(image.get("data"), "render image data")
    require(len(encoded) <= 4 * 1024 * 1024, "render image exceeds client budget")
    pixels = base64.b64decode(encoded, validate=True)
    require(
        pixels[:16] == b"\x89PNG\r\n\x1a\n\x00\x00\x00\x0dIHDR" and len(pixels) >= 33,
        "render image is not PNG",
    )
    require(
        struct.unpack(">II", pixels[16:24]) == (256, 256), "PNG dimensions differ from metadata"
    )
    require(
        len(pixels) == metadata.get("byteLength")
        and hashlib.sha256(pixels).hexdigest() == metadata.get("sha256"),
        "PNG bytes differ from metadata",
    )
    after = tool_call(client, "turboism.render.state", {})
    require(
        after.get("state") == state and after.get("parameters") == parameters,
        "capture changed document, history or pose",
    )
    # Write only after every check. No endpoint, token, session header or base64 in reports.
    (state_root / "mcp-native-render.png").write_bytes(pixels)
    (state_root / "mcp-native-render.json").write_text(
        json.dumps(metadata, indent=2) + "\n", encoding="utf-8"
    )
    return metadata


def validate_visual_inspection(client: McpClient, state_root: Path) -> dict[str, Any]:
    """Verify read-only ArtMesh, texture-atlas, and Deformer visual inspection tools on a live host."""
    before = tool_call(client, "turboism.render.state", {})
    state = object_value(before.get("state"), "visual inspect state")
    hierarchy = resource_json(client, "turboism://active/model/hierarchy")
    objects = array_value(
        hierarchy.get("objects") or hierarchy.get("nodes") or [], "hierarchy objects"
    )
    art_mesh_id = None
    deformer_id = None
    parent_deformer_counts: dict[str, int] = {}
    for item in objects:
        if not isinstance(item, dict):
            continue
        kind = str(item.get("kind") or "").lower()
        obj_id = item.get("id")
        if kind == "art_mesh" and isinstance(obj_id, str) and obj_id:
            if art_mesh_id is None:
                art_mesh_id = obj_id
            parent_def = item.get("parentDeformerId") or item.get("parentId")
            if isinstance(parent_def, str) and parent_def:
                parent_deformer_counts[parent_def] = parent_deformer_counts.get(parent_def, 0) + 1
    deformer_ids = {
        item.get("id")
        for item in objects
        if isinstance(item, dict)
        and str(item.get("kind") or "").lower() in ("warp_deformer", "rotation_deformer")
        and isinstance(item.get("id"), str)
    }
    for cand, _ in sorted(parent_deformer_counts.items(), key=lambda pair: -pair[1]):
        if cand in deformer_ids:
            deformer_id = cand
            break
    require(art_mesh_id is not None, "no ArtMesh discovered for visual inspection")

    def assert_png_result(tool_name: str, args: dict[str, Any], out_name: str) -> dict[str, Any]:
        """Assert png result."""
        result = client.call("tools/call", {"name": tool_name, "arguments": args})
        metadata = object_value(result.get("structuredContent"), f"{tool_name} metadata")
        require(
            result.get("isError") is not True and metadata.get("ok") is True,
            f"{tool_name} failed: {metadata}",
        )
        blocks = array_value(result.get("content"), f"{tool_name} content")
        require(len(blocks) == 2, f"{tool_name} must return JSON and one PNG")
        image = object_value(blocks[1], f"{tool_name} image")
        require(
            image.get("type") == "image" and image.get("mimeType") == "image/png",
            f"{tool_name} lost PNG content block",
        )
        pixels = base64.b64decode(text_value(image.get("data"), f"{tool_name} data"), validate=True)
        require(
            pixels[:16] == b"\x89PNG\r\n\x1a\n\x00\x00\x00\x0dIHDR" and len(pixels) >= 33,
            f"{tool_name} output is not PNG",
        )
        w, h = struct.unpack(">II", pixels[16:24])
        require(
            w == metadata.get("width") and h == metadata.get("height"),
            f"{tool_name} PNG dimensions differ from metadata",
        )
        require(
            len(pixels) == metadata.get("byteLength")
            and hashlib.sha256(pixels).hexdigest() == metadata.get("sha256"),
            f"{tool_name} PNG bytes differ from metadata",
        )
        (state_root / f"{out_name}.png").write_bytes(pixels)
        (state_root / f"{out_name}.json").write_text(
            json.dumps(metadata, indent=2) + "\n", encoding="utf-8"
        )
        return metadata

    art_mesh_tex = assert_png_result(
        "turboism.render.art_mesh",
        {"artMeshId": art_mesh_id, "mode": "texture", "maxDimension": 256, "expectedState": state},
        "mcp-art-mesh-texture",
    )
    art_mesh_def = assert_png_result(
        "turboism.render.art_mesh",
        {"artMeshId": art_mesh_id, "mode": "deformed", "maxDimension": 256, "expectedState": state},
        "mcp-art-mesh-deformed",
    )
    require(
        art_mesh_def.get("modelToPixelTransform") is not None,
        "deformed ArtMesh missing modelToPixelTransform",
    )

    textures = tool_call(client, "turboism.textures.read", {"operation": "list"})
    atlases = array_value(textures.get("textureAtlases") or [], "textureAtlases")
    atlas_status = "NO_ATLAS"
    if atlases:
        atlas_meta = assert_png_result(
            "turboism.render.texture_atlas",
            {"atlasIndex": 0, "maxDimension": 512, "showMeshBounds": True, "expectedState": state},
            "mcp-texture-atlas",
        )
        atlas_status = f"RENDERED:{atlas_meta.get('width')}x{atlas_meta.get('height')}"
    else:
        no_atlas = client.call(
            "tools/call",
            {"name": "turboism.render.texture_atlas", "arguments": {"expectedState": state}},
        )
        no_atlas_meta = object_value(no_atlas.get("structuredContent"), "no-atlas metadata")
        require(
            no_atlas_meta.get("ok") is False
            and object_value(no_atlas_meta.get("error"), "no-atlas error").get("code")
            == "NO_TEXTURE_ATLAS",
            f"expected NO_TEXTURE_ATLAS when model has no atlas: {no_atlas_meta}",
        )

    deformer_status = "NO_DEFORMER_WITH_MESHES"
    if deformer_id is not None:
        deformer_meta = assert_png_result(
            "turboism.render.deformer",
            {
                "deformerId": deformer_id,
                "maxDimension": 256,
                "showBounds": True,
                "includeHidden": True,
                "expectedState": state,
            },
            "mcp-deformer-render",
        )
        require(
            deformer_meta.get("modelToPixelTransform") is not None,
            "deformer render missing modelToPixelTransform",
        )
        deformer_status = f"RENDERED:{deformer_meta.get('renderedMeshCount')}"

    after = tool_call(client, "turboism.render.state", {})
    require(after.get("state") == state, "visual inspection changed document, history, or pose")
    return {
        "artMeshId": art_mesh_id,
        "artMeshTextureSha256": art_mesh_tex["sha256"],
        "atlasStatus": atlas_status,
        "deformerId": deformer_id,
        "deformerStatus": deformer_status,
    }
