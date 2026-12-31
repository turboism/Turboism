"""Native stdio observation and editing proxies for MCP host validation."""

from __future__ import annotations

import base64
import hashlib
import json
import os
import re
import signal
import struct
import subprocess
import sys
from pathlib import Path

from mcp_host_validation import client_hooks as _hooks
from mcp_host_validation.client_hooks import (
    await_connection,
    collect_pages,
    history_guard_arguments,
    history_snapshot,
    ordinary_edit,
    ordinary_poses,
    read_stored_object,
    tool_call,
    validate_ordinary_pose_capture,
)
from mcp_host_validation.stored_and_poses import stored_rows_equal
from mcp_host_validation.transport import (
    McpClient,
    finite_number,
    object_value,
    publish_atomic,
    require,
)


class NativeObservationProxy:
    """Test-only MCP projection. No file paths, history/pose writes or generic dispatch."""

    TOOLS = frozenset({"turboism.render.state", "turboism.render.capture"})
    URIS = frozenset({"turboism://active/document", "turboism://active/model/overview"})

    def __init__(
        self, client, state_root, task_id, require_vision_canary=False, expected_harness="claude"
    ):
        self.client, self.state_root = client, state_root
        self.require_vision_canary = require_vision_canary
        self.expected_harness = expected_harness
        self.trace = {
            "runId": task_id,
            "modelMutation": "NONE",
            "calls": [],
            "images": [],
            "rejected": 0,
        }
        self.initialized = False

    def dispatch(self, method, params):
        """Handle dispatch for method, params."""
        require(
            len(self.trace["calls"]) < (64 if isinstance(self, NativeEditingProxy) else 32),
            "Native observer request budget exceeded",
        )
        if params is None and method in {
            "tools/list",
            "resources/list",
            "resources/templates/list",
            "notifications/initialized",
        }:
            params = {}
        require(isinstance(params, dict) and len(params) <= 64, "Invalid observer parameters")
        # MCP envelope extensions are advisory: project only operation fields and never forward extensions.
        fields = {
            "initialize": {"protocolVersion", "capabilities", "clientInfo"},
            "notifications/initialized": set(),
            "tools/list": {"cursor"},
            "resources/list": {"cursor"},
            "resources/templates/list": {"cursor"},
            "resources/read": {"uri"},
            "tools/call": {"name", "arguments"},
        }
        kept = fields.get(method, set())
        ignored = len(set(params) - kept)
        params = {key: value for key, value in params.items() if key in kept}
        self.trace["calls"].append({"method": method, "ignoredProtocolFields": ignored})
        if method == "tools/call" and "arguments" not in params:
            params["arguments"] = {}
        if method == "initialize":
            require(not self.initialized, "Observer already initialized")
            self.initialized = True
            result = self.client.initialize()
            return {**result, "capabilities": {"tools": {}, "resources": {}}}
        require(self.initialized, "Observer not initialized")
        if method == "notifications/initialized":
            return None
        if method == "tools/list":
            require(
                set(params) <= {"cursor"} and params.get("cursor") is None,
                "Observer catalog does not accept cursor",
            )
            return {
                "tools": [
                    t
                    for t in collect_pages(self.client, "tools/list", "tools")
                    if t["name"] in self.TOOLS
                ]
            }
        if method == "resources/list":
            require(
                set(params) <= {"cursor"} and params.get("cursor") is None,
                "Observer catalog does not accept cursor",
            )
            return {
                "resources": [
                    r
                    for r in collect_pages(self.client, "resources/list", "resources")
                    if r["uri"] in self.URIS
                ]
            }
        if method == "resources/templates/list":
            require(
                set(params) <= {"cursor"} and params.get("cursor") is None,
                "Observer templates do not accept cursor",
            )
            return {"resourceTemplates": []}
        if method in {"resources/read", "tools/call"} and self.require_vision_canary:
            ready = self.state_root / "native-observe-vision-ready.json"
            require(
                ready.is_file() and not ready.is_symlink() and ready.stat().st_size <= 4096,
                "Image canary not verified",
            )
            gate = json.loads(ready.read_text())
            require(
                set(gate) == {"schemaVersion", "harness", "visionCanaryPassed", "model"}
                and gate["schemaVersion"] == 1
                and gate["harness"] == self.expected_harness
                and gate["visionCanaryPassed"] is True
                and isinstance(gate["model"], str)
                and gate["model"]
                and (self.expected_harness != "codex" or gate["model"] == "gpt-6.1-sol"),
                "Image canary not verified",
            )
            self.trace["visionCanaryGateVerified"] = True
        if method == "resources/read":
            require(
                set(params) == {"uri"} and params["uri"] in self.URIS, "Observer resource rejected"
            )
            self.trace["calls"][-1]["uri"] = params["uri"]
            return self.client.call(method, params)
        require(
            method == "tools/call"
            and set(params) == {"name", "arguments"}
            and params["name"] in self.TOOLS,
            "Observer operation rejected",
        )
        args = params["arguments"]
        require(isinstance(args, dict), "Invalid observer tool arguments")
        self.trace["calls"][-1]["tool"] = params["name"]
        if params["name"] not in NativeObservationProxy.TOOLS:
            return self.edit_dispatch(params["name"], args)
        if params["name"] == "turboism.render.state":
            require(not args, "Observer state arguments rejected")
        else:
            require(
                set(args) == {"expectedState", "width", "height"}
                and type(args["width"]) is int
                and type(args["height"]) is int
                and args["width"] == args["height"] == 512
                and len(self.trace["images"]) < 2,
                "Observer capture budget/arguments rejected",
            )
        result = self.client.call(method, params)
        if params["name"] == "turboism.render.capture":
            projection = object_value(result.get("structuredContent"), "observer capture result")
            require(projection.get("ok") is True, "Native observer capture failed")
            blocks = [b for b in result.get("content", []) if b.get("type") == "image"]
            require(
                len(blocks) == 1 and blocks[0].get("mimeType") == "image/png",
                "Observer missing typed PNG",
            )
            data = base64.b64decode(blocks[0]["data"], validate=True)
            require(len(data) <= 1024 * 1024, "Observer PNG exceeds budget")
            require(
                data[:16] == b"\x89PNG\r\n\x1a\n\x00\x00\x00\x0dIHDR"
                and len(data) >= 33
                and struct.unpack(">II", data[16:24]) == (512, 512)
                and projection.get("width") == projection.get("height") == 512
                and projection.get("byteLength") == len(data)
                and projection.get("state") == args["expectedState"],
                "Observer PNG/state metadata mismatch",
            )
            digest = hashlib.sha256(data).hexdigest()
            require(digest == projection.get("sha256"), "Observer PNG hash mismatch")
            self.trace["images"].append(
                {
                    "sha256": digest,
                    "captureId": projection["captureId"],
                    "state": projection["state"],
                }
            )
            (self.state_root / f"mcp-native-observe-{len(self.trace['images'])}.png").write_bytes(
                data
            )
        return result


class NativeEditingProxy(NativeObservationProxy):
    """One model-authored preview/write, scoped to an observed independent synthetic mesh form."""

    TOOLS = NativeObservationProxy.TOOLS | frozenset(
        {
            "turboism.authoring.meshes.read",
            "turboism.authoring.keyforms.preview",
            "turboism.authoring.keyforms.write",
            "turboism.authoring.keyforms.result",
        }
    )

    def __init__(self, client, state_root, task_id, scope):
        super().__init__(client, state_root, task_id, True, "codex")
        self.scope, self.snapshots, self.preview, self.expected = scope, {}, None, None
        self.trace["modelMutation"] = "ONE_BOUNDED_ORDINARY_MESH_FORM"

    def edit_dispatch(self, name, args):
        """Handle edit dispatch for name, args."""
        if name == "turboism.authoring.meshes.read":
            require(
                set(args) <= {"documentId", "modelId", "objectId", "snapshotId", "offset", "limit"}
                and all(
                    args.get(k) == self.scope[k] for k in ("documentId", "modelId", "objectId")
                ),
                "Edit read scope rejected",
            )
            result = self.client.call("tools/call", {"name": name, "arguments": args})
            data = object_value(result.get("structuredContent"), "edit read")
            require(
                data.get("ok") is True and data.get("totalRows", 100001) <= 2048,
                "Edit read unavailable/over budget",
            )
            token = data["snapshotId"]
            cached = self.snapshots.setdefault(token, {"data": data, "rows": {}})
            require(
                data["state"] == cached["data"]["state"]
                and data["totalRows"] == cached["data"]["totalRows"],
                "Mixed edit snapshot pages",
            )
            for index, row in enumerate(data["rows"], data["offset"]):
                require(
                    index not in cached["rows"] or cached["rows"][index] == row,
                    "Edit snapshot page changed",
                )
                cached["rows"][index] = row
            if (
                len(cached["rows"]) == data["totalRows"]
                and self.expected is not None
                and self.trace.get("write", {}).get("outcome") == "APPLIED"
            ):
                actual = [cached["rows"][i] for i in range(data["totalRows"])]
                if stored_rows_equal(actual, self.expected):
                    self.trace["agentReadbackVerified"] = True
            return result
        if name == "turboism.authoring.keyforms.result":
            require(
                args == {"operationId": self.scope["operationId"]}, "Edit result scope rejected"
            )
            result = self.client.call("tools/call", {"name": name, "arguments": args})
            data = object_value(result.get("structuredContent"), "edit retained result")
            if (
                self.trace.get("writeAttempted")
                and data.get("operationId") == self.scope["operationId"]
                and data.get("outcome") == "APPLIED"
                and data.get("receipt")
            ):
                self.trace["write"] = data
            return result
        require(
            name in {"turboism.authoring.keyforms.preview", "turboism.authoring.keyforms.write"},
            "Edit operation rejected",
        )
        require(
            set(args) == {"documentId", "modelId", "operationId", "targets"}
            and all(args.get(k) == self.scope[k] for k in ("documentId", "modelId", "operationId")),
            "Edit request identity rejected",
        )
        targets = args["targets"]
        require(isinstance(targets, list) and len(targets) == 1, "Edit permits one target")
        target = targets[0]
        require(
            set(target) == {"kind", "objectId", "snapshotId", "edits"}
            and target["kind"] == "art_mesh"
            and target["objectId"] == self.scope["objectId"],
            "Edit target rejected",
        )
        cached = self.snapshots.get(target["snapshotId"])
        require(
            cached is not None and len(cached["rows"]) == cached["data"]["totalRows"],
            "Read complete stored snapshot before planning",
        )
        rows = [cached["rows"][i] for i in range(cached["data"]["totalRows"])]
        require(
            isinstance(target["edits"], list) and len(target["edits"]) == 1, "Edit permits one form"
        )
        edit = target["edits"][0]
        require(
            set(edit) == {"formGuid", "coordinates", "positions"}
            and edit["formGuid"] == self.scope["formGuid"]
            and edit["coordinates"] == self.scope["coordinates"],
            "Edit form/tuple rejected",
        )
        require(
            any(
                r.get("kind") == "ordinary_write_eligibility"
                and r.get("formGuid") == edit["formGuid"]
                and r.get("snapshotEligible") is True
                for r in rows
            ),
            "Edit form not independently eligible",
        )
        points = sorted(
            [
                r
                for r in rows
                if r.get("kind") == "form_point" and r.get("formGuid") == edit["formGuid"]
            ],
            key=lambda r: r["index"],
        )
        require(
            1 < len(points) <= 128
            and [r["index"] for r in points] == list(range(len(points)))
            and isinstance(edit["positions"], list)
            and len(edit["positions"]) == len(points),
            "Edit point count rejected",
        )
        span = max(r["x"] for r in points) - min(r["x"] for r in points)
        changed = []
        expected = json.loads(json.dumps(rows))
        for index, (old, new) in enumerate(zip(points, edit["positions"], strict=False)):
            require(isinstance(new, dict) and set(new) == {"x", "y"}, "Edit point fields rejected")
            x, y = finite_number(new["x"], "edit x"), finite_number(new["y"], "edit y")
            require(stored_rows_equal([{"y": old["y"]}], [{"y": y}]), "Only x may change")
            if not stored_rows_equal([{"x": old["x"]}], [{"x": x}]):
                require(
                    0 < x - old["x"] <= min(4, span / 32), "Edit exceeds small positive x budget"
                )
                changed.append(index)
                next(
                    r
                    for r in expected
                    if r.get("kind") == "form_point"
                    and r.get("formGuid") == edit["formGuid"]
                    and r["index"] == index
                )["x"] = x
        require(len(changed) == 1, "Edit requires exactly one changed vertex")
        if name.endswith(".write"):
            require(
                self.preview == args and not self.trace.get("writeAttempted"),
                "Exact successful preview required; no write replay",
            )
            self.trace["writeAttempted"] = True
            publish_atomic(
                self.state_root / "mcp-native-observe-proxy.json", json.dumps(self.trace)
            )
        result = self.client.call("tools/call", {"name": name, "arguments": args})
        data = object_value(result.get("structuredContent"), "edit result")
        if name.endswith(".preview"):
            require(data.get("ok") is True and data.get("applied") is False, "Edit preview failed")
            self.preview, self.expected = json.loads(json.dumps(args)), expected
            publish_atomic(
                self.state_root / "mcp-native-edit-plan-private.json",
                json.dumps({"before": rows, "expected": expected, "request": args}),
            )
            self.trace["previewVerified"] = True
        else:
            self.trace["write"] = data
            require(
                data.get("outcome") == "APPLIED" and data.get("receipt"),
                "Edit did not return confirmed commit",
            )
        return result


def native_observation_stdio(home, task_id):
    """Handle native observation stdio for home, task_id."""
    state = home / "state"
    connection = await_connection(state / "dev.turboism.plugin.mcp/mcp-connection.json", 30)
    token = (state / "dev.turboism.plugin.mcp/mcp.token").read_text().strip()
    require(bool(re.fullmatch(r"[0-9a-f]{64}", token)), "Malformed observer token")
    client = McpClient(connection["endpoint"], connection["protocolVersion"], token)
    runtime = json.loads((home / "native-observe/runtime.json").read_text())
    editing = runtime.get("workflow") == "keyform-edit"
    proxy = (
        NativeEditingProxy(
            client, state, task_id, json.loads((state / "mcp-native-edit-scope.json").read_text())
        )
        if editing
        else NativeObservationProxy(
            client,
            state,
            task_id,
            require_vision_canary=runtime.get("harness") in {"claude", "codex"},
            expected_harness=runtime.get("harness"),
        )
    )
    try:
        while True:
            line = sys.stdin.buffer.readline(65537)
            if not line:
                break
            require(len(line) <= 65536 and line.endswith(b"\n"), "Observer input budget exceeded")
            message = json.loads(line)
            request_id = message.get("id")
            try:
                require(
                    isinstance(message, dict) and message.get("jsonrpc") == "2.0",
                    "Invalid observer message",
                )
                result = proxy.dispatch(message.get("method"), message.get("params", {}))
                reply = {"jsonrpc": "2.0", "id": request_id, "result": result}
            except Exception as failure:
                proxy.trace["rejected"] += 1
                proxy.trace["lastRejectionType"] = type(failure).__name__
                reply = {
                    "jsonrpc": "2.0",
                    "id": request_id,
                    "error": {
                        "code": -32602,
                        "message": "Native observer request failed; no automatic replay",
                    },
                }
            publish_atomic(
                state / "mcp-native-observe-proxy.json", json.dumps(proxy.trace, indent=2) + "\n"
            )
            if request_id is not None:
                print(json.dumps(reply, separators=(",", ":")), flush=True)
    finally:
        client.delete_session()


def validate_native_observer(home, task_id, client, *, editing=False):
    """Validate native observer."""
    runtime_path = home / "native-observe/runtime.json"
    runtime = json.loads(runtime_path.read_text())
    before = tool_call(client, "turboism.render.state", {})
    process = subprocess.Popen(
        [
            runtime["javaExecutable"],
            "-Djava.awt.headless=true",
            "-cp",
            str(home / "native-observe/probe.jar"),
            "dev.turboism.plugin.acp.NativeObserve",
            str(runtime_path),
            str(home),
            task_id,
            str(Path(sys.executable).resolve()),
            str(Path(__file__).resolve()),
        ],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
        start_new_session=True,
    )
    try:
        process.wait(timeout=300)
    finally:
        # Only this sidecar's newly created process group; never the shared worker or host.
        # Closing a harness is not evidence of cancelling any host operation.
        try:
            os.killpg(process.pid, signal.SIGTERM)
        except ProcessLookupError:
            pass
        try:
            process.wait(timeout=5)
        except subprocess.TimeoutExpired:
            try:
                os.killpg(process.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass
            process.wait(timeout=5)
    if not editing:
        require(
            before == tool_call(client, "turboism.render.state", {}),
            "Native observer changed render state",
        )
    require(
        process.returncode == 0,
        "Real native observer did not complete; inspect private typed report",
    )
    report = json.loads((home / "state/mcp-native-observe-private.json").read_text())
    trace = json.loads((home / "state/mcp-native-observe-proxy.json").read_text())
    require(
        report.get("status") == "CAPTURE_DELIVERED_REVIEW_REQUIRED" and trace["rejected"] == 0,
        "Native observer did not deliver an image",
    )
    if runtime.get("harness") in {"claude", "codex"}:
        require(
            report.get("visionCanaryPassed") is True
            and trace.get("visionCanaryGateVerified") is True,
            "Native image canary or tool isolation not verified",
        )
    if runtime.get("harness") == "claude":
        require(report.get("systemToolsVerified") is True, "Claude tool catalog not verified")
    if runtime.get("harness") == "codex":
        require(
            report.get("model") == "gpt-6.1-sol"
            and report.get("runtimeDeclaredImageInput") is True
            and report.get("configurationIsolationVerified") is True,
            "Codex model/config isolation not verified",
        )
    require(
        trace["images"]
        and [i["sha256"] for i in report["images"]] == [i["sha256"] for i in trace["images"]],
        "ACP/proxy image mismatch",
    )
    require(
        any(c.get("uri") == "turboism://active/document" for c in trace["calls"]),
        "Native agent did not read the active document",
    )
    require(
        any(c["method"] == "resources/list" for c in trace["calls"]),
        "Native agent did not discover resources",
    )
    return report


def validate_native_editor(home, task_id, client, samples):
    """Validate native editor."""
    state_root = home / "state"
    before = tool_call(client, "turboism.render.state", {})
    mesh = next(x for x in samples if x["kind"] == "art_mesh")
    target, _ = ordinary_edit(
        mesh
    )  # Scope only; this generated edit is never sent to the agent or writer.
    chosen = target["edits"][0]
    poses = ordinary_poses([mesh], [target])
    scope = {
        "documentId": before["state"]["documentId"],
        "modelId": before["state"]["modelId"],
        "objectId": mesh["objectId"],
        "formGuid": chosen["formGuid"],
        "coordinates": chosen["coordinates"],
        "operationId": task_id + "-agent-one",
    }
    publish_atomic(state_root / "mcp-native-edit-scope.json", json.dumps(scope))
    evidence = {"runId": task_id, "status": "FAIL", "restored": False, "model": "gpt-6.1-sol"}
    receipt = None

    def reread():
        """Handle reread."""
        binding = tool_call(client, "turboism.render.state", {})["state"]
        return [read_stored_object(client, x["kind"], x["objectId"], binding) for x in samples]

    def verify_rows(expected_mesh):
        """Verify rows."""
        actual = reread()
        require(
            all(
                all(a.get(k) == b.get(k) for k in ("kind", "objectId", "sourceGuid"))
                and stored_rows_equal(
                    a["rows"], expected_mesh if a["kind"] == "art_mesh" else b["rows"]
                )
                for a, b in zip(actual, samples, strict=False)
            ),
            "Mesh or non-target stored forms differ",
        )

    def undo_known():
        """Handle undo known."""
        history = history_snapshot(client)
        args = history_guard_arguments(history, undo=True)
        require(
            history["position"] == receipt["historyAfter"]["position"]
            and args["expectedTopEntryId"] == receipt["historyEntryId"]
            and args.get("expectedTransactionId") == receipt["transactionId"],
            "Edit cleanup history identity mismatch",
        )
        tool_call(client, "turboism.history.undo", args)

    try:
        evidence["renderBefore"] = validate_ordinary_pose_capture(
            client, state_root, task_id + "-before", poses
        )
        _hooks.validate_native_observer(home, task_id, client, editing=True)
        trace = json.loads((state_root / "mcp-native-observe-proxy.json").read_text())
        receipt = trace.get("write", {}).get("receipt")
        require(
            trace.get("previewVerified") and trace.get("agentReadbackVerified") and receipt,
            "Agent preview/write/readback incomplete",
        )
        plan = json.loads((state_root / "mcp-native-edit-plan-private.json").read_text())
        require(stored_rows_equal(plan["before"], mesh["rows"]), "Agent read a changed baseline")
        verify_rows(plan["expected"])
        evidence["renderAfter"] = validate_ordinary_pose_capture(
            client, state_root, task_id + "-after", poses
        )
        require(
            evidence["renderBefore"]["frames"][0]["sha256"]
            != evidence["renderAfter"]["frames"][0]["sha256"],
            "Edited target pose has no pixel change",
        )
        undo_known()
        verify_rows(mesh["rows"])
        evidence["undoVerified"] = True
        tool_call(
            client,
            "turboism.history.redo",
            history_guard_arguments(history_snapshot(client), undo=False),
        )
        verify_rows(plan["expected"])
        evidence["redoVerified"] = True
        evidence["status"] = "PASS"
    finally:
        try:
            trace_path = state_root / "mcp-native-observe-proxy.json"
            trace = json.loads(trace_path.read_text()) if trace_path.exists() else {}
            receipt = trace.get("write", {}).get("receipt") or receipt
            if receipt:
                history = history_snapshot(client)
                if history["position"] == receipt["historyAfter"]["position"]:
                    undo_known()
                require(
                    history_snapshot(client)["position"] == receipt["historyBefore"]["position"],
                    "Edit final history position mismatch",
                )
                verify_rows(mesh["rows"])
                final = tool_call(client, "turboism.render.state", {})
                require(
                    final["parameters"] == before["parameters"]
                    and all(
                        final["state"][k] == before["state"][k]
                        for k in ("documentId", "modelId", "historyGeneration")
                    ),
                    "Edit final pose/identity changed",
                )
                evidence["restored"] = True
            elif trace.get("writeAttempted"):
                evidence["outcomeUnknown"] = True
        finally:
            publish_atomic(
                state_root / "mcp-native-edit-verification.json", json.dumps(evidence, indent=2)
            )
    require(
        evidence["status"] == "PASS" and evidence["restored"], "Native edit not accepted/restored"
    )
    return evidence
