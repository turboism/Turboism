#!/usr/bin/env python3
"""Task-local bearer-token raw HTTP MCP client for exact-host validation."""

from __future__ import annotations

import json
import os as os
import re
import signal as signal
import subprocess as subprocess
import sys
import time as time
from pathlib import Path
from typing import Any

_SCRIPT_DIR = str(Path(__file__).resolve().parent)
if _SCRIPT_DIR not in sys.path:
    sys.path.insert(0, _SCRIPT_DIR)

from mcp_host_validation import register_facade
from mcp_host_validation.geometry_validation import (
    validate_native_geometry_persistence as validate_native_geometry_persistence,
)
from mcp_host_validation.geometry_validation import (
    validate_native_geometry_rollback as validate_native_geometry_rollback,
)
from mcp_host_validation.geometry_validation import (
    validate_ordinary_geometry as validate_ordinary_geometry,
)
from mcp_host_validation.glue_and_render import (
    validate_native_render as validate_native_render,
)
from mcp_host_validation.glue_and_render import (
    validate_reversible_glue_authoring as validate_reversible_glue_authoring,
)
from mcp_host_validation.glue_and_render import (
    validate_visual_inspection as validate_visual_inspection,
)
from mcp_host_validation.inventory_and_capability import (
    HEAD_CANDIDATE_PROFILE as HEAD_CANDIDATE_PROFILE,
)
from mcp_host_validation.inventory_and_capability import (
    alternate_intensity as alternate_intensity,
)
from mcp_host_validation.inventory_and_capability import (
    capture_head_candidate_authoring as capture_head_candidate_authoring,
)
from mcp_host_validation.inventory_and_capability import (
    capture_read_only_inventory as capture_read_only_inventory,
)
from mcp_host_validation.inventory_and_capability import (
    choose_glue_intensity_mutation as choose_glue_intensity_mutation,
)
from mcp_host_validation.inventory_and_capability import (
    choose_temporary_glue_id as choose_temporary_glue_id,
)
from mcp_host_validation.inventory_and_capability import (
    finish_read_only_inspection as finish_read_only_inspection,
)
from mcp_host_validation.inventory_and_capability import (
    glue_get_result as glue_get_result,
)
from mcp_host_validation.inventory_and_capability import (
    history_guard_arguments as history_guard_arguments,
)
from mcp_host_validation.inventory_and_capability import (
    history_identity as history_identity,
)
from mcp_host_validation.inventory_and_capability import (
    history_snapshot as history_snapshot,
)
from mcp_host_validation.inventory_and_capability import (
    optional_glue_get_result as optional_glue_get_result,
)
from mcp_host_validation.inventory_and_capability import (
    require_glue_state as require_glue_state,
)
from mcp_host_validation.inventory_and_capability import (
    require_history_unchanged as require_history_unchanged,
)
from mcp_host_validation.inventory_and_capability import (
    restore_glue_direct as restore_glue_direct,
)
from mcp_host_validation.inventory_and_capability import (
    select_head_candidates as select_head_candidates,
)
from mcp_host_validation.inventory_and_capability import (
    summarize_head_candidate as summarize_head_candidate,
)
from mcp_host_validation.inventory_and_capability import (
    transaction_ref as transaction_ref,
)
from mcp_host_validation.inventory_and_capability import (
    validate_capability_ledger as validate_capability_ledger,
)
from mcp_host_validation.native_proxies import (
    NativeEditingProxy as NativeEditingProxy,
)
from mcp_host_validation.native_proxies import (
    NativeObservationProxy as NativeObservationProxy,
)
from mcp_host_validation.native_proxies import (
    native_observation_stdio as native_observation_stdio,
)
from mcp_host_validation.native_proxies import (
    validate_native_editor as validate_native_editor,
)
from mcp_host_validation.native_proxies import (
    validate_native_observer as validate_native_observer,
)
from mcp_host_validation.persistence import (
    await_fresh_open_report as await_fresh_open_report,
)
from mcp_host_validation.persistence import (
    persistence_request as persistence_request,
)
from mcp_host_validation.persistence import (
    validate_authorized_fresh_model_open as validate_authorized_fresh_model_open,
)
from mcp_host_validation.persistence import (
    validate_authorized_model_open as validate_authorized_model_open,
)
from mcp_host_validation.persistence import (
    validate_production_save_open as validate_production_save_open,
)
from mcp_host_validation.persistence import (
    validation_file_dispatch as validation_file_dispatch,
)
from mcp_host_validation.persistence import (
    validation_grant as validation_grant,
)
from mcp_host_validation.persistence import (
    validation_open_from_empty as validation_open_from_empty,
)
from mcp_host_validation.stored_and_poses import (
    HEAD_CROP as HEAD_CROP,
)
from mcp_host_validation.stored_and_poses import (
    HEAD_POSE_IDS as HEAD_POSE_IDS,
)
from mcp_host_validation.stored_and_poses import (
    bounded_head_edit as bounded_head_edit,
)
from mcp_host_validation.stored_and_poses import (
    head_combination_poses as head_combination_poses,
)
from mcp_host_validation.stored_and_poses import (
    ordinary_edit as ordinary_edit,
)
from mcp_host_validation.stored_and_poses import (
    ordinary_poses as ordinary_poses,
)
from mcp_host_validation.stored_and_poses import (
    read_stored_object as read_stored_object,
)
from mcp_host_validation.stored_and_poses import (
    stored_rows_equal as stored_rows_equal,
)
from mcp_host_validation.stored_and_poses import (
    validate_head_pose_suite as validate_head_pose_suite,
)
from mcp_host_validation.stored_and_poses import (
    validate_ordinary_pose_capture as validate_ordinary_pose_capture,
)
from mcp_host_validation.stored_and_poses import (
    validate_stored_authoring as validate_stored_authoring,
)
from mcp_host_validation.textures_and_params import (
    texture_content as texture_content,
)
from mcp_host_validation.textures_and_params import (
    texture_snapshot as texture_snapshot,
)
from mcp_host_validation.textures_and_params import (
    texture_write_cycle as texture_write_cycle,
)
from mcp_host_validation.textures_and_params import (
    validate_audit_input_guards as validate_audit_input_guards,
)
from mcp_host_validation.textures_and_params import (
    validate_native_texture_roundtrip as validate_native_texture_roundtrip,
)
from mcp_host_validation.textures_and_params import (
    validate_reversible_binding_inversion as validate_reversible_binding_inversion,
)
from mcp_host_validation.textures_and_params import (
    validate_reversible_parameter_write as validate_reversible_parameter_write,
)
from mcp_host_validation.textures_and_params import (
    validate_reversible_texture_authoring as validate_reversible_texture_authoring,
)
from mcp_host_validation.transport import (
    ALL_REVIEWED_VERSIONS as ALL_REVIEWED_VERSIONS,
)
from mcp_host_validation.transport import (
    EXPECTED_PROMPTS as EXPECTED_PROMPTS,
)
from mcp_host_validation.transport import (
    EXPECTED_RESOURCES as EXPECTED_RESOURCES,
)
from mcp_host_validation.transport import (
    EXPECTED_TEMPLATES as EXPECTED_TEMPLATES,
)
from mcp_host_validation.transport import (
    EXPECTED_TOOLS as EXPECTED_TOOLS,
)
from mcp_host_validation.transport import (
    PROTOCOL_VERSION as PROTOCOL_VERSION,
)
from mcp_host_validation.transport import (
    HeadEditingClient as HeadEditingClient,
)
from mcp_host_validation.transport import (
    HeadPersistenceClient as HeadPersistenceClient,
)
from mcp_host_validation.transport import (
    InjectedWriteResponseLoss as InjectedWriteResponseLoss,
)
from mcp_host_validation.transport import (
    McpClient as McpClient,
)
from mcp_host_validation.transport import (
    NoRedirect as NoRedirect,
)
from mcp_host_validation.transport import (
    PacedHeadQaClient as PacedHeadQaClient,
)
from mcp_host_validation.transport import (
    ReadOnlyInspectionClient as ReadOnlyInspectionClient,
)
from mcp_host_validation.transport import (
    ResponseLossHeadEditingClient as ResponseLossHeadEditingClient,
)
from mcp_host_validation.transport import (
    ValidationFailure as ValidationFailure,
)
from mcp_host_validation.transport import (
    array_value as array_value,
)
from mcp_host_validation.transport import (
    assert_no_absolute_paths as assert_no_absolute_paths,
)
from mcp_host_validation.transport import (
    assert_sanitized_diagnostics as assert_sanitized_diagnostics,
)
from mcp_host_validation.transport import (
    await_connection as await_connection,
)
from mcp_host_validation.transport import (
    await_resource as await_resource,
)
from mcp_host_validation.transport import (
    collect_pages as collect_pages,
)
from mcp_host_validation.transport import (
    finite_number as finite_number,
)
from mcp_host_validation.transport import (
    integer_value as integer_value,
)
from mcp_host_validation.transport import (
    lower_headers as lower_headers,
)
from mcp_host_validation.transport import (
    object_value as object_value,
)
from mcp_host_validation.transport import (
    publish_atomic as publish_atomic,
)
from mcp_host_validation.transport import (
    reconcile_injected_keyform_write as reconcile_injected_keyform_write,
)
from mcp_host_validation.transport import (
    require as require,
)
from mcp_host_validation.transport import (
    resource_json as resource_json,
)
from mcp_host_validation.transport import (
    reviewed_versions as reviewed_versions,
)
from mcp_host_validation.transport import (
    rpc_error as rpc_error,
)
from mcp_host_validation.transport import (
    rpc_result as rpc_result,
)
from mcp_host_validation.transport import (
    sanitize as sanitize,
)
from mcp_host_validation.transport import (
    text_value as text_value,
)
from mcp_host_validation.transport import (
    tool_call as tool_call,
)
from mcp_host_validation.transport import (
    tool_result as tool_result,
)

register_facade(globals())


def _validate_protocol_catalog_and_baseline(
    client: McpClient,
    state_root: Path,
    read_only: bool,
    report: list[str],
) -> tuple[dict[str, Any] | None, list[dict[str, Any]], dict[str, Any]]:
    """Verify MCP catalog contracts, capability ledger, active document, authoring, render, and visual checks."""
    tools = collect_pages(client, "tools/list", "tools")
    tool_names = {text_value(object_value(item, "tool").get("name"), "tool.name") for item in tools}
    require(tool_names == EXPECTED_TOOLS, f"tool catalog mismatch: {sorted(tool_names)}")
    require(
        all(isinstance(object_value(item, "tool").get("outputSchema"), dict) for item in tools),
        "one or more tools omit outputSchema",
    )
    report.append(f"toolCount={len(tools)}")
    report.append("assertion.tools.status=PASS")

    coverage_entries, temporary_exceptions = validate_capability_ledger(client)
    report.append(f"coverageEntryCount={coverage_entries}")
    report.append(f"temporaryPublicExceptionCount={temporary_exceptions}")
    report.append("assertion.capabilityLedger.status=PASS")

    resources = collect_pages(client, "resources/list", "resources")
    resource_uris = {
        text_value(object_value(item, "resource").get("uri"), "resource.uri") for item in resources
    }
    require(
        resource_uris == EXPECTED_RESOURCES,
        f"resource catalog mismatch: {sorted(resource_uris)}",
    )
    report.append(f"resourceCount={len(resources)}")
    report.append("assertion.resources.status=PASS")

    templates = collect_pages(client, "resources/templates/list", "resourceTemplates")
    template_uris = {
        text_value(object_value(item, "template").get("uriTemplate"), "template.uriTemplate")
        for item in templates
    }
    require(
        template_uris == EXPECTED_TEMPLATES,
        f"template catalog mismatch: {sorted(template_uris)}",
    )
    report.append(f"templateCount={len(templates)}")
    report.append("assertion.templates.status=PASS")

    prompts = collect_pages(client, "prompts/list", "prompts")
    prompt_names = {
        text_value(object_value(item, "prompt").get("name"), "prompt.name") for item in prompts
    }
    require(prompt_names == EXPECTED_PROMPTS, f"prompt catalog mismatch: {sorted(prompt_names)}")
    for prompt_name in (
        "inspect_active_document",
        "diagnose_environment",
        "inspect_model_diagnostics",
    ):
        prompt = client.call("prompts/get", {"name": prompt_name, "arguments": {}})
        require(
            len(array_value(prompt.get("messages"), "prompt messages")) == 1,
            f"prompt {prompt_name} did not render",
        )
    report.append(f"promptCount={len(prompts)}")
    report.append("assertion.prompts.status=PASS")

    document = await_resource(
        client,
        "turboism://active/document",
        lambda value: (
            value.get("ok") is True
            and value.get("document") is not None
            and value.get("model") is not None
        ),
        "active document and model",
    )
    assert_no_absolute_paths(document)
    report.append("assertion.document.status=PASS")
    report.append("assertion.noAbsolutePaths.status=PASS")
    inspection_history = history_snapshot(client) if read_only else None
    authoring = validate_stored_authoring(client, state_root)
    report.append("assertion.storedAuthoringThreeKindsAndImmutablePages.status=PASS")
    report.append(f"storedAuthoringObjectCount={len(authoring)}")
    render = validate_native_render(client, state_root)
    report.append("assertion.nativeRenderTypedImage.status=PASS")
    report.append("assertion.nativeRenderStaleAndStatePreservation.status=PASS")
    report.append(f"nativeRenderSha256={render['sha256']}")
    visual = validate_visual_inspection(client, state_root)
    report.append("assertion.visualInspectArtMeshAtlasDeformer.status=PASS")
    report.append(f"visualInspectAtlasStatus={visual['atlasStatus']}")
    report.append(f"visualInspectDeformerStatus={visual['deformerStatus']}")
    return inspection_history, authoring, render


def _run_head_mode(
    client: McpClient,
    state_root: Path,
    task_id: str,
    render: dict[str, Any],
    head_save: bool,
    head_qa: bool,
    mutations: list[str],
    report: list[str],
) -> None:
    """Execute bounded head-edit, head-save, or head-qa validation lanes."""
    capture_read_only_inventory(client, state_root, render["state"])
    candidates = capture_head_candidate_authoring(client, state_root, render["state"])
    require(
        candidates["status"] == "READ_VERIFIED_CANDIDATE_ONLY",
        "Head editing requires the complete inspected profile",
    )
    snapshots = json.loads(
        (state_root / "mcp-head-candidate-authoring-private.json").read_text(encoding="utf-8")
    )
    by_kind = {item["kind"]: item for item in snapshots}
    ordered = [by_kind[k] for k in ("art_mesh", "warp_deformer", "rotation_deformer")]
    if head_save:
        mutations.append("BOUNDED_HEAD_PRODUCTION_SAVE_OPEN_ATTEMPTED")
        validate_production_save_open(
            client,
            state_root,
            task_id,
            samples=ordered,
            planner=bounded_head_edit,
            initialize_binding=False,
        )
        report.append("assertion.headProductionSaveOpenGeometryBindingsAndPixels.status=PASS")
    elif head_qa:
        resources = json.loads(
            (state_root / "mcp-read-only-inventory-private.json").read_text(encoding="utf-8")
        )
        poses = head_combination_poses(
            resources["turboism://active/model/parameters"]["parameters"]
        )
        mutations.append("BOUNDED_HEAD_COMBINATION_SCAN_AND_EDIT_ATTEMPTED")
        validate_ordinary_geometry(
            client,
            state_root,
            task_id,
            samples=ordered,
            planner=bounded_head_edit,
            persistence=False,
            pose_override=poses,
            capture=validate_head_pose_suite,
        )
        report.append("assertion.headCombinationFramesAndParameterRestoration.status=PASS")
        report.append("artQuality=NOT_AUTOMATICALLY_ACCEPTED")
    else:
        mutations.append("BOUNDED_HEAD_ORDINARY_GEOMETRY_ATTEMPTED")
        validate_ordinary_geometry(
            client,
            state_root,
            task_id,
            samples=ordered,
            planner=bounded_head_edit,
            persistence=False,
            response_loss=True,
        )
        report.append("assertion.headWriteResponseLossReconciledWithoutReplay.status=PASS")
        report.append("assertion.headGeometryWriteUndoRedoRollbackAndRender.status=PASS")
        report.append("persistence=NOT_TESTED_IN_HEAD_EDIT_LANE")
    client.delete_session()
    report.append("assertion.sessionDelete.status=PASS")


def _run_full_validation_suite(
    client: McpClient,
    state_root: Path,
    task_id: str,
    report: list[str],
) -> list[Any]:
    """Run the pre-audit exact-host MCP environment, texture, and parameter checks."""
    core = await_resource(
        client,
        "turboism://environment/cubism-core",
        lambda value: (
            isinstance(value.get("version"), dict) and isinstance(value.get("capabilities"), dict)
        ),
        "Cubism Core diagnostics",
    )
    require(
        set(object_value(core.get("version"), "Core version")) == {"major", "minor", "patch"},
        "Core version shape mismatch",
    )
    report.append("assertion.cubismCore.status=PASS")

    workspace = resource_json(client, "turboism://environment/workspace")
    require(
        workspace.get("availability") in {"AVAILABLE", "UNAVAILABLE"},
        "workspace availability is invalid",
    )
    if workspace.get("availability") == "AVAILABLE":
        require(isinstance(workspace.get("available"), list), "workspace list is unavailable")
    report.append(f"workspaceAvailability={sanitize(str(workspace.get('availability')))}")
    report.append("assertion.workspace.status=PASS")

    workspace_layout = resource_json(client, "turboism://environment/workspace/layout")
    require(
        workspace_layout.get("availability") in {"AVAILABLE", "UNAVAILABLE"},
        "workspace layout availability is invalid",
    )
    assert_no_absolute_paths(workspace_layout)
    report.append(
        f"workspaceLayoutAvailability={sanitize(str(workspace_layout.get('availability')))}"
    )
    report.append("assertion.workspaceLayout.status=PASS")

    diagnostics = resource_json(client, "turboism://environment/diagnostics")
    require(isinstance(diagnostics.get("problems"), list), "diagnostics problems are unavailable")
    require(
        isinstance(diagnostics.get("truncated"), bool), "diagnostics truncation flag is invalid"
    )
    assert_sanitized_diagnostics(diagnostics)
    report.append("assertion.diagnosticsSanitized.status=PASS")

    model_statistics = await_resource(
        client,
        "turboism://active/model/statistics",
        lambda value: (
            isinstance(value.get("parameterCount"), int)
            and isinstance(value.get("textureCount"), int)
        ),
        "active model statistics",
    )
    require(
        model_statistics.get("offscreenRenderingCount") is None
        or isinstance(model_statistics.get("offscreenRenderingCount"), int),
        "offscreen statistics are neither null nor integer",
    )
    report.append("assertion.modelStatistics.status=PASS")

    model_textures = await_resource(
        client,
        "turboism://active/model/textures",
        lambda value: all(
            isinstance(value.get(key), list)
            for key in ("rawImages", "modelImageGroups", "textureAtlases")
        ),
        "active model textures",
    )
    assert_no_absolute_paths(model_textures)
    report.append("assertion.modelTextures.status=PASS")

    parameters = await_resource(
        client,
        "turboism://active/model/parameters",
        lambda value: isinstance(value.get("parameters"), list) and bool(value.get("parameters")),
        "active model parameters",
    )
    parameter_values = array_value(parameters.get("parameters"), "parameters")
    # Establish native texture evidence before any authoring or history operation.
    validate_native_texture_roundtrip(state_root, task_id)
    report.append("assertion.textureNativeLayersAndPixels.status=PASS")
    report.append("assertion.textureSaveReopen.status=PASS")
    report.append("texturePersistence=FIVE_OPERATION_KINDS_SAVED_AND_REOPENED")
    return parameter_values


def _run_post_parameter_validation(
    client: McpClient,
    state_root: Path,
    task_id: str,
    glue_version: str,
    mutations: list[str],
    report: list[str],
) -> None:
    """Run texture authoring, hierarchy, history, command, and save/open validation checks."""
    texture_operations = validate_reversible_texture_authoring(client, task_id)
    mutations.append("TEXTURE_LIBRARY_CHANGED_UNDONE_REDONE_AND_RESTORED")
    report.append(f"textureAuthoringOperationCount={texture_operations}")
    report.append("assertion.textureWriteReadback.status=PASS")
    report.append("assertion.textureUndoRedoRestoration.status=PASS")
    report.append("assertion.textureDeletionScope.status=PASS")

    await_resource(
        client,
        "turboism://active/model/hierarchy",
        lambda value: value.get("ok") is True,
        "active model hierarchy",
    )
    report.append("assertion.hierarchy.status=PASS")

    history_resource = await_resource(
        client,
        "turboism://active/document/history",
        lambda value: value.get("availability") == "AVAILABLE",
        "active document history",
    )
    history = history_snapshot(client)
    for field in ("generation", "revision", "position"):
        require(
            history_resource.get(field) == history.get(field),
            f"history resource and history.read differ at {field}",
        )
    before_stale = history_identity(history)
    stale_history = tool_result(
        client,
        "turboism.history.undo",
        {
            "expectedGeneration": integer_value(history.get("generation"), "history.generation")
            + 1,
            "expectedRevision": integer_value(history.get("revision"), "history.revision"),
            "steps": 1,
        },
    )
    require(stale_history.get("ok") is False, "stale history guard unexpectedly succeeded")
    require(
        stale_history.get("outcome") == "REJECTED_STALE",
        "stale history guard did not report REJECTED_STALE",
    )
    require(
        before_stale == history_identity(history_snapshot(client)),
        "stale history guard changed native history",
    )
    report.append("assertion.historyRead.status=PASS")
    report.append("assertion.historyGuard.status=PASS")

    commands = resource_json(client, "turboism://host/editor-commands")
    available = set(array_value(commands.get("availableDirectCommands"), "available commands"))
    if "hide.or.restore.palette" in available:
        command_result = tool_call(
            client,
            "turboism.editor_commands.execute",
            {"kind": "direct", "commandId": "hide.or.restore.palette"},
        )
        require(command_result.get("status") == "EXECUTED", "safe direct command did not execute")
        tool_call(
            client,
            "turboism.editor_commands.execute",
            {"kind": "direct", "commandId": "hide.or.restore.palette"},
        )
        report.append("commandValidation=EXECUTED_AND_RESTORED")
    else:
        report.append("commandValidation=UNAVAILABLE")
    report.append("assertion.editorCommandCatalog.status=PASS")

    unknown = rpc_error(client, "resources/read", {"uri": "turboism://validation/not-found"})
    require(unknown.get("code") == -32002, "unknown resource did not map to -32002")
    report.append("assertion.resourceNotFound.status=PASS")

    if glue_version == "5.3.03":
        validate_authorized_model_open(client, state_root, task_id)
        report.append("assertion.authorizedOpenExistingTaskCopy.status=PASS")
        validate_authorized_fresh_model_open(client, state_root, task_id)
        report.append("assertion.authorizedOpenFreshDocumentGeometryBindings.status=PASS")
        validate_production_save_open(client, state_root, task_id)
        report.append("assertion.productionSaveAsOpenModifiedGeometryBindings.status=PASS")
    else:
        report.append("authorizedOpenExistingTaskCopy=NOT_ADMITTED_EXACT_VERSION")
    client.delete_session()
    report.append("assertion.sessionDelete.status=PASS")


def main() -> int:
    """CLI entrypoint for exact-host MCP validation runs."""
    if len(sys.argv) not in (3, 4) or (
        len(sys.argv) == 4
        and sys.argv[3]
        not in {
            "--read-only-inspection",
            "--head-edit",
            "--head-save",
            "--head-qa",
            "--native-observe",
            "--native-edit",
        }
    ):
        print(
            "usage: mcp-host-validation-client.py <turboism-home> <task-id> [--read-only-inspection|--head-edit|--head-save|--head-qa]",
            file=sys.stderr,
        )
        return 2
    native_edit = len(sys.argv) == 4 and sys.argv[3] == "--native-edit"
    native_observe = len(sys.argv) == 4 and sys.argv[3] == "--native-observe"
    read_only = native_observe or len(sys.argv) == 4 and sys.argv[3] == "--read-only-inspection"
    head_edit = len(sys.argv) == 4 and sys.argv[3] == "--head-edit"
    head_save = len(sys.argv) == 4 and sys.argv[3] == "--head-save"
    head_qa = len(sys.argv) == 4 and sys.argv[3] == "--head-qa"
    home = Path(sys.argv[1]).resolve()
    task_id = sanitize(sys.argv[2])
    state_root = home / "state"
    result_path = state_root / "mcp-host-validation.properties"
    connection_path = state_root / "dev.turboism.plugin.mcp" / "mcp-connection.json"
    token_path = state_root / "dev.turboism.plugin.mcp" / "mcp.token"
    report = ["schemaVersion=1", f"runId={task_id}", "client=python-stdlib-http"]
    status = "FAIL"
    client: McpClient | None = None
    mutations: list[str] = []
    try:
        connection = await_connection(connection_path, 300)
        endpoint = text_value(connection.get("endpoint"), "endpoint")
        require(
            "authorization" not in connection, "connection file contains authorization material"
        )
        token = token_path.read_text(encoding="utf-8").strip()
        require(bool(re.fullmatch(r"[0-9a-f]{64}", token)), "mcp.token is malformed")
        require(
            token not in connection_path.read_text(encoding="utf-8"),
            "connection file leaks the bearer token",
        )
        advertised_version = text_value(connection.get("protocolVersion"), "protocolVersion")
        report.append("assertion.connectionFile.status=PASS")
        report.append("assertion.tokenGatedConnection.status=PASS")
        client = (
            ReadOnlyInspectionClient
            if read_only
            else ResponseLossHeadEditingClient
            if head_edit
            else PacedHeadQaClient
            if head_qa
            else HeadPersistenceClient
            if head_save
            else McpClient
        )(endpoint, advertised_version, token)
        initialized = client.initialize()
        report.append("assertion.initialize.status=PASS")
        report.append(f"serverVersion={sanitize(str(initialized.get('protocolVersion')))}")

        inspection_history, authoring, render = _validate_protocol_catalog_and_baseline(
            client, state_root, read_only, report
        )
        if native_edit:
            mutations.append("NATIVE_CODEX_ONE_KEYFORM_ATTEMPTED")
            validate_native_editor(home, task_id, client, authoring)
            report.append(
                "assertion.realNativeAgentKeyformWriteReadbackUndoRedoRestore.status=PASS"
            )
            client.delete_session()
            status = "PASS"
            return 0
        if read_only:
            if native_observe:
                validate_native_observer(home, task_id, client)
                report.append("assertion.realNativeAgentResourcesAndImageDelivery.status=PASS")
                report.append("modelVisionAcceptance=REQUIRES_SEPARATE_REVIEW")
            capture_read_only_inventory(client, state_root, render["state"])
            report.append("assertion.readOnlyInventoryRepeatedResources.status=PASS")
            head_candidates = capture_head_candidate_authoring(client, state_root, render["state"])
            report.append(f"headCandidateStatus={head_candidates['status']}")
            finish_read_only_inspection(
                client, state_root, task_id, inspection_history, authoring, render
            )
            report.append("assertion.readOnlyInspectionHistoryAndRender.status=PASS")
            report.append("inspectionMode=READ_ONLY_INSPECTION")
            client.delete_session()
            report.append("assertion.sessionDelete.status=PASS")
            status = "PASS"
            return 0
        if head_edit or head_save or head_qa:
            _run_head_mode(
                client, state_root, task_id, render, head_save, head_qa, mutations, report
            )
            status = "PASS"
            return 0

        parameter_values = _run_full_validation_suite(client, state_root, task_id, report)
        rejected_count = validate_audit_input_guards(client, parameter_values)
        report.append(f"auditRejectedRequestCount={rejected_count}")
        report.append("assertion.auditPreflightNoMutation.status=PASS")
        # Glue's original-history invariant requires the untouched history tip. Run it before
        # other reversible matrices, whose final Undo intentionally leaves a Redo tail.
        glue_mutation, glue_version = validate_reversible_glue_authoring(client, task_id)
        mutations.append(glue_mutation)
        report.append(f"glueProviderVersion={sanitize(glue_version)}")
        for label in (
            "glueRead",
            "glueWriteReadback",
            "glueNoOpAndStale",
            "glueUndoRedo",
            "glueTransaction",
            "glueRollback",
            "glueFinalRestoration",
        ):
            report.append(f"assertion.{label}.status=PASS")
        mutations.append("ORDINARY_GEOMETRY_MATRIX_ATTEMPTED")
        validate_ordinary_geometry(client, state_root, task_id)
        report.append("assertion.ordinaryGeometryThreeKindsUndoRedoRestoration.status=PASS")
        mutations.append(validate_reversible_binding_inversion(client, parameter_values))
        report.append("assertion.explicitBindingScope.status=PASS")
        report.append("assertion.bindingUndoRedoRestoration.status=PASS")
        parameters = await_resource(
            client,
            "turboism://active/model/parameters",
            lambda value: (
                isinstance(value.get("parameters"), list) and bool(value.get("parameters"))
            ),
            "active model parameters",
        )
        parameter_values = array_value(parameters.get("parameters"), "parameters")
        report.append(f"parameterCount={len(parameter_values)}")
        report.append("assertion.parameterRead.status=PASS")
        mutations.append(validate_reversible_parameter_write(client, parameter_values))
        report.append("assertion.parameterWriteReadback.status=PASS")
        report.append("assertion.parameterWriteCleanup.status=PASS")
        _run_post_parameter_validation(client, state_root, task_id, glue_version, mutations, report)
        status = "PASS"
    except Exception as failure:
        report.append(f"error={sanitize(failure.__class__.__name__ + ': ' + str(failure))}")
    finally:
        if client is not None and client.session_id is not None:
            try:
                client.delete_session()
            except Exception as failure:
                report.append(f"cleanupError={sanitize(failure.__class__.__name__)}")
        report.append("authentication=bearer-write-gated")
        report.append("modelMutation=" + sanitize(",".join(mutations) if mutations else "NONE"))
        report.append(f"status={status}")
        publish_atomic(result_path, "\n".join(report) + "\n")
    return 0 if status == "PASS" else 1


if __name__ == "__main__":
    raise SystemExit(main())
