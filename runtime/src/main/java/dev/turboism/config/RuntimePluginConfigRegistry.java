package dev.turboism.config;

import dev.turboism.core.diagnostics.StartupReport;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.io.DurableFile;
import dev.turboism.core.io.PathLocks;
import dev.turboism.core.io.WriteOptions;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.failure.RuntimeFailure;
import dev.turboism.failure.RuntimeFailureDomain;
import dev.turboism.failure.RuntimeFailureSink;
import dev.turboism.internal.Requirements;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.config.PluginConfigException;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.Registration;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

/**
 * Runtime implementation of the plugin-facing config registry, backed by Java properties files
 * under one plugin's own data directory.
 *
 * <p>Every operation is gated twice: the caller must hold the corresponding
 * {@code turboism.config.plugin.*} permission, and must have opened a read or write scope for the
 * path first, so a permission alone does not grant access to arbitrary files. Actual file I/O is
 * never done on the caller's thread — it runs on one bounded registry-owned lane and is awaited for
 * at most one second, so a wedged filesystem degrades to an empty read or a
 * {@link PluginConfigException} rather than blocking the host or requiring a sidecar process.</p>
 *
 * <p>Reads fail soft: rejection, interruption, failure and timeout all return an empty value after
 * emitting a diagnostic. Writes fail loud, throwing {@code PluginConfigException} in the same
 * cases. Diagnostics deliberately report the location as {@code config://<redacted>} so host paths
 * never reach a report. Instances are thread-safe; the open scope sets are concurrent.</p>
 */
public final class RuntimePluginConfigRegistry implements PluginConfigRegistry, AutoCloseable {

    private static final String DIAGNOSTIC_LOCATION = "config://<redacted>";
    private static final long CONFIG_WAIT_TIMEOUT_MILLIS = 1_000L;
    private static final long CLOSE_TIMEOUT_SECONDS = 5L;

    /** A scope segment is itself a link, which would carry the write to another directory. */
    private static final String SYMBOLIC_LINK_SEGMENT = "Plugin config path contains a symbolic link";

    /** A scope segment resolves outside the anchor, which is how a Windows junction is caught. */
    private static final String ESCAPING_SEGMENT = "Plugin config path resolves outside the plugin data directory";

    /** The publication guard saw a different target than the confinement check resolved. */
    private static final String PUBLICATION_TARGET_CHANGED = "Plugin config target changed before publication";

    /**
     * Plugin config files keep the pre-migration tolerance for file systems that refuse
     * {@code ATOMIC_MOVE} and inherit the plugin data directory's permission model.
     */
    private static final WriteOptions CONFIG_WRITE =
            WriteOptions.DEFAULT.withAtomicity(WriteOptions.Atomicity.PREFERRED);

    private final PermissionChecker permissionChecker;
    private final ExecutorService io;
    private final Runnable beforePublication;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final ReentrantLock lifecycleLock = new ReentrantLock(true);
    private final Path pluginDataDir;
    private final Consumer<StartupReport.DiagnosticProblem> diagnosticSink;
    private final RuntimeFailureSink failureSink;
    private final String pluginId;
    private final Set<String> readScopes = ConcurrentHashMap.newKeySet();
    private final Set<String> writeScopes = ConcurrentHashMap.newKeySet();
    private final PluginConfigChangePublisher changePublisher;

    /**
     * Creates a new {@code RuntimePluginConfigRegistry} instance.
     *
     * @param permissionChecker the permission checker
     * @param scheduler the scheduler
     * @param pluginDataDir the plugin data dir
     * @param pluginId the plugin id
     */
    public RuntimePluginConfigRegistry(
            final PermissionChecker permissionChecker,
            final RuntimeScheduler scheduler,
            final Path pluginDataDir,
            final String pluginId) {
        this(permissionChecker, scheduler, pluginDataDir, pluginId, ignored -> {}, RuntimeFailureSink.noop());
    }

    /**
     * Creates a new {@code RuntimePluginConfigRegistry} instance.
     *
     * @param permissionChecker the permission checker
     * @param scheduler the scheduler
     * @param pluginDataDir the plugin data dir
     * @param pluginId the plugin id
     * @param diagnosticSink the diagnostic sink
     */
    public RuntimePluginConfigRegistry(
            final PermissionChecker permissionChecker,
            final RuntimeScheduler scheduler,
            final Path pluginDataDir,
            final String pluginId,
            final Consumer<StartupReport.DiagnosticProblem> diagnosticSink) {
        this(permissionChecker, scheduler, pluginDataDir, pluginId, diagnosticSink, RuntimeFailureSink.noop());
    }

    /**
     * Creates a new {@code RuntimePluginConfigRegistry} instance.
     *
     * @param permissionChecker the permission checker
     * @param scheduler the scheduler
     * @param pluginDataDir the plugin data dir
     * @param pluginId the plugin id
     * @param diagnosticSink the diagnostic sink
     * @param failureSink the failure sink
     */
    public RuntimePluginConfigRegistry(
            final PermissionChecker permissionChecker,
            final RuntimeScheduler scheduler,
            final Path pluginDataDir,
            final String pluginId,
            final Consumer<StartupReport.DiagnosticProblem> diagnosticSink,
            final RuntimeFailureSink failureSink) {
        this(permissionChecker, scheduler, pluginDataDir, pluginId, diagnosticSink, failureSink, null, () -> {});
    }

    RuntimePluginConfigRegistry(
            final PermissionChecker permissionChecker,
            final RuntimeScheduler scheduler,
            final Path pluginDataDir,
            final String pluginId,
            final Consumer<StartupReport.DiagnosticProblem> diagnosticSink,
            final RuntimeFailureSink failureSink,
            final ExecutorService io) {
        this(permissionChecker, scheduler, pluginDataDir, pluginId, diagnosticSink, failureSink, io, () -> {});
    }

    RuntimePluginConfigRegistry(
            final PermissionChecker permissionChecker,
            final RuntimeScheduler scheduler,
            final Path pluginDataDir,
            final String pluginId,
            final Consumer<StartupReport.DiagnosticProblem> diagnosticSink,
            final RuntimeFailureSink failureSink,
            final ExecutorService io,
            final Runnable beforePublication) {
        this(
                permissionChecker,
                scheduler,
                pluginDataDir,
                pluginId,
                diagnosticSink,
                failureSink,
                io,
                beforePublication,
                null);
    }

    /**
     * Creates a new {@code RuntimePluginConfigRegistry} instance.
     *
     * @param permissionChecker the permission checker
     * @param scheduler the scheduler
     * @param pluginDataDir the plugin data dir
     * @param pluginId the plugin id
     * @param diagnosticSink the diagnostic sink
     * @param failureSink the failure sink
     * @param eventBroker the event broker
     */
    public RuntimePluginConfigRegistry(
            final PermissionChecker permissionChecker,
            final RuntimeScheduler scheduler,
            final Path pluginDataDir,
            final String pluginId,
            final Consumer<StartupReport.DiagnosticProblem> diagnosticSink,
            final RuntimeFailureSink failureSink,
            final RuntimeEventBroker eventBroker) {
        this(
                permissionChecker,
                scheduler,
                pluginDataDir,
                pluginId,
                diagnosticSink,
                failureSink,
                null,
                () -> {},
                eventBroker);
    }

    RuntimePluginConfigRegistry(
            final PermissionChecker permissionChecker,
            final RuntimeScheduler scheduler,
            final Path pluginDataDir,
            final String pluginId,
            final Consumer<StartupReport.DiagnosticProblem> diagnosticSink,
            final RuntimeFailureSink failureSink,
            final ExecutorService io,
            final Runnable beforePublication,
            final RuntimeEventBroker eventBroker) {
        this.permissionChecker = Objects.requireNonNull(permissionChecker, "permissionChecker");
        Objects.requireNonNull(scheduler, "scheduler");
        this.pluginDataDir = Objects.requireNonNull(pluginDataDir, "pluginDataDir")
                .toAbsolutePath()
                .normalize();
        this.pluginId = Requirements.text(pluginId, "pluginId");
        this.diagnosticSink = Objects.requireNonNull(diagnosticSink, "diagnosticSink");
        this.failureSink = RuntimeFailureSink.require(failureSink);
        this.io = io == null ? newIoExecutor(this.pluginId) : io;
        this.beforePublication = Objects.requireNonNull(beforePublication, "beforePublication");
        this.changePublisher = new PluginConfigChangePublisher(eventBroker, this.pluginId);
    }

    private static ThreadPoolExecutor newIoExecutor(final String pluginId) {
        return RuntimeThreads.serialLane(64, RuntimeThreads.daemonThreads("turboism-legacy-config-" + pluginId));
    }

    @Override
    public Registration readScope(final String relativePath) {
        permissionChecker.check(PermissionIds.TURBOISM_CONFIG_PLUGIN_READ, "config.readScope");
        requireOpen();
        final String scope = scopeKey(relativePath);
        readScopes.add(scope);
        return () -> readScopes.remove(scope);
    }

    @Override
    public Registration writeScope(final String relativePath) {
        permissionChecker.check(PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE, "config.writeScope");
        requireOpen();
        final String scope = scopeKey(relativePath);
        writeScopes.add(scope);
        return () -> writeScopes.remove(scope);
    }

    @Override
    public Optional<String> readString(final String relativePath, final String key) {
        permissionChecker.check(PermissionIds.TURBOISM_CONFIG_PLUGIN_READ, "config.readString");
        requireOpen();
        final String scope = scopeKey(relativePath);
        requireScope(readScopes, scope, "read");
        final String propertyKey = Requirements.text(key, "key");
        final Future<Optional<String>> result;
        try {
            result = io.submit(() -> readProperty(scope, propertyKey));
        } catch (RejectedExecutionException exception) {
            emit("CONFIG_READ_REJECTED", "Plugin config read was rejected", scope);
            return Optional.empty();
        }
        try {
            return result.get(CONFIG_WAIT_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException exception) {
            result.cancel(true);
            Thread.currentThread().interrupt();
            emit("CONFIG_READ_INTERRUPTED", exception.getMessage(), scope);
            return Optional.empty();
        } catch (CancellationException | ExecutionException exception) {
            emit("CONFIG_READ_FAILED", exception.getMessage(), scope);
            return Optional.empty();
        } catch (TimeoutException exception) {
            result.cancel(true);
            emit("CONFIG_READ_TIMED_OUT", "Timed out waiting for plugin config read", scope);
            return Optional.empty();
        }
    }

    @Override
    public void writeString(final String relativePath, final String key, final String value)
            throws PluginConfigException {
        permissionChecker.check(PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE, "config.writeString");
        requireOpen();
        final String scope = scopeKey(relativePath);
        requireScope(writeScopes, scope, "write");
        final String propertyKey = Requirements.text(key, "key");
        final String propertyValue = Objects.requireNonNull(value, "value");
        final Optional<String> changedKey = Optional.of(propertyKey);
        final Optional<String> veto = changePublisher.before(scope, changedKey);
        if (veto.isPresent()) {
            changePublisher.settled(scope, changedKey, false);
            throw new PluginConfigException("Plugin config write was vetoed for " + scope);
        }
        final Future<PluginConfigException> result;
        try {
            result = io.submit(() -> writeProperty(scope, propertyKey, propertyValue));
        } catch (RejectedExecutionException exception) {
            emit("CONFIG_WRITE_REJECTED", "Plugin config write was rejected", scope);
            changePublisher.settled(scope, changedKey, false);
            throw new PluginConfigException("Plugin config write was rejected for " + scope);
        }
        PluginConfigException failure = awaitWrite(scope, result);
        if (failure != null) {
            changePublisher.settled(scope, changedKey, false);
            throw failure;
        }
        changePublisher.committed(scope, changedKey);
        changePublisher.settled(scope, changedKey, true);
    }

    private PluginConfigException awaitWrite(final String scope, final Future<PluginConfigException> result)
            throws PluginConfigException {
        try {
            return result.get(CONFIG_WAIT_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException exception) {
            result.cancel(true);
            Thread.currentThread().interrupt();
            emit("CONFIG_WRITE_INTERRUPTED", exception.getMessage(), scope);
            throw new PluginConfigException("Interrupted while waiting for plugin config write " + scope, exception);
        } catch (CancellationException | ExecutionException exception) {
            emit("CONFIG_WRITE_FAILED", exception.getMessage(), scope);
            throw new PluginConfigException("Failed while waiting for plugin config write " + scope, exception);
        } catch (TimeoutException exception) {
            result.cancel(true);
            emit("CONFIG_WRITE_TIMED_OUT", "Timed out waiting for plugin config write", scope);
            throw new PluginConfigException("Timed out waiting for plugin config write " + scope, exception);
        }
    }

    private Optional<String> readProperty(final String scope, final String key) {
        if (closed.get() || !readScopes.contains(scope)) return Optional.empty();
        try {
            final Path path = confinedPath(scope);
            if (!Files.exists(path)) return Optional.empty();
            final Properties properties = new Properties();
            try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                properties.load(reader);
                return Optional.ofNullable(properties.getProperty(key));
            }
        } catch (IOException exception) {
            emit("CONFIG_READ_FAILED", exception.getMessage(), scope);
            return Optional.empty();
        }
    }

    private PluginConfigException writeProperty(final String scope, final String key, final String value) {
        if (writeRevoked(scope)) {
            return revokedWrite(scope);
        }
        final Properties properties = new Properties();
        try {
            final Path path = confinedPath(scope);
            final Path parent = path.getParent();
            if (parent != null) Files.createDirectories(parent);
            final Path confined = confinedPath(scope);
            if (writeRevoked(scope)) {
                return revokedWrite(scope);
            }
            if (Files.exists(confined)) {
                try (Reader reader = Files.newBufferedReader(confined, StandardCharsets.UTF_8)) {
                    properties.load(reader);
                }
            }
            properties.setProperty(key, value);
            beforeConfigPublication();
            lifecycleLock.lockInterruptibly();
            try {
                if (writeRevoked(scope)) {
                    return revokedWrite(scope);
                }
                // The hook above can redirect a parent, so the publication target is resolved again
                // under the lifecycle lock before any payload byte is staged.
                replaceConfig(scope, confinedPath(scope), properties);
                return null;
            } finally {
                lifecycleLock.unlock();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return revokedWrite(scope);
        } catch (IOException exception) {
            emit("CONFIG_WRITE_FAILED", exception.getMessage(), scope);
            return new PluginConfigException("Failed to write plugin config scope " + scope, exception);
        }
    }

    private boolean writeRevoked(final String scope) {
        return closed.get()
                || !writeScopes.contains(scope)
                || Thread.currentThread().isInterrupted();
    }

    private PluginConfigException revokedWrite(final String scope) {
        return new PluginConfigException("Plugin config write scope is no longer active for " + scope);
    }

    private void beforeConfigPublication() {
        beforePublication.run();
    }

    /**
     * Publishes one plugin config file. The path monitor serializes two registries that name the same
     * plugin data directory, so neither stages a replacement over the other's write.
     *
     * <p>The publication guard resolves the scope once more between the durable staged file and the
     * rename. A directory redirected inside that last window therefore fails the write instead of
     * receiving the document.
     */
    private void replaceConfig(final String scope, final Path target, final Properties properties) throws IOException {
        synchronized (PathLocks.forPath(target)) {
            DurableFile.at(target)
                    .withOptions(CONFIG_WRITE)
                    .guardedBy((staged, destination) -> requireStillConfined(scope, destination))
                    .replaceStreaming(out -> properties.store(
                            new OutputStreamWriter(out, StandardCharsets.UTF_8), "Turboism plugin config"));
        }
    }

    /**
     * Rejects a publication whose destination is no longer the confined path of its scope, so a
     * parent redirected after the previous check cannot receive the document.
     */
    private void requireStillConfined(final String scope, final Path destination) throws IOException {
        if (!destination.equals(confinedPath(scope))) {
            throw new IOException(PUBLICATION_TARGET_CHANGED);
        }
    }

    /**
     * Resolves one scope to a path inside the plugin data directory.
     *
     * <p>The plugin data directory is the anchor the host supplies, and this registry trusts it as
     * configured, so only the segments below it are checked. This method rejects a segment that is a
     * symbolic link, and it rejects a segment whose real location leaves the anchor's real location.
     * The second check rejects a Windows directory junction, which {@link Files#isSymbolicLink} does
     * not report.
     *
     * <p>The check covers the moment it runs. A writer that redirects a directory later is caught by
     * the re-resolution under the lifecycle lock and by the publication guard in
     * {@link #replaceConfig}.
     */
    private Path confinedPath(final String scope) throws IOException {
        final Path dataDirReal =
                Files.exists(pluginDataDir, LinkOption.NOFOLLOW_LINKS) ? pluginDataDir.toRealPath() : null;
        Path current = pluginDataDir;
        for (Path segment : Path.of(scope)) {
            current = current.resolve(segment);
            if (Files.isSymbolicLink(current)) {
                throw new IOException(SYMBOLIC_LINK_SEGMENT);
            }
            if (dataDirReal != null
                    && Files.exists(current, LinkOption.NOFOLLOW_LINKS)
                    && !current.toRealPath().startsWith(dataDirReal)) {
                throw new IOException(ESCAPING_SEGMENT);
            }
        }
        return current;
    }

    private String scopeKey(final String relativePath) {
        final String value = Requirements.text(relativePath, "relativePath");
        final Path relative = Path.of(value).normalize();
        if (relative.isAbsolute() || startsWithParent(relative)) {
            throw new IllegalArgumentException(
                    "Config path must be relative and stay within the plugin data directory");
        }
        final Path resolved = pluginDataDir.resolve(relative).normalize();
        if (!resolved.startsWith(pluginDataDir)) {
            throw new IllegalArgumentException("Config path must stay within the plugin data directory");
        }
        return pluginDataDir.relativize(resolved).toString().replace('\\', '/');
    }

    private static boolean startsWithParent(final Path path) {
        return path.getNameCount() > 0 && "..".equals(path.getName(0).toString());
    }

    private static void requireScope(final Set<String> scopes, final String scope, final String operation) {
        if (!scopes.contains(scope)) {
            throw new IllegalStateException("Config " + operation + " scope is not registered for " + scope);
        }
    }

    private void requireOpen() {
        if (closed.get()) throw new IllegalStateException("Plugin config registry is closed");
    }

    @Override
    public void close() {
        lifecycleLock.lock();
        try {
            if (!closed.compareAndSet(false, true)) return;
        } finally {
            lifecycleLock.unlock();
        }
        final List<Runnable> discarded = io.shutdownNow();
        discarded.forEach(this::cancelDiscarded);
        try {
            if (!io.awaitTermination(CLOSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Legacy config I/O did not quiesce before scope close");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for legacy config I/O quiescence", exception);
        } finally {
            readScopes.clear();
            writeScopes.clear();
        }
    }

    private void cancelDiscarded(final Runnable discarded) {
        if (discarded instanceof Future<?> future) future.cancel(false);
    }

    private void emit(final String code, final String ignoredMessage, final String ignoredScope) {
        diagnosticSink.accept(new StartupReport.DiagnosticProblem(
                code, stableDiagnosticMessage(code), DIAGNOSTIC_LOCATION, StartupReport.Severity.WARNING));
        failureSink.record(
                RuntimeFailureDomain.CONFIG,
                new RuntimeFailure(
                        code,
                        "ERROR",
                        "legacy-config",
                        pluginId,
                        legacyOperation(code),
                        null,
                        stableFailureMessage(code),
                        null,
                        1));
    }

    private static String legacyOperation(final String code) {
        return code.startsWith("CONFIG_READ_") ? "config.readString" : "config.writeString";
    }

    private static String stableDiagnosticMessage(final String code) {
        return code.startsWith("CONFIG_READ_")
                ? "Plugin config read failed safely."
                : "Plugin config write failed safely.";
    }

    private static String stableFailureMessage(final String code) {
        return code.startsWith("CONFIG_READ_")
                ? "Plugin config read failed safely."
                : "Plugin config write failed safely.";
    }
}
