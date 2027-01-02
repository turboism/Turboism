"""HTTP transport, client wrappers, and JSON-RPC value helpers for MCP host validation."""

from __future__ import annotations

import json
import math
import os
import re
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any

from mcp_host_validation import call_facade

PROTOCOL_VERSION = "2025-11-25"


# Exact reviewed Cubism version set admitted by the compatibility records. The
# capability ledger reports this full set for operations whose backing
# capabilities verify on every reviewed artifact.
def reviewed_versions():
    # A task-local copy is staged by the runner; repository invocations read the table directly.
    """Handle reviewed versions."""
    here = Path(__file__).resolve()
    source = next(
        (
            candidate
            for candidate in (
                *(parent / "reviewed-releases.json" for parent in here.parents),
                *(
                    parent / "compatibility/cubism/reviewed-releases.json"
                    for parent in here.parents
                ),
            )
            if candidate.is_file()
        ),
        None,
    )
    if source is None:
        raise FileNotFoundError(f"reviewed-releases.json not found above {here}")
    data = json.loads(source.read_text(encoding="utf-8"))
    if data.get("format") != "turboism.reviewed-releases/v1":
        raise ValueError("invalid reviewed release table")
    versions = [r["version"] for r in data["releases"]]
    if (
        not versions
        or any(not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]{2}", v) for v in versions)
        or versions != sorted(set(versions), key=lambda v: tuple(map(int, v.split("."))))
    ):
        raise ValueError("invalid reviewed version order")
    return versions


ALL_REVIEWED_VERSIONS = reviewed_versions()
# Exact catalog only: discovery does not establish execution or visual acceptance.
EXPECTED_TOOLS = {
    "turboism.assets.binding.bind",
    "turboism.assets.binding.read",
    "turboism.assets.binding.result",
    "turboism.assets.images.cancel",
    "turboism.assets.images.register",
    "turboism.assets.images.result",
    "turboism.assets.relations.read",
    "turboism.assets.sources.read",
    "turboism.atlas.apply",
    "turboism.atlas.cancel",
    "turboism.atlas.plan",
    "turboism.atlas.read",
    "turboism.atlas.result",
    "turboism.authoring.bindings.initialize",
    "turboism.authoring.bindings.initialize_plan",
    "turboism.authoring.bindings.initialize_result",
    "turboism.authoring.keyforms.preview",
    "turboism.authoring.keyforms.result",
    "turboism.authoring.keyforms.write",
    "turboism.authoring.masks.read",
    "turboism.authoring.masks.result",
    "turboism.authoring.masks.write",
    "turboism.authoring.meshes.create",
    "turboism.authoring.meshes.create_plan",
    "turboism.authoring.meshes.create_result",
    "turboism.authoring.meshes.evaluated.read",
    "turboism.authoring.meshes.read",
    "turboism.authoring.meshes.triangulate",
    "turboism.authoring.properties.read",
    "turboism.authoring.properties.result",
    "turboism.authoring.properties.write",
    "turboism.authoring.rotations.read",
    "turboism.authoring.warps.read",
    "turboism.capabilities.read",
    "turboism.documents.file_result",
    "turboism.documents.new_model",
    "turboism.documents.new_result",
    "turboism.documents.read",
    "turboism.documents.save_as",
    "turboism.documents.open",
    "turboism.editor_commands.execute",
    "turboism.export.moc.cancel",
    "turboism.export.moc.execute",
    "turboism.export.moc.plan",
    "turboism.export.moc.result",
    "turboism.files.grant_status",
    "turboism.files.inspect",
    "turboism.files.inspect_result",
    "turboism.files.request_grant",
    "turboism.files.revoke_grant",
    "turboism.glues.read",
    "turboism.glues.write",
    "turboism.history.read",
    "turboism.history.redo",
    "turboism.history.undo",
    "turboism.model_objects.apply",
    "turboism.parameter_bindings.apply",
    "turboism.parameters.apply",
    "turboism.parameters.structure.apply",
    "turboism.parameters.structure.plan",
    "turboism.parameters.structure.read",
    "turboism.parameters.structure.result",
    "turboism.render.art_mesh",
    "turboism.render.capture",
    "turboism.render.deformer",
    "turboism.render.pose_grid",
    "turboism.render.interpolation",
    "turboism.render.pose_grid.cancel",
    "turboism.render.pose_grid.release",
    "turboism.render.pose_grid.result",
    "turboism.render.pose_grid.status",
    "turboism.render.state",
    "turboism.render.texture_atlas",
    "turboism.rig.mesh.plan",
    "turboism.rig.rotation.plan",
    "turboism.rig.transfer_geometry.plan",
    "turboism.rig.warp.plan",
    "turboism.textures.read",
    "turboism.textures.write",
    "turboism.transaction.execute",
    "turboism.validation.geometry",
    "turboism.validation.keyform_continuity",
    "turboism.validation.warp",
}

EXPECTED_RESOURCES = {
    "turboism://active/document",
    "turboism://active/model/overview",
    "turboism://active/model/hierarchy",
    "turboism://active/model/clip-masks",
    "turboism://active/model/parameters",
    "turboism://active/model/statistics",
    "turboism://active/model/textures",
    "turboism://active/model/parameter-bindings",
    "turboism://active/document/history",
    "turboism://environment/cubism-core",
    "turboism://environment/workspace",
    "turboism://environment/workspace/layout",
    "turboism://environment/diagnostics",
    "turboism://environment/runtime-diagnostics",
    "turboism://host/editor-commands",
}
EXPECTED_TEMPLATES = {
    "turboism://active/model/parameters/{parameterId}",
    "turboism://active/model/parameters/{parameterId}/bindings",
}
EXPECTED_PROMPTS = {
    "inspect_active_document",
    "edit_model_structure",
    "normalize_parameters",
    "repair_parameter_bindings",
    "recover_document_history",
    "run_editor_command",
    "diagnose_environment",
    "inspect_model_diagnostics",
}


class ValidationFailure(RuntimeError):
    """Exception raised for validation failure."""

    pass


class NoRedirect(urllib.request.HTTPRedirectHandler):
    """No redirect representation."""

    def redirect_request(
        self, req: Any, fp: Any, code: int, msg: str, headers: Any, newurl: str
    ) -> None:
        """Handle redirect request for req, fp, code."""
        raise ValidationFailure("MCP validation must not follow HTTP redirects")


class McpClient:
    """Mcp client representation."""

    def __init__(self, endpoint: str, advertised_version: str, token: str) -> None:
        parsed = urllib.parse.urlsplit(endpoint)
        if (
            parsed.scheme != "http"
            or parsed.hostname != "127.0.0.1"
            or parsed.username is not None
            or parsed.password is not None
            or parsed.path != "/mcp"
            or parsed.query
            or parsed.fragment
            or parsed.port is None
            or not 1 <= parsed.port <= 65535
        ):
            raise ValidationFailure("connection endpoint is not numeric loopback /mcp")
        # Never send local model data through an inherited HTTP proxy or redirect.
        self.opener = urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirect())
        if advertised_version != PROTOCOL_VERSION:
            raise ValidationFailure("connection protocol version is unexpected")
        self.endpoint = endpoint
        self.protocol_version = advertised_version
        self.token = token
        self.session_id: str | None = None
        self.next_id = 1

    def initialize(self) -> dict[str, Any]:
        """Handle initialize."""
        status, headers, body = self._post(
            {
                "jsonrpc": "2.0",
                "id": self._id(),
                "method": "initialize",
                "params": {
                    "protocolVersion": PROTOCOL_VERSION,
                    "capabilities": {},
                    "clientInfo": {"name": "turboism-exact-host-validation", "version": "1"},
                },
            },
            include_session=False,
            include_version=False,
        )
        require(status == 200, f"initialize HTTP status={status}")
        self.session_id = headers.get("mcp-session-id")
        require(bool(self.session_id), "initialize omitted MCP-Session-Id")
        result = rpc_result(body)
        require(result.get("protocolVersion") == PROTOCOL_VERSION, "protocol negotiation mismatch")
        capabilities = object_value(result.get("capabilities"), "capabilities")
        require(set(capabilities) >= {"tools", "resources", "prompts"}, "capabilities incomplete")
        status, _, notification_body = self._post(
            {"jsonrpc": "2.0", "method": "notifications/initialized"}
        )
        require(status == 202 and not notification_body, "initialized notification failed")
        return result

    def call(self, method: str, params: dict[str, Any] | None = None) -> dict[str, Any]:
        """Handle call for method, params."""
        request: dict[str, Any] = {
            "jsonrpc": "2.0",
            "id": self._id(),
            "method": method,
        }
        if params is not None:
            request["params"] = params
        status, _, body = self._post(request)
        require(status == 200, f"{method} HTTP status={status}")
        return rpc_result(body)

    def delete_session(self) -> None:
        """Delete session."""
        if self.session_id is None:
            return
        request = urllib.request.Request(self.endpoint, method="DELETE")
        request.add_header("MCP-Session-Id", self.session_id)
        request.add_header("Authorization", "Bearer " + self.token)
        try:
            with self.opener.open(request, timeout=15) as response:
                require(response.status == 200, f"DELETE session HTTP status={response.status}")
        except urllib.error.HTTPError as failure:
            raise ValidationFailure(f"DELETE session HTTP status={failure.code}") from failure
        finally:
            self.session_id = None

    def _id(self) -> int:
        value = self.next_id
        self.next_id += 1
        return value

    def _post(
        self,
        message: dict[str, Any],
        *,
        include_session: bool = True,
        include_version: bool = True,
    ) -> tuple[int, dict[str, str], bytes]:
        request = urllib.request.Request(
            self.endpoint,
            data=json.dumps(message, separators=(",", ":")).encode("utf-8"),
            method="POST",
        )
        request.add_header("Accept", "application/json, text/event-stream")
        request.add_header("Content-Type", "application/json")
        request.add_header("Authorization", "Bearer " + self.token)
        if include_version:
            request.add_header("MCP-Protocol-Version", self.protocol_version)
        if include_session and self.session_id is not None:
            request.add_header("MCP-Session-Id", self.session_id)
        try:
            with self.opener.open(request, timeout=45) as response:
                return response.status, lower_headers(response.headers.items()), response.read()
        except urllib.error.HTTPError as failure:
            return failure.code, lower_headers(failure.headers.items()), failure.read()


class ReadOnlyInspectionClient(McpClient):
    """Test-lane allowlist: reject writes before any HTTP request is constructed."""

    TOOLS = frozenset(
        {
            "turboism.capabilities.read",
            "turboism.history.read",
            "turboism.render.state",
            "turboism.render.capture",
            "turboism.authoring.meshes.read",
            "turboism.authoring.warps.read",
            "turboism.authoring.rotations.read",
        }
    )
    METHODS = frozenset(
        {"tools/list", "resources/list", "resources/templates/list", "prompts/list"}
    )

    def call(self, method, params=None):
        """Handle call for method, params."""
        allowed = method in self.METHODS
        if method == "tools/call":
            allowed = isinstance(params, dict) and params.get("name") in self.TOOLS
        elif method == "resources/read":
            allowed = isinstance(params, dict) and params.get("uri") in EXPECTED_RESOURCES
        elif method == "prompts/get":
            allowed = isinstance(params, dict) and params.get("name") in {
                "inspect_active_document",
                "diagnose_environment",
                "inspect_model_diagnostics",
            }
        require(allowed, "Read-only inspection rejected operation")
        return super().call(method, params)


class HeadEditingClient(ReadOnlyInspectionClient):
    """Closed test lane: geometry and pose/history only; no file or structure mutation."""

    TOOLS = ReadOnlyInspectionClient.TOOLS | frozenset(
        {
            "turboism.authoring.keyforms.preview",
            "turboism.authoring.keyforms.write",
            "turboism.authoring.keyforms.result",
            "turboism.history.undo",
            "turboism.history.redo",
            "turboism.render.pose_grid",
            "turboism.render.pose_grid.result",
            "turboism.render.pose_grid.release",
        }
    )


class InjectedWriteResponseLoss(ConnectionError):
    """Test-only response discarded after HTTP completion, before JSON-RPC decoding."""


class ResponseLossHeadEditingClient(HeadEditingClient):
    """Drop exactly one keyform-write response; preserve the same live MCP session."""

    injected_response_losses = 0

    def _post(self, message, **options):
        response = super()._post(message, **options)
        params = message.get("params", {})
        if (
            message.get("method") == "tools/call"
            and isinstance(params, dict)
            and params.get("name") == "turboism.authoring.keyforms.write"
            and self.injected_response_losses == 0
        ):
            self.injected_response_losses += 1
            # Do not inspect, retain, or return the write's status/body to the workflow.
            # This models loss at the receiving client boundary, not server crash/rollback.
            raise InjectedWriteResponseLoss("Injected keyform response loss before RPC decode")
        return response


def reconcile_injected_keyform_write(client, request, evidence):
    """Handle reconcile injected keyform write for client, request, evidence."""
    loss = {
        "boundary": "AFTER_HTTP_READ_BEFORE_JSON_RPC_DECODE",
        "writeAttempts": 1,
        "responseDiscarded": False,
        "resultQueries": 0,
        "writeReplayed": False,
    }
    evidence["responseLoss"] = loss
    try:
        call_facade(
            "tool_result", tool_result, client, "turboism.authoring.keyforms.write", request
        )
    except InjectedWriteResponseLoss:
        loss["responseDiscarded"] = True
    else:
        raise ValidationFailure("Expected keyform response loss was not injected")
    # No replay, new operation ID, reconnect or inference from current geometry.
    # NOT_FOUND/unknown does not authorize cleanup; the caller has no receipt yet.
    loss["resultQueries"] += 1
    result = call_facade(
        "tool_result",
        tool_result,
        client,
        "turboism.authoring.keyforms.result",
        {"operationId": request["operationId"]},
    )
    require(
        result.get("operationId") == request["operationId"]
        and result.get("ok") is True
        and result.get("outcome") == "APPLIED"
        and isinstance(result.get("receipt"), dict),
        "Lost write response could not be reconciled; do not replay or clean up",
    )
    loss["resultQueries"] += 1
    repeated = call_facade(
        "tool_result",
        tool_result,
        client,
        "turboism.authoring.keyforms.result",
        {"operationId": request["operationId"]},
    )
    require(repeated == result, "Retained keyform result changed across read-only queries")
    loss["retainedResultStable"] = True
    return result


class PacedHeadQaClient(HeadEditingClient):
    """Stay below the reviewed wrapper's existing 600/minute budget; never replay a request."""

    def _pace(self):
        previous = getattr(self, "_previous_request", None)
        now = time.monotonic()
        if previous is not None:
            delay = 0.2 - (now - previous)
            if delay > 0:
                time.sleep(delay)
        self._previous_request = time.monotonic()

    def _post(self, message, **options):
        self._pace()
        return super()._post(message, **options)

    def delete_session(self):
        """Delete session."""
        if self.session_id is not None:
            self._pace()
        return super().delete_session()


class HeadPersistenceClient(HeadEditingClient):
    """Head rig file validation: grant-bound CMO3 commands only, no binding initialization."""

    TOOLS = HeadEditingClient.TOOLS | frozenset(
        {
            "turboism.files.request_grant",
            "turboism.files.grant_status",
            "turboism.documents.read",
            "turboism.documents.open",
            "turboism.documents.save_as",
            "turboism.documents.file_result",
        }
    )


def collect_pages(client: McpClient, method: str, key: str) -> list[Any]:
    """Collect pages."""
    values: list[Any] = []
    cursor: str | None = None
    while True:
        params = {} if cursor is None else {"cursor": cursor}
        page = client.call(method, params)
        values.extend(array_value(page.get(key), key))
        next_cursor = page.get("nextCursor")
        if next_cursor is None:
            return values
        cursor = text_value(next_cursor, "nextCursor")


def await_resource(
    client: McpClient,
    uri: str,
    ready: Any,
    label: str,
    timeout_seconds: int = 300,
) -> dict[str, Any]:
    """Handle await resource for client, uri, ready."""
    deadline = time.monotonic() + timeout_seconds
    last: dict[str, Any] | None = None
    last_error: Exception | None = None
    while time.monotonic() < deadline:
        try:
            last = resource_json(client, uri)
            if ready(last):
                return last
        except Exception as failure:
            last_error = failure
        time.sleep(1)
    detail = last_error.__class__.__name__ if last_error else sanitize(str(last))
    raise ValidationFailure(f"{label} did not become ready ({detail})")


def resource_json(client: McpClient, uri: str) -> dict[str, Any]:
    """Handle resource json for client, uri."""
    result = client.call("resources/read", {"uri": uri})
    contents = array_value(result.get("contents"), "contents")
    require(len(contents) == 1, f"resource {uri} returned {len(contents)} contents")
    content = object_value(contents[0], "resource content")
    require(content.get("mimeType") == "application/json", "resource MIME type mismatch")
    text = text_value(content.get("text"), "resource text")
    return object_value(json.loads(text), "resource JSON")


def tool_result(client: McpClient, name: str, arguments: dict[str, Any]) -> dict[str, Any]:
    """Handle tool result for client, name, arguments."""
    result = client.call("tools/call", {"name": name, "arguments": arguments})
    structured = object_value(result.get("structuredContent"), "structuredContent")
    contents = array_value(result.get("content"), "tool content")
    require(len(contents) == 1, "tool content block count mismatch")
    block = object_value(contents[0], "tool content block")
    require(block.get("type") == "text", "tool content block is not text")
    require(
        json.loads(text_value(block.get("text"), "tool text")) == structured,
        "tool text differs from structuredContent",
    )
    return structured


def tool_call(client: McpClient, name: str, arguments: dict[str, Any]) -> dict[str, Any]:
    """Handle tool call for client, name, arguments."""
    structured = call_facade("tool_result", tool_result, client, name, arguments)
    if structured.get("ok") is False:
        details: dict[str, Any] = {
            key: structured[key] for key in ("outcome", "diagnosticId", "code") if key in structured
        }
        if isinstance(structured.get("error"), dict):
            details["errorCode"] = structured["error"].get("code")
        steps = []
        for step in structured.get("steps", []):
            if not isinstance(step, dict):
                continue
            output = step.get("output")
            output = output if isinstance(output, dict) else {}
            error = output.get("error")
            if output.get("ok") is not False and not step.get("diagnosticId"):
                continue
            steps.append(
                {
                    "id": step.get("id"),
                    "diagnosticId": step.get("diagnosticId"),
                    "outcome": output.get("outcome"),
                    "errorCode": error.get("code")
                    if isinstance(error, dict)
                    else output.get("code"),
                }
            )
        details["failedSteps"] = steps
        details["completedStepCount"] = len(structured.get("steps", [])) - len(steps)
        raise ValidationFailure(f"tool {name} failed: {sanitize(json.dumps(details))}")
    return structured


def rpc_error(client: McpClient, method: str, params: dict[str, Any]) -> dict[str, Any]:
    """Handle rpc error for client, method, params."""
    request = {"jsonrpc": "2.0", "id": client._id(), "method": method, "params": params}
    status, _, body = client._post(request)
    require(status == 200, f"{method} error HTTP status={status}")
    envelope = object_value(json.loads(body), "RPC envelope")
    return object_value(envelope.get("error"), "RPC error")


def rpc_result(body: bytes) -> dict[str, Any]:
    """Handle rpc result for body."""
    envelope = object_value(json.loads(body), "RPC envelope")
    if "error" in envelope:
        error = object_value(envelope["error"], "RPC error")
        raise ValidationFailure(
            f"RPC error code={error.get('code')} message={sanitize(str(error.get('message')))}"
        )
    return object_value(envelope.get("result"), "RPC result")


def await_connection(path: Path, timeout_seconds: int) -> dict[str, Any]:
    """Handle await connection for path, timeout_seconds."""
    deadline = time.monotonic() + timeout_seconds
    last_error: Exception | None = None
    while time.monotonic() < deadline:
        try:
            if path.is_file():
                return object_value(json.loads(path.read_text(encoding="utf-8")), "connection file")
        except Exception as failure:
            last_error = failure
        time.sleep(0.5)
    detail = last_error.__class__.__name__ if last_error else "missing"
    raise ValidationFailure(f"MCP connection file timed out ({detail})")


def assert_no_absolute_paths(value: Any, path: str = "$") -> None:
    """Assert no absolute paths."""
    if isinstance(value, dict):
        for key, item in value.items():
            lower = str(key).lower()
            if lower in {"filepath", "projectdirectory", "path"} and item is not None:
                raise ValidationFailure(f"absolute path field exposed at {path}.{key}")
            assert_no_absolute_paths(item, f"{path}.{key}")
    elif isinstance(value, list):
        for index, item in enumerate(value):
            assert_no_absolute_paths(item, f"{path}[{index}]")


def assert_sanitized_diagnostics(value: dict[str, Any]) -> None:
    """Assert sanitized diagnostics."""
    assert_no_absolute_paths(value)
    for item in array_value(value.get("problems"), "diagnostic problems"):
        problem = object_value(item, "diagnostic problem")
        require(
            set(problem) == {"code", "severity", "message"},
            "diagnostic problem exposed unexpected fields",
        )
        message = text_value(problem.get("message"), "diagnostic message")
        require("\n" not in message and "\r" not in message, "diagnostic message is multiline")
        require(len(message) <= 512, "diagnostic message exceeds bound")
        require("file:" not in message.lower(), "diagnostic message exposed file URI")


def publish_atomic(path: Path, text: str) -> None:
    """Publish atomic."""
    path.parent.mkdir(parents=True, exist_ok=True)
    temporary = path.with_suffix(path.suffix + ".tmp")
    temporary.write_text(text, encoding="utf-8")
    os.replace(temporary, path)


def require(condition: object, message: str) -> None:
    """Handle require for condition, message."""
    if not condition:
        raise ValidationFailure(message)


def object_value(value: Any, label: str) -> dict[str, Any]:
    """Handle object value for value, label."""
    if not isinstance(value, dict):
        raise ValidationFailure(f"{label} is not an object")
    return value


def array_value(value: Any, label: str) -> list[Any]:
    """Handle array value for value, label."""
    if not isinstance(value, list):
        raise ValidationFailure(f"{label} is not an array")
    return value


def text_value(value: Any, label: str) -> str:
    """Handle text value for value, label."""
    if not isinstance(value, str) or not value:
        raise ValidationFailure(f"{label} is not non-empty text")
    return value


def integer_value(value: Any, label: str) -> int:
    """Handle integer value for value, label."""
    if not isinstance(value, int) or isinstance(value, bool):
        raise ValidationFailure(f"{label} is not an integer")
    return value


def finite_number(value: Any, label: str) -> float:
    """Handle finite number for value, label."""
    if not isinstance(value, (int, float)) or isinstance(value, bool):
        raise ValidationFailure(f"{label} is not a number")
    result = float(value)
    if not math.isfinite(result):
        raise ValidationFailure(f"{label} is not finite")
    return result


def lower_headers(items: Any) -> dict[str, str]:
    """Handle lower headers for items."""
    return {str(key).lower(): str(value) for key, value in items}


def sanitize(value: str) -> str:
    """Handle sanitize for value."""
    text = " ".join(value.replace("\r", " ").replace("\n", " ").split())
    filtered = "".join(character if 32 <= ord(character) < 127 else "?" for character in text)
    return filtered[:512] or "unknown"
