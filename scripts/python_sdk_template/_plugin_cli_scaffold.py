"""Starter Python plugin project scaffolding and template rendering for plugin_cli."""

from __future__ import annotations

import argparse
import json
from pathlib import Path
from typing import Any

from ._plugin_cli_contracts import (
    ALLOWED_ENV_UI,
    CANONICAL_FORMAT,
    CUBISM_SIDECAR_FILE,
    CUBISM_SIDECAR_FORMAT,
    MANIFEST_FILE,
    OFFICIAL_CATEGORIES,
    RE_CLASS_NAME,
    RE_MODULE_SEGMENT,
    RE_PLUGIN_ID,
    RESERVED_PLUGIN_IDS,
    REVIEWED_CUBISM_VERSIONS,
    _normalize_relative_path,
    _split_entry,
    is_valid_version_range,
    validate_pep440_specifier,
)
from ._plugin_cli_manifest import validate_cubism_sidecar_bytes


def _parse_bool(value: str) -> bool:
    lowered = value.strip().lower()
    if lowered in ("1", "true", "yes", "y"):
        return True
    if lowered in ("0", "false", "no", "n"):
        return False
    raise argparse.ArgumentTypeError(f"Expected boolean value (true/false), got: {value!r}")


def _prompt_value(label: str, default: str, non_interactive: bool) -> str:
    if non_interactive:
        return default
    try:
        entered = input(f"{label} [{default}]: ").strip()
    except EOFError:
        return default
    return entered or default


def _normalize_module_path(module_arg: str) -> str:
    cleaned = module_arg.strip().replace("\\", "/")
    if not cleaned.endswith(".py"):
        cleaned += ".py"
    norm = _normalize_relative_path(cleaned)
    if norm is None or not norm.endswith(".py"):
        raise ValueError(f"Invalid Python module path: {module_arg!r}")
    stem = norm[:-3]
    for seg in stem.split("/"):
        if not RE_MODULE_SEGMENT.fullmatch(seg):
            raise ValueError(f"Module path segment '{seg}' must be a valid Python identifier")
    return norm


def _render_starter_plugin(plugin_id: str, class_name: str, requires_cubism: bool) -> str:
    action_id = f"{plugin_id}.bump-angle" if requires_cubism else f"{plugin_id}.ping"
    action_label = "Bump Angle X (+5)" if requires_cubism else "Ping Plugin"
    if requires_cubism:
        return (
            '"""Starter full-lifecycle Turboism Python plugin."""\n'
            "\n"
            "from __future__ import annotations\n"
            "\n"
            "from typing import Any\n"
            "\n"
            "from turboism.action import Action\n"
            "from turboism.cubism.id import ParameterId\n"
            "from turboism.plugin import PluginContext\n"
            "\n"
            "\n"
            f"class {class_name}:\n"
            '    """Registers a sample action that nudges ParamAngleX on the active model."""\n'
            "\n"
            "    def __init__(self) -> None:\n"
            "        self.ctx: PluginContext | None = None\n"
            "        self.registration: Any = None\n"
            "\n"
            "    def init(self, ctx: PluginContext) -> None:\n"
            "        self.ctx = ctx\n"
            f'        ctx.logger().info("{class_name} initialized")\n'
            "\n"
            "    def enable(self) -> None:\n"
            "        if self.ctx is None:\n"
            "            return\n"
            "        ctx = self.ctx\n"
            "\n"
            "        def bump_angle(_action_context: Any) -> None:\n"
            "            model = ctx.cubism().model().active()\n"
            "            if model is None:\n"
            "                return\n"
            '            parameter = model.parameters().find_by_id(ParameterId("ParamAngleX"))\n'
            "            if parameter is not None:\n"
            "                parameter.set_value(parameter.get_value() + 5.0)\n"
            "\n"
            "        self.registration = ctx.actions().register(\n"
            f'            "{action_id}",\n'
            f'            Action.of("{action_id}", "{action_label}", bump_angle),\n'
            "        )\n"
            "\n"
            "    def disable(self) -> None:\n"
            "        if self.registration is not None:\n"
            "            self.registration.close()\n"
            "            self.registration = None\n"
            "\n"
            "    def shutdown(self) -> None:\n"
            "        self.disable()\n"
            "        self.ctx = None\n"
        )
    return (
        '"""Starter full-lifecycle Turboism Python plugin."""\n'
        "\n"
        "from __future__ import annotations\n"
        "\n"
        "from typing import Any\n"
        "\n"
        "from turboism.action import Action\n"
        "from turboism.plugin import PluginContext\n"
        "\n"
        "\n"
        f"class {class_name}:\n"
        '    """Registers a sample action without requiring a Cubism Editor session."""\n'
        "\n"
        "    def __init__(self) -> None:\n"
        "        self.ctx: PluginContext | None = None\n"
        "        self.registration: Any = None\n"
        "\n"
        "    def init(self, ctx: PluginContext) -> None:\n"
        "        self.ctx = ctx\n"
        f'        ctx.logger().info("{class_name} initialized")\n'
        "\n"
        "    def enable(self) -> None:\n"
        "        if self.ctx is None:\n"
        "            return\n"
        "        ctx = self.ctx\n"
        "\n"
        "        def handle_ping(_action_context: Any) -> None:\n"
        f'            ctx.logger().info("{class_name} action invoked")\n'
        "\n"
        "        self.registration = ctx.actions().register(\n"
        f'            "{action_id}",\n'
        f'            Action.of("{action_id}", "{action_label}", handle_ping),\n'
        "        )\n"
        "\n"
        "    def disable(self) -> None:\n"
        "        if self.registration is not None:\n"
        "            self.registration.close()\n"
        "            self.registration = None\n"
        "\n"
        "    def shutdown(self) -> None:\n"
        "        self.disable()\n"
        "        self.ctx = None\n"
    )


def _render_unit_test(
    module_rel: str, class_name: str, plugin_id: str, requires_cubism: bool
) -> str:
    module_import = module_rel[:-3].replace("/", ".")
    action_id = f"{plugin_id}.bump-angle" if requires_cubism else f"{plugin_id}.ping"
    return (
        '"""Unit tests for the starter Turboism Python plugin lifecycle."""\n'
        "\n"
        "from __future__ import annotations\n"
        "\n"
        "import unittest\n"
        "from typing import Any\n"
        "from unittest.mock import patch\n"
        "\n"
        f"from {module_import} import {class_name}\n"
        "\n"
        "\n"
        "class _FakeRegistration:\n"
        "    def __init__(self) -> None:\n"
        "        self.closed = False\n"
        "\n"
        "    def close(self) -> None:\n"
        "        self.closed = True\n"
        "\n"
        "\n"
        "class _FakeLogger:\n"
        "    def __init__(self) -> None:\n"
        "        self.messages: list[str] = []\n"
        "\n"
        "    def info(self, message: str) -> None:\n"
        "        self.messages.append(message)\n"
        "\n"
        "\n"
        "class _FakeActions:\n"
        "    def __init__(self) -> None:\n"
        "        self.registered: dict[str, Any] = {}\n"
        "        self.registration = _FakeRegistration()\n"
        "\n"
        "    def register(self, action_id: str, action: Any) -> _FakeRegistration:\n"
        "        self.registered[action_id] = action\n"
        "        return self.registration\n"
        "\n"
        "\n"
        "class _FakeContext:\n"
        "    def __init__(self) -> None:\n"
        "        self._logger = _FakeLogger()\n"
        "        self._actions = _FakeActions()\n"
        "\n"
        "    def logger(self) -> _FakeLogger:\n"
        "        return self._logger\n"
        "\n"
        "    def actions(self) -> _FakeActions:\n"
        "        return self._actions\n"
        "\n"
        "\n"
        f"class {class_name}Tests(unittest.TestCase):\n"
        '    """Verifies init, enable, disable, and shutdown lifecycle transitions."""\n'
        "\n"
        "    def test_lifecycle_registers_and_closes_action(self) -> None:\n"
        "        ctx = _FakeContext()\n"
        f"        plugin = {class_name}()\n"
        "        plugin.init(ctx)  # type: ignore[arg-type]\n"
        f'        self.assertIn("{class_name} initialized", ctx.logger().messages)\n'
        "\n"
        f'        with patch("{module_import}.Action.of", side_effect=lambda aid, label, fn: (aid, label, fn)):\n'
        "            plugin.enable()\n"
        "\n"
        f'        self.assertIn("{action_id}", ctx.actions().registered)\n'
        "        plugin.disable()\n"
        "        self.assertTrue(ctx.actions().registration.closed)\n"
        "        plugin.shutdown()\n"
        "        self.assertIsNone(plugin.ctx)\n"
        "\n"
        "\n"
        'if __name__ == "__main__":\n'
        "    unittest.main()\n"
    )


def _render_pyproject_toml(plugin_id: str, requires_python: str) -> str:
    return (
        "[tool.mypy]\n"
        'python_version = "3.10"\n'
        "warn_unused_ignores = true\n"
        "check_untyped_defs = true\n"
        "disallow_untyped_defs = false\n"
        'exclude = ["^vendor/", "^dist/", "^\\.venv/"]\n'
        f"# Turboism plugin: {plugin_id} (requires-python {requires_python})\n"
    )


def _render_pyrightconfig_json() -> str:
    return (
        json.dumps(
            {
                "venvPath": ".",
                "venv": ".venv",
                "pythonVersion": "3.10",
                "typeCheckingMode": "basic",
                "exclude": ["**/__pycache__", ".venv", "dist", "vendor"],
            },
            indent=2,
        )
        + "\n"
    )


def _parse_version_csv(raw: str) -> list[str]:
    parts = [item.strip() for item in raw.split(",")]
    if not raw.strip() or any(not part for part in parts):
        raise ValueError(f"Expected comma-separated Cubism versions, got: {raw!r}")
    return parts


def init_project(
    target_dir: Path,
    *,
    plugin_id: str,
    name: str,
    description: str,
    module_path: str,
    class_name: str,
    author: str,
    license_name: str,
    requires_cubism: bool,
    ui: str,
    requires_python: str,
    vendor_dir: str,
    turboism_api: str,
    category: str,
    cubism_versions: list[str] | None = None,
    full_feature_versions: list[str] | None = None,
) -> Path:
    """Create or update a Turboism Python plugin project in ``target_dir``."""
    if not RE_PLUGIN_ID.fullmatch(plugin_id) or len(plugin_id) > 128:
        raise ValueError(
            f"Invalid plugin id '{plugin_id}': expected reverse-domain lowercase identifier"
        )
    if plugin_id in RESERVED_PLUGIN_IDS:
        raise ValueError(f"Plugin id '{plugin_id}' is reserved")
    if not name.strip() or len(name) > 120:
        raise ValueError("Plugin name must be 1-120 characters")
    if not RE_CLASS_NAME.fullmatch(class_name):
        raise ValueError(f"Invalid Python class name: {class_name!r}")
    norm_module = _normalize_module_path(module_path)
    py_err = validate_pep440_specifier(requires_python)
    if py_err is not None:
        raise ValueError(py_err)
    norm_vendor = _normalize_relative_path(vendor_dir)
    if norm_vendor is None:
        raise ValueError(f"Invalid vendorDir: {vendor_dir!r}")
    if not is_valid_version_range(turboism_api):
        raise ValueError(f"Invalid turboismApi range: {turboism_api!r}")
    if ui not in ALLOWED_ENV_UI:
        raise ValueError(
            f"Invalid environment.ui: {ui!r} (expected one of {sorted(ALLOWED_ENV_UI)})"
        )
    if category not in OFFICIAL_CATEGORIES:
        raise ValueError(
            f"Invalid category: {category!r} (expected one of {sorted(OFFICIAL_CATEGORIES)})"
        )
    if full_feature_versions is not None and not requires_cubism and cubism_versions is None:
        raise ValueError("--full-feature-versions requires --requires-cubism or --cubism-versions")

    sidecar_bytes: bytes | None = None
    if requires_cubism or cubism_versions is not None:
        supported_versions = (
            list(cubism_versions) if cubism_versions is not None else list(REVIEWED_CUBISM_VERSIONS)
        )
        sidecar_payload: dict[str, Any] = {
            "format": CUBISM_SIDECAR_FORMAT,
            "plugin": plugin_id,
            "supportedVersions": supported_versions,
        }
        if full_feature_versions is not None:
            sidecar_payload["fullFeatureVersions"] = list(full_feature_versions)
        sidecar_bytes = (json.dumps(sidecar_payload, indent=2) + "\n").encode("utf-8")
        sidecar_issues = validate_cubism_sidecar_bytes(sidecar_bytes, plugin_id)
        if sidecar_issues:
            formatted = "; ".join(f"[{i.code}] {i.message}" for i in sidecar_issues)
            raise ValueError(f"Invalid {CUBISM_SIDECAR_FILE} configuration: {formatted}")

    target_dir.mkdir(parents=True, exist_ok=True)
    manifest_path = target_dir / MANIFEST_FILE
    previous_entry_file: str | None = None
    if manifest_path.is_file():
        try:
            existing = json.loads(manifest_path.read_text(encoding="utf-8"))
            if isinstance(existing, dict) and isinstance(existing.get("entry"), str):
                split = _split_entry(existing["entry"])
                if split is not None:
                    previous_entry_file = _normalize_relative_path(split[0])
        except Exception:
            previous_entry_file = None

    permissions = [
        {
            "id": "turboism.action.register",
            "scope": "application",
            "reason": "Register starter plugin action.",
        }
    ]
    if requires_cubism:
        permissions = [
            {
                "id": "turboism.cubism.model.read",
                "scope": "application",
                "reason": "Inspect the active Cubism model.",
            },
            {
                "id": "turboism.cubism.model.write",
                "scope": "application",
                "reason": "Update parameter values on the active Cubism model.",
            },
            {
                "id": "turboism.cubism.parameter.read",
                "scope": "application",
                "reason": "Read parameter values before updating.",
            },
            *permissions,
        ]

    manifest = {
        "format": CANONICAL_FORMAT,
        "schemaVersion": 3,
        "id": plugin_id,
        "name": name,
        "version": "0.1.0",
        "description": description,
        "language": "py",
        "entry": f"{norm_module}:{class_name}",
        "turboismApi": turboism_api,
        "authors": [{"name": author}],
        "license": license_name,
        "category": category,
        "tags": ["python"],
        "permissions": permissions,
        "environment": {
            "requiresCubism": requires_cubism,
            "ui": ui,
        },
        "lifecycle": {
            "hotReload": True,
        },
        "python": {
            "requiresPython": requires_python,
            "vendorDir": norm_vendor,
        },
    }
    manifest_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    if sidecar_bytes is not None:
        (target_dir / CUBISM_SIDECAR_FILE).write_bytes(sidecar_bytes)

    entry_target = target_dir / norm_module
    entry_target.parent.mkdir(parents=True, exist_ok=True)
    if previous_entry_file and previous_entry_file != norm_module:
        old_path = target_dir / previous_entry_file
        if old_path.is_file():
            old_path.unlink()
    entry_target.write_text(
        _render_starter_plugin(plugin_id, class_name, requires_cubism), encoding="utf-8"
    )

    tests_dir = target_dir / "tests"
    tests_dir.mkdir(parents=True, exist_ok=True)
    (tests_dir / "test_plugin.py").write_text(
        _render_unit_test(norm_module, class_name, plugin_id, requires_cubism),
        encoding="utf-8",
    )

    vendor_path = target_dir / norm_vendor
    vendor_path.mkdir(parents=True, exist_ok=True)

    req_path = target_dir / "requirements.txt"
    if not req_path.exists():
        req_path.write_text(
            "# Pure-Python dependencies vendored into vendor/ by `turboism-plugin package`.\n",
            encoding="utf-8",
        )

    pyproject_path = target_dir / "pyproject.toml"
    if not pyproject_path.exists():
        pyproject_path.write_text(
            _render_pyproject_toml(plugin_id, requires_python), encoding="utf-8"
        )

    pyright_path = target_dir / "pyrightconfig.json"
    if not pyright_path.exists():
        pyright_path.write_text(_render_pyrightconfig_json(), encoding="utf-8")

    return target_dir
