#!/usr/bin/env python3
"""Isolated synthetic N2 protocol/safety tests. Never starts a host or production queue."""

import argparse as argparse
import copy
import hashlib as hashlib
import importlib
import importlib.util
import io as io
import json
import os
import shutil as shutil
import subprocess as subprocess
import sys
import tarfile
import tempfile as tempfile
import unittest as unittest
import zipfile as zipfile
from functools import lru_cache
from pathlib import Path
from unittest.mock import (
    patch as patch,
)

TEST_DIR = Path(__file__).resolve().parents[1]
ROOT = Path(__file__).resolve().parents[3]
PROBE = ROOT / "validation/model-import-3d-host-probe"
PRESERVED_BUILD = Path(os.environ.get("TURBOISM_MI3D_BUILD_RUN", ""))
HAS_PRESERVED_BUILD = bool(os.environ.get("TURBOISM_MI3D_BUILD_RUN")) and PRESERVED_BUILD.is_dir()
sys.dont_write_bytecode = True


def load(name, path):
    if path.name.startswith("test_model_import_3d_"):
        return importlib.import_module("scripts.test." + path.stem)
    spec = importlib.util.spec_from_file_location(name, path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


VERIFY = load("mi3d_verify", PROBE / "verify-host.py")
BUILD = load("mi3d_build", PROBE / "build-host.py")


def fixture():
    # Deliberately synthetic and independent of the Java encoder. Never stored as a real host report.
    geometry = {
        "artMeshId": "mesh",
        "sourceGuid": "source",
        "positions": [[16, 24], [272, 24], [272, 152], [16, 152]],
        "uvs": [[0, 0], [1, 0], [1, 1], [0, 1]],
        "indices": [0, 1, 2, 0, 2, 3],
        "axes": [],
        "cells": [{"formGuid": "shared", "coordinates": []}],
        "forms": [
            {
                "guid": "shared",
                "positions": [[16, 24], [272, 24], [272, 152], [16, 152]],
                "drawOrder": 500,
            }
        ],
        "morphKeys": [],
    }
    grid = copy.deepcopy(geometry)
    grid["axes"] = [
        {"guid": guid, "id": id_, "minimum": -1, "default": 0, "maximum": 1, "keys": [-1, 0, 1]}
        for guid, id_ in [("gx", "ParamMI3DN2X"), ("gy", "ParamMI3DN2Y")]
    ]
    grid["cells"] = [
        {
            "formGuid": "shared",
            "coordinates": [{"guid": "gx", "value": x}, {"guid": "gy", "value": y}],
        }
        for x in [-1, 0, 1]
        for y in [-1, 0, 1]
    ]
    checks = [
        "newCommand",
        "newIdentity",
        "blankMesh",
        "historyAvailable",
        "createSingleUndo",
        "createdGeometry",
        "createdReadNoChange",
        "createUndo",
        "deletedHandle",
        "createRedo",
        "gridTuples",
        "gridReadNoChange",
        "allUndo",
        "allRedo",
        "restored",
    ]
    deferred = [
        "morphCreation",
        "basicIdentity",
        "absoluteVsDelta",
        "targetWrite",
        "atomicImport",
        "dirty",
        "saveReopen",
        "atlasRepack",
        "pluginDisable",
        "hostLifecycle",
    ]
    result = {
        "schemaVersion": "mi3d-native-n2-v1",
        "scope": "N2_BOOTSTRAP_CREATE_GRID_READ",
        "runId": "synthetic",
        "status": "PASS",
        "failure": None,
        "stageAStatus": "NOT_EVALUATED",
        "hostIdentity": None,
        "requestedVersion": "5302",
        "checks": [
            {
                "id": id_,
                "actual": True,
                "expected": "fixed",
                "status": "PASS",
                "evidenceKind": "EXACT_HOST",
            }
            for id_ in checks
        ],
        "deferred": [{"id": id_, "status": "NOT_RUN", "reason": "outside N2"} for id_ in deferred],
        "seed": {
            "documentId": "seed",
            "modelId": "seed-model",
            "editorModelId": "native-seed",
            "kind": "MODEL",
        },
        "document": {
            "documentId": "task",
            "modelId": "task-model",
            "editorModelId": "native-task",
            "kind": "MODEL",
        },
        "created": geometry,
        "createdRedo": copy.deepcopy(geometry),
        "grid": grid,
        "gridRedo": copy.deepcopy(grid),
        "finallyRestored": True,
    }
    for key in ("initialCounts", "undoCounts", "restoredCounts", "finallyCounts"):
        result[key] = {"meshes": 0, "deformers": 0, "parameters": 0, "parts": 0}
    for key, pos in [
        ("historyBefore", 0),
        ("historyCreated", 1),
        ("historyGrid", 4),
        ("historyRestored", 0),
    ]:
        result[key] = {
            "availability": "AVAILABLE",
            "generation": 1,
            "revision": 1,
            "position": pos,
            "entries": ["entry"] * pos,
            "documentBindingId": "task-doc",
            "managerBindingId": "task-manager",
        }
    result["createUndoCounts"] = copy.deepcopy(result["initialCounts"])
    result["createdCounts"] = {**result["initialCounts"], "meshes": 1}
    result["gridCounts"] = {**result["initialCounts"], "meshes": 1, "parameters": 2}
    result["historyAfterCreatedRead"] = copy.deepcopy(result["historyCreated"])
    result["historyAfterGridRead"] = copy.deepcopy(result["historyGrid"])
    for phase, key in (("SEED", "seed"), ("NEW", "document")):
        result["documentWait" + phase] = {
            "phase": phase,
            "attempts": 1,
            "reason": "READY",
            "documentId": result[key]["documentId"],
            "snapshotModelId": result[key]["modelId"],
            "documentPresent": True,
            "modelPresent": True,
            "kind": "MODEL",
            "editorModelId": result[key]["editorModelId"],
        }
    return result


def _ordinary_fixture():
    # Independent synthetic protocol data: not native execution and never saved as host evidence.
    r = fixture()
    baseline = copy.deepcopy(r["grid"])
    for i, cell in enumerate(baseline["cells"]):
        cell["formGuid"] = "form-" + str(i)
    baseline["forms"] = [
        dict(guid="form-" + str(i), positions=copy.deepcopy(baseline["positions"]), drawOrder=500)
        for i in range(9)
    ]
    r["grid"] = copy.deepcopy(baseline)
    r["gridRedo"] = copy.deepcopy(baseline)
    # Iteration order in fixture is x then y: (+1,0)=7, (-1,0)=1, default=4.
    a = [[48, 40], [304, 40], [304, 168], [48, 168]]
    b = [[-4, 64], [252, 64], [252, 192], [-4, 192]]
    written = copy.deepcopy(baseline)
    written["forms"][7]["positions"] = a
    written["forms"][1]["positions"] = b
    mutated = copy.deepcopy(baseline)
    mutated["forms"][7]["positions"] = b
    mutated["forms"][1]["positions"] = a
    h0 = {**copy.deepcopy(r["historyGrid"]), "entryIds": ["i0", "i1", "i2", "i3"]}
    r["historyGridEntryIds"] = copy.deepcopy(h0["entryIds"])
    r["historyGridRedoEntryIds"] = copy.deepcopy(h0["entryIds"])
    r["historyGridRedo"] = {k: copy.deepcopy(v) for k, v in h0.items() if k != "entryIds"}
    h1 = {
        **copy.deepcopy(h0),
        "position": 5,
        "revision": 2,
        "entries": ["entry"] * 5,
        "entryIds": ["i0", "i1", "i2", "i3", "write-entry"],
    }
    hu = {**copy.deepcopy(h1), "position": 4, "revision": 3}
    hr = {**copy.deepcopy(h1), "revision": 4}
    hf = {**copy.deepcopy(hu), "revision": 5}
    states = {}
    for name, s, h in [
        ("before", baseline, h0),
        ("written", written, h1),
        ("noop", written, h1),
        ("undone", baseline, hu),
        ("redone", written, hr),
        ("rollbackBefore", written, hr),
        ("rollbackAfter", written, hr),
        ("rejectionsBefore", written, hr),
        ("rejectionsAfter", written, hr),
        ("restored", baseline, hf),
    ]:
        states[name] = copy.deepcopy(dict(snapshot=s, history=h, parameters=[0, 0]))
    ids = [
        "targetIdentity",
        "valuesAtDefault",
        "writeCommitted",
        "singleUndo",
        "writeIsolated",
        "noop",
        "writeUndo",
        "writeRedo",
        "callbackRolledBack",
        "rollbackState",
        "defaultRejected",
        "incompleteRejected",
        "topologyRejected",
        "rejectionsUnchanged",
        "restored",
        "valuesUnchanged",
    ]
    o = dict(
        schemaVersion="mi3d-native-n3a-v1",
        status="PASS",
        failure=None,
        evaluationStatus="NOT_RUN",
        coordinateSpace="EDITOR_STORED_FORM",
        states=states,
        rollbackMutated=mutated,
        callbackFailure="MI3D_N3A_EXPECTED_ABORT",
        targets=[copy.deepcopy(baseline["cells"][i]) for i in (7, 1, 4)],
        checks=[
            dict(
                id=i,
                status="PASS",
                actual=True,
                expected="independent synthetic check",
                evidenceKind="EXACT_HOST",
            )
            for i in ids
        ],
        defaultRejected="java.lang.UnsupportedOperationException",
        incompleteRejected="java.lang.IllegalArgumentException",
        topologyRejected="java.lang.IllegalArgumentException",
    )
    for name, outcome, before, after in [
        ("write", "COMMITTED", h0, h1),
        ("noop", "NO_CHANGE", h1, h1),
        ("rollback", "ROLLED_BACK", hr, hr),
    ]:
        o[name] = dict(
            outcome=outcome,
            diagnosticId="synthetic-diagnostic" if name == "rollback" else None,
            receipt=dict(
                transactionId="tx-" + name,
                label=name,
                historyBefore=copy.deepcopy(before),
                historyAfter=copy.deepcopy(after),
                historyEntryId="write-entry" if name == "write" else None,
            ),
        )
    r["ordinaryWrite"] = o
    r = load("mi3d_evaluation_fixture", (TEST_DIR / "test_model_import_3d_evaluation.py")).attach(r)
    r = load("mi3d_order_fixture", (TEST_DIR / "test_model_import_3d_order.py")).attach(r)
    r = load("mi3d_morph_fixture", (TEST_DIR / "test_model_import_3d_morph.py")).attach(r)
    r = load("mi3d_morph_order_fixture", (TEST_DIR / "test_model_import_3d_morph_order.py")).attach(
        r
    )
    r = load(
        "mi3d_image_binding_fixture",
        (TEST_DIR / "test_model_import_3d_image_binding.py"),
    ).attach(r)
    r = load(
        "mi3d_shape_import_fixture",
        (TEST_DIR / "test_model_import_3d_shape_import.py"),
    ).attach(r)
    return load("mi3d_pixel_fixture", (TEST_DIR / "test_model_import_3d_pixel_sampling.py")).attach(
        r
    )


@lru_cache(maxsize=1)
def _ordinary_json():
    return json.dumps(_ordinary_fixture())


def ordinary_fixture():
    # Each caller owns its mutable report, while deterministic construction happens once.
    return json.loads(_ordinary_json())


def pixel_entries():
    """The seven preserved PNG members required by the real verifier."""
    frames = load(
        "mi3d_pixel_fixture", (TEST_DIR / "test_model_import_3d_pixel_sampling.py")
    ).blobs()
    return [
        (
            tarfile.REGTYPE,
            data,
            f"state/dev.turboism.validation.model-import-3d/pixel-sampling/{pose}.png",
        )
        for pose, data in frames.items()
    ]
