"""Standardized JSON read/write operations for Turboism tooling."""

from __future__ import annotations

import json
import os
import secrets
from collections.abc import Callable
from pathlib import Path
from typing import Any

_CLOEXEC = getattr(os, "O_CLOEXEC", 0)
_DIRECTORY = getattr(os, "O_DIRECTORY", 0)


def read_json(
    path: Path | str,
    *,
    encoding: str = "utf-8",
    object_pairs_hook: Callable[[list[tuple[Any, Any]]], Any] | None = None,
) -> Any:
    """Read and parse a JSON file."""
    p = Path(path)
    text = p.read_text(encoding=encoding)
    if object_pairs_hook is not None:
        return json.loads(text, object_pairs_hook=object_pairs_hook)
    return json.loads(text)


def dump_json(
    data: Any,
    *,
    indent: int | None = 2,
    ensure_ascii: bool = False,
    sort_keys: bool = False,
    trailing_newline: bool = True,
) -> str:
    """Serialize data to a formatted (or compact when ``indent=None``) JSON string."""
    if indent is None:
        rendered = json.dumps(
            data,
            ensure_ascii=ensure_ascii,
            sort_keys=sort_keys,
            separators=(",", ":"),
        )
    else:
        rendered = json.dumps(
            data,
            indent=indent,
            ensure_ascii=ensure_ascii,
            sort_keys=sort_keys,
        )
    if trailing_newline and not rendered.endswith("\n"):
        rendered += "\n"
    return rendered


def write_json(
    path: Path | str,
    data: Any,
    *,
    indent: int | None = 2,
    ensure_ascii: bool = False,
    sort_keys: bool = False,
    trailing_newline: bool = True,
    encoding: str = "utf-8",
) -> None:
    """Write data as formatted JSON to a file."""
    p = Path(path)
    rendered = dump_json(
        data,
        indent=indent,
        ensure_ascii=ensure_ascii,
        sort_keys=sort_keys,
        trailing_newline=trailing_newline,
    )
    p.parent.mkdir(parents=True, exist_ok=True)
    p.write_text(rendered, encoding=encoding)


def atomic_write_json(
    path: Path | str,
    data: Any,
    *,
    indent: int | None = 2,
    ensure_ascii: bool = False,
    sort_keys: bool = False,
    trailing_newline: bool = True,
    encoding: str = "utf-8",
    mode: int = 0o600,
    fsync_dir: bool = True,
) -> None:
    """Atomically write formatted JSON via exclusive temp file, fsync, and os.replace."""
    target = Path(path)
    rendered = dump_json(
        data,
        indent=indent,
        ensure_ascii=ensure_ascii,
        sort_keys=sort_keys,
        trailing_newline=trailing_newline,
    )
    target.parent.mkdir(parents=True, exist_ok=True)
    temporary = target.with_name(f".{target.name}.{os.getpid()}.{secrets.token_hex(6)}.tmp")
    fd = os.open(
        str(temporary),
        os.O_WRONLY | os.O_CREAT | os.O_EXCL | _CLOEXEC,
        mode,
    )
    try:
        with os.fdopen(fd, "w", encoding=encoding) as stream:
            fd = -1
            stream.write(rendered)
            stream.flush()
            os.fsync(stream.fileno())
        os.replace(temporary, target)
        if fsync_dir and _DIRECTORY and os.name != "nt":
            directory_fd = os.open(str(target.parent), os.O_RDONLY | _DIRECTORY | _CLOEXEC)
            try:
                os.fsync(directory_fd)
            finally:
                os.close(directory_fd)
    finally:
        if fd >= 0:
            os.close(fd)
        try:
            temporary.unlink()
        except FileNotFoundError:
            pass
