#!/usr/bin/env python3
"""Tests for host validation scheduler and wait semantics."""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

_TEST_DIR = str(Path(__file__).resolve().parent)
if _TEST_DIR not in sys.path:
    sys.path.insert(0, _TEST_DIR)

from host_validation_scheduler_tests.scheduler_cases import (
    HostValidationSchedulerTest as HostValidationSchedulerTest,
)
from host_validation_scheduler_tests.wait_cases import (
    HostValidationWaitTest as HostValidationWaitTest,
)

if __name__ == "__main__":
    unittest.main()
