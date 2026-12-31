#!/usr/bin/env python3
"""Stdlib runnable suite for scripts/check_remote_hygiene.py (review-fix round 2).

Run:  python3 scripts/test/test_check_remote_hygiene.py
Covers positive/negative path cases (case-insensitive, env templates
forbidden), secret-value signatures incl. fine-grained GitHub PAT (never the
value), the add-then-delete outgoing invariant, merge-resolution bypass,
rename under diff.renames=true, >1 MiB text tokens, malformed push stdin
fails closed, secret-shaped filename redaction, -C hook target resolution
from an unrelated cwd, preservation/idempotence of existing hooks, and
assistant co-author trailers in commit messages.
Runtime-constructed tokens so no literal signature exists in this source.
"""

import json as json
import os
import subprocess
import sys
import tempfile as tempfile
import unittest as unittest
from pathlib import Path

_SCRIPTS_DIR = str(Path(__file__).resolve().parents[2])
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)
import check_remote_hygiene as crh

GIT = ["git"]
CHECKER = [sys.executable, str(Path(crh.__file__))]


def run_git(repo, *args):
    return subprocess.run(GIT + list(args), cwd=repo, capture_output=True, text=True, check=True)


def fresh_repo(tmp):
    repo = os.path.join(tmp, "fixture")
    os.makedirs(repo)
    run_git(repo, "init", "-q", "-b", "main")
    run_git(repo, "config", "user.name", "Hygiene Test")
    run_git(repo, "config", "user.email", "hygiene@example.invalid")
    return repo


def commit_all(repo, msg):
    run_git(repo, "add", "-A")
    run_git(repo, "commit", "-q", "-m", msg)
    return run_git(repo, "rev-parse", "HEAD").stdout.strip()


def run_checker(repo, *args, stdin_text=None):
    return subprocess.run(
        CHECKER + list(args), cwd=repo, input=stdin_text, capture_output=True, text=True
    )


def ghp(n):
    return "ghp_" + chr(ord("A") + n % 26) * 36
