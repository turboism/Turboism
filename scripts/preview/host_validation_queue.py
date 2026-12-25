"""Local-only durable validation queue. No host launch occurs at import time.

The public entry point is host_validation.py. Explicit roots/backends are library
injection points for isolated tests, not production CLI/environment overrides.

Thin entry point delegating to the modularized hvq package.
"""

from __future__ import annotations

import contextlib
import errno
import hashlib
import json
import multiprocessing
import os
from pathlib import Path  # noqa: F401  # Retained for test fixture appends and callers
import select
import shutil
import signal
import socket
import sqlite3
import stat
import subprocess
import sys
import tempfile
import time

# Platform primitives keep one import path, so this module loads on every supported host.
from hvq.hostos import HostOs

# Re-exported for callers and tests that inspect the available lock backends.
fcntl = HostOs.fcntl
pwd = HostOs.pwd

from hvq import (
    ACTIVE,
    ADMINISTRATIVE,
    ADMINISTRATIVE_STATE,
    BOOLEAN_FLAGS,
    CLAIM_SCAN_LIMIT,
    COMPOSITE_FLAGS,
    EXTERNAL_PSD_RSS_HOOK,
    FileLock,
    GLOBAL_RESOURCES,
    INPUT_FLAGS,
    KNOWN_RESOURCES,
    LINUX_ENV_NAME,
    LINUX_ENV_VALUE,
    MAX_SLOTS,
    NoHostSideEffects,
    PreparedStore,
    QUEUE_PROTOCOL,
    QueueBusy,
    QueueError,
    READ_ONLY_CONNECT_TIMEOUT_SECONDS,
    REVIEWED_PRE_LAUNCH_HOOKS,
    RUNNING,
    RunnerBackend,
    SCHEMA,
    Store,
    TERMINAL,
    VALUE_FLAGS,
    Worker,
    X11_SOCKET_DIR,
    XVFB_DISPLAYS,
    _READ_LOCK_MESSAGES,
    _READ_LOCK_RESULT_CODES,
    account_root,
    atomic_json,
    canonical_json,
    containment_failure_outcome,
    copy_verified,
    cubism_candidate,
    digest_json,
    display_in_use,
    durable_outcome,
    edit_protocol_client_dependency,
    external_sessions,
    file_digest,
    identity_alive,
    shell,
    interrupt_signals,
    is_retryable_read_error,
    mcp_client_dependency,
    memory_observer_dependency,
    private_directory,
    process_identity,
    read_only_connection,
    read_only_job,
    recover,
    require_external_psd_rss_protocol,
    retry_transient_lock,
    runtime_digest,
    scope_identity,
    snapshot_module,
    spawn_xvfb,
    storage_lock,
    supervised_attempt,
    task_owned_session,
    task_resources,
    terminate_process,
    terminate_xvfb,
    tree_inventory,
    validate_admission,
    verify_containment_membership,
    wake,
    worker_online,
    xvfb_available,
)

__all__ = [
    "ACTIVE",
    "ADMINISTRATIVE",
    "ADMINISTRATIVE_STATE",
    "BOOLEAN_FLAGS",
    "CLAIM_SCAN_LIMIT",
    "COMPOSITE_FLAGS",
    "EXTERNAL_PSD_RSS_HOOK",
    "FileLock",
    "GLOBAL_RESOURCES",
    "INPUT_FLAGS",
    "KNOWN_RESOURCES",
    "LINUX_ENV_NAME",
    "LINUX_ENV_VALUE",
    "MAX_SLOTS",
    "NoHostSideEffects",
    "PreparedStore",
    "QUEUE_PROTOCOL",
    "QueueBusy",
    "QueueError",
    "READ_ONLY_CONNECT_TIMEOUT_SECONDS",
    "REVIEWED_PRE_LAUNCH_HOOKS",
    "RUNNING",
    "RunnerBackend",
    "SCHEMA",
    "Store",
    "TERMINAL",
    "VALUE_FLAGS",
    "Worker",
    "X11_SOCKET_DIR",
    "XVFB_DISPLAYS",
    "_READ_LOCK_MESSAGES",
    "_READ_LOCK_RESULT_CODES",
    "account_root",
    "atomic_json",
    "canonical_json",
    "containment_failure_outcome",
    "contextlib",
    "copy_verified",
    "cubism_candidate",
    "digest_json",
    "display_in_use",
    "durable_outcome",
    "edit_protocol_client_dependency",
    "errno",
    "external_sessions",
    "fcntl",
    "file_digest",
    "hashlib",
    "identity_alive",
    "shell",
    "interrupt_signals",
    "is_retryable_read_error",
    "json",
    "mcp_client_dependency",
    "memory_observer_dependency",
    "multiprocessing",
    "os",
    "private_directory",
    "process_identity",
    "pwd",
    "read_only_connection",
    "read_only_job",
    "recover",
    "require_external_psd_rss_protocol",
    "retry_transient_lock",
    "runtime_digest",
    "scope_identity",
    "select",
    "shutil",
    "signal",
    "snapshot_module",
    "socket",
    "spawn_xvfb",
    "sqlite3",
    "stat",
    "storage_lock",
    "subprocess",
    "supervised_attempt",
    "sys",
    "task_owned_session",
    "task_resources",
    "tempfile",
    "terminate_process",
    "terminate_xvfb",
    "time",
    "tree_inventory",
    "validate_admission",
    "verify_containment_membership",
    "wake",
    "worker_online",
    "xvfb_available",
]
