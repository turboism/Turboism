#!/usr/bin/env python3
"""Zero-dependency CLI for scaffolding, validating, and packaging Turboism Python plugins.

Compatibility facade re-exporting the decomposed internal ``_plugin_cli_*.py`` submodules so the
``turboism-plugin = "turboism.plugin_cli:main"`` entrypoint, direct script execution
(``python3 scripts/python_sdk_template/plugin_cli.py``), and all existing imports remain 100%
compatible.

Usage:
    turboism-plugin init [--dir <directory>] [options]
    turboism-plugin validate [directory-or-zip] [--json] [--strict-preflight]
    turboism-plugin package [directory] [--output <file.zip>] [--skip-vendor] [--no-sha256] [--strict-preflight]
"""

from __future__ import annotations

import importlib
import importlib.util
import sys
import types
from pathlib import Path
from typing import TYPE_CHECKING, Any

if TYPE_CHECKING:
    from ._plugin_cli_commands import main

__all__ = ("main",)

_SUBMODULES: tuple[str, ...] = (
    "_plugin_cli_contracts",
    "_plugin_cli_manifest_fields",
    "_plugin_cli_manifest",
    "_plugin_cli_ast_scan",
    "_plugin_cli_ast_audit",
    "_plugin_cli_validate",
    "_plugin_cli_package",
    "_plugin_cli_scaffold",
    "_plugin_cli_commands",
)


def _load_plugin_cli_submodules() -> dict[str, types.ModuleType]:
    """Load sibling ``_plugin_cli_*.py`` submodules in topological order.

    Supports normal package imports (``import turboism.plugin_cli``), standalone
    ``spec_from_file_location`` loading, and direct script invocation where ``__package__`` is empty.
    """
    here = Path(__file__).resolve().parent
    pkg_name = __package__
    if not pkg_name:
        pkg_name = f"{__name__}__pkg"
        if pkg_name not in sys.modules:
            synthetic_pkg = types.ModuleType(pkg_name)
            synthetic_pkg.__path__ = [str(here)]  # type: ignore[attr-defined]
            sys.modules[pkg_name] = synthetic_pkg

    loaded: dict[str, types.ModuleType] = {}
    for sub_name in _SUBMODULES:
        full_name = f"{pkg_name}.{sub_name}"
        mod = sys.modules.get(full_name)
        if mod is None and __package__:
            try:
                mod = importlib.import_module(f".{sub_name}", pkg_name)
            except ModuleNotFoundError:
                mod = None
        if mod is None:
            sub_path = here / f"{sub_name}.py"
            spec = importlib.util.spec_from_file_location(full_name, sub_path)
            if spec is None or spec.loader is None:
                raise ImportError(f"Unable to load plugin_cli submodule {sub_name} from {sub_path}")
            mod = importlib.util.module_from_spec(spec)
            sys.modules[full_name] = mod
            spec.loader.exec_module(mod)
        loaded[sub_name] = mod
    return loaded


_LOADED_SUBMODULES = _load_plugin_cli_submodules()

# Re-export every public and internal symbol defined in the decomposed submodules onto this facade.
_facade_globals: dict[str, Any] = globals()
for _sub_mod in _LOADED_SUBMODULES.values():
    for _attr_name, _attr_val in vars(_sub_mod).items():
        if _attr_name.startswith("__") and _attr_name.endswith("__"):
            continue
        if isinstance(_attr_val, types.ModuleType):
            continue
        _facade_globals[_attr_name] = _attr_val

_LOADED_SUBMODULES["_plugin_cli_contracts"]._bind_facade_globals(_facade_globals)

if __name__ == "__main__":
    raise SystemExit(main())
