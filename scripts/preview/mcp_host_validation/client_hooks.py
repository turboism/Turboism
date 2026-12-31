"""Facade-dispatched hooks so test monkeypatches on mcp-host-validation-client.py propagate to submodules."""

from __future__ import annotations

import importlib
from typing import Any

from mcp_host_validation import call_facade


def await_connection(*args: Any, **kwargs: Any) -> Any:
    """Dispatch await_connection through the registered facade module when present."""
    default = importlib.import_module("mcp_host_validation.transport").await_connection
    return call_facade("await_connection", default, *args, **kwargs)


def await_fresh_open_report(*args: Any, **kwargs: Any) -> Any:
    """Dispatch await_fresh_open_report through the registered facade module when present."""
    default = importlib.import_module("mcp_host_validation.persistence").await_fresh_open_report
    return call_facade("await_fresh_open_report", default, *args, **kwargs)


def collect_pages(*args: Any, **kwargs: Any) -> Any:
    """Dispatch collect_pages through the registered facade module when present."""
    default = importlib.import_module("mcp_host_validation.transport").collect_pages
    return call_facade("collect_pages", default, *args, **kwargs)


def history_guard_arguments(*args: Any, **kwargs: Any) -> Any:
    """Dispatch history_guard_arguments through the registered facade module when present."""
    default = importlib.import_module(
        "mcp_host_validation.inventory_and_capability"
    ).history_guard_arguments
    return call_facade("history_guard_arguments", default, *args, **kwargs)


def history_snapshot(*args: Any, **kwargs: Any) -> Any:
    """Dispatch history_snapshot through the registered facade module when present."""
    default = importlib.import_module(
        "mcp_host_validation.inventory_and_capability"
    ).history_snapshot
    return call_facade("history_snapshot", default, *args, **kwargs)


def ordinary_edit(*args: Any, **kwargs: Any) -> Any:
    """Dispatch ordinary_edit through the registered facade module when present."""
    default = importlib.import_module("mcp_host_validation.stored_and_poses").ordinary_edit
    return call_facade("ordinary_edit", default, *args, **kwargs)


def ordinary_poses(*args: Any, **kwargs: Any) -> Any:
    """Dispatch ordinary_poses through the registered facade module when present."""
    default = importlib.import_module("mcp_host_validation.stored_and_poses").ordinary_poses
    return call_facade("ordinary_poses", default, *args, **kwargs)


def read_stored_object(*args: Any, **kwargs: Any) -> Any:
    """Dispatch read_stored_object through the registered facade module when present."""
    default = importlib.import_module("mcp_host_validation.stored_and_poses").read_stored_object
    return call_facade("read_stored_object", default, *args, **kwargs)


def resource_json(*args: Any, **kwargs: Any) -> Any:
    """Dispatch resource_json through the registered facade module when present."""
    default = importlib.import_module("mcp_host_validation.transport").resource_json
    return call_facade("resource_json", default, *args, **kwargs)


def select_head_candidates(*args: Any, **kwargs: Any) -> Any:
    """Dispatch select_head_candidates through the registered facade module when present."""
    default = importlib.import_module(
        "mcp_host_validation.inventory_and_capability"
    ).select_head_candidates
    return call_facade("select_head_candidates", default, *args, **kwargs)


def summarize_head_candidate(*args: Any, **kwargs: Any) -> Any:
    """Dispatch summarize_head_candidate through the registered facade module when present."""
    default = importlib.import_module(
        "mcp_host_validation.inventory_and_capability"
    ).summarize_head_candidate
    return call_facade("summarize_head_candidate", default, *args, **kwargs)


def texture_snapshot(*args: Any, **kwargs: Any) -> Any:
    """Dispatch texture_snapshot through the registered facade module when present."""
    default = importlib.import_module("mcp_host_validation.textures_and_params").texture_snapshot
    return call_facade("texture_snapshot", default, *args, **kwargs)


def tool_call(*args: Any, **kwargs: Any) -> Any:
    """Dispatch tool_call through the registered facade module when present."""
    default = importlib.import_module("mcp_host_validation.transport").tool_call
    return call_facade("tool_call", default, *args, **kwargs)


def tool_result(*args: Any, **kwargs: Any) -> Any:
    """Dispatch tool_result through the registered facade module when present."""
    default = importlib.import_module("mcp_host_validation.transport").tool_result
    return call_facade("tool_result", default, *args, **kwargs)


def validate_native_geometry_persistence(*args: Any, **kwargs: Any) -> Any:
    """Dispatch validate_native_geometry_persistence through the registered facade module when present."""
    default = importlib.import_module(
        "mcp_host_validation.geometry_validation"
    ).validate_native_geometry_persistence
    return call_facade("validate_native_geometry_persistence", default, *args, **kwargs)


def validate_native_geometry_rollback(*args: Any, **kwargs: Any) -> Any:
    """Dispatch validate_native_geometry_rollback through the registered facade module when present."""
    default = importlib.import_module(
        "mcp_host_validation.geometry_validation"
    ).validate_native_geometry_rollback
    return call_facade("validate_native_geometry_rollback", default, *args, **kwargs)


def validate_native_observer(*args: Any, **kwargs: Any) -> Any:
    """Dispatch validate_native_observer through the registered facade module when present."""
    default = importlib.import_module("mcp_host_validation.native_proxies").validate_native_observer
    return call_facade("validate_native_observer", default, *args, **kwargs)


def validate_ordinary_pose_capture(*args: Any, **kwargs: Any) -> Any:
    """Dispatch validate_ordinary_pose_capture through the registered facade module when present."""
    default = importlib.import_module(
        "mcp_host_validation.stored_and_poses"
    ).validate_ordinary_pose_capture
    return call_facade("validate_ordinary_pose_capture", default, *args, **kwargs)


def validate_stored_authoring(*args: Any, **kwargs: Any) -> Any:
    """Dispatch validate_stored_authoring through the registered facade module when present."""
    default = importlib.import_module(
        "mcp_host_validation.stored_and_poses"
    ).validate_stored_authoring
    return call_facade("validate_stored_authoring", default, *args, **kwargs)


def validation_file_dispatch(*args: Any, **kwargs: Any) -> Any:
    """Dispatch validation_file_dispatch through the registered facade module when present."""
    default = importlib.import_module("mcp_host_validation.persistence").validation_file_dispatch
    return call_facade("validation_file_dispatch", default, *args, **kwargs)


def validation_grant(*args: Any, **kwargs: Any) -> Any:
    """Dispatch validation_grant through the registered facade module when present."""
    default = importlib.import_module("mcp_host_validation.persistence").validation_grant
    return call_facade("validation_grant", default, *args, **kwargs)


def validation_open_from_empty(*args: Any, **kwargs: Any) -> Any:
    """Dispatch validation_open_from_empty through the registered facade module when present."""
    default = importlib.import_module("mcp_host_validation.persistence").validation_open_from_empty
    return call_facade("validation_open_from_empty", default, *args, **kwargs)
