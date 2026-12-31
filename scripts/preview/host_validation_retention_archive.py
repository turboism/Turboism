"""Archive creation, manifest walking, and fd-relative removal for retention GC."""

from __future__ import annotations

import contextlib
import os
import re
import shutil
import stat
import tarfile
from collections.abc import Callable, Iterator
from pathlib import Path
from typing import Any

import host_validation_queue as queue
from host_validation_evidence import checked_path
from hvq.common import read_json as _read_json


def read_json(path: Path) -> Any:
    """Read json."""
    checked_path(path)
    if path.stat().st_uid != os.getuid() or not path.is_file():
        raise queue.QueueError(f"unsafe metadata: {path}")
    return _read_json(path)


def walk_manifest(path: Path, *, links: bool = True) -> dict[str, list[Any]]:
    """lstat only: never follow Wine links; disallow mount crossings/special files."""
    checked_path(path)
    # st_dev alone misses bind mounts of the same filesystem. Only Linux publishes that table, so
    # a host without it relies on the device and identity checks below.
    mountinfo = Path("/proc/self/mountinfo")
    if mountinfo.is_file():
        for line in mountinfo.read_text().splitlines():
            raw = line.split()[4]
            mount = Path(re.sub(r"\\([0-7]{3})", lambda match: chr(int(match[1], 8)), raw))
            if path == mount or path in mount.parents:
                raise queue.QueueError("artifact contains a mount boundary")
    base_device = path.stat().st_dev
    entries: dict[str, list[Any]] = {}
    stack = [(path, ".")]
    while stack:
        current, relative = stack.pop()
        info = current.lstat()
        if info.st_dev != base_device:
            raise queue.QueueError("artifact crosses a filesystem boundary")
        kind = stat.S_IFMT(info.st_mode)
        if kind not in (stat.S_IFDIR, stat.S_IFREG, stat.S_IFLNK) or (
            kind == stat.S_IFLNK and not links
        ):
            raise queue.QueueError(f"unsupported artifact entry: {current}")
        entries[relative] = [
            kind,
            info.st_dev,
            info.st_ino,
            info.st_size,
            info.st_mtime_ns,
            info.st_ctime_ns,
            os.readlink(current) if kind == stat.S_IFLNK else "",
        ]
        if kind == stat.S_IFDIR:
            # Recheck directory identity across listing; immutable task ownership is
            # separately required, and deletion reopens every component by fd.
            for child in sorted(current.iterdir(), reverse=True):
                stack.append(
                    (child, child.name if relative == "." else relative + "/" + child.name)
                )
            after = current.lstat()
            if (info.st_dev, info.st_ino, info.st_mtime_ns, info.st_ctime_ns) != (
                after.st_dev,
                after.st_ino,
                after.st_mtime_ns,
                after.st_ctime_ns,
            ):
                raise queue.QueueError("artifact changed while enumerating")
    return entries


@contextlib.contextmanager
def parent_fd(path: Path) -> Iterator[tuple[int, str]]:
    """Handle parent fd for path."""
    checked_path(path)
    fd = os.open("/", os.O_RDONLY | os.O_DIRECTORY)
    try:
        for part in path.parts[1:-1]:
            child = os.open(part, os.O_RDONLY | os.O_DIRECTORY | os.O_NOFOLLOW, dir_fd=fd)
            os.close(fd)
            fd = child
        yield fd, path.name
    finally:
        os.close(fd)


def remove_manifest(path: Path, manifest: dict[str, list[Any]]) -> None:
    """fd-relative removal, never shutil traversal through an ancestor or Wine link."""

    def remove(fd: int, name: str, relative: str):
        """Handle remove for fd, name, relative."""
        expected = manifest[relative]
        info = os.stat(name, dir_fd=fd, follow_symlinks=False)
        current = [
            stat.S_IFMT(info.st_mode),
            info.st_dev,
            info.st_ino,
            info.st_size,
            info.st_mtime_ns,
            info.st_ctime_ns,
        ]
        if current != expected[:6]:
            raise queue.QueueError("artifact changed before removal")
        if stat.S_ISDIR(info.st_mode):
            child = os.open(name, os.O_RDONLY | os.O_DIRECTORY | os.O_NOFOLLOW, dir_fd=fd)
            try:
                bound = os.fstat(child)
                if (bound.st_dev, bound.st_ino) != (info.st_dev, info.st_ino):
                    raise queue.QueueError("directory replaced while opening")
                for item in sorted(os.listdir(child)):
                    key = item if relative == "." else relative + "/" + item
                    if key not in manifest:
                        raise queue.QueueError("unexpected artifact entry")
                    remove(child, item, key)
                if os.listdir(child):
                    raise queue.QueueError("artifact received late entries")
                again = os.stat(name, dir_fd=fd, follow_symlinks=False)
                if (again.st_dev, again.st_ino) != (bound.st_dev, bound.st_ino):
                    raise queue.QueueError("directory moved during removal")
                os.rmdir(name, dir_fd=fd)
            finally:
                os.close(child)
        else:
            os.unlink(name, dir_fd=fd)

    with parent_fd(path) as (fd, name):
        remove(fd, name, ".")
        os.fsync(fd)


def _tar_files(
    paths: list[Path],
    base: Path,
    archive: Path,
    *,
    logs: bool,
    preserve_runtime_logs: bool = False,
    core_result: str | None = None,
    omitted: dict[str, str] | None = None,
) -> None:
    with tarfile.open(archive, "w:gz", dereference=False) as tar:
        for path in paths:
            manifest = walk_manifest(path, links=False)
            for relative, expected in sorted(manifest.items()):
                source = path if relative == "." else path / relative
                if expected[0] != stat.S_IFREG:
                    continue
                name = source.relative_to(base).as_posix()
                if omitted and name in omitted:
                    continue
                # File suffix is not semantics: a state/result.log can be core proof.
                # Marker-only runs need their runtime logs retained as original evidence.
                is_log = (
                    name.startswith("turboism-home/logs/")
                    and name != core_result
                    and not preserve_runtime_logs
                )
                if logs != is_log:
                    continue
                with parent_fd(source) as (fd, leaf):
                    handle = os.open(leaf, os.O_RDONLY | os.O_NOFOLLOW, dir_fd=fd)
                    with os.fdopen(handle, "rb") as stream:
                        info = os.fstat(stream.fileno())
                        if [
                            stat.S_IFMT(info.st_mode),
                            info.st_dev,
                            info.st_ino,
                            info.st_size,
                            info.st_mtime_ns,
                            info.st_ctime_ns,
                        ] != expected[:6]:
                            raise queue.QueueError("evidence changed during archival")
                        member = tarfile.TarInfo(name)
                        member.size, member.mode, member.mtime = (
                            info.st_size,
                            0o600,
                            int(info.st_mtime),
                        )
                        tar.addfile(member, stream)
                        after = os.fstat(stream.fileno())
                        if (
                            after.st_dev,
                            after.st_ino,
                            after.st_size,
                            after.st_mtime_ns,
                            after.st_ctime_ns,
                        ) != (
                            info.st_dev,
                            info.st_ino,
                            info.st_size,
                            info.st_mtime_ns,
                            info.st_ctime_ns,
                        ):
                            raise queue.QueueError("evidence changed during archival")
    with archive.open("rb") as stream:
        os.fsync(stream.fileno())


def ensure_archive(
    root: Path,
    item: dict[str, Any],
    *,
    tar_files_fn: Callable[..., None] = _tar_files,
) -> dict[str, Any]:
    """Durable independently verified evidence before deleting any environment."""
    directory = checked_path(root / "jobs" / item["id"] / "retention-archive")
    queue.private_directory(directory)
    manifest_path = directory / "manifest.json"
    task = Path(item["context"]["binding"]["taskDir"])
    if manifest_path.exists():
        record = read_json(manifest_path)
        if record.get("job") != item["id"] or record.get("verdict") != item["context"]["verdict"]:
            raise queue.QueueError("archive belongs to another verdict")
        for path in sorted(task.iterdir()):
            if path.name == "prefix":
                continue
            original = record.get("sources", {}).get(str(path))
            if original is None:
                raise queue.QueueError("new task payload is not covered by retained archive")
            for name, actual in walk_manifest(path, links=False).items():
                expected = original.get(name)
                if expected is None or (
                    actual[:3] != expected[:3] if actual[0] == stat.S_IFDIR else actual != expected
                ):
                    raise queue.QueueError(
                        "changed task payload is not covered by retained archive"
                    )
        for name, digest in record["archives"].items():
            if (
                name not in {"core.tar.gz", "logs.tar.gz"}
                or queue.file_digest(checked_path(directory / name)) != digest
            ):
                raise queue.QueueError("retained archive hash mismatch")
        return record
    paths = [p for p in sorted(task.iterdir()) if p.name != "prefix"]
    # Retained records are small compared to prefixes; never archive the clone.
    sources = {str(p): walk_manifest(p, links=False) for p in paths}
    total = sum(
        value[3] for tree in sources.values() for value in tree.values() if value[0] == stat.S_IFREG
    )
    if shutil.disk_usage(directory).free < total + 64 * 1024**2:
        raise queue.QueueError("not enough space to preserve evidence before collection")
    omitted = {}
    fixture = item["context"].get("ordinaryFixture", {})
    for source_path, tree in sources.items():
        for relative, details in tree.items():
            if details[0] != stat.S_IFREG:
                continue
            source = Path(source_path) if relative == "." else Path(source_path) / relative
            name = source.relative_to(task).as_posix()
            if name == item["context"].get("coreResult") or name.startswith("evidence/"):
                continue
            if (
                name == fixture.get("name")
                and isinstance(fixture.get("sha256"), str)
                and queue.file_digest(source) == fixture["sha256"]
            ):
                omitted[name] = "unchanged canonical fixture; digest retained in final evidence"
            elif name.startswith(("agents/", "turboism-home/plugins/")) or name in {
                "turboism-agent.jar",
                "launch.sh",
                "launch.bat",
                "archive-cubism-host-evidence.sh",
                "turboism-home/config.json",
            }:
                omitted[name] = "temporary deployment/configuration; prepared descriptor retained"
            elif name.startswith("turboism-home/state/dev.turboism.plugin.mcp/") and (
                source.name == "mcp-connection.json"
                or source.name.startswith(("mcp-connection-", ".mcp-connection-"))
            ):
                omitted[name] = "private connection credentials are not long-term evidence"
    hashes = {}
    for name, logs in (("core.tar.gz", False), ("logs.tar.gz", True)):
        temporary = directory / ("." + name + ".pending")
        # A prior interrupted archive is never considered validated. Rebuild from
        # source; no source deletion can precede manifest publication.
        if temporary.exists() or temporary.is_symlink():
            checked_path(temporary)
            temporary.unlink()
        tar_files_fn(
            paths,
            task,
            temporary,
            logs=logs,
            preserve_runtime_logs=item["context"].get("preserveRuntimeLogs", False),
            core_result=item["context"].get("coreResult"),
            omitted=omitted,
        )
        with tarfile.open(temporary, "r:gz") as tar:
            for member in tar:
                mp = Path(member.name)
                if not member.isfile() or mp.is_absolute() or ".." in mp.parts:
                    raise queue.QueueError("unsafe evidence archive member")
                stream = tar.extractfile(member)
                if stream is None:
                    raise queue.QueueError("unreadable evidence archive member")
                while stream.read(1024 * 1024):
                    pass
        hashes[name] = queue.file_digest(temporary)
        os.replace(temporary, directory / name)
    if sources != {str(p): walk_manifest(p, links=False) for p in paths}:
        raise queue.QueueError("task evidence changed during archival")
    record = {
        "schemaVersion": 1,
        "job": item["id"],
        "verdict": item["context"]["verdict"],
        "archives": hashes,
        "sources": sources,
        "omitted": omitted,
    }
    queue.atomic_json(manifest_path, record)
    return record


def verify_core_archive(root: Path, job_id: str, verdict: str) -> dict[str, Any]:
    """Verify core archive."""
    directory = checked_path(root / "jobs" / job_id / "retention-archive")
    record = read_json(directory / "manifest.json")
    if record.get("job") != job_id or record.get("verdict") != verdict:
        raise queue.QueueError("core archive belongs to another verdict")
    if (
        queue.file_digest(checked_path(directory / "core.tar.gz"))
        != record["archives"]["core.tar.gz"]
    ):
        raise queue.QueueError("preserved core archive is corrupt; logs retained")
    logs = directory / "logs.tar.gz"
    if logs.exists() and queue.file_digest(checked_path(logs)) != record["archives"]["logs.tar.gz"]:
        raise queue.QueueError("preserved log archive is corrupt")
    return record
