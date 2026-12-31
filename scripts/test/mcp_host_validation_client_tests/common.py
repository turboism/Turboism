from __future__ import annotations

import base64
import hashlib
import importlib.util
import inspect as inspect
import json
import re as re
import shutil as shutil
import struct
import subprocess as subprocess
import sys as sys
import tempfile as tempfile
import unittest
import zlib
from pathlib import Path
from unittest import mock

REPO_ROOT = Path(__file__).resolve().parents[3]
CLIENT_PATH = REPO_ROOT / "scripts" / "preview" / "mcp-host-validation-client.py"
SPEC = importlib.util.spec_from_file_location("mcp_host_validation_client", CLIENT_PATH)
assert SPEC is not None and SPEC.loader is not None
CLIENT = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(CLIENT)


class McpHostValidationClientBase(unittest.TestCase):
    def edit_proxy_fixture(self, directory):
        scope = {
            "documentId": "doc",
            "modelId": "model",
            "objectId": "mesh",
            "formGuid": "form",
            "coordinates": [{"parameterGuid": "axis", "value": 1}],
            "operationId": "operation",
        }
        rows = [
            {"kind": "ordinary_write_eligibility", "formGuid": "form", "snapshotEligible": True}
        ]
        rows += [
            {"kind": "form_point", "formGuid": "form", "index": i, "x": x, "y": y}
            for i, (x, y) in enumerate(((0, 0), (64, 0), (0, 64)))
        ]
        transport = mock.Mock()

        def call(method, params):
            name = params["name"]
            if name.endswith(".read"):
                return {
                    "structuredContent": {
                        "ok": True,
                        "snapshotId": "snapshot",
                        "state": {},
                        "totalRows": len(rows),
                        "offset": 0,
                        "rows": rows,
                    }
                }
            if name.endswith(".preview"):
                return {"structuredContent": {"ok": True, "applied": False}}
            return {
                "structuredContent": {
                    "operationId": "operation",
                    "outcome": "APPLIED",
                    "receipt": {"transactionId": "tx"},
                }
            }

        transport.call.side_effect = call
        proxy = CLIENT.NativeEditingProxy(transport, Path(directory), "run", scope)
        request = {
            "documentId": "doc",
            "modelId": "model",
            "operationId": "operation",
            "targets": [
                {
                    "kind": "art_mesh",
                    "objectId": "mesh",
                    "snapshotId": "snapshot",
                    "edits": [
                        {
                            "formGuid": "form",
                            "coordinates": scope["coordinates"],
                            "positions": [{"x": 1, "y": 0}, {"x": 64, "y": 0}, {"x": 0, "y": 64}],
                        }
                    ],
                }
            ],
        }
        return proxy, transport, request

    @staticmethod
    def head_profile_resources():
        nodes, parameters, groups = [], {}, {}
        for role, kind, name, wire_kind, axes, parent in CLIENT.HEAD_CANDIDATE_PROFILE:
            nodes.append(
                {"id": role, "kind": kind, "name": name, "parentId": parent, "children": []}
            )
            for axis in axes:
                parameters[axis] = {"id": axis}
                groups.setdefault(axis, {"parameterId": axis, "bindings": []})["bindings"].append(
                    {
                        "parameterId": axis,
                        "target": {"type": wire_kind, "id": role},
                        "family": "keyform_grid",
                        "points": [{"value": key} for key in [-30, 0, 30]],
                    }
                )
        return {
            "turboism://active/model/hierarchy": {
                "availability": "AVAILABLE",
                "root": {"kind": "MODEL", "children": nodes},
            },
            "turboism://active/model/parameters": {"parameters": list(parameters.values())},
            "turboism://active/model/parameter-bindings": {
                "parameterBindings": list(groups.values())
            },
        }

    def geometry_fixture(self):
        samples = []
        for kind in ("art_mesh", "warp_deformer", "rotation_deformer"):
            rows = [
                {
                    "kind": "ordinary_write_eligibility",
                    "formGuid": "default",
                    "snapshotEligible": False,
                },
                {
                    "kind": "axis",
                    "parameterGuid": "axis",
                    "parameterId": "Angle",
                    "minimum": -1,
                    "maximum": 1,
                },
                {
                    "kind": "ordinary_write_eligibility",
                    "formGuid": "edit",
                    "snapshotEligible": True,
                },
                {
                    "kind": "cell",
                    "formGuid": "edit",
                    "coordinates": [{"parameterGuid": "axis", "value": 1}],
                },
                {"kind": "source_triangle", "index": 0, "a": 0, "b": 1, "c": 2},
            ]
            if kind == "rotation_deformer":
                rows += [
                    {
                        "kind": "rotation_form",
                        "formGuid": guid,
                        "angle": 0,
                        "originX": 1,
                        "originY": 2,
                        "scale": 1,
                        "reflectedX": False,
                        "reflectedY": True,
                    }
                    for guid in ("default", "edit")
                ]
            else:
                rows += [
                    {"kind": "form_point", "formGuid": guid, "index": 0, "x": 0, "y": 2}
                    for guid in ("default", "edit")
                ]
            samples.append(
                {
                    "kind": kind,
                    "objectId": kind,
                    "snapshotId": kind + "-snapshot",
                    "rows": rows,
                    "sourceGuid": kind + "-source",
                    "state": {"documentId": "doc", "modelId": "model"},
                }
            )
        return samples

    def render_fixture(self, size=256):
        def chunk(kind, content):
            return (
                struct.pack(">I", len(content))
                + kind
                + content
                + struct.pack(">I", zlib.crc32(kind + content))
            )

        pixels = (
            b"\x89PNG\r\n\x1a\n"
            + chunk(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress((b"\x00" + b"\xff\x00\x00\xff" * size) * size))
            + chunk(b"IEND", b"")
        )
        state = {
            "documentId": "doc",
            "modelId": "model",
            "historyGeneration": 1,
            "historyRevision": 2,
            "poseHash": "a" * 64,
        }
        before = {"ok": True, "state": state, "parameters": [{"id": "Angle", "value": 0}]}
        metadata = {
            **before,
            "width": size,
            "height": size,
            "renderer": "cubism.native.renderPixels",
            "byteLength": len(pixels),
            "sha256": hashlib.sha256(pixels).hexdigest(),
        }
        result = {
            "structuredContent": metadata,
            "content": [
                {"type": "text", "text": json.dumps(metadata)},
                {
                    "type": "image",
                    "mimeType": "image/png",
                    "data": base64.b64encode(pixels).decode(),
                },
            ],
        }
        return before, result, pixels

    @staticmethod
    def head_qa_parameters():
        return [
            {
                "id": k,
                "minimumValue": -30 if k.startswith("ParamAngle") else 0,
                "maximumValue": 30 if k.startswith("ParamAngle") else 1,
            }
            for k in CLIENT.HEAD_POSE_IDS
        ]
