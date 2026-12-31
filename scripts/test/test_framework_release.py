#!/usr/bin/env python3
"""Tests for framework release repackaging, verification, and workflows."""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

_TEST_DIR = str(Path(__file__).resolve().parent)
if _TEST_DIR not in sys.path:
    sys.path.insert(0, _TEST_DIR)

from framework_release_tests.packaging_cases import (
    RepackagingShellTest as RepackagingShellTest,
)
from framework_release_tests.packaging_cases import (
    ShippedActivationTest as ShippedActivationTest,
)
from framework_release_tests.packaging_cases import (
    VerificationContractTest as VerificationContractTest,
)
from framework_release_tests.workflow_cases import (
    WorkflowCommandExecutionTest as WorkflowCommandExecutionTest,
)
from framework_release_tests.workflow_cases import (
    WorkflowContractTest as WorkflowContractTest,
)

if __name__ == "__main__":
    unittest.main()
