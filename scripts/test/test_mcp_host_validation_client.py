#!/usr/bin/env python3
"""Split test facade for test_mcp_host_validation_client.py."""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

_TEST_DIR = str(Path(__file__).resolve().parent)
if _TEST_DIR not in sys.path:
    sys.path.insert(0, _TEST_DIR)

from mcp_host_validation_client_tests.part1_cases import (
    McpHostValidationClientTestPart1 as McpHostValidationClientTestPart1,
)
from mcp_host_validation_client_tests.part2_cases import (
    McpHostValidationClientTestPart2 as McpHostValidationClientTestPart2,
)
from mcp_host_validation_client_tests.part3_cases import (
    McpHostValidationClientTestPart3 as McpHostValidationClientTestPart3,
)
from mcp_host_validation_client_tests.part4_cases import (
    McpHostValidationClientTestPart4 as McpHostValidationClientTestPart4,
)

if __name__ == "__main__":
    unittest.main()
