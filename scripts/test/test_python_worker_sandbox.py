#!/usr/bin/env python3
"""Split test facade for test_python_worker_sandbox.py."""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

_TEST_DIR = str(Path(__file__).resolve().parent)
if _TEST_DIR not in sys.path:
    sys.path.insert(0, _TEST_DIR)

from python_worker_sandbox_tests.part1_cases import (
    PythonWorkerSandboxUnitTestPart1 as PythonWorkerSandboxUnitTestPart1,
)
from python_worker_sandbox_tests.part2_cases import (
    PythonWorkerSandboxUnitTestPart2 as PythonWorkerSandboxUnitTestPart2,
)

if __name__ == "__main__":
    unittest.main()
