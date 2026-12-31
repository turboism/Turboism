#!/usr/bin/env python3
"""Regression tests for scripts/release/promote_release.py."""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

_TEST_DIR = str(Path(__file__).resolve().parent)
if _TEST_DIR not in sys.path:
    sys.path.insert(0, _TEST_DIR)

from release_promotion_tests.common import FakeGitHub as FakeGitHub
from release_promotion_tests.promotion_cases import PromotionTest as PromotionTest
from release_promotion_tests.transport_workflow_cases import (
    TransportAndWorkflowTest as TransportAndWorkflowTest,
)

if __name__ == "__main__":
    unittest.main()
