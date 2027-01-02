"""Shared official BAT constants and digest helper for direct-NMT diagnostic hooks."""

from __future__ import annotations

import sys
from pathlib import Path

_SCRIPTS_DIR = next(
    (parent for parent in Path(__file__).resolve().parents if (parent / "turboism_dev").is_dir()),
    None,
)
if _SCRIPTS_DIR is not None and str(_SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(_SCRIPTS_DIR))

try:
    from turboism_dev.hashing import sha256_bytes
except ModuleNotFoundError:  # pragma: no cover - flat task directory staging
    import hashlib as _hashlib

    def _standalone_sha256(raw: bytes) -> str:
        return _hashlib.sha256(raw).hexdigest()

    sha256_bytes = _standalone_sha256  # type: ignore[assignment]

OFFICIAL_BAT_SHA = "4da7e34e346280cdce02527fc7746cfd563d449033e018b7f3af1205e7b2ca5b"
ORIGINAL_PROXY_SHA = "c9b924644749a5e3fc8131443a8ff162278791a7e64e8dd8756625a5a9e2b9e4"
NMT_PROXY_SUFFIX = (
    b"\r\nrem T100 task-local NMT diagnostic; official BAT is unchanged\r\n"
    b"set MAXMEMORY=-XX:MaxRAMPercentage=100 -XX:NativeMemoryTracking=summary\r\n"
)
