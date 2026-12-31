#!/usr/bin/env python3
"""Tests for scripts/prepare_market_release.py."""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

_TEST_DIR = str(Path(__file__).resolve().parent)
if _TEST_DIR not in sys.path:
    sys.path.insert(0, _TEST_DIR)

from prepare_market_release_tests.committed_version_cases import (
    CommittedPluginVersionTest as CommittedPluginVersionTest,
)
from prepare_market_release_tests.manifest_cases import (
    ManifestValidationTest as ManifestValidationTest,
)
from prepare_market_release_tests.manifest_cases import (
    PropertiesTest as PropertiesTest,
)
from prepare_market_release_tests.staging_cases import (
    StagingTest as StagingTest,
)
from prepare_market_release_tests.staging_cases import (
    WorkflowStaticTest as WorkflowStaticTest,
)

if __name__ == "__main__":
    unittest.main()
