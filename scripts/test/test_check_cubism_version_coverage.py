#!/usr/bin/env python3
"""Split test facade for test_check_cubism_version_coverage.py."""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

_TEST_DIR = str(Path(__file__).resolve().parent)
if _TEST_DIR not in sys.path:
    sys.path.insert(0, _TEST_DIR)

from check_cubism_version_coverage_tests.part1_cases import (
    CubismVersionCoverageTestsPart1 as CubismVersionCoverageTestsPart1,
)
from check_cubism_version_coverage_tests.part2_cases import (
    CubismVersionCoverageTestsPart2 as CubismVersionCoverageTestsPart2,
)
from check_cubism_version_coverage_tests.part3_cases import (
    CubismVersionCoverageTestsPart3 as CubismVersionCoverageTestsPart3,
)

if __name__ == "__main__":
    unittest.main()
