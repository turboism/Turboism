#!/usr/bin/env python3
"""Synthetic T014 persistence oracle controls; no host, queue, or real CMO3.
The Job A/Job B reports and PNGs below are built to the exact frozen contract
so every gate in verify_persistence_save / verify_persistence_reopen /
verify_pair is exercised positively and negatively."""

import copy
import hashlib
import importlib.util
import io as io
import json as json
import os as os
import subprocess as subprocess
import sys
import tarfile as tarfile
import unittest as unittest
from pathlib import Path

sys.dont_write_bytecode = True

ROOT = Path(__file__).resolve().parents[3]
PROBE = ROOT / "validation/model-import-3d-host-probe"

from scripts.test import test_model_import_3d_pixel_sampling as px

CMO3 = b"FAKE-CMO3 persistence fixture bytes"
# The frozen expected input-recipe digest (must equal the oracle's literal).
EXPECTED_MATERIAL_SHA256 = "ec6e7a40115ad314f98e169757ebd92acf5a3219bc92d7bdde6c177edc5643b4"


def load(name):
    spec = importlib.util.spec_from_file_location("mi3d_" + name, PROBE / (name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def manifest():
    return {
        "canvas": dict(px.SETUP_CANVAS),
        "meshId": px.MESH_ID,
        "sourceGuid": "source-" + px.MESH_ID,
        "sourcePositions": copy.deepcopy(px.SOURCE_POSITIONS),
        "sourceUvs": copy.deepcopy(px.SOURCE_UVS),
        "triangles": [0, 1, 2, 0, 2, 3],
        "forms": [
            {
                "formGuid": "form-default",
                "positions": copy.deepcopy(px.SOURCE_POSITIONS),
                "drawOrder": 500,
            },
            {
                "formGuid": "form-neg",
                "positions": [[x - 80.0, y] for x, y in px.SOURCE_POSITIONS],
                "drawOrder": 500,
            },
            {
                "formGuid": "form-pos",
                "positions": [[x + 80.0, y] for x, y in px.SOURCE_POSITIONS],
                "drawOrder": 500,
            },
        ],
        "axes": [
            {
                "parameterGuid": "axis-shift-guid",
                "parameterId": "ParamMI3DPixShift",
                "minimum": -1.0,
                "default": 0.0,
                "maximum": 1.0,
                "keys": [-1.0, 0.0, 1.0],
            }
        ],
        "cells": copy.deepcopy(px._mesh(0.0)["cells"]),
        "morphKeys": 0,
        "defaultForm": {
            "formGuid": "form-default",
            "positions": copy.deepcopy(px.SOURCE_POSITIONS),
            "drawOrder": 500,
            "defaultKeyform": True,
        },
        "parameter": {
            "id": "ParamMI3DPixShift",
            "value": 0.0,
            "minimum": -1.0,
            "maximum": 1.0,
            "default": 0.0,
        },
        "textureInput": {
            "kind": "MODEL_IMAGE",
            "artMeshId": px.MESH_ID,
            "modelId": px.MODEL_ID,
            "modelImageId": px.IMAGE_ID,
            "textureAtlasId": None,
        },
        "expectedMaterialSha256": EXPECTED_MATERIAL_SHA256,
        "observedMaterialSha256": "UNAVAILABLE",
    }


def save_report(cmo3):
    base, frames = px.fixture()
    m = manifest()
    # The distinct bounded post-save p0 sample: a separate artifact name and a
    # real PNG (pixel-identical to the pre-save bound-p0 in this fixture).
    frames["post-save-p0"] = frames["bound-p0"]
    post_row = {
        "pose": "post-save-p0",
        "width": px.OUT,
        "height": px.OUT,
        "stateBefore": px._state("bound-p0"),
        "stateAfter": px._state("bound-p0"),
        "historyRevisionBefore": 9,
        "historyRevisionAfter": 9,
        "artifact": "persistence/post-save-p0.png",
        "artifactSha256": hashlib.sha256(frames["post-save-p0"]).hexdigest(),
        "artifactBytes": len(frames["post-save-p0"]),
    }
    return (
        {
            "mi3dMode": "persistence-save",
            "runId": "run-a",
            "pixelSampling": base["pixelSampling"],
            "persistenceSave": {
                "schemaVersion": "mi3d-t014-save-v1",
                "status": "PASS",
                "failure": None,
                "checks": [
                    {"id": i, "actual": True, "status": "PASS", "evidenceKind": "EXACT_HOST"}
                    for i in (
                        "saveGrantAcquired",
                        "saveCommandExecuted",
                        "savedFileValid",
                        "saveUnchanged",
                        "postSavePixelsEqual",
                    )
                ],
                "process": {"pid": 4242, "startEpochMillis": 1759000000000},
                "requestStatus": "GRANTED",
                "commandStatus": "EXECUTED",
                "artifact": "persistence/mi3d-t014-model.cmo3",
                "artifactBytes": len(cmo3),
                "artifactSha256": hashlib.sha256(cmo3).hexdigest(),
                "manifestBefore": copy.deepcopy(m),
                "manifestAfter": copy.deepcopy(m),
                "postSaveFrame": post_row,
                "pngShas": {
                    row["pose"]: row["artifactSha256"]
                    for row in base["pixelSampling"]["frames"]
                    if row["pose"] != "blank"
                },
            },
        },
        frames,
    )


def _reopen_state(pose):
    state = px._state(pose)
    state["canvas"] = dict(px.SETUP_CANVAS)
    state["history"] = {
        "availability": "AVAILABLE",
        "generation": 1,
        "position": 0,
        "documentBindingId": "doc-t014-reopen",
        "managerBindingId": "mgr-t014-reopen",
        "canUndo": False,
        "canRedo": False,
        "entries": [],
    }
    return state


def reopen_report(frames):
    poses = ("bound-p0", "bound-p1", "bound-m1")
    rows = [
        {
            "pose": p,
            "width": px.OUT,
            "height": px.OUT,
            "stateBefore": _reopen_state(p),
            "stateAfter": _reopen_state(p),
            "historyRevisionBefore": 3,
            "historyRevisionAfter": 3,
            "artifact": f"pixel-sampling/{p}.png",
            "artifactSha256": hashlib.sha256(frames[p]).hexdigest(),
            "artifactBytes": len(frames[p]),
        }
        for p in poses
    ]
    return {
        "mi3dMode": "persistence-reopen",
        "runId": "run-b",
        "status": "PASS",
        "failure": None,
        "persistenceReopen": {
            "schemaVersion": "mi3d-t014-reopen-v1",
            "mode": "persistence-reopen",
            "status": "PASS",
            "failure": None,
            "checks": [
                {"id": i, "actual": True, "status": "PASS", "evidenceKind": "EXACT_HOST"}
                for i in (
                    "reopenedCanvasFrozen",
                    "persistentParameterResolved",
                    "uniqueMeshResolved",
                    "reopenedContentFrozen",
                    "boundPatchesP0",
                    "boundPatchesPos",
                    "boundPatchesNeg",
                    "reopenedBoundInputTyped",
                )
            ],
            "process": {"pid": 5151, "startEpochMillis": 1759000001000},
            "reopenedCanvas": dict(px.SETUP_CANVAS),
            "manifest": manifest(),
            "frames": rows,
        },
    }
