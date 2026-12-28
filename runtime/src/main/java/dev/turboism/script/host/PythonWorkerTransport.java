package dev.turboism.script.host;

import dev.turboism.core.io.Sha256;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.script.shm.SharedMemoryArena;
import dev.turboism.sdk.plugin.DisposableScope;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedByInterruptException;
import java.nio.channels.ClosedSelectorException;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * IPC socket listener, full-duplex channel streams, bundled SDK materialization, and OS
 * filesystem/process cleanup utilities for {@link PythonHostManager}.
 */
final class PythonWorkerTransport {

    static final String WORKERS_DIR_NAME = "workers";
    static final String WORKER_DIR_PREFIX = "worker-";
    static final String SANDBOX_PROFILES_DIR_NAME = "sandbox-profiles";
    private static final String BUNDLED_SDK_INDEX = "/META-INF/turboism/python/sdk-files.txt";
    private static final String BUNDLED_SDK_PREFIX = "/META-INF/turboism/python/";
    private static final String UNIX_SOCKET_DIR_PREFIX = "tpy-";
    private static final String UNIX_SOCKET_FILENAME = "ipc.sock";
    private static final String SDK_PKG_DIR_NAME = "sdk-pkg";
    private static final String OWNER_ONLY_DIR_PERMISSIONS = "rwx------";
    private static final String OWNER_ONLY_FILE_PERMISSIONS = "rw-------";
    private static final String OWNER_READ_ONLY_FILE_PERMISSIONS = "r--------";
    private static final int UNIX_SOCKET_DIR_HEX_LEN = 8;
    private static final int MAX_UNIX_SOCKET_PATH_BYTES = 96;

    private final PythonHostConfiguration configuration;
    private Path materializedSdkRoot;
    private Map<String, byte[]> materializedSdkHashes;

    PythonWorkerTransport(final PythonHostConfiguration configuration) {
        this.configuration = Objects.requireNonNull(configuration, "configuration");
    }

    record BoundListener(
            ServerSocketChannel serverChannel, String endpointUri, Path unixSocketFile, Path unixSocketDir) {
        void closeServerOnly() {
            try {
                serverChannel.close();
            } catch (IOException ignored) {
                // Ignore
            }
        }

        void closeAll() {
            closeServerOnly();
            deleteUnixSocketArtifacts(unixSocketFile, unixSocketDir);
        }
    }

    static SocketChannel acceptWithTimeout(
            final ServerSocketChannel server,
            final Process process,
            final Duration timeout,
            final PythonHostManager.StderrTailBuffer stderrTail)
            throws IOException {
        server.configureBlocking(false);
        final long deadlineNanos = System.nanoTime() + timeout.toNanos();
        final AtomicBoolean selectorClosed = new AtomicBoolean(false);
        try (Selector selector = Selector.open()) {
            server.register(selector, SelectionKey.OP_ACCEPT);
            process.onExit().whenComplete((exited, error) -> {
                if (!selectorClosed.get()) {
                    try {
                        selector.wakeup();
                    } catch (ClosedSelectorException ignored) {
                        // Selector already closed
                    }
                }
            });
            try {
                while (true) {
                    final SocketChannel accepted = server.accept();
                    if (accepted != null) {
                        accepted.configureBlocking(true);
                        return accepted;
                    }
                    if (!process.isAlive()) {
                        final String tail = stderrTail.formatSummary();
                        final String detail = tail.isEmpty() ? "" : " stderr: " + tail;
                        throw new IOException(
                                "Python worker exited prematurely with code " + process.exitValue() + detail);
                    }
                    if (Thread.currentThread().isInterrupted()) {
                        throw new IOException("Interrupted waiting for Python worker connection");
                    }
                    final long remainingNanos = deadlineNanos - System.nanoTime();
                    if (remainingNanos <= 0L) {
                        break;
                    }
                    final long selectTimeoutMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(remainingNanos));
                    selector.select(selectTimeoutMs);
                    selector.selectedKeys().clear();
                    if (Thread.currentThread().isInterrupted()) {
                        throw new IOException("Interrupted waiting for Python worker connection");
                    }
                }
            } finally {
                selectorClosed.set(true);
            }
        } catch (ClosedByInterruptException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted waiting for Python worker connection", interrupted);
        }
        throw new IOException("Timed out waiting for Python worker IPC connection");
    }

    static BoundListener openListener(final Path workerDir) throws IOException {
        // CPython on Windows omits socket.AF_UNIX even though Java NIO supports it; use loopback TCP on Windows.
        final boolean isWindows = System.getProperty("os.name", "")
                .toLowerCase(java.util.Locale.ROOT)
                .contains("win");
        if (!isWindows) {
            // Prefer placing the per-worker IPC socket directly inside the isolated worker directory
            // when the path fits within AF_UNIX sun_path byte limits.
            final Path workerSockFile = workerDir.resolve(UNIX_SOCKET_FILENAME);
            if (workerSockFile.toString().getBytes(StandardCharsets.UTF_8).length <= MAX_UNIX_SOCKET_PATH_BYTES) {
                try {
                    final ServerSocketChannel unixServer = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
                    unixServer.bind(UnixDomainSocketAddress.of(workerSockFile));
                    restrictOwnerOnlyFile(workerSockFile);
                    return new BoundListener(unixServer, "unix://" + workerSockFile, workerSockFile, workerDir);
                } catch (UnsupportedOperationException | IOException unixUnavailable) {
                    deleteUnixSocketFileQuietly(workerSockFile);
                }
            }
            final Path shortBase = Path.of(System.getProperty("java.io.tmpdir", workerDir.toString()))
                    .toAbsolutePath()
                    .normalize();
            final String dirName = UNIX_SOCKET_DIR_PREFIX
                    + UUID.randomUUID().toString().replace("-", "").substring(0, UNIX_SOCKET_DIR_HEX_LEN);
            final Path sockDir = shortBase.resolve(dirName);
            final Path sockFile = sockDir.resolve(UNIX_SOCKET_FILENAME);
            if (sockFile.toString().getBytes(StandardCharsets.UTF_8).length <= MAX_UNIX_SOCKET_PATH_BYTES) {
                try {
                    createOwnerOnlyDirectory(sockDir);
                    final ServerSocketChannel unixServer = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
                    unixServer.bind(UnixDomainSocketAddress.of(sockFile));
                    restrictOwnerOnlyFile(sockFile);
                    return new BoundListener(unixServer, "unix://" + sockFile, sockFile, sockDir);
                } catch (UnsupportedOperationException | IOException unixUnavailable) {
                    deleteUnixSocketArtifacts(sockFile, sockDir);
                }
            }
        }
        final ServerSocketChannel tcpServer = ServerSocketChannel.open();
        tcpServer.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
        final InetSocketAddress local = (InetSocketAddress) tcpServer.getLocalAddress();
        return new BoundListener(tcpServer, "tcp://127.0.0.1:" + local.getPort(), null, null);
    }

    static Thread drainStderrAsync(
            final Process process, final long genId, final PythonHostManager.StderrTailBuffer tailBuffer) {
        final Thread stderrReader = new Thread(
                () -> {
                    try (BufferedReader err = new BufferedReader(
                            new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = err.readLine()) != null) {
                            tailBuffer.append(line);
                        }
                    } catch (IOException ignored) {
                        // Process exited
                    }
                },
                RuntimeThreads.THREAD_NAME_PREFIX + "-python-stderr-" + genId);
        stderrReader.setDaemon(true);
        stderrReader.start();
        return stderrReader;
    }

    synchronized Path ensureSdkMaterialized() throws IOException {
        if (materializedSdkRoot != null
                && materializedSdkHashes != null
                && verifyMaterializedSdkIntegrity(materializedSdkRoot, materializedSdkHashes)) {
            return materializedSdkRoot;
        }
        final Path targetRoot = configuration
                .pythonWorkspaceRoot()
                .resolve(SDK_PKG_DIR_NAME)
                .toAbsolutePath()
                .normalize();
        if (Files.isSymbolicLink(targetRoot)) {
            throw new IOException("Bundled Python SDK directory must not be a symbolic link: " + targetRoot);
        }
        Files.createDirectories(targetRoot);
        final Map<String, byte[]> expectedHashes = new LinkedHashMap<>();
        try (InputStream indexStream = PythonHostManager.class.getResourceAsStream(BUNDLED_SDK_INDEX)) {
            if (indexStream == null) {
                throw new IOException("Bundled Python SDK resource index is missing: " + BUNDLED_SDK_INDEX);
            }
            final String indexText = new String(indexStream.readAllBytes(), StandardCharsets.UTF_8);
            for (String line : indexText.split("\n")) {
                final String rel = line.trim();
                if (rel.isEmpty() || rel.contains("..") || rel.startsWith("/")) {
                    continue;
                }
                try (InputStream res = PythonHostManager.class.getResourceAsStream(BUNDLED_SDK_PREFIX + rel)) {
                    if (res == null) {
                        throw new IOException("Missing bundled Python SDK file: " + rel);
                    }
                    final Path dest = targetRoot.resolve(rel).normalize();
                    if (!dest.startsWith(targetRoot)) {
                        throw new IOException("Invalid bundled Python SDK path: " + rel);
                    }
                    final byte[] bytes = res.readAllBytes();
                    expectedHashes.put(rel, sha256(bytes));
                    Files.createDirectories(dest.getParent());
                    if (Files.isSymbolicLink(dest)) {
                        Files.delete(dest);
                    } else if (Files.exists(dest, LinkOption.NOFOLLOW_LINKS)) {
                        makeFileWritableForOverwrite(dest);
                    }
                    Files.write(dest, bytes);
                    restrictReadOnlyFile(dest);
                }
            }
        }
        materializedSdkRoot = targetRoot;
        materializedSdkHashes = Map.copyOf(expectedHashes);
        return targetRoot;
    }

    private static boolean verifyMaterializedSdkIntegrity(final Path root, final Map<String, byte[]> expectedHashes) {
        if (root == null || expectedHashes == null || expectedHashes.isEmpty()) {
            return false;
        }
        if (Files.isSymbolicLink(root) || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        for (Map.Entry<String, byte[]> entry : expectedHashes.entrySet()) {
            final Path file = root.resolve(entry.getKey()).normalize();
            if (!file.startsWith(root)
                    || Files.isSymbolicLink(file)
                    || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                return false;
            }
            try {
                final byte[] actualHash = sha256(Files.readAllBytes(file));
                if (!Arrays.equals(entry.getValue(), actualHash)) {
                    return false;
                }
            } catch (IOException unreadable) {
                return false;
            }
        }
        return true;
    }

    private static byte[] sha256(final byte[] bytes) {
        return Sha256.bytes(bytes);
    }

    private static void makeFileWritableForOverwrite(final Path file) {
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString(OWNER_ONLY_FILE_PERMISSIONS));
        } catch (UnsupportedOperationException | IOException ignored) {
            file.toFile().setWritable(true, true);
        }
    }

    private static void restrictReadOnlyFile(final Path file) {
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString(OWNER_READ_ONLY_FILE_PERMISSIONS));
        } catch (UnsupportedOperationException | IOException ignored) {
            file.toFile().setReadOnly();
        }
    }

    static void deleteUnixSocketFileQuietly(final Path sockFile) {
        if (sockFile == null) {
            return;
        }
        try {
            Files.deleteIfExists(sockFile);
        } catch (IOException ignored) {
            // Best-effort cleanup
        }
    }

    static void createOwnerOnlyDirectory(final Path directory) throws IOException {
        try {
            final FileAttribute<Set<PosixFilePermission>> attrs =
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString(OWNER_ONLY_DIR_PERMISSIONS));
            Files.createDirectory(directory, attrs);
        } catch (UnsupportedOperationException nonPosix) {
            Files.createDirectory(directory);
        }
    }

    static void restrictOwnerOnlyFile(final Path file) {
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString(OWNER_ONLY_FILE_PERMISSIONS));
        } catch (UnsupportedOperationException | IOException ignored) {
            // Best-effort on filesystems without POSIX ACL support
        }
    }

    static void deleteUnixSocketArtifacts(final Path sockFile, final Path sockDir) {
        if (sockFile != null) {
            try {
                Files.deleteIfExists(sockFile);
            } catch (IOException ignored) {
                // Best-effort cleanup
            }
        }
        if (sockDir != null) {
            try {
                Files.deleteIfExists(sockDir);
            } catch (IOException ignored) {
                // Best-effort cleanup
            }
        }
    }

    static void sweepStaleWorkerDirectories(final Path workersRoot) {
        if (!Files.isDirectory(workersRoot, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        final Instant cutoff = Instant.now().minus(SharedMemoryArena.DEFAULT_STALE_AGE);
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(workersRoot, WORKER_DIR_PREFIX + "*")) {
            for (Path candidate : stream) {
                if (!Files.isDirectory(candidate, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                try {
                    SharedMemoryArena.sweepStaleFiles(candidate);
                    final Instant modified = Files.getLastModifiedTime(candidate, LinkOption.NOFOLLOW_LINKS)
                            .toInstant();
                    if (!modified.isAfter(cutoff)) {
                        deleteDirectoryQuietly(candidate);
                    }
                } catch (IOException ignored) {
                    // Best-effort stale worker directory cleanup
                }
            }
        } catch (IOException ignored) {
            // Best-effort sweep
        }
    }

    static void deleteDirectoryAfterProcessExit(final Process process, final Path directory) {
        if (directory == null || !Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        if (process == null) {
            deleteDirectoryQuietly(directory);
            return;
        }
        if (!process.isAlive() && deleteDirectoryOnce(directory)) {
            return;
        }
        process.onExit().whenComplete((exited, error) -> deleteDirectoryQuietly(directory));
    }

    private static void deleteDirectoryQuietly(final Path directory) {
        if (directory == null || !Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        deleteDirectoryOnce(directory);
    }

    private static boolean deleteDirectoryOnce(final Path directory) {
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            return true;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
            for (Path entry : stream) {
                if (Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) {
                    deleteDirectoryOnce(entry);
                } else {
                    try {
                        Files.deleteIfExists(entry);
                    } catch (IOException ignored) {
                        // Best-effort cleanup
                    }
                }
            }
        } catch (IOException ignored) {
            // Best-effort cleanup
        }
        try {
            Files.deleteIfExists(directory);
        } catch (IOException ignored) {
            // Best-effort cleanup
        }
        return !Files.exists(directory, LinkOption.NOFOLLOW_LINKS);
    }

    static void destroyProcessTree(final Process process) {
        try {
            process.toHandle().descendants().forEach(ProcessHandle::destroyForcibly);
        } catch (RuntimeException ignored) {
            // Fallback to direct process destroy
        }
        process.destroyForcibly();
        try {
            process.waitFor(2L, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    static void closeScopeQuietly(final DisposableScope scope) {
        try {
            scope.close();
        } catch (Exception ignored) {
            // Best-effort cleanup on scope teardown
        }
    }

    static String safeMessage(final Throwable failure) {
        final String msg = failure.getMessage();
        if (msg == null || msg.isBlank()) {
            return failure.getClass().getSimpleName();
        }
        final String clean = msg.replace('\r', ' ').replace('\n', ' ').trim();
        return clean.length() <= 1024 ? clean : clean.substring(0, 1024);
    }

    /**
     * Direct {@link SocketChannel} reader that bypasses {@code Channels.newInputStream}'s shared
     * {@code SelectableChannel.blockingLock()} so full-duplex writes can proceed concurrently while
     * the reader loop blocks for incoming frames.
     */
    static final class FullDuplexChannelInputStream extends InputStream {
        private final SocketChannel channel;
        private final byte[] singleReadBuf = new byte[1];
        private final ByteBuffer singleReadByteBuf = ByteBuffer.wrap(singleReadBuf);

        FullDuplexChannelInputStream(final SocketChannel channel) {
            this.channel = channel;
        }

        @Override
        public int read() throws IOException {
            singleReadByteBuf.clear();
            int n;
            do {
                n = channel.read(singleReadByteBuf);
            } while (n == 0);
            return n == -1 ? -1 : (singleReadBuf[0] & 0xFF);
        }

        @Override
        public int read(final byte[] buf, final int off, final int len) throws IOException {
            Objects.checkFromIndexSize(off, len, buf.length);
            if (len == 0) {
                return 0;
            }
            return channel.read(ByteBuffer.wrap(buf, off, len));
        }

        @Override
        public void close() throws IOException {
            channel.close();
        }
    }

    /**
     * Direct {@link SocketChannel} writer that bypasses {@code Channels.newOutputStream}'s shared
     * {@code SelectableChannel.blockingLock()} so full-duplex writes never contend with blocking
     * reads on the companion socket channel.
     */
    static final class FullDuplexChannelOutputStream extends OutputStream {
        private final SocketChannel channel;
        private final byte[] singleWriteBuf = new byte[1];

        FullDuplexChannelOutputStream(final SocketChannel channel) {
            this.channel = channel;
        }

        @Override
        public void write(final int b) throws IOException {
            singleWriteBuf[0] = (byte) b;
            write(singleWriteBuf, 0, 1);
        }

        @Override
        public void write(final byte[] buf, final int off, final int len) throws IOException {
            Objects.checkFromIndexSize(off, len, buf.length);
            if (len == 0) {
                return;
            }
            final ByteBuffer slice = ByteBuffer.wrap(buf, off, len);
            while (slice.hasRemaining()) {
                channel.write(slice);
            }
        }

        @Override
        public void close() throws IOException {
            channel.close();
        }
    }
}
