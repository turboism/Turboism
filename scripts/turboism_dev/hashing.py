"""Standardized SHA-256 hashing helpers for Turboism tooling."""

from __future__ import annotations

import hashlib
import json
from pathlib import Path
from typing import Any

DEFAULT_CHUNK_SIZE = 1024 * 1024


def sha256_bytes(data: bytes | bytearray | memoryview) -> str:
    """Return the lowercase hexadecimal SHA-256 digest of a byte buffer."""
    return hashlib.sha256(data).hexdigest()


def sha256_text(text: str, *, encoding: str = "utf-8") -> str:
    """Return the lowercase hexadecimal SHA-256 digest of encoded text."""
    return sha256_bytes(text.encode(encoding))


def sha256_file_and_size(
    path: Path | str,
    *,
    chunk_size: int = DEFAULT_CHUNK_SIZE,
) -> tuple[str, int]:
    """Stream a file in fixed chunks and return ``(hex_digest, byte_size)``."""
    digest = hashlib.sha256()
    size = 0
    with Path(path).open("rb") as stream:
        for chunk in iter(lambda: stream.read(chunk_size), b""):
            digest.update(chunk)
            size += len(chunk)
    return digest.hexdigest(), size


def sha256_file(
    path: Path | str,
    *,
    chunk_size: int = DEFAULT_CHUNK_SIZE,
) -> str:
    """Return the lowercase hexadecimal SHA-256 digest of a file using streaming reads."""
    digest, _ = sha256_file_and_size(path, chunk_size=chunk_size)
    return digest


def sha256_json(value: Any) -> str:
    """Return the SHA-256 digest of canonically serialized JSON (UTF-8, sorted keys)."""
    encoded = json.dumps(
        value,
        ensure_ascii=False,
        sort_keys=True,
        separators=(",", ":"),
    ).encode("utf-8")
    return sha256_bytes(encoded)
