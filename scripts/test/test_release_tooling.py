#!/usr/bin/env python3
"""Tests for release tooling scripts and workflows."""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

_TEST_DIR = str(Path(__file__).resolve().parent)
if _TEST_DIR not in sys.path:
    sys.path.insert(0, _TEST_DIR)

from release_tooling_tests.common import (
    ROOT as ROOT,
)
from release_tooling_tests.common import (
    agent as agent,
)
from release_tooling_tests.common import (
    archive as archive,
)
from release_tooling_tests.common import (
    base64 as base64,
)
from release_tooling_tests.common import (
    compatibility_entries as compatibility_entries,
)
from release_tooling_tests.common import (
    event_processor_archive as event_processor_archive,
)
from release_tooling_tests.common import (
    framework_update as framework_update,
)
from release_tooling_tests.common import (
    hashlib as hashlib,
)
from release_tooling_tests.common import (
    importlib as importlib,
)
from release_tooling_tests.common import (
    io as io,
)
from release_tooling_tests.common import (
    json as json,
)
from release_tooling_tests.common import (
    load as load,
)
from release_tooling_tests.common import (
    notes as notes,
)
from release_tooling_tests.common import (
    os as os,
)
from release_tooling_tests.common import (
    python_wheel_archive as python_wheel_archive,
)
from release_tooling_tests.common import (
    re as re,
)
from release_tooling_tests.common import (
    release as release,
)
from release_tooling_tests.common import (
    sdk_archive as sdk_archive,
)
from release_tooling_tests.common import (
    sidecar as sidecar,
)
from release_tooling_tests.common import (
    stat as stat,
)
from release_tooling_tests.common import (
    subprocess as subprocess,
)
from release_tooling_tests.common import (
    tempfile as tempfile,
)
from release_tooling_tests.common import (
    write_framework_java_fixture as write_framework_java_fixture,
)
from release_tooling_tests.common import (
    zipfile as zipfile,
)
from release_tooling_tests.framework_update_cases import (
    FrameworkUpdateToolTest as FrameworkUpdateToolTest,
)
from release_tooling_tests.release_workflow_cases import (
    ReleaseNotesTest as ReleaseNotesTest,
)
from release_tooling_tests.release_workflow_cases import (
    ReleaseWorkflowTest as ReleaseWorkflowTest,
)
from release_tooling_tests.release_workflow_cases import (
    RootReadmeTest as RootReadmeTest,
)
from release_tooling_tests.verifier_cases import (
    PreSigningVerifyTest as PreSigningVerifyTest,
)
from release_tooling_tests.verifier_cases import (
    ReleaseVerifierTest as ReleaseVerifierTest,
)

if __name__ == "__main__":
    unittest.main()
