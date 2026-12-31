#!/usr/bin/env python3
"""Unit and integration tests for Java and Python SDK API backward-compatibility checks."""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

_TEST_DIR = str(Path(__file__).resolve().parent)
if _TEST_DIR not in sys.path:
    sys.path.insert(0, _TEST_DIR)

from sdk_api_compatibility_tests.bridge_wire_core_cases import (
    BridgeWireContractCoreTest as BridgeWireContractCoreTest,
)
from sdk_api_compatibility_tests.bridge_wire_policy_cases import (
    BridgeWireContractPolicyTest as BridgeWireContractPolicyTest,
)
from sdk_api_compatibility_tests.cubism_editor_sealed_cases import (
    CubismEditorAndSealedPolicyTest as CubismEditorAndSealedPolicyTest,
)
from sdk_api_compatibility_tests.java_compat_core_cases import (
    JavaSdkCompatibilityCoreTest as JavaSdkCompatibilityCoreTest,
)
from sdk_api_compatibility_tests.java_compat_policy_cases import (
    JavaSdkCompatibilityPolicyTest as JavaSdkCompatibilityPolicyTest,
)
from sdk_api_compatibility_tests.python_compat_core_cases import (
    PythonSdkCompatibilityCoreTest as PythonSdkCompatibilityCoreTest,
)
from sdk_api_compatibility_tests.python_compat_policy_cases import (
    PythonSdkCompatibilityPolicyTest as PythonSdkCompatibilityPolicyTest,
)

if __name__ == "__main__":
    unittest.main()
