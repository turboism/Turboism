#!/usr/bin/env python3
"""Tests for 3D model import persistence and pair verification."""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

_TEST_DIR = str(Path(__file__).resolve().parent)
if _TEST_DIR not in sys.path:
    sys.path.insert(0, _TEST_DIR)

from model_import_3d_persistence_tests.cli_cases import (
    PersistencePairCliTest as PersistencePairCliTest,
)
from model_import_3d_persistence_tests.unit_cases import (
    PersistencePairTest as PersistencePairTest,
)
from model_import_3d_persistence_tests.unit_cases import (
    PersistenceReopenTest as PersistenceReopenTest,
)
from model_import_3d_persistence_tests.unit_cases import (
    PersistenceSaveTest as PersistenceSaveTest,
)

if __name__ == "__main__":
    unittest.main()
