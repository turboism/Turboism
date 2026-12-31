#!/usr/bin/env python3
"""Offline contract tests for the exact-host resource scheduler."""

from __future__ import annotations

import contextlib as contextlib
import io as io
import json as json
import re as re
import sqlite3
import subprocess as subprocess
import sys
import tempfile as tempfile
import unittest as unittest
from pathlib import Path
from unittest import (
    mock as mock,
)

ROOT = Path(__file__).resolve().parents[3]
PREVIEW = ROOT / "scripts" / "preview"
sys.path.insert(0, str(PREVIEW))
sys.path.insert(0, str(ROOT / "scripts"))
import reviewed_host_artifacts

REVIEWED_VERSIONS = tuple(
    reviewed_host_artifacts.compact(version) for version in reviewed_host_artifacts.load()
)
REVIEWED_VERSIONS_DOTTED = tuple(reviewed_host_artifacts.load())

import check_reviewed_releases
import host_validation as scheduler
from turboism_dev import (
    class_pins as class_pins,
)

version_derivation = check_reviewed_releases
queue = scheduler.queue

# Python 3.10 does not export SQLite result-code constants. These public SQLite
# codes match the compatibility fallbacks used by the queue implementation.
SQLITE_ERROR = getattr(sqlite3, "SQLITE_ERROR", 1)
SQLITE_BUSY = getattr(sqlite3, "SQLITE_BUSY", 5)
SQLITE_PROTOCOL = getattr(sqlite3, "SQLITE_PROTOCOL", 15)
