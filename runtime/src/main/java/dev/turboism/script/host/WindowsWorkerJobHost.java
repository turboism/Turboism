package dev.turboism.script.host;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

/**
 * Host-owned Win32 Job Object supervisor for Windows CPython worker processes.
 *
 * <p>Holds the Win32 Job Object handle outside the worker process and monitors both the Java host
 * and worker PIDs via kernel {@code WaitForMultipleObjects}. When either process exits, or when
 * {@link Session#close()} runs, the Job Object closes and {@code JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE}
 * terminates the worker and all descendants.</p>
 */
final class WindowsWorkerJobHost {

    private static final long READY_TIMEOUT_SECONDS = 5L;
    private static final long READY_TIMEOUT_MILLIS = TimeUnit.SECONDS.toMillis(READY_TIMEOUT_SECONDS);
    private static final String READY_SIGNAL = "READY";
    private static final String READY_READER_THREAD_NAME = "turboism-win-job-ready";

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
                k32.WaitForMultipleObjects.argtypes = (ctypes.c_uint32, ctypes.c_void_p, ctypes.c_int, ctypes.c_uint32)
                k32.WaitForMultipleObjects.restype = ctypes.c_uint32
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
                    # SYNCHRONIZE (0x00100000) | PROCESS_SET_QUOTA (0x0100) | PROCESS_TERMINATE (0x0001)
                    worker_handle = k32.OpenProcess(0x00100101, 0, worker_pid)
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
                    # Kernel event-driven wait until either the Java host or worker process exits.
                    wait_handles = (ctypes.c_void_p * 2)(host_handle, worker_handle)
                    k32.WaitForMultipleObjects(2, wait_handles, 0, 0xFFFFFFFF)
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
            final String line = awaitReadyLine(supervisor.getInputStream(), READY_TIMEOUT_MILLIS);
            if (READY_SIGNAL.equals(line)) {
                return new Session(supervisor);
            }
            diagnostics.accept("SECURITY WARNING: Host-owned Windows Job Object supervisor failed to attach worker pid="
                    + workerPid
                    + " ("
                    + (line != null ? line : "EOF")
                    + ")");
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

    /**
     * Reads the supervisor readiness handshake line with a strict upper bound so a stalled child
     * process never blocks worker startup indefinitely.
     */
    static String awaitReadyLine(final InputStream stream, final long timeoutMillis) throws IOException {
        Objects.requireNonNull(stream, "stream");
        final CompletableFuture<String> lineFuture = new CompletableFuture<>();
        final Thread readerThread = new Thread(
                () -> {
                    try (BufferedReader reader =
                            new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                        lineFuture.complete(reader.readLine());
                    } catch (IOException | RuntimeException failure) {
                        lineFuture.completeExceptionally(failure);
                    }
                },
                READY_READER_THREAD_NAME);
        readerThread.setDaemon(true);
        readerThread.start();
        try {
            return lineFuture.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException timedOut) {
            throw new IOException(
                    "Timed out waiting for Windows Job Object supervisor READY after " + timeoutMillis + "ms",
                    timedOut);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted waiting for Windows Job Object supervisor READY", interrupted);
        } catch (ExecutionException failed) {
            final Throwable cause = failed.getCause();
            if (cause instanceof IOException io) {
                throw io;
            }
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IOException("Failed reading Windows Job Object supervisor output", cause);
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
