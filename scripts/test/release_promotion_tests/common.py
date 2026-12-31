"""Candidate promotion tests: real local Git/payload verification, fake remote mutations."""

from __future__ import annotations

import contextlib as contextlib
import copy
import hashlib
import io as io
import json as json
import os as os
import subprocess as subprocess
import sys
import tempfile as tempfile
import unittest as unittest
from pathlib import Path
from unittest import (
    mock as mock,
)

from scripts.test.reviewed_releases_fixture import (
    table as table,
)

ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(ROOT / "scripts/release"))
from turboism_release import promotion as p
from turboism_release.candidate import (
    developer_artifacts as developer_artifacts,
)
from turboism_release.candidate import (
    framework_artifacts as framework_artifacts,
)

from scripts.test.test_release_tooling import (
    archive as archive,
)
from scripts.test.test_release_tooling import (
    event_processor_archive as event_processor_archive,
)
from scripts.test.test_release_tooling import (
    python_wheel_archive as python_wheel_archive,
)
from scripts.test.test_release_tooling import (
    sdk_archive as sdk_archive,
)
from scripts.test.test_release_tooling import (
    sidecar as sidecar,
)


class FakeGitHub:
    def __init__(self, run):
        self.run = run
        self.ref = None
        self.tag_object = None
        self.release = None
        self.latest = None
        self.writes = []
        self.fail_upload = False

    def api(self, path, *, method="GET", data=None, optional=False):
        if method == "GET":
            if path.startswith("actions/runs/"):
                return copy.deepcopy(self.run)
            if path.startswith("git/ref/"):
                return copy.deepcopy(self.ref)
            if path.startswith("git/tags/"):
                return copy.deepcopy(self.tag_object)
            if path == "releases/latest":
                return copy.deepcopy(self.latest)
            if path.startswith("releases/tags/"):
                # GitHub hides unpublished drafts from this endpoint (HTTP 404),
                # so a draft is only observable through the paginated list API.
                if self.release is None or self.release.get("draft") is True:
                    if optional:
                        return None
                    raise p.ReleaseError(f"GitHub GET {path} failed (HTTP 404)")
                if path != "releases/tags/" + self.release["tag_name"]:
                    raise AssertionError(path)
                return copy.deepcopy(self.release)
            if path.startswith("releases?per_page="):
                return [] if self.release is None else [copy.deepcopy(self.release)]
            if path.startswith("releases/"):
                if self.release is not None and path == f"releases/{self.release['id']}":
                    return copy.deepcopy(self.release)
                if optional:
                    return None
                raise p.ReleaseError(f"GitHub GET {path} failed (HTTP 404)")
            raise AssertionError(path)
        self.writes.append((method, path, copy.deepcopy(data)))
        if path == "git/tags":
            self.tag_object = {
                "sha": "b" * 40,
                "tag": data["tag"],
                "message": data["message"],
                "object": {"type": "commit", "sha": data["object"]},
            }
            return self.tag_object
        if path == "git/refs":
            self.ref = {"object": {"type": "tag", "sha": data["sha"]}}
            return self.ref
        if path == "releases":
            self.release = {
                "id": 42,
                "tag_name": data["tag_name"],
                "draft": True,
                "prerelease": False,
                "assets": [],
            }
            return self.release
        if path.startswith("releases/"):
            if self.release is not None and path == f"releases/{self.release['id']}":
                self.release.update(data)
                return self.release
            raise AssertionError(path)
        raise AssertionError(path)

    def upload(self, tag, path):
        if self.fail_upload:
            self.fail_upload = False
            raise p.ReleaseError("injected upload failure")
        self.writes.append(("upload", tag, path.name))
        self.release["assets"].append(
            {
                "name": path.name,
                "size": path.stat().st_size,
                "digest": "sha256:" + hashlib.sha256(path.read_bytes()).hexdigest(),
            }
        )
