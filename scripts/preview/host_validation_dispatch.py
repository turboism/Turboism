#!/usr/bin/env python3
"""Declarative argument resolver for scripts/preview/run-host-validation-task.sh.

Reads the optional ``dispatch`` specification for a task from
``scripts/preview/host-validation-tasks.json``, validates the requested Cubism
version and required build artifacts, resolves fixtures/globs/templates, and
writes NUL-delimited arguments for ``scripts/preview/run-cubism-host-validation.sh``
to stdout.

Self-contained stdlib-only module (no shared dev-package imports) so the host
validation queue can snapshot ``scripts/preview/`` independently.
"""

from __future__ import annotations

import argparse
import fnmatch
import json
import os
import re
import subprocess
import sys
from pathlib import Path
from typing import Any

_VERSION_RE = re.compile(r"^5[0-3][0-9]{2}$")
_DOTTED_RE = re.compile(r"^[0-9]{4}$")


class DispatchError(Exception):
    """Fail-closed dispatch error carrying a deterministic shell exit code."""

    def __init__(self, message: str, exit_code: int = 2) -> None:
        super().__init__(message)
        self.exit_code = exit_code


def _dotted_version(version: str) -> str:
    if not _DOTTED_RE.match(version):
        raise DispatchError(f"host validation: invalid version format: {version}", 2)
    return f"{version[0]}.{version[1]}.{version[2:]}"


def _expected_core_tuple(version: str) -> str:
    prefix = version[:2]
    if prefix in ("50", "51"):
        return "5.0.0"
    if prefix == "52":
        return "5.0.256"
    if prefix == "53":
        patch = int(version[2:4], 10)
        return "6.0.257" if patch < 4 else "6.0.513"
    raise DispatchError(f"error: no observed Core tuple for {version}", 2)


def _load_fixture_defaults(preview_dir: Path) -> dict[str, str]:
    fixtures_py = preview_dir / "host_validation_fixtures.py"
    if not fixtures_py.is_file():
        return {}
    proc = subprocess.run(
        [sys.executable, "-B", str(fixtures_py), "env-defaults"],
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode != 0:
        return {}
    defaults: dict[str, str] = {}
    for line in proc.stdout.splitlines():
        if "=" in line:
            key, val = line.split("=", 1)
            if key and val:
                defaults[key] = val
    return defaults


def _fixture_corpus_sha256(preview_dir: Path, corpus_name: str) -> str:
    fixtures_py = preview_dir / "host_validation_fixtures.py"
    if not fixtures_py.is_file():
        raise DispatchError(
            f"host validation: host_validation_fixtures.py missing for corpus fixture {corpus_name}",
            2,
        )
    proc = subprocess.run(
        [sys.executable, "-B", str(fixtures_py), "sha256", corpus_name],
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode != 0 or not proc.stdout.strip():
        detail = proc.stderr.strip() or f"unable to resolve sha256 for {corpus_name}"
        raise DispatchError(detail, 2)
    return proc.stdout.strip()


def _resolve_env(name: str, env: dict[str, str], defaults: dict[str, str]) -> str:
    val = env.get(name, "")
    if val:
        return val
    return defaults.get(name, "")


def _select_standard_fixture(
    version: str,
    reviewed_versions: set[str],
    env: dict[str, str],
    defaults: dict[str, str],
) -> tuple[str, str]:
    if not _VERSION_RE.match(version) or version not in reviewed_versions:
        raise DispatchError(f"host validation: unsupported fixture version: {version}", 2)
    semver = _dotted_version(version)
    pspec = f"TURBOISM_HOST_VALIDATION_FIXTURE_{version}"
    sspec = f"TURBOISM_HOST_VALIDATION_FIXTURE_{version}_SHA256"
    src = _resolve_env(pspec, env, defaults)
    sha = _resolve_env(sspec, env, defaults)
    if src:
        if not sha:
            raise DispatchError(f"host validation: {pspec} set but {sspec} missing", 2)
        return src, sha
    if sha:
        raise DispatchError(
            f"host validation: Cubism {semver} fixture path is required; "
            f"copy .env.example to .env and set {pspec}",
            2,
        )
    fallback_ver = _resolve_env("TURBOISM_HOST_VALIDATION_DEFAULT_FIXTURE_VERSION", env, defaults)
    if not fallback_ver:
        fallback_ver = "5303"
    fallback_pspec = f"TURBOISM_HOST_VALIDATION_FIXTURE_{fallback_ver}"
    fallback_sspec = f"TURBOISM_HOST_VALIDATION_FIXTURE_{fallback_ver}_SHA256"
    fb_src = _resolve_env(fallback_pspec, env, defaults)
    fb_sha = _resolve_env(fallback_sspec, env, defaults)
    if not fb_src:
        raise DispatchError(
            f"host validation: default Cubism fixture path for {semver} is required; "
            f"copy .env.example to .env and set {fallback_pspec}",
            2,
        )
    return fb_src, fb_sha


def _select_core_acquisition_metadata(repo_root: Path, version: str) -> tuple[str, str, str]:
    semver = _dotted_version(version)
    materialize = repo_root / "scripts/materialize_verification_records.py"
    proc = subprocess.run(
        [sys.executable, str(materialize)],
        capture_output=True,
        text=True,
        check=False,
    )
    if proc.returncode != 0:
        raise DispatchError(
            proc.stderr.strip()
            or f"error: failed to materialize verification records for {version}",
            2,
        )
    core_rec = repo_root / f"build/generated/verification/cubism-{semver}-core-model-read.json"
    edit_rec = repo_root / f"build/generated/verification/cubism-{semver}-editor-model.json"
    if not core_rec.is_file() or not edit_rec.is_file():
        raise DispatchError(f"error: unsupported installed Core acquisition version: {version}", 2)
    core = json.loads(core_rec.read_text(encoding="utf-8"))
    edit = json.loads(edit_rec.read_text(encoding="utf-8"))
    return (
        str(core["profileId"]),
        str(edit["artifact"]["sha256"]),
        str(core["artifact"]["sha256"]),
    )


def _render_template(template: str, ctx: dict[str, str]) -> str:
    result = template
    for key, value in ctx.items():
        result = result.replace("{" + key + "}", value)
    return result


def _find_first_file(directory: Path, pattern: str) -> str | None:
    if not directory.is_dir():
        return None
    matches = sorted(
        entry
        for entry in directory.iterdir()
        if entry.is_file() and fnmatch.fnmatch(entry.name, pattern)
    )
    return str(matches[0]) if matches else None


def _parse_dispatch_positionals(
    task_id: str,
    dispatch: dict[str, Any],
    admitted_versions: list[str],
    raw_args: list[str],
    usage_file: str,
    env: dict[str, str],
    defaults: dict[str, str],
) -> tuple[str, str, str, str, list[str]]:
    version_required = bool(dispatch.get("versionRequired", True))
    default_run_label = str(dispatch.get("defaultRunLabel", "r1"))
    usage_args = str(dispatch.get("usageArgs", "[run-label] [runner-options...]"))
    versions_bar = "|".join(admitted_versions) if admitted_versions else "version"

    args = list(raw_args)
    if version_required and not args:
        raise DispatchError(f"usage: {usage_file} <{versions_bar}> {usage_args}", 2)

    mode_cfg = dispatch.get("modeArg")
    mode_value = ""
    run_label = default_run_label

    if version_required:
        version = args.pop(0)
        if mode_cfg:
            allowed_modes = set(mode_cfg.get("allowed") or [])
            mode_value = str(mode_cfg.get("default", ""))
            interchangeable = bool(mode_cfg.get("interchangeableWithRunLabel", False))
            if interchangeable:
                for _ in range(2):
                    if args and not args[0].startswith("--"):
                        tok = args.pop(0)
                        if tok in allowed_modes:
                            mode_value = tok
                        else:
                            run_label = tok
            else:
                if args and not args[0].startswith("--"):
                    run_label = args.pop(0)
                if args and not args[0].startswith("--"):
                    tok = args.pop(0)
                    if tok not in allowed_modes:
                        raise DispatchError(
                            f"error: {task_id} host validation: unsupported mode: {tok}", 2
                        )
                    mode_value = tok
        else:
            if args and not args[0].startswith("--"):
                run_label = args.pop(0)
    else:
        default_ver_env = str(
            dispatch.get("defaultVersionEnv", "TURBOISM_HOST_VALIDATION_DEFAULT_VERSION")
        )
        version = _resolve_env(default_ver_env, env, defaults) or "5302"
        if args and not args[0].startswith("--"):
            version = args.pop(0)
            if args and not args[0].startswith("--"):
                run_label = args.pop(0)

    if not _VERSION_RE.match(version) or version not in admitted_versions:
        admitted_str = ", ".join(admitted_versions) if admitted_versions else "none"
        raise DispatchError(
            f"error: {task_id} host validation: unsupported version: {version} (admitted: {admitted_str})",
            2,
        )

    effective_run_label = run_label
    if mode_cfg and mode_cfg.get("appendToRunLabel"):
        effective_run_label = f"{run_label}-{mode_value}"
    return version, run_label, effective_run_label, mode_value, args


def _resolve_dispatch_artifacts(
    dispatch: dict[str, Any], ctx: dict[str, str]
) -> tuple[list[str], list[str]]:
    for req in dispatch.get("requiredFiles") or []:
        req_path = Path(_render_template(str(req["path"]), ctx))
        if not req_path.is_file():
            msg = _render_template(
                str(req.get("errorMessage", f"error: required artifact missing: {req_path}")),
                {**ctx, "path": str(req_path)},
            )
            raise DispatchError(msg, int(req.get("exitCode", 1)))

    resolved_plugins: list[str] = []
    for item in dispatch.get("plugins") or []:
        target = _render_template(str(item["target"]), ctx)
        if "globDir" in item:
            gdir = Path(_render_template(str(item["globDir"]), ctx))
            gpat = _render_template(str(item["globPattern"]), ctx)
            found = _find_first_file(gdir, gpat)
            if not found:
                msg = _render_template(
                    str(
                        item.get(
                            "errorMessage",
                            f"error: plugin jar not found under {gdir}/ matching {gpat}",
                        )
                    ),
                    ctx,
                )
                raise DispatchError(msg, 1)
            resolved_plugins.append(f"{found}:{target}")
        else:
            p = Path(_render_template(str(item["path"]), ctx))
            if item.get("required", False) and not p.is_file():
                msg = _render_template(
                    str(item.get("errorMessage", f"error: plugin jar not found at {p}")),
                    {**ctx, "path": str(p)},
                )
                raise DispatchError(msg, 1)
            resolved_plugins.append(f"{p}:{target}")

    resolved_aux_agents: list[str] = []
    for item in dispatch.get("auxAgents") or []:
        p = Path(_render_template(str(item["path"]), ctx))
        target = _render_template(str(item["target"]), ctx)
        if item.get("required", False) and not p.is_file():
            msg = _render_template(
                str(item.get("errorMessage", f"error: aux agent jar not found at {p}")),
                {**ctx, "path": str(p)},
            )
            raise DispatchError(msg, 1)
        resolved_aux_agents.append(f"{p}:{target}")
    return resolved_plugins, resolved_aux_agents


def _resolve_dispatch_fixture(
    dispatch: dict[str, Any],
    ctx: dict[str, str],
    version: str,
    reviewed_versions: set[str],
    env: dict[str, str],
    defaults: dict[str, str],
    preview_dir: Path,
) -> list[str]:
    fixture_cfg = dispatch.get("fixture") or {"mode": "none"}
    fixture_mode = str(fixture_cfg.get("mode", "none"))
    fixture_flag_args: list[str] = []
    if fixture_mode == "none":
        return fixture_flag_args
    flag_map = {
        "remote": "--fixture-remote",
        "host": "--fixture-host",
        "local": "--fixture-local",
    }
    if fixture_mode not in flag_map:
        raise DispatchError(f"error: invalid dispatch fixture mode: {fixture_mode}", 2)
    if "path" in fixture_cfg:
        f_src = _render_template(str(fixture_cfg["path"]), ctx)
        if fixture_cfg.get("required", False) and not Path(f_src).is_file():
            msg = _render_template(
                str(fixture_cfg.get("errorMessage", f"error: fixture not found at {f_src}")),
                {**ctx, "path": f_src},
            )
            raise DispatchError(msg, 1)
        if "corpusSha256" in fixture_cfg:
            f_sha = _fixture_corpus_sha256(preview_dir, str(fixture_cfg["corpusSha256"]))
        elif "shaEnvVar" in fixture_cfg:
            f_sha = _resolve_env(str(fixture_cfg["shaEnvVar"]), env, defaults)
        else:
            f_sha = ""
    elif "envVar" in fixture_cfg:
        env_var = _render_template(str(fixture_cfg["envVar"]), ctx)
        sha_var = _render_template(str(fixture_cfg.get("shaEnvVar", f"{env_var}_SHA256")), ctx)
        f_src = _resolve_env(env_var, env, defaults)
        f_sha = _resolve_env(sha_var, env, defaults)
        if not f_src:
            if fixture_cfg.get("fallbackToStandard", False):
                f_src, f_sha = _select_standard_fixture(version, reviewed_versions, env, defaults)
            else:
                desc = str(fixture_cfg.get("envDescription", env_var))
                raise DispatchError(
                    f"host validation: {desc} is required; copy .env.example to .env and set {env_var}",
                    2,
                )
        elif not f_sha:
            raise DispatchError(f"host validation: {env_var} set but {sha_var} missing", 2)
    else:
        f_src, f_sha = _select_standard_fixture(version, reviewed_versions, env, defaults)
    ctx["fixtureSrc"] = f_src
    ctx["fixtureSha256"] = f_sha
    fixture_flag_args.extend([flag_map[fixture_mode], f_src])
    if fixture_cfg.get("nameBeforeSha"):
        if fixture_cfg.get("name"):
            fixture_flag_args.extend(
                ["--fixture-name", _render_template(str(fixture_cfg["name"]), ctx)]
            )
        if f_sha:
            fixture_flag_args.extend(["--fixture-sha256", f_sha])
    else:
        if f_sha:
            fixture_flag_args.extend(["--fixture-sha256", f_sha])
        if fixture_cfg.get("name"):
            fixture_flag_args.extend(
                ["--fixture-name", _render_template(str(fixture_cfg["name"]), ctx)]
            )
    if fixture_cfg.get("requireUnchanged"):
        fixture_flag_args.append("--require-fixture-unchanged")
    return fixture_flag_args


def _assemble_dispatch_argv(
    task_id: str,
    dispatch: dict[str, Any],
    ctx: dict[str, str],
    version: str,
    effective_run_label: str,
    bundle_root: str,
    agent_path: str,
    resolved_aux_agents: list[str],
    resolved_plugins: list[str],
    fixture_flag_args: list[str],
    args: list[str],
    env: dict[str, str],
) -> list[str]:
    argv: list[str] = ["--name", _render_template(str(dispatch.get("runnerName", task_id)), ctx)]
    if dispatch.get("transportEnv"):
        argv.extend(["--transport", env.get("TURBOISM_HOST_VALIDATION_TRANSPORT") or "local"])
    argv.extend(["--version", version, "--run-label", effective_run_label])
    argv.extend(["--bundle-root", bundle_root, "--agent", agent_path])

    if dispatch.get("homeConfig"):
        argv.extend(["--home-config", _render_template(str(dispatch["homeConfig"]), ctx)])

    for item in dispatch.get("homeFiles") or []:
        hp = _render_template(str(item["path"]), ctx)
        ht = _render_template(str(item["target"]), ctx)
        if item.get("required", False) and not Path(hp).is_file():
            msg = _render_template(
                str(item.get("errorMessage", f"error: home file not found at {hp}")),
                {**ctx, "path": hp},
            )
            raise DispatchError(msg, 1)
        argv.extend(["--home-file", f"{hp}:{ht}"])

    for item in dispatch.get("homeDirs") or []:
        hd = _render_template(str(item["path"]), ctx)
        ht = _render_template(str(item["target"]), ctx)
        argv.extend(["--home-dir", f"{hd}:{ht}"])

    for item in dispatch.get("windowsEnv") or []:
        argv.extend(["--windows-env", _render_template(str(item), ctx)])

    for item in dispatch.get("linuxEnv") or []:
        argv.extend(["--linux-env", _render_template(str(item), ctx)])

    for aux in resolved_aux_agents:
        argv.extend(["--aux-agent", aux])

    for plug in resolved_plugins:
        argv.extend(["--plugin", plug])

    if dispatch.get("clientScript"):
        cs = dispatch["clientScript"]
        argv.extend(
            [
                "--client-script",
                f"{_render_template(str(cs['path']), ctx)}:{_render_template(str(cs['target']), ctx)}",
            ]
        )

    if dispatch.get("clientPython"):
        argv.extend(["--client-python", str(Path(sys.executable).resolve())])

    argv.extend(fixture_flag_args)

    if dispatch.get("focusEditorWindow"):
        argv.append("--focus-editor-window")

    for opt in dispatch.get("jvmOptions") or []:
        argv.extend(["--jvm-option", _render_template(str(opt), ctx)])

    for marker in dispatch.get("readyMarkers") or []:
        argv.extend(["--ready-marker", _render_template(str(marker), ctx)])

    if dispatch.get("remotePreCleanup"):
        argv.extend(
            ["--remote-pre-cleanup", _render_template(str(dispatch["remotePreCleanup"]), ctx)]
        )

    if dispatch.get("trigger"):
        argv.extend(["--trigger", _render_template(str(dispatch["trigger"]), ctx)])

    if dispatch.get("resultMarker"):
        argv.extend(["--result-marker", _render_template(str(dispatch["resultMarker"]), ctx)])

    if dispatch.get("resultFile"):
        argv.extend(["--result-file", _render_template(str(dispatch["resultFile"]), ctx)])

    for line in dispatch.get("resultPassLines") or []:
        argv.extend(["--result-pass-line", _render_template(str(line), ctx)])

    for line in dispatch.get("resultFailLines") or []:
        argv.extend(["--result-fail-line", _render_template(str(line), ctx)])

    if dispatch.get("requireAssertions"):
        argv.append("--require-assertions")

    for marker in dispatch.get("failureMarkers") or []:
        argv.extend(["--failure-marker", _render_template(str(marker), ctx)])

    for key, flag in (
        ("agentTimeout", "--agent-timeout"),
        ("readyTimeout", "--ready-timeout"),
        ("resultTimeout", "--result-timeout"),
        ("exitTimeout", "--exit-timeout"),
    ):
        if key in dispatch and dispatch[key] is not None:
            argv.extend([flag, str(dispatch[key])])

    if dispatch.get("localEvidenceDir"):
        argv.extend(
            ["--local-evidence-dir", _render_template(str(dispatch["localEvidenceDir"]), ctx)]
        )

    for extra in dispatch.get("extraArgs") or []:
        argv.append(_render_template(str(extra), ctx))
    argv.extend(args)
    return argv


def resolve_dispatch_argv(
    manifest: dict[str, Any],
    task_id: str,
    raw_args: list[str],
    *,
    repo_root: Path,
    worktree_id: str,
    preview_dir: Path,
    env: dict[str, str],
) -> list[str]:
    """Resolve dispatch argv."""
    tasks = manifest.get("tasks") or {}
    task = tasks.get(task_id)
    if not isinstance(task, dict):
        raise DispatchError(f"error: unknown host validation task: {task_id}", 2)
    dispatch = task.get("dispatch")
    if not isinstance(dispatch, dict):
        raise DispatchError(f"error: task '{task_id}' has no declarative dispatch config", 2)

    admitted_versions: list[str] = list(task.get("versions") or [])
    reviewed_versions: set[str] = {
        v for t in tasks.values() if isinstance(t, dict) for v in (t.get("versions") or [])
    }
    usage_file = str(dispatch.get("usageFile") or Path(str(task.get("command", task_id))).name)
    defaults = _load_fixture_defaults(preview_dir)
    version, run_label, effective_run_label, mode_value, args = _parse_dispatch_positionals(
        task_id, dispatch, admitted_versions, raw_args, usage_file, env, defaults
    )

    ctx: dict[str, str] = {
        "repoRoot": str(repo_root),
        "worktreeId": worktree_id,
        "version": version,
        "dottedVersion": _dotted_version(version),
        "runLabel": effective_run_label,
        "rawRunLabel": run_label,
        "mode": mode_value,
    }
    for ctx_key, spec in (dispatch.get("envDefaults") or {}).items():
        ctx[ctx_key] = env.get(str(spec["env"])) or str(spec.get("default", ""))
    for ctx_key, spec in (dispatch.get("versionVars") or {}).items():
        by_ver = spec.get("byVersion") or {}
        ctx[ctx_key] = str(by_ver.get(version, spec.get("default", "")))
    if dispatch.get("expectedCoreTuple"):
        ctx["expectedCoreTuple"] = _expected_core_tuple(version)
    if dispatch.get("coreAcquisitionMetadata"):
        profile, editor_sha, core_sha = _select_core_acquisition_metadata(repo_root, version)
        ctx["profile"] = profile
        ctx["editorJarSha256"] = editor_sha
        ctx["coreJarSha256"] = core_sha

    bundle_root = _render_template(str(dispatch["bundleRoot"]), ctx)
    ctx["bundleRoot"] = bundle_root
    agent_path = _render_template(
        str(dispatch.get("agent", "{bundleRoot}/turboism-agent.jar")), ctx
    )
    ctx["agent"] = agent_path

    resolved_plugins, resolved_aux_agents = _resolve_dispatch_artifacts(dispatch, ctx)
    fixture_flag_args = _resolve_dispatch_fixture(
        dispatch, ctx, version, reviewed_versions, env, defaults, preview_dir
    )
    return _assemble_dispatch_argv(
        task_id,
        dispatch,
        ctx,
        version,
        effective_run_label,
        bundle_root,
        agent_path,
        resolved_aux_agents,
        resolved_plugins,
        fixture_flag_args,
        args,
        env,
    )


def main(argv: list[str] | None = None) -> int:
    """CLI entry point for host_validation_dispatch.py."""
    parser = argparse.ArgumentParser(description="Resolve declarative host validation runner argv.")
    parser.add_argument("--manifest", required=True, type=Path)
    parser.add_argument("--repo-root", required=True, type=Path)
    parser.add_argument("--worktree-id", required=True)
    parser.add_argument("--preview-dir", required=True, type=Path)
    parser.add_argument("--task", required=True)
    parser.add_argument("args", nargs=argparse.REMAINDER)
    ns = parser.parse_args(argv)
    raw_args = list(ns.args)
    if raw_args and raw_args[0] == "--":
        raw_args = raw_args[1:]
    try:
        manifest = json.loads(ns.manifest.read_text(encoding="utf-8"))
        resolved = resolve_dispatch_argv(
            manifest,
            ns.task,
            raw_args,
            repo_root=ns.repo_root,
            worktree_id=ns.worktree_id,
            preview_dir=ns.preview_dir,
            env=dict(os.environ),
        )
    except DispatchError as exc:
        print(str(exc), file=sys.stderr)
        return exc.exit_code
    for token in resolved:
        sys.stdout.buffer.write(token.encode("utf-8") + b"\0")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
