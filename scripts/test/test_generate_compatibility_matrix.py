#!/usr/bin/env python3
"""Tests for scripts/generate_compatibility_matrix.py."""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

_TEST_DIR = str(Path(__file__).resolve().parent)
if _TEST_DIR not in sys.path:
    sys.path.insert(0, _TEST_DIR)

from generate_compatibility_matrix_tests.matrix_cases import (
    MatrixTest as MatrixTest,
)
from generate_compatibility_matrix_tests.repo_parity_cases import (
    RepoAliasParityTest as RepoAliasParityTest,
)
from generate_compatibility_matrix_tests.repo_parity_cases import (
    RepoSdkBoundaryCapabilitiesTest as RepoSdkBoundaryCapabilitiesTest,
)

if __name__ == "__main__":
    unittest.main()
