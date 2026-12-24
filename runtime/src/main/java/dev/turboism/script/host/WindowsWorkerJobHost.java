package dev.turboism.script.host;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Host-owned Win32 Job Object supervisor for Windows CPython worker processes.
 *
 * <p>Holds the Win32 Job Object handle outside the worker process and monitors the Java host PID
 * via kernel {@code WaitForSingleObject(hostHandle, INFINITE)}. When the Java host exits or
 * crashes, or when {@link Session#close()} is called, the Job Object handle is closed and
 * {@code JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE} terminates the worker and any child processes.</p>
 */
final class WindowsWorkerJobHost {

    private static final long READY_TIMEOUT_SECONDS = 5L;

    /**
     * Inline Python supervisor script executed by the host-owned supervisor process on Windows.
     *
     * <p>Arguments: {@code <host_pid> <worker_pid> <active_process_limit>}.</p>
     */
    static final String WINDOWS_JOB_SUPERVISOR_SCRIPT = """
            import ctypes
            import sys

            class _IoCounters(ctypes.Structure):
                _fields_ = [
                    ("ReadOperationCount", ctypes.c_uint64),
                    ("WriteOperationCount", ctypes.c_uint64),
                    ("OtherOperationCount", ctypes.c_uint64),
                    ("ReadTransferCount", ctypes.c_uint64),
                    ("WriteTransferCount", ctypes.c_uint64),
                    ("OtherTransferCount", ctypes.c_uint64),
                ]

            class _BasicLimit(ctypes.Structure):
                _fields_ = [
                    ("PerProcessUserTimeLimit", ctypes.c_int64),
                    ("PerJobUserTimeLimit", ctypes.c_int64),
                    ("LimitFlags", ctypes.c_uint32),
                    ("MinimumWorkingSetSize", ctypes.c_size_t),
                    ("MaximumWorkingSetSize", ctypes.c_size_t),
                    ("ActiveProcessLimit", ctypes.c_uint32),
                    ("Affinity", ctypes.c_size_t),
                    ("PriorityClass", ctypes.c_uint32),
                    ("SchedulingClass", ctypes.c_uint32),
                ]

            class _ExtendedLimit(ctypes.Structure):
                _fields_ = [
                    ("BasicLimitInformation", _BasicLimit),
                    ("IoInfo", _IoCounters),
                    ("ProcessMemoryLimit", ctypes.c_size_t),
                    ("JobMemoryLimit", ctypes.c_size_t),
                    ("PeakProcessMemoryUsed", ctypes.c_size_t),
                    ("PeakJobMemoryUsed", ctypes.c_size_t),
                ]

            def main():
                host_pid = int(sys.argv[1])
                worker_pid = int(sys.argv[2])
                active_limit = int(sys.argv[3])
                k32 = ctypes.WinDLL("kernel32", use_last_error=True)
                k32.CreateJobObjectW.argtypes = (ctypes.c_void_p, ctypes.c_wchar_p)
                k32.CreateJobObjectW.restype = ctypes.c_void_p
                k32.SetInformationJobObject.argtypes = (ctypes.c_void_p, ctypes.c_int, ctypes.c_void_p, ctypes.c_uint32)
                k32.SetInformationJobObject.restype = ctypes.c_int
                k32.OpenProcess.argtypes = (ctypes.c_uint32, ctypes.c_int, ctypes.c_uint32)
                k32.OpenProcess.restype = ctypes.c_void_p
                k32.AssignProcessToJobObject.argtypes = (ctypes.c_void_p, ctypes.c_void_p)
                k32.AssignProcessToJobObject.restype = ctypes.c_int
                k32.WaitForSingleObject.argtypes = (ctypes.c_void_p, ctypes.c_uint32)
                k32.WaitForSingleObject.restype = ctypes.c_uint32
                k32.TerminateJobObject.argtypes = (ctypes.c_void_p, ctypes.c_uint32)
                k32.TerminateJobObject.restype = ctypes.c_int
                k32.CloseHandle.argtypes = (ctypes.c_void_p,)
                k32.CloseHandle.restype = ctypes.c_int

                job = k32.CreateJobObjectW(None, None)
                if not job:
                    print(f"ERROR:CreateJobObjectW:{ctypes.get_last_error()}", flush=True)
                    return 1
                worker_handle = None
                host_handle = None
                try:
                    info = _ExtendedLimit()
                    flags = 0x00002000  # JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE
                    if active_limit > 0:
                        flags |= 0x00000008  # JOB_OBJECT_LIMIT_ACTIVE_PROCESS
                        info.BasicLimitInformation.ActiveProcessLimit = active_limit
                    info.BasicLimitInformation.LimitFlags = flags
                    if not k32.SetInformationJobObject(job, 9, ctypes.byref(info), ctypes.sizeof(info)):
                        print(f"ERROR:SetInformationJobObject:{ctypes.get_last_error()}", flush=True)
                        return 1
                    # PROCESS_SET_QUOTA (0x0100) | PROCESS_TERMINATE (0x0001)
                    worker_handle = k32.OpenProcess(0x0101, 0, worker_pid)
                    if not worker_handle:
                        print(f"ERROR:OpenProcess(worker):{ctypes.get_last_error()}", flush=True)
                        return 1
                    if not k32.AssignProcessToJobObject(job, worker_handle):
                        print(f"ERROR:AssignProcessToJobObject:{ctypes.get_last_error()}", flush=True)
                        return 1
                    # SYNCHRONIZE (0x00100000)
                    host_handle = k32.OpenProcess(0x00100000, 0, host_pid)
                    if not host_handle:
                        print(f"ERROR:OpenProcess(host):{ctypes.get_last_error()}", flush=True)
                        return 1
                    print("READY", flush=True)
                    # Kernel event-driven wait until the Java host exits or crashes.
                    k32.WaitForSingleObject(host_handle, 0xFFFFFFFF)
                    k32.TerminateJobObject(job, 1)
                    return 0
                finally:
                    if host_handle:
                        k32.CloseHandle(host_handle)
                    if worker_handle:
                        k32.CloseHandle(worker_handle)
                    k32.CloseHandle(job)

            raise SystemExit(main())
            """;

    private WindowsWorkerJobHost() {}

    static List<String> buildSupervisorCommand(
            final Path pythonExecutable,
            final long hostPid,
            final long workerPid,
            final boolean restrictChildProcesses) {
        Objects.requireNonNull(pythonExecutable, "pythonExecutable");
        return List.of(
                pythonExecutable.toString(),
                "-u",
                "-c",
                WINDOWS_JOB_SUPERVISOR_SCRIPT,
                Long.toString(hostPid),
                Long.toString(workerPid),
                restrictChildProcesses ? "1" : "0");
    }

    /**
     * Attaches {@code workerProcess} to a host-owned Win32 Job Object on Windows.
     *
     * @param pythonExecutable resolved Python interpreter binary
     * @param workerProcess spawned worker process to assign to the Job Object
     * @param restrictChildProcesses {@code true} to set {@code JOB_OBJECT_LIMIT_ACTIVE_PROCESS=1}
     * @param diagnostics diagnostic sink for non-fatal warnings
     * @return active Job Object session handle, or {@code null} on non-Windows hosts or if attachment failed
     */
    static Session attachIfWindows(
            final Path pythonExecutable,
            final Process workerProcess,
            final boolean restrictChildProcesses,
            final Consumer<String> diagnostics) {
        if (PythonWorkerSandbox.OsFamily.current() != PythonWorkerSandbox.OsFamily.WINDOWS) {
            return null;
        }
        Objects.requireNonNull(pythonExecutable, "pythonExecutable");
        Objects.requireNonNull(workerProcess, "workerProcess");
        Objects.requireNonNull(diagnostics, "diagnostics");
        final long hostPid = ProcessHandle.current().pid();
        final long workerPid = workerProcess.pid();
        final ProcessBuilder pb = new ProcessBuilder(
                buildSupervisorCommand(pythonExecutable, hostPid, workerPid, restrictChildProcesses));
        pb.environment().remove("PYTHONHOME");
        pb.environment().put("PYTHONDONTWRITEBYTECODE", "1");
        pb.redirectErrorStream(true);
        Process supervisor = null;
        try {
            supervisor = pb.start();
            try (BufferedReader reader =
                    new BufferedReader(new InputStreamReader(supervisor.getInputStream(), StandardCharsets.UTF_8))) {
                final String line = reader.readLine();
                if ("READY".equals(line)) {
                    return new Session(supervisor);
                }
                diagnostics.accept(
                        "SECURITY WARNING: Host-owned Windows Job Object supervisor failed to attach worker pid="
                                + workerPid
                                + " ("
                                + (line != null ? line : "EOF")
                                + ")");
            }
            destroySupervisorQuietly(supervisor);
            return null;
        } catch (IOException | RuntimeException failure) {
            diagnostics.accept("SECURITY WARNING: Host-owned Windows Job Object supervisor failed to start: "
                    + failure.getMessage());
            if (supervisor != null) {
                destroySupervisorQuietly(supervisor);
            }
            return null;
        }
    }

    private static void destroySupervisorQuietly(final Process supervisor) {
        try {
            supervisor.destroyForcibly();
            supervisor.waitFor(READY_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException ignored) {
            // Best-effort cleanup
        }
    }

    /** Active host-owned Windows Job Object supervisor session. */
    static final class Session implements AutoCloseable {
        private final Process supervisor;

        Session(final Process supervisor) {
            this.supervisor = Objects.requireNonNull(supervisor, "supervisor");
        }

        boolean isAlive() {
            return supervisor.isAlive();
        }

        @Override
        public void close() {
            destroySupervisorQuietly(supervisor);
        }
    }
}
