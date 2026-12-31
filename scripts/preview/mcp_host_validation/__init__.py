"""Modular package for the task-local MCP host validation client."""

from __future__ import annotations

from collections.abc import Callable
from typing import Any

_FACADE: dict[str, Any] | None = None


def register_facade(namespace: dict[str, Any]) -> None:
    """Register the facade entrypoint namespace so test monkeypatches resolve across submodules."""
    global _FACADE
    _FACADE = namespace


def call_facade(name: str, fallback: Callable[..., Any], *args: Any, **kwargs: Any) -> Any:
    """Invoke a hook via the registered facade namespace if present, else the local implementation."""
    target = _FACADE.get(name) if _FACADE is not None else None
    if callable(target):
        return target(*args, **kwargs)
    return fallback(*args, **kwargs)
