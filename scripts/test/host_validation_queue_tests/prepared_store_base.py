"""Host validation queue test cases."""

from __future__ import annotations

import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

from host_validation_queue_tests.common import (
    queue,
)


class _PreparedStoreBase(unittest.TestCase):
    def setUp(self) -> None:
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.base = Path(self.temp.name)
        self.store = queue.Store(self.base / "queue")
        self.prepared = queue.PreparedStore(self.store)
        self.source = self.base / "source"
        self.preview = self.source / "scripts/preview"
        self.preview.mkdir(parents=True)
        for name in (
            "run-cubism-host-validation.sh",
            "host-validation-env.sh",
            "host-validation-transport.sh",
            "archive-cubism-host-evidence.sh",
            "host_validation.py",
            "host_validation_queue.py",
            "host_validation_containment.py",
            "host_validation_evidence.py",
        ):
            (self.preview / name).write_text("# test fixture, never executed\n")
        (self.preview / "hvq").mkdir()
        (self.preview / "hvq/__init__.py").write_text("# test fixture, never executed\n")
        subprocess.run(["git", "init", "-q", str(self.source)], check=True)
        subprocess.run(["git", "add", "."], cwd=self.source, check=True)
        subprocess.run(
            [
                "git",
                "-c",
                "user.name=Queue Test",
                "-c",
                "user.email=test@example.invalid",
                "-c",
                "core.hooksPath=/dev/null",
                "-c",
                "commit.gpgsign=false",
                "commit",
                "-qm",
                "fixture",
            ],
            cwd=self.source,
            check=True,
        )
        self.input = self.base / "input with spaces.jar"
        self.input.write_bytes(b"original artifact")
        self.request = {
            "schemaVersion": 1,
            "environment": {},
            "argv": ["--name", "test", "--agent", str(self.input), "--version", "5302"],
        }

    def mcp_request(self):
        client = self.preview / "mcp-host-validation-client.py"
        client.write_text("# reviewed stdlib-client fixture, never executed\n")
        return {
            "schemaVersion": 1,
            "environment": {},
            "argv": [
                "--name",
                "mcp",
                "--version",
                "5302",
                "--agent",
                str(self.input),
                "--client-script",
                str(client) + ":mcp-host-validation-client.py",
                "--client-python",
                str(Path(sys.executable).resolve()),
                "--result-file",
                "state/mcp-host-validation.properties",
                "--require-fixture-unchanged",
            ],
        }

    def edit_protocol_request(self, version="5304"):
        client = (
            self.source
            / "validation/protocol-edit-compat-host-probe/client/protocol_edit_host_probe.py"
        )
        client.parent.mkdir(parents=True, exist_ok=True)
        client.write_text("# reviewed stdlib client fixture, never executed\n")
        return {
            "schemaVersion": 1,
            "environment": {},
            "argv": [
                "--name",
                "edit-protocol",
                "--version",
                version,
                "--agent",
                str(self.input),
                "--client-script",
                str(client) + ":protocol-edit-host-probe.py",
                "--client-python",
                str(Path(sys.executable).resolve()),
                "--result-file",
                "state/edit-protocol-host-validation-result.properties",
                "--require-fixture-unchanged",
            ],
        }

    def edit_protocol_assisted_options(self):
        agent = self.base / "native-startup-assistance-agent.jar"
        agent.write_bytes(b"aux agent fixture")
        return [
            "--aux-agent",
            str(agent) + ":native-startup-assistance-agent.jar",
            "--jvm-option",
            "-Dturboism.validation.startupAssistance=true",
            "--jvm-option",
            "-Dturboism.optimization.mesaGlThread=false",
            "--linux-env",
            "mesa_glthread=false",
        ]

    def memory_request(self):
        directory = self.source / "scripts/test"
        directory.mkdir(exist_ok=True)
        names = ("measure-task-memory.py", "host_memory_identity.py", "host_resource_counters.py")
        for name in (*names, "start-task-memory-observer.sh"):
            (directory / name).write_text("# isolated inventory fixture, never executed\n")
        argv = [
            "--name",
            "native-resource",
            "--version",
            "5302",
            "--agent",
            str(self.input),
            "--remote-pre-launch",
            str(directory / "start-task-memory-observer.sh"),
            "--remote-pre-launch-background",
            "--remote-pre-launch-arg",
            str(Path(sys.executable).resolve()),
        ]
        for name in names:
            argv.extend(["--home-file", str(directory / name) + ":validation/" + name])
        reviewed = (
            self.source / "scripts/preview/reviewed_host_artifacts.py",
            self.source / "compatibility/cubism/reviewed-releases.json",
        )
        for path in reviewed:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text("# isolated inventory fixture, never executed\n")
            argv.extend(["--home-file", f"{path}:validation/{path.name}"])
        return {"schemaVersion": 1, "argv": argv, "environment": {}}
