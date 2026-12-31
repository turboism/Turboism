#!/usr/bin/env python3
"""Unit tests for cross-platform OS confinement and audit-hook hardening in _runtime.py."""

from __future__ import annotations

import ctypes as ctypes
import importlib.util
import io as io
import os as os
import subprocess as subprocess
import sys
import tempfile as tempfile
import unittest
from pathlib import Path
from unittest import (
    mock as mock,
)

ROOT = Path(__file__).resolve().parents[3]
RUNTIME_PATH = ROOT / "scripts" / "python_sdk_template" / "_runtime.py"


def _load_runtime_module():
    spec = importlib.util.spec_from_file_location("_turboism_runtime_under_test", str(RUNTIME_PATH))
    assert spec is not None and spec.loader is not None
    mod = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = mod
    spec.loader.exec_module(mod)
    return mod


class _FakeLibc:
    def __init__(
        self, *, abi: int = 4, fail_prctl: bool = False, fail_restrict: bool = False
    ) -> None:
        self.abi = abi
        self.fail_prctl = fail_prctl
        self.fail_restrict = fail_restrict
        self.calls: list[tuple[str, tuple[object, ...]]] = []
        self.ruleset_attrs: list[tuple[int, int, int]] = []
        self.path_rules: list[tuple[int, int, int]] = []
        self.net_port_rules: list[tuple[int, int, int]] = []

    def syscall(self, nr, *args):
        num = nr.value if hasattr(nr, "value") else int(nr)
        if num == 444:  # landlock_create_ruleset
            attr_ptr, size_arg, flags_arg = args
            flags = flags_arg.value if hasattr(flags_arg, "value") else int(flags_arg)
            size = size_arg.value if hasattr(size_arg, "value") else int(size_arg)
            if flags == 1:  # LANDLOCK_CREATE_RULESET_VERSION
                self.calls.append(("landlock_version", ()))
                return self.abi
            attr_obj = attr_ptr._obj
            self.ruleset_attrs.append(
                (attr_obj.handled_access_fs, attr_obj.handled_access_net, size)
            )
            self.calls.append(("landlock_create_ruleset", (size, flags)))
            return 42
        if num == 445:  # landlock_add_rule
            ruleset_fd, rule_type, attr_ptr, _flags = args
            attr_obj = attr_ptr._obj
            if rule_type.value == 2:  # LANDLOCK_RULE_NET_PORT
                self.net_port_rules.append(
                    (
                        ruleset_fd.value,
                        attr_obj.port,
                        attr_obj.allowed_access,
                    )
                )
                self.calls.append(("landlock_add_net_rule", (ruleset_fd.value, attr_obj.port)))
                return 0
            self.path_rules.append(
                (
                    ruleset_fd.value,
                    attr_obj.parent_fd,
                    attr_obj.allowed_access,
                )
            )
            self.calls.append(
                ("landlock_add_rule", (ruleset_fd.value, rule_type.value, attr_obj.parent_fd))
            )
            return 0
        if num == 446:  # landlock_restrict_self
            ruleset_fd, _flags = args
            self.calls.append(("landlock_restrict_self", (ruleset_fd.value,)))
            return -1 if self.fail_restrict else 0
        raise AssertionError(f"Unexpected syscall {num}")

    def prctl(self, option, arg2, arg3, arg4, arg5):
        opt = option.value if hasattr(option, "value") else int(option)
        val = arg2.value if hasattr(arg2, "value") else int(arg2)
        self.calls.append(("prctl", (opt, val)))
        return -1 if self.fail_prctl else 0


class PythonWorkerSandboxBase(unittest.TestCase):
    def setUp(self) -> None:
        self.rt = _load_runtime_module()
