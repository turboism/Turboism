"""Shared official BAT constants and digest helper for direct-NMT diagnostic hooks."""

from __future__ import annotations

import sys
from pathlib import Path

_SCRIPTS_DIR = str(Path(__file__).resolve().parents[1])
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from turboism_dev.hashing import sha256_bytes

OFFICIAL_BAT_SHA = "4da7e34e346280cdce02527fc7746cfd563d449033e018b7f3af1205e7b2ca5b"
ORIGINAL_PROXY_SHA = "c9b924644749a5e3fc8131443a8ff162278791a7e64e8dd8756625a5a9e2b9e4"
NMT_PROXY_SUFFIX = (
    b"\r\nrem T100 task-local NMT diagnostic; official BAT is unchanged\r\n"
    b"set MAXMEMORY=-XX:MaxRAMPercentage=100 -XX:NativeMemoryTracking=summary\r\n"
)

__all__ = ["NMT_PROXY_SUFFIX", "OFFICIAL_BAT_SHA", "ORIGINAL_PROXY_SHA", "sha256_bytes"]
