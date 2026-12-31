#!/usr/bin/env python3
"""Offline contract tests for the exact-host resource scheduler."""

from __future__ import annotations

import contextlib
import io
import json
import re
import sqlite3
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

ROOT = Path(__file__).resolve().parents[3]
PREVIEW = ROOT / "scripts" / "preview"
sys.path.insert(0, str(PREVIEW))
sys.path.insert(0, str(ROOT / "scripts"))
import reviewed_host_artifacts  # noqa: E402

REVIEWED_VERSIONS = tuple(
    reviewed_host_artifacts.compact(version) for version in reviewed_host_artifacts.load()
)
REVIEWED_VERSIONS_DOTTED = tuple(reviewed_host_artifacts.load())

import check_reviewed_releases as version_derivation  # noqa: E402
import host_validation as scheduler  # noqa: E402
from turboism_dev import class_pins  # noqa: E402

queue = scheduler.queue

# Python 3.10 does not export SQLite result-code constants. These public SQLite
# codes match the compatibility fallbacks used by the queue implementation.
SQLITE_ERROR = getattr(sqlite3, "SQLITE_ERROR", 1)
SQLITE_BUSY = getattr(sqlite3, "SQLITE_BUSY", 5)
SQLITE_PROTOCOL = getattr(sqlite3, "SQLITE_PROTOCOL", 15)


