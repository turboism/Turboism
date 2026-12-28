#!/usr/bin/env python3
"""Verify the external Python plugin consumer workflow end-to-end in an isolated offline venv.

Modes:

- ``check`` — creates an isolated temporary directory and offline ``.venv``, installs the freshly
  built ``turboism_sdk-*.whl`` with ``--no-index --no-deps --isolated``, verifies ``turboism-plugin``
  and ``python -m turboism.plugin_cli`` entrypoints, confirms lazy CLI isolation from ``import turboism``,
  runs ``turboism-plugin init``, static type checks (when ``mypy`` is available), plugin unit tests,
  ``turboism-plugin validate``, deterministic double-packaging (verifying identical ``.zip`` bytes and
  ``.sha256``), and validates the produced archive through ``PythonPluginZipValidationCli``.

- ``selftest`` — runs ``check`` and then verifies fail-closed rejection on negative fixtures:
  missing ``environment.requiresCubism``, invalid ``turboismApi`` range, invalid PEP 440
  ``python.requiresPython``, missing AST ``entry`` symbol, ZIP with ``..`` path traversal, and ZIP
  missing ``plugin.json``.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import shutil
import subprocess
import sys
import tempfile
import venv
import zipfile
from pathlib import Path

ZIP_VALIDATION_CLI = "dev.turboism.pluginmanagement.PythonPluginZipValidationCli"
SUBPROCESS_TIMEOUT = 180


class CheckFailure(Exception):
    """Raised when an external Python plugin template contract assertion fails."""


def fail(message: str) -> None:
    raise CheckFailure(message)


def _venv_bin(venv_dir: Path, name: str) -> Path:
    if os.name == "nt":
        return venv_dir / "Scripts" / f"{name}.exe"
    return venv_dir / "bin" / name


def _run(
    cmd: list[str], cwd: Path, log: Path, env: dict[str, str] | None = None
) -> subprocess.CompletedProcess[str]:
    log.parent.mkdir(parents=True, exist_ok=True)
    with log.open("w", encoding="utf-8") as handle:
        handle.write("$ " + " ".join(cmd) + "\n\n")
        handle.flush()
        return subprocess.run(
            cmd,
            cwd=cwd,
            env=env,
            stdout=handle,
            stderr=subprocess.STDOUT,
            timeout=SUBPROCESS_TIMEOUT,
            text=True,
        )


def _log_tail(log: Path, lines: int = 40) -> str:
    try:
        return "".join(
            log.read_text(encoding="utf-8", errors="replace").splitlines(keepends=True)[-lines:]
        )
    except OSError:
        return "<unreadable log>"


def _resolve_wheel(wheel_path: Path | None, wheel_dir: Path | None) -> Path:
    if wheel_path is not None:
        if not wheel_path.is_file():
            fail(f"Wheel file not found: {wheel_path}")
        return wheel_path.resolve()
    if wheel_dir is not None:
        candidates = sorted(wheel_dir.glob("turboism_sdk-*-py3-none-any.whl"))
        if len(candidates) != 1:
            fail(f"Expected exactly 1 turboism_sdk wheel in {wheel_dir}, found {candidates}")
        return candidates[0].resolve()
    fail("Either --wheel or --wheel-dir must be provided")
    raise AssertionError("unreachable")


def _clean_env() -> dict[str, str]:
    env = os.environ.copy()
    env.pop("PYTHONPATH", None)
    env.pop("PIP_INDEX_URL", None)
    env.pop("PIP_EXTRA_INDEX_URL", None)
    env["PIP_NO_INDEX"] = "1"
    env["PIP_DISABLE_PIP_VERSION_CHECK"] = "1"
    return env


def _create_isolated_venv(work: Path, wheel: Path) -> tuple[Path, Path, dict[str, str]]:
    venv_dir = work / ".venv"
    venv.EnvBuilder(with_pip=True, clear=True, system_site_packages=False).create(venv_dir)
    venv_python = _venv_bin(venv_dir, "python")
    cli_bin = _venv_bin(venv_dir, "turboism-plugin")
    env = _clean_env()

    install_log = work / "logs" / "pip-install.log"
    res = _run(
        [
            str(venv_python),
            "-m",
            "pip",
            "install",
            "--no-index",
            "--no-deps",
            "--isolated",
            "--no-build-isolation",
            str(wheel),
        ],
        cwd=work,
        log=install_log,
        env=env,
    )
    if res.returncode != 0:
        fail(f"Offline wheel install failed:\n{_log_tail(install_log)}")
    if not cli_bin.is_file():
        fail(f"Expected console script entrypoint not created: {cli_bin}")
    return venv_python, cli_bin, env


def _run_java_zip_validator(
    java_bin: str,
    runtime_classpath: str,
    zip_path: Path,
    work: Path,
    log_name: str,
) -> subprocess.CompletedProcess[str]:
    log = work / "logs" / log_name
    return _run(
        [java_bin, "-cp", runtime_classpath, ZIP_VALIDATION_CLI, str(zip_path)],
        cwd=work,
        log=log,
    )


def run_check(
    wheel: Path,
    runtime_classpath: str,
    java_bin: str,
    work: Path,
) -> tuple[Path, Path, Path, dict[str, str]]:
    """Run the positive end-to-end external Python plugin verification flow."""
    if work.exists():
        shutil.rmtree(work)
    work.mkdir(parents=True, exist_ok=True)

    venv_python, cli_bin, env = _create_isolated_venv(work, wheel)

    # 1. Verify CLI help via both console script and python -m
    for idx, cmd in enumerate(
        (
            [str(cli_bin), "--help"],
            [str(venv_python), "-m", "turboism.plugin_cli", "--help"],
        ),
        start=1,
    ):
        log = work / "logs" / f"cli-help-{idx}.log"
        res = _run(cmd, cwd=work, log=log, env=env)
        if res.returncode != 0:
            fail(f"CLI help failed ({cmd}):\n{_log_tail(log)}")

    # 2. Verify lazy isolation: `import turboism` must NOT load `turboism.plugin_cli`
    lazy_log = work / "logs" / "lazy-import-check.log"
    res = _run(
        [
            str(venv_python),
            "-c",
            "import sys, turboism; assert 'turboism.plugin_cli' not in sys.modules, 'plugin_cli eagerly imported'",
        ],
        cwd=work,
        log=lazy_log,
        env=env,
    )
    if res.returncode != 0:
        fail(f"Lazy import isolation check failed:\n{_log_tail(lazy_log)}")

    # 3. Scaffold a fresh plugin via `turboism-plugin init`
    plugin_dir = work / "consumer-plugin"
    init_log = work / "logs" / "cli-init.log"
    res = _run(
        [
            str(cli_bin),
            "init",
            "--dir",
            str(plugin_dir),
            "--id",
            "dev.example.pyconsumer",
            "--name",
            "Python Consumer Plugin",
            "--module",
            "main.py",
            "--class-name",
            "PyConsumerPlugin",
            "--author",
            "Turboism CI",
            "--requires-cubism",
            "true",
            "--requires-python",
            ">=3.10",
            "--non-interactive",
        ],
        cwd=work,
        log=init_log,
        env=env,
    )
    if res.returncode != 0:
        fail(f"turboism-plugin init failed:\n{_log_tail(init_log)}")

    # 4. Run static type checking against the installed wheel's .pyi stubs (fail-closed)
    mypy_bin = shutil.which("mypy")
    if not mypy_bin:
        fail(
            "mypy is required to validate installed turboism-sdk .pyi stubs; "
            'install with: python3 -m pip install "mypy==2.4.1"'
        )
    mypy_log = work / "logs" / "mypy.log"
    res = _run(
        [
            mypy_bin,
            "--python-executable",
            str(venv_python),
            "--no-incremental",
            "--cache-dir",
            str(work / ".mypy_cache"),
            "main.py",
            "tests/test_plugin.py",
        ],
        cwd=plugin_dir,
        log=mypy_log,
        env=env,
    )
    if res.returncode != 0:
        fail(f"mypy type check failed against installed turboism-sdk stubs:\n{_log_tail(mypy_log)}")

    # 5. Run plugin unit tests inside the isolated venv
    unit_log = work / "logs" / "plugin-unittest.log"
    res = _run(
        [str(venv_python), "-m", "unittest", "discover", "-s", "tests", "-v"],
        cwd=plugin_dir,
        log=unit_log,
        env=env,
    )
    if res.returncode != 0:
        fail(f"Generated plugin unit tests failed:\n{_log_tail(unit_log)}")

    # 6. Validate source directory
    val_dir_log = work / "logs" / "validate-dir.log"
    res = _run([str(cli_bin), "validate", str(plugin_dir)], cwd=work, log=val_dir_log, env=env)
    if res.returncode != 0:
        fail(f"turboism-plugin validate (dir) failed:\n{_log_tail(val_dir_log)}")

    # 7. Package twice and assert byte-for-byte deterministic .zip and .sha256
    zip1 = work / "out1" / "plugin.zip"
    zip2 = work / "out2" / "plugin.zip"
    for idx, out_zip in enumerate((zip1, zip2), start=1):
        pkg_log = work / "logs" / f"package-{idx}.log"
        res = _run(
            [str(cli_bin), "package", str(plugin_dir), "--skip-vendor", "--output", str(out_zip)],
            cwd=work,
            log=pkg_log,
            env=env,
        )
        if res.returncode != 0:
            fail(f"turboism-plugin package pass {idx} failed:\n{_log_tail(pkg_log)}")

    bytes1 = zip1.read_bytes()
    bytes2 = zip2.read_bytes()
    if bytes1 != bytes2:
        fail("Deterministic packaging check failed: consecutive ZIP builds differ in bytes")
    sha1 = Path(f"{zip1}.sha256").read_text(encoding="utf-8")
    sha2 = Path(f"{zip2}.sha256").read_text(encoding="utf-8")
    if sha1 != sha2:
        fail("Deterministic packaging check failed: consecutive .sha256 files differ")
    actual_sha = hashlib.sha256(bytes1).hexdigest()
    if not sha1.startswith(f"{actual_sha}  "):
        fail(f"SHA-256 sidecar mismatch: expected prefix {actual_sha}, got {sha1!r}")

    # 8. Validate packaged ZIP via CLI
    val_zip_log = work / "logs" / "validate-zip.log"
    res = _run([str(cli_bin), "validate", str(zip1)], cwd=work, log=val_zip_log, env=env)
    if res.returncode != 0:
        fail(f"turboism-plugin validate (zip) failed:\n{_log_tail(val_zip_log)}")

    # 9. Validate packaged ZIP via production Java PythonPluginZipValidationCli
    java_res = _run_java_zip_validator(
        java_bin, runtime_classpath, zip1, work, "java-zip-validation.log"
    )
    if java_res.returncode != 0:
        fail(
            f"PythonPluginZipValidationCli rejected the packaged ZIP:\n"
            f"{_log_tail(work / 'logs' / 'java-zip-validation.log')}"
        )

    print(
        f"PASS external Python plugin template gate "
        f"(wheel={wheel.name}, zip={zip1.name}, sha256={actual_sha[:12]}...)"
    )
    return plugin_dir, venv_python, cli_bin, env


def run_selftest(wheel: Path, runtime_classpath: str, java_bin: str, work: Path) -> None:
    """Run positive check plus negative fail-closed fixtures."""
    plugin_dir, _venv_python, cli_bin, env = run_check(wheel, runtime_classpath, java_bin, work)
    base_manifest = json.loads((plugin_dir / "plugin.json").read_text(encoding="utf-8"))

    def assert_dir_rejected(case_name: str, mutator) -> None:
        case_dir = work / "selftest" / case_name
        shutil.copytree(plugin_dir, case_dir)
        mutator(case_dir)
        log = work / "logs" / f"selftest-{case_name}.log"
        res = _run([str(cli_bin), "validate", str(case_dir)], cwd=work, log=log, env=env)
        if res.returncode == 0:
            fail(f"Selftest '{case_name}' unexpectedly passed validation")

    # 1. Missing environment.requiresCubism
    def drop_env(d: Path) -> None:
        m = json.loads(json.dumps(base_manifest))
        m.pop("environment", None)
        (d / "plugin.json").write_text(json.dumps(m), encoding="utf-8")

    assert_dir_rejected("missing-environment", drop_env)

    # 2. Invalid turboismApi range
    def bad_api(d: Path) -> None:
        m = json.loads(json.dumps(base_manifest))
        m["turboismApi"] = "[2.0.0,1.0.0)"
        (d / "plugin.json").write_text(json.dumps(m), encoding="utf-8")

    assert_dir_rejected("invalid-turboism-api", bad_api)

    # 3. Invalid PEP 440 python.requiresPython
    def bad_pep440(d: Path) -> None:
        m = json.loads(json.dumps(base_manifest))
        m["python"]["requiresPython"] = "python>=3.10"
        (d / "plugin.json").write_text(json.dumps(m), encoding="utf-8")

    assert_dir_rejected("invalid-pep440", bad_pep440)

    # 4. Missing AST entry symbol
    def missing_symbol(d: Path) -> None:
        m = json.loads(json.dumps(base_manifest))
        m["entry"] = "main.py:NonExistentSymbol"
        (d / "plugin.json").write_text(json.dumps(m), encoding="utf-8")

    assert_dir_rejected("missing-entry-symbol", missing_symbol)

    # 5. Path traversal ZIP rejected by BOTH CLI and Java PythonPluginZipValidationCli
    traversal_zip = work / "selftest" / "traversal.zip"
    traversal_zip.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(traversal_zip, "w") as zf:
        zf.writestr("../escape.py", "print('escape')\n")
        zf.writestr("plugin.json", json.dumps(base_manifest))

    cli_trav = _run(
        [str(cli_bin), "validate", str(traversal_zip)],
        cwd=work,
        log=work / "logs" / "selftest-traversal-cli.log",
        env=env,
    )
    if cli_trav.returncode == 0:
        fail("Selftest 'traversal-zip' unexpectedly passed CLI validation")

    java_trav = _run_java_zip_validator(
        java_bin, runtime_classpath, traversal_zip, work, "selftest-traversal-java.log"
    )
    if java_trav.returncode == 0:
        fail("Selftest 'traversal-zip' unexpectedly passed PythonPluginZipValidationCli")

    # 6. ZIP missing plugin.json rejected by PythonPluginZipValidationCli
    no_manifest_zip = work / "selftest" / "no-manifest.zip"
    with zipfile.ZipFile(no_manifest_zip, "w") as zf:
        zf.writestr("main.py", "class StarterPlugin:\n    pass\n")
    java_no_manifest = _run_java_zip_validator(
        java_bin, runtime_classpath, no_manifest_zip, work, "selftest-no-manifest-java.log"
    )
    if java_no_manifest.returncode == 0:
        fail("Selftest 'no-manifest-zip' unexpectedly passed PythonPluginZipValidationCli")

    print("PASS external Python plugin template selftest (6 negative fixtures rejected)")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mode", choices=("check", "selftest"))
    parser.add_argument(
        "--wheel", type=Path, default=None, help="Explicit path to turboism_sdk-*.whl"
    )
    parser.add_argument(
        "--wheel-dir", type=Path, default=None, help="Directory containing turboism_sdk-*.whl"
    )
    parser.add_argument(
        "--runtime-classpath", required=True, help="Java classpath for PythonPluginZipValidationCli"
    )
    parser.add_argument("--java", default="java", help="Path to java executable")
    parser.add_argument(
        "--work-dir", type=Path, default=None, help="Working directory for isolated venv and logs"
    )
    args = parser.parse_args()

    try:
        wheel = _resolve_wheel(args.wheel, args.wheel_dir)
        if args.work_dir is not None:
            work = args.work_dir.resolve()
            if args.mode == "check":
                run_check(wheel, args.runtime_classpath, args.java, work)
            else:
                run_selftest(wheel, args.runtime_classpath, args.java, work)
        else:
            with tempfile.TemporaryDirectory(prefix="turboism-py-template-gate-") as tmp:
                work = Path(tmp)
                if args.mode == "check":
                    run_check(wheel, args.runtime_classpath, args.java, work)
                else:
                    run_selftest(wheel, args.runtime_classpath, args.java, work)
    except CheckFailure as exc:
        print(f"FAIL {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
