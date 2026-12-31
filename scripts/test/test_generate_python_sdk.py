#!/usr/bin/env python3
"""Unit, regression, and bytecode-parity tests for scripts/generate_python_sdk.py."""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

_TEST_DIR = str(Path(__file__).resolve().parent)
if _TEST_DIR not in sys.path:
    sys.path.insert(0, _TEST_DIR)

from generate_python_sdk_tests.closable_cases import ClosableSdkObjectTest as ClosableSdkObjectTest
from generate_python_sdk_tests.deprecation_part1_cases import (
    RuntimeDeprecationWarningPart1Test as RuntimeDeprecationWarningPart1Test,
)
from generate_python_sdk_tests.deprecation_part2_cases import (
    RuntimeDeprecationWarningPart2Test as RuntimeDeprecationWarningPart2Test,
)
from generate_python_sdk_tests.deprecation_part3_cases import (
    RuntimeDeprecationWarningPart3Test as RuntimeDeprecationWarningPart3Test,
)
from generate_python_sdk_tests.generator_part1_cases import (
    GeneratePythonSdkPart1Test as GeneratePythonSdkPart1Test,
)
from generate_python_sdk_tests.generator_part2_cases import (
    GeneratePythonSdkPart2Test as GeneratePythonSdkPart2Test,
)
from generate_python_sdk_tests.generator_part3_cases import (
    GeneratePythonSdkPart3Test as GeneratePythonSdkPart3Test,
)
from generate_python_sdk_tests.generator_part4_cases import (
    GeneratePythonSdkPart4Test as GeneratePythonSdkPart4Test,
)
from generate_python_sdk_tests.plugin_cli_part1_cases import (
    PluginCliAndWheelPart1Test as PluginCliAndWheelPart1Test,
)
from generate_python_sdk_tests.plugin_cli_part2_cases import (
    PluginCliAndWheelPart2Test as PluginCliAndWheelPart2Test,
)
from generate_python_sdk_tests.plugin_cli_part3_cases import (
    PluginCliAndWheelPart3Test as PluginCliAndWheelPart3Test,
)
from generate_python_sdk_tests.plugin_cli_part4_cases import (
    PluginCliAndWheelPart4Test as PluginCliAndWheelPart4Test,
)
from generate_python_sdk_tests.plugin_cli_part5_cases import (
    PluginCliAndWheelPart5Test as PluginCliAndWheelPart5Test,
)
from generate_python_sdk_tests.unit_and_dispatcher_cases import (
    GeneratedDispatcherCompanionSplitTest as GeneratedDispatcherCompanionSplitTest,
)
from generate_python_sdk_tests.unit_and_dispatcher_cases import (
    GeneratePythonSdkUnitTest as GeneratePythonSdkUnitTest,
)

if __name__ == "__main__":
    unittest.main()
