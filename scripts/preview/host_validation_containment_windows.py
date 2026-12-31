"""Windows Job Object backend for private kernel containment of validation attempts."""

from __future__ import annotations

import secrets
import subprocess
import time
from collections.abc import Callable
from pathlib import Path
from typing import IO, Any, cast

# Windows Job Object constants and process access rights.
_WINDOWS_BACKEND = "windows-job"
_JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE = 0x00002000
_JOB_OBJECT_EXTENDED_LIMIT_INFORMATION = 9
_JOB_OBJECT_BASIC_ACCOUNTING_INFORMATION = 1
_PROCESS_TERMINATE = 0x0001
_PROCESS_SET_QUOTA = 0x0100
_PROCESS_QUERY_LIMITED_INFORMATION = 0x1000
_WINDOWS_BOOT_ID = "windows"


class _WindowsJobBackend:
    """ctypes surface for kill-on-close Job Objects; instantiated on Windows only."""

    def __init__(self) -> None:
        import ctypes
        import ctypes.wintypes as wintypes

        self.ctypes = ctypes
        self.wintypes = wintypes

        class BasicLimitInformation(ctypes.Structure):
            """Basic limit information representation."""

            _fields_ = [
                ("PerProcessUserTimeLimit", ctypes.c_int64),
                ("PerJobUserTimeLimit", ctypes.c_int64),
                ("LimitFlags", wintypes.DWORD),
                ("MinimumWorkingSetSize", ctypes.c_size_t),
                ("MaximumWorkingSetSize", ctypes.c_size_t),
                ("ActiveProcessLimit", wintypes.DWORD),
                ("Affinity", ctypes.c_size_t),
                ("PriorityClass", wintypes.DWORD),
                ("SchedulingClass", wintypes.DWORD),
            ]

        class IoCounters(ctypes.Structure):
            """Io counters representation."""

            _fields_ = [
                ("ReadOperationCount", ctypes.c_uint64),
                ("WriteOperationCount", ctypes.c_uint64),
                ("OtherOperationCount", ctypes.c_uint64),
                ("ReadTransferCount", ctypes.c_uint64),
                ("WriteTransferCount", ctypes.c_uint64),
                ("OtherTransferCount", ctypes.c_uint64),
            ]

        class ExtendedLimitInformation(ctypes.Structure):
            """Extended limit information representation."""

            _fields_ = [
                ("BasicLimitInformation", BasicLimitInformation),
                ("IoInfo", IoCounters),
                ("ProcessMemoryLimit", ctypes.c_size_t),
                ("JobMemoryLimit", ctypes.c_size_t),
                ("PeakProcessMemoryUsed", ctypes.c_size_t),
                ("PeakJobMemoryUsed", ctypes.c_size_t),
            ]

        class BasicAccountingInformation(ctypes.Structure):
            """Basic accounting information representation."""

            _fields_ = [
                ("TotalUserTime", ctypes.c_int64),
                ("TotalKernelTime", ctypes.c_int64),
                ("ThisPeriodTotalUserTime", ctypes.c_int64),
                ("ThisPeriodTotalKernelTime", ctypes.c_int64),
                ("TotalPageFaultCount", wintypes.DWORD),
                ("TotalProcesses", wintypes.DWORD),
                ("ActiveProcesses", wintypes.DWORD),
                ("TotalTerminatedProcesses", wintypes.DWORD),
            ]

        self.ExtendedLimitInformation = ExtendedLimitInformation
        self.BasicAccountingInformation = BasicAccountingInformation

        kernel32 = cast(Any, ctypes).windll.kernel32
        kernel32.CreateJobObjectW.restype = wintypes.HANDLE
        kernel32.CreateJobObjectW.argtypes = [wintypes.LPVOID, wintypes.LPCWSTR]
        kernel32.SetInformationJobObject.restype = wintypes.BOOL
        kernel32.SetInformationJobObject.argtypes = [
            wintypes.HANDLE,
            ctypes.c_int,
            wintypes.LPVOID,
            wintypes.DWORD,
        ]
        kernel32.QueryInformationJobObject.restype = wintypes.BOOL
        kernel32.QueryInformationJobObject.argtypes = [
            wintypes.HANDLE,
            ctypes.c_int,
            wintypes.LPVOID,
            wintypes.DWORD,
            wintypes.LPVOID,
        ]
        kernel32.AssignProcessToJobObject.restype = wintypes.BOOL
        kernel32.AssignProcessToJobObject.argtypes = [wintypes.HANDLE, wintypes.HANDLE]
        kernel32.TerminateJobObject.restype = wintypes.BOOL
        kernel32.TerminateJobObject.argtypes = [wintypes.HANDLE, wintypes.UINT]
        kernel32.CloseHandle.restype = wintypes.BOOL
        kernel32.CloseHandle.argtypes = [wintypes.HANDLE]
        kernel32.OpenProcess.restype = wintypes.HANDLE
        kernel32.OpenProcess.argtypes = [wintypes.DWORD, wintypes.BOOL, wintypes.DWORD]
        kernel32.GetProcessTimes.restype = wintypes.BOOL
        kernel32.GetProcessTimes.argtypes = [
            wintypes.HANDLE,
            ctypes.POINTER(wintypes.FILETIME),
            ctypes.POINTER(wintypes.FILETIME),
            ctypes.POINTER(wintypes.FILETIME),
            ctypes.POINTER(wintypes.FILETIME),
        ]
        self.kernel32 = kernel32

    def create_job(self) -> int:
        """Create an anonymous job that kills every member when the handle closes."""
        ctypes = self.ctypes
        handle = self.kernel32.CreateJobObjectW(None, None)
        if not handle:
            raise ctypes.WinError()
        info = self.ExtendedLimitInformation()
        info.BasicLimitInformation.LimitFlags = _JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE
        try:
            if not self.kernel32.SetInformationJobObject(
                handle,
                _JOB_OBJECT_EXTENDED_LIMIT_INFORMATION,
                ctypes.byref(info),
                ctypes.sizeof(info),
            ):
                raise ctypes.WinError()
            return int(handle)
        except BaseException:
            self.kernel32.CloseHandle(handle)
            raise

    def assign(self, job: int, pid: int) -> None:
        """Handle assign for job, pid."""
        ctypes = self.ctypes
        process = self.kernel32.OpenProcess(
            _PROCESS_SET_QUOTA | _PROCESS_TERMINATE | _PROCESS_QUERY_LIMITED_INFORMATION,
            False,
            int(pid),
        )
        if not process:
            raise ctypes.WinError()
        try:
            if not self.kernel32.AssignProcessToJobObject(job, process):
                raise ctypes.WinError()
        finally:
            self.kernel32.CloseHandle(process)

    def active_processes(self, job: int) -> int:
        """Handle active processes for job."""
        ctypes = self.ctypes
        info = self.BasicAccountingInformation()
        if not self.kernel32.QueryInformationJobObject(
            job,
            _JOB_OBJECT_BASIC_ACCOUNTING_INFORMATION,
            ctypes.byref(info),
            ctypes.sizeof(info),
            None,
        ):
            raise ctypes.WinError()
        return int(info.ActiveProcesses)

    def terminate(self, job: int, exit_code: int = 1) -> None:
        """Handle terminate for job, exit_code."""
        if not self.kernel32.TerminateJobObject(job, exit_code):
            raise cast(Any, self.ctypes).WinError()

    def close(self, job: int) -> None:
        """Handle close for job."""
        self.kernel32.CloseHandle(job)

    def process_creation_ticks(self, pid: int) -> int | None:
        """Kernel creation time in FILETIME ticks: the Windows PID-reuse fence."""
        ctypes = self.ctypes
        wintypes = self.wintypes
        handle = self.kernel32.OpenProcess(_PROCESS_QUERY_LIMITED_INFORMATION, False, int(pid))
        if not handle:
            return None
        try:
            created, exited = wintypes.FILETIME(), wintypes.FILETIME()
            kernel_time, user_time = wintypes.FILETIME(), wintypes.FILETIME()
            if not self.kernel32.GetProcessTimes(
                handle,
                ctypes.byref(created),
                ctypes.byref(exited),
                ctypes.byref(kernel_time),
                ctypes.byref(user_time),
            ):
                return None
            return (int(created.dwHighDateTime) << 32) | int(created.dwLowDateTime)
        finally:
            self.kernel32.CloseHandle(handle)


_WINDOWS_JOB_BACKEND_INSTANCE: _WindowsJobBackend | None = None


def _windows_job_backend() -> _WindowsJobBackend:
    global _WINDOWS_JOB_BACKEND_INSTANCE
    if _WINDOWS_JOB_BACKEND_INSTANCE is None:
        _WINDOWS_JOB_BACKEND_INSTANCE = _WindowsJobBackend()
    return _WINDOWS_JOB_BACKEND_INSTANCE


class WindowsJobContainedProcess:
    """A process tree bound to a kill-on-close Windows Job Object.

    ``finish`` terminates the job and reports the kernel's own active-process
    count; it never infers cleanup from a PID list.
    """

    def __init__(
        self,
        *,
        process: subprocess.Popen[bytes],
        metadata: dict[str, Any],
        containment_path: Path,
        job_handle: int,
        backend: _WindowsJobBackend,
        schema_version: int,
        utc_now: Callable[[], str],
        atomic_write_json: Callable[[Path, Any], None],
        containment_error_cls: type[RuntimeError],
    ) -> None:
        self.process = process
        self.metadata = metadata
        self._containment_path = containment_path
        self._job_handle: int | None = job_handle
        self._backend = backend
        self._schema_version = schema_version
        self._utc_now = utc_now
        self._atomic_write_json = atomic_write_json
        self._containment_error_cls = containment_error_cls
        self._finished = False
        self._closed = False
        self._finish_result: dict[str, Any] | None = None

    @property
    def entry_identity(self) -> dict[str, Any]:
        """The launched payload's identity, captured when it joined the job."""
        return dict(self.metadata["entryIdentity"])

    def finish(self, timeout_seconds: float = 30.0) -> dict[str, Any]:
        """Handle finish for timeout_seconds."""
        if self._finish_result is not None:
            return dict(self._finish_result)
        if timeout_seconds <= 0:
            raise ValueError("timeout_seconds must be positive")
        if self._closed or self._job_handle is None:
            raise self._containment_error_cls("containment handles are already closed")

        started_at = self._utc_now()
        deadline = time.monotonic() + float(timeout_seconds)
        errors: list[str] = []
        process_timed_out = False
        observations: list[dict[str, Any]] = []

        # Give the launched payload its own chance to exit first; finish is
        # normally called after the Runner has already returned.
        while self.process.poll() is None and time.monotonic() < deadline:
            time.sleep(0.02)
        if self.process.poll() is None:
            process_timed_out = True

        terminated = False
        try:
            self._backend.terminate(self._job_handle, 1)
            terminated = True
        except OSError as error:
            errors.append(f"TerminateJobObject failed: {error}")

        try:
            process_returncode: int | None = self.process.wait(timeout=5.0)
        except subprocess.TimeoutExpired:
            process_timed_out = True
            process_returncode = self.process.poll()

        active: int | None = None
        population_deadline = time.monotonic() + 5.0
        while True:
            try:
                active = self._backend.active_processes(self._job_handle)
            except OSError as error:
                message = f"QueryInformationJobObject failed: {error}"
                if message not in errors:
                    errors.append(message)
                active = None
                break
            observations.append({"activeProcesses": active, "at": self._utc_now()})
            if active == 0 or time.monotonic() >= population_deadline:
                break
            time.sleep(0.05)
        if isinstance(active, int) and active != 0:
            errors.append(f"job object still hosts {active} process(es)")
        empty = active == 0
        final_reading = (
            {"kind": "same", "populated": 0} if empty else {"kind": "unknown", "populated": None}
        )
        kernel_proof = {
            "backend": _WINDOWS_BACKEND,
            "jobObjectName": self.metadata.get("jobObjectName"),
            "originalJobBound": True,
            "jobObjectTerminated": terminated,
            "jobActiveProcesses": active,
            "bootId": self.metadata["bootId"],
            "cgroupPath": None,
            "cgroupDevice": None,
            "cgroupInode": None,
            "observations": observations[-8:],
            "finalReading": final_reading,
            "cleanupMethod": "job-terminate" if terminated else "job-empty",
            "processReturncode": process_returncode,
            "processTimedOut": process_timed_out,
            "errors": errors,
        }
        safe = not errors and not process_timed_out and process_returncode is not None and empty
        result = {
            "schemaVersion": self._schema_version,
            "backend": _WINDOWS_BACKEND,
            "jobId": self.metadata["jobId"],
            "attemptId": self.metadata["attemptId"],
            "runId": self.metadata["runId"],
            "preparedDigest": self.metadata["preparedDigest"],
            "identity": dict(self.metadata["identity"]),
            "cleanup": "safe" if safe else "unknown",
            "scopeUnit": self.metadata["scopeUnit"],
            "bootId": self.metadata["bootId"],
            "cgroupPath": None,
            "cgroupDevice": None,
            "cgroupInode": None,
            "entryIdentity": self.entry_identity,
            "kernelProof": kernel_proof,
            "exitCode": process_returncode,
            "timedOut": process_timed_out,
            "startedAt": started_at,
            "finishedAt": self._utc_now(),
        }
        self.metadata.update(
            {
                "state": "FINISHED",
                "cleanup": result["cleanup"],
                "kernelProof": kernel_proof,
                "exitCode": process_returncode,
                "timedOut": process_timed_out,
                "finishedAt": result["finishedAt"],
            }
        )
        try:
            self._atomic_write_json(self._containment_path, self.metadata)
        except OSError as error:
            result["cleanup"] = "unknown"
            result["kernelProof"] = dict(kernel_proof, evidenceWriteError=str(error))
            self.metadata["cleanup"] = "unknown"
            self.metadata["kernelProof"] = result["kernelProof"]
            try:
                self._atomic_write_json(self._containment_path, self.metadata)
            except OSError:
                pass
        self._finished = True
        self._finish_result = result
        return dict(result)

    def close(self) -> None:
        """Close the job handle; kill-on-close is the last-resort safety net."""
        if self._closed:
            return
        self._closed = True
        job_handle, self._job_handle = self._job_handle, None
        if job_handle:
            try:
                self._backend.close(job_handle)
            except OSError:
                pass


def start_windows_job(
    command: list[str],
    *,
    directory: Path,
    environment: dict[str, str],
    admission_fd: int,
    identity: dict[str, Any],
    output: IO[Any],
    backend: _WindowsJobBackend,
    schema_version: int,
    scope_prefix: str,
    current_uid: Callable[[], int],
    prepare_directory: Callable[[Path], Path],
    sha256_json: Callable[[Any], str],
    utc_now: Callable[[], str],
    atomic_write_json: Callable[[Path, Any], None],
    mark_start_failure: Callable[[Path, dict[str, Any], str], None],
    containment_error_cls: type[RuntimeError],
    start_error_cls: type[RuntimeError],
) -> WindowsJobContainedProcess:
    """Start ``command`` inside an anonymous kill-on-close Job Object."""
    del admission_fd
    work_dir = prepare_directory(Path(directory))
    containment_path = work_dir / "containment.json"
    if containment_path.exists():
        raise start_error_cls(f"containment record already exists: {containment_path}")
    token = secrets.token_hex(16)
    metadata: dict[str, Any] = {
        "schemaVersion": schema_version,
        "backend": _WINDOWS_BACKEND,
        "identity": dict(identity),
        "jobId": identity["jobId"],
        "attemptId": identity["attemptId"],
        "runId": identity["runId"],
        "preparedDigest": identity["preparedDigest"],
        "cleanup": "unknown",
        "state": "STARTING",
        "scopeUnit": f"{scope_prefix}job-{token}",
        "jobObjectName": None,
        "scopePath": None,
        "cgroupPath": None,
        "cgroupDevice": None,
        "cgroupInode": None,
        "bootId": _WINDOWS_BOOT_ID,
        "entryIdentity": None,
        "directory": str(work_dir),
        "commandSha256": sha256_json(command),
        "environmentKeys": sorted(environment),
        "admissionFdInherited": False,
        "createdAt": utc_now(),
    }
    atomic_write_json(containment_path, metadata)
    job_handle: int | None = None
    process: subprocess.Popen[bytes] | None = None
    try:
        job_handle = backend.create_job()
        # Windows job creation precedes the payload, so a child can never be
        # observed outside the job; a handle-wide kill then covers descendants.
        process = subprocess.Popen(
            command,
            cwd=str(work_dir),
            env=dict(environment),
            stdin=subprocess.DEVNULL,
            stdout=output,
            stderr=subprocess.STDOUT,
            close_fds=True,
        )
        backend.assign(job_handle, process.pid)
        uid = current_uid()
        entry_identity = {
            "pid": int(process.pid),
            "startTicks": backend.process_creation_ticks(process.pid),
            "bootId": _WINDOWS_BOOT_ID,
            "uid": uid,
            "gid": uid,
        }
        if entry_identity["startTicks"] is None:
            raise cast(Any, start_error_cls)(
                "entry process identity could not be read after job assignment",
                metadata=metadata,
                process=process,
            )
        metadata.update(
            {
                "state": "BOUND",
                "jobObjectName": f"anonymous-job-{token}",
                "entryIdentity": entry_identity,
                "kernelReadings": {
                    "initial": {"activeProcesses": backend.active_processes(job_handle)}
                },
                "boundAt": utc_now(),
            }
        )
        atomic_write_json(containment_path, metadata)
        return WindowsJobContainedProcess(
            process=process,
            metadata=metadata,
            containment_path=containment_path,
            job_handle=job_handle,
            backend=backend,
            schema_version=schema_version,
            utc_now=utc_now,
            atomic_write_json=atomic_write_json,
            containment_error_cls=containment_error_cls,
        )
    except start_error_cls as error:
        mark_start_failure(containment_path, metadata, str(error))
        if job_handle:
            try:
                backend.terminate(job_handle, 1)
            except OSError:
                pass
            backend.close(job_handle)
        raise
    except Exception as error:
        mark_start_failure(containment_path, metadata, str(error))
        if job_handle:
            try:
                backend.terminate(job_handle, 1)
            except OSError:
                pass
            backend.close(job_handle)
        raise cast(Any, start_error_cls)(str(error), metadata=metadata, process=process) from error
