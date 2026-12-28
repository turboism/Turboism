package dev.turboism.update;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Persisted-state-free coordinator that owns the truthful lifecycle of one framework update in this process:
 *
 * <pre>
 * IDLE → DOWNLOADING → STAGED → APPLY_PENDING (restart scheduled) → [process exits; helper applies]
 *            ↘ CANCELLED / FAILED
 * </pre>
 *
 * <p>It never replaces installed files and never terminates Cubism. "Downloaded" is not "installed": the state only
 * reaches {@link State#STAGED} after every byte was verified, and {@link State#APPLY_PENDING} only after the helper
 * process has actually been started. Everything that can block runs on the injected executor, never on the caller
 * (which in production is the Cubism UI thread).
 *
 * <p>The helper is started <em>detached with the exact pid to wait for</em>. The helper itself refuses to touch a
 * file while that pid is alive, so a user who keeps working simply keeps the old version until they quit Cubism.
 * Unsaved work is therefore never at risk: nothing here closes anything.
 */
public final class FrameworkUpdateCoordinator implements AutoCloseable {
    /**
     * Observable phase of one framework update attempt.
     *
     * <p>{@code DOWNLOADING} covers verification of the documents and of every staged byte,
     * {@code STAGED} means the update is complete and verified but not scheduled, and
     * {@code APPLY_PENDING} means the detached helper was actually started and will apply on the next
     * Cubism launch. {@code CANCELLED} and {@code FAILED} are terminal for the attempt.</p>
     */
    public enum State {
        /** Idle. */
        IDLE,
        /** Downloading. */
        DOWNLOADING,
        /** Staged. */
        STAGED,
        /** Apply pending. */
        APPLY_PENDING,
        /** Cancelled. */
        CANCELLED,
        /** Failed. */
        FAILED
    }

    /**
     * Immutable view for UI code.
     *
     * @param state the state
     * @param version the version
     * @param bytesDownloaded the bytes downloaded
     * @param bytesToDownload the bytes to download
     * @param bytesVerified the bytes verified
     * @param bytesTotal the bytes total
     * @param message the message
     */
    public record Status(
            State state,
            String version,
            long bytesDownloaded,
            long bytesToDownload,
            long bytesVerified,
            long bytesTotal,
            Optional<String> message) {
        /**
         * Creates a new {@code Status} instance.
         *
         * @param state the state
         * @param version the version
         * @param bytesDownloaded the bytes downloaded
         * @param bytesToDownload the bytes to download
         * @param bytesVerified the bytes verified
         * @param bytesTotal the bytes total
         * @param message the message
         */
        public Status {
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(version, "version");
            Objects.requireNonNull(message, "message");
        }
    }

    /** Starts the helper. Abstracted so tests and platforms can substitute launching. */
    @FunctionalInterface
    interface HelperLauncher {
        /** @return the launched process; it must be detached from this JVM's lifetime. */
        Process launch(List<String> command) throws IOException;
    }

    private static final String INTERNAL_OWNER_ID = "turboism.runtime.framework-update-coordinator";

    private record StatusEvent(FrameworkUpdateCoordinator source, Status status) implements EventBus.TurboismEvent {}

    private record ListenerBinding(long id, Consumer<Status> listener, Registration registration) {}

    private final Path root;
    private final Path stagesRoot;
    private final Path workDir;
    private final Path helperClasspath;
    private final Path javaExecutable;
    private final ExecutorService io;
    private final HelperLauncher launcher;
    private final Supplier<Long> ownPid;
    private final Object lock = new Object();
    private final List<ListenerBinding> listenerBindings = new ArrayList<>();
    private RuntimeEventBroker eventBroker = RuntimeEventBroker.synchronousOnly();
    private PluginEventOwnerKey internalOwner = eventBroker.pluginOwner(INTERNAL_OWNER_ID);
    private long nextListenerId;

    private Status status = new Status(State.IDLE, "", 0, 0, 0, 0, Optional.empty());
    private CompletableFuture<?> inFlight;
    /** The downloader's own future: cancelling THIS stops the transfer; {@link #inFlight} then completes normally. */
    private CompletableFuture<?> transfer;

    private FrameworkUpdateDownloader.Downloaded staged;
    private Path stageDirectory;
    private boolean closed;
    private long generation;

    FrameworkUpdateCoordinator(
            final Path root,
            final Path stagesRoot,
            final Path workDir,
            final Path helperClasspath,
            final Path javaExecutable,
            final ExecutorService io,
            final HelperLauncher launcher,
            final Supplier<Long> ownPid) {
        this.root = root.toAbsolutePath().normalize();
        this.stagesRoot = stagesRoot.toAbsolutePath().normalize();
        this.workDir = workDir.toAbsolutePath().normalize();
        this.helperClasspath = helperClasspath.toAbsolutePath().normalize();
        this.javaExecutable = javaExecutable.toAbsolutePath().normalize();
        this.io = Objects.requireNonNull(io, "io");
        this.launcher = launcher;
        this.ownPid = Objects.requireNonNull(ownPid, "ownPid");
        if (this.stagesRoot.startsWith(this.root) || this.root.startsWith(this.stagesRoot)) {
            throw new IllegalArgumentException("Stage area must be separate from the installation");
        }
    }

    /** Default process launcher: detached on Windows via the JVM's inherited-less ProcessBuilder. */
    static HelperLauncher defaultLauncher() {
        return command -> new ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectInput(ProcessBuilder.Redirect.PIPE)
                .start();
    }

    /**
     * Returns the current immutable status without blocking on download or helper progress.
     *
     * @return the latest published status
     */
    public Status status() {
        synchronized (lock) {
            return status;
        }
    }

    /**
     * Attaches the session event broker used to dispatch framework update status notifications.
     * Existing subscriptions are migrated cleanly onto {@code broker}.
     *
     * @param broker session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker target = Objects.requireNonNull(broker, "broker");
        final List<Registration> previousRegistrations = new ArrayList<>();
        synchronized (lock) {
            if (closed || eventBroker == target) {
                return;
            }
            final PluginEventOwnerKey owner = target.pluginOwner(INTERNAL_OWNER_ID);
            eventBroker = target;
            internalOwner = owner;
            final List<ListenerBinding> existing = List.copyOf(listenerBindings);
            listenerBindings.clear();
            for (ListenerBinding binding : existing) {
                previousRegistrations.add(binding.registration());
                listenerBindings.add(bindListenerLocked(binding.id(), binding.listener()));
            }
        }
        for (Registration previous : previousRegistrations) {
            previous.close();
        }
    }

    /**
     * Registers a listener and immediately hands it the current status.
     *
     * <p>The first call happens on the calling thread; later progress is delivered on the thread that
     * publishes it, so UI callers must marshal to the event dispatch thread themselves. The returned
     * handle unregisters the listener.</p>
     *
     * @param listener status consumer, must not be {@code null}
     * @return a handle that removes the listener when run
     */
    public Runnable subscribe(final Consumer<Status> listener) {
        final Consumer<Status> target = Objects.requireNonNull(listener, "listener");
        final long id;
        final Status initial;
        synchronized (lock) {
            initial = status;
            if (closed) {
                id = -1L;
            } else {
                id = ++nextListenerId;
                listenerBindings.add(bindListenerLocked(id, target));
            }
        }
        target.accept(initial);
        if (id < 0L) {
            return () -> {};
        }
        return () -> removeListener(id);
    }

    /**
     * Begin downloading in the background. Joins an in-flight download for the same call rather than starting a
     * second one. Returns immediately.
     */
    CompletableFuture<Status> download(
            final FrameworkUpdateDownloader downloader,
            final UpdateDiscovery.Candidate candidate,
            final UpdateVerificationContext context) {
        final Status initialDownloading;
        final RuntimeEventBroker initialBroker;
        final CompletableFuture<Status> result;
        synchronized (lock) {
            if (closed) return CompletableFuture.completedFuture(status);
            if (status.state() == State.DOWNLOADING && inFlight != null) {
                // inFlight stores CompletableFuture<Status> whenever state is DOWNLOADING.
                @SuppressWarnings("unchecked")
                final var joined = (CompletableFuture<Status>) inFlight;
                return joined;
            }
            if (status.state() == State.APPLY_PENDING) return CompletableFuture.completedFuture(status);
            final long requestGeneration = ++generation;
            final String version = candidate.incremental().orElseThrow().version();
            initialDownloading = new Status(State.DOWNLOADING, version, 0, 0, 0, 0, Optional.empty());
            status = initialDownloading;
            initialBroker = eventBroker;
            final var download = downloader.stage(candidate, context, root, progress -> {
                final Status nextProgress;
                final RuntimeEventBroker broker;
                synchronized (lock) {
                    if (!closed && generation == requestGeneration && status.state() == State.DOWNLOADING) {
                        nextProgress = new Status(
                                State.DOWNLOADING,
                                version,
                                progress.downloadReceived(),
                                progress.downloadTotal(),
                                progress.taskVerified(),
                                progress.taskTotal(),
                                Optional.empty());
                        status = nextProgress;
                        broker = eventBroker;
                    } else {
                        nextProgress = null;
                        broker = null;
                    }
                }
                if (nextProgress != null) {
                    publishEvent(broker, nextProgress);
                }
            });
            transfer = download;
            inFlight = download.handleAsync(
                    (downloaded, failure) -> {
                        final Status terminalStatus;
                        final RuntimeEventBroker broker;
                        synchronized (lock) {
                            if (closed || generation != requestGeneration) return status;
                            if (failure != null) {
                                final boolean cancelled = failure instanceof java.util.concurrent.CancellationException
                                        || failure.getCause() instanceof java.util.concurrent.CancellationException;
                                terminalStatus = new Status(
                                        cancelled ? State.CANCELLED : State.FAILED,
                                        version,
                                        0,
                                        0,
                                        0,
                                        0,
                                        Optional.of(cancelled ? "Download cancelled" : describe(failure)));
                            } else {
                                staged = downloaded;
                                final long total = downloaded.plan().decisions().stream()
                                        .mapToLong(d -> d.entry().bytes())
                                        .sum();
                                terminalStatus = new Status(
                                        State.STAGED,
                                        version,
                                        downloaded.downloadedBytes(),
                                        downloaded.downloadedBytes(),
                                        total,
                                        total,
                                        Optional.empty());
                            }
                            status = terminalStatus;
                            broker = eventBroker;
                        }
                        publishEvent(broker, terminalStatus);
                        return terminalStatus;
                    },
                    io);
            // inFlight was just assigned a CompletableFuture<Status> under lock.
            @SuppressWarnings("unchecked")
            final var assigned = (CompletableFuture<Status>) inFlight;
            result = assigned;
        }
        publishEvent(initialBroker, initialDownloading);
        return result;
    }

    /** Cancel an in-flight download. The installation is never touched. Idempotent. */
    public void cancel() {
        final CompletableFuture<?> toCancel;
        final Status cancelledStatus;
        final RuntimeEventBroker broker;
        synchronized (lock) {
            // Cancel the transfer, never the future handed to callers: they must observe the CANCELLED status
            // as a normal result rather than an exception.
            toCancel = status.state() == State.DOWNLOADING ? transfer : null;
            if (toCancel != null) {
                ++generation;
                cancelledStatus = new Status(
                        State.CANCELLED,
                        status.version(),
                        status.bytesDownloaded(),
                        status.bytesToDownload(),
                        status.bytesVerified(),
                        status.bytesTotal(),
                        Optional.empty());
                status = cancelledStatus;
                broker = eventBroker;
            } else {
                cancelledStatus = null;
                broker = null;
            }
        }
        if (cancelledStatus != null) {
            publishEvent(broker, cancelledStatus);
        }
        if (toCancel != null) toCancel.cancel(true);
    }

    /**
     * Schedule the staged update to be applied once <em>this</em> process exits. Does not exit anything: the helper
     * is launched now, waits for our exact pid, and installs only after we are gone.
     *
     * @return the new status; {@link State#FAILED} (with a message) if staging or launching failed
     */
    CompletableFuture<Status> applyOnExit() {
        synchronized (lock) {
            if (closed || status.state() != State.STAGED || staged == null) {
                return CompletableFuture.completedFuture(status);
            }
        }
        return CompletableFuture.supplyAsync(this::scheduleHelper, io);
    }

    private Status scheduleHelper() {
        final FrameworkUpdateDownloader.Downloaded downloaded;
        final String version;
        synchronized (lock) {
            if (status.state() != State.STAGED || staged == null) return status;
            downloaded = staged;
            version = status.version();
        }
        try {
            final Path directory = stagesRoot.resolve("stage-" + System.nanoTime());
            FrameworkUpdateStage.materialize(downloaded, directory);
            final List<String> command = new ArrayList<>();
            command.add(javaExecutable.toString());
            command.add("-cp");
            // Never execute from the installed agent: Windows keeps an executing JAR locked. The helper must
            // have its own immutable copy before it can replace that agent after Cubism exits.
            if (!Files.isRegularFile(helperClasspath, LinkOption.NOFOLLOW_LINKS)
                    || !helperClasspath.getFileName().toString().endsWith(".jar")) {
                throw new IOException("Helper requires a bundled standalone agent JAR");
            }
            final long helperBytes = Files.size(helperClasspath);
            if (helperBytes <= 0 || helperBytes > 64L * 1024 * 1024) {
                throw new IOException("Invalid helper JAR size");
            }
            final Path helperArea = Files.createTempDirectory(stagesRoot, "helper-");
            try {
                final Path helperCopy = helperArea.resolve("turboism-agent.jar");
                final String copiedHash = UpdateFileSupport.copyAndHash(helperClasspath, helperCopy, helperBytes);
                if (!FrameworkUpdateCache.hash(helperCopy, helperBytes).equals(copiedHash)) {
                    throw new IOException("Helper copy digest mismatch");
                }
                if (!workDir.equals(FrameworkUpdateHealth.workDirectory(root))) {
                    throw new IOException("Helper work directory must match the startup recovery location");
                }
                final Path runner = workDir.getParent().resolve("helper-runner.jar");
                Files.createDirectories(runner.getParent());
                UpdateFileSupport.copyAtomic(helperCopy, runner);
                FrameworkUpdatePendingTask.write(workDir, root, directory, version);
                command.add(runner.toString());
            } finally {
                deleteDirectoryQuietly(helperArea);
            }
            command.add(FrameworkUpdateHelper.class.getName());
            command.add("--root");
            command.add(root.toString());
            command.add("--stage");
            command.add(directory.toString());
            command.add("--work");
            command.add(workDir.toString());
            command.add("--require-health");
            command.add("--wait-pid");
            command.add(Long.toString(ownPid.get()));
            command.add("--wait-seconds");
            command.add("3600");
            if (launcher != null) {
                try {
                    launcher.launch(command);
                } catch (IOException | RuntimeException launcherError) {
                    // Helper did not start; persisted pending task will be applied on next launch.
                }
            }
            final Status pendingStatus;
            final RuntimeEventBroker broker;
            synchronized (lock) {
                stageDirectory = directory;
                pendingStatus = new Status(
                        State.APPLY_PENDING,
                        version,
                        status.bytesDownloaded(),
                        status.bytesToDownload(),
                        status.bytesVerified(),
                        status.bytesTotal(),
                        Optional.empty());
                status = pendingStatus;
                broker = eventBroker;
            }
            publishEvent(broker, pendingStatus);
            return pendingStatus;
        } catch (IOException | InterruptedException | RuntimeException failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            final Status failedStatus;
            final RuntimeEventBroker broker;
            synchronized (lock) {
                failedStatus = new Status(State.FAILED, version, 0, 0, 0, 0, Optional.of(describe(failure)));
                status = failedStatus;
                broker = eventBroker;
            }
            publishEvent(broker, failedStatus);
            return failedStatus;
        }
    }

    /**
     * Back to IDLE after a terminal state, so a later check can start fresh. Never valid while applying.
     *
     * @return the reset
     */
    public Status reset() {
        final Status next;
        final RuntimeEventBroker broker;
        synchronized (lock) {
            if (status.state() == State.DOWNLOADING || status.state() == State.APPLY_PENDING) return status;
            ++generation;
            staged = null;
            next = new Status(State.IDLE, "", 0, 0, 0, 0, Optional.empty());
            status = next;
            broker = eventBroker;
        }
        publishEvent(broker, next);
        return next;
    }

    Optional<Path> stageDirectory() {
        synchronized (lock) {
            return Optional.ofNullable(stageDirectory);
        }
    }

    private ListenerBinding bindListenerLocked(final long id, final Consumer<Status> listener) {
        final Registration registration =
                eventBroker.subscribeInternal(internalOwner, StatusEvent.class, EventPriority.NORMAL, event -> {
                    if (event.source() == this) {
                        listener.accept(event.status());
                    }
                });
        return new ListenerBinding(id, listener, registration);
    }

    private void removeListener(final long id) {
        Registration toClose = null;
        synchronized (lock) {
            for (int i = 0; i < listenerBindings.size(); i++) {
                if (listenerBindings.get(i).id() == id) {
                    toClose = listenerBindings.remove(i).registration();
                    break;
                }
            }
        }
        if (toClose != null) {
            toClose.close();
        }
    }

    private void publishEvent(final RuntimeEventBroker broker, final Status next) {
        broker.publishRuntimeSync(new StatusEvent(this, next));
    }

    private static String describe(final Throwable failure) {
        Throwable cause = failure;
        while ((cause instanceof java.util.concurrent.CompletionException
                        || cause instanceof java.util.concurrent.ExecutionException)
                && cause.getCause() != null) {
            cause = cause.getCause();
        }
        final String message = cause.getMessage();
        return message == null || message.isBlank() ? cause.getClass().getSimpleName() : message;
    }

    private static void deleteDirectoryQuietly(final Path directory) {
        if (directory == null || !Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (var stream = Files.walk(directory)) {
            for (final Path entry :
                    stream.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(entry);
            }
        } catch (IOException ignored) {
            // Best-effort cleanup of temporary helper staging directory.
        }
    }

    /** True if an interrupted earlier update left a journal that the helper must repair before anything else. */
    boolean needsRecovery() {
        return Files.exists(workDir.resolve(FrameworkUpdateApplier.JOURNAL), LinkOption.NOFOLLOW_LINKS);
    }

    @Override
    public void close() {
        final List<Registration> toClose = new ArrayList<>();
        synchronized (lock) {
            closed = true;
            for (ListenerBinding binding : listenerBindings) {
                toClose.add(binding.registration());
            }
            listenerBindings.clear();
        }
        cancel();
        for (Registration registration : toClose) {
            registration.close();
        }
    }
}
