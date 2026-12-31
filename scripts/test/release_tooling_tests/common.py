#!/usr/bin/env python3
"""Tests for product release note and artifact verification tooling."""

from __future__ import annotations

import base64 as base64
import hashlib as hashlib
import importlib.util
import io
import json as json
import os as os
import re as re
import stat as stat
import subprocess as subprocess
import sys
import tempfile as tempfile
import unittest as unittest
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]


def load(name: str, path: Path):
    spec = importlib.util.spec_from_file_location(name, path)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    spec.loader.exec_module(module)
    return module


sys.path.insert(0, str(ROOT / "scripts/release"))
from turboism_release import (
    framework_update as framework_update,
)

notes = load("extract_release_notes", ROOT / "scripts/release/extract-release-notes.py")
release = load("verify_release", ROOT / "scripts/release/verify-release.py")


def agent(version: str) -> bytes:
    output = io.BytesIO()
    with zipfile.ZipFile(output, "w") as archive:
        archive.writestr(
            "META-INF/MANIFEST.MF",
            "Manifest-Version: 1.0\r\nImplementation-Version: " + version + "\r\n\r\n",
        )
    return output.getvalue()


def archive(
    path: Path,
    version: str,
    plugins: tuple[str, ...] = (),
    extra: tuple[tuple[str, bytes], ...] = (),
) -> None:
    with zipfile.ZipFile(path, "w") as output:
        output.writestr("turboism-agent.jar", agent(version))
        output.writestr("README.txt", f"Turboism {version}\n")
        for plugin in plugins:
            output.writestr(f"plugins/{plugin}.jar", b"plugin")
        for name, content in extra:
            output.writestr(name, content)


def sidecar(path: Path) -> None:
    path.with_name(path.name + ".sha256").write_text(
        f"{release.sha256(path)}  {path.name}\n",
        encoding="utf-8",
    )


def sdk_archive(path: Path) -> None:
    """Minimal developer SDK JAR carrying the plugin lifecycle contract class."""
    with zipfile.ZipFile(path, "w") as output:
        output.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\n\r\n")
        output.writestr("dev/turboism/sdk/plugin/TurboismPlugin.class", b"class")


def compatibility_entries(version: str) -> tuple[tuple[str, bytes], ...]:
    shim = io.BytesIO()
    with zipfile.ZipFile(shim, "w") as jar:
        jar.writestr(
            "META-INF/MANIFEST.MF",
            "Manifest-Version: 1.0\r\nTurboism-Framework-Layout-Shim: true\r\n\r\n",
        )
    return (
        (
            "install-script-engine.ps1",
            (
                ROOT / "packaging/windows-installer/compatibility/install-script-engine.ps1"
            ).read_bytes(),
        ),
        (
            "script-engine.json",
            (ROOT / "packaging/windows-installer/compatibility/script-engine.json").read_bytes(),
        ),
        (f"graal/lib/graal-host-{version}-turboism.jar", shim.getvalue()),
    )


def python_wheel_archive(path: Path, version: str) -> None:
    from turboism_release.artifact_layout import pep440_version

    pep440 = pep440_version(version)
    dist_info = f"turboism_sdk-{pep440}.dist-info"
    with zipfile.ZipFile(path, "w") as z:
        z.writestr("turboism/__init__.py", "# turboism\n")
        z.writestr("turboism/__init__.pyi", "# turboism stub\n")
        z.writestr("turboism/py.typed", "")
        z.writestr(
            f"{dist_info}/METADATA",
            f"Metadata-Version: 2.1\nName: turboism-sdk\nVersion: {pep440}\n",
        )
        z.writestr(
            f"{dist_info}/WHEEL", "Wheel-Version: 1.0\nRoot-Is-Purelib: true\nTag: py3-none-any\n"
        )
        z.writestr(f"{dist_info}/RECORD", f"{dist_info}/RECORD,,\n")


def event_processor_archive(path: Path) -> None:
    """Minimal developer event-processor JAR carrying the annotation processor."""
    with zipfile.ZipFile(path, "w") as output:
        output.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\n\r\n")
        output.writestr(
            "dev/turboism/eventprocessor/SubscribeEventProcessor.class",
            b"class",
        )
        output.writestr(
            "META-INF/services/javax.annotation.processing.Processor",
            "dev.turboism.eventprocessor.SubscribeEventProcessor\n",
        )


def write_framework_java_fixture(
    target: Path,
    *,
    version: str | None = None,
    channel: str | None = None,
    build_number: int | None = None,
):
    """Called by the existing Java verifier test: real Python/OpenSSL production-tool output."""
    from release_tooling_tests.framework_update_cases import FrameworkUpdateToolTest

    fixture = FrameworkUpdateToolTest("test_complete_framework_payload_and_explicit_exclusions")
    fixture.setUp()
    try:
        if version is not None or channel is not None or build_number is not None:
            previous_version = fixture.identity["version"]
            next_version = version or previous_version
            next_channel = channel or fixture.identity["channel"]
            next_build = (
                build_number if build_number is not None else fixture.identity["buildNumber"]
            )
            fixture.identity = {
                **fixture.identity,
                "version": next_version,
                "channel": next_channel,
                "buildNumber": next_build,
            }
            fixture.archive = fixture.home / f"turboism-{next_version}.zip"
            fixture.payloads["turboism-agent.jar"] = fixture.agent()
            if next_version != previous_version:
                fixture.payloads[f"graal/lib/sdk-{next_version}.jar"] = fixture.payloads.pop(
                    f"graal/lib/sdk-{previous_version}.jar"
                )
            fixture.rebuild()
        fixture.generate(target)
        (target / "public-keys.json").write_bytes(fixture.keyring.read_bytes())
    finally:
        fixture.doCleanups()
