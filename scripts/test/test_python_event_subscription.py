#!/usr/bin/env python3
"""Split test facade for test_python_event_subscription.py."""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

_TEST_DIR = str(Path(__file__).resolve().parent)
if _TEST_DIR not in sys.path:
    sys.path.insert(0, _TEST_DIR)

from python_event_subscription_tests.part1_cases import (
    PythonEventSubscriptionTestPart1 as PythonEventSubscriptionTestPart1,
)
from python_event_subscription_tests.part2_cases import (
    PythonEventSubscriptionTestPart2 as PythonEventSubscriptionTestPart2,
)
from python_event_subscription_tests.part3_cases import (
    PythonEventSubscriptionTestPart3 as PythonEventSubscriptionTestPart3,
)

if __name__ == "__main__":
    unittest.main()
