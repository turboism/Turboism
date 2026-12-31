#!/usr/bin/env python3
"""Tests for bootstrap receipt static contracts and execution."""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

_TEST_DIR = str(Path(__file__).resolve().parent)
if _TEST_DIR not in sys.path:
    sys.path.insert(0, _TEST_DIR)

from bootstrap_receipt_tests.execution_cases import (
    BootstrapReceiptExecutionTest as BootstrapReceiptExecutionTest,
)
from bootstrap_receipt_tests.static_contract_cases import (
    BootstrapReceiptStaticContractTest as BootstrapReceiptStaticContractTest,
)

if __name__ == "__main__":
    unittest.main()
