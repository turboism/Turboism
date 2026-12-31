#!/usr/bin/env python3
"""Unit tests for Python @subscribe_event validation, rollback, and async callback rejection."""

from __future__ import annotations

import importlib.util
import io as io
import struct as struct
import sys
import threading as threading
import types
import unittest
import warnings as warnings
from dataclasses import (
    dataclass as dataclass,
)
from pathlib import Path
from typing import (
    Any as Any,
)
from typing import (
    ClassVar as ClassVar,
)

ROOT = Path(__file__).resolve().parents[3]
RUNTIME_PATH = ROOT / "scripts" / "python_sdk_template" / "_runtime.py"


def _load_runtime_module() -> types.ModuleType:
    """Load scripts/python_sdk_template/_runtime.py with a synthetic turboism._dispatch_table."""
    pkg_name = "turboism"
    pkg = types.ModuleType(pkg_name)
    pkg.__path__ = []  # type: ignore[attr-defined]

    dispatch_mod = types.ModuleType(f"{pkg_name}._dispatch_table")
    dispatch_mod.TABLE_HASH = "test-hash"  # type: ignore[attr-defined]
    dispatch_mod.MEMBER_KEYS = ()  # type: ignore[attr-defined]
    dispatch_mod.EVENT_TYPES = frozenset(  # type: ignore[attr-defined]
        {
            "dev.turboism.sdk.cubism.event.SelectionChangedEvent",
            "dev.turboism.sdk.appearance.AppearanceChangedEvent",
            "dev.turboism.sdk.event.PluginCustomEvent",
        }
    )

    sys.modules[pkg_name] = pkg
    sys.modules[f"{pkg_name}._dispatch_table"] = dispatch_mod
    pkg._dispatch_table = dispatch_mod  # type: ignore[attr-defined]

    spec = importlib.util.spec_from_file_location(f"{pkg_name}._runtime", RUNTIME_PATH)
    assert spec is not None and spec.loader is not None
    mod = importlib.util.module_from_spec(spec)
    sys.modules[f"{pkg_name}._runtime"] = mod
    spec.loader.exec_module(mod)
    return mod


RT = _load_runtime_module()


class _FakeSelectionChangedEvent:
    __turboism_type__ = "dev.turboism.sdk.cubism.event.SelectionChangedEvent"


class _FakeAppearanceChangedEvent:
    __turboism_type__ = "dev.turboism.sdk.appearance.AppearanceChangedEvent"


class _FakeNonEventSdkType:
    __turboism_type__ = "dev.turboism.sdk.cubism.model.CubismModel"


class PythonEventSubscriptionBase(unittest.TestCase):
    pass
