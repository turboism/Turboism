"""Java .properties parsing, deterministic JAR rewriting, and staging I/O helpers."""

from __future__ import annotations

import io
import json
import os
import shutil
import zipfile
from pathlib import Path

DESCRIPTOR_ENTRY = "META-INF/turboism/plugin.json"

CONTAMINATED_PREFIXES = (
    "meta-inf/versions/",
    "dev/turboism/core/",
    "dev/turboism/hook/",
    "dev/turboism/mapping/",
    "dev/turboism/adapter/",
    "dev/turboism/permissions/",
    "dev/turboism/diagnostics/",
    "dev/turboism/bootstrap/",
    "dev/turboism/ui/",
    "dev/turboism/internal/",
    "dev/turboism/sdk/",
    "dev/turboism/test/",
    "dev/turboism/testframework/",
    "testframework/",
    "com/live2d/",
    "native/",
    "natives/",
    "host/",
    "cubism/",
    "live2d/",
)
CONTAMINATED_SUFFIXES = (
    ".jar",
    ".dll",
    ".so",
    ".dylib",
    ".exe",
    ".msi",
    ".dmg",
    ".pkg",
    ".app",
    ".deb",
    ".rpm",
)
ALLOWED_CORE_IO_PREFIXES = (
    "dev/turboism/core/io/",
    "dev/turboism/core/archive/",
)
FORBIDDEN_CORE_IO_PREFIXES = ("dev/turboism/core/io/png/",)
INSTALLER_NAMES = ("install", "installer", "setup")
INSTALLER_SCRIPT_SUFFIXES = frozenset({".sh", ".bat", ".cmd", ".ps1"})


def _is_shared_core_io_entry(lower: str) -> bool:
    if lower.startswith(FORBIDDEN_CORE_IO_PREFIXES):
        return False
    return lower.startswith(ALLOWED_CORE_IO_PREFIXES)


def is_contaminated_entry(name: str) -> bool:
    """Reject JAR entry names prohibited by runtime PluginPathPolicy."""
    lower = name.lower()
    if lower.endswith(CONTAMINATED_SUFFIXES):
        return True
    if lower.startswith(CONTAMINATED_PREFIXES) and not _is_shared_core_io_entry(lower):
        return True
    if lower.startswith("dev/turboism/") and "/internal/" in lower:
        return True
    if (
        lower == "meta-inf/turboism/plugin.json" or lower.endswith("/meta-inf/turboism/plugin.json")
    ) and lower != "meta-inf/turboism/plugin.json":
        return True
    base = lower.removeprefix("scripts/")
    if base in INSTALLER_NAMES or any(base.startswith(prefix + ".") for prefix in INSTALLER_NAMES):
        dot = base.find(".")
        return dot < 0 or base[dot:] in INSTALLER_SCRIPT_SUFFIXES
    return False


def _logical_lines(text: str):
    """Yield Java .properties logical lines, joining continuations.

    Natural lines end at \n or \r only (form feed stays inside the line),
    matching java.util.Properties.LineReader. A natural line ending in an odd
    number of backslashes continues: the final backslash is dropped and the
    next natural line's leading whitespace is skipped before joining.
    """
    current = None
    for raw in text.replace("\r\n", "\n").replace("\r", "\n").split("\n"):
        line = raw
        if current is None:
            line = line.lstrip()
            if not line or line[0] in "#!":
                continue
            current = line
        else:
            current += line.lstrip()
        trailing = 0
        for ch in reversed(current):
            if ch != "\\":
                break
            trailing += 1
        if trailing % 2 == 1:
            current = current[:-1]
            continue
        yield current
        current = None
    if current is not None:
        yield current


def _convert_escapes(segment: str) -> str:
    """Resolve \\t \\n \\r \\f \\\\ \\uXXXX and non-valid escapes."""
    out = []
    i = 0
    while i < len(segment):
        ch = segment[i]
        if ch != "\\":
            out.append(ch)
            i += 1
            continue
        if i + 1 >= len(segment):
            out.append("\\")
            i += 1
            continue
        nxt = segment[i + 1]
        if nxt == "t":
            out.append("\t")
        elif nxt == "n":
            out.append("\n")
        elif nxt == "r":
            out.append("\r")
        elif nxt == "f":
            out.append("\f")
        elif nxt == "u":
            hex_part = segment[i + 2 : i + 6]
            if len(hex_part) != 4 or not all(c in "0123456789abcdefABCDEF" for c in hex_part):
                raise ValueError("malformed \\u escape")
            out.append(chr(int(hex_part, 16)))
            i += 6
            continue
        else:
            out.append(nxt)
        i += 2
    return "".join(out)


def parse_java_properties(text: str) -> dict:
    """Parse a Java .properties document into an ordered key/value dict."""
    result = {}
    for line in _logical_lines(text):
        key_len = 0
        value_start = len(line)
        has_sep = False
        escaped = False
        while key_len < len(line):
            ch = line[key_len]
            if ch in " \t\f" and not escaped:
                value_start = key_len + 1
                break
            if ch in "=:" and not escaped:
                value_start = key_len + 1
                has_sep = True
                break
            escaped = ch == "\\" and not escaped
            key_len += 1
        while value_start < len(line):
            ch = line[value_start]
            if ch not in " \t\f":
                if not has_sep and ch in "=:":
                    has_sep = True
                else:
                    break
            value_start += 1
        key = _convert_escapes(line[:key_len])
        value = _convert_escapes(line[value_start:])
        result[key] = value
    return result


def rewrite_jar_version(jar_bytes: bytes, new_descriptor_bytes: bytes) -> bytes:
    """Return a deterministic copy of jar_bytes with META-INF/turboism/plugin.json replaced."""
    out = io.BytesIO()
    with zipfile.ZipFile(io.BytesIO(jar_bytes), "r") as source:
        infos = source.infolist()
        with zipfile.ZipFile(out, "w") as target:
            for info in infos:
                data = (
                    new_descriptor_bytes
                    if info.filename == DESCRIPTOR_ENTRY
                    else source.read(info.filename)
                )
                cloned = zipfile.ZipInfo(filename=info.filename, date_time=info.date_time)
                cloned.compress_type = info.compress_type
                cloned.create_system = info.create_system
                cloned.create_version = info.create_version
                cloned.extract_version = info.extract_version
                cloned.flag_bits = info.flag_bits
                cloned.external_attr = info.external_attr
                cloned.internal_attr = info.internal_attr
                cloned.extra = info.extra
                cloned.comment = info.comment
                target.writestr(cloned, data)
    return out.getvalue()


def canonical_json(value: dict) -> bytes:
    """Handle canonical json for value."""
    return json.dumps(value, ensure_ascii=False, separators=(",", ":"), sort_keys=True).encode(
        "utf-8"
    )


def build_sidecar(revision: str, prepared: list) -> dict:
    """Build sidecar."""
    artifacts = []
    for item in prepared:
        entry = item["entry"]
        descriptor = item["descriptor"]
        module = item["module"]
        artifacts.append(
            {
                "project": entry["project"],
                "module": module,
                "asset": f"{module}-{descriptor['version']}.jar",
                "sha256": item["jar_sha256"],
                "size": item["size"],
                "descriptorSha256": item["descriptor_sha256"],
                "policy": {
                    "channel": entry["channel"],
                    "cubismVersions": entry["cubismVersions"],
                    "repository": entry["repository"],
                    "support": entry["support"],
                },
                "descriptor": {
                    "id": descriptor["id"],
                    "version": descriptor["version"],
                    "name": descriptor["name"],
                    "description": descriptor["description"],
                    "author": descriptor["author"],
                    "license": descriptor["license"],
                    "category": descriptor["category"],
                    "tags": descriptor["tags"],
                    "turboismApi": descriptor["turboismApi"],
                    "environment": descriptor["environment"],
                    "dependencies": descriptor["dependencies"],
                    "permissions": descriptor["permissions"],
                    "publishedEvents": descriptor["eventExports"],
                    "subscribedEvents": descriptor["eventImports"],
                    "embeddedContracts": descriptor["eventContracts"],
                    "lifecycle": {"hotReload": bool(descriptor.get("hotReload", False))},
                },
                "localizations": {
                    locale: {
                        "name": entry["plugin.name"],
                        "description": entry["plugin.description"],
                    }
                    for locale, entry in item["localizations"].items()
                },
            }
        )
    return {
        "format": "turboism.market-release",
        "schemaVersion": 1,
        "source": {"revision": revision},
        "artifacts": artifacts,
    }


def commit_directory(temporary: Path, output: Path) -> None:
    """Atomically replace ``output`` with the fully staged ``temporary``."""
    output.parent.mkdir(parents=True, exist_ok=True)
    backup = output.with_name(output.name + ".old")
    if backup.exists():
        shutil.rmtree(backup)
    if output.exists():
        os.replace(output, backup)
    try:
        os.replace(temporary, output)
    except BaseException:
        if backup.exists() and not output.exists():
            os.replace(backup, output)
        raise
    if backup.exists():
        shutil.rmtree(backup)
