#!/usr/bin/env python3
"""Tests for scripts/check_remote_hygiene.py."""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

_TEST_DIR = str(Path(__file__).resolve().parent)
if _TEST_DIR not in sys.path:
    sys.path.insert(0, _TEST_DIR)

from check_remote_hygiene_tests.hook_commit_cases import (
    CommitMessageRuleTest as CommitMessageRuleTest,
)
from check_remote_hygiene_tests.hook_commit_cases import (
    HookTest as HookTest,
)
from check_remote_hygiene_tests.rule_cases import (
    ContentRuleTest as ContentRuleTest,
)
from check_remote_hygiene_tests.rule_cases import (
    ModeTest as ModeTest,
)
from check_remote_hygiene_tests.rule_cases import (
    PathRuleTest as PathRuleTest,
)

if __name__ == "__main__":
    unittest.main()
